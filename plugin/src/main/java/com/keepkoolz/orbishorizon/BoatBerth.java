package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import org.joml.Vector3i;


/**
 * Berth geometry of the boat stations (where the skiff is put, its rotation and heading) and the column probe the
 * boat navigation reads the water with.
 */
final class BoatBerth {
    /** A column that stays unknown this long (ms) ends the wait for it. */
    static final long STALL_MS = 60_000L;
    /** Load attempts on the same missing column before giving up. */
    static final int MAX_LOAD_ATTEMPTS = 5;
    /** Hull height above the waterline when the shape cannot be read. */
    private static final int FALLBACK_HULL_HEIGHT = 6;

    private BoatBerth() {
    }

    // ---- berth geometry (pure) ----

    /** Prefab origin of the boat put at the berth of this station, world cell. */
    static Vector3i berthOrigin(TransitNetwork.Station s) {
        return StationGeometry.berthOrigin(s.quay, s.quayRotation);
    }

    /** World rotation of the boat put at the berth of this station. */
    static Rotation berthRotation(TransitNetwork.Station s) {
        return StationGeometry.berthRotation(s.quayRotation, false);
    }

    /** Heading of the boat at the berth. */
    static double berthTheta(TransitNetwork.Station s) {
        return berthRotation(s).getRadians();
    }

    /** Water surface level at the berth: the prefab layer of the waterline sits on the highest water cell. */
    static int surfaceY(TransitNetwork.Station s) {
        return berthOrigin(s).y + Deployables.STEAMBOAT_SKIFF.airship.waterlineY;
    }

    /**
     * Heights {bottom, surface, top} the column probe reads for a boat of this kind whose pivot is at height py: the lowest cell, the
     * waterline cell and the highest cell of the hull the flight tests ({@link AirshipManager.Hull}), so probe and hull agree. Without
     * a readable shape: the waterline cell, one block under it and {@link #FALLBACK_HULL_HEIGHT} above it.
     */
    static int[] range(Deployables.Kind kind, double py) {
        StructureShape shape = kind.shapeOrNull();
        if (shape == null) {
            int surface = (int) Math.floor(py + 0.5 - AirshipManager.spec(kind).pivot.y + AirshipManager.spec(kind).waterlineY);
            return new int[] {surface - 1, surface, surface + FALLBACK_HULL_HEIGHT};
        }
        AirshipManager.Hull h = AirshipManager.get().hullOf(kind, shape);
        return new int[] {h.bottomY(py), h.surfaceY(py), h.topY(py)};
    }

    /** Column navigable by an ice-breaking boat: water at the surface level and just below, nothing but breakable floe ice or air from there up to the hull top. */
    static WaterRoute.ColumnProbe probe(SectionReader[] holder, int[] range) {
        return (x, z) -> IceBreaker.column(y -> IceBreaker.kindAt(holder[0], x, y, z), range[0], range[1], range[2]);
    }
}
