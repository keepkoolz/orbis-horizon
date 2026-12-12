package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3i;

/**
 * Biome category of a station or a village landmark for the ink background of the journal map. The category is read once per station from the world
 * generator (the same zone and biome lookup as {@link BiomeWood}) and kept in memory.
 */
final class MapBiome {
    private MapBiome() {}

    static final String TEMPERATE = "temperate";
    static final String DESERT = "desert";
    static final String BOREAL = "boreal";
    static final String VOLCANIC = "volcanic";
    static final String WATER = "water";
    static final String UNKNOWN = "unknown";

    private static final Map<String, List<String>> TEXTURES = Map.of(
            TEMPERATE, List.of("MapLeafy", "MapHills"),
            DESERT, List.of("MapDunes", "MapCactus"),
            BOREAL, List.of("MapPine", "MapMountain"),
            VOLCANIC, List.of("MapVolcanic"),
            WATER, List.of("MapWaves", "MapIsle"),
            UNKNOWN, List.of("MapHills"));

    /** Stations kept at most; the oldest entry goes first. */
    private static final int MAX_CACHED = 512;

    private static final Map<String, Map<Vector3i, String>> CACHE = new HashMap<>();

    /** Stamp textures of a category, the unknown category's for a null or unrecognised one. */
    static List<String> textures(String category) {
        List<String> t = category == null ? null : TEXTURES.get(category);
        return t == null ? TEXTURES.get(UNKNOWN) : t;
    }

    /**
     * Category of a zone and biome: water when the zone or the biome name contains ocean, lake, river, shore or sea (any case),
     * else by zone number (1 temperate, 2 desert, 3 boreal, 4 volcanic). A missing name or another zone is unknown.
     */
    static String categoryOf(String zone, String biome) {
        if (zone == null || biome == null) {
            return UNKNOWN;
        }
        if (isWater(zone) || isWater(biome)) {
            return WATER;
        }
        if (zone.startsWith("Zone1")) {
            return TEMPERATE;
        } else if (zone.startsWith("Zone2")) {
            return DESERT;
        } else if (zone.startsWith("Zone3")) {
            return BOREAL;
        } else if (zone.startsWith("Zone4")) {
            return VOLCANIC;
        }
        return UNKNOWN;
    }

    private static boolean isWater(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.contains("ocean") || n.contains("lake") || n.contains("river") || n.contains("shore") || n.contains("sea");
    }

    /**
     * Most frequent category among the samples around (x, z), null when the generator gives nothing (not ready, another
     * generator) or on failure, so that the caller does not keep it. Never throws.
     */
    static String categoryAt(World world, int x, int z) {
        try {
            List<String[]> samples = BiomeWood.zoneBiomesAt(world, x, z);
            if (samples == null) {
                return null;
            }
            List<String> cats = new ArrayList<>(samples.size());
            for (String[] zb : samples) {
                cats.add(zb == null ? null : categoryOf(zb[0], zb[1]));
            }
            return BiomeWood.chooseSpecies(cats);
        } catch (Throwable t) {
            Telemetry.error("discovery", t, "journal", "biome");
            return null;
        }
    }

    /**
     * Categories of the stations and landmarks, same order. Each point is read from the generator once and kept (per world, bounded): only a
     * real result is kept, an unavailable one shows as unknown and is read again next time. The cache is pruned against every
     * balloon station and every place of the world, not the ones this player knows, so players do not evict each other. Call it on the world
     * thread when the map opens, never from a tick.
     */
    static synchronized List<String> categories(World world, String worldName, List<StationRoutes.Node> nodes) {
        Map<Vector3i, String> cache = CACHE.computeIfAbsent(worldName, k -> new LinkedHashMap<>());
        java.util.Set<Vector3i> present = new java.util.HashSet<>();
        for (TransitNetwork.Station s : TransitNetwork.get().stations(worldName, Deployables.STATION_KIND)) {
            present.add(s.origin);
        }
        for (VillageLocks.Settlement v : VillageLocks.places(worldName)) {
            GeneratedSettlement.Place p = v.place;
            if (p != null) {
                present.add(new Vector3i(p.x(), p.y(), p.z()));
            }
        }
        cache.keySet().removeIf(o -> !present.contains(o));
        List<String> out = new ArrayList<>(nodes.size());
        for (StationRoutes.Node n : nodes) {
            String c = cache.get(n.origin());
            if (c == null) {
                c = categoryAt(world, (int) Math.round(n.x()), (int) Math.round(n.z()));
                if (c != null) {
                    if (cache.size() >= MAX_CACHED) {
                        cache.remove(cache.keySet().iterator().next());
                    }
                    cache.put(n.origin(), c);
                }
            }
            out.add(c == null ? UNKNOWN : c);
        }
        return out;
    }
}
