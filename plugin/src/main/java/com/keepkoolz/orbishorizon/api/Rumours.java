package com.keepkoolz.orbishorizon.api;

/** The rumours of the taverns. Every method does nothing by default and never throws. */
public interface Rumours {
    /** Registers a source of places. A source registered again under the same id replaces the earlier one. */
    default void register(String sourceId, RumourSource source) {
    }

    /** Removes the source registered under that id. */
    default void unregister(String sourceId) {
    }
}
