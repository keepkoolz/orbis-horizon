package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.joml.Vector3i;

import java.util.UUID;
import java.util.logging.Level;

/** Discovery of villages and hamlets: a player learns a place when he enters its area or comes near its station, and sees its name once. */
final class SettlementDiscovery {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** What a discovery does for the player: nothing, learn without a title, or learn and show the big title. */
    enum Outcome { NONE, SILENT, TITLE }

    private SettlementDiscovery() {}

    /**
     * Pure rule of a discovery: nothing when the place was already known, no title when the place has a station the player already
     * knew (the place is then learned in silence), the big title otherwise.
     */
    static Outcome outcome(boolean learnedNow, boolean hasStation, boolean stationKnownBefore) {
        if (!learnedNow) {
            return Outcome.NONE;
        }
        return hasStation && stationKnownBefore ? Outcome.SILENT : Outcome.TITLE;
    }

    /** True if the horizontal point (px, pz) lies within the radius of the place around its centre. */
    static boolean inArea(double px, double pz, GeneratedSettlement.Place p) {
        double dx = px - p.x();
        double dz = pz - p.z();
        double r = p.radius();
        return dx * dx + dz * dz <= r * r;
    }

    /** Learns the place for the player in the store (nothing is written to the file) and says what to show. */
    static Outcome decide(KnownSettlements known, String world, UUID player, String id, boolean hasStation, boolean stationKnownBefore) {
        return outcome(known.add(world, player, id), hasStation, stationKnownBefore);
    }

    /**
     * The player is in the area or near the station of the settlement: learns the place, learns its station without a title, and
     * shows the big title unless the station was already known. World thread. Never throws.
     */
    static void discover(World world, PlayerRef pr, VillageLocks.Settlement s) {
        try {
            GeneratedSettlement.Place p = s.place;
            String name = s.name;
            if (p == null || name == null) {
                return;
            }
            String worldName = world.getName();
            UUID player = pr.getUuid();
            KnownSettlements known = KnownSettlements.get();
            boolean placeKnown = known.knownPersonally(worldName, player, s.id);
            if (placeKnown && (p.station() == null || KnownStations.get().knownPersonally(worldName, player,
                    new SkyLog.Reached(p.station().x(), p.station().y(), p.station().z())))) {
                return; // nothing left to learn
            }
            // The station counts only when it is drawn on the map (in the network), as for the markers and the voyage list.
            TransitNetwork.Station station = null;
            if (p.station() != null) {
                TransitNetwork.Station at = TransitNetwork.get().at(worldName, new Vector3i(p.station().x(), p.station().y(), p.station().z()));
                station = at != null && at.inNetwork() ? at : null;
            }
            boolean hasStation = station != null;
            boolean stationKnownBefore = hasStation && KnownStations.get().knownPersonally(worldName, player,
                    new SkyLog.Reached(station.origin.x, station.origin.y, station.origin.z));
            Outcome outcome = decide(known, worldName, player, s.id, hasStation, stationKnownBefore);
            if (outcome != Outcome.NONE) {
                known.save();
            }
            if (hasStation) {
                KnownStations.learn(worldName, player, station);
            }
            if (outcome == Outcome.TITLE) {
                show(pr, s);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Settlement discovery failed");
            Telemetry.error("settlement.discovery", e, null, "discover");
        }
    }

    /** Big title "Village discovered" or "Hamlet discovered" with the name of the settlement below, for one player. */
    static void show(PlayerRef pr, VillageLocks.Settlement s) {
        GeneratedSettlement.Place p = s.place;
        String name = s.name;
        if (p == null || name == null) {
            return;
        }
        StationDiscovery.showTitle(pr, Texts.t("settlement.discovered." + p.kind()), Texts.t("settlement.discoveredName").param("name", name));
    }

    /** As {@link #show}, with the name of the player who shared the settlement below the name. */
    static void showShared(PlayerRef pr, VillageLocks.Settlement s, String sharedBy) {
        GeneratedSettlement.Place p = s.place;
        String name = s.name;
        if (p == null || name == null) {
            return;
        }
        StationDiscovery.showTitle(pr, Texts.t("settlement.discovered." + p.kind()),
                Texts.t("settlement.discoveredShared").param("name", name).param("player", sharedBy));
    }
}
