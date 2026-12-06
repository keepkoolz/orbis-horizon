package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The rooms of an inn prefab, in the paste frame: one per guest marker, found by filling the head-height plane from the marker until the
 * fill meets a door. Pure.
 */
final class InnRooms {
    /** Height of a room box, floor included. */
    static final int HEIGHT = 4;
    /** Most cells a room may fill at head height: a larger fill has leaked out of the room. */
    static final int MAX_CELLS = 400;

    private static final String GUEST = "Orbis_Village_Npc_Guest";
    private static final String NPC_PREFIX = "Orbis_Village_Npc";
    private static final int[][] STEPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private InnRooms() {
    }

    /**
     * Where the hooks of a sign point for a door reached by moving (dx, dz): at the wall, opposite to the way out. Hooks face +x at rotation
     * 0, then -z, -x and +z for 1, 2 and 3.
     */
    static int signRotationFacing(int dx, int dz) {
        if (dx > 0) {
            return 2;
        }
        if (dx < 0) {
            return 0;
        }
        return dz > 0 ? 1 : 3;
    }

    /**
     * The rooms of a prefab JSON, the anchor removed, in the order of its guest markers. A guest whose fill leaks, is larger than MAX_CELLS
     * or meets no door or more than one door gives no room. Throws on an unreadable prefab.
     */
    static List<InnRoom> of(String prefabJson) {
        BsonDocument doc = BsonDocument.parse(prefabJson);
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        Map<Vector3i, String> blocks = new HashMap<>();
        Map<Vector3i, Boolean> guests = new LinkedHashMap<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
            String name = b.getString("name").getValue();
            if ("Empty".equals(name)) {
                blocks.remove(at);
            } else {
                blocks.put(at, name);
            }
            if (b.containsKey("filler") && b.getNumber("filler").intValue() != 0) {
                continue;
            }
            if (GUEST.equals(name)) {
                guests.put(at, Boolean.TRUE);
            } else {
                guests.remove(at);
            }
        }
        List<InnRoom> rooms = new ArrayList<>();
        for (Vector3i guest : guests.keySet()) {
            InnRoom room = room(guest, blocks);
            if (room != null) {
                rooms.add(room);
            }
        }
        return rooms;
    }

    private static InnRoom room(Vector3i guest, Map<Vector3i, String> blocks) {
        int y = guest.y;
        int head = y + 1;
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        Vector3i door = null;
        int doorDx = 0;
        int doorDz = 0;
        queue.add(new int[] {guest.x, guest.z});
        seen.add(key(guest.x, guest.z));
        int minX = guest.x;
        int maxX = guest.x;
        int minZ = guest.z;
        int maxZ = guest.z;
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            minX = Math.min(minX, c[0]);
            maxX = Math.max(maxX, c[0]);
            minZ = Math.min(minZ, c[1]);
            maxZ = Math.max(maxZ, c[1]);
            if (seen.size() > MAX_CELLS) {
                return null;
            }
            for (int[] s : STEPS) {
                int nx = c[0] + s[0];
                int nz = c[1] + s[1];
                String name = blocks.get(new Vector3i(nx, head, nz));
                if (name != null && HouseDoors.isDoor(name)) {
                    Vector3i at = new Vector3i(nx, y, nz);
                    if (door != null && !door.equals(at)) {
                        return null;
                    }
                    if (door == null) {
                        door = at;
                        doorDx = s[0];
                        doorDz = s[1];
                    }
                    continue;
                }
                if (name != null && !name.startsWith(NPC_PREFIX) || !seen.add(key(nx, nz))) {
                    continue;
                }
                queue.add(new int[] {nx, nz});
            }
        }
        if (door == null) {
            return null;
        }
        return new InnRoom(new Vector3i(minX, y, minZ), new Vector3i(maxX, y + HEIGHT - 1, maxZ),
                List.of(door, new Vector3i(door.x, y + 1, door.z)), new Vector3i(door.x + doorDx, y + 2, door.z + doorDz),
                signRotationFacing(doorDx, doorDz), new Vector3i(guest));
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }
}
