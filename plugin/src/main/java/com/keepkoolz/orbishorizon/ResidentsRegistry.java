package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.bson.BsonValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persistent link between the places of generated settlements and their resident entities (residents.json).
 * A place is keyed by its identifier, or by the identifier and ":" and the index for the nth client of a place.
 * The text is prepared under the lock of the registry and written by {@link BackgroundJsonFile}.
 */
final class ResidentsRegistry {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String FILE_NAME = "residents.json";

    private static final class Place {
        UUID uuid;
        Long hiredDay;
        /** Game second at which the animal of the place was found dead, or null. */
        Long diedAt;
        /** True when the villager of the place left for good: it is never created again. */
        boolean departed;
    }

    private static final class WorldData {
        final Map<String, Place> places = new LinkedHashMap<>();
        final Set<UUID> forgotten = new HashSet<>();
    }

    private static final Map<String, WorldData> WORLDS = new HashMap<>();
    private static BackgroundJsonFile writer;

    private ResidentsRegistry() {
    }

    /** Reads residents.json from the data directory. A malformed record is skipped and the others are kept. An unreadable file is copied to residents.json.bad before the next save replaces it. */
    static synchronized void init(Path dataDir) {
        WORLDS.clear();
        Path file = dataDir.resolve(FILE_NAME);
        writer = new BackgroundJsonFile(file, "OrbisHorizon-Residents-Save");
        if (!Files.exists(file)) {
            return;
        }
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            BsonDocument worlds = doc.containsKey("worlds") && doc.get("worlds").isDocument() ? doc.getDocument("worlds") : new BsonDocument();
            for (Map.Entry<String, BsonValue> we : worlds.entrySet()) {
                try {
                    if (we.getValue().isDocument()) {
                        WORLDS.put(we.getKey(), readWorld(we.getKey(), we.getValue().asDocument()));
                    }
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Skipped malformed world %s in %s", we.getKey(), FILE_NAME);
                }
            }
        } catch (Exception e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot read %s, a copy is kept as %s.bad", FILE_NAME, FILE_NAME);
            Telemetry.error("residents", e, null, "load");
            BackgroundJsonFile.keepUnreadable(file);
        }
    }

    private static WorldData readWorld(String world, BsonDocument d) {
        WorldData data = new WorldData();
        if (d.containsKey("places") && d.get("places").isDocument()) {
            for (Map.Entry<String, BsonValue> pe : d.getDocument("places").entrySet()) {
                try {
                    BsonDocument pd = pe.getValue().asDocument();
                    Place p = new Place();
                    if (pd.containsKey("uuid")) {
                        p.uuid = UUID.fromString(pd.getString("uuid").getValue());
                    }
                    if (pd.containsKey("hiredDay")) {
                        p.hiredDay = pd.getNumber("hiredDay").longValue();
                    }
                    if (pd.containsKey("diedAt")) {
                        p.diedAt = pd.getNumber("diedAt").longValue();
                    }
                    if (pd.containsKey("departed")) {
                        p.departed = pd.getBoolean("departed").getValue();
                    }
                    data.places.put(pe.getKey(), p);
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).log("Skipped malformed place %s of world %s in %s", pe.getKey(), world, FILE_NAME);
                }
            }
        }
        if (d.containsKey("forgotten") && d.get("forgotten").isArray()) {
            for (BsonValue v : d.getArray("forgotten")) {
                try {
                    data.forgotten.add(UUID.fromString(v.asString().getValue()));
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).log("Skipped malformed forgotten entry of world %s in %s", world, FILE_NAME);
                }
            }
        }
        return data;
    }

    static synchronized UUID uuid(String world, String key) {
        WorldData w = WORLDS.get(world);
        Place p = w == null ? null : w.places.get(key);
        return p == null ? null : p.uuid;
    }

    /** Records the entity of a place. A null id erases it. */
    static synchronized void setUuid(String world, String key, UUID id) {
        if (id == null) {
            WorldData w = WORLDS.get(world);
            Place p = w == null ? null : w.places.get(key);
            if (p == null) {
                return;
            }
            p.uuid = null;
            if (p.hiredDay == null && p.diedAt == null && !p.departed) {
                w.places.remove(key);
            }
        } else {
            place(world, key).uuid = id;
        }
        save();
    }

    /** Game second at which the animal of a place was found dead, or null. */
    static synchronized Long diedAt(String world, String key) {
        WorldData w = WORLDS.get(world);
        Place p = w == null ? null : w.places.get(key);
        return p == null ? null : p.diedAt;
    }

    /** Records the death of the animal of a place: its time is kept, its entity leaves the place and goes to the forgotten list. */
    static synchronized void markDead(String world, String key, UUID gone, long gameSecond) {
        WorldData w = WORLDS.computeIfAbsent(world, k -> new WorldData());
        Place p = place(world, key);
        p.diedAt = gameSecond;
        p.uuid = null;
        if (gone != null) {
            w.forgotten.add(gone);
        }
        save();
    }

    /** Erases the death time of a place. */
    static synchronized void clearDeath(String world, String key) {
        WorldData w = WORLDS.get(world);
        Place p = w == null ? null : w.places.get(key);
        if (p == null || p.diedAt == null) {
            return;
        }
        p.diedAt = null;
        if (p.uuid == null && p.hiredDay == null) {
            w.places.remove(key);
        }
        save();
    }

    static synchronized Long hiredDay(String world, String placeId) {
        WorldData w = WORLDS.get(world);
        Place p = w == null ? null : w.places.get(placeId);
        return p == null ? null : p.hiredDay;
    }

    static synchronized void setHiredDay(String world, String placeId, long day) {
        place(world, placeId).hiredDay = day;
        save();
    }

    /** True when the villager of a place left for good. */
    static synchronized boolean departed(String world, String placeId) {
        WorldData w = WORLDS.get(world);
        Place p = w == null ? null : w.places.get(placeId);
        return p != null && p.departed;
    }

    /**
     * Records that the villager of a place left for good. The mark is kept until the settlement is forgotten, whatever
     * {@link #retainPlaces} keeps, so that an incomplete declaration never brings the villager back. The entity of the place, if any,
     * stays recorded: the examination (or {@code removeNow}) removes it.
     */
    static synchronized void setDeparted(String world, String placeId) {
        place(world, placeId).departed = true;
        save();
    }

    /** Puts an entity in the forgotten list: it is removed as soon as it is loaded. */
    static synchronized void forgetEntity(String world, UUID id) {
        if (world == null || id == null) {
            return;
        }
        if (WORLDS.computeIfAbsent(world, k -> new WorldData()).forgotten.add(id)) {
            save();
        }
    }

    /** Erases the places of a settlement and keeps their entities in the forgotten list until they are cleared. */
    static synchronized void forget(String world, String settlementId) {
        WorldData w = WORLDS.get(world);
        if (w == null) {
            return;
        }
        String prefix = settlementId + ":";
        boolean changed = false;
        for (Iterator<Map.Entry<String, Place>> it = w.places.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Place> e = it.next();
            if (e.getKey().startsWith(prefix)) {
                if (e.getValue().uuid != null) {
                    w.forgotten.add(e.getValue().uuid);
                }
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    /**
     * Keeps only the places of a settlement that still exist: the entity of any other place of the settlement goes to the forgotten list
     * (a renumbered seat leaves its old client behind). The hiring day of a place is kept.
     */
    static synchronized void retainPlaces(String world, String settlementId, Set<String> keys) {
        WorldData w = WORLDS.get(world);
        if (w == null) {
            return;
        }
        String prefix = settlementId + ":";
        boolean changed = false;
        for (Iterator<Map.Entry<String, Place>> it = w.places.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Place> e = it.next();
            if (!e.getKey().startsWith(prefix) || keys.contains(e.getKey())) {
                continue;
            }
            Place p = e.getValue();
            if (p.uuid != null) {
                w.forgotten.add(p.uuid);
                p.uuid = null;
                changed = true;
            }
            if (p.hiredDay == null && !p.departed) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    static synchronized Set<UUID> forgotten(String world) {
        WorldData w = WORLDS.get(world);
        return w == null ? Set.of() : Set.copyOf(w.forgotten);
    }

    static synchronized void clearForgotten(String world, UUID id) {
        WorldData w = WORLDS.get(world);
        if (w != null && w.forgotten.remove(id)) {
            save();
        }
    }

    /** Waits until the text handed so far is written. Called when the plugin stops. Never throws. */
    static void flush() {
        BackgroundJsonFile f;
        synchronized (ResidentsRegistry.class) {
            f = writer;
        }
        if (f != null) {
            f.flush();
        }
    }

    private static Place place(String world, String key) {
        return WORLDS.computeIfAbsent(world, k -> new WorldData()).places.computeIfAbsent(key, k -> new Place());
    }

    /** Called with the lock of the registry held: builds the text, then hands it to the writer. */
    private static void save() {
        BackgroundJsonFile f = writer;
        if (f == null) {
            return;
        }
        try {
            BsonDocument worlds = new BsonDocument();
            for (Map.Entry<String, WorldData> we : WORLDS.entrySet()) {
                BsonDocument places = new BsonDocument();
                for (Map.Entry<String, Place> pe : we.getValue().places.entrySet()) {
                    BsonDocument pd = new BsonDocument();
                    if (pe.getValue().uuid != null) pd.put("uuid", new BsonString(pe.getValue().uuid.toString()));
                    if (pe.getValue().hiredDay != null) pd.put("hiredDay", new BsonInt64(pe.getValue().hiredDay));
                    if (pe.getValue().diedAt != null) pd.put("diedAt", new BsonInt64(pe.getValue().diedAt));
                    if (pe.getValue().departed) pd.put("departed", BsonBoolean.TRUE);
                    places.put(pe.getKey(), pd);
                }
                BsonArray forgotten = new BsonArray();
                for (UUID u : we.getValue().forgotten) {
                    forgotten.add(new BsonString(u.toString()));
                }
                BsonDocument wd = new BsonDocument();
                wd.put("places", places);
                wd.put("forgotten", forgotten);
                worlds.put(we.getKey(), wd);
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
