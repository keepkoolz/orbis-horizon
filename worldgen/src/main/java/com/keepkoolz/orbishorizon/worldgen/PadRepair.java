package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The pad of a pasted building under the columns of its box that the prefab leaves bare (no block on its ground layer, an eave or a
 * garden edge): each such column keeps a solid surface block at the pad level, the natural soil of the pad around it, with the
 * support rule under it. Nothing is written where the pad is already solid. Pure computation on a column view.
 */
final class PadRepair {
    /** How far from a bare column a soil block is looked for. */
    private static final int SEARCH = 6;

    private PadRepair() {
    }

    /** The writes that give every bare column of the footprint of b a solid block at the pad level ground. */
    static List<PathPainter.BlockWrite> plan(VillagePlan.Placed b, Set<Long> bare, int ground, PathPainter.ColumnView view) {
        return plan(b, bare, ground, view, List.of(), 0);
    }

    /**
     * Same, and when apron is not empty the surface block of a bare column is the apron material of the column (see Apron.material, seed
     * is the seed of the apron of the building) instead of the natural soil: the bare columns never show grass.
     */
    static List<PathPainter.BlockWrite> plan(VillagePlan.Placed b, Set<Long> bare, int ground, PathPainter.ColumnView view, List<String> apron, long seed) {
        List<PathPainter.BlockWrite> writes = new ArrayList<>();
        if (bare.isEmpty()) {
            return writes;
        }
        String surface = null;
        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                if (!bare.contains(PathPainter.key(x, z))) {
                    continue;
                }
                String there = view.blockAt(x, ground, z);
                if (!apron.isEmpty() && (!Support.solid(there) || there.startsWith("Soil_"))) {
                    // an apron column is written as the apron material, over the natural soil of the pad as well, unless something stands on it (the apron takes it from there)
                    String above = view.blockAt(x, ground + 1, z);
                    boolean clear = above == null || above.equals("Empty");
                    if (clear) {
                        String material = Apron.material(seed, x, z, apron);
                        if (!material.equals(there)) {
                            writes.add(new PathPainter.BlockWrite(x, ground, z, material));
                        }
                        continue;
                    }
                }
                if (Support.solid(there)) {
                    continue;
                }
                if (surface == null) {
                    surface = surfaceBlock(b, bare, ground, view);
                }
                writes.add(new PathPainter.BlockWrite(x, ground, z, surface));
            }
        }
        return writes.isEmpty() ? writes : Support.close(writes, view, PlotGround.FILL_DEFAULT, bare);
    }

    /** The most frequent soil block at the pad level on the ground around the box (paths excluded), else the default fill. */
    private static String surfaceBlock(VillagePlan.Placed b, Set<Long> bare, int ground, PathPainter.ColumnView view) {
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        for (int x = b.minX() - SEARCH; x <= b.maxX() + SEARCH; x++) {
            for (int z = b.minZ() - SEARCH; z <= b.maxZ() + SEARCH; z++) {
                boolean inside = x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ();
                if (inside || (x + z) % 2 != 0) {
                    continue;
                }
                String id = view.blockAt(x, ground, z);
                if (id != null && id.startsWith("Soil_") && !id.contains("Pathway") && Support.solid(id)) {
                    counts.merge(id, 1, Integer::sum);
                }
            }
        }
        String best = PlotGround.FILL_DEFAULT;
        int most = 0;
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > most) {
                best = e.getKey();
                most = e.getValue();
            }
        }
        return best;
    }
}
