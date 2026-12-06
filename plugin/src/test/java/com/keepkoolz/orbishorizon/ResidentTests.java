package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.OrbisHorizonApi;
import com.keepkoolz.orbishorizon.api.ResidentSpec;
import com.keepkoolz.orbishorizon.api.Residents;

import com.hypixel.hytale.builtin.adventure.shop.barter.BarterItemStack;
import com.hypixel.hytale.builtin.adventure.shop.barter.BarterShopAsset;
import com.hypixel.hytale.builtin.adventure.shop.barter.BarterTrade;
import com.hypixel.hytale.builtin.adventure.shop.barter.FixedTradeSlot;
import com.hypixel.hytale.builtin.adventure.shop.barter.PoolTradeSlot;
import com.hypixel.hytale.builtin.adventure.shop.barter.RefreshInterval;
import com.hypixel.hytale.builtin.adventure.shop.barter.TradeSlot;
import com.hypixel.hytale.builtin.adventure.shop.barter.WeightedTrade;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** API of the residents of generated settlements: the service of the Services record and the spec of one resident. */
final class ResidentTests {
    private ResidentTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        T[] tests = {ResidentTests::oldServicesConstructorsGiveResidents, ResidentTests::specCopiesPoints,
                ResidentTests::dayChangesAtSix, ResidentTests::drawStableAcrossCalls, ResidentTests::patronsBounds,
                ResidentTests::pilotOneDayInThree, ResidentTests::peddlerPresentOneDayInThree, ResidentTests::peddlerWantedOnItsDays,
                ResidentTests::registryRoundTrip, ResidentTests::registrySkipsMalformed,
                ResidentTests::forgottenPlacesKeptUntilCleared,
                ResidentTests::wantedByKind, ResidentTests::duplicatePlanKeepsOne, ResidentTests::waiterRoute,
                ResidentTests::nearFilter, ResidentTests::barPatronsFaceTheBar, ResidentTests::patronsHaveNoName, ResidentTests::pilotOutfitsExistInTheGame, ResidentTests::genderGivesTheHaircutAColour, ResidentTests::pilotHiringFlag,
                ResidentTests::lineIndexRange, ResidentTests::langHasResidentKeys, ResidentTests::pilotReservation,
                ResidentTests::restockMatchesGame, ResidentTests::resolveStableForSeed, ResidentTests::shopRefusesWhenEmpty,
                ResidentTests::shopRestocksInTheMorning, ResidentTests::affordableCounts, ResidentTests::shopStorePerBuilding,
                ResidentTests::shopForgetsSettlement, ResidentTests::shopStoreSkipsMalformed, ResidentTests::langHasShopKeys,
                ResidentTests::hireEligibility, ResidentTests::hireRecheckRefusesChangedVehicle, ResidentTests::payKeepsContractPrice,
                ResidentTests::langHasPilotHireKeys, ResidentTests::hireCrewRecordWithoutUuid, ResidentTests::hireRefundDecision,
                ResidentTests::masterHireFollowsFlag, ResidentTests::langHasHireInTaverns,
                ResidentTests::pilotNameFollowsTheDay, ResidentTests::hireRefusesAbsentPilot, ResidentTests::registryKeepsUnreadableCopy,
                ResidentTests::shopStoreKeepsUnreadableCopy, ResidentTests::restockWhenTimeWentBack, ResidentTests::stockStartsAgainWhenThePlaceChangesShop, ResidentTests::forgottenGivenUpAfterTenMinutes,
                ResidentTests::guestsBounds, ResidentTests::barkeeperCycle, ResidentTests::barkeeperHomeMovesForward,
                ResidentTests::retainPlacesForgetsTheOthers, ResidentTests::guestsWanted,
                ResidentTests::lookSeedsDiffer, ResidentTests::hairColoursMatch, ResidentTests::namesFollowGender, ResidentTests::gazeHold, ResidentTests::holdStale, ResidentTests::seatedStateFollowsThePose,
                ResidentTests::protectsNeighboursOfTheSameRole, ResidentTests::incompleteDeclarationPrunesNothing,
                ResidentTests::trapperShop, ResidentTests::trapperOutfitAndRound,
                ResidentTests::farmerOutfitExistsInAssets, ResidentTests::farmerShopItemsExist, ResidentTests::farmerSeedPrices, ResidentTests::buybackRestocksTheSale, ResidentTests::farmerLanguageKeys,
                ResidentTests::witchOutfitExistsInAssets, ResidentTests::witchShopItemsExist, ResidentTests::shopRowShowsTheSecondPriceItem, ResidentTests::witchLanguageKeys,
                ResidentTests::witchIsAlwaysFemale, ResidentTests::witchHaircutIsWitch,
                ResidentTests::animalReturnsAfterOneGameDay, ResidentTests::animalWantedEveryDay, ResidentTests::registryKeepsDeathTimes,
                ResidentTests::registryWithoutDeathTimesStillReads, ResidentTests::replacedAnimalUuidIsForgotten,
                ResidentTests::animalPlacesNeverRemoveForeignAnimals, ResidentTests::animalPlacesAreKept,
                ResidentTests::animalCountedDeadAfterAnAbsence, ResidentTests::poultryWindowBounds, ResidentTests::coopRoles, ResidentTests::animalStepDecisions, ResidentTests::tamedAnimalLeavesItsPlace, ResidentTests::tamedAnimalIsNeverForgotten,
                ResidentTests::homeHoursStayInTheirWindows, ResidentTests::ownerIsInOnePlaceAtATime, ResidentTests::ownerWithoutDayPlaceStaysHome,
                ResidentTests::departedOwnerIsGone, ResidentTests::ownerSignNamesNoDepartedOwner, ResidentTests::ownerTexts, ResidentTests::namesDifferInASettlement,
                ResidentTests::peddlerOutfitAndShop, ResidentTests::peddlerShopItemsExist, ResidentTests::peddlerLanguageKeys, ResidentTests::peddlerRoleShipped};
        String[] names = {"oldServicesConstructorsGiveResidents", "specCopiesPoints",
                "dayChangesAtSix", "drawStableAcrossCalls", "patronsBounds", "pilotOneDayInThree", "peddlerPresentOneDayInThree", "peddlerWantedOnItsDays",
                "registryRoundTrip", "registrySkipsMalformed", "forgottenPlacesKeptUntilCleared",
                "wantedByKind", "duplicatePlanKeepsOne", "waiterRoute", "nearFilter", "barPatronsFaceTheBar", "patronsHaveNoName", "pilotOutfitsExistInTheGame", "genderGivesTheHaircutAColour", "pilotHiringFlag",
                "lineIndexRange", "langHasResidentKeys", "pilotReservation",
                "restockMatchesGame", "resolveStableForSeed", "shopRefusesWhenEmpty", "shopRestocksInTheMorning", "affordableCounts",
                "shopStorePerBuilding", "shopForgetsSettlement", "shopStoreSkipsMalformed", "langHasShopKeys",
                "hireEligibility", "hireRecheckRefusesChangedVehicle", "payKeepsContractPrice", "langHasPilotHireKeys", "hireCrewRecordWithoutUuid", "hireRefundDecision",
                "masterHireFollowsFlag", "langHasHireInTaverns",
                "pilotNameFollowsTheDay", "hireRefusesAbsentPilot", "registryKeepsUnreadableCopy", "shopStoreKeepsUnreadableCopy",
                "restockWhenTimeWentBack", "stockStartsAgainWhenThePlaceChangesShop", "forgottenGivenUpAfterTenMinutes",
                "guestsBounds", "barkeeperCycle", "barkeeperHomeMovesForward", "retainPlacesForgetsTheOthers", "guestsWanted",
                "lookSeedsDiffer", "hairColoursMatch", "namesFollowGender", "gazeHold", "holdStale", "seatedStateFollowsThePose",
                "protectsNeighboursOfTheSameRole", "incompleteDeclarationPrunesNothing", "trapperShop", "trapperOutfitAndRound",
                "farmerOutfitExistsInAssets", "farmerShopItemsExist", "farmerSeedPrices", "buybackRestocksTheSale", "farmerLanguageKeys",
                "witchOutfitExistsInAssets", "witchShopItemsExist", "shopRowShowsTheSecondPriceItem", "witchLanguageKeys", "witchIsAlwaysFemale", "witchHaircutIsWitch",
                "animalReturnsAfterOneGameDay", "animalWantedEveryDay", "registryKeepsDeathTimes", "registryWithoutDeathTimesStillReads",
                "replacedAnimalUuidIsForgotten", "animalPlacesNeverRemoveForeignAnimals", "animalPlacesAreKept",
                "animalCountedDeadAfterAnAbsence", "poultryWindowBounds", "coopRoles", "animalStepDecisions", "tamedAnimalLeavesItsPlace", "tamedAnimalIsNeverForgotten",
                "homeHoursStayInTheirWindows", "ownerIsInOnePlaceAtATime", "ownerWithoutDayPlaceStaysHome", "departedOwnerIsGone", "ownerSignNamesNoDepartedOwner", "ownerTexts", "namesDifferInASettlement",
                "peddlerOutfitAndShop", "peddlerShopItemsExist", "peddlerLanguageKeys", "peddlerRoleShipped"};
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

    private static ResidentSpec animal(String role, String placeId) {
        return new ResidentSpec(placeId, role, ResidentSpec.Kind.ANIMAL, List.of(new ResidentSpec.Point(4, 64, 5, 90f)), null, 5L);
    }

    private static void animalReturnsAfterOneGameDay() {
        check(ResidentPlan.animalMayReturn(null, 0), "never died");
        check(!ResidentPlan.animalMayReturn(1000L, 1000 + 86_399), "one second short");
        check(ResidentPlan.animalMayReturn(1000L, 1000 + 86_400), "a full day");
        check(ResidentPlan.animalMayReturn(5000L, 1000), "clock behind the death time");
    }

    private static void animalWantedEveryDay() {
        ResidentSpec spec = animal("Cow", "village:1:2:0:animal:0");
        for (long day = 0; day < 20; day++) {
            List<ResidentPlan.Wanted> w = ResidentPlan.wanted(spec, day, null);
            check(w.size() == 1, "one place on day " + day);
            check(!w.get(0).seated() && "Cow".equals(w.get(0).role()), "standing cow");
        }
    }

    private static void animalPlacesAreKept() {
        ResidentSpec spec = new ResidentSpec("village:1:2:0:animal:0", "Sheep", ResidentSpec.Kind.ANIMAL, List.of(new ResidentSpec.Point(4, 64, 5, 0f)), null, 5L);
        check(VillageResidents.retainedKeys(List.of(spec), true).contains("village:1:2:0:animal:0"), "animal place kept while the settlement exists");
        UUID id = UUID.randomUUID();
        check(VillageResidents.protectedUuids(List.of(spec), "Sheep", "other", k -> id).contains(id), "animal uuid protected");
    }

    private static void registryKeepsDeathTimes() throws Exception {
        Path dir = tempDir();
        ResidentsRegistry.init(dir);
        UUID old = UUID.randomUUID();
        ResidentsRegistry.setUuid("w", "village:1:2:0:animal:0", old);
        ResidentsRegistry.markDead("w", "village:1:2:0:animal:0", old, 4242L);
        ResidentsRegistry.flush();
        ResidentsRegistry.init(dir);
        check(Long.valueOf(4242L).equals(ResidentsRegistry.diedAt("w", "village:1:2:0:animal:0")), "death time");
        check(ResidentsRegistry.uuid("w", "village:1:2:0:animal:0") == null, "uuid of a dead animal");
        check(ResidentsRegistry.forgotten("w").contains(old), "old uuid forgotten");
        ResidentsRegistry.setUuid("w", "village:1:2:0:animal:0", null);
        check(ResidentsRegistry.diedAt("w", "village:1:2:0:animal:0") != null, "death time survives an empty uuid");
        ResidentsRegistry.clearDeath("w", "village:1:2:0:animal:0");
        check(ResidentsRegistry.diedAt("w", "village:1:2:0:animal:0") == null, "death time cleared");
    }

    private static void registryWithoutDeathTimesStillReads() throws Exception {
        Path dir = tempDir();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Files.writeString(dir.resolve("residents.json"), "{\"worlds\":{\"w\":{\"places\":{\"p:1\":{\"uuid\":\"" + a + "\"},\"p:2\":{\"uuid\":\"" + b + "\",\"hiredDay\":3}},\"forgotten\":[]}}}");
        ResidentsRegistry.init(dir);
        check(a.equals(ResidentsRegistry.uuid("w", "p:1")) && b.equals(ResidentsRegistry.uuid("w", "p:2")), "places read");
        check(ResidentsRegistry.diedAt("w", "p:1") == null, "no death time");
    }

    private static void replacedAnimalUuidIsForgotten() throws Exception {
        ResidentsRegistry.init(tempDir());
        UUID old = UUID.randomUUID();
        ResidentsRegistry.setUuid("w", "a:0", old);
        ResidentsRegistry.markDead("w", "a:0", old, 10L);
        check(ResidentsRegistry.forgotten("w").equals(Set.of(old)), "forgotten after death");
    }

    private static void poultryWindowBounds() {
        check(!ResidentPlan.poultryOut(7), "hour 7 is before the window");
        check(ResidentPlan.poultryOut(8), "hour 8 opens the window");
        check(ResidentPlan.poultryOut(16), "hour 16 is inside");
        check(!ResidentPlan.poultryOut(17), "hour 17 closes the window");
        check(!ResidentPlan.poultryOut(0) && !ResidentPlan.poultryOut(23), "night is outside");
    }

    private static void coopRoles() {
        check(ResidentPlan.coopRole("Chicken"), "hen");
        check(ResidentPlan.coopRole("Chicken_Chick"), "chick");
        check(!ResidentPlan.coopRole("Cow") && !ResidentPlan.coopRole("Sheep") && !ResidentPlan.coopRole("Calf"), "other animals");
        check(!ResidentPlan.coopRole("Chicken_Desert") && !ResidentPlan.coopRole(null), "other roles");
    }

    private static void animalStepDecisions() {
        long day = ResidentPlan.ANIMAL_RETURN_SECONDS;
        // Registered, no entity.
        check(ResidentPlan.animalStep(true, true, false, true, null, 0) == ResidentPlan.AnimalStep.CLEAR, "hen at night is presumed in the coop");
        check(ResidentPlan.animalStep(true, true, true, false, null, 0) == ResidentPlan.AnimalStep.WAIT, "hen by day waits");
        check(ResidentPlan.animalStep(true, true, true, true, null, 0) == ResidentPlan.AnimalStep.ADOPT_OR_DIE, "hen by day looks first");
        check(ResidentPlan.animalStep(true, false, false, false, null, 0) == ResidentPlan.AnimalStep.WAIT, "cow waits at night");
        check(ResidentPlan.animalStep(true, false, false, true, null, 0) == ResidentPlan.AnimalStep.DIE, "cow dies at night as before");
        check(ResidentPlan.animalStep(true, false, true, true, null, 0) == ResidentPlan.AnimalStep.DIE, "cow dies by day without search");
        // No UUID.
        check(ResidentPlan.animalStep(false, true, false, false, null, 0) == ResidentPlan.AnimalStep.SPAWN, "first creation at night is immediate");
        check(ResidentPlan.animalStep(false, false, false, false, null, 0) == ResidentPlan.AnimalStep.SPAWN, "first creation of a cow");
        check(ResidentPlan.animalStep(false, true, true, true, 100L, 100L + day - 1) == ResidentPlan.AnimalStep.CLEAR, "not yet a day");
        check(ResidentPlan.animalStep(false, true, false, true, 100L, 100L + day) == ResidentPlan.AnimalStep.CLEAR, "hen does not return at night");
        check(ResidentPlan.animalStep(false, true, true, false, 100L, 100L + day) == ResidentPlan.AnimalStep.WAIT, "hen waits by day");
        check(ResidentPlan.animalStep(false, true, true, true, 100L, 100L + day) == ResidentPlan.AnimalStep.ADOPT_OR_SPAWN, "hen looks then spawns");
        check(ResidentPlan.animalStep(false, false, false, false, 100L, 100L + day) == ResidentPlan.AnimalStep.SPAWN, "cow returns at once, whatever the hour");
        check(ResidentPlan.adoptsOrphans(animal("Chicken", "a:0")) == false, "no generic adoption of a hen");
        check(ResidentPlan.removesDuplicates(animal("Chicken", "a:0")) == false, "no duplicate removal of a hen");
    }

    private static void animalCountedDeadAfterAnAbsence() {
        check(!ResidentPlan.animalGone(null, 1_000_000L), "seen at the last examination");
        check(!ResidentPlan.animalGone(1_000L, 1_000L), "missing since now");
        check(!ResidentPlan.animalGone(1_000L, 1_000L + ResidentPlan.ANIMAL_ABSENCE_MS - 1), "one millisecond short");
        check(ResidentPlan.animalGone(1_000L, 1_000L + ResidentPlan.ANIMAL_ABSENCE_MS), "missing long enough");
        check(!ResidentPlan.animalGone(5_000L, 1_000L), "clock behind the first absence");
        check(ResidentPlan.ANIMAL_ABSENCE_MS == 30_000L, "thirty seconds");
    }

    private static void tamedAnimalLeavesItsPlace() {
        check(!ResidentPlan.animalTamed("Cow", "Cow"), "same role");
        check(ResidentPlan.animalTamed("Cow", "Tamed_Cow"), "tamed cow");
        check(ResidentPlan.animalTamed("Sheep_Lamb", "Tamed_Sheep_Lamb"), "tamed lamb");
        check(!ResidentPlan.animalTamed("Cow", null), "unknown role");
    }

    private static void tamedAnimalIsNeverForgotten() throws Exception {
        ResidentsRegistry.init(tempDir());
        UUID tamed = UUID.randomUUID();
        ResidentsRegistry.setUuid("w", "a:0", tamed);
        ResidentsRegistry.markDead("w", "a:0", null, 77L);
        check(ResidentsRegistry.forgotten("w").isEmpty(), "the tamed animal is not forgotten");
        check(ResidentsRegistry.uuid("w", "a:0") == null, "the place is free");
        check(Long.valueOf(77L).equals(ResidentsRegistry.diedAt("w", "a:0")), "the replacement waits a game day");
    }

    private static void animalPlacesNeverRemoveForeignAnimals() {
        ResidentSpec cow = animal("Cow", "village:1:2:0:animal:0");
        ResidentSpec waiter = new ResidentSpec("village:1:2:1", "Village_Waiter", ResidentSpec.Kind.STANDING, List.of(new ResidentSpec.Point(1, 2, 3, 0f)), null, 1L);
        check(!ResidentPlan.adoptsOrphans(cow) && !ResidentPlan.removesDuplicates(cow), "animals adopt and remove nothing");
        check(ResidentPlan.adoptsOrphans(waiter) && ResidentPlan.removesDuplicates(waiter), "residents still do");
    }

    private static void pilotNameFollowsTheDay() {
        ResidentSpec spec = new ResidentSpec("tavern", "Village_Pilot", ResidentSpec.Kind.PILOT, List.of(new ResidentSpec.Point(1, 2, 3, 0f)), null, 77L);
        boolean differs = false;
        for (long day = 1000; day < 1040; day++) {
            long seed = VillageResidents.lookSeed(spec, "tavern", day);
            check(seed == ResidentDraw.pilotSeed(77L, day), "look seed of the pilot on day " + day);
            if (!PilotLook.firstName(seed).equals(PilotLook.firstName(VillageResidents.lookSeed(spec, "tavern", day + 1)))) {
                differs = true;
            }
        }
        check(differs, "the name changes from one day to the next");
    }

    private static void protectsNeighboursOfTheSameRole() {
        ResidentSpec bar = new ResidentSpec("v:1:patron_bar", "Village_Patron", ResidentSpec.Kind.PATRONS,
                List.of(new ResidentSpec.Point(1, 2, 3, 0f), new ResidentSpec.Point(2, 2, 3, 0f)), null, 1L);
        ResidentSpec table = new ResidentSpec("v:1:patron", "Village_Patron", ResidentSpec.Kind.PATRONS,
                List.of(new ResidentSpec.Point(2, 2, 4, 0f)), null, 1L);
        ResidentSpec keeper = new ResidentSpec("v:1:barkeeper", "Village_Barkeeper", ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(0, 2, 3, 0f)), null, 1L);
        UUID u0 = UUID.randomUUID();
        UUID u1 = UUID.randomUUID();
        UUID t0 = UUID.randomUUID();
        UUID k = UUID.randomUUID();
        Map<String, UUID> reg = Map.of("v:1:patron_bar:0", u0, "v:1:patron_bar:1", u1, "v:1:patron:0", t0, "v:1:barkeeper", k);
        Set<UUID> p = VillageResidents.protectedUuids(List.of(bar, table, keeper), "Village_Patron", "v:1:patron_bar:0", reg::get);
        check(p.equals(Set.of(u1, t0)), "the other bar seat and the table seat are protected, not the place itself nor another role");
    }

    private static void incompleteDeclarationPrunesNothing() {
        ResidentSpec table = new ResidentSpec("v:1:patron", "Village_Patron", ResidentSpec.Kind.PATRONS,
                List.of(new ResidentSpec.Point(2, 2, 4, 0f)), null, 1L);
        check(VillageResidents.retainedKeys(List.of(table), false) == null, "no pruning when incomplete");
        check(VillageResidents.retainedKeys(List.of(table), true).equals(Set.of("v:1:patron:0")), "keys kept when complete");
        Set<String> keys = Set.of("v:1:patron:0", "v:1:waiter");
        check(!VillageResidents.staleReady("v:1:patron:0", "v:1", keys), "kept place is ready");
        check(!VillageResidents.staleReady("v:1:waiter#2", "v:1", keys), "route key of a kept place");
        check(VillageResidents.staleReady("v:1:patron:3", "v:1", keys), "removed seat");
        check(VillageResidents.staleReady("v:1:patron:3#0", "v:1", keys), "route key of a removed place");
        check(!VillageResidents.staleReady("v:2:patron:3", "v:1", keys), "other settlement untouched");
    }

    private static void lookSeedsDiffer() {
        ResidentSpec patrons = new ResidentSpec("tavern", "Village_Patron", ResidentSpec.Kind.PATRONS, List.of(new ResidentSpec.Point(1, 2, 3, 0f)), null, 77L);
        ResidentSpec bar = new ResidentSpec("tavern", "Village_Barkeeper", ResidentSpec.Kind.STANDING, List.of(new ResidentSpec.Point(1, 2, 3, 0f)), null, 77L);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int seat = 0; seat < 12; seat++) {
            check(seen.add(VillageResidents.lookSeed(patrons, "tavern:" + seat, 5000)), "seat " + seat + " has its own seed");
        }
        check(seen.add(VillageResidents.lookSeed(bar, "tavern", 5000)), "the barkeeper differs from the patrons");
        check(VillageResidents.lookSeed(bar, "tavern", 5000) == VillageResidents.lookSeed(bar, "tavern", 5001), "the barkeeper keeps its look from day to day");
        check(VillageResidents.lookSeed(patrons, "tavern:1", 5000) != VillageResidents.lookSeed(patrons, "tavern:1", 5001), "a patron changes with the day");
        check(VillageResidents.lookSeed(patrons, "tavern:1", 5000) == VillageResidents.lookSeed(patrons, "tavern:1", 5000), "stable");
        ResidentSpec pilot = new ResidentSpec("tavern", "Village_Pilot", ResidentSpec.Kind.PILOT, List.of(new ResidentSpec.Point(1, 2, 3, 0f)), null, 77L);
        check(VillageResidents.lookSeed(pilot, "tavern", 5000) == ResidentDraw.pilotSeed(77L, 5000), "the pilot keeps the seed of the day");
    }

    private static void hairColoursMatch() {
        for (long seed = 0; seed < 300; seed++) {
            com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
            skin.haircut = "Quiff.Purple.Wavy";
            skin.facialHair = "Goatee.Blue";
            skin.eyebrows = "Medium.Green";
            PilotLook.matchHairColours(skin, seed);
            String c = PilotLook.colourOf(skin.haircut);
            check(PilotLook.NATURAL_HAIR_COLOURS.contains(c), "natural haircut colour " + c);
            check(skin.haircut.equals("Quiff." + c + ".Wavy"), "variant kept " + skin.haircut);
            check(skin.facialHair.equals("Goatee." + c) && skin.eyebrows.equals("Medium." + c), "facial hair and eyebrows follow " + c);
        }
        com.hypixel.hytale.protocol.PlayerSkin kept = new com.hypixel.hytale.protocol.PlayerSkin();
        kept.haircut = "Bun.BrownDark";
        kept.facialHair = "Goatee.Red";
        kept.eyebrows = "Medium.Red";
        PilotLook.matchHairColours(kept, 3);
        check("Bun.BrownDark".equals(kept.haircut) && "Goatee.BrownDark".equals(kept.facialHair) && "Medium.BrownDark".equals(kept.eyebrows), "natural colour kept");
        com.hypixel.hytale.protocol.PlayerSkin bare = new com.hypixel.hytale.protocol.PlayerSkin();
        bare.haircut = "Bun";
        bare.facialHair = "Goatee.Red";
        PilotLook.matchHairColours(bare, 3);
        check("Bun".equals(bare.haircut) && "Goatee.Red".equals(bare.facialHair), "a haircut without colour changes nothing");
        check(PilotLook.withColour(null, "Red") == null && "Id".equals(PilotLook.withColour("Id", "Red")), "withColour on empty values");
    }

    private static void namesFollowGender() {
        check(PilotLook.FEMALE_NAMES.size() == 120 && PilotLook.MALE_NAMES.size() == 120, "120 names per gender");
        java.util.Set<String> all = new java.util.HashSet<>(PilotLook.FEMALE_NAMES);
        all.addAll(PilotLook.MALE_NAMES);
        check(all.size() == 240, "no duplicate name");
        for (long seed = 0; seed < 300; seed++) {
            long look = ResidentLook.seed(false, true, 12L, "tavern:" + (seed % 7), seed);
            List<String> names = PilotLook.gender(look) == PilotLook.Gender.FEMALE ? PilotLook.FEMALE_NAMES : PilotLook.MALE_NAMES;
            check(names.contains(PilotLook.firstName(look)), "name of the gender of the face");
            com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
            skin.face = "Face_Neutral";
            skin.haircut = "Bun.Brown";
            PilotLook.applyGender(skin, look);
            com.hypixel.hytale.protocol.PlayerSkin plain = new com.hypixel.hytale.protocol.PlayerSkin();
            plain.face = "Face_Neutral";
            plain.haircut = "Bun.Black";
            PilotLook.applyGender(plain, look, false);
            check(PilotLook.colourOf(plain.haircut).equals("Black"), "hair colour kept without the rewrite");
            List<String> faces = PilotLook.gender(look) == PilotLook.Gender.FEMALE ? PilotLook.FEMALE_FACES : PilotLook.MALE_FACES;
            check(faces.contains(skin.face), "face of the gender of the name");
        }
    }

    private static void holdStale() {
        long t = 1_000_000;
        double win = ResidentLook.WINDOW_HOLD_DISTANCE;
        double talk = ResidentLook.TALK_HOLD_DISTANCE;
        long min = ResidentLook.TALK_HOLD_MIN_MS;
        check(!ResidentLook.holdStale(0, win, 0, t, t), "a player at the merchant, just started: held");
        check(!ResidentLook.holdStale(64, win, 0, t, t + 1000), "exactly 8 blocks: still held");
        check(ResidentLook.holdStale(64.5, win, 0, t, t + 1000), "past 8 blocks, no minimum: released");
        check(!ResidentLook.holdStale(16, talk, min, t, t + min), "exactly 4 blocks after the minimum: still held");
        check(ResidentLook.holdStale(16.5, talk, min, t, t + min), "past 4 blocks after the minimum: released");
        check(!ResidentLook.holdStale(16.5, talk, min, t, t + min - 1), "past 4 blocks before the minimum: held");
        check(!ResidentLook.holdStale(10_000, talk, min, t, t + 1000), "a player who walked far at once: held for the minimum");
        check(!ResidentLook.holdStale(4, win, 0, t, t + ResidentLook.HOLD_MAX_MS - 1), "just under 5 minutes: held");
        check(ResidentLook.holdStale(4, win, 0, t, t + ResidentLook.HOLD_MAX_MS), "5 minutes: released");
        check(ResidentLook.holdStale(4, talk, min, t, t + ResidentLook.HOLD_MAX_MS), "a talk hold is capped at 5 minutes too");
        check(ResidentLook.holdStale(Double.POSITIVE_INFINITY, talk, min, t, t), "a player not found: released at once");
        check(ResidentLook.holdStale(Double.NaN, win, 0, t, t), "a distance that is not a number: released");
        check(!ResidentLook.holdTurnNeeded(0f, (float) Math.toRadians(4)), "4 degrees: no turn");
        check(ResidentLook.holdTurnNeeded(0f, (float) Math.toRadians(6)), "6 degrees: turn");
        check(!ResidentLook.holdTurnNeeded((float) Math.toRadians(179), (float) Math.toRadians(-179)), "across the wrap, 2 degrees apart: no turn");
        check(ResidentLook.holdTurnNeeded((float) Math.toRadians(170), (float) Math.toRadians(-170)), "across the wrap, 20 degrees apart: turn");
    }

    private static void seatedStateFollowsThePose() {
        check(ResidentLook.sitsDown(VillageResidents.SIT_ANIMATION), "a seated pose marks the resident as seated");
        check(!ResidentLook.sitsDown(VillageResidents.SLEEP_ANIMATION), "an owner in its bed is not marked seated");
        check(!ResidentLook.sitsDown(null), "no pose, not seated");
    }

    private static void gazeHold() {
        check(!ResidentLook.gazeHeld(null, 1000), "no gaze taken");
        long until = 1000 + ResidentLook.GAZE_HOLD_MS;
        check(ResidentLook.gazeHeld(until, 1000) && ResidentLook.gazeHeld(until, until - 1), "held for 6 s");
        check(!ResidentLook.gazeHeld(until, until), "released at the deadline");
        check(ResidentLook.holdUntil(null, 1000) == until, "a hold starts when none runs");
        check(ResidentLook.holdUntil(until, 5000) == until, "a running hold is not renewed");
        check(ResidentLook.holdUntil(until, until) == until + ResidentLook.GAZE_HOLD_MS, "a new hold starts after the end");
        check(Math.abs(ResidentLook.yawTowards(0, 0, 0, -5)) < 1e-6, "north is yaw 0");
        check(Math.abs(ResidentLook.yawTowards(0, 0, -5, 0) - Math.PI / 2) < 1e-6, "west is a quarter turn");
        check(Math.abs(ResidentLook.headYaw(0f, 0.5f) - 0.5f) < 1e-6, "small turn kept");
        check(Math.abs(ResidentLook.headYaw(0f, 3f) - ResidentLook.MAX_HEAD_TURN) < 1e-6, "head turn limited");
        check(Math.abs(ResidentLook.headYaw(3f, -3f) - (3f + (2 * Math.PI - 6f))) < 1e-5, "turn takes the short way round");
        check(ResidentLook.yawDelta(3.1f, -3.1f) < 0.1, "delta wraps around");
    }

    private static void hireRefusesAbsentPilot() {
        long seed = 91L;
        long present = -1;
        long absent = -1;
        for (long day = 2000; day < 2100 && (present < 0 || absent < 0); day++) {
            if (ResidentDraw.pilotPresent(seed, day, null)) {
                present = present < 0 ? day : present;
            } else {
                absent = absent < 0 ? day : absent;
            }
        }
        check(present >= 0 && absent >= 0, "both kinds of days found");
        check(TavernPilotHire.stillThere(seed, present, null), "present today");
        check(!TavernPilotHire.stillThere(seed, present, present), "hired today");
        check(TavernPilotHire.stillThere(seed, present, present - 1), "hired yesterday");
        check(!TavernPilotHire.stillThere(seed, absent, null), "absent today (the window opened on another day)");
    }

    private static void registryKeepsUnreadableCopy() throws Exception {
        Path dir = tempDir();
        Files.writeString(dir.resolve("residents.json"), "{ not json");
        ResidentsRegistry.init(dir);
        check(Files.readString(dir.resolve("residents.json.bad")).equals("{ not json"), "unreadable residents.json kept as .bad");
        check(ResidentsRegistry.uuid("w", "x") == null, "empty registry");
    }

    private static void shopStoreKeepsUnreadableCopy() throws Exception {
        Path dir = tempDir();
        Files.writeString(dir.resolve("village-shops.json"), "[ broken");
        VillageShopStore.init(dir);
        check(Files.readString(dir.resolve("village-shops.json.bad")).equals("[ broken"), "unreadable village-shops.json kept as .bad");
    }

    private static void restockWhenTimeWentBack() throws Exception {
        Instant now = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000)).plus(Duration.ofHours(8));
        check(!VillageShopLogic.restockDue(now.plusSeconds(3600), now, 1), "next restock ahead");
        check(VillageShopLogic.restockDue(now, now, 1), "next restock reached");
        check(!VillageShopLogic.restockDue(now.plus(Duration.ofDays(2)), now, 1), "interval and one day ahead is still normal");
        check(VillageShopLogic.restockDue(now.plus(Duration.ofDays(2)).plusSeconds(1), now, 1), "further ahead: time went back");
        check(!VillageShopLogic.restockDue(Instant.MAX, now, 0), "no interval: never");
        VillageShopStore.init(tempDir());
        BarterShopAsset asset = singleShop("Back_Shop", 10);
        VillageShopStore.State first = VillageShopStore.current("w", "village:9", asset, now);
        check(VillageShopStore.take("w", "village:9", asset, 0, 4, now), "buy 4");
        Instant back = now.minus(Duration.ofDays(30));
        check(VillageShopStore.current("w", "village:9", asset, back).stock()[0] == 10, "restocked after the time went back");
        check(first.nextRestock().isAfter(VillageShopStore.current("w", "village:9", asset, back).nextRestock()), "next restock follows the new time");
    }

    /** A place that gets another shop asset with as many rows starts its stock again, and a place that keeps its asset keeps its stock. */
    private static void stockStartsAgainWhenThePlaceChangesShop() throws Exception {
        Instant now = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000)).plus(Duration.ofHours(8));
        VillageShopStore.init(tempDir());
        BarterShopAsset first = singleShop("Shop_One", 10);
        BarterShopAsset second = singleShop("Shop_Two", 10);
        check(VillageShopStore.take("w", "farm:1", first, 0, 4, now), "buy 4");
        check(VillageShopStore.current("w", "farm:1", first, now).stock()[0] == 6, "same asset keeps the stock");
        check(VillageShopStore.current("w", "farm:1", second, now).stock()[0] == 10, "another asset starts the stock again");
    }

    private static void forgottenGivenUpAfterTenMinutes() {
        long now = 5_000_000L;
        check(!VillageResidents.forgottenGivenUp(null, now), "not looked for yet");
        check(!VillageResidents.forgottenGivenUp(now - 599_999, now), "just under ten minutes");
        check(VillageResidents.forgottenGivenUp(now - 600_000, now), "ten minutes");
        check(VillageResidents.forgottenGivenUp(now - 3_600_000, now), "an hour");
    }

    private static void lineIndexRange() {
        java.util.Random r = new java.util.Random(7);
        boolean[] seen = new boolean[6];
        for (int i = 0; i < 1000; i++) {
            int n = VillageResidentInteraction.lineIndex(r);
            check(n >= 1 && n <= 5, "line index in [1, 5]: " + n);
            seen[n] = true;
        }
        for (int n = 1; n <= 5; n++) {
            check(seen[n], "line " + n + " drawn");
        }
    }

    private static void seatOccupancyChoice() {
        List<double[]> none = List.of();
        List<double[]> mounted = List.of(new double[] {10.5, 70.2, 20.5}, new double[] {40, 70, 40});
        check(!SeatOccupancy.taken(10.5, 70.0, 20.5, none), "nobody sits: free");
        check(SeatOccupancy.taken(10.5, 70.0, 20.5, mounted), "a player on the point: taken");
        check(SeatOccupancy.taken(10.7, 70.0, 20.3, mounted), "a player within half a block: taken");
        check(!SeatOccupancy.taken(11.5, 70.0, 20.5, mounted), "the next seat of a bench is free");
        check(!SeatOccupancy.taken(10.5, 72.5, 20.5, mounted), "a player on the floor above does not take it");
        check(SeatOccupancy.choose(false, true) == SeatOccupancy.Choice.SIT && SeatOccupancy.choose(false, false) == SeatOccupancy.Choice.SIT, "free seat: sit");
        check(SeatOccupancy.choose(true, true) == SeatOccupancy.Choice.STAND_BESIDE, "taken with a free cell: stand beside");
        check(SeatOccupancy.choose(true, false) == SeatOccupancy.Choice.REMOVE, "taken without free cell: removed");
    }

    private static void lineSetFollowsThePlace() {
        check(VillageResidentInteraction.lineSet(ResidentSpec.Kind.PATRONS, "village:3:patron_bar:2", "Village_Patron").equals("patron.bar"), "stool at the bar");
        check(VillageResidentInteraction.lineSet(ResidentSpec.Kind.PATRONS, "village:3:patron_table:1", "Village_Patron").equals("patron.table"), "other seat");
        check(VillageResidentInteraction.lineSet(ResidentSpec.Kind.PATRONS, null, "Village_Patron").equals("patron.table"), "no key: table");
        check(VillageResidentInteraction.lineSet(ResidentSpec.Kind.GUESTS, "village:3:guest:0", "Village_Patron").equals("patron.room"), "inn guest");
        check(VillageResidentInteraction.lineSet(ResidentSpec.Kind.GUESTS, "village:3:patron_bar:0", "Village_Patron").equals("patron.room"), "guest first");
        check(VillageResidentInteraction.lineSet(ResidentSpec.Kind.PATRONS, "village:3:waiter", "Village_Waiter").equals("waiter"), "other role");
    }

    private static void langHasResidentKeys() throws Exception {
        List<String> keys = new ArrayList<>();
        keys.add("interactionHints.villageResident");
        for (String role : List.of("barkeeper", "waiter", "patron", "pilot", "shopkeeper", "baker", "trapper", "farmer", "witch")) {
            keys.add("chat.village.resident." + role + ".name");
            keys.add("chat.village.resident." + role + ".title");
            for (String set : "patron".equals(role) ? List.of("patron.bar", "patron.table", "patron.room") : List.of(role)) {
                for (int n = 1; n <= 5; n++) {
                    keys.add("chat.village.resident." + set + ".line" + n);
                }
            }
        }
        keys.add("chat.village.resident.pilot.busy");
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String k : keys) {
                check(text.contains("orbis_horizon." + k + " = "), lang + " has " + k);
            }
            for (String role : List.of("barkeeper", "waiter", "patron", "pilot", "shopkeeper", "baker", "trapper", "farmer", "witch")) {
                String prefix = "orbis_horizon.chat.village.resident." + role + ".name = ";
                check(text.lines().filter(l -> l.startsWith(prefix)).allMatch(l -> l.contains("{name}")), lang + " " + role + " name takes {name}");
                String titlePrefix = "orbis_horizon.chat.village.resident." + role + ".title = ";
                check(text.lines().filter(l -> l.startsWith(titlePrefix)).noneMatch(l -> l.contains("{")), lang + " " + role + " title is plain");
            }
        }
    }

    private static void pilotReservation() {
        String key = "test-place";
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        VillageResidentInteraction.releasePilot(key);
        check(VillageResidentInteraction.reservePilot("world", key, a), "first player reserves");
        check(VillageResidentInteraction.holdsPilot(key, a), "first holds");
        check(VillageResidentInteraction.reservePilot("world", key, a), "same player reserves again");
        check(!VillageResidentInteraction.reservePilot("world", key, b), "second refused");
        check(!VillageResidentInteraction.holdsPilot(key, b), "second does not hold");
        VillageResidentInteraction.releasePilot(key);
        check(VillageResidentInteraction.reservePilot("world", key, b), "second reserves after release");
        VillageResidentInteraction.releasePilot(key);
    }

    // ------------------------------------------------------------------ shops

    private static BarterItemStack stack(String id, int qty) {
        return new BarterItemStack(id, qty);
    }

    private static BarterTrade trade(String out, int outQty, String in, int price, int stock) {
        return new BarterTrade(stack(out, outQty), new BarterItemStack[] {stack(in, price)}, stock);
    }

    /**
     * The slot classes register themselves in the codec of TradeSlot while TradeSlot initialises: built before it, a subclass would
     * find its own codec still null. The game always loads TradeSlot first, so the tests do the same.
     */
    private static void initSlots() {
        check(TradeSlot.EMPTY_ARRAY.length == 0, "slot codecs loaded");
    }

    /** Two fixed trades (stock 2 and 5) and a pool of 2 among 4. */
    private static BarterShopAsset shop(String id) {
        initSlots();
        TradeSlot[] slots = {
                new FixedTradeSlot(trade("Food_Bread", 1, "Ingredient_Life_Essence", 4, 2)),
                new FixedTradeSlot(trade("Food_Cheese", 1, "Ingredient_Life_Essence", 5, 5)),
                new PoolTradeSlot(2, new WeightedTrade[] {
                        new WeightedTrade(10, stack("Food_Pie_Apple", 1), new BarterItemStack[] {stack("Ingredient_Life_Essence", 10)}, 3, 6),
                        new WeightedTrade(10, stack("Food_Pie_Meat", 1), new BarterItemStack[] {stack("Ingredient_Life_Essence", 12)}, 3, 6),
                        new WeightedTrade(10, stack("Food_Pie_Pumpkin", 1), new BarterItemStack[] {stack("Ingredient_Life_Essence", 10)}, 3, 6),
                        new WeightedTrade(10, stack("Food_Kebab_Meat", 1), new BarterItemStack[] {stack("Ingredient_Life_Essence", 8)}, 3, 6)})};
        return new BarterShopAsset(id, "unused", new RefreshInterval(1), new BarterTrade[0], slots, 6);
    }

    private static BarterShopAsset singleShop(String id, int stock) {
        initSlots();
        TradeSlot[] slots = {new FixedTradeSlot(trade("Food_Bread", 1, "Ingredient_Life_Essence", 4, stock))};
        return new BarterShopAsset(id, "unused", new RefreshInterval(1), new BarterTrade[0], slots, 6);
    }

    private static String describe(BarterTrade[] trades) {
        StringBuilder sb = new StringBuilder();
        for (BarterTrade t : trades) {
            sb.append(t.getOutput().getItemId()).append('x').append(t.getOutput().getQuantity()).append('/').append(t.getMaxStock()).append(';');
        }
        return sb.toString();
    }

    private static void restockMatchesGame() throws Exception {
        java.lang.reflect.Method m = com.hypixel.hytale.builtin.adventure.shop.barter.BarterShopState.class
                .getDeclaredMethod("calculateNextScheduledRestock", Instant.class, int.class, int.class);
        m.setAccessible(true);
        Instant zero = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR;
        int checked = 0;
        for (int days : new int[] {1, 2, 3}) {
            for (int hour : new int[] {6, 0, 23}) {
                for (long day = 1000; day < 1007; day++) {
                    for (int minutes : new int[] {0, 5 * 60 + 59, 6 * 60, 12 * 60 + 30, 23 * 60 + 59}) {
                        Instant now = zero.plus(Duration.ofDays(day)).plus(Duration.ofMinutes(minutes));
                        Instant expected = (Instant) m.invoke(null, now, days, hour);
                        check(expected.equals(VillageShopLogic.nextRestock(now, days, hour)),
                                "nextRestock day " + day + " minutes " + minutes + " days " + days + " hour " + hour);
                        checked++;
                    }
                }
            }
        }
        check(checked > 100, "instants checked");
    }

    private static void resolveStableForSeed() {
        BarterShopAsset asset = shop("Test_Shop");
        BarterTrade[] a = VillageShopLogic.resolve(asset, 42L);
        BarterTrade[] b = VillageShopLogic.resolve(asset, 42L);
        check(describe(a).equals(describe(b)), "same seed, same trades");
        check(a.length == 4, "two fixed plus pool of two: " + a.length);
        check(a[0].getOutput().getItemId().equals("Food_Bread") && a[1].getOutput().getItemId().equals("Food_Cheese"), "fixed slots first, in order");
        check(a[0].getMaxStock() == 2 && a[1].getMaxStock() == 5, "fixed stock");
        for (int i = 2; i < 4; i++) {
            check(a[i].getMaxStock() >= 3 && a[i].getMaxStock() <= 6, "pool stock in range");
        }
        check(!a[2].getOutput().getItemId().equals(a[3].getOutput().getItemId()), "pool draws without replacement");
        boolean differs = false;
        for (long seed = 0; seed < 50; seed++) {
            if (!describe(VillageShopLogic.resolve(asset, seed)).equals(describe(a))) {
                differs = true;
            }
        }
        check(differs, "another seed can differ");
        initSlots();
        TradeSlot[] big = {new PoolTradeSlot(5, new WeightedTrade[] {
                new WeightedTrade(1, stack("Food_Bread", 1), new BarterItemStack[0], 1),
                new WeightedTrade(1, stack("Food_Cheese", 1), new BarterItemStack[0], 1)})};
        BarterShopAsset small = new BarterShopAsset("Small_Pool", "unused", new RefreshInterval(1), new BarterTrade[0], big, 6);
        check(VillageShopLogic.resolve(small, 1L).length == 2, "pool larger than its content gives all of it");
    }

    private static void shopRefusesWhenEmpty() throws Exception {
        VillageShopStore.init(tempDir());
        BarterShopAsset asset = singleShop("Empty_Shop", 2);
        Instant now = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000)).plus(Duration.ofHours(8));
        check(VillageShopStore.take("w", "village:1", asset, 0, 2, now), "take 2 of 2");
        check(!VillageShopStore.take("w", "village:1", asset, 0, 1, now), "take 1 of 0 refused");
        check(VillageShopStore.current("w", "village:1", asset, now).stock()[0] == 0, "stock stays 0");
        check(!VillageShopStore.take("w", "village:1", asset, 5, 1, now), "index out of range refused");
        check(!VillageShopStore.take("w", "village:1", asset, 0, 0, now), "quantity 0 refused");
    }

    private static void shopRestocksInTheMorning() throws Exception {
        VillageShopStore.init(tempDir());
        BarterShopAsset asset = singleShop("Morning_Shop", 10);
        Instant start = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000)).plus(Duration.ofHours(8));
        VillageShopStore.State first = VillageShopStore.current("w", "village:1", asset, start);
        check(first.stock()[0] == 10, "starts at maximum");
        check(first.nextRestock().equals(VillageShopLogic.nextRestock(start, 1, 6)), "next restock at six");
        check(VillageShopStore.take("w", "village:1", asset, 0, 4, start), "buy 4");
        Instant before = first.nextRestock().minusSeconds(1);
        VillageShopStore.State kept = VillageShopStore.current("w", "village:1", asset, before);
        check(kept.stock()[0] == 6, "stock kept before the next restock");
        check(kept.seed() == first.seed(), "seed kept before the next restock");
        VillageShopStore.State restocked = VillageShopStore.current("w", "village:1", asset, first.nextRestock());
        check(restocked.stock()[0] == 10, "back at maximum at the next restock");
        check(restocked.nextRestock().isAfter(first.nextRestock()), "following restock is later");
    }

    private static void affordableCounts() {
        BarterTrade t = new BarterTrade(stack("Food_Bread", 1), new BarterItemStack[] {stack("Ingredient_Life_Essence", 8)}, 10);
        java.util.Map<String, Integer> have = java.util.Map.of("Ingredient_Life_Essence", 20);
        check(VillageShopLogic.affordable(have, t, 5, 10) == 2, "20 pays 2 at 8");
        check(VillageShopLogic.affordable(have, t, 5, 1) == 1, "stock 1 caps at 1");
        check(VillageShopLogic.affordable(java.util.Map.of("Ingredient_Life_Essence", 7), t, 5, 10) == 0, "7 pays nothing");
        check(VillageShopLogic.affordable(java.util.Map.of(), t, 5, 10) == 0, "nothing in hand");
        check(VillageShopLogic.affordable(have, t, 1, 10) == 1, "wanted caps");
        check(VillageShopLogic.affordable(have, t, 0, 10) == 0, "wanted 0");
        BarterTrade two = new BarterTrade(stack("Food_Bread", 1),
                new BarterItemStack[] {stack("Ingredient_Life_Essence", 3), stack("Ingredient_Life_Essence", 2), stack("Food_Cheese", 1)}, 10);
        check(VillageShopLogic.affordable(java.util.Map.of("Ingredient_Life_Essence", 12, "Food_Cheese", 9), two, 9, 9) == 2,
                "same item entries add up (5 per unit)");
        check(VillageShopLogic.affordable(java.util.Map.of("Ingredient_Life_Essence", 12), two, 9, 9) == 0, "second item missing");
        BarterTrade free = new BarterTrade(stack("Food_Bread", 1), new BarterItemStack[0], 10);
        check(VillageShopLogic.affordable(java.util.Map.of(), free, 3, 10) == 3, "free trade");
    }

    private static void shopStorePerBuilding() throws Exception {
        Path dir = tempDir();
        VillageShopStore.init(dir);
        BarterShopAsset asset = shop("Per_Building");
        Instant now = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000)).plus(Duration.ofHours(8));
        VillageShopStore.State a0 = VillageShopStore.current("w", "village:1:a", asset, now);
        VillageShopStore.State b0 = VillageShopStore.current("w", "village:1:b", asset, now);
        check(VillageShopStore.take("w", "village:1:a", asset, 0, 2, now), "buy in building a");
        check(VillageShopStore.current("w", "village:1:a", asset, now).stock()[0] == 0, "a is sold out");
        check(VillageShopStore.current("w", "village:1:b", asset, now).stock()[0] == 2, "b untouched");
        check(VillageShopStore.take("w", "village:1:b", asset, 1, 1, now), "buy in building b");
        VillageShopStore.State a1 = VillageShopStore.current("w", "village:1:a", asset, now);
        VillageShopStore.State b1 = VillageShopStore.current("w", "village:1:b", asset, now);
        VillageShopStore.flush();
        VillageShopStore.init(dir);
        VillageShopStore.State a2 = VillageShopStore.current("w", "village:1:a", asset, now);
        VillageShopStore.State b2 = VillageShopStore.current("w", "village:1:b", asset, now);
        check(a2.seed() == a1.seed() && java.util.Arrays.equals(a2.stock(), a1.stock()) && a2.nextRestock().equals(a1.nextRestock()), "a round trip");
        check(b2.seed() == b1.seed() && java.util.Arrays.equals(b2.stock(), b1.stock()) && b2.nextRestock().equals(b1.nextRestock()), "b round trip");
        check(a0.seed() != b0.seed() || a0.stock().length == b0.stock().length, "states exist");
        check(VillageShopStore.current("other", "village:1:a", asset, now).stock()[0] == 2, "another world has its own stock");
        VillageShopStore.giveBack("w", "village:1:a", asset, 0, 5, now);
        check(VillageShopStore.current("w", "village:1:a", asset, now).stock()[0] == 2, "giving back never passes the maximum");
    }

    private static void shopForgetsSettlement() throws Exception {
        Path dir = tempDir();
        VillageShopStore.init(dir);
        BarterShopAsset asset = singleShop("Forget_Shop", 3);
        Instant now = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000)).plus(Duration.ofHours(8));
        check(VillageShopStore.take("w", "gone:1", asset, 0, 3, now), "buy in the settlement to forget");
        check(VillageShopStore.take("w", "kept:1", asset, 0, 3, now), "buy in the settlement to keep");
        VillageShopStore.forget("w", "gone");
        VillageShopStore.flush();
        VillageShopStore.init(dir);
        check(VillageShopStore.current("w", "gone:1", asset, now).stock()[0] == 3, "forgotten settlement starts again");
        check(VillageShopStore.current("w", "kept:1", asset, now).stock()[0] == 0, "other settlement kept");
    }

    private static void shopStoreSkipsMalformed() throws Exception {
        Path dir = tempDir();
        Instant now = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000));
        String good = "{\"seed\": 5, \"stock\": [1], \"shop\": \"Malformed_Shop\", \"next\": " + now.plusSeconds(3600).getEpochSecond() + "}";
        Files.writeString(dir.resolve("village-shops.json"),
                "{\"worlds\": {\"w\": {\"bad:1\": {\"seed\": \"x\"}, \"bad:2\": 7, \"good:1\": " + good + "}, \"broken\": 3}}");
        VillageShopStore.init(dir);
        BarterShopAsset asset = singleShop("Malformed_Shop", 4);
        check(VillageShopStore.current("w", "good:1", asset, now).stock()[0] == 1, "good record kept");
        check(VillageShopStore.current("w", "bad:1", asset, now).stock()[0] == 4, "malformed record ignored");
        // The new record queued a save: wait for the writer thread, or its valid text could replace the broken file below.
        VillageShopStore.flush();
        Files.writeString(dir.resolve("village-shops.json"), "not json");
        VillageShopStore.init(dir);
        check(VillageShopStore.current("w", "good:1", asset, now).stock()[0] == 4, "unreadable file starts empty");
    }

    private static void langHasShopKeys() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String k : List.of("village.shop.tavern.title", "village.shop.bakery.title", "village.shop.trapper.title", "village.shop.farmer.title", "village.shop.witch.title", "village.shop.closed", "village.shop.error")) {
                check(text.contains("orbis_horizon.chat." + k + " = "), lang + " has " + k);
            }
        }
    }

    /** The trapper opens the shop "trapper": its asset maps to the shop, trades the three basic raw hides for essence and every item exists in Assets.zip. */
    private static void trapperShop() throws Exception {
        check("Orbis_Village_Trapper".equals(VillageShopPage.assetId("trapper")), "trapper shop maps to its asset");
        check("Orbis_Village_Bakery".equals(VillageShopPage.assetId("bakery")), "bakery shop unchanged");
        check(VillageShopPage.assetId("unknown") == null, "unknown shop has no asset");
        org.bson.BsonDocument shopDoc = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/BarterShops/Orbis_Village_Trapper.json")));
        check("server.orbis_horizon.chat.village.shop.trapper.title".equals(shopDoc.getString("DisplayNameKey").getValue()), "title key");
        Path zip = Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip");
        java.util.Set<String> game = new java.util.HashSet<>();
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip.toFile())) {
            z.stream().map(java.util.zip.ZipEntry::getName).filter(n -> n.startsWith("Server/Item/Items/") && n.endsWith(".json"))
                    .forEach(n -> game.add(n.substring(n.lastIndexOf('/') + 1, n.length() - 5)));
        }
        java.util.List<String> hides = java.util.List.of("Ingredient_Hide_Light", "Ingredient_Hide_Medium", "Ingredient_Hide_Heavy");
        org.bson.BsonArray slots = shopDoc.getArray("TradeSlots");
        check(slots.size() == 6, "three sales and three buybacks");
        BarterTrade[] parsed = new BarterTrade[slots.size()];
        int[] prices = new int[3];
        for (int i = 0; i < slots.size(); i++) {
            org.bson.BsonDocument trade = slots.get(i).asDocument().getDocument("Trade");
            org.bson.BsonDocument out = trade.getDocument("Output");
            org.bson.BsonArray ins = trade.getArray("Input");
            check(ins.size() == 1, "one payment item in row " + i);
            org.bson.BsonDocument in = ins.get(0).asDocument();
            String outId = out.getString("ItemId").getValue();
            String inId = in.getString("ItemId").getValue();
            int outQty = out.getInt32("Quantity").getValue();
            int inQty = in.getInt32("Quantity").getValue();
            int stock = trade.getInt32("Stock").getValue();
            check(game.contains(outId) && game.contains(inId), "items exist in row " + i);
            parsed[i] = trade(outId, outQty, inId, inQty, stock);
            if (i < 3) {
                prices[i] = inQty;
                check(outId.equals(hides.get(i)), "basic raw hide sold: " + outId);
                check(inId.equals("Ingredient_Life_Essence"), "a hide is paid in essence only");
            } else {
                String hide = hides.get(i - 3);
                int salePrice = prices[i - 3];
                check(outId.equals("Ingredient_Life_Essence"), "a buyback pays essence only: " + i);
                check(inId.equals(hide) && inQty == 1, "a buyback takes one " + hide);
                check(outQty == Math.round(0.6 * salePrice), "buyback price is 60 percent of the sale: " + hide);
                check(outQty < salePrice, "buyback below the sale price: " + hide);
                check(stock == 40, "buyback stock is 40: " + hide);
            }
        }
        for (int i = 3; i < 6; i++) {
            check(VillageShopLogic.restockTarget(parsed, i) == i - 3, "buyback " + i + " restocks its own sale row");
        }
        check(Files.exists(Path.of("worldgen/Server/NPC/Roles/Village/Village_Trapper.json")), "trapper role shipped");
        check(Files.exists(Path.of("worldgen/Server/Item/Items/Village/Orbis_Village_Npc_Trapper.json")), "trapper marker shipped");
    }

    /** The trapper round steps slower than the waiter one, and his outfit sets every slot the creator knows. */
    private static void trapperOutfitAndRound() {
        ResidentSpec trapper = new ResidentSpec("cabin:1:2:0:trapper", VillageResidents.TRAPPER_ROLE, ResidentSpec.Kind.WALKER,
                List.of(new ResidentSpec.Point(0, 64, 0, 0f), new ResidentSpec.Point(10, 64, 0, 0f), new ResidentSpec.Point(20, 64, 0, 0f)),
                "trapper", 1L);
        check(ResidentPlan.nextWaiterPoint(trapper, ResidentPlan.ROUND_STEP_MS - 1).x() == 0, "first point before the step");
        check(ResidentPlan.nextWaiterPoint(trapper, ResidentPlan.ROUND_STEP_MS).x() == 10, "second point after the step");
        check(ResidentPlan.roams(trapper), "the trapper roams");
        com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
        check(AirshipCrew.applyOutfit(skin, VillageResidents.TRAPPER_OUTFIT).isEmpty(), "every slot of the trapper outfit is known");
        check("TrapperHat.Brown".equals(skin.headAccessory) && "FurLinedJacket.Brown".equals(skin.overtop), "hat and jacket set");
        check(skin.faceAccessory == null && skin.overpants == null && skin.cape == null, "face, overpants and cape emptied");
    }

    /** The farmer outfit exists in the game's cosmetics and every slot of it is known to the outfit parser. */
    private static void farmerOutfitExistsInAssets() {
        check("Orbis_Village_Farmer".equals(VillageShopPage.assetId("farmer")), "farmer shop maps to its asset");
        check("Orbis_Village_Farmer_Warm".equals(VillageShopPage.assetId("farmer_warm")), "warm farmer shop maps to its asset");
        check("Orbis_Village_Farmer_Cold".equals(VillageShopPage.assetId("farmer_cold")), "cold farmer shop maps to its asset");
        check("farmer".equals(VillageShopPage.titleKind("farmer_warm")) && "farmer".equals(VillageShopPage.titleKind("farmer_cold"))
                && "farmer".equals(VillageShopPage.titleKind("farmer")) && "tavern".equals(VillageShopPage.titleKind("tavern")), "the three farmer shops share one title");
        com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
        check(AirshipCrew.applyOutfit(skin, VillageResidents.FARMER_OUTFIT).isEmpty(), "every slot of the farmer outfit is known");
        check(skin.headAccessory != null && skin.headAccessory.startsWith("StrawHat"), "straw hat set");
        check(skin.undertop != null && skin.undertop.startsWith("FarmerTop"), "farmer top set");
        check(skin.pants != null && skin.pants.startsWith("LongDungarees"), "dungarees set");
        check(skin.shoes != null && skin.shoes.startsWith("Wellies"), "wellies set");
        check(skin.faceAccessory == null && skin.overtop == null && skin.overpants == null && skin.cape == null, "other slots emptied");
        check(Files.exists(Path.of("worldgen/Server/NPC/Roles/Village/Village_Farmer.json")), "farmer role shipped");
        check(Files.exists(Path.of("worldgen/Server/Item/Items/Village/Orbis_Village_Npc_Farmer.json")), "farmer marker shipped");
    }

    /**
     * The three farmer shops trade the common base plus the crops of their climate, in order, for essence, then buy back each seed they sell
     * (normal and eternal) for essence, and every item exists in Assets.zip.
     */
    private static void farmerShopItemsExist() throws Exception {
        java.util.List<String> tail = List.of("Food_Egg:2:24", "Food_Cheese:5:24", "Ingredient_Fabric_Scrap_Wool:3:24", "Ingredient_Flour:3:32", "Ingredient_Hay:1:48");
        farmerShop("Orbis_Village_Farmer", List.of("Plant_Crop_Wheat_Item:2:32", "Plant_Crop_Carrot_Item:2:32", "Plant_Crop_Potato_Item:2:32",
                "Plant_Crop_Lettuce_Item:2:32", "Plant_Crop_Corn_Item:2:32", "Plant_Crop_Pumpkin_Item:3:24",
                "Plant_Seeds_Wheat:2:16", "Plant_Seeds_Wheat_Eternal:34:4", "Plant_Seeds_Carrot:2:16", "Plant_Seeds_Carrot_Eternal:50:4", "Plant_Seeds_Potato:8:16", "Plant_Seeds_Potato_Eternal:168:4", "Plant_Seeds_Lettuce:2:16", "Plant_Seeds_Lettuce_Eternal:34:4",
                "Plant_Seeds_Corn:2:16", "Plant_Seeds_Corn_Eternal:50:4", "Plant_Seeds_Pumpkin:5:16", "Plant_Seeds_Pumpkin_Eternal:125:4"), tail,
                List.of("Plant_Seeds_Wheat:1", "Plant_Seeds_Wheat_Eternal:20", "Plant_Seeds_Carrot:1", "Plant_Seeds_Carrot_Eternal:30", "Plant_Seeds_Potato:5", "Plant_Seeds_Potato_Eternal:101", "Plant_Seeds_Lettuce:1", "Plant_Seeds_Lettuce_Eternal:20",
                        "Plant_Seeds_Corn:1", "Plant_Seeds_Corn_Eternal:30", "Plant_Seeds_Pumpkin:3", "Plant_Seeds_Pumpkin_Eternal:75"));
        farmerShop("Orbis_Village_Farmer_Warm", List.of("Plant_Crop_Wheat_Item:2:32", "Plant_Crop_Carrot_Item:2:32", "Plant_Crop_Potato_Item:2:32",
                "Plant_Crop_Lettuce_Item:2:32", "Plant_Crop_Chilli_Item:2:32", "Plant_Crop_Tomato_Item:2:32", "Plant_Crop_Cotton_Item:2:32",
                "Plant_Crop_Onion_Item:2:32",
                "Plant_Seeds_Wheat:2:16", "Plant_Seeds_Wheat_Eternal:34:4", "Plant_Seeds_Carrot:2:16", "Plant_Seeds_Carrot_Eternal:50:4", "Plant_Seeds_Potato:8:16", "Plant_Seeds_Potato_Eternal:168:4", "Plant_Seeds_Lettuce:2:16", "Plant_Seeds_Lettuce_Eternal:34:4",
                "Plant_Seeds_Chilli:5:16", "Plant_Seeds_Chilli_Eternal:101:4", "Plant_Seeds_Tomato:5:16", "Plant_Seeds_Tomato_Eternal:101:4", "Plant_Seeds_Cotton:6:16", "Plant_Seeds_Cotton_Eternal:134:4", "Plant_Seeds_Onion:8:16", "Plant_Seeds_Onion_Eternal:168:4"), tail,
                List.of("Plant_Seeds_Wheat:1", "Plant_Seeds_Wheat_Eternal:20", "Plant_Seeds_Carrot:1", "Plant_Seeds_Carrot_Eternal:30", "Plant_Seeds_Potato:5", "Plant_Seeds_Potato_Eternal:101", "Plant_Seeds_Lettuce:1", "Plant_Seeds_Lettuce_Eternal:20",
                        "Plant_Seeds_Chilli:3", "Plant_Seeds_Chilli_Eternal:61", "Plant_Seeds_Tomato:3", "Plant_Seeds_Tomato_Eternal:61", "Plant_Seeds_Cotton:4", "Plant_Seeds_Cotton_Eternal:80", "Plant_Seeds_Onion:5", "Plant_Seeds_Onion_Eternal:101"));
        farmerShop("Orbis_Village_Farmer_Cold", List.of("Plant_Crop_Wheat_Item:2:32", "Plant_Crop_Carrot_Item:2:32", "Plant_Crop_Potato_Item:2:32",
                "Plant_Crop_Lettuce_Item:2:32", "Plant_Crop_Turnip_Item:2:32", "Plant_Crop_Cauliflower_Item:3:24", "Plant_Crop_Aubergine_Item:3:24",
                "Plant_Crop_Pumpkin_Item:3:24",
                "Plant_Seeds_Wheat:2:16", "Plant_Seeds_Wheat_Eternal:34:4", "Plant_Seeds_Carrot:2:16", "Plant_Seeds_Carrot_Eternal:50:4", "Plant_Seeds_Potato:8:16", "Plant_Seeds_Potato_Eternal:168:4", "Plant_Seeds_Lettuce:2:16", "Plant_Seeds_Lettuce_Eternal:34:4",
                "Plant_Seeds_Turnip:4:16", "Plant_Seeds_Turnip_Eternal:84:4", "Plant_Seeds_Cauliflower:4:16", "Plant_Seeds_Cauliflower_Eternal:104:4", "Plant_Seeds_Aubergine:5:16", "Plant_Seeds_Aubergine_Eternal:125:4", "Plant_Seeds_Pumpkin:5:16", "Plant_Seeds_Pumpkin_Eternal:125:4"), tail,
                List.of("Plant_Seeds_Wheat:1", "Plant_Seeds_Wheat_Eternal:20", "Plant_Seeds_Carrot:1", "Plant_Seeds_Carrot_Eternal:30", "Plant_Seeds_Potato:5", "Plant_Seeds_Potato_Eternal:101", "Plant_Seeds_Lettuce:1", "Plant_Seeds_Lettuce_Eternal:20",
                        "Plant_Seeds_Turnip:2", "Plant_Seeds_Turnip_Eternal:50", "Plant_Seeds_Cauliflower:2", "Plant_Seeds_Cauliflower_Eternal:62", "Plant_Seeds_Aubergine:3", "Plant_Seeds_Aubergine_Eternal:75", "Plant_Seeds_Pumpkin:3", "Plant_Seeds_Pumpkin_Eternal:75"));
    }

    /**
     * One farmer shop asset: the expected sale rows (item:essence:stock) in order, then the buyback rows (seed:essence, one seed for
     * essence, stock 40), one payment each, every item in the game, the shared title.
     */
    private static void farmerShop(String assetName, List<String> products, List<String> tail, List<String> buybacks) throws Exception {
        java.util.List<String> expected = new java.util.ArrayList<>(products);
        expected.addAll(tail);
        for (String b : buybacks) {
            String seed = b.substring(0, b.indexOf(':'));
            expected.add("Ingredient_Life_Essence:" + b.substring(b.indexOf(':') + 1) + ":" + seed + ":1:" + (seed.endsWith("_Eternal") ? 10 : 40));
        }
        org.bson.BsonDocument shopDoc = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/BarterShops/" + assetName + ".json")));
        check("server.orbis_horizon.chat.village.shop.farmer.title".equals(shopDoc.getString("DisplayNameKey").getValue()), assetName + " title key");
        check(shopDoc.getDocument("RefreshInterval").getNumber("Days").intValue() == 1 && shopDoc.getNumber("RestockHour").intValue() == 6, assetName + " restocks daily at 6");
        Path zip = Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip");
        java.util.Set<String> game = new java.util.HashSet<>();
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip.toFile())) {
            z.stream().map(java.util.zip.ZipEntry::getName).filter(n -> n.startsWith("Server/Item/Items/") && n.endsWith(".json"))
                    .forEach(n -> game.add(n.substring(n.lastIndexOf('/') + 1, n.length() - 5)));
        }
        java.util.List<String> actual = new java.util.ArrayList<>();
        int sales = products.size() + tail.size();
        int row = 0;
        for (org.bson.BsonValue slot : shopDoc.getArray("TradeSlots")) {
            org.bson.BsonDocument trade = slot.asDocument().getDocument("Trade");
            org.bson.BsonDocument out = trade.getDocument("Output");
            String id = out.getString("ItemId").getValue();
            check(game.contains(id), assetName + " output exists: " + id);
            org.bson.BsonArray in = trade.getArray("Input");
            check(in.size() == 1, assetName + " one payment: " + id);
            String pay = in.get(0).asDocument().getString("ItemId").getValue();
            int payQty = in.get(0).asDocument().getNumber("Quantity").intValue();
            int stock = trade.getNumber("Stock").intValue();
            if (row++ < sales) {
                check(out.getNumber("Quantity").intValue() == 1, assetName + " one item per trade: " + id);
                check(pay.equals("Ingredient_Life_Essence") && game.contains(pay), assetName + " payment exists: " + pay);
                actual.add(id + ":" + payQty + ":" + stock);
            } else {
                check(id.equals("Ingredient_Life_Essence"), assetName + " a buyback pays essence");
                check(payQty == 1 && game.contains(pay), assetName + " a buyback takes one seed that exists: " + pay);
                actual.add(id + ":" + out.getNumber("Quantity").intValue() + ":" + pay + ":" + payQty + ":" + stock);
            }
        }
        check(expected.equals(actual), assetName + " trades " + actual);
    }

    /** The seed prices of the three farmer shops follow the Farming bench: sale at 80 %, buyback at 60 % of the sale, rounded to nearest. */
    private static void farmerSeedPrices() throws Exception {
        Path zip = Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip");
        java.util.Map<String, String> entries = new java.util.HashMap<>();
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip.toFile())) {
            z.stream().map(java.util.zip.ZipEntry::getName).filter(n -> n.startsWith("Server/Item/Items/") && n.endsWith(".json"))
                    .forEach(n -> entries.put(n.substring(n.lastIndexOf('/') + 1, n.length() - 5), n));
            for (String assetName : List.of("Orbis_Village_Farmer", "Orbis_Village_Farmer_Warm", "Orbis_Village_Farmer_Cold")) {
                org.bson.BsonDocument shopDoc = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/BarterShops/" + assetName + ".json")));
                java.util.List<String> soldSeeds = new java.util.ArrayList<>();
                java.util.List<String> boughtSeeds = new java.util.ArrayList<>();
                java.util.Map<String, Integer> cropPrice = new java.util.HashMap<>();
                for (org.bson.BsonValue slot : shopDoc.getArray("TradeSlots")) {
                    org.bson.BsonDocument trade = slot.asDocument().getDocument("Trade");
                    String out = trade.getDocument("Output").getString("ItemId").getValue();
                    if (out.startsWith("Plant_Crop_")) {
                        cropPrice.put(out, trade.getArray("Input").get(0).asDocument().getNumber("Quantity").intValue());
                    }
                }
                String previousSale = "";
                for (org.bson.BsonValue slot : shopDoc.getArray("TradeSlots")) {
                    org.bson.BsonDocument trade = slot.asDocument().getDocument("Trade");
                    String out = trade.getDocument("Output").getString("ItemId").getValue();
                    org.bson.BsonDocument in = trade.getArray("Input").get(0).asDocument();
                    int stock = trade.getNumber("Stock").intValue();
                    if (out.startsWith("Plant_Seeds_")) {
                        String entry = entries.get(out);
                        check(entry != null, assetName + " seed in the game: " + out);
                        int sale = in.getNumber("Quantity").intValue();
                        if (out.endsWith("_Eternal")) {
                            String normal = out.substring(0, out.length() - "_Eternal".length());
                            check(previousSale.equals(normal), assetName + " " + out + " follows " + normal);
                            check(stock == 4, assetName + " eternal sale stock 4: " + out);
                            int cost = eternalCost(z, entry, normal, cropPrice, entries);
                            check(cost > 0, assetName + " full cost of " + out);
                            check(sale == Math.round(0.8 * cost), assetName + " sale of " + out + " is 80 % of " + cost + ": " + sale);
                        } else {
                            int bench = benchEssence(z, entry);
                            check(bench > 0, assetName + " bench price of " + out);
                            check(sale == Math.round(0.8 * bench), assetName + " sale of " + out + " is 80 % of " + bench + ": " + sale);
                        }
                        previousSale = out;
                        soldSeeds.add(out + ":" + sale);
                    } else if (in.getString("ItemId").getValue().startsWith("Plant_Seeds_")) {
                        String seed = in.getString("ItemId").getValue();
                        boughtSeeds.add(seed + ":" + out + ":" + trade.getDocument("Output").getNumber("Quantity").intValue());
                        check(stock == (seed.endsWith("_Eternal") ? 10 : 40), assetName + " buyback stock of " + seed + ": " + stock);
                    }
                }
                check(soldSeeds.size() == boughtSeeds.size(), assetName + " one buyback per seed sold");
                for (int i = 0; i < Math.min(soldSeeds.size(), boughtSeeds.size()); i++) {
                    String[] sold = soldSeeds.get(i).split(":");
                    String[] bought = boughtSeeds.get(i).split(":");
                    int sale = Integer.parseInt(sold[1]);
                    int back = Integer.parseInt(bought[2]);
                    check(sold[0].equals(bought[0]), assetName + " buyback in the order of the seeds: " + bought[0]);
                    check("Ingredient_Life_Essence".equals(bought[1]), assetName + " buyback paid in essence");
                    check(back == Math.round(0.6 * sale), assetName + " buyback of " + sold[0] + " is 60 % of " + sale + ": " + back);
                    check(back < sale, assetName + " buyback below sale for " + sold[0]);
                }
            }
        }
    }

    /**
     * The full cost of an eternal seed in essence: the essence of its bench recipe, plus its crops at the shop's sale price of the crop,
     * plus one normal seed at its bench essence. Zero when the recipe or the crop price is missing.
     */
    private static int eternalCost(java.util.zip.ZipFile z, String entry, String normalSeed, java.util.Map<String, Integer> cropPrice,
            java.util.Map<String, String> entries) throws Exception {
        org.bson.BsonDocument doc;
        try (java.io.InputStream in = z.getInputStream(z.getEntry(entry))) {
            doc = org.bson.BsonDocument.parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        if (!doc.containsKey("Recipe") || !doc.getDocument("Recipe").containsKey("Input") || !entries.containsKey(normalSeed)) {
            return 0;
        }
        int cost = benchEssence(z, entries.get(normalSeed));
        for (org.bson.BsonValue v : doc.getDocument("Recipe").getArray("Input")) {
            org.bson.BsonDocument item = v.asDocument();
            String id = item.getString("ItemId").getValue();
            int qty = item.getNumber("Quantity").intValue();
            if (id.equals("Ingredient_Life_Essence")) {
                cost += qty;
            } else if (id.startsWith("Plant_Crop_")) {
                Integer price = cropPrice.get(id);
                if (price == null) {
                    return 0;
                }
                cost += qty * price;
            }
        }
        return cost;
    }

    /** The essence the Farming bench asks for one seed: the {@code Ingredient_Life_Essence} entry of {@code Recipe.Input}, or 0. */
    private static int benchEssence(java.util.zip.ZipFile z, String entry) throws Exception {
        org.bson.BsonDocument doc;
        try (java.io.InputStream in = z.getInputStream(z.getEntry(entry))) {
            doc = org.bson.BsonDocument.parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        if (!doc.containsKey("Recipe") || !doc.getDocument("Recipe").containsKey("Input")) {
            return 0;
        }
        for (org.bson.BsonValue v : doc.getDocument("Recipe").getArray("Input")) {
            org.bson.BsonDocument item = v.asDocument();
            if (item.containsKey("ItemId") && "Ingredient_Life_Essence".equals(item.getString("ItemId").getValue())) {
                return item.getNumber("Quantity").intValue();
            }
        }
        return 0;
    }

    /** A buyback trade points to the first sale row of the item it takes, a sale paid in essence points nowhere. */
    private static void buybackRestocksTheSale() {
        BarterTrade[] trades = {
                trade("Plant_Seeds_Wheat", 1, "Ingredient_Life_Essence", 2, 16),
                trade("Plant_Seeds_Corn", 2, "Ingredient_Life_Essence", 3, 16),
                trade("Food_Egg", 1, "Ingredient_Life_Essence", 2, 24),
                trade("Ingredient_Life_Essence", 1, "Plant_Seeds_Wheat", 1, 40),
                trade("Ingredient_Life_Essence", 2, "Plant_Seeds_Corn", 3, 40),
                trade("Ingredient_Life_Essence", 1, "Plant_Seeds_Pumpkin", 1, 40)};
        check(VillageShopLogic.restockTarget(trades, 3) == 0, "a buyback points to its sale row");
        check(VillageShopLogic.restockTarget(trades, 4) == 1, "the second buyback points to its own sale row");
        check(VillageShopLogic.restockUnits(trades, 3, 5) == 5, "5 seeds sold, 5 back");
        check(VillageShopLogic.restockUnits(trades, 4, 4) == 6, "4 buybacks of 3 seeds into rows of 2: 6 units");
        check(VillageShopLogic.restockUnits(trades, 4, 1) == 1, "integer division of 3 by 2");
        check(VillageShopLogic.restockTarget(trades, 0) == -1 && VillageShopLogic.restockTarget(trades, 2) == -1, "a sale paid in essence points nowhere");
        check(VillageShopLogic.restockUnits(trades, 0, 3) == 0, "buying a seed gives nothing back");
        check(VillageShopLogic.restockTarget(trades, 5) == -1 && VillageShopLogic.restockUnits(trades, 5, 3) == 0, "a buyback of an item the shop does not sell points nowhere");
        check(VillageShopLogic.restockTarget(trades, -1) == -1 && VillageShopLogic.restockTarget(trades, 6) == -1, "an index out of range points nowhere");
        BarterTrade[] eternal = {trade("Plant_Seeds_Wheat", 1, "Ingredient_Life_Essence", 2, 16),
                trade("Plant_Seeds_Wheat_Eternal", 1, "Ingredient_Life_Essence", 34, 4),
                trade("Ingredient_Life_Essence", 20, "Plant_Seeds_Wheat_Eternal", 1, 10),
                trade("Ingredient_Life_Essence", 1, "Plant_Seeds_Wheat", 1, 40)};
        check(VillageShopLogic.restockTarget(eternal, 2) == 1 && VillageShopLogic.restockTarget(eternal, 3) == 0,
                "a normal and an eternal seed restock their own sale row");
        BarterTrade[] two = {trade("Plant_Seeds_Wheat", 1, "Ingredient_Life_Essence", 2, 16),
                new BarterTrade(stack("Ingredient_Life_Essence", 1), new BarterItemStack[] {stack("Plant_Seeds_Wheat", 1), stack("Food_Egg", 1)}, 40)};
        check(VillageShopLogic.restockTarget(two, 1) == -1, "a buyback asks for exactly one item");
    }

    /** The name (with {name}), the title (plain) and the shop title of the farmer exist in English and in French. */
    private static void farmerLanguageKeys() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            String name = "orbis_horizon.chat.village.resident.farmer.name = ";
            String title = "orbis_horizon.chat.village.resident.farmer.title = ";
            check(text.lines().anyMatch(l -> l.startsWith(name) && l.contains("{name}")), lang + " farmer name takes {name}");
            check(text.lines().anyMatch(l -> l.startsWith(title) && !l.contains("{")), lang + " farmer title is plain");
            check(text.contains("orbis_horizon.chat.village.shop.farmer.title = "), lang + " has the farmer shop title");
            String marker = Files.readString(Path.of("worldgen/Server/Languages/" + lang + "/server.lang"));
            check(marker.contains("orbis_horizon.items.orbis_village_npc_farmer.name = "), lang + " has the farmer marker name");
        }
    }

    /** The peddler wears the merchant outfit, changes look with the day, and opens the shop "peddler". */
    private static void peddlerOutfitAndShop() {
        check("Orbis_Village_Peddler".equals(VillageShopPage.assetId("peddler")), "peddler shop maps to its asset");
        check("peddler".equals(VillageShopPage.titleKind("peddler")), "peddler shop keeps its own title");
        com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
        check(AirshipCrew.applyOutfit(skin, VillageResidents.PEDDLER_OUTFIT).isEmpty(), "every slot of the peddler outfit is known");
        check(skin.headAccessory != null && skin.headAccessory.startsWith("Merchant_Beret"), "merchant beret set");
        check(skin.overtop != null && skin.overtop.startsWith("Jacket_Voyager"), "voyager jacket set");
        check(skin.cape != null && skin.cape.startsWith("Cape_Scavenger"), "scavenger cape set");
        ResidentSpec spec = new ResidentSpec("v:1:peddler", VillageResidents.PEDDLER_ROLE, ResidentSpec.Kind.PEDDLER,
                List.of(new ResidentSpec.Point(3, 70, 5, 0f)), "peddler", 42L);
        check(VillageResidents.changesWithDay(spec), "the peddler changes look and name with the day");
        check(VillageResidents.lookSeed(spec, "v:1:peddler", 1) != VillageResidents.lookSeed(spec, "v:1:peddler", 2), "another look on another day");
    }

    /**
     * The peddler shop draws 3 of 16 paintings, 2 of 18 heads and 2 of 15 fish, which are exactly the 49 items Worldgen ships.
     * Every price is life essence, the rare pieces weigh 1 and ask void essence as a second item, the others weigh 3.
     */
    private static void peddlerShopItemsExist() throws Exception {
        Map<String, Integer> life = new java.util.LinkedHashMap<>();
        for (String id : List.of("Orbis_Tavern_Painting_Balloon", "Orbis_Tavern_Painting_Bear", "Orbis_Tavern_Painting_Feran", "Orbis_Tavern_Painting_Fish",
                "Orbis_Tavern_Painting_Fox", "Orbis_Tavern_Painting_Goblin", "Orbis_Tavern_Painting_Horse", "Orbis_Tavern_Painting_Kweebec",
                "Orbis_Tavern_Painting_Lighthouse", "Orbis_Tavern_Painting_Owl", "Orbis_Tavern_Painting_Sheep", "Orbis_Tavern_Painting_Stag",
                "Orbis_Tavern_Painting_Still_Life", "Orbis_Tavern_Painting_Whale", "Orbis_Tavern_Painting_Wolf")) {
            life.put(id, 80);
        }
        for (String id : List.of("Boar", "Fox", "Hyena", "Warthog", "Mouflon", "Doe", "Minnow", "Clownfish", "Pufferfish", "Tang_Blue", "Tang_Chevron",
                "Tang_Lemon_Peel", "Tang_Sailfin")) {
            life.put("Orbis_Trophy_" + id, 50);
        }
        for (String id : List.of("Stag", "Moose", "Bear", "Wolf", "Ram", "Bison", "Goat", "Antelope")) {
            life.put("Orbis_Trophy_" + id, 100);
        }
        for (String id : List.of("Bluegill", "Catfish", "Pike", "Piranha", "Salmon", "Trout")) {
            life.put("Orbis_Trophy_" + id, 70);
        }
        Map<String, Integer> rare = new java.util.LinkedHashMap<>();
        rare.put("Orbis_Tavern_Painting_Dragon", 3);
        life.put("Orbis_Tavern_Painting_Dragon", 80);
        for (String id : List.of("Sabertooth", "Bear_Polar", "Snow_Leopard", "Wolf_White")) {
            rare.put("Orbis_Trophy_" + id, 2);
            life.put("Orbis_Trophy_" + id, 120);
        }
        for (String id : List.of("Piranha_Black", "Frostgill")) {
            rare.put("Orbis_Trophy_" + id, 1);
            life.put("Orbis_Trophy_" + id, 70);
        }
        java.util.Set<String> shipped = new java.util.TreeSet<>();
        try (java.util.stream.Stream<Path> s = Files.list(Path.of("worldgen/Server/Item/Items/Furniture"))) {
            s.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(".json")
                    && (n.startsWith("Orbis_Tavern_Painting_") || n.startsWith("Orbis_Trophy_")))
                    .forEach(n -> shipped.add(n.substring(0, n.length() - 5)));
        }
        check(shipped.size() == 49 && life.keySet().equals(shipped), "the price table covers the 49 shipped items " + shipped);
        org.bson.BsonDocument shopDoc = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/BarterShops/Orbis_Village_Peddler.json")));
        check("server.orbis_horizon.chat.village.shop.peddler.title".equals(shopDoc.getString("DisplayNameKey").getValue()), "title key");
        check(shopDoc.getDocument("RefreshInterval").getNumber("Days").intValue() == 1 && shopDoc.getNumber("RestockHour").intValue() == 6, "restock daily at 6");
        org.bson.BsonArray slots = shopDoc.getArray("TradeSlots");
        check(slots.size() == 3, "three slots");
        int[] draws = {3, 2, 2};
        int[] sizes = {16, 18, 15};
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 3; i++) {
            org.bson.BsonDocument slot = slots.get(i).asDocument();
            check("Pool".equals(slot.getString("Type").getValue()), "pool slot " + i);
            check(slot.getNumber("SlotCount").intValue() == draws[i], "slot count " + i);
            org.bson.BsonArray trades = slot.getArray("Trades");
            check(trades.size() == sizes[i], "pool size " + i + ": " + trades.size());
            for (org.bson.BsonValue t : trades) {
                org.bson.BsonDocument td = t.asDocument();
                String id = td.getDocument("Output").getString("ItemId").getValue();
                check(seen.add(id), "no duplicate: " + id);
                check(td.getDocument("Output").getNumber("Quantity").intValue() == 1, "quantity 1: " + id);
                org.bson.BsonArray stock = td.getArray("Stock");
                check(stock.size() == 2 && stock.get(0).asNumber().intValue() == 1 && stock.get(1).asNumber().intValue() == 2, "stock 1 to 2: " + id);
                org.bson.BsonArray in = td.getArray("Input");
                check("Ingredient_Life_Essence".equals(in.get(0).asDocument().getString("ItemId").getValue()), "life essence first: " + id);
                check(life.get(id) != null && in.get(0).asDocument().getNumber("Quantity").intValue() == life.get(id), "price of " + id);
                boolean isRare = rare.containsKey(id);
                check(td.getNumber("Weight").intValue() == (isRare ? 1 : 3), "weight of " + id);
                check(in.size() == (isRare ? 2 : 1), "price items of " + id);
                BarterItemStack[] price = new BarterItemStack[in.size()];
                for (int k = 0; k < price.length; k++) {
                    price[k] = stack(in.get(k).asDocument().getString("ItemId").getValue(), in.get(k).asDocument().getNumber("Quantity").intValue());
                }
                Map.Entry<String, Integer> second = VillageShopLogic.secondItem(VillageShopLogic.price(new BarterTrade(stack(id, 1), price, 1)));
                if (isRare) {
                    check(Map.entry("Ingredient_Void_Essence", rare.get(id)).equals(second), "void essence for " + id + ": " + second);
                } else {
                    check(second == null, "no second item for " + id);
                }
            }
        }
        check(seen.equals(shipped), "the three pools hold the 49 shipped items");
    }

    /** The name (with {name}), the title (plain) and the shop title of the peddler exist in English and in French. */
    private static void peddlerLanguageKeys() throws Exception {
        String[][] expected = {{"en-US", "{name}, peddler", "Peddler", "Peddler's curiosities"},
                {"fr-FR", "{name}, colporteur", "Colporteur", "Curiosités du colporteur"}};
        for (String[] e : expected) {
            String text = Files.readString(Path.of("Server/Languages/" + e[0] + "/server.lang"));
            check(text.lines().anyMatch(l -> l.equals("orbis_horizon.chat.village.resident.peddler.name = " + e[1])), e[0] + " peddler name");
            check(text.lines().anyMatch(l -> l.equals("orbis_horizon.chat.village.resident.peddler.title = " + e[2])), e[0] + " peddler title");
            check(text.lines().anyMatch(l -> l.equals("orbis_horizon.chat.village.shop.peddler.title = " + e[3])), e[0] + " peddler shop title");
        }
    }

    /** The peddler role is shipped, seated and frozen like a patron, with the title key of the peddler. */
    private static void peddlerRoleShipped() throws Exception {
        org.bson.BsonDocument role = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/NPC/Roles/Village/Village_Peddler.json")));
        check("server.orbis_horizon.chat.village.resident.peddler.title"
                .equals(role.getString("NameTranslationKey").getValue()), "peddler title key");
        check(role.getBoolean("Invulnerable").getValue(), "peddler is invulnerable");
    }

    /** The witch outfit sets every slot it names, the shop maps to its asset and the role and marker ship. */
    private static void witchOutfitExistsInAssets() {
        check("Orbis_Village_Witch".equals(VillageShopPage.assetId("witch")), "witch shop maps to its asset");
        com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
        check(AirshipCrew.applyOutfit(skin, VillageResidents.WITCH_OUTFIT).isEmpty(), "every slot of the witch outfit is known");
        check(skin.headAccessory != null && skin.headAccessory.startsWith("WitchHat"), "witch hat set");
        check(skin.overtop != null && skin.overtop.startsWith("Robe_Blazen_Wizard"), "robe set");
        check(skin.undertop != null && skin.undertop.startsWith("Crinkled_Top"), "top set");
        check(skin.pants != null && skin.pants.startsWith("Crinkled_Skirt"), "skirt set");
        check(skin.shoes != null && skin.shoes.startsWith("Boots_Blazen_Wizard"), "boots set");
        check(skin.faceAccessory == null && skin.gloves == null && skin.overpants == null && skin.cape == null, "other slots emptied");
        check(Files.exists(Path.of("worldgen/Server/NPC/Roles/Village/Village_Witch.json")), "witch role shipped");
        check(Files.exists(Path.of("worldgen/Server/Item/Items/Village/Orbis_Village_Npc_Witch.json")), "witch marker shipped");
    }

    /**
     * The witch shop: 13 fixed trades (potions, then the three empty bottles) in order with price and stock, then three pools (four
     * potion ingredients, two seeds, two curiosities) drawn at each restock. Every item exists in the reference Assets.zip and in the
     * installed game's, every price is life essence, with void essence as the only second item (1 or 2) of the higher tiers.
     */
    private static void witchShopItemsExist() throws Exception {
        java.util.List<String> expectedFixed = List.of("Potion_Health_Lesser:6:0:16", "Potion_Health_Small:10:0:16", "Potion_Health:12:1:12",
                "Potion_Health_Greater:18:2:6", "Potion_Stamina_Lesser:6:0:16", "Potion_Stamina_Small:10:0:16", "Potion_Stamina:12:1:12",
                "Potion_Antidote:10:0:16", "Potion_Signature_Lesser:12:0:12", "Potion_Morph_Frog:20:2:4", "Potion_Empty_Small:2:0:24",
                "Potion_Empty:3:0:24", "Potion_Empty_Large:5:0:12");
        java.util.List<java.util.Set<String>> expectedPools = List.of(
                java.util.Set.of("Plant_Petals_Blood", "Plant_Petals_Storm", "Plant_Petals_Azure", "Plant_Fruit_Azure", "Plant_Fruit_Berries_Red",
                        "Plant_Flower_Tall_Yellow", "Ingredient_Sac_Venom", "Plant_Flower_Water_Green", "Plant_Crop_Health1", "Plant_Crop_Stamina1",
                        "Plant_Crop_Mana1", "Plant_Crop_Health2", "Plant_Crop_Stamina2", "Plant_Crop_Mana2", "Plant_Crop_Health3",
                        "Plant_Crop_Stamina3", "Plant_Crop_Mana3"),
                java.util.Set.of("Plant_Seeds_Health1", "Plant_Seeds_Stamina1", "Plant_Seeds_Mana1", "Plant_Seeds_Health2", "Plant_Seeds_Stamina2",
                        "Plant_Seeds_Mana2", "Plant_Seeds_Health3", "Plant_Seeds_Stamina3", "Plant_Seeds_Mana3"),
                java.util.Set.of("Ingredient_Bone_Fragment", "Ingredient_Tree_Sap", "Ingredient_Feathers_Dark", "Plant_Crop_Mushroom_Glowing_Purple",
                        "Ingredient_Spider_Silk", "Ingredient_Crystal_Purple", "Ingredient_Crystal_Void"));
        List<Integer> expectedCounts = List.of(4, 2, 2);
        org.bson.BsonDocument shopDoc = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/BarterShops/Orbis_Village_Witch.json")));
        check("server.orbis_horizon.chat.village.shop.witch.title".equals(shopDoc.getString("DisplayNameKey").getValue()), "title key");
        check(shopDoc.getDocument("RefreshInterval").getNumber("Days").intValue() == 1 && shopDoc.getNumber("RestockHour").intValue() == 6, "restock daily at 6");
        java.util.List<java.util.Set<String>> games = new java.util.ArrayList<>();
        for (Path zip : List.of(Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip"),
                Path.of(System.getProperty("user.home"), "Library/Application Support/Hytale/install/release/package/game/latest/Assets.zip"))) {
            if (!Files.exists(zip)) {
                continue;
            }
            java.util.Set<String> game = new java.util.HashSet<>();
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip.toFile())) {
                z.stream().map(java.util.zip.ZipEntry::getName).filter(n -> n.startsWith("Server/Item/Items/") && n.endsWith(".json"))
                        .forEach(n -> game.add(n.substring(n.lastIndexOf('/') + 1, n.length() - 5)));
            }
            games.add(game);
        }
        check(!games.isEmpty(), "an Assets.zip to read");
        java.util.List<String> fixed = new java.util.ArrayList<>();
        java.util.List<java.util.Set<String>> pools = new java.util.ArrayList<>();
        List<Integer> counts = new java.util.ArrayList<>();
        int rows = 0;
        for (org.bson.BsonValue slot : shopDoc.getArray("TradeSlots")) {
            org.bson.BsonDocument sd = slot.asDocument();
            String type = sd.getString("Type").getValue();
            List<org.bson.BsonDocument> trades = new java.util.ArrayList<>();
            if (type.equals("Fixed")) {
                trades.add(sd.getDocument("Trade"));
                rows++;
            } else {
                check(type.equals("Pool"), "fixed or pool slot");
                check(fixed.size() == expectedFixed.size(), "pools come after the fixed trades");
                counts.add(sd.getNumber("SlotCount").intValue());
                rows += sd.getNumber("SlotCount").intValue();
                java.util.Set<String> ids = new java.util.HashSet<>();
                for (org.bson.BsonValue t : sd.getArray("Trades")) {
                    org.bson.BsonDocument td = t.asDocument();
                    check(td.getNumber("Weight").intValue() > 0, "weighted trade");
                    org.bson.BsonArray stock = td.getArray("Stock");
                    check(stock.size() == 2 && stock.get(0).asNumber().intValue() >= 1
                            && stock.get(0).asNumber().intValue() <= stock.get(1).asNumber().intValue(), "stock range");
                    trades.add(td);
                    ids.add(td.getDocument("Output").getString("ItemId").getValue());
                }
                pools.add(ids);
            }
            for (org.bson.BsonDocument trade : trades) {
                org.bson.BsonDocument out = trade.getDocument("Output");
                String id = out.getString("ItemId").getValue();
                for (java.util.Set<String> game : games) {
                    check(game.contains(id), "output exists: " + id);
                }
                check(out.getNumber("Quantity").intValue() >= 1, "quantity: " + id);
                org.bson.BsonArray in = trade.getArray("Input");
                check(in.size() == 1 || in.size() == 2, "one or two price items: " + id);
                check("Ingredient_Life_Essence".equals(in.get(0).asDocument().getString("ItemId").getValue()), "life essence first: " + id);
                int voids = 0;
                if (in.size() == 2) {
                    check("Ingredient_Void_Essence".equals(in.get(1).asDocument().getString("ItemId").getValue()), "void essence second: " + id);
                    voids = in.get(1).asDocument().getNumber("Quantity").intValue();
                    check(voids == 1 || voids == 2, "one or two void essences: " + id);
                }
                for (java.util.Set<String> game : games) {
                    check(game.contains("Ingredient_Life_Essence") && game.contains("Ingredient_Void_Essence"), "currencies exist");
                }
                if (type.equals("Fixed")) {
                    fixed.add(id + ":" + in.get(0).asDocument().getNumber("Quantity").intValue() + ":" + voids + ":" + trade.getNumber("Stock").intValue());
                }
            }
        }
        check(expectedFixed.equals(fixed), "witch fixed trades " + fixed);
        check(expectedPools.equals(pools), "witch pools " + pools);
        check(expectedCounts.equals(counts), "witch pool sizes " + counts);
        check(rows == 21, "21 rows after a restock: " + rows);
    }

    /** The second price slot of a shop row: the second item of the price with its quantity, none for one item. */
    private static void shopRowShowsTheSecondPriceItem() throws Exception {
        Map<String, Integer> one = new java.util.LinkedHashMap<>();
        one.put("Ingredient_Life_Essence", 6);
        check(VillageShopLogic.secondItem(one) == null, "one item, no second slot");
        Map<String, Integer> two = new java.util.LinkedHashMap<>(one);
        two.put("Ingredient_Void_Essence", 2);
        check(Map.entry("Ingredient_Void_Essence", 2).equals(VillageShopLogic.secondItem(two)), "second item and quantity");
        check(VillageShopLogic.secondItem(new java.util.LinkedHashMap<>()) == null, "free trade");
        String row = Files.readString(Path.of("Common/UI/Custom/Pages/Village_ShopTradeRow.ui"));
        for (String id : List.of("#TradeButton", "#OutputSlot", "#OutputQuantity", "#InputSlot", "#InputSlotBorder", "#InputQuantity", "#HaveNeedLabel",
                "#Stock", "#OutOfStockOverlay", "#OutOfStockLabel", "#Input2SlotContainer", "#Input2SlotBorder", "#Input2Slot", "#Input2Quantity")) {
            check(row.contains(id + " {") || row.contains(id + " "), "row has " + id);
        }
    }

    /** The name (with {name}), the title (plain) and the shop title of the witch exist in English and in French. */
    private static void witchLanguageKeys() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            String name = "orbis_horizon.chat.village.resident.witch.name = ";
            String title = "orbis_horizon.chat.village.resident.witch.title = ";
            check(text.lines().anyMatch(l -> l.startsWith(name) && l.contains("{name}")), lang + " witch name takes {name}");
            check(text.lines().anyMatch(l -> l.startsWith(title) && !l.contains("{")), lang + " witch title is plain");
            check(text.contains("orbis_horizon.chat.village.shop.witch.title = "), lang + " has the witch shop title");
            String marker = Files.readString(Path.of("worldgen/Server/Languages/" + lang + "/server.lang"));
            check(marker.contains("orbis_horizon.items.orbis_village_npc_witch.name = "), lang + " has the witch marker name");
        }
    }

    /** Whatever the seed, the witch is female and her first name comes from the female list. */
    private static void witchIsAlwaysFemale() {
        com.keepkoolz.orbishorizon.api.ResidentSpec witch = new com.keepkoolz.orbishorizon.api.ResidentSpec("w:0:witch", VillageResidents.WITCH_ROLE,
                com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.WALKER, List.of(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(0, 0, 0, 0f)), "witch", 1L);
        boolean maleSeed = false;
        for (long seed = 0; seed < 64; seed++) {
            PilotLook.Gender g = VillageResidents.genderOf(witch, seed);
            check(g == PilotLook.Gender.FEMALE, "witch female for seed " + seed);
            check(PilotLook.FEMALE_NAMES.contains(PilotLook.firstName(seed, g)), "female first name for seed " + seed);
            com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
            skin.face = "Face_Neutral.Default";
            skin.haircut = "Quiff.Brown";
            skin.facialHair = "Goatee.Brown";
            PilotLook.applyGender(skin, seed, true, g);
            check(skin.face.startsWith("Face_") && PilotLook.FEMALE_FACES.contains(skin.face.split("\\.")[0]), "female face " + skin.face);
            check(skin.facialHair == null, "no beard");
            maleSeed |= PilotLook.gender(seed) == PilotLook.Gender.MALE;
        }
        check(maleSeed, "the seeds include some the plain draw makes male");
        com.keepkoolz.orbishorizon.api.ResidentSpec farmer = new com.keepkoolz.orbishorizon.api.ResidentSpec("w:0:farmer", VillageResidents.FARMER_ROLE,
                com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.WALKER, List.of(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(0, 0, 0, 0f)), "farmer", 1L);
        for (long seed = 0; seed < 64; seed++) {
            check(VillageResidents.genderOf(farmer, seed) == PilotLook.gender(seed), "other residents keep the gender of the seed");
        }
    }

    /** The haircut of the witch is the game's Witch haircut and exists in Assets.zip with a gradient set that holds a dark colour. */
    private static void witchHaircutIsWitch() throws Exception {
        check("Witch".equals(VillageResidents.WITCH_HAIRCUT), "haircut id");
        com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
        skin.haircut = "Quiff.Purple.Wavy";
        skin.eyebrows = "Medium.Purple";
        skin.haircut = PilotLook.replaceId(skin.haircut, VillageResidents.WITCH_HAIRCUT);
        check("Witch.Purple".equals(skin.haircut), "id replaced, colour kept, variant of the old haircut dropped: " + skin.haircut);
        PilotLook.matchHairColours(skin, 5);
        String colour = PilotLook.colourOf(skin.haircut);
        check(PilotLook.NATURAL_HAIR_COLOURS.contains(colour) && skin.eyebrows.equals("Medium." + colour), "eyebrows follow " + colour);
        Path zip = Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip");
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip.toFile())) {
            org.bson.BsonDocument witch = null;
            for (org.bson.BsonValue h : cosmetics(z, "Haircuts")) {
                if (h.asDocument().getString("Id").getValue().equals("Witch")) {
                    witch = h.asDocument();
                }
            }
            check(witch != null, "Witch haircut exists");
            check("Hair".equals(witch.getString("GradientSet").getValue()), "Witch uses the Hair gradient set");
            for (org.bson.BsonValue g : cosmetics(z, "GradientSets")) {
                if (g.asDocument().getString("Id").getValue().equals("Hair")) {
                    for (String c : PilotLook.NATURAL_HAIR_COLOURS) {
                        check(g.asDocument().getDocument("Gradients").containsKey(c), "Hair gradient has " + c);
                    }
                }
            }
        }
    }

    private static BalloonRegistry.Entry vehicle(String kind, UUID owner, CrewRecord crew, BalloonRegistry.Recall recall) {
        return new BalloonRegistry.Entry("world", 10, 64, 10, com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None,
                kind, owner, 0, false, List.of(), UUID.randomUUID(), "Owner", false, crew, recall);
    }

    private static void hireEligibility() {
        UUID me = UUID.randomUUID();
        CrewRecord crew = new CrewRecord(UUID.randomUUID(), 1L, CrewRecord.Post.HELM);
        BalloonRegistry.Recall recall = new BalloonRegistry.Recall(UUID.randomUUID(), 0, 64, 0,
                com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None, 0, 0, new int[0]);
        check(TavernPilotHire.eligible(vehicle(Deployables.AIRSHIP_KIND, me, null, null), me), "own airship without crew");
        check(!TavernPilotHire.eligible(vehicle(Deployables.AIRSHIP_KIND, UUID.randomUUID(), null, null), me), "other owner");
        check(!TavernPilotHire.eligible(vehicle(Deployables.AIRSHIP_KIND, null, null, null), me), "no owner");
        check(!TavernPilotHire.eligible(vehicle(Deployables.TENT_KIND, me, null, null), me), "kind without a pilot post");
        check(!TavernPilotHire.eligible(vehicle(Deployables.AIRSHIP_KIND, me, crew, null), me), "already crewed");
        check(!TavernPilotHire.eligible(vehicle(Deployables.AIRSHIP_KIND, me, null, recall), me), "recall under way");
    }

    private static void hireRecheckRefusesChangedVehicle() {
        UUID me = UUID.randomUUID();
        BalloonRegistry.Entry atOpening = vehicle(Deployables.AIRSHIP_KIND, me, null, null);
        check(TavernPilotHire.eligible(atOpening, me), "eligible when the page opens");
        BalloonRegistry.Entry atClick = new BalloonRegistry.Entry(atOpening.world(), atOpening.x(), atOpening.y(), atOpening.z(),
                atOpening.rotation(), atOpening.kind(), me, 0, false, List.of(), atOpening.id(), "Owner", false,
                new CrewRecord(null, 3L, CrewRecord.Post.HELM), null);
        check(!TavernPilotHire.eligible(atClick, me), "crewed between opening and click");
        check(!TavernPilotHire.eligible(null, me), "vehicle gone");
    }

    private static void payKeepsContractPrice() {
        check(PilotContract.PRICE.size() == 3, "three ingredients");
        check(PilotContract.PRICE.get("Ingredient_Bar_Gold") == 50, "gold");
        check(PilotContract.PRICE.get("Ingredient_Bar_Silver") == 35, "silver");
        check(PilotContract.PRICE.get("Ingredient_Life_Essence_Concentrated") == 15, "essence");
    }

    private static void langHasPilotHireKeys() throws Exception {
        List<String> keys = List.of("village.pilot.greeting", "village.pilot.hire.title",
                "village.pilot.hire.none", "village.pilot.hire.button", "village.pilot.hire.done", "village.pilot.hire.gone",
                "village.pilot.hire.expired", "village.pilot.hire.failed");
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String k : keys) {
                check(text.contains("orbis_horizon.chat." + k + " = "), lang + " has " + k);
            }
            check(text.lines().filter(l -> l.startsWith("orbis_horizon.chat.village.pilot.hire.done = "))
                    .allMatch(l -> l.contains("{vehicle}")), lang + " hire.done takes {vehicle}");
        }
    }

    private static void hireRefundDecision() {
        check(TavernPilotHire.needsRefund(null), "registration failed: refund");
        check(!TavernPilotHire.needsRefund(vehicle(Deployables.AIRSHIP_KIND, UUID.randomUUID(), null, null)), "registered: no refund");
    }

    private static void hireCrewRecordWithoutUuid() {
        CrewRecord c = new CrewRecord(null, 9L, CrewRecord.Post.HELM);
        CrewRecord back = CrewRecord.fromBson(c.toBson());
        check(back != null && back.uuid() == null && back.seed() == 9L && back.post() == CrewRecord.Post.HELM,
                "a pilot not yet spawned survives the registry file");
    }

    private static void masterHireFollowsFlag() {
        try {
            TransitSettings.setPilotHiringInTaverns(false);
            check(StationMasterActions.hireAllowed(), "flag off: the master hires");
            TransitSettings.setPilotHiringInTaverns(true);
            check(!StationMasterActions.hireAllowed(), "flag on: hiring goes to the taverns");
        } finally {
            TransitSettings.setPilotHiringInTaverns(false);
        }
    }

    private static void langHasHireInTaverns() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            check(text.contains("orbis_horizon.chat.transit.hire.inTaverns = "), lang + " has transit.hire.inTaverns");
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static void oldServicesConstructorsGiveResidents() {
        Path dir = Path.of("unused");
        OrbisHorizonApi.Services withBuildings = new OrbisHorizonApi.Services(null, null, null, null, null, null, dir, e -> { });
        OrbisHorizonApi.Services withoutBuildings = new OrbisHorizonApi.Services(null, null, null, null, null, dir, e -> { });
        for (OrbisHorizonApi.Services services : List.of(withBuildings, withoutBuildings)) {
            OrbisHorizonApi.install(services);
            Residents residents = OrbisHorizonApi.get().residents();
            check(residents != null, "residents is null");
            residents.declare(null, "village", List.of());
            residents.forget(null, "village");
            residents.setPilotHiringInTaverns(true);
        }
    }

    private static void specCopiesPoints() {
        List<ResidentSpec.Point> points = new ArrayList<>();
        points.add(new ResidentSpec.Point(1, 2, 3, 0f));
        ResidentSpec spec = new ResidentSpec("house", "baker", ResidentSpec.Kind.STANDING, points, "bakery", 7L);
        points.add(new ResidentSpec.Point(4, 5, 6, 90f));
        check(spec.points().size() == 1, "points follow the caller's list");
        boolean immutable = false;
        try {
            spec.points().add(new ResidentSpec.Point(0, 0, 0, 0f));
        } catch (UnsupportedOperationException e) {
            immutable = true;
        }
        check(immutable, "points are modifiable");
    }

    private static void dayChangesAtSix() {
        Instant midnight = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(1000));
        long day = ResidentDraw.dayOf(midnight.plus(Duration.ofHours(6)));
        check(ResidentDraw.dayOf(midnight.plus(Duration.ofHours(5)).plus(Duration.ofMinutes(59))) == day - 1, "5:59 is the previous day");
        check(ResidentDraw.dayOf(midnight.plus(Duration.ofHours(6))) == day, "6:00 starts the day");
        check(ResidentDraw.dayOf(midnight.plus(Duration.ofHours(29)).plus(Duration.ofMinutes(59))) == day, "5:59 next morning still the same day");
    }

    private static void drawStableAcrossCalls() {
        for (long day = 0; day < 50; day++) {
            check(ResidentDraw.patrons(42L, day, floors(12, 0, 0)).equals(ResidentDraw.patrons(42L, day, floors(12, 0, 0))), "patrons");
            check(ResidentDraw.pilotPresent(42L, day, null) == ResidentDraw.pilotPresent(42L, day, null), "pilotPresent");
            check(ResidentDraw.pilotSeed(42L, day) == ResidentDraw.pilotSeed(42L, day), "pilotSeed");
        }
    }

    /** Floors of seats: {@code low} seats at y 64, {@code mid} at y 69, {@code high} at y 74. */
    private static List<Integer> floors(int low, int mid, int high) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < low; i++) out.add(64);
        for (int i = 0; i < mid; i++) out.add(69);
        for (int i = 0; i < high; i++) out.add(74);
        return out;
    }

    private static void patronsBounds() {
        int[][] shapes = {{12, 0, 0}, {1, 0, 0}, {2, 0, 0}, {5, 3, 0}, {8, 6, 4}, {3, 20, 0}};
        for (long day = 0; day < 1000; day++) {
            for (int[] sh : shapes) {
                List<Integer> floors = floors(sh[0], sh[1], sh[2]);
                List<Integer> p = ResidentDraw.patrons(7L, day, floors);
                check(new HashSet<>(p).size() == p.size(), "duplicates");
                for (int i = 0; i < p.size(); i++) {
                    check(p.get(i) >= 0 && p.get(i) < floors.size(), "index out of range");
                    check(i == 0 || p.get(i - 1) < p.get(i), "not ascending");
                }
                int[] per = new int[3];
                for (int i : p) {
                    per[i < sh[0] ? 0 : i < sh[0] + sh[1] ? 1 : 2]++;
                }
                check(per[0] >= 1, "nobody on the lowest floor");
                check(per[0] >= Math.round(sh[0] * 0.35) && per[0] <= Math.round(sh[0] * 0.55), "lowest floor " + per[0] + " of " + sh[0]);
                check(per[1] >= Math.round(sh[1] * 0.10) && per[1] <= Math.round(sh[1] * 0.30), "middle floor " + per[1] + " of " + sh[1]);
                check(per[2] >= Math.round(sh[2] * 0.10) && per[2] <= Math.round(sh[2] * 0.30), "top floor " + per[2] + " of " + sh[2]);
                check(p.equals(ResidentDraw.patrons(7L, day, floors)), "unstable");
            }
            check(ResidentDraw.patrons(7L, day, List.of()).isEmpty(), "seats 0");
        }
        // a floor list in any order groups by y
        List<Integer> mixed = List.of(69, 64, 64, 69, 64, 64);
        for (long day = 0; day < 200; day++) {
            long low = ResidentDraw.patrons(3L, day, mixed).stream().filter(i -> mixed.get(i) == 64).count();
            check(low >= 1 && low <= 2, "lowest floor of a mixed list " + low);
        }
    }

    private static void guestsBounds() {
        boolean none = false;
        for (long day = 0; day < 1000; day++) {
            for (int rooms : new int[]{1, 4, 9, 10}) {
                List<Integer> g = ResidentDraw.guests(11L, day, rooms);
                check(g.size() >= Math.round(rooms * 0.25) && g.size() <= Math.round(rooms * 0.50), "guests " + g.size() + " of " + rooms);
                check(new HashSet<>(g).size() == g.size(), "duplicate rooms");
                for (int i = 0; i < g.size(); i++) {
                    check(g.get(i) >= 0 && g.get(i) < rooms, "room out of range");
                    check(i == 0 || g.get(i - 1) < g.get(i), "not ascending");
                }
                check(g.equals(ResidentDraw.guests(11L, day, rooms)), "unstable");
                none |= rooms == 1 && g.isEmpty();
            }
            check(ResidentDraw.guests(11L, day, 0).isEmpty(), "no room");
        }
        check(none, "zero guests is allowed");
    }

    private static void guestsWanted() {
        ResidentSpec guests = spec(ResidentSpec.Kind.GUESTS, 9, 4L);
        check(ResidentPlan.all(guests).size() == 9, "a place per marker");
        for (long day = 0; day < 50; day++) {
            List<ResidentPlan.Wanted> w = ResidentPlan.wanted(guests, day, null);
            check(w.size() <= 5 && w.size() >= 2, "guests of the day " + w.size());
            for (ResidentPlan.Wanted x : w) {
                check(!x.seated() && x.key().startsWith("village:1:2:0:role:"), "guest " + x.key());
            }
            check(w.equals(ResidentPlan.wanted(guests, day, null)), "guests stable");
        }
    }

    private static void barkeeperCycle() {
        ResidentSpec one = spec(ResidentSpec.Kind.STANDING, 1, 8L);
        for (long t = 0; t < 200_000; t += 997) {
            check(ResidentPlan.barkeeperPoint(one, t).x() == 0, "one point stays");
        }
        for (long seed = 1; seed <= 20; seed++) {
            ResidentSpec bar = spec(ResidentSpec.Kind.STANDING, 3, seed);
            long home = 0;
            long total = 0;
            for (long t = 0; t < 45_000L * 40; t += 100) {
                int i = ResidentPlan.barkeeperIndex(bar, t);
                check(i >= 0 && i < 3, "index");
                if (i == 0) home += 100;
                total += 100;
                check(ResidentPlan.barkeeperPoint(bar, t).x() == 10 * i, "point of index");
                check(i == ResidentPlan.barkeeperIndex(bar, t), "stable");
            }
            check(home * 1000 / total > 770 && home * 1000 / total < 790, "35 s of 45 at home " + home + "/" + total);
            // a cycle: one run of 35 s at home, then one other point for 10 s
            long start = -1;
            for (long t = 0; t < 45_000 * 3 && start < 0; t += 100) {
                if (ResidentPlan.barkeeperIndex(bar, t) != 0 && ResidentPlan.barkeeperIndex(bar, t + 100) == 0) {
                    start = t + 100;
                }
            }
            check(start >= 0, "a cycle start");
            for (long t = start; t < start + 35_000; t += 100) {
                check(ResidentPlan.barkeeperIndex(bar, t) == 0, "home for 35 s");
            }
            int other = ResidentPlan.barkeeperIndex(bar, start + 35_000);
            check(other != 0, "away after 35 s");
            for (long t = start + 35_000; t < start + 45_000; t += 100) {
                check(ResidentPlan.barkeeperIndex(bar, t) == other, "one other point for 10 s");
            }
            check(ResidentPlan.barkeeperIndex(bar, start + 45_000) == 0, "home again");
        }
        Set<Integer> seen = new HashSet<>();
        ResidentSpec bar = spec(ResidentSpec.Kind.STANDING, 3, 5L);
        for (long t = 0; t < 45_000L * 200; t += 1000) {
            seen.add(ResidentPlan.barkeeperIndex(bar, t));
        }
        check(seen.equals(Set.of(0, 1, 2)), "both other points are visited " + seen);
        check(ResidentPlan.roams(bar) && !ResidentPlan.roams(one) && ResidentPlan.roams(spec(ResidentSpec.Kind.WALKER, 1, 1L)), "roams");
    }

    private static void barkeeperHomeMovesForward() {
        // yaw 0: forward is -z
        double[] a = ResidentPlan.barkeeperHome(new ResidentSpec.Point(10, 64, 20, 0f));
        check(Math.abs(a[0] - 10.5) < 1e-9 && Math.abs(a[1] - (20.5 - 0.35)) < 1e-9, "yaw 0: " + a[0] + "," + a[1]);
        // yaw 90: forward is -x
        double[] b = ResidentPlan.barkeeperHome(new ResidentSpec.Point(10, 64, 20, 90f));
        check(Math.abs(b[0] - (10.5 - 0.35)) < 1e-9 && Math.abs(b[1] - 20.5) < 1e-9, "yaw 90: " + b[0] + "," + b[1]);
        double[] c = ResidentPlan.barkeeperHome(new ResidentSpec.Point(10, 64, 20, 180f));
        check(Math.abs(c[0] - 10.5) < 1e-9 && Math.abs(c[1] - (20.5 + 0.35)) < 1e-9, "yaw 180: " + c[0] + "," + c[1]);
        ResidentSpec bar = new ResidentSpec("village:1:2:0:barkeeper", "Village_Barkeeper", ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(10, 64, 20, 0f)), null, 1L);
        check(Math.abs(VillageResidents.homePoint(bar, bar.points().get(0)).z - (20.5 - 0.35)) < 1e-9, "barkeeper home moved");
        ResidentSpec other = new ResidentSpec("village:1:2:0:shop", "Village_Shopkeeper", ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(10, 64, 20, 0f)), null, 1L);
        check(Math.abs(VillageResidents.homePoint(other, other.points().get(0)).z - 20.5) < 1e-9, "other roles stay on the centre");
    }

    private static void retainPlacesForgetsTheOthers() throws Exception {
        Path dir = tempDir();
        ResidentsRegistry.init(dir);
        UUID keep = UUID.randomUUID(), gone = UUID.randomUUID(), pilot = UUID.randomUUID(), other = UUID.randomUUID();
        ResidentsRegistry.setUuid("w", "village:1:2:0:patron:0", keep);
        ResidentsRegistry.setUuid("w", "village:1:2:0:patron:7", gone);
        ResidentsRegistry.setUuid("w", "village:1:2:0:pilot", pilot);
        ResidentsRegistry.setHiredDay("w", "village:1:2:0:pilot", 5L);
        ResidentsRegistry.setUuid("w", "village:1:20:0:patron:7", other);
        ResidentsRegistry.retainPlaces("w", "village:1:2", Set.of("village:1:2:0:patron:0"));
        check(keep.equals(ResidentsRegistry.uuid("w", "village:1:2:0:patron:0")), "kept place lost");
        check(ResidentsRegistry.uuid("w", "village:1:2:0:patron:7") == null, "gone place kept");
        check(ResidentsRegistry.uuid("w", "village:1:2:0:pilot") == null, "pilot place not in keys kept its uuid");
        check(Long.valueOf(5L).equals(ResidentsRegistry.hiredDay("w", "village:1:2:0:pilot")), "hiring day lost");
        check(other.equals(ResidentsRegistry.uuid("w", "village:1:20:0:patron:7")), "other settlement touched");
        check(ResidentsRegistry.forgotten("w").equals(Set.of(gone, pilot)), "forgotten " + ResidentsRegistry.forgotten("w"));
        ResidentsRegistry.flush();
        ResidentsRegistry.init(dir);
        check(ResidentsRegistry.forgotten("w").equals(Set.of(gone, pilot)), "forgotten lost on round trip");
        ResidentsRegistry.retainPlaces("w", "village:1:2", Set.of("village:1:2:0:patron:0"));
        check(ResidentsRegistry.forgotten("w").equals(Set.of(gone, pilot)), "second call changes nothing");
    }

    /** The peddler comes one day in three, on days of its own: sometimes with the pilot, never always with it. */
    private static void peddlerPresentOneDayInThree() {
        long seed = 0x5EED_CAFE_1234L;
        int present = 0;
        int together = 0;
        for (long day = 0; day < 3000; day++) {
            boolean p = ResidentDraw.peddlerPresent(seed, day);
            present += p ? 1 : 0;
            together += p && ResidentDraw.pilotPresent(seed, day, null) ? 1 : 0;
        }
        check(present > 900 && present < 1100, "about one day in three: " + present);
        check(together > 0 && together < present, "days of its own, not the pilot's: " + together + " of " + present);
    }

    /** A peddler spec is one seated place, wanted on its days only. */
    private static void peddlerWantedOnItsDays() {
        ResidentSpec spec = new ResidentSpec("v:1:peddler", "Village_Peddler", ResidentSpec.Kind.PEDDLER,
                List.of(new ResidentSpec.Point(3, 70, 5, 0f)), "peddler", 42L);
        List<ResidentPlan.Wanted> all = ResidentPlan.all(spec);
        check(all.size() == 1 && all.get(0).seated() && "v:1:peddler".equals(all.get(0).key()), "one seated place: " + all);
        for (long day = 0; day < 30; day++) {
            int expected = ResidentDraw.peddlerPresent(42L, day) ? 1 : 0;
            check(ResidentPlan.wanted(spec, day, null, null, false).size() == expected, "peddler wanted on its days only, day " + day);
        }
    }

    private static void pilotOneDayInThree() {
        int present = 0;
        for (long day = 0; day < 3000; day++) {
            if (ResidentDraw.pilotPresent(9L, day, null)) {
                present++;
            }
        }
        double f = present / 3000.0;
        check(f > 0.28 && f < 0.39, "frequency " + f);
        for (long day = 0; day < 200; day++) {
            check(!ResidentDraw.pilotPresent(9L, day, day), "present on the hiring day");
            check(ResidentDraw.pilotPresent(9L, day + 1, day) == ResidentDraw.pilotPresent(9L, day + 1, null), "next day does not follow the draw");
        }
    }

    private static Path tempDir() throws java.io.IOException {
        return Files.createTempDirectory("residents-test");
    }

    private static void registryRoundTrip() throws Exception {
        Path dir = tempDir();
        ResidentsRegistry.init(dir);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        ResidentsRegistry.setUuid("w", "village:1:2:3", a);
        ResidentsRegistry.setUuid("w", "village:1:2:3:1", b);
        ResidentsRegistry.setHiredDay("w", "village:1:2:3", 12L);
        ResidentsRegistry.flush();
        ResidentsRegistry.init(dir);
        check(a.equals(ResidentsRegistry.uuid("w", "village:1:2:3")), "uuid a");
        check(b.equals(ResidentsRegistry.uuid("w", "village:1:2:3:1")), "uuid b");
        check(Long.valueOf(12L).equals(ResidentsRegistry.hiredDay("w", "village:1:2:3")), "hiredDay");
        check(ResidentsRegistry.hiredDay("w", "village:1:2:3:1") == null, "hiredDay absent");
        ResidentsRegistry.setUuid("w", "village:1:2:3:1", null);
        check(ResidentsRegistry.uuid("w", "village:1:2:3:1") == null, "cleared uuid");
    }

    private static void registrySkipsMalformed() throws Exception {
        Path dir = tempDir();
        UUID ok = UUID.randomUUID();
        Files.writeString(dir.resolve("residents.json"), "{\"worlds\": {\"w\": {\"places\": {"
                + "\"bad\": {\"uuid\": \"pas-un-uuid\"}, \"good\": {\"uuid\": \"" + ok + "\", \"hiredDay\": 4}}}}}");
        ResidentsRegistry.init(dir);
        check(ResidentsRegistry.uuid("w", "bad") == null, "malformed kept");
        check(ok.equals(ResidentsRegistry.uuid("w", "good")), "valid lost");
        check(Long.valueOf(4L).equals(ResidentsRegistry.hiredDay("w", "good")), "valid hiredDay lost");
    }

    private static void forgottenPlacesKeptUntilCleared() throws Exception {
        Path dir = tempDir();
        ResidentsRegistry.init(dir);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        ResidentsRegistry.setUuid("w", "village:1:2:3", a);
        ResidentsRegistry.setUuid("w", "village:1:2:3:1", b);
        ResidentsRegistry.setUuid("w", "village:1:3:3", c);
        ResidentsRegistry.forget("w", "village:1:2");
        check(ResidentsRegistry.uuid("w", "village:1:2:3") == null, "place kept");
        check(ResidentsRegistry.uuid("w", "village:1:2:3:1") == null, "client kept");
        check(c.equals(ResidentsRegistry.uuid("w", "village:1:3:3")), "other village lost");
        check(ResidentsRegistry.forgotten("w").equals(Set.of(a, b)), "forgotten set");
        ResidentsRegistry.flush();
        ResidentsRegistry.init(dir);
        check(ResidentsRegistry.forgotten("w").equals(Set.of(a, b)), "forgotten lost on round trip");
        ResidentsRegistry.clearForgotten("w", a);
        check(ResidentsRegistry.forgotten("w").equals(Set.of(b)), "not cleared");
        ResidentsRegistry.flush();
        ResidentsRegistry.init(dir);
        check(ResidentsRegistry.forgotten("w").equals(Set.of(b)), "cleared state lost on round trip");
    }

    private static ResidentSpec spec(ResidentSpec.Kind kind, int points, long seed) {
        List<ResidentSpec.Point> list = new ArrayList<>();
        for (int i = 0; i < points; i++) {
            list.add(new ResidentSpec.Point(10 * i, 64, 5, 90f * i));
        }
        return new ResidentSpec("village:1:2:0:role", "Village_Test", kind, list, null, seed);
    }

    private static void wantedByKind() {
        List<ResidentPlan.Wanted> standing = ResidentPlan.wanted(spec(ResidentSpec.Kind.STANDING, 1, 5L), 100, null);
        check(standing.size() == 1 && standing.get(0).key().equals("village:1:2:0:role") && !standing.get(0).seated(), "standing key");
        List<ResidentPlan.Wanted> walker = ResidentPlan.wanted(spec(ResidentSpec.Kind.WALKER, 3, 5L), 100, null);
        check(walker.size() == 1 && walker.get(0).point().x() == 0, "walker starts at its first point");
        for (long day = 0; day < 20; day++) {
            List<ResidentPlan.Wanted> patrons = ResidentPlan.wanted(spec(ResidentSpec.Kind.PATRONS, 8, 9L), day, null);
            check(patrons.size() >= 3 && patrons.size() <= 4, "three or four patrons of eight seats on one floor");
            for (ResidentPlan.Wanted w : patrons) {
                check(w.seated() && w.key().startsWith("village:1:2:0:role:"), "patron key " + w.key());
                int i = Integer.parseInt(w.key().substring(w.key().lastIndexOf(':') + 1));
                check(w.point().x() == 10 * i, "patron point is the seat of its index");
            }
            check(patrons.equals(ResidentPlan.wanted(spec(ResidentSpec.Kind.PATRONS, 8, 9L), day, null)), "patrons stable");
        }
        ResidentSpec pilot = spec(ResidentSpec.Kind.PILOT, 1, 3L);
        long presentDay = -1;
        for (long day = 0; day < 100 && presentDay < 0; day++) {
            if (ResidentDraw.pilotPresent(3L, day, null)) {
                presentDay = day;
            }
        }
        check(presentDay >= 0, "a day with a pilot");
        check(ResidentPlan.wanted(pilot, presentDay, null).size() == 1, "pilot present");
        check(ResidentPlan.wanted(pilot, presentDay, presentDay).isEmpty(), "pilot absent the day he was hired");
        check(ResidentPlan.all(spec(ResidentSpec.Kind.PATRONS, 8, 9L)).size() == 8, "every seat is a place");
        check(ResidentPlan.wanted(spec(ResidentSpec.Kind.PATRONS, 0, 9L), 1, null).isEmpty(), "no seat, no patron");
    }

    private static void duplicatePlanKeepsOne() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        check(ResidentPlan.duplicates(List.of(a, b, c), b).equals(List.of(a, c)), "all but the kept one");
        check(ResidentPlan.duplicates(List.of(a, b), null).equals(List.of(b)), "all but the first");
        check(ResidentPlan.duplicates(List.of(), null).isEmpty(), "none");
    }

    private static void waiterRoute() {
        ResidentSpec waiter = spec(ResidentSpec.Kind.WALKER, 3, 1L);
        long[] times = {0, 6_000, 12_000, 18_000};
        int[] expected = {0, 1, 2, 0};
        for (int i = 0; i < times.length; i++) {
            check(ResidentPlan.nextWaiterPoint(waiter, times[i]).x() == 10 * expected[i], "round point at " + times[i]);
        }
        check(ResidentPlan.nextWaiterPoint(waiter, 5_999).x() == 0, "still the first before 6 s");
    }

    private static void nearFilter() {
        ResidentSpec spec = new ResidentSpec("p", "Village_Test", ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(0, 64, 0, 0f)), null, 1L);
        check(ResidentPlan.near(127, 0, spec, 128), "127 blocks is near");
        check(!ResidentPlan.near(129, 0, spec, 128), "129 blocks is far");
        check(ResidentPlan.near(0, -127, spec, 128), "127 on z");
        check(!ResidentPlan.near(100, 100, spec, 128), "diagonal 141 blocks is far");
        ResidentSpec patrons = spec(ResidentSpec.Kind.PATRONS, 3, 1L);
        check(ResidentPlan.near(20, 5, patrons, 5), "one near seat is enough");
        check(!ResidentPlan.near(1000, 1000, new ResidentSpec("p", "r", ResidentSpec.Kind.PATRONS, List.of(), null, 1L), 128), "no point is never near");
    }

    private static ResidentSpec barkeeperSpec(String settlement, int building, double yaw) {
        return new ResidentSpec(settlement + ":" + building + ":barkeeper", VillageResidents.BARKEEPER_ROLE, ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(10, 64, 10, (float) yaw)), null, 1L);
    }

    private static ResidentSpec seatsSpec(String placeId, String role, ResidentSpec.Kind kind) {
        return new ResidentSpec(placeId, role, kind, List.of(new ResidentSpec.Point(10, 64, 14, 0f)), null, 2L);
    }

    private static void barPatronsFaceTheBar() {
        // the barkeeper at (10, 10) faces north (yaw 0), its home is moved 0.35 forward: (10.5, 10.5 - 0.35)
        ResidentSpec bar = barkeeperSpec("tavern:3:4", 1, 0);
        ResidentSpec otherBuilding = barkeeperSpec("tavern:3:4", 2, 90);
        ResidentSpec barPatrons = seatsSpec("tavern:3:4:1:patron_bar", "Village_Patron", ResidentSpec.Kind.PATRONS);
        ResidentSpec tablePatrons = seatsSpec("tavern:3:4:1:patron", "Village_Patron", ResidentSpec.Kind.PATRONS);
        ResidentSpec pilot = seatsSpec("tavern:3:4:1:pilot", "Village_Pilot", ResidentSpec.Kind.PILOT);
        List<ResidentSpec> settlement = List.of(otherBuilding, bar, barPatrons, tablePatrons, pilot);
        check(ResidentPlan.isBarPatrons(barPatrons) && !ResidentPlan.isBarPatrons(tablePatrons) && !ResidentPlan.isBarPatrons(pilot), "bar patrons are the patron_bar spec");
        check(ResidentPlan.barkeeperOf(settlement, barPatrons) == bar, "the barkeeper of the same building");
        check(ResidentPlan.barkeeperOf(settlement, pilot) == bar, "the pilot finds the same barkeeper");
        check(ResidentPlan.barkeeperOf(List.of(otherBuilding, barPatrons), barPatrons) == null, "no barkeeper in the building");
        double[] home = ResidentPlan.barkeeperHome(bar.points().get(0));
        // a patron south of the bar looks north
        Float yaw = ResidentPlan.facingBar(settlement, barPatrons, 10.5, 14.5);
        check(yaw != null && Math.abs(yaw) < 1e-6, "south of the bar, facing north");
        // a patron east of the home looks west (a quarter turn)
        yaw = ResidentPlan.facingBar(settlement, pilot, home[0] + 3, home[1]);
        check(yaw != null && Math.abs(yaw - Math.PI / 2) < 1e-5, "east of the bar, facing west");
        // forward = (-sin yaw, -cos yaw) points from the seat to the home
        float f = ResidentPlan.facingBar(settlement, barPatrons, 7.5, 12.5);
        double fx = -Math.sin(f), fz = -Math.cos(f);
        double dx = home[0] - 7.5, dz = home[1] - 12.5, len = Math.hypot(dx, dz);
        check(Math.abs(fx - dx / len) < 1e-5 && Math.abs(fz - dz / len) < 1e-5, "the gaze points at the barkeeper's home");
        check(ResidentPlan.facingBar(List.of(barPatrons), barPatrons, 10, 14) == null, "without a barkeeper the seat keeps its gaze");
    }

    private static void patronsHaveNoName() {
        ResidentSpec patrons = seatsSpec("tavern:3:4:1:patron", "Village_Patron", ResidentSpec.Kind.PATRONS);
        ResidentSpec guests = seatsSpec("tavern:3:4:1:guest", "Village_Patron", ResidentSpec.Kind.GUESTS);
        check(VillageResidents.nameless(patrons) && VillageResidents.nameless(guests), "patrons and guests have no name");
        for (String role : new String[]{"Village_Barkeeper", "Village_Waiter", "Village_Shopkeeper", "Village_Baker", "Village_Pilot", "Village_Trapper", "Village_Farmer"}) {
            check(!VillageResidents.nameless(seatsSpec("v:1:x", role, ResidentSpec.Kind.STANDING)), role + " keeps its first name");
        }
        for (String lang : new String[]{"en-US", "fr-FR"}) {
            try {
                String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
                check(text.contains("orbis_horizon.chat.village.resident.patron.title = "), lang + " has the title of the patron");
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        }
    }

    private static void genderGivesTheHaircutAColour() {
        for (long seed = 0; seed < 100; seed++) {
            com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
            skin.face = "Face_Neutral"; // a draw without haircut: the game refuses a haircut without colour
            PilotLook.applyGender(skin, seed);
            check(PilotLook.NATURAL_HAIR_COLOURS.contains(PilotLook.colourOf(skin.haircut)), "haircut colour " + skin.haircut);
            skin.haircut = null;
            PilotLook.applyGender(skin, seed, false);
            check(PilotLook.colourOf(skin.haircut) != null, "haircut colour without the rewrite " + skin.haircut);
        }
    }

    /**
     * Parts of an outfit "slot=Id.Colour[.Variant]" against Cosmetics/CharacterCreator in Assets.zip: id, colour and variant exist. The
     * reference Assets.zip is read, and the one of the installed game too when it is there (a part can gain variants between two builds,
     * and the server then refuses the id without one).
     */
    private static void pilotOutfitsExistInTheGame() throws Exception {
        Path zip = Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip");
        check(Files.exists(zip), "Assets.zip present");
        outfitsExistIn(zip);
        Path installed = Path.of(System.getProperty("user.home"), "Library/Application Support/Hytale/install/release/package/game/latest/Assets.zip");
        if (Files.exists(installed)) {
            outfitsExistIn(installed);
        }
    }

    private static void outfitsExistIn(Path zip) throws Exception {
        Map<String, String> files = Map.of("head", "HeadAccessory", "face", "FaceAccessory", "overtop", "Overtops", "undertop", "Undertops",
                "pants", "Pants", "overpants", "Overpants", "shoes", "Shoes", "gloves", "Gloves", "cape", "Capes", "ear", "EarAccessory");
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip.toFile())) {
            org.bson.BsonDocument gradients = new org.bson.BsonDocument();
            for (org.bson.BsonValue g : cosmetics(z, "GradientSets")) {
                gradients.put(g.asDocument().getString("Id").getValue(), g.asDocument().getDocument("Gradients"));
            }
            for (String outfit : new String[]{AirshipCrew.OUTFIT, VillageResidents.TRAPPER_OUTFIT, VillageResidents.FARMER_OUTFIT, VillageResidents.WITCH_OUTFIT,
                    VillageResidents.PEDDLER_OUTFIT}) {
                for (String part : outfit.split(",")) {
                    String[] kv = part.split("=", 2);
                    check(files.containsKey(kv[0]), "known slot " + kv[0]);
                    if (kv[1].equals("none")) {
                        continue;
                    }
                    String[] v = kv[1].split("\\.");
                    org.bson.BsonDocument found = null;
                    for (org.bson.BsonValue p : cosmetics(z, files.get(kv[0]))) {
                        if (p.asDocument().getString("Id").getValue().equals(v[0])) {
                            found = p.asDocument();
                        }
                    }
                    check(found != null, "cosmetic " + v[0] + " exists in " + files.get(kv[0]) + ".json of " + zip);
                    check(v.length >= 2, "cosmetic " + kv[1] + " has a colour");
                    boolean colour = found.containsKey("GradientSet") && gradients.getDocument(found.getString("GradientSet").getValue()).containsKey(v[1])
                            || found.containsKey("Textures") && found.getDocument("Textures").containsKey(v[1]);
                    check(colour, "colour " + v[1] + " exists for " + v[0]);
                    if (found.containsKey("Variants")) {
                        check(v.length >= 3 && found.getDocument("Variants").containsKey(v[2]), "variant of " + kv[1] + " in " + zip);
                    }
                }
            }
        }
    }

    private static org.bson.BsonArray cosmetics(java.util.zip.ZipFile z, String name) throws Exception {
        try (var in = z.getInputStream(z.getEntry("Cosmetics/CharacterCreator/" + name + ".json"))) {
            return org.bson.BsonArray.parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static ResidentSpec ownerSpec(boolean withSeat, long seed) {
        List<ResidentSpec.Point> points = new ArrayList<>(List.of(new ResidentSpec.Point(1, 70, 2, 90f), new ResidentSpec.Point(5, 70, 6, 0f)));
        if (withSeat) {
            points.add(new ResidentSpec.Point(40, 71, 42, 0f));
        }
        return new ResidentSpec("village:1:4:owner", "Village_Owner", ResidentSpec.Kind.OWNER, points, null, seed);
    }

    private static void homeHoursStayInTheirWindows() {
        check(Math.abs(ResidentDraw.SUNRISE_HOUR - 4.8) < 0.01 && Math.abs(ResidentDraw.NIGHTFALL_HOUR - 19.2) < 0.01, "sunrise 4.8 h and nightfall 19.2 h of the game clock");
        Set<Double> backs = new HashSet<>(), outs = new HashSet<>();
        for (long seed = 1; seed <= 1000; seed++) {
            for (long day = 0; day < 30; day++) {
                double[] h = ResidentDraw.homeHours(seed, day);
                check(h[0] >= ResidentDraw.NIGHTFALL_HOUR - 3 && h[0] <= ResidentDraw.NIGHTFALL_HOUR, "return in the 3 h before nightfall: " + h[0]);
                check(h[1] >= ResidentDraw.SUNRISE_HOUR && h[1] <= ResidentDraw.SUNRISE_HOUR + 3, "departure in the 3 h after sunrise: " + h[1]);
                check(h[0] == ResidentDraw.homeHours(seed, day)[0] && h[1] == ResidentDraw.homeHours(seed, day)[1], "stable for a seed and a day");
                if (seed == 7) {
                    backs.add(h[0]);
                    outs.add(h[1]);
                }
            }
        }
        check(backs.size() > 20 && outs.size() > 20, "varies with the day");
        check(ResidentDraw.homeHours(1, 5)[0] != ResidentDraw.homeHours(2, 5)[0], "varies with the seed");
    }

    private static void ownerIsInOnePlaceAtATime() {
        ResidentSpec spec = ownerSpec(true, 4242L);
        Instant start = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(500));
        boolean wasHome = ResidentDraw.atHome(spec.seed(), start);
        int changes = 0;
        for (int minute = 0; minute < 3 * 24 * 60; minute++) {
            Instant t = start.plus(Duration.ofMinutes(minute));
            boolean home = ResidentDraw.atHome(spec.seed(), t);
            if (home != wasHome) {
                changes++;
                wasHome = home;
            }
            List<ResidentPlan.Wanted> w = ResidentPlan.wanted(spec, ResidentDraw.dayOf(t), null, t);
            check(w.size() == 1, "exactly one place at minute " + minute + " (" + w.size() + ")");
            check(w.get(0).key().equals("village:1:4:owner"), "one key whatever the place");
            check(home ? w.get(0).lying() && !w.get(0).seated() && w.get(0).point().equals(spec.points().get(0))
                    : w.get(0).seated() && !w.get(0).lying() && w.get(0).point().equals(spec.points().get(2)), "pose follows the hours at minute " + minute);
        }
        check(changes == 6, "two changes a day over three days (midnight and 6:00 do not move it): " + changes);
        check(ResidentDraw.atHome(spec.seed(), start), "at home at midnight");
        check(ResidentDraw.atHome(spec.seed(), start.plus(Duration.ofHours(23)).plus(Duration.ofMinutes(59))), "at home before midnight");
        check(!ResidentDraw.atHome(spec.seed(), start.plus(Duration.ofHours(12))), "out at noon");
        check(ResidentPlan.all(spec).size() == 1 && ResidentPlan.all(spec).get(0).lying(), "one place, the bed");
        check(ResidentPlan.wanted(spec, 3, null).size() == 1 && ResidentPlan.wanted(spec, 3, null).get(0).lying(), "old signature: at home");
    }

    private static void ownerWithoutDayPlaceStaysHome() {
        ResidentSpec spec = ownerSpec(false, 11L);
        Instant start = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(500));
        for (int minute = 0; minute < 2 * 24 * 60; minute += 5) {
            Instant t = start.plus(Duration.ofMinutes(minute));
            List<ResidentPlan.Wanted> w = ResidentPlan.wanted(spec, ResidentDraw.dayOf(t), null, t);
            check(w.size() == 1 && w.get(0).lying() && w.get(0).point().equals(spec.points().get(0)), "stays in its bed at minute " + minute);
        }
    }

    private static void departedOwnerIsGone() throws Exception {
        Path dir = tempDir();
        ResidentsRegistry.init(dir);
        ResidentSpec spec = ownerSpec(true, 9L);
        Instant t = com.hypixel.hytale.server.core.modules.time.WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(500));
        UUID npc = UUID.randomUUID();
        ResidentsRegistry.setUuid("w", spec.placeId(), npc);
        check(!ResidentsRegistry.departed("w", spec.placeId()), "present at first");
        check(ResidentPlan.wanted(spec, 1, null, t, ResidentsRegistry.departed("w", spec.placeId())).size() == 1, "wanted while present");
        ResidentsRegistry.setDeparted("w", spec.placeId());
        check(ResidentsRegistry.departed("w", spec.placeId()) && !ResidentsRegistry.departed("w", "village:1:5:owner"), "departed is per place");
        check(ResidentPlan.wanted(spec, 1, null, t, ResidentsRegistry.departed("w", spec.placeId())).isEmpty(), "nobody wanted once departed");
        check(npc.equals(ResidentsRegistry.uuid("w", spec.placeId())), "its entity stays recorded until removed");
        ResidentsRegistry.retainPlaces("w", "village:1", Set.of(spec.placeId()));
        check(ResidentsRegistry.departed("w", spec.placeId()), "survives retainPlaces of a kept place");
        ResidentsRegistry.retainPlaces("w", "village:1", Set.of());
        check(ResidentsRegistry.departed("w", spec.placeId()), "survives retainPlaces of an unlisted place");
        ResidentsRegistry.setUuid("w", spec.placeId(), null);
        check(ResidentsRegistry.departed("w", spec.placeId()), "survives the removal of its entity");
        ResidentsRegistry.flush();
        ResidentsRegistry.init(dir);
        check(ResidentsRegistry.departed("w", spec.placeId()), "survives a restart");
        check(ResidentPlan.wanted(spec, 1, null, t, true).isEmpty(), "still nobody after a restart");
        ResidentsRegistry.forget("w", "village:1");
        check(!ResidentsRegistry.departed("w", spec.placeId()), "forgetting the settlement erases the mark");
        UUID stray = UUID.randomUUID();
        ResidentsRegistry.forgetEntity("w", stray);
        check(ResidentsRegistry.forgotten("w").contains(stray), "an entity out of reach is left to the sweep");
    }

    private static void ownerSignNamesNoDepartedOwner() {
        ResidentSpec spec = ownerSpec(false, 5L);
        List<ResidentSpec> specs = List.of(spec);
        check(VillageResidents.ownerNameIn(specs, 5, 70, 6, p -> false) != null, "named while present");
        check(VillageResidents.ownerNameIn(specs, 5, 70, 6, p -> p.equals(spec.placeId())) == null, "nobody named once departed");
        check(VillageResidents.ownerNameIn(specs, 6, 70, 6, p -> false) == null, "another cell names nobody");
    }

    private static void namesDifferInASettlement() {
        for (long s = 0; s < 300; s++) {
            List<ResidentSpec> specs = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                specs.add(new ResidentSpec("v:" + s + ":" + i + ":baker", "Village_Baker", ResidentSpec.Kind.STANDING,
                        List.of(new ResidentSpec.Point(i, 70, 0, 0f)), null, s * 1000 + i));
            }
            specs.add(new ResidentSpec("v:" + s + ":99:pilot", VillageResidents.PILOT_ROLE, ResidentSpec.Kind.PILOT,
                    List.of(new ResidentSpec.Point(0, 70, 9, 0f)), null, s));
            specs.add(new ResidentSpec("v:" + s + ":98:patron", VillageResidents.PATRON_ROLE, ResidentSpec.Kind.PATRONS,
                    List.of(new ResidentSpec.Point(1, 70, 9, 0f)), null, s));
            for (long day = 0; day < 3; day++) {
                Map<String, String> names = VillageResidents.distinctNames(specs, day);
                check(names.size() == 42, "every named resident has a name, and so does the client of the day of the tavern, the other patrons none");
                check(new HashSet<>(names.values()).size() == names.size(), "no first name twice in a settlement");
                if (day > 0) {
                    Map<String, String> before = VillageResidents.distinctNames(specs, day - 1);
                    for (ResidentSpec spec : specs.subList(0, 40)) {
                        check(names.get(spec.placeId()).equals(before.get(spec.placeId())), "a lasting name never follows the pilot's day");
                    }
                }
            }
        }
        // alone in its settlement, a resident keeps the name its seed draws
        ResidentSpec alone = new ResidentSpec("v:1:2:baker", "Village_Baker", ResidentSpec.Kind.STANDING, List.of(new ResidentSpec.Point(0, 70, 0, 0f)), null, 77L);
        long seed = VillageResidents.lookSeed(alone, alone.placeId(), 0);
        check(VillageResidents.distinctNames(List.of(alone), 0).get(alone.placeId()).equals(PilotLook.firstName(seed, VillageResidents.genderOf(alone, seed))), "own draw kept");
        // a name reserved for the station master of the settlement goes to nobody else
        String own = VillageResidents.distinctNames(List.of(alone), 0).get(alone.placeId());
        check(!VillageResidents.distinctNames(List.of(alone), 0, Set.of(own)).get(alone.placeId()).equals(own), "reserved name avoided");
        check(VillageResidents.near(List.of(alone), 60, 0, 64) && !VillageResidents.near(List.of(alone), 70, 0, 64), "station master near the settlement");
        // the master of a station: same first name every time, face of its gender once dressed
        for (int i = 0; i < 200; i++) {
            org.joml.Vector3i origin = new org.joml.Vector3i(i * 37, 70, -i * 11);
            String first = StationMaster.masterFirstName("default", origin);
            check(first.equals(StationMaster.masterFirstName("default", origin)), "stable master name");
            PilotLook.Gender g = StationMaster.masterGender("default", origin);
            check(PilotLook.names(g).contains(first), "master name of his gender");
            com.hypixel.hytale.protocol.PlayerSkin skin = new com.hypixel.hytale.protocol.PlayerSkin();
            skin.face = "Face_Neutral";
            skin.haircut = "Bun.Brown";
            PilotLook.applyGender(skin, StationMaster.masterSeed("default", origin), true, g);
            check(PilotLook.looksLike(skin, g), "master face of his gender");
        }
        for (String lang : List.of("en-US", "fr-FR")) {
            try {
                String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
                for (String key : List.of("transit.master.name = ", "transit.master.nameBoat = ")) {
                    check(text.lines().anyMatch(l -> l.startsWith("orbis_horizon.chat." + key) && l.contains("{name}") && l.contains("{station}")), lang + " " + key + "names the master");
                }
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static void ownerTexts() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            check(text.lines().anyMatch(l -> l.startsWith("orbis_horizon.chat.village.resident.owner.name = ") && l.contains("{name}")), lang + " owner name takes {name}");
            check(text.lines().anyMatch(l -> l.startsWith("orbis_horizon.chat.village.resident.owner.title = ") && !l.contains("{")), lang + " owner title is plain");
        }
        String role = Files.readString(Path.of("worldgen/Server/NPC/Roles/Village/Village_Owner.json"));
        check(role.contains("server.orbis_horizon.chat.village.resident.owner.title"), "role title key");
        check(VillageResidents.roleKey("Village_Owner").equals("owner"), "role key");
    }

    private static void pilotHiringFlag() {
        check(!TransitSettings.pilotHiringInTaverns(), "off at start");
        new ApiResidents().setPilotHiringInTaverns(true);
        check(TransitSettings.pilotHiringInTaverns(), "set by the API");
        TransitSettings.setPilotHiringInTaverns(false);
        check(!TransitSettings.pilotHiringInTaverns(), "reset");
        new ApiResidents().declare(null, "v", List.of());
        new ApiResidents().forget(null, "v");
    }
}
