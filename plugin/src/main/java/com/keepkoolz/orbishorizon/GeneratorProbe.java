package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import com.hypixel.hytale.builtin.worldgen.chunk.ZoneBiomeResult;
import com.keepkoolz.orbishorizon.api.TerrainProbe;


/** Terrain of a world read from the game's chunk generator with the world seed. Safe from any thread. */
final class GeneratorProbe implements TerrainProbe {

    private final ChunkGenerator generator;
    private final int seed;

    private GeneratorProbe(ChunkGenerator generator, int seed) {
        this.generator = generator;
        this.seed = seed;
    }

    /** Whether the feature can run in a world: READY, WAIT while the generator is not loaded yet, OFF for good. */
    enum Availability { READY, WAIT, OFF }

    static Availability availability(boolean deleteOnRemove, Object generator) {
        if (deleteOnRemove) {
            return Availability.OFF;
        }
        if (generator == null) {
            return Availability.WAIT;
        }
        return generator instanceof ChunkGenerator ? Availability.READY : Availability.OFF;
    }

    static Availability availability(World world) {
        return availability(world.getWorldConfig().isDeleteOnRemove(), world.getChunkStore().getGenerator());
    }

    /**
     * The probe of a world, or null when the world is deleted when it is removed (an instance, a throwaway world), when its
     * generator is not the game's chunk generator, or while the generator is still loading.
     */
    static GeneratorProbe of(World world) {
        Object generator = world.getChunkStore().getGenerator();
        Availability a = availability(world.getWorldConfig().isDeleteOnRemove(), generator);
        if (a == Availability.READY) {
            return new GeneratorProbe((ChunkGenerator) generator, (int) world.getWorldConfig().getSeed());
        }
        return null;
    }

    @Override
    public int height(int x, int z) {
        return generator.getHeight(seed, x, z);
    }

    @Override
    public String zone(int x, int z) {
        ZoneBiomeResult r = generator.getZoneBiomeResultAt(seed, x, z);
        if (r == null || r.getZoneResult() == null || r.getZoneResult().getZone() == null) {
            return "";
        }
        return r.getZoneResult().getZone().name();
    }

    @Override
    public String biome(int x, int z) {
        ZoneBiomeResult r = generator.getZoneBiomeResultAt(seed, x, z);
        if (r == null || r.getBiome() == null || r.getBiome().getName() == null) {
            return "";
        }
        return r.getBiome().getName();
    }

    @Override
    public String environment(int x, int z) {
        try {
            ZoneBiomeResult r = generator.getZoneBiomeResultAt(seed, x, z);
            if (r == null || r.getBiome() == null || r.getBiome().getEnvironmentContainer() == null) {
                return "";
            }
            Environment e = Environment.getAssetMap().getAsset(r.getBiome().getEnvironmentContainer().getEnvironmentAt(seed, x, z));
            return e == null || e.getId() == null ? "" : e.getId();
        } catch (RuntimeException e) {
            return "";
        }
    }
}
