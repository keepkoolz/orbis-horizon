package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.logging.Level;

/**
 * Checks the rumours on the spot: a player who comes within {@link RumourDraw#VERIFY_RADIUS} blocks of the real place has found it.
 * Once a minute per player it also looks up again the places of the rumours that come from a source of the API, which may plan, move
 * or abandon them.
 */
final class RumourWatch {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** Time between two look-ups of the places of a player, in nanoseconds. */
    static final long REFRESH_NANOS = 60_000_000_000L;
    private static final java.util.Map<java.util.UUID, Long> NEXT_REFRESH = new java.util.concurrent.ConcurrentHashMap<>();
    /** Distance in blocks within which a settlement counts as come across by the player. */
    static final int DISCOVER_RADIUS = 64;
    /** Time between two looks for the places around a player, in nanoseconds. */
    static final long DISCOVER_NANOS = 5_000_000_000L;
    /** Most players kept in {@link #NEXT_DISCOVER}: the map is emptied beyond (the players are then looked at again at once). */
    static final int MAX_TRACKED = 1024;
    private static final java.util.Map<java.util.UUID, Long> NEXT_DISCOVER = new java.util.concurrent.ConcurrentHashMap<>();

    private RumourWatch() {
    }

    /**
     * Called by the scan of the stations, once a second per world. A player without a rumour in the world costs one lock-free lookup,
     * and one look for the settlements around every {@link #DISCOVER_NANOS}.
     * Thread of the world. Never throws.
     */
    static void tick(Store<EntityStore> store, World world) {
        try {
            RumourStore rumours = RumourService.get().store();
            if (rumours == null) {
                return;
            }
            String worldName = world.getName();
            for (PlayerRef pr : world.getPlayerRefs()) {
                if (!pr.isValid()) {
                    continue;
                }
                TransformComponent t = store.getComponent(pr.getReference(), TransformComponent.getComponentType());
                if (t == null) {
                    continue;
                }
                discover(rumours, world, pr, t.getPosition().x, t.getPosition().z);
                if (!rumours.hasActive(worldName, pr.getUuid())) {
                    continue;
                }
                refresh(rumours, world, pr);
                for (PlayerRumours.Active a : rumours.view(worldName, pr.getUuid()).active()) {
                    if (RumourDraw.reached(t.getPosition().x, t.getPosition().z, a) && rumours.verify(worldName, pr.getUuid(), a.id())) {
                        StationDiscovery.showTitle(pr, Texts.t("rumour.verified"), a.name() != null
                                ? Texts.t("rumour.verifiedNamed").param("kind", RumourTexts.kindName(a.kind())).param("name", a.name())
                                : Texts.t("rumour.verifiedKind").param("kind", RumourTexts.kindName(a.kind())));
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Rumours: check on the spot failed");
            Telemetry.error("rumours", e, null, "verify");
        }
    }

    /** True once the time of the entry of the player has come, and sets the next one. The map is emptied when it grows past {@link #MAX_TRACKED}. */
    static boolean due(java.util.Map<java.util.UUID, Long> next, java.util.UUID player, long now, long every) {
        Long n = next.get(player);
        if (n != null && now - n < 0) {
            return false;
        }
        if (next.size() >= MAX_TRACKED) {
            next.clear();
        }
        next.put(player, now + every);
        return true;
    }

    /** Notes the settlements of the sources that the player is at, at most once every {@link #DISCOVER_NANOS}. */
    private static void discover(RumourStore rumours, World world, PlayerRef pr, double x, double z) {
        if (!due(NEXT_DISCOVER, pr.getUuid(), System.nanoTime(), DISCOVER_NANOS)) {
            return;
        }
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (com.keepkoolz.orbishorizon.api.RumourPlace p : RumourService.get().placesAround(world, (int) Math.floor(x), (int) Math.floor(z), DISCOVER_RADIUS)) {
            ids.add(p.id());
        }
        if (!ids.isEmpty()) {
            rumours.discover(world.getName(), pr.getUuid(), ids);
        }
    }

    /** Follows the rumours of external places of one player, at most once a minute. A moved place updates the rumour, a vanished one removes it. */
    private static void refresh(RumourStore rumours, World world, PlayerRef pr) {
        long now = System.nanoTime();
        Long next = NEXT_REFRESH.get(pr.getUuid());
        if (next != null && now - next < 0) {
            return;
        }
        NEXT_REFRESH.put(pr.getUuid(), now + REFRESH_NANOS);
        String worldName = world.getName();
        for (PlayerRumours.Active a : rumours.view(worldName, pr.getUuid()).active()) {
            if (!RumourDraw.isExternal(a.placeId())) {
                continue;
            }
            RumourDraw.Follow f = RumourDraw.follow(a, RumourService.get().currentPlace(world, a.placeId()));
            if (f instanceof RumourDraw.Move m) {
                rumours.replace(worldName, pr.getUuid(), m.rumour());
            } else if (f instanceof RumourDraw.Drop && rumours.forget(worldName, pr.getUuid(), a.id())) {
                pr.sendMessage(Texts.t("rumour.stale"));
            }
        }
    }
}
