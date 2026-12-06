package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Lock of the buildings of generated settlements: cells of a prefab, spatial index, rule, file, setting, texts. */
final class VillageLockTests {
    private VillageLockTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        T[] tests = {VillageLockTests::markersOutFillersAndFluidsIn, VillageLockTests::rotationsFollowThePaste, VillageLockTests::mirroredPrefabIsTheMirrorImage,
                VillageLockTests::indexFindsCellsAcrossAColumnBorder, VillageLockTests::ruleCombinesSettingUnlockAndOwner,
                VillageLockTests::registeredBuildingIsLockedForOthers, VillageLockTests::fileKeepsUnlockAndOwners, VillageLockTests::malformedRecordIsSkipped,
                VillageLockTests::otherWorldIdentityIsDropped, VillageLockTests::settingDefaultsOff, VillageLockTests::containersAndDoorsLockedAgainstBreakOnly,
                VillageLockTests::textsInBothLanguages, VillageLockTests::namedAndNearest,
                VillageLockTests::boughtBuildingIsEditable, VillageLockTests::fileKeepsSaleAndBought, VillageLockTests::fileWithoutSaleFields,
                VillageLockTests::saleAtFindsTheSignCell, VillageLockTests::saleAtSeesThroughOverlappingBoxes, VillageLockTests::markBoughtMarksTheLiveBuilding,
                VillageLockTests::houseSaleStates, VillageLockTests::housePriceChoice, VillageLockTests::houseSaleTexts, VillageLockTests::forSaleSignOpensTheSale, VillageLockTests::saleResidentRoundTrip,
                VillageLockTests::buybackPriceIsDouble, VillageLockTests::buybackStates, VillageLockTests::buybackTexts,
                VillageLockTests::placeRoundTrip, VillageLockTests::fileWithoutPlace, VillageLockTests::placesAndStationOwner,
                VillageLockTests::forgottenSettlementLeavesThePlaces};
        String[] names = {"markersOutFillersAndFluidsIn", "rotationsFollowThePaste", "mirroredPrefabIsTheMirrorImage", "indexFindsCellsAcrossAColumnBorder",
                "ruleCombinesSettingUnlockAndOwner", "registeredBuildingIsLockedForOthers", "fileKeepsUnlockAndOwners", "malformedRecordIsSkipped", "otherWorldIdentityIsDropped",
                "settingDefaultsOff", "containersAndDoorsLockedAgainstBreakOnly", "textsInBothLanguages", "namedAndNearest",
                "boughtBuildingIsEditable", "fileKeepsSaleAndBought", "fileWithoutSaleFields", "saleAtFindsTheSignCell", "saleAtSeesThroughOverlappingBoxes", "markBoughtMarksTheLiveBuilding",
                "houseSaleStates", "housePriceChoice", "houseSaleTexts", "forSaleSignOpensTheSale", "saleResidentRoundTrip",
                "buybackPriceIsDouble", "buybackStates", "buybackTexts",
                "placeRoundTrip", "fileWithoutPlace", "placesAndStationOwner", "forgottenSettlementLeavesThePlaces"};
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

    // ---- a prefab read from the JSON, as the game's paste reads it with no rotation ----

    private static final String VILLAGE = "worldgen/Server/Prefabs/Village/";

    private record Prefab(List<PastePlan.Raw> raw, Map<Integer, String> names) {
        int[] locked() {
            return VillageLockCells.lockedCells(raw, id -> Deployables.VILLAGE_MARKERS.contains(names.get(id)));
        }
    }

    private static Prefab prefab(String file) throws Exception {
        BsonDocument doc = BsonDocument.parse(Files.readString(Path.of(VILLAGE + file)));
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        Map<String, Integer> ids = new HashMap<>();
        Map<Integer, String> names = new HashMap<>();
        ids.put("Empty", 0);
        names.put(0, "Empty");
        Map<Long, int[]> cells = new HashMap<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            String name = b.getString("name").getValue();
            int id = ids.computeIfAbsent(name, k -> {
                names.put(ids.size(), k);
                return ids.size();
            });
            int x = b.getNumber("x").intValue() - ax, y = b.getNumber("y").intValue() - ay, z = b.getNumber("z").intValue() - az;
            cells.computeIfAbsent(key(x, y, z), k -> new int[] {x, y, z, 0, 0})[3] = id;
        }
        if (doc.containsKey("fluids")) {
            for (BsonValue v : doc.getArray("fluids")) {
                BsonDocument f = v.asDocument();
                if ("Empty".equals(f.getString("name").getValue())) {
                    continue;
                }
                int x = f.getNumber("x").intValue() - ax, y = f.getNumber("y").intValue() - ay, z = f.getNumber("z").intValue() - az;
                cells.computeIfAbsent(key(x, y, z), k -> new int[] {x, y, z, 0, 0})[4] = 1;
            }
        }
        List<PastePlan.Raw> raw = new ArrayList<>();
        for (int[] c : cells.values()) {
            raw.add(new PastePlan.Raw(c[0], c[1], c[2], c[3], 0, 0, 0, c[4], c[4] == 0 ? 0 : 8, null));
        }
        return new Prefab(raw, names);
    }

    private static long key(int x, int y, int z) {
        return (((long) x & 0xfffff) << 40) | (((long) y & 0xfffff) << 20) | ((long) z & 0xfffff);
    }

    private static Set<Long> set(int[] packed) {
        Set<Long> out = new HashSet<>();
        for (int i = 0; i < packed.length; i += 3) {
            out.add(key(packed[i], packed[i + 1], packed[i + 2]));
        }
        return out;
    }

    // ---- tests ----

    static void markersOutFillersAndFluidsIn() {
        int marker = 7;
        List<PastePlan.Raw> raw = List.of(
                new PastePlan.Raw(0, 0, 0, 1, 0, 0, 0, 0, 0, null),       // a wall
                new PastePlan.Raw(1, 0, 0, 2, 0, 0, 0, 0, 0, null),       // a bed, origin cell
                new PastePlan.Raw(1, 0, 1, 2, 0, 33, 0, 0, 0, null),      // the bed, filler cell
                new PastePlan.Raw(2, 0, 0, marker, 0, 0, 0, 0, 0, null),  // a village marker, erased after the paste
                new PastePlan.Raw(3, 0, 0, 0, 0, 0, 0, 0, 0, null),       // empty
                new PastePlan.Raw(4, 0, 0, 0, 0, 0, 0, 5, 8, null));      // water of the fountain
        Set<Long> got = set(VillageLockCells.lockedCells(raw, id -> id == marker));
        eq(Set.of(key(0, 0, 0), key(1, 0, 0), key(1, 0, 1), key(4, 0, 0)), got);
    }

    static void rotationsFollowThePaste() throws Exception {
        int[] cells = prefab("Bakery/Bakery_001.prefab.json").locked();
        check(cells.length > 300, "the bakery has cells");
        for (Rotation r : Rotation.values()) {
            VillageLockCells turned = VillageLockCells.of(cells, r);
            PrefabRotation pr = PrefabRotation.fromRotation(r);
            eq(cells.length / 3, turned.count());
            for (int i = 0; i < cells.length; i += 3) {
                int x = cells[i], y = cells[i + 1], z = cells[i + 2];
                check(turned.contains(pr.getX(x, z), y, pr.getZ(x, z)), "cell turned like the paste " + r);
                // the extension places the markers of a building with Rotation.rotateYaw: the same turn
                Vector3i w = r.rotateYaw(new Vector3i(x, y, z), new Vector3i());
                check(turned.contains(w.x, w.y, w.z), "cell turned like Rotation.rotateYaw " + r);
            }
            if (r != Rotation.None) {
                // a cell of the prefab that the turn moves elsewhere is not locked where it was, unless another cell lands there
                int locked = 0;
                for (int i = 0; i < cells.length; i += 3) {
                    if (turned.contains(cells[i], cells[i + 1], cells[i + 2])) {
                        locked++;
                    }
                }
                check(locked < cells.length / 3, "the turn moves the building " + r);
            }
        }
    }

    static void mirroredPrefabIsTheMirrorImage() throws Exception {
        for (String type : List.of("Bakery", "House_Small", "Inn")) {
            Set<Long> source = set(prefab(type + "/" + type + "_001.prefab.json").locked());
            Set<Long> mirrored = set(prefab(type + "/" + type + "_002.prefab.json").locked());
            Set<Long> acrossX = new HashSet<>();
            Set<Long> acrossZ = new HashSet<>();
            int[] packed = prefab(type + "/" + type + "_001.prefab.json").locked();
            for (int i = 0; i < packed.length; i += 3) {
                acrossX.add(key(-packed[i], packed[i + 1], packed[i + 2]));
                acrossZ.add(key(packed[i], packed[i + 1], -packed[i + 2]));
            }
            eq(source.size(), mirrored.size());
            check(mirrored.equals(acrossX) || mirrored.equals(acrossZ), type + "_002 locks the mirror image of " + type + "_001");
        }
    }

    private static VillageLocks.Settlement settlement(String name) {
        return new VillageLocks.Settlement("w", "village:0:0", null, name, false);
    }

    static void indexFindsCellsAcrossAColumnBorder() {
        // a 4 x 3 x 4 box of cells without its middle: walls and floor, with an empty inside
        List<Integer> packed = new ArrayList<>();
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 4; z++) {
                    boolean inside = x > 0 && x < 3 && z > 0 && z < 3 && y > 0;
                    if (!inside) {
                        packed.add(x);
                        packed.add(y);
                        packed.add(z);
                    }
                }
            }
        }
        int[] cells = packed.stream().mapToInt(Integer::intValue).toArray();
        VillageLockCells c = VillageLockCells.of(cells, Rotation.None);
        // origin x 30: the building spans x 30 to 33, across the column border at x 32; z -2 to 1 across z 0
        VillageLocks.Building b = new VillageLocks.Building(settlement("Brume"), "p", 30, 64, -2, Rotation.None, null);
        VillageLocks.Index index = VillageLocks.Index.build(List.of(new VillageLocks.Index.Item(b, c)));
        check(index.at(30, 64, -2) == b, "corner cell");
        check(index.at(31, 64, -1) == b, "floor west of the border");
        check(index.at(32, 64, 0) == b, "floor east of the border");
        check(index.at(33, 66, 1) == b, "top corner across both borders");
        check(index.at(31, 65, -1) == null, "interior air is not a locked cell");
        check(index.around(31, 65, -1) == b, "interior air is inside the building");
        check(index.at(34, 64, 0) == null, "just past the wall");
        check(index.at(32, 67, 0) == null, "above the building");
        check(index.at(32, 63, 0) == null, "under the building");
        check(index.around(29, 65, 0) == null, "outside the box");
        check(VillageLocks.Index.build(List.of()).at(0, 0, 0) == null, "empty index");
        // turned a quarter: the same cells, at the turned places
        VillageLockCells q = VillageLockCells.of(cells, Rotation.Ninety);
        VillageLocks.Building bq = new VillageLocks.Building(settlement("Brume"), "p", 100, 64, 100, Rotation.Ninety, null);
        VillageLocks.Index iq = VillageLocks.Index.build(List.of(new VillageLocks.Index.Item(bq, q)));
        PrefabRotation pr = PrefabRotation.ROTATION_90;
        for (int i = 0; i < cells.length; i += 3) {
            check(iq.at(100 + pr.getX(cells[i], cells[i + 2]), 64 + cells[i + 1], 100 + pr.getZ(cells[i], cells[i + 2])) == bq, "turned cell");
        }
    }

    static void ruleCombinesSettingUnlockAndOwner() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        eq(false, VillageLocks.editableFor(false, false, false, false, null, other));
        eq(false, VillageLocks.editableFor(false, false, false, false, null, null));
        eq(true, VillageLocks.editableFor(true, false, false, false, null, other));
        eq(true, VillageLocks.editableFor(false, true, false, false, null, other));
        eq(true, VillageLocks.editableFor(false, false, false, false, owner, owner));
        eq(false, VillageLocks.editableFor(false, false, false, false, owner, other));
        eq(false, VillageLocks.editableFor(false, false, false, false, owner, null));
        // an owned building stays the owner's only, whatever the setting and the unlock
        eq(false, VillageLocks.editableFor(false, true, false, false, owner, other));
        eq(false, VillageLocks.editableFor(true, false, false, false, owner, other));
        eq(false, VillageLocks.editableFor(true, true, false, false, owner, other));
        eq(false, VillageLocks.editableFor(true, true, false, false, owner, null));
        eq(true, VillageLocks.editableFor(true, true, false, false, owner, owner));
    }

    /** One cell at the origin of each building, whatever the prefab. */
    private static final VillageLocks.CellSource ONE_CELL = (prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 1, 0, 0}, rotation);

    private static GeneratedSettlement village(String id, String name, int x) {
        return new GeneratedSettlement(id, name, List.of(new GeneratedSettlement.Building("Village/Inn/Inn_001.prefab.json", x, 70, 5, Rotation.None),
                new GeneratedSettlement.Building("Village/Station/Station_001.prefab.json", x + 40, 70, 5, Rotation.None)));
    }

    static void registeredBuildingIsLockedForOthers() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        Path settings = Files.createTempDirectory("village-settings");
        try {
            TransitSettings.load(settings);
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(village("village:1:2", "Brume", 10)));
            UUID p = UUID.randomUUID();
            UUID q = UUID.randomUUID();
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, p) != null, "wall cell locked");
            check(VillageLocks.lockingBuilding("w", 11, 70, 5, p) != null, "second cell locked");
            check(VillageLocks.lockingBuilding("w", 12, 70, 5, p) == null, "next to the building");
            check(VillageLocks.lockingBuilding("other", 10, 70, 5, p) == null, "another world");
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, null) != null, "an action without a player");
            // the owner may edit, others may not
            VillageLocks.Building b = VillageLocks.buildingAround("w", 10, 70, 5);
            check(b != null && "Brume".equals(b.settlement.name), "building around");
            VillageLocks.setOwner(b, p);
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, p) == null, "the owner edits");
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, q) != null, "others do not");
            check(VillageLocks.lockingBuilding("w", 50, 70, 5, p) != null, "the owner of one building does not own the others");
            // the unlock of the settlement opens its buildings without an owner, never the owned one
            VillageLocks.Settlement s = VillageLocks.named("w", "brume");
            VillageLocks.setUnlocked(s, true);
            check(VillageLocks.lockingBuilding("w", 50, 70, 5, q) == null, "unlocked settlement, building without owner");
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, q) != null, "unlocked settlement, owned building stays the owner's");
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, p) == null, "the owner still edits");
            VillageLocks.setUnlocked(s, false);
            check(VillageLocks.lockingBuilding("w", 50, 70, 5, q) != null, "locked again");
            // the server setting opens every building without an owner, never an owned one
            TransitSettings.setGeneratedVillagesEditable(true);
            check(VillageLocks.lockingBuilding("w", 50, 70, 5, q) == null, "setting on, building without owner");
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, q) != null, "setting on, owned building stays the owner's");
            TransitSettings.setGeneratedVillagesEditable(false);
            check(VillageLocks.lockingBuilding("w", 50, 70, 5, q) != null, "setting off");
            // without an owner, the building follows the settlement again
            VillageLocks.setOwner(b, null);
            VillageLocks.setUnlocked(s, true);
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, q) == null, "owner cleared, unlocked settlement");
            VillageLocks.setUnlocked(s, false);
            // forgotten settlement: nothing locked
            VillageLocks.forget("w", "village:1:2");
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, q) == null, "forgotten");
        } finally {
            TransitSettings.load(settings);
            VillageLocks.init(dir);
            deleteTree(dir);
            deleteTree(settings);
        }
    }

    static void malformedRecordIsSkipped() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            VillageLocks.register("w", UUID.randomUUID(), List.of(village("village:1:2", "Brume", 10), village("village:3:4", "Lune", 40)));
            VillageLocks.flush();
            Path f = dir.resolve(VillageLocks.FILE_NAME);
            String text = Files.readString(f);
            check(text.contains("\"None\""), "a rotation to corrupt");
            Files.writeString(f, text.replaceFirst("\"None\"", "\"Bogus\""));
            VillageLocks.init(dir);
            eq(1, VillageLocks.settlements("w").size());
            check(Files.exists(dir.resolve(VillageLocks.FILE_NAME + ".bad")), "a copy of the file is kept");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void fileKeepsUnlockAndOwners() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(village("village:1:2", "Brume", 10), new GeneratedSettlement("cabin:4:4", null,
                    List.of(new GeneratedSettlement.Building("Village/House_Small/House_Small_002.prefab.json", 300, 72, 300, Rotation.OneEighty)))));
            VillageLocks.setOwner(VillageLocks.buildingAround("w", 10, 70, 5), owner);
            VillageLocks.setUnlocked(VillageLocks.named("w", "Brume"), true);
            VillageLocks.flush();
            check(Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains(owner.toString()), "owner saved");
            VillageLocks.init(dir);
            List<VillageLocks.Settlement> all = VillageLocks.settlements("w");
            eq(2, all.size());
            VillageLocks.Settlement s = VillageLocks.named("w", "BRUME");
            eq(true, s.unlocked);
            eq(owner, s.buildings.get(0).owner);
            eq(world, s.worldUuid);
            VillageLocks.Settlement cabin = all.get(1);
            eq(true, VillageLocks.isCabin(cabin));
            eq(Rotation.OneEighty, cabin.buildings.get(0).rotation);
            // registered again unchanged: unlock and owner stay, nothing rewritten
            long before = Files.getLastModifiedTime(dir.resolve(VillageLocks.FILE_NAME)).toMillis();
            VillageLocks.register("w", world, List.of(village("village:1:2", "Brume", 10)));
            eq(owner, VillageLocks.named("w", "Brume").buildings.get(0).owner);
            eq(true, VillageLocks.named("w", "Brume").unlocked);
            eq(before, Files.getLastModifiedTime(dir.resolve(VillageLocks.FILE_NAME)).toMillis());
            // a building that moved loses its owner, the settlement keeps its unlock
            VillageLocks.register("w", world, List.of(village("village:1:2", "Brume", 11)));
            eq(null, VillageLocks.named("w", "Brume").buildings.get(0).owner);
            eq(true, VillageLocks.named("w", "Brume").unlocked);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void otherWorldIdentityIsDropped() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID first = UUID.randomUUID();
            VillageLocks.register("w", first, List.of(village("village:1:2", "Brume", 10)));
            VillageLocks.prepareWorld("w", first);
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, null) != null, "same world keeps its lock");
            VillageLocks.prepareWorld("w", UUID.randomUUID());
            check(VillageLocks.lockingBuilding("w", 10, 70, 5, null) == null, "a world made again under the same name has no lock");
            eq(0, VillageLocks.settlements("w").size());
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void settingDefaultsOff() throws Exception {
        Path dir = Files.createTempDirectory("village-settings");
        try {
            TransitSettings.load(dir);
            eq(false, TransitSettings.generatedVillagesEditable());
            Files.writeString(dir.resolve("transit-settings.json"), "{\"generatedStationsEditable\": true}");
            TransitSettings.load(dir);
            eq(false, TransitSettings.generatedVillagesEditable());
            Files.writeString(dir.resolve("transit-settings.json"), "{\"generatedVillagesEditable\": true}");
            TransitSettings.load(dir);
            eq(true, TransitSettings.generatedVillagesEditable());
            eq(false, TransitSettings.generatedStationsEditable());
            TransitSettings.setGeneratedVillagesEditable(false);
            TransitSettings.load(dir);
            eq(false, TransitSettings.generatedVillagesEditable());
            check(Files.readString(dir.resolve("transit-settings.json")).contains("generatedVillagesEditable"), "setting saved");
            check(ConfigPage.BUILT_IN_KEYS.contains(ConfigPage.VILLAGES_EDITABLE), "configuration row");
        } finally {
            TransitSettings.load(Files.createTempDirectory("village-settings-reset"));
            deleteTree(dir);
        }
    }

    static void containersAndDoorsLockedAgainstBreakOnly() throws Exception {
        Prefab bakery = prefab("Bakery/Bakery_001.prefab.json");
        Set<Long> locked = set(bakery.locked());
        int doors = 0, chests = 0;
        for (PastePlan.Raw r : bakery.raw()) {
            String name = bakery.names().get(r.block());
            if (name.contains("Door") || name.contains("Chest")) {
                check(locked.contains(key(r.x(), r.y(), r.z())), name + " locked against breaking");
                if (name.contains("Door")) doors++; else chests++;
            }
        }
        check(doors > 0 && chests > 0, "the bakery has doors and chests");
        // the break lock listens to breaking, break damage and placing only: using a block and talking to an NPC go through other events
        // that it never cancels (doors have their own system, DoorLockSystem)
        String systems = Files.readString(Path.of("plugin/src/main/java/com/keepkoolz/orbishorizon/BalloonLockSystems.java"));
        for (String other : List.of("UseBlockEvent", "UseEntityEvent", "InteractivelyPickupItemEvent", "DropItemEvent")) {
            check(!systems.contains(other), "the lock leaves " + other + " alone");
        }
        check(systems.contains("extends EntityEventSystem<EntityStore, BreakBlockEvent>")
                && systems.contains("extends EntityEventSystem<EntityStore, DamageBlockEvent>")
                && systems.contains("extends EntityEventSystem<EntityStore, PlaceBlockEvent>"), "break, damage and place systems");
        try (var files = Files.list(Path.of("plugin/src/main/java/com/keepkoolz/orbishorizon"))) {
            for (Path f : (Iterable<Path>) files::iterator) {
                String name = f.getFileName().toString();
                if (!name.endsWith(".java") || name.equals("VillageLocks.java") || name.equals("VillageCommand.java") || name.equals("BalloonLockSystems.java")) {
                    continue;
                }
                check(!Files.readString(f).contains("VillageLocks.lockingBuilding"), name + " must not test the village lock");
            }
        }
    }

    static void textsInBothLanguages() throws Exception {
        VillageLocks.Settlement lone = new VillageLocks.Settlement("w", "cabin:0:0", null, null, false);
        VillageLocks.Building witch = new VillageLocks.Building(lone, "Village/Witch/Witch_002.prefab.json", 0, 64, 0, Rotation.None, null);
        VillageLocks.Building cabin = new VillageLocks.Building(lone, "Village/Cabin/Cabin_001.prefab.json", 0, 64, 0, Rotation.None, null);
        check("lock.witch.break".equals(BalloonLockSystems.cabinKey(witch, false)) && "lock.witch.place".equals(BalloonLockSystems.cabinKey(witch, true)), "witch house lock keys");
        check("lock.cabin.break".equals(BalloonLockSystems.cabinKey(cabin, false)) && "lock.cabin.place".equals(BalloonLockSystems.cabinKey(cabin, true)), "cabin lock keys");
        List<String> keys = new ArrayList<>(List.of("ui.config.generatedVillagesEditable",
                "chat.lock.village.break", "chat.lock.village.place", "chat.lock.cabin.break", "chat.lock.cabin.place", "chat.lock.witch.break", "chat.lock.witch.place",
                "commands.village.desc", "commands.village.owner.desc", "commands.village.owner.set.desc", "commands.village.owner.set.player",
                "commands.village.owner.clear.desc"));
        for (String verb : List.of("list", "unlock", "lock")) {
            keys.add("commands.village." + verb + ".desc");
        }
        keys.add("commands.village.unlock.name");
        keys.add("commands.village.lock.name");
        String command = Files.readString(Path.of("plugin/src/main/java/com/keepkoolz/orbishorizon/VillageCommand.java"));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"(village\\.cmd\\.[A-Za-z]+)\"").matcher(command);
        while (m.find()) {
            keys.add("chat." + m.group(1));
        }
        check(keys.size() > 25, "keys found in the command");
        for (String lang : List.of("en-US", "fr-FR")) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String k : keys) {
                check(text.contains("orbis_horizon." + k + " = "), lang + " has " + k);
            }
        }
    }

    static void namedAndNearest() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(village("village:1:2", "Pont de Brume", 10), new GeneratedSettlement("cabin:4:4", null,
                    List.of(new GeneratedSettlement.Building("Village/House_Small/House_Small_001.prefab.json", 300, 72, 300, Rotation.None)))));
            check(VillageLocks.named("w", "pont_de_brume") != null, "underscores for spaces");
            check(VillageLocks.named("w", "PONT DE BRUME") != null, "without case");
            check(VillageLocks.named("w", "Brume") == null, "whole name only");
            VillageLocks.Settlement cabin = VillageLocks.nearest("w", 310, 290, VillageLocks.NEAREST_RADIUS);
            check(cabin != null && cabin.name == null, "nearest finds the cabin");
            check(VillageLocks.nearest("w", 500, 500, VillageLocks.NEAREST_RADIUS) == null, "nothing nearby");
            eq("Pont de Brume", VillageLocks.nearest("w", 20, 20, VillageLocks.NEAREST_RADIUS).name);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    private static GeneratedSettlement forSale(String id, String name, GeneratedSettlement.Sale sale) {
        return new GeneratedSettlement(id, name, List.of(new GeneratedSettlement.Building("Village/House_Small/House_Small_001.prefab.json", 0, 64, 0,
                Rotation.None, sale)));
    }

    static void boughtBuildingIsEditable() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        eq(true, VillageLocks.editableFor(false, false, true, false, null, other));
        eq(true, VillageLocks.editableFor(false, false, true, false, null, null));
        eq(false, VillageLocks.editableFor(false, false, true, false, owner, other));
    }

    static void fileKeepsSaleAndBought() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(200, 3, 66, -4);
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", sale)));
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(sale, b.sale);
            eq(false, b.bought);
            UUID q = UUID.randomUUID();
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, q) != null, "for sale and not bought: locked");
            UUID buyer = UUID.randomUUID();
            eq(true, VillageLocks.markBought(b, buyer));
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, buyer) == null, "bought: open to the buyer");
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, q) != null, "bought: closed to another");
            eq(false, VillageLocks.markBought(b, buyer));
            VillageLocks.flush();
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(sale, r.sale);
            eq(true, r.bought);
            // registered again at the same place: bought stays
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", sale)));
            eq(true, VillageLocks.settlements("w").get(0).buildings.get(0).bought);
            eq(false, VillageLocks.markBought(VillageLocks.settlements("w").get(0).buildings.get(0), buyer));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void saleResidentRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            GeneratedSettlement.Sale resident = new GeneratedSettlement.Sale(200, 1, 2, 3, true);
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", resident)));
            VillageLocks.flush();
            VillageLocks.init(dir);
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(true, b.sale.resident());
            eq(resident, b.sale);
            // a four-field sale is not a resident one, and nothing is written for it
            eq(false, new GeneratedSettlement.Sale(200, 1, 2, 3).resident());
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", new GeneratedSettlement.Sale(200, 1, 2, 3))));
            VillageLocks.flush();
            check(!Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("resident"), "no resident field for a house for sale");
            VillageLocks.init(dir);
            eq(false, VillageLocks.settlements("w").get(0).buildings.get(0).sale.resident());
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    private static final GeneratedSettlement.Place VILLAGE_PLACE =
            new GeneratedSettlement.Place("village", 100, 70, 200, 88, new GeneratedSettlement.Origin(90, 70, 190));
    private static final GeneratedSettlement.Place HAMLET_PLACE = new GeneratedSettlement.Place("hamlet", 300, 68, 400, 40, null);

    private static GeneratedSettlement withPlace(String id, String name, GeneratedSettlement.Place place) {
        return new GeneratedSettlement(id, name, village(id, name, 0).buildings(), place);
    }

    static void placeRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(withPlace("village:1:2", "Brume", VILLAGE_PLACE)));
            VillageLocks.flush();
            VillageLocks.init(dir);
            eq(VILLAGE_PLACE, VillageLocks.byId("w", "village:1:2").place);
            VillageLocks.register("w", world, List.of(withPlace("hamlet:3:4", "Cendre", HAMLET_PLACE)));
            VillageLocks.flush();
            VillageLocks.init(dir);
            eq(HAMLET_PLACE, VillageLocks.byId("w", "hamlet:3:4").place);
            eq(null, VillageLocks.byId("w", "hamlet:3:4").place.station());
            // a file with a hamlet only has no station key at all
            VillageLocks.forget("w", "village:1:2");
            VillageLocks.flush();
            check(!Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("\"station\""), "no station key for a hamlet");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void fileWithoutPlace() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(withPlace("village:1:2", "Brume", null)));
            VillageLocks.flush();
            check(!Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("\"place\""), "no place key written");
            VillageLocks.init(dir);
            eq(null, VillageLocks.byId("w", "village:1:2").place);
            VillageLocks.register("w", world, List.of(withPlace("village:1:2", "Brume", VILLAGE_PLACE)));
            VillageLocks.flush();
            check(Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("\"radius\""), "place written");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void placesAndStationOwner() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(withPlace("village:1:2", "Brume", VILLAGE_PLACE), withPlace("hamlet:3:4", "Cendre", HAMLET_PLACE),
                    withPlace("cabin:5:6", null, null), withPlace("village:7:8", "Sans lieu", null), withPlace("village:9:9", null, VILLAGE_PLACE)));
            eq(2, VillageLocks.places("w").size());
            eq("village:1:2", VillageLocks.ownerOfStation("w", 90, 70, 190).id);
            eq(null, VillageLocks.ownerOfStation("w", 0, 0, 0));
            eq("village:1:2", VillageLocks.placeAt("w", 100, 200).id);
            eq("hamlet:3:4", VillageLocks.placeAt("w", 300, 400).id);
            eq(null, VillageLocks.placeAt("w", 1, 1));
            eq(0, VillageLocks.places("other").size());
            // the snapshot follows a reload too
            VillageLocks.flush();
            VillageLocks.init(dir);
            eq(2, VillageLocks.places("w").size());
            eq("village:1:2", VillageLocks.ownerOfStation("w", 90, 70, 190).id);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void forgottenSettlementLeavesThePlaces() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            VillageLocks.register("w", UUID.randomUUID(), List.of(withPlace("village:1:2", "Brume", VILLAGE_PLACE), withPlace("hamlet:3:4", "Cendre", HAMLET_PLACE)));
            eq(2, VillageLocks.places("w").size());
            VillageLocks.forget("w", "village:1:2");
            eq(1, VillageLocks.places("w").size());
            eq("hamlet:3:4", VillageLocks.places("w").get(0).id);
            eq(null, VillageLocks.ownerOfStation("w", 90, 70, 190));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void fileWithoutSaleFields() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", null)));
            VillageLocks.flush();
            check(!Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("sale"), "no sale field written");
            check(!Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("bought"), "no bought field written");
            VillageLocks.init(dir);
            VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(null, b.sale);
            eq(false, b.bought);
            // the same settlement registered with a sale: a change, written to the file
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", new GeneratedSettlement.Sale(500, 1, 65, 2))));
            VillageLocks.flush();
            check(Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("\"price\""), "sale written");
            eq(500, VillageLocks.settlements("w").get(0).buildings.get(0).sale.price());
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void saleAtFindsTheSignCell() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 4, 3, -5}, rotation));
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:2", "Brume", new GeneratedSettlement.Sale(200, 3, 66, -4))));
            VillageLocks.Building b = VillageLocks.saleAt("w", 3, 66, -4);
            check(b != null && b.sale.price() == 200, "the sign cell finds the building");
            check(VillageLocks.saleAt("w", 3, 66, -3) == null, "a neighbouring cell of the same building");
            check(VillageLocks.saleAt("other", 3, 66, -4) == null, "another world");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void saleAtSeesThroughOverlappingBoxes() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 4, 3, -5}, rotation));
            GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(500, 3, 66, -4);
            String prefab = "Village/House_Small/House_Small_001.prefab.json";
            // the first building box holds the sign cell of the second one
            GeneratedSettlement g = new GeneratedSettlement("village:1:2", "Brume", List.of(
                    new GeneratedSettlement.Building(prefab, 0, 64, 0, Rotation.None, null),
                    new GeneratedSettlement.Building(prefab, 2, 64, 0, Rotation.None, sale)));
            VillageLocks.register("w", UUID.randomUUID(), List.of(g));
            VillageLocks.Building around = VillageLocks.buildingAround("w", 3, 66, -4);
            check(around != null && around.sale == null, "the first box hides the neighbour");
            VillageLocks.Building b = VillageLocks.saleAt("w", 3, 66, -4);
            check(b != null && b.x == 2 && b.sale.price() == 500, "the sign still finds its own building");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void markBoughtMarksTheLiveBuilding() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            UUID world = UUID.randomUUID();
            GeneratedSettlement.Sale sale = new GeneratedSettlement.Sale(200, 3, 66, -4);
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", sale)));
            VillageLocks.Building stale = VillageLocks.settlements("w").get(0).buildings.get(0);
            // a registration with another price replaces the building objects
            VillageLocks.register("w", world, List.of(forSale("village:1:2", "Brume", new GeneratedSettlement.Sale(500, 3, 66, -4))));
            VillageLocks.Building live = VillageLocks.settlements("w").get(0).buildings.get(0);
            check(stale != live, "the objects were replaced");
            UUID buyer = UUID.randomUUID();
            eq(true, VillageLocks.markBought(stale, buyer));
            eq(true, live.bought);
            eq(buyer, live.owner);
            eq(false, VillageLocks.markBought(stale, buyer));
            // the settlement is gone: nothing to mark
            VillageLocks.init(dir);
            eq(false, VillageLocks.markBought(stale, buyer));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void houseSaleStates() throws Exception {
        eq(HouseSale.State.NOT_FOR_SALE, HouseSale.state(null, false));
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:2", "Brume", null)));
            VillageLocks.Building plain = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.state(plain, false));
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:3", "Aube", new GeneratedSettlement.Sale(200, 1, 65, 2))));
            VillageLocks.Building b = VillageLocks.settlements("w").stream().filter(s -> "Aube".equals(s.name)).findFirst().get().buildings.get(0);
            eq(HouseSale.State.OPEN, HouseSale.state(b, false));
            eq(HouseSale.State.FREE, HouseSale.state(b, true));
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:4", "Brise", new GeneratedSettlement.Sale(200, 1, 65, 2, true))));
            VillageLocks.Building r = VillageLocks.settlements("w").stream().filter(s -> "Brise".equals(s.name)).findFirst().get().buildings.get(0);
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.state(r, false));
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.state(r, true));
            b.settlement.unlocked = true;
            eq(HouseSale.State.FREE, HouseSale.state(b, false));
            b.settlement.unlocked = false;
            b.owner = UUID.randomUUID();
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.state(b, false));
            b.owner = null;
            check(VillageLocks.markBought(b, UUID.randomUUID()), "first purchase");
            eq(HouseSale.State.BOUGHT, HouseSale.state(b, false));
            eq(HouseSale.State.BOUGHT, HouseSale.state(b, true));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void housePriceChoice() {
        UUID p = UUID.randomUUID();
        eq(new TransitFare.Payment(p, TransitFare.ESSENCE, 200), TransitFare.choose(p, 250, 0, 200, 2));
        eq(new TransitFare.Payment(p, TransitFare.CONCENTRATED, 5), TransitFare.choose(p, 499, 5, 500, 5));
        eq(null, TransitFare.choose(p, 199, 1, 200, 2));
        // the hundreds are paid with concentrated essences while there are some, the rest with life essences
        eq(new HouseSale.Split(2, 0), HouseSale.split(200, 0, 2));
        eq(new HouseSale.Split(2, 0), HouseSale.split(200, 500, 7));
        eq(new HouseSale.Split(1, 100), HouseSale.split(200, 150, 1));
        eq(new HouseSale.Split(0, 500), HouseSale.split(500, 500, 0));
        eq(new HouseSale.Split(3, 200), HouseSale.split(500, 230, 3));
        eq(new HouseSale.Split(2, 1), HouseSale.split(201, 1, 9));
        eq(null, HouseSale.split(200, 99, 1));
        eq(1, HouseSale.missing(200, 99, 1));
        eq(200, HouseSale.missing(500, 100, 2));
        eq(0, HouseSale.missing(500, 300, 2));
        eq("village.sale.title.small", HouseSale.titleKey("Village/House_Small/House_Small_001.prefab.json"));
        eq("village.sale.title.medium", HouseSale.titleKey("Village/House_Medium/House_Medium_002.prefab.json"));
    }

    static void houseSaleTexts() throws Exception {
        List<String> keys = List.of("title.small", "title.medium", "body", "price", "buy", "cancel", "free", "alreadyBought", "missing", "bought");
        java.util.regex.Pattern param = java.util.regex.Pattern.compile("\\{([A-Za-z]+)\\}");
        Map<String, Set<String>> found = new HashMap<>();
        for (String lang : List.of("en-US", "fr-FR")) {
            Map<String, String> lines = new HashMap<>();
            for (String line : Files.readAllLines(Path.of("Server/Languages/" + lang + "/server.lang"))) {
                int eq = line.indexOf(" = ");
                if (eq > 0) {
                    lines.put(line.substring(0, eq), line.substring(eq + 3));
                }
            }
            for (String k : keys) {
                String text = lines.get("orbis_horizon.chat.village.sale." + k);
                check(text != null && !text.isBlank(), lang + " has village.sale." + k);
                Set<String> names = new java.util.TreeSet<>();
                java.util.regex.Matcher m = param.matcher(text);
                while (m.find()) {
                    names.add(m.group(1));
                }
                Set<String> before = found.putIfAbsent(k, names);
                check(before == null || before.equals(names), "same parameters of village.sale." + k + " in " + lang);
            }
        }
    }

    static void buybackPriceIsDouble() {
        eq(400, HouseSale.buybackPrice(200));
        eq(1000, HouseSale.buybackPrice(500));
        eq(new HouseSale.Split(4, 0), HouseSale.split(HouseSale.buybackPrice(200), 0, 9));
        eq(new HouseSale.Split(10, 0), HouseSale.split(HouseSale.buybackPrice(500), 5, 10));
    }

    static void buybackStates() throws Exception {
        eq(HouseSale.State.NOT_FOR_SALE, HouseSale.buybackState(null, false));
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource(ONE_CELL);
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:2", "Brume", null)));
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.buybackState(VillageLocks.settlements("w").get(0).buildings.get(0), false));
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:3", "Aube", new GeneratedSettlement.Sale(200, 1, 65, 2))));
            VillageLocks.Building empty = VillageLocks.settlements("w").stream().filter(s -> "Aube".equals(s.name)).findFirst().get().buildings.get(0);
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.buybackState(empty, false));
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale("village:1:4", "Brise", new GeneratedSettlement.Sale(200, 1, 65, 2, true))));
            VillageLocks.Building b = VillageLocks.settlements("w").stream().filter(s -> "Brise".equals(s.name)).findFirst().get().buildings.get(0);
            eq(HouseSale.State.OPEN, HouseSale.buybackState(b, false));
            eq(HouseSale.State.FREE, HouseSale.buybackState(b, true));
            b.settlement.unlocked = true;
            eq(HouseSale.State.FREE, HouseSale.buybackState(b, false));
            b.settlement.unlocked = false;
            b.owner = UUID.randomUUID();
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.buybackState(b, false));
            b.owner = null;
            check(VillageLocks.markBought(b, UUID.randomUUID()), "first buyback");
            eq(HouseSale.State.BOUGHT, HouseSale.buybackState(b, false));
            check(!VillageLocks.markBought(b, UUID.randomUUID()), "the second buyer does not mark it again");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void buybackTexts() throws Exception {
        java.util.regex.Pattern param = java.util.regex.Pattern.compile("\\{([A-Za-z]+)\\}");
        java.util.Map<String, Set<String>> expected = new java.util.LinkedHashMap<>();
        expected.put("village.owner.buy.title", Set.of("name"));
        expected.put("village.owner.buy.body", Set.of("name", "settlement"));
        expected.put("village.owner.free", Set.of());
        expected.put("village.owner.buy.untrusted", Set.of());
        for (int n = 1; n <= 3; n++) {
            expected.put("village.resident.owner.line" + n, Set.of());
        }
        for (String lang : List.of("en-US", "fr-FR")) {
            Map<String, String> lines = new HashMap<>();
            for (String line : Files.readAllLines(Path.of("Server/Languages/" + lang + "/server.lang"))) {
                int eq = line.indexOf(" = ");
                if (eq > 0) {
                    lines.put(line.substring(0, eq), line.substring(eq + 3));
                }
            }
            for (var e : expected.entrySet()) {
                String text = lines.get("orbis_horizon.chat." + e.getKey());
                check(text != null && !text.isBlank(), lang + " has " + e.getKey());
                Set<String> names = new java.util.TreeSet<>();
                java.util.regex.Matcher m = param.matcher(text);
                while (m.find()) {
                    names.add(m.group(1));
                }
                eq(new java.util.TreeSet<>(e.getValue()), names);
                check(!text.contains("\u2014") && !text.contains(";"), lang + " " + e.getKey() + " has no em dash or semicolon");
            }
        }
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < 200; i++) {
            int n = VillageResidentInteraction.ownerLineIndex(r);
            check(n >= 1 && n <= 3, "owner line index " + n);
        }
    }

    static void forSaleSignOpensTheSale() throws Exception {
        String sign = Files.readString(Path.of("worldgen/Server/Item/Items/Furniture/Orbis_Village_Sign_For_Sale.json"));
        check(sign.contains("\"Use\"") && sign.contains("\"" + HouseSaleInteraction.TYPE_ID + "\""), "the for sale sign has the sale interaction");
        check("Orbis_House_Sale".equals(HouseSaleInteraction.TYPE_ID), "interaction id");
        try (var files = Files.walk(Path.of("worldgen/Server/Item"))) {
            for (Path f : (Iterable<Path>) files.filter(x -> x.toString().endsWith(".json"))::iterator) {
                if (!f.getFileName().toString().equals("Orbis_Village_Sign_For_Sale.json")) {
                    check(!Files.readString(f).contains(HouseSaleInteraction.TYPE_ID), f + " has no sale interaction");
                }
            }
        }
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

    private static void eq(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
