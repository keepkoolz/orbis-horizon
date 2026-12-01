package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The album of the explorer's journal, drawn as an open book. The index (left page) lists the families the player has started, a family page shows one slot per
 * piece of furniture and the detail of the chosen slot. Every text sent comes from JournalView, so nothing of a family the
 * player has not started reaches the client, and every event is checked against the album again.
 */
final class JournalPage extends InteractiveCustomUIPage<JournalPage.Data> {

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add()
                .build();
        String action;
        String key;
    }

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** The family page shown, null for the index. */
    private String familyId;
    /** The item chosen on the family page, null for none. */
    private String selected;
    /** Whether the station map is shown instead of the index or a family page. */
    private boolean mapMode;
    /** Whether the rumours view is shown instead of the index or a family page. */
    private boolean rumoursMode;
    /** The id of the rumour waiting for the player to confirm that it is struck out, null for none. */
    private String pendingStrike;
    /** The place of the memory waiting for the player to confirm that it is erased, null for none. */
    private String pendingErase;
    /** The departure picked on the map, memory only. */
    private final JournalMap.Selection selection = new JournalMap.Selection();

    JournalPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        try {
            DiscoveryStore.Album album = DiscoveryStore.get(playerRef.getUuid());
            cmd.append("Pages/Journal.ui");
            cmd.set("#JournalTitle.Text", Texts.ui("journal.title"));
            cmd.set("#Lore.Visible", false);
            cmd.set("#Counter.Visible", false);
            cmd.set("#Titles.Visible", false);
            cmd.set("#Empty.Visible", false);
            cmd.set("#Intro.Visible", false);
            cmd.set("#IntroSpacer.Visible", false);
            cmd.set("#Detail.Visible", false);
            cmd.set("#Grid.Visible", false);
            cmd.set("#BookmarkRow.Visible", false);
            cmd.set("#PrevButton.Visible", false);
            cmd.set("#NextButton.Visible", false);
            if (familyId != null && JournalView.slots(album, familyId).isEmpty()) {
                familyId = null;
                selected = null;
            }
            cmd.clear("#List");
            cmd.clear("#Slots");
            String worldName = store.getExternalData().getWorld().getName();
            if (rumoursMode && !JournalRumours.available(worldName, playerRef.getUuid())) {
                rumoursMode = false;
            }
            if (rumoursMode) {
                JournalRumours.build(cmd, events, worldName, playerRef.getUuid(), pendingStrike, pendingErase);
            } else if (mapMode) {
                cmd.set("#List.Visible", false);
                World world = store.getExternalData().getWorld();
                double px = Double.NaN, pz = Double.NaN;
                TransformComponent t = ref == null ? null : store.getComponent(ref, TransformComponent.getComponentType());
                if (t != null) {
                    px = t.getPosition().x;
                    pz = t.getPosition().z;
                }
                JournalMap.build(cmd, events, world, world.getName(), playerRef.getUuid(), album, selection,
                        BalloonManager.defaultHorizontalSpeed(world, store), BalloonManager.defaultDescentSpeed(world, store), px, pz);
            } else if (familyId == null) {
                buildIndex(cmd, events, album, worldName);
            } else {
                buildFamily(cmd, events, album);
            }
        } catch (Throwable t) {
            LOGGER.at(Level.WARNING).withCause(t).log("Journal page not built");
            Telemetry.error("discovery", t, "journal", "build");
            closeQuietly();
        }
    }

    private void buildIndex(UICommandBuilder cmd, UIEventBuilder events, DiscoveryStore.Album album, String worldName) {
        List<JournalView.IndexRow> rows = JournalView.index(album);
        boolean mapEntry = !JournalMap.knownBalloonStations(worldName, playerRef.getUuid()).isEmpty();
        cmd.set("#Intro.Visible", true);
        cmd.set("#IntroSpacer.Visible", true);
        cmd.set("#IntroHeading.Text", Texts.ui("journal.intro.heading"));
        cmd.set("#IntroOpening.Text", Texts.ui("journal.intro.opening"));
        cmd.set("#IntroBody.Text", Texts.ui("journal.intro.body"));
        cmd.set("#IntroAdvice.Text", Texts.ui("journal.intro.advice"));
        cmd.set("#IntroSignature.Text", Texts.ui("journal.intro.signature"));
        boolean rumourEntry = JournalRumours.available(worldName, playerRef.getUuid());
        if (rows.isEmpty() && !mapEntry && !rumourEntry) {
            cmd.set("#Empty.Visible", true);
            cmd.set("#Empty.Text", Texts.ui("journal.empty"));
            return;
        }
        List<String> titles = JournalView.earnedTitles(album);
        if (!titles.isEmpty()) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < titles.size(); i++) {
                line.append(i == 0 ? "" : ", ");
                line.append(translate(playerRef.getLanguage(), Texts.CHAT + FurnitureDiscovery.familyTitleKey(titles.get(i))));
            }
            cmd.set("#Titles.Visible", true);
            cmd.set("#Titles.Text", line.toString());
        }
        int n = 0;
        if (mapEntry) {
            n = appendHeader(cmd, n, "journal.section.travel", "#IconTravel");
            cmd.append("#List", "Pages/Journal_IndexEntry.ui");
            String sel = "#List[" + n++ + "]";
            cmd.set(sel + " #Name.Text", Texts.ui("journal.map.entry"));
            cmd.set(sel + " #Count.Text", "");
            cmd.set(sel + " #Title.Text", "");
            events.addEventBinding(CustomUIEventBindingType.Activating, sel, EventData.of("Action", "Map"));
        }
        if (rumourEntry) {
            n = appendHeader(cmd, n, "journal.section.rumours", "#IconTavern");
            cmd.append("#List", "Pages/Journal_IndexEntry.ui");
            String sel = "#List[" + n++ + "]";
            cmd.set(sel + " #Name.Text", Texts.ui("journal.rumours.entry"));
            cmd.set(sel + " #Count.Text", "");
            cmd.set(sel + " #Title.Text", "");
            events.addEventBinding(CustomUIEventBindingType.Activating, sel, EventData.of("Action", "Rumours"));
        }
        if (!rows.isEmpty()) {
            n = appendHeader(cmd, n, "journal.section.album", "#IconAlbum");
        }
        for (JournalView.IndexRow row : rows) {
            cmd.append("#List", "Pages/Journal_IndexEntry.ui");
            String sel = "#List[" + n++ + "]";
            cmd.set(sel + " #Name.Text", Texts.t(FurnitureDiscovery.familyNameKey(row.familyId())));
            cmd.set(sel + " #Count.Text", row.found() + " / " + row.total());
            if (row.titled()) {
                cmd.set(sel + " #Title.Text", Texts.t(FurnitureDiscovery.familyTitleKey(row.familyId())));
            } else {
                cmd.set(sel + " #Title.Text", "");
            }
            events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                    new EventData().append("Action", "Family").append("Key", row.familyId()));
        }
    }

    /** Appends the title of a section of the index, with its vignette, at position {@code n} of the list; returns the next position. */
    private static int appendHeader(UICommandBuilder cmd, int n, String key, String icon) {
        cmd.append("#List", "Pages/Journal_IndexHeader.ui");
        cmd.set("#List[" + n + "] #Text.Text", Texts.ui(key));
        cmd.set("#List[" + n + "] " + icon + ".Visible", true);
        return n + 1;
    }

    private void buildFamily(UICommandBuilder cmd, UIEventBuilder events, DiscoveryStore.Album album) {
        List<JournalView.Slot> slots = JournalView.slots(album, familyId);
        FurnitureDiscovery.Family family = FurnitureDiscovery.family(familyId);
        int found = album.found(familyId);
        cmd.set("#BookmarkRow.Visible", true);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Bookmark", EventData.of("Action", "Back"));
        if (JournalView.previousFamily(album, familyId) != null) {
            cmd.set("#PrevButton.Visible", true);
            cmd.set("#PrevLabel.Text", "\u2039");
            events.addEventBinding(CustomUIEventBindingType.Activating, "#PrevButton", EventData.of("Action", "Prev"));
        }
        if (JournalView.nextFamily(album, familyId) != null) {
            cmd.set("#NextButton.Visible", true);
            cmd.set("#NextLabel.Text", "\u203A");
            events.addEventBinding(CustomUIEventBindingType.Activating, "#NextButton", EventData.of("Action", "Next"));
        }
        cmd.set("#Grid.Visible", true);
        cmd.set("#JournalTitle.Text", Texts.t(FurnitureDiscovery.familyNameKey(familyId)));
        cmd.set("#Lore.Visible", true);
        cmd.set("#Lore.Text", Texts.t(FurnitureDiscovery.familyLoreKey(familyId)));
        cmd.set("#Counter.Visible", true);
        cmd.set("#Counter.Text", found + " / " + family.items().size());
        if (album.titles().contains(familyId)) {
            cmd.set("#Titles.Visible", true);
            cmd.set("#Titles.Text", Texts.t(FurnitureDiscovery.familyTitleKey(familyId)));
        }
        for (int i = 0; i < slots.size(); i++) {
            JournalView.Slot slot = slots.get(i);
            String sel = "#Slots[" + i + "]";
            if (slot.itemId() == null) {
                cmd.append("#Slots", "Pages/Journal_SlotEmpty.ui");
                cmd.set(sel + " #Name.Text", "?");
                continue;
            }
            cmd.append("#Slots", "Pages/Journal_Slot.ui");
            cmd.set(sel + " #Icon.ItemId", slot.itemId());
            cmd.set(sel + " #Name.Text", Texts.t(FurnitureDiscovery.itemNameKey(slot.itemId())));
            events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                    new EventData().append("Action", "Slot").append("Key", slot.itemId()));
        }
        fillDetail(cmd, slots);
    }

    /** Shows the detail panel of the chosen slot, nothing when no found slot is chosen. */
    private void fillDetail(UICommandBuilder cmd, List<JournalView.Slot> slots) {
        JournalView.Slot chosen = null;
        for (JournalView.Slot s : slots) {
            if (s.itemId() != null && s.itemId().equals(selected)) {
                chosen = s;
            }
        }
        if (chosen != null) {
            cmd.set("#Detail.Visible", true);
            cmd.set("#DetailName.Text", Texts.t(FurnitureDiscovery.itemNameKey(chosen.itemId())));
            cmd.set("#DetailFamily.Text", Texts.t(FurnitureDiscovery.familyNameKey(familyId)));
            DiscoveryStore.Entry e = chosen.entry();
            cmd.set("#DetailFound.Text", Texts.ui("journal.foundAt").param("x", e.x()).param("y", e.y()).param("z", e.z()));
            cmd.set("#DetailLore.Text", Texts.t(FurnitureDiscovery.itemLoreKey(chosen.itemId())));
            cmd.set("#DetailCraft.Text", Texts.ui("journal.craftable"));
        }
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        boolean keepOpen = false;
        boolean rebuild = true;
        try {
            DiscoveryStore.Album album = DiscoveryStore.get(playerRef.getUuid());
            String action = data.action == null ? "" : data.action;
            switch (action) {
                case "Family" -> {
                    // A forged family id, or one the player has not started, is ignored.
                    if (data.key != null && !JournalView.slots(album, data.key).isEmpty()) {
                        familyId = data.key;
                        selected = null;
                    }
                    keepOpen = true;
                }
                case "Slot" -> {
                    if (familyId != null && data.key != null && JournalView.slots(album, familyId).stream()
                            .anyMatch(s -> data.key.equals(s.itemId()))) {
                        selected = data.key;
                        // Only the detail panel changes: a partial update keeps the scroll position of the grid.
                        UICommandBuilder detail = new UICommandBuilder();
                        fillDetail(detail, JournalView.slots(album, familyId));
                        sendUpdate(detail, false);
                    }
                    rebuild = false;
                    keepOpen = true;
                }
                case "Prev", "Next" -> {
                    String target = familyId == null ? null : "Prev".equals(action)
                            ? JournalView.previousFamily(album, familyId) : JournalView.nextFamily(album, familyId);
                    if (target != null) {
                        familyId = target;
                        selected = null;
                    }
                    keepOpen = true;
                }
                case "Back" -> {
                    familyId = null;
                    selected = null;
                    mapMode = false;
                    rumoursMode = false;
                    pendingStrike = null;
                    pendingErase = null;
                    selection.reset();
                    keepOpen = true;
                }
                case "Rumours" -> {
                    // Only a player who has a rumour or a memory in this world enters the view.
                    if (JournalRumours.available(store.getExternalData().getWorld().getName(), playerRef.getUuid())) {
                        rumoursMode = true;
                        pendingStrike = null;
                        pendingErase = null;
                        mapMode = false;
                        familyId = null;
                        selected = null;
                    }
                    keepOpen = true;
                }
                case "Strike" -> {
                    if (rumoursMode && data.key != null) {
                        pendingStrike = data.key;
                        pendingErase = null;
                    }
                    keepOpen = true;
                }
                case "StrikeNo" -> {
                    pendingStrike = null;
                    keepOpen = true;
                }
                case "StrikeYes" -> {
                    // Only the rumour that was asked about is struck out, and a stale id changes nothing.
                    if (rumoursMode && data.key != null && data.key.equals(pendingStrike)) {
                        RumourService.get().store().forget(store.getExternalData().getWorld().getName(), playerRef.getUuid(), data.key);
                    }
                    pendingStrike = null;
                    pendingErase = null;
                    keepOpen = true;
                }
                case "Erase" -> {
                    if (rumoursMode && data.key != null) {
                        pendingErase = data.key;
                        pendingStrike = null;
                    }
                    keepOpen = true;
                }
                case "EraseNo" -> {
                    pendingErase = null;
                    keepOpen = true;
                }
                case "EraseYes" -> {
                    // The memory is only hidden: the place stays known, so no tavern offers it again.
                    if (rumoursMode && data.key != null && data.key.equals(pendingErase)) {
                        RumourService.get().store().hideMemory(store.getExternalData().getWorld().getName(), playerRef.getUuid(), data.key);
                    }
                    pendingErase = null;
                    keepOpen = true;
                }
                case "Map" -> {
                    World world = store.getExternalData().getWorld();
                    if (!JournalMap.knownBalloonStations(world.getName(), playerRef.getUuid()).isEmpty()) {
                        mapMode = true;
                        selection.reset();
                    }
                    keepOpen = true;
                }
                case "Station", "Step", "Clear", "Recalc", "ShowRoute", "ShowMap" -> {
                    if (mapMode) {
                        try {
                            mapEvent(action, data.key, store);
                        } catch (Throwable t) {
                            // The page stays open and is rebuilt from the saved state.
                            LOGGER.at(Level.WARNING).withCause(t).log("Journal map event failed");
                            Telemetry.error("discovery", t, "journal", "map");
                        }
                    }
                    keepOpen = true;
                }
                default -> {
                }
            }
            if (keepOpen && rebuild) {
                rebuild();
            }
        } catch (Throwable t) {
            LOGGER.at(Level.WARNING).withCause(t).log("Journal event failed");
            Telemetry.error("discovery", t, "journal", "event");
            keepOpen = false;
        } finally {
            if (!keepOpen) {
                closeQuietly();
            }
        }
    }

    /** A click on the map page: a station, a leg of the kept route, a button. Forged keys are ignored. */
    private void mapEvent(String action, String key, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        String worldName = world.getName();
        UUID player = playerRef.getUuid();
        DiscoveryStore.Album album = DiscoveryStore.get(player);
        // Station clicks come from the map view, the other buttons from the route view.
        boolean routeView = selection.routeView;
        boolean toggle = "ShowRoute".equals(action) || "ShowMap".equals(action);
        if (!toggle && "Station".equals(action) == routeView) {
            return;
        }
        switch (action) {
            case "ShowRoute" -> {
                if (!routeView && (selection.first != null || selection.failedPath != null || album.route(worldName) != null)) {
                    selection.routeView = true;
                }
            }
            case "ShowMap" -> selection.routeView = false;
            case "Clear" -> {
                album.clearRoute(worldName);
                DiscoveryStore.saveRoutes(player);
                selection.reset();
            }
            case "Step" -> {
                DiscoveryStore.Route route = album.route(worldName);
                int step = -1;
                try {
                    step = key == null ? -1 : Integer.parseInt(key.trim());
                } catch (NumberFormatException e) {
                    // forged key, ignored below
                }
                if (JournalMap.acceptStep(route, step)) {
                    album.setRoute(new DiscoveryStore.Route(worldName, route.steps(), JournalMap.toggledDone(route.done(), step)));
                    DiscoveryStore.saveRoutes(player);
                }
            }
            case "Recalc" -> recalc(album, world, store);
            default -> station(album, world, store, key);
        }
    }

    private void station(DiscoveryStore.Album album, World world, Store<EntityStore> store, String key) {
        String worldName = world.getName();
        List<StationRoutes.Node> nodes = JournalMap.nodes(JournalMap.knownBalloonStations(worldName, playerRef.getUuid()));
        Set<Vector3i> known = new HashSet<>();
        for (StationRoutes.Node n : nodes) {
            known.add(n.origin());
        }
        Vector3i picked = JournalMap.acceptStation(known, key);
        if (picked == null) {
            return;
        }
        selection.failedPath = null;
        selection.failedClosest = null;
        if (selection.first == null) {
            selection.first = picked;
            return;
        }
        if (selection.first.equals(picked)) {
            selection.first = null;
            return;
        }
        int from = JournalMap.indexOf(nodes, selection.first);
        int to = JournalMap.indexOf(nodes, picked);
        selection.first = null;
        if (from < 0 || to < 0) {
            return;
        }
        applyPlan(album, nodes, from, to, world, store);
    }

    /** Plans from one station to another: a found plan replaces the kept route, otherwise the page shows the closest station reached. */
    private void applyPlan(DiscoveryStore.Album album, List<StationRoutes.Node> nodes, int from, int to, World world, Store<EntityStore> store) {
        StationRoutes.Plan plan = StationRoutes.plan(nodes, from, to, TransitSettings.transitMaxMinutes() * 60.0,
                BalloonManager.defaultHorizontalSpeed(world, store), BalloonManager.defaultDescentSpeed(world, store));
        List<Vector3i> origins = new ArrayList<>();
        for (int i : plan.path()) {
            origins.add(nodes.get(i).origin());
        }
        if (plan.found()) {
            album.setRoute(new DiscoveryStore.Route(world.getName(), origins, 0));
            DiscoveryStore.saveRoutes(playerRef.getUuid());
        } else {
            selection.failedPath = origins;
            selection.failedClosest = nodes.get(plan.closest()).origin();
        }
    }

    /** Plans again from the first leg not done (or the departure) to the arrival of the kept route, when both stations still exist. */
    private void recalc(DiscoveryStore.Album album, World world, Store<EntityStore> store) {
        DiscoveryStore.Route route = album.route(world.getName());
        if (route == null || route.steps().size() < 2) {
            return;
        }
        List<StationRoutes.Node> nodes = JournalMap.nodes(JournalMap.knownBalloonStations(world.getName(), playerRef.getUuid()));
        int to = JournalMap.indexOf(nodes, route.steps().get(route.steps().size() - 1));
        int from = JournalMap.indexOf(nodes, route.steps().get(route.done()));
        if (from < 0) {
            from = JournalMap.indexOf(nodes, route.steps().get(0));
        }
        if (from >= 0 && to >= 0 && from != to) {
            selection.failedPath = null;
            applyPlan(album, nodes, from, to, world, store);
        }
    }

    private void closeQuietly() {
        try {
            close();
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Journal page not closed");
        }
    }

    /** Text of a key in a language (English as fallback, handled by I18nModule), the key itself when it cannot be resolved. */
    private static String translate(String lang, String key) {
        try {
            I18nModule i18n = I18nModule.get();
            if (i18n != null) {
                String text = i18n.getMessage(lang, key);
                if (text == null && key.startsWith("server.")) {
                    text = i18n.getMessage(lang, key.substring("server.".length()));
                }
                if (text != null) {
                    return text;
                }
            }
        } catch (RuntimeException e) {
            // falls back to the key
        }
        return key;
    }
}
