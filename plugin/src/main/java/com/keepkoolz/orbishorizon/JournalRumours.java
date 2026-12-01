package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * The rumours view of the explorer's journal: the rumours being checked on the left page, the confirmed ones on the right page. The
 * rules that order and word the entries are pure. The right page scrolls, so a long list needs no paging, and it is cut at
 * {@link #MAX_MEMORIES_SHOWN} entries to bound what is sent to the client.
 */
final class JournalRumours {
    /** Memories listed on the right page, the most recent first. */
    static final int MAX_MEMORIES_SHOWN = 60;
    /** Versions of the line of lore of each kind of place. */
    static final int LORE_VARIANTS = 3;

    private JournalRumours() {
    }

    /** Whether the player has a rumour being checked or a confirmed one in this world, so that the index lists the view. */
    static boolean available(String worldName, UUID player) {
        return RumourService.get().store().hasAny(worldName, player);
    }

    /** The shown memories from the most recent day to the oldest (the erased ones are left out), those of the same day with the last confirmed first, at most {@link #MAX_MEMORIES_SHOWN}. */
    static List<PlayerRumours.Verified> memories(List<PlayerRumours.Verified> verified) {
        List<PlayerRumours.Verified> ordered = new ArrayList<>(verified);
        ordered.removeIf(PlayerRumours.Verified::hidden);
        java.util.Collections.reverse(ordered);
        ordered.sort(Comparator.comparingLong(PlayerRumours.Verified::day).reversed());
        return ordered.size() > MAX_MEMORIES_SHOWN ? new ArrayList<>(ordered.subList(0, MAX_MEMORIES_SHOWN)) : ordered;
    }

    /** Key (relative to the page prefix) of the line of lore of a place: one of the three versions of its kind, drawn from its id. */
    static String loreKey(String kind, String placeId) {
        return "journal.rumours.lore." + RumourTexts.kind(kind) + "." + RumourDraw.loreVariant(placeId == null ? "" : placeId);
    }

    /** Every key of a line of lore, relative to the page prefix. */
    static List<String> loreKeys() {
        List<String> keys = new ArrayList<>();
        for (String kind : RumourTexts.KINDS) {
            for (int i = 1; i <= LORE_VARIANTS; i++) {
                keys.add("journal.rumours.lore." + kind + "." + i);
            }
        }
        return keys;
    }

    /** Who the rumour comes from: the player who shared it when there is one, else the client who told it. */
    static String source(String teller, String sharedBy) {
        if (sharedBy != null && !sharedBy.isBlank()) {
            return sharedBy;
        }
        return teller == null || teller.isBlank() ? "?" : teller;
    }

    private static Message title(String kind, String name) {
        // Only plain strings as parameters: a page text does not resolve a nested message.
        String k = RumourTexts.kind(kind);
        return name == null || name.isBlank() ? Texts.ui("journal.rumours.kind." + k)
                : Texts.ui("journal.rumours.titleNamed." + k).param("name", name);
    }

    private static Message origin(String teller, String sharedBy) {
        return sharedBy != null && !sharedBy.isBlank()
                ? Texts.ui("journal.rumours.sharedBy").param("sharedBy", sharedBy)
                : Texts.ui("journal.rumours.toldBy").param("teller", source(teller, null));
    }

    /** Fills the two pages for the player, and binds the bookmark that goes back to the index. */
    static void build(UICommandBuilder cmd, UIEventBuilder events, String worldName, UUID player, String pendingStrike, String pendingErase) {
        PlayerRumours view = RumourService.get().store().view(worldName, player);
        cmd.set("#BookmarkRow.Visible", true);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Bookmark", EventData.of("Action", "Back"));
        cmd.clear("#Memories");
        cmd.set("#JournalTitle.Text", Texts.ui("journal.rumours.title"));
        if (view.active().isEmpty()) {
            cmd.set("#Lore.Visible", true);
            cmd.set("#Lore.Text", Texts.ui("journal.rumours.noneActive"));
        }
        for (int i = 0; i < view.active().size(); i++) {
            PlayerRumours.Active a = view.active().get(i);
            cmd.append("#List", "Pages/Journal_RumourActive.ui");
            String sel = "#List[" + i + "]";
            cmd.set(sel + " #Title.Text", title(a.kind(), a.name()));
            cmd.set(sel + " #Status.Text", Texts.ui(a.precise() ? "journal.rumours.status.precise" : "journal.rumours.status.zone"));
            cmd.set(sel + " #Teller.Text", origin(a.teller(), a.sharedBy()));
            cmd.set(sel + " #Strike.TooltipText", Texts.ui("journal.rumours.strike.tip"));
            if (a.id().equals(pendingStrike)) {
                // Confirm mode: same height, the two lines of the entry become the question and its two answers.
                cmd.set(sel + " #Status.Visible", false);
                cmd.set(sel + " #Teller.Visible", false);
                cmd.set(sel + " #Confirm.Visible", true);
                cmd.set(sel + " #Confirm.Text", Texts.ui("journal.rumours.strike.ask"));
                cmd.set(sel + " #ConfirmRow.Visible", true);
                cmd.set(sel + " #StrikeYes #StrikeYesText.Text", Texts.ui("journal.rumours.strike.yes"));
                cmd.set(sel + " #StrikeNo #StrikeNoText.Text", Texts.ui("journal.rumours.strike.no"));
                events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #StrikeYes",
                        new EventData().append("Action", "StrikeYes").append("Key", a.id()));
                events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #StrikeNo", EventData.of("Action", "StrikeNo"));
            } else {
                events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #Strike",
                        new EventData().append("Action", "Strike").append("Key", a.id()));
            }
        }
        cmd.set("#MemoriesTitle.Visible", true);
        cmd.set("#MemoriesTitle.Text", Texts.ui("journal.rumours.memories"));
        List<PlayerRumours.Verified> memories = memories(view.verified());
        if (memories.isEmpty()) {
            cmd.set("#Empty.Visible", true);
            cmd.set("#Empty.Text", Texts.ui("journal.rumours.noneVerified"));
            return;
        }
        cmd.set("#Memories.Visible", true);
        for (int i = 0; i < memories.size(); i++) {
            PlayerRumours.Verified v = memories.get(i);
            cmd.append("#Memories", "Pages/Journal_RumourMemory.ui");
            String sel = "#Memories[" + i + "]";
            cmd.set(sel + " #Title.Text", title(v.kind(), v.name()));
            cmd.set(sel + " #Coords.Text", Texts.ui("journal.rumours.coords").param("x", v.x()).param("z", v.z()));
            cmd.set(sel + " #Lore.Text", Texts.ui(loreKey(v.kind(), v.placeId())).param("teller", source(v.teller(), v.sharedBy())));
            cmd.set(sel + " #Strike.TooltipText", Texts.ui("journal.rumours.erase.tip"));
            if (v.placeId().equals(pendingErase)) {
                cmd.set(sel + " #Coords.Visible", false);
                cmd.set(sel + " #Lore.Visible", false);
                cmd.set(sel + " #Confirm.Visible", true);
                cmd.set(sel + " #Confirm.Text", Texts.ui("journal.rumours.erase.ask"));
                cmd.set(sel + " #ConfirmRow.Visible", true);
                cmd.set(sel + " #StrikeYes #StrikeYesText.Text", Texts.ui("journal.rumours.erase.yes"));
                cmd.set(sel + " #StrikeNo #StrikeNoText.Text", Texts.ui("journal.rumours.erase.no"));
                events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #StrikeYes",
                        new EventData().append("Action", "EraseYes").append("Key", v.placeId()));
                events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #StrikeNo", EventData.of("Action", "EraseNo"));
            } else {
                events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #Strike",
                        new EventData().append("Action", "Erase").append("Key", v.placeId()));
            }
        }
    }
}
