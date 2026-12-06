package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Interaction "Orbis_Room_Rental": using the sign above the door of an inn room. Opens the rental page when the room is free, the page to
 * give it back to its tenant, and tells anyone else who holds it. A sign that is not the sign of a registered room does nothing.
 */
public class RoomRentalInteraction extends SimpleInstantInteraction {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public static final String TYPE_ID = "Orbis_Room_Rental";

    public static final BuilderCodec<RoomRentalInteraction> CODEC = BuilderCodec
            .builder(RoomRentalInteraction.class, RoomRentalInteraction::new, SimpleInstantInteraction.CODEC)
            .documentation("Opens the page to rent or give back the inn room the sign belongs to.")
            .build();

    public RoomRentalInteraction() {
    }

    @Override
    protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldownHandler) {
        try {
            Ref<EntityStore> ref = context.getEntity();
            BlockPosition target = context.getTargetBlock();
            World world = ((EntityStore) context.getCommandBuffer().getExternalData()).getWorld();
            if (target == null) {
                return;
            }
            int x = target.x;
            int y = target.y;
            int z = target.z;
            // The page and the messages are handled outside the interaction processing, on the world thread.
            world.execute(() -> {
                try {
                    if (!ref.isValid()) {
                        return;
                    }
                    Store<EntityStore> store = world.getEntityStore().getStore();
                    PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
                    Player p = store.getComponent(ref, Player.getComponentType());
                    if (player == null || p == null) {
                        return;
                    }
                    VillageLocks.RoomRef room = VillageLocks.roomSignAt(world.getName(), x, y, z);
                    if (room == null) {
                        return;
                    }
                    VillageLocks.Tenant tenant = VillageLocks.tenantOf(room.building(), room.room());
                    UUID who = player.getUuid();
                    switch (RoomRental.offer(tenant == null ? null : tenant.uuid(), VillageLocks.hasRoomIn(room.building(), who), who)) {
                        case RENT -> p.getPageManager().openCustomPage(ref, store, new RoomRentalPage(player, world, room, false));
                        case GIVE_BACK -> p.getPageManager().openCustomPage(ref, store, new RoomRentalPage(player, world, room, true));
                        case ALREADY_HERE -> player.sendMessage(Texts.t("village.room.alreadyHere"));
                        case OWNED_BY_OTHER -> player.sendMessage(Texts.t("village.room.ownedBy").param("name", tenant.name()));
                    }
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Room sign not handled");
                    Telemetry.error("village-room", e, null, "interact");
                }
            });
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Room rental interaction failed");
            Telemetry.error("village-room", e, null, "interact");
        }
    }
}
