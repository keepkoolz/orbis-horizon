package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * The lodging of a settlement brought in line with the world, building by building (each handled building is recorded and never touched
 * again). A door that stood open before the doors were locked would let anyone in: the pass closes each locked door it finds open, once.
 * It waits for the chunks of the doors, like the sale signs.
 */
final class LodgingPass {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String PHASE = "village.lodging";
    /** Times a pass is scheduled again when its chunk is not in the store yet, and the delay between two of them. */
    private static final int RETRIES = 20;
    private static final long RETRY_MS = 250;

    /** The blank sign above a free room door, and the sign of a rented room. */
    static final String ROOM_SIGN = "Orbis_Village_Sign_Room";
    static final String RENTED_SIGN = "Orbis_Village_Sign_Room_Rented";
    /** Same write settings as the sale signs: no particles. */
    private static final int SET_NO_PARTICLES = 4;

    private LodgingPass() {
    }

    /** What a sign cell needs: a blank sign (empty cell), nothing (a room sign is there), or a wait (something else stands there). */
    enum SignAction { PLACE, DONE, WAIT }

    /** The action for the id of the block found in a sign cell (null or Empty for no block). Pure. */
    static SignAction signAction(String blockAtCell) {
        if (blockAtCell == null || "Empty".equals(blockAtCell)) {
            return SignAction.PLACE;
        }
        if (ROOM_SIGN.equals(blockAtCell) || RENTED_SIGN.equals(blockAtCell)) {
            return SignAction.DONE;
        }
        return SignAction.WAIT;
    }

    /** A room sign to hang: its world cell and block rotation index. */
    record RoomSign(Vector3i cell, int rotation) {
    }

    /**
     * A building with lodging: its index in the building list of the entry, the world cells of its locked doors (origin cell then filler
     * cell of each door, in prefab order) and its room signs.
     */
    record Work(int index, List<Vector3i> doors, List<RoomSign> signs) {
    }

    /** One entry per building whose layout has doors or rooms, in building order, in world cells. Pure. */
    static List<Work> wanted(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        List<Work> out = new ArrayList<>();
        int i = -1;
        for (GeneratedVillages.Built b : e.buildings) {
            i++;
            LodgingLayout layout = assets.lodging(b.prefab());
            if (layout.doors().isEmpty() && layout.rooms().isEmpty()) {
                continue;
            }
            List<Vector3i> doors = new ArrayList<>();
            for (Vector3i d : layout.doors()) {
                GeneratedSettlement.Cell c = SettlementLocks.cell(d, b);
                doors.add(new Vector3i(c.x(), c.y(), c.z()));
            }
            List<RoomSign> signs = new ArrayList<>();
            for (InnRoom r : layout.rooms()) {
                GeneratedSettlement.Cell c = SettlementLocks.cell(r.sign(), b);
                signs.add(new RoomSign(new Vector3i(c.x(), c.y(), c.z()), PrefabRotation.fromRotation(b.rotation()).getRotation(r.signRotation())));
            }
            out.add(new Work(i, List.copyOf(doors), List.copyOf(signs)));
        }
        return out;
    }

    /** The work whose building index is not in the handled set, in order. Pure. */
    static List<Work> remaining(List<Work> all, BitSet handled) {
        List<Work> out = new ArrayList<>();
        for (Work w : all) {
            if (!handled.get(w.index())) {
                out.add(w);
            }
        }
        return out;
    }

    private static List<Work> todo(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        return remaining(wanted(e, assets), GeneratedVillages.get().lodging(e));
    }

    /**
     * World thread, never throws. For each building not yet handled whose door cells are all in loaded sections, closes every door found
     * open and records the building. True when every building is handled, false when a cell was not loaded or Orbis Horizon could not
     * close a door (an older Orbis Horizon cannot: the pass is tried again at the next chunk load, a few times).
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
            List<Work> todo = todo(e, assets);
            if (todo.isEmpty()) {
                return true;
            }
            List<Integer> handled = new ArrayList<>();
            List<Integer> doorsDone = new ArrayList<>();
            java.util.BitSet doorsRecorded = GeneratedVillages.get().lodgingDoors(e);
            ChunkStore store = world.getChunkStore();
            boolean all = true;
            for (Work w : todo) {
                Progress p = handle(world, store, w, doorsRecorded.get(w.index()));
                if (p.doors() && !doorsRecorded.get(w.index())) {
                    doorsDone.add(w.index());
                }
                if (p.complete()) {
                    handled.add(w.index());
                } else {
                    all = false;
                }
            }
            GeneratedVillages.get().markLodgingDoors(e, doorsDone);
            GeneratedVillages.get().markLodging(e, handled);
            return all;
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Lodging of %s not handled", SettlementLocks.id(e));
            WorldgenApi.telemetry().error("worldgen", ex, null, PHASE);
            return false;
        }
    }

    /** How far a building got: its doors are done, and the whole building (doors and signs) is done. */
    record Progress(boolean doors, boolean complete) {
    }

    /** True when the doors of a building are still to close (they are closed once, never again). Pure. */
    static boolean closesDoors(boolean doorsRecorded) {
        return !doorsRecorded;
    }

    /** Pure: the doors are done when recorded or just closed, the building when the doors and the signs are. */
    static Progress progress(boolean doorsRecorded, boolean doorsClosedNow, boolean signsDone) {
        boolean doors = doorsRecorded || doorsClosedNow;
        return new Progress(doors, doors && signsDone);
    }

    /**
     * Pure: closes the doors of a building given the block found in the origin cell of each door (null when the cell is out of height).
     * close.test(n) closes the door n and says whether it is closed afterwards. A cell that holds no door counts as closed: the door is
     * gone and there is nothing to close. True when every door is closed.
     */
    static boolean closeDoors(List<String> originBlocks, java.util.function.IntPredicate close) {
        boolean done = true;
        for (int n = 0; n < originBlocks.size(); n++) {
            String id = originBlocks.get(n);
            if (id != null && HouseDoors.isDoor(id) && !close.test(n)) {
                done = false;
            }
        }
        return done;
    }

    /** The door cells then the sign cells of a building. */
    private static List<Vector3i> cells(Work w) {
        List<Vector3i> out = new ArrayList<>(w.doors());
        for (RoomSign s : w.signs()) {
            out.add(s.cell());
        }
        return out;
    }

    /**
     * Progress of the building once all its door and sign cells are loaded (or out of height). Doors not yet recorded are closed, once;
     * recorded doors are left as they are. Each sign cell must hold a room sign: a cell that holds another block is left as it is and
     * retried at the next load, and the building stays incomplete.
     */
    private static Progress handle(World world, ChunkStore store, Work w, boolean doorsRecorded) {
        for (Vector3i c : cells(w)) {
            if (!WorldgenApi.world().outOfHeight(c.y) && !WorldgenApi.world().sectionsLoaded(store, c.x, c.y, c.z, c.x, c.y, c.z)) {
                return progress(doorsRecorded, false, false);
            }
        }
        SectionReader reader = new SectionReader(store);
        boolean doorsDone = true;
        if (closesDoors(doorsRecorded)) {
            // the origin cell of each door is the first of its pair
            List<Vector3i> origins = new ArrayList<>();
            List<String> found = new ArrayList<>();
            for (int n = 0; n < w.doors().size(); n += 2) {
                Vector3i c = w.doors().get(n);
                origins.add(c);
                if (WorldgenApi.world().outOfHeight(c.y)) {
                    found.add(null);
                } else {
                    BlockType t = WorldgenApi.world().typeAt(reader, c.x, c.y, c.z);
                    found.add(t == null ? "Empty" : t.getId());
                }
            }
            doorsDone = closeDoors(found, n -> WorldgenApi.world().closeDoor(world, origins.get(n).x, origins.get(n).y, origins.get(n).z));
        }
        boolean done = true;
        if (!w.signs().isEmpty()) {
            for (RoomSign s : w.signs()) {
                Vector3i c = s.cell();
                if (WorldgenApi.world().outOfHeight(c.y)) {
                    continue;
                }
                BlockType t = WorldgenApi.world().typeAt(reader, c.x, c.y, c.z);
                switch (signAction(t == null ? null : t.getId())) {
                    // a write that fails leaves the building unhandled, retried at the next load
                    case PLACE -> {
                        if (!WorldgenApi.world().setBlock(store, c.x, c.y, c.z, ROOM_SIGN, s.rotation(), SET_NO_PARTICLES)) {
                            done = false;
                        }
                    }
                    case DONE -> {
                    }
                    case WAIT -> done = false;
                }
            }
        }
        return progress(doorsRecorded, doorsDone, done);
    }

    // ---- settlements waiting for their chunks ----

    private record Key(String world, int cx, int cz) {
    }

    /** The settlements whose lodging waits for a chunk, by chunk. Empty when nothing waits: a chunk load then costs one isEmpty. */
    private static final Map<Key, Set<GeneratedVillages.Entry>> PENDING = new ConcurrentHashMap<>();

    /** World start: puts the built settlements whose lodging is not done in the table, under the chunk of each door cell. Never throws. */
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
                List<Work> todo = todo(e, assets);
                if (todo.isEmpty()) {
                    continue;
                }
                for (Work w : todo) {
                    for (Vector3i c : cells(w)) {
                        synchronized (PENDING) {
                            PENDING.computeIfAbsent(new Key(world.getName(), c.x >> 5, c.z >> 5), k -> ConcurrentHashMap.newKeySet()).add(e);
                        }
                    }
                }
                // chunks already loaded fire no event again: one attempt now, the rest waits for chunk loads
                world.execute(() -> pass(world, List.of(e), 0, 0, RETRIES));
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Lodging of %s not watched", world.getName());
            WorldgenApi.telemetry().error("worldgen", ex, null, PHASE);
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
     * Chunk event (any thread, before the chunk is in the store): the settlements waiting on the chunk are handled on the world thread. A
     * pass that finds the chunk not stored yet is queued again a few times. Never throws.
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
            world.scheduleAfter(() -> pass(world, list, cx, cz, 0), RETRY_MS, TimeUnit.MILLISECONDS);
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Lodging of chunk (%d, %d) not handled", cx, cz);
            WorldgenApi.telemetry().error("worldgen", ex, null, PHASE);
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
                world.scheduleAfter(() -> pass(world, list, cx, cz, attempt + 1), RETRY_MS, TimeUnit.MILLISECONDS);
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Lodging of chunk (%d, %d) not handled", cx, cz);
            WorldgenApi.telemetry().error("worldgen", ex, null, PHASE);
        }
    }

    /** True when a door cell of the settlement in the chunk is in a section that is not loaded. */
    private static boolean chunkNotStored(World world, GeneratedVillages.Entry e, int cx, int cz) {
        VillageAssets.Loaded assets = VillageAssets.current();
        if (!assets.usable()) {
            return false;
        }
        ChunkStore store = world.getChunkStore();
        for (Work w : todo(e, assets)) {
            for (Vector3i c : cells(w)) {
                if (c.x >> 5 == cx && c.z >> 5 == cz && !WorldgenApi.world().outOfHeight(c.y)
                        && !WorldgenApi.world().sectionsLoaded(store, c.x, c.y, c.z, c.x, c.y, c.z)) {
                    return true;
                }
            }
        }
        return false;
    }
}
