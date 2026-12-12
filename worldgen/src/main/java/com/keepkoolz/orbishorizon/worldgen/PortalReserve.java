package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import com.hypixel.hytale.builtin.worldgen.zone.Zone;
import com.hypixel.hytale.builtin.worldgen.zone.ZonePatternGenerator;
import org.joml.Vector2i;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The room kept for the spawn temple. The world generator knows where the unique zone of the temple lies as soon as it starts, long
 * before the chunk with the portal is generated. Until the portal of that zone is planned, no village or hamlet that lies close enough to
 * be displaced by the portal village starts to build: the portal village takes the place first. The portal counts as planned once it
 * was seen near the zone and no portal of the world is being planned any more (the portal is marked seen before its village is
 * searched, the wait goes on during the search). The wait also ends after {@link #MAX_HOLD_MS} (a zone without portal must not stop
 * the villages around it for good). Only the time of the first writes changes, never what is written.
 */
final class PortalReserve {
    /** Unique zone of the temple that holds the spawn portal. */
    static final String TEMPLE_ZONE = "Zone1_Temple";
    /** Blocks around the zone centre where a settlement waits: the settlement spacing plus the distance of the portal from the centre. */
    static final int HOLD_RADIUS = VillageSites.SETTLEMENT_SPACING + 100;
    /** Longest wait, from the first time a settlement is held. */
    static final long MAX_HOLD_MS = 120_000L;

    private static final java.util.Set<String> ARMED = ConcurrentHashMap.newKeySet();
    private static final int[] NONE = new int[0];
    private static final Map<String, int[]> TEMPLES = new ConcurrentHashMap<>();
    private static final Map<String, Long> FIRST_HELD = new ConcurrentHashMap<>();
    /** Portals being planned, by world: from before the portal is marked seen until its village or station is recorded. */
    private static final Map<String, java.util.concurrent.atomic.AtomicInteger> PLANNING = new ConcurrentHashMap<>();

    private PortalReserve() {
    }

    /** Forgets what was read from the worlds (the extension starts again). */
    static void clear() {
        TEMPLES.clear();
        FIRST_HELD.clear();
        ARMED.clear();
        PLANNING.clear();
    }

    /**
     * Pure decision: true when a settlement with its site at (x, z) waits for the portal. temple is the centre of the temple zone, null
     * when unknown, portalPlanned whether a portal near it was seen and planned, heldMs how long settlements have been held already.
     */
    static boolean holds(int[] temple, boolean portalPlanned, long heldMs, int x, int z) {
        if (temple == null || portalPlanned || heldMs >= MAX_HOLD_MS) {
            return false;
        }
        long dx = x - temple[0], dz = z - temple[1];
        return dx * dx + dz * dz < (long) HOLD_RADIUS * HOLD_RADIUS;
    }

    /** A portal of the world starts to be planned: settlements keep waiting until {@link #planningEnds}. Call it before the portal is marked seen. */
    static void planningStarts(String world) {
        PLANNING.computeIfAbsent(world, k -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
    }

    /** The planning of a portal of the world is over (village, lone station or nothing recorded). */
    static void planningEnds(String world) {
        java.util.concurrent.atomic.AtomicInteger n = PLANNING.get(world);
        if (n != null && n.decrementAndGet() < 0) {
            n.set(0);
        }
    }

    static boolean planning(String world) {
        java.util.concurrent.atomic.AtomicInteger n = PLANNING.get(world);
        return n != null && n.get() > 0;
    }

    /** True when the site (x, z) of a settlement of the world waits for the portal. Never throws. */
    static boolean holds(World world, int x, int z) {
        try {
            int[] temple = templeOf(world);
            if (temple == null) {
                return false;
            }
            String name = world.getName();
            // seen first, then planning: a portal marked seen after planningStarts is still counted as being planned
            boolean seen = GeneratedStations.get().portalNear(name, temple[0], temple[1], HOLD_RADIUS);
            boolean planned = seen && !planning(name);
            long now = System.currentTimeMillis();
            long first = FIRST_HELD.computeIfAbsent(name, k -> now);
            return holds(temple, planned, now - first, x, z);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** True the first time it is called for a world: the caller then decides on the held settlements again once the wait is over. */
    static boolean armRelease(String world) {
        return ARMED.add(world);
    }

    /** The centre {x, z} of the temple zone, from the generator, or null while it is unknown. Read once per world. Never throws. */
    static int[] templeOf(World world) {
        String name = world.getName();
        int[] known = TEMPLES.get(name);
        if (known != null) {
            return known.length == 0 ? null : known;
        }
        try {
            if (!(world.getChunkStore().getGenerator() instanceof ChunkGenerator generator)) {
                return null;
            }
            ZonePatternGenerator zones = generator.getZonePatternGenerator((int) world.getWorldConfig().getSeed());
            if (zones == null || zones.getUniqueZones() == null) {
                return null;
            }
            for (Zone.Unique u : zones.getUniqueZones()) {
                if (u.zone() != null && TEMPLE_ZONE.equals(u.zone().name())) {
                    // not joined: a location that is not found yet is asked again at the next decision
                    Vector2i p = u.position().getNow(null);
                    if (p == null) {
                        return null;
                    }
                    int[] at = {p.x(), p.y()};
                    TEMPLES.put(name, at);
                    return at;
                }
            }
            TEMPLES.put(name, NONE);
        } catch (RuntimeException | LinkageError e) {
            TEMPLES.put(name, NONE);
        }
        return null;
    }
}
