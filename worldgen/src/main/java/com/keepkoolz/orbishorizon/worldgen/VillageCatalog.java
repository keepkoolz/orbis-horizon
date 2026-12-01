package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * The building types, the allowed biomes and the path styles of the village generation.
 *
 * @param swaps the material swaps a building draws from (roofs, beams, textiles, awnings, paintings), none when the catalog has no "swaps"
 * @param trees the decorative trees, none when the catalog has no "trees"
 * @param forestBiomes the biomes among the allowed ones that are forests: a site centred in one needs a belt of them around the settlement
 *                     (see {@link ForestBelt}), none when the catalog has no "forestBiomes"
 * @param cabins the prefabs of the trapper cabins (see {@link CabinPlanner}), each with its zones like a variant of a type, none when the
 *               catalog has no "cabins"
 * @param seatBlocks the blocks a building offers as seats, with their number of places, none when the catalog has no "seatBlocks"
 * @param witchHouses the prefabs of the swamp witch houses, each with its zones like a variant of a type, none when the catalog has no
 *                    "witchHouses"
 * @param swampBiomes the biomes where a witch house stands, none when the catalog has no "swampBiomes"
 */
public record VillageCatalog(List<BuildingType> types, Set<String> biomes, Map<String, PathStyle> styles, VillageSwaps swaps,
                             VillageTrees.Catalog trees, Set<String> forestBiomes, List<Variant> cabins, Map<String, Integer> seatBlocks,
                             List<Variant> witchHouses, Set<String> swampBiomes) {
    public VillageCatalog {
        seatBlocks = seatBlocks == null ? Map.of() : Map.copyOf(seatBlocks);
        witchHouses = witchHouses == null ? List.of() : List.copyOf(witchHouses);
        swampBiomes = swampBiomes == null ? Set.of() : Set.copyOf(swampBiomes);
    }

    /** A catalog without witch houses. */
    public VillageCatalog(List<BuildingType> types, Set<String> biomes, Map<String, PathStyle> styles, VillageSwaps swaps,
                          VillageTrees.Catalog trees, Set<String> forestBiomes, List<Variant> cabins, Map<String, Integer> seatBlocks) {
        this(types, biomes, styles, swaps, trees, forestBiomes, cabins, seatBlocks, List.of(), Set.of());
    }

    /** A catalog without seat blocks. */
    public VillageCatalog(List<BuildingType> types, Set<String> biomes, Map<String, PathStyle> styles, VillageSwaps swaps,
                          VillageTrees.Catalog trees, Set<String> forestBiomes, List<Variant> cabins) {
        this(types, biomes, styles, swaps, trees, forestBiomes, cabins, Map.of());
    }

    /** A catalog without cabins. */
    public VillageCatalog(List<BuildingType> types, Set<String> biomes, Map<String, PathStyle> styles, VillageSwaps swaps,
                          VillageTrees.Catalog trees, Set<String> forestBiomes) {
        this(types, biomes, styles, swaps, trees, forestBiomes, List.of());
    }

    /** A catalog without swaps or trees. */
    public VillageCatalog(List<BuildingType> types, Set<String> biomes, Map<String, PathStyle> styles) {
        this(types, biomes, styles, VillageSwaps.NONE, VillageTrees.Catalog.NONE);
    }

    /** A catalog without forest biomes. */
    public VillageCatalog(List<BuildingType> types, Set<String> biomes, Map<String, PathStyle> styles, VillageSwaps swaps,
                          VillageTrees.Catalog trees) {
        this(types, biomes, styles, swaps, trees, Set.of());
    }

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public enum Category { PUBLIC, RESIDENTIAL }

    /** A count drawn between min and max inclusive, present with probability chance (1 is always). */
    public record Rule(int min, int max, double chance) {
    }

    /** A prefab of a building type. No zones means a general variant. */
    public record Variant(String prefab, Set<String> zones) {
    }

    /**
     * One kind of building. A non-empty group allows a single type of the group per village, preferAtHouses above
     * zero makes the type the preferred one of its group from that many houses, center places it on the square, food marks a
     * food shop (a village always ends with at least one, see {@link VillageFood}). keepDecor lists block ids of exterior decor that the
     * variety draw never drops (the rope and the bucket of the well). salePrice is the price in coins of a house of this type when it is
     * for sale, 0 when the type is never for sale.
     */
    public record BuildingType(String id, Category category, List<Variant> variants, Rule hamlet, Rule village,
                               String group, int preferAtHouses, boolean center, boolean food, List<String> keepDecor, int salePrice) {
        public BuildingType {
            keepDecor = keepDecor == null ? List.of() : List.copyOf(keepDecor);
        }

        public BuildingType(String id, Category category, List<Variant> variants, Rule hamlet, Rule village,
                            String group, int preferAtHouses, boolean center, boolean food, List<String> keepDecor) {
            this(id, category, variants, hamlet, village, group, preferAtHouses, center, food, keepDecor, 0);
        }

        public BuildingType(String id, Category category, List<Variant> variants, Rule hamlet, Rule village,
                            String group, int preferAtHouses, boolean center, boolean food) {
            this(id, category, variants, hamlet, village, group, preferAtHouses, center, food, List.of());
        }

        /** A type that is not a food shop. */
        public BuildingType(String id, Category category, List<Variant> variants, Rule hamlet, Rule village,
                            String group, int preferAtHouses, boolean center) {
            this(id, category, variants, hamlet, village, group, preferAtHouses, center, false);
        }
    }

    /** The ids of the food shops of the catalog (the types flagged food, whether or not they have a variant). */
    public Set<String> foodTypes() {
        Set<String> out = new LinkedHashSet<>();
        for (BuildingType t : types) {
            if (t.food()) {
                out.add(t.id());
            }
        }
        return out;
    }

    /** Blocks and densities (1 to 100) of one kind of path. */
    public record PathStyle(List<String> ground, int groundDensity, List<String> outline, int outlineWidth,
                            int outlineDensity, List<String> foliage, int foliageDensity, int foliageWidth,
                            List<String> halfBlocks, Map<String, Set<String>> only) {
        public PathStyle(List<String> ground, int groundDensity, List<String> outline, int outlineWidth, int outlineDensity,
                         List<String> foliage, int foliageDensity, int foliageWidth, List<String> halfBlocks) {
            this(ground, groundDensity, outline, outlineWidth, outlineDensity, foliage, foliageDensity, foliageWidth, halfBlocks, Map.of());
        }

        /**
         * The style as it is in a biome (name without prefix): an option of the ground, outline or foliage that names biomes (or
         * climates) stays only in those. Empty biome (unknown): the options that name no biome.
         */
        public PathStyle forBiome(String biome) {
            if (only.isEmpty()) {
                return this;
            }
            List<String> g = allowed(ground, biome);
            return new PathStyle(g.isEmpty() ? ground : g, groundDensity, allowed(outline, biome), outlineWidth, outlineDensity,
                    allowed(foliage, biome), foliageDensity, foliageWidth, halfBlocks, only);
        }

        private List<String> allowed(List<String> options, String biome) {
            List<String> out = new ArrayList<>();
            for (String o : options) {
                Set<String> b = only.get(o);
                if (b == null || b.contains(biome)) {
                    out.add(o);
                }
            }
            return List.copyOf(out);
        }

        /** Every option of the style, whatever its biomes (the ground, outline, foliage and half blocks). */
        public List<String> blocks() {
            List<String> out = new ArrayList<>(ground);
            out.addAll(outline);
            out.addAll(foliage);
            out.addAll(halfBlocks);
            return out;
        }
    }

    /** The temperate biome whose options an unknown biome takes. */
    static final String UNKNOWN_BIOME = "Plains_Birch";

    /** The styles as they are in a biome, see {@link PathStyle#forBiome}. */
    public Map<String, PathStyle> stylesFor(String biome) {
        Map<String, PathStyle> out = new LinkedHashMap<>();
        for (Map.Entry<String, PathStyle> e : styles.entrySet()) {
            out.put(e.getKey(), e.getValue().forBiome(biome == null || biome.isEmpty() ? UNKNOWN_BIOME : biome));
        }
        return out;
    }

    /** Parses the catalog JSON, throwing IllegalArgumentException that names the faulty field. */
    public static VillageCatalog parse(String json) {
        try {
            BsonDocument doc = BsonDocument.parse(json);
            if (doc.containsKey("layouts")) {
                LOGGER.at(Level.WARNING).log("Villages: the catalog field layouts is ignored, villages and hamlets use the main street layout");
            }
            List<BuildingType> types = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (BsonValue tv : array(doc, "types", "catalog")) {
                BsonDocument td = tv.asDocument();
                String id = string(td, "id", "type");
                String where = "type " + id;
                if (!ids.add(id)) {
                    throw new IllegalArgumentException(where + ": duplicate id");
                }
                Category category;
                try {
                    category = Category.valueOf(string(td, "category", where));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(where + ": category must be PUBLIC or RESIDENTIAL");
                }
                List<Variant> variants = new ArrayList<>();
                for (BsonValue vv : array(td, "variants", where)) {
                    BsonDocument vd = vv.asDocument();
                    Set<String> zones = new LinkedHashSet<>(strings(vd, "zones", where + " variant", true));
                    variants.add(new Variant(string(vd, "prefab", where + " variant"), zones));
                }
                Rule hamlet = rule(td, "hamlet", where);
                Rule village = rule(td, "village", where);
                String group = td.containsKey("group") ? string(td, "group", where) : "";
                int prefer = td.containsKey("preferAtHouses") ? integer(td, "preferAtHouses", where) : 0;
                if (prefer < 0) {
                    throw new IllegalArgumentException(where + ": preferAtHouses must not be negative");
                }
                boolean center = td.containsKey("center") && td.get("center").isBoolean() && td.getBoolean("center").getValue();
                boolean food = td.containsKey("food");
                if (food && !td.get("food").isBoolean()) {
                    throw new IllegalArgumentException(where + ": food must be true or false");
                }
                food = food && td.getBoolean("food").getValue();
                if (food && category != Category.PUBLIC) {
                    throw new IllegalArgumentException(where + ": a food shop must be PUBLIC");
                }
                int salePrice = 0;
                if (td.containsKey("salePrice")) {
                    BsonValue pv = td.get("salePrice");
                    if (!pv.isNumber() || pv.asNumber().doubleValue() != Math.rint(pv.asNumber().doubleValue())
                            || pv.asNumber().doubleValue() < 1 || pv.asNumber().doubleValue() > Integer.MAX_VALUE) {
                        throw new IllegalArgumentException(where + ": salePrice must be a whole number of at least 1");
                    }
                    if (category != Category.RESIDENTIAL) {
                        throw new IllegalArgumentException(where + ": only a RESIDENTIAL type can have a salePrice");
                    }
                    salePrice = pv.asNumber().intValue();
                }
                types.add(new BuildingType(id, category, List.copyOf(variants), hamlet, village, group, prefer, center, food, strings(td, "keepDecor", where, true), salePrice));
            }
            Set<String> biomes = new LinkedHashSet<>(strings(doc, "biomes", "catalog", false));
            Map<String, PathStyle> styles = new LinkedHashMap<>();
            BsonDocument sd = doc.containsKey("styles") && doc.get("styles").isDocument() ? doc.getDocument("styles") : null;
            if (sd == null) {
                throw new IllegalArgumentException("catalog: styles missing");
            }
            Map<String, Set<String>> climates = doc.containsKey("swaps") && doc.get("swaps").isDocument() ? safeClimates(doc.getDocument("swaps")) : Map.of();
            for (String key : sd.keySet()) {
                BsonDocument d = sd.getDocument(key);
                Map<String, Set<String>> only = new LinkedHashMap<>();
                String where = "style " + key;
                int ground = density(d, "groundDensity", where);
                int outline = density(d, "outlineDensity", where);
                int foliage = d.containsKey("foliageDensity") ? integer(d, "foliageDensity", where) : 0;
                if (foliage < 0 || foliage > 100) {
                    throw new IllegalArgumentException(where + ": foliageDensity must be between 0 and 100");
                }
                styles.put(key, new PathStyle(options(d, "ground", where, false, climates, only), ground, options(d, "outline", where, true, climates, only),
                        d.containsKey("outlineWidth") ? integer(d, "outlineWidth", where) : 0, outline,
                        options(d, "foliage", where, true, climates, only), foliage,
                        d.containsKey("foliageWidth") ? integer(d, "foliageWidth", where) : 0,
                        strings(d, "halfBlocks", where, true), Map.copyOf(only)));
            }
            Set<String> forest = new LinkedHashSet<>(strings(doc, "forestBiomes", "catalog", true));
            for (String f : forest) {
                if (!biomes.contains(f)) {
                    throw new IllegalArgumentException("catalog: forestBiomes: " + f + " is not in biomes");
                }
            }
            List<Variant> cabins = new ArrayList<>();
            if (doc.containsKey("cabins")) {
                for (BsonValue cv : array(doc, "cabins", "catalog")) {
                    if (!cv.isDocument()) {
                        throw new IllegalArgumentException("catalog: cabins must hold objects with a prefab");
                    }
                    BsonDocument cd = cv.asDocument();
                    cabins.add(new Variant(string(cd, "prefab", "cabin"), new LinkedHashSet<>(strings(cd, "zones", "cabin", true))));
                }
            }
            List<Variant> witchHouses = new ArrayList<>();
            if (doc.containsKey("witchHouses")) {
                for (BsonValue wv : array(doc, "witchHouses", "catalog")) {
                    if (!wv.isDocument()) {
                        throw new IllegalArgumentException("catalog: witchHouses must hold objects with a prefab");
                    }
                    BsonDocument wd = wv.asDocument();
                    witchHouses.add(new Variant(string(wd, "prefab", "witch house"), new LinkedHashSet<>(strings(wd, "zones", "witch house", true))));
                }
            }
            Set<String> swamp = new LinkedHashSet<>(strings(doc, "swampBiomes", "catalog", true));
            for (String f : swamp) {
                if (forest.contains(f)) {
                    throw new IllegalArgumentException("catalog: " + f + " is in both forestBiomes and swampBiomes");
                }
            }
            return new VillageCatalog(List.copyOf(types), Set.copyOf(biomes), Map.copyOf(styles), swaps(doc), trees(doc), Set.copyOf(forest),
                    List.copyOf(cabins), seatBlocks(doc), List.copyOf(witchHouses), Set.copyOf(swamp));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("catalog: malformed JSON (" + e.getMessage() + ")", e);
        }
    }

    /** The seat blocks and their places. Absent means none. */
    private static Map<String, Integer> seatBlocks(BsonDocument doc) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (!doc.containsKey("seatBlocks")) {
            return out;
        }
        if (!doc.get("seatBlocks").isDocument()) {
            throw new IllegalArgumentException("catalog: seatBlocks must be an object mapping a block id to its number of places");
        }
        BsonDocument sb = doc.getDocument("seatBlocks");
        for (String id : sb.keySet()) {
            BsonValue v = sb.get(id);
            if (!v.isNumber() || v.asNumber().intValue() < 1) {
                throw new IllegalArgumentException("catalog: seatBlocks " + id + " must be a number of places of at least 1");
            }
            out.put(id, v.asNumber().intValue());
        }
        return out;
    }

    /** The swaps. Absent means none. A swaps object that is not valid logs one warning and gives none, the rest of the catalog stays valid. */
    private static VillageSwaps swaps(BsonDocument doc) {
        if (!doc.containsKey("swaps")) {
            return VillageSwaps.NONE;
        }
        try {
            if (!doc.get("swaps").isDocument()) {
                throw new IllegalArgumentException("must be an object");
            }
            return VillageSwaps.parse(doc.getDocument("swaps"));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).log("Villages: catalog swaps ignored (%s)", e.getMessage());
            return VillageSwaps.NONE;
        }
    }

    /** The trees. Absent means none. Same tolerance as the swaps. */
    private static VillageTrees.Catalog trees(BsonDocument doc) {
        if (!doc.containsKey("trees")) {
            return VillageTrees.Catalog.NONE;
        }
        try {
            if (!doc.get("trees").isDocument()) {
                throw new IllegalArgumentException("must be an object");
            }
            return VillageTrees.parse(doc.getDocument("trees"));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).log("Villages: catalog trees ignored (%s)", e.getMessage());
            return VillageTrees.Catalog.NONE;
        }
    }

    private static Rule rule(BsonDocument parent, String field, String where) {
        if (!parent.containsKey(field) || !parent.get(field).isDocument()) {
            throw new IllegalArgumentException(where + ": " + field + " missing");
        }
        BsonDocument d = parent.getDocument(field);
        String w = where + " " + field;
        int min = integer(d, "min", w);
        int max = integer(d, "max", w);
        if (!d.containsKey("chance") || !d.get("chance").isNumber()) {
            throw new IllegalArgumentException(w + ": chance missing");
        }
        double chance = d.get("chance").asNumber().doubleValue();
        if (min < 0 || min > max) {
            throw new IllegalArgumentException(w + ": min must be between 0 and max");
        }
        if (chance < 0 || chance > 1) {
            throw new IllegalArgumentException(w + ": chance must be between 0 and 1");
        }
        return new Rule(min, max, chance);
    }

    private static int density(BsonDocument d, String field, String where) {
        int v = integer(d, field, where);
        if (v < 1 || v > 100) {
            throw new IllegalArgumentException(where + ": " + field + " must be between 1 and 100");
        }
        return v;
    }

    private static int integer(BsonDocument d, String field, String where) {
        if (!d.containsKey(field) || !d.get(field).isNumber()) {
            throw new IllegalArgumentException(where + ": " + field + " missing or not a number");
        }
        return d.get(field).asNumber().intValue();
    }

    private static String string(BsonDocument d, String field, String where) {
        if (!d.containsKey(field) || !d.get(field).isString()) {
            throw new IllegalArgumentException(where + ": " + field + " missing or not a string");
        }
        return d.getString(field).getValue();
    }

    private static BsonArray array(BsonDocument d, String field, String where) {
        if (!d.containsKey(field) || !d.get(field).isArray()) {
            throw new IllegalArgumentException(where + ": " + field + " missing or not an array");
        }
        return d.getArray(field);
    }

    /** The climates of the swaps, none when they are not valid (the swaps are then ignored too). */
    private static Map<String, Set<String>> safeClimates(BsonDocument swaps) {
        try {
            return VillageSwaps.climates(swaps);
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    /**
     * The options of a style field: a block id, or an object with an "id" and "biomes" (biome or climate names) that keeps the option
     * to those biomes. The restricted ids go to only.
     */
    private static List<String> options(BsonDocument d, String field, String where, boolean optional, Map<String, Set<String>> climates,
                                        Map<String, Set<String>> only) {
        if (optional && !d.containsKey(field)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (BsonValue v : array(d, field, where)) {
            if (v.isString()) {
                out.add(v.asString().getValue());
            } else if (v.isDocument()) {
                String id = string(v.asDocument(), "id", where + " " + field);
                out.add(id);
                Set<String> b = VillageSwaps.biomes(v.asDocument(), climates);
                if (!b.isEmpty()) {
                    only.put(id, b);
                }
            } else {
                throw new IllegalArgumentException(where + ": " + field + " must hold strings or objects with an id");
            }
        }
        return List.copyOf(out);
    }

    private static List<String> strings(BsonDocument d, String field, String where, boolean optional) {
        if (optional && !d.containsKey(field)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (BsonValue v : array(d, field, where)) {
            if (!v.isString()) {
                throw new IllegalArgumentException(where + ": " + field + " must hold strings");
            }
            out.add(v.asString().getValue());
        }
        return List.copyOf(out);
    }
}
