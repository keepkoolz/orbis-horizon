package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Purchases offered by every station master window (pilot hire and station contract), shared by the balloon and the maritime pages. */
final class StationMasterActions {

    private StationMasterActions() {
    }

    /** Whether the station master sells the pilot contract: not while the taverns of generated villages offer a pilot. */
    static boolean hireAllowed() {
        return !TransitSettings.pilotHiringInTaverns();
    }

    /**
     * Hires a pilot for the player. False if the player no longer holds the master reservation (a message is sent and nothing is
     * bought), true once the purchase was attempted (its own error message, if any, is sent).
     */
    static boolean hire(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef playerRef, TransitNetwork.Station station) {
        if (!StationMaster.holds(station, playerRef.getUuid())) {
            playerRef.sendMessage(Texts.t("transit.master.expired"));
            return false;
        }
        if (!hireAllowed()) {
            playerRef.sendMessage(Texts.t("transit.hire.inTaverns"));
            return true;
        }
        Message error = PilotContract.buy(store, ref, playerRef);
        if (error != null) {
            playerRef.sendMessage(error);
        }
        return true;
    }

    /** Buys the station contract. Same return value as hire. */
    static boolean contract(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef playerRef, TransitNetwork.Station station) {
        if (!StationMaster.holds(station, playerRef.getUuid())) {
            playerRef.sendMessage(Texts.t("transit.master.expired"));
            return false;
        }
        Message error = StationContracts.buy(store, ref, playerRef, station.kind);
        if (error != null) {
            playerRef.sendMessage(error);
        }
        return true;
    }
}
