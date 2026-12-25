package com.keepkoolz.orbishorizon.api;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A dropdown row of the configuration page. The label of a value is the translation key {@code <labelKey>.<value>}. */
public record ConfigChoiceRow(String key, String sectionKey, String labelKey, List<String> values, Supplier<String> read,
                              Consumer<String> write) implements ConfigEntry {
}
