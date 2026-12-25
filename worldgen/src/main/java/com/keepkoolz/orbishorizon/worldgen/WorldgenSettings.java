package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.logging.Level;

/** The generation settings, stored in worldgen-settings.json of the data folder. A change that makes abandoned stations eligible again takes them up. */
final class WorldgenSettings {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Object LOCK = new Object();
    private static volatile boolean enabled = true;
    private static volatile boolean oldTerrain = false;
    private static volatile boolean villages = true;
    private static volatile int villageChance = 100;
    private static volatile WorldFilter filter = WorldFilter.ALL;
    private static volatile Path file;

    /** Which worlds the generation runs in: the mode (all, only or except) and the names it applies to, read together. */
    private record WorldFilter(String mode, List<String> names) {
        static final WorldFilter ALL = new WorldFilter("all", List.of());
    }

    private WorldgenSettings() {
    }

    /**
     * Reads dir/worldgen-settings.json. Missing: reads the two keys of legacyDir/transit-settings.json (a missing key keeps its
     * default) and writes the new file. An unreadable old file gives the defaults in memory and writes nothing, so the next start
     * tries again. An unreadable new file gives the defaults and is kept as .bad.
     */
    static void load(Path dir, Path legacyDir) {
        synchronized (LOCK) {
            file = dir.resolve("worldgen-settings.json");
            enabled = true;
            oldTerrain = false;
            villages = true;
            villageChance = 100;
            filter = WorldFilter.ALL;
            if (Files.isRegularFile(file)) {
                try {
                    String json = Files.readString(file, StandardCharsets.UTF_8);
                    read(json);
                    readVillages(json);
                    readRarityAndWorlds(json);
                } catch (IOException | RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("worldgen-settings.json unreadable, default settings");
                    enabled = true;
                    oldTerrain = false;
                    villages = true;
                    villageChance = 100;
                    filter = WorldFilter.ALL;
                    try {
                        Files.move(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e2) {
                        LOGGER.at(Level.WARNING).withCause(e2).log("Cannot rename worldgen-settings.json to .bad");
                    }
                    // The defaults are written so that an old setting of transit-settings.json does not come back at the next start.
                    save();
                }
                return;
            }
            Path legacy = legacyDir == null ? null : legacyDir.resolve("transit-settings.json");
            if (legacy != null && Files.isRegularFile(legacy)) {
                try {
                    read(Files.readString(legacy, StandardCharsets.UTF_8));
                } catch (IOException | RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("transit-settings.json unreadable, default generation settings");
                    enabled = true;
                    oldTerrain = false;
                    return;
                }
            }
            save();
        }
    }

    /** Reads the two keys of a settings document, a missing key keeping its default. */
    private static void read(String json) {
        BsonDocument doc = BsonDocument.parse(json);
        enabled = !doc.containsKey("worldgenEnabled") || doc.getBoolean("worldgenEnabled").getValue();
        oldTerrain = doc.containsKey("worldgenOldTerrain") && doc.getBoolean("worldgenOldTerrain").getValue();
    }

    /** Reads the key worldgenVillages of the new file only; an absent key reads true. */
    private static void readVillages(String json) {
        BsonDocument doc = BsonDocument.parse(json);
        villages = !doc.containsKey("worldgenVillages") || doc.getBoolean("worldgenVillages").getValue();
    }

    /**
     * Reads the village chance (0 to 100, clamped) and the world filter from the new file only. An absent key or a value of the
     * wrong type keeps its default, an unknown mode reads as all.
     */
    private static void readRarityAndWorlds(String json) {
        BsonDocument doc = BsonDocument.parse(json);
        BsonValue chance = doc.get("worldgenVillageChance");
        if (chance != null && chance.isNumber()) {
            villageChance = (int) Math.max(0, Math.min(100, chance.asNumber().doubleValue()));
        }
        BsonValue mode = doc.get("worldgenWorldMode");
        String m = mode != null && mode.isString() ? worldModeOf(mode.asString().getValue()) : null;
        List<String> names = new ArrayList<>();
        BsonValue list = doc.get("worldgenWorlds");
        if (list != null && list.isArray()) {
            for (BsonValue v : list.asArray()) {
                if (v.isString()) {
                    String name = v.asString().getValue().trim();
                    if (!name.isEmpty() && !holds(names, name)) {
                        names.add(name);
                    }
                }
            }
        }
        filter = new WorldFilter(m == null ? "all" : m, List.copyOf(names));
    }

    private static void save() {
        Path f = file;
        if (f == null) return;
        try {
            BsonDocument doc = new BsonDocument();
            doc.put("worldgenEnabled", new BsonBoolean(enabled));
            doc.put("worldgenOldTerrain", new BsonBoolean(oldTerrain));
            doc.put("worldgenVillages", new BsonBoolean(villages));
            doc.put("worldgenVillageChance", new BsonInt32(villageChance));
            WorldFilter current = filter;
            doc.put("worldgenWorldMode", new BsonString(current.mode()));
            BsonArray names = new BsonArray();
            current.names().forEach(n -> names.add(new BsonString(n)));
            doc.put("worldgenWorlds", names);
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, doc.toJson(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write worldgen-settings.json");
        }
    }

    /** Whether stations are generated with the world. */
    static boolean enabled() {
        return enabled;
    }

    /** Whether stations may also be generated on terrain explored before the mod generated stations. */
    static boolean oldTerrain() {
        return oldTerrain;
    }

    /** Whether villages and hamlets are generated with the world. */
    static boolean villages() {
        return villages;
    }

    /** The share of land cells, in percent, that try a village or a hamlet when they are planned. */
    static int villageChance() {
        return villageChance;
    }

    /** Saves the village chance, brought back into 0 to 100. */
    static void setVillageChance(int percent) {
        synchronized (LOCK) {
            villageChance = Math.max(0, Math.min(100, percent));
            save();
        }
    }

    /** The world mode: all, only (the listed worlds) or except (every world but the listed ones). */
    static String worldMode() {
        return filter.mode();
    }

    /** The listed world names, in the order they were added. */
    static List<String> worlds() {
        return filter.names();
    }

    /** The world mode a word names (all, only or except, any case), or null. */
    static String worldModeOf(String word) {
        String m = word == null ? "" : word.trim().toLowerCase(java.util.Locale.ROOT);
        return m.equals("all") || m.equals("only") || m.equals("except") ? m : null;
    }

    /** Whether generation runs in the named world: switched on, and the world passes the list. */
    static boolean generatesIn(String worldName) {
        WorldFilter current = filter;
        return enabled && passes(current.mode(), current.names(), worldName);
    }

    /** Whether the named world passes the mode and list, names compared ignoring case. */
    static boolean passes(String mode, Collection<String> names, String worldName) {
        return switch (mode) {
            case "only" -> holds(names, worldName);
            case "except" -> !holds(names, worldName);
            default -> true;
        };
    }

    private static boolean holds(Collection<String> names, String worldName) {
        return names.stream().anyMatch(n -> n.equalsIgnoreCase(worldName));
    }

    /** Saves the world mode (an unknown word changes nothing) and takes up the abandoned entries when old terrain is allowed. */
    static void setWorldMode(String word) {
        String mode = worldModeOf(word);
        if (mode == null) return;
        boolean revive;
        synchronized (LOCK) {
            revive = oldTerrain && !mode.equals(filter.mode());
            filter = new WorldFilter(mode, filter.names());
            save();
        }
        if (revive) {
            GenerationListener.reviveAll();
        }
    }

    /** Adds a world to the list, loaded or not. False when the name is blank or already listed. */
    static boolean addWorld(String worldName) {
        String name = worldName == null ? "" : worldName.trim();
        boolean revive;
        synchronized (LOCK) {
            if (name.isEmpty() || holds(filter.names(), name)) return false;
            List<String> names = new ArrayList<>(filter.names());
            names.add(name);
            filter = new WorldFilter(filter.mode(), List.copyOf(names));
            save();
            revive = oldTerrain;
        }
        if (revive) {
            GenerationListener.reviveAll();
        }
        return true;
    }

    /** Takes a world off the list. False when it is not listed. */
    static boolean removeWorld(String worldName) {
        String name = worldName == null ? "" : worldName.trim();
        boolean revive;
        synchronized (LOCK) {
            List<String> names = new ArrayList<>(filter.names());
            if (!names.removeIf(n -> n.equalsIgnoreCase(name))) return false;
            filter = new WorldFilter(filter.mode(), List.copyOf(names));
            save();
            revive = oldTerrain;
        }
        if (revive) {
            GenerationListener.reviveAll();
        }
        return true;
    }

    /** Saves the villages setting. */
    static void setVillages(boolean on) {
        synchronized (LOCK) {
            villages = on;
            save();
        }
        WorldgenApi.setPilotHiringInTaverns(on);
    }

    /** Saves the setting and, when it goes from off to on with old terrain allowed, takes up the abandoned entries. */
    static void setEnabled(boolean on) {
        boolean revive;
        synchronized (LOCK) {
            revive = reviveOnEnable(enabled, on, oldTerrain);
            enabled = on;
            save();
        }
        if (revive) {
            GenerationListener.reviveAll();
        }
    }

    /** Saves the setting and, when it goes from off to on, takes up the abandoned entries of every world. */
    static void setOldTerrain(boolean on) {
        boolean revive;
        synchronized (LOCK) {
            revive = reviveOnOldTerrain(oldTerrain, on);
            oldTerrain = on;
            save();
        }
        if (revive) {
            GenerationListener.reviveAll();
        }
    }

    /** Whether turning generation on takes up the abandoned entries: only from off to on with old terrain allowed. */
    static boolean reviveOnEnable(boolean wasEnabled, boolean nowEnabled, boolean oldTerrain) {
        return !wasEnabled && nowEnabled && oldTerrain;
    }

    /** Whether allowing old terrain takes up the abandoned entries: only when it goes from off to on. */
    static boolean reviveOnOldTerrain(boolean wasOld, boolean nowOld) {
        return !wasOld && nowOld;
    }
}
