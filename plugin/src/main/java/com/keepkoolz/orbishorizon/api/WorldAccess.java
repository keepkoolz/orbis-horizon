package com.keepkoolz.orbishorizon.api;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Block, fluid and section access. A section that is not loaded reads as empty. Writes go through the world thread. */
public interface WorldAccess {
    /** Highest block row of the world. */
    int MAX_Y = 319;

    /** True when y is outside the height range of the world. */
    boolean outOfHeight(int y);

    /** Block type at a position, null when the section is not in memory. */
    BlockType typeAt(SectionReader reader, int x, int y, int z);

    /** Id of the liquid in a cell (fire excluded), null when there is none. */
    String liquidAt(SectionReader reader, int x, int y, int z);

    /** True for a water fluid in a cell that is not a solid block. */
    boolean isWaterCell(SectionReader reader, int x, int y, int z);

    /** Sets a block by name (rotation 0, filler 0). False when the name is unknown or the section is not loaded. */
    boolean setBlock(ChunkStore store, int x, int y, int z, String blockKey, int settings);

    /**
     * Sets a block by name (rotation 0, filler 0), finding its section through the reader: a reader kept by its caller finds a section
     * it saw before without the lock of the chunk map. False when the name is unknown or the section is not loaded. World thread.
     */
    default boolean setBlock(SectionReader reader, ChunkStore store, int x, int y, int z, String blockKey, int settings) {
        return setBlock(store, x, y, z, blockKey, settings);
    }

    /**
     * Sets a block by name with a rotation index (RotationTuple index, 0 to 3 for a turn about the vertical axis, filler 0). False when
     * the name or the index is unknown or the section is not loaded, and always false from an Orbis Horizon that does not write rotated
     * blocks. World thread.
     */
    default boolean setBlock(ChunkStore store, int x, int y, int z, String blockKey, int rotationIndex, int settings) {
        return false;
    }

    /**
     * Closes the door in a cell. True when the door is closed after the call (it was, or it has just been closed), false when the
     * section is not loaded, the cell holds no door or the plugin cannot close doors. World thread.
     */
    default boolean closeDoor(World world, int x, int y, int z) {
        return false;
    }

    /** Sets a fluid. False when the section is not loaded. */
    boolean setFluid(ChunkStore store, int x, int y, int z, int fluidId, byte level);

    /** True when every section crossed by the box is loaded. */
    boolean sectionsLoaded(ChunkStore store, int minX, int minY, int minZ, int maxX, int maxY, int maxZ);

    /** Loads every section crossed by the box. */
    CompletableFuture<Void> loadSections(ChunkStore store, int minX, int minY, int minZ, int maxX, int maxY, int maxZ);

    /**
     * Marks as ticking the blocks of one section (chunk coordinates, 32 blocks) that can lose their support: the plants, nothing else.
     * The game then applies its block physics to each once, and a block that nothing holds any more (a leaf, a bracket fungus, a vine)
     * breaks and drops its item. Stops at deadlineNanos (System.nanoTime) and resumes from state: state[0] is the last block index
     * handled (start at -1), state[1] becomes 1 when the section is finished (also when it is not loaded, only air or holds no plant).
     * Returns the blocks marked by the call. World thread.
     */
    int markTickingSection(ChunkStore store, int chunkX, int chunkY, int chunkZ, int[] state, long deadlineNanos);

    /**
     * Removes the dropped items (item entities and nothing else: no player, creature, vehicle or other entity) whose position is in
     * the box. Returns the number removed. World thread.
     */
    int removeDroppedItems(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ);

    /** The balloons and stations registered in a world, with the world box of each. */
    List<PlacedStructure> structuresIn(World world);
}
