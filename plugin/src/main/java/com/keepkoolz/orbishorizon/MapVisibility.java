package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.worldmap.UpdateWorldMapVisible;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Players whose world map is open. The client sends UpdateWorldMapVisible when the map opens or closes (the game itself
 * ignores it), and an inbound watcher keeps the set. Read from the map thread, written from the network thread.
 */
final class MapVisibility {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Set<UUID> OPEN = ConcurrentHashMap.newKeySet();
    private static PacketFilter filter;
    private static volatile boolean errorLogged;

    private MapVisibility() {}

    /** Registers the inbound watcher of UpdateWorldMapVisible. */
    static synchronized void start() {
        if (filter != null) {
            return;
        }
        filter = PacketAdapters.registerInbound((PlayerPacketWatcher) (pr, packet) -> {
            try {
                if (packet instanceof UpdateWorldMapVisible v) {
                    set(pr.getUuid(), v.visible);
                }
            } catch (Throwable e) {
                if (!errorLogged) {
                    errorLogged = true;
                    LOGGER.at(Level.WARNING).withCause(e).log("World map visibility not tracked");
                }
                Telemetry.error("map.visibility", e, null, null);
            }
        });
    }

    /** Removes the watcher and forgets every player. */
    static synchronized void stop() {
        if (filter != null) {
            try {
                PacketAdapters.deregisterInbound(filter);
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("World map visibility filter not removed");
            }
            filter = null;
        }
        OPEN.clear();
    }

    /** Records that the player's world map is open or closed. */
    static void set(UUID player, boolean open) {
        if (player == null) {
            return;
        }
        if (open) {
            OPEN.add(player);
        } else {
            OPEN.remove(player);
        }
    }

    static boolean isOpen(UUID player) {
        return player != null && OPEN.contains(player);
    }

    /** Called when the player disconnects. */
    static void forget(UUID player) {
        if (player != null) {
            OPEN.remove(player);
        }
    }
}
