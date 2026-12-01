package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.BuildingPaste;

import java.util.List;

/**
 * The slices of one paste: the entries of a {@link PastePlan} written from a cursor, as many as the cell count and the time allow.
 * World thread only. The cursor moves only when a cell is handled, so a section that is not in memory holds the paste on that cell.
 */
final class PasteJob implements BuildingPaste {
    /** What a sink did with an entry. */
    enum Result { WRITTEN, SKIPPED, UNLOADED }

    /** Writes the entries into the world. */
    interface Sink {
        Result write(PastePlan.Entry entry);

        /** Called at the start of every slice: what the sink kept from the last one (section references) is stale. */
        default void beginSlice() {
        }
    }

    /** Tries of a cell whose section is not in memory before it is skipped. */
    static final int STALL_LIMIT = 40;

    private final List<PastePlan.Entry> entries;
    private final Sink sink;
    private final int[] origin;
    private int next;
    private int stalls;
    private long nanos;
    private boolean skippedLogged;
    private Runnable onSkip = () -> { };

    /** origin is the world cell {x, y, z} the entries are relative to. */
    PasteJob(List<PastePlan.Entry> entries, Sink sink, int[] origin) {
        this.entries = entries;
        this.sink = sink;
        this.origin = origin;
    }

    /** Called once, with the first cell skipped for want of a loaded section. */
    PasteJob onSkip(Runnable r) {
        this.onSkip = r;
        return this;
    }

    @Override
    public int total() {
        return entries.size();
    }

    @Override
    public int written() {
        return next;
    }

    @Override
    public boolean done() {
        return next >= entries.size();
    }

    @Override
    public long nanos() {
        return nanos;
    }

    @Override
    public int[] lastCell() {
        for (int i = entries.size() - 1; i >= 0; i--) {
            PastePlan.Entry e = entries.get(i);
            if (e.writesBlock()) {
                return new int[] {origin[0] + e.x(), origin[1] + e.y(), origin[2] + e.z()};
            }
        }
        return null;
    }

    @Override
    public int step(int maxCells, long maxNanos) {
        long start = System.nanoTime();
        sink.beginSlice();
        int handled = 0;
        while (next < entries.size() && handled < Math.max(1, maxCells)) {
            Result r = sink.write(entries.get(next));
            if (r == Result.UNLOADED) {
                stalls++;
                if (stalls < STALL_LIMIT) {
                    break;
                }
                // the section never came back: the cell is left as it is, the rest of the building goes on
                if (!skippedLogged) {
                    skippedLogged = true;
                    onSkip.run();
                }
            }
            stalls = 0;
            next++;
            handled++;
            if (System.nanoTime() - start >= maxNanos) {
                break;
            }
        }
        nanos += System.nanoTime() - start;
        return handled;
    }
}
