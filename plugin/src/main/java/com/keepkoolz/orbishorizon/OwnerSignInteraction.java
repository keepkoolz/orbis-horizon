package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.logging.Level;

/**
 * Interaction "Orbis_Owner_Sign": using an owner sign of a village house. The sign of a player says whose house it is (from the registry),
 * the sign of a villager names the villager that lives there. A sign without an owner on record says nothing.
 */
public class OwnerSignInteraction extends SimpleInstantInteraction {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public static final String TYPE_ID = "Orbis_Owner_Sign";

    public static final BuilderCodec<OwnerSignInteraction> CODEC = BuilderCodec
            .builder(OwnerSignInteraction.class, OwnerSignInteraction::new, SimpleInstantInteraction.CODEC)
            .documentation("Tells whose house the owner sign belongs to.")
            .build();

    public OwnerSignInteraction() {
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
                    BlockType block = SectionBlocks.typeAt(new SectionReader(world.getChunkStore()), x, y, z);
                    String id = block == null ? null : block.getId();
                    if (OwnerSigns.PLAYER_ID.equals(id)) {
                        OwnerSigns.Entry e = OwnerSigns.liveAt(world, x, y, z);
                        if (e != null && openResale(world, store, ref, player, p, e, x, y, z)) {
                            return;
                        }
                        if (e != null && !e.name().isBlank()) {
                            player.sendMessage(Texts.t("village.owner.sign.player").param("name", e.name()));
                        }
                    } else if (OwnerSigns.VILLAGER_ID.equals(id)) {
                        String name = VillageResidents.ownerAt(world.getName(), x, y, z);
                        if (name != null) {
                            player.sendMessage(Texts.t("village.owner.sign.villager").param("name", name));
                        }
                    }
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Owner sign not handled");
                    Telemetry.error("owner-sign", e, null, "interact");
                }
            });
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Owner sign interaction failed");
            Telemetry.error("owner-sign", e, null, "interact");
        }
    }

    /**
     * Opens the page that puts a house up for sale when the sign is the owner sign of the player and stands on the sale cell of a house they
     * own, not listed, with a price. The sign of a house already listed (its for sale sign could not be placed) opens the page that takes it
     * off the market. False when the sign offers nothing. World thread.
     */
    private static boolean openResale(World world, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Player p,
                                      OwnerSigns.Entry sign, int x, int y, int z) {
        try {
            VillageLocks.Building b = VillageLocks.saleAt(world.getName(), x, y, z);
            if (b == null || b.sale == null || !player.getUuid().equals(sign.owner())) {
                return false;
            }
            HouseResale.Offer offer = HouseResale.offer(b.owner, b.listed, player.getUuid());
            if (offer == HouseResale.Offer.LIST && b.sale.price() > 0) {
                p.getPageManager().openCustomPage(ref, store, new HouseResalePage(player, world, b, false));
                return true;
            }
            if (offer == HouseResale.Offer.WITHDRAW) {
                p.getPageManager().openCustomPage(ref, store, new HouseResalePage(player, world, b, true));
                return true;
            }
            return false;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House resale page not opened");
            Telemetry.error("village-resale", e, null, "interact");
            return false;
        }
    }
}
