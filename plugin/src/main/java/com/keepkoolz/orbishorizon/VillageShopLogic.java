package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.builtin.adventure.shop.barter.BarterItemStack;
import com.hypixel.hytale.builtin.adventure.shop.barter.BarterShopAsset;
import com.hypixel.hytale.builtin.adventure.shop.barter.BarterTrade;
import com.hypixel.hytale.builtin.adventure.shop.barter.TradeSlot;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Pure rules of the shops of the villages, on the trades and trade slots of the game's barter shops. */
final class VillageShopLogic {
    /** The currency of every village shop. */
    static final String CURRENCY = "Ingredient_Life_Essence";

    private static final BarterTrade[] NO_TRADES = new BarterTrade[0];

    private VillageShopLogic() {
    }

    /**
     * The next restock after an instant, as the game's barter shops compute it: days counted from the game epoch, multiples of
     * {@code days}, at {@code hour} o'clock of the game's UTC day. A restock day whose hour has not come yet is today.
     */
    static Instant nextRestock(Instant now, int days, int hour) {
        int step = Math.max(1, days);
        LocalDateTime time = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        long sinceZero = Duration.between(WorldTimeResource.ZERO_YEAR, now).toDays();
        long nextDay = (sinceZero / step + 1) * step;
        if (sinceZero % step == 0 && time.getHour() < hour) {
            nextDay = sinceZero;
        }
        return WorldTimeResource.ZERO_YEAR.plus(Duration.ofDays(nextDay)).plus(Duration.ofHours(hour));
    }

    /**
     * True when a stock must be made again: the next restock has come, or it lies more than the interval and one day ahead (the game
     * time was set back, or the world was recreated under the same name). {@code intervalDays} 0 means the shop never restocks.
     */
    static boolean restockDue(Instant next, Instant now, int intervalDays) {
        if (!now.isBefore(next)) {
            return true;
        }
        if (intervalDays <= 0) {
            return false;
        }
        return next.isAfter(now.plus(Duration.ofDays(Math.max(1, intervalDays) + 1L)));
    }

    /**
     * The trades of a shop for a seed: the slots in order, a fixed slot gives its trade, a pool slot draws its weighted trades
     * without replacement and resolves their stock (the slot's own {@code resolve}, as the game does). A shop without slots gives
     * its plain trades.
     */
    static BarterTrade[] resolve(BarterShopAsset asset, long seed) {
        TradeSlot[] slots = asset.getTradeSlots();
        if (slots == null || slots.length == 0) {
            BarterTrade[] plain = asset.getTrades();
            return plain == null ? NO_TRADES : plain.clone();
        }
        Random random = new Random(seed);
        List<BarterTrade> out = new ArrayList<>();
        for (TradeSlot slot : slots) {
            out.addAll(slot.resolve(random));
        }
        return out.toArray(NO_TRADES);
    }

    /** What a trade asks for one unit, the entries of one item added up, in order. */
    static Map<String, Integer> price(BarterTrade trade) {
        Map<String, Integer> out = new LinkedHashMap<>();
        BarterItemStack[] inputs = trade.getInput();
        if (inputs != null) {
            for (BarterItemStack in : inputs) {
                if (in.getQuantity() > 0) {
                    out.merge(in.getItemId(), in.getQuantity(), Integer::sum);
                }
            }
        }
        return out;
    }

    /**
     * The second item of a price and its quantity, shown in the small slot of the row, or null for a price of one item. The row has
     * two price slots: a third item would be paid without being shown, so the shipped shops never ask for one.
     */
    static Map.Entry<String, Integer> secondItem(Map<String, Integer> price) {
        int i = 0;
        for (Map.Entry<String, Integer> e : price.entrySet()) {
            if (i++ == 1) {
                return Map.entry(e.getKey(), e.getValue());
            }
        }
        return null;
    }

    /** The greatest quantity, at most {@code wanted} and {@code stock}, that what the player holds pays for. */
    static int affordable(Map<String, Integer> have, BarterTrade trade, int wanted, int stock) {
        int most = Math.min(wanted, stock);
        if (most <= 0) {
            return 0;
        }
        for (Map.Entry<String, Integer> e : price(trade).entrySet()) {
            int held = have.getOrDefault(e.getKey(), 0);
            most = Math.min(most, held / e.getValue());
        }
        return Math.max(0, most);
    }

    /**
     * The trade whose stock gets back what a player sells through a buyback trade, or -1. A trade is a buyback when it pays the
     * currency and asks for exactly one item: its target is the first other trade that outputs that item. A trade that is not a
     * buyback (the shop's own sale, paid in the currency) has no target, so buying never changes the stock of a buyback.
     */
    static int restockTarget(BarterTrade[] trades, int index) {
        if (trades == null || index < 0 || index >= trades.length) {
            return -1;
        }
        BarterTrade trade = trades[index];
        if (trade.getOutput() == null || !CURRENCY.equals(trade.getOutput().getItemId())) {
            return -1;
        }
        Map<String, Integer> price = price(trade);
        if (price.size() != 1) {
            return -1;
        }
        String item = price.keySet().iterator().next();
        for (int i = 0; i < trades.length; i++) {
            BarterTrade other = trades[i];
            if (i != index && other.getOutput() != null && item.equals(other.getOutput().getItemId())) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The units that go back on the shelf of the target trade after {@code n} units of a buyback trade: what the buyback takes in,
     * divided by the output quantity of the target (integer division). 0 when the trade has no target.
     */
    static int restockUnits(BarterTrade[] trades, int index, int n) {
        int target = restockTarget(trades, index);
        if (target < 0 || n <= 0) {
            return 0;
        }
        int per = trades[target].getOutput().getQuantity();
        if (per <= 0) {
            return 0;
        }
        long taken = (long) price(trades[index]).values().iterator().next() * n;
        return (int) Math.min(Integer.MAX_VALUE, taken / per);
    }
}
