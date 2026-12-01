package com.keepkoolz.orbishorizon.worldgen;

import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;

/**
 * The small plants standing on natural columns near a restored area: how many of each kind, over how many columns. It decides, per
 * column and deterministically, which plant a restored column gets, so the restored ground looks like the ground around it.
 */
final class PlantCover {
    private final Map<String, Integer> kinds = new TreeMap<>();
    private int columns;
    private int plants;

    /** True for a plant that stands one block high and is not a tree part: grass, flowers, small bushes. */
    static boolean smallPlant(String id) {
        return id != null && id.startsWith("Plant_") && GenClear.removable(id) && !GenClear.isTree(id) && !id.contains("Trunk")
                && !id.contains("Vine") && !id.contains("Mushroom_Block") && !id.contains("Cactus");
    }

    /** Counts one natural column: its top block and the block just above it. Columns without a ground block are ignored. */
    void sample(String ground, String above) {
        if (ground == null || "Empty".equals(ground) || GenClear.removable(ground)) {
            return;
        }
        columns++;
        if (smallPlant(above)) {
            plants++;
            kinds.merge(above, 1, Integer::sum);
        }
    }

    /** The plant for a restored column, or null: a seeded draw against the sampled density, then a draw of the kind. */
    String pick(long seed, int x, int z) {
        if (columns == 0 || plants == 0) {
            return null;
        }
        SplittableRandom r = new SplittableRandom(seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ 0x7F4A7C15L);
        if (r.nextInt(columns) >= plants) {
            return null;
        }
        int n = r.nextInt(plants);
        for (Map.Entry<String, Integer> e : kinds.entrySet()) {
            n -= e.getValue();
            if (n < 0) {
                return e.getKey();
            }
        }
        return null;
    }
}
