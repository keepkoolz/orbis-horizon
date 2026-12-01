package com.keepkoolz.orbishorizon;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.joml.Vector3i;

/**
 * Flight times, links and shortest paths between balloon stations. Pure: works on {@link Node} values, no world access.
 * A leg is flyable when its flight time is at most the given maximum.
 */
final class StationRoutes {

    private StationRoutes() {
    }

    /** Whether a route entry flies over at least one intermediate station (null or empty: an ordinary departure). */
    static boolean hasVia(List<Vector3i> via) {
        return via != null && !via.isEmpty();
    }

    /** Whether the cruise of a route flight must first climb on its last leg (stations were flown over, cruise height not reached). */
    static boolean climbOnLastLeg(boolean routeFlight, boolean cruising, boolean claimed, double y, double cruiseY) {
        return routeFlight && cruising && !claimed && TransitAutopilot.mustClimb(y, cruiseY);
    }

    /** A station as the planner sees it: identity (origin), name, marker point and arrival dock height. */
    record Node(Vector3i origin, String name, double x, double z, int dockY) {
    }

    /** A flyable leg towards the node at {@code index}. */
    record Link(int index, double seconds) {
    }

    /**
     * Result of {@link #plan}. {@code path} goes from the start to the target when found, else to the closest reached node
     * ({@code closest}); {@code closest} is the target when found.
     */
    record Plan(boolean found, List<Integer> path, double totalSeconds, int closest) {
    }

    static Node node(TransitNetwork.Station s) {
        org.joml.Vector3d p = StationGeometry.markerPoint(s);
        return new Node(s.origin, s.name, p.x, p.z, StationQueue.dockOrigin(s).y);
    }

    /**
     * Estimated flight time in seconds, as the autopilot flies it: climb from the departure dock to the cruise height, straight line,
     * descent onto the arrival dock, wait on the pad (DROP_WAIT_SECONDS). The countdown at the quay, obstacles and holding are not
     * counted. Pure, pinned by TransitTests.compassAndTrip.
     */
    static double tripSeconds(int fromDockY, int toDockY, double horizontal, double hSpeed, double vSpeed) {
        double cruise = TransitAutopilot.cruiseY(fromDockY, toDockY);
        return (cruise - fromDockY) / vSpeed + horizontal / hSpeed + (cruise - toDockY) / vSpeed + TransitConstants.DROP_WAIT_SECONDS;
    }

    static double tripSeconds(Node a, Node b, double hSpeed, double vSpeed) {
        double dx = b.x() - a.x();
        double dz = b.z() - a.z();
        return tripSeconds(a.dockY(), b.dockY(), Math.sqrt(dx * dx + dz * dz), hSpeed, vSpeed);
    }

    /** The candidates whose balloon trip from {@code self} takes at most {@code maxSeconds}, in the given order. */
    static List<TransitNetwork.Station> withinReach(List<TransitNetwork.Station> candidates, TransitNetwork.Station self,
                                                    double maxSeconds, double hSpeed, double vSpeed) {
        List<TransitNetwork.Station> out = new ArrayList<>();
        Node from = node(self);
        for (TransitNetwork.Station s : candidates) {
            if (tripSeconds(from, node(s), hSpeed, vSpeed) <= maxSeconds) out.add(s);
        }
        return out;
    }

    /** Legs from {@code from} (excluded from the result) of at most {@code maxSeconds}, shortest first. */
    static List<Link> links(List<Node> nodes, int from, double maxSeconds, double hSpeed, double vSpeed) {
        List<Link> out = new ArrayList<>();
        Node a = nodes.get(from);
        for (int i = 0; i < nodes.size(); i++) {
            if (i == from) {
                continue;
            }
            double secs = tripSeconds(a, nodes.get(i), hSpeed, vSpeed);
            if (secs <= maxSeconds) {
                out.add(new Link(i, secs));
            }
        }
        out.sort(Comparator.comparingDouble(Link::seconds));
        return out;
    }

    /**
     * Path from {@code from} to {@code to} with the fewest legs, then the least flight time (dense Dijkstra on the pair
     * (legs, seconds), O(N squared), pair times computed on the fly). When {@code to} is out of reach the path ends at the
     * reached node nearest to it in a straight line.
     */
    static Plan plan(List<Node> nodes, int from, int to, double maxSeconds, double hSpeed, double vSpeed) {
        int n = nodes.size();
        int[] hops = new int[n];
        double[] secs = new double[n];
        int[] prev = new int[n];
        boolean[] done = new boolean[n];
        Arrays.fill(hops, Integer.MAX_VALUE);
        Arrays.fill(prev, -1);
        hops[from] = 0;
        while (true) {
            int u = -1;
            for (int i = 0; i < n; i++) {
                if (done[i] || hops[i] == Integer.MAX_VALUE) {
                    continue;
                }
                if (u < 0 || hops[i] < hops[u] || (hops[i] == hops[u] && secs[i] < secs[u])) {
                    u = i;
                }
            }
            if (u < 0 || u == to) {
                break;
            }
            done[u] = true;
            Node a = nodes.get(u);
            for (int v = 0; v < n; v++) {
                if (done[v]) {
                    continue;
                }
                double s = tripSeconds(a, nodes.get(v), hSpeed, vSpeed);
                if (s > maxSeconds) {
                    continue;
                }
                int h = hops[u] + 1;
                double t = secs[u] + s;
                if (h < hops[v] || (h == hops[v] && t < secs[v])) {
                    hops[v] = h;
                    secs[v] = t;
                    prev[v] = u;
                }
            }
        }
        boolean found = hops[to] != Integer.MAX_VALUE;
        int end = to;
        if (!found) {
            Node target = nodes.get(to);
            double best = Double.MAX_VALUE;
            end = from;
            for (int i = 0; i < n; i++) {
                if (hops[i] == Integer.MAX_VALUE) {
                    continue;
                }
                double dx = nodes.get(i).x() - target.x();
                double dz = nodes.get(i).z() - target.z();
                double d = dx * dx + dz * dz;
                if (d < best) {
                    best = d;
                    end = i;
                }
            }
        }
        List<Integer> path = new ArrayList<>();
        for (int i = end; i >= 0; i = prev[i]) {
            path.add(0, i);
        }
        return new Plan(found, path, secs[end], end);
    }

    /**
     * Rank of the first leg (0 = first pair) of {@code steps} (origins) that no longer holds: an end missing from
     * {@code current} or a flight time over {@code maxSeconds}. -1 when the whole route holds. Identity is the origin, so a
     * renamed station still counts.
     */
    static int brokenStep(Map<Vector3i, Node> current, List<Vector3i> steps, double maxSeconds, double hSpeed, double vSpeed) {
        for (int i = 0; i + 1 < steps.size(); i++) {
            Node a = current.get(steps.get(i));
            Node b = current.get(steps.get(i + 1));
            if (a == null || b == null || tripSeconds(a, b, hSpeed, vSpeed) > maxSeconds) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The steps still to fly when the balloon stands at {@code here}: from the current step to the end, only when
     * {@code here} is that step and at least one leg remains. Empty otherwise.
     */
    static List<Vector3i> remainingFrom(DiscoveryStore.Route route, Vector3i here) {
        List<Vector3i> steps = route.steps();
        int done = route.done();
        if (done >= steps.size() - 1 || !steps.get(done).equals(here)) {
            return List.of();
        }
        return steps.subList(done, steps.size());
    }

    /** Whether the remaining steps can be flown now: two stations at least, all present, every leg within reach. */
    static boolean followable(Map<Vector3i, Node> current, List<Vector3i> remaining, double maxSeconds, double hSpeed, double vSpeed) {
        if (remaining.size() < 2) {
            return false;
        }
        for (Vector3i o : remaining) {
            if (!current.containsKey(o)) {
                return false;
            }
        }
        return brokenStep(current, remaining, maxSeconds, hSpeed, vSpeed) == -1;
    }

    /** Whether a balloon at (x, z) has reached the via station at (viaX, viaZ). */
    static boolean viaPassed(double x, double z, double viaX, double viaZ) {
        double dx = x - viaX, dz = z - viaZ;
        return dx * dx + dz * dz <= (double) TransitConstants.VIA_PASS_RADIUS * TransitConstants.VIA_PASS_RADIUS;
    }

    /**
     * Legs done after a flight. {@code flown} is the departure, the stations flown over and the destination. It counts
     * only when it matches the route steps starting at {@code done}, otherwise {@code done} is unchanged.
     */
    static int doneAfterFlight(List<Vector3i> steps, int done, List<Vector3i> flown) {
        if (done >= 0 && !flown.isEmpty() && done + flown.size() <= steps.size()
                && steps.subList(done, done + flown.size()).equals(flown)) {
            return done + flown.size() - 1;
        }
        return done;
    }

    /** The latest of {@code via[0..viaIndex-1]} still in the network, otherwise {@code from}. */
    static Vector3i resumeStation(List<Vector3i> via, int viaIndex, Vector3i from, java.util.function.Predicate<Vector3i> inNetwork) {
        for (int i = Math.min(viaIndex, via.size()) - 1; i >= 0; i--) {
            if (inNetwork.test(via.get(i))) {
                return via.get(i);
            }
        }
        return from;
    }
}
