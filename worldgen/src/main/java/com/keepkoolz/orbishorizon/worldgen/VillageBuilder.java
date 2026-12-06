package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.keepkoolz.orbishorizon.api.BuildingPaste;
import com.keepkoolz.orbishorizon.api.BuildingVariation;
import com.keepkoolz.orbishorizon.api.PlacedStructure;
import com.keepkoolz.orbishorizon.api.StationKinds;
import com.keepkoolz.orbishorizon.api.TerrainProbe;
import com.keepkoolz.orbishorizon.api.WorldAccess;
import org.joml.Vector3i;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntBinaryOperator;
import java.util.logging.Level;

/**
 * Builds a planned village or hamlet on the world thread, one step after the other: the sections are loaded and the plots are
 * planned, the plots are levelled, the trees cut by them are removed, the roads are painted, the buildings are pasted, the small
 * trees are planted and the station is registered. Every step writes at most {@link #WRITES_PER_TICK} cells per world tick and goes on at the next tick. The
 * step reached is saved at the end of each step, a restart resumes at that step and does it again from its beginning.
 */
final class VillageBuilder {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Most cells written in one world tick. */
    static final int WRITES_PER_TICK = 1024;
    /** Longest world thread time, in nanoseconds, a slice of a paste may take: a slice stops at this even before its cells are all written. */
    static final long PASTE_SLICE_NANOS = TickBudget.BASE_NANOS;
    /** Most cells of a paste written in one slice. */
    static final int PASTE_SLICE_CELLS = WRITES_PER_TICK;
    /** Fewest buildings a village or hamlet keeps. */
    static final int MIN_BUILDINGS = 3;
    /** Loads tried for the first load of a site (then the site is refused), and for sections that unloaded during the build (then it waits longer). */
    private static final int FIRST_LOAD_TRIES = 2;
    private static final int MID_BUILD_LOAD_TRIES = 6;
    /** A section load that has not completed after this long counts as failed. */
    private static final int LOAD_TIMEOUT_S = 60;
    /** Block write flag: no particles. */
    private static final int SET_NO_PARTICLES = 4;
    /** Spacing, in blocks, of the terrain heights sampled over the area. */
    private static final int GRID_STEP = 8;
    /** The ground scan of a column starts this far above the highest sampled height around it. */
    private static final int SCAN_UP = 8;
    /** Loaded box: from the lowest sampled height minus BOX_BELOW to the highest plus BOX_ABOVE. */
    private static final int BOX_BELOW = 12;
    private static final int BOX_ABOVE = 32;
    /** Tree cut: touched cells searched together when they lie within SEED_SPAN columns of the first, at most SEED_BATCH of them. */
    private static final int SEED_BATCH = 64;
    private static final int SEED_SPAN = 8;
    /** Tree cut after a restart: rows above the plot ground that are searched for tree blocks. */
    private static final int TREE_SCAN = 40;
    /** Side, in columns, of the regions the road painter works on one at a time. */
    private static final int ROAD_REGION = 16;
    /** Cells above a road cell that the painter clears. */
    private static final int ROAD_CLEAR = 16;
    /** Old terrain scan: rows read around the sampled height of a column. */
    private static final int BUILT_BELOW = 8;
    private static final int BUILT_ABOVE = 32;
    /** How far (blocks, and heights) the ground beside a trunk may differ from its ground. */
    private static final int TREE_FLAT = 2;
    /** Plots of LOAD planned at the same time. */
    private static final int PLOTS_IN_FLIGHT = 4;
    private static final int TREE_SLOPE = 2;
    private static final java.util.concurrent.ConcurrentHashMap<String, Boolean> BLOCKS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final String STATION = "station";
    private static final String ANCHOR_BLOCK = "Orbis_Village_Anchor";
    /** How many cells above and below its cell an anchor is looked for when it is not on it. */
    static final int ANCHOR_SEARCH = 2;
    private static final String NPC_BLOCK = "Orbis_Village_Npc_Spawn_Point";
    private static final String EMPTY = "Empty";

    /** The steps of a construction, in order. The step saved in the registry is the ordinal. */
    enum Step { LOAD, PLOTS, TREES, ROADS, BUILDINGS, TREES_PLANT, REGISTER, DONE }

    private VillageBuilder() {
    }

    /** True when the game has a block of this id. Only the ids that exist are cached, so a query made before the registry is loaded cannot poison the session. */
    static boolean blockExists(String id) {
        if (BLOCKS.containsKey(id)) {
            return true;
        }
        boolean exists = BlockType.getAssetMap().getIndex(id) >= 0;
        if (exists) {
            BLOCKS.put(id, true);
        }
        return exists;
    }

    /** True when the game has a drop list of this id. */
    static boolean droplistExists(String id) {
        try {
            return com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList.getAssetMap().getAsset(id) != null;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Loads tried before giving up: a few for the first load of a site, more once the build has started (nothing is lost by waiting). */
    static int loadTries(boolean firstLoad) {
        return firstLoad ? FIRST_LOAD_TRIES : MID_BUILD_LOAD_TRIES;
    }

    /** The kind of an entry given whether a station plot is kept: a village without one is a hamlet (a resumed build is planned again as a village). */
    static GeneratedVillages.Kind kindFor(GeneratedVillages.Kind kind, boolean stationKept) {
        return kind == GeneratedVillages.Kind.VILLAGE && !stationKept ? GeneratedVillages.Kind.HAMLET : kind;
    }

    /** What the plots decide for the entry: kept as it is, kept as a hamlet, or the site refused. */
    enum Verdict { KEEP, HAMLET, REFUSE }

    /**
     * The decision once the plots are planned. village is true for a village that builds its own station (a village served by another
     * station, planned without one, passes false and is never turned into a hamlet for that). kept buildings (at least MIN_BUILDINGS,
     * else the site is refused), whether the layout has a station and whether the station plot is among the kept ones. A village that
     * lost its station plot, or whose layout has no station, becomes a hamlet when it still meets the hamlet minimum (the same
     * MIN_BUILDINGS) instead of being refused.
     */
    static Verdict verdict(boolean village, boolean layoutHasStation, int kept, boolean stationKept) {
        return verdict(village, layoutHasStation, kept, stationKept, MIN_BUILDINGS);
    }

    /** Same as the four-argument verdict with the least kept buildings given (one for a cabin, see {@link #minBuildings}). */
    static Verdict verdict(boolean village, boolean layoutHasStation, int kept, boolean stationKept, int least) {
        if (kept < least) {
            return Verdict.REFUSE;
        }
        if (layoutHasStation && !stationKept || village && !layoutHasStation) {
            return Verdict.HAMLET;
        }
        return Verdict.KEEP;
    }

    /** True when a village that becomes a hamlet was planned for a temple portal: the portal then needs its lone station. */
    static boolean needsPortalStation(Verdict verdict, GeneratedVillages.Kind kind, int[] portal) {
        return verdict == Verdict.HAMLET && kind == GeneratedVillages.Kind.VILLAGE && portal != null;
    }

    static Step next(Step s) {
        return Step.values()[Math.min(s.ordinal() + 1, Step.DONE.ordinal())];
    }

    /** World thread: builds a PLANNED entry that has its layout, from the step saved in the registry. Never throws. */
    static void start(World world, GeneratedVillages.Entry e) {
        try {
            if (e.state != GeneratedVillages.State.PLANNED || e.plan == null) {
                return;
            }
            new Run(world, e).begin();
        } catch (RuntimeException | LinkageError ex) {
            abandon(world, e, ex, "cannot start", GeneratedVillages.Reason.ERROR);
        }
    }

    /**
     * The access path of a building that is dropped: the lane cells linked to its anchor, unless another building anchors on them
     * too. Roads that are not lanes are never removed.
     */
    static List<VillagePlan.RoadCell> dropAccess(List<VillagePlan.RoadCell> roads, int anchorX, int anchorZ, List<int[]> keptAnchors) {
        Map<Long, VillagePlan.RoadCell> lanes = new HashMap<>();
        for (VillagePlan.RoadCell c : roads) {
            if (VillagePlanner.STYLE_LANE.equals(c.style())) {
                lanes.put(PathPainter.key(c.x(), c.z()), c);
            }
        }
        ArrayDeque<VillagePlan.RoadCell> queue = new ArrayDeque<>();
        Set<Long> component = new HashSet<>();
        for (VillagePlan.RoadCell c : lanes.values()) {
            if (near(c, anchorX, anchorZ) && component.add(PathPainter.key(c.x(), c.z()))) {
                queue.add(c);
            }
        }
        if (queue.isEmpty()) {
            return roads;
        }
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        List<VillagePlan.RoadCell> cells = new ArrayList<>();
        while (!queue.isEmpty()) {
            VillagePlan.RoadCell c = queue.poll();
            cells.add(c);
            for (int[] d : dirs) {
                long k = PathPainter.key(c.x() + d[0], c.z() + d[1]);
                VillagePlan.RoadCell n = lanes.get(k);
                if (n != null && component.add(k)) {
                    queue.add(n);
                }
            }
        }
        for (VillagePlan.RoadCell c : cells) {
            for (int[] a : keptAnchors) {
                if (near(c, a[0], a[1])) {
                    return roads;
                }
            }
        }
        List<VillagePlan.RoadCell> out = new ArrayList<>(roads.size());
        for (VillagePlan.RoadCell c : roads) {
            if (!component.contains(PathPainter.key(c.x(), c.z())) || !VillagePlanner.STYLE_LANE.equals(c.style())) {
                out.add(c);
            }
        }
        return out;
    }

    /** The key under which a planned building is recorded as dropped. */
    static String key(VillagePlan.Placed b) {
        return b.type() + "|" + b.prefab() + "|" + b.originX() + "|" + b.originZ();
    }

    /** True for a building recorded in the registry: it was pasted, so it is kept whatever the record of dropped buildings says. */
    private static boolean isBuilt(VillagePlan.Placed b, List<GeneratedVillages.Built> built) {
        for (GeneratedVillages.Built x : built) {
            if (x.x() == b.originX() && x.z() == b.originZ() && x.prefab().equals(b.prefab())) {
                return true;
            }
        }
        return false;
    }

    /** Which planned buildings are kept: those not recorded as dropped, and always those already pasted. */
    static boolean[] keptFlags(List<VillagePlan.Placed> buildings, java.util.Collection<String> dropped, List<GeneratedVillages.Built> built) {
        boolean[] kept = new boolean[buildings.size()];
        for (int i = 0; i < kept.length; i++) {
            kept[i] = !dropped.contains(key(buildings.get(i))) || isBuilt(buildings.get(i), built);
        }
        return kept;
    }

    private static boolean near(VillagePlan.RoadCell c, int x, int z) {
        return Math.abs(c.x() - x) <= 1 && Math.abs(c.z() - z) <= 1;
    }

    /** The name of an entry in the server log: a generated village, hamlet or cabin, or a generated witch house for a swamp dwelling. */
    static String logName(GeneratedVillages.Entry e) {
        return switch (e.kind) {
            case VILLAGE -> "Generated village";
            case HAMLET -> "Generated hamlet";
            case CABIN -> "witch".equals(builtCounter(e)) ? "Generated witch house" : "Generated cabin";
        };
    }

    /** The name of the counter of a built entry: its kind (village, hamlet, cabin), or witch for the witch house of a swamp. */
    private static String builtCounter(GeneratedVillages.Entry e) {
        if (e.kind == GeneratedVillages.Kind.CABIN && !e.buildings.isEmpty() && CabinPlanner.WITCH_TYPE.equals(e.buildings.get(0).type())) {
            return "witch";
        }
        return e.kind.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Least kept buildings of an entry: one for a cabin, MIN_BUILDINGS for a village or hamlet. */
    static int minBuildings(GeneratedVillages.Kind kind) {
        return kind == GeneratedVillages.Kind.CABIN ? 1 : MIN_BUILDINGS;
    }

    /**
     * Records the abandon of an entry, with the error when there is one. A village planned for a temple portal that is abandoned
     * leaves the portal its lone station (planned on the planner thread). Never throws.
     */
    private static void abandon(World world, GeneratedVillages.Entry e, Throwable ex, String why, GeneratedVillages.Reason reason) {
        try {
            int[] s = e.sites.get(e.active);
            if (ex != null) {
                LOGGER.at(Level.WARNING).withCause(ex).log("%s at (%d, %d) abandoned: %s", logName(e), s[0], s[1], why);
                WorldgenApi.telemetry().error("worldgen", ex, null, "village.build");
            } else {
                LOGGER.at(Level.WARNING).log("%s at (%d, %d) abandoned: %s", logName(e), s[0], s[1], why);
            }
            GeneratedVillages.get().abandon(e, reason);
            WorldgenApi.telemetry().count("worldgen.village.abandoned");
            if (e.portal != null) {
                GenerationListener.planPortalStationLater(world, e);
            }
        } catch (RuntimeException | LinkageError ex2) {
            LOGGER.at(Level.WARNING).withCause(ex2).log("%s: abandon not recorded", logName(e));
        }
    }

    /** The height grid over the area of a layout. Reads the generator: planner thread only. */
    static HeightGrid gridOf(VillagePlan plan, TerrainProbe probe) {
        HeightGrid g = new HeightGrid(plan.minX(), plan.maxX(), plan.minZ(), plan.maxZ(), probe::height);
        g.biome = VillageSites.biomeName(probe.biome((plan.minX() + plan.maxX()) / 2, (plan.minZ() + plan.maxZ()) / 2));
        g.place = placeOf(plan, probe);
        return g;
    }

    /** Points per side of the grid that votes for the environment of a village. */
    private static final int PLACE_SAMPLES = 5;

    /**
     * The place of a layout: its zone (Zone1 to Zone4, from the centre) and the environment most of a grid of columns over its area has
     * (the environments of encounters and caves, which a camp or a hole gives a column here and there, do not vote). Reads the generator:
     * planner thread only.
     */
    static VillageSwaps.Place placeOf(VillagePlan plan, TerrainProbe probe) {
        int cx = (plan.minX() + plan.maxX()) / 2;
        int cz = (plan.minZ() + plan.maxZ()) / 2;
        String zone = probe.zone(cx, cz);
        zone = zone == null ? "" : zone.contains("_") ? zone.substring(0, zone.indexOf('_')) : zone;
        Map<String, Integer> votes = new java.util.TreeMap<>();
        for (int i = 0; i < PLACE_SAMPLES; i++) {
            for (int j = 0; j < PLACE_SAMPLES; j++) {
                int x = plan.minX() + (plan.maxX() - plan.minX()) * i / (PLACE_SAMPLES - 1);
                int z = plan.minZ() + (plan.maxZ() - plan.minZ()) * j / (PLACE_SAMPLES - 1);
                String env = probe.environment(x, z);
                if (env != null && !env.isEmpty() && !env.contains("Encounter") && !env.contains("Cave")) {
                    votes.merge(env, 1, Integer::sum);
                }
            }
        }
        String best = "";
        int most = 0;
        for (Map.Entry<String, Integer> e : votes.entrySet()) {
            if (e.getValue() > most) {
                best = e.getKey();
                most = e.getValue();
            }
        }
        return new VillageSwaps.Place(best, zone);
    }

    /** Terrain heights sampled every GRID_STEP blocks over the area. */
    static final class HeightGrid {
        private final int minX;
        private final int minZ;
        private final int nx;
        private final int nz;
        private final int[] h;
        private int lowest = Integer.MAX_VALUE;
        private int highest = Integer.MIN_VALUE;
        /** The biome name (no Tile. or Custom. prefix) at the centre of the area, read with the heights; empty when unknown. */
        String biome = "";
        /** The environment and zone of the area, read with the heights (see {@link #placeOf}); nothing known when unset. */
        VillageSwaps.Place place = VillageSwaps.Place.NONE;

        HeightGrid(int minX, int maxX, int minZ, int maxZ, IntBinaryOperator height) {
            this.minX = minX;
            this.minZ = minZ;
            this.nx = (maxX - minX + GRID_STEP - 1) / GRID_STEP + 2;
            this.nz = (maxZ - minZ + GRID_STEP - 1) / GRID_STEP + 2;
            this.h = new int[nx * nz];
            for (int i = 0; i < nx; i++) {
                for (int j = 0; j < nz; j++) {
                    int v = height.applyAsInt(minX + i * GRID_STEP, minZ + j * GRID_STEP);
                    h[i * nz + j] = v;
                    lowest = Math.min(lowest, v);
                    highest = Math.max(highest, v);
                }
            }
        }

        int lowest() {
            return lowest;
        }

        int highest() {
            return highest;
        }

        /** The highest sampled height of the four samples around the column, so the real ground is never above it. */
        int hint(int x, int z) {
            int i = Math.max(0, Math.min(nx - 2, Math.floorDiv(x - minX, GRID_STEP)));
            int j = Math.max(0, Math.min(nz - 2, Math.floorDiv(z - minZ, GRID_STEP)));
            return Math.max(Math.max(h[i * nz + j], h[(i + 1) * nz + j]), Math.max(h[i * nz + j + 1], h[(i + 1) * nz + j + 1]));
        }
    }

    /** A piece of work that goes on from tick to tick. */
    private interface Task {
        /** Does work until the budget is used, returns true when the step is finished. */
        boolean work(int[] budget);
    }

    /** What the levelled ground says about each building: whether it is kept, its ground level, and the roads and columns left. */
    private record Survey(boolean[] kept, int[] ground, List<VillagePlan.RoadCell> roads, Set<Long> protectedColumns) {
    }

    /** One construction in progress. Every method runs on the world thread. */
    private static final class Run {
        private final World world;
        private final GeneratedVillages.Entry e;
        /** The layout of the entry, as the planner gave it. */
        private final VillagePlan base;
        /** The layout the run builds: the base, with a food shop in the place of a house once the swap of the food rule is decided. */
        private VillagePlan plan;
        private final VillageAssets.Loaded assets;
        private final TerrainProbe probe;
        private final HeightGrid heights;
        private final int yMin;
        private final int yMax;
        private List<VillagePlan.Placed> buildings;
        private final int activeAtStart;
        /** When this run was created, for the placement time of the settle log. */
        private final long createdNanos = System.nanoTime();
        private Step step;
        private Task task;
        /** System.nanoTime() at which the work of the current tick ends: no unit of work starts, no read goes on, after it. */
        private long deadline;
        /** Ticks skipped in a row because the world was overloaded, see {@link TickBudget}. */
        private int skipped;
        /** Time of the current tick spent in block reads, in block writes and in pastes (FINE journal). */
        private long readNanos;
        private long writeNanos;
        private long pasteNanos;
        /** Time of planning-thread work whose result came back during the current tick (FINE journal). */
        private long workerNanos;
        /** The units of planning of this run that are not over, cancelled when the run ends. */
        private final List<PlanUnit<?>> open = new ArrayList<>();
        /** The cells of the world as the units read them, through the reader of the run. */
        private CellCache.WorldSource source;
        /**
         * The reader of the run, world thread only: it keeps the section references it found, so the checks, reads and writes of later
         * ticks find a section again without the lock of the chunk map (chunk loading holds it). A section that unloaded is looked up again.
         */
        private SectionReader sections;
        /** The longest single block write and read of the current tick (FINE journal). */
        private long slowestWrite;
        private long slowestRead;
        /** True once a single write of the current tick stalled: no more work in this tick. */
        private boolean stalled;
        private boolean stopped;
        private int loads;
        private PlotGround.Work[] works;
        private boolean[] planned;
        private Survey survey;
        private Set<Long> footprints;
        private PlotGround.Site siteAll;
        private PlotGround.Site siteKept;
        private List<VillageVariety.Draw> draws;
        /** True when the run resumed at PLOTS or TREES: the tree cut then also starts from the shell of every plot. */
        private boolean resumed;
        /** The read-ahead of the prefabs of the buildings, waited for (without blocking) before the first paste. */
        private java.util.concurrent.CompletableFuture<Void> warmed;
        private long warmStarted;
        /**
         * The columns that solid blocks were written into, by column: the lowest such y, the unit of the last write and whether more than one
         * unit wrote the column (a plot, a road region, a tree cut). Those columns are checked again once the earthworks end, see
         * {@link #sweep}. Lost on a restart.
         */
        private final Map<Long, int[]> written = new HashMap<>();
        private int unit;
        private List<Long> sweepColumns;
        private int sweepNext;
        /** Cells where a plot write replaced a block of a tree, from which the tree cut starts. Lost on a restart. */
        private final List<TreeCut.Touched> touched = new ArrayList<>();

        Run(World world, GeneratedVillages.Entry e) {
            this.world = world;
            this.e = e;
            this.base = e.plan;
            // a swap of the food rule decided by an earlier run is in the record of dropped buildings
            this.plan = base == null ? null : VillageFood.applied(base, e.dropped, e.grounds);
            this.activeAtStart = e.active;
            this.assets = VillageAssets.current();
            this.probe = WorldgenApi.terrain().probeOf(world);
            if (probe == null || plan == null) {
                throw new IllegalStateException("no terrain probe or layout");
            }
            // Sampled by the planner with the layout, never on the world thread.
            this.heights = e.heights;
            if (heights == null) {
                throw new IllegalStateException("no height grid");
            }
            this.yMin = Math.max(ChunkUtil.MIN_Y, heights.lowest() - BOX_BELOW);
            this.yMax = Math.min(WorldAccess.MAX_Y, heights.highest() + BOX_ABOVE);
            this.buildings = plan.buildings();
        }

        /**
         * True while this run is the one that builds the entry: not stopped, the entry still PLANNED and still on the site the run began
         * with. A portal village that takes the room of an entry still in its load step moves the entry to another site (or forgets
         * it), which ends the run that was reading the old one.
         */
        private boolean live() {
            if (stopped) {
                return false;
            }
            if (e.state != GeneratedVillages.State.PLANNED || e.active != activeAtStart || e.plan != base) {
                halt();
                return false;
            }
            return true;
        }

        /** Ends the run: the rounds of its units still queued on the planning thread are cancelled and their cells dropped. */
        private void halt() {
            stopped = true;
            for (PlanUnit<?> u : open) {
                u.cancel();
            }
            open.clear();
        }

        void begin() {
            Step s = Step.values()[Math.max(0, Math.min(e.step, Step.DONE.ordinal()))];
            step = s == Step.DONE ? Step.REGISTER : s;
            resumed = e.step == Step.PLOTS.ordinal() || e.step == Step.TREES.ordinal();
            if (step != Step.LOAD) {
                dropUndecided();
            }
            warmPrefabs();
            ensureLoaded(this::runStep);
        }

        /** The prefabs of the buildings are read into memory on the planning thread, so their first paste does not stall a tick. */
        private void warmPrefabs() {
            try {
                List<VillagePlan.Placed> all = List.copyOf(buildings);
                warmStarted = System.nanoTime();
                warmed = PlanUnit.readAhead(() -> {
                    Set<String> done = new HashSet<>();
                    for (VillagePlan.Placed b : all) {
                        if (done.add(b.prefab() + "|" + b.rotation())) {
                            WorldgenApi.warmPaste(b.prefab(), b.rotation());
                        }
                    }
                });
            } catch (RuntimeException ex) {
                LOGGER.at(Level.FINE).log("%s: prefabs not read ahead: %s", logName(e), ex.toString());
            }
        }

        /**
         * A building that is neither dropped, recorded with a ground level nor pasted was never decided: it is dropped, so it is
         * not pasted on ground that may be half levelled.
         */
        private void dropUndecided() {
            List<String> dropped = new ArrayList<>(e.dropped);
            boolean changed = false;
            for (VillagePlan.Placed b : buildings) {
                String k = key(b);
                if (!dropped.contains(k) && !e.grounds.containsKey(k) && !isBuilt(b, e.buildings)) {
                    dropped.add(k);
                    changed = true;
                }
            }
            if (changed) {
                GeneratedVillages.get().setPlots(e, dropped, e.grounds);
            }
        }

        private SectionReader reader() {
            if (sections == null) {
                sections = new SectionReader(world.getChunkStore());
            }
            return sections;
        }

        /**
         * True when every section of the area is loaded, with one block more around it: a block written on the edge of a section updates
         * its neighbour, and a neighbour that is not loaded would be loaded (or generated) for it.
         */
        private boolean loaded() {
            return TickProbe.sectionsLoaded(reader(), plan.minX() - 1, yMin, plan.minZ() - 1, plan.maxX() + 1, yMax, plan.maxZ() + 1);
        }

        /** Runs then once the sections of the area are in memory: one load, one more try, then the site is refused. */
        private void ensureLoaded(Runnable then) {
            if (loaded()) {
                loads = 0;
                then.run();
                return;
            }
            if (loads >= loadTries(e.step == 0 && step == Step.LOAD)) {
                loadFailed();
                return;
            }
            loads++;
            WorldgenApi.world().loadSections(world.getChunkStore(), plan.minX() - 1, yMin, plan.minZ() - 1, plan.maxX() + 1, yMax, plan.maxZ() + 1)
                    .copy().orTimeout(LOAD_TIMEOUT_S, TimeUnit.SECONDS).whenComplete((v, t) -> {
                        try {
                            if (t != null) {
                                Throwable cause = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
                                int[] s = e.sites.get(e.active);
                                if (cause instanceof TimeoutException) {
                                    LOGGER.at(Level.WARNING).log("%s: section loading not finished after %d s at (%d, %d)", logName(e), LOAD_TIMEOUT_S, s[0], s[1]);
                                } else {
                                    LOGGER.at(Level.WARNING).withCause(cause).log("%s: cannot load the sections at (%d, %d)", logName(e), s[0], s[1]);
                                }
                                WorldgenApi.telemetry().error("worldgen", cause, null, "village.build");
                            }
                            world.execute(() -> {
                                try {
                                    if (live()) {
                                        ensureLoaded(then);
                                    }
                                } catch (RuntimeException | LinkageError ex) {
                                    fail(ex, "cannot resume");
                                }
                            });
                        } catch (RuntimeException | LinkageError ex) {
                            fail(ex, "cannot resume");
                        }
                    });
        }

        private void loadFailed() {
            if (e.step == 0 && step == Step.LOAD) {
                nextSite("sections not loaded", GeneratedVillages.Reason.UNLOADED);
            } else {
                halt();
                abandon(world, e, null, "sections not loaded", GeneratedVillages.Reason.UNLOADED);
            }
        }

        /** Nothing is written yet: the entry moves to its next site and is decided again, or is abandoned when none is left. */
        private void nextSite(String why, GeneratedVillages.Reason reason) {
            halt();
            int[] s = e.sites.get(e.active);
            LOGGER.at(Level.WARNING).log("%s: site (%d, %d) refused, %s", logName(e), s[0], s[1], why);
            GeneratedVillages.get().note(e, reason);
            if (GenerationListener.moveVillage(GeneratedVillages.get(), e)) {
                GenerationListener.decideVillageAgain(world, e);
            } else {
                abandon(world, e, null, "no site fits", reason);
            }
        }

        private void fail(Throwable ex, String why) {
            halt();
            abandon(world, e, ex, why, GeneratedVillages.Reason.ERROR);
        }

        private void runStep() {
            try {
                if (!live()) {
                    return;
                }
                long started = System.nanoTime();
                boolean fine = LOGGER.at(Level.FINE).isEnabled();
                long cpuStarted = fine ? TickProbe.cpuNanos() : -1;
                long gcStarted = fine ? TickProbe.gcPauseMillis() : -1;
                // A world that is busy (chunks generating, a player arriving) gives the builder a smaller share of the tick, or none for a few ticks.
                long load = TickBudget.loadNanos(world);
                long allowed = TickBudget.nanos(load, TickBudget.stepNanos(world), skipped);
                if (allowed == 0) {
                    skipped++;
                    if (LOGGER.at(Level.FINE).isEnabled()) {
                        LOGGER.at(Level.FINE).log("%s: step %s tick skipped, world ticks take %d us (%d skipped)", logName(e), step, load / 1000, skipped);
                    }
                    requeueLater();
                    return;
                }
                skipped = 0;
                deadline = started + allowed;
                readNanos = 0;
                writeNanos = 0;
                pasteNanos = 0;
                workerNanos = 0;
                slowestWrite = 0;
                slowestRead = 0;
                stalled = false;
                // Every tick, before any unit of work: a section that unloaded since the last tick is loaded again, the work waits.
                if (!loaded()) {
                    ensureLoaded(this::runStep);
                    return;
                }
                // the time of the check is its own: the work always has its whole share of the tick
                deadline = System.nanoTime() + allowed;
                loads = 0;
                if (task == null) {
                    task = newTask(step);
                }
                int[] budget = {WRITES_PER_TICK};
                long workStarted = System.nanoTime();
                boolean done = task.work(budget);
                // a tick that only waited for the planning thread is not written
                boolean idle = budget[0] == WRITES_PER_TICK && workerNanos == 0 && writeNanos == 0 && pasteNanos == 0 && !done;
                if (!idle && fine) {
                    long end = System.nanoTime();
                    long reads = readNanos;
                    long writes = writeNanos;
                    long paste = pasteNanos;
                    long cpu = TickProbe.delta(cpuStarted, TickProbe.cpuNanos());
                    long gc = TickProbe.delta(gcStarted, TickProbe.gcPauseMillis());
                    LOGGER.at(Level.FINE).log("%s: step %s tick took %d us (check %d, reads %d, writes %d, paste %d, planning and the rest %d) for %d of %d budget, %d us allowed, world ticks %d us, planning thread %d us, processor %d us, gc pauses %d ms, slowest write %d us, slowest read %d us",
                            logName(e), step, (end - started) / 1000, (workStarted - started) / 1000, reads / 1000, writes / 1000, paste / 1000,
                            Math.max(0, end - workStarted - reads - writes - paste) / 1000, WRITES_PER_TICK - budget[0], WRITES_PER_TICK, allowed / 1000, load / 1000,
                            workerNanos / 1000, cpu < 0 ? -1 : cpu / 1000, gc, slowestWrite / 1000, slowestRead / 1000);
                }
                if (!live()) {
                    return;
                }
                if (!done) {
                    world.execute(this::runStep);
                    return;
                }
                task = null;
                if (step == Step.REGISTER) {
                    return;
                }
                step = next(step);
                GeneratedVillages.get().setStep(e, step.ordinal());
                world.execute(this::runStep);
            } catch (RuntimeException | LinkageError ex) {
                fail(ex, "build error");
            }
        }

        /** Tries the step again after a pause: the world was too busy for this tick. */
        private void requeueLater() {
            try {
                java.util.concurrent.CompletableFuture.delayedExecutor(TickBudget.SKIP_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                        .execute(() -> world.execute(this::runStep));
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).log("%s: a skipped tick could not be queued again: %s", logName(e), ex.toString());
            }
        }

        /** True while the tick has block budget and time: no unit of work starts without it. */
        private boolean room(int[] budget) {
            return budget[0] > 0 && !stalled && System.nanoTime() < deadline;
        }

        /** A unit of planning made on the planning thread over the cells this run reads for it (see {@link PlanUnit}). */
        private <T> PlanUnit<T> planUnit(PlanUnit.Ahead ahead, PlanUnit.Planner<T> planner) {
            PlanUnit<T> u = new PlanUnit<>(planner, (x, z) -> heights.hint(x, z), yMin, yMax, ahead);
            open.add(u);
            return LOGGER.at(Level.FINE).isEnabled() ? u.timed() : u;
        }

        /**
         * Moves a unit of planning on within the budget and the time of the tick: the cells it asks for are read (one unit of budget
         * each) and charged to the reads of the tick. True once it is over (planned or given up, see {@link PlanUnit#failed}); its
         * rounds, cells and planning time then go to the FINE journal with what.
         */
        private boolean stepUnit(PlanUnit<?> u, int[] budget, String what) {
            if (source == null) {
                source = new CellCache.WorldSource(reader());
            }
            boolean over = u.step(source, budget, () -> room(budget));
            readNanos += u.takeReadNanos();
            slowestRead = Math.max(slowestRead, u.takeSlowestRead());
            workerNanos += u.takeWorkerNanos();
            if (over) {
                open.remove(u);
                if (u.failed()) {
                    LOGGER.at(Level.FINE).log("%s: %s", logName(e), u.summary(what));
                } else if (LOGGER.at(Level.FINE).isEnabled()) {
                    LOGGER.at(Level.FINE).log("%s: %s", logName(e), u.summary(what));
                }
            }
            return over;
        }

        private Task newTask(Step s) {
            return switch (s) {
                case LOAD -> new Prepare();
                case PLOTS -> new Plots();
                case TREES -> new Trees();
                case ROADS -> new Roads();
                case BUILDINGS -> new Buildings();
                case TREES_PLANT -> new Plant();
                default -> new Register();
            };
        }

        // ---- reading the ground ----

        /** The ground as the plot and road planners read it, with the ground level of a column kept until the next view. */
        private final class WorldView extends WorldColumns {
            WorldView() {
                super(world, (x, z) -> heights.hint(x, z), yMin, yMax);
                if (LOGGER.at(Level.FINE).isEnabled()) {
                    timed();
                }
            }

            /** The reads of the tick so far are added to the time of the tick, then counted. */
            @Override
            int takeReads() {
                readNanos += takeReadNanos();
                return super.takeReads();
            }
        }

        /** Remembers the column of a write of the current unit: a column that two units write is checked again at the end of the earthworks. */
        private void track(int x, int y, int z, boolean solid) {
            long k = PathPainter.key(x, z);
            int[] t = written.get(k);
            if (t == null) {
                if (solid) {
                    written.put(k, new int[] {y, unit, 0});
                }
                return;
            }
            if (solid) {
                t[0] = Math.min(t[0], y);
            }
            if (t[1] != unit) {
                t[1] = unit;
                t[2] = 1;
            }
        }

        /**
         * Once the earthworks end: a column that more than one unit wrote can have lost under a later unit (a cut, a road) the ground an
         * earlier unit filled. For each such column the lowest block written is checked, the fill under it is laid again when there is a
         * gap, and the block is removed when no ground is near. Reads are charged to the budget as they are made. True when done.
         */
        private boolean sweep(int[] budget) {
            if (sweepColumns == null) {
                sweepColumns = new ArrayList<>();
                for (Map.Entry<Long, int[]> en : written.entrySet()) {
                    if (en.getValue()[2] == 1) {
                        sweepColumns.add(en.getKey());
                    }
                }
                java.util.Collections.sort(sweepColumns);
            }
            WorldView view = new WorldView();
            while (sweepNext < sweepColumns.size() && room(budget)) {
                long k = sweepColumns.get(sweepNext++);
                int x = (int) (k >> 32);
                int z = (int) k;
                int y = written.get(k)[0];
                for (PathPainter.BlockWrite w : Support.holdUp(view, x, y, z, PlotGround.FILL_DEFAULT)) {
                    write(w);
                    budget[0]--;
                }
                if (Support.hangs(view, x, y, z)) {
                    GenClear.erase(world, x, y, z);
                }
                budget[0] -= Math.max(1, view.takeReads());
            }
            return sweepNext >= sweepColumns.size();
        }

        private void write(PathPainter.BlockWrite w) {
            track(w.x(), w.y(), w.z(), Support.solid(w.block()));
            if (!WorldgenApi.world().outOfHeight(w.y())) {
                long t0 = System.nanoTime();
                WorldgenApi.world().setBlock(reader(), world.getChunkStore(), w.x(), w.y(), w.z(), w.block(), SET_NO_PARTICLES);
                long one = System.nanoTime() - t0;
                writeNanos += one;
                slowestWrite = Math.max(slowestWrite, one);
                if (one >= TickProbe.SLOW_OP_NANOS) {
                    // a write that stalled (a lock, a pause): the tick ends after it
                    stalled = true;
                }
            }
        }

        /**
         * Applies writes from the cursor while the budget lasts and returns the new cursor. With record, a write that replaces a block
         * of a tree (wood or leaves) keeps its cell in touched, where the tree cut starts from.
         */
        private int apply(List<PathPainter.BlockWrite> writes, int from, int[] budget, boolean record) {
            int i = from;
            SectionReader reader = record ? reader() : null;
            while (i < writes.size() && room(budget)) {
                PathPainter.BlockWrite w = writes.get(i++);
                if (record && !WorldgenApi.world().outOfHeight(w.y())) {
                    BlockType t = WorldgenApi.world().typeAt(reader, w.x(), w.y(), w.z());
                    if (t != null && GenClear.isTree(t.getId())) {
                        touched.add(new TreeCut.Touched(w.x(), w.y(), w.z(), GenClear.isWood(t.getId())));
                    }
                }
                write(w);
                budget[0]--;
            }
            return i;
        }

        /** The footprint columns (PathPainter.key) of every building of the layout, built once. */
        private Set<Long> footprints() {
            if (footprints == null) {
                Set<Long> columns = new HashSet<>();
                for (VillagePlan.Placed b : buildings) {
                    for (int x = b.minX(); x <= b.maxX(); x++) {
                        for (int z = b.minZ(); z <= b.maxZ(); z++) {
                            columns.add(PathPainter.key(x, z));
                        }
                    }
                }
                footprints = columns;
            }
            return footprints;
        }

        private Set<Long> roadColumns(List<VillagePlan.RoadCell> roads, boolean lanesOnly) {
            Set<Long> out = new HashSet<>();
            for (VillagePlan.RoadCell c : roads) {
                if (!lanesOnly || VillagePlanner.STYLE_LANE.equals(c.style())) {
                    out.add(PathPainter.key(c.x(), c.z()));
                }
            }
            return out;
        }

        private int[] bounds() {
            return new int[] {plan.minX(), plan.maxX(), plan.minZ(), plan.maxZ()};
        }

        /** What a plot leaves alone and shares before the kept buildings are known: every building and every road of the layout. */
        private PlotGround.Site siteAll() {
            if (siteAll == null) {
                siteAll = new PlotGround.Site(footprints(), roadColumns(plan.roads(), false), roadColumns(plan.roads(), true), buildings, null, bounds()).protecting();
            }
            return siteAll;
        }

        /**
         * What a plot leaves alone and shares once the kept buildings are decided: their footprints and levels, the roads that are
         * left. A dropped building owns no column, and the path of a dropped building is levelled like terrain.
         */
        private PlotGround.Site siteKept() {
            if (siteKept == null) {
                Survey s = survey();
                List<VillagePlan.Placed> kept = new ArrayList<>();
                List<Integer> levels = new ArrayList<>();
                Set<Long> columns = new HashSet<>();
                for (int i = 0; i < buildings.size(); i++) {
                    if (s.kept()[i]) {
                        VillagePlan.Placed b = buildings.get(i);
                        kept.add(b);
                        levels.add(s.ground()[i]);
                        for (int x = b.minX(); x <= b.maxX(); x++) {
                            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                                columns.add(PathPainter.key(x, z));
                            }
                        }
                    }
                }
                int[] grounds = new int[levels.size()];
                for (int i = 0; i < grounds.length; i++) {
                    grounds[i] = levels.get(i);
                }
                siteKept = new PlotGround.Site(columns, roadColumns(s.roads(), false), roadColumns(s.roads(), true), kept, grounds, bounds()).protecting();
            }
            return siteKept;
        }

        private BuildingTemplate template(VillagePlan.Placed b) {
            return assets.templates().get(b.prefab());
        }

        /** What each building of the layout draws (see VillageVariety), the same on every run for the same seed. Built once. */
        private List<VillageVariety.Draw> draws() {
            if (draws == null) {
                draws = VillageVariety.draws(plan, e.seed, assets.catalog().swaps(), assets.templates(), heights.biome, heights.place);
            }
            return draws;
        }

        /**
         * Which buildings are kept (the record of dropped buildings, see {@link #keptFlags}), the recorded ground level of each
         * and the roads once the access path of a dropped building is
         * removed. Read once.
         */
        private Survey survey() {
            if (survey != null) {
                return survey;
            }
            int n = buildings.size();
            boolean[] kept = keptFlags(buildings, e.dropped, e.buildings);
            int[] ground = new int[n];
            List<int[]> anchors = new ArrayList<>();
            Set<Long> columns = new HashSet<>();
            boolean station = false;
            int count = 0;
            for (int i = 0; i < n; i++) {
                VillagePlan.Placed b = buildings.get(i);
                if (template(b) == null) {
                    kept[i] = false;
                }
                if (!kept[i]) {
                    continue;
                }
                ground[i] = e.grounds.getOrDefault(key(b), 0);
                count++;
                station |= STATION.equals(b.type());
                anchors.add(new int[] {b.anchorX(), b.anchorZ()});
                for (int x = b.minX(); x <= b.maxX(); x++) {
                    for (int z = b.minZ(); z <= b.maxZ(); z++) {
                        columns.add(PathPainter.key(x, z));
                    }
                }
            }
            if (count < minBuildings(e.kind)) {
                throw new IllegalStateException("too few buildings are kept");
            }
            GeneratedVillages.Kind kind = kindFor(e.kind, station || e.serving != null);
            if (kind != e.kind) {
                GeneratedVillages.get().setKind(e, kind);
            }
            List<VillagePlan.RoadCell> roads = plan.roads();
            for (int i = 0; i < n; i++) {
                if (!kept[i]) {
                    VillagePlan.Placed b = buildings.get(i);
                    roads = dropAccess(roads, b.anchorX(), b.anchorZ(), anchors);
                }
            }
            survey = new Survey(kept, ground, roads, columns);
            return survey;
        }

        /**
         * A kept plot whose plan gave up in PLOTS, before any of its writes: the building is dropped and recorded like a plot on ground too
         * steep. The station is never dropped this way: the build fails instead.
         */
        private void dropLate(int index, VillagePlan.Placed b) {
            if (isStation(b)) {
                throw new IllegalStateException("the plot of the station could not be planned");
            }
            survey().kept()[index] = false;
            String k = key(b);
            List<String> dropped = new ArrayList<>(e.dropped);
            if (!dropped.contains(k)) {
                dropped.add(k);
            }
            Map<String, Integer> grounds = new HashMap<>(e.grounds);
            grounds.remove(k);
            GeneratedVillages.get().setPlots(e, dropped, grounds);
            siteKept = null;
            WorldgenApi.telemetry().count("worldgen.village.building.dropped");
        }

        private boolean hasStation() {
            for (VillagePlan.Placed b : buildings) {
                if (STATION.equals(b.type())) {
                    return true;
                }
            }
            return false;
        }

        // ---- LOAD: plots planned on the untouched ground, then the scan for constructions on old terrain ----

        private final class Prepare implements Task {
            private WorldView view;
            private PlanUnit<PlotGround.Work>[] units;
            /** Why the plan of a plot refused it because of a structure (written by the planning thread, read once the unit is over). */
            private String[] structures;
            private boolean decided;
            private boolean scanning;
            private int scanIndex;
            private final List<String> droppedKeys = new ArrayList<>();
            private final Map<String, Integer> groundKeys = new HashMap<>();
            /** The food rule: whether it was checked, the places to try, the one being planned and why the last one was refused. */
            private boolean foodChecked;
            private List<VillagePlan.Spare> foodTries;
            private int foodNext;
            private PlanUnit<PlotGround.Work> foodUnit;
            private final String[] foodWhy = new String[1];
            private String foodLast = "";

            @Override
            @SuppressWarnings("unchecked")
            public boolean work(int[] budget) {
                if (works == null) {
                    works = new PlotGround.Work[buildings.size()];
                    planned = new boolean[buildings.size()];
                }
                // Every plot is planned on the planning thread, all of them at once: nothing is written during this step, so each plan
                // reads the untouched ground. The world thread only reads the cells the plans ask for, within the budget of the tick.
                if (units == null) {
                    units = new PlanUnit[buildings.size()];
                    structures = new String[buildings.size()];
                }
                PlotGround.Site site = siteAll();
                boolean all = true;
                int inFlight = 0;
                for (int i = 0; i < buildings.size(); i++) {
                    if (planned[i]) {
                        continue;
                    }
                    all = false;
                    VillagePlan.Placed b = buildings.get(i);
                    BuildingTemplate t = template(b);
                    if (t == null) {
                        planned[i] = true;
                        continue;
                    }
                    if (units[i] == null) {
                        // a few plots at a time: each holds the cells it read until it is planned
                        if (inFlight >= PLOTS_IN_FLIGHT) {
                            continue;
                        }
                        int index = i;
                        units[i] = planUnit(PlanUnit.Ahead.COLUMN, v -> {
                            PlotGround.Work w = PlotGround.plan(b, t, v, site);
                            structures[index] = w == null ? PlotGround.structureCause(b, t, v, site) : null;
                            return w;
                        }).columns(PlotGround.readBox(b, bounds()));
                    }
                    inFlight++;
                    if (stepUnit(units[i], budget, "plot of " + b.type() + " at (" + b.originX() + ", " + b.originZ() + ")")) {
                        // a plot whose plan gives up is dropped like a plot on ground too steep
                        works[i] = units[i].failed() ? null : units[i].result();
                        if (works[i] == null && structures[i] != null && LOGGER.at(Level.FINE).isEnabled()) {
                            LOGGER.at(Level.FINE).log("%s: %s at (%d, %d) dropped, %s", logName(e), b.type(), b.originX(), b.originZ(), structures[i]);
                        }
                        units[i] = null;
                        planned[i] = true;
                        inFlight--;
                    }
                }
                all = true;
                for (boolean pl : planned) {
                    all &= pl;
                }
                if (!all) {
                    return false;
                }
                if (!foodChecked) {
                    if (!foodShop(budget)) {
                        return false;
                    }
                    foodChecked = true;
                }
                if (!decided) {
                    decided = true;
                    int kept = 0;
                    boolean station = false;
                    for (int i = 0; i < buildings.size(); i++) {
                        if (works[i] != null) {
                            kept++;
                            groundKeys.put(key(buildings.get(i)), works[i].groundY());
                            station |= STATION.equals(buildings.get(i).type());
                        } else {
                            droppedKeys.add(key(buildings.get(i)));
                        }
                    }
                    Verdict verdict = verdict(GeneratedVillages.ownStation(e), hasStation(), kept, station, minBuildings(e.kind));
                    if (verdict == Verdict.REFUSE) {
                        nextSite("too few buildings fit the ground (" + groundDetail() + ")", GeneratedVillages.Reason.GROUND_REFUSED);
                        return true;
                    }
                    // A village that lost its station, or whose layout has none, is a hamlet.
                    if (verdict == Verdict.HAMLET && e.kind == GeneratedVillages.Kind.VILLAGE) {
                        LOGGER.at(Level.WARNING).log("%s becomes a hamlet (%s)", logName(e), groundDetail());
                        boolean portalStation = needsPortalStation(verdict, e.kind, e.portal);
                        GeneratedVillages.get().setKind(e, GeneratedVillages.Kind.HAMLET);
                        if (portalStation) {
                            // the portal had no station of its own besides the village's: its lone station is planned, away from the hamlet
                            GenerationListener.planPortalStationLater(world, e);
                        }
                    }
                    scanning = scanWanted();
                    if (scanning && structureInArea()) {
                        nextSite("a structure of the registry is in the area", GeneratedVillages.Reason.STRUCTURE);
                        return true;
                    }
                }
                if (scanning && !scan(budget)) {
                    return false;
                }
                if (stopped) {
                    return true;
                }
                // The decision is final: the dropped buildings are recorded once, and never decided again by the ground.
                GeneratedVillages.get().setPlots(e, droppedKeys, groundKeys);
                for (int i = 0; i < droppedKeys.size(); i++) {
                    WorldgenApi.telemetry().count("worldgen.village.building.dropped");
                }
                return true;
            }

            /**
             * The food rule of a village: when every food shop of the layout is refused, a food shop is planned on the slot of a house (the
             * spare places of the layout, nearest the square first, a kept house before a refused one), the ground of its levelled area
             * checked as any plot is (a structure of the game in it refuses it). The first that is planned replaces its house in the layout,
             * the house being recorded as dropped. No place that works: the village is kept without food shop, one FINE line says why.
             * False while a plan is in progress.
             */
            private boolean foodShop(int[] budget) {
                if (foodTries == null) {
                    Set<String> food = assets.catalog().foodTypes();
                    if (!plan.village() || food.isEmpty() || keptFood(food)) {
                        foodTries = List.of();
                        return true;
                    }
                    boolean[] workable = new boolean[buildings.size()];
                    for (int i = 0; i < workable.length; i++) {
                        workable[i] = works[i] != null;
                    }
                    foodTries = VillageFood.candidates(plan, workable);
                    if (foodTries.isEmpty()) {
                        noFoodShop("no food shop fits the slot of a house");
                        return true;
                    }
                }
                while (foodNext < foodTries.size()) {
                    VillagePlan.Spare spare = foodTries.get(foodNext);
                    VillagePlan.Placed shop = spare.food();
                    BuildingTemplate t = template(shop);
                    if (t == null) {
                        foodNext++;
                        continue;
                    }
                    if (foodUnit == null) {
                        PlotGround.Site site = siteSwap(spare);
                        foodWhy[0] = null;
                        foodUnit = planUnit(PlanUnit.Ahead.COLUMN, v -> {
                            PlotGround.Work w = PlotGround.plan(shop, t, v, site);
                            foodWhy[0] = w == null ? PlotGround.structureCause(shop, t, v, site) : null;
                            return w;
                        }).columns(PlotGround.readBox(shop, bounds()));
                    }
                    if (!stepUnit(foodUnit, budget, "plot of the food shop " + shop.type() + " at (" + shop.originX() + ", " + shop.originZ() + ")")) {
                        return false;
                    }
                    PlotGround.Work w = foodUnit.failed() ? null : foodUnit.result();
                    foodUnit = null;
                    if (w != null) {
                        swapFood(spare, w);
                        return true;
                    }
                    foodLast = foodWhy[0] != null ? foodWhy[0] : "the ground is too steep";
                    foodNext++;
                }
                noFoodShop("no food shop could be planned on the slot of a house, the last one: " + foodLast);
                return true;
            }

            private boolean keptFood(Set<String> food) {
                for (int i = 0; i < buildings.size(); i++) {
                    if (works[i] != null && VillageFood.isFood(buildings.get(i), food)) {
                        return true;
                    }
                }
                return false;
            }

            /** What a plot leaves alone when the food shop takes the slot of a house: the buildings planned on the ground (not that house), the shop, all roads. */
            private PlotGround.Site siteSwap(VillagePlan.Spare spare) {
                List<VillagePlan.Placed> list = new ArrayList<>();
                Set<Long> columns = new HashSet<>();
                for (int i = 0; i < buildings.size(); i++) {
                    if (works[i] != null && !buildings.get(i).equals(spare.house())) {
                        list.add(buildings.get(i));
                    }
                }
                list.add(spare.food());
                for (VillagePlan.Placed b : list) {
                    for (int x = b.minX(); x <= b.maxX(); x++) {
                        for (int z = b.minZ(); z <= b.maxZ(); z++) {
                            columns.add(PathPainter.key(x, z));
                        }
                    }
                }
                return new PlotGround.Site(columns, roadColumns(plan.roads(), false), roadColumns(plan.roads(), true), list, null, bounds()).protecting();
            }

            /** The food shop takes the place of its house, in the layout and in the plots planned. The house is recorded as dropped with the decision. */
            private void swapFood(VillagePlan.Spare spare, PlotGround.Work w) {
                plan = VillageFood.with(plan, spare);
                buildings = plan.buildings();
                int i = buildings.indexOf(spare.food());
                works[i] = w;
                planned[i] = true;
                droppedKeys.add(key(spare.house()));
                siteAll = null;
                footprints = null;
                siteKept = null;
                survey = null;
                draws = null;
                // the prefab of the shop, read ahead for its paste
                VillagePlan.Placed shop = spare.food();
                java.util.concurrent.CompletableFuture<Void> more = PlanUnit.readAhead(() -> WorldgenApi.warmPaste(shop.prefab(), shop.rotation()));
                if (more != null) {
                    warmed = warmed == null ? more : java.util.concurrent.CompletableFuture.allOf(warmed, more);
                    warmStarted = System.nanoTime();
                }
                WorldgenApi.telemetry().count("worldgen.village.food.swapped");
                if (LOGGER.at(Level.FINE).isEnabled()) {
                    LOGGER.at(Level.FINE).log("%s: every food shop was refused, %s at (%d, %d) takes the slot of the %s at (%d, %d)", logName(e),
                            shop.type(), shop.originX(), shop.originZ(), spare.house().type(), spare.house().originX(), spare.house().originZ());
                }
            }

            private void noFoodShop(String why) {
                WorldgenApi.telemetry().count("worldgen.village.food.missing");
                if (LOGGER.at(Level.FINE).isEnabled()) {
                    LOGGER.at(Level.FINE).log("%s: no food shop is built (%s)", logName(e), why);
                }
            }

            /** What the plots refused: how many buildings were kept, and for the first few dropped ones the step of the ground and the type. */
            private String groundDetail() {
                int keptCount = 0;
                for (PlotGround.Work w : works) {
                    keptCount += w != null ? 1 : 0;
                }
                StringBuilder sb = new StringBuilder("kept ").append(keptCount).append(" of ").append(buildings.size());
                int shown = 0;
                for (int i = 0; i < buildings.size() && shown < 3; i++) {
                    if (works[i] == null) {
                        VillagePlan.Placed b = buildings.get(i);
                        String why = structures != null && structures[i] != null ? structures[i] : null;
                        if (why == null) {
                            if (view == null) {
                                view = new WorldView();
                            }
                            why = PlotGround.spread(b, template(b), view, bounds()).cause();
                        }
                        sb.append(shown == 0 ? ", dropped " : ", ").append(b.type()).append(" at (").append(b.originX()).append(", ").append(b.originZ())
                                .append("), ").append(why);
                        shown++;
                    }
                }
                return sb.toString();
            }

            private boolean scanWanted() {
                // a forced entry is built on explored terrain whatever the setting, so it always checks what stands there
                if (!WorldgenSettings.oldTerrain() && !e.forced) {
                    return false;
                }
                NewChunks news = GenerationListener.newChunksOf(world);
                for (long[] c : plan.chunks()) {
                    if (!news.isNew((int) c[0], (int) c[1])) {
                        return true;
                    }
                }
                return false;
            }

            private boolean structureInArea() {
                int[] wide = {plan.minX() - StationBuilder.BUILT_MARGIN, yMin, plan.minZ() - StationBuilder.BUILT_MARGIN,
                        plan.maxX() + StationBuilder.BUILT_MARGIN, yMax, plan.maxZ() + StationBuilder.BUILT_MARGIN};
                for (PlacedStructure r : WorldgenApi.world().structuresIn(world)) {
                    int[] at = r.box();
                    if (at != null && BuiltBlocks.overlaps(wide, at)) {
                        return true;
                    }
                }
                return false;
            }

            /** Reads the columns of the area for blocks players build, a few rows around the sampled ground. */
            private boolean scan(int[] budget) {
                int width = plan.maxX() - plan.minX() + 1;
                int columns = width * (plan.maxZ() - plan.minZ() + 1);
                SectionReader reader = new SectionReader(world.getChunkStore());
                while (scanIndex < columns && room(budget)) {
                    int x = plan.minX() + scanIndex % width;
                    int z = plan.minZ() + scanIndex / width;
                    scanIndex++;
                    int h = heights.hint(x, z);
                    int from = Math.max(yMin, h - BUILT_BELOW), to = Math.min(yMax, h + BUILT_ABOVE);
                    // the real number of reads of the column
                    budget[0] -= Math.max(1, to - from + 1);
                    for (int y = from; y <= to; y++) {
                        BlockType t = WorldgenApi.world().typeAt(reader, x, y, z);
                        if (t != null && BuiltBlocks.isBuilt(t.getId())) {
                            nextSite("a player construction (" + t.getId() + ") stands at (" + x + ", " + y + ", " + z + ")", GeneratedVillages.Reason.PLAYER_BUILD);
                            return true;
                        }
                    }
                }
                return scanIndex >= columns;
            }
        }

        // ---- PLOTS ----

        private final class Plots implements Task {
            private int index;
            private Boolean replanAll;

            /** True when a building was dropped: the plots planned before that decision counted it, so they are planned again. */
            private boolean replan(Survey survey) {
                if (replanAll == null) {
                    replanAll = false;
                    for (boolean k : survey.kept()) {
                        replanAll |= !k;
                    }
                }
                return replanAll;
            }
            private List<PathPainter.BlockWrite> current;
            private int cursor;
            /** The plan of the plot at index, on the planning thread. */
            private PlanUnit<PlotGround.Work> planning;

            @Override
            public boolean work(int[] budget) {
                if (works == null) {
                    works = new PlotGround.Work[buildings.size()];
                    planned = new boolean[buildings.size()];
                }
                while (index < buildings.size()) {
                    if (current == null) {
                        if (!room(budget)) {
                            return false;
                        }
                        PlotGround.Work w = works[index];
                        VillagePlan.Placed b = buildings.get(index);
                        Survey survey = survey();
                        if (!survey.kept()[index]) {
                            planned[index] = true;
                            w = null;
                        } else if (replan(survey) || !planned[index]) {
                            // The kept plots are planned again on the kept buildings and the roads that are left (a dropped building owns
                            // no column), at the recorded level, whatever the half-levelled ground now says.
                            BuildingTemplate t = template(b);
                            Integer level = e.grounds.get(key(b));
                            if (t == null || level == null) {
                                w = null;
                            } else {
                                // planned on the planning thread over the ground as the plots before it left it
                                if (planning == null) {
                                    PlotGround.Site site = siteKept();
                                    int ground = level;
                                    planning = planUnit(PlanUnit.Ahead.COLUMN, v -> PlotGround.plan(b, t, v, ground, site)).columns(PlotGround.readBox(b, bounds()));
                                }
                                if (!stepUnit(planning, budget, "plot of " + b.type() + " at (" + b.originX() + ", " + b.originZ() + ")")) {
                                    return false;
                                }
                                if (planning.failed() || planning.result() == null) {
                                    // nothing written yet for it (or a structure now lies in its levelled area): the building is dropped like a
                                    // plot on ground too steep
                                    dropLate(index, b);
                                    w = null;
                                } else {
                                    w = planning.result();
                                }
                                planning = null;
                            }
                            planned[index] = true;
                        }
                        current = w == null ? List.of() : w.writes();
                        cursor = 0;
                        unit++;
                    }
                    cursor = apply(current, cursor, budget, true);
                    if (cursor < current.size()) {
                        return false;
                    }
                    works[index] = null;
                    current = null;
                    index++;
                }
                return true;
            }
        }

        // ---- TREES ----

        /**
         * Removes the trees the plot writes left without a way to stand (see TreeCut): a tree whose trunk, branch or root a plot
         * replaced, a tree no trunk holds on solid ground, and leaves no wood holds. It starts from the tree cells the plots replaced
         * (touched), from the trunks standing above a road column (the painter clears only a stack of plants) and, after a restart
         * that lost touched, from every tree block around the kept plots.
         */
        private final class Trees implements Task {
            private final WorldView view = new WorldView();
            /** Columns to search: {x, z, fromY, toY, mode}. Mode 0: a road column (fromY is Integer.MIN_VALUE), trunks only. Mode 1: any tree block. */
            private final List<int[]> columns = new ArrayList<>();
            private final List<TreeCut.Touched> seeds = new ArrayList<>(touched);
            private final ArrayDeque<int[]> pending = new ArrayDeque<>();
            private final TreeCut.Cutter cutter;
            private int next;
            private int seedNext;
            private boolean warned;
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
                        return inPlan(x, z);
                    }
                }, touched);
                Survey s = survey();
                Set<Long> seen = new HashSet<>();
                for (VillagePlan.RoadCell c : s.roads()) {
                    if (seen.add(PathPainter.key(c.x(), c.z()))) {
                        columns.add(new int[] {c.x(), c.z(), Integer.MIN_VALUE, 0, 0});
                    }
                }
                if (resumed) {
                    addScan(s);
                }
            }

            /** The columns around each kept plot, from its ground to TREE_SCAN above, inside the area its writes can reach. */
            private void addScan(Survey s) {
                int out = PlotGround.REACH + 1;
                for (int i = 0; i < buildings.size(); i++) {
                    if (!s.kept()[i]) {
                        continue;
                    }
                    VillagePlan.Placed b = buildings.get(i);
                    for (int x = b.minX() - out; x <= b.maxX() + out; x++) {
                        for (int z = b.minZ() - out; z <= b.maxZ() + out; z++) {
                            if (inPlan(x, z)) {
                                columns.add(new int[] {x, z, s.ground()[i], s.ground()[i] + TREE_SCAN, 1});
                            }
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
                            // Seeds go by batches of a few cells that lie close, so one search serves them all.
                            List<TreeCut.Touched> batch = new ArrayList<>();
                            TreeCut.Touched first = seeds.get(seedNext);
                            while (seedNext < seeds.size() && batch.size() < SEED_BATCH && near(first, seeds.get(seedNext))) {
                                batch.add(seeds.get(seedNext++));
                            }
                            List<int[]> cells = new ArrayList<>();
                            for (TreeCut.Touched t : batch) {
                                cells.add(new int[] {t.x(), t.y(), t.z()});
                            }
                            search = planUnit(PlanUnit.Ahead.TREE, v -> evaluate(v, batch)).around(cells);
                        }
                        // The search runs on the planning thread over the cells read so far; nothing is written until it is done.
                        if (!stepUnit(search, budget, "tree batch")) {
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
                            LOGGER.at(Level.WARNING).log("%s: a tree is too big to be cut whole, left in place", logName(e));
                        }
                        pending.addAll(r.erase());
                    } else {
                        return true;
                    }
                    budget[0] -= view.takeReads();
                }
                return pending.isEmpty() && next >= columns.size() && seedNext >= seeds.size() && search == null;
            }

            /**
             * Planning thread: one round of the search of a batch. What a round over guessed cells marked done is dropped by the next round,
             * the world thread keeps what the last round marked (commit).
             */
            private TreeCut.Result evaluate(CellView v, List<TreeCut.Touched> batch) {
                cutter.rollback();
                cutter.mark();
                cutView = v;
                return cutter.evaluate(batch);
            }

            private boolean near(TreeCut.Touched a, TreeCut.Touched b) {
                return Math.abs(a.x() - b.x()) <= SEED_SPAN && Math.abs(a.z() - b.z()) <= SEED_SPAN;
            }

            /** Clears a tree cell: air, or the soil around it when the cell is buried in the ground (a trunk below the surface). */
            private void clear(int[] cell) {
                String id = view.blockAt(cell[0], cell[1], cell[2]);
                if (!GenClear.removable(id)) {
                    return;
                }
                unit++;
                String with = GenClear.isWood(id) ? Surface.clearedTo(view, cell[0], cell[1], cell[2]) : EMPTY;
                if (EMPTY.equals(with)) {
                    track(cell[0], cell[1], cell[2], false);
                    GenClear.erase(world, cell[0], cell[1], cell[2]);
                } else {
                    // a buried cell never ends up over air: the column is filled down to the ground first
                    for (PathPainter.BlockWrite w : Support.close(List.of(new PathPainter.BlockWrite(cell[0], cell[1], cell[2], with)), view, with)) {
                        write(w);
                    }
                }
            }

            /** Adds the tree cells of a column between two heights as touched cells. */
            private void search(int[] column) {
                int x = column[0];
                int z = column[1];
                int from = column[2];
                int to = column[3];
                if (from == Integer.MIN_VALUE) {
                    int ground = view.surfaceY(x, z);
                    from = ground + 1;
                    to = ground + ROAD_CLEAR;
                }
                for (int y = Math.max(yMin, from); y <= Math.min(yMax, to); y++) {
                    String id = view.blockAt(x, y, z);
                    if (column[4] == 0 ? GenClear.isTrunk(id) : GenClear.isTree(id)) {
                        TreeCut.Touched t = new TreeCut.Touched(x, y, z, column[4] == 0);
                        seeds.add(t);
                        cutter.touch(t);
                    }
                }
            }

            /** True when the column is inside the bounds the plan checked: the cut never reaches beyond them. */
            private boolean inPlan(int x, int z) {
                return x >= plan.minX() && x <= plan.maxX() && z >= plan.minZ() && z <= plan.maxZ();
            }
        }

        // ---- ROADS ----

        /** The road network and its regions, prepared on the planning thread. */
        private record Network(PathPainter.Painter painter, List<PathPainter.Region> regions) {
        }

        private final class Roads implements Task {
            private PathPainter.Painter painter;
            private List<PathPainter.Region> regions;
            private int next;
            private List<PathPainter.BlockWrite> writes;
            private int cursor;
            /** The paint of the region at next, on the planning thread. */
            private PlanUnit<List<PathPainter.BlockWrite>> paint;
            private PlanUnit<Network> preparing;

            @Override
            public boolean work(int[] budget) {
                if (painter == null) {
                    // the network and its regions are prepared on the planning thread too (they read no cell)
                    if (preparing == null) {
                        Survey s = survey();
                        List<VillagePlan.RoadCell> roads = List.copyOf(s.roads());
                        Map<String, VillageCatalog.PathStyle> styles = assets.catalog().stylesFor(heights.biome);
                        Set<Long> kept = s.protectedColumns();
                        preparing = planUnit(PlanUnit.Ahead.COLUMN, v -> {
                            PathPainter.Painter p = PathPainter.prepare(roads, styles, kept);
                            return new Network(p, p.regions(ROAD_REGION));
                        });
                    }
                    if (!stepUnit(preparing, budget, "road network")) {
                        return false;
                    }
                    if (preparing.failed()) {
                        throw new IllegalStateException("the road network could not be prepared");
                    }
                    painter = preparing.result().painter();
                    regions = preparing.result().regions();
                    preparing = null;
                }
                while (true) {
                    if (writes != null) {
                        cursor = apply(writes, cursor, budget, false);
                        if (cursor < writes.size()) {
                            return false;
                        }
                        writes = null;
                    }
                    if (next >= regions.size()) {
                        return sweep(budget);
                    }
                    if (!room(budget)) {
                        return false;
                    }
                    // One region is one unit, painted on the planning thread over the ground as the regions before it left it.
                    if (paint == null) {
                        PathPainter.Painter p = painter;
                        PathPainter.Region region = regions.get(next);
                        long seed = e.seed;
                        paint = planUnit(PlanUnit.Ahead.COLUMN, v -> p.paint(v, seed, region))
                                .columns(new int[] {region.minX() - 1, region.maxX() + 1, region.minZ() - 1, region.maxZ() + 1});
                    }
                    if (!stepUnit(paint, budget, "road region at (" + regions.get(next).minX() + ", " + regions.get(next).minZ() + ")")) {
                        return false;
                    }
                    // a region whose plan gives up is left unpainted
                    writes = paint.failed() ? List.of() : paint.result();
                    paint = null;
                    next++;
                    cursor = 0;
                    unit++;
                }
            }
        }

        // ---- BUILDINGS ----

        private final class Buildings implements Task {
            private int index;
            /** The paste of the building at index in progress, written a slice per tick, and the slices so far. */
            private BuildingPaste job;
            private int slices;
            /** The pad and the apron of the building at index, once its paste is written (or was found written). */
            private Finish finish;

            @Override
            public boolean work(int[] budget) {
                Survey s = survey();
                ensureName();
                while (index < buildings.size()) {
                    if (!s.kept()[index]) {
                        index++;
                        continue;
                    }
                    VillagePlan.Placed p = buildings.get(index);
                    GeneratedVillages.Built done = builtOf(p);
                    if (done != null) {
                        if (isStation(p)) {
                            registerStation(done);
                        }
                        index++;
                        continue;
                    }
                    if (!room(budget)) {
                        return false;
                    }
                    if (finish == null && job == null && alreadyPasted(p, s.ground()[index])) {
                        finish = new Finish(p, s.ground()[index]);
                    }
                    if (finish != null) {
                        // the pad and the apron, over as many ticks as their reads and writes need
                        if (!finish.step(budget)) {
                            return false;
                        }
                        finish = null;
                        record(p, origin(p, s.ground()[index]));
                        index++;
                        if (!room(budget)) {
                            return index >= buildings.size();
                        }
                        continue;
                    }
                    if (job == null && !PlanUnit.readAheadOver(warmed, warmStarted)) {
                        // the prefabs are still read on the planning thread: the paste would wait for them on the world thread
                        return false;
                    }
                    if (job == null) {
                        long prepared = System.nanoTime();
                        job = beginPaste(index, p, s.ground()[index]);
                        pasteNanos += System.nanoTime() - prepared;
                        slices = 0;
                        if (job == null) {
                            if (isStation(p)) {
                                throw new IllegalStateException("the station could not be pasted");
                            }
                            LOGGER.at(Level.WARNING).log("%s: building %s not pasted at (%d, %d)", logName(e), p.prefab(), p.originX(), p.originZ());
                            WorldgenApi.telemetry().count("worldgen.village.building.dropped");
                            index++;
                            continue;
                        }
                        // a prefab read for the first time can use the whole tick: its first slice comes at the next one
                        if (!room(budget)) {
                            return false;
                        }
                    }
                    // one slice per tick: the cells of the building go from the bottom up, the registry only hears of it once it is whole
                    int cells = Math.min(budget[0], PASTE_SLICE_CELLS);
                    long started = System.nanoTime();
                    // at least a millisecond, so a tick that was already busy still moves the paste on
                    int n = job.step(cells, Math.max(1_000_000L, deadline - System.nanoTime()));
                    pasteNanos += System.nanoTime() - started;
                    slices++;
                    if (LOGGER.at(Level.FINE).isEnabled()) {
                        LOGGER.at(Level.FINE).log("%s: paste of %s slice %d wrote %d cells (%d of %d) in %d us", logName(e), p.prefab(), slices, n,
                                job.written(), job.total(), (System.nanoTime() - started) / 1000);
                    }
                    if (job.done()) {
                        if (LOGGER.at(Level.FINE).isEnabled()) {
                            LOGGER.at(Level.FINE).log("%s: paste of %s took %d us in %d slices", logName(e), p.prefab(), job.nanos() / 1000, slices);
                        }
                        job = null;
                        finish = new Finish(p, s.ground()[index]);
                    }
                    return false;
                }
                return true;
            }
        }

        // ---- TREES_PLANT ----

        /** Pastes the small trees of the village (see VillageTrees), one unit each, on the ground of their column. */
        private final class Plant implements Task {
            private final WorldView view = new WorldView();
            private List<VillageTrees.Tree> trees;
            /** The plan of the trees, on the planning thread (it reads no cell). */
            private PlanUnit<List<VillageTrees.Tree>> planning;
            private int index;
            /** The tree being pasted, written a slice at a time, and its description for the journal. */
            private BuildingPaste job;
            private VillageTrees.Tree jobTree;

            /** The smoothing of the ground (see {@link Smoothing}) that comes before the trees: its area, then its tiles one unit each. */
            private boolean smoothed;
            private PlanUnit<Smoothing.Area> areaUnit;
            private Smoothing.Area area;
            private List<int[]> tiles;
            private int tileNext;
            private PlanUnit<List<PathPainter.BlockWrite>> tileUnit;
            private List<PathPainter.BlockWrite> tileWrites;
            private int tileCursor;

            /** Fills the pits and cuts the bumps the earthworks left, a tile at a time. True once every tile is done (or the smoothing gave up). */
            private boolean smooth(int[] budget) {
                if (area == null) {
                    if (areaUnit == null) {
                        Survey s = survey();
                        List<VillagePlan.Placed> keptBuildings = new ArrayList<>();
                        for (int i = 0; i < buildings.size(); i++) {
                            if (s.kept()[i]) {
                                keptBuildings.add(buildings.get(i));
                            }
                        }
                        Set<Long> columns = siteKept().footprints();
                        Set<Long> roads = roadColumns(s.roads(), false);
                        VillageAssets.Loaded loaded = assets;
                        int[] bounds = bounds();
                        areaUnit = planUnit(PlanUnit.Ahead.COLUMN, v -> {
                            Set<Long> entries = new HashSet<>();
                            for (VillagePlan.Placed b : keptBuildings) {
                                BuildingTemplate t = loaded.templates().get(b.prefab());
                                if (t != null) {
                                    entries.addAll(EntryZone.world(b, t));
                                }
                            }
                            return Smoothing.area(keptBuildings, columns, roads, entries, bounds);
                        });
                    }
                    if (!stepUnit(areaUnit, budget, "smoothing area")) {
                        return false;
                    }
                    if (areaUnit.failed()) {
                        return true;
                    }
                    area = areaUnit.result();
                    tiles = area.tiles();
                    areaUnit = null;
                }
                while (true) {
                    if (tileWrites != null) {
                        tileCursor = apply(tileWrites, tileCursor, budget, false);
                        if (tileCursor < tileWrites.size()) {
                            return false;
                        }
                        tileWrites = null;
                    }
                    if (tileNext >= tiles.size()) {
                        return true;
                    }
                    if (!room(budget)) {
                        return false;
                    }
                    // a tile reads the ground as the tiles before it left it, one column past its box
                    if (tileUnit == null) {
                        int[] box = Smoothing.box(tiles.get(tileNext));
                        Smoothing.Area a = area;
                        tileUnit = planUnit(PlanUnit.Ahead.COLUMN, v -> Smoothing.plan(v, box, a))
                                .columns(new int[] {box[0] - 1, box[1] + 1, box[2] - 1, box[3] + 1});
                    }
                    if (!stepUnit(tileUnit, budget, "smoothing tile " + tileNext)) {
                        return false;
                    }
                    // a tile whose plan gives up is left as it is
                    tileWrites = tileUnit.failed() ? List.of() : tileUnit.result();
                    tileUnit = null;
                    tileNext++;
                    tileCursor = 0;
                    unit++;
                }
            }

            @Override
            public boolean work(int[] budget) {
                if (!smoothed) {
                    if (!smooth(budget)) {
                        return false;
                    }
                    smoothed = true;
                    if (e.kind == GeneratedVillages.Kind.CABIN) {
                        // a cabin stands in its forest: no decorative tree on its cleared plot
                        return true;
                    }
                    // the trees start at the next tick
                    return false;
                }
                if (trees == null) {
                    if (planning == null) {
                        Survey s = survey();
                        boolean[] kept = s.kept().clone();
                        List<VillagePlan.RoadCell> roads = List.copyOf(s.roads());
                        long seed = e.seed;
                        String biome = heights.biome;
                        VillageAssets.Loaded loaded = assets;
                        planning = planUnit(PlanUnit.Ahead.COLUMN, v -> {
                            List<VillageTrees.Tree> planted = VillageTrees.plan(plan, kept, roads, seed, biome, loaded.catalog().trees(), loaded.trees());
                            // the prefabs of the trees are read into memory here too, so that no paste waits for the disk
                            Set<String> warmed = new HashSet<>();
                            for (VillageTrees.Tree t : planted) {
                                if (warmed.add(t.prefab())) {
                                    WorldgenApi.warmPaste(t.prefab(), null);
                                }
                            }
                            return planted;
                        });
                    }
                    if (!stepUnit(planning, budget, "village trees")) {
                        return false;
                    }
                    trees = planning.failed() ? List.of() : planning.result();
                    planning = null;
                    // the trees start at the next tick
                    return false;
                }
                // the trees of a tick share one slice of time: they are small, several fit in it
                while (job != null || index < trees.size()) {
                    if (!room(budget)) {
                        return false;
                    }
                    if (job == null) {
                        VillageTrees.Tree next = trees.get(index++);
                        job = beginTree(next);
                        jobTree = next;
                        budget[0] -= Math.max(1, view.takeReads());
                        continue;
                    }
                    long pasteStarted = System.nanoTime();
                    int n = job.step(Math.min(budget[0], PASTE_SLICE_CELLS), Math.max(1L, deadline - System.nanoTime()));
                    pasteNanos += System.nanoTime() - pasteStarted;
                    budget[0] -= Math.max(1, n);
                    if (n == 0 && !job.done()) {
                        // a section is not in memory: the next tick tries again, so the stall limit counts ticks
                        return false;
                    }
                    if (job.done()) {
                        if (LOGGER.at(Level.FINE).isEnabled()) {
                            LOGGER.at(Level.FINE).log("%s: tree %s of %d cells pasted in %d us", logName(e), jobTree.prefab(), job.total(), job.nanos() / 1000);
                        }
                        job = null;
                    }
                }
                return true;
            }

            /** The ground of the column when a tree can stand there: solid, dry, not already holding a tree, on flat enough ground. Else MIN_VALUE. */
            private int groundFor(VillageTrees.Tree t) {
                int ground = view.surfaceY(t.x(), t.z());
                if (ground <= yMin || !view.solid(t.x(), ground, t.z()) || view.water(t.x(), ground + 1, t.z())) {
                    return Integer.MIN_VALUE;
                }
                String above = view.blockAt(t.x(), ground + 1, t.z());
                if ((!EMPTY.equals(above) && !GenClear.removable(above)) || GenClear.isTree(above)) {
                    return Integer.MIN_VALUE;
                }
                for (int[] d : new int[][] {{TREE_FLAT, 0}, {-TREE_FLAT, 0}, {0, TREE_FLAT}, {0, -TREE_FLAT}}) {
                    if (Math.abs(view.surfaceY(t.x() + d[0], t.z() + d[1]) - ground) > TREE_SLOPE) {
                        return Integer.MIN_VALUE;
                    }
                }
                return ground;
            }

            /** True when the column is within the apron width of a kept building: no tree stands on the apron. */
            private boolean onApron(int x, int z) {
                boolean[] kept = survey().kept();
                for (int i = 0; i < buildings.size(); i++) {
                    VillagePlan.Placed b = buildings.get(i);
                    if (kept[i] && x >= b.minX() - Apron.MAX_WIDTH && x <= b.maxX() + Apron.MAX_WIDTH
                            && z >= b.minZ() - Apron.MAX_WIDTH && z <= b.maxZ() + Apron.MAX_WIDTH) {
                        return true;
                    }
                }
                return false;
            }

            /** The paste of a tree on the ground of its column, or null when none can stand there. The base cell goes last, so that a tree cut by a restart is pasted again whole. */
            private BuildingPaste beginTree(VillageTrees.Tree t) {
                try {
                    if (onApron(t.x(), t.z())) {
                        return null;
                    }
                    int ground = groundFor(t);
                    if (ground == Integer.MIN_VALUE) {
                        return null;
                    }
                    return WorldgenApi.beginScenery(world, t.prefab(), new Vector3i(t.x(), ground + 1, t.z()), t.rotation(), new Vector3i());
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("%s: tree %s not planted at (%d, %d)", logName(e), t.prefab(), t.x(), t.z());
                    WorldgenApi.telemetry().error("worldgen", ex, null, "village.tree");
                    return null;
                }
            }
        }

        private boolean isStation(VillagePlan.Placed p) {
            return e.kind == GeneratedVillages.Kind.VILLAGE && STATION.equals(p.type());
        }

        private GeneratedVillages.Built builtOf(VillagePlan.Placed p) {
            for (GeneratedVillages.Built b : e.buildings) {
                if (b.x() == p.originX() && b.z() == p.originZ() && b.prefab().equals(p.prefab())) {
                    return b;
                }
            }
            return null;
        }

        private Vector3i origin(VillagePlan.Placed p, int ground) {
            return new Vector3i(p.originX(), ground + 1 - template(p).anchor().y, p.originZ());
        }

        /**
         * True when the highest non-Empty, non-marker cell of the prefab, above the ground level (the plot was cleared there), already holds a
         * block: the building was pasted before the registry recorded it.
         */
        private boolean alreadyPasted(VillagePlan.Placed p, int ground) {
            BuildingTemplate t = template(p);
            if (t.top() == null || t.top().y < t.anchor().y) {
                return false;
            }
            Vector3i at = world(origin(p, ground), p.rotation(), t.top());
            BlockType b = WorldgenApi.world().typeAt(new SectionReader(world.getChunkStore()), at.x, at.y, at.z);
            return b != null && !BlockType.EMPTY_KEY.equals(b.getId());
        }

        /**
         * Prepares the paste of a building on its plot with what it drew (materials, paintings, exterior decor). Null when it cannot be
         * pasted. The highest cell of the prefab is written last: the check after a restart looks at it.
         */
        private BuildingPaste beginPaste(int index, VillagePlan.Placed p, int ground) {
            Vector3i origin = origin(p, ground);
            BuildingVariation variation = BuildingVariation.NONE;
            try {
                variation = VillageVariety.variation(draws().get(index), template(p), assets.catalog().swaps(), VillageBuilder::blockExists, heights.biome, heights.place,
                        VillageBuilder::droplistExists);
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("%s: variation of %s not drawn", logName(e), p.prefab());
                WorldgenApi.telemetry().error("worldgen", ex, null, "village.variation");
            }
            long started = System.nanoTime();
            BuildingTemplate t = template(p);
            // a central piece is round: its prefab ground outside the paving disc is left to the plot ground
            variation = variation.skipping(t.pavingSkipped());
            Vector3i last = t.top() == null || t.top().y < t.anchor().y ? null : new Vector3i(t.top());
            BuildingPaste job = WorldgenApi.beginPaste(world, p.prefab(), origin, p.rotation(), variation, last);
            if (LOGGER.at(Level.FINE).isEnabled() && job != null) {
                LOGGER.at(Level.FINE).log("%s: paste of %s prepared in %d us, %d cells", logName(e), p.prefab(), (System.nanoTime() - started) / 1000, job.total());
            }
            return job;
        }

        /**
         * Paints the pad and the apron around a pasted building (see PadRepair and Apron), over as many ticks as needed: each plan reads what
         * is left of the budget at most and is planned again at the next tick over the blocks already read, and the writes go within the
         * budget. Nothing here stops the build: a plan that fails is dropped with a warning.
         */
        private final class Finish {
            private final VillagePlan.Placed p;
            private final int ground;
            private int stage;
            /** The plan of the pad, then of the apron, on the planning thread. */
            private PlanUnit<List<PathPainter.BlockWrite>> planning;
            private Set<Long> bare;
            private boolean central;
            private Set<Long> blocked;
            private List<String> apronBlocks = List.of();
            private long apronSeed;
            private List<PathPainter.BlockWrite> writes = List.of();
            private int cursor;

            /** The apron materials of the biome that exist in the game, empty when the catalog has no apron style. */
            private List<String> apronBlocks() {
                VillageCatalog.PathStyle style = assets.catalog().stylesFor(heights.biome).get(Apron.STYLE);
                List<String> blocks = new ArrayList<>();
                if (style != null) {
                    for (String id : style.ground()) {
                        if (blockExists(id)) {
                            blocks.add(id);
                        }
                    }
                }
                return blocks;
            }

            Finish(VillagePlan.Placed p, int ground) {
                this.p = p;
                this.ground = ground;
            }

            /** True when the pad and the apron are written. */
            boolean step(int[] budget) {
                try {
                    while (room(budget)) {
                        switch (stage) {
                            case 0 -> {
                                // the columns of the box that the prefab leaves bare get their pad surface first, then the apron covers them like the ground around
                                BuildingTemplate t = template(p);
                                bare = t.bareColumns(p.rotation(), p.originX(), p.originZ());
                                Set<Long> disc = t.pavingColumns(p.rotation(), p.originX(), p.originZ());
                                if (disc != null) {
                                    // a central piece: only the bare columns of its paving disc are paved, the corners of the box are plot ground
                                    // and square, and it has no apron (the square meets its paving)
                                    bare.retainAll(disc);
                                    central = true;
                                }
                                apronBlocks = apronBlocks();
                                apronSeed = e.seed ^ (p.originX() * 73856093L) ^ (p.originZ() * 19349663L);
                                stage = 1;
                            }
                            case 1 -> {
                                if (planning == null) {
                                    Set<Long> bareColumns = bare;
                                    List<String> blocks = apronBlocks;
                                    long seed = apronSeed;
                                    planning = planUnit(PlanUnit.Ahead.COLUMN, v -> PadRepair.plan(p, bareColumns, ground, v, blocks, seed))
                                            .columns(new int[] {p.minX() - 1, p.maxX() + 1, p.minZ() - 1, p.maxZ() + 1});
                                }
                                if (!stepUnit(planning, budget, "pad of " + p.prefab())) {
                                    return false;
                                }
                                writes = planning.failed() ? List.of() : planning.result();
                                planning = null;
                                cursor = 0;
                                stage = 2;
                            }
                            case 2 -> {
                                cursor = apply(writes, cursor, budget, false);
                                if (cursor >= writes.size()) {
                                    stage = 3;
                                }
                            }
                            case 3 -> {
                                if (apronBlocks.isEmpty() || central) {
                                    stage = 5;
                                    break;
                                }
                                if (planning == null) {
                                    List<String> blocks = apronBlocks;
                                    if (blocked == null) {
                                        blocked = new HashSet<>(footprints());
                                        blocked.addAll(roadColumns(survey().roads(), false));
                                    }
                                    Set<Long> blockedColumns = blocked;
                                    Set<Long> bareColumns = bare;
                                    long seed = apronSeed;
                                    boolean station = isStation(p);
                                    int w = Apron.MAX_WIDTH + 1;
                                    planning = planUnit(PlanUnit.Ahead.COLUMN, v -> Apron.plan(p, ground, v, blockedColumns, blocks, seed, station, bareColumns))
                                            .columns(new int[] {p.minX() - w, p.maxX() + w, p.minZ() - w, p.maxZ() + w});
                                }
                                if (!stepUnit(planning, budget, "apron of " + p.prefab())) {
                                    return false;
                                }
                                writes = planning.failed() ? List.of() : planning.result();
                                planning = null;
                                cursor = 0;
                                stage = 4;
                            }
                            case 4 -> {
                                cursor = apply(writes, cursor, budget, false);
                                if (cursor >= writes.size()) {
                                    stage = 5;
                                }
                            }
                            default -> stage = 5;
                        }
                        if (stage == 5) {
                            return true;
                        }
                    }
                    return false;
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("%s: apron of %s not painted", logName(e), p.prefab());
                    WorldgenApi.telemetry().error("worldgen", ex, null, "village.apron");
                    stage = 5;
                    return true;
                }
            }

        }

        /** Turns the markers of a pasted building into air and records it. A station is registered at once. */
        private void record(VillagePlan.Placed p, Vector3i origin) {
            BuildingTemplate t = template(p);
            SectionReader reader = new SectionReader(world.getChunkStore());
            clearAnchors(reader, t, origin, p.rotation(), p.prefab(), false);
            List<Vector3i> points = new ArrayList<>();
            for (Vector3i npc : t.npcPoints()) {
                Vector3i at = world(origin, p.rotation(), npc);
                clearMarker(reader, at, NPC_BLOCK);
                points.add(at);
            }
            for (Vector3i cell : assets.roleCells(p.prefab())) {
                clearRoleMarkers(reader, world(origin, p.rotation(), cell));
            }
            GeneratedVillages.Built built = new GeneratedVillages.Built(p.type(), p.prefab(), origin.x, origin.y, origin.z, p.rotation(),
                    isStation(p) ? List.of() : points);
            GeneratedVillages.get().addBuilt(e, built);
            if (isStation(p)) {
                registerStation(built);
            }
        }

        private Vector3i world(Vector3i origin, Rotation rotation, Vector3i cell) {
            return rotation.rotateYaw(cell, new Vector3i()).add(origin);
        }

        /** Turns the role marker at a cell into air, whichever role it is. */
        private void clearRoleMarkers(SectionReader reader, Vector3i at) {
            BlockType t = WorldgenApi.world().typeAt(reader, at.x, at.y, at.z);
            if (t != null && PrefabAnchors.RESIDENT_BLOCKS.containsKey(t.getId())) {
                GenClear.erase(world, at.x, at.y, at.z);
            }
        }

        /**
         * Turns every anchor of a pasted building into air: the cell of the anchor, else the nearest anchor block found up to
         * ANCHOR_SEARCH cells above or below it in its column (a paste that stood a little higher or lower than the ground read). An
         * anchor found off its cell is logged with the block on its cell, once per building. {@code sweep} is the second pass when the
         * settlement is done: an anchor still standing then is logged too, the first pass having missed it. Never throws.
         */
        private void clearAnchors(SectionReader reader, BuildingTemplate t, Vector3i origin, Rotation rotation, String prefab, boolean sweep) {
            boolean logged = false;
            for (BuildingTemplate.Anchor a : t.anchors()) {
                try {
                    Vector3i at = world(origin, rotation, a.at());
                    if (clearMarker(reader, at, ANCHOR_BLOCK)) {
                        if (sweep && !logged) {
                            logged = true;
                            LOGGER.at(Level.WARNING).log("%s: anchor of %s still at (%d, %d, %d) when the settlement was done, cleared", logName(e), prefab,
                                    at.x, at.y, at.z);
                        }
                        continue;
                    }
                    if (sweep) {
                        // the first pass cleared it: nothing to look for
                        continue;
                    }
                    int found = Integer.MIN_VALUE;
                    for (int d = 1; d <= ANCHOR_SEARCH && found == Integer.MIN_VALUE; d++) {
                        if (clearMarker(reader, new Vector3i(at.x, at.y + d, at.z), ANCHOR_BLOCK)) {
                            found = d;
                        } else if (clearMarker(reader, new Vector3i(at.x, at.y - d, at.z), ANCHOR_BLOCK)) {
                            found = -d;
                        }
                    }
                    if (!logged && (found != Integer.MIN_VALUE || LOGGER.at(Level.FINE).isEnabled())) {
                        logged = true;
                        BlockType there = WorldgenApi.world().typeAt(reader, at.x, at.y, at.z);
                        LOGGER.at(found != Integer.MIN_VALUE ? Level.WARNING : Level.FINE).log(
                                "%s: anchor of %s not on its cell (%d, %d, %d), %s there, %s", logName(e), prefab, at.x, at.y, at.z,
                                there == null ? "nothing loaded" : there.getId(),
                                found == Integer.MIN_VALUE ? "none in its column" : "found " + found + " cells " + (found > 0 ? "above" : "below"));
                    }
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("%s: anchor of %s not cleared", logName(e), prefab);
                    WorldgenApi.telemetry().error("worldgen", ex, null, "village.anchor");
                }
            }
        }

        /** Turns the anchors of every recorded building into air once more, when the settlement is done: none is ever left standing. */
        private void sweepAnchors() {
            SectionReader reader = new SectionReader(world.getChunkStore());
            for (GeneratedVillages.Built b : e.buildings) {
                BuildingTemplate t = assets.templates().get(b.prefab());
                if (t != null) {
                    clearAnchors(reader, t, new Vector3i(b.x(), b.y(), b.z()), b.rotation(), b.prefab(), true);
                }
            }
        }

        /** True when the cell held the marker and is now air. */
        private boolean clearMarker(SectionReader reader, Vector3i at, String blockId) {
            BlockType t = WorldgenApi.world().typeAt(reader, at.x, at.y, at.z);
            if (t != null && blockId.equals(t.getId())) {
                return GenClear.erase(world, at.x, at.y, at.z);
            }
            return false;
        }

        /** Names the village or hamlet once, from the seed, the zone and the names already taken in this world. */
        private void ensureName() {
            if (e.name != null) {
                return;
            }
            int[] s = e.sites.get(e.active);
            List<String> taken = new ArrayList<>(WorldgenApi.stations().names(world.getName()));
            for (GeneratedVillages.Entry other : GeneratedVillages.get().entries(world.getName())) {
                if (other != e && other.name != null) {
                    taken.add(other.name);
                }
            }
            String name = StationNames.generate(world.getWorldConfig().getSeed(), s[0], s[1], StationKinds.AIR, probe.zone(s[0], s[1]), taken);
            GeneratedVillages.get().setName(e, name);
        }

        /** Registers the pasted station in the network and in the registry of generated stations. Repeating it changes nothing. */
        private void registerStation(GeneratedVillages.Built b) {
            BuildingTemplate t = assets.templates().get(b.prefab());
            if (t == null || t.quay() == null || t.npcPoints().size() != 1) {
                throw new IllegalStateException("the station template has no quay or no single NPC point");
            }
            Vector3i npc = t.npcPoints().get(0);
            Vector3i quay = t.quay();
            Vector3i origin = new Vector3i(b.x(), b.y(), b.z());
            if (!WorldgenApi.stations().registerVillageStation(world, b.prefab(), origin, b.rotation(), e.name,
                    new int[] {npc.x, npc.y, npc.z}, new float[] {quay.x, quay.y, quay.z}, new int[] {quay.x, quay.y, quay.z},
                    WorldgenReconcile.villageCategory(e))) {
                throw new IllegalStateException("the station could not be registered at (" + origin.x + ", " + origin.y + ", " + origin.z + ")");
            }
            if (GeneratedStations.get().at(world.getName(), origin.x, origin.z) == null) {
                GeneratedStations.get().addBuiltVillageStation(world.getName(), origin.x, origin.z, b.rotation());
            }
        }

        // ---- REGISTER ----

        private final class Register implements Task {
            @Override
            public boolean work(int[] budget) {
                survey();
                if (e.kind != GeneratedVillages.Kind.CABIN) {
                    // a cabin stands alone in the forest, without a name of its own
                    ensureName();
                }
                if (GeneratedVillages.ownStation(e)) {
                    GeneratedVillages.Built station = null;
                    for (GeneratedVillages.Built b : e.buildings) {
                        if (STATION.equals(b.type())) {
                            station = b;
                        }
                    }
                    if (station == null) {
                        throw new IllegalStateException("the village has no station");
                    }
                    registerStation(station);
                }
                // an anchor the paste left (or wrote again) after its building was recorded goes now (never raises)
                sweepAnchors();
                GeneratedVillages.get().setState(e, GeneratedVillages.State.BUILT);
                GeneratedVillages.get().setStep(e, Step.DONE.ordinal());
                // the signs of the houses for sale are placed, and the others erased (never raises)
                if (!SaleSigns.apply(world, e)) {
                    // a cell not loaded yet: the signs follow when its chunk loads
                    SaleSigns.watch(world, java.util.List.of(e));
                }
                // the locked doors found open are closed once (never raises)
                if (!LodgingPass.apply(world, e)) {
                    LodgingPass.watch(world, java.util.List.of(e));
                }
                // its buildings are locked against players by Orbis Horizon (never raises)
                WorldgenApi.lockSettlements(world, SettlementLocks.single(e, VillageAssets.current()));
                // and its residents are declared (never raises)
                SettlementResidents.declare(world, e);
                // no hostile spawns around the settlement (never raises)
                SettlementSuppression.ensure(world, e);
                // and no hostile spawn marker of a game structure already there (never raises)
                SettlementMarkers.ensure(world, e);
                WorldgenApi.telemetry().count("worldgen." + builtCounter(e) + ".built");
                // tree pieces the cut left without support come down, and what they drop is removed (never raises)
                SettlementSettle.start(world, logName(e), plan.minX(), plan.minZ(), plan.maxX(), plan.maxZ(), createdNanos);
                return true;
            }
        }
    }
}
