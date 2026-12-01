package com.keepkoolz.orbishorizon;

import java.util.List;

/**
 * Whether a player already occupies the seat or the bed a resident would take. The game puts a player who mounts a block on the
 * mount point itself (BlockMountAPI.mountOnBlock sets the position of the player to the point and adds a MountedComponent that
 * refers to the block), so a player mounted on a block and standing on the point of a seat is the one sitting there. Pure.
 */
final class SeatOccupancy {
    /** Horizontal distance in blocks between a mounted player and a mount point within which the point is taken. */
    static final double RADIUS = 0.5;
    /** Vertical distance in blocks within which the point is taken. */
    static final double HEIGHT = 1.0;

    /** What a resident does with its place. */
    enum Choice { SIT, STAND_BESIDE, REMOVE }

    private SeatOccupancy() {
    }

    /** True when one of the points {x, y, z} of the players mounted on a block lies on the mount point (sx, sy, sz). */
    static boolean taken(double sx, double sy, double sz, List<double[]> mountedPlayers) {
        for (double[] p : mountedPlayers) {
            double dx = p[0] - sx, dz = p[2] - sz;
            if (dx * dx + dz * dz <= RADIUS * RADIUS && Math.abs(p[1] - sy) <= HEIGHT) {
                return true;
            }
        }
        return false;
    }

    /**
     * What a resident does: sits on a free seat, stands on the free cell beside a seat a player occupies, and is removed like for an
     * empty place when the seat is taken and no cell is free beside it.
     */
    static Choice choose(boolean taken, boolean freeCellBeside) {
        if (!taken) {
            return Choice.SIT;
        }
        return freeCellBeside ? Choice.STAND_BESIDE : Choice.REMOVE;
    }
}
