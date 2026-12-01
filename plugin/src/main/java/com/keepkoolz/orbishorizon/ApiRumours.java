package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.RumourSource;
import com.keepkoolz.orbishorizon.api.Rumours;

/** The rumours service of the public API: hands the sources of the extension to the rumour service. */
final class ApiRumours implements Rumours {
    @Override
    public void register(String sourceId, RumourSource source) {
        RumourService.get().registerSource(sourceId, source);
    }

    @Override
    public void unregister(String sourceId) {
        RumourService.get().unregisterSource(sourceId);
    }
}
