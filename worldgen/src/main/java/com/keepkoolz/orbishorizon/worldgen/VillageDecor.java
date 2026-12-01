package com.keepkoolz.orbishorizon.worldgen;

import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The exterior decoration of a building prefab, found from its blocks alone. A decor block is a furniture, a decoration, a
 * container or a food item that does not belong to the walls (no window, door, hatch, gate, ladder or bars) and is not a
 * painting. Decor without a roof above it inside the prefab is exterior, and the exterior decor that touches (26 neighbours)
 * forms a group that is kept or dropped as a whole. A multi-cell block (a bed, a bench) is one unit, exterior only when every
 * one of its cells is, so a unit under an overhang is never cut in half.
 */
final class VillageDecor {
    /** Block id prefixes of decor. A leading * (block state) is ignored. */
    static final List<String> PREFIXES = List.of("Furniture_", "Deco_", "Container_", "Food_", "Ingredient_", "Tool_",
            "Winter_Holiday_", "Halloween_", "Orbis_Tavern_");
    /** Parts of a block id that make it part of the walls, a floor or a wall hanging instead of decor. */
    static final List<String> NOT_DECOR = List.of("Window", "Door", "Trapdoor", "Gate", "Ladder", "Bars", "Painting", "Chimney", "Map");
    /** Distance, in blocks, from an NPC point inside which a group is never dropped. */
    static final int PIN_RADIUS = 1;
    /** Distance, in blocks, from the door's front cell (the anchor) inside which a group is always dropped: nothing stands where the door swings. */
    static final int DOOR_RADIUS = 1;

    private static final int BITS = 5;
    private static final int MASK = (1 << BITS) - 1;

    private VillageDecor() {
    }

    /** One block of a prefab, with its filler value (0 for the origin cell of a block). */
    record Cell(Vector3i at, String name, int filler) {
    }

    /**
     * A group of connected exterior decor cells (every cell of every unit, fillers included). A pinned group is always kept, a cleared
     * group (next to the door's front cell) is always dropped, and wins over a pin. ids are the block ids of its cells (the catalog pins a
     * group that holds one of the ids a type always keeps, see BuildingTemplate.keepingDecor).
     */
    record Group(List<Vector3i> cells, boolean pinned, boolean cleared, java.util.Set<String> ids) {
        Group(List<Vector3i> cells, boolean pinned, boolean cleared) {
            this(cells, pinned, cleared, java.util.Set.of());
        }
    }

    /** True for a decor block id. */
    static boolean isDecor(String name) {
        if (name == null) {
            return false;
        }
        String n = name.startsWith("*") ? name.substring(1) : name;
        boolean prefixed = false;
        for (String p : PREFIXES) {
            if (n.startsWith(p)) {
                prefixed = true;
                break;
            }
        }
        if (!prefixed) {
            return false;
        }
        for (String part : NOT_DECOR) {
            if (n.contains(part)) {
                return false;
            }
        }
        return true;
    }

    /** The offset of a filler cell from the origin cell of its block: x in bits 0 to 4, z in 5 to 9, y in 10 to 14, each a signed 5 bit number. */
    static Vector3i fillerOffset(int filler) {
        return new Vector3i(signed(filler & MASK), signed((filler >> (2 * BITS)) & MASK), signed((filler >> BITS) & MASK));
    }

    private static int signed(int v) {
        return v >= (1 << (BITS - 1)) ? v - (1 << BITS) : v;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /**
     * The groups of exterior decor of a prefab, ordered by their lowest cell (y, then z, then x). cells holds the non-Empty blocks;
     * markers are the cells of the NPC markers, which pin the groups around them, and anchor the door's front cell (null when unknown),
     * which clears the groups around it.
     */
    static List<Group> exteriorGroups(List<Cell> cells, List<Vector3i> markers, Vector3i anchor) {
        return exteriorGroups(cells, markers, anchor, java.util.Set.of());
    }

    /**
     * The same with the entrance zone of the building (see {@link EntryZone}, columns in the frame of the prefab): an exterior group with a
     * cell in one of its columns is cleared like one next to the door.
     */
    static List<Group> exteriorGroups(List<Cell> cells, List<Vector3i> markers, Vector3i anchor, java.util.Set<Long> entry) {
        // The highest block that is not decor and stops a walker, per column: what a roof above is made of.
        Map<Long, Integer> cover = new HashMap<>();
        for (Cell c : cells) {
            if (!isDecor(c.name()) && PrefabAnchors.blocksWalking(c.name())) {
                cover.merge(column(c.at().x, c.at().z), c.at().y, Math::max);
            }
        }
        // Units: the cells of a decor block, by the origin cell they hang from.
        Map<Long, List<Cell>> units = new HashMap<>();
        for (Cell c : cells) {
            if (!isDecor(c.name())) {
                continue;
            }
            Vector3i o = new Vector3i(c.at());
            if (c.filler() != 0) {
                o.sub(fillerOffset(c.filler()));
            }
            units.computeIfAbsent(key(o.x, o.y, o.z), k -> new ArrayList<>()).add(c);
        }
        List<List<Cell>> exterior = new ArrayList<>();
        // a unit under a porch roof next to the door is not exterior, but it blocks the door as much: it is a cleared group of its own
        List<Group> porch = new ArrayList<>();
        for (List<Cell> unit : units.values()) {
            boolean open = true;
            for (Cell c : unit) {
                Integer top = cover.get(column(c.at().x, c.at().z));
                if (top != null && top > c.at().y) {
                    open = false;
                    break;
                }
            }
            if (open) {
                exterior.add(unit);
            } else if (anchor != null && unit.stream().anyMatch(c -> nearDoor(c.at(), anchor))) {
                List<Vector3i> cellsOf = new ArrayList<>();
                for (Cell c : unit) {
                    cellsOf.add(new Vector3i(c.at()));
                }
                porch.add(new Group(List.copyOf(cellsOf), false, true));
            }
        }
        // Union of units whose cells touch.
        Map<Long, Integer> unitOf = new HashMap<>();
        for (int i = 0; i < exterior.size(); i++) {
            for (Cell c : exterior.get(i)) {
                unitOf.put(key(c.at().x, c.at().y, c.at().z), i);
            }
        }
        int[] parent = new int[exterior.size()];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < exterior.size(); i++) {
            for (Cell c : exterior.get(i)) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            Integer j = unitOf.get(key(c.at().x + dx, c.at().y + dy, c.at().z + dz));
                            if (j != null) {
                                parent[find(parent, j)] = find(parent, i);
                            }
                        }
                    }
                }
            }
        }
        Map<Integer, List<Vector3i>> byRoot = new HashMap<>();
        Map<Integer, java.util.Set<String>> idsByRoot = new HashMap<>();
        for (int i = 0; i < exterior.size(); i++) {
            int root = find(parent, i);
            List<Vector3i> list = byRoot.computeIfAbsent(root, k -> new ArrayList<>());
            for (Cell c : exterior.get(i)) {
                list.add(new Vector3i(c.at()));
                idsByRoot.computeIfAbsent(root, k -> new java.util.TreeSet<>()).add(c.name());
            }
        }
        Comparator<Vector3i> order = Comparator.<Vector3i>comparingInt(v -> v.y).thenComparingInt(v -> v.z).thenComparingInt(v -> v.x);
        List<Group> out = new ArrayList<>();
        for (Map.Entry<Integer, List<Vector3i>> entry0 : byRoot.entrySet()) {
            List<Vector3i> list = entry0.getValue();
            list.sort(order);
            boolean pinned = false;
            for (Vector3i v : list) {
                for (Vector3i m : markers) {
                    if (Math.abs(v.x - m.x) <= PIN_RADIUS && Math.abs(v.y - m.y) <= PIN_RADIUS && Math.abs(v.z - m.z) <= PIN_RADIUS) {
                        pinned = true;
                    }
                }
            }
            boolean cleared = false;
            for (Vector3i v : list) {
                if (anchor != null && nearDoor(v, anchor) || entry.contains(PathPainter.key(v.x, v.z))) {
                    cleared = true;
                }
            }
            out.add(new Group(List.copyOf(list), pinned && !cleared, cleared, java.util.Set.copyOf(idsByRoot.get(entry0.getKey()))));
        }
        for (Group g : porch) {
            List<Vector3i> sorted = new ArrayList<>(g.cells());
            sorted.sort(order);
            out.add(new Group(List.copyOf(sorted), false, true));
        }
        out.sort((a, b) -> order.compare(a.cells().get(0), b.cells().get(0)));
        return List.copyOf(out);
    }

    private static boolean nearDoor(Vector3i v, Vector3i anchor) {
        return Math.abs(v.x - anchor.x) <= DOOR_RADIUS && Math.abs(v.y - anchor.y) <= 1 && Math.abs(v.z - anchor.z) <= DOOR_RADIUS;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    /** Pure draw of the groups to keep: a group is kept with probability keep, from the village seed, the building and the group index. */
    static boolean keeps(long seed, int building, int group, int attempt, double keep) {
        long h = VillageVariety.mix(seed, building, group, 0xDEC0DEL + attempt);
        return ((h >>> 11) * (1.0 / (1L << 53))) < keep;
    }
}
