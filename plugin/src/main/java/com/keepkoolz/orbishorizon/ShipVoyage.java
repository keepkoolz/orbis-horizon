package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Steamboat voyages with the NPC pilot: destinations (stops and reached boat stations), the corridor planned before the departure (the
 * path of the water log) and the sailing itself: {@link ShuttleNav} runs the {@link LocalNav} pilot along the corridor and
 * {@link BoatAutopilot} follows its paths with the voyage's {@link ShuttleState}. The landing, the retries and the incidents are those
 * of the airship voyage (VoyageState, AirshipAutopilot.stop).
 */
final class ShipVoyage {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Blocks sailed between two points of the track of a voyage. The track is not capped: one point per 48 blocks of a voyage that is bounded by its destination and its watchdogs. */
    static final double TRACK_STEP = 48.0;
    /** Log cells (2 blocks each) between two points of a corridor taken from the water log: 48 blocks. */
    static final int CORRIDOR_CELLS = 24;

    private ShipVoyage() {
    }

    // ------------------------------------------------------------------ destinations (pure)

    /** Destinations of a boat: its stops then its reached stations still in the network, farther than WaterLog.DEST_MIN, each group by distance. x, z = rotation centre target. */
    static List<VoyagePlanner.Destination> destinations(WaterLog w, List<TransitNetwork.Station> boatStations, double fromX, double fromZ,
                                                        Function<TransitNetwork.Station, double[]> pierAndZone) {
        Set<WaterLog.Reached> existing = new HashSet<>();
        for (TransitNetwork.Station s : boatStations) {
            existing.add(new WaterLog.Reached(s.origin.x, s.origin.y, s.origin.z));
        }
        w.dropReachedNotIn(existing);
        List<VoyagePlanner.Destination> stops = new ArrayList<>();
        for (WaterLog.Stop st : w.stops()) {
            if (Math.hypot(st.cx() - fromX, st.cz() - fromZ) >= WaterLog.DEST_MIN) {
                stops.add(new VoyagePlanner.Destination(st.name(), VoyagePlanner.Kind.STOP, st.cx(), st.cz(), st.y()));
            }
        }
        List<VoyagePlanner.Destination> stations = new ArrayList<>();
        for (TransitNetwork.Station s : boatStations) {
            if (!w.reached().contains(new WaterLog.Reached(s.origin.x, s.origin.y, s.origin.z))) {
                continue;
            }
            double[] pz = pierAndZone.apply(s);
            int[] t = pz != null ? w.stationTarget(pz[0], pz[1], pz[2], pz[3]) : null;
            if (t != null && Math.hypot(t[0] - fromX, t[1] - fromZ) >= WaterLog.DEST_MIN) {
                stations.add(new VoyagePlanner.Destination(s.name, VoyagePlanner.Kind.STATION, t[0], t[1], StationGeometry.padHeight(s)));
            }
        }
        Comparator<VoyagePlanner.Destination> near = Comparator.comparingDouble(d -> Math.hypot(d.x() - fromX, d.z() - fromZ));
        stops.sort(near);
        stations.sort(near);
        List<VoyagePlanner.Destination> out = new ArrayList<>(stops);
        out.addAll(stations);
        return out;
    }

    /** Target centre column and heading of a destination: a stop gives (cx, cz) and its rotation; a station gives WaterLog.stationTarget and NaN. Null if none. */
    static double[] goalOf(WaterLog w, VoyagePlanner.Destination d, TransitNetwork.Station station, double[] pierAndZone) {
        if (w == null || d == null) {
            return null;
        }
        if (d.kind() == VoyagePlanner.Kind.STOP) {
            for (WaterLog.Stop st : w.stops()) {
                if (st.name().equals(d.name())) {
                    return new double[] {st.cx(), st.cz(), st.rotation().getRadians()};
                }
            }
            return null;
        }
        if (d.kind() == VoyagePlanner.Kind.STATION && station != null && pierAndZone != null) {
            int[] t = w.stationTarget(pierAndZone[0], pierAndZone[1], pierAndZone[2], pierAndZone[3]);
            return t != null ? new double[] {t[0], t[1], Double.NaN} : null;
        }
        return null;
    }

    /** {pierX, pierZ, zoneCx, zoneCz} of a boat station. */
    static double[] pierAndZone(TransitNetwork.Station s) {
        Vector3d p = StationMarkerProvider.markerPoint(s);
        StationZone.Zone z = StationZone.zoneOf(s);
        return new double[] {p.x, p.z, z.cx(), z.cz()};
    }

    /** Sets the {dest} parameter of a chat line: "Stop N" for a stop, the plain name otherwise (marker, station). */
    static Message withDest(Message m, VoyagePlanner.Kind kind, String name) {
        return kind == VoyagePlanner.Kind.STOP ? m.param("dest", Texts.t("crew.stop.name").param("n", name)) : m.param("dest", name);
    }

    /** Log cells within WaterRoute.CLEARANCE blocks of these world columns (WaterRoute.columnKey): a reroute on the log avoids them. */
    static Set<Long> cellsNear(Set<Long> columns) {
        Set<Long> out = new HashSet<>();
        int c = WaterRoute.CLEARANCE;
        for (long k : columns) {
            int x = (int) (k >> 32);
            int z = (int) k;
            for (int gx = WaterLog.gridOf(x - c); gx <= WaterLog.gridOf(x + c); gx++) {
                for (int gz = WaterLog.gridOf(z - c); gz <= WaterLog.gridOf(z + c); gz++) {
                    double cx = gx * WaterRoute.GRID + WaterRoute.GRID / 2.0;
                    double cz = gz * WaterRoute.GRID + WaterRoute.GRID / 2.0;
                    if (Math.hypot(cx - (x + 0.5), cz - (z + 0.5)) <= c) {
                        out.add(WaterLog.cell(gx, gz));
                    }
                }
            }
        }
        return out;
    }

    /** Adds the column (x, z) to the track when it is the first or at least TRACK_STEP blocks from the last one. True when added. Pure. */
    static boolean noteTrack(List<int[]> track, double x, double z) {
        int[] last = track.isEmpty() ? null : track.get(track.size() - 1);
        if (last != null && Math.hypot(x - last[0], z - last[1]) < TRACK_STEP) {
            return false;
        }
        track.add(new int[] {(int) Math.floor(x), (int) Math.floor(z)});
        return true;
    }

    /** Corridor of a path of the water log: one point every CORRIDOR_CELLS cells (48 blocks), first and last points kept. Pure. */
    static List<int[]> corridorFromLog(List<int[]> logPath) {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < logPath.size(); i++) {
            if (i % CORRIDOR_CELLS == 0 || i == logPath.size() - 1) {
                out.add(new int[] {logPath.get(i)[0], logPath.get(i)[1]});
            }
        }
        return out;
    }

    /**
     * Corridor from a column to a goal column on the path of the water log (avoiding these log cells). Null when the log has no path.
     */
    static List<int[]> corridorNow(WaterLog log, Set<Long> avoidCells, int fromX, int fromZ, int goalX, int goalZ) {
        if (log == null) {
            return null;
        }
        List<int[]> path = log.path(fromX, fromZ, goalX, goalZ, avoidCells);
        return path.isEmpty() ? null : corridorFromLog(path);
    }

    // ------------------------------------------------------------------ planning (world thread)

    /** The corridor of a planned voyage, or the refusal that says why there is none. */
    record Planned(List<int[]> corridor, Message refusal) {}

    /** Corridor of a boat to a destination, taken from its water log, or the pilot's "crew.voyage.noRoute" when the log has no path. World thread. */
    static Planned plan(World world, BalloonRegistry.Entry e, VoyagePlanner.Destination d) {
        CrewRecord crew = e != null ? e.crew() : null;
        try {
            Deployables.Kind kind = Deployables.get(e.kind());
            AirshipManager am = AirshipManager.get();
            Vector3i origin = new Vector3i(e.x(), e.y(), e.z());
            Vector3d pivot = am.parkedPivot(kind, origin, e.rotation());
            Vector3d c = am.centerWorld(kind, pivot, e.rotation().getRadians());
            WaterLog w = e.water() != null ? e.water().copy() : new WaterLog();
            TransitNetwork.Station station = null;
            if (d.kind() == VoyagePlanner.Kind.STATION) {
                TransitNetwork.Station s = TransitNetwork.get().byNameWithQuay(world.getName(), d.name());
                station = s != null && Deployables.BOAT_STATION_KIND.equals(s.kind) ? s : null;
            }
            double[] goal = goalOf(w, d, station, station != null ? pierAndZone(station) : null);
            if (goal == null) {
                return new Planned(null, Texts.pilot("crew.voyage.noRoute", crew));
            }
            List<int[]> corridor = corridorNow(w, Set.of(), (int) Math.floor(c.x), (int) Math.floor(c.z), (int) Math.floor(goal[0]),
                    (int) Math.floor(goal[1]));
            return corridor != null ? new Planned(corridor, null) : new Planned(null, Texts.pilot("crew.voyage.noRoute", crew));
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Boat voyage: cannot compute corridor");
            Telemetry.error("boat.corridor", ex, e != null ? e.kind() : null, "plan");
            return new Planned(null, Texts.pilot("crew.voyage.noRoute", crew));
        }
    }

    // ------------------------------------------------------------------ sailing

    /**
     * Builds the ShuttleState of a departure: the corridor the local pilot follows (its last point is the goal column), goalTheta,
     * router, listener. The waypoints are one point on the boat until the pilot gives its first path.
     */
    static ShuttleState sailing(AirshipFlight f, List<int[]> corridor, double goalTheta) {
        Vector3d c = AirshipManager.get().centerWorld(f.kind, f.pos, f.theta);
        List<int[]> stub = List.of(new int[] {(int) Math.floor(c.x), (int) Math.floor(c.z)});
        ShuttleState st = new ShuttleState(stub, ShuttleState.Phase.SAIL, System.currentTimeMillis());
        int[] goal = corridor.get(corridor.size() - 1);
        startNav(f, st, goal[0], goal[1], corridor);
        st.track = new ArrayList<>(List.of(new int[] {stub.get(0)[0], stub.get(0)[1]})); // starts at the departure column
        st.goalTheta = goalTheta;
        st.router = ShipVoyage::reroute;
        st.listener = new ShuttleState.Listener() {
            @Override
            public void onArrived(AirshipFlight fl) {
                VoyageState v = fl.voyage;
                if (v == null) {
                    return;
                }
                if (v.backoff != null) {
                    // A back-off point is reached: try to land here (no arrival announced).
                    v.phase = VoyageState.Phase.STOPPING;
                    v.retries = 0;
                    AirshipManager.get().startLanding(fl, false);
                    return;
                }
                v.arrived = true;
                v.phase = VoyageState.Phase.ARRIVE;
                v.progressMs = 0;
                AirshipManager.get().startLanding(fl, false);
            }

            @Override
            public void onRescue(AirshipFlight fl) {
                VoyageState v = fl.voyage;
                if (v != null && v.backoff != null) {
                    backOff(fl); // blocked on the way back: the next point
                    return;
                }
                AirshipAutopilot.stop(fl, "crew.voyage.blocked");
            }
        };
        return st;
    }

    /** Landing refusals at a back-off point before the next one is tried. */
    static final int BACKOFF_RETRIES = 3;

    /**
     * Back-off points of a boat whose landing never fits, nearest first: the waypoints already sailed (before index, in reverse order),
     * then the column where it was moored at departure (known to fit). Consecutive duplicates are dropped. Pure.
     */
    static List<int[]> backoffPoints(List<int[]> waypoints, int index, int[] home) {
        List<int[]> out = new ArrayList<>();
        for (int i = Math.min(index, waypoints.size()) - 1; i >= 0; i--) {
            add(out, waypoints.get(i));
        }
        if (home != null) {
            add(out, home);
        }
        return out;
    }

    private static void add(List<int[]> out, int[] p) {
        int[] last = out.isEmpty() ? null : out.get(out.size() - 1);
        if (last == null || last[0] != p[0] || last[1] != p[1]) {
            out.add(new int[] {p[0], p[1]});
        }
    }

    /** A "no mooring fits" line is logged once, then at most this often. */
    static final long NO_MOORING_LOG_MS = 60_000L;

    /** What a boat does when the landing did not fit at its current back-off point. */
    enum BackoffAction { SAIL_BACK, RELEASE_RIDERS, KEEP_TRYING }

    /** A point left: sail back to it; none left: release the riders once, then keep trying alone. Pure. */
    static BackoffAction backoffAction(boolean pointLeft, boolean ridersReleased) {
        if (pointLeft) {
            return BackoffAction.SAIL_BACK;
        }
        return ridersReleased ? BackoffAction.KEEP_TRYING : BackoffAction.RELEASE_RIDERS;
    }

    /**
     * No landing fits here: the boat sails back to the next back-off point (built on the first call from its route and its departure
     * point) and tries to land there. The flight is never ended. With no point left (the departure point may be taken since), the
     * riders, captain included, are put on the surface next to their seat with the pilot's line, the captain's map is taken back,
     * and the boat stays a pilotless flight that keeps trying to land where it is. Never throws.
     */
    static void backOff(AirshipFlight f) {
        VoyageState v = f.voyage;
        ShuttleState st = v != null ? v.water : null;
        if (st == null) {
            return;
        }
        try {
            if (v.backoff == null) {
                v.backoff = new java.util.ArrayDeque<>(backoffPoints(st.track != null ? st.track : List.of(), st.track != null ? st.track.size() : 0, v.homeColumn));
            } else if (!v.backoff.isEmpty()) {
                v.backoff.pollFirst(); // the current point did not fit
            }
            v.retries = 0;
            int[] p = v.backoff.peekFirst();
            BackoffAction action = backoffAction(p != null, v.ridersReleased);
            if (action != BackoffAction.SAIL_BACK) {
                v.phase = VoyageState.Phase.STOPPING;
                v.stopped = true; // nobody aboard to tell: no later stop line
                long now = System.currentTimeMillis();
                if (v.noMooringLogMs == 0 || now - v.noMooringLogMs >= NO_MOORING_LOG_MS) {
                    v.noMooringLogMs = now;
                    LOGGER.at(Level.WARNING).log("Boat voyage %s: no fallback point left, retrying on the spot", f.id);
                }
                if (action == BackoffAction.RELEASE_RIDERS) {
                    releaseRiders(f, v);
                }
                return;
            }
            boolean home = v.homeColumn != null && p[0] == v.homeColumn[0] && p[1] == v.homeColumn[1] && v.backoff.size() == 1;
            ShuttleNav.stop(st); // the back-off leg is a fixed point: the pilot sails it as a plain route (a reroute starts a pilot again)
            st.waypoints = new ArrayList<>(List.of(new int[] {p[0], p[1]}));
            st.index = 0;
            st.goalTheta = home ? v.homeTheta : Double.NaN;
            st.preparedFor = null;
            st.detourKeys.clear();
            st.shifts = 0;
            st.shiftTry = 0;
            st.reroutes = 0;
            st.rescued = false;
            st.rerouting = false;
            BoatAutopilot.resume(f, st, ShuttleState.Phase.SAIL, System.currentTimeMillis());
            v.phase = VoyageState.Phase.CRUISE;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat voyage: fallback not possible");
            Telemetry.error("airship.autopilot", e, Telemetry.kindId(f.kind), "backoff");
        }
    }

    /** No mooring fits anywhere: the pilot's line, the captain's map taken back, every rider put on the surface next to his seat. */
    private static void releaseRiders(AirshipFlight f, VoyageState v) {
        v.ridersReleased = true;
        try {
            Store<EntityStore> store = f.world.getEntityStore().getStore();
            AirshipPassengers.tell(store, f, "crew.voyage.cannotMoor");
            for (PlayerRef pr : f.world.getPlayerRefs()) {
                if (pr.getUuid().equals(v.captain)) {
                    CaptainMap.removeAll(store, pr.getReference());
                }
            }
            CaptainMap.forget(v.captain);
            int n = f.riders.size();
            AirshipManager.get().passengers.releaseAll(store, f);
            LOGGER.at(Level.WARNING).log("Boat voyage %s: no docking possible, %d passenger(s) put on the water, the boat stays alone", f.id, n);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat voyage: passengers not released");
            Telemetry.error("airship.autopilot", e, Telemetry.kindId(f.kind), "backoff");
        }
    }

    /**
     * Starts the local pilot of a boat toward a goal column along a corridor: the hull clearances of the steamboat, the corridor traced
     * again from the log when the pilot needs it. The boat holds still until the
     * first path. World thread.
     */
    static void startNav(AirshipFlight f, ShuttleState st, int goalX, int goalZ, List<int[]> corridor) {
        st.navGoal = new int[] {goalX, goalZ};
        st.navReady = false;
        st.navFinal = false;
        st.navActive = false;
        st.nav = new LocalNav(new LocalNav.Corridor() {
            @Override
            public List<int[]> retrace(int fromX, int fromZ) {
                try {
                    return corridorNow(f.water, cellsNear(st.avoid), fromX, fromZ, goalX, goalZ);
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Boat voyage %s: new corridor tracing failed", f.id);
                    Telemetry.error("boat.localnav", e, Telemetry.kindId(f.kind), "retrace");
                    return null;
                }
            }
        }, HullClearance.SHIP, goalX, goalZ);
        st.nav.setCorridor(corridor);
    }

    /**
     * Router of a boat voyage, reached only while it backs off (a voyage with a pilot is handled by BoatAutopilot.reroute): the boat
     * sails a fixed point, so a blocked one gets a pilot toward the current back-off point (log corridor, else a straight one).
     * World thread.
     */
    static void reroute(World world, AirshipFlight f, ShuttleState st, boolean stuck) {
        VoyageState v = f.voyage;
        if (v == null) {
            return;
        }
        try {
            int[] back = v.backoff != null ? v.backoff.peekFirst() : null;
            if (back == null) {
                return;
            }
            Vector3d c = AirshipManager.get().centerWorld(f.kind, f.pos, f.theta);
            int fx = (int) Math.floor(c.x);
            int fz = (int) Math.floor(c.z);
            List<int[]> corridor = corridorNow(f.water, cellsNear(st.avoid), fx, fz, back[0], back[1]);
            if (corridor == null) {
                corridor = List.of(new int[] {fx, fz}, new int[] {back[0], back[1]});
            }
            startNav(f, st, back[0], back[1], corridor);
            ShuttleNav.requestSearch(f, st, stuck);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat voyage %s: new search not possible", f.id);
            Telemetry.error("boat.localnav", e, Telemetry.kindId(f.kind), "reroute");
        }
    }

    /** Notes the boat's centre in the track of the voyage (never throws). */
    private static void recordTrack(AirshipFlight f, ShuttleState st) {
        try {
            if (st.track != null && st.nav != null && f.voyage != null && f.voyage.backoff == null) { // not while backing off: the track is what the back-off walks
                Vector3d c = AirshipManager.get().centerWorld(f.kind, f.pos, f.theta);
                noteTrack(st.track, c.x, c.z);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat voyage %s: travelled route not recorded", f.id);
            Telemetry.error("boat.localnav", e, Telemetry.kindId(f.kind), "track");
        }
    }

    /** One tick of a boat voyage (pilotless flight with voyage.water). Never throws. */
    static void step(Store<EntityStore> store, World world, AirshipFlight f, double dt, long now) {
        VoyageState v = f.voyage;
        if (v == null || v.water == null || f.landing || f.finishing) {
            return;
        }
        try {
            if (v.windowMs == 0) {
                v.windowMs = now;
                v.windowX = f.pos.x;
                v.windowZ = f.pos.z;
                v.windowTheta = f.theta;
            }
            switch (v.phase) {
                case ARRIVE, RETRY, STOPPING -> {
                    f.yawRate = 0;
                    f.yawAcc = 0;
                    if (now >= f.nextLandingRetryMs) {
                        AirshipManager.get().startLanding(f, false); // never a climb: a boat keeps its waterline
                    }
                }
                default -> {
                    v.phase = VoyageState.Phase.CRUISE;
                    if (f.dry && !v.stopped) {
                        AirshipAutopilot.stop(f, "crew.voyage.dry"); // no thrust: the boat does not move off
                        return;
                    }
                    recordTrack(f, v.water);
                    BoatAutopilot.step(store, world, f, v.water, dt, now);
                    if (f.finishing || f.landing) {
                        return;
                    }
                    AirshipAutopilot.fuelWindow(store, AirshipManager.get(), f, v, now);
                    if (f.dry && !v.stopped) {
                        AirshipAutopilot.stop(f, "crew.voyage.dry");
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Boat voyage: error in tick of %s", f.id);
            Telemetry.error("airship.autopilot", e, Telemetry.kindId(f.kind), AirshipAutopilot.phaseOf(f));
        }
    }
}
