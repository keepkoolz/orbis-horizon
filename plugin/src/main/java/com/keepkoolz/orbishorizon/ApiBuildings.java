package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.math.util.FastRandom;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.PrefabUtil;
import com.keepkoolz.orbishorizon.api.BuildingPaste;
import com.keepkoolz.orbishorizon.api.BuildingVariation;
import com.keepkoolz.orbishorizon.api.Buildings;
import org.joml.Vector3i;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** The building paste for the public API. */
final class ApiBuildings implements Buildings {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Shapes already read, by prefab path. */
    private static final Map<String, StructureShape> SHAPES = new ConcurrentHashMap<>();

    private static StructureShape shapeOf(String prefabPath) throws IOException {
        StructureShape s = SHAPES.get(prefabPath);
        if (s == null) {
            s = StructureShape.loadCells(prefabPath);
            SHAPES.put(prefabPath, s);
        }
        return s;
    }

    @Override
    public boolean paste(World world, String prefabPath, Vector3i origin, Rotation rotation) {
        return paste(world, prefabPath, origin, rotation, BuildingVariation.NONE);
    }

    @Override
    public boolean paste(World world, String prefabPath, Vector3i origin, Rotation rotation, BuildingVariation variation) {
        try {
            Path path = PrefabStore.get().findAssetPrefabPath(prefabPath);
            if (path == null) {
                LOGGER.at(Level.WARNING).log("Building '%s' not pasted: prefab not found", prefabPath);
                Telemetry.error("deploy", new IOException("Prefab not found: " + prefabPath), prefabPath, "paste");
                return false;
            }
            StructureShape shape = shapeOf(prefabPath);
            BalloonManager.pasteKeepingTerrain(PrefabBufferUtil.getCached(path), world, shape, origin, rotation, 1 | 8,
                    world.getEntityStore().getStore(), prefabPath, Ownership.NONE, Integer.MIN_VALUE, false);
            StationPlacement.applyPlaceLook(world, shape, origin, rotation, variation);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Building '%s' not pasted at (%d, %d, %d)", prefabPath, origin.x, origin.y, origin.z);
            Telemetry.error("deploy", e, prefabPath, "paste");
            return false;
        }
    }

    @Override
    public boolean pasteScenery(World world, String prefabPath, Vector3i origin, Rotation rotation) {
        try {
            Path path = PrefabStore.get().findAssetPrefabPath(prefabPath);
            if (path == null) {
                LOGGER.at(Level.WARNING).log("Scenery '%s' not pasted: prefab not found", prefabPath);
                return false;
            }
            PrefabUtil.paste(PrefabBufferUtil.getCached(path), world, new Vector3i(origin), rotation,
                    new FastRandom(((long) origin.x * 31 + origin.y) * 31 + origin.z), 1 | 8, 0, world.getEntityStore().getStore());
            return true;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Scenery '%s' not pasted at (%d, %d, %d)", prefabPath, origin.x, origin.y, origin.z);
            Telemetry.error("deploy", e, prefabPath, "scenery");
            return false;
        }
    }

    /** Cells of a building prefab per rotation, as the game's paste reads them. A building has no block with a chance, so one read serves every paste. */
    private static final Map<String, List<PastePlan.Raw>> RAW = new ConcurrentHashMap<>();

    @Override
    public BuildingPaste beginPaste(World world, String prefabPath, Vector3i origin, Rotation rotation, BuildingVariation variation, Vector3i lastCell) {
        try {
            Path path = PrefabStore.get().findAssetPrefabPath(prefabPath);
            if (path == null) {
                LOGGER.at(Level.WARNING).log("Building '%s' not pasted: prefab not found", prefabPath);
                Telemetry.error("deploy", new IOException("Prefab not found: " + prefabPath), prefabPath, "paste");
                return null;
            }
            List<PastePlan.Raw> raw = RAW.get(prefabPath + "|" + rotation);
            if (raw == null) {
                raw = WorldPaste.capture(PrefabBufferUtil.getCached(path), rotation, 0L);
                RAW.put(prefabPath + "|" + rotation, raw);
            }
            BiomeWood.Wood wood = BiomeWood.stationWoodAt(world, origin.x, origin.z);
            BiomeStone.Stone stone = BiomeStone.stoneAt(world, origin.x, origin.z);
            List<PastePlan.Entry> entries = PastePlan.plan(raw, WorldPaste.BLOCKS, n -> StationPlacement.lookName(n, wood, stone), variation,
                    rotation, lastCell);
            return job(world, prefabPath, origin, entries);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Building '%s' not prepared at (%d, %d, %d)", prefabPath, origin.x, origin.y, origin.z);
            Telemetry.error("deploy", e, prefabPath, "paste");
            return null;
        }
    }

    /**
     * Prefabs of the scenery read ahead (the accessor the game's cache hands out, which holds the buffer), reused by every paste of the
     * prefab: the cache of the game keeps its entries weakly, so a warmed prefab would be read from disk again after a collection.
     * The least recently used goes past WARM_SCENERY_MAX.
     */
    private static final Map<String, IPrefabBuffer> WARM_SCENERY = new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, IPrefabBuffer> eldest) {
            return size() > WARM_SCENERY_MAX;
        }
    };
    private static final int WARM_SCENERY_MAX = 64;

    @Override
    public void warmPaste(String prefabPath, Rotation rotation) {
        try {
            Path path = PrefabStore.get().findAssetPrefabPath(prefabPath);
            if (path == null) {
                return;
            }
            if (rotation == null) {
                synchronized (WARM_SCENERY) {
                    if (WARM_SCENERY.containsKey(prefabPath)) {
                        return;
                    }
                }
                // read outside the lock: the disk read takes long
                IPrefabBuffer buffer = PrefabBufferUtil.getCached(path);
                synchronized (WARM_SCENERY) {
                    WARM_SCENERY.putIfAbsent(prefabPath, buffer);
                }
                return;
            }
            String key = prefabPath + "|" + rotation;
            if (!RAW.containsKey(key)) {
                // captured outside the map: no lock of the map is held during the disk read
                RAW.putIfAbsent(key, WorldPaste.capture(PrefabBufferUtil.getCached(path), rotation, 0L));
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.FINE).log("Prefab '%s' not read ahead: %s", prefabPath, e.toString());
        }
    }

    @Override
    public BuildingPaste beginScenery(World world, String prefabPath, Vector3i origin, Rotation rotation, Vector3i lastCell) {
        try {
            Path path = PrefabStore.get().findAssetPrefabPath(prefabPath);
            if (path == null) {
                LOGGER.at(Level.WARNING).log("Scenery '%s' not pasted: prefab not found", prefabPath);
                return null;
            }
            IPrefabBuffer warmed;
            synchronized (WARM_SCENERY) {
                warmed = WARM_SCENERY.get(prefabPath);
            }
            // same seed as the game's paste above: a block with a chance is drawn the same way
            List<PastePlan.Raw> raw = WorldPaste.capture(warmed != null ? warmed : PrefabBufferUtil.getCached(path), rotation, ((long) origin.x * 31 + origin.y) * 31 + origin.z);
            return job(world, prefabPath, origin, PastePlan.plan(raw, WorldPaste.BLOCKS, null, BuildingVariation.NONE, rotation, lastCell));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Scenery '%s' not prepared at (%d, %d, %d)", prefabPath, origin.x, origin.y, origin.z);
            Telemetry.error("deploy", e, prefabPath, "scenery");
            return null;
        }
    }

    @Override
    public void lockSettlements(World world, List<com.keepkoolz.orbishorizon.api.GeneratedSettlement> settlements) {
        try {
            if (world == null || settlements == null || settlements.isEmpty()) {
                return;
            }
            VillageLocks.register(world.getName(), world.getWorldConfig().getUuid(), settlements);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village buildings not locked");
            Telemetry.error("village-lock", e, null, "register");
        }
    }

    @Override
    public void forgetSettlement(String world, String id) {
        if (world != null && id != null) {
            VillageLocks.forget(world, id);
        }
    }

    private static PasteJob job(World world, String prefabPath, Vector3i origin, List<PastePlan.Entry> entries) {
        return new PasteJob(entries, new WorldPaste.Sink(world, origin.x, origin.y, origin.z), new int[] {origin.x, origin.y, origin.z})
                .onSkip(() -> LOGGER.at(Level.WARNING).log("Paste of '%s' at (%d, %d, %d): a cell skipped, its section is not in memory",
                        prefabPath, origin.x, origin.y, origin.z));
    }
}
