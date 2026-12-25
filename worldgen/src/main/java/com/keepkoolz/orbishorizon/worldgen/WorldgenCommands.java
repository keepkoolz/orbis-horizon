package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.keepkoolz.orbishorizon.api.StationKinds;
import com.keepkoolz.orbishorizon.api.Terrain;
import com.keepkoolz.orbishorizon.api.TerrainProbe;

import java.util.List;

/** The station sub-commands of the generation: /orbishorizon station worldgen and planned (ops). */
final class WorldgenCommands {
    private static final com.hypixel.hytale.logger.HytaleLogger LOGGER = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();

    private WorldgenCommands() {
    }

    private static org.joml.Vector3d posOf(Store<EntityStore> store, Ref<EntityStore> ref) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        return t == null ? null : new org.joml.Vector3d(t.getPosition());
    }

    /**
     * What /orbishorizon station planned looks for: any entry, or only the villages, the hamlets, the trapper cabins, the witch houses,
     * the lone balloon stations or the sea stations.
     */
    enum Target {
        ANY(null), VILLAGE("village"), HAMLET("hamlet"), CABIN("cabin"), WITCH("witch"), BALLOON("balloon"), BOAT("boat");

        final String word;

        Target(String word) {
            this.word = word;
        }

        /** The target the argument names (absent, blank, none or any give ANY), or null when it is not a known type. */
        static Target of(String arg) {
            String a = arg == null ? "" : arg.trim().toLowerCase(java.util.Locale.ROOT);
            if (a.isEmpty() || a.equals("none") || a.equals("any")) {
                return ANY;
            }
            for (Target t : values()) {
                if (a.equals(t.word)) {
                    return t;
                }
            }
            return null;
        }
    }

    /**
     * /orbishorizon station planned [village|hamlet|cabin|witch|balloon|boat]: teleports the operator above the nearest generated station,
     * village, hamlet, cabin or witch house that is not built (planned or abandoned), of the given type only when one is given, and gives its kind,
     * state and distance, and for a settlement the biome of its site.
     * The form without argument is this command, the form with a type is the usage variant {@link PlannedOfType}.
     */
    static final class Planned extends AbstractPlayerCommand {
        Planned() {
            super("planned", WorldgenTexts.cmd("station.planned.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
            addUsageVariant(new PlannedOfType());
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            teleportToPlanned(ctx, store, ref, world, Target.ANY);
        }
    }

    /** /orbishorizon station planned village|hamlet|cabin|witch|balloon|boat: the nearest unbuilt entry of that type. */
    static final class PlannedOfType extends AbstractPlayerCommand {
        private final RequiredArg<String> type = withRequiredArg("type", WorldgenTexts.cmd("station.planned.type"), ArgTypes.STRING);

        PlannedOfType() {
            super(WorldgenTexts.cmd("station.planned.typed.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            Target target = Target.of(type.get(ctx));
            if (target == null) {
                ctx.sendMessage(WorldgenTexts.t("transit.cmd.plannedUsage"));
                return;
            }
            teleportToPlanned(ctx, store, ref, world, target);
        }
    }

    private static void teleportToPlanned(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, World world, Target target) {
        if (!WorldgenSettings.generatesIn(world.getName())) {
            ctx.sendMessage(WorldgenTexts.t("transit.cmd.plannedWorldgenOff"));
            return;
        }
        org.joml.Vector3d pos = posOf(store, ref);
        TerrainProbe probe = WorldgenApi.terrain().probeOf(world);
        java.util.function.Predicate<GeneratedVillages.Entry> witch = entry -> isWitchHouse(entry, probe);
        GeneratedStations.Entry e = pos == null ? null
                : nearestUnbuilt(GeneratedStations.get().entries(world.getName()), pos.x, pos.z, target);
        GeneratedVillages.Entry v = pos == null ? null
                : nearestUnbuiltVillage(GeneratedVillages.get().entries(world.getName()), pos.x, pos.z, target, witch);
        if (e == null && v == null) {
            ctx.sendMessage(WorldgenTexts.t(target == Target.ANY ? "transit.cmd.plannedNone" : "transit.cmd.plannedNone." + target.word));
            return;
        }
        int x;
        int z;
        String kind;
        String stateKey;
        String biome = null;
        if (v != null && (e == null || distance(v.sites.get(v.active), pos) < Math.hypot(e.x - pos.x, e.z - pos.z))) {
            x = v.sites.get(v.active)[0];
            z = v.sites.get(v.active)[1];
            kind = kindWord(v.kind);
            stateKey = villageStateKey(v.state, v.reason);
            biome = v.biome;
        } else {
            x = e.x;
            z = e.z;
            kind = StationKinds.BOAT.equals(e.kind) ? "boat" : "balloon";
            stateKey = stateKey(kind) + e.state.name().toLowerCase(java.util.Locale.ROOT);
        }
        double y = probe != null ? Math.max(probe.height(x, z), Terrain.SEA_LEVEL) + 3 : pos.y;
        long dist = Math.round(Math.hypot(x - pos.x, z - pos.z));
        if ("cabin".equals(kind) && witch.test(v)) {
            kind = "witch";
        }
        var done = WorldgenTexts.t("transit.cmd.plannedDone." + kind).param("state", WorldgenTexts.t(stateKey)).param("distance", dist)
                .param("x", x).param("z", z);
        if (!"balloon".equals(kind) && !"boat".equals(kind)) {
            // the biome is the game identifier of the biome, the same in every language
            done = biome != null ? done.param("biome", biome) : done.param("biome", WorldgenTexts.t("transit.cmd.biomeUnknown"));
        }
        WorldgenApi.stations().teleport(ctx, ref, world, new org.joml.Vector3d(x + 0.5, y, z + 0.5), done, "(" + x + ", " + z + ")");
    }

    /** True when the planned dwelling of a cabin entry is a witch house (see {@link GenerationListener#isWitchHouse}). */
    private static boolean isWitchHouse(GeneratedVillages.Entry e, TerrainProbe probe) {
        try {
            VillageAssets.Loaded assets = VillageAssets.current();
            return probe != null && assets != null && GenerationListener.isWitchHouse(e, probe, assets.catalog());
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** The word of a settlement kind in the text keys of planned: village, hamlet or cabin. */
    static String kindWord(GeneratedVillages.Kind kind) {
        return kind.name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * The key prefix of the state texts: village and hamlet are masculine in French, the stations are feminine. The cabin and witch house messages give
     * their state after the masculine word for state, so it takes the masculine texts too.
     */
    static String stateKey(String kind) {
        return "village".equals(kind) || "hamlet".equals(kind) || "cabin".equals(kind) || "witch".equals(kind) ? "transit.cmd.stateMasculine." : "transit.cmd.state.";
    }

    /**
     * The text key of the state of a village or hamlet: the abandoned ones give their reason when it has a text of its own
     * (old terrain, ground refused, sections unloaded, build error), else the plain state.
     */
    static String villageStateKey(GeneratedVillages.State state, GeneratedVillages.Reason reason) {
        String base = "transit.cmd.stateMasculine.";
        String why = state == GeneratedVillages.State.ABANDONED ? GeneratedVillages.reasonKey(reason) : null;
        return base + state.name().toLowerCase(java.util.Locale.ROOT) + (why == null ? "" : "." + why);
    }

    private static double distance(int[] site, org.joml.Vector3d pos) {
        return Math.hypot(site[0] - pos.x, site[1] - pos.z);
    }

    /** Nearest village or hamlet still planned or abandoned, horizontally, on its active site, or null. */
    static GeneratedVillages.Entry nearestUnbuiltVillage(List<GeneratedVillages.Entry> entries, double x, double z) {
        return nearestUnbuiltVillage(entries, x, z, Target.ANY);
    }

    /** Same as the five-argument nearestUnbuiltVillage, with no cabin entry taken for a witch house. */
    static GeneratedVillages.Entry nearestUnbuiltVillage(List<GeneratedVillages.Entry> entries, double x, double z, Target target) {
        return nearestUnbuiltVillage(entries, x, z, target, entry -> false);
    }

    /**
     * Same as the three-argument nearestUnbuiltVillage, of the target's kind only (none for a station target). A cabin entry is a witch
     * house when isWitch says so: the cabin target keeps the others, the witch target keeps those.
     */
    static GeneratedVillages.Entry nearestUnbuiltVillage(List<GeneratedVillages.Entry> entries, double x, double z, Target target,
            java.util.function.Predicate<GeneratedVillages.Entry> isWitch) {
        GeneratedVillages.Entry best = null;
        double bestD = Double.MAX_VALUE;
        for (GeneratedVillages.Entry v : entries) {
            if (target == Target.BALLOON || target == Target.BOAT
                    || target == Target.VILLAGE && v.kind != GeneratedVillages.Kind.VILLAGE
                    || target == Target.HAMLET && v.kind != GeneratedVillages.Kind.HAMLET
                    || (target == Target.CABIN || target == Target.WITCH) && v.kind != GeneratedVillages.Kind.CABIN) {
                continue;
            }
            if (v.state != GeneratedVillages.State.PLANNED && v.state != GeneratedVillages.State.ABANDONED) {
                continue;
            }
            if ((target == Target.CABIN || target == Target.WITCH) && isWitch.test(v) != (target == Target.WITCH)) {
                continue;
            }
            int[] s = v.sites.get(v.active);
            double d = (s[0] - x) * (s[0] - x) + (s[1] - z) * (s[1] - z);
            if (d < bestD) {
                bestD = d;
                best = v;
            }
        }
        return best;
    }

    /** Nearest generated entry still planned or abandoned, horizontally, or null. */
    static GeneratedStations.Entry nearestUnbuilt(List<GeneratedStations.Entry> entries, double x, double z) {
        return nearestUnbuilt(entries, x, z, Target.ANY);
    }

    /** Same as the three-argument nearestUnbuilt, of the target's kind only (none for a village or hamlet target). */
    static GeneratedStations.Entry nearestUnbuilt(List<GeneratedStations.Entry> entries, double x, double z, Target target) {
        GeneratedStations.Entry best = null;
        double bestD = Double.MAX_VALUE;
        for (GeneratedStations.Entry e : entries) {
            if (target == Target.VILLAGE || target == Target.HAMLET || target == Target.CABIN || target == Target.WITCH
                    || target == Target.BALLOON && (!StationKinds.AIR.equals(e.kind) || e.village)
                    || target == Target.BOAT && !StationKinds.BOAT.equals(e.kind)) {
                continue;
            }
            if (e.state != GeneratedStations.State.PLANNED && e.state != GeneratedStations.State.ABANDONED) {
                continue;
            }
            double d = (e.x - x) * (e.x - x) + (e.z - z) * (e.z - z);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    /**
     * /orbishorizon station forcevillage [village|hamlet|cabin|witch]: plans and builds a village (or a hamlet, a trapper cabin, a witch
     * house) centred on the block column of the operator, whatever its distance from the other settlements, stations and cabins. The
     * site must still be allowed ground (a dwelling: flat enough, in any biome).
     * The form without argument plans a village, the form with a type is the usage variant {@link ForceVillageOfType}.
     */
    static final class ForceVillage extends AbstractPlayerCommand {
        ForceVillage() {
            super("forcevillage", WorldgenTexts.cmd("station.forcevillage.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
            addUsageVariant(new ForceVillageOfType());
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            force(ctx, store, ref, player, world, GenerationListener.Forcing.VILLAGE);
        }
    }

    /** /orbishorizon station forcevillage village|hamlet|cabin|witch: what to plan on the block column of the operator. */
    static final class ForceVillageOfType extends AbstractPlayerCommand {
        private final RequiredArg<String> type = withRequiredArg("type", WorldgenTexts.cmd("station.forcevillage.type"), ArgTypes.STRING);

        ForceVillageOfType() {
            super(WorldgenTexts.cmd("station.forcevillage.typed.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            GenerationListener.Forcing what = forcing(type.get(ctx));
            if (what == null) {
                ctx.sendMessage(WorldgenTexts.t("transit.cmd.forceUsage"));
                return;
            }
            force(ctx, store, ref, player, world, what);
        }
    }

    /** The kind the argument of forcevillage names (village, hamlet, cabin or witch, any case), or null. */
    static GenerationListener.Forcing forcing(String arg) {
        return switch (arg == null ? "" : arg.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "village" -> GenerationListener.Forcing.VILLAGE;
            case "hamlet" -> GenerationListener.Forcing.HAMLET;
            case "cabin" -> GenerationListener.Forcing.CABIN;
            case "witch" -> GenerationListener.Forcing.WITCH;
            default -> null;
        };
    }

    private static void force(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world,
                              GenerationListener.Forcing what) {
        try {
            if (!WorldgenSettings.generatesIn(world.getName())) {
                ctx.sendMessage(WorldgenTexts.t("transit.cmd.forceWorldgenOff"));
                return;
            }
            if (!WorldgenSettings.villages()) {
                ctx.sendMessage(WorldgenTexts.t("transit.cmd.forceVillagesOff"));
                return;
            }
            org.joml.Vector3d pos = posOf(store, ref);
            if (pos == null || WorldgenApi.terrain().probeOf(world) == null || !VillageAssets.current().usable()) {
                ctx.sendMessage(WorldgenTexts.t("transit.cmd.forceUnavailable"));
                return;
            }
            GenerationListener.forceSettlementLater(world, (int) Math.floor(pos.x), (int) Math.floor(pos.z), what, player::sendMessage);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(java.util.logging.Level.WARNING).withCause(e).log("Forced settlement command failed");
            WorldgenApi.telemetry().error("worldgen", e, StationKinds.AIR, "force");
            ctx.sendMessage(WorldgenTexts.t("transit.cmd.forceError"));
        }
    }

    /** /orbishorizon station worldgen on|off|show: turns the generated stations on or off for the whole server. */
    static final class Worldgen extends AbstractPlayerCommand {
        private final RequiredArg<String> mode = withRequiredArg("mode", WorldgenTexts.cmd("station.worldgen.mode"), ArgTypes.STRING);

        Worldgen() {
            super("worldgen", WorldgenTexts.cmd("station.worldgen.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
            addUsageVariant(new Topic());
            addUsageVariant(new WorldList());
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            String m = mode.get(ctx).trim().toLowerCase(java.util.Locale.ROOT);
            switch (m) {
                case "on", "off" -> {
                    boolean on = m.equals("on");
                    WorldgenSettings.setEnabled(on);
                    ctx.sendMessage(WorldgenTexts.t(on ? "transit.worldgen.on" : "transit.worldgen.off"));
                }
                case "show" -> ctx.sendMessage(WorldgenTexts.t("transit.worldgen.show")
                        .param("state", WorldgenSettings.enabled() ? "on" : "off"));
                default -> ctx.sendMessage(WorldgenTexts.t("transit.worldgen.usage"));
            }
        }
    }

    /** The chance the argument of worldgen villages names (0 to 100), or null. */
    static Integer chanceOf(String arg) {
        try {
            int chance = Integer.parseInt(arg.trim());
            return chance >= 0 && chance <= 100 ? chance : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The two-argument forms of /orbishorizon station worldgen: oldterrain on|off|show (generation on terrain explored before),
     * villages 0-100|show (chance of a village or hamlet) and worlds all|only|except|show (world mode).
     */
    static final class Topic extends AbstractPlayerCommand {
        private final RequiredArg<String> topic = withRequiredArg("topic", WorldgenTexts.cmd("station.worldgen.topic.name"), ArgTypes.STRING);
        private final RequiredArg<String> value = withRequiredArg("value", WorldgenTexts.cmd("station.worldgen.topic.value"), ArgTypes.STRING);

        Topic() {
            super(WorldgenTexts.cmd("station.worldgen.topic.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            String v = value.get(ctx).trim().toLowerCase(java.util.Locale.ROOT);
            switch (topic.get(ctx).trim().toLowerCase(java.util.Locale.ROOT)) {
                case "oldterrain" -> oldTerrain(ctx, v);
                case "villages" -> villages(ctx, v);
                case "worlds" -> worlds(ctx, v);
                default -> ctx.sendMessage(WorldgenTexts.t("transit.worldgen.usage"));
            }
        }

        private static void oldTerrain(CommandContext ctx, String v) {
            switch (v) {
                case "on", "off" -> {
                    boolean on = v.equals("on");
                    WorldgenSettings.setOldTerrain(on);
                    ctx.sendMessage(WorldgenTexts.t(on ? "transit.worldgen.oldTerrain.on" : "transit.worldgen.oldTerrain.off"));
                }
                case "show" -> ctx.sendMessage(WorldgenTexts.t("transit.worldgen.oldTerrain.show")
                        .param("state", WorldgenSettings.oldTerrain() ? "on" : "off"));
                default -> ctx.sendMessage(WorldgenTexts.t("transit.worldgen.oldTerrain.usage"));
            }
        }

        private static void villages(CommandContext ctx, String v) {
            if (v.equals("show")) {
                ctx.sendMessage(WorldgenTexts.t("transit.worldgen.villages.show").param("chance", WorldgenSettings.villageChance()));
                return;
            }
            Integer chance = chanceOf(v);
            if (chance == null) {
                ctx.sendMessage(WorldgenTexts.t("transit.worldgen.villages.usage"));
                return;
            }
            WorldgenSettings.setVillageChance(chance);
            ctx.sendMessage(WorldgenTexts.t("transit.worldgen.villages.set").param("chance", chance.intValue()));
        }

        private static void worlds(CommandContext ctx, String v) {
            if (v.equals("show")) {
                List<String> names = WorldgenSettings.worlds();
                var shown = WorldgenTexts.t(names.isEmpty() ? "transit.worldgen.worlds.showEmpty" : "transit.worldgen.worlds.show")
                        .param("mode", WorldgenSettings.worldMode());
                ctx.sendMessage(names.isEmpty() ? shown : shown.param("worlds", String.join(", ", names)));
                return;
            }
            String mode = WorldgenSettings.worldModeOf(v);
            if (mode == null) {
                ctx.sendMessage(WorldgenTexts.t("transit.worldgen.worlds.usage"));
                return;
            }
            WorldgenSettings.setWorldMode(mode);
            ctx.sendMessage(WorldgenTexts.t("transit.worldgen.worlds.mode." + mode));
        }
    }

    /** /orbishorizon station worldgen worlds add|remove [world]: edits the world list of the world mode. */
    static final class WorldList extends AbstractPlayerCommand {
        private final RequiredArg<String> topic = withRequiredArg("topic", WorldgenTexts.cmd("station.worldgen.worlds.topic"), ArgTypes.STRING);
        private final RequiredArg<String> action = withRequiredArg("action", WorldgenTexts.cmd("station.worldgen.worlds.action"), ArgTypes.STRING);
        private final RequiredArg<String> name = withRequiredArg("world", WorldgenTexts.cmd("station.worldgen.worlds.world"), ArgTypes.STRING);

        WorldList() {
            super(WorldgenTexts.cmd("station.worldgen.worlds.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            String a = action.get(ctx).trim().toLowerCase(java.util.Locale.ROOT);
            if (!topic.get(ctx).trim().equalsIgnoreCase("worlds") || !a.equals("add") && !a.equals("remove")) {
                ctx.sendMessage(WorldgenTexts.t("transit.worldgen.worlds.usage"));
                return;
            }
            String listed = name.get(ctx).trim();
            String key = a.equals("add")
                    ? (WorldgenSettings.addWorld(listed) ? "added" : "alreadyListed")
                    : (WorldgenSettings.removeWorld(listed) ? "removed" : "notListed");
            ctx.sendMessage(WorldgenTexts.t("transit.worldgen.worlds." + key).param("world", listed));
        }
    }
}
