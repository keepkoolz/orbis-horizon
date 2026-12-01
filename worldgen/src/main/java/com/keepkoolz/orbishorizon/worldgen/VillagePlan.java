package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * The layout of a village or hamlet: where each building is pasted, which cells are road and the area it covers.
 * All coordinates are world blocks. The bounds include a margin of {@link #MARGIN} blocks around buildings and roads.
 *
 * @param village false for a hamlet
 * @param spares for a village, the places where a food shop can stand instead of a house of the layout, nearest the square first (see
 *               {@link VillageFood}); empty for a hamlet
 */
record VillagePlan(boolean village, List<Placed> buildings, List<RoadCell> roads, int minX, int maxX, int minZ, int maxZ, List<Spare> spares) {
    /** A layout without spare places. */
    VillagePlan(boolean village, List<Placed> buildings, List<RoadCell> roads, int minX, int maxX, int minZ, int maxZ) {
        this(village, buildings, roads, minX, maxX, minZ, maxZ, List.of());
    }

    /** Blocks added around buildings and roads in the bounds. */
    static final int MARGIN = PlotGround.REACH + 1;
    /** Chunks are 32 blocks wide (block coordinate >> CHUNK_SHIFT is the chunk coordinate). */
    static final int CHUNK_SHIFT = 5;

    /**
     * One building: the paste origin and rotation (world cell = origin + rotation.rotateYaw(prefab cell)), the world cell of
     * its anchor marker and its footprint.
     */
    record Placed(String type, String prefab, int originX, int originZ, Rotation rotation, int anchorX, int anchorZ,
                  int minX, int maxX, int minZ, int maxZ) {
    }

    /**
     * A food shop that stands on the slot of a house if the house is given up: the shop with its own origin, rotation and footprint
     * (inside the area of the layout, on the anchor of the house), and the house it replaces.
     */
    record Spare(Placed food, Placed house) {
    }

    /** One road block, with the style key of the catalog ("street" or "lane"). */
    record RoadCell(int x, int z, String style) {
    }

    /** The chunks {cx, cz} covered by the bounds. */
    List<long[]> chunks() {
        List<long[]> out = new ArrayList<>();
        for (int cx = minX >> CHUNK_SHIFT; cx <= maxX >> CHUNK_SHIFT; cx++) {
            for (int cz = minZ >> CHUNK_SHIFT; cz <= maxZ >> CHUNK_SHIFT; cz++) {
                out.add(new long[] {cx, cz});
            }
        }
        return out;
    }
}
