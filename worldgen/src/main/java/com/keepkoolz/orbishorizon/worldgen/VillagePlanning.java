package com.keepkoolz.orbishorizon.worldgen;

import com.keepkoolz.orbishorizon.api.TerrainProbe;

import com.hypixel.hytale.logger.HytaleLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.logging.Level;

/**
 * Chooses what a land cell holds: a village, a hamlet or a lone balloon station, and a trapper cabin in a forest of a cell without
 * village or hamlet. Reads the probe only (and logs refused sites at FINE).
 */
final class VillagePlanning {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Share of villages among the villages and hamlets drawn for a cell (two out of three). */
    static final double VILLAGE_SHARE = 2.0 / 3.0;

    /**
     * What a land cell holds. kind is null for a lone station (station set) and for a cell with nothing (station null). For a
     * village or hamlet, sites lists the sites that gave a plan first, then the others, and plan is the layout of the first. serving is
     * the station that serves a village planned without its own (null otherwise), fallback tells a hamlet planned in place of a drawn
     * village. cabin is the trapper cabin of a cell without village or hamlet, beside its lone station or alone, null otherwise.
     */
    record Outcome(GeneratedVillages.Kind kind, List<int[]> sites, VillagePlan plan, WorldStationPlanner.PlannedSite station, int[] serving,
                   boolean fallback, Cabin cabin) {
        Outcome(GeneratedVillages.Kind kind, List<int[]> sites, VillagePlan plan, WorldStationPlanner.PlannedSite station, int[] serving,
                boolean fallback) {
            this(kind, sites, plan, station, serving, fallback, null);
        }

        Outcome(GeneratedVillages.Kind kind, List<int[]> sites, VillagePlan plan, WorldStationPlanner.PlannedSite station) {
            this(kind, sites, plan, station, null, false);
        }
    }

    /** A trapper cabin: its sites, the one that gave the layout first, and the layout of that one. */
    record Cabin(List<int[]> sites, VillagePlan plan) {
    }

    /**
     * What the cabins need to know of a world: the cabins that stand (positions), the villages and hamlets they keep CABIN_CLEARANCE from
     * ({@link GeneratedVillages#areas}), and the settlements a lone station keeps its room from, the cabins among them
     * ({@link GeneratedVillages#settlements(String, boolean)}).
     */
    record CabinContext(List<int[]> cabins, List<StationClearance.Settlement> areas, List<StationClearance.Settlement> settlementsWithCabins,
                        List<int[]> stationSites, boolean cellHasCabin) {
        CabinContext(List<int[]> cabins, List<StationClearance.Settlement> areas, List<StationClearance.Settlement> settlementsWithCabins) {
            this(cabins, areas, settlementsWithCabins, List.of(), false);
        }
    }

    /** What the planner knows of the chunks of a world: true for a chunk that is loaded and was generated before the generation was on. */
    interface ChunkKnowledge {
        boolean old(int chunkX, int chunkZ);
    }

    /** Extra reach, past the radius of a site, of the area whose chunks are checked for old terrain (the layout may reach past the disc). */
    static final int OLD_REACH = 32;

    private VillagePlanning() {
    }

    /** How many chunks of the square around the site (radius plus OLD_REACH) the knowledge says are old. */
    static int oldChunks(int[] site, int radius, ChunkKnowledge known) {
        int reach = radius + OLD_REACH;
        int old = 0;
        for (int cx = (site[0] - reach) >> VillagePlan.CHUNK_SHIFT; cx <= (site[0] + reach) >> VillagePlan.CHUNK_SHIFT; cx++) {
            for (int cz = (site[1] - reach) >> VillagePlan.CHUNK_SHIFT; cz <= (site[1] + reach) >> VillagePlan.CHUNK_SHIFT; cz++) {
                if (known.old(cx, cz)) {
                    old++;
                }
            }
        }
        return old;
    }

    /** The sites, those whose area holds no old chunk first, each group in its own order. */
    static List<int[]> newTerrainFirst(List<int[]> sites, int radius, ChunkKnowledge known) {
        List<int[]> fresh = new ArrayList<>();
        List<int[]> old = new ArrayList<>();
        for (int[] s : sites) {
            (oldChunks(s, radius, known) == 0 ? fresh : old).add(s);
        }
        fresh.addAll(old);
        return fresh;
    }

    /**
     * True when a site keeps its spacing: SETTLEMENT_SPACING from every other village or hamlet (centre to centre), and at least
     * StationClearance.POSITION from a balloon station. The balloon spacing is measured on the station of a village, not on its centre
     * (see {@link #stationOf} and {@link #planVillageSite}).
     */
    static boolean keepsSpacing(int[] site, List<int[]> air, List<int[]> villages) {
        long r2 = (long) VillageSites.SETTLEMENT_SPACING * VillageSites.SETTLEMENT_SPACING;
        for (int[] p : villages) {
            long dx = p[0] - site[0], dz = p[1] - site[1];
            if (dx * dx + dz * dz < r2) {
                return false;
            }
        }
        long c2 = (long) StationClearance.POSITION * StationClearance.POSITION;
        for (int[] p : air) {
            long dx = p[0] - site[0], dz = p[1] - site[1];
            if (dx * dx + dz * dz < c2) {
                return false;
            }
        }
        return true;
    }

    /** The position {x, z} of the station building of a plan (its paste origin, as the station is registered), or null without one. */
    static int[] stationOf(VillagePlan plan) {
        if (plan != null) {
            for (VillagePlan.Placed b : plan.buildings()) {
                if ("station".equals(b.type())) {
                    return new int[] {b.originX(), b.originZ()};
                }
            }
        }
        return null;
    }

    /**
     * The balloon station that serves a village whose station building is at the position: the nearest of the stations closer than
     * BALLOON_SPACING, or null when there is none (the village builds its own station).
     */
    static int[] servingStation(int[] station, List<int[]> air) {
        long best = (long) WorldStationPlanner.BALLOON_SPACING * WorldStationPlanner.BALLOON_SPACING;
        int[] found = null;
        for (int[] p : air) {
            long dx = p[0] - station[0], dz = p[1] - station[1];
            long d2 = dx * dx + dz * dz;
            if (d2 < best) {
                best = d2;
                found = new int[] {p[0], p[1]};
            }
        }
        return found;
    }

    /** A layout and the station that serves it (null when it builds its own station or is a hamlet). */
    record Sited(VillagePlan plan, int[] serving) {
    }

    /**
     * Plans a village or hamlet at a site with the station rule of the balloon stations: a village is planned with its own station, and
     * when that station building comes within BALLOON_SPACING of a balloon station of air the village is planned again without station,
     * served by the nearest of them. A village whose station building keeps BALLOON_SPACING builds its own, however close its centre is.
     * A station that finds no room gives a hamlet layout. Null when no layout places enough buildings.
     */
    static Sited planVillageSite(long seed, int cellX, int cellZ, int[] s, boolean village, String zone, VillageCatalog c,
                                 java.util.Map<String, BuildingTemplate> templates, List<int[]> air) {
        VillagePlan plan = VillagePlanner.plan(seed, cellX, cellZ, s[0], s[1], village, true, zone, c, templates);
        if (plan == null || !plan.village()) {
            return plan == null ? null : new Sited(plan, null);
        }
        int[] at = stationOf(plan);
        int[] serving = at == null ? null : servingStation(at, air);
        if (serving == null) {
            return new Sited(plan, null);
        }
        plan = VillagePlanner.plan(seed, cellX, cellZ, s[0], s[1], true, false, zone, c, templates);
        return plan == null ? null : new Sited(plan, serving);
    }

    /** True when the station building of a plan keeps BALLOON_SPACING from every balloon station of air. */
    static boolean stationKeepsSpacing(VillagePlan plan, List<int[]> air) {
        int[] at = stationOf(plan);
        return at == null || !near(air, at[0], at[1], WorldStationPlanner.BALLOON_SPACING);
    }

    /** True when the cell seed draws a village rather than a hamlet. */
    static boolean drawsVillage(long seed, int cellX, int cellZ) {
        SplittableRandom rnd = new SplittableRandom(seed ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL) ^ 0x7111A6E ^ 0xD2A3);
        return rnd.nextDouble() < VILLAGE_SHARE;
    }

    /**
     * Draws a village (two times out of three) or a hamlet with the cell seed, looks for sites, and plans the first that gives a
     * layout. Without a layout, or with villages off or no catalog type, the cell gets a lone station (a hamlet is tried first when
     * the cell drew a village).
     * @param existingAir positions {x, z} of the balloon stations already planned or built
     * @param existingVillages positions {x, z} of the villages and hamlets already planned or built
     */
    static Outcome planCell(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                            List<int[]> existingVillages, boolean villagesOn) {
        return planCell(seed, cellX, cellZ, t, assets, existingAir, existingVillages, villagesOn, (cx, cz) -> false);
    }

    /** Same as the nine-argument planCell, with no sea station to keep a hamlet away from. */
    static Outcome planCell(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                            List<int[]> existingVillages, boolean villagesOn, ChunkKnowledge known) {
        return planCell(seed, cellX, cellZ, t, assets, existingAir, existingVillages, villagesOn, known, List.of());
    }

    /**
     * Same as the eight-argument planCell. known tells the chunks that are already old terrain: the sites whose area holds none are
     * planned first, so a village goes to new terrain when a site of the cell is on it, and the sites on old terrain stay as the last
     * fallbacks. A hamlet keeps its room from the balloon stations and the sea stations (existingBoat, see {@link StationClearance}): a
     * site that cannot is left out, and the next one is tried.
     */
    static Outcome planCell(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                            List<int[]> existingVillages, boolean villagesOn, ChunkKnowledge known, List<int[]> existingBoat) {
        return planCell(seed, cellX, cellZ, t, assets, existingAir, existingVillages, villagesOn, known, existingBoat, List.of());
    }

    /**
     * Same as the ten-argument planCell, with the hamlets and villages without station that a lone station keeps its room from.
     * A drawn village is planned on the first site that gives a layout: with a station of its own, or without one when a balloon
     * station lies within BALLOON_SPACING of its station building (that station serves it, the clearance of a hamlet applies). With no site, the
     * cell tries a hamlet, and then a lone station.
     */
    static Outcome planCell(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                            List<int[]> existingVillages, boolean villagesOn, ChunkKnowledge known, List<int[]> existingBoat,
                            List<StationClearance.Settlement> settlements) {
        return planCell(seed, cellX, cellZ, t, assets, existingAir, existingVillages, villagesOn, known, existingBoat, settlements, null);
    }

    /**
     * True when the cell tries a village or a hamlet, with chancePercent the share of cells that do. The draw of a cell does not
     * depend on the chance, so raising the chance only adds settlements.
     */
    static boolean settlesCell(long seed, int cellX, int cellZ, int chancePercent) {
        if (chancePercent >= 100) {
            return true;
        }
        if (chancePercent <= 0) {
            return false;
        }
        SplittableRandom rnd = new SplittableRandom(seed ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL) ^ 0x5E771E5 ^ 0x4C9B);
        return rnd.nextInt(100) < chancePercent;
    }

    /**
     * Same as the eleven-argument planCell, and with cabins (null: no cabin is planned, as in the eleven-argument form). Villages and
     * hamlets keep their priority, and their layouts keep CABIN_CLEARANCE from the cabins. A cell without village or hamlet plans its lone
     * station first, keeping CABIN_CLEARANCE from the cabins when it can and without them otherwise (a cabin never takes the room of a
     * station the balloon network needs), then looks for a cabin in its forests that keeps its spacing from that station too, so both may
     * stand in the cell.
     */
    static Outcome planCell(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                            List<int[]> existingVillages, boolean villagesOn, ChunkKnowledge known, List<int[]> existingBoat,
                            List<StationClearance.Settlement> settlements, CabinContext cabins) {
        return planCell(seed, cellX, cellZ, t, assets, existingAir, existingVillages, villagesOn, known, existingBoat, settlements, cabins, 100);
    }

    /**
     * Same as the twelve-argument planCell, and with villageChance: a cell that does not settle (see {@link #settlesCell}) tries no
     * village or hamlet and goes on with its station and cabin.
     */
    static Outcome planCell(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                            List<int[]> existingVillages, boolean villagesOn, ChunkKnowledge known, List<int[]> existingBoat,
                            List<StationClearance.Settlement> settlements, CabinContext cabins, int villageChance) {
        List<int[]> cabinSpots = cabins == null ? List.of() : cabins.cabins();
        if (villagesOn && assets.usable() && settlesCell(seed, cellX, cellZ, villageChance)) {
            boolean drawn = drawsVillage(seed, cellX, cellZ);
            List<StationClearance.Station> stations = StationClearance.of(existingAir, existingBoat);
            if (drawn) {
                Outcome o = tryCell(seed, cellX, cellZ, t, assets, existingAir, existingVillages, stations, known, true, false, cabinSpots);
                if (o != null) {
                    return o;
                }
            }
            Outcome o = tryCell(seed, cellX, cellZ, t, assets, existingAir, existingVillages, stations, known, false, drawn, cabinSpots);
            if (o != null) {
                return o;
            }
        }
        if (cabins == null) {
            return new Outcome(null, List.of(), null, WorldStationPlanner.planLandCell(seed, cellX, cellZ, t, existingAir, settlements));
        }
        WorldStationPlanner.PlannedSite station = WorldStationPlanner.planLandCell(seed, cellX, cellZ, t, existingAir, cabins.settlementsWithCabins());
        if (station == null && cabins.settlementsWithCabins().size() != settlements.size()) {
            // the station wins: the cabins in its way give way to it (see GenerationListener.dropCabinsNear)
            station = WorldStationPlanner.planLandCell(seed, cellX, cellZ, t, existingAir, settlements);
        }
        Cabin cabin = villagesOn && !cabins.cellHasCabin() ? tryCabin(seed, cellX, cellZ, t, assets, existingAir, existingBoat, station, cabins, known) : null;
        return new Outcome(null, List.of(), null, station, null, false, cabin);
    }

    /**
     * Looks for the isolated dwelling of a cell, a trapper cabin or a witch house (see {@link CabinSites#find}) and plans the first site whose layout keeps its spacing, or
     * null. The station of the cell, when there is one, counts like the stations already planned.
     */
    static Cabin tryCabin(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                          List<int[]> existingBoat, WorldStationPlanner.PlannedSite station, CabinContext cabins, ChunkKnowledge known) {
        VillageCatalog catalog = assets.catalog();
        // a catalog without cabins keeps the forests free of dwellings, one without witch houses the swamps
        Set<String> forest = catalog.cabins().isEmpty() ? Set.of() : catalog.forestBiomes();
        Set<String> swamp = catalog.witchHouses().isEmpty() ? Set.of() : catalog.swampBiomes();
        if (forest.isEmpty() && swamp.isEmpty()) {
            return null;
        }
        // every site a station may move to counts, not only its active one: a cabin never stands in the way of a station move
        List<int[]> air = new ArrayList<>(existingAir);
        air.addAll(cabins.stationSites());
        if (station != null) {
            air.add(new int[] {station.x(), station.z()});
            for (WorldStationPlanner.Site f : station.fallbacks()) {
                air.add(new int[] {f.x(), f.z()});
            }
        }
        CabinSites.Obstacles avoid = new CabinSites.Obstacles(StationClearance.of(air, existingBoat), cabins.areas(), cabins.cabins());
        VillageSites.Refusals refusals = refusalLog(swamp.isEmpty() ? "cabin" : forest.isEmpty() ? "witch house" : "cabin or witch house", cellX, cellZ);
        List<int[]> sites = newTerrainFirst(CabinSites.find(seed, cellX, cellZ, t, forest, swamp, avoid, refusals),
                CabinSites.CABIN_RADIUS, known);
        for (int i = 0; i < sites.size(); i++) {
            int[] s = sites.get(i);
            boolean witch = CabinSites.swampSite(t, swamp, s[0], s[1]);
            VillagePlan plan = CabinPlanner.plan(seed, cellX, cellZ, s[0], s[1], t.zone(s[0], s[1]), witch, catalog, assets.templates());
            if (plan == null) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], witch ? "no witch house prefab" : "no cabin prefab");
                }
                return null;
            }
            String why = CabinSites.keeps(plan, avoid);
            if (why != null) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], why + " (layout)");
                }
                continue;
            }
            return new Cabin(ordered(sites, i), plan);
        }
        return null;
    }

    /** The log of the candidate sites a search refuses, or null when FINE is off (the search then costs nothing more). */
    private static VillageSites.Refusals refusalLog(String what, int cellX, int cellZ) {
        if (!LOGGER.at(Level.FINE).isEnabled()) {
            return null;
        }
        return (x, z, why) -> LOGGER.at(Level.FINE).log("Village site refused: %s of cell (%d, %d), site (%d, %d): %s", what, cellX, cellZ, x, z, why);
    }

    /**
     * Looks for the sites of a village or a hamlet in a cell and plans the first that gives a layout, or null. fallback tells that
     * the hamlet takes the place of a village the cell drew.
     */
    private static Outcome tryCell(long seed, int cellX, int cellZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                                   List<int[]> existingVillages, List<StationClearance.Station> stations, ChunkKnowledge known,
                                   boolean village, boolean fallback, List<int[]> cabins) {
        int radius = village ? VillageSites.VILLAGE_RADIUS : VillageSites.HAMLET_RADIUS;
        String what = village ? "village" : "hamlet";
        VillageSites.Refusals refusals = refusalLog(what, cellX, cellZ);
        List<int[]> sites = newTerrainFirst(VillageSites.find(seed, cellX, cellZ, t, assets.catalog().biomes(), radius, existingVillages,
                VillageSites.MAX_VILLAGE_SITES, VillageSites.MAX_VILLAGE_TRIED, stations, refusals, assets.catalog().forestBiomes()), radius, known);
        for (int i = 0; i < sites.size(); i++) {
            int[] s = sites.get(i);
            Sited sited = planVillageSite(seed, cellX, cellZ, s, village, t.zone(s[0], s[1]), assets.catalog(), assets.templates(), existingAir);
            VillagePlan plan = sited == null ? null : sited.plan();
            int[] serving = sited == null ? null : sited.serving();
            if (plan == null) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], "too few buildings placed");
                }
                continue;
            }
            boolean own = plan.village() && serving == null;
            if (!own && !StationClearance.clear(plan, stations)) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], "station clearance of the plan");
                }
                continue;
            }
            if (!cabins.isEmpty() && !CabinSites.clearOfCabins(plan, cabins)) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], "clearance to a trapper cabin");
                }
                continue;
            }
            return new Outcome(plan.village() ? GeneratedVillages.Kind.VILLAGE : GeneratedVillages.Kind.HAMLET, ordered(sites, i), plan, null,
                    plan.village() ? serving : null, fallback);
        }
        return null;
    }

    private static List<int[]> ordered(List<int[]> sites, int first) {
        List<int[]> ordered = new ArrayList<>();
        ordered.add(sites.get(first));
        for (int j = 0; j < sites.size(); j++) {
            if (j != first) {
                ordered.add(sites.get(j));
            }
        }
        return ordered;
    }

    /** The seed of the villages of a temple portal: the world seed mixed with the portal position. */
    static long portalSeed(long seed, int portalX, int portalZ) {
        return seed ^ (portalX * 0x9E3779B97F4A7C15L) ^ (portalZ * 0xC2B2AE3D27D4EB4FL) ^ 0x70A7A1;
    }

    /**
     * Plans a village with its own station around a temple portal: the sites are searched PORTAL_MIN to PORTAL_MAX blocks from it, and
     * each site whose layout does not touch the portal square (2 x PORTAL_HALF) is kept, the first is planned. The village keeps SETTLEMENT_SPACING from the
     * other villages and hamlets, and its station building BALLOON_SPACING from the balloon stations, and its station is the portal's. The
     * entry is planned with {@link #portalSeed} in the land cell of the portal. Null when villages are off, the portal is too close to
     * a station to get one, or no site gives a layout (the portal then gets a lone station).
     * @param existingAir positions {x, z} of the balloon stations already planned or built, the planned land ones left out
     */
    static Outcome planPortal(long seed, int portalX, int portalZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                              List<int[]> existingVillages, boolean villagesOn, ChunkKnowledge known, List<int[]> existingBoat) {
        return planPortal(seed, portalX, portalZ, t, assets, existingAir, existingVillages, villagesOn, known, existingBoat, List.of());
    }

    /**
     * Same as the ten-argument planPortal, the layout keeping CABIN_CLEARANCE from the cabins given (those that cannot give way: the
     * planned ones not started give way to the portal village, see GenerationListener.displaceVillages).
     */
    static Outcome planPortal(long seed, int portalX, int portalZ, TerrainProbe t, VillageAssets.Loaded assets, List<int[]> existingAir,
                              List<int[]> existingVillages, boolean villagesOn, ChunkKnowledge known, List<int[]> existingBoat,
                              List<int[]> cabins) {
        if (!villagesOn || !assets.usable() || near(existingAir, portalX, portalZ, WorldStationPlanner.BALLOON_SPACING - WorldStationPlanner.RING_MAX)) {
            return null;
        }
        int cellX = WorldStationPlanner.landCellOf(portalX), cellZ = WorldStationPlanner.landCellOf(portalZ);
        long vseed = portalSeed(seed, portalX, portalZ);
        List<StationClearance.Station> stations = StationClearance.of(existingAir, existingBoat);
        List<int[]> avoid = new ArrayList<>(existingVillages);
        VillageSites.Refusals refusals = refusalLog("portal village", cellX, cellZ);
        int radius = VillageSites.VILLAGE_RADIUS;
        List<int[]> sites = newTerrainFirst(VillageSites.findAroundPortal(portalX, portalZ, t, assets.catalog().biomes(), radius, avoid,
                stations, refusals, assets.catalog().forestBiomes()), radius, known);
        int half = WorldStationPlanner.PORTAL_HALF;
        // Every site is planned, and only those whose layout keeps off the portal square stay: a later move never lands on the portal.
        List<int[]> kept = new ArrayList<>();
        VillagePlan first = null;
        for (int[] s : sites) {
            VillagePlan plan = VillagePlanner.plan(vseed, cellX, cellZ, s[0], s[1], true, true, t.zone(s[0], s[1]), assets.catalog(),
                    assets.templates());
            if (plan == null || !plan.village()) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], plan == null ? "too few buildings placed" : "no room for the station");
                }
                continue;
            }
            if (!StationClearance.avoids(plan, portalX - half, portalX + half, portalZ - half, portalZ + half)) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], "the layout touches the portal");
                }
                continue;
            }
            if (!StationClearance.clear(plan, stations)) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], "station clearance of the plan");
                }
                continue;
            }
            if (!stationKeepsSpacing(plan, existingAir)) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], "spacing of the station to a balloon station");
                }
                continue;
            }
            if (!cabins.isEmpty() && !CabinSites.clearOfCabins(plan, cabins)) {
                if (refusals != null) {
                    refusals.refused(s[0], s[1], "clearance to a trapper cabin");
                }
                continue;
            }
            kept.add(s);
            if (first == null) {
                first = plan;
            }
        }
        return first == null ? null : new Outcome(GeneratedVillages.Kind.VILLAGE, kept, first, null);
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
