package com.keepkoolz.orbishorizon.api;

import com.hypixel.hytale.server.core.universe.world.World;

import java.util.List;

/** The residents of generated settlements. Every method does nothing by default and never throws. */
public interface Residents {
    /** Declares the residents of a settlement: the main mod creates them when their chunk loads. */
    default void declare(World world, String settlementId, List<ResidentSpec> specs) {
    }

    /**
     * Declares the residents of a settlement and says whether the list is complete. An incomplete list (a building could not be
     * planned) must not remove the residents of the places it lacks. By default delegates to the declaration without the flag.
     */
    default void declare(World world, String settlementId, List<ResidentSpec> specs, boolean complete) {
        declare(world, settlementId, specs);
    }

    /** Forgets the residents of a settlement: they disappear at the next load of their chunk. */
    default void forget(World world, String settlementId) {
    }

    /** Whether the taverns of generated villages offer a pilot to hire. */
    default void setPilotHiringInTaverns(boolean on) {
    }
}
