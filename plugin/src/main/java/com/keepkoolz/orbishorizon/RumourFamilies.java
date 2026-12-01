package com.keepkoolz.orbishorizon;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The families of structures of the game that tavern clients may talk about, and the weight of each kind of place (Server/Rumours/families.json).
 * A family is a prefab key of the world generator: it matches that key and every key under it, at a dot boundary, so
 * {@code Monuments.Encounter.Zone1} covers {@code Monuments.Encounter.Zone1.Tier1.Outpost}.
 */
record RumourFamilies(List<Family> families, Map<String, Integer> weights) {
    /** One family: the prefab key to search and the kind of place it makes. */
    record Family(String key, String kind) {
    }

    static final String RESOURCE = "Server/Rumours/families.json";

    RumourFamilies {
        families = List.copyOf(families);
        weights = Map.copyOf(weights);
    }

    static final RumourFamilies EMPTY = new RumourFamilies(List.of(), RumourDraw.DEFAULT_WEIGHTS);

    /** Parses the text. A malformed family is skipped, the others are kept. Throws on text that is not a JSON document. */
    static RumourFamilies parse(String json) {
        BsonDocument doc = BsonDocument.parse(json);
        List<Family> families = new ArrayList<>();
        if (doc.containsKey("families") && doc.get("families").isArray()) {
            for (BsonValue v : doc.getArray("families")) {
                try {
                    BsonDocument d = v.asDocument();
                    String key = d.getString("key").getValue().trim();
                    while (key.endsWith(".")) {
                        key = key.substring(0, key.length() - 1);
                    }
                    String kind = d.getString("kind").getValue().trim();
                    if (!key.isEmpty() && !kind.isEmpty()) {
                        families.add(new Family(key, kind));
                    }
                } catch (RuntimeException e) {
                    // skipped
                }
            }
        }
        Map<String, Integer> weights = new HashMap<>(RumourDraw.DEFAULT_WEIGHTS);
        if (doc.containsKey("weights") && doc.get("weights").isDocument()) {
            for (Map.Entry<String, BsonValue> e : doc.getDocument("weights").entrySet()) {
                if (e.getValue().isNumber()) {
                    weights.put(e.getKey(), e.getValue().asNumber().intValue());
                }
            }
        }
        return new RumourFamilies(families, weights);
    }

    /** Reads the file from the JAR of the mod, or from the Server folder of the working directory (tests). Throws when it is neither. */
    static RumourFamilies load() throws IOException {
        ClassLoader loader = RumourFamilies.class.getClassLoader();
        try (InputStream in = loader == null ? null : loader.getResourceAsStream(RESOURCE)) {
            if (in != null) {
                return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return parse(Files.readString(Path.of(RESOURCE), StandardCharsets.UTF_8));
    }
}
