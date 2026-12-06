package com.keepkoolz.orbishorizon;

/** Pure rules of the look and the gaze of the residents of generated villages. */
final class ResidentLook {
    /** How long a resident keeps looking at the player who talked to it. */
    static final long GAZE_HOLD_MS = 6_000;
    /** A seated resident turns only its head, by at most this angle from its body, in radians. */
    static final double MAX_HEAD_TURN = Math.toRadians(80);

    /** A held resident (shop window, talk, crew pilot window) stays in place for at most this long. */
    static final long HOLD_MAX_MS = 5 * 60_000;
    /** A merchant or a crew pilot with a window open lets go of a player who walked farther than this from it, in blocks. */
    static final double WINDOW_HOLD_DISTANCE = 8;
    /** A resident that was talked to lets go of a player who walked farther than this from it, in blocks. */
    static final double TALK_HOLD_DISTANCE = 4;
    /** A resident that was talked to stays at least this long, even when the player walks away at once. */
    static final long TALK_HOLD_MIN_MS = GAZE_HOLD_MS;
    /** A held resident turns again towards a player only when the heading changes by more than this, in radians. */
    static final double HOLD_TURN = Math.toRadians(5);

    private ResidentLook() {
    }

    private static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * Seed of the name and the look of a resident. The pilot of a day takes the seed of the day (the hired crew takes it over).
     * Any other resident draws it from the seed of its building and its place, so two residents of a building differ; with
     * {@code daily} it also changes with the day (patrons and guests).
     */
    static long seed(boolean pilot, boolean daily, long specSeed, String key, long day) {
        if (pilot) {
            return ResidentDraw.pilotSeed(specSeed, day);
        }
        long z = mix(specSeed);
        for (int i = 0; i < key.length(); i++) {
            z = mix(z ^ key.charAt(i));
        }
        return daily ? mix(z ^ (day * 0x9E3779B97F4A7C15L)) : z;
    }

    /** Heading, in radians, that looks from one point to another on the horizontal plane (forward is (-sin yaw, -cos yaw)). */
    static float yawTowards(double fromX, double fromZ, double toX, double toZ) {
        return (float) Math.atan2(-(toX - fromX), -(toZ - fromZ));
    }

    /** Smallest angle between two headings, in radians, from 0 to pi. */
    static double yawDelta(float a, float b) {
        return Math.abs(Math.atan2(Math.sin(a - b), Math.cos(a - b)));
    }

    /** The wanted heading for a head, limited to {@link #MAX_HEAD_TURN} either side of the body. */
    static float headYaw(float bodyYaw, float wanted) {
        double d = Math.atan2(Math.sin(wanted - bodyYaw), Math.cos(wanted - bodyYaw));
        d = Math.max(-MAX_HEAD_TURN, Math.min(MAX_HEAD_TURN, d));
        return (float) (bodyYaw + d);
    }

    /** The deadline of a hold asked at {@code now} while {@code current} may be running: a running hold is never renewed. Pure. */
    static long holdUntil(Long current, long now) {
        return gazeHeld(current, now) ? current : now + GAZE_HOLD_MS;
    }

    /**
     * True when a hold on a resident is over. A player not found (infinite distance) or a distance that is not a number releases at
     * once. A finite distance beyond {@code releaseDistance} releases only once the hold lasted {@code minMs}. The hold is released at
     * the latest after {@link #HOLD_MAX_MS}. Pure.
     */
    static boolean holdStale(double distanceSq, double releaseDistance, long minMs, long sinceMs, long nowMs) {
        if (Double.isNaN(distanceSq) || Double.isInfinite(distanceSq) || nowMs - sinceMs >= HOLD_MAX_MS) {
            return true;
        }
        return distanceSq > releaseDistance * releaseDistance && nowMs - sinceMs >= minMs;
    }

    /** True when a held resident looking along {@code current} must turn to {@code wanted} (more than {@link #HOLD_TURN} apart). Pure. */
    static boolean holdTurnNeeded(float current, float wanted) {
        return yawDelta(current, wanted) > HOLD_TURN;
    }

    /** True while a gaze taken at the player is held. */
    static boolean gazeHeld(Long until, long now) {
        return until != null && now < until;
    }

    /** True when the pose marks the resident as seated for the clients: Sit does, Sleep (an owner in its bed) does not. */
    static boolean sitsDown(String animation) {
        return VillageResidents.SIT_ANIMATION.equals(animation);
    }
}
