package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntBinaryOperator;

/**
 * The ground as the builders read it on the world thread for small checks (sweep, tree search of a column, ground of a tree), from the
 * sections in memory, with the ground level of a column kept until the next view and every block read counted for the tick budget.
 * The plans themselves read the same cells through {@link CellView} on the planning thread. Shared by the village builder and the
 * builder of a lone station.
 */
class WorldColumns implements PathPainter.ColumnView, Surface.Cells {
    /** The surface scan of a column starts this far above the hint of the height grid. */
    static final int SCAN_UP = 8;
    private static final String EMPTY = "Empty";

    private final SectionReader reader;
    private final IntBinaryOperator hint;
    private final int yMin;
    private final int yMax;
    private final Map<Long, Integer> surfaces = new HashMap<>();
    /** The wood layers examined for the buried trunks of the columns asked, shared by them. */
    private final Surface.Layers layers = new Surface.Layers();
    private int reads;
    /** True when the time spent in reads is measured (FINE journal of the builders). */
    private boolean timed;
    private long readNanos;

    /** Measures the time of the reads from now on, see {@link #takeReadNanos}. */
    void timed() {
        this.timed = true;
    }

    /** The nanoseconds spent in block reads since the last call (0 unless {@link #timed}). */
    long takeReadNanos() {
        long n = readNanos;
        readNanos = 0;
        return n;
    }

    private void count() {
        reads++;
    }

    /** hint gives the highest height the real ground of a column can have (sampled terrain height), yMin and yMax bound the reads. */
    WorldColumns(World world, IntBinaryOperator hint, int yMin, int yMax) {
        this.reader = new SectionReader(world.getChunkStore());
        this.hint = hint;
        this.yMin = yMin;
        this.yMax = yMax;
    }

    /** The block reads since the last call, for the tick budget. */
    int takeReads() {
        int r = reads;
        reads = 0;
        return r;
    }

    @Override
    public int surfaceY(int x, int z) {
        long k = PathPainter.key(x, z);
        Integer known = surfaces.get(k);
        if (known != null) {
            return known;
        }
        int found = Surface.of(this, x, z, Math.min(yMax, hint.applyAsInt(x, z) + SCAN_UP), yMin, yMin, layers);
        surfaces.put(k, found);
        return found;
    }

    @Override
    public boolean structure(int x, int z) {
        int s = surfaceY(x, z);
        return Structures.column(this, x, z, s, Math.min(yMax, Math.max(s, hint.applyAsInt(x, z) + SCAN_UP)));
    }

    @Override
    public String blockAt(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return EMPTY;
        }
        count();
        long t0 = timed ? System.nanoTime() : 0;
        BlockType t = WorldgenApi.world().typeAt(reader, x, y, z);
        if (timed) {
            readNanos += System.nanoTime() - t0;
        }
        return t == null || BlockType.EMPTY_KEY.equals(t.getId()) ? EMPTY : t.getId();
    }

    @Override
    public String at(int x, int y, int z) {
        return blockAt(x, y, z);
    }

    @Override
    public boolean loaded(int x, int y, int z) {
        return !WorldgenApi.world().outOfHeight(y) && reader.hasStorageInMemory(x, y, z);
    }

    /** True for a cell that holds water. */
    @Override
    public boolean water(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return false;
        }
        count();
        return WorldgenApi.world().isWaterCell(reader, x, y, z);
    }

    boolean removable(int x, int y, int z) {
        count();
        return !WorldgenApi.world().outOfHeight(y) && GenClear.removableAt(reader, x, y, z);
    }

    /** True for a solid block that is not vegetation: what a trunk can stand on. */
    @Override
    public boolean solid(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return false;
        }
        count();
        BlockType t = WorldgenApi.world().typeAt(reader, x, y, z);
        return t != null && t.getMaterial() == BlockMaterial.Solid && !GenClear.removable(t.getId());
    }
}
