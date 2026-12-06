package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The orders a villager asks for, one list per climate, read from Server/Villages/orders.json. */
final class VillagerOrderLists {
    private static final String TEMPERATE = "temperate";
    private static volatile Map<String, List<Entry>> lists = Map.of();

    private VillagerOrderLists() {
    }

    /** One wanted item and the quantity asked. */
    record Entry(String item, int quantity) {
    }

    /**
     * Reads { "temperate": [ { "item": ..., "quantity": ... } ], "arid": [...], "cold": [...] }. An entry without an item or with a
     * quantity under 1 is skipped. Throws on a text that is not JSON.
     */
    static Map<String, List<Entry>> parse(String json) {
        BsonDocument doc = BsonDocument.parse(json);
        Map<String, List<Entry>> out = new LinkedHashMap<>();
        for (Map.Entry<String, BsonValue> climate : doc.entrySet()) {
            if (!climate.getValue().isArray()) {
                continue;
            }
            List<Entry> entries = new ArrayList<>();
            for (BsonValue v : climate.getValue().asArray()) {
                if (!v.isDocument()) {
                    continue;
                }
                BsonDocument d = v.asDocument();
                if (d.containsKey("item") && d.get("item").isString() && d.containsKey("quantity") && d.get("quantity").isNumber()) {
                    int quantity = d.getNumber("quantity").intValue();
                    if (quantity >= 1) {
                        entries.add(new Entry(d.getString("item").getValue(), quantity));
                    }
                }
            }
            out.put(climate.getKey(), List.copyOf(entries));
        }
        return Map.copyOf(out);
    }

    /** "arid" or "cold" when the biome is in that climate of the catalog (swaps.climates), "temperate" otherwise and when unknown. */
    static String climateOf(String biome, Map<String, Set<String>> climates) {
        if (biome == null || climates == null) {
            return TEMPERATE;
        }
        if (climates.getOrDefault("arid", Set.of()).contains(biome)) {
            return "arid";
        }
        if (climates.getOrDefault("cold", Set.of()).contains(biome)) {
            return "cold";
        }
        return TEMPERATE;
    }

    /** The loaded list of a climate, empty when nothing is loaded for it. */
    static List<Entry> current(String climate) {
        return lists.getOrDefault(climate, List.of());
    }

    /** Sets the loaded lists; called when the assets are loaded. */
    static void set(Map<String, List<Entry>> loaded) {
        lists = loaded == null ? Map.of() : loaded;
    }
}
