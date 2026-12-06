package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Page of the owner of a bought house: puts the house up for sale from the owner sign, or takes it off the market from the for sale sign.
 * Texts are set from Java. The sign on the sale cell is swapped between the owner sign and the for sale sign, keeping its rotation.
 */
final class HouseResalePage extends InteractiveCustomUIPage<HouseResalePage.Data> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int SET_BLOCK_NO_PARTICLES = 4;
    static final String SIGN_FOR_SALE = "Orbis_Village_Sign_For_Sale";
    private static final String ZONE = "village-resale";

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final World world;
    private final VillageLocks.Building building;
    private final boolean withdraw;

    HouseResalePage(PlayerRef player, World world, VillageLocks.Building building, boolean withdraw) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.world = world;
        this.building = building;
        this.withdraw = withdraw;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        cmd.append("Pages/Village_RoomRental.ui");
        if (withdraw) {
            cmd.set("#TitleText.Text", Texts.t("village.resale.withdraw.title"));
            cmd.set("#Body.Text", Texts.t("village.resale.withdraw.body"));
            cmd.set("#ActionButton.Text", Texts.t("village.resale.withdraw"));
        } else {
            int price = building.sale == null ? 0 : building.sale.price();
            cmd.set("#TitleText.Text", Texts.t("village.resale.title"));
            cmd.set("#Body.Text", Texts.t("village.resale.body").param("essence", price));
            cmd.set("#ActionButton.Text", Texts.t("village.resale.list"));
        }
        cmd.set("#CancelButton.Text", Texts.t("village.resale.cancel"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#ActionButton", EventData.of("Action", "Act"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CancelButton", EventData.of("Action", "Cancel"));
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        try {
            if (!"Act".equals(data.action)) {
                close();
                return;
            }
            // Page events are handled on the world thread of the player.
            if (withdraw) {
                withdraw(store);
            } else {
                list(store);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House resale page action failed");
            Telemetry.error(ZONE, e, null, withdraw ? "withdraw" : "list");
        }
        close();
    }

    /** The building as the registry holds it now, null when the sign no longer belongs to one. The registry may have rebuilt its buildings. */
    private VillageLocks.Building relocate(World current) {
        return current == world && building.sale != null ? VillageLocks.saleAt(current.getName(), building.sale.x(), building.sale.y(), building.sale.z()) : null;
    }

    /** Puts the house up for sale: listed in the registry, the owner sign replaced by the for sale sign, every door shut. */
    private void list(Store<EntityStore> store) {
        World current = store.getExternalData().getWorld();
        VillageLocks.Building live = relocate(current);
        UUID who = playerRef.getUuid();
        if (live == null || live.sale == null || live.sale.price() <= 0 || HouseResale.offer(live.owner, live.listed, who) != HouseResale.Offer.LIST) {
            return;
        }
        GeneratedSettlement.Sale sale = live.sale;
        OwnerSigns.Entry sign = OwnerSigns.liveAt(current, sale.x(), sale.y(), sale.z());
        if (sign == null || !who.equals(sign.owner())) {
            return;
        }
        if (!VillageLocks.list(live, who)) {
            return;
        }
        int rotation = OwnerSigns.rotationAt(current, sale.x(), sale.y(), sale.z());
        if (setSign(current, sale, SIGN_FOR_SALE, rotation)) {
            OwnerSigns.remove(current.getName(), sale.x(), sale.y(), sale.z());
        } else {
            LOGGER.at(Level.WARNING).log("For sale sign not placed: the house is listed with its owner sign still up");
            Telemetry.error(ZONE, new IllegalStateException("for sale sign not placed"), null, "sign");
        }
        closeDoors(current, live);
        playerRef.sendMessage(Texts.t("village.resale.listed"));
    }

    /** Takes the house off the market and puts the owner sign back. */
    private void withdraw(Store<EntityStore> store) {
        World current = store.getExternalData().getWorld();
        VillageLocks.Building live = relocate(current);
        UUID who = playerRef.getUuid();
        if (live == null || live.sale == null || HouseResale.offer(live.owner, live.listed, who) != HouseResale.Offer.WITHDRAW) {
            return;
        }
        if (!VillageLocks.unlist(live, who)) {
            return;
        }
        restoreOwnerSign(current, live, playerRef);
        playerRef.sendMessage(Texts.t("village.resale.withdrawn"));
    }

    /**
     * Puts the owner sign of the player back on the sale cell, turned as the sign it replaces. When that fails the cell is emptied and the
     * sign item goes to the player (at their feet when the inventory is full). World thread.
     */
    static void restoreOwnerSign(World current, VillageLocks.Building live, PlayerRef owner) {
        GeneratedSettlement.Sale sale = live.sale;
        int rotation = OwnerSigns.rotationAt(current, sale.x(), sale.y(), sale.z());
        if (OwnerSigns.placePlayerSign(current, sale, rotation, owner.getUuid(), owner.getUsername())) {
            return;
        }
        LOGGER.at(Level.WARNING).log("Owner sign not put back after the withdrawal, given to the owner, the for sale sign is removed");
        Telemetry.error(ZONE, new IllegalStateException("owner sign not put back"), null, "sign");
        HouseSalePage.removeSign(current, live);
        OwnerSigns.giveToBuyer(owner, owner.getUuid(), owner.getUsername());
    }

    /** Replaces the block on the sale cell, keeping its rotation. False when it could not be done, the failure is logged. */
    private static boolean setSign(World current, GeneratedSettlement.Sale sale, String blockKey, int rotation) {
        try {
            ChunkStore chunks = current.getChunkStore();
            if (!SectionBlocks.sectionsLoaded(chunks, sale.x(), sale.y(), sale.z(), sale.x(), sale.y(), sale.z())) {
                return false;
            }
            return SectionBlocks.setAt(chunks, sale.x(), sale.y(), sale.z(), blockKey, rotation, SET_BLOCK_NO_PARTICLES);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House sign not swapped");
            Telemetry.error(ZONE, e, null, "sign");
            return false;
        }
    }

    /** Shuts every door of the building, the way the room give-back shuts its door. A failure is logged. */
    private static void closeDoors(World current, VillageLocks.Building live) {
        try {
            ApiWorldAccess access = new ApiWorldAccess();
            for (GeneratedSettlement.Cell d : live.doors) {
                access.closeDoor(current, d.x(), d.y(), d.z());
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House doors not closed");
            Telemetry.error(ZONE, e, null, "list");
        }
    }
}
