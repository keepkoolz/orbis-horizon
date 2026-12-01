package com.keepkoolz.orbishorizon.api;

import java.util.List;

/**
 * One resident declared for a building of a generated settlement: where it stands and what it does. PILOT takes one point, STANDING
 * one or more (the first is its place, the others are places it goes to now and then), WALKER the points of its round (at least
 * two), PATRONS the seat cells (the gaze is read from the block, so yaw is 0), GUESTS the cells of the guests of the rooms (one
 * guest per point, standing, with the gaze of the marker), ANIMAL a single point (the role is then the id of a game role, for
 * example Cow, and there is no shop), OWNER the villager of a house that is not for sale: the bed at home, the sign cell of the house
 * (the key of its building) and, when there is one, the seat where it spends the day.
 *
 * @param placeId the building the resident belongs to
 * @param role    the kind of resident, as the main mod names it
 * @param kind    how the resident is placed and moves
 * @param points  the cells and gazes, copied on construction
 * @param shop    "tavern", "bakery", "trapper", "farmer", "farmer_warm", "farmer_cold", "witch" or null
 * @param seed    the draw of the resident, stable across restarts
 */
public record ResidentSpec(String placeId, String role, Kind kind, List<Point> points, String shop, long seed) {
    /** How a resident is placed and moves. ANIMAL: one point, the role is the game role id (for example Cow), no shop. */
    public enum Kind { STANDING, WALKER, PATRONS, PILOT, GUESTS, ANIMAL, OWNER }

    /** A cell of the world and the gaze of the resident standing there. */
    public record Point(int x, int y, int z, float yaw) {
    }

    public ResidentSpec {
        points = List.copyOf(points);
    }
}
