package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The map page of the explorer's journal: the known balloon stations as named clickable dots over both pages, the known villages
 * and hamlets as named landmarks that cannot be clicked and play no part in routes, and a second view with the links of a
 * chosen station or the kept route. The rules that read a forged click and the choice of the landmarks are pure and pinned by
 * TransitTests.
 */
final class JournalMap {

    private static final com.hypixel.hytale.logger.HytaleLogger LOGGER = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
    private static final int DOT_SIZE = 2 * StationMapView.DOT_RADIUS;
    private static final int DASH_SIZE = 3;
    /** Size of the ring around the dot of the station the player stands in (a 48 x 48 pixel texture). */
    private static final int HERE_SIZE = 24;
    /** Size of the landmark of a village or a hamlet (a 48 x 48 pixel texture). */
    private static final int LANDMARK_SIZE = 24;
    /** Extra pixels of a name box over its estimated width, so that a font wider than the estimate is not cut. */
    private static final int LABEL_SLACK = 6;
    /** Links of the selected station drawn and listed, the nearest first. */
    static final int MAX_LINKS_SHOWN = 40;
    /** Dashes sent to the client for the whole map. */
    static final int DASH_BUDGET = 300;

    private JournalMap() {
    }

    /** What the player picked on the map, kept by the page in memory only. */
    static final class Selection {
        /** Departure chosen, null when none. */
        Vector3i first;
        /** Path (origins) to the closest reachable station after a plan that found no route, null otherwise. */
        List<Vector3i> failedPath;
        /** Closest reachable station of that plan. */
        Vector3i failedClosest;
        /** True for the route view, false for the map view. */
        boolean routeView;

        void reset() {
            first = null;
            failedPath = null;
            failedClosest = null;
            routeView = false;
        }
    }

    /** Balloon stations of the world that the player knows (discovered by him or shared). */
    static List<TransitNetwork.Station> knownBalloonStations(String world, UUID player) {
        List<TransitNetwork.Station> out = new ArrayList<>();
        for (TransitNetwork.Station s : TransitNetwork.get().stations(world, Deployables.STATION_KIND)) {
            if (KnownStations.get().known(world, player, new SkyLog.Reached(s.origin.x, s.origin.y, s.origin.z))) {
                out.add(s);
            }
        }
        return out;
    }

    /** A village or a hamlet drawn on the map: its kind ("village" or "hamlet") and a node at its centre. */
    record Landmark(String kind, StationRoutes.Node node) {
    }

    /**
     * Whether a place gets a landmark: it has a place and a name, the player knows it, and its own station is not one of the
     * stations drawn on the map (that dot stands for it). A place without a station, or whose station is not on the map, is shown.
     */
    static boolean placeShown(String name, GeneratedSettlement.Place p, boolean known, Set<Vector3i> mapStations) {
        if (p == null || name == null || !known) {
            return false;
        }
        GeneratedSettlement.Origin st = p.station();
        return st == null || !mapStations.contains(new Vector3i(st.x(), st.y(), st.z()));
    }

    /** The landmarks of the villages and hamlets of the world that the player knows, given the stations drawn on the map. */
    static List<Landmark> landmarks(String world, UUID player, List<StationRoutes.Node> stations) {
        List<Landmark> out = new ArrayList<>();
        Set<Vector3i> mapStations = new HashSet<>();
        for (StationRoutes.Node n : stations) {
            mapStations.add(n.origin());
        }
        KnownSettlements known = KnownSettlements.get();
        boolean sharing = TransitSettings.markerSharing();
        for (VillageLocks.Settlement s : VillageLocks.places(world)) {
            GeneratedSettlement.Place p = s.place;
            String name = s.name;
            if (p == null || name == null) {
                continue;
            }
            if (placeShown(name, p, known.known(world, player, s.id, sharing), mapStations)) {
                out.add(new Landmark(p.kind(), new StationRoutes.Node(new Vector3i(p.x(), p.y(), p.z()), name, p.x() + 0.5, p.z() + 0.5, p.y())));
            }
        }
        return out;
    }

    /** True when the map has something to show: a known balloon station or a landmark. */
    static boolean hasMap(String world, UUID player) {
        List<StationRoutes.Node> stations = nodes(knownBalloonStations(world, player));
        return !stations.isEmpty() || !landmarks(world, player, stations).isEmpty();
    }

    /** The origin written as "x,y,z" when it is one of the known origins, null when malformed or unknown. */
    static Vector3i acceptStation(Set<Vector3i> known, String key) {
        if (key == null) {
            return null;
        }
        String[] parts = key.split(",", -1);
        if (parts.length != 3) {
            return null;
        }
        try {
            Vector3i v = new Vector3i(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()), Integer.parseInt(parts[2].trim()));
            return known.contains(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** True when the step is a leg of the route (0 up to the second to last station). */
    static boolean acceptStep(DiscoveryStore.Route r, int step) {
        return r != null && step >= 0 && step < r.steps().size() - 1;
    }

    /** Legs done after the player ticks a leg: unticking a done leg goes back to it, ticking a pending leg completes up to it. */
    static int toggledDone(int done, int step) {
        return step < done ? step : step + 1;
    }

    /** Dashes per segment: the per segment cap, lowered so that all the segments together stay within the budget. */
    static int perLink(int segments) {
        if (segments <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(StationMapView.MAX_DASHES, DASH_BUDGET / segments));
    }

    static String key(Vector3i o) {
        return o.x + "," + o.y + "," + o.z;
    }

    /** The nodes of the stations, in the order given. */
    static List<StationRoutes.Node> nodes(List<TransitNetwork.Station> stations) {
        List<StationRoutes.Node> out = new ArrayList<>(stations.size());
        for (TransitNetwork.Station s : stations) {
            out.add(StationRoutes.node(s));
        }
        return out;
    }

    static Map<Vector3i, StationRoutes.Node> byOrigin(List<StationRoutes.Node> nodes) {
        Map<Vector3i, StationRoutes.Node> out = new HashMap<>();
        for (StationRoutes.Node n : nodes) {
            out.put(n.origin(), n);
        }
        return out;
    }

    /** Index of the node with this origin, -1 when absent. */
    static int indexOf(List<StationRoutes.Node> nodes, Vector3i origin) {
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).origin().equals(origin)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Fills the map mode of the page, in one of two views kept by the selection: the map over both pages (dots, names, dashes,
     * a caption and a button to the route view) or the route view (links or failure summary on the left
     * page, legs and buttons on the right page). The station list is read once, here.
     */
    static void build(UICommandBuilder cmd, UIEventBuilder events, World world, String worldName, UUID player, DiscoveryStore.Album album,
                      Selection selection, double hSpeed, double vSpeed, double playerX, double playerZ) {
        List<StationRoutes.Node> nodes = nodes(knownBalloonStations(worldName, player));
        List<Landmark> landmarks = landmarks(worldName, player, nodes);
        Map<Vector3i, StationRoutes.Node> current = byOrigin(nodes);
        double maxSeconds = TransitSettings.transitMaxMinutes() * 60.0;
        cmd.set("#BookmarkRow.Visible", true);
        cmd.set("#JournalTitle.Visible", false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Bookmark", EventData.of("Action", "Back"));
        cmd.clear("#MapArea");
        cmd.clear("#MapStamps");
        cmd.clear("#Steps");
        cmd.clear("#Links");

        int firstIdx = selection.first == null ? -1 : indexOf(nodes, selection.first);
        if (firstIdx < 0) {
            selection.first = null;
        }
        DiscoveryStore.Route route = album.route(worldName);
        boolean keptRoute = route != null && route.steps().size() >= 2;
        boolean showable = firstIdx >= 0 || selection.failedPath != null || route != null;
        if (!showable) {
            selection.routeView = false;
        }
        if (selection.routeView) {
            buildRouteView(cmd, events, nodes, current, firstIdx, route, keptRoute, selection, maxSeconds, hSpeed, vSpeed);
        } else {
            buildMapView(cmd, events, world, worldName, nodes, landmarks, current, firstIdx, route, keptRoute, showable, selection, maxSeconds, hSpeed, vSpeed,
                    StationMapView.currentStation(nodes, playerX, playerZ, StationDiscovery.DISCOVERY_RADIUS));
        }
    }

    /** The map over both pages. */
    private static void buildMapView(UICommandBuilder cmd, UIEventBuilder events, World world, String worldName,
                                     List<StationRoutes.Node> nodes, List<Landmark> landmarks, Map<Vector3i, StationRoutes.Node> current,
                                     int firstIdx, DiscoveryStore.Route route, boolean keptRoute, boolean showable, Selection selection, double maxSeconds,
                                     double hSpeed, double vSpeed, int here) {
        cmd.set("#MapSpread.Visible", true);
        cmd.set("#CompassBox #CompassN.Text", Texts.ui("journal.map.compass.n"));
        cmd.set("#CompassBox #CompassE.Text", Texts.ui("journal.map.compass.e"));
        cmd.set("#CompassBox #CompassS.Text", Texts.ui("journal.map.compass.s"));
        cmd.set("#CompassBox #CompassW.Text", Texts.ui("journal.map.compass.w"));
        cmd.set("#RouteButton.Visible", showable);
        if (showable) {
            cmd.set("#RouteButton #RouteButtonLabel.Text", Texts.ui("journal.map.showRoute"));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#RouteButton", EventData.of("Action", "ShowRoute"));
        }
        // Stations first (their indices are the ones of the events and routes), then the landmarks, for drawing only.
        int stationCount = nodes.size();
        List<StationRoutes.Node> all = new ArrayList<>(stationCount + landmarks.size());
        all.addAll(nodes);
        for (Landmark l : landmarks) {
            all.add(l.node());
        }
        // Geographic projection, then points pushed apart so that dots, landmarks and names do not overlap.
        List<String> names = new ArrayList<>(all.size());
        List<Integer> labelWidths = new ArrayList<>(all.size());
        for (StationRoutes.Node n : all) {
            names.add(n.name());
            labelWidths.add(n.name().length() * StationMapView.LABEL_CHAR_WIDTH);
        }
        List<StationMapView.Point> allPoints = StationMapView.spread(
                StationMapView.project(all, StationMapView.MAP_WIDTH, StationMapView.MAP_HEIGHT, StationMapView.MARGIN),
                labelWidths, StationMapView.MAP_WIDTH, StationMapView.MAP_HEIGHT, StationMapView.FORBIDDEN_ZONES);
        List<StationMapView.Point> points = allPoints.subList(0, stationCount);
        appendStamps(cmd, all, allPoints, labelWidths, worldName, world);
        // Which stations stay inked, which dotted segments are drawn.
        Set<Integer> inked = new HashSet<>();
        List<int[]> segments = new ArrayList<>();
        if (firstIdx >= 0) {
            List<StationRoutes.Link> links = StationRoutes.links(nodes, firstIdx, maxSeconds, hSpeed, vSpeed);
            if (links.size() > MAX_LINKS_SHOWN) {
                links = links.subList(0, MAX_LINKS_SHOWN);
            }
            inked.add(firstIdx);
            for (StationRoutes.Link l : links) {
                inked.add(l.index());
                segments.add(new int[]{firstIdx, l.index()});
            }
            cmd.set("#MapCaption.Text", Texts.ui("journal.map.pickArrival").param("name", nodes.get(firstIdx).name()));
        } else if (selection.failedPath != null) {
            for (int i = 0; i < nodes.size(); i++) {
                inked.add(i);
            }
            addPathSegments(nodes, selection.failedPath, segments);
            cmd.set("#MapCaption.Text", Texts.ui("journal.map.hint"));
        } else if (keptRoute) {
            for (int i = 0; i < nodes.size(); i++) {
                inked.add(i);
            }
            addPathSegments(nodes, route.steps(), segments);
            cmd.set("#MapCaption.Text", routeCaption(route, current, hSpeed, vSpeed));
        } else {
            for (int i = 0; i < nodes.size(); i++) {
                inked.add(i);
            }
            if (nodes.isEmpty()) {
                // Landmarks only: no departure to pick.
                cmd.set("#MapCaption.Text", "");
            } else {
                cmd.set("#MapCaption.Text", Texts.ui("journal.map.hint"));
            }
        }

        // Children of #MapArea, in drawing order: dashes, landmarks, dots, then the names on top.
        int child = 0;
        int perLink = perLink(segments.size());
        for (int[] seg : segments) {
            for (StationMapView.Point d : StationMapView.dashes(points.get(seg[0]), points.get(seg[1]), perLink, StationMapView.DOT_RADIUS)) {
                cmd.append("#MapArea", "Pages/Journal_MapDash.ui");
                place(cmd, "#MapArea[" + child++ + "]", d.left() - DASH_SIZE / 2, d.top() - DASH_SIZE / 2, DASH_SIZE, DASH_SIZE);
            }
        }
        for (int i = 0; i < landmarks.size(); i++) {
            StationMapView.Point p = allPoints.get(stationCount + i);
            cmd.append("#MapArea", "hamlet".equals(landmarks.get(i).kind()) ? "Pages/Journal_MapHamlet.ui" : "Pages/Journal_MapVillage.ui");
            place(cmd, "#MapArea[" + child++ + "]", p.left() - LANDMARK_SIZE / 2, p.top() - LANDMARK_SIZE / 2, LANDMARK_SIZE, LANDMARK_SIZE);
        }
        for (int i = 0; i < nodes.size(); i++) {
            StationMapView.Point p = points.get(i);
            if (i == here) {
                // The ring of the station the player stands in, under its dot so that the dot stays clickable and its hover shows.
                cmd.append("#MapArea", "Pages/Journal_MapDotHere.ui");
                place(cmd, "#MapArea[" + child++ + "]", p.left() - HERE_SIZE / 2, p.top() - HERE_SIZE / 2, HERE_SIZE, HERE_SIZE);
            }
            cmd.append("#MapArea", inked.contains(i) ? "Pages/Journal_MapDot.ui" : "Pages/Journal_MapDotDim.ui");
            String sel = "#MapArea[" + child++ + "]";
            place(cmd, sel, p.left() - DOT_SIZE / 2, p.top() - DOT_SIZE / 2, DOT_SIZE, DOT_SIZE);
            events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                    new EventData().append("Action", "Station").append("Key", key(nodes.get(i).origin())));
        }
        List<StationMapView.Label> labels = StationMapView.labels(allPoints, names, StationMapView.MAP_WIDTH, StationMapView.MAP_HEIGHT);
        for (int i = 0; i < labels.size(); i++) {
            StationMapView.Label l = labels.get(i);
            boolean placeLabel = i >= stationCount;
            if (placeLabel) {
                cmd.append("#MapArea", l.leftSide() ? "Pages/Journal_MapPlaceLabelRight.ui" : "Pages/Journal_MapPlaceLabel.ui");
            } else {
                cmd.append("#MapArea", l.leftSide() ? "Pages/Journal_MapLabelRight.ui" : "Pages/Journal_MapLabel.ui");
            }
            String sel = "#MapArea[" + child++ + "]";
            int width = names.get(i).length() * StationMapView.LABEL_CHAR_WIDTH + LABEL_SLACK;
            // The box keeps its edge next to the dot: the slack goes away from it.
            int left = l.leftSide() ? l.left() - LABEL_SLACK : l.left();
            place(cmd, sel, left, l.top(), width, StationMapView.LABEL_HEIGHT);
            cmd.set(sel + ".Text", names.get(i));
        }
    }

    /** Seed of the ink background of a world, stable so that the map looks the same at every opening. */
    static long mapSeed(String worldName) {
        return worldName == null ? 0L : worldName.hashCode();
    }

    /**
     * The ink stamps behind the dots in #MapStamps, one small .ui per texture (Journal_MapPine.ui and so on), for the stations and the landmarks together. The biome of each point is read once and kept (see {@link MapBiome}); a failure
     * leaves the background empty and the rest of the map intact.
     */
    private static void appendStamps(UICommandBuilder cmd, List<StationRoutes.Node> nodes, List<StationMapView.Point> points,
                                     List<Integer> labelWidths, String worldName, World world) {
        try {
            List<String> categories = MapBiome.categories(world, worldName, nodes);
            List<StationMapView.Stamp> stamps = StationMapView.stamps(points, labelWidths, categories,
                    StationMapView.STAMP_FORBIDDEN_ZONES, StationMapView.MAP_WIDTH, StationMapView.MAP_HEIGHT, mapSeed(worldName));
            for (int i = 0; i < stamps.size(); i++) {
                StationMapView.Stamp s = stamps.get(i);
                cmd.append("#MapStamps", "Pages/Journal_" + s.texture() + ".ui");
                String sel = "#MapStamps[" + i + "]";
                place(cmd, sel, s.left(), s.top(), StationMapView.STAMP_SIZE, StationMapView.STAMP_SIZE);
            }
        } catch (RuntimeException e) {
            LOGGER.at(java.util.logging.Level.WARNING).withCause(e).log("Map stamps not built");
            Telemetry.error("discovery", e, "journal", "stamps");
            cmd.clear("#MapStamps");
        }
    }

    /** Caption of the map for a kept route: its title followed by its total. */
    private static Message routeCaption(DiscoveryStore.Route route, Map<Vector3i, StationRoutes.Node> current, double hSpeed, double vSpeed) {
        List<Vector3i> steps = route.steps();
        StationRoutes.Node first = current.get(steps.get(0));
        StationRoutes.Node last = current.get(steps.get(steps.size() - 1));
        return Texts.ui("journal.route.title").param("from", first == null ? "?" : first.name()).param("to", last == null ? "?" : last.name())
                .insert("  ").insert(Texts.ui("journal.route.total").param("steps", steps.size() - 1)
                        .param("time", BalloonManager.durationText(totalSeconds(current, steps, hSpeed, vSpeed))));
    }

    /** Flight time of every leg of the path whose two stations still exist. */
    private static double totalSeconds(Map<Vector3i, StationRoutes.Node> current, List<Vector3i> steps, double hSpeed, double vSpeed) {
        double total = 0;
        for (int i = 0; i + 1 < steps.size(); i++) {
            StationRoutes.Node a = current.get(steps.get(i));
            StationRoutes.Node b = current.get(steps.get(i + 1));
            total += a == null || b == null ? 0 : StationRoutes.tripSeconds(a, b, hSpeed, vSpeed);
        }
        return total;
    }

    /** The route view over both pages: title, total and notice on the left page, legs and buttons on the right page. */
    private static void buildRouteView(UICommandBuilder cmd, UIEventBuilder events, List<StationRoutes.Node> nodes,
                                       Map<Vector3i, StationRoutes.Node> current, int firstIdx, DiscoveryStore.Route route,
                                       boolean keptRoute, Selection selection, double maxSeconds, double hSpeed, double vSpeed) {
        cmd.set("#LeftRoute.Visible", true);
        cmd.set("#RoutePanel.Visible", true);
        cmd.set("#RouteNotice.Visible", false);
        cmd.set("#RecalcButton.Visible", false);
        cmd.set("#ClearButton.Visible", route != null);
        cmd.set("#MapButton #MapButtonLabel.Text", Texts.ui("journal.map.showMap"));
        cmd.set("#ClearButton #ClearLabel.Text", Texts.ui("journal.route.clear"));
        cmd.set("#RecalcButton #RecalcLabel.Text", Texts.ui("journal.route.recalc"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#MapButton", EventData.of("Action", "ShowMap"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#ClearButton", EventData.of("Action", "Clear"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#RecalcButton", EventData.of("Action", "Recalc"));
        if (firstIdx >= 0) {
            List<StationRoutes.Link> links = StationRoutes.links(nodes, firstIdx, maxSeconds, hSpeed, vSpeed);
            if (links.size() > MAX_LINKS_SHOWN) {
                links = links.subList(0, MAX_LINKS_SHOWN);
            }
            String name = nodes.get(firstIdx).name();
            int minutes = TransitSettings.transitMaxMinutes();
            if (links.isEmpty()) {
                cmd.set("#RouteTitle.Text", Texts.ui("journal.map.noLinks").param("n", minutes));
            } else {
                cmd.set("#RouteTitle.Text", Texts.ui("journal.map.links").param("n", minutes).param("name", name));
            }
            cmd.set("#RouteSummary.Text", "");
            for (int i = 0; i < links.size(); i++) {
                StationRoutes.Link l = links.get(i);
                cmd.append("#Links", "Pages/Journal_RouteStep.ui");
                cmd.set("#Links[" + i + "] #Check.Text", "");
                cmd.set("#Links[" + i + "] #Text.Text", nodes.get(l.index()).name() + " (" + BalloonManager.durationText(l.seconds()) + ")");
            }
        } else if (selection.failedPath != null) {
            appendStepRows(cmd, events, selection.failedPath, current, -1, hSpeed, vSpeed);
            StationRoutes.Node closest = current.get(selection.failedClosest);
            cmd.set("#RouteTitle.Text", Texts.ui("journal.map.hint"));
            cmd.set("#RouteSummary.Text", "");
            cmd.set("#RouteNotice.Visible", true);
            cmd.set("#RouteNotice.Text", Texts.ui("journal.route.none").param("name", closest == null ? "?" : closest.name()));
        } else if (keptRoute) {
            buildRoute(cmd, events, route, current, maxSeconds, hSpeed, vSpeed);
        } else {
            cmd.set("#RouteTitle.Text", Texts.ui("journal.map.hint"));
            cmd.set("#RouteSummary.Text", "");
        }
    }

    /** Kept route: title, total and notice when broken on the left page, one row per leg on the right page. */
    private static void buildRoute(UICommandBuilder cmd, UIEventBuilder events, DiscoveryStore.Route route,
                                   Map<Vector3i, StationRoutes.Node> current, double maxSeconds, double hSpeed, double vSpeed) {
        List<Vector3i> steps = route.steps();
        StationRoutes.Node first = current.get(steps.get(0));
        StationRoutes.Node last = current.get(steps.get(steps.size() - 1));
        cmd.set("#RouteTitle.Text", Texts.ui("journal.route.title")
                .param("from", first == null ? "?" : first.name()).param("to", last == null ? "?" : last.name()));
        double total = appendStepRows(cmd, events, steps, current, route.done(), hSpeed, vSpeed);
        cmd.set("#RouteSummary.Text", Texts.ui("journal.route.total").param("steps", steps.size() - 1)
                .param("time", BalloonManager.durationText(total)));
        if (StationRoutes.brokenStep(current, steps, maxSeconds, hSpeed, vSpeed) >= 0) {
            cmd.set("#RouteNotice.Visible", true);
            cmd.set("#RouteNotice.Text", Texts.ui("journal.route.broken"));
            // Recalculating only replans the legs left, so nothing is offered once the last leg is done.
            cmd.set("#RecalcButton.Visible", route.done() < steps.size() - 1);
        }
    }

    /**
     * One row per leg of the path under #Steps, returns the total time. A done count of -1 lists the legs without check
     * boxes and without click events.
     */
    private static double appendStepRows(UICommandBuilder cmd, UIEventBuilder events, List<Vector3i> steps,
                                         Map<Vector3i, StationRoutes.Node> current, int done, double hSpeed, double vSpeed) {
        boolean interactive = done >= 0;
        double total = 0;
        for (int i = 0; i + 1 < steps.size(); i++) {
            StationRoutes.Node a = current.get(steps.get(i));
            StationRoutes.Node b = current.get(steps.get(i + 1));
            double secs = a == null || b == null ? 0 : StationRoutes.tripSeconds(a, b, hSpeed, vSpeed);
            total += secs;
            cmd.append("#Steps", "Pages/Journal_RouteStep.ui");
            String sel = "#Steps[" + i + "]";
            cmd.set(sel + " #Check.Text", interactive ? (i < done ? "[x]" : "[ ]") : "");
            cmd.set(sel + " #Text.Text", Texts.ui("journal.route.step").param("i", i + 1)
                    .param("from", a == null ? "?" : a.name()).param("to", b == null ? "?" : b.name())
                    .param("time", BalloonManager.durationText(secs)));
            if (interactive) {
                events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                        new EventData().append("Action", "Step").append("Key", String.valueOf(i)));
            }
        }
        return total;
    }

    /** Adds the segment of every consecutive pair of the path whose two stations are on the map. */
    private static void addPathSegments(List<StationRoutes.Node> nodes, List<Vector3i> path, List<int[]> segments) {
        for (int i = 0; i + 1 < path.size(); i++) {
            int a = indexOf(nodes, path.get(i));
            int b = indexOf(nodes, path.get(i + 1));
            if (a >= 0 && b >= 0) {
                segments.add(new int[]{a, b});
            }
        }
    }

    private static void place(UICommandBuilder cmd, String selector, int left, int top, int width, int height) {
        Anchor anchor = new Anchor();
        anchor.setLeft(Value.of(left));
        anchor.setTop(Value.of(top));
        anchor.setWidth(Value.of(width));
        anchor.setHeight(Value.of(height));
        cmd.setObject(selector + ".Anchor", anchor);
    }
}
