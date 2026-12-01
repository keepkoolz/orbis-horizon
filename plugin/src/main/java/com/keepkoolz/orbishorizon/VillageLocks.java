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
 * server setting generatedVillagesEditable is on, when its settlement is unlocked (/orbishorizon village unlock) or when it was bought. Only breaking and placing are refused (BalloonLockSystems): using a block and talking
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

        Settlement(String world, String id, UUID worldUuid, String name, boolean unlocked) {
            this.world = world;
            this.id = id;
            this.worldUuid = worldUuid;
            this.name = name;
            this.unlocked = unlocked;
        }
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
        volatile UUID owner;
        volatile boolean bought;

        Building(Settlement settlement, String prefab, int x, int y, int z, Rotation rotation, UUID owner) {
            this(settlement, prefab, x, y, z, rotation, owner, null, false);
        }

        Building(Settlement settlement, String prefab, int x, int y, int z, Rotation rotation, UUID owner, GeneratedSettlement.Sale sale,
                boolean bought) {
            this.settlement = settlement;
            this.prefab = prefab;
            this.x = x;
            this.y = y;
            this.z = z;
            this.rotation = rotation == null ? Rotation.None : rotation;
            this.owner = owner;
            this.sale = sale;
            this.bought = bought;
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

        boolean isEmpty() {
            return byColumn.isEmpty();
        }
    }

    private static final List<Settlement> SETTLEMENTS = new ArrayList<>();
    private static final Map<String, Index> INDEX = new ConcurrentHashMap<>();
    private static final Map<String, int[]> PREFAB_CELLS = new ConcurrentHashMap<>();
    private static final Map<String, VillageLockCells> TURNED = new ConcurrentHashMap<>();
    private static volatile CellSource source = VillageLocks::prefabCells;
    private static volatile Path file;

    private VillageLocks() {
    }

    /**
     * Whether a player may break and place in a building: an owned building by its owner only, whatever the setting and the unlock; a
     * building without an owner when the server setting is on, its settlement is unlocked or the building was bought. player is null
     * for an action without a player. Pure.
     */
    static boolean editableFor(boolean setting, boolean unlocked, boolean bought, UUID owner, UUID player) {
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
            if (b == null || editableFor(TransitSettings.generatedVillagesEditable(), b.settlement.unlocked, b.bought, b.owner, player)) {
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
        return index;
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
        boolean changed = old == null || !Objects.equals(old.name, g.name()) || (worldUuid != null && !worldUuid.equals(old.worldUuid));
        List<Building> next = new ArrayList<>(g.buildings().size());
        for (GeneratedSettlement.Building gb : g.buildings()) {
            if (gb == null || gb.prefab() == null) {
                continue;
            }
            UUID owner = null;
            boolean bought = false;
            for (Building b : s.buildings) {
                if (b.samePlace(gb.prefab(), gb.x(), gb.y(), gb.z(), gb.rotation())) {
                    owner = b.owner;
                    bought = b.bought;
                    break;
                }
            }
            next.add(new Building(s, gb.prefab(), gb.x(), gb.y(), gb.z(), gb.rotation(), owner, gb.sale(), bought));
        }
        if (!changed) {
            changed = !samePlaces(s.buildings, next);
        }
        if (!changed) {
            return false;
        }
        s.name = g.name();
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
            if (!b.get(i).samePlace(x.prefab, x.x, x.y, x.z, x.rotation) || !Objects.equals(b.get(i).sale, x.sale)) {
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
    static synchronized void prepareWorld(String world, UUID uuid) {
        try {
            boolean changed = false;
            if (uuid != null) {
                for (java.util.Iterator<Settlement> it = SETTLEMENTS.iterator(); it.hasNext(); ) {
                    Settlement s = it.next();
                    if (!s.world.equals(world)) {
                        continue;
                    }
                    if (s.worldUuid != null && !uuid.equals(s.worldUuid)) {
                        it.remove();
                        changed = true;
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
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Village locks of %s not prepared", world);
            Telemetry.error("village-lock", e, null, "prepare");
        }
    }

    /** World removed: its index goes, the records stay. */
    static void dropWorld(String world) {
        INDEX.remove(world);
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
     * Marks a building as bought, which opens it to everyone. The live building of its settlement is the one marked (a registration
     * after the lookup may have replaced the objects), found by place; false when the settlement is no longer registered, the building
     * is gone or it already was bought. The index holds the building itself, so it is not rebuilt.
     */
    static synchronized boolean markBought(Building b) {
        if (b == null || !SETTLEMENTS.contains(b.settlement)) {
            return false;
        }
        Building live = null;
        for (Building c : b.settlement.buildings) {
            if (c.samePlace(b.prefab, b.x, b.y, b.z, b.rotation)) {
                live = c;
                break;
            }
        }
        if (live == null || live.bought) {
            return false;
        }
        live.bought = true;
        save();
        return true;
    }

    static synchronized void setOwner(Building b, UUID owner) {
        if (!Objects.equals(b.owner, owner)) {
            b.owner = owner;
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
            try {
                Files.move(file, file.resolveSibling(FILE_NAME + ".bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                LOGGER.at(Level.WARNING).withCause(e2).log("Cannot rename %s to .bad", FILE_NAME);
            }
        }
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
            buildings.add(new Building(s, bd.getString("prefab").getValue(), bd.getNumber("x").intValue(), bd.getNumber("y").intValue(),
                    bd.getNumber("z").intValue(), rot, owner, sale, bought));
        }
        s.buildings = List.copyOf(buildings);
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
                    buildings.add(bd);
                }
                d.put("buildings", buildings);
                arr.add(d);
            }
            BsonDocument doc = new BsonDocument();
            doc.put("version", new BsonInt32(1));
            doc.put("settlements", arr);
            enqueue(f, doc.toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot write %s", FILE_NAME);
            Telemetry.error("village-lock", e, null, "save");
        }
    }
}
