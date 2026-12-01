package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Pure layout of a village or hamlet. A street skeleton (see {@link VillageSkeleton}) is painted around a small
 * square, the buildings are placed along it one after the other with an access path each, and the roads that lead to no building
 * are removed. One occupancy grid, every search bounded. The result depends only on the seed, the site and the catalog.
 */
final class VillagePlanner {
    static final String STYLE_STREET = "street";
    static final String STYLE_LANE = "lane";
    /** Free blocks required between a building and a street or lane. */
    static final int ROAD_MARGIN = 2;
    /** Free blocks required between a building and an access path. */
    static final int ACCESS_MARGIN = 1;
    /** Longest access path, in blocks, from an anchor on the street facade. A recessed anchor adds its depth behind the facade. */
    static final int ACCESS_MAX = 24;
    private static final int MIN_BUILDINGS = 3;
    /** The planned area is a disc of the site radius plus this, the part the site search checked: the extent of a settlement. */
    static final int SITE_EXTRA = 8;
    private static final int GRID_MARGIN = 16;
    /** Lowest value of the plaza edge factor. */
    private static final double PLAZA_MIN_FACTOR = 0.75;
    /** Blocks of square kept all round the paving disc of a round central piece, where the square is narrowest. */
    static final double PLAZA_RING = 3;
    /** Columns past each end of a facade, and blocks in front of it, where the road that serves the building is kept. */
    static final int FACADE_PAD = 2, FACADE_RAY = 14;

    private static final byte FREE = PlanGrid.FREE, STREET = PlanGrid.STREET, LANE = PlanGrid.LANE, BUILDING = PlanGrid.BUILDING,
            ANCHOR = PlanGrid.ANCHOR, RECESS = PlanGrid.RECESS;
    /** Per rotation, the matrix {a, b, c, d} of x' = a x + b z, z' = c x + d z, read from the game. */
    private static final int[][] ROT = new int[Rotation.VALUES.length][];

    static {
        for (int i = 0; i < ROT.length; i++) {
            Vector3i ex = Rotation.VALUES[i].rotateYaw(new Vector3i(1, 0, 0), new Vector3i());
            Vector3i ez = Rotation.VALUES[i].rotateYaw(new Vector3i(0, 0, 1), new Vector3i());
            ROT[i] = new int[] {ex.x, ez.x, ex.z, ez.z};
        }
    }

    private VillagePlanner() {
    }

    /**
     * Plans a village or hamlet around the site centre. A village whose station finds no room is planned again as a hamlet.
     * Returns null when fewer than three buildings are placed.
     */
    static VillagePlan plan(long seed, int cellX, int cellZ, int centerX, int centerZ, boolean village, String zone,
                            VillageCatalog c, Map<String, BuildingTemplate> templates) {
        return plan(seed, cellX, cellZ, centerX, centerZ, village, true, zone, c, templates);
    }

    /**
     * Same as the nine-argument plan. A village planned without station (a balloon station already serves the site) draws no station
     * type and keeps the village layout.
     */
    static VillagePlan plan(long seed, int cellX, int cellZ, int centerX, int centerZ, boolean village, boolean withStation, String zone,
                            VillageCatalog c, Map<String, BuildingTemplate> templates) {
        Planned p = planned(seed, cellX, cellZ, centerX, centerZ, village, withStation, zone, c, templates);
        return p == null ? null : p.plan();
    }

    /** A plan and the world cell where the entrance street of the village ends. */
    record Planned(VillagePlan plan, int entryX, int entryZ) {
    }

    /** Like {@link #plan} but also says where the entrance street ends (for tests of the road network). */
    static Planned planned(long seed, int cellX, int cellZ, int centerX, int centerZ, boolean village, String zone,
                           VillageCatalog c, Map<String, BuildingTemplate> templates) {
        return planned(seed, cellX, cellZ, centerX, centerZ, village, true, zone, c, templates);
    }

    /** Same as the nine-argument planned, with or without a station for a village. */
    static Planned planned(long seed, int cellX, int cellZ, int centerX, int centerZ, boolean village, boolean withStation, String zone,
                           VillageCatalog c, Map<String, BuildingTemplate> templates) {
        long base = cellSeed(seed, cellX, cellZ);
        Layout l = new Layout(base, centerX, centerZ, village, withStation, zone, c, templates);
        l.run();
        if (village && l.stationDropped) {
            l = new Layout(base ^ 1, centerX, centerZ, false, true, zone, c, templates);
            l.run();
        }
        if (l.placedCount() < MIN_BUILDINGS) {
            return null;
        }
        int e = l.skeleton.entryIndex();
        return new Planned(l.toPlan(), e < 0 ? Integer.MIN_VALUE : e % l.side + centerX - l.half, e < 0 ? Integer.MIN_VALUE : e / l.side + centerZ - l.half);
    }

    /** The seed of the plan of a cell. */
    private static long cellSeed(long seed, int cellX, int cellZ) {
        return seed ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL) ^ 0x7111A6E ^ 0x51A7E;
    }

    /** A building being placed, with the geometry of the current candidate position. */
    private static final class Cand {
        BuildingTemplate t;
        int gap, d;
        final int[] sdx = new int[4], sdz = new int[4];
        int rot, ox, oz, minX, maxX, minZ, maxZ, ax, az;
        /** The cells painted as lane for the access path of the building (null before it has one). */
        java.util.Set<Integer> lane;
        /** Every anchor cell of a central piece (several anchors), in the order of the template; null for a building. */
        int[] cax, caz;
        /** The grid values under the box of a round central piece before it was marked, restored when it is unmarked; null otherwise. */
        byte[] under;
    }

    private static final class Layout {
        final SplittableRandom rnd;
        final long base;
        final boolean village;
        final boolean withStation;
        final String zone;
        final VillageCatalog catalog;
        final Map<String, BuildingTemplate> templates;
        final int centerX, centerZ, half, side, radius;
        final PlanGrid g;
        final byte[] grid;
        final List<int[]> rects = new ArrayList<>();
        List<VillageComposition.Pick> picks = List.of();
        Cand[] placed;
        boolean stationDropped;
        VillageSkeleton.Skeleton skeleton;
        VillageSkeleton.Brief brief;
        double plazaR;

        Layout(long base, int centerX, int centerZ, boolean village, boolean withStation, String zone, VillageCatalog c,
               Map<String, BuildingTemplate> templates) {
            this.base = base;
            this.withStation = withStation;
            this.rnd = new SplittableRandom(base);
            this.village = village;
            this.zone = zone;
            this.catalog = c;
            this.templates = templates;
            this.centerX = centerX;
            this.centerZ = centerZ;
            int site = village ? VillageSites.VILLAGE_RADIUS : VillageSites.HAMLET_RADIUS;
            this.half = site + GRID_MARGIN;
            this.side = 2 * half;
            this.radius = site + SITE_EXTRA;
            this.g = new PlanGrid(half, radius);
            this.grid = g.grid;
        }

        int placedCount() {
            int n = 0;
            for (Cand c : placed) {
                if (c != null) {
                    n++;
                }
            }
            return n;
        }

        void run() {
            List<VillageComposition.Pick> drawn = VillageComposition.draw(rnd, catalog, village, zone, withStation);
            picks = new ArrayList<>();
            for (VillageComposition.Pick p : drawn) {
                if (templates.containsKey(p.prefab())) {
                    picks.add(p);
                } else if (p.type().equals("station")) {
                    stationDropped = true;
                }
            }
            if (village && picks.stream().noneMatch(p -> VillageComposition.isFood(catalog, p.type()))) {
                // a village always has a food shop: the catalog draw gave none that can be built
                VillageComposition.Pick food = VillageComposition.foodFallback(rnd, catalog, zone, templates);
                if (food != null) {
                    picks.add(!picks.isEmpty() && picks.get(0).type().equals("station") ? 1 : 0, food);
                }
            }
            placed = new Cand[picks.size()];
            int n = picks.size();
            double[] width = new double[n], depth = new double[n];
            boolean[] isPublic = new boolean[n], center = new boolean[n];
            int centerIdx = -1;
            for (int i = 0; i < n; i++) {
                VillageComposition.Pick p = picks.get(i);
                BuildingTemplate t = templates.get(p.prefab());
                boolean vertical = t.street() == BuildingTemplate.Side.NORTH || t.street() == BuildingTemplate.Side.SOUTH;
                int w = t.maxX() - t.minX() + 1, d = t.maxZ() - t.minZ() + 1;
                width[i] = vertical ? w : d;
                depth[i] = vertical ? d : w;
                isPublic[i] = p.category() == VillageCatalog.Category.PUBLIC;
                if (p.center() && centerIdx < 0) {
                    centerIdx = i;
                    center[i] = true;
                }
            }
            plazaR = (village ? 5 : 4) + rnd.nextInt(village ? 4 : 3);
            if (centerIdx >= 0) {
                BuildingTemplate t = templates.get(picks.get(centerIdx).prefab());
                if (t.paving() != null) {
                    // a round central piece: a round square with a ring of square all round its paving disc
                    plazaR = Math.max(plazaR, (t.paving().r() + PLAZA_RING) / VillageSkeleton.minFactor(VillageSkeleton.ROUND_WOBBLE));
                } else {
                    double halfDiag = StrictMath.hypot(t.maxX() - t.minX() + 1, t.maxZ() - t.minZ() + 1) / 2;
                    plazaR = Math.max(plazaR, (halfDiag + 2) / PLAZA_MIN_FACTOR);
                }
            }
            brief = new VillageSkeleton.Brief(village, plazaR, width, depth, isPublic, center, radius,
                    centerIdx >= 0 ? centralAngles(templates.get(picks.get(centerIdx).prefab())) : null);
            VillageSkeleton sk = new StreetSkeleton(!village);
            skeleton = sk.build(g, rnd, brief);
            if (centerIdx >= 0) {
                placeCenter(centerIdx);
                if (placed[centerIdx] == null) {
                    centerIdx = -1;
                }
            }
            for (int i = 0; i < n; i++) {
                if (i != centerIdx) {
                    placeOne(i);
                }
            }
            for (int i = 0; i < n; i++) {
                if (placed[i] == null && picks.get(i).type().equals("station")) {
                    stationDropped = true;
                }
            }
            List<Integer> targets = new ArrayList<>();
            for (Cand c : placed) {
                if (c == null) {
                    continue;
                }
                if (c.cax != null) {
                    // a central piece: a way to the square stays from every anchor, it has no street facade
                    for (int k = 0; k < c.cax.length; k++) {
                        targets.add(c.caz[k] * side + c.cax[k]);
                    }
                } else {
                    targets.add(c.az * side + c.ax);
                    facadeTargets(c, targets);
                }
            }
            targets.add(skeleton.entryIndex());
            int[] list = new int[targets.size()];
            for (int i = 0; i < list.length; i++) {
                list[i] = targets.get(i);
            }
            RoadPruner.prune(g, list);
        }

        /**
         * Per rotation and per anchor of a central piece (several anchors), the angle (atan2 of z, x) from the centre of its box to the
         * anchor once turned: the street layout aims the main street at one of them. Null for a building with one anchor.
         */
        static double[][] centralAngles(BuildingTemplate t) {
            if (!t.central()) {
                return null;
            }
            double mx = (t.minX() + t.maxX()) / 2.0, mz = (t.minZ() + t.maxZ()) / 2.0;
            double[][] out = new double[4][t.anchors().size()];
            for (int r = 0; r < 4; r++) {
                int[] m = ROT[r];
                for (int k = 0; k < t.anchors().size(); k++) {
                    Vector3i a = t.anchors().get(k).at();
                    double dx = a.x - mx, dz = a.z - mz;
                    out[r][k] = StrictMath.atan2(m[2] * dx + m[3] * dz, m[0] * dx + m[1] * dz);
                }
            }
            return out;
        }

        /**
         * The first road cell in front of every column of the street facade, two columns past each end: the road that serves the
         * building stays along its whole facade.
         */
        void facadeTargets(Cand c, List<Integer> out) {
            int fx = c.sdx[c.rot], fz = c.sdz[c.rot];
            int from = fx != 0 ? c.minZ - FACADE_PAD : c.minX - FACADE_PAD, to = fx != 0 ? c.maxZ + FACADE_PAD : c.maxX + FACADE_PAD;
            for (int a = from; a <= to; a++) {
                int x = fx > 0 ? c.maxX : fx < 0 ? c.minX : a, z = fz > 0 ? c.maxZ : fz < 0 ? c.minZ : a;
                for (int step = 1; step <= FACADE_RAY; step++) {
                    int nx = x + fx * step, nz = z + fz * step;
                    if (!g.in(nx, nz) || grid[nz * side + nx] >= BUILDING) {
                        break;
                    }
                    if (PlanGrid.road(grid[nz * side + nx])) {
                        out.add(nz * side + nx);
                        break;
                    }
                }
            }
        }

        // ---- placement ----

        Cand candidate(int idx) {
            Cand c = new Cand();
            c.t = templates.get(picks.get(idx).prefab());
            c.gap = 1 + rnd.nextInt(3);
            c.d = VillageSkeleton.D_MIN + rnd.nextInt(VillageSkeleton.D_MAX - VillageSkeleton.D_MIN + 1);
            for (int r = 0; r < 4; r++) {
                int[] m = ROT[r];
                int dx = c.t.street().dx(), dz = c.t.street().dz();
                c.sdx[r] = m[0] * dx + m[1] * dz;
                c.sdz[r] = m[2] * dx + m[3] * dz;
            }
            return c;
        }

        /** Computes the footprint of the building for a rotation, with the anchor on the given cell. */
        void aim(Cand c, int rot, int ax, int az) {
            int[] m = ROT[rot];
            BuildingTemplate t = c.t;
            c.rot = rot;
            c.ax = ax;
            c.az = az;
            c.ox = ax - (m[0] * t.anchor().x + m[1] * t.anchor().z);
            c.oz = az - (m[2] * t.anchor().x + m[3] * t.anchor().z);
            int x1 = m[0] * t.minX() + m[1] * t.minZ(), z1 = m[2] * t.minX() + m[3] * t.minZ();
            int x2 = m[0] * t.maxX() + m[1] * t.maxZ(), z2 = m[2] * t.maxX() + m[3] * t.maxZ();
            c.minX = c.ox + Math.min(x1, x2);
            c.maxX = c.ox + Math.max(x1, x2);
            c.minZ = c.oz + Math.min(z1, z2);
            c.maxZ = c.oz + Math.max(z1, z2);
            if (t.central()) {
                int k = t.anchors().size();
                c.cax = new int[k];
                c.caz = new int[k];
                for (int i = 0; i < k; i++) {
                    Vector3i a = t.anchors().get(i).at();
                    c.cax[i] = c.ox + m[0] * a.x + m[1] * a.z;
                    c.caz[i] = c.oz + m[2] * a.x + m[3] * a.z;
                }
            }
        }

        /**
         * Tries to put the street facade of the building on a cell, turned towards (vx, vz), clear of roads and of neighbours.
         * The anchor goes behind the facade by the recess of the template, on the same line across the street.
         */
        boolean fit(Cand c, int fx, int fz, double vx, double vz) {
            if (!g.in(fx, fz) || PlanGrid.road(grid[fz * side + fx])) {
                return false;
            }
            int rot = 0;
            double best = -Double.MAX_VALUE;
            for (int r = 0; r < 4; r++) {
                double dot = c.sdx[r] * vx + c.sdz[r] * vz;
                if (dot > best) {
                    best = dot;
                    rot = r;
                }
            }
            int inset = c.t.facadeInset();
            int ax = fx - c.sdx[rot] * inset;
            int az = fz - c.sdz[rot] * inset;
            if (!g.in(ax, az)) {
                return false;
            }
            aim(c, rot, ax, az);
            return clear(c, true) && facadeServed(c);
        }

        /** Whether at least 80 percent of the columns of the street facade (with the padding) have a road within FACADE_RAY blocks in front. */
        boolean facadeServed(Cand c) {
            int fx = c.sdx[c.rot], fz = c.sdz[c.rot];
            int from = fx != 0 ? c.minZ - FACADE_PAD : c.minX - FACADE_PAD, to = fx != 0 ? c.maxZ + FACADE_PAD : c.maxX + FACADE_PAD;
            int with = 0;
            for (int a = from; a <= to; a++) {
                int x = fx > 0 ? c.maxX : fx < 0 ? c.minX : a, z = fz > 0 ? c.maxZ : fz < 0 ? c.minZ : a;
                for (int step = 1; step <= FACADE_RAY; step++) {
                    int nx = x + fx * step, nz = z + fz * step;
                    if (!g.in(nx, nz) || grid[nz * side + nx] >= BUILDING) {
                        break;
                    }
                    if (PlanGrid.road(grid[nz * side + nx])) {
                        with++;
                        break;
                    }
                }
            }
            return with >= 0.8 * (to - from + 1);
        }

        boolean clear(Cand c, boolean roadMargin) {
            if (!g.in(c.minX, c.minZ) || !g.in(c.minX, c.maxZ) || !g.in(c.maxX, c.minZ) || !g.in(c.maxX, c.maxZ)) {
                return false;
            }
            if (roadMargin) {
                int m = ROAD_MARGIN;
                for (int z = c.minZ - m; z <= c.maxZ + m; z++) {
                    for (int x = c.minX - m; x <= c.maxX + m; x++) {
                        int i = z * side + x;
                        if (PlanGrid.road(grid[i]) && (!g.access[i] || x >= c.minX - ACCESS_MARGIN && x <= c.maxX + ACCESS_MARGIN
                                && z >= c.minZ - ACCESS_MARGIN && z <= c.maxZ + ACCESS_MARGIN)) {
                            return false;
                        }
                    }
                }
            }
            for (int[] r : rects) {
                if (c.minX - c.gap <= r[1] && c.maxX + c.gap >= r[0] && c.minZ - c.gap <= r[3] && c.maxZ + c.gap >= r[2]) {
                    return false;
                }
            }
            return true;
        }

        /** Whether the cell of the building box holds a solid block of the template (an open recess or garden does not). */
        boolean solidCell(Cand c, int x, int z) {
            int[] m = ROT[c.rot];
            int dx = x - c.ox, dz = z - c.oz;
            return c.t.solidAt(m[0] * dx + m[2] * dz, m[1] * dx + m[3] * dz);
        }

        /** Whether the cell of the box lies on the paving disc of a round central piece (always true for a building). */
        boolean pavedCell(Cand c, int x, int z) {
            if (c.t.paving() == null) {
                return true;
            }
            int[] m = ROT[c.rot];
            int dx = x - c.ox, dz = z - c.oz;
            return c.t.paving().contains(m[0] * dx + m[2] * dz, m[1] * dx + m[3] * dz);
        }

        /**
         * Marks the solid columns of the building as BUILDING and the open ones of its box as RECESS, which only its own access path crosses.
         * A round central piece marks only its paving disc: the square keeps the corners of the box, up to the paving.
         */
        void mark(Cand c) {
            c.under = c.t.paving() != null ? new byte[(c.maxX - c.minX + 1) * (c.maxZ - c.minZ + 1)] : null;
            for (int z = c.minZ; z <= c.maxZ; z++) {
                for (int x = c.minX; x <= c.maxX; x++) {
                    if (c.under != null) {
                        c.under[(z - c.minZ) * (c.maxX - c.minX + 1) + (x - c.minX)] = grid[z * side + x];
                        if (!pavedCell(c, x, z)) {
                            continue;
                        }
                    }
                    grid[z * side + x] = solidCell(c, x, z) ? BUILDING : RECESS;
                }
            }
            rects.add(new int[] {c.minX, c.maxX, c.minZ, c.maxZ});
        }

        void unmark(Cand c) {
            for (int z = c.minZ; z <= c.maxZ; z++) {
                for (int x = c.minX; x <= c.maxX; x++) {
                    grid[z * side + x] = c.under != null ? c.under[(z - c.minZ) * (c.maxX - c.minX + 1) + (x - c.minX)] : FREE;
                }
            }
            c.under = null;
            rects.remove(rects.size() - 1);
        }

        /** Marks the building, then joins its anchor to the road. Undoes the marking when no access path exists. */
        boolean commit(Cand c, int idx) {
            mark(c);
            if (access(c)) {
                placed[idx] = c;
                return true;
            }
            unmark(c);
            return false;
        }

        /**
         * Shortest 4-neighbour path (uniform cost, at most ACCESS_MAX blocks plus the recess depth) from the anchor of the building to
         * any road, avoiding buildings, painted 3 blocks wide. The open cells of its own box are walkable.
         */
        boolean access(Cand c) {
            return accessFrom(c, c.ax, c.az, ACCESS_MAX + Math.max(0, c.t.facadeInset()), null);
        }

        /**
         * Joins the anchors of a central piece to the road, each by its own shortest path, which crosses the box of the piece only from the
         * anchor straight out to the edge of its side (the paving stays whole). True when at least one anchor is joined.
         */
        boolean accessCentral(Cand c) {
            boolean any = false;
            for (int k = 0; k < c.cax.length; k++) {
                java.util.Set<Integer> before = c.lane;
                BuildingTemplate.Side out = c.t.anchors().get(k).side().rotated(Rotation.VALUES[c.rot]);
                java.util.Set<Integer> exit = new java.util.HashSet<>();
                for (int x = c.cax[k] + out.dx(), z = c.caz[k] + out.dz(); inBox(c, x, z) && g.in(x, z); x += out.dx(), z += out.dz()) {
                    exit.add(z * side + x);
                }
                boolean joined = accessFrom(c, c.cax[k], c.caz[k], ACCESS_MAX + PrefabAnchors.CENTRAL_INSET, exit);
                if (before != null) {
                    if (c.lane != before) {
                        before.addAll(c.lane);
                    }
                    c.lane = before;
                }
                any |= joined;
            }
            return any;
        }

        /**
         * Shortest path from the anchor cell (ax, az) to a road, painted as access path. The box of a central piece (exit not null) is
         * crossed only by the cells of exit, else the open cells of the box are walkable.
         */
        boolean accessFrom(Cand c, int ax, int az, int limit, java.util.Set<Integer> exit) {
            boolean closed = exit != null;
            int start = az * side + ax;
            byte v = grid[start];
            if (PlanGrid.road(v)) {
                return true;
            }
            int stamp = ++g.epoch;
            int qn = 0;
            g.queue[qn++] = start;
            g.mark[start] = stamp;
            g.parent[start] = -1;
            g.dist[start] = 0;
            int goal = -1;
            for (int head = 0; head < qn && goal < 0; head++) {
                int cur = g.queue[head];
                if (g.dist[cur] >= limit) {
                    break;
                }
                int cx = cur % side, cz = cur / side;
                for (int d = 0; d < 4; d++) {
                    int nx = cx + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = cz + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (!g.in(nx, nz)) {
                        continue;
                    }
                    int ni = nz * side + nx;
                    if (g.mark[ni] == stamp || (grid[ni] >= BUILDING && !(grid[ni] == RECESS && inBox(c, nx, nz) && (!closed || exit.contains(ni))))) {
                        continue;
                    }
                    g.mark[ni] = stamp;
                    g.parent[ni] = cur;
                    g.dist[ni] = g.dist[cur] + 1;
                    if (PlanGrid.road(grid[ni])) {
                        goal = ni;
                        break;
                    }
                    g.queue[qn++] = ni;
                }
            }
            if (goal < 0) {
                return false;
            }
            grid[start] = v == BUILDING ? ANCHOR : LANE;
            g.access[start] = true;
            c.lane = new java.util.HashSet<>();
            c.lane.add(start);
            for (int cur = g.parent[goal]; cur >= 0; cur = g.parent[cur]) {
                int x = cur % side, z = cur / side;
                paintAccess(c, x, z, true, exit);
            }
            for (int cur = g.parent[goal]; cur >= 0; cur = g.parent[cur]) {
                paintAccess(c, cur % side, cur / side, false, exit);
            }
            return true;
        }

        /**
         * Paints the strip around a path cell: its four neighbours first, then the diagonal cells that have both of their
         * orthogonal cells painted, so that every painted cell is joined to the path by an edge.
         */
        void paintAccess(Cand c, int x, int z, boolean cross, java.util.Set<Integer> exit) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if ((dx != 0 && dz != 0) == cross) {
                        continue;
                    }
                    int nx = x + dx, nz = z + dz;
                    if (!g.in(nx, nz)) {
                        continue;
                    }
                    int ni = nz * side + nx;
                    if (cross || isRoadCell(nx, nz - dz) && isRoadCell(nx - dx, nz)) {
                        if (grid[ni] == FREE || grid[ni] == RECESS && inBox(c, nx, nz) && (exit == null || exit.contains(ni))) {
                            grid[ni] = LANE;
                            g.access[ni] = true;
                            c.lane.add(ni);
                        }
                    }
                }
            }
        }

        boolean isRoadCell(int x, int z) {
            byte v = grid[z * side + x];
            return v == STREET || v == LANE || v == ANCHOR;
        }

        boolean inBox(Cand c, int x, int z) {
            return x >= c.minX && x <= c.maxX && z >= c.minZ && z <= c.maxZ;
        }

        /**
         * The fountain or square building goes on the square, facing the entrance street, its box centred on the square. Roads under it
         * are erased. A central piece (several anchors) faces no street: it takes the rotation the street layout chose so that the main
         * street aims at one of its anchors, and every anchor is joined to the road.
         */
        void placeCenter(int idx) {
            Cand c = candidate(idx);
            double ex = StrictMath.cos(skeleton.entryAngle()), ez = StrictMath.sin(skeleton.entryAngle());
            int rot = 0;
            double best = -2;
            for (int r = 0; r < 4; r++) {
                double dot = c.sdx[r] * ex + c.sdz[r] * ez;
                if (dot > best) {
                    best = dot;
                    rot = r;
                }
            }
            if (c.t.central()) {
                rot = Math.max(0, skeleton.centralRotation());
            }
            aim(c, rot, half, half);
            if (c.t.paving() != null) {
                // a round central piece: its paving disc is centred on the square
                double[] at = c.t.paving().world(Rotation.VALUES[rot], c.ox, c.oz);
                aim(c, rot, 2 * half - (int) Math.round(at[0]), 2 * half - (int) Math.round(at[1]));
            } else {
                int cxm = (c.minX + c.maxX) / 2, czm = (c.minZ + c.maxZ) / 2;
                aim(c, rot, 2 * half - cxm, 2 * half - czm);
            }
            c.gap = 0;
            if (!clear(c, false)) {
                return;
            }
            mark(c);
            g.connect(plazaR * 1.25 + 1);
            if (c.cax != null ? accessCentral(c) : access(c)) {
                placed[idx] = c;
            } else {
                unmark(c);
                g.connect(plazaR * 1.25 + 1);
            }
        }

        /** Places a building on its preferred slot, then on the other slots by room left, then on a lane grown for it. */
        void placeOne(int idx) {
            Cand c = candidate(idx);
            List<VillageSkeleton.Slot> slots = skeleton.slots();
            int pref = skeleton.preferred()[idx];
            if (pref >= 0 && scan(c, idx, slots.get(pref))) {
                return;
            }
            boolean[] tried = new boolean[slots.size()];
            if (pref >= 0) {
                tried[pref] = true;
                if ((pref ^ 1) < slots.size() && scan(c, idx, slots.get(pref ^ 1))) {
                    return;
                }
                if ((pref ^ 1) < slots.size()) {
                    tried[pref ^ 1] = true;
                }
            }
            for (int round = 0; round < slots.size(); round++) {
                int best = -1;
                double room = -Double.MAX_VALUE;
                for (int q = 0; q < slots.size(); q++) {
                    VillageSkeleton.Slot s = slots.get(q);
                    if (!tried[q] && s.cap - s.load > room) {
                        room = s.cap - s.load;
                        best = q;
                    }
                }
                if (best < 0) {
                    break;
                }
                tried[best] = true;
                if (scan(c, idx, slots.get(best))) {
                    return;
                }
            }
            laneRetry(c, idx);
        }

        /**
         * Slides along one side of a street from the cursor of the slot, one block at a time, so that buildings pack one after
         * the other with their drawn gap. The facade goes d free blocks from the road edge, d drawn per building, and one or
         * two blocks further back when that is the only way to clear the road or a neighbour.
         */
        boolean scan(Cand c, int idx, VillageSkeleton.Slot slot) {
            VillageSkeleton.Street st = slot.street;
            int n = st.n;
            if (n == 0) {
                return false;
            }
            int window = (int) Math.min(n, Math.max(40, slot.cap - slot.load + 30));
            int from = brief.isPublic()[idx] ? slot.cursor : Math.max(slot.cursor, slot.houseFrom);
            for (int j = 0; j < window; j++) {
                int i = from + slot.dir * j;
                if (st.closed) {
                    i = ((i % n) + n) % n;
                } else if (i < 0 || i >= n) {
                    break;
                }
                for (int e = 0; e < 3; e++) {
                    double off = st.reach + c.d + e;
                    int ax = half + (int) Math.round(st.x[i] + slot.side * st.nx[i] * off);
                    int az = half + (int) Math.round(st.z[i] + slot.side * st.nz[i] * off);
                    if (fit(c, ax, az, -slot.side * st.nx[i], -slot.side * st.nz[i]) && commit(c, idx)) {
                        slot.cursor = i;
                        slot.load += brief.width()[idx] + 2;
                        return true;
                    }
                }
            }
            return false;
        }

        int[] coarse;

        /**
         * Last resort: grows a lane from the road towards the largest free area, drifting a little as it goes, then tries the
         * building once along it. The lane is removed again when the building does not fit.
         */
        void laneRetry(Cand c, int idx) {
            BuildingTemplate t = c.t;
            int win = Math.max(t.maxX() - t.minX(), t.maxZ() - t.minZ()) + 1 + 2 * ROAD_MARGIN + 2;
            int blocks = (win + 3) / 4;
            int cs = side / 4;
            if (blocks >= cs - 2) {
                return;
            }
            if (coarse == null) {
                coarse = new int[cs * cs];
            }
            for (int bz = 0; bz < cs; bz++) {
                for (int bx = 0; bx < cs; bx++) {
                    int n = 0;
                    for (int z = 0; z < 4; z++) {
                        for (int x = 0; x < 4; x++) {
                            n += grid[(bz * 4 + z) * side + bx * 4 + x] == FREE && g.in(bx * 4 + x, bz * 4 + z) ? 1 : 0;
                        }
                    }
                    coarse[bz * cs + bx] = n;
                }
            }
            int bestFree = -1;
            long bestDist = 0;
            int tx = half, tz = half;
            for (int bz = 1; bz + blocks <= cs - 1; bz++) {
                for (int bx = 1; bx + blocks <= cs - 1; bx++) {
                    int free = 0;
                    for (int z = 0; z < blocks; z++) {
                        for (int x = 0; x < blocks; x++) {
                            free += coarse[(bz + z) * cs + bx + x];
                        }
                    }
                    long dx = (bx + blocks / 2) * 4L - half, dz = (bz + blocks / 2) * 4L - half;
                    long dist = dx * dx + dz * dz;
                    if (free > bestFree || (free == bestFree && dist < bestDist)) {
                        bestFree = free;
                        bestDist = dist;
                        tx = (bx + blocks / 2) * 4;
                        tz = (bz + blocks / 2) * 4;
                    }
                }
            }
            int startIdx = g.nearestRoadIndex(tx, tz);
            if (startIdx < 0) {
                return;
            }
            int sx = startIdx % side, sz = startIdx / side;
            double heading = StrictMath.atan2(tz - sz, tx - sx);
            int length = 16 + rnd.nextInt(17);
            List<Integer> painted = new ArrayList<>();
            VillageSkeleton.Street lane = new VillageSkeleton.Street();
            lane.reach = VillageSkeleton.LANE_REACH;
            lane.x = new double[length];
            lane.z = new double[length];
            lane.nx = new double[length];
            lane.nz = new double[length];
            int n = 0;
            double x = sx, z = sz;
            int lastX = sx, lastZ = sz;
            for (int s = 1; s <= length; s++) {
                if (s % 6 == 0) {
                    heading += (rnd.nextDouble() * 2 - 1) * Math.toRadians(12);
                }
                x += StrictMath.cos(heading);
                z += StrictMath.sin(heading);
                int cx = (int) Math.round(x), cz = (int) Math.round(z);
                if (cx != lastX && cz != lastZ) {
                    if (!laneCell(cx, lastZ, painted)) {
                        break;
                    }
                }
                if (!laneCell(cx, cz, painted)) {
                    break;
                }
                lastX = cx;
                lastZ = cz;
                lane.x[n] = x - half;
                lane.z[n] = z - half;
                lane.nx[n] = -StrictMath.sin(heading);
                lane.nz[n] = StrictMath.cos(heading);
                n++;
            }
            lane.n = n;
            if (n >= 4) {
                for (int s = 1; s >= -1; s -= 2) {
                    VillageSkeleton.Slot slot = new VillageSkeleton.Slot(lane, s, 1, 0, n, false);
                    if (scan(c, idx, slot)) {
                        return;
                    }
                }
            }
            for (int cell : painted) {
                grid[cell] = FREE;
            }
        }

        /** Paints a 3 x 3 block of lane on free cells. False when the centre cell is outside the area or a building. */
        boolean laneCell(int x, int z, List<Integer> painted) {
            if (!g.in(x, z) || grid[z * side + x] >= BUILDING) {
                return false;
            }
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (g.in(x + dx, z + dz) && grid[(z + dz) * side + x + dx] == FREE) {
                        grid[(z + dz) * side + x + dx] = LANE;
                        painted.add((z + dz) * side + x + dx);
                    }
                }
            }
            return true;
        }

        // ---- result ----

        VillagePlan toPlan() {
            int ox = centerX - half, oz = centerZ - half;
            List<VillagePlan.Placed> out = new ArrayList<>();
            List<Cand> cands = new ArrayList<>();
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (int i = 0; i < picks.size(); i++) {
                Cand c = placed[i];
                if (c == null) {
                    continue;
                }
                VillageComposition.Pick p = picks.get(i);
                out.add(new VillagePlan.Placed(p.type(), p.prefab(), c.ox + ox, c.oz + oz, Rotation.VALUES[c.rot], c.ax + ox, c.az + oz,
                        c.minX + ox, c.maxX + ox, c.minZ + oz, c.maxZ + oz));
                cands.add(c);
                minX = Math.min(minX, c.minX + ox);
                maxX = Math.max(maxX, c.maxX + ox);
                minZ = Math.min(minZ, c.minZ + oz);
                maxZ = Math.max(maxZ, c.maxZ + oz);
            }
            List<VillagePlan.RoadCell> roads = new ArrayList<>();
            for (int z = 0; z < side; z++) {
                for (int x = 0; x < side; x++) {
                    byte v = grid[z * side + x];
                    if (v == STREET || v == LANE || v == ANCHOR) {
                        roads.add(new VillagePlan.RoadCell(x + ox, z + oz, v == STREET ? STYLE_STREET : STYLE_LANE));
                        minX = Math.min(minX, x + ox);
                        maxX = Math.max(maxX, x + ox);
                        minZ = Math.min(minZ, z + oz);
                        maxZ = Math.max(maxZ, z + oz);
                    }
                }
            }
            List<VillagePlan.Spare> spares = village ? spares(out, cands, new int[] {minX, maxX, minZ, maxZ}) : List.of();
            int m = VillagePlan.MARGIN;
            VillagePlan plan = new VillagePlan(village, out, roads, minX - m, maxX + m, minZ - m, maxZ + m, spares);
            if (village && !spares.isEmpty() && out.stream().noneMatch(b -> VillageComposition.isFood(catalog, b.type()))) {
                // no food shop found a place of its own: the first spare takes the slot of a house
                plan = VillageFood.with(plan, spares.get(0));
            }
            return plan;
        }

        /** Most spare places kept: the builder tries them one after the other, each costing the plan of a plot. */
        static final int MAX_SPARES = 8;

        /**
         * The places where a food shop could stand on the slot of a placed house: the shop with its street side where the house has its own,
         * its facade on the facade of the house (see {@link #turned}, so the access path of the house serves it), on cells that are free or the house's own, clear of the other
         * buildings by one block and of the roads as a building is (the access path of the house excepted), inside the area of the layout
         * (hull: minX, maxX, minZ, maxZ of the buildings and roads in world blocks). The food shops of the draw come first, then the food
         * types of the catalog the draw did not give. Nearest the square first, a house nearer the square before a farther one. Read only.
         */
        List<VillagePlan.Spare> spares(List<VillagePlan.Placed> out, List<Cand> cands, int[] hull) {
            String zoneKey = VillageComposition.zoneKey(zone);
            List<String[]> foods = new ArrayList<>();
            for (VillageComposition.Pick p : picks) {
                if (VillageComposition.isFood(catalog, p.type()) && foods.stream().noneMatch(f -> f[1].equals(p.prefab()))) {
                    foods.add(new String[] {p.type(), p.prefab()});
                }
            }
            for (VillageCatalog.BuildingType t : catalog.types()) {
                if (t.food() && foods.stream().noneMatch(f -> f[0].equals(t.id()))) {
                    List<VillageCatalog.Variant> pool = VillageComposition.usable(t, zoneKey, templates);
                    if (!pool.isEmpty()) {
                        foods.add(new String[] {t.id(), pool.get(0).prefab()});
                    }
                }
            }
            int ox = centerX - half, oz = centerZ - half;
            List<VillagePlan.Spare> found = new ArrayList<>();
            List<Double> distance = new ArrayList<>();
            for (int i = 0; i < out.size(); i++) {
                VillagePlan.Placed house = out.get(i);
                if (!houseType(house.type())) {
                    continue;
                }
                Cand h = cands.get(i);
                for (String[] f : foods) {
                    BuildingTemplate t = templates.get(f[1]);
                    if (t == null) {
                        continue;
                    }
                    Cand s = null;
                    for (int[] shift : SHIFTS) {
                        Cand c = turned(t, h, shift[0], shift[1]);
                        if (c != null && c.minX + ox >= hull[0] && c.maxX + ox <= hull[1] && c.minZ + oz >= hull[2] && c.maxZ + oz <= hull[3] && spareFits(c, h)) {
                            s = c;
                            break;
                        }
                    }
                    if (s == null) {
                        continue;
                    }
                    found.add(new VillagePlan.Spare(new VillagePlan.Placed(f[0], f[1], s.ox + ox, s.oz + oz, Rotation.VALUES[s.rot], s.ax + ox, s.az + oz,
                            s.minX + ox, s.maxX + ox, s.minZ + oz, s.maxZ + oz), house));
                    distance.add(Math.hypot(h.ax - half, h.az - half));
                }
            }
            Integer[] order = new Integer[found.size()];
            for (int i = 0; i < order.length; i++) {
                order[i] = i;
            }
            java.util.Arrays.sort(order, (a, b) -> Double.compare(distance.get(a), distance.get(b)));
            List<VillagePlan.Spare> sorted = new ArrayList<>();
            for (int i = 0; i < order.length && i < MAX_SPARES; i++) {
                sorted.add(found.get(order[i]));
            }
            return List.copyOf(sorted);
        }

        /**
         * The building of template t on the slot of the house h: turned so that its street side faces where the street side of the house
         * does, its facade on the facade of the house moved out by out blocks (towards the street) and aside by side blocks, so that its
         * anchor lies on the access path of the house. Null when the anchor is elsewhere (a deep recess does not reach the path).
         */
        Cand turned(BuildingTemplate t, Cand h, int out, int side) {
            Cand s = new Cand();
            s.t = t;
            for (int r = 0; r < 4; r++) {
                int[] m = ROT[r];
                int dx = t.street().dx(), dz = t.street().dz();
                s.sdx[r] = m[0] * dx + m[1] * dz;
                s.sdz[r] = m[2] * dx + m[3] * dz;
            }
            int rot = -1;
            for (int r = 0; r < 4 && rot < 0; r++) {
                if (s.sdx[r] == h.sdx[h.rot] && s.sdz[r] == h.sdz[h.rot]) {
                    rot = r;
                }
            }
            if (rot < 0) {
                return null;
            }
            int hx = h.sdx[h.rot], hz = h.sdz[h.rot];
            int fx = h.ax + hx * (h.t.facadeInset() + out) - hz * side, fz = h.az + hz * (h.t.facadeInset() + out) + hx * side;
            int ax = fx - s.sdx[rot] * t.facadeInset(), az = fz - s.sdz[rot] * t.facadeInset();
            if (!g.in(ax, az) || !(ax == h.ax && az == h.az || h.lane != null && h.lane.contains(az * this.side + ax))) {
                return null;
            }
            aim(s, rot, ax, az);
            return s;
        }

        /** Offsets of the facade of a shop from the facade of the house it replaces, tried in this order: {out, side}. */
        private static final int[][] SHIFTS = {{0, 0}, {0, 1}, {0, -1}, {1, 0}, {-1, 0}, {0, 2}, {0, -2}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

        private boolean houseType(String type) {
            for (VillageCatalog.BuildingType t : catalog.types()) {
                if (t.id().equals(type)) {
                    return t.category() == VillageCatalog.Category.RESIDENTIAL;
                }
            }
            return false;
        }

        /** Whether the building of s (aimed on the anchor of the house h) fits on the slot of h, with h taken away. Does not change the grid. */
        boolean spareFits(Cand s, Cand h) {
            if (!g.in(s.minX, s.minZ) || !g.in(s.minX, s.maxZ) || !g.in(s.maxX, s.minZ) || !g.in(s.maxX, s.maxZ)) {
                return false;
            }
            for (int z = s.minZ; z <= s.maxZ; z++) {
                for (int x = s.minX; x <= s.maxX; x++) {
                    byte v = grid[z * side + x];
                    if (inBox(h, x, z)) {
                        // a solid column of the shop over a road cell of the house's access path is no slot (its anchor cell is the door)
                        if ((x != s.ax || z != s.az) && (PlanGrid.road(v) || v == ANCHOR) && solidCell(s, x, z)) {
                            return false;
                        }
                    } else if (v != FREE) {
                        return false;
                    }
                }
            }
            for (int[] r : rects) {
                if (r[0] == h.minX && r[1] == h.maxX && r[2] == h.minZ && r[3] == h.maxZ) {
                    continue;
                }
                if (s.minX - 1 <= r[1] && s.maxX + 1 >= r[0] && s.minZ - 1 <= r[3] && s.maxZ + 1 >= r[2]) {
                    return false;
                }
            }
            for (int z = s.minZ - ROAD_MARGIN; z <= s.maxZ + ROAD_MARGIN; z++) {
                for (int x = s.minX - ROAD_MARGIN; x <= s.maxX + ROAD_MARGIN; x++) {
                    if (!g.in(x, z)) {
                        continue;
                    }
                    int i = z * side + x;
                    if (!PlanGrid.road(grid[i]) || h.lane != null && h.lane.contains(i)) {
                        continue;
                    }
                    if (!g.access[i] || x >= s.minX - ACCESS_MARGIN && x <= s.maxX + ACCESS_MARGIN && z >= s.minZ - ACCESS_MARGIN && z <= s.maxZ + ACCESS_MARGIN) {
                        return false;
                    }
                }
            }
            return true;
        }
    }
}
