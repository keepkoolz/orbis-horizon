package com.keepkoolz.orbishorizon;

/** Rules of the sale of a village house from its sign: what a sign offers, how its price is paid, its title. Pure, no world access. */
final class HouseSale {
    private HouseSale() {
    }

    /** What the sign of a building offers. */
    enum State {
        /** No sign for sale on this building, a building lived in by a villager, or a building that has an owner. */
        NOT_FOR_SALE,
        /** The building is already editable by everyone: nothing to pay. */
        FREE,
        /** The building can be bought. */
        OPEN,
        /** The building was bought. */
        BOUGHT
    }

    /** One concentrated essence is worth 100 life essences. */
    static final int ESSENCES_PER_CONCENTRATED = 100;

    static State state(VillageLocks.Building b, boolean generatedVillagesEditable) {
        if (b == null || b.sale == null) {
            return State.NOT_FOR_SALE;
        }
        if (b.listed) {
            return State.OPEN; // a house put up for sale by its owner: a player's property, the setting does not free it
        }
        if (b.sale.resident()) {
            return State.NOT_FOR_SALE;
        }
        if (b.bought) {
            return State.BOUGHT;
        }
        if (b.owner != null) {
            return State.NOT_FOR_SALE;
        }
        if (generatedVillagesEditable || b.settlement.unlocked) {
            return State.FREE;
        }
        return State.OPEN;
    }

    /** The price of buying a house back from the villager who lives in it: twice the price of an empty one. */
    static int buybackPrice(int salePrice) {
        return 2 * salePrice;
    }

    /**
     * What a villager owner offers: only a building lived in by a villager (a resident sale, without a player owner) can be bought back.
     * Same states as {@link #state} otherwise.
     */
    static State buybackState(VillageLocks.Building b, boolean generatedVillagesEditable) {
        if (b == null || b.sale == null || !b.sale.resident()) {
            return State.NOT_FOR_SALE;
        }
        if (b.bought) {
            return State.BOUGHT;
        }
        if (b.owner != null) {
            return State.NOT_FOR_SALE;
        }
        if (generatedVillagesEditable || b.settlement.unlocked) {
            return State.FREE;
        }
        return State.OPEN;
    }

    /** A villager sells their house only to a player they trust: the offer shows for an open building and a trusted player. */
    static boolean buybackOffered(State state, boolean trusted) {
        return state == State.OPEN && trusted;
    }

    /** What a price takes from a player: concentrated essences for the hundreds, life essences for the rest. */
    record Split(int concentrated, int essences) {
    }

    /**
     * The payment of a price: every whole hundred is paid with one concentrated essence as long as the player has one, the rest with
     * life essences. Null when the player does not have the life essences for that rest.
     */
    static Split split(int price, int essences, int concentrated) {
        int c = Math.min(Math.max(0, concentrated), price / ESSENCES_PER_CONCENTRATED);
        int rest = price - c * ESSENCES_PER_CONCENTRATED;
        return essences >= rest ? new Split(c, rest) : null;
    }

    /** The life essences missing to pay a price with this split rule, 0 when the player can pay. */
    static int missing(int price, int essences, int concentrated) {
        int c = Math.min(Math.max(0, concentrated), price / ESSENCES_PER_CONCENTRATED);
        return Math.max(0, price - c * ESSENCES_PER_CONCENTRATED - essences);
    }

    /** Key (relative to the chat texts) of the title of the sale: small house when the prefab is a House_Small, else medium. */
    static String titleKey(String prefab) {
        return prefab != null && prefab.contains("House_Small") ? "village.sale.title.small" : "village.sale.title.medium";
    }
}
