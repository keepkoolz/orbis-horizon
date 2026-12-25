package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.ConfigChoiceRow;
import com.keepkoolz.orbishorizon.api.ConfigEntry;
import com.keepkoolz.orbishorizon.api.ConfigNumberRow;
import com.keepkoolz.orbishorizon.api.ConfigRow;
import com.keepkoolz.orbishorizon.api.Extension;
import com.keepkoolz.orbishorizon.api.StationInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import java.util.logging.Level;

/** The station generation as an extension of Orbis Horizon: world events, configuration rows and station sub-commands. */
final class WorldgenExtension implements Extension {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Usage counters of the generation, declared to the telemetry when the extension registers. */
    static final List<String> COUNTERS = List.of(
            "worldgen.station.air", "worldgen.station.boat", "worldgen.station.abandoned",
            "worldgen.boat.built.first", "worldgen.boat.built.fallback", "worldgen.boat.built.repaired", "worldgen.boat.exhausted",
            "worldgen.boat.dredged",
            "worldgen.air.built.first", "worldgen.air.built.fallback", "worldgen.air.exhausted",
            "worldgen.village.built", "worldgen.hamlet.built", "worldgen.cabin.built", "worldgen.witch.built", "worldgen.village.abandoned", "worldgen.village.building.dropped",
            "worldgen.village.food.missing", "worldgen.village.food.swapped");

    private static final String SECTION = "server.orbis_horizon.ui.config.section.world";
    private static final String UI = "server.orbis_horizon.ui.config.";

    private final boolean generation;

    WorldgenExtension() {
        this(true);
    }

    /** With generation false (migration failed) the world events do nothing, commands and configuration rows stay. */
    WorldgenExtension(boolean generation) {
        this.generation = generation;
    }

    @Override
    public String name() {
        return "Orbis Horizon Worldgen";
    }

    @Override
    public void onWorldStart(World world) {
        if (generation) GenerationListener.onWorldStart(world);
    }

    @Override
    public void onWorldStop(World world) {
        GenerationListener.onWorldStop(world);
    }

    @Override
    public void onStationRemovedByOperator(World world, StationInfo station) {
        GenerationListener.onStationRemovedByOperator(world, station);
    }

    @Override
    public List<ConfigEntry> configEntries() {
        return entries(loadedWorlds());
    }

    /** The rows of the World section for the given loaded worlds: the world rows are there only when the mode is not all. */
    static List<ConfigEntry> entries(Collection<String> loaded) {
        List<ConfigEntry> out = new ArrayList<>();
        out.add(new ConfigRow("worldgen", SECTION, UI + "worldgen", WorldgenSettings::enabled, WorldgenSettings::setEnabled));
        out.add(new ConfigRow("worldgenOldTerrain", SECTION, UI + "worldgenOldTerrain", WorldgenSettings::oldTerrain,
                WorldgenSettings::setOldTerrain));
        out.add(new ConfigRow("worldgenVillages", SECTION, UI + "worldgenVillages", WorldgenSettings::villages,
                WorldgenSettings::setVillages));
        out.add(new ConfigNumberRow("worldgenVillageChance", SECTION, UI + "worldgenVillageChance", 0, 100,
                WorldgenSettings::villageChance, WorldgenSettings::setVillageChance));
        out.add(new ConfigChoiceRow("worldgenWorldMode", SECTION, UI + "worldgenWorldMode", List.of("all", "only", "except"),
                WorldgenSettings::worldMode, WorldgenSettings::setWorldMode));
        if (!"all".equals(WorldgenSettings.worldMode())) {
            for (String world : worldNames(loaded, WorldgenSettings.worlds())) {
                out.add(new ConfigRow("worldgenWorld:" + world, SECTION, UI + "worldgenWorld",
                        () -> WorldgenSettings.passes(WorldgenSettings.worldMode(), WorldgenSettings.worlds(), world),
                        on -> setWorld(world, on), new ConfigRow.LabelParam("world", world)));
            }
        }
        return out;
    }

    /** The loaded worlds and the listed ones, once each ignoring case (the loaded spelling wins), sorted by name. */
    private static Collection<String> worldNames(Collection<String> loaded, Collection<String> listed) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(loaded);
        names.addAll(listed);
        return names;
    }

    /** Ticks or unticks a world: listed means generated in mode only, left out in mode except. */
    private static void setWorld(String world, boolean on) {
        String mode = WorldgenSettings.worldMode();
        if ("all".equals(mode)) return;
        if (on == "only".equals(mode)) {
            WorldgenSettings.addWorld(world);
        } else {
            WorldgenSettings.removeWorld(world);
        }
    }

    private static List<String> loadedWorlds() {
        List<String> names = new ArrayList<>();
        try {
            Universe universe = Universe.get();
            if (universe != null) {
                for (World world : universe.getWorlds().values()) {
                    if (world != null && world.getName() != null) {
                        names.add(world.getName());
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Cannot list the loaded worlds");
        }
        return names;
    }

    @Override
    public List<AbstractCommand> stationSubCommands() {
        return List.of(new WorldgenCommands.Worldgen(), new WorldgenCommands.Planned(), new WorldgenCommands.ForceVillage());
    }
}
