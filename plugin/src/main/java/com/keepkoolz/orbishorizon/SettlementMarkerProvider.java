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

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * World map markers of the named villages and hamlets. A place the player knows is shown at any distance, a not yet shared one
 * with a menu entry to share it, and a place he does not know only within the map view distance (same rules as the station
 * markers). A place whose station is already drawn by {@link StationMarkerProvider} gets no marker of its own. While the map
 * is closed, a place more than {@link CompassRange#RANGE} blocks away, or that the player is inside, is not sent
 * ({@link CompassRange#send}), unless the player follows it ({@link CompassFollow}).
 */
final class SettlementMarkerProvider implements WorldMapManager.MarkerProvider {
    static final SettlementMarkerProvider INSTANCE = new SettlementMarkerProvider();
    /** Name of the provider in WorldMapManager. */
    static final String PROVIDER_ID = "orbis_horizon_settlements";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static volatile boolean errorLogged;

    private SettlementMarkerProvider() {}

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
                LOGGER.at(Level.WARNING).withCause(e).log("Settlement markers ignored");
            }
            Telemetry.error("settlement.marker", e, null, null);
        }
    }

    private static void fill(World world, Player player, MarkersCollector collector) {
        boolean mapOpen = MapVisibility.isOpen(player.getUuid());
        Vector3d viewer = CompassRange.viewer(player);
        String worldName = world.getName();
        UUID uuid = player.getUuid();
        KnownSettlements known = KnownSettlements.get();
        boolean sharingOn = TransitSettings.markerSharing();
        Set<GeneratedSettlement.Origin> drawn = drawnStations(worldName);
        for (VillageLocks.Settlement s : VillageLocks.places(worldName)) {
            GeneratedSettlement.Place p = s.place;
            String name = s.name;
            if (p == null || name == null || stationDrawn(drawn, p)) {
                continue;
            }
            String id = CompassFollow.settlementId(s.id);
            boolean followed = CompassFollow.isFollowed(uuid, worldName, id);
            boolean here = viewer != null && (!mapOpen || followed) && SettlementDiscovery.inArea(viewer.x, viewer.z, p);
            if (followed && here) {
                // Arrival ends the following, in silence.
                CompassFollow.clearIfFollowed(uuid, worldName, id);
                CompassFollow.refreshLater(uuid, id);
                followed = false;
            }
            if (!CompassRange.send(mapOpen, viewer, p.x() + 0.5, p.z() + 0.5, here, followed)) {
                continue;
            }
            if (CompassFollow.takeRefresh(uuid, id)) {
                // The tracker compares no menus: forget the marker so it goes out again in full.
                player.getPlayerRef().getWorldMapTracker().getSentMarkers().remove(id);
            }
            boolean isKnown = known.known(worldName, uuid, s.id, sharingOn);
            StationMarkerProvider.Display mode = StationMarkerProvider.display(isKnown, isKnown && known.isShared(worldName, s.id), sharingOn);
            MapMarkerBuilder marker = new MapMarkerBuilder(id, icon(p.kind()),
                    new Transform(p.x() + 0.5, p.y() + 1, p.z() + 0.5)).withCustomName(name);
            if (mode == StationMarkerProvider.Display.KNOWN_SHAREABLE) {
                // Translation key as name, command without the leading slash (the client adds its own).
                marker.withContextMenuItem(new ContextMenuItem(menuKey(p.kind()), shareCommand(p.x(), p.z())));
            }
            if (mode != StationMarkerProvider.Display.NEARBY) {
                marker.withContextMenuItem(new ContextMenuItem(CompassFollow.menuKey(followed),
                        CompassFollow.menuCommand(followed, CompassFollow.followSettlementCommand(p.x(), p.z()))));
            }
            if (mode == StationMarkerProvider.Display.NEARBY) {
                collector.add(marker.build());
            } else {
                collector.addIgnoreViewDistance(marker.build());
            }
        }
    }

    /** Origins of the stations of the world that are in the network, which the station markers draw. One pass over the stations. */
    static Set<GeneratedSettlement.Origin> drawnStations(String world) {
        Set<GeneratedSettlement.Origin> out = new HashSet<>();
        for (TransitNetwork.Station st : TransitNetwork.get().stations(world)) {
            if (st.inNetwork()) {
                out.add(new GeneratedSettlement.Origin(st.origin.x, st.origin.y, st.origin.z));
            }
        }
        return out;
    }

    /** True if the place has a station and it is among the drawn ones. */
    static boolean stationDrawn(Set<GeneratedSettlement.Origin> drawn, GeneratedSettlement.Place p) {
        return p.station() != null && drawn.contains(p.station());
    }

    /** Command run by the menu entry that shares the place centred at (x, z) (the game registers command names in lower case). */
    static String shareCommand(int x, int z) {
        return "orbishorizon map sharesettlement " + x + " " + z;
    }

    /** Icon file of the marker of a place kind ("village" or "hamlet"). */
    static String icon(String kind) {
        return "hamlet".equals(kind) ? "Hamlet.png" : "Village.png";
    }

    /** Translation key of the menu entry that shares a place of this kind. */
    static String menuKey(String kind) {
        return "hamlet".equals(kind) ? "server.orbis_horizon.map.menu.shareHamlet" : "server.orbis_horizon.map.menu.shareVillage";
    }
}
