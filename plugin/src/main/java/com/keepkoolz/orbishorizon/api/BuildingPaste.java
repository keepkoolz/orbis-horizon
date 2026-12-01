package com.keepkoolz.orbishorizon.api;

/**
 * A paste of a prefab written a slice at a time, over several world ticks. Every method runs on the world thread. Writing a cell
 * twice is harmless, so a paste that is started again after a restart writes the same final blocks.
 */
public interface BuildingPaste {
    /** Cells the paste writes (blocks, and the fluids and block components of the cells that have them). */
    int total();

    /** Cells handled so far. */
    int written();

    /** True once every cell is handled. */
    boolean done();

    /**
     * Writes cells until maxCells are handled or maxNanos of the world thread are used, whichever comes first (always at least one
     * cell when the paste is not done). Returns the cells handled. Zero while the paste is not done means a section is not in memory:
     * the same cell is tried again at the next call, and skipped after a few tries.
     */
    int step(int maxCells, long maxNanos);

    /** The world thread time spent in step so far, in nanoseconds (for the journal). */
    long nanos();

    /** The world cell {x, y, z} written last, or null when the paste writes no block. */
    int[] lastCell();

    /** A paste done whole at the first step by the given action (the whole-building paste of an implementation without slices). */
    static BuildingPaste once(java.util.function.BooleanSupplier paste) {
        return new BuildingPaste() {
            private boolean done;

            @Override
            public int total() {
                return 1;
            }

            @Override
            public int written() {
                return done ? 1 : 0;
            }

            @Override
            public boolean done() {
                return done;
            }

            @Override
            public int step(int maxCells, long maxNanos) {
                if (done) {
                    return 0;
                }
                paste.getAsBoolean();
                done = true;
                return 1;
            }

            @Override
            public long nanos() {
                return 0;
            }

            @Override
            public int[] lastCell() {
                return null;
            }
        };
    }
}
