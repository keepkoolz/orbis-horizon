package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3f;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Builds the MountedComponent of everything the mod glues to an entity (vehicle on its pilot, parts, lights,
 * helm, seated riders).
 *
 * The game keeps one rider per seat of a mount: MountSystems$TrackedMounted removes a mount whose seat index is
 * already taken on the target. The seat index is server bookkeeping only (MountedUpdate does not carry it), so every
 * mount made here takes its own index from a counter and several entities can share one target. Index 0 is the
 * driver seat of the game's own mounts and is never handed out.
 */
final class Mounts {
    private static final AtomicInteger SEATS = new AtomicInteger();

    private Mounts() {
    }

    private static int nextSeat() {
        // 1 to Integer.MAX_VALUE, never the driver seat
        return SEATS.updateAndGet(i -> i == Integer.MAX_VALUE ? 1 : i + 1);
    }

    /** An entity glued to its target with an offset in the target's frame: the client draws it attached, as a rail cart rider. */
    static MountedComponent attach(Ref<EntityStore> target, Vector3f offset) {
        return MountedComponent.forEntity(target, nextSeat(), null, offset, MovementControllerType.Minecart);
    }

    /**
     * A seated player. Passenger: MountSystems$HandleMountInput applies the player's movements to the player only,
     * never to the mount. With blockSeat the controller is Seat, the one of a block seat, which the game removes at the
     * first movement received 600 ms after mounting (diagnostic pose only).
     */
    static MountedComponent rider(Ref<EntityStore> target, Vector3f offset, boolean blockSeat) {
        return MountedComponent.forEntity(target, nextSeat(), null, offset,
                blockSeat ? MovementControllerType.Seat : MovementControllerType.Passenger);
    }
}
