package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.packets.worldmap.ContextMenuItem;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.logging.Level;

/**
 * World map markers of the transit stations. A station the player knows (discovered by him, or shared with every player of
 * the world) is shown at any distance, a not yet shared one with a menu entry to share it. A station he does not know is shown
 * with its name and no menu only while it is within the map view distance around him (the game filters it, like the block
 * markers of the temple portals). Registered on each world like the game's warps
 * (TeleportPlugin, AddWorldEvent then WorldMapManager.addMarkerProvider). While the map is closed, a station more
 * than {@link CompassRange#RANGE} blocks away, or that the player is at, is not sent ({@link CompassRange#send}),
 * unless the player follows it ({@link CompassFollow}).
 */
final class StationMarkerProvider implements WorldMapManager.MarkerProvider {
    static final StationMarkerProvider INSTANCE = new StationMarkerProvider();
    /** Name of the provider in WorldMapManager. */
    static final String PROVIDER_ID = "orbis_horizon_stations";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static volatile boolean errorLogged;

    /** How a station is shown to a player. */
    enum Display {
        /** Known, visible at any distance, with the share menu entry. */
        KNOWN_SHAREABLE,
        /** Known, visible at any distance, no menu. */
        KNOWN,
        /** Not known, visible only within the map view distance, no menu. */
        NEARBY
    }

    private StationMarkerProvider() {}

    /** Display mode of a station from what the player knows and whether sharing is on. */
    static Display display(boolean known, boolean shared, boolean sharingOn) {
        if (!known) {
            return Display.NEARBY;
        }
        return sharingOn && !shared ? Display.KNOWN_SHAREABLE : Display.KNOWN;
    }

    static void register(World world) {
        world.getWorldMapManager().addMarkerProvider(PROVIDER_ID, INSTANCE);
    }

    @Override
    public void update(World world, Player player, MarkersCollector collector) {
        try {
            fill(world, player, collector);
        } catch (RuntimeException e) {
            if (!errorLogged) {
                errorLogged = true;
                LOGGER.at(Level.WARNING).withCause(e).log("Station markers ignored");
            }
            Telemetry.error("map.stations", e, null, null);
        }
    }

    private static void fill(World world, Player player, MarkersCollector collector) {
        boolean mapOpen = MapVisibility.isOpen(player.getUuid());
        Vector3d viewer = CompassRange.viewer(player);
        KnownStations known = KnownStations.get();
        for (TransitNetwork.Station s : TransitNetwork.get().stations(world.getName())) {
            if (!s.inNetwork()) {
                continue;
            }
            Vector3d p = markerPoint(s);
            String id = CompassFollow.stationId(s.origin.x, s.origin.y, s.origin.z);
            boolean followed = CompassFollow.isFollowed(player.getUuid(), world.getName(), id);
            boolean here = false;
            if (viewer != null && (!mapOpen || followed)) {
                VillageLocks.Settlement owner = VillageLocks.ownerOfStation(world.getName(), s.origin.x, s.origin.y, s.origin.z);
                here = atStation(viewer.x, viewer.z, p, owner == null ? null : owner.place);
            }
            if (followed && here) {
                // Arrival ends the following, in silence.
                CompassFollow.clearIfFollowed(player.getUuid(), world.getName(), id);
                CompassFollow.refreshLater(player.getUuid(), id);
                followed = false;
            }
            if (!CompassRange.send(mapOpen, viewer, p.x, p.z, here, followed)) {
                continue;
            }
            if (CompassFollow.takeRefresh(player.getUuid(), id)) {
                // The tracker compares no menus: forget the marker so it goes out again in full.
                player.getPlayerRef().getWorldMapTracker().getSentMarkers().remove(id);
            }
            SkyLog.Reached key = new SkyLog.Reached(s.origin.x, s.origin.y, s.origin.z);
            boolean isKnown = known.known(world.getName(), player.getUuid(), key);
            Display mode = display(isKnown, isKnown && known.isShared(world.getName(), key), TransitSettings.markerSharing());
            MapMarkerBuilder marker = new MapMarkerBuilder(id, StationSpec.of(s.kind).mapIcon(), new Transform(p.x, p.y, p.z))
                    .withCustomName(s.name);
            if (mode == Display.KNOWN_SHAREABLE) {
                // Translation key as name, command without the leading slash (the client adds its own).
                marker.withContextMenuItem(new ContextMenuItem("server.orbis_horizon.map.menu.shareStation",
                        shareCommand(s.origin.x, s.origin.y, s.origin.z)));
            }
            if (mode != Display.NEARBY) {
                marker.withContextMenuItem(new ContextMenuItem(CompassFollow.menuKey(followed),
                        CompassFollow.menuCommand(followed, CompassFollow.followStationCommand(s.origin.x, s.origin.y, s.origin.z))));
            }
            if (mode == Display.NEARBY) {
                collector.add(marker.build());
            } else {
                collector.addIgnoreViewDistance(marker.build());
            }
        }
    }

    /** Command run by the menu entry that shares the station at this origin (the game registers command names in lower case). */
    static String shareCommand(int x, int y, int z) {
        return "orbishorizon map sharestation " + x + " " + y + " " + z;
    }

    /**
     * True when the player at (px, pz) is at the station: within the discovery radius of its marker point, or inside the area
     * of the village or hamlet that owns it (ownerPlace, null if none).
     */
    static boolean atStation(double px, double pz, Vector3d markerPoint, GeneratedSettlement.Place ownerPlace) {
        return SkyLog.stationInReach(px, pz, markerPoint.x, markerPoint.z, StationDiscovery.DISCOVERY_RADIUS)
                || (ownerPlace != null && SettlementDiscovery.inArea(px, pz, ownerPlace));
    }

    /** World point of the map marker of a station: the centre of its quay cell, one block up. */
    static Vector3d markerPoint(TransitNetwork.Station s) {
        return StationGeometry.markerPoint(s);
    }
}
