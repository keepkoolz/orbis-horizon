package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Reads the footprint and the technical markers of a building prefab. */
public final class PrefabAnchors {
    public static final String ANCHOR_BLOCK = "Orbis_Village_Anchor";
    public static final String NPC_BLOCK = "Orbis_Village_Npc_Spawn_Point";
    /** The role markers: block id to the role of the NPC that stands there. */
    public static final java.util.Map<String, String> RESIDENT_BLOCKS = java.util.Map.of(
            "Orbis_Village_Npc_Barkeeper", "Village_Barkeeper",
            "Orbis_Village_Npc_Waiter", "Village_Waiter",
            "Orbis_Village_Npc_Pilot", "Village_Pilot",
            "Orbis_Village_Npc_Shopkeeper", "Village_Shopkeeper",
            "Orbis_Village_Npc_Baker", "Village_Baker",
            "Orbis_Village_Npc_Guest", "Village_Guest",
            "Orbis_Village_Npc_Trapper", "Village_Trapper",
            "Orbis_Village_Npc_Farmer", "Village_Farmer",
            "Orbis_Village_Npc_Witch", "Village_Witch");
    /** Block at the centre of the landing pad of a station: the quay, as for the station of a player. */
    public static final String QUAY_BLOCK = "Rock_Basalt";
    /** Id prefixes of the paintings and trophies that a village swaps (see VillageSwaps). */
    static final String PAINTING_PREFIX = "Orbis_Tavern_Painting_";
    static final String TROPHY_PREFIX = "Orbis_Trophy_";
    /** Half side of the landing pad: 7 x 7 cells. */
    private static final int PAD_RADIUS = 3;
    /** Deepest an anchor of a central piece (several anchors) may lie inside the edge of the footprint it opens to. */
    static final int CENTRAL_INSET = 2;

    private PrefabAnchors() {
    }

    /** Whether the block is a technical marker of a prefab: the anchor, the generic NPC point or a role marker. */
    public static boolean isMarker(String name) {
        return name != null && (name.equals(ANCHOR_BLOCK) || name.equals(NPC_BLOCK) || RESIDENT_BLOCKS.containsKey(name));
    }

    /** Either a template or the reason the prefab cannot be used. */
    public record Result(BuildingTemplate template, String error) {
    }

    private static Result fail(String prefab, String why) {
        return new Result(null, "Village prefab " + prefab + ": " + why);
    }

    /**
     * Whether a block stops a walker standing at its height: every block except the village markers, the vegetation and
     * debris that the construction clears (BuiltBlocks.removable) and Empty. Read from the name, not from the game's collision.
     */
    static boolean blocksWalking(String name) {
        return name != null && !name.equals("Empty") && !isMarker(name)
                && !com.keepkoolz.orbishorizon.api.BuiltBlocks.removable(name);
    }

    /**
     * Whether a 4-neighbour walk over the columns that do not block, from the anchor column, leaves the footprint box. The anchor
     * column itself is the start whatever it holds.
     */
    private static boolean opensOutside(boolean[] solid, Vector3i anchor, int minX, int maxX, int minZ, int maxZ) {
        int width = maxX - minX + 1;
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        queue.add(new int[] {anchor.x, anchor.z});
        seen.add(((long) anchor.x << 32) ^ (anchor.z & 0xFFFFFFFFL));
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            if (c[0] < minX || c[0] > maxX || c[1] < minZ || c[1] > maxZ) {
                return true;
            }
            for (BuildingTemplate.Side d : BuildingTemplate.Side.values()) {
                int nx = c[0] + d.dx(), nz = c[1] + d.dz();
                boolean inside = nx >= minX && nx <= maxX && nz >= minZ && nz <= maxZ;
                if (inside && solid[(nz - minZ) * width + (nx - minX)]) {
                    continue;
                }
                if (seen.add(((long) nx << 32) ^ (nz & 0xFFFFFFFFL))) {
                    queue.add(new int[] {nx, nz});
                }
            }
        }
        return false;
    }

    /** Whether the block is a door: its name has "Door" and is not a trapdoor. Fence gates are not doors. */
    static boolean isDoor(String name) {
        return name != null && name.contains("Door") && !name.contains("Trapdoor");
    }

    /**
     * The directions from each door that touches the anchor (4 neighbours, at the anchor height and one above) to the anchor.
     * Empty when no door touches it, several entries when the doors disagree.
     */
    private static java.util.Set<BuildingTemplate.Side> doorSides(java.util.Map<Vector3i, String> cells, Vector3i anchor) {
        java.util.Set<BuildingTemplate.Side> found = java.util.EnumSet.noneOf(BuildingTemplate.Side.class);
        for (BuildingTemplate.Side s : BuildingTemplate.Side.values()) {
            for (int dy = 0; dy <= 1; dy++) {
                // A door on the opposite side of the anchor to s faces the anchor towards s.
                if (isDoor(cells.get(new Vector3i(anchor.x - s.dx(), anchor.y + dy, anchor.z - s.dz())))) {
                    found.add(s);
                }
            }
        }
        return found;
    }

    /**
     * Quay cells of a prefab (frame without the anchor, blocks that are not Empty by position): the cells of a QUAY_BLOCK whose 7 x 7
     * layer at the same height, centred on it, is made only of blocks that are not Empty and holds no village marker.
     */
    static List<Vector3i> findQuays(java.util.Map<Vector3i, String> cells) {
        List<Vector3i> out = new ArrayList<>();
        for (java.util.Map.Entry<Vector3i, String> e : cells.entrySet()) {
            if (!e.getValue().equals(QUAY_BLOCK)) {
                continue;
            }
            Vector3i c = e.getKey();
            boolean pad = true;
            for (int dx = -PAD_RADIUS; dx <= PAD_RADIUS && pad; dx++) {
                for (int dz = -PAD_RADIUS; dz <= PAD_RADIUS && pad; dz++) {
                    String n = cells.get(new Vector3i(c.x + dx, c.y, c.z + dz));
                    pad = n != null && !isMarker(n);
                }
            }
            if (pad) {
                out.add(c);
            }
        }
        return out;
    }

    /** Quay cells of a prefab JSON, in the paste frame (see findQuays). Throws on an unreadable prefab. */
    public static List<Vector3i> quaysOf(String json) {
        BsonDocument doc = BsonDocument.parse(json);
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        java.util.Map<Vector3i, String> cells = new java.util.HashMap<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            String name = b.getString("name").getValue();
            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
            if (name.equals("Empty")) {
                cells.remove(at);
            } else {
                cells.put(at, name);
            }
        }
        return findQuays(cells);
    }

    /**
     * Per footprint column ((z - minZ) * width + (x - minX)), whether a block that stops a walker or a liquid (the water of a basin) stands
     * at the anchor height or one above.
     */
    private static boolean[] solidMask(java.util.Map<Vector3i, String> cells, java.util.Set<Vector3i> liquid, int anchorY,
                                       int minX, int maxX, int minZ, int maxZ) {
        int width = maxX - minX + 1;
        boolean[] solid = new boolean[width * (maxZ - minZ + 1)];
        for (java.util.Map.Entry<Vector3i, String> e : cells.entrySet()) {
            Vector3i c = e.getKey();
            if (blocksWalking(e.getValue()) && (c.y == anchorY || c.y == anchorY + 1)
                    && c.x >= minX && c.x <= maxX && c.z >= minZ && c.z <= maxZ) {
                solid[(c.z - minZ) * width + (c.x - minX)] = true;
            }
        }
        for (Vector3i c : liquid) {
            if ((c.y == anchorY || c.y == anchorY + 1) && c.x >= minX && c.x <= maxX && c.z >= minZ && c.z <= maxZ) {
                solid[(c.z - minZ) * width + (c.x - minX)] = true;
            }
        }
        return solid;
    }

    /**
     * A central piece (several anchors, the fountain): every anchor at the same height, on its own column open to walk, at most
     * CENTRAL_INSET blocks inside the nearest edge of the footprint or one block outside it (that edge is its side, a tie refuses the
     * prefab), with a walkable route out of the footprint. No door rule. The first anchor of the template is the first by side
     * (north, south, east, west), then by x and z.
     */
    private static Result central(String prefab, java.util.Map<Vector3i, String> cells, java.util.Map<Vector3i, Integer> fillers,
                                  java.util.Set<Vector3i> withComponents, java.util.Set<Vector3i> liquid, List<Vector3i> found, List<Vector3i> npcs,
                                  Vector3i quay, int pads, Vector3i top, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        int y = found.get(0).y;
        for (Vector3i a : found) {
            if (a.y != y) {
                return fail(prefab, "the anchors of a central piece are not at the same height");
            }
        }
        boolean[] solid = solidMask(cells, liquid, y, minX, maxX, minZ, maxZ);
        int width = maxX - minX + 1;
        BuildingTemplate.Side[] sides = {BuildingTemplate.Side.NORTH, BuildingTemplate.Side.SOUTH, BuildingTemplate.Side.EAST, BuildingTemplate.Side.WEST};
        List<BuildingTemplate.Anchor> anchors = new ArrayList<>();
        for (Vector3i a : found) {
            boolean inside = a.x >= minX && a.x <= maxX && a.z >= minZ && a.z <= maxZ;
            if (inside && solid[(a.z - minZ) * width + (a.x - minX)]) {
                return fail(prefab, "the anchor at " + a.x + " " + a.y + " " + a.z + " stands on a blocked column");
            }
            // distance of the anchor outside each edge: 0 on the edge, 1 one block out, negative inside
            int[] out = {minZ - a.z, a.z - maxZ, a.x - maxX, minX - a.x};
            int best = -1;
            boolean tie = false;
            for (int i = 0; i < out.length; i++) {
                if (out[i] < -CENTRAL_INSET || out[i] > 1) {
                    continue;
                }
                if (best < 0 || out[i] > out[best]) {
                    best = i;
                    tie = false;
                } else if (out[i] == out[best]) {
                    tie = true;
                }
            }
            if (best < 0) {
                return fail(prefab, "the anchor at " + a.x + " " + a.y + " " + a.z + " is not on the outer edge of the footprint");
            }
            if (tie) {
                return fail(prefab, "the anchor at " + a.x + " " + a.y + " " + a.z + " is equally close to two edges");
            }
            if (!opensOutside(solid, a, minX, maxX, minZ, maxZ)) {
                return fail(prefab, "no walkable route leads from the anchor at " + a.x + " " + a.y + " " + a.z + " out of the footprint");
            }
            anchors.add(new BuildingTemplate.Anchor(new Vector3i(a), sides[best]));
        }
        anchors.sort(java.util.Comparator.<BuildingTemplate.Anchor>comparingInt(a -> a.side().ordinal())
                .thenComparingInt(a -> a.at().x).thenComparingInt(a -> a.at().z));
        return build(prefab, cells, fillers, withComponents, liquid, solid, anchors, npcs, quay, pads, top, minX, maxX, minY, maxY, minZ, maxZ);
    }

    /** The template of a parsed prefab, its anchors checked. */
    private static Result build(String prefab, java.util.Map<Vector3i, String> cells, java.util.Map<Vector3i, Integer> fillers,
                                java.util.Set<Vector3i> withComponents, java.util.Set<Vector3i> liquid, boolean[] solid, List<BuildingTemplate.Anchor> anchors, List<Vector3i> npcs,
                                Vector3i quay, int pads, Vector3i top, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        Vector3i anchor = anchors.get(0).at();
        BuildingTemplate.Side street = anchors.get(0).side();
        int width = maxX - minX + 1;
        boolean[] ground = new boolean[width * (maxZ - minZ + 1)];
        for (java.util.Map.Entry<Vector3i, String> e : cells.entrySet()) {
            Vector3i c = e.getKey();
            if (c.y == anchor.y - 1 && !isMarker(e.getValue())
                    && c.x >= minX && c.x <= maxX && c.z >= minZ && c.z <= maxZ) {
                ground[(c.z - minZ) * width + (c.x - minX)] = true;
            }
        }
        // The mouth of a water shaft (no block on the ground layer, liquid right under it, the well) is open on purpose: the paste carves it,
        // so it is not a bare column that the pad would cover.
        for (Vector3i c : liquid) {
            if (c.y == anchor.y - 2 && c.x >= minX && c.x <= maxX && c.z >= minZ && c.z <= maxZ) {
                ground[(c.z - minZ) * width + (c.x - minX)] = true;
            }
        }
        // Ground layer: 0 when nothing of the footprint lies below the anchor, else the lowest layer.
        int groundY = minY < anchor.y ? minY : 0;
        List<VillageDecor.Cell> decorCells = new ArrayList<>();
        List<BuildingTemplate.Art> art = new ArrayList<>();
        for (java.util.Map.Entry<Vector3i, String> e : cells.entrySet()) {
            if (isMarker(e.getValue())) {
                continue;
            }
            decorCells.add(new VillageDecor.Cell(e.getKey(), e.getValue(), fillers.get(e.getKey())));
            if (fillers.get(e.getKey()) == 0 && (e.getValue().startsWith(PAINTING_PREFIX) || e.getValue().startsWith(TROPHY_PREFIX))) {
                art.add(new BuildingTemplate.Art(new Vector3i(e.getKey()), e.getValue()));
            }
        }
        art.sort(java.util.Comparator.<BuildingTemplate.Art>comparingInt(a -> a.at().y).thenComparingInt(a -> a.at().z).thenComparingInt(a -> a.at().x));
        java.util.Set<Long> entry = new java.util.HashSet<>();
        for (BuildingTemplate.Anchor a : anchors) {
            entry.addAll(EntryZone.cells(a.at(), a.side(), solid, minX, maxX, minZ, maxZ));
        }
        List<VillageDecor.Group> decor = VillageDecor.exteriorGroups(decorCells, new ArrayList<>(npcs), anchor, entry);
        List<BuildingTemplate.Art> chests = new ArrayList<>();
        for (java.util.Map.Entry<Vector3i, String> e : cells.entrySet()) {
            if (fillers.get(e.getKey()) == 0 && withComponents.contains(e.getKey()) && ContainerLoot.isChest(e.getValue())) {
                chests.add(new BuildingTemplate.Art(new Vector3i(e.getKey()), e.getValue()));
            }
        }
        chests.sort(java.util.Comparator.<BuildingTemplate.Art>comparingInt(a -> a.at().y).thenComparingInt(a -> a.at().z).thenComparingInt(a -> a.at().x));
        return new Result(new BuildingTemplate(prefab, minX, maxX, groundY, maxY, minZ, maxZ, anchor, street,
                List.copyOf(npcs), quay, pads, top, solid, decor, List.copyOf(art), Set.copyOf(new java.util.HashSet<>(cells.values())), ground,
                List.copyOf(chests), VillageSwaps.sheltered(cells), anchors.size() > 1 ? anchors : null), null);
    }

    /**
     * Parses a prefab JSON. Block coordinates have the prefab anchor (anchorX/Y/Z) removed, as the game does when
     * it loads a prefab, so they match the paste frame. Empty blocks and markers do not count in the footprint, the columns of the fluid cells (air the paste writes) do.
     */
    public static Result parse(String prefab, String json) {
        try {
            BsonDocument doc = BsonDocument.parse(json);
            int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
            int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
            int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
            BsonArray blocks = doc.getArray("blocks");
            int minX = Integer.MAX_VALUE;
            int minY = Integer.MAX_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxY = Integer.MIN_VALUE;
            int maxZ = Integer.MIN_VALUE;
            List<Vector3i> anchors = new ArrayList<>();
            List<Vector3i> npcs = new ArrayList<>();
            java.util.Map<Vector3i, String> cells = new java.util.HashMap<>();
            java.util.Map<Vector3i, Integer> fillers = new java.util.HashMap<>();
            java.util.Set<Vector3i> withComponents = new java.util.HashSet<>();
            Vector3i top = null;
            for (BsonValue v : blocks) {
                BsonDocument b = v.asDocument();
                String name = b.getString("name").getValue();
                int x = b.getNumber("x").intValue() - ax;
                int y = b.getNumber("y").intValue() - ay;
                int z = b.getNumber("z").intValue() - az;
                if (name.equals("Empty")) {
                    cells.remove(new Vector3i(x, y, z));
                    fillers.remove(new Vector3i(x, y, z));
                    withComponents.remove(new Vector3i(x, y, z));
                } else {
                    if (b.containsKey("components") && b.get("components").toString().contains("ItemContainerBlock")) {
                        withComponents.add(new Vector3i(x, y, z));
                    } else {
                        withComponents.remove(new Vector3i(x, y, z));
                    }
                    cells.put(new Vector3i(x, y, z), name);
                    fillers.put(new Vector3i(x, y, z), b.containsKey("filler") ? b.getNumber("filler").intValue() : 0);
                }
                if (name.equals(ANCHOR_BLOCK)) {
                    anchors.add(new Vector3i(x, y, z));
                } else if (name.equals(NPC_BLOCK)) {
                    npcs.add(new Vector3i(x, y, z));
                } else if (!name.equals("Empty") && !RESIDENT_BLOCKS.containsKey(name)) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                    if (top == null || y > top.y || (y == top.y && (x < top.x || (x == top.x && z < top.z)))) {
                        top = new Vector3i(x, y, z);
                    }
                }
            }
            // The paste also writes the cells that carry only a fluid (the prefab editor stores the air of its selection as Empty fluid, and the
            // game writes the block of such a cell as air): their columns are part of the footprint, or the paste would clear the ground of a
            // column the plot does not level (a one-block trench along a wall).
            java.util.Set<Vector3i> liquid = new java.util.HashSet<>();
            if (minX != Integer.MAX_VALUE && doc.containsKey("fluids")) {
                for (BsonValue v : doc.getArray("fluids")) {
                    BsonDocument f = v.asDocument();
                    int x = f.getNumber("x").intValue() - ax;
                    int z = f.getNumber("z").intValue() - az;
                    if (f.containsKey("name") && !f.getString("name").getValue().equals("Empty")) {
                        liquid.add(new Vector3i(x, f.getNumber("y").intValue() - ay, z));
                    }
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                }
            }
            if (anchors.isEmpty()) {
                return fail(prefab, "expected one " + ANCHOR_BLOCK + " (several for a central piece), found none");
            }
            List<Vector3i> quays = findQuays(cells);
            // Only a station needs exactly one pad (VillageAssets): for any other building a Rock_Basalt is an ordinary block.
            Vector3i quay = quays.size() == 1 ? quays.get(0) : null;
            if (minX == Integer.MAX_VALUE) {
                return fail(prefab, "no solid block");
            }
            if (anchors.size() > 1) {
                return central(prefab, cells, fillers, withComponents, liquid, anchors, npcs, quay, quays.size(), top,
                        minX, maxX, minY, maxY, minZ, maxZ);
            }
            Vector3i anchor = anchors.get(0);
            java.util.Set<BuildingTemplate.Side> doors = doorSides(cells, anchor);
            if (doors.size() > 1) {
                return fail(prefab, "the doors that touch the anchor do not agree on one direction");
            }
            BuildingTemplate.Side street = doors.isEmpty() ? null : doors.iterator().next();
            if (street == null) {
                // Without a door: distance of the anchor outside each edge: 0 on the edge, 1 one block out, negative inside.
                int[] out = {minZ - anchor.z, anchor.z - maxZ, anchor.x - maxX, minX - anchor.x};
                BuildingTemplate.Side[] sides = {BuildingTemplate.Side.NORTH, BuildingTemplate.Side.SOUTH,
                        BuildingTemplate.Side.EAST, BuildingTemplate.Side.WEST};
                int best = -1;
                boolean tie = false;
                for (int i = 0; i < out.length; i++) {
                    if (out[i] < 0 || out[i] > 1) {
                        continue;
                    }
                    if (best < 0 || out[i] < out[best]) {
                        best = i;
                        tie = false;
                    } else if (out[i] == out[best]) {
                        tie = true;
                    }
                }
                if (best < 0) {
                    return fail(prefab, "no door touches the anchor and it is not on an edge of the footprint, nor one block outside it");
                }
                if (tie) {
                    return fail(prefab, "the anchor is equally close to two edges");
                }
                street = sides[best];
            }
            boolean[] solid = solidMask(cells, liquid, anchor.y, minX, maxX, minZ, maxZ);
            if (!opensOutside(solid, anchor, minX, maxX, minZ, maxZ)) {
                return fail(prefab, "no walkable route leads from the anchor out of the footprint (blocks at the anchor height or one above)");
            }
            return build(prefab, cells, fillers, withComponents, liquid, solid, List.of(new BuildingTemplate.Anchor(anchor, street)), npcs, quay, quays.size(),
                    top, minX, maxX, minY, maxY, minZ, maxZ);
        } catch (Exception e) {
            return fail(prefab, "unreadable (" + e.getMessage() + ")");
        }
    }
}
