package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.builtin.locate.PrefabPatternSearchUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The structure search of the game (the module that serves /locate prefab), on the generator of a world. Kept apart from the rest so
 * that a game without this module only fails here, as a LinkageError the caller catches.
 */
final class LocateFinder implements StructureSearch.Finder {
    private final ChunkGenerator generator;
    private final int seed;

    private LocateFinder(ChunkGenerator generator, int seed) {
        this.generator = generator;
        this.seed = seed;
    }

    /**
     * The finder of a world, or null when the world does not use the prefab generator of the game. Call on the thread of the world,
     * as the game does for /locate. The seed is the world seed narrowed to an int, as /locate passes it.
     */
    static LocateFinder of(World world) {
        if (world.getChunkStore().getGenerator() instanceof ChunkGenerator g) {
            return new LocateFinder(g, (int) world.getWorldConfig().getSeed());
        }
        return null;
    }

    @Override
    public List<StructureSearch.Hit> find(String key, int x, int z, int radius, int max) {
        List<Map.Entry<String, Vector3i>> found = PrefabPatternSearchUtil.search(generator, seed, x, z, radius, key, max);
        List<StructureSearch.Hit> out = new ArrayList<>(found.size());
        for (Map.Entry<String, Vector3i> e : found) {
            Vector3i p = e.getValue();
            out.add(new StructureSearch.Hit(e.getKey(), p.x, p.y, p.z));
        }
        return out;
    }
}
