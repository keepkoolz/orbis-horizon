package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Finds the ground of a column, without any world access. Vegetation is skipped, except the part of a trunk that is buried: tree
 * prefabs put trunk and root blocks below the ground (single trunks, thick 2 x 2 trunks and root slabs), and a wood block that solid
 * blocks or buried wood surround is ground, not vegetation.
 */
final class Surface {
    /** Side neighbours (of four) that must be solid, or buried wood, for a wood block to count as buried. */
    static final int BURIED_SIDES = 3;
    /** Most wood cells of one layer that are examined together. A larger slab counts as buried by its own sides only. */
    static final int LAYER_CAP = 192;
    /** Furthest a soil block is looked for around a buried cell that has none beside or below it. */
    private static final int SOIL_SEARCH = 8;

    private static final String EMPTY = "Empty";
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private Surface() {
    }

    /** The blocks of a world. */
    interface Cells {
        /** The block id of the cell, "Empty" or null for air. */
        String at(int x, int y, int z);

        /** True when a solid block that is not vegetation fills the cell. */
        boolean solid(int x, int y, int z);
    }

    /**
     * What is already known of the wood layers of one unit of work (a plot plan, a road region): for a layer y, the wood cells whose
     * buried state was settled by one examination of their component. Valid while the world does not change under it, so a cache lives
     * as long as one view of the ground.
     */
    static final class Layers {
        private static final byte BURIED = 1, FREE = 2, CAPPED = 3;
        private final Map<Integer, Map<Long, Byte>> layers = new HashMap<>();

        private Byte get(int y, int x, int z) {
            Map<Long, Byte> layer = layers.get(y);
            return layer == null ? null : layer.get(key(x, z));
        }

        private void put(int y, int x, int z, byte v) {
            layers.computeIfAbsent(y, k -> new HashMap<>()).put(key(x, z), v);
        }
    }

    /** The highest solid cell of the column that is not vegetation, from top down to bottom, or fallback when there is none. */
    static int of(Cells c, int x, int z, int top, int bottom, int fallback) {
        return of(c, x, z, top, bottom, fallback, null);
    }

    /** Same, sharing the examination of the wood layers between the columns asked with the same cache (null: none). */
    static int of(Cells c, int x, int z, int top, int bottom, int fallback, Layers cache) {
        for (int y = top; y >= bottom; y--) {
            String id = c.at(x, y, z);
            if (id == null || EMPTY.equals(id)) {
                continue;
            }
            if (GenClear.removable(id)) {
                if (GenClear.isWood(id) && buried(c, x, y, z, cache)) {
                    return y;
                }
                continue;
            }
            if (c.solid(x, y, z)) {
                return y;
            }
        }
        return fallback;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static boolean wood(Cells c, int x, int y, int z) {
        return GenClear.isWood(c.at(x, y, z));
    }

    /**
     * True when the wood cell is inside the ground: the wood cells of its layer that touch it (4 neighbours) are examined together, and
     * the cells that keep fewer than BURIED_SIDES side neighbours that are solid or still counted as buried are dropped, until none changes.
     */
    static boolean buried(Cells c, int x, int y, int z) {
        return buried(c, x, y, z, null);
    }

    /**
     * Same, the cells of the layer settled by the examination kept in the cache: a cell of a component already examined is answered
     * from it, with the answer a fresh examination gives (a component past LAYER_CAP answers each cell by its own sides).
     */
    static boolean buried(Cells c, int x, int y, int z, Layers cache) {
        if (cache != null) {
            Byte known = cache.get(y, x, z);
            if (known != null) {
                return known == Layers.CAPPED ? solidSides(c, x, y, z) >= BURIED_SIDES : known == Layers.BURIED;
            }
        }
        List<int[]> cells = new ArrayList<>();
        Set<Long> in = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        in.add(key(x, z));
        queue.add(new int[] {x, z});
        while (!queue.isEmpty()) {
            int[] p = queue.poll();
            cells.add(p);
            if (cells.size() > LAYER_CAP) {
                if (cache != null) {
                    // every cell reached belongs to a component past the cap: each is answered by its own sides
                    for (int[] p2 : cells) {
                        cache.put(y, p2[0], p2[1], Layers.CAPPED);
                    }
                    for (int[] p2 : queue) {
                        cache.put(y, p2[0], p2[1], Layers.CAPPED);
                    }
                }
                return solidSides(c, x, y, z) >= BURIED_SIDES;
            }
            for (int[] s : SIDES) {
                int nx = p[0] + s[0];
                int nz = p[1] + s[1];
                if (!in.contains(key(nx, nz)) && wood(c, nx, y, nz)) {
                    in.add(key(nx, nz));
                    queue.add(new int[] {nx, nz});
                }
            }
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int[] p : cells) {
                if (!in.contains(key(p[0], p[1]))) {
                    continue;
                }
                int n = 0;
                for (int[] s : SIDES) {
                    if (in.contains(key(p[0] + s[0], p[1] + s[1])) || c.solid(p[0] + s[0], y, p[1] + s[1])) {
                        n++;
                    }
                }
                if (n < BURIED_SIDES) {
                    in.remove(key(p[0], p[1]));
                    changed = true;
                }
            }
        }
        if (cache != null) {
            for (int[] p : cells) {
                cache.put(y, p[0], p[1], in.contains(key(p[0], p[1])) ? Layers.BURIED : Layers.FREE);
            }
        }
        return in.contains(key(x, z));
    }

    private static int solidSides(Cells c, int x, int y, int z) {
        int n = 0;
        for (int[] s : SIDES) {
            if (c.solid(x + s[0], y, z + s[1])) {
                n++;
            }
        }
        return n;
    }

    /**
     * The block that replaces a wood block that is cleared: when the cell is buried, the most frequent solid block (alphabetical on a
     * tie) among its side neighbours, else the solid block below it, else the nearest solid block of its layer, else Soil_Dirt, never
     * air. Above the ground it is "Empty".
     */
    static String clearedTo(Cells c, int x, int y, int z) {
        if (!buried(c, x, y, z)) {
            return EMPTY;
        }
        Map<String, Integer> counts = new TreeMap<>();
        for (int[] s : SIDES) {
            if (c.solid(x + s[0], y, z + s[1])) {
                counts.merge(c.at(x + s[0], y, z + s[1]), 1, Integer::sum);
            }
        }
        if (counts.isEmpty() && c.solid(x, y - 1, z)) {
            counts.put(c.at(x, y - 1, z), 1);
        }
        for (int r = 2; r <= SOIL_SEARCH && counts.isEmpty(); r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == r && c.solid(x + dx, y, z + dz)) {
                        counts.merge(c.at(x + dx, y, z + dz), 1, Integer::sum);
                    }
                }
            }
        }
        String best = "Soil_Dirt";
        int most = 0;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > most) {
                best = e.getKey();
                most = e.getValue();
            }
        }
        return best;
    }
}
