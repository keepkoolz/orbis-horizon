package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Draw of the day for the residents of a settlement: which seats of a tavern and rooms of an inn are taken and whether the pilot and the peddler are there.
 * Pure functions of the settlement seed and the day number, so every call of the same day gives the same answer.
 */
final class ResidentDraw {
    private static final long SALT_PATRONS = 0x5061_7472_6F6EL;
    private static final long SALT_GUESTS = 0x4775_6573_7473L;
    private static final long SALT_PILOT = 0x5069_6C6F_7400L;
    private static final long SALT_PEDDLER = 0x5065_6464_6C65L;
    private static final long SALT_SEED = 0x5365_6564_0000L;
    private static final long SALT_HOME = 0x486F_6D65_0000L;

    /**
     * Sunrise of the game clock, in hours. The game time is a 24 h clock (WorldTimeResource reads the hour of the UTC date of the
     * game time) whose daytime starts after SUNRISE_SECONDS (half of the night, 40 % of 86 400 s) and lasts DAYTIME_SECONDS (60 %):
     * 4.8 h to 19.2 h. The day and night durations of the gameplay configuration (1 728 s and 1 152 s) only set how fast that clock
     * runs, so they do not move these hours. The sleep range of the gameplay configuration (wake up at 4.79 h) agrees.
     */
    static final double SUNRISE_HOUR = WorldTimeResource.SUNRISE_SECONDS / 3600.0;
    /** Nightfall of the game clock, in hours: the end of the daytime (19.2 h). */
    static final double NIGHTFALL_HOUR = (WorldTimeResource.SUNRISE_SECONDS + WorldTimeResource.DAYTIME_SECONDS) / 3600.0;
    /** Width of the window, in hours, in which a villager comes home before nightfall and leaves after sunrise. */
    static final double HOME_WINDOW_HOURS = 3.0;

    private ResidentDraw() {
    }

    /** Day number of a game time. The day changes at 6:00 of game time. */
    static long dayOf(Instant gameTime) {
        return Duration.between(WorldTimeResource.ZERO_YEAR, gameTime.minus(Duration.ofHours(6))).toDays();
    }

    /** Calendar day number of a game time (the day changes at midnight, unlike {@link #dayOf}). */
    static long calendarDay(Instant gameTime) {
        return Duration.between(WorldTimeResource.ZERO_YEAR, gameTime).toDays();
    }

    /** Hour of the game clock, 0 (included) to 24 (excluded). */
    static double hourOf(Instant gameTime) {
        long seconds = Math.floorMod(Duration.between(WorldTimeResource.ZERO_YEAR, gameTime).toSeconds(), 86_400L);
        return seconds / 3600.0;
    }

    /**
     * Hours of the game clock at which a villager comes home on the evening of a calendar day and leaves on the morning of that same
     * calendar day: {return, leave}. The return is drawn between nightfall minus 3 h and nightfall, the departure between sunrise and
     * sunrise plus 3 h. Both belong to the calendar day (midnight to midnight), so the time at home of one night is made of the evening
     * of a day and the morning of the next, and the presence never depends on the 6:00 change of {@link #dayOf}.
     */
    static double[] homeHours(long seed, long calendarDay) {
        SplittableRandom rnd = new SplittableRandom(mix(seed, calendarDay, SALT_HOME));
        double back = NIGHTFALL_HOUR - HOME_WINDOW_HOURS + HOME_WINDOW_HOURS * rnd.nextDouble();
        double out = SUNRISE_HOUR + HOME_WINDOW_HOURS * rnd.nextDouble();
        return new double[]{back, out};
    }

    /** True while a villager of that seed is at home at a game time: from its return of the evening to its departure of the morning. */
    static boolean atHome(long seed, Instant gameTime) {
        double[] hours = homeHours(seed, calendarDay(gameTime));
        double hour = hourOf(gameTime);
        return hour >= hours[0] || hour < hours[1];
    }

    /**
     * Seats taken by clients on that day. {@code floors.get(k)} is the y of seat k. The lowest floor fills between 35 % and 55 % of its
     * seats (rounded to the nearest, at least one), every floor above between 10 % and 30 % (none allowed). Ascending distinct indices,
     * stable for a seed and a day.
     */
    static List<Integer> patrons(long seed, long day, List<Integer> floors) {
        if (floors == null || floors.isEmpty()) {
            return List.of();
        }
        SplittableRandom rnd = new SplittableRandom(mix(seed, day, SALT_PATRONS));
        java.util.TreeMap<Integer, List<Integer>> byFloor = new java.util.TreeMap<>();
        for (int k = 0; k < floors.size(); k++) {
            byFloor.computeIfAbsent(floors.get(k), f -> new ArrayList<>()).add(k);
        }
        boolean lowest = true;
        List<Integer> out = new ArrayList<>();
        for (List<Integer> seats : byFloor.values()) {
            double share = lowest ? 0.35 + 0.20 * rnd.nextDouble() : 0.10 + 0.20 * rnd.nextDouble();
            int count = (int) Math.min(seats.size(), Math.round(seats.size() * share));
            if (lowest) {
                count = Math.max(1, count);
            }
            lowest = false;
            out.addAll(pick(rnd, seats, count));
        }
        java.util.Collections.sort(out);
        return List.copyOf(out);
    }

    /** Rooms with a guest on that day: 25 % to 50 % of the rooms (rounded to the nearest, none allowed), ascending distinct indices. */
    static List<Integer> guests(long seed, long day, int rooms) {
        if (rooms <= 0) {
            return List.of();
        }
        SplittableRandom rnd = new SplittableRandom(mix(seed, day, SALT_GUESTS));
        int count = (int) Math.min(rooms, Math.round(rooms * (0.25 + 0.25 * rnd.nextDouble())));
        List<Integer> all = new ArrayList<>(rooms);
        for (int i = 0; i < rooms; i++) {
            all.add(i);
        }
        List<Integer> out = pick(rnd, all, count);
        java.util.Collections.sort(out);
        return List.copyOf(out);
    }

    /** {@code count} distinct entries of {@code from}, drawn without replacement. */
    private static List<Integer> pick(SplittableRandom rnd, List<Integer> from, int count) {
        List<Integer> pool = new ArrayList<>(from);
        List<Integer> out = new ArrayList<>(count);
        for (int n = 0; n < count && !pool.isEmpty(); n++) {
            out.add(pool.remove(rnd.nextInt(pool.size())));
        }
        return out;
    }

    /** True when the peddler of a building sits at its table on the day: one day in three, on days of its own. */
    static boolean peddlerPresent(long seed, long day) {
        return new SplittableRandom(mix(seed, day, SALT_PEDDLER)).nextInt(3) == 0;
    }

    /** True once in three days. Never on the day the pilot was hired. */
    static boolean pilotPresent(long seed, long day, Long hiredDay) {
        if (hiredDay != null && hiredDay == day) {
            return false;
        }
        return new SplittableRandom(mix(seed, day, SALT_PILOT)).nextInt(3) == 0;
    }

    /** Seed of the name and the skin of the pilot of the day. The crew takes it over when the pilot is hired. */
    static long pilotSeed(long seed, long day) {
        return new SplittableRandom(mix(seed, day, SALT_SEED)).nextLong();
    }

    /** 64-bit mix of the three values in the manner of SplittableRandom (golden gamma steps, murmur-style finaliser). */
    static long mix(long seed, long day, long salt) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = mix64(z) ^ (day + 0x9E3779B97F4A7C15L * 2);
        z = mix64(z) ^ (salt + 0x9E3779B97F4A7C15L * 3);
        return mix64(z);
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
