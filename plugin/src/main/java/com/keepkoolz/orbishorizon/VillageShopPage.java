package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.builtin.adventure.shop.barter.BarterItemStack;
import com.hypixel.hytale.builtin.adventure.shop.barter.BarterShopAsset;
import com.hypixel.hytale.builtin.adventure.shop.barter.BarterTrade;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Trade window of a village merchant (the barkeeper of a tavern, the shopkeeper of a bakery, the trapper of a cabin, the witch of a witch house, the farmer of a farm, the peddler of a tavern). It reuses the game's barter window
 * ({@code Pages/BarterPage.ui}, and its own copy of {@code Pages/BarterTradeRow.ui} with a second price slot) with the same selectors, colours and texts as the game's
 * {@code BarterPage}, but the stock belongs to the merchant's building ({@link VillageShopStore}) instead of to the shop asset.
 * A click is checked again on every purchase: stock first, then payment, then the goods. A merchant who buys back an item they sell puts it back on the shelf.
 */
final class VillageShopPage extends InteractiveCustomUIPage<VillageShopPage.Data> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int COLUMNS = 3;
    private static final String GAME_TEXTS = "server.barter.customUI.barterPage.";

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("TradeIndex", Codec.STRING), (d, v) -> d.tradeIndex = v, d -> d.tradeIndex).add()
                .append(new KeyedCodec<>("Quantity", Codec.STRING), (d, v) -> d.quantity = v, d -> d.quantity).add()
                .build();
        String tradeIndex;
        String quantity;
    }

    private final World world;
    private final String placeId;
    private final String shopId;
    /** The merchant NPC the window belongs to; it stays in place while the window is open. */
    private final UUID npc;

    VillageShopPage(PlayerRef player, World world, String placeId, String shopId, UUID npc) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.world = world;
        this.placeId = placeId;
        this.shopId = shopId;
        this.npc = npc;
    }

    /** The id of the shop asset of a merchant kind ("tavern", "bakery", "trapper", "farmer", "farmer_warm", "farmer_cold", "witch" or "peddler"), or null. Pure. */
    static String assetId(String shop) {
        if ("tavern".equals(shop)) {
            return "Orbis_Village_Tavern";
        }
        if ("bakery".equals(shop)) {
            return "Orbis_Village_Bakery";
        }
        if ("trapper".equals(shop)) {
            return "Orbis_Village_Trapper";
        }
        if ("farmer".equals(shop)) {
            return "Orbis_Village_Farmer";
        }
        if ("farmer_warm".equals(shop)) {
            return "Orbis_Village_Farmer_Warm";
        }
        if ("farmer_cold".equals(shop)) {
            return "Orbis_Village_Farmer_Cold";
        }
        if ("witch".equals(shop)) {
            return "Orbis_Village_Witch";
        }
        if ("peddler".equals(shop)) {
            return "Orbis_Village_Peddler";
        }
        return null;
    }

    /** The kind whose title the window shows: the three farmer shops share the title of the farmer. Pure. */
    static String titleKind(String shop) {
        return "farmer_warm".equals(shop) || "farmer_cold".equals(shop) ? "farmer" : shop;
    }

    /**
     * Opens the window of a merchant for a player, or tells him the shop is closed when its asset is missing. The merchant ({@code npc})
     * then stays in place, facing the player, until the window closes ({@link VillageResidents#holdForShop}). On the world thread.
     */
    static void open(World world, Store<EntityStore> store, Ref<EntityStore> player, PlayerRef ref, String placeId, String shop, UUID npc) {
        try {
            String id = assetId(shop);
            if (id == null || asset(shop) == null) {
                ref.sendMessage(Texts.t("village.shop.closed"));
                return;
            }
            Player p = store.getComponent(player, Player.getComponentType());
            if (p == null) {
                return;
            }
            p.getPageManager().openCustomPage(player, store, new VillageShopPage(ref, world, placeId, shop, npc));
            VillageResidents.holdForShop(world, npc, ref.getUuid());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Shop window not opened");
            Telemetry.error("residents", e, shop, "shop.open");
        }
    }

    /** The window closed: the merchant goes back to its round, unless another player has taken it over. */
    @Override
    public void onDismiss(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            UUID player = playerRef.getUuid();
            world.execute(() -> VillageResidents.releaseShop(world, npc, player));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Shop window closing not handled");
            Telemetry.error("residents", e, shopId, "shop.dismiss");
        }
    }

    private static BarterShopAsset asset(String shop) {
        String id = assetId(shop);
        return id == null ? null : BarterShopAsset.getAssetMap().getAsset(id);
    }

    /** The merchant's own world clock. */
    private Instant now() {
        return world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
    }

    /** Trade card: the barter row of the game with a second, smaller price slot (Common/UI/Custom/Pages of the mod). */
    private static final String ROW_UI = "Pages/Village_ShopTradeRow.ui";
    /** Button "Ask for the news" under the trades of a tavern or an inn, and the value of TradeIndex its click sends. */
    private static final String NEWS_UI = "Pages/Village_ShopNews.ui";
    private static final String NEWS = "news";

    // ------------------------------------------------------------------ building the window

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        try {
            BarterShopAsset asset = asset(shopId);
            cmd.append("Pages/BarterPage.ui");
            cmd.set("#ShopTitle.Text", Texts.t("village.shop." + titleKind(shopId) + ".title"));
            if (asset == null) {
                return;
            }
            Instant now = now();
            VillageShopStore.State state = VillageShopStore.current(world.getName(), placeId, asset, now);
            Message timer = refreshTimer(asset, state, now);
            if (timer != null) {
                cmd.set("#RefreshTimer.Text", timer);
            }
            if ("tavern".equals(shopId)) {
                cmd.append("#Content", NEWS_UI);
                cmd.set("#NewsButton.Text", Texts.t("village.shop.news"));
                events.addEventBinding(CustomUIEventBindingType.Activating, "#NewsButton", EventData.of("TradeIndex", NEWS).append("Quantity", "1"), false);
            }
            cmd.clear("#TradeGrid");
            CombinedItemContainer inventory = inventory(ref, store);
            BarterTrade[] trades = VillageShopLogic.resolve(asset, state.seed());
            for (int i = 0; i < trades.length; i++) {
                String row = "#TradeGrid[" + i + "]";
                cmd.append("#TradeGrid", ROW_UI);
                fillRow(cmd, row, trades[i], i < state.stock().length ? state.stock()[i] : 0, inventory, true);
                EventData click = EventData.of("TradeIndex", String.valueOf(i)).append("Quantity", "1");
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #TradeButton", click, false);
                EventData right = EventData.of("TradeIndex", String.valueOf(i)).append("Quantity", "1");
                events.addEventBinding(CustomUIEventBindingType.RightClicking, row + " #TradeButton", right, false);
            }
            if (trades.length % COLUMNS > 0) {
                for (int i = 0; i < COLUMNS - trades.length % COLUMNS; i++) {
                    cmd.append("#TradeGrid", "Pages/BarterGridSpacer.ui");
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Shop window not built");
            Telemetry.error("residents", e, shopId, "shop.build");
        }
    }

    private static CombinedItemContainer inventory(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (ref == null || !ref.isValid()) {
            return null;
        }
        return InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
    }

    /** The restock line of the footer, as the game words it: today, tomorrow or in some days. Null when nothing is due. */
    private static Message refreshTimer(BarterShopAsset asset, VillageShopStore.State state, Instant now) {
        if (asset.getRefreshInterval() == null || !state.nextRestock().isAfter(now)) {
            return null;
        }
        long today = now.getEpochSecond() / WorldTimeResource.SECONDS_PER_DAY;
        long restockDay = state.nextRestock().getEpochSecond() / WorldTimeResource.SECONDS_PER_DAY;
        long days = restockDay - today;
        String time = LocalTime.of(asset.getRestockHour(), 0).toString();
        if (days <= 0) {
            return Message.translation(GAME_TEXTS + "restocksToday").param("restockTime", time);
        }
        if (days == 1) {
            return Message.translation(GAME_TEXTS + "restocksTomorrow").param("restockTime", time);
        }
        return Message.translation(GAME_TEXTS + "restocksInDays").param("days", (int) days);
    }

    /** The items and quantities of one row (when {@code full}), then its price, stock and button state. */
    private void fillRow(UICommandBuilder cmd, String row, BarterTrade trade, int stock, CombinedItemContainer inventory, boolean full) {
        boolean valid = isTradeValid(trade);
        BarterItemStack[] inputs = trade.getInput();
        boolean hasInput = inputs != null && inputs.length > 0;
        Map<String, Integer> price = VillageShopLogic.price(trade);
        String firstId = hasInput ? inputs[0].getItemId() : null;
        Map.Entry<String, Integer> second = VillageShopLogic.secondItem(price);
        if (full) {
            cmd.set(row + " #OutputSlot.ItemId", safeItemId(trade.getOutput().getItemId()));
            cmd.set(row + " #OutputQuantity.Text", trade.getOutput().getQuantity() > 1 ? String.valueOf(trade.getOutput().getQuantity()) : "");
            if (hasInput) {
                int need = price.getOrDefault(firstId, inputs[0].getQuantity());
                cmd.set(row + " #InputSlot.ItemId", safeItemId(firstId));
                cmd.set(row + " #InputQuantity.Text", need > 1 ? String.valueOf(need) : "");
            }
            cmd.set(row + " #Input2SlotContainer.Visible", second != null);
            if (second != null) {
                cmd.set(row + " #Input2Slot.ItemId", safeItemId(second.getKey()));
                cmd.set(row + " #Input2Quantity.Text", second.getValue() > 1 ? String.valueOf(second.getValue()) : "");
            }
        }
        if (second != null) {
            boolean enough = valid && inventory != null && count(inventory, second.getKey()) >= second.getValue();
            cmd.set(row + " #Input2SlotBorder.Background", enough ? "#2a5a3a" : "#5a2a2a");
        }
        if (hasInput) {
            boolean canAfford = valid && inventory != null && VillageShopLogic.affordable(have(inventory, price), trade, 1, 1) >= 1;
            int held = valid && inventory != null ? count(inventory, firstId) : 0;
            cmd.set(row + " #InputSlotBorder.Background", canAfford ? "#2a5a3a" : "#5a2a2a");
            cmd.set(row + " #HaveNeedLabel.Text", Message.translation(GAME_TEXTS + "quantityStock").param("count", held));
            cmd.set(row + " #HaveNeedLabel.Style.TextColor", canAfford ? "#3d913f" : "#962f2f");
        }
        if (!valid) {
            cmd.set(row + " #Stock.Visible", false);
            cmd.set(row + " #OutOfStockOverlay.Visible", true);
            cmd.set(row + " #OutOfStockLabel.Text", Message.translation(GAME_TEXTS + "invalidItem"));
            cmd.set(row + " #OutOfStockLabel.Style.TextColor", "#cc8844");
            cmd.set(row + " #TradeButton.Disabled", true);
            cmd.set(row + " #TradeButton.Style.Disabled.Background", "#4a3020");
        } else if (stock <= 0) {
            cmd.set(row + " #Stock.Visible", false);
            cmd.set(row + " #OutOfStockOverlay.Visible", true);
            cmd.set(row + " #OutOfStockLabel.Text", Message.translation(GAME_TEXTS + "noStock"));
            cmd.set(row + " #OutOfStockLabel.Style.TextColor", "#cc4444");
            cmd.set(row + " #TradeButton.Disabled", true);
            cmd.set(row + " #TradeButton.Style.Disabled.Background", "#4a2020");
        } else {
            cmd.set(row + " #Stock.Visible", true);
            cmd.set(row + " #Stock.TextSpans", Message.translation(GAME_TEXTS + "inStock").param("count", stock));
            cmd.set(row + " #OutOfStockOverlay.Visible", false);
            cmd.set(row + " #TradeButton.Disabled", false);
            if (!full) {
                cmd.set(row + " #TradeButton.Style.Default.Background", "#1e2a3a");
            }
        }
    }

    private static boolean isTradeValid(BarterTrade trade) {
        if (!ItemModule.exists(trade.getOutput().getItemId())) {
            return false;
        }
        BarterItemStack[] inputs = trade.getInput();
        if (inputs != null) {
            for (BarterItemStack in : inputs) {
                if (!ItemModule.exists(in.getItemId())) {
                    return false;
                }
            }
        }
        return true;
    }

    static String safeItemId(String id) {
        return ItemModule.exists(id) ? id : "Unknown";
    }

    /** How many of an item the player holds, counted as the game's window does. */
    private static int count(CombinedItemContainer inventory, String itemId) {
        ItemStack probe = new ItemStack(itemId, 1);
        return inventory.countItemStacks(probe::isStackableWith);
    }

    private static Map<String, Integer> have(CombinedItemContainer inventory, Map<String, Integer> price) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String id : price.keySet()) {
            out.put(id, count(inventory, id));
        }
        return out;
    }

    // ------------------------------------------------------------------ buying

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        try {
            buy(ref, store, data);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Shop purchase failed");
            Telemetry.error("residents", e, shopId, "shop.buy");
            playerRef.sendMessage(Texts.t("village.shop.error"));
        }
    }

    private void buy(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        if (NEWS.equals(data.tradeIndex)) {
            if ("tavern".equals(shopId)) {
                close(); // the answer comes in the chat, which the window would hide
                TavernRumours.askBarkeeper(world, store, playerRef, placeId);
            }
            return;
        }
        BarterShopAsset asset = asset(shopId);
        if (asset == null) {
            close();
            return;
        }
        int index;
        int wanted;
        try {
            index = Integer.parseInt(data.tradeIndex);
            wanted = Integer.parseInt(data.quantity);
        } catch (NumberFormatException e) {
            return;
        }
        if (wanted <= 0 || !ref.isValid()) {
            return;
        }
        Instant now = now();
        String worldName = world.getName();
        VillageShopStore.State state = VillageShopStore.current(worldName, placeId, asset, now);
        BarterTrade[] trades = VillageShopLogic.resolve(asset, state.seed());
        if (index < 0 || index >= trades.length || index >= state.stock().length) {
            return;
        }
        BarterTrade trade = trades[index];
        int stock = state.stock()[index];
        if (!isTradeValid(trade) || stock <= 0) {
            return;
        }
        CombinedItemContainer inventory = inventory(ref, store);
        if (inventory == null) {
            return;
        }
        Map<String, Integer> price = VillageShopLogic.price(trade);
        int n = VillageShopLogic.affordable(have(inventory, price), trade, wanted, stock);
        if (n <= 0) {
            return;
        }
        List<ItemStack> payments = payments(price, n);
        if (payments == null || !inventory.canRemoveItemStacks(payments)) {
            return;
        }
        // The stock is taken first, so that two players buying the last item cannot both get it.
        if (!VillageShopStore.take(worldName, placeId, asset, index, n, now)) {
            refresh(ref, store);
            return;
        }
        boolean paid;
        try {
            paid = payments.isEmpty() || inventory.removeItemStacks(payments).succeeded();
        } catch (RuntimeException e) {
            VillageShopStore.giveBack(worldName, placeId, asset, index, n, now);
            throw e;
        }
        if (!paid) {
            VillageShopStore.giveBack(worldName, placeId, asset, index, n, now);
            LOGGER.at(Level.WARNING).log("Failed to remove shop payment for player %s", playerRef.getUuid());
            playerRef.sendMessage(Texts.t("village.shop.error"));
            return;
        }
        // The payment is taken: whatever happens next, the player gets the goods and is never told that nothing was taken.
        try {
            int target = VillageShopLogic.restockTarget(trades, index);
            int units = VillageShopLogic.restockUnits(trades, index, n);
            if (target >= 0 && units > 0) {
                VillageShopStore.giveBack(worldName, placeId, asset, target, units, now);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Bought-back items not put back on the shelf");
            Telemetry.error("residents", e, shopId, "shop.restock");
        }
        ItemStack goods = new ItemStack(trade.getOutput().getItemId(), trade.getOutput().getQuantity() * n);
        try {
            give(ref, store, inventory, goods);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Shop goods not added to the inventory, dropped at the feet of player %s", playerRef.getUuid());
            Telemetry.error("residents", e, shopId, "shop.give");
            try {
                ItemUtils.dropItem(ref, goods, store);
            } catch (RuntimeException e2) {
                LOGGER.at(Level.WARNING).withCause(e2).log("Shop goods not dropped for player %s", playerRef.getUuid());
                Telemetry.error("residents", e2, shopId, "shop.drop");
            }
        }
        try {
            refresh(ref, store);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Shop window not refreshed");
            Telemetry.error("residents", e, shopId, "shop.refresh");
        }
    }

    /** The items to remove for {@code n} units, or null when a quantity would overflow. */
    private static List<ItemStack> payments(Map<String, Integer> price, int n) {
        List<ItemStack> out = new ArrayList<>(price.size());
        for (Map.Entry<String, Integer> e : price.entrySet()) {
            long total = (long) e.getValue() * n;
            if (total > Integer.MAX_VALUE) {
                return null;
            }
            out.add(new ItemStack(e.getKey(), (int) total));
        }
        return out;
    }

    /** Adds the goods to the inventory and drops what does not fit at the player's feet. */
    private static void give(Ref<EntityStore> ref, Store<EntityStore> store, CombinedItemContainer inventory, ItemStack goods) {
        ItemStackTransaction added = inventory.addItemStack(goods);
        ItemStack remainder = added.getRemainder();
        if (remainder != null && !remainder.isEmpty()) {
            int given = goods.getQuantity() - remainder.getQuantity();
            if (given > 0) {
                Player.notifyPickupItem(ref, goods.withQuantity(given), null, store);
            }
            ItemUtils.dropItem(ref, remainder, store);
        } else {
            Player.notifyPickupItem(ref, goods, null, store);
        }
    }

    /** Sends the new stock and prices to the open window, as the game's window does after a trade. */
    private void refresh(Ref<EntityStore> ref, Store<EntityStore> store) {
        BarterShopAsset asset = asset(shopId);
        if (asset == null) {
            return;
        }
        Instant now = now();
        VillageShopStore.State state = VillageShopStore.current(world.getName(), placeId, asset, now);
        BarterTrade[] trades = VillageShopLogic.resolve(asset, state.seed());
        CombinedItemContainer inventory = inventory(ref, store);
        UICommandBuilder cmd = new UICommandBuilder();
        for (int i = 0; i < trades.length; i++) {
            fillRow(cmd, "#TradeGrid[" + i + "]", trades[i], i < state.stock().length ? state.stock()[i] : 0, inventory, false);
        }
        sendUpdate(cmd, new UIEventBuilder(), false);
    }
}
