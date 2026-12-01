package com.keepkoolz.orbishorizon.worldgen;

import com.keepkoolz.orbishorizon.api.TerrainProbe;

import java.util.Set;

/**
 * The forest rule of the site search. A village or a hamlet clears the trees of its plots and roads, so one centred in a forest is
 * accepted only when the forest goes on all around it: the biome is sampled on rings outside the extent of the settlement (its site radius
 * plus {@link VillagePlanner#SITE_EXTRA}) up to {@link #width} blocks beyond it, and at least {@link #SHARE_PERCENT} per cent of the
 * samples must be forest biomes of the catalog. A small wood that the settlement would swallow, or the edge of a forest, fails.
 * Pure, reads only {@link TerrainProbe#biome}.
 */
final class ForestBelt {
    /** Width of the belt of a village, in blocks beyond its extent. */
    static final int VILLAGE_WIDTH = 32;
    /** Width of the belt of a hamlet, in blocks beyond its extent. */
    static final int HAMLET_WIDTH = 24;
    /** Rings of samples across the belt, the last one at its outer edge. */
    static final int RINGS = 3;
    /** Distance, in blocks of arc, between two samples of a ring. */
    static final int ARC_STEP = 10;
    /** Least share of the samples, in per cent, that must be forest biomes. */
    static final int SHARE_PERCENT = 80;
    /** Least share, in per cent, of the samples of the belt of a swamp house that must be swamp biomes. */
    static final int SWAMP_SHARE_PERCENT = 60;

    private ForestBelt() {
    }

    /** What a check found. forest and sampled count the reads made: the check stops as soon as the answer is known. */
    record Verdict(boolean enough, int forest, int sampled, int total, int needed) {
    }

    /** Width of the belt of a settlement of the site radius: VILLAGE_WIDTH for a village, HAMLET_WIDTH for a hamlet. */
    static int width(int radius) {
        return radius >= VillageSites.VILLAGE_RADIUS ? VILLAGE_WIDTH : HAMLET_WIDTH;
    }

    /** Distance from the centre to the outer edge of the planned area of a settlement of the site radius. */
    static int extent(int radius) {
        return radius + VillagePlanner.SITE_EXTRA;
    }

    /** Samples on ring k (0 to RINGS - 1): the ring is extent plus a third of the width further out per ring, the last at the edge of the belt. */
    private static int ringRadius(int radius, int k) {
        return extent(radius) + width(radius) * (k + 1) / RINGS;
    }

    private static int ringPoints(int r) {
        return (int) StrictMath.ceil(2 * StrictMath.PI * r / ARC_STEP);
    }

    /** Number of samples of the belt of a settlement of the site radius. */
    static int samples(int radius) {
        int n = 0;
        for (int k = 0; k < RINGS; k++) {
            n += ringPoints(ringRadius(radius, k));
        }
        return n;
    }

    /** True when the centre biome (name without prefix) is one of the forest biomes: the rule applies to the site. */
    static boolean applies(TerrainProbe t, Set<String> forest, int x, int z) {
        return !forest.isEmpty() && forest.contains(VillageSites.biomeName(t.biome(x, z)));
    }

    /**
     * Samples the belt around (x, z) for a settlement of the site radius. Every other ring is turned by half a step so that the samples do
     * not line up along the radii. Stops reading as soon as the share is reached or can no longer be reached.
     */
    static Verdict check(TerrainProbe t, Set<String> forest, int x, int z, int radius) {
        return check(t, forest, x, z, radius, SHARE_PERCENT);
    }

    /** Same as {@link #check(TerrainProbe, Set, int, int, int)} with another least share of the samples, in per cent. */
    static Verdict check(TerrainProbe t, Set<String> forest, int x, int z, int radius, int sharePercent) {
        int total = samples(radius);
        int needed = (total * sharePercent + 99) / 100;
        int allowedMisses = total - needed;
        int found = 0, misses = 0;
        for (int k = 0; k < RINGS; k++) {
            int r = ringRadius(radius, k);
            int points = ringPoints(r);
            double turn = (k % 2) * StrictMath.PI / points;
            for (int i = 0; i < points; i++) {
                double angle = turn + 2 * StrictMath.PI * i / points;
                int sx = x + (int) Math.round(r * StrictMath.cos(angle)), sz = z + (int) Math.round(r * StrictMath.sin(angle));
                if (forest.contains(VillageSites.biomeName(t.biome(sx, sz)))) {
                    found++;
                    if (found >= needed) {
                        return new Verdict(true, found, found + misses, total, needed);
                    }
                } else {
                    misses++;
                    if (misses > allowedMisses) {
                        return new Verdict(false, found, found + misses, total, needed);
                    }
                }
            }
        }
        return new Verdict(found >= needed, found, found + misses, total, needed);
    }
}
