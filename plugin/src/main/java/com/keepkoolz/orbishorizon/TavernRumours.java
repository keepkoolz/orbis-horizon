package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.keepkoolz.orbishorizon.api.RumourPlace;
import com.keepkoolz.orbishorizon.api.ResidentSpec;

import java.util.Random;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The conversations of the rumours: the barkeeper who points at the client of the day, and the client who tells a vague version with
 * empty hands or, against a tankard, puts the place on the map. Everything here runs on the thread of the world and never throws.
 */
final class TavernRumours {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Random RANDOM = new Random();
    /** Prefix of the identifiers of the tankards the barkeeper sells. */
    static final String MUG_PREFIX = "Orbis_Village_Mug_";

    private TavernRumours() {
    }

    /** True for the tankard of a tavern: an item whose identifier starts with {@link #MUG_PREFIX}. Pure. */
    static boolean isMug(ItemStack stack) {
        return stack != null && !stack.isEmpty() && isMug(stack.getItemId());
    }

    /** Same, from the identifier of an item. Pure. */
    static boolean isMug(String itemId) {
        return itemId != null && itemId.startsWith(MUG_PREFIX);
    }

    /** Day number of the world clock, the same as the one that draws the pilot. */
    private static long today(Store<EntityStore> store) {
        WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
        return ResidentDraw.dayOf(time.getGameTime());
    }

    // ------------------------------------------------------------------ the barkeeper

    /**
     * The player asked the barkeeper of a tavern or an inn for the news: the chat tells who knows something today and where he sits,
     * once the search for the structures of the game around the tavern is over and this player has a place to be told. Otherwise it
     * answers that nobody has anything, or (while the search runs) that it is thinking. {@code placeId} is the place id of the barkeeper.
     */
    static void askBarkeeper(World world, Store<EntityStore> store, PlayerRef ref, String placeId) {
        try {
            RumourStore rumours = RumourService.get().store();
            String worldName = world.getName();
            ResidentSpec bar = VillageResidents.specById(worldName, placeId);
            VillageResidents.Tavern tavern = bar == null ? null : VillageResidents.tavernOf(worldName, bar);
            if (rumours == null || tavern == null) {
                ref.sendMessage(Texts.t("rumour.barkeeper.nobody"));
                return;
            }
            long day = today(store);
            PlayerRumours view = rumours.view(worldName, ref.getUuid());
            if (view.active().size() >= PlayerRumours.MAX_ACTIVE) {
                ref.sendMessage(Texts.t("rumour.barkeeper.full"));
                return;
            }
            if (view.heardToday(tavern.id(), day)) {
                ref.sendMessage(Texts.t("rumour.barkeeper.alreadyToday"));
                return;
            }
            VillageResidents.Gossip client = VillageResidents.gossipOf(world, bar, day);
            if (client == null) {
                ref.sendMessage(Texts.t("rumour.barkeeper.nobody"));
                return;
            }
            RumourService service = RumourService.get();
            service.prepare(world, tavern.id(), day, tavern.x(), tavern.z());
            if (!service.ready(tavern.id(), day)) {
                // The search is still running: the barkeeper does not point at a client before knowing whether this player has anything to hear.
                ref.sendMessage(Texts.t("rumour.barkeeper.thinking"));
                return;
            }
            if (service.draw(world, tavern.id(), day, tavern.x(), tavern.z(), ref.getUuid()) == null) {
                ref.sendMessage(Texts.t("rumour.barkeeper.nobody"));
                return;
            }
            Message spot = Texts.t(TavernClients.spotKey(TavernClients.seatAtBar(client.key()), client.floor()));
            int variant = 1 + RANDOM.nextInt(RumourTexts.POINTS_TO_VARIANTS);
            String gender = client.gender() == PilotLook.Gender.MALE ? "male" : "female";
            VillageResidents.reveal(world, tavern.id(), ref.getUuid(), day);
            ref.sendMessage(Texts.t("rumour.barkeeper.pointsTo" + variant + "." + gender).param("name", client.name()).param("spot", spot));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Rumours: the barkeeper could not answer");
            Telemetry.error("rumours", e, null, "barkeeper");
        }
    }

    // ------------------------------------------------------------------ the client of the day

    /**
     * A player talks to a seated client. Returns false when the client is not the client of the day (the caller gives the usual line),
     * true once the rumour conversation has answered (or failed, which is logged).
     */
    static boolean talkToClient(World world, Store<EntityStore> store, Ref<EntityStore> player, Ref<EntityStore> target, PlayerRef ref,
                                ResidentSpec spec, UUID npc) {
        try {
            RumourService service = RumourService.get();
            RumourStore rumours = service.store();
            String key = VillageResidents.placeKeyOf(world, npc);
            if (rumours == null || key == null) {
                return false;
            }
            long day = today(store);
            VillageResidents.Gossip client = VillageResidents.gossipOf(world, spec, day);
            VillageResidents.Tavern tavern = client == null ? null : VillageResidents.tavernOf(world.getName(), spec);
            if (client == null || tavern == null || !key.equals(client.key())
                    || !VillageResidents.askedToday(world, tavern.id(), ref.getUuid(), day)) {
                return false; // not the client of the day, or this player has not asked the barkeeper yet: the usual line
            }
            VillageResidents.lookAt(world, store, target, player, spec);
            InventoryComponent.Hotbar hotbar = store.getComponent(player, InventoryComponent.Hotbar.getComponentType());
            boolean mug = hotbar != null && isMug(hotbar.getActiveItem());
            String worldName = world.getName();
            UUID who = ref.getUuid();
            if (mug) {
                PlayerRumours.Refusal early = rumours.refusalFromTavern(worldName, who, tavern.id(), day, "");
                if (early != null) {
                    ref.sendMessage(refusalText(early));
                    return true;
                }
            } else if (rumours.view(worldName, who).heardToday(tavern.id(), day)) {
                ref.sendMessage(refusalText(PlayerRumours.Refusal.ALREADY_TODAY));
                return true;
            }
            service.prepare(world, tavern.id(), day, tavern.x(), tavern.z());
            if (!service.ready(tavern.id(), day)) {
                ref.sendMessage(Texts.t("rumour.patron.thinking").param("name", client.name()));
                return true;
            }
            RumourPlace place = service.draw(world, tavern.id(), day, tavern.x(), tavern.z(), who);
            if (place == null) {
                ref.sendMessage(Texts.t("rumour.patron.nothing").param("name", client.name()));
                return true;
            }
            if (!mug) {
                ref.sendMessage(RumourTexts.vague(place, client.name(), tavern.x(), tavern.z(), RANDOM.nextInt(RumourTexts.VAGUE_VARIANTS)));
                return true;
            }
            PlayerRumours.Refusal refusal = rumours.refusalFromTavern(worldName, who, tavern.id(), day, place.id());
            if (refusal != null) {
                ref.sendMessage(refusalText(refusal));
                return true;
            }
            String mugId = takeMug(hotbar);
            if (mugId == null) {
                return true;
            }
            boolean precise = RumourDraw.favouriteDrink(RANDOM);
            int[] centre = precise ? new int[]{place.x(), place.z()} : RumourDraw.zoneCentre(place.x(), place.z(), RANDOM);
            PlayerRumours.Active rumour = new PlayerRumours.Active(RumourDraw.shortId(place.id()), place.id(), place.kind(), place.name(),
                    place.x(), place.y(), place.z(), precise, centre[0], centre[1], client.name(), day, null);
            refusal = rumours.addFromTavern(worldName, who, rumour, tavern.id(), day);
            if (refusal != null) {
                hotbar.getInventory().addItemStack(new ItemStack(mugId, 1)); // not reached on the thread of the world: the tankard comes back
                ref.sendMessage(refusalText(refusal));
                return true;
            }
            ref.sendMessage(Texts.t(precise ? "rumour.patron.favourite" : "rumour.patron.thanks")
                    .param("name", client.name()));
            return true;
        } catch (RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Rumours: the client could not answer");
            Telemetry.error("rumours", e, null, "client");
            return true;
        }
    }

    /** Takes one tankard from the held slot, read again just before. Returns its item id, or null when none was taken. */
    private static String takeMug(InventoryComponent.Hotbar hotbar) {
        ItemContainer inventory = hotbar.getInventory();
        short slot = (short) hotbar.getActiveSlot();
        ItemStack now = inventory.getItemStack(slot);
        if (!isMug(now)) {
            return null;
        }
        String id = now.getItemId();
        return inventory.removeItemStackFromSlot(slot, 1, true, false).succeeded() ? id : null;
    }

    private static Message refusalText(PlayerRumours.Refusal refusal) {
        return switch (refusal) {
            case FULL -> Texts.t("rumour.patron.full");
            case ALREADY_TODAY -> Texts.t("rumour.patron.alreadyTold");
            case ALREADY_ACTIVE, ALREADY_VERIFIED -> Texts.t("rumour.patron.nothing");
        };
    }
}
