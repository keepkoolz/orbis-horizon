package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.joml.Vector3i;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;

/**
 * Registry of generated villages, hamlets and trapper cabins, persisted in generated-villages.json in the plugin data folder. Every method is
 * synchronized (chunk event thread, planner executor and world thread all call it). A change writes the file on the saving thread of
 * {@link JsonFiles}: no caller waits for the disk.
 */
final class GeneratedVillages {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final GeneratedVillages INSTANCE = new GeneratedVillages();
    private static final String FILE_NAME = "generated-villages.json";

    /** A village, a hamlet, or a trapper cabin (one building alone in a forest, see {@link CabinPlanner}). */
    enum Kind { VILLAGE, HAMLET, CABIN }

    enum State { PLANNED, BUILT, ABANDONED, REMOVED }

    /**
     * Why an entry was abandoned. UNKNOWN is the value of a file written before the reason was kept and of an entry that is not
     * abandoned.
     */
    enum Reason { OLD_TERRAIN, STRUCTURE, PLAYER_BUILD, GROUND_REFUSED, UNLOADED, ERROR, OTHER, UNKNOWN }

    /**
     * The reason an entry carries after a refusal: an error always wins, then a refusal for a construction (registry structure,
     * player build: never revived), then a refusal for old terrain on any site, else the latest refusal.
     */
    static Reason merge(Reason seen, Reason now) {
        if (now == Reason.ERROR || seen == Reason.ERROR) {
            return Reason.ERROR;
        }
        if (now == Reason.STRUCTURE || now == Reason.PLAYER_BUILD) {
            return now;
        }
        if (seen == Reason.STRUCTURE || seen == Reason.PLAYER_BUILD || seen == Reason.OLD_TERRAIN) {
            return seen;
        }
        return now;
    }

    /** The reasons for which an abandoned village is taken up again when the old terrain setting is on (a file without reason included). */
    static boolean revivable(Reason r) {
        return r == Reason.OLD_TERRAIN || r == Reason.UNKNOWN;
    }

    /** The suffix of the state text key of an abandoned entry for the reason, null when the reason has no text of its own. */
    static String reasonKey(Reason r) {
        return switch (r) {
            case OLD_TERRAIN -> "oldTerrain";
            case STRUCTURE -> "structure";
            case PLAYER_BUILD -> "playerBuild";
            case GROUND_REFUSED -> "groundRefused";
            case UNLOADED -> "unloaded";
            case ERROR -> "error";
            default -> null;
        };
    }

    /** One building already pasted: its world origin, rotation and the world cells of its NPC spawn points. */
    record Built(String type, String prefab, int x, int y, int z, Rotation rotation, List<Vector3i> npcPoints) {
    }

    /** One village or hamlet of a land cell: its candidate sites (x, z), the active one, the build step reached and its buildings. */
    static final class Entry {
        final String world;
        final int cellX;
        final int cellZ;
        final long seed;
        final List<int[]> sites;
        volatile int active;
        volatile Kind kind;
        volatile State state;
        volatile int step;
        volatile String name;
        /**
         * Position {x, z} of the balloon station that serves a village planned without its own station (it lay within BALLOON_SPACING
         * of the site); null for a village with its own station and for a hamlet. Kept for later use by the network, nothing reads it yet.
         */
        volatile int[] serving;
        /**
         * Position {x, z} of the station building of the layout at the active site, for a village with its own station; null until
         * known (see {@link GeneratedVillages#stationOf}). Persisted, and dropped when the entry changes site.
         */
        volatile int[] station;
        /** Position {x, z} of the temple portal this village was planned for; null for a village of a land cell. Never changes. */
        final int[] portal;
        /**
         * True for a hamlet planned because the cell drew a village and no site gave one: its layout is the hamlet one, whatever the cell
         * draws. Never changes.
         */
        final boolean fallback;
        /**
         * True for an entry planned by the administrator command on the block column of a player: it ignores every distance (to other
         * settlements, stations and cabins), is built on terrain explored before whatever the setting, and is never moved. Never changes.
         */
        volatile boolean forced;
        /**
         * True for a forced isolated dwelling asked as a witch house: it stays one whatever the biome of its site, before it is built
         * (once built, its building type says it). Never changes.
         */
        volatile boolean witch;
        /**
         * The biome (name without Tile. or Custom. prefix) at the centre of the active site, read when the site is chosen; null for an
         * entry saved without it, until its site is planned again.
         */
        volatile String biome;
        /**
         * Indexes in {@link #buildings} of the houses whose sign (for sale or villager) was placed to match the draw, or found already right.
         * A handled house is never touched again, so a sign taken away by a purchase does not come back. Guarded by the registry monitor.
         */
        final java.util.BitSet ownerSigns = new java.util.BitSet();
        /**
         * Indexes in {@link #buildings} of the buildings whose lodging pass is done (their locked doors found closed or closed once).
         * A handled building is never touched again. Guarded by the registry monitor.
         */
        final java.util.BitSet lodging = new java.util.BitSet();
        /**
         * Indexes in {@link #buildings} of the buildings whose locked doors the lodging pass has found closed or closed once. A door a
         * tenant leaves open afterwards stays open, even while a sign of the building still waits. Guarded by the registry monitor.
         */
        final java.util.BitSet lodgingDoors = new java.util.BitSet();
        /**
         * Houses the previous format recorded as handled, read at load and never written: a house for sale among them keeps whatever its
         * cell holds (a purchase leaves it empty), the others are processed again. Guarded by the registry monitor.
         */
        final java.util.BitSet legacyHandled = new java.util.BitSet();
        /** The reason of the abandon, or of the latest refusal of a site while the entry is planned. */
        volatile Reason reason = Reason.UNKNOWN;
        final List<Built> buildings = new CopyOnWriteArrayList<>();
        /** Keys (see VillageBuilder.key) of the planned buildings the plot decision dropped; empty until the decision is made. */
        final List<String> dropped = new CopyOnWriteArrayList<>();
        /** Ground level of each kept building plot by the same keys, recorded with the dropped ones and never recomputed. */
        final java.util.Map<String, Integer> grounds = new java.util.concurrent.ConcurrentHashMap<>();
        /**
         * Terrain heights sampled over the layout area by the planner, read by the construction. Written before plan; never
         * persisted.
         */
        transient volatile VillageBuilder.HeightGrid heights;
        /**
         * The layout while it is built; never persisted. Ownership token: null while the planner thread owns the site, set once
         * the world thread does. The planner writes it last, after every other field of the layout.
         */
        transient volatile VillagePlan plan;
        /** True for an entry created since the last load; never persisted. */
        transient volatile boolean thisSession;

        Entry(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites) {
            this(world, cellX, cellZ, seed, kind, sites, null, false);
        }

        Entry(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites, int[] portal, boolean fallback) {
            this.portal = portal;
            this.fallback = fallback;
            this.world = world;
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.seed = seed;
            this.kind = kind;
            this.sites = new ArrayList<>(sites);
            this.state = State.PLANNED;
        }
    }

    /** The steps in the order of the files written before the step was saved by name: a number in such a file is read through this table. */
    private static final String[] LEGACY_STEPS = {"LOAD", "PLOTS", "TREES", "ROADS", "BUILDINGS", "REGISTER", "DONE"};

    /**
     * The step to resume at: the saved name when the current steps know it, else the legacy number through {@link #LEGACY_STEPS}
     * (a number past the table is DONE). Returns the ordinal of the current VillageBuilder.Step.
     */
    static int stepFrom(String name, int legacy) {
        if (name != null) {
            try {
                return VillageBuilder.Step.valueOf(name).ordinal();
            } catch (IllegalArgumentException ignored) {
                // an unknown name falls back to the number
            }
        }
        String byNumber = LEGACY_STEPS[Math.max(0, Math.min(legacy, LEGACY_STEPS.length - 1))];
        return VillageBuilder.Step.valueOf(byNumber).ordinal();
    }

    /** The reason of a saved entry: UNKNOWN when the file has none or one this version does not know. */
    static Reason readReason(BsonDocument d) {
        if (d.containsKey("reason") && d.get("reason").isString()) {
            try {
                return Reason.valueOf(d.getString("reason").getValue());
            } catch (IllegalArgumentException ignored) {
                return Reason.UNKNOWN;
            }
        }
        return Reason.UNKNOWN;
    }

    /** The point {x, z} kept under the key, or null when the entry has none. */
    private static int[] readPoint(BsonDocument d, String key) {
        if (!d.containsKey(key) || !d.get(key).isDocument()) {
            return null;
        }
        BsonDocument p = d.getDocument(key);
        return new int[] {p.getInt32("x").getValue(), p.getInt32("z").getValue()};
    }

    private static BsonDocument pointDoc(int[] p) {
        BsonDocument d = new BsonDocument();
        d.put("x", new BsonInt32(p[0]));
        d.put("z", new BsonInt32(p[1]));
        return d;
    }

    private final List<Entry> entries = new ArrayList<>();
    private Path file;

    private GeneratedVillages() {}

    static GeneratedVillages get() { return INSTANCE; }

    /** Sets the data folder and replaces the content with the file's. An unreadable file is renamed .bad and never overwritten. */
    synchronized void load(Path dataDir) {
        // a write still waiting would overwrite what is read now
        JsonFiles.flush();
        file = dataDir.resolve(FILE_NAME);
        entries.clear();
        RumourSpots.refresh(entries);
        if (!Files.isRegularFile(file)) return;
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            List<Entry> read = new ArrayList<>();
            for (var v : doc.getArray("entries")) {
                BsonDocument d = v.asDocument();
                List<int[]> sites = new ArrayList<>();
                for (var sv : d.getArray("sites")) {
                    BsonDocument sd = sv.asDocument();
                    sites.add(new int[] {sd.getInt32("x").getValue(), sd.getInt32("z").getValue()});
                }
                if (sites.isEmpty()) throw new IllegalStateException("entry without site");
                Entry e = new Entry(d.getString("world").getValue(), d.getInt32("cellX").getValue(), d.getInt32("cellZ").getValue(),
                        d.get("seed").asNumber().longValue(), Kind.valueOf(d.getString("kind").getValue()), sites,
                        readPoint(d, "portal"), d.containsKey("fallback") && d.get("fallback").isBoolean() && d.getBoolean("fallback").getValue());
                e.forced = d.containsKey("forced") && d.get("forced").isBoolean() && d.getBoolean("forced").getValue();
                e.witch = d.containsKey("witch") && d.get("witch").isBoolean() && d.getBoolean("witch").getValue();
                if (d.containsKey("ownerSigns") && d.get("ownerSigns").isArray()) {
                    for (var hv : d.getArray("ownerSigns")) {
                        if (hv.isInt32() && hv.asInt32().getValue() >= 0) e.ownerSigns.set(hv.asInt32().getValue());
                    }
                }
                if (d.containsKey("lodging") && d.get("lodging").isArray()) {
                    for (var hv : d.getArray("lodging")) {
                        if (hv.isInt32() && hv.asInt32().getValue() >= 0) e.lodging.set(hv.asInt32().getValue());
                    }
                }
                if (d.containsKey("lodgingDoors") && d.get("lodgingDoors").isArray()) {
                    for (var hv : d.getArray("lodgingDoors")) {
                        if (hv.isInt32() && hv.asInt32().getValue() >= 0) e.lodgingDoors.set(hv.asInt32().getValue());
                    }
                }
                boolean legacyAll = d.containsKey("saleSigns") && d.get("saleSigns").isBoolean() && d.getBoolean("saleSigns").getValue();
                if (d.containsKey("saleHandled") && d.get("saleHandled").isArray()) {
                    for (var hv : d.getArray("saleHandled")) {
                        if (hv.isInt32() && hv.asInt32().getValue() >= 0) e.legacyHandled.set(hv.asInt32().getValue());
                    }
                }
                e.serving = readPoint(d, "serving");
                e.station = readPoint(d, "station");
                e.active = Math.max(0, Math.min(d.getInt32("active").getValue(), sites.size() - 1));
                e.state = State.valueOf(d.getString("state").getValue());
                e.step = stepFrom(d.containsKey("stepName") ? d.getString("stepName").getValue() : null, d.getInt32("step").getValue());
                if (d.containsKey("name")) e.name = d.getString("name").getValue();
                if (d.containsKey("biome") && d.get("biome").isString()) e.biome = d.getString("biome").getValue();
                e.reason = readReason(d);
                if (d.containsKey("dropped")) {
                    for (var dv : d.getArray("dropped")) e.dropped.add(dv.asString().getValue());
                }
                if (d.containsKey("grounds")) {
                    BsonDocument gd = d.getDocument("grounds");
                    for (String k : gd.keySet()) e.grounds.put(k, gd.getInt32(k).getValue());
                }
                for (var bv : d.getArray("buildings")) {
                    BsonDocument bd = bv.asDocument();
                    List<Vector3i> npc = new ArrayList<>();
                    for (var nv : bd.getArray("npcPoints")) {
                        BsonArray a = nv.asArray();
                        npc.add(new Vector3i(a.get(0).asInt32().getValue(), a.get(1).asInt32().getValue(), a.get(2).asInt32().getValue()));
                    }
                    e.buildings.add(new Built(bd.getString("type").getValue(), bd.getString("prefab").getValue(),
                            bd.getInt32("x").getValue(), bd.getInt32("y").getValue(), bd.getInt32("z").getValue(),
                            Rotation.valueOf(bd.getString("rotation").getValue()), npc));
                }
                if (legacyAll) e.legacyHandled.set(0, e.buildings.size());
                read.add(e);
            }
            entries.addAll(read);
            RumourSpots.refresh(entries);
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("generated-villages.json unreadable, registry empty");
            WorldgenApi.telemetry().error("worldgen", e, null, "load");
            entries.clear();
            RumourSpots.refresh(entries);
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                LOGGER.at(Level.WARNING).withCause(e2).log("Cannot rename generated-villages.json to .bad");
            }
        }
    }

    /** Adds a village or hamlet in state PLANNED, at step 0 on the first site, and saves. */
    synchronized Entry add(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites) {
        return add(world, cellX, cellZ, seed, kind, sites, null);
    }

    /** Same as the six-argument add, with the layout set before the entry is visible to other threads. */
    synchronized Entry add(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites, VillagePlan plan) {
        return add(world, cellX, cellZ, seed, kind, sites, plan, null);
    }

    /** Same as the seven-argument add, with the height grid of the layout area set before the layout. */
    synchronized Entry add(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites, VillagePlan plan,
                           VillageBuilder.HeightGrid heights) {
        return add(world, cellX, cellZ, seed, kind, sites, plan, heights, null, null, false);
    }

    /**
     * Same as the eight-argument add, with the station that serves a village planned without its own, the temple portal the village
     * is planned for (null for a land cell) and whether the hamlet is the fallback of a village draw.
     */
    synchronized Entry add(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites, VillagePlan plan,
                           VillageBuilder.HeightGrid heights, int[] serving, int[] portal, boolean fallback) {
        return add(world, cellX, cellZ, seed, kind, sites, plan, heights, serving, portal, fallback, null);
    }

    /** Same as the eleven-argument add, with the biome at the centre of the first site (null when unknown). */
    synchronized Entry add(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites, VillagePlan plan,
                           VillageBuilder.HeightGrid heights, int[] serving, int[] portal, boolean fallback, String biome) {
        return add(world, cellX, cellZ, seed, kind, sites, plan, heights, serving, portal, fallback, biome, false);
    }

    /** Same as the twelve-argument add, forced telling that the administrator command planned the entry (see {@link Entry#forced}). */
    synchronized Entry add(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites, VillagePlan plan,
                           VillageBuilder.HeightGrid heights, int[] serving, int[] portal, boolean fallback, String biome, boolean forced) {
        return add(world, cellX, cellZ, seed, kind, sites, plan, heights, serving, portal, fallback, biome, forced, false);
    }

    /** Same as the thirteen-argument add, witch telling that a forced dwelling is a witch house (see {@link Entry#witch}). */
    synchronized Entry add(String world, int cellX, int cellZ, long seed, Kind kind, List<int[]> sites, VillagePlan plan,
                           VillageBuilder.HeightGrid heights, int[] serving, int[] portal, boolean fallback, String biome, boolean forced,
                           boolean witch) {
        Entry e = new Entry(world, cellX, cellZ, seed, kind, sites, portal == null ? null : portal.clone(), fallback);
        e.forced = forced;
        e.witch = witch;
        e.biome = biome;
        e.serving = serving == null ? null : serving.clone();
        e.heights = heights;
        e.plan = plan;
        e.station = VillagePlanning.stationOf(plan);
        e.thisSession = true;
        entries.add(e);
        save();
        return e;
    }

    /** The entries of a world, in registration order. */
    synchronized List<Entry> entries(String world) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.world.equals(world)) out.add(e);
        }
        return out;
    }

    /**
     * The position (x, z) of the active site of the PLANNED or BUILT entries of a world, for the spacing of settlements. With
     * withStationOnly, the position of the station building of the villages with a station of their own (a hamlet has none, nor a
     * village served by another station), see {@link #stationOf}, for the spacing of the balloon stations.
     */
    synchronized List<int[]> positions(String world, boolean withStationOnly) {
        return positions(world, withStationOnly, null);
    }

    /** Same as the two-argument positions, leaving out the entry except (may be null). The cabins never count (see {@link #cabins}). */
    synchronized List<int[]> positions(String world, boolean withStationOnly, Entry except) {
        List<int[]> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e == except || !e.world.equals(world) || (e.state != State.PLANNED && e.state != State.BUILT) || e.kind == Kind.CABIN) continue;
            if (withStationOnly && !ownStation(e)) continue;
            int[] s = withStationOnly ? stationOf(e) : e.sites.get(e.active);
            if (s == null) continue;
            out.add(new int[] {s[0], s[1]});
        }
        return out;
    }

    /** Works out the station building of an entry from its seed and site (planner and terrain zone): set by the listener, null if unknown. */
    static volatile java.util.function.Function<Entry, int[]> stationResolver;

    /**
     * The position (x, z) of the station building of an entry that builds its own station: the station building already pasted, else
     * the one of its layout in memory, else the one saved with the entry. Null when none is known yet (see {@link #resolveStation}),
     * never the centre of the village.
     */
    static int[] stationOf(Entry e) {
        for (Built b : e.buildings) {
            if ("station".equals(b.type())) {
                return new int[] {b.x(), b.z()};
            }
        }
        int[] planned = VillagePlanning.stationOf(e.plan);
        if (planned != null) {
            return planned;
        }
        int[] saved = e.station;
        return saved == null ? null : saved.clone();
    }

    /** Sets the saved station building of an entry (null to forget it) and saves. */
    synchronized void setStation(Entry e, int[] station) {
        e.station = station == null ? null : station.clone();
        save();
    }

    /**
     * Works out the station building of an entry that builds its own station and has none known (an old file, a new site), by planning
     * its layout again with the same deterministic draw, and saves it. Never throws. Not under the registry lock: it plans.
     */
    void resolveStation(Entry e) {
        try {
            if (!ownStation(e) || stationOf(e) != null) return;
            java.util.function.Function<Entry, int[]> f = stationResolver;
            int[] at = f == null ? null : f.apply(e);
            if (at != null) setStation(e, at);
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(java.util.logging.Level.WARNING).withCause(ex).log("Generated village: station building not worked out");
        }
    }

    /** True for a village that builds its own station (not a hamlet, not a village served by a station of the network). */
    static boolean ownStation(Entry e) {
        return e.kind == Kind.VILLAGE && e.serving == null;
    }

    /** True for an entry that stands, or is to stand, on its site: PLANNED, BUILT, or abandoned after it wrote its ground (step > 0). */
    private static boolean stands(Entry e) {
        return e.state == State.PLANNED || e.state == State.BUILT || e.state == State.ABANDONED && e.step > 0;
    }

    /**
     * The settlements of a world that a balloon station planned later keeps StationClearance from: the PLANNED and BUILT hamlets and
     * villages without station of the world, each with its layout when it is in memory, and the cabins, each as the square of
     * {@link CabinSites#stationReach} around it (the station keeps CABIN_CLEARANCE from the cabin).
     */
    synchronized List<StationClearance.Settlement> settlements(String world) {
        return settlements(world, true);
    }

    /**
     * True for a cabin that may still give way to a station: PLANNED and nothing written (step 0, no building), with or without its
     * layout in memory (one without it checks its room from the stations when it is planned again).
     */
    static boolean yields(Entry e) {
        return e.kind == Kind.CABIN && e.state == State.PLANNED && e.step == 0 && e.buildings.isEmpty();
    }

    /** True when the registry holds a cabin of the land cell of the world, in any state: the cell never gets a second one. */
    synchronized boolean hasCabin(String world, int cellX, int cellZ) {
        for (Entry e : entries) {
            // a forced dwelling leaves its cell free for the usual planning, like a forced village
            if (e.kind == Kind.CABIN && !e.forced && e.cellX == cellX && e.cellZ == cellZ && e.world.equals(world)) return true;
        }
        return false;
    }

    /**
     * Same as the one-argument settlements, when withCabins is false without the cabins that may still give way (see {@link #yields}),
     * the others standing for the square of CABIN_HALF around them.
     */
    synchronized List<StationClearance.Settlement> settlements(String world, boolean withCabins) {
        List<StationClearance.Settlement> out = new ArrayList<>();
        for (Entry e : entries) {
            // an abandoned one that wrote its ground (step > 0) is still there to keep away from
            if (!e.world.equals(world) || !stands(e) || ownStation(e)) continue;
            int[] s = e.sites.get(e.active);
            if (e.kind == Kind.CABIN) {
                if (withCabins) {
                    out.add(new StationClearance.Settlement(s[0], s[1], null, CabinSites.stationReach()));
                } else if (!yields(e)) {
                    // a cabin that cannot give way any more keeps at least the room of a hamlet building from the station
                    out.add(new StationClearance.Settlement(s[0], s[1], null, CabinSites.CABIN_HALF));
                }
                continue;
            }
            int radius = e.kind == Kind.VILLAGE ? VillageSites.VILLAGE_RADIUS : VillageSites.HAMLET_RADIUS;
            out.add(new StationClearance.Settlement(s[0], s[1], e.plan, radius + VillagePlanning.OLD_REACH));
        }
        return out;
    }

    /**
     * The villages and hamlets of a world that a cabin keeps CABIN_CLEARANCE from: every one that stands (see {@link #stands}), with its
     * layout when it is in memory, else the square of its radius plus OLD_REACH around its site.
     */
    synchronized List<StationClearance.Settlement> areas(String world) {
        List<StationClearance.Settlement> out = new ArrayList<>();
        for (Entry e : entries) {
            if (!e.world.equals(world) || !stands(e) || e.kind == Kind.CABIN) continue;
            int[] s = e.sites.get(e.active);
            int radius = e.kind == Kind.VILLAGE ? VillageSites.VILLAGE_RADIUS : VillageSites.HAMLET_RADIUS;
            out.add(new StationClearance.Settlement(s[0], s[1], e.plan, radius + VillagePlanning.OLD_REACH));
        }
        return out;
    }

    /** The positions {x, z} of the active site of the cabins of a world that stand (see {@link #stands}), the entry except left out (may be null). */
    synchronized List<int[]> cabins(String world, Entry except) {
        List<int[]> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e == except || !e.world.equals(world) || !stands(e) || e.kind != Kind.CABIN) continue;
            int[] s = e.sites.get(e.active);
            out.add(new int[] {s[0], s[1]});
        }
        return out;
    }

    /**
     * True for an entry a temple portal may take the room of: a village or hamlet of a land cell that is PLANNED, has its layout (the
     * world thread owns it) and has written nothing (step 0 is the load step, nothing built). A builder that is already running in its
     * load step does not count: it stops by itself when its site changes (see VillageBuilder). Built and started entries never move.
     */
    static boolean displaceable(Entry e) {
        return e.state == State.PLANNED && e.portal == null && !e.forced && e.plan != null && e.step == 0 && e.buildings.isEmpty();
    }

    /** Sets the station that serves the entry (null for its own station) and saves. */
    synchronized void setServing(Entry e, int[] serving) {
        e.serving = serving == null ? null : serving.clone();
        save();
    }

    /**
     * Forgets an entry, whatever its state, and saves. The entry is first set to ABANDONED, so that a thread still holding it never
     * decides or builds it.
     */
    synchronized void forget(Entry e) {
        e.state = State.ABANDONED;
        if (entries.remove(e)) save();
    }

    /** Forgets every entry of a world (the world was recreated under the same name), each set to ABANDONED first, and saves. */
    synchronized void forgetWorld(String world) {
        boolean changed = false;
        for (java.util.Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (e.world.equals(world)) {
                e.state = State.ABANDONED;
                it.remove();
                changed = true;
            }
        }
        if (changed) save();
    }

    /** True when a village or hamlet of the world is PLANNED. Does not copy the registry. */
    synchronized boolean hasPlanned(String world) {
        for (Entry e : entries) {
            if (e.state == State.PLANNED && e.world.equals(world)) return true;
        }
        return false;
    }

    synchronized void setStep(Entry e, int step) {
        e.step = step;
        save();
    }

    /** Sets the biome at the centre of the active site and saves. */
    synchronized void setBiome(Entry e, String biome) {
        e.biome = biome;
        save();
    }

    synchronized void setName(Entry e, String name) {
        e.name = name;
        save();
    }

    synchronized void setKind(Entry e, Kind k) {
        e.kind = k;
        save();
    }

    /** Records the keys of the dropped buildings and the ground level of the kept ones, replacing any earlier record, and saves. */
    synchronized void setPlots(Entry e, List<String> dropped, java.util.Map<String, Integer> grounds) {
        List<String> keys = new ArrayList<>(dropped);
        java.util.Map<String, Integer> levels = new java.util.HashMap<>(grounds);
        e.dropped.clear();
        e.dropped.addAll(keys);
        e.grounds.clear();
        e.grounds.putAll(levels);
        save();
    }

    synchronized void setState(Entry e, State s) {
        e.state = s;
        if (s != State.ABANDONED) {
            e.reason = Reason.UNKNOWN;
        }
        save();
    }

    /** Keeps the reason of a refused site in memory, without saving: it is written with the abandon. */
    synchronized void note(Entry e, Reason r) {
        e.reason = merge(e.reason, r);
    }

    /** Abandons an entry for a reason (merged with the refusals already noted, see {@link #merge}) and saves. */
    synchronized void abandon(Entry e, Reason r) {
        e.reason = merge(e.reason, r);
        e.state = State.ABANDONED;
        save();
    }

    /**
     * Puts an abandoned entry back to PLANNED on the site of index active, at step 0, without layout (the planner thread plans it
     * again), and saves. Callers run on the world thread.
     */
    synchronized void revive(Entry e, int active) {
        e.active = Math.max(0, Math.min(active, e.sites.size() - 1));
        e.step = 0;
        e.plan = null;
        e.heights = null;
        e.dropped.clear();
        e.grounds.clear();
        e.reason = Reason.UNKNOWN;
        e.serving = null;
        e.station = null;
        e.biome = null;
        e.kind = drawnKind(e);
        e.state = State.PLANNED;
        save();
    }

    /**
     * True when the layout of an entry is the village one: the village of a portal always, a land cell when it draws a village and the
     * entry is not the hamlet planned in place of it. Never for a cabin.
     */
    static boolean plansVillage(Entry e) {
        if (e.kind == Kind.CABIN) {
            return false;
        }
        // a forced entry has no draw: it asked for a village unless it is marked as a hamlet layout (fallback)
        return e.portal != null || !e.fallback && (e.forced || VillagePlanning.drawsVillage(e.seed, e.cellX, e.cellZ));
    }

    /** The kind the cell draws for an entry (a village turned into a hamlet on one site is drawn again on the next). A cabin stays a cabin. */
    static Kind drawnKind(Entry e) {
        if (e.kind == Kind.CABIN) {
            return Kind.CABIN;
        }
        return plansVillage(e) ? Kind.VILLAGE : Kind.HAMLET;
    }

    /**
     * The kind after a layout is planned again: the layout's own kind, except a village layout of an entry saved as a hamlet, which
     * stays a hamlet (its station plot was dropped on this site).
     */
    static Kind kindAfterReplan(Kind saved, boolean drawnVillage, boolean planVillage) {
        return saved == Kind.HAMLET && drawnVillage && planVillage ? Kind.HAMLET : planVillage ? Kind.VILLAGE : Kind.HAMLET;
    }

    /** Marks the houses of these building indexes as handled (sign placed or already right) and saves. */
    synchronized void markOwnerSigns(Entry e, java.util.Collection<Integer> indexes) {
        if (indexes.isEmpty()) return;
        for (int i : indexes) e.ownerSigns.set(i);
        save();
    }

    /** A copy of the house indexes the previous format recorded as handled (memory only). */
    synchronized java.util.BitSet legacyHandled(Entry e) {
        return (java.util.BitSet) e.legacyHandled.clone();
    }

    /** A copy of the handled house indexes of the entry. */
    synchronized java.util.BitSet ownerSigns(Entry e) {
        return (java.util.BitSet) e.ownerSigns.clone();
    }

    /** Marks the buildings of these indexes as handled by the lodging pass and saves. */
    synchronized void markLodging(Entry e, java.util.Collection<Integer> indexes) {
        if (indexes.isEmpty()) return;
        for (int i : indexes) e.lodging.set(i);
        save();
    }

    /** Marks the buildings of these indexes as having their doors handled by the lodging pass and saves. */
    synchronized void markLodgingDoors(Entry e, java.util.Collection<Integer> indexes) {
        if (indexes.isEmpty()) return;
        for (int i : indexes) e.lodgingDoors.set(i);
        save();
    }

    /** A copy of the building indexes whose doors the lodging pass has handled. */
    synchronized java.util.BitSet lodgingDoors(Entry e) {
        return (java.util.BitSet) e.lodgingDoors.clone();
    }

    /** A copy of the building indexes the lodging pass has handled. */
    synchronized java.util.BitSet lodging(Entry e) {
        return (java.util.BitSet) e.lodging.clone();
    }

    synchronized void addBuilt(Entry e, Built b) {
        e.buildings.add(b);
        save();
    }

    /** Moves the entry to its next site, step back to 0, and saves. False, with nothing changed, when no site is left. */
    synchronized boolean advance(Entry e) {
        if (e.active + 1 >= e.sites.size()) return false;
        e.active++;
        e.step = 0;
        e.plan = null;
        e.heights = null;
        e.dropped.clear();
        e.grounds.clear();
        e.serving = null;
        e.station = null;
        e.biome = null;
        e.ownerSigns.clear();
        e.lodging.clear();
        e.lodgingDoors.clear();
        e.legacyHandled.clear();
        e.kind = drawnKind(e);
        save();
        return true;
    }

    private void save() {
        RumourSpots.refresh(entries);
        Path f = file;
        if (f == null) return;
        try {
            BsonArray arr = new BsonArray();
            for (Entry e : entries) {
                BsonDocument d = new BsonDocument();
                d.put("world", new BsonString(e.world));
                d.put("cellX", new BsonInt32(e.cellX));
                d.put("cellZ", new BsonInt32(e.cellZ));
                d.put("seed", new BsonInt64(e.seed));
                d.put("kind", new BsonString(e.kind.name()));
                d.put("state", new BsonString(e.state.name()));
                d.put("step", new BsonInt32(e.step));
                d.put("stepName", new BsonString(VillageBuilder.Step.values()[Math.max(0, Math.min(e.step, VillageBuilder.Step.DONE.ordinal()))].name()));
                d.put("active", new BsonInt32(e.active));
                if (e.name != null) d.put("name", new BsonString(e.name));
                String biome = e.biome;
                if (biome != null) d.put("biome", new BsonString(biome));
                if (e.reason != Reason.UNKNOWN) d.put("reason", new BsonString(e.reason.name()));
                int[] serving = e.serving;
                if (serving != null) d.put("serving", pointDoc(serving));
                int[] station = e.station;
                if (station != null) d.put("station", pointDoc(station));
                if (e.portal != null) d.put("portal", pointDoc(e.portal));
                if (e.fallback) d.put("fallback", new BsonBoolean(true));
                if (e.forced) d.put("forced", new BsonBoolean(true));
                if (e.witch) d.put("witch", new BsonBoolean(true));
                if (!e.ownerSigns.isEmpty()) {
                    BsonArray handled = new BsonArray();
                    for (int i = e.ownerSigns.nextSetBit(0); i >= 0; i = e.ownerSigns.nextSetBit(i + 1)) handled.add(new BsonInt32(i));
                    d.put("ownerSigns", handled);
                }
                if (!e.lodging.isEmpty()) {
                    BsonArray handled = new BsonArray();
                    for (int i = e.lodging.nextSetBit(0); i >= 0; i = e.lodging.nextSetBit(i + 1)) handled.add(new BsonInt32(i));
                    d.put("lodging", handled);
                }
                if (!e.lodgingDoors.isEmpty()) {
                    BsonArray handled = new BsonArray();
                    for (int i = e.lodgingDoors.nextSetBit(0); i >= 0; i = e.lodgingDoors.nextSetBit(i + 1)) handled.add(new BsonInt32(i));
                    d.put("lodgingDoors", handled);
                }
                BsonArray dropped = new BsonArray();
                for (String k : e.dropped) dropped.add(new BsonString(k));
                d.put("dropped", dropped);
                BsonDocument grounds = new BsonDocument();
                for (var g : e.grounds.entrySet()) grounds.put(g.getKey(), new BsonInt32(g.getValue()));
                d.put("grounds", grounds);
                BsonArray sites = new BsonArray();
                for (int[] s : e.sites) {
                    BsonDocument sd = new BsonDocument();
                    sd.put("x", new BsonInt32(s[0]));
                    sd.put("z", new BsonInt32(s[1]));
                    sites.add(sd);
                }
                d.put("sites", sites);
                BsonArray buildings = new BsonArray();
                for (Built b : e.buildings) {
                    BsonDocument bd = new BsonDocument();
                    bd.put("type", new BsonString(b.type()));
                    bd.put("prefab", new BsonString(b.prefab()));
                    bd.put("x", new BsonInt32(b.x()));
                    bd.put("y", new BsonInt32(b.y()));
                    bd.put("z", new BsonInt32(b.z()));
                    bd.put("rotation", new BsonString(b.rotation().name()));
                    BsonArray npc = new BsonArray();
                    for (Vector3i p : b.npcPoints()) {
                        BsonArray a = new BsonArray();
                        a.add(new BsonInt32(p.x()));
                        a.add(new BsonInt32(p.y()));
                        a.add(new BsonInt32(p.z()));
                        npc.add(a);
                    }
                    bd.put("npcPoints", npc);
                    buildings.add(bd);
                }
                d.put("buildings", buildings);
                arr.add(d);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("version", new BsonInt32(1));
            doc.put("entries", arr);
            // written on the saving thread: the caller (often the world thread) never waits for the disk
            JsonFiles.write(f, doc.toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write generated-villages.json");
            WorldgenApi.telemetry().error("worldgen", e, null, "save");
        }
    }
}
