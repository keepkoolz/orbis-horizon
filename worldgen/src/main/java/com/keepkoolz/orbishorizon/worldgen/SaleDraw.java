package com.keepkoolz.orbishorizon.worldgen;

import java.util.BitSet;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Which houses of a settlement are for sale. Each building whose type has a price is drawn from its own seed with one chance in three.
 * A settlement with a priced building always has at least one for sale, and from two priced buildings always keeps at least one that is not.
 */
final class SaleDraw {
    /** Mixed into the seed of a building so that the sale draw does not repeat another draw made from the same seed. */
    private static final long SALT = 0x5851F42D4C957F2DL;

    private SaleDraw() {
    }

    /**
     * @param types the type id of each building of the settlement, in the order of its building list
     * @param seeds the seed of each building, same indexes
     * @param price the sale price of a type, 0 when it is never for sale
     * @return the bit i is set when building i is for sale
     */
    static BitSet forSale(List<String> types, long[] seeds, ToIntFunction<String> price) {
        BitSet out = new BitSet();
        int priced = 0;
        int lowest = -1;
        int highest = -1;
        double lowestR = 2;
        double highestR = -1;
        for (int i = 0; i < types.size(); i++) {
            if (price.applyAsInt(types.get(i)) <= 0) {
                continue;
            }
            priced++;
            double r = unit(seeds[i]);
            if (r < lowestR) {
                lowestR = r;
                lowest = i;
            }
            if (r > highestR) {
                highestR = r;
                highest = i;
            }
            if (r < 1.0 / 3.0) {
                out.set(i);
            }
        }
        if (priced == 0) {
            return out;
        }
        if (out.isEmpty()) {
            out.set(lowest);
        } else if (priced >= 2 && out.cardinality() == priced) {
            out.clear(highest);
        }
        return out;
    }

    /** A value in [0, 1) drawn from the seed (finaliser of SplitMix64). */
    private static double unit(long seed) {
        long z = seed ^ SALT;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 11) * 0x1.0p-53;
    }
}
