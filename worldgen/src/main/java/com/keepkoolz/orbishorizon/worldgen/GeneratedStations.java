package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import com.keepkoolz.orbishorizon.api.StationKinds;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Registry of generated stations, the portals already seen and the sea cells already planned,
 * persisted in generated-stations.json in the plugin data folder. Every method is synchronized
 * (chunk event thread, planner executor and world thread all call it). A change writes the file on the saving thread of
 * {@link JsonFiles}: no caller waits for the disk.
 */
final class GeneratedStations {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final GeneratedStations INSTANCE = new GeneratedStations();
    private static final String FILE_NAME = "generated-stations.json";
    /** Entries closer than this (blocks, horizontally) count as the same site. */
    private static final int AT_RADIUS = 4;
    /** A portal closer than this to one already seen is the same portal. */
    private static final int PORTAL_RADIUS = 64;
    /** Cell size of a file without the field cellSize (version 1). */
    private static final int LEGACY_CELL_SIZE = 2048;
    /** Largest ratio between a stored cell size and the current one that is converted; beyond it the cells are kept as they are. */
    private static final int MAX_CELL_FACTOR = 64;

    enum State { PLANNED, BUILT, ABANDONED, REMOVED }

    /** What planned an entry: a cell of the land grid, or a temple portal. An entry without origin in the file reads as PORTAL. */
    enum Origin { LAND, PORTAL }

    /** Why an entry was abandoned: old terrain in its footprint, another cause, or not stored (a file without the field). */
    enum Reason { OLD_TERRAIN, OTHER, UNKNOWN }

    static final class Entry {
        final String world;
        final String kind;
        /** Active site: origin column and paste rotation, moved by advance. */
        volatile int x, z;
        volatile Rotation rotation;
        final boolean partner;
        final Origin origin;
        volatile State state;
        /** Why the entry was abandoned, UNKNOWN while it is not or when the file does not say. */
        volatile Reason reason = Reason.UNKNOWN;
        /** In memory only: a site of this entry was set aside or refused because of old terrain while the setting was off. */
        volatile boolean oldTerrainSeen;
        /** Ranked sites, the main one first; the active one is replaced by the site the station was built at. Immutable list. */
        volatile List<WorldStationPlanner.Site> sites;
        volatile int active;
        /** True for the station of a built village: never built by the station flow, only kept for the network and the spacing. */
        final boolean village;
        /**
         * Progress of the ground work of a lone balloon station on its active site: the step reached (see LoneStationBuilder) and the
         * ground level its plot was levelled to once decided (Integer.MIN_VALUE before). Reset when the entry changes site.
         */
        volatile int step;
        /** The prefab the station was built with (null: not built yet, or built before it was recorded, which is the player prefab). */
        volatile String prefab;
        volatile int ground = Integer.MIN_VALUE;
        /** True for an entry created since the last load; never persisted. */
        final boolean thisSession;

        Entry(String world, String kind, int x, int z, Rotation rotation, boolean partner, State state) {
            this(world, kind, List.of(new WorldStationPlanner.Site(x, z, rotation)), 0, partner, state, Origin.PORTAL, false);
        }

        Entry(String world, String kind, List<WorldStationPlanner.Site> sites, int active, boolean partner, State state,
              Origin origin, boolean thisSession) {
            this(world, kind, sites, active, partner, state, origin, thisSession, false);
        }

        Entry(String world, String kind, List<WorldStationPlanner.Site> sites, int active, boolean partner, State state,
              Origin origin, boolean thisSession, boolean village) {
            this.village = village;
            this.world = world;
            this.kind = kind;
            this.sites = List.copyOf(sites);
            this.active = active;
            WorldStationPlanner.Site s = this.sites.get(active);
            this.x = s.x();
            this.z = s.z();
            this.rotation = s.rotation();
            this.partner = partner;
            this.state = state;
            this.origin = origin;
            this.thisSession = thisSession;
        }
    }

    private record Point(String world, int x, int z) {}

    private final List<Entry> entries = new ArrayList<>();
    private final List<Point> portals = new ArrayList<>();
    private final List<Point> cells = new ArrayList<>();
    private final List<Point> landCells = new ArrayList<>();
    /** Identity of each world the registry knows, to tell a recreated world from the one the entries were made for. */
    private final Map<String, UUID> worlds = new HashMap<>();
    private Path file;
    /** Positions {x, z} of the villages with a station, by world, kept away from by the balloon stations. Null when none is set. */
    private volatile java.util.function.Function<String, List<int[]>> extraAir;

    private GeneratedStations() {}

    static GeneratedStations get() { return INSTANCE; }

    /** Sets the data folder and replaces the content with the file's. An unreadable file is renamed .bad and never overwritten. */
    synchronized void load(Path dataDir) {
        // a write still waiting would overwrite what is read now
        JsonFiles.flush();
        file = dataDir.resolve(FILE_NAME);
        entries.clear();
        portals.clear();
        cells.clear();
        landCells.clear();
        worlds.clear();
        if (!Files.isRegularFile(file)) return;
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            List<Entry> e = new ArrayList<>();
            for (var v : doc.getArray("entries")) {
                BsonDocument d = v.asDocument();
                List<WorldStationPlanner.Site> sites = new ArrayList<>();
                int active = 0;
                if (d.containsKey("sites")) {
                    for (var sv : d.getArray("sites")) {
                        BsonDocument sd = sv.asDocument();
                        sites.add(new WorldStationPlanner.Site(sd.getInt32("x").getValue(), sd.getInt32("z").getValue(),
                                Rotation.valueOf(sd.getString("rotation").getValue())));
                    }
                    active = d.containsKey("active") && d.get("active").isNumber() ? d.get("active").asNumber().intValue() : 0;
                }
                if (sites.isEmpty()) {
                    sites.add(new WorldStationPlanner.Site(d.getInt32("x").getValue(), d.getInt32("z").getValue(),
                            Rotation.valueOf(d.getString("rotation").getValue())));
                    active = 0;
                }
                active = Math.max(0, Math.min(active, sites.size() - 1));
                Entry entry = new Entry(d.getString("world").getValue(), d.getString("kind").getValue(), sites, active,
                        d.getBoolean("partner").getValue(), State.valueOf(d.getString("state").getValue()), readOrigin(d), false,
                        d.containsKey("village") && d.get("village").isBoolean() && d.getBoolean("village").getValue());
                entry.reason = readReason(d);
                entry.prefab = d.containsKey("prefab") && d.get("prefab").isString() ? d.getString("prefab").getValue() : null;
                entry.step = d.containsKey("step") && d.get("step").isNumber() ? d.get("step").asNumber().intValue() : 0;
                entry.ground = d.containsKey("ground") && d.get("ground").isNumber() ? d.get("ground").asNumber().intValue() : Integer.MIN_VALUE;
                e.add(entry);
            }
            List<Point> p = readPoints(doc.getArray("portals"));
            int storedSize = storedCellSize(doc);
            List<Point> c = convertCells(readPoints(doc.getArray("cells")), storedSize, WorldStationPlanner.CELL);
            List<Point> lc = doc.containsKey("landCells") ? readPoints(doc.getArray("landCells")) : List.of();
            Map<String, UUID> w = new HashMap<>();
            if (doc.containsKey("worlds")) {
                for (var v : doc.getArray("worlds")) {
                    BsonDocument d = v.asDocument();
                    w.put(d.getString("world").getValue(), UUID.fromString(d.getString("uuid").getValue()));
                }
            }
            entries.addAll(e);
            portals.addAll(p);
            cells.addAll(c);
            landCells.addAll(lc);
            worlds.putAll(w);
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("generated-stations.json unreadable, registry empty");
            WorldgenApi.telemetry().error("worldgen", e, null, "load");
            entries.clear();
            portals.clear();
            cells.clear();
            landCells.clear();
            worlds.clear();
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                LOGGER.at(Level.WARNING).withCause(e2).log("Cannot rename generated-stations.json to .bad");
            }
        }
    }

    private static Origin readOrigin(BsonDocument d) {
        return d.containsKey("origin") && d.get("origin").isString() && Origin.LAND.name().equals(d.getString("origin").getValue())
                ? Origin.LAND : Origin.PORTAL;
    }

    /** The field reason, UNKNOWN when it is absent or not a known name. */
    static Reason readReason(BsonDocument d) {
        if (d.containsKey("reason") && d.get("reason").isString()) {
            try {
                return Reason.valueOf(d.getString("reason").getValue());
            } catch (IllegalArgumentException ex) {
                return Reason.UNKNOWN;
            }
        }
        return Reason.UNKNOWN;
    }

    /** Cell size of the file's stored cells: the field cellSize, or 2048 for a file without it (version 1). */
    private static int storedCellSize(BsonDocument doc) {
        return doc.containsKey("cellSize") && doc.get("cellSize").isNumber()
                ? doc.get("cellSize").asNumber().intValue() : LEGACY_CELL_SIZE;
    }

    /**
     * Cell indexes (x, z) of a grid of oldSize blocks expressed in a grid of newSize blocks: each old cell becomes the
     * (oldSize / newSize) squared cells it covers. An equal, unknown or non-multiple size, or a ratio above 64, returns the cell as it is.
     */
    static List<int[]> convertCell(int x, int z, int oldSize, int newSize) {
        if (oldSize == newSize || oldSize <= 0 || newSize <= 0 || oldSize % newSize != 0
                || oldSize / newSize > MAX_CELL_FACTOR) {
            return List.of(new int[]{x, z});
        }
        int f = oldSize / newSize;
        List<int[]> out = new ArrayList<>(f * f);
        for (int dz = 0; dz < f; dz++) {
            for (int dx = 0; dx < f; dx++) out.add(new int[]{x * f + dx, z * f + dz});
        }
        return out;
    }

    private static List<Point> convertCells(List<Point> stored, int oldSize, int newSize) {
        if (oldSize == newSize) return stored;
        if (oldSize <= 0 || oldSize % newSize != 0 || oldSize / newSize > MAX_CELL_FACTOR) {
            LOGGER.at(Level.WARNING).log("generated-stations.json: cell size " + oldSize
                    + " cannot be converted to " + newSize + ", cells kept as they are");
            return stored;
        }
        List<Point> out = new ArrayList<>();
        for (Point p : stored) {
            for (int[] c : convertCell(p.x, p.z, oldSize, newSize)) out.add(new Point(p.world, c[0], c[1]));
        }
        return out;
    }

    private static List<Point> readPoints(BsonArray arr) {
        List<Point> out = new ArrayList<>();
        for (var v : arr) {
            BsonDocument d = v.asDocument();
            out.add(new Point(d.getString("world").getValue(), d.getInt32("x").getValue(), d.getInt32("z").getValue()));
        }
        return out;
    }

    private static BsonArray writePoints(List<Point> points) {
        BsonArray arr = new BsonArray();
        for (Point p : points) {
            BsonDocument d = new BsonDocument();
            d.put("world", new BsonString(p.world));
            d.put("x", new BsonInt32(p.x));
            d.put("z", new BsonInt32(p.z));
            arr.add(d);
        }
        return arr;
    }

    /** True when the registries may belong to this world: its identity is the stored one, or none is stored yet. Changes nothing. */
    synchronized boolean sameWorld(String world, UUID uuid) {
        UUID stored = worlds.get(world);
        return stored == null || uuid == null || stored.equals(uuid);
    }

    /**
     * Binds a world name to its identity. A world stored under another identity was deleted and recreated: its entries, portals and
     * cells are dropped. A world without stored identity adopts the current one. Returns true when entries were dropped.
     */
    synchronized boolean adoptWorld(String world, UUID uuid) {
        if (uuid == null) return false;
        UUID stored = worlds.get(world);
        if (uuid.equals(stored)) return false;
        boolean dropped = false;
        if (stored != null) {
            int before = entries.size() + portals.size() + cells.size() + landCells.size();
            entries.removeIf(e -> e.world.equals(world));
            portals.removeIf(p -> p.world.equals(world));
            cells.removeIf(p -> p.world.equals(world));
            landCells.removeIf(p -> p.world.equals(world));
            dropped = true;
            LOGGER.at(Level.WARNING).log("Generated stations: world %s changed identity, %d registry item(s) dropped", world,
                    before - (entries.size() + portals.size() + cells.size() + landCells.size()));
        }
        worlds.put(world, uuid);
        save();
        return dropped;
    }

    /** Adds a planned site in state PLANNED and saves. */
    synchronized Entry add(String world, WorldStationPlanner.PlannedSite site) {
        return add(world, site, Origin.PORTAL);
    }

    /** Adds a planned site of the given origin in state PLANNED and saves. */
    synchronized Entry add(String world, WorldStationPlanner.PlannedSite site, Origin origin) {
        List<WorldStationPlanner.Site> sites = new ArrayList<>();
        sites.add(new WorldStationPlanner.Site(site.x(), site.z(), site.rotation()));
        sites.addAll(site.fallbacks());
        Entry e = new Entry(world, site.kind(), sites, 0, site.partner(), State.PLANNED, origin, true);
        entries.add(e);
        save();
        return e;
    }

    /** Adds the station of a built village: kind AIR, land origin, state BUILT, flagged village, and saves. */
    synchronized Entry addBuiltVillageStation(String world, int x, int z, Rotation rotation) {
        Entry e = new Entry(world, StationKinds.AIR, List.of(new WorldStationPlanner.Site(x, z, rotation)), 0, false, State.BUILT,
                Origin.LAND, true, true);
        entries.add(e);
        save();
        return e;
    }

    /** Sets the positions {x, z} of the villages with a station that balloon stations keep their spacing from; null clears it. */
    void setExtraAir(java.util.function.Function<String, List<int[]>> f) {
        extraAir = f;
    }

    /** The positions given by setExtraAir for a world, never null. */
    List<int[]> extraAir(String world) {
        java.util.function.Function<String, List<int[]>> f = extraAir;
        List<int[]> out = f == null ? null : f.apply(world);
        return out == null ? List.of() : out;
    }

    /** The positions {x, z} a balloon station of the world keeps its spacing from in the registry, villages included. */
    synchronized List<int[]> otherSitesForTest(String world) {
        return positions(world, StationKinds.AIR, false);
    }

    /** Moves the entry to its next site and saves. False, with nothing changed, when no site is left. Callers run on the world thread. */
    synchronized boolean advance(Entry e) {
        if (e.active + 1 >= e.sites.size()) return false;
        WorldStationPlanner.Site s = e.sites.get(e.active + 1);
        e.x = s.x();
        e.z = s.z();
        e.rotation = s.rotation();
        e.active = e.active + 1;
        e.step = 0;
        e.ground = Integer.MIN_VALUE;
        save();
        return true;
    }

    /** True when a station entry planned for the temple portal at (x, z) exists in the world, whatever its state. */
    synchronized boolean portalStationNear(String world, int x, int z) {
        long r = WorldStationPlanner.RING_MAX + 40;
        for (Entry e : entries) {
            if (e.world.equals(world) && e.origin == Origin.PORTAL && !e.village && (long) (e.x - x) * (e.x - x) + (long) (e.z - z) * (e.z - z) <= r * r) {
                return true;
            }
        }
        return false;
    }

    /** Records the prefab a station was built with and saves. */
    synchronized void setPrefab(Entry e, String prefab) {
        e.prefab = prefab;
        save();
    }

    /** Records the progress of the ground work of a lone station (see {@link Entry#step}) and saves. */
    synchronized void setProgress(Entry e, int step, int ground) {
        e.step = step;
        e.ground = ground;
        save();
    }

    /**
     * Replaces the active site of an entry with the site its station was built at (a repaired site differs from the planned one) and
     * saves, so that every lookup by position uses the built site. Callers run on the world thread.
     */
    synchronized void setBuiltSite(Entry e, int x, int z, Rotation rotation) {
        List<WorldStationPlanner.Site> sites = new ArrayList<>(e.sites);
        sites.set(e.active, new WorldStationPlanner.Site(x, z, rotation));
        e.sites = List.copyOf(sites);
        e.x = x;
        e.z = z;
        e.rotation = rotation;
        save();
    }

    /** The active site of an entry, read as one consistent value (x, z and rotation are moved together by advance). */
    synchronized WorldStationPlanner.Site activeSite(Entry e) {
        return e.sites.get(e.active);
    }

    /** The names of the worlds that have at least one entry. */
    synchronized java.util.Set<String> worlds() {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (Entry e : entries) out.add(e.world);
        return out;
    }

    synchronized List<Entry> entries(String world) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) if (e.world.equals(world)) out.add(e);
        return out;
    }

    /** Entries still to build (state PLANNED). */
    synchronized List<Entry> pending(String world) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) if (e.world.equals(world) && e.state == State.PLANNED) out.add(e);
        return out;
    }

    synchronized void setState(Entry e, State s) {
        e.state = s;
        save();
    }

    /** Reason of an entry whose sites are used up: OLD_TERRAIN when one of its sites was set aside for old terrain, else OTHER. */
    static Reason exhaustedReason(boolean oldTerrainSeen) {
        return oldTerrainSeen ? Reason.OLD_TERRAIN : Reason.OTHER;
    }

    /** Abandons an entry for a reason and saves. */
    synchronized void abandon(Entry e, Reason reason) {
        e.reason = reason;
        e.state = State.ABANDONED;
        save();
    }

    /** Puts an abandoned entry back to PLANNED on the site of index active, forgets its reason and saves. Callers run on the world thread. */
    synchronized void revive(Entry e, int active) {
        WorldStationPlanner.Site s = e.sites.get(active);
        e.active = active;
        e.x = s.x();
        e.z = s.z();
        e.rotation = s.rotation();
        e.reason = Reason.UNKNOWN;
        e.oldTerrainSeen = false;
        e.step = 0;
        e.ground = Integer.MIN_VALUE;
        e.state = State.PLANNED;
        save();
    }

    /** The entry within 4 blocks (horizontally) of the position, or null. */
    synchronized Entry at(String world, int x, int z) {
        for (Entry e : entries) {
            if (e.world.equals(world) && Math.abs(e.x - x) <= AT_RADIUS && Math.abs(e.z - z) <= AT_RADIUS) return e;
        }
        return null;
    }

    /** Records a portal; false when one was already seen within 64 blocks. */
    synchronized boolean markPortal(String world, int x, int z) {
        for (Point p : portals) {
            if (!p.world.equals(world)) continue;
            long dx = p.x - x, dz = p.z - z;
            if (dx * dx + dz * dz < (long) PORTAL_RADIUS * PORTAL_RADIUS) return false;
        }
        portals.add(new Point(world, x, z));
        save();
        return true;
    }

    /** True when a portal was seen within radius blocks of (x, z). */
    synchronized boolean portalNear(String world, int x, int z, int radius) {
        for (Point p : portals) {
            if (!p.world.equals(world)) continue;
            long dx = p.x - x, dz = p.z - z;
            if (dx * dx + dz * dz < (long) radius * radius) return true;
        }
        return false;
    }

    /** Records a sea cell as planned; false when it already was. */
    synchronized boolean markCell(String world, int cellX, int cellZ) {
        for (Point p : cells) if (p.world.equals(world) && p.x == cellX && p.z == cellZ) return false;
        cells.add(new Point(world, cellX, cellZ));
        save();
        return true;
    }

    /** True when the sea cell was recorded as planned. */
    synchronized boolean cellMarked(String world, int cellX, int cellZ) {
        for (Point p : cells) if (p.world.equals(world) && p.x == cellX && p.z == cellZ) return true;
        return false;
    }

    /** Records a land cell as planned; false when it already was. */
    synchronized boolean markLandCell(String world, int cellX, int cellZ) {
        for (Point p : landCells) if (p.world.equals(world) && p.x == cellX && p.z == cellZ) return false;
        landCells.add(new Point(world, cellX, cellZ));
        save();
        return true;
    }

    /** True when the land cell was recorded as planned. */
    synchronized boolean landCellMarked(String world, int cellX, int cellZ) {
        for (Point p : landCells) if (p.world.equals(world) && p.x == cellX && p.z == cellZ) return true;
        return false;
    }

    /** Forgets that a land cell was planned; false when it was not recorded. */
    synchronized boolean unmarkLandCell(String world, int cellX, int cellZ) {
        boolean removed = landCells.removeIf(p -> p.world.equals(world) && p.x == cellX && p.z == cellZ);
        if (removed) save();
        return removed;
    }

    /** Forgets an entry, whatever its state, and saves. */
    synchronized void forget(Entry e) {
        if (entries.remove(e)) save();
    }

    /** Forgets that a sea cell was planned; false when it was not recorded. */
    synchronized boolean unmarkCell(String world, int cellX, int cellZ) {
        boolean removed = cells.removeIf(p -> p.world.equals(world) && p.x == cellX && p.z == cellZ);
        if (removed) save();
        return removed;
    }

    /** Forgets the portals inside the box (block coordinates, bounds included). Returns how many were forgotten. */
    synchronized int forgetPortals(String world, int minX, int minZ, int maxX, int maxZ) {
        int before = portals.size();
        portals.removeIf(p -> p.world.equals(world) && p.x >= minX && p.x <= maxX && p.z >= minZ && p.z <= maxZ);
        int n = before - portals.size();
        if (n > 0) save();
        return n;
    }

    /** Positions {x, z} of the entries of a kind that are PLANNED or BUILT. */
    synchronized List<int[]> positions(String world, String kind) {
        List<int[]> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.world.equals(world) && e.kind.equals(kind) && (e.state == State.PLANNED || e.state == State.BUILT)) {
                out.add(new int[]{e.x, e.z});
            }
        }
        if (StationKinds.AIR.equals(kind)) out.addAll(extraAir(world));
        return out;
    }

    /**
     * Every site {x, z} a station of the kind may stand on: all the sites of a PLANNED entry (it may still move to any of them) and the
     * active site of a BUILT one. A trapper cabin keeps CABIN_CLEARANCE from each of them, so it never stands in the way of a station move.
     */
    synchronized List<int[]> allSites(String world, String kind) {
        List<int[]> out = new ArrayList<>();
        for (Entry e : entries) {
            if (!e.world.equals(world) || !e.kind.equals(kind)) continue;
            if (e.state == State.BUILT) {
                out.add(new int[]{e.x, e.z});
            } else if (e.state == State.PLANNED) {
                for (WorldStationPlanner.Site s : e.sites) out.add(new int[]{s.x(), s.z()});
            }
        }
        return out;
    }

    /**
     * Positions {x, z} of the entries of a kind that are PLANNED or BUILT, leaving out the PLANNED entries of land-cell origin when
     * skipPlannedLand is set.
     */
    synchronized List<int[]> positions(String world, String kind, boolean skipPlannedLand) {
        List<int[]> out = new ArrayList<>();
        for (Entry e : entries) {
            if (!e.world.equals(world) || !e.kind.equals(kind) || (e.state != State.PLANNED && e.state != State.BUILT)) continue;
            if (skipPlannedLand && e.origin == Origin.LAND && e.state == State.PLANNED) continue;
            out.add(new int[]{e.x, e.z});
        }
        if (StationKinds.AIR.equals(kind)) out.addAll(extraAir(world));
        return out;
    }

    private void save() {
        Path f = file;
        if (f == null) return;
        try {
            BsonArray arr = new BsonArray();
            for (Entry e : entries) {
                BsonDocument d = new BsonDocument();
                d.put("world", new BsonString(e.world));
                d.put("kind", new BsonString(e.kind));
                d.put("x", new BsonInt32(e.x));
                d.put("z", new BsonInt32(e.z));
                d.put("rotation", new BsonString(e.rotation.name()));
                BsonArray sites = new BsonArray();
                for (WorldStationPlanner.Site s : e.sites) {
                    BsonDocument sd = new BsonDocument();
                    sd.put("x", new BsonInt32(s.x()));
                    sd.put("z", new BsonInt32(s.z()));
                    sd.put("rotation", new BsonString(s.rotation().name()));
                    sites.add(sd);
                }
                d.put("sites", sites);
                d.put("active", new BsonInt32(e.active));
                d.put("partner", new org.bson.BsonBoolean(e.partner));
                d.put("state", new BsonString(e.state.name()));
                d.put("origin", new BsonString(e.origin.name()));
                if (e.reason != Reason.UNKNOWN) d.put("reason", new BsonString(e.reason.name()));
                if (e.village) d.put("village", new org.bson.BsonBoolean(true));
                if (e.prefab != null) d.put("prefab", new BsonString(e.prefab));
                if (e.step != 0) d.put("step", new BsonInt32(e.step));
                if (e.ground != Integer.MIN_VALUE) d.put("ground", new BsonInt32(e.ground));
                arr.add(d);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("version", new BsonInt32(2));
            doc.put("cellSize", new BsonInt32(WorldStationPlanner.CELL));
            doc.put("entries", arr);
            doc.put("portals", writePoints(portals));
            doc.put("cells", writePoints(cells));
            doc.put("landCells", writePoints(landCells));
            BsonArray ws = new BsonArray();
            for (Map.Entry<String, UUID> w : worlds.entrySet()) {
                BsonDocument d = new BsonDocument();
                d.put("world", new BsonString(w.getKey()));
                d.put("uuid", new BsonString(w.getValue().toString()));
                ws.add(d);
            }
            doc.put("worlds", ws);
            // written on the saving thread: the caller (often the world thread) never waits for the disk
            JsonFiles.write(f, doc.toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write generated-stations.json");
            WorldgenApi.telemetry().error("worldgen", e, null, "save");
        }
    }
}
