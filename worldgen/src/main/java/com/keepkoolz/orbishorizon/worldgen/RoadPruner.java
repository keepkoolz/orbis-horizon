package com.keepkoolz.orbishorizon.worldgen;

import java.util.PriorityQueue;

/**
 * Removes the roads nobody uses. A road cell stays when it lies within the width of the road on the cheapest way from a building
 * (or the entrance of the village) to the square. The square, the anchors and the access paths always stay. Cells in the middle of
 * a road cost less, so the way follows its centre line and the whole width is kept.
 */
final class RoadPruner {
    private static final int CENTRE_DEPTH = 3;

    private RoadPruner() {
    }

    private static boolean roadish(byte v) {
        return v == PlanGrid.STREET || v == PlanGrid.LANE || v == PlanGrid.ANCHOR;
    }

    /** Prunes the grid. The targets are the cells from which a way to the square must stay: the anchors and the entrance. */
    static void prune(PlanGrid g, int[] targets) {
        int n = g.grid.length, side = g.side;
        int[] edge = new int[n];
        for (int pass = 1; pass <= CENTRE_DEPTH; pass++) {
            for (int i = 0; i < n; i++) {
                if (!roadish(g.grid[i]) || edge[i] != 0) {
                    continue;
                }
                int x = i % side, z = i / side;
                boolean hit = false;
                for (int dz = -1; dz <= 1 && !hit; dz++) {
                    for (int dx = -1; dx <= 1 && !hit; dx++) {
                        int nx = x + dx, nz = z + dz;
                        if (nx < 0 || nz < 0 || nx >= side || nz >= side) {
                            hit = pass == 1;
                        } else {
                            int ni = nz * side + nx;
                            hit = pass == 1 ? !roadish(g.grid[ni]) : roadish(g.grid[ni]) && edge[ni] == pass - 1 && edge[ni] != 0;
                        }
                    }
                }
                if (hit) {
                    edge[i] = pass;
                }
            }
        }
        for (int i = 0; i < n; i++) {
            if (roadish(g.grid[i]) && edge[i] == 0) {
                edge[i] = CENTRE_DEPTH;
            }
        }

        int[] cost = new int[n], par = new int[n];
        java.util.Arrays.fill(cost, Integer.MAX_VALUE);
        PriorityQueue<Long> queue = new PriorityQueue<>();
        boolean any = false;
        int fallback = -1;
        for (int i = 0; i < n; i++) {
            if (g.plaza[i] && roadish(g.grid[i])) {
                cost[i] = 0;
                par[i] = -1;
                queue.add((long) i);
                any = true;
            }
        }
        if (!any) {
            int seed = g.nearestRoadIndex(g.half, g.half);
            if (seed < 0) {
                return;
            }
            fallback = seed;
            cost[seed] = 0;
            par[seed] = -1;
            queue.add((long) seed);
        }
        while (!queue.isEmpty()) {
            long top = queue.poll();
            int cur = (int) (top & 0xFFFFFFFFL);
            int c = (int) (top >>> 32);
            if (c > cost[cur]) {
                continue;
            }
            int x = cur % side, z = cur / side;
            for (int d = 0; d < 4; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx >= side || nz >= side) {
                    continue;
                }
                int ni = nz * side + nx;
                if (!roadish(g.grid[ni])) {
                    continue;
                }
                int centre = g.grid[ni] == PlanGrid.STREET ? CENTRE_DEPTH : CENTRE_DEPTH - 1;
                int nc = c + 1 + 2 * Math.max(0, centre - edge[ni]);
                if (nc < cost[ni]) {
                    cost[ni] = nc;
                    par[ni] = cur;
                    queue.add(((long) nc << 32) | ni);
                }
            }
        }

        boolean[] keep = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (roadish(g.grid[i]) && (g.plaza[i] || g.access[i] || g.grid[i] == PlanGrid.ANCHOR)) {
                keep[i] = true;
            }
        }
        for (int t : targets) {
            if (t < 0 || cost[t] == Integer.MAX_VALUE) {
                continue;
            }
            for (int cur = t; cur >= 0; cur = par[cur]) {
                keep[cur] = true;
                if (g.access[cur] || g.plaza[cur]) {
                    continue;
                }
                int r = g.grid[cur] == PlanGrid.STREET ? PlanGrid.STREET_RADIUS : VillageSkeleton.LANE_WIDTH / 2;
                int x = cur % side, z = cur / side;
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        int nx = x + dx, nz = z + dz;
                        if (dx * dx + dz * dz <= r * r + 1 && nx >= 0 && nz >= 0 && nx < side && nz < side && roadish(g.grid[nz * side + nx])) {
                            keep[nz * side + nx] = true;
                        }
                    }
                }
            }
        }
        for (int i = 0; i < n; i++) {
            if ((g.grid[i] == PlanGrid.STREET || g.grid[i] == PlanGrid.LANE) && !keep[i]) {
                g.grid[i] = PlanGrid.FREE;
            }
        }
        // what the way left joined to the rest only by a corner goes too: the network is what the square reaches by edges
        boolean[] reached = new boolean[n];
        java.util.ArrayDeque<Integer> flood = new java.util.ArrayDeque<>();
        for (int i = 0; i < n; i++) {
            if (g.plaza[i] && roadish(g.grid[i])) {
                reached[i] = true;
                flood.add(i);
            }
        }
        if (fallback >= 0 && roadish(g.grid[fallback])) {
            // no road cell in the square (it is covered): the flood starts where the shortest ways did
            reached[fallback] = true;
            flood.add(fallback);
        }
        while (!flood.isEmpty()) {
            int cur = flood.poll();
            int x = cur % side, z = cur / side;
            for (int d = 0; d < 4; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (nx >= 0 && nz >= 0 && nx < side && nz < side && roadish(g.grid[nz * side + nx]) && !reached[nz * side + nx]) {
                    reached[nz * side + nx] = true;
                    flood.add(nz * side + nx);
                }
            }
        }
        for (int i = 0; i < n; i++) {
            if ((g.grid[i] == PlanGrid.STREET || g.grid[i] == PlanGrid.LANE) && !reached[i]) {
                g.grid[i] = PlanGrid.FREE;
            }
        }
    }
}
