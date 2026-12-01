package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The natural terrain that an earthwork leaves without support. After the cuts of a unit, a block of natural terrain (soil, stone,
 * grass, natural rock) that touches a cut cell and whose connected mass of terrain no longer reaches the ground below is removed too
 * (an overhang whose column was cut, the top of a spire cut at its base). A mass larger than MAX_CELLS counts as ground. Buildings,
 * blocks of players and trees are not terrain and are never removed here (trees are TreeCut's). Nothing drops: the writes are Empty.
 * Pure computation on a column view, the same ground reads as the plan's.
 */
final class Floating {
    /** Largest mass of terrain that is examined, a bigger one is taken for the ground itself. */
    static final int MAX_CELLS = 400;
    /** Most cells examined by walking down a column before a mass is flooded. */
    private static final int DOWN_LIMIT = 48;
    private static final String EMPTY = "Empty";
    /** Parts of an id that mark a built shape or a path: not natural terrain. */
    private static final List<String> BUILT = List.of("Brick", "Cobble", "Half", "Quarter", "Stairs", "Roof", "Wall", "Beam", "Pillar", "Ornate", "Decorative",
            "Fence", "Door", "Pathway", "Pebbles", "Leaves", "Needles", "Hive", "Pad", "Marker", "Ancient", "Tilled", "Planks");
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

    private Floating() {
    }

    /** True for a natural terrain block: soil or rock that is not a built shape. */
    static boolean terrain(String id) {
        if (id == null || !(id.startsWith("Soil_") || id.startsWith("Rock_")) || !Support.solid(id) || Structures.is(id)) {
            return false;
        }
        for (String b : BUILT) {
            if (id.contains(b)) {
                return false;
            }
        }
        return true;
    }

    private record Pos(int x, int y, int z) {
    }

    /**
     * The Empty writes that remove the terrain left floating by the writes. allowed tells whether a column may be written (inside the bounds
     * of the site, not another building's footprint or a road): a mass that reaches a column that is not allowed is left alone.
     */
    static List<PathPainter.BlockWrite> unsupported(List<PathPainter.BlockWrite> writes, PathPainter.ColumnView view, java.util.function.BiPredicate<Integer, Integer> allowed) {
        Map<Pos, String> over = new HashMap<>();
        for (PathPainter.BlockWrite w : writes) {
            over.put(new Pos(w.x(), w.y(), w.z()), w.block());
        }
        Set<Pos> removed = new HashSet<>();
        int rootY = Integer.MAX_VALUE;
        for (Map.Entry<Pos, String> e : over.entrySet()) {
            Pos p = e.getKey();
            if (EMPTY.equals(e.getValue()) && terrain(view.blockAt(p.x, p.y, p.z))) {
                removed.add(p);
                rootY = Math.min(rootY, p.y);
            }
        }
        List<PathPainter.BlockWrite> out = new ArrayList<>();
        if (removed.isEmpty()) {
            return out;
        }
        rootY--;
        Set<Pos> grounded = new HashSet<>();
        Set<Pos> handled = new HashSet<>();
        for (Pos r : removed) {
            for (int[] s : SIDES) {
                Pos n = new Pos(r.x + s[0], r.y + s[1], r.z + s[2]);
                if (n.y <= rootY || handled.contains(n) || grounded.contains(n) || over.containsKey(n) && !terrain(over.get(n))) {
                    continue;
                }
                if (over.containsKey(n) || !terrain(view.blockAt(n.x, n.y, n.z))) {
                    continue;
                }
                if (down(n, rootY, over, view, grounded)) {
                    continue;
                }
                List<Pos> mass = flood(n, rootY, over, view, grounded, handled);
                if (mass == null) {
                    continue;
                }
                boolean free = true;
                for (Pos c : mass) {
                    if (!allowed.test(c.x, c.z)) {
                        free = false;
                        break;
                    }
                }
                if (free) {
                    for (Pos c : mass) {
                        out.add(new PathPainter.BlockWrite(c.x, c.y, c.z, EMPTY));
                        over.put(c, EMPTY);
                    }
                }
            }
        }
        return out;
    }

    private static String cell(Pos p, Map<Pos, String> over, PathPainter.ColumnView view) {
        String id = over.get(p);
        return id != null ? id : view.blockAt(p.x, p.y, p.z);
    }

    /** True when the column under the cell is solid all the way to rootY (the cells walked are then grounded). */
    private static boolean down(Pos start, int rootY, Map<Pos, String> over, PathPainter.ColumnView view, Set<Pos> grounded) {
        List<Pos> walked = new ArrayList<>();
        Pos p = start;
        for (int i = 0; i < DOWN_LIMIT; i++) {
            if (p.y <= rootY || grounded.contains(p)) {
                grounded.addAll(walked);
                return true;
            }
            if (!Support.solid(cell(p, over, view))) {
                return false;
            }
            walked.add(p);
            p = new Pos(p.x, p.y - 1, p.z);
        }
        grounded.addAll(walked);
        return true;
    }

    /** The cells of the mass of solid blocks around start, or null when it reaches the ground (or is too large to be anything else). */
    private static List<Pos> flood(Pos start, int rootY, Map<Pos, String> over, PathPainter.ColumnView view, Set<Pos> grounded, Set<Pos> handled) {
        List<Pos> mass = new ArrayList<>();
        Set<Pos> seen = new HashSet<>();
        ArrayDeque<Pos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty()) {
            Pos p = queue.poll();
            if (p.y <= rootY || grounded.contains(p)) {
                grounded.addAll(mass);
                grounded.addAll(seen);
                return null;
            }
            String id = cell(p, over, view);
            if (!Support.solid(id)) {
                continue;
            }
            if (!terrain(id)) {
                // a block that is not natural terrain (a building, a player's block, a fill written by the unit) holds it up
                grounded.addAll(seen);
                return null;
            }
            mass.add(p);
            if (mass.size() > MAX_CELLS) {
                grounded.addAll(seen);
                return null;
            }
            for (int[] s : SIDES) {
                Pos n = new Pos(p.x + s[0], p.y + s[1], p.z + s[2]);
                if (seen.add(n)) {
                    queue.add(n);
                }
            }
        }
        handled.addAll(mass);
        return mass;
    }
}
