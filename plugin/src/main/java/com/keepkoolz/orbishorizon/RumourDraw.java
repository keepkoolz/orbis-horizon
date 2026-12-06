package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.RumourPlace;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Draws of the rumours of the taverns. Pure functions of a seed, a day and a player, so the vague version and the paid one of the same
 * day point to the same place.
 */
final class RumourDraw {
    private static final long SALT_CLIENT = 0x436C_6965_6E74L;
    private static final long SALT_PLACE = 0x506C_6163_6500L;

    /** Nearest and farthest distance of a place from the tavern, in blocks (horizontal). */
    static final int MIN_DISTANCE = 300;
    static final int MAX_DISTANCE = 2000;
    /**
     * Distance in blocks within which the world map already shows the block marker of a portal temple, or the nearby marker of a
     * village or a hamlet. The game shows a marker added without {@code addIgnoreViewDistance} when its chunk is within round(view radius * 0.5)
     * chunks of the player (at most 16 with the default maximum view radius of 32), so 16 chunks of 32 blocks plus the chunk rounding
     * on each side.
     */
    static final int MAP_VIEW_BLOCKS = 576;

    /** The nearest a place of this kind may be drawn: the map shows portal temples, villages and hamlets within its view distance already. Pure. */
    static int minDistance(String kind) {
        return "temple".equals(kind) || "village".equals(kind) || "hamlet".equals(kind) ? Math.max(MIN_DISTANCE, MAP_VIEW_BLOCKS) : MIN_DISTANCE;
    }
    /** Radius of the zone drawn around a place told without its exact point, in blocks. */
    static final int ZONE_RADIUS = 120;
    /** Horizontal distances below which a place is "near" and "a walk" away, in blocks. */
    static final int NEAR_BELOW = 600;
    static final int WALK_BELOW = 1200;
    /** A rumour is checked when the player comes within this horizontal distance of the real place, in blocks (the big structures are up to 64 blocks wide). */
    static final int VERIFY_RADIUS = 32;
    /** One tankard in this many is the favourite drink of the client. */
    static final int FAVOURITE_ONE_IN = 4;

    /** Weight of a kind of place when no other is given. */
    static final Map<String, Integer> DEFAULT_WEIGHTS = Map.of("village", 5, "hamlet", 4, "cabin", 4, "witch", 4,
            "skeleton_outpost", 3, "mage_tower", 3, "trork_castle", 3, "outlander_camp", 3, "outlander_temple", 2, "temple", 2);

    /** The eight directions of the compass, north (-Z) first, clockwise: east is +X, as on the map of the journal. */
    enum Direction {
        NORTH, NORTH_EAST, EAST, SOUTH_EAST, SOUTH, SOUTH_WEST, WEST, NORTH_WEST;

        /** Lower-case key for the texts, for example north_east. */
        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** How far a place seems from the tavern. */
    enum Distance {
        NEAR, WALK, FAR;

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private RumourDraw() {
    }

    /**
     * The client of the day among the seats taken that day in a building: the key of its seat. The seat keys are sorted first, so
     * the order the caller lists them in does not matter. Null without a seat. Stable for a seed and a day.
     */
    static String dailyClient(long buildingSeed, long day, List<String> seatKeys) {
        if (seatKeys == null || seatKeys.isEmpty()) {
            return null;
        }
        List<String> sorted = new ArrayList<>(seatKeys);
        java.util.Collections.sort(sorted);
        return sorted.get(new SplittableRandom(ResidentDraw.mix(buildingSeed, day, SALT_CLIENT)).nextInt(sorted.size()));
    }

    /** Horizontal distance between two points. */
    static double distance(int ax, int az, int bx, int bz) {
        double dx = (double) bx - ax, dz = (double) bz - az;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Weight of a place: the weight of its kind times {@code 1 - 0.5 d / 2000}, so a far place is half as likely as a near one. */
    static double weight(String kind, double distance, Map<String, Integer> kindWeights) {
        Integer w = kindWeights.get(kind);
        if (w == null) {
            w = DEFAULT_WEIGHTS.get(kind);
        }
        if (w == null || w <= 0) {
            return 0;
        }
        double d = Math.max(0, Math.min(MAX_DISTANCE, distance));
        return w * (1 - 0.5 * d / MAX_DISTANCE);
    }

    /**
     * The place a player is told about, or null when none is eligible. Eligible: 300 to 2 000 blocks (horizontal) from the tavern, not
     * in {@code excludedIds}, of a kind with a weight. The candidates are sorted by id, then one is drawn by weight with a seed made of
     * the tavern, the day and the player. Pure.
     */
    static RumourPlace pickPlace(String tavernId, long day, UUID player, int tavernX, int tavernZ, List<RumourPlace> candidates,
                                 Set<String> excludedIds, Map<String, Integer> kindWeights) {
        List<RumourPlace> eligible = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        double total = 0;
        List<RumourPlace> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparing(RumourPlace::id));
        String last = null;
        for (RumourPlace p : sorted) {
            if (p.id().equals(last) || excludedIds.contains(p.id())) {
                continue;
            }
            last = p.id();
            double d = distance(tavernX, tavernZ, p.x(), p.z());
            if (d < minDistance(p.kind()) || d > MAX_DISTANCE) {
                continue;
            }
            double w = weight(p.kind(), d, kindWeights);
            if (w <= 0) {
                continue;
            }
            eligible.add(p);
            weights.add(w);
            total += w;
        }
        if (eligible.isEmpty()) {
            return null;
        }
        long seed = ResidentDraw.mix(hash(tavernId) ^ (player.getMostSignificantBits() * 31 + player.getLeastSignificantBits()), day, SALT_PLACE);
        double roll = new SplittableRandom(seed).nextDouble() * total;
        for (int i = 0; i < eligible.size(); i++) {
            roll -= weights.get(i);
            if (roll < 0) {
                return eligible.get(i);
            }
        }
        return eligible.get(eligible.size() - 1);
    }

    /**
     * Centre of the zone drawn around a place told without its exact point: uniform in the disc of {@link #ZONE_RADIUS} blocks around
     * it, so the place falls uniformly in the circle. The draw stays one block inside the radius so that the rounded centre is never
     * farther than the radius. {x, z}.
     */
    static int[] zoneCentre(int x, int z, RandomGenerator rnd) {
        double r = (ZONE_RADIUS - 1) * Math.sqrt(rnd.nextDouble());
        double a = 2 * Math.PI * rnd.nextDouble();
        return new int[]{(int) Math.round(x + r * Math.cos(a)), (int) Math.round(z + r * Math.sin(a))};
    }

    /**
     * True when a player at (px, pz) has reached the place of a rumour: within {@link #VERIFY_RADIUS} blocks (horizontal) of the real
     * place. The centre of a zone does not count, only the real place does. Pure.
     */
    static boolean reached(double px, double pz, PlayerRumours.Active rumour) {
        double dx = px - rumour.x(), dz = pz - rumour.z();
        return dx * dx + dz * dz <= (double) VERIFY_RADIUS * VERIFY_RADIUS;
    }

    /** What a rumour does once its place is looked up again. */
    sealed interface Follow permits Keep, Move, Drop {
    }

    /** The rumour stays as it is. */
    record Keep() implements Follow {
    }

    /** The rumour carries the new data of the place. */
    record Move(PlayerRumours.Active rumour) implements Follow {
    }

    /** The place is gone or out of the zone: the rumour is removed. */
    record Drop() implements Follow {
    }

    /**
     * What to do with an active rumour given the answer of the sources: null (nobody can tell) or the same place keeps it, a place that
     * vanished (empty) drops it, a place with another point or kind or name moves it. A precise rumour follows the new point. A zone
     * keeps its circle when the new point still lies inside it (less than {@link #ZONE_RADIUS} blocks from its centre) and is dropped
     * otherwise. Pure.
     */
    static Follow follow(PlayerRumours.Active a, java.util.Optional<RumourPlace> answer) {
        if (answer == null) {
            return new Keep();
        }
        if (answer.isEmpty()) {
            return new Drop();
        }
        RumourPlace p = answer.get();
        if (p.x() == a.x() && p.z() == a.z() && p.y() == a.y() && p.kind().equals(a.kind()) && java.util.Objects.equals(p.name(), a.name())) {
            return new Keep();
        }
        if (!a.precise() && distance(a.cx(), a.cz(), p.x(), p.z()) >= ZONE_RADIUS) {
            return new Drop();
        }
        return new Move(new PlayerRumours.Active(a.id(), a.placeId(), p.kind(), p.name(), p.x(), p.y(), p.z(), a.precise(),
                a.precise() ? p.x() : a.cx(), a.precise() ? p.z() : a.cz(), a.teller(), a.day(), a.sharedBy()));
    }

    /** True for a place that a source registered through the API owns: the structures of the game are the main plugin's. */
    static boolean isExternal(String placeId) {
        return !placeId.startsWith("prefab:");
    }

    /** Direction of a place seen from a point: north is -Z (the top of the map of the journal), east +X. */
    static Direction direction(int fromX, int fromZ, int toX, int toZ) {
        double dx = (double) toX - fromX, dz = (double) toZ - fromZ;
        if (dx == 0 && dz == 0) {
            return Direction.NORTH;
        }
        double degrees = Math.toDegrees(Math.atan2(dx, -dz));
        int sector = (int) Math.floorMod(Math.round(degrees / 45.0), 8L);
        return Direction.values()[sector];
    }

    /** The distance in words: under 600 blocks near, under 1 200 a walk, else far. */
    static Distance distanceWord(double blocks) {
        return blocks < NEAR_BELOW ? Distance.NEAR : blocks < WALK_BELOW ? Distance.WALK : Distance.FAR;
    }

    /** True once in four: the tankard is the favourite drink of the client, so the place is told exactly. The generator is not stored. */
    static boolean favouriteDrink(RandomGenerator rnd) {
        return rnd.nextInt(FAVOURITE_ONE_IN) == 0;
    }

    /** Short identifier of a rumour: 8 hexadecimal characters drawn from the hash of the id of its place. */
    static String shortId(String placeId) {
        return String.format("%08x", (int) (hash(placeId) >>> 32));
    }

    /** One of the three lines of lore of a place (1 to 3), drawn from the hash of its id. */
    static int loreVariant(String placeId) {
        return 1 + (int) Long.remainderUnsigned(hash(placeId) & 0xFFFFFFFFL, 3);
    }

    /** 64-bit hash of a text (FNV-1a over its UTF-8 bytes, then the finaliser of {@link ResidentDraw#mix}). */
    static long hash(String text) {
        long h = 0xCBF29CE484222325L;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            h = (h ^ (b & 0xFF)) * 0x100000001B3L;
        }
        return ResidentDraw.mix(h, 0, 0);
    }
}
