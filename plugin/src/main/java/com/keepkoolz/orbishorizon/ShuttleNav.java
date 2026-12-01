package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Navigation of a steamboat voyage: a corridor (ShipVoyage) and a local pilot ({@link LocalNav}) that follows it on the real blocks.
 * The pilot's paths become the waypoints of {@link BoatAutopilot}. World thread only, except the pure helpers.
 */
final class ShuttleNav {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** Local search nodes expanded per tick. */
    static final int LOCAL_NODES_PER_TICK = 1000;
    /** A new local search starts when this little is left of the current path (blocks). */
    static final double REFRESH_RANGE = 24.0;
    /** ... but only once the boat went this far since the last path (blocks). */
    static final double REFRESH_MIN_MOVE = 12.0;

    private ShuttleNav() {
    }

    // ------------------------------------------------------------------ pure helpers (tested in TransitTests)

    /** The list from index on, then the goal column unless it already ends there. Never changes the input. */
    static List<int[]> completed(List<int[]> list, int fromIndex, int[] berth) {
        List<int[]> out = new ArrayList<>();
        for (int i = Math.max(0, Math.min(fromIndex, list.size())); i < list.size(); i++) {
            out.add(list.get(i));
        }
        if (out.isEmpty() || out.get(out.size() - 1)[0] != berth[0] || out.get(out.size() - 1)[1] != berth[1]) {
            out.add(new int[] {berth[0], berth[1]});
        }
        return out;
    }

    /** True when the wait for unloaded sections is over: enough loads were asked, or it lasts too long. */
    static boolean loadWaitExpired(int attempts, long sinceMs, long nowMs) {
        return attempts >= BoatBerth.MAX_LOAD_ATTEMPTS || nowMs - sinceMs > BoatBerth.STALL_MS;
    }

    /** The boat is held still for unloaded sections on a tick whose pilot result is WAIT_DATA, and only then. */
    static boolean heldForData(LocalNav.Kind kind) {
        return kind == LocalNav.Kind.WAIT_DATA;
    }

    enum Wait { WAIT, LOAD, DATA_LOADED, GIVE_UP }

    /**
     * What to do on a tick of WAIT_DATA. A load in flight is waited for (until the stall time), a finished load restarts the search
     * (the counters are kept, only a path ends the wait), else a new load is asked until the attempts or the time run out.
     */
    static Wait waitDecision(boolean loadPending, boolean loadDone, int attempts, long sinceMs, long nowMs) {
        if (loadPending) {
            if (loadDone) {
                return Wait.DATA_LOADED;
            }
            return nowMs - sinceMs > BoatBerth.STALL_MS ? Wait.GIVE_UP : Wait.WAIT;
        }
        return loadWaitExpired(attempts, sinceMs, nowMs) ? Wait.GIVE_UP : Wait.LOAD;
    }

    /** Ends the navigation of a state (a boat voyage that backs off, or reaches its goal). */
    static void stop(ShuttleState st) {
        clear(st);
    }

    private static void clear(ShuttleState st) {
        st.nav = null;
        st.navReady = false;
        st.navFinal = false;
        st.navActive = false;
        st.navGoal = null;
        clearWait(st);
    }

    /** Ends a data wait: counters cleared and, when a wait was on, the watchdog restarts from now. */
    private static void endWait(AirshipFlight f, ShuttleState st, long now) {
        if (st.waitSinceMs != 0) {
            BoatAutopilot.markProgress(f, st, now);
        }
        clearWait(st);
    }

    private static void clearWait(ShuttleState st) {
        st.waitSinceMs = 0;
        st.loadAttempts = 0;
        st.pendingLoad = null;
    }

    /**
     * Asks a local search for a blocked boat (the watchdog, or the look-ahead that found no detour): the next tick searches again with
     * the columns to avoid, whatever the distance sailed. The cell that hit is avoided when the hull is stuck.
     */
    static void requestSearch(AirshipFlight f, ShuttleState st, boolean stuck) {
        int[] hit = st.lastHit;
        if (stuck && hit != null) {
            st.avoid.add(WaterRoute.columnKey(hit[0], hit[2]));
        }
        st.rerouting = true;
        if (st.nav != null) {
            st.nav.cancel(); // drops a search in progress: the next one starts with the columns to avoid
            st.navActive = false;
        }
    }

    // ------------------------------------------------------------------ every tick

    /**
     * One tick of the navigation of a boat: the local pilot. Returns true when the boat must hold still this tick (no path yet,
     * unloaded sections, flight ended). A failure that cannot be recovered calls the rescue. Never throws.
     */
    static boolean tick(Store<EntityStore> store, World world, AirshipManager am, AirshipFlight f, ShuttleState st, long now) {
        if (st.nav == null) {
            return false;
        }
        Vector3d c = am.centerWorld(f.kind, f.pos, f.theta);
        try {
            return local(store, world, am, f, st, c, now);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat %s: local pilot failed", f.id);
            Telemetry.error("boat.localnav", e, Telemetry.kindId(f.kind), st.phase.name());
            BoatAutopilot.rescue(store, f, st);
            return true;
        }
    }

    /** The local pilot. True when the boat must hold still. */
    private static boolean local(Store<EntityStore> store, World world, AirshipManager am, AirshipFlight f, ShuttleState st, Vector3d c,
                                 long now) {
        ShuttleState.Phase ph = st.phase;
        boolean forced = st.rerouting && (ph == ShuttleState.Phase.SAIL || ph == ShuttleState.Phase.ARRIVE);
        if (!forced && (ph != ShuttleState.Phase.SAIL || st.slide != ShuttleState.Slide.NONE)) {
            return false; // arrival manoeuvre, back-off slide, docked: the list is not replaced
        }
        int[] goal = st.navGoal;
        if (goal == null) {
            return false;
        }
        double toGoalX = c.x - (goal[0] + 0.5);
        double toGoalZ = c.z - (goal[1] + 0.5);
        // The goal is final once it is inside the local window.
        boolean frozen = voyageFinal(toGoalX, toGoalZ);
        boolean wanted = forced || !st.navReady;
        if (!wanted) {
            if (frozen) {
                wanted = st.navActive || !st.navFinal; // the goal is in the window: one last search that ends at it
            } else {
                double left = BoatAutopilot.remaining(st.waypoints, st.index, c.x, c.z);
                wanted = st.navActive || st.nav.needsSearch(c.x, c.z)
                        || (!st.navFinal && left < REFRESH_RANGE && Math.hypot(c.x - st.navX, c.z - st.navZ) >= REFRESH_MIN_MOVE);
            }
        }
        if (!wanted) {
            return false;
        }
        SectionReader[] holder = {new SectionReader(world.getChunkStore())};
        // The probe reads the heights of the hull the flight tests, at the height the flight is locked to.
        WaterRoute.ColumnProbe probe = BoatBerth.probe(holder, BoatBerth.range(f.kind, Double.isNaN(f.lockedY) ? f.pos.y : f.lockedY));
        st.navActive = true;
        LocalNav.Result r = st.nav.tick(c.x, c.z, probe, LOCAL_NODES_PER_TICK, st.avoid);
        switch (r.kind()) {
            case PATH:
                endWait(f, st, now);
                install(f, st, c, r.path(), frozen, goal, forced, now);
                return false;
            case WAIT_DATA:
                st.heldForData = heldForData(r.kind());
                waitForData(world, f, st, r.box(), now);
                return true;
            case FAILED: {
                LOGGER.at(Level.WARNING).log("Boat %s: local pilot finds no way to (%d, %d)", f.id, goal[0], goal[1]);
                Telemetry.error("boat.localnav", new IllegalStateException("local pilot without a way through"), Telemetry.kindId(f.kind), ph.name());
                BoatAutopilot.rescue(store, f, st);
                return true;
            }
            default:
                return !st.navReady; // the wait counters are kept: only a path or a give-up ends a wait
        }
    }

    /** Half side of the local window minus the margins: a boat voyage whose goal is this near on both axes ends on its next path. */
    static final int VOYAGE_FINAL_REACH = LocalNav.WINDOW / 2 - HullClearance.SHIP.leg() - WaterRoute.GRID;

    /** True when the goal of a boat voyage is inside the local window (offsets from the goal), so the next path can end at it. */
    static boolean voyageFinal(double dx, double dz) {
        return Math.abs(dx) <= VOYAGE_FINAL_REACH && Math.abs(dz) <= VOYAGE_FINAL_REACH;
    }

    /** A path of the local pilot becomes the waypoint list: from the current centre, completed to the goal column once the goal is in the window. */
    private static void install(AirshipFlight f, ShuttleState st, Vector3d c, List<int[]> path, boolean frozen, int[] goal, boolean forced,
                                long now) {
        List<int[]> list = new ArrayList<>(path.size() + 2);
        list.add(new int[] {(int) Math.floor(c.x), (int) Math.floor(c.z)});
        list.addAll(path);
        if (frozen) {
            list = completed(list, 0, goal);
        }
        st.waypoints = list;
        st.index = 0;
        st.turning = true;
        st.navFinal = frozen;
        st.navReady = true;
        st.navActive = false;
        st.navX = c.x;
        st.navZ = c.z;
        st.detourKeys.clear();
        st.shifts = 0;
        st.shiftTry = 0;
        if (forced) {
            st.rerouting = false;
            st.avoidHold = false;
            if (st.phase == ShuttleState.Phase.ARRIVE) {
                st.setPhase(ShuttleState.Phase.SAIL, now);
            }
            BoatAutopilot.markProgress(f, st, now); // the new path gets its full 30 s
        }
    }

    /**
     * Unloaded columns met by the search: the sections of the box are asked to load, the boat holds still and the watchdog is not
     * running. The wait is bounded by STALL_MS and MAX_LOAD_ATTEMPTS, then the unloaded columns count as blocked.
     */
    private static void waitForData(World world, AirshipFlight f, ShuttleState st, int[] box, long now) {
        if (st.waitSinceMs == 0) {
            st.waitSinceMs = now;
            st.loadAttempts = 0;
        }
        CompletableFuture<?> pending = st.pendingLoad;
        switch (waitDecision(pending != null, pending != null && pending.isDone(), st.loadAttempts, st.waitSinceMs, now)) {
            case WAIT:
                return;
            case DATA_LOADED:
                st.pendingLoad = null;
                st.nav.dataLoaded(); // the search restarts next tick
                BoatAutopilot.markProgress(f, st, now);
                return;
            case GIVE_UP:
                LOGGER.at(Level.WARNING).log("Boat %s: sections of the local window never loaded (%d tries), columns counted as blocked",
                        f.id, st.loadAttempts);
                st.nav.dataGaveUp();
                endWait(f, st, now);
                return;
            default: {
                st.loadAttempts++;
                int y = (int) Math.floor(Double.isNaN(f.lockedY) ? f.pos.y : f.lockedY);
                st.pendingLoad = SectionBlocks.loadSections(world.getChunkStore(), box[0], y - 6, box[1], box[2], y + 12, box[3])
                        .exceptionally(e -> null);
            }
        }
    }
}
