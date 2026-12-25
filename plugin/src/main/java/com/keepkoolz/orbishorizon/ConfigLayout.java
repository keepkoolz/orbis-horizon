package com.keepkoolz.orbishorizon;

import java.util.ArrayList;
import java.util.List;

/** Which tabs and sections of the configuration page are listed, for the active tab and the search query. */
final class ConfigLayout {
    /** The tabs, in page order. */
    enum Tab { RECIPES, WORLD, GAMEPLAY, SERVER }

    /** A row and the texts the search looks into. */
    record Item<R>(R row, List<String> searched) {
    }

    /** A section of a tab: the translation key of its heading and its rows. */
    record Section<R>(Tab tab, String titleKey, List<Item<R>> items) {
    }

    private ConfigLayout() {
    }

    /** The tabs that have at least one row, in page order. */
    static <R> List<Tab> tabs(List<Section<R>> sections) {
        List<Tab> out = new ArrayList<>();
        for (Tab tab : Tab.values()) {
            if (sections.stream().anyMatch(s -> s.tab() == tab && !s.items().isEmpty())) {
                out.add(tab);
            }
        }
        return out;
    }

    /** The wanted tab when it is shown, the first one otherwise (null without any tab). */
    static Tab active(List<Tab> tabs, Tab wanted) {
        if (tabs.contains(wanted)) {
            return wanted;
        }
        return tabs.isEmpty() ? null : tabs.get(0);
    }

    /**
     * The sections to list, in tab order, without the empty ones: those of the active tab for an empty query, otherwise the rows
     * of every tab that match the query.
     */
    static <R> List<Section<R>> listed(List<Section<R>> sections, Tab active, String query) {
        boolean search = !ConfigSearch.normalize(query).isEmpty();
        List<Section<R>> out = new ArrayList<>();
        for (Tab tab : Tab.values()) {
            for (Section<R> s : sections) {
                if (s.tab() != tab || !search && tab != active) {
                    continue;
                }
                List<Item<R>> items = search
                        ? s.items().stream().filter(i -> i.searched().stream().anyMatch(t -> ConfigSearch.matches(t, query))).toList()
                        : s.items();
                if (!items.isEmpty()) {
                    out.add(new Section<>(tab, s.titleKey(), items));
                }
            }
        }
        return out;
    }
}
