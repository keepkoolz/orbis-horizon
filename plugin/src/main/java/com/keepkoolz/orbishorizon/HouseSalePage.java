package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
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
import java.util.logging.Level;

/**
 * Purchase page of a village house: title, settlement name, price, and the Buy and Cancel buttons. Texts are set from Java. The same page
 * buys back the house of a villager owner (twice the price, the villager leaves for good).
 */
final class HouseSalePage extends InteractiveCustomUIPage<HouseSalePage.Data> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int SET_BLOCK_NO_PARTICLES = 4;

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    /** The villager owner whose house is bought back: its place and first name. */
    record Buyback(String placeId, String ownerName) {
    }

    private final World world;
    private final VillageLocks.Building building;
    private final Buyback buyback;

    HouseSalePage(PlayerRef player, World world, VillageLocks.Building building) {
        this(player, world, building, null);
    }

    HouseSalePage(PlayerRef player, World world, VillageLocks.Building building, Buyback buyback) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.world = world;
        this.building = building;
        this.buyback = buyback;
    }

    private static int priceOf(VillageLocks.Building b, boolean buyback) {
        int price = b.sale == null ? 0 : b.sale.price();
        return buyback ? HouseSale.buybackPrice(price) : price;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        int price = priceOf(building, buyback != null);
        cmd.append("Pages/Village_HouseSale.ui");
        if (buyback != null) {
            cmd.set("#TitleText.Text", Texts.t("village.owner.buy.title").param("name", buyback.ownerName()));
            cmd.set("#Body.Text", VillageCommand.named(Texts.t("village.owner.buy.body").param("name", buyback.ownerName()), building.settlement, "settlement"));
        } else if (building.listed) {
            cmd.set("#TitleText.Text", Texts.t(HouseSale.titleKey(building.prefab)));
            cmd.set("#Body.Text", Texts.t("village.resale.buy.body").param("essence", price));
        } else {
            cmd.set("#TitleText.Text", Texts.t(HouseSale.titleKey(building.prefab)));
            cmd.set("#Body.Text", VillageCommand.named(Texts.t("village.sale.body"), building.settlement));
        }
        cmd.set("#Price.Text", Texts.t("village.sale.price").param("essence", price));
        cmd.set("#BuyButton.Text", Texts.t("village.sale.buy"));
        cmd.set("#CancelButton.Text", Texts.t("village.sale.cancel"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#BuyButton", EventData.of("Action", "Buy"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CancelButton", EventData.of("Action", "Cancel"));
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        try {
            if (!"Buy".equals(data.action)) {
                close();
                return;
            }
            // Page events are handled on the world thread of the player.
            buy(ref, store);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House purchase failed");
            Telemetry.error("village-sale", e, null, "buy");
        }
        close();
    }

    /** Re-reads the state, takes the price, marks the building bought and puts the owner sign in place of the for sale sign. A payment is given back when the sale cannot complete. */
    private void buy(Ref<EntityStore> ref, Store<EntityStore> store) {
        // The registry may have rebuilt its buildings since the page opened: only the live building found again is used.
        World current = store.getExternalData().getWorld();
        VillageLocks.Building live = current == world && building.sale != null
                ? VillageLocks.saleAt(current.getName(), building.sale.x(), building.sale.y(), building.sale.z()) : null;
        if (live == null) {
            playerRef.sendMessage(Texts.t("village.sale.alreadyBought"));
            return;
        }
        boolean setting = TransitSettings.generatedVillagesEditable();
        HouseSale.State state = buyback != null ? HouseSale.buybackState(live, setting) : HouseSale.state(live, setting);
        if (state == HouseSale.State.OPEN && buyback != null && ResidentsRegistry.departed(current.getName(), buyback.placeId())) {
            state = HouseSale.State.BOUGHT; // the villager already left
        }
        if (state != HouseSale.State.OPEN) {
            playerRef.sendMessage(Texts.t(state == HouseSale.State.FREE ? "village.sale.free" : "village.sale.alreadyBought"));
            return;
        }
        if (buyback != null && !VillagerTrust.progress(current.getName(), buyback.placeId(), playerRef.getUuid()).trusted()) {
            playerRef.sendMessage(Texts.t("village.owner.buy.untrusted"));
            return;
        }
        // a house its owner put up for sale: bought from the seller, who is paid, and never by the seller
        java.util.UUID seller = live.listed ? live.owner : null;
        if (seller != null && seller.equals(playerRef.getUuid())) {
            playerRef.sendMessage(Texts.t("village.sale.alreadyBought"));
            return;
        }
        int price = priceOf(live, buyback != null);
        List<TransitFare.Payment> pay = charge(store, ref, price);
        if (pay == null) {
            return;
        }
        boolean marked = false;
        try {
            marked = seller != null ? VillageLocks.sellListed(live, seller, playerRef.getUuid()) : VillageLocks.markBought(live, playerRef.getUuid());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House purchase not registered");
            Telemetry.error("village-sale", e, null, "mark");
        }
        if (!marked) {
            for (TransitFare.Payment p : pay) {
                TransitFare.refundHere(playerRef, p, "village.sale.refunded", "village.sale.refundedDropped");
            }
            playerRef.sendMessage(Texts.t("village.sale.alreadyBought"));
            return;
        }
        try {
            if (buyback != null) {
                villagerLeaves(store, current);
            }
            placeSign(current, live);
            playerRef.sendMessage(VillageCommand.named(Texts.t("village.sale.bought"), live.settlement));
        } finally {
            // the house is sold: the seller is paid even when a step above fails
            if (seller != null) {
                paySeller(seller, pay, price, live);
            }
        }
    }

    /** Records what the seller is owed, the items the buyer paid with, then gives it when the seller is connected. Never throws. */
    private static void paySeller(java.util.UUID seller, List<TransitFare.Payment> pay, int price, VillageLocks.Building live) {
        try {
            List<HousePayouts.Item> items = new ArrayList<>();
            for (TransitFare.Payment p : pay) {
                items.add(new HousePayouts.Item(p.itemId(), p.quantity()));
            }
            String name = live.settlement.name == null ? "" : live.settlement.name;
            HousePayouts.Entry e = HousePayouts.add(seller, items, price, name);
            if (e == null) {
                LOGGER.at(Level.WARNING).log("House payout not recorded: the seller is owed %d life essences", price);
                Telemetry.error("village-resale", new IllegalStateException("house payout not recorded"), null, "payout");
                return;
            }
            HousePayouts.deliver(e, VillageCommand.named(Texts.t("village.resale.sold").param("essence", price), live.settlement, "settlement"));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("House payout not recorded");
            Telemetry.error("village-resale", e, null, "payout");
        }
    }

    /** The villager of a house bought back leaves for good: recorded first, then its NPC is removed at once. Never throws. */
    private void villagerLeaves(Store<EntityStore> store, World current) {
        try {
            ResidentsRegistry.setDeparted(current.getName(), buyback.placeId());
            VillageResidents.removeNow(store, current, buyback.placeId());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Villager owner not removed after the buyback");
            Telemetry.error("village-sale", e, null, "departed");
        }
    }

    /**
     * Takes the price: concentrated essences for the hundreds while the player has some, life essences for the rest
     * ({@link HouseSale#split}). Returns what was taken, or null after telling the player what is missing. World thread.
     */
    private List<TransitFare.Payment> charge(Store<EntityStore> store, Ref<EntityStore> ref, int price) {
        int[] counts = TransitFare.essenceCounts(store, ref);
        HouseSale.Split split = HouseSale.split(price, counts[0], counts[1]);
        if (split == null) {
            playerRef.sendMessage(Texts.t("village.sale.missing").param("essence", HouseSale.missing(price, counts[0], counts[1])));
            return null;
        }
        java.util.UUID payer = playerRef.getUuid();
        List<TransitFare.Payment> pay = new ArrayList<>();
        if (split.concentrated() > 0) {
            pay.add(new TransitFare.Payment(payer, TransitFare.CONCENTRATED, split.concentrated()));
        }
        if (split.essences() > 0) {
            pay.add(new TransitFare.Payment(payer, TransitFare.ESSENCE, split.essences()));
        }
        if (!TransitFare.withdraw(store, ref, pay)) {
            LOGGER.at(Level.WARNING).log("House purchase: cannot withdraw the price despite the counts");
            playerRef.sendMessage(Texts.t("village.payment.failed"));
            return null;
        }
        return pay;
    }

    /**
     * Replaces the for sale sign by the owner sign of the buyer, turned as the sign it replaces. When that fails the sign is replaced by air
     * and the buyer gets the owner sign in the inventory (at their feet when it is full). The house is bought either way.
     */
    private void placeSign(World world, VillageLocks.Building live) {
        GeneratedSettlement.Sale sale = live.sale;
        int rotation = OwnerSigns.rotationAt(world, sale.x(), sale.y(), sale.z());
        if (OwnerSigns.placePlayerSign(world, sale, rotation, playerRef.getUuid(), playerRef.getUsername())) {
            return;
        }
        LOGGER.at(Level.WARNING).log("Owner sign not placed after the purchase, given to the buyer, the for sale sign is removed");
        removeSign(world, live);
        OwnerSigns.giveToBuyer(playerRef, playerRef.getUuid(), playerRef.getUsername());
    }

    static void removeSign(World world, VillageLocks.Building live) {
        try {
            GeneratedSettlement.Sale sale = live.sale;
            ChunkStore chunks = world.getChunkStore();
            if (SectionBlocks.sectionsLoaded(chunks, sale.x(), sale.y(), sale.z(), sale.x(), sale.y(), sale.z())) {
                SectionBlocks.setAt(chunks, sale.x(), sale.y(), sale.z(), BlockType.EMPTY_KEY, SET_BLOCK_NO_PARTICLES);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Sale sign not removed");
            Telemetry.error("village-sale", e, null, "sign");
        }
    }
}
