package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import org.joml.Vector3d;

import java.util.logging.Level;

/**
 * Compass range of the station and settlement markers. The compass draws every marker the client has, so while the world map
 * is closed a marker more than {@link #RANGE} blocks away from the player (horizontally), or whose place the player is already
 * at, is not sent at all. While the map is open every marker is sent.
 */
final class CompassRange {
    /** Horizontal distance in blocks up to which a marker is drawn on the compass (included). */
    static final double RANGE = 512;
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static volatile boolean errorLogged;

    private CompassRange() {}

    /** True when the marker point (mx, mz) is within {@link #RANGE} blocks of the player (px, pz), horizontally. */
    static boolean onCompass(double px, double pz, double mx, double mz) {
        double dx = mx - px;
        double dz = mz - pz;
        return dx * dx + dz * dz <= RANGE * RANGE;
    }

    /** True when the compass icon is hidden: the player is at the place, or the point (mx, mz) is out of range. */
    static boolean hidden(double px, double pz, double mx, double mz, boolean here) {
        return here || !onCompass(px, pz, mx, mz);
    }

    /** Position of the player, or null when it cannot be read. Safe on the map thread (no Store access). */
    static Vector3d viewer(Player player) {
        try {
            var ref = player.getPlayerRef();
            var transform = ref == null ? null : ref.getTransform();
            return transform == null ? null : transform.getPosition();
        } catch (RuntimeException e) {
            if (!errorLogged) {
                errorLogged = true;
                LOGGER.at(Level.WARNING).withCause(e).log("Player position unreadable for the compass range");
            }
            Telemetry.error("map.compass", e, null, null);
            return null;
        }
    }

    /**
     * True when the marker must be sent: the world map is open, the viewer position is unknown, the marker is followed and the
     * player is not at the place yet, or {@link #hidden} says no.
     */
    static boolean send(boolean mapOpen, Vector3d viewer, double mx, double mz, boolean here, boolean followed) {
        return mapOpen || viewer == null || (followed && !here) || !hidden(viewer.x, viewer.z, mx, mz, here);
    }
}
