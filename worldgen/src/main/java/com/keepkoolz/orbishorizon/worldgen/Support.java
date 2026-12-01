package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The support rule of the earthworks: a solid block that a unit of work writes into a cell that was not solid needs a solid block
 * that is not vegetation under it once all the writes of the unit are done. Otherwise the column is filled down to the first such
 * block, at most MAX_FILL cells deep. The top block of the column stays the one the unit wrote, the cells under it get the fill
 * block of the column: the block the fill rests on when that is plain soil or stone (sand under a desert, dirt under a field), else
 * the default fill. A write is dropped when there is no ground that near, except in a kept column (the pad of a building), which is
 * filled down to the bound, and when a cell of the search lies in a section that is not loaded (it reads as empty, a fill there would
 * be wrong). A cell that already held a solid block is not new: a replaced block never floats more than it did.
 *
 * <p>The search reads little: the cells above the natural surface of the column are not solid (the surface is the top solid block that
 * is not vegetation), so a search reads from the surface down, usually the one cell it ends on. Pure computation on a column view.
 */
final class Support {
    /** Most cells filled under one write. */
    static final int MAX_FILL = 32;
    private static final String EMPTY = "Empty";

    private Support() {
    }

    private record Pos(int x, int y, int z) {
    }

    /** True for a block that holds something up: not air, not vegetation. */
    static boolean solid(String id) {
        return id != null && !EMPTY.equals(id) && !GenClear.removable(id);
    }

    /**
     * The block a fill rests on when it is plain soil or stone, else the default: grass, snow, paths and shaped or built blocks give
     * the default (dirt), sand stays sand.
     */
    static String fillOver(String ground, String fallback) {
        if (ground == null || !(ground.startsWith("Soil_") || ground.startsWith("Rock_"))) {
            return fallback;
        }
        for (String bad : new String[] {"Soil_Grass", "Soil_Snow", "Soil_Leaves", "Soil_Needles", "Soil_Pathway", "Soil_Pebbles", "Soil_Hive", "Soil_Seaweed",
                "Soil_Roots", "Soil_Dirt_Tilled", "Half", "Quarter", "Stairs", "Brick", "Roof", "Wall", "Beam", "Pillar", "Ornate", "Decorative", "Fence",
                "Stalactite", "Stalagmite", "Crystal", "Marker", "Door", "Pad"}) {
            if (ground.contains(bad)) {
                return fallback;
            }
        }
        return ground;
    }

    /** The writes of a unit with the fill that holds its new solid blocks up, see {@link #close(List, PathPainter.ColumnView, String, Set)} with no kept column. */
    static List<PathPainter.BlockWrite> close(List<PathPainter.BlockWrite> writes, PathPainter.ColumnView view, String fill) {
        return close(writes, view, fill, Set.of());
    }

    /**
     * The writes of a unit with the fill that holds its new solid blocks up (see the class comment). The writes that need nothing come
     * back unchanged and in order, the fill follows them. fill is the default fill block, keep the columns (PathPainter.key) whose
     * writes are never dropped for want of ground.
     */
    static List<PathPainter.BlockWrite> close(List<PathPainter.BlockWrite> writes, PathPainter.ColumnView view, String fill, Set<Long> keep) {
        Map<Pos, PathPainter.BlockWrite> state = new LinkedHashMap<>();
        for (PathPainter.BlockWrite w : writes) {
            state.put(new Pos(w.x(), w.y(), w.z()), w);
        }
        List<PathPainter.BlockWrite> fresh = new ArrayList<>();
        for (PathPainter.BlockWrite w : state.values()) {
            if (solid(w.block()) && !solid(view.blockAt(w.x(), w.y(), w.z()))) {
                fresh.add(w);
            }
        }
        if (fresh.isEmpty()) {
            return writes;
        }
        // Lowest first: a write dropped for want of ground leaves the ones above it unsupported, and they go the same way.
        fresh.sort((a, b) -> a.x() != b.x() ? Integer.compare(a.x(), b.x()) : a.z() != b.z() ? Integer.compare(a.z(), b.z())
                : Integer.compare(a.y(), b.y()));
        boolean changed = false;
        int surfaceX = Integer.MIN_VALUE, surfaceZ = Integer.MIN_VALUE, surface = Integer.MIN_VALUE;
        for (PathPainter.BlockWrite w : fresh) {
            if (solid(after(state, view, w.x(), w.y() - 1, w.z()))) {
                continue;
            }
            if (w.x() != surfaceX || w.z() != surfaceZ) {
                surfaceX = w.x();
                surfaceZ = w.z();
                surface = view.surfaceY(w.x(), w.z());
            }
            int ground = Integer.MIN_VALUE;
            String groundBlock = null;
            boolean unloaded = false;
            for (int y = w.y() - 2; y >= w.y() - MAX_FILL; y--) {
                PathPainter.BlockWrite own = state.get(new Pos(w.x(), y, w.z()));
                String id;
                if (own != null) {
                    id = own.block();
                } else if (y > surface) {
                    // above the natural surface and not written: air or vegetation, nothing to read
                    continue;
                } else if (!view.loaded(w.x(), y, w.z())) {
                    unloaded = true;
                    break;
                } else {
                    id = view.blockAt(w.x(), y, w.z());
                }
                if (solid(id)) {
                    ground = y;
                    groundBlock = id;
                    break;
                }
            }
            changed = true;
            if (unloaded || ground == Integer.MIN_VALUE && !keep.contains(PathPainter.key(w.x(), w.z()))) {
                state.remove(new Pos(w.x(), w.y(), w.z()));
                continue;
            }
            int from = ground == Integer.MIN_VALUE ? w.y() - MAX_FILL : ground + 1;
            String under = fillOver(groundBlock, fill);
            for (int y = from; y < w.y(); y++) {
                state.put(new Pos(w.x(), y, w.z()), new PathPainter.BlockWrite(w.x(), y, w.z(), under));
            }
        }
        return changed ? new ArrayList<>(state.values()) : writes;
    }

    private static String after(Map<Pos, PathPainter.BlockWrite> state, PathPainter.ColumnView view, int x, int y, int z) {
        PathPainter.BlockWrite w = state.get(new Pos(x, y, z));
        return w != null ? w.block() : view.blockAt(x, y, z);
    }

    /**
     * The fill that holds up a solid block already standing at (x, y, z) over air: the cells from the first solid block under it up to
     * the cell under it, with the fill block the ground rests on. Empty when the block is held up already, when a cell of the search is
     * in a section that is not loaded, or when there is no ground within MAX_FILL (the caller removes the block then). Reads the column.
     */
    static List<PathPainter.BlockWrite> holdUp(PathPainter.ColumnView view, int x, int y, int z, String fill) {
        if (!solid(view.blockAt(x, y, z)) || solid(view.blockAt(x, y - 1, z))) {
            return List.of();
        }
        for (int c = y - 2; c >= y - MAX_FILL; c--) {
            if (!view.loaded(x, c, z)) {
                return List.of();
            }
            String id = view.blockAt(x, c, z);
            if (solid(id)) {
                String under = fillOver(id, fill);
                List<PathPainter.BlockWrite> out = new ArrayList<>();
                for (int f = c + 1; f < y; f++) {
                    out.add(new PathPainter.BlockWrite(x, f, z, under));
                }
                return out;
            }
        }
        return List.of();
    }

    /** True when {@link #holdUp} found no ground at all: the block at y floats over a gap deeper than MAX_FILL, all loaded. */
    static boolean hangs(PathPainter.ColumnView view, int x, int y, int z) {
        if (!solid(view.blockAt(x, y, z)) || solid(view.blockAt(x, y - 1, z))) {
            return false;
        }
        for (int c = y - 2; c >= y - MAX_FILL; c--) {
            if (!view.loaded(x, c, z) || solid(view.blockAt(x, c, z))) {
                return false;
            }
        }
        return true;
    }
}
