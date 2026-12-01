package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.logging.Level;

/**
 * Lets a finished settlement settle: the plants of the chunks the settlement covers are marked so that the game applies its block
 * physics to them once (see {@link com.keepkoolz.orbishorizon.api.WorldAccess#markTickingSection}), so that tree pieces that the cut
 * left without support (a leaf, a bracket fungus, a vine) break and fall, then removes the items they dropped. Once per settlement,
 * started after every write of the settlement, on the world thread inside a short time slice per tick (the work stops in the middle
 * of a section when the slice ends), and the clean-up is one delayed task, never a system that runs every tick.
 */
final class SettlementSettle {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Blocks around the plan that are settled too: the crown of a cut tree reaches past the bounds of the plan. */
    static final int MARGIN = 16;
    /** Time one tick may spend marking blocks, measured inside the loop. */
    static final long SLICE_NANOS = 1_000_000L;
    /** Sections of a chunk column. */
    static final int SECTIONS = 10;
    /**
     * Wait between the last chunk marked and the removal of the dropped items. A block that breaks lets its neighbours test their own
     * support at the next tick, so a crown comes down a ring of leaves per tick (a dozen at most) and the marked chunks are ticked by the
     * game over the following ticks: three seconds cover that and stay far below the minutes a dropped item lives.
     */
    static final long CLEAN_DELAY_MS = 3_000L;
    private static ScheduledExecutorService cleaner;

    private SettlementSettle() {
    }

    /** The chunks {x, z} (32 blocks wide) that cover the box widened by margin, row by row. */
    static List<int[]> chunks(int minX, int minZ, int maxX, int maxZ, int margin) {
        int x0 = Math.floorDiv(minX - margin, 32);
        int x1 = Math.floorDiv(maxX + margin, 32);
        int z0 = Math.floorDiv(minZ - margin, 32);
        int z1 = Math.floorDiv(maxZ + margin, 32);
        List<int[]> out = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                out.add(new int[] {x, z});
            }
        }
        return out;
    }

    /** World thread: starts the settling of the area (a box in blocks). Never raises. */
    static void start(World world, String name, int minX, int minZ, int maxX, int maxZ, long builtFromNanos) {
        try {
            new Run(world, name, minX, minZ, maxX, maxZ, builtFromNanos).step();
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("%s: settling not started", name);
            WorldgenApi.telemetry().error("worldgen", ex, null, "settle");
        }
    }

    private static synchronized ScheduledExecutorService cleaner() {
        if (cleaner == null) {
            cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "OrbisHorizon-Worldgen-Settle");
                t.setDaemon(true);
                return t;
            });
        }
        return cleaner;
    }

    /** Marks one section from a resume state until the deadline, returns the blocks marked (WorldAccess.markTickingSection). */
    interface Marker {
        int mark(int chunkX, int sectionY, int chunkZ, int[] state, long deadlineNanos);
    }

    /**
     * The budgeted walk over the sections of a list of chunks: runSlice works until the clock reaches the deadline, possibly in the middle
     * of a section, and the next call goes on from there.
     */
    static final class Slicer {
        private final List<int[]> chunks;
        private final Marker marker;
        private final LongSupplier clock;
        private int chunk;
        private int section;
        private int[] state = {-1, 0};
        int sections;
        int sectionsMarked;
        long blocks;
        int slices;

        Slicer(List<int[]> chunks, Marker marker, LongSupplier clock) {
            this.chunks = chunks;
            this.marker = marker;
            this.clock = clock;
        }

        boolean finished() {
            return chunk >= chunks.size();
        }

        /** Returns true once every section is done. Never works past the deadline by more than one block mark. */
        boolean runSlice(long deadlineNanos) {
            slices++;
            while (chunk < chunks.size() && clock.getAsLong() < deadlineNanos) {
                int[] c = chunks.get(chunk);
                int n = marker.mark(c[0], section, c[1], state, deadlineNanos);
                blocks += n;
                if (n > 0) {
                    sectionsMarked++;
                }
                if (state[1] == 1) {
                    sections++;
                    state = new int[] {-1, 0};
                    if (++section >= SECTIONS) {
                        section = 0;
                        chunk++;
                    }
                }
            }
            return finished();
        }
    }

    private static final class Run {
        private final World world;
        private final String name;
        private final int minX;
        private final int minZ;
        private final int maxX;
        private final int maxZ;
        private final List<int[]> chunks;
        private final Slicer slicer;
        private final long builtFromNanos;
        private final long registeredNanos = System.nanoTime();
        private long workNanos;

        Run(World world, String name, int minX, int minZ, int maxX, int maxZ, long builtFromNanos) {
            this.world = world;
            this.name = name;
            this.minX = minX;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxZ = maxZ;
            this.builtFromNanos = builtFromNanos;
            this.chunks = chunks(minX, minZ, maxX, maxZ, MARGIN);
            this.slicer = new Slicer(chunks, (cx, cy, cz, st, deadline) ->
                    WorldgenApi.world().markTickingSection(world.getChunkStore(), cx, cy, cz, st, deadline), System::nanoTime);
        }

        void step() {
            try {
                long t0 = System.nanoTime();
                boolean done = slicer.runSlice(t0 + SLICE_NANOS);
                workNanos += System.nanoTime() - t0;
                if (!done) {
                    world.execute(this::step);
                    return;
                }
                if (LOGGER.at(Level.FINE).isEnabled()) {
                    long now = System.nanoTime();
                    LOGGER.at(Level.FINE).log("%s: settle done, %d chunks, %d sections read, %d with plants, %d blocks marked, %d slices, %d us of work, "
                            + "placement %d ms (build started to registered), settle %d ms (registered to done)", name, chunks.size(), slicer.sections,
                            slicer.sectionsMarked, slicer.blocks, slicer.slices, workNanos / 1000, (registeredNanos - builtFromNanos) / 1_000_000L,
                            (now - registeredNanos) / 1_000_000L);
                }
                cleaner().schedule(() -> clean(), CLEAN_DELAY_MS, TimeUnit.MILLISECONDS);
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("%s: settling stopped", name);
                WorldgenApi.telemetry().error("worldgen", ex, null, "settle");
            }
        }

        private void clean() {
            try {
                world.execute(() -> {
                    try {
                        int n = WorldgenApi.world().removeDroppedItems(world, minX - MARGIN, -1024, minZ - MARGIN, maxX + MARGIN, 4096, maxZ + MARGIN);
                        LOGGER.at(Level.FINE).log("%s: %d dropped items removed", name, n);
                    } catch (RuntimeException | LinkageError ex) {
                        LOGGER.at(Level.WARNING).withCause(ex).log("%s: dropped items not removed", name);
                        WorldgenApi.telemetry().error("worldgen", ex, null, "settle");
                    }
                });
            } catch (RuntimeException ex) {
                // the world is gone: nothing to clean
                LOGGER.at(Level.FINE).log("%s: world closed before the clean-up", name);
            }
        }
    }
}
