package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.RumourPlace;
import com.keepkoolz.orbishorizon.api.RumourSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The settlements of this world as places of rumour: villages, hamlets, trapper cabins and witch houses that stand built or are planned. Answers from
 * the copy kept by {@link RumourSpots}, so it neither locks the registry nor reads a file.
 */
final class WorldgenRumours implements RumourSource {
    static final String SOURCE_ID = "worldgen";
    private static final String ID_PREFIX = "settlement:";

    @Override
    public List<RumourPlace> places(World world, int x, int z, int maxDistance) {
        try {
            List<RumourPlace> out = new ArrayList<>();
            for (RumourSpots.Spot s : RumourSpots.near(RumourSpots.current(), world.getName(), x, z, maxDistance)) {
                out.add(new RumourPlace(ID_PREFIX + s.id(), s.kind(), s.x(), s.y(), s.z(), s.name()));
            }
            return out;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    @Override
    public List<RumourPlace> placesAround(World world, int x, int z, int radius) {
        try {
            List<RumourPlace> out = new ArrayList<>();
            for (RumourSpots.Spot s : RumourSpots.around(RumourSpots.current(), world.getName(), x, z, radius)) {
                out.add(new RumourPlace(ID_PREFIX + s.id(), s.kind(), s.x(), s.y(), s.z(), s.name()));
            }
            return out;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /**
     * The current place of a settlement by id: its present site, kind and name. Empty when the settlement is no longer a spot
     * (abandoned or removed). Null, which says "cannot tell", when the id is not one of this source or when the copy holds no spot of
     * the world at all (an unreadable registry must not wipe the rumours).
     */
    @Override
    public Optional<RumourPlace> place(World world, String id) {
        try {
            if (id == null || !id.startsWith(ID_PREFIX)) {
                return null;
            }
            List<RumourSpots.Spot> spots = RumourSpots.current();
            RumourSpots.Spot s = RumourSpots.find(spots, world.getName(), id.substring(ID_PREFIX.length()));
            if (s != null) {
                return Optional.of(new RumourPlace(id, s.kind(), s.x(), s.y(), s.z(), s.name()));
            }
            return RumourSpots.hasWorld(spots, world.getName()) ? Optional.empty() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
