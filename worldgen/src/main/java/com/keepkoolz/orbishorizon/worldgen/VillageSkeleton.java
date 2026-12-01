package com.keepkoolz.orbishorizon.worldgen;

import java.util.SplittableRandom;

/**
 * A street layout. It paints the streets of a village on the plan grid and says along which street side each building goes.
 * The placement of the buildings, the access paths and the pruning of useless roads are the same for every layout.
 */
interface VillageSkeleton {
    /** Free blocks between a road edge and the street facade of a building, smallest and widest draw. */
    int D_MIN = 2, D_MAX = 4;
    /** Cells of a street and of a lane, access paths included. */
    int STREET_WIDTH = 5, LANE_WIDTH = 3;
    /** Blocks from the centre line of a street to its first free cell, for the two widths. */
    int STREET_REACH = 3, LANE_REACH = 2;
    /** Blocks lost along a street where another one leaves it. */
    int JUNCTION = 9;

    /**
     * What the layout needs to know about the buildings, in placement order: the facade width along the street and the depth
     * behind it, whether the building is public, and whether it goes on the square (skipped by the layout). centralAngles, for a central
     * piece with several anchors on the square, gives per rotation and per anchor the angle from the centre of the square to the anchor
     * (null otherwise): the layout aims the main street at one of them.
     */
    record Brief(boolean village, double plazaR, double[] width, double[] depth, boolean[] isPublic, boolean[] center, int limit,
                 double[][] centralAngles) {
        int count() {
            return width.length;
        }
    }

    /** A street centre line: one point per block, in blocks from the site centre, with the unit normal on its left. */
    final class Street {
        double[] x, z, nx, nz;
        int n;
        boolean closed;
        /** Blocks from the centre line to the first free cell. */
        int reach;
        /** Index of the first cell of the part that buildings may face (past the junction). */
        int mid;
    }

    /** One side of a street, scanned from a start index in one direction. */
    final class Slot {
        final Street street;
        /** 1 for the side of the left normal, -1 for the other. */
        final int side;
        /** 1 to scan towards higher indices, -1 towards lower ones. */
        final int dir;
        int cursor;
        /** First index where a house may stand (public buildings use the cursor from the start of the slot). */
        int houseFrom;
        double cap, load;
        /** True for a slot on a main street, where public buildings go first. */
        boolean main;

        Slot(Street street, int side, int dir, int start, double cap, boolean main) {
            this.street = street;
            this.side = side;
            this.dir = dir;
            this.cursor = start;
            this.cap = cap;
            this.main = main;
        }
    }

    /**
     * The slots, the slot each building prefers (-1 for none), where the entrance street ends, and the rotation index of the central piece
     * whose anchor the main street aims at (-1 without a central piece).
     */
    record Skeleton(java.util.List<Slot> slots, int[] preferred, double entryAngle, int entryIndex, int centralRotation) {
    }

    /**
     * The heading of the main street turned to the nearest anchor direction of the central piece, and the rotation that gives it: {angle,
     * rotation}. The lowest rotation, then the first anchor, wins a tie.
     */
    static double[] aimAtAnchor(double heading, double[][] angles) {
        double best = Double.MAX_VALUE, angle = heading;
        int rot = 0;
        for (int r = 0; r < angles.length; r++) {
            for (double a : angles[r]) {
                double d = Math.abs(StrictMath.IEEEremainder(a - heading, 2 * Math.PI));
                if (d < best - 1e-9) {
                    best = d;
                    angle = a;
                    rot = r;
                }
            }
        }
        return new double[] {angle, rot};
    }

    /** Paints the streets on the grid (plaza included) and assigns every building but the central one to a slot. */
    Skeleton build(PlanGrid g, SplittableRandom rnd, Brief brief);

    /** Share of the edge wobble of the square that is kept around a round central piece (the fountain, the well). */
    double ROUND_WOBBLE = 0.25;

    /** The lowest edge factor of a square painted with the given wobble (1: the irregular square, ROUND_WOBBLE: the round one). */
    static double minFactor(double wobble) {
        return 1 - 0.25 * wobble;
    }

    /**
     * Paints the small square, a disc of radius about r around the centre whose edge wobbles (wobble 1: irregular, a smaller share for
     * the round square of a central piece), and marks its cells.
     */
    static void paintPlaza(PlanGrid g, SplittableRandom rnd, double r0, double wobble) {
        double p1 = rnd.nextDouble() * 2 * Math.PI, p2 = rnd.nextDouble() * 2 * Math.PI;
        int reach = (int) Math.ceil(r0 * 1.25) + 1;
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                double th = StrictMath.atan2(dz, dx);
                double pr = r0 * (1 + wobble * (0.15 * StrictMath.sin(3 * th + p1) + 0.1 * StrictMath.sin(5 * th + p2)));
                if (StrictMath.hypot(dx, dz) <= pr && g.in(g.half + dx, g.half + dz)) {
                    g.grid[(g.half + dz) * g.side + g.half + dx] = PlanGrid.STREET;
                    g.plaza[(g.half + dz) * g.side + g.half + dx] = true;
                }
            }
        }
    }

    /**
     * A street that leaves a point in a heading and wanders: every 8 blocks the heading is redrawn within devStep of the last
     * one, kept within devMax of the first. It stops at the planned area. Nothing is painted.
     */
    static Street walk(PlanGrid g, SplittableRandom rnd, double sx, double sz, double heading, int length, double devStep,
                       double devMax, int reach) {
        Street s = new Street();
        s.reach = reach;
        s.x = new double[length + 1];
        s.z = new double[length + 1];
        s.nx = new double[length + 1];
        s.nz = new double[length + 1];
        double x = sx, z = sz, h = heading, dev = 0;
        int n = 0;
        for (int i = 0; i <= length; i++) {
            if (i > 0) {
                if (i % 8 == 0) {
                    dev = Math.max(-devMax, Math.min(devMax, dev + (rnd.nextDouble() * 2 - 1) * devStep));
                    h = heading + dev;
                }
                x += StrictMath.cos(h);
                z += StrictMath.sin(h);
            }
            if (!g.in(g.half + (int) Math.round(x), g.half + (int) Math.round(z))) {
                break;
            }
            s.x[n] = x;
            s.z[n] = z;
            s.nx[n] = -StrictMath.sin(h);
            s.nz[n] = StrictMath.cos(h);
            n++;
        }
        s.n = n;
        return s;
    }

    /** Paints the street on the grid with discs of the given width. */
    static void paint(PlanGrid g, Street s, byte value, int width) {
        for (int i = 0; i < s.n; i++) {
            g.stamp(g.half + (int) Math.round(s.x[i]), g.half + (int) Math.round(s.z[i]), value, width);
        }
    }
}
