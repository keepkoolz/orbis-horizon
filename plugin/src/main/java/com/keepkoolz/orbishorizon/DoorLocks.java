package com.keepkoolz.orbishorizon;

import java.util.UUID;

/** The rule that decides whether a player may open a door of a village building or of an inn room. Pure. */
final class DoorLocks {
    private DoorLocks() {
    }

    enum Refusal { NONE, FOR_SALE, VILLAGER, ROOM_FREE, SOMEONE_ELSE }

    /** What decides a door: settings, building state, the trust of the player in its villager, the tenant when the door is a room's, and whether the house is up for sale by its owner. */
    record DoorCase(boolean setting, boolean unlocked, UUID owner, boolean bought, boolean forSale, boolean villagerHouse,
                    boolean trusted, boolean room, UUID tenant, boolean listed) {
    }

    private static final String STATE = "_State_Definitions_";

    /** True for a door block id, in any of its states (a trapdoor is not a door). */
    static boolean isDoorBlock(String blockId) {
        if (blockId == null) {
            return false;
        }
        String id = blockId.startsWith("*") ? blockId.substring(1) : blockId;
        int state = id.indexOf(STATE);
        if (state >= 0) {
            id = id.substring(0, state);
        }
        return id.endsWith("_Door");
    }

    /** True when the player trusts the declared villager owner of the house, false without a declared owner. Pure. */
    static boolean trustedFor(com.keepkoolz.orbishorizon.api.ResidentSpec owner, java.util.function.Predicate<String> trustedPlace) {
        return owner != null && trustedPlace.test(owner.placeId());
    }

    /**
     * True when a position is on the inner side of a door cell. The inside cell is next to the door cell on x or z, n is the unit vector
     * from one to the other, and the position is inside once it is more than half a cell past the middle of the door cell along n, that
     * is beyond the far face of the door cell. An inside cell that is not next to the door cell gives false. Pure.
     */
    static boolean onInsideOfDoor(int doorX, int doorZ, int insideX, int insideZ, double px, double pz) {
        int nx = insideX - doorX;
        int nz = insideZ - doorZ;
        if (Math.abs(nx) + Math.abs(nz) != 1) {
            return false;
        }
        double along = nx != 0 ? (px - (doorX + 0.5)) * nx : (pz - (doorZ + 0.5)) * nz;
        return along > 0.5;
    }

    /** True when the block cell of a position is in the floor and head layers of an inn room box (x and z bounds included, y from the floor to one above it, capped at the top of the box): the eave cells of the layers above are not inside. Pure. */
    static boolean inRoomBox(com.keepkoolz.orbishorizon.api.GeneratedSettlement.Room r, double px, double py, double pz) {
        int x = (int) Math.floor(px);
        int y = (int) Math.floor(py);
        int z = (int) Math.floor(pz);
        int top = Math.min(r.min().y() + 1, r.max().y());
        return x >= r.min().x() && x <= r.max().x() && y >= r.min().y() && y <= top && z >= r.min().z() && z <= r.max().z();
    }

    /** Why the player may not open the door, NONE when the door opens for him. */
    static Refusal refusal(DoorCase c, UUID player) {
        if (c.listed()) {
            return Refusal.FOR_SALE; // a house put up for sale by its owner is shut to everyone, the owner included
        }
        if (c.room() && c.tenant() != null) {
            return c.tenant().equals(player) ? Refusal.NONE : Refusal.SOMEONE_ELSE;
        }
        if (c.owner() != null) {
            return c.owner().equals(player) ? Refusal.NONE : Refusal.SOMEONE_ELSE;
        }
        if (c.setting() || c.unlocked()) {
            return Refusal.NONE;
        }
        if (c.room()) {
            return Refusal.ROOM_FREE;
        }
        if (c.bought()) {
            return Refusal.NONE;
        }
        if (c.villagerHouse()) {
            return c.trusted() ? Refusal.NONE : Refusal.VILLAGER;
        }
        if (c.forSale()) {
            return Refusal.FOR_SALE;
        }
        return Refusal.NONE;
    }
}
