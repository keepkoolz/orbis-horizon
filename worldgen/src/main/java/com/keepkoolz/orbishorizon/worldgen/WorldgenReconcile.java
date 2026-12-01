package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.keepkoolz.orbishorizon.api.StationCategory;
import com.keepkoolz.orbishorizon.api.Stations;

import java.util.List;
import java.util.logging.Level;

/** Aligns the registry of generated stations with the transit network at start. */
final class WorldgenReconcile {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private WorldgenReconcile() {
    }

    /**
     * Marks REMOVED every BUILT entry whose column holds no station of the network. Does nothing when the network could not be
     * trusted (an unreadable station file looks like an empty network). Returns the number of entries changed.
     */
    static int run(GeneratedStations registry, Stations stations) {
        int removed = 0;
        try {
            if (!stations.networkTrusted()) {
                LOGGER.at(Level.WARNING).log("Transit network unreadable, generated stations not reconciled");
                return 0;
            }
            for (String world : registry.worlds()) {
                for (GeneratedStations.Entry e : registry.entries(world)) {
                    if (e.state == GeneratedStations.State.BUILT && stations.stationAt(world, e.x, e.z) == null) {
                        registry.setState(e, GeneratedStations.State.REMOVED);
                        removed++;
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Generated stations not reconciled");
            WorldgenApi.telemetry().error("worldgen", e, null, "reconcile");
        }
        return removed;
    }

    /** Category of the station of a lone generated station: SEA for a sea station, else PORTAL when a temple portal planned it, STATION for a land cell. */
    static StationCategory loneCategory(GeneratedStations.Entry e) {
        if (com.keepkoolz.orbishorizon.api.StationKinds.BOAT.equals(e.kind)) {
            return StationCategory.SEA;
        }
        return e.origin == GeneratedStations.Origin.PORTAL ? StationCategory.PORTAL : StationCategory.STATION;
    }

    /** Category of the station of a generated village: PORTAL_VILLAGE when it was planned for a temple portal, else VILLAGE. */
    static StationCategory villageCategory(GeneratedVillages.Entry e) {
        return e.portal != null ? StationCategory.PORTAL_VILLAGE : StationCategory.VILLAGE;
    }

    /**
     * Category of a BUILT entry of the registry of generated stations. The station of a village takes the category of the village whose
     * Station building stands at its column (VILLAGE when none is found), a lone station the one of its origin.
     */
    static StationCategory categoryOf(GeneratedStations.Entry e, List<GeneratedVillages.Entry> villages) {
        if (!e.village) {
            return loneCategory(e);
        }
        for (GeneratedVillages.Entry v : villages) {
            for (GeneratedVillages.Built b : v.buildings) {
                if ("station".equals(b.type()) && Math.abs(b.x() - e.x) <= 4 && Math.abs(b.z() - e.z) <= 4) {
                    return villageCategory(v);
                }
            }
        }
        return StationCategory.VILLAGE;
    }

    /**
     * Gives every BUILT entry of the registry the category of its station in the network. Idempotent: a station that already has the
     * category is left alone (nothing is saved), so it runs at every start and also categorises the stations built before categories
     * existed. Does nothing when the network could not be trusted. Returns the number of stations changed.
     */
    static int backfillCategories(GeneratedStations registry, GeneratedVillages villages, Stations stations) {
        int changed = 0;
        try {
            if (!stations.networkTrusted()) {
                return 0;
            }
            for (String world : registry.worlds()) {
                List<GeneratedVillages.Entry> vs = villages.entries(world);
                for (GeneratedStations.Entry e : registry.entries(world)) {
                    if (e.state == GeneratedStations.State.BUILT
                            && stations.setCategory(world, e.x, e.z, categoryOf(e, vs))) {
                        changed++;
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Station categories not backfilled");
            WorldgenApi.telemetry().error("worldgen", e, null, "categories");
        }
        return changed;
    }
}
