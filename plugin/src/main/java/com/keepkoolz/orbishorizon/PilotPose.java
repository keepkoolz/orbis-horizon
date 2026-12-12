package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pose of a pilot in forced flight. The pilot's own client plays the creative flight animations (the seven Fly sets of the Player model)
 * as soon as the flight mode is forced. While the pilot flies a vehicle, the model sent to the clients is a copy whose seven Fly sets all
 * hold the same pose set: the model's own Idle set (standing) or, for the vehicles with a helm, a set that stretches both arms towards the
 * helm. The original model is remembered per pilot and put back at the end of the flight. Putting a ModelComponent on a player makes the
 * game reset the movement settings (fly mode and speeds), so callers apply the pose before the fly settings and restore it before
 * resetting them. Never throws.
 */
final class PilotPose {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** The animation sets the client plays while the pilot flies. FlyIdlePassive (the idle fidgets) is left alone. */
    static final List<String> FLY_SETS = List.of("Fly", "FlyIdle", "FlyBackward", "FlyFast", "FlyCrouchIdle", "FlyCrouch", "FlyCrouchBackward");
    /** Set the pilot mannequin replays: in a variant model it holds the pose. */
    static final String POSE_SET = "FlyIdle";
    private static final String IDLE_SET = "Idle";
    private static final String HELM_ANIMATION = "Characters/Animations/Orbis_Horizon/Hotair_Balloon_Pilot_Helm.blockyanim";

    /** Both arms stretched towards the helm, looping. Built in code: the client reads the animation file by its path. */
    private static final ModelAsset.AnimationSet HELM_SET = new ModelAsset.AnimationSet(new ModelAsset.Animation[] {
            new ModelAsset.Animation(null, HELM_ANIMATION, 1f, 0.3f, true, 1f, new int[0], null)},
            ModelAsset.AnimationSet.DEFAULT_NEXT_ANIMATION_DELAY);

    /** Original model of every pilot who currently has the variant. */
    private static final Map<UUID, Model> ORIGINALS = new ConcurrentHashMap<>();

    private PilotPose() {
    }

    /**
     * Pure. Copy of the map where every Fly set present in the original is replaced by the pose set. Keys absent from the original are
     * not added, everything else is kept as it is. The original map is not modified.
     */
    static Map<String, ModelAsset.AnimationSet> variantSets(Map<String, ModelAsset.AnimationSet> original, ModelAsset.AnimationSet pose) {
        Map<String, ModelAsset.AnimationSet> out = original == null ? new HashMap<>() : new HashMap<>(original);
        for (String key : FLY_SETS) {
            if (out.containsKey(key)) {
                out.put(key, pose);
            }
        }
        return out;
    }

    /** Pure. The pose set when the map is a pilot variant (the seven Fly sets present and all the same instance), else null. */
    static ModelAsset.AnimationSet poseOf(Map<String, ModelAsset.AnimationSet> sets) {
        if (sets == null) {
            return null;
        }
        ModelAsset.AnimationSet first = sets.get(FLY_SETS.get(0));
        if (first == null) {
            return null;
        }
        for (String key : FLY_SETS) {
            if (sets.get(key) != first) {
                return null;
            }
        }
        return first;
    }

    static boolean isVariant(Map<String, ModelAsset.AnimationSet> sets) {
        return poseOf(sets) != null;
    }

    /** True when the map has the seven Fly sets (the Player model has them, most other models do not). */
    private static boolean hasFlySets(Map<String, ModelAsset.AnimationSet> sets) {
        if (sets == null) {
            return false;
        }
        for (String key : FLY_SETS) {
            if (sets.get(key) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Puts the variant model on the pilot: helm true = arms towards the helm (the helm animation set), else the model's own Idle set. Does
     * nothing when the model has no Idle set or no Fly sets. Idempotent: no model is sent when the same pose is already on. Resets the
     * pilot's movement settings (game behaviour of a model change), so call it before setting the fly mode and speeds.
     */
    static void apply(Store<EntityStore> store, Ref<EntityStore> pilotRef, UUID pilotUuid, boolean helm) {
        try {
            if (store == null || pilotRef == null || !pilotRef.isValid() || pilotUuid == null) {
                return;
            }
            ModelComponent mc = store.getComponent(pilotRef, ModelComponent.getComponentType());
            Model current = mc != null ? mc.getModel() : null;
            if (current == null) {
                return;
            }
            boolean currentIsVariant = isVariant(current.getAnimationSetMap());
            Model remembered = ORIGINALS.get(pilotUuid);
            Model base = currentIsVariant && remembered != null ? remembered : current;
            Map<String, ModelAsset.AnimationSet> sets = base.getAnimationSetMap();
            if (!hasFlySets(sets) || sets.get(IDLE_SET) == null) {
                return;
            }
            ModelAsset.AnimationSet pose = helm ? HELM_SET : sets.get(IDLE_SET);
            if (currentIsVariant && poseOf(current.getAnimationSetMap()) == pose) {
                return;
            }
            if (!currentIsVariant) {
                ORIGINALS.put(pilotUuid, current);
            }
            store.putComponent(pilotRef, ModelComponent.getComponentType(), new ModelComponent(copyWith(base, variantSets(sets, pose))));
            resendSkin(store, pilotRef);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Pilot pose not applied to %s", pilotUuid);
            Telemetry.error("pilot.pose", e, null, null);
        }
    }

    /**
     * Puts the original model back when the pilot carries the variant. The original is the one remembered, else the model rebuilt from the
     * pilot's skin. Nothing is sent when the pilot has no variant (a model replaced meanwhile, for example by /model, is left alone). An invalid ref
     * only forgets the entry. Returns true when a model was sent, which also reset the movement settings.
     */
    static boolean restore(Store<EntityStore> store, Ref<EntityStore> pilotRef, UUID pilotUuid) {
        if (pilotUuid == null) {
            return false;
        }
        Model original = ORIGINALS.remove(pilotUuid);
        try {
            if (store == null || pilotRef == null || !pilotRef.isValid()) {
                return false;
            }
            ModelComponent mc = store.getComponent(pilotRef, ModelComponent.getComponentType());
            Model current = mc != null ? mc.getModel() : null;
            if (current == null || !isVariant(current.getAnimationSetMap())) {
                return false;
            }
            if (original == null) {
                PlayerSkinComponent skin = store.getComponent(pilotRef, PlayerSkinComponent.getComponentType());
                CosmeticsModule cosmetics = CosmeticsModule.get();
                if (skin != null && cosmetics != null) {
                    original = cosmetics.createModel(skin.getPlayerSkin());
                }
            }
            if (original == null) {
                LOGGER.at(Level.WARNING).log("Pilot %s keeps the variant model: original unknown and no skin", pilotUuid);
                return false;
            }
            store.putComponent(pilotRef, ModelComponent.getComponentType(), new ModelComponent(original));
            resendSkin(store, pilotRef);
            return true;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Pilot model not restored for %s", pilotUuid);
            Telemetry.error("pilot.pose", e, null, null);
            return false;
        }
    }

    /**
     * The client drops the skin (clothes, hair, face) of an entity whose model changes and dresses it again when the skin is sent, so
     * every model change is followed by the skin, as the game does itself.
     */
    private static void resendSkin(Store<EntityStore> store, Ref<EntityStore> pilotRef) {
        PlayerSkinComponent skin = store.getComponent(pilotRef, PlayerSkinComponent.getComponentType());
        if (skin != null) {
            skin.setNetworkOutdated();
        }
    }

    /**
     * Copy of the model with another animation set map. The standing box and the offsets go back through the same constructor as the
     * game's own factory, which rebuilds the crouch, sitting and sleeping boxes from them.
     */
    private static Model copyWith(Model m, Map<String, ModelAsset.AnimationSet> sets) {
        return new Model(m.getModelAssetId(), m.getScale(), m.getRandomAttachmentIds(), m.getConditionalAttachmentIds(), m.getAttachments(),
                m.getBoundingBox(), m.getModel(), m.getTexture(), m.getGradientSet(), m.getGradientId(), m.getEyeHeight(), m.getCrouchOffset(),
                m.getSittingOffset(), m.getSleepingOffset(), sets, m.getCamera(), m.getLight(), m.getParticles(), m.getTrails(),
                m.getBlockCollisionEffects(), m.getPhysicsValues(), m.getDetailBoxes(), m.getPhobia(), m.getPhobiaModelAssetId());
    }

    /** Diagnostic text (English, short). */
    static String describe(UUID pilotUuid) {
        return "pilot pose " + (pilotUuid != null && ORIGINALS.containsKey(pilotUuid) ? "applied" : "none");
    }
}
