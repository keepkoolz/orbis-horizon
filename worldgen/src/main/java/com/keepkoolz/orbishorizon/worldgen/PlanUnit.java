package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.IntBinaryOperator;

/**
 * One unit of planning of a builder (a plot, a road region, a tree search, an apron) made on the planning thread of the builders, never on
 * the world thread. The world thread only reads cells into a {@link CellCache}, under its tick budget, and waits for the result:
 * <ol>
 * <li>before the first round the world thread reads what the unit is known to need: the columns of its read box from above the height
 * hint down to solid ground, or the neighbourhood and the trees around its seeds;</li>
 * <li>a round of the planner runs on the planning thread over a {@link CellView#guessing} view of the cells read so far;</li>
 * <li>when the round found every cell it asked for, its result is the result of the unit (it read real cells only, so it is what the
 * planner gives on the world itself);</li>
 * <li>otherwise the world thread reads the cells the round missed with what lies around them (the column below a cell down to solid
 * ground, and for a tree search the cells around it and the whole tree it belongs to), a slice of the budget per tick, and a new round
 * starts.</li>
 * </ol>
 * A unit that needs more than {@link #MAX_ROUNDS} rounds or more than {@link #MAX_WORKER_NANOS} of planning time gives up: {@link #failed}
 * is true and the builder drops what the unit was for (a plot, a tree batch, a road region, a site), it never raises. The cells read
 * are kept for the whole unit: nothing is written in the area while it is planned. The planner must be a pure function of the view (no
 * world, no chunk), it runs on another thread. Every method but the planner runs on the world thread.
 */
final class PlanUnit<T> {
    /** A planner: a pure function of the cells. */
    interface Planner<T> {
        T plan(CellView view);
    }

    /** What is read around a missing cell: the column below it (ground scans), or the cells around it and their tree (tree searches). */
    enum Ahead { COLUMN, TREE }

    /** Most rounds of one unit: past it the unit gives up. */
    static final int MAX_ROUNDS = 24;
    /** Most planning time of one unit, all rounds together: past it the unit gives up. */
    static final long MAX_WORKER_NANOS = 3_000_000_000L;
    /** Deepest read-ahead below the cell a column starts from. */
    static final int COLUMN_DEPTH = 96;
    /** Most tree cells a unit reads ahead by following trees (the biggest wood component searched has 8 000 cells, the biggest tree crown 8 000 leaves). */
    static final int FLOOD_CELLS = 16_000;
    /**
     * Leaf steps a tree read-ahead follows from the wood it started at: the near cut of {@link TreeCut} reaches NEAR_REACH steps from the wood
     * and looks LEAF_REACH steps further for the wood that holds a leaf. Wood is followed whatever its distance, but each leaf step spends
     * one, so the canopy of a forest is not read whole for every batch of seeds (the cells further out are asked for by a round).
     */
    static final int FLOOD_LEAF_STEPS = TreeCut.NEAR_REACH + TreeCut.LEAF_REACH;

    private static final int CELL = 0, COLUMN = 1, AROUND = 2, FLOOD_TREE = 3, FLOOD_WOOD = 4;

    private static final Object LOCK = new Object();
    private static ExecutorService worker;
    private static boolean stopped;

    private final Planner<T> planner;
    private final CellCache cache = new CellCache();
    private final IntBinaryOperator hint;
    private final int yMin;
    private final int yMax;
    private final Executor executor;
    private final Ahead ahead;
    /** Cells to read before the next round: {x, y, z, mode, lowest y of a column}. */
    private final ArrayDeque<int[]> toRead = new ArrayDeque<>();
    /** Tree cells whose neighbours were queued already. */
    private final Set<Long> expanded = new HashSet<>();
    /** Tree cells of a tree read-ahead whose neighbours were queued, with the leaf steps they had left. */
    private final java.util.Map<Long, Integer> expandedLeft = new java.util.HashMap<>();
    private int floodLeft = FLOOD_CELLS;
    private RoundTask<T> job;
    private int rounds;
    private boolean done;
    private boolean failed;
    private boolean cancelled;
    private String failure = "";
    private T result;
    private long workerNanos;
    private long workerTotal;
    private long readNanos;
    private long slowestRead;
    private long workerCpu;
    private int reads;
    private boolean timed;

    private record Round<T>(T value, List<int[]> missing, long nanos, long cpu, Throwable error) {
    }

    /** A round handed to the planning thread. Cancelled before it runs, it never runs and its future is cancelled. */
    private static final class RoundTask<T> implements Runnable {
        final CompletableFuture<Round<T>> future = new CompletableFuture<>();
        final java.util.function.Supplier<Round<T>> body;
        volatile boolean cancelled;

        RoundTask(java.util.function.Supplier<Round<T>> body) {
            this.body = body;
        }

        @Override
        public void run() {
            if (cancelled) {
                future.cancel(false);
                return;
            }
            try {
                future.complete(body.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        }

        void cancel() {
            cancelled = true;
            future.cancel(false);
        }
    }

    PlanUnit(Planner<T> planner, IntBinaryOperator hint, int yMin, int yMax, Ahead ahead) {
        this(planner, hint, yMin, yMax, ahead, null);
    }

    /** executor null: the planning thread of the builders. */
    PlanUnit(Planner<T> planner, IntBinaryOperator hint, int yMin, int yMax, Ahead ahead, Executor executor) {
        this.planner = planner;
        this.hint = hint;
        this.yMin = yMin;
        this.yMax = yMax;
        this.ahead = ahead;
        this.executor = executor;
    }

    /** The planning thread of the builders, started on first use; null once {@link #stop} was called and before the next {@link #start}. */
    static Executor executor() {
        synchronized (LOCK) {
            if (stopped) {
                return null;
            }
            if (worker == null) {
                ThreadPoolExecutor ex = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
                    Thread t = new Thread(r, "OrbisHorizon-Worldgen-Build");
                    t.setDaemon(true);
                    t.setPriority(Thread.NORM_PRIORITY - 1);
                    return t;
                });
                ex.allowCoreThreadTimeOut(true);
                worker = ex;
            }
            return worker;
        }
    }

    /** Longest wait of a builder for a read-ahead before it goes on without it. */
    static final long READ_AHEAD_WAIT_NANOS = 10_000_000_000L;

    /**
     * Runs a read-ahead (prefabs read into memory) on the planning thread. The builder that needs what it reads waits for the future
     * without blocking, see {@link #readAheadOver}: a paste that started while the read-ahead still held the prefab would wait for it on
     * the world thread. Null when it could not be queued.
     */
    static CompletableFuture<Void> readAhead(Runnable r) {
        Executor ex = executor();
        if (ex == null) {
            return null;
        }
        try {
            return CompletableFuture.runAsync(r, ex);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            return null;
        }
    }

    /** True when the read-ahead is over (or failed, or was never queued), or when it was started more than 10 s ago. */
    static boolean readAheadOver(CompletableFuture<Void> f, long startedNanos) {
        return f == null || f.isDone() || System.nanoTime() - startedNanos > READ_AHEAD_WAIT_NANOS;
    }

    /** Lets the planning thread start again (the extension starts). */
    static void start() {
        synchronized (LOCK) {
            stopped = false;
        }
    }

    /**
     * Stops the planning thread (the extension stops). The rounds still queued are cancelled and the units that wait for them, or that
     * would start one, wait from then on: the build resumes from its saved step at the next start.
     */
    static void stop() {
        ExecutorService ex;
        synchronized (LOCK) {
            ex = worker;
            worker = null;
            stopped = true;
        }
        if (ex != null) {
            for (Runnable r : ex.shutdownNow()) {
                if (r instanceof RoundTask<?> t) {
                    t.cancel();
                }
            }
        }
    }

    /** Measures the time of the cell reads, see {@link #takeReadNanos}. */
    PlanUnit<T> timed() {
        this.timed = true;
        return this;
    }

    /** Reads the columns of a box {minX, maxX, minZ, maxZ} before the first round, from above the height hint down to solid ground. */
    PlanUnit<T> columns(int[] box) {
        for (int x = box[0]; x <= box[1]; x++) {
            for (int z = box[2]; z <= box[3]; z++) {
                int top = Math.min(yMax, hint.applyAsInt(x, z) + WorldColumns.SCAN_UP);
                toRead.add(new int[] {x, top, z, COLUMN, Math.max(yMin, top - COLUMN_DEPTH)});
            }
        }
        return this;
    }

    /** Reads the cells around each seed {x, y, z}, and the trees they touch, before the first round. */
    PlanUnit<T> around(List<int[]> seeds) {
        for (int[] s : seeds) {
            toRead.add(new int[] {s[0], s[1], s[2], AROUND, 0});
        }
        return this;
    }

    /** Stops the unit: a round still queued never runs, nothing more is read or started. */
    void cancel() {
        cancelled = true;
        if (job != null) {
            job.cancel();
        }
        toRead.clear();
    }

    /**
     * Moves the unit on: harvests a finished round, reads the cells it missed (and what lies around them) while room says there is time
     * and budget (one unit of budget per cell), starts the next round. True once the unit is over: its result is known, or it gave up
     * ({@link #failed}). A planner that fails on real cells raises its error here.
     */
    boolean step(CellCache.Source source, int[] budget, BooleanSupplier room) {
        if (done) {
            return true;
        }
        if (cancelled) {
            return false;
        }
        if (job != null) {
            if (!job.future.isDone() || job.future.isCancelled()) {
                // a cancelled round (the extension stops) is never answered: the unit waits
                return false;
            }
            Round<T> r;
            try {
                r = job.future.join();
            } catch (RuntimeException ex) {
                job = null;
                throw new IllegalStateException("planning round failed", ex);
            }
            job = null;
            workerNanos += r.nanos();
            workerTotal += r.nanos();
            workerCpu += Math.max(0, r.cpu());
            if (r.missing().isEmpty()) {
                if (r.error() != null) {
                    throw r.error() instanceof RuntimeException re ? re : new IllegalStateException(r.error());
                }
                result = r.value();
                done = true;
                return true;
            }
            rounds++;
            if (rounds >= MAX_ROUNDS || workerTotal >= MAX_WORKER_NANOS) {
                failure = rounds >= MAX_ROUNDS ? "more than " + MAX_ROUNDS + " rounds" : "more than " + MAX_WORKER_NANOS / 1_000_000 + " ms of planning";
                failed = true;
                done = true;
                return true;
            }
            for (int[] c : r.missing()) {
                toRead.add(new int[] {c[0], c[1], c[2], ahead == Ahead.TREE ? AROUND : COLUMN, Math.max(yMin, c[1] - COLUMN_DEPTH)});
            }
        }
        long t0 = System.nanoTime();
        long last = t0;
        while (!toRead.isEmpty() && room.getAsBoolean()) {
            readOne(toRead.poll(), source, budget);
            long now = System.nanoTime();
            long one = now - last;
            last = now;
            slowestRead = Math.max(slowestRead, one);
            if (one >= TickProbe.SLOW_OP_NANOS) {
                // a read that stalled (a lock, a pause): the tick ends here, the reads go on at the next one
                break;
            }
        }
        if (timed) {
            readNanos += last - t0;
        }
        if (!toRead.isEmpty()) {
            return false;
        }
        submit();
        return false;
    }

    /** Reads one queued cell if it is not known yet, then queues what lies around it. */
    private void readOne(int[] item, CellCache.Source source, int[] budget) {
        int x = item[0], y = item[1], z = item[2], mode = item[3];
        if (WorldgenApi.world().outOfHeight(y)) {
            return;
        }
        long k = TreeCut.key(x, y, z);
        int slot = cache.find(k);
        if (slot < 0) {
            source.read(x, y, z, cache);
            reads++;
            budget[0]--;
            slot = cache.find(k);
        }
        String id = slot < 0 ? null : cache.id(slot);
        int flags = slot < 0 ? 0 : cache.flags(slot);
        switch (mode) {
            case COLUMN -> {
                // the scan of a column goes down to solid ground: the cells below are read now, not one round each
                if ((flags & CellCache.SOLID) == 0 && (flags & CellCache.LOADED) != 0 && y - 1 >= item[4]) {
                    toRead.addFirst(new int[] {x, y - 1, z, COLUMN, item[4]});
                }
                if (GenClear.isWood(id)) {
                    flood(x, y, z, FLOOD_WOOD);
                }
            }
            case AROUND -> {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (dx != 0 || dy != 0 || dz != 0) {
                                toRead.addFirst(new int[] {x + dx, y + dy, z + dz, CELL, 0});
                            }
                        }
                    }
                }
                if (GenClear.isTree(id)) {
                    floodTree(x, y, z, id, FLOOD_LEAF_STEPS);
                }
            }
            case FLOOD_TREE -> {
                if (GenClear.isTree(id)) {
                    floodTree(x, y, z, id, item[4]);
                }
            }
            case FLOOD_WOOD -> {
                if (GenClear.isWood(id)) {
                    flood(x, y, z, mode);
                }
            }
            default -> {
                if (ahead == Ahead.TREE && GenClear.isTree(id)) {
                    floodTree(x, y, z, id, FLOOD_LEAF_STEPS);
                }
            }
        }
    }

    /**
     * Queues the 26 neighbours of a tree cell (wood: with the steps it has left, a leaf: with one less, none when it has none left),
     * once for the most steps the cell had, within the flood allowance of the unit.
     */
    private void floodTree(int x, int y, int z, String id, int left) {
        int give = GenClear.isLeaf(id) ? left - 1 : left;
        if (give < 0 || floodLeft <= 0) {
            return;
        }
        Integer seen = expandedLeft.get(TreeCut.key(x, y, z));
        if (seen != null && seen >= left) {
            return;
        }
        expandedLeft.put(TreeCut.key(x, y, z), left);
        floodLeft--;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        toRead.add(new int[] {x + dx, y + dy, z + dz, FLOOD_TREE, give});
                    }
                }
            }
        }
    }

    /** Queues the 26 neighbours of a wood cell once, within the flood allowance of the unit. */
    private void flood(int x, int y, int z, int mode) {
        if (floodLeft <= 0 || !expanded.add(TreeCut.key(x, y, z))) {
            return;
        }
        floodLeft--;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        toRead.add(new int[] {x + dx, y + dy, z + dz, mode, 0});
                    }
                }
            }
        }
    }

    private void submit() {
        Executor ex = executor != null ? executor : executor();
        CellCache cells = cache;
        RoundTask<T> task = new RoundTask<>(() -> {
            long t0 = System.nanoTime();
            long c0 = TickProbe.cpuNanos();
            CellView view = CellView.guessing(cells, hint, yMin, yMax);
            T value = null;
            Throwable error = null;
            try {
                value = planner.plan(view);
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                error = e;
            }
            return new Round<>(value, view.missing(), System.nanoTime() - t0, TickProbe.delta(c0, TickProbe.cpuNanos()), error);
        });
        job = task;
        if (ex == null) {
            // the extension stops: the round is never run, the unit waits
            task.cancel();
            return;
        }
        try {
            ex.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            task.cancel();
        }
    }

    /** The result, once {@link #step} returned true and the unit did not give up. */
    T result() {
        return result;
    }

    /** True when the unit gave up (too many rounds or too much planning time): its result is null. */
    boolean failed() {
        return failed;
    }

    /** Why the unit gave up. */
    String failure() {
        return failure;
    }

    /** True while a round runs or waits on the planning thread: the world thread has nothing to do for the unit. */
    boolean waiting() {
        return job != null && !job.future.isDone();
    }

    /** The nanoseconds of planning-thread work harvested since the last call. */
    long takeWorkerNanos() {
        long n = workerNanos;
        workerNanos = 0;
        return n;
    }

    /** All the planning-thread work of the unit so far. */
    long workerTotal() {
        return workerTotal;
    }

    /** The nanoseconds spent reading cells since the last call (0 unless {@link #timed}). */
    long takeReadNanos() {
        long n = readNanos;
        readNanos = 0;
        return n;
    }

    /** The longest single cell read since the last call, in nanoseconds. */
    long takeSlowestRead() {
        long n = slowestRead;
        slowestRead = 0;
        return n;
    }

    /** The cells read since the last call. */
    int takeReads() {
        int r = reads;
        reads = 0;
        return r;
    }

    /** The rounds that missed cells so far. */
    int rounds() {
        return rounds;
    }

    /** The cells read for the unit. */
    int cells() {
        return cache.size();
    }

    /** The journal line of a unit that is over: what it was for, its rounds, cells and planning time. */
    String summary(String what) {
        return what + (failed ? " given up (" + failure + ")" : " planned") + " in " + (rounds + 1) + " rounds, " + cache.size() + " cells, "
                + workerTotal / 1000 + " us of planning (processor " + workerCpu / 1000 + " us)";
    }
}
