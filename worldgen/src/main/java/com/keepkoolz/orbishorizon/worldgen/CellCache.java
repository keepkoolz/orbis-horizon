package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;

/**
 * Copies of the cells a unit of planning reads: for each cell its block id (null when its section is not in memory) and whether it is
 * solid ground, water, and loaded. The world thread fills it, a planning thread reads it while the world thread waits: the two never use
 * it at the same time, the hand-over goes through the future of the planning round. Open addressing on the cell key, no boxing.
 */
final class CellCache {
    static final int SOLID = 1;
    static final int WATER = 2;
    static final int LOADED = 4;

    private long[] keys = new long[1024];
    private String[] ids = new String[1024];
    private byte[] flags = new byte[1024];
    /** 1 for a used slot: the key 0 is a real cell. */
    private boolean[] used = new boolean[1024];
    private int size;

    /** Reads one cell of the world into a cache. */
    interface Source {
        void read(int x, int y, int z, CellCache into);
    }

    /** The slot of the cell, -1 when it was never read. */
    int find(long key) {
        int mask = keys.length - 1;
        int i = mix(key) & mask;
        while (used[i]) {
            if (keys[i] == key) {
                return i;
            }
            i = (i + 1) & mask;
        }
        return -1;
    }

    boolean has(long key) {
        return find(key) >= 0;
    }

    String id(int slot) {
        return ids[slot];
    }

    int flags(int slot) {
        return flags[slot];
    }

    int size() {
        return size;
    }

    /** Keeps what a cell holds: its block id (null when not loaded) and its flags. */
    void put(long key, String id, int cellFlags) {
        if ((size + 1) * 2 > keys.length) {
            grow();
        }
        int mask = keys.length - 1;
        int i = mix(key) & mask;
        while (used[i]) {
            if (keys[i] == key) {
                ids[i] = id;
                flags[i] = (byte) cellFlags;
                return;
            }
            i = (i + 1) & mask;
        }
        used[i] = true;
        keys[i] = key;
        ids[i] = id;
        flags[i] = (byte) cellFlags;
        size++;
    }

    private void grow() {
        long[] k = keys;
        String[] s = ids;
        byte[] f = flags;
        boolean[] u = used;
        keys = new long[k.length * 2];
        ids = new String[k.length * 2];
        flags = new byte[k.length * 2];
        used = new boolean[k.length * 2];
        size = 0;
        for (int i = 0; i < k.length; i++) {
            if (u[i]) {
                put(k[i], s[i], f[i]);
            }
        }
    }

    private static int mix(long k) {
        long h = k * 0x9E3779B97F4A7C15L;
        return (int) (h ^ (h >>> 32));
    }

    /**
     * The cells of a world as {@link WorldColumns} reads them: the block of the cell (null when its section is not in memory), solid
     * when it is a solid block that is not vegetation, water when the cell holds water. World thread only.
     */
    static final class WorldSource implements Source {
        private final SectionReader reader;

        WorldSource(World world) {
            this(new SectionReader(world.getChunkStore()));
        }

        /** Reads through a reader its caller keeps: the sections it saw before are found without the lock of the chunk map. */
        WorldSource(SectionReader reader) {
            this.reader = reader;
        }

        @Override
        public void read(int x, int y, int z, CellCache into) {
            BlockType t = WorldgenApi.world().typeAt(reader, x, y, z);
            String id = t == null ? null : t.getId();
            int f = 0;
            if (t != null && t.getMaterial() == BlockMaterial.Solid && !GenClear.removable(id)) {
                f |= SOLID;
            }
            if (WorldgenApi.world().isWaterCell(reader, x, y, z)) {
                f |= WATER;
            }
            if (reader.hasStorageInMemory(x, y, z)) {
                f |= LOADED;
            }
            into.put(TreeCut.key(x, y, z), id, f);
        }
    }
}
