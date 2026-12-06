package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.ResidentSpec;

/** The order a villager asks for on a given day, drawn from its list of orders. */
final class VillagerOrders {
    static final long ORDER_SALT = 0x4F72_6465_7273L;

    private VillagerOrders() {
    }

    /** Order of the day, stable for a given spec and day. Null when the villager has no order. */
    static ResidentSpec.Order ofDay(ResidentSpec spec, long day) {
        int n = spec.orders().size();
        if (n == 0) return null;
        return spec.orders().get((int) Long.remainderUnsigned(ResidentDraw.mix(spec.seed(), day, ORDER_SALT), n));
    }
}
