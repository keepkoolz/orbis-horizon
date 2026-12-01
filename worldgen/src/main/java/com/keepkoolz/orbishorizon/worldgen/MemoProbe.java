package com.keepkoolz.orbishorizon.worldgen;

import com.keepkoolz.orbishorizon.api.TerrainProbe;

import java.util.HashMap;
import java.util.Map;

/**
 * A terrain probe that remembers the height of every column it was asked, for one planning on one thread. The generator is
 * deterministic, so the answers are those of the probe it wraps. The shore search walks the same columns again from neighbouring
 * candidates, so most reads of a sea cell hit the memory.
 */
final class MemoProbe implements TerrainProbe {
    private final TerrainProbe inner;
    private final Map<Long, Integer> heights = new HashMap<>();

    private MemoProbe(TerrainProbe inner) {
        this.inner = inner;
    }

    /** The probe with a memory of heights, the probe itself when it already has one. */
    static TerrainProbe of(TerrainProbe probe) {
        return probe instanceof MemoProbe ? probe : new MemoProbe(probe);
    }

    @Override
    public int height(int x, int z) {
        return heights.computeIfAbsent(((long) x << 32) | (z & 0xffffffffL), k -> inner.height(x, z));
    }

    @Override
    public String zone(int x, int z) {
        return inner.zone(x, z);
    }

    @Override
    public String biome(int x, int z) {
        return inner.biome(x, z);
    }

    @Override
    public String environment(int x, int z) {
        return inner.environment(x, z);
    }
}
