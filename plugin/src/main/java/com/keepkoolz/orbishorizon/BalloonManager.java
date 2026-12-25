package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.util.FastRandom;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.CancelParticleSystems;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.packets.entities.ChangeVelocity;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.RemovalBehavior;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.accessor.SectionReader;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.PrefabUtil;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3i;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Take-off, flight and landing.
 *
 * On the ground, the balloon is made of real blocks (the prefab). At take-off, those blocks
 * are removed and replaced by an entity carrying a 3D model generated from the prefab.
 * The pilot switches to free flight (as in creative mode) and the entity follows with a fixed
 * offset. If the balloon touches a solid block, the pilot is brought back to the last
 * valid position. On landing, the blocks are placed again and the entity is removed.
 */
public final class BalloonManager {

    /**
     * Quarter turn added to the pilot's look direction to orient the prefab on
     * landing. Same value as "RotationOffset" of the crate interaction.
     */
    public static final Rotation LANDING_ROTATION_OFFSET = Rotation.OneEighty;
    /**
     * Models are rendered with a half turn relative to the prefab frame: with a
     * yaw of pi (OneEighty rotation), the model appeared unrotated, shifted by 17 blocks
     * (adjusted by hand with /orbishorizon balloon offset 1 0 17). So pi is added.
     */
    static final double MODEL_YAW_CORRECTION = Math.PI;
    /** Burner chain block: take-off. */
    public static final String CHAIN_BLOCK = "Hotair_Balloon_Chain";
    /** Pause of the tracking after a collision, while the teleport arrives. */
    static final long COLLISION_PAUSE_MS = 250;
    /** Minimum interval between two collision messages. */
    static final long COLLISION_MSG_INTERVAL_MS = 2000;
    /** setBlock option that suppresses destruction particles (read in WorldChunk.setBlock). */
    private static final int SET_BLOCK_NO_PARTICLES = 4;
    /** Search radius for the anchor burner around the pilot, in blocks. */
    private static final int SEARCH_RADIUS = 16;
    /** Minimum share of prefab blocks that must be in place to recognise a balloon. */
    private static final double MATCH_RATIO = 0.9;
    /** Factor applied to the player's flight speeds while piloting. */
    private static final float FLY_SPEED_FACTOR = 0.6f;
    /**
     * Flight model without flame: same model, asset without "Particles". The server sends a
     * ModelUpdate when the ModelComponent is replaced (EntityTrackerSystems$EntityModel, like
     * NPCComponent changing model). That the client then removes the particles is an assumption.
     */
    static final String UNLIT_MODEL_SUFFIX = "_Off";
    /** Lit burner state (State.Definitions of Hotair_Balloon_Burner.json). Off: "default". */
    static final String BURNER_ON_STATE = "On";
    /**
     * Boosted flame while climbing: model "<model>_Boost" (same particles as the normal model
     * plus a torch flame system). The pilot's vertical speed is measured over samples of BOOST_SAMPLE_MS.
     * Hysteresis: the boosted flame starts above BOOST_ON_SPEED blocks per second and
     * returns below BOOST_OFF_SPEED, after at least BOOST_MIN_MS.
     */
    static final String BOOST_MODEL_SUFFIX = "_Boost";
    /** Radius for stopping the jet (the jet is about 5 blocks long at scale 1). */
    private static final double BOOST_FLAME_CANCEL_RADIUS = 8;
    /**
     * mod entity effect (copy of FlamethrowerSource with Infinite set to true) applied to the flying entity during
     * the climb. The client plays the ignition sound and the loop, then the end sound when the effect is removed.
     */
    private static final String BOOST_EFFECT = "Hotair_Balloon_Burner_Boost";
    private static final long BOOST_SAMPLE_MS = 300;
    private static final long BOOST_MIN_MS = 800;
    private static final long BOOST_START_DELAY_MS = 1000;
    private static final double BOOST_ON_SPEED = 1.0;
    private static final double BOOST_OFF_SPEED = 0.3;
    /**
     * automatic descent (dry burner in flight, or hovering). The server lowers the entity on
     * every tick by flight.descentSpeed blocks per second, the pilot's vertical flight speed read back from their
     * settings (MovementSettings.verticalFlySpeed, after the factor FLY_SPEED_FACTOR), instead of teleporting
     * the pilot every quarter of a second (jerky). The step of one tick is capped at MAX_DESCENT_DT seconds so
     * that a late tick does not skip a cell. With no player to read from, fallback: the game's default vertical
     * speed (10.32 blocks per second, Server/Entity/MovementConfig/Default.json) times FLY_SPEED_FACTOR.
     */
    private static final double MAX_DESCENT_DT = 0.25;
    private static final double FALLBACK_DESCENT_SPEED = 10.32 * FLY_SPEED_FACTOR;
    /** Delay for putting the burner contents back into the placed block (component creation is deferred). */
    private static final long RESTORE_TIMEOUT_MS = 10000;
    /** Interval between two updates of the resume file during the flight. */
    private static final long RESUME_WRITE_INTERVAL_MS = 3000;
    /** Maximum wait for a placement on the world thread from another thread (disconnect, shutdown). */
    private static final long LAND_WAIT_MS = 4000;
    /**
     * balloon stopped in the air. It is "in the air" if the GROUND_MARGIN_CELLS cells below it
     * are free. The crate takes the targeted block (the ground) as origin with Offset.Y = -4: the bottom
     * of the ladder (y = 5 in the prefab) is placed just above the ground. The margin of 2 also tolerates a
     * balloon floating one cell above the ground (it counts as landed). On the ground, nothing burns.
     * The test only looks at flight cells (folded ladder) and the margin is extended by
     * StructureShape.flightBottomGap() (see isInAir).
     */
    private static final int GROUND_MARGIN_CELLS = 2;
    /** Game fluids that are not liquids (Server/Item/Block/Fluids/Fire.json): they do not stop the balloon. */
    private static final String FIRE_FLUID_PREFIX = "Fire";
    /** Recognition of the balloon around the burner: redone at most every HOVER_REVALIDATE_MS. */
    private static final long HOVER_REVALIDATE_MS = 10000;
    /** The burner's chunk is marked for saving at most every HOVER_SAVE_MS during combustion. */
    private static final long HOVER_SAVE_MS = 10000;
    /** Delay before a new attempt if the dry descent could not start. */
    private static final long HOVER_RETRY_MS = 5000;
    /*
     * the gondola volume (a player whose feet are in it is "in the gondola"), the model pivot, the flight model and the crate
     * item belong to each balloon type (Deployables.BalloonSpec). Large balloon: floor y = 8, walking floor y = 9, railing up to
     * y = 10, walls at x = -2 and 2 and at z = 6 and 10 (seats at (+-1, 9, 7) and (+-1, 9, 9)).
     */
    /**
     * height of the seat point above the walking floor (blocks). The game places a player seated on
     * a stool at the centre of the cell plus 0.5 in height (BlockMountPoint.computeWorldSpacePosition: cell
     * + 0.5 + seat Y offset, which is 0 for Furniture_Crude_Stool). Adjustable with /orbishorizon balloon seatheight.
     */
    private static final float SEAT_HEIGHT_DEFAULT = 0.5f;
    /** A passenger who loses their mount more than PASSENGER_MAX_LOSSES times within PASSENGER_LOSS_WINDOW_MS switches to TELEPORT mode. */
    private static final int PASSENGER_MAX_LOSSES = 3;
    private static final long PASSENGER_LOSS_WINDOW_MS = 10000;
    /** Grace period after a passenger is set up and minimum interval between two server actions on them. */
    private static final long PASSENGER_GRACE_MS = 1000;
    private static final long PASSENGER_ACTION_INTERVAL_MS = 500;
    private static final long PASSENGER_TELEPORT_INTERVAL_MS = 150;
    private static final double PASSENGER_TELEPORT_DISTANCE = 0.35;
    /** FOLLOW mode (same values as the airship passengers): correction gain (b/s per block), cap (b/s), snap distance (blocks), pause after a teleport (ms), smallest velocity sent (b/s). */
    static final double FOLLOW_GAIN = 2.0;
    static final double FOLLOW_MAX_CORRECTION = 4.0;
    static final double FOLLOW_SNAP = 1.25;
    private static final long FOLLOW_PAUSE_MS = 250;
    /** Seat prediction when snapping: the teleport lands about one to two ticks later. */
    static final double FOLLOW_ARRIVAL_LEAD_S = 0.05;
    private static final double FOLLOW_VELOCITY_EPS = 0.02;
    /** repeat interval of the seated animation (players coming into view would miss it otherwise). */
    private static final long POSE_ANIM_INTERVAL_MS = 4000;
    /** Placing a passenger on landing: slightly above the floor, in the free cell next to their seat. */
    private static final float LANDING_LIFT = 0.1f;

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final BalloonManager INSTANCE = new BalloonManager();

    private final Map<UUID, BalloonFlight> flights = new ConcurrentHashMap<>();
    /** Flights being resumed, to avoid starting the same resume twice. */
    private final Set<UUID> recovering = ConcurrentHashMap.newKeySet();
    /** Model forced with /orbishorizon balloon model (test), null: each balloon type uses its own model. */
    private volatile String modelOverride;
    /**
     * Display offset of the model, in blocks, in the prefab frame (before rotation).
     * Used to align the model with the block positions: adjustable in game with /orbishorizon balloon offset.
     */
    private volatile Vector3f modelOffset = new Vector3f();

    /**
     * The entity is "mounted" on the pilot (MountedComponent, like a
     * passenger), so that the client displays it stuck to the pilot instead of following the positions
     * sent by the server with a delay. Adjustable in game with /orbishorizon balloon attach.
     */
    private volatile boolean attachToPilot = true;

    public boolean attachToPilot() {
        return attachToPilot;
    }

    public void setAttachToPilot(boolean value) {
        attachToPilot = value;
    }

    public Vector3f modelOffset() {
        return new Vector3f(modelOffset);
    }

    public void setModelOffset(float x, float y, float z) {
        modelOffset = new Vector3f(x, y, z);
    }

    /**
     * Pivot of the 3D model of this balloon type, in blocks, in the frame of the logical position (centre of the origin block,
     * bottom of the block): the pilot's feet at the centre of the gondola, under the burner. Must match
     * PIVOT in scripts/prefab_to_model.py, which shifts the model by the same amount.
     */
    static Vector3f pivot(Deployables.Kind kind) {
        return kind.balloon.pivot;
    }

    /** the flight as the passenger external view sees it (behind the flight orientation before the first move, forward is the prefab -z axis). */
    private static PassengerCamera.Source balloonView(BalloonFlight flight) {
        Vector3f fwd = flight.rotation.rotateYaw(new Vector3f(0, 0, -1), new Vector3f());
        return new PassengerCamera.Source(flight.kind, flight.entityPos, -fwd.x, -fwd.z);
    }

    /** Model used by a flight of this type: the forced one (test) or the type's own. */
    private String modelFor(Deployables.Kind kind) {
        String o = modelOverride;
        return o != null ? o : kind.balloon.modelId;
    }

    /** World point matching a point of the prefab frame (in blocks, before rotation). */
    static Vector3d prefabPoint(Vector3d logical, Rotation rotation, Vector3f local) {
        Vector3f o = rotation.rotateYaw(new Vector3f(local), new Vector3f());
        return new Vector3d(logical).add(o.x, o.y, o.z);
    }

    /**
     * Attachment offset, in the flying entity's frame, of a point of the prefab frame (blocks, before rotation):
     * the client rotates the offset with the mount's yaw (the entity, fixed yaw: prefab rotation plus pi,
     * MODEL_YAW_CORRECTION), so it is the prefab offset (point minus pivot) with x and z inverted. A single calculation
     * for the passenger seats and the lights (BalloonLights).
     */
    static Vector3f attachOffset(Deployables.Kind kind, Vector3f local) {
        Vector3f d = new Vector3f(local).sub(pivot(kind));
        return new Vector3f(-d.x, d.y, -d.z);
    }

    /** Display position of the entity: model pivot + alignment offset, rotated like the prefab. */
    Vector3d displayPosition(Deployables.Kind kind, Vector3d logical, Rotation rotation) {
        return prefabPoint(logical, rotation, new Vector3f(pivot(kind)).add(modelOffset));
    }

    /** Diagnostic text about the player's current flight. */
    public String debug(Store<EntityStore> store, PlayerRef player) {
        // Diagnostic output (op), in English whatever the client language: technical values.
        BalloonFlight f = flights.get(player.getUuid());
        if (f == null) {
            for (BalloonFlight cand : flights.values()) { // passenger of a pilotless / transit flight
                for (BalloonFlight.Passenger cp : cand.passengers) {
                    if (cp.uuid != null && cp.uuid.equals(player.getUuid())) {
                        f = cand;
                    }
                }
            }
        }
        if (f == null) {
            return "No flight in progress. Model " + modelId() + ", offset " + modelOffset
                    + ", rendering setting " + (renderDual ? "dual" : "single") + ", model parts setting " + partsMode.name().toLowerCase()
                    + " (view filter " + (ViewFilter.available() ? "registered" : "NOT registered")
                    + ", " + ViewFilter.ruleCount() + " rule(s))"
                    + ", passenger seating " + passengerMode + ", seat pose " + pose.describe()
                    + ", seat height " + seatHeight + ", lights " + BalloonLights.describe(null);
        }
        TransformComponent pt = f.pilotRef != null ? store.getComponent(f.pilotRef, TransformComponent.getComponentType()) : null;
        TransformComponent bt = f.balloonRef != null && f.balloonRef.isValid()
                ? store.getComponent(f.balloonRef, TransformComponent.getComponentType()) : null;
        TransformComponent ot = f.observerRef != null && f.observerRef.isValid()
                ? store.getComponent(f.observerRef, TransformComponent.getComponentType()) : null;
        String rendering = f.dual
                ? "dual (pilot entity " + (f.balloonRef != null && f.balloonRef.isValid() ? "present" : "missing") + ", rule " + ViewFilter.ruleOf(f.balloonRef)
                        + "; observer entity " + (ot != null ? fmt(ot.getPosition()) : "missing") + ", rule " + ViewFilter.ruleOf(f.observerRef) + ")"
                : "single entity (seen by everybody)";
        return "Type " + f.kind.id + ", rendering " + rendering + ", " + PilotMannequin.describe(f.pilotMan) + ", model parts " + VehicleParts.describe(f.parts, partsMode) + ", rotation " + f.rotation + " (" + f.rotation.getDegrees() + " deg)"
                + ", origin " + f.originCell(f.entityPos)
                + ", logical position " + fmt(f.entityPos)
                + ", entity " + (bt != null ? fmt(bt.getPosition()) + " yaw " + bt.getRotation().y : "missing")
                + ", pilot " + (pt != null ? fmt(pt.getPosition()) + " yaw " + pt.getRotation().y : "?")
                + ", pilot offset " + fmt(f.pilotOffset)
                + ", model offset " + modelOffset + ", attached to pilot " + f.attached + ", boosted flame " + f.boost + ", flamethrower sound " + f.roar
                + ", burner " + (f.burner != null ? fuelDebug(f.burner) : "?") + (f.dry ? " (empty)" : "")
                + ", automatic descent " + (f.driven ? "yes" : "no") + " at " + String.format(java.util.Locale.ROOT, "%.2f", f.descentSpeed) + " blocks/s"
                + ", chests " + (f.cargo != null ? f.cargo.itemCount() + " items in " + f.cargo.entries().size() + " containers" : "?")
                + ", passengers " + passengersDebug(store, f)
                + (TransportCage.isTransport(f.kind) ? ", cage animals " + CageAnimals.describe(f.world, f.animals) : "")
                + ", lights " + BalloonLights.describe(f);
    }

    /**
     * applies the lights setting (/orbishorizon balloon light) to the world's current flights: creates the missing
     * lights (enabled), removes them (disabled) or updates their colour (forced radius). On the world thread.
     */
    void applyLightSetting(Store<EntityStore> store, World world) {
        for (BalloonFlight f : flights.values()) {
            if (f.world != world) {
                continue;
            }
            StructureShape s;
            try {
                s = f.kind.shape();
            } catch (IOException e) {
                continue;
            }
            if (!BalloonLights.enabled()) {
                BalloonLights.removeAll(store, f);
            } else if (f.balloonRef != null && f.balloonRef.isValid()) {
                BalloonLights.spawnAll(store, f, s);
                BalloonLights.refreshColors(store, f, s);
            }
        }
    }

    private static String fmt(Vector3d v) {
        return String.format(java.util.Locale.ROOT, "(%.1f, %.1f, %.1f)", v.x, v.y, v.z);
    }
    /** Test entities created by /orbishorizon balloon spawnmodel, one per player. */
    private final Map<UUID, Ref<EntityStore>> testEntities = new ConcurrentHashMap<>();
    private final Map<UUID, List<Ref<EntityStore>>> testParts = new ConcurrentHashMap<>();

    /** The forced model, or "default" (each balloon type uses its own model). */
    public String modelId() {
        String o = modelOverride;
        return o != null ? o : "default";
    }

    /** Returns null if the model exists, otherwise an error message. "default" goes back to each type's own model. */
    public Message setModelId(String id) {
        if ("default".equalsIgnoreCase(id)) {
            modelOverride = null;
            return null;
        }
        if (ModelAsset.getAssetMap().getAsset(id) == null) {
            return Texts.t("error.unknownModel").param("model", id);
        }
        modelOverride = id;
        return null;
    }

    /** Spawns a still entity with the given model, 15 blocks in front of the player (the exact direction remains to be confirmed). */
    public Message spawnTestModel(Store<EntityStore> store, Ref<EntityStore> playerRef, PlayerRef player, String id) {
        Ref<EntityStore> previous = testEntities.remove(player.getUuid());
        if (previous != null && previous.isValid()) {
            store.removeEntity(previous, RemoveReason.REMOVE);
        }
        List<Ref<EntityStore>> previousParts = testParts.remove(player.getUuid());
        if (previousParts != null) {
            for (Ref<EntityStore> r : previousParts) {
                if (r != null && r.isValid()) {
                    store.removeEntity(r, RemoveReason.REMOVE);
                }
            }
        }
        TransformComponent t = store.getComponent(playerRef, TransformComponent.getComponentType());
        if (t == null) {
            return Texts.t("error.noPosition");
        }
        double yaw = t.getRotation().y;
        Vector3d pos = new Vector3d(t.getPosition()).add(-Math.sin(yaw) * 15, 0, -Math.cos(yaw) * 15);
        Ref<EntityStore> ref = spawnModelEntity(store, pos, Rotation.None, id);
        if (ref == null) {
            return Texts.t("error.unknownModel").param("model", id);
        }
        testEntities.put(player.getUuid(), ref);
        // Parts of the model (same position and yaw, still).
        testParts.put(player.getUuid(), VehicleParts.spawnStill(store, id, pos, Rotation.None.getRadians() + MODEL_YAW_CORRECTION));
        return null;
    }

    public static BalloonManager get() {
        return INSTANCE;
    }

    public boolean isFlying(UUID pilot) {
        return flights.containsKey(pilot);
    }

    /** The voyages of the large balloon in this world, seen by the captain's map. */
    List<CaptainMap.VoyageView> voyageViews(World world) {
        List<CaptainMap.VoyageView> out = new ArrayList<>();
        for (BalloonFlight f : flights.values()) {
            BalloonVoyage v = f.voyage;
            if (f.world != world || v == null || v.captain == null) {
                continue;
            }
            Ref<EntityStore> ref = null;
            for (BalloonFlight.Passenger p : f.passengers) {
                if (p.uuid.equals(v.captain)) {
                    ref = p.ref;
                }
            }
            out.add(new CaptainMap.VoyageView(v.captain, ref, f.entityPos, f.crew, false /* balloons have no released-riders state */, () -> stopVoyageByMap(f)));
        }
        return out;
    }

    /** The captain's map stops the voyage once: the balloon descends and lands, the pilot tells the riders. Never throws. */
    private void stopVoyageByMap(BalloonFlight f) {
        try {
            BalloonVoyage v = f.voyage;
            if (v != null && v.stop()) {
                tellPassengers(f, CaptainMap.STOP_KEY);
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Balloon voyage: stop from the map failed");
            Telemetry.error("balloon.flight", e, Telemetry.kindId(f.kind), "voyage");
        }
    }

    void tellPassengers(BalloonFlight f, String key) {
        Store<EntityStore> store = f.world.getEntityStore().getStore();
        for (BalloonFlight.Passenger p : f.passengers) {
            if (p.ref.isValid()) {
                PlayerRef pr = store.getComponent(p.ref, PlayerRef.getComponentType());
                if (pr != null) {
                    pr.sendMessage(Texts.pilot(key, f.crew));
                }
            }
        }
    }

    /**
     * A voyage ends (landing, shutdown, removal): the captain's map goes (found by UUID among the world's players, he may have left the
     * passenger list), the maps on the ground around are swept one last time and the map state is forgotten. Never throws.
     */
    private void endVoyageCleanup(Store<EntityStore> store, BalloonFlight f) {
        try {
            BalloonVoyage v = f.voyage;
            if (v == null) {
                return;
            }
            for (PlayerRef pr : f.world.getPlayerRefs()) {
                if (pr.getUuid().equals(v.captain)) {
                    CaptainMap.removeAll(store, pr.getReference());
                }
            }
            CaptainMap.sweepAround(store, f.entityPos);
            CaptainMap.forget(v.captain);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Balloon voyage: final cleanup failed");
            Telemetry.error("balloon.flight", e, Telemetry.kindId(f.kind), "voyage");
        }
    }

    /** True if this player is the captain of the NPC pilot voyage of the flight. Pure. */
    static boolean isVoyageCaptain(BalloonFlight f, UUID player) {
        return f != null && isVoyageCaptain(f.voyage, player);
    }

    static boolean isVoyageCaptain(BalloonVoyage v, UUID player) {
        return v != null && player != null && player.equals(v.captain);
    }

    /**
     * After the usual handling of a leaving passenger (glider jump, death, game mode change, disconnect): if he was the captain of a
     * voyage, the voyage stops (the balloon descends and lands), his map goes and the others hear the pilot. Never throws.
     */
    private void captainLeft(Store<EntityStore> store, BalloonFlight f, UUID player, Ref<EntityStore> ref) {
        try {
            BalloonVoyage v = f.voyage;
            if (!isVoyageCaptain(v, player)) {
                return;
            }
            if (ref != null && ref.isValid()) {
                CaptainMap.removeAll(store, ref);
            }
            CaptainMap.forget(player);
            if (v.stop()) {
                tellPassengers(f, "crew.voyage.captainGone");
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Voyage: captain departure not handled");
            Telemetry.error("balloon.passenger", e, Telemetry.kindId(f.kind), "voyage");
        }
    }

    Iterable<BalloonFlight> flights() { // all worlds: callers filter on flight.world
        return flights.values();
    }

    // ------------------------------------------------------------------ take-off

    /** Returns null if all is well, otherwise an error message for the player. */
    public Message takeOff(Store<EntityStore> store, Ref<EntityStore> pilotRef, PlayerRef player, World world) {
        return takeOff(store, pilotRef, player, world, null);
    }

    /** with the chain block that was used, only the burner directly above it is considered first (fallback: pilot position). */
    public Message takeOff(Store<EntityStore> store, Ref<EntityStore> pilotRef, PlayerRef player, World world, Vector3i chainPos) {
        if (flights.containsKey(player.getUuid())) {
            return Texts.t("error.alreadyPiloting");
        }
        Message unreadable = checkPrefabsReadable();
        if (unreadable != null) {
            return unreadable;
        }
        TransformComponent pilotTransform = store.getComponent(pilotRef, TransformComponent.getComponentType());
        if (pilotTransform == null) {
            return Texts.t("error.noPosition");
        }
        Vector3d pilotPos = new Vector3d(pilotTransform.getPosition());

        // the large and the small balloon share the same anchor burner, the better match decides the type.
        Found found = chainPos != null
                ? find(world, pilotPos, Deployables.BALLOONS, new Vector3i(chainPos.x, chainPos.y + 1, chainPos.z)) : null;
        if (found == null) {
            found = findBalloon(world, pilotPos);
        }
        if (found == null) {
            return Texts.t("error.noBalloon");
        }
        StructureShape s = found.kind().shapeOrNull();
        if (s == null) {
            return Texts.t("error.prefabUnreadable").param("error", found.kind().prefabPath);
        }
        // transport balloon with its cage lowered, open or moving: refused before anything is removed.
        Message cage = TransportCage.takeOffRefusal(world, found.kind(), found.origin, found.rotation);
        if (cage != null) {
            return cage;
        }
        // NPC pilot (large balloon only): the chain is refused while he holds the helm or is not seated; his stool is not a passenger seat.
        BalloonRegistry.Entry crewEntry = Deployables.crewOf(found.kind().id) != null
                ? BalloonRegistry.get(world, found.origin, found.rotation, found.kind().id) : null;
        int[] restCell = restCellOf(found.kind(), crewEntry);
        if (restCell != null) {
            String refusal = AirshipCrew.helmRefusalKey(crewEntry.crew(), AirshipCrew.state(world, crewEntry));
            if (refusal != null) {
                return Texts.pilot(refusal, crewEntry.crew());
            }
        }
        // Burner: fuel is needed to take off. Its contents are kept during the flight.
        Vector3i burnerPos = s.burner().rotated(found.rotation).add(found.origin);
        ProcessingBenchBlock bench = BurnerFuel.live(world, burnerPos);
        if (bench == null) {
            return Texts.t("error.noBurner");
        }
        if (!BurnerFuel.hasFuel(bench)) {
            return Texts.t("error.burnerEmpty");
        }

        // the other players in the gondola are passengers, one seat each. Beyond the
        // seats of the prefab (large balloon: pilot plus 4 passengers, small one: pilot alone), take-off is refused
        // before any block is removed.
        List<Occupant> passengers = new ArrayList<>();
        for (Occupant o : nacelleOccupants(world, store, found.kind(), found.origin, found.rotation)) {
            if (!o.player().getUuid().equals(player.getUuid()) && !flights.containsKey(o.player().getUuid())) {
                passengers.add(o);
            }
        }
        int freeCount = freeSeats(s, restCell).size();
        if (passengers.size() > freeCount) {
            return Texts.t("error.balloonFull").param("max", freeCount + 1)
                    .param("extra", passengers.size() - freeCount);
        }

        Message launched = launch(store, world, s, found, bench, pilotRef, player, false, passengers);
        if (launched == null) {
            Telemetry.count("takeoff." + Telemetry.kindId(found.kind()));
        }
        return launched;
    }

    // ------------------------------------------------------------------ NPC pilot voyage (large balloon)

    /**
     * The captain asks the NPC pilot at the helm of a large balloon to fly to a destination. Null if the voyage left, otherwise the
     * refusal for the captain (nothing was removed before the last check). The captain takes one of the free seats.
     */
    Message startVoyage(Store<EntityStore> store, World world, PlayerRef captain, BalloonRegistry.Entry e, VoyagePlanner.Destination d) {
        return startVoyage(store, world, captain, e, d, null);
    }

    /** Same for the captain of a recalled balloon waiting on its quay: the flight keeps the recall (the quay is held until it leaves the zone). */
    Message startVoyage(Store<EntityStore> store, World world, PlayerRef captain, BalloonRegistry.Entry e, VoyagePlanner.Destination d,
                        RecallState recall) {
        try {
            return startVoyageChecked(store, world, captain, e, d, recall);
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Balloon voyage: departure failed");
            Telemetry.error("balloon.flight", ex, e != null ? e.kind() : null, "voyage");
            return Texts.t("error.noBalloon");
        }
    }

    private Message startVoyageChecked(Store<EntityStore> store, World world, PlayerRef captain, BalloonRegistry.Entry e,
                                       VoyagePlanner.Destination d, RecallState recall) throws RuntimeException {
        Ref<EntityStore> capRef = captain.getReference();
        if (capRef == null || !capRef.isValid()) {
            return Texts.t("error.noPosition");
        }
        Deployables.Kind kind = e != null ? Deployables.get(e.kind()) : null;
        if (kind == null || kind.balloon == null || !Deployables.voyageOf(kind.id)) {
            return Texts.t("error.noBalloon");
        }
        if (flights.containsKey(captain.getUuid()) || AirshipManager.get().isFlying(captain.getUuid())) {
            return Texts.t("error.alreadyPiloting");
        }
        Vector3i origin = new Vector3i(e.x(), e.y(), e.z());
        Rotation rotation = e.rotation();
        BalloonRegistry.Entry entry = world.getName().equals(e.world()) ? BalloonRegistry.get(world, origin, rotation, kind.id) : null;
        if (entry == null || entry.crew() == null || e.crew() == null || !java.util.Objects.equals(entry.crew().uuid(), e.crew().uuid())
                || !captain.getUuid().equals(entry.owner()) || AirshipCrew.state(world, entry) != AirshipCrew.CrewState.AT_HELM) {
            return Texts.t("error.noBalloon");
        }
        StructureShape s = kind.shapeOrNull();
        if (s == null) {
            return Texts.t("error.prefabUnreadable").param("error", kind.prefabPath);
        }
        Vector3i burnerPos = s.burner().rotated(rotation).add(origin);
        ProcessingBenchBlock bench = BurnerFuel.live(world, burnerPos);
        if (bench == null) {
            return Texts.t("error.noBurner");
        }
        if (!BurnerFuel.hasFuel(bench)) {
            return Texts.t("error.burnerEmpty");
        }
        int[] restCell = restCellOf(kind, entry);
        List<Occupant> occupants = nacelleOccupants(world, store, kind, origin, rotation);
        Occupant captainOcc = null;
        List<Occupant> others = new ArrayList<>();
        for (Occupant o : occupants) {
            if (o.player().getUuid().equals(captain.getUuid())) {
                captainOcc = o;
            } else if (!flights.containsKey(o.player().getUuid())) {
                others.add(o);
            }
        }
        int free = freeSeats(s, restCell).size();
        String refusal = BalloonVoyage.departureRefusalKey(captainOcc != null, others.size(), free,
                AirshipManager.hasFreeHotbarSlot(store, capRef));
        if (refusal != null) {
            Message m = Texts.pilot(refusal, entry.crew());
            return "error.balloonFull".equals(refusal) ? m.param("max", free + 1).param("extra", others.size() - (free - 1)) : m;
        }
        List<Occupant> riders = new ArrayList<>();
        riders.add(captainOcc);
        riders.addAll(others);
        int flightTop = Integer.MIN_VALUE;
        for (StructureShape.Cell c : s.flightCells()) {
            flightTop = Math.max(flightTop, c.y());
        }
        final int top = flightTop;
        java.util.concurrent.atomic.AtomicReference<BalloonFlight> made = new java.util.concurrent.atomic.AtomicReference<>();
        VoyageLaunch vl = new VoyageLaunch(captain, f -> {
            long now = System.currentTimeMillis();
            f.driven = true;
            f.cruiseSpeed = defaultHorizontalSpeed(world, store);
            f.lastDescentMs = now;
            double destX = d.x();
            double destZ = d.z();
            if (d.kind() == VoyagePlanner.Kind.SETTLEMENT) { // a big balloon lands outside the place
                double[] a = VoyagePlanner.settlementArrival(d.x(), d.z(), d.reach(), origin.x + 0.5, origin.z + 0.5);
                destX = a[0];
                destZ = a[1];
            }
            BalloonVoyage v = new BalloonVoyage(d.name(), d.kind(), destX, destZ,
                    BalloonVoyage.cruiseY(origin.y, d.groundY(), WORLD_MAX_Y, top), captain.getUuid(), now);
            v.fromX = origin.x + 0.5;
            v.fromZ = origin.z + 0.5;
            f.voyage = v;
            if (recall != null) {
                BalloonRecall.onTakeoff(f, recall);
            }
            made.set(f);
        });
        Found found = new Found(kind, origin, rotation, 1.0);
        Message launched = launch(store, world, s, found, bench, null, null, false, riders, 0, vl);
        BalloonFlight f = made.get();
        if (launched != null || f == null) {
            return launched;
        }
        Telemetry.count("balloon.voyage");
        CaptainMap.forget(captain.getUuid());
        CaptainMap.removeAll(store, capRef); // no stale map before the new one
        CaptainMap.give(store, capRef);
        for (BalloonFlight.Passenger p : f.passengers) {
            PlayerRef pr = p.ref.isValid() ? store.getComponent(p.ref, PlayerRef.getComponentType()) : null;
            if (pr != null) {
                pr.sendMessage(ShipVoyage.withDest(Texts.pilot("crew.voyage.depart", entry.crew()), d.kind(), d.name()));
            }
        }
        return null;
    }

    /** Result of launchRecall: the flight, or the refusal for the owner. */
    record RecallLaunch(BalloonFlight flight, Message error) {
    }

    /**
     * Recall of a parked large balloon (world thread): the same take-off as a voyage, without captain, passengers or fuel check (the
     * burner block must exist). The flight appears at (spawnX, cruise, spawnZ) in the rotation of the quay, already cruising toward
     * the docking column of the station.
     */
    RecallLaunch launchRecall(Store<EntityStore> store, World world, BalloonRegistry.Entry e, TransitNetwork.Station station, UUID quayId,
                              double spawnX, double spawnZ, int cruise, String name) {
        Deployables.Kind kind = e != null ? Deployables.get(e.kind()) : null;
        if (kind == null || kind.balloon == null || !Deployables.voyageOf(kind.id) || station.quay == null) {
            return new RecallLaunch(null, Texts.t("crew.recall.noVehicle"));
        }
        Vector3i origin = new Vector3i(e.x(), e.y(), e.z());
        Rotation rotation = e.rotation();
        BalloonRegistry.Entry entry = world.getName().equals(e.world()) ? BalloonRegistry.get(world, origin, rotation, kind.id) : null;
        if (entry == null || entry.crew() == null) {
            return new RecallLaunch(null, Texts.t("crew.recall.noVehicle"));
        }
        StructureShape s = kind.shapeOrNull();
        if (s == null) {
            return new RecallLaunch(null, Texts.t("error.prefabUnreadable").param("error", kind.prefabPath));
        }
        ProcessingBenchBlock bench = BurnerFuel.live(world, s.burner().rotated(rotation).add(origin));
        String refusal = BalloonRecall.launchRefusalKey(bench != null);
        if (refusal != null) {
            return new RecallLaunch(null, Texts.t(refusal));
        }
        if (!nacelleOccupants(world, store, kind, origin, rotation).isEmpty()) {
            // A player stepped on the balloon while the sections were loading: the floor is not taken from under his feet.
            return new RecallLaunch(null, Texts.t("crew.recall.occupied").param("vehicle", name));
        }
        Vector3i dock = StationGeometry.bigBalloonDockOrigin(station.quay, station.quayRotation);
        Rotation dockRotation = StationGeometry.bigBalloonDockRotation(station.quayRotation);
        Vector3d pad = StationGeometry.markerPoint(station);
        // The spawn cell is raised until the flight shape fits (its sections were loaded).
        Vector3i cell = new Vector3i((int) Math.floor(spawnX), cruise, (int) Math.floor(spawnZ));
        for (int tries = 0; tries < 10 && collision(world, s, cell, dockRotation, false) != null && cell.y + 8 < WORLD_MAX_Y; tries++) {
            cell.y += 8;
        }
        if (!SectionBlocks.entitiesLoaded(world.getChunkStore(), cell.x, cell.y, cell.z)) {
            // No player near the spawn point: the flying entity would be stored away at once. Nothing is removed.
            return new RecallLaunch(null, Texts.t("crew.recall.unreachable").param("vehicle", name));
        }
        Vector3d spawnAt = new Vector3d(cell.x + 0.5, cell.y, cell.z + 0.5);
        java.util.concurrent.atomic.AtomicReference<BalloonFlight> made = new java.util.concurrent.atomic.AtomicReference<>();
        VoyageLaunch vl = new VoyageLaunch(null, f -> {
            long now = System.currentTimeMillis();
            f.driven = true;
            f.cruiseSpeed = defaultHorizontalSpeed(world, store);
            f.lastDescentMs = now;
            f.entityPos.set(spawnAt);
            f.lastCheckedOrigin.set(cell);
            TransformComponent tr = store.getComponent(f.balloonRef, TransformComponent.getComponentType());
            if (tr != null) {
                tr.setPosition(displayPosition(kind, f.entityPos, dockRotation));
            }
            VehicleParts.sync(store, f.parts, f.balloonRef, f.observerRef);
            RecallState r = new RecallState(station, e.owner(), Deployables.BALLOON_KIND, e.ownership().id(), f.entityPos.x, f.entityPos.z,
                    pad.x, pad.z, dock.y, dockRotation.getRadians());
            r.quayId = quayId;
            r.crew = f.crew;
            f.recall = r;
            BalloonVoyage v = new BalloonVoyage(station.name, VoyagePlanner.Kind.STATION, dock.x + 0.5, dock.z + 0.5, cell.y, null, now, true,
                    BalloonVoyage.Arrival.QUAY, new int[] {dock.x, dock.y, dock.z});
            v.fromX = f.entityPos.x;
            v.fromZ = f.entityPos.z;
            v.phase = BalloonVoyage.Phase.CRUISE;
            f.voyage = v;
            made.set(f);
        }, dockRotation, spawnAt);
        Message launched = launch(store, world, s, new Found(kind, origin, rotation, 1.0), bench, null, null, false, List.of(), 0, vl);
        BalloonFlight f = made.get();
        if (launched != null || f == null) {
            return new RecallLaunch(null, launched != null ? launched : Texts.t("crew.recall.noVehicle"));
        }
        return new RecallLaunch(f, null);
    }

    /**
     * Departure of a recalled balloon that waited on its quay (world thread): the same take-off as a voyage, fuel-free, without
     * captain. The players in the gondola go aboard (the extras are put on the station's boarding point first) and the flight goes to
     * (destX, destZ), landing on a free column near it. Null if it left, otherwise the refusal (nothing was removed).
     */
    Message launchLeave(Store<EntityStore> store, World world, BalloonRegistry.Entry e, RecallState r, double destX, double destZ) {
        Deployables.Kind kind = e != null ? Deployables.get(e.kind()) : null;
        if (kind == null || kind.balloon == null || r.origin == null || r.rotation == null) {
            return Texts.t("crew.recall.noVehicle");
        }
        Vector3i origin = r.origin;
        Rotation rotation = r.rotation;
        BalloonRegistry.Entry entry = BalloonRegistry.get(world, origin, rotation, kind.id);
        if (entry == null || entry.crew() == null) {
            return Texts.t("crew.recall.noVehicle");
        }
        StructureShape s = kind.shapeOrNull();
        if (s == null) {
            return Texts.t("error.prefabUnreadable").param("error", kind.prefabPath);
        }
        ProcessingBenchBlock bench = BurnerFuel.live(world, s.burner().rotated(rotation).add(origin));
        String burnerRefusal = BalloonRecall.launchRefusalKey(bench != null);
        if (burnerRefusal != null) {
            return Texts.t(burnerRefusal);
        }
        List<Occupant> aboard = new ArrayList<>();
        for (Occupant o : nacelleOccupants(world, store, kind, origin, rotation)) {
            if (!flights.containsKey(o.player().getUuid()) && !AirshipManager.get().isFlying(o.player().getUuid())) {
                aboard.add(o);
            }
        }
        // The owner first (the seats go to him), the others keep the order of distance to the pivot.
        aboard.sort(Comparator.comparingInt((Occupant o) -> o.player().getUuid().equals(r.owner) ? 0 : 1));
        int free = freeSeats(s, restCellOf(kind, entry)).size();
        List<Occupant> riders = new ArrayList<>(aboard);
        if ("error.balloonFull".equals(BalloonVoyage.departureRefusalKey(true, Math.max(0, aboard.size() - 1), free, true))) {
            // More players than seats: the extras are put on the quay (first boarding point) before the floor goes, nobody falls.
            riders = new ArrayList<>(aboard.subList(0, free));
            List<Vector3d> points = TransitAutopilot.boardingPoints(world, r.station);
            Vector3d fallback = StationGeometry.markerPoint(r.station);
            int i = 0;
            for (Occupant o : aboard.subList(free, aboard.size())) {
                AirshipPassengers.teleport(store, o.ref(), points.isEmpty() ? fallback : points.get(i++ % points.size()));
            }
        }
        int flightTop = Integer.MIN_VALUE;
        for (StructureShape.Cell c : s.flightCells()) {
            flightTop = Math.max(flightTop, c.y());
        }
        final int top = flightTop;
        java.util.concurrent.atomic.AtomicReference<BalloonFlight> made = new java.util.concurrent.atomic.AtomicReference<>();
        VoyageLaunch vl = new VoyageLaunch(null, f -> {
            long now = System.currentTimeMillis();
            f.driven = true;
            f.cruiseSpeed = defaultHorizontalSpeed(world, store);
            f.lastDescentMs = now;
            BalloonVoyage v = new BalloonVoyage(r.station.name, VoyagePlanner.Kind.STATION, destX, destZ,
                    BalloonVoyage.cruiseY(origin.y, origin.y, WORLD_MAX_Y, top), null, now, true, BalloonVoyage.Arrival.GROUND, null);
            v.fromX = origin.x + 0.5;
            v.fromZ = origin.z + 0.5;
            f.voyage = v;
            BalloonRecall.onTakeoff(f, r);
            made.set(f);
        });
        Message launched = launch(store, world, s, new Found(kind, origin, rotation, 1.0), bench, null, null, false, riders, 0, vl);
        if (launched != null || made.get() == null) {
            return launched != null ? launched : Texts.t("crew.recall.noVehicle");
        }
        return null;
    }

    /** Seats of the shape without the rest stool of the NPC pilot (restCell null: all of them). Pure. */
    static List<StructureShape.Cell> freeSeats(StructureShape s, int[] restCell) {
        List<StructureShape.Cell> all = s.seats();
        if (restCell == null) {
            return all;
        }
        List<StructureShape.Cell> out = new ArrayList<>();
        for (StructureShape.Cell c : all) {
            if (!(c.x() == restCell[0] && c.y() == restCell[1] && c.z() == restCell[2])) {
                out.add(c);
            }
        }
        return out;
    }

    /** Rest stool cell of the NPC pilot recorded for this balloon, null without a pilot. */
    private static int[] restCellOf(Deployables.Kind kind, BalloonRegistry.Entry entry) {
        Deployables.CrewSpec spec = Deployables.crewOf(kind.id);
        return spec != null && entry != null && entry.crew() != null ? spec.rest() : null;
    }

    /** Null if every balloon prefab is readable, otherwise the error message for the player (logged). */
    private static Message checkPrefabsReadable() {
        for (Deployables.Kind k : Deployables.BALLOONS) {
            try {
                k.shape();
            } catch (IOException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Prefab read failed");
                Telemetry.error("balloon.takeoff", e, null, null);
                return Texts.t("error.prefabUnreadable").param("error", String.valueOf(e.getMessage()));
            }
        }
        return null;
    }

    /**
     * Removes the blocks of the balloon found, creates the flying entity and registers the flight. Used for
     * take-off by the chain (dry false, pilot given) and for the dry descent of a balloon stopped
     * in the air (dry true): with a pilot (the player closest to the pivot in the gondola),
     * who is then out of fuel, or without a pilot (pilotRef and player null), the entity then being
     * moved by the server. The fuel check is done before the call. Returns null if all is
     * well, otherwise an error message (nothing is removed then, or everything is put back).
     *
     * passengers is the list of the other players in the gondola. Each is seated on a seat (assignSeats)
     * and mounted on the entity (boardPassengers). The capacity check is done before the call for a take-off,
     * in automatic descent (dry) seats are shared if there are more people than seats.
     */
    private Message launch(Store<EntityStore> store, World world, StructureShape s, Found found, ProcessingBenchBlock bench,
                          Ref<EntityStore> pilotRef, PlayerRef player, boolean dry, List<Occupant> passengers) {
        return launch(store, world, s, found, bench, pilotRef, player, dry, passengers, 0);
    }

    /**
     * groundCage (dry only): descent in blocks of a transport balloon's cage that rests on the ground. The cage blocks stay where they are
     * (so do the captured animals), the flying part is the shape without the cage (model without cage) and the chain column is removed.
     */
    private Message launch(Store<EntityStore> store, World world, StructureShape prefabShape, Found found, ProcessingBenchBlock bench,
                          Ref<EntityStore> pilotRef, PlayerRef player, boolean dry, List<Occupant> passengers, int groundCage) {
        return launch(store, world, prefabShape, found, bench, pilotRef, player, dry, passengers, groundCage, null);
    }

    /** NPC pilot voyage of the large balloon: the captain (notified instead of a pilot) and a hook run once the flight is set up. */
    /**
     * spawnAt (nullable): position of the flying entity when it is created, instead of the parked origin. A recall creates it near the
     * station: the parked balloon is usually far from every player, and an entity added in a section without a player near (0.7,
     * NonTicking) is stored away at once by the world.
     */
    record VoyageLaunch(PlayerRef captain, java.util.function.Consumer<BalloonFlight> setup, Rotation flightRotation, Vector3d spawnAt) {
        VoyageLaunch(PlayerRef captain, java.util.function.Consumer<BalloonFlight> setup) {
            this(captain, setup, null, null);
        }

        VoyageLaunch(PlayerRef captain, java.util.function.Consumer<BalloonFlight> setup, Rotation flightRotation) {
            this(captain, setup, flightRotation, null);
        }
    }

    /** Timed take-off (prefab to entity); a dry run is not timed. */
    private Message launch(Store<EntityStore> store, World world, StructureShape prefabShape, Found found, ProcessingBenchBlock bench,
                          Ref<EntityStore> pilotRef, PlayerRef player, boolean dry, List<Occupant> passengers, int groundCage,
                          VoyageLaunch voyageLaunch) {
        long t0 = dry ? 0L : Telemetry.start();
        try {
            return launchUntimed(store, world, prefabShape, found, bench, pilotRef, player, dry, passengers, groundCage, voyageLaunch);
        } finally {
            Telemetry.timing("takeoff", t0, Telemetry.kindId(found.kind()));
        }
    }

    private Message launchUntimed(Store<EntityStore> store, World world, StructureShape prefabShape, Found found, ProcessingBenchBlock bench,
                          Ref<EntityStore> pilotRef, PlayerRef player, boolean dry, List<Occupant> passengers, int groundCage,
                          VoyageLaunch voyageLaunch) {
        StructureShape s = groundCage > 0 ? TransportCage.noCageShape(prefabShape) : prefabShape;
        boolean pilotless = pilotRef == null;
        if (!StructureComponents.unreadable(world, s, found.origin, found.rotation).isEmpty()) {
            return Texts.t("structure.componentsMissing"); // nothing is read or removed yet
        }
        TransformComponent pilotTransform = pilotless ? null
                : store.getComponent(pilotRef, TransformComponent.getComponentType());
        if (!pilotless && pilotTransform == null) {
            return Texts.t("error.noPosition");
        }
        Vector3d pilotPos = pilotless ? null : new Vector3d(pilotTransform.getPosition());
        UUID flightId = pilotless ? UUID.randomUUID() : player.getUuid();

        // 1. The pilot switches to flight before the blocks are removed, to avoid falling.
        Deployables.Kind kind = found.kind();
        // The recall flight flies in the rotation of its docking place (the blocks are removed with the placed rotation).
        Rotation flyRotation = voyageLaunch != null && voyageLaunch.flightRotation() != null ? voyageLaunch.flightRotation() : found.rotation;
        BalloonFlight flight = new BalloonFlight(flightId, pilotRef, world, flyRotation, kind);
        flight.groundCage = groundCage;
        flight.cageHome.set(found.origin);
        if (!pilotless && !setPilotFlying(store, pilotRef, player, true)) {
            return Texts.t("error.movement");
        }
        // automatic descent speed = the pilot's vertical flight speed (already halved above).
        flight.descentSpeed = pilotless ? defaultDescentSpeed(world, store) : pilotDescentSpeed(store, pilotRef);
        // seats assigned before any block is removed (players' current positions). A player already seated
        // on a stool (block mount) is dismounted first: the block is going to disappear.
        BalloonRegistry.Entry crewEntry = Deployables.crewOf(kind.id) != null && groundCage == 0
                ? BalloonRegistry.get(world, found.origin, found.rotation, kind.id) : null;
        int[] restCell = restCellOf(kind, crewEntry);
        List<BalloonFlight.Passenger> seated = assignSeats(store, kind, s, found.origin, found.rotation, passengers, dry, restCell);
        for (BalloonFlight.Passenger p : seated) {
            PassengerCamera.keepSeatedLook(store, p); // seated on a stool: his look is kept
            MountUtil.unseat(store, p.ref);
            if (voyageLaunch != null && voyageLaunch.captain() != null && p.uuid.equals(voyageLaunch.captain().getUuid())) {
                p.boardPos = null; // the captain stays with the vehicle (his disconnect is handled by the voyage)
            }
        }

        // The burner contents are copied then removed from the block: otherwise the game would drop them into the
        // world when the block disappears.
        flight.burner = BurnerFuel.takeFrom(bench);
        // same precaution for the gondola chests, their contents travel with the flight.
        flight.cargo = BalloonCargo.takeFrom(world, s, found.origin, found.rotation);
        String modelId = groundCage > 0 && modelOverride == null && kind.balloon.groundModelId != null
                ? kind.balloon.groundModelId : modelFor(kind);
        flight.modelId = modelId;
        // the contents now only exist in the plugin's memory. The resume file is written
        // (fsync) before the blocks are removed: if the server stops, the next world load
        // puts the balloon and its contents back. Also valid for a flight without a pilot.
        // animals captured in the cage of a transport balloon travel with the flight (also written in the resume file).
        flight.animals.addAll(CageAnimals.takeFromEntry(world, found.origin, found.rotation, kind.id));
        // Ownership copied from the registry entry before it is removed (landing registers it again).
        BalloonRegistry.Entry registered = BalloonRegistry.get(world, found.origin, found.rotation, kind.id);
        flight.ownership = registered != null ? registered.ownership() : Ownership.NONE;
        // A balloon type that can have a pilot keeps what the pilot sees: the registry copy, or a new log.
        flight.sky = Deployables.crewOf(kind.id) != null
                ? (registered != null && registered.sky() != null ? registered.sky().copy() : new SkyLog()) : null;
        // NPC pilot (large balloon): his look is read, then the NPC is removed; a mannequin takes his place in flight.
        Object[] crewLook = null;
        if (crewEntry != null && registered != null && registered.crew() != null) {
            try {
                flight.crew = registered.crew();
                crewLook = AirshipCrew.lookOf(store, AirshipCrew.refOf(world, registered));
                AirshipCrew.remove(store, world, registered);
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Balloon pilot: removal at takeoff failed");
                Telemetry.error("balloon.flight", e, Telemetry.kindId(kind), null);
            }
        }
        BalloonResume.write(flight, found.origin, true);

        // the blocks are going to disappear, the balloon is no longer locked during the flight (landing
        // registers it again, pasteKeepingTerrain). The removals below do not go through the break events.
        BalloonRegistry.remove(world, found.origin, found.rotation, kind.id);

        // 2. Remove the balloon's blocks.
        // First the objects placed on other blocks (ropes, chests, trapdoors...), then the
        // structure, to avoid an object losing its support, breaking and dropping an item.
        RestingBlocks.clear(world, s, found.origin, found.rotation);
        int removed = removeBlocks(world, s, found.origin, found.rotation);
        if (groundCage > 0) {
            // the chain between the cage roof and the basket would be crossed by the basket: removed, the cage itself stays.
            TransportCage.removeChain(world, found.origin, found.rotation, groundCage);
        }

        // 3. Create the flying entity in its place. Dry descent: directly the model without flame.
        if (voyageLaunch != null && voyageLaunch.spawnAt() != null) {
            flight.entityPos.set(voyageLaunch.spawnAt());
        } else {
            flight.entityPos.set(found.origin.x + 0.5, found.origin.y, found.origin.z + 0.5);
        }
        String spawnId = modelId;
        if (dry && ModelAsset.getAssetMap().getAsset(modelId + UNLIT_MODEL_SUFFIX) != null) {
            spawnId = modelId + UNLIT_MODEL_SUFFIX;
        }
        Ref<EntityStore> balloon = spawnModelEntity(store, displayPosition(kind, flight.entityPos, flyRotation), flyRotation, spawnId);
        if (balloon == null) {
            // Failure: the blocks are put back and normal walking is restored.
            TransportCage.pasteOverCage(world, found.origin, found.rotation, groundCage,
                    () -> pastePrefab(kind, world, store, found.origin, found.rotation, landingOwnership(store, flight)));
            restoreBurner(kind, world, store, flight.burner, found.origin, found.rotation);
            restoreCargo(world, store, flight.cargo, found.origin, found.rotation);
            CageAnimals.place(world, found.origin, found.rotation, kind.id, flight.animals, groundCage);
            restoreCrew(world, flight, found.origin, found.rotation, voyageLaunch != null ? CrewRecord.Post.HELM : CrewRecord.Post.STOOL);
            keepSky(flight, found.origin, found.rotation);
            if (!pilotless) {
                setPilotFlying(store, pilotRef, player, false);
            }
            BalloonResume.delete(flightId);
            return Texts.t("error.modelMissing").param("model", spawnId);
        }
        flight.balloonRef = balloon;
        UUIDComponent balloonId = store.getComponent(balloon, UUIDComponent.getComponentType());
        flight.balloonUuid = balloonId != null ? balloonId.getUuid() : null;
        if (!pilotless && attachToPilot) {
            // The client places a mounted entity at the pilot's position plus the offset rotated
            // by the pilot's yaw (the balloon rotated around the pilot when
            // they looked around). So the pilot is placed on the model's pivot (centre of the
            // gondola), which gives a zero offset.
            Vector3d seat = prefabPoint(flight.entityPos, found.rotation, pivot(kind));
            Rotation3f look = new Rotation3f(pilotTransform.getRotation());
            store.putComponent(pilotRef, Teleport.getComponentType(), Teleport.createForPlayer(seat, look));
            pilotPos.set(seat);
            Vector3f attach = found.rotation.rotateYaw(new Vector3f(modelOffset), new Vector3f());
            store.putComponent(balloon, MountedComponent.getComponentType(),
                    Mounts.attach(pilotRef, attach));
            flight.attached = true;
            flight.teleportUntilMs = System.currentTimeMillis() + COLLISION_PAUSE_MS;
        }
        if (!pilotless) {
            flight.pilotOffset.set(pilotPos).sub(flight.entityPos);
            flight.lastValidPilotPos.set(pilotPos);
        }
        // dual rendering. The entity mounted on the pilot is seen by the pilot only, an observer entity (moved by the server) is seen by
        // everybody else. Only for a flight with a pilot that attaches the entity and is not dry (a dry flight collapses to one entity).
        if (!pilotless && !dry && attachToPilot && renderDual && ViewFilter.available()) {
            Ref<EntityStore> observer = VehicleView.spawnObserver(store, balloon, flight.balloonUuid, flightId, spawnId);
            if (observer != null) {
                flight.observerRef = observer;
                flight.dual = true;
                // standing mannequin of the pilot on the observer entity.
                flight.pilotMan = PilotMannequin.create(store, flight.balloonUuid, observer, pilotRef, flightId, System.currentTimeMillis());
            }
        }
        // Model parts (entities that carry the nodes beyond the client's limit), on the entity and on the observer entity if any.
        flight.parts = VehicleParts.spawn(store, partsMode, modelId, balloon, flight.balloonUuid,
                flight.dual ? flight.observerRef : null, flight.dual ? flightId : null);
        if (crewLook != null) {
            spawnCrewMannequin(store, flight, kind, flyRotation, crewEntry.crew(), crewLook, voyageLaunch != null);
        }
        flight.lastCheckedOrigin.set(found.origin);
        flight.takeoffMs = System.currentTimeMillis();
        flight.lastBurnMs = flight.takeoffMs;
        if (dry) {
            // Dry descent: the flight starts out of fuel.
            flight.dry = true;
            flight.lastDescentMs = flight.takeoffMs;
        }
        // passengers are seated before the first write of the resume file (which contains them).
        boardPassengers(store, flight, seated);
        // lights of the yellow crystals (auxiliary entities mounted on the flying entity), no effect if disabled.
        BalloonLights.spawnAll(store, flight, s);
        // light of the burner flame (not for a dry descent, flame off).
        BalloonLights.spawnBurner(store, flight, s);
        // The chain in flight: an interactable helper entity, using it lands the balloon (like the airship helm).
        BalloonLights.spawnChain(store, flight, s);
        if (voyageLaunch != null && voyageLaunch.setup() != null) {
            voyageLaunch.setup().accept(flight);
        }
        flights.put(flightId, flight);
        flight.lastResumeMs = flight.takeoffMs;
        BalloonResume.write(flight, voyageLaunch != null && voyageLaunch.flightRotation() != null ? flight.currentOrigin() : found.origin, false);
        if (dry) {
            if (!pilotless) {
                player.sendMessage(Texts.t("fuel.dryDescentStart"));
                enterDry(store, flight);
            }
        } else {
            PlayerRef notified = player != null ? player : voyageLaunch != null ? voyageLaunch.captain() : null;
            if (notified != null) {
                FuelHud.show(store, notified, FuelHud.Vehicle.BALLOON, flight.burner.remainingSeconds(), flight.burner.fuelItems());
            }
        }
        return null;
    }

    /** Seated mannequin of the NPC pilot on the rest stool: same seat offset as a passenger, twin on the observer entity if dual. Never throws. */
    /**
     * Turns the crew mannequin of a balloon each tick: the client keeps the yaw of a mounted entity's own transform, so it is set to the
     * balloon heading (its placement rotation, the balloon does not turn in flight) plus the mannequin's local yaw. Never throws.
     */
    private static void faceCrew(Store<EntityStore> store, BalloonFlight flight) {
        AirshipCrew.Mannequin m = flight.crewMan;
        if (m != null) {
            AirshipCrew.faceYaw(store, m, (float) flight.rotation.getRadians() + m.localYaw);
        }
    }

    private void spawnCrewMannequin(Store<EntityStore> store, BalloonFlight flight, Deployables.Kind kind, Rotation rotation,
                                    CrewRecord crew, Object[] look, boolean standingAtHelm) {
        try {
            // Voyage: the pilot stands at the helm (pivot cell, feet on the floor, no seat offset). Otherwise he sits on the rest stool.
            int[] cell = standingAtHelm ? Deployables.crewOf(kind.id).helm() : Deployables.crewOf(kind.id).rest();
            Vector3f seat = new Vector3f(cell[0], cell[1] + (standingAtHelm ? 0f : seatHeight), cell[2]);
            flight.crewMan = AirshipCrew.createMannequin(store, flight.balloonUuid, flight.balloonRef, flight.dual ? flight.observerRef : null,
                    flight.pilotUuid, prefabPoint(flight.entityPos, rotation, seat), attachOffset(kind, seat), look, System.currentTimeMillis(),
                    standingAtHelm ? AirshipCrew.POSE_STAND : AirshipCrew.POSE_SIT);
            if (flight.crewMan != null && !standingAtHelm) {
                flight.crewMan.localYaw = AirshipCrew.seatYaw(Deployables.crewOf(kind.id).restRotation());
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Balloon pilot: mannequin not created");
            Telemetry.error("balloon.flight", e, Telemetry.kindId(kind), null);
        }
    }

    /** Registers the sky log of a landed balloon with its entry (a copy: the flight's log is world-thread only) and forgets the last cell. */
    private void keepSky(BalloonFlight flight, Vector3i origin, Rotation rotation) {
        SkyLog k = flight.sky;
        if (k == null) {
            return;
        }
        BalloonRegistry.setSky(flight.world, origin, rotation, flight.kind.id, k.copy());
        k.forgetLastPosition();
    }

    /** Records the cell of the balloon every tick, and once a second the stations within reach of it. Never throws. */
    private void recordSky(BalloonFlight flight, long now) {
        SkyLog k = flight.sky;
        if (k == null) {
            return;
        }
        try {
            k.record(flight.entityPos.x, flight.entityPos.z);
            if (now - flight.skyScanMs < StationDiscovery.SCAN_INTERVAL_MS) {
                return;
            }
            flight.skyScanMs = now;
            StationDiscovery.scan(k, TransitNetwork.get().stations(flight.world.getName()), flight.entityPos.x, flight.entityPos.z);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Balloon sky log: recording failed");
            Telemetry.error("balloon.flight", e, Telemetry.kindId(flight.kind), "sky");
        }
    }

    /** The NPC pilot is back after a landing, a failed take-off or a resume: recorded on the stool in the new entry and recreated. Never throws. */
    private void restoreCrew(World world, BalloonFlight flight, Vector3i origin, Rotation rotation) {
        restoreCrew(world, flight, origin, rotation, flight.voyage != null ? CrewRecord.Post.HELM : CrewRecord.Post.STOOL);
    }

    /** Same with an explicit post (a failed voyage launch has no voyage on the flight yet but the pilot belongs at the helm). */
    private void restoreCrew(World world, BalloonFlight flight, Vector3i origin, Rotation rotation, CrewRecord.Post post) {
        if (flight.crew == null) {
            return;
        }
        try {
            BalloonRegistry.setCrew(world, origin, rotation, flight.kind.id, flight.crew.withPost(post));
            AirshipCrew.ensure(world, BalloonRegistry.get(world, origin, rotation, flight.kind.id));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Balloon pilot: return to post failed");
            Telemetry.error("balloon.flight", e, Telemetry.kindId(flight.kind), null);
        }
    }

    /**
     * Removes the blocks of the balloon placed at this origin, without particles and without dropped items. First the
     * objects placed on other blocks (ropes, chests, trapdoors...), then the structure, to avoid an object losing
     * its support, breaking and dropping an item. Only blocks of the prefab's type are removed (terrain left in
     * an unfolded ladder cell, stays). Used for take-off (launch), removal by an administrator and tent packing (
     * StructureRemoval: the anchor block is that of the shape passed).
     * Returns the number of blocks removed.
     */
    static int removeBlocks(World world, StructureShape s, Vector3i origin, Rotation rotation) {
        return removeBlocks(world, s, origin, rotation, false);
    }

    /**
     * Same, with a broader notion of "attached" for the airship prototype (benches, posters, potions, books...): everything that
     * is not a structural block (Cloth_, Wood_, Rock_, Soil_) is removed first. The balloon and the tent keep the original rule.
     */
    static int removeBlocks(World world, StructureShape s, Vector3i origin, Rotation rotation, boolean broadAttached) {
        int removed = 0;
        // Attached blocks first (passes 0 and 1), then the structure (2 and 3), and in each group the filler cells before the origin cells. Removing the
        // origin cell of a multi-cell block first made the game remove its filler cells itself (FillerBlockUtil.removeFillerBlocksAt,
        // called by WorldChunk.setBlock), with break particles: the airship burst into particles at takeoff.
        SectionReader reader = new SectionReader(world.getChunkStore());
        for (int pass = 0; pass < 4; pass++) {
            for (StructureShape.Cell c : s.cells()) {
                if ((broadAttached ? isAttachedBroad(c) : isAttached(c)) != (pass < 2) || (c.filler() != 0) != (pass % 2 == 0)) {
                    continue;
                }
                Vector3i p = c.rotated(rotation).add(origin);
                BlockType bt = SectionBlocks.typeAt(reader, p.x, p.y, p.z);
                boolean bagCell = c.baseName().startsWith("Camping_Pack_Placed_");
                if (bt != null && (bagCell ? StructureRemoval.removeCell(true, sameBlock(bt, c)) : sameBlock(bt, c))) {
                    // The anchor block (the burner, formerly the brazier, or the tent's campfire) is removed without the "no particles" option: with it, the flame
                    // stayed displayed in the sky (suspected cause). The airship (broadAttached) is excluded: its
                    // anchor is the wooden helm, which burst into break particles, and its block particles are cancelled apart.
                    boolean flameAnchor = !broadAttached && s.anchor().baseName().equals(c.baseName())
                            && s.anchor().x() == c.x() && s.anchor().y() == c.y() && s.anchor().z() == c.z();
                    int settings = flameAnchor ? 0 : SET_BLOCK_NO_PARTICLES;
                    SectionBlocks.setAt(world.getChunkStore(), p.x, p.y, p.z, BlockType.EMPTY_KEY, settings);
                    removed++;
                    if (settings == 0) {
                        cancelBlockFlame(world, p);
                    }
                }
            }
        }
        // Cells that older placed structures held and the prefab no longer has (never part of the prefab: nothing is pasted there).
        for (StructureShape.Cell c : s.legacyCells()) {
            Vector3i p = c.rotated(rotation).add(origin);
            BlockType bt = SectionBlocks.typeAt(reader, p.x, p.y, p.z);
            if (bt != null && sameBlock(bt, c)) {
                SectionBlocks.setAt(world.getChunkStore(), p.x, p.y, p.z, BlockType.EMPTY_KEY, SET_BLOCK_NO_PARTICLES);
                removed++;
            }
        }
        return removed;
    }

    /** A balloon recognised in the world: type, origin, rotation and share of its flight cells in place (0 if not measured). */
    record Found(Deployables.Kind kind, Vector3i origin, Rotation rotation, double ratio) {
    }

    /**
     * Looks for an anchor burner then checks that the prefab blocks are in place around it. Every balloon type is tried
     * (same anchor block for all), with the 4 rotations, and the best share of flight cells in place wins (at least MATCH_RATIO).
     */
    private Found findBalloon(World world, Vector3d around) {
        return find(world, around, Deployables.BALLOONS);
    }

    /**
     * Generalised recognition (airship prototype): tries every type of the list around the anchor blocks found within
     * SEARCH_RADIUS of the point, with the 4 rotations, best share of flight cells in place wins (at least MATCH_RATIO).
     */
    Found find(World world, Vector3d around, List<Deployables.Kind> kinds) {
        return find(world, around, kinds, null);
    }

    /**
     * recognition in two steps. 1. For each anchor block, the best type and rotation (the registered priority only
     * competes at the same anchor). 2. Between anchors: the one whose nacelle contains the search point, otherwise the nearest
     * (to the pivot for a balloon, to the anchor otherwise). With an anchor hint (the burner above the chain that was used), only
     * that anchor is tried.
     */
    Found find(World world, Vector3d around, List<Deployables.Kind> kinds, Vector3i anchorHint) {
        int cx = (int) Math.floor(around.x), cy = (int) Math.floor(around.y), cz = (int) Math.floor(around.z);
        Found bestInside = null;
        double insideDist = Double.MAX_VALUE;
        Found bestNear = null;
        double nearDist = Double.MAX_VALUE;
        int x0 = anchorHint != null ? anchorHint.x : cx - SEARCH_RADIUS;
        int x1 = anchorHint != null ? anchorHint.x : cx + SEARCH_RADIUS;
        int y0 = anchorHint != null ? anchorHint.y : cy - SEARCH_RADIUS;
        int y1 = anchorHint != null ? anchorHint.y : cy + SEARCH_RADIUS;
        int z0 = anchorHint != null ? anchorHint.z : cz - SEARCH_RADIUS;
        int z1 = anchorHint != null ? anchorHint.z : cz + SEARCH_RADIUS;
        SectionReader reader = new SectionReader(world.getChunkStore());
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockType bt = SectionBlocks.typeAt(reader, x, y, z);
                    if (bt == null) {
                        continue;
                    }
                    Found atAnchor = null;
                    for (Deployables.Kind kind : kinds) {
                        StructureShape s = kind.shapeOrNull();
                        if (s == null || !sameBlock(bt, s.anchor())) {
                            continue;
                        }
                        for (Rotation r : Rotation.VALUES) {
                            Vector3i origin = new Vector3i(x, y, z).sub(s.anchor().rotated(r));
                            double ratio = matchRatioRegistered(world, kind, s, origin, r);
                            if (ratio >= MATCH_RATIO && (atAnchor == null || ratio > atAnchor.ratio)) {
                                atAnchor = new Found(kind, origin, r, ratio);
                            }
                        }
                    }
                    if (atAnchor == null) {
                        continue;
                    }
                    double[] d = anchorDistance(atAnchor, around, x, y, z);
                    if (d[0] >= 0 && d[0] < insideDist) {
                        insideDist = d[0];
                        bestInside = atAnchor;
                    }
                    if (d[1] < nearDist) {
                        nearDist = d[1];
                        bestNear = atAnchor;
                    }
                }
            }
        }
        return bestInside != null ? bestInside : bestNear;
    }

    /**
     * [distance to the pivot if the point is inside the balloon's nacelle (-1 otherwise), distance to the pivot (balloon)
     * or to the anchor (other types)].
     */
    private double[] anchorDistance(Found f, Vector3d point, int ax, int ay, int az) {
        Deployables.BalloonSpec spec = f.kind().balloon;
        if (spec == null) {
            return new double[]{-1, new Vector3d(ax + 0.5, ay + 0.5, az + 0.5).distance(point)};
        }
        Vector3f nMin = spec.nacelleMin;
        Vector3f nMax = spec.nacelleMax;
        Vector3f pv = pivot(f.kind());
        Rotation back = Rotation.None.subtract(f.rotation());
        Vector3f local = back.rotateYaw(new Vector3f((float) (point.x - (f.origin().x + 0.5)), (float) (point.y - f.origin().y),
                (float) (point.z - (f.origin().z + 0.5))), new Vector3f());
        double d = local.distance(pv);
        boolean inside = local.x >= nMin.x && local.x <= nMax.x && local.y >= nMin.y && local.y <= nMax.y
                && local.z >= nMin.z && local.z <= nMax.z;
        return new double[]{inside ? d : -1, d};
    }

    /**
     * Same: a structure that is in the registry at this origin and rotation (transport balloon) is compared in its registered
     * state (cage lowered, side open) and, if it matches, wins over every other type measured at the same burner
     * (TransportCage.REGISTERED_RATIO): the small balloon's shape matches about 90 % in a transport balloon.
     */
    private double matchRatioRegistered(World world, Deployables.Kind kind, StructureShape base, Vector3i origin, Rotation r) {
        double ratio = matchRatio(world, TransportCage.shapeAt(world, kind, base, origin, r), origin, r);
        return ratio >= MATCH_RATIO && TransportCage.registered(world, kind, origin, r) ? TransportCage.REGISTERED_RATIO : ratio;
    }

    /** The shape of a recognised or registered balloon in its registered state, the prefab's if it has no cage state. */
    static StructureShape shapeOfFound(World world, Found f) {
        StructureShape base = f.kind().shapeOrNull();
        return base == null ? null : TransportCage.shapeAt(world, f.kind(), base, f.origin(), f.rotation());
    }

    /** Share of the flight cells (0 to 1) that are in place for a prefab at this origin and rotation. */
    private double matchRatio(World world, StructureShape s, Vector3i origin, Rotation r) {
        int total = s.flightCells().size();
        // Same threshold as before: ceil(total * MATCH_RATIO) cells are needed. Rounded here to avoid a different float result.
        int needed = (int) Math.ceil(total * MATCH_RATIO);
        int m = countMatches(world, s, origin, r);
        return m >= needed ? Math.max(MATCH_RATIO, m / (double) total) : 0;
    }

    private int countMatches(World world, StructureShape s, Vector3i origin, Rotation r) {
        int m = 0;
        SectionReader reader = new SectionReader(world.getChunkStore());
        // only flight cells count, the unfolded ladder may be missing (terrain) without being a problem.
        for (StructureShape.Cell c : s.flightCells()) {
            Vector3i p = c.rotated(r).add(origin);
            BlockType bt = SectionBlocks.typeAt(reader, p.x, p.y, p.z);
            if (bt != null && sameBlock(bt, c)) {
                m++;
            }
        }
        return m;
    }

    private static boolean isAttached(StructureShape.Cell c) {
        String n = c.baseName();
        // Mod blocks: chain and burner (placed one on top of the other).
        return n.startsWith("Furniture_") || n.startsWith("Deco_") || n.startsWith("Metal_")
                || n.startsWith("Hotair_Balloon_");
    }

    private static boolean isAttachedBroad(StructureShape.Cell c) {
        String n = c.baseName();
        return !(n.startsWith("Cloth_") || n.startsWith("Wood_") || n.startsWith("Rock_") || n.startsWith("Soil_")) || n.startsWith("Wood_Softwood_Fence");
    }

    static boolean sameBlock(BlockType bt, StructureShape.Cell c) {
        String id = bt.getId();
        if (id == null) {
            return false;
        }
        String n = id.startsWith("*") ? id.substring(1) : id;
        if (n.startsWith(c.baseName())) {
            return true;
        }
        return legacyAlias(c.baseName(), n);
    }

    /**
     * Blocks that older ships still hold in a cell whose prefab block was replaced later:
     * the game's Deco_Map (desk), the game's crude ladder (rope ladder) and the game's pipes (ship smoke blocks).
     */
    static boolean legacyAlias(String prefabName, String worldBase) {
        if ("Airship_Captain_Map_Desk".equals(prefabName)) {
            return worldBase.startsWith("Deco_Map");
        }
        if ("Airship_Exhaust_Pipe".equals(prefabName)) {
            return worldBase.startsWith("Metal_Iron_Pipe_Short");
        }
        if ("Steamboat_Chimney_Top".equals(prefabName)) {
            return worldBase.startsWith("Metal_Bronze_Pipe_Large_Mouthpiece");
        }
        if (prefabName.startsWith("Wood_") && prefabName.endsWith("_Trunk")) {
            // the posts of the first boat station piers were beams
            return worldBase.startsWith("Wood_") && worldBase.endsWith("_Beam");
        }
        return "Airship_Rope_Ladder".equals(prefabName) && worldBase.startsWith("Furniture_Crude_Ladder");
    }

    private Ref<EntityStore> spawnModelEntity(Store<EntityStore> store, Vector3d position, Rotation rotation, String id) {
        return spawnModelEntity(store, position, rotation.getRadians() + MODEL_YAW_CORRECTION, id);
    }

    /** Same as above with the entity's yaw given directly, in radians (airship: free heading). */
    Ref<EntityStore> spawnModelEntity(Store<EntityStore> store, Vector3d position, double yawRadians, String id) {
        return spawnModelEntity(store, position, yawRadians, id, null);
    }

    /** Same with a given UUID for the entity (the observer entity has a deterministic one, so a resume can remove an orphan). */
    Ref<EntityStore> spawnModelEntity(Store<EntityStore> store, Vector3d position, double yawRadians, String id, UUID uuid) {
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(id);
        if (asset == null) {
            LOGGER.at(Level.WARNING).log("Model %s not found", id);
            return null;
        }
        Model model = Model.createUnitScaleModel(asset);
        Rotation3f rot = new Rotation3f();
        rot.setYaw((float) yawRadians);

        Holder<EntityStore> holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(position), rot));
        if (uuid != null) {
            holder.addComponent(UUIDComponent.getComponentType(), new UUIDComponent(uuid));
        } else {
            holder.ensureComponent(UUIDComponent.getComponentType());
        }
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        holder.addComponent(BoundingBox.getComponentType(), new BoundingBox(model.getBoundingBox()));
        // Without a NetworkId, the entity exists on the server side but is never sent to clients
        // (seen in game: nothing was displayed). The game's minecart adds it the same way
        // (MountSystems$EnsureMinecartComponents). Intangible: no physical collision with
        // the entity, collisions are handled by BalloonManager.
        holder.putComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.ensureComponent(Intangible.getComponentType());
        // without this marker, EntitySystems$EnsureForSerializable makes the entity saveable and the
        // world saves it with its chunks (a ghost entity without a model reappears on load).
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        // carries the sound effect of the flame jet (EffectControllerComponent.addEffect). Nothing is saved (NonSerialized).
        holder.addComponent(EffectControllerComponent.getComponentType(), new EffectControllerComponent());
        Ref<EntityStore> ref = store.addEntity(holder, AddReason.SPAWN);
        if (ref == null || !ref.isValid()) {
            // 0.7 stores away at once an entity added in a section without a player near (NonTicking).
            LOGGER.at(Level.WARNING).log("Model %s: entity not added at (%.0f, %.0f, %.0f), section without a player near",
                    id, position.x, position.y, position.z);
            return null;
        }
        return ref;
    }

    /** Enables or disables the pilot's free flight. */
    private boolean setPilotFlying(Store<EntityStore> store, Ref<EntityStore> pilotRef, PlayerRef player, boolean flying) {
        return setPilotFlying(store, pilotRef, player, flying, FLY_SPEED_FACTOR);
    }

    /** Same with the flight speed factor given (airship: tunable), without a helm (standing pose). The factor applies to the current settings. */
    boolean setPilotFlying(Store<EntityStore> store, Ref<EntityStore> pilotRef, PlayerRef player, boolean flying, float speedFactor) {
        return setPilotFlying(store, pilotRef, player, flying, speedFactor, false);
    }

    /**
     * Enables or disables the pilot's flight. While the pilot flies, the model sent to the clients is a variant without the creative
     * flight animations (PilotPose): standing, with the arms towards the helm when helm is true. The model change resets the movement
     * settings, so the pose is applied before the fly settings and restored before the reset.
     */
    boolean setPilotFlying(Store<EntityStore> store, Ref<EntityStore> pilotRef, PlayerRef player, boolean flying, float speedFactor,
                           boolean helm) {
        if (flying) {
            if (store.getComponent(pilotRef, MovementManager.getComponentType()) == null) {
                return false;
            }
            PilotPose.apply(store, pilotRef, player.getUuid(), helm);
        } else {
            PilotPose.restore(store, pilotRef, player.getUuid());
        }
        MovementManager mm = store.getComponent(pilotRef, MovementManager.getComponentType());
        if (mm == null) {
            return false;
        }
        if (flying) {
            MovementSettings settings = mm.getSettings();
            settings.fly = FlyMode.Forced;
            settings.horizontalFlySpeed *= speedFactor;
            settings.verticalFlySpeed *= speedFactor;
            mm.update(player.getPacketHandler());
        } else {
            mm.resetDefaultsAndUpdate(pilotRef, store);
        }
        return true;
    }

    /** Back to the default movement settings while the pilot keeps the pose (no model is sent), before the speeds are set again. */
    void resetPilotSettings(Store<EntityStore> store, Ref<EntityStore> pilotRef) {
        MovementManager mm = store.getComponent(pilotRef, MovementManager.getComponentType());
        if (mm != null) {
            mm.resetDefaultsAndUpdate(pilotRef, store);
        }
    }

    /** Only changes the pilot's flight mode (without touching the speeds). */
    static void setFlyMode(Store<EntityStore> store, Ref<EntityStore> pilotRef, FlyMode mode) {
        if (!pilotRef.isValid()) {
            return;
        }
        MovementManager mm = store.getComponent(pilotRef, MovementManager.getComponentType());
        PlayerRef player = store.getComponent(pilotRef, PlayerRef.getComponentType());
        if (mm == null || player == null) {
            return;
        }
        mm.getSettings().fly = mode;
        mm.update(player.getPacketHandler());
    }

    /**
     * Ownership to register when a flight is put back down: Ownership.NONE for a transit balloon, otherwise
     * Ownership.landingOwner with the pilot still aboard (valid ref) as fallback owner.
     */
    Ownership landingOwnership(Store<EntityStore> store, BalloonFlight flight) {
        if (flight.transit != null) {
            return Ownership.NONE;
        }
        Ref<EntityStore> ref = flight.pilotRef;
        if (ref == null || !ref.isValid() || flight.pilotUuid == null) {
            return Ownership.landingOwner(flight.ownership, null, null);
        }
        String name = null;
        try {
            PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
            name = pr != null ? pr.getUsername() : null;
        } catch (RuntimeException e) {
            // The name stays unknown.
        }
        return Ownership.landingOwner(flight.ownership, flight.pilotUuid, name);
    }

    /** Places the prefab of the given type and registers the structure with this ownership. */
    void pastePrefab(Deployables.Kind kind, World world, Store<EntityStore> store, Vector3i origin, Rotation rotation, Ownership own) {
        Path path = PrefabStore.get().findAssetPrefabPath(kind.prefabPath);
        if (path == null) {
            LOGGER.at(Level.WARNING).log("Prefab %s not found for landing", kind.prefabPath);
            return;
        }
        try {
            pasteKeepingTerrain(PrefabBufferUtil.getCached(path), world, kind.shape(), origin, rotation, 1 | 8, store, kind.id, own);
        } catch (IOException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Prefab unreadable, landing without terrain protection");
            Telemetry.error("balloon.land", e, Telemetry.kindId(kind), null);
            PrefabUtil.paste(PrefabBufferUtil.getCached(path), world, new Vector3i(origin), rotation,
                    new FastRandom(), 1 | 8, 0, store);
        }
    }

    /** A terrain block kept before placement. */
    private record Terrain(int x, int y, int z, int id, BlockType type, int rotation, int filler) {
    }

    /**
     * Places the prefab without overwriting the terrain with the unfolded ladder. The prefab is pasted in full
     * (PrefabUtil.paste cannot skip cells), then the solid blocks that occupied an unfolded ladder cell
     * are put back (identifier, rotation, filler). The components of a terrain block (chest) are not
     * kept. Ladder cells already occupied by something other than a solid block are overwritten, except
     * liquid cells: the ladder stops at the surface, the original empty block is put back. The prefab has
     * no fluid entry on these cells, so PrefabUtil.paste does not touch the water there.
     * Used by every placement path: landing (chain or command), dry burner, resume and crate.
     */
    /** Registers the structure of the given type and its owner (nullable) in the registry. */
    static void pasteKeepingTerrain(com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer buffer,
                                    World world, StructureShape s, Vector3i origin, Rotation rotation, int flags,
                                    com.hypixel.hytale.component.ComponentAccessor<EntityStore> accessor,
                                    String kind, Ownership own) {
        pasteKeepingTerrain(buffer, world, s, origin, rotation, flags, accessor, kind, own, Integer.MIN_VALUE);
    }

    /** True for the soil blocks of the station's grass layer (base names Soil_Grass and Soil_Dirt). */
    static boolean isSoilBlock(String baseName) {
        return "Soil_Grass".equals(baseName) || "Soil_Dirt".equals(baseName);
    }

    /**
     * True if an existing block must be put back after the paste: the prefab block is a soil block of the grass layer
     * (prefab y = layerY) and the world already holds a solid block there. Every other prefab block (the stone path of the
     * same layer included) is always placed. Pure, tested in TransitTests.
     */
    static boolean keepTerrainAt(String prefabBlock, int prefabY, BlockMaterial existing, int layerY) {
        return prefabY == layerY && isSoilBlock(prefabBlock) && existing == BlockMaterial.Solid;
    }

    /** Same with the station's grass layer (Deployables.STATION_GRASS_Y). */
    static boolean keepTerrainAt(String prefabBlock, int prefabY, BlockMaterial existing) {
        return keepTerrainAt(prefabBlock, prefabY, existing, Deployables.STATION_GRASS_Y);
    }

    /**
     * Same as above, and the soil blocks (Soil_Grass, Soil_Dirt) of the prefab layer keepLayerY (prefab frame, Integer.MIN_VALUE = none) over a
     * solid block keep that block: the station's grass base does not replace the terrain.
     */
    static void pasteKeepingTerrain(com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer buffer,
                                    World world, StructureShape s, Vector3i origin, Rotation rotation, int flags,
                                    com.hypixel.hytale.component.ComponentAccessor<EntityStore> accessor,
                                    String kind, Ownership own, int keepLayerY) {
        pasteKeepingTerrain(buffer, world, s, origin, rotation, flags, accessor, kind, own, keepLayerY, true);
    }

    /** Same, and the registry entry of the structure is written only when inscribe is true (a whole station whose quay is inscribed on its own). */
    static void pasteKeepingTerrain(com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer buffer,
                                    World world, StructureShape s, Vector3i origin, Rotation rotation, int flags,
                                    com.hypixel.hytale.component.ComponentAccessor<EntityStore> accessor,
                                    String kind, Ownership own, int keepLayerY, boolean inscribe) {
        List<Terrain> kept = new ArrayList<>();
        SectionReader reader = new SectionReader(world.getChunkStore());
        List<StructureShape.Cell> protectedCells = new ArrayList<>(s.unfoldedLadder());
        if (keepLayerY != Integer.MIN_VALUE) {
            for (StructureShape.Cell c : s.cells()) {
                if (c.y() == keepLayerY) {
                    Vector3i q = c.rotated(rotation).add(origin);
                    BlockType existing = SectionBlocks.typeAt(reader, q.x, q.y, q.z);
                    if (keepTerrainAt(c.baseName(), c.y(), existing != null ? existing.getMaterial() : null, keepLayerY)) {
                        protectedCells.add(c);
                    }
                }
            }
        }
        for (StructureShape.Cell c : protectedCells) {
            Vector3i p = c.rotated(rotation).add(origin);
            BlockType bt = SectionBlocks.typeAt(reader, p.x, p.y, p.z);
            // typeAt is null when the section is not in memory, so the reads below are reliable.
            if (bt != null && blocksBalloon(reader, p.x, p.y, p.z)) {
                kept.add(new Terrain(p.x, p.y, p.z, reader.getBlock(p.x, p.y, p.z), bt,
                        reader.getRotationIndex(p.x, p.y, p.z), reader.getFiller(p.x, p.y, p.z)));
            }
        }
        PrefabUtil.paste(buffer, world, new Vector3i(origin), rotation, new FastRandom(), flags, 0, accessor);
        for (Terrain t : kept) {
            if (!SectionBlocks.setAt(world.getChunkStore(), t.x, t.y, t.z, t.id, t.type, t.rotation, t.filler,
                    SET_BLOCK_NO_PARTICLES)) {
                LOGGER.at(Level.WARNING).log("Terrain not restored at (%d, %d, %d): section not loaded", t.x, t.y, t.z);
            }
        }
        // the placed balloon is locked (block breaking and placing cancelled, BalloonLockSystems).
        if (inscribe) {
            BalloonRegistry.add(world, origin, rotation, kind, own);
        }
    }

    /** Balloon type of a crate's prefab, null if the given prefab is not a balloon's. */
    Deployables.Kind balloonKindFor(String prefabPath) {
        Deployables.Kind k = Deployables.forPrefab(prefabPath);
        return k != null && k.isBalloon() ? k : null;
    }

    // ------------------------------------------------------------------ landing

    public Message land(Store<EntityStore> store, PlayerRef player, boolean voluntary) {
        BalloonFlight flight = flights.get(player.getUuid());
        if (flight == null) {
            return Texts.t("error.notPiloting");
        }
        if (flight.groundCage > 0) {
            // the balloon is coming down onto its cage, placing it on the spot would leave the cage behind.
            return Texts.t("error.groundCage");
        }
        if (flight.driven) {
            // the pilot is seated and their position is no longer that of a free flight: place in position, in the
            // last free cell of the descent and with the flight's orientation.
            Vector3i here = flight.currentOrigin();
            try {
                if (exceedsHeight(flight.kind.shape(), here, flight.rotation)) {
                    return Texts.t("error.heightLimit");
                }
                if (collides(flight.world, flight.kind.shape(), here, flight.rotation)) {
                    return Texts.t("error.noRoom");
                }
                Message zone = stationZoneCheck(flight, here, flight.rotation, voluntary);
                if (zone != null) {
                    return zone;
                }
            } catch (IOException e) {
                return Texts.t("error.prefabUnreadable").param("error", String.valueOf(e.getMessage()));
            }
            finishFlight(store, flight, here);
            return null;
        }
        TransformComponent pilot = store.getComponent(flight.pilotRef, TransformComponent.getComponentType());
        if (pilot == null) {
            return Texts.t("error.noPosition");
        }
        // New orientation: that of the pilot's look direction, as at deployment.
        Rotation facing = Rotation.closestOfDegrees((float) Math.toDegrees(pilot.getRotation().y));
        Message error = landWith(store, flight, pilot, facing.add(LANDING_ROTATION_OFFSET), voluntary);
        if (error != null && flight.rotation != facing.add(LANDING_ROTATION_OFFSET)) {
            // No room in the look direction: keep the flight's orientation.
            error = landWith(store, flight, pilot, flight.rotation, voluntary);
        }
        return error;
    }

    /** Timed landing (entity to prefab). */
    private Message landWith(Store<EntityStore> store, BalloonFlight flight, TransformComponent pilot, Rotation newRotation,
                             boolean voluntary) {
        long t0 = Telemetry.start();
        try {
            return landWithUntimed(store, flight, pilot, newRotation, voluntary);
        } finally {
            Telemetry.timing("land", t0, Telemetry.kindId(flight.kind));
        }
    }

    private Message landWithUntimed(Store<EntityStore> store, BalloonFlight flight, TransformComponent pilot, Rotation newRotation,
                             boolean voluntary) {
        // Pilot position in the prefab frame (measured at take-off), then the origin
        // that keeps the pilot at the same spot in the gondola with the new orientation.
        Vector3f local = Rotation.None.subtract(flight.rotation)
                .rotateYaw(new Vector3f((float) flight.pilotOffset.x, (float) flight.pilotOffset.y, (float) flight.pilotOffset.z), new Vector3f());
        Vector3f turned = newRotation.rotateYaw(local, new Vector3f());
        Vector3d pilotPos = pilot.getPosition();
        Vector3d entity = new Vector3d(pilotPos).sub(turned.x, turned.y, turned.z);
        Vector3i origin = flight.originCell(entity);
        try {
            if (exceedsHeight(flight.kind.shape(), origin, newRotation)) {
                return Texts.t("error.heightLimit");
            }
            if (collides(flight.world, flight.kind.shape(), origin, newRotation)) {
                return Texts.t("error.noRoom");
            }
            Message zone = stationZoneCheck(flight, origin, newRotation, voluntary);
            if (zone != null) {
                return zone;
            }
        } catch (IOException e) {
            return Texts.t("error.prefabUnreadable").param("error", String.valueOf(e.getMessage()));
        }
        finishFlight(store, flight, origin, newRotation);
        return null;
    }

    /**
     * Protected station zone: a voluntary landing inside it is refused (message returned); a forced one is logged and goes
     * ahead (null returned).
     */
    private Message stationZoneCheck(BalloonFlight flight, Vector3i origin, Rotation rotation, boolean voluntary) throws IOException {
        String station;
        try {
            station = StationZone.blockingStation(flight.world, flight.kind.id, flight.kind.shape(), origin, rotation);
        } catch (RuntimeException e) {
            // A failing lookup must never break a pose, forced or voluntary: treated as "no zone".
            LOGGER.at(Level.WARNING).withCause(e).log("Station zone not checked (%s): treated as absent", flight.kind.id);
            return null;
        }
        if (station == null) {
            return null;
        }
        if (voluntary) {
            return Texts.t("deploy.stationZone").param("station", station);
        }
        return null;
    }

    /** Places the blocks at the given origin, removes the entity and gives walking back to the pilot. */
    void finishFlight(Store<EntityStore> store, BalloonFlight flight, Vector3i origin) {
        finishFlight(store, flight, origin, flight.rotation);
    }

    void finishFlight(Store<EntityStore> store, BalloonFlight flight, Vector3i origin, Rotation rotation) {
        if (flight.transit != null && flight.transit.phase == TransitFlight.Phase.APPROACH) {
            TransitNetwork.Station station = TransitNetwork.get().byNameWithQuay(flight.world.getName(), flight.transit.from);
            if (station == null || !origin.equals(StationQueue.dockOrigin(station))) {
                // Stopped above the dock (a block was built over the pad): never placed there, the quay retries later.
                endTransit(store, flight);
                if (station != null) {
                    StationQueue.onApproachFailed(flight.world, station);
                }
                return;
            }
        }
        flights.remove(flight.pilotUuid);
        hideFuel(flight);
        endVoyageCleanup(store, flight);
        // lights first (the luminous blocks come back with the prefab, no double lighting).
        BalloonLights.removeAll(store, flight);
        BalloonLights.removeChain(store, flight);
        setBurnerRoar(store, flight, false);
        // onto a cage left on the ground, the cage blocks are kept and the registry entry carries the remaining descent (0 at the target).
        int cageRemaining = flight.groundCage > 0 ? TransportCage.remainingDescent(origin.y, flight.cageHome.y, flight.groundCage) : 0;
        if (flight.groundCage > 0) {
            TransportCage.pasteOverCage(flight.world, origin, rotation, cageRemaining,
                    () -> pastePrefab(flight.kind, flight.world, store, origin, rotation, landingOwnership(store, flight)));
        } else {
            pastePrefab(flight.kind, flight.world, store, origin, rotation, landingOwnership(store, flight));
        }
        if (flight.transit != null) {
            // Transit balloon: no burner bench, the flame stays lit while it rests at the dock.
            try {
                setBurnerLit(flight.world, flight.kind.shape().burner().rotated(rotation).add(origin), true);
            } catch (IOException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Transport balloon flame not lit");
                Telemetry.error("transit", e, Telemetry.kindId(flight.kind), tphase(flight));
            }
        } else {
            restoreBurner(flight.kind, flight.world, store, flight.burner, origin, rotation);
        }
        restoreCargo(flight.world, store, flight.cargo, origin, rotation);
        restoreCrew(flight.world, flight, origin, rotation);
        keepSky(flight, origin, rotation);
        // the captured animals are put back in the placed cage (still frozen, noted in the registry entry).
        CageAnimals.place(flight.world, origin, rotation, flight.kind.id, flight.animals, cageRemaining);
        // passengers are dismounted and placed next to their seat (the balloon is back to blocks).
        disembarkPassengers(store, flight, origin, rotation);
        // the flight is over, the resume file no longer has a reason to exist.
        BalloonResume.delete(flight.pilotUuid);
        removeEntities(store, flight);
        if (flight.pilotRef != null && flight.pilotRef.isValid()) {
            PlayerRef player = store.getComponent(flight.pilotRef, PlayerRef.getComponentType());
            if (player != null) {
                setPilotFlying(store, flight.pilotRef, player, false);
            }
        }
        BalloonRecall.onLeftFlightEnd(flight);
        if (flight.transit != null) {
            TransitNetwork.Station station = TransitNetwork.get().byNameWithQuay(flight.world.getName(), flight.transit.from);
            if (station != null) {
                StationQueue.onDocked(flight.world, station, origin);
            }
        }
    }

    // ------------------------------------------------------------------ transit balloons (public transport between stations)

    /** True while the flight is registered (not ended). */
    boolean active(BalloonFlight flight) {
        return flights.get(flight.pilotUuid) == flight;
    }

    /** Result of startTransit: the flight, or the error. */
    private record TransitStart(BalloonFlight flight, Message error) {
    }

    /**
     * Approach of a transit balloon: a pilotless flight (driven) of the public balloon type appears TransitConstants.SPAWN_HEIGHT_ABOVE_PLATFORM
     * blocks above the station dock, flame lit, and descends onto the pad (tickDriven, ordinary descent); on contact finishFlight places it
     * in blocks and calls StationQueue.onDocked. No block removed, no fuel. Returns null if all is well. On the world thread.
     */
    Message launchTransitApproach(Store<EntityStore> store, World world, TransitNetwork.Station station) {
        StructureShape s = Deployables.BALLOON_PUBLIC.shapeOrNull();
        if (s == null) {
            return Texts.t("error.prefabUnreadable").param("error", Deployables.BALLOON_PUBLIC.prefabPath);
        }
        Vector3i origin = StationQueue.dockOrigin(station).add(0, TransitConstants.SPAWN_HEIGHT_ABOVE_PLATFORM, 0);
        if (station.quay != null) {
            PadClearing.clear(world, station.quay, s, station.quayRotation, StationQueue.dockOrigin(station),
                    TransitConstants.SPAWN_HEIGHT_ABOVE_PLATFORM);
        }
        TransitFlight tf = new TransitFlight(station.name, TransitNetwork.get().queueHead(station), TransitFlight.Phase.APPROACH,
                System.currentTimeMillis());
        TransitStart start = startTransit(store, world, s, origin, station.quayRotation, tf, List.of(), false);
        if (start.error() == null) {
            StationQueue.onApproach(station, start.flight());
        }
        return start.error();
    }

    /**
     * Departure of the balloon resting at the station dock: like launch (blocks removed, registry entry removed, entity created), without
     * any fuel check. The players in the gondola (closest to the pivot first, TransitConstants.PASSENGERS at most, the others are told to wait)
     * are seated by assignSeats and boarded. With no destination or no passenger the balloon only climbs and vanishes (VANISH); otherwise it
     * climbs (CLIMB). Boosted flame from the start. Returns null if all is well, an error message otherwise (nothing changed).
     * On the world thread.
     */
    Message launchTransitDeparture(Store<EntityStore> store, World world, TransitNetwork.Station station, String destination) {
        StructureShape s = Deployables.BALLOON_PUBLIC.shapeOrNull();
        if (s == null) {
            return Texts.t("error.prefabUnreadable").param("error", Deployables.BALLOON_PUBLIC.prefabPath);
        }
        Vector3i dock = StationQueue.dockOrigin(station);
        if (BalloonRegistry.get(world, dock, station.quayRotation, Deployables.BALLOON_PUBLIC.id) == null) {
            return Texts.t("transit.error.notDocked");
        }
        List<Occupant> inside = nacelleOccupants(world, store, Deployables.BALLOON_PUBLIC, dock, station.quayRotation);
        List<Occupant> board = destination == null ? List.of()
                : inside.size() > TransitConstants.PASSENGERS ? inside.subList(0, TransitConstants.PASSENGERS) : inside;
        long now = System.currentTimeMillis();
        TransitFlight tf = new TransitFlight(station.name, destination,
                board.isEmpty() ? TransitFlight.Phase.VANISH : TransitFlight.Phase.CLIMB, now);
        tf.cruiseY = TransitAutopilot.cruiseY(world, station, destination);
        if (destination != null) {
            // Read before the destination leaves the queue (the caller removes it once this returns).
            List<Vector3i> via = TransitNetwork.get().viaOf(station, destination);
            if (via != null) {
                tf.follow(via);
                TransitNetwork.Station first = tf.currentVia(world.getName());
                if (first != null) {
                    tf.cruiseY = TransitAutopilot.raisedCruise(tf.cruiseY,
                            TransitAutopilot.cruiseY(dock.y, StationQueue.dockOrigin(first).y));
                }
            }
        }
        tf.vanishY = dock.y + TransitConstants.DESPAWN_HEIGHT_ABOVE_DROP;
        TransitStart start = startTransit(store, world, s, dock, station.quayRotation, tf, new ArrayList<>(board), true);
        if (start.error() != null) {
            return start.error();
        }
        BalloonFlight flight = start.flight();
        flight.boost = true;
        setBalloonBoost(store, flight, true);
        // Players left in the gondola (excess, or no destination) are put on top of the pad before they could fall.
        int k = 0;
        for (Occupant extra : inside.subList(board.size(), inside.size())) {
            if (destination != null) {
                extra.player().sendMessage(Texts.t("transit.quay.full"));
            }
            try {
                Vector3i cell = StationGeometry.padCell(station, k);
                Vector3d spot = new Vector3d(cell.x + 0.5, cell.y + 1.05, cell.z + 0.5);
                TransformComponent et = store.getComponent(extra.ref(), TransformComponent.getComponentType());
                Rotation3f look = et != null ? new Rotation3f(et.getRotation()) : new Rotation3f();
                store.putComponent(extra.ref(), Teleport.getComponentType(), Teleport.createForPlayer(spot, look));
                k++;
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Player left on the platform not moved");
                Telemetry.error("transit", e, null, null);
            }
        }
        StationQueue.onDeparting(station, flight);
        if (!flight.passengers.isEmpty()) {
            Telemetry.count("transit.trip");
        }
        return null;
    }

    /**
     * Common part of the transit launches: pilotless driven flight of the public balloon at this origin. fromBlocks (departure): seats are
     * assigned, the registry entry and the blocks are removed first and put back if the entity cannot be created. Not fromBlocks (approach):
     * only the entity is created. No burner contents, no chests, no resume file (BalloonResume.write skips transit flights).
     */
    private TransitStart startTransit(Store<EntityStore> store, World world, StructureShape s, Vector3i origin, Rotation rotation,
                                      TransitFlight tf, List<Occupant> people, boolean fromBlocks) {
        Deployables.Kind kind = Deployables.BALLOON_PUBLIC;
        UUID flightId = UUID.randomUUID();
        BalloonFlight flight = new BalloonFlight(flightId, null, world, rotation, kind);
        flight.driven = true;
        flight.descentSpeed = defaultDescentSpeed(world, store);
        flight.cruiseSpeed = defaultHorizontalSpeed(world, store);
        List<BalloonFlight.Passenger> seated = fromBlocks
                ? assignSeats(store, kind, s, origin, rotation, people, false, null) : List.of();
        TransitNetwork.Station destination = tf.to == null ? null : TransitNetwork.get().byNameWithQuay(world.getName(), tf.to);
        Vector3d centre = prefabPoint(new Vector3d(origin.x + 0.5, origin.y, origin.z + 0.5), rotation, new Vector3f(pivot(kind)));
        for (BalloonFlight.Passenger p : seated) {
            PassengerCamera.keepSeatedLook(store, p); // seated on a stool: his look is kept
            MountUtil.unseat(store, p.ref);
            p.mode = BalloonFlight.PassengerMode.CAMERA; // transit flights always use the seat camera, whatever the global mode
            if (destination != null && !p.camYawSet) {
                // The view looks where the balloon goes, a little toward the outside of the seat.
                Vector3d seat = prefabPoint(new Vector3d(origin.x + 0.5, origin.y, origin.z + 0.5), rotation, p.seatLocal);
                Vector3d target = StationGeometry.position(destination);
                p.camYaw = PassengerCamera.towardYaw(target.x - origin.x, target.z - origin.z,
                        seat.x - centre.x, seat.z - centre.z);
                p.camYawSet = true;
            }
        }
        String modelId = modelFor(kind);
        flight.modelId = modelId;
        if (fromBlocks) {
            BalloonRegistry.remove(world, origin, rotation, kind.id);
            RestingBlocks.clear(world, s, origin, rotation);
            removeBlocks(world, s, origin, rotation);
        }
        flight.entityPos.set(origin.x + 0.5, origin.y, origin.z + 0.5);
        Ref<EntityStore> balloon = spawnModelEntity(store, displayPosition(kind, flight.entityPos, rotation), rotation, modelId);
        if (balloon == null) {
            if (fromBlocks) {
                pastePrefab(kind, world, store, origin, rotation, Ownership.NONE); // transit: no ownership
                try {
                    setBurnerLit(world, s.burner().rotated(rotation).add(origin), true);
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Transport balloon flame not relit");
                    Telemetry.error("transit", e, null, null);
                }
            }
            return new TransitStart(null, Texts.t("error.modelMissing").param("model", modelId));
        }
        flight.balloonRef = balloon;
        UUIDComponent balloonId = store.getComponent(balloon, UUIDComponent.getComponentType());
        flight.balloonUuid = balloonId != null ? balloonId.getUuid() : null;
        flight.parts = VehicleParts.spawn(store, partsMode, modelId, balloon, flight.balloonUuid, null, null);
        flight.lastCheckedOrigin.set(origin);
        flight.takeoffMs = System.currentTimeMillis();
        flight.lastBurnMs = flight.takeoffMs;
        flight.lastDescentMs = flight.takeoffMs;
        flight.transit = tf;
        boardPassengers(store, flight, seated);
        BalloonLights.spawnAll(store, flight, s);
        BalloonLights.spawnBurner(store, flight, s);
        flights.put(flightId, flight);
        // Passengers aboard: resume file with the destination (a crash or a stop sets them down at the arrival station).
        flight.lastResumeMs = flight.takeoffMs;
        BalloonResume.write(flight, flight.currentOrigin(), true);
        return new TransitStart(flight, null);
    }

    /**
     * Ends a transit flight without placing any block: passengers still aboard (connected players) are put on the ground below their seat (camera reset, flight settings restored, real teleport), lights,
     * flame particles, sound, entity, parts and view are removed. Ends the flight whatever its phase (disappearance, rescue, shutdown, station
     * removal). Call on the world thread.
     */
    void endTransit(Store<EntityStore> store, BalloonFlight flight) {
        if (!flights.remove(flight.pilotUuid, flight)) {
            return;
        }
        hideFuel(flight);
        flight.stopping = true;
        BalloonRecall.onFlightEnded(flight); // a recall flight ended here frees its quay
        if (flight.transit != null && flight.transit.to != null) {
            // The arrival quay (ARRIVING or waiting order) is freed whatever the way the flight ended.
            TransitNetwork.Station dest = TransitNetwork.get().byNameWithQuay(flight.world.getName(), flight.transit.to);
            if (dest != null) {
                StationQueue.endArrival(dest, flight.pilotUuid);
            }
        }
        try {
            BalloonLights.removeAll(store, flight);
            BalloonLights.removeChain(store, flight);
            setBurnerRoar(store, flight, false);
            releaseTransitPassengers(store, flight, null);
            StructureShape.Cell a = flight.kind.shape().anchor();
            Vector3d p = prefabPoint(flight.entityPos, flight.rotation, new Vector3f(a.x(), a.y() + 1, a.z()));
            cancelFlame(flight.world, p, 3, flight.kind.balloon.flameSystem);
            cancelFlame(flight.world, p, BOOST_FLAME_CANCEL_RADIUS, flight.kind.balloon.boostSystem);
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("End of transport flight: cleanup incomplete");
            Telemetry.error("transit", e, Telemetry.kindId(flight.kind), tphase(flight));
        }
        BalloonResume.delete(flight.pilotUuid);
        removeEntities(store, flight);
    }

    /**
     * Releases every passenger of a transit flight: dismounted, seated pose and flight settings undone, then teleported to points.get(i) (in
     * the order of the passenger list, the last point is reused if there are fewer points) or, with points null, put on the ground below their
     * seat (like a disconnect). Never throws.
     */
    void releaseTransitPassengers(Store<EntityStore> store, BalloonFlight flight, List<Vector3d> points) {
        int i = 0;
        for (BalloonFlight.Passenger p : new ArrayList<>(flight.passengers)) {
            FuelHud.hide(p.uuid); // never throws
            try {
                if (!p.ref.isValid()) {
                    flight.passengers.remove(p);
                    continue;
                }
                if (points == null || points.isEmpty()) {
                    // Connected players (this path is not a disconnect): camera reset, settings restored, put on the ground with a real
                    // teleport. The stranded entry of dropPassenger is for players who leave only.
                    flight.passengers.remove(p);
                    clearPose(store, p);
                    setPassengerHover(store, p, false);
                    putOnGround(store, flight.world, p.ref, prefabPoint(flight.entityPos, flight.rotation, p.seatLocal));
                } else {
                    flight.passengers.remove(p);
                    final Vector3d dest = points.get(Math.min(i, points.size() - 1));
                    MountUtil.unseat(store, p.ref);
                    clearPose(store, p);
                    setPassengerHover(store, p, false);
                    TransformComponent pt = store.getComponent(p.ref, TransformComponent.getComponentType());
                    Rotation3f look = pt != null ? new Rotation3f(pt.getRotation()) : new Rotation3f();
                    if (pt != null) {
                        pt.setPosition(dest); // also now: a deferred teleport can be lost at a server shutdown
                    }
                    if (p.mode == BalloonFlight.PassengerMode.FOLLOW) {
                        store.putComponent(p.ref, Teleport.getComponentType(), Teleport.createForPlayer(dest, look));
                    } else {
                        // CAMERA / MOUNT: the camera is reset and the mount removed above, the teleport goes out on the next tick
                        // (a Teleport on a mounted entity removes the mount and can be lost).
                        flight.world.execute(() -> {
                            if (p.ref.isValid()) {
                                store.putComponent(p.ref, Teleport.getComponentType(), Teleport.createForPlayer(dest, look));
                            }
                        });
                    }
                    i++;
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Passenger %s not released cleanly", p.name);
                Telemetry.error("balloon.passenger", e, Telemetry.kindId(flight.kind), tphase(flight));
            }
        }
    }

    /**
     * Transit balloon with no station left: every passenger is dismounted, the seated pose and flight settings are undone and the player is
     * teleported to the ground under the balloon (putOnGround). Never throws.
     */
    void groundTransitPassengers(Store<EntityStore> store, BalloonFlight flight) {
        for (BalloonFlight.Passenger p : new ArrayList<>(flight.passengers)) {
            FuelHud.hide(p.uuid); // never throws
            try {
                flight.passengers.remove(p);
                if (!p.ref.isValid()) {
                    continue;
                }
                clearPose(store, p);
                setPassengerHover(store, p, false);
                putOnGround(store, flight.world, p.ref, prefabPoint(flight.entityPos, flight.rotation, p.seatLocal));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Passenger %s not put on the ground", p.name);
                Telemetry.error("balloon.passenger", e, Telemetry.kindId(flight.kind), tphase(flight));
            }
        }
    }

    /**
     * A station was removed from the network: every transit flight heading to it takes TransitAutopilot.rerouteTarget (the departure
     * station if it still exists, else the nearest, else the ground). Flights already holding or descending at the removed station climb back
     * to the cruise height first. On the world thread; the removed station is already out of the network.
     */
    void rerouteTransitTo(World world, TransitNetwork.Station removed) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        long now = System.currentTimeMillis();
        for (BalloonFlight f : new ArrayList<>(flights.values())) {
            TransitFlight t = f.transit;
            if (f.world != world || t == null || f.stopping || !removed.name.equals(t.to)) {
                continue;
            }
            List<TransitNetwork.Station> remaining = new ArrayList<>(TransitNetwork.get().stations(world.getName(), Deployables.STATION_KIND));
            remaining.remove(removed);
            TransitNetwork.Station target = TransitAutopilot.rerouteTarget(remaining, t.from, f.entityPos);
            t.claimed = false;
            t.comingFrom = null;
            t.viaIndex = t.via.size(); // the stations still to fly over are abandoned
            t.followsRoute = false;
            if (target == null) {
                t.to = null;
                t.groundLanding = true;
                t.setPhase(TransitFlight.Phase.DESCEND, now);
                continue;
            }
            t.to = target.name;
            t.cruiseY = Math.max(t.cruiseY, TransitAutopilot.cruiseY(StationQueue.dockOrigin(removed).y,
                    StationQueue.dockOrigin(target).y));
            switch (t.phase) {
                case HOLD, DESCEND, DROP -> t.setPhase(TransitFlight.Phase.CLIMB, now);
                default -> {
                }
            }
            for (BalloonFlight.Passenger p : f.passengers) {
                PlayerRef pr = p.ref.isValid() ? store.getComponent(p.ref, PlayerRef.getComponentType()) : null;
                if (pr != null) {
                    pr.sendMessage(Texts.t("transit.rerouted").param("name", target.name));
                }
            }
        }
    }

    // ------------------------------------------------------------------ flight (called every tick)

    void tick(Store<EntityStore> store, World world) {
        BalloonRecall.tickParked(store, world, System.currentTimeMillis()); // balloons waiting on a quay
        if (!pendingRestores.isEmpty()) {
            retryRestores(store, world);
        }
        if (!pendingCargos.isEmpty()) {
            retryCargos(store, world);
        }
        if (flights.isEmpty()) {
            return;
        }
        // a dead pilot or passenger is removed from the flight (safety net of BalloonDeathSystem).
        checkDeaths(store, world);
        for (BalloonFlight flight : flights.values()) {
            if (flight.world != world) {
                continue;
            }
            StructureShape s;
            try {
                s = flight.groundCage > 0 ? TransportCage.noCageShape(flight.kind.shape()) : flight.kind.shape();
            } catch (IOException e) {
                continue;
            }
            if (flight.serverDriven()) {
                // Automatic descent, the entity is moved by the server.
                if (flight.balloonRef == null || !flight.balloonRef.isValid()
                        || (!flight.pilotless() && !flight.pilotRef.isValid())) {
                    landNow(flight);
                } else if (!flight.stopping) {
                    long nowMs = System.currentTimeMillis();
                    if (flight.dry && flight.voyage == null && flight.transit == null) {
                        showDryFuel(store, flight);
                    }
                    tickDriven(store, world, s, flight, nowMs);
                    updatePassengers(store, world, flight, nowMs);
                    recordSky(flight, nowMs);
                }
                continue;
            }
            if (!flight.pilotRef.isValid() || flight.balloonRef == null || !flight.balloonRef.isValid()) {
                // Pilot gone (other world, disconnect the event did not handle) or entity lost:
                // the balloon is placed where it is. The tick already runs on the world thread.
                landNow(flight);
                continue;
            }
            TransformComponent pilotTransform = store.getComponent(flight.pilotRef, TransformComponent.getComponentType());
            TransformComponent balloonTransform = store.getComponent(flight.balloonRef, TransformComponent.getComponentType());
            if (pilotTransform == null || balloonTransform == null) {
                continue;
            }
            long now = System.currentTimeMillis();
            updateFuel(store, world, flight, now);
            if (now - flight.lastResumeMs >= RESUME_WRITE_INTERVAL_MS) {
                flight.lastResumeMs = now;
                BalloonResume.write(flight, flight.currentOrigin(), false);
            }
            updatePassengers(store, world, flight, now);
            recordSky(flight, now);
            if (!flight.dry && !flight.stopping) {
                updateBoost(store, world, flight, pilotTransform.getPosition().y, now);
            }
            // The fly mode stays forced for the whole flight: only the chain (helper entity) or the land command ends it.
            if (now < flight.teleportUntilMs) {
                continue;
            }
            Vector3d pilotPos = pilotTransform.getPosition();
            Vector3d desired = new Vector3d(pilotPos).sub(flight.pilotOffset);
            Vector3i origin = flight.originCell(desired);

            if (!origin.equals(flight.lastCheckedOrigin)) {
                String hit = collision(world, s, origin, flight.rotation);
                if (hit != null) {
                    // Collision: the pilot is brought back to their last valid position.
                    flight.teleportUntilMs = now + COLLISION_PAUSE_MS;
                    // the height limit is not visible, so the pilot is told (at most every 3 s).
                    if (hit.contains(HEIGHT_HIT) && now - flight.lastHeightMsgMs >= HEIGHT_MSG_INTERVAL_MS) {
                        flight.lastHeightMsgMs = now;
                        PlayerRef pilotPlayer = store.getComponent(flight.pilotRef, PlayerRef.getComponentType());
                        if (pilotPlayer != null) {
                            pilotPlayer.sendMessage(Texts.t("heightLimit.reached"));
                        }
                    }
                    Vector3d back = new Vector3d(flight.lastValidPilotPos);
                    Rotation3f look = new Rotation3f(pilotTransform.getRotation());
                    Ref<EntityStore> pilotRef = flight.pilotRef;
                    world.execute(() -> {
                        if (pilotRef.isValid()) {
                            store.putComponent(pilotRef, Teleport.getComponentType(), Teleport.createForPlayer(back, look));
                        }
                    });
                    continue;
                }
                flight.lastCheckedOrigin.set(origin);
            }
            flight.lastValidPilotPos.set(pilotPos);
            flight.entityPos.set(desired);
            balloonTransform.setPosition(displayPosition(flight.kind, desired, flight.rotation));
            VehicleView.sync(store, flight.balloonRef, flight.observerRef);
            VehicleParts.sync(store, flight.parts, flight.balloonRef, flight.observerRef);
            PilotMannequin.sync(store, flight.pilotMan, flight.observerRef, flight.pilotRef, System.currentTimeMillis());
            faceCrew(store, flight);
            AirshipCrew.syncMannequin(store, flight.crewMan, System.currentTimeMillis());
            BalloonLights.follow(store, flight);
            CageAnimals.follow(store, flight);
        }
    }

    /**
     * The player used the chain in flight (helper entity, HotairBalloon_Land): if they pilot a balloon, it is placed back as blocks
     * in place, on the ground or in the air (same rules as /orbishorizon balloon land). Anybody else (passenger, other player) is
     * ignored. If it cannot be placed here, the flight simply continues. Call on the world thread.
     */
    void chainLand(Store<EntityStore> store, PlayerRef player) {
        BalloonFlight flight = flights.get(player.getUuid());
        if (flight == null || flight.stopping) {
            return;
        }
        Message error = land(store, player, true);
        player.sendMessage(error == null ? Texts.t("stopped") : Texts.t("landFailedContinue").param("error", error));
    }

    /** True if a solid block occupies a cell of the balloon placed at this origin. */
    /** Burner flame particles (On state of Hotair_Balloon_Burner.json, like the game's brazier). */
    private static final String BURNER_FLAME = "Campfire_New_Cartoon";

    /**
     * Removing the block is not enough: the flame (of the brazier, then of the burner) stayed displayed in the sky (with and without the no-particles option). So clients are asked
     * to stop the flame particle systems in the burner's cell and above it, with the
     * CancelParticleSystems packet used by the CancelParticles effect of the game's trigger volumes.
     */
    static void cancelBlockFlame(World world, Vector3i p) {
        CancelParticleSystems packet = new CancelParticleSystems(
                new Position(p.x - 0.5, p.y - 0.5, p.z - 0.5), new Position(p.x + 1.5, p.y + 2.5, p.z + 1.5),
                new String[]{BURNER_FLAME}, true);
        for (PlayerRef player : world.getPlayerRefs()) {
            player.getPacketHandler().writeNoCache(packet);
        }
    }

    /** marker of the collision description when the contact is the height limit (not a block). */
    /**
     * Highest block row of a world (the game's ChunkUtil.HEIGHT is deprecated because of cubic sections, but a normal world keeps
     * rows 0 to 319; only the test generator CubicTestWorldGenProvider makes cubic worlds, see ChunkStore.supportsCubicSections).
     */
    static final int WORLD_MAX_Y = 319;
    static final String HEIGHT_HIT = "build height limit";
    /** minimum delay between two "height limit reached" messages to the pilot. */
    static final long HEIGHT_MSG_INTERVAL_MS = 3000;

    /** Describes the first solid or liquid block touched by the balloon, or null if there is none. */
    private static String collision(World world, StructureShape s, Vector3i origin, Rotation rotation) {
        return collision(world, s, origin, rotation, false);
    }

    /** Same; ignoreHeight (transit flights): a cell above the construction limit counts as free, below the world it still blocks. */
    static String collision(World world, StructureShape s, Vector3i origin, Rotation rotation, boolean ignoreHeight) {
        return collision0(world, s, origin, rotation, ignoreHeight);
    }

    private static String collision0(World world, StructureShape s, Vector3i origin, Rotation rotation, boolean ignoreHeight) {
        SectionReader reader = new SectionReader(world.getChunkStore());
        for (StructureShape.Cell c : s.flightCells()) {
            Vector3i p = c.rotated(rotation).add(origin);
            if (ignoreHeight && p.y > WORLD_MAX_Y) {
                continue;
            }
            if (outOfHeight(p.y)) {
                return c.baseName() + " of the balloon exceeds the " + HEIGHT_HIT + " at " + p.x + " " + p.y + " " + p.z;
            }
            BlockType bt = SectionBlocks.typeAt(reader, p.x, p.y, p.z);
            if (bt != null && bt.getMaterial() == BlockMaterial.Solid) {
                return c.baseName() + " of the balloon touches " + bt.getId() + " at " + p.x + " " + p.y + " " + p.z;
            }
            String liquid = liquidAt(reader, p.x, p.y, p.z);
            if (liquid != null) {
                return c.baseName() + " of the balloon touches liquid " + liquid + " at " + p.x + " " + p.y + " " + p.z;
            }
        }
        return null;
    }

    /**
     * Identifier of the liquid in this cell (water, lava, poison, slime, tar), or null if there is none. Fluids
     * are stored apart from blocks (fluid sections): the block read in water is an empty block.
     * SectionReader.getFluidId takes world coordinates and returns Fluid.EMPTY_ID (0) without fluid. Fire is
     * also a fluid in the game (Fire.json, FireFluidTicker) but not a liquid: it is ignored. A section that is
     * not in memory counts as without liquid, like SectionBlocks.typeAt which returns null.
     */
    /**
     * First cell of a structure (placed at origin with rotation) that holds a liquid, null if none: no crate may be deployed under
     * water. The unfolded ladder cells of a balloon are skipped (they stop at the surface).
     */
    static Vector3i underLiquid(World world, StructureShape s, Vector3i origin, Rotation rotation) {
        SectionReader reader = new SectionReader(world.getChunkStore());
        java.util.Set<StructureShape.Cell> ladder = new HashSet<>(s.unfoldedLadder());
        for (StructureShape.Cell c : s.cells()) {
            if (ladder.contains(c)) {
                continue;
            }
            Vector3i p = c.rotated(rotation).add(origin);
            if (!outOfHeight(p.y) && liquidAt(reader, p.x, p.y, p.z) != null) {
                return p;
            }
        }
        return null;
    }

    static String liquidAt(SectionReader reader, int x, int y, int z) {
        try {
            int id = reader.getFluidId(x, y, z);
            if (id == Fluid.EMPTY_ID) {
                return null;
            }
            Fluid fluid = Fluid.getAssetMap().getAsset(id);
            String name = fluid != null ? fluid.getId() : "fluide " + id;
            return name.startsWith(FIRE_FLUID_PREFIX) ? null : name;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * true if the cell is outside the world's height range (ChunkUtil.MIN_Y = 0 to WORLD_MAX_Y = 319). Blocks
     * placed above the limit are lost, so a vehicle must never reach such a cell.
     */
    static boolean outOfHeight(int y) {
        return y < ChunkUtil.MIN_Y || y > WORLD_MAX_Y;
    }

    /** true if one cell of the structure (all cells, folded ladder included) is outside the height range at this origin. */
    static boolean exceedsHeight(StructureShape s, Vector3i origin, Rotation rotation) {
        for (StructureShape.Cell c : s.cells()) {
            if (outOfHeight(c.rotated(rotation).add(origin).y)) {
                return true;
            }
        }
        return false;
    }

    /**
     * vertical shift (in blocks, positive = up) that brings every cell of the structure back into the height range, 0 if it
     * already fits, Integer.MIN_VALUE if the structure is too tall for the world. Used by the resume after a stop.
     */
    static int heightShift(StructureShape s, Vector3i origin, Rotation rotation) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (StructureShape.Cell c : s.cells()) {
            int y = c.rotated(rotation).add(origin).y;
            min = Math.min(min, y);
            max = Math.max(max, y);
        }
        if (max - min > WORLD_MAX_Y - ChunkUtil.MIN_Y) {
            return Integer.MIN_VALUE;
        }
        if (max > WORLD_MAX_Y) {
            return WORLD_MAX_Y - max;
        }
        return min < ChunkUtil.MIN_Y ? ChunkUtil.MIN_Y - min : 0;
    }

    /** True if the cell stops the balloon: solid block, liquid, or outside the world's height range. */
    static boolean blocksBalloon(SectionReader reader, int x, int y, int z) {
        return blocksBalloon(reader, x, y, z, false);
    }

    /** Same; ignoreHeight (transit flights): a cell above the construction limit is free. */
    static boolean blocksBalloon(SectionReader reader, int x, int y, int z, boolean ignoreHeight) {
        if (ignoreHeight && y > WORLD_MAX_Y) {
            return false;
        }
        if (outOfHeight(y)) {
            return true;
        }
        BlockType bt = SectionBlocks.typeAt(reader, x, y, z);
        return (bt != null && bt.getMaterial() == BlockMaterial.Solid) || liquidAt(reader, x, y, z) != null;
    }

    static boolean collides(World world, StructureShape s, Vector3i origin, Rotation rotation) {
        return collides(world, s, origin, rotation, java.util.Set.of());
    }

    static boolean collides(World world, StructureShape s, Vector3i origin, Rotation rotation, java.util.Set<Vector3i> ignore) {
        // every cell, the folded ladder included, must stay inside the world's height range (blocks above are lost).
        if (exceedsHeight(s, origin, rotation)) {
            return true;
        }
        // folded ladder in flight, only the flight cells hit the scenery.
        SectionReader reader = new SectionReader(world.getChunkStore());
        for (StructureShape.Cell c : s.flightCells()) {
            Vector3i p = c.rotated(rotation).add(origin);
            if (ignore.contains(p)) {
                continue;
            }
            if (blocksBalloon(reader, p.x, p.y, p.z)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ game mode change

    /**
     * Re-applies the movement settings of a game mode to a player, like Player.setGameModeInternal (MovementManager.resetFly(mode)
     * then update(packetHandler)), after the mod's own resets (which restore the default speeds). Returns true if the mode lets
     * the player fly (fly mode not Disabled): creative, so no need to put them on the ground.
     */
    static boolean reapplyGameMode(Store<EntityStore> store, Ref<EntityStore> ref, GameMode mode) {
        try {
            if (ref == null || !ref.isValid()) {
                return false;
            }
            MovementManager mm = store.getComponent(ref, MovementManager.getComponentType());
            PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
            if (mm == null || pr == null) {
                return false;
            }
            mm.resetFly(mode);
            mm.update(pr.getPacketHandler());
            return mm.getSettings().fly != FlyMode.Disabled;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Game mode settings not reapplied");
            Telemetry.error("balloon.passenger", e, null, null);
            return false;
        }
    }

    /** True if the player is the pilot or a passenger of a balloon flight. */
    private boolean inFlight(Ref<EntityStore> ref) {
        for (BalloonFlight flight : flights.values()) {
            if (ref.equals(flight.pilotRef)) {
                return true;
            }
            for (BalloonFlight.Passenger p : flight.passengers) {
                if (ref.equals(p.ref)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Called by GameModeSystem while the event is being handled: the mode has NOT changed yet (setGameModeInternal runs right after
     * the systems). Processing goes through world.execute (queued, so after the change), and only if the mode really changed (another
     * system may have cancelled the event). A pilot or passenger leaves the vehicle.
     */
    void onGameModeChange(Store<EntityStore> store, Ref<EntityStore> ref, GameMode newMode) {
        if (flights.isEmpty() || !inFlight(ref)) {
            return;
        }
        World world = store.getExternalData().getWorld();
        world.execute(() -> {
            if (!ref.isValid()) {
                return;
            }
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null || player.getGameMode() != newMode) {
                return; // change cancelled: nothing to do
            }
            handleGameModeChange(store, world, ref, newMode);
        });
    }

    /**
     * The player left the vehicle because of a game mode change. Pilot: the balloon is placed in place (same path as the chain), else
     * it becomes a pilotless flight that comes down on its own (pilotDied without the death). During the automatic descent (seated pilot,
     * it is the pilotless descent directly. Passenger: released and removed from the flight. In both cases the player is put on
     * the ground under them if the new mode cannot fly, and the new mode's movement settings are re-applied so the mod's resets do not
     * overwrite them. On the world thread, no effect if repeated (the player is no longer in a flight).
     */
    private void handleGameModeChange(Store<EntityStore> store, World world, Ref<EntityStore> ref, GameMode mode) {
        for (BalloonFlight flight : new ArrayList<>(flights.values())) {
            if (flight.world != world) {
                continue;
            }
            if (ref.equals(flight.pilotRef)) {
                if (flight.stopping || flights.get(flight.pilotUuid) != flight) {
                    continue;
                }
                PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
                TransformComponent pt = store.getComponent(ref, TransformComponent.getComponentType());
                Vector3d pilotPos = pt != null ? new Vector3d(pt.getPosition()) : null;
                boolean landed = false;
                if (player != null && !flight.driven) {
                    landed = land(store, player, false) == null;
                }
                if (!landed) {
                    pilotDied(store, world, flight, false);
                }
                boolean canFly = reapplyGameMode(store, ref, mode);
                if (!landed && !canFly && pilotPos != null) {
                    putOnGround(store, world, ref, pilotPos);
                }
                if (player != null) {
                    player.sendMessage(Texts.t("gameMode.left"));
                }
                continue;
            }
            for (BalloonFlight.Passenger p : new ArrayList<>(flight.passengers)) {
                if (!ref.equals(p.ref)) {
                    continue;
                }
                Vector3d seat = prefabPoint(flight.entityPos, flight.rotation, p.seatLocal);
                releaseDeadPassenger(store, flight, p);
                captainLeft(store, flight, p.uuid, ref);
                boolean canFly = reapplyGameMode(store, ref, mode);
                if (!canFly) {
                    putOnGround(store, world, ref, seat);
                }
                PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
                if (pr != null) {
                    pr.sendMessage(Texts.t("gameMode.left"));
                }
            }
        }
    }

    // ------------------------------------------------------------------ death of the pilot or a passenger

    /**
     * The game removes neither the entity nor the reference of a player who dies: it adds DeathComponent to the same
     * entity (DeathComponent.tryAddComponent) and, on respawn, adds a Teleport to the spawn
     * point (RespawnController, HomeOrSpawnPoint or WorldSpawnPoint) then removes DeathComponent. A dead
     * player therefore keeps a valid reference throughout the death.
     */
    static boolean isDead(Store<EntityStore> store, Ref<EntityStore> ref) {
        return ref != null && ref.isValid() && store.getComponent(ref, DeathComponent.getComponentType()) != null;
    }

    /**
     * Called by BalloonDeathSystem as soon as the death component is added to a player, so well before
     * respawn. Processing goes through the world thread (outside the system) because it changes components.
     */
    void onPlayerDeath(Store<EntityStore> store, Ref<EntityStore> ref) {
        AirshipManager.get().onPlayerDeath(store, ref);
        if (flights.isEmpty()) {
            return;
        }
        World world = store.getExternalData().getWorld();
        world.execute(() -> handleDeath(store, world, ref));
    }

    /** Safety net called by tick(): a dead player of a flight that the event has not yet handled. */
    private void checkDeaths(Store<EntityStore> store, World world) {
        List<Ref<EntityStore>> dead = new ArrayList<>();
        for (BalloonFlight flight : flights.values()) {
            if (flight.world != world) {
                continue;
            }
            if (isDead(store, flight.pilotRef)) {
                dead.add(flight.pilotRef);
            }
            for (BalloonFlight.Passenger p : flight.passengers) {
                if (isDead(store, p.ref)) {
                    dead.add(p.ref);
                }
            }
        }
        for (Ref<EntityStore> ref : dead) {
            world.execute(() -> handleDeath(store, world, ref));
        }
    }

    /** Removes the dead player from the flight where they are pilot (or seated pilot) or passenger. On the world thread, no effect if repeated. */
    private void handleDeath(Store<EntityStore> store, World world, Ref<EntityStore> ref) {
        for (BalloonFlight flight : new ArrayList<>(flights.values())) {
            if (flight.world != world) {
                continue;
            }
            if (ref.equals(flight.pilotRef)) {
                pilotDied(store, world, flight);
                continue;
            }
            for (BalloonFlight.Passenger p : flight.passengers) {
                if (ref.equals(p.ref)) {
                    passengerDied(store, flight, p);
                }
            }
        }
    }

    /**
     * The pilot died in flight: they are no longer tied to the balloon, which descends on its own. Pilot in free flight or
     * seated pilot of the automatic descent, same handling: removed from the passenger list (no
     * teleport, respawn sends them to the spawn point), entity detached from them, movement
     * settings back to normal (no more forced flight or zero speeds), then the flight becomes a flight without a
     * pilot: flame off (model without flame and burner light cut), automatic descent
     * at the pilot's remembered speed, placed as blocks on contact (finishFlight). The contents of the
     * burner and chests stay in the flight. Passengers stay seated and are placed on landing.
     * The flight changes identifier (random, like a flight without a pilot): the respawned player can pilot another
     * balloon, and the resume file follows the flight under the new identifier.
     */
    private void pilotDied(Store<EntityStore> store, World world, BalloonFlight flight) {
        pilotDied(store, world, flight, true);
    }

    /** Same: dead false when the pilot leaves because of a game mode change (other message, same handling). */
    private void pilotDied(Store<EntityStore> store, World world, BalloonFlight flight, boolean dead) {
        Ref<EntityStore> ref = flight.pilotRef;
        if (ref == null || flights.get(flight.pilotUuid) != flight) {
            return;
        }
        PlayerRef player = ref.isValid() ? store.getComponent(ref, PlayerRef.getComponentType()) : null;
        String name = player != null ? player.getUsername() : String.valueOf(flight.pilotUuid);
        if (dead && !flight.driven && ref.isValid()) {
            // Take-over landing: a free-flying pilot died, the balloon lands in place with its own orientation and the
            // passengers are freed (and unprotected by clearPose) so one of them can fly it again. Fallback below.
            TransformComponent pilotPos = store.getComponent(ref, TransformComponent.getComponentType());
            if (pilotPos != null) {
                flight.takeOver = true;
                Message error = null;
                try {
                    error = landWith(store, flight, pilotPos, flight.rotation, false);
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Landing in place after death of pilot %s failed", name);
                    Telemetry.error("balloon.land", e, Telemetry.kindId(flight.kind), tphase(flight));
                    error = Texts.t("error.noRoom");
                }
                if (error == null) {
                    // finishFlight removed the entities and restored the pilot's movement settings; make sure of it.
                    if (player != null) {
                        try {
                            setPilotFlying(store, ref, player, false);
                        } catch (RuntimeException e) {
                            LOGGER.at(Level.WARNING).withCause(e).log("Movement settings of %s not restored", name);
                            Telemetry.error("balloon.land", e, Telemetry.kindId(flight.kind), tphase(flight));
                        }
                    }
                    return;
                }
                flight.takeOver = false;
            }
        }
        for (BalloonFlight.Passenger p : flight.passengers) {
            if (ref.equals(p.ref)) {
                releaseDeadPassenger(store, flight, p);
            }
        }
        if (flight.attached && flight.balloonRef != null && flight.balloonRef.isValid()) {
            store.tryRemoveComponent(flight.balloonRef, MountedComponent.getComponentType());
        }
        flight.attached = false;
        collapseView(store, flight);
        if (player != null) {
            try {
                setPilotFlying(store, ref, player, false);
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Movement settings of %s not restored", name);
                Telemetry.error("balloon.land", e, Telemetry.kindId(flight.kind), tphase(flight));
            }
        }
        boolean wasFree = !flight.driven;
        if (wasFree) {
            // The pilot is no longer there: nothing of theirs is stopping the flight any more.
            flight.stopping = false;
        }
        long now = System.currentTimeMillis();
        if (flight.descentSpeed <= 0) {
            flight.descentSpeed = defaultDescentSpeed(world, store);
        }
        flight.lastDescentMs = now;
        flight.dry = true;
        flight.driven = true;
        // New identifier: the resume file is written under the new name before the old one is erased (a
        // resume that saw both empties the containers already present, recoverOne, so nothing is duplicated).
        UUID oldId = flight.pilotUuid;
        flights.remove(oldId);
        flight.pilotUuid = UUID.randomUUID();
        flight.pilotRef = null;
        flights.put(flight.pilotUuid, flight);
        flight.lastResumeMs = now;
        BalloonResume.write(flight, flight.currentOrigin(), true);
        BalloonResume.delete(oldId);
        setBalloonFlame(store, flight, false);
        for (BalloonFlight.Passenger p : flight.passengers) {
            if (!p.ref.isValid()) {
                continue;
            }
            PlayerRef pr = store.getComponent(p.ref, PlayerRef.getComponentType());
            if (pr != null) {
                pr.sendMessage(Texts.t(dead ? "pilotDied" : "pilotLeft"));
            }
        }
    }

    /** A passenger died: dismounted and forgotten by the flight, the flight continues. They respawn normally. */
    private void passengerDied(Store<EntityStore> store, BalloonFlight flight, BalloonFlight.Passenger p) {
        if (!flight.passengers.contains(p)) {
            return;
        }
        releaseDeadPassenger(store, flight, p);
        captainLeft(store, flight, p.uuid, p.ref);
    }

    /**
     * Glider jump: the passenger leaves the vehicle at a point below it and falls from there. The vehicle keeps flying.
     * Returns false (nothing changed) if the player is not a passenger of this flight. Never throws.
     */
    GliderJump.Result ejectPassenger(Store<EntityStore> store, BalloonFlight flight, UUID uuid) {
        try {
            BalloonFlight.Passenger p = null;
            for (BalloonFlight.Passenger q : flight.passengers) {
                if (q.uuid.equals(uuid)) {
                    p = q;
                    break;
                }
            }
            if (p == null || !p.ref.isValid()) {
                return GliderJump.Result.FAILED;
            }
            StructureShape shape = flight.groundCage > 0 ? TransportCage.noCageShape(flight.kind.shape()) : flight.kind.shape();
            final Vector3d dest = prefabPoint(flight.entityPos, flight.rotation,
                    GliderJump.exitLocal(p.seatLocal, GliderJump.lowestFlightY(shape)));
            if (GliderJump.exitBlocked(flight.world, dest)) {
                return GliderJump.Result.TOO_LOW;
            }
            final Ref<EntityStore> ref = p.ref;
            TransformComponent pt = store.getComponent(ref, TransformComponent.getComponentType());
            Rotation3f look = pt != null ? new Rotation3f(pt.getRotation()) : new Rotation3f();
            if (ref.equals(flight.pilotRef)) {
                // The seated pilot of a dry descent: same path as a pilot who left, the flight becomes pilotless with a new id.
                pilotDied(store, flight.world, flight, false);
            } else {
                releaseDeadPassenger(store, flight, p);
                captainLeft(store, flight, p.uuid, ref);
            }
            if (pt != null) {
                pt.setPosition(dest);
            }
            // The mount and camera are removed above: the teleport goes out on the next tick (it could be lost on a mounted entity).
            flight.world.execute(() -> {
                if (ref.isValid()) {
                    store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(dest, look));
                }
            });
            return GliderJump.Result.DONE;
        } catch (RuntimeException | java.io.IOException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Glider jump: passenger ejection failed");
            Telemetry.error("balloon.passenger", e, Telemetry.kindId(flight.kind), tphase(flight));
            return GliderJump.Result.FAILED;
        }
    }

    /** Dismounts a dead player without teleporting them: mount removed, seated pose undone, flight settings restored. Never throws. */
    private void releaseDeadPassenger(Store<EntityStore> store, BalloonFlight flight, BalloonFlight.Passenger p) {
        flight.passengers.remove(p);
        if (flight.transit != null) {
            FuelHud.hide(p.uuid);
        }
        if (!p.ref.isValid()) {
            return;
        }
        try {
            MountUtil.unseat(store, p.ref);
            clearPose(store, p);
            setPassengerHover(store, p, false);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Dead player %s not dismounted cleanly", p.name);
            Telemetry.error("balloon.passenger", e, Telemetry.kindId(flight.kind), tphase(flight));
        }
    }

    // ------------------------------------------------------------------ removal by an administrator

    /** Search radius of /orbishorizon balloon despawn around the administrator, in blocks. */
    private static final double DESPAWN_RADIUS = 48;
    /* Crate item given back to the administrator: that of the removed balloon's type (Deployables.BalloonSpec.crateItemId). */

    /** Result of /orbishorizon balloon despawn: success or not, and the message to display. */
    record DespawnResult(boolean ok, Message message) {
    }

    private static boolean hasPassenger(BalloonFlight f, UUID uuid) {
        for (BalloonFlight.Passenger p : f.passengers) {
            if (p.uuid.equals(uuid)) {
                return true;
            }
        }
        return false;
    }

    /**
     * removes the balloon closest to the administrator (within DESPAWN_RADIUS blocks), placed or in flight.
     * The burner and chest items are dropped on the ground, the blocks (or the flying entity and its lights) are
     * removed without dropping blocks, the balloon leaves the registry and the resume file, and the
     * administrator receives a deployment crate. To be called on the world thread, after the permission check
     * done by the command. The administrator's own flight (pilot or passenger) takes priority over the others.
     */
    DespawnResult despawn(Store<EntityStore> store, Ref<EntityStore> adminRef, PlayerRef admin, World world) {
        Message unreadable = checkPrefabsReadable();
        if (unreadable != null) {
            return new DespawnResult(false, unreadable);
        }
        TransformComponent at = store.getComponent(adminRef, TransformComponent.getComponentType());
        if (at == null) {
            return new DespawnResult(false, Texts.t("error.noPosition"));
        }
        Vector3d here = new Vector3d(at.getPosition());

        // Balloon in flight: their own (pilot or passenger) first, otherwise the closest.
        BalloonFlight flight = null;
        double flightDist = Double.MAX_VALUE;
        for (BalloonFlight f : flights.values()) {
            if (f.world != world || f.transit != null) { // transit balloons belong to the station network
                continue;
            }
            boolean mine = admin.getUuid().equals(f.pilotUuid) || hasPassenger(f, admin.getUuid());
            double d = mine ? 0 : prefabPoint(f.entityPos, f.rotation, pivot(f.kind)).distance(here);
            if (d <= DESPAWN_RADIUS && d < flightDist) {
                flight = f;
                flightDist = d;
            }
        }

        // Placed balloon: the registry first (burner in place), then the search around the player,
        // which also finds a balloon placed before the registry existed (absent from the registry).
        Found posed = null;
        double posedDist = Double.MAX_VALUE;
        SectionReader reader = new SectionReader(world.getChunkStore());
        for (BalloonRegistry.Entry e : BalloonRegistry.entriesIn(world)) {
            Deployables.Kind entryKind = Deployables.get(e.kind());
            StructureShape s = entryKind != null ? entryKind.shapeOrNull() : null;
            if (s == null) {
                continue;
            }
            // the removal takes the cage as it is (lowered, open), the burner and anchor are those of the prefab.
            Vector3i origin = new Vector3i(e.x(), e.y(), e.z());
            Vector3i burner = s.burner().rotated(e.rotation()).add(origin);
            BlockType bt = SectionBlocks.typeAt(reader, burner.x, burner.y, burner.z);
            if (bt == null || !sameBlock(bt, s.anchor())) {
                continue; // chunk not loaded or balloon already destroyed
            }
            double d = new Vector3d(burner.x + 0.5, burner.y + 0.5, burner.z + 0.5).distance(here);
            if (d <= DESPAWN_RADIUS && d < posedDist) {
                posed = new Found(entryKind, origin, e.rotation(), 0);
                posedDist = d;
            }
        }
        if (posed == null) {
            Found f = findBalloon(world, here);
            if (f != null) {
                Vector3i burner = f.kind().shapeOrNull().burner().rotated(f.rotation).add(f.origin);
                posed = f;
                posedDist = new Vector3d(burner.x + 0.5, burner.y + 0.5, burner.z + 0.5).distance(here);
            }
        }

        if (flight == null && posed == null) {
            return new DespawnResult(false, Texts.t("despawn.none").param("radius", (int) DESPAWN_RADIUS));
        }
        Message error;
        String crateItem;
        if (flight != null && (posed == null || flightDist <= posedDist)) {
            crateItem = flight.kind.balloon.crateItemId;
            error = despawnFlight(store, flight, adminRef, admin, here);
        } else {
            crateItem = posed.kind().balloon.crateItemId;
            // the shape in the registered state, so that a lowered cage and its chain are removed too.
            error = despawnPosed(store, world, posed.kind(), shapeOfFound(world, posed), posed.origin, posed.rotation, adminRef, admin, here);
        }
        if (error != null) {
            return new DespawnResult(false, error);
        }
        // A transit balloon (balloon_public) has no crate: nothing to give back.
        boolean given = crateItem == null || giveCrate(store, adminRef, here, crateItem);
        return new DespawnResult(true, Texts.t(given ? "despawn.done" : "despawn.doneInventoryFull"));
    }

    /**
     * Gives a deployment crate to the administrator (Player.giveItem, like picking up an item). If
     * the inventory is full, the crate is dropped at their feet. Returns true if it is in the inventory.
     */
    boolean giveCrate(Store<EntityStore> store, Ref<EntityStore> adminRef, Vector3d at, String crateItemId) {
        ItemStack crate = new ItemStack(crateItemId, 1);
        ItemStack rest = crate;
        try {
            ItemStackTransaction t = Player.giveItem(crate, adminRef, store);
            rest = t != null ? t.getRemainder() : crate;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Crate not given to the administrator, dropped on the ground");
            Telemetry.error("balloon.despawn", e, null, null);
        }
        if (rest != null && !rest.isEmpty()) {
            dropItems(store, List.of(rest), new Vector3i((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z)));
            return false;
        }
        return true;
    }

    /** Teleports a player to the ground under a point (dismounted first: a teleport removes the mount). */
    static void putOnGround(Store<EntityStore> store, World world, Ref<EntityStore> ref, Vector3d from) {
        MountUtil.unseat(store, ref);
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        Rotation3f look = t != null ? new Rotation3f(t.getRotation()) : new Rotation3f();
        Vector3d target = groundBelow(world, from);
        if (t != null) {
            t.setPosition(target); // also now: the deferred teleport below can be lost at a server shutdown
        }
        // One tick later: the camera reset and the mount removal of this tick must have been applied before the teleport.
        world.execute(() -> {
            if (ref.isValid()) {
                store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(target, look));
            }
        });
    }

    /**
     * placed balloon: the burner and chest contents are copied then emptied BEFORE the blocks are removed.
     * The game already drops a container's contents when its block disappears (ItemContainerSystems$OnAddedOrRemoved and
     * BenchSystems$ProcessingBenchLifecycle, onEntityRemove: dropAllItemStacks then ItemComponent.generateItemDrops,
     * with the setBlock options 0 and 4 used here, only option 2 skips the component): a single path is
     * kept, the plugin's, empty containers drop nothing and nothing is duplicated. The items are then
     * dropped at each container's location. Contents still waiting to be put back after a recent
     * landing (pendingRestores, pendingCargos) are taken and emptied the same way.
     */
    private Message despawnPosed(Store<EntityStore> store, World world, Deployables.Kind kind, StructureShape s, Vector3i origin,
                                Rotation rotation, Ref<EntityStore> adminRef, PlayerRef admin, Vector3d adminPos) {
        Vector3i burnerPos = s.burner().rotated(rotation).add(origin);
        if (!allChunksLoaded(world, s, burnerPos)) {
            return Texts.t("despawn.chunks");
        }
        // Players in the gondola lose their floor: they are put on the ground after the removal.
        List<Occupant> inside = nacelleOccupants(world, store, kind, origin, rotation);
        List<Vector3d> insidePos = new ArrayList<>();
        for (Occupant o : inside) {
            TransformComponent t = store.getComponent(o.ref(), TransformComponent.getComponentType());
            insidePos.add(t != null ? new Vector3d(t.getPosition()) : new Vector3d(burnerPos.x + 0.5, burnerPos.y, burnerPos.z + 0.5));
        }

        ProcessingBenchBlock bench = BurnerFuel.live(world, burnerPos);
        BurnerFuel fuel = bench != null ? BurnerFuel.takeFrom(bench) : null;
        BalloonCargo cargo = BalloonCargo.takeFrom(world, s, origin, rotation);
        List<ItemStack> burnerItems = fuel != null ? fuel.takeAllItems() : new ArrayList<>();
        List<ItemStack> pendingBurnerItems = new ArrayList<>();
        for (PendingRestore p : new ArrayList<>(pendingRestores)) {
            if (p.world == world && p.burnerPos.equals(burnerPos)) {
                pendingBurnerItems.addAll(p.fuel.takeAllItems());
                pendingRestores.remove(p);
            }
        }
        List<ItemStack> pendingCargoItems = new ArrayList<>();
        for (PendingCargo p : new ArrayList<>(pendingCargos)) {
            if (p.world == world && p.origin.equals(origin) && p.rotation == rotation) {
                pendingCargoItems.addAll(p.cargo.takeAllItems());
                pendingCargos.remove(p);
            }
        }

        // animals captured in the cage are released (no longer frozen) and put on the ground under it.
        BalloonRegistry.Entry cageEntry = BalloonRegistry.get(world, origin, rotation, kind.id);
        List<CageAnimals.Animal> cageAnimals = cageEntry == null ? List.of() : cageEntry.animals();
        Vector3d[] cagePos = new Vector3d[cageAnimals.size()];
        for (int i = 0; i < cagePos.length; i++) {
            cagePos[i] = CageAnimals.worldPos(cageAnimals.get(i), origin, rotation, cageEntry.descent());
        }
        // The registry first (the plugin's removals do not go through the locking events).
        BalloonRegistry.remove(world, origin, rotation, kind.id);
        RestingBlocks.clear(world, s, origin, rotation);
        removeBlocks(world, s, origin, rotation);
        if (cageEntry != null && cageEntry.crew() != null) {
            // The NPC pilot goes with the balloon (mirror of AirshipManager.despawnPosed).
            try {
                AirshipCrew.remove(store, world, cageEntry);
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Balloon removal: pilot not removed");
                Telemetry.error("balloon.despawn", e, Telemetry.kindId(kind), null);
            }
        }
        CageAnimals.releaseToGround(world, cageAnimals, cagePos);
        hovers.remove(world.getName() + ":" + burnerPos.x + "," + burnerPos.y + "," + burnerPos.z);

        dropAndCount(store, burnerItems, burnerPos);
        dropAndCount(store, pendingBurnerItems, burnerPos);
        for (BalloonCargo.Entry e : cargo.entries()) {
            dropAndCount(store, e.items(), rotation.rotateYaw(new Vector3i(e.local), new Vector3i()).add(origin));
        }
        dropAndCount(store, pendingCargoItems, burnerPos);

        for (int i = 0; i < inside.size(); i++) {
            Occupant o = inside.get(i);
            try {
                putOnGround(store, world, o.ref(), insidePos.get(i));
                if (!o.player().getUuid().equals(admin.getUuid())) {
                    o.player().sendMessage(Texts.t("despawn.removedByAdmin"));
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Basket player %s not put on the ground", o.player().getUsername());
                Telemetry.error("balloon.despawn", e, Telemetry.kindId(kind), null);
            }
        }
        return null;
    }

    static int dropAndCount(Store<EntityStore> store, List<ItemStack> list, Vector3i pos) {
        int n = 0;
        for (ItemStack st : list) {
            if (st != null && !st.isEmpty()) {
                n += st.getQuantity();
            }
        }
        dropItems(store, list, pos);
        return n;
    }

    /**
     * balloon in flight: the flight leaves flights (the tick no longer follows it), the lights and the
     * resume file are removed, the passengers (the seated seated pilot included) are dismounted and
     * put on the ground under their seat, the pilot in free flight gets their movement settings back and is put on the ground
     * under the gondola (otherwise they would fall from a height), then the entity is removed. The contents kept by the flight
     * (burner and chests, copied at take-off) are dropped on the ground under the balloon, or near the administrator
     * if there is no ground within 512 blocks.
     */
    private Message despawnFlight(Store<EntityStore> store, BalloonFlight flight, Ref<EntityStore> adminRef, PlayerRef admin,
                                 Vector3d adminPos) {
        if (flights.get(flight.pilotUuid) != flight) {
            return Texts.t("despawn.alreadyLanding");
        }
        World world = flight.world;
        flights.remove(flight.pilotUuid);
        hideFuel(flight);
        endVoyageCleanup(store, flight);
        BalloonRecall.onFlightEnded(flight); // a recall flight removed by an administrator frees its quay
        BalloonLights.removeAll(store, flight);
        BalloonLights.removeChain(store, flight);
        setBurnerRoar(store, flight, false);
        Vector3d pivot = prefabPoint(flight.entityPos, flight.rotation, pivot(flight.kind));
        boolean pilotSeated = false;
        for (BalloonFlight.Passenger p : flight.passengers) {
            if (flight.pilotRef != null && flight.pilotRef.equals(p.ref)) {
                pilotSeated = true;
            }
            try {
                if (!p.ref.isValid()) {
                    continue;
                }
                clearPose(store, p);
                setPassengerHover(store, p, false);
                if (!isDead(store, p.ref)) {
                    putOnGround(store, world, p.ref, prefabPoint(flight.entityPos, flight.rotation, p.seatLocal));
                }
                if (!p.uuid.equals(admin.getUuid())) {
                    PlayerRef pr = store.getComponent(p.ref, PlayerRef.getComponentType());
                    if (pr != null) {
                        pr.sendMessage(Texts.t("despawn.removedByAdmin"));
                    }
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Passenger %s not dismounted cleanly", p.name);
                Telemetry.error("balloon.despawn", e, Telemetry.kindId(flight.kind), tphase(flight));
            }
        }
        flight.passengers.clear();
        Ref<EntityStore> pilot = flight.pilotRef;
        if (pilot != null && pilot.isValid()) {
            try {
                PlayerRef pp = store.getComponent(pilot, PlayerRef.getComponentType());
                if (pp != null) {
                    setPilotFlying(store, pilot, pp, false);
                    if (!pilotSeated && !pp.getUuid().equals(admin.getUuid())) {
                        pp.sendMessage(Texts.t("despawn.removedByAdmin"));
                    }
                }
                if (!pilotSeated && !isDead(store, pilot)) {
                    putOnGround(store, world, pilot, pivot);
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Pilot not put back on the ground cleanly");
                Telemetry.error("balloon.despawn", e, Telemetry.kindId(flight.kind), tphase(flight));
            }
        }

        // Contents kept by the flight: dropped on the ground under the balloon.
        Vector3d ground = groundBelow(world, pivot);
        Vector3d where = ground.y != pivot.y ? ground : adminPos;
        Vector3i dropPos = new Vector3i((int) Math.floor(where.x), (int) Math.floor(where.y), (int) Math.floor(where.z));
        if (flight.burner != null) {
            dropAndCount(store, flight.burner.takeAllItems(), dropPos);
        }
        if (flight.cargo != null) {
            dropAndCount(store, flight.cargo.takeAllItems(), dropPos);
        }
        // animals of the cage released and put on the ground under the balloon.
        Vector3d[] flightAnimalPos = new Vector3d[flight.animals.size()];
        for (int i = 0; i < flightAnimalPos.length; i++) {
            flightAnimalPos[i] = CageAnimals.flightPos(flight.animals.get(i), flight);
        }
        CageAnimals.releaseToGround(world, flight.animals, flightAnimalPos);
        flight.animals.clear();
        if (flight.groundCage > 0) {
            // the cage left on the ground goes with the rest.
            TransportCage.removeCage(world, flight.cageHome, flight.rotation, flight.groundCage);
        }
        BalloonResume.delete(flight.pilotUuid);
        removeEntities(store, flight);
        return null;
    }

    // ------------------------------------------------------------------ shutdown, disconnect, resume

    /**
     * removes the flying entity and, with dual rendering, the observer entity (and their visibility rules). The lights and the chain
     * helper are removed by the callers (BalloonLights.removeAll, removeChain). Never throws.
     */
    private void removeEntities(Store<EntityStore> store, BalloonFlight flight) {
        PilotMannequin.remove(store, flight.pilotMan, false);
        flight.pilotMan = null;
        AirshipCrew.removeMannequin(store, flight.crewMan);
        flight.crewMan = null;
        PassengerSeatView.removeAll(store, flight.passengers);
        PassengerSeatView.drain(store, flight.seatViews);
        VehicleParts.removeAll(store, flight.parts);
        flight.parts = null;
        Ref<EntityStore> observer = flight.observerRef;
        flight.observerRef = null;
        flight.dual = false;
        VehicleView.removeObserver(store, observer);
        if (flight.balloonRef != null) {
            ViewFilter.clear(flight.balloonRef);
            if (flight.balloonRef.isValid()) {
                store.removeEntity(flight.balloonRef, RemoveReason.REMOVE);
            }
        }
    }

    /**
     * the flight has no pilot on board any more (pilot seated for the dry descent, dead, gone, left through a game mode change): one
     * entity seen by everybody is enough. The observer entity and the twin lights are removed, the entity that was mounted on the
     * pilot (now detached and moved by the server like in a pilotless flight) and its lights and chain helper become visible to everybody.
     * No effect in single rendering. On the world thread.
     */
    void collapseView(Store<EntityStore> store, BalloonFlight flight) {
        if (!flight.dual) {
            return;
        }
        PilotMannequin.remove(store, flight.pilotMan, false); // the mannequin lives with the dual rendering
        flight.pilotMan = null;
        AirshipCrew.collapseMannequin(store, flight.crewMan);
        flight.dual = false;
        Ref<EntityStore> observer = flight.observerRef;
        flight.observerRef = null;
        VehicleView.removeObserver(store, observer);
        VehicleParts.collapse(store, flight.parts);
        if (flight.balloonRef != null) {
            ViewFilter.clear(flight.balloonRef);
        }
        for (BalloonLights.Light l : flight.lights) {
            BalloonLights.dropTwin(store, l);
        }
        AirshipHelm.Helper chain = flight.chain;
        if (chain != null) {
            ViewFilter.clear(chain.ref);
        }
    }

    private volatile boolean renderDual = true;
    /** Model parts setting (next take-off). */
    volatile VehicleParts.Mode partsMode = VehicleParts.Mode.ON;

    /** dual rendering (pilot entity for the pilot, observer entity for the others) or the single entity of before. Next take-off. */
    boolean renderDual() {
        return renderDual;
    }

    void setRenderDual(boolean value) {
        renderDual = value;
    }

    /** Places the balloon where it is (last valid position). To be called on its world's thread. */
    private void landNow(BalloonFlight flight) {
        landNow(flight, false);
    }

    /** shutdown: server stop (landAll), a transit flight also writes a stranded entry (departure boarding point) per passenger. */
    private void landNow(BalloonFlight flight, boolean shutdown) {
        if (flights.get(flight.pilotUuid) != flight) {
            return;
        }
        Store<EntityStore> store = flight.world.getEntityStore().getStore();
        if (flight.transit != null) {
            // A transit balloon is never placed in blocks in mid-air: its passengers are put back on the DEPARTURE station
            // (never the destination: a stop or an early end must not skip the trip) and it is just removed. The resume file goes with it.
            List<Vector3d> pts = transitReturnPoints(flight.world, flight.transit.from, flight.transit.to, flight.entityPos,
                    flight.transit.via, flight.transit.viaIndex);
            if (shutdown) {
                // The deferred teleports and the resume file (deleted by endTransit) cannot be relied on at a stop: each passenger is noted
                // in stranded/ (applied when they next arrive in the world), at the destination drop point or on the ground below.
                int k = 0;
                for (BalloonFlight.Passenger p : flight.passengers) {
                    Vector3d spot = pts != null ? pts.get(Math.min(k++, pts.size() - 1))
                            : groundBelow(flight.world, prefabPoint(flight.entityPos, flight.rotation, p.seatLocal));
                    BalloonResume.writeStranded(p.uuid, flight.world.getName(), spot.x, spot.y, spot.z);
                }
            }
            if (pts != null) {
                releaseTransitPassengers(store, flight, pts);
            } else {
                groundTransitPassengers(store, flight);
            }
            endTransit(store, flight);
            return;
        }
        finishFlight(store, flight, flight.currentOrigin());
    }

    /**
     * Runs the task on the world thread and waits for it to finish (at most timeoutMs). Directly if we are
     * already on it. False if the world no longer accepts tasks (stopped: World.execute then throws an exception) or
     * if the task did not finish in time.
     */
    static boolean runOnWorld(World world, Runnable task, long timeoutMs) {
        if (world.isInThread()) {
            task.run();
            return true;
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        try {
            world.execute(() -> {
                try {
                    task.run();
                    done.complete(null);
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            });
            done.get(timeoutMs, TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Landing on the world thread %s failed", world.getName());
            Telemetry.error("balloon.land", e, null, null);
            return false;
        }
    }

    /**
     * The player disconnects (PlayerDisconnectEvent). Universe.removePlayer sends this event before
     * removing the player from the world: the balloon is placed straight away, pilot still present. In single-player,
     * this is the first link of the shutdown (the server only stops afterwards).
     */
    void onPilotGone(UUID pilotUuid) {
        BalloonFlight flight = flights.get(pilotUuid);
        if (flight == null) {
            return;
        }
        boolean ok = runOnWorld(flight.world, () -> landNow(flight, true), LAND_WAIT_MS);
        if (!ok) {
            LOGGER.at(Level.WARNING).log("Pilot %s left: landing failed, the resume file will land it again on the next world load", pilotUuid);
        }
    }

    /**
     * Places all balloons in flight. Called by the server shutdown event, before the worlds
     * stop (priority -50, before the players' disconnection at -48 and the worlds' shutdown at -32), then by
     * the plugin's shutdown(). The latter call comes too late: the worlds are stopped and refuse
     * tasks, which is harmless since the resume files remain.
     */
    void landAll() {
        for (BalloonFlight flight : new ArrayList<>(flights.values())) {
            boolean ok = runOnWorld(flight.world, () -> {
                if (BalloonRecall.placeForShutdown(flight)) { // a recall flight is first moved to its leave point
                    landNow(flight, true);
                    BalloonRecall.onFlightEnded(flight); // the quay is freed once, whatever path ended the flight
                }
            }, LAND_WAIT_MS);
            if (!ok) {
                LOGGER.at(Level.WARNING).log("Balloon of %s not landed again: resume file kept", flight.pilotUuid);
            }
        }
    }

    /**
     * Resume on world load: places each flight left in the resume files, with its
     * contents, and removes the flying entity that may have been saved with the world. Called on
     * StartWorldEvent and at plugin start for worlds already running.
     */
    void recoverWorld(World world) {
        for (BalloonResume.Record saved : BalloonResume.loadAll(world.getName())) {
            // A recalled balloon is put down at its leave point, never above the station.
            final BalloonResume.Record rec = saved.atLeavePoint();
            if (flights.containsKey(rec.pilot()) || !recovering.add(rec.pilot())) {
                continue;
            }
            try {
                StructureShape s = rec.kind().shape();
                // Chunks covered by the balloon: they must be loaded before placing the blocks.
                int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
                int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
                for (StructureShape.Cell c : s.cells()) {
                    Vector3i p = c.rotated(rec.rotation()).add(rec.origin());
                    minX = Math.min(minX, p.x);
                    maxX = Math.max(maxX, p.x);
                    minY = Math.min(minY, p.y);
                    maxY = Math.max(maxY, p.y);
                    minZ = Math.min(minZ, p.z);
                    maxZ = Math.max(maxZ, p.z);
                }
                List<CompletableFuture<?>> loads = new ArrayList<>();
                if (rec.recall() != null) {
                    maxY += BalloonRecall.LIFT_MAX; // the pose at the leave point may be lifted
                }
                loads.add(SectionBlocks.loadSections(world.getChunkStore(), minX, minY, minZ, maxX, maxY, maxZ));
                if (rec.transit()) {
                    // Passengers are set down at the destination: its sections must be loaded too.
                    TransitNetwork.Station dest = rec.transitTo() != null ? TransitNetwork.get().byNameWithQuay(world.getName(), rec.transitTo()) : null;
                    if (dest == null && rec.transitFrom() != null) {
                        dest = TransitNetwork.get().byNameWithQuay(world.getName(), rec.transitFrom());
                    }
                    if (dest != null) {
                        Vector3i centre = StationGeometry.sectionCentre(dest);
                        loads.add(SectionBlocks.loadSections(world.getChunkStore(), centre.x, centre.y - 16, centre.z,
                                centre.x, centre.y + 32, centre.z));
                    }
                }
                CompletableFuture.allOf(loads.toArray(new CompletableFuture[0])).whenComplete((v, t) -> {
                    if (t != null) {
                        LOGGER.at(Level.WARNING).withCause(t).log("Loading resume chunks failed for %s", rec.pilot());
                    }
                    try {
                        world.execute(() -> recoverOne(world, rec));
                    } catch (RuntimeException e) {
                        recovering.remove(rec.pilot());
                        LOGGER.at(Level.WARNING).withCause(e).log("World %s stopped: resume of %s postponed to the next load",
                                world.getName(), rec.pilot());
                    }
                });
            } catch (IOException | RuntimeException e) {
                recovering.remove(rec.pilot());
                LOGGER.at(Level.SEVERE).withCause(e).log("Flight resume of %s failed: file kept", rec.pilot());
                Telemetry.error("balloon.recover", e, Telemetry.kindId(rec.kind()), null);
            }
        }
    }

    /** Places the prefab and puts the contents back. On the world thread, chunks loaded. */
    private void recoverOne(World world, BalloonResume.Record rec) {
        try {
            if (!BalloonResume.exists(rec.pilot())) {
                return; // already put back by another resume
            }
            Store<EntityStore> store = world.getEntityStore().getStore();
            if (rec.transit()) {
                recoverTransit(world, store, rec);
                return;
            }
            if (rec.balloon() != null) {
                Ref<EntityStore> orphan = world.getEntityStore().getRefFromUUID(rec.balloon());
                if (orphan != null && orphan.isValid()) {
                    store.removeEntity(orphan, RemoveReason.REMOVE);
                    LOGGER.at(Level.WARNING).log("Flying entity left in the world removed (%s)", rec.balloon());
                }
            }
            StructureShape s = rec.kind().shape();
            // a pose that would exceed the height range is lowered (or raised) to fit. If the structure cannot fit at all,
            // the file is kept untouched with a warning: nothing is emptied or placed, nothing is lost.
            int dy = heightShift(s, rec.origin(), rec.rotation());
            if (dy == Integer.MIN_VALUE) {
                LOGGER.at(Level.WARNING).log("Flight resume of %s failed: the balloon exceeds the world height, file kept", rec.pilot());
                return;
            }
            if (rec.recall() != null) {
                // Free pose at the leave point: up in steps of 8 blocks while the shape would touch something.
                Vector3i o = new Vector3i(rec.origin());
                for (int tries = 0; tries < BalloonRecall.LIFT_MAX / 8 && collision(world, s, o, rec.rotation(), false) != null && o.y + 8 < WORLD_MAX_Y; tries++) {
                    o.y += 8;
                }
                dy += o.y - rec.origin().y;
            }
            if (dy != 0) {
                LOGGER.at(Level.WARNING).log("Flight resume of %s: landing outside the height limit, shifted by %d block(s)", rec.pilot(), dy);
                rec = rec.shiftedBy(dy);
            }
            // auxiliary lights left in a world that survived the plugin (never saved otherwise).
            BalloonLights.removeOrphans(world, store, rec.balloon(), s);
            VehicleParts.removeOrphans(world, store, rec.balloon());
            PilotMannequin.removeOrphan(world, store, rec.balloon());
            AirshipCrew.removeMannequinOrphan(world, store, rec.balloon());
            PassengerSeatView.removeOrphans(world, store, rec.balloon(), rec.passengers().stream().map(BalloonResume.Seated::uuid).toList());
            // If the world was saved before take-off, the old balloon and its contents are
            // still there: the file is authoritative, the containers are emptied to avoid duplicating items.
            BalloonCargo.takeFrom(world, s, rec.origin(), rec.rotation());
            Vector3i burnerPos = s.burner().rotated(rec.rotation()).add(rec.origin());
            ProcessingBenchBlock bench = BurnerFuel.live(world, burnerPos);
            if (bench != null) {
                BurnerFuel.takeFrom(bench);
            }
            // a dry descent onto a cage left on the ground: the balloon is placed where it was last written, over the cage that never moved.
            final BalloonResume.Record placed = rec;
            int cageRemaining = rec.cageDescent() > 0 ? TransportCage.remainingDescent(rec.origin().y, rec.cageHomeY(), rec.cageDescent()) : 0;
            TransportCage.pasteOverCage(world, rec.origin(), rec.rotation(), cageRemaining,
                    () -> pastePrefab(placed.kind(), world, store, placed.origin(), placed.rotation(),
                            // The file keeps no pilot name and, for a pilotless flight, only a random id: no fallback owner.
                            Ownership.landingOwner(placed.ownership(), null, null)));
            restoreBurner(rec.kind(), world, store, rec.burner(), rec.origin(), rec.rotation());
            restoreCargo(world, store, rec.cargo(), rec.origin(), rec.rotation());
            // animals of the cage found again by UUID, or recreated from their role.
            CageAnimals.place(world, rec.origin(), rec.rotation(), rec.kind().id, rec.animals(), cageRemaining);
            if (rec.sky() != null) {
                BalloonRegistry.setSky(world, rec.origin(), rec.rotation(), rec.kind().id, rec.sky());
            }
            if (rec.crew() != null) {
                try {
                    BalloonRegistry.setCrew(world, rec.origin(), rec.rotation(), rec.kind().id, rec.crew().withPost(rec.recall() != null ? CrewRecord.Post.HELM : CrewRecord.Post.STOOL));
                    AirshipCrew.ensure(world, BalloonRegistry.get(world, rec.origin(), rec.rotation(), rec.kind().id));
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Resume: balloon pilot not recreated");
                    Telemetry.error("balloon.recover", e, Telemetry.kindId(rec.kind()), null);
                }
            }
            restoreStrandedPassengers(world, store, rec);
            BalloonResume.delete(rec.pilot());
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.SEVERE).withCause(e).log("Flight resume of %s failed: file kept for a later attempt", rec.pilot());
            Telemetry.error("balloon.recover", e, Telemetry.kindId(rec.kind()), null);
        } finally {
            recovering.remove(rec.pilot());
        }
    }

    /**
     * Resume of a transit flight (stop or crash in the air): no block is placed. Orphan entities are removed and the passengers of the file
     * are put back on the boarding points of the DEPARTURE station (the nearest other one if it was removed, the destination only if it is the
     * last station, the ground if none is left):
     * teleported if online, else noted in stranded/ and applied on their next arrival.
     */
    private void recoverTransit(World world, Store<EntityStore> store, BalloonResume.Record rec) throws IOException {
        StructureShape s = rec.kind().shape();
        if (rec.balloon() != null) {
            Ref<EntityStore> orphan = world.getEntityStore().getRefFromUUID(rec.balloon());
            if (orphan != null && orphan.isValid()) {
                store.removeEntity(orphan, RemoveReason.REMOVE);
            }
        }
        BalloonLights.removeOrphans(world, store, rec.balloon(), s);
        VehicleParts.removeOrphans(world, store, rec.balloon());
        PilotMannequin.removeOrphan(world, store, rec.balloon());
        PassengerSeatView.removeOrphans(world, store, rec.balloon(), rec.passengers().stream().map(BalloonResume.Seated::uuid).toList());
        Vector3d here = new Vector3d(rec.origin().x + 0.5, rec.origin().y, rec.origin().z + 0.5);
        List<Vector3d> points = transitReturnPoints(world, rec.transitFrom(), rec.transitTo(), here, rec.transitVia(), rec.transitViaIndex());
        int i = 0;
        for (BalloonResume.Seated sp : rec.passengers()) {
            try {
                Vector3d spot = points != null ? points.get(Math.min(i, points.size() - 1)) : groundBelow(world, here);
                i++;
                Ref<EntityStore> online = null;
                for (PlayerRef pr : world.getPlayerRefs()) {
                    if (pr.getUuid().equals(sp.uuid()) && pr.getReference() != null && pr.getReference().isValid()) {
                        online = pr.getReference();
                    }
                }
                if (online != null) {
                    MountUtil.unseat(store, online);
                    clearSittingFlag(store, online);
                    PassengerProtection.clearStale(store, online); // the registry did not survive the restart
                    TransformComponent pt = store.getComponent(online, TransformComponent.getComponentType());
                    Rotation3f look = pt != null ? new Rotation3f(pt.getRotation()) : new Rotation3f();
                    store.putComponent(online, Teleport.getComponentType(), Teleport.createForPlayer(spot, look));
                } else {
                    BalloonResume.writeStranded(sp.uuid(), world.getName(), spot.x, spot.y, spot.z);
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Passenger %s of the transport flight not landed again", sp.uuid());
                Telemetry.error("transit.recover", e, Telemetry.kindId(rec.kind()), null);
            }
        }
        BalloonResume.delete(rec.pilot());
    }

    // ------------------------------------------------------------------ passengers

    /*
     * Seated passengers. Mounting choice, established in the code of HytaleServer.jar (builtin.mounts):
     *
     * - MountedComponent.forBlock ties the player to a BLOCK (BlockMountComponent, controllers Seat and Bed): but the
     *   balloon's blocks are removed in flight, and the seat position is sent only once to the
     *   client. For these controllers MountSystems$HandleMountInput also removes the mount as soon as the client
     *   sends a movement after 600 ms. Unusable in flight. Choice: MountedComponent.forEntity, which ties the player
     *   to an ENTITY, with the Passenger controller (Mounts.rider).
     *
     * - The server then sends MountedUpdate to the clients (MountSystems$TrackerUpdate) and PlayerMount sets
     *   the passenger's PlayerInput.mountId. Chain: passenger mounted on the entity, entity mounted on the pilot.
     *   That the client chains the two mounts this way is an assumption. At worst, the entity's
     *   server position (same position as the pilot, tick by tick) serves as a fallback on the client side.
     *
     * - The passenger cannot pilot: for the Passenger controller, HandleMountInput applies their
     *   movements to themselves only, never to the mounted entity.
     *
     * - One rider per seat: MountSystems$TrackedMounted removes a mount whose seat index is already taken on the
     *   entity, so every mount takes its own index (Mounts).
     *
     * - Getting off in flight: the Dismount packet (MountGamePacketHandler, the mount key of the client) and the
     *   game's /dismount command remove the mount. updatePassengers then mounts the passenger again.
     *
     * - Seated animation: no server data chooses it (MovementStates.sitting and mounting come
     *   from the client). The pose the client gives a Passenger rider on an entity without anchor node is not verified.
     *
     * Fallback (TELEPORT): without a mount, the server teleports the passenger to their seat on every drift (every
     * 150 ms at most), in forced flight at zero speed so that they do not fall. Chosen with /orbishorizon balloon passengers
     * teleport, or automatically for a passenger who loses their mount more than 3 times in 10 s.
     */

    private volatile BalloonFlight.PassengerMode passengerMode = BalloonFlight.PassengerMode.CAMERA;
    private volatile float seatHeight = SEAT_HEIGHT_DEFAULT;

    BalloonFlight.PassengerMode passengerMode() {
        return passengerMode;
    }

    void setPassengerMode(BalloonFlight.PassengerMode mode) {
        passengerMode = mode;
    }

    /** seated pose method for passengers (next take-off), see BalloonFlight.Pose. */
    private volatile BalloonFlight.Pose pose = BalloonFlight.Pose.DEFAULT;

    BalloonFlight.Pose pose() {
        return pose;
    }

    void setPose(BalloonFlight.Pose value) {
        pose = value;
    }

    float seatHeight() {
        return seatHeight;
    }

    void setSeatHeight(float value) {
        seatHeight = value;
    }

    /**
     * Assigns a seat to each player in the list: the closest player/seat pairs first. If there are
     * more players than seats, the extra players are ignored (shareSeats false) or share the closest
     * seat (shareSeats true, automatic descent).
     */
    private List<BalloonFlight.Passenger> assignSeats(Store<EntityStore> store, Deployables.Kind kind, StructureShape s, Vector3i origin,
                                                       Rotation rotation, List<Occupant> people, boolean shareSeats, int[] excludedRest) {
        List<BalloonFlight.Passenger> result = new ArrayList<>();
        List<StructureShape.Cell> seats = freeSeats(s, excludedRest);
        if (people == null || people.isEmpty()) {
            return result;
        }
        if (seats.isEmpty()) {
            // a balloon without seats (the small one). Take-off refuses passengers, but the automatic descent cannot
            // refuse: the extra players sit at the pivot, like the seated pilot (seat -1, shared).
            if (!shareSeats) {
                return result;
            }
            Vector3f pv = pivot(kind);
            Vector3i block = new Vector3i(Math.round(pv.x), Math.round(pv.y), Math.round(pv.z));
            for (Occupant o : people) {
                BalloonFlight.Passenger sp = new BalloonFlight.Passenger(o.ref(), o.player().getUuid(), o.player().getUsername(), -1, block,
                        new Vector3f(pv.x, pv.y + seatHeight, pv.z), true, passengerMode, pose);
                sp.boardPos = o.pos();
                result.add(sp);
            }
            return result;
        }
        Vector3d logical = new Vector3d(origin.x + 0.5, origin.y, origin.z + 0.5);
        float height = seatHeight;
        Vector3d[] seatPos = new Vector3d[seats.size()];
        for (int i = 0; i < seatPos.length; i++) {
            StructureShape.Cell c = seats.get(i);
            seatPos[i] = prefabPoint(logical, rotation, new Vector3f(c.x(), c.y() + height, c.z()));
        }
        record Pair(double distance, int person, int seat) {
        }
        List<Pair> pairs = new ArrayList<>();
        for (int j = 0; j < people.size(); j++) {
            TransformComponent t = store.getComponent(people.get(j).ref(), TransformComponent.getComponentType());
            Vector3d pos = t != null ? t.getPosition() : logical;
            for (int i = 0; i < seatPos.length; i++) {
                pairs.add(new Pair(pos.distance(seatPos[i]), j, i));
            }
        }
        pairs.sort(Comparator.comparingDouble(Pair::distance));
        int[] seatOf = new int[people.size()];
        java.util.Arrays.fill(seatOf, -1);
        boolean[] used = new boolean[seatPos.length];
        for (Pair p : pairs) {
            if (seatOf[p.person()] < 0 && !used[p.seat()]) {
                seatOf[p.person()] = p.seat();
                used[p.seat()] = true;
            }
        }
        boolean[] shared = new boolean[people.size()];
        if (shareSeats) {
            for (Pair p : pairs) {
                if (seatOf[p.person()] < 0) {
                    seatOf[p.person()] = p.seat();
                    shared[p.person()] = true;
                }
            }
        }
        for (int j = 0; j < people.size(); j++) {
            if (seatOf[j] < 0) {
                continue;
            }
            StructureShape.Cell c = seats.get(seatOf[j]);
            Occupant o = people.get(j);
            BalloonFlight.Passenger np = new BalloonFlight.Passenger(o.ref(), o.player().getUuid(), o.player().getUsername(), seatOf[j],
                    new Vector3i(c.x(), c.y(), c.z()), new Vector3f(c.x(), c.y() + height, c.z()), shared[j], passengerMode, pose);
            np.boardPos = o.pos();
            result.add(np);
        }
        return result;
    }

    /** Seats the passengers: mount on the entity (MOUNT) or hovering flight with teleport (TELEPORT). */
    private void boardPassengers(Store<EntityStore> store, BalloonFlight flight, List<BalloonFlight.Passenger> seated) {
        long now = System.currentTimeMillis();
        for (BalloonFlight.Passenger p : seated) {
            if (!p.ref.isValid()) {
                continue;
            }
            p.boardedMs = now;
            flight.passengers.add(p);
            PassengerProtection.protect(store, p.ref); // Store accessor: the marker is visible at once
            try {
                if (p.mode == BalloonFlight.PassengerMode.MOUNT) {
                    mountPassenger(store, flight, p);
                } else {
                    // FOLLOW, TELEPORT and CAMERA: forced flight at zero speed (the CAMERA view is sent by updatePassengers, on the entity
                    // the client sees).
                    setPassengerHover(store, p, true);
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Mounting passenger %s failed, falling back to teleport", p.name);
                Telemetry.error("balloon.passenger", e, Telemetry.kindId(flight.kind), tphase(flight));
                p.mode = BalloonFlight.PassengerMode.TELEPORT;
                setPassengerHover(store, p, true);
            }
            applyPose(store, p, now);
            PlayerRef pr = store.getComponent(p.ref, PlayerRef.getComponentType());
            if (pr != null && p.seat >= 0) {
                pr.sendMessage(Texts.t("seated"));
            }
        }
    }

    /**
     * applies the chosen seated pose (BalloonFlight.Pose) to a passenger. Called on set-up then on
     * every tick of updatePassengers, on the world thread. states: the server sets sitting back to true when the passenger's
     * client (SetRiderMovementStates, applied by MountSystems$HandleMountInput) has set it back to false, and
     * MovementStatesSystems$TickingSystem broadcasts the change to the other clients. anim: repeated PlayAnimation
     * (AnimationUtils.playAnimation, also to the passenger themselves). An error is logged once per passenger.
     */
    void applyPose(Store<EntityStore> store, BalloonFlight.Passenger p, long now) {
        BalloonFlight.Pose pose = p.pose;
        try {
            if (pose.states()) {
                MovementStatesComponent msc = store.getComponent(p.ref, MovementStatesComponent.getComponentType());
                MovementStates st = msc != null ? msc.getMovementStates() : null;
                if (st != null) {
                    if (!st.sitting) {
                        st.sitting = true;
                    }
                    if (pose.noMount() && st.mounting) {
                        st.mounting = false;
                    }
                    p.poseStatesOn = true;
                }
            }
            if (pose.anim() && now - p.lastPoseAnimMs >= POSE_ANIM_INTERVAL_MS) {
                p.lastPoseAnimMs = now;
                AnimationUtils.playAnimation(p.ref, pose.slot(), pose.animId(), true, store);
                p.poseAnimOn = true;
            }
        } catch (RuntimeException e) {
            if (!p.poseFailed) {
                p.poseFailed = true;
                LOGGER.at(Level.WARNING).withCause(e).log("Seated pose of passenger %s failed (%s)", p.name, pose.describe());
                Telemetry.error("balloon.passenger", e, null, null);
            }
        }
    }

    /** sets sitting back to false on a player whose flight was resumed (resume). Never throws. */
    static void clearSittingFlag(Store<EntityStore> store, Ref<EntityStore> ref) {
        try {
            MovementStatesComponent msc = store.getComponent(ref, MovementStatesComponent.getComponentType());
            if (msc != null && msc.getMovementStates() != null) {
                msc.getMovementStates().sitting = false;
            }
        } catch (RuntimeException e) {
            // No effect: the client sends back its own states.
        }
    }

    /** undoes a passenger's seated pose (landing, departure). Never throws. */
    static void clearPose(Store<EntityStore> store, BalloonFlight.Passenger p) {
        PassengerProtection.release(store, p.ref); // every exit path of a passenger goes through here
        PassengerCamera.reset(store, p); // before any teleport to a drop point
        try {
            if (p.poseStatesOn) {
                MovementStatesComponent msc = store.getComponent(p.ref, MovementStatesComponent.getComponentType());
                MovementStates st = msc != null ? msc.getMovementStates() : null;
                if (st != null) {
                    st.sitting = false;
                }
                p.poseStatesOn = false;
            }
            if (p.poseAnimOn) {
                AnimationUtils.stopAnimation(p.ref, p.pose.slot(), true, store);
                p.poseAnimOn = false;
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Seated pose of passenger %s not undone", p.name);
            Telemetry.error("balloon.passenger", e, null, null);
        }
    }

    /**
     * Mounts the passenger on the balloon entity with their seat's offset. The offset is expressed
     * in the entity's frame: the client rotates it with the mount's yaw (seen with the pilot, and
     * the entity has a fixed yaw, that of the prefab plus pi). The model has a half turn relative to the prefab
     * (MODEL_YAW_CORRECTION), so the prefab offset (seat minus pivot) is taken with x and z inverted. The
     * 4 seats are at the corners, at (+-1, +-1) from the pivot: a wrong offset by a half turn or a quarter turn
     * gives another seat, never a position outside the gondola.
     */
    private void mountPassenger(Store<EntityStore> store, BalloonFlight flight, BalloonFlight.Passenger p) {
        Vector3f attach = attachOffset(flight.kind, p.seatLocal);
        store.putComponent(p.ref, MountedComponent.getComponentType(),
                Mounts.rider(mountEntity(flight), attach, p.pose.controller()));
        p.boardedMs = System.currentTimeMillis();
    }

    /**
     * Entity a MOUNT-mode passenger is mounted on. With dual rendering the entity mounted on the pilot is hidden from everybody but
     * the pilot, so passengers use the observer entity (the one they see).
     */
    private static Ref<EntityStore> mountEntity(BalloonFlight flight) {
        Ref<EntityStore> o = flight.observerRef;
        return flight.dual && o != null && o.isValid() ? o : flight.balloonRef;
    }

    /** TELEPORT mode: forced flight at zero speed (the passenger does not fall between two teleports), or back to normal. */
    private void setPassengerHover(Store<EntityStore> store, BalloonFlight.Passenger p, boolean on) {
        if (!p.ref.isValid()) {
            return;
        }
        MovementManager mm = store.getComponent(p.ref, MovementManager.getComponentType());
        PlayerRef pr = store.getComponent(p.ref, PlayerRef.getComponentType());
        if (mm == null || pr == null) {
            return;
        }
        if (on) {
            MovementSettings settings = mm.getSettings();
            settings.fly = FlyMode.Forced;
            settings.horizontalFlySpeed = 0f;
            settings.verticalFlySpeed = 0f;
            mm.update(pr.getPacketHandler());
            p.hover = true;
        } else if (p.hover) {
            if (p.velActive) {
                sendPassengerVelocity(store, p, 0, 0, 0);
            }
            mm.resetDefaultsAndUpdate(p.ref, store);
            p.hover = false;
        }
    }

    /**
     * FOLLOW mode: the passenger is in forced flight at zero flight speed (setPassengerHover) and receives every tick a ChangeVelocity
     * (Set) equal to the seat's velocity plus a correction toward the seat, like the airship passengers and the pilot's carry. Beyond
     * FOLLOW_SNAP blocks from the seat a teleport puts them back. Nothing is mounted: a player mounted on an entity by the Minecart
     * controller drives that entity on their own client.
     */
    private void followPassenger(Store<EntityStore> store, World world, BalloonFlight flight, BalloonFlight.Passenger p, long now) {
        Vector3d seat = prefabPoint(flight.entityPos, flight.rotation, p.seatLocal);
        double dt = p.lastSeatMs == 0 ? 0 : (now - p.lastSeatMs) / 1000.0;
        Vector3d seatVel = new Vector3d();
        if (p.lastSeat != null && dt > 1e-3) {
            seatVel.set(seat).sub(p.lastSeat).div(dt);
        }
        p.lastSeat = seat;
        p.lastSeatMs = now;
        TransformComponent pt = store.getComponent(p.ref, TransformComponent.getComponentType());
        if (pt == null) {
            return;
        }
        boolean inPause = now < p.pauseUntilMs;
        FollowAction act = followAction(seat, seatVel, pt.getPosition(), inPause, FOLLOW_SNAP, FOLLOW_ARRIVAL_LEAD_S, FOLLOW_GAIN,
                FOLLOW_MAX_CORRECTION);
        if (act.snap()) {
            if (now - p.lastActionMs >= FOLLOW_PAUSE_MS) {
                p.lastActionMs = now;
                p.pauseUntilMs = now + FOLLOW_PAUSE_MS;
                sendPassengerVelocity(store, p, 0, 0, 0);
                Rotation3f look = new Rotation3f(pt.getRotation());
                Vector3d target = act.target();
                world.execute(() -> {
                    if (flights.get(flight.pilotUuid) == flight && flight.passengers.contains(p) && p.ref.isValid()) {
                        store.putComponent(p.ref, Teleport.getComponentType(), Teleport.createForPlayer(target, look));
                    }
                });
            }
            return;
        }
        Vector3d v = act.velocity();
        if (v.length() > FOLLOW_VELOCITY_EPS) {
            sendPassengerVelocity(store, p, v.x, v.y, v.z);
        } else if (p.velActive) {
            sendPassengerVelocity(store, p, 0, 0, 0);
        }
    }

    /** Result of the FOLLOW rule: a snap (teleport to target) or a velocity to send. */
    record FollowAction(boolean snap, Vector3d velocity, Vector3d target) {
    }

    /**
     * Pure FOLLOW rule. During the pause that follows a teleport the seat velocity is still sent (no correction, no new snap), so the
     * player moves with the seat as soon as the teleport lands. A snap targets the seat position predicted at arrival (arrivalLeadSec).
     */
    static FollowAction followAction(Vector3d seat, Vector3d seatVel, Vector3d player, boolean inPause, double snapDist,
                                     double arrivalLeadSec, double gain, double maxCorrection) {
        if (inPause) {
            return new FollowAction(false, new Vector3d(seatVel), null);
        }
        Vector3d err = new Vector3d(seat).sub(player);
        if (err.length() > snapDist) {
            return new FollowAction(true, new Vector3d(), new Vector3d(seatVel).mul(arrivalLeadSec).add(seat));
        }
        Vector3d corr = new Vector3d(err).mul(gain);
        double cl = corr.length();
        if (cl > maxCorrection) {
            corr.mul(maxCorrection / cl);
        }
        return new FollowAction(false, new Vector3d(seatVel).add(corr), null);
    }

    /** ChangeVelocity of type Set to a passenger (same path as the airship riders and the pilot's carry). Never throws. */
    private static void sendPassengerVelocity(Store<EntityStore> store, BalloonFlight.Passenger p, double vx, double vy, double vz) {
        try {
            Velocity v = store.getComponent(p.ref, Velocity.getComponentType());
            if (v != null) {
                v.addInstruction(new Vector3d(vx, vy, vz), null, ChangeVelocityType.Set);
            } else {
                PlayerRef pr = store.getComponent(p.ref, PlayerRef.getComponentType());
                if (pr != null) {
                    pr.getPacketHandler().writeNoCache(new ChangeVelocity((float) vx, (float) vy, (float) vz, ChangeVelocityType.Set, null));
                }
            }
            p.velActive = vx != 0 || vy != 0 || vz != 0;
        } catch (RuntimeException e) {
            // A lost velocity is corrected by the next tick or by the teleport.
        }
    }

    /**
     * On every tick of a flight with passengers: resets the entity's orientation (the passenger's client sends
     * its own for the "mount", HandleMountInput applies it to the entity), mounts again a passenger who lost their
     * mount (/dismount, another seat), switches to the TELEPORT fallback after too many losses, and teleports the passengers
     * in TELEPORT mode to their seat. Operations that change components go through world.execute.
     */
    private void updatePassengers(Store<EntityStore> store, World world, BalloonFlight flight, long now) {
        if (flight.passengers.isEmpty() || flight.balloonRef == null || !flight.balloonRef.isValid()) {
            return;
        }
        float want = (float) (flight.rotation.getRadians() + MODEL_YAW_CORRECTION);
        for (Ref<EntityStore> entity : java.util.Arrays.asList(flight.balloonRef, flight.observerRef)) { // the observer entity too
            TransformComponent bt = entity != null && entity.isValid()
                    ? store.getComponent(entity, TransformComponent.getComponentType()) : null;
            if (bt != null) {
                Rotation3f cur = bt.getRotation();
                if (Math.abs(Math.IEEEremainder(cur.y - want, 2 * Math.PI)) > 1e-3 || Math.abs(cur.x) > 1e-3 || Math.abs(cur.z) > 1e-3) {
                    Rotation3f fixed = new Rotation3f();
                    fixed.setYaw(want);
                    bt.setRotation(fixed);
                }
            }
        }
        for (BalloonFlight.Passenger p : flight.passengers) {
            if (!p.ref.isValid()) {
                PassengerSeatView.remove(store, p);
                flight.passengers.remove(p); // disconnected or dead
                if (flight.transit != null) {
                    FuelHud.hide(p.uuid);
                }
                continue;
            }
            applyPose(store, p, now);
            if (p.mode == BalloonFlight.PassengerMode.CAMERA) {
                Vector3d seatWorld = prefabPoint(flight.entityPos, flight.rotation, p.seatLocal);
                if (!p.camYawSet) {
                    // Piloted balloons (transit flights aim at their destination in startTransit): the view looks toward the inside of
                    // the nacelle, not at the envelope or a wall. A seat at the centre looks forward.
                    Vector3d centre = prefabPoint(flight.entityPos, flight.rotation, new Vector3f(pivot(flight.kind)));
                    p.camYaw = PassengerCamera.inwardYaw(seatWorld, centre, flight.rotation.rotateYaw(new Vector3f(0, 0, -1), new Vector3f()));
                    p.camYawSet = true;
                }
                // camera anchor, mannequins and hidden body (PassengerSeatView), the camera is attached to the anchor.
                PassengerSeatView.sync(store, p, new PassengerSeatView.Ctx(flight.balloonUuid, flight.balloonRef, flight.observerRef,
                        flight.dual, flight.pilotUuid, attachOffset(flight.kind, p.seatLocal), seatWorld, flight.seatViews,
                        balloonView(flight)), now);
                PassengerCamera.safetyTeleport(store, p, seatWorld);
                continue;
            }
            if (now - p.boardedMs < PASSENGER_GRACE_MS) {
                continue;
            }
            if (p.mode == BalloonFlight.PassengerMode.MOUNT) {
                MountedComponent mc = store.getComponent(p.ref, MountedComponent.getComponentType());
                if (mc != null && mountEntity(flight).equals(mc.getMountedToEntity())) {
                    continue;
                }
                if (now - p.lastActionMs < PASSENGER_ACTION_INTERVAL_MS) {
                    continue;
                }
                p.lastActionMs = now;
                if (now - p.lossWindowMs > PASSENGER_LOSS_WINDOW_MS) {
                    p.lossWindowMs = now;
                    p.losses = 0;
                }
                p.losses++;
                boolean fallBack = p.losses > PASSENGER_MAX_LOSSES;
                if (fallBack) {
                    p.mode = BalloonFlight.PassengerMode.TELEPORT;
                    LOGGER.at(Level.WARNING).log("Passenger %s: mount lost %d times, falling back to teleport", p.name, p.losses);
                }
                world.execute(() -> {
                    if (flights.get(flight.pilotUuid) != flight || !flight.passengers.contains(p) || !p.ref.isValid()) {
                        return;
                    }
                    if (p.mode == BalloonFlight.PassengerMode.TELEPORT) {
                        setPassengerHover(store, p, true);
                    } else {
                        mountPassenger(store, flight, p);
                    }
                });
            } else if (p.mode == BalloonFlight.PassengerMode.FOLLOW) {
                followPassenger(store, world, flight, p, now);
            } else {
                TransformComponent pt = store.getComponent(p.ref, TransformComponent.getComponentType());
                if (pt == null || now - p.lastActionMs < PASSENGER_TELEPORT_INTERVAL_MS) {
                    continue;
                }
                Vector3d target = prefabPoint(flight.entityPos, flight.rotation, p.seatLocal);
                if (pt.getPosition().distance(target) <= PASSENGER_TELEPORT_DISTANCE) {
                    continue;
                }
                p.lastActionMs = now;
                Rotation3f look = new Rotation3f(pt.getRotation());
                world.execute(() -> {
                    if (flights.get(flight.pilotUuid) == flight && flight.passengers.contains(p) && p.ref.isValid()) {
                        store.putComponent(p.ref, Teleport.getComponentType(), Teleport.createForPlayer(target, look));
                    }
                });
            }
        }
    }

    /**
     * Point where a passenger is placed on the balloon put back at this origin: the free cell next to their seat,
     * towards the centre of the gondola (the seats are at the corners, the chests in the middle of the sides, the
     * pivot column is free), a little above the floor.
     */
    private static Vector3d landingSpot(Deployables.Kind kind, Vector3i origin, Rotation rotation, Vector3i seatBlock) {
        float x = seatBlock.x - Integer.signum(seatBlock.x - Math.round(pivot(kind).x)) * 0.75f;
        Vector3d logical = new Vector3d(origin.x + 0.5, origin.y, origin.z + 0.5);
        return prefabPoint(logical, rotation, new Vector3f(x, seatBlock.y + LANDING_LIFT, seatBlock.z));
    }

    /** Landing: dismounts the passengers and places them next to their seat (called by finishFlight, never throws). */
    private void disembarkPassengers(Store<EntityStore> store, BalloonFlight flight, Vector3i origin, Rotation rotation) {
        for (BalloonFlight.Passenger p : flight.passengers) {
            try {
                if (!p.ref.isValid()) {
                    continue;
                }
                MountUtil.unseat(store, p.ref);
                clearPose(store, p);
                setPassengerHover(store, p, false);
                TransformComponent pt = store.getComponent(p.ref, TransformComponent.getComponentType());
                Rotation3f look = pt != null ? new Rotation3f(pt.getRotation()) : new Rotation3f();
                Vector3d spot = landingSpot(flight.kind, origin, rotation, p.seatBlock);
                if (pt != null) {
                    pt.setPosition(spot); // also now: a deferred teleport can be lost at a server shutdown
                }
                if (p.mode == BalloonFlight.PassengerMode.CAMERA) {
                    flight.world.execute(() -> { // the camera was reset above, the teleport goes out one tick later
                        if (p.ref.isValid()) {
                            store.putComponent(p.ref, Teleport.getComponentType(), Teleport.createForPlayer(spot, look));
                        }
                    });
                } else {
                    store.putComponent(p.ref, Teleport.getComponentType(), Teleport.createForPlayer(spot, look));
                }
                PlayerRef pr = store.getComponent(p.ref, PlayerRef.getComponentType());
                if (pr != null) {
                    pr.sendMessage(Texts.t(flight.takeOver ? "pilotDiedTakeOver" : "landedStandUp"));
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Passenger %s not dismounted cleanly", p.name);
                Telemetry.error("balloon.passenger", e, Telemetry.kindId(flight.kind), tphase(flight));
            }
        }
        flight.passengers.clear();
    }

    private final Map<String, Long> nextProtectionSweep = new ConcurrentHashMap<>();

    /**
     * Safety net of the passenger protection, at most once a second per world: every protected player of this world who is
     * aboard no flight (balloon passengers, seated dry-descent pilots, airship riders) is released. Never throws.
     */
    void sweepProtection(Store<EntityStore> store, World world) {
        try {
            long now = System.currentTimeMillis();
            Long next = nextProtectionSweep.get(world.getName());
            if (next != null && now < next) {
                return;
            }
            nextProtectionSweep.put(world.getName(), now + 1000);
            Set<Ref<EntityStore>> aboard = new HashSet<>();
            for (BalloonFlight f : flights.values()) {
                if (f.world == world) {
                    for (BalloonFlight.Passenger p : f.passengers) {
                        aboard.add(p.ref);
                    }
                }
            }
            for (AirshipFlight f : AirshipManager.get().flights()) {
                if (f.world == world) {
                    for (AirshipPassengers.Rider r : f.riders) {
                        aboard.add(r.p.ref);
                    }
                }
            }
            PassengerProtection.sweep(store, world, aboard);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Passenger protection sweep failed");
            Telemetry.error("balloon.passenger", e, null, null);
        }
    }

    /** Diagnostic text about the passengers of a flight. */
    private String passengersDebug(Store<EntityStore> store, BalloonFlight f) {
        if (f.passengers.isEmpty()) {
            return "none";
        }
        StringBuilder sb = new StringBuilder();
        for (BalloonFlight.Passenger p : f.passengers) {
            MountedComponent mc = p.ref.isValid() ? store.getComponent(p.ref, MountedComponent.getComponentType()) : null;
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(p.name).append(p.seat < 0 ? " seated at the pivot" : " seat " + (p.seat + 1)).append(" ").append(p.mode)
                    .append(p.mode == BalloonFlight.PassengerMode.FOLLOW ? (p.velActive ? " (velocity sent)" : " (idle)") : "")
                    .append(p.mode == BalloonFlight.PassengerMode.MOUNT ? (mc != null && f.balloonRef != null
                            && mountEntity(f).equals(mc.getMountedToEntity()) ? " mounted" : " NOT mounted") : "")
                    .append(" losses ").append(p.losses).append(" pose ").append(p.pose.describe())
                    .append(p.mode == BalloonFlight.PassengerMode.CAMERA ? " " + PassengerSeatView.describe(p) : "")
                    .append(" protected ").append(PassengerProtection.isProtected(p.ref) ? "yes" : "no")
                    .append(", intangible by mod ").append(PassengerProtection.addedByMod(p.ref) ? "yes" : "no");
            MovementStatesComponent msc = p.ref.isValid()
                    ? store.getComponent(p.ref, MovementStatesComponent.getComponentType()) : null;
            if (msc != null && msc.getMovementStates() != null) {
                sb.append(" (sitting=").append(msc.getMovementStates().sitting)
                        .append(" mounting=").append(msc.getMovementStates().mounting).append(")");
            }
        }
        return sb.toString();
    }

    /**
     * A player disconnects (PlayerDisconnectEvent, before their removal from the world): if it is the pilot, the
     * balloon is placed and its passengers put down (finishFlight). If it is a passenger, they are dismounted and their
     * saved position is set on the ground under the balloon: otherwise they would be saved in the air and would fall
     * on reconnection.
     */
    void onPlayerGone(UUID uuid) {
        onPilotGone(uuid);
        for (BalloonFlight f : new ArrayList<>(flights.values())) {
            for (BalloonFlight.Passenger p : f.passengers) {
                if (!p.uuid.equals(uuid)) {
                    continue;
                }
                boolean ok = runOnWorld(f.world, () -> dropPassenger(f, p), LAND_WAIT_MS);
                if (!ok) {
                    LOGGER.at(Level.WARNING).log("Passenger %s left: dismount failed", p.name);
                }
            }
        }
    }

    /**
     * boarding points (the departure platform) where the passengers of a transit flight that ends early are put back, see
     * TransitAutopilot.returnStation. Null if there is no station at all (the caller puts them on the ground).
     */
    static List<Vector3d> transitReturnPoints(World world, String from, String to, Vector3d here) {
        return transitReturnPoints(world, from, to, here, List.of(), 0);
    }

    /**
     * Same, for a flight that was to fly over stations: the set-down station is the last one flown over still in the network
     * (StationRoutes.resumeStation), else the departure, and the usual fallbacks apply from there.
     */
    static List<Vector3d> transitReturnPoints(World world, String from, String to, Vector3d here, List<Vector3i> via, int viaIndex) {
        TransitNetwork net = TransitNetwork.get();
        if (!via.isEmpty()) {
            TransitNetwork.Station dep = net.byName(world.getName(), from);
            Vector3i o = StationRoutes.resumeStation(via, viaIndex, dep != null ? dep.origin : null, c -> {
                TransitNetwork.Station x = net.at(world.getName(), c);
                return x != null && x.inNetwork();
            });
            TransitNetwork.Station set = o != null ? net.at(world.getName(), o) : null;
            if (set != null) {
                from = set.name;
            }
        }
        TransitNetwork.Station st = TransitAutopilot.returnStation(TransitNetwork.get().stations(world.getName(), Deployables.STATION_KIND), from, to, here);
        if (st == null) {
            return null;
        }
        return TransitAutopilot.boardingPoints(world, st);
    }

    private void dropPassenger(BalloonFlight f, BalloonFlight.Passenger p) {
        f.passengers.remove(p);
        if (f.transit != null) {
            FuelHud.hide(p.uuid);
        }
        if (!p.ref.isValid()) {
            // An invalid ref still must not leave the voyage without a captain.
            captainLeft(f.world.getEntityStore().getStore(), f, p.uuid, null);
            return;
        }
        if (f.transit != null) {
            dropTransitPassenger(f, p);
            return;
        }
        Store<EntityStore> store = f.world.getEntityStore().getStore();
        MountUtil.unseat(store, p.ref);
        clearPose(store, p);
        try {
            setPassengerHover(store, p, false);
        } catch (RuntimeException e) {
            // The player is leaving: flight settings will be restored on their next connection.
        }
        captainLeft(store, f, p.uuid, p.ref);
        TransformComponent t = store.getComponent(p.ref, TransformComponent.getComponentType());
        if (t != null) {
            // back where they boarded (the seated pilot of a dry descent has no boarding position and stays with the balloon).
            Vector3d back = p.boardPos;
            t.setPosition(groundBelow(f.world, back != null ? back : prefabPoint(f.entityPos, f.rotation, p.seatLocal)));
        }
    }

    /**
     * Passenger of a transit flight who disconnects: dismounted, and their saved position (and a stranded entry, applied when they arrive
     * in the world) is a boarding point of the DEPARTURE station (quitting must not skip the trip), else the nearest other station,
     * else the destination if it is the only one left. No station left: the ground below.
     */
    private void dropTransitPassenger(BalloonFlight f, BalloonFlight.Passenger p) {
        Store<EntityStore> store = f.world.getEntityStore().getStore();
        MountUtil.unseat(store, p.ref);
        clearPose(store, p);
        try {
            setPassengerHover(store, p, false);
        } catch (RuntimeException e) {
            // The player is leaving: flight settings will be restored on their next connection.
        }
        List<Vector3d> pts = transitReturnPoints(f.world, f.transit.from, f.transit.to, f.entityPos);
        Vector3d spot;
        if (pts != null) {
            spot = pts.get(Math.floorMod(p.seat, pts.size()));
        } else {
            spot = groundBelow(f.world, prefabPoint(f.entityPos, f.rotation, p.seatLocal));
        }
        TransformComponent t = store.getComponent(p.ref, TransformComponent.getComponentType());
        if (t != null) {
            t.setPosition(spot);
        }
        BalloonResume.writeStranded(p.uuid, f.world.getName(), spot.x, spot.y, spot.z);
    }

    /**
     * First solid block or first liquid surface under this point (1 block above), or the point itself
     * if there is none. A player placed above water falls into it and swims, instead of being placed on the bottom.
     */
    static Vector3d groundBelow(World world, Vector3d from) {
        int x = (int) Math.floor(from.x);
        int z = (int) Math.floor(from.z);
        int top = Math.min((int) Math.floor(from.y), WORLD_MAX_Y);
        SectionReader reader = new SectionReader(world.getChunkStore());
        // stays inside the height range (below it, blocksBalloon is true everywhere): without ground, the point itself.
        for (int y = top; y > top - 512 && y >= ChunkUtil.MIN_Y; y--) {
            if (blocksBalloon(reader, x, y, z)) {
                return new Vector3d(from.x, y + 1.05, from.z);
            }
        }
        return new Vector3d(from);
    }

    /**
     * Resume after a stop in flight: the passengers in the file are placed next to their seat. Connected, they
     * are teleported. Offline, their position is noted and applied on their next arrival (onPlayerAdded).
     */
    private void restoreStrandedPassengers(World world, Store<EntityStore> store, BalloonResume.Record rec) {
        for (BalloonResume.Seated sp : rec.passengers()) {
            try {
                Vector3d spot = landingSpot(rec.kind(), rec.origin(), rec.rotation(), new Vector3i(sp.x(), sp.y(), sp.z()));
                Ref<EntityStore> online = null;
                for (PlayerRef pr : world.getPlayerRefs()) {
                    if (pr.getUuid().equals(sp.uuid()) && pr.getReference() != null && pr.getReference().isValid()) {
                        online = pr.getReference();
                    }
                }
                if (online != null) {
                    MountUtil.unseat(store, online);
                    clearSittingFlag(store, online);
                    PassengerProtection.clearStale(store, online); // the registry did not survive the restart
                    TransformComponent pt = store.getComponent(online, TransformComponent.getComponentType());
                    Rotation3f look = pt != null ? new Rotation3f(pt.getRotation()) : new Rotation3f();
                    store.putComponent(online, Teleport.getComponentType(), Teleport.createForPlayer(spot, look));
                } else {
                    BalloonResume.writeStranded(sp.uuid(), world.getName(), spot.x, spot.y, spot.z);
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Passenger %s of the resume not landed again", sp.uuid());
                Telemetry.error("balloon.recover", e, Telemetry.kindId(rec.kind()), null);
            }
        }
    }

    /** A player arrives in a world: if they were left in the air on a resumed flight, they are placed on the balloon. */
    void onPlayerAdded(Holder<EntityStore> holder, World world) {
        try {
            PlayerRef pr = holder.getComponent(PlayerRef.getComponentType());
            if (pr == null) {
                return;
            }
            // a marker the mod placed and could not remove (world change, crash) is removed on every arrival.
            PassengerProtection.clearOnArrival(holder, pr.getUuid());
            CaptainMap.removeAll(holder); // a captain's map left by a crash
            LegacyCamps.onArrival(pr.getUuid());
            LegacyCamps.convertInventory(holder); // old tent crates become packs, before the pack upgrade and the back view
            CampUpgrade.onArrival(holder, pr.getUuid()); // a finished camp pack upgrade whose contents were not put on the new pack
            BalloonResume.Stranded st = BalloonResume.takeStranded(pr.getUuid(), world.getName());
            if (st == null) {
                return;
            }
            TransformComponent t = holder.getComponent(TransformComponent.getComponentType());
            if (t != null) {
                t.setPosition(new Vector3d(st.x(), st.y(), st.z()));
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Putting the arrived passenger back failed");
            Telemetry.error("balloon.passenger", e, null, null);
        }
    }

    // ------------------------------------------------------------------ hovering in the air

    /** Placed balloon recognised around a burner, with its monitoring state. */
    private static final class Hover {
        /** Origin and rotation of the prefab, null if the burner does not belong to a recognised balloon. */
        Vector3i origin;
        Rotation rotation;
        /** Balloon type recognised. */
        Deployables.Kind kind;
        /** Shape as it stands in the world (transport balloon: lowered cage and lengthened chain), for the "in the air" test. */
        StructureShape actual;
        long validatedMs;
        long nextRetryMs;
        long lastSaveMs;
        /** Players whose fuel window this balloon shows (the players in the gondola). */
        final Set<UUID> fuelShown = new HashSet<>();
    }

    /** A player in the gondola, with their distance to the pivot. */
    record Occupant(PlayerRef player, Ref<EntityStore> ref, double distance, Vector3d pos) {
        /** Occupant without a known boarding position (the captain's chair rider, who stays with the vehicle). */
        Occupant(PlayerRef player, Ref<EntityStore> ref, double distance) {
            this(player, ref, distance, null);
        }
    }

    private final Map<String, Hover> hovers = new ConcurrentHashMap<>();

    /**
     * Monitoring of a placed balloon, called by BurnerFlameSystem at most once per second per
     * burner, on the world thread. dtSeconds: time elapsed since the previous call (0 on the first, capped).
     *
     * Design choice: no list of balloons to save and reload. The burner is a
     * block saved with its chunk and BurnerFlameSystem sees it as soon as its chunk is loaded: after a
     * restart the monitoring resumes by itself, and a balloon whose chunk is unloaded burns
     * nothing (it is frozen, like everything else). The price: on every pass, the balloon is recognised (every
     * HOVER_REVALIDATE_MS) and its "in the air" test goes through its blocks (about 4,000 block reads).
     *
     * In the air (the GROUND_MARGIN_CELLS cells below it are free): the fuel of the bench in place burns
     * (BurnerFuel.burnLive), the flame stays lit through the BurnerFlameSystem rule (On state as long as
     * fuel remains). On the ground, nothing burns. When there is no fuel left, the balloon goes back to
     * flight (startDryDescent) and descends to the ground.
     */
    void hoverTick(World world, Vector3i burnerPos, double dtSeconds) {
        if (!pendingRestores.isEmpty() || !pendingCargos.isEmpty()) {
            // A landing has just taken place and its contents are not put back yet: wait.
            return;
        }
        ProcessingBenchBlock bench = BurnerFuel.live(world, burnerPos);
        if (bench == null) {
            return;
        }
        long now = System.currentTimeMillis();
        String key = world.getName() + ":" + burnerPos.x + "," + burnerPos.y + "," + burnerPos.z;
        Hover h = hovers.get(key);
        if (h == null || now - h.validatedMs > HOVER_REVALIDATE_MS) {
            if (h == null) {
                h = new Hover();
                hovers.put(key, h);
            }
            h.validatedMs = now;
            h.origin = null;
            h.kind = null;
            Found f = locate(world, burnerPos);
            if (f != null) {
                h.origin = f.origin();
                h.rotation = f.rotation();
                h.kind = f.kind();
                h.actual = shapeOfFound(world, f);
            }
        }
        if (h.origin == null) {
            return; // burner alone, balloon too damaged or chunks not loaded: nothing to monitor
        }
        StructureShape s = h.kind.shapeOrNull();
        if (s == null) {
            return;
        }
        if (!isInAir(world, s, h.actual != null ? h.actual : s, h.origin, h.rotation)) {
            hideHoverFuel(h);
            return; // on the ground: nothing burns
        }
        if (now < h.nextRetryMs) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (dtSeconds > 0 && BurnerFuel.hasFuel(bench)) {
            List<ItemStack> overflow = BurnerFuel.burnLive(bench, dtSeconds);
            dropItems(store, overflow, burnerPos);
            if (now - h.lastSaveMs >= HOVER_SAVE_MS) {
                h.lastSaveMs = now;
                markChunkDirty(world, burnerPos);
            }
        }
        boolean fuelled = BurnerFuel.hasFuel(bench);
        double left = fuelled ? BurnerFuel.remainingSeconds(bench) : 0;
        int items = fuelled ? BurnerFuel.fuelItems(bench) : 0;
        try {
            // the players in the gondola see the fuel window, those who left it lose it (dry: until the descent takes over)
            Set<UUID> inside = new HashSet<>();
            for (Occupant o : nacelleOccupants(world, store, h.kind, h.origin, h.rotation)) {
                inside.add(o.player().getUuid());
                if (fuelled) {
                    FuelHud.show(store, o.player(), FuelHud.Vehicle.BALLOON, left, items);
                } else {
                    FuelHud.showDry(store, o.player(), FuelHud.Vehicle.BALLOON);
                }
            }
            for (UUID id : h.fuelShown) {
                if (!inside.contains(id)) {
                    FuelHud.hide(id);
                }
            }
            h.fuelShown.clear();
            h.fuelShown.addAll(inside);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Fuel window of the hovering balloon: update failed");
            Telemetry.error("balloon.hover", e, Telemetry.kindId(h.kind), null);
        }
        if (!fuelled) {
            h.nextRetryMs = now + HOVER_RETRY_MS;
            startDryDescent(world, store, s, h, bench);
        }
    }

    /** Removes the fuel window of every player the hovering balloon showed it to. */
    private static void hideHoverFuel(Hover h) {
        for (UUID id : h.fuelShown) {
            FuelHud.hide(id);
        }
        h.fuelShown.clear();
    }

    /** Interval of the transit time window (the window goes stale after FuelHud.STALE_MS). */
    private static final long TRANSIT_HUD_INTERVAL_MS = 1000;

    static String durationText(double seconds) {
        long left = Math.round(Math.ceil(seconds));
        return left >= 60 ? (left / 60) + " min " + (left % 60) + " s" : left + " s";
    }

    /**
     * Looks for the type, rotation and origin of the prefab whose burner is at this position (at least MATCH_RATIO of the blocks
     * in place, the best match among the balloon types). A type whose chunks are not all loaded is skipped.
     */
    private Found locate(World world, Vector3i burnerPos) {
        Found best = null;
        for (Deployables.Kind kind : Deployables.BALLOONS) {
            StructureShape s = kind.shapeOrNull();
            if (s == null || !allChunksLoaded(world, s, burnerPos)) {
                continue;
            }
            for (Rotation r : Rotation.VALUES) {
                Vector3i origin = new Vector3i(burnerPos).sub(s.burner().rotated(r));
                double ratio = matchRatioRegistered(world, kind, s, origin, r);
                if (ratio >= MATCH_RATIO && (best == null || ratio > best.ratio)) {
                    best = new Found(kind, origin, r, ratio);
                }
            }
        }
        return best;
    }

    /** True if all the chunk sections covered by the balloon (around the burner, all rotations) are loaded. */
    private static boolean allChunksLoaded(World world, StructureShape s, Vector3i burnerPos) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (StructureShape.Cell c : s.cells()) {
            int dx = c.x() - s.burner().x();
            int dz = c.z() - s.burner().z();
            int r = Math.max(Math.abs(dx), Math.abs(dz));
            minX = Math.min(minX, burnerPos.x - r);
            maxX = Math.max(maxX, burnerPos.x + r);
            minZ = Math.min(minZ, burnerPos.z - r);
            maxZ = Math.max(maxZ, burnerPos.z + r);
            int y = burnerPos.y + (c.y() - s.burner().y());
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        return SectionBlocks.sectionsLoaded(world.getChunkStore(), minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * True if the balloon placed at this origin is in the air: the GROUND_MARGIN_CELLS cells below it are
     * free (no solid block, ignoring its own blocks).
     */
    static boolean isInAir(World world, StructureShape s, Vector3i origin, Rotation rotation) {
        return isInAir(world, s, s, origin, rotation);
    }

    /**
     * Same, with the blocks of the structure as they stand in the world (actual). The transport balloon with its cage lowered
     * counted as landed: its lengthened chain (Deco_Iron_Chain_Small, solid) under the raised cage of the prefab shape was not one
     * of its own blocks, so a cage lowered did not burn fuel.
     */
    static boolean isInAir(World world, StructureShape s, StructureShape actual, Vector3i origin, Rotation rotation) {
        java.util.Set<Vector3i> own = new HashSet<>();
        for (StructureShape.Cell c : actual.cells()) {
            own.add(c.rotated(rotation).add(origin));
        }
        for (StructureShape.Cell c : s.cells()) {
            own.add(c.rotated(rotation).add(origin));
        }
        // flight cells start flightBottomGap cells higher than the bottom of the prefab (the unfolded
        // ladder hangs below). The margin grows by the same amount: the ground under the placed ladder is reached, a
        // lone ladder touching a slope does not make the balloon look landed.
        int margin = GROUND_MARGIN_CELLS + s.flightBottomGap();
        for (int d = 1; d <= margin; d++) {
            if (collides(world, s, new Vector3i(origin).add(0, -d, 0), rotation, own)) {
                return false;
            }
        }
        return true;
    }

    private static void markChunkDirty(World world, Vector3i p) {
        try {
            WorldChunk chunk = world.getChunkStore().getChunkComponent(
                    ChunkUtil.indexChunk(ChunkUtil.chunkCoordinate(p.x), ChunkUtil.chunkCoordinate(p.z)), WorldChunk.getComponentType());
            if (chunk != null) {
                chunk.markNeedsSaving();
            }
        } catch (RuntimeException e) {
            // No effect on the flight: the burner contents will be saved at the next normal save.
        }
    }

    /** True if the position is inside the gondola box of the balloon placed at this origin and rotation. */
    static boolean inNacelle(Deployables.Kind kind, Vector3i origin, Rotation rotation, Vector3d pos) {
        Vector3f nMin = kind.balloon.nacelleMin;
        Vector3f nMax = kind.balloon.nacelleMax;
        Rotation back = Rotation.None.subtract(rotation);
        Vector3f local = back.rotateYaw(new Vector3f((float) (pos.x - origin.x - 0.5), (float) (pos.y - origin.y), (float) (pos.z - origin.z - 0.5)),
                new Vector3f());
        return local.x >= nMin.x && local.x <= nMax.x && local.y >= nMin.y && local.y <= nMax.y && local.z >= nMin.z && local.z <= nMax.z;
    }

    /**
     * Players whose feet are in the gondola of the balloon placed at this origin, the closest to the
     * pivot first. To be called on the world thread. Used to choose the pilot of a dry descent and, for
     * to find the passengers.
     */
    List<Occupant> nacelleOccupants(World world, Store<EntityStore> store, Deployables.Kind kind, Vector3i origin, Rotation rotation) {
        Vector3f nMin = kind.balloon.nacelleMin;
        Vector3f nMax = kind.balloon.nacelleMax;
        Vector3f pv = pivot(kind);
        Vector3d logical = new Vector3d(origin.x + 0.5, origin.y, origin.z + 0.5);
        Rotation back = Rotation.None.subtract(rotation);
        List<Occupant> list = new ArrayList<>();
        for (PlayerRef p : world.getPlayerRefs()) {
            Ref<EntityStore> ref = p.getReference();
            if (ref == null || !ref.isValid() || isDead(store, ref)) {
                continue; // a dead player (body left in the gondola) is neither pilot nor passenger
            }
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t == null) {
                continue;
            }
            Vector3d pos = t.getPosition();
            Vector3f local = back.rotateYaw(
                    new Vector3f((float) (pos.x - logical.x), (float) (pos.y - logical.y), (float) (pos.z - logical.z)),
                    new Vector3f());
            if (local.x < nMin.x || local.x > nMax.x || local.y < nMin.y || local.y > nMax.y
                    || local.z < nMin.z || local.z > nMax.z) {
                continue;
            }
            list.add(new Occupant(p, ref, local.distance(pv), new Vector3d(pos)));
        }
        list.sort(Comparator.comparingDouble(Occupant::distance));
        return list;
    }

    /**
     * No more fuel in the air: the balloon goes back to flight and descends to the ground, where it is
     * placed back as blocks (finishFlight). The player closest to the pivot in the gondola becomes the pilot
     * out of fuel (same descent as the dry burner in flight). With no player, the entity is mounted on nobody
     * and the server moves it (tickDriven). The burner and chest contents are kept as at take-off.
     */
    private void startDryDescent(World world, Store<EntityStore> store, StructureShape s, Hover h, ProcessingBenchBlock bench) {
        // transport balloon whose cage is lowered and rests on the ground: the cage stays, the balloon comes down to it.
        int groundCage = 0;
        if (TransportCage.isTransport(h.kind) && h.kind.balloon.groundModelId != null
                && ModelAsset.getAssetMap().getAsset(h.kind.balloon.groundModelId + UNLIT_MODEL_SUFFIX) != null) {
            groundCage = TransportCage.groundDescent(world, h.kind, h.origin, h.rotation);
            if (groundCage < 0) {
                return; // side not closable yet: next try in HOVER_RETRY_MS
            }
        }
        // transport balloon with its cage lowered or open: raised in one go and closed before the blocks are taken off.
        if (groundCage == 0 && !TransportCage.raiseForDescent(world, h.kind, h.origin, h.rotation)) {
            return;
        }
        List<Occupant> occupants = nacelleOccupants(world, store, h.kind, h.origin, h.rotation);
        Occupant pilot = occupants.isEmpty() ? null : occupants.get(0);
        // the other players become seated passengers. There is no refusal here (the balloon must
        // descend): if there are more people than seats, the seats are shared (assignSeats, dry true).
        List<Occupant> others = pilot != null ? new ArrayList<>(occupants.subList(1, occupants.size())) : new ArrayList<>();
        Found found = new Found(h.kind, new Vector3i(h.origin), h.rotation, 0);
        Message error = launch(store, world, s, found, bench,
                pilot != null ? pilot.ref() : null, pilot != null ? pilot.player() : null, true, others, groundCage);
        if (error != null && pilot != null) {
            LOGGER.at(Level.WARNING).log("Dry descent with pilot failed (%s), trying without pilot", error.getMessageId());
            pilot = null;
            // Without a pilot, all players in the gondola are passengers (the entity is moved by the server).
            error = launch(store, world, s, found, bench, null, null, true, occupants, groundCage);
        }
        if (error != null) {
            LOGGER.at(Level.WARNING).log("Dry descent failed at %s: %s", h.origin, error.getMessageId());
        }
    }

    /**
     * Automatic descent (without pilot, or with a seated pilot): the server lowers the entity by
     * flight.descentSpeed blocks per second on every tick, the client interpolates. flight.lastCheckedOrigin is the
     * last origin without collision, flight.entityPos.y the continuous height. As soon as the height drops below the current
     * cell, the cell below is tested (flight cells, folded ladder): if free, it becomes the current cell
     * (several cells in a row if the tick is long). If occupied, the entity is stopped exactly on the current cell
     * (no visible jump) and the balloon is placed back as blocks there, only at that moment. No other placement on
     * the way: the "in the air" resume only looks at blocks, there are none during the flight. If the
     * occupants' lost mount forces a fallback, updatePassengers handles it.
     */
    private void tickDriven(Store<EntityStore> store, World world, StructureShape s, BalloonFlight flight, long now) {
        TransformComponent balloonTransform = store.getComponent(flight.balloonRef, TransformComponent.getComponentType());
        if (balloonTransform == null) {
            return;
        }
        // Transit: the autopilot moves the balloon, except during APPROACH (ordinary descent onto the pad, below).
        if (flight.transit != null && flight.transit.phase != TransitFlight.Phase.APPROACH) {
            if (now - flight.lastResumeMs >= RESUME_WRITE_INTERVAL_MS) {
                flight.lastResumeMs = now;
                BalloonResume.write(flight, flight.currentOrigin(), false); // passengers and destination only
            }
            TransitAutopilot.step(store, world, s, flight, now);
            if (now >= flight.transit.hudNextMs && !flight.stopping) {
                transitHud(store, world, flight, now);
            }
            return;
        }
        if (now - flight.lastResumeMs >= RESUME_WRITE_INTERVAL_MS) {
            flight.lastResumeMs = now;
            BalloonResume.write(flight, flight.currentOrigin(), false);
        }
        if (flight.voyage != null) {
            // NPC pilot voyage: flown by BalloonVoyage (fuel, climb, cruise, descent, landing).
            BalloonVoyage.step(store, world, s, flight, now);
            return;
        }
        double dt = Math.min((now - flight.lastDescentMs) / 1000.0, MAX_DESCENT_DT);
        flight.lastDescentMs = now;
        double y = flight.entityPos.y - flight.descentSpeed * dt;
        int cell = flight.lastCheckedOrigin.y;
        while (y < cell) {
            Vector3i next = new Vector3i(flight.lastCheckedOrigin).add(0, -1, 0);
            // onto a cage left on the ground the descent also ends exactly at the cage (target origin), never below it.
            if ((flight.groundCage > 0 && next.y < flight.targetY())
                    || collision(world, s, next, flight.rotation, flight.transit != null) != null) {
                flight.stopping = true;
                flight.entityPos.y = cell;
                balloonTransform.setPosition(displayPosition(flight.kind, flight.entityPos, flight.rotation));
                Vector3i origin = new Vector3i(flight.lastCheckedOrigin);
                world.execute(() -> {
                    if (flights.get(flight.pilotUuid) != flight) {
                        return;
                    }
                    PlayerRef player = !flight.pilotless() && flight.pilotRef.isValid()
                            ? store.getComponent(flight.pilotRef, PlayerRef.getComponentType()) : null;
                    finishFlight(store, flight, origin);
                    if (player != null) {
                        player.sendMessage(Texts.t("fuel.dryLanded"));
                    }
                });
                return;
            }
            flight.lastCheckedOrigin.set(next);
            cell = next.y;
        }
        flight.entityPos.y = y;
        balloonTransform.setPosition(displayPosition(flight.kind, flight.entityPos, flight.rotation));
        VehicleParts.sync(store, flight.parts, flight.balloonRef, flight.observerRef);
        faceCrew(store, flight);
        AirshipCrew.syncMannequin(store, flight.crewMan, now);
        BalloonLights.follow(store, flight);
        CageAnimals.follow(store, flight);
    }

    // ------------------------------------------------------------------ fuel and flame

    /** Burner contents to put back into a placed block whose component does not exist yet. */
    private static final class PendingRestore {
        final World world;
        final Vector3i burnerPos;
        final BurnerFuel fuel;
        final long deadlineMs;
        volatile boolean scheduled;

        PendingRestore(World world, Vector3i burnerPos, BurnerFuel fuel, long deadlineMs) {
            this.world = world;
            this.burnerPos = burnerPos;
            this.fuel = fuel;
            this.deadlineMs = deadlineMs;
        }
    }

    private final ConcurrentLinkedQueue<PendingRestore> pendingRestores = new ConcurrentLinkedQueue<>();

    /** Chest contents to put back into placed containers whose component does not exist yet. */
    private static final class PendingCargo {
        final World world;
        final Vector3i origin;
        final Rotation rotation;
        final BalloonCargo cargo;
        final long deadlineMs;
        volatile boolean scheduled;

        PendingCargo(World world, Vector3i origin, Rotation rotation, BalloonCargo cargo, long deadlineMs) {
            this.world = world;
            this.origin = origin;
            this.rotation = rotation;
            this.cargo = cargo;
            this.deadlineMs = deadlineMs;
        }
    }

    private final ConcurrentLinkedQueue<PendingCargo> pendingCargos = new ConcurrentLinkedQueue<>();

    /**
     * Puts the chest contents back into the placed prefab (same logic as restoreBurner: retry
     * for RESTORE_TIMEOUT_MS if a container does not exist yet, then items dropped on the ground).
     * What does not fit (slot taken, smaller container) is dropped next to the chest, with
     * a warning in the logs.
     */
    void restoreCargo(World world, Store<EntityStore> store, BalloonCargo cargo, Vector3i origin, Rotation rotation) {
        if (cargo == null || cargo.isEmpty()) {
            return;
        }
        Vector3i dropPos = cargo.firstPosition(origin, rotation);
        List<ItemStack> left = cargo.putInto(world, origin, rotation, false);
        if (!left.isEmpty()) {
            LOGGER.at(Level.WARNING).log("%d chest stacks with no room, dropped at %s", left.size(), dropPos);
        }
        dropItems(store, left, dropPos);
        if (!cargo.isEmpty()) {
            pendingCargos.add(new PendingCargo(world, new Vector3i(origin), rotation, cargo, System.currentTimeMillis() + RESTORE_TIMEOUT_MS));
        }
    }

    private void retryCargos(Store<EntityStore> store, World world) {
        for (PendingCargo p : pendingCargos) {
            if (p.world != world || p.scheduled) {
                continue;
            }
            p.scheduled = true;
            world.execute(() -> {
                p.scheduled = false;
                boolean last = System.currentTimeMillis() > p.deadlineMs;
                Vector3i dropPos = p.cargo.firstPosition(p.origin, p.rotation);
                List<ItemStack> left = p.cargo.putInto(world, p.origin, p.rotation, last);
                if (last && !left.isEmpty()) {
                    LOGGER.at(Level.WARNING).log("Chest not found or full near %s: contents dropped on the ground", dropPos);
                }
                dropItems(store, left, dropPos);
                if (p.cargo.isEmpty()) {
                    pendingCargos.remove(p);
                }
            });
        }
    }

    /** Fuel level for /orbishorizon balloon debug (diagnostic, in English). */
    static String fuelDebug(BurnerFuel fuel) {
        return durationText(fuel.remainingSeconds()) + " of flight (" + fuel.fuelItems() + " fuel items)";
    }

    /** Fuel burning in flight, fuel window of the pilot and switch to dry. */
    private void updateFuel(Store<EntityStore> store, World world, BalloonFlight flight, long now) {
        BurnerFuel fuel = flight.burner;
        if (fuel == null) {
            return;
        }
        double dt = (now - flight.lastBurnMs) / 1000.0;
        flight.lastBurnMs = now;
        PlayerRef player = store.getComponent(flight.pilotRef, PlayerRef.getComponentType());
        if (flight.dry) {
            FuelHud.showDry(store, player, FuelHud.Vehicle.BALLOON);
            return;
        }
        if (dt <= 0) {
            return;
        }
        fuel.burn(dt);
        double left = fuel.remainingSeconds();
        if (left <= 0) {
            flight.dry = true;
            FuelHud.showDry(store, player, FuelHud.Vehicle.BALLOON);
            world.execute(() -> enterDry(store, flight));
            return;
        }
        FuelHud.show(store, player, FuelHud.Vehicle.BALLOON, left, fuel.fuelItems());
    }

    /** Out-of-fuel window of a dry descent: the pilot, else (pilotless descent) the passengers. Never throws. */
    private static void showDryFuel(Store<EntityStore> store, BalloonFlight flight) {
        try {
            if (!flight.pilotless()) {
                FuelHud.showDry(store, store.getComponent(flight.pilotRef, PlayerRef.getComponentType()), FuelHud.Vehicle.BALLOON);
                return;
            }
            for (BalloonFlight.Passenger p : flight.passengers) {
                if (p.ref.isValid()) {
                    FuelHud.showDry(store, store.getComponent(p.ref, PlayerRef.getComponentType()), FuelHud.Vehicle.BALLOON);
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Dry fuel window: update failed");
            Telemetry.error("balloon.flight", e, Telemetry.kindId(flight.kind), "dry");
        }
    }

    /**
     * Time window of the passengers of a transit flight, at most once a second per flight (the caller tests hudNextMs). Time left in CLIMB
     * and CRUISE, the wait for the quay in HOLD, landing in DESCEND and DROP, nothing otherwise. The stations still to fly over are resolved
     * once per index. Never throws.
     */
    private void transitHud(Store<EntityStore> store, World world, BalloonFlight flight, long now) {
        TransitFlight t = flight.transit;
        t.hudNextMs = now + TRANSIT_HUD_INTERVAL_MS;
        try {
            FuelHud.TransitState state = FuelHud.transitState(t.phase);
            if (state == FuelHud.TransitState.NONE || t.to == null || flight.passengers.isEmpty()) {
                return;
            }
            double seconds = 0;
            if (state == FuelHud.TransitState.TIME) {
                Vector3i dock = t.hudDock(world.getName());
                if (dock == null) {
                    return;
                }
                seconds = TransitAutopilot.remainingSeconds(flight.entityPos.x, flight.entityPos.y, flight.entityPos.z,
                        t.remainingVia(world.getName()), dock.x + 0.5, dock.z + 0.5, dock.y, t.cruiseY, flight.cruiseSpeed,
                        flight.descentSpeed);
            }
            for (BalloonFlight.Passenger p : flight.passengers) {
                if (p.ref.isValid()) {
                    FuelHud.showTransit(store, store.getComponent(p.ref, PlayerRef.getComponentType()), t.to, state, seconds);
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Transit time window: update failed");
            Telemetry.error("fuel.hud", e, Telemetry.kindId(flight.kind), tphase(flight));
        }
    }

    /** Removes the fuel window of the pilot and of the passengers (end of the flight). Never throws. */
    private static void hideFuel(BalloonFlight flight) {
        FuelHud.hide(flight.pilotUuid);
        for (BalloonFlight.Passenger p : flight.passengers) {
            FuelHud.hide(p.uuid);
        }
    }

    /** Measures the pilot's vertical speed and sets the boosted flame. */
    private void updateBoost(Store<EntityStore> store, World world, BalloonFlight flight, double y, long now) {
        if (flight.boostUnavailable) {
            return;
        }
        if (now - flight.takeoffMs < BOOST_START_DELAY_MS || now < flight.teleportUntilMs) {
            flight.sampleMs = 0;
            return;
        }
        if (flight.sampleMs == 0) {
            flight.sampleY = y;
            flight.sampleMs = now;
            return;
        }
        long dt = now - flight.sampleMs;
        if (dt < BOOST_SAMPLE_MS) {
            return;
        }
        double vy = (y - flight.sampleY) / (dt / 1000.0);
        flight.sampleY = y;
        flight.sampleMs = now;
        boolean want;
        if (!flight.boost) {
            want = vy > BOOST_ON_SPEED;
        } else {
            want = !(vy < BOOST_OFF_SPEED && now - flight.boostSinceMs >= BOOST_MIN_MS);
        }
        if (want == flight.boost) {
            return;
        }
        flight.boost = want;
        flight.boostSinceMs = now;
        world.execute(() -> {
            if (flights.get(flight.pilotUuid) == flight && !flight.dry && !flight.stopping && flight.boost == want) {
                setBalloonBoost(store, flight, want);
            }
        });
    }

    /** Replaces the entity's model with the version with or without boosted flame. */
    void setBalloonBoost(Store<EntityStore> store, BalloonFlight flight, boolean boost) {
        if (flight.balloonRef == null || !flight.balloonRef.isValid() || flight.modelId == null) {
            return;
        }
        String id = boost ? flight.modelId + BOOST_MODEL_SUFFIX : flight.modelId;
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(id);
        if (asset == null) {
            flight.boost = false;
            flight.boostUnavailable = true;
            LOGGER.at(Level.WARNING).log("Model %s not found: no boosted flame", id);
            return;
        }
        VehicleView.putModel(store, flight.balloonRef, flight.observerRef, asset); // both entities
        // the burner light follows the flame (stronger when climbing).
        BalloonLights.set(store, flight, BalloonLights.KEY_BURNER, BalloonLights.burnerColor(false, boost));
        // the flamethrower sound follows the boosted flame (ignition and loop, then end sound).
        setBurnerRoar(store, flight, boost);
        if (!boost) {
            // Assumption: the client may not remove the particles of the previous model.
            try {
                StructureShape.Cell a = flight.kind.shape().anchor();
                Vector3d p = prefabPoint(flight.entityPos, flight.rotation, new Vector3f(a.x(), a.y() + 1, a.z()));
                cancelFlame(flight.world, p, BOOST_FLAME_CANCEL_RADIUS, flight.kind.balloon.boostSystem);
            } catch (IOException e) {
                // Unreadable shape: only the model change applies.
            }
        }
    }

    /**
     * starts or stops the flamethrower sound. Applies the BOOST_EFFECT effect (Infinite) to the flying entity, or
     * removes it (RemovalBehavior.COMPLETE, the end sound then plays). No effect if the state is already the requested one. Never
     * throws: a missing asset or a vanished entity only leaves a warning.
     */
    private void setBurnerRoar(Store<EntityStore> store, BalloonFlight flight, boolean on) {
        if (flight.roar == on) {
            return;
        }
        flight.roar = on;
        Ref<EntityStore> ref = flight.balloonRef;
        if (ref == null || !ref.isValid()) {
            return;
        }
        if (!applyRoarEffect(store, ref, on) && on) {
            flight.roar = false;
        }
        // the sound is played where the entity is drawn, so the observer entity carries the effect too.
        Ref<EntityStore> observer = flight.observerRef;
        if (observer != null && observer.isValid()) {
            applyRoarEffect(store, observer, on);
        }
    }

    /**
     * Adds (Infinite) or removes the burner boost sound effect on an entity that has an EffectControllerComponent (balloon and
     * airship). Returns false only when adding failed. Never throws.
     */
    boolean applyRoarEffect(Store<EntityStore> store, Ref<EntityStore> ref, boolean on) {
        return applyLoopEffect(store, ref, on, BOOST_EFFECT);
    }

    /** Same as applyRoarEffect for any infinite sound effect of the mod (for example the ship engine loop). Never throws. */
    boolean applyLoopEffect(Store<EntityStore> store, Ref<EntityStore> ref, boolean on, String effectId) {
        try {
            EffectControllerComponent ec = store.getComponent(ref, EffectControllerComponent.getComponentType());
            if (ec == null) {
                return !on;
            }
            if (on) {
                EntityEffect effect = EntityEffect.getAssetMap().getAsset(effectId);
                if (effect == null) {
                    LOGGER.at(Level.WARNING).log("Effect %s not found: no sound", effectId);
                    return false;
                }
                return ec.addEffect(ref, effect, store);
            } else {
                int index = EntityEffect.getAssetMap().getIndex(effectId);
                if (index != Integer.MIN_VALUE) {
                    ec.removeEffect(ref, index, RemovalBehavior.COMPLETE, store);
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Flamethrower sound: state change failed");
            Telemetry.error("balloon.flight", e, null, null);
            return !on;
        }
        return true;
    }

    /**
     * Dry burner: flame off, then automatic descent. The pilot becomes a passenger mounted on the entity,
     * in place of the pilot (gondola pivot, passenger seat height), with the same seated pose.
     * The entity is no longer mounted on them: the server lowers it on every tick (tickDriven) at the pilot's
     * vertical flight speed, which the client interpolates. The pilot can no longer climb or move (forced flight, flight
     * speeds at 0, in case the mount were lost). Without a pilot, there is nothing else to do but the flame.
     */
    private void enterDry(Store<EntityStore> store, BalloonFlight flight) {
        if (flights.get(flight.pilotUuid) != flight) {
            return;
        }
        setBalloonFlame(store, flight, false);
        if (flight.pilotless() || flight.driven || !flight.pilotRef.isValid()) {
            return;
        }
        MovementManager mm = store.getComponent(flight.pilotRef, MovementManager.getComponentType());
        PlayerRef player = store.getComponent(flight.pilotRef, PlayerRef.getComponentType());
        if (mm == null || player == null) {
            return;
        }
        // Actual descent speed: the pilot's vertical flight speed, read back before setting it to 0.
        float v = mm.getSettings().verticalFlySpeed;
        if (v > 0f) {
            flight.descentSpeed = v;
        }
        // the seated pilot is a passenger: his model goes back to normal (this resets the movement settings, so before they are set below)
        PilotPose.restore(store, flight.pilotRef, player.getUuid());
        mm.getSettings().fly = FlyMode.Forced;
        mm.getSettings().horizontalFlySpeed = 0f;
        mm.getSettings().verticalFlySpeed = 0f;
        mm.update(player.getPacketHandler());
        // The entity leaves the pilot (otherwise the mount would be circular), then the pilot mounts the entity.
        if (flight.attached && flight.balloonRef != null && flight.balloonRef.isValid()) {
            store.tryRemoveComponent(flight.balloonRef, MountedComponent.getComponentType());
        }
        flight.attached = false;
        // the seat view of the new passenger owns the hidden-body rule from now on, keep it hidden without a gap (only when that passenger gets a CAMERA seat view, else the body is shown again).
        PilotMannequin.remove(store, flight.pilotMan, passengerMode == BalloonFlight.PassengerMode.CAMERA);
        flight.pilotMan = null;
        collapseView(store, flight); // the pilot is now a seated passenger, the balloon has no pilot entity to show
        long now = System.currentTimeMillis();
        flight.lastDescentMs = now;
        Vector3f pv = pivot(flight.kind);
        Vector3i block = new Vector3i(Math.round(pv.x), Math.round(pv.y), Math.round(pv.z));
        BalloonFlight.Passenger p = new BalloonFlight.Passenger(flight.pilotRef, player.getUuid(), player.getUsername(), -1,
                block, new Vector3f(pv.x, pv.y + seatHeight, pv.z), false, passengerMode, pose);
        boardPassengers(store, flight, List.of(p));
        flight.driven = true;
    }

    /** Vertical flight speed of the pilot (after FLY_SPEED_FACTOR), falling back to the default speed. */
    private static double pilotDescentSpeed(Store<EntityStore> store, Ref<EntityStore> pilotRef) {
        MovementManager mm = store.getComponent(pilotRef, MovementManager.getComponentType());
        if (mm != null && mm.getSettings().verticalFlySpeed > 0f) {
            return mm.getSettings().verticalFlySpeed;
        }
        return FALLBACK_DESCENT_SPEED;
    }

    /** Flight without a pilot: default vertical flight speed of a world player, times FLY_SPEED_FACTOR as at take-off. */
    /**
     * Transit balloons: boosted flame and flamethrower sound while climbing (same as a piloted balloon that climbs), normal flame
     * otherwise. Does nothing if the state does not change.
     */
    void setTransitBoost(Store<EntityStore> store, BalloonFlight flight, boolean boost) {
        if (flight.boost == boost || (boost && flight.boostUnavailable)) {
            return;
        }
        flight.boost = boost;
        flight.boostSinceMs = System.currentTimeMillis();
        setBalloonBoost(store, flight, boost);
    }

    /**
     * Horizontal speed of the balloons: horizontalFlySpeed of a player's default movement settings times FLY_SPEED_FACTOR, the same
     * derivation as defaultDescentSpeed (10.32 * 0.6 by default).
     */
    static double defaultHorizontalSpeed(World world, Store<EntityStore> store) {
        try {
            for (PlayerRef pr : world.getPlayerRefs()) {
                Ref<EntityStore> ref = pr.getReference();
                if (ref == null || !ref.isValid()) {
                    continue;
                }
                MovementManager mm = store.getComponent(ref, MovementManager.getComponentType());
                if (mm != null && mm.getDefaultSettings() != null && mm.getDefaultSettings().horizontalFlySpeed > 0f) {
                    return mm.getDefaultSettings().horizontalFlySpeed * FLY_SPEED_FACTOR;
                }
            }
        } catch (RuntimeException e) {
            // Fallback below.
        }
        return FALLBACK_DESCENT_SPEED;
    }

    static double defaultDescentSpeed(World world, Store<EntityStore> store) {
        try {
            for (PlayerRef pr : world.getPlayerRefs()) {
                Ref<EntityStore> ref = pr.getReference();
                if (ref == null || !ref.isValid()) {
                    continue;
                }
                MovementManager mm = store.getComponent(ref, MovementManager.getComponentType());
                if (mm != null && mm.getDefaultSettings() != null && mm.getDefaultSettings().verticalFlySpeed > 0f) {
                    return mm.getDefaultSettings().verticalFlySpeed * FLY_SPEED_FACTOR;
                }
            }
        } catch (RuntimeException e) {
            // Fallback below.
        }
        return FALLBACK_DESCENT_SPEED;
    }

    /**
     * Flame of the flying entity: replaces the model with the version with or without particles, and
     * asks the clients to stop the flame particles around the burner (in case the
     * model change does not remove them, unverified assumption).
     */
    void setBalloonFlame(Store<EntityStore> store, BalloonFlight flight, boolean lit) {
        if (flight.balloonRef == null || !flight.balloonRef.isValid() || flight.modelId == null) {
            return;
        }
        flight.boost = false;
        // no more flamethrower sound when the flame goes out (dry burner, pilot's death).
        setBurnerRoar(store, flight, false);
        String id = lit ? flight.modelId : flight.modelId + UNLIT_MODEL_SUFFIX;
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(id);
        if (asset != null) {
            VehicleView.putModel(store, flight.balloonRef, flight.observerRef, asset); // both entities
        } else {
            LOGGER.at(Level.WARNING).log("Model %s not found: the flame stays displayed", id);
        }
        // the burner light goes out with the flame (dry burner), regardless of the model found.
        BalloonLights.set(store, flight, BalloonLights.KEY_BURNER, BalloonLights.burnerColor(!lit, false));
        if (!lit) {
            try {
                StructureShape.Cell a = flight.kind.shape().anchor();
                Vector3d p = prefabPoint(flight.entityPos, flight.rotation, new Vector3f(a.x(), a.y() + 1, a.z()));
                cancelFlame(flight.world, p, 3, flight.kind.balloon.flameSystem);
                cancelFlame(flight.world, p, BOOST_FLAME_CANCEL_RADIUS, flight.kind.balloon.boostSystem);
            } catch (IOException e) {
                // Unreadable shape: only the model change applies.
            }
        }
    }

    /**
     * Turns the mod's burner at this position on or off ("On" state, no effect on another block). Uses
     * the block state, like the game's ProcessingBenchBlock.setBlockInteractionState. To be called on the
     * world thread.
     */
    static void setBurnerLit(World world, Vector3i pos, boolean lit) {
        BlockType bt = SectionBlocks.typeAt(new SectionReader(world.getChunkStore()), pos.x, pos.y, pos.z);
        if (bt == null || bt.getId() == null) {
            return;
        }
        String id = bt.getId().startsWith("*") ? bt.getId().substring(1) : bt.getId();
        if (!id.startsWith(StructureShape.BURNER_BLOCK) && !id.startsWith(Deployables.BALLOON_PUBLIC.anchorBlock)) {
            return;
        }
        boolean on = BURNER_ON_STATE.equals(bt.getCurrentInteractionState())
                || id.endsWith("_State_Definitions_" + BURNER_ON_STATE);
        if (on == lit) {
            return;
        }
        SectionBlocks.setStateAt(world.getChunkStore(), pos.x, pos.y, pos.z, bt, lit ? BURNER_ON_STATE : "default");
        if (!lit) {
            // Same precaution as at take-off: the client could keep the flame displayed.
            cancelBlockFlame(world, pos);
        }
    }

    /**
     * Puts the burner contents back into the block that has just been placed, and lights its flame if
     * fuel remains. If the bench component does not exist yet (deferred block creation,
     * assumption), it retries on the following ticks for RESTORE_TIMEOUT_MS, then drops the
     * items into the world so as not to lose anything.
     */
    private void restoreBurner(Deployables.Kind kind, World world, Store<EntityStore> store, BurnerFuel fuel, Vector3i origin, Rotation rotation) {
        StructureShape s;
        try {
            s = kind.shape();
        } catch (IOException e) {
            return;
        }
        Vector3i burnerPos = s.burner().rotated(rotation).add(origin);
        setBurnerLit(world, burnerPos, fuel != null && !fuel.isEmpty());
        if (fuel == null) {
            return;
        }
        if (!tryRestore(world, store, burnerPos, fuel)) {
            pendingRestores.add(new PendingRestore(world, burnerPos, fuel, System.currentTimeMillis() + RESTORE_TIMEOUT_MS));
        }
    }

    /**
     * puts the contents back into the bench (airship engine) at this position, with the same retry and drop rules as
     * the burner: retried every tick for RESTORE_TIMEOUT_MS if the component does not exist yet, then dropped on the ground.
     */
    void restoreBenchAt(World world, Store<EntityStore> store, Vector3i pos, BurnerFuel fuel) {
        if (fuel == null) {
            return;
        }
        if (!tryRestore(world, store, pos, fuel)) {
            pendingRestores.add(new PendingRestore(world, new Vector3i(pos), fuel, System.currentTimeMillis() + RESTORE_TIMEOUT_MS));
        }
    }

    private static boolean tryRestore(World world, Store<EntityStore> store, Vector3i burnerPos, BurnerFuel fuel) {
        ProcessingBenchBlock bench = BurnerFuel.live(world, burnerPos);
        if (bench == null) {
            return false;
        }
        dropItems(store, fuel.putInto(bench), burnerPos);
        return true;
    }

    private void retryRestores(Store<EntityStore> store, World world) {
        for (PendingRestore p : pendingRestores) {
            if (p.world != world || p.scheduled) {
                continue;
            }
            p.scheduled = true;
            world.execute(() -> {
                p.scheduled = false;
                if (tryRestore(world, store, p.burnerPos, p.fuel)) {
                    pendingRestores.remove(p);
                } else if (System.currentTimeMillis() > p.deadlineMs) {
                    pendingRestores.remove(p);
                    LOGGER.at(Level.WARNING).log("Burner not found at %s: contents dropped on the ground", p.burnerPos);
                    dropItems(store, p.fuel.allItems(), p.burnerPos);
                }
            });
        }
    }

    /** Drops items into the world above a cell (like the game's benches). */
    static void dropItems(ComponentAccessor<EntityStore> store, List<ItemStack> items, Vector3i pos) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Holder<EntityStore>[] drops = ItemComponent.generateItemDrops(store, items,
                new Vector3d(pos.x + 0.5, pos.y + 1.5, pos.z + 0.5), new Rotation3f());
        store.addEntities(drops, AddReason.SPAWN);
    }

    /** Stops the flame particles in a cube of radius r around a point. */
    static void cancelFlame(World world, Vector3d c, double r, String... systems) {
        CancelParticleSystems packet = new CancelParticleSystems(
                new Position(c.x - r, c.y - r, c.z - r), new Position(c.x + r, c.y + r, c.z + r),
                systems, true);
        for (PlayerRef player : world.getPlayerRefs()) {
            player.getPacketHandler().writeNoCache(packet);
        }
    }

    private static String tphase(BalloonFlight f) {
        return f != null && f.transit != null && f.transit.phase != null ? f.transit.phase.name() : null;
    }
}
