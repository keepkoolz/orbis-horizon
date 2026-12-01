package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.RumourSource;

import java.util.ArrayList;
import java.util.List;

/** The settlements of the registry as places of rumour. */
final class RumourSpotTests {
    private static int passed = 0;

    private RumourSpotTests() {
    }

    static int runAll() {
        run("builtAndPlannedSettlementsAreSpots", RumourSpotTests::builtAndPlannedSettlementsAreSpots);
        run("plannedCabinNeedsItsKind", RumourSpotTests::plannedCabinNeedsItsKind);
        run("idStaysWhenTheSiteChanges", RumourSpotTests::idStaysWhenTheSiteChanges);
        run("placeLookupFollowsTheEntry", RumourSpotTests::placeLookupFollowsTheEntry);
        run("kindsFollowTheEntry", RumourSpotTests::kindsFollowTheEntry);
        run("idsAreTheSettlementLockIds", RumourSpotTests::idsAreTheSettlementLockIds);
        run("nearKeepsTheRangeAndTheWorld", RumourSpotTests::nearKeepsTheRangeAndTheWorld);
        run("nearLeavesOutTheSettlementOfThePoint", RumourSpotTests::nearLeavesOutTheSettlementOfThePoint);
        run("aroundKeepsTheSettlementOfThePoint", RumourSpotTests::aroundKeepsTheSettlementOfThePoint);
        run("registryChangesRefreshTheCopy", RumourSpotTests::registryChangesRefreshTheCopy);
        run("villageReachStaysUnderTheMinimumDistance", RumourSpotTests::villageReachStaysUnderTheMinimumDistance);
        run("sourceImplementsTheApi", RumourSpotTests::sourceImplementsTheApi);
        return passed;
    }

    private static void run(String name, Runnable c) {
        try {
            c.run();
            passed++;
        } catch (Throwable e) {
            System.err.println("FAILED: RumourSpotTests." + name);
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static GeneratedVillages.Entry entry(String world, GeneratedVillages.Kind kind, int cellX, int x, int z,
                                                 GeneratedVillages.State state, String buildingType) {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry(world, cellX, 0, 1L, kind, List.of(new int[] {x, z}));
        e.state = state;
        if (buildingType != null) {
            e.buildings.add(new GeneratedVillages.Built(buildingType, "P_001", x, 72, z, Rotation.None, List.of()));
        }
        return e;
    }

    private static void builtAndPlannedSettlementsAreSpots() {
        List<GeneratedVillages.Entry> all = new ArrayList<>();
        all.add(entry("w", GeneratedVillages.Kind.VILLAGE, 1, 500, 0, GeneratedVillages.State.BUILT, "house"));
        all.add(entry("w", GeneratedVillages.Kind.VILLAGE, 2, 600, 0, GeneratedVillages.State.PLANNED, null));
        all.add(entry("w", GeneratedVillages.Kind.VILLAGE, 3, 700, 0, GeneratedVillages.State.ABANDONED, "house"));
        all.add(entry("w", GeneratedVillages.Kind.VILLAGE, 4, 800, 0, GeneratedVillages.State.REMOVED, "house"));
        all.add(entry("w", GeneratedVillages.Kind.VILLAGE, 5, 900, 0, GeneratedVillages.State.BUILT, null));
        all.add(entry("w", GeneratedVillages.Kind.HAMLET, 6, 1000, 0, GeneratedVillages.State.PLANNED, null));
        List<RumourSpots.Spot> spots = RumourSpots.of(all);
        check(spots.size() == 3, "built with a building and planned entries are spots: " + spots.size());
        check(spots.get(0).x() == 500 && spots.get(0).y() == 72, "anchor is the site centre at the ground of the first building");
        check(spots.get(1).kind().equals("village") && spots.get(1).x() == 600 && spots.get(1).y() == RumourSpots.DEFAULT_Y
                && spots.get(1).name() == null, "a planned village has no ground level and no name yet");
        check(spots.get(2).kind().equals("hamlet"), "a planned hamlet");
    }

    private static void plannedCabinNeedsItsKind() {
        GeneratedVillages.Entry unknown = entry("w", GeneratedVillages.Kind.CABIN, 1, 500, 0, GeneratedVillages.State.PLANNED, null);
        check(RumourSpots.of(List.of(unknown)).isEmpty(), "a planned cabin whose layout is unknown is left out");
        GeneratedVillages.Entry forced = entry("w", GeneratedVillages.Kind.CABIN, 2, 600, 0, GeneratedVillages.State.PLANNED, null);
        forced.witch = true;
        check(RumourSpots.of(List.of(forced)).get(0).kind().equals("witch"), "a forced witch house");
        GeneratedVillages.Entry planned = entry("w", GeneratedVillages.Kind.CABIN, 3, 700, 0, GeneratedVillages.State.PLANNED, null);
        planned.plan = new VillagePlan(false, List.of(new VillagePlan.Placed("cabin", "C", 700, 0, Rotation.None, 700, 0, 695, 705, -5, 5)), List.of(),
                690, 710, -10, 10);
        check(RumourSpots.of(List.of(planned)).get(0).kind().equals("cabin"), "a planned trapper cabin");
        planned.plan = new VillagePlan(false, List.of(new VillagePlan.Placed("witch", "W", 700, 0, Rotation.None, 700, 0, 695, 705, -5, 5)), List.of(),
                690, 710, -10, 10);
        check(RumourSpots.of(List.of(planned)).get(0).kind().equals("witch"), "a planned witch house");
    }

    private static void idStaysWhenTheSiteChanges() {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, 4, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {500, 0}, new int[] {900, 40}));
        e.state = GeneratedVillages.State.PLANNED;
        RumourSpots.Spot before = RumourSpots.of(List.of(e)).get(0);
        e.active = 1;
        RumourSpots.Spot after = RumourSpots.of(List.of(e)).get(0);
        check(before.id().equals(after.id()) && before.x() == 500 && after.x() == 900 && after.z() == 40, "same id, new site");
    }

    private static void placeLookupFollowsTheEntry() {
        GeneratedVillages.Entry e = entry("w", GeneratedVillages.Kind.VILLAGE, 1, 500, 0, GeneratedVillages.State.PLANNED, null);
        List<RumourSpots.Spot> spots = RumourSpots.of(List.of(e));
        String id = spots.get(0).id();
        check(RumourSpots.find(spots, "w", id) != null && RumourSpots.find(spots, "other", id) == null && RumourSpots.find(spots, "w", "x") == null, "find");
        check(RumourSpots.hasWorld(spots, "w") && !RumourSpots.hasWorld(spots, "other") && !RumourSpots.hasWorld(List.of(), "w"), "hasWorld");
    }

    private static void kindsFollowTheEntry() {
        GeneratedVillages.Entry village = entry("w", GeneratedVillages.Kind.VILLAGE, 1, 500, 0, GeneratedVillages.State.BUILT, "house");
        village.name = "Valmère";
        GeneratedVillages.Entry hamlet = entry("w", GeneratedVillages.Kind.HAMLET, 2, 600, 0, GeneratedVillages.State.BUILT, "house");
        GeneratedVillages.Entry cabin = entry("w", GeneratedVillages.Kind.CABIN, 3, 700, 0, GeneratedVillages.State.BUILT, "cabin");
        cabin.name = "ignored";
        GeneratedVillages.Entry witch = entry("w", GeneratedVillages.Kind.CABIN, 4, 800, 0, GeneratedVillages.State.BUILT, "witch");
        List<RumourSpots.Spot> spots = RumourSpots.of(List.of(village, hamlet, cabin, witch));
        check(spots.size() == 4, "four spots");
        check(spots.get(0).kind().equals("village") && "Valmère".equals(spots.get(0).name()), "village keeps its name");
        check(spots.get(1).kind().equals("hamlet"), "hamlet");
        check(spots.get(2).kind().equals("cabin") && spots.get(2).name() == null, "cabin has no name");
        check(spots.get(3).kind().equals("witch") && spots.get(3).name() == null, "witch house has no name");
    }

    private static void idsAreTheSettlementLockIds() {
        GeneratedVillages.Entry e = entry("w", GeneratedVillages.Kind.HAMLET, 7, 500, 0, GeneratedVillages.State.BUILT, "house");
        check(RumourSpots.of(List.of(e)).get(0).id().equals(SettlementLocks.id(e)), "id is the lock id");
    }

    private static void nearKeepsTheRangeAndTheWorld() {
        List<RumourSpots.Spot> spots = RumourSpots.of(List.of(
                entry("w", GeneratedVillages.Kind.CABIN, 1, 400, 0, GeneratedVillages.State.BUILT, "cabin"),
                entry("w", GeneratedVillages.Kind.CABIN, 2, 1500, 0, GeneratedVillages.State.BUILT, "cabin"),
                entry("w", GeneratedVillages.Kind.CABIN, 3, 2500, 0, GeneratedVillages.State.BUILT, "cabin"),
                entry("other", GeneratedVillages.Kind.CABIN, 4, 400, 10, GeneratedVillages.State.BUILT, "cabin")));
        List<RumourSpots.Spot> near = RumourSpots.near(spots, "w", 0, 0, 2000);
        check(near.size() == 2, "two cabins of this world within 2000 blocks");
        check(near.get(0).x() == 400 && near.get(1).x() == 1500, "registry order");
        check(RumourSpots.near(spots, "w", 0, 0, 100).isEmpty(), "nothing within 100 blocks");
    }

    private static void nearLeavesOutTheSettlementOfThePoint() {
        List<RumourSpots.Spot> spots = RumourSpots.of(List.of(
                entry("w", GeneratedVillages.Kind.VILLAGE, 1, 50, 0, GeneratedVillages.State.BUILT, "house"),
                entry("w", GeneratedVillages.Kind.VILLAGE, 2, 600, 0, GeneratedVillages.State.BUILT, "house")));
        List<RumourSpots.Spot> near = RumourSpots.near(spots, "w", 0, 0, 2000);
        check(near.size() == 1 && near.get(0).x() == 600, "the village around the point is left out");
    }

    private static void aroundKeepsTheSettlementOfThePoint() {
        List<RumourSpots.Spot> spots = RumourSpots.of(List.of(
                entry("w", GeneratedVillages.Kind.VILLAGE, 1, 50, 0, GeneratedVillages.State.BUILT, "house"),
                entry("w", GeneratedVillages.Kind.CABIN, 2, 400, 0, GeneratedVillages.State.BUILT, "cabin"),
                entry("w", GeneratedVillages.Kind.CABIN, 3, 30, 30, GeneratedVillages.State.BUILT, "cabin"),
                entry("other", GeneratedVillages.Kind.CABIN, 4, 10, 10, GeneratedVillages.State.BUILT, "cabin")));
        List<RumourSpots.Spot> around = RumourSpots.around(spots, "w", 0, 0, 64);
        check(around.size() == 2 && around.get(0).x() == 50 && around.get(1).x() == 30, "the village around the point and the cabin within 64 blocks");
        List<RumourSpots.Spot> edge = RumourSpots.around(spots, "w", 130, 0, 64);
        check(edge.size() == 1 && edge.get(0).x() == 50, "a village whose area holds the point counts even beyond the radius");
        check(RumourSpots.around(spots, "w", 200, 0, 64).isEmpty(), "outside the area and the radius nothing counts");
    }

    private static void registryChangesRefreshTheCopy() {
        GeneratedVillages reg = GeneratedVillages.get();
        GeneratedVillages.Entry e = reg.add("rumour-test", 1, 1, 9L, GeneratedVillages.Kind.CABIN, List.of(new int[] {640, 12}));
        try {
            check(RumourSpots.current().stream().noneMatch(s -> s.world().equals("rumour-test")), "a planned cabin of unknown kind is no spot");
            reg.addBuilt(e, new GeneratedVillages.Built("cabin", "C_001", 640, 80, 12, Rotation.None, List.of()));
            reg.setState(e, GeneratedVillages.State.BUILT);
            check(RumourSpots.current().stream().anyMatch(s -> s.world().equals("rumour-test") && s.x() == 640 && s.y() == 80),
                    "a built cabin becomes a spot");
        } finally {
            reg.forget(e);
        }
        check(RumourSpots.current().stream().noneMatch(s -> s.world().equals("rumour-test")), "a forgotten settlement leaves the copy");
    }

    private static void villageReachStaysUnderTheMinimumDistance() {
        check(RumourSpots.VILLAGE_REACH < 300, "the village of the tavern is already out of the range of the main plugin");
    }

    private static void sourceImplementsTheApi() {
        check(RumourSource.class.isAssignableFrom(WorldgenRumours.class), "the source implements RumourSource");
    }
}
