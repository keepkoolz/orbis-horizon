package com.keepkoolz.orbishorizon.api;

/**
 * What a station of the network is, as the destination list of a station master shows it. Set by the extension that builds a
 * station, stored with the station. A station without a stored category is a player station when it has an owner, else a lone
 * generated station.
 */
public enum StationCategory {
    /** The station of a generated village. */
    VILLAGE,
    /** A lone generated station planned for a temple portal. */
    PORTAL,
    /** The station of a generated village planned for a temple portal. */
    PORTAL_VILLAGE,
    /** A lone generated station of a land cell. */
    STATION,
    /** A sea station generated on a coast. */
    SEA,
    /** A station built by a player. */
    PLAYER
}
