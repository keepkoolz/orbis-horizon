package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.bson.BsonValue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Villages and hamlets known to each player, per world, those shared with every player of a world, and the barkeepers that
 * already greeted a player. A settlement is identified by its id (kind and cell). Kept in known-settlements.json in the plugin
 * data directory.
 */
final class KnownSettlements {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final KnownSettlements INSTANCE = new KnownSettlements();

    /** Settlements known personally, by world then player. */
    private final Map<String, Map<UUID, Set<String>>> personal = new HashMap<>();
    /** Settlements known to everyone, by world. */
    private final Map<String, Set<String>> shared = new HashMap<>();
    /** Settlements whose barkeeper already greeted the player, by world then player. */
    private final Map<String, Map<UUID, Set<String>>> greeted = new HashMap<>();
    private volatile Path file;

    static KnownSettlements get() {
        return INSTANCE;
    }

    // ---- pure core (tested) ----

    /** True if the player knows the settlement: discovered by him or shared (when sharing is on). */
    synchronized boolean known(String world, UUID player, String id) {
        return known(world, player, id, TransitSettings.markerSharing());
    }

    /** Pure form of known: shared settlements count only when includeShared is true. Nothing stored is changed. */
    synchronized boolean known(String world, UUID player, String id, boolean includeShared) {
        Set<String> s = shared.get(world);
        if (includeShared && s != null && s.contains(id)) {
            return true;
        }
        return knownPersonally(world, player, id);
    }

    /** True if the player discovered the settlement himself (shared ones do not count). */
    synchronized boolean knownPersonally(String world, UUID player, String id) {
        return contains(personal, world, player, id);
    }

    /** True if the settlement is shared with every player of the world. */
    synchronized boolean isShared(String world, String id) {
        Set<String> s = shared.get(world);
        return s != null && s.contains(id);
    }

    /** Adds the settlement to the player's own list. True only the first time. */
    synchronized boolean add(String world, UUID player, String id) {
        return personal.computeIfAbsent(world, k -> new HashMap<>()).computeIfAbsent(player, k -> new HashSet<>()).add(id);
    }

    /** Shares the settlement with every player of the world. True only the first time. */
    synchronized boolean share(String world, String id) {
        return shared.computeIfAbsent(world, k -> new HashSet<>()).add(id);
    }

    /** Records that the barkeeper of the settlement greeted the player. True only the first time. */
    synchronized boolean greet(String world, UUID player, String id) {
        return greeted.computeIfAbsent(world, k -> new HashMap<>()).computeIfAbsent(player, k -> new HashSet<>()).add(id);
    }

    /** Forgets everything recorded for the world. True if something was forgotten. */
    synchronized boolean forgetWorld(String world) {
        boolean any = personal.remove(world) != null;
        any |= shared.remove(world) != null;
        any |= greeted.remove(world) != null;
        return any;
    }

    private static boolean contains(Map<String, Map<UUID, Set<String>>> map, String world, UUID player, String id) {
        Map<UUID, Set<String>> w = map.get(world);
        Set<String> p = w == null ? null : w.get(player);
        return p != null && p.contains(id);
    }

    synchronized BsonDocument toBson() {
        BsonDocument doc = new BsonDocument();
        doc.put("players", perPlayerToBson(personal));
        BsonDocument sharedDoc = new BsonDocument();
        for (Map.Entry<String, Set<String>> w : shared.entrySet()) {
            sharedDoc.put(w.getKey(), idsToBson(w.getValue()));
        }
        doc.put("shared", sharedDoc);
        doc.put("greeted", perPlayerToBson(greeted));
        return doc;
    }

    private static BsonDocument perPlayerToBson(Map<String, Map<UUID, Set<String>>> map) {
        BsonDocument out = new BsonDocument();
        for (Map.Entry<String, Map<UUID, Set<String>>> w : map.entrySet()) {
            BsonDocument players = new BsonDocument();
            for (Map.Entry<UUID, Set<String>> p : w.getValue().entrySet()) {
                players.put(p.getKey().toString(), idsToBson(p.getValue()));
            }
            out.put(w.getKey(), players);
        }
        return out;
    }

    private static BsonArray idsToBson(Set<String> ids) {
        BsonArray arr = new BsonArray();
        for (String id : ids) {
            arr.add(new BsonString(id));
        }
        return arr;
    }

    /**
     * Replaces the content with the document's. A section of the wrong type throws, the caller treats the file as unreadable. Inside a
     * section, a world or player entry of the wrong type is skipped and the others are kept.
     */
    synchronized void fromBson(BsonDocument doc) {
        personal.clear();
        shared.clear();
        greeted.clear();
        if (doc == null) {
            return;
        }
        perPlayerFromBson(doc, "players", personal);
        perPlayerFromBson(doc, "greeted", greeted);
        if (doc.containsKey("shared")) {
            for (Map.Entry<String, BsonValue> w : doc.getDocument("shared").entrySet()) {
                try {
                    shared.computeIfAbsent(w.getKey(), k -> new HashSet<>()).addAll(idsFromBson(w.getValue().asArray()));
                } catch (RuntimeException e) {
                    // skipped
                }
            }
        }
    }

    private static void perPlayerFromBson(BsonDocument doc, String key, Map<String, Map<UUID, Set<String>>> into) {
        if (!doc.containsKey(key)) {
            return;
        }
        for (Map.Entry<String, BsonValue> w : doc.getDocument(key).entrySet()) {
            BsonDocument players;
            try {
                players = w.getValue().asDocument();
            } catch (RuntimeException e) {
                continue; // a world entry of the wrong type is skipped
            }
            for (Map.Entry<String, BsonValue> p : players.entrySet()) {
                try {
                    UUID player = UUID.fromString(p.getKey());
                    Set<String> ids = idsFromBson(p.getValue().asArray());
                    into.computeIfAbsent(w.getKey(), k -> new HashMap<>()).computeIfAbsent(player, k -> new HashSet<>()).addAll(ids);
                } catch (RuntimeException e) {
                    // a player entry of the wrong type is skipped
                }
            }
        }
    }

    private static Set<String> idsFromBson(BsonArray arr) {
        Set<String> out = new HashSet<>();
        for (BsonValue v : arr) {
            if (v.isString()) {
                out.add(v.asString().getValue());
            }
        }
        return out;
    }

    // ---- file ----

    /** Reads known-settlements.json. Missing: empty. Unreadable: empty, the file is renamed .bad. Never throws. */
    synchronized void load(Path dataDir) {
        personal.clear();
        shared.clear();
        greeted.clear();
        try {
            file = dataDir.resolve("known-settlements.json");
            if (!Files.isRegularFile(file)) {
                return;
            }
            fromBson(BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("known-settlements.json unreadable, known settlements forgotten");
            personal.clear();
            shared.clear();
            greeted.clear();
            try {
                if (file != null && Files.isRegularFile(file)) {
                    Files.move(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException | RuntimeException e2) {
                LOGGER.at(Level.WARNING).withCause(e2).log("Cannot rename known-settlements.json to .bad");
            }
        }
    }

    static void init(Path dataDir) {
        INSTANCE.load(dataDir);
    }

    /** Atomic write (tmp file then rename). Never throws. */
    synchronized void save() {
        Path f = file;
        if (f == null) {
            return;
        }
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, toBson().toJson(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write known-settlements.json");
        }
    }

    /** Adds the settlement to the player's list and saves. True only the first time. */
    static boolean learn(String world, UUID player, String id) {
        boolean added = INSTANCE.add(world, player, id);
        if (added) {
            INSTANCE.save();
        }
        return added;
    }
}
