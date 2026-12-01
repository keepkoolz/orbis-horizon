package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * A main street that wanders through the middle of the site and passes a small square, with side lanes that leave it at irregular
 * angles and spacing. Public buildings go along the main street next to the square, houses further out and along the lanes, all of
 * them on both sides of their street. A hamlet has the main street alone, with a cross street through the square from four buildings.
 */
final class StreetSkeleton implements VillageSkeleton {
    /** Blocks that a street runs past the buildings at its end, so that their whole facade has a street in front. */
    private static final int END_PAD = 10;
    private final boolean hamlet;

    StreetSkeleton(boolean hamlet) {
        this.hamlet = hamlet;
    }

    @Override
    public Skeleton build(PlanGrid g, SplittableRandom rnd, Brief b) {
        int n = b.count();
        int hosted = 0;
        double total = 0;
        for (int i = 0; i < n; i++) {
            if (!b.center()[i]) {
                hosted++;
                total += b.width()[i] + 2;
            }
        }
        int lanes = hamlet ? 0 : hosted <= 6 ? 2 : hosted <= 10 ? 3 : 4;
        boolean cross = hamlet && hosted >= 4;
        double s0 = b.plazaR() * 1.25 + 3;
        VillageSkeleton.paintPlaza(g, rnd, b.plazaR(), b.centralAngles() != null ? VillageSkeleton.ROUND_WOBBLE : 1);

        // per-side length of a main arm so that all the sides together take the buildings with some room to spare
        double need = 1.2 * total + JUNCTION * lanes;
        double per = 4 + (cross ? 4 * 0.6 : 0) + lanes * 2 * 0.75;
        double lm = Math.max(14, Math.min(need / per, b.limit() - 2 - s0));
        double heading = rnd.nextDouble() * 2 * Math.PI;
        int centralRotation = -1;
        if (b.centralAngles() != null) {
            // a central piece on the square: the main street leaves it through one anchor and comes back through the opposite side
            double[] aim = VillageSkeleton.aimAtAnchor(heading, b.centralAngles());
            heading = aim[0];
            centralRotation = (int) aim[1];
        }
        int lenA = (int) (s0 + lm * (0.9 + 0.2 * rnd.nextDouble())) + END_PAD, lenB = (int) (s0 + lm * (0.9 + 0.2 * rnd.nextDouble())) + END_PAD;
        Street armA = VillageSkeleton.walk(g, rnd, 0, 0, heading, lenA, Math.toRadians(10), Math.toRadians(30), STREET_REACH);
        Street armB = VillageSkeleton.walk(g, rnd, 0, 0, heading + Math.PI, lenB, Math.toRadians(10), Math.toRadians(30), STREET_REACH);
        List<Slot> slots = new ArrayList<>();
        List<Street> mains = new ArrayList<>(List.of(armA, armB));
        List<Street> crossArms = new ArrayList<>();
        if (cross) {
            double ch = heading + Math.PI / 2 + (rnd.nextDouble() * 2 - 1) * Math.toRadians(20);
            int len = (int) (s0 + lm * 0.6) + END_PAD;
            crossArms.add(VillageSkeleton.walk(g, rnd, 0, 0, ch, len, Math.toRadians(10), Math.toRadians(25), STREET_REACH));
            crossArms.add(VillageSkeleton.walk(g, rnd, 0, 0, ch + Math.PI, len, Math.toRadians(10), Math.toRadians(25), STREET_REACH));
        }

        // length along a main street slot taken by the public buildings, so that lanes start past them
        double pubTotal = 0;
        for (int i = 0; i < n; i++) {
            pubTotal += !b.center()[i] && b.isPublic()[i] ? b.width()[i] + 2 : 0;
        }
        double pubSpan = pubTotal / 4;

        // side lanes: alternate the two arms and the two sides, spread along each arm with a drawn jitter
        List<Street> laneStreets = new ArrayList<>();
        int[] laneSide = new int[lanes];
        Street[] laneArm = new Street[lanes];
        for (int j = 0; j < lanes; j++) {
            Street arm = j % 2 == 0 ? armA : armB;
            int onArm = (lanes + (j % 2 == 0 ? 1 : 0)) / 2;
            int idx = j / 2;
            int lo = (int) (s0 + Math.min(pubSpan + 4, lm * 0.7)), hi = Math.max(lo + 1, arm.n - 12);
            int p = Math.min(arm.n - 1, (int) (lo + (idx + 0.2 + 0.6 * rnd.nextDouble()) * (hi - lo) / Math.max(1, onArm)));
            int side = (j + j / 2) % 2 == 0 ? 1 : -1;
            double h = StrictMath.atan2(-arm.nx[p], arm.nz[p]) + side * (Math.PI / 2 + (rnd.nextDouble() * 2 - 1) * Math.toRadians(25));
            int len = Math.max(12, (int) (lm * 0.75 * (0.8 + 0.4 * rnd.nextDouble()))) + END_PAD;
            laneStreets.add(VillageSkeleton.walk(g, rnd, arm.x[p], arm.z[p], h, len, Math.toRadians(8), Math.toRadians(25), LANE_REACH));
            laneSide[j] = side;
            laneArm[j] = arm;
        }

        int start = (int) s0;
        for (Street st : mains) {
            for (int s = 1; s >= -1; s -= 2) {
                slots.add(new Slot(st, s, 1, start, mainCap(st, start, laneArm, laneSide, laneStreets, lanes, s), true));
            }
        }
        for (Street st : crossArms) {
            for (int s = 1; s >= -1; s -= 2) {
                slots.add(new Slot(st, s, 1, start, st.n - start, true));
            }
        }
        int firstLane = slots.size();
        for (Street st : laneStreets) {
            for (int s = 1; s >= -1; s -= 2) {
                slots.add(new Slot(st, s, 1, 6, st.n - 6, false));
            }
        }

        int[] preferred = new int[n];
        java.util.Arrays.fill(preferred, -1);
        boolean[] used = new boolean[laneStreets.size()];
        for (int i = 0; i < n; i++) {
            if (b.center()[i]) {
                continue;
            }
            double eff = b.width()[i] + 2;
            int best = -1;
            double bestRatio = Double.MAX_VALUE;
            for (int pass = 0; pass < 3 && best < 0; pass++) {
                for (int q = 0; q < slots.size(); q++) {
                    Slot s = slots.get(q);
                    if (pass == 0 && (b.isPublic()[i] ? !s.main : lanes > 0 && s.main)) {
                        continue;
                    }
                    // public buildings take the emptiest slots next to the square, houses the fullest share of room further out
                    double ratio = s.cap <= 0 ? Double.MAX_VALUE : b.isPublic()[i] ? s.load : (s.load + eff) / s.cap;
                    if (!b.isPublic()[i] && s.load == 0 && slots.get(q ^ 1).load > 0) {
                        ratio -= 0.5; // the other side of a street that already has a building comes first
                    }
                    boolean fits = pass < 2 ? s.load + eff <= s.cap : s.cap > 0;
                    if (fits && ratio < bestRatio) {
                        bestRatio = ratio;
                        best = q;
                    }
                }
            }
            if (best < 0) {
                best = 0;
            }
            slots.get(best).load += eff;
            preferred[i] = best;
            if (best >= firstLane) {
                used[(best - firstLane) / 2] = true;
            }
        }
        double pubMax = 0;
        for (Slot s : slots) {
            pubMax = Math.max(pubMax, s.main ? publicLoad(s, preferred, b, slots) : 0);
        }
        for (Slot s : slots) {
            s.load = 0;
            s.houseFrom = s.main && !hamlet ? start + (int) pubMax : 0;
        }
        // a lane that is not painted has no slot
        List<Slot> kept = new ArrayList<>();
        int[] remap = new int[slots.size()];
        for (int q = 0; q < slots.size(); q++) {
            boolean laneUnused = q >= firstLane && !used[(q - firstLane) / 2];
            remap[q] = laneUnused ? -1 : kept.size();
            if (!laneUnused) {
                kept.add(slots.get(q));
            }
        }
        for (int i = 0; i < n; i++) {
            preferred[i] = preferred[i] < 0 ? -1 : remap[preferred[i]];
        }
        slots = kept;

        VillageSkeleton.paint(g, armA, PlanGrid.STREET, STREET_WIDTH);
        VillageSkeleton.paint(g, armB, PlanGrid.STREET, STREET_WIDTH);
        for (Street st : crossArms) {
            VillageSkeleton.paint(g, st, PlanGrid.STREET, STREET_WIDTH);
        }
        for (int j = 0; j < laneStreets.size(); j++) {
            if (used[j]) {
                VillageSkeleton.paint(g, laneStreets.get(j), PlanGrid.LANE, LANE_WIDTH);
            }
        }
        int entry = armA.n == 0 ? -1 : (g.half + (int) Math.round(armA.z[armA.n - 1])) * g.side + g.half + (int) Math.round(armA.x[armA.n - 1]);
        return new Skeleton(slots, preferred, heading, entry, centralRotation);
    }

    /** Length that the public buildings assigned to the slot take along it. */
    private static double publicLoad(Slot slot, int[] preferred, Brief b, List<Slot> slots) {
        double load = 0;
        int q = slots.indexOf(slot);
        for (int i = 0; i < preferred.length; i++) {
            if (preferred[i] == q && b.isPublic()[i]) {
                load += b.width()[i] + 2;
            }
        }
        return load;
    }

    /** Length of a main arm side that buildings can use: from the square to the end, less where a lane leaves on that side. */
    private static double mainCap(Street st, int start, Street[] laneArm, int[] laneSide, List<Street> lanes, int count, int side) {
        double cap = st.n - start;
        for (int j = 0; j < count; j++) {
            if (laneArm[j] == st && laneSide[j] == side) {
                cap -= JUNCTION;
            }
        }
        return cap;
    }
}
