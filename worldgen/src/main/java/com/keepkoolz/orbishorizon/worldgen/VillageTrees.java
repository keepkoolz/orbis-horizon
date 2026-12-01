package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The small game trees that decorate a village. The catalog lists tree prefabs (stages 0 and 1 of the game's own trees) per group of
 * biomes, the planner picks free cells of the village area away from roads, buildings, anchors and the flight path of the station,
 * and the builder pastes the prefab on the ground of each cell. Planning is pure: the same plan and seed give the same trees.
 */
final class VillageTrees {
    /** Trees per thousand free cells when the catalog does not say, and the most trees of one village. */
    static final int DEFAULT_PER_THOUSAND = 2;
    static final int DEFAULT_MAX = 10;
    /** Distance, in blocks, a trunk keeps from a road cell, from an anchor and from the footprint of a building (at least). */
    static final int ROAD_CLEAR = 3;
    static final int ANCHOR_CLEAR = 4;
    static final int FOOTPRINT_CLEAR = PlotGround.STREET_MARGIN + 1;
    /** Distance a canopy keeps from the footprint of a building, past its radius. */
    static final int CANOPY_CLEAR = 2;
    /** Distance of a tree, canopy edge included, from the footprint of the station: the balloon flies in over it. */
    static final int STATION_CLEAR = 8;
    /** Distance between two trunks. */
    static final int SPACING = 6;
    /** Radius used to count the cells that are free. */
    static final int COUNT_RADIUS = 3;

    private VillageTrees() {
    }

    /** A group of biomes and the prefabs (relative to Server/Prefabs/) of the trees that grow there. */
    record Group(Set<String> biomes, List<String> prefabs) {
    }

    /** The trees of the catalog: how many per thousand free cells, the most per village and the groups. No group, no tree. */
    record Catalog(int perThousand, int max, List<Group> groups) {
        static final Catalog NONE = new Catalog(0, 0, List.of());

        /** The prefabs of the group that holds the biome, empty when none does. */
        List<String> prefabsFor(String biome) {
            for (Group g : groups) {
                if (g.biomes().contains(biome)) {
                    return g.prefabs();
                }
            }
            return List.of();
        }
    }

    /** Highest block row above the anchor (the cell over the ground) that counts as low: the ground, the trunk and the low branches and leaves. */
    static final int LOW_ROWS = 3;

    /**
     * The extent of a tree prefab, in the paste frame: the largest horizontal distance of a block from the anchor, the heights, the
     * number of blocks, the distinct columns {dx, dz} of all its blocks and of its low blocks (rows from the roots to LOW_ROWS above the
     * anchor, that is up to 4 blocks above the ground). Without the columns (null) the whole square of the radius stands for both.
     */
    record Template(String prefab, int radius, int minY, int maxY, int blocks, List<int[]> all, List<int[]> low) {
        Template(String prefab, int radius, int minY, int maxY) {
            this(prefab, radius, minY, maxY, (2 * radius + 1) * (2 * radius + 1), null, null);
        }

        /** The columns of the tree at the origin column, turned by the rotation. */
        List<int[]> columns(boolean lowOnly, Rotation rotation) {
            List<int[]> src = lowOnly ? low : all;
            if (src == null) {
                src = new ArrayList<>();
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        src.add(new int[] {dx, dz});
                    }
                }
            }
            List<int[]> out = new ArrayList<>(src.size());
            for (int[] c : src) {
                org.joml.Vector3i v = rotation.rotateYaw(new org.joml.Vector3i(c[0], 0, c[1]), new org.joml.Vector3i());
                out.add(new int[] {v.x, v.z});
            }
            return out;
        }
    }

    /** One tree to paste: prefab, trunk column and rotation. */
    record Tree(String prefab, int x, int z, Rotation rotation) {
    }

    /** Parses the "trees" object of the catalog. Throws IllegalArgumentException naming the field. */
    static Catalog parse(BsonDocument d) {
        int perThousand = number(d, "density", DEFAULT_PER_THOUSAND);
        int max = number(d, "max", DEFAULT_MAX);
        if (perThousand < 0 || perThousand > 1000 || max < 0) {
            throw new IllegalArgumentException("trees: density must be between 0 and 1000 and max must not be negative");
        }
        List<Group> groups = new ArrayList<>();
        if (d.containsKey("groups")) {
            if (!d.get("groups").isArray()) {
                throw new IllegalArgumentException("trees: groups must be an array");
            }
            for (BsonValue v : d.getArray("groups")) {
                BsonDocument g = v.asDocument();
                groups.add(new Group(Set.copyOf(strings(g, "biomes")), List.copyOf(strings(g, "prefabs"))));
            }
        }
        return new Catalog(perThousand, max, List.copyOf(groups));
    }

    private static int number(BsonDocument d, String field, int fallback) {
        if (!d.containsKey(field)) {
            return fallback;
        }
        if (!d.get(field).isNumber()) {
            throw new IllegalArgumentException("trees: " + field + " must be a number");
        }
        return d.get(field).asNumber().intValue();
    }

    private static List<String> strings(BsonDocument d, String field) {
        if (!d.containsKey(field) || !d.get(field).isArray()) {
            throw new IllegalArgumentException("trees: " + field + " missing or not an array");
        }
        List<String> out = new ArrayList<>();
        BsonArray a = d.getArray(field);
        for (BsonValue v : a) {
            if (!v.isString()) {
                throw new IllegalArgumentException("trees: " + field + " must hold strings");
            }
            out.add(v.asString().getValue());
        }
        return out;
    }

    /** Reads the extent of a tree prefab from its JSON (anchor removed, Empty blocks ignored). Throws on an unreadable prefab. */
    static Template read(String prefab, String json) {
        BsonDocument doc = BsonDocument.parse(json);
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        int radius = 0;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int blocks = 0;
        Set<Long> all = new LinkedHashSet<>();
        Set<Long> low = new LinkedHashSet<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            if ("Empty".equals(b.getString("name").getValue())) {
                continue;
            }
            int x = b.getNumber("x").intValue() - ax;
            int y = b.getNumber("y").intValue() - ay;
            int z = b.getNumber("z").intValue() - az;
            radius = Math.max(radius, Math.max(Math.abs(x), Math.abs(z)));
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            blocks++;
            all.add(column(x, z));
            if (y <= LOW_ROWS) {
                low.add(column(x, z));
            }
        }
        if (minY == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("no block");
        }
        return new Template(prefab, radius, minY, maxY, blocks, unpack(all), unpack(low));
    }

    private static List<int[]> unpack(Set<Long> columns) {
        List<int[]> out = new ArrayList<>();
        for (long k : columns) {
            out.add(new int[] {(int) (k >> 32), (int) k});
        }
        return out;
    }

    private static long hash(long seed, int x, int z, int salt) {
        return VillageVariety.mix(seed, x, z, 0x77EE00L + salt);
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /**
     * Plans the trees of a village. kept tells which buildings of the plan stand, roads are the road cells that are painted, biome the
     * biome name of the village and templates the extent of each prefab of the catalog. A tree needs, for its radius r: its canopy
     * inside the bounds of the plan, a trunk ROAD_CLEAR from every road cell and ANCHOR_CLEAR from every anchor, the footprint of a
     * building at max(FOOTPRINT_CLEAR, r + CANOPY_CLEAR), the footprint of the station at STATION_CLEAR + r, and SPACING from another
     * tree. In a hamlet the canopy also stays within PlotGround.REACH of a building or a road cell ({@link #band}). The count is the catalog density over the cells that are free for a small tree, capped by the catalog.
     */
    static List<Tree> plan(VillagePlan plan, boolean[] kept, List<VillagePlan.RoadCell> roads, long seed, String biome, Catalog catalog,
                           Map<String, Template> templates) {
        List<String> prefabs = new ArrayList<>();
        for (String p : catalog.prefabsFor(biome)) {
            if (templates.containsKey(p)) {
                prefabs.add(p);
            }
        }
        if (prefabs.isEmpty() || catalog.max() == 0 || catalog.perThousand() == 0) {
            return List.of();
        }
        Set<Long> nearRoad = new HashSet<>();
        for (VillagePlan.RoadCell c : roads) {
            for (int dx = -ROAD_CLEAR + 1; dx <= ROAD_CLEAR - 1; dx++) {
                for (int dz = -ROAD_CLEAR + 1; dz <= ROAD_CLEAR - 1; dz++) {
                    nearRoad.add(column(c.x() + dx, c.z() + dz));
                }
            }
        }
        Set<Long> beside = new HashSet<>();
        for (VillagePlan.RoadCell c : roads) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    beside.add(column(c.x() + dx, c.z() + dz));
                }
            }
        }
        List<VillagePlan.Placed> standing = new ArrayList<>();
        for (int i = 0; i < plan.buildings().size(); i++) {
            if (kept == null || kept[i]) {
                standing.add(plan.buildings().get(i));
            }
        }
        Set<Long> band = plan.village() ? null : band(standing, roads);
        int count = 0;
        List<int[]> cells = new ArrayList<>();
        for (int x = plan.minX(); x <= plan.maxX(); x++) {
            for (int z = plan.minZ(); z <= plan.maxZ(); z++) {
                cells.add(new int[] {x, z});
                if ((band == null || band.contains(column(x, z))) && free(plan, standing, nearRoad, x, z, COUNT_RADIUS)) {
                    count++;
                }
            }
        }
        int wanted = Math.min(catalog.max(), (int) Math.round(count * catalog.perThousand() / 1000.0));
        cells.sort(Comparator.<int[]>comparingLong(c -> hash(seed, c[0], c[1], 0)).thenComparingInt(c -> c[0]).thenComparingInt(c -> c[1]));
        List<Tree> out = new ArrayList<>();
        for (int[] c : cells) {
            if (out.size() >= wanted) {
                break;
            }
            long h = hash(seed, c[0], c[1], 1);
            String prefab = prefabs.get((int) Long.remainderUnsigned(h, prefabs.size()));
            Template t = templates.get(prefab);
            Rotation rotation = Rotation.VALUES[(int) Long.remainderUnsigned(h >>> 7, Rotation.VALUES.length)];
            if (!free(plan, standing, nearRoad, c[0], c[1], 0) || !fits(plan, standing, beside, band, c[0], c[1], t, rotation)) {
                continue;
            }
            boolean apart = true;
            for (Tree o : out) {
                if (Math.max(Math.abs(o.x() - c[0]), Math.abs(o.z() - c[1])) < SPACING) {
                    apart = false;
                    break;
                }
            }
            if (apart) {
                out.add(new Tree(prefab, c[0], c[1], rotation));
            }
        }
        return List.copyOf(out);
    }

    /**
     * True when the whole tree fits, every column of every block of its prefab (turned by the rotation): inside the bounds of the plan,
     * at CANOPY_CLEAR from every building, at STATION_CLEAR from the station, and for the low columns (trunk, low branches and leaves,
     * up to 4 blocks above the ground) at FOOTPRINT_CLEAR from every building, not on or beside a road cell and two blocks from an anchor.
     * The trunk column itself also passes {@link #free}.
     */
    static boolean fits(VillagePlan plan, List<VillagePlan.Placed> standing, Set<Long> besideRoad, Set<Long> band, int x, int z, Template t,
                        Rotation rotation) {
        int lowCount = t.low() == null ? -1 : t.low().size();
        java.util.Set<Long> low = new HashSet<>();
        for (int[] c : t.columns(true, rotation)) {
            low.add(column(c[0], c[1]));
        }
        for (int[] c : t.columns(false, rotation)) {
            int cx = x + c[0], cz = z + c[1];
            if (cx < plan.minX() || cx > plan.maxX() || cz < plan.minZ() || cz > plan.maxZ() || band != null && !band.contains(column(cx, cz))) {
                return false;
            }
            boolean isLow = lowCount < 0 || low.contains(column(c[0], c[1]));
            if (isLow && besideRoad.contains(column(cx, cz))) {
                return false;
            }
            for (VillagePlan.Placed b : standing) {
                int dx = Math.max(Math.max(b.minX() - cx, cx - b.maxX()), 0);
                int dz = Math.max(Math.max(b.minZ() - cz, cz - b.maxZ()), 0);
                int d = Math.max(dx, dz);
                int clear = "station".equals(b.type()) ? STATION_CLEAR : isLow ? FOOTPRINT_CLEAR : CANOPY_CLEAR;
                if (d < clear) {
                    return false;
                }
                if (isLow && Math.abs(cx - b.anchorX()) < 2 && Math.abs(cz - b.anchorZ()) < 2) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The columns within PlotGround.REACH of a standing building or a road cell: the only ones a tree of a hamlet may cover, so that
     * the clearance a hamlet keeps from a station (see StationClearance) holds for its trees too.
     */
    static Set<Long> band(List<VillagePlan.Placed> standing, List<VillagePlan.RoadCell> roads) {
        int reach = PlotGround.REACH;
        Set<Long> out = new HashSet<>();
        for (VillagePlan.Placed b : standing) {
            for (int x = b.minX() - reach; x <= b.maxX() + reach; x++) {
                for (int z = b.minZ() - reach; z <= b.maxZ() + reach; z++) {
                    out.add(column(x, z));
                }
            }
        }
        for (VillagePlan.RoadCell c : roads) {
            for (int x = c.x() - reach; x <= c.x() + reach; x++) {
                for (int z = c.z() - reach; z <= c.z() + reach; z++) {
                    out.add(column(x, z));
                }
            }
        }
        return out;
    }

    /** True when a tree of the radius can stand with its trunk on the column (the quick test that also counts the free cells). */
    static boolean free(VillagePlan plan, List<VillagePlan.Placed> standing, Set<Long> nearRoad, int x, int z, int radius) {
        if (x - radius < plan.minX() || x + radius > plan.maxX() || z - radius < plan.minZ() || z + radius > plan.maxZ()) {
            return false;
        }
        if (nearRoad.contains(column(x, z))) {
            return false;
        }
        for (VillagePlan.Placed b : standing) {
            if (Math.abs(x - b.anchorX()) < ANCHOR_CLEAR && Math.abs(z - b.anchorZ()) < ANCHOR_CLEAR) {
                return false;
            }
            int clear = "station".equals(b.type()) ? STATION_CLEAR + radius : Math.max(FOOTPRINT_CLEAR, radius + CANOPY_CLEAR);
            int dx = Math.max(Math.max(b.minX() - x, x - b.maxX()), 0);
            int dz = Math.max(Math.max(b.minZ() - z, z - b.maxZ()), 0);
            if (Math.max(dx, dz) < clear) {
                return false;
            }
        }
        return true;
    }

    /** The distinct prefabs of a catalog, in order. */
    static Set<String> prefabsOf(Catalog c) {
        Set<String> out = new LinkedHashSet<>();
        for (Group g : c.groups()) {
            out.addAll(g.prefabs());
        }
        return out;
    }
}
