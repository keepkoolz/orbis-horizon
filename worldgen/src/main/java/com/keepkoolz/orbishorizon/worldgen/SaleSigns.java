package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * The signs of the houses of a settlement: which houses carry one, where it hangs in the world, and the placing that brings the world in
 * line with the draw, house by house (each handled house is recorded and never touched again). A new village pastes the for-sale sign of
 * every house (the prefabs hold it) and this puts the villager's sign over it on the houses that are not for sale. A settlement built before the signs gets them placed, chunk by chunk, as its houses load.
 */
final class SaleSigns {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int SET_NO_PARTICLES = 4;
    /** Times a pass is scheduled again when its chunk is not in the store yet, and the delay between two of them. */
    private static final int RETRIES = 20;
    private static final long RETRY_MS = 250;

    private SaleSigns() {
    }

    /**
     * A house with a price: its index in the building list of the entry, the world cell and the block rotation index of its sign
     * (the rotation of the building applied as the paste does), whether it is for sale and its price in coins.
     */
    record Wanted(int index, Vector3i cell, int rotation, boolean forSale, int price) {
    }

    enum Action { PLACE_SALE, PLACE_VILLAGER, NONE }

    /**
     * What to do with a sign cell: a house for sale gets its sign on an empty cell, a house that is not for sale gets the villager's sign on an
     * empty cell or over the for-sale sign its prefab holds, anything else (a purchased house's sign, another block) is left alone.
     */
    static Action action(boolean forSale, String blockAtCell) {
        boolean empty = blockAtCell == null || BlockType.EMPTY_KEY.equals(blockAtCell);
        if (forSale) {
            return empty ? Action.PLACE_SALE : Action.NONE;
        }
        return empty || SaleSign.BLOCK.equals(blockAtCell) ? Action.PLACE_VILLAGER : Action.NONE;
    }

    /** One entry per house of the settlement whose type has a price and whose variant has a sign, in building order. Pure. */
    static List<Wanted> wanted(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        Map<String, Integer> prices = new HashMap<>();
        for (VillageCatalog.BuildingType t : assets.catalog().types()) {
            prices.put(t.id(), t.salePrice());
        }
        List<GeneratedVillages.Built> buildings = e.buildings;
        List<String> types = new ArrayList<>();
        long[] seeds = new long[buildings.size()];
        for (int i = 0; i < seeds.length; i++) {
            types.add(buildings.get(i).type());
            seeds[i] = SettlementResidents.buildingSeed(e, i);
        }
        BitSet draw = SaleDraw.forSale(types, seeds, t -> prices.getOrDefault(t, 0));
        List<Wanted> out = new ArrayList<>();
        for (int i = 0; i < seeds.length; i++) {
            GeneratedVillages.Built b = buildings.get(i);
            int price = prices.getOrDefault(b.type(), 0);
            SaleSign sign = assets.saleSign(b.prefab());
            if (price <= 0 || sign == null) {
                continue;
            }
            Vector3i cell = b.rotation().rotateYaw(sign.cell(), new Vector3i()).add(b.x(), b.y(), b.z());
            int rotation = PrefabRotation.fromRotation(b.rotation()).getRotation(sign.rotation());
            out.add(new Wanted(i, cell, rotation, draw.get(i), price));
        }
        return out;
    }

    /**
     * The houses for sale that the previous format had handled and that are not recorded yet: they keep their cell as it is (a purchase
     * leaves it empty) and are only recorded. Houses that are not for sale are not among them, they get the villager's sign. Pure.
     */
    static List<Integer> adopted(List<Wanted> wanted, BitSet handled, BitSet legacy) {
        List<Integer> out = new ArrayList<>();
        for (Wanted w : wanted) {
            if (w.forSale() && legacy.get(w.index()) && !handled.get(w.index())) {
                out.add(w.index());
            }
        }
        return out;
    }

    /** The houses of the settlement still to handle, after recording the legacy-handled houses for sale. Never throws on its own. */
    private static List<Wanted> todo(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        List<Wanted> wanted = wanted(e, assets);
        GeneratedVillages reg = GeneratedVillages.get();
        List<Integer> adopted = adopted(wanted, reg.ownerSigns(e), reg.legacyHandled(e));
        if (!adopted.isEmpty()) {
            reg.markOwnerSigns(e, adopted);
        }
        return remaining(wanted, reg.ownerSigns(e));
    }

    /** The wanted houses whose index is not in the handled set, in order. Pure. */
    static List<Wanted> remaining(List<Wanted> wanted, BitSet handled) {
        List<Wanted> out = new ArrayList<>();
        for (Wanted w : wanted) {
            if (!handled.get(w.index())) {
                out.add(w);
            }
        }
        return out;
    }

    /**
     * World thread, never throws. Brings the signs of the settlement in line with the draw: each sign cell of a house not yet handled whose
     * section is loaded is read, then gets the for-sale sign (house for sale, empty cell), the villager's sign (other house, empty cell or
     * the for-sale sign of its prefab) or is left alone, and the house is recorded as handled (saved once). True when every
     * house is handled, false when some cell was not loaded, or when the plugin cannot write a rotated block.
     */
    static boolean apply(World world, GeneratedVillages.Entry e) {
        try {
            if (!SettlementLocks.lockable(e)) {
                return true;
            }
            VillageAssets.Loaded assets = VillageAssets.current();
            if (!assets.usable()) {
                return false;
            }
            List<Wanted> todo = todo(e, assets);
            if (todo.isEmpty()) {
                return true;
            }
            List<Integer> handled = new ArrayList<>();
            ChunkStore store = world.getChunkStore();
            SectionReader reader = new SectionReader(store);
            boolean all = true;
            for (Wanted w : todo) {
                Vector3i c = w.cell();
                if (WorldgenApi.world().outOfHeight(c.y)) {
                    // no cell to read, ever: nothing to place
                    handled.add(w.index());
                    continue;
                }
                if (!WorldgenApi.world().sectionsLoaded(store, c.x, c.y, c.z, c.x, c.y, c.z)) {
                    all = false;
                    continue;
                }
                BlockType t = WorldgenApi.world().typeAt(reader, c.x, c.y, c.z);
                boolean done = true;
                switch (action(w.forSale(), t == null ? null : t.getId())) {
                    // a write that fails (an Orbis Horizon that cannot write rotated blocks) leaves the house unhandled, retried at the next load
                    case PLACE_SALE -> done = WorldgenApi.world().setBlock(store, c.x, c.y, c.z, SaleSign.BLOCK, w.rotation(), SET_NO_PARTICLES);
                    case PLACE_VILLAGER -> done = WorldgenApi.world().setBlock(store, c.x, c.y, c.z, SaleSign.VILLAGER_BLOCK, w.rotation(), SET_NO_PARTICLES);
                    case NONE -> {
                    }
                }
                if (done) {
                    handled.add(w.index());
                } else {
                    all = false;
                }
            }
            GeneratedVillages.get().markOwnerSigns(e, handled);
            return all;
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Sale signs of %s not placed", SettlementLocks.id(e));
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.sale-signs");
            return false;
        }
    }

    // ---- settlements waiting for their chunks ----

    private record Key(String world, int cx, int cz) {
    }

    /** The settlements whose signs wait for a chunk, by chunk. Empty when nothing waits: a chunk load then costs one isEmpty. */
    private static final Map<Key, Set<GeneratedVillages.Entry>> PENDING = new ConcurrentHashMap<>();

    /** World start: puts the built settlements whose signs are not done in the table, under the chunk of each sign cell. Never throws. */
    static void watch(World world, List<GeneratedVillages.Entry> entries) {
        try {
            VillageAssets.Loaded assets = VillageAssets.current();
            if (!assets.usable()) {
                return;
            }
            for (GeneratedVillages.Entry e : entries) {
                if (!SettlementLocks.lockable(e)) {
                    continue;
                }
                List<Wanted> wanted = todo(e, assets);
                if (wanted.isEmpty()) {
                    continue;
                }
                for (Wanted w : wanted) {
                    synchronized (PENDING) {
                        PENDING.computeIfAbsent(new Key(world.getName(), w.cell().x >> 5, w.cell().z >> 5), k -> ConcurrentHashMap.newKeySet()).add(e);
                    }
                }
                // chunks already loaded fire no event again: one attempt now, the rest waits for chunk loads
                world.execute(() -> pass(world, List.of(e), 0, 0, RETRIES));
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Sale signs of %s not watched", world.getName());
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.sale-signs");
        }
    }

    /** Takes a settlement out of the table (done, or forgotten). Any thread. */
    static void forget(GeneratedVillages.Entry e) {
        if (PENDING.isEmpty()) {
            return;
        }
        synchronized (PENDING) {
            PENDING.values().forEach(set -> set.remove(e));
            PENDING.values().removeIf(Set::isEmpty);
        }
    }

    /**
     * Chunk event (any thread, before the chunk is in the store): the settlements waiting on the chunk get their signs on the world
     * thread. A pass that finds the chunk not stored yet is queued again a few times. Never throws.
     */
    static void onChunk(World world, int cx, int cz) {
        try {
            if (PENDING.isEmpty()) {
                return;
            }
            Set<GeneratedVillages.Entry> set = PENDING.get(new Key(world.getName(), cx, cz));
            if (set == null || set.isEmpty()) {
                return;
            }
            List<GeneratedVillages.Entry> list = List.copyOf(set);
            // the chunk reaches the store a little after this event: the first pass waits for it
            world.scheduleAfter(() -> pass(world, list, cx, cz, 0), RETRY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Sale signs of chunk (%d, %d) not handled", cx, cz);
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.sale-signs");
        }
    }

    private static void pass(World world, List<GeneratedVillages.Entry> list, int cx, int cz, int attempt) {
        try {
            if (!VillageAssets.current().usable()) {
                return;
            }
            boolean retry = false;
            for (GeneratedVillages.Entry e : list) {
                if (apply(world, e)) {
                    forget(e);
                } else if (attempt < RETRIES && chunkNotStored(world, e, cx, cz)) {
                    retry = true;
                }
            }
            if (retry) {
                world.scheduleAfter(() -> pass(world, list, cx, cz, attempt + 1), RETRY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Sale signs of chunk (%d, %d) not placed", cx, cz);
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.sale-signs");
        }
    }

    /** True when a sign cell of the settlement in the chunk is in a section that is not loaded. */
    private static boolean chunkNotStored(World world, GeneratedVillages.Entry e, int cx, int cz) {
        if (!VillageAssets.current().usable()) {
            return false;
        }
        ChunkStore store = world.getChunkStore();
        for (Wanted w : todo(e, VillageAssets.current())) {
            Vector3i c = w.cell();
            if (c.x >> 5 == cx && c.z >> 5 == cz && !WorldgenApi.world().sectionsLoaded(store, c.x, c.y, c.z, c.x, c.y, c.z)) {
                return true;
            }
        }
        return false;
    }
}
