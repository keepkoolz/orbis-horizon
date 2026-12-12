package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.PlayerSkin;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.mountpoints.BlockMountPoint;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.mountpoints.RotatedMountPointsArray;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.keepkoolz.orbishorizon.api.ResidentSpec;
import it.unimi.dsi.fastutil.Pair;
import org.joml.Vector3d;
import org.joml.Vector3i;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * The residents of generated villages: barkeeper, waiter, patrons, pilot, shopkeeper and baker, declared by the generation extension
 * as {@link ResidentSpec}s (Server/NPC/Roles/Village/).
 *
 * Declarations live in memory only. Every 2 s, for each world, the places within 128 blocks of a player are examined: the NPC of a
 * place is found by the UUID kept in {@link ResidentsRegistry}, otherwise an NPC of the same role standing there is adopted,
 * otherwise one is created. Nothing is decided while the entities of the place's section are stored away (nobody near) or have been
 * loaded for less than {@link #ENTITY_GRACE_MS}: deciding earlier doubled the NPC (see StationMaster).
 *
 * A villager owner is one resident per house: lying in the bed of the house from its return of the evening to its departure of the
 * morning (see {@link ResidentDraw#atHome}), otherwise seated at its day seat in a tavern, an inn or a bakery. Both poses are the
 * seated pose of a patron: the point of the block, Frozen, a looping animation, never mounted. The bed is read from the mount points
 * a bed block declares (BlockType.getBeds, which both village beds have), the animation is the Sleep set of the Player model. A bed
 * without mount point makes the owner stand Frozen on a free floor cell next to it. The examination moves the owner from one point
 * to the other (teleport of the put-back path) when the hour changes. A villager that left for good ({@link ResidentsRegistry#departed})
 * is never created and its entity is removed.
 *
 * Standing residents are not Frozen (Frozen would keep their last walking animation on the clients). Patrons are placed on the
 * seat point of their block, Frozen, with the Sit animation, and are never mounted on the block: an NPC mounted on a block crashes
 * the world when its section unloads.
 */
final class VillageResidents {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    static final String ROOT_INTERACTION_ID = "Village_Resident_Use";
    static final String HINT = "server.orbis_horizon.interactionHints.villageResident";
    static final String PILOT_ROLE = "Village_Pilot";
    static final String BARKEEPER_ROLE = "Village_Barkeeper";
    /** Animation set of the Player model played by a resident lying in a bed. */
    static final String SLEEP_ANIMATION = "Sleep";
    /** Animation set of the Player model played by a resident on a seat. */
    static final String SIT_ANIMATION = "Sit";

    /** Interval between two examinations of a world. */
    private static final long EXAM_INTERVAL_MS = 2_000;
    /** Time the entities of a section must have been loaded before the absence of an NPC is believed. */
    private static final long ENTITY_GRACE_MS = 2_000;
    /** Interval between two searches for duplicates around a resident. */
    private static final long DUPLICATE_INTERVAL_MS = 10_000;
    /** Interval between two replays of the Sit animation (late arrivals see it). */
    private static final long SIT_REPLAY_MS = 4_000;
    /** Half width of the box in which an orphan is adopted and duplicates are removed. */
    private static final double BOX = 1.5;
    /** The seated NPC is put back on its seat when it is further than this from it. */
    private static final double SEAT_DRIFT = 0.3;
    /** Gaze of a standing resident is set again when it differs by more than this, in radians. */
    private static final double YAW_DRIFT = 0.1;
    /** A resident driven by its leash has reached the point of the leash when it is this close to it, in blocks. */
    private static final double LEASH_ARRIVED = 0.3;

    /** Role of the trapper of a trapper cabin. */
    static final String TRAPPER_ROLE = "Village_Trapper";
    /** Outfit of the trapper, same format: trapper hat, fur-lined jacket, cream shirt, brown trousers, leather boots, leather mittens. */
    static final String TRAPPER_OUTFIT = "head=TrapperHat.Brown,face=none,overtop=FurLinedJacket.Brown,undertop=LongSleeveShirt.Cream,"
            + "pants=Explorer_Trousers.BrownDark,shoes=LeatherBoots.Brown,gloves=LeatherMittens.Brown,overpants=none,cape=none";

    /** Role of the farmer of a farm. */
    static final String FARMER_ROLE = "Village_Farmer";
    /** Outfit of the farmer, same format: straw hat, brown farmer top, blue dungarees, brown wellies. */
    static final String FARMER_OUTFIT = "head=StrawHat.Cream,face=none,overtop=none,undertop=FarmerTop.Brown,"
            + "pants=LongDungarees.Blue.LongDungareesRegular,shoes=Wellies.Brown,gloves=none,overpants=none,cape=none";

    /** Role of the peddler of a tavern or an inn. */
    static final String PEDDLER_ROLE = "Village_Peddler";
    /** Outfit of the peddler, same format: red merchant beret, green voyager jacket over a cream shirt, brown merchant trousers, boots and gloves, brown scavenger cape. */
    static final String PEDDLER_OUTFIT = "head=Merchant_Beret.Red,face=none,overtop=Jacket_Voyager.Green,undertop=LongSleeveShirt.Cream,"
            + "pants=Merchant_Pants.Brown,shoes=Merchant_Boots.Brown,gloves=Merchant_Gloves.Brown,overpants=none,cape=Cape_Scavenger.Brown.Neck_Piece";

    /** Role of the witch of a witch house. */
    static final String WITCH_ROLE = "Village_Witch";
    /**
     * Outfit of the witch, same format: purple witch hat with its buckle, purple wizard robe over a black top, black skirt, purple wizard
     * boots. The hat has two variants in the game, and the server refuses it without one.
     */
    static final String WITCH_OUTFIT = "head=WitchHat.Purple.Buckle,face=none,overtop=Robe_Blazen_Wizard.Purple,undertop=Crinkled_Top.Black,"
            + "pants=Crinkled_Skirt.Black,shoes=Boots_Blazen_Wizard.Purple,gloves=none,overpants=none,cape=none";
    /** Haircut of the witch: set after the gender, as the outfit has no hair slot. */
    static final String WITCH_HAIRCUT = "Witch";

    /** World name, then settlement id, then the residents declared for it. */
    private static final Map<String, Map<String, List<ResidentSpec>>> DECLARED = new ConcurrentHashMap<>();
    private static final Map<String, State> STATES = new ConcurrentHashMap<>();

    /**
     * A resident held in place facing a player: the player, when the hold started, the place it belongs to, the distance beyond which
     * the player is let go, the minimum duration and whether a window must stay open (the window closing then releases it).
     */
    private record ResidentHold(UUID player, long sinceMs, ResidentSpec spec, double releaseDistance, long minMs, boolean window) {
    }

    /** Per world memory, only used on the world thread. */
    private static final class State {
        long lastExamMs;
        /** Per place key: since when its entities are loaded. */
        final Map<String, Long> ready = new HashMap<>();
        /** Skins put, per NPC and look. */
        final Set<String> skinned = new HashSet<>();
        /** Per NPC: last duplicate search and last Sit replay. */
        final Map<UUID, Long> lastDuplicateCheck = new HashMap<>();
        final Map<UUID, Long> lastSitReplay = new HashMap<>();
        /** Per NPC that turned to a player: until when it keeps that gaze. */
        final Map<UUID, Long> gazeUntil = new HashMap<>();
        /** Per held resident (open shop window, talk): the player who holds it. Empty most of the time. */
        final Map<UUID, ResidentHold> holds = new HashMap<>();
        /** The points {x, y, z} of the players mounted on a block, read once per pass of the examination. */
        List<double[]> mountedPlayers = List.of();
        /** Roles reported missing, so that the warning is given once. */
        final Set<String> missingRoles = new HashSet<>();
        /** Per forgotten NPC: when the sweep first looked for it without finding it. In memory only. */
        final Map<UUID, Long> forgottenSince = new HashMap<>();
        /** Per animal place: since when its registered animal is missing while the place is settled. In memory only. */
        final Map<String, Long> animalAbsentSince = new HashMap<>();
        /** Per tavern: the client of the day and his first name, kept for the day. Cleared when residents are declared again. */
        final Map<String, Gossip> gossip = new HashMap<>();
        /** Per tavern: the day its barkeeper last named the client of the day. In memory only, kept when residents are declared again. */
        final Map<String, Long> revealedDay = new HashMap<>();
        /** Per player and tavern (uuid|tavern): the day the player last asked that barkeeper for news. In memory only. */
        final Map<String, Long> askedDay = new HashMap<>();
    }

    /** How long (ms) a day without a client is kept before the residents are looked at again. */
    static final long NO_CLIENT_RETRY_MS = 10_000L;

    /**
     * The client of the day of a tavern: the key of his seat (null when no seat has a resident yet), his first name, his gender and
     * the floor of his seat against the barkeeper.
     */
    record Gossip(long day, String key, String name, PilotLook.Gender gender, TavernClients.Floor floor, long expiresMs) {
        /** True while the answer can still be used: a day-long answer until the day changes, an empty one for a few seconds. */
        boolean valid(long today, long nowMs) {
            return day == today && (key != null || nowMs < expiresMs);
        }
    }

    /**
     * Forgets the clients of the day of the taverns, except those their barkeeper has already named that day: the player was sent to
     * that seat, so it stays his seat while the residents are declared again. Pure.
     */
    static void keepRevealedClients(Map<String, Gossip> gossip, Map<String, Long> revealedDay) {
        gossip.entrySet().removeIf(e -> {
            Long revealed = revealedDay.get(e.getKey());
            return revealed == null || revealed != e.getValue().day() || e.getValue().key() == null;
        });
    }

    /** Removes the entries of a day other than {@code day}. Pure. */
    static void purgeOtherDays(Map<String, Long> days, long day) {
        days.values().removeIf(d -> d != day);
    }

    /** Key of a player's question to the barkeeper of a tavern. */
    static String askedKey(UUID player, String tavernId) {
        return player + "|" + tavernId;
    }

    /**
     * The barkeeper of a tavern has named the client of the day to a player: the client gets his name plate (at the next pass of the
     * residents loop, every {@code EXAM_INTERVAL_MS}) and that player may talk to him about rumours. On the world thread.
     */
    static void reveal(World world, String tavernId, UUID player, long day) {
        if (world == null || tavernId == null || player == null) {
            return;
        }
        State st = STATES.computeIfAbsent(world.getName(), k -> new State());
        purgeOtherDays(st.revealedDay, day);
        purgeOtherDays(st.askedDay, day);
        st.revealedDay.put(tavernId, day);
        st.askedDay.put(askedKey(player, tavernId), day);
    }

    /** True when the player asked the barkeeper of the tavern for news on that day. On the world thread. */
    static boolean askedToday(World world, String tavernId, UUID player, long day) {
        State st = world == null || tavernId == null || player == null ? null : STATES.get(world.getName());
        Long d = st == null ? null : st.askedDay.get(askedKey(player, tavernId));
        return d != null && d == day;
    }

    /** How long a forgotten NPC is looked for before it is given up (destroyed by a regeneration), in world-thread milliseconds. */
    static final long FORGOTTEN_LOOK_MS = 10 * 60_000L;

    /** True when a forgotten NPC first looked for at {@code since} has been looked for long enough. Pure. */
    static boolean forgottenGivenUp(Long since, long now) {
        return since != null && now - since >= FORGOTTEN_LOOK_MS;
    }

    private VillageResidents() {
    }

    // ------------------------------------------------------------------ declarations

    /** Declares the residents of a settlement, whose list is complete. Any thread. */
    static void declare(World world, String settlementId, List<ResidentSpec> specs) {
        declare(world, settlementId, specs, true);
    }

    /**
     * Declares the residents of a settlement. The places of the settlement that the list no longer holds are pruned only when the
     * list is complete (every building was planned). Any thread.
     */
    static void declare(World world, String settlementId, List<ResidentSpec> specs, boolean complete) {
        if (world == null || settlementId == null) {
            return;
        }
        List<ResidentSpec> list = specs == null ? List.of() : List.copyOf(specs);
        DECLARED.computeIfAbsent(world.getName(), k -> new ConcurrentHashMap<>()).put(settlementId, list);
        Set<String> keys = retainedKeys(list, complete);
        String name = world.getName();
        if (keys != null) {
            ResidentsRegistry.retainPlaces(name, settlementId, keys);
        }
        try {
            world.execute(() -> {
                State st = STATES.get(name);
                if (st != null) {
                    keepRevealedClients(st.gossip, st.revealedDay);
                    if (keys != null) {
                        st.ready.keySet().removeIf(k -> staleReady(k, settlementId, keys));
                    }
                }
            });
        } catch (RuntimeException e) {
            // The world is stopping: its memory goes with it.
        }
    }

    /** The place keys a declaration keeps, or null when it prunes nothing (the list is incomplete). Pure. */
    static Set<String> retainedKeys(List<ResidentSpec> list, boolean complete) {
        if (!complete) {
            return null;
        }
        Set<String> keys = new HashSet<>();
        for (ResidentSpec spec : list) {
            for (ResidentPlan.Wanted w : ResidentPlan.all(spec)) {
                keys.add(w.key());
            }
        }
        return keys;
    }

    /** True when a readiness key ("place" or "place#i" for a round point) of a settlement belongs to a place that is no longer kept. Pure. */
    static boolean staleReady(String readyKey, String settlementId, Set<String> keys) {
        if (!readyKey.startsWith(settlementId + ":")) {
            return false;
        }
        int hash = readyKey.indexOf('#');
        return !keys.contains(hash < 0 ? readyKey : readyKey.substring(0, hash));
    }

    /**
     * Forgets a settlement: its declarations and registry places go now, its loaded NPCs are removed on the world thread, the others
     * stay in the forgotten list of the registry until their section loads. Any thread.
     */
    static void forget(World world, String settlementId) {
        if (world == null || settlementId == null) {
            return;
        }
        String name = world.getName();
        Map<String, List<ResidentSpec>> declared = DECLARED.get(name);
        if (declared != null) {
            declared.remove(settlementId);
        }
        ResidentsRegistry.forget(name, settlementId);
        VillageShopStore.forget(name, settlementId);
        try {
            world.execute(() -> {
                try {
                    State st = STATES.get(name);
                    if (st != null) {
                        String prefix = settlementId + ":";
                        st.ready.keySet().removeIf(k -> k.startsWith(prefix));
                    }
                    sweepForgotten(world.getEntityStore().getStore(), world);
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Residents of %s not removed in world %s", settlementId, name);
                    Telemetry.error("residents", e, null, null);
                }
            });
        } catch (RuntimeException e) {
            // The world is stopping: the forgotten list keeps the entities for the next load.
        }
    }

    /** The world stopped: its memory goes. The declarations come again with the next start of the world. */
    static void dropWorld(String world) {
        if (world == null) {
            return;
        }
        DECLARED.remove(world);
        STATES.remove(world);
    }

    // ------------------------------------------------------------------ lookup

    /** The spec a resident NPC belongs to, or null. On the world thread. */
    static ResidentSpec placeOf(World world, UUID npc) {
        Found f = find(world, npc);
        return f == null ? null : f.spec;
    }

    /** The registry key of the place of a resident NPC ("place" or "place:seat"), or null. On the world thread. */
    static String placeKeyOf(World world, UUID npc) {
        Found f = find(world, npc);
        return f == null ? null : f.key;
    }

    private record Found(ResidentSpec spec, String key) {
    }

    private static Found find(World world, UUID npc) {
        if (world == null || npc == null) {
            return null;
        }
        Map<String, List<ResidentSpec>> declared = DECLARED.get(world.getName());
        if (declared == null) {
            return null;
        }
        for (List<ResidentSpec> specs : declared.values()) {
            for (ResidentSpec spec : specs) {
                for (ResidentPlan.Wanted w : ResidentPlan.all(spec)) {
                    if (npc.equals(ResidentsRegistry.uuid(world.getName(), w.key()))) {
                        return new Found(spec, w.key());
                    }
                }
            }
        }
        return null;
    }

    /** True when the point is in an inn room that has a tenant. */
    private static boolean inRentedRoom(String worldName, ResidentSpec.Point p) {
        return VillageLocks.roomAt(worldName, p.x(), p.y(), p.z()) instanceof VillageLocks.RoomRef r && VillageLocks.tenantOf(r.building(), r.room()) != null;
    }

    /** Removes at once every NPC whose place is in the room (it was just rented). Animals stay. Never throws. On the world thread. */
    static void evictRoom(Store<EntityStore> store, World world, VillageLocks.RoomRef room) {
        try {
            if (room == null) {
                return;
            }
            Map<String, List<ResidentSpec>> declared = DECLARED.get(world.getName());
            if (declared == null) {
                return;
            }
            for (List<ResidentSpec> specs : declared.values()) {
                for (ResidentSpec spec : specs) {
                    if (spec.kind() == ResidentSpec.Kind.ANIMAL) {
                        continue;
                    }
                    for (ResidentPlan.Wanted w : ResidentPlan.all(spec)) {
                        ResidentSpec.Point p = w.point();
                        if (room.building().roomAt(p.x(), p.y(), p.z()) == room.room()) {
                            removeNow(store, world, w.key());
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Room residents not sent away");
            Telemetry.error("village-room", e, null, "evict");
        }
    }

    /** Removes the NPC of a place (the pilot was hired) and forgets its UUID. Never throws. On the world thread. */
    static void removeNow(Store<EntityStore> store, World world, String key) {
        try {
            UUID id = ResidentsRegistry.uuid(world.getName(), key);
            if (id == null) {
                return;
            }
            Ref<EntityStore> ref = world.getEntityStore().getRefFromUUID(id);
            if (ref != null && ref.isValid()) {
                store.removeEntity(ref, RemoveReason.REMOVE);
                Telemetry.count("residents.remove");
            } else {
                ResidentsRegistry.forgetEntity(world.getName(), id); // not loaded: the sweep removes it when its section loads
            }
            ResidentsRegistry.setUuid(world.getName(), key, null);
            forgetNpc(STATES.get(world.getName()), id);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Resident %s not removed", key);
            Telemetry.error("residents", e, null, null);
        }
    }

    // ------------------------------------------------------------------ tick

    /** Examination of the residents of a world, at most every 2 s. Never throws. On the world thread. */
    static void tick(Store<EntityStore> store, World world) {
        String name = world.getName();
        long now = System.currentTimeMillis();
        State st = STATES.computeIfAbsent(name, k -> new State());
        if (now - st.lastExamMs < EXAM_INTERVAL_MS) {
            return;
        }
        st.lastExamMs = now;
        VillageResidentInteraction.tickReservations(store, world);
        tickHolds(store, world, st, now);
        Map<String, List<ResidentSpec>> declared = DECLARED.get(name);
        if ((declared == null || declared.isEmpty()) && ResidentsRegistry.forgotten(name).isEmpty()) {
            return;
        }
        long t0 = Telemetry.start();
        try {
            sweepForgotten(store, world);
            if (declared == null || declared.isEmpty()) {
                return;
            }
            List<double[]> players = playerPositions(store, world);
            if (players.isEmpty()) {
                return;
            }
            WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
            if (time == null) {
                return;
            }
            st.mountedPlayers = mountedPlayers(store, world);
            Instant gameTime = time.getGameTime();
            long day = ResidentDraw.dayOf(gameTime);
            long gameSecond = gameTime.getEpochSecond();
            int gameHour = time.getCurrentHour();
            for (List<ResidentSpec> specs : declared.values()) {
                for (ResidentSpec spec : specs) {
                    if (!nearAPlayer(players, spec)) {
                        continue;
                    }
                    try {
                        examine(store, world, st, spec, day, gameTime, now, gameSecond, gameHour);
                    } catch (RuntimeException e) {
                        LOGGER.at(Level.WARNING).withCause(e).log("Residents of %s not examined", spec.placeId());
                        Telemetry.error("residents", e, null, null);
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Residents of world %s not examined", name);
            Telemetry.error("residents", e, null, null);
        } finally {
            Telemetry.tick("tick.residents", t0);
        }
    }

    /** Drops the memory kept for an NPC that was removed. */
    private static void forgetNpc(State st, UUID id) {
        if (st == null || id == null) {
            return;
        }
        st.lastDuplicateCheck.remove(id);
        st.lastSitReplay.remove(id);
        st.gazeUntil.remove(id);
        st.holds.remove(id);
        String prefix = id + ":";
        st.skinned.removeIf(k -> k.startsWith(prefix));
    }

    private static List<double[]> playerPositions(Store<EntityStore> store, World world) {
        List<double[]> out = new ArrayList<>();
        for (PlayerRef p : world.getPlayerRefs()) {
            Ref<EntityStore> ref = p.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t != null) {
                out.add(new double[]{t.getPosition().x, t.getPosition().z});
            }
        }
        return out;
    }

    /** The points {x, y, z} of the players mounted on a block (a seat or a bed), one component read per player. */
    private static List<double[]> mountedPlayers(Store<EntityStore> store, World world) {
        List<double[]> out = new ArrayList<>();
        for (PlayerRef p : world.getPlayerRefs()) {
            Ref<EntityStore> ref = p.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            MountedComponent mounted = store.getComponent(ref, MountedComponent.getComponentType());
            if (mounted == null || mounted.getMountedToBlock() == null) {
                continue;
            }
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t != null) {
                out.add(new double[]{t.getPosition().x, t.getPosition().y, t.getPosition().z});
            }
        }
        return out;
    }

    private static boolean nearAPlayer(List<double[]> players, ResidentSpec spec) {
        for (double[] p : players) {
            if (ResidentPlan.near(p[0], p[1], spec, ResidentPlan.RADIUS)) {
                return true;
            }
        }
        return false;
    }

    /** Removes the loaded NPCs of forgotten places and clears the entries of those found. */
    private static void sweepForgotten(Store<EntityStore> store, World world) {
        State st = STATES.computeIfAbsent(world.getName(), k -> new State());
        long now = System.currentTimeMillis();
        for (UUID id : ResidentsRegistry.forgotten(world.getName())) {
            Ref<EntityStore> ref = world.getEntityStore().getRefFromUUID(id);
            if (ref != null && ref.isValid()) {
                store.removeEntity(ref, RemoveReason.REMOVE);
                Telemetry.count("residents.remove");
                forgetNpc(st, id);
                st.forgottenSince.remove(id);
                ResidentsRegistry.clearForgotten(world.getName(), id);
            } else {
                Long since = st.forgottenSince.putIfAbsent(id, now);
                if (forgottenGivenUp(since, now)) {
                    st.forgottenSince.remove(id);
                    ResidentsRegistry.clearForgotten(world.getName(), id);
                }
            }
        }
    }

    // ------------------------------------------------------------------ one spec

    private static void examine(Store<EntityStore> store, World world, State st, ResidentSpec spec, long day, Instant gameTime, long now,
                                long gameSecond, int gameHour) {
        String worldName = world.getName();
        boolean owner = spec.kind() == ResidentSpec.Kind.OWNER;
        Long hired = spec.kind() == ResidentSpec.Kind.PILOT ? ResidentsRegistry.hiredDay(worldName, spec.placeId()) : null;
        boolean departed = owner && ResidentsRegistry.departed(worldName, spec.placeId());
        Set<String> wantedKeys = new HashSet<>();
        List<ResidentPlan.Wanted> wanted = ResidentPlan.wanted(spec, day, hired, gameTime, departed);
        if (VillageLocks.hasTenants(worldName)) {
            wanted = ResidentPlan.withoutRooms(spec, wanted, p -> inRentedRoom(worldName, p));
        }
        for (ResidentPlan.Wanted w : wanted) {
            wantedKeys.add(w.key());
        }
        // Places empty today: the NPC of yesterday goes.
        for (ResidentPlan.Wanted w : ResidentPlan.all(spec)) {
            if (wantedKeys.contains(w.key())) {
                continue;
            }
            if (owner) {
                removeOwner(store, world, st, spec, w.key(), now);
            } else {
                removeEmptyPlace(store, world, st, w, now);
            }
        }
        for (ResidentPlan.Wanted w : wanted) {
            try {
                examinePlace(store, world, st, spec, w, day, now, gameSecond, gameHour);
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Resident %s not examined", w.key());
                Telemetry.error("residents", e, null, null);
            }
        }
    }

    /** Removes the NPC of a place that is empty (today or for good) once the entities of its section are settled. */
    private static void removeEmptyPlace(Store<EntityStore> store, World world, State st, ResidentPlan.Wanted w, long now) {
        String worldName = world.getName();
        UUID id = ResidentsRegistry.uuid(worldName, w.key());
        if (id == null) {
            return;
        }
        if (!settled(world, st, w.key(), standPoint(w.point()), now)) {
            return;
        }
        Ref<EntityStore> ref = world.getEntityStore().getRefFromUUID(id);
        if (ref != null && ref.isValid()) {
            store.removeEntity(ref, RemoveReason.REMOVE);
            Telemetry.count("residents.remove");
        }
        ResidentsRegistry.setUuid(worldName, w.key(), null);
        forgetNpc(st, id);
    }

    /**
     * Removes the NPC of a villager owner that has no place (it left for good, or its bed is gone), once the entities of the sections
     * of both its points are settled: the NPC may stand at either, and one that is not loaded cannot be found.
     */
    private static void removeOwner(Store<EntityStore> store, World world, State st, ResidentSpec spec, String key, long now) {
        String worldName = world.getName();
        UUID id = ResidentsRegistry.uuid(worldName, key);
        if (id == null || !ownerSettled(world, st, spec, key, now)) {
            return;
        }
        Ref<EntityStore> ref = world.getEntityStore().getRefFromUUID(id);
        if (ref != null && ref.isValid()) {
            store.removeEntity(ref, RemoveReason.REMOVE);
            Telemetry.count("residents.remove");
        }
        ResidentsRegistry.setUuid(worldName, key, null);
        forgetNpc(st, id);
    }

    /** Memory key of the settling of one point of a villager owner. */
    private static String ownerReadyKey(String key, boolean lying) {
        return key + (lying ? "#bed" : "#seat");
    }

    /** True when the entities of the sections of the bed and of the day seat of an owner are settled. Both are checked so that their memory advances. */
    private static boolean ownerSettled(World world, State st, ResidentSpec spec, String key, long now) {
        List<ResidentSpec.Point> points = spec.points();
        boolean all = settled(world, st, ownerReadyKey(key, true), standPoint(points.get(ResidentPlan.OWNER_BED)), now);
        if (points.size() > ResidentPlan.OWNER_SEAT) {
            all &= settled(world, st, ownerReadyKey(key, false), standPoint(points.get(ResidentPlan.OWNER_SEAT)), now);
        }
        return all;
    }

    /** True once the entities of the section of a point have been loaded for ENTITY_GRACE_MS. The memory restarts while they are stored away. */
    private static boolean settled(World world, State st, String key, Vector3d at, long now) {
        if (!SectionBlocks.entitiesLoaded(world.getChunkStore(), (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z))) {
            st.ready.remove(key);
            return false;
        }
        Long since = st.ready.putIfAbsent(key, now);
        return since != null && now - since >= ENTITY_GRACE_MS;
    }

    private static void examinePlace(Store<EntityStore> store, World world, State st, ResidentSpec spec, ResidentPlan.Wanted w, long day, long now, long gameSecond, int gameHour) {
        if (spec.kind() == ResidentSpec.Kind.ANIMAL) {
            examineAnimal(store, world, st, spec, w, now, gameSecond, gameHour);
            return;
        }
        String worldName = world.getName();
        boolean owner = spec.kind() == ResidentSpec.Kind.OWNER;
        if (owner && w.seated()) {
            SeatRead daySeat = readSeat(world, w.point(), 0, false);
            if (daySeat.loaded && daySeat.seat == null) {
                // the day seat is gone (its building was changed): the owner stays home
                w = new ResidentPlan.Wanted(w.key(), w.role(), spec.points().get(ResidentPlan.OWNER_BED), false, true);
            }
        }
        Vector3d at = homePoint(spec, w.point());
        float yaw = (float) Math.toRadians(w.point().yaw());
        boolean sits = false;
        boolean standsByBed = false;
        String pose = null;
        if (w.seated() || w.lying() || isPilot(spec)) {
            int index = ResidentPlan.seatIndex(w.key());
            int ordinal = w.seated() && !owner && index >= 0 ? ResidentPlan.seatOrdinal(spec.points(), index) : 0;
            SeatRead read = readSeat(world, w.point(), ordinal, w.lying());
            if (!read.loaded) {
                return; // blocks not in memory: a missing seat block is not believed
            }
            if (read.seat != null && !st.mountedPlayers.isEmpty()
                    && SeatOccupancy.taken(read.seat.position.x, read.seat.position.y, read.seat.position.z, st.mountedPlayers)) {
                // a player already sits or lies there: the resident stands on the free cell beside it, facing the seat, or is removed
                Seat beside = standNextToSeat(world, w.point());
                if (SeatOccupancy.choose(true, beside != null) == SeatOccupancy.Choice.REMOVE) {
                    if (LOGGER.at(Level.FINE).isEnabled()) {
                        LOGGER.at(Level.FINE).log("Place %s is taken by a player and has no free cell beside it: no resident for now", w.key());
                    }
                    if (owner) {
                        removeOwner(store, world, st, spec, w.key(), now);
                    } else {
                        removeEmptyPlace(store, world, st, w, now);
                    }
                    return;
                }
                standsByBed = true;
                at = beside.position;
                yaw = beside.yaw;
            } else if (read.seat != null) {
                sits = true;
                pose = w.lying() ? SLEEP_ANIMATION : SIT_ANIMATION;
                at = read.seat.position;
                yaw = read.seat.yaw;
                if ((!w.seated() && !w.lying()) || ResidentPlan.isBarPatrons(spec)) {
                    Float bar = ResidentPlan.facingBar(settlementOf(worldName, spec), spec, at.x, at.z);
                    if (bar != null) {
                        yaw = bar; // bar patrons and the pilot on a stool face the barkeeper
                    }
                }
            } else if (w.lying() && read.stand != null) {
                standsByBed = true; // a bed without mount point: the owner stands next to it
                at = read.stand.position;
                yaw = read.stand.yaw;
            } else if (w.lying()) {
                if (LOGGER.at(Level.FINE).isEnabled()) {
                    LOGGER.at(Level.FINE).log("Owner place %s holds no bed and no free cell next to it: no owner", w.key());
                }
                removeOwner(store, world, st, spec, w.key(), now);
                return;
            } else if (w.seated()) {
                if (LOGGER.at(Level.FINE).isEnabled()) {
                    LOGGER.at(Level.FINE).log("Patron place %s holds no seat block: no patron today", w.key());
                }
                removeEmptyPlace(store, world, st, w, now);
                return;
            }
        }
        if (!settled(world, st, owner ? ownerReadyKey(w.key(), w.lying()) : w.key(), at, now)) {
            return;
        }
        if (ResidentPlan.roams(spec) && !routeSettled(world, st, spec, w.key(), now)) {
            return; // the waiter or the barkeeper may stand near any point of its round: nothing is decided before all their sections are ready
        }
        Vector3d[] box = searchBox(spec, w, at);
        UUID known = ResidentsRegistry.uuid(worldName, w.key());
        Ref<EntityStore> ref = refOf(world, known);
        boolean fresh = false;
        if (ref == null && owner && !ownerSettled(world, st, spec, w.key(), now)) {
            return; // the owner may be stored away at its other point: nothing is created before both sections are settled
        }
        if (ref == null) {
            Set<UUID> others = registeredOf(worldName, spec, w.key());
            Ref<EntityStore> orphan = null;
            for (Ref<EntityStore> r : ResidentPlan.adoptsOrphans(spec) ? npcsIn(store, w.role(), box[0], box[1]) : List.<Ref<EntityStore>>of()) {
                UUIDComponent c = store.getComponent(r, UUIDComponent.getComponentType());
                if (c != null && !others.contains(c.getUuid())) {
                    orphan = r;
                    break;
                }
            }
            if (orphan != null) {
                ref = orphan;
                Telemetry.count("residents.adopt");
            } else {
                ref = spawn(store, world, st, w, at, yaw);
                if (ref == null) {
                    return;
                }
                Telemetry.count("residents.spawn");
            }
            fresh = true;
            UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
            if (id == null) {
                return;
            }
            ResidentsRegistry.setUuid(worldName, w.key(), id.getUuid());
        }
        UUIDComponent idc = store.getComponent(ref, UUIDComponent.getComponentType());
        if (idc == null) {
            return;
        }
        UUID id = idc.getUuid();
        Gossip gossip = spec.kind() == ResidentSpec.Kind.PATRONS ? clientAt(worldName, st, spec, w.key(), day) : null;

        // The game resets Use when the chunk is reloaded: the wiring is applied again when it is not ours.
        Interactions interactions = store.getComponent(ref, Interactions.getComponentType());
        boolean ours = interactions != null && ROOT_INTERACTION_ID.equals(interactions.getInteractionId(InteractionType.Use));
        ensureSkin(store, st, ref, id, spec, w, day);
        if (fresh || !ours) {
            wire(store, ref, spec, w, day, gossip);
        } else {
            followName(store, ref, spec, w, day, gossip);
        }
        if (fresh && (sits || standsByBed)) {
            MountUtil.unseat(store, ref); // a MountedComponent saved with the world
        }

        Long until = st.gazeUntil.get(id);
        boolean gazing = ResidentLook.gazeHeld(until, now);
        if (until != null && !gazing) {
            st.gazeUntil.remove(id); // the pose below gives the resident its own gaze back
        }
        if (gazing || st.holds.containsKey(id)) {
            // a player talked to it a moment ago, or it is held by a window or a talk: pose and leash are left as they are
        } else if (sits) {
            keepSeated(store, st, ref, id, at, yaw, now, pose);
        } else if (standsByBed) {
            standUp(store, st, ref, id);
            keepStanding(store, ref, at, yaw);
        } else if (spec.kind() == ResidentSpec.Kind.GUESTS) {
            standUp(store, st, ref, id);
            keepStanding(store, ref, at, yaw);
        } else if (spec.kind() == ResidentSpec.Kind.WALKER) {
            standUp(store, st, ref, id);
            ResidentSpec.Point next = ResidentPlan.nextWaiterPoint(spec, now);
            Vector3d to = standPoint(next);
            float toYaw = (float) Math.toRadians(next.yaw());
            setLeash(store, ref, to, toYaw);
            settleGaze(store, ref, to, toYaw);
        } else if (BARKEEPER_ROLE.equals(spec.role())) {
            standUp(store, st, ref, id);
            int index = ResidentPlan.barkeeperIndex(spec, now);
            ResidentSpec.Point next = spec.points().get(index);
            Vector3d to = index == 0 ? homePoint(spec, next) : standPoint(next);
            float toYaw = (float) Math.toRadians(next.yaw());
            setLeash(store, ref, to, toYaw);
            settleGaze(store, ref, to, toYaw);
        } else {
            standUp(store, st, ref, id);
            faceGaze(store, ref, at, yaw);
        }

        Long last = st.lastDuplicateCheck.get(id);
        if (ResidentPlan.removesDuplicates(spec) && (fresh || last == null || now - last >= DUPLICATE_INTERVAL_MS)) {
            st.lastDuplicateCheck.put(id, now);
            removeDuplicates(store, st, worldName, spec, w, id, box);
        }
    }

    /**
     * Keeps the animal of a place. It keeps the AI of the game: no pose, leash, gaze, name, skin or wiring. A registered animal that
     * has no entity for ANIMAL_ABSENCE_MS while its section is settled is dead or gone: the time is kept and the place stays empty for
     * a game day. A registered animal whose role changed (tamed by a player) leaves the place the same way, without ever being removed.
     * The poultry roles follow ResidentPlan.animalStep: the coop of the game removes them at night and gives them back in the morning as
     * new entities, so they are judged only by day, and an unregistered one of the role near the place is taken before any decision.
     * No animal is ever removed, and the generic adoption of orphans never applies.
     */
    private static void examineAnimal(Store<EntityStore> store, World world, State st, ResidentSpec spec, ResidentPlan.Wanted w, long now,
                                      long gameSecond, int gameHour) {
        String worldName = world.getName();
        Vector3d at = standPoint(w.point());
        if (!settled(world, st, w.key(), at, now)) {
            st.animalAbsentSince.remove(w.key());
            return;
        }
        UUID known = ResidentsRegistry.uuid(worldName, w.key());
        Ref<EntityStore> found = known == null ? null : refOf(world, known);
        if (found != null) {
            st.animalAbsentSince.remove(w.key());
            NPCComponent npc = store.getComponent(found, NPCComponent.getComponentType());
            if (ResidentPlan.animalTamed(w.role(), npc == null ? null : npc.getRoleName())) {
                ResidentsRegistry.markDead(worldName, w.key(), null, gameSecond);
            }
            return;
        }
        Long diedAt = known == null ? ResidentsRegistry.diedAt(worldName, w.key()) : null;
        Long since = st.animalAbsentSince.get(w.key());
        ResidentPlan.AnimalStep step = ResidentPlan.animalStep(known != null, ResidentPlan.coopRole(w.role()),
                ResidentPlan.poultryOut(gameHour), ResidentPlan.animalGone(since, now), diedAt, gameSecond);
        switch (step) {
            case CLEAR -> st.animalAbsentSince.remove(w.key());
            case WAIT -> st.animalAbsentSince.putIfAbsent(w.key(), now);
            case DIE, ADOPT_OR_DIE -> {
                if (step == ResidentPlan.AnimalStep.ADOPT_OR_DIE && adoptCoopAnimal(store, st, worldName, spec, w, at, false)) {
                    return;
                }
                st.animalAbsentSince.remove(w.key());
                ResidentsRegistry.markDead(worldName, w.key(), known, gameSecond);
                Telemetry.count("residents.animal.died");
            }
            case SPAWN, ADOPT_OR_SPAWN -> {
                if (step == ResidentPlan.AnimalStep.ADOPT_OR_SPAWN && adoptCoopAnimal(store, st, worldName, spec, w, at, true)) {
                    return;
                }
                st.animalAbsentSince.remove(w.key());
                Ref<EntityStore> ref = spawn(store, world, st, w, at, (float) Math.toRadians(w.point().yaw()));
                if (ref == null) {
                    return;
                }
                UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
                if (id == null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                    return;
                }
                ResidentsRegistry.setUuid(worldName, w.key(), id.getUuid());
                ResidentsRegistry.clearDeath(worldName, w.key());
                Telemetry.count("residents.animal.spawn");
            }
        }
    }

    /**
     * Records as the animal of a place an unregistered animal of its role within COOP_REACH blocks of it (one the coop of the game gave
     * back). The UUIDs of the other places of the settlement are never taken. True when one was found.
     */
    private static boolean adoptCoopAnimal(Store<EntityStore> store, State st, String worldName, ResidentSpec spec, ResidentPlan.Wanted w,
                                           Vector3d at, boolean clearDeath) {
        Set<UUID> others = registeredOf(worldName, spec, w.key());
        Vector3d min = new Vector3d(at.x - ResidentPlan.COOP_REACH, at.y - ResidentPlan.COOP_BELOW, at.z - ResidentPlan.COOP_REACH);
        Vector3d max = new Vector3d(at.x + ResidentPlan.COOP_REACH, at.y + ResidentPlan.COOP_ABOVE, at.z + ResidentPlan.COOP_REACH);
        for (Ref<EntityStore> r : npcsIn(store, w.role(), min, max)) {
            UUIDComponent c = store.getComponent(r, UUIDComponent.getComponentType());
            if (c == null || others.contains(c.getUuid())) {
                continue;
            }
            st.animalAbsentSince.remove(w.key());
            ResidentsRegistry.setUuid(worldName, w.key(), c.getUuid());
            if (clearDeath) {
                ResidentsRegistry.clearDeath(worldName, w.key());
            }
            Telemetry.count("residents.adopt");
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ entities

    private static Ref<EntityStore> refOf(World world, UUID id) {
        if (id == null) {
            return null;
        }
        Ref<EntityStore> ref = world.getEntityStore().getRefFromUUID(id);
        return ref != null && ref.isValid() ? ref : null;
    }

    /**
     * UUIDs recorded for the places of the settlement of a spec that have the same role, other than {@code except}: they belong to a
     * neighbour (a bar stool next to a table seat) and are neither orphans nor duplicates.
     */
    private static Set<UUID> registeredOf(String worldName, ResidentSpec spec, String except) {
        return protectedUuids(settlementOf(worldName, spec), spec.role(), except, key -> ResidentsRegistry.uuid(worldName, key));
    }

    /** Id of the settlement whose declared specs hold a spec, or null. */
    static String settlementIdOf(String worldName, ResidentSpec spec) {
        Map<String, List<ResidentSpec>> declared = DECLARED.get(worldName);
        return declared == null ? null : settlementIdOf(declared, spec);
    }

    /** Key of the entry of {@code declared} whose list holds a spec, or null. Pure. */
    static String settlementIdOf(Map<String, List<ResidentSpec>> declared, ResidentSpec spec) {
        for (Map.Entry<String, List<ResidentSpec>> e : declared.entrySet()) {
            if (e.getValue().contains(spec)) {
                return e.getKey();
            }
        }
        return null;
    }

    /** The specs declared for the settlement of a spec (the spec alone when it is not declared). */
    private static List<ResidentSpec> settlementOf(String worldName, ResidentSpec spec) {
        Map<String, List<ResidentSpec>> declared = DECLARED.get(worldName);
        if (declared != null) {
            for (List<ResidentSpec> specs : declared.values()) {
                if (specs.contains(spec)) {
                    return specs;
                }
            }
        }
        return List.of(spec);
    }

    /** UUIDs registered for every place of every spec of a role, except the place {@code except}. Pure. */
    static Set<UUID> protectedUuids(List<ResidentSpec> specs, String role, String except, java.util.function.Function<String, UUID> lookup) {
        Set<UUID> out = new HashSet<>();
        for (ResidentSpec s : specs) {
            if (!s.role().equals(role)) {
                continue;
            }
            for (ResidentPlan.Wanted w : ResidentPlan.all(s)) {
                if (!w.key().equals(except)) {
                    UUID id = lookup.apply(w.key());
                    if (id != null) {
                        out.add(id);
                    }
                }
            }
        }
        return out;
    }

    /** NPCs of a role standing in a box. On the world thread. */
    private static List<Ref<EntityStore>> npcsIn(Store<EntityStore> store, String role, Vector3d min, Vector3d max) {
        List<Ref<EntityStore>> out = new ArrayList<>();
        for (Ref<EntityStore> ref : TargetUtil.getAllEntitiesInBox(min, max, store)) {
            if (ref == null || !ref.isValid()) {
                continue;
            }
            NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
            if (npc != null && role.equals(npc.getRoleName())) {
                out.add(ref);
            }
        }
        return out;
    }

    /** Box in which orphans are adopted and duplicates removed: 1.5 blocks around the point, around the whole round for a waiter. */
    private static Vector3d[] searchBox(ResidentSpec spec, ResidentPlan.Wanted w, Vector3d at) {
        Vector3d min = new Vector3d(at);
        Vector3d max = new Vector3d(at);
        if (ResidentPlan.roams(spec)) {
            for (ResidentSpec.Point p : spec.points()) {
                Vector3d q = standPoint(p);
                min.min(q);
                max.max(q);
            }
        }
        return new Vector3d[]{new Vector3d(min.x - BOX, min.y - 0.5, min.z - BOX), new Vector3d(max.x + BOX, max.y + 2.5, max.z + BOX)};
    }

    /** True when the entities of the sections of every point of a round are settled. Every point is checked so that its memory advances. */
    private static boolean routeSettled(World world, State st, ResidentSpec spec, String key, long now) {
        boolean all = true;
        List<ResidentSpec.Point> points = spec.points();
        for (int i = 0; i < points.size(); i++) {
            all &= settled(world, st, key + "#" + i, standPoint(points.get(i)), now);
        }
        return all;
    }

    private static void removeDuplicates(Store<EntityStore> store, State st, String worldName, ResidentSpec spec, ResidentPlan.Wanted w, UUID keep, Vector3d[] box) {
        Set<UUID> others = registeredOf(worldName, spec, w.key());
        Map<UUID, Ref<EntityStore>> byId = new HashMap<>();
        List<UUID> ids = new ArrayList<>();
        for (Ref<EntityStore> r : npcsIn(store, w.role(), box[0], box[1])) {
            UUIDComponent c = store.getComponent(r, UUIDComponent.getComponentType());
            if (c != null && !others.contains(c.getUuid())) {
                byId.put(c.getUuid(), r);
                ids.add(c.getUuid());
            }
        }
        for (UUID dup : ResidentPlan.duplicates(ids, keep)) {
            store.removeEntity(byId.get(dup), RemoveReason.REMOVE);
            Telemetry.count("residents.duplicate");
            forgetNpc(st, dup);
        }
    }

    private static Ref<EntityStore> spawn(Store<EntityStore> store, World world, State st, ResidentPlan.Wanted w, Vector3d at, float yaw) {
        NPCPlugin plugin = NPCPlugin.get();
        if (plugin == null || plugin.getIndex(w.role()) < 0) {
            if (st.missingRoles.add(w.role())) {
                LOGGER.at(Level.WARNING).log("Role %s not found: no resident for %s", w.role(), w.key());
            }
            return null;
        }
        Pair<Ref<EntityStore>, com.hypixel.hytale.server.core.universe.world.npc.INonPlayerCharacter> p =
                plugin.spawnNPC(store, w.role(), null, at, yawRotation(yaw));
        if (p == null || p.first() == null || !p.first().isValid()) {
            if (LOGGER.at(Level.FINE).isEnabled()) {
                LOGGER.at(Level.FINE).log("Resident %s not created, left to the next examination", w.key());
            }
            return null;
        }
        return p.first();
    }

    // ------------------------------------------------------------------ wiring, skin, gaze

    /** Name used in the language keys of a role: "Village_Barkeeper" gives "barkeeper". */
    static String roleKey(String role) {
        String r = role.startsWith("Village_") ? role.substring("Village_".length()) : role;
        return r.toLowerCase(java.util.Locale.ROOT);
    }

    /** Makes an NPC entity a resident: invulnerable, talkable, named. Safe to call again. */
    private static void wire(Store<EntityStore> store, Ref<EntityStore> ref, ResidentSpec spec, ResidentPlan.Wanted w, long day, Gossip gossip) {
        store.putComponent(ref, Invulnerable.getComponentType(), Invulnerable.INSTANCE);
        store.ensureComponent(ref, Interactable.getComponentType());
        Interactions interactions = store.getComponent(ref, Interactions.getComponentType());
        if (interactions == null) {
            interactions = new Interactions();
            store.putComponent(ref, Interactions.getComponentType(), interactions);
        }
        interactions.setInteractionId(InteractionType.Use, ROOT_INTERACTION_ID);
        interactions.setInteractionHint(HINT);
        followName(store, ref, spec, w, day, gossip);
    }

    private static boolean isPilot(ResidentSpec spec) {
        return PILOT_ROLE.equals(spec.role());
    }

    /** Patrons, guests and the peddler change look and name with the day, as does the pilot. */
    static boolean changesWithDay(ResidentSpec spec) {
        return isPilot(spec) || spec.kind() == ResidentSpec.Kind.PATRONS || spec.kind() == ResidentSpec.Kind.GUESTS
                || spec.kind() == ResidentSpec.Kind.PEDDLER;
    }

    /** Gender of the look and the first name of a resident: always female for the witch, drawn from the seed for the others. */
    static PilotLook.Gender genderOf(ResidentSpec spec, long seed) {
        return WITCH_ROLE.equals(spec.role()) ? PilotLook.Gender.FEMALE : PilotLook.gender(seed);
    }

    /** Seed of the look and the first name of a resident of a place on a day. */
    static long lookSeed(ResidentSpec spec, String key, long day) {
        return ResidentLook.seed(isPilot(spec), changesWithDay(spec), spec.seed(), key, day);
    }

    /** First name of a villager owner (the one its plate shows: an owner does not change with the day), null for any other resident. Any thread. */
    static String ownerFirstName(ResidentSpec spec) {
        if (spec == null || spec.kind() != ResidentSpec.Kind.OWNER) {
            return null;
        }
        return firstNameOf(spec, 0);
    }

    /**
     * First names of the named residents of one settlement on a day, by place id: each draws its own name from its look seed, and a
     * name already taken in the settlement moves to the next free name of the same list. The residents that keep their name every
     * day are served first, in the order of their place ids, then those that change with the day (the pilot and the peddler), so a daily name never
     * pushes a lasting one aside. Pure.
     */
    static Map<String, String> distinctNames(List<ResidentSpec> specs, long day) {
        return distinctNames(specs, day, Set.of());
    }

    /** Same, with names already taken before any resident (the masters of the stations of the settlement). Pure. */
    static Map<String, String> distinctNames(List<ResidentSpec> specs, long day, Set<String> reserved) {
        return distinctNames(specs, day, reserved, k -> true);
    }

    /** Same, where only the seats {@code registered} accepts can be the client of the day of their tavern. Pure. */
    static Map<String, String> distinctNames(List<ResidentSpec> specs, long day, Set<String> reserved, java.util.function.Predicate<String> registered) {
        List<ResidentSpec> named = new ArrayList<>();
        for (ResidentSpec spec : specs) {
            if (!nameless(spec)) {
                named.add(spec);
            }
        }
        named.sort(java.util.Comparator.comparing((ResidentSpec spec) -> changesWithDay(spec)).thenComparing(ResidentSpec::placeId));
        Map<String, String> out = new HashMap<>();
        Set<String> taken = new HashSet<>(reserved);
        for (ResidentSpec spec : named) {
            if (out.containsKey(spec.placeId())) {
                continue;
            }
            long seed = lookSeed(spec, spec.placeId(), day);
            out.put(spec.placeId(), takeName(seed, genderOf(spec, seed), taken));
        }
        // The client of the day of each tavern comes after the lasting names and the pilot, so he never pushes one aside.
        Map<String, String> clients = new java.util.TreeMap<>();
        for (ResidentSpec spec : specs) {
            if (TavernClients.isClientSpec(spec)) {
                String tavern = TavernClients.tavernId(spec.placeId());
                if (!clients.containsKey(tavern)) {
                    String key = TavernClients.dailyClientKey(specs, tavern, day, registered);
                    if (key != null) {
                        clients.put(tavern, key);
                    }
                }
            }
        }
        for (String key : clients.values()) {
            ResidentSpec seat = TavernClients.specOfKey(specs, key);
            if (seat != null) {
                long seed = lookSeed(seat, key, day);
                out.put(key, takeName(seed, genderOf(seat, seed), taken));
            }
        }
        return out;
    }

    /** The first name a look seed draws among the names of its gender, or the next free one after it; the name is added to {@code taken}. Pure. */
    private static String takeName(long seed, PilotLook.Gender gender, Set<String> taken) {
        List<String> list = PilotLook.names(gender);
        int start = PilotLook.nameIndex(seed, list.size());
        String name = list.get(start);
        for (int k = 0; k < list.size(); k++) {
            String candidate = list.get((start + k) % list.size());
            if (!taken.contains(candidate)) {
                name = candidate;
                break;
            }
        }
        taken.add(name);
        return name;
    }

    /** How far around the points of a settlement a station master counts as one of its own, in blocks. */
    static final int MASTER_NAME_MARGIN = 64;

    /** First names of the station masters whose cell lies within MASTER_NAME_MARGIN of the box of the points of a settlement. */
    private static Set<String> masterNamesNear(String worldName, List<ResidentSpec> specs) {
        Set<String> out = new HashSet<>();
        try {
            for (TransitNetwork.Station st : TransitNetwork.get().stations(worldName)) {
                if (st.master != null && near(specs, st.master.x, st.master.z, MASTER_NAME_MARGIN)) {
                    out.add(StationMaster.masterFirstName(st.world, st.origin));
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.FINE).withCause(e).log("Station master names not read");
        }
        return out;
    }

    /** True when a column lies within margin of the box of the points of the specs. Pure. */
    static boolean near(List<ResidentSpec> specs, int x, int z, int margin) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (ResidentSpec spec : specs) {
            for (ResidentSpec.Point p : spec.points()) {
                minX = Math.min(minX, p.x());
                maxX = Math.max(maxX, p.x());
                minZ = Math.min(minZ, p.z());
                maxZ = Math.max(maxZ, p.z());
            }
        }
        return minX != Integer.MAX_VALUE && x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
    }

    /**
     * First name of a named resident on a day: the distinct name of its settlement when it is declared, else the name its look seed
     * draws. Any thread.
     */
    static String firstNameOf(ResidentSpec spec, long day) {
        for (Map.Entry<String, Map<String, List<ResidentSpec>>> world : DECLARED.entrySet()) {
            for (List<ResidentSpec> specs : world.getValue().values()) {
                if (specs.contains(spec)) {
                    String name = distinctNames(specs, day, masterNamesNear(world.getKey(), specs)).get(spec.placeId());
                    if (name != null) {
                        return name;
                    }
                }
            }
        }
        long seed = lookSeed(spec, spec.placeId(), day);
        return PilotLook.firstName(seed, genderOf(spec, seed));
    }

    // ------------------------------------------------------------------ the client of the day of a tavern

    /** A tavern or an inn: its identifier (settlement id, then the index of the building) and the point of its barkeeper, used to measure the places told about. */
    record Tavern(String id, int x, int z) {
    }

    /** The tavern of a client or barkeeper spec, or null when it has no barkeeper. Any thread. */
    static Tavern tavernOf(String worldName, ResidentSpec spec) {
        ResidentSpec bar = ResidentPlan.barkeeperOf(settlementOf(worldName, spec), spec);
        if (bar == null) {
            return null;
        }
        ResidentSpec.Point p = bar.points().get(0);
        return new Tavern(TavernClients.tavernId(bar.placeId()), p.x(), p.z());
    }

    /** The spec declared under a place id, or null. Any thread. */
    static ResidentSpec specById(String worldName, String placeId) {
        Map<String, List<ResidentSpec>> declared = DECLARED.get(worldName);
        if (declared != null) {
            for (List<ResidentSpec> specs : declared.values()) {
                for (ResidentSpec spec : specs) {
                    if (spec.placeId().equals(placeId)) {
                        return spec;
                    }
                }
            }
        }
        return null;
    }

    /** The client of the day of the tavern of a spec on a day, or null when no seat is taken that day. On the world thread. */
    static Gossip gossipOf(World world, ResidentSpec spec, long day) {
        State st = STATES.computeIfAbsent(world.getName(), k -> new State());
        return gossipOf(world.getName(), st, spec, day);
    }

    /** The client of the day when the seat of {@code key} is his and his barkeeper has named him that day, else null. */
    private static Gossip clientAt(String worldName, State st, ResidentSpec spec, String key, long day) {
        Gossip g = gossipOf(worldName, st, spec, day);
        if (g == null || !key.equals(g.key())) {
            return null;
        }
        Long revealed = st.revealedDay.get(TavernClients.tavernId(spec.placeId()));
        return revealed != null && revealed == day ? g : null;
    }

    private static Gossip gossipOf(String worldName, State st, ResidentSpec spec, long day) {
        String tavern = TavernClients.tavernId(spec.placeId());
        Gossip g = st.gossip.get(tavern);
        long now = System.currentTimeMillis();
        if (g == null || !g.valid(day, now)) {
            List<ResidentSpec> specs = settlementOf(worldName, spec);
            // One snapshot of the registry, so that the seat and the first name come from the same set of residents.
            Set<String> present = new HashSet<>();
            for (ResidentSpec s : specs) {
                if (TavernClients.isClientSpec(s)) {
                    for (ResidentPlan.Wanted w : ResidentPlan.wanted(s, day, null)) {
                        if (ResidentsRegistry.uuid(worldName, w.key()) != null) {
                            present.add(w.key());
                        }
                    }
                }
            }
            String key = TavernClients.dailyClientKey(specs, tavern, day, present::contains);
            String name = key == null ? null : distinctNames(specs, day, masterNamesNear(worldName, specs), present::contains).get(key);
            ResidentSpec seat = key == null ? null : TavernClients.specOfKey(specs, key);
            PilotLook.Gender gender = seat == null ? PilotLook.Gender.FEMALE : genderOf(seat, lookSeed(seat, key, day));
            g = new Gossip(day, key, name, gender, floorOf(specs, spec, key, day), key == null ? now + NO_CLIENT_RETRY_MS : 0L);
            st.gossip.put(tavern, g);
        }
        return g.key() == null || g.name() == null ? null : g;
    }

    /** The floor of the seat of {@code key} against the barkeeper of its building; the same floor when either point is unknown. */
    private static TavernClients.Floor floorOf(List<ResidentSpec> specs, ResidentSpec spec, String key, long day) {
        ResidentSpec.Point seat = key == null ? null : TavernClients.seatPoint(specs, key, day);
        ResidentSpec bar = ResidentPlan.barkeeperOf(specs, spec);
        if (seat == null || bar == null || bar.points().isEmpty()) {
            return TavernClients.Floor.SAME;
        }
        return TavernClients.floorOf(seat.y(), bar.points().get(0).y());
    }

    /** True when the cell is the owner sign cell (second point) of a villager owner. Pure. */
    static boolean isOwnerSignCell(ResidentSpec spec, int x, int y, int z) {
        if (spec == null || spec.kind() != ResidentSpec.Kind.OWNER || spec.points().size() <= 1) {
            return false;
        }
        ResidentSpec.Point p = spec.points().get(1);
        return p.x() == x && p.y() == y && p.z() == z;
    }

    /** First name of the villager owner whose sign is at this cell of the world, from the declared residents, or null. Any thread. */
    static String ownerAt(String worldName, int x, int y, int z) {
        Map<String, List<ResidentSpec>> settlements = DECLARED.get(worldName);
        if (settlements == null) {
            return null;
        }
        for (List<ResidentSpec> list : settlements.values()) {
            String name = ownerNameIn(list, x, y, z, place -> ResidentsRegistry.departed(worldName, place));
            if (name != null) {
                return name;
            }
        }
        return null;
    }

    /** The declared villager owner whose sign is at this cell of the world and whose place has not departed, or null. Any thread, never throws. */
    static ResidentSpec ownerSpecAt(String worldName, int x, int y, int z) {
        try {
            Map<String, List<ResidentSpec>> settlements = DECLARED.get(worldName);
            if (settlements == null) {
                return null;
            }
            for (List<ResidentSpec> list : settlements.values()) {
                ResidentSpec spec = ownerSpecIn(list, x, y, z, place -> ResidentsRegistry.departed(worldName, place));
                if (spec != null) {
                    return spec;
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }

    /** First owner spec among the specs whose sign is at this cell and whose place has not departed, or null. Pure. */
    static ResidentSpec ownerSpecIn(List<ResidentSpec> specs, int x, int y, int z, java.util.function.Predicate<String> departed) {
        for (ResidentSpec spec : specs) {
            if (isOwnerSignCell(spec, x, y, z) && !departed.test(spec.placeId())) {
                return spec;
            }
        }
        return null;
    }

    /** First name of the owner among the specs whose sign is at this cell and whose place has not departed, or null. Pure. */
    static String ownerNameIn(List<ResidentSpec> specs, int x, int y, int z, java.util.function.Predicate<String> departed) {
        for (ResidentSpec spec : specs) {
            if (isOwnerSignCell(spec, x, y, z) && !departed.test(spec.placeId())) {
                return ownerFirstName(spec);
            }
        }
        return null;
    }

    /** Role of the clients and the inn guests: they have no name. */
    static final String PATRON_ROLE = "Village_Patron";

    /** True for a resident without a first name: no plate above its head, the title alone as display name. */
    static boolean nameless(ResidentSpec spec) {
        return PATRON_ROLE.equals(spec.role());
    }

    /**
     * Gives the resident its first name: the plate above the head shows it and the display name carries it with the role. Only
     * written when the plate shows another name (the name of a resident that changes with the day follows the day). A patron or a
     * guest has no plate (the component is removed) and the title alone as display name, except the client of the day of a tavern
     * once his barkeeper has named him ({@code gossip}, otherwise null), who is named like the others with the gossip title of his gender.
     */
    private static void followName(Store<EntityStore> store, Ref<EntityStore> ref, ResidentSpec spec, ResidentPlan.Wanted w, long day,
                                   Gossip gossip) {
        if (gossip != null) {
            putName(store, ref, gossip.name(), "village.resident.gossip.name." + (gossip.gender() == PilotLook.Gender.MALE ? "male" : "female"));
            return;
        }
        if (nameless(spec)) {
            boolean named = store.getComponent(ref, DisplayNameComponent.getComponentType()) != null;
            Nameplate plate = store.getComponent(ref, Nameplate.getComponentType());
            if (plate == null && named) {
                return;
            }
            if (plate != null) {
                store.tryRemoveComponent(ref, Nameplate.getComponentType());
            }
            store.putComponent(ref, DisplayNameComponent.getComponentType(),
                    new DisplayNameComponent(Texts.t("village.resident." + roleKey(spec.role()) + ".title")));
            return;
        }
        putName(store, ref, firstNameOf(spec, day), "village.resident." + roleKey(spec.role()) + ".name");
    }

    /** Sets the plate to the first name and the display name to the text of the key (parameter {name}), only when the plate shows another name. */
    private static void putName(Store<EntityStore> store, Ref<EntityStore> ref, String first, String nameKey) {
        Nameplate plate = store.ensureAndGetComponent(ref, Nameplate.getComponentType());
        if (first.equals(plate.getText()) && store.getComponent(ref, DisplayNameComponent.getComponentType()) != null) {
            return;
        }
        plate.setText(first); // the game's own nameplate above the head takes a plain string: the first name
        store.putComponent(ref, DisplayNameComponent.getComponentType(), new DisplayNameComponent(Texts.t(nameKey).param("name", first)));
    }

    /**
     * Puts the skin once per NPC and look: drawn from the look seed of the place ({@link #lookSeed}), gendered with natural hair
     * colours, the pilot also in the outfit of an aviator, the trapper, the farmer, the witch and the peddler in their own (the witch always female, with her own haircut). A refused skin falls back to the plain draw, and none is ever
     * put unvalidated except that draw (a refused skin crashes the client).
     */
    private static void ensureSkin(Store<EntityStore> store, State st, Ref<EntityStore> ref, UUID id, ResidentSpec spec,
                                   ResidentPlan.Wanted w, long day) {
        boolean pilot = isPilot(spec);
        String key = id + ":" + (changesWithDay(spec) ? day : 0);
        PlayerSkinComponent have = store.getComponent(ref, PlayerSkinComponent.getComponentType());
        if (have != null && have.getPlayerSkin() != null && st.skinned.contains(key)) {
            return;
        }
        st.skinned.add(key);
        try {
            CosmeticsModule cosmetics = CosmeticsModule.get();
            long seed = lookSeed(spec, w.key(), day);
            PlayerSkin drawn = cosmetics.generateRandomSkin(new Random(seed));
            if (drawn == null) {
                return;
            }
            PlayerSkin chosen = new PlayerSkin(drawn);
            String outfit = pilot ? AirshipCrew.OUTFIT
                    : TRAPPER_ROLE.equals(spec.role()) ? TRAPPER_OUTFIT : FARMER_ROLE.equals(spec.role()) ? FARMER_OUTFIT
                    : WITCH_ROLE.equals(spec.role()) ? WITCH_OUTFIT
                    : PEDDLER_ROLE.equals(spec.role()) ? PEDDLER_OUTFIT : null;
            // first accepted wins: gendered with natural hair, gendered, then the plain draw in the outfit (a pilot, a trapper, a farmer, a witch or a peddler keeps the outfit)
            boolean found = false;
            for (int attempt = 0; attempt < 3 && !found; attempt++) {
                PlayerSkin dressed = new PlayerSkin(drawn);
                if (attempt < 2) {
                    PilotLook.applyGender(dressed, seed, attempt == 0, genderOf(spec, seed));
                }
                if (outfit != null) {
                    AirshipCrew.applyOutfit(dressed, outfit);
                } else if (attempt == 2) {
                    break;
                }
                if (WITCH_ROLE.equals(spec.role())) {
                    dressed.haircut = PilotLook.replaceId(dressed.haircut, WITCH_HAIRCUT);
                    dressed.facialHair = null;
                }
                if (valid(cosmetics, dressed)) {
                    chosen = dressed;
                    found = true;
                }
            }
            if (!found && WITCH_ROLE.equals(spec.role())) {
                // the witch never wears a beard, even in the plain draw (a skin without facial hair is always accepted)
                chosen.facialHair = null;
            }
            PlayerSkinComponent c = new PlayerSkinComponent(chosen);
            c.setNetworkOutdated(); // sent again to the clients that already see the resident
            store.putComponent(ref, PlayerSkinComponent.getComponentType(), c);
        } catch (Exception e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Look of resident %s not applied", w.key());
            Telemetry.error("residents", e, null, null);
        }
    }

    private static boolean valid(CosmeticsModule cosmetics, PlayerSkin skin) {
        try {
            cosmetics.validateSkin(skin);
            return true;
        } catch (Exception refused) {
            LOGGER.at(Level.WARNING).log("Resident look refused (%s)", refused.getMessage());
            return false;
        }
    }

    /** Feet of a resident standing in a cell: its centre, a little above the floor. Pure. */
    static Vector3d standPoint(ResidentSpec.Point p) {
        return new Vector3d(p.x() + 0.5, p.y() + 0.05, p.z() + 0.5);
    }

    /** Where a resident stands at the point that is its place: the barkeeper stands forward of the cell centre, against the counter. */
    static Vector3d homePoint(ResidentSpec spec, ResidentSpec.Point p) {
        Vector3d at = standPoint(p);
        if (BARKEEPER_ROLE.equals(spec.role())) {
            double[] xz = ResidentPlan.barkeeperHome(p);
            return new Vector3d(xz[0], at.y, xz[1]);
        }
        return at;
    }

    private static Rotation3f yawRotation(float yaw) {
        Rotation3f r = new Rotation3f();
        r.setYaw(yaw);
        return r;
    }

    /** Sets the gaze of a standing resident when it drifted (the game reloads the entity with its saved rotation). */
    private static void faceGaze(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d at, float yaw) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        if (t == null) {
            return;
        }
        if (ResidentLook.yawDelta(t.getRotation().yaw(), yaw) > YAW_DRIFT) {
            store.putComponent(ref, Teleport.getComponentType(), new Teleport(new Vector3d(t.getPosition()), yawRotation(yaw)).withoutVelocityReset());
            setLeash(store, ref, at, yaw);
        }
    }

    /**
     * Gaze of a resident that its leash drives (the barkeeper, the waiter at each stop): once it is at the point of its leash it takes
     * the gaze of that point, set again only when it differs. Walking residents are left alone.
     */
    private static void settleGaze(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d point, float yaw) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        if (t == null || Math.hypot(t.getPosition().x - point.x, t.getPosition().z - point.z) > LEASH_ARRIVED) {
            return;
        }
        if (ResidentLook.yawDelta(t.getRotation().yaw(), yaw) > YAW_DRIFT) {
            store.putComponent(ref, Teleport.getComponentType(), new Teleport(new Vector3d(t.getPosition()), yawRotation(yaw)).withoutVelocityReset());
        }
    }

    /**
     * A player talked to a resident: it turns towards the player and keeps that gaze for {@link ResidentLook#GAZE_HOLD_MS} (a new hold starts only when none is running), during
     * which the examination leaves its pose and leash alone. A standing resident turns its body (Teleport sets body and head), a
     * waiter or barkeeper also stops on the spot, a seated patron, pilot or peddler (Frozen) turns only its head (HeadRotation), within 80 degrees of its body.
     * Never throws. On the world thread.
     */
    static void lookAt(World world, Store<EntityStore> store, Ref<EntityStore> npc, Ref<EntityStore> player, ResidentSpec spec) {
        try {
            TransformComponent n = store.getComponent(npc, TransformComponent.getComponentType());
            TransformComponent p = store.getComponent(player, TransformComponent.getComponentType());
            UUIDComponent id = store.getComponent(npc, UUIDComponent.getComponentType());
            if (n == null || p == null || id == null) {
                return;
            }
            State state = STATES.computeIfAbsent(world.getName(), k -> new State());
            long now = System.currentTimeMillis();
            if (ResidentLook.gazeHeld(state.gazeUntil.get(id.getUuid()), now)) {
                return; // a hold is running: it ends on time, a new one starts after it
            }
            float toPlayer = ResidentLook.yawTowards(n.getPosition().x, n.getPosition().z, p.getPosition().x, p.getPosition().z);
            if (turnsHeadOnly(store, npc, spec)) {
                HeadRotation head = store.getComponent(npc, HeadRotation.getComponentType());
                if (head == null) {
                    return;
                }
                Rotation3f r = new Rotation3f(head.getRotation());
                r.setYaw(ResidentLook.headYaw(n.getRotation().yaw(), toPlayer));
                head.setRotation(r);
            } else {
                store.putComponent(npc, Teleport.getComponentType(), new Teleport(new Vector3d(n.getPosition()), yawRotation(toPlayer)).withoutVelocityReset());
                if (ResidentPlan.roams(spec) || BARKEEPER_ROLE.equals(spec.role())) {
                    setLeash(store, npc, new Vector3d(n.getPosition()), toPlayer);
                }
            }
            state.gazeUntil.put(id.getUuid(), ResidentLook.holdUntil(null, now));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Resident did not turn to the player");
            Telemetry.error("residents", e, null, null);
        }
    }

    /** True for a resident that turns only its head towards a player: a patron, the peddler, or a frozen (seated) pilot or owner. */
    private static boolean turnsHeadOnly(Store<EntityStore> store, Ref<EntityStore> npc, ResidentSpec spec) {
        return spec.kind() == ResidentSpec.Kind.PATRONS || spec.kind() == ResidentSpec.Kind.PEDDLER
                || ((isPilot(spec) || spec.kind() == ResidentSpec.Kind.OWNER) && store.getComponent(npc, Frozen.getComponentType()) != null);
    }

    /**
     * A merchant's shop window opened for a player: the merchant stops its round and keeps facing the player until the window closes
     * ({@link #releaseShop}) or the hold goes stale ({@link #tickHolds}, 8 blocks). A second player who opens the same merchant takes the
     * hold over: the merchant then faces that player, and the first player's window closing releases nothing. Never throws. On the world thread.
     */
    static void holdForShop(World world, UUID npc, UUID player) {
        hold(world, npc, player, ResidentLook.WINDOW_HOLD_DISTANCE, 0, true);
    }

    /**
     * A player talked to a walking resident that has no window (the waiter): it stops its round and keeps facing the player for at
     * least {@link ResidentLook#TALK_HOLD_MIN_MS}, then for as long as the player stays within {@link ResidentLook#TALK_HOLD_DISTANCE}
     * blocks ({@link #tickHolds}), for at most 5 minutes. A second player who talks to it takes the hold over. Never throws. On the world thread.
     */
    static void holdForTalk(World world, UUID npc, UUID player) {
        hold(world, npc, player, ResidentLook.TALK_HOLD_DISTANCE, ResidentLook.TALK_HOLD_MIN_MS, false);
    }

    private static void hold(World world, UUID npc, UUID player, double releaseDistance, long minMs, boolean window) {
        try {
            if (world == null || npc == null || player == null) {
                return;
            }
            ResidentSpec spec = placeOf(world, npc);
            if (spec == null) {
                return;
            }
            State st = STATES.computeIfAbsent(world.getName(), k -> new State());
            st.holds.put(npc, new ResidentHold(player, System.currentTimeMillis(), spec, releaseDistance, minMs, window));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Resident not held");
            Telemetry.error("residents", e, null, null);
        }
    }

    /** True for a walking resident that has no window to open: a talk to it holds it in place ({@link #holdForTalk}). Pure. */
    static boolean holdsOnTalk(ResidentSpec spec) {
        return spec.kind() == ResidentSpec.Kind.WALKER && spec.shop() == null;
    }

    /** The shop window of {@code player} closed: the merchant is released, but only if that player still holds it. Never throws. On the world thread. */
    static void releaseShop(World world, UUID npc, UUID player) {
        try {
            State st = world == null ? null : STATES.get(world.getName());
            if (st == null || npc == null) {
                return;
            }
            ResidentHold hold = st.holds.get(npc);
            if (hold != null && hold.window() && hold.player().equals(player)) {
                st.holds.remove(npc);
                st.gazeUntil.remove(npc); // the round starts again at the next examination
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Merchant not released");
            Telemetry.error("residents", e, null, null);
        }
    }

    /**
     * Once per examination, for the held residents only (nothing when none): releases a hold that went stale ({@link ResidentLook#holdStale}:
     * player beyond the release distance of the hold once its minimum duration ran, not found or in another world, hold older than 5
     * minutes, resident gone), and turns the others towards the
     * player's current position when the heading changed by more than 5 degrees (the body of a standing resident, the head of a seated one).
     * Never throws. On the world thread.
     */
    private static void tickHolds(Store<EntityStore> store, World world, State st, long now) {
        if (st.holds.isEmpty()) {
            return;
        }
        for (java.util.Iterator<Map.Entry<UUID, ResidentHold>> it = st.holds.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, ResidentHold> e = it.next();
            try {
                if (!examineHold(store, world, e.getKey(), e.getValue(), now)) {
                    it.remove();
                    st.gazeUntil.remove(e.getKey());
                }
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("Resident hold not examined");
                Telemetry.error("residents", ex, null, null);
                it.remove();
                st.gazeUntil.remove(e.getKey());
            }
        }
    }

    /** One hold: false when it is over, otherwise the resident turned to the player if needed and true. */
    private static boolean examineHold(Store<EntityStore> store, World world, UUID npcId, ResidentHold hold, long now) {
        Ref<EntityStore> npc = world.getEntityStore().getRefFromUUID(npcId);
        if (npc == null || !npc.isValid()) {
            return false;
        }
        Ref<EntityStore> player = null;
        for (PlayerRef other : world.getPlayerRefs()) {
            if (other.getUuid().equals(hold.player())) {
                player = other.getReference();
                break;
            }
        }
        TransformComponent n = store.getComponent(npc, TransformComponent.getComponentType());
        TransformComponent p = player == null || !player.isValid() ? null : store.getComponent(player, TransformComponent.getComponentType());
        if (n == null || p == null) {
            return false;
        }
        double distanceSq = new Vector3d(n.getPosition()).distanceSquared(new Vector3d(p.getPosition()));
        if (ResidentLook.holdStale(distanceSq, hold.releaseDistance(), hold.minMs(), hold.sinceMs(), now)) {
            return false;
        }
        float toPlayer = ResidentLook.yawTowards(n.getPosition().x, n.getPosition().z, p.getPosition().x, p.getPosition().z);
        if (turnsHeadOnly(store, npc, hold.spec())) {
            HeadRotation head = store.getComponent(npc, HeadRotation.getComponentType());
            float wanted = ResidentLook.headYaw(n.getRotation().yaw(), toPlayer);
            if (head != null && ResidentLook.holdTurnNeeded(head.getRotation().yaw(), wanted)) {
                Rotation3f r = new Rotation3f(head.getRotation());
                r.setYaw(wanted);
                head.setRotation(r);
            }
        } else if (ResidentLook.holdTurnNeeded(n.getRotation().yaw(), toPlayer)) {
            store.putComponent(npc, Teleport.getComponentType(), new Teleport(new Vector3d(n.getPosition()), yawRotation(toPlayer)).withoutVelocityReset());
            setLeash(store, npc, new Vector3d(n.getPosition()), toPlayer);
        }
        return true;
    }

    private static void setLeash(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d p, float yaw) {
        NPCComponent n = store.getComponent(ref, NPCComponent.getComponentType());
        if (n == null) {
            return;
        }
        n.saveLeashInformation(p, yawRotation(yaw));
        n.setLeashPoint(new Vector3d(p));
    }

    /** Keeps a guest standing at its marker: put back when it left, Frozen at rest (no role tick, so no gravity and no wandering). */
    private static void keepStanding(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d at, float yaw) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        boolean placed = t != null && t.getPosition().distance(at) <= SEAT_DRIFT && store.getComponent(ref, Frozen.getComponentType()) != null
                && ResidentLook.yawDelta(t.getRotation().yaw(), yaw) <= YAW_DRIFT;
        if (!placed) {
            store.putComponent(ref, Teleport.getComponentType(), new Teleport(new Vector3d(at), yawRotation(yaw)).withoutVelocityReset());
            setLeash(store, ref, at, yaw);
            AirshipCrew.freezeAtRest(store, ref);
        }
    }

    // ------------------------------------------------------------------ seats

    /** Where a patron sits: the feet point and the yaw (radians). */
    record Seat(Vector3d position, float yaw) {
    }

    /**
     * Result of reading a seat or bed cell: {@code loaded} is false when the blocks of its section are not in memory, {@code seat} is
     * null when the cell holds no seat (no mount point). {@code stand} is only set for a bed block without mount point: the free floor
     * cell next to it where the owner stands.
     */
    private record SeatRead(boolean loaded, Seat seat, Seat stand) {
        SeatRead(boolean loaded, Seat seat) {
            this(loaded, seat, null);
        }
    }

    /**
     * The seat of a block: the {@code ordinal}-th mount point of its seats for the rotation of the block, read from the block type
     * (BlockType.getSeats, rotated by the block's rotation index) with the game's own conversion to a world point and gaze, the one
     * BlockMountAPI.mountOnBlock applies. A cell whose block has no seats gives no seat, and a section that is not in memory is
     * reported as not loaded (it reads as empty, so it decides nothing). An error counts as not loaded. With {@code bed}, the mount
     * points read are those of the bed (BlockType.getBeds), the same reading otherwise.
     */
    private static SeatRead readSeat(World world, ResidentSpec.Point cell, int ordinal, boolean bed) {
        int x = cell.x(), y = cell.y(), z = cell.z();
        try {
            SectionReader reader = new SectionReader(world.getChunkStore());
            if (!reader.hasStorageInMemory(x, y, z)) {
                return new SeatRead(false, null);
            }
            int rotation = reader.getRotationIndex(x, y, z);
            BlockType type = SectionBlocks.typeAt(reader, x, y, z);
            RotatedMountPointsArray seats = type == null ? null : bed ? type.getBeds() : type.getSeats();
            BlockMountPoint[] points = seats == null ? null : seats.getRotated(rotation);
            if (points == null || points.length == 0) {
                if (bed && type != null && reader.getBlock(x, y, z) != 0) {
                    return new SeatRead(true, null, standBeside(reader, x, y, z));
                }
                return new SeatRead(true, null);
            }
            BlockMountPoint mount = points[Math.min(ordinal, points.length - 1)];
            Vector3d position = mount.computeWorldSpacePosition(new Vector3i(x, y, z));
            return new SeatRead(true, new Seat(position, mount.computeRotationEuler(rotation).yaw()));
        } catch (RuntimeException e) {
            return new SeatRead(false, null);
        }
    }

    /**
     * The free floor cell next to the block of a seat, as the feet point of a resident standing there facing the seat, or null when the
     * section is not in memory or there is none.
     */
    private static Seat standNextToSeat(World world, ResidentSpec.Point cell) {
        try {
            SectionReader reader = new SectionReader(world.getChunkStore());
            Seat away = standBeside(reader, cell.x(), cell.y(), cell.z());
            if (away == null) {
                return null;
            }
            return new Seat(away.position(), ResidentLook.yawTowards(away.position().x, away.position().z, cell.x() + 0.5, cell.z() + 0.5));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The first free floor cell next to a bed (air at the height of the bed and above it, a block below), as the feet point of a
     * resident standing there and its gaze, away from the bed (into the room), or null when there is none. Pure reading.
     */
    private static Seat standBeside(SectionReader reader, int x, int y, int z) {
        int[][] around = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        for (int[] d : around) {
            int cx = x + d[0], cz = z + d[1];
            if (!reader.hasStorageInMemory(cx, y, cz) || !reader.hasStorageInMemory(cx, y - 1, cz) || !reader.hasStorageInMemory(cx, y + 1, cz)) {
                continue;
            }
            if (reader.getBlock(cx, y, cz) == 0 && reader.getBlock(cx, y + 1, cz) == 0 && reader.getBlock(cx, y - 1, cz) != 0) {
                Vector3d feet = new Vector3d(cx + 0.5, y + 0.05, cz + 0.5);
                return new Seat(feet, ResidentLook.yawTowards(x + 0.5, z + 0.5, feet.x, feet.z));
            }
        }
        return null;
    }

    /**
     * Keeps a patron on its seat: teleport to the seat point when it is not there, movement states at rest, Frozen (no role tick, so no
     * gravity), looping animation (Sit, or Sleep for an owner in its bed) replayed every 4 s for the players who arrive later. Never
     * mounted on the block. An NPC that is not at its point is teleported there, which is also how an owner goes from its bed to its
     * day seat and back.
     */
    private static void keepSeated(Store<EntityStore> store, State st, Ref<EntityStore> ref, UUID id, Vector3d seat, float yaw, long now,
                                   String animation) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        boolean placed = t != null && t.getPosition().distance(seat) <= SEAT_DRIFT && store.getComponent(ref, Frozen.getComponentType()) != null
                && ResidentLook.yawDelta(t.getRotation().yaw(), yaw) <= YAW_DRIFT;
        if (!placed) {
            store.putComponent(ref, Teleport.getComponentType(), new Teleport(new Vector3d(seat), yawRotation(yaw)).withoutVelocityReset());
            setLeash(store, ref, seat, yaw);
            AirshipCrew.freezeAtRest(store, ref);
            st.lastSitReplay.remove(id);
        } else {
            HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
            if (head != null && ResidentLook.yawDelta(head.getRotation().yaw(), yaw) > YAW_DRIFT) {
                Rotation3f r = new Rotation3f(head.getRotation()); // the head turned to a player comes back to the seat's gaze
                r.setYaw(yaw);
                head.setRotation(r);
            }
        }
        setSitting(store, ref, ResidentLook.sitsDown(animation));
        Long last = st.lastSitReplay.get(id);
        if (last == null || now - last >= SIT_REPLAY_MS) {
            st.lastSitReplay.put(id, now);
            AnimationUtils.playAnimation(ref, AnimationSlot.Movement, animation, true, store);
        }
    }

    /** A resident that was seated or asleep a moment ago stops its pose and is no longer marked seated. */
    private static void standUp(Store<EntityStore> store, State st, Ref<EntityStore> ref, UUID id) {
        if (st.lastSitReplay.remove(id) != null) {
            AnimationUtils.stopAnimation(ref, AnimationSlot.Movement, store);
            setSitting(store, ref, false);
        }
    }

    /**
     * Marks a resident as seated (or not) in its movement states, which the game sends to the clients: the name above a seated
     * resident then sits at the height of a seated body. Written only when the value changes. Never throws.
     */
    private static void setSitting(Store<EntityStore> store, Ref<EntityStore> ref, boolean sitting) {
        try {
            MovementStatesComponent msc = store.getComponent(ref, MovementStatesComponent.getComponentType());
            if (msc != null && msc.getMovementStates() != null && msc.getMovementStates().sitting != sitting) {
                msc.getMovementStates().sitting = sitting;
            }
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Resident: seated state not written");
            Telemetry.error("residents", ex, null, null);
        }
    }
}
