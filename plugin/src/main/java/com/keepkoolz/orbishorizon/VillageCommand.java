package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;

import java.util.List;
import java.util.logging.Level;

/**
 * /orbishorizon village ...: lock of the buildings of generated villages, hamlets and trapper cabins (ops). A settlement is named by its
 * name (without case, spaces as underscores) or by "nearest", the settlement with a building within VillageLocks.NEAREST_RADIUS blocks
 * of the operator: the only way to reach a cabin, which has no name.
 */
public final class VillageCommand extends AbstractCommandCollection {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String NEAREST = "nearest";

    public VillageCommand() {
        super("village", Texts.cmd("village.desc"));
        setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        addSubCommand(new ListSettlements());
        addSubCommand(new SetLock("unlock", false));
        addSubCommand(new SetLock("lock", true));
        addSubCommand(new Owner());
    }

    private static Vector3d posOf(Store<EntityStore> store, Ref<EntityStore> ref) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        return t == null ? null : new Vector3d(t.getPosition());
    }

    /** Fills the {name} parameter with the name of the settlement, or with the dwelling (cabin or witch house) at its first building for a dwelling without one. */
    static Message named(Message m, VillageLocks.Settlement s) {
        return named(m, s, "name");
    }

    /** Same as {@link #named(Message, VillageLocks.Settlement)} with the settlement in the parameter of this name. */
    static Message named(Message m, VillageLocks.Settlement s, String param) {
        if (s.name != null) {
            return m.param(param, s.name);
        }
        List<VillageLocks.Building> b = s.buildings;
        int x = b.isEmpty() ? 0 : b.get(0).x;
        int z = b.isEmpty() ? 0 : b.get(0).z;
        String key = !b.isEmpty() && VillageLocks.isWitchHouse(b.get(0)) ? "village.cmd.witch" : "village.cmd.cabin";
        return m.param(param, Texts.t(key).param("x", x).param("z", z));
    }

    /** The settlement the operator means: "nearest" or a name. Sends the refusal and returns null when none matches. */
    private static VillageLocks.Settlement target(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, World world, String wanted) {
        if (NEAREST.equalsIgnoreCase(wanted.trim())) {
            Vector3d pos = posOf(store, ref);
            VillageLocks.Settlement s = pos == null ? null
                    : VillageLocks.nearest(world.getName(), pos.x, pos.z, VillageLocks.NEAREST_RADIUS);
            if (s == null) {
                ctx.sendMessage(Texts.t("village.cmd.noneNearby").param("radius", VillageLocks.NEAREST_RADIUS));
            }
            return s;
        }
        VillageLocks.Settlement s = VillageLocks.named(world.getName(), wanted);
        if (s == null) {
            ctx.sendMessage(Texts.t("village.cmd.unknown").param("name", wanted.trim()));
        }
        return s;
    }

    /** /orbishorizon village list: the settlements of the world, with their lock state. */
    static final class ListSettlements extends AbstractPlayerCommand {
        ListSettlements() {
            super("list", Texts.cmd("village.list.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            List<VillageLocks.Settlement> all = VillageLocks.settlements(world.getName());
            if (all.isEmpty()) {
                ctx.sendMessage(Texts.t("village.cmd.listEmpty"));
                return;
            }
            for (VillageLocks.Settlement s : all) {
                VillageLocks.Building first = s.buildings.isEmpty() ? null : s.buildings.get(0);
                ctx.sendMessage(named(Texts.t(s.unlocked ? "village.cmd.listUnlocked" : "village.cmd.listLocked"), s)
                        .param("buildings", s.buildings.size())
                        .param("x", first == null ? 0 : first.x).param("z", first == null ? 0 : first.z));
            }
        }
    }

    /** /orbishorizon village unlock|lock (name|nearest): lets every player edit the buildings of a settlement, or locks them again. */
    static final class SetLock extends AbstractPlayerCommand {
        private final RequiredArg<String> name;
        private final boolean lock;

        SetLock(String verb, boolean lock) {
            super(verb, Texts.cmd("village." + verb + ".desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
            this.lock = lock;
            this.name = withRequiredArg("name", Texts.cmd("village." + verb + ".name"), ArgTypes.STRING);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                VillageLocks.Settlement s = target(ctx, store, ref, world, name.get(ctx));
                if (s == null) {
                    return;
                }
                VillageLocks.setUnlocked(s, !lock);
                if (lock && TransitSettings.generatedVillagesEditable()) {
                    ctx.sendMessage(named(Texts.t("village.cmd.lockedSetting"), s));
                    return;
                }
                ctx.sendMessage(named(Texts.t(lock ? "village.cmd.locked" : "village.cmd.unlocked"), s));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Village lock command failed");
                Telemetry.error("village-lock", e, null, "command");
            }
        }
    }

    /** /orbishorizon village owner set (player) | clear: the owner of the building the operator stands in. */
    static final class Owner extends AbstractCommandCollection {
        Owner() {
            super("owner", Texts.cmd("village.owner.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
            addSubCommand(new SetOwner());
            addSubCommand(new ClearOwner());
        }
    }

    /** The building around the operator, or null with the refusal sent. */
    private static VillageLocks.Building buildingHere(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, World world) {
        Vector3d pos = posOf(store, ref);
        VillageLocks.Building b = pos == null ? null : VillageLocks.buildingAround(world.getName(), (int) Math.floor(pos.x),
                (int) Math.floor(pos.y), (int) Math.floor(pos.z));
        if (b == null) {
            ctx.sendMessage(Texts.t("village.cmd.noBuilding"));
        }
        return b;
    }

    static final class SetOwner extends AbstractPlayerCommand {
        private final RequiredArg<PlayerRef> who = withRequiredArg("player", Texts.cmd("village.owner.set.player"), ArgTypes.PLAYER_REF);

        SetOwner() {
            super("set", Texts.cmd("village.owner.set.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                VillageLocks.Building b = buildingHere(ctx, store, ref, world);
                PlayerRef owner = who.get(ctx);
                if (b == null || owner == null) {
                    return;
                }
                VillageLocks.setOwner(b, owner.getUuid());
                ctx.sendMessage(named(Texts.t("village.cmd.ownerSet").param("player", owner.getUsername()), b.settlement));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Village owner command failed");
                Telemetry.error("village-lock", e, null, "owner");
            }
        }
    }

    static final class ClearOwner extends AbstractPlayerCommand {
        ClearOwner() {
            super("clear", Texts.cmd("village.owner.clear.desc"));
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                VillageLocks.Building b = buildingHere(ctx, store, ref, world);
                if (b == null) {
                    return;
                }
                VillageLocks.setOwner(b, null);
                ctx.sendMessage(named(Texts.t("village.cmd.ownerCleared"), b.settlement));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Village owner command failed");
                Telemetry.error("village-lock", e, null, "owner");
            }
        }
    }
}
