package com.keepkoolz.orbishorizon.api;

import com.hypixel.hytale.server.core.universe.world.World;

import java.util.List;
import java.util.Optional;

/**
 * A provider of places for the rumours of the taverns. Called on the thread of the world, so it must answer from memory and
 * never block. Never throws: a list that cannot be built is empty.
 */
public interface RumourSource {
    /**
     * The places of the world within {@code maxDistance} blocks (horizontal distance) of the point (x, z). May be empty.
     * The place of the settlement of the tavern itself is up to the source to leave out when it knows it.
     */
    List<RumourPlace> places(World world, int x, int z, int maxDistance);

    /**
     * The places of the world the player at (x, z) has come across: those within {@code radius} blocks (horizontal) of the point, and
     * those whose area holds it, which {@link #places} leaves out (it never tells about the settlement the tavern stands in). The
     * default answers like {@link #places}. Called on the thread of the world, must answer from memory.
     */
    default List<RumourPlace> placesAround(World world, int x, int z, int radius) {
        return places(world, x, z, radius);
    }

    /**
     * The place of that id as it stands now, used to follow a rumour whose place moved or vanished. Return {@code Optional.of(place)}
     * with the present point, {@code Optional.empty()} when the place no longer exists, and null (the default) when this source cannot
     * tell: the id is not one of its own, or it has no answer at the moment. A null leaves the rumour as it is, so a source written
     * before this method keeps working. Called on the thread of the world, must answer from memory.
     */
    default Optional<RumourPlace> place(World world, String id) {
        return null;
    }
}
