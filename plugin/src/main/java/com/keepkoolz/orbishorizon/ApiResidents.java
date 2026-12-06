package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.ResidentSpec;
import com.keepkoolz.orbishorizon.api.Residents;

import java.util.List;

/** The residents service of the public API: hands the declarations of the extension to the village residents. */
final class ApiResidents implements Residents {
    @Override
    public void declare(World world, String settlementId, List<ResidentSpec> specs) {
        VillageResidents.declare(world, settlementId, specs);
    }

    @Override
    public void declare(World world, String settlementId, List<ResidentSpec> specs, boolean complete) {
        VillageResidents.declare(world, settlementId, specs, complete);
    }

    @Override
    public void forget(World world, String settlementId) {
        VillageResidents.forget(world, settlementId);
        try {
            VillagerTrust.forget(world.getName(), settlementId);
        } catch (RuntimeException e) {
            Telemetry.error("village-order", e, null, "forget");
        }
    }

    @Override
    public void setPilotHiringInTaverns(boolean on) {
        TransitSettings.setPilotHiringInTaverns(on);
    }
}
