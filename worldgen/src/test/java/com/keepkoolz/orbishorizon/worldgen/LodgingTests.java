package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.joml.Vector3i;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The lodging data Worldgen hands to Orbis Horizon: the doors of priced houses. */
final class LodgingTests {
    private static int passed = 0;

    private LodgingTests() {
    }

    static int runAll() {
        run("houseDoorsOfShippedHouses", LodgingTests::houseDoorsOfShippedHouses);
        run("doorNamesFollowTheRule", LodgingTests::doorNamesFollowTheRule);
        run("lockedHousesCarryTheirDoors", LodgingTests::lockedHousesCarryTheirDoors);
        run("lodgingWorkListsLockedBuildings", LodgingTests::lodgingWorkListsLockedBuildings);
        run("remainingSkipsHandled", LodgingTests::remainingSkipsHandled);
        run("lodgingListRoundTrip", LodgingTests::lodgingListRoundTrip);
        run("orderListsParseAndMatchTheGame", LodgingTests::orderListsParseAndMatchTheGame);
        run("climateOfBiome", LodgingTests::climateOfBiome);
        run("ownerSpecsCarryTheirOrders", LodgingTests::ownerSpecsCarryTheirOrders);
        run("shippedInnsHaveNineClosedRooms", LodgingTests::shippedInnsHaveNineClosedRooms);
        run("roomsFollowTheGuestOrder", LodgingTests::roomsFollowTheGuestOrder);
        run("lockedInnCarriesItsRooms", LodgingTests::lockedInnCarriesItsRooms);
        run("doorsClosedOnceWhileSignsWait", LodgingTests::doorsClosedOnceWhileSignsWait);
        run("lodgingDoorsListRoundTrip", LodgingTests::lodgingDoorsListRoundTrip);
        run("signActionPerCell", LodgingTests::signActionPerCell);
        run("innWorkHasNineSigns", LodgingTests::innWorkHasNineSigns);
        run("insideCellOfASealedRoom", LodgingTests::insideCellOfASealedRoom);
        run("noInsideCellWhenBothSidesAreTheSame", LodgingTests::noInsideCellWhenBothSidesAreTheSame);
        run("shippedHouseDoorsKnowTheirInside", LodgingTests::shippedHouseDoorsKnowTheirInside);
        run("doorWithFenceAtItsThresholdUsesTheFillerHeight", LodgingTests::doorWithFenceAtItsThresholdUsesTheFillerHeight);
        run("smallerEnclosedFillIsTheInside", LodgingTests::smallerEnclosedFillIsTheInside);
        run("lockedHousesCarryTheirInsideCells", LodgingTests::lockedHousesCarryTheirInsideCells);
        run("aMissingDoorCountsAsClosed", LodgingTests::aMissingDoorCountsAsClosed);
        return passed;
    }

    private interface Body { void run() throws Exception; }

    private static void run(String name, Body c) {
        try {
            c.run();
            passed++;
        } catch (Throwable e) {
            System.err.println("FAILED: LodgingTests." + name);
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void eq(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static String prefab(String name) throws Exception {
        return Files.readString(Path.of("worldgen/Server/Prefabs/Village/" + name + ".prefab.json"));
    }

    private static void houseDoorsOfShippedHouses() throws Exception {
        eq(2, HouseDoors.of(prefab("House_Small/House_Small_001")).size());
        eq(2, HouseDoors.of(prefab("House_Small/House_Small_002")).size());
        eq(6, HouseDoors.of(prefab("House_Medium/House_Medium_001")).size());
        eq(6, HouseDoors.of(prefab("House_Medium/House_Medium_002")).size());
    }

    private static void doorNamesFollowTheRule() {
        eq(true, HouseDoors.isDoor("Furniture_Village_Door"));
        eq(true, HouseDoors.isDoor("*Furniture_Village_Door_State_Definitions_OpenDoorOut"));
        eq(true, HouseDoors.isDoor("*Furniture_Tavern_Door_State_Definitions_CloseDoorIn"));
        eq(false, HouseDoors.isDoor("*Furniture_Village_Trapdoor_State_Definitions_OpenDoorOut"));
        eq(false, HouseDoors.isDoor("Furniture_Village_Chest_Small"));
        eq(false, HouseDoors.isDoor(null));
    }

    private static void lockedHousesCarryTheirDoors() {
        VillageAssets.Loaded assets = VillageTests.shippedAssets();
        GeneratedVillages.Entry e = VillageTests.saleVillage();
        GeneratedSettlement g = SettlementLocks.of(e, assets);
        List<SaleSigns.Wanted> wanted = SaleSigns.wanted(e, assets);
        eq(6, wanted.size());
        List<GeneratedSettlement.Building> out = g.buildings();
        eq(7, out.size()); // the station is left out: tavern then six houses
        check(out.get(0).doors().isEmpty(), "the tavern has no locked doors");
        for (SaleSigns.Wanted w : wanted) {
            GeneratedVillages.Built b = e.buildings.get(w.index());
            GeneratedSettlement.Building built = out.get(w.index() - 1);
            List<Vector3i> paste = assets.lodging(b.prefab()).doors();
            check(!paste.isEmpty(), "the lodging of " + b.prefab() + " has doors");
            eq(paste.size(), built.doors().size());
            List<GeneratedSettlement.Cell> expected = new ArrayList<>();
            for (Vector3i d : paste) {
                Vector3i at = b.rotation().rotateYaw(d, new Vector3i()).add(b.x(), b.y(), b.z());
                expected.add(new GeneratedSettlement.Cell(at.x, at.y, at.z));
            }
            eq(expected, built.doors());
            eq(SettlementLocks.cell(paste.get(0), b), built.doors().get(0));
        }
        eq(2, out.get(1).doors().size());
        eq(6, out.get(3).doors().size());
    }

    private static void lodgingWorkListsLockedBuildings() {
        VillageAssets.Loaded assets = VillageTests.shippedAssets();
        GeneratedVillages.Entry e = VillageTests.saleVillage();
        List<LodgingPass.Work> work = LodgingPass.wanted(e, assets);
        List<SaleSigns.Wanted> wanted = SaleSigns.wanted(e, assets);
        eq(wanted.size(), work.size());
        for (int n = 0; n < work.size(); n++) {
            LodgingPass.Work w = work.get(n);
            eq(wanted.get(n).index(), w.index());
            GeneratedVillages.Built b = e.buildings.get(w.index());
            List<Vector3i> expected = new ArrayList<>();
            for (Vector3i d : assets.lodging(b.prefab()).doors()) {
                GeneratedSettlement.Cell c = SettlementLocks.cell(d, b);
                expected.add(new Vector3i(c.x(), c.y(), c.z()));
            }
            eq(expected, w.doors());
            check(w.signs().isEmpty(), "no room signs without rooms");
        }
        eq(0, LodgingPass.wanted(e, new VillageAssets.Loaded(assets.catalog(), assets.templates(), List.of())).size());
    }

    private static void remainingSkipsHandled() {
        VillageAssets.Loaded assets = VillageTests.shippedAssets();
        List<LodgingPass.Work> all = LodgingPass.wanted(VillageTests.saleVillage(), assets);
        java.util.BitSet handled = new java.util.BitSet();
        eq(all, LodgingPass.remaining(all, handled));
        handled.set(all.get(0).index());
        List<LodgingPass.Work> rest = LodgingPass.remaining(all, handled);
        eq(all.size() - 1, rest.size());
        check(!rest.contains(all.get(0)), "the handled building is gone");
    }

    private static void lodgingListRoundTrip() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry a = r.add("w", 1, 2, 5L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        GeneratedVillages.Entry b = r.add("w", 3, 4, 6L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {30, 40}));
        check(r.lodging(a).isEmpty(), "nothing handled by default");
        r.markLodging(b, List.of(0, 2));
        JsonFiles.flush();
        r.load(tmp);
        List<GeneratedVillages.Entry> back = r.entries("w");
        eq(2, back.size());
        check(r.lodging(back.get(0)).isEmpty(), "an entry saved without the key reads nothing handled");
        java.util.BitSet h = r.lodging(back.get(1));
        eq(2, h.cardinality());
        check(h.get(0) && h.get(2) && !h.get(1), "the handled indexes are read back");
        check(r.ownerSigns(back.get(1)).isEmpty(), "the sign list is separate");
    }

    private static Map<String, List<VillagerOrderLists.Entry>> shippedOrders() throws Exception {
        return VillagerOrderLists.parse(Files.readString(Path.of("worldgen/Server/Villages/orders.json")));
    }

    private static Map<String, Set<String>> shippedClimates() throws Exception {
        return VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json"))).swaps().climates();
    }

    /** The max stack of every item file of a game Assets.zip that is one of the wanted items (25 when the file does not say). */
    private static void checkOrderItems(Path zipPath, Map<String, List<VillagerOrderLists.Entry>> lists) throws Exception {
        Map<String, Integer> stacks = new HashMap<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(zipPath.toFile())) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry z = en.nextElement();
                String n = z.getName();
                if (n.startsWith("Server/Item/Items/") && n.endsWith(".json")) {
                    org.bson.BsonDocument d;
                    try (java.io.InputStream in = zip.getInputStream(z)) {
                        d = org.bson.BsonDocument.parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                    }
                    stacks.put(n.substring(n.lastIndexOf('/') + 1, n.length() - 5), d.containsKey("MaxStack") ? d.getNumber("MaxStack").intValue() : 25);
                }
            }
        }
        for (Map.Entry<String, List<VillagerOrderLists.Entry>> l : lists.entrySet()) {
            for (VillagerOrderLists.Entry e : l.getValue()) {
                check(stacks.containsKey(e.item()), l.getKey() + " cites the unknown item " + e.item() + " in " + zipPath);
                check(e.quantity() >= 1 && e.quantity() <= stacks.get(e.item()), l.getKey() + " asks " + e.quantity() + " " + e.item() + ", the stack is " + stacks.get(e.item()));
            }
        }
    }

    private static void orderListsParseAndMatchTheGame() throws Exception {
        Map<String, List<VillagerOrderLists.Entry>> lists = shippedOrders();
        eq(3, lists.size());
        eq(11, lists.get("temperate").size());
        eq(9, lists.get("arid").size());
        eq(9, lists.get("cold").size());
        eq(new VillagerOrderLists.Entry("Wood_Fir_Trunk", 12), lists.get("cold").get(0));
        eq(new VillagerOrderLists.Entry("Plant_Fruit_Apple", 6), lists.get("temperate").get(10));
        eq(new VillagerOrderLists.Entry("Ingredient_Bone_Fragment", 10), lists.get("arid").get(8));
        Path ref = Path.of(System.getProperty("user.home"), "repositories/hytale/server-ref/Assets.zip");
        if (Files.exists(ref)) {
            checkOrderItems(ref, lists);
        } else {
            System.out.println("orderListsParseAndMatchTheGame: reference Assets.zip not on this machine, items not checked");
        }
        Path installed = Path.of(System.getProperty("user.home"), "Library/Application Support/Hytale/install/release/package/game/latest/Assets.zip");
        if (Files.exists(installed)) {
            checkOrderItems(installed, lists);
        }
    }

    private static void climateOfBiome() throws Exception {
        Map<String, Set<String>> climates = shippedClimates();
        eq("arid", VillagerOrderLists.climateOf("Desert_Red", climates));
        eq("cold", VillagerOrderLists.climateOf("Forest_Fir", climates));
        eq("temperate", VillagerOrderLists.climateOf("Forest_Birch", climates));
        eq("temperate", VillagerOrderLists.climateOf(null, climates));
        eq("temperate", VillagerOrderLists.climateOf("Volcanic_X", climates));
        eq("temperate", VillagerOrderLists.climateOf("Forest_Fir", null));
    }

    private static void ownerSpecsCarryTheirOrders() throws Exception {
        VillagerOrderLists.set(shippedOrders());
        try {
            VillageAssets.Loaded assets = VillageTests.shippedAssets();
            GeneratedVillages.Entry e = VillageTests.saleVillage();
            e.biome = "Forest_Fir";
            SettlementResidents.Plan plan = SettlementResidents.plan(e, assets::layout, SaleSigns.wanted(e, assets), shippedClimates());
            List<com.keepkoolz.orbishorizon.api.ResidentSpec> cold = new ArrayList<>();
            for (com.keepkoolz.orbishorizon.api.ResidentSpec s : plan.specs()) {
                if (s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.OWNER) {
                    cold.add(s);
                }
            }
            check(!cold.isEmpty(), "the village has villager owners");
            List<com.keepkoolz.orbishorizon.api.ResidentSpec.Order> expected = new ArrayList<>();
            for (VillagerOrderLists.Entry o : shippedOrders().get("cold")) {
                expected.add(new com.keepkoolz.orbishorizon.api.ResidentSpec.Order(o.item(), o.quantity()));
            }
            for (com.keepkoolz.orbishorizon.api.ResidentSpec s : cold) {
                eq(expected, s.orders());
            }
            e.biome = "Desert_Red";
            for (com.keepkoolz.orbishorizon.api.ResidentSpec s : SettlementResidents.plan(e, assets::layout, SaleSigns.wanted(e, assets), shippedClimates()).specs()) {
                if (s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.OWNER) {
                    eq("Wood_Palm_Trunk", s.orders().get(0).item());
                }
            }
        } finally {
            VillagerOrderLists.set(Map.of());
        }
    }

    private static Map<Vector3i, org.bson.BsonDocument> blocksOf(String json) {
        org.bson.BsonDocument doc = org.bson.BsonDocument.parse(json);
        Map<Vector3i, org.bson.BsonDocument> out = new HashMap<>();
        for (org.bson.BsonValue v : doc.getArray("blocks")) {
            org.bson.BsonDocument b = v.asDocument();
            Vector3i at = new Vector3i(b.getNumber("x").intValue(), b.getNumber("y").intValue(), b.getNumber("z").intValue());
            if ("Empty".equals(b.getString("name").getValue())) {
                out.remove(at);
            } else {
                out.put(at, b);
            }
        }
        return out;
    }

    private static String nameAt(Map<Vector3i, org.bson.BsonDocument> blocks, int x, int y, int z) {
        org.bson.BsonDocument b = blocks.get(new Vector3i(x, y, z));
        return b == null ? null : b.getString("name").getValue();
    }

    private static void shippedInnsHaveNineClosedRooms() throws Exception {
        for (String inn : new String[] {"Inn_001", "Inn_002"}) {
            String json = prefab("Inn/" + inn);
            Map<Vector3i, org.bson.BsonDocument> blocks = blocksOf(json);
            List<InnRoom> rooms = InnRooms.of(json);
            eq(9, rooms.size());
            Set<Vector3i> doorCells = new java.util.HashSet<>();
            for (InnRoom r : rooms) {
                doorCells.addAll(r.door());
            }
            eq(18, doorCells.size());
            for (int n = 0; n < rooms.size(); n++) {
                InnRoom r = rooms.get(n);
                String at = inn + " room " + n;
                int y = r.min().y;
                eq(y + InnRooms.HEIGHT - 1, r.max().y);
                for (int x = r.min().x; x <= r.max().x; x++) {
                    for (int z = r.min().z; z <= r.max().z; z++) {
                        String name = nameAt(blocks, x, y + 1, z);
                        check(name == null || name.startsWith("Orbis_") || name.startsWith("Furniture_"), at + " has a wall at " + x + "," + z + ": " + name);
                        check(!doorCells.contains(new Vector3i(x, y + 1, z)), at + " box holds a door");
                        for (InnRoom o : rooms) {
                            check(o == r || !(o.guest().x == x && o.guest().z == z && o.guest().y >= r.min().y && o.guest().y <= r.max().y), at + " holds the guest of another room");
                        }
                    }
                }
                eq(2, r.door().size());
                org.bson.BsonDocument d0 = blocks.get(r.door().get(0));
                org.bson.BsonDocument d1 = blocks.get(r.door().get(1));
                check(d0 != null && HouseDoors.isDoor(d0.getString("name").getValue()) && !d0.containsKey("filler"), at + " door origin");
                check(d1 != null && HouseDoors.isDoor(d1.getString("name").getValue()) && d1.containsKey("filler"), at + " door filler");
                eq(r.door().get(0).y, y);
                Vector3i s = r.sign();
                eq(y + 2, s.y);
                eq(null, nameAt(blocks, s.x, s.y, s.z));
                String above = nameAt(blocks, r.door().get(0).x, y + 2, r.door().get(0).z);
                check(above != null && above.startsWith("Wood_Hardwood_Planks"), at + " planks above the door: " + above);
                int[][] hooks = {{1, 0}, {0, -1}, {-1, 0}, {0, 1}};
                int[] h = hooks[r.signRotation()];
                String behind = nameAt(blocks, s.x + h[0], s.y, s.z + h[1]);
                check(behind != null && behind.startsWith("Wood_Hardwood_Planks"), at + " planks behind the sign: " + behind);
                check(r.min().x <= r.guest().x && r.guest().x <= r.max().x && r.min().z <= r.guest().z && r.guest().z <= r.max().z, at + " guest in box");
            }
        }
        eq(2, InnRooms.signRotationFacing(1, 0));
        eq(0, InnRooms.signRotationFacing(-1, 0));
        eq(1, InnRooms.signRotationFacing(0, 1));
        eq(3, InnRooms.signRotationFacing(0, -1));
    }

    private static void roomsFollowTheGuestOrder() throws Exception {
        for (String inn : new String[] {"Inn_001", "Inn_002"}) {
            String json = prefab("Inn/" + inn);
            ResidentLayout layout = ResidentLayout.parse(org.bson.BsonDocument.parse(json), Map.of());
            List<Vector3i> guests = new ArrayList<>();
            for (ResidentLayout.Marker m : layout.markers()) {
                if ("Village_Guest".equals(m.role())) {
                    guests.add(m.cell());
                }
            }
            List<InnRoom> rooms = InnRooms.of(json);
            eq(guests.size(), rooms.size());
            for (int i = 0; i < rooms.size(); i++) {
                eq(guests.get(i), rooms.get(i).guest());
            }
        }
    }

    private static void lockedInnCarriesItsRooms() {
        VillageAssets.Loaded assets = VillageTests.shippedAssets();
        for (Rotation rot : new Rotation[] {Rotation.None, Rotation.Ninety, Rotation.OneEighty, Rotation.TwoSeventy}) {
            GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, -2, 77L, GeneratedVillages.Kind.VILLAGE, List.<int[]>of(new int[] {100, 200}));
            e.state = GeneratedVillages.State.BUILT;
            e.buildings.add(new GeneratedVillages.Built("station", "Village/Station/Station_001.prefab.json", 90, 70, 190, Rotation.None, List.of()));
            GeneratedVillages.Built b = new GeneratedVillages.Built("inn", "Village/Inn/Inn_002.prefab.json", 110, 70, 210, rot, List.of());
            e.buildings.add(b);
            GeneratedSettlement.Building out = SettlementLocks.of(e, assets).buildings().get(0);
            LodgingLayout paste = assets.lodging(b.prefab());
            eq(9, paste.rooms().size());
            eq(9, out.rooms().size());
            List<GeneratedSettlement.Cell> doors = new ArrayList<>();
            for (int i = 0; i < 9; i++) {
                InnRoom r = paste.rooms().get(i);
                GeneratedSettlement.Room w = out.rooms().get(i);
                GeneratedSettlement.Cell a = SettlementLocks.cell(r.min(), b);
                GeneratedSettlement.Cell c = SettlementLocks.cell(r.max(), b);
                eq(new GeneratedSettlement.Cell(Math.min(a.x(), c.x()), Math.min(a.y(), c.y()), Math.min(a.z(), c.z())), w.min());
                eq(new GeneratedSettlement.Cell(Math.max(a.x(), c.x()), Math.max(a.y(), c.y()), Math.max(a.z(), c.z())), w.max());
                eq(SettlementLocks.cell(r.sign(), b), w.sign());
                eq(com.hypixel.hytale.server.core.prefab.PrefabRotation.fromRotation(b.rotation()).getRotation(r.signRotation()), w.signRotation());
                for (Vector3i d : r.door()) {
                    doors.add(SettlementLocks.cell(d, b));
                }
                eq(List.of(SettlementLocks.cell(r.door().get(0), b), SettlementLocks.cell(r.door().get(1), b)), w.door());
            }
            eq(doors, out.doors());
        }
    }

    private static void signActionPerCell() {
        eq(LodgingPass.SignAction.PLACE, LodgingPass.signAction(null));
        eq(LodgingPass.SignAction.PLACE, LodgingPass.signAction("Empty"));
        eq(LodgingPass.SignAction.DONE, LodgingPass.signAction(LodgingPass.ROOM_SIGN));
        eq(LodgingPass.SignAction.DONE, LodgingPass.signAction(LodgingPass.RENTED_SIGN));
        eq(LodgingPass.SignAction.WAIT, LodgingPass.signAction("Rock_Stone"));
    }

    private static void innWorkHasNineSigns() {
        VillageAssets.Loaded assets = VillageTests.shippedAssets();
        for (Rotation rot : new Rotation[] {Rotation.None, Rotation.Ninety, Rotation.OneEighty, Rotation.TwoSeventy}) {
            GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, -2, 77L, GeneratedVillages.Kind.VILLAGE, List.<int[]>of(new int[] {100, 200}));
            e.state = GeneratedVillages.State.BUILT;
            e.buildings.add(new GeneratedVillages.Built("station", "Village/Station/Station_001.prefab.json", 90, 70, 190, Rotation.None, List.of()));
            e.buildings.add(new GeneratedVillages.Built("inn", "Village/Inn/Inn_002.prefab.json", 110, 70, 210, rot, List.of()));
            List<LodgingPass.Work> work = LodgingPass.wanted(e, assets);
            eq(1, work.size());
            List<LodgingPass.RoomSign> signs = work.get(0).signs();
            eq(9, signs.size());
            List<GeneratedSettlement.Room> rooms = SettlementLocks.of(e, assets).buildings().get(0).rooms();
            for (int i = 0; i < 9; i++) {
                GeneratedSettlement.Cell c = rooms.get(i).sign();
                eq(new Vector3i(c.x(), c.y(), c.z()), signs.get(i).cell());
                eq(rooms.get(i).signRotation(), signs.get(i).rotation());
            }
        }
    }

    private static void doorsClosedOnceWhileSignsWait() {
        check(LodgingPass.closesDoors(false), "doors not yet done are closed");
        check(!LodgingPass.closesDoors(true), "doors already done are never closed again");
        LodgingPass.Progress first = LodgingPass.progress(false, true, false);
        check(first.doors() && !first.complete(), "doors done, a sign waiting: doors recorded, building not complete");
        LodgingPass.Progress later = LodgingPass.progress(true, false, false);
        check(later.doors() && !later.complete(), "doors stay recorded while a sign waits");
        LodgingPass.Progress notClosed = LodgingPass.progress(false, false, true);
        check(!notClosed.doors() && !notClosed.complete(), "a door that could not be closed leaves both open");
        LodgingPass.Progress all = LodgingPass.progress(true, false, true);
        check(all.doors() && all.complete(), "doors and signs done: complete");
    }

    private static void lodgingDoorsListRoundTrip() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry a = r.add("w", 1, 2, 5L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        GeneratedVillages.Entry b = r.add("w", 3, 4, 6L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {30, 40}));
        check(r.lodgingDoors(a).isEmpty(), "no door handled by default");
        r.markLodgingDoors(b, List.of(1, 3));
        r.markLodging(b, List.of(1));
        JsonFiles.flush();
        r.load(tmp);
        List<GeneratedVillages.Entry> back = r.entries("w");
        check(r.lodgingDoors(back.get(0)).isEmpty(), "an entry saved without the key reads nothing");
        java.util.BitSet d = r.lodgingDoors(back.get(1));
        check(d.cardinality() == 2 && d.get(1) && d.get(3), "the door-handled indexes are read back");
        java.util.BitSet l = r.lodging(back.get(1));
        check(l.cardinality() == 1 && l.get(1), "the lodging list is separate");
    }

    private static String json(List<String> blocks) {
        return "{\"version\": 8, \"anchorX\": 0, \"anchorY\": 0, \"anchorZ\": 0, \"blocks\": [" + String.join(", ", blocks) + "]}";
    }

    private static String block(int x, int y, int z, String name, boolean filler) {
        return "{\"x\": " + x + ", \"y\": " + y + ", \"z\": " + z + ", \"name\": \"" + name + "\"" + (filler ? ", \"filler\": 1024" : "") + "}";
    }

    private static final String WALL = "Rock_Stone";
    private static final String DOOR = "*Furniture_Village_Door_State_Definitions_CloseDoorOut";

    /** A sealed box from (x0, -1, 0) to (x1, 4, 6) with doors at the given origin cells (the wall cells of the door are left out). */
    private static List<String> box(int x0, int x1, List<Vector3i> doors, Set<Vector3i> holes) {
        List<String> out = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = -1; y <= 4; y++) {
                for (int z = 0; z <= 6; z++) {
                    Vector3i at = new Vector3i(x, y, z);
                    boolean surface = x == x0 || x == x1 || z == 0 || z == 6 || y == -1 || y == 4;
                    boolean door = false;
                    for (Vector3i d : doors) {
                        door |= at.equals(d) || at.equals(new Vector3i(d.x, d.y + 1, d.z));
                    }
                    if (surface && !door && !holes.contains(at)) {
                        out.add(block(x, y, z, WALL, false));
                    }
                }
            }
        }
        for (Vector3i d : doors) {
            out.add(block(d.x, d.y, d.z, DOOR, false));
            out.add(block(d.x, d.y + 1, d.z, DOOR, true));
        }
        return out;
    }

    private static void insideCellOfASealedRoom() {
        // the inside is the side of the sealed room, whatever the wall the door is in
        for (Vector3i[] c : new Vector3i[][] {
                {new Vector3i(0, 0, 3), new Vector3i(1, 0, 3)}, {new Vector3i(6, 0, 3), new Vector3i(5, 0, 3)},
                {new Vector3i(3, 0, 0), new Vector3i(3, 0, 1)}, {new Vector3i(3, 0, 6), new Vector3i(3, 0, 5)}}) {
            String prefab = json(box(0, 6, List.of(c[0]), Set.of()));
            List<Vector3i> doors = HouseDoors.of(prefab);
            eq(2, doors.size());
            List<Vector3i> insides = HouseDoors.insides(prefab);
            eq(doors.size(), insides.size());
            for (int i = 0; i < doors.size(); i++) {
                Vector3i d = doors.get(i);
                Vector3i expected = new Vector3i(c[1]).add(0, d.y - c[0].y, 0);
                eq(expected, insides.get(i));
            }
        }
    }

    private static void noInsideCellWhenBothSidesAreTheSame() {
        // a hole in the wall: the room leaks out, both sides lead outside
        List<String> leaking = box(0, 6, List.of(new Vector3i(0, 0, 3)), Set.of(new Vector3i(3, 4, 3)));
        eq(List.of(), HouseDoors.insides(json(leaking)));
        // a door between two sealed rooms: both sides are enclosed
        List<String> twoRooms = box(0, 12, List.of(new Vector3i(6, 0, 3)), Set.of());
        for (int y = -1; y <= 4; y++) {
            for (int z = 0; z <= 6; z++) {
                boolean door = z == 3 && (y == 0 || y == 1);
                if (!door) {
                    twoRooms.add(block(6, y, z, WALL, false));
                }
            }
        }
        eq(List.of(), HouseDoors.insides(json(twoRooms)));
        // a door in the open
        List<String> open = new ArrayList<>(List.of(block(0, 0, 0, DOOR, false), block(0, 1, 0, DOOR, true)));
        eq(List.of(), HouseDoors.insides(json(open)));
        eq(List.of(), HouseDoors.insides(json(List.of(block(0, 0, 0, WALL, false)))));
    }

    private static void shippedHouseDoorsKnowTheirInside() throws Exception {
        // entrance doors: the inside is the enclosed side
        for (String name : new String[] {"House_Small/House_Small_001", "House_Small/House_Small_002"}) {
            String json = prefab(name);
            List<Vector3i> doors = HouseDoors.of(json);
            List<Vector3i> insides = HouseDoors.insides(json);
            eq(2, doors.size());
            eq(2, insides.size());
            for (int i = 0; i < 2; i++) {
                eq(new Vector3i(5, doors.get(i).y, 0), insides.get(i)); // the front step (with the anchor) is at x = 3
            }
        }
        // medium houses: entrance (interior side, +z), door of the upper room onto its balcony (room side, -z) and door between the upper
        // bedroom and the next room (bedroom side, -z)
        for (String name : new String[] {"House_Medium/House_Medium_001", "House_Medium/House_Medium_002"}) {
            String json = prefab(name);
            List<Vector3i> doors = HouseDoors.of(json);
            List<Vector3i> insides = HouseDoors.insides(json);
            eq(6, doors.size());
            eq(6, insides.size());
            for (int i = 0; i < doors.size(); i++) {
                Vector3i d = doors.get(i);
                int dz = d.z == 6 ? 1 : -1;
                check(d.z == 6 || d.z == 11 || d.z == 14, name + " unexpected door " + d);
                eq(new Vector3i(d.x, d.y, d.z + dz), insides.get(i));
            }
        }
    }

    private static void doorWithFenceAtItsThresholdUsesTheFillerHeight() {
        // a fence on the outer step at the height of the door origin: only the filler height has two free neighbours
        List<String> b = box(0, 6, List.of(new Vector3i(0, 0, 3)), Set.of());
        b.add(block(-1, 0, 3, "Wood_Hardwood_Fence", false));
        List<Vector3i> insides = HouseDoors.insides(json(b));
        eq(2, insides.size());
        for (int i = 0; i < 2; i++) {
            check(insides.get(i) != null && insides.get(i).x == 1 && insides.get(i).z == 3, "inside is the room: " + insides.get(i));
        }
    }

    private static void smallerEnclosedFillIsTheInside() {
        // a door between a big room (x 0..12) and a small one (x 12..16): the small one is the inside
        List<String> b = box(0, 12, List.of(new Vector3i(12, 0, 3)), Set.of());
        for (int x = 13; x <= 16; x++) {
            for (int y = -1; y <= 4; y++) {
                for (int z = 0; z <= 6; z++) {
                    if (x == 16 || z == 0 || z == 6 || y == -1 || y == 4) {
                        b.add(block(x, y, z, WALL, false));
                    }
                }
            }
        }
        List<Vector3i> insides = HouseDoors.insides(json(b));
        eq(2, insides.size());
        eq(new Vector3i(13, 0, 3), insides.get(0));
    }

    private static void lockedHousesCarryTheirInsideCells() {
        VillageAssets.Loaded assets = VillageTests.shippedAssets();
        GeneratedVillages.Entry e = VillageTests.saleVillage();
        List<GeneratedSettlement.Building> out = SettlementLocks.of(e, assets).buildings();
        int withInside = 0;
        for (SaleSigns.Wanted w : SaleSigns.wanted(e, assets)) {
            GeneratedVillages.Built b = e.buildings.get(w.index());
            GeneratedSettlement.Building built = out.get(w.index() - 1);
            LodgingLayout layout = assets.lodging(b.prefab());
            eq(layout.doors().size(), layout.insides().size());
            if (built.insides().isEmpty()) {
                check(layout.insides().stream().allMatch(java.util.Objects::isNull), b.prefab() + " has inside cells that were not handed over");
                continue;
            }
            eq(built.doors().size(), built.insides().size());
            for (int i = 0; i < built.doors().size(); i++) {
                Vector3i in = layout.insides().get(i);
                eq(in == null ? null : SettlementLocks.cell(in, b), built.insides().get(i));
                if (in != null) {
                    withInside++;
                }
            }
        }
        check(withInside >= 6, "the sale houses have inside cells: " + withInside);
        check(out.get(0).insides().isEmpty(), "the tavern has none");
    }

    private static void aMissingDoorCountsAsClosed() {
        String door = "*Furniture_Village_Door_State_Definitions_OpenDoorOut";
        List<Integer> asked = new ArrayList<>();
        // one door missing, the other closed: done, and nothing is asked for the empty cell
        check(LodgingPass.closeDoors(java.util.Arrays.asList("Empty", door), n -> { asked.add(n); return true; }), "one missing, one closed");
        eq(List.of(1), asked);
        check(LodgingPass.closeDoors(java.util.Arrays.asList(null, "Rock_Stone"), n -> false), "no door at all counts as closed");
        check(LodgingPass.closeDoors(List.of(), n -> false), "no door cell");
        asked.clear();
        check(!LodgingPass.closeDoors(java.util.Arrays.asList(door, "Empty", door), n -> { asked.add(n); return n != 2; }), "a door that cannot be closed");
        eq(List.of(0, 2), asked);
        check(!LodgingPass.closeDoors(List.of(door), n -> false), "a door that stays open");
    }
}
