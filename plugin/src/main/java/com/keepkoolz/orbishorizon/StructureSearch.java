package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.keepkoolz.orbishorizon.api.RumourPlace;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.logging.Level;

/**
 * The structures of the game around a tavern, found off every game thread. One search per tavern and per day, on a single daemon
 * thread: the places are cached and shared by every player, the entries of the days gone are dropped. A search that fails (any
 * exception, a missing class) or that is not finished after {@link #TIMEOUT_MS} gives no place for that day, with one warning for the
 * whole run of the server.
 */
final class StructureSearch {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** Longest a search may take before the day gets no place from it, in milliseconds. */
    static final long TIMEOUT_MS = 10_000;
    /** Places kept per family. */
    static final int MAX_PER_FAMILY = 4;
    /** Extra results asked of the game for each family: the nearest ones may lie closer than the tavern allows and are dropped. */
    private static final int SPARE = 4;
    private static final int QUEUE = 16;

    /** A structure found by the game: its prefab key and its position. */
    record Hit(String prefabKey, int x, int y, int z) {
    }

    /** The game search for one family: the nearest structures of a prefab key around a point, nearest first. */
    interface Finder {
        List<Hit> find(String key, int x, int z, int radius, int max);
    }

    private static final class Entry {
        final long day;
        final long startedMs;
        /** Null until the search is over or timed out. */
        List<RumourPlace> result;

        Entry(long day, long startedMs) {
            this.day = day;
            this.startedMs = startedMs;
        }
    }

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final LongSupplier clock;
    private final AtomicBoolean alerted = new AtomicBoolean();
    private volatile ThreadPoolExecutor executor;

    StructureSearch() {
        this(System::currentTimeMillis);
    }

    StructureSearch(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * Starts the search for a tavern and a day unless one is under way or done. Never blocks. The finder is only called on the
     * search thread. A null finder (a world that does not use the generator of the game) or a refused task gives an empty result.
     */
    void start(String tavernId, long day, int x, int z, List<RumourFamilies.Family> families, Finder finder) {
        try {
            long now = clock.getAsLong();
            cache.values().removeIf(e -> e.day != day);
            Entry fresh = new Entry(day, now);
            Entry old = cache.putIfAbsent(tavernId, fresh);
            if (old != null) {
                return;
            }
            if (finder == null || families.isEmpty()) {
                finish(fresh, List.of());
                return;
            }
            try {
                executor().execute(() -> run(fresh, x, z, families, finder));
            } catch (RejectedExecutionException e) {
                finish(fresh, List.of());
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot start the rumour search");
            Telemetry.error("rumours", e, null, "search.start");
        }
    }

    /** True when the places of that tavern and day are known (possibly none): the search is over or has timed out. Never blocks. */
    boolean ready(String tavernId, long day) {
        Entry e = cache.get(tavernId);
        if (e == null || e.day != day) {
            return false;
        }
        synchronized (e) {
            if (e.result == null && clock.getAsLong() - e.startedMs >= TIMEOUT_MS) {
                e.result = List.of();
                alert("timeout", new IllegalStateException("structure search not finished after " + TIMEOUT_MS + " ms"));
            }
            return e.result != null;
        }
    }

    /** The places of that tavern and day, empty while the search is not ready. */
    List<RumourPlace> places(String tavernId, long day) {
        if (!ready(tavernId, day)) {
            return List.of();
        }
        Entry e = cache.get(tavernId);
        if (e == null) {
            return List.of();
        }
        synchronized (e) {
            return e.result == null ? List.of() : e.result;
        }
    }

    /** Waits for the search thread to end its queue (tests). */
    void shutdown() {
        ThreadPoolExecutor x = executor;
        if (x != null) {
            x.shutdown();
        }
    }

    private ThreadPoolExecutor executor() {
        ThreadPoolExecutor x = executor;
        if (x == null) {
            synchronized (this) {
                x = executor;
                if (x == null) {
                    x = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(QUEUE), r -> {
                        Thread t = new Thread(r, "OrbisHorizon-Rumours-Search");
                        t.setDaemon(true);
                        return t;
                    });
                    x.allowCoreThreadTimeOut(true);
                    executor = x;
                }
            }
        }
        return x;
    }

    private void run(Entry entry, int x, int z, List<RumourFamilies.Family> families, Finder finder) {
        try {
            List<RumourPlace> out = new ArrayList<>();
            for (RumourFamilies.Family f : families) {
                if (clock.getAsLong() - entry.startedMs >= TIMEOUT_MS) {
                    return;
                }
                int kept = 0;
                for (Hit h : finder.find(f.key(), x, z, RumourDraw.MAX_DISTANCE, MAX_PER_FAMILY + SPARE)) {
                    if (kept >= MAX_PER_FAMILY) {
                        break;
                    }
                    if (RumourDraw.distance(x, z, h.x(), h.z()) < RumourDraw.MIN_DISTANCE) {
                        continue;
                    }
                    out.add(new RumourPlace("prefab:" + f.key() + ":" + h.x() + "," + h.y() + "," + h.z(), f.kind(), h.x(), h.y(), h.z(), null));
                    kept++;
                }
            }
            finish(entry, out);
        } catch (RuntimeException | LinkageError e) {
            alert("search", e);
            finish(entry, List.of());
        }
    }

    /** Publishes a result unless the timeout already gave the day an empty one. */
    private static void finish(Entry entry, List<RumourPlace> result) {
        synchronized (entry) {
            if (entry.result == null) {
                entry.result = List.copyOf(result);
            }
        }
    }

    private void alert(String phase, Throwable t) {
        if (alerted.compareAndSet(false, true)) {
            LOGGER.at(Level.WARNING).withCause(t).log("Rumours: the search of the structures of the game gives nothing (%s)", phase);
            Telemetry.error("rumours", t, null, phase);
        }
    }
}
