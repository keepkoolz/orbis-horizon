package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.bson.BsonValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * The rumours of every player, per world (rumours.json). Each player keeps one immutable {@link PlayerRumours}: a change replaces it
 * atomically and {@link #view} reads it without a lock, from any thread (the map provider reads it on the thread of the map). The text
 * is written by {@link BackgroundJsonFile}.
 */
final class RumourStore {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String FILE_NAME = "rumours.json";

    private final Map<String, Map<UUID, PlayerRumours>> worlds = new ConcurrentHashMap<>();
    private final BackgroundJsonFile writer;

    /** Reads rumours.json from the folder. A malformed entry is skipped and the others are kept. An unreadable file is copied to rumours.json.bad before the next save replaces it. */
    RumourStore(Path dataDir) {
        Path file = dataDir.resolve(FILE_NAME);
        writer = new BackgroundJsonFile(file, "OrbisHorizon-Rumours-Save");
        if (!Files.exists(file)) {
            return;
        }
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            BsonDocument ws = doc.containsKey("worlds") && doc.get("worlds").isDocument() ? doc.getDocument("worlds") : new BsonDocument();
            for (Map.Entry<String, BsonValue> we : ws.entrySet()) {
                if (!we.getValue().isDocument()) {
                    continue;
                }
                Map<UUID, PlayerRumours> players = new ConcurrentHashMap<>();
                for (Map.Entry<String, BsonValue> pe : we.getValue().asDocument().entrySet()) {
                    try {
                        players.put(UUID.fromString(pe.getKey()), readPlayer(pe.getValue().asDocument()));
                    } catch (RuntimeException e) {
                        LOGGER.at(Level.WARNING).log("Skipped malformed player %s of world %s in %s", pe.getKey(), we.getKey(), FILE_NAME);
                    }
                }
                worlds.put(we.getKey(), players);
            }
        } catch (Exception e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot read %s, a copy is kept as %s.bad", FILE_NAME, FILE_NAME);
            Telemetry.error("rumours", e, null, "load");
            BackgroundJsonFile.keepUnreadable(file);
        }
    }

    // ---- reading ----

    /** The rumours of a player: never null, never changes after the call. Lock-free, callable from any thread. */
    PlayerRumours view(String world, UUID player) {
        Map<UUID, PlayerRumours> w = worlds.get(world);
        PlayerRumours p = w == null ? null : w.get(player);
        return p == null ? PlayerRumours.EMPTY : p;
    }

    /** True when the player has at least one rumour being checked in the world. Lock-free. */
    boolean hasActive(String world, UUID player) {
        return !view(world, player).active().isEmpty();
    }

    /** True when the player has a rumour being checked or a memory still shown in the world. Lock-free. */
    boolean hasAny(String world, UUID player) {
        return view(world, player).hasVisible();
    }

    // ---- changes (callers on the thread of the world) ----

    /** The reason a tavern refuses to give a player this rumour, or null when it may. */
    PlayerRumours.Refusal refusalFromTavern(String world, UUID player, String tavernId, long day, String placeId) {
        return view(world, player).refusalFromTavern(tavernId, day, placeId);
    }

    /** Adds a rumour told by a tavern and notes the tavern for that day. Null when added, else the reason it is refused (nothing changes). */
    synchronized PlayerRumours.Refusal addFromTavern(String world, UUID player, PlayerRumours.Active rumour, String tavernId, long day) {
        PlayerRumours now = view(world, player);
        PlayerRumours.Refusal refusal = now.refusalFromTavern(tavernId, day, rumour.placeId());
        if (refusal != null) {
            return refusal;
        }
        put(world, player, now.withHeard(rumour, tavernId, day));
        return null;
    }

    /** Gives a player the copy of a shared rumour. Null when added, else the reason it is refused (full, already being checked or checked). */
    synchronized PlayerRumours.Refusal receive(String world, UUID player, PlayerRumours.Active copy) {
        PlayerRumours now = view(world, player);
        PlayerRumours.Refusal refusal = now.refusal(copy.placeId());
        if (refusal != null) {
            return refusal;
        }
        put(world, player, now.with(copy));
        return null;
    }

    /** Forgets the rumour of that id. True when there was one. */
    synchronized boolean forget(String world, UUID player, String id) {
        PlayerRumours now = view(world, player);
        PlayerRumours next = now.without(id);
        if (next == now) {
            return false;
        }
        put(world, player, next);
        return true;
    }

    /** Replaces the rumour of the same id by that one (its place moved). True when there was one. */
    synchronized boolean replace(String world, UUID player, PlayerRumours.Active rumour) {
        PlayerRumours now = view(world, player);
        if (now.activeById(rumour.id()) == null) {
            return false;
        }
        put(world, player, now.withReplaced(rumour));
        return true;
    }

    /** Moves the rumour of that id to the memories. True when there was one. */
    synchronized boolean verify(String world, UUID player, String id) {
        PlayerRumours now = view(world, player);
        PlayerRumours next = now.verifiedAs(id);
        if (next == now) {
            return false;
        }
        put(world, player, next);
        return true;
    }

    /** Erases the memory of that place from the journal: it stays known, so it is never told again. True when there was a shown one. */
    synchronized boolean hideMemory(String world, UUID player, String placeId) {
        PlayerRumours now = view(world, player);
        PlayerRumours next = now.withMemoryHidden(placeId);
        if (next == now) {
            return false;
        }
        put(world, player, next);
        return true;
    }

    /** Notes the places of a source of the API that the player has come across. True when at least one was new. */
    synchronized boolean discover(String world, UUID player, Iterable<String> placeIds) {
        PlayerRumours now = view(world, player);
        PlayerRumours next = now.withDiscovered(placeIds);
        if (next == now) {
            return false;
        }
        put(world, player, next);
        return true;
    }

    /** Waits until the text handed so far is written. Called when the plugin stops. Never throws. */
    void flush() {
        writer.flush();
    }

    private void put(String world, UUID player, PlayerRumours value) {
        worlds.computeIfAbsent(world, k -> new ConcurrentHashMap<>()).put(player, value);
        save();
    }

    // ---- file ----

    private static PlayerRumours readPlayer(BsonDocument d) {
        List<PlayerRumours.Active> active = new ArrayList<>();
        if (d.containsKey("active") && d.get("active").isArray()) {
            for (BsonValue v : d.getArray("active")) {
                try {
                    if (active.size() < PlayerRumours.MAX_ACTIVE) {
                        active.add(readActive(v.asDocument()));
                    }
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).log("Skipped a malformed active rumour in %s", FILE_NAME);
                }
            }
        }
        List<PlayerRumours.Verified> verified = new ArrayList<>();
        if (d.containsKey("verified") && d.get("verified").isArray()) {
            for (BsonValue v : d.getArray("verified")) {
                try {
                    verified.add(readVerified(v.asDocument()));
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).log("Skipped a malformed verified rumour in %s", FILE_NAME);
                }
            }
        }
        Map<String, Long> heard = new HashMap<>();
        if (d.containsKey("heard") && d.get("heard").isDocument()) {
            for (Map.Entry<String, BsonValue> e : d.getDocument("heard").entrySet()) {
                try {
                    heard.put(e.getKey(), e.getValue().asNumber().longValue());
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).log("Skipped a malformed tavern day in %s", FILE_NAME);
                }
            }
        }
        java.util.Set<String> discovered = new java.util.LinkedHashSet<>();
        if (d.containsKey("discovered") && d.get("discovered").isArray()) {
            for (BsonValue v : d.getArray("discovered")) {
                if (v.isString()) {
                    discovered.add(v.asString().getValue());
                }
            }
        }
        return new PlayerRumours(active, verified, heard, discovered);
    }

    private static PlayerRumours.Active readActive(BsonDocument d) {
        return new PlayerRumours.Active(d.getString("id").getValue(), d.getString("placeId").getValue(), d.getString("kind").getValue(),
                optString(d, "name"), d.getNumber("x").intValue(), d.getNumber("y").intValue(), d.getNumber("z").intValue(),
                d.getBoolean("precise").getValue(), d.getNumber("cx").intValue(), d.getNumber("cz").intValue(),
                d.getString("teller").getValue(), d.getNumber("day").longValue(), optString(d, "sharedBy"));
    }

    private static PlayerRumours.Verified readVerified(BsonDocument d) {
        return new PlayerRumours.Verified(d.getString("placeId").getValue(), d.getString("kind").getValue(), optString(d, "name"),
                d.getNumber("x").intValue(), d.getNumber("y").intValue(), d.getNumber("z").intValue(), d.getString("teller").getValue(),
                optString(d, "sharedBy"), d.getNumber("day").longValue(),
                d.containsKey("hidden") && d.get("hidden").isBoolean() && d.getBoolean("hidden").getValue());
    }

    private static String optString(BsonDocument d, String key) {
        return d.containsKey(key) && d.get(key).isString() ? d.getString(key).getValue() : null;
    }

    private static void putString(BsonDocument d, String key, String value) {
        if (value != null) {
            d.put(key, new BsonString(value));
        }
    }

    /** Called with the lock of the store held: builds the text, then hands it to the writer. */
    private void save() {
        try {
            BsonDocument ws = new BsonDocument();
            for (Map.Entry<String, Map<UUID, PlayerRumours>> we : worlds.entrySet()) {
                BsonDocument players = new BsonDocument();
                for (Map.Entry<UUID, PlayerRumours> pe : we.getValue().entrySet()) {
                    PlayerRumours p = pe.getValue();
                    BsonDocument pd = new BsonDocument();
                    BsonArray active = new BsonArray();
                    for (PlayerRumours.Active a : p.active()) {
                        BsonDocument ad = new BsonDocument();
                        ad.put("id", new BsonString(a.id()));
                        ad.put("placeId", new BsonString(a.placeId()));
                        ad.put("kind", new BsonString(a.kind()));
                        putString(ad, "name", a.name());
                        ad.put("x", new BsonInt32(a.x()));
                        ad.put("y", new BsonInt32(a.y()));
                        ad.put("z", new BsonInt32(a.z()));
                        ad.put("precise", BsonBoolean.valueOf(a.precise()));
                        ad.put("cx", new BsonInt32(a.cx()));
                        ad.put("cz", new BsonInt32(a.cz()));
                        ad.put("teller", new BsonString(a.teller()));
                        ad.put("day", new BsonInt64(a.day()));
                        putString(ad, "sharedBy", a.sharedBy());
                        active.add(ad);
                    }
                    BsonArray verified = new BsonArray();
                    for (PlayerRumours.Verified v : p.verified()) {
                        BsonDocument vd = new BsonDocument();
                        vd.put("placeId", new BsonString(v.placeId()));
                        vd.put("kind", new BsonString(v.kind()));
                        putString(vd, "name", v.name());
                        vd.put("x", new BsonInt32(v.x()));
                        vd.put("y", new BsonInt32(v.y()));
                        vd.put("z", new BsonInt32(v.z()));
                        vd.put("teller", new BsonString(v.teller()));
                        putString(vd, "sharedBy", v.sharedBy());
                        vd.put("day", new BsonInt64(v.day()));
                        if (v.hidden()) {
                            vd.put("hidden", BsonBoolean.TRUE);
                        }
                        verified.add(vd);
                    }
                    BsonDocument heard = new BsonDocument();
                    for (Map.Entry<String, Long> h : p.heard().entrySet()) {
                        heard.put(h.getKey(), new BsonInt64(h.getValue()));
                    }
                    pd.put("active", active);
                    pd.put("verified", verified);
                    pd.put("heard", heard);
                    if (!p.discovered().isEmpty()) {
                        BsonArray discovered = new BsonArray();
                        for (String id : p.discovered()) {
                            discovered.add(new BsonString(id));
                        }
                        pd.put("discovered", discovered);
                    }
                    players.put(pe.getKey().toString(), pd);
                }
                ws.put(we.getKey(), players);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("worlds", ws);
            writer.enqueue(doc.toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot prepare %s", FILE_NAME);
            Telemetry.error("rumours", e, null, "save");
        }
    }
}
