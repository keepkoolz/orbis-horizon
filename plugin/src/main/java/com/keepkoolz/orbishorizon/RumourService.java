package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.RumourPlace;
import com.keepkoolz.orbishorizon.api.RumourSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * The rumours of the taverns: the places the clients can talk about (the structures of the game,
 * the sources registered through the API), the place drawn for a player, and the rumours each player carries.
 */
final class RumourService {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final RumourService INSTANCE = new RumourService();

    private final Map<String, RumourSource> sources = new ConcurrentHashMap<>();
    private final Set<String> failedSources = ConcurrentHashMap.newKeySet();
    private final StructureSearch structures = new StructureSearch();
    private volatile RumourStore store;
    private volatile RumourFamilies families = RumourFamilies.EMPTY;

    static RumourService get() {
        return INSTANCE;
    }

    /** Opens rumours.json in the data folder and reads the families of structures. A missing or malformed families file gives no structure, with one warning. */
    void init(Path dataDir) {
        store = new RumourStore(dataDir);
        try {
            families = RumourFamilies.load();
        } catch (Exception e) {
            families = RumourFamilies.EMPTY;
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot read %s: no structure of the game in the rumours", RumourFamilies.RESOURCE);
            Telemetry.error("rumours", e, null, "families");
        }
    }

    /** The rumours of the players. Null before {@link #init}. */
    RumourStore store() {
        return store;
    }

    void registerSource(String sourceId, RumourSource source) {
        if (sourceId != null && source != null) {
            sources.put(sourceId, source);
            failedSources.remove(sourceId);
        }
    }

    void unregisterSource(String sourceId) {
        if (sourceId != null) {
            sources.remove(sourceId);
        }
    }

    // ---- structures of the game ----

    /**
     * Starts, off every game thread, the search for the structures of the game around a tavern, once per tavern and per day. Call on
     * the thread of the world (the generator is read there). Never throws, never blocks.
     */
    void prepare(World world, String tavernId, long day, int tavernX, int tavernZ) {
        try {
            if (structures.ready(tavernId, day)) {
                return;
            }
            StructureSearch.Finder finder = null;
            try {
                finder = LocateFinder.of(world);
            } catch (RuntimeException | LinkageError e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Rumours: the generator of the world %s is out of reach", world.getName());
                Telemetry.error("rumours", e, null, "generator");
            }
            structures.start(tavernId, day, tavernX, tavernZ, families.families(), finder);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Rumours: cannot prepare the search");
            Telemetry.error("rumours", e, null, "prepare");
        }
    }

    /** True when the structures of the game around that tavern are known for that day (possibly none). */
    boolean ready(String tavernId, long day) {
        return structures.ready(tavernId, day);
    }

    // ---- the place of a player ----

    /**
     * The place a player is told about by the client of a tavern that day, or null when there is none. The same player, tavern and day
     * always give the same place while the places do not change. Call on the thread of the world, and only once {@link #ready}.
     */
    RumourPlace draw(World world, String tavernId, long day, int tavernX, int tavernZ, UUID player) {
        try {
            RumourStore s = store;
            PlayerRumours view = s == null ? PlayerRumours.EMPTY : s.view(world.getName(), player);
            List<RumourPlace> all = new ArrayList<>(structures.places(tavernId, day));
            all.addAll(externalPlaces(world, tavernX, tavernZ));
            return choose(view, tavernId, day, player, tavernX, tavernZ, all, families.weights());
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Rumours: cannot draw a place");
            Telemetry.error("rumours", e, null, "draw");
            return null;
        }
    }

    /** The places of the sources registered through the API. A source that fails gives nothing, with one warning per source. */
    private List<RumourPlace> externalPlaces(World world, int x, int z) {
        List<RumourPlace> out = new ArrayList<>();
        for (Map.Entry<String, RumourSource> e : sources.entrySet()) {
            try {
                List<RumourPlace> list = e.getValue().places(world, x, z, RumourDraw.MAX_DISTANCE);
                if (list != null) {
                    for (RumourPlace p : list) {
                        if (p != null) {
                            out.add(p);
                        }
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                if (failedSources.add(e.getKey())) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("Rumours: the source %s failed", e.getKey());
                    Telemetry.error("rumours", ex, null, "source");
                }
            }
        }
        return out;
    }

    /**
     * The present place of a rumour of a registered source, asked of each source in turn: the first answer wins. Null when no source
     * can tell, empty when a source says the place no longer exists. A source that fails gives no answer, with one warning per source.
     * Thread of the world.
     */
    java.util.Optional<RumourPlace> currentPlace(World world, String placeId) {
        for (Map.Entry<String, RumourSource> e : sources.entrySet()) {
            try {
                java.util.Optional<RumourPlace> answer = e.getValue().place(world, placeId);
                if (answer != null) {
                    return answer;
                }
            } catch (RuntimeException | LinkageError ex) {
                if (failedSources.add(e.getKey())) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("Rumours: the source %s failed", e.getKey());
                    Telemetry.error("rumours", ex, null, "source");
                }
            }
        }
        return null;
    }

    /**
     * Pure form of the draw: the places the player already carries or has checked are left out, then {@link RumourDraw#pickPlace}.
     */
    static RumourPlace choose(PlayerRumours view, String tavernId, long day, UUID player, int tavernX, int tavernZ, List<RumourPlace> places,
                              Map<String, Integer> weights) {
        Set<String> excluded = new HashSet<>();
        for (PlayerRumours.Active a : view.active()) {
            excluded.add(a.placeId());
        }
        for (PlayerRumours.Verified v : view.verified()) {
            excluded.add(v.placeId());
        }
        // A settlement the player has already come across is never told again.
        excluded.addAll(view.discovered());
        return RumourDraw.pickPlace(tavernId, day, player, tavernX, tavernZ, places, excluded, weights);
    }

    /**
     * The places of the sources registered through the API that lie within {@code radius} blocks of (x, z) or hold that point in their
     * area: the ones the player is at. A source that fails gives nothing. Thread of the world.
     */
    List<RumourPlace> placesAround(World world, int x, int z, int radius) {
        List<RumourPlace> out = new ArrayList<>();
        for (Map.Entry<String, RumourSource> e : sources.entrySet()) {
            try {
                List<RumourPlace> list = e.getValue().placesAround(world, x, z, radius);
                if (list != null) {
                    for (RumourPlace p : list) {
                        if (p != null) {
                            out.add(p);
                        }
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                if (failedSources.add(e.getKey())) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("Rumours: the source %s failed", e.getKey());
                    Telemetry.error("rumours", ex, null, "source");
                }
            }
        }
        return out;
    }

    /** Waits until the rumours handed to the writer are on disk. Called when the plugin stops. Never throws. */
    void flush() {
        RumourStore s = store;
        if (s != null) {
            s.flush();
        }
    }
}
