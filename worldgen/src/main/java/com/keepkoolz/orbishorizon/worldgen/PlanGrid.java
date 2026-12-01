package com.keepkoolz.orbishorizon.worldgen;

/**
 * The occupancy grid of one village plan: a square of bytes centred on the site, with the scratch arrays of the searches
 * that run on it. Cell values are FREE, STREET, LANE (skeleton lanes and access paths), BUILDING (solid column), ANCHOR
 * (anchor cell of a building, a road), RECESS (open column of a building box, reserved for its own access path).
 */
final class PlanGrid {
    static final byte FREE = 0, STREET = 1, LANE = 2, BUILDING = 3, ANCHOR = 4, RECESS = 5;

    /** Half width of a street in cells, the radius that keeps a whole street around a way along its centre. */
    static final int STREET_RADIUS = VillageSkeleton.STREET_WIDTH / 2;

    final int half, side, limit2;
    final byte[] grid;
    final int[] queue, parent, mark, dist;
    /** Cells painted by an access path. */
    final boolean[] access;
    /** Cells of the square. */
    final boolean[] plaza;
    int epoch;

    PlanGrid(int half, int limit) {
        this.half = half;
        this.side = 2 * half;
        this.limit2 = limit * limit;
        int n = side * side;
        this.grid = new byte[n];
        this.queue = new int[n];
        this.parent = new int[n];
        this.mark = new int[n];
        this.dist = new int[n];
        this.access = new boolean[n];
        this.plaza = new boolean[n];
    }

    /** A street or lane cell. The anchor cell of a building is a road of the plan but not of the searches. */
    static boolean road(byte v) {
        return v == STREET || v == LANE;
    }

    /** Whether the cell is inside the planned area, the disc of the site radius plus the site extra. */
    boolean in(int x, int z) {
        int dx = x - half, dz = z - half;
        return dx * dx + dz * dz <= limit2;
    }

    void set(int x, int z, byte v) {
        if (in(x, z)) {
            grid[z * side + x] = v;
        }
    }

    /** Paints a disc of the given width (cells within width / 2 of the centre) of road value on free cells. */
    void stamp(int x, int z, byte v, int width) {
        int r = width / 2;
        double r2 = width * width / 4.0;
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz <= r2 && in(x + dx, z + dz) && grid[(z + dz) * side + x + dx] == FREE) {
                    grid[(z + dz) * side + x + dx] = v;
                }
            }
        }
    }

    /** Whether the cell lies within the circle of radius r of the centre. */
    boolean within(int index, double r) {
        int dx = index % side - half, dz = index / side - half;
        return dx * dx + dz * dz <= r * r;
    }

    /**
     * Joins every road piece that is not part of the main network to it by the shortest way through free ground, and erases the
     * pieces that cannot be joined. The main network is the one nearest to the centre. A joining way never crosses the square.
     */
    void connect(double plazaRadius) {
        for (int guard = 0; guard < 64; guard++) {
            int seed = nearestRoadIndex(half, half);
            if (seed < 0) {
                return;
            }
            int mainEpoch = ++epoch;
            flood(seed, mainEpoch);
            int other = -1;
            for (int i = 0; i < grid.length; i++) {
                if (road(grid[i]) && mark[i] != mainEpoch) {
                    other = i;
                    break;
                }
            }
            if (other < 0) {
                return;
            }
            int compEpoch = ++epoch;
            int qn = flood(other, compEpoch);
            int goal = -1;
            for (int head = 0; head < qn && goal < 0; head++) {
                int cur = queue[head];
                int cx = cur % side, cz = cur / side;
                for (int d = 0; d < 4 && goal < 0; d++) {
                    int nx = cx + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = cz + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (!in(nx, nz)) {
                        continue;
                    }
                    int ni = nz * side + nx;
                    if (mark[ni] == compEpoch || grid[ni] >= BUILDING) {
                        continue;
                    }
                    if (mark[ni] == mainEpoch) {
                        goal = cur;
                        break;
                    }
                    if (grid[ni] == FREE && within(ni, plazaRadius)) {
                        continue;
                    }
                    mark[ni] = compEpoch;
                    parent[ni] = cur;
                    queue[qn++] = ni;
                }
            }
            if (goal < 0) {
                for (int i = 0; i < grid.length; i++) {
                    if (road(grid[i]) && mark[i] == compEpoch) {
                        grid[i] = FREE;
                    }
                }
                continue;
            }
            for (int cur = goal; cur >= 0; cur = parent[cur]) {
                stamp(cur % side, cur / side, LANE, 3);
            }
        }
    }

    /** Flood of the road cells joined to a start cell; fills the queue and marks them. Returns the queue length. */
    int flood(int start, int stamp) {
        int qn = 0;
        queue[qn++] = start;
        mark[start] = stamp;
        parent[start] = -1;
        for (int head = 0; head < qn; head++) {
            int cur = queue[head];
            int cx = cur % side, cz = cur / side;
            for (int d = 0; d < 4; d++) {
                int nx = cx + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = cz + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (in(nx, nz)) {
                    int ni = nz * side + nx;
                    if (mark[ni] != stamp && road(grid[ni])) {
                        mark[ni] = stamp;
                        parent[ni] = -1;
                        queue[qn++] = ni;
                    }
                }
            }
        }
        return qn;
    }

    int nearestRoadIndex(int x, int z) {
        for (int r = 0; r < side; r++) {
            int best = -1;
            long bestD = Long.MAX_VALUE;
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx += (Math.abs(dz) == r ? 1 : Math.max(1, 2 * r))) {
                    int cx = x + dx, cz = z + dz;
                    if (in(cx, cz) && road(grid[cz * side + cx])) {
                        long d = (long) dx * dx + (long) dz * dz;
                        if (d < bestD) {
                            bestD = d;
                            best = cz * side + cx;
                        }
                    }
                }
            }
            if (best >= 0) {
                return best;
            }
        }
        return -1;
    }
}
