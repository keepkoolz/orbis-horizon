package com.keepkoolz.orbishorizon.worldgen;

import com.keepkoolz.orbishorizon.api.BuildingPaste;
import com.keepkoolz.orbishorizon.api.BuildingVariation;
import com.keepkoolz.orbishorizon.api.Buildings;
import com.keepkoolz.orbishorizon.api.OrbisHorizonApi;
import com.keepkoolz.orbishorizon.api.StationKinds;
import com.keepkoolz.orbishorizon.api.Stations;
import com.keepkoolz.orbishorizon.api.Terrain;
import com.keepkoolz.orbishorizon.api.WorldAccess;

/** The services of the public API as the station generation uses them. */
final class WorldgenApi {
    private WorldgenApi() {
    }

    static Stations stations() {
        return OrbisHorizonApi.get().stations();
    }

    static Buildings buildings() {
        return OrbisHorizonApi.get().buildings();
    }

    static StationKinds kinds() {
        return OrbisHorizonApi.get().kinds();
    }

    static WorldAccess world() {
        return OrbisHorizonApi.get().world();
    }

    static Terrain terrain() {
        return OrbisHorizonApi.get().terrain();
    }

    static com.keepkoolz.orbishorizon.api.Telemetry telemetry() {
        return OrbisHorizonApi.get().telemetry();
    }

    private static boolean mismatchLogged;

    /**
     * The sliced paste of a building, or null when it cannot be prepared. A plugin older than this extension lacks the method: that is
     * logged once and the building counts as not pasted instead of raising out of the build.
     */
    static BuildingPaste beginPaste(com.hypixel.hytale.server.core.universe.world.World world, String prefab, org.joml.Vector3i origin,
                                    com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation rotation, BuildingVariation variation, org.joml.Vector3i last) {
        try {
            return buildings().beginPaste(world, prefab, origin, rotation, variation, last);
        } catch (LinkageError e) {
            mismatch(e);
            return null;
        }
    }

    static BuildingPaste beginScenery(com.hypixel.hytale.server.core.universe.world.World world, String prefab, org.joml.Vector3i origin,
                                      com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation rotation, org.joml.Vector3i last) {
        try {
            return buildings().beginScenery(world, prefab, origin, rotation, last);
        } catch (LinkageError e) {
            mismatch(e);
            return null;
        }
    }

    /** Reads a prefab into memory ahead of its paste (rotation null for scenery). Any thread, never throws, nothing with an older plugin. */
    static void warmPaste(String prefab, com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation rotation) {
        try {
            buildings().warmPaste(prefab, rotation);
        } catch (RuntimeException | LinkageError e) {
            // an older plugin or a prefab that cannot be read: the paste reads it itself
        }
    }

    /** Locks the buildings of settlements through Orbis Horizon. Any thread, never throws; nothing with an older plugin. */
    static void lockSettlements(com.hypixel.hytale.server.core.universe.world.World world,
                                java.util.List<com.keepkoolz.orbishorizon.api.GeneratedSettlement> settlements) {
        try {
            if (!settlements.isEmpty()) {
                buildings().lockSettlements(world, settlements);
            }
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("Settlement buildings of %s not locked", world.getName());
        }
    }

    /** Removes the lock of a settlement. Any thread, never throws; nothing with an older plugin. */
    static void forgetSettlement(String world, String id) {
        try {
            buildings().forgetSettlement(world, id);
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("Lock of settlement %s not removed", id);
        }
    }

    /** Declares the residents of a settlement; an incomplete list prunes nothing. Any thread, never throws; nothing with an absent plugin. */
    static void declareResidents(com.hypixel.hytale.server.core.universe.world.World world, String settlementId,
                                 java.util.List<com.keepkoolz.orbishorizon.api.ResidentSpec> specs, boolean complete) {
        try {
            if (complete) {
                OrbisHorizonApi.get().residents().declare(world, settlementId, specs);
            } else {
                try {
                    OrbisHorizonApi.get().residents().declare(world, settlementId, specs, false);
                } catch (NoSuchMethodError older) {
                    OrbisHorizonApi.get().residents().declare(world, settlementId, specs); // a plugin that never prunes
                }
            }
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("Residents of settlement %s not declared", settlementId);
        }
    }

    /** Forgets the residents of a settlement. Any thread, never throws; nothing with an older plugin. */
    static void forgetResidents(com.hypixel.hytale.server.core.universe.world.World world, String settlementId) {
        try {
            OrbisHorizonApi.get().residents().forget(world, settlementId);
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("Residents of settlement %s not forgotten", settlementId);
        }
    }

    /** Tells whether the taverns offer a pilot to hire. Any thread, never throws; nothing with an older plugin. */
    static void setPilotHiringInTaverns(boolean on) {
        try {
            OrbisHorizonApi.get().residents().setPilotHiringInTaverns(on);
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("Pilot hiring in taverns not set");
        }
    }

    /** Registers the settlements as a source of tavern rumours. Any thread, never throws; nothing with an older plugin. */
    static void registerRumours() {
        try {
            OrbisHorizonApi.get().rumours().register(WorldgenRumours.SOURCE_ID, new WorldgenRumours());
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("Rumour source not registered");
        }
    }

    /** Removes the source of tavern rumours. Any thread, never throws; nothing with an older plugin. */
    static void unregisterRumours() {
        try {
            OrbisHorizonApi.get().rumours().unregister(WorldgenRumours.SOURCE_ID);
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("Rumour source not removed");
        }
    }

    private static void mismatch(LinkageError e) {
        if (!mismatchLogged) {
            mismatchLogged = true;
            com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("The Orbis Horizon JAR is older than the generation extension (no sliced paste): update both JARs together");
        }
    }
}
