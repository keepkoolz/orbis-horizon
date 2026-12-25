package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.ChunkColumn;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.events.ChunkPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.keepkoolz.orbishorizon.api.StationInfo;
import com.keepkoolz.orbishorizon.api.StationKinds;
import com.keepkoolz.orbishorizon.api.TerrainProbe;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.logging.Level;

/**
 * Stations generated with the world. Each newly generated chunk is marked, a temple portal in it is looked for, and the portal, the
 * sea cell and the land cell around its centre are planned on a dedicated thread. A planned station is built on the world thread once every
 * chunk of its footprint is new. Old terrain in its footprint moves a station to its next site and abandons it when none is left.
 */
final class GenerationListener {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String PORTAL_BLOCK = "Forgotten_Temple_Portal_Enter";
    private static final int SLOW_CELL_MS = 2000;
    private static final int FLUSH_PERIOD_S = 30;
    private static final int STOP_WAIT_S = 5;
    private static final int AHEAD_PERIOD_S = 10;
    /** Horizontal extent of the whole docked balloon (envelope included), prefab frame x and z -12..12. */
    private static final int[] BALLOON_BOX_MIN = {-12, 0, -12};
    private static final int[] BALLOON_BOX_MAX = {12, 0, 12};

    enum Decision { WAIT, BUILD, ABANDON }

    private static final Object LOCK = new Object();
    /** Tasks must be given to the planner with execute as a PlanTask (never submit, never a bare Runnable): its queue orders PlanTasks. */
    private static ExecutorService planner;
    private static ScheduledExecutorService flusher;
    private static volatile int portalId = Integer.MIN_VALUE;
    private static volatile boolean portalResolved;
    private static final Map<String, java.util.Optional<TerrainProbe>> PROBES = new ConcurrentHashMap<>();
    /** Entries whose build was already requested, so that several new chunks never queue it twice. */
    private static final Set<GeneratedStations.Entry> REQUESTED = ConcurrentHashMap.newKeySet();
    /** Cells queued ahead of the players and not planned yet (world name, cell x, cell z), so a busy planner is never given one twice. */
    private static final Set<String> AHEAD_QUEUED = ConcurrentHashMap.newKeySet();
    /** Cells already un-marked after a restoration this session, so a cell is planned again at most once (same key as AHEAD_QUEUED). */
    private static final Set<String> REPLANNED = ConcurrentHashMap.newKeySet();
    /** Villages and hamlets whose construction was already started, so that several new chunks never start it twice. */
    private static final Set<GeneratedVillages.Entry> VILLAGE_REQUESTED = ConcurrentHashMap.newKeySet();
    /** Villages whose layout is being planned again on the planner thread. */
    private static final Set<GeneratedVillages.Entry> VILLAGE_REPLANNING = ConcurrentHashMap.newKeySet();
    /** Half side, in blocks, of the square a village without layout in memory is assumed to cover (its radius plus a margin). */
    private static final int VILLAGE_REACH = VillageSites.VILLAGE_RADIUS + 32;

    private GenerationListener() {
    }

    /** Starts the planner thread and the periodic write of the new chunk maps. */
    static void start() {
        GeneratedStations.get().setExtraAir(w -> GeneratedVillages.get().positions(w, true));
        GeneratedVillages.stationResolver = GenerationListener::recomputeStation;
        PlanUnit.start();
        synchronized (LOCK) {
            if (planner == null) {
                planner = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new PriorityBlockingQueue<>(), r -> {
                    Thread t = new Thread(r, "OrbisHorizon-Worldgen");
                    t.setDaemon(true);
                    return t;
                });
            }
            if (flusher == null) {
                flusher = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "OrbisHorizon-Worldgen-Flush");
                    t.setDaemon(true);
                    return t;
                });
                flusher.scheduleAtFixedRate(GenerationListener::flush, FLUSH_PERIOD_S, FLUSH_PERIOD_S, TimeUnit.SECONDS);
                flusher.scheduleWithFixedDelay(GenerationListener::planAhead, AHEAD_PERIOD_S, AHEAD_PERIOD_S, TimeUnit.SECONDS);
            }
        }
    }

    /** Lets the planner finish its queue (5 s at most), stops the threads and writes the maps one last time. */
    static void stop() {
        LoneStationBuilder.clearRunning();
        PORTAL_RETRIED.clear();
        PORTAL_HELD.clear();
        TEMPLE_LOGGED.clear();
        ExecutorService p;
        ScheduledExecutorService f;
        synchronized (LOCK) {
            p = planner;
            f = flusher;
            planner = null;
            flusher = null;
        }
        if (f != null) {
            f.shutdownNow();
        }
        if (p != null) {
            p.shutdown();
            try {
                if (!p.awaitTermination(STOP_WAIT_S, TimeUnit.SECONDS)) {
                    int dropped = p.shutdownNow().size();
                    LOGGER.at(Level.WARNING).log("Generated station: shutdown before planning finished, %d task(s) dropped", dropped);
                }
            } catch (InterruptedException e) {
                int dropped = p.shutdownNow().size();
                Thread.currentThread().interrupt();
                LOGGER.at(Level.WARNING).log("Generated station: shutdown interrupted, %d task(s) dropped", dropped);
            }
        }
        // after the planner drained: no build starts a round any more
        PlanUnit.stop();
        PROBES.clear();
        REQUESTED.clear();
        VILLAGE_REQUESTED.clear();
        PortalReserve.clear();
        VILLAGE_REPLANNING.clear();
        AHEAD_QUEUED.clear();
        REPLANNED.clear();
        flush();
        JsonFiles.drainBeforeStop("extension stop");
    }

    private static void flush() {
        try {
            NewChunks.flushAll();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: cannot write the new chunks");
            WorldgenApi.telemetry().error("worldgen", e, null, "flush");
        }
    }

    /**
     * Chunks {cx, cz} that the station of an entry covers: its placement volume and the docked balloon (balloon station) or the
     * berth of the boat (boat station). Horizontal only, negative coordinates included.
     */
    static List<long[]> footprintChunks(GeneratedStations.Entry e) {
        WorldStationPlanner.Site site = GeneratedStations.get().activeSite(e);
        return chunksOf(footprintBox(e.kind, LoneStation.shapeOf(e, site.x(), site.z()), site.x(), site.z(), site.rotation()));
    }

    /** Same as {@link #footprintChunks(GeneratedStations.Entry)} for a station of a kind at a given site. */
    static List<long[]> footprintChunks(String kind, int x, int z, Rotation rotation) {
        return chunksOf(footprintBox(kind, x, z, rotation));
    }

    private static List<long[]> chunksOf(int[] box) {
        List<long[]> out = new ArrayList<>();
        for (int cx = ChunkUtil.chunkCoordinate(box[0]); cx <= ChunkUtil.chunkCoordinate(box[2]); cx++) {
            for (int cz = ChunkUtil.chunkCoordinate(box[1]); cz <= ChunkUtil.chunkCoordinate(box[3]); cz++) {
                out.add(new long[]{cx, cz});
            }
        }
        return out;
    }

    /** The horizontal box {minX, minZ, maxX, maxZ} that the station of a kind at a site covers (see {@link #footprintChunks}). */
    static int[] footprintBox(String kind, int x, int z, Rotation rotation) {
        return footprintBox(kind, StationKinds.BOAT.equals(kind) ? null : LoneStation.shape(x, z), x, z, rotation);
    }

    /** Same with the shape a balloon station has (null for a sea station): a station keeps the box of the prefab it is built with. */
    static int[] footprintBox(String kind, LoneStation.Shape lone, int x, int z, Rotation rotation) {
        boolean boat = StationKinds.BOAT.equals(kind);
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        Vector3i origin = new Vector3i(x, 0, z);
        String placed = boat ? StationKinds.BOAT : StationKinds.AIR;
        if (lone != null && lone.village()) {
            // the village station: its structure and the square the balloon flies in, around its quay
            extend(box, lone.min(), lone.max(), origin, rotation);
            return box;
        }
        extend(box, WorldgenApi.kinds().placeMin(placed), WorldgenApi.kinds().placeMax(placed), origin, rotation);
        if (boat) {
            int[] b = WorldgenApi.kinds().boatBerthOrigin();
            Vector3i berth = rotation.rotateYaw(new Vector3i(b[0], 0, b[2]), new Vector3i()).add(origin);
            extend(box, WorldgenApi.kinds().placeMin(StationKinds.SHUTTLE), WorldgenApi.kinds().placeMax(StationKinds.SHUTTLE), berth,
                    rotation.add(StationKinds.BOAT_BERTH_ROTATION));
            // The dome cleared around the station: its bounding square, in the prefab frame.
            int[] dome = BoatSiteGround.domeSquare();
            extend(box, new int[] {dome[0], 0, dome[1]}, new int[] {dome[2], 0, dome[3]}, origin, rotation);
        } else {
            Vector3i dock = WorldgenApi.kinds().dockOrigin(origin, rotation);
            extend(box, BALLOON_BOX_MIN, BALLOON_BOX_MAX, dock, rotation);
        }
        return box;
    }

    /** Grows box {minX, minZ, maxX, maxZ} with the prefab-frame volume min..max rotated and moved to at. */
    private static void extend(int[] box, int[] min, int[] max, Vector3i at, Rotation rotation) {
        for (int[] corner : new int[][] {{min[0], min[2]}, {max[0], min[2]}, {min[0], max[2]}, {max[0], max[2]}}) {
            Vector3i p = rotation.rotateYaw(new Vector3i(corner[0], 0, corner[1]), new Vector3i()).add(at);
            box[0] = Math.min(box[0], p.x);
            box[1] = Math.min(box[1], p.z);
            box[2] = Math.max(box[2], p.x);
            box[3] = Math.max(box[3], p.z);
        }
    }

    /**
     * Setting off: ABANDON when a chunk is loaded without being new, BUILD when all are new, else WAIT.
     * Setting on (oldTerrain): never ABANDON, BUILD when every chunk is new or loaded, else WAIT.
     */
    static Decision decide(List<long[]> chunks, Predicate<long[]> isNew, Predicate<long[]> loadedOld, boolean oldTerrain) {
        boolean ready = true;
        for (long[] c : chunks) {
            if (loadedOld.test(c)) {
                if (!oldTerrain) {
                    return Decision.ABANDON;
                }
                continue;
            }
            if (!isNew.test(c)) {
                ready = false;
            }
        }
        return ready ? Decision.BUILD : Decision.WAIT;
    }

    /** The entries among those given whose footprint contains the chunk. */
    static List<GeneratedStations.Entry> touching(List<GeneratedStations.Entry> entries, int cx, int cz) {
        List<GeneratedStations.Entry> out = new ArrayList<>();
        for (GeneratedStations.Entry e : entries) {
            if (touches(e, cx, cz)) {
                out.add(e);
            }
        }
        return out;
    }

    private static boolean touches(GeneratedStations.Entry e, int cx, int cz) {
        for (long[] c : footprintChunks(e)) {
            if (c[0] == cx && c[1] == cz) {
                return true;
            }
        }
        return false;
    }

    /** Chunk event, off the world thread, before the chunk is in the store. Reads the event's holder only. */
    static void onChunk(ChunkPreLoadProcessEvent ev) {
        try {
            // the signs of the houses of a built settlement wait for the chunks of their cells, whatever the setting
            SaleSigns.onChunk(ev.getWorld(), ev.getChunk().getX(), ev.getChunk().getZ());
            LodgingPass.onChunk(ev.getWorld(), ev.getChunk().getX(), ev.getChunk().getZ());
            World world = ev.getWorld();
            if (!WorldgenSettings.generatesIn(world.getName())) {
                return;
            }
            TerrainProbe probe = probeOf(world);
            if (probe == null) {
                return;
            }
            String name = world.getName();
            int cx = ev.getChunk().getX(), cz = ev.getChunk().getZ();
            if (!ev.isNewlyGenerated()) {
                boolean old = !newChunksOf(world).isNew(cx, cz);
                if (old && WorldgenSettings.oldTerrain()) {
                    onExploredChunk(world, probe, name, cx, cz, ev.getHolder());
                } else if (old) {
                    abandonOnOldChunk(world, name, cx, cz);
                } else {
                    // a new chunk reloaded: a station that was waiting for it (or lost at shutdown) is decided again.
                    List<GeneratedStations.Entry> again = touching(GeneratedStations.get().pending(name), cx, cz);
                    if (!again.isEmpty()) {
                        world.execute(() -> decideAll(world, again));
                    }
                    decideVillagesAt(world, name, cx, cz);
                }
                return;
            }
            if (newChunksOf(world).isNew(cx, cz)) {
                onRegenerated(world, name, cx, cz);
            }
            newChunksOf(world).mark(cx, cz);
            // stations already waiting on this chunk are decided now, without waiting for the cell planning below
            List<GeneratedStations.Entry> waiting = touching(GeneratedStations.get().pending(name), cx, cz);
            if (!waiting.isEmpty()) {
                world.execute(() -> decideAll(world, waiting));
            }
            decideVillagesAt(world, name, cx, cz);
            int[] portal = findPortal(ev.getHolder(), cx, cz);
            ExecutorService ex;
            synchronized (LOCK) {
                ex = planner;
            }
            if (ex == null) {
                return;
            }
            ex.execute(new PlanTask(PlanTask.CHUNK, () -> {
                try {
                    plan(world, probe, cx, cz, portal);
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Generated station: planning interrupted around chunk (%d, %d)", cx, cz);
                    WorldgenApi.telemetry().error("worldgen", e, null, "plan");
                }
            }));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: new chunk not handled");
            WorldgenApi.telemetry().error("worldgen", e, null, "chunk");
        }
    }

    /**
     * Event thread, setting on: a chunk loaded from disk that is not new. The pending entries touching it are decided again on the
     * world thread and the chunk is searched for a temple portal, which is planned on the planner thread. The sea and land cells
     * are planned by the new-chunk path and by planAhead, whatever the terrain.
     */
    private static void onExploredChunk(World world, TerrainProbe probe, String name, int cx, int cz, Holder<ChunkStore> holder) {
        List<GeneratedStations.Entry> again = touching(GeneratedStations.get().pending(name), cx, cz);
        if (!again.isEmpty()) {
            world.execute(() -> decideAll(world, again));
        }
        decideVillagesAt(world, name, cx, cz);
        int[] portal = findPortal(holder, cx, cz);
        if (portal == null) {
            return;
        }
        ExecutorService ex;
        synchronized (LOCK) {
            ex = planner;
        }
        if (ex == null) {
            return;
        }
        ex.execute(new PlanTask(PlanTask.CHUNK, () -> {
            try {
                Set<GeneratedStations.Entry> touched = new LinkedHashSet<>();
                decideVillagesLater(world, planPortalSite(world, probe, portal, touched));
                // the settlements that waited for the portal are decided now
                decideVillagesLater(world, plannedVillages(name));
                if (!touched.isEmpty()) {
                    List<GeneratedStations.Entry> list = new ArrayList<>(touched);
                    world.execute(() -> decideAll(world, list));
                }
            } catch (RuntimeException | LinkageError e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Generated station: portal of chunk (%d, %d) not planned", cx, cz);
                WorldgenApi.telemetry().error("worldgen", e, null, "plan");
            }
        }));
    }

    /**
     * A chunk generated again although the map already holds it as new: the world was restored from a backup that does not contain
     * the mod's files. Entries from before this session whose footprint contains the chunk are forgotten, and so are the built ones
     * (which also leave the network). The sea cell and the land cell are un-marked the first time only, and the portals inside the chunk are forgotten:
     * both are planned again by the normal flow that follows. Event thread: registry only, the network is handled on the world thread.
     */
    private static void onRegenerated(World world, String name, int cx, int cz) {
        try {
            GeneratedStations reg = GeneratedStations.get();
            List<GeneratedStations.Entry> forgotten = forgettable(touching(reg.entries(name), cx, cz));
            List<GeneratedStations.Entry> built = new ArrayList<>();
            for (GeneratedStations.Entry e : forgotten) {
                if (e.state == GeneratedStations.State.BUILT) {
                    built.add(e);
                }
                REQUESTED.remove(e);
                reg.forget(e);
            }
            forgetVillages(world, name, cx, cz, built);
            if (!built.isEmpty()) {
                world.execute(() -> removeBuilt(world, built));
            }
            int cellX = WorldStationPlanner.cellOf(cx * 32 + 16);
            int cellZ = WorldStationPlanner.cellOf(cz * 32 + 16);
            boolean unmarkedSea = unmarkOnce(REPLANNED, reg, name, cellX, cellZ);
            boolean unmarkedLand = unmarkLandOnce(REPLANNED, reg, name, WorldStationPlanner.landCellOf(cx * 32 + 16),
                    WorldStationPlanner.landCellOf(cz * 32 + 16));
            boolean unmarked = unmarkedSea || unmarkedLand;
            reg.forgetPortals(name, cx * 32, cz * 32, cx * 32 + 31, cz * 32 + 31);
            if (!forgotten.isEmpty() || unmarked) {
                LOGGER.at(Level.WARNING).log("Generated station: chunk (%d, %d) regenerated, save restored: %d station(s) forgotten, cell %s",
                        cx, cz, forgotten.size(), unmarked ? "to replan" : "already replanned");
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: restore not handled at chunk (%d, %d)", cx, cz);
            WorldgenApi.telemetry().error("worldgen", e, null, "rollback");
        }
    }

    /**
     * Event thread: forgets the BUILT villages and hamlets whose area contains the chunk, with the village stations inside their area
     * (added to built, so that the caller removes them from the network).
     */
    private static void forgetVillages(World liveWorld, String world, int cx, int cz, List<GeneratedStations.Entry> built) {
        GeneratedVillages vreg = GeneratedVillages.get();
        GeneratedStations reg = GeneratedStations.get();
        for (GeneratedVillages.Entry v : vreg.entries(world)) {
            if (!staleVillage(v.state, v.thisSession) || !villageTouches(v, cx, cz)) {
                continue;
            }
            VILLAGE_REQUESTED.remove(v);
            SaleSigns.forget(v);
            LodgingPass.forget(v);
            if (SettlementLocks.lockable(v)) {
                WorldgenApi.forgetSettlement(world, SettlementLocks.id(v));
                WorldgenApi.forgetResidents(liveWorld, SettlementLocks.id(v));
            }
            vreg.forget(v);
            if (v.portal != null) {
                // the portal is seen again by the next chunk that holds it, and gets its village or station again
                reg.forgetPortals(world, v.portal[0], v.portal[1], v.portal[0], v.portal[1]);
            }
            int[] at = v.sites.get(v.active);
            LOGGER.at(Level.WARNING).log("%s at (%d, %d) forgotten: chunk (%d, %d) regenerated, save restored", villageLogName(v), at[0], at[1], cx, cz);
            for (GeneratedStations.Entry s : reg.entries(world)) {
                if (s.village && s.state == GeneratedStations.State.BUILT && !built.contains(s) && villageContains(v, s.x, s.z)) {
                    REQUESTED.remove(s);
                    reg.forget(s);
                    built.add(s);
                }
            }
        }
    }

    /**
     * True for a village entry a regenerated chunk makes false: a BUILT one, and a PLANNED or ABANDONED one from an earlier session
     * (an abandoned one would otherwise be revived next to the village the cell plans again). A REMOVED one stays.
     */
    static boolean staleVillage(GeneratedVillages.State state, boolean thisSession) {
        return state == GeneratedVillages.State.BUILT
                || (state == GeneratedVillages.State.PLANNED || state == GeneratedVillages.State.ABANDONED) && !thisSession;
    }

    /** True when the chunk is inside the area of the village (its layout, or a square around its site when the layout is not in memory). */
    static boolean villageTouches(GeneratedVillages.Entry v, int cx, int cz) {
        VillagePlan plan = v.plan;
        if (plan != null) {
            return cx >= (plan.minX() >> 5) && cx <= (plan.maxX() >> 5) && cz >= (plan.minZ() >> 5) && cz <= (plan.maxZ() >> 5);
        }
        int[] s = v.sites.get(v.active);
        return cx >= ((s[0] - VILLAGE_REACH) >> 5) && cx <= ((s[0] + VILLAGE_REACH) >> 5)
                && cz >= ((s[1] - VILLAGE_REACH) >> 5) && cz <= ((s[1] + VILLAGE_REACH) >> 5);
    }

    private static boolean villageContains(GeneratedVillages.Entry v, int x, int z) {
        VillagePlan plan = v.plan;
        if (plan != null) {
            return x >= plan.minX() && x <= plan.maxX() && z >= plan.minZ() && z <= plan.maxZ();
        }
        int[] s = v.sites.get(v.active);
        return Math.abs(x - s[0]) <= VILLAGE_REACH && Math.abs(z - s[1]) <= VILLAGE_REACH;
    }

    /**
     * Un-marks a planned cell after a restoration, the first time only in the session (replanned holds the cells already handled).
     * True when the cell was un-marked and will be planned again.
     */
    static boolean unmarkOnce(Set<String> replanned, GeneratedStations reg, String world, int cellX, int cellZ) {
        return replanned.add(cellKey(world, cellX, cellZ)) && reg.unmarkCell(world, cellX, cellZ);
    }

    /** Same as {@link #unmarkOnce} for a land cell. */
    static boolean unmarkLandOnce(Set<String> replanned, GeneratedStations reg, String world, int cellX, int cellZ) {
        return replanned.add(aheadLandKey(world, cellX, cellZ)) && reg.unmarkLandCell(world, cellX, cellZ);
    }

    /** World thread: removes the network stations of forgotten built entries, without touching any block. */
    private static void removeBuilt(World world, List<GeneratedStations.Entry> built) {
        for (GeneratedStations.Entry e : built) {
            try {
                StationInfo s = WorldgenApi.stations().removeAt(world, e.x, e.z);
                if (s == null) {
                    continue;
                }
                LOGGER.at(Level.WARNING).log("Station '%s' removed from the network: its terrain was regenerated", s.name());
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("%s: cannot remove from the network at (%d, %d)", logName(e.kind), e.x, e.z);
                WorldgenApi.telemetry().error("worldgen", ex, e.kind, "rollback");
            }
        }
    }

    /** World start: every station still planned is decided again (a shutdown may have dropped its build). */
    static void onWorldStart(World world) {
        lockBuiltSettlements(world);
        watchSaleSigns(world);
        watchLodging(world);
        WorldgenApi.setPilotHiringInTaverns(WorldgenSettings.villages());
        SettlementResidents.declareBuilt(world);
        try {
            if (!WorldgenSettings.generatesIn(world.getName())) {
                return;
            }
            if (probeOf(world) == null) {
                return;
            }
            List<GeneratedStations.Entry> pending = GeneratedStations.get().pending(world.getName());
            if (!pending.isEmpty()) {
                world.execute(() -> decideAll(world, pending));
            }
            for (GeneratedVillages.Entry v : GeneratedVillages.get().entries(world.getName())) {
                if (v.state == GeneratedVillages.State.PLANNED || v.state == GeneratedVillages.State.BUILT) {
                    GeneratedVillages.get().resolveStation(v);
                }
            }
            List<GeneratedVillages.Entry> villages = plannedVillages(world.getName());
            if (!villages.isEmpty()) {
                decideVillagesLater(world, villages);
            }
            // the settlements built earlier get their hostile spawn suppression once (see SettlementSuppression)
            List<GeneratedVillages.Entry> built = new java.util.ArrayList<>();
            for (GeneratedVillages.Entry v : GeneratedVillages.get().entries(world.getName())) {
                if (v.state == GeneratedVillages.State.BUILT) {
                    built.add(v);
                }
            }
            if (!built.isEmpty()) {
                world.execute(() -> {
                    built.forEach(v -> SettlementSuppression.ensure(world, v));
                    SettlementMarkers.ensureAll(world, built);
                });
            }
            if (WorldgenSettings.oldTerrain()) {
                world.execute(() -> reviveWorld(world));
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: cannot resume the pending stations for %s", world.getName());
            WorldgenApi.telemetry().error("worldgen", e, null, "resume");
        }
    }

    /**
     * World start: the settlements whose buildings stand are locked by Orbis Horizon (a world built before the lock gets it here, an
     * unchanged settlement costs nothing), whatever the setting of the generation. Skipped when the registry belongs to another world of
     * the same name. Never throws.
     */
    static void lockBuiltSettlements(World world) {
        try {
            if (!GeneratedStations.get().sameWorld(world.getName(), world.getWorldConfig().getUuid())) {
                return;
            }
            WorldgenApi.lockSettlements(world, SettlementLocks.lockable(GeneratedVillages.get().entries(world.getName())));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Settlement locks of %s not checked", world.getName());
            WorldgenApi.telemetry().error("worldgen", e, null, "village.lock");
        }
    }

    /** World start: the built settlements whose sale signs are not done wait for the chunks of their houses. Never throws. */
    static void watchSaleSigns(World world) {
        try {
            if (!GeneratedStations.get().sameWorld(world.getName(), world.getWorldConfig().getUuid())) {
                return;
            }
            SaleSigns.watch(world, GeneratedVillages.get().entries(world.getName()));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Sale signs of %s not watched", world.getName());
            WorldgenApi.telemetry().error("worldgen", e, null, "village.sale-signs");
        }
    }

    /** World start: the built settlements whose locked doors are not handled wait for the chunks of their doors. Never throws. */
    static void watchLodging(World world) {
        try {
            if (!GeneratedStations.get().sameWorld(world.getName(), world.getWorldConfig().getUuid())) {
                return;
            }
            LodgingPass.watch(world, GeneratedVillages.get().entries(world.getName()));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Lodging of %s not watched", world.getName());
            WorldgenApi.telemetry().error("worldgen", e, null, "village.lodging");
        }
    }

    /** The station building of an entry, planned again with its own draw on its active site; null without probe or catalog. */
    static int[] recomputeStation(GeneratedVillages.Entry e) {
        java.util.Optional<TerrainProbe> known = PROBES.get(e.world);
        VillageAssets.Loaded assets = VillageAssets.current();
        if (known == null || known.isEmpty() || !assets.usable()) {
            return null;
        }
        if (e.kind == GeneratedVillages.Kind.CABIN) {
            return null;
        }
        int[] s = e.sites.get(e.active);
        VillagePlan plan = VillagePlanner.plan(e.seed, e.cellX, e.cellZ, s[0], s[1], GeneratedVillages.plansVillage(e), true,
                known.get().zone(s[0], s[1]), assets.catalog(), assets.templates());
        return VillagePlanning.stationOf(plan);
    }

    /** World stop: the probe remembered for the world is dropped. */
    static void onWorldStop(World world) {
        try {
            PROBES.remove(world.getName());
            SettlementMarkers.drop(world.getName());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: probe of a stopped world not dropped");
        }
        // the registry changes of the world are on disk before it goes
        JsonFiles.drainBeforeStop("world stop");
    }

    /** The map of new chunks of a world. */
    static NewChunks newChunksOf(World world) {
        return NewChunks.forWorld(world.getName(), world.getWorldConfig().getUuid());
    }

    /** The probe of a world, null for a world the feature does not run in (instance, other generator). */
    private static TerrainProbe probeOf(World world) {
        java.util.Optional<TerrainProbe> known = PROBES.get(world.getName());
        if (known != null) {
            return known.orElse(null);
        }
        if (WorldgenApi.terrain().generatorLoading(world)) {
            // The generator loads asynchronously after the world starts: nothing is remembered until it is there.
            return null;
        }
        return PROBES.computeIfAbsent(world.getName(), k -> {
            TerrainProbe probe = WorldgenApi.terrain().probeOf(world);
            if (probe != null) {
                // First use of the world in this session: its files must belong to this very world.
                if (GeneratedStations.get().adoptWorld(world.getName(), world.getWorldConfig().getUuid())) {
                    GeneratedVillages.get().forgetWorld(world.getName());
                }
                NewChunks.forWorld(world.getName(), world.getWorldConfig().getUuid());
            }
            return java.util.Optional.ofNullable(probe);
        }).orElse(null);
    }

    /**
     * An old chunk reloaded under the active site of planned stations. Event thread: only finds the entries, which are handled on the
     * world thread (see {@link #onOldTerrain}), where every change of site happens.
     */
    private static void abandonOnOldChunk(World world, String name, int cx, int cz) {
        List<GeneratedStations.Entry> touched = touching(GeneratedStations.get().pending(name), cx, cz);
        if (!touched.isEmpty()) {
            world.execute(() -> onOldTerrain(world, touched, cx, cz));
        }
        decideVillagesAt(world, name, cx, cz);
    }

    /**
     * World thread: each entry still PLANNED whose active site still covers the old chunk. An entry whose build is not requested
     * moves to its next site and is decided again; the others, and an entry without a next site, are abandoned.
     */
    private static void onOldTerrain(World world, List<GeneratedStations.Entry> entries, int cx, int cz) {
        GeneratedStations reg = GeneratedStations.get();
        String name = world.getName();
        for (GeneratedStations.Entry e : entries) {
            WorldStationPlanner.Site site = null;
            try {
                // once the ground work has begun the entry never moves site nor gives up: the build waits for the chunk
                if (e.state != GeneratedStations.State.PLANNED || e.ground != Integer.MIN_VALUE || !touches(e, cx, cz)) {
                    continue;
                }
                site = reg.activeSite(e);
                e.oldTerrainSeen = true;
                if (!REQUESTED.contains(e) && moveOffOldTerrain(reg, e, name)) {
                    decideAgain(world, e);
                } else {
                    abandon(e, "old terrain reloaded", GeneratedStations.Reason.OLD_TERRAIN);
                }
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("%s: old terrain not handled at (%d, %d)", logName(e.kind),
                        site == null ? e.x : site.x(), site == null ? e.z : site.z());
                WorldgenApi.telemetry().error("worldgen", ex, e.kind, "chunk");
            }
        }
    }

    /**
     * Old terrain under the active site of a planned entry: the entry moves to its next site that keeps its distance from the
     * other stations of its kind, and true is returned. False when its sites are used up (counted as worldgen.boat.exhausted or
     * worldgen.air.exhausted): the caller abandons the entry.
     */
    static boolean moveOffOldTerrain(GeneratedStations reg, GeneratedStations.Entry e, String world) {
        if (moveToNextSite(reg, e, otherSites(world, e), settlementsFor(e, world))) {
            return true;
        }
        WorldgenApi.telemetry().count(StationKinds.BOAT.equals(e.kind) ? "worldgen.boat.exhausted" : "worldgen.air.exhausted");
        return false;
    }

    private static void abandon(GeneratedStations.Entry e, String reason, GeneratedStations.Reason why) {
        try {
            GeneratedStations.get().abandon(e, why);
            WorldgenApi.telemetry().count("worldgen.station.abandoned");
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("%s: abandon not recorded", logName(e.kind));
            WorldgenApi.telemetry().error("worldgen", ex, e.kind, "abandon");
        }
    }

    /** First temple portal block of the chunk as {x, z} in block coordinates, or null. Skips empty sections. */
    private static int[] findPortal(Holder<ChunkStore> holder, int cx, int cz) {
        int id = portalId();
        if (id < 0 || holder == null) {
            return null;
        }
        @SuppressWarnings("deprecation")
        ChunkColumn col = holder.getComponent(ChunkColumn.getComponentType());
        Holder<ChunkStore>[] sections = col == null ? null : col.getSectionHolders();
        if (sections == null) {
            return null;
        }
        @SuppressWarnings("deprecation")
        int heightSections = ChunkUtil.HEIGHT_SECTIONS;
        for (int i = 0; i < Math.min(sections.length, heightSections); i++) {
            BlockSection bs = sections[i] == null ? null : sections[i].getComponent(BlockSection.getComponentType());
            if (bs == null || bs.isSolidAir() || !bs.contains(id)) {
                continue;
            }
            for (int y = 0; y < 32; y++) {
                for (int z = 0; z < 32; z++) {
                    for (int x = 0; x < 32; x++) {
                        if (bs.get(x, y, z) == id) {
                            return new int[]{cx * 32 + x, cz * 32 + z};
                        }
                    }
                }
            }
        }
        return null;
    }

    private static int portalId() {
        if (!portalResolved) {
            synchronized (LOCK) {
                if (!portalResolved) {
                    portalId = BlockType.getAssetMap().getIndex(PORTAL_BLOCK);
                    if (portalId < 0) {
                        LOGGER.at(Level.WARNING).log("Generated station: portal block %s not found, no station near portals", PORTAL_BLOCK);
                    }
                    portalResolved = true;
                }
            }
        }
        return portalId;
    }

    /** Planner thread: plans the portal and the sea cell of a new chunk, then decides on every station touching it. */
    private static void plan(World world, TerrainProbe probe, int cx, int cz, int[] portal) {
        String name = world.getName();
        GeneratedStations reg = GeneratedStations.get();
        Set<GeneratedStations.Entry> touched = new LinkedHashSet<>();
        List<GeneratedVillages.Entry> villages = new ArrayList<>(planPortalSite(world, probe, portal, touched));
        try {
            touched.addAll(planCell(world, probe, WorldStationPlanner.cellOf(cx * 32 + 16), WorldStationPlanner.cellOf(cz * 32 + 16)));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated sea station: cell around chunk (%d, %d) not planned", cx, cz);
            WorldgenApi.telemetry().error("worldgen", e, StationKinds.BOAT, "plan");
        }
        try {
            touched.addAll(planLandCell(world, probe, WorldStationPlanner.landCellOf(cx * 32 + 16), WorldStationPlanner.landCellOf(cz * 32 + 16),
                    villages));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated air station: land cell around chunk (%d, %d) not planned", cx, cz);
            WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "plan");
        }
        decideVillagesLater(world, villages);
        if (portal != null) {
            // the settlements that waited for the portal are decided now
            decideVillagesLater(world, plannedVillages(name));
        }
        try {
            touched.addAll(touching(reg.pending(name), cx, cz));
            if (!touched.isEmpty()) {
                List<GeneratedStations.Entry> list = new ArrayList<>(touched);
                world.execute(() -> decideAll(world, list));
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: cannot decide after chunk (%d, %d)", cx, cz);
            WorldgenApi.telemetry().error("worldgen", e, null, "decide");
        }
    }

    /**
     * Planner thread: plans what serves a temple portal unless one was seen nearby: a village with its own station around it, else a
     * lone station beside it. The station entry is added to touched, and the village entry, if any, is returned (empty otherwise).
     * Never throws.
     */
    private static List<GeneratedVillages.Entry> planPortalSite(World world, TerrainProbe probe, int[] portal, Set<GeneratedStations.Entry> touched) {
        if (portal == null) {
            return List.of();
        }
        String name = world.getName();
        GeneratedStations reg = GeneratedStations.get();
        // the settlements near the spawn temple keep waiting while the portal is searched, not only until it is seen
        PortalReserve.planningStarts(name);
        try {
            if (reg.markPortal(name, portal[0], portal[1])) {
                GeneratedVillages vreg = GeneratedVillages.get();
                List<int[]> air = existing(name, StationKinds.AIR, true);
                long seed = world.getWorldConfig().getSeed();
                // the portal has priority over the villages and hamlets of land cells that are planned and not started: they do not count
                List<GeneratedVillages.Entry> movable = new ArrayList<>();
                for (GeneratedVillages.Entry v : vreg.entries(name)) {
                    if (GeneratedVillages.displaceable(v)) {
                        movable.add(v);
                    }
                }
                // the cabins that cannot give way (started or built) keep the portal village away
                List<int[]> fixedCabins = without(vreg.cabins(name, null), movable, false);
                VillagePlanning.Outcome village = VillagePlanning.planPortal(seed, portal[0], portal[1], probe, VillageAssets.current(),
                        without(air, movable, true), without(vreg.positions(name, false), movable, false), WorldgenSettings.villages(),
                        knownOldChunks(world), existing(name, StationKinds.BOAT, false), fixedCabins);
                if (village != null) {
                    int[] at = village.sites().get(0);
                    int[] stationAt = VillagePlanning.stationOf(village.plan());
                    if (stationAt == null) {
                        stationAt = at;
                    }
                    int[] stationPos = stationAt;
                    GeneratedVillages.Entry v = vreg.add(name, WorldStationPlanner.landCellOf(portal[0]), WorldStationPlanner.landCellOf(portal[1]),
                            VillagePlanning.portalSeed(seed, portal[0], portal[1]), village.kind(), village.sites(), village.plan(),
                            VillageBuilder.gridOf(village.plan(), probe), null, portal, false, siteBiome(probe, at));
                    logAccepted(v);
                    WorldStationPlanner.PlannedSite site = new WorldStationPlanner.PlannedSite(StationKinds.AIR, stationPos[0], stationPos[1], Rotation.None, false);
                    world.execute(() -> {
                        displaceLandEntries(world, site);
                        displaceVillages(world, at, stationPos);
                    });
                    return List.of(v);
                }
                WorldStationPlanner.PlannedSite site = WorldStationPlanner.planPortal(portal[0], portal[1], probe, air,
                        vreg.settlements(name, true));
                if (site == null) {
                    // the station wins: the cabins in its way give way to it
                    site = WorldStationPlanner.planPortal(portal[0], portal[1], probe, air, vreg.settlements(name, false));
                }
                if (site != null) {
                    WorldStationPlanner.PlannedSite planned = site;
                    touched.add(reg.add(name, planned, GeneratedStations.Origin.PORTAL));
                    world.execute(() -> displaceLandEntries(world, planned));
                    dropCabinsNearLater(world, planned);
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated air station: portal at (%d, %d) not planned", portal[0], portal[1]);
            WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "plan");
        } finally {
            PortalReserve.planningEnds(name);
        }
        return List.of();
    }

    /**
     * The positions {x, z} without the active site of each entry given (one position each): with onlyOwnStation, only the entries that
     * build their own station count, as only they are in the positions of the stations.
     */
    static List<int[]> without(List<int[]> positions, List<GeneratedVillages.Entry> entries, boolean onlyOwnStation) {
        List<int[]> out = new ArrayList<>(positions);
        for (GeneratedVillages.Entry e : entries) {
            if (onlyOwnStation && !GeneratedVillages.ownStation(e)) {
                continue;
            }
            int[] s = onlyOwnStation ? GeneratedVillages.stationOf(e) : e.sites.get(e.active);
            if (s == null) {
                continue;
            }
            for (int i = 0; i < out.size(); i++) {
                if (out.get(i)[0] == s[0] && out.get(i)[1] == s[1]) {
                    out.remove(i);
                    break;
                }
            }
        }
        return out;
    }

    /**
     * The villages and hamlets a portal village takes the room of: displaceable (planned, not started, see
     * {@link GeneratedVillages#displaceable}) with the active site closer than SETTLEMENT_SPACING to the centre (px, pz) of the portal
     * village, or, for one that builds its own station, with its station building closer than BALLOON_SPACING to the station (sx, sz)
     * of the portal village.
     */
    static List<GeneratedVillages.Entry> villagesNear(List<GeneratedVillages.Entry> all, int px, int pz,
                                                      int sx, int sz) {
        long r2 = (long) VillageSites.SETTLEMENT_SPACING * VillageSites.SETTLEMENT_SPACING;
        long b2 = (long) WorldStationPlanner.BALLOON_SPACING * WorldStationPlanner.BALLOON_SPACING;
        List<GeneratedVillages.Entry> out = new ArrayList<>();
        long reach = (long) VillageSites.VILLAGE_RADIUS + VillagePlanner.SITE_EXTRA + CabinSites.CABIN_CLEARANCE + CabinSites.CABIN_HALF;
        for (GeneratedVillages.Entry e : all) {
            if (!GeneratedVillages.displaceable(e)) {
                continue;
            }
            int[] s = e.sites.get(e.active);
            long dx = s[0] - px, dz = s[1] - pz;
            if (e.kind == GeneratedVillages.Kind.CABIN) {
                // a cabin gives way when the portal village may come within CABIN_CLEARANCE of it (a Chebyshev gap, so a square)
                if (Math.max(Math.abs(dx), Math.abs(dz)) < reach) {
                    out.add(e);
                }
                continue;
            }
            boolean near = dx * dx + dz * dz < r2;
            if (!near && GeneratedVillages.ownStation(e)) {
                int[] st = GeneratedVillages.stationOf(e);
                if (st != null) {
                    long ex = st[0] - sx, ez = st[1] - sz;
                    near = ex * ex + ez * ez < b2;
                }
            }
            if (near) {
                out.add(e);
            }
        }
        return out;
    }

    /**
     * World thread: a village was planned for a portal at its site. The planned villages and hamlets of land cells not started and too
     * close to it move to their next site that keeps its spacing, or, with their sites used up, are forgotten and their cell is
     * planned again (another village, a hamlet or a lone station, with the portal village in place). Built and started ones stay.
     */
    private static void displaceVillages(World world, int[] at, int[] station) {
        GeneratedVillages vreg = GeneratedVillages.get();
        String name = world.getName();
        try {
            for (GeneratedVillages.Entry e : villagesNear(vreg.entries(name), at[0], at[1], station[0], station[1])) {
                if (!GeneratedVillages.displaceable(e)) {
                    continue;
                }
                if (moveVillage(vreg, e)) {
                    decideVillageAgain(world, e);
                } else if (e.kind == GeneratedVillages.Kind.CABIN) {
                    // a cabin shares its cell with a lone station or nothing: the cell is not planned again
                    abandonVillage(world, vreg, e, "too close to a portal village", GeneratedVillages.Reason.OTHER);
                } else {
                    LOGGER.at(Level.WARNING).log("%s at (%d, %d) forgotten: too close to a portal village, its cell is planned again", villageLogName(e),
                            e.sites.get(e.active)[0], e.sites.get(e.active)[1]);
                    VILLAGE_REQUESTED.remove(e);
                    vreg.forget(e);
                    GeneratedStations.get().unmarkLandCell(name, e.cellX, e.cellZ);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Generated village: villages near the portal village (%d, %d) not moved", at[0], at[1]);
            WorldgenApi.telemetry().error("worldgen", ex, StationKinds.AIR, "decide");
        }
    }

    /**
     * Any thread: a village planned for a temple portal that became a hamlet no longer has a station, so the portal gets its lone
     * station like a portal without a village site: planned on the planner thread beside the portal, keeping the clearance from the
     * hamlet (the entry counts as a settlement now), then decided on the world thread. Never throws.
     */
    static void planPortalStationLater(World world, GeneratedVillages.Entry v) {
        ExecutorService ex;
        synchronized (LOCK) {
            ex = planner;
        }
        if (ex == null || v.portal == null) {
            return;
        }
        try {
            ex.execute(new PlanTask(PlanTask.CHUNK, () -> {
                try {
                    TerrainProbe probe = probeOf(world);
                    if (probe == null) {
                        return;
                    }
                    String name = world.getName();
                    List<int[]> air = existing(name, StationKinds.AIR, true);
                    WorldStationPlanner.PlannedSite site = WorldStationPlanner.planPortal(v.portal[0], v.portal[1], probe, air,
                            GeneratedVillages.get().settlements(name, true));
                    if (site == null) {
                        // the station wins: the cabins in its way give way to it
                        site = WorldStationPlanner.planPortal(v.portal[0], v.portal[1], probe, air, GeneratedVillages.get().settlements(name, false));
                    }
                    if (site == null) {
                        LOGGER.at(Level.WARNING).log("Generated air station: portal at (%d, %d) has no station site left after its village became a hamlet",
                                v.portal[0], v.portal[1]);
                        return;
                    }
                    WorldStationPlanner.PlannedSite planned = site;
                    GeneratedStations.Entry entry = GeneratedStations.get().add(name, planned, GeneratedStations.Origin.PORTAL);
                    world.execute(() -> {
                        displaceLandEntries(world, planned);
                        decideAll(world, List.of(entry));
                    });
                    dropCabinsNearLater(world, planned);
                } catch (RuntimeException | LinkageError ex2) {
                    LOGGER.at(Level.WARNING).withCause(ex2).log("Generated air station: portal at (%d, %d) not planned", v.portal[0], v.portal[1]);
                    WorldgenApi.telemetry().error("worldgen", ex2, StationKinds.AIR, "plan");
                }
            }));
        } catch (RejectedExecutionException rejected) {
            // the planner is stopped
        }
    }

    /**
     * Planner thread: plans a sea cell unless it already is, and returns the entries it added to the registry (empty when the cell
     * was planned before). The caller decides on them. Throws what the planning throws.
     */
    private static List<GeneratedStations.Entry> planCell(World world, TerrainProbe probe, int cellX, int cellZ) {
        String name = world.getName();
        GeneratedStations reg = GeneratedStations.get();
        List<GeneratedStations.Entry> added = new ArrayList<>();
        if (reg.markCell(name, cellX, cellZ)) {
            long start = System.nanoTime();
            List<WorldStationPlanner.PlannedSite> sites = WorldStationPlanner.planSeaCell(world.getWorldConfig().getSeed(), cellX, cellZ,
                    probe, existing(name, StationKinds.BOAT, false));
            for (WorldStationPlanner.PlannedSite s : sites) {
                added.add(reg.add(name, s));
            }
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (ms > SLOW_CELL_MS) {
                LOGGER.at(Level.WARNING).log("Generated sea station: cell (%d, %d) took more than %d ms", cellX, cellZ, SLOW_CELL_MS);
            }
        }
        return added;
    }

    /**
     * Planner thread: plans a land cell unless it already is, and returns the entry it added to the registry (empty when the cell was
     * planned before, has no site or holds a village or hamlet). A village or hamlet is added to villages instead, and the caller
     * decides on both. Throws what the planning throws.
     */
    private static List<GeneratedStations.Entry> planLandCell(World world, TerrainProbe probe, int cellX, int cellZ,
                                                              List<GeneratedVillages.Entry> villages) {
        String name = world.getName();
        GeneratedStations reg = GeneratedStations.get();
        List<GeneratedStations.Entry> added = new ArrayList<>();
        if (reg.markLandCell(name, cellX, cellZ)) {
            long start = System.nanoTime();
            long seed = world.getWorldConfig().getSeed();
            GeneratedVillages vreg = GeneratedVillages.get();
            VillagePlanning.CabinContext cabins = new VillagePlanning.CabinContext(vreg.cabins(name, null), vreg.areas(name),
                    vreg.settlements(name, true), reg.allSites(name, StationKinds.AIR), vreg.hasCabin(name, cellX, cellZ));
            VillagePlanning.Outcome outcome = VillagePlanning.planCell(seed, cellX, cellZ, probe, VillageAssets.current(),
                    existing(name, StationKinds.AIR, false), vreg.positions(name, false), WorldgenSettings.villages(), knownOldChunks(world),
                    existing(name, StationKinds.BOAT, false), vreg.settlements(name, false), cabins, WorldgenSettings.villageChance());
            if (outcome.kind() != null) {
                int[] at = outcome.sites().get(0);
                GeneratedVillages.Entry v = vreg.add(name, cellX, cellZ, seed, outcome.kind(), outcome.sites(), outcome.plan(),
                        VillageBuilder.gridOf(outcome.plan(), probe), outcome.serving(), null, outcome.fallback(), siteBiome(probe, at));
                logAccepted(v);
                villages.add(v);
            } else {
                if (outcome.station() != null) {
                    added.add(reg.add(name, outcome.station(), GeneratedStations.Origin.LAND));
                    dropCabinsNearLater(world, outcome.station());
                }
                if (outcome.cabin() != null) {
                    VillagePlanning.Cabin c = outcome.cabin();
                    GeneratedVillages.Entry v = vreg.add(name, cellX, cellZ, seed, GeneratedVillages.Kind.CABIN, c.sites(), c.plan(),
                            VillageBuilder.gridOf(c.plan(), probe), null, null, false, siteBiome(probe, c.sites().get(0)));
                    logAccepted(v);
                    villages.add(v);
                }
            }
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (ms > SLOW_CELL_MS) {
                LOGGER.at(Level.WARNING).log("Generated air station: land cell (%d, %d) took more than %d ms", cellX, cellZ, SLOW_CELL_MS);
            }
        }
        return added;
    }

    /**
     * The chunks the planner knows to be old terrain: loaded in the store and not in the map of new chunks (the same knowledge as the
     * decision of a station). A chunk that is not loaded is unknown, and counts as not old. Any thread: the store keeps its chunks in a
     * concurrent map.
     */
    static VillagePlanning.ChunkKnowledge knownOldChunks(World world) {
        NewChunks news = newChunksOf(world);
        ChunkStore store = world.getChunkStore();
        return (cx, cz) -> {
            try {
                if (news.isNew(cx, cz)) {
                    return false;
                }
                var ref = store.getChunkReference(ChunkUtil.indexChunk(cx, cz));
                return ref != null && ref.isValid();
            } catch (RuntimeException ex) {
                return false;
            }
        };
    }

    /** The land cell of the point and its 8 neighbours as {cellX, cellZ}, the cell of the point first. */
    static List<int[]> landCellsAround(double x, double z) {
        return around(WorldStationPlanner.landCellOf((int) Math.floor(x)), WorldStationPlanner.landCellOf((int) Math.floor(z)));
    }

    /** The cell of the point and its 8 neighbours as {cellX, cellZ}, the cell of the point first. */
    static List<int[]> cellsAround(double x, double z) {
        return around(WorldStationPlanner.cellOf((int) Math.floor(x)), WorldStationPlanner.cellOf((int) Math.floor(z)));
    }

    private static List<int[]> around(int cx, int cz) {
        List<int[]> out = new ArrayList<>();
        out.add(new int[]{cx, cz});
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    out.add(new int[]{cx + dx, cz + dz});
                }
            }
        }
        return out;
    }

    /**
     * True when the cell is neither planned nor already queued, and then records it in queued. The caller queues it and removes the
     * key once its task has run.
     */
    static boolean claimAhead(Set<String> queued, GeneratedStations reg, String world, int cellX, int cellZ) {
        if (reg.cellMarked(world, cellX, cellZ)) {
            return false;
        }
        return queued.add(aheadKey(world, cellX, cellZ));
    }

    /** Same as {@link #claimAhead} for a land cell, under its own key. */
    static boolean claimAheadLand(Set<String> queued, GeneratedStations reg, String world, int cellX, int cellZ) {
        if (reg.landCellMarked(world, cellX, cellZ)) {
            return false;
        }
        return queued.add(aheadLandKey(world, cellX, cellZ));
    }

    /** Key of a land cell in the set of cells queued ahead. */
    static String aheadLandKey(String world, int cellX, int cellZ) {
        return "land:" + cellKey(world, cellX, cellZ);
    }

    /** Key of a cell in the set of cells queued ahead. */
    static String aheadKey(String world, int cellX, int cellZ) {
        return cellKey(world, cellX, cellZ);
    }

    private static String cellKey(String world, int cellX, int cellZ) {
        return world + ":" + cellX + ":" + cellZ;
    }

    /** The entries a regenerated chunk makes stale: the built ones and those loaded from disk. Entries created this session stay. */
    static List<GeneratedStations.Entry> forgettable(List<GeneratedStations.Entry> touching) {
        List<GeneratedStations.Entry> out = new ArrayList<>();
        for (GeneratedStations.Entry e : touching) {
            if (e.state == GeneratedStations.State.BUILT || !e.thisSession) {
                out.add(e);
            }
        }
        return out;
    }

    /** Every 10 s, off the world thread: queues at low priority the cells around each player that are not planned yet. Never throws. */
    static void planAhead() {
        try {
            if (!WorldgenSettings.enabled()) {
                return;
            }
            for (World world : Universe.get().getWorlds().values()) {
                try {
                    if (!WorldgenSettings.generatesIn(world.getName())) {
                        continue;
                    }
                    TerrainProbe probe = probeOf(world);
                    if (probe != null) {
                        world.execute(() -> queueAround(world, probe));
                    }
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Generated station: cannot plan ahead for %s", world.getName());
                    WorldgenApi.telemetry().error("worldgen", e, null, "ahead");
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: planning ahead interrupted");
            WorldgenApi.telemetry().error("worldgen", e, null, "ahead");
        }
    }

    /** World thread: reads the player positions and queues their cells on the planner. */
    private static void queueAround(World world, TerrainProbe probe) {
        try {
            ExecutorService ex;
            synchronized (LOCK) {
                ex = planner;
            }
            if (ex == null) {
                return;
            }
            Store<EntityStore> store = world.getEntityStore().getStore();
            String name = world.getName();
            GeneratedStations reg = GeneratedStations.get();
            for (PlayerRef pr : world.getPlayerRefs()) {
                if (!pr.isValid()) {
                    continue;
                }
                TransformComponent t = store.getComponent(pr.getReference(), TransformComponent.getComponentType());
                if (t == null) {
                    continue;
                }
                for (int[] cell : cellsAround(t.getPosition().x, t.getPosition().z)) {
                    if (claimAhead(AHEAD_QUEUED, reg, name, cell[0], cell[1])) {
                        try {
                            ex.execute(new PlanTask(PlanTask.AHEAD, () -> planAheadCell(world, probe, cell[0], cell[1])));
                        } catch (RejectedExecutionException rejected) {
                            // the planner was stopped meanwhile: nothing more to queue
                            AHEAD_QUEUED.remove(aheadKey(name, cell[0], cell[1]));
                            return;
                        }
                    }
                }
                for (int[] cell : landCellsAround(t.getPosition().x, t.getPosition().z)) {
                    if (claimAheadLand(AHEAD_QUEUED, reg, name, cell[0], cell[1])) {
                        try {
                            ex.execute(new PlanTask(PlanTask.AHEAD, () -> planAheadLandCell(world, probe, cell[0], cell[1])));
                        } catch (RejectedExecutionException rejected) {
                            AHEAD_QUEUED.remove(aheadLandKey(name, cell[0], cell[1]));
                            return;
                        }
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: cells ahead not queued for %s", world.getName());
            WorldgenApi.telemetry().error("worldgen", e, null, "ahead");
        }
    }

    /** Planner thread: plans a cell queued ahead and decides on the entries it created. */
    private static void planAheadCell(World world, TerrainProbe probe, int cellX, int cellZ) {
        try {
            List<GeneratedStations.Entry> added = planCell(world, probe, cellX, cellZ);
            if (!added.isEmpty()) {
                world.execute(() -> decideAll(world, added));
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated sea station: cell (%d, %d) not planned ahead", cellX, cellZ);
            WorldgenApi.telemetry().error("worldgen", e, StationKinds.BOAT, "ahead");
        } finally {
            AHEAD_QUEUED.remove(aheadKey(world.getName(), cellX, cellZ));
        }
    }

    /** Planner thread: plans a land cell queued ahead and decides on the entry it created. */
    private static void planAheadLandCell(World world, TerrainProbe probe, int cellX, int cellZ) {
        try {
            List<GeneratedVillages.Entry> villages = new ArrayList<>();
            List<GeneratedStations.Entry> added = planLandCell(world, probe, cellX, cellZ, villages);
            if (!added.isEmpty()) {
                world.execute(() -> decideAll(world, added));
            }
            decideVillagesLater(world, villages);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated air station: land cell (%d, %d) not planned ahead", cellX, cellZ);
            WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "ahead");
        } finally {
            AHEAD_QUEUED.remove(aheadLandKey(world.getName(), cellX, cellZ));
        }
    }

    /** Log prefix naming the kind of a generated station: aerial (balloon) or maritime (boat). */
    static String logName(String kind) {
        return StationKinds.BOAT.equals(kind) ? "Generated sea station" : "Generated air station";
    }

    /**
     * The positions {x, z} the planning of a station keeps away from: the network stations of the kind and the registry entries
     * PLANNED or BUILT. A portal passes skipPlannedLand: the land entries still planned give way to it (see displaceLandEntries).
     */
    private static List<int[]> existing(String world, String kind, boolean skipPlannedLand) {
        List<int[]> out = new ArrayList<>();
        for (StationInfo s : WorldgenApi.stations().inWorld(world, kind)) {
            out.add(new int[]{s.origin().x, s.origin().z});
        }
        out.addAll(GeneratedStations.get().positions(world, kind, skipPlannedLand));
        return out;
    }

    /**
     * The land entries to move for a portal station at (px, pz): PLANNED, of land-cell origin, not requested, and whose active site is
     * closer than BALLOON_SPACING to the portal site.
     */
    static List<GeneratedStations.Entry> landEntriesNear(List<GeneratedStations.Entry> all, Set<GeneratedStations.Entry> requested,
                                                         int px, int pz) {
        long r2 = (long) WorldStationPlanner.BALLOON_SPACING * WorldStationPlanner.BALLOON_SPACING;
        List<GeneratedStations.Entry> out = new ArrayList<>();
        for (GeneratedStations.Entry e : all) {
            if (!StationKinds.AIR.equals(e.kind) || e.origin != GeneratedStations.Origin.LAND
                    || e.state != GeneratedStations.State.PLANNED || requested.contains(e)) {
                continue;
            }
            long dx = e.x - px, dz = e.z - pz;
            if (dx * dx + dz * dz < r2) {
                out.add(e);
            }
        }
        return out;
    }

    /**
     * World thread: a portal station was planned at its site. The land entries still planned and too close to it move to their next
     * site that keeps its distance from the other balloon sites, or are abandoned when their sites are used up.
     */
    private static void displaceLandEntries(World world, WorldStationPlanner.PlannedSite portal) {
        GeneratedStations reg = GeneratedStations.get();
        String name = world.getName();
        try {
            for (GeneratedStations.Entry e : landEntriesNear(reg.entries(name), REQUESTED, portal.x(), portal.z())) {
                if (e.state != GeneratedStations.State.PLANNED || REQUESTED.contains(e)) {
                    continue;
                }
                if (moveOffOldTerrain(reg, e, name)) {
                    decideAgain(world, e);
                } else {
                    abandon(e, "too close to a portal station", GeneratedStations.Reason.OTHER);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Generated air station: land stations near portal (%d, %d) not moved",
                    portal.x(), portal.z());
            WorldgenApi.telemetry().error("worldgen", ex, StationKinds.AIR, "decide");
        }
    }

    /**
     * World thread only, like every change of site, so that a site never changes between a BUILD decision and the build.
     * Advances an entry to its next site that keeps its distance from the other stations of its kind: BALLOON_SPACING for a balloon
     * station, BOAT_SPACING for a main pier, PARTNER_REUSE for a partner (partners sit far from their main pier, so the main spacing would refuse most of their sites). The radius comes
     * from the entry, the caller gives the positions {x, z} to keep away from. False when the sites are used up, the caller then
     * abandons the entry.
     */
    static boolean moveToNextSite(GeneratedStations reg, GeneratedStations.Entry e, List<int[]> others) {
        return moveToNextSite(reg, e, others, List.of());
    }

    /**
     * Same as the three-argument moveToNextSite, also keeping the station structure of a balloon station out of the clearance of the
     * settlements given (hamlets and villages without station, see {@link StationClearance}).
     */
    static boolean moveToNextSite(GeneratedStations reg, GeneratedStations.Entry e, List<int[]> others,
                                  List<StationClearance.Settlement> settlements) {
        int half = settlements.isEmpty() ? 0 : StationClearance.half(StationKinds.AIR);
        while (reg.advance(e)) {
            WorldStationPlanner.Site site = reg.activeSite(e);
            if (keepsSpacing(e, site, others) && StationClearance.clear(settlements, site.x(), site.z(), half)) {
                return true;
            }
        }
        return false;
    }

    /** The settlements a balloon entry keeps its room from when it moves to another site; none for a sea station. */
    static List<StationClearance.Settlement> settlementsFor(GeneratedStations.Entry e, String world) {
        // the cabins that may still give way do not count: the station keeps its priority, and decideAgain moves them off its new site
        return StationKinds.AIR.equals(e.kind) ? GeneratedVillages.get().settlements(world, false) : List.of();
    }

    /** True when a site of the entry keeps the spacing of the entry's kind from every position {x, z} given. */
    static boolean keepsSpacing(GeneratedStations.Entry e, WorldStationPlanner.Site site, List<int[]> others) {
        int radius = e.partner ? WorldStationPlanner.PARTNER_REUSE
                : StationKinds.BOAT.equals(e.kind) ? WorldStationPlanner.BOAT_SPACING : WorldStationPlanner.BALLOON_SPACING;
        long r2 = (long) radius * radius;
        for (int[] p : others) {
            long dx = p[0] - site.x(), dz = p[1] - site.z();
            if (dx * dx + dz * dz < r2) {
                return false;
            }
        }
        return true;
    }

    /** Index of the first site of the entry that keeps its spacing from the positions given, or -1 when none does. */
    static int firstFittingSite(GeneratedStations.Entry e, List<int[]> others) {
        return firstFittingSite(e, others, List.of());
    }

    /** Same as the two-argument firstFittingSite, with the clearance from the settlements given for a balloon station. */
    static int firstFittingSite(GeneratedStations.Entry e, List<int[]> others, List<StationClearance.Settlement> settlements) {
        int half = settlements.isEmpty() ? 0 : StationClearance.half(StationKinds.AIR);
        for (int i = 0; i < e.sites.size(); i++) {
            WorldStationPlanner.Site site = e.sites.get(i);
            if (keepsSpacing(e, site, others) && StationClearance.clear(settlements, site.x(), site.z(), half)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The entries to take up again among those of a world, in order: ABANDONED with the reason OLD_TERRAIN or UNKNOWN (never REMOVED,
     * never another reason). Each goes back to PLANNED on the first of its sites that keeps its spacing from the PLANNED and BUILT
     * entries (the ones revived before it included) and from the network stations of its kind, or stays abandoned when none does.
     * Network positions come from networkOf (kind to positions {x, z}). Returns the entries taken up.
     */
    static List<GeneratedStations.Entry> reviveEntries(GeneratedStations reg, List<GeneratedStations.Entry> all,
                                                       java.util.function.Function<String, List<int[]>> networkOf) {
        return reviveEntries(reg, all, networkOf, List.of());
    }

    /** Same as the three-argument reviveEntries, a balloon station also keeping its room from the settlements given. */
    static List<GeneratedStations.Entry> reviveEntries(GeneratedStations reg, List<GeneratedStations.Entry> all,
                                                       java.util.function.Function<String, List<int[]>> networkOf,
                                                       List<StationClearance.Settlement> settlements) {
        List<GeneratedStations.Entry> revived = new ArrayList<>();
        for (GeneratedStations.Entry e : all) {
            if (e.state != GeneratedStations.State.ABANDONED || e.reason == GeneratedStations.Reason.OTHER) {
                continue;
            }
            List<int[]> others = otherSites(all, e, networkOf.apply(e.kind));
            int site = firstFittingSite(e, others, StationKinds.AIR.equals(e.kind) ? settlements : List.of());
            if (site >= 0) {
                reg.revive(e, site);
                REQUESTED.remove(e);
                revived.add(e);
            }
        }
        return revived;
    }

    /**
     * The villages and hamlets to take up again among those of a world, in order: ABANDONED for old terrain (or without a recorded
     * reason), never built on (step 0, no building). Each goes back to PLANNED on the first of its sites that keeps its spacing from
     * the balloon stations (air, the entry's own sites left out) and from the PLANNED and BUILT villages (the ones revived before it
     * included), or stays abandoned when none does. Returns the entries taken up. They have no layout: the planner thread plans it.
     */
    static List<GeneratedVillages.Entry> reviveVillages(GeneratedVillages vreg, List<GeneratedVillages.Entry> all, List<int[]> air) {
        List<GeneratedVillages.Entry> revived = new ArrayList<>();
        for (GeneratedVillages.Entry e : all) {
            if (e.state != GeneratedVillages.State.ABANDONED || !GeneratedVillages.revivable(e.reason) || e.step > 0
                    || !e.buildings.isEmpty() || e.portal != null || e.forced) {
                continue;
            }
            List<int[]> others = new ArrayList<>();
            for (int[] p : air) {
                if (!ownsPosition(e, p)) {
                    others.add(p);
                }
            }
            List<int[]> villages = vreg.positions(e.world, false, e);
            CabinSites.Obstacles cabinRoom = e.kind == GeneratedVillages.Kind.CABIN ? cabinObstacles(vreg, e, others) : null;
            for (int i = 0; i < e.sites.size(); i++) {
                int[] site = e.sites.get(i);
                if (cabinRoom != null ? CabinSites.keeps(site[0], site[1], CabinSites.CABIN_HALF, cabinRoom) == null
                        : VillagePlanning.keepsSpacing(site, others, villages)) {
                    vreg.revive(e, i);
                    vreg.resolveStation(e);
                    VILLAGE_REQUESTED.remove(e);
                    revived.add(e);
                    break;
                }
            }
        }
        return revived;
    }

    /** Marks the registry entry at the station's origin as removed, so the station is not rebuilt. Never throws. */
    static void onStationRemovedByOperator(World world, StationInfo s) {
        try {
            GeneratedStations.Entry generated = GeneratedStations.get().at(world.getName(), s.origin().x, s.origin().z);
            if (generated != null) GeneratedStations.get().setState(generated, GeneratedStations.State.REMOVED);
            for (GeneratedVillages.Entry v : GeneratedVillages.get().entries(world.getName())) {
                for (GeneratedVillages.Built b : v.buildings) {
                    if ("station".equals(b.type()) && b.x() == s.origin().x && b.z() == s.origin().z) {
                        GeneratedVillages.get().setState(v, GeneratedVillages.State.REMOVED);
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Station %s removed but its registry entry did not change state", s.name());
            WorldgenApi.telemetry().error("worldgen", e, s.kind(), "remove");
        }
    }

    /** Every world the feature runs in, taken up again when the setting goes from off to on. Never throws. */
    static void reviveAll() {
        try {
            if (!WorldgenSettings.enabled() || Universe.get() == null) {
                return;
            }
            for (World world : Universe.get().getWorlds().values()) {
                try {
                    if (WorldgenSettings.generatesIn(world.getName()) && probeOf(world) != null) {
                        world.execute(() -> reviveWorld(world));
                    }
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Generated station: cannot revive the abandoned stations for %s", world.getName());
                    WorldgenApi.telemetry().error("worldgen", e, null, "revive");
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: reviving the abandoned stations interrupted");
            WorldgenApi.telemetry().error("worldgen", e, null, "revive");
        }
    }

    /** World thread: takes up the abandoned entries of the world (see {@link #reviveEntries}) and decides on them. */
    private static void reviveWorld(World world) {
        try {
            if (!WorldgenSettings.generatesIn(world.getName()) || !WorldgenSettings.oldTerrain()) {
                return;
            }
            String name = world.getName();
            GeneratedStations reg = GeneratedStations.get();
            List<GeneratedStations.Entry> revived = reviveEntries(reg, reg.entries(name), kind -> {
                List<int[]> out = new ArrayList<>();
                for (StationInfo s : WorldgenApi.stations().inWorld(name, kind)) {
                    out.add(new int[]{s.origin().x, s.origin().z});
                }
                return out;
            }, GeneratedVillages.get().settlements(name, false));
            if (!revived.isEmpty()) {
                for (GeneratedStations.Entry r : revived) {
                    if (StationKinds.AIR.equals(r.kind)) {
                        // a revived station keeps its priority over the cabins that may still give way
                        dropCabinsNearLater(world, r.x, r.z);
                    }
                }
                decideAll(world, revived);
            }
            if (WorldgenSettings.villages()) {
                GeneratedVillages vreg = GeneratedVillages.get();
                List<GeneratedVillages.Entry> villages = reviveVillages(vreg, vreg.entries(name), existing(name, StationKinds.AIR, false));
                if (!villages.isEmpty()) {
                    decideVillages(world, villages);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated station: cannot revive the abandoned stations for %s", world.getName());
            WorldgenApi.telemetry().error("worldgen", e, null, "revive");
        }
    }

    /**
     * The positions {x, z} of the same kind an entry must keep away from when it moves to another site. For a balloon station or a
     * main pier, the active site of every other entry of the kind (PLANNED or BUILT, partners excluded for a main pier) and, for a
     * balloon station, the balloon stations of the network. For a partner, every other boat entry of the registry (PLANNED or BUILT)
     * and the boat stations of the network.
     */
    static List<int[]> otherSites(String world, GeneratedStations.Entry e) {
        List<int[]> network = new ArrayList<>();
        for (StationInfo s : WorldgenApi.stations().inWorld(world, e.kind)) {
            network.add(new int[]{s.origin().x, s.origin().z});
        }
        return otherSites(GeneratedStations.get().entries(world), e, network);
    }

    /** Same as {@link #otherSites(String, GeneratedStations.Entry)} over the given entries and the positions {x, z} of the network stations of the entry's kind. */
    static List<int[]> otherSites(List<GeneratedStations.Entry> entries, GeneratedStations.Entry e, List<int[]> network) {
        GeneratedStations reg = GeneratedStations.get();
        List<int[]> out = new ArrayList<>();
        for (GeneratedStations.Entry o : entries) {
            if (o == e || !o.kind.equals(e.kind) || (!e.partner && o.partner)) {
                continue;
            }
            if (o.state == GeneratedStations.State.PLANNED || o.state == GeneratedStations.State.BUILT) {
                WorldStationPlanner.Site s = reg.activeSite(o);
                out.add(new int[]{s.x(), s.z()});
            }
        }
        if (e.partner || !StationKinds.BOAT.equals(e.kind)) {
            out.addAll(network);
        }
        if (StationKinds.AIR.equals(e.kind)) {
            out.addAll(reg.extraAir(e.world));
        }
        return out;
    }

    /**
     * An entry whose site was refused and that moved to its next site: it is no longer requested and is decided again on the world
     * thread, so it builds at once when its chunks are already new and loaded.
     */
    static void decideAgain(World world, GeneratedStations.Entry e) {
        REQUESTED.remove(e);
        if (StationKinds.AIR.equals(e.kind)) {
            // a station that moved keeps its priority over the cabins on its new site
            dropCabinsNearLater(world, e.x, e.z);
        }
        world.execute(() -> decideAll(world, List.of(e)));
    }

    /** World thread: build or abandon each planned entry whose footprint is settled. */
    private static void decideAll(World world, List<GeneratedStations.Entry> entries) {
        NewChunks news = newChunksOf(world);
        ChunkStore store = world.getChunkStore();
        for (GeneratedStations.Entry e : entries) {
            WorldStationPlanner.Site site = null;
            try {
                if (e.state != GeneratedStations.State.PLANNED || e.village || REQUESTED.contains(e)) {
                    continue;
                }
                site = GeneratedStations.get().activeSite(e);
                Predicate<long[]> isNew = c -> news.isNew((int) c[0], (int) c[1]);
                Predicate<long[]> loadedOld = c -> {
                    var ref = store.getChunkReference(ChunkUtil.indexChunk((int) c[0], (int) c[1]));
                    return ref != null && ref.isValid() && !isNew.test(c);
                };
                switch (decide(footprintChunks(e.kind, site.x(), site.z(), site.rotation()), isNew, loadedOld, WorldgenSettings.oldTerrain())) {
                    case BUILD -> {
                        REQUESTED.add(e);
                        StationBuilder.build(world, e);
                    }
                    case ABANDON -> {
                        e.oldTerrainSeen = true;
                        if (moveOffOldTerrain(GeneratedStations.get(), e, world.getName())) {
                            decideAgain(world, e);
                        } else {
                            abandon(e, "old terrain in the footprint", GeneratedStations.Reason.OLD_TERRAIN);
                        }
                    }
                    case WAIT -> {
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("%s: cannot decide at (%d, %d)", logName(e.kind),
                        site == null ? e.x : site.x(), site == null ? e.z : site.z());
                WorldgenApi.telemetry().error("worldgen", ex, e.kind, "decide");
            }
        }
    }

    /** The PLANNED villages and hamlets of a world. */
    private static List<GeneratedVillages.Entry> plannedVillages(String world) {
        List<GeneratedVillages.Entry> out = new ArrayList<>();
        for (GeneratedVillages.Entry v : GeneratedVillages.get().entries(world)) {
            if (v.state == GeneratedVillages.State.PLANNED) {
                out.add(v);
            }
        }
        return out;
    }

    /** True when a village or hamlet is built on terrain explored before: the setting is on, or the entry is forced whatever the setting. */
    static boolean buildsOnOldTerrain(boolean setting, GeneratedVillages.Entry e) {
        return setting || e.forced;
    }

    /** What the planner thread found for a forced settlement: the message for the player and the entry added (null when refused). */
    private record Forced(Message message, GeneratedVillages.Entry entry) {
    }

    /**
     * World thread: plans a village or hamlet centred on the block column (x, z) on the planner thread, whatever its distance from the
     * settlements, stations and cabins around (see {@link #forceSettlement}), and hands the entry to the world thread decision. The
     * reply, always sent from the world thread, says what was planned or why nothing was. Never throws.
     */
    static void forceSettlementLater(World world, int x, int z, boolean village, java.util.function.Consumer<Message> reply) {
        forceSettlementLater(world, x, z, village ? Forcing.VILLAGE : Forcing.HAMLET, reply);
    }

    /** What the administrator command forces: a village, a hamlet, a trapper cabin or a witch house. */
    enum Forcing {
        VILLAGE, HAMLET, CABIN, WITCH;

        boolean dwelling() {
            return this == CABIN || this == WITCH;
        }
    }

    /** Same as the five-argument forceSettlementLater, for any kind the command forces. */
    static void forceSettlementLater(World world, int x, int z, Forcing what, java.util.function.Consumer<Message> reply) {
        try {
            ExecutorService ex;
            synchronized (LOCK) {
                ex = planner;
            }
            if (ex == null) {
                reply.accept(WorldgenTexts.t("transit.cmd.forcePlannerOff"));
                return;
            }
            ex.execute(new PlanTask(PlanTask.CHUNK, () -> {
                Forced forced;
                try {
                    forced = what.dwelling() ? forceDwelling(world, x, z, what == Forcing.WITCH) : forceSettlement(world, x, z, what == Forcing.VILLAGE);
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Forced settlement at (%d, %d) not planned", x, z);
                    WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "force");
                    forced = new Forced(WorldgenTexts.t("transit.cmd.forceError"), null);
                }
                Forced result = forced;
                try {
                    world.execute(() -> {
                        try {
                            reply.accept(result.message());
                        } catch (RuntimeException | LinkageError e) {
                            LOGGER.at(Level.WARNING).withCause(e).log("Forced settlement at (%d, %d): reply not sent", x, z);
                            WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "force");
                        }
                    });
                    if (result.entry() != null) {
                        decideVillagesLater(world, List.of(result.entry()));
                    }
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Forced settlement at (%d, %d): not handed to the world thread", x, z);
                    WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "force");
                }
            }));
        } catch (RejectedExecutionException rejected) {
            reply.accept(WorldgenTexts.t("transit.cmd.forcePlannerOff"));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Forced settlement at (%d, %d) not queued", x, z);
            WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "force");
            reply.accept(WorldgenTexts.t("transit.cmd.forceError"));
        }
    }

    /**
     * Planner thread: the site rules of one point (see {@link VillageSites#siteRefusal}) and the layout of a village or hamlet centred
     * on (x, z), with no spacing from other settlements, no clearance from stations nor cabins. The entry is registered as forced, in
     * the land cell of the point (which stays free for the usual planning). A village that only gets a hamlet layout is a hamlet. Throws
     * what the planning throws.
     */
    private static Forced forceSettlement(World world, int x, int z, boolean village) {
        TerrainProbe probe = probeOf(world);
        VillageAssets.Loaded assets = VillageAssets.current();
        if (probe == null || !assets.usable()) {
            return new Forced(WorldgenTexts.t("transit.cmd.forceUnavailable"), null);
        }
        int radius = village ? VillageSites.VILLAGE_RADIUS : VillageSites.HAMLET_RADIUS;
        String refusal = VillageSites.siteRefusal(probe, assets.catalog().biomes(), assets.catalog().forestBiomes(), x, z, radius);
        if (refusal != null) {
            LOGGER.at(Level.FINE).log("Forced settlement refused at (%d, %d): %s", x, z, refusal);
            if (refusal.startsWith(VillageSites.REFUSED_BIOME)) {
                return new Forced(WorldgenTexts.t("transit.cmd.forceRefusedBiome").param("biome", refusal.substring(VillageSites.REFUSED_BIOME.length())), null);
            }
            return new Forced(WorldgenTexts.t(VillageSites.REFUSED_FOREST.equals(refusal) ? "transit.cmd.forceRefusedForest" : "transit.cmd.forceRefusedRelief"), null);
        }
        String name = world.getName();
        long seed = world.getWorldConfig().getSeed();
        int cellX = WorldStationPlanner.landCellOf(x);
        int cellZ = WorldStationPlanner.landCellOf(z);
        int[] site = {x, z};
        VillagePlanning.Sited sited = VillagePlanning.planVillageSite(seed, cellX, cellZ, site, village, probe.zone(x, z), assets.catalog(),
                assets.templates(), existing(name, StationKinds.AIR, false));
        if (sited == null) {
            return new Forced(WorldgenTexts.t("transit.cmd.forceRefusedBuildings"), null);
        }
        VillagePlan plan = sited.plan();
        GeneratedVillages.Kind kind = plan.village() ? GeneratedVillages.Kind.VILLAGE : GeneratedVillages.Kind.HAMLET;
        GeneratedVillages.Entry v = GeneratedVillages.get().add(name, cellX, cellZ, seed, kind, List.of(site), plan,
                VillageBuilder.gridOf(plan, probe), plan.village() ? sited.serving() : null, null, !village, siteBiome(probe, site), true);
        logAccepted(v);
        String key = village && !plan.village() ? "transit.cmd.forceDowngraded" : plan.village() ? "transit.cmd.forceVillage" : "transit.cmd.forceHamlet";
        return new Forced(WorldgenTexts.t(key).param("x", x).param("z", z), v);
    }

    /**
     * Planner thread: a trapper cabin or a witch house centred on (x, z), with no distance from other settlements, stations and
     * dwellings, and no biome rule: the witch house stands where it is asked, swamp or not. The ground must still be flat enough
     * (and dry under the house, see {@link CabinSites#flatAndDry}). The entry is forced, in the land cell of the point, which keeps its
     * own dwelling. Throws what the planning throws.
     */
    private static Forced forceDwelling(World world, int x, int z, boolean witch) {
        TerrainProbe probe = probeOf(world);
        VillageAssets.Loaded assets = VillageAssets.current();
        if (probe == null || !assets.usable()) {
            return new Forced(WorldgenTexts.t("transit.cmd.forceUnavailable"), null);
        }
        if ((witch ? assets.catalog().witchHouses() : assets.catalog().cabins()).isEmpty()) {
            return new Forced(WorldgenTexts.t(witch ? "transit.cmd.forceNoWitch" : "transit.cmd.forceNoCabin"), null);
        }
        if (!CabinSites.flatAndDry(probe, x, z, CabinSites.CABIN_RADIUS, witch)) {
            LOGGER.at(Level.FINE).log("Forced %s refused at (%d, %d): relief or water", witch ? "witch house" : "cabin", x, z);
            return new Forced(WorldgenTexts.t("transit.cmd.forceRefusedRelief"), null);
        }
        String name = world.getName();
        long seed = world.getWorldConfig().getSeed();
        int cellX = WorldStationPlanner.landCellOf(x);
        int cellZ = WorldStationPlanner.landCellOf(z);
        int[] site = {x, z};
        VillagePlan plan = CabinPlanner.plan(seed, cellX, cellZ, x, z, probe.zone(x, z), witch, assets.catalog(), assets.templates());
        if (plan == null) {
            return new Forced(WorldgenTexts.t(witch ? "transit.cmd.forceNoWitch" : "transit.cmd.forceNoCabin"), null);
        }
        GeneratedVillages.Entry v = GeneratedVillages.get().add(name, cellX, cellZ, seed, GeneratedVillages.Kind.CABIN, List.of(site), plan,
                VillageBuilder.gridOf(plan, probe), null, null, false, siteBiome(probe, site), true, witch);
        logAccepted(v);
        return new Forced(WorldgenTexts.t(witch ? "transit.cmd.forceWitch" : "transit.cmd.forceCabin").param("x", x).param("z", z), v);
    }

    /** Any thread: asks the world thread to decide on villages (nothing when the list is empty). */
    private static void decideVillagesLater(World world, List<GeneratedVillages.Entry> villages) {
        if (!villages.isEmpty()) {
            List<GeneratedVillages.Entry> list = List.copyOf(villages);
            world.execute(() -> decideVillages(world, list));
        }
    }

    /**
     * Any thread: plans again, on the planner thread, the layout of a village that has none in memory (after a restart or a change
     * of site), then hands it to the world thread for the decision. One task per entry at a time.
     */
    private static void replanVillageLater(World world, GeneratedVillages.Entry e) {
        ExecutorService ex;
        synchronized (LOCK) {
            ex = planner;
        }
        if (ex == null || !VILLAGE_REPLANNING.add(e)) {
            return;
        }
        try {
            ex.execute(new PlanTask(PlanTask.CHUNK, () -> {
                try {
                    TerrainProbe probe = probeOf(world);
                    VillageAssets.Loaded assets = VillageAssets.current();
                    if (probe == null || !assets.usable() || e.state != GeneratedVillages.State.PLANNED
                            || e.plan != null) {
                        return;
                    }
                    GeneratedVillages vreg = GeneratedVillages.get();
                    if (replanVillage(vreg, e, probe, assets) == null) {
                        abandonVillage(world, vreg, e, "no site gives a layout", GeneratedVillages.Reason.OTHER);
                        return;
                    }
                    VILLAGE_REPLANNING.remove(e);
                    world.execute(() -> decideVillages(world, List.of(e)));
                } catch (RuntimeException | LinkageError ex2) {
                    LOGGER.at(Level.WARNING).withCause(ex2).log("%s: layout not planned", villageLogName(e));
                    WorldgenApi.telemetry().error("worldgen", ex2, StationKinds.AIR, "plan");
                } finally {
                    VILLAGE_REPLANNING.remove(e);
                }
            }));
        } catch (RejectedExecutionException rejected) {
            VILLAGE_REPLANNING.remove(e);
        }
    }

    /**
     * Moves a village or hamlet to its next site that keeps its spacing (see {@link VillagePlanning#keepsSpacing}) from the balloon
     * stations and the other villages. The entry's own sites do not count. False, on its last site, when none fits.
     */
    static boolean moveVillage(GeneratedVillages vreg, GeneratedVillages.Entry e) {
        if (e.forced) {
            // a forced entry has one site and ignores every distance: it never moves
            return false;
        }
        List<int[]> air = new ArrayList<>();
        for (int[] p : existing(e.world, StationKinds.AIR, false)) {
            if (!ownsPosition(e, p)) {
                air.add(p);
            }
        }
        List<int[]> villages = vreg.positions(e.world, false, e);
        CabinSites.Obstacles cabinRoom = e.kind == GeneratedVillages.Kind.CABIN ? cabinObstacles(vreg, e, air) : null;
        while (vreg.advance(e)) {
            int[] site = e.sites.get(e.active);
            if (cabinRoom != null ? CabinSites.keeps(site[0], site[1], CabinSites.CABIN_HALF, cabinRoom) == null
                    : VillagePlanning.keepsSpacing(site, air, villages)) {
                GeneratedVillages.get().resolveStation(e);
                return true;
            }
        }
        return false;
    }

    /** Any thread: decides on the PLANNED villages whose area contains the chunk, on the world thread. */
    private static void decideVillagesAt(World world, String name, int cx, int cz) {
        if (!GeneratedVillages.get().hasPlanned(name)) {
            return;
        }
        List<GeneratedVillages.Entry> touched = new ArrayList<>();
        for (GeneratedVillages.Entry v : plannedVillages(name)) {
            if (villageTouches(v, cx, cz)) {
                touched.add(v);
            }
        }
        decideVillagesLater(world, touched);
    }

    /** A village or hamlet whose layout changed or whose construction did not complete: decided again on the world thread. */
    static void decideVillageAgain(World world, GeneratedVillages.Entry e) {
        VILLAGE_REQUESTED.remove(e);
        world.execute(() -> decideVillages(world, List.of(e)));
    }

    /**
     * World thread: starts the construction of each PLANNED village or hamlet whose chunks are settled (same rule as
     * {@link #decide}), moves one that meets old terrain to its next site, and abandons it when its sites are used up. The layout is
     * planned again when it is not in memory (after a restart) or after a change of site.
     */
    /** Portal hamlets whose lone station was looked for this session. */
    private static final Set<GeneratedVillages.Entry> PORTAL_RETRIED = ConcurrentHashMap.newKeySet();
    /** Settlements held for the spawn portal this session (FINE journal of the wait and its end). */
    private static final Set<GeneratedVillages.Entry> PORTAL_HELD = ConcurrentHashMap.newKeySet();
    private static final Set<String> TEMPLE_LOGGED = ConcurrentHashMap.newKeySet();

    private static void decideVillages(World world, List<GeneratedVillages.Entry> entries) {
        if (!WorldgenSettings.villages()) {
            return;
        }
        NewChunks news = newChunksOf(world);
        ChunkStore store = world.getChunkStore();
        GeneratedVillages vreg = GeneratedVillages.get();
        if (LOGGER.at(Level.FINE).isEnabled() && TEMPLE_LOGGED.add(world.getName())) {
            int[] temple = PortalReserve.templeOf(world);
            if (temple == null) {
                TEMPLE_LOGGED.remove(world.getName());
            } else {
                LOGGER.at(Level.FINE).log("Spawn temple zone at (%d, %d): settlements within %d blocks wait for its portal", temple[0], temple[1], PortalReserve.HOLD_RADIUS);
            }
        }
        for (GeneratedVillages.Entry e : entries) {
            try {
                // a portal village that became a hamlet before a stop, without the station planned yet, gets it now
                if (e.portal != null && e.kind == GeneratedVillages.Kind.HAMLET && (e.state == GeneratedVillages.State.PLANNED || e.state == GeneratedVillages.State.BUILT)
                        && !GeneratedStations.get().portalStationNear(world.getName(), e.portal[0], e.portal[1]) && PORTAL_RETRIED.add(e)) {
                    planPortalStationLater(world, e);
                }
                if (e.state != GeneratedVillages.State.PLANNED || VILLAGE_REQUESTED.contains(e)) {
                    continue;
                }
                VillagePlan plan = e.plan;
                if (plan == null) {
                    replanVillageLater(world, e);
                    continue;
                }
                if (e.heights == null) {
                    // The planner always sets the grid before the layout: handed back to it, never sampled on the world thread.
                    e.plan = null;
                    replanVillageLater(world, e);
                    continue;
                }
                // the spawn portal village plans first: a settlement near the temple zone waits until the portal is planned (a forced one does not wait)
                int[] site = e.sites.get(e.active);
                if (e.portal == null && !e.forced && PortalReserve.holds(world, site[0], site[1])) {
                    if (PORTAL_HELD.add(e) && LOGGER.at(Level.FINE).isEnabled()) {
                        LOGGER.at(Level.FINE).log("%s at (%d, %d) waits for the portal of the spawn temple", villageLogName(e), site[0], site[1]);
                    }
                    if (PortalReserve.armRelease(world.getName())) {
                        String held = world.getName();
                        java.util.concurrent.CompletableFuture.delayedExecutor(PortalReserve.MAX_HOLD_MS + 1_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
                                .execute(() -> world.execute(() -> decideVillages(world, plannedVillages(held))));
                    }
                    continue;
                }
                if (PORTAL_HELD.remove(e) && LOGGER.at(Level.FINE).isEnabled()) {
                    LOGGER.at(Level.FINE).log("%s at (%d, %d) no longer waits for the portal of the spawn temple", villageLogName(e), site[0], site[1]);
                }
                Predicate<long[]> isNew = c -> news.isNew((int) c[0], (int) c[1]);
                Predicate<long[]> loadedOld = c -> {
                    var ref = store.getChunkReference(ChunkUtil.indexChunk((int) c[0], (int) c[1]));
                    return ref != null && ref.isValid() && !isNew.test(c);
                };
                // a forced entry is built on terrain explored before whatever the setting, and never abandoned for it
                switch (decide(plan.chunks(), isNew, loadedOld, buildsOnOldTerrain(WorldgenSettings.oldTerrain(), e))) {
                    case BUILD -> {
                        VILLAGE_REQUESTED.add(e);
                        VillageBuilder.start(world, e);
                    }
                    case ABANDON -> {
                        vreg.note(e, GeneratedVillages.Reason.OLD_TERRAIN);
                        if (moveVillage(vreg, e)) {
                            decideVillageAgain(world, e);
                        } else {
                            abandonVillage(world, vreg, e, "old terrain in the area", GeneratedVillages.Reason.OLD_TERRAIN);
                        }
                    }
                    case WAIT -> {
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                int[] s = e.sites.get(e.active);
                LOGGER.at(Level.WARNING).withCause(ex).log("%s: cannot decide at (%d, %d)", villageLogName(e), s[0], s[1]);
                WorldgenApi.telemetry().error("worldgen", ex, StationKinds.AIR, "decide");
            }
        }
    }

    /**
     * The layout of the entry at its active site, planned again with the draw of its cell (the same layout as when it was first
     * planned). A site without layout moves the entry to the next one. Null, with the entry on its last site, when none gives one.
     */
    private static VillagePlan replanVillage(GeneratedVillages vreg, GeneratedVillages.Entry e, TerrainProbe probe, VillageAssets.Loaded assets) {
        if (e.kind == GeneratedVillages.Kind.CABIN) {
            return replanCabin(vreg, e, probe, assets);
        }
        boolean village = GeneratedVillages.plansVillage(e);
        while (true) {
            int[] s = e.sites.get(e.active);
            List<int[]> air = airAround(e, e.portal != null);
            String zone = probe.zone(s[0], s[1]);
            int[] serving;
            VillagePlan plan;
            if (e.step > 0) {
                // a half-built village keeps its way (with a station or served by one): its writes are there
                serving = e.serving;
                plan = VillagePlanner.plan(e.seed, e.cellX, e.cellZ, s[0], s[1], village, serving == null, zone, assets.catalog(), assets.templates());
            } else if (village && e.portal == null) {
                // the station building decides: its own when it keeps BALLOON_SPACING, else served by the nearest station
                VillagePlanning.Sited sited = VillagePlanning.planVillageSite(e.seed, e.cellX, e.cellZ, s, true, zone, assets.catalog(),
                        assets.templates(), air);
                plan = sited == null ? null : sited.plan();
                serving = sited == null ? null : sited.serving();
            } else {
                // a hamlet, or a portal village whose own station keeps BALLOON_SPACING from the other balloon stations (the planned land ones give way)
                serving = null;
                plan = VillagePlanner.plan(e.seed, e.cellX, e.cellZ, s[0], s[1], village, true, zone, assets.catalog(), assets.templates());
                if (plan != null && e.portal != null && plan.village() && !VillagePlanning.stationKeepsSpacing(plan, air)) {
                    plan = null;
                }
            }
            // a hamlet and a village without station keep their room from the stations (a half-built one stays where it is)
            List<StationClearance.Station> stations = StationClearance.of(air, existing(e.world, StationKinds.BOAT, false));
            boolean offPortal = plan != null && (e.portal == null || StationClearance.avoids(plan, e.portal[0] - WorldStationPlanner.PORTAL_HALF,
                    e.portal[0] + WorldStationPlanner.PORTAL_HALF, e.portal[1] - WorldStationPlanner.PORTAL_HALF, e.portal[1] + WorldStationPlanner.PORTAL_HALF));
            boolean offCabins = plan != null && (e.step > 0 || CabinSites.clearOfCabins(plan, vreg.cabins(e.world, e)));
            // a forced entry keeps no distance: neither the clearance from the stations and cabins nor the portal square
            if (plan != null && (e.forced || offPortal && offCabins && (plan.village() && serving == null || e.step > 0 || StationClearance.clear(plan, stations)))) {
                e.kind = GeneratedVillages.kindAfterReplan(e.kind, village, plan.village());
                if (e.step == 0) {
                    vreg.setServing(e, e.kind == GeneratedVillages.Kind.VILLAGE ? serving : null);
                }
                e.heights = VillageBuilder.gridOf(plan, probe);
                vreg.setStation(e, e.kind == GeneratedVillages.Kind.VILLAGE && serving == null ? VillagePlanning.stationOf(plan) : null);
                recordBiome(vreg, e, probe);
                // Last write: from here the world thread owns the site.
                e.plan = plan;
                return plan;
            }
            // a half-built village keeps its site: its writes are there, it is never moved to another one
            if (e.step > 0 || !moveVillage(vreg, e)) {
                return null;
            }
        }
    }

    /**
     * The layout of a cabin at its active site (see {@link CabinPlanner}). A site whose layout does not keep the spacing of a cabin from
     * the stations, villages, hamlets and other cabins moves the entry to the next one; a cabin that has written its ground stays.
     * Null, with the entry on its last site, when none gives one.
     */
    private static VillagePlan replanCabin(GeneratedVillages vreg, GeneratedVillages.Entry e, TerrainProbe probe, VillageAssets.Loaded assets) {
        while (true) {
            int[] s = e.sites.get(e.active);
            VillagePlan plan = CabinPlanner.plan(e.seed, e.cellX, e.cellZ, s[0], s[1], probe.zone(s[0], s[1]), isWitchHouse(e, probe, assets.catalog()),
                    assets.catalog(), assets.templates());
            // a forced dwelling keeps no distance
            if (plan != null && (e.step > 0 || e.forced || CabinSites.keepsOnReplan(plan, replanObstacles(vreg, e, airAround(e, false))) == null)) {
                e.heights = VillageBuilder.gridOf(plan, probe);
                recordBiome(vreg, e, probe);
                // Last write: from here the world thread owns the site.
                e.plan = plan;
                return plan;
            }
            if (plan == null || e.step > 0 || !moveVillage(vreg, e)) {
                return null;
            }
        }
    }

    /**
     * True when the dwelling at the active site of the entry is a witch house: the one it holds when it has built buildings (a trapper
     * cabin keeps its type), else the one its site draws ({@link CabinSites#swampSite}, the rule of the search).
     */
    static boolean isWitchHouse(GeneratedVillages.Entry e, TerrainProbe probe, VillageCatalog catalog) {
        if (!e.buildings.isEmpty()) {
            return CabinPlanner.WITCH_TYPE.equals(e.buildings.get(0).type());
        }
        if (e.forced) {
            // a forced dwelling is what the command asked for, whatever the biome
            return e.witch;
        }
        int[] s = e.sites.get(e.active);
        return CabinSites.swampSite(probe, catalog.swampBiomes(), s[0], s[1]);
    }

    /**
     * What a cabin checks again when its layout is planned anew on the same site (after a restart, see
     * {@link CabinSites#keepsOnReplan}): the active sites of the stations, the other cabins, the villages and hamlets.
     */
    private static CabinSites.Obstacles replanObstacles(GeneratedVillages vreg, GeneratedVillages.Entry e, List<int[]> air) {
        return new CabinSites.Obstacles(StationClearance.of(air, existing(e.world, StationKinds.BOAT, false)), vreg.areas(e.world), vreg.cabins(e.world, e));
    }

    /**
     * What a cabin entry keeps away from on a new site: the balloon stations given and every site of the planned ones, the sea stations,
     * the villages and hamlets, the other cabins.
     */
    private static CabinSites.Obstacles cabinObstacles(GeneratedVillages vreg, GeneratedVillages.Entry e, List<int[]> air) {
        // every site a planned station may move to counts too
        List<int[]> all = new ArrayList<>(air);
        all.addAll(GeneratedStations.get().allSites(e.world, StationKinds.AIR));
        return new CabinSites.Obstacles(StationClearance.of(all, existing(e.world, StationKinds.BOAT, false)), vreg.areas(e.world), vreg.cabins(e.world, e));
    }

    /**
     * Any thread: a station was planned without keeping CABIN_CLEARANCE from the cabins (none of its sites could): the cabins in its way
     * that have not started give way to it, on the world thread. Nothing happens when no cabin is that close. Never throws.
     */
    private static void dropCabinsNearLater(World world, WorldStationPlanner.PlannedSite station) {
        dropCabinsNearLater(world, station.x(), station.z());
    }

    /** Same as the two-argument dropCabinsNearLater, for a station at (x, z). */
    private static void dropCabinsNearLater(World world, int x, int z) {
        try {
            String name = world.getName();
            int half = StationClearance.half(StationKinds.AIR);
            List<GeneratedVillages.Entry> near = new ArrayList<>();
            for (GeneratedVillages.Entry c : GeneratedVillages.get().entries(name)) {
                if (c.kind == GeneratedVillages.Kind.CABIN && GeneratedVillages.displaceable(c)) {
                    int[] s = c.sites.get(c.active);
                    if (!StationClearance.clear(new StationClearance.Settlement(s[0], s[1], null, CabinSites.stationReach()), x, z, half)) {
                        near.add(c);
                    }
                }
            }
            if (near.isEmpty()) {
                return;
            }
            world.execute(() -> {
                GeneratedVillages vreg = GeneratedVillages.get();
                for (GeneratedVillages.Entry c : near) {
                    if (!GeneratedVillages.displaceable(c)) {
                        continue;
                    }
                    if (moveVillage(vreg, c)) {
                        decideVillageAgain(world, c);
                    } else {
                        abandonVillage(world, vreg, c, "too close to a balloon station", GeneratedVillages.Reason.OTHER);
                    }
                }
            });
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Generated cabin: cabins near the station at (%d, %d) not moved", x, z);
            WorldgenApi.telemetry().error("worldgen", ex, StationKinds.AIR, "decide");
        }
    }

    /** The biome at the centre of a site, without its Tile. or Custom. prefix: what the registry keeps for the site chosen. */
    static String siteBiome(TerrainProbe probe, int[] site) {
        return VillageSites.biomeName(probe.biome(site[0], site[1]));
    }

    /** Records the biome of the active site of an entry that has none (a new site, or an entry saved without it), with its FINE line. */
    private static void recordBiome(GeneratedVillages vreg, GeneratedVillages.Entry e, TerrainProbe probe) {
        if (e.biome == null) {
            vreg.setBiome(e, siteBiome(probe, e.sites.get(e.active)));
            logAccepted(e);
        }
    }

    /** FINE only: one line per site accepted for a village, hamlet or cabin, with its cell, centre and biome. */
    static void logAccepted(GeneratedVillages.Entry e) {
        if (LOGGER.at(Level.FINE).isEnabled()) {
            int[] s = e.sites.get(e.active);
            LOGGER.at(Level.FINE).log("Settlement site accepted: %s of cell (%d, %d), centre (%d, %d), biome %s",
                    e.kind.name().toLowerCase(java.util.Locale.ROOT), e.cellX, e.cellZ, s[0], s[1], e.biome);
        }
    }

    /** True when the position is a site of the entry or its station building: it is the entry itself in the positions of the stations. */
    static boolean ownsPosition(GeneratedVillages.Entry e, int[] p) {
        for (int[] s : e.sites) {
            if (s[0] == p[0] && s[1] == p[1]) {
                return true;
            }
        }
        if (GeneratedVillages.ownStation(e)) {
            int[] st = GeneratedVillages.stationOf(e);
            return st != null && st[0] == p[0] && st[1] == p[1];
        }
        return false;
    }

    /** The balloon stations of the world of an entry, those at the sites or the station building of the entry itself left out. */
    private static List<int[]> airAround(GeneratedVillages.Entry e, boolean skipPlannedLand) {
        List<int[]> air = new ArrayList<>();
        for (int[] p : existing(e.world, StationKinds.AIR, skipPlannedLand)) {
            if (!ownsPosition(e, p)) {
                air.add(p);
            }
        }
        return air;
    }

    private static void abandonVillage(World world, GeneratedVillages vreg, GeneratedVillages.Entry e, String why, GeneratedVillages.Reason reason) {
        int[] s = e.sites.get(e.active);
        vreg.abandon(e, reason);
        LOGGER.at(Level.WARNING).log("%s at (%d, %d) abandoned: %s", villageLogName(e), s[0], s[1], why);
        try {
            WorldgenApi.telemetry().count("worldgen.village.abandoned");
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("%s: abandon not counted", villageLogName(e));
        }
        if (e.portal != null) {
            // the portal keeps a station: a village planned for it that is abandoned leaves it its lone station
            planPortalStationLater(world, e);
        }
    }

    private static String villageLogName(GeneratedVillages.Entry e) {
        return VillageBuilder.logName(e);
    }
}
