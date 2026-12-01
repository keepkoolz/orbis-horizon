package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.keepkoolz.orbishorizon.api.WorldAccess;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.List;

/**
 * What the FINE journal of a builder tick tells apart: the processor time of the thread (a tick much longer than its processor time
 * waited: a lock, a garbage collection pause, a thread the system did not run) and the garbage collection pauses of the JVM. Also the
 * check of the sections of a builder box through a reader kept by the builder: a section it saw before is checked without the lock of
 * the chunk map. Never throws: a measure the JVM does not give is -1.
 */
final class TickProbe {
    /** A single block read or write longer than this ends the work of the tick at once. */
    static final long SLOW_OP_NANOS = 2_000_000L;

    private static final ThreadMXBean THREADS = threads();
    private static final List<GarbageCollectorMXBean> PAUSES = pauses();

    private TickProbe() {
    }

    private static ThreadMXBean threads() {
        try {
            ThreadMXBean t = ManagementFactory.getThreadMXBean();
            return t.isCurrentThreadCpuTimeSupported() ? t : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** The collectors that count pauses: the ones named for pauses when there are some, else every collector but concurrent cycles. */
    private static List<GarbageCollectorMXBean> pauses() {
        List<GarbageCollectorMXBean> named = new ArrayList<>();
        List<GarbageCollectorMXBean> others = new ArrayList<>();
        try {
            for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) {
                String n = b.getName();
                if (n.contains("Pause")) {
                    named.add(b);
                } else if (!n.contains("Cycle") && !n.contains("Concurrent")) {
                    others.add(b);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            return List.of();
        }
        return named.isEmpty() ? others : named;
    }

    /** Processor time of the current thread in nanoseconds, -1 when the JVM does not give it. */
    static long cpuNanos() {
        if (THREADS == null) {
            return -1;
        }
        try {
            return THREADS.getCurrentThreadCpuTime();
        } catch (RuntimeException | LinkageError e) {
            return -1;
        }
    }

    /** Milliseconds of garbage collection pauses since the JVM started, -1 when the JVM does not give them. */
    static long gcPauseMillis() {
        if (PAUSES.isEmpty()) {
            return -1;
        }
        long sum = 0;
        try {
            for (GarbageCollectorMXBean b : PAUSES) {
                long t = b.getCollectionTime();
                if (t > 0) {
                    sum += t;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            return -1;
        }
        return sum;
    }

    /** The difference of two measures, -1 when either is missing. */
    static long delta(long before, long after) {
        return before < 0 || after < 0 ? -1 : Math.max(0, after - before);
    }

    /**
     * True when every section crossed by the box is loaded, the same answer as WorldAccess.sectionsLoaded, found through the reader: a
     * section the reader saw before is checked by its reference alone, without the lock of the chunk map that chunk loading holds.
     */
    static boolean sectionsLoaded(SectionReader reader, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int y0 = ChunkUtil.chunkCoordinate(Math.max(minY, ChunkUtil.MIN_Y));
        int y1 = ChunkUtil.chunkCoordinate(Math.min(maxY, WorldAccess.MAX_Y));
        for (int cx = ChunkUtil.chunkCoordinate(minX); cx <= ChunkUtil.chunkCoordinate(maxX); cx++) {
            for (int cy = y0; cy <= y1; cy++) {
                for (int cz = ChunkUtil.chunkCoordinate(minZ); cz <= ChunkUtil.chunkCoordinate(maxZ); cz++) {
                    if (reader.sectionAt(cx << ChunkUtil.BITS, cy << ChunkUtil.BITS, cz << ChunkUtil.BITS) == null) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
