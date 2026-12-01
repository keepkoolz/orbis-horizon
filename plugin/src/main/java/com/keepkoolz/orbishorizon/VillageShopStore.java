package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.builtin.adventure.shop.barter.BarterShopAsset;
import com.hypixel.hytale.builtin.adventure.shop.barter.BarterTrade;
import com.hypixel.hytale.logger.HytaleLogger;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.bson.BsonValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Stock of the shops of the villages, one per merchant place (village-shops.json): the seed that draws the pool trades, what is left
 * of each trade and the next restock. The trades themselves come from the shop asset and the seed. The text is prepared under the lock
 * and written by {@link BackgroundJsonFile}.
 */
final class VillageShopStore {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String FILE_NAME = "village-shops.json";

    /** Stock of one shop. {@code stock} is a copy. */
    record State(long seed, int[] stock, Instant nextRestock) {
    }

    private static final class Rec {
        long seed;
        int[] stock;
        Instant next;
        /** Id of the shop asset the stock was made for, null in a record written before the id was kept. */
        String shop;
    }

    /** Per world, per place id. */
    private static final Map<String, Map<String, Rec>> WORLDS = new HashMap<>();
    private static BackgroundJsonFile writer;

    private VillageShopStore() {
    }

    /** Reads village-shops.json from the data directory. A malformed record is skipped and the others are kept. An unreadable file is copied to village-shops.json.bad before the next save replaces it. */
    static synchronized void init(Path dataDir) {
        WORLDS.clear();
        Path file = dataDir.resolve(FILE_NAME);
        writer = new BackgroundJsonFile(file, "OrbisHorizon-VillageShops-Save");
        if (!Files.exists(file)) {
            return;
        }
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            BsonDocument worlds = doc.containsKey("worlds") && doc.get("worlds").isDocument() ? doc.getDocument("worlds") : new BsonDocument();
            for (Map.Entry<String, BsonValue> we : worlds.entrySet()) {
                if (!we.getValue().isDocument()) {
                    LOGGER.at(Level.WARNING).log("Skipped malformed world %s in %s", we.getKey(), FILE_NAME);
                    continue;
                }
                Map<String, Rec> places = new LinkedHashMap<>();
                for (Map.Entry<String, BsonValue> pe : we.getValue().asDocument().entrySet()) {
                    try {
                        places.put(pe.getKey(), read(pe.getValue().asDocument()));
                    } catch (RuntimeException e) {
                        LOGGER.at(Level.WARNING).log("Skipped malformed shop %s of world %s in %s", pe.getKey(), we.getKey(), FILE_NAME);
                    }
                }
                WORLDS.put(we.getKey(), places);
            }
        } catch (Exception e) {
            WORLDS.clear();
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot read %s, a copy is kept as %s.bad", FILE_NAME, FILE_NAME);
            Telemetry.error("residents", e, null, "load");
            BackgroundJsonFile.keepUnreadable(file);
        }
    }

    private static Rec read(BsonDocument d) {
        Rec r = new Rec();
        r.seed = d.getNumber("seed").longValue();
        BsonArray stock = d.getArray("stock");
        r.stock = new int[stock.size()];
        for (int i = 0; i < r.stock.length; i++) {
            r.stock[i] = Math.max(0, stock.get(i).asNumber().intValue());
        }
        r.next = Instant.ofEpochSecond(d.getNumber("next").longValue());
        r.shop = d.containsKey("shop") && d.get("shop").isString() ? d.getString("shop").getValue() : null;
        return r;
    }

    /** The stock of a shop, created at its first look and restocked when {@code now} has reached its next restock. */
    static synchronized State current(String world, String placeId, BarterShopAsset asset, Instant now) {
        Rec r = ensure(world, placeId, asset, now);
        return new State(r.seed, r.stock.clone(), r.next);
    }

    /** Takes {@code qty} of a trade. False, and nothing changes, when fewer are left. */
    static synchronized boolean take(String world, String placeId, BarterShopAsset asset, int index, int qty, Instant now) {
        Rec r = ensure(world, placeId, asset, now);
        if (qty <= 0 || index < 0 || index >= r.stock.length || r.stock[index] < qty) {
            return false;
        }
        r.stock[index] -= qty;
        save();
        return true;
    }

    /** Puts back what {@link #take} took, never above the maximum stock of the trade. */
    static synchronized void giveBack(String world, String placeId, BarterShopAsset asset, int index, int qty, Instant now) {
        Rec r = ensure(world, placeId, asset, now);
        BarterTrade[] trades = VillageShopLogic.resolve(asset, r.seed);
        if (qty <= 0 || index < 0 || index >= r.stock.length || index >= trades.length) {
            return;
        }
        r.stock[index] = Math.min(trades[index].getMaxStock(), r.stock[index] + qty);
        save();
    }

    /** Forgets the shops of a settlement (its place ids start with the settlement id and ":"). */
    static synchronized void forget(String world, String settlementId) {
        Map<String, Rec> places = WORLDS.get(world);
        if (places == null) {
            return;
        }
        String prefix = settlementId + ":";
        boolean changed = false;
        for (Iterator<String> it = places.keySet().iterator(); it.hasNext(); ) {
            if (it.next().startsWith(prefix)) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    /** Waits until the text handed so far is written. Called when the plugin stops. Never throws. */
    static void flush() {
        BackgroundJsonFile f;
        synchronized (VillageShopStore.class) {
            f = writer;
        }
        if (f != null) {
            f.flush();
        }
    }

    private static Rec ensure(String world, String placeId, BarterShopAsset asset, Instant now) {
        Map<String, Rec> places = WORLDS.computeIfAbsent(world, k -> new LinkedHashMap<>());
        Rec r = places.get(placeId);
        int interval = asset.getRefreshInterval() == null ? 0 : asset.getRefreshInterval().getDays();
        if (r == null || VillageShopLogic.restockDue(r.next, now, interval)) {
            r = fresh(asset, now);
            places.put(placeId, r);
            save();
        } else {
            BarterTrade[] trades = VillageShopLogic.resolve(asset, r.seed);
            if (r.stock.length != trades.length || !Objects.equals(r.shop, asset.getId())) {
                // The shop asset changed under the stock (another asset for the place, or other trades): start the day again.
                r.stock = maxStock(trades);
                r.shop = asset.getId();
                save();
            }
        }
        return r;
    }

    private static Rec fresh(BarterShopAsset asset, Instant now) {
        Rec r = new Rec();
        r.shop = asset.getId();
        r.seed = ThreadLocalRandom.current().nextLong();
        r.stock = maxStock(VillageShopLogic.resolve(asset, r.seed));
        r.next = asset.getRefreshInterval() == null ? Instant.MAX
                : VillageShopLogic.nextRestock(now, asset.getRefreshInterval().getDays(), asset.getRestockHour());
        return r;
    }

    private static int[] maxStock(BarterTrade[] trades) {
        int[] out = new int[trades.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = trades[i].getMaxStock();
        }
        return out;
    }

    /** Called with the lock held: builds the text, then hands it to the writer. */
    private static void save() {
        BackgroundJsonFile f = writer;
        if (f == null) {
            return;
        }
        try {
            BsonDocument worlds = new BsonDocument();
            for (Map.Entry<String, Map<String, Rec>> we : WORLDS.entrySet()) {
                BsonDocument places = new BsonDocument();
                for (Map.Entry<String, Rec> pe : we.getValue().entrySet()) {
                    BsonArray stock = new BsonArray();
                    for (int s : pe.getValue().stock) {
                        stock.add(new BsonInt32(s));
                    }
                    BsonDocument d = new BsonDocument();
                    d.put("seed", new BsonInt64(pe.getValue().seed));
                    d.put("stock", stock);
                    d.put("next", new BsonInt64(pe.getValue().next.getEpochSecond()));
                    if (pe.getValue().shop != null) {
                        d.put("shop", new BsonString(pe.getValue().shop));
                    }
                    places.put(pe.getKey(), d);
                }
                worlds.put(we.getKey(), places);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("worlds", worlds);
            f.enqueue(doc.toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot prepare %s", FILE_NAME);
            Telemetry.error("residents", e, null, "save");
        }
    }
}
