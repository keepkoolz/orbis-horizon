package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import org.joml.Vector3i;
import java.util.List;
import java.util.Set;

/**
 * Footprint and markers of a village building, read from its prefab. Coordinates are in the paste frame of the
 * prefab: the world cell of a prefab cell is the paste origin plus rotation.rotateYaw(cell).
 *
 * @param anchor the street attachment point: in front of the door that touches it (then it may lie anywhere in the footprint),
 *        else on or one block outside the edge named by street
 * @param street the side of the footprint that faces the road: the direction from the touching door to the anchor, else the nearest edge
 * @param quay the centre of the only landing pad (a 7 x 7 layer centred on a Rock_Basalt), null when there is none or several
 * @param pads the number of landing pads found (only a station cares)
 * @param top the highest block of the prefab that is neither Empty nor a marker (lowest x then z on a tie), null when unknown
 * @param solid per footprint column ((z - minZ) * width + (x - minX)), whether a block that stops a walker (not a marker, not
 *        vegetation that is cleared) stands at the anchor level or one above; null when every column of the box counts as solid
 * @param ground per footprint column (same index as solid), whether the prefab holds a block on its ground layer (one cell under the
 *        anchor) there; null when every column counts as having one (a template that is not read from a prefab)
 * @param decor the groups of exterior decor (see VillageDecor), in the paste frame
 * @param art the origin cells of the paintings and trophies, in the paste frame
 * @param blocks the distinct block ids of the prefab, with their * and state suffix
 * @param chests the origin cells of the chests that hold an inventory (a chest block with block components in the prefab), in the paste
 *        frame, with the block id: the containers a village fills (see ContainerLoot). Crates, barrels and wardrobes are decoration.
 * @param sheltered the cells of wood trim blocks (stairs, planks, half planks, decorative, ornate and beam blocks of a wood) that are not part
 *        of the roof: every floor, every stair below the top floor and every covered trim cell (see {@link VillageSwaps#sheltered}), empty when unknown
 * @param anchors every street attachment point with its outward side, the first one being anchor and street: one for a building, several
 *        on the outer edge of a central piece (the fountain) that paths reach from any side
 * @param paving the round paving of a central piece (see {@link Paving}), computed from the solid columns and the anchors; null for a building
 */
public record BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
        Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top, boolean[] solid,
        List<VillageDecor.Group> decor, List<Art> art, Set<String> blocks, boolean[] ground, List<Art> chests, Set<Vector3i> sheltered,
        List<Anchor> anchors, Paving paving) {

    public BuildingTemplate {
        sheltered = sheltered == null ? Set.of() : sheltered;
        anchors = anchors == null || anchors.isEmpty() ? java.util.Collections.singletonList(new Anchor(anchor, street)) : List.copyOf(anchors);
        if (paving == null && anchors.size() > 1) {
            paving = Paving.of(minX, maxX, minZ, maxZ, solid, anchors);
        }
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top, boolean[] solid,
            List<VillageDecor.Group> decor, List<Art> art, Set<String> blocks, boolean[] ground, List<Art> chests, Set<Vector3i> sheltered,
            List<Anchor> anchors) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, solid, decor, art, blocks, ground, chests, sheltered,
                anchors, null);
    }

    /**
     * The round paving of a central piece, in the paste frame: a disc centred on the box of its solid columns (the basin, the ledge), whose
     * radius holds every solid column with a ring of RING blocks and every anchor. The ground and the levelled area of the piece are round:
     * a ground-layer cell of the prefab outside the disc is not pasted ({@link #pavingSkipped}), the ground there is the plot's.
     */
    public record Paving(double cx, double cz, double r) {
        /** Width of the paving ring kept around the solid columns. */
        public static final double RING = 2.0;

        static Paving of(int minX, int maxX, int minZ, int maxZ, boolean[] solid, List<Anchor> anchors) {
            int width = maxX - minX + 1;
            int sx0 = Integer.MAX_VALUE, sx1 = Integer.MIN_VALUE, sz0 = Integer.MAX_VALUE, sz1 = Integer.MIN_VALUE;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (solid == null || solid[(z - minZ) * width + (x - minX)]) {
                        sx0 = Math.min(sx0, x);
                        sx1 = Math.max(sx1, x);
                        sz0 = Math.min(sz0, z);
                        sz1 = Math.max(sz1, z);
                    }
                }
            }
            double cx = sx0 <= sx1 ? (sx0 + sx1) / 2.0 : (minX + maxX) / 2.0;
            double cz = sz0 <= sz1 ? (sz0 + sz1) / 2.0 : (minZ + maxZ) / 2.0;
            double r = 0;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (solid == null || solid[(z - minZ) * width + (x - minX)]) {
                        r = Math.max(r, Math.hypot(x - cx, z - cz) + RING);
                    }
                }
            }
            for (Anchor a : anchors) {
                r = Math.max(r, Math.hypot(a.at().x - cx, a.at().z - cz) + 0.5);
            }
            return new Paving(cx, cz, r);
        }

        /** Whether the column (paste frame) lies on the paving disc. */
        public boolean contains(int x, int z) {
            return Math.hypot(x - cx, z - cz) <= r + 1e-9;
        }

        /** The centre of the disc in the world once the prefab is pasted at the column of origin (originX, originZ) with the rotation: {x, z}. */
        public double[] world(Rotation rotation, int originX, int originZ) {
            // the rotation turns whole cells: turn the doubled centre, which is a whole cell, and halve it
            Vector3i twice = rotation.rotateYaw(new Vector3i((int) Math.round(2 * cx), 0, (int) Math.round(2 * cz)), new Vector3i());
            return new double[] {originX + twice.x / 2.0, originZ + twice.z / 2.0};
        }
    }

    /**
     * The ground-layer cells (paste frame) of a central piece that lie outside its paving disc: the paste leaves them out, so the square
     * corners of the prefab ground vanish. Empty for a building.
     */
    public Set<Vector3i> pavingSkipped() {
        if (paving == null) {
            return Set.of();
        }
        Set<Vector3i> out = new java.util.HashSet<>();
        int y = anchor.y - 1;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (ground != null && ground[(z - minZ) * (maxX - minX + 1) + (x - minX)] && !paving.contains(x, z)) {
                    out.add(new Vector3i(x, y, z));
                }
            }
        }
        return out;
    }

    /**
     * The world columns of a central piece on its paving disc once pasted at (originX, originZ) with the rotation, null for a building: the
     * pad repair keeps to them, the box columns around belong to the plot ground and to the square.
     */
    public java.util.Set<Long> pavingColumns(Rotation rotation, int originX, int originZ) {
        if (paving == null) {
            return null;
        }
        java.util.Set<Long> out = new java.util.HashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (paving.contains(x, z)) {
                    Vector3i at = rotation.rotateYaw(new Vector3i(x, 0, z), new Vector3i()).add(originX, 0, originZ);
                    out.add(PathPainter.key(at.x, at.z));
                }
            }
        }
        return out;
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top, boolean[] solid,
            List<VillageDecor.Group> decor, List<Art> art, Set<String> blocks, boolean[] ground, List<Art> chests, Set<Vector3i> sheltered) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, solid, decor, art, blocks, ground, chests, sheltered, null);
    }

    /**
     * The same template with every exterior decor group that holds a block of ids pinned (always kept by the variety draw): a group next to
     * the door stays cleared.
     */
    public BuildingTemplate keepingDecor(Set<String> ids) {
        if (ids.isEmpty()) {
            return this;
        }
        List<VillageDecor.Group> groups = new java.util.ArrayList<>();
        for (VillageDecor.Group g : decor) {
            boolean holds = g.ids().stream().anyMatch(ids::contains);
            groups.add(holds && !g.cleared() ? new VillageDecor.Group(g.cells(), true, false, g.ids()) : g);
        }
        return new BuildingTemplate(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, solid, List.copyOf(groups),
                art, blocks, ground, chests, sheltered, anchors, paving);
    }

    /** One street attachment point of the prefab (paste frame) and the side of the footprint it opens to. */
    public record Anchor(Vector3i at, Side side) {
    }

    /** Whether the prefab is a central piece with several anchors (the fountain): paths reach it from any side, it faces no single street. */
    public boolean central() {
        return anchors.size() > 1;
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top, boolean[] solid,
            List<VillageDecor.Group> decor, List<Art> art, Set<String> blocks, boolean[] ground, List<Art> chests) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, solid, decor, art, blocks, ground, chests, Set.of());
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top, boolean[] solid,
            List<VillageDecor.Group> decor, List<Art> art, Set<String> blocks, boolean[] ground) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, solid, decor, art, blocks, ground, List.of());
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top, boolean[] solid,
            List<VillageDecor.Group> decor, List<Art> art, Set<String> blocks) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, solid, decor, art, blocks, null);
    }

    /** Whether the prefab has a ground-layer block in the column (paste frame): true outside the box, and everywhere without a ground mask. */
    public boolean groundAt(int x, int z) {
        if (ground == null || x < minX || x > maxX || z < minZ || z > maxZ) {
            return true;
        }
        return ground[(z - minZ) * (maxX - minX + 1) + (x - minX)];
    }

    /**
     * The world columns (PathPainter.key) of the box that have no ground-layer block once the prefab is pasted at the column of origin
     * (originX, originZ) with the rotation: the ones the paste leaves to the plot under them.
     */
    public java.util.Set<Long> bareColumns(Rotation rotation, int originX, int originZ) {
        java.util.Set<Long> out = new java.util.HashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!groundAt(x, z)) {
                    Vector3i at = rotation.rotateYaw(new Vector3i(x, 0, z), new Vector3i()).add(originX, 0, originZ);
                    out.add(PathPainter.key(at.x, at.z));
                }
            }
        }
        return out;
    }

    /** One painting or trophy: the origin cell of the block and its id. */
    public record Art(Vector3i at, String name) {
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top, boolean[] solid) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, solid, List.of(), List.of(), Set.of());
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, int pads, Vector3i top) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, pads, top, null);
    }

    /** Whether the column holds a walk-blocking block at the anchor level or one above (false outside the box, true everywhere without a mask). */
    public boolean solidAt(int x, int z) {
        if (x < minX || x > maxX || z < minZ || z > maxZ) {
            return false;
        }
        return solid == null || solid[(z - minZ) * (maxX - minX + 1) + (x - minX)];
    }

    /** How far the anchor lies inside the street facade of the box, along the street axis (negative one block outside). */
    public int facadeInset() {
        return switch (street) {
            case EAST -> maxX - anchor.x;
            case WEST -> anchor.x - minX;
            case NORTH -> anchor.z - minZ;
            case SOUTH -> maxZ - anchor.z;
        };
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay, Vector3i top) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, quay == null ? 0 : 1, top);
    }

    public BuildingTemplate(String prefab, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            Vector3i anchor, Side street, List<Vector3i> npcPoints, Vector3i quay) {
        this(prefab, minX, maxX, minY, maxY, minZ, maxZ, anchor, street, npcPoints, quay, null);
    }

    /** A cardinal side of a footprint, in the paste frame (north is -z, east is +x). */
    public enum Side {
        NORTH(0, -1), SOUTH(0, 1), EAST(1, 0), WEST(-1, 0);

        private final int dx;
        private final int dz;

        Side(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
        }

        public int dx() {
            return dx;
        }

        public int dz() {
            return dz;
        }

        /** The side this one becomes once the prefab is pasted with the given rotation. */
        public Side rotated(Rotation r) {
            Vector3i v = r.rotateYaw(new Vector3i(dx, 0, dz), new Vector3i());
            for (Side s : values()) {
                if (s.dx == v.x && s.dz == v.z) {
                    return s;
                }
            }
            return this;
        }
    }
}
