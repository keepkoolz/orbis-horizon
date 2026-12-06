package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.BuildingVariation;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * The cells of one paste, as the mod writes them itself. The game's paste reads each cell of the prefab (block, rotation composed with
 * the paste rotation, filler, support value, fluid, block components) and writes it with BlockOperations.setBlock and FORCE. Here the
 * same cells are read once, the wood and stone of the place and the variation of the building are folded into them, and the result
 * is put in the order of writing: so a slice of it can be written per tick, each cell once. Pure: the world is not touched.
 */
final class PastePlan {
    /** Block id of the empty block. */
    static final int EMPTY_ID = 0;

    /**
     * A prefab cell as the game's paste receives it, relative to the paste origin with the rotation applied. filler is non zero for the
     * other cells of a multi-cell block (the game does not write a block there, its origin cell does). holder is the block components
     * or null.
     */
    record Raw(int x, int y, int z, int block, int rotation, int filler, int support, int fluid, int level, Object holder) {
    }

    /** The block types, by id and by name. */
    interface Blocks {
        /** Id of a block name, negative when there is no such block. */
        int id(String name);

        /** Name (id) of a block. */
        String name(int id);

        /** True for a block that needs a support (torch, sign, door): written after the blocks that hold them. */
        boolean attached(int id);

        /**
         * Block id of the per-player loot chest of another mod that replaces a chest given a drop list, negative to keep the chest.
         * The holder is the prefab block components of the chest.
         */
        default int lootChest(int chest, Object holder) {
            return -1;
        }
    }

    /**
     * One write. block is the block id of the cell. writes is false for the filler cell of a multi-cell block, which only gets its
     * fluid and components (the block and its fillers come with the origin cell: BlockOperations writes them).
     * lootOf is the block id of the chest that a loot chest replaces, -1 otherwise. On a converted origin cell, block is the loot chest,
     * holder the prefab components and droplist the list. On a freed cell of a converted multi-cell chest, block is EMPTY_ID, writes is
     * true, holder and droplist are null and lootOf is the chest id.
     */
    record Entry(int x, int y, int z, int block, int rotation, int support, int fluid, int level, Object holder, boolean writes, String droplist, int lootOf) {
        Entry(int x, int y, int z, int block, int rotation, int support, int fluid, int level, Object holder, boolean writes) {
            this(x, y, z, block, rotation, support, fluid, level, holder, writes, null, -1);
        }

        Entry(int x, int y, int z, int block, int rotation, int support, int fluid, int level, Object holder, boolean writes, String droplist) {
            this(x, y, z, block, rotation, support, fluid, level, holder, writes, droplist, -1);
        }

        /** True when the entry writes a block. */
        boolean writesBlock() {
            return writes;
        }
    }

    private PastePlan() {
    }

    /**
     * The entries of a paste in the order they are written.
     *
     * @param raw the cells of the prefab, in the order of the game's iteration
     * @param look the block name a name becomes with the wood and the stone of the place (null: unchanged)
     * @param variation the swaps, replaced cells, emptied cells and kept cells of the building (cells in the prefab frame, before the rotation):
     *        a kept cell gets the wood and stone of the place but not the swap
     * @param rotation the paste rotation, to turn the cells of the variation
     * @param last a cell of the prefab frame that is written after all the others, null for none
     */
    static List<Entry> plan(List<Raw> raw, Blocks blocks, UnaryOperator<String> look, BuildingVariation variation, Rotation rotation, Vector3i last) {
        BuildingVariation v = variation == null ? BuildingVariation.NONE : variation;
        // look then swap, once per distinct block id; the kept cells (turned like the raw cells) get the look only
        Map<Integer, Integer> renamed = new HashMap<>();
        Map<Integer, Integer> lookOnly = new HashMap<>();
        java.util.Set<Long> kept = new java.util.HashSet<>();
        for (Vector3i k : v.kept()) {
            Vector3i p = rotation.rotateYaw(new Vector3i(k), new Vector3i());
            kept.add(key(p.x, p.y, p.z));
        }
        List<Entry> entries = new ArrayList<>(raw.size());
        Map<Long, Integer> byCell = new HashMap<>();
        Map<Long, Integer> fillers = new HashMap<>();
        for (Raw r : raw) {
            if (r.filler() != 0) {
                fillers.put(key(r.x(), r.y(), r.z()), r.filler());
                // the filler cell of a multi-cell block: its block comes with the origin cell, it only gets its fluid and components
                entries.add(new Entry(r.x(), r.y(), r.z(), r.block(), r.rotation(), 0, r.fluid(), r.level(), r.holder(), false));
                byCell.put(key(r.x(), r.y(), r.z()), entries.size() - 1);
                continue;
            }
            int id = kept.contains(key(r.x(), r.y(), r.z()))
                    ? lookOnly.computeIfAbsent(r.block(), b -> finalId(b, blocks, look, BuildingVariation.NONE))
                    : renamed.computeIfAbsent(r.block(), b -> finalId(b, blocks, look, v));
            // the components belong to the block type of the prefab: another type gets the default ones of its own
            entries.add(new Entry(r.x(), r.y(), r.z(), id, r.rotation(), r.support(), r.fluid(), r.level(), id == r.block() ? r.holder() : null, true));
            byCell.put(key(r.x(), r.y(), r.z()), entries.size() - 1);
        }
        // the cells replaced by another block (paintings, trophies): the rotation of the cell stays
        for (Map.Entry<Vector3i, String> c : v.cells().entrySet()) {
            int id = blocks.id(c.getValue());
            if (id < 0) {
                continue;
            }
            Vector3i p = rotation.rotateYaw(new Vector3i(c.getKey()), new Vector3i());
            Integer at = byCell.get(key(p.x, p.y, p.z));
            if (at == null) {
                entries.add(new Entry(p.x, p.y, p.z, id, 0, 0, 0, 0, null, true));
                byCell.put(key(p.x, p.y, p.z), entries.size() - 1);
                continue;
            }
            Entry old = entries.get(at);
            entries.set(at, new Entry(old.x(), old.y(), old.z(), id, old.rotation(), old.support(), old.fluid(), old.level(), id == old.block() ? old.holder() : null, true));
        }
        // the emptied cells (decor): the block and its components go, the fluid of the cell stays as the prefab has it
        for (Vector3i d : v.dropped()) {
            Vector3i p = rotation.rotateYaw(new Vector3i(d), new Vector3i());
            Integer at = byCell.get(key(p.x, p.y, p.z));
            if (at == null) {
                entries.add(new Entry(p.x, p.y, p.z, EMPTY_ID, 0, 0, 0, 0, null, true));
                byCell.put(key(p.x, p.y, p.z), entries.size() - 1);
                continue;
            }
            Entry old = entries.get(at);
            entries.set(at, new Entry(old.x(), old.y(), old.z(), EMPTY_ID, 0, 0, old.fluid(), old.level(), null, true));
        }
        // the containers that get a drop list: the game rolls it once when the container enters the world. Only a cell that has block components.
        // A chest that another mod replaces by a per-player loot chest keeps its rotation, components and list, and frees the other cells of a large chest.
        Map<Long, Integer> converted = new HashMap<>();
        for (Map.Entry<Vector3i, String> d : v.droplists().entrySet()) {
            Vector3i p = rotation.rotateYaw(new Vector3i(d.getKey()), new Vector3i());
            Integer at = byCell.get(key(p.x, p.y, p.z));
            if (at != null) {
                Entry old = entries.get(at);
                if (old.holder() != null && old.writes()) {
                    int loot = blocks.lootChest(old.block(), old.holder());
                    if (loot >= 0) {
                        entries.set(at, new Entry(old.x(), old.y(), old.z(), loot, old.rotation(), old.support(), old.fluid(), old.level(), old.holder(), true, d.getValue(), old.block()));
                        converted.put(key(p.x, p.y, p.z), old.block());
                    } else {
                        entries.set(at, new Entry(old.x(), old.y(), old.z(), old.block(), old.rotation(), old.support(), old.fluid(), old.level(), old.holder(), true, d.getValue()));
                    }
                }
            }
        }
        if (!converted.isEmpty()) {
            for (Map.Entry<Long, Integer> f : fillers.entrySet()) {
                int at = byCell.get(f.getKey());
                Entry cell = entries.get(at);
                int packed = f.getValue();
                int ox = cell.x() - com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackX(packed);
                int oy = cell.y() - com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackY(packed);
                int oz = cell.z() - com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackZ(packed);
                Integer chest = converted.get(key(ox, oy, oz));
                if (chest != null) {
                    entries.set(at, new Entry(cell.x(), cell.y(), cell.z(), EMPTY_ID, 0, 0, cell.fluid(), cell.level(), null, true, null, chest));
                }
            }
        }
        // the skipped cells (the ground of a round central piece outside its disc): nothing is written there, the world keeps its block
        if (!v.skipped().isEmpty()) {
            java.util.Set<Long> skipped = new java.util.HashSet<>();
            for (Vector3i k : v.skipped()) {
                Vector3i p = rotation.rotateYaw(new Vector3i(k), new Vector3i());
                skipped.add(key(p.x, p.y, p.z));
            }
            entries.removeIf(e -> skipped.contains(key(e.x(), e.y(), e.z())));
        }
        return order(entries, blocks, last == null ? null : rotation.rotateYaw(new Vector3i(last), new Vector3i()));
    }

    /** The block a prefab block becomes: the wood or stone of the place when that block exists, then the swap when that block exists. */
    private static int finalId(int block, Blocks blocks, UnaryOperator<String> look, BuildingVariation v) {
        if (block == EMPTY_ID) {
            return block;
        }
        String name = blocks.name(block);
        if (name == null) {
            return block;
        }
        int id = block;
        String afterLook = name;
        if (look != null) {
            String looked = look.apply(name);
            int lid = looked == null || looked.equals(name) ? -1 : blocks.id(looked);
            if (lid >= 0) {
                id = lid;
                afterLook = looked;
            }
        }
        String swapped = v.swapped(afterLook);
        if (!swapped.equals(afterLook)) {
            int sid = blocks.id(swapped);
            if (sid >= 0) {
                id = sid;
            }
        }
        return id;
    }

    /**
     * Blocks first from the bottom up, then the blocks that need a support, then the fluids and components of filler cells, then the
     * liquids of the empty cells (the water of a basin, once its walls stand: a slice written on a later tick never lets it run out), the
     * last cell at the very end.
     */
    private static List<Entry> order(List<Entry> entries, Blocks blocks, Vector3i last) {
        List<Entry> sorted = new ArrayList<>(entries);
        // List.sort is stable: the order of the game's iteration breaks ties
        sorted.sort(Comparator.<Entry>comparingInt(e -> phase(e, blocks)).thenComparingInt(Entry::y));
        if (last != null) {
            for (int i = 0; i < sorted.size(); i++) {
                Entry e = sorted.get(i);
                if (e.writesBlock() && e.x() == last.x && e.y() == last.y && e.z() == last.z) {
                    sorted.remove(i);
                    sorted.add(e);
                    break;
                }
            }
        }
        return sorted;
    }

    private static int phase(Entry e, Blocks blocks) {
        if (!e.writesBlock()) {
            return 2;
        }
        if (e.block() == EMPTY_ID && e.fluid() != 0) {
            return 3;
        }
        return e.block() != EMPTY_ID && blocks.attached(e.block()) ? 1 : 0;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 32768) << 40) | ((long) (y + 32768) << 20) | (z + 32768);
    }
}
