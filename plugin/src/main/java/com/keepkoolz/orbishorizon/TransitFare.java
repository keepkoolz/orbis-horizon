package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/** Ticket price of the public transit and the choice of what a player pays with. Pure rules, no world access. */
final class TransitFare {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String ESSENCE = "Ingredient_Life_Essence";
    static final String CONCENTRATED = "Ingredient_Life_Essence_Concentrated";
    static final int ESSENCE_PRICE = 100;
    static final int CONCENTRATED_PRICE = 1;

    private TransitFare() {}

    /** What was taken from a player for one queued destination (payer is never null). */
    record Payment(UUID payer, String itemId, int quantity) {}

    /** Essences first (100), concentrated essence (1) when there are not enough. Null when the player cannot pay. */
    static Payment choose(UUID payer, int essences, int concentrated) {
        return choose(payer, essences, concentrated, ESSENCE_PRICE, CONCENTRATED_PRICE);
    }

    /** Same choice for any price: essences when there are enough, else concentrated essence, else null. */
    static Payment choose(UUID payer, int essences, int concentrated, int needEssences, int needConcentrated) {
        if (essences >= needEssences) return new Payment(payer, ESSENCE, needEssences);
        if (concentrated >= needConcentrated) return new Payment(payer, CONCENTRATED, needConcentrated);
        return null;
    }

    // ------------------------------------------------------------------------------------------------------------
    // charging

    /**
     * Takes the ticket price from the player's inventory (creative mode included). Returns the payment, or null after
     * sending the player the refusal (transit.fare.missing) or the failure (transit.fare.failed). World thread.
     */
    static Payment charge(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player) {
        return charge(store, ref, player, ESSENCE_PRICE, CONCENTRATED_PRICE, "transit.fare.missing");
    }

    /** Life essences and concentrated essences in the hotbar, storage and backpack of a player: {essences, concentrated}. World thread. */
    static int[] essenceCounts(Store<EntityStore> store, Ref<EntityStore> ref) {
        ItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        int[] counts = new int[2];
        for (short i = 0; i < inv.getCapacity(); i++) {
            ItemStack s = inv.getItemStack(i);
            if (s == null || s.isEmpty()) continue;
            if (ESSENCE.equals(s.getItemId())) counts[0] += s.getQuantity();
            else if (CONCENTRATED.equals(s.getItemId())) counts[1] += s.getQuantity();
        }
        return counts;
    }

    /** Count of one item in the hotbar, storage and backpack of a player. World thread. */
    static int countOf(Store<EntityStore> store, Ref<EntityStore> ref, String itemId) {
        ItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        int count = 0;
        for (short i = 0; i < inv.getCapacity(); i++) {
            ItemStack s = inv.getItemStack(i);
            if (s == null || s.isEmpty()) continue;
            if (itemId.equals(s.getItemId())) count += s.getQuantity();
        }
        return count;
    }

    /**
     * Takes every payment from the player's inventory at once, or nothing when one of them cannot be taken. Payments of quantity 0
     * are skipped. World thread.
     */
    static boolean withdraw(Store<EntityStore> store, Ref<EntityStore> ref, List<Payment> payments) {
        ItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        List<ItemStack> cost = new ArrayList<>();
        for (Payment p : payments) {
            if (p.quantity() > 0) cost.add(new ItemStack(p.itemId(), p.quantity()));
        }
        if (cost.isEmpty()) return true;
        if (!inv.canRemoveItemStacks(cost)) return false;
        inv.removeItemStacks(cost);
        return true;
    }

    /**
     * Same for any price: essences when the player has enough, else concentrated essence. missingKey is the chat text (with the
     * {essence} and {concentrated} amounts still missing) sent when the player cannot pay.
     */
    static Payment charge(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, int essencePrice, int concentratedPrice,
                          String missingKey) {
        try {
            UUID id = player.getUuid();
            ItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            int essences = 0;
            int concentrated = 0;
            for (short i = 0; i < inv.getCapacity(); i++) {
                ItemStack s = inv.getItemStack(i);
                if (s == null || s.isEmpty()) continue;
                if (ESSENCE.equals(s.getItemId())) essences += s.getQuantity();
                else if (CONCENTRATED.equals(s.getItemId())) concentrated += s.getQuantity();
            }
            Payment pay = choose(id, essences, concentrated, essencePrice, concentratedPrice);
            if (pay == null) {
                player.sendMessage(Texts.t(missingKey)
                        .param("essence", Math.max(0, essencePrice - essences))
                        .param("concentrated", Math.max(0, concentratedPrice - concentrated)));
                return null;
            }
            List<ItemStack> cost = List.of(new ItemStack(pay.itemId(), pay.quantity()));
            if (!inv.canRemoveItemStacks(cost)) {
                LOGGER.at(Level.WARNING).log("Ticket: cannot withdraw the price despite the counts");
                player.sendMessage(Texts.t("transit.fare.failed"));
                return null;
            }
            inv.removeItemStacks(cost);
            return pay;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Ticket: charge failed");
            Telemetry.error("transit", e, null, null);
            try {
                player.sendMessage(Texts.t("transit.fare.failed"));
            } catch (RuntimeException ignored) {
                // nothing more to do
            }
            return null;
        }
    }

    /**
     * Charges the chooser for a destination about to be queued on the station and adds it (same results as
     * StationQueue.addTo). Nothing is taken unless the destination would really be ADDED. With the fare switched off
     * (TransitSettings.fareEnabled), the destination is queued without payment. World thread.
     */
    static StationQueue.EnqueueResult addPaid(TransitNetwork.Station s, String targetName, PlayerRef chooser,
                                              Store<EntityStore> store, Ref<EntityStore> ref) {
        return addPaid(s, targetName, chooser, store, ref, null);
    }

    /** Same, with the origins of the stations to fly over on the way (null for an ordinary entry). */
    static StationQueue.EnqueueResult addPaid(TransitNetwork.Station s, String targetName, PlayerRef chooser,
                                              Store<EntityStore> store, Ref<EntityStore> ref, List<Vector3i> via) {
        TransitNetwork net = TransitNetwork.get();
        if (!TransitSettings.fareEnabled()) return net.queueEnqueue(s, targetName, null, via);
        StationQueue.EnqueueResult sim;
        synchronized (net) {
            sim = StationQueue.addTo(new ArrayList<>(s.queue), s.name, targetName);
        }
        if (sim != StationQueue.EnqueueResult.ADDED) return sim;
        if (chooser == null || store == null || ref == null) return StationQueue.EnqueueResult.UNKNOWN;
        Payment pay = charge(store, ref, chooser);
        if (pay == null) return StationQueue.EnqueueResult.UNKNOWN;
        StationQueue.EnqueueResult r = net.queueEnqueue(s, targetName, pay, via);
        if (r != StationQueue.EnqueueResult.ADDED) {
            refund(pay, targetName); // the queue changed in between
        } else {
            try {
                chooser.sendMessage(Texts.t("transit.fare.paid")
                        .param("price", Message.raw(pay.quantity() + " ").insert(itemName(pay.itemId()))));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Ticket: payment message not sent");
            }
        }
        return r;
    }

    /** Refunds every ticket recorded in the queue of a station that is being removed (destination names taken from its queue). */
    static void refundRemovedStation(TransitNetwork.Station removed) {
        try {
            TransitNetwork net = TransitNetwork.get();
            java.util.Map<String, String> names = new java.util.HashMap<>();
            java.util.Map<String, Payment> taken;
            synchronized (net) {
                for (String n : removed.queue) names.put(TransitNetwork.normalize(n).toLowerCase(java.util.Locale.ROOT), n);
                taken = net.takeAllPayments(removed);
            }
            for (java.util.Map.Entry<String, Payment> e : taken.entrySet()) {
                refund(e.getValue(), names.getOrDefault(e.getKey(), e.getKey()));
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Ticket: refunds of the removed station failed");
        }
    }

    static Message itemName(String itemId) {
        return Message.translation("server.items." + itemId + ".name");
    }

    // ------------------------------------------------------------------------------------------------------------
    // refunds

    private static Path file;
    private static final List<Payment> PENDING = new ArrayList<>();

    /** Gives back what was paid for a destination that will not be served. Any thread, never throws. */
    static void refund(Payment p, String destination) {
        if (p == null) return;
        try {
            World found = null;
            PlayerRef who = null;
            try {
                for (World w : Universe.get().getWorlds().values()) {
                    for (PlayerRef pr : w.getPlayerRefs()) {
                        if (p.payer().equals(pr.getUuid())) {
                            found = w;
                            who = pr;
                            break;
                        }
                    }
                    if (found != null) break;
                }
            } catch (RuntimeException | LinkageError e) {
                found = null;
            }
            if (found == null) {
                refundOffline(p);
                return;
            }
            final PlayerRef target = who;
            final Message name = Message.raw(destination == null ? "" : destination);
            found.execute(() -> {
                try {
                    giveBack(target, p, "transit.fare.refunded", "transit.fare.refundedDropped", name);
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Ticket: refund failed, noted for later");
                    refundOffline(p);
                }
            });
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Ticket: refund failed");
            refundOffline(p);
        }
    }

    /**
     * Gives back a payment to a player on the world thread of this player, with the given message keys (no destination in the
     * text). When the item cannot be given at all the refund is noted in refunds.json. Never throws.
     */
    static void refundHere(PlayerRef player, Payment p, String keyOk, String keyDropped) {
        if (p == null) return;
        try {
            giveBack(player, p, keyOk, keyDropped, null);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Refund failed, noted for later");
            refundOffline(p);
        }
    }

    /** Notes the refund in refunds.json for the next time the payer is ready. */
    static void refundOffline(Payment p) {
        synchronized (PENDING) {
            PENDING.add(p);
            save();
        }
    }

    /**
     * Gives an item to a player, drops what does not fit at their feet. True when all of it went into the inventory, false when part of it
     * was dropped. Throws only when nothing was given and the drop failed, so the caller can note it for later. World thread of the player.
     */
    static boolean giveOrDrop(Ref<EntityStore> ref, Store<EntityStore> store, String itemId, int quantity) {
        ItemStack stack = new ItemStack(itemId, quantity);
        ItemStack rest = stack;
        boolean gave = false;
        try {
            ItemStackTransaction t = Player.giveItem(stack, ref, store);
            rest = t != null ? t.getRemainder() : stack;
            gave = true;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Ticket: item not returned, dropped on the ground");
        }
        if (rest != null && !rest.isEmpty()) {
            try {
                Vector3d at = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
                BalloonManager.dropItems(store, List.of(rest),
                        new Vector3i((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z)));
            } catch (RuntimeException e) {
                if (!gave) throw e; // nothing was given: the caller notes the refund in the file
                // Part of the stack is already given: never fall back to the file (it would refund twice).
                LOGGER.at(Level.WARNING).withCause(e).log("Ticket: rest of the refund not dropped on the ground");
                Telemetry.error("transit", e, null, null);
            }
            return false;
        }
        return true;
    }

    /** Gives the item, drops what does not fit, tells the player. World thread of the player. */
    private static void giveBack(PlayerRef player, Payment p, String keyOk, String keyDropped, Message destination) {
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) throw new IllegalStateException("invalid player");
        Store<EntityStore> store = ref.getStore();
        Message msg = Texts.t(giveOrDrop(ref, store, p.itemId(), p.quantity()) ? keyOk : keyDropped);
        // The item is already given: a failure here must not send the refund to the file a second time.
        try {
            player.sendMessage(destination != null ? msg.param("name", destination) : msg);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Ticket: refund message not sent");
        }
    }

    static void loadRefunds(Path dataDir) {
        synchronized (PENDING) {
            file = dataDir.resolve("refunds.json");
            PENDING.clear();
            if (!Files.isRegularFile(file)) return;
            try {
                BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
                for (var v : doc.getArray("refunds")) {
                    try {
                        BsonDocument d = v.asDocument();
                        PENDING.add(new Payment(UUID.fromString(d.getString("player").getValue()),
                                d.getString("item").getValue(), d.getInt32("qty").getValue()));
                    } catch (RuntimeException e) {
                        LOGGER.at(Level.WARNING).withCause(e).log("Unreadable refund in refunds.json, ignored");
                    }
                }
            } catch (IOException | RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("refunds.json unreadable, renamed to .bad");
                PENDING.clear();
                try {
                    Files.move(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e2) {
                    LOGGER.at(Level.WARNING).withCause(e2).log("Cannot rename refunds.json to .bad");
                }
            }
        }
    }

    /** Removes and saves the pending refunds of a player, in the order they were noted. */
    static List<Payment> takeRefunds(UUID player) {
        synchronized (PENDING) {
            List<Payment> out = new ArrayList<>();
            PENDING.removeIf(p -> {
                if (p.payer().equals(player)) {
                    out.add(p);
                    return true;
                }
                return false;
            });
            if (!out.isEmpty()) save();
            return out;
        }
    }

    /** PlayerReadyEvent: gives every refund noted while the player was away, on the player's world thread. */
    static void onReady(Ref<EntityStore> ref) {
        try {
            if (ref == null || !ref.isValid()) return;
            UUIDComponent c = ref.getStore().getComponent(ref, UUIDComponent.getComponentType());
            if (c == null) return;
            UUID id = c.getUuid();
            World world = null;
            try {
                for (World w : Universe.get().getWorlds().values()) {
                    for (PlayerRef pr : w.getPlayerRefs()) {
                        if (id.equals(pr.getUuid())) {
                            world = w;
                            break;
                        }
                    }
                    if (world != null) break;
                }
            } catch (RuntimeException | LinkageError e) {
                world = null;
            }
            if (world == null) return; // refunds stay in the file for the next ready event
            world.execute(() -> {
                List<Payment> list = takeRefunds(id);
                if (list.isEmpty()) return;
                PlayerRef player = null;
                try {
                    Ref<EntityStore> r = ref.isValid() ? ref : null;
                    if (r != null) player = r.getStore().getComponent(r, PlayerRef.getComponentType());
                } catch (RuntimeException e) {
                    player = null;
                }
                for (Payment p : list) {
                    if (player == null) {
                        refundOffline(p);
                        continue;
                    }
                    try {
                        giveBack(player, p, "transit.fare.refundedLater", "transit.fare.refundedDropped", null);
                    } catch (RuntimeException e) {
                        LOGGER.at(Level.WARNING).withCause(e).log("Ticket: deferred refund failed, noted for later");
                        refundOffline(p);
                    }
                }
            });
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Ticket: refunds on arrival failed");
        }
    }

    /** Caller holds the PENDING lock. */
    private static void save() {
        Path f = file;
        if (f == null) return;
        try {
            BsonArray arr = new BsonArray();
            for (Payment p : PENDING) {
                BsonDocument d = new BsonDocument();
                d.put("player", new BsonString(p.payer().toString()));
                d.put("item", new BsonString(p.itemId()));
                d.put("qty", new BsonInt32(p.quantity()));
                arr.add(d);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("version", new BsonInt32(1));
            doc.put("refunds", arr);
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, doc.toJson(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write refunds.json");
        }
    }
}
