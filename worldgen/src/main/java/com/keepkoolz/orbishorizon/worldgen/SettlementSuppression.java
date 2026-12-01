package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HiddenFromAdventurePlayers;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.spawning.SpawningPlugin;
import com.hypixel.hytale.server.spawning.suppression.SpawnSuppressorEntry;
import com.hypixel.hytale.server.spawning.suppression.component.SpawnSuppressionComponent;
import com.hypixel.hytale.server.spawning.suppression.component.SpawnSuppressionController;
import com.hypixel.hytale.logger.HytaleLogger;
import org.joml.Vector3d;

import java.util.List;
import java.util.logging.Level;

/**
 * No hostile spawns around a village or a hamlet. The game's spawn suppression (a SpawnSuppression asset, a suppressor entity that holds
 * it at a position, the controller resource of the world that keeps the suppressors with the world) stops the natural spawns and the spawn
 * markers (the marker entities that the spawn marker blocks and the world generation create) of the hostile groups within the radius of
 * the asset: Aggressive (trorks, goblins, undead, void, vermin, predators), Outlander and Scarak. Passive animals and neutral ones are not
 * in those groups and spawn as before. The creatures already there stay, and the hostile spawn markers are removed by {@link SettlementMarkers}.
 * <p>
 * The asset is chosen by the extent of the settlement (the buildings, a margin for their plots and {@link #MARGIN} blocks around). One suppressor
 * is added for a settlement, at its centre, and only when none of the asset stands there already, so a settlement built earlier gets
 * its suppressor at the start of its world, once. The calculations are pure; the entity is added on the world thread.
 */
final class SettlementSuppression {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Blocks around the settlement where hostile creatures do not spawn. */
    static final int MARGIN = 48;
    /** What the origin of a building leaves out: the size of the building and of its plot. */
    static final int REACH = 24;
    /** The radii of the assets Orbis_Village_Hostile_<radius>, smallest first. */
    static final int[] RADII = {96, 128, 160, 192};
    static final String PREFIX = "Orbis_Village_Hostile_";

    private SettlementSuppression() {
    }

    /** Where a suppressor stands and which asset it holds. */
    record Spot(int x, int y, int z, String id) {
    }

    /** The asset of the smallest radius that covers the distance, the largest when none does. */
    static String assetFor(double distance) {
        for (int r : RADII) {
            if (r >= distance) {
                return PREFIX + r;
            }
        }
        return PREFIX + RADII[RADII.length - 1];
    }

    /** The radius of an asset Orbis_Village_Hostile_<radius>, 0 for another id. */
    static int radiusOf(String id) {
        if (id == null || !id.startsWith(PREFIX)) {
            return 0;
        }
        try {
            return Integer.parseInt(id.substring(PREFIX.length()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The suppressor of a settlement from the origins of its buildings: their centre, the asset that reaches its farthest plot plus the margin. Null without buildings. */
    static Spot spot(List<GeneratedVillages.Built> buildings) {
        if (buildings.isEmpty()) {
            return null;
        }
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        long sumY = 0;
        for (GeneratedVillages.Built b : buildings) {
            minX = Math.min(minX, b.x());
            maxX = Math.max(maxX, b.x());
            minZ = Math.min(minZ, b.z());
            maxZ = Math.max(maxZ, b.z());
            sumY += b.y();
        }
        double half = Math.hypot((maxX - minX) / 2.0, (maxZ - minZ) / 2.0);
        return new Spot(Math.floorDiv(minX + maxX, 2), (int) (sumY / buildings.size()), Math.floorDiv(minZ + maxZ, 2), assetFor(half + REACH + MARGIN));
    }

    /** True when a known suppressor holds the asset within a block of the spot (horizontally). */
    static boolean known(List<Spot> suppressors, Spot spot) {
        for (Spot s : suppressors) {
            if (s.id().equals(spot.id()) && Math.abs(s.x() - spot.x()) <= 1 && Math.abs(s.z() - spot.z()) <= 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * World thread: adds the suppressor of a built settlement unless the world has it already. Never raises: a world that cannot take it keeps
     * its hostile spawns and the journal says why.
     */
    static void ensure(World world, GeneratedVillages.Entry e) {
        try {
            Spot spot = spot(e.buildings);
            if (spot == null) {
                return;
            }
            Store<EntityStore> store = world.getEntityStore().getStore();
            SpawnSuppressionController controller = store.getResource(SpawnSuppressionController.getResourceType());
            java.util.ArrayList<Spot> held = new java.util.ArrayList<>();
            for (SpawnSuppressorEntry s : controller.getSpawnSuppressorMap().values()) {
                Vector3d p = s.getPosition();
                if (p != null && s.getSuppressionId() != null) {
                    held.add(new Spot((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z), s.getSuppressionId()));
                }
            }
            if (known(held, spot)) {
                return;
            }
            Model model = SpawningPlugin.get().getSpawnMarkerModel();
            Holder<EntityStore> holder = EntityStore.REGISTRY.newHolder();
            holder.addComponent(SpawnSuppressionComponent.getComponentType(), new SpawnSuppressionComponent(spot.id()));
            holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(spot.x() + 0.5, spot.y(), spot.z() + 0.5), new Rotation3f()));
            holder.ensureComponent(UUIDComponent.getComponentType());
            holder.ensureComponent(HiddenFromAdventurePlayers.getComponentType());
            if (model != null) {
                holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
                holder.addComponent(PersistentModel.getComponentType(), new PersistentModel(model.toReference()));
            }
            store.addEntity(holder, AddReason.SPAWN);
            if (LOGGER.at(Level.FINE).isEnabled()) {
                LOGGER.at(Level.FINE).log("Hostile spawns suppressed around (%d, %d) with %s", spot.x(), spot.z(), spot.id());
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Cannot suppress the hostile spawns around the settlement of cell (%d, %d)", e.cellX, e.cellZ);
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.suppression");
        }
    }
}
