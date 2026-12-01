package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.packets.worldmap.ContextMenuItem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;

import java.util.logging.Level;

/**
 * World map markers of the rumours a player carries, one per rumour. A rumour told exactly shows the bubble at the place. A rumour
 * told roughly shows the question bubble at the point drawn for it, the place lying within the zone radius around it. Every marker is shown at
 * any distance. Runs on the thread of the map: it only reads the immutable rumours of the player ({@link RumourStore#view}).
 */
final class RumourMarkerProvider implements WorldMapManager.MarkerProvider {
    static final RumourMarkerProvider INSTANCE = new RumourMarkerProvider();
    /** Name of the provider in WorldMapManager. */
    static final String PROVIDER_ID = "orbis_horizon_rumours";
    static final String ICON_PRECISE = "Rumour.png";
    static final String ICON_ZONE = "Rumour_Zone.png";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static volatile boolean errorLogged;

    private RumourMarkerProvider() {
    }

    static void register(World world) {
        world.getWorldMapManager().addMarkerProvider(PROVIDER_ID, INSTANCE);
    }

    @Override
    public void update(World world, Player player, MarkersCollector collector) {
        try {
            RumourStore store = RumourService.get().store();
            if (store == null) {
                return;
            }
            PlayerRumours view = store.view(world.getName(), player.getUuid());
            if (view.active().isEmpty()) {
                return;
            }
            boolean sharing = TransitSettings.markerSharing();
            for (PlayerRumours.Active a : view.active()) {
                fill(a, sharing, collector);
            }
        } catch (RuntimeException e) {
            if (!errorLogged) {
                errorLogged = true;
                LOGGER.at(Level.WARNING).withCause(e).log("Rumour markers ignored");
            }
            Telemetry.error("map.rumours", e, null, null);
        }
    }

    private static void fill(PlayerRumours.Active a, boolean sharing, MarkersCollector collector) {
        Message kind = RumourTexts.kindName(a.kind());
        String id = PROVIDER_ID + ":" + a.id();
        double y = a.y() + 1;
        MapMarkerBuilder main;
        if (a.precise()) {
            main = new MapMarkerBuilder(id, ICON_PRECISE, new Transform(a.x() + 0.5, y, a.z() + 0.5))
                    .withName(Texts.t("rumour.map.precise").param("kind", kind).param("teller", a.teller()));
        } else {
            main = new MapMarkerBuilder(id, ICON_ZONE, new Transform(a.cx() + 0.5, y, a.cz() + 0.5))
                    .withName(Texts.t("rumour.map.zone").param("kind", kind).param("teller", a.teller()));
        }
        if (sharing) {
            main.withContextMenuItem(new ContextMenuItem("server.orbis_horizon.map.menu.shareRumour", shareCommand(a.id())));
        }
        main.withContextMenuItem(new ContextMenuItem("server.orbis_horizon.map.menu.forgetRumour", forgetCommand(a.id())));
        collector.addIgnoreViewDistance(main.build());
    }

    /** Command run by the menu entry that shares a rumour (without the leading slash, in lower case). */
    static String shareCommand(String id) {
        return "orbishorizon rumour share " + id;
    }

    /** Command run by the menu entry that forgets a rumour. */
    static String forgetCommand(String id) {
        return "orbishorizon rumour forget " + id;
    }
}
