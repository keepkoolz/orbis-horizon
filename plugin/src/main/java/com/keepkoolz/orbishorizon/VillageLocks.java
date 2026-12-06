package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Lock of the buildings of generated villages, hamlets and trapper cabins, registered by the generation extension through
 * Buildings.lockSettlements and kept in village-locks.json. A building is locked by position: the cells its prefab occupies once turned
 * (VillageLockCells), whatever block the material swaps left there. Each world has a spatial index by 32 x 32 column (Index), so a
 * check costs one map lookup and a bit test per building of the column.
 *
 * Rule (editableFor): a building with an owner may be edited by its owner only. A building without an owner may be edited when the
 * server setting generatedVillagesEditable is on, when its settlement is unlocked (/orbishorizon village unlock) or when it was bought, and by nobody while its owner has put it up for sale. Only breaking and placing are refused (BalloonLockSystems): using a block and talking
 * to an NPC are untouched.
 */
final class VillageLocks {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String FILE_NAME = "village-locks.json";
    /** Radius of the "nearest" settlement of the commands, in blocks, from the player to the closest building origin. */
    static final int NEAREST_RADIUS = 64;
    private static final int CHUNK_SHIFT = 5;

    /** One registered settlement. Its fields change under the class lock only. */
    static final class Settlement {
        final String world;
        final String id;
        volatile UUID worldUuid;
        volatile String name;
        volatile boolean unlocked;
        volatile List<Building> buildings = List.of();
        volatile GeneratedSettlement.Place place;

        Settlement(String world, String id, UUID worldUuid, String name, boolean unlocked) {
            this.world = world;
            this.id = id;
            this.worldUuid = worldUuid;
            this.name = name;
            this.unlocked = unlocked;
        }
    }

    /** The renter of an inn room. */
    record Tenant(UUID uuid, String name) {
    }

    /** A room of a registered building. */
    record RoomRef(Building building, int room) {
    }

    /** A key for a world cell, 21 signed bits per axis. */
    static long cellKey(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    /** One locked building: its prefab, paste origin and rotation, and its optional owner. */
    static final class Building {
        final Settlement settlement;
        final String prefab;
        final int x;
        final int y;
        final int z;
        final Rotation rotation;
        final GeneratedSettlement.Sale sale;
        final List<GeneratedSettlement.Cell> doors;
        final List<GeneratedSettlement.Room> rooms;
        /** The tenant of each rented room, by room index. Changed under the lock of the class. */
        final Map<Integer, Tenant> tenants = new ConcurrentHashMap<>();
        /** One cell per door cell, in the same order: where a player stands inside the door. Empty when no door has one, null for a door without one. */
        final List<GeneratedSettlement.Cell> insides;
        private final java.util.Set<Long> doorKeys;
        volatile UUID owner;
        volatile boolean bought;
        /** The owner put the house up for sale: nobody edits or opens it until it is bought or taken off the market. */
        volatile boolean listed;

        Building(Settlement settlement, String prefab, int x, int y, int z, Rotation rotation, UUID owner) {
            this(settlement, prefab, x, y, z, rotation, owner, null, false);
        }

        Building(Settlement settlement, String prefab, int x, int y, int z, Rotation rotation, UUID owner, GeneratedSettlement.Sale sale,
                boolean bought) {
            this(settlement, prefab, x, y, z, rotation, owner, sale, bought, List.of(), List.of());
        }

        Building(Settlement settlement, String prefab, int x, int y, int z, Rotation rotation, UUID owner, GeneratedSettlement.Sale sale,
                boolean bought, List<GeneratedSettlement.Cell> doors, List<GeneratedSettlement.Room> rooms) {
            this(settlement, prefab, x, y, z, rotation, owner, sale, bought, doors, rooms, List.of());
        }

        Building(Settlement settlement, String prefab, int x, int y, int z, Rotation rotation, UUID owner, GeneratedSettlement.Sale sale,
                boolean bought, List<GeneratedSettlement.Cell> doors, List<GeneratedSettlement.Room> rooms,
                List<GeneratedSettlement.Cell> insides) {
            this.settlement = settlement;
            this.prefab = prefab;
            this.x = x;
            this.y = y;
            this.z = z;
            this.rotation = rotation == null ? Rotation.None : rotation;
            this.owner = owner;
            this.sale = sale;
            this.bought = bought;
            this.doors = doors == null ? List.of() : List.copyOf(doors);
            this.rooms = rooms == null ? List.of() : List.copyOf(rooms);
            // parallel to the doors, or none: a list of another size or without any cell is dropped
            this.insides = insides == null || insides.size() != this.doors.size() || insides.stream().allMatch(java.util.Objects::isNull)
                    ? List.of() : java.util.Collections.unmodifiableList(new ArrayList<>(insides));
            java.util.Set<Long> keys = new java.util.HashSet<>();
            for (GeneratedSettlement.Cell c : this.doors) {
                keys.add(cellKey(c.x(), c.y(), c.z()));
            }
            this.doorKeys = keys;
        }

        /** Whether this world cell is a cell of one of the doors of the building. */
        boolean isDoor(int x, int y, int z) {
            return !doorKeys.isEmpty() && doorKeys.contains(cellKey(x, y, z));
        }

        /** The inside cell of this door cell, null when the cell is no door cell of the building or its door has no inside cell. */
        GeneratedSettlement.Cell insideOf(int x, int y, int z) {
            if (insides.isEmpty()) {
                return null;
            }
            for (int i = 0; i < doors.size(); i++) {
                GeneratedSettlement.Cell c = doors.get(i);
                if (c.x() == x && c.y() == y && c.z() == z) {
                    return insides.get(i);
                }
            }
            return null;
        }

        /** The room whose door holds this cell, -1 when none. */
        int roomOfDoor(int x, int y, int z) {
            for (int i = 0; i < rooms.size(); i++) {
                for (GeneratedSettlement.Cell c : rooms.get(i).door()) {
                    if (c.x() == x && c.y() == y && c.z() == z) {
                        return i;
                    }
                }
            }
            return -1;
        }

        /** The room whose box holds this cell, -1 when none. */
        int roomAt(int x, int y, int z) {
            for (int i = 0; i < rooms.size(); i++) {
                GeneratedSettlement.Room r = rooms.get(i);
                if (x >= r.min().x() && x <= r.max().x() && y >= r.min().y() && y <= r.max().y() && z >= r.min().z() && z <= r.max().z()) {
                    return i;
                }
            }
            return -1;
        }

        /** The room whose sign is on this cell, -1 when none. */
        int roomOfSign(int x, int y, int z) {
            for (int i = 0; i < rooms.size(); i++) {
                GeneratedSettlement.Cell c = rooms.get(i).sign();
                if (c != null && c.x() == x && c.y() == y && c.z() == z) {
                    return i;
                }
            }
            return -1;
        }

        boolean samePlace(String prefab, int x, int y, int z, Rotation rotation) {
            return this.x == x && this.y == y && this.z == z && this.prefab.equals(prefab) && this.rotation == (rotation == null ? Rotation.None : rotation);
        }
    }

    /** True for a building of a witch house (its prefab is under Village/Witch/): the lock texts and the commands name it so. */
    static boolean isWitchHouse(Building b) {
        return b != null && b.prefab.startsWith("Village/Witch/");
    }

    /** The cells of a prefab turned by a rotation, null when the prefab cannot be read. */
    interface CellSource {
        VillageLockCells cells(String prefab, Rotation rotation);
    }

    /** Spatial index of the buildings of one world, by 32 x 32 column. Pure and immutable. */
    static final class Index {
        record Item(Building building, VillageLockCells cells) {
        }

        static final Index EMPTY = new Index(Map.of());
        private final Map<Long, Item[]> byColumn;

        private Index(Map<Long, Item[]> byColumn) {
            this.byColumn = byColumn;
        }

        static Index build(List<Item> items) {
            Map<Long, List<Item>> lists = new HashMap<>();
            for (Item it : items) {
                if (it.cells().isEmpty()) {
                    continue;
                }
                Building b = it.building();
                int x0 = (b.x + it.cells().minX) >> CHUNK_SHIFT;
                int x1 = (b.x + it.cells().maxX) >> CHUNK_SHIFT;
                int z0 = (b.z + it.cells().minZ) >> CHUNK_SHIFT;
                int z1 = (b.z + it.cells().maxZ) >> CHUNK_SHIFT;
                for (int cx = x0; cx <= x1; cx++) {
                    for (int cz = z0; cz <= z1; cz++) {
                        lists.computeIfAbsent(key(cx, cz), k -> new ArrayList<>()).add(it);
                    }
                }
            }
            if (lists.isEmpty()) {
                return EMPTY;
            }
            Map<Long, Item[]> out = new HashMap<>(lists.size() * 2);
            lists.forEach((k, v) -> out.put(k, v.toArray(new Item[0])));
            return new Index(out);
        }

        private static long key(int cx, int cz) {
            return ((long) cx << 32) | (cz & 0xffffffffL);
        }

        /** The building that holds this locked cell, null if none. */
        Building at(int x, int y, int z) {
            Item[] items = byColumn.get(key(x >> CHUNK_SHIFT, z >> CHUNK_SHIFT));
            if (items == null) {
                return null;
            }
            for (Item it : items) {
                Building b = it.building();
                if (it.cells().contains(x - b.x, y - b.y, z - b.z)) {
                    return b;
                }
            }
            return null;
        }

        /** The building whose box holds this position (interior air included), null if none. */
        Building around(int x, int y, int z) {
            Item[] items = byColumn.get(key(x >> CHUNK_SHIFT, z >> CHUNK_SHIFT));
            if (items == null) {
                return null;
            }
            for (Item it : items) {
                Building b = it.building();
                if (it.cells().inBox(x - b.x, y - b.y, z - b.z)) {
                    return b;
                }
            }
            return null;
        }

        /** The building whose sale sign is on this cell, null if none. Every building of the column is tested, whatever its box overlaps. */
        Building saleAt(int x, int y, int z) {
            Item[] items = byColumn.get(key(x >> CHUNK_SHIFT, z >> CHUNK_SHIFT));
            if (items == null) {
                return null;
            }
            for (Item it : items) {
                Building b = it.building();
                if (b.sale != null && b.sale.x() == x && b.sale.y() == y && b.sale.z() == z) {
                    return b;
                }
            }
            return null;
        }

        /** The room whose box holds this cell. Every building of the column is tested, as the air of a room is not a locked cell. */
        RoomRef roomAt(int x, int y, int z) {
            Item[] items = byColumn.get(key(x >> CHUNK_SHIFT, z >> CHUNK_SHIFT));
            if (items == null) {
                return null;
            }
            for (Item it : items) {
                int room = it.building().roomAt(x, y, z);
                if (room >= 0) {
                    return new RoomRef(it.building(), room);
                }
            }
            return null;
        }

        /** The room whose sign is on this cell. */
        RoomRef roomSignAt(int x, int y, int z) {
            Item[] items = byColumn.get(key(x >> CHUNK_SHIFT, z >> CHUNK_SHIFT));
            if (items == null) {
                return null;
            }
            for (Item it : items) {
                int room = it.building().roomOfSign(x, y, z);
                if (room >= 0) {
                    return new RoomRef(it.building(), room);
                }
            }
            return null;
        }

        boolean isEmpty() {
            return byColumn.isEmpty();
        }
    }

    /** The settlements of a world that have a place and a name, and the owner of each station origin. Immutable. */
    record Places(List<Settlement> list, Map<GeneratedSettlement.Origin, Settlement> byStation) {
        static final Places EMPTY = new Places(List.of(), Map.of());
    }

    private static final Map<String, Places> PLACES = new ConcurrentHashMap<>();
    private static final List<Settlement> SETTLEMENTS = new ArrayList<>();
    private static final Map<String, Index> INDEX = new ConcurrentHashMap<>();
    private static final Map<String, int[]> PREFAB_CELLS = new ConcurrentHashMap<>();
    private static final Map<String, VillageLockCells> TURNED = new ConcurrentHashMap<>();
    /** The worlds that have at least one tenant. Rebuilt with the index of a world and changed by rent and giveBack, under the class lock. */
    private static final java.util.Set<String> TENANT_WORLDS = ConcurrentHashMap.newKeySet();
    /** The worlds whose bought houses have been given their owners once (adoptBuyers). Changed under the class lock. */
    private static final java.util.Set<String> BUYERS_ADOPTED = ConcurrentHashMap.newKeySet();
    private static volatile CellSource source = VillageLocks::prefabCells;
    private static volatile Path file;

    private VillageLocks() {
    }

    /**
     * Whether a player may break and place in a building: an owned building by its owner only, whatever the setting and the unlock; a
     * building without an owner when the server setting is on, its settlement is unlocked or the building was bought. A building its
     * owner put up for sale is edited by nobody. player is null for an action without a player. Pure.
     */
    static boolean editableFor(boolean setting, boolean unlocked, boolean bought, boolean listed, UUID owner, UUID player) {
        if (listed) {
            return false;
        }
        if (owner != null) {
            return owner.equals(player);
        }
        return setting || unlocked || bought;
    }

    /** The building that locks this cell against this player, null when the cell is free or the player may edit it. Never throws. */
    static Building lockingBuilding(String world, int x, int y, int z, UUID player) {
        try {
            Index index = indexOf(world);
            if (index.isEmpty()) {
                return null;
            }
            Building b = index.at(x, y, z);
            if (b == null || editableFor(TransitSettings.generatedVillagesEditable(), b.settlement.unlocked, b.bought, b.listed, b.owner, player)) {
                return null;
            }
            return b;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village lock test failed");
            Telemetry.error("village-lock", e, null, "check");
            return null;
        }
    }

    /** The building whose box holds the position (the one a player stands in), null if none. Never throws. */
    static Building buildingAround(String world, int x, int y, int z) {
        try {
            return indexOf(world).around(x, y, z);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village building lookup failed");
            Telemetry.error("village-lock", e, null, "around");
            return null;
        }
    }

    /** The building whose sale sign is on this cell, null if none. Never throws. */
    static Building saleAt(String world, int x, int y, int z) {
        try {
            return indexOf(world).saleAt(x, y, z);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village sale lookup failed");
            Telemetry.error("village-lock", e, null, "sale-at");
            return null;
        }
    }

    /** The building that has a door on this cell, null if none. Never throws. */
    static Building doorAt(String world, int x, int y, int z) {
        try {
            Building b = indexOf(world).at(x, y, z);
            return b != null && b.isDoor(x, y, z) ? b : null;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village door lookup failed");
            Telemetry.error("village-lock", e, null, "door-at");
            return null;
        }
    }

    /** The inn room whose box holds this cell, null if none. Never throws. */
    static RoomRef roomAt(String world, int x, int y, int z) {
        try {
            return indexOf(world).roomAt(x, y, z);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village room lookup failed");
            Telemetry.error("village-lock", e, null, "room-at");
            return null;
        }
    }

    /** The inn room whose sign is on this cell, null if none. Never throws. */
    static RoomRef roomSignAt(String world, int x, int y, int z) {
        try {
            return indexOf(world).roomSignAt(x, y, z);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village room sign lookup failed");
            Telemetry.error("village-lock", e, null, "room-sign-at");
            return null;
        }
    }

    private static Index indexOf(String world) {
        Index index = INDEX.get(world);
        if (index == null) {
            synchronized (VillageLocks.class) {
                index = INDEX.get(world);
                if (index == null) {
                    index = rebuild(world);
                }
            }
        }
        return index;
    }

    /** Builds and stores the index of a world from the registered settlements. Under the class lock. */
    private static Index rebuild(String world) {
        List<Index.Item> items = new ArrayList<>();
        CellSource src = source;
        for (Settlement s : SETTLEMENTS) {
            if (!s.world.equals(world)) {
                continue;
            }
            for (Building b : s.buildings) {
                VillageLockCells cells = src.cells(b.prefab, b.rotation);
                if (cells != null) {
                    items.add(new Index.Item(b, cells));
                }
            }
        }
        Index index = Index.build(items);
        INDEX.put(world, index);
        rebuildPlaces(world);
        recountTenants(world);
        return index;
    }

    /** Records whether the world has a tenant. Under the class lock. */
    private static void recountTenants(String world) {
        boolean any = false;
        for (Settlement s : SETTLEMENTS) {
            if (!s.world.equals(world)) {
                continue;
            }
            for (Building b : s.buildings) {
                any |= !b.tenants.isEmpty();
            }
        }
        if (any) {
            TENANT_WORLDS.add(world);
        } else {
            TENANT_WORLDS.remove(world);
        }
    }

    /** Whether some room of the world has a tenant. A flag read, no lock. */
    static boolean hasTenants(String world) {
        return TENANT_WORLDS.contains(world);
    }

    /** Builds and stores the places snapshot of a world. Under the class lock. */
    private static void rebuildPlaces(String world) {
        List<Settlement> list = new ArrayList<>();
        Map<GeneratedSettlement.Origin, Settlement> byStation = new HashMap<>();
        for (Settlement s : SETTLEMENTS) {
            GeneratedSettlement.Place p = s.place;
            if (!s.world.equals(world) || p == null || s.name == null) {
                continue;
            }
            list.add(s);
            if (p.station() != null) {
                byStation.putIfAbsent(p.station(), s);
            }
        }
        PLACES.put(world, list.isEmpty() ? Places.EMPTY : new Places(List.copyOf(list), Map.copyOf(byStation)));
    }

    /** The settlements of a world that have a place and a name, in registration order. Immutable, read without a lock. */
    static List<Settlement> places(String world) {
        Places p = PLACES.get(world);
        return p == null ? List.of() : p.list();
    }

    /** The settlement whose own station has this origin, null if none. Read without a lock. */
    static Settlement ownerOfStation(String world, int x, int y, int z) {
        Places p = PLACES.get(world);
        return p == null ? null : p.byStation().get(new GeneratedSettlement.Origin(x, y, z));
    }

    /** The place of {@link #places} whose centre is (x, z), null if none. */
    static Settlement placeAt(String world, int x, int z) {
        for (Settlement s : places(world)) {
            GeneratedSettlement.Place p = s.place;
            if (p != null && p.x() == x && p.z() == z) {
                return s;
            }
        }
        return null;
    }

    /** The settlement of this id, null if none. */
    static synchronized Settlement byId(String world, String id) {
        return find(world, id);
    }

    /** The cells of a building prefab with the game's own reading of the prefab, cached per prefab and rotation. Null when unreadable. */
    private static VillageLockCells prefabCells(String prefab, Rotation rotation) {
        String key = prefab + "|" + rotation;
        VillageLockCells turned = TURNED.get(key);
        if (turned != null) {
            return turned;
        }
        int[] cells = PREFAB_CELLS.get(prefab);
        if (cells == null) {
            try {
                Path path = PrefabStore.get().findAssetPrefabPath(prefab);
                if (path == null) {
                    LOGGER.at(Level.WARNING).log("Village building '%s' not locked: prefab not found", prefab);
                    return null;
                }
                List<PastePlan.Raw> raw = WorldPaste.capture(PrefabBufferUtil.getCached(path), Rotation.None, 0L);
                cells = VillageLockCells.lockedCells(raw, id -> Deployables.VILLAGE_MARKERS.contains(WorldPaste.BLOCKS.name(id)));
            } catch (RuntimeException | LinkageError e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Village building '%s' not locked: prefab unreadable", prefab);
                Telemetry.error("village-lock", e, prefab, "prefab");
                return null;
            }
            PREFAB_CELLS.put(prefab, cells);
        }
        turned = VillageLockCells.of(cells, rotation);
        TURNED.put(key, turned);
        return turned;
    }

    /** Test hook: the source of prefab cells. */
    static void setSource(CellSource s) {
        source = s == null ? VillageLocks::prefabCells : s;
        synchronized (VillageLocks.class) {
            INDEX.clear();
        }
    }

    // ---- registration ----

    /**
     * Records or replaces settlements of a world. A settlement already known keeps its unlock and the owners of the buildings at the same
     * place. Saves and rebuilds the index of the world when something changed. Never throws.
     */
    static synchronized void register(String world, UUID worldUuid, List<GeneratedSettlement> list) {
        try {
            boolean changed = false;
            for (GeneratedSettlement g : list) {
                if (g == null || g.id() == null) {
                    continue;
                }
                changed |= put(world, worldUuid, g);
            }
            if (changed) {
                save();
                rebuild(world);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village buildings of %s not locked", world);
            Telemetry.error("village-lock", e, null, "register");
        }
    }

    private static boolean put(String world, UUID worldUuid, GeneratedSettlement g) {
        Settlement old = find(world, g.id());
        Settlement s = old != null ? old : new Settlement(world, g.id(), worldUuid, g.name(), false);
        boolean changed = old == null || !Objects.equals(old.name, g.name()) || (worldUuid != null && !worldUuid.equals(old.worldUuid))
                || !Objects.equals(old.place, g.place());
        List<Building> next = new ArrayList<>(g.buildings().size());
        for (GeneratedSettlement.Building gb : g.buildings()) {
            if (gb == null || gb.prefab() == null) {
                continue;
            }
            UUID owner = null;
            boolean bought = false;
            boolean listed = false;
            Building kept = null;
            for (Building b : s.buildings) {
                if (b.samePlace(gb.prefab(), gb.x(), gb.y(), gb.z(), gb.rotation())) {
                    owner = b.owner;
                    bought = b.bought;
                    listed = b.listed;
                    kept = b;
                    break;
                }
            }
            Building nb = new Building(s, gb.prefab(), gb.x(), gb.y(), gb.z(), gb.rotation(), owner, gb.sale(), bought, gb.doors(), gb.rooms(), gb.insides());
            nb.listed = listed;
            if (kept != null) {
                kept.tenants.forEach((room, t) -> {
                    if (room >= 0 && room < nb.rooms.size()) {
                        nb.tenants.put(room, t);
                    }
                });
            }
            next.add(nb);
        }
        if (!changed) {
            changed = !samePlaces(s.buildings, next);
        }
        if (!changed) {
            return false;
        }
        s.name = g.name();
        s.place = g.place();
        if (worldUuid != null) {
            s.worldUuid = worldUuid;
        }
        s.buildings = List.copyOf(next);
        if (old == null) {
            SETTLEMENTS.add(s);
        }
        return true;
    }

    private static boolean samePlaces(List<Building> a, List<Building> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            Building x = a.get(i);
            if (!b.get(i).samePlace(x.prefab, x.x, x.y, x.z, x.rotation) || !Objects.equals(b.get(i).sale, x.sale)
                    || !b.get(i).doors.equals(x.doors) || !b.get(i).rooms.equals(x.rooms) || !b.get(i).insides.equals(x.insides)) {
                return false;
            }
        }
        return true;
    }

    /** Removes a settlement and its lock. Never throws. */
    static synchronized void forget(String world, String id) {
        try {
            Settlement s = find(world, id);
            if (s != null) {
                SETTLEMENTS.remove(s);
                save();
                rebuild(world);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village lock of %s not removed", id);
            Telemetry.error("village-lock", e, null, "forget");
        }
    }

    /**
     * World start: the settlements recorded under another identity of the world name (the world was deleted and made again) are
     * dropped, the others adopt the identity, then the index is built. Never throws.
     */
    static void prepareWorld(String world, UUID uuid) {
        boolean otherIdentityDropped = false;
        try {
            otherIdentityDropped = prepareLocked(world, uuid);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village locks of %s not prepared", world);
            Telemetry.error("village-lock", e, null, "prepare");
        }
        try {
            adoptBuyers(world, sale -> {
                OwnerSigns.Entry e = OwnerSigns.at(world, sale.x(), sale.y(), sale.z());
                return e == null ? null : e.owner();
            });
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Buyers of %s not adopted", world);
            Telemetry.error("village-lock", e, null, "adopt");
        }
        if (otherIdentityDropped) {
            // outside the class lock: the known settlements have a lock of their own
            try {
                KnownSettlements.get().forgetWorld(world);
                KnownSettlements.get().save();
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Known settlements of %s not forgotten", world);
                Telemetry.error("village-lock", e, null, "forget-known");
            }
        }
    }

    /** The body of prepareWorld under the class lock. True when a record of another identity of the world name was dropped. */
    private static synchronized boolean prepareLocked(String world, UUID uuid) {
        boolean changed = false;
        boolean dropped = false;
        if (uuid != null) {
            for (java.util.Iterator<Settlement> it = SETTLEMENTS.iterator(); it.hasNext(); ) {
                Settlement s = it.next();
                if (!s.world.equals(world)) {
                    continue;
                }
                if (s.worldUuid != null && !uuid.equals(s.worldUuid)) {
                    it.remove();
                    changed = true;
                    dropped = true;
                } else if (s.worldUuid == null) {
                    s.worldUuid = uuid;
                    changed = true;
                }
            }
        }
        if (changed) {
            save();
        }
        rebuild(world);
        return dropped;
    }

    /** World removed: its index goes, the records stay. */
    static void dropWorld(String world) {
        INDEX.remove(world);
        PLACES.remove(world);
    }

    private static Settlement find(String world, String id) {
        for (Settlement s : SETTLEMENTS) {
            if (s.world.equals(world) && s.id.equals(id)) {
                return s;
            }
        }
        return null;
    }

    // ---- commands ----

    /** The settlements of a world, in registration order. */
    static synchronized List<Settlement> settlements(String world) {
        List<Settlement> out = new ArrayList<>();
        for (Settlement s : SETTLEMENTS) {
            if (s.world.equals(world)) {
                out.add(s);
            }
        }
        return out;
    }

    /** The settlement of this name, without case, spaces given as underscores accepted; null if none. A cabin has no name. */
    static synchronized Settlement named(String world, String wanted) {
        if (wanted == null) {
            return null;
        }
        String w = wanted.trim();
        String spaced = w.replace('_', ' ');
        for (Settlement s : SETTLEMENTS) {
            if (s.world.equals(world) && s.name != null && (s.name.equalsIgnoreCase(w) || s.name.equalsIgnoreCase(spaced))) {
                return s;
            }
        }
        return null;
    }

    /** The settlement with a building origin closest to (x, z) in the horizontal plane, within radius blocks; null if none. */
    static synchronized Settlement nearest(String world, double x, double z, int radius) {
        Settlement best = null;
        double bestD = (double) radius * radius;
        for (Settlement s : SETTLEMENTS) {
            if (!s.world.equals(world)) {
                continue;
            }
            for (Building b : s.buildings) {
                double dx = b.x + 0.5 - x;
                double dz = b.z + 0.5 - z;
                double d = dx * dx + dz * dz;
                if (d <= bestD) {
                    bestD = d;
                    best = s;
                }
            }
        }
        return best;
    }

    static synchronized void setUnlocked(Settlement s, boolean unlocked) {
        if (s.unlocked != unlocked) {
            s.unlocked = unlocked;
            save();
        }
    }

    /**
     * Marks a building as bought and gives it to its buyer, who alone may then edit it and, with the doors of the building, open them.
     * The live building of its settlement is the one marked (a registration after the lookup may have replaced the objects), found by
     * place; false when the buyer is null, the settlement is no longer registered, the building is gone or it already was bought. The
     * index holds the building itself, so it is not rebuilt.
     */
    static synchronized boolean markBought(Building b, UUID buyer) {
        Building live = live(b);
        if (buyer == null || live == null || live.bought) {
            return false;
        }
        live.bought = true;
        live.owner = buyer;
        live.listed = false;
        save();
        return true;
    }

    /**
     * Puts the bought house of an owner up for sale: it stays theirs and nobody edits or opens it until it is bought or taken off the
     * market. Checked on the live building under the lock: false when it is gone, has no owner or another one, or is already listed.
     */
    static synchronized boolean list(Building b, UUID owner) {
        Building live = live(b);
        if (owner == null || live == null || live.listed || !owner.equals(live.owner)) {
            return false;
        }
        live.listed = true;
        save();
        return true;
    }

    /** Takes a house off the market for its owner. False when the building is gone, listed no more or owned by another. */
    static synchronized boolean unlist(Building b, UUID owner) {
        Building live = live(b);
        if (owner == null || live == null || !live.listed || !owner.equals(live.owner)) {
            return false;
        }
        live.listed = false;
        save();
        return true;
    }

    /**
     * Gives a listed house from its seller to its buyer, in one write. False when the building is gone, is not listed, is not the seller's,
     * or the buyer is null or the seller.
     */
    static synchronized boolean sellListed(Building b, UUID seller, UUID buyer) {
        Building live = live(b);
        if (seller == null || buyer == null || buyer.equals(seller) || live == null || !live.listed || !seller.equals(live.owner)) {
            return false;
        }
        live.owner = buyer;
        live.bought = true;
        live.listed = false;
        save();
        return true;
    }

    /**
     * Gives an owner to the buildings bought before purchases recorded their buyer: a bought building without an owner takes the owner
     * of its sale sign, when signOwner knows one. Returns the number of buildings that received an owner. A world is adopted once: the
     * first run is recorded in the file and the next ones do nothing, so a sign placed later never claims a house.
     */
    static synchronized int adoptBuyers(String world, java.util.function.Function<GeneratedSettlement.Sale, UUID> signOwner) {
        if (BUYERS_ADOPTED.contains(world)) {
            return 0;
        }
        int adopted = 0;
        for (Settlement s : SETTLEMENTS) {
            if (!s.world.equals(world)) {
                continue;
            }
            for (Building b : s.buildings) {
                if (!b.bought || b.owner != null || b.sale == null) {
                    continue;
                }
                UUID owner = signOwner.apply(b.sale);
                if (owner != null) {
                    b.owner = owner;
                    adopted++;
                }
            }
        }
        BUYERS_ADOPTED.add(world);
        save();
        return adopted;
    }

    /** The live building of a registered settlement at the place of b (a registration after a lookup may have replaced the objects), null if gone. */
    private static Building live(Building b) {
        if (b == null || !SETTLEMENTS.contains(b.settlement)) {
            return null;
        }
        for (Building c : b.settlement.buildings) {
            if (c.samePlace(b.prefab, b.x, b.y, b.z, b.rotation)) {
                return c;
            }
        }
        return null;
    }

    /** The tenant of a room, null when it is free or out of range. */
    static Tenant tenantOf(Building b, int room) {
        return b == null ? null : b.tenants.get(room);
    }

    /**
     * Rents a room: false when the room is out of range or already rented, or when the player already rents a room of this building (one
     * per inn). The live building is the one changed.
     */
    static synchronized boolean rent(Building b, int room, UUID uuid, String name) {
        Building live = live(b);
        if (live == null || uuid == null || room < 0 || room >= live.rooms.size() || live.tenants.containsKey(room) || hasRoomIn(live, uuid)) {
            return false;
        }
        live.tenants.put(room, new Tenant(uuid, name));
        recountTenants(live.settlement.world);
        save();
        return true;
    }

    /** Gives a room back: false when it has no tenant or the tenant is another player. */
    static synchronized boolean giveBack(Building b, int room, UUID uuid) {
        Building live = live(b);
        if (live == null || uuid == null) {
            return false;
        }
        Tenant t = live.tenants.get(room);
        if (t == null || !uuid.equals(t.uuid())) {
            return false;
        }
        live.tenants.remove(room);
        recountTenants(live.settlement.world);
        save();
        return true;
    }

    /** Whether the player rents a room of this building. */
    static boolean hasRoomIn(Building b, UUID uuid) {
        if (b == null || uuid == null) {
            return false;
        }
        for (Tenant t : b.tenants.values()) {
            if (uuid.equals(t.uuid())) {
                return true;
            }
        }
        return false;
    }

    static synchronized void setOwner(Building b, UUID owner) {
        if (!Objects.equals(b.owner, owner)) {
            b.owner = owner;
            b.listed = false;
            save();
        }
    }

    /** True for a settlement without a name (a trapper cabin): messages name it by its position. */
    static boolean isCabin(Settlement s) {
        return s.name == null;
    }

    // ---- file ----

    /** Reads village-locks.json. Missing: empty. Unreadable: empty, the file kept as .bad. */
    static synchronized void init(Path dataDir) {
        flush();
        file = dataDir.resolve(FILE_NAME);
        SETTLEMENTS.clear();
        INDEX.clear();
        PLACES.clear();
        TENANT_WORLDS.clear();
        BUYERS_ADOPTED.clear();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            int skipped = 0;
            for (BsonValue v : doc.getArray("settlements", new BsonArray())) {
                try {
                    Settlement s = readSettlement(v.asDocument());
                    if (find(s.world, s.id) == null) {
                        SETTLEMENTS.add(s);
                    }
                } catch (RuntimeException e) {
                    skipped++;
                    LOGGER.at(Level.WARNING).withCause(e).log("%s: a malformed settlement record is skipped", FILE_NAME);
                    Telemetry.error("village-lock", e, null, "load-record");
                }
            }
            for (String w : worldsOfSettlements()) {
                rebuildPlaces(w);
                recountTenants(w);
            }
            for (BsonValue v : doc.getArray("buyersAdopted", new BsonArray())) {
                if (v.isString()) {
                    BUYERS_ADOPTED.add(v.asString().getValue());
                }
            }
            if (skipped > 0) {
                try {
                    Files.copy(file, file.resolveSibling(FILE_NAME + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e2) {
                    LOGGER.at(Level.WARNING).withCause(e2).log("Cannot copy %s to .bad", FILE_NAME);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("%s unreadable, no village lock", FILE_NAME);
            Telemetry.error("village-lock", e, null, "load");
            SETTLEMENTS.clear();
            PLACES.clear();
            TENANT_WORLDS.clear();
            BUYERS_ADOPTED.clear();
            try {
                Files.move(file, file.resolveSibling(FILE_NAME + ".bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                LOGGER.at(Level.WARNING).withCause(e2).log("Cannot rename %s to .bad", FILE_NAME);
            }
        }
    }

    private static java.util.Set<String> worldsOfSettlements() {
        java.util.Set<String> worlds = new java.util.LinkedHashSet<>();
        for (Settlement s : SETTLEMENTS) {
            worlds.add(s.world);
        }
        return worlds;
    }

    /** The place of a record, null when absent or incomplete: a secondary field never costs the locks of the settlement. */
    private static GeneratedSettlement.Place readPlace(BsonDocument d) {
        try {
            if (!d.containsKey("place") || !d.get("place").isDocument()) {
                return null;
            }
            BsonDocument pd = d.getDocument("place");
            GeneratedSettlement.Origin station = null;
            if (pd.containsKey("station") && pd.get("station").isDocument()) {
                BsonDocument sd = pd.getDocument("station");
                station = new GeneratedSettlement.Origin(sd.getNumber("x").intValue(), sd.getNumber("y").intValue(), sd.getNumber("z").intValue());
            }
            return new GeneratedSettlement.Place(pd.getString("kind").getValue(), pd.getNumber("x").intValue(), pd.getNumber("y").intValue(),
                    pd.getNumber("z").intValue(), pd.getNumber("radius").intValue(), station);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Incomplete place in %s ignored", FILE_NAME);
            return null;
        }
    }

    private static GeneratedSettlement.Cell readCell(BsonDocument d) {
        return new GeneratedSettlement.Cell(d.getNumber("x").intValue(), d.getNumber("y").intValue(), d.getNumber("z").intValue());
    }

    private static BsonDocument cellDoc(GeneratedSettlement.Cell c) {
        BsonDocument d = new BsonDocument();
        d.put("x", new BsonInt32(c.x()));
        d.put("y", new BsonInt32(c.y()));
        d.put("z", new BsonInt32(c.z()));
        return d;
    }

    private static Settlement readSettlement(BsonDocument d) {
        String world = d.getString("world").getValue();
        String id = d.getString("id").getValue();
        UUID uuid = d.containsKey("worldUuid") ? UUID.fromString(d.getString("worldUuid").getValue()) : null;
        String name = d.containsKey("name") && d.get("name").isString() ? d.getString("name").getValue() : null;
        boolean unlocked = d.containsKey("unlocked") && d.get("unlocked").isBoolean() && d.getBoolean("unlocked").getValue();
        Settlement s = new Settlement(world, id, uuid, name, unlocked);
        List<Building> buildings = new ArrayList<>();
        for (BsonValue bv : d.getArray("buildings", new BsonArray())) {
            BsonDocument bd = bv.asDocument();
            Rotation rot = Rotation.valueOf(bd.getString("rotation", new BsonString("None")).getValue());
            UUID owner = bd.containsKey("owner") ? UUID.fromString(bd.getString("owner").getValue()) : null;
            GeneratedSettlement.Sale sale = null;
            if (bd.containsKey("sale") && bd.get("sale").isDocument()) {
                BsonDocument sd = bd.getDocument("sale");
                sale = new GeneratedSettlement.Sale(sd.getNumber("price").intValue(), sd.getNumber("x").intValue(), sd.getNumber("y").intValue(),
                        sd.getNumber("z").intValue(), sd.containsKey("resident") && sd.get("resident").isBoolean() && sd.getBoolean("resident").getValue());
            }
            boolean bought = bd.containsKey("bought") && bd.get("bought").isBoolean() && bd.getBoolean("bought").getValue();
            List<GeneratedSettlement.Cell> doors = new ArrayList<>();
            List<GeneratedSettlement.Cell> insides = new ArrayList<>();
            for (BsonValue v : bd.getArray("doors", new BsonArray())) {
                BsonDocument dd = v.asDocument();
                doors.add(readCell(dd));
                insides.add(dd.containsKey("inside") && dd.get("inside").isDocument() ? readCell(dd.getDocument("inside")) : null);
            }
            List<GeneratedSettlement.Room> rooms = new ArrayList<>();
            for (BsonValue v : bd.getArray("rooms", new BsonArray())) {
                BsonDocument rd = v.asDocument();
                List<GeneratedSettlement.Cell> rdoor = new ArrayList<>();
                for (BsonValue dv : rd.getArray("door", new BsonArray())) {
                    rdoor.add(readCell(dv.asDocument()));
                }
                GeneratedSettlement.Cell sign = rd.containsKey("sign") && rd.get("sign").isDocument() ? readCell(rd.getDocument("sign")) : null;
                int signRotation = rd.containsKey("rotation") && rd.get("rotation").isNumber() ? rd.getNumber("rotation").intValue() : 0;
                rooms.add(new GeneratedSettlement.Room(readCell(rd.getDocument("min")), readCell(rd.getDocument("max")), rdoor, sign, signRotation));
            }
            // the doors of the rooms are written with the rooms only: the doors of the building are the written ones and those
            java.util.Set<GeneratedSettlement.Cell> known = new java.util.HashSet<>(doors);
            for (GeneratedSettlement.Room r : rooms) {
                for (GeneratedSettlement.Cell c : r.door()) {
                    if (known.add(c)) {
                        doors.add(c);
                        insides.add(null);
                    }
                }
            }
            Building nb = new Building(s, bd.getString("prefab").getValue(), bd.getNumber("x").intValue(), bd.getNumber("y").intValue(),
                    bd.getNumber("z").intValue(), rot, owner, sale, bought, doors, rooms, insides);
            nb.listed = bd.containsKey("listed") && bd.get("listed").isBoolean() && bd.getBoolean("listed").getValue();
            for (BsonValue v : bd.getArray("tenants", new BsonArray())) {
                BsonDocument td = v.asDocument();
                nb.tenants.put(td.getNumber("room").intValue(), new Tenant(UUID.fromString(td.getString("uuid").getValue()),
                        td.containsKey("name") && td.get("name").isString() ? td.getString("name").getValue() : null));
            }
            buildings.add(nb);
        }
        s.buildings = List.copyOf(buildings);
        s.place = readPlace(d);
        return s;
    }

    // ---- writer: the text is prepared under the lock of the registry, the disk write runs on a thread of its own ----

    private static final Object WRITE_LOCK = new Object();
    private static Path pendingFile;
    private static String pendingText;
    private static boolean writing;
    private static Thread writer;
    private static final long IDLE_MS = 2_000;

    private static void enqueue(Path f, String text) {
        synchronized (WRITE_LOCK) {
            pendingFile = f;
            pendingText = text;
            if (writer == null || !writer.isAlive()) {
                writer = new Thread(VillageLocks::drain, "OrbisHorizon-VillageLocks-Save");
                writer.setDaemon(false);
                writer.start();
            }
            WRITE_LOCK.notifyAll();
        }
    }

    private static void drain() {
        while (true) {
            Path f;
            String text;
            synchronized (WRITE_LOCK) {
                writing = false;
                WRITE_LOCK.notifyAll();
                if (pendingText == null) {
                    try {
                        WRITE_LOCK.wait(IDLE_MS);
                    } catch (InterruptedException e) {
                        writer = null;
                        return;
                    }
                    if (pendingText == null) {
                        writer = null;
                        return;
                    }
                }
                f = pendingFile;
                text = pendingText;
                pendingText = null;
                writing = true;
            }
            writeNow(f, text);
        }
    }

    /** Waits until the text handed so far is written (5 s at most). Called when the extension stops and before a read. Never throws. */
    static void flush() {
        try {
            long end = System.currentTimeMillis() + 5_000;
            synchronized (WRITE_LOCK) {
                while (pendingText != null || writing) {
                    long left = end - System.currentTimeMillis();
                    if (left <= 0) {
                        LOGGER.at(Level.WARNING).log("%s not written within 5000 ms", FILE_NAME);
                        return;
                    }
                    WRITE_LOCK.wait(left);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("%s not written", FILE_NAME);
        }
    }

    private static void writeNow(Path f, String text) {
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(FILE_NAME + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write %s", FILE_NAME);
            Telemetry.error("village-lock", e, null, "save");
        }
    }

    /** Called with the registry lock held: builds the text, then hands it to the writer. */
    private static void save() {
        Path f = file;
        if (f == null) {
            return;
        }
        try {
            BsonArray arr = new BsonArray();
            for (Settlement s : SETTLEMENTS) {
                BsonDocument d = new BsonDocument();
                d.put("world", new BsonString(s.world));
                d.put("id", new BsonString(s.id));
                if (s.worldUuid != null) d.put("worldUuid", new BsonString(s.worldUuid.toString()));
                if (s.name != null) d.put("name", new BsonString(s.name));
                if (s.unlocked) d.put("unlocked", new BsonBoolean(true));
                BsonArray buildings = new BsonArray();
                for (Building b : s.buildings) {
                    BsonDocument bd = new BsonDocument();
                    bd.put("prefab", new BsonString(b.prefab));
                    bd.put("x", new BsonInt32(b.x));
                    bd.put("y", new BsonInt32(b.y));
                    bd.put("z", new BsonInt32(b.z));
                    bd.put("rotation", new BsonString(b.rotation.name()));
                    if (b.owner != null) bd.put("owner", new BsonString(b.owner.toString()));
                    if (b.sale != null) {
                        BsonDocument sd = new BsonDocument();
                        sd.put("price", new BsonInt32(b.sale.price()));
                        sd.put("x", new BsonInt32(b.sale.x()));
                        sd.put("y", new BsonInt32(b.sale.y()));
                        sd.put("z", new BsonInt32(b.sale.z()));
                        if (b.sale.resident()) sd.put("resident", new BsonBoolean(true));
                        bd.put("sale", sd);
                    }
                    if (b.bought) bd.put("bought", new BsonBoolean(true));
                    if (b.listed) bd.put("listed", new BsonBoolean(true));
                    // the doors of the rooms are in the rooms: written once
                    java.util.Set<GeneratedSettlement.Cell> roomDoors = new java.util.HashSet<>();
                    for (GeneratedSettlement.Room r : b.rooms) roomDoors.addAll(r.door());
                    BsonArray da = new BsonArray();
                    for (int i = 0; i < b.doors.size(); i++) {
                        GeneratedSettlement.Cell c = b.doors.get(i);
                        if (roomDoors.contains(c)) {
                            continue;
                        }
                        BsonDocument dd = cellDoc(c);
                        GeneratedSettlement.Cell inside = b.insides.isEmpty() ? null : b.insides.get(i);
                        if (inside != null) dd.put("inside", cellDoc(inside));
                        da.add(dd);
                    }
                    if (!da.isEmpty()) {
                        bd.put("doors", da);
                    }
                    if (!b.rooms.isEmpty()) {
                        BsonArray ra = new BsonArray();
                        for (GeneratedSettlement.Room r : b.rooms) {
                            BsonDocument rd = new BsonDocument();
                            rd.put("min", cellDoc(r.min()));
                            rd.put("max", cellDoc(r.max()));
                            BsonArray rdoor = new BsonArray();
                            for (GeneratedSettlement.Cell c : r.door()) rdoor.add(cellDoc(c));
                            rd.put("door", rdoor);
                            if (r.sign() != null) rd.put("sign", cellDoc(r.sign()));
                            rd.put("rotation", new BsonInt32(r.signRotation()));
                            ra.add(rd);
                        }
                        bd.put("rooms", ra);
                    }
                    if (!b.tenants.isEmpty()) {
                        BsonArray ta = new BsonArray();
                        b.tenants.forEach((room, t) -> {
                            BsonDocument td = new BsonDocument();
                            td.put("room", new BsonInt32(room));
                            td.put("uuid", new BsonString(t.uuid().toString()));
                            if (t.name() != null) td.put("name", new BsonString(t.name()));
                            ta.add(td);
                        });
                        bd.put("tenants", ta);
                    }
                    buildings.add(bd);
                }
                d.put("buildings", buildings);
                GeneratedSettlement.Place p = s.place;
                if (p != null) {
                    BsonDocument pd = new BsonDocument();
                    pd.put("kind", new BsonString(p.kind()));
                    pd.put("x", new BsonInt32(p.x()));
                    pd.put("y", new BsonInt32(p.y()));
                    pd.put("z", new BsonInt32(p.z()));
                    pd.put("radius", new BsonInt32(p.radius()));
                    if (p.station() != null) {
                        BsonDocument sd = new BsonDocument();
                        sd.put("x", new BsonInt32(p.station().x()));
                        sd.put("y", new BsonInt32(p.station().y()));
                        sd.put("z", new BsonInt32(p.station().z()));
                        pd.put("station", sd);
                    }
                    d.put("place", pd);
                }
                arr.add(d);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("version", new BsonInt32(1));
            doc.put("settlements", arr);
            if (!BUYERS_ADOPTED.isEmpty()) {
                BsonArray adopted = new BsonArray();
                for (String w : new java.util.TreeSet<>(BUYERS_ADOPTED)) adopted.add(new BsonString(w));
                doc.put("buyersAdopted", adopted);
            }
            enqueue(f, doc.toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write %s", FILE_NAME);
            Telemetry.error("village-lock", e, null, "save");
        }
    }
}
