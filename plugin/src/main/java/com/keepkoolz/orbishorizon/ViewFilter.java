package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityVisibilityFilter;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-viewer entity visibility. Vehicles in flight are drawn by two entities with the same model: one mounted on the pilot
 * (stuck to the pilot on the pilot's client, validated in solo) and one "observer" entity moved by the server (what the other players
 * see). Each entity must only be seen by the right players, so this registry says, for an entity, "only this player sees it" or
 * "everybody but this player sees it".
 *
 * Mechanism (HytaleServer.jar, EntityTrackerSystems): for every player (EntityViewer), the game's tracker scans the entities in
 * view range, then asks every registered EntityVisibilityFilter about the entities matching the filter's query, for the viewers
 * the filter applies to. An entity a filter hides never enters EntityViewer.visible, so nothing about it is sent to that player.
 * The game hides the players of the HiddenPlayersManager the same way (HiddenPlayersFilter). The tracker evaluates the filters
 * every tick on the world thread: a rule added or removed applies on the next tick.
 *
 * If the system cannot be registered, available() stays false and every flight uses the single-entity display (previous behaviour).
 */
final class ViewFilter {

    enum Mode {
        /** Visible only to the given player. */
        ONLY,
        /** Visible to everybody except the given player. */
        HIDE,
        /** visible to everybody except the given players. */
        HIDE_SET
    }

    /** player is used by ONLY and HIDE, players by HIDE_SET (null otherwise). */
    record Rule(UUID player, Mode mode, Set<UUID> players) {
        Rule(UUID player, Mode mode) {
            this(player, mode, null);
        }
    }

    private static final Map<Ref<EntityStore>, Rule> RULES = new ConcurrentHashMap<>();
    private static volatile boolean registered;

    private ViewFilter() {
    }

    /** True once the filter system has been registered: dual-entity display needs it. */
    static boolean available() {
        return registered;
    }

    static void markRegistered() {
        registered = true;
    }

    /** The entity is visible only to this player. */
    static void only(Ref<EntityStore> ref, UUID player) {
        if (ref != null && player != null) {
            RULES.put(ref, new Rule(player, Mode.ONLY));
        }
    }

    /** The entity is visible to everybody except this player. */
    static void hide(Ref<EntityStore> ref, UUID player) {
        if (ref != null && player != null) {
            RULES.put(ref, new Rule(player, Mode.HIDE));
        }
    }

    /** the entity is visible to everybody except these players. */
    static void hideAll(Ref<EntityStore> ref, Set<UUID> players) {
        if (ref != null && players != null && !players.isEmpty()) {
            RULES.put(ref, new Rule(null, Mode.HIDE_SET, Set.copyOf(players)));
        }
    }

    /** Removes the rule of an entity (it is visible to everybody again, or it is about to be removed). */
    static void clear(Ref<EntityStore> ref) {
        if (ref != null) {
            RULES.remove(ref);
        }
    }

    static int ruleCount() {
        return RULES.size();
    }

    static Rule ruleOf(Ref<EntityStore> ref) {
        return ref != null ? RULES.get(ref) : null;
    }

    /** Drops the rules of entities that no longer exist. */
    private static void prune() {
        RULES.keySet().removeIf(r -> !r.isValid());
    }

    /** True if this viewer must not receive this entity. */
    static boolean hiddenFrom(Rule rule, UUID viewer) {
        return switch (rule.mode()) {
            case ONLY -> !rule.player().equals(viewer);
            case HIDE -> rule.player().equals(viewer);
            case HIDE_SET -> rule.players().contains(viewer);
        };
    }

    /**
     * Hides from every player the entities of the registry that this player must not see. The rules cover entities of any
     * archetype, so the query matches them all, and the filter applies to no viewer while the registry is empty.
     */
    static final class FilterSystem extends EntityVisibilityFilter {
        private int sinceCleanup;

        @Override
        public Query<EntityStore> getQuery() {
            return Query.any();
        }

        @Override
        public boolean appliesTo(ArchetypeChunk<EntityStore> viewerChunk, int viewerIndex, CommandBuffer<EntityStore> commandBuffer) {
            if (RULES.isEmpty()) {
                return false;
            }
            if (++sinceCleanup >= 600) {
                sinceCleanup = 0;
                prune();
            }
            return viewerChunk.getArchetype().contains(PlayerRef.getComponentType());
        }

        @Override
        public boolean isHidden(ArchetypeChunk<EntityStore> viewerChunk, int viewerIndex, Ref<EntityStore> targetRef,
                                CommandBuffer<EntityStore> commandBuffer) {
            Rule rule = RULES.get(targetRef);
            if (rule == null) {
                return false;
            }
            PlayerRef player = viewerChunk.getComponent(viewerIndex, PlayerRef.getComponentType());
            return player != null && hiddenFrom(rule, player.getUuid());
        }
    }
}
