package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Locking of placed balloons: cancels breaking, break damage and block placement on
 * a balloon in the registry (BalloonRegistry), and on a building of a generated settlement (VillageLocks).
 *
 * These are ECS event systems (EntityEventSystem), like NoBuild and NoDestroyBlockBreak of the
 * game's trigger volumes: the game invokes the event on the acting entity (BlockHarvestUtils,
 * BlockPlaceUtils), reads isCancelled() after the systems, then cancels the action and sends the block state back to the
 * client (BlockSection.invalidateBlock). The plugin's placements and removals (World.setBlock, PrefabUtil.paste,
 * World.setBlockInteractionState) do not go through these events. Neither do "Use" interactions (chests,
 * burner, stools, chain, ladder).
 *
 * Limit: destruction without an entity (fire, explosions without a source, block physics) sends
 * EnvironmentBreakBlockEvent, which cannot be cancelled. It is not blocked.
 */
final class BalloonLockSystems {

    private static final long MESSAGE_INTERVAL_MS = 2000;
    private static final Map<UUID, Long> LAST_MESSAGE = new ConcurrentHashMap<>();

    private BalloonLockSystems() {
    }

    /** True if the action must be cancelled. Warns the player (at most every 2 s). */
    private static boolean deny(Store<EntityStore> store, ArchetypeChunk<EntityStore> chunk, int index, Vector3i target,
                                BlockType broken, boolean placing) {
        World world = store.getExternalData().getWorld();
        BalloonRegistry.Entry entry = BalloonRegistry.lockingEntry(world, target, broken, placing);
        PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
        VillageLocks.Building village = entry == null
                ? VillageLocks.lockingBuilding(world.getName(), target.x, target.y, target.z, player == null ? null : player.getUuid()) : null;
        TransitNetwork.Station clearance = entry == null && village == null && placing
                ? StationClearance.blocking(world, target.x, target.y, target.z) : null;
        if (entry == null && village == null && clearance == null) {
            return inRoom(world, player, target, placing);
        }
        if (player != null) {
            long now = System.currentTimeMillis();
            Long last = LAST_MESSAGE.get(player.getUuid());
            if (last == null || now - last >= MESSAGE_INTERVAL_MS) {
                LAST_MESSAGE.put(player.getUuid(), now);
                if (entry != null) {
                    Deployables.Kind kind = Deployables.get(entry.kind());
                    player.sendMessage(Texts.t(placing ? kind.messagePlace : kind.messageBreak));
                } else if (village != null) {
                    player.sendMessage(villageMessage(village, placing));
                } else {
                    player.sendMessage(Texts.t("lock.station.clearance").param("station", clearance.name));
                }
            }
        }
        return true;
    }

    /** The text key of the refusal for a building without a settlement name: a witch house or a trapper cabin. */
    static String cabinKey(VillageLocks.Building b, boolean placing) {
        return (VillageLocks.isWitchHouse(b) ? "lock.witch." : "lock.cabin.") + (placing ? "place" : "break");
    }

    /**
     * The rule of an inn room, applied when nothing else refused: the tenant places and breaks freely, nobody else touches a rented room,
     * and nobody places in a free one. True when refused.
     */
    private static boolean inRoom(World world, PlayerRef player, Vector3i target, boolean placing) {
        try {
            VillageLocks.RoomRef r = VillageLocks.roomAt(world.getName(), target.x, target.y, target.z);
            if (r == null) {
                return false;
            }
            VillageLocks.Tenant tenant = VillageLocks.tenantOf(r.building(), r.room());
            RoomRental.Change change = RoomRental.change(tenant == null ? null : tenant.uuid(), player == null ? null : player.getUuid(), placing);
            if (change == RoomRental.Change.ALLOWED) {
                return false;
            }
            tellRefusal(player, change == RoomRental.Change.INN ? roomPlaceKey() : roomOtherKey());
            return true;
        } catch (RuntimeException e) {
            Telemetry.error("village-room", e, null, "event");
            return true;
        }
    }

    /** Message key of the refusal to place a block inside a free inn room. */
    static String roomPlaceKey() {
        return "lock.village.room.place";
    }

    /** Message key of the refusal to change a room let to someone else. */
    static String roomOtherKey() {
        return "lock.village.room.other";
    }

    /** Sends a refusal to the player, at most every 2 s. */
    private static void tellRefusal(PlayerRef player, String key) {
        if (player == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_MESSAGE.get(player.getUuid());
        if (last == null || now - last >= MESSAGE_INTERVAL_MS) {
            LAST_MESSAGE.put(player.getUuid(), now);
            player.sendMessage(Texts.t(key));
        }
    }

    /** True for the block of an inn room sign, free or rented. Pure. */
    static boolean isRoomSignBlock(String id) {
        return "Orbis_Village_Sign_Room".equals(id) || "Orbis_Village_Sign_Room_Rented".equals(id);
    }

    /**
     * The sign of an inn room belongs to the inn: nobody may hit or break it. True when the block is a room sign and the cell is the sign
     * cell of a room (refused). Any other block in a sign cell is left to the other rules.
     */
    private static boolean roomSignDenied(Store<EntityStore> store, ArchetypeChunk<EntityStore> chunk, int index, Vector3i target,
                                          BlockType broken) {
        try {
            if (broken == null || !isRoomSignBlock(broken.getId())) {
                return false;
            }
            World world = store.getExternalData().getWorld();
            if (VillageLocks.roomSignAt(world.getName(), target.x, target.y, target.z) == null) {
                return false;
            }
            tellRefusal(chunk.getComponent(index, PlayerRef.getComponentType()), "lock.village.room.sign");
            return true;
        } catch (RuntimeException e) {
            Telemetry.error("village-room", e, null, "event");
            return true;
        }
    }

    /** The refusal for a building of a generated settlement: the settlement by its name, a dwelling without one. */
    private static com.hypixel.hytale.server.core.Message villageMessage(VillageLocks.Building b, boolean placing) {
        String name = b.settlement.name;
        if (name == null) {
            return Texts.t(cabinKey(b, placing));
        }
        return Texts.t(placing ? "lock.village.place" : "lock.village.break").param("name", name);
    }

    /**
     * The owner sign of a player on record: only its owner may damage it, and a completed break is always cancelled (the game would drop
     * a plain item without the owner): for the owner the item is given back with its metadata and the block removed on the world thread.
     * True when the event concerns such a sign and is settled here (cancelled).
     */
    private static boolean ownerSignDenied(Store<EntityStore> store, ArchetypeChunk<EntityStore> chunk, int index, Vector3i target,
                                           BlockType broken, boolean completed) {
        try {
            if (!OwnerSigns.isPlayerSign(broken)) {
                return false;
            }
            World world = store.getExternalData().getWorld();
            OwnerSigns.Entry entry = OwnerSigns.at(world.getName(), target.x, target.y, target.z);
            if (entry == null) {
                return false;
            }
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) {
                return true;
            }
            if (!OwnerSigns.mayBreak(entry.owner(), player.getUuid())) {
                OwnerSigns.tell(player, "village.owner.sign.notYours");
                return true;
            }
            if (completed) {
                Ref<EntityStore> ref = chunk.getReferenceTo(index);
                int x = target.x;
                int y = target.y;
                int z = target.z;
                world.execute(() -> OwnerSigns.takeBack(world, ref, x, y, z));
                return true;
            }
            return false;
        } catch (RuntimeException e) {
            Telemetry.error("owner-sign", e, null, "event");
            return true;
        }
    }

    /** Placing the owner sign item: refused unless the placer is the owner on its metadata. True when refused. */
    private static boolean ownerSignPlaceDenied(ArchetypeChunk<EntityStore> chunk, int index, PlaceBlockEvent event) {
        try {
            ItemStack held = event.getItemInHand();
            if (held == null || !OwnerSigns.isSignItem(held.getItemId())) {
                return false;
            }
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null || !OwnerSigns.mayPlace(held.getItemId(), OwnerSigns.ownerOf(held), player.getUuid())) {
                OwnerSigns.tell(player, "village.owner.sign.cannotPlace");
                return true;
            }
            return false;
        } catch (RuntimeException e) {
            Telemetry.error("owner-sign", e, null, "place");
            return true;
        }
    }

    /**
     * Called once no rule refused the placement of an owner sign: registers the cell in the placer's name on the next world task, when the
     * game has finished placing. A cell that already holds a sign is skipped (the placement cannot succeed there).
     */
    private static void ownerSignPlaced(Store<EntityStore> store, ArchetypeChunk<EntityStore> chunk, int index, PlaceBlockEvent event) {
        try {
            ItemStack held = event.getItemInHand();
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (held == null || player == null || !OwnerSigns.PLAYER_ID.equals(held.getItemId())) {
                return;
            }
            World world = store.getExternalData().getWorld();
            Vector3i target = new Vector3i(event.getTargetBlock());
            if (OwnerSigns.cellHoldsSign(world, target.x, target.y, target.z)) {
                return;
            }
            UUID owner = player.getUuid();
            String name = OwnerSigns.nameOf(held);
            world.execute(() -> OwnerSigns.registerPlaced(world, target.x, target.y, target.z, owner, name));
        } catch (RuntimeException e) {
            Telemetry.error("owner-sign", e, null, "place");
        }
    }

    /**
     * A player sign with no entry (never registered, given or left by a removed registry) is broken by a player no rule refuses: the break is
     * cancelled and the breaker gets the sign in his name. True when the event is settled here.
     */
    private static boolean unregisteredSignTaken(Store<EntityStore> store, ArchetypeChunk<EntityStore> chunk, int index, Vector3i target,
                                                 BlockType broken) {
        try {
            if (!OwnerSigns.isPlayerSign(broken)) {
                return false;
            }
            World world = store.getExternalData().getWorld();
            if (OwnerSigns.at(world.getName(), target.x, target.y, target.z) != null) {
                return false;
            }
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) {
                return false;
            }
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            int x = target.x;
            int y = target.y;
            int z = target.z;
            world.execute(() -> OwnerSigns.takeBack(world, ref, x, y, z));
            return true;
        } catch (RuntimeException e) {
            Telemetry.error("owner-sign", e, null, "event");
            return false;
        }
    }

    /** Breaking a block (completed). */
    static final class Break extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Break() {
            super(BreakBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> commandBuffer, BreakBlockEvent event) {
            if (roomSignDenied(store, chunk, index, event.getTargetBlock(), event.getBlockType())) {
                event.setCancelled(true);
                return;
            }
            if (ownerSignDenied(store, chunk, index, event.getTargetBlock(), event.getBlockType(), true)) {
                event.setCancelled(true);
                return;
            }
            if (deny(store, chunk, index, event.getTargetBlock(), event.getBlockType(), false)) {
                event.setCancelled(true);
            } else if (unregisteredSignTaken(store, chunk, index, event.getTargetBlock(), event.getBlockType())) {
                event.setCancelled(true);
            }
        }
    }

    /** Break damage (every pickaxe hit, and instant breaking in creative). */
    static final class Damage extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Damage() {
            super(DamageBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> commandBuffer, DamageBlockEvent event) {
            if (roomSignDenied(store, chunk, index, event.getTargetBlock(), event.getBlockType())) {
                event.setCancelled(true);
                return;
            }
            if (ownerSignDenied(store, chunk, index, event.getTargetBlock(), event.getBlockType(), false)) {
                event.setCancelled(true);
                return;
            }
            if (deny(store, chunk, index, event.getTargetBlock(), event.getBlockType(), false)) {
                event.setCancelled(true);
            }
        }
    }

    /** Placing a block. */
    static final class Place extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Place() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> commandBuffer, PlaceBlockEvent event) {
            if (ownerSignPlaceDenied(chunk, index, event)) {
                event.setCancelled(true);
                return;
            }
            if (deny(store, chunk, index, event.getTargetBlock(), null, true)) {
                event.setCancelled(true);
            } else {
                ownerSignPlaced(store, chunk, index, event);
            }
        }
    }
}
