package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;

import org.joml.Vector3d;
import org.joml.Vector3i;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Owner signs of village houses. The sign of a player (Orbis_Village_Sign_Owner_Player) is put where the for sale sign was once the house is
 * bought. It is registered by position in owner-signs.json (world, cell, owner, name) and its item carries the owner in its metadata, so
 * that only that player can break it (and get the item back) or place it. The sign of a villager (Orbis_Village_Sign_Owner_Villager) is
 * never registered and never placed by a player: using it names the villager that lives in the house.
 *
 * The registry text is prepared under the lock and written by {@link BackgroundJsonFile}. Everything that touches blocks runs on the world thread.
 */
final class OwnerSigns {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String FILE_NAME = "owner-signs.json";
    static final String PLAYER_ID = "Orbis_Village_Sign_Owner_Player";
    static final String VILLAGER_ID = "Orbis_Village_Sign_Owner_Villager";
    /** Metadata of the sign item: the owner as text, and the name shown with it. */
    static final String META_OWNER = "OrbisOwner";
    static final String META_NAME = "OrbisOwnerName";
    private static final int SET_BLOCK_NO_PARTICLES = 4;
    private static final long MESSAGE_INTERVAL_MS = 2000;

    /** Owner and name of a registered sign. */
    record Entry(UUID owner, String name) {
    }

    private static final Map<String, Entry> SIGNS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_MESSAGE = new ConcurrentHashMap<>();
    private static BackgroundJsonFile writer;

    private OwnerSigns() {
    }

    // ---- pure rules ----

    /** Only the owner breaks the sign of a player, never an entity without a player. */
    static boolean mayBreak(UUID owner, UUID actor) {
        return owner != null && owner.equals(actor);
    }

    /** Only the sign of a player carrying its placer as owner is placed, never the sign of a villager. */
    static boolean mayPlace(String blockId, UUID metaOwner, UUID placer) {
        return PLAYER_ID.equals(blockId) && metaOwner != null && metaOwner.equals(placer);
    }

    static boolean isSignItem(String id) {
        return PLAYER_ID.equals(id) || VILLAGER_ID.equals(id);
    }

    static boolean isPlayerSign(BlockType type) {
        return type != null && PLAYER_ID.equals(type.getId());
    }

    /** True when a message may be sent to this player now: one every two seconds. */
    static boolean speakAllowed(UUID player, long now) {
        Long last = LAST_MESSAGE.get(player);
        if (last != null && now - last < MESSAGE_INTERVAL_MS) {
            return false;
        }
        LAST_MESSAGE.put(player, now);
        return true;
    }

    static void resetRate() {
        LAST_MESSAGE.clear();
    }

    /** Sends a refusal to the player unless one was sent less than two seconds ago. */
    static void tell(PlayerRef player, String key) {
        if (player != null && speakAllowed(player.getUuid(), System.currentTimeMillis())) {
            player.sendMessage(Texts.t(key));
        }
    }

    // ---- item ----

    /** The metadata that makes a sign a player's: the owner as text and the name. */
    static BsonDocument ownerMetadata(UUID owner, String name) {
        return new BsonDocument(META_OWNER, new BsonString(owner.toString())).append(META_NAME, new BsonString(name == null ? "" : name));
    }

    /** The sign item of a player: one piece, the owner and the name in its metadata, and a display name "Sign of ...". */
    static ItemStack signItem(UUID owner, String name) {
        BsonDocument meta = ownerMetadata(owner, name);
        ItemDisplayMetadata display = new ItemDisplayMetadata(Texts.t("village.owner.sign.item").param("name", meta.getString(META_NAME).getValue()), null);
        return new ItemStack(PLAYER_ID, 1, meta).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    /** Owner written in the metadata of a stack, null when absent or not a UUID. */
    static UUID ownerOf(ItemStack stack) {
        return ownerOf(stack == null ? null : stack.getMetadata());
    }

    static UUID ownerOf(BsonDocument meta) {
        try {
            if (meta == null || !meta.containsKey(META_OWNER) || !meta.get(META_OWNER).isString()) {
                return null;
            }
            return UUID.fromString(meta.getString(META_OWNER).getValue());
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String nameOf(ItemStack stack) {
        return nameOf(stack == null ? null : stack.getMetadata());
    }

    static String nameOf(BsonDocument meta) {
        if (meta == null || !meta.containsKey(META_NAME) || !meta.get(META_NAME).isString()) {
            return "";
        }
        return meta.getString(META_NAME).getValue();
    }

    // ---- registry ----

    private static String key(String world, int x, int y, int z) {
        return world + "|" + x + "|" + y + "|" + z;
    }

    static Entry at(String world, int x, int y, int z) {
        return SIGNS.get(key(world, x, y, z));
    }

    static void put(String world, int x, int y, int z, UUID owner, String name) {
        SIGNS.put(key(world, x, y, z), new Entry(owner, name == null ? "" : name));
        save();
    }

    static Entry remove(String world, int x, int y, int z) {
        Entry e = SIGNS.remove(key(world, x, y, z));
        if (e != null) {
            save();
        }
        return e;
    }

    /**
     * The entry of a cell that still carries the sign of a player. An entry whose cell holds another block is removed. A section that is not
     * loaded keeps the entry. World thread.
     */
    static Entry liveAt(World world, int x, int y, int z) {
        Entry e = at(world.getName(), x, y, z);
        if (e == null) {
            return null;
        }
        try {
            BlockType type = SectionBlocks.typeAt(new SectionReader(world.getChunkStore()), x, y, z);
            if (type != null && !PLAYER_ID.equals(type.getId())) {
                remove(world.getName(), x, y, z);
                return null;
            }
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Owner sign cell not read");
            Telemetry.error("owner-sign", ex, null, "live");
        }
        return e;
    }

    /** Reads owner-signs.json. Missing: empty. A malformed record is skipped and the file copied as .bad. Unreadable: empty, copied as .bad. */
    static synchronized void init(Path dataDir) {
        flush();
        SIGNS.clear();
        Path file = dataDir.resolve(FILE_NAME);
        writer = new BackgroundJsonFile(file, "OrbisHorizon-OwnerSigns-Save");
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            BsonDocument doc = BsonDocument.parse(Files.readString(file, StandardCharsets.UTF_8));
            int skipped = 0;
            for (BsonValue v : doc.getArray("signs", new BsonArray())) {
                try {
                    BsonDocument d = v.asDocument();
                    SIGNS.put(key(d.getString("world").getValue(), d.getNumber("x").intValue(), d.getNumber("y").intValue(), d.getNumber("z").intValue()),
                            new Entry(UUID.fromString(d.getString("owner").getValue()), d.getString("name", new BsonString("")).getValue()));
                } catch (RuntimeException e) {
                    skipped++;
                    LOGGER.at(Level.WARNING).withCause(e).log("%s: a malformed record is skipped", FILE_NAME);
                    Telemetry.error("owner-sign", e, null, "load-record");
                }
            }
            if (skipped > 0) {
                BackgroundJsonFile.keepUnreadable(file);
            }
        } catch (java.io.IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("%s unreadable, no owner sign", FILE_NAME);
            Telemetry.error("owner-sign", e, null, "load");
            SIGNS.clear();
            BackgroundJsonFile.keepUnreadable(file);
        }
    }

    static void flush() {
        BackgroundJsonFile w = writer;
        if (w != null) {
            w.flush();
        }
    }

    private static synchronized void save() {
        BackgroundJsonFile w = writer;
        if (w == null) {
            return;
        }
        try {
            BsonArray list = new BsonArray();
            for (Map.Entry<String, Entry> e : SIGNS.entrySet()) {
                String[] p = e.getKey().split("\\|");
                int n = p.length;
                StringBuilder world = new StringBuilder(p[0]);
                for (int i = 1; i < n - 3; i++) {
                    world.append('|').append(p[i]);
                }
                list.add(new BsonDocument("world", new BsonString(world.toString()))
                        .append("x", new BsonInt32(Integer.parseInt(p[n - 3])))
                        .append("y", new BsonInt32(Integer.parseInt(p[n - 2])))
                        .append("z", new BsonInt32(Integer.parseInt(p[n - 1])))
                        .append("owner", new BsonString(e.getValue().owner().toString()))
                        .append("name", new BsonString(e.getValue().name())));
            }
            w.enqueue(new BsonDocument("signs", list).toJson());
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot prepare %s", FILE_NAME);
            Telemetry.error("owner-sign", e, null, "save");
        }
    }

    // ---- world thread ----

    /**
     * Puts the sign of the player where the for sale sign of a house stood, turned as the block now there, and registers it. False when the
     * sections are not loaded or the block cannot be set. World thread.
     */
    static boolean placePlayerSign(World world, GeneratedSettlement.Sale sale, int rotation, UUID owner, String name) {
        try {
            ChunkStore chunks = world.getChunkStore();
            if (!SectionBlocks.sectionsLoaded(chunks, sale.x(), sale.y(), sale.z(), sale.x(), sale.y(), sale.z())) {
                return false;
            }
            if (!SectionBlocks.setAt(chunks, sale.x(), sale.y(), sale.z(), PLAYER_ID, rotation, SET_BLOCK_NO_PARTICLES)) {
                return false;
            }
            put(world.getName(), sale.x(), sale.y(), sale.z(), owner, name);
            return true;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Owner sign not placed");
            Telemetry.error("owner-sign", e, null, "place");
            return false;
        }
    }

    /**
     * A player broke a player sign: the block is removed first, then the item is given with its metadata. When the inventory cannot take it
     * the block is put back as it was and the entry is kept. The owner on record is the one served. A sign with no entry (never registered) is
     * served to the breaker, in his name. World thread.
     */
    static void takeBack(World world, Ref<EntityStore> ref, int x, int y, int z) {
        try {
            Store<EntityStore> store = world.getEntityStore().getStore();
            if (ref == null || !ref.isValid()) {
                return;
            }
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player == null) {
                return;
            }
            ChunkStore chunks = world.getChunkStore();
            if (!SectionBlocks.sectionsLoaded(chunks, x, y, z, x, y, z)) {
                LOGGER.at(Level.WARNING).log("Owner sign not taken back: its section is not loaded");
                return;
            }
            SectionReader reader = new SectionReader(chunks);
            if (!isPlayerSign(SectionBlocks.typeAt(reader, x, y, z))) {
                remove(world.getName(), x, y, z);
                return;
            }
            Entry entry = at(world.getName(), x, y, z);
            if (entry != null && !mayBreak(entry.owner(), player.getUuid())) {
                return;
            }
            UUID owner = entry != null ? entry.owner() : player.getUuid();
            String name = entry != null ? entry.name() : player.getUsername();
            int rotation = reader.getRotationIndex(x, y, z);
            if (!SectionBlocks.setAt(chunks, x, y, z, BlockType.EMPTY_KEY, SET_BLOCK_NO_PARTICLES)) {
                LOGGER.at(Level.WARNING).log("Owner sign not removed, nothing given");
                Telemetry.error("owner-sign", new IllegalStateException("sign block not removed"), null, "break");
                return;
            }
            boolean given = false;
            try {
                ItemStackTransaction t = Player.giveItem(signItem(owner, name), ref, store);
                ItemStack rest = t == null ? null : t.getRemainder();
                given = t != null && (rest == null || ItemStack.isEmpty(rest));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Owner sign item not given");
                Telemetry.error("owner-sign", e, null, "give");
            }
            if (!given) {
                if (!SectionBlocks.setAt(chunks, x, y, z, PLAYER_ID, rotation, SET_BLOCK_NO_PARTICLES)) {
                    LOGGER.at(Level.WARNING).log("Owner sign not put back after a failed give");
                    Telemetry.error("owner-sign", new IllegalStateException("sign block not restored"), null, "restore");
                }
                tell(player, "village.owner.sign.full");
                return;
            }
            remove(world.getName(), x, y, z);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Owner sign not taken back");
            Telemetry.error("owner-sign", e, null, "break");
        }
    }

    /**
     * Gives the buyer the owner sign of the house (item with its metadata) when the sign cell could not be written: what does not fit
     * in the inventory drops at their feet. Tells the player. World thread of the player. Never throws.
     */
    static void giveToBuyer(PlayerRef player, UUID owner, String name) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            ItemStack stack = signItem(owner, name);
            ItemStack rest = stack;
            try {
                ItemStackTransaction t = Player.giveItem(stack, ref, store);
                rest = t != null ? t.getRemainder() : stack;
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Owner sign item not given to the buyer, dropped on the ground");
                Telemetry.error("owner-sign", e, null, "give-buyer");
            }
            if (rest != null && !ItemStack.isEmpty(rest)) {
                Vector3d at = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
                BalloonManager.dropItems(store, List.of(rest),
                        new Vector3i((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z)));
            }
            tell(player, "village.owner.sign.given");
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Owner sign not handed to the buyer");
            Telemetry.error("owner-sign", e, null, "give-buyer");
        }
    }

    /** True when the cell holds a player sign. A section not loaded counts as no. World thread. */
    static boolean cellHoldsSign(World world, int x, int y, int z) {
        try {
            return isPlayerSign(SectionBlocks.typeAt(new SectionReader(world.getChunkStore()), x, y, z));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Registers a placed sign in the name of its placer, replacing any entry left on the cell (a sign removed without our handler leaves a
     * stale one). Only when the sign is really there. Pure on the registry. True when registered.
     */
    static boolean registerPlacedAt(String world, int x, int y, int z, UUID owner, String name, boolean signThere) {
        if (!signThere) {
            return false;
        }
        put(world, x, y, z, owner, name);
        return true;
    }

    /** After a placement: registers the cell for the placer when the sign is really there. World thread. */
    static void registerPlaced(World world, int x, int y, int z, UUID owner, String name) {
        try {
            registerPlacedAt(world.getName(), x, y, z, owner, name, cellHoldsSign(world, x, y, z));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Placed owner sign not registered");
            Telemetry.error("owner-sign", e, null, "register");
        }
    }

    /** Rotation index of the block at a cell, 0 when it cannot be read. World thread. */
    static int rotationAt(World world, int x, int y, int z) {
        try {
            SectionReader reader = new SectionReader(world.getChunkStore());
            return reader.hasStorageInMemory(x, y, z) ? reader.getRotationIndex(x, y, z) : 0;
        } catch (RuntimeException e) {
            Telemetry.error("owner-sign", e, null, "rotation");
            return 0;
        }
    }
}
