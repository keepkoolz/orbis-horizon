package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import org.joml.Vector3i;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Destination window of a balloon station master (spec, "Fenêtre de destination"). Opened by StationMaster.onTalk, which has already
 * reserved the master for the player. The reservation is released when the page ends, whatever the cause (button, Escape through
 * onDismiss, a click on a destination); StationMaster.tickReservations is the safety net for the causes that give no callback
 * (page replaced, disconnection, death, distance, 60 s).
 */
final class DestinationPage extends InteractiveCustomUIPage<DestinationPage.Data> {
    private static final com.hypixel.hytale.logger.HytaleLogger LOGGER = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();


    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Dest", Codec.STRING), (d, v) -> d.dest = v, d -> d.dest).add()
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String dest;
        String action;
    }

    private final TransitNetwork.Station station;
    private boolean finished;

    DestinationPage(PlayerRef player, TransitNetwork.Station station) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.station = station;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        cmd.append("Pages/Transit_Destinations.ui");
        TransitUiTexts.destinations(cmd, StationSpec.of(station.kind).titleKey());
        cmd.set("#Status.Text", statusLine());
        boolean quayBlocked = StationQueue.quayObstructed(station);
        cmd.set("#QuayBlocked.Visible", quayBlocked);
        if (quayBlocked) {
            cmd.set("#QuayBlocked.Text", Message.translation("server.orbis_horizon.ui.dest.quayBlocked"));
        }
        Message queue = Message.raw("");
        boolean firstLine = true;
        for (String q : new ArrayList<>(station.queue)) {
            if (!firstLine) queue.insert("\n");
            queue.insert(queueLine(q, TransitNetwork.get().viaOf(station, q)));
            firstLine = false;
        }
        cmd.set("#Queue.Text", firstLine ? Message.translation("server.orbis_horizon.ui.dest.queueEmpty") : queue);

        World world = store.getExternalData().getWorld();
        double hSpeed = BalloonManager.defaultHorizontalSpeed(world, store);
        double vSpeed = BalloonManager.defaultDescentSpeed(world, store);
        cmd.set("#DepHeader.Text", Message.translation("server.orbis_horizon.ui.dest.depHeader"));
        List<TransitNetwork.Station> others = new ArrayList<>();
        List<TransitNetwork.Station> known = knownList(world.getName());
        others.addAll(listed(known, world, store));
        others.sort(Comparator.comparing((TransitNetwork.Station s) -> s.name, String.CASE_INSENSITIVE_ORDER));
        boolean anyOther = TransitNetwork.get().stations(world.getName(), station.kind).size() > 1;
        boolean outOfReach = others.isEmpty() && !known.isEmpty();
        cmd.set("#Header.Text", outOfReach
                ? Message.translation("server.orbis_horizon.ui.dest.noneInReach").param("n", TransitSettings.transitMaxMinutes())
                : others.isEmpty()
                ? Message.translation(anyOther ? "server.orbis_horizon.ui.dest.noneKnown" : "server.orbis_horizon.ui.dest.none")
                : Message.translation("server.orbis_horizon.ui.dest.header"));
        List<Vector3i> remaining = followRemaining(world, store);
        cmd.set("#FollowButton.Visible", remaining != null);
        if (remaining != null) {
            cmd.set("#FollowButton.Text", followText(remaining, world, store));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#FollowButton", EventData.of("Action", "Follow"));
        }
        cmd.clear("#List");
        for (int i = 0; i < others.size(); i++) {
            TransitNetwork.Station o = others.get(i);
            long dist = Math.round(Math.sqrt(distSq(o)));
            double dx = StationGeometry.markerPoint(o).x - StationGeometry.markerPoint(station).x;
            double dz = StationGeometry.markerPoint(o).z - StationGeometry.markerPoint(station).z;
            double secs = StationRoutes.tripSeconds(StationQueue.dockOrigin(station).y, StationQueue.dockOrigin(o).y, Math.sqrt(dx * dx + dz * dz), hSpeed, vSpeed);
            cmd.append("#List", "Pages/Transit_DestinationEntry.ui");
            String sel = "#List[" + i + "]";
            cmd.set(sel + " #Name.Text", o.name);
            cmd.set(sel + " #Cat.Text", Message.translation("server.orbis_horizon.ui.dest.cat." + categoryKey(o.category())));
            // Direction in its own label: a translated Message given as a parameter was shown as "{dir}" in a page.
            cmd.set(sel + " #Dir.Text", Message.translation("server.orbis_horizon.ui.dir." + compass(dx, dz)));
            cmd.set(sel + " #Dist.Text", Message.translation("server.orbis_horizon.ui.dest.info")
                    .param("n", (int) dist)
                    .param("time", BalloonManager.durationText(secs)));
            events.addEventBinding(CustomUIEventBindingType.Activating, sel, EventData.of("Dest", o.name));
        }
        events.addEventBinding(CustomUIEventBindingType.Activating, "#HireButton", EventData.of("Action", "Hire"));
        cmd.set("#HireButton.Visible", StationMasterActions.hireAllowed());
        cmd.set("#HirePrice.Visible", StationMasterActions.hireAllowed());
        cmd.set("#RecallButton.Visible", VehicleRecall.canOffer(world, playerRef.getUuid()));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#ContractButton", EventData.of("Action", "Contract"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#RecallButton", EventData.of("Action", "Recall"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "Close"));
    }

    /**
     * Suffix of the key of the label shown after the name of a destination for its category: village, portal, portalVillage,
     * sea, station or player. Pure, pinned by TransitTests.destinationCategoryKeys.
     */
    static String categoryKey(com.keepkoolz.orbishorizon.api.StationCategory category) {
        return switch (TransitNetwork.categoryOf(category, false)) {
            case VILLAGE -> "village";
            case PORTAL -> "portal";
            case PORTAL_VILLAGE -> "portalVillage";
            case SEA -> "sea";
            case STATION -> "station";
            case PLAYER -> "player";
        };
    }

    /**
     * Line of a planned departure: the destination alone for an ordinary entry or a route without intermediate station, with the
     * number of stations flown over otherwise. The choice is pinned by TransitTests.destinationQueueLine (StationRoutes.hasVia).
     */
    static Message queueLine(String dest, List<Vector3i> via) {
        return StationRoutes.hasVia(via)
                ? Message.translation("server.orbis_horizon.ui.dest.queueVia").param("dest", dest).param("n", via.size())
                : Message.raw(dest);
    }

    /** Nodes of the balloon stations of the world that the player knows, keyed by origin. */
    private Map<Vector3i, StationRoutes.Node> currentNodes(String worldName) {
        return JournalMap.byOrigin(JournalMap.nodes(JournalMap.knownBalloonStations(worldName, playerRef.getUuid())));
    }

    /**
     * The steps the player's kept route still has to fly from this station, when the route can be followed now, otherwise null.
     * Used both to show the button and to validate the click.
     */
    private List<Vector3i> followRemaining(World world, Store<EntityStore> store) {
        try {
            if (!Deployables.STATION_KIND.equals(station.kind)) {
                return null;
            }
            DiscoveryStore.Route route = DiscoveryStore.get(playerRef.getUuid()).route(world.getName());
            if (route == null) {
                return null;
            }
            List<Vector3i> remaining = StationRoutes.remainingFrom(route, station.origin);
            if (remaining.isEmpty()) {
                return null;
            }
            boolean ok = StationRoutes.followable(currentNodes(world.getName()), remaining, TransitSettings.transitMaxMinutes() * 60.0,
                    BalloonManager.defaultHorizontalSpeed(world, store), BalloonManager.defaultDescentSpeed(world, store));
            return ok ? remaining : null;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot check the kept route against '%s'", station.name);
            Telemetry.error("transit", e, null, null);
            return null;
        }
    }

    private Message followText(List<Vector3i> remaining, World world, Store<EntityStore> store) {
        Map<Vector3i, StationRoutes.Node> current = currentNodes(world.getName());
        double hSpeed = BalloonManager.defaultHorizontalSpeed(world, store);
        double vSpeed = BalloonManager.defaultDescentSpeed(world, store);
        double seconds = 0;
        for (int i = 0; i + 1 < remaining.size(); i++) {
            seconds += StationRoutes.tripSeconds(current.get(remaining.get(i)), current.get(remaining.get(i + 1)), hSpeed, vSpeed);
        }
        return Message.translation("server.orbis_horizon.ui.dest.followRoute")
                .param("to", current.get(remaining.get(remaining.size() - 1)).name())
                .param("legs", remaining.size() - 1)
                .param("time", BalloonManager.durationText(seconds));
    }

    /**
     * Compass point from one station to another, key suffix n, ne, e, se, s, sw, w or nw. North is -Z (yaw 0 looks towards -Z, the
     * convention of the mod, assumed to be the game's north). Pure, pinned by TransitTests.compassAndTrip.
     */
    static String compass(double dx, double dz) {
        if (dx * dx + dz * dz < 1e-9) {
            return "n";
        }
        double deg = Math.toDegrees(Math.atan2(dx, -dz)); // 0 north, 90 east
        String[] keys = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};
        int i = (int) Math.floorMod(Math.round(deg / 45.0), 8);
        return keys[i];
    }

    /** Stations of the same kind, other than this one, that the viewing player knows (discovered by him or shared). */
    private List<TransitNetwork.Station> knownList(String worldName) {
        java.util.UUID uuid = playerRef.getUuid();
        return knownOthers(TransitNetwork.get().stations(worldName, station.kind), station,
                s -> KnownStations.get().known(worldName, uuid, new SkyLog.Reached(s.origin.x, s.origin.y, s.origin.z)));
    }

    /** The known stations a balloon station master lists: those within the maximal trip, at the speeds of the world. */
    private List<TransitNetwork.Station> listed(List<TransitNetwork.Station> known, World world, Store<EntityStore> store) {
        try {
            return StationRoutes.withinReach(known, station, TransitSettings.transitMaxMinutes() * 60.0,
                    BalloonManager.defaultHorizontalSpeed(world, store), BalloonManager.defaultDescentSpeed(world, store));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot filter the destinations of '%s' by trip time", station.name);
            Telemetry.error("transit", e, null, null);
            return known;
        }
    }

    /** Stations other than self that pass the known test, in the given order. Pure, pinned by TransitTests. */
    static List<TransitNetwork.Station> knownOthers(List<TransitNetwork.Station> all, TransitNetwork.Station self,
                                                    java.util.function.Predicate<TransitNetwork.Station> known) {
        List<TransitNetwork.Station> out = new ArrayList<>();
        for (TransitNetwork.Station s : all) {
            if (s != self && known.test(s)) {
                out.add(s);
            }
        }
        return out;
    }

    private double distSq(TransitNetwork.Station o) {
        org.joml.Vector3d a = StationGeometry.markerPoint(o);
        org.joml.Vector3d b = StationGeometry.markerPoint(station);
        double dx = a.x - b.x;
        double dy = a.y - b.y;
        double dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz;
    }

    private Message statusLine() {
        String base = "server.orbis_horizon.ui.status.";
        return switch (StationQueue.state(station)) {
            case FREE -> Message.translation(base + "free");
            case APPROACH -> Message.translation(base + "approach");
            case DOCKED -> Message.translation(base + "docked").param("seconds", StationQueue.secondsLeft(station));
            case DEPARTING -> Message.translation(base + "departing");
            case ARRIVING -> Message.translation(base + "arriving");
            case RECALL -> Message.translation(base + "recall");
        };
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        if ("Hire".equals(data.action)) {
            if (!StationMasterActions.hire(store, ref, playerRef, station)) {
                finished = true;
                close();
                return;
            }
            finish();
            close();
            return;
        }
        if ("Contract".equals(data.action)) {
            if (!StationMasterActions.contract(store, ref, playerRef, station)) {
                finished = true;
                close();
                return;
            }
            finish();
            close();
            return;
        }
        if ("Follow".equals(data.action)) {
            follow(ref, store);
            finish();
            close();
            return;
        }
        if ("Recall".equals(data.action)) {
            if (!StationMaster.holds(station, playerRef.getUuid())) {
                playerRef.sendMessage(Texts.t("transit.master.expired"));
                finished = true;
                close();
                return;
            }
            // The recall window takes over the reservation of the master.
            finished = true;
            try {
                com.hypixel.hytale.server.core.entity.entities.Player p = store.getComponent(ref,
                        com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
                if (p == null) {
                    StationMaster.release(station, playerRef.getUuid());
                    return;
                }
                p.getPageManager().openCustomPage(ref, store, new RecallPage(playerRef, station));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot open the recall window for '%s'", station.name);
                Telemetry.error("transit", e, null, null);
                StationMaster.release(station, playerRef.getUuid());
                close();
            }
            return;
        }
        if (data.dest != null && !data.dest.isEmpty()) {
            if (!StationMaster.holds(station, playerRef.getUuid())) {
                // Reservation lost (8 blocks, 60 s, or taken by another player): the click is ignored.
                playerRef.sendMessage(Texts.t("transit.master.expired"));
                finished = true;
                close();
                return;
            }
            World world = store.getExternalData().getWorld();
            // The click is resolved by name against the same filtered list as the page: a destination the player does not know
            // (stale window, crafted event) is ignored.
            boolean offered = false;
            for (TransitNetwork.Station s : listed(knownList(world.getName()), world, store)) {
                if (TransitNetwork.normalize(s.name).equalsIgnoreCase(TransitNetwork.normalize(data.dest))) {
                    offered = true;
                    break;
                }
            }
            if (!offered) {
                LOGGER.at(Level.WARNING).log("Destination ignored: '%s' is not known to the player", data.dest);
                finish();
                close();
                return;
            }
            StationQueue.enqueue(world, station, data.dest, playerRef, store, ref);
        }
        finish();
        close();
    }

    /** Queues the kept route as one ticket after checking it again: nothing is paid or added when it broke meanwhile. */
    private void follow(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            if (!StationMaster.holds(station, playerRef.getUuid())) {
                playerRef.sendMessage(Texts.t("transit.master.expired"));
                return;
            }
            World world = store.getExternalData().getWorld();
            List<Vector3i> remaining = followRemaining(world, store);
            TransitNetwork.Station last = remaining == null ? null
                    : TransitNetwork.get().at(world.getName(), remaining.get(remaining.size() - 1));
            if (last == null) {
                playerRef.sendMessage(Texts.t("transit.route.broken"));
                return;
            }
            StationQueue.enqueue(world, station, last.name, playerRef, store, ref, new ArrayList<>(remaining.subList(1, remaining.size() - 1)));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot follow the route from '%s'", station.name);
            Telemetry.error("transit", e, null, null);
        }
    }

    @Override
    public void onDismiss(Ref<EntityStore> ref, Store<EntityStore> store) {
        finish();
    }

    /** Releases the master once. */
    private void finish() {
        if (!finished) {
            finished = true;
            StationMaster.release(station, playerRef.getUuid());
        }
    }
}
