package com.keepkoolz.orbishorizon.api;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * A whole number row of the configuration page, between min and max. The page offers bounds within 0 to 100, or within
 * 1 to 1000000; a row with other bounds is ignored. A value is brought back within the bounds before it is shown or written.
 */
public record ConfigNumberRow(String key, String sectionKey, String labelKey, int min, int max, IntSupplier read,
                              IntConsumer write) implements ConfigEntry {
}
