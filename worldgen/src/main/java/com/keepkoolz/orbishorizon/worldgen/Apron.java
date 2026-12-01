package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The ragged apron around a building: the top block of the levelled pad next to the walls becomes gravel and stone (or the sandy or
 * cold mix of the climate), a block or two wide, wider in places, with a few scattered cells at its edge so it fades into the ground.
 * It replaces only the natural soil of the pad, never a column the prefab covers, a road or a cell that is not on the pad level. Every column of the
 * box that has no prefab ground cell is in it (eaves and former gardens included), from the walls outwards.
 */
final class Apron {
    /** The style of the catalog that holds the apron blocks (its ground list, repeated ids weigh more). */
    static final String STYLE = "apron";
    /** The apron is never further than this from the footprint. */
    static final int MAX_WIDTH = 3;
    /** The width of the smooth part of the apron runs from 1 to this. */
    private static final double SMOOTH_MAX = 2.4;
    /** Share of the cells just past the smooth width that get a block. */
    private static final int SCATTER_PERCENT = 35;

    private Apron() {
    }

    /**
     * The writes of the apron of a building whose pad is at ground. blocked holds the columns the apron never takes (every footprint,
     * every road), blocks the apron materials. keepAbove: leave the cell above a column alone, a plant on it keeps the column out.
     */
    static List<PathPainter.BlockWrite> plan(VillagePlan.Placed b, int ground, PathPainter.ColumnView view, Set<Long> blocked, List<String> blocks,
                                             long seed, boolean keepAbove) {
        return plan(b, ground, view, blocked, blocks, seed, keepAbove, Set.of());
    }

    /**
     * Same, and the columns of the footprint that the prefab leaves bare (no ground-layer block, see BuildingTemplate.bareColumns) take the
     * apron like the ground around: only the columns the prefab covers stay out.
     */
    static List<PathPainter.BlockWrite> plan(VillagePlan.Placed b, int ground, PathPainter.ColumnView view, Set<Long> blocked, List<String> blocks,
                                             long seed, boolean keepAbove, Set<Long> bare) {
        List<PathPainter.BlockWrite> out = new ArrayList<>();
        if (blocks.isEmpty()) {
            return out;
        }
        for (int x = b.minX() - MAX_WIDTH; x <= b.maxX() + MAX_WIDTH; x++) {
            for (int z = b.minZ() - MAX_WIDTH; z <= b.maxZ() + MAX_WIDTH; z++) {
                boolean open = bare.contains(PathPainter.key(x, z));
                if (!open && (x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ() || blocked.contains(PathPainter.key(x, z)))) {
                    continue;
                }
                int dx = Math.max(0, Math.max(b.minX() - x, x - b.maxX()));
                int dz = Math.max(0, Math.max(b.minZ() - z, z - b.maxZ()));
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (!covered(dist, seed, x, z)) {
                    continue;
                }
                String top = view.blockAt(x, ground, z);
                // the soil of the pad at its level, whatever stands over the column (an eave leaves the cell above it free): a higher natural column is
                // refused by what fills the cell above, a lower one has no block at the level
                // (a worked soil block, brick or path slab, is a structure: the apron never replaces it, and a block above it, other than a plant, keeps the column out)
                if (top == null || !top.startsWith("Soil_") || Structures.is(top)) {
                    continue;
                }
                String above = view.blockAt(x, ground + 1, z);
                boolean clear = above == null || above.equals("Empty");
                if (!clear && (keepAbove || !GenClear.removable(above))) {
                    continue;
                }
                if (!clear) {
                    out.add(new PathPainter.BlockWrite(x, ground + 1, z, "Empty"));
                }
                out.add(new PathPainter.BlockWrite(x, ground, z, material(seed, x, z, blocks)));
            }
        }
        return out;
    }

    /** True when a column at this distance from the footprint (rounded at the corners) is in the apron: always next to the wall, then by a smooth ragged width, then scattered. */
    static boolean covered(double dist, long seed, int x, int z) {
        if (dist <= 1.0) {
            return true;
        }
        double width = 1.0 + (SMOOTH_MAX - 1.0) * Math.min(1.0, PlotGround.noise(seed ^ 0x9E3779B1L, x, z) * 1.6);
        if (dist <= width) {
            return true;
        }
        return dist <= MAX_WIDTH && dist <= width + 1.0 && hash(seed, x, z) % 100 < SCATTER_PERCENT;
    }

    /** The apron material of a column: the same one wherever it is asked (the pad repair of a bare column writes it too). */
    static String material(long seed, int x, int z, List<String> blocks) {
        return blocks.get(pick(seed, x, z, blocks.size()));
    }

    private static int pick(long seed, int x, int z, int n) {
        return (int) (hash(seed + 17, x, z) % n);
    }

    private static long hash(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (h >>> 1) % 1_000_000_007L;
    }

    /** A representative biome of the climate of a surface block, for a station that does not know its biome: arid, cold or temperate. */
    static String biomeOfSurface(String surface) {
        if (surface == null) {
            return "";
        }
        if (surface.equals("Soil_Sand_Red") || surface.startsWith("Soil_Gravel_Sand_Red")) {
            return "Desert_Red";
        }
        if (surface.startsWith("Soil_Sand") || surface.equals("Soil_Dirt_Dry") || surface.equals("Soil_Grass_Dry")) {
            return "Savannah_Plains";
        }
        if (surface.equals("Soil_Snow") || surface.endsWith("_Cold")) {
            return "Plains_Frozen";
        }
        return "";
    }
}
