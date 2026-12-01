package com.keepkoolz.orbishorizon.api;

import java.util.Objects;

/**
 * A place a tavern client can talk about. The id is stable (for example {@code settlement:<settlement id>}), the kind one of
 * village, hamlet, cabin, witch, skeleton_outpost, mage_tower, trork_castle, outlander_camp, outlander_temple or temple, the point is the anchor on the map
 * and the name is optional (null when the place has none).
 */
public record RumourPlace(String id, String kind, int x, int y, int z, String name) {
    public RumourPlace {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
    }
}
