package com.keepkoolz.orbishorizon;

import java.util.UUID;

/** What the sign of a bought house offers to a player once its owner may put it up for sale again. Pure, no world access. */
final class HouseResale {
    private HouseResale() {
    }

    enum Offer {
        /** Nothing for this player. */
        NONE,
        /** The owner may put the house up for sale (from their owner sign). */
        LIST,
        /** The owner may take the house off the market (from the for sale sign). */
        WITHDRAW,
        /** Another player may buy the listed house (from the for sale sign). */
        BUY
    }

    /** The offer of a house with this owner, listed or not, to this player. A house without an owner or a player without an identity offers nothing. */
    static Offer offer(UUID owner, boolean listed, UUID player) {
        if (owner == null || player == null) {
            return Offer.NONE;
        }
        if (owner.equals(player)) {
            return listed ? Offer.WITHDRAW : Offer.LIST;
        }
        return listed ? Offer.BUY : Offer.NONE;
    }
}
