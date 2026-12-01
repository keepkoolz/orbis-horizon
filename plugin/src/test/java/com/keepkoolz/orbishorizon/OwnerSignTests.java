package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.ResidentSpec;
import org.bson.BsonDocument;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Owner signs: break and place rules, registry file, item metadata, texts, interaction wiring, villager owner name. */
final class OwnerSignTests {
    private OwnerSignTests() {
    }

    interface T {
        void run() throws Exception;
    }

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    static int runAll() {
        T[] tests = {OwnerSignTests::ownerSignRules, OwnerSignTests::ownerSignRegistryRoundTrip, OwnerSignTests::ownerSignMalformedAndUnreadable,
                OwnerSignTests::ownerSignItemKeepsItsOwner, OwnerSignTests::ownerSignTexts, OwnerSignTests::ownerSignsOpenTheirInteraction,
                OwnerSignTests::ownerSignMessageRate, OwnerSignTests::placedSignReplacesAStaleEntry, OwnerSignTests::villagerOwnerNameFromSpec};
        String[] names = {"ownerSignRules", "ownerSignRegistryRoundTrip", "ownerSignMalformedAndUnreadable", "ownerSignItemKeepsItsOwner",
                "ownerSignTexts", "ownerSignsOpenTheirInteraction", "ownerSignMessageRate", "placedSignReplacesAStaleEntry", "villagerOwnerNameFromSpec"};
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

    static void ownerSignRules() {
        eq(true, OwnerSigns.mayBreak(A, A));
        eq(false, OwnerSigns.mayBreak(A, B));
        eq(false, OwnerSigns.mayBreak(A, null));
        eq(false, OwnerSigns.mayBreak(null, A));
        eq(true, OwnerSigns.mayPlace("Orbis_Village_Sign_Owner_Player", A, A));
        eq(false, OwnerSigns.mayPlace("Orbis_Village_Sign_Owner_Player", A, B));
        eq(false, OwnerSigns.mayPlace("Orbis_Village_Sign_Owner_Player", null, A));
        eq(false, OwnerSigns.mayPlace("Orbis_Village_Sign_Owner_Player", A, null));
        eq(false, OwnerSigns.mayPlace("Orbis_Village_Sign_Owner_Villager", A, A));
        eq(true, OwnerSigns.isSignItem("Orbis_Village_Sign_Owner_Player"));
        eq(true, OwnerSigns.isSignItem("Orbis_Village_Sign_Owner_Villager"));
        eq(false, OwnerSigns.isSignItem("Orbis_Village_Sign_For_Sale"));
        eq(false, OwnerSigns.isSignItem(null));
    }

    static void ownerSignRegistryRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("owner-signs");
        try {
            OwnerSigns.init(dir);
            eq(null, OwnerSigns.at("w", 1, 2, 3));
            OwnerSigns.put("w", 1, 2, 3, A, "Alice");
            OwnerSigns.put("w2", 1, 2, 3, B, "Bob");
            OwnerSigns.flush();
            OwnerSigns.init(dir);
            OwnerSigns.Entry e = OwnerSigns.at("w", 1, 2, 3);
            check(e != null, "entry read back");
            eq(A, e.owner());
            eq("Alice", e.name());
            eq(B, OwnerSigns.at("w2", 1, 2, 3).owner());
            eq(null, OwnerSigns.at("w", 1, 2, 4));
            eq(null, OwnerSigns.at("other", 1, 2, 3));
            eq("Alice", OwnerSigns.remove("w", 1, 2, 3).name());
            eq(null, OwnerSigns.remove("w", 1, 2, 3));
            OwnerSigns.flush();
            OwnerSigns.init(dir);
            eq(null, OwnerSigns.at("w", 1, 2, 3));
            eq("Bob", OwnerSigns.at("w2", 1, 2, 3).name());
        } finally {
            OwnerSigns.init(dir);
            deleteTree(dir);
        }
    }

    static void ownerSignMalformedAndUnreadable() throws Exception {
        Path dir = Files.createTempDirectory("owner-signs");
        try {
            Path file = dir.resolve(OwnerSigns.FILE_NAME);
            Files.writeString(file, "{\"signs\":[{\"world\":\"w\",\"x\":1,\"y\":2,\"z\":3,\"owner\":\"" + A + "\",\"name\":\"Alice\"},"
                    + "{\"world\":\"w\",\"x\":9,\"y\":2,\"z\":3,\"owner\":\"not-a-uuid\",\"name\":\"X\"},{\"world\":\"w\"}]}");
            OwnerSigns.init(dir);
            eq("Alice", OwnerSigns.at("w", 1, 2, 3).name());
            eq(null, OwnerSigns.at("w", 9, 2, 3));
            check(Files.exists(dir.resolve(OwnerSigns.FILE_NAME + ".bad")), "a file with a malformed record is copied as .bad");
            Files.delete(dir.resolve(OwnerSigns.FILE_NAME + ".bad"));
            Files.writeString(file, "not json at all");
            OwnerSigns.init(dir);
            eq(null, OwnerSigns.at("w", 1, 2, 3));
            check(Files.exists(dir.resolve(OwnerSigns.FILE_NAME + ".bad")), "an unreadable file is copied as .bad");
        } finally {
            OwnerSigns.init(dir);
            deleteTree(dir);
        }
    }

    static void ownerSignItemKeepsItsOwner() {
        // ItemStack needs the game's asset store, so the metadata is checked on its own
        BsonDocument meta = OwnerSigns.ownerMetadata(A, "Alice");
        eq(A, OwnerSigns.ownerOf(meta));
        eq("Alice", OwnerSigns.nameOf(meta));
        eq(B, OwnerSigns.ownerOf(OwnerSigns.ownerMetadata(B, null)));
        eq("", OwnerSigns.nameOf(OwnerSigns.ownerMetadata(B, null)));
        eq(null, OwnerSigns.ownerOf((BsonDocument) null));
        eq(null, OwnerSigns.ownerOf(new BsonDocument()));
        eq(null, OwnerSigns.ownerOf(new BsonDocument("OrbisOwner", new org.bson.BsonString("not-a-uuid"))));
        check(!meta.equals(OwnerSigns.ownerMetadata(B, "Bob")), "metadata of two owners differs, so the stacks do not merge");
        eq("OrbisOwner", OwnerSigns.META_OWNER);
        eq("OrbisOwnerName", OwnerSigns.META_NAME);
    }

    static void ownerSignTexts() throws Exception {
        List<String> keys = List.of("player", "villager", "full", "notYours", "cannotPlace", "item");
        java.util.regex.Pattern param = java.util.regex.Pattern.compile("\\{([A-Za-z]+)\\}");
        Map<String, Set<String>> found = new java.util.HashMap<>();
        for (String lang : List.of("en-US", "fr-FR")) {
            Map<String, String> lines = new java.util.HashMap<>();
            for (String line : Files.readAllLines(Path.of("Server/Languages/" + lang + "/server.lang"))) {
                int eq = line.indexOf(" = ");
                if (eq > 0) {
                    lines.put(line.substring(0, eq), line.substring(eq + 3));
                }
            }
            for (String k : keys) {
                String text = lines.get("orbis_horizon.chat.village.owner.sign." + k);
                check(text != null && !text.isBlank(), lang + " has village.owner.sign." + k);
                check(!text.contains("—") && !text.contains(";"), lang + " " + k + " has no em dash or semicolon");
                Set<String> names = new java.util.TreeSet<>();
                java.util.regex.Matcher m = param.matcher(text);
                while (m.find()) {
                    names.add(m.group(1));
                }
                Set<String> before = found.putIfAbsent(k, names);
                check(before == null || before.equals(names), "same parameters of village.owner.sign." + k + " in " + lang);
            }
            check(lines.get("orbis_horizon.chat.village.owner.sign.player").contains("{name}"), lang + " player text names the owner");
            check(lines.get("orbis_horizon.chat.village.owner.sign.villager").contains("{name}"), lang + " villager text names the owner");
            check(lines.get("orbis_horizon.chat.village.owner.sign.item").contains("{name}"), lang + " item text names the owner");
        }
    }

    static void ownerSignsOpenTheirInteraction() throws Exception {
        eq("Orbis_Owner_Sign", OwnerSignInteraction.TYPE_ID);
        for (String id : List.of("Orbis_Village_Sign_Owner_Player", "Orbis_Village_Sign_Owner_Villager")) {
            String json = Files.readString(Path.of("worldgen/Server/Item/Items/Furniture/" + id + ".json"));
            check(json.contains("\"Use\"") && json.contains("\"" + OwnerSignInteraction.TYPE_ID + "\""), id + " has the owner interaction");
            check(!json.contains(HouseSaleInteraction.TYPE_ID), id + " has no sale interaction");
        }
    }

    static void placedSignReplacesAStaleEntry() throws Exception {
        Path dir = Files.createTempDirectory("owner-signs");
        try {
            OwnerSigns.init(dir);
            // B's sign vanished without our handler: his entry stays. A places his own sign on the cell.
            OwnerSigns.put("w", 1, 2, 3, B, "Bob");
            eq(true, OwnerSigns.registerPlacedAt("w", 1, 2, 3, A, "Alice", true));
            eq(A, OwnerSigns.at("w", 1, 2, 3).owner());
            eq("Alice", OwnerSigns.at("w", 1, 2, 3).name());
            eq(true, OwnerSigns.mayBreak(OwnerSigns.at("w", 1, 2, 3).owner(), A));
            eq(false, OwnerSigns.mayBreak(OwnerSigns.at("w", 1, 2, 3).owner(), B));
            // no sign in the cell after the placement: nothing is registered
            eq(false, OwnerSigns.registerPlacedAt("w", 5, 2, 3, A, "Alice", false));
            eq(null, OwnerSigns.at("w", 5, 2, 3));
        } finally {
            OwnerSigns.init(dir);
            deleteTree(dir);
        }
    }

    static void ownerSignMessageRate() {
        OwnerSigns.resetRate();
        eq(true, OwnerSigns.speakAllowed(A, 1000));
        eq(false, OwnerSigns.speakAllowed(A, 2500));
        eq(true, OwnerSigns.speakAllowed(B, 2500));
        eq(true, OwnerSigns.speakAllowed(A, 3000));
    }

    static void villagerOwnerNameFromSpec() {
        ResidentSpec o = new ResidentSpec("v:1:owner", "Village_Owner", ResidentSpec.Kind.OWNER,
                List.of(new ResidentSpec.Point(1, 2, 3, 0f), new ResidentSpec.Point(7, 8, 9, 0f)), null, 1234L);
        String first = VillageResidents.ownerFirstName(o);
        check(first != null && !first.isBlank(), "a first name");
        eq(first, VillageResidents.ownerFirstName(o));
        eq(PilotLook.firstName(VillageResidents.lookSeed(o, o.placeId(), 0)), first);
        eq(PilotLook.firstName(VillageResidents.lookSeed(o, o.placeId(), 5)), first);
        eq(null, VillageResidents.ownerFirstName(new ResidentSpec("v:1:b", "Village_Baker", ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(1, 2, 3, 0f)), null, 1L)));
        eq(true, VillageResidents.isOwnerSignCell(o, 7, 8, 9));
        eq(false, VillageResidents.isOwnerSignCell(o, 1, 2, 3));
        eq(false, VillageResidents.isOwnerSignCell(new ResidentSpec("v:1:b", "Village_Baker", ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(7, 8, 9, 0f), new ResidentSpec.Point(7, 8, 9, 0f)), null, 1L), 7, 8, 9));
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
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
