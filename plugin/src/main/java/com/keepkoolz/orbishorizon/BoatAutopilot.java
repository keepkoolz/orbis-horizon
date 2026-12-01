package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.List;
import java.util.logging.Level;

/**
 * Pilotless sailing of a boat (the steamboat voyage of the pilot NPC, ShipVoyage) along waypoints: the paths of the local pilot
 * (ShuttleNav). The waypoints are followed by the ship's rotation centre (AirshipManager.centerWorld), which a turn keeps fixed, not by
 * its pivot. Called by ShipVoyage.step on every tick of a voyage. SAIL: turn on the spot toward the next waypoint (yaw controller of
 * the player-piloted ship, AirshipAutopilot.yawStep), then sail straight to it at the height locked on the waterline, next waypoint
 * once within 3 blocks. ARRIVE (last waypoint reached): stop with the centre exactly on it, turn around it to the goal heading, then
 * DOCKED and {@link ShuttleState.Listener#onArrived}. Blocked hull (no progress for 5 s): the local pilot searches again from the
 * current position; no path, or still no progress for 30 s: {@link ShuttleState.Listener#onRescue}. Nothing is ever burnt: the wheels,
 * the thrust models and the engine sound follow the movement.
 */
final class BoatAutopilot {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final double MAX_DT = 0.25;
    /** An intermediate waypoint is reached within this distance (blocks). */
    static final double WAYPOINT_RADIUS = 3.0;
    /** The last waypoint is reached within this distance (the last move snaps on it). */
    static final double BERTH_RADIUS = 0.05;
    /** The last blocks of the route are sailed slowly. */
    static final double SLOW_RANGE = 12.0;
    static final double MIN_SPEED = 0.5;
    /** Turning on the spot ends below this heading error, and starts again above REAIM_DEG while sailing. */
    private static final double TURN_DONE_DEG = 2.0;
    private static final double REAIM_DEG = 10.0;
    /** Near the waypoint the heading to it swings: no re-aim closer than this. */
    private static final double NO_REAIM_RANGE = 1.5;
    private static final long WINDOW_MS = 250;
    private static final double PROGRESS_MOVE = 0.2;
    /** No progress this long: the local pilot searches again from the current position. */
    static final long REROUTE_AFTER_MS = 5_000L;
    /** Searches asked per stuck episode, at most. */
    static final int MAX_REROUTES = 2;
    /** The back-off slide goes at this share of the sailing speed. */
    static final double SLIDE_SPEED_FACTOR = 0.5;
    /** Look-ahead: hull poses tested ahead along the leg (rotation centre distances, blocks), and how far ahead at most. */
    static final double[] LOOK_STEPS = {8, 16, 24};
    static final double LOOK_RANGE = 26.0;
    /** The last waypoint is the goal of the route: poses this close to it are not tested (the final manoeuvre owns that area). */
    static final double END_GUARD = 12.0;
    /** Sideways offsets (blocks) tried for a detour, each on both sides, nearest first. */
    static final double[] LATERALS = {3, 6, 9, 12};
    static final int MAX_SHIFT_TRIES = LATERALS.length * 2;
    /** Detours inserted on one leg, at most, before an early reroute is asked instead. */
    static final int MAX_SHIFTS = 6;
    static final long SCAN_MS = 250L;
    /** Detour candidates judged per scan (each costs a few hull tests). */
    static final int TRIES_PER_SCAN = 2;
    /** An obstacle nearer than this along the leg: the boat holds still while a detour is searched. */
    static final double IMMINENT = 10.0;
    /** Longest back-off astern (blocks), most back-offs per turn, and how often a wedged hull is judged again. */
    static final int BACK_MAX = 3;
    static final int MAX_BACKOFFS = 2;
    /** Back-offs per trip at most. */
    static final int BACK_TRIP_MAX = 6;
    /** No new back-off within this distance (blocks) of the previous one unless the remaining route shrank by BACK_PROGRESS. */
    static final double BACK_GUARD_RANGE = 8.0;
    static final double BACK_PROGRESS = 4.0;
    static final long BACK_CHECK_MS = 500L;
    /** A back-off step is refused this many ticks in a row: the back-off ends and the watchdog takes over. */
    static final int BACK_REFUSALS = 4;
    /** A back-off step may be this many plain steps long when the plain one is refused. */
    static final int HOP_MAX = 4;
    /** An intermediate waypoint whose turn is blocked is judged again after this long. */
    static final long CAPTURE_RECHECK_MS = 100L;
    static final long RESCUE_AFTER_MS = TransitConstants.RESCUE_NO_PROGRESS_SECONDS * 1000L;

    private BoatAutopilot() {
    }

    // ------------------------------------------------------------------ pure helpers (tested in TransitTests)

    /** The watchdog sleeps only on a tick where the boat is held still for unloaded sections: that wait has its own bound. */
    static boolean watchdogSuspended(boolean heldForData) {
        return heldForData;
    }

    /** Heading (radians) that points the bow at the centre of a waypoint column {x, z} (bow = (-sin theta, -cos theta)). */
    static double targetHeading(double px, double pz, int[] wp) {
        return AirshipAutopilot.headingTo(wp[0] + 0.5 - px, wp[1] + 0.5 - pz);
    }

    /** True when the point (the rotation centre) is within radius of the centre of the waypoint column {x, z}. */
    static boolean reached(double px, double pz, int[] wp, double radius) {
        return Math.hypot(wp[0] + 0.5 - px, wp[1] + 0.5 - pz) <= radius;
    }

    /** Sailing speed with this route length left: full speed, then slower over the last SLOW_RANGE blocks, never under MIN_SPEED. */
    static double sailSpeed(double distToEnd, double fullSpeed) {
        if (distToEnd >= SLOW_RANGE) {
            return fullSpeed;
        }
        return Math.min(fullSpeed, Math.max(MIN_SPEED, fullSpeed * distToEnd / SLOW_RANGE));
    }

    /** Sideways slide speed with this distance left to the target: half the sailing speed, slowed over the last blocks. */
    static double slideSpeed(double distToTarget, double fullSpeed) {
        return sailSpeed(distToTarget, fullSpeed * SLIDE_SPEED_FACTOR);
    }

    /** Absolute heading change from a to b (radians, 0 to pi), without a 2 pi jump across +-pi. */
    static double headingChange(double a, double b) {
        return Math.abs(AirshipMath.wrapPi(b - a));
    }

    /** Whether the hull, with its rotation centre at (cx, cz) and this heading, touches something. */
    interface PoseTest {
        boolean blocked(double cx, double cz, double theta);
    }

    /** Heading steps (radians) sampled along a turn on the spot, ends included. */
    static final double TURN_SAMPLE = Math.toRadians(12);

    /** Whether the hull touches something at any sampled heading of a turn on the spot from one heading to another at (x, z). */
    static boolean turnBlocked(PoseTest t, double x, double z, double from, double to) {
        double delta = AirshipMath.wrapPi(to - from);
        int n = Math.max(1, (int) Math.ceil(Math.abs(delta) / TURN_SAMPLE));
        for (int i = 0; i <= n; i++) {
            if (t.blocked(x, z, from + delta * i / n)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the ship at (cx, cz) with this heading takes the waypoint wp (x, z column; next is the one after it, null for the last)
     * and turns toward the next one now. Within BERTH_RADIUS of the node centre: always. Farther, within WAYPOINT_RADIUS: only when
     * the turn on the spot toward the next waypoint is clear here. Else it sails on to the node centre, where the look-ahead and the
     * search judged that turn (the hull sweeps a circle of about 7 blocks, so a turn 3 blocks short of the node is another turn).
     */
    static boolean captureHere(PoseTest t, double cx, double cz, double theta, int[] wp, int[] next) {
        if (!reached(cx, cz, wp, WAYPOINT_RADIUS)) {
            return false;
        }
        if (next == null || reached(cx, cz, wp, BERTH_RADIUS)) {
            return true;
        }
        return !turnBlocked(t, cx, cz, theta, targetHeading(cx, cz, next));
    }

    /** Consecutive refused yaw steps, with the heading moved less than WEDGE_EPS over them, that make a wedge. */
    static final int WEDGE_STEPS = 4;
    static final double WEDGE_EPS = Math.toRadians(0.5);

    /**
     * A refused yaw step can still turn the hull around the unmoved pivot (AirshipManager.move), so one refusal is not a wedge: it takes
     * WEDGE_STEPS refused steps in a row over which the heading did not move.
     */
    static boolean wedgedFor(int refusedSteps, double headingChange) {
        return refusedSteps >= WEDGE_STEPS && headingChange < WEDGE_EPS;
    }

    /**
     * The hull is wedged: the turn toward the target heading touches something from this pose. The ship never moves ahead while it
     * turns, so a free bow does not free it.
     */
    static boolean wedged(PoseTest t, double cx, double cz, double theta, double target) {
        return turnBlocked(t, cx, cz, theta, target);
    }

    /**
     * Whether a new back-off may start: fewer than BACK_TRIP_MAX done on this trip, and, within BACK_GUARD_RANGE of the previous
     * back-off point, only when the remaining route is BACK_PROGRESS shorter than it was then (the ship went on toward its goal).
     */
    static boolean backOffAllowed(int done, double cx, double cz, boolean hasLast, double lastX, double lastZ, double lastRemaining,
                                  double remaining) {
        if (done >= BACK_TRIP_MAX) {
            return false;
        }
        if (!hasLast || Math.hypot(cx - lastX, cz - lastZ) > BACK_GUARD_RANGE) {
            return true;
        }
        return remaining <= lastRemaining - BACK_PROGRESS;
    }

    /**
     * Smallest distance (blocks, 1 to BACK_MAX) to back off astern at this fixed heading after which the turn toward the target heading
     * is no longer blocked, with every whole block of the way astern free. -1 when there is none. Poses closer than one block are not
     * judged: a step of the slide that is refused there is jumped over by {@link #hop}.
     */
    static double backOff(PoseTest t, double cx, double cz, double theta, double target) {
        double sx = Math.sin(theta); // astern = -bow = (sin theta, cos theta)
        double sz = Math.cos(theta);
        for (int k = 1; k <= BACK_MAX; k++) {
            if (t.blocked(cx + sx * k, cz + sz * k, theta)) {
                return -1; // the hull cannot go back this far: farther is no better
            }
            double x = cx + sx * k;
            double z = cz + sz * k;
            if (!turnBlocked(t, x, z, theta, target)) {
                return k;
            }
        }
        return -1;
    }

    /**
     * Distance to move this tick along the back-off: the plain step, or the first of a few multiples of it (up to HOP_MAX steps, never
     * beyond what is left) at which the hull is free. Steps the move itself refuses would stall the slide on a one-cell pocket of the
     * hull sampling.
     */
    static double hop(PoseTest t, double cx, double cz, double ux, double uz, double theta, double move, double left) {
        for (int m = 1; m <= HOP_MAX; m++) {
            double d = Math.min(move * m, left);
            if (!t.blocked(cx + ux * d, cz + uz * d, theta)) {
                return d;
            }
            if (d >= left) {
                break;
            }
        }
        return Math.min(move, left);
    }

    /**
     * Looks ahead along the leg to the waypoint wp (x, z column; next is the one after it, null when wp is the last). Tests the hull at
     * LOOK_STEPS along the leg with the leg's heading, at the end of the look range, and at the waypoint itself with the heading of the
     * next leg (the ship turns there). Returns {distance along the leg, centre x, centre z, heading} of the first blocked pose, or null.
     * Near the last waypoint (the goal, where the final manoeuvre takes over) the poses closer than END_GUARD are left out.
     */
    static double[] blockedAhead(PoseTest t, double cx, double cz, int[] wp, int[] next) {
        double wx = wp[0] + 0.5;
        double wz = wp[1] + 0.5;
        double dx = wx - cx;
        double dz = wz - cz;
        double dist = Math.hypot(dx, dz);
        if (dist < 1.0) {
            return null;
        }
        double th = AirshipAutopilot.headingTo(dx, dz);
        double reach = Math.min(next == null ? dist - END_GUARD : dist, LOOK_RANGE);
        double lastK = 0;
        for (double k : LOOK_STEPS) {
            if (k > reach) {
                break;
            }
            if (t.blocked(cx + dx / dist * k, cz + dz / dist * k, th)) {
                return new double[] {k, cx + dx / dist * k, cz + dz / dist * k, th};
            }
            lastK = k;
        }
        if (reach - lastK >= 3.0 && reach >= 3.0) {
            if (t.blocked(cx + dx / dist * reach, cz + dz / dist * reach, th)) {
                return new double[] {reach, cx + dx / dist * reach, cz + dz / dist * reach, th};
            }
        }
        if (next != null && dist <= LOOK_RANGE) {
            double th2 = AirshipAutopilot.headingTo(next[0] + 0.5 - wx, next[1] + 0.5 - wz);
            if (turnBlocked(t, wx, wz, th, th2)) {
                return new double[] {dist, wx, wz, th2};
            }
        }
        return null;
    }

    /**
     * Detour candidate number n (0 = 3 blocks to the left, 1 = 3 to the right, 2 = 6 left...): a point shifted sideways from the leg,
     * beyond the obstacle (kBlocked + 18 blocks along the leg, at least 6 before the waypoint), snapped to a column centre. The poses of
     * the turn here toward it (from theta0, sampled), the leg to it (middle and end, its own heading), the turn there (sampled) and the
     * first 16 blocks after it (heading to wp) must be free. Returns {x, z} of the detour column centre, or null.
     */
    static double[] detour(PoseTest t, double cx, double cz, double theta0, int[] wp, double kBlocked, int n) {
        if (n < 0 || n >= MAX_SHIFT_TRIES) {
            return null;
        }
        double wx = wp[0] + 0.5;
        double wz = wp[1] + 0.5;
        double dist = Math.hypot(wx - cx, wz - cz);
        double forward = Math.min(kBlocked + 18.0, dist - 6.0);
        if (forward < 6.0) {
            return null;
        }
        double ux = (wx - cx) / dist;
        double uz = (wz - cz) / dist;
        double side = n % 2 == 0 ? 1 : -1;
        double lateral = LATERALS[n / 2] * side;
        double px = Math.floor(cx + ux * forward - uz * lateral) + 0.5;
        double pz = Math.floor(cz + uz * forward + ux * lateral) + 0.5;
        double h1 = AirshipAutopilot.headingTo(px - cx, pz - cz);
        double h2 = AirshipAutopilot.headingTo(wx - px, wz - pz);
        if (turnBlocked(t, cx, cz, theta0, h1) || t.blocked(cx + (px - cx) * 0.5, cz + (pz - cz) * 0.5, h1)
                || turnBlocked(t, px, pz, h1, h2)) {
            return null;
        }
        double rest = Math.hypot(wx - px, wz - pz);
        for (double k : new double[] {8, 16}) {
            if (k < rest && t.blocked(px + (wx - px) / rest * k, pz + (wz - pz) / rest * k, h2)) {
                return null;
            }
        }
        return new double[] {px, pz};
    }

    // ------------------------------------------------------------------ every tick

    /** One tick of a sailing flight driven by this state (a steamboat voyage's). Never throws. */
    static void step(Store<EntityStore> store, World world, AirshipFlight f, ShuttleState st, double dt, long now) {
        if (st == null || f.landing || f.finishing) {
            return;
        }
        try {
            AirshipManager am = AirshipManager.get();
            AirshipManager.Hull hull = am.hullOf(f.kind, f.kind.shape());
            double d = Math.min(Math.max(dt, 0), MAX_DT);
            if (st.windowMs == 0) {
                st.windowMs = now;
                st.windowX = f.pos.x;
                st.windowZ = f.pos.z;
                st.windowTheta = f.theta;
                markProgress(f, st, now);
            }
            if (f.finishing) {
                return;
            }
            st.heldForData = false; // set again by the navigation on a tick it holds the boat for data
            boolean held = st.nav != null && ShuttleNav.tick(store, world, am, f, st, now); // no path yet, sections loading
            if (f.finishing) {
                return;
            }
            boolean sailing = st.phase == ShuttleState.Phase.SAIL || st.phase == ShuttleState.Phase.ARRIVE;
            if (sailing && !held) {
                sail(store, world, am, hull, f, st, d, now);
            } else {
                f.yawRate = 0; // docked: the boat holds still
                f.yawAcc = 0;
            }
            if (f.finishing) {
                return;
            }
            window(am, f, st, now);
            am.updateThrust(store, f, now);
            ShuttleState.Phase after = st.phase; // the arrival callback may have docked it: no watchdog then
            if (sailing && (after == ShuttleState.Phase.SAIL || after == ShuttleState.Phase.ARRIVE)) {
                if (!watchdogSuspended(st.heldForData)) {
                    watchdog(store, world, f, st, now);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat: error in tick of %s", f.id);
            Telemetry.error("transit", e, Telemetry.kindId(f.kind), st.phase.name());
        }
    }

    private static void sail(Store<EntityStore> store, World world, AirshipManager am, AirshipManager.Hull hull, AirshipFlight f,
                             ShuttleState st, double dt, long now) {
        List<int[]> wps = st.waypoints;
        if (wps.isEmpty()) {
            LOGGER.at(Level.WARNING).log("Boat %s: no waypoint", f.id);
            rescue(store, f, st);
            return;
        }
        Vector3d c = am.centerWorld(f.kind, f.pos, f.theta); // the route is followed by the rotation centre
        if (st.preparedFor != wps) {
            newList(st, wps);
        }
        if (st.slide != ShuttleState.Slide.NONE) {
            slide(store, world, am, hull, f, st, c, dt, now);
            return;
        }
        if (st.rerouting && st.avoidHold) {
            f.yawRate = 0; // an early reroute is on its way: hold still rather than sail into the obstacle it avoids
            f.yawAcc = 0;
            return;
        }
        int last = wps.size() - 1;
        PoseTest capture = null;
        while (st.index < last && reached(c.x, c.z, wps.get(st.index), WAYPOINT_RADIUS)) {
            // Taken early (within the radius) only where the turn toward the next waypoint is clear: else the ship sails on to the node,
            // where the look-ahead and the search judged that turn.
            if (!reached(c.x, c.z, wps.get(st.index), BERTH_RADIUS)) {
                if (now < st.captureHoldMs) {
                    break;
                }
                if (capture == null) {
                    capture = poseTest(world, am, hull, f);
                }
                if (!captureHere(capture, c.x, c.z, f.theta, wps.get(st.index), wps.get(st.index + 1))) {
                    st.captureHoldMs = now + CAPTURE_RECHECK_MS;
                    break;
                }
            }
            if (!st.detourKeys.contains(WaterRoute.columnKey(wps.get(st.index)[0], wps.get(st.index)[1]))) {
                st.shifts = 0; // a detour point does not give the next obstacle a fresh budget
            }
            st.index++;
            st.shiftTry = 0;
            st.turning = true; // aim at the next waypoint before sailing on
        }
        boolean openEnded = st.nav != null && !st.navFinal; // a local path: its end is not the goal
        if (openEnded && st.index >= last && reached(c.x, c.z, wps.get(last), WAYPOINT_RADIUS)) {
            f.yawRate = 0; // the end of the path: hold still until the local pilot gives the next one
            f.yawAcc = 0;
            return;
        }
        if (st.index >= last && st.phase == ShuttleState.Phase.SAIL && !openEnded) {
            st.setPhase(ShuttleState.Phase.ARRIVE, now);
        }
        int[] wp = wps.get(Math.min(st.index, last));
        double tx = wp[0] + 0.5;
        double tz = wp[1] + 0.5;
        double dx = tx - c.x;
        double dz = tz - c.z;
        double dist = Math.hypot(dx, dz);
        if (st.phase == ShuttleState.Phase.ARRIVE && dist <= BERTH_RADIUS) {
            berth(world, am, hull, f, st, dt, now);
            return;
        }
        double err = AirshipMath.wrapPi(targetHeading(c.x, c.z, wp) - f.theta);
        if (st.turning) {
            if (Math.abs(err) < Math.toRadians(TURN_DONE_DEG) || dist < NO_REAIM_RANGE) {
                st.turning = false;
                st.backOffs = 0;
                st.refusedSteps = 0;
                f.yawRate = 0;
                f.yawAcc = 0;
            } else {
                double before = f.theta;
                if (AirshipAutopilot.yawStep(world, am, hull, f, err, dt, now)) {
                    if (st.refusedSteps == 0) {
                        st.refusedTheta = before;
                    }
                    st.refusedSteps++;
                    if (headingChange(st.refusedTheta, f.theta) >= WEDGE_EPS) {
                        st.refusedSteps = 1; // the heading moves: an ordinary turn, counted again from here
                        st.refusedTheta = f.theta;
                    }
                    if (wedgedFor(st.refusedSteps, headingChange(st.refusedTheta, f.theta))) {
                        backOffIfWedged(world, am, hull, f, st, wp, now);
                    }
                } else {
                    st.refusedSteps = 0;
                }
                return;
            }
        } else if (dist >= NO_REAIM_RANGE && Math.abs(err) > Math.toRadians(REAIM_DEG)) {
            st.turning = true;
            return;
        }
        f.yawRate = 0;
        f.yawAcc = 0;
        if (lookAhead(world, am, hull, f, st, c, now)) {
            return; // an obstacle is near: hold still this tick (detour inserted, or searched next tick)
        }
        double remaining = dist;
        for (int i = Math.min(st.index, last); i < last; i++) {
            int[] a = wps.get(i);
            int[] b = wps.get(i + 1);
            remaining += Math.hypot(b[0] - a[0], b[1] - a[1]);
        }
        if (openEnded) {
            remaining += SLOW_RANGE; // the end of a local path is not a stop: no slowing down there
        }
        double speed = sailSpeed(remaining, BalloonManager.defaultHorizontalSpeed(world, store));
        double move = Math.min(speed * dt, dist);
        double y = Double.isNaN(f.lockedY) ? f.pos.y : f.lockedY; // never climb: the hull stays on the waterline
        Vector3d next = am.pivotFromCenter(f.kind, new Vector3d(c.x + dx / dist * move, y, c.z + dz / dist * move), f.theta);
        am.move(world, f, hull, next, f.theta, now);
    }

    /** Pose test of the live world for the hull of this flight (rotation centre at the pose, the height locked on the waterline). */
    private static PoseTest poseTest(World world, AirshipManager am, AirshipManager.Hull hull, AirshipFlight f) {
        double y = Double.isNaN(f.lockedY) ? f.pos.y : f.lockedY;
        int allowed = f.blockedNow;
        return (x, z, th) -> {
            Vector3d pv = am.pivotFromCenter(f.kind, new Vector3d(x, y, z), th);
            return AirshipManager.blocked(world, hull, pv.x, pv.y, pv.z, th, allowed) > allowed;
        };
    }

    /**
     * A turn on the spot toward the waypoint was refused: when the hull is wedged (the turn is blocked from this pose and so is the way
     * ahead) and a few blocks astern clear the turn, the ship backs off at its fixed heading (slide BACK), then turns. Judged at most
     * every BACK_CHECK_MS, twice per turn. Nothing found: the old course (a new search, then the rescue). Never throws.
     */
    private static void backOffIfWedged(World world, AirshipManager am, AirshipManager.Hull hull, AirshipFlight f, ShuttleState st, int[] wp,
                                        long now) {
        try {
            if (st.backOffs >= MAX_BACKOFFS || st.tripBackOffs >= BACK_TRIP_MAX || now < st.backCheckMs) {
                return;
            }
            st.backCheckMs = now + BACK_CHECK_MS;
            Vector3d c = am.centerWorld(f.kind, f.pos, f.theta);
            double remaining = remaining(st.waypoints, st.index, c.x, c.z);
            if (!backOffAllowed(st.tripBackOffs, c.x, c.z, st.hasLastBack, st.lastBackX, st.lastBackZ, st.lastBackRemaining, remaining)) {
                return; // too close to the previous back-off with no progress since: the old course (search, then rescue)
            }
            PoseTest test = poseTest(world, am, hull, f);
            double target = targetHeading(c.x, c.z, wp);
            if (!wedged(test, c.x, c.z, f.theta, target)) {
                return;
            }
            double k = backOff(test, c.x, c.z, f.theta, target);
            if (k < 0) {
                LOGGER.at(Level.WARNING).log("Boat %s: hull stuck at (%.1f, %.1f), no way to back up", f.id, c.x, c.z);
                return;
            }
            st.backX = c.x + Math.sin(f.theta) * k;
            st.backZ = c.z + Math.cos(f.theta) * k;
            st.backOffs++;
            st.tripBackOffs++;
            st.hasLastBack = true;
            st.lastBackX = c.x;
            st.lastBackZ = c.z;
            st.lastBackRemaining = remaining;
            st.backRefused = 0;
            st.refusedSteps = 0;
            st.slide = ShuttleState.Slide.BACK;
            f.yawRate = 0;
            f.yawAcc = 0;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat %s: backing up a stuck hull failed", f.id);
            Telemetry.error("transit", e, Telemetry.kindId(f.kind), st.phase.name());
        }
    }

    /**
     * Scans the leg ahead (at most every SCAN_MS) and shifts sideways before contact: a detour point is inserted before the current
     * waypoint. Runs on every leg, the last one included (poses near the last point are left out, see END_GUARD), but not while turning,
     * sliding or rerouting. No free offset (or too many detours): an early reroute that avoids
     * the cells in the way. Returns true when the boat must hold still this tick (checked on every tick). Never throws.
     */
    private static boolean lookAhead(World world, AirshipManager am, AirshipManager.Hull hull, AirshipFlight f, ShuttleState st,
                                     Vector3d c, long now) {
        try {
            if (st.rerouting) {
                return false;
            }
            if (now < st.scanMs) {
                return now < st.holdUntilMs; // an obstacle is near and the detour is still searched: hold on every tick
            }
            st.scanMs = now + SCAN_MS;
            st.holdUntilMs = 0;
            List<int[]> wps = st.waypoints;
            int last = wps.size() - 1;
            PoseTest test = poseTest(world, am, hull, f);
            int[] wp = wps.get(Math.min(st.index, last));
            double[] hit = blockedAhead(test, c.x, c.z, wp, st.index < last ? wps.get(st.index + 1) : null);
            if (hit == null) {
                st.shiftTry = 0;
                return false;
            }
            int tries = 0;
            while (tries++ < TRIES_PER_SCAN && st.shiftTry < MAX_SHIFT_TRIES && st.shifts < MAX_SHIFTS) {
                int n = st.shiftTry++;
                double[] d = detour(test, c.x, c.z, f.theta, wp, hit[0], n);
                if (d != null) {
                    int[] col = {(int) Math.floor(d[0]), (int) Math.floor(d[1])};
                    List<int[]> nl = new java.util.ArrayList<>(wps);
                    nl.add(Math.min(st.index, last), col);
                    st.waypoints = nl;
                    st.preparedFor = nl;
                    st.detourKeys.add(WaterRoute.columnKey(col[0], col[1]));
                    st.shifts++;
                    st.shiftTry = 0;
                    st.turning = true;
                    return true;
                }
            }
            if (st.shiftTry >= MAX_SHIFT_TRIES || st.shifts >= MAX_SHIFTS) {
                return earlyReroute(world, am, hull, f, st, hit);
            }
            if (hit[0] <= IMMINENT) {
                st.holdUntilMs = st.scanMs;
                return true;
            }
            return false;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat %s: obstacle anticipation failed", f.id);
            return false;
        }
    }

    /** No detour is free: asks a new search that avoids the blocking cell, before any contact. */
    private static boolean earlyReroute(World world, AirshipManager am, AirshipManager.Hull hull, AirshipFlight f, ShuttleState st,
                                     double[] hit) {
        if (st.reroutes >= MAX_REROUTES || st.router == null) {
            st.shiftTry = 0; // enough tries: the boat goes on and the watchdog takes over on contact
            return false;
        }
        double y = Double.isNaN(f.lockedY) ? f.pos.y : f.lockedY;
        Vector3d pv = am.pivotFromCenter(f.kind, new Vector3d(hit[1], y, hit[2]), hit[3]);
        int[] cell = AirshipManager.firstBlockingCell(world, hull, pv.x, pv.y, pv.z, hit[3], f.blockedNow);
        if (cell != null) {
            st.avoid.add(WaterRoute.columnKey(cell[0], cell[2]));
        }
        st.reroutes++;
        st.avoidHold = true;
        st.shiftTry = 0;
        st.shifts = 0;
        reroute(world, f, st, false);
        return true;
    }

    /** One tick of the back-off slide: the centre goes to the point a few blocks astern that frees a wedged turn, heading fixed, then it turns again. */
    private static void slide(Store<EntityStore> store, World world, AirshipManager am, AirshipManager.Hull hull, AirshipFlight f,
                              ShuttleState st, Vector3d c, double dt, long now) {
        f.yawRate = 0;
        f.yawAcc = 0;
        double dx = st.backX - c.x;
        double dz = st.backZ - c.z;
        double dist = Math.hypot(dx, dz);
        if (dist <= BERTH_RADIUS) {
            st.slide = ShuttleState.Slide.NONE;
            st.turning = true; // turn again where the ship was wedged
            return;
        }
        double speed = slideSpeed(dist, BalloonManager.defaultHorizontalSpeed(world, store));
        double move = hop(poseTest(world, am, hull, f), c.x, c.z, dx / dist, dz / dist, f.theta, Math.min(speed * dt, dist), dist);
        double y = Double.isNaN(f.lockedY) ? f.pos.y : f.lockedY;
        Vector3d next = am.pivotFromCenter(f.kind, new Vector3d(c.x + dx / dist * move, y, c.z + dz / dist * move), f.theta);
        boolean refused = am.move(world, f, hull, next, f.theta, now);
        // Backing off counts as progress only while the hull moves: refused steps end it, the watchdog goes on from there.
        st.backRefused = refused ? st.backRefused + 1 : 0;
        if (st.backRefused >= BACK_REFUSALS) {
            st.slide = ShuttleState.Slide.NONE;
            st.turning = true;
            LOGGER.at(Level.WARNING).log("Boat %s: backing up refused by the hull, abandoned", f.id);
        }
    }

    /** Centre on the last waypoint: turn around it to the goal heading (none: keep it), then docked. */
    private static void berth(World world, AirshipManager am, AirshipManager.Hull hull, AirshipFlight f, ShuttleState st, double dt,
                              long now) {
        double goal = st.goalTheta;
        double err = Double.isNaN(goal) ? 0 : AirshipMath.wrapPi(goal - f.theta);
        if (Math.abs(err) > 1e-4) {
            AirshipAutopilot.yawStep(world, am, hull, f, err, dt, now); // the centre stays where it is
            return;
        }
        f.yawRate = 0;
        f.yawAcc = 0;
        dock(f, st, now);
    }

    private static void dock(AirshipFlight f, ShuttleState st, long now) {
        f.yawRate = 0;
        f.yawAcc = 0;
        if (st.nav != null) {
            ShuttleNav.stop(st); // the navigation ends
        }
        st.setPhase(ShuttleState.Phase.DOCKED, now);
        ShuttleState.Listener l = st.listener;
        if (l != null) {
            try {
                l.onArrived(f);
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Boat: arrival handling failed");
                Telemetry.error("transit", e, Telemetry.kindId(f.kind), st.phase.name());
            }
        }
    }

    /**
     * A new waypoint list starts a new manoeuvre: the back-off slide and the per-turn counters are reset (the per-trip count,
     * tripBackOffs, goes on across lists).
     */
    private static void newList(ShuttleState st, List<int[]> wps) {
        st.preparedFor = wps;
        st.slide = ShuttleState.Slide.NONE;
        st.backOffs = 0;
        st.backCheckMs = 0;
        st.captureHoldMs = 0;
    }

    /** Travel window: speed, moving and turn of the last 250 ms, for the thrust models and the wheels. Nothing is burnt. */
    private static void window(AirshipManager am, AirshipFlight f, ShuttleState st, long now) {
        if (now - st.windowMs < WINDOW_MS) {
            return;
        }
        double seconds = (now - st.windowMs) / 1000.0;
        f.travelSpeed = Math.hypot(f.pos.x - st.windowX, f.pos.z - st.windowZ) / seconds;
        f.windowTurn = headingChange(st.windowTheta, f.theta);
        st.windowMs = now;
        st.windowX = f.pos.x;
        st.windowZ = f.pos.z;
        st.windowTheta = f.theta;
        f.moving = f.travelSpeed > am.fuelMoveMin && st.slide == ShuttleState.Slide.NONE; // the wheels of a slide are set by PaddleWheels
        f.burning = f.moving;
        f.reversing = false; // the boat always sails bow first
    }

    static void markProgress(AirshipFlight f, ShuttleState st, long now) {
        st.progressX = f.pos.x;
        st.progressZ = f.pos.z;
        st.progressTheta = f.theta;
        st.lastProgressMs = now;
    }

    /** Blocked hull: a new search after 5 s without progress (twice at most), the rescue after 30 s. */
    private static void watchdog(Store<EntityStore> store, World world, AirshipFlight f, ShuttleState st, long now) {
        double moved = Math.abs(f.pos.x - st.progressX) + Math.abs(f.pos.z - st.progressZ);
        if (st.slide == ShuttleState.Slide.BACK && moved > PROGRESS_MOVE) {
            markProgress(f, st, now); // the back-off keeps the watchdog quiet while the hull moves, and never gives the reroutes back
            return;
        }
        if (moved > PROGRESS_MOVE || headingChange(st.progressTheta, f.theta) > Math.toRadians(1)) {
            markProgress(f, st, now);
            st.reroutes = 0;
            return;
        }
        long stuck = now - st.lastProgressMs;
        if (stuck >= RESCUE_AFTER_MS) {
            LOGGER.at(Level.WARNING).log("Boat %s: no progress for %d s", f.id, stuck / 1000);
            rescue(store, f, st);
            return;
        }
        if (stuck >= REROUTE_AFTER_MS && !st.rerouting && st.reroutes < MAX_REROUTES && st.router != null) {
            st.reroutes++;
            reroute(world, f, st, true);
        }
    }

    /** New path for this state: the local pilot searches again, else its router (voyage to a plain point). */
    static void reroute(World world, AirshipFlight f, ShuttleState st, boolean stuck) {
        if (st.nav != null) {
            ShuttleNav.requestSearch(f, st, stuck); // the local pilot searches again
            return;
        }
        ShuttleState.Router r = st.router;
        if (r == null) {
            LOGGER.at(Level.WARNING).log("Boat %s: no new route possible, no router", f.id);
            return;
        }
        r.reroute(world, f, st, stuck);
    }

    /**
     * Sets a new phase after the boat was held (a back-off point reached): it aims again at its waypoint and the watchdog starts from
     * now (the time spent holding is not counted as being stuck).
     */
    static void resume(AirshipFlight f, ShuttleState st, ShuttleState.Phase phase, long now) {
        st.setPhase(phase, now);
        st.turning = true;
        markProgress(f, st, now);
    }

    /**
     * The boat cannot go on: the listener's rescue, else the flight is put down where it is. Once per flight. Never throws.
     */
    static void rescue(Store<EntityStore> store, AirshipFlight f, ShuttleState st) {
        if (st == null || st.rescued) {
            return;
        }
        st.rescued = true;
        ShuttleState.Listener l = st.listener;
        try {
            if (l != null) {
                l.onRescue(f);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat: rescue failed");
            Telemetry.error("transit", e, Telemetry.kindId(f.kind), st.phase.name());
        }
        AirshipManager am = AirshipManager.get();
        if (am.isActive(f)) {
            // No listener, or it did not end the flight: the flight never stays registered after a rescue.
            if (f.voyage != null && f.voyage.backoff != null) {
                // A voyage backing off: the listener sent it to its next back-off point (or it keeps trying where it is), no landing here.
                LOGGER.at(Level.WARNING).log("Voyage %s: rescue during the fallback, no placement on the spot", f.id);
            } else if (!f.landing && !am.landImmediately(f)) {
                // A landing the listener started (AirshipAutopilot.stop) is left to its retries; the voyage step keeps trying otherwise.
                LOGGER.at(Level.WARNING).log("Voyage %s: rescue, placement on the spot not possible for now", f.id);
            }
        }
    }

    // ------------------------------------------------------------------ route helpers (pure, tested in TransitTests)

    /** Length of a polyline of columns {x, z}. */
    static double pathLength(List<int[]> pts) {
        double l = 0;
        for (int i = 1; i < pts.size(); i++) {
            l += Math.hypot(pts.get(i)[0] - pts.get(i - 1)[0], pts.get(i)[1] - pts.get(i - 1)[1]);
        }
        return l;
    }

    /** Route length left from the point (x, z) through the centre of waypoint index, then along the waypoints to the last one. */
    static double remaining(List<int[]> pts, int index, double x, double z) {
        if (pts.isEmpty()) {
            return 0;
        }
        int i = Math.min(Math.max(index, 0), pts.size() - 1);
        double l = Math.hypot(pts.get(i)[0] + 0.5 - x, pts.get(i)[1] + 0.5 - z);
        return l + pathLength(pts.subList(i, pts.size()));
    }
}
