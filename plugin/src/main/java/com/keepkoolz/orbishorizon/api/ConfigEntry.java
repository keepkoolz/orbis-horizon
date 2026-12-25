package com.keepkoolz.orbishorizon.api;

/**
 * A row an extension adds to the configuration page: a checkbox ({@link ConfigRow}), a whole number ({@link ConfigNumberRow}) or
 * a dropdown ({@link ConfigChoiceRow}). The key identifies the row and stays the same from one redraw to the next; the section and
 * label keys are translation keys.
 */
public sealed interface ConfigEntry permits ConfigRow, ConfigNumberRow, ConfigChoiceRow {
    String key();

    String sectionKey();

    String labelKey();
}
