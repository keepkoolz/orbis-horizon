package com.keepkoolz.orbishorizon.api;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;

import java.util.List;

/**
 * A generated village, hamlet or trapper cabin whose buildings Orbis Horizon locks against players (see
 * {@link Buildings#lockSettlements}).
 *
 * @param id the identity of the settlement in its world, the same at every registration (the extension's own key)
 * @param name the name players read, null for a settlement without a name (a cabin)
 * @param buildings the buildings to lock: each pasted prefab at its world origin with its rotation
 */
public record GeneratedSettlement(String id, String name, List<Building> buildings) {
    public GeneratedSettlement {
        buildings = buildings == null ? List.of() : List.copyOf(buildings);
    }

    /** One pasted building: the prefab path (relative to Server/Prefabs/), the world origin of the paste and its rotation. */
    public record Building(String prefab, int x, int y, int z, Rotation rotation, Sale sale) {
        /** A building that is not for sale. */
        public Building(String prefab, int x, int y, int z, Rotation rotation) {
            this(prefab, x, y, z, rotation, null);
        }
    }

    /**
     * A priced building: its price in coins and the world cell of its sign. The building is for sale, or lived in by a villager when
     * {@code resident} is true (the sign cell then holds the villager's sign).
     */
    public record Sale(int price, int x, int y, int z, boolean resident) {
        /** A building for sale. */
        public Sale(int price, int x, int y, int z) {
            this(price, x, y, z, false);
        }
    }
}
