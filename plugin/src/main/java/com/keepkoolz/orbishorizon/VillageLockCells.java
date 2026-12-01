package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;

import java.util.BitSet;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * The cells a building prefab occupies once turned, relative to the paste origin: a box and one bit per cell. Pure, built once per
 * prefab and rotation, then read by every lock check of a village building.
 */
final class VillageLockCells {
    final int minX;
    final int minY;
    final int minZ;
    final int maxX;
    final int maxY;
    final int maxZ;
    private final int sizeX;
    private final int sizeZ;
    private final BitSet bits;
    private final int count;

    private VillageLockCells(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, BitSet bits, int count) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        this.sizeX = maxX - minX + 1;
        this.sizeZ = maxZ - minZ + 1;
        this.bits = bits;
        this.count = count;
    }

    /**
     * The cells of a prefab that the lock covers, in the paste frame before the rotation, packed as {x, y, z, x, y, z, ...}: every cell
     * with a block (the filler cells of a multi-cell block included) or a fluid, except the cells whose only content is a marker block
     * (erased after the paste). raw is the prefab as the game's paste reads it with no rotation.
     */
    static int[] lockedCells(List<PastePlan.Raw> raw, IntPredicate marker) {
        int[] out = new int[raw.size() * 3];
        int n = 0;
        for (PastePlan.Raw r : raw) {
            boolean block = r.block() != 0 && !marker.test(r.block());
            if (!block && r.fluid() == 0) {
                continue;
            }
            out[n++] = r.x();
            out[n++] = r.y();
            out[n++] = r.z();
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** The cells turned by the rotation of the paste (PrefabRotation, as the game's paste turns the prefab). Empty cells give an empty set. */
    static VillageLockCells of(int[] cells, Rotation rotation) {
        PrefabRotation rot = PrefabRotation.fromRotation(rotation == null ? Rotation.None : rotation);
        int n = cells.length / 3;
        if (n == 0) {
            return new VillageLockCells(0, 0, 0, -1, -1, -1, new BitSet(), 0);
        }
        int[] turned = new int[n * 3];
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            int x = cells[i * 3], y = cells[i * 3 + 1], z = cells[i * 3 + 2];
            int tx = rot.getX(x, z);
            int tz = rot.getZ(x, z);
            turned[i * 3] = tx;
            turned[i * 3 + 1] = y;
            turned[i * 3 + 2] = tz;
            minX = Math.min(minX, tx);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, tz);
            maxX = Math.max(maxX, tx);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, tz);
        }
        int sx = maxX - minX + 1;
        int sz = maxZ - minZ + 1;
        BitSet bits = new BitSet(sx * sz * (maxY - minY + 1));
        for (int i = 0; i < n; i++) {
            bits.set(((turned[i * 3 + 1] - minY) * sz + (turned[i * 3 + 2] - minZ)) * sx + (turned[i * 3] - minX));
        }
        return new VillageLockCells(minX, minY, minZ, maxX, maxY, maxZ, bits, bits.cardinality());
    }

    /** True for a locked cell, given relative to the paste origin. */
    boolean contains(int dx, int dy, int dz) {
        if (dx < minX || dx > maxX || dy < minY || dy > maxY || dz < minZ || dz > maxZ) {
            return false;
        }
        return bits.get(((dy - minY) * sizeZ + (dz - minZ)) * sizeX + (dx - minX));
    }

    /** True when the relative position lies in the box of the cells (interior air included). */
    boolean inBox(int dx, int dy, int dz) {
        return dx >= minX && dx <= maxX && dy >= minY && dy <= maxY && dz >= minZ && dz <= maxZ;
    }

    /** Number of locked cells. */
    int count() {
        return count;
    }

    boolean isEmpty() {
        return count == 0;
    }
}
