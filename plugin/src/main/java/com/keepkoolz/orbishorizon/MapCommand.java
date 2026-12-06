package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.keepkoolz.orbishorizon.api.GeneratedSettlement;

import org.joml.Vector3i;

import java.util.UUID;
import java.util.logging.Level;

/**
 * /orbishorizon map share|unshare <id>: sharing of a structure on the world map, open to every player (owner or op).
 * /orbishorizon map shareStation <x> <y> <z>: sharing of a known station with every player of the world.
 * /orbishorizon map shareSettlement <x> <z>: sharing of a known village or hamlet, given by its centre.
 * /orbishorizon map followStation <x> <y> <z>, followSettlement <x> <z>, unfollow: the place the compass keeps ({@link CompassFollow}).
 */
public final class MapCommand extends AbstractCommandCollection {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public MapCommand() {
        super("map", Texts.cmd("map.desc"));
        requireNoPermission();
        addSubCommand(new Share(true));
        addSubCommand(new Share(false));
        addSubCommand(new ShareStation());
        addSubCommand(new ShareSettlement());
        addSubCommand(new FollowStation());
        addSubCommand(new FollowSettlement());
        addSubCommand(new Unfollow());
    }

    /** Starts following the target and tells the player. */
    static void startFollowing(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player,
            CompassFollow.Target target) {
        CompassFollow.Target before = CompassFollow.follow(player.getUuid(), target);
        ctx.sendMessage(Texts.t("map.follow.started").param("name", target.name()));
        CompassFollow.refreshLater(player.getUuid(), target.markerId(), before == null ? null : before.markerId());
    }

    /** Follows a station the player knows on the compass, from the menu of its map marker. */
    static final class FollowStation extends AbstractPlayerCommand {
        private final RequiredArg<Integer> x;
        private final RequiredArg<Integer> y;
        private final RequiredArg<Integer> z;

        FollowStation() {
            super("followStation", Texts.cmd("map.followStation.desc"));
            requireNoPermission();
            this.x = withRequiredArg("x", Texts.cmd("map.shareStation.x"), ArgTypes.INTEGER);
            this.y = withRequiredArg("y", Texts.cmd("map.shareStation.y"), ArgTypes.INTEGER);
            this.z = withRequiredArg("z", Texts.cmd("map.shareStation.z"), ArgTypes.INTEGER);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                TransitNetwork.Station s = TransitNetwork.get().at(world.getName(), new Vector3i(x.get(ctx), y.get(ctx), z.get(ctx)));
                if (s == null || s.quay == null) {
                    ctx.sendMessage(Texts.t("map.station.notFound"));
                    return;
                }
                SkyLog.Reached key = new SkyLog.Reached(s.origin.x, s.origin.y, s.origin.z);
                if (!KnownStations.get().known(world.getName(), player.getUuid(), key)) {
                    ctx.sendMessage(Texts.t("map.station.unknown"));
                    return;
                }
                startFollowing(ctx, store, ref, player, new CompassFollow.Target(world.getName(),
                        CompassFollow.stationId(s.origin.x, s.origin.y, s.origin.z), s.name));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot follow the station");
                Telemetry.error("map.follow", e, null, "station");
            }
        }
    }

    /** Follows a village or hamlet the player knows on the compass, from the menu of its map marker. */
    static final class FollowSettlement extends AbstractPlayerCommand {
        private final RequiredArg<Integer> x;
        private final RequiredArg<Integer> z;

        FollowSettlement() {
            super("followSettlement", Texts.cmd("map.followSettlement.desc"));
            requireNoPermission();
            this.x = withRequiredArg("x", Texts.cmd("map.shareSettlement.x"), ArgTypes.INTEGER);
            this.z = withRequiredArg("z", Texts.cmd("map.shareSettlement.z"), ArgTypes.INTEGER);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                VillageLocks.Settlement s = VillageLocks.placeAt(world.getName(), x.get(ctx), z.get(ctx));
                if (s == null || s.place == null || s.name == null) {
                    ctx.sendMessage(Texts.t("map.settlement.notFound"));
                    return;
                }
                if (!KnownSettlements.get().known(world.getName(), player.getUuid(), s.id)) {
                    ctx.sendMessage(Texts.t("map.settlement.unknown"));
                    return;
                }
                startFollowing(ctx, store, ref, player,
                        new CompassFollow.Target(world.getName(), CompassFollow.settlementId(s.id), s.name));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot follow the settlement");
                Telemetry.error("map.follow", e, null, "settlement");
            }
        }
    }

    /** Stops following the place the compass keeps, from the menu of its map marker. */
    static final class Unfollow extends AbstractPlayerCommand {
        Unfollow() {
            super("unfollow", Texts.cmd("map.unfollow.desc"));
            requireNoPermission();
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                CompassFollow.Target before = CompassFollow.unfollow(player.getUuid());
                if (before == null) {
                    ctx.sendMessage(Texts.t("map.follow.none"));
                    return;
                }
                ctx.sendMessage(Texts.t("map.follow.stopped").param("name", before.name()));
                CompassFollow.refreshLater(player.getUuid(), before.markerId());
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot stop following");
                Telemetry.error("map.follow", e, null, "unfollow");
            }
        }
    }

    /** The id as a UUID, null if it is not one. */
    static UUID parseId(String raw) {
        try {
            return raw == null ? null : UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** True if the player may change the sharing: an op, or the owner. */
    static boolean canToggle(Ownership own, UUID player, boolean op) {
        return op || (own.owner() != null && own.owner().equals(player));
    }

    /** Shares a station the player knows with every player of the world, from the menu of its map marker. */
    static final class ShareStation extends AbstractPlayerCommand {
        private final RequiredArg<Integer> x;
        private final RequiredArg<Integer> y;
        private final RequiredArg<Integer> z;

        ShareStation() {
            super("shareStation", Texts.cmd("map.shareStation.desc"));
            requireNoPermission();
            this.x = withRequiredArg("x", Texts.cmd("map.shareStation.x"), ArgTypes.INTEGER);
            this.y = withRequiredArg("y", Texts.cmd("map.shareStation.y"), ArgTypes.INTEGER);
            this.z = withRequiredArg("z", Texts.cmd("map.shareStation.z"), ArgTypes.INTEGER);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                if (!TransitSettings.markerSharing()) {
                    ctx.sendMessage(Texts.t("map.sharingOff"));
                    return;
                }
                TransitNetwork.Station s = TransitNetwork.get().at(world.getName(), new Vector3i(x.get(ctx), y.get(ctx), z.get(ctx)));
                if (s == null || s.quay == null) {
                    ctx.sendMessage(Texts.t("map.station.notFound"));
                    return;
                }
                SkyLog.Reached key = new SkyLog.Reached(s.origin.x, s.origin.y, s.origin.z);
                KnownStations known = KnownStations.get();
                if (!known.known(world.getName(), player.getUuid(), key)) {
                    ctx.sendMessage(Texts.t("map.station.unknown"));
                    return;
                }
                if (!known.share(world.getName(), key)) {
                    ctx.sendMessage(Texts.t("map.station.alreadyShared").param("station", s.name));
                    return;
                }
                known.save();
                ctx.sendMessage(Texts.t("map.station.shared").param("station", s.name));
                // A station that belongs to a village or hamlet shares the place with it.
                VillageLocks.Settlement owner = null;
                try {
                    VillageLocks.Settlement o = VillageLocks.ownerOfStation(world.getName(), s.origin.x, s.origin.y, s.origin.z);
                    if (o != null && o.place != null && o.name != null) {
                        KnownSettlements places = KnownSettlements.get();
                        places.share(world.getName(), o.id);
                        places.save();
                        owner = o;
                    }
                } catch (RuntimeException e) {
                    LOGGER.at(Level.WARNING).withCause(e).log("Cannot share the village of the station");
                    Telemetry.error("settlement.share", e, null, "station");
                }
                for (PlayerRef other : world.getPlayerRefs()) {
                    if (!other.isValid() || other.getUuid().equals(player.getUuid())) {
                        continue;
                    }
                    boolean stationKnown = known.knownPersonally(world.getName(), other.getUuid(), key);
                    if (owner != null) {
                        // Whoever knows the station learns the place in silence, so only a player who knows neither gets the title.
                        if (!stationKnown && !KnownSettlements.get().knownPersonally(world.getName(), other.getUuid(), owner.id)) {
                            SettlementDiscovery.showShared(other, owner, player.getUsername());
                        }
                    } else if (!stationKnown) {
                        StationDiscovery.showShared(other, s.name, player.getUsername());
                    }
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot share the station");
                Telemetry.error("map.shareStation", e, null, null);
                ctx.sendMessage(Texts.t("map.station.error"));
            }
        }
    }

    /** Shares a village or hamlet the player knows with every player of the world, from the menu of its map marker. */
    static final class ShareSettlement extends AbstractPlayerCommand {
        private final RequiredArg<Integer> x;
        private final RequiredArg<Integer> z;

        ShareSettlement() {
            super("shareSettlement", Texts.cmd("map.shareSettlement.desc"));
            requireNoPermission();
            this.x = withRequiredArg("x", Texts.cmd("map.shareSettlement.x"), ArgTypes.INTEGER);
            this.z = withRequiredArg("z", Texts.cmd("map.shareSettlement.z"), ArgTypes.INTEGER);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                if (!TransitSettings.markerSharing()) {
                    ctx.sendMessage(Texts.t("map.sharingOff"));
                    return;
                }
                VillageLocks.Settlement s = VillageLocks.placeAt(world.getName(), x.get(ctx), z.get(ctx));
                GeneratedSettlement.Place p = s == null ? null : s.place;
                String name = s == null ? null : s.name;
                if (p == null || name == null) {
                    ctx.sendMessage(Texts.t("map.settlement.notFound"));
                    return;
                }
                KnownSettlements known = KnownSettlements.get();
                if (!known.known(world.getName(), player.getUuid(), s.id)) {
                    ctx.sendMessage(Texts.t("map.settlement.unknown"));
                    return;
                }
                if (!known.share(world.getName(), s.id)) {
                    ctx.sendMessage(Texts.t("map.settlement.alreadyShared").param("name", name));
                    return;
                }
                known.save();
                ctx.sendMessage(Texts.t("map.settlement.shared").param("name", name));
                for (PlayerRef other : world.getPlayerRefs()) {
                    if (other.isValid() && !other.getUuid().equals(player.getUuid())
                            && !known.knownPersonally(world.getName(), other.getUuid(), s.id)) {
                        SettlementDiscovery.showShared(other, s, player.getUsername());
                    }
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot share the settlement");
                Telemetry.error("settlement.share", e, null, null);
                ctx.sendMessage(Texts.t("map.settlement.error"));
            }
        }
    }

    static final class Share extends AbstractPlayerCommand {
        private final boolean share;
        private final RequiredArg<String> id;

        Share(boolean share) {
            super(share ? "share" : "unshare", Texts.cmd(share ? "map.share.desc" : "map.unshare.desc"));
            this.share = share;
            requireNoPermission();
            this.id = withRequiredArg("id", Texts.cmd("map.id.desc"), ArgTypes.STRING);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            if (!TransitSettings.markerSharing()) {
                ctx.sendMessage(Texts.t("map.sharingOff"));
                return;
            }
            UUID sid = parseId(id.get(ctx));
            Ownership own = sid == null ? null : find(sid);
            if (own == null) {
                ctx.sendMessage(Texts.t("map.notFound"));
                return;
            }
            if (own.owner() == null) {
                ctx.sendMessage(Texts.t("map.noOwner"));
                return;
            }
            if (!canToggle(own, player.getUuid(), StructureRemoval.isOp(player.getUuid()))) {
                ctx.sendMessage(Texts.t("map.notOwner"));
                return;
            }
            BalloonRegistry.setShared(sid, share);
            for (BalloonFlight f : BalloonManager.get().flights()) {
                if (sid.equals(f.ownership.id())) {
                    f.ownership = f.ownership.withShared(share);
                }
            }
            for (AirshipFlight f : AirshipManager.get().flights()) {
                if (sid.equals(f.ownership.id())) {
                    f.ownership = f.ownership.withShared(share);
                }
            }
            ctx.sendMessage(Texts.t(share ? "map.shared" : "map.unshared"));
        }

        /** Ownership of the structure with this id: registry first, then the flights. Null if unknown. */
        private static Ownership find(UUID sid) {
            BalloonRegistry.Entry e = BalloonRegistry.byId(sid);
            if (e != null) {
                return e.ownership();
            }
            for (BalloonFlight f : BalloonManager.get().flights()) {
                if (sid.equals(f.ownership.id())) {
                    return f.ownership;
                }
            }
            for (AirshipFlight f : AirshipManager.get().flights()) {
                if (sid.equals(f.ownership.id())) {
                    return f.ownership;
                }
            }
            return null;
        }
    }
}
