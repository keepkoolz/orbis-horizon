package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3i;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** What the sea stations left in older worlds: sea chart files and shuttles moored in blocks. */
final class LegacyBoatTransit {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Moored shuttles whose chunks are being loaded (one request at a time per shuttle). */
    private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();

    private LegacyBoatTransit() {
    }

    /** Deletes sea-chart/ and sea-chart.json of the data folder. A failure is logged and changes nothing else. Never throws. */
    static void deleteChartFiles(Path dataDir) {
        deleteTree(dataDir.resolve("sea-chart"));
        deleteTree(dataDir.resolve("sea-chart.json"));
    }

    private static void deleteTree(Path path) {
        try {
            if (!Files.exists(path)) {
                return;
            }
            Files.walkFileTree(path, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    if (exc != null) {
                        throw exc;
                    }
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("%s: cannot delete", path.getFileName());
        }
    }

    /**
     * World load (StartWorldEvent, plugin start): removes each moored shuttle of the registry, now when its chunks are loaded, else
     * after they have been loaded once. Nothing is kept afterwards: a world without such an entry costs one registry scan.
     */
    static void recoverWorld(World world) {
        try {
            if (BalloonRegistry.entriesOfKind(world, Deployables.STEAMBOAT_PUBLIC_KIND).isEmpty()) {
                return;
            }
            world.execute(() -> removeAll(world));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot look for old shuttles in %s", world.getName());
        }
    }

    /** World thread. */
    private static void removeAll(World world) {
        try {
            StructureShape shape = Deployables.STEAMBOAT_PUBLIC.shapeOrNull();
            if (shape == null) {
                LOGGER.at(Level.WARNING).log("Old shuttles of %s not removed: unreadable prefab", world.getName());
                return;
            }
            for (BalloonRegistry.Entry e : BalloonRegistry.entriesOfKind(world, Deployables.STEAMBOAT_PUBLIC_KIND)) {
                try {
                    removeOne(world, shape, e);
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("Old shuttle at (%d, %d, %d) not removed", e.x(), e.y(), e.z());
                    Telemetry.error("boat.legacy", ex, Deployables.STEAMBOAT_PUBLIC_KIND, "remove");
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Old shuttles of %s not removed", world.getName());
        }
    }

    private static void removeOne(World world, StructureShape shape, BalloonRegistry.Entry e) {
        Vector3i origin = new Vector3i(e.x(), e.y(), e.z());
        int[] box = SkiffPacker.worldBox(shape, origin, e);
        if (SectionBlocks.sectionsLoaded(world.getChunkStore(), box[0], box[1], box[2], box[3], box[4], box[5])) {
            remove(world, shape, e, origin);
            return;
        }
        String key = world.getName() + ":" + e.x() + ":" + e.y() + ":" + e.z();
        if (!LOADING.add(key)) {
            return;
        }
        try {
            SectionBlocks.loadSections(world.getChunkStore(), box[0], box[1], box[2], box[3], box[4], box[5])
                    .whenComplete((v, t) -> {
                        try {
                            world.execute(() -> {
                                LOADING.remove(key);
                                afterLoad(world, shape, e, origin, box);
                            });
                        } catch (RuntimeException ex) {
                            LOADING.remove(key);
                        }
                    });
        } catch (RuntimeException ex) {
            LOADING.remove(key);
            throw ex;
        }
    }

    /** World thread, once the load has completed: removes the shuttle if it is still there and its chunks are loaded. */
    private static void afterLoad(World world, StructureShape shape, BalloonRegistry.Entry e, Vector3i origin, int[] box) {
        try {
            if (BalloonRegistry.get(world, origin, e.rotation(), Deployables.STEAMBOAT_PUBLIC_KIND) == null) {
                return;
            }
            if (!SectionBlocks.sectionsLoaded(world.getChunkStore(), box[0], box[1], box[2], box[3], box[4], box[5])) {
                LOGGER.at(Level.WARNING).log("Old shuttle at (%d, %d, %d): chunks not loaded, kept", e.x(), e.y(), e.z());
                return;
            }
            remove(world, shape, e, origin);
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Old shuttle at (%d, %d, %d) not removed", e.x(), e.y(), e.z());
            Telemetry.error("boat.legacy", ex, Deployables.STEAMBOAT_PUBLIC_KIND, "remove");
        }
    }

    private static void remove(World world, StructureShape shape, BalloonRegistry.Entry e, Vector3i origin) {
        StructureRemoval.Result removal = StructureRemoval.remove(world.getEntityStore().getStore(), world,
                Deployables.STEAMBOAT_PUBLIC, shape, origin, e.rotation());
        if (removal.error() != null) {
            LOGGER.at(Level.WARNING).log("Old shuttle at (%d, %d, %d) not removed", e.x(), e.y(), e.z());
            return;
        }
        Integer line = AirshipManager.spec(Deployables.STEAMBOAT_PUBLIC).waterlineY;
        if (line != null) {
            SteamboatWater.flood(world, shape, origin, e.rotation(), line);
        }
    }
}
