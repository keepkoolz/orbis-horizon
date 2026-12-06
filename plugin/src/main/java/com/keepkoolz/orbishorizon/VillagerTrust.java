package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persistent trust of the villagers of generated settlements towards players (villager-trust.json). A villager trusts a player
 * after {@link #THRESHOLD} orders filled on as many different game days. A place is keyed by the identifier of the villager.
 * The text is prepared under the lock of the registry and written by {@link BackgroundJsonFile}.
 */
final class VillagerTrust {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String FILE_NAME = "villager-trust.json";
    private static final String ZONE = "village-order";

    /** Orders filled, on different days, before a villager trusts a player. */
    static final int THRESHOLD = 3;

    /** Orders filled by one player for one villager, the day of the last one and whether trust is earned. */
    record Progress(int count, long lastDay, boolean trusted) {
        static final Progress NONE = new Progress(0, Long.MIN_VALUE, false);
    }

    private static final Map<String, Map<String, Map<UUID, Progress>>> WORLDS = new HashMap<>();
    private static BackgroundJsonFile writer;

    private VillagerTrust() {
    }

    /** True when the player may fill an order on that game day: trust is not earned yet and no order was filled today. */
    static boolean mayDeliver(Progress p, long day) {
        return !p.trusted() && p.lastDay() != day;
    }

    /** The progress after an order filled on that day. */
    static Progress next(Progress p, long day) {
        int count = p.count() + 1;
        return new Progress(count, day, count >= THRESHOLD);
    }

    /** Reads villager-trust.json from the data directory. A malformed record is skipped and the others are kept. */
    static synchronized void init(Path dataDir) {
        WORLDS.clear();
        Path file = dataDir.resolve(FILE_NAME);
        writer = new BackgroundJsonFile(file, "OrbisHorizon-Trust-Save");
        if (!Files.exists(file)) {
            return;
        }
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            BsonDocument worlds = doc.containsKey("worlds") && doc.get("worlds").isDocument() ? doc.getDocument("worlds") : new BsonDocument();
            boolean skipped = false;
            for (Map.Entry<String, BsonValue> we : worlds.entrySet()) {
                if (!we.getValue().isDocument()) {
                    skipped = true;
                    continue;
                }
                Map<String, Map<UUID, Progress>> places = new LinkedHashMap<>();
                for (Map.Entry<String, BsonValue> pe : we.getValue().asDocument().entrySet()) {
                    if (!pe.getValue().isDocument()) {
                        skipped = true;
                        continue;
                    }
                    Map<UUID, Progress> players = new LinkedHashMap<>();
                    for (Map.Entry<String, BsonValue> le : pe.getValue().asDocument().entrySet()) {
                        try {
                            BsonDocument d = le.getValue().asDocument();
                            players.put(UUID.fromString(le.getKey()),
                                    new Progress(d.getNumber("count").intValue(), d.getNumber("lastDay").longValue(), d.getBoolean("trusted").getValue()));
                        } catch (RuntimeException e) {
                            skipped = true;
                            LOGGER.at(Level.WARNING).log("Skipped malformed record %s of place %s in %s", le.getKey(), pe.getKey(), FILE_NAME);
                        }
                    }
                    if (!players.isEmpty()) {
                        places.put(pe.getKey(), players);
                    }
                }
                WORLDS.put(we.getKey(), places);
            }
            if (skipped) {
                BackgroundJsonFile.keepUnreadable(file);
            }
        } catch (Exception e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot read %s, a copy is kept as %s.bad", FILE_NAME, FILE_NAME);
            Telemetry.error(ZONE, e, null, "load");
            BackgroundJsonFile.keepUnreadable(file);
        }
    }

    /** Waits until the text handed so far is written. Called when the plugin stops. Never throws. */
    static void flush() {
        BackgroundJsonFile f;
        synchronized (VillagerTrust.class) {
            f = writer;
        }
        if (f != null) {
            f.flush();
        }
    }

    static synchronized Progress progress(String world, String placeId, UUID player) {
        Map<String, Map<UUID, Progress>> places = WORLDS.get(world);
        Map<UUID, Progress> players = places == null ? null : places.get(placeId);
        Progress p = players == null ? null : players.get(player);
        return p == null ? Progress.NONE : p;
    }

    static synchronized boolean trusted(String world, String placeId, UUID player) {
        return progress(world, placeId, player).trusted();
    }

    /** Records an order filled on that game day and returns the new progress, or the unchanged one when {@link #mayDeliver} is false. */
    static synchronized Progress recordDelivery(String world, String placeId, UUID player, long day) {
        Progress old = progress(world, placeId, player);
        if (!mayDeliver(old, day)) {
            return old;
        }
        Progress now = next(old, day);
        WORLDS.computeIfAbsent(world, k -> new LinkedHashMap<>()).computeIfAbsent(placeId, k -> new LinkedHashMap<>()).put(player, now);
        save();
        return now;
    }

    /** Erases the trust earned for the villagers of a settlement. */
    static synchronized void forget(String world, String settlementId) {
        Map<String, Map<UUID, Progress>> places = WORLDS.get(world);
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

    /** Called with the lock of the registry held: builds the text, then hands it to the writer. */
    private static void save() {
        BackgroundJsonFile f = writer;
        if (f == null) {
            return;
        }
        try {
            BsonDocument worlds = new BsonDocument();
            for (Map.Entry<String, Map<String, Map<UUID, Progress>>> we : WORLDS.entrySet()) {
                BsonDocument wd = new BsonDocument();
                for (Map.Entry<String, Map<UUID, Progress>> pe : we.getValue().entrySet()) {
                    BsonDocument pd = new BsonDocument();
                    for (Map.Entry<UUID, Progress> le : pe.getValue().entrySet()) {
                        BsonDocument d = new BsonDocument();
                        d.put("count", new BsonInt32(le.getValue().count()));
                        d.put("lastDay", new BsonInt64(le.getValue().lastDay()));
                        d.put("trusted", BsonBoolean.valueOf(le.getValue().trusted()));
                        pd.put(le.getKey().toString(), d);
                    }
                    wd.put(pe.getKey(), pd);
                }
                worlds.put(we.getKey(), wd);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("version", new BsonInt32(1));
            doc.put("worlds", worlds);
            f.enqueue(doc.toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot prepare %s", FILE_NAME);
            Telemetry.error(ZONE, e, null, "save");
        }
    }
}
