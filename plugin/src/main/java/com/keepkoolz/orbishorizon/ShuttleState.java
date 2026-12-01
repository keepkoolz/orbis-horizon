package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.universe.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * Sailing state of a pilotless boat (the steamboat voyage, VoyageState.water): the rotation centre waypoints (x, z) it follows and its
 * phase. {@link BoatAutopilot} sails SAIL and ARRIVE; DOCKED is held still.
 */
final class ShuttleState {
    enum Phase { SAIL, ARRIVE, DOCKED }

    /** What the voyage does when the boat reaches its goal or must be rescued. */
    interface Listener {
        /** The boat stopped at the last waypoint, aligned on the goal heading (phase already DOCKED). */
        void onArrived(AirshipFlight f);

        /**
         * The boat cannot go on (no route, no progress for 30 s, ship entity lost). Called once per flight; if the flight is still
         * registered afterwards, BoatAutopilot puts it down where it is.
         */
        void onRescue(AirshipFlight f);
    }

    /** Rotation centre columns {x, z} the boat follows; the last one is the goal. */
    volatile List<int[]> waypoints;
    /** Index of the waypoint sailed to. */
    int index;
    volatile Phase phase;
    long phaseSinceMs;
    /** Last time the boat moved or turned noticeably (blocked hull watchdog). */
    long lastProgressMs;
    double progressX;
    double progressZ;
    double progressTheta;
    /** Turning on the spot toward the next waypoint (hysteresis between turning and sailing). */
    boolean turning = true;
    /** Travel window (wheels, thrust): start time and pose. */
    long windowMs;
    double windowX;
    double windowZ;
    double windowTheta;
    /** A new path was asked and it has not come yet. */
    boolean rerouting;
    /** Reroutes asked since the last progress. */
    int reroutes;
    /** Slide of the centre at a fixed heading: BACK = a few blocks astern to (backX, backZ), to free a hull wedged in a turn. */
    enum Slide { NONE, BACK }
    Slide slide = Slide.NONE;
    /** Target centre of a BACK slide. */
    double backX;
    double backZ;
    /** Back-offs started during the current turn, refused steps of the current back-off, and the next time a wedge is judged again. */
    int backOffs;
    int backRefused;
    long backCheckMs;
    /** Consecutive refused yaw steps and the heading when the count started (a wedge needs several, with the heading unchanged). */
    int refusedSteps;
    double refusedTheta;
    /** Back-offs of this trip (across lists), and where and with how much route left the last one started. */
    int tripBackOffs;
    boolean hasLastBack;
    double lastBackX;
    double lastBackZ;
    double lastBackRemaining;
    /** An intermediate waypoint was judged not capturable (its turn is blocked here): not judged again before this time. */
    long captureHoldMs;
    /** The waypoint list BoatAutopilot already started a manoeuvre for (identity): a new list resets the per-turn counters. */
    List<int[]> preparedFor;
    /** Look-ahead (BoatAutopilot): next scan time, detour offsets tried for the obstacle ahead, detours inserted on this leg. */
    long scanMs;
    /** Hold still until this time (an obstacle is near and a detour is being searched), checked on every tick. */
    long holdUntilMs;
    /** Detour columns inserted in the route (World column keys): reaching one does not reset the per-leg detour count. */
    final java.util.Set<Long> detourKeys = new java.util.HashSet<>();
    int shiftTry;
    int shifts;
    /** Columns of the cells the hull hit or would hit: the local pilot avoids them. */
    final java.util.Set<Long> avoid = new java.util.HashSet<>();
    /** Last world cell that refused the hull ({x, y, z, wet}, from AirshipManager.firstBlockingCell), null when unknown. */
    volatile int[] lastHit;
    /** An early reroute was asked before contact: the boat holds still until the answer. */
    boolean avoidHold;
    /** The rescue was already called. */
    boolean rescued;
    /** Local pilot following the corridor to {@link #navGoal} (see ShuttleNav); null when the waypoints are fixed. */
    LocalNav nav;
    /** Goal column {x, z} of the voyage, which sails to a plain column. */
    int[] navGoal;
    /** Columns the voyage sailed, one every ShipVoyage.TRACK_STEP blocks from the departure column (the back-off walks it in reverse). */
    List<int[]> track;
    /** The local pilot gave a first path since the navigation started. */
    boolean navReady;
    /** The waypoint list ends at the goal: the local pilot is frozen. */
    boolean navFinal;
    /** A local search is in progress, it is ticked until it gives a path. */
    boolean navActive;
    /** Centre of the boat when the last path of the local pilot was installed. */
    double navX;
    double navZ;
    /** Time the wait for unloaded sections started (0: not waiting), loads asked for it, and the load in flight. */
    long waitSinceMs;
    int loadAttempts;
    /** The boat is held still this tick for unloaded sections: set by ShuttleNav.tick, false on every other tick. */
    boolean heldForData;
    java.util.concurrent.CompletableFuture<?> pendingLoad;
    volatile Listener listener;
    /** Final heading at the goal; NaN: none. */
    double goalTheta = Double.NaN;

    /** Searches a new path while the boat has no local pilot (it backs off to a fixed point). */
    interface Router {
        void reroute(World world, AirshipFlight f, ShuttleState st, boolean stuck);
    }

    volatile Router router;

    ShuttleState(List<int[]> waypoints, Phase phase, long now) {
        this.waypoints = new ArrayList<>(waypoints);
        this.phase = phase;
        this.phaseSinceMs = now;
    }

    void setPhase(Phase p, long now) {
        phase = p;
        phaseSinceMs = now;
    }
}
