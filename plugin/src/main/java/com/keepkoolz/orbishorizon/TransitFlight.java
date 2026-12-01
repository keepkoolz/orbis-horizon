package com.keepkoolz.orbishorizon;

/**
 * State of a transit balloon flight (public transport between stations), carried by BalloonFlight.transit. The balloon has no pilot:
 * the server moves it (BalloonManager.tickDriven asks TransitAutopilot for the position, except during APPROACH, which uses the
 * ordinary automatic descent onto the pad).
 */
final class TransitFlight {
    enum Phase { APPROACH, CLIMB, CRUISE, HOLD, DESCEND, DROP, VANISH }

    /** Name of the station the flight started from (for APPROACH, the station whose pad it lands on). */
    final String from;
    /** Name of the destination station, null for a balloon that only climbs and vanishes. */
    volatile String to;
    volatile Phase phase;
    /** Index among the arrivals waiting at the same quay. */
    volatile int holdIndex;
    volatile long phaseSinceMs;
    /** Last time the balloon moved forward (rescue after TransitConstants.RESCUE_NO_PROGRESS_SECONDS without progress). */
    volatile long lastProgressMs;
    /** Cruise height of the entity origin. */
    volatile double cruiseY;
    /** Height of the entity origin at which a VANISH flight is removed. */
    volatile double vanishY;

    /** Origins of the stations to fly over before the destination, empty for an ordinary flight. */
    volatile java.util.List<org.joml.Vector3i> via = java.util.List.of();
    /** Next station of via to fly over. */
    volatile int viaIndex;
    /** The flight was started by following a kept route: its steps are ticked on arrival. */
    volatile boolean followsRoute;
    /**
     * viaStation, viaStationIndex and viaIndex++ are only written from the world-thread tick (TransitAutopilot.step) and by the reroute
     * (BalloonManager.rerouteTransitTo, also on the world thread), so they need no further synchronisation.
     */
    /** The station of via[viaStationIndex] as resolved last, so the network is searched only when the index changes. */
    private TransitNetwork.Station viaStation;
    private int viaStationIndex = -1;

    /** Next refresh of the passengers' time window (ms), at most once a second. */
    volatile long hudNextMs;
    /** Points (x, z) of via[hudIndex..] still to fly over, resolved when the index or the list changes. World thread only. */
    private java.util.List<double[]> hudPoints = java.util.List.of();
    private java.util.List<org.joml.Vector3i> hudVia;
    private int hudIndex = -1;
    /** Destination station and its dock origin as resolved last for the time window, refreshed when to changes or the station leaves the network. */
    private String hudDest;
    private TransitNetwork.Station hudDestStation;
    private org.joml.Vector3i hudDock;

    /** Destination removed and no station left: the balloon goes straight down to the ground (phase DESCEND without a dock). */
    volatile boolean groundLanding;
    /** The flight holds the destination quay (StationQueue state ARRIVING): it may fly to the pad column and descend. */
    volatile boolean claimed;
    /** Where the balloon was when it started to hold: the holding point is on this side of the pad. */
    volatile org.joml.Vector3d comingFrom;
    /** Next HOLD message (ms). */
    volatile long nextHoldMsgMs;
    /** Last look-ahead obstacle test (ms) and its result. */
    volatile long lastAheadMs;
    volatile boolean aheadBlocked;
    volatile boolean aheadUnloaded;
    /** Start of the wait for unloaded chunks ahead (ms), 0 when not waiting. */
    volatile long chunkWaitSinceMs;
    /** Extent of the flight shape around the origin cell (minX, maxX, minZ, maxZ, minY, maxY, rotated), null until computed. */
    int[] extent;

    TransitFlight(String from, String to, Phase phase, long now) {
        this.from = from;
        this.to = to;
        this.phase = phase;
        this.phaseSinceMs = now;
        this.lastProgressMs = now;
    }

    /** Marks the flight as following a route through these station origins (copied, may be empty). */
    void follow(java.util.List<org.joml.Vector3i> stations) {
        this.via = java.util.List.copyOf(stations);
        this.viaIndex = 0;
        this.followsRoute = true;
    }

    /** The station of via[viaIndex] if it is in the network, null if there is none left or it left the network. */
    TransitNetwork.Station currentVia(String world) {
        int i = viaIndex;
        if (i >= via.size()) {
            return null;
        }
        TransitNetwork.Station c = viaStation;
        if (c != null && viaStationIndex == i && c.inNetwork()) {
            return c;
        }
        TransitNetwork.Station s = TransitNetwork.get().at(world, via.get(i));
        viaStation = s != null && s.inNetwork() ? s : null;
        viaStationIndex = i;
        return viaStation;
    }

    /**
     * Map points (x, z) of the stations of via still to fly over (from viaIndex), those that left the network skipped. Empty once the
     * stations are flown over, and while the flight is not in CRUISE and has not started following them (they are all still to come).
     * The network is only searched when viaIndex or via changes.
     */
    java.util.List<double[]> remainingVia(String world) {
        java.util.List<org.joml.Vector3i> list = via;
        int i = viaIndex;
        if (list != hudVia || i != hudIndex) {
            java.util.List<double[]> out = new java.util.ArrayList<>();
            for (int k = i; k < list.size(); k++) {
                TransitNetwork.Station s = TransitNetwork.get().at(world, list.get(k));
                if (s != null && s.inNetwork()) {
                    org.joml.Vector3d m = StationGeometry.markerPoint(s);
                    out.add(new double[] {m.x, m.z});
                }
            }
            hudPoints = out;
            hudVia = list;
            hudIndex = i;
        }
        return hudPoints;
    }

    /** Dock origin of the destination for the time window, null if there is no destination in the network. The network is only searched on a change. */
    org.joml.Vector3i hudDock(String world) {
        String to = this.to;
        if (to == null) {
            return null;
        }
        TransitNetwork.Station c = hudDestStation;
        if (c != null && to.equals(hudDest) && c.inNetwork()) {
            return hudDock;
        }
        TransitNetwork.Station s = TransitNetwork.get().byNameWithQuay(world, to);
        hudDest = to;
        hudDestStation = s;
        hudDock = s != null ? StationQueue.dockOrigin(s) : null;
        return hudDock;
    }

    void setPhase(Phase p, long now) {
        this.phase = p;
        this.phaseSinceMs = now;
        this.lastProgressMs = now;
    }
}
