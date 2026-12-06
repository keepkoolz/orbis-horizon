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
 * @param place the centre, radius and own station of a village or hamlet; null for a cabin, a witch house and a settlement removed by
 *         an administrator
 */
public record GeneratedSettlement(String id, String name, List<Building> buildings, Place place) {
    public GeneratedSettlement {
        buildings = buildings == null ? List.of() : List.copyOf(buildings);
    }

    /** A settlement without a place. */
    public GeneratedSettlement(String id, String name, List<Building> buildings) {
        this(id, name, buildings, null);
    }

    /**
     * Where a built village or hamlet lies, also when an administrator removed its station: its kind ("village" or "hamlet"), its
     * centre, its radius in blocks and the origin of its own station (null without one, and once the station is removed).
     */
    public record Place(String kind, int x, int y, int z, int radius, Origin station) {
    }

    /** A world cell used as the origin of a pasted structure. */
    public record Origin(int x, int y, int z) {
    }

    /** A world cell. */
    public record Cell(int x, int y, int z) {
    }

    /**
     * A room of an inn: its box (inclusive corners), the cells of its door (origin and filler), the cell of the sign above the door on the
     * corridor side and the block rotation index of that sign.
     */
    public record Room(Cell min, Cell max, List<Cell> door, Cell sign, int signRotation) {
        public Room {
            door = door == null ? List.of() : List.copyOf(door);
        }
    }

    /**
     * One pasted building: the prefab path (relative to Server/Prefabs/), the world origin of the paste and its rotation, its sale (null
     * when it is not for sale), the cells of its doors, the rooms of an inn and the inside cells of its doors.
     *
     * @param insides one cell per entry of {@code doors}, in the same order: the cell on the inner side of that door cell, null where the
     *         extension knows no inside. Empty when the extension gives none (the doors then open from neither side for a refused player).
     */
    public record Building(String prefab, int x, int y, int z, Rotation rotation, Sale sale, List<Cell> doors, List<Room> rooms,
                           List<Cell> insides) {
        public Building {
            doors = doors == null ? List.of() : List.copyOf(doors);
            rooms = rooms == null ? List.of() : List.copyOf(rooms);
            // a list that may hold nulls: List.copyOf refuses them
            insides = insides == null || insides.stream().allMatch(java.util.Objects::isNull) ? List.of()
                    : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(insides));
        }

        /** A building that is not for sale, without doors or rooms. */
        public Building(String prefab, int x, int y, int z, Rotation rotation) {
            this(prefab, x, y, z, rotation, null, List.of(), List.of(), List.of());
        }

        /** A building with a sale, without doors or rooms. */
        public Building(String prefab, int x, int y, int z, Rotation rotation, Sale sale) {
            this(prefab, x, y, z, rotation, sale, List.of(), List.of(), List.of());
        }

        /** A building with doors and rooms, without inside cells. */
        public Building(String prefab, int x, int y, int z, Rotation rotation, Sale sale, List<Cell> doors, List<Room> rooms) {
            this(prefab, x, y, z, rotation, sale, doors, rooms, List.of());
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
