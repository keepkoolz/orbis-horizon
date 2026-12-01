package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.metrics.metric.HistoricMetric;
import com.hypixel.hytale.server.core.universe.world.World;

/**
 * The time a builder may use in one world tick, from how loaded the world is. When the world ticks are long (chunks generating, a
 * player arriving, a garbage collection) the builder uses a smaller share of the tick, or skips a few ticks, and goes back to the full
 * share once the ticks are short again. Only the timing changes: the blocks written never depend on it. The decision is pure
 * ({@link #nanos}), reading the world is {@link #loadNanos}.
 */
final class TickBudget {
    /** Time a builder may use in a tick of a calm world. */
    static final long BASE_NANOS = 8_000_000L;
    /** Time in a busy world (the ticks use more than BUSY_SHARE of their step). */
    static final long BUSY_NANOS = 3_000_000L;
    /** Time in an overloaded world, once the skipped ticks are used up. */
    static final long MIN_NANOS = 1_500_000L;
    static final double BUSY_SHARE = 0.6;
    /** Ticks in a row a builder may skip while the world is overloaded. */
    static final int MAX_SKIPS = 3;
    /** Wait before a skipped tick is tried again. */
    static final long SKIP_DELAY_MS = 40;

    private TickBudget() {
    }

    /**
     * The nanoseconds a builder may work, or 0 to skip this tick. loadNanos is the length of the recent world ticks, stepNanos the
     * length of a tick at the world's rate, skipped the ticks skipped in a row so far.
     */
    static long nanos(long loadNanos, long stepNanos, int skipped) {
        if (stepNanos <= 0 || loadNanos < stepNanos * BUSY_SHARE) {
            return BASE_NANOS;
        }
        if (loadNanos < stepNanos) {
            return BUSY_NANOS;
        }
        return skipped < MAX_SKIPS ? 0 : MIN_NANOS;
    }

    /** The longer of the last world tick and the average of the recent ones, 0 when the game does not say. Never throws. */
    static long loadNanos(World world) {
        try {
            HistoricMetric m = world.getBufferedTickLengthMetricSet();
            if (m == null) {
                return 0;
            }
            long last = m.getLastValue();
            double avg = m.getAverage(0);
            return Math.max(last, (long) avg);
        } catch (RuntimeException | LinkageError e) {
            return 0;
        }
    }

    static long stepNanos(World world) {
        try {
            return world.getTickStepNanos();
        } catch (RuntimeException | LinkageError e) {
            return 50_000_000L;
        }
    }
}
