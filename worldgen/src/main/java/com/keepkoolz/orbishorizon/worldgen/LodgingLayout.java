package com.keepkoolz.orbishorizon.worldgen;

import org.joml.Vector3i;

import java.util.List;

/**
 * The lodging of a prefab, in the paste frame: the cells of its locked doors, for an inn its rooms, and for each door cell the cell on
 * its inner side (null where unknown, empty list when the prefab has none).
 */
record LodgingLayout(List<Vector3i> doors, List<InnRoom> rooms, List<Vector3i> insides) {
    static final LodgingLayout NONE = new LodgingLayout(List.of(), List.of(), List.of());

    LodgingLayout(List<Vector3i> doors, List<InnRoom> rooms) {
        this(doors, rooms, List.of());
    }
}
