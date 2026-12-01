package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Direct hiring of the pilot of a tavern: the player picks one of his vehicles and pays the price of the pilot contract, no
 * contract item is involved. A vehicle in flight has no registry entry (it is removed at take-off), so the registry alone tells
 * which vehicles are landed.
 */
final class TavernPilotHire {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private TavernPilotHire() {
    }

    /** True if the player can hire a pilot for this vehicle: his own, of a type with a pilot post, without crew, not being recalled. Pure. */
    static boolean eligible(BalloonRegistry.Entry e, UUID player) {
        return e != null && player != null && player.equals(e.owner()) && Deployables.crewOf(e.kind()) != null
                && e.crew() == null && e.recall() == null;
    }

    /** The vehicles of the player that can get a pilot, nearest first. On the world thread. */
    static List<BalloonRegistry.Entry> vehicles(World world, UUID player, Vector3d from) {
        List<BalloonRegistry.Entry> out = new ArrayList<>();
        for (BalloonRegistry.Entry e : BalloonRegistry.allIn(world)) {
            if (eligible(e, player)) {
                out.add(e);
            }
        }
        out.sort(Comparator.comparingDouble(e -> distanceSq(e, from)));
        return out;
    }

    static double distanceSq(BalloonRegistry.Entry e, Vector3d from) {
        double dx = e.x() - from.x;
        double dy = e.y() - from.y;
        double dz = e.z() - from.z;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Hires the pilot of the tavern for a vehicle. Reads the entry again and refuses, without taking anything, if the player no
     * longer holds the pilot or the vehicle is no longer eligible. Returns the message to show on failure, null when hired (the
     * success message is sent here). On the world thread.
     */
    static Message hire(Store<EntityStore> store, Ref<EntityStore> playerRef, PlayerRef player, World world, String placeKey,
                        long specSeed, Vector3i origin, Rotation rotation, String kind) {
        try {
            if (!VillageResidentInteraction.holdsPilot(placeKey, player.getUuid())) {
                return Texts.t("village.pilot.hire.expired");
            }
            // The day and the pilot of the day are read now, not when the window opened.
            long day = ResidentDraw.dayOf(store.getResource(WorldTimeResource.getResourceType()).getGameTime());
            if (!stillThere(specSeed, day, ResidentsRegistry.hiredDay(world.getName(), placeKey))) {
                return Texts.t("village.pilot.hire.gone");
            }
            long pilotSeed = ResidentDraw.pilotSeed(specSeed, day);
            BalloonRegistry.Entry entry = BalloonRegistry.get(world, origin, rotation, kind);
            if (!eligible(entry, player.getUuid())) {
                return Texts.t("village.pilot.hire.gone");
            }
            Message refused = PilotContract.pay(store, playerRef);
            if (refused != null) {
                return refused;
            }
            // The price is paid: the registration decides. If it fails the price goes back and the NPC stays.
            BalloonRegistry.Entry crewed = null;
            try {
                crewed = BalloonRegistry.setCrew(world, origin, rotation, kind, new CrewRecord(null, pilotSeed, CrewRecord.Post.HELM));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Tavern pilot not registered");
                Telemetry.error("residents", e, kind, "pilot.register");
            }
            if (needsRefund(crewed)) {
                PilotContract.refund(store, playerRef);
                return Texts.t("village.pilot.hire.failed");
            }
            // The hiring went through: each step below is guarded so that a failure does not report a failed purchase.
            try {
                VillageResidents.removeNow(store, world, placeKey);
            } catch (RuntimeException e) {
                warn(e, kind, "pilot.remove");
            }
            try {
                ResidentsRegistry.setHiredDay(world.getName(), placeKey, day);
            } catch (RuntimeException e) {
                warn(e, kind, "pilot.hiredDay");
            }
            VillageResidentInteraction.releasePilot(placeKey);
            try {
                AirshipCrew.ensure(world, crewed);
            } catch (RuntimeException e) {
                warn(e, kind, "pilot.ensure");
            }
            Telemetry.count("village.pilot_hired");
            try {
                player.sendMessage(Texts.t("village.pilot.hire.done").param("vehicle",
                        VehicleRecall.nameOf(entry.id(), entry.kind(), player)));
            } catch (RuntimeException e) {
                warn(e, kind, "pilot.message");
            }
            return null;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Tavern pilot hiring failed");
            Telemetry.error("residents", e, kind, "pilot.hire");
            return Texts.t("crew.contract.failed");
        }
    }

    /** True if the pilot of the place is in the tavern on that day (drawn present and not hired that day). Pure. */
    static boolean stillThere(long specSeed, long day, Long hiredDay) {
        return ResidentDraw.pilotPresent(specSeed, day, hiredDay);
    }

    /** True if the registration of the pilot failed (no entry came back), so the price must be given back. Pure. */
    static boolean needsRefund(BalloonRegistry.Entry crewed) {
        return crewed == null;
    }

    private static void warn(RuntimeException e, String kind, String phase) {
        LOGGER.at(Level.WARNING).withCause(e).log("Tavern pilot hiring step failed: %s", phase);
        Telemetry.error("residents", e, kind, phase);
    }
}
