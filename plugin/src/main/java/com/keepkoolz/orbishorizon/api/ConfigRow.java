package com.keepkoolz.orbishorizon.api;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A checkbox row of the configuration page: its section and label translation keys, a reader, a writer and, when the label has a
 * placeholder such as {@code {world}}, the value that fills it (null otherwise).
 */
public record ConfigRow(String key, String sectionKey, String labelKey, BooleanSupplier read, Consumer<Boolean> write,
                        LabelParam param) implements ConfigEntry {
    /** The name of a placeholder of the label and its value. */
    public record LabelParam(String name, String value) {
    }

    public ConfigRow(String key, String sectionKey, String labelKey, BooleanSupplier read, Consumer<Boolean> write) {
        this(key, sectionKey, labelKey, read, write, null);
    }
}
