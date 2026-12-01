package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Pure layout of a trapper cabin or a swamp witch house: one building of the cabins (or the witch houses) of the catalog, centred on the site, turned by the seed, and a short
 * path from its door to CABIN_PATH blocks past the edge of its footprint, without any road network. The layout is a {@link VillagePlan} of one building, built
 * like a village (plot, tree cut, path, paste, apron, chests, trophies).
 */
final class CabinPlanner {
    /** The building type of a cabin in the layout and the registry. */
    static final String TYPE = "cabin";
    /** The building type of a swamp witch house in the layout and the registry. */
    static final String WITCH_TYPE = "witch";
    /** Blocks of path past the edge of the footprint, in front of the door. */
    static final int CABIN_PATH = 5;

    private CabinPlanner() {
    }

    /**
     * Plans the cabin of a site: the variant (of the zone, else a general one) and the rotation are drawn from the seed, the cell and
     * the site. Null when the catalog has no cabin variant with a template.
     */
    static VillagePlan plan(long seed, int cellX, int cellZ, int x, int z, String zone, VillageCatalog c, Map<String, BuildingTemplate> templates) {
        return plan(seed, cellX, cellZ, x, z, zone, false, c, templates);
    }

    /**
     * Same as the cabin layout for a site of a swamp when witch is true: the variant comes from the witch houses of the catalog and the
     * building type is {@link #WITCH_TYPE}. Null when the catalog has none with a template.
     */
    static VillagePlan plan(long seed, int cellX, int cellZ, int x, int z, String zone, boolean witch, VillageCatalog c,
                            Map<String, BuildingTemplate> templates) {
        List<VillageCatalog.Variant> local = new ArrayList<>();
        List<VillageCatalog.Variant> general = new ArrayList<>();
        String z0 = zone == null ? "" : zone;
        int cut = z0.indexOf('_');
        String zoneName = cut > 0 ? z0.substring(0, cut) : z0;
        for (VillageCatalog.Variant v : witch ? c.witchHouses() : c.cabins()) {
            if (!templates.containsKey(v.prefab())) {
                continue;
            }
            if (v.zones().isEmpty()) {
                general.add(v);
            } else if (v.zones().contains(zoneName)) {
                local.add(v);
            }
        }
        List<VillageCatalog.Variant> pool = local.isEmpty() ? general : local;
        if (pool.isEmpty()) {
            return null;
        }
        SplittableRandom rnd = new SplittableRandom(seed ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL)
                ^ (x * 0x632BE59BD9B4E019L) ^ (z * 0x85157AF5L) ^ 0xCAB1E);
        VillageCatalog.Variant v = pool.get(rnd.nextInt(pool.size()));
        BuildingTemplate t = templates.get(v.prefab());
        Rotation rot = Rotation.VALUES[rnd.nextInt(4)];
        // footprint of the building turned, relative to the paste origin
        int[] a = turn(rot, t.minX(), t.minZ()), b = turn(rot, t.maxX(), t.maxZ());
        int fMinX = Math.min(a[0], b[0]), fMaxX = Math.max(a[0], b[0]), fMinZ = Math.min(a[1], b[1]), fMaxZ = Math.max(a[1], b[1]);
        // the footprint is centred on the site
        int ox = x - (fMinX + fMaxX) / 2, oz = z - (fMinZ + fMaxZ) / 2;
        int[] an = turn(rot, t.anchor().x, t.anchor().z);
        int ax = ox + an[0], az = oz + an[1];
        BuildingTemplate.Side street = t.street().rotated(rot);
        int minX = ox + fMinX, maxX = ox + fMaxX, minZ = oz + fMinZ, maxZ = oz + fMaxZ;
        VillagePlan.Placed placed = new VillagePlan.Placed(witch ? WITCH_TYPE : TYPE, v.prefab(), ox, oz, rot, ax, az, minX, maxX, minZ, maxZ);
        // the path: from the anchor cell to CABIN_PATH cells past the edge of the footprint, three wide outside the footprint
        Map<Long, VillagePlan.RoadCell> roads = new LinkedHashMap<>();
        int px = -street.dz(), pz = street.dx();
        int inset = 0;
        while (inside(ax + street.dx() * inset, az + street.dz() * inset, minX, maxX, minZ, maxZ)) {
            inset++;
        }
        int last = Math.max(0, inset - 1) + CABIN_PATH;
        for (int step = 0; step <= last; step++) {
            int cx = ax + street.dx() * step, cz = az + street.dz() * step;
            add(roads, cx, cz);
            for (int side = -1; side <= 1; side += 2) {
                int sx = cx + px * side, sz = cz + pz * side;
                if (sx < minX || sx > maxX || sz < minZ || sz > maxZ) {
                    add(roads, sx, sz);
                }
            }
        }
        List<VillagePlan.RoadCell> cells = new ArrayList<>(roads.values());
        for (VillagePlan.RoadCell r : cells) {
            minX = Math.min(minX, r.x());
            maxX = Math.max(maxX, r.x());
            minZ = Math.min(minZ, r.z());
            maxZ = Math.max(maxZ, r.z());
        }
        int m = VillagePlan.MARGIN;
        return new VillagePlan(false, List.of(placed), List.copyOf(cells), minX - m, maxX + m, minZ - m, maxZ + m);
    }

    private static boolean inside(int x, int z, int minX, int maxX, int minZ, int maxZ) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    private static void add(Map<Long, VillagePlan.RoadCell> roads, int x, int z) {
        roads.putIfAbsent(PathPainter.key(x, z), new VillagePlan.RoadCell(x, z, VillagePlanner.STYLE_LANE));
    }

    private static int[] turn(Rotation r, int x, int z) {
        Vector3i v = r.rotateYaw(new Vector3i(x, 0, z), new Vector3i());
        return new int[] {v.x, v.z};
    }
}
