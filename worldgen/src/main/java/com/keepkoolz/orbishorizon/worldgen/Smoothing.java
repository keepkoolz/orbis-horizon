package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The smoothing pass that follows the earthworks of a village: the isolated one-block pits the plots, the fade and the roads leave in the
 * grass and the dirt around the buildings and along the roads are filled, and the isolated bumps of the fade band are cut. Pure planning over
 * a column view, so the planning thread can run it; the village builder cuts the area in tiles and applies the writes of one before it reads
 * the next.
 * <p>
 * A pit is a group of at most {@link #MAX_GROUP} columns of one height, side by side, every neighbour of which is higher (a neighbour that is
 * a footprint, a road, an entrance, a structure or outside the loaded area may be the fourth side of a single column, and is then not
 * counted). It is raised to the lowest of its neighbours, with the fill block and the surface block on top, when that is at most
 * {@link #MAX_DEPTH} blocks. A bump is a column higher than its four neighbours inside the fade band, lowered to the highest of them. Nothing
 * is written in a footprint, an entrance, a road column, a column that holds a structure of the game, a column with water, a tree or a
 * block that is not natural ground; a change never makes the step to a column that is left alone larger than it was.
 */
final class Smoothing {
    /** Most columns of one pit. */
    static final int MAX_GROUP = 3;
    /** Deepest pit that is filled, and highest bump that is cut. */
    static final int MAX_DEPTH = 2;
    /** Passes over a tile: a change of the first can expose a column for the second. */
    static final int PASSES = 2;
    /** Columns around a road cell where a pit is filled. */
    static final int ROAD_RING = 2;
    /** Side of a tile of columns. */
    static final int TILE = 24;

    private static final String EMPTY = "Empty";
    private static final byte PIT = 1;
    private static final byte BAND = 2;
    private static final int[][] SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    private Smoothing() {
    }

    /**
     * Where the pass may write: the columns by kind (pits only, or pits and bumps), the columns it never writes and the bounds
     * (minX, maxX, minZ, maxZ) of the area that is loaded.
     */
    record Area(Map<Long, Byte> writable, Set<Long> fixed, int[] bounds) {
        /** The tiles {tileX, tileZ} that hold a writable column, in order. */
        List<int[]> tiles() {
            TreeSet<Long> tiles = new TreeSet<>();
            for (long k : writable.keySet()) {
                tiles.add(PathPainter.key(Math.floorDiv((int) (k >> 32), TILE), Math.floorDiv((int) k, TILE)));
            }
            List<int[]> out = new ArrayList<>();
            for (long t : tiles) {
                out.add(new int[] {(int) (t >> 32), (int) t});
            }
            return out;
        }
    }

    /** The box (minX, maxX, minZ, maxZ) of a tile. */
    static int[] box(int[] tile) {
        return new int[] {tile[0] * TILE, tile[0] * TILE + TILE - 1, tile[1] * TILE, tile[1] * TILE + TILE - 1};
    }

    /**
     * The area of a village: the columns within PlotGround.REACH + 1 of a footprint (pits), those of them past the levelled margin (bumps too),
     * and the columns within ROAD_RING of a road cell (pits). footprints, roads and entries are the columns never written.
     */
    static Area area(List<VillagePlan.Placed> buildings, Set<Long> footprints, Set<Long> roads, Set<Long> entries, int[] bounds) {
        Map<Long, Byte> writable = new HashMap<>();
        int reach = PlotGround.REACH + 1;
        for (VillagePlan.Placed b : buildings) {
            for (int x = b.minX() - reach; x <= b.maxX() + reach; x++) {
                for (int z = b.minZ() - reach; z <= b.maxZ() + reach; z++) {
                    int dx = Math.max(0, Math.max(b.minX() - x, x - b.maxX()));
                    int dz = Math.max(0, Math.max(b.minZ() - z, z - b.maxZ()));
                    int d = Math.max(dx, dz);
                    byte kind = d > PlotGround.STREET_MARGIN && d <= PlotGround.REACH ? BAND : PIT;
                    writable.merge(PathPainter.key(x, z), kind, (a, c) -> (byte) Math.max(a, c));
                }
            }
        }
        for (long r : roads) {
            for (int dx = -ROAD_RING; dx <= ROAD_RING; dx++) {
                for (int dz = -ROAD_RING; dz <= ROAD_RING; dz++) {
                    writable.merge(PathPainter.key((int) (r >> 32) + dx, (int) r + dz), PIT, (a, c) -> (byte) Math.max(a, c));
                }
            }
        }
        Set<Long> fixed = new HashSet<>(footprints);
        fixed.addAll(roads);
        fixed.addAll(entries);
        writable.keySet().removeIf(k -> fixed.contains(k) || outside(bounds, (int) (k >> 32), (int) (long) k));
        return new Area(writable, fixed, bounds);
    }

    private static boolean outside(int[] bounds, int x, int z) {
        return bounds != null && (x < bounds[0] || x > bounds[1] || z < bounds[2] || z > bounds[3]);
    }

    /** What the pass knows of a column: its ground level, its top block, and whether it may be written. */
    private static final class Col {
        int h;
        String top;
        boolean ok;
        /** True for a column the pass never reads as a neighbour (fixed, structure, outside the area). */
        boolean blocked;
    }

    private record Pos(int x, int y, int z) {
    }

    /** The planner of one pass over a tile: the writes, in order. */
    private static final class Plan {
        final PathPainter.ColumnView view;
        final Area area;
        final int[] box;
        final Map<Long, Col> cols = new HashMap<>();
        final Map<Pos, PathPainter.BlockWrite> writes = new LinkedHashMap<>();

        Plan(PathPainter.ColumnView view, Area area, int[] box) {
            this.view = view;
            this.area = area;
            this.box = box;
        }

        Col col(int x, int z) {
            long k = PathPainter.key(x, z);
            Col c = cols.get(k);
            if (c != null) {
                return c;
            }
            c = new Col();
            cols.put(k, c);
            if (area.fixed().contains(k) || outside(area.bounds(), x, z)) {
                c.blocked = true;
                return c;
            }
            c.h = view.surfaceY(x, z);
            if (view.structure(x, z)) {
                c.blocked = true;
                return c;
            }
            c.top = view.blockAt(x, c.h, z);
            String above = view.blockAt(x, c.h + 1, z);
            c.ok = view.loaded(x, c.h, z) && Support.solid(c.top) && !Structures.is(c.top) && !c.top.contains("Pathway")
                    && (EMPTY.equals(above) || GenClear.removable(above)) && !GenClear.isTree(above)
                    && !view.water(x, c.h, z) && !view.water(x, c.h + 1, z);
            return c;
        }

        boolean writable(int x, int z) {
            Byte kind = area.writable().get(PathPainter.key(x, z));
            return kind != null && x >= box[0] && x <= box[1] && z >= box[2] && z <= box[3];
        }

        boolean bandAt(int x, int z) {
            Byte kind = area.writable().get(PathPainter.key(x, z));
            return kind != null && kind == BAND;
        }

        void put(int x, int y, int z, String block) {
            writes.put(new Pos(x, y, z), new PathPainter.BlockWrite(x, y, z, block));
        }

        /** True when a column next to the group holds water: a pond bed or a shore is left alone. */
        boolean wet(int x, int z, int h) {
            return view.water(x, h + 1, z) || view.water(x, h, z);
        }

        void pass() {
            Set<Long> seen = new HashSet<>();
            for (int x = box[0]; x <= box[1]; x++) {
                for (int z = box[2]; z <= box[3]; z++) {
                    long k = PathPainter.key(x, z);
                    if (!writable(x, z) || !seen.add(k)) {
                        continue;
                    }
                    Col c = col(x, z);
                    if (c.blocked || !c.ok) {
                        continue;
                    }
                    List<int[]> group = group(x, z, c.h, seen);
                    if (group != null && !pit(group, c.h) && group.size() == 1 && bandAt(x, z)) {
                        bump(x, z, c);
                    }
                }
            }
        }

        /** The columns of the pit-shaped group of equal height that holds (x, z), null when it is larger than MAX_GROUP or has a column that cannot be written. */
        List<int[]> group(int x, int z, int h, Set<Long> seen) {
            List<int[]> out = new ArrayList<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            Set<Long> in = new HashSet<>();
            queue.add(new int[] {x, z});
            in.add(PathPainter.key(x, z));
            boolean valid = true;
            while (!queue.isEmpty()) {
                int[] c = queue.poll();
                out.add(c);
                if (out.size() > MAX_GROUP) {
                    valid = false;
                    break;
                }
                for (int[] s : SIDES) {
                    int nx = c[0] + s[0];
                    int nz = c[1] + s[1];
                    long nk = PathPainter.key(nx, nz);
                    if (in.contains(nk)) {
                        continue;
                    }
                    Col n = col(nx, nz);
                    if (!n.blocked && n.h == h) {
                        if (!n.ok || !writable(nx, nz)) {
                            valid = false;
                        } else {
                            in.add(nk);
                            queue.add(new int[] {nx, nz});
                        }
                    }
                }
            }
            if (!valid) {
                return null;
            }
            for (int[] c : out) {
                seen.add(PathPainter.key(c[0], c[1]));
            }
            return out;
        }

        /** Raises the group to its lowest neighbour when it is a pit. True when it was raised. */
        boolean pit(List<int[]> group, int h) {
            Set<Long> in = new HashSet<>();
            for (int[] c : group) {
                in.add(PathPainter.key(c[0], c[1]));
            }
            int blocked = 0;
            int lowest = Integer.MAX_VALUE;
            int[] from = null;
            List<int[]> excluded = new ArrayList<>();
            int normal = 0;
            for (int[] c : group) {
                for (int[] s : SIDES) {
                    int nx = c[0] + s[0];
                    int nz = c[1] + s[1];
                    if (in.contains(PathPainter.key(nx, nz))) {
                        continue;
                    }
                    Col n = col(nx, nz);
                    if (n.blocked) {
                        blocked++;
                        excluded.add(new int[] {nx, nz});
                        continue;
                    }
                    if (n.h <= h || wet(nx, nz, n.h)) {
                        return false;
                    }
                    normal++;
                    if (n.h < lowest) {
                        lowest = n.h;
                        from = new int[] {nx, nz};
                    }
                }
            }
            if (blocked > 1 || normal < 3 || lowest - h > MAX_DEPTH || from == null) {
                return false;
            }
            // a column that is left alone keeps a step no larger than it had
            for (int[] e : excluded) {
                int eh = view.surfaceY(e[0], e[1]);
                if (Math.abs(lowest - eh) > Math.max(1, Math.abs(h - eh))) {
                    return false;
                }
            }
            String surface = col(from[0], from[1]).top;
            if (!Support.solid(surface) || surface.contains("Pathway") || Structures.is(surface)) {
                surface = col(group.get(0)[0], group.get(0)[1]).top;
            }
            for (int[] c : group) {
                Col own = col(c[0], c[1]);
                String under = Support.fillOver(own.top, PlotGround.FILL_DEFAULT);
                for (int y = h; y < lowest; y++) {
                    put(c[0], y, c[1], under);
                }
                put(c[0], lowest, c[1], surface);
                // the plants above the new top go
                for (int y = lowest + 1; y <= h + PlotGround.CLEAR_ABOVE; y++) {
                    String id = view.blockAt(c[0], y, c[1]);
                    if (id != null && GenClear.removable(id)) {
                        put(c[0], y, c[1], EMPTY);
                    }
                }
                own.h = lowest;
                own.top = surface;
            }
            return true;
        }

        /** Lowers a column that is higher than its four neighbours to the highest of them. */
        void bump(int x, int z, Col c) {
            int highest = Integer.MIN_VALUE;
            int blocked = 0;
            List<int[]> excluded = new ArrayList<>();
            for (int[] s : SIDES) {
                int nx = x + s[0];
                int nz = z + s[1];
                Col n = col(nx, nz);
                if (n.blocked) {
                    blocked++;
                    excluded.add(new int[] {nx, nz});
                    continue;
                }
                if (n.h >= c.h || wet(nx, nz, n.h)) {
                    return;
                }
                highest = Math.max(highest, n.h);
            }
            if (blocked > 1 || highest == Integer.MIN_VALUE || c.h - highest > MAX_DEPTH) {
                return;
            }
            for (int[] e : excluded) {
                int eh = view.surfaceY(e[0], e[1]);
                if (Math.abs(highest - eh) > Math.max(1, Math.abs(c.h - eh))) {
                    return;
                }
            }
            for (int y = highest + 1; y <= c.h + PlotGround.CLEAR_ABOVE; y++) {
                String id = view.blockAt(x, y, z);
                if (id != null && !EMPTY.equals(id) && (y <= c.h || GenClear.removable(id))) {
                    put(x, y, z, EMPTY);
                }
            }
            put(x, highest, z, c.top);
            c.h = highest;
        }
    }

    /**
     * The writes that fill the pits and cut the bumps of the columns of a tile (box: minX, maxX, minZ, maxZ), reading the view one column past
     * it. Deterministic: the columns are taken in order.
     */
    static List<PathPainter.BlockWrite> plan(PathPainter.ColumnView view, int[] box, Area area) {
        Plan p = new Plan(view, area, box);
        for (int pass = 0; pass < PASSES; pass++) {
            int before = p.writes.size();
            p.pass();
            if (p.writes.size() == before) {
                break;
            }
        }
        return new ArrayList<>(p.writes.values());
    }
}
