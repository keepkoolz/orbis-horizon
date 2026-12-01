package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.StationKinds;

import java.util.ArrayList;
import java.util.List;

/**
 * The room a hamlet or a village without station leaves a station, and a station leaves them: they may stand next to a station, but nothing they write (footprints, plot margins and fade,
 * roads, access paths, trees) comes within POSITION blocks of the position of the station or within FOOTPRINT blocks of the structure
 * of the station, whichever is stricter. Pure: the extent of the structures is given.
 */
final class StationClearance {
    /** Least distance, in blocks, from the position of a station to anything a hamlet writes. */
    static final int POSITION = 40;
    /** Least gap, in blocks, between the structure of a station and anything a hamlet writes. */
    static final int FOOTPRINT = 12;
    /** Half-extent used for a kind whose structure cannot be measured: larger than any station. */
    private static final int FALLBACK_HALF = 40;

    private StationClearance() {
    }

    /** A station: its position and the half-extent of the square around it that its structure fits in. */
    record Station(int x, int z, int half) {
    }

    /** The stations at the positions {x, z} of the two kinds, each with the half-extent of its structure. */
    static List<Station> of(List<int[]> air, List<int[]> boat) {
        List<Station> out = new ArrayList<>();
        if (air.isEmpty() && boat.isEmpty()) {
            return out;
        }
        int airHalf = half(StationKinds.AIR);
        for (int[] p : air) {
            out.add(new Station(p[0], p[1], airHalf));
        }
        if (!boat.isEmpty()) {
            int boatHalf = half(StationKinds.BOAT);
            for (int[] p : boat) {
                out.add(new Station(p[0], p[1], boatHalf));
            }
        }
        return out;
    }

    /** The reach of the structure of a kind from its position, over the four rotations; a safe value when it cannot be measured. */
    static int half(String kind) {
        try {
            int half = 0;
            for (Rotation r : new Rotation[] {Rotation.None, Rotation.Ninety, Rotation.OneEighty, Rotation.TwoSeventy}) {
                int[] box = GenerationListener.footprintBox(kind, 0, 0, r);
                half = Math.max(half, Math.max(Math.max(Math.abs(box[0]), Math.abs(box[1])), Math.max(Math.abs(box[2]), Math.abs(box[3]))));
                if (StationKinds.AIR.equals(kind)) {
                    // stations built with the player prefab keep their own box
                    int[] old = GenerationListener.footprintBox(kind, LoneStation.legacy(), 0, 0, r);
                    half = Math.max(half, Math.max(Math.max(Math.abs(old[0]), Math.abs(old[1])), Math.max(Math.abs(old[2]), Math.abs(old[3]))));
                }
            }
            return half;
        } catch (RuntimeException | LinkageError e) {
            return FALLBACK_HALF;
        }
    }

    /** True when the point is within POSITION blocks of the position of one of the stations. */
    static boolean near(List<Station> stations, int x, int z) {
        long r2 = (long) POSITION * POSITION;
        for (Station s : stations) {
            long dx = s.x() - x, dz = s.z() - z;
            if (dx * dx + dz * dz < r2) {
                return true;
            }
        }
        return false;
    }

    /** True when the box (inclusive bounds) keeps its room from the station. */
    static boolean clear(int minX, int maxX, int minZ, int maxZ, Station s) {
        long dx = Math.max(Math.max(minX - s.x(), s.x() - maxX), 0);
        long dz = Math.max(Math.max(minZ - s.z(), s.z() - maxZ), 0);
        if (dx * dx + dz * dz < (long) POSITION * POSITION) {
            return false;
        }
        int gx = Math.max(Math.max(minX - (s.x() + s.half()), (s.x() - s.half()) - maxX), 0);
        int gz = Math.max(Math.max(minZ - (s.z() + s.half()), (s.z() - s.half()) - maxZ), 0);
        return Math.max(gx, gz) >= FOOTPRINT;
    }

    /**
     * True when no cell a plan writes comes too close to a station: each building footprint and each road cell, widened by the reach of
     * its writes (PlotGround.REACH), and so every tree (VillageTrees keeps its canopy inside that reach).
     */
    static boolean clear(VillagePlan plan, List<Station> stations) {
        int reach = PlotGround.REACH;
        for (Station s : stations) {
            if (clear(plan.minX(), plan.maxX(), plan.minZ(), plan.maxZ(), s)) {
                continue;
            }
            for (VillagePlan.Placed b : plan.buildings()) {
                if (!clear(b.minX() - reach, b.maxX() + reach, b.minZ() - reach, b.maxZ() + reach, s)) {
                    return false;
                }
            }
            for (VillagePlan.RoadCell c : plan.roads()) {
                if (!clear(c.x() - reach, c.x() + reach, c.z() - reach, c.z() + reach, s)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * A settlement that keeps its room from the stations planned after it: a hamlet or a village without station of a registry entry.
     * plan is its layout, or null when it is not in memory (then the square of the given reach around its position stands for it).
     */
    record Settlement(int x, int z, VillagePlan plan, int reach) {
    }

    /** True when a station whose structure fits in the square of half-extent half around (x, z) keeps its room from the settlement. */
    static boolean clear(Settlement settlement, int x, int z, int half) {
        Station s = new Station(x, z, half);
        VillagePlan plan = settlement.plan();
        if (plan == null) {
            int r = settlement.reach();
            return clear(settlement.x() - r, settlement.x() + r, settlement.z() - r, settlement.z() + r, s);
        }
        return clear(plan, List.of(s));
    }

    /** True when a station at (x, z), its structure within half blocks of the position, keeps its room from every settlement. */
    static boolean clear(List<Settlement> settlements, int x, int z, int half) {
        for (Settlement s : settlements) {
            if (!clear(s, x, z, half)) {
                return false;
            }
        }
        return true;
    }

    /** True when no cell a plan writes (footprints and road cells widened by PlotGround.REACH) touches the box (inclusive bounds). */
    static boolean avoids(VillagePlan plan, int minX, int maxX, int minZ, int maxZ) {
        int reach = PlotGround.REACH;
        for (VillagePlan.Placed b : plan.buildings()) {
            if (b.maxX() + reach >= minX && b.minX() - reach <= maxX && b.maxZ() + reach >= minZ && b.minZ() - reach <= maxZ) {
                return false;
            }
        }
        for (VillagePlan.RoadCell c : plan.roads()) {
            if (c.x() + reach >= minX && c.x() - reach <= maxX && c.z() + reach >= minZ && c.z() - reach <= maxZ) {
                return false;
            }
        }
        return true;
    }
}
