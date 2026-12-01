package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * What the extension hands Orbis Horizon to lock the buildings of a settlement (Buildings.lockSettlements). The village station is left
 * out: Orbis Horizon locks it as a station of the registry, with its own rules. Pure.
 */
final class SettlementLocks {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String STATION = "station";

    private SettlementLocks() {
    }

    /**
     * The identity of a settlement in its world: its kind and its cell, then its portal for a village of a temple portal and its centre
     * when forced, which never change once it is built. A portal village and a forced settlement share their cell with the settlement of
     * the land cell: the suffix tells them apart.
     */
    static String id(GeneratedVillages.Entry e) {
        String id = e.kind.name().toLowerCase(Locale.ROOT) + ":" + e.cellX + ":" + e.cellZ;
        if (e.portal != null) {
            id += ":portal:" + e.portal[0] + ":" + e.portal[1];
        }
        return e.forced ? id + ":" + e.sites.get(0)[0] + ":" + e.sites.get(0)[1] : id;
    }

    /** True for a settlement whose buildings stand in the world: built, or removed by an operator after some buildings were pasted. */
    static boolean lockable(GeneratedVillages.Entry e) {
        return !e.buildings.isEmpty() && (e.state == GeneratedVillages.State.BUILT || e.state == GeneratedVillages.State.REMOVED);
    }

    /**
     * The settlement as Orbis Horizon locks it: its name (null for a cabin) and its pasted buildings without the station. A house that
     * has a price carries it and the cell of its sign, and says whether a villager lives there (not for sale).
     */
    static GeneratedSettlement of(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        Map<Integer, SaleSigns.Wanted> sales = new HashMap<>();
        for (SaleSigns.Wanted w : SaleSigns.wanted(e, assets)) {
            sales.put(w.index(), w);
        }
        List<GeneratedSettlement.Building> out = new ArrayList<>();
        int i = -1;
        for (GeneratedVillages.Built b : e.buildings) {
            i++;
            if (STATION.equals(b.type())) {
                continue;
            }
            SaleSigns.Wanted w = sales.get(i);
            GeneratedSettlement.Sale sale = w == null ? null : sale(w);
            out.add(new GeneratedSettlement.Building(b.prefab(), b.x(), b.y(), b.z(), b.rotation(), sale));
        }
        return new GeneratedSettlement(id(e), e.kind == GeneratedVillages.Kind.CABIN ? null : e.name, out);
    }

    /**
     * The sale record of a priced house. An Orbis Horizon without the resident flag lacks the five-field constructor: a house for sale then
     * gets the four-field one and a villager's house none (it stays locked, never offered).
     */
    private static GeneratedSettlement.Sale sale(SaleSigns.Wanted w) {
        try {
            return new GeneratedSettlement.Sale(w.price(), w.cell().x, w.cell().y, w.cell().z, !w.forSale());
        } catch (LinkageError ex) {
            return w.forSale() ? new GeneratedSettlement.Sale(w.price(), w.cell().x, w.cell().y, w.cell().z) : null;
        }
    }

    /**
     * The settlement as a one-item list, empty when it is not lockable or cannot be built (an Orbis Horizon older than the extension
     * lacks the sale records: the error stays here, the caller goes on). Never throws.
     */
    static List<GeneratedSettlement> single(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        try {
            return lockable(e) ? List.of(of(e, assets)) : List.of();
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Settlement %s not prepared for locking", id(e));
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.lock");
            return List.of();
        }
    }

    /** The lockable settlements among the entries; one that cannot be built is left out. Never throws. */
    static List<GeneratedSettlement> lockable(List<GeneratedVillages.Entry> entries) {
        List<GeneratedSettlement> out = new ArrayList<>();
        VillageAssets.Loaded assets = VillageAssets.current();
        for (GeneratedVillages.Entry e : entries) {
            out.addAll(single(e, assets));
        }
        return out;
    }
}
