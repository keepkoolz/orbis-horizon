package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

import java.util.logging.Level;

/**
 * Skiff rental at the berth of a boat station: checks, payment, paste at the berth and entry in the rentals table.
 * World thread, never throws.
 */
final class SkiffRental {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private SkiffRental() {
    }

    /** Refusal key (chat key without prefix) or null. Order: pier, rental already running, berth. Pure. */
    static String refusal(boolean hasQuay, boolean alreadyRenting, boolean berthFree) {
        if (!hasQuay) {
            return "skiff.rental.noQuay";
        }
        if (alreadyRenting) {
            return "skiff.rental.already";
        }
        if (!berthFree) {
            return "skiff.rental.berthBusy";
        }
        return null;
    }

    /** World box {minX, minY, minZ, maxX, maxY, maxZ} of the placement box of the skiff put at this origin and rotation. */
    static int[] placementBox(Vector3i origin, Rotation rotation) {
        int[] lo = Deployables.STEAMBOAT_SKIFF_PLACE_MIN;
        int[] hi = Deployables.STEAMBOAT_SKIFF_PLACE_MAX;
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int i = 0; i < 8; i++) {
            Vector3i p = rotation.rotateYaw(new Vector3i((i & 1) == 0 ? lo[0] : hi[0], (i & 2) == 0 ? lo[1] : hi[1],
                    (i & 4) == 0 ? lo[2] : hi[2]), new Vector3i()).add(origin);
            b[0] = Math.min(b[0], p.x);
            b[1] = Math.min(b[1], p.y);
            b[2] = Math.min(b[2], p.z);
            b[3] = Math.max(b[3], p.x);
            b[4] = Math.max(b[4], p.y);
            b[5] = Math.max(b[5], p.z);
        }
        return b;
    }

    /** True if the berth is free: chunks loaded, water and air where the skiff goes, no registered structure in its box. */
    private static boolean berthFree(World world, Vector3i origin, Rotation rotation) {
        int[] box = placementBox(origin, rotation);
        if (!SectionBlocks.sectionsLoaded(world.getChunkStore(), box[0], box[1], box[2], box[3], box[4], box[5])) {
            return false;
        }
        StructureShape shape = Deployables.STEAMBOAT_SKIFF.shapeOrNull();
        if (shape == null) {
            return false;
        }
        if (DeployPlacement.steamboatFault(shape, origin, rotation, DeployPlacement.worldState(world), 0) != null) {
            return false;
        }
        for (BalloonRegistry.Entry e : BalloonRegistry.allIn(world)) {
            if (e.x() >= box[0] && e.x() <= box[3] && e.y() >= box[1] && e.y() <= box[4] && e.z() >= box[2] && e.z() <= box[5]) {
                return false;
            }
        }
        return true;
    }

    /** Rents a skiff to the player at the berth of the station. True if the skiff is placed. World thread, never throws. */
    static boolean rent(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world, TransitNetwork.Station station) {
        TransitFare.Payment paid = null;
        try {
            if (!StationMaster.holds(station, player.getUuid())) {
                player.sendMessage(Texts.t("transit.master.expired"));
                return false;
            }
            boolean hasQuay = station.inNetwork();
            Vector3i origin = hasQuay ? BoatBerth.berthOrigin(station) : null;
            Rotation rotation = hasQuay ? BoatBerth.berthRotation(station) : null;
            boolean renting = SkiffRentals.renting(player.getUuid());
            String refusal = refusal(hasQuay, renting, hasQuay && !renting && berthFree(world, origin, rotation));
            if (refusal != null) {
                player.sendMessage(Texts.t(refusal));
                return false;
            }
            if (TransitSettings.fareEnabled()) {
                paid = TransitFare.charge(store, ref, player);
                if (paid == null) {
                    return false;
                }
            }
            Ownership own = DeployBalloonInteraction.pasteVehicle(world, Deployables.STEAMBOAT_SKIFF, origin, rotation,
                    Ownership.of(player.getUuid(), player.getUsername()), store);
            if (own == null) {
                if (paid != null) {
                    TransitFare.refundHere(player, paid, "skiff.rental.refunded", "skiff.rental.refundedDropped");
                }
                player.sendMessage(Texts.t("skiff.rental.failed"));
                Telemetry.error("boat.skiff.rent", new IllegalStateException("skiff not placed"), Deployables.STEAMBOAT_SKIFF_KIND, "paste");
                return false;
            }
            SkiffRentals.add(own.id(), player.getUuid(), world.getName());
            player.sendMessage(Texts.t("skiff.rental.done"));
            Telemetry.count("boat.skiff.rent");
            return true;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Skiff rental failed");
            Telemetry.error("boat.skiff.rent", e, Deployables.STEAMBOAT_SKIFF_KIND, null);
            return false;
        }
    }
}
