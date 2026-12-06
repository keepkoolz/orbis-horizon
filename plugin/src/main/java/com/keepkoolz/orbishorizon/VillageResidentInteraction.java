package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.keepkoolz.orbishorizon.api.ResidentSpec;
import org.joml.Vector3d;

import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Interaction "Village_Resident": the Use interaction of the residents of generated villages (root Village_Resident_Use). The
 * acting entity is the player, the place is found from the UUID of the targeted NPC. Every resident answers with one of five lines
 * of its role (three for a villager owner, whose house can also be bought back), except the client of the day of a tavern or an inn (who
 * talks about a rumour, {@link TavernRumours}), the barkeeper, the shopkeeper, the trapper, the
 * farmer and the witch, who open the trade window of their building ({@link VillageShopPage}), and
 * the pilot, who opens his hiring window ({@link TavernPilotPage}).
 * Also keeps the reservation of a village pilot, which is released by {@link #tickReservations} (8 blocks, 60 s, death,
 * disconnection), as for a station master.
 */
public class VillageResidentInteraction extends SimpleInstantInteraction {

    public static final String TYPE_ID = "Village_Resident";

    public static final BuilderCodec<VillageResidentInteraction> CODEC = BuilderCodec
            .builder(VillageResidentInteraction.class, VillageResidentInteraction::new, SimpleInstantInteraction.CODEC)
            .documentation("Talks to a resident of a generated village.")
            .build();

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Random RANDOM = new Random();
    private static final int LINES = 5;
    private static final int OWNER_LINES = 3;
    private static final String BARKEEPER_ROLE = "Village_Barkeeper";
    private static final String SHOPKEEPER_ROLE = "Village_Shopkeeper";
    private static final String TRAPPER_ROLE = "Village_Trapper";
    private static final String FARMER_ROLE = "Village_Farmer";
    private static final String WITCH_ROLE = "Village_Witch";
    private static final String PEDDLER_ROLE = "Village_Peddler";

    public VillageResidentInteraction() {
    }

    /** Number of a line, from 1 to 5. Pure. */
    static int lineIndex(Random r) {
        return 1 + r.nextInt(LINES);
    }

    @Override
    protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldownHandler) {
        try {
            Ref<EntityStore> player = context.getEntity();
            Ref<EntityStore> target = context.getTargetEntity();
            World world = ((EntityStore) context.getCommandBuffer().getExternalData()).getWorld();
            world.execute(() -> {
                try {
                    talk(world, player, target);
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Resident interaction failed");
                    Telemetry.error("residents", e, null, null);
                }
            });
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Resident interaction failed");
            Telemetry.error("residents", e, null, null);
        }
    }

    /** The barkeeper welcomes a traveller by the name of the place, once per traveller and place. Never throws. */
    private static void greetTraveller(World world, PlayerRef ref, ResidentSpec spec) {
        try {
            String id = VillageResidents.settlementIdOf(world.getName(), spec);
            VillageLocks.Settlement settlement = id == null ? null : VillageLocks.byId(world.getName(), id);
            String name = settlement == null ? null : settlement.name;
            if (name != null && KnownSettlements.get().greet(world.getName(), ref.getUuid(), id)) {
                KnownSettlements.get().save();
                ref.sendMessage(Texts.t("village.resident.barkeeper.welcome").param("name", name));
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Barkeeper greeting failed");
            Telemetry.error("settlement.greet", e, null, null);
        }
    }

    /** A player talks to a resident. On the world thread. */
    private static void talk(World world, Ref<EntityStore> player, Ref<EntityStore> target) {
        if (!player.isValid() || target == null || !target.isValid()) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        UUIDComponent id = store.getComponent(target, UUIDComponent.getComponentType());
        PlayerRef ref = store.getComponent(player, PlayerRef.getComponentType());
        if (id == null || ref == null) {
            return;
        }
        ResidentSpec spec = VillageResidents.placeOf(world, id.getUuid());
        if (spec == null) {
            return;
        }
        if (spec.shop() != null && (BARKEEPER_ROLE.equals(spec.role()) || SHOPKEEPER_ROLE.equals(spec.role())
                || TRAPPER_ROLE.equals(spec.role()) || FARMER_ROLE.equals(spec.role()) || WITCH_ROLE.equals(spec.role())
                || PEDDLER_ROLE.equals(spec.role()))) {
            VillageResidents.lookAt(world, store, target, player, spec);
            if (BARKEEPER_ROLE.equals(spec.role()) && "tavern".equals(spec.shop())) {
                greetTraveller(world, ref, spec);
            }
            VillageShopPage.open(world, store, player, ref, spec.placeId(), spec.shop(), id.getUuid());
            return;
        }
        if (spec.kind() == ResidentSpec.Kind.PILOT) {
            talkToPilot(world, store, player, target, ref, spec, id.getUuid());
            return;
        }
        if (spec.kind() == ResidentSpec.Kind.PATRONS && TavernRumours.talkToClient(world, store, player, target, ref, spec, id.getUuid())) {
            return; // the client of the day of a tavern: the rumour conversation answered
        }
        VillageResidents.lookAt(world, store, target, player, spec);
        if (VillageResidents.holdsOnTalk(spec)) {
            VillageResidents.holdForTalk(world, id.getUuid(), ref.getUuid());
        }
        if (spec.kind() == ResidentSpec.Kind.OWNER) {
            talkToOwner(world, store, player, ref, spec);
            return;
        }
        String set = lineSet(spec.kind(), VillageResidents.placeKeyOf(world, id.getUuid()), spec.role());
        ref.sendMessage(Texts.t("village.resident." + set + ".line" + lineIndex(RANDOM)));
    }

    /**
     * The set of lines a resident draws from: the role key, except for the patron role, which has one set per place: {@code patron.room}
     * for a guest of an inn room, {@code patron.bar} for a stool at the bar and {@code patron.table} for any other seat. Pure.
     */
    static String lineSet(ResidentSpec.Kind kind, String placeKey, String role) {
        String key = VillageResidents.roleKey(role);
        if (!"patron".equals(key)) {
            return key;
        }
        if (kind == ResidentSpec.Kind.GUESTS) {
            return "patron.room";
        }
        return placeKey != null && TavernClients.seatAtBar(placeKey) ? "patron.bar" : "patron.table";
    }

    /** Number of a line of a villager owner, from 1 to 3. Pure. */
    static int ownerLineIndex(Random r) {
        return 1 + r.nextInt(OWNER_LINES);
    }

    /**
     * A villager owner: his page opens with the order of the day and, when his house can be bought back, the buyback button. When the
     * page does not open he makes small talk. On the world thread.
     */
    private static void talkToOwner(World world, Store<EntityStore> store, Ref<EntityStore> player, PlayerRef ref, ResidentSpec spec) {
        if (ResidentsRegistry.departed(world.getName(), spec.placeId())) {
            return; // leaving: the examination removes him
        }
        VillageLocks.Building b = null;
        if (spec.points().size() > 1) {
            ResidentSpec.Point sign = spec.points().get(1);
            b = VillageLocks.saleAt(world.getName(), sign.x(), sign.y(), sign.z());
        }
        if (!VillageOwnerPage.open(world, store, player, ref, spec, b)) {
            ref.sendMessage(Texts.t("village.resident.owner.line" + ownerLineIndex(RANDOM)));
        }
    }

    /** The pilot of a tavern: reserved for the player, then his hiring window opens. On the world thread. */
    private static void talkToPilot(World world, Store<EntityStore> store, Ref<EntityStore> player, Ref<EntityStore> target,
                                    PlayerRef ref, ResidentSpec spec, UUID npc) {
        String key = VillageResidents.placeKeyOf(world, npc);
        if (key == null) {
            return;
        }
        if (!reservePilot(world.getName(), key, ref.getUuid())) {
            ref.sendMessage(Texts.t("village.resident.pilot.busy"));
            return;
        }
        VillageResidents.lookAt(world, store, target, player, spec);
        if (!TavernPilotPage.open(world, store, player, ref, key, spec.seed())) {
            releasePilot(key);
        }
    }

    // ------------------------------------------------------------------ pilot reservation

    private record Reservation(UUID player, long sinceMs, String world) {
    }

    /** Keyed by the registry key of the pilot's place. */
    private static final Map<String, Reservation> RESERVATIONS = new ConcurrentHashMap<>();

    /** Reserves the pilot of a world for a player. True if he now holds it (or already did). */
    static boolean reservePilot(String world, String key, UUID player) {
        Reservation fresh = new Reservation(player, System.currentTimeMillis(), world);
        Reservation held = RESERVATIONS.compute(key, (k, old) -> old == null ? fresh : old);
        return held.player().equals(player);
    }

    /** True if this player currently holds the pilot. Pure. */
    static boolean holdsPilot(String key, UUID player) {
        Reservation r = RESERVATIONS.get(key);
        return r != null && r.player().equals(player);
    }

    /** Releases the pilot, whoever holds it. Pure. */
    static void releasePilot(String key) {
        RESERVATIONS.remove(key);
    }

    /** Releases the reservations of a world that are stale: 8 blocks from the pilot, 60 s, death, disconnection. On the world thread. */
    static void tickReservations(Store<EntityStore> store, World world) {
        if (RESERVATIONS.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Reservation> e : RESERVATIONS.entrySet()) {
            Reservation r = e.getValue();
            if (!world.getName().equals(r.world())) {
                continue;
            }
            try {
                if (stale(store, world, e.getKey(), r, now)) {
                    RESERVATIONS.remove(e.getKey(), r);
                }
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("Pilot reservation not examined");
                Telemetry.error("residents", ex, null, null);
                RESERVATIONS.remove(e.getKey(), r);
            }
        }
    }

    private static boolean stale(Store<EntityStore> store, World world, String key, Reservation r, long now) {
        if (now - r.sinceMs() >= TransitConstants.MASTER_RELEASE_SECONDS * 1000L) {
            return true;
        }
        Ref<EntityStore> player = null;
        for (PlayerRef other : world.getPlayerRefs()) {
            if (other.getUuid().equals(r.player())) {
                player = other.getReference();
                break;
            }
        }
        if (player == null || !player.isValid() || BalloonManager.isDead(store, player)) {
            return true; // disconnected or dead
        }
        UUID npcId = ResidentsRegistry.uuid(world.getName(), key);
        Ref<EntityStore> npc = npcId == null ? null : world.getEntityStore().getRefFromUUID(npcId);
        if (npc == null || !npc.isValid()) {
            return true; // hired or gone
        }
        TransformComponent p = store.getComponent(player, TransformComponent.getComponentType());
        TransformComponent n = store.getComponent(npc, TransformComponent.getComponentType());
        if (p == null || n == null) {
            return true;
        }
        double max = TransitConstants.MASTER_RELEASE_DISTANCE;
        return new Vector3d(p.getPosition()).distanceSquared(new Vector3d(n.getPosition())) > max * max;
    }
}
