package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * What the sale of a house owes to its seller, kept in house-payouts.json until it is given: the items the buyer paid with, the price and
 * the name of the settlement as text. An entry is removed only once its items are given. The file is written at once, atomically, since it
 * holds what a player is owed.
 */
final class HousePayouts {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String FILE_NAME = "house-payouts.json";

    /** One kind of item and its count. */
    record Item(String itemId, int quantity) {
    }

    /** One payout owed to a seller. */
    record Entry(String id, UUID seller, List<Item> items, int price, String settlement) {
    }

    private static final Object LOCK = new Object();
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final Set<String> IN_FLIGHT = new HashSet<>();
    private static Path file;

    private HousePayouts() {
    }

    /** Reads house-payouts.json. Missing: empty. Unreadable: empty, the file kept as .bad. */
    static void init(Path dataDir) {
        synchronized (LOCK) {
            file = dataDir.resolve(FILE_NAME);
            ENTRIES.clear();
            IN_FLIGHT.clear();
            if (!Files.isRegularFile(file)) {
                return;
            }
            try {
                BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
                for (var v : doc.getArray("payouts")) {
                    BsonDocument d = v.asDocument();
                    List<Item> items = new ArrayList<>();
                    for (var iv : d.getArray("items")) {
                        BsonDocument id = iv.asDocument();
                        items.add(new Item(id.getString("item").getValue(), id.getInt32("qty").getValue()));
                    }
                    ENTRIES.add(new Entry(d.getString("id").getValue(), UUID.fromString(d.getString("seller").getValue()), List.copyOf(items),
                            d.getInt32("price").getValue(), d.getString("settlement").getValue()));
                }
            } catch (IOException | RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("%s unreadable, kept as .bad", FILE_NAME);
                Telemetry.error("village-resale", e, null, "payout");
                ENTRIES.clear();
                BackgroundJsonFile.keepUnreadable(file);
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e2) {
                    LOGGER.at(Level.WARNING).withCause(e2).log("Cannot remove the unreadable %s", FILE_NAME);
                }
            }
        }
    }

    /** Records a payout owed to a seller and writes it. Null when there is no seller, nothing to give or no item with a count. */
    static Entry add(UUID seller, List<Item> items, int price, String settlement) {
        if (seller == null || items == null) {
            return null;
        }
        List<Item> kept = new ArrayList<>();
        for (Item i : items) {
            if (i != null && i.itemId() != null && i.quantity() > 0) {
                kept.add(i);
            }
        }
        if (kept.isEmpty()) {
            return null;
        }
        Entry e = new Entry(UUID.randomUUID().toString(), seller, List.copyOf(kept), price, settlement == null ? "" : settlement);
        synchronized (LOCK) {
            ENTRIES.add(e);
            save();
        }
        return e;
    }

    /** The payouts owed to a seller, in the order they were recorded. */
    static List<Entry> pendingFor(UUID seller) {
        synchronized (LOCK) {
            List<Entry> out = new ArrayList<>();
            for (Entry e : ENTRIES) {
                if (e.seller().equals(seller)) {
                    out.add(e);
                }
            }
            return out;
        }
    }

    /** Removes a payout once it is given. False when there is none with this id. */
    static boolean remove(String id) {
        synchronized (LOCK) {
            boolean removed = ENTRIES.removeIf(e -> e.id().equals(id));
            if (removed) {
                save();
            }
            return removed;
        }
    }

    /** Keeps only what is still owed of a payout: removed when nothing is left. */
    static void settle(String id, List<Item> remaining) {
        if (remaining == null || remaining.isEmpty()) {
            remove(id);
            return;
        }
        synchronized (LOCK) {
            for (int i = 0; i < ENTRIES.size(); i++) {
                Entry e = ENTRIES.get(i);
                if (e.id().equals(id)) {
                    ENTRIES.set(i, new Entry(e.id(), e.seller(), List.copyOf(remaining), e.price(), e.settlement()));
                    save();
                    return;
                }
            }
        }
    }

    /**
     * Takes a payout for giving and returns it as it stands now: null when another giving holds it or when it is no longer recorded (a
     * giving queued earlier already settled it). Release it when the giving ends.
     */
    static Entry claimCurrent(String id) {
        synchronized (LOCK) {
            for (Entry e : ENTRIES) {
                if (e.id().equals(id)) {
                    return IN_FLIGHT.add(id) ? e : null;
                }
            }
            return null;
        }
    }

    static void release(String id) {
        synchronized (LOCK) {
            IN_FLIGHT.remove(id);
        }
    }

    // ---- giving ----

    /**
     * Gives a recorded payout to its seller when they are connected, in any world. Otherwise, or when the giving fails, the payout stays
     * recorded for their next arrival. message is the full text the seller reads once paid, null to build it from the stored name.
     * Any thread, never throws.
     */
    static void deliver(Entry e, Message message) {
        if (e == null) {
            return;
        }
        try {
            World found = null;
            PlayerRef who = null;
            try {
                for (World w : Universe.get().getWorlds().values()) {
                    for (PlayerRef pr : w.getPlayerRefs()) {
                        if (e.seller().equals(pr.getUuid())) {
                            found = w;
                            who = pr;
                            break;
                        }
                    }
                    if (found != null) {
                        break;
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                found = null;
            }
            if (found == null) {
                return;
            }
            final PlayerRef target = who;
            found.execute(() -> give(target, e, message));
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("House payout not delivered, kept for later");
            Telemetry.error("village-resale", ex, null, "payout");
        }
    }

    /** PlayerReadyEvent: gives every payout recorded while the seller was away, on their world thread. */
    static void onReady(Ref<EntityStore> ref) {
        try {
            if (ref == null || !ref.isValid()) {
                return;
            }
            UUIDComponent c = ref.getStore().getComponent(ref, UUIDComponent.getComponentType());
            if (c == null) {
                return;
            }
            List<Entry> pending = pendingFor(c.getUuid());
            for (Entry e : pending) {
                deliver(e, null);
            }
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("House payouts on arrival failed");
            Telemetry.error("village-resale", ex, null, "payout");
        }
    }

    /**
     * Gives the items of a payout, drops what does not fit at the seller's feet, then removes the payout and tells the seller. An item that
     * cannot be given at all stays owed, with the items after it. World thread of the seller.
     */
    private static void give(PlayerRef player, Entry queued, Message message) {
        Entry e = claimCurrent(queued.id());
        if (e == null) {
            return;
        }
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            List<Item> remaining = new ArrayList<>(e.items());
            while (!remaining.isEmpty()) {
                Item i = remaining.get(0);
                try {
                    TransitFare.giveOrDrop(ref, store, i.itemId(), i.quantity());
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("House payout item not given, kept for later");
                    Telemetry.error("village-resale", ex, null, "payout");
                    break;
                }
                remaining.remove(0);
            }
            settle(e.id(), remaining);
            if (remaining.isEmpty()) {
                try {
                    player.sendMessage(sold(e, message));
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("House payout message not sent");
                }
            }
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("House payout not given, kept for later");
            Telemetry.error("village-resale", ex, null, "payout");
        } finally {
            release(e.id());
        }
    }

    /** The message that tells the seller their house is sold: a settlement without a stored name is left out of the text. */
    private static Message sold(Entry e, Message message) {
        if (message != null) {
            return message;
        }
        if (e.settlement().isBlank()) {
            return Texts.t("village.resale.sold.unnamed").param("essence", e.price());
        }
        return Texts.t("village.resale.sold").param("essence", e.price()).param("settlement", e.settlement());
    }

    /** Caller holds the lock. */
    private static void save() {
        Path f = file;
        if (f == null) {
            return;
        }
        try {
            BsonArray arr = new BsonArray();
            for (Entry e : ENTRIES) {
                BsonDocument d = new BsonDocument();
                d.put("id", new BsonString(e.id()));
                d.put("seller", new BsonString(e.seller().toString()));
                BsonArray items = new BsonArray();
                for (Item i : e.items()) {
                    BsonDocument id = new BsonDocument();
                    id.put("item", new BsonString(i.itemId()));
                    id.put("qty", new BsonInt32(i.quantity()));
                    items.add(id);
                }
                d.put("items", items);
                d.put("price", new BsonInt32(e.price()));
                d.put("settlement", new BsonString(e.settlement()));
                arr.add(d);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("version", new BsonInt32(1));
            doc.put("payouts", arr);
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, doc.toJson(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write %s", FILE_NAME);
            Telemetry.error("village-resale", e, null, "payout");
        }
    }
}
