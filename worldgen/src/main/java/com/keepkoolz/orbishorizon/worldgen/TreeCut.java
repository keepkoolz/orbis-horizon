package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides which tree blocks must go once the village has written next to them, without any world access. It follows the support
 * rules of the game: a trunk stands on a full face below it, a leaf holds while a trunk or branch is at most LEAF_REACH leaf steps away.
 * The wood of a tree (trunk, branch, root, joined through wood only) is removed whole when the village replaced one of its blocks (no
 * stump, no cut trunk) or when no trunk or root rests on a solid block. Leaves are then checked locally: those near a removed or replaced
 * cell that no remaining wood holds are removed. Trees the village did not touch stay, whatever their crowns share.
 */
final class TreeCut {
    /**
     * Most cells of one wood component. A larger one is left alone. The crowns of the big trees of a dense forest (oak)
     * chain their branches into one component of several thousand cells.
     */
    static final int MAX_CELLS = 8000;
    /**
     * Most leaves of one leaf search (the biggest tree prefab has 6,302). A tree whose leaves joined through leaves are more (the
     * canopy of a forest is one mass of touching crowns) is cut with the leaves within LEAF_REACH steps of its wood only, see
     * {@link Cutter#removeNear}. A search that is too big even so leaves the tree whole.
     */
    static final int MAX_LEAVES = 8000;
    /** Tallest wood component, in blocks. A taller one is left alone. */
    static final int MAX_HEIGHT = 96;
    /**
     * Leaves of a crown past which the search looks for wood of another tree: a crown that joins one is cut with the near leaves only
     * (above the 1,285 leaves of the biggest tree of the permitted forests, under the 6,302 of the biggest prefab).
     */
    static final int LEAF_SWITCH = 3000;
    /** Leaf steps from the wood that the near cut reaches first (the game prefabs have leaves up to 9 steps from their wood). */
    static final int NEAR_REACH = 9;
    /** Leaf steps a leaf can be from the wood that holds it. */
    static final int LEAF_REACH = 4;

    private static final int NONE = 1;
    private static final int LEAF = 2;
    private static final int WOOD = 3;
    private static final int TRUNK = 4;

    private TreeCut() {
    }

    /** Read access to the blocks, as they are after the village writes. */
    interface Blocks extends Surface.Cells {
        /** True when the column is inside the area that may be read and written. */
        boolean inside(int x, int z);
    }

    /** A cell where a village write replaced a block of a tree. wood is true when the block was a trunk, a branch or a root. */
    record Touched(int x, int y, int z, boolean wood) {
    }

    /** The cells to clear, the number of block reads and the number of groups left alone because they were too big. */
    record Result(List<int[]> erase, int reads, int tooBig) {
    }

    static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    /** A map from cell keys to small positive numbers, open addressing, no boxing. */
    static final class LongMap {
        private long[] keys = new long[256];
        private byte[] vals = new byte[256];
        private int size;

        /** Puts every entry of this map in the other one. */
        void putAll(LongMap other) {
            for (int i = 0; i < keys.length; i++) {
                if (vals[i] != 0) {
                    other.put(keys[i], vals[i]);
                }
            }
        }

        int get(long k) {
            int mask = keys.length - 1;
            int i = mix(k) & mask;
            while (vals[i] != 0) {
                if (keys[i] == k) {
                    return vals[i];
                }
                i = (i + 1) & mask;
            }
            return 0;
        }

        void put(long k, int v) {
            if ((size + 1) * 2 > keys.length) {
                grow();
            }
            int mask = keys.length - 1;
            int i = mix(k) & mask;
            while (vals[i] != 0) {
                if (keys[i] == k) {
                    vals[i] = (byte) v;
                    return;
                }
                i = (i + 1) & mask;
            }
            keys[i] = k;
            vals[i] = (byte) v;
            size++;
        }

        int size() {
            return size;
        }

        private void grow() {
            long[] ok = keys;
            byte[] ov = vals;
            keys = new long[ok.length * 2];
            vals = new byte[ok.length * 2];
            size = 0;
            for (int i = 0; i < ok.length; i++) {
                if (ov[i] != 0) {
                    put(ok[i], ov[i]);
                }
            }
        }

        private static int mix(long k) {
            k *= 0x9E3779B97F4A7C15L;
            return (int) (k ^ (k >>> 32));
        }
    }

    /** Evaluates the tree blocks around the cells a village write replaced. */
    static final class Cutter {
        private final Blocks blocks;
        private final LongMap woodTouched = new LongMap();
        /** Wood cells of the components already evaluated. */
        private final LongMap done = new LongMap();
        /** The cells an evaluation in progress (after mark) marks done: merged by commit, dropped by rollback. */
        private LongMap overlay;

        Cutter(Blocks blocks, List<Touched> touched) {
            this.blocks = blocks;
            for (Touched t : touched) {
                touch(t);
            }
        }

        /** Starts an evaluation that may be interrupted: what it marks done is kept apart until commit, or dropped by rollback. */
        void mark() {
            overlay = new LongMap();
        }

        /** Keeps what the evaluation since mark marked done. */
        void commit() {
            if (overlay != null) {
                overlay.putAll(done);
                overlay = null;
            }
        }

        /** Puts the cutter back as it was at mark. */
        void rollback() {
            overlay = null;
        }

        private int doneAt(long k) {
            int v = done.get(k);
            return v != 0 || overlay == null ? v : overlay.get(k);
        }

        private void markDone(long k) {
            (overlay != null ? overlay : done).put(k, 1);
        }

        /** Tells the cutter about one more cell where a trunk, branch or root was replaced. */
        void touch(Touched t) {
            if (t.wood()) {
                woodTouched.put(key(t.x(), t.y(), t.z()), 1);
            }
        }

        /** One evaluation: reads and cache of the cells seen. */
        private final class Pass {
            final LongMap kinds = new LongMap();
            int reads;

            int kind(int x, int y, int z) {
                long k = key(x, y, z);
                int v = kinds.get(k);
                if (v != 0) {
                    return v;
                }
                if (!blocks.inside(x, z)) {
                    v = NONE;
                } else {
                    reads++;
                    String id = blocks.at(x, y, z);
                    v = id == null ? NONE : GenClear.isLeaf(id) ? LEAF : GenClear.isTrunk(id) ? TRUNK : GenClear.isWood(id) ? WOOD : NONE;
                }
                kinds.put(k, v);
                return v;
            }
        }

        /**
         * The cells to clear for a batch of touched cells, evaluated against the current blocks. Each wood component is judged on its
         * own and gets its own leaf search, so a big tree does not overflow the search of its neighbours. A tree whose search is too big
         * is kept whole (the cells the village replaced stay replaced) and counted in tooBig.
         */
        Result evaluate(List<Touched> seeds) {
            Pass p = new Pass();
            int tooBig = 0;
            LongMap seen = new LongMap();
            List<int[]> erase = new ArrayList<>();
            for (Touched seed : seeds) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int x = seed.x() + dx;
                            int y = seed.y() + dy;
                            int z = seed.z() + dz;
                            int k = p.kind(x, y, z);
                            long ck = key(x, y, z);
                            if ((k == WOOD || k == TRUNK) && doneAt(ck) == 0 && seen.get(ck) == 0) {
                                List<int[]> comp = component(p, x, y, z, seen);
                                if (comp.isEmpty()) {
                                    tooBig++;
                                    continue;
                                }
                                for (int[] c : comp) {
                                    markDone(key(c[0], c[1], c[2]));
                                }
                                if (structureBound(p, comp)) {
                                    // the logs of a hut, a palisade: wood that touches a structure is part of it and stays
                                    continue;
                                }
                                if (touched(comp) || !anchored(p, comp)) {
                                    if (!removeTree(p, comp, erase)) {
                                        tooBig++;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // Leaves next to a cell the village replaced: those that no wood holds any more.
            List<int[]> origins = new ArrayList<>();
            for (Touched t : seeds) {
                origins.add(new int[] {t.x(), t.y(), t.z()});
            }
            if (!trimmed(p, origins, erase)) {
                tooBig++;
            }
            return new Result(erase, p.reads, tooBig);
        }

        /**
         * Adds a whole tree to erase: its wood and every leaf joined to it through leaves that no remaining wood holds within LEAF_REACH
         * steps. False, and nothing added, when the leaves are more than MAX_LEAVES.
         */
        private boolean removeTree(Pass p, List<int[]> start, List<int[]> erase) {
            List<int[]> comp = new ArrayList<>(start);
            mergeFloating(p, comp);
            LongMap woodKeys = new LongMap();
            for (int[] c : comp) {
                woodKeys.put(key(c[0], c[1], c[2]), 1);
            }
            // The leaves joined to the wood, through leaves.
            LongMap region = new LongMap();
            List<int[]> leaves = new ArrayList<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            for (int[] c : comp) {
                queue.add(new int[] {c[0], c[1], c[2], 0});
            }
            if (!spread(p, queue, region, leaves, Integer.MAX_VALUE, LEAF_SWITCH)) {
                if (joinsOtherWood(p, leaves, woodKeys)) {
                    // the crowns of the forest touch in one canopy: only the leaves near the wood can be told apart from the neighbours'
                    return removeNear(p, comp, woodKeys, erase);
                }
                // one big crown: the whole search, up to MAX_LEAVES
                region = new LongMap();
                leaves = new ArrayList<>();
                queue = new ArrayDeque<>();
                for (int[] c : comp) {
                    queue.add(new int[] {c[0], c[1], c[2], 0});
                }
                if (!spread(p, queue, region, leaves, Integer.MAX_VALUE, MAX_LEAVES)) {
                    return removeNear(p, comp, woodKeys, erase);
                }
            }
            // Leaves next to wood that stays are held at one step; the others by a neighbour held less than LEAF_REACH steps away.
            LongMap held = new LongMap();
            ArrayDeque<int[]> held1 = new ArrayDeque<>();
            for (int[] l : leaves) {
                if (nextToWood(p, l, woodKeys)) {
                    held.put(key(l[0], l[1], l[2]), 1);
                    held1.add(new int[] {l[0], l[1], l[2], 1});
                }
            }
            hold(region, held, held1);
            for (int[] c : comp) {
                erase.add(new int[] {c[0], c[1], c[2]});
                p.kinds.put(key(c[0], c[1], c[2]), NONE);
            }
            for (int[] l : leaves) {
                if (held.get(key(l[0], l[1], l[2])) == 0) {
                    erase.add(new int[] {l[0], l[1], l[2]});
                    p.kinds.put(key(l[0], l[1], l[2]), NONE);
                }
            }
            return true;
        }

        /**
         * Adds a whole tree to erase when its crown touches the crowns around it: its wood, and the leaves within LEAF_REACH leaf steps of
         * that wood that no wood that stays holds (wood within LEAF_REACH steps of the leaf, found through the leaves LEAF_REACH steps
         * further out). The leaves further from the wood are left, as the game would let them decay. False, and nothing added, when a
         * search is more than MAX_LEAVES.
         */
        private boolean removeNear(Pass p, List<int[]> comp, LongMap woodKeys, List<int[]> erase) {
            // the far leaves of a crown (up to NEAR_REACH steps from its wood in the game prefabs) go too when the search is not too big
            return removeNear(p, comp, woodKeys, erase, NEAR_REACH) || removeNear(p, comp, woodKeys, erase, LEAF_REACH);
        }

        /** True when a leaf of the list touches wood that is not in own: the crown joins the crown of another tree. */
        private boolean joinsOtherWood(Pass p, List<int[]> leaves, LongMap own) {
            for (int[] l : leaves) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int k = p.kind(l[0] + dx, l[1] + dy, l[2] + dz);
                            if ((k == WOOD || k == TRUNK) && own.get(key(l[0] + dx, l[1] + dy, l[2] + dz)) == 0) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }

        private boolean removeNear(Pass p, List<int[]> comp, LongMap woodKeys, List<int[]> erase, int reach) {
            LongMap near = new LongMap();
            List<int[]> nearList = new ArrayList<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            for (int[] c : comp) {
                queue.add(new int[] {c[0], c[1], c[2], 0});
            }
            if (!spread(p, queue, near, nearList, reach, MAX_LEAVES)) {
                return false;
            }
            LongMap region = new LongMap();
            List<int[]> regionList = new ArrayList<>();
            queue.clear();
            for (int[] c : nearList) {
                region.put(key(c[0], c[1], c[2]), 1);
                regionList.add(c);
                queue.add(new int[] {c[0], c[1], c[2], 0});
            }
            if (!spread(p, queue, region, regionList, LEAF_REACH, MAX_LEAVES)) {
                return false;
            }
            LongMap held = new LongMap();
            ArrayDeque<int[]> held1 = new ArrayDeque<>();
            for (int[] c : regionList) {
                if (nextToWood(p, c, woodKeys)) {
                    held.put(key(c[0], c[1], c[2]), 1);
                    held1.add(new int[] {c[0], c[1], c[2], 1});
                }
            }
            hold(region, held, held1);
            for (int[] c : comp) {
                erase.add(new int[] {c[0], c[1], c[2]});
                p.kinds.put(key(c[0], c[1], c[2]), NONE);
            }
            for (int[] c : nearList) {
                if (held.get(key(c[0], c[1], c[2])) == 0) {
                    erase.add(new int[] {c[0], c[1], c[2]});
                    p.kinds.put(key(c[0], c[1], c[2]), NONE);
                }
            }
            return true;
        }

        /**
         * Adds to the tree the wood within two cells of it that no trunk holds on a solid block: prefab trees have wood pieces a cell
         * apart (a branch tip, a root end) that the leaves hold and that would float once the tree is gone. Anchored wood is another tree.
         */
        private void mergeFloating(Pass p, List<int[]> comp) {
            LongMap inTree = new LongMap();
            for (int[] c : comp) {
                inTree.put(key(c[0], c[1], c[2]), 1);
            }
            for (int round = 0; round < 3; round++) {
                LongMap tried = new LongMap();
                List<int[]> added = new ArrayList<>();
                for (int i = 0; i < comp.size(); i++) {
                    int[] c = comp.get(i);
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dy = -2; dy <= 2; dy++) {
                            for (int dz = -2; dz <= 2; dz++) {
                                int x = c[0] + dx;
                                int y = c[1] + dy;
                                int z = c[2] + dz;
                                long k = key(x, y, z);
                                int kind = p.kind(x, y, z);
                                if ((kind == WOOD || kind == TRUNK) && inTree.get(k) == 0 && doneAt(k) == 0 && tried.get(k) == 0) {
                                    List<int[]> sub = component(p, x, y, z, tried);
                                    if (!sub.isEmpty() && !anchored(p, sub) && !structureBound(p, sub)) {
                                        added.addAll(sub);
                                    }
                                }
                            }
                        }
                    }
                }
                if (added.isEmpty()) {
                    return;
                }
                for (int[] c : added) {
                    inTree.put(key(c[0], c[1], c[2]), 1);
                    markDone(key(c[0], c[1], c[2]));
                    comp.add(c);
                }
            }
        }

        /** Spreads the held steps through the region: a leaf next to a held leaf is held one step further, up to LEAF_REACH. */
        private void hold(LongMap region, LongMap held, ArrayDeque<int[]> held1) {
            while (!held1.isEmpty()) {
                int[] c = held1.poll();
                if (c[3] >= LEAF_REACH) {
                    continue;
                }
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long k = key(c[0] + dx, c[1] + dy, c[2] + dz);
                            if (region.get(k) != 0 && held.get(k) == 0) {
                                held.put(k, c[3] + 1);
                                held1.add(new int[] {c[0] + dx, c[1] + dy, c[2] + dz, c[3] + 1});
                            }
                        }
                    }
                }
            }
        }

        /** The wood cells joined to the start cell through wood only (26 neighbours), empty when the component is too big or too tall. */
        private List<int[]> component(Pass p, int sx, int sy, int sz, LongMap seen) {
            List<int[]> comp = new ArrayList<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            seen.put(key(sx, sy, sz), 1);
            queue.add(new int[] {sx, sy, sz});
            int minY = sy;
            int maxY = sy;
            boolean big = false;
            while (!queue.isEmpty()) {
                int[] c = queue.poll();
                comp.add(new int[] {c[0], c[1], c[2], p.kind(c[0], c[1], c[2])});
                minY = Math.min(minY, c[1]);
                maxY = Math.max(maxY, c[1]);
                if (comp.size() > MAX_CELLS || maxY - minY + 1 > MAX_HEIGHT) {
                    big = true;
                    break;
                }
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int x = c[0] + dx;
                            int y = c[1] + dy;
                            int z = c[2] + dz;
                            int k = p.kind(x, y, z);
                            if ((k == WOOD || k == TRUNK) && seen.get(key(x, y, z)) == 0) {
                                seen.put(key(x, y, z), 1);
                                queue.add(new int[] {x, y, z});
                            }
                        }
                    }
                }
            }
            if (big) {
                // Cells already reached (examined or queued) are marked seen for this call and done for the cutter: a component past the
                // limits is searched once, not again from every seed and every batch.
                for (int[] c : comp) {
                    markDone(key(c[0], c[1], c[2]));
                }
                for (int[] c : queue) {
                    markDone(key(c[0], c[1], c[2]));
                }
                return List.of();
            }
            return comp;
        }

        /** True when a block the village replaced was a trunk, branch or root next to a cell of this tree. */
        private boolean touched(List<int[]> comp) {
            for (int[] c : comp) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (woodTouched.get(key(c[0] + dx, c[1] + dy, c[2] + dz)) != 0) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }

        /** True when a cell of the wood component touches a structure block (see {@link Structures}): the component is part of it, never cut. */
        private boolean structureBound(Pass p, List<int[]> comp) {
            int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
            for (int[] c : comp) {
                for (int[] s : sides) {
                    int x = c[0] + s[0];
                    int z = c[2] + s[2];
                    if (blocks.inside(x, z)) {
                        p.reads++;
                        if (Structures.is(blocks.at(x, c[1] + s[1], z))) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /** True when a trunk or root of the tree rests on a solid block that is not a tree. */
        private boolean anchored(Pass p, List<int[]> comp) {
            for (int[] c : comp) {
                if (c[3] == TRUNK && blocks.inside(c[0], c[2])) {
                    p.reads++;
                    if (blocks.solid(c[0], c[1] - 1, c[2])) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * Adds to erase the leaves within LEAF_REACH leaf steps of an origin cell that no remaining wood holds: the crown of a tree the
         * village trimmed. False when the search was too big (the leaves are then left alone).
         */
        private boolean trimmed(Pass p, List<int[]> origins, List<int[]> erase) {
            LongMap near = new LongMap();
            List<int[]> nearList = new ArrayList<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            for (int[] o : origins) {
                queue.add(new int[] {o[0], o[1], o[2], 0});
            }
            if (!spread(p, queue, near, nearList, LEAF_REACH)) {
                return false;
            }
            if (nearList.isEmpty()) {
                return true;
            }
            // The leaves around them, LEAF_REACH steps further, can carry a path to wood that stays.
            LongMap region = new LongMap();
            List<int[]> regionList = new ArrayList<>();
            queue.clear();
            for (int[] c : nearList) {
                region.put(key(c[0], c[1], c[2]), 1);
                regionList.add(c);
                queue.add(new int[] {c[0], c[1], c[2], 0});
            }
            if (!spread(p, queue, region, regionList, LEAF_REACH)) {
                return false;
            }
            LongMap held = new LongMap();
            ArrayDeque<int[]> held1 = new ArrayDeque<>();
            for (int[] c : regionList) {
                if (nextToWood(p, c, null)) {
                    held.put(key(c[0], c[1], c[2]), 1);
                    held1.add(new int[] {c[0], c[1], c[2], 1});
                }
            }
            hold(region, held, held1);
            for (int[] c : nearList) {
                if (held.get(key(c[0], c[1], c[2])) == 0) {
                    erase.add(new int[] {c[0], c[1], c[2]});
                    p.kinds.put(key(c[0], c[1], c[2]), NONE);
                }
            }
            return true;
        }

        /** Breadth-first through leaf cells for at most reach steps, adding the cells to the map and the list. False past MAX_CELLS. */
        private boolean spread(Pass p, ArrayDeque<int[]> queue, LongMap into, List<int[]> list, int reach) {
            return spread(p, queue, into, list, reach, MAX_LEAVES);
        }

        /** Same, false past limit leaves. */
        private boolean spread(Pass p, ArrayDeque<int[]> queue, LongMap into, List<int[]> list, int reach, int limit) {
            while (!queue.isEmpty()) {
                int[] c = queue.poll();
                if (c[3] >= reach) {
                    continue;
                }
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int x = c[0] + dx;
                            int y = c[1] + dy;
                            int z = c[2] + dz;
                            long k = key(x, y, z);
                            if (into.get(k) == 0 && p.kind(x, y, z) == LEAF) {
                                into.put(k, 1);
                                list.add(new int[] {x, y, z});
                                queue.add(new int[] {x, y, z, c[3] + 1});
                                if (into.size() > limit) {
                                    return false;
                                }
                            }
                        }
                    }
                }
            }
            return true;
        }

        /** True when a wood block that stays (not cleared in this call) touches the cell. The comp keys, when given, are the wood being removed. */
        private boolean nextToWood(Pass p, int[] c, LongMap removing) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int k = p.kind(c[0] + dx, c[1] + dy, c[2] + dz);
                        if ((k == WOOD || k == TRUNK) && (removing == null || removing.get(key(c[0] + dx, c[1] + dy, c[2] + dz)) == 0)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }
}
