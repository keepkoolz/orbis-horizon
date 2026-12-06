package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.OrbisHorizonApi;
import com.keepkoolz.orbishorizon.api.ResidentSpec;
import com.keepkoolz.orbishorizon.api.RumourPlace;
import com.keepkoolz.orbishorizon.api.RumourSource;
import com.keepkoolz.orbishorizon.api.Rumours;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Rumours of the taverns: the draws, the rumours of a player, their file, the search of the structures and the sources of places. */
final class RumourTests {
    private RumourTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        String[] names = {"oldServicesConstructorsGiveRumours", "sourcesRegisterThroughTheApi", "dailyClientIsStable", "dailyClientDiffersBetweenBuildings",
                "placeDrawIsDeterministic", "placeDrawRespectsRangeAndExclusions", "placeDrawFollowsWeights", "placeDrawDiffersBetweenPlayers",
                "zoneCentreStaysInTheCircle", "directionFollowsTheMap", "distanceWords", "favouriteDrinkOnceInFour", "shortIdAndLore",
                "limitOfThreeRumours", "oneRumourPerTavernPerDay", "sharedCopyRefusals", "verifyMovesToMemories", "forgetAndViewsAreImmutable",
                "storeRoundTrip", "storeSkipsMalformed", "storeKeepsUnreadableCopy", "familiesFileIsValid", "familiesParseSkipsMalformed",
                "structureSearchFiltersAndCaches", "structureSearchFailuresGiveNothing", "structureSearchTimesOut", "chooseLeavesCarriedPlaces", "reachedWithinThirtyTwoBlocks", "clientOfTheDayIsAClientSeat", "clientOfTheDayIsNamedApart", "clientOfTheDayNeedsAResident", "barkeeperNamesTheFloor",
                "tavernHelpers", "rumourTextKeysExistInBothLanguages", "journalMemoriesAreNewestFirst", "journalLoreKeys", "journalSourceAndLimit", "revealedDaysArePurged", "mapVisiblePlacesAreNotDrawn", "followKeepsMovesOrDrops", "storeReplacesAMovedRumour", "discoveredPlacesAreNeverDrawn", "discoveredPlacesRoundTrip", "discoveredPlacesAreCapped", "discoveryThrottle", "erasedMemoriesStayKnown", "sharingSkipsReceiversWhoKnowThePlace"};
        T[] tests = {RumourTests::oldServicesConstructorsGiveRumours, RumourTests::sourcesRegisterThroughTheApi, RumourTests::dailyClientIsStable,
                RumourTests::dailyClientDiffersBetweenBuildings, RumourTests::placeDrawIsDeterministic, RumourTests::placeDrawRespectsRangeAndExclusions,
                RumourTests::placeDrawFollowsWeights, RumourTests::placeDrawDiffersBetweenPlayers, RumourTests::zoneCentreStaysInTheCircle,
                RumourTests::directionFollowsTheMap, RumourTests::distanceWords, RumourTests::favouriteDrinkOnceInFour, RumourTests::shortIdAndLore,
                RumourTests::limitOfThreeRumours, RumourTests::oneRumourPerTavernPerDay, RumourTests::sharedCopyRefusals, RumourTests::verifyMovesToMemories,
                RumourTests::forgetAndViewsAreImmutable, RumourTests::storeRoundTrip, RumourTests::storeSkipsMalformed,
                RumourTests::storeKeepsUnreadableCopy, RumourTests::familiesFileIsValid, RumourTests::familiesParseSkipsMalformed,
                RumourTests::structureSearchFiltersAndCaches, RumourTests::structureSearchFailuresGiveNothing, RumourTests::structureSearchTimesOut,
                RumourTests::chooseLeavesCarriedPlaces,
                RumourTests::reachedWithinThirtyTwoBlocks, RumourTests::clientOfTheDayIsAClientSeat, RumourTests::clientOfTheDayIsNamedApart, RumourTests::clientOfTheDayNeedsAResident, RumourTests::barkeeperNamesTheFloor,
                RumourTests::tavernHelpers, RumourTests::rumourTextKeysExistInBothLanguages, RumourTests::journalMemoriesAreNewestFirst,
                RumourTests::journalLoreKeys, RumourTests::journalSourceAndLimit, RumourTests::revealedDaysArePurged, RumourTests::mapVisiblePlacesAreNotDrawn,
                RumourTests::followKeepsMovesOrDrops, RumourTests::storeReplacesAMovedRumour,
                RumourTests::discoveredPlacesAreNeverDrawn, RumourTests::discoveredPlacesRoundTrip, RumourTests::discoveredPlacesAreCapped,
                RumourTests::discoveryThrottle, RumourTests::erasedMemoriesStayKnown, RumourTests::sharingSkipsReceiversWhoKnowThePlace};
        int n = 0;
        for (int i = 0; i < tests.length; i++) {
            try {
                tests[i].run();
                n++;
            } catch (Throwable e) {
                System.err.println("FAILED: " + names[i]);
                e.printStackTrace();
                System.exit(1);
            }
        }
        return n;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static RumourPlace place(String id, String kind, int x, int z) {
        return new RumourPlace(id, kind, x, 70, z, null);
    }

    private static PlayerRumours.Active active(String placeId, long day) {
        return new PlayerRumours.Active(RumourDraw.shortId(placeId), placeId, "skeleton_outpost", null, 10, 70, 20, true, 10, 20, "Ada", day, null);
    }

    private static final Map<String, Integer> W = RumourDraw.DEFAULT_WEIGHTS;

    // ---- API ----

    private static void oldServicesConstructorsGiveRumours() {
        Path dir = Path.of("unused");
        OrbisHorizonApi.Services withResidents = new OrbisHorizonApi.Services(null, null, null, null, null, null, null, dir, e -> { });
        OrbisHorizonApi.Services withBuildings = new OrbisHorizonApi.Services(null, null, null, null, null, null, dir, e -> { });
        OrbisHorizonApi.Services withoutBuildings = new OrbisHorizonApi.Services(null, null, null, null, null, dir, e -> { });
        for (OrbisHorizonApi.Services services : List.of(withResidents, withBuildings, withoutBuildings)) {
            OrbisHorizonApi.install(services);
            Rumours rumours = OrbisHorizonApi.get().rumours();
            check(rumours != null, "rumours is null");
            rumours.register("x", (world, x, z, max) -> List.of());
            rumours.unregister("x");
            rumours.register(null, null);
        }
    }

    private static void sourcesRegisterThroughTheApi() {
        RumourService service = RumourService.get();
        RumourSource source = (world, x, z, max) -> List.of();
        new ApiRumours().register("test-source", source);
        new ApiRumours().register("test-source", null);
        new ApiRumours().unregister("test-source");
        new ApiRumours().unregister(null);
        check(service != null, "service");
    }

    // ---- draws ----

    private static void mapVisiblePlacesAreNotDrawn() {
        UUID player = new UUID(7, 8);
        for (String kind : List.of("temple", "village", "hamlet")) {
            check(RumourDraw.minDistance(kind) >= RumourDraw.MAP_VIEW_BLOCKS, kind + " is kept out of the map view distance");
            RumourPlace near = new RumourPlace(kind + ":near", kind, RumourDraw.MAP_VIEW_BLOCKS - 1, 0, 0, null);
            check(RumourDraw.pickPlace("v:1", 9, player, 0, 0, List.of(near), Set.of(), W) == null, kind + " inside the view distance is left out");
            RumourPlace far = new RumourPlace(kind + ":far", kind, RumourDraw.MAP_VIEW_BLOCKS + 1, 0, 0, null);
            check(far.equals(RumourDraw.pickPlace("v:1", 9, player, 0, 0, List.of(far), Set.of(), W)), kind + " beyond it can be drawn");
        }
        RumourPlace camp = new RumourPlace("c:1", "mage_tower", RumourDraw.MIN_DISTANCE + 1, 0, 0, null);
        check(camp.equals(RumourDraw.pickPlace("v:1", 9, player, 0, 0, List.of(camp), Set.of(), W)), "other kinds keep the usual minimum");
        RumourPlace cabin = new RumourPlace("c:2", "cabin", RumourDraw.MIN_DISTANCE + 1, 0, 0, null);
        check(cabin.equals(RumourDraw.pickPlace("v:1", 9, player, 0, 0, List.of(cabin), Set.of(), W)), "a cabin keeps the usual minimum");
    }

    private static void revealedDaysArePurged() {
        java.util.Map<String, Long> days = new java.util.HashMap<>();
        days.put("a", 4L);
        days.put("b", 5L);
        days.put("c", 5L);
        VillageResidents.purgeOtherDays(days, 5);
        check(days.size() == 2 && !days.containsKey("a"), "only the entries of the day stay");
        VillageResidents.purgeOtherDays(days, 6);
        check(days.isEmpty(), "a new day empties the entries");
        UUID p = new UUID(1, 2);
        check(!VillageResidents.askedKey(p, "t:1").equals(VillageResidents.askedKey(new UUID(1, 3), "t:1")), "one key per player");
        check(!VillageResidents.askedKey(p, "t:1").equals(VillageResidents.askedKey(p, "t:2")), "one key per tavern");
    }

    private static void dailyClientIsStable() {
        List<String> seats = List.of("v:1:patron:0", "v:1:patron:3", "v:1:patron_bar:1", "v:1:patron:7");
        String first = RumourDraw.dailyClient(42L, 100, seats);
        for (int i = 0; i < 20; i++) {
            check(first.equals(RumourDraw.dailyClient(42L, 100, seats)), "same answer");
        }
        check(first.equals(RumourDraw.dailyClient(42L, 100, List.of(seats.get(3), seats.get(1), seats.get(0), seats.get(2)))), "order of the list does not matter");
        check(seats.contains(first), "a listed seat");
        check(RumourDraw.dailyClient(42L, 100, List.of()) == null, "no seat, no client");
        check(RumourDraw.dailyClient(42L, 100, null) == null, "null list");
        Set<String> days = new java.util.HashSet<>();
        for (long d = 0; d < 60; d++) {
            days.add(RumourDraw.dailyClient(42L, d, seats));
        }
        check(days.size() > 1, "the client changes with the day");
    }

    private static void dailyClientDiffersBetweenBuildings() {
        List<String> seats = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            seats.add("seat:" + i);
        }
        Set<String> picked = new java.util.HashSet<>();
        for (long seed = 1; seed <= 40; seed++) {
            picked.add(RumourDraw.dailyClient(seed * 7919, 55, seats));
        }
        check(picked.size() > 3, "buildings do not all pick the same seat: " + picked.size());
    }

    private static List<RumourPlace> ring() {
        List<RumourPlace> out = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            out.add(place("p" + i, i % 2 == 0 ? "skeleton_outpost" : "temple", 400 + i * 50, (i * 37) % 300));
        }
        return out;
    }

    private static void placeDrawIsDeterministic() {
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000042");
        List<RumourPlace> all = ring();
        RumourPlace a = RumourDraw.pickPlace("v:1", 9, player, 0, 0, all, Set.of(), W);
        check(a != null, "a place");
        for (int i = 0; i < 20; i++) {
            check(a.equals(RumourDraw.pickPlace("v:1", 9, player, 0, 0, all, Set.of(), W)), "same place");
        }
        List<RumourPlace> shuffled = new ArrayList<>(all);
        java.util.Collections.shuffle(shuffled, new Random(5));
        check(a.equals(RumourDraw.pickPlace("v:1", 9, player, 0, 0, shuffled, Set.of(), W)), "order of the candidates does not matter");
        check(RumourDraw.pickPlace("v:1", 9, player, 0, 0, List.of(), Set.of(), W) == null, "no candidate, no place");
    }

    private static void placeDrawRespectsRangeAndExclusions() {
        UUID player = UUID.randomUUID();
        RumourPlace tooNear = place("near", "skeleton_outpost", 299, 0);
        RumourPlace edgeNear = place("edge-near", "skeleton_outpost", 300, 0);
        RumourPlace edgeFar = place("edge-far", "skeleton_outpost", 0, -2000);
        RumourPlace tooFar = place("far", "skeleton_outpost", 2001, 0);
        List<RumourPlace> all = List.of(tooNear, edgeNear, edgeFar, tooFar);
        for (int i = 0; i < 40; i++) {
            RumourPlace p = RumourDraw.pickPlace("t", i, player, 0, 0, all, Set.of(), W);
            check(p != null && (p.equals(edgeNear) || p.equals(edgeFar)), "only the places in range: " + p);
        }
        for (int i = 0; i < 40; i++) {
            check(edgeFar.equals(RumourDraw.pickPlace("t", i, player, 0, 0, all, Set.of("edge-near"), W)), "excluded place is never drawn");
        }
        check(RumourDraw.pickPlace("t", 1, player, 0, 0, all, Set.of("edge-near", "edge-far"), W) == null, "everything excluded");
        check(RumourDraw.pickPlace("t", 1, player, 0, 0, List.of(place("odd", "unknown_kind", 500, 0)), Set.of(), W) == null, "a kind without weight is skipped");
        check(RumourDraw.pickPlace("t", 1, player, 5000, 5000, List.of(place("a", "skeleton_outpost", 5500, 5000)), Set.of(), W) != null, "the distance is from the tavern");
        check(RumourDraw.pickPlace("t", 1, player, 0, 0, List.of(place("dup", "skeleton_outpost", 500, 0), place("dup", "skeleton_outpost", 500, 0)), Set.of(), W) != null, "duplicates");
    }

    private static void placeDrawFollowsWeights() {
        check(Math.abs(RumourDraw.weight("skeleton_outpost", 0, W) - 3.0) < 1e-9, "weight at the tavern");
        check(Math.abs(RumourDraw.weight("skeleton_outpost", 2000, W) - 1.5) < 1e-9, "half at the limit");
        check(RumourDraw.weight("village", 0, W) == 5 && RumourDraw.weight("hamlet", 0, W) == 4 && RumourDraw.weight("cabin", 0, W) == 4
                && RumourDraw.weight("witch", 0, W) == 4 && RumourDraw.weight("skeleton_outpost", 0, W) == 3 && RumourDraw.weight("outlander_temple", 0, W) == 2
                && RumourDraw.weight("temple", 0, W) == 2 && RumourDraw.weight("station", 0, W) == 0, "settlements weigh more than structures, stations are gone");
        check(Math.abs(RumourDraw.weight("temple", 1000, W) - 1.5) < 1e-9, "temple at 1000 blocks");
        check(RumourDraw.weight("nothing", 100, W) == 0, "unknown kind");
        check(RumourDraw.weight("skeleton_outpost", 100, Map.of("skeleton_outpost", 0)) == 0, "a weight of zero");
        RumourPlace nearPlace = place("a-near", "skeleton_outpost", 400, 0);
        RumourPlace farPlace = place("b-far", "skeleton_outpost", 1900, 0);
        int near = 0;
        java.util.Random ids = new java.util.Random(20260101L);
        for (int i = 0; i < 4000; i++) {
            RumourPlace p = RumourDraw.pickPlace("t", i, new UUID(ids.nextLong(), ids.nextLong()), 0, 0, List.of(nearPlace, farPlace), Set.of(), W);
            if (p.equals(nearPlace)) {
                near++;
            }
        }
        // weights 3 * 0.8 = 2.4 and 3 * 0.525 = 1.575: the near place is drawn about 60 % of the time (2415 of 4000), fixed seed
        check(near > 2250 && near < 2580, "near place share " + near + " / 4000");
    }

    private static PlayerRumours.Active settlementRumour(boolean precise) {
        return new PlayerRumours.Active("abc12345", "settlement:village:1:1", "village", null, 500, 64, 100, precise, precise ? 500 : 560, precise ? 100 : 130,
                "Ada", 3, null);
    }

    private static void followKeepsMovesOrDrops() {
        PlayerRumours.Active precise = settlementRumour(true);
        check(RumourDraw.follow(precise, null) instanceof RumourDraw.Keep, "a source that cannot tell keeps the rumour");
        check(RumourDraw.follow(precise, java.util.Optional.empty()) instanceof RumourDraw.Drop, "a vanished place drops it");
        check(RumourDraw.follow(precise, java.util.Optional.of(new RumourPlace(precise.placeId(), "village", 500, 64, 100, null))) instanceof RumourDraw.Keep,
                "the same place keeps it");
        RumourDraw.Follow moved = RumourDraw.follow(precise, java.util.Optional.of(new RumourPlace(precise.placeId(), "village", 800, 70, -40, "Valmere")));
        check(moved instanceof RumourDraw.Move m && m.rumour().x() == 800 && m.rumour().z() == -40 && m.rumour().cx() == 800
                && "Valmere".equals(m.rumour().name()) && m.rumour().id().equals(precise.id()) && m.rumour().teller().equals("Ada"), "a precise rumour follows the new site");
        PlayerRumours.Active zone = settlementRumour(false);
        RumourDraw.Follow inside = RumourDraw.follow(zone, java.util.Optional.of(new RumourPlace(zone.placeId(), "village", 600, 64, 140, null)));
        check(inside instanceof RumourDraw.Move m && m.rumour().cx() == 560 && m.rumour().cz() == 130 && m.rumour().x() == 600, "a zone keeps its circle");
        check(RumourDraw.follow(zone, java.util.Optional.of(new RumourPlace(zone.placeId(), "village", 900, 64, 100, null))) instanceof RumourDraw.Drop,
                "a place out of the circle drops the zone");
        check(RumourDraw.isExternal("settlement:x") && !RumourDraw.isExternal("prefab:a:1,2,3"), "external ids");
        RumourSource old = (w, x, z, d) -> List.of();
        check(old.place(null, "settlement:x") == null, "a source without the new method cannot tell");
    }

    private static void storeReplacesAMovedRumour() {
        PlayerRumours v = PlayerRumours.EMPTY.with(settlementRumour(true));
        PlayerRumours.Active moved = new PlayerRumours.Active("abc12345", "settlement:village:1:1", "village", "N", 1, 2, 3, true, 1, 3, "Ada", 3, null);
        PlayerRumours next = v.withReplaced(moved);
        check(next.active().size() == 1 && next.activeById("abc12345").x() == 1 && v.activeById("abc12345").x() == 500, "replaced in a new value");
        check(PlayerRumours.EMPTY.withReplaced(moved) == PlayerRumours.EMPTY, "nothing to replace");
    }

    private static void placeDrawDiffersBetweenPlayers() {
        List<RumourPlace> all = ring();
        Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 60; i++) {
            seen.add(RumourDraw.pickPlace("v:1", 9, UUID.randomUUID(), 0, 0, all, Set.of(), W).id());
        }
        check(seen.size() > 3, "players are not all told the same place: " + seen.size());
        Set<String> days = new java.util.HashSet<>();
        UUID p = UUID.randomUUID();
        for (long d = 0; d < 60; d++) {
            days.add(RumourDraw.pickPlace("v:1", d, p, 0, 0, all, Set.of(), W).id());
        }
        check(days.size() > 3, "the place changes with the day: " + days.size());
    }

    private static void zoneCentreStaysInTheCircle() {
        Random rnd = new Random(7);
        double sumSquares = 0;
        int n = 20_000;
        for (int i = 0; i < n; i++) {
            int[] c = RumourDraw.zoneCentre(-500, 1234, rnd);
            double d = RumourDraw.distance(-500, 1234, c[0], c[1]);
            check(d <= RumourDraw.ZONE_RADIUS, "centre within 120 blocks: " + d);
            sumSquares += d * d;
        }
        // uniform in a disc of radius R: the mean squared distance is R^2 / 2
        double mean = sumSquares / n;
        double expected = 119.0 * 119.0 / 2;
        check(Math.abs(mean - expected) < expected * 0.05, "uniform in the disc, mean squared distance " + mean);
    }

    private static void directionFollowsTheMap() {
        RumourDraw.Direction d;
        check(RumourDraw.direction(0, 0, 0, -100) == RumourDraw.Direction.NORTH, "north is -z");
        check(RumourDraw.direction(0, 0, 100, 0) == RumourDraw.Direction.EAST, "east is +x");
        check(RumourDraw.direction(0, 0, 0, 100) == RumourDraw.Direction.SOUTH, "south is +z");
        check(RumourDraw.direction(0, 0, -100, 0) == RumourDraw.Direction.WEST, "west is -x");
        check(RumourDraw.direction(0, 0, 100, -100) == RumourDraw.Direction.NORTH_EAST, "north-east");
        check(RumourDraw.direction(0, 0, 100, 100) == RumourDraw.Direction.SOUTH_EAST, "south-east");
        check(RumourDraw.direction(0, 0, -100, 100) == RumourDraw.Direction.SOUTH_WEST, "south-west");
        check(RumourDraw.direction(0, 0, -100, -100) == RumourDraw.Direction.NORTH_WEST, "north-west");
        check(RumourDraw.direction(500, 500, 500, 100) == RumourDraw.Direction.NORTH, "relative to the tavern");
        check(RumourDraw.direction(0, 0, 30, -100) == RumourDraw.Direction.NORTH, "a little east of north is still north");
        check(RumourDraw.direction(0, 0, 60, -100) == RumourDraw.Direction.NORTH_EAST, "a bit more is north-east");
        check(RumourDraw.direction(0, 0, 0, 0) == RumourDraw.Direction.NORTH, "same point");
        check("north_east".equals(RumourDraw.Direction.NORTH_EAST.key()), "key");
    }

    private static void distanceWords() {
        check(RumourDraw.distanceWord(300) == RumourDraw.Distance.NEAR, "300 near");
        check(RumourDraw.distanceWord(599.9) == RumourDraw.Distance.NEAR, "599 near");
        check(RumourDraw.distanceWord(600) == RumourDraw.Distance.WALK, "600 walk");
        check(RumourDraw.distanceWord(1199.9) == RumourDraw.Distance.WALK, "1199 walk");
        check(RumourDraw.distanceWord(1200) == RumourDraw.Distance.FAR, "1200 far");
        check(RumourDraw.distanceWord(2000) == RumourDraw.Distance.FAR, "2000 far");
        check("walk".equals(RumourDraw.Distance.WALK.key()), "key");
    }

    private static void favouriteDrinkOnceInFour() {
        Random rnd = new Random(11);
        int yes = 0;
        for (int i = 0; i < 20_000; i++) {
            if (RumourDraw.favouriteDrink(rnd)) {
                yes++;
            }
        }
        check(yes > 4700 && yes < 5300, "one in four: " + yes);
    }

    private static void shortIdAndLore() {
        String id = RumourDraw.shortId("prefab:Monuments.Encounter.Zone1:10,70,20");
        check(id.matches("[0-9a-f]{8}"), "8 hexadecimal characters: " + id);
        check(id.equals(RumourDraw.shortId("prefab:Monuments.Encounter.Zone1:10,70,20")), "stable");
        check(!id.equals(RumourDraw.shortId("prefab:Monuments.Encounter.Zone1:10,70,21")), "differs");
        Set<Integer> variants = new java.util.HashSet<>();
        for (int i = 0; i < 40; i++) {
            int v = RumourDraw.loreVariant("place" + i);
            check(v >= 1 && v <= 3, "lore variant 1 to 3: " + v);
            variants.add(v);
        }
        check(variants.size() == 3, "the three lines are used");
    }

    // ---- rumours of a player ----

    private static void limitOfThreeRumours() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID p = UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            check(store.addFromTavern("w", p, active("place" + i, 5), "tavern" + i, 5) == null, "rumour " + i + " taken");
        }
        check(store.view("w", p).active().size() == 3, "three rumours");
        check(store.addFromTavern("w", p, active("place3", 5), "tavern3", 5) == PlayerRumours.Refusal.FULL, "a fourth is refused");
        check(store.view("w", p).active().size() == 3, "still three");
        check(store.view("w", p).refusalFromTavern("tavern0", 5, "place9") == PlayerRumours.Refusal.FULL, "full comes before the tavern of the day");
        check(store.view("w", UUID.randomUUID()).active().isEmpty(), "other players have none");
        check(store.view("other", p).active().isEmpty(), "other worlds have none");
        check(store.forget("w", p, RumourDraw.shortId("place1")), "forgotten");
        check(store.addFromTavern("w", p, active("place3", 5), "tavern3", 5) == null, "a place is free again");
    }

    private static void oneRumourPerTavernPerDay() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID p = UUID.randomUUID();
        check(store.addFromTavern("w", p, active("a", 5), "village:1:2", 5) == null, "first");
        check(store.view("w", p).heardToday("village:1:2", 5), "tavern noted for the day");
        check(!store.view("w", p).heardToday("village:1:2", 6), "not the next day");
        check(!store.view("w", p).heardToday("village:1:3", 5), "not another tavern");
        check(store.addFromTavern("w", p, active("b", 5), "village:1:2", 5) == PlayerRumours.Refusal.ALREADY_TODAY, "second the same day is refused");
        check(store.view("w", p).active().size() == 1, "nothing added");
        check(store.addFromTavern("w", p, active("b", 6), "village:1:2", 6) == null, "next day");
        check(!store.view("w", p).heard().containsKey("village:1:2") || store.view("w", p).heard().get("village:1:2") == 6, "the day of the tavern moved");
        check(store.addFromTavern("w", p, active("c", 6), "village:1:3", 6) == null, "another tavern the same day");
        check(store.addFromTavern("w", p, active("c", 6), "village:1:9", 6) == PlayerRumours.Refusal.FULL, "limit");
        UUID q = UUID.randomUUID();
        check(store.addFromTavern("w", q, active("a", 5), "village:1:2", 5) == null, "each player has his own day");
        PlayerRumours seven = store.view("w", p).without(RumourDraw.shortId("a")).without(RumourDraw.shortId("b"));
        check(seven.refusalFromTavern("village:1:2", 7, "a") == null, "the notes of the past days do not stop a new one");
        PlayerRumours noted = seven.withHeard(active("d", 7), "village:1:2", 7);
        check(noted.heard().size() == 1 && noted.heard().get("village:1:2") == 7, "the notes of the days gone are dropped when a new one is made");
        PlayerRumours same = noted.withHeard(active("e", 7), "village:1:5", 7);
        check(same.heard().size() == 2 && same.heard().get("village:1:2") == 7 && same.heard().get("village:1:5") == 7, "notes of the same day kept");
    }

    private static void sharedCopyRefusals() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID giver = UUID.randomUUID();
        UUID friend = UUID.randomUUID();
        PlayerRumours.Active mine = active("shared-place", 5);
        check(store.addFromTavern("w", giver, mine, "t", 5) == null, "giver has it");
        PlayerRumours.Active copy = PlayerRumours.sharedCopy(mine, "Matt");
        check(copy.precise() == mine.precise() && copy.cx() == mine.cx() && copy.cz() == mine.cz(), "same precision and centre");
        check("Matt".equals(copy.sharedBy()) && "Ada".equals(copy.teller()), "shared by, told by");
        check(store.receive("w", friend, copy) == null, "friend receives it");
        check(store.view("w", friend).heard().isEmpty(), "a copy does not note a tavern");
        check(store.receive("w", friend, copy) == PlayerRumours.Refusal.ALREADY_ACTIVE, "already being checked");
        check(store.verify("w", friend, copy.id()), "friend checks it");
        check(store.receive("w", friend, copy) == PlayerRumours.Refusal.ALREADY_VERIFIED, "already checked");
        UUID full = UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            check(store.receive("w", full, PlayerRumours.sharedCopy(active("other" + i, 5), "X")) == null, "fill " + i);
        }
        check(store.receive("w", full, copy) == PlayerRumours.Refusal.FULL, "refused when full");
        check(store.view("w", full).active().size() == 3 && store.view("w", full).knowsPlace("shared-place") == false, "nothing added to a full player");
    }

    private static void verifyMovesToMemories() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID p = UUID.randomUUID();
        PlayerRumours.Active a = new PlayerRumours.Active("deadbeef", "settlement:x", "village", "Hollow", 100, 70, -200, false, 130, -180, "Louise", 12, "Matt");
        store.receive("w", p, a);
        check(store.hasActive("w", p) && store.hasAny("w", p), "has a rumour");
        check(store.verify("w", p, "deadbeef"), "verified");
        check(!store.verify("w", p, "deadbeef"), "only once");
        PlayerRumours v = store.view("w", p);
        check(v.active().isEmpty() && v.verified().size() == 1, "moved");
        PlayerRumours.Verified m = v.verified().get(0);
        check(m.placeId().equals("settlement:x") && "Hollow".equals(m.name()) && m.x() == 100 && m.z() == -200 && "Louise".equals(m.teller())
                && "Matt".equals(m.sharedBy()) && m.day() == 12, "the memory keeps the place, the name and who told it");
        check(!store.hasActive("w", p) && store.hasAny("w", p), "only a memory left");
        check(v.knowsPlace("settlement:x"), "knows the place");
        check(!store.verify("w", UUID.randomUUID(), "deadbeef"), "other player");
    }

    private static void forgetAndViewsAreImmutable() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID p = UUID.randomUUID();
        store.addFromTavern("w", p, active("a", 5), "t", 5);
        PlayerRumours before = store.view("w", p);
        try {
            before.active().add(active("z", 5));
            check(false, "the list of a view is immutable");
        } catch (UnsupportedOperationException e) {
            // expected
        }
        check(store.forget("w", p, RumourDraw.shortId("a")), "forgotten");
        check(before.active().size() == 1, "an earlier view does not change");
        check(store.view("w", p).active().isEmpty(), "the new view is empty");
        check(!store.forget("w", p, "nothing0"), "nothing to forget");
        check(PlayerRumours.EMPTY.isEmpty(), "empty");
        check(store.view("w", p) != before, "replaced, not mutated");
    }

    // ---- file ----

    private static void storeRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("rumours-test");
        RumourStore store = new RumourStore(dir);
        UUID p = UUID.randomUUID();
        UUID q = UUID.randomUUID();
        store.addFromTavern("w", p, new PlayerRumours.Active("aaaaaaaa", "prefab:Monuments.Encounter.Zone1:1,2,3", "skeleton_outpost", null, 1, 2, 3, false, 40, -50,
                "Ada", 9, null), "village:1:2:0", 9);
        store.receive("w", p, PlayerRumours.sharedCopy(active("b", 9), "Matt"));
        store.receive("w", q, active("c", 9));
        store.verify("w", q, RumourDraw.shortId("c"));
        store.flush();
        RumourStore back = new RumourStore(dir);
        PlayerRumours v = back.view("w", p);
        check(v.active().size() == 2, "two active");
        PlayerRumours.Active a = v.activeById("aaaaaaaa");
        check(a != null && !a.precise() && a.cx() == 40 && a.cz() == -50 && a.name() == null && a.sharedBy() == null && a.day() == 9 && "Ada".equals(a.teller()), "zone rumour kept");
        check(v.activeFor("b") != null && "Matt".equals(v.activeFor("b").sharedBy()), "shared rumour kept");
        check(v.heardToday("village:1:2:0", 9), "heard kept");
        PlayerRumours w = back.view("w", q);
        check(w.active().isEmpty() && w.verified().size() == 1 && w.verifiedFor("c") != null, "memory kept");
        check(Files.exists(dir.resolve("rumours.json")), "file name");
    }

    private static void storeSkipsMalformed() throws Exception {
        Path dir = Files.createTempDirectory("rumours-test");
        UUID p = UUID.randomUUID();
        String good = "{\"id\":\"11111111\",\"placeId\":\"a\",\"kind\":\"temple\",\"x\":1,\"y\":2,\"z\":3,\"precise\":true,\"cx\":1,\"cz\":3,\"teller\":\"Ada\",\"day\":4}";
        String bad = "{\"id\":\"22222222\",\"placeId\":\"b\"}";
        Files.writeString(dir.resolve("rumours.json"), "{\"worlds\":{\"w\":{\"" + p + "\":{\"active\":[" + bad + "," + good + "],"
                + "\"verified\":[{\"placeId\":\"v\"},{\"placeId\":\"v2\",\"kind\":\"cabin\",\"x\":0,\"y\":0,\"z\":0,\"teller\":\"B\",\"day\":1}],"
                + "\"heard\":{\"t1\":5,\"t2\":\"pas un nombre\"}},\"pas-un-uuid\":{}},\"bad\":3}}");
        RumourStore store = new RumourStore(dir);
        PlayerRumours v = store.view("w", p);
        check(v.active().size() == 1 && "11111111".equals(v.active().get(0).id()), "the valid rumour is kept, the other skipped");
        check(v.verified().size() == 1 && "v2".equals(v.verified().get(0).placeId()), "valid memory kept");
        check(v.heardToday("t1", 5) && !v.heard().containsKey("t2"), "valid tavern day kept");
        check(!Files.exists(dir.resolve("rumours.json.bad")), "a readable file is not copied");
    }

    private static void storeKeepsUnreadableCopy() throws Exception {
        Path dir = Files.createTempDirectory("rumours-test");
        Files.writeString(dir.resolve("rumours.json"), "{ ceci n'est pas du json");
        RumourStore store = new RumourStore(dir);
        check(Files.exists(dir.resolve("rumours.json.bad")), "a copy is kept");
        check(store.view("w", UUID.randomUUID()).isEmpty(), "starts empty");
        UUID p = UUID.randomUUID();
        store.addFromTavern("w", p, active("a", 1), "t", 1);
        store.flush();
        check(new RumourStore(dir).view("w", p).active().size() == 1, "saved over the unreadable file");
    }

    // ---- structures of the game ----

    private static void familiesFileIsValid() throws Exception {
        RumourFamilies f = RumourFamilies.load();
        check(!f.families().isEmpty(), "families");
        Set<String> kinds = Set.of("skeleton_outpost", "mage_tower", "trork_castle", "outlander_camp", "outlander_temple", "temple");
        for (RumourFamilies.Family fam : f.families()) {
            check(kinds.contains(fam.kind()), "known kind " + fam.kind());
            check(!fam.key().endsWith(".") && !fam.key().contains("*") && !fam.key().isBlank(), "key as the game searches it: " + fam.key());
            check(!fam.key().toLowerCase().contains("ruin") && !fam.key().toLowerCase().contains("wreck") && !fam.key().toLowerCase().contains("farm")
                    && !fam.key().toLowerCase().contains("well") && !fam.key().toLowerCase().contains("field"), "no ruin, wreck, farm, well or field: " + fam.key());
        }
        for (String kind : kinds) {
            check(f.families().stream().anyMatch(x -> x.kind().equals(kind)), "a family of kind " + kind);
        }
        check(f.weights().keySet().equals(Set.of("village", "hamlet", "cabin", "witch", "skeleton_outpost", "mage_tower", "trork_castle", "outlander_camp",
                "outlander_temple", "temple")), "weights of the kinds of the list only: " + f.weights());
        check(f.weights().get("village") == 5 && f.weights().get("hamlet") == 4 && f.weights().get("cabin") == 4 && f.weights().get("witch") == 4
                && f.weights().get("skeleton_outpost") == 3 && f.weights().get("mage_tower") == 3 && f.weights().get("trork_castle") == 3
                && f.weights().get("outlander_camp") == 3 && f.weights().get("outlander_temple") == 2 && f.weights().get("temple") == 2, "weights");
        check(f.weights().equals(RumourDraw.DEFAULT_WEIGHTS), "the file and the defaults agree");
        check(RumourDraw.VERIFY_RADIUS == 32, "verification radius");
    }

    private static void familiesParseSkipsMalformed() {
        RumourFamilies f = RumourFamilies.parse("{\"weights\":{\"skeleton_outpost\":5,\"bad\":\"x\"},\"families\":[{\"key\":\"A.B.\",\"kind\":\"skeleton_outpost\"},"
                + "{\"key\":\"\",\"kind\":\"skeleton_outpost\"},{\"kind\":\"temple\"},3,{\"key\":\"C\",\"kind\":\"temple\"}]}");
        check(f.families().size() == 2, "two valid families: " + f.families());
        check(f.families().get(0).key().equals("A.B"), "trailing dot removed");
        check(f.weights().get("skeleton_outpost") == 5 && f.weights().get("village") == 5 && !f.weights().containsKey("bad"), "weights override the defaults");
    }

    private static boolean waitReady(StructureSearch s, String tavern, long day) throws Exception {
        long end = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < end) {
            if (s.ready(tavern, day)) {
                return true;
            }
            Thread.sleep(5);
        }
        return false;
    }

    private static void structureSearchFiltersAndCaches() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger askedMax = new AtomicInteger();
        StructureSearch.Finder finder = (key, x, z, radius, max) -> {
            calls.incrementAndGet();
            askedMax.set(max);
            check(radius == RumourDraw.MAX_DISTANCE, "radius");
            List<StructureSearch.Hit> hits = new ArrayList<>();
            hits.add(new StructureSearch.Hit(key + ".Close", x + 100, 60, z));
            for (int i = 0; i < 7; i++) {
                hits.add(new StructureSearch.Hit(key + ".Far" + i, x + 400 + i * 10, 61, z));
            }
            return hits;
        };
        List<RumourFamilies.Family> families = List.of(new RumourFamilies.Family("Monuments.Encounter.Zone1", "skeleton_outpost"),
                new RumourFamilies.Family("Monuments.Unique.Temple.Portal", "temple"));
        StructureSearch s = new StructureSearch();
        check(!s.ready("t", 3), "nothing yet");
        check(s.places("t", 3).isEmpty(), "no place before the search");
        s.start("t", 3, 1000, 1000, families, finder);
        s.start("t", 3, 1000, 1000, families, finder);
        check(waitReady(s, "t", 3), "ready");
        List<RumourPlace> places = s.places("t", 3);
        check(places.size() == 8, "four per family, the close one dropped: " + places.size());
        check(calls.get() == 2, "one search per family, once per tavern and day: " + calls.get());
        check(askedMax.get() >= StructureSearch.MAX_PER_FAMILY, "asks for spare results");
        check(places.stream().noneMatch(p -> p.x() == 1100), "nothing closer than 300 blocks");
        check(places.get(0).id().equals("prefab:Monuments.Encounter.Zone1:1400,61,1000") && "skeleton_outpost".equals(places.get(0).kind()) && places.get(0).name() == null, "id, kind, no name: " + places.get(0));
        check(places.get(4).kind().equals("temple"), "kind of the family");
        s.start("t", 3, 1000, 1000, families, finder);
        check(calls.get() == 2, "cached");
        check(s.places("t", 3) == s.places("t", 3) || s.places("t", 3).equals(s.places("t", 3)), "shared list");
        check(!s.ready("t", 4), "another day is not ready");
        s.start("t", 4, 1000, 1000, families, finder);
        check(waitReady(s, "t", 4) && calls.get() == 4, "a new day searches again");
        check(!s.ready("t", 3), "the day gone is dropped");
        s.start("t2", 4, 0, 0, families, null);
        check(s.ready("t2", 4) && s.places("t2", 4).isEmpty(), "no finder: nothing, at once");
        s.start("t3", 4, 0, 0, List.of(), finder);
        check(s.ready("t3", 4) && s.places("t3", 4).isEmpty(), "no family: nothing");
        s.shutdown();
    }

    private static void structureSearchFailuresGiveNothing() throws Exception {
        for (Throwable failure : List.<Throwable>of(new IllegalStateException("boom"), new NoClassDefFoundError("missing"))) {
            AtomicInteger calls = new AtomicInteger();
            StructureSearch.Finder finder = (key, x, z, radius, max) -> {
                if (calls.incrementAndGet() == 2) {
                    if (failure instanceof Error e) {
                        throw e;
                    }
                    throw (RuntimeException) failure;
                }
                return List.of(new StructureSearch.Hit(key, x + 500, 60, z));
            };
            StructureSearch s = new StructureSearch();
            List<RumourFamilies.Family> families = List.of(new RumourFamilies.Family("A", "skeleton_outpost"), new RumourFamilies.Family("B", "temple"),
                    new RumourFamilies.Family("C", "temple"));
            s.start("t", 1, 0, 0, families, finder);
            check(waitReady(s, "t", 1), "ready after a failure");
            check(s.places("t", 1).isEmpty(), "a failure gives no place at all");
            check(calls.get() == 2, "the search stops at the failure: " + calls.get());
            s.start("u", 1, 0, 0, families, finder);
            check(waitReady(s, "u", 1), "the thread survives a failure");
            s.shutdown();
        }
    }

    private static void structureSearchTimesOut() throws Exception {
        AtomicLong now = new AtomicLong(1_000);
        Object gate = new Object();
        boolean[] release = {false};
        StructureSearch.Finder finder = (key, x, z, radius, max) -> {
            synchronized (gate) {
                while (!release[0]) {
                    try {
                        gate.wait();
                    } catch (InterruptedException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
            return List.of(new StructureSearch.Hit(key, x + 500, 60, z));
        };
        StructureSearch s = new StructureSearch(now::get);
        s.start("t", 1, 0, 0, List.of(new RumourFamilies.Family("A", "skeleton_outpost")), finder);
        check(!s.ready("t", 1), "still searching");
        now.addAndGet(StructureSearch.TIMEOUT_MS - 1);
        check(!s.ready("t", 1), "just before the limit");
        now.addAndGet(1);
        check(s.ready("t", 1) && s.places("t", 1).isEmpty(), "after the limit the day has no place");
        synchronized (gate) {
            release[0] = true;
            gate.notifyAll();
        }
        Thread.sleep(150);
        check(s.places("t", 1).isEmpty(), "a late result does not change the answer of the day");
        s.shutdown();
    }

    // ---- the draw ----

    private static void chooseLeavesCarriedPlaces() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID p = UUID.randomUUID();
        List<RumourPlace> all = List.of(place("a", "skeleton_outpost", 500, 0), place("b", "skeleton_outpost", 600, 0), place("c", "skeleton_outpost", 700, 0));
        store.receive("w", p, active("a", 1));
        store.receive("w", p, active("b", 1));
        store.verify("w", p, RumourDraw.shortId("b"));
        for (int i = 0; i < 20; i++) {
            RumourPlace chosen = RumourService.choose(store.view("w", p), "t", i, p, 0, 0, all, W);
            check(chosen != null && chosen.id().equals("c"), "only the place not carried nor checked: " + chosen);
        }
        store.receive("w", p, active("c", 1));
        check(RumourService.choose(store.view("w", p), "t", 1, p, 0, 0, all, W) == null, "nothing left to tell");
    }

    private static void discoveredPlacesAreNeverDrawn() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID p = UUID.randomUUID();
        List<RumourPlace> all = List.of(place("a", "skeleton_outpost", 500, 0), place("b", "skeleton_outpost", 600, 0));
        check(store.discover("w", p, List.of("a")), "a new place is noted");
        check(!store.discover("w", p, List.of("a")), "the same place is not new");
        for (int i = 0; i < 20; i++) {
            RumourPlace chosen = RumourService.choose(store.view("w", p), "t", i, p, 0, 0, all, W);
            check(chosen != null && chosen.id().equals("b"), "the place already come across is left out: " + chosen);
        }
        store.discover("w", p, List.of("b"));
        check(RumourService.choose(store.view("w", p), "t", 1, p, 0, 0, all, W) == null, "nothing left to tell: no fallback to a place come across");
        check(RumourService.choose(store.view("w", UUID.randomUUID()), "t", 1, p, 0, 0, all, W) != null, "another player still hears of them");
        check(RumourService.choose(store.view("other", p), "t", 1, p, 0, 0, all, W) != null, "another world is not concerned");
    }

    private static void discoveredPlacesRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("rumours-test");
        RumourStore store = new RumourStore(dir);
        UUID p = UUID.randomUUID();
        UUID q = UUID.randomUUID();
        store.discover("w", p, List.of("settlement:1", "settlement:2"));
        store.receive("w", q, active("c", 9));
        store.flush();
        RumourStore back = new RumourStore(dir);
        check(back.view("w", p).hasDiscovered("settlement:1") && back.view("w", p).hasDiscovered("settlement:2"), "places come across kept");
        check(back.view("w", p).isEmpty(), "they are not rumours");
        check(back.view("w", q).discovered().isEmpty() && back.view("w", q).activeFor("c") != null, "no field reads as none");
        Files.writeString(dir.resolve("rumours.json"), "{\"worlds\":{\"w\":{\"" + p + "\":{\"active\":[],\"verified\":[],\"heard\":{}}}}}");
        check(new RumourStore(dir).view("w", p).discovered().isEmpty(), "an older file has none");
    }

    private static void discoveredPlacesAreCapped() {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < PlayerRumours.MAX_DISCOVERED + 10; i++) {
            ids.add("s" + i);
        }
        PlayerRumours r = PlayerRumours.EMPTY.withDiscovered(ids);
        check(r.discovered().size() == PlayerRumours.MAX_DISCOVERED, "bounded");
        check(!r.hasDiscovered("s0") && r.hasDiscovered("s" + (PlayerRumours.MAX_DISCOVERED + 9)), "the oldest are dropped");
        check(r.withDiscovered(List.of("s20")) == r, "a known place changes nothing");
    }

    private static void erasedMemoriesStayKnown() throws Exception {
        Path dir = Files.createTempDirectory("rumours-test");
        RumourStore store = new RumourStore(dir);
        UUID p = UUID.randomUUID();
        List<RumourPlace> all = List.of(place("a", "skeleton_outpost", 500, 0), place("b", "skeleton_outpost", 600, 0));
        store.receive("w", p, active("a", 1));
        store.verify("w", p, RumourDraw.shortId("a"));
        check(store.hasAny("w", p), "a shown memory lists the view");
        check(store.hideMemory("w", p, "a"), "erased");
        check(!store.hideMemory("w", p, "a"), "erased once");
        check(!store.hideMemory("w", p, "zzz"), "unknown place");
        check(!store.hasAny("w", p), "only erased memories: the view is not listed");
        check(JournalRumours.memories(store.view("w", p).verified()).isEmpty(), "an erased memory is not shown");
        check(store.view("w", p).verifiedFor("a") != null && store.view("w", p).knowsPlace("a"), "but the place is still known");
        for (int i = 0; i < 20; i++) {
            RumourPlace chosen = RumourService.choose(store.view("w", p), "t", i, p, 0, 0, all, W);
            check(chosen != null && chosen.id().equals("b"), "an erased memory is still never told again: " + chosen);
        }
        store.receive("w", p, active("b", 1));
        check(store.hasAny("w", p), "a rumour being checked lists the view");
        store.flush();
        RumourStore back = new RumourStore(dir);
        check(back.view("w", p).verifiedFor("a").hidden(), "hidden flag kept");
        Files.writeString(dir.resolve("rumours.json"), "{\"worlds\":{\"w\":{\"" + p + "\":{\"verified\":[{\"placeId\":\"v\",\"kind\":\"cabin\","
                + "\"x\":0,\"y\":0,\"z\":0,\"teller\":\"B\",\"day\":1}]}}}}");
        check(!new RumourStore(dir).view("w", p).verifiedFor("v").hidden(), "no flag reads as shown");
    }

    private static void sharingSkipsReceiversWhoKnowThePlace() throws Exception {
        RumourStore store = new RumourStore(Files.createTempDirectory("rumours-test"));
        UUID found = UUID.randomUUID(), checked = UUID.randomUUID(), erased = UUID.randomUUID(), carrying = UUID.randomUUID(), stranger = UUID.randomUUID();
        store.discover("w", found, List.of("a"));
        store.receive("w", checked, active("a", 1));
        store.verify("w", checked, RumourDraw.shortId("a"));
        store.receive("w", erased, active("a", 1));
        store.verify("w", erased, RumourDraw.shortId("a"));
        store.hideMemory("w", erased, "a");
        store.receive("w", carrying, active("a", 1));
        PlayerRumours.Active copy = PlayerRumours.sharedCopy(active("a", 1), "Matt");
        check(store.receive("w", found, copy) == PlayerRumours.Refusal.ALREADY_VERIFIED, "a place come across is refused");
        check(store.receive("w", checked, copy) == PlayerRumours.Refusal.ALREADY_VERIFIED, "a checked place is refused");
        check(store.receive("w", erased, copy) == PlayerRumours.Refusal.ALREADY_VERIFIED, "an erased memory is refused");
        check(store.receive("w", carrying, copy) == PlayerRumours.Refusal.ALREADY_ACTIVE, "a carried rumour is refused");
        check(store.view("w", found).active().isEmpty(), "nothing was given");
        check(store.receive("w", stranger, copy) == null, "a player who does not know it receives it");
    }

    private static void discoveryThrottle() {
        java.util.Map<UUID, Long> next = new java.util.HashMap<>();
        UUID p = UUID.randomUUID();
        check(RumourWatch.due(next, p, 100, 50), "first time is due");
        check(!RumourWatch.due(next, p, 120, 50), "not before the delay");
        check(RumourWatch.due(next, p, 151, 50), "due again after the delay");
        for (int i = 0; i < RumourWatch.MAX_TRACKED + 5; i++) {
            RumourWatch.due(next, UUID.randomUUID(), 0, 50);
        }
        check(next.size() <= RumourWatch.MAX_TRACKED, "bounded");
    }

    // ---- on the spot, the client of the day, the texts ----

    private static void reachedWithinThirtyTwoBlocks() {
        PlayerRumours.Active precise = new PlayerRumours.Active("a", "p", "skeleton_outpost", null, 100, 70, 200, true, 100, 200, "Ada", 1, null);
        check(RumourDraw.reached(132, 200, precise), "32 blocks away is on the spot");
        check(RumourDraw.reached(100, 168, precise), "32 blocks away on the other axis");
        check(!RumourDraw.reached(132.5, 200, precise), "more than 32 blocks is not");
        check(RumourDraw.reached(122, 222, precise), "diagonal 31.1 blocks");
        check(!RumourDraw.reached(123, 223, precise), "diagonal 32.5 blocks");
        PlayerRumours.Active zone = new PlayerRumours.Active("b", "q", "skeleton_outpost", null, 100, 70, 200, false, 160, 240, "Ada", 1, null);
        check(!RumourDraw.reached(160, 240, zone), "the centre of the zone alone does not check the rumour");
        check(RumourDraw.reached(100, 200, zone), "the real place does, whatever the zone");
    }

    private static ResidentSpec seats(String placeId, String role, ResidentSpec.Kind kind, long seed, int count) {
        List<ResidentSpec.Point> points = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            points.add(new ResidentSpec.Point(i, 70, 5, 0f));
        }
        return new ResidentSpec(placeId, role, kind, points, null, seed);
    }

    private static List<ResidentSpec> tavern(String village, int index, long seed) {
        String base = village + ":" + index + ":";
        return List.of(
                new ResidentSpec(base + "barkeeper", VillageResidents.BARKEEPER_ROLE, ResidentSpec.Kind.STANDING, List.of(new ResidentSpec.Point(0, 70, 0, 0f)), "tavern", seed),
                new ResidentSpec(base + "pilot", VillageResidents.PILOT_ROLE, ResidentSpec.Kind.PILOT, List.of(new ResidentSpec.Point(3, 70, 3, 0f)), null, seed),
                seats(base + "patron_bar", VillageResidents.PATRON_ROLE, ResidentSpec.Kind.PATRONS, seed, 4),
                seats(base + "patron", VillageResidents.PATRON_ROLE, ResidentSpec.Kind.PATRONS, seed, 6),
                seats(base + "guest", VillageResidents.PATRON_ROLE, ResidentSpec.Kind.GUESTS, seed, 3),
                seats(base + "owner", VillageResidents.PATRON_ROLE, ResidentSpec.Kind.OWNER, seed, 3));
    }

    private static void clientOfTheDayIsAClientSeat() {
        List<ResidentSpec> specs = new ArrayList<>(tavern("v1", 2, 555L));
        specs.addAll(tavern("v1", 3, 777L));
        Set<String> clients = new java.util.HashSet<>();
        for (long day = 0; day < 40; day++) {
            for (int building : new int[]{2, 3}) {
                String id = "v1:" + building;
                String key = TavernClients.dailyClientKey(specs, id, day, k -> true);
                check(key != null, "a tavern with seats has a client every day");
                check(key.equals(TavernClients.dailyClientKey(specs, id, day, k -> true)), "same client the same day");
                check(key.startsWith(id + ":patron"), "the client sits on a client seat of his own building: " + key);
                ResidentSpec seat = TavernClients.specOfKey(specs, key);
                check(seat != null && TavernClients.isClientSpec(seat), "never the pilot, a guest or an owner");
                boolean taken = false;
                for (ResidentPlan.Wanted w : ResidentPlan.wanted(seat, day, null)) {
                    taken |= w.key().equals(key);
                }
                check(taken, "the seat is taken that day");
                clients.add(key);
            }
        }
        check(clients.size() > 4, "the client changes from day to day: " + clients.size());
        check(TavernClients.dailyClientKey(specs, "v1:9", 1, k -> true) == null, "no seat, no client");
        check(TavernClients.dailyClientKey(List.of(), "v1:2", 1, k -> true) == null, "no spec, no client");
    }

    private static void clientOfTheDayNeedsAResident() {
        List<ResidentSpec> specs = new ArrayList<>(tavern("v1", 2, 555L));
        for (long day = 0; day < 40; day++) {
            Set<String> wanted = new java.util.TreeSet<>();
            for (ResidentSpec spec : specs) {
                if (TavernClients.isClientSpec(spec)) {
                    for (ResidentPlan.Wanted w : ResidentPlan.wanted(spec, day, null)) {
                        wanted.add(w.key());
                    }
                }
            }
            check(TavernClients.dailyClientKey(specs, "v1:2", day, k -> false) == null, "no resident registered, no client");
            // only some seats have a resident: the client is always one of them, and the same one however many others exist
            Set<String> present = new java.util.HashSet<>();
            int n = 0;
            for (String key : wanted) {
                if (n++ % 3 == 0) {
                    present.add(key);
                }
            }
            String key = TavernClients.dailyClientKey(specs, "v1:2", day, present::contains);
            check(key != null && present.contains(key), "the client is a seat with a resident: " + key);
            check(key.equals(TavernClients.dailyClientKey(specs, "v1:2", day, present::contains)), "stable for the same residents");
            Set<String> one = Set.of(wanted.iterator().next());
            check(one.contains(TavernClients.dailyClientKey(specs, "v1:2", day, one::contains)), "a single resident is the client");
            Map<String, String> names = VillageResidents.distinctNames(specs, day, Set.of(), present::contains);
            check(names.get(key) != null, "the name goes to the same seat as the client: " + key);
            for (String other : wanted) {
                check(!other.equals(key) || names.get(other) != null, "named");
                check(other.equals(key) || names.get(other) == null || !other.contains(":patron"), "no other client is named: " + other);
            }
        }
    }

    private static void barkeeperNamesTheFloor() {
        check(TavernClients.floorOf(120, 120) == TavernClients.Floor.SAME, "same height");
        check(TavernClients.floorOf(122, 120) == TavernClients.Floor.SAME && TavernClients.floorOf(118, 120) == TavernClients.Floor.SAME, "under three blocks is the same floor");
        check(TavernClients.floorOf(123, 120) == TavernClients.Floor.UPSTAIRS && TavernClients.floorOf(125, 120) == TavernClients.Floor.UPSTAIRS, "three blocks or more up");
        check(TavernClients.floorOf(117, 120) == TavernClients.Floor.DOWNSTAIRS, "three blocks or more down");
        check(TavernClients.spotKey(true, TavernClients.Floor.SAME).equals("rumour.spot.bar"), "bar");
        check(TavernClients.spotKey(false, TavernClients.Floor.SAME).equals("rumour.spot.table"), "table");
        check(TavernClients.spotKey(false, TavernClients.Floor.UPSTAIRS).equals("rumour.spot.upstairs")
                && TavernClients.spotKey(true, TavernClients.Floor.UPSTAIRS).equals("rumour.spot.upstairs"), "upstairs whatever the seat");
        check(TavernClients.spotKey(false, TavernClients.Floor.DOWNSTAIRS).equals("rumour.spot.downstairs")
                && TavernClients.spotKey(true, TavernClients.Floor.DOWNSTAIRS).equals("rumour.spot.downstairs"), "downstairs whatever the seat");
        Map<String, VillageResidents.Gossip> gossip = new java.util.HashMap<>();
        gossip.put("a", new VillageResidents.Gossip(5, "a:1", "X", PilotLook.Gender.MALE, TavernClients.Floor.SAME, 0L));
        gossip.put("b", new VillageResidents.Gossip(5, "b:1", "Y", PilotLook.Gender.MALE, TavernClients.Floor.SAME, 0L));
        gossip.put("c", new VillageResidents.Gossip(5, "c:1", "Z", PilotLook.Gender.MALE, TavernClients.Floor.SAME, 0L));
        Map<String, Long> revealed = new java.util.HashMap<>();
        revealed.put("a", 5L);
        revealed.put("b", 4L);
        VillageResidents.keepRevealedClients(gossip, revealed);
        check(gossip.keySet().equals(Set.of("a")), "declaring again keeps only the client named today: " + gossip.keySet());
        List<ResidentSpec> specs = tavern("v1", 2, 555L);
        ResidentSpec.Point p = TavernClients.seatPoint(specs, "v1:2:patron:0", 0);
        check(p == null || TavernClients.specOfKey(specs, "v1:2:patron:0") != null, "the point of a seat comes from its own spec");
        check(TavernClients.seatPoint(specs, "v1:2:nothing:0", 0) == null, "no spec, no point");
    }

    private static void clientOfTheDayIsNamedApart() {
        for (long seed = 1; seed < 60; seed++) {
            List<ResidentSpec> specs = new ArrayList<>(tavern("v" + seed, 1, seed));
            specs.addAll(tavern("v" + seed, 2, seed * 31 + 7));
            for (long day = 0; day < 5; day++) {
                Map<String, String> names = VillageResidents.distinctNames(specs, day);
                String k1 = TavernClients.dailyClientKey(specs, "v" + seed + ":1", day, k -> true);
                String k2 = TavernClients.dailyClientKey(specs, "v" + seed + ":2", day, k -> true);
                check(names.get(k1) != null && names.get(k2) != null, "the clients of the day have a first name");
                check(new java.util.HashSet<>(names.values()).size() == names.size(), "no first name twice in the settlement, clients included");
                Map<String, String> without = VillageResidents.distinctNames(tavernWithoutClients(specs), day);
                for (Map.Entry<String, String> e : without.entrySet()) {
                    check(e.getValue().equals(names.get(e.getKey())), "a client never pushes a lasting name or the pilot aside");
                }
                for (String key : names.keySet()) {
                    check(!key.contains(":patron") || key.equals(k1) || key.equals(k2), "only the client of the day is named: " + key);
                }
                PilotLook.Gender g1 = VillageResidents.genderOf(TavernClients.specOfKey(specs, k1), VillageResidents.lookSeed(TavernClients.specOfKey(specs, k1), k1, day));
                check(PilotLook.names(g1).contains(names.get(k1)), "the client takes a name of the gender of his look");
            }
        }
    }

    private static List<ResidentSpec> tavernWithoutClients(List<ResidentSpec> specs) {
        List<ResidentSpec> out = new ArrayList<>();
        for (ResidentSpec spec : specs) {
            if (!TavernClients.isClientSpec(spec)) {
                out.add(spec);
            }
        }
        return out;
    }

    private static void tavernHelpers() {
        check(TavernClients.tavernId("v:3:patron_bar").equals("v:3"), "tavern id of the bar seats");
        check(TavernClients.tavernId("v:3:barkeeper").equals("v:3"), "tavern id of the barkeeper");
        check(TavernClients.seatAtBar("v:3:patron_bar:2"), "a stool is at the bar");
        check(!TavernClients.seatAtBar("v:3:patron:2"), "another seat is at a table");
        check(TavernRumours.isMug("Orbis_Village_Mug_Cider") && TavernRumours.isMug("Orbis_Village_Mug_Beer_Blonde"), "tankards");
        check(!TavernRumours.isMug("Orbis_Village_Bread") && !TavernRumours.isMug((String) null) && !TavernRumours.isMug(""), "anything else is not a tankard");
        check(RumourTexts.kind("skeleton_outpost").equals("skeleton_outpost") && RumourTexts.kind("outpost").equals("place")
                && RumourTexts.kind("station").equals("place") && RumourTexts.kind("faction_camp").equals("place") && RumourTexts.kind("dragon_lair").equals("place") && RumourTexts.kind(null).equals("place"),
                "an unknown kind reads as a place");
        for (String kind : RumourDraw.DEFAULT_WEIGHTS.keySet()) {
            check(RumourTexts.KINDS.contains(kind), "every kind of place has texts: " + kind);
        }
    }

    /** Every key of a rumour text used by the code exists in both languages: the generated ones and every literal of the sources. */
    private static void rumourTextKeysExistInBothLanguages() throws Exception {
        Set<String> chat = new java.util.TreeSet<>(RumourTexts.generatedKeys());
        for (boolean atBar : new boolean[]{true, false}) {
            for (TavernClients.Floor floor : TavernClients.Floor.values()) {
                chat.add(TavernClients.spotKey(atBar, floor));
            }
        }
        Set<String> other = new java.util.TreeSet<>(List.of("orbis_horizon.map.menu.shareRumour", "orbis_horizon.map.menu.forgetRumour"));
        // every complete literal key (not the start of a key built by concatenation), as a chat text unless it is the argument of Texts.cmd
        java.util.regex.Pattern t = java.util.regex.Pattern.compile("\"((?:rumour\\.|village\\.shop\\.news|village\\.resident\\.gossip)[A-Za-z0-9_.]*)\"(?!\\s*\\+)");
        java.util.regex.Pattern c = java.util.regex.Pattern.compile("Texts\\.cmd\\(\"(rumour\\.[A-Za-z0-9_.]*)\"\\)");
        try (java.util.stream.Stream<Path> files = Files.walk(Path.of("plugin/src/main/java"))) {
            for (Path file : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String text = Files.readString(file);
                Set<String> commands = new java.util.HashSet<>();
                java.util.regex.Matcher m = c.matcher(text);
                while (m.find()) {
                    commands.add(m.group(1));
                    other.add("orbis_horizon.commands." + m.group(1));
                }
                m = t.matcher(text);
                while (m.find()) {
                    if (!commands.contains(m.group(1))) {
                        chat.add(m.group(1));
                    }
                }
            }
        }
        check(chat.contains("rumour.patron.favourite") && chat.contains("rumour.barkeeper.full") && chat.contains("rumour.verified"),
                "the sources were read");
        check(other.contains("orbis_horizon.commands.rumour.share.desc"), "the command texts were read");
        for (String key : JournalRumours.loreKeys()) {
            other.add("orbis_horizon.ui." + key);
        }
        for (String kind : RumourTexts.KINDS) {
            other.add("orbis_horizon.ui.journal.rumours.kind." + kind);
            other.add("orbis_horizon.ui.journal.rumours.titleNamed." + kind);
        }
        for (String key : List.of("entry", "title", "memories", "noneActive", "noneVerified", "status.precise", "status.zone",
                "coords", "toldBy", "sharedBy")) {
            other.add("orbis_horizon.ui.journal.rumours." + key);
        }
        for (String lang : new String[]{"en-US", "fr-FR"}) {
            Set<String> defined = new java.util.HashSet<>();
            for (String line : Files.readAllLines(Path.of("Server/Languages/" + lang + "/server.lang"))) {
                int eq = line.indexOf(" = ");
                if (eq > 0 && !line.startsWith("#")) {
                    check(!line.substring(eq + 3).isBlank(), lang + " has an empty text for " + line.substring(0, eq));
                    defined.add(line.substring(0, eq));
                }
            }
            for (String key : chat) {
                check(defined.contains("orbis_horizon.chat." + key), lang + " lacks the key " + key);
            }
            for (String key : other) {
                check(defined.contains(key), lang + " lacks the key " + key);
            }
        }
    }

    private static PlayerRumours.Verified memory(String placeId, long day) {
        return new PlayerRumours.Verified(placeId, "skeleton_outpost", null, 1, 70, 2, "Ada", null, day);
    }

    private static void journalMemoriesAreNewestFirst() {
        List<PlayerRumours.Verified> out = JournalRumours.memories(List.of(memory("a", 3), memory("b", 9), memory("c", 3), memory("d", 5)));
        check(out.stream().map(PlayerRumours.Verified::placeId).toList().equals(List.of("b", "d", "c", "a")),
                "most recent day first, the last confirmed first within a day");
        check(JournalRumours.memories(List.of()).isEmpty(), "nothing gives nothing");
    }

    private static void journalLoreKeys() {
        check(JournalRumours.loreKey("witch", "x").equals("journal.rumours.lore.witch." + RumourDraw.loreVariant("x")), "kind and variant of the place");
        check(JournalRumours.loreKey("witch", "x").equals(JournalRumours.loreKey("witch", "x")), "stable for a place");
        check(JournalRumours.loreKey("volcano", "x").startsWith("journal.rumours.lore.place."), "an unknown kind reads as a place");
        check(JournalRumours.loreKey("hunting_camp", "x").startsWith("journal.rumours.lore.place."), "a retired kind reads as a place");
        check(JournalRumours.loreKey(null, null).startsWith("journal.rumours.lore.place."), "no kind, no id");
        check(JournalRumours.loreKeys().size() == RumourTexts.KINDS.size() * 3, "three versions of every kind");
        for (int i = 0; i < 200; i++) {
            check(JournalRumours.loreKeys().contains(JournalRumours.loreKey("temple", "place:" + i)), "every drawn key exists");
        }
    }

    private static void journalSourceAndLimit() {
        check(JournalRumours.source("Ada", "Matt").equals("Matt"), "the sharing player comes first");
        check(JournalRumours.source("Ada", null).equals("Ada") && JournalRumours.source("Ada", " ").equals("Ada"), "the client otherwise");
        check(JournalRumours.source(null, null).equals("?"), "nobody known");
        List<PlayerRumours.Verified> many = new ArrayList<>();
        for (int i = 0; i < JournalRumours.MAX_MEMORIES_SHOWN + 20; i++) {
            many.add(memory("p" + i, i));
        }
        List<PlayerRumours.Verified> out = JournalRumours.memories(many);
        check(out.size() == JournalRumours.MAX_MEMORIES_SHOWN && out.get(0).day() == JournalRumours.MAX_MEMORIES_SHOWN + 19, "the list is cut, newest kept");
    }
}
