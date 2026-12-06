package com.keepkoolz.orbishorizon.api;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3i;

/**
 * Pasting of buildings that Orbis Horizon does not own: the paste registers no structure and locks nothing. The buildings of a generated
 * settlement are locked afterwards by {@link #lockSettlements}.
 */
public interface Buildings {
    /**
     * World thread. Pastes the prefab (path relative to Server/Prefabs/) at origin with the rotation, like a landing of the mod
     * (the game's own paste, no owner, no kept ground layer, nothing written in the registry of structures), then gives its blocks
     * the wood and the stone of the place with the rules of the balloon station. False when the prefab could not be pasted.
     */
    boolean paste(World world, String prefabPath, Vector3i origin, Rotation rotation);

    /**
     * Same, then applies the variation: the swapped materials, the replaced cells and the emptied decor, in that order, after the look of
     * the place. Never throws: a variation that fails halfway leaves the building pasted.
     */
    boolean paste(World world, String prefabPath, Vector3i origin, Rotation rotation, BuildingVariation variation);

    /**
     * World thread. Pastes a prefab of the scenery (a tree, a rock) with the game's own paste: forced over what is there, no entities,
     * nothing registered and no look applied. False when the prefab could not be pasted.
     */
    boolean pasteScenery(World world, String prefabPath, Vector3i origin, Rotation rotation);

    /**
     * World thread. Prepares the paste of a building written by the mod itself, a slice at a time (see {@link BuildingPaste}). The cells
     * are the ones the game's paste writes (rotation of each block, fillers of multi-cell blocks left to their origin cell, fluids,
     * block components and support values) with the wood and the stone of the place and the variation already applied, so each cell
     * is written once. The cells go from the bottom up, blocks that need a support after the others, and lastCell (a cell of the
     * prefab frame, null for none) goes last so that a building cut by a restart does not look finished. Null when the prefab could
     * not be read. Nothing is written before the first step. An implementation without slices pastes the whole building at the first step.
     */
    default BuildingPaste beginPaste(World world, String prefabPath, Vector3i origin, Rotation rotation, BuildingVariation variation, Vector3i lastCell) {
        return BuildingPaste.once(() -> paste(world, prefabPath, origin, rotation, variation));
    }

    /**
     * World thread. Same for a prefab of the scenery: forced over what is there, no look, no variation. lastCell is a cell of the
     * prefab frame, null for none.
     */
    default BuildingPaste beginScenery(World world, String prefabPath, Vector3i origin, Rotation rotation, Vector3i lastCell) {
        return BuildingPaste.once(() -> pasteScenery(world, prefabPath, origin, rotation));
    }

    /**
     * Any thread. Reads the prefab into memory ahead of {@link #beginPaste} (with the rotation) or {@link #beginScenery} (rotation null),
     * so that the first paste does not wait for the disk. Touches no world. Never throws, does nothing when the prefab is not found.
     */
    default void warmPaste(String prefabPath, Rotation rotation) {
    }

    /**
     * Any thread. Locks the buildings of generated settlements of the world against players: the cells their prefabs occupy (blocks,
     * fillers of multi-cell blocks and fluids, without the village markers) can no longer be broken nor built in, unless the server
     * setting, the unlock of the settlement or the owner of the building allows it. Using a block (door, chest, bed) and talking to an
     * NPC stay possible. Buying a building for sale gives it to its buyer. A settlement registered again under the same id replaces its buildings and keeps its unlock and the owners of
     * the buildings that did not move. Saved by Orbis Horizon, so the lock survives a restart. Never throws; does nothing by default.
     */
    default void lockSettlements(World world, java.util.List<GeneratedSettlement> settlements) {
    }

    /** Any thread. Removes the lock of a settlement (its buildings are gone or no longer belong to it). Never throws; nothing by default. */
    default void forgetSettlement(String world, String id) {
    }
}
