package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.StationKinds;
import org.joml.Vector3i;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The structure of a generated lone balloon station: a variant of the catalog type "station" (the village station) drawn by the
 * site, else the prefab of the player station when the catalog has no usable one. Gives the geometry the planners, the chunk
 * gating and the builder need, and the plot of the structure for the ground work. Pure but for the reads of the catalog and of the
 * kinds of the API.
 */
final class LoneStation {
    /** Half side of the square around the quay that is kept free of blocks above the quay layer plus {@link #SQUARE_HEIGHT} (a balloon docks and leaves there). */
    static final int FLIGHT_HALF = 12;
    /** Half side of the column above the pad that is free without any height limit. */
    static final int COLUMN_HALF = 3;
    /** Height above the quay layer allowed in the square around the pad. */
    static final int SQUARE_HEIGHT = 2;
    private static final String STATION_TYPE = "station";

    private LoneStation() {
    }

    /**
     * What the site needs of a lone station. template is the footprint and the markers (a real one for a village station, one made
     * of the cells of the prefab for the player prefab), village is true for a village station, min and max the box of the structure
     * and of its flight square in the paste frame (the one the planners test), boarding the point passengers board at.
     */
    record Shape(String prefab, BuildingTemplate template, boolean village, int[] min, int[] max, int[] boarding) {
    }

    /** The shape of the station at a site (the variant drawn by the column), with the player prefab when the catalog has no usable station. Never throws. */
    static Shape shape(int x, int z) {
        try {
            VillageAssets.Loaded assets = VillageAssets.current();
            List<String> prefabs = new ArrayList<>();
            for (VillageCatalog.BuildingType t : assets.catalog().types()) {
                if (STATION_TYPE.equals(t.id())) {
                    for (VillageCatalog.Variant v : t.variants()) {
                        BuildingTemplate bt = assets.templates().get(v.prefab());
                        if (bt != null && bt.quay() != null && bt.npcPoints().size() == 1) {
                            prefabs.add(v.prefab());
                        }
                    }
                }
            }
            if (!prefabs.isEmpty()) {
                long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ 0x57A71;
                h ^= h >>> 29;
                String prefab = prefabs.get((int) Math.floorMod(h, (long) prefabs.size()));
                return of(prefab, assets.templates().get(prefab));
            }
        } catch (RuntimeException | LinkageError e) {
            // the player prefab then
        }
        return legacy();
    }

    /**
     * The shape of the station of an entry: the player prefab for a built station that was not recorded with a prefab (stations of
     * earlier versions), for a village's own station and for one recorded with it, else the one drawn at the site.
     */
    static Shape shapeOf(GeneratedStations.Entry e, int x, int z) {
        if (e.village || LEGACY_PREFAB.equals(e.prefab) || e.prefab == null && e.state == GeneratedStations.State.BUILT) {
            return legacy();
        }
        return shape(x, z);
    }

    static final String LEGACY_PREFAB = "Balloon_Landing_zone";

    /** The shape of a village station template. */
    static Shape of(String prefab, BuildingTemplate t) {
        Vector3i q = t.quay();
        int[] min = {Math.min(t.minX(), q.x - FLIGHT_HALF), 0, Math.min(t.minZ(), q.z - FLIGHT_HALF)};
        int[] max = {Math.max(t.maxX(), q.x + FLIGHT_HALF), 0, Math.max(t.maxZ(), q.z + FLIGHT_HALF)};
        return new Shape(prefab, t, true, min, max, new int[] {q.x, q.y, q.z});
    }

    private static volatile Object legacyKinds;
    private static volatile Shape legacyShape;

    /** The player prefab: its place box and boarding point, a template made of its cells (null when they cannot be read). Read once per API. */
    static Shape legacy() {
        Object kinds = WorldgenApi.kinds();
        Shape known = legacyShape;
        if (known != null && legacyKinds == kinds) {
            return known;
        }
        Shape made = readLegacy();
        legacyShape = made;
        legacyKinds = kinds;
        return made;
    }

    private static Shape readLegacy() {
        BuildingTemplate t = null;
        try {
            List<Vector3i> cells = WorldgenApi.kinds().cells(StationKinds.AIR);
            if (!cells.isEmpty()) {
                int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE, z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;
                for (Vector3i c : cells) {
                    x0 = Math.min(x0, c.x);
                    x1 = Math.max(x1, c.x);
                    y0 = Math.min(y0, c.y);
                    y1 = Math.max(y1, c.y);
                    z0 = Math.min(z0, c.z);
                    z1 = Math.max(z1, c.z);
                }
                t = new BuildingTemplate("Balloon_Landing_zone", x0, x1, y0, y1, z0, z1, new Vector3i(0, 0, 0), BuildingTemplate.Side.SOUTH, List.of(), null);
            }
        } catch (IOException | RuntimeException e) {
            // no template: the ground is left as it is
        }
        return new Shape("Balloon_Landing_zone", t, false, WorldgenApi.kinds().placeMin(StationKinds.AIR), WorldgenApi.kinds().placeMax(StationKinds.AIR),
                WorldgenApi.kinds().airBoardingPoint());
    }

    /** The box {minX, minZ, maxX, maxZ} that the structure and its flight square cover at a site, the same as the planners test. */
    static int[] box(Shape s, int x, int z, Rotation rotation) {
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int[] corner : new int[][] {{s.min()[0], s.min()[2]}, {s.max()[0], s.min()[2]}, {s.min()[0], s.max()[2]}, {s.max()[0], s.max()[2]}}) {
            Vector3i p = rotation.rotateYaw(new Vector3i(corner[0], 0, corner[1]), new Vector3i());
            b[0] = Math.min(b[0], x + p.x);
            b[1] = Math.min(b[1], z + p.z);
            b[2] = Math.max(b[2], x + p.x);
            b[3] = Math.max(b[3], z + p.z);
        }
        return b;
    }

    /** The plot of the structure at a site: the footprint of its template turned and moved, and the anchor (the origin for the player prefab). */
    static VillagePlan.Placed placed(Shape s, int x, int z, Rotation rotation) {
        BuildingTemplate t = s.template();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] c : new int[][] {{t.minX(), t.minZ()}, {t.maxX(), t.minZ()}, {t.minX(), t.maxZ()}, {t.maxX(), t.maxZ()}}) {
            Vector3i p = rotation.rotateYaw(new Vector3i(c[0], 0, c[1]), new Vector3i());
            minX = Math.min(minX, x + p.x);
            maxX = Math.max(maxX, x + p.x);
            minZ = Math.min(minZ, z + p.z);
            maxZ = Math.max(maxZ, z + p.z);
        }
        Vector3i a = rotation.rotateYaw(new Vector3i(t.anchor().x, 0, t.anchor().z), new Vector3i());
        return new VillagePlan.Placed(STATION_TYPE, s.prefab(), x, z, rotation, x + a.x, z + a.z, minX, maxX, minZ, maxZ);
    }

    /** The footprint columns (PathPainter.key) of a plot. */
    static Set<Long> columns(VillagePlan.Placed b) {
        Set<Long> out = new java.util.HashSet<>();
        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                out.add(PathPainter.key(x, z));
            }
        }
        return out;
    }

    /**
     * The levelling of the ground of a station: the plot rules of a village (levelled footprint with its margin and rounded corners,
     * fade band, natural surface block, plants replanted, support rule) with no road and no neighbour. level is the ground level of
     * the plot, null to take the median of the footprint (null result: the ground is too uneven, the site is refused). bounds is
     * the area that is loaded: minX, maxX, minZ, maxZ.
     */
    static PlotGround.Work earthworks(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view, Integer level, int[] bounds) {
        PlotGround.Site site = new PlotGround.Site(columns(b), Set.of(), Set.of(), List.of(b), null, bounds);
        return level == null ? PlotGround.plan(b, t, view, site) : PlotGround.plan(b, t, view, level, site);
    }
}
