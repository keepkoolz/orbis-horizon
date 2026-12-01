package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;

/**
 * Paints village roads the way the game's Path brush does: a patterned ground on the road, an outline of blocks
 * beside it, foliage above the outline and half blocks where the road climbs a step. Pure computation on a
 * column view, so it can be tested without a world.
 */
final class PathPainter {
    private static final String EMPTY = "Empty";
    /** Highest stack of removable blocks (a tree) cleared above a road column. */
    private static final int MAX_CLEAR_HEIGHT = 16;

    private PathPainter() {
    }

    /** Read access to the ground. surfaceY is the last solid block that is not removable vegetation, blockAt gives "Empty" for air. */
    interface ColumnView {
        int surfaceY(int x, int z);

        String blockAt(int x, int y, int z);

        /** False when the cell lies in a section that is not loaded (blockAt then reads "Empty"). */
        default boolean loaded(int x, int y, int z) {
            return true;
        }

        /** True when the cell holds water (false for a view that does not know). */
        default boolean water(int x, int y, int z) {
            return false;
        }

        /**
         * True when the column holds a structure block (see {@link Structures}) from its ground level up to the top of the scan of the ground:
         * the earthworks never write such a column.
         */
        default boolean structure(int x, int z) {
            int s = surfaceY(x, z);
            return Structures.column(this, x, z, s, s + WorldColumns.SCAN_UP);
        }
    }

    record BlockWrite(int x, int y, int z, String block) {
    }

    private record Pos(int x, int y, int z) {
    }

    /** An outline column: the style that reaches it and its distance (in blocks) to the road edge. */
    private record Outline(String style, int distance) {
    }

    static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static int keyX(long k) {
        return (int) (k >> 32);
    }

    private static int keyZ(long k) {
        return (int) k;
    }

    /** A rectangle of columns (inclusive bounds): the part of the network painted in one go. */
    record Region(int minX, int maxX, int minZ, int maxZ) {
        boolean has(long k) {
            int x = keyX(k);
            int z = keyZ(k);
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }

    private static boolean in(Region region, long k) {
        return region == null || region.has(k);
    }

    /**
     * The block writes that paint the road cells. Columns in protectedColumns (building cells) are never written.
     * Draws come from a generator seeded by the seed and the column, so the result does not depend on cell order.
     */
    static List<BlockWrite> paint(List<VillagePlan.RoadCell> cells, Map<String, VillageCatalog.PathStyle> styles,
                                  Set<Long> protectedColumns, ColumnView view, long seed) {
        return prepare(cells, styles, protectedColumns).paint(view, seed, null);
    }

    /** The road network, ready to be painted region by region (no read of the ground yet). */
    static Painter prepare(List<VillagePlan.RoadCell> cells, Map<String, VillageCatalog.PathStyle> styles, Set<Long> protectedColumns) {
        // Road columns by key, sorted so ties between styles resolve the same way whatever the input order.
        TreeMap<Long, VillageCatalog.PathStyle> road = new TreeMap<>();
        TreeMap<Long, String> roadNames = new TreeMap<>();
        for (VillagePlan.RoadCell c : cells) {
            VillageCatalog.PathStyle style = styles.get(c.style());
            if (style == null) {
                continue;
            }
            long k = key(c.x(), c.z());
            if (roadNames.get(k) == null || c.style().compareTo(roadNames.get(k)) < 0) {
                road.put(k, style);
                roadNames.put(k, c.style());
            }
        }
        return new Painter(road, roadNames, styles, protectedColumns);
    }

    /**
     * A road network that is painted one region at a time, so the work can be spread over ticks. Painting a region reads and writes
     * only the columns of that region, and painting again over what was painted gives the same result: the half blocks it laid are not
     * taken for ground, and the draws come from the seed and the column.
     */
    static final class Painter {
        private final TreeMap<Long, VillageCatalog.PathStyle> road;
        private final Map<String, VillageCatalog.PathStyle> styles;
        private final Set<Long> protectedColumns;
        private final Map<Long, Outline> outline;
        private final Set<String> halfBlocks = new java.util.HashSet<>();

        private Painter(TreeMap<Long, VillageCatalog.PathStyle> road, TreeMap<Long, String> roadNames, Map<String, VillageCatalog.PathStyle> styles,
                        Set<Long> protectedColumns) {
            this.road = road;
            this.styles = styles;
            this.protectedColumns = protectedColumns;
            this.outline = outlineOf(road, roadNames, protectedColumns);
            for (VillageCatalog.PathStyle s : styles.values()) {
                halfBlocks.addAll(s.halfBlocks());
            }
        }

        /** The regions of size x size columns that hold a road or an outline column, in a fixed order. */
        List<Region> regions(int size) {
            java.util.TreeSet<Long> ids = new java.util.TreeSet<>();
            for (long k : road.keySet()) {
                ids.add(key(Math.floorDiv(keyX(k), size), Math.floorDiv(keyZ(k), size)));
            }
            for (long k : outline.keySet()) {
                ids.add(key(Math.floorDiv(keyX(k), size), Math.floorDiv(keyZ(k), size)));
            }
            List<Region> out = new ArrayList<>();
            for (long id : ids) {
                int rx = keyX(id) * size;
                int rz = keyZ(id) * size;
                out.add(new Region(rx, rx + size - 1, rz, rz + size - 1));
            }
            return out;
        }

        /** The writes of the columns of a region (all the columns when null). */
        List<BlockWrite> paint(ColumnView ground, long seed, Region region) {
            ColumnView view = halfBlocks.isEmpty() ? ground : new ColumnView() {
                @Override
                public int surfaceY(int x, int z) {
                    int y = ground.surfaceY(x, z);
                    return halfBlocks.contains(ground.blockAt(x, y, z)) ? y - 1 : y;
                }

                @Override
                public String blockAt(int x, int y, int z) {
                    return ground.blockAt(x, y, z);
                }

                @Override
                public boolean loaded(int x, int y, int z) {
                    return ground.loaded(x, y, z);
                }

                @Override
                public boolean structure(int x, int z) {
                    return ground.structure(x, z);
                }
            };
            Map<Pos, BlockWrite> writes = new LinkedHashMap<>();
            Map<Long, Integer> surface = new HashMap<>();
            for (long k : road.keySet()) {
                if (!protectedColumns.contains(k) && in(region, k)) {
                    paintRoadColumn(k, road.get(k), view, seed, writes, surface);
                }
            }
            paintHalfBlocks(road, protectedColumns, view, seed, writes, surface, region);
            paintOutline(outline, styles, view, seed, writes, surface, region);
            replant(road, outline, protectedColumns, view, seed, writes, surface, region);
            return Support.close(new ArrayList<>(writes.values()), ground, PlotGround.FILL_DEFAULT);
        }
    }

    /** Main pathway group: ground blocks in a pattern with the style density, and the removable plants above the road cleared. */
    private static void paintRoadColumn(long k, VillageCatalog.PathStyle style, ColumnView view, long seed,
                                        Map<Pos, BlockWrite> writes, Map<Long, Integer> surface) {
        int x = keyX(k);
        int z = keyZ(k);
        if (view.structure(x, z)) {
            // a structure stands in the column: the road is not painted over it
            return;
        }
        int y = surface(surface, view, x, z);
        for (int h = 1; h <= MAX_CLEAR_HEIGHT; h++) {
            String above = view.blockAt(x, y + h, z);
            if (above == null || above.equals(EMPTY) || !GenClear.removable(above)) {
                break;
            }
            put(writes, x, y + h, z, EMPTY);
        }
        if (style.ground().isEmpty()) {
            return;
        }
        SplittableRandom random = new SplittableRandom(seed ^ k);
        if (random.nextInt(100) < style.groundDensity()) {
            String block = style.ground().get(random.nextInt(style.ground().size()));
            if (!block.equals(view.blockAt(x, y, z))) {
                put(writes, x, y, z, block);
            }
        }
    }

    /** Half block group: an empty cell on a road column that is one block lower than a neighbouring road column. */
    private static void paintHalfBlocks(Map<Long, VillageCatalog.PathStyle> road, Set<Long> protectedColumns, ColumnView view,
                                        long seed, Map<Pos, BlockWrite> writes, Map<Long, Integer> surface, Region region) {
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (Map.Entry<Long, VillageCatalog.PathStyle> e : road.entrySet()) {
            long k = e.getKey();
            VillageCatalog.PathStyle style = e.getValue();
            if (style.halfBlocks().isEmpty() || protectedColumns.contains(k) || !in(region, k)) {
                continue;
            }
            int x = keyX(k);
            int z = keyZ(k);
            if (view.structure(x, z)) {
                continue;
            }
            int y = surface(surface, view, x, z);
            boolean step = false;
            for (int[] d : around) {
                long n = key(x + d[0], z + d[1]);
                if (road.containsKey(n) && surface(surface, view, x + d[0], z + d[1]) == y + 1) {
                    step = true;
                    break;
                }
            }
            if (!step) {
                continue;
            }
            String there = view.blockAt(x, y + 1, z);
            if (there != null && !there.equals(EMPTY) && !GenClear.removable(there)) {
                continue;
            }
            SplittableRandom random = new SplittableRandom(seed ^ k ^ 0x5bd1e995L);
            put(writes, x, y + 1, z, style.halfBlocks().get(random.nextInt(style.halfBlocks().size())));
        }
    }

    /** Outline and foliage groups: columns within outlineWidth of a road edge, then foliage above the outline blocks. */
    private static Map<Long, Outline> outlineOf(Map<Long, VillageCatalog.PathStyle> road, Map<Long, String> roadNames, Set<Long> protectedColumns) {
        Map<Long, Outline> outline = new TreeMap<>();
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (long k : road.keySet()) {
            int x = keyX(k);
            int z = keyZ(k);
            boolean edge = false;
            for (int[] d : around) {
                if (!road.containsKey(key(x + d[0], z + d[1]))) {
                    edge = true;
                    break;
                }
            }
            if (!edge) {
                continue;
            }
            VillageCatalog.PathStyle style = road.get(k);
            String name = roadNames.get(k);
            for (int dx = -style.outlineWidth(); dx <= style.outlineWidth(); dx++) {
                for (int dz = -style.outlineWidth(); dz <= style.outlineWidth(); dz++) {
                    long n = key(x + dx, z + dz);
                    int distance = Math.max(Math.abs(dx), Math.abs(dz));
                    if (road.containsKey(n) || protectedColumns.contains(n)) {
                        continue;
                    }
                    Outline old = outline.get(n);
                    if (old == null || distance < old.distance() || distance == old.distance() && name.compareTo(old.style()) < 0) {
                        outline.put(n, new Outline(name, distance));
                    }
                }
            }
        }
        return outline;
    }

    private static void paintOutline(Map<Long, Outline> outline, Map<String, VillageCatalog.PathStyle> styles, ColumnView view,
                                     long seed, Map<Pos, BlockWrite> writes, Map<Long, Integer> surface, Region region) {
        for (Map.Entry<Long, Outline> e : outline.entrySet()) {
            long k = e.getKey();
            if (!in(region, k)) {
                continue;
            }
            VillageCatalog.PathStyle style = styles.get(e.getValue().style());
            int x = keyX(k);
            int z = keyZ(k);
            if (view.structure(x, z)) {
                continue;
            }
            int y = surface(surface, view, x, z);
            String ground = view.blockAt(x, y, z);
            if (ground == null || ground.equals(EMPTY)) {
                continue;
            }
            // Pebbles and webs lying beside the road go, whatever the style draws there.
            String lying = view.blockAt(x, y + 1, z);
            if (lying != null && GenClear.debris(lying)) {
                put(writes, x, y + 1, z, EMPTY);
            }
            if (style.outline().isEmpty()) {
                continue;
            }
            SplittableRandom random = new SplittableRandom(seed ^ k);
            if (random.nextInt(100) >= style.outlineDensity()) {
                continue;
            }
            String block = style.outline().get(random.nextInt(style.outline().size()));
            if (!block.equals(ground)) {
                put(writes, x, y, z, block);
            }
            if (!style.foliage().isEmpty() && e.getValue().distance() <= style.foliageWidth() && random.nextInt(100) < style.foliageDensity()) {
                String above = view.blockAt(x, y + 1, z);
                if (above == null || above.equals(EMPTY) || GenClear.debris(above)) {
                    put(writes, x, y + 1, z, style.foliage().get(random.nextInt(style.foliage().size())));
                }
            }
        }
    }

    /** Width of the band of natural columns, past the outline, whose plants the restored strip along the road copies. */
    private static final int SAMPLE_BAND = 3;
    /** The sampled natural columns lie on a lattice of this step, so the sample is the same whatever order the roads are held in. */
    private static final int SAMPLE_LATTICE = 4;

    /**
     * The natural columns whose plants set the density of a painting, in a fixed order: the columns of a lattice of SAMPLE_LATTICE
     * over the window of the region widened by twice the widest outline plus SAMPLE_BAND, that are neither road, outline nor protected
     * and lie within the widest outline plus SAMPLE_BAND of a road column (the whole network when region is null).
     */
    static List<Long> sampleColumns(Map<Long, VillageCatalog.PathStyle> road, Map<Long, ?> outline, Set<Long> protectedColumns, Region region) {
        int w = 0;
        for (VillageCatalog.PathStyle style : road.values()) {
            w = Math.max(w, style.outlineWidth());
        }
        int reach = w + SAMPLE_BAND;
        int margin = 2 * w + SAMPLE_BAND;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        if (region != null) {
            minX = region.minX() - margin;
            maxX = region.maxX() + margin;
            minZ = region.minZ() - margin;
            maxZ = region.maxZ() + margin;
        } else {
            for (long k : road.keySet()) {
                minX = Math.min(minX, keyX(k) - margin);
                maxX = Math.max(maxX, keyX(k) + margin);
                minZ = Math.min(minZ, keyZ(k) - margin);
                maxZ = Math.max(maxZ, keyZ(k) + margin);
            }
        }
        List<Long> out = new ArrayList<>();
        for (int x = Math.floorDiv(minX + SAMPLE_LATTICE - 1, SAMPLE_LATTICE) * SAMPLE_LATTICE; x <= maxX; x += SAMPLE_LATTICE) {
            for (int z = Math.floorDiv(minZ + SAMPLE_LATTICE - 1, SAMPLE_LATTICE) * SAMPLE_LATTICE; z <= maxZ; z += SAMPLE_LATTICE) {
                long n = key(x, z);
                if (!road.containsKey(n) && !outline.containsKey(n) && !protectedColumns.contains(n) && nearRoad(road, x, z, reach)) {
                    out.add(n);
                }
            }
        }
        return out;
    }

    /**
     * Plants again the outline strip beside the road with the small plants of the natural columns just past it: same kinds and
     * density, a seeded draw per column, one block high, only where the cell above the ground is empty (or cleared above).
     * <p>The density is sampled over the whole window of the region widened by twice the widest outline plus SAMPLE_BAND (every
     * natural column that feeds an outline column of the region), on a lattice of SAMPLE_LATTICE columns: two regions side by side
     * read nearly the same columns, so the density does not jump at their seam.
     */
    private static void replant(Map<Long, VillageCatalog.PathStyle> road, Map<Long, Outline> outline,
                                Set<Long> protectedColumns, ColumnView view, long seed, Map<Pos, BlockWrite> writes, Map<Long, Integer> surface,
                                Region region) {
        PlantCover cover = new PlantCover();
        for (long n : sampleColumns(road, outline, protectedColumns, region)) {
            int x = keyX(n);
            int z = keyZ(n);
            if (view.structure(x, z)) {
                continue;
            }
            int y = surface(surface, view, x, z);
            cover.sample(view.blockAt(x, y, z), view.blockAt(x, y + 1, z));
        }
        for (long k : outline.keySet()) {
            if (!in(region, k)) {
                continue;
            }
            int x = keyX(k);
            int z = keyZ(k);
            if (view.structure(x, z)) {
                continue;
            }
            int y = surface(surface, view, x, z);
            String ground = view.blockAt(x, y, z);
            if (ground == null || ground.equals(EMPTY)) {
                continue;
            }
            BlockWrite there = writes.get(new Pos(x, y + 1, z));
            String above = view.blockAt(x, y + 1, z);
            boolean free = there != null ? there.block().equals(EMPTY) : above == null || above.equals(EMPTY);
            if (free) {
                String plant = cover.pick(seed ^ 0x2545F4914F6CDD1DL, x, z);
                if (plant != null) {
                    put(writes, x, y + 1, z, plant);
                }
            }
        }
    }

    /** True when a road column lies within reach columns (Chebyshev) of the column. */
    private static boolean nearRoad(Map<Long, VillageCatalog.PathStyle> road, int x, int z, int reach) {
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (road.containsKey(key(x + dx, z + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int surface(Map<Long, Integer> cache, ColumnView view, int x, int z) {
        return cache.computeIfAbsent(key(x, z), k -> view.surfaceY(x, z));
    }

    private static void put(Map<Pos, BlockWrite> writes, int x, int y, int z, String block) {
        writes.put(new Pos(x, y, z), new BlockWrite(x, y, z, block));
    }
}
