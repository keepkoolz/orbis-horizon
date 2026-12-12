package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import com.keepkoolz.orbishorizon.api.BuildingPaste;
import com.keepkoolz.orbishorizon.api.BuildingVariation;
import com.keepkoolz.orbishorizon.api.StationInfo;
import com.keepkoolz.orbishorizon.api.StationKinds;
import com.keepkoolz.orbishorizon.api.WorldAccess;
import org.joml.Vector3i;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

/**
 * Builds a generated lone balloon station on the world thread in steps, like a plot of a village: the ground around the structure
 * is shaped before the paste (levelled footprint with its margin and rounded corners, fade band to the natural height, natural
 * surface block, plants, support rule: {@link PlotGround}), the trees that the earthworks touched and the ones that stand in the
 * flight square are cut whole ({@link TreeCut}), then the structure is pasted and registered. Every unit of work stays within
 * {@link VillageBuilder#WRITES_PER_TICK} block writes and reads per world tick. The step reached and the ground level are saved with
 * the entry: a restart resumes at the saved step and does it again from its beginning, at the saved ground level.
 */
final class LoneStationBuilder {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** The step of an entry: nothing written yet, the plot levelled to its level, trees cut, then the structure is placed. */
    static final int STEP_PLAN = 0;
    static final int STEP_GROUND = 1;
    static final int STEP_TREES = 2;
    static final int STEP_DONE = 3;
    private static final int SCAN_HEIGHT = 40;
    private static final int EMPTY_RUN = 4;
    private static final int SEED_BATCH = 64;
    private static final int SEED_SPAN = 8;
    private static final int LOAD_TRIES = 2;
    private static final int LOAD_TIMEOUT_S = 60;
    private static final int BOX_BELOW = 12;
    private static final int BOX_ABOVE = 40;
    private static final String EMPTY = "Empty";
    private static final String ANCHOR_BLOCK = "Orbis_Village_Anchor";
    private static final String NPC_BLOCK = "Orbis_Village_Npc_Spawn_Point";
    /** Entries being built: one run per entry. */
    private static final Set<GeneratedStations.Entry> RUNNING = ConcurrentHashMap.newKeySet();

    private LoneStationBuilder() {
    }

    /** A piece of work that goes on from tick to tick: does work until the budget is used, true when the step is finished. */
    private interface Task {
        boolean work(int[] budget);
    }

    /** Forgets the runs (the worlds are stopping). */
    static void clearRunning() {
        RUNNING.clear();
    }

    /** True when the entry has a run in progress. */
    static boolean running(GeneratedStations.Entry e) {
        return RUNNING.contains(e);
    }

    /**
     * Starts the build of the lone station of the entry at its active site, on the world thread. Does nothing when a run is going on.
     * Never throws.
     */
    static void start(World world, GeneratedStations.Entry e, WorldStationPlanner.Site site, ChunkGenerator generator, int seed, LoneStation.Shape shape) {
        if (!RUNNING.add(e)) {
            return;
        }
        try {
            new Run(world, e, site, generator, seed, shape).begin();
        } catch (RuntimeException | LinkageError ex) {
            RUNNING.remove(e);
            LOGGER.at(Level.WARNING).withCause(ex).log("%s: cannot start at (%d, %d)", GenerationListener.logName(e.kind), site.x(), site.z());
            WorldgenApi.telemetry().error("worldgen", ex, e.kind, "build");
            StationBuilder.abandonEntry(e, "build error");
        }
    }

    private static final class Run {
        private final World world;
        private final GeneratedStations.Entry e;
        private final WorldStationPlanner.Site site;
        private final ChunkGenerator generator;
        private final int seed;
        private final LoneStation.Shape shape;
        /** When this run was created, for the placement time of the settle log. */
        private final long createdNanos = System.nanoTime();
        private final BuildingTemplate t;
        private final VillagePlan.Placed b;
        /** The columns the earthworks may write: minX, maxX, minZ, maxZ. */
        private final int[] bounds;
        /** The box that is read and written: minX, minY, minZ, maxX, maxY, maxZ. */
        private final int[] box;
        private final VillageBuilder.HeightGrid heights;
        private final int yMin;
        private final int yMax;
        private final List<TreeCut.Touched> touched = new ArrayList<>();
        /** True once this run wrote the ground itself, so that touched holds the tree cells it replaced. */
        private boolean wroteHere;
        private int step;
        private Task task;
        private boolean stopped;
        private int loads;
        private int debt;
        /** When the work of the current tick began. */
        private long tickStart;
        /** System.nanoTime() at which the work of the current tick ends. */
        private long deadline;
        /** Ticks skipped in a row because the world was overloaded, see {@link TickBudget}. */
        private int skipped;
        /** True once the wait for unloaded sections was logged. */
        private boolean waitLogged;
        /** The structure is pasted a slice per tick (job), then pasted, and the apron writes planned and written so far (conclude spreads them over ticks). */
        private BuildingPaste job;
        private int slices;
        private boolean pasted;
        private List<PathPainter.BlockWrite> apronWrites;
        private int apronWritten;
        private PlanUnit<List<PathPainter.BlockWrite>> apronPlanning;
        /** Time of planning-thread work whose result came back during the current tick (FINE journal). */
        private long workerNanos;
        /** The units of planning of this run that are not over, cancelled when the run ends. */
        private final List<PlanUnit<?>> open = new ArrayList<>();
        /** The cells of the world as the units read them, through the reader of the run. */
        private CellCache.WorldSource source;
        /** The reader of the run, world thread only: a section it saw before is found again without the lock of the chunk map. */
        private SectionReader sections;
        /** Processor time and garbage collection pauses at the start of the tick, the longest single write and read (FINE journal). */
        private long cpuStarted;
        private long gcStarted;
        private long slowestWrite;
        private long slowestRead;
        /** True once a single write of the current tick stalled: no more work in this tick. */
        private boolean stalled;
        /** The read-ahead of the station prefab, waited for (without blocking) before its paste. */
        private java.util.concurrent.CompletableFuture<Void> warmed;
        private long warmStarted;

        Run(World world, GeneratedStations.Entry e, WorldStationPlanner.Site site, ChunkGenerator generator, int seed, LoneStation.Shape shape) {
            this.world = world;
            this.e = e;
            this.site = site;
            this.generator = generator;
            this.seed = seed;
            this.shape = shape;
            this.t = shape.template();
            this.b = LoneStation.placed(shape, site.x(), site.z(), site.rotation());
            int out = PlotGround.REACH + 4;
            this.bounds = new int[] {b.minX() - out, b.maxX() + out, b.minZ() - out, b.maxZ() + out};
            int[] flight = LoneStation.box(shape, site.x(), site.z(), site.rotation());
            int x0 = Math.min(bounds[0], flight[0]), x1 = Math.max(bounds[1], flight[2]);
            int z0 = Math.min(bounds[2], flight[1]), z1 = Math.max(bounds[3], flight[3]);
            this.heights = new VillageBuilder.HeightGrid(x0, x1, z0, z1, (x, z) -> generator.getHeight(seed, x, z));
            this.yMin = Math.max(ChunkUtil.MIN_Y, heights.lowest() - BOX_BELOW);
            this.yMax = Math.min(WorldAccess.MAX_Y, heights.highest() + BOX_ABOVE);
            this.box = new int[] {x0, yMin, z0, x1, yMax, z1};
        }

        void begin() {
            step = Math.max(STEP_PLAN, Math.min(e.step, STEP_DONE));
            if (shape.village()) {
                // the station prefab is read into memory on the planning thread, so its paste does not wait for the disk
                String prefab = shape.prefab();
                Rotation rotation = site.rotation();
                try {
                    warmStarted = System.nanoTime();
                    warmed = PlanUnit.readAhead(() -> WorldgenApi.warmPaste(prefab, rotation));
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.FINE).log("%s: prefab not read ahead: %s", GenerationListener.logName(e.kind), ex.toString());
                }
            }
            ensureLoaded(this::runStep);
        }

        private SectionReader reader() {
            if (sections == null) {
                sections = new SectionReader(world.getChunkStore());
            }
            return sections;
        }

        /** True when every section of the box is loaded, with one block more around it (a write on a section edge updates its neighbour). */
        private boolean loaded() {
            return TickProbe.sectionsLoaded(reader(), box[0] - 1, box[1], box[2] - 1, box[3] + 1, box[4], box[5] + 1);
        }

        private void finish() {
            stopped = true;
            RUNNING.remove(e);
            for (PlanUnit<?> u : open) {
                u.cancel();
            }
            open.clear();
        }

        /** Runs then once the sections of the box are in memory: one load, one more try, then the site is refused. */
        private void ensureLoaded(Runnable then) {
            if (loaded()) {
                loads = 0;
                then.run();
                return;
            }
            if (loads >= LOAD_TRIES && e.ground != Integer.MIN_VALUE) {
                // the ground work has begun: the entry never moves site nor gives up, it waits for the sections
                loads = 0;
                if (!waitLogged && LOGGER.at(Level.FINE).isEnabled()) {
                    waitLogged = true;
                    LOGGER.at(Level.FINE).log("%s: waiting for unloaded sections at (%d, %d), step %d", GenerationListener.logName(e.kind), site.x(), site.z(), step);
                }
                java.util.concurrent.CompletableFuture.delayedExecutor(10, TimeUnit.SECONDS).execute(() -> world.execute(() -> {
                    try {
                        if (!stopped && e.state == GeneratedStations.State.PLANNED) {
                            ensureLoaded(then);
                        } else {
                            finish();
                        }
                    } catch (RuntimeException | LinkageError ex) {
                        fail(ex);
                    }
                }));
                return;
            }
            if (loads >= LOAD_TRIES) {
                finish();
                if (step == STEP_PLAN) {
                    LOGGER.at(Level.WARNING).log("%s: site (%d, %d) refused, sections not loaded", GenerationListener.logName(e.kind), site.x(), site.z());
                    StationBuilder.nextSiteOf(world, e);
                } else {
                    StationBuilder.abandonEntry(e, "sections not loaded");
                }
                return;
            }
            loads++;
            WorldgenApi.world().loadSections(world.getChunkStore(), box[0] - 1, box[1], box[2] - 1, box[3] + 1, box[4], box[5] + 1)
                    .copy().orTimeout(LOAD_TIMEOUT_S, TimeUnit.SECONDS).whenComplete((v, th) -> {
                        try {
                            if (th != null) {
                                Throwable cause = th instanceof CompletionException && th.getCause() != null ? th.getCause() : th;
                                if (cause instanceof TimeoutException) {
                                    LOGGER.at(Level.WARNING).log("%s: section loading not finished after %d s at (%d, %d)", GenerationListener.logName(e.kind),
                                            LOAD_TIMEOUT_S, site.x(), site.z());
                                } else {
                                    LOGGER.at(Level.WARNING).withCause(cause).log("%s: cannot load the sections at (%d, %d)", GenerationListener.logName(e.kind),
                                            site.x(), site.z());
                                }
                                WorldgenApi.telemetry().error("worldgen", cause, e.kind, "load");
                            }
                            world.execute(() -> {
                                try {
                                    if (!stopped && e.state == GeneratedStations.State.PLANNED) {
                                        ensureLoaded(then);
                                    } else {
                                        finish();
                                    }
                                } catch (RuntimeException | LinkageError ex) {
                                    fail(ex);
                                }
                            });
                        } catch (RuntimeException | LinkageError ex) {
                            fail(ex);
                        }
                    });
        }

        private void fail(Throwable ex) {
            finish();
            LOGGER.at(Level.WARNING).withCause(ex).log("%s: cannot build at (%d, %d)", GenerationListener.logName(e.kind), site.x(), site.z());
            WorldgenApi.telemetry().error("worldgen", ex, e.kind, "build");
            StationBuilder.abandonEntry(e, "build error");
        }

        /** Nothing is written yet: the entry moves to its next site and is decided again, or is abandoned when none is left. */
        private void refuse(String why) {
            finish();
            LOGGER.at(Level.WARNING).log("%s: site %d/%d refused at (%d, %d), %s", GenerationListener.logName(e.kind), e.active + 1, e.sites.size(),
                    site.x(), site.z(), why);
            StationBuilder.nextSiteOf(world, e);
        }

        private void runStep() {
            try {
                if (stopped || e.state != GeneratedStations.State.PLANNED) {
                    finish();
                    return;
                }
                tickStart = System.nanoTime();
                workerNanos = 0;
                slowestWrite = 0;
                slowestRead = 0;
                stalled = false;
                boolean fine = LOGGER.at(Level.FINE).isEnabled();
                cpuStarted = fine ? TickProbe.cpuNanos() : -1;
                gcStarted = fine ? TickProbe.gcPauseMillis() : -1;
                // A world that is busy (chunks generating, a player arriving) gives the builder a smaller share of the tick, or none for a few ticks.
                long load = TickBudget.loadNanos(world);
                long allowed = TickBudget.nanos(load, TickBudget.stepNanos(world), skipped);
                if (allowed == 0) {
                    skipped++;
                    if (LOGGER.at(Level.FINE).isEnabled()) {
                        LOGGER.at(Level.FINE).log("%s: tick skipped, world ticks take %d us (%d skipped)", GenerationListener.logName(e.kind), load / 1000, skipped);
                    }
                    requeueLater();
                    return;
                }
                skipped = 0;
                deadline = tickStart + allowed;
                if (!loaded()) {
                    ensureLoaded(this::runStep);
                    return;
                }
                // the time of the check is its own: the work always has its whole share of the tick
                deadline = System.nanoTime() + allowed;
                loads = 0;
                if (step >= STEP_DONE) {
                    int[] last = {Math.max(1, VillageBuilder.WRITES_PER_TICK - debt)};
                    int full = last[0];
                    long concludeStarted = System.nanoTime();
                    boolean concluded = conclude(last);
                    logTick("conclude", concludeStarted, last[0], concluded ? -1 : full);
                    debt = Math.max(0, -last[0]);
                    if (!concluded && !stopped && e.state == GeneratedStations.State.PLANNED) {
                        world.execute(this::runStep);
                    }
                    return;
                }
                if (task == null) {
                    task = step == STEP_TREES ? new Trees() : new Ground();
                }
                int[] budget = {Math.max(1, VillageBuilder.WRITES_PER_TICK - debt)};
                int full = budget[0];
                long started = System.nanoTime();
                boolean done = task.work(budget);
                logTick(step == STEP_TREES ? "trees" : "ground", started, budget[0], done ? -1 : full);
                // a unit that overspent (a plan reads and writes as one) is paid back by the next ticks
                debt = Math.max(0, -budget[0]);
                if (stopped || e.state != GeneratedStations.State.PLANNED) {
                    return;
                }
                if (!done) {
                    world.execute(this::runStep);
                    return;
                }
                task = null;
                step++;
                GeneratedStations.get().setProgress(e, step, e.ground);
                world.execute(this::runStep);
            } catch (RuntimeException | LinkageError ex) {
                fail(ex);
            }
        }

        /** Tries the step again after a pause: the world was too busy for this tick. */
        private void requeueLater() {
            try {
                java.util.concurrent.CompletableFuture.delayedExecutor(TickBudget.SKIP_DELAY_MS, TimeUnit.MILLISECONDS).execute(() -> world.execute(this::runStep));
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).log("%s: a skipped tick could not be queued again: %s", GenerationListener.logName(e.kind), ex.toString());
            }
        }

        /** True while the tick has block budget and time: no unit of work starts without it. */
        private boolean room(int[] budget) {
            return budget[0] > 0 && !stalled && System.nanoTime() < deadline;
        }

        private WorldColumns view() {
            return new WorldColumns(world, (x, z) -> heights.hint(x, z), yMin, yMax);
        }

        /** What the planning thread decided for the ground: a refusal, or the earthworks. */
        private record Decision(String refusal, PlotGround.Work work) {
        }

        /** The duration of a tick of work and what it left of the budget, at the FINE level. A tick that only waited for the planning thread is not written. */
        private void logTick(String what, long started, int left, int full) {
            if (left == full && workerNanos == 0) {
                return;
            }
            if (LOGGER.at(Level.FINE).isEnabled()) {
                long cpu = TickProbe.delta(cpuStarted, TickProbe.cpuNanos());
                LOGGER.at(Level.FINE).log("%s: step %s tick took %d us (whole tick %d us, %d us allowed), %d of %d budget left, planning thread %d us, processor %d us, gc pauses %d ms, slowest write %d us, slowest read %d us",
                        GenerationListener.logName(e.kind), what, (System.nanoTime() - started) / 1000, (System.nanoTime() - tickStart) / 1000,
                        (deadline - tickStart) / 1000, left, VillageBuilder.WRITES_PER_TICK, workerNanos / 1000, cpu < 0 ? -1 : cpu / 1000,
                        TickProbe.delta(gcStarted, TickProbe.gcPauseMillis()), slowestWrite / 1000, slowestRead / 1000);
            }
        }

        /** A unit of planning made on the planning thread over the cells this run reads for it (see {@link PlanUnit}). */
        private <T> PlanUnit<T> planUnit(PlanUnit.Ahead ahead, PlanUnit.Planner<T> planner) {
            PlanUnit<T> u = new PlanUnit<>(planner, (x, z) -> heights.hint(x, z), yMin, yMax, ahead);
            open.add(u);
            return u;
        }

        /**
         * Moves a unit of planning on within the budget and the time of the tick. True once it is over (planned or given up); its rounds,
         * cells and planning time then go to the FINE journal with what.
         */
        private boolean stepUnit(PlanUnit<?> u, int[] budget, String what) {
            if (source == null) {
                source = new CellCache.WorldSource(reader());
            }
            boolean over = u.step(source, budget, () -> room(budget));
            workerNanos += u.takeWorkerNanos();
            slowestRead = Math.max(slowestRead, u.takeSlowestRead());
            if (over) {
                open.remove(u);
                LOGGER.at(Level.FINE).log("%s: %s", GenerationListener.logName(e.kind), u.summary(what));
            }
            return over;
        }

        private void write(PathPainter.BlockWrite w) {
            if (!WorldgenApi.world().outOfHeight(w.y())) {
                long t0 = System.nanoTime();
                WorldgenApi.world().setBlock(reader(), world.getChunkStore(), w.x(), w.y(), w.z(), w.block(), 4);
                long one = System.nanoTime() - t0;
                slowestWrite = Math.max(slowestWrite, one);
                if (one >= TickProbe.SLOW_OP_NANOS) {
                    // a write that stalled (a lock, a pause): the tick ends after it
                    stalled = true;
                }
            }
        }

        // ---- GROUND: the refusals, then the earthworks ----

        private final class Ground implements Task {
            private boolean checked;
            /** The water check, the earthworks and the flight square check, on the planning thread. */
            private PlanUnit<Decision> planning;
            private List<PathPainter.BlockWrite> writes;
            private int written;

            @Override
            public boolean work(int[] budget) {
                if (writes == null) {
                    if (e.ground == Integer.MIN_VALUE && !refusals()) {
                        return true;
                    }
                    // The plan is made on the planning thread over the cells read for it; nothing is written until it is decided.
                    if (planning == null) {
                        Integer level = e.ground == Integer.MIN_VALUE ? null : e.ground;
                        int[] read = PlotGround.readBox(b, bounds);
                        int[] flight = LoneStation.box(shape, site.x(), site.z(), site.rotation());
                        planning = planUnit(PlanUnit.Ahead.COLUMN, v -> decide(v, level)).columns(new int[] {Math.min(read[0], flight[0]),
                                Math.max(read[1], flight[2]), Math.min(read[2], flight[1]), Math.max(read[3], flight[3])});
                    }
                    if (!stepUnit(planning, budget, "ground of the station")) {
                        return false;
                    }
                    if (planning.failed()) {
                        planning = null;
                        // nothing is written yet: the site is refused like uneven ground
                        refuse("the ground could not be planned");
                        return true;
                    }
                    Decision d = planning.result();
                    planning = null;
                    if (d.refusal() != null) {
                        refuse(d.refusal());
                        return true;
                    }
                    PlotGround.Work w = d.work();
                    if (e.ground == Integer.MIN_VALUE && !shape.village() && !roomRefusals(w.groundY())) {
                        return true;
                    }
                    // The decision is final: the level is saved before the first block is written.
                    GeneratedStations.get().setProgress(e, STEP_GROUND, w.groundY());
                    step = STEP_GROUND;
                    writes = w.writes();
                    wroteHere = true;
                }
                SectionReader reader = reader();
                while (written < writes.size() && room(budget)) {
                    PathPainter.BlockWrite w = writes.get(written++);
                    if (!WorldgenApi.world().outOfHeight(w.y())) {
                        BlockType bt = WorldgenApi.world().typeAt(reader, w.x(), w.y(), w.z());
                        if (bt != null && GenClear.isTree(bt.getId())) {
                            touched.add(new TreeCut.Touched(w.x(), w.y(), w.z(), GenClear.isWood(bt.getId())));
                        }
                    }
                    write(w);
                    budget[0]--;
                }
                return written >= writes.size();
            }

            /**
             * Planning thread: water under the footprint, then the earthworks, then the flight square (a level already saved skips the
             * checks). A pure function of the cells.
             */
            private Decision decide(CellView view, Integer level) {
                if (level == null) {
                    for (int x = b.minX(); x <= b.maxX(); x++) {
                        for (int z = b.minZ(); z <= b.maxZ(); z++) {
                            if (view.water(x, view.surfaceY(x, z) + 1, z)) {
                                return new Decision("water under the station", null);
                            }
                        }
                    }
                }
                PlotGround.Work w = LoneStation.earthworks(b, t, view, level, bounds);
                if (w == null) {
                    return new Decision("the ground is too uneven under the station", null);
                }
                if (level == null) {
                    String flight = flightRefusal(view, w.groundY());
                    if (flight != null) {
                        return new Decision(flight, null);
                    }
                }
                return new Decision(null, w);
            }

            /** What is checked on the world thread before anything is planned: the distance to another station and constructions on old terrain. False when the site is refused. */
            private boolean refusals() {
                if (checked) {
                    return true;
                }
                Vector3i guess = new Vector3i(site.x(), heights.hint(site.x(), site.z()) + 1, site.z());
                StationInfo near = WorldgenApi.stations().nearStation(world.getName(), StationKinds.AIR, guess);
                if (near != null) {
                    refuse("too close to station \"" + near.name() + "\"");
                    return false;
                }
                if (StationBuilder.scanWanted(GenerationListener.newChunksOf(world), e.kind, site)) {
                    StationBuilder.BuiltScan scan = new StationBuilder.BuiltScan(world, () -> StationBuilder.widen(box, StationBuilder.BUILT_MARGIN));
                    if (StationBuilder.builtNear(world, scan, box) != null) {
                        refuse("a player construction stands in the area");
                        return false;
                    }
                }
                checked = true;
                return true;
            }

            /**
             * The checks of the player prefab flow, made against the planned ground before anything is written: the distance to another
             * station and the room of the station and its balloon (vegetation counts as empty). False when the site is refused.
             */
            private boolean roomRefusals(int ground) {
                Vector3i origin = new Vector3i(site.x(), ground + 1, site.z());
                StationInfo near = WorldgenApi.stations().nearStation(world.getName(), StationKinds.AIR, origin);
                if (near != null) {
                    refuse("too close to station \"" + near.name() + "\"");
                    return false;
                }
                com.keepkoolz.orbishorizon.api.Refusal refusal = WorldgenApi.stations().balloonRoomRefusal(world, origin, site.rotation(), GenClear::removable);
                if (refusal != null) {
                    refuse("no room for the station and its balloon");
                    return false;
                }
                return true;
            }

            /**
             * A village station keeps the square the balloon flies in free: no ground above the quay layer plus SQUARE_HEIGHT in
             * the square around the quay, none above the quay layer in the column over the pad. The reason of the refusal, null when the
             * square is free. Planning thread.
             */
            private String flightRefusal(CellView view, int ground) {
                if (!shape.village()) {
                    return null;
                }
                int quayY = ground + 1 - t.anchor().y + t.quay().y;
                Vector3i q = site.rotation().rotateYaw(new Vector3i(t.quay().x, 0, t.quay().z), new Vector3i());
                for (int dx = -LoneStation.FLIGHT_HALF; dx <= LoneStation.FLIGHT_HALF; dx++) {
                    for (int dz = -LoneStation.FLIGHT_HALF; dz <= LoneStation.FLIGHT_HALF; dz++) {
                        int x = site.x() + q.x + dx, z = site.z() + q.z + dz;
                        boolean column = Math.abs(dx) <= LoneStation.COLUMN_HALF && Math.abs(dz) <= LoneStation.COLUMN_HALF;
                        // a column that the earthworks level is not the terrain: only what stands outside the plot counts
                        if (x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ()) {
                            continue;
                        }
                        if (view.surfaceY(x, z) > quayY + (column ? 0 : LoneStation.SQUARE_HEIGHT)) {
                            return "the ground rises into the flight square at (" + x + ", " + z + ")";
                        }
                    }
                }
                return null;
            }
        }

        // ---- TREES: the trees the earthworks touched and the ones in the flight square, cut whole ----

        private final class Trees implements Task {
            private final WorldColumns view = view();
            private final List<TreeCut.Touched> seeds = new ArrayList<>(touched);
            private final ArrayDeque<int[]> pending = new ArrayDeque<>();
            private final TreeCut.Cutter cutter;
            private final List<int[]> columns = new ArrayList<>();
            private int next;
            private int seedNext;
            private boolean warned;
            /** Erasures made by the search of the flight square, charged to the budget with the reads. */
            private int spent;
            private final int quayY;
            /** The search of a batch of seeds, on the planning thread, and the cells of the round in progress there. */
            private PlanUnit<TreeCut.Result> search;
            private CellView cutView;

            Trees() {
                cutter = new TreeCut.Cutter(new TreeCut.Blocks() {
                    @Override
                    public String at(int x, int y, int z) {
                        return cutView.blockAt(x, y, z);
                    }

                    @Override
                    public boolean solid(int x, int y, int z) {
                        return cutView.solid(x, y, z);
                    }

                    @Override
                    public boolean inside(int x, int z) {
                        return x >= box[0] && x <= box[3] && z >= box[2] && z <= box[5];
                    }
                }, touched);
                int ground = e.ground == Integer.MIN_VALUE ? 0 : e.ground;
                quayY = shape.village() ? ground + 1 - t.anchor().y + t.quay().y : Integer.MIN_VALUE;
                // after a restart the touched cells are lost: every tree block around the plot is searched
                if (!wroteHere) {
                    for (int x = b.minX() - PlotGround.REACH - 1; x <= b.maxX() + PlotGround.REACH + 1; x++) {
                        for (int z = b.minZ() - PlotGround.REACH - 1; z <= b.maxZ() + PlotGround.REACH + 1; z++) {
                            columns.add(new int[] {x, z, 1});
                        }
                    }
                }
                if (shape.village()) {
                    Vector3i q = site.rotation().rotateYaw(new Vector3i(t.quay().x, 0, t.quay().z), new Vector3i());
                    for (int dx = -LoneStation.FLIGHT_HALF; dx <= LoneStation.FLIGHT_HALF; dx++) {
                        for (int dz = -LoneStation.FLIGHT_HALF; dz <= LoneStation.FLIGHT_HALF; dz++) {
                            columns.add(new int[] {site.x() + q.x + dx, site.z() + q.z + dz, 2,
                                    Math.abs(dx) <= LoneStation.COLUMN_HALF && Math.abs(dz) <= LoneStation.COLUMN_HALF ? 0 : LoneStation.SQUARE_HEIGHT});
                        }
                    }
                }
            }

            @Override
            public boolean work(int[] budget) {
                while (room(budget)) {
                    int[] cell = pending.poll();
                    if (cell != null) {
                        budget[0]--;
                        clear(cell);
                    } else if (next < columns.size()) {
                        search(columns.get(next++));
                    } else if (search != null || seedNext < seeds.size()) {
                        if (search == null) {
                            List<TreeCut.Touched> batch = new ArrayList<>();
                            TreeCut.Touched first = seeds.get(seedNext);
                            while (seedNext < seeds.size() && batch.size() < SEED_BATCH && Math.abs(first.x() - seeds.get(seedNext).x()) <= SEED_SPAN
                                    && Math.abs(first.z() - seeds.get(seedNext).z()) <= SEED_SPAN) {
                                batch.add(seeds.get(seedNext++));
                            }
                            List<int[]> cells = new ArrayList<>();
                            for (TreeCut.Touched t0 : batch) {
                                cells.add(new int[] {t0.x(), t0.y(), t0.z()});
                            }
                            search = planUnit(PlanUnit.Ahead.TREE, v -> evaluate(v, batch)).around(cells);
                        }
                        // The search runs on the planning thread over the cells read so far; nothing is written until it is done.
                        if (!stepUnit(search, budget, "tree batch")) {
                            budget[0] -= spent;
                            spent = 0;
                            return false;
                        }
                        boolean gaveUp = search.failed();
                        TreeCut.Result r = gaveUp ? null : search.result();
                        search = null;
                        cutView = null;
                        if (gaveUp) {
                            // the batch is left alone, like a tree too big to be cut whole
                            cutter.rollback();
                            continue;
                        }
                        cutter.commit();
                        if (r.tooBig() > 0 && !warned) {
                            warned = true;
                            LOGGER.at(Level.WARNING).log("%s: a tree is too big to be cut whole, left in place", GenerationListener.logName(e.kind));
                        }
                        pending.addAll(r.erase());
                    } else {
                        return true;
                    }
                    budget[0] -= view.takeReads() + spent;
                    spent = 0;
                }
                return pending.isEmpty() && next >= columns.size() && seedNext >= seeds.size() && search == null;
            }

            /** Planning thread: one round of the search of a batch, see the village builder. */
            private TreeCut.Result evaluate(CellView v, List<TreeCut.Touched> batch) {
                cutter.rollback();
                cutter.mark();
                cutView = v;
                return cutter.evaluate(batch);
            }

            /** Clears a tree cell: air, or the soil around it when the cell is buried in the ground. */
            private void clear(int[] cell) {
                String id = view.blockAt(cell[0], cell[1], cell[2]);
                if (!GenClear.removable(id)) {
                    return;
                }
                String with = GenClear.isWood(id) ? Surface.clearedTo(view, cell[0], cell[1], cell[2]) : EMPTY;
                if (EMPTY.equals(with)) {
                    GenClear.erase(world, cell[0], cell[1], cell[2]);
                } else {
                    for (PathPainter.BlockWrite w : Support.close(List.of(new PathPainter.BlockWrite(cell[0], cell[1], cell[2], with)), view, PlotGround.FILL_DEFAULT)) {
                        write(w);
                    }
                }
            }

            /**
             * Mode 1: the tree blocks of the column above its surface become seeds. Mode 2 (the flight square): the tree blocks of
             * the column above the height allowed there are erased, and become seeds so that what they held goes too.
             */
            private void search(int[] column) {
                int x = column[0], z = column[1];
                int surface = view.surfaceY(x, z);
                // After a restart the cells the earthworks touched are lost: every cell from the pad up is searched, empty rows included, so
                // a canopy whose trunk was replaced and that now hangs above a gap is found too.
                boolean rescan = column[2] == 1;
                int from = rescan && e.ground != Integer.MIN_VALUE ? Math.min(surface + 1, e.ground) : surface + 1;
                int empties = 0;
                for (int y = from; y <= Math.min(yMax, from + SCAN_HEIGHT); y++) {
                    String id = view.blockAt(x, y, z);
                    if (EMPTY.equals(id)) {
                        if (!rescan && ++empties >= EMPTY_RUN) {
                            break;
                        }
                        continue;
                    }
                    empties = 0;
                    if (!GenClear.isTree(id)) {
                        continue;
                    }
                    if (column[2] == 2) {
                        if (y <= quayY + column[3]) {
                            continue;
                        }
                        boolean wood = GenClear.isWood(id);
                        GenClear.erase(world, x, y, z);
                        spent++;
                        TreeCut.Touched t0 = new TreeCut.Touched(x, y, z, wood);
                        seeds.add(t0);
                        cutter.touch(t0);
                    } else {
                        TreeCut.Touched t0 = new TreeCut.Touched(x, y, z, GenClear.isWood(id));
                        seeds.add(t0);
                        cutter.touch(t0);
                    }
                }
            }
        }

        // ---- END: the structure ----

        /**
         * The end of the build: the structure is pasted once, its apron is written within the budget of the ticks, then the markers go and
         * the station is registered. False while the apron is still being written. After a restart it all runs again from the paste.
         */
        private boolean conclude(int[] budget) {
            if (!shape.village()) {
                // The player prefab: the earthworks are done, the station flow goes on with its own checks and paste.
                finish();
                StationBuilder.build(world, e);
                return true;
            }
            try {
                Vector3i origin = new Vector3i(site.x(), e.ground + 1 - t.anchor().y, site.z());
                if (!pasted) {
                    if (job == null && !PlanUnit.readAheadOver(warmed, warmStarted)) {
                        // the prefab is still read on the planning thread: the paste would wait for it on the world thread
                        return false;
                    }
                    if (job == null) {
                        long started = System.nanoTime();
                        job = WorldgenApi.beginPaste(world, shape.prefab(), origin, site.rotation(), BuildingVariation.NONE, null);
                        if (job == null) {
                            finish();
                            StationBuilder.abandonEntry(e, "paste failed");
                            return true;
                        }
                        slices = 0;
                        if (LOGGER.at(Level.FINE).isEnabled()) {
                            LOGGER.at(Level.FINE).log("%s: paste of %s prepared in %d us, %d cells", GenerationListener.logName(e.kind), shape.prefab(),
                                    (System.nanoTime() - started) / 1000, job.total());
                        }
                        // a prefab read for the first time can use the whole tick: its first slice comes at the next one
                        if (System.nanoTime() >= deadline) {
                            return false;
                        }
                    }
                    long started = System.nanoTime();
                    int n = job.step(Math.min(Math.max(1, budget[0]), VillageBuilder.PASTE_SLICE_CELLS),
                            Math.max(1_000_000L, deadline - System.nanoTime()));
                    slices++;
                    budget[0] -= Math.max(1, n);
                    if (LOGGER.at(Level.FINE).isEnabled()) {
                        LOGGER.at(Level.FINE).log("%s: paste of %s slice %d wrote %d cells (%d of %d) in %d us", GenerationListener.logName(e.kind),
                                shape.prefab(), slices, n, job.written(), job.total(), (System.nanoTime() - started) / 1000);
                    }
                    if (!job.done()) {
                        return false;
                    }
                    pasted = true;
                    job = null;
                    // the apron is planned at the next tick: its reads are not charged to the last slice
                    return false;
                }
                if (apronWrites == null) {
                    // The pad and the apron are planned on the planning thread over the cells read for them (the structure is pasted,
                    // nothing more is written until they are decided).
                    if (apronPlanning == null) {
                        int ground = e.ground;
                        int w = Apron.MAX_WIDTH + 1;
                        apronPlanning = planUnit(PlanUnit.Ahead.COLUMN, v -> apron(v, ground))
                                .columns(new int[] {b.minX() - w, b.maxX() + w, b.minZ() - w, b.maxZ() + w});
                    }
                    try {
                        if (!stepUnit(apronPlanning, budget, "apron of the station")) {
                            return false;
                        }
                        apronWrites = apronPlanning.failed() ? List.of() : apronPlanning.result();
                    } catch (RuntimeException ex) {
                        LOGGER.at(Level.WARNING).withCause(ex).log("station apron not painted");
                        apronWrites = List.of();
                    }
                    apronPlanning = null;
                }
                // The apron is charged to the budget: its writes go a tick at a time, the pasted structure stays under it.
                while (apronWritten < apronWrites.size() && room(budget)) {
                    write(apronWrites.get(apronWritten++));
                    budget[0]--;
                }
                if (apronWritten < apronWrites.size()) {
                    return false;
                }
                SectionReader reader = new SectionReader(world.getChunkStore());
                clearMarker(reader, world(origin, t.anchor()), ANCHOR_BLOCK);
                Vector3i npc = t.npcPoints().get(0);
                clearMarker(reader, world(origin, npc), NPC_BLOCK);
                Vector3i quay = t.quay();
                String name = StationBuilder.nameOf(world, generator, seed, e.kind, site.x(), site.z(), origin);
                if (!WorldgenApi.stations().registerVillageStation(world, shape.prefab(), origin, site.rotation(), name,
                        new int[] {npc.x, npc.y, npc.z}, new float[] {quay.x, quay.y, quay.z}, new int[] {quay.x, quay.y, quay.z},
                        WorldgenReconcile.loneCategory(e))) {
                    WorldgenApi.stations().releaseVillageStation(world, shape.prefab(), origin, site.rotation());
                    finish();
                    StationBuilder.abandonEntry(e, "station not registered");
                    return true;
                }
                GeneratedStations.get().setPrefab(e, shape.prefab());
                GeneratedStations.get().setState(e, GeneratedStations.State.BUILT);
                WorldgenApi.telemetry().count("worldgen.station.air");
                WorldgenApi.telemetry().count("worldgen.air.built." + (e.active > 0 ? "fallback" : "first"));
                finish();
                SettlementSettle.start(world, "Generated station", box[0], box[2], box[3], box[5], createdNanos);
                return true;
            } catch (RuntimeException | LinkageError ex) {
                fail(ex);
                return true;
            }
        }

        /**
         * Plans what goes on the pad of the station once it is pasted: the surface block of the columns the prefab leaves bare, then the apron
         * (the mix of the climate read from the surface block of the pad). The apron alone is dropped on any problem: nothing here stops
         * the build. Planning thread: a pure function of the cells.
         */
        private List<PathPainter.BlockWrite> apron(CellView after, int ground) {
            List<PathPainter.BlockWrite> writes = new ArrayList<>();
            Set<Long> bare = Set.of();
            List<String> blocks = new ArrayList<>();
            long apronSeed = seed ^ (b.originX() * 73856093L) ^ (b.originZ() * 19349663L);
            try {
                bare = t.bareColumns(site.rotation(), b.originX(), b.originZ());
                // the mix of the climate, read from the surface block next to the pad
                String biome = Apron.biomeOfSurface(after.blockAt(b.minX() - 1, ground, b.minZ() - 1));
                VillageCatalog.PathStyle style = VillageAssets.current().catalog().stylesFor(biome).get(Apron.STYLE);
                if (style != null) {
                    for (String id : style.ground()) {
                        if (VillageBuilder.blockExists(id)) {
                            blocks.add(id);
                        }
                    }
                }
                writes.addAll(PadRepair.plan(b, bare, ground, after, blocks, apronSeed));
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("station pad not repaired");
            }
            if (blocks.isEmpty()) {
                return writes;
            }
            try {
                // the apron reads the pad as it will be once the repair is written
                PathPainter.ColumnView withPad = writes.isEmpty() ? after : overlay(after, writes);
                List<PathPainter.BlockWrite> apron = Apron.plan(b, ground, withPad, Set.of(), blocks, apronSeed, true, bare);
                // an apron write replaces the repair write of the same cell
                java.util.Map<Long, PathPainter.BlockWrite> merged = new java.util.LinkedHashMap<>();
                for (PathPainter.BlockWrite w : writes) {
                    merged.put(TreeCut.key(w.x(), w.y(), w.z()), w);
                }
                for (PathPainter.BlockWrite w : apron) {
                    merged.put(TreeCut.key(w.x(), w.y(), w.z()), w);
                }
                return new ArrayList<>(merged.values());
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("station apron not painted");
            }
            return writes;
        }

        /** The view with the given writes laid over it: the surface of a column with a solid write above its top follows it. */
        static PathPainter.ColumnView overlay(PathPainter.ColumnView base, List<PathPainter.BlockWrite> over) {
            java.util.Map<Long, String> cells = new java.util.HashMap<>();
            java.util.Map<Long, Integer> tops = new java.util.HashMap<>();
            for (PathPainter.BlockWrite w : over) {
                cells.put(TreeCut.key(w.x(), w.y(), w.z()), w.block());
                if (Support.solid(w.block())) {
                    tops.merge(PathPainter.key(w.x(), w.z()), w.y(), Math::max);
                }
            }
            return new PathPainter.ColumnView() {
                @Override
                public int surfaceY(int x, int z) {
                    int y = base.surfaceY(x, z);
                    Integer top = tops.get(PathPainter.key(x, z));
                    return top != null && top > y ? top : y;
                }

                @Override
                public String blockAt(int x, int y, int z) {
                    String id = cells.get(TreeCut.key(x, y, z));
                    return id != null ? id : base.blockAt(x, y, z);
                }
            };
        }

        private Vector3i world(Vector3i origin, Vector3i cell) {
            return site.rotation().rotateYaw(cell, new Vector3i()).add(origin);
        }

        private void clearMarker(SectionReader reader, Vector3i at, String blockId) {
            BlockType bt = WorldgenApi.world().typeAt(reader, at.x, at.y, at.z);
            if (bt != null && blockId.equals(bt.getId())) {
                GenClear.erase(world, at.x, at.y, at.z);
            }
        }
    }
}
