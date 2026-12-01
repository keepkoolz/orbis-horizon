package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.spawning.assets.spawnsuppression.SpawnSuppression;
import com.hypixel.hytale.server.spawning.spawnmarkers.SpawnMarkerEntity;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.logging.Level;

/**
 * No hostile spawn marker around a settlement. A game structure (a trork camp, a goblin ruin) comes with spawn marker entities
 * (SpawnMarkerEntity, created with the chunk by the world generation or the prefab paste, never by a block of the prefabs). The suppressor of the
 * settlement (see {@link SettlementSuppression}) only suspends them; this removes the ones whose roles are in the suppressed groups (the game's
 * own test, SpawnMarkerEntity.isSuppressedBy) within the radius of the suppressor, with the game's own distance (the sphere around the suppressor).
 * The blocks of the structure and the markers of passive animals stay.
 * <p>
 * A marker is removed when it is added to the world (a chunk that loads or generates later, the system {@link Added}), and the markers already in
 * the world are swept once when a settlement is built or when its world starts. The zones are indexed by a coarse grid, so a marker far from every
 * settlement costs one map lookup and the work never grows with the number of settlements. The calculations are pure; removals are done on the
 * world thread.
 */
final class SettlementMarkers {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** The side of a cell of the index, as a power of two. */
    static final int CELL_SHIFT = 8;
    private static final Map<String, Index> INDEXES = new ConcurrentHashMap<>();

    private SettlementMarkers() {
    }

    /** A sphere around a suppressor: its centre, its radius and the suppression asset it holds. */
    record Zone(double x, double y, double z, int radius, String id) {
    }

    /** The zones of the world, by cell. */
    static final class Index {
        private final Map<Long, Zone[]> cells = new ConcurrentHashMap<>();
        private final Map<Zone, AtomicInteger> removed = new ConcurrentHashMap<>();

        /** Adds a zone to every cell its box touches; false when it is there already. */
        synchronized boolean add(Zone zone) {
            if (removed.putIfAbsent(zone, new AtomicInteger()) != null) {
                return false;
            }
            int x0 = cell(zone.x() - zone.radius()), x1 = cell(zone.x() + zone.radius());
            int z0 = cell(zone.z() - zone.radius()), z1 = cell(zone.z() + zone.radius());
            for (int cx = x0; cx <= x1; cx++) {
                for (int cz = z0; cz <= z1; cz++) {
                    cells.merge(key(cx, cz), new Zone[]{zone}, (old, add) -> {
                        Zone[] grown = java.util.Arrays.copyOf(old, old.length + 1);
                        grown[old.length] = zone;
                        return grown;
                    });
                }
            }
            return true;
        }

        boolean isEmpty() {
            return cells.isEmpty();
        }

        /** The first zone that holds the point and whose hostile test passes, null when none. */
        Zone find(double x, double y, double z, Predicate<Zone> hostile) {
            Zone[] zones = cells.get(key(cell(x), cell(z)));
            if (zones == null) {
                return null;
            }
            for (Zone zone : zones) {
                if (inside(zone, x, y, z) && hostile.test(zone)) {
                    return zone;
                }
            }
            return null;
        }

        /** Counts a removal for the zone and gives its total. */
        int count(Zone zone, int n) {
            AtomicInteger total = removed.get(zone);
            return total == null ? n : total.addAndGet(n);
        }
    }

    static int cell(double v) {
        return (int) Math.floor(v) >> CELL_SHIFT;
    }

    static long key(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    /** True when the point is within the radius of the zone, in three dimensions as the game tests a marker against a suppressor. */
    static boolean inside(Zone zone, double x, double y, double z) {
        double dx = x - zone.x(), dy = y - zone.y(), dz = z - zone.z();
        return dx * dx + dy * dy + dz * dz <= (double) zone.radius() * zone.radius();
    }

    /** The zone of a settlement from its suppressor: the position of the entity and the radius of its asset. Null without a suppressor. */
    static Zone zoneOf(SettlementSuppression.Spot spot) {
        if (spot == null) {
            return null;
        }
        int radius = SettlementSuppression.radiusOf(spot.id());
        return radius <= 0 ? null : new Zone(spot.x() + 0.5, spot.y(), spot.z() + 0.5, radius, spot.id());
    }

    /** The zone that must lose the marker at the point: it holds the point and the marker is of a suppressed group. Null when the marker stays. */
    static Zone zoneToClear(Index index, double x, double y, double z, Predicate<Zone> suppressedMarker) {
        return index == null ? null : index.find(x, y, z, suppressedMarker);
    }

    /** Remembers the zone of a built settlement for its world. Returns it, null when the settlement has no suppressor or was known. */
    static Zone track(String world, GeneratedVillages.Entry e) {
        Zone zone = zoneOf(SettlementSuppression.spot(e.buildings));
        if (zone == null) {
            return null;
        }
        return INDEXES.computeIfAbsent(world, k -> new Index()).add(zone) ? zone : null;
    }

    /** A world that stops forgets its zones (they are tracked again when it starts). */
    static void drop(String world) {
        INDEXES.remove(world);
    }

    /** World thread, when a settlement becomes built: tracks its zone and removes the hostile markers already in the world. Never raises. */
    static void ensure(World world, GeneratedVillages.Entry e) {
        try {
            track(world.getName(), e);
            sweep(world);
        } catch (RuntimeException | LinkageError ex) {
            fail(ex, "Cannot remove the hostile spawn markers around the settlement of cell (%d, %d)", e.cellX, e.cellZ);
        }
    }

    /** World thread, at its start: tracks the zones of the settlements built earlier and sweeps the markers once. Never raises. */
    static void ensureAll(World world, List<GeneratedVillages.Entry> built) {
        try {
            for (GeneratedVillages.Entry e : built) {
                track(world.getName(), e);
            }
            sweep(world);
        } catch (RuntimeException | LinkageError ex) {
            fail(ex, "Cannot remove the hostile spawn markers of the built settlements of %s", world.getName());
        }
    }

    private static void fail(Throwable ex, String message, Object... args) {
        LOGGER.at(Level.WARNING).withCause(ex).log(message, args);
        try {
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.markers");
        } catch (RuntimeException ignored) {
            // Telemetry is not available either.
        }
    }

    /** True when the marker has a role of the groups the zone suppresses (the game's SpawnMarkerEntity.isSuppressedBy). */
    private static boolean hostile(SpawnMarkerEntity marker, Zone zone) {
        SpawnSuppression asset = SpawnSuppression.getAssetMap().getAsset(zone.id());
        return asset != null && marker.isSuppressedBy(asset);
    }

    /** World thread: removes the hostile markers of the world that stand in a zone. One pass over the marker entities only. */
    static void sweep(World world) {
        Index index = INDEXES.get(world.getName());
        if (index == null || index.isEmpty()) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        var markerType = SpawnMarkerEntity.getComponentType();
        var transformType = TransformComponent.getComponentType();
        List<Ref<EntityStore>> doomed = new ArrayList<>();
        Map<Zone, Integer> perZone = new java.util.HashMap<>();
        store.forEachChunk(Query.and(markerType, transformType), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                SpawnMarkerEntity marker = chunk.getComponent(i, markerType);
                TransformComponent transform = chunk.getComponent(i, transformType);
                if (marker == null || transform == null) {
                    continue;
                }
                Vector3d p = transform.getPosition();
                Zone zone = zoneToClear(index, p.x, p.y, p.z, z -> hostile(marker, z));
                if (zone != null) {
                    doomed.add(chunk.getReferenceTo(i));
                    perZone.merge(zone, 1, Integer::sum);
                }
            }
        });
        for (Ref<EntityStore> ref : doomed) {
            if (ref.isValid()) {
                store.removeEntity(ref, RemoveReason.REMOVE);
            }
        }
        for (Map.Entry<Zone, Integer> z : perZone.entrySet()) {
            logRemoved(z.getKey(), index.count(z.getKey(), z.getValue()), z.getValue());
        }
    }

    private static void logRemoved(Zone zone, int total, int now) {
        if (LOGGER.at(Level.FINE).isEnabled()) {
            LOGGER.at(Level.FINE).log("Removed %d hostile spawn marker(s) around (%d, %d), %d in all", now, (int) Math.floor(zone.x()), (int) Math.floor(zone.z()), total);
        }
    }

    /**
     * Removes a hostile marker as it is added to the world (a chunk that loads, a structure that generates, a prefab that is pasted). Not a
     * ticking system: it runs once per marker entity, and only does a map lookup for a marker far from every settlement.
     */
    static final class Added extends RefSystem<EntityStore> {
        private final com.hypixel.hytale.component.ComponentType<EntityStore, SpawnMarkerEntity> markerType = SpawnMarkerEntity.getComponentType();
        private final com.hypixel.hytale.component.ComponentType<EntityStore, TransformComponent> transformType = TransformComponent.getComponentType();
        private final Query<EntityStore> query = Query.and(markerType, transformType);

        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public void onEntityAdded(Ref<EntityStore> ref, AddReason reason, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {
            try {
                if (INDEXES.isEmpty()) {
                    return;
                }
                Index index = INDEXES.get(store.getExternalData().getWorld().getName());
                if (index == null) {
                    return;
                }
                SpawnMarkerEntity marker = store.getComponent(ref, markerType);
                TransformComponent transform = buffer.getComponent(ref, transformType);
                if (marker == null || transform == null) {
                    return;
                }
                Vector3d p = transform.getPosition();
                Zone zone = zoneToClear(index, p.x, p.y, p.z, z -> hostile(marker, z));
                if (zone != null) {
                    buffer.removeEntity(ref, RemoveReason.REMOVE);
                    logRemoved(zone, index.count(zone, 1), 1);
                }
            } catch (RuntimeException | LinkageError ex) {
                fail(ex, "Cannot remove a hostile spawn marker as it is added");
            }
        }

        @Override
        public void onEntityRemove(Ref<EntityStore> ref, RemoveReason reason, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {
        }
    }
}
