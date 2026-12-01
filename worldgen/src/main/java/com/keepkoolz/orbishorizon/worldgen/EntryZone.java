package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import org.joml.Vector3i;

import java.util.HashSet;
import java.util.Set;

/**
 * The entrance zone of a building: the columns in front of its door that stay at the level of the pad with nothing above. They are the
 * door's front cell (the anchor) and the three columns across it (one on each side of the door), four cells further along the street
 * direction, plus every column of the box the prefab leaves open (the porch, the recess) within that reach of the anchor. The earthworks
 * never raise, lower or plant them, the fade and the relaxation start beyond them and exterior decor is never kept in them. Pure functions.
 */
final class EntryZone {
    /** Cells beyond the anchor, along the street direction, that the zone covers. */
    static final int DEPTH = 4;
    /** Columns on each side of the door's front cell that the zone covers. */
    static final int SIDE = 1;

    private EntryZone() {
    }

    /**
     * The columns (PathPainter.key) of the zone in the paste frame of the prefab. solid is the mask of the template (per column of the box,
     * (z - minZ) * width + (x - minX)), null when every column of the box counts as solid.
     */
    static Set<Long> cells(Vector3i anchor, BuildingTemplate.Side street, boolean[] solid, int minX, int maxX, int minZ, int maxZ) {
        Set<Long> out = new HashSet<>();
        // the axis across the street direction
        int ax = street.dx() != 0 ? 0 : 1;
        int az = street.dx() != 0 ? 1 : 0;
        for (int k = 0; k <= DEPTH; k++) {
            for (int l = -SIDE; l <= SIDE; l++) {
                out.add(PathPainter.key(anchor.x + street.dx() * k + ax * l, anchor.z + street.dz() * k + az * l));
            }
        }
        if (solid != null) {
            int width = maxX - minX + 1;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (!solid[(z - minZ) * width + (x - minX)] && Math.max(Math.abs(x - anchor.x), Math.abs(z - anchor.z)) <= DEPTH) {
                        out.add(PathPainter.key(x, z));
                    }
                }
            }
        }
        return out;
    }

    /** The zone of a template in its own paste frame: the union of the zones of its anchors (several for a central piece). */
    static Set<Long> cells(BuildingTemplate t) {
        if (!t.central()) {
            return cells(t.anchor(), t.street(), t.solid(), t.minX(), t.maxX(), t.minZ(), t.maxZ());
        }
        Set<Long> out = new HashSet<>();
        for (BuildingTemplate.Anchor a : t.anchors()) {
            out.addAll(cells(a.at(), a.side(), t.solid(), t.minX(), t.maxX(), t.minZ(), t.maxZ()));
        }
        return out;
    }

    /** The zone of a placed building: the columns of the template zone once pasted at the origin with the rotation of the building. */
    static Set<Long> world(VillagePlan.Placed b, BuildingTemplate t) {
        Set<Long> out = new HashSet<>();
        Rotation rotation = b.rotation();
        Vector3i at = new Vector3i();
        for (long k : cells(t)) {
            rotation.rotateYaw(new Vector3i((int) (k >> 32), 0, (int) k), at).add(b.originX(), 0, b.originZ());
            out.add(PathPainter.key(at.x, at.z));
        }
        return out;
    }
}
