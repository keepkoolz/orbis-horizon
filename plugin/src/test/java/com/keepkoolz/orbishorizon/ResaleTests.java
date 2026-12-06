package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Resale of a bought house: the pure rules, the registry of the buildings and the payouts to the seller. */
final class ResaleTests {
    private ResaleTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        T[] tests = {ResaleTests::offerMatrix, ResaleTests::listedStateIsOpen, ResaleTests::listedNobodyEdits, ResaleTests::listedDoorRefusesEveryone,
                ResaleTests::listRefusals, ResaleTests::unlistRefusals, ResaleTests::sellListedRefusalsAndSuccess, ResaleTests::listedLocksTheBuilding,
                ResaleTests::listedFileRoundTrip, ResaleTests::reRegistrationKeepsListed, ResaleTests::ownerChangesClearListed,
                ResaleTests::payoutsRegistry, ResaleTests::payoutsFileRoundTrip, ResaleTests::payoutsClaim, ResaleTests::resaleTextsInBothLanguages};
        String[] names = {"offerMatrix", "listedStateIsOpen", "listedNobodyEdits", "listedDoorRefusesEveryone", "listRefusals", "unlistRefusals",
                "sellListedRefusalsAndSuccess", "listedLocksTheBuilding", "listedFileRoundTrip", "reRegistrationKeepsListed", "ownerChangesClearListed",
                "payoutsRegistry", "payoutsFileRoundTrip", "payoutsClaim", "resaleTextsInBothLanguages"};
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

    private static final String INN = "Village/Inn/Inn_001.prefab.json";
    private static final VillageLocks.CellSource BOX = (prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 6, 3, 3}, rotation);

    private static GeneratedSettlement forSale(GeneratedSettlement.Sale sale) {
        return new GeneratedSettlement("village:1:2", "Brume", List.of(new GeneratedSettlement.Building(INN, 0, 64, 0, Rotation.None, sale)));
    }

    /** A registered building bought by the given owner. */
    private static VillageLocks.Building bought(Path dir, UUID owner) {
        VillageLocks.init(dir);
        VillageLocks.setSource(BOX);
        VillageLocks.register("w", UUID.randomUUID(), List.of(forSale(new GeneratedSettlement.Sale(200, 3, 66, 0))));
        VillageLocks.Building b = VillageLocks.settlements("w").get(0).buildings.get(0);
        check(VillageLocks.markBought(b, owner), "bought");
        return b;
    }

    static void offerMatrix() {
        UUID o = UUID.randomUUID(), p = UUID.randomUUID();
        eq(HouseResale.Offer.LIST, HouseResale.offer(o, false, o));
        eq(HouseResale.Offer.NONE, HouseResale.offer(o, false, p));
        eq(HouseResale.Offer.NONE, HouseResale.offer(o, false, null));
        eq(HouseResale.Offer.WITHDRAW, HouseResale.offer(o, true, o));
        eq(HouseResale.Offer.BUY, HouseResale.offer(o, true, p));
        eq(HouseResale.Offer.NONE, HouseResale.offer(o, true, null));
        eq(HouseResale.Offer.NONE, HouseResale.offer(null, true, p));
        eq(HouseResale.Offer.NONE, HouseResale.offer(null, false, p));
        eq(HouseResale.Offer.NONE, HouseResale.offer(null, false, null));
    }

    static void listedStateIsOpen() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID owner = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, owner);
            eq(HouseSale.State.BOUGHT, HouseSale.state(b, false));
            check(VillageLocks.list(b, owner), "listed");
            eq(HouseSale.State.OPEN, HouseSale.state(b, false));
            eq(HouseSale.State.OPEN, HouseSale.state(b, true));
            b.settlement.unlocked = true;
            eq(HouseSale.State.OPEN, HouseSale.state(b, true));
            eq(HouseSale.State.NOT_FOR_SALE, HouseSale.state(null, false));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void listedNobodyEdits() {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        eq(true, VillageLocks.editableFor(false, false, true, false, owner, owner));
        eq(false, VillageLocks.editableFor(false, false, true, true, owner, owner));
        eq(false, VillageLocks.editableFor(false, false, true, true, owner, other));
        eq(false, VillageLocks.editableFor(true, true, true, true, owner, owner));
        eq(false, VillageLocks.editableFor(true, true, true, true, owner, null));
        eq(false, VillageLocks.editableFor(true, true, true, true, null, other));
    }

    static void listedDoorRefusesEveryone() {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        for (UUID who : new UUID[] {owner, other, null}) {
            eq(DoorLocks.Refusal.FOR_SALE, DoorLocks.refusal(new DoorLocks.DoorCase(false, false, owner, true, false, false, false, false, null, true), who));
            eq(DoorLocks.Refusal.FOR_SALE, DoorLocks.refusal(new DoorLocks.DoorCase(true, true, owner, true, false, false, true, false, null, true), who));
        }
        eq(DoorLocks.Refusal.NONE, DoorLocks.refusal(new DoorLocks.DoorCase(false, false, owner, true, false, false, false, false, null, false), owner));
    }

    static void listRefusals() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, owner);
            eq(false, VillageLocks.list(b, other));
            eq(false, VillageLocks.list(b, null));
            eq(false, b.listed);
            eq(true, VillageLocks.list(b, owner));
            eq(true, b.listed);
            eq(owner, b.owner);
            eq(false, VillageLocks.list(b, owner));
            VillageLocks.setOwner(b, null);
            eq(false, VillageLocks.list(b, owner));
            eq(false, VillageLocks.list(null, owner));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void unlistRefusals() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, owner);
            eq(false, VillageLocks.unlist(b, owner));
            VillageLocks.list(b, owner);
            eq(false, VillageLocks.unlist(b, other));
            eq(false, VillageLocks.unlist(b, null));
            eq(true, b.listed);
            eq(true, VillageLocks.unlist(b, owner));
            eq(false, b.listed);
            eq(owner, b.owner);
            eq(true, b.bought);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void sellListedRefusalsAndSuccess() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID seller = UUID.randomUUID(), buyer = UUID.randomUUID(), other = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, seller);
            eq(false, VillageLocks.sellListed(b, seller, buyer));
            VillageLocks.list(b, seller);
            eq(false, VillageLocks.sellListed(b, seller, null));
            eq(false, VillageLocks.sellListed(b, seller, seller));
            eq(false, VillageLocks.sellListed(b, other, buyer));
            eq(false, VillageLocks.sellListed(null, seller, buyer));
            eq(seller, b.owner);
            eq(true, b.listed);
            eq(true, VillageLocks.sellListed(b, seller, buyer));
            eq(buyer, b.owner);
            eq(true, b.bought);
            eq(false, b.listed);
            eq(false, VillageLocks.sellListed(b, seller, buyer));
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void listedLocksTheBuilding() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID owner = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, owner);
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, owner) == null, "the owner edits before the listing");
            VillageLocks.list(b, owner);
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, owner) != null, "the owner does not edit while listed");
            VillageLocks.unlist(b, owner);
            check(VillageLocks.lockingBuilding("w", 0, 64, 0, owner) == null, "the owner edits again");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void listedFileRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID owner = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, owner);
            VillageLocks.flush();
            check(!Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("listed"), "written only when true");
            VillageLocks.list(b, owner);
            VillageLocks.flush();
            check(Files.readString(dir.resolve(VillageLocks.FILE_NAME)).contains("\"listed\": true"), "written when true");
            VillageLocks.init(dir);
            VillageLocks.setSource(BOX);
            VillageLocks.Building r = VillageLocks.settlements("w").get(0).buildings.get(0);
            eq(true, r.listed);
            eq(owner, r.owner);
            VillageLocks.unlist(r, owner);
            VillageLocks.flush();
            VillageLocks.init(dir);
            eq(false, VillageLocks.settlements("w").get(0).buildings.get(0).listed);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void reRegistrationKeepsListed() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID owner = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, owner);
            VillageLocks.list(b, owner);
            VillageLocks.register("w", UUID.randomUUID(), List.of(forSale(new GeneratedSettlement.Sale(300, 3, 66, 0))));
            VillageLocks.Building live = VillageLocks.settlements("w").get(0).buildings.get(0);
            check(live != b, "objects replaced");
            eq(true, live.listed);
            eq(owner, live.owner);
            eq(true, live.bought);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void ownerChangesClearListed() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            UUID owner = UUID.randomUUID(), admin = UUID.randomUUID();
            VillageLocks.Building b = bought(dir, owner);
            VillageLocks.list(b, owner);
            VillageLocks.setOwner(b, admin);
            eq(false, b.listed);
            VillageLocks.setOwner(b, owner);
            VillageLocks.list(b, owner);
            VillageLocks.setOwner(b, null);
            eq(false, b.listed);
            // the same owner written again changes nothing
            VillageLocks.setOwner(b, owner);
            VillageLocks.list(b, owner);
            VillageLocks.setOwner(b, owner);
            eq(true, b.listed);
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void payoutsRegistry() throws Exception {
        Path dir = Files.createTempDirectory("house-payouts");
        try {
            HousePayouts.init(dir);
            UUID a = UUID.randomUUID(), b = UUID.randomUUID();
            List<HousePayouts.Item> items = List.of(new HousePayouts.Item("Ingredient_Life_Essence_Concentrated", 2),
                    new HousePayouts.Item("Ingredient_Life_Essence", 50));
            HousePayouts.Entry e1 = HousePayouts.add(a, items, 250, "Brume");
            HousePayouts.Entry e2 = HousePayouts.add(b, items, 250, "Brume");
            HousePayouts.Entry e3 = HousePayouts.add(a, List.of(new HousePayouts.Item("Ingredient_Life_Essence", 10)), 10, "Aube");
            eq(List.of(e1, e3), HousePayouts.pendingFor(a));
            eq(List.of(e2), HousePayouts.pendingFor(b));
            eq(List.of(), HousePayouts.pendingFor(UUID.randomUUID()));
            eq(250, e1.price());
            eq("Brume", e1.settlement());
            eq(true, HousePayouts.remove(e1.id()));
            eq(false, HousePayouts.remove(e1.id()));
            eq(List.of(e3), HousePayouts.pendingFor(a));
            HousePayouts.Item rest = new HousePayouts.Item("Ingredient_Life_Essence", 4);
            HousePayouts.settle(e3.id(), List.of(rest));
            eq(List.of(rest), HousePayouts.pendingFor(a).get(0).items());
            HousePayouts.settle(e3.id(), List.of());
            eq(List.of(), HousePayouts.pendingFor(a));
            check(HousePayouts.add(null, items, 1, "x") == null, "no seller");
            check(HousePayouts.add(a, List.of(), 1, "x") == null, "nothing to give");
        } finally {
            HousePayouts.init(dir);
            deleteTree(dir);
        }
    }

    static void payoutsFileRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("house-payouts");
        try {
            HousePayouts.init(dir);
            UUID a = UUID.randomUUID();
            HousePayouts.Entry e = HousePayouts.add(a, List.of(new HousePayouts.Item("Ingredient_Life_Essence", 50)), 50, "Brume d'Or");
            check(Files.isRegularFile(dir.resolve(HousePayouts.FILE_NAME)), "written at once");
            HousePayouts.init(dir);
            eq(List.of(e), HousePayouts.pendingFor(a));
            // an unreadable file is empty and kept aside
            Files.writeString(dir.resolve(HousePayouts.FILE_NAME), "not json");
            HousePayouts.init(dir);
            eq(List.of(), HousePayouts.pendingFor(a));
            check(Files.isRegularFile(dir.resolve(HousePayouts.FILE_NAME + ".bad")), "kept as .bad");
            Files.deleteIfExists(dir.resolve(HousePayouts.FILE_NAME));
            HousePayouts.init(dir);
            eq(List.of(), HousePayouts.pendingFor(a));
        } finally {
            HousePayouts.init(dir);
            deleteTree(dir);
        }
    }

    static void payoutsClaim() throws Exception {
        Path dir = Files.createTempDirectory("house-payouts");
        try {
            HousePayouts.init(dir);
            UUID a = UUID.randomUUID();
            HousePayouts.Entry e = HousePayouts.add(a, List.of(new HousePayouts.Item("Ingredient_Life_Essence", 50),
                    new HousePayouts.Item("Ingredient_Life_Essence_Concentrated", 1)), 150, "Brume");
            HousePayouts.Entry first = HousePayouts.claimCurrent(e.id());
            eq(e, first);
            check(HousePayouts.claimCurrent(e.id()) == null, "held by another giving");
            // part of it is given, then released: the next giving sees what is left only
            HousePayouts.Item left = new HousePayouts.Item("Ingredient_Life_Essence_Concentrated", 1);
            HousePayouts.settle(e.id(), List.of(left));
            HousePayouts.release(e.id());
            eq(List.of(left), HousePayouts.claimCurrent(e.id()).items());
            // everything given: a giving queued before it ran finds nothing
            HousePayouts.settle(e.id(), List.of());
            HousePayouts.release(e.id());
            check(HousePayouts.claimCurrent(e.id()) == null, "already settled gives nothing");
            check(HousePayouts.claimCurrent("unknown") == null, "unknown entry");
        } finally {
            HousePayouts.init(dir);
            deleteTree(dir);
        }
    }

    static void resaleTextsInBothLanguages() throws Exception {
        for (String lang : List.of("en-US", "fr-FR")) {
            List<String> lines = Files.readAllLines(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String key : List.of("village.resale.title", "village.resale.body", "village.resale.list", "village.resale.cancel",
                    "village.resale.listed", "village.resale.withdraw.title", "village.resale.withdraw.body", "village.resale.withdraw",
                    "village.resale.withdrawn", "village.resale.buy.body", "village.resale.sold", "village.resale.sold.unnamed")) {
                check(lines.stream().anyMatch(l -> l.startsWith("orbis_horizon.chat." + key + " = ")), lang + " " + key);
            }
        }
        List<String> en = Files.readAllLines(Path.of("Server/Languages/en-US/server.lang"));
        check(en.contains("orbis_horizon.chat.village.resale.sold = Your house in {settlement} has been sold, and its price of {essence} life essences is yours."),
                "sold text");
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
}
