package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.ResidentSpec;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

/** Pure decisions of the village residents: which places are taken on a day, duplicates, the round of the waiter, distance filter. */
final class ResidentPlan {
    /** A resident wanted on a day: the registry key of its place, its role, where it stands, whether it sits and whether it lies in a bed. */
    record Wanted(String key, String role, ResidentSpec.Point point, boolean seated, boolean lying) {
        Wanted(String key, String role, ResidentSpec.Point point, boolean seated) {
            this(key, role, point, seated, false);
        }
    }

    /** Index of the bed in the points of a villager owner. */
    static final int OWNER_BED = 0;
    /** Index of the day seat in the points of a villager owner. */
    static final int OWNER_SEAT = 2;

    /** Examination radius around a player, in blocks. */
    static final int RADIUS = 128;
    /** Time the waiter spends on each point of its round, in milliseconds. */
    static final long WAITER_STEP_MS = 6_000;
    /** Time the trapper, the farmer or the witch spends on each point of his round, in milliseconds: his round is around a building, with longer sides. */
    static final long ROUND_STEP_MS = 9_000;

    private ResidentPlan() {
    }

    /** Every place of a spec, whatever the day: one for a standing resident, the waiter and the pilot, one per seat for the patrons. */
    static List<Wanted> all(ResidentSpec spec) {
        List<Wanted> out = new ArrayList<>();
        List<ResidentSpec.Point> points = spec.points();
        if (points.isEmpty()) {
            return out;
        }
        switch (spec.kind()) {
            case STANDING, WALKER, PILOT, ANIMAL -> out.add(new Wanted(spec.placeId(), spec.role(), points.get(0), false));
            case PATRONS -> {
                for (int i = 0; i < points.size(); i++) {
                    out.add(new Wanted(spec.placeId() + ":" + i, spec.role(), points.get(i), true));
                }
            }
            case GUESTS -> {
                for (int i = 0; i < points.size(); i++) {
                    out.add(new Wanted(spec.placeId() + ":" + i, spec.role(), points.get(i), false));
                }
            }
            case OWNER -> out.add(new Wanted(spec.placeId(), spec.role(), points.get(OWNER_BED), false, true));
        }
        return out;
    }

    /** Time an animal stays away after its death, in seconds of the world clock: one game day. */
    static final long ANIMAL_RETURN_SECONDS = 86_400L;

    /** True when the animal of a place may be set again: it never died, the clock is behind its death time (time set back), or a game day passed since. */
    static boolean animalMayReturn(Long diedAtGameSecond, long nowGameSecond) {
        return diedAtGameSecond == null || diedAtGameSecond > nowGameSecond || nowGameSecond - diedAtGameSecond >= ANIMAL_RETURN_SECONDS;
    }

    /** How long a registered animal is missing, its place settled, before it is counted dead, in milliseconds of real time. */
    static final long ANIMAL_ABSENCE_MS = 30_000L;

    /** True when an animal missing since {@code firstAbsentMs} (null: seen at the last examination) has been missing long enough. Pure. */
    static boolean animalGone(Long firstAbsentMs, long nowMs) {
        return firstAbsentMs != null && nowMs - firstAbsentMs >= ANIMAL_ABSENCE_MS;
    }

    /**
     * True when the registered animal of a place has another role than the place (a player tamed it: the game changes the role and keeps
     * the entity). An unknown role (null) is not a change. Pure.
     */
    static boolean animalTamed(String placeRole, String entityRole) {
        return entityRole != null && !entityRole.equals(placeRole);
    }

    /** True when an unregistered NPC of the role of a place near it is taken as the resident of the place. Never for an animal. */
    static boolean adoptsOrphans(ResidentSpec spec) {
        return spec.kind() != ResidentSpec.Kind.ANIMAL;
    }

    /** True when the other NPCs of the role of a place near it are removed as duplicates. Never for an animal. */
    static boolean removesDuplicates(ResidentSpec spec) {
        return spec.kind() != ResidentSpec.Kind.ANIMAL;
    }

    /** The places taken on a day. hiredDay is the day the pilot of the place was hired, or null. */
    static List<Wanted> wanted(ResidentSpec spec, long day, Long hiredDay) {
        return wanted(spec, day, hiredDay, null, false);
    }

    /** The places taken on a day, with the game time for the villagers that follow the hours (null: at home) and nobody if the owner left for good. */
    static List<Wanted> wanted(ResidentSpec spec, long day, Long hiredDay, Instant gameTime) {
        return wanted(spec, day, hiredDay, gameTime, false);
    }

    /**
     * The places taken on a day. A villager owner is one resident: lying in its bed while it is home (or when it has no day seat),
     * otherwise seated at its day seat. {@code departed} is true when the owner left for good: nothing is wanted.
     */
    static List<Wanted> wanted(ResidentSpec spec, long day, Long hiredDay, Instant gameTime, boolean departed) {
        List<Wanted> all = all(spec);
        switch (spec.kind()) {
            case OWNER: {
                if (departed || all.isEmpty()) {
                    return List.of();
                }
                List<ResidentSpec.Point> points = spec.points();
                if (points.size() <= OWNER_SEAT || (gameTime == null || ResidentDraw.atHome(spec.seed(), gameTime))) {
                    return all;
                }
                return List.of(new Wanted(spec.placeId(), spec.role(), points.get(OWNER_SEAT), true, false));
            }
            case PILOT:
                return ResidentDraw.pilotPresent(spec.seed(), day, hiredDay) ? all : List.of();
            case PATRONS: {
                List<Wanted> out = new ArrayList<>();
                List<Integer> floors = new ArrayList<>(all.size());
                for (Wanted seat : all) {
                    floors.add(seat.point().y());
                }
                for (int i : ResidentDraw.patrons(spec.seed(), day, floors)) {
                    out.add(all.get(i));
                }
                return out;
            }
            case GUESTS: {
                List<Wanted> out = new ArrayList<>();
                for (int i : ResidentDraw.guests(spec.seed(), day, all.size())) {
                    out.add(all.get(i));
                }
                return out;
            }
            default:
                return all;
        }
    }

    /** Suffix of the place id of the patrons of the bar stools. */
    static final String BAR_PATRONS_SUFFIX = ":patron_bar";

    /** True for the patrons of the bar stools of a building. */
    static boolean isBarPatrons(ResidentSpec spec) {
        return spec.kind() == ResidentSpec.Kind.PATRONS && spec.placeId().endsWith(BAR_PATRONS_SUFFIX);
    }

    /** The barkeeper of the building of a spec (same place id prefix "settlement:index:"), or null. Pure. */
    static ResidentSpec barkeeperOf(List<ResidentSpec> settlement, ResidentSpec spec) {
        String id = spec.placeId();
        String prefix = id.substring(0, id.lastIndexOf(':') + 1);
        for (ResidentSpec s : settlement) {
            if (s.kind() == ResidentSpec.Kind.STANDING && VillageResidents.BARKEEPER_ROLE.equals(s.role()) && !s.points().isEmpty()
                    && s.placeId().startsWith(prefix) && s.placeId().indexOf(':', prefix.length()) < 0) {
                return s;
            }
        }
        return null;
    }

    /**
     * Heading, in radians, of a seated resident at (x, z) facing the barkeeper of its building (the barkeeper's home, forward is
     * (-sin yaw, -cos yaw)), or null when the building has no barkeeper.
     */
    static Float facingBar(List<ResidentSpec> settlement, ResidentSpec spec, double x, double z) {
        ResidentSpec bar = barkeeperOf(settlement, spec);
        if (bar == null) {
            return null;
        }
        double[] home = barkeeperHome(bar.points().get(0));
        return ResidentLook.yawTowards(x, z, home[0], home[1]);
    }

    /** Index of the seat a patron key stands for ("place:3" gives 3), or -1 for a key without one. */
    static int seatIndex(String key) {
        int colon = key.lastIndexOf(':');
        try {
            return colon < 0 ? -1 : Integer.parseInt(key.substring(colon + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Rank of a seat among the seats of the same cell: a bench declares its cell once per place, so the second place of a cell is the
     * second seat of the block.
     */
    static int seatOrdinal(List<ResidentSpec.Point> points, int index) {
        ResidentSpec.Point at = points.get(index);
        int n = 0;
        for (int i = 0; i < index; i++) {
            ResidentSpec.Point p = points.get(i);
            if (p.x() == at.x() && p.y() == at.y() && p.z() == at.z()) {
                n++;
            }
        }
        return n;
    }

    /** Entities to remove among those of the same role in a box: all but {@code keep}, or all but the first when keep is null. */
    static List<UUID> duplicates(List<UUID> sameRoleInBox, UUID keep) {
        List<UUID> out = new ArrayList<>();
        boolean skipped = false;
        for (UUID id : sameRoleInBox) {
            if (keep != null) {
                if (!id.equals(keep)) {
                    out.add(id);
                }
            } else if (!skipped) {
                skipped = true;
            } else {
                out.add(id);
            }
        }
        return out;
    }

    /** The point of the round the waiter (or the trapper, the farmer or the witch) walks to at that time. */
    static ResidentSpec.Point nextWaiterPoint(ResidentSpec spec, long nowMs) {
        List<ResidentSpec.Point> points = spec.points();
        long step = VillageResidents.TRAPPER_ROLE.equals(spec.role()) || VillageResidents.FARMER_ROLE.equals(spec.role())
                || VillageResidents.WITCH_ROLE.equals(spec.role()) ? ROUND_STEP_MS : WAITER_STEP_MS;
        int i = (int) ((nowMs / step) % points.size());
        return points.get(i);
    }

    /** Length of the barkeeper's cycle, in milliseconds: it stays at its place, then goes to another point for the rest of the cycle. */
    static final long BARKEEPER_CYCLE_MS = 45_000;
    /** Time the barkeeper spends at its place in each cycle, in milliseconds. */
    static final long BARKEEPER_HOME_MS = 35_000;
    /** Distance the barkeeper's place is moved forward along its gaze from the cell centre, in blocks. */
    static final double BARKEEPER_FORWARD = 0.35;

    /** True for a standing resident that walks between several points: the barkeeper of a bar with more than one marker. */
    static boolean roams(ResidentSpec spec) {
        return spec.kind() == ResidentSpec.Kind.WALKER || (spec.kind() == ResidentSpec.Kind.STANDING && spec.points().size() > 1);
    }

    /**
     * Index of the point the barkeeper holds at that time. One point: that one. Several: cycles of 45 s offset by the seed, 35 s at the
     * first point (its place), then 10 s at one of the others drawn from the seed and the cycle number.
     */
    static int barkeeperIndex(ResidentSpec spec, long nowMs) {
        int n = spec.points().size();
        if (n <= 1) {
            return 0;
        }
        SplittableRandom base = new SplittableRandom(spec.seed() ^ 0x4261_726B_6565_70L);
        long t = nowMs + Math.floorMod(base.nextLong(), BARKEEPER_CYCLE_MS);
        if (Math.floorMod(t, BARKEEPER_CYCLE_MS) < BARKEEPER_HOME_MS) {
            return 0;
        }
        long cycle = Math.floorDiv(t, BARKEEPER_CYCLE_MS);
        long z = spec.seed() + cycle * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return 1 + (int) Math.floorMod(z, (long) (n - 1));
    }

    /** The point the barkeeper holds at that time. */
    static ResidentSpec.Point barkeeperPoint(ResidentSpec spec, long nowMs) {
        return spec.points().get(barkeeperIndex(spec, nowMs));
    }

    /**
     * Feet of a barkeeper standing at its place: the cell centre moved {@link #BARKEEPER_FORWARD} along its gaze (forward is
     * (-sin yaw, -cos yaw)), so that it stands against the counter. Returns {x, z}.
     */
    static double[] barkeeperHome(ResidentSpec.Point p) {
        double yaw = Math.toRadians(p.yaw());
        return new double[]{p.x() + 0.5 - Math.sin(yaw) * BARKEEPER_FORWARD, p.z() + 0.5 - Math.cos(yaw) * BARKEEPER_FORWARD};
    }

    /** True when a point of the spec is within {@code radius} blocks of (px, pz), horizontally. */
    static boolean near(double px, double pz, ResidentSpec spec, int radius) {
        double r2 = (double) radius * radius;
        for (ResidentSpec.Point p : spec.points()) {
            double dx = p.x() + 0.5 - px;
            double dz = p.z() + 0.5 - pz;
            if (dx * dx + dz * dz <= r2) {
                return true;
            }
        }
        return false;
    }
}
