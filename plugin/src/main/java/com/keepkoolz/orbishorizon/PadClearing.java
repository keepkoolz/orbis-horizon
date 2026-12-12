package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Empties the landing surface of a balloon station once, at the start of a descent onto its pad: the cells of the free volume
 * that the descent sweeps, and the column of 7 x 7 above the pad. Blocks of any kind and liquids go, without drops or particles.
 * The cells of a structure recorded in the registry stay.
 */
final class PadClearing {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int SET_BLOCK_NO_PARTICLES = 4;
    /** Half side of the column above the pad that is always emptied. */
    private static final int PAD_RADIUS = 3;

    private PadClearing() {
    }

    /**
     * The cells to empty for a descent of the shape (turned by the rotation) onto the dock origin, from the dock origin raised by
     * descentHeight: the swept columns, plus the whole 7 x 7 column above the pad up to the top of the sweep, kept to the free
     * volume of the station. No duplicate. No side effect.
     */
    static List<Vector3i> cells(Vector3i quay, StructureShape shape, Rotation rotation, Vector3i dockOrigin, int descentHeight) {
        int rise = Math.max(0, descentHeight);
        // Per column (x, z) of the shape at the dock origin: lowest and highest cell.
        Map<Long, int[]> columns = new HashMap<>();
        int top = Integer.MIN_VALUE;
        for (StructureShape.Cell c : shape.flightCells()) {
            Vector3i p = c.rotated(rotation).add(dockOrigin);
            long key = ((long) p.x << 32) ^ (p.z & 0xffffffffL);
            int[] range = columns.get(key);
            if (range == null) {
                columns.put(key, new int[]{p.x, p.z, p.y, p.y});
            } else {
                range[2] = Math.min(range[2], p.y);
                range[3] = Math.max(range[3], p.y);
            }
            top = Math.max(top, p.y + rise);
        }
        Set<Vector3i> out = new LinkedHashSet<>();
        if (columns.isEmpty()) {
            return new ArrayList<>(out);
        }
        for (int[] r : columns.values()) {
            for (int y = r[2]; y <= r[3] + rise; y++) {
                if (StationGeometry.inBalloonClearance(quay, r[0], y, r[1])) {
                    out.add(new Vector3i(r[0], y, r[1]));
                }
            }
        }
        for (int dx = -PAD_RADIUS; dx <= PAD_RADIUS; dx++) {
            for (int dz = -PAD_RADIUS; dz <= PAD_RADIUS; dz++) {
                for (int y = quay.y + 1; y <= top; y++) {
                    if (StationGeometry.inBalloonClearance(quay, quay.x + dx, y, quay.z + dz)) {
                        out.add(new Vector3i(quay.x + dx, y, quay.z + dz));
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * Empties those cells in the world. A cell whose section is not in memory, or that holds a block of a structure recorded in the
     * registry (whatever the editability of its station), is left alone. Returns the number of cells changed. World thread, never throws.
     */
    static int clear(World world, Vector3i quay, StructureShape shape, Rotation rotation, Vector3i dockOrigin, int descentHeight) {
        try {
            List<Vector3i> cells = cells(quay, shape, rotation, dockOrigin, descentHeight);
            if (cells.isEmpty()) {
                return 0;
            }
            SectionReader reader = new SectionReader(world.getChunkStore());
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (Vector3i p : cells) {
                minX = Math.min(minX, p.x);
                minY = Math.min(minY, p.y);
                minZ = Math.min(minZ, p.z);
                maxX = Math.max(maxX, p.x);
                maxY = Math.max(maxY, p.y);
                maxZ = Math.max(maxZ, p.z);
            }
            List<BalloonRegistry.Entry> others = BalloonRegistry.near(world, minX, minY, minZ, maxX, maxY, maxZ);
            List<StructureShape> shapes = new ArrayList<>(others.size());
            for (BalloonRegistry.Entry e : others) {
                shapes.add(BalloonRegistry.shapeOf(e));
            }
            List<Vector3i> targets = new ArrayList<>();
            for (Vector3i p : cells) {
                if (BalloonManager.outOfHeight(p.y) || !reader.hasStorageInMemory(p.x, p.y, p.z)) {
                    continue;
                }
                boolean block = reader.getBlock(p.x, p.y, p.z) != 0;
                boolean fluid = reader.getFluidId(p.x, p.y, p.z) != Fluid.EMPTY_ID;
                if ((block || fluid) && !heldByStructure(reader, others, shapes, p)) {
                    targets.add(p);
                }
            }
            int changed = 0;
            // Filler cells first, then the others: removing the origin cell of a multi-cell block first would make the game remove its
            // filler cells itself, with break particles.
            for (int pass = 0; pass < 2; pass++) {
                for (Vector3i p : targets) {
                    boolean filler = reader.getFiller(p.x, p.y, p.z) != 0;
                    if (filler != (pass == 0) || reader.getBlock(p.x, p.y, p.z) == 0) {
                        continue;
                    }
                    if (SectionBlocks.setAt(world.getChunkStore(), p.x, p.y, p.z, BlockType.EMPTY_KEY, SET_BLOCK_NO_PARTICLES)) {
                        changed++;
                    }
                }
            }
            for (Vector3i p : targets) {
                if (reader.getFluidId(p.x, p.y, p.z) != Fluid.EMPTY_ID
                        && SectionBlocks.setFluidAt(world.getChunkStore(), p.x, p.y, p.z, Fluid.EMPTY_ID, (byte) 0)) {
                    changed++;
                }
            }
            return changed;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Station pad not cleared");
            Telemetry.error("pad-clearing", e, null, null);
            return 0;
        }
    }

    /** True if the cell holds the block of a registered structure's prefab cell (editability of its station does not matter). */
    private static boolean heldByStructure(SectionReader reader, List<BalloonRegistry.Entry> entries, List<StructureShape> shapes,
                                           Vector3i p) {
        BlockType bt = SectionBlocks.typeAt(reader, p.x, p.y, p.z);
        if (bt == null) {
            return false;
        }
        for (int i = 0; i < entries.size(); i++) {
            if (BalloonRegistry.holdsBlock(entries.get(i), shapes.get(i), bt, p.x, p.y, p.z)) {
                return true;
            }
        }
        return false;
    }
}
