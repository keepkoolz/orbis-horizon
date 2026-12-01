package com.keepkoolz.orbishorizon.worldgen;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntBinaryOperator;

/**
 * The ground as the plot, road, tree and apron planners read it, from the cells of a {@link CellCache}: the same answers as
 * {@link WorldColumns} gives on the world thread, with the ground level of a column found by the same scan. It never touches the world,
 * so a planning thread can use it.
 * <p>
 * A cell that is not in the cache is either read at once from a {@link CellCache.Source} (direct view, world thread or tests), or,
 * for a view that runs on the planning thread, noted as missing and answered with a guess (solid rock up to the height hint, air
 * above it). A plan made over guesses is thrown away: the world thread reads the missing cells and the plan is made again, until a run
 * finds every cell it reads in the cache. That last run read real cells only, so it gives what a direct view gives.
 */
final class CellView implements PathPainter.ColumnView, Surface.Cells {
    private static final String EMPTY = "Empty";
    /** The block guessed for a missing cell at or below the height hint. */
    static final String GUESS_GROUND = "Rock_Stone";

    private final CellCache cache;
    private final CellCache.Source source;
    private final IntBinaryOperator hint;
    private final int yMin;
    private final int yMax;
    private final Map<Long, Integer> surfaces = new HashMap<>();
    private final Surface.Layers layers = new Surface.Layers();
    private final Map<Long, Boolean> structures = new HashMap<>();
    /** Missing cells {x, y, z} of a guessing view, and their keys. */
    private final java.util.List<int[]> missing;
    private final java.util.Set<Long> missingKeys;

    private CellView(CellCache cache, CellCache.Source source, IntBinaryOperator hint, int yMin, int yMax, boolean guessing) {
        this.cache = cache;
        this.source = source;
        this.hint = hint;
        this.yMin = yMin;
        this.yMax = yMax;
        this.missing = guessing ? new java.util.ArrayList<>() : null;
        this.missingKeys = guessing ? new java.util.HashSet<>() : null;
    }

    /** A view that reads a missing cell from the source into the cache at once. */
    static CellView direct(CellCache cache, CellCache.Source source, IntBinaryOperator hint, int yMin, int yMax) {
        return new CellView(cache, source, hint, yMin, yMax, false);
    }

    /** A view that only reads the cache: a missing cell is noted and guessed. Safe on a planning thread while nobody writes the cache. */
    static CellView guessing(CellCache cache, IntBinaryOperator hint, int yMin, int yMax) {
        return new CellView(cache, null, hint, yMin, yMax, true);
    }

    /** The cells a guessing view did not find, in the order it asked for them. */
    java.util.List<int[]> missing() {
        return missing == null ? java.util.List.of() : missing;
    }

    /** The slot of a cell in the cache, -1 when it is missing (guessed). */
    private int slot(int x, int y, int z) {
        long k = TreeCut.key(x, y, z);
        int s = cache.find(k);
        if (s >= 0) {
            return s;
        }
        if (source != null) {
            source.read(x, y, z, cache);
            return cache.find(k);
        }
        if (missingKeys.add(k)) {
            missing.add(new int[] {x, y, z});
        }
        return -1;
    }

    private boolean guessGround(int x, int y, int z) {
        return y <= hint.applyAsInt(x, z);
    }

    @Override
    public int surfaceY(int x, int z) {
        long k = PathPainter.key(x, z);
        Integer known = surfaces.get(k);
        if (known != null) {
            return known;
        }
        int found = Surface.of(this, x, z, Math.min(yMax, hint.applyAsInt(x, z) + WorldColumns.SCAN_UP), yMin, yMin, layers);
        surfaces.put(k, found);
        return found;
    }

    /** A column that holds a structure block between its ground and the top of the scan, from the cells already read for the ground. */
    @Override
    public boolean structure(int x, int z) {
        long k = PathPainter.key(x, z);
        Boolean known = structures.get(k);
        if (known != null) {
            return known;
        }
        int s = surfaceY(x, z);
        boolean found = Structures.column(this, x, z, s, Math.min(yMax, Math.max(s, hint.applyAsInt(x, z) + WorldColumns.SCAN_UP)));
        structures.put(k, found);
        return found;
    }

    @Override
    public String blockAt(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return EMPTY;
        }
        int s = slot(x, y, z);
        if (s < 0) {
            return guessGround(x, y, z) ? GUESS_GROUND : EMPTY;
        }
        String id = cache.id(s);
        return id == null || EMPTY.equals(id) ? EMPTY : id;
    }

    @Override
    public String at(int x, int y, int z) {
        return blockAt(x, y, z);
    }

    @Override
    public boolean loaded(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return false;
        }
        int s = slot(x, y, z);
        return s < 0 || (cache.flags(s) & CellCache.LOADED) != 0;
    }

    /** True for a cell that holds water. */
    @Override
    public boolean water(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return false;
        }
        int s = slot(x, y, z);
        return s >= 0 && (cache.flags(s) & CellCache.WATER) != 0;
    }

    /** True for a block that can be cleared away (vegetation, pebbles). */
    boolean removable(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return false;
        }
        int s = slot(x, y, z);
        return s >= 0 && cache.id(s) != null && GenClear.removable(cache.id(s));
    }

    /** True for a solid block that is not vegetation: what a trunk can stand on. */
    @Override
    public boolean solid(int x, int y, int z) {
        if (WorldgenApi.world().outOfHeight(y)) {
            return false;
        }
        int s = slot(x, y, z);
        if (s < 0) {
            return guessGround(x, y, z);
        }
        return (cache.flags(s) & CellCache.SOLID) != 0;
    }
}
