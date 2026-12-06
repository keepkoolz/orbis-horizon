package com.keepkoolz.orbishorizon;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The one place each player follows on the compass, in memory only. A followed marker is sent even while the world map is
 * closed and at any distance, so it stays on the compass with its name, and the game's own selection of it (client side only)
 * survives. Read from the map thread, written from the world thread and the disconnect handler.
 */
final class CompassFollow {
    /** A followed marker: the world, the marker id and the name of the place (for the chat message). */
    record Target(String world, String markerId, String name) {
        boolean matches(String otherWorld, String otherMarkerId) {
            return world != null && world.equals(otherWorld) && markerId != null && markerId.equals(otherMarkerId);
        }
    }

    private static final Map<UUID, Target> TARGETS = new ConcurrentHashMap<>();

    /** Marker ids per player whose menu must be sent again: the map tracker does not compare menus of a marker it already sent. */
    private static final Map<UUID, Set<String>> REFRESH = new ConcurrentHashMap<>();

    private CompassFollow() {}

    /** Marks these markers so the provider sends them again in full the next time it adds them. Null ids are ignored. */
    static void refreshLater(UUID player, String... ids) {
        if (player == null || ids == null) {
            return;
        }
        for (String id : ids) {
            if (id != null) {
                REFRESH.computeIfAbsent(player, k -> ConcurrentHashMap.newKeySet()).add(id);
            }
        }
    }

    /** True, and the mark removed, when this marker was waiting to be sent again. One lookup when nothing is pending. */
    static boolean takeRefresh(UUID player, String id) {
        Set<String> pending = player == null || id == null ? null : REFRESH.get(player);
        return pending != null && pending.remove(id);
    }

    /** Marker id of a station, as the station provider builds it. */
    static String stationId(int x, int y, int z) {
        return StationMarkerProvider.PROVIDER_ID + ":" + x + "," + y + "," + z;
    }

    /** Marker id of a village or hamlet, as the settlement provider builds it. */
    static String settlementId(String settlementId) {
        return SettlementMarkerProvider.PROVIDER_ID + ":" + settlementId;
    }

    /** Translation key of the follow menu entry, or of the stop entry when the marker is already followed. */
    static String menuKey(boolean followed) {
        return followed ? "server.orbis_horizon.map.menu.unfollow" : "server.orbis_horizon.map.menu.follow";
    }

    /** Command of that menu entry: the stop command when followed, else the given follow command. */
    static String menuCommand(boolean followed, String followCommand) {
        return followed ? unfollowCommand() : followCommand;
    }

    /** Command run by the menu entry that follows the station at this origin (lower case, no leading slash). */
    static String followStationCommand(int x, int y, int z) {
        return "orbishorizon map followstation " + x + " " + y + " " + z;
    }

    /** Command run by the menu entry that follows the place centred at (x, z). */
    static String followSettlementCommand(int x, int z) {
        return "orbishorizon map followsettlement " + x + " " + z;
    }

    /** Command run by the menu entry that stops following. */
    static String unfollowCommand() {
        return "orbishorizon map unfollow";
    }

    /** Follows this target and returns the one followed before, or null. */
    static Target follow(UUID player, Target target) {
        return player == null || target == null ? null : TARGETS.put(player, target);
    }

    /** Stops following and returns the target that was followed, or null. */
    static Target unfollow(UUID player) {
        return player == null ? null : TARGETS.remove(player);
    }

    static boolean isFollowed(UUID player, String world, String markerId) {
        Target t = player == null ? null : TARGETS.get(player);
        return t != null && t.matches(world, markerId);
    }

    /** Stops following when this marker is the followed one. Returns true when it was. */
    static boolean clearIfFollowed(UUID player, String world, String markerId) {
        if (player == null) {
            return false;
        }
        boolean[] cleared = {false};
        TARGETS.computeIfPresent(player, (k, t) -> {
            if (t.matches(world, markerId)) {
                cleared[0] = true;
                return null;
            }
            return t;
        });
        return cleared[0];
    }

    /** Called when the player disconnects. */
    static void forget(UUID player) {
        if (player != null) {
            TARGETS.remove(player);
            REFRESH.remove(player);
        }
    }

    /** Forgets every player (plugin stop). */
    static void clearAll() {
        TARGETS.clear();
        REFRESH.clear();
    }
}
