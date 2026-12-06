package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import org.joml.Vector3i;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Blocks that rest on a structure about to leave (snow, a block put on a deck). Every group of blocks that rests on the structure
 * and touches nothing else would float once the structure is gone: it is removed with it. A group that touches anything else
 * (a roof, terrain, a tree, a building, another placed structure) stays.
 */
final class RestingBlocks {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** Columns searched beyond the structure's box on each horizontal side. */
    static final int SIDE_MARGIN = 1;
    /** Rows searched above the structure's highest block. */
    static final int TOP_MARGIN = 8;
    /** Cells read at most in one call, beyond that every group still being searched counts as held. */
    static final int MAX_VISITED = 32768;
    private static final int SET_BLOCK_NO_PARTICLES = 4;

    private RestingBlocks() {
    }

    /** What a world cell is for the search. */
    enum Kind {
        /** No block (air, or a fluid alone). */
        EMPTY,
        /** A block that may leave with the structure. */
        LOOSE,
        /** A cell that holds a group in place: a section not in memory, or a cell of another placed structure of the mod. */
        FIXED
    }

    @FunctionalInterface
    interface CellReader {
        Kind at(int x, int y, int z);
    }

    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private static final Comparator<Vector3i> BOTTOM_FIRST = Comparator.<Vector3i>comparingInt(v -> v.y).thenComparingInt(v -> v.x).thenComparingInt(v -> v.z);
    private static final Comparator<Vector3i> TOP_FIRST = Comparator.<Vector3i>comparingInt(v -> -v.y).thenComparingInt(v -> v.x).thenComparingInt(v -> v.z);

    /**
     * The cells to remove, highest first. structure: world cells of the structure's blocks in place (they are removed with it,
     * hold nothing and are never crossed).
     */
    static List<Vector3i> floating(Set<Vector3i> structure, CellReader reader) {
        List<Vector3i> result = new ArrayList<>();
        if (structure.isEmpty()) {
            return result;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Vector3i c : structure) {
            minX = Math.min(minX, c.x);
            minY = Math.min(minY, c.y);
            minZ = Math.min(minZ, c.z);
            maxX = Math.max(maxX, c.x);
            maxY = Math.max(maxY, c.y);
            maxZ = Math.max(maxZ, c.z);
        }
        int boxMinX = minX - SIDE_MARGIN;
        int boxMaxX = maxX + SIDE_MARGIN;
        int boxMinZ = minZ - SIDE_MARGIN;
        int boxMaxZ = maxZ + SIDE_MARGIN;
        int boxMaxY = maxY + TOP_MARGIN;

        List<Vector3i> sorted = new ArrayList<>(structure);
        sorted.sort(BOTTOM_FIRST);
        // Cells already read: a cell is read once. A group that meets a block read by an earlier group is held.
        Map<Vector3i, Kind> visited = new HashMap<>();
        int reads = 0;
        boolean budgetSpent = false;
        for (Vector3i base : sorted) {
            if (budgetSpent) {
                break;
            }
            Vector3i seed = new Vector3i(base.x, base.y + 1, base.z);
            if (structure.contains(seed) || visited.containsKey(seed)) {
                continue;
            }
            if (reads >= MAX_VISITED) {
                break;
            }
            reads++;
            Kind seedKind = reader.at(seed.x, seed.y, seed.z);
            visited.put(seed, seedKind);
            if (seedKind != Kind.LOOSE) {
                continue;
            }
            List<Vector3i> group = new ArrayList<>();
            Set<Vector3i> inGroup = new HashSet<>();
            inGroup.add(seed);
            ArrayDeque<Vector3i> queue = new ArrayDeque<>();
            group.add(seed);
            queue.add(seed);
            boolean held = false;
            while (!queue.isEmpty() && !held) {
                Vector3i cur = queue.poll();
                for (int[] f : FACES) {
                    int nx = cur.x + f[0];
                    int ny = cur.y + f[1];
                    int nz = cur.z + f[2];
                    Vector3i n = new Vector3i(nx, ny, nz);
                    if (structure.contains(n)) {
                        continue;
                    }
                    if (nx < boxMinX || nx > boxMaxX || nz < boxMinZ || nz > boxMaxZ || ny < minY || ny > boxMaxY) {
                        held = true;
                        break;
                    }
                    Kind known = visited.get(n);
                    if (known != null) {
                        if (known == Kind.EMPTY || inGroup.contains(n)) {
                            continue;
                        }
                        held = true;
                        break;
                    }
                    if (reads >= MAX_VISITED) {
                        held = true;
                        budgetSpent = true;
                        break;
                    }
                    reads++;
                    Kind k = reader.at(nx, ny, nz);
                    visited.put(n, k);
                    if (k == Kind.EMPTY) {
                        continue;
                    }
                    if (k == Kind.FIXED) {
                        held = true;
                        break;
                    }
                    group.add(n);
                    inGroup.add(n);
                    queue.add(n);
                }
            }
            if (!held) {
                result.addAll(group);
            }
        }
        result.sort(TOP_FIRST);
        return result;
    }

    /** Removes the groups resting on the structure placed at this origin. Returns the number of blocks removed. Never throws. */
    static int clear(World world, StructureShape s, Vector3i origin, Rotation rotation) {
        try {
            SectionReader reader = new SectionReader(world.getChunkStore());
            Set<Vector3i> structure = new HashSet<>();
            for (List<StructureShape.Cell> cells : List.of(s.cells(), s.legacyCells())) {
                for (StructureShape.Cell c : cells) {
                    Vector3i p = c.rotated(rotation).add(origin);
                    BlockType bt = SectionBlocks.typeAt(reader, p.x, p.y, p.z);
                    if (bt != null && BalloonManager.sameBlock(bt, c)) {
                        structure.add(p);
                    }
                }
            }
            if (structure.isEmpty()) {
                return 0;
            }
            int minX = Integer.MAX_VALUE;
            int minY = Integer.MAX_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxY = Integer.MIN_VALUE;
            int maxZ = Integer.MIN_VALUE;
            for (Vector3i c : structure) {
                minX = Math.min(minX, c.x);
                minY = Math.min(minY, c.y);
                minZ = Math.min(minZ, c.z);
                maxX = Math.max(maxX, c.x);
                maxY = Math.max(maxY, c.y);
                maxZ = Math.max(maxZ, c.z);
            }
            List<BalloonRegistry.Entry> others = BalloonRegistry.near(world, minX - SIDE_MARGIN, minY, minZ - SIDE_MARGIN,
                    maxX + SIDE_MARGIN, maxY + TOP_MARGIN, maxZ + SIDE_MARGIN);
            List<StructureShape> shapes = new ArrayList<>(others.size());
            for (BalloonRegistry.Entry e : others) {
                shapes.add(BalloonRegistry.shapeOf(e));
            }
            CellReader cellReader = (x, y, z) -> {
                if (y < ChunkUtil.MIN_Y || y > BalloonManager.WORLD_MAX_Y) {
                    return Kind.EMPTY;
                }
                if (!reader.hasStorageInMemory(x, y, z)) {
                    return Kind.FIXED;
                }
                if (reader.getBlock(x, y, z) == 0) {
                    return Kind.EMPTY;
                }
                for (int i = 0; i < others.size(); i++) {
                    if (BalloonRegistry.hasCellAt(others.get(i), shapes.get(i), x, y, z)) {
                        return Kind.FIXED;
                    }
                }
                return Kind.LOOSE;
            };
            List<Vector3i> cells = floating(structure, cellReader);
            if (cells.isEmpty()) {
                return 0;
            }
            int removed = 0;
            // Filler cells first, then the others: removing the origin cell of a multi-cell block first would make the game remove
            // the filler cells itself, with break particles.
            for (int pass = 0; pass < 2; pass++) {
                for (Vector3i p : cells) {
                    boolean filler = reader.getFiller(p.x, p.y, p.z) != 0;
                    if (filler != (pass == 0) || reader.getBlock(p.x, p.y, p.z) == 0) {
                        continue;
                    }
                    if (SectionBlocks.setAt(world.getChunkStore(), p.x, p.y, p.z, BlockType.EMPTY_KEY, SET_BLOCK_NO_PARTICLES)) {
                        removed++;
                    }
                }
            }
            return removed;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Blocks resting on a structure not removed");
            Telemetry.error("resting-blocks", e, null, null);
            return 0;
        }
    }
}
