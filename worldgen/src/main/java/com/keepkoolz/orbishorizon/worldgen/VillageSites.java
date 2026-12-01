package com.keepkoolz.orbishorizon.worldgen;

import com.keepkoolz.orbishorizon.api.TerrainProbe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

/** Pure search of the village sites of a land cell: deep inside the allowed biomes, on flat dry ground. */
final class VillageSites {
    /** Step of the biome grid, in blocks. */
    static final int VILLAGE_BIOME_STEP = 64;
    /** Step of the flatness grid inside a site disc, in blocks. */
    static final int VILLAGE_FLAT_STEP = 8;
    /** Largest accepted height difference inside the site disc of a village. */
    static final int VILLAGE_MAX_RELIEF = 10;
    /** Largest accepted height difference inside the site disc of a hamlet. */
    static final int HAMLET_MAX_RELIEF = 8;
    /** Least distance, in blocks, between the centres of two villages, hamlets or villages without station. */
    static final int SETTLEMENT_SPACING = 400;
    static final int VILLAGE_RADIUS = 80;
    static final int HAMLET_RADIUS = 48;
    /** Extra reach of the flatness disc beyond the village radius. */
    private static final int FLAT_MARGIN = 8;
    /** Candidate cells per side. Together with the one-cell ring this is the 24 x 24 grid of biome reads. */
    private static final int INTERIOR = WorldStationPlanner.LAND_CELL / VILLAGE_BIOME_STEP - 2;
    private static final int SIDE = INTERIOR + 2;
    private static final int FAR = 1 << 20;
    /** Most candidates that reach the terrain probe for one cell. */
    static final int MAX_TRIED = WorldStationPlanner.MAX_SITES * 6;
    /** Most sites kept, and most candidates that reach the terrain probe, for a village or hamlet cell: more fallbacks before a lone station. */
    static final int MAX_VILLAGE_SITES = 8;
    static final int MAX_VILLAGE_TRIED = MAX_VILLAGE_SITES * 6;

    /**
     * Most biome reads that the refused belts of one search may cost: 24 belts of a village without any early stop. A forest site is
     * checked after its relief, so only sites on flat dry ground reach the belt.
     */
    static final int MAX_BELT_READS = 24 * ForestBelt.samples(VILLAGE_RADIUS);

    /** Nearest and farthest distance from a temple portal to the centre of a village planned for it. */
    static final int PORTAL_MIN = 60;
    static final int PORTAL_MAX = 250;
    /** Distance between two rings of candidate centres around a portal, and between two candidates on a ring (arc length). */
    static final int PORTAL_RING_STEP = 30;
    static final int PORTAL_STEP = 30;
    /**
     * Most sites kept for a portal, and most candidates whose biomes, then whose relief, are read: both cover every candidate of the
     * rings, so a plain at the outer ring is found even when the nearer rings are forests and rough ground.
     */
    static final int MAX_PORTAL_SITES = 8;
    static final int MAX_PORTAL_BIOME_TRIED = 240;
    static final int MAX_PORTAL_FLAT_TRIED = MAX_PORTAL_BIOME_TRIED;

    private VillageSites() {
    }

    /** Receives the candidate sites a search refuses, with the reason. Only built when the log that shows them is on. */
    interface Refusals {
        void refused(int x, int z, String reason);
    }

    /** The biome name without its Tile. or Custom. prefix. */
    static String biomeName(String raw) {
        if (raw == null) {
            return "";
        }
        if (raw.startsWith("Tile.")) {
            return raw.substring(5);
        }
        if (raw.startsWith("Custom.")) {
            return raw.substring(7);
        }
        return raw;
    }

    /**
     * Finds the village centres {x, z} of a land cell, best first (the first is the main site).
     * <p>
     * Biome grid: SIDE x SIDE cells of VILLAGE_BIOME_STEP, read once each (576 reads). The INTERIOR x INTERIOR inner cells,
     * centred on the land cell, are the candidates. The outer ring is read one half step outside the cell edge, on the
     * columns just beyond the cell, and counts as forbidden only when its biome is not allowed, so a village keeps away
     * from a neighbouring cell's forbidden biome. The ring sits one grid cell from the inner cells whatever its true distance.
     * A 3-4 chamfer distance (two passes) from the forbidden cells gives each candidate its depth in the biome.
     * @param avoid positions {x, z} of the villages and hamlets already planned or built
     */
    static List<int[]> find(long seed, int cellX, int cellZ, TerrainProbe t, Set<String> biomes, int radius, List<int[]> avoid) {
        return find(seed, cellX, cellZ, t, biomes, radius, avoid, WorldStationPlanner.MAX_SITES, MAX_TRIED);
    }

    /** Same as the seven-argument find, keeping at most maxSites sites and probing the terrain for at most maxTried candidates. */
    static List<int[]> find(long seed, int cellX, int cellZ, TerrainProbe t, Set<String> biomes, int radius, List<int[]> avoid,
                            int maxSites, int maxTried) {
        return find(seed, cellX, cellZ, t, biomes, radius, avoid, maxSites, maxTried, List.of());
    }

    /**
     * Same as the nine-argument find, also leaving out the candidates within StationClearance.POSITION of one of the stations (a hamlet
     * keeps that room from a station, see StationClearance).
     */
    static List<int[]> find(long seed, int cellX, int cellZ, TerrainProbe t, Set<String> biomes, int radius, List<int[]> avoid,
                            int maxSites, int maxTried, List<StationClearance.Station> stations) {
        return find(seed, cellX, cellZ, t, biomes, radius, avoid, maxSites, maxTried, stations, null);
    }

    /** Same as the ten-argument find, telling each candidate it refuses to refusals (null: nobody listens). */
    static List<int[]> find(long seed, int cellX, int cellZ, TerrainProbe t, Set<String> biomes, int radius, List<int[]> avoid,
                            int maxSites, int maxTried, List<StationClearance.Station> stations, Refusals refusals) {
        return find(seed, cellX, cellZ, t, biomes, radius, avoid, maxSites, maxTried, stations, refusals, Set.of());
    }

    /**
     * Same as the eleven-argument find. A candidate whose centre biome is one of the forest biomes (a subset of biomes) is kept only
     * when the forest goes on around the settlement, see {@link ForestBelt}. A candidate in another biome follows the usual rules.
     */
    static List<int[]> find(long seed, int cellX, int cellZ, TerrainProbe t, Set<String> biomes, int radius, List<int[]> avoid,
                            int maxSites, int maxTried, List<StationClearance.Station> stations, Refusals refusals, Set<String> forest) {
        List<int[]> sites = new ArrayList<>();
        long[] beltReads = {0};
        int base = WorldStationPlanner.LAND_CELL;
        int baseX = cellX * base, baseZ = cellZ * base;
        // Two depths: a candidate centred in a forest biome is deep in the permitted biomes with the forests, any other candidate keeps the
        // rules of before (a forest cell is a forbidden cell for it), so a plain never swallows a small wood.
        int[][] depth = new int[SIDE][SIDE];
        int[][] plainDepth = new int[SIDE][SIDE];
        boolean[][] forestCell = new boolean[SIDE][SIDE];
        boolean anyForest = false;
        for (int i = 0; i < SIDE; i++) {
            for (int j = 0; j < SIDE; j++) {
                String b = biomeName(t.biome(gridX(baseX, i), gridX(baseZ, j)));
                depth[i][j] = biomes.contains(b) ? FAR : 0;
                forestCell[i][j] = forest.contains(b);
                anyForest |= forestCell[i][j];
                plainDepth[i][j] = biomes.contains(b) && !forestCell[i][j] ? FAR : 0;
            }
        }
        chamfer(depth);
        if (anyForest) {
            chamfer(plainDepth);
        } else {
            plainDepth = depth;
        }

        List<int[]> ranked = new ArrayList<>();
        List<int[]> rankedForest = new ArrayList<>();
        for (int i = 1; i <= INTERIOR; i++) {
            for (int j = 1; j <= INTERIOR; j++) {
                if (forestCell[i][j] && depth[i][j] > 0) {
                    rankedForest.add(new int[] {depth[i][j], gridX(baseX, i), gridX(baseZ, j)});
                } else if (!forestCell[i][j] && plainDepth[i][j] > 0) {
                    ranked.add(new int[] {plainDepth[i][j], gridX(baseX, i), gridX(baseZ, j)});
                } else if (refusals != null) {
                    refusals.refused(gridX(baseX, i), gridX(baseZ, j), "biome not permitted: " + biomeName(t.biome(gridX(baseX, i), gridX(baseZ, j))));
                }
            }
        }
        Comparator<int[]> order = (a, b) -> a[0] != b[0] ? Integer.compare(b[0], a[0]) : a[1] != b[1] ? Integer.compare(a[1], b[1]) : Integer.compare(a[2], b[2]);
        ranked.sort(order);
        rankedForest.sort(order);
        if (ranked.isEmpty() && rankedForest.isEmpty()) {
            if (refusals != null) {
                refusals.refused(baseX + base / 2, baseZ + base / 2, "no candidate deep enough in a permitted biome");
            }
            return sites;
        }

        // The non-forest candidates come first, in the order they always had, then the forest ones, each list with its own first draw.
        SplittableRandom rnd = new SplittableRandom(seed ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL) ^ 0x7111A6E);
        List<int[]> candidates = new ArrayList<>();
        for (List<int[]> list : List.of(ranked, rankedForest)) {
            if (list.isEmpty()) {
                continue;
            }
            int first = rnd.nextInt(Math.max(1, list.size() / 4));
            candidates.add(list.get(first));
            for (int k = 0; k < list.size(); k++) {
                if (k != first) {
                    candidates.add(list.get(k));
                }
            }
        }
        int tried = 0;
        for (int[] c : candidates) {
            if (sites.size() >= maxSites || tried >= maxTried) {
                break;
            }
            int x = c[1], z = c[2];
            if (tooClose(sites, x, z)) {
                continue;
            }
            if (near(avoid, x, z, SETTLEMENT_SPACING)) {
                if (refusals != null) {
                    refusals.refused(x, z, "spacing to a village or hamlet");
                }
                continue;
            }
            if (StationClearance.near(stations, x, z)) {
                if (refusals != null) {
                    refusals.refused(x, z, "station clearance");
                }
                continue;
            }
            tried++;
            if (!flatAndDry(t, x, z, radius + FLAT_MARGIN)) {
                if (refusals != null) {
                    refusals.refused(x, z, "relief or water");
                }
                continue;
            }
            if (ForestBelt.applies(t, forest, x, z)) {
                String thin = beltRefusal(t, forest, x, z, radius, beltReads);
                if (thin != null) {
                    if (refusals != null) {
                        refusals.refused(x, z, thin);
                    }
                    continue;
                }
            }
            sites.add(new int[] {x, z});
        }
        return sites;
    }

    /**
     * The reason a forest site is refused, null when the forest goes on around it. The reads of the belts refused so far are summed in
     * reads: past MAX_BELT_READS the later forest sites are refused without a look (a site that passes ends the search soon, it is not counted).
     */
    private static String beltRefusal(TerrainProbe t, Set<String> forest, int x, int z, int radius, long[] reads) {
        if (reads[0] >= MAX_BELT_READS) {
            return "forest belt not checked: " + MAX_BELT_READS + " biome reads already spent on refused belts";
        }
        ForestBelt.Verdict v = ForestBelt.check(t, forest, x, z, radius);
        if (v.enough()) {
            return null;
        }
        reads[0] += v.sampled();
        return "forest belt too thin: " + v.forest() + " forest of " + v.sampled() + " sampled, " + v.needed() + " of " + v.total() + " needed";
    }

    /**
     * Finds the village centres {x, z} around a temple portal, nearest first: centres on rings PORTAL_RING_STEP apart, PORTAL_MIN to
     * PORTAL_MAX blocks from the portal, PORTAL_STEP apart on each ring, whose biome is allowed at the centre and at eight points on the radius, on flat dry ground. The same
     * relief rule as a land cell applies. Spacing, clearance and the portal square itself are left to the caller (the plan decides
     * whether it touches the square).
     * @param avoid positions {x, z} of the villages and hamlets that keep SETTLEMENT_SPACING from the site
     */
    static List<int[]> findAroundPortal(int portalX, int portalZ, TerrainProbe t, Set<String> biomes, int radius, List<int[]> avoid,
                                        List<StationClearance.Station> stations, Refusals refusals) {
        return findAroundPortal(portalX, portalZ, t, biomes, radius, avoid, stations, refusals, Set.of());
    }

    /** Same as the eight-argument findAroundPortal, with the forest rule of the nine-argument find for the candidates centred in a forest. */
    static List<int[]> findAroundPortal(int portalX, int portalZ, TerrainProbe t, Set<String> biomes, int radius, List<int[]> avoid,
                                        List<StationClearance.Station> stations, Refusals refusals, Set<String> forest) {
        long[] beltReads = {0};
        Set<String> plainBiomes = new java.util.HashSet<>(biomes);
        plainBiomes.removeAll(forest);
        List<long[]> ranked = new ArrayList<>();
        for (int ring = 0, r = PORTAL_MIN; r <= PORTAL_MAX; ring++, r += PORTAL_RING_STEP) {
            int points = (int) Math.ceil(2 * Math.PI * r / PORTAL_STEP);
            // Every other ring is turned by half a step so that the candidates do not line up along the radii.
            double turn = (ring % 2) * Math.PI / points;
            for (int k = 0; k < points; k++) {
                double angle = turn + 2 * Math.PI * k / points;
                int dx = (int) Math.round(r * Math.cos(angle)), dz = (int) Math.round(r * Math.sin(angle));
                ranked.add(new long[] {(long) dx * dx + (long) dz * dz, portalX + dx, portalZ + dz});
            }
        }
        ranked.sort((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : a[1] != b[1] ? Long.compare(a[1], b[1]) : Long.compare(a[2], b[2]));
        List<int[]> sites = new ArrayList<>();
        int biomeTried = 0, flatTried = 0;
        for (long[] c : ranked) {
            if (sites.size() >= MAX_PORTAL_SITES || biomeTried >= MAX_PORTAL_BIOME_TRIED || flatTried >= MAX_PORTAL_FLAT_TRIED) {
                break;
            }
            int x = (int) c[1], z = (int) c[2];
            if (tooClose(sites, x, z)) {
                continue;
            }
            if (near(avoid, x, z, SETTLEMENT_SPACING)) {
                if (refusals != null) {
                    refusals.refused(x, z, "spacing to a village or hamlet");
                }
                continue;
            }
            if (StationClearance.near(stations, x, z)) {
                if (refusals != null) {
                    refusals.refused(x, z, "station clearance");
                }
                continue;
            }
            biomeTried++;
            // a centre in a forest biome may have forest on its radius, any other centre keeps the rules of before (no forest at all)
            boolean forestCentre = ForestBelt.applies(t, forest, x, z);
            String forbidden = forbiddenBiome(t, forestCentre ? biomes : plainBiomes, x, z, radius);
            if (forbidden != null) {
                if (refusals != null) {
                    refusals.refused(x, z, "biome " + forbidden);
                }
                continue;
            }
            flatTried++;
            if (!flatAndDry(t, x, z, radius + FLAT_MARGIN)) {
                if (refusals != null) {
                    refusals.refused(x, z, "relief or water");
                }
                continue;
            }
            if (forestCentre) {
                String thin = beltRefusal(t, forest, x, z, radius, beltReads);
                if (thin != null) {
                    if (refusals != null) {
                        refusals.refused(x, z, thin);
                    }
                    continue;
                }
            }
            sites.add(new int[] {x, z});
        }
        return sites;
    }

    /** Refusal code of a site whose biome is not allowed: the code is followed by the biome name, see {@link #siteRefusal}. */
    static final String REFUSED_BIOME = "biome:";
    /** Refusal code of a site on uneven or wet ground. */
    static final String REFUSED_RELIEF = "relief";
    /** Refusal code of a forest site whose belt of forest is too thin. */
    static final String REFUSED_FOREST = "forest";

    /**
     * The rules of a settlement forced at (x, z) with the given radius: the biome under the centre only (see {@link #forcedBiome}),
     * the relief and water of the disc, and the forest belt of a centre in a forest biome. The biomes on the circle around are not read.
     * Null when the site is accepted, else REFUSED_BIOME followed by the name of the biome at the centre, REFUSED_RELIEF or
     * REFUSED_FOREST. Spacing and clearance are not checked.
     */
    static String siteRefusal(TerrainProbe t, Set<String> biomes, Set<String> forest, int x, int z, int radius) {
        String centre = biomeName(t.biome(x, z));
        if (!biomes.contains(forcedBiome(centre))) {
            return REFUSED_BIOME + centre;
        }
        if (!flatAndDry(t, x, z, radius + FLAT_MARGIN)) {
            return REFUSED_RELIEF;
        }
        if (ForestBelt.applies(t, forest, x, z) && beltRefusal(t, forest, x, z, radius, new long[] {0}) != null) {
            return REFUSED_FOREST;
        }
        return null;
    }

    /**
     * The biome of the catalogue a forced settlement reads in a biome name: the valley and river variants (prefix Valley_ or River_)
     * and the variants with a Kweebec or Trork camp (suffix _Kweebec or _Trork) count as their base biome.
     */
    static String forcedBiome(String name) {
        String b = name;
        if (b.startsWith("Valley_")) {
            b = b.substring("Valley_".length());
        } else if (b.startsWith("River_")) {
            b = b.substring("River_".length());
        }
        if (b.endsWith("_Kweebec")) {
            b = b.substring(0, b.length() - "_Kweebec".length());
        } else if (b.endsWith("_Trork")) {
            b = b.substring(0, b.length() - "_Trork".length());
        }
        return b;
    }

    /** The name of the first biome that is not allowed at the centre or at eight points on the circle of the radius around it, null when all are. */
    private static String forbiddenBiome(TerrainProbe t, Set<String> biomes, int x, int z, int radius) {
        int d = radius * 7 / 10;
        String centre = biomeName(t.biome(x, z));
        if (!biomes.contains(centre)) {
            return centre;
        }
        for (int[] p : new int[][] {{radius, 0}, {-radius, 0}, {0, radius}, {0, -radius}, {d, d}, {d, -d}, {-d, d}, {-d, -d}}) {
            String b = biomeName(t.biome(x + p[0], z + p[1]));
            if (!biomes.contains(b)) {
                return b;
            }
        }
        return null;
    }

    /** Block coordinate of the centre of grid index i (0 and SIDE - 1 are the ring, read outside the cell). */
    private static int gridX(int cellBase, int i) {
        int inner = WorldStationPlanner.LAND_CELL - INTERIOR * VILLAGE_BIOME_STEP;
        if (i == 0) {
            return cellBase - VILLAGE_BIOME_STEP / 2;
        }
        if (i == SIDE - 1) {
            return cellBase + WorldStationPlanner.LAND_CELL + VILLAGE_BIOME_STEP / 2;
        }
        return cellBase + inner / 2 + (i - 1) * VILLAGE_BIOME_STEP + VILLAGE_BIOME_STEP / 2;
    }

    /** Two-pass 3-4 chamfer distance from the zero cells, in units of a third of a grid cell. Cells off the grid are free. */
    private static void chamfer(int[][] d) {
        for (int i = 0; i < SIDE; i++) {
            for (int j = 0; j < SIDE; j++) {
                if (d[i][j] == 0) {
                    continue;
                }
                int v = d[i][j];
                v = Math.min(v, at(d, i - 1, j) + 3);
                v = Math.min(v, at(d, i, j - 1) + 3);
                v = Math.min(v, at(d, i - 1, j - 1) + 4);
                v = Math.min(v, at(d, i + 1, j - 1) + 4);
                d[i][j] = v;
            }
        }
        for (int i = SIDE - 1; i >= 0; i--) {
            for (int j = SIDE - 1; j >= 0; j--) {
                int v = d[i][j];
                if (v == 0) {
                    continue;
                }
                v = Math.min(v, at(d, i + 1, j) + 3);
                v = Math.min(v, at(d, i, j + 1) + 3);
                v = Math.min(v, at(d, i + 1, j + 1) + 4);
                v = Math.min(v, at(d, i - 1, j + 1) + 4);
                d[i][j] = v;
            }
        }
    }

    private static int at(int[][] d, int i, int j) {
        return i < 0 || j < 0 || i >= SIDE || j >= SIDE ? FAR : d[i][j];
    }

    /** The largest height difference accepted over the disc of a site of the radius: a village (80) or a hamlet. */
    static int maxRelief(int radius) {
        return radius >= VILLAGE_RADIUS ? VILLAGE_MAX_RELIEF : HAMLET_MAX_RELIEF;
    }

    /** True when no column of the disc is water and the height spread stays within the relief limit of the radius (see {@link #maxRelief}). */
    private static boolean flatAndDry(TerrainProbe t, int cx, int cz, int r) {
        int limit = maxRelief(r - FLAT_MARGIN);
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        long r2 = (long) r * r;
        for (int dx = -r; dx <= r; dx += VILLAGE_FLAT_STEP) {
            for (int dz = -r; dz <= r; dz += VILLAGE_FLAT_STEP) {
                if ((long) dx * dx + (long) dz * dz > r2) {
                    continue;
                }
                int x = cx + dx, z = cz + dz;
                if (WorldgenApi.terrain().isWater(t, x, z)) {
                    return false;
                }
                int h = t.height(x, z);
                min = Math.min(min, h);
                max = Math.max(max, h);
                if (max - min > limit) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean tooClose(List<int[]> sites, int x, int z) {
        for (int[] s : sites) {
            if (Math.max(Math.abs(s[0] - x), Math.abs(s[1] - z)) < WorldStationPlanner.FALLBACK_GAP) {
                return true;
            }
        }
        return false;
    }

    private static boolean near(List<int[]> positions, int x, int z, int radius) {
        long r2 = (long) radius * radius;
        for (int[] p : positions) {
            long dx = p[0] - x, dz = p[1] - z;
            if (dx * dx + dz * dz < r2) {
                return true;
            }
        }
        return false;
    }
}
