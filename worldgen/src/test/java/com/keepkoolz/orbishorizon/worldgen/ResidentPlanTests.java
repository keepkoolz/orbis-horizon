package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonDocument;
import org.joml.Vector3i;
import java.util.List;
import java.util.Map;

/** Role markers and seats read from a building prefab. */
final class ResidentPlanTests {
    private static final Map<String, Integer> SEATS = Map.of("Furniture_Village_Chair", 1, "Orbis_Tavern_Settle", 2);
    private static int passed = 0;

    private ResidentPlanTests() {
    }

    static int runAll() {
        run("parseMarkersAndSeats", ResidentPlanTests::parseMarkersAndSeats);
        run("settleCountsTwoPlaces", ResidentPlanTests::settleCountsTwoPlaces);
        run("fillerCellsAreNotCounted", ResidentPlanTests::fillerCellsAreNotCounted);
        run("rotationIsTheYawQuarterTurn", ResidentPlanTests::rotationIsTheYawQuarterTurn);
        run("markersDoNotBlock", ResidentPlanTests::markersDoNotBlock);
        run("invalidLayoutGivesNoResidents", ResidentPlanTests::invalidLayoutGivesNoResidents);
        run("bakeryLayoutValid", ResidentPlanTests::bakeryLayoutValid);
        run("validTavernKeepsItsLayout", ResidentPlanTests::validTavernKeepsItsLayout);
        run("shippedCatalogSeatBlocks", ResidentPlanTests::shippedCatalogSeatBlocks);
        run("otherTypesRefuseRoleMarkers", ResidentPlanTests::otherTypesRefuseRoleMarkers);
        run("drinkEffectsExist", ResidentPlanTests::drinkEffectsExist);
        run("shopItemsExist", ResidentPlanTests::shopItemsExist);
        run("rolesNotSuppressed", ResidentPlanTests::rolesNotSuppressed);
        run("drinkKeysInBothLangs", ResidentPlanTests::drinkKeysInBothLangs);
        run("specsForTavernAndBakery", ResidentPlanTests::specsForTavernAndBakery);
        run("placeIdsStable", ResidentPlanTests::placeIdsStable);
        run("housesHaveNoResidents", ResidentPlanTests::housesHaveNoResidents);
        run("planIsCompleteOnlyWhenEveryBuildingIsPlanned", ResidentPlanTests::planIsCompleteOnlyWhenEveryBuildingIsPlanned);
        run("yawFollowsTheBuildingRotation", ResidentPlanTests::yawFollowsTheBuildingRotation);
        run("pilotSitsAtTheFarthestBarSeat", ResidentPlanTests::pilotSitsAtTheFarthestBarSeat);
        run("realPrefabsHaveValidLayouts", ResidentPlanTests::realPrefabsHaveValidLayouts);
        run("removedVillageKeepsItsResidents", ResidentPlanTests::removedVillageKeepsItsResidents);
        run("waiterRouteWalkable", ResidentPlanTests::waiterRouteWalkable);
        run("cabinLayoutNeedsATrapperRound", ResidentPlanTests::cabinLayoutNeedsATrapperRound);
        run("builtCabinDeclaresItsTrapper", ResidentPlanTests::builtCabinDeclaresItsTrapper);
        run("farmLayoutNeedsThreeFarmerMarkers", ResidentPlanTests::farmLayoutNeedsThreeFarmerMarkers);
        run("farmTakesOnlyFarmerMarkers", ResidentPlanTests::farmTakesOnlyFarmerMarkers);
        run("farmerMarkerRefusedElsewhere", ResidentPlanTests::farmerMarkerRefusedElsewhere);
        run("farmDeclaresOneWalkingFarmer", ResidentPlanTests::farmDeclaresOneWalkingFarmer);
        run("farmerShopFollowsTheBiome", ResidentPlanTests::farmerShopFollowsTheBiome);
        run("farmDeclaresTheShopOfItsBiome", ResidentPlanTests::farmDeclaresTheShopOfItsBiome);
        run("witchLayoutNeedsThreeWitchMarkers", ResidentPlanTests::witchLayoutNeedsThreeWitchMarkers);
        run("witchTakesOnlyWitchMarkers", ResidentPlanTests::witchTakesOnlyWitchMarkers);
        run("witchMarkerRefusedElsewhere", ResidentPlanTests::witchMarkerRefusedElsewhere);
        run("witchDeclaresOneWalkingWitch", ResidentPlanTests::witchDeclaresOneWalkingWitch);
        run("realCabinsHaveATrapperRound", ResidentPlanTests::realCabinsHaveATrapperRound);
        run("shippedFarmLayoutIsValid", ResidentPlanTests::shippedFarmLayoutIsValid);
        run("shippedWitchLayoutIsValid", ResidentPlanTests::shippedWitchLayoutIsValid);
        run("parsesAnimalsFromEntities", ResidentPlanTests::parsesAnimalsFromEntities);
        run("ignoresUnknownAndNonNpcEntities", ResidentPlanTests::ignoresUnknownAndNonNpcEntities);
        run("farmDeclaresOneSpecPerAnimal", ResidentPlanTests::farmDeclaresOneSpecPerAnimal);
        run("animalPointsTurnWithTheBuilding", ResidentPlanTests::animalPointsTurnWithTheBuilding);
        run("farmWithoutKnownAnimalsKeepsItsFarmer", ResidentPlanTests::farmWithoutKnownAnimalsKeepsItsFarmer);
        run("animalsOnlyFromFarms", ResidentPlanTests::animalsOnlyFromFarms);
        run("seedDependsOnTheCell", ResidentPlanTests::seedDependsOnTheCell);
        run("forcedEntriesOfOneCellDrawTheirOwnResidents", ResidentPlanTests::forcedEntriesOfOneCellDrawTheirOwnResidents);
        run("barAndRoomPatronsAreSeparate", ResidentPlanTests::barAndRoomPatronsAreSeparate);
        run("guestsOnlyForAnInn", ResidentPlanTests::guestsOnlyForAnInn);
        run("barkeeperPlaceIsTheMiddleMarker", ResidentPlanTests::barkeeperPlaceIsTheMiddleMarker);
        run("layoutAcceptsSeveralBarkeepersAndRefusesTavernGuests", ResidentPlanTests::layoutAcceptsSeveralBarkeepersAndRefusesTavernGuests);
        run("parseFlagsBarStools", ResidentPlanTests::parseFlagsBarStools);
        run("housesHaveABed", ResidentPlanTests::housesHaveABed);
        run("ownerSpecs", ResidentPlanTests::ownerSpecs);
        run("hamletWithoutPlaceKeepsOwnersHome", ResidentPlanTests::hamletWithoutPlaceKeepsOwnersHome);
        run("ownerDrawIsStable", ResidentPlanTests::ownerDrawIsStable);
        run("peddlerSitsAtATableOfTheBarkeeperFloor", ResidentPlanTests::peddlerSitsAtATableOfTheBarkeeperFloor);
        run("peddlerBenchLeavesBothPlaces", ResidentPlanTests::peddlerBenchLeavesBothPlaces);
        run("noPeddlerWithoutTableOnTheBarkeeperFloor", ResidentPlanTests::noPeddlerWithoutTableOnTheBarkeeperFloor);
        run("peddlerSeatIsStable", ResidentPlanTests::peddlerSeatIsStable);
        run("ownersNeverTakeThePeddlerSeat", ResidentPlanTests::ownersNeverTakeThePeddlerSeat);
        return passed;
    }

    private interface Case {
        void run() throws Exception;
    }

    private static void run(String name, Case c) {
        try {
            c.run();
            passed++;
        } catch (Throwable e) {
            System.err.println("FAILED: ResidentPlanTests." + name);
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static void eq(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    /** A 5 x 4 x 6 stone box with the anchor one block south of it, the prefab anchor at (10, 20, 30), and the extra blocks {x, y, z, rotation} in the box frame. */
    private static String prefab(String[] names, int[][] extra) {
        StringBuilder b = new StringBuilder("{\"version\": 8, \"blockIdVersion\": 11, \"anchorX\": 10, \"anchorY\": 20, \"anchorZ\": 30, \"blocks\": [");
        for (int x = 0; x < 5; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 6; z++) {
                    block(b, "Rock_Stone", new int[] {x, y, z, 0});
                }
            }
        }
        block(b, PrefabAnchors.ANCHOR_BLOCK, new int[] {2, 1, 6, 0});
        for (int i = 0; i < names.length; i++) {
            block(b, names[i], extra[i]);
        }
        b.setLength(b.length() - 1);
        return b.append("]}").toString();
    }

    private static void block(StringBuilder b, String name, int[] p) {
        b.append("{\"x\": ").append(p[0] + 10).append(", \"y\": ").append(p[1] + 20).append(", \"z\": ").append(p[2] + 30)
                .append(", \"name\": \"").append(name).append("\"");
        if (p[3] != 0) {
            b.append(", \"rotation\": ").append(p[3]);
        }
        b.append("},");
    }

    private static final String BARKEEPER = "Orbis_Village_Npc_Barkeeper";
    private static final String WAITER = "Orbis_Village_Npc_Waiter";
    private static final String PILOT = "Orbis_Village_Npc_Pilot";
    private static final String SHOPKEEPER = "Orbis_Village_Npc_Shopkeeper";
    private static final String TRAPPER = "Orbis_Village_Npc_Trapper";
    private static final String FARMER = "Orbis_Village_Npc_Farmer";
    private static final String WITCH = "Orbis_Village_Npc_Witch";
    private static final String BAKER = "Orbis_Village_Npc_Baker";
    private static final String CHAIR = "Furniture_Village_Chair";

    /** A tavern: a barkeeper turned once, two waiters, a pilot and four chairs, all outside the stone box except the chairs. */
    private static String tavern(boolean withPilot) {
        java.util.List<String> names = new java.util.ArrayList<>(List.of(BARKEEPER, WAITER, WAITER));
        java.util.List<int[]> at = new java.util.ArrayList<>(List.of(new int[] {7, 1, 2, 1}, new int[] {7, 1, 3, 0}, new int[] {8, 1, 4, 2}));
        if (withPilot) {
            names.add(PILOT);
            at.add(new int[] {8, 1, 1, 3});
        }
        for (int i = 0; i < 4; i++) {
            names.add(CHAIR);
            at.add(new int[] {i, 1, 1, i});
        }
        return prefab(names.toArray(new String[0]), at.toArray(new int[0][]));
    }

    private static void parseMarkersAndSeats() {
        ResidentLayout l = ResidentLayout.parse(BsonDocument.parse(tavern(true)), SEATS);
        eq(4, l.markers().size());
        eq(new ResidentLayout.Marker("Village_Barkeeper", new Vector3i(7, 1, 2), 1), l.markers().get(0));
        eq(new ResidentLayout.Marker("Village_Waiter", new Vector3i(7, 1, 3), 0), l.markers().get(1));
        eq(new ResidentLayout.Marker("Village_Waiter", new Vector3i(8, 1, 4), 2), l.markers().get(2));
        eq(new ResidentLayout.Marker("Village_Pilot", new Vector3i(8, 1, 1), 3), l.markers().get(3));
        eq(4, l.seats().size());
        for (int i = 0; i < 4; i++) {
            eq(new ResidentLayout.Seat(new Vector3i(i, 1, 1), i), l.seats().get(i));
        }
        eq(null, l.validFor("tavern"));
        eq(null, l.validFor("inn"));
    }

    private static void settleCountsTwoPlaces() {
        ResidentLayout l = ResidentLayout.parse(BsonDocument.parse(prefab(new String[] {"Orbis_Tavern_Settle", CHAIR},
                new int[][] {{1, 1, 1, 2}, {3, 1, 1, 0}})), SEATS);
        eq(3, l.seats().size());
        eq(new ResidentLayout.Seat(new Vector3i(1, 1, 1), 2), l.seats().get(0));
        eq(new ResidentLayout.Seat(new Vector3i(1, 1, 1), 2), l.seats().get(1));
        eq(new ResidentLayout.Seat(new Vector3i(3, 1, 1), 0), l.seats().get(2));
    }

    /** A block with its filler cells: the root first, then cells that repeat the name with a filler value (a later one must not erase the root). */
    private static String withFillers(String name, int[] root, int[][] fillers) {
        String json = prefab(new String[] {name}, new int[][] {root});
        StringBuilder extra = new StringBuilder();
        for (int[] f : fillers) {
            StringBuilder one = new StringBuilder();
            block(one, name, new int[] {f[0], f[1], f[2], root[3]});
            one.setLength(one.length() - 1);
            one.insert(one.length() - 1, ", \"filler\": " + f[3]);
            extra.append(",").append(one);
        }
        return json.substring(0, json.length() - 2) + extra + "]}";
    }

    private static void fillerCellsAreNotCounted() {
        String chair = withFillers(CHAIR, new int[] {1, 1, 1, 0}, new int[][] {{1, 2, 1, 1024}});
        eq(1, ResidentLayout.parse(BsonDocument.parse(chair), SEATS).seats().size());
        String settle = withFillers("Orbis_Tavern_Settle", new int[] {1, 1, 1, 2}, new int[][] {{2, 1, 1, 1024}, {1, 2, 1, 992}, {2, 2, 1, 2016}});
        ResidentLayout l = ResidentLayout.parse(BsonDocument.parse(settle), SEATS);
        eq(2, l.seats().size());
        eq(new ResidentLayout.Seat(new Vector3i(1, 1, 1), 2), l.seats().get(0));
        String marker = withFillers(BAKER, new int[] {7, 1, 1, 0}, new int[][] {{7, 2, 1, 32}});
        eq(1, ResidentLayout.parse(BsonDocument.parse(marker), SEATS).markers().size());
    }

    private static void rotationIsTheYawQuarterTurn() {
        // game index = roll * 16 + pitch * 4 + yaw: 6 is yaw 2 with a pitch, 33 is yaw 1 with a roll of two quarter turns
        ResidentLayout l = ResidentLayout.parse(BsonDocument.parse(prefab(new String[] {CHAIR, CHAIR, CHAIR, CHAIR},
                new int[][] {{0, 1, 1, 6}, {1, 1, 1, 33}, {2, 1, 1, 35}, {3, 1, 1, 7}})), SEATS);
        eq(2, l.seats().get(0).rotation());
        eq(1, l.seats().get(1).rotation());
        eq(3, l.seats().get(2).rotation());
        eq(3, l.seats().get(3).rotation());
    }

    private static void markersDoNotBlock() {
        for (String name : PrefabAnchors.RESIDENT_BLOCKS.keySet()) {
            check(!PrefabAnchors.blocksWalking(name), name + " must not block walking");
            check(PrefabAnchors.isMarker(name), name + " is a marker");
        }
        eq(9, PrefabAnchors.RESIDENT_BLOCKS.size());
        eq("Village_Barkeeper", PrefabAnchors.RESIDENT_BLOCKS.get(BARKEEPER));
        eq("Village_Waiter", PrefabAnchors.RESIDENT_BLOCKS.get(WAITER));
        eq("Village_Pilot", PrefabAnchors.RESIDENT_BLOCKS.get(PILOT));
        eq("Village_Shopkeeper", PrefabAnchors.RESIDENT_BLOCKS.get(SHOPKEEPER));
        eq("Village_Baker", PrefabAnchors.RESIDENT_BLOCKS.get(BAKER));
        eq("Village_Guest", PrefabAnchors.RESIDENT_BLOCKS.get("Orbis_Village_Npc_Guest"));
        check(PrefabAnchors.isMarker(PrefabAnchors.ANCHOR_BLOCK) && PrefabAnchors.isMarker(PrefabAnchors.NPC_BLOCK), "anchor and generic marker");
        check(!PrefabAnchors.isMarker("Rock_Stone") && !PrefabAnchors.isMarker(null), "an ordinary block is no marker");
        BuildingTemplate plain = PrefabAnchors.parse("Test/plain", prefab(new String[0], new int[0][])).template();
        BuildingTemplate marked = PrefabAnchors.parse("Test/marked", tavern(true)).template();
        check(plain != null && marked != null, "both parse");
        eq(plain.minX(), marked.minX());
        eq(plain.maxX(), marked.maxX());
        eq(plain.minZ(), marked.minZ());
        eq(plain.maxZ(), marked.maxZ());
        eq(plain.maxY(), marked.maxY());
        eq(plain.minY(), marked.minY());
    }

    private static VillageAssets.Loaded load(String type, String prefabJson) {
        String seats = "\"seatBlocks\":{\"Furniture_Village_Chair\":1,\"Orbis_Tavern_Settle\":2},";
        VillageCatalog c = VillageCatalog.parse(VillageTests.testCatalog(type, "Test/building").replace("\"biomes\"", seats + "\"biomes\""));
        eq(2, c.seatBlocks().get("Orbis_Tavern_Settle"));
        return VillageAssets.resolve(c, p -> p.equals("Test/building") ? prefabJson : null);
    }

    private static void invalidLayoutGivesNoResidents() {
        String json = tavern(false);
        ResidentLayout l = ResidentLayout.parse(BsonDocument.parse(json), SEATS);
        check(l.validFor("tavern") != null, "a tavern without a pilot is refused");
        check(l.validFor("tavern").contains("pilot"), "the reason names the pilot: " + l.validFor("tavern"));
        VillageAssets.Loaded loaded = load("tavern", json);
        check(loaded.templates().containsKey("Test/building"), "the building is still built");
        check(loaded.layout("Test/building").markers().isEmpty() && loaded.layout("Test/building").seats().isEmpty(), "the kept layout is empty");
        check(loaded.warnings().stream().anyMatch(w -> w.contains("Test/building")), "one warning names the prefab");
        eq(3, loaded.roleCells("Test/building").size());
        check(loaded.layout("Test/unknown").markers().isEmpty(), "an unknown prefab has an empty layout");
    }

    private static void bakeryLayoutValid() {
        String json = prefab(new String[] {SHOPKEEPER, BAKER}, new int[][] {{7, 1, 1, 0}, {7, 1, 3, 2}});
        eq(null, ResidentLayout.parse(BsonDocument.parse(json), SEATS).validFor("bakery"));
        String twoBakers = prefab(new String[] {SHOPKEEPER, BAKER, BAKER}, new int[][] {{7, 1, 1, 0}, {7, 1, 3, 2}, {7, 1, 4, 2}});
        check(ResidentLayout.parse(BsonDocument.parse(twoBakers), SEATS).validFor("bakery") != null, "two bakers are refused");
        VillageAssets.Loaded loaded = load("bakery", json);
        eq(2, loaded.layout("Test/building").markers().size());
        check(loaded.warnings().isEmpty(), "no warning: " + loaded.warnings());
    }

    private static void validTavernKeepsItsLayout() {
        VillageAssets.Loaded loaded = load("tavern", tavern(true));
        eq(4, loaded.layout("Test/building").markers().size());
        eq(4, loaded.layout("Test/building").seats().size());
        check(loaded.warnings().isEmpty(), "no warning: " + loaded.warnings());
    }

    private static void shippedCatalogSeatBlocks() throws Exception {
        VillageCatalog c = VillageCatalog.parse(java.nio.file.Files.readString(java.nio.file.Path.of("worldgen/Server/Villages/catalog.json")));
        eq(11, c.seatBlocks().size());
        eq(1, c.seatBlocks().get("Furniture_Village_Chair"));
        eq(2, c.seatBlocks().get("Orbis_Tavern_Settle_Emerald"));
        eq(2, c.seatBlocks().get("Furniture_Tavern_Bench"));
    }

    private static void otherTypesRefuseRoleMarkers() {
        eq(null, ResidentLayout.parse(BsonDocument.parse(prefab(new String[0], new int[0][])), SEATS).validFor("house"));
        String json = prefab(new String[] {BAKER}, new int[][] {{7, 1, 1, 0}});
        check(ResidentLayout.parse(BsonDocument.parse(json), SEATS).validFor("house") != null, "a house with a role marker is refused");
        VillageAssets.Loaded loaded = load("house", json);
        check(loaded.templates().containsKey("Test/building"), "the house is still built");
        check(loaded.layout("Test/building").markers().isEmpty(), "no resident in a house");
    }

    private static final java.nio.file.Path ASSETS_ZIP = java.nio.file.Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip");
    private static final java.nio.file.Path DRINKS = java.nio.file.Path.of("worldgen/Server/Item/Items/Village/Drinks");
    private static final java.nio.file.Path ROLES = java.nio.file.Path.of("worldgen/Server/NPC/Roles/Village");

    private static BsonDocument json(java.nio.file.Path p) throws Exception {
        return BsonDocument.parse(java.nio.file.Files.readString(p));
    }

    private static java.util.List<java.nio.file.Path> files(java.nio.file.Path dir) throws Exception {
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.list(dir)) {
            return s.filter(f -> f.toString().endsWith(".json")).sorted().toList();
        }
    }

    /** Every EffectId of an item's Effect interaction list. */
    private static java.util.List<String> effectIds(BsonDocument item) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (org.bson.BsonValue e : item.getDocument("InteractionVars").getDocument("Effect").getArray("Interactions")) {
            ids.add(e.asDocument().getString("EffectId").getValue());
        }
        return ids;
    }

    private static void drinkEffectsExist() throws Exception {
        java.util.List<java.nio.file.Path> drinks = files(DRINKS);
        eq(9, drinks.size());
        if (!java.nio.file.Files.exists(ASSETS_ZIP)) {
            System.out.println("drinkEffectsExist: Assets.zip not on this machine, effects not checked");
            return;
        }
        java.util.Set<String> known = new java.util.HashSet<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(ASSETS_ZIP.toFile())) {
            zip.stream().map(java.util.zip.ZipEntry::getName).filter(n -> n.startsWith("Server/Entity/Effects/") && n.endsWith(".json"))
                    .forEach(n -> known.add(n.substring(n.lastIndexOf('/') + 1, n.length() - 5)));
        }
        for (java.nio.file.Path d : drinks) {
            java.util.List<String> ids = effectIds(json(d));
            check(!ids.isEmpty(), d + " has no effect");
            for (String id : ids) {
                check(known.contains(id), d + " cites the unknown effect " + id);
            }
        }
    }

    private static void shopItemsExist() throws Exception {
        java.util.Set<String> ours = new java.util.HashSet<>();
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(java.nio.file.Path.of("worldgen/Server/Item/Items"))) {
            s.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                String n = f.getFileName().toString();
                ours.add(n.substring(0, n.length() - 5));
            });
        }
        java.util.Set<String> game = new java.util.HashSet<>();
        boolean haveZip = java.nio.file.Files.exists(ASSETS_ZIP);
        if (haveZip) {
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(ASSETS_ZIP.toFile())) {
                zip.stream().map(java.util.zip.ZipEntry::getName).filter(n -> n.startsWith("Server/Item/Items/") && n.endsWith(".json"))
                        .forEach(n -> game.add(n.substring(n.lastIndexOf('/') + 1, n.length() - 5)));
            }
        } else {
            System.out.println("shopItemsExist: Assets.zip not on this machine, game items not checked");
        }
        int trades = 0;
        for (String shop : new String[] {"Orbis_Village_Tavern", "Orbis_Village_Bakery", "Orbis_Village_Trapper", "Orbis_Village_Farmer", "Orbis_Village_Farmer_Warm", "Orbis_Village_Farmer_Cold", "Orbis_Village_Witch", "Orbis_Village_Peddler"}) {
            BsonDocument o = json(java.nio.file.Path.of("worldgen/Server/BarterShops/" + shop + ".json"));
            java.util.List<BsonDocument> all = new java.util.ArrayList<>();
            for (org.bson.BsonValue slot : o.getArray("TradeSlots")) {
                // a fixed slot holds one trade, a pool slot the trades it draws from
                if (slot.asDocument().containsKey("Trade")) {
                    all.add(slot.asDocument().getDocument("Trade"));
                } else {
                    slot.asDocument().getArray("Trades").forEach(t -> all.add(t.asDocument()));
                }
            }
            for (BsonDocument trade : all) {
                java.util.List<String> ids = new java.util.ArrayList<>();
                ids.add(trade.getDocument("Output").getString("ItemId").getValue());
                for (org.bson.BsonValue in : trade.getArray("Input")) {
                    ids.add(in.asDocument().getString("ItemId").getValue());
                }
                for (String id : ids) {
                    check(ours.contains(id) || !haveZip || game.contains(id), shop + " cites the unknown item " + id);
                }
                trades++;
            }
        }
        eq(246, trades);
    }

    private static void rolesNotSuppressed() throws Exception {
        java.util.List<java.nio.file.Path> roles = files(ROLES);
        eq(11, roles.size());
        for (java.nio.file.Path r : roles) {
            String text = java.nio.file.Files.readString(r);
            for (String banned : new String[] {"Aggressive", "Outlander", "Scarak"}) {
                check(!text.contains(banned), r + " cites " + banned);
            }
            check(json(r).getBoolean("Invulnerable").getValue(), r + " is not invulnerable");
        }
    }

    private static java.util.Map<String, String> lang(String locale) throws Exception {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("worldgen/Server/Languages/" + locale + "/server.lang"))) {
            int i = line.indexOf(" = ");
            if (i > 0) {
                m.put(line.substring(0, i).trim(), line.substring(i + 3));
            }
        }
        return m;
    }

    private static void drinkKeysInBothLangs() throws Exception {
        java.util.Map<String, String> en = lang("en-US");
        java.util.Map<String, String> fr = lang("fr-FR");
        for (java.nio.file.Path d : files(DRINKS)) {
            String id = d.getFileName().toString().replace(".json", "").toLowerCase(java.util.Locale.ROOT);
            for (String suffix : new String[] {".name", ".description"}) {
                String key = "orbis_horizon.items." + id + suffix;
                check(en.getOrDefault(key, "").length() > 0, "en-US lacks " + key);
                check(fr.getOrDefault(key, "").length() > 0, "fr-FR lacks " + key);
            }
            BsonDocument tp = json(d).getDocument("TranslationProperties");
            eq("server.orbis_horizon.items." + id + ".name", tp.getString("Name").getValue());
            eq("server.orbis_horizon.items." + id + ".description", tp.getString("Description").getValue());
        }
    }

    private static ResidentLayout.Marker marker(String role, int x, int y, int z, int rotation) {
        return new ResidentLayout.Marker(role, new Vector3i(x, y, z), rotation);
    }

    private static ResidentLayout tavernLayout() {
        return new ResidentLayout(List.of(marker("Village_Barkeeper", 1, 0, 2, 0), marker("Village_Waiter", 2, 0, 3, 0),
                marker("Village_Waiter", 4, 0, 3, 1), marker("Village_Pilot", 5, 0, 1, 2)),
                List.of(new ResidentLayout.Seat(new Vector3i(3, 0, 5), 0), new ResidentLayout.Seat(new Vector3i(6, 0, 5), 1),
                        new ResidentLayout.Seat(new Vector3i(6, 0, 5), 1), new ResidentLayout.Seat(new Vector3i(7, 0, 2), 3)), List.of());
    }

    private static ResidentLayout bakeryLayout() {
        return new ResidentLayout(List.of(marker("Village_Shopkeeper", 1, 0, 1, 0), marker("Village_Baker", 3, 0, 2, 3)), List.of(), List.of());
    }

    private static GeneratedVillages.Entry entry() {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 4, -7, 1000L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {0, 0}));
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation none = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None;
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation ninety = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety;
        e.buildings.add(new GeneratedVillages.Built("house", "House_001", 0, 70, 0, none, List.of()));
        e.buildings.add(new GeneratedVillages.Built("tavern", "Tavern_001", 100, 70, 200, none, List.of()));
        e.buildings.add(new GeneratedVillages.Built("bakery", "Bakery_001", 300, 71, 400, ninety, List.of()));
        return e;
    }

    private static ResidentLayout layoutOf(String prefab) {
        return prefab.startsWith("Tavern") ? tavernLayout() : prefab.startsWith("Bakery") ? bakeryLayout() : ResidentLayout.EMPTY;
    }

    private static com.keepkoolz.orbishorizon.api.ResidentSpec spec(List<com.keepkoolz.orbishorizon.api.ResidentSpec> all, String id) {
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
            if (s.placeId().equals(id)) {
                return s;
            }
        }
        throw new AssertionError("no spec " + id + " in " + all);
    }

    private static void specsForTavernAndBakery() {
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = SettlementResidents.specs(entry(), ResidentPlanTests::layoutOf);
        // the barkeeper, one waiter spec, the pilot, the patrons, the peddler, the shopkeeper and the baker
        eq(7, all.size());
        String v = "village:4:-7:";
        com.keepkoolz.orbishorizon.api.ResidentSpec bar = spec(all, v + "1:barkeeper");
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.STANDING, bar.kind());
        eq("tavern", bar.shop());
        eq(SettlementResidents.buildingSeed(entry(), 1), bar.seed());
        eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(101, 70, 202, 180f), bar.points().get(0));
        com.keepkoolz.orbishorizon.api.ResidentSpec waiter = spec(all, v + "1:waiter");
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.WALKER, waiter.kind());
        eq(2, waiter.points().size());
        eq(102, waiter.points().get(0).x());
        eq(104, waiter.points().get(1).x());
        com.keepkoolz.orbishorizon.api.ResidentSpec pilot = spec(all, v + "1:pilot");
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PILOT, pilot.kind());
        eq(null, pilot.shop());
        com.keepkoolz.orbishorizon.api.ResidentSpec patrons = spec(all, v + "1:patron");
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PATRONS, patrons.kind());
        // the peddler takes the cell (3, 0, 5), so three table places remain (the settle counts twice, at indices 0 and 1)
        eq(new Vector3i(3, 0, 5), SettlementResidents.peddlerSeat(tavernLayout(), SettlementResidents.residentSeed(entry(), 1)).cell());
        eq(new Vector3i(3, 0, 5), peddlerCell(spec(all, v + "1:peddler")));
        eq(3, patrons.points().size());
        eq(patrons.points().get(0), patrons.points().get(1));
        // the bakery turned a quarter: (x, z) becomes (-z, x) or (z, -x) from its origin
        com.keepkoolz.orbishorizon.api.ResidentSpec shop = spec(all, v + "2:shopkeeper");
        eq("bakery", shop.shop());
        eq(SettlementResidents.buildingSeed(entry(), 2), shop.seed());
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation ninety = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety;
        Vector3i expected = ninety.rotateYaw(new Vector3i(1, 0, 1), new Vector3i()).add(300, 71, 400);
        eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(expected.x, expected.y, expected.z, 
                SettlementResidents.yawDegrees(ninety, 0)), shop.points().get(0));
        eq(null, spec(all, v + "2:baker").shop());
    }

    private static GeneratedVillages.Entry entryAt(int cellX, int cellZ, String type, String prefab) {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", cellX, cellZ, 1000L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {0, 0}));
        e.buildings.add(new GeneratedVillages.Built(type, prefab, 100, 70, 200,
                com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None, List.of()));
        return e;
    }

    private static List<com.keepkoolz.orbishorizon.api.ResidentSpec> specsOf(GeneratedVillages.Entry e, ResidentLayout layout) {
        return SettlementResidents.specs(e, p -> layout);
    }

    private static ResidentLayout barLayout(List<ResidentLayout.Marker> markers, List<ResidentLayout.Seat> seats) {
        return new ResidentLayout(markers, seats, List.of());
    }

    private static void seedDependsOnTheCell() {
        GeneratedVillages.Entry a = entryAt(4, -7, "tavern", "Tavern_001");
        GeneratedVillages.Entry b = entryAt(5, -7, "tavern", "Tavern_001");
        GeneratedVillages.Entry c = entryAt(4, -8, "tavern", "Tavern_001");
        long sa = spec(specsOf(a, tavernLayout()), "village:4:-7:0:barkeeper").seed();
        long sb = spec(specsOf(b, tavernLayout()), "village:5:-7:0:barkeeper").seed();
        long sc = spec(specsOf(c, tavernLayout()), "village:4:-8:0:barkeeper").seed();
        check(sa != sb && sa != sc && sb != sc, "taverns of different cells share a draw: " + sa + " " + sb + " " + sc);
        eq(sa, SettlementResidents.buildingSeed(a, 0));
        check(SettlementResidents.buildingSeed(a, 0) != SettlementResidents.buildingSeed(a, 1), "buildings of one entry share a draw");
    }

    /** Forced entries of one cell draw their own residents, and keep the sale draw of the cell; other entries are unchanged. */
    private static void forcedEntriesOfOneCellDrawTheirOwnResidents() {
        GeneratedVillages.Entry a = entryAt(4, -7, "tavern", "Tavern_001");
        GeneratedVillages.Entry b = new GeneratedVillages.Entry("w", 4, -7, 1000L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {300, 500}));
        b.buildings.addAll(a.buildings);
        GeneratedVillages.Entry c = new GeneratedVillages.Entry("w", 4, -7, 1000L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {900, 20}));
        c.buildings.addAll(a.buildings);
        b.forced = true;
        c.forced = true;
        eq(SettlementResidents.buildingSeed(a, 0), SettlementResidents.residentSeed(a, 0));
        eq(SettlementResidents.buildingSeed(b, 0), SettlementResidents.buildingSeed(c, 0));
        long sa = SettlementResidents.residentSeed(a, 0);
        long sb = SettlementResidents.residentSeed(b, 0);
        long sc = SettlementResidents.residentSeed(c, 0);
        check(sa != sb && sa != sc && sb != sc, "forced entries of one cell share a resident draw: " + sa + " " + sb + " " + sc);
        String id = SettlementLocks.id(b) + ":0:pilot";
        eq(sb, spec(specsOf(b, tavernLayout()), id).seed());
    }

    private static void barAndRoomPatronsAreSeparate() {
        ResidentLayout l = barLayout(tavernLayout().markers(), List.of(
                new ResidentLayout.Seat(new Vector3i(1, 0, 4), 0, true), new ResidentLayout.Seat(new Vector3i(2, 0, 4), 0, true),
                new ResidentLayout.Seat(new Vector3i(3, 0, 4), 0, true),
                new ResidentLayout.Seat(new Vector3i(5, 0, 5), 1), new ResidentLayout.Seat(new Vector3i(6, 0, 5), 1),
                new ResidentLayout.Seat(new Vector3i(7, 0, 5), 1)));
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = specsOf(entryAt(4, -7, "tavern", "Tavern_001"), l);
        com.keepkoolz.orbishorizon.api.ResidentSpec bar = spec(all, "village:4:-7:0:patron_bar");
        com.keepkoolz.orbishorizon.api.ResidentSpec room = spec(all, "village:4:-7:0:patron");
        eq(2, bar.points().size());
        // three table places, one of them is the seat of the peddler
        eq(2, room.points().size());
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PATRONS, bar.kind());
        eq("Village_Patron", bar.role());
        // no empty spec: seats of one group only
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> onlyRoom = specsOf(entryAt(4, -7, "tavern", "Tavern_001"), tavernLayout());
        eq(null, findOrNull(onlyRoom, "village:4:-7:0:patron_bar"));
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> onlyBar = specsOf(entryAt(4, -7, "tavern", "Tavern_001"),
                barLayout(tavernLayout().markers(), List.of(new ResidentLayout.Seat(new Vector3i(1, 0, 4), 0, true))));
        eq(null, findOrNull(onlyBar, "village:4:-7:0:patron"));
        check(findOrNull(onlyBar, "village:4:-7:0:patron_bar") != null, "bar spec present");
        // a stool of an upper floor is not at the bar: its patron sits with the tables
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> floors = specsOf(entryAt(4, -7, "tavern", "Tavern_001"), barLayout(tavernLayout().markers(),
                List.of(new ResidentLayout.Seat(new Vector3i(1, 0, 4), 0, true), new ResidentLayout.Seat(new Vector3i(2, 5, 4), 0, true),
                        new ResidentLayout.Seat(new Vector3i(5, 0, 5), 1))));
        eq(1, spec(floors, "village:4:-7:0:patron_bar").points().size());
        eq(70, spec(floors, "village:4:-7:0:patron_bar").points().get(0).y());
        // the only table place of the barkeeper's floor is the seat of the peddler: the upstairs stool remains
        eq(1, spec(floors, "village:4:-7:0:patron").points().size());
        check(spec(floors, "village:4:-7:0:patron").points().stream().anyMatch(p -> p.y() == 75), "upstairs stool among the table seats");
    }

    private static void pilotSitsAtTheFarthestBarSeat() {
        // barkeeper at (1,0,2); bar seats at (3,0,4), (9,0,4) and (-5,0,4) tie-free, then a tie
        ResidentLayout l = barLayout(tavernLayout().markers(), List.of(
                new ResidentLayout.Seat(new Vector3i(3, 0, 4), 0, true), new ResidentLayout.Seat(new Vector3i(9, 0, 2), 0, true),
                new ResidentLayout.Seat(new Vector3i(5, 0, 5), 1)));
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = specsOf(entryAt(4, -7, "tavern", "Tavern_001"), l);
        com.keepkoolz.orbishorizon.api.ResidentSpec pilot = spec(all, "village:4:-7:0:pilot");
        eq(1, pilot.points().size());
        eq(109, pilot.points().get(0).x());
        eq(202, pilot.points().get(0).z());
        // faces the barkeeper at -x: forward (-sin yaw, -cos yaw) = (-1, 0) gives yaw 90
        check(Math.abs(pilot.points().get(0).yaw() - 90f) < 0.01f, "pilot faces the barkeeper: " + pilot.points().get(0).yaw());
        eq(1, spec(all, "village:4:-7:0:patron_bar").points().size());
        eq(103, spec(all, "village:4:-7:0:patron_bar").points().get(0).x());
        // a tie goes to the first in reading order (smaller z)
        ResidentLayout tie = barLayout(tavernLayout().markers(), List.of(
                new ResidentLayout.Seat(new Vector3i(1, 0, 3), 0, true), new ResidentLayout.Seat(new Vector3i(1, 0, 6), 0, true),
                new ResidentLayout.Seat(new Vector3i(1, 0, -2), 0, true)));
        com.keepkoolz.orbishorizon.api.ResidentSpec tp = spec(specsOf(entryAt(4, -7, "tavern", "Tavern_001"), tie), "village:4:-7:0:pilot");
        eq(198, tp.points().get(0).z());
        // fewer than two bar seats: the pilot stays at its marker and the bar keeps its seat
        ResidentLayout one = barLayout(tavernLayout().markers(), List.of(new ResidentLayout.Seat(new Vector3i(3, 0, 4), 0, true)));
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> few = specsOf(entryAt(4, -7, "tavern", "Tavern_001"), one);
        eq(105, spec(few, "village:4:-7:0:pilot").points().get(0).x());
        eq(1, spec(few, "village:4:-7:0:patron_bar").points().size());
        // a farther stool on an upper floor is not at the bar: the pilot takes the farthest one of the barkeeper's floor
        ResidentLayout floors = barLayout(tavernLayout().markers(), List.of(
                new ResidentLayout.Seat(new Vector3i(3, 0, 4), 0, true), new ResidentLayout.Seat(new Vector3i(9, 0, 2), 0, true),
                new ResidentLayout.Seat(new Vector3i(20, 5, 2), 0, true)));
        com.keepkoolz.orbishorizon.api.ResidentSpec up = spec(specsOf(entryAt(4, -7, "tavern", "Tavern_001"), floors), "village:4:-7:0:pilot");
        eq(109, up.points().get(0).x());
        eq(70, up.points().get(0).y());
        // one bar seat downstairs and the others upstairs: the pilot stands at its marker
        ResidentLayout upstairs = barLayout(tavernLayout().markers(), List.of(
                new ResidentLayout.Seat(new Vector3i(3, 0, 4), 0, true), new ResidentLayout.Seat(new Vector3i(9, 5, 2), 0, true),
                new ResidentLayout.Seat(new Vector3i(20, 5, 2), 0, true)));
        eq(105, spec(specsOf(entryAt(4, -7, "tavern", "Tavern_001"), upstairs), "village:4:-7:0:pilot").points().get(0).x());
    }

    private static com.keepkoolz.orbishorizon.api.ResidentSpec findOrNull(List<com.keepkoolz.orbishorizon.api.ResidentSpec> all, String id) {
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
            if (s.placeId().equals(id)) {
                return s;
            }
        }
        return null;
    }

    private static void guestsOnlyForAnInn() {
        List<ResidentLayout.Marker> markers = new java.util.ArrayList<>(tavernLayout().markers());
        markers.add(marker("Village_Guest", 8, 1, 2, 1));
        markers.add(marker("Village_Guest", 9, 1, 4, 3));
        ResidentLayout l = barLayout(markers, tavernLayout().seats());
        com.keepkoolz.orbishorizon.api.ResidentSpec guests = spec(specsOf(entryAt(4, -7, "inn", "Inn_001"), l), "village:4:-7:0:guest");
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.GUESTS, guests.kind());
        eq("Village_Patron", guests.role());
        eq(2, guests.points().size());
        eq(108, guests.points().get(0).x());
        eq(109, guests.points().get(1).x());
        eq(null, findOrNull(specsOf(entryAt(4, -7, "tavern", "Tavern_001"), l), "village:4:-7:0:guest"));
        eq(null, findOrNull(specsOf(entryAt(4, -7, "inn", "Inn_001"), tavernLayout()), "village:4:-7:0:guest"));
    }

    private static void barkeeperPlaceIsTheMiddleMarker() {
        // markers in reading order: left end, far end, middle of the counter
        List<ResidentLayout.Marker> markers = List.of(marker("Village_Barkeeper", 1, 0, 2, 0), marker("Village_Barkeeper", 9, 0, 2, 0),
                marker("Village_Barkeeper", 5, 0, 2, 0), marker("Village_Waiter", 2, 0, 3, 0), marker("Village_Waiter", 4, 0, 3, 1),
                marker("Village_Pilot", 5, 0, 1, 2));
        com.keepkoolz.orbishorizon.api.ResidentSpec bar = spec(
                specsOf(entryAt(4, -7, "tavern", "Tavern_001"), barLayout(markers, tavernLayout().seats())), "village:4:-7:0:barkeeper");
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.STANDING, bar.kind());
        eq("tavern", bar.shop());
        eq(3, bar.points().size());
        eq(105, bar.points().get(0).x());
        eq(101, bar.points().get(1).x());
        eq(109, bar.points().get(2).x());
        // a single marker stays a single point
        eq(1, spec(specsOf(entryAt(4, -7, "tavern", "Tavern_001"), tavernLayout()), "village:4:-7:0:barkeeper").points().size());
    }

    private static void layoutAcceptsSeveralBarkeepersAndRefusesTavernGuests() {
        List<ResidentLayout.Marker> markers = new java.util.ArrayList<>(tavernLayout().markers());
        markers.add(marker("Village_Barkeeper", 3, 0, 2, 0));
        markers.add(marker("Village_Waiter", 6, 0, 3, 0));
        List<ResidentLayout.Seat> seats = tavernLayout().seats();
        eq(null, barLayout(markers, seats).validFor("tavern"));
        eq(null, barLayout(markers, seats).validFor("inn"));
        List<ResidentLayout.Marker> none = new java.util.ArrayList<>(tavernLayout().markers());
        none.removeIf(m -> m.role().equals("Village_Barkeeper"));
        check(barLayout(none, seats).validFor("tavern") != null, "no barkeeper is refused");
        List<ResidentLayout.Marker> guest = new java.util.ArrayList<>(tavernLayout().markers());
        guest.add(marker("Village_Guest", 8, 1, 2, 1));
        eq(null, barLayout(guest, seats).validFor("inn"));
        check(barLayout(guest, seats).validFor("tavern") != null, "a tavern takes no guest marker");
        check(barLayout(guest, seats).validFor("bakery") != null, "a bakery takes no guest marker");
    }

    private static void parseFlagsBarStools() {
        Map<String, Integer> seats = Map.of("Furniture_Village_Chair", 1, "Furniture_Tavern_Stool", 1, "Furniture_Faun_Stool", 1);
        String json = "{\"anchorX\":0,\"anchorY\":0,\"anchorZ\":0,\"blocks\":["
                + "{\"x\":0,\"y\":0,\"z\":0,\"name\":\"Furniture_Tavern_Stool\"},"
                + "{\"x\":1,\"y\":0,\"z\":0,\"name\":\"Furniture_Faun_Stool\"},"
                + "{\"x\":2,\"y\":0,\"z\":0,\"name\":\"Furniture_Village_Chair\"},"
                + "{\"x\":3,\"y\":0,\"z\":0,\"name\":\"Orbis_Village_Npc_Guest\",\"rotation\":1}]}";
        ResidentLayout l = ResidentLayout.parse(BsonDocument.parse(json), seats);
        eq(3, l.seats().size());
        check(l.seats().get(0).bar() && l.seats().get(1).bar() && !l.seats().get(2).bar(), "stools are the bar seats: " + l.seats());
        eq(new ResidentLayout.Marker("Village_Guest", new Vector3i(3, 0, 0), 1), l.markers().get(0));
    }

    private static void removedVillageKeepsItsResidents() {
        GeneratedVillages.Entry built = entry();
        built.state = GeneratedVillages.State.BUILT;
        GeneratedVillages.Entry removed = entry();
        removed.state = GeneratedVillages.State.REMOVED;
        GeneratedVillages.Entry abandoned = entry();
        abandoned.state = GeneratedVillages.State.ABANDONED;
        GeneratedVillages.Entry empty = new GeneratedVillages.Entry("w", 1, 1, 5L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {0, 0}));
        empty.state = GeneratedVillages.State.BUILT;
        eq(2, SettlementResidents.declarable(List.of(built, removed, abandoned, empty)).size());
    }

    private static void placeIdsStable() {
        List<String> a = new java.util.ArrayList<>();
        List<String> b = new java.util.ArrayList<>();
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : SettlementResidents.specs(entry(), ResidentPlanTests::layoutOf)) {
            a.add(s.placeId());
        }
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : SettlementResidents.specs(entry(), ResidentPlanTests::layoutOf)) {
            b.add(s.placeId());
        }
        eq(a, b);
        check(a.contains("village:4:-7:1:barkeeper"), "barkeeper id " + a);
        eq(a.size(), new java.util.HashSet<>(a).size());
    }

    private static void planIsCompleteOnlyWhenEveryBuildingIsPlanned() {
        check(SettlementResidents.plan(entry(), ResidentPlanTests::layoutOf).complete(), "every building planned");
        check(!SettlementResidents.plan(entry(), p -> p.startsWith("Bakery") ? null : layoutOf(p)).complete(), "a bakery without layout");
        check(!SettlementResidents.plan(entry(), p -> {
            if (p.startsWith("Tavern")) {
                throw new IllegalStateException("layout failed");
            }
            return layoutOf(p);
        }).complete(), "a tavern whose layout fails");
        check(SettlementResidents.plan(entry(), p -> p.startsWith("House") ? null : layoutOf(p)).complete(), "a house needs no layout");
    }

    private static void housesHaveNoResidents() {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 1, 2, 5L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {0, 0}));
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation none = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None;
        for (String type : new String[] {"house", "fountain", "well", "station"}) {
            e.buildings.add(new GeneratedVillages.Built(type, "P", 0, 0, 0, none, List.of()));
        }
        eq(0, SettlementResidents.specs(e, p -> tavernLayout()).size());
    }

    private static void yawFollowsTheBuildingRotation() {
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation none = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None;
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation ninety = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety;
        // a marker with no turn looks towards +z: which the station master convention reads as 180 degrees
        float a = SettlementResidents.yawDegrees(none, 0);
        float b = SettlementResidents.yawDegrees(ninety, 0);
        float d = Math.abs(((b - a) % 360 + 360) % 360);
        check(Math.abs(d - 90) < 0.01f || Math.abs(d - 270) < 0.01f, "quarter turn of the building turns the gaze by 90 degrees: " + a + " " + b);
        // the gaze of a +z facing direction, as the station master computes it
        float masterConvention = (float) Math.toDegrees(Math.atan2(-0.0, -1.0));
        check(Math.abs(Math.abs(a) - Math.abs(masterConvention)) < 0.01f, "facing +z gives " + a);
        // a quarter turn of the marker equals a quarter turn of the building
        float c = SettlementResidents.yawDegrees(none, 1);
        float dm = Math.abs(((c - a) % 360 + 360) % 360);
        check(Math.abs(dm - 90) < 0.01f || Math.abs(dm - 270) < 0.01f, "marker quarter turn is 90 degrees");
    }

    private static final String[][] REAL_PREFABS = {{"tavern", "Tavern"}, {"inn", "Inn"}, {"bakery", "Bakery"}};

    private static java.nio.file.Path prefabFile(String dir, int variant) {
        return java.nio.file.Path.of("worldgen/Server/Prefabs/Village/" + dir + "/" + dir + "_00" + variant + ".prefab.json");
    }

    private static Map<String, Integer> shippedSeatBlocks() throws Exception {
        return VillageCatalog.parse(java.nio.file.Files.readString(java.nio.file.Path.of("worldgen/Server/Villages/catalog.json"))).seatBlocks();
    }

    /** The six shipped building prefabs carry a layout valid for their type, and no role marker shares its cell with another block. */
    private static void realPrefabsHaveValidLayouts() throws Exception {
        Map<String, Integer> seats = shippedSeatBlocks();
        for (String[] t : REAL_PREFABS) {
            for (int variant = 1; variant <= 2; variant++) {
                BsonDocument doc = json(prefabFile(t[1], variant));
                String where = t[1] + "_00" + variant;
                ResidentLayout layout = ResidentLayout.parse(doc, seats);
                eq(null, layout.validFor(t[0]));
                if (t[0].equals("tavern") || t[0].equals("inn")) {
                    long bars = layout.seats().stream().filter(s -> s.bar() && s.cell().y == 0).count();
                    check(bars >= 2, where + " has at least two bar seats on the barkeeper's floor, so its pilot sits at the bar");
                    check(SettlementResidents.peddlerSeat(layout, 0L) != null, where + " has a table seat on the barkeeper's floor for its peddler");
                }
                check(!layout.markers().isEmpty(), where + " has role markers");
                java.util.Map<String, Integer> byCell = new java.util.HashMap<>();
                for (org.bson.BsonValue v : doc.getArray("blocks")) {
                    BsonDocument b = v.asDocument();
                    if (!b.getString("name").getValue().equals("Empty")) {
                        byCell.merge(b.getNumber("x").intValue() + "," + b.getNumber("y").intValue() + "," + b.getNumber("z").intValue(), 1, Integer::sum);
                    }
                }
                for (org.bson.BsonValue v : doc.getArray("blocks")) {
                    BsonDocument b = v.asDocument();
                    String name = b.getString("name").getValue();
                    if (PrefabAnchors.RESIDENT_BLOCKS.containsKey(name)) {
                        String key = b.getNumber("x").intValue() + "," + b.getNumber("y").intValue() + "," + b.getNumber("z").intValue();
                        eq(1, byCell.get(key));
                        if (name.equals("Orbis_Village_Npc_Guest")) {
                            check(b.getNumber("y").intValue() >= 0, where + " guest marker is not below the ground floor");
                        } else {
                            eq(0, b.getNumber("y").intValue());
                        }
                    }
                }
                check(doc.getArray("blocks").stream().noneMatch(v -> v.asDocument().getString("name").getValue().equals(PrefabAnchors.NPC_BLOCK)),
                        where + " keeps no generic NPC point");
            }
        }
    }

    /** In every tavern and inn, a walker goes from each waiter point to the next one over the ground columns that block nothing. */
    private static void waiterRouteWalkable() throws Exception {
        for (String dir : new String[] {"Tavern", "Inn"}) {
            for (int variant = 1; variant <= 2; variant++) {
                BsonDocument doc = json(prefabFile(dir, variant));
                String where = dir + "_00" + variant;
                java.util.Set<Long> blocked = new java.util.HashSet<>();
                int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
                for (org.bson.BsonValue v : doc.getArray("blocks")) {
                    BsonDocument b = v.asDocument();
                    int x = b.getNumber("x").intValue(), y = b.getNumber("y").intValue(), z = b.getNumber("z").intValue();
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                    if ((y == 0 || y == 1) && PrefabAnchors.blocksWalking(b.getString("name").getValue())) {
                        blocked.add(((long) x << 32) ^ (z & 0xFFFFFFFFL));
                    }
                }
                ResidentLayout layout = ResidentLayout.parse(doc, shippedSeatBlocks());
                List<ResidentLayout.Marker> waiters = layout.markers().stream().filter(m -> m.role().equals("Village_Waiter")).toList();
                check(waiters.size() >= 2 && waiters.size() <= 8, where + " has 2 to 8 waiter points: " + waiters.size());
                for (int i = 0; i < waiters.size(); i++) {
                    Vector3i a = waiters.get(i).cell(), b = waiters.get((i + 1) % waiters.size()).cell();
                    check(a.y == b.y, where + ": waiter points " + a + " and " + b + " are not on the same floor");
                    check(walkable(blocked, a.x, a.z, b.x, b.z, minX - 1, maxX + 1, minZ - 1, maxZ + 1), where + ": no walk from " + a + " to " + b);
                    check(straightFree(blocked, a.x, a.z, b.x, b.z), where + ": the straight line from " + a + " to " + b + " crosses a block");
                }
            }
        }
    }

    private static ResidentLayout cabinLayout(int trappers) {
        List<ResidentLayout.Marker> m = new java.util.ArrayList<>();
        for (int i = 0; i < trappers; i++) {
            m.add(marker("Village_Trapper", 2 + i, 0, 3, i % 4));
        }
        return new ResidentLayout(m, List.of(), List.of());
    }

    /** A cabin needs at least three trapper markers and no other marker, and a trapper marker is refused in every other type. */
    private static void cabinLayoutNeedsATrapperRound() {
        eq(null, cabinLayout(3).validFor("cabin"));
        eq(null, cabinLayout(5).validFor("cabin"));
        check(cabinLayout(2).validFor("cabin") != null, "two trapper markers are refused");
        check(cabinLayout(0).validFor("cabin") != null, "a cabin without a marker is refused");
        ResidentLayout mixed = new ResidentLayout(List.of(marker("Village_Trapper", 1, 0, 1, 0), marker("Village_Trapper", 2, 0, 1, 0),
                marker("Village_Trapper", 3, 0, 1, 0), marker("Village_Baker", 4, 0, 1, 0)), List.of(), List.of());
        check(mixed.validFor("cabin") != null, "a cabin takes no other marker");
        for (String type : new String[] {"house", "fountain", "well", "station", "bakery", "tavern", "inn"}) {
            check(cabinLayout(3).validFor(type) != null, "type " + type + " refuses trapper markers");
        }
        eq("Village_Trapper", PrefabAnchors.RESIDENT_BLOCKS.get(TRAPPER));
        String json = prefab(new String[] {TRAPPER, TRAPPER, TRAPPER}, new int[][] {{7, 1, 1, 0}, {8, 1, 1, 1}, {9, 1, 1, 2}});
        VillageAssets.Loaded loaded = load("house", json);
        check(loaded.layout("Test/building").markers().isEmpty(), "a house with trapper markers has no residents");
    }

    private static ResidentLayout farmLayout(int farmers) {
        List<ResidentLayout.Marker> m = new java.util.ArrayList<>();
        for (int i = 0; i < farmers; i++) {
            m.add(marker("Village_Farmer", 2 + i, 0, 3, i % 4));
        }
        return new ResidentLayout(m, List.of(), List.of());
    }

    /** A farm needs at least three farmer markers. */
    private static void farmLayoutNeedsThreeFarmerMarkers() {
        eq(null, farmLayout(3).validFor("farm"));
        eq(null, farmLayout(6).validFor("farm"));
        String two = farmLayout(2).validFor("farm");
        check(two != null && two.contains("at least 3 farmer markers"), "two farmer markers are refused: " + two);
        check(farmLayout(0).validFor("farm") != null, "a farm without a marker is refused");
        eq("Village_Farmer", PrefabAnchors.RESIDENT_BLOCKS.get(FARMER));
    }

    /** A farm takes no marker but the farmer ones. */
    private static void farmTakesOnlyFarmerMarkers() {
        ResidentLayout mixed = new ResidentLayout(List.of(marker("Village_Farmer", 1, 0, 1, 0), marker("Village_Farmer", 2, 0, 1, 0),
                marker("Village_Farmer", 3, 0, 1, 0), marker("Village_Waiter", 4, 0, 1, 0)), List.of(), List.of());
        String why = mixed.validFor("farm");
        check(why != null && why.contains("takes only farmer markers"), "a farm takes no other marker: " + why);
    }

    /** A farmer marker is refused in every other type. */
    private static void farmerMarkerRefusedElsewhere() {
        for (String type : new String[] {"cabin", "bakery", "tavern", "inn", "house", "well", "witch"}) {
            check(farmLayout(3).validFor(type) != null, "type " + type + " refuses farmer markers");
        }
    }

    private static ResidentLayout witchLayout(int witches) {
        List<ResidentLayout.Marker> m = new java.util.ArrayList<>();
        for (int i = 0; i < witches; i++) {
            m.add(marker("Village_Witch", -13 + i, 0, -1, i % 4));
        }
        return new ResidentLayout(m, List.of(), List.of());
    }

    /** A witch house needs at least three witch markers. */
    private static void witchLayoutNeedsThreeWitchMarkers() {
        eq(null, witchLayout(3).validFor("witch"));
        eq(null, witchLayout(4).validFor("witch"));
        String two = witchLayout(2).validFor("witch");
        check(two != null && two.contains("at least 3 witch markers"), "two witch markers are refused: " + two);
        check(witchLayout(0).validFor("witch") != null, "a witch house without a marker is refused");
        eq("Village_Witch", PrefabAnchors.RESIDENT_BLOCKS.get(WITCH));
    }

    /** A witch house takes no marker but the witch ones. */
    private static void witchTakesOnlyWitchMarkers() {
        ResidentLayout mixed = new ResidentLayout(List.of(marker("Village_Witch", 1, 0, 1, 0), marker("Village_Witch", 2, 0, 1, 0),
                marker("Village_Witch", 3, 0, 1, 0), marker("Village_Farmer", 4, 0, 1, 0)), List.of(), List.of());
        String why = mixed.validFor("witch");
        check(why != null && why.contains("takes only witch markers"), "a witch house takes no other marker: " + why);
    }

    /** A witch marker is refused in every other type. */
    private static void witchMarkerRefusedElsewhere() {
        for (String type : new String[] {"cabin", "farm", "bakery", "tavern", "inn", "house", "well"}) {
            check(witchLayout(3).validFor(type) != null, "type " + type + " refuses witch markers");
        }
    }

    /** A built witch house declares one walking witch with the witch shop, round of all its markers in the order of the prefab. */
    private static void witchDeclaresOneWalkingWitch() {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, 9, 77L, GeneratedVillages.Kind.CABIN, List.of(new int[] {0, 0}));
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation ninety = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety;
        e.buildings.add(new GeneratedVillages.Built("witch", "Village/Witch/Witch_001", 500, 70, 600, ninety, List.of()));
        e.state = GeneratedVillages.State.BUILT;
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> specs = SettlementResidents.specs(e, p -> witchLayout(4));
        eq(1, specs.size());
        com.keepkoolz.orbishorizon.api.ResidentSpec w = specs.get(0);
        eq("Village_Witch", w.role());
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.WALKER, w.kind());
        eq("witch", w.shop());
        check(w.placeId().endsWith(":witch"), "place id ends with :witch: " + w.placeId());
        eq(4, w.points().size());
        Vector3i first = ninety.rotateYaw(new Vector3i(-13, 0, -1), new Vector3i()).add(500, 70, 600);
        eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(first.x, first.y, first.z, SettlementResidents.yawDegrees(ninety, 0)), w.points().get(0));
        eq(SettlementResidents.buildingSeed(e, 0), w.seed());
    }

    private static String entity(String role, Double x, Double y, Double z, Double yaw) {
        StringBuilder c = new StringBuilder();
        if (role != null) {
            c.append("\"NPC\": {\"RoleName\": \"").append(role).append("\"}");
        }
        if (x != null) {
            c.append(c.length() > 0 ? ", " : "").append("\"Transform\": {\"Position\": {\"X\": ").append(x).append(", \"Y\": ").append(y)
                    .append(", \"Z\": ").append(z).append("}, \"Rotation\": {\"Pitch\": 0.0, \"Yaw\": ").append(yaw).append(", \"Roll\": 0.0}}");
        }
        return "{\"Components\": {" + c + "}}";
    }

    private static BsonDocument prefabWithEntities(String... entities) {
        return BsonDocument.parse("{\"version\": 8, \"blockIdVersion\": 11, \"anchorX\": 0, \"anchorY\": 0, \"anchorZ\": 0, \"blocks\": [], "
                + "\"entities\": [" + String.join(", ", entities) + "]}");
    }

    private static GeneratedVillages.Entry farmEntry(com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation rotation) {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, 9, 77L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {0, 0}));
        e.buildings.add(new GeneratedVillages.Built("farm", "Village/Farm/Farm_001", 500, 70, 600, rotation, List.of()));
        e.state = GeneratedVillages.State.BUILT;
        return e;
    }

    private static List<com.keepkoolz.orbishorizon.api.ResidentSpec> animalSpecs(List<com.keepkoolz.orbishorizon.api.ResidentSpec> specs) {
        return specs.stream().filter(sp -> sp.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.ANIMAL).toList();
    }

    /** The animals are the livestock entities of the prefab, in order, with their position and yaw. */
    private static void parsesAnimalsFromEntities() {
        ResidentLayout layout = ResidentLayout.parse(prefabWithEntities(entity("Cow", 1.5, 0.0, 2.25, 0.5), entity("Chicken", -3.0, 1.0, 4.0, -1.25)), SEATS);
        eq(2, layout.animals().size());
        eq(new ResidentLayout.Animal("Cow", 1.5, 0.0, 2.25, 0.5f), layout.animals().get(0));
        eq(new ResidentLayout.Animal("Chicken", -3.0, 1.0, 4.0, -1.25f), layout.animals().get(1));
        eq(0, ResidentLayout.parse(BsonDocument.parse("{\"blocks\": []}"), SEATS).animals().size());
        eq(0, ResidentLayout.EMPTY.animals().size());
    }

    /** An entity without NPC, with another role or without a position gives no animal and no exception. */
    private static void ignoresUnknownAndNonNpcEntities() {
        BsonDocument doc = prefabWithEntities(entity(null, 1.0, 0.0, 1.0, 0.0), entity("Trork_Warrior", 1.0, 0.0, 1.0, 0.0), entity("Cow", null, null, null, null));
        eq(0, ResidentLayout.parse(doc, SEATS).animals().size());
        eq(List.of("Trork_Warrior"), ResidentLayout.otherNpcRoles(doc));
    }

    /** The shipped farm declares its eleven animals next to its farmer. */
    private static void farmDeclaresOneSpecPerAnimal() throws Exception {
        BsonDocument doc = BsonDocument.parse(java.nio.file.Files.readString(prefabFile("Farm", 1)));
        ResidentLayout layout = ResidentLayout.parse(doc, shippedSeatBlocks());
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> specs = SettlementResidents.specs(farmEntry(
                com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None), p -> layout);
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> animals = animalSpecs(specs);
        eq(11, animals.size());
        eq(12, specs.size());
        Map<String, Integer> byRole = new java.util.TreeMap<>();
        for (com.keepkoolz.orbishorizon.api.ResidentSpec a : animals) {
            byRole.merge(a.role(), 1, Integer::sum);
            eq(1, a.points().size());
            eq(null, a.shop());
        }
        eq(Map.of("Chicken", 3, "Chicken_Chick", 2, "Cow", 2, "Cow_Calf", 1, "Sheep", 2, "Sheep_Lamb", 1), byRole);
        for (int n = 0; n < animals.size(); n++) {
            check(animals.get(n).placeId().endsWith(":0:animal:" + n), "animal place id: " + animals.get(n).placeId());
        }
    }

    /**
     * An animal stands where a marker on the cell of its position would, whatever the turn of the building: the cell is taken in the
     * frame of the prefab (fractional and negative positions included), then turned like a marker.
     */
    private static void animalPointsTurnWithTheBuilding() {
        for (com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation r
                : com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.values()) {
            ResidentLayout layout = new ResidentLayout(List.of(), List.of(), List.of(new ResidentLayout.Animal("Cow", 4.3, 1.0, -2.6, 0f),
                    new ResidentLayout.Animal("Sheep", -1.2, 0.0, 5.9, 0f), new ResidentLayout.Animal("Chicken", 2.7, 0.0, 3.2, 0f),
                    new ResidentLayout.Animal("Sheep", 5.5, 0.0, 10.0001, 0f)));
            List<com.keepkoolz.orbishorizon.api.ResidentSpec> animals = animalSpecs(SettlementResidents.specs(farmEntry(r), p -> layout));
            eq(4, animals.size());
            int[][] cells = {{4, 1, -3}, {-2, 0, 5}, {2, 0, 3}, {5, 0, 10}};
            for (int k = 0; k < cells.length; k++) {
                eq(new Vector3i(cells[k][0], cells[k][1], cells[k][2]), SettlementResidents.animalCell(layout.animals().get(k)));
                Vector3i at = r.rotateYaw(new Vector3i(cells[k][0], cells[k][1], cells[k][2]), new Vector3i()).add(500, 70, 600);
                com.keepkoolz.orbishorizon.api.ResidentSpec.Point p = animals.get(k).points().get(0);
                eq(at.x, p.x());
                eq(at.y, p.y());
                eq(at.z, p.z());
            }
            // an animal of yaw 180 degrees (a marker without a turn) gazes like the marker
            float marker = SettlementResidents.yawDegrees(r, 0);
            ResidentLayout looking = new ResidentLayout(List.of(), List.of(), List.of(new ResidentLayout.Animal("Cow", 1.4, 0.0, 1.6, (float) Math.PI)));
            float gaze = animalSpecs(SettlementResidents.specs(farmEntry(r), p2 -> looking)).get(0).points().get(0).yaw();
            check(Math.abs(((gaze - marker) % 360f + 540f) % 360f - 180f) < 0.01f, "gaze of the animal " + gaze + " follows the marker " + marker);
        }
    }

    /** A farm whose entities are all unknown keeps its farmer and a valid layout. */
    private static void farmWithoutKnownAnimalsKeepsItsFarmer() {
        ResidentLayout none = new ResidentLayout(farmLayout(4).markers(), List.of(), ResidentLayout.parse(
                prefabWithEntities(entity("Trork_Warrior", 1.0, 0.0, 1.0, 0.0)), SEATS).animals());
        eq(null, none.validFor("farm"));
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> specs = SettlementResidents.specs(farmEntry(
                com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None), p -> none);
        eq(1, specs.size());
        eq("Village_Farmer", specs.get(0).role());
    }

    /** Animals declared by a prefab of another type are not kept. */
    private static void animalsOnlyFromFarms() {
        ResidentLayout cow = new ResidentLayout(List.of(), List.of(), List.of(new ResidentLayout.Animal("Cow", 1.0, 0.0, 1.0, 0f)));
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, 9, 77L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {0, 0}));
        e.buildings.add(new GeneratedVillages.Built("house", "House_001", 0, 70, 0, com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None, List.of()));
        eq(0, SettlementResidents.specs(e, p -> cow).size());
    }

    /** A built farm declares one walking farmer with the farmer shop, round of all its markers in the order of the prefab. */
    private static void farmDeclaresOneWalkingFarmer() {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, 9, 77L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {0, 0}));
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation ninety = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety;
        e.buildings.add(new GeneratedVillages.Built("farm", "Village/Farm/Farm_001", 500, 70, 600, ninety, List.of()));
        e.state = GeneratedVillages.State.BUILT;
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> specs = SettlementResidents.specs(e, p -> farmLayout(4));
        eq(1, specs.size());
        com.keepkoolz.orbishorizon.api.ResidentSpec f = specs.get(0);
        eq("Village_Farmer", f.role());
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.WALKER, f.kind());
        eq("farmer", f.shop());
        check(f.placeId().endsWith(":farmer"), "place id ends with :farmer: " + f.placeId());
        eq(4, f.points().size());
        Vector3i first = ninety.rotateYaw(new Vector3i(2, 0, 3), new Vector3i()).add(500, 70, 600);
        eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(first.x, first.y, first.z, SettlementResidents.yawDegrees(ninety, 0)), f.points().get(0));
        eq(SettlementResidents.buildingSeed(e, 0), f.seed());
    }

    /** The climates the shipped catalog defines in swaps.climates. */
    private static Map<String, java.util.Set<String>> shippedClimates() throws Exception {
        return VillageCatalog.parse(java.nio.file.Files.readString(java.nio.file.Path.of("worldgen/Server/Villages/catalog.json"))).swaps().climates();
    }

    /**
     * The farmer shop follows the climates of the shipped catalog: arid biomes give the warm shop, cold ones the cold shop (Plains_Shire and
     * the cold forests included), temperate ones, a biome in no climate, an unknown biome and no climates the temperate shop.
     */
    private static void farmerShopFollowsTheBiome() throws Exception {
        Map<String, java.util.Set<String>> climates = shippedClimates();
        check(!climates.getOrDefault("arid", java.util.Set.of()).isEmpty() && !climates.getOrDefault("cold", java.util.Set.of()).isEmpty(), "the catalog has climates");
        for (String warm : List.of("Desert_Oasis", "Desert_Red", "Desert_Rock", "Desert_Springs", "Savannah_Plains", "Savannah_Boab", "Savannah_Forest")) {
            eq("farmer_warm", SettlementResidents.farmerShop(warm, climates));
        }
        for (String cold : List.of("Plains_Frozen", "Plains_Frozen_Frost", "Plains_Tundra", "Plains_Shire", "Forest_Cedar", "Forest_Cedar_Mixed", "Forest_Fir",
                "Forest_Frozen", "Forest_Frozen_Light", "Forest_Redwood", "Forest_Tundra")) {
            eq("farmer_cold", SettlementResidents.farmerShop(cold, climates));
        }
        for (String temperate : List.of("Plains_Birch", "Plains_Smooth", "Plains_Spawn", "Plains_Temple", "River_Plains_Birch", "Forest_Birch", "Forest_Azure",
                "Swamp_Marsh", "Mountains_Rocky", "")) {
            eq("farmer", SettlementResidents.farmerShop(temperate, climates));
        }
        eq("farmer", SettlementResidents.farmerShop(null, climates));
        eq("farmer", SettlementResidents.farmerShop("Desert_Oasis", Map.of()));
        eq("farmer", SettlementResidents.farmerShop("Plains_Shire", null));
    }

    /** A built farm declares the farmer shop of the climate of the biome of its entry, and the temperate one when the entry has no biome. */
    private static void farmDeclaresTheShopOfItsBiome() throws Exception {
        Map<String, java.util.Set<String>> climates = shippedClimates();
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation none = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None;
        String[][] cases = {{"Savannah_Plains", "farmer_warm"}, {"Desert_Oasis", "farmer_warm"}, {"Plains_Frozen", "farmer_cold"}, {"Plains_Shire", "farmer_cold"},
                {"Plains_Birch", "farmer"}, {"Plains_Temperate", "farmer"}, {null, "farmer"}};
        for (String[] c : cases) {
            GeneratedVillages.Entry e = farmEntry(none);
            e.biome = c[0];
            List<com.keepkoolz.orbishorizon.api.ResidentSpec> specs = SettlementResidents.specs(e, p -> farmLayout(4), climates);
            List<com.keepkoolz.orbishorizon.api.ResidentSpec> farmers = specs.stream().filter(sp -> "Village_Farmer".equals(sp.role())).toList();
            eq(1, farmers.size());
            eq(c[1], farmers.get(0).shop());
        }
    }

    /** A built cabin is declared like any locked settlement: one walking trapper with the trapper shop, round of all its markers. */
    private static void builtCabinDeclaresItsTrapper() {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, 9, 77L, GeneratedVillages.Kind.CABIN, List.of(new int[] {0, 0}));
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation ninety = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety;
        e.buildings.add(new GeneratedVillages.Built("cabin", "Village/Cabin/Cabin_001", 500, 70, 600, ninety, List.of()));
        e.state = GeneratedVillages.State.BUILT;
        eq(1, SettlementResidents.declarable(List.of(e)).size());
        SettlementResidents.Plan plan = SettlementResidents.plan(e, p -> cabinLayout(4));
        check(plan.complete(), "the cabin is planned");
        eq(1, plan.specs().size());
        com.keepkoolz.orbishorizon.api.ResidentSpec t = plan.specs().get(0);
        eq("cabin:3:9:0:trapper", t.placeId());
        eq("Village_Trapper", t.role());
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.WALKER, t.kind());
        eq("trapper", t.shop());
        eq(4, t.points().size());
        Vector3i first = ninety.rotateYaw(new Vector3i(2, 0, 3), new Vector3i()).add(500, 70, 600);
        eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(first.x, first.y, first.z, SettlementResidents.yawDegrees(ninety, 0)), t.points().get(0));
        eq(SettlementResidents.buildingSeed(e, 0), t.seed());
        check(!SettlementResidents.plan(e, p -> null).complete(), "a cabin without a layout makes the plan incomplete");
        check(SettlementResidents.plan(e, p -> ResidentLayout.EMPTY).specs().isEmpty(), "a cabin without markers has no trapper");
    }

    /**
     * Each shipped cabin carries a trapper round that goes all the way round the house: a closed rectangle of markers on the ground layer,
     * on air cells of the ring of the footprint that surrounds the house, every straight segment free of blocks, the house inside the
     * rectangle, every point reachable from outside the footprint (so none stands in the house), and one point next to the tannery bench.
     */
    private static void realCabinsHaveATrapperRound() throws Exception {
        for (int variant = 1; variant <= 2; variant++) {
            String text = java.nio.file.Files.readString(prefabFile("Cabin", variant));
            BsonDocument doc = BsonDocument.parse(text);
            String where = "Cabin_00" + variant;
            BuildingTemplate footprint = PrefabAnchors.parse(where, text).template();
            ResidentLayout layout = ResidentLayout.parse(doc, shippedSeatBlocks());
            eq(null, layout.validFor("cabin"));
            java.util.Set<Long> blocked = new java.util.HashSet<>();
            java.util.Set<Long> tannery = new java.util.HashSet<>();
            java.util.Map<String, Integer> byCell = new java.util.HashMap<>();
            int houseMinX = Integer.MAX_VALUE, houseMaxX = Integer.MIN_VALUE, houseMinZ = Integer.MAX_VALUE, houseMaxZ = Integer.MIN_VALUE;
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                BsonDocument b = v.asDocument();
                String name = b.getString("name").getValue();
                int x = b.getNumber("x").intValue(), y = b.getNumber("y").intValue(), z = b.getNumber("z").intValue();
                if (!name.equals("Empty")) {
                    byCell.merge(x + "," + y + "," + z, 1, Integer::sum);
                }
                if (name.equals("Empty") || PrefabAnchors.isMarker(name)) {
                    continue;
                }
                houseMinX = Math.min(houseMinX, x);
                houseMaxX = Math.max(houseMaxX, x);
                houseMinZ = Math.min(houseMinZ, z);
                houseMaxZ = Math.max(houseMaxZ, z);
                if ((y == 0 || y == 1) && PrefabAnchors.blocksWalking(name)) {
                    blocked.add(((long) x << 32) ^ (z & 0xFFFFFFFFL));
                    if (name.equals("Bench_Tannery")) {
                        tannery.add(((long) x << 32) ^ (z & 0xFFFFFFFFL));
                    }
                }
            }
            // the ring: two cells all round the house of the capture, which is 13 x 11 at its centre
            eq(houseMinX - 2, footprint.minX());
            eq(houseMaxX + 2, footprint.maxX());
            eq(houseMinZ - 2, footprint.minZ());
            eq(houseMaxZ + 2, footprint.maxZ());
            List<ResidentLayout.Marker> round = layout.markers();
            check(round.size() >= 3 && round.size() <= 12, where + " has 3 to 12 trapper points: " + round.size());
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE, length = 0;
            boolean byTannery = false;
            for (int i = 0; i < round.size(); i++) {
                Vector3i a = round.get(i).cell(), b = round.get((i + 1) % round.size()).cell();
                eq("Village_Trapper", round.get(i).role());
                eq(0, a.y);
                eq(1, byCell.get(a.x + "," + a.y + "," + a.z));
                check(a.x >= footprint.minX() && a.x <= footprint.maxX() && a.z >= footprint.minZ() && a.z <= footprint.maxZ(),
                        where + ": " + a + " is inside the footprint");
                check(a.x < houseMinX || a.x > houseMaxX || a.z < houseMinZ || a.z > houseMaxZ, where + ": " + a + " is in the ring, outside the house");
                check(!blocked.contains(((long) a.x << 32) ^ (a.z & 0xFFFFFFFFL)), where + ": " + a + " is on a free cell");
                check(!byCell.containsKey(a.x + "," + (a.y + 1) + "," + a.z), where + ": " + a + " has headroom");
                check(walkable(blocked, a.x, a.z, footprint.minX() - 1, footprint.minZ() - 1, footprint.minX() - 1, footprint.maxX() + 1,
                        footprint.minZ() - 1, footprint.maxZ() + 1), where + ": " + a + " is inside the house");
                check(a.x == b.x || a.z == b.z, where + ": the segment from " + a + " to " + b + " follows a side of the house");
                check(straightFree(blocked, a.x, a.z, b.x, b.z), where + ": the straight line from " + a + " to " + b + " crosses a block");
                length += Math.abs(a.x - b.x) + Math.abs(a.z - b.z);
                minX = Math.min(minX, a.x);
                maxX = Math.max(maxX, a.x);
                minZ = Math.min(minZ, a.z);
                maxZ = Math.max(maxZ, a.z);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        byTannery |= tannery.contains(((long) (a.x + dx) << 32) ^ ((a.z + dz) & 0xFFFFFFFFL));
                    }
                }
            }
            // the loop is the rectangle itself, walked once: it goes round all four sides and crosses itself nowhere
            eq(2 * ((maxX - minX) + (maxZ - minZ)), length);
            check(minX < houseMinX && maxX > houseMaxX && minZ < houseMinZ && maxZ > houseMaxZ, where + ": the round encloses the house");
            for (long cell : blocked) {
                int x = (int) (cell >> 32), z = (int) cell;
                check(x > minX && x < maxX && z > minZ && z < maxZ, where + ": the block at " + x + "," + z + " is inside the round");
            }
            check(byTannery, where + " has a trapper point by the tannery bench");
        }
    }

    /**
     * Each shipped farm is a valid farm layout with a round of at least six farmer points, each on a ground-floor air cell inside the footprint, outside the
     * house and the pens (every block of the two lowest layers counts, plants and trunks too), with headroom, in a closed loop whose every straight segment,
     * the last one back to the first included, crosses no block. The first point is in front of the door, on the street side.
     */
    private static void shippedFarmLayoutIsValid() throws Exception {
        for (int variant = 1; variant <= 2; variant++) {
            String text = java.nio.file.Files.readString(prefabFile("Farm", variant));
            BsonDocument doc = BsonDocument.parse(text);
            String where = "Farm_00" + variant;
            BuildingTemplate footprint = PrefabAnchors.parse(where, text).template();
            check(footprint != null, where + " parses");
            ResidentLayout layout = ResidentLayout.parse(doc, shippedSeatBlocks());
            eq(null, layout.validFor("farm"));
            java.util.Set<Long> blocked = new java.util.HashSet<>();
            java.util.Set<String> occupied = new java.util.HashSet<>();
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                BsonDocument b = v.asDocument();
                String name = b.getString("name").getValue();
                int x = b.getNumber("x").intValue(), y = b.getNumber("y").intValue(), z = b.getNumber("z").intValue();
                if (!name.equals("Empty")) {
                    occupied.add(x + "," + y + "," + z);
                }
                if (!name.equals("Empty") && !PrefabAnchors.isMarker(name) && (y == 0 || y == 1)) {
                    blocked.add(((long) x << 32) ^ (z & 0xFFFFFFFFL));
                }
            }
            List<ResidentLayout.Marker> round = layout.markers();
            check(round.size() >= 6, where + " has at least 6 farmer points: " + round.size());
            check(doc.getArray("blocks").stream().noneMatch(v -> v.asDocument().getString("name").getValue().equals(PrefabAnchors.NPC_BLOCK)),
                    where + " keeps no generic NPC point");
            Vector3i anchor = footprint.anchor();
            check(Math.abs(round.get(0).cell().x - anchor.x) + Math.abs(round.get(0).cell().z - anchor.z) <= 2, where + ": the round starts in front of the door");
            for (int i = 0; i < round.size(); i++) {
                Vector3i a = round.get(i).cell(), b = round.get((i + 1) % round.size()).cell();
                eq("Village_Farmer", round.get(i).role());
                eq(0, a.y);
                check(a.x >= footprint.minX() && a.x <= footprint.maxX() && a.z >= footprint.minZ() && a.z <= footprint.maxZ(),
                        where + ": " + a + " is inside the footprint");
                check(!blocked.contains(((long) a.x << 32) ^ (a.z & 0xFFFFFFFFL)), where + ": " + a + " is on a free cell");
                check(!occupied.contains(a.x + "," + (a.y + 1) + "," + a.z) && !occupied.contains(a.x + "," + (a.y + 2) + "," + a.z), where + ": " + a + " has headroom");
                check(walkable(blocked, a.x, a.z, footprint.minX() - 1, footprint.minZ() - 1, footprint.minX() - 1, footprint.maxX() + 1,
                        footprint.minZ() - 1, footprint.maxZ() + 1), where + ": " + a + " is inside a building or a pen");
                check(straightFree(blocked, a.x, a.z, b.x, b.z), where + ": the straight line from " + a + " to " + b + " crosses a block");
            }
            check(walkable(blocked, anchor.x, anchor.z, footprint.minX() - 1, footprint.minZ() - 1, footprint.minX() - 1, footprint.maxX() + 1,
                    footprint.minZ() - 1, footprint.maxZ() + 1), where + ": the anchor opens outside");
        }
    }

    /**
     * Each shipped witch house is a valid witch layout with a closed round of four witch points on the ground floor: each on an air cell with
     * a floor below and headroom, inside the footprint, every straight segment (the last one back to the first included) free of blocks from
     * y = 0 to y = 2, and no generic NPC point left. The anchor stands outside the house, on a free cell.
     */
    private static void shippedWitchLayoutIsValid() throws Exception {
        for (int variant = 1; variant <= 2; variant++) {
            String text = java.nio.file.Files.readString(prefabFile("Witch", variant));
            BsonDocument doc = BsonDocument.parse(text);
            String where = "Witch_00" + variant;
            BuildingTemplate footprint = PrefabAnchors.parse(where, text).template();
            check(footprint != null, where + " parses");
            ResidentLayout layout = ResidentLayout.parse(doc, shippedSeatBlocks());
            eq(null, layout.validFor("witch"));
            java.util.Set<Long> blocked = new java.util.HashSet<>();
            java.util.Set<String> occupied = new java.util.HashSet<>();
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                BsonDocument b = v.asDocument();
                String name = b.getString("name").getValue();
                int x = b.getNumber("x").intValue(), y = b.getNumber("y").intValue(), z = b.getNumber("z").intValue();
                if (!name.equals("Empty")) {
                    occupied.add(x + "," + y + "," + z);
                }
                if (!name.equals("Empty") && !PrefabAnchors.isMarker(name) && y >= 0 && y <= 2) {
                    blocked.add(((long) x << 32) ^ (z & 0xFFFFFFFFL));
                }
            }
            check(doc.getArray("blocks").stream().noneMatch(v -> v.asDocument().getString("name").getValue().equals(PrefabAnchors.NPC_BLOCK)),
                    where + " keeps no generic NPC point");
            List<ResidentLayout.Marker> round = layout.markers();
            eq(4, round.size());
            for (int i = 0; i < round.size(); i++) {
                Vector3i a = round.get(i).cell(), b = round.get((i + 1) % round.size()).cell();
                eq("Village_Witch", round.get(i).role());
                eq(0, a.y);
                check(a.x >= footprint.minX() && a.x <= footprint.maxX() && a.z >= footprint.minZ() && a.z <= footprint.maxZ(),
                        where + ": " + a + " is inside the footprint");
                check(occupied.contains(a.x + ",-1," + a.z), where + ": " + a + " has a floor");
                check(!blocked.contains(((long) a.x << 32) ^ (a.z & 0xFFFFFFFFL)), where + ": " + a + " is on a free cell");
                check(!occupied.contains(a.x + ",1," + a.z) && !occupied.contains(a.x + ",2," + a.z), where + ": " + a + " has headroom");
                check(a.x == b.x || a.z == b.z, where + ": the segment from " + a + " to " + b + " is straight");
                check(straightFree(blocked, a.x, a.z, b.x, b.z), where + ": the straight line from " + a + " to " + b + " crosses a block");
            }
            Vector3i anchor = footprint.anchor();
            check(!blocked.contains(((long) anchor.x << 32) ^ (anchor.z & 0xFFFFFFFFL)), where + ": the anchor is on a free cell");
            check(anchor.x == footprint.maxX() || anchor.x == footprint.minX(), where + ": the anchor is on the side of the door");
        }
    }

    /** The cells under the straight line between the centres of two cells, sampled every quarter of a cell, are all free. */
    private static boolean straightFree(java.util.Set<Long> blocked, int fromX, int fromZ, int toX, int toZ) {
        double dx = toX - fromX, dz = toZ - fromZ;
        int n = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dz)) * 4);
        for (int i = 0; i <= n; i++) {
            double f = n == 0 ? 0 : (double) i / n;
            int x = (int) Math.floor(fromX + 0.5 + dx * f), z = (int) Math.floor(fromZ + 0.5 + dz * f);
            if (blocked.contains(((long) x << 32) ^ (z & 0xFFFFFFFFL))) {
                return false;
            }
        }
        return true;
    }

    private static boolean walkable(java.util.Set<Long> blocked, int fromX, int fromZ, int toX, int toZ, int minX, int maxX, int minZ, int maxZ) {
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        queue.add(new int[] {fromX, fromZ});
        seen.add(((long) fromX << 32) ^ (fromZ & 0xFFFFFFFFL));
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            if (c[0] == toX && c[1] == toZ) {
                return true;
            }
            for (int[] d : steps) {
                int nx = c[0] + d[0], nz = c[1] + d[1];
                long key = ((long) nx << 32) ^ (nz & 0xFFFFFFFFL);
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ || blocked.contains(key) || !seen.add(key)) {
                    continue;
                }
                queue.add(new int[] {nx, nz});
            }
        }
        return false;
    }

    private static final String[] HOUSE_PREFABS = {"House_Small/House_Small_001", "House_Small/House_Small_002",
            "House_Medium/House_Medium_001", "House_Medium/House_Medium_002"};

    /** The origin cell of each bed block of a prefab: the blocks of a bed without a filler flag. */
    private static void housesHaveABed() throws Exception {
        for (String name : HOUSE_PREFABS) {
            BsonDocument doc = BsonDocument.parse(java.nio.file.Files.readString(java.nio.file.Path.of("worldgen/Server/Prefabs/Village/" + name + ".prefab.json")));
            ResidentLayout layout = ResidentLayout.parse(doc, shippedSeatBlocks());
            check(!layout.beds().isEmpty(), name + " has a bed");
            List<ResidentLayout.Bed> expected = new java.util.ArrayList<>();
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                BsonDocument b = v.asDocument();
                if (ResidentLayout.BED_BLOCKS.contains(b.getString("name").getValue()) && (!b.containsKey("filler") || b.getNumber("filler").intValue() == 0)) {
                    expected.add(new ResidentLayout.Bed(new Vector3i(b.getNumber("x").intValue() - doc.getNumber("anchorX").intValue(),
                            b.getNumber("y").intValue() - doc.getNumber("anchorY").intValue(),
                            b.getNumber("z").intValue() - doc.getNumber("anchorZ").intValue()),
                            ResidentLayout.yaw(b.getNumber("rotation").intValue())));
                }
            }
            eq(expected, layout.beds());
            eq(null, layout.validFor(name.startsWith("House_Small") ? "house_small" : "house_medium"));
        }
    }

    private static VillageAssets.Loaded realAssets() throws Exception {
        VillageCatalog c = VillageCatalog.parse(java.nio.file.Files.readString(java.nio.file.Path.of("worldgen/Server/Villages/catalog.json")));
        return VillageAssets.resolve(c, p -> {
            try {
                return java.nio.file.Files.readString(java.nio.file.Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        });
    }

    private static GeneratedVillages.Entry ownersVillage(boolean places) {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, -2, 77L, GeneratedVillages.Kind.VILLAGE, List.<int[]>of(new int[] {100, 200}));
        e.state = GeneratedVillages.State.BUILT;
        com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation[] rot = com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.values();
        if (places) {
            e.buildings.add(new GeneratedVillages.Built("tavern", "Village/Tavern/Tavern_001.prefab.json", 120, 70, 190, rot[1], List.of()));
            e.buildings.add(new GeneratedVillages.Built("bakery", "Village/Bakery/Bakery_001.prefab.json", 160, 70, 190, rot[2], List.of()));
        }
        String[] prefab = {"House_Small/House_Small_001", "House_Small/House_Small_002", "House_Medium/House_Medium_001",
                "House_Medium/House_Medium_002", "House_Small/House_Small_001"};
        for (int i = 0; i < 5; i++) {
            e.buildings.add(new GeneratedVillages.Built(prefab[i].startsWith("House_Small") ? "house_small" : "house_medium",
                    "Village/" + prefab[i] + ".prefab.json", 100 + 20 * i, 70, 210, rot[i % 4], List.of()));
        }
        return e;
    }

    private static List<com.keepkoolz.orbishorizon.api.ResidentSpec> planOwners(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        SettlementResidents.Plan plan = SettlementResidents.plan(e, assets::layout, SaleSigns.wanted(e, assets));
        check(plan.complete(), "plan complete");
        return plan.specs();
    }

    private static void ownerSpecs() throws Exception {
        VillageAssets.Loaded assets = realAssets();
        GeneratedVillages.Entry e = ownersVillage(true);
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = planOwners(e, assets);
        List<SaleSigns.Wanted> wanted = SaleSigns.wanted(e, assets);
        eq(5, wanted.size());
        String v = SettlementLocks.id(e);
        int owners = 0;
        java.util.Set<com.keepkoolz.orbishorizon.api.ResidentSpec.Point> days = new java.util.HashSet<>();
        for (SaleSigns.Wanted w : wanted) {
            String id = v + ":" + w.index() + ":owner";
            boolean found = all.stream().anyMatch(s -> s.placeId().equals(id));
            eq(!w.forSale(), found);
            if (w.forSale()) {
                continue;
            }
            owners++;
            com.keepkoolz.orbishorizon.api.ResidentSpec s = spec(all, id);
            eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.OWNER, s.kind());
            eq("Village_Owner", s.role());
            eq(null, s.shop());
            eq(SettlementResidents.buildingSeed(e, w.index()), s.seed());
            GeneratedVillages.Built b = e.buildings.get(w.index());
            ResidentLayout.Bed bed = assets.layout(b.prefab()).beds().get(0);
            Vector3i at = b.rotation().rotateYaw(bed.cell(), new Vector3i()).add(b.x(), b.y(), b.z());
            eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(at.x, at.y, at.z, SettlementResidents.yawDegrees(b.rotation(), bed.rotation())), s.points().get(0));
            eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(w.cell().x, w.cell().y, w.cell().z, 0f), s.points().get(1));
            eq(3, s.points().size());
            check(days.add(s.points().get(2)), "day seats are distinct");
        }
        check(owners >= 1, "at least one villager house");
        // the day seat is one of the seats of the tavern, the inn or the bakery, outside the bar, and no patron spec keeps it
        java.util.Set<com.keepkoolz.orbishorizon.api.ResidentSpec.Point> candidates = new java.util.HashSet<>();
        for (int i = 0; i < 2; i++) {
            GeneratedVillages.Built b = e.buildings.get(i);
            for (ResidentLayout.Seat seat : assets.layout(b.prefab()).seats()) {
                if (!seat.bar()) {
                    Vector3i at = b.rotation().rotateYaw(seat.cell(), new Vector3i()).add(b.x(), b.y(), b.z());
                    candidates.add(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(at.x, at.y, at.z, 0f));
                }
            }
        }
        for (com.keepkoolz.orbishorizon.api.ResidentSpec.Point d : days) {
            check(candidates.contains(d), "day seat " + d + " is a seat of the tavern or the bakery");
        }
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
            if (s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PATRONS) {
                for (com.keepkoolz.orbishorizon.api.ResidentSpec.Point p : s.points()) {
                    check(!days.contains(p), "patron spec " + s.placeId() + " keeps no day seat of a villager");
                }
            }
        }
    }

    private static void hamletWithoutPlaceKeepsOwnersHome() throws Exception {
        VillageAssets.Loaded assets = realAssets();
        GeneratedVillages.Entry e = ownersVillage(false);
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = planOwners(e, assets);
        int owners = 0;
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
            eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.OWNER, s.kind());
            eq(2, s.points().size());
            owners++;
        }
        eq((int) SaleSigns.wanted(e, assets).stream().filter(w -> !w.forSale()).count(), owners);
        check(owners >= 1, "a villager house");
    }

    private static void ownerDrawIsStable() throws Exception {
        VillageAssets.Loaded assets = realAssets();
        eq(planOwners(ownersVillage(true), assets), planOwners(ownersVillage(true), assets));
    }

    private static final String PEDDLER_ID = "village:4:-7:1:peddler";

    private static Vector3i peddlerCell(com.keepkoolz.orbishorizon.api.ResidentSpec peddler) {
        com.keepkoolz.orbishorizon.api.ResidentSpec.Point p = peddler.points().get(0);
        return new Vector3i(p.x() - 100, p.y() - 70, p.z() - 200);
    }

    private static void peddlerSitsAtATableOfTheBarkeeperFloor() {
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = SettlementResidents.specs(entry(), ResidentPlanTests::layoutOf);
        com.keepkoolz.orbishorizon.api.ResidentSpec peddler = spec(all, PEDDLER_ID);
        eq(com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PEDDLER, peddler.kind());
        eq("Village_Peddler", peddler.role());
        eq("peddler", peddler.shop());
        eq(spec(all, "village:4:-7:1:barkeeper").seed(), peddler.seed());
        eq(1, peddler.points().size());
        eq(0f, peddler.points().get(0).yaw());
        com.keepkoolz.orbishorizon.api.ResidentSpec.Point at = peddler.points().get(0);
        check(List.of(new Vector3i(3, 0, 5), new Vector3i(6, 0, 5), new Vector3i(7, 0, 2)).contains(peddlerCell(peddler)),
                "the peddler sits at a table seat of the tavern: " + at);
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
            if (s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PATRONS) {
                check(!s.points().contains(at), "no patron spec keeps the peddler seat: " + s.placeId());
            }
        }
    }

    private static void peddlerBenchLeavesBothPlaces() {
        ResidentLayout l = barLayout(tavernLayout().markers(), List.of(new ResidentLayout.Seat(new Vector3i(5, 0, 5), 1),
                new ResidentLayout.Seat(new Vector3i(5, 0, 5), 1), new ResidentLayout.Seat(new Vector3i(6, 5, 5), 1)));
        List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = specsOf(entryAt(4, -7, "tavern", "Tavern_001"), l);
        com.keepkoolz.orbishorizon.api.ResidentSpec peddler = spec(all, "village:4:-7:0:peddler");
        eq(new com.keepkoolz.orbishorizon.api.ResidentSpec.Point(105, 70, 205, 0f), peddler.points().get(0));
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
            if (s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PATRONS) {
                check(!s.points().contains(peddler.points().get(0)), "the bench is no patron place");
            }
        }
        eq(1, spec(all, "village:4:-7:0:patron").points().size());
    }

    private static void noPeddlerWithoutTableOnTheBarkeeperFloor() {
        ResidentLayout l = barLayout(tavernLayout().markers(), List.of(new ResidentLayout.Seat(new Vector3i(1, 0, 4), 0, true),
                new ResidentLayout.Seat(new Vector3i(2, 0, 4), 0, true), new ResidentLayout.Seat(new Vector3i(6, 5, 5), 1)));
        for (com.keepkoolz.orbishorizon.api.ResidentSpec s : specsOf(entryAt(4, -7, "tavern", "Tavern_001"), l)) {
            check(!s.placeId().endsWith(":peddler"), "no peddler spec: " + s.placeId());
        }
    }

    private static void peddlerSeatIsStable() {
        eq(spec(SettlementResidents.specs(entry(), ResidentPlanTests::layoutOf), PEDDLER_ID).points(),
                spec(SettlementResidents.specs(entry(), ResidentPlanTests::layoutOf), PEDDLER_ID).points());
        java.util.Set<Vector3i> cells = new java.util.HashSet<>();
        for (long seed = 0; seed < 200; seed++) {
            cells.add(SettlementResidents.peddlerSeat(tavernLayout(), seed).cell());
        }
        check(cells.size() >= 2, "the seed moves the peddler between tables: " + cells);
    }

    private static void ownersNeverTakeThePeddlerSeat() throws Exception {
        VillageAssets.Loaded assets = realAssets();
        for (int n = 0; n < 50; n++) {
            GeneratedVillages.Entry e = ownersVillage(true);
            GeneratedVillages.Entry e2 = new GeneratedVillages.Entry("w", n, -n * 3, 77L + n, GeneratedVillages.Kind.VILLAGE, List.<int[]>of(new int[] {100, 200}));
            e2.state = GeneratedVillages.State.BUILT;
            e2.buildings.addAll(e.buildings);
            List<com.keepkoolz.orbishorizon.api.ResidentSpec> all = planOwners(e2, assets);
            java.util.Set<com.keepkoolz.orbishorizon.api.ResidentSpec.Point> peddlers = new java.util.HashSet<>();
            for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
                if (s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.PEDDLER) {
                    peddlers.add(s.points().get(0));
                }
            }
            eq(1, peddlers.size());
            for (com.keepkoolz.orbishorizon.api.ResidentSpec s : all) {
                if (s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.OWNER && s.points().size() == 3) {
                    check(!peddlers.contains(s.points().get(2)), "owner day seat is not the peddler seat, cell " + n);
                }
            }
        }
    }
}
