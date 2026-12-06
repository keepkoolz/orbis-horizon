package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Refuses a player's attempt to open a door of a village building or of an inn room that the rule (DoorLocks) keeps shut, unless the player stands inside. The game sends
 * UseBlockEvent.Pre on the player before running the door interaction, and a cancelled event makes the use fail. The plugin's own door
 * changes (World.setBlockInteractionState) do not go through it.
 */
final class DoorLockSystem extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
    private static final long MESSAGE_INTERVAL_MS = 2000;
    private static final Map<UUID, Long> LAST_MESSAGE = new ConcurrentHashMap<>();

    DoorLockSystem() {
        super(UseBlockEvent.Pre.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Archetype.empty();
    }

    @Override
    public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                       CommandBuffer<EntityStore> commandBuffer, UseBlockEvent.Pre event) {
        try {
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            BlockType type = event.getBlockType();
            if (player == null || type == null || !DoorLocks.isDoorBlock(type.getId())) {
                return;
            }
            World world = store.getExternalData().getWorld();
            Vector3i at = event.getTargetBlock();
            VillageLocks.Building b = VillageLocks.doorAt(world.getName(), at.x, at.y, at.z);
            if (b == null) {
                return;
            }
            UUID uuid = player.getUuid();
            int room = b.roomOfDoor(at.x, at.y, at.z);
            VillageLocks.Tenant tenant = room >= 0 ? VillageLocks.tenantOf(b, room) : null;
            boolean resident = b.sale != null && b.sale.resident();
            DoorLocks.DoorCase c = new DoorLocks.DoorCase(TransitSettings.generatedVillagesEditable(), b.settlement.unlocked, b.owner, b.bought,
                    b.sale != null && !resident, resident, trusted(world, b, uuid), room >= 0, tenant == null ? null : tenant.uuid(), b.listed);
            DoorLocks.Refusal refusal = DoorLocks.refusal(c, uuid);
            if (refusal == DoorLocks.Refusal.NONE) {
                return;
            }
            // a refused player who stands inside may always open the door to get out
            TransformComponent where = chunk.getComponent(index, TransformComponent.getComponentType());
            if (where != null && isInside(b, room, at.x, at.y, at.z, where.getPosition().x, where.getPosition().y, where.getPosition().z)) {
                return;
            }
            event.setCancelled(true);
            long now = System.currentTimeMillis();
            Long last = LAST_MESSAGE.get(uuid);
            if (last == null || now - last >= MESSAGE_INTERVAL_MS) {
                LAST_MESSAGE.put(uuid, now);
                player.sendMessage(message(refusal, b, tenant));
            }
        } catch (RuntimeException e) {
            Telemetry.error("village-door", e, null, "event");
        }
    }

    /**
     * Whether a player at this position stands inside the building behind the door cell: in the box of the room for an inn room door, on
     * the inner side of the door cell for a house door that has an inside cell. A door without an inside cell is never opened this way.
     */
    static boolean isInside(VillageLocks.Building b, int room, int x, int y, int z, double px, double py, double pz) {
        if (room >= 0) {
            return room < b.rooms.size() && DoorLocks.inRoomBox(b.rooms.get(room), px, py, pz);
        }
        com.keepkoolz.orbishorizon.api.GeneratedSettlement.Cell in = b.insideOf(x, y, z);
        return in != null && DoorLocks.onInsideOfDoor(x, z, in.x(), in.z(), px, pz);
    }

    /** Whether the villager of this house trusts the player with the key. */
    static boolean trusted(World world, VillageLocks.Building b, UUID player) {
        try {
            if (b == null || b.sale == null || player == null) {
                return false;
            }
            String worldName = world.getName();
            com.keepkoolz.orbishorizon.api.ResidentSpec owner = VillageResidents.ownerSpecAt(worldName, b.sale.x(), b.sale.y(), b.sale.z());
            return DoorLocks.trustedFor(owner, place -> VillagerTrust.trusted(worldName, place, player));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Message message(DoorLocks.Refusal refusal, VillageLocks.Building b, VillageLocks.Tenant tenant) {
        switch (refusal) {
            case FOR_SALE:
                return Texts.t("village.door.forSale");
            case VILLAGER: {
                String name = b.sale == null ? null : VillageResidents.ownerAt(b.settlement.world, b.sale.x(), b.sale.y(), b.sale.z());
                return name == null || name.isBlank() ? Texts.t("village.door.villagerUnknown") : Texts.t("village.door.villager").param("name", name);
            }
            case ROOM_FREE:
                return Texts.t("village.door.roomFree");
            default: {
                String name = tenant == null ? null : tenant.name();
                if ((name == null || name.isBlank()) && b.sale != null && b.owner != null) {
                    OwnerSigns.Entry sign = OwnerSigns.at(b.settlement.world, b.sale.x(), b.sale.y(), b.sale.z());
                    if (sign != null && b.owner.equals(sign.owner())) {
                        name = sign.name();
                    }
                }
                return name == null || name.isBlank() ? Texts.t("village.door.someoneElse") : Texts.t("village.door.someoneElseNamed").param("name", name);
            }
        }
    }
}
