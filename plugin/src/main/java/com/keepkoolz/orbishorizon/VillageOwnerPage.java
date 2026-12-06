package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.keepkoolz.orbishorizon.api.ResidentSpec;

import java.util.List;
import java.util.logging.Level;

/**
 * Page of a villager owner: the order of the day, how many times the player has helped, and the buttons Hand over, Buy the house and
 * Leave. Handing over is all or nothing and counts once per game day. Texts are set from Java.
 */
final class VillageOwnerPage extends InteractiveCustomUIPage<VillageOwnerPage.Data> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String ZONE = "village-order";

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    /** Outcome of handing over the order of the day. */
    enum Give { DONE, TRUSTED_NOW, MISSING, TOMORROW, ALREADY_TRUSTED, NO_ORDER }

    private final World world;
    private final ResidentSpec spec;
    private final VillageLocks.Building house;

    VillageOwnerPage(PlayerRef player, World world, ResidentSpec spec, VillageLocks.Building house) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.world = world;
        this.spec = spec;
        this.house = house;
    }

    /**
     * What handing over does, checked in this order: trust already earned, no order, already handed over today, not enough items,
     * then the order that reaches the threshold, or any other. Pure.
     */
    static Give give(VillagerTrust.Progress p, long day, ResidentSpec.Order order, int held) {
        if (p.trusted()) {
            return Give.ALREADY_TRUSTED;
        }
        if (order == null) {
            return Give.NO_ORDER;
        }
        if (!VillagerTrust.mayDeliver(p, day)) {
            return Give.TOMORROW;
        }
        if (held < order.quantity()) {
            return Give.MISSING;
        }
        return p.count() + 1 >= VillagerTrust.THRESHOLD ? Give.TRUSTED_NOW : Give.DONE;
    }

    /** Opens the page for the player. Returns false when it did not open. On the world thread. */
    static boolean open(World world, Store<EntityStore> store, Ref<EntityStore> player, PlayerRef ref, ResidentSpec spec,
                        VillageLocks.Building house) {
        try {
            Player p = store.getComponent(player, Player.getComponentType());
            if (p == null) {
                return false;
            }
            p.getPageManager().openCustomPage(player, store, new VillageOwnerPage(ref, world, spec, house));
            return true;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Villager page not opened");
            Telemetry.error(ZONE, e, null, "open");
            return false;
        }
    }

    private static long today(Store<EntityStore> store) {
        return ResidentDraw.dayOf(store.getResource(WorldTimeResource.getResourceType()).getGameTime());
    }

    private HouseSale.State buybackState() {
        return HouseSale.buybackState(house, TransitSettings.generatedVillagesEditable());
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        try {
            cmd.append("Pages/Village_Owner.ui");
            String name = VillageResidents.ownerFirstName(spec);
            VillagerTrust.Progress progress = VillagerTrust.progress(world.getName(), spec.placeId(), playerRef.getUuid());
            ResidentSpec.Order order = VillagerOrders.ofDay(spec, today(store));
            HouseSale.State state = buybackState();
            boolean showOrder = !progress.trusted() && order != null;
            cmd.set("#TitleText.Text", name == null ? "" : name);
            if (progress.trusted()) {
                cmd.set("#Body.Text", Texts.t("village.order.trusted"));
            } else if (state == HouseSale.State.FREE) {
                cmd.set("#Body.Text", Texts.t("village.owner.free"));
            } else {
                cmd.set("#Body.Text", Texts.t("village.resident.owner.line" + VillageResidentInteraction.ownerLineIndex(java.util.concurrent.ThreadLocalRandom.current())));
            }
            cmd.set("#Order.Visible", showOrder);
            cmd.set("#Progress.Visible", showProgress(progress));
            if (showOrder) {
                cmd.set("#OrderIcon.ItemId", VillageShopPage.safeItemId(order.item()));
                cmd.set("#OrderText.Text", wanted(playerRef.getLanguage(), order.quantity(), order.item()));
            }
            cmd.set("#Progress.Text", Texts.t("village.order.progress").param("count", progress.count()).param("total", VillagerTrust.THRESHOLD));
            cmd.set("#GiveButton.Visible", showOrder);
            cmd.set("#GiveButton.Text", Texts.t("village.order.give"));
            cmd.set("#BuybackButton.Visible", HouseSale.buybackOffered(state, progress.trusted()));
            cmd.set("#BuybackButton.Text", Texts.t("village.order.buyback"));
            cmd.set("#CloseButton.Text", Texts.t("village.order.close"));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#GiveButton", EventData.of("Action", "Give"));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#BuybackButton", EventData.of("Action", "Buyback"));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "Close"));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Villager page not built");
            Telemetry.error(ZONE, e, null, "open");
        }
    }

    /** The progress line shows once the player has handed over something, and until the trust is won. Pure. */
    static boolean showProgress(VillagerTrust.Progress p) {
        return !p.trusted() && p.count() > 0;
    }

    /** The order line. The item name is translated here, in the player's language: a label does not resolve a nested message. */
    static Message wanted(String lang, int count, String item) {
        return Texts.t("village.order.wanted").param("count", count).param("item", ItemNames.label(lang, item));
    }

    /** The line that tells how many items of the order are still missing. */
    static Message missing(String lang, int count, String item) {
        return Texts.t("village.order.missing").param("count", count).param("item", ItemNames.label(lang, item));
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        // Page events are handled on the world thread of the player.
        try {
            if ("Give".equals(data.action)) {
                give(ref, store);
            } else if ("Buyback".equals(data.action)) {
                buyback(ref, store);
                return;
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Villager order failed");
            Telemetry.error(ZONE, e, null, "give");
        }
        close();
    }

    private void buyback(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            String name = VillageResidents.ownerFirstName(spec);
            Player p = store.getComponent(ref, Player.getComponentType());
            if (house == null || name == null || p == null) {
                close();
                return;
            }
            if (!VillagerTrust.progress(world.getName(), spec.placeId(), playerRef.getUuid()).trusted()) {
                playerRef.sendMessage(Texts.t("village.owner.buy.untrusted"));
                close();
                return;
            }
            p.getPageManager().openCustomPage(ref, store, new HouseSalePage(playerRef, world, house, new HouseSalePage.Buyback(spec.placeId(), name)));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Buyback page not opened");
            Telemetry.error(ZONE, e, null, "give");
            close();
        }
    }

    /** Re-reads the progress, the order of the day and the bag, then hands the order over or tells why not. Never partial. */
    private void give(Ref<EntityStore> ref, Store<EntityStore> store) {
        String worldName = world.getName();
        java.util.UUID uuid = playerRef.getUuid();
        long day = today(store);
        VillagerTrust.Progress progress = VillagerTrust.progress(worldName, spec.placeId(), uuid);
        ResidentSpec.Order order = VillagerOrders.ofDay(spec, day);
        int held = 0;
        if (order != null) {
            try {
                held = TransitFare.countOf(store, ref, order.item());
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Items of the order not counted");
                Telemetry.error(ZONE, e, null, "give");
            }
        }
        Give result = give(progress, day, order, held);
        switch (result) {
            case DONE, TRUSTED_NOW -> {
                boolean taken = TransitFare.withdraw(store, ref, List.of(new TransitFare.Payment(uuid, order.item(), order.quantity())));
                if (!taken) {
                    playerRef.sendMessage(Texts.t("village.order.failed"));
                    return;
                }
                VillagerTrust.recordDelivery(worldName, spec.placeId(), uuid, day);
                if (result == Give.TRUSTED_NOW) {
                    playerRef.sendMessage(Texts.t("village.order.trustGranted"));
                } else {
                    playerRef.sendMessage(Texts.t("village.order.thanks"));
                }
            }
            case MISSING -> playerRef.sendMessage(missing(playerRef.getLanguage(), order.quantity() - held, order.item()));
            case TOMORROW -> playerRef.sendMessage(Texts.t("village.order.tomorrow"));
            case ALREADY_TRUSTED -> playerRef.sendMessage(Texts.t("village.order.trusted"));
            case NO_ORDER -> {
            }
        }
    }
}
