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

import java.util.logging.Level;

/**
 * Interaction "Orbis_House_Sale": using the for sale sign (Orbis_Village_Sign_For_Sale block). Opens the purchase page when the sign is
 * the one declared by a building of a generated settlement that can be bought, or of a house its owner put up for sale (the owner
 * gets the page that takes it off the market). A sign placed anywhere else does nothing.
 */
public class HouseSaleInteraction extends SimpleInstantInteraction {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public static final String TYPE_ID = "Orbis_House_Sale";

    public static final BuilderCodec<HouseSaleInteraction> CODEC = BuilderCodec
            .builder(HouseSaleInteraction.class, HouseSaleInteraction::new, SimpleInstantInteraction.CODEC)
            .documentation("Opens the purchase page of the village house the sign belongs to.")
            .build();

    public HouseSaleInteraction() {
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
                    VillageLocks.Building b = VillageLocks.saleAt(world.getName(), x, y, z);
                    if (b != null && b.listed) {
                        // a house its owner put up for sale: the owner may take it off the market, anyone else may buy it
                        if (HouseResale.offer(b.owner, true, player.getUuid()) == HouseResale.Offer.WITHDRAW) {
                            p.getPageManager().openCustomPage(ref, store, new HouseResalePage(player, world, b, true));
                            return;
                        }
                    }
                    switch (HouseSale.state(b, TransitSettings.generatedVillagesEditable())) {
                        case NOT_FOR_SALE -> {
                        }
                        case FREE -> player.sendMessage(Texts.t("village.sale.free"));
                        case BOUGHT -> player.sendMessage(Texts.t("village.sale.alreadyBought"));
                        case OPEN -> p.getPageManager().openCustomPage(ref, store, new HouseSalePage(player, world, b));
                    }
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("House sale sign not handled");
                    Telemetry.error("village-sale", e, null, "interact");
                }
            });
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House sale interaction failed");
            Telemetry.error("village-sale", e, null, "interact");
        }
    }
}
