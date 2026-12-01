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

import java.util.logging.Level;

/**
 * /orbishorizon rumour share|forget <id>: sharing and forgetting of a rumour carried by the player, open to every player (they are
 * the entries of the menu of the map marker of the rumour).
 */
public final class RumourCommand extends AbstractCommandCollection {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public RumourCommand() {
        super("rumour", Texts.cmd("rumour.desc"));
        requireNoPermission();
        addSubCommand(new Share());
        addSubCommand(new Forget());
    }

    /** Gives a copy of a rumour to every other player of the world who can take it. */
    static final class Share extends AbstractPlayerCommand {
        private final RequiredArg<String> id;

        Share() {
            super("share", Texts.cmd("rumour.share.desc"));
            requireNoPermission();
            this.id = withRequiredArg("id", Texts.cmd("rumour.id.desc"), ArgTypes.STRING);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                if (!TransitSettings.markerSharing()) {
                    ctx.sendMessage(Texts.t("map.sharingOff"));
                    return;
                }
                RumourStore rumours = RumourService.get().store();
                PlayerRumours.Active rumour = rumours == null ? null : rumours.view(world.getName(), player.getUuid()).activeById(id.get(ctx).trim());
                if (rumour == null) {
                    ctx.sendMessage(Texts.t("rumour.unknown"));
                    return;
                }
                int given = 0;
                for (PlayerRef other : world.getPlayerRefs()) {
                    if (!other.isValid() || other.getUuid().equals(player.getUuid())) {
                        continue;
                    }
                    PlayerRumours.Active copy = PlayerRumours.sharedCopy(rumour, player.getUsername());
                    if (rumours.receive(world.getName(), other.getUuid(), copy) == null) {
                        given++;
                        other.sendMessage(Texts.t("rumour.share.received").param("player", player.getUsername())
                                .param("kind", RumourTexts.kindName(rumour.kind())));
                    }
                }
                ctx.sendMessage(Texts.t("rumour.share.done").param("count", given));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot share the rumour");
                Telemetry.error("rumours", e, null, "share");
                ctx.sendMessage(Texts.t("rumour.error"));
            }
        }
    }

    /** Forgets a rumour the player carries. */
    static final class Forget extends AbstractPlayerCommand {
        private final RequiredArg<String> id;

        Forget() {
            super("forget", Texts.cmd("rumour.forget.desc"));
            requireNoPermission();
            this.id = withRequiredArg("id", Texts.cmd("rumour.id.desc"), ArgTypes.STRING);
        }

        @Override
        protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            try {
                RumourStore rumours = RumourService.get().store();
                if (rumours != null && rumours.forget(world.getName(), player.getUuid(), id.get(ctx).trim())) {
                    ctx.sendMessage(Texts.t("rumour.forgotten"));
                } else {
                    ctx.sendMessage(Texts.t("rumour.unknown"));
                }
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Cannot forget the rumour");
                Telemetry.error("rumours", e, null, "forget");
                ctx.sendMessage(Texts.t("rumour.error"));
            }
        }
    }
}
