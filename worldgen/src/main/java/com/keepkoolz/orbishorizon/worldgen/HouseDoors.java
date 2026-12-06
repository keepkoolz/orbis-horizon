package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The door cells of a house prefab, in the paste frame. */
final class HouseDoors {
    private static final String DOOR_SUFFIX = "_Door";
    private static final String STATE_MARK = "_State_Definitions_";
    private static final String NPC_PREFIX = "Orbis_Village_Npc";
    /** Most cells the fill from a door may reach: a house interior of the shipped prefabs holds about 430, so this is above a whole house. */
    static final int MAX_CELLS = 2000;
    private static final int[][] STEPS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private HouseDoors() {
    }

    /**
     * True for a door block id: a leading star and the state part are dropped, and what is left ends with "_Door" (a trapdoor does not).
     * Orbis Horizon applies the same rule to the doors it locks.
     */
    static boolean isDoor(String blockName) {
        if (blockName == null) {
            return false;
        }
        String id = blockName.startsWith("*") ? blockName.substring(1) : blockName;
        int state = id.indexOf(STATE_MARK);
        if (state >= 0) {
            id = id.substring(0, state);
        }
        return id.endsWith(DOOR_SUFFIX);
    }

    /**
     * The inside cell of each door cell of {@link #of}, in the same order (null where a door has none), or an empty list when no door has
     * one. The cell is the one a player stands in just inside the door, at the height of the cell of the door.
     * <p>
     * The normal of a door is the horizontal axis along which both neighbours of the door origin, at its height (or, when that gives no
     * axis, at the height of its filler cell), are passable. Each of
     * the two neighbours is the start of a fill over the passable cells (a door counts as a wall): a fill that reaches the bounding box
     * of the prefab or the cap {@link #MAX_CELLS} is outside, a fill that stays enclosed is inside. When exactly one neighbour is
     * inside, it is the inside cell. When both are enclosed, the smaller fill is the inside, and equal fills give none. A door whose
     * normal is unclear, or whose two sides are both outside, has none. The
     * filler cell of a door takes the offset of its origin. Throws on an unreadable prefab.
     */
    static List<Vector3i> insides(String prefabJson) {
        BsonDocument doc = BsonDocument.parse(prefabJson);
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        Map<Vector3i, String> names = new HashMap<>();
        Set<Vector3i> fillers = new HashSet<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
            String name = b.getString("name").getValue();
            if ("Empty".equals(name)) {
                names.remove(at);
                fillers.remove(at);
            } else {
                names.put(at, name);
                if (b.containsKey("filler") && b.getNumber("filler").intValue() != 0) {
                    fillers.add(at);
                } else {
                    fillers.remove(at);
                }
            }
        }
        List<Vector3i> doors = of(prefabJson);
        if (names.isEmpty()) {
            return List.of();
        }
        Vector3i lo = new Vector3i(Integer.MAX_VALUE);
        Vector3i hi = new Vector3i(Integer.MIN_VALUE);
        for (Vector3i at : names.keySet()) {
            lo.min(at);
            hi.max(at);
        }
        Map<Vector3i, Vector3i> offsets = new HashMap<>();
        for (Vector3i d : doors) {
            if (!fillers.contains(d)) {
                offsets.put(d, offset(d, names, lo, hi));
            }
        }
        List<Vector3i> out = new ArrayList<>();
        boolean any = false;
        for (Vector3i d : doors) {
            Vector3i off = fillers.contains(d) ? offsets.get(new Vector3i(d.x, d.y - 1, d.z)) : offsets.get(d);
            Vector3i in = off == null ? null : new Vector3i(d).add(off);
            any |= in != null;
            out.add(in);
        }
        return any ? out : List.of();
    }

    /**
     * The step from a door origin to its inside cell, null when it has none. The normal is looked for at the height of the origin, then
     * at the height of the filler when the origin height gives no axis (a fence or a step against the threshold).
     */
    private static Vector3i offset(Vector3i door, Map<Vector3i, String> names, Vector3i lo, Vector3i hi) {
        for (int up = 0; up <= 1; up++) {
            Vector3i found = null;
            boolean two = false;
            int[] foundAxis = null;
            for (int[] axis : new int[][] {{1, 0}, {0, 1}}) {
                Vector3i a = new Vector3i(door.x + axis[0], door.y + up, door.z + axis[1]);
                Vector3i b = new Vector3i(door.x - axis[0], door.y + up, door.z - axis[1]);
                if (!passable(names.get(a)) || !passable(names.get(b))) {
                    continue;
                }
                if (foundAxis != null) {
                    two = true; // two possible normals: unclear
                    break;
                }
                foundAxis = axis;
                int sizeA = fill(a, names, lo, hi);
                int sizeB = fill(b, names, lo, hi);
                // outside is -1. One side enclosed: that one. Both enclosed: the smaller one, none when equal.
                boolean aIn = sizeA >= 0 && (sizeB < 0 || sizeA < sizeB);
                boolean bIn = sizeB >= 0 && (sizeA < 0 || sizeB < sizeA);
                found = aIn ? new Vector3i(axis[0], 0, axis[1]) : bIn ? new Vector3i(-axis[0], 0, -axis[1]) : null;
            }
            if (two) {
                return null;
            }
            if (foundAxis != null) {
                return found;
            }
        }
        return null;
    }

    /** What a player can walk through in the prefab: no block, a marker of the builder, a point of a villager. */
    private static boolean passable(String name) {
        return name == null || PrefabAnchors.ANCHOR_BLOCK.equals(name) || name.startsWith(NPC_PREFIX);
    }

    /** The number of cells of the fill of the passable cells from the start cell, -1 when it leaves the bounding box or passes the cap. */
    private static int fill(Vector3i start, Map<Vector3i, String> names, Vector3i lo, Vector3i hi) {
        Set<Vector3i> seen = new HashSet<>();
        ArrayDeque<Vector3i> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            Vector3i c = queue.poll();
            if (c.x < lo.x || c.x > hi.x || c.y < lo.y || c.y > hi.y || c.z < lo.z || c.z > hi.z || seen.size() > MAX_CELLS) {
                return -1;
            }
            for (int[] s : STEPS) {
                Vector3i n = new Vector3i(c.x + s[0], c.y + s[1], c.z + s[2]);
                if (passable(names.get(n)) && seen.add(n)) {
                    queue.add(n);
                }
            }
        }
        return seen.size();
    }

    /**
     * The cells of the doors of a prefab JSON (origin and filler cells), the prefab anchor removed as SaleSign.find does, in the order of the
     * prefab. A cell later replaced by another block does not count. Throws on an unreadable prefab.
     */
    static List<Vector3i> of(String prefabJson) {
        BsonDocument doc = BsonDocument.parse(prefabJson);
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        Set<Vector3i> doors = new LinkedHashSet<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
            if (isDoor(b.getString("name").getValue())) {
                doors.add(at);
            } else {
                doors.remove(at);
            }
        }
        return new ArrayList<>(doors);
    }
}
