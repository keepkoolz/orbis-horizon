package com.keepkoolz.orbishorizon;

import java.util.UUID;

/** Rules of the inn room rental: the price and what the sign of a room offers to a player. */
final class RoomRental {
    /** Price of a room, in life essences. */
    static final int PRICE = 50;

    private RoomRental() {
    }

    /** What using the sign of a room offers. */
    enum Offer { RENT, ALREADY_HERE, OWNED_BY_OTHER, GIVE_BACK }

    /** Whether a player may place or break a block in a room: the tenant may, anyone else may not, and nobody may place in a free room. */
    enum Change { ALLOWED, INN, TENANT }

    /** The tenant of the room (null when free), the player acting (may be null) and whether a block is placed (else broken). */
    static Change change(UUID tenant, UUID player, boolean placing) {
        if (tenant != null) {
            return tenant.equals(player) ? Change.ALLOWED : Change.TENANT;
        }
        return placing ? Change.INN : Change.ALLOWED;
    }

    /** The offer for a player: the tenant of the room (null when free) and whether the player already rents a room of this inn. */
    static Offer offer(UUID tenant, boolean hasRoomHere, UUID player) {
        if (tenant != null) {
            return tenant.equals(player) ? Offer.GIVE_BACK : Offer.OWNED_BY_OTHER;
        }
        return hasRoomHere ? Offer.ALREADY_HERE : Offer.RENT;
    }
}
