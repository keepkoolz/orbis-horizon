package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.DropdownEntryInfo;
import com.hypixel.hytale.server.core.ui.LocalizableString;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.keepkoolz.orbishorizon.api.ConfigChoiceRow;
import com.keepkoolz.orbishorizon.api.ConfigEntry;
import com.keepkoolz.orbishorizon.api.ConfigNumberRow;
import com.keepkoolz.orbishorizon.api.ConfigRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.logging.Level;

/**
 * Configuration window of the mod (/orbishorizon config, ops only): a search box, a row of tabs and a scrolling list with one
 * section per topic. A search lists the matching rows of every tab. Every change is applied and saved at once, then the tabs and
 * the list are redrawn. The search box is not rebuilt, so typing is not interrupted. Each event checks that the player is still
 * an op.
 */
final class ConfigPage extends InteractiveCustomUIPage<ConfigPage.Data> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String UI = "server.orbis_horizon.ui.config.";

    static final String MARKER_SHARING = "markerSharing";
    static final String PACK_BACK = "packBack";
    static final String DISCOVERY = "furnitureDiscovery";
    static final String PROTECT = "protect";
    static final String FARE = "fare";
    static final String GENERATED_EDITABLE = "generatedStationsEditable";
    static final String VILLAGES_EDITABLE = "generatedVillagesEditable";
    static final String CONSOLE_LOG_LEVEL = "consoleLogLevel";
    static final String CONTRACT_ESSENCES = "contractEssences";
    static final String CONTRACT_CONCENTRATED = "contractConcentrated";
    static final String TRANSIT_MAX_MINUTES = "transitMaxMinutes";

    /** Keys of the built-in rows, which an extension row cannot take. */
    static final Set<String> BUILT_IN_KEYS = Set.of(MARKER_SHARING, PACK_BACK, DISCOVERY, PROTECT, FARE, GENERATED_EDITABLE, VILLAGES_EDITABLE, CONSOLE_LOG_LEVEL,
            CONTRACT_ESSENCES, CONTRACT_CONCENTRATED, TRANSIT_MAX_MINUTES);

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add()
                .append(new KeyedCodec<>("@Checked", Codec.BOOLEAN), (d, v) -> d.checked = v, d -> d.checked).add()
                .append(new KeyedCodec<>("@Choice", Codec.STRING), (d, v) -> d.choice = v, d -> d.choice).add()
                .append(new KeyedCodec<>("@SearchQuery", Codec.STRING), (d, v) -> d.searchQuery = v, d -> d.searchQuery).add()
                .append(new KeyedCodec<>("@Number", Codec.DOUBLE), (d, v) -> d.number = v, d -> d.number).add()
                .build();
        String action;
        String key;
        Boolean checked;
        String choice;
        String searchQuery;
        Double number;
    }

    /** Adds one row to the list. */
    @FunctionalInterface
    private interface Row {
        void add(UICommandBuilder cmd, UIEventBuilder events, int[] index);
    }

    private String query = "";
    private ConfigLayout.Tab tab = ConfigLayout.Tab.RECIPES;

    ConfigPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        cmd.append("Pages/Config.ui");
        cmd.set("#TitleText.Text", Message.translation("server.orbis_horizon.ui.config.title"));
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, "#SearchInput",
                EventData.of("@SearchQuery", "#SearchInput.Value"), false);
        fill(cmd, events);
    }

    /** Clears and refills the tab row and the list for the active tab and the current search query. */
    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        List<ConfigLayout.Section<Row>> sections = sections(playerRef.getLanguage());
        List<ConfigLayout.Tab> tabs = ConfigLayout.tabs(sections);
        tab = ConfigLayout.active(tabs, tab);
        fillTabs(cmd, events, sections, tabs);
        cmd.clear("#List");
        int[] index = {0};
        boolean first = true;
        for (ConfigLayout.Section<Row> s : ConfigLayout.listed(sections, tab, query)) {
            if (!first) {
                cmd.append("#List", "Pages/Config_Separator.ui");
                index[0]++;
            }
            first = false;
            section(cmd, index, s.titleKey());
            for (ConfigLayout.Item<Row> item : s.items()) {
                item.row().add(cmd, events, index);
            }
        }
    }

    private void fillTabs(UICommandBuilder cmd, UIEventBuilder events, List<ConfigLayout.Section<Row>> sections,
                          List<ConfigLayout.Tab> tabs) {
        cmd.clear("#Tabs");
        for (int i = 0; i < tabs.size(); i++) {
            ConfigLayout.Tab t = tabs.get(i);
            cmd.append("#Tabs", t == tab ? "Pages/Config_TabActive.ui" : "Pages/Config_Tab.ui");
            String sel = "#Tabs[" + i + "]";
            String label = switch (t) {
                case RECIPES -> UI + "tab.recipes";
                // The world tab belongs to the extension and takes the name of its first section.
                case WORLD -> sections.stream().filter(s -> s.tab() == ConfigLayout.Tab.WORLD).findFirst().orElseThrow().titleKey();
                case GAMEPLAY -> UI + "tab.gameplay";
                case SERVER -> UI + "tab.server";
            };
            cmd.set(sel + ".Text", Message.translation(label));
            events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                    new EventData().append("Action", "Tab").append("Key", t.name()), false);
        }
    }

    /** Every section of the page with all its rows, whatever the tab and the query. */
    private List<ConfigLayout.Section<Row>> sections(String lang) {
        List<ConfigLayout.Section<Row>> out = new ArrayList<>();
        List<ConfigLayout.Item<Row>> recipes = new ArrayList<>();
        for (String id : ModRecipes.ITEMS) {
            recipes.add(new ConfigLayout.Item<>((cmd, events, index) -> toggleRow(cmd, events, index, id,
                    Message.translation(recipeKey(id)), id, RecipeToggles.enabled(id)), List.of(recipeLabel(id, lang), id)));
        }
        out.add(new ConfigLayout.Section<>(ConfigLayout.Tab.RECIPES, UI + "section.recipes", recipes));
        out.addAll(extensionSections(lang));
        out.add(gameplay("section.map", List.of(
                toggle(lang, MARKER_SHARING, TransitSettings::markerSharing))));
        out.add(gameplay("section.transit", List.of(
                toggle(lang, FARE, TransitSettings::fareEnabled),
                toggle(lang, GENERATED_EDITABLE, TransitSettings::generatedStationsEditable),
                toggle(lang, VILLAGES_EDITABLE, TransitSettings::generatedVillagesEditable),
                number(lang, CONTRACT_ESSENCES, TransitSettings::contractEssences),
                number(lang, CONTRACT_CONCENTRATED, TransitSettings::contractConcentrated),
                number(lang, TRANSIT_MAX_MINUTES, TransitSettings::transitMaxMinutes))));
        out.add(gameplay("section.camping", List.of(toggle(lang, PACK_BACK, TransitSettings::packBackView))));
        out.add(gameplay("section.exploration", List.of(toggle(lang, DISCOVERY, TransitSettings::furnitureDiscovery))));
        out.add(gameplay("section.passengers", List.of(setting(lang, PROTECT, (cmd, events, index) ->
                choiceRow(cmd, events, index, PROTECT, PassengerProtection.Mode.values(), PassengerProtection.mode())))));
        out.add(new ConfigLayout.Section<>(ConfigLayout.Tab.SERVER, UI + "section.server", List.of(
                setting(lang, CONSOLE_LOG_LEVEL, (cmd, events, index) -> choiceRow(cmd, events, index, CONSOLE_LOG_LEVEL,
                        ConsoleLogs.Threshold.values(), TransitSettings.consoleLogLevel())))));
        return out;
    }

    private static ConfigLayout.Section<Row> gameplay(String key, List<ConfigLayout.Item<Row>> items) {
        return new ConfigLayout.Section<>(ConfigLayout.Tab.GAMEPLAY, UI + key, items);
    }

    /** A built-in setting, searched by its translated label and its key. */
    private static ConfigLayout.Item<Row> setting(String lang, String key, Row row) {
        String label = ItemNames.translate(lang, UI + key);
        return new ConfigLayout.Item<>(row, List.of(label == null ? "" : label, key));
    }

    private ConfigLayout.Item<Row> toggle(String lang, String key, BooleanSupplier read) {
        return setting(lang, key, (cmd, events, index) ->
                toggleRow(cmd, events, index, key, Message.translation(UI + key), null, read.getAsBoolean()));
    }

    private ConfigLayout.Item<Row> number(String lang, String key, IntSupplier read) {
        return setting(lang, key, (cmd, events, index) -> numberRow(cmd, events, index, "Pages/Config_NumberRow.ui", key,
                Message.translation(UI + key), read.getAsInt()));
    }

    /** The rows of the extension, grouped by section in order of arrival. */
    private List<ConfigLayout.Section<Row>> extensionSections(String lang) {
        Map<String, List<ConfigLayout.Item<Row>>> bySection = new LinkedHashMap<>();
        for (ConfigEntry entry : Extensions.configEntries()) {
            String label = ItemNames.translate(lang, entry.labelKey());
            label = label == null ? "" : label;
            List<String> searched = new ArrayList<>();
            searched.add(entry.key());
            Row row;
            if (entry instanceof ConfigRow t) {
                Message message = Message.translation(t.labelKey());
                if (t.param() != null) {
                    message = message.param(t.param().name(), t.param().value());
                    label = label.replace("{" + t.param().name() + "}", t.param().value());
                    searched.add(t.param().value());
                }
                Message shown = message;
                row = (cmd, events, index) -> toggleRow(cmd, events, index, t.key(), shown, null, Extensions.readRow(t));
            } else if (entry instanceof ConfigNumberRow n) {
                String template = n.min() == 0 ? "Pages/Config_PercentRow.ui" : "Pages/Config_NumberRow.ui";
                row = (cmd, events, index) -> numberRow(cmd, events, index, template, n.key(),
                        Message.translation(n.labelKey()), Extensions.readNumber(n));
            } else {
                ConfigChoiceRow c = (ConfigChoiceRow) entry;
                row = (cmd, events, index) -> {
                    List<DropdownEntryInfo> entries = new ArrayList<>();
                    for (String value : c.values()) {
                        entries.add(new DropdownEntryInfo(LocalizableString.fromMessageId(c.labelKey() + "." + value), value));
                    }
                    dropdownRow(cmd, events, index, c.key(), Message.translation(c.labelKey()), entries, Extensions.readChoice(c));
                };
            }
            searched.add(label);
            bySection.computeIfAbsent(entry.sectionKey(), k -> new ArrayList<>()).add(new ConfigLayout.Item<>(row, searched));
        }
        List<ConfigLayout.Section<Row>> out = new ArrayList<>();
        bySection.forEach((key, items) -> out.add(new ConfigLayout.Section<>(ConfigLayout.Tab.WORLD, key, items)));
        return out;
    }

    private static void section(UICommandBuilder cmd, int[] index, String key) {
        cmd.append("#List", "Pages/Config_Section.ui");
        cmd.set("#List[" + index[0]++ + "] #Label.Text", Message.translation(key));
    }

    private void toggleRow(UICommandBuilder cmd, UIEventBuilder events, int[] index, String key, Message label, String itemId, boolean on) {
        cmd.append("#List", "Pages/Config_ToggleRow.ui");
        String sel = "#List[" + index[0]++ + "]";
        cmd.set(sel + " #Label.Text", label);
        cmd.set(sel + " #Input.Value", on);
        if (itemId != null) {
            cmd.set(sel + " #Icon.ItemId", itemId);
        } else {
            cmd.set(sel + " #Icon.Visible", false);
        }
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, sel + " #Input",
                new EventData().append("Action", "Toggle").append("Key", key).append("@Checked", sel + " #Input.Value"), false);
    }

    /** A whole number row of the given template, which sets the bounds of the field. */
    private void numberRow(UICommandBuilder cmd, UIEventBuilder events, int[] index, String template, String key, Message label,
                           int value) {
        cmd.append("#List", template);
        String sel = "#List[" + index[0]++ + "]";
        cmd.set(sel + " #Label.Text", label);
        cmd.set(sel + " #Input.Value", value);
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, sel + " #Input",
                new EventData().append("Action", "Number").append("Key", key).append("@Number", sel + " #Input.Value"), false);
    }

    /** A dropdown row of a built-in setting. Entry labels are the keys {@code <key>.<constant name in lower case>}, values the constant names. */
    private void choiceRow(UICommandBuilder cmd, UIEventBuilder events, int[] index, String key, Enum<?>[] choices, Enum<?> current) {
        List<DropdownEntryInfo> entries = new ArrayList<>();
        for (Enum<?> c : choices) {
            entries.add(new DropdownEntryInfo(
                    LocalizableString.fromMessageId(UI + key + "." + c.name().toLowerCase(java.util.Locale.ROOT)), c.name()));
        }
        dropdownRow(cmd, events, index, key, Message.translation(UI + key), entries, current.name());
    }

    private void dropdownRow(UICommandBuilder cmd, UIEventBuilder events, int[] index, String key, Message label,
                             List<DropdownEntryInfo> entries, String current) {
        cmd.append("#List", "Pages/Config_ChoiceRow.ui");
        String sel = "#List[" + index[0]++ + "]";
        cmd.set(sel + " #Label.Text", label);
        cmd.set(sel + " #Input.Entries", entries);
        cmd.set(sel + " #Input.Value", current);
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, sel + " #Input",
                new EventData().append("Action", "Choice").append("Key", key).append("@Choice", sel + " #Input.Value"), false);
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        try {
            if (!StructureRemoval.isOp(playerRef.getUuid())) {
                close();
                return;
            }
            if (data.searchQuery != null) {
                query = data.searchQuery;
            } else if ("Toggle".equals(data.action) && data.key != null && data.checked != null) {
                applyToggle(data.key, data.checked);
            } else if ("Number".equals(data.action) && data.key != null && data.number != null) {
                applyNumber(data.key, data.number);
                return; // the list is not redrawn: the field being typed in keeps its text
            } else if ("Choice".equals(data.action) && data.key != null && data.choice != null) {
                applyChoice(data.key, data.choice);
            } else if ("Tab".equals(data.action) && data.key != null) {
                tab = ConfigLayout.Tab.valueOf(data.key);
            } else {
                return;
            }
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            fill(cmd, events);
            sendUpdate(cmd, events, false);
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Configuration page: event not handled");
            Telemetry.error("config", e, null, null);
        }
    }

    private static void applyToggle(String key, boolean on) {
        if (Extensions.configEntry(key) instanceof ConfigRow row) {
            Extensions.writeRow(row, on);
            return;
        }
        switch (key) {
            case MARKER_SHARING -> TransitSettings.setMarkerSharing(on);
            case FARE -> TransitSettings.setFareEnabled(on);
            case GENERATED_EDITABLE -> TransitSettings.setGeneratedStationsEditable(on);
            case VILLAGES_EDITABLE -> TransitSettings.setGeneratedVillagesEditable(on);
            case PACK_BACK -> PackBackView.set(on);
            case DISCOVERY -> TransitSettings.setFurnitureDiscovery(on);
            default -> RecipeToggles.set(key, on); // ignores an id that is not a mod item
        }
    }

    private static void applyNumber(String key, double value) {
        if (Extensions.configEntry(key) instanceof ConfigNumberRow row) {
            Extensions.writeNumber(row, value);
            return;
        }
        if (Double.isNaN(value) || value < 1 || value > 1_000_000) return;
        int n = (int) Math.round(value);
        switch (key) {
            case CONTRACT_ESSENCES -> TransitSettings.setContractEssences(n);
            case CONTRACT_CONCENTRATED -> TransitSettings.setContractConcentrated(n);
            case TRANSIT_MAX_MINUTES -> TransitSettings.setTransitMaxMinutes(n);
            default -> LOGGER.at(Level.WARNING).log("Number ignored: unknown setting '%s'", key);
        }
    }

    private static void applyChoice(String key, String name) {
        if (Extensions.configEntry(key) instanceof ConfigChoiceRow row) {
            Extensions.writeChoice(row, name);
            return;
        }
        try {
            switch (key) {
                case PROTECT -> PassengerProtection.setMode(PassengerProtection.Mode.valueOf(name));
                case CONSOLE_LOG_LEVEL -> TransitSettings.setConsoleLogLevel(ConsoleLogs.Threshold.valueOf(name));
                default -> LOGGER.at(Level.WARNING).log("Choice ignored: unknown setting '%s'", key);
            }
        } catch (IllegalArgumentException e) {
            LOGGER.at(Level.WARNING).log("Choice ignored: unknown value '%s' for %s", name, key);
        }
    }

    private static String recipeKey(String itemId) {
        return ItemNames.key(itemId);
    }

    /** Name of a recipe in the player's language, the item id when no translation is found. */
    private static String recipeLabel(String itemId, String lang) {
        return ItemNames.label(lang, itemId);
    }
}
