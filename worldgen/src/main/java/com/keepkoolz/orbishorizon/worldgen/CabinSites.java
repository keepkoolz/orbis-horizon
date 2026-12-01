package com.keepkoolz.orbishorizon.worldgen;

import com.keepkoolz.orbishorizon.api.TerrainProbe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Pure search and spacing of the trapper cabins: one building alone in a forest of the catalog, in a land cell that holds no village
 * or hamlet. Reads the probe only.
 */
final class CabinSites {
    /** Least distance, in blocks, between the positions of two cabins. */
    static final int CABIN_SPACING = 200;
    /** Least gap, in blocks, between the building of a cabin and a building of a village or hamlet, or the structure of a station. */
    static final int CABIN_CLEARANCE = 150;
    /** Radius of the disc of a cabin site checked for relief and water, and of the settlement the forest belt is sampled around. */
    static final int CABIN_RADIUS = 16;
    /** Largest accepted height difference over the disc of a cabin site. */
    static final int CABIN_MAX_RELIEF = 5;
    /** Half-extent, in blocks, that stands for the building of a cabin before its layout is known (larger than the small house). */
    static final int CABIN_HALF = 12;
    /** Step of the biome grid of the search, in blocks. */
    static final int CABIN_STEP = 64;
    /** Most sites kept for a cabin, and most candidates whose terrain is read. */
    static final int MAX_SITES = 4;
    static final int MAX_TRIED = MAX_SITES * 6;
    /** Step of the relief grid inside the disc of a site, in blocks. */
    private static final int FLAT_STEP = 4;
    /** Step of the water scan of the square a swamp house stands on (SWAMP_DRY_HALF), finer than the relief grid so a small puddle shows. */
    private static final int SWAMP_DRY_STEP = 2;
    private static final int INTERIOR = WorldStationPlanner.LAND_CELL / CABIN_STEP - 2;

    private CabinSites() {
    }

    /** What a cabin keeps away from: the stations (position and half-extent of their structure), the villages and hamlets, the other cabins. */
    record Obstacles(List<StationClearance.Station> stations, List<StationClearance.Settlement> settlements, List<int[]> cabins) {
    }

    /** Largest share, in per cent, of the columns of the disc of a swamp site that may be water. */
    static final int SWAMP_MAX_WATER_PERCENT = 25;
    /** Half-extent past which water is tolerated around a swamp house: its footprint (CABIN_HALF) and two more blocks stay dry. */
    static final int SWAMP_DRY_HALF = CABIN_HALF + 2;
    /** The zone prefix where a swamp house stands (the mod's water level is wrong in the deep zones). */
    static final String SWAMP_ZONE = "Zone1";

    /**
     * True when (x, z) is a swamp site: its biome is one of the swamp biomes and its zone is the first one.
     */
    static boolean swampSite(TerrainProbe t, Set<String> swamp, int x, int z) {
        return !swamp.isEmpty() && swampSite(t, swamp, VillageSites.biomeName(t.biome(x, z)), x, z);
    }

    /** Same as {@link #swampSite(TerrainProbe, Set, int, int)} for a biome name already read: the zone is read only for a swamp biome. */
    private static boolean swampSite(TerrainProbe t, Set<String> swamp, String biome, int x, int z) {
        if (!swamp.contains(biome)) {
            return false;
        }
        String zone = t.zone(x, z);
        return zone != null && zone.startsWith(SWAMP_ZONE);
    }

    /**
     * The dwelling sites {x, z} of a land cell, best first: a trapper cabin in a forest or a witch house in a swamp, told apart by
     * {@link #swampSite}. A candidate is the centre of a grid cell of CABIN_STEP inside the land cell, whose biome is one of the forest
     * biomes, or one of the swamp biomes in the first zone; candidates with more points of their own kind around them in the grid come
     * first, the first one is drawn in the first quarter. A candidate is kept when it keeps its spacing (see {@link #keeps}), its disc
     * has a relief of at most CABIN_MAX_RELIEF and is dry (a swamp site tolerates water outside its footprint, see
     * {@link #flatAndDry}), and its kind goes on around it ({@link ForestBelt} for a settlement of CABIN_RADIUS, with the share of the
     * kind): the forest stays around the cabin, the swamp around the witch house. An empty set of a kind gives no site of that kind.
     */
    static List<int[]> find(long seed, int cellX, int cellZ, TerrainProbe t, Set<String> forest, Set<String> swamp, Obstacles avoid,
                            VillageSites.Refusals refusals) {
        List<int[]> sites = new ArrayList<>();
        if (forest.isEmpty() && swamp.isEmpty()) {
            return sites;
        }
        int side = INTERIOR + 2;
        int base = WorldStationPlanner.LAND_CELL;
        int baseX = cellX * base, baseZ = cellZ * base;
        // 0: neither, 1: forest, 2: swamp
        int[][] kind = new int[side][side];
        boolean any = false;
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) {
                int x = gridX(baseX, i), z = gridX(baseZ, j);
                String biome = VillageSites.biomeName(t.biome(x, z));
                if (forest.contains(biome)) {
                    kind[i][j] = 1;
                } else if (swampSite(t, swamp, biome, x, z)) {
                    kind[i][j] = 2;
                }
                any |= kind[i][j] != 0 && i > 0 && j > 0 && i <= INTERIOR && j <= INTERIOR;
            }
        }
        if (!any) {
            return sites;
        }
        List<int[]> ranked = new ArrayList<>();
        for (int i = 1; i <= INTERIOR; i++) {
            for (int j = 1; j <= INTERIOR; j++) {
                if (kind[i][j] == 0) {
                    continue;
                }
                int around = 0;
                for (int di = -1; di <= 1; di++) {
                    for (int dj = -1; dj <= 1; dj++) {
                        if ((di != 0 || dj != 0) && kind[i + di][j + dj] == kind[i][j]) {
                            around++;
                        }
                    }
                }
                ranked.add(new int[] {around, gridX(baseX, i), gridX(baseZ, j), kind[i][j]});
            }
        }
        ranked.sort(Comparator.<int[]>comparingInt(a -> -a[0]).thenComparingInt(a -> a[1]).thenComparingInt(a -> a[2]));
        SplittableRandom rnd = new SplittableRandom(seed ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL) ^ 0xCAB1E);
        int first = rnd.nextInt(Math.max(1, ranked.size() / 4));
        List<int[]> candidates = new ArrayList<>();
        candidates.add(ranked.get(first));
        for (int k = 0; k < ranked.size(); k++) {
            if (k != first) {
                candidates.add(ranked.get(k));
            }
        }
        int tried = 0;
        for (int[] c : candidates) {
            if (sites.size() >= MAX_SITES || tried >= MAX_TRIED) {
                break;
            }
            int x = c[1], z = c[2];
            boolean inSwamp = c[3] == 2;
            if (tooClose(sites, x, z)) {
                continue;
            }
            String far = keeps(x, z, CABIN_HALF, avoid);
            if (far != null) {
                if (refusals != null) {
                    refusals.refused(x, z, far);
                }
                continue;
            }
            tried++;
            if (!flatAndDry(t, x, z, CABIN_RADIUS + FLAT_STEP, inSwamp)) {
                if (refusals != null) {
                    refusals.refused(x, z, inSwamp ? "relief, or water under the house or over a quarter of the disc" : "relief or water");
                }
                continue;
            }
            ForestBelt.Verdict v = inSwamp ? ForestBelt.check(t, swamp, x, z, CABIN_RADIUS, ForestBelt.SWAMP_SHARE_PERCENT)
                    : ForestBelt.check(t, forest, x, z, CABIN_RADIUS);
            if (!v.enough()) {
                if (refusals != null) {
                    refusals.refused(x, z, (inSwamp ? "swamp" : "forest") + " around the cabin too thin: " + v.forest() + " of " + v.sampled() + " sampled");
                }
                continue;
            }
            sites.add(new int[] {x, z});
        }
        return sites;
    }

    /**
     * Why a cabin whose building fits in the square of half-extent half around (x, z) does not keep its spacing, or null when it does:
     * CABIN_SPACING from the other cabins (position to position), CABIN_CLEARANCE from the structure of every station and from every
     * building of a village or hamlet (the square of its reach when its layout is not in memory).
     */
    static String keeps(int x, int z, int half, Obstacles avoid) {
        return keeps(x - half, x + half, z - half, z + half, x, z, avoid);
    }

    /** Same as {@link #keeps(int, int, int, Obstacles)} for the footprint of the building of a layout. */
    static String keeps(VillagePlan plan, Obstacles avoid) {
        for (VillagePlan.Placed b : plan.buildings()) {
            String why = keeps(b.minX(), b.maxX(), b.minZ(), b.maxZ(), (b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2, avoid);
            if (why != null) {
                return why;
            }
        }
        return null;
    }

    /**
     * Same as {@link #keeps(VillagePlan, Obstacles)} for a cabin already accepted whose layout is planned again on the same site (after
     * a restart): the villages and hamlets without their layout in memory do not count. Their square of radius plus OLD_REACH is wider
     * than the layout the cabin was checked against, and every settlement planned after the cabin keeps away from it, so the accepted
     * cabin stays where it is whatever the order in which the layouts come back.
     */
    static String keepsOnReplan(VillagePlan plan, Obstacles avoid) {
        List<StationClearance.Settlement> known = new ArrayList<>();
        for (StationClearance.Settlement s : avoid.settlements()) {
            if (s.plan() != null) {
                known.add(s);
            }
        }
        return keeps(plan, new Obstacles(avoid.stations(), known, avoid.cabins()));
    }

    private static String keeps(int minX, int maxX, int minZ, int maxZ, int x, int z, Obstacles avoid) {
        long s2 = (long) CABIN_SPACING * CABIN_SPACING;
        for (int[] p : avoid.cabins()) {
            long dx = p[0] - x, dz = p[1] - z;
            if (dx * dx + dz * dz < s2) {
                return "spacing to a cabin";
            }
        }
        for (StationClearance.Station s : avoid.stations()) {
            if (gap(minX, maxX, minZ, maxZ, s.x() - s.half(), s.x() + s.half(), s.z() - s.half(), s.z() + s.half()) < CABIN_CLEARANCE) {
                return "clearance to a station";
            }
        }
        for (StationClearance.Settlement s : avoid.settlements()) {
            if (!clear(minX, maxX, minZ, maxZ, s)) {
                return "clearance to a village or hamlet";
            }
        }
        return null;
    }

    /** True when the box keeps CABIN_CLEARANCE from every building of the settlement (the square of its reach without layout). */
    private static boolean clear(int minX, int maxX, int minZ, int maxZ, StationClearance.Settlement s) {
        VillagePlan plan = s.plan();
        if (plan == null) {
            int r = s.reach();
            return gap(minX, maxX, minZ, maxZ, s.x() - r, s.x() + r, s.z() - r, s.z() + r) >= CABIN_CLEARANCE;
        }
        for (VillagePlan.Placed b : plan.buildings()) {
            if (gap(minX, maxX, minZ, maxZ, b.minX(), b.maxX(), b.minZ(), b.maxZ()) < CABIN_CLEARANCE) {
                return false;
            }
        }
        return true;
    }

    /**
     * True when no building of the layout of a village or hamlet comes within CABIN_CLEARANCE of a cabin (its position, the square of
     * CABIN_HALF around it standing for its building): a village planned after a cabin keeps away from it, by that much only.
     */
    static boolean clearOfCabins(VillagePlan plan, List<int[]> cabins) {
        for (int[] c : cabins) {
            for (VillagePlan.Placed b : plan.buildings()) {
                if (gap(b.minX(), b.maxX(), b.minZ(), b.maxZ(), c[0] - CABIN_HALF, c[0] + CABIN_HALF, c[1] - CABIN_HALF, c[1] + CABIN_HALF) < CABIN_CLEARANCE) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The reach of the square that stands for a cabin among the settlements a station keeps its room from (see
     * {@link StationClearance#clear(StationClearance.Settlement, int, int, int)}): the station keeps StationClearance.FOOTPRINT from
     * that square, so CABIN_CLEARANCE from the building of the cabin.
     */
    static int stationReach() {
        return CABIN_HALF + CABIN_CLEARANCE - StationClearance.FOOTPRINT;
    }

    /** Chebyshev gap between two boxes (inclusive bounds), 0 when they touch or overlap. */
    static int gap(int aMinX, int aMaxX, int aMinZ, int aMaxZ, int bMinX, int bMaxX, int bMinZ, int bMaxZ) {
        int gx = Math.max(Math.max(bMinX - aMaxX, aMinX - bMaxX), 0);
        int gz = Math.max(Math.max(bMinZ - aMaxZ, aMinZ - bMaxZ), 0);
        return Math.max(gx, gz);
    }

    /** Block coordinate of the centre of grid index i (0 and INTERIOR + 1 are the ring at the edge of the cell, read for the neighbours). */
    private static int gridX(int cellBase, int i) {
        int inner = WorldStationPlanner.LAND_CELL - INTERIOR * CABIN_STEP;
        return cellBase + inner / 2 + (i - 1) * CABIN_STEP + CABIN_STEP / 2;
    }

    /**
     * True when the height spread of the disc stays within CABIN_MAX_RELIEF and the disc is dry. A swamp disc may hold water outside the
     * square of SWAMP_DRY_HALF around the centre, in at most SWAMP_MAX_WATER_PERCENT of its columns. The disc is read every FLAT_STEP
     * blocks, the square of a swamp house every SWAMP_DRY_STEP blocks.
     */
    static boolean flatAndDry(TerrainProbe t, int cx, int cz, int r, boolean swamp) {
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        int columns = 0, wet = 0;
        long r2 = (long) r * r;
        for (int dx = -r; dx <= r; dx += FLAT_STEP) {
            for (int dz = -r; dz <= r; dz += FLAT_STEP) {
                if ((long) dx * dx + (long) dz * dz > r2) {
                    continue;
                }
                int x = cx + dx, z = cz + dz;
                columns++;
                if (WorldgenApi.terrain().isWater(t, x, z)) {
                    wet++;
                    if (!swamp || Math.max(Math.abs(dx), Math.abs(dz)) <= SWAMP_DRY_HALF) {
                        return false;
                    }
                }
                int h = t.height(x, z);
                min = Math.min(min, h);
                max = Math.max(max, h);
                if (max - min > CABIN_MAX_RELIEF) {
                    return false;
                }
            }
        }
        if (swamp) {
            for (int dx = -SWAMP_DRY_HALF; dx <= SWAMP_DRY_HALF; dx += SWAMP_DRY_STEP) {
                for (int dz = -SWAMP_DRY_HALF; dz <= SWAMP_DRY_HALF; dz += SWAMP_DRY_STEP) {
                    if (WorldgenApi.terrain().isWater(t, cx + dx, cz + dz)) {
                        return false;
                    }
                }
            }
        }
        return wet * 100 <= columns * SWAMP_MAX_WATER_PERCENT;
    }

    private static boolean tooClose(List<int[]> sites, int x, int z) {
        for (int[] s : sites) {
            if (Math.max(Math.abs(s[0] - x), Math.abs(s[1] - z)) < WorldStationPlanner.FALLBACK_GAP) {
                return true;
            }
        }
        return false;
    }
}
