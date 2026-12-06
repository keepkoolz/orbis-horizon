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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Page of an inn room sign: rents a free room for its price, or gives a room back to its tenant. Texts are set from Java. The sign is
 * swapped between its free and rented blocks, keeping its rotation.
 */
final class RoomRentalPage extends InteractiveCustomUIPage<RoomRentalPage.Data> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int SET_BLOCK_NO_PARTICLES = 4;
    private static final String SIGN_FREE = "Orbis_Village_Sign_Room";
    private static final String SIGN_RENTED = "Orbis_Village_Sign_Room_Rented";

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final World world;
    private final VillageLocks.RoomRef room;
    private final boolean giveBack;

    RoomRentalPage(PlayerRef player, World world, VillageLocks.RoomRef room, boolean giveBack) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.world = world;
        this.room = room;
        this.giveBack = giveBack;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        cmd.append("Pages/Village_RoomRental.ui");
        if (giveBack) {
            cmd.set("#TitleText.Text", Texts.t("village.room.giveBack.title"));
            cmd.set("#Body.Text", Texts.t("village.room.giveBack.body"));
            cmd.set("#ActionButton.Text", Texts.t("village.room.giveBack"));
        } else {
            cmd.set("#TitleText.Text", Texts.t("village.room.title"));
            cmd.set("#Body.Text", VillageCommand.named(Texts.t("village.room.body").param("essence", RoomRental.PRICE), room.building().settlement));
            cmd.set("#ActionButton.Text", Texts.t("village.room.rent"));
        }
        cmd.set("#CancelButton.Text", Texts.t("village.room.cancel"));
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
            if (giveBack) {
                giveBack(store);
            } else {
                rent(ref, store);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Room page action failed");
            Telemetry.error("village-room", e, null, giveBack ? "giveback" : "rent");
        }
        close();
    }

    /** The cell of the sign of the room, null when the room has none. */
    private GeneratedSettlement.Cell signCell() {
        GeneratedSettlement.Room r = room.building().rooms.get(room.room());
        return r == null ? null : r.sign();
    }

    /** The room as the registry holds it now, null when the sign no longer belongs to it. The registry may have rebuilt its buildings. */
    private VillageLocks.RoomRef relocate(World current) {
        GeneratedSettlement.Cell sign = signCell();
        return current == world && sign != null ? VillageLocks.roomSignAt(current.getName(), sign.x(), sign.y(), sign.z()) : null;
    }

    /** Takes the price, records the tenant and puts the rented sign in place. A payment is given back when the room cannot be recorded. */
    private void rent(Ref<EntityStore> ref, Store<EntityStore> store) {
        World current = store.getExternalData().getWorld();
        VillageLocks.RoomRef live = relocate(current);
        UUID who = playerRef.getUuid();
        VillageLocks.Tenant tenant = live == null ? null : VillageLocks.tenantOf(live.building(), live.room());
        if (live == null || RoomRental.offer(tenant == null ? null : tenant.uuid(), VillageLocks.hasRoomIn(live.building(), who), who)
                != RoomRental.Offer.RENT) {
            playerRef.sendMessage(Texts.t(live != null && tenant == null ? "village.room.alreadyHere" : "village.room.taken"));
            return;
        }
        List<TransitFare.Payment> pay = charge(store, ref);
        if (pay == null) {
            return;
        }
        boolean rented = false;
        try {
            rented = VillageLocks.rent(live.building(), live.room(), who, playerRef.getUsername());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Room rental not registered");
            Telemetry.error("village-room", e, null, "rent");
        }
        if (!rented) {
            refund(pay);
            playerRef.sendMessage(Texts.t("village.room.taken"));
            return;
        }
        swapSign(current, live, SIGN_RENTED);
        VillageResidents.evictRoom(store, current, live);
        playerRef.sendMessage(Texts.t("village.room.rented"));
    }

    private void refund(List<TransitFare.Payment> pay) {
        try {
            for (TransitFare.Payment p : pay) {
                TransitFare.refundHere(playerRef, p, "village.sale.refunded", "village.sale.refundedDropped");
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Room payment not refunded");
            Telemetry.error("village-room", e, null, "refund");
        }
    }

    /** Frees the room, puts the free sign back and shuts the door. The chest is left as it is. */
    private void giveBack(Store<EntityStore> store) {
        World current = store.getExternalData().getWorld();
        VillageLocks.RoomRef live = relocate(current);
        if (live == null || !VillageLocks.giveBack(live.building(), live.room(), playerRef.getUuid())) {
            return;
        }
        swapSign(current, live, SIGN_FREE);
        try {
            List<GeneratedSettlement.Cell> doors = live.building().rooms.get(live.room()).door();
            if (!doors.isEmpty()) {
                GeneratedSettlement.Cell d = doors.get(0);
                new ApiWorldAccess().closeDoor(current, d.x(), d.y(), d.z());
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Room door not closed");
            Telemetry.error("village-room", e, null, "giveback");
        }
        playerRef.sendMessage(Texts.t("village.room.givenBack"));
    }

    /** Replaces the sign of the room by another block, keeping its rotation. A failure is logged and changes nothing else. */
    private static void swapSign(World current, VillageLocks.RoomRef live, String blockKey) {
        try {
            GeneratedSettlement.Cell c = live.building().rooms.get(live.room()).sign();
            if (c == null) {
                return;
            }
            ChunkStore chunks = current.getChunkStore();
            if (!SectionBlocks.sectionsLoaded(chunks, c.x(), c.y(), c.z(), c.x(), c.y(), c.z())) {
                return;
            }
            int rotation = OwnerSigns.rotationAt(current, c.x(), c.y(), c.z());
            if (!SectionBlocks.setAt(chunks, c.x(), c.y(), c.z(), blockKey, rotation, SET_BLOCK_NO_PARTICLES)) {
                LOGGER.at(Level.WARNING).log("Room sign not swapped");
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Room sign not swapped");
            Telemetry.error("village-room", e, null, "sign");
        }
    }

    /** Takes the price like the house purchase. Returns what was taken, or null after telling the player what is missing. World thread. */
    private List<TransitFare.Payment> charge(Store<EntityStore> store, Ref<EntityStore> ref) {
        int[] counts = TransitFare.essenceCounts(store, ref);
        HouseSale.Split split = HouseSale.split(RoomRental.PRICE, counts[0], counts[1]);
        if (split == null) {
            playerRef.sendMessage(Texts.t("village.sale.missing").param("essence", HouseSale.missing(RoomRental.PRICE, counts[0], counts[1])));
            return null;
        }
        UUID payer = playerRef.getUuid();
        List<TransitFare.Payment> pay = new ArrayList<>();
        if (split.concentrated() > 0) {
            pay.add(new TransitFare.Payment(payer, TransitFare.CONCENTRATED, split.concentrated()));
        }
        if (split.essences() > 0) {
            pay.add(new TransitFare.Payment(payer, TransitFare.ESSENCE, split.essences()));
        }
        if (!TransitFare.withdraw(store, ref, pay)) {
            LOGGER.at(Level.WARNING).log("Room rental: cannot withdraw the price despite the counts");
            playerRef.sendMessage(Texts.t("village.payment.failed"));
            return null;
        }
        return pay;
    }
}
