package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import com.keepkoolz.orbishorizon.api.ResidentSpec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Lodging API: doors, rooms and orders carried by the shared records. */
final class LodgingTests {
    private LodgingTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        T[] tests = {LodgingTests::apiKeepsOldConstructors, LodgingTests::doorAtFindsBothCells, LodgingTests::roomLookups,
                LodgingTests::rentAndGiveBack, LodgingTests::reRegistrationKeepsTenantsInPlace, LodgingTests::fileKeepsDoorsRoomsAndTenants,
                LodgingTests::fileWithoutLodgingFields,
                LodgingTests::purchaseGivesOwnership, LodgingTests::legacyBoughtAdoptsSignOwner, LodgingTests::reRegistrationWithDoorsKeepsOwnership,
                LodgingTests::doorBlockIds, LodgingTests::doorRuleMatrix, LodgingTests::doorTextsInBothLanguages,
                LodgingTests::trustNeedsThreeDifferentDays, LodgingTests::trustFileRoundTripAndMissingFile, LodgingTests::forgetClearsTheSettlement,
                LodgingTests::orderOfDayIsStableAndVaried, LodgingTests::trustOpensTheVillagerHouse,
                LodgingTests::deliveryIsAllOrNothing, LodgingTests::ownerTextsInBothLanguages,
                LodgingTests::rentalOffer, LodgingTests::rentalPricePaidInEssences, LodgingTests::placingInARoomIsRefused,
                LodgingTests::roomTextsInBothLanguages, LodgingTests::rentedRoomHasNoResident,
                LodgingTests::buyersAdoptedOncePerWorld, LodgingTests::innDoorsWrittenOnce, LodgingTests::hasTenantsFollowsTheRegistry,
                LodgingTests::orderTextsAreFinal, LodgingTests::roomSignProtectionByBlockType, LodgingTests::doorOpensFromTheInside,
                LodgingTests::roomBoxRule, LodgingTests::insideCellsRoundTrip, LodgingTests::progressShownAfterFirstDelivery,
                LodgingTests::itemLabelFallsBackToTheId, LodgingTests::orderMessagesCarryTheItemAsText, LodgingTests::buybackNeedsTrust,
                LodgingTests::tenantChangesTheirRoom};
        String[] names = {"apiKeepsOldConstructors", "doorAtFindsBothCells", "roomLookups", "rentAndGiveBack", "reRegistrationKeepsTenantsInPlace",
                "fileKeepsDoorsRoomsAndTenants", "fileWithoutLodgingFields",
                "purchaseGivesOwnership", "legacyBoughtAdoptsSignOwner", "reRegistrationWithDoorsKeepsOwnership",
                "doorBlockIds", "doorRuleMatrix", "doorTextsInBothLanguages",
                "trustNeedsThreeDifferentDays", "trustFileRoundTripAndMissingFile", "forgetClearsTheSettlement",
                "orderOfDayIsStableAndVaried", "trustOpensTheVillagerHouse",
                "deliveryIsAllOrNothing", "ownerTextsInBothLanguages",
                "rentalOffer", "rentalPricePaidInEssences", "placingInARoomIsRefused", "roomTextsInBothLanguages", "rentedRoomHasNoResident",
                "buyersAdoptedOncePerWorld", "innDoorsWrittenOnce", "hasTenantsFollowsTheRegistry", "orderTextsAreFinal",
                "roomSignProtectionByBlockType", "doorOpensFromTheInside", "roomBoxRule", "insideCellsRoundTrip", "progressShownAfterFirstDelivery",
                "itemLabelFallsBackToTheId", "orderMessagesCarryTheItemAsText", "buybackNeedsTrust", "tenantChangesTheirRoom"};
        int n = 0;
        for (int i = 0; i < tests.length; i++) {
            try {
                tests[i].run();
                n++;
            } catch (Throwable e) {
                System.err.println("FAILED: " + names[i]);
                e.printStackTrace();
                System.exit(1);
            } finally {
                VillageLocks.setSource(null);
            }
        }
        return n;
    }

    static void apiKeepsOldConstructors() {
        GeneratedSettlement.Building old = new GeneratedSettlement.Building("p", 1, 2, 3, Rotation.None, null);
        eq(List.of(), old.doors());
        eq(List.of(), old.rooms());
        ResidentSpec spec = new ResidentSpec("s:0:owner", "Village_Owner", ResidentSpec.Kind.OWNER, List.of(), null, 7L);
        eq(List.of(), spec.orders());
        GeneratedSettlement.Room room = new GeneratedSettlement.Room(new GeneratedSettlement.Cell(0, 0, 0), new GeneratedSettlement.Cell(1, 3, 1), null, null, 0);
        eq(List.of(), room.door());
    }

    private static final String INN = "Village/Inn/Inn_001.prefab.json";
    private static final VillageLocks.CellSource DOOR_CELLS = (prefab, rotation) ->
            VillageLockCells.of(new int[] {-2, 0, 5, 4, 0, 1, 4, 1, 1, 4, 0, 11, 4, 1, 11}, rotation);
    private static final VillageLocks.CellSource BOX = (prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 6, 3, 3}, rotation);

    private static GeneratedSettlement.Cell cell(int x, int y, int z) {
        return new GeneratedSettlement.Cell(x, y, z);
    }

    private static GeneratedSettlement.Room room(int minX, int minZ, int doorX, int doorZ, int signX, int signZ) {
        return new GeneratedSettlement.Room(cell(minX, 64, minZ), cell(minX + 3, 67, minZ + 3), List.of(cell(doorX, 64, doorZ), cell(doorX, 65, doorZ)),
                cell(signX, 66, signZ), 2);
    }

    private static GeneratedSettlement inn(String origin, List<GeneratedSettlement.Cell> doors, List<GeneratedSettlement.Room> rooms) {
        return new GeneratedSettlement("village:1:2", origin, List.of(new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, null, doors, rooms)));
    }

    private static GeneratedSettlement twoRooms(String origin) {
        return inn(origin, List.of(), List.of(room(0, 0, 4, 1, 5, 1), room(0, 10, 4, 11, 5, 11)));
    }

    static void doorAtFindsBothCells() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {3, 0, 0, 3, 1, 0}, rotation));
            VillageLocks.register("w", UUID.randomUUID(), List.of(inn("Brume", List.of(cell(3, 64, 0), cell(3, 65, 0)), List.of())));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            check(VillageLocks.doorAt("w", 3, 64, 0) == b, "lower door cell");
            check(VillageLocks.doorAt("w", 3, 65, 0) == b, "upper door cell");
            check(VillageLocks.doorAt("w", 3, 66, 0) == null, "above the door");
            eq(-1, b.roomOfDoor(3, 64, 0));
            check(b.isDoor(3, 65, 0) && !b.isDoor(0, 64, 0), "door set");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void roomLookups() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            VillageLocks.register("w", UUID.randomUUID(), List.of(inn("Brume", List.of(), List.of(
                    new GeneratedSettlement.Room(cell(0, 64, 0), cell(3, 67, 3), List.of(cell(4, 64, 1), cell(4, 65, 1)), cell(5, 66, 1), 1)))));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            VillageLocks.RoomRef in = VillageLocks.roomAt("w", 1, 65, 1);
            check(in != null && in.room() == 0 && in.building() == b, "air of the room");
            check(VillageLocks.roomAt("w", 1, 68, 1) == null, "above the room");
            VillageLocks.RoomRef sign = VillageLocks.roomSignAt("w", 5, 66, 1);
            check(sign != null && sign.room() == 0, "sign cell");
            check(VillageLocks.roomSignAt("w", 5, 67, 1) == null, "not the sign");
            eq(0, b.roomOfDoor(4, 65, 1));
            eq(-1, b.roomOfDoor(4, 66, 1));
            eq(0, b.roomOfSign(5, 66, 1));
            eq(0, b.roomAt(1, 65, 1));
            long k = VillageLocks.cellKey(-3, 64, -5);
            check(k != VillageLocks.cellKey(3, 64, 5) && k != VillageLocks.cellKey(-3, 64, 5), "keys differ by sign");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void rentAndGiveBack() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            VillageLocks.register("w", UUID.randomUUID(), List.of(twoRooms("Brume")));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            UUID a = UUID.randomUUID();
            UUID c = UUID.randomUUID();
            eq(true, VillageLocks.rent(b, 0, a, "Ada"));
            eq(new VillageLocks.Tenant(a, "Ada"), VillageLocks.tenantOf(b, 0));
            eq(false, VillageLocks.rent(b, 0, c, "Cal"));
            eq(false, VillageLocks.rent(b, 1, a, "Ada"));
            eq(false, VillageLocks.rent(b, 2, c, "Cal"));
            eq(true, VillageLocks.hasRoomIn(b, a));
            eq(false, VillageLocks.hasRoomIn(b, c));
            eq(false, VillageLocks.giveBack(b, 0, c));
            eq(true, VillageLocks.giveBack(b, 0, a));
            eq(null, VillageLocks.tenantOf(b, 0));
            eq(false, VillageLocks.giveBack(b, 0, a));
            eq(true, VillageLocks.rent(b, 1, a, "Ada"));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void reRegistrationKeepsTenantsInPlace() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            UUID world = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(twoRooms("Brume")));
            UUID a = UUID.randomUUID();
            eq(true, VillageLocks.rent(VillageLocks.settlements("w").get(0).buildings.get(0), 1, a, "Ada"));
            VillageLocks.register("w", world, List.of(twoRooms("Brume")));
            eq(new VillageLocks.Tenant(a, "Ada"), VillageLocks.tenantOf(VillageLocks.settlements("w").get(0).buildings.get(0), 1));
            // the same building at another origin is another building
            VillageLocks.register("w", world, List.of(new GeneratedSettlement("village:1:2", "Brume", List.of(new GeneratedSettlement.Building(INN, 50, 64, 0,
                    Rotation.None, null, List.of(), List.of(room(50, 0, 54, 1, 55, 1)))))));
            VillageLocks.Building moved = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(null, VillageLocks.tenantOf(moved, 0));
            eq(false, VillageLocks.hasRoomIn(moved, a));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void fileKeepsDoorsRoomsAndTenants() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            List<GeneratedSettlement.Cell> doors = List.of(cell(4, 64, 1), cell(4, 65, 1));
            VillageLocks.register("w", UUID.randomUUID(), List.of(inn("Brume", doors, List.of(room(0, 0, 4, 1, 5, 1), room(0, 10, 4, 11, 5, 11)))));
            UUID a = UUID.randomUUID();
            eq(true, VillageLocks.rent(VillageLocks.settlements("w").get(0).buildings.get(0), 1, a, "Ada"));
            VillageLocks.flush();
            VillageLocks.init(dir);
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(List.of(cell(4, 64, 1), cell(4, 65, 1), cell(4, 64, 11), cell(4, 65, 11)), r.doors);
            eq(List.of(room(0, 0, 4, 1, 5, 1), room(0, 10, 4, 11, 5, 11)), r.rooms);
            eq(2, r.rooms.get(0).signRotation());
            eq(new VillageLocks.Tenant(a, "Ada"), VillageLocks.tenantOf(r, 1));
            eq(null, VillageLocks.tenantOf(r, 0));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void fileWithoutLodgingFields() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            Files.writeString(dir.resolve(VillageLocks.FILE_NAME), "{\"version\": 1, \"settlements\": [{\"world\": \"w\", \"id\": \"village:1:2\", "
                    + "\"name\": \"Brume\", \"buildings\": [{\"prefab\": \"" + INN + "\", \"x\": 0, \"y\": 64, \"z\": 0, \"rotation\": \"None\"}]}]}");
            VillageLocks.init(dir);
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(List.of(), b.doors);
            eq(List.of(), b.rooms);
            eq(true, b.tenants.isEmpty());
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    private static GeneratedSettlement forSale(String id, GeneratedSettlement.Sale sale) {
        return new GeneratedSettlement(id, "Brume", List.of(new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, sale)));
    }

    static void purchaseGivesOwnership() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:2", new GeneratedSettlement.Sale(200, 3, 66, 0))));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            UUID buyer = UUID.randomUUID();
            UUID other = UUID.randomUUID();
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, buyer) != null, "locked before the purchase");
            eq(true, VillageLocks.markBought(b, buyer));
            eq(buyer, b.owner);
            eq(true, b.bought);
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, buyer) == null, "open to the buyer");
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, other) != null, "closed to another");
            VillageLocks.settlements("w").get(0).unlocked = true;
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, other) != null, "still closed to another when the settlement is unlocked");
            eq(false, VillageLocks.markBought(b, other));
            eq(buyer, b.owner);
            eq(false, VillageLocks.markBought(b, null));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    private static VillageLocks.Building boughtWithoutOwner(Path dir, GeneratedSettlement.Sale sale) {
        VillageLocks.init(dir);
        VillageLocks.setSource(BOX);
        VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:2", sale)));
        return VillageLocks.settlements("w").get(0).buildings.get(0);
    }

    static void legacyBoughtAdoptsSignOwner() throws Exception {
        GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(200, 3, 66, 0);
        UUID u = UUID.randomUUID();
        // not bought: never touched
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.Building b = boughtWithoutOwner(dir, sale);
            eq(0, VillageLocks.adoptBuyers("w", s -> UUID.randomUUID()));
            eq(null, b.owner);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
        // bought before owners were recorded, no sign owner: open as before
        dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.Building b = boughtWithoutOwner(dir, sale);
            b.bought = true;
            eq(0, VillageLocks.adoptBuyers("w", s -> null));
            eq(null, b.owner);
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, UUID.randomUUID()) == null, "no sign owner: open as before");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
        // another world is not touched, the sign owner of the sale cell is adopted and kept in the file
        dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.Building b = boughtWithoutOwner(dir, sale);
            b.bought = true;
            eq(0, VillageLocks.adoptBuyers("other", s -> UUID.randomUUID()));
            eq(1, VillageLocks.adoptBuyers("w", s -> s.equals(sale) ? u : null));
            eq(u, b.owner);
            VillageLocks.flush();
            VillageLocks.init(dir);
            eq(u, VillageLocks.settlements("w").get(0).buildings.get(0).owner);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void buyersAdoptedOncePerWorld() throws Exception {
        GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(200, 3, 66, 0);
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.Building b = boughtWithoutOwner(dir, sale);
            b.bought = true;
            // first run of the world: nobody has a sign on the sale cell
            eq(0, VillageLocks.adoptBuyers("w", s -> null));
            // a player puts a sign there later: the next start does not give him the house
            eq(0, VillageLocks.adoptBuyers("w", s -> UUID.randomUUID()));
            eq(null, b.owner);
            VillageLocks.flush();
            check(Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("buyersAdopted"), "the flag is in the file");
            VillageLocks.init(dir);
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(0, VillageLocks.adoptBuyers("w", s -> UUID.randomUUID()));
            eq(null, r.owner);
            // a world that never ran is still to adopt
            VillageLocks.register("other", UUID.randomUUID(), List.of(forSale("village:3:4", sale)));
            VillageLocks.Building o = VillageLocks.settlements("other").get(0).buildings.get(0);
            o.bought = true;
            UUID u = UUID.randomUUID();
            eq(1, VillageLocks.adoptBuyers("other", s -> u));
            eq(u, o.owner);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void innDoorsWrittenOnce() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(DOOR_CELLS);
            GeneratedSettlement.Cell entrance = cell(-2, 64, 5);
            List<GeneratedSettlement.Room> rooms = List.of(room(0, 0, 4, 1, 5, 1), room(0, 10, 4, 11, 5, 11));
            List<GeneratedSettlement.Cell> doors = List.of(entrance, cell(4, 64, 1), cell(4, 65, 1), cell(4, 64, 11), cell(4, 65, 11));
            VillageLocks.register("w", UUID.randomUUID(), List.of(inn("Brume", doors, rooms)));
            VillageLocks.flush();
            String text = Files.readString(dir.resolve(VillageLocks.FILE_NAME));
            org.bson.BsonDocument b = org.bson.BsonDocument.parse(text).getArray("settlements").get(0).asDocument().getArray("buildings").get(0).asDocument();
            eq(1, b.getArray("doors").size());
            VillageLocks.init(dir);
            VillageLocks.setSource(DOOR_CELLS);
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(doors, r.doors);
            eq(0, r.roomOfDoor(4, 65, 1));
            eq(1, r.roomOfDoor(4, 64, 11));
            check(VillageLocks.doorAt("w", 4, 65, 11) == r, "room door found");
            check(VillageLocks.doorAt("w", -2, 64, 5) == r, "entrance door found");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
        // a file written with the room doors twice loads to the same state
        dir = Files.createTempDirectory("village-locks");
        try {
            String d1 = "{\"x\": 4, \"y\": 64, \"z\": 1}";
            String d2 = "{\"x\": 4, \"y\": 65, \"z\": 1}";
            Files.writeString(dir.resolve(VillageLocks.FILE_NAME), "{\"version\": 1, \"settlements\": [{\"world\": \"w\", \"id\": \"village:1:2\", "
                    + "\"name\": \"Brume\", \"buildings\": [{\"prefab\": \"" + INN + "\", \"x\": 0, \"y\": 64, \"z\": 0, \"rotation\": \"None\", "
                    + "\"doors\": [" + d1 + ", " + d2 + "], \"rooms\": [{\"min\": {\"x\": 0, \"y\": 64, \"z\": 0}, \"max\": {\"x\": 3, \"y\": 67, \"z\": 3}, "
                    + "\"door\": [" + d1 + ", " + d2 + "], \"rotation\": 2}]}]}]}");
            VillageLocks.init(dir);
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(List.of(cell(4, 64, 1), cell(4, 65, 1)), r.doors);
            eq(0, r.roomOfDoor(4, 64, 1));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void hasTenantsFollowsTheRegistry() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            eq(false, VillageLocks.hasTenants("w"));
            VillageLocks.register("w", UUID.randomUUID(), List.of(twoRooms("Brume")));
            eq(false, VillageLocks.hasTenants("w"));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            UUID a = UUID.randomUUID();
            eq(true, VillageLocks.rent(b, 0, a, "Ada"));
            eq(true, VillageLocks.hasTenants("w"));
            eq(false, VillageLocks.hasTenants("other"));
            eq(true, VillageLocks.giveBack(b, 0, a));
            eq(false, VillageLocks.hasTenants("w"));
            eq(true, VillageLocks.rent(b, 1, a, "Ada"));
            VillageLocks.flush();
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            eq(true, VillageLocks.hasTenants("w"));
            VillageLocks.forget("w", "village:1:2");
            eq(false, VillageLocks.hasTenants("w"));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void orderTextsAreFinal() throws Exception {
        java.util.Map<String, java.util.Map<String, String>> want = java.util.Map.of(
                "en-US", java.util.Map.of(
                        "wanted", "Today I could use this: {item}, {count} in all.",
                        "missing", "Still {count} short: {item}.",
                        "progress", "You have helped me on {count} of {total} days.",
                        "trustGranted", "You have been kind to me, and I will not forget it. My door is open to you, make yourself at home."),
                "fr-FR", java.util.Map.of(
                        "wanted", "Aujourd'hui, il me faudrait ceci : {item}, {count} en tout.",
                        "missing", "Il en manque encore {count} : {item}.",
                        "progress", "Vous m'avez déjà rendu service {count} fois sur {total}.",
                        "trustGranted", "Vous m'avez rendu bien des services, je ne l'oublierai pas. Ma porte vous est ouverte, faites comme chez vous."));
        for (var lang : want.entrySet()) {
            List<String> lines = Files.readAllLines(Path.of("Server/Languages/" + lang.getKey() + "/server.lang"));
            for (var line : lang.getValue().entrySet()) {
                check(lines.contains("orbis_horizon.chat.village.order." + line.getKey() + " = " + line.getValue()), lang.getKey() + " " + line.getKey());
            }
        }
    }

    static void roomSignProtectionByBlockType() {
        check(BalloonLockSystems.isRoomSignBlock("Orbis_Village_Sign_Room"), "free room sign");
        check(BalloonLockSystems.isRoomSignBlock("Orbis_Village_Sign_Room_Rented"), "rented room sign");
        check(!BalloonLockSystems.isRoomSignBlock("Furniture_Torch"), "a torch in the sign cell is free");
        check(!BalloonLockSystems.isRoomSignBlock("Orbis_Village_Sign_For_Sale"), "another sign");
        check(!BalloonLockSystems.isRoomSignBlock(null), "no block");
    }

    static void progressShownAfterFirstDelivery() {
        check(!VillageOwnerPage.showProgress(VillagerTrust.Progress.NONE), "no delivery yet");
        check(VillageOwnerPage.showProgress(new VillagerTrust.Progress(1, 4, false)), "one delivery");
        check(!VillageOwnerPage.showProgress(new VillagerTrust.Progress(3, 3, true)), "trusted");
    }

    static void doorOpensFromTheInside() throws Exception {
        // door cell (10, 11), inside cell (10, 12): the inside is the side of +z
        check(DoorLocks.onInsideOfDoor(10, 11, 10, 12, 10.5, 12.5), "middle of the inside cell");
        check(DoorLocks.onInsideOfDoor(10, 11, 10, 12, 10.5, 12.1), "past the far face of the door cell");
        check(!DoorLocks.onInsideOfDoor(10, 11, 10, 12, 10.5, 12.0), "on the far face");
        check(!DoorLocks.onInsideOfDoor(10, 11, 10, 12, 10.5, 11.5), "on the door cell");
        check(!DoorLocks.onInsideOfDoor(10, 11, 10, 12, 10.5, 10.4), "outside");
        // the inside is the side of -x
        check(DoorLocks.onInsideOfDoor(10, 11, 9, 11, 9.4, 11.5), "inside along -x");
        check(!DoorLocks.onInsideOfDoor(10, 11, 9, 11, 10.4, 11.5), "door cell along -x");
        check(!DoorLocks.onInsideOfDoor(10, 11, 11, 11, 9.5, 11.5), "outside along +x");
        check(!DoorLocks.onInsideOfDoor(10, 11, 11, 12, 20.5, 20.5), "an inside cell that is not next to the door gives nothing");
        // through the registry: the player's position and the inside cell of the door cell
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 4, 1, 1}, rotation));
            GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(200, 3, 66, 0);
            List<GeneratedSettlement.Cell> doors = List.of(cell(4, 64, 1), cell(4, 65, 1));
            List<GeneratedSettlement.Cell> insides = List.of(cell(3, 64, 1), cell(3, 65, 1));
            VillageLocks.register("w", UUID.randomUUID(), List.of(new GeneratedSettlement("village:1:2", "Brume", List.of(
                    new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, sale, doors, List.of(), insides)))));
            VillageLocks.Building b = VillageLocks.doorAt("w", 4, 65, 1);
            check(b != null, "door found");
            check(DoorLockSystem.isInside(b, -1, 4, 64, 1, 3.5, 64.0, 1.5), "inside the house, lower cell");
            check(DoorLockSystem.isInside(b, -1, 4, 65, 1, 2.2, 64.0, 1.5), "inside the house, upper cell");
            check(!DoorLockSystem.isInside(b, -1, 4, 64, 1, 5.5, 64.0, 1.5), "outside the house");
            check(!DoorLockSystem.isInside(b, -1, 4, 64, 1, 4.5, 64.0, 1.5), "in the doorway");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void roomBoxRule() throws Exception {
        GeneratedSettlement.Room r = room(0, 0, 4, 1, 5, 1);
        check(DoorLocks.inRoomBox(r, 1.5, 64.0, 1.5), "in the room");
        check(DoorLocks.inRoomBox(r, 0.0, 64.0, 0.0), "min corner");
        check(DoorLocks.inRoomBox(r, 3.99, 65.9, 3.99), "max corner");
        check(DoorLocks.inRoomBox(r, 1.5, 65.5, 1.5), "head layer above the floor");
        check(!DoorLocks.inRoomBox(r, 1.5, 66.5, 1.5), "eave cell two above the floor");
        check(!DoorLocks.inRoomBox(r, 4.0, 64.0, 1.5), "past the wall");
        check(!DoorLocks.inRoomBox(r, 1.5, 63.9, 1.5), "under the floor");
        check(!DoorLocks.inRoomBox(r, 1.5, 68.0, 1.5), "over the box");
        check(!DoorLocks.inRoomBox(r, -0.1, 64.0, 1.5), "negative side");
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            VillageLocks.register("w", UUID.randomUUID(), List.of(twoRooms("Brume")));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            check(DoorLockSystem.isInside(b, 0, 4, 64, 1, 1.5, 64.0, 1.5), "inside room 0");
            check(!DoorLockSystem.isInside(b, 0, 4, 64, 1, 1.5, 64.0, 11.5), "inside room 1 is not room 0");
            check(!DoorLockSystem.isInside(b, 0, 4, 64, 1, 8.0, 64.0, 1.5), "in the corridor");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void insideCellsRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 4, 1, 1}, rotation));
            GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(200, 3, 66, 0);
            List<GeneratedSettlement.Cell> doors = List.of(cell(4, 64, 1), cell(4, 65, 1), cell(2, 64, 0), cell(2, 65, 0));
            List<GeneratedSettlement.Cell> insides = java.util.Arrays.asList(cell(3, 64, 1), cell(3, 65, 1), null, null);
            // the old constructors still work and give no inside cells
            eq(List.of(), new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, sale, doors, List.of()).insides());
            GeneratedSettlement.Building nb = new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, sale, doors, List.of(), insides);
            eq(insides, nb.insides());
            VillageLocks.register("w", UUID.randomUUID(), List.of(new GeneratedSettlement("village:1:2", "Brume", List.of(nb))));
            VillageLocks.flush();
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 4, 1, 1}, rotation));
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(doors, r.doors);
            eq(insides, r.insides);
            eq(cell(3, 65, 1), r.insideOf(4, 65, 1));
            eq(null, r.insideOf(2, 64, 0));
            eq(null, r.insideOf(9, 9, 9));
            // a registration that brings the inside cells to a house registered without them replaces them
            VillageLocks.register("w", UUID.randomUUID(), List.of(new GeneratedSettlement("village:1:2", "Brume", List.of(
                    new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, sale, doors, List.of())))));
            eq(List.of(), VillageLocks.settlements("w").get(0).buildings.get(0).insides);
            VillageLocks.register("w", UUID.randomUUID(), List.of(new GeneratedSettlement("village:1:2", "Brume", List.of(nb))));
            eq(insides, VillageLocks.settlements("w").get(0).buildings.get(0).insides);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
        // a file without the inside cells reads none
        dir = Files.createTempDirectory("village-locks");
        try {
            Files.writeString(dir.resolve(VillageLocks.FILE_NAME), "{\"version\": 1, \"settlements\": [{\"world\": \"w\", \"id\": \"village:1:2\", "
                    + "\"name\": \"Brume\", \"buildings\": [{\"prefab\": \"" + INN + "\", \"x\": 0, \"y\": 64, \"z\": 0, \"rotation\": \"None\", "
                    + "\"doors\": [{\"x\": 4, \"y\": 64, \"z\": 1}]}]}]}");
            VillageLocks.init(dir);
            eq(List.of(), VillageLocks.settlements("w").get(0).buildings.get(0).insides);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void reRegistrationWithDoorsKeepsOwnership() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 4, 0, 1, 4, 1, 1}, rotation));
            UUID world = UUID.randomUUID();
            GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(200, 3, 66, 0);
            VillageLocks.register("w", world, List.of(forSale("village:1:2", sale)));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            UUID u = UUID.randomUUID();
            eq(true, VillageLocks.markBought(b, u));
            List<GeneratedSettlement.Cell> doors = List.of(cell(4, 64, 1), cell(4, 65, 1));
            GeneratedSettlement withDoors = new GeneratedSettlement("village:1:2", "Brume",
                    List.of(new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, sale, doors, List.of())));
            VillageLocks.register("w", world, List.of(withDoors));
            VillageLocks.Building live = VillageLocks.settlements("w").get(0).buildings.get(0);
            check(VillageLocks.doorAt("w", 4, 64, 1) == live, "the doors are registered");
            eq(u, live.owner);
            eq(true, live.bought);
            VillageLocks.flush();
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 4, 0, 1, 4, 1, 1}, rotation));
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(doors, r.doors);
            eq(u, r.owner);
            eq(true, r.bought);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void doorBlockIds() {
        check(DoorLocks.isDoorBlock("Furniture_Village_Door"), "plain door");
        check(DoorLocks.isDoorBlock("*Furniture_Village_Door_State_Definitions_OpenDoorOut"), "door state");
        check(DoorLocks.isDoorBlock("*Furniture_Tavern_Door_State_Definitions_CloseDoorIn"), "tavern door state");
        check(!DoorLocks.isDoorBlock("*Furniture_Village_Trapdoor_State_Definitions_OpenDoorOut"), "trapdoor");
        check(!DoorLocks.isDoorBlock("Furniture_Village_Chest_Small"), "chest");
        check(!DoorLocks.isDoorBlock(null), "null");
    }

    private static DoorLocks.Refusal door(boolean setting, boolean unlocked, UUID owner, boolean bought, boolean forSale, boolean villager,
                                          boolean trusted, boolean room, UUID tenant, UUID player) {
        return DoorLocks.refusal(new DoorLocks.DoorCase(setting, unlocked, owner, bought, forSale, villager, trusted, room, tenant, false), player);
    }

    static void doorRuleMatrix() {
        UUID p = UUID.randomUUID();
        UUID o = UUID.randomUUID();
        eq(DoorLocks.Refusal.FOR_SALE, door(false, false, null, false, true, false, false, false, null, p));
        eq(DoorLocks.Refusal.NONE, door(true, false, null, false, true, false, false, false, null, p));
        eq(DoorLocks.Refusal.NONE, door(false, true, null, false, true, false, false, false, null, p));
        eq(DoorLocks.Refusal.NONE, door(false, false, p, true, true, false, false, false, null, p));
        eq(DoorLocks.Refusal.SOMEONE_ELSE, door(true, false, o, true, true, false, false, false, null, p));
        eq(DoorLocks.Refusal.NONE, door(false, false, null, true, false, false, false, false, null, p));
        eq(DoorLocks.Refusal.VILLAGER, door(false, false, null, false, false, true, false, false, null, p));
        eq(DoorLocks.Refusal.NONE, door(false, false, null, false, false, true, true, false, null, p));
        eq(DoorLocks.Refusal.SOMEONE_ELSE, door(false, false, o, false, false, true, true, false, null, p));
        eq(DoorLocks.Refusal.ROOM_FREE, door(false, false, null, false, false, false, false, true, null, p));
        eq(DoorLocks.Refusal.NONE, door(true, false, null, false, false, false, false, true, null, p));
        eq(DoorLocks.Refusal.NONE, door(false, false, null, false, false, false, false, true, p, p));
        eq(DoorLocks.Refusal.SOMEONE_ELSE, door(true, false, null, false, false, false, false, true, o, p));
        eq(DoorLocks.Refusal.NONE, door(false, false, o, false, false, false, false, true, p, p));
        eq(DoorLocks.Refusal.SOMEONE_ELSE, door(false, false, o, false, false, false, false, true, null, p));
        eq(DoorLocks.Refusal.NONE, door(false, false, p, false, false, false, false, true, null, p));
    }

    static void doorTextsInBothLanguages() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String lines = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String key : List.of("forSale", "villager", "villagerUnknown", "roomFree", "someoneElse", "someoneElseNamed")) {
                check(lines.contains("orbis_horizon.chat.village.door." + key + " = "), lang + " " + key);
            }
        }
    }

    static void deliveryIsAllOrNothing() {
        ResidentSpec.Order o = new ResidentSpec.Order("Wood_Oak_Trunk", 12);
        eq(VillageOwnerPage.Give.MISSING, VillageOwnerPage.give(VillagerTrust.Progress.NONE, 4, o, 11));
        eq(VillageOwnerPage.Give.DONE, VillageOwnerPage.give(VillagerTrust.Progress.NONE, 4, o, 12));
        eq(VillageOwnerPage.Give.TOMORROW, VillageOwnerPage.give(new VillagerTrust.Progress(1, 4, false), 4, o, 40));
        eq(VillageOwnerPage.Give.TRUSTED_NOW, VillageOwnerPage.give(new VillagerTrust.Progress(2, 3, false), 4, o, 12));
        eq(VillageOwnerPage.Give.ALREADY_TRUSTED, VillageOwnerPage.give(new VillagerTrust.Progress(3, 3, true), 4, o, 12));
        eq(VillageOwnerPage.Give.NO_ORDER, VillageOwnerPage.give(VillagerTrust.Progress.NONE, 4, null, 0));
    }

    static void ownerTextsInBothLanguages() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String lines = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String key : List.of("wanted", "progress", "give", "buyback", "close", "thanks", "trustGranted", "trusted", "missing", "tomorrow", "failed")) {
                check(lines.contains("orbis_horizon.chat.village.order." + key + " = "), lang + " " + key);
            }
        }
    }

    static void rentalOffer() {
        UUID p = UUID.randomUUID(), o = UUID.randomUUID();
        eq(RoomRental.Offer.RENT, RoomRental.offer(null, false, p));
        eq(RoomRental.Offer.ALREADY_HERE, RoomRental.offer(null, true, p));
        eq(RoomRental.Offer.OWNED_BY_OTHER, RoomRental.offer(o, false, p));
        eq(RoomRental.Offer.GIVE_BACK, RoomRental.offer(p, true, p));
    }

    static void rentalPricePaidInEssences() {
        eq(50, RoomRental.PRICE);
        eq(new HouseSale.Split(0, 50), HouseSale.split(RoomRental.PRICE, 60, 3));
        check(HouseSale.split(RoomRental.PRICE, 49, 2) == null, "not enough");
        eq(30, HouseSale.missing(RoomRental.PRICE, 20, 0));
    }

    static void placingInARoomIsRefused() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            VillageLocks.register("w", UUID.randomUUID(), List.of(inn("Brume", List.of(), List.of(
                    new GeneratedSettlement.Room(cell(0, 64, 0), cell(3, 67, 3), List.of(cell(4, 64, 1), cell(4, 65, 1)), cell(5, 66, 1), 1)))));
            check(VillageLocks.roomAt("w", 1, 65, 1) != null, "air of the room");
            check(VillageLocks.roomAt("w", 1, 70, 1) == null, "outside the room");
            eq("lock.village.room.place", BalloonLockSystems.roomPlaceKey());
            eq("lock.village.room.other", BalloonLockSystems.roomOtherKey());
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void roomTextsInBothLanguages() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            String lines = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String key : List.of("village.room.title", "village.room.body", "village.room.rent", "village.room.cancel",
                    "village.room.giveBack.title", "village.room.giveBack.body", "village.room.giveBack", "village.room.rented",
                    "village.room.givenBack", "village.room.alreadyHere", "village.room.ownedBy", "village.room.taken",
                    "lock.village.room.place", "lock.village.room.other", "lock.village.room.sign", "village.payment.failed")) {
                check(lines.contains("orbis_horizon.chat." + key + " = "), lang + " " + key);
            }
        }
        java.util.Map<String, String> other = java.util.Map.of(
                "en-US", "orbis_horizon.chat.lock.village.room.other = This room is let to someone else.",
                "fr-FR", "orbis_horizon.chat.lock.village.room.other = Cette chambre est louée à quelqu'un d'autre.");
        java.util.Map<String, String> body = java.util.Map.of(
                "en-US", "orbis_horizon.chat.village.room.body = For {essence} life essences, this room at the inn of {name} is yours for as long as you like. You may sleep here, keep your things in the chest and bring your own furniture, but what belongs to the inn stays as it is.",
                "fr-FR", "orbis_horizon.chat.village.room.body = Pour {essence} essences de vie, cette chambre de l'auberge de {name} est à vous aussi longtemps que vous le voudrez. Vous pouvez y dormir, ranger vos affaires dans le coffre et apporter vos propres meubles, mais ce qui appartient à l'auberge reste tel quel.");
        java.util.Map<String, String> back = java.util.Map.of(
                "en-US", "orbis_horizon.chat.village.room.giveBack.body = Give the room back to the inn? Nothing is refunded, and whatever you leave, in the chest or elsewhere, stays in the room.",
                "fr-FR", "orbis_horizon.chat.village.room.giveBack.body = Rendre la chambre à l'auberge ? Rien n'est remboursé, et ce que vous laissez, dans le coffre ou ailleurs, reste dans la chambre.");
        for (String lang : List.of("en-US", "fr-FR")) {
            List<String> lines = Files.readAllLines(Path.of("Server/Languages/" + lang + "/server.lang"));
            check(lines.contains(other.get(lang)), lang + " room other text");
            check(lines.contains(body.get(lang)), lang + " room body text");
            check(lines.contains(back.get(lang)), lang + " give back text");
            check(lines.contains(lang.equals("en-US") ? "orbis_horizon.chat.village.owner.buy.untrusted = I would rather sell my house to someone I know."
                    : "orbis_horizon.chat.village.owner.buy.untrusted = Je préfère vendre ma maison à quelqu'un que je connais."), lang + " untrusted text");
        }
    }

    static void rentedRoomHasNoResident() {
        java.util.function.Predicate<ResidentSpec.Point> inRoom = p -> p.x() < 10;
        ResidentSpec.Point in = new ResidentSpec.Point(5, 64, 5, 0f);
        ResidentSpec.Point out = new ResidentSpec.Point(50, 64, 5, 0f);
        ResidentSpec guests = new ResidentSpec("g", "guest", ResidentSpec.Kind.GUESTS, List.of(in, out), null, 1L, List.of());
        List<ResidentPlan.Wanted> kept = ResidentPlan.withoutRooms(guests, ResidentPlan.all(guests), inRoom);
        eq(1, kept.size());
        eq("g:1", kept.get(0).key());
        ResidentSpec patrons = new ResidentSpec("p", "patron", ResidentSpec.Kind.PATRONS, List.of(out, in, out), null, 1L, List.of());
        kept = ResidentPlan.withoutRooms(patrons, ResidentPlan.all(patrons), inRoom);
        eq(List.of("p:0", "p:2"), kept.stream().map(ResidentPlan.Wanted::key).toList());
        ResidentSpec animal = new ResidentSpec("a", "cow", ResidentSpec.Kind.ANIMAL, List.of(in), null, 1L, List.of());
        List<ResidentPlan.Wanted> all = ResidentPlan.all(animal);
        check(ResidentPlan.withoutRooms(animal, all, inRoom) == all, "animal list unchanged");
        List<ResidentPlan.Wanted> far = ResidentPlan.all(patrons).subList(0, 1);
        check(ResidentPlan.withoutRooms(patrons, far, inRoom) == far, "list unchanged without a rented place");
    }

    static void trustNeedsThreeDifferentDays() {
        VillagerTrust.Progress p = VillagerTrust.Progress.NONE;
        check(VillagerTrust.mayDeliver(p, 5), "first delivery allowed");
        p = VillagerTrust.next(p, 5);
        eq(1, p.count());
        eq(5L, p.lastDay());
        check(!p.trusted(), "not trusted after one");
        check(!VillagerTrust.mayDeliver(p, 5), "same day refused");
        check(VillagerTrust.mayDeliver(p, 6), "next day allowed");
        p = VillagerTrust.next(p, 6);
        check(!p.trusted(), "not trusted after two");
        p = VillagerTrust.next(p, 9);
        eq(3, p.count());
        check(p.trusted(), "trusted after three days");
        check(!VillagerTrust.mayDeliver(p, 10), "no delivery once trusted");
    }

    static void trustFileRoundTripAndMissingFile() throws Exception {
        Path dir = Files.createTempDirectory("villager-trust");
        try {
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            VillagerTrust.init(dir);
            eq(VillagerTrust.Progress.NONE, VillagerTrust.progress("w", "village:1:2:0:owner", a));
            check(!VillagerTrust.trusted("w", "village:1:2:0:owner", a), "missing file, not trusted");
            VillagerTrust.recordDelivery("w", "village:1:2:0:owner", a, 1);
            eq(1, VillagerTrust.recordDelivery("w", "village:1:2:0:owner", b, 1).count());
            eq(1, VillagerTrust.recordDelivery("w", "village:1:2:0:owner", a, 1).count());
            VillagerTrust.recordDelivery("w", "village:1:2:0:owner", a, 2);
            check(VillagerTrust.recordDelivery("w", "village:1:2:0:owner", a, 3).trusted(), "trusted in memory");
            VillagerTrust.flush();
            VillagerTrust.init(dir);
            check(VillagerTrust.trusted("w", "village:1:2:0:owner", a), "trusted after reload");
            eq(3, VillagerTrust.progress("w", "village:1:2:0:owner", a).count());
            eq(1, VillagerTrust.progress("w", "village:1:2:0:owner", b).count());
            check(!VillagerTrust.trusted("w", "village:1:2:0:owner", b), "other player not trusted");
            check(!VillagerTrust.trusted("other", "village:1:2:0:owner", a), "other world not trusted");

            String bad = "{ \"version\": 1, \"worlds\": { \"w\": { \"village:5:5:0:owner\": { \"" + a + "\": { \"count\": 2, \"lastDay\": 4, \"trusted\": false },"
                    + " \"not-a-uuid\": { \"count\": 1, \"lastDay\": 1, \"trusted\": false },"
                    + " \"" + b + "\": { \"count\": \"x\" } } } } }";
            Files.writeString(dir.resolve("villager-trust.json"), bad);
            VillagerTrust.init(dir);
            eq(2, VillagerTrust.progress("w", "village:5:5:0:owner", a).count());
            eq(VillagerTrust.Progress.NONE, VillagerTrust.progress("w", "village:5:5:0:owner", b));
        } finally {
            VillagerTrust.flush();
            deleteTree(dir);
        }
    }

    static void forgetClearsTheSettlement() throws Exception {
        Path dir = Files.createTempDirectory("villager-trust");
        try {
            UUID a = UUID.randomUUID();
            VillagerTrust.init(dir);
            VillagerTrust.recordDelivery("w", "village:1:2:0:owner", a, 1);
            VillagerTrust.recordDelivery("w", "village:9:9:0:owner", a, 1);
            VillagerTrust.forget("w", "village:1:2");
            eq(VillagerTrust.Progress.NONE, VillagerTrust.progress("w", "village:1:2:0:owner", a));
            eq(1, VillagerTrust.progress("w", "village:9:9:0:owner", a).count());
        } finally {
            VillagerTrust.flush();
            deleteTree(dir);
        }
    }

    static void orderOfDayIsStableAndVaried() {
        List<ResidentSpec.Order> orders = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++) orders.add(new ResidentSpec.Order("Item_" + i, i + 1));
        ResidentSpec spec = new ResidentSpec("s:0:owner", "Village_Owner", ResidentSpec.Kind.OWNER, List.of(), null, 7L, orders);
        eq(VillagerOrders.ofDay(spec, 12), VillagerOrders.ofDay(spec, 12));
        java.util.Set<ResidentSpec.Order> seen = new java.util.HashSet<>();
        for (long day = 0; day < 60; day++) {
            ResidentSpec.Order o = VillagerOrders.ofDay(spec, day);
            check(o != null && orders.contains(o), "order of day " + day + " comes from the list");
            seen.add(o);
        }
        check(seen.size() >= 5, "at least 5 different orders over 60 days, got " + seen.size());
        ResidentSpec none = new ResidentSpec("s:0:owner", "Village_Owner", ResidentSpec.Kind.OWNER, List.of(), null, 7L);
        check(VillagerOrders.ofDay(none, 3) == null, "no order without orders");
    }

    static void trustOpensTheVillagerHouse() {
        UUID p = UUID.randomUUID();
        ResidentSpec owner = new ResidentSpec("s:0:owner", "Village_Owner", ResidentSpec.Kind.OWNER,
                List.of(new ResidentSpec.Point(1, 64, 1, 0f), new ResidentSpec.Point(5, 65, 6, 0f)), null, 7L);
        check(!DoorLocks.trustedFor(null, place -> true), "no declared owner, no trust");
        check(DoorLocks.trustedFor(owner, place -> place.equals(owner.placeId())), "trust in the owner's place opens");
        check(!DoorLocks.trustedFor(owner, place -> false), "no trust, no key");
        eq(DoorLocks.Refusal.NONE, door(false, false, null, false, false, true, DoorLocks.trustedFor(owner, place -> true), false, null, p));
        eq(DoorLocks.Refusal.VILLAGER, door(false, false, null, false, false, true, DoorLocks.trustedFor(null, place -> true), false, null, p));
        ResidentSpec animal = new ResidentSpec("s:1:animal", "Cow", ResidentSpec.Kind.ANIMAL, List.of(new ResidentSpec.Point(5, 65, 6, 0f)), null, 1L);
        eq(owner, VillageResidents.ownerSpecIn(List.of(animal, owner), 5, 65, 6, place -> false));
        check(VillageResidents.ownerSpecIn(List.of(animal, owner), 5, 65, 6, place -> true) == null, "departed owner has no spec");
        check(VillageResidents.ownerSpecIn(List.of(animal, owner), 1, 64, 1, place -> false) == null, "first point is not the sign cell");
        check(VillageResidents.ownerSpecAt("nowhere", 5, 65, 6) == null, "unknown world has no spec");
    }

    private static void deleteTree(Path dir) throws Exception {
        if (!Files.exists(dir)) {
            return;
        }
        try (var w = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) w.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(p);
            }
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static void eq(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    static void itemLabelFallsBackToTheId() {
        eq("Food_Bread", ItemNames.label("en-US", "Food_Bread"));
        eq("Food_Bread", ItemNames.label(null, "Food_Bread"));
    }

    private static String textParam(Message m, String name) {
        var p = m.getFormattedMessage().params == null ? null : m.getFormattedMessage().params.get(name);
        return p instanceof com.hypixel.hytale.protocol.StringParamValue s ? s.value : null;
    }

    static void orderMessagesCarryTheItemAsText() {
        Message wanted = VillageOwnerPage.wanted("fr-FR", 5, "Food_Bread");
        eq("Food_Bread", textParam(wanted, "item"));
        check(wanted.getFormattedMessage().messageParams == null || !wanted.getFormattedMessage().messageParams.containsKey("item"), "no nested message");
        Message missing = VillageOwnerPage.missing("fr-FR", 2, "Food_Bread");
        eq("Food_Bread", textParam(missing, "item"));
    }

    static void buybackNeedsTrust() {
        check(HouseSale.buybackOffered(HouseSale.State.OPEN, true), "open and trusted");
        check(!HouseSale.buybackOffered(HouseSale.State.OPEN, false), "open, not trusted");
        check(!HouseSale.buybackOffered(HouseSale.State.FREE, true), "free");
        check(!HouseSale.buybackOffered(HouseSale.State.BOUGHT, true), "bought");
    }

    static void tenantChangesTheirRoom() {
        UUID t = UUID.randomUUID(), o = UUID.randomUUID();
        eq(RoomRental.Change.ALLOWED, RoomRental.change(t, t, true));
        eq(RoomRental.Change.ALLOWED, RoomRental.change(t, t, false));
        eq(RoomRental.Change.TENANT, RoomRental.change(t, o, true));
        eq(RoomRental.Change.TENANT, RoomRental.change(t, o, false));
        eq(RoomRental.Change.TENANT, RoomRental.change(t, null, true));
        eq(RoomRental.Change.TENANT, RoomRental.change(t, null, false));
        eq(RoomRental.Change.INN, RoomRental.change(null, o, true));
        eq(RoomRental.Change.INN, RoomRental.change(null, null, true));
        eq(RoomRental.Change.ALLOWED, RoomRental.change(null, o, false));
        eq(RoomRental.Change.ALLOWED, RoomRental.change(null, null, false));
    }
}
