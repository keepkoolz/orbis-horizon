package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The material swaps of the catalog: each building draws one option per group and its blocks are renamed after the biome look.
 * Roofs and beams rename a family of blocks, textiles and awnings pick colours, paintings and trophies are drawn per cell from
 * pools of one size. Every name that a swap produces is checked with an existence test, and a name that does not exist is left as
 * the prefab has it, so a missing roof shape or colour never leaves a hole.
 *
 * @param roofs the roof family: from is the stem of the prefab roofs, to the stems that may replace it (the first is the prefab's own)
 * @param beams the same for the trunks used as beams
 * @param textiles the colour accords of curtains (Cloth_Roof_X_Flap) and rugs (Cloth_Roof_X_Flat)
 * @param awnings the colours of awnings (Cloth_Modern_X_Roof_Vertical_Flap with Cloth_Modern_X_Roof_Flat)
 * @param art the pools of paintings and trophies, each a set of blocks of the same size. A trophy set is not listed in the catalog: it names
 *            the hitbox of its trophies and is filled from the items of the mod's asset pack (see {@link #withTrophies}), with their origin tags
 * @param cargo the loads of the cargo cells of a prefab (the bed of a wagon), one entry per prefab
 * @param crops the crop a field grows: from is the corn block of the farm prefabs, to the crops that may replace it. Unlike the other families
 *              its first option (the prefab's own) is restricted to the biomes of its climate too, so a desert field never keeps its corn
 * @param climates the climates of the catalog (name to biome names): the biomes of the cold, arid and temperate looks
 */
public record VillageSwaps(Family roofs, Family beams, List<Accord> textiles, List<String> awnings, List<ArtSet> art, List<Cargo> cargo, Family crops,
                           Map<String, Set<String>> climates) {
    /** No swap at all. */
    public static final VillageSwaps NONE = new VillageSwaps(null, null, List.of(), List.of(), List.of(), List.of());

    public VillageSwaps(Family roofs, Family beams, List<Accord> textiles, List<String> awnings, List<ArtSet> art) {
        this(roofs, beams, textiles, awnings, art, List.of());
    }

    public VillageSwaps(Family roofs, Family beams, List<Accord> textiles, List<String> awnings, List<ArtSet> art, List<Cargo> cargo) {
        this(roofs, beams, textiles, awnings, art, cargo, null, Map.of());
    }

    /** Roof shapes (suffixes of the stem) that a roof family may have. */
    static final List<String> ROOF_SHAPES = List.of("", "_Flat", "_Hollow", "_Shallow", "_Steep");
    /**
     * Shapes of the wood family of a roof (the stem without its Roof ending) that trim the building under the roof: stairs, planks and half
     * planks, decorative and ornate blocks and beams. A roof option renames them with the roof, so a building is never two-tone. Fences, fence
     * gates, doors and furniture are not roof trim: they keep their own id and never block the swap.
     */
    static final List<String> TRIM_SHAPES = List.of("_Stairs", "_Planks", "_Planks_Half", "_Decorative", "_Ornate", "_Beam");
    private static final String ROOF_ENDING = "_Roof";
    private static final Pattern WOOD_TRIM = Pattern.compile("^Wood_[A-Za-z]+(_Stairs|_Planks|_Planks_Half|_Decorative|_Ornate|_Beam)$");
    /** Forms (suffixes of the stem) of a trunk. */
    static final List<String> BEAM_FORMS = List.of("", "_Full", "_Half");
    /** A crop block has one form: the stem itself. */
    static final List<String> CROP_FORMS = List.of("");

    private static final Pattern PARTS = Pattern.compile("^(\\*?)(.+?)(_State_Definitions_.*)?$");
    private static final Pattern CURTAIN = Pattern.compile("^Cloth_Roof_([A-Za-z]+)_Flap$");
    private static final Pattern RUG = Pattern.compile("^Cloth_Roof_([A-Za-z]+)_Flat$");
    private static final Pattern AWNING = Pattern.compile("^Cloth_Modern_([A-Za-z]+)_Roof_(Vertical_Flap|Flat)$");
    /** Materials that stay whatever the accord: hide and leather are not dyed cloth (a trapper's leather curtains and rugs stay). */
    private static final java.util.Set<String> UNDYED = java.util.Set.of("Hide", "Leather");

    /**
     * A family of blocks. only restricts an option (a stem of to) to the biomes of its set: an option without an entry is allowed
     * everywhere. The first option, the prefab's own, is never restricted.
     */
    public record Family(String from, List<String> to, Map<String, Set<String>> only) {
        public Family(String from, List<String> to) {
            this(from, to, Map.of());
        }

        /** The options allowed in a biome name (without prefix), in order. */
        public List<String> allowed(String biome) {
            List<String> out = new ArrayList<>();
            for (String o : to) {
                Set<String> b = only.get(o);
                if (b == null || b.contains(biome)) {
                    out.add(o);
                }
            }
            return out;
        }
    }

    /** A colour accord, allowed in every biome when biomes is empty. */
    public record Accord(String curtain, String rug, Set<String> biomes) {
        public Accord(String curtain, String rug) {
            this(curtain, rug, Set.of());
        }
    }

    /**
     * A pool of paintings or trophies of one size. hitbox is the hitbox type of the trophies a catalog set collects (null for a plain list of
     * ids) and origins gives, for each trophy id, where its creature lives; a set without origins is drawn from whole.
     */
    public record ArtSet(String name, List<String> ids, String hitbox, Map<String, Origin> origins) {
        public ArtSet(String name, List<String> ids) {
            this(name, ids, null, Map.of());
        }

        /**
         * The ids that may furnish a building at a place: the trophies whose creature lives in the environment of the place, else those of
         * its zone, else none (the prefab keeps its own trophy). A set without origins, or a place that is not known, gives every id.
         */
        List<String> candidates(Place place) {
            if (origins.isEmpty() || place == null || place.environment().isEmpty() && place.zone().isEmpty()) {
                return ids;
            }
            List<String> out = new ArrayList<>();
            for (String id : ids) {
                Origin o = origins.get(id);
                if (o != null && !place.environment().isEmpty() && o.environments().contains(place.environment())) {
                    out.add(id);
                }
            }
            if (!out.isEmpty()) {
                return out;
            }
            for (String id : ids) {
                Origin o = origins.get(id);
                if (o != null && !place.zone().isEmpty() && o.zones().contains(place.zone())) {
                    out.add(id);
                }
            }
            return out;
        }

        /**
         * The ids in the order a building draws them: the ids that suit the place first, shuffled with the seed, then the trophies of the
         * starting zone ({@link #START_ZONE}) that are not among them, shuffled with another draw of the seed. When no trophy suits the
         * place, only the starting-zone trophies. A set without origins, or an unknown place, gives its ids shuffled.
         */
        List<String> drawOrder(Place place, long seed) {
            List<String> local = new ArrayList<>(candidates(place));
            Collections.shuffle(local, new java.util.Random(seed));
            if (origins.isEmpty()) {
                return local;
            }
            List<String> start = new ArrayList<>();
            for (String id : ids) {
                Origin o = origins.get(id);
                if (o != null && o.zones().contains(START_ZONE) && !local.contains(id)) {
                    start.add(id);
                }
            }
            Collections.shuffle(start, new java.util.Random(seed ^ 0x5DEECE66DL));
            local.addAll(start);
            return local;
        }
    }

    /** The zone whose trophies complete a pool that has fewer trophies than a building has cells of that size. */
    static final String START_ZONE = "Zone1";

    /** Where a creature lives: the environments of the game's world spawns and their zones (Zone1 to Zone4, Ocean). */
    public record Origin(Set<String> environments, Set<String> zones) {
    }

    /**
     * The cargo cells of one prefab: the cells (paste frame of the prefab) that a load fills, the blocks a cell may carry, and the blocks that may
     * be stacked on top of a cell that carries one of stackOn (one chance in stackChance, as a probability).
     */
    public record Cargo(String prefab, List<Vector3i> cells, List<String> candidates, List<String> stackOn, List<String> stackIds, double stackChance) {
        /** Probability that a cell stays empty. */
        static final double EMPTY = 0.2;
        /** Probability that a load has a second kind of block. */
        static final double SECOND_KIND = 0.4;

        /** The blocks a load of this seed puts at cells, and the cells it leaves empty. */
        record Load(Map<Vector3i, String> placed, java.util.Set<Vector3i> empty) {
        }

        /**
         * The load of a seed: one kind of block, or two, drawn among the candidates; each cell carries one of them or stays empty, at least one cell
         * is loaded; a cell that carries a block of stackOn may get a block of stackIds on top. A pure function of the seed.
         */
        Load load(long seed) {
            java.util.SplittableRandom r = new java.util.SplittableRandom(VillageVariety.mix(seed, cells.size(), 0xCA860L, 0));
            List<String> pool = new ArrayList<>(candidates);
            List<String> kinds = new ArrayList<>();
            int count = pool.size() > 1 && r.nextDouble() < SECOND_KIND ? 2 : 1;
            for (int i = 0; i < count && !pool.isEmpty(); i++) {
                kinds.add(pool.remove(r.nextInt(pool.size())));
            }
            Map<Vector3i, String> placed = new LinkedHashMap<>();
            java.util.Set<Vector3i> empty = new java.util.LinkedHashSet<>();
            for (Vector3i c : cells) {
                if (r.nextDouble() < EMPTY) {
                    empty.add(c);
                } else {
                    placed.put(c, kinds.get(r.nextInt(kinds.size())));
                }
            }
            if (placed.isEmpty() && !cells.isEmpty()) {
                Vector3i c = cells.get(r.nextInt(cells.size()));
                empty.remove(c);
                placed.put(c, kinds.get(0));
            }
            if (!stackIds.isEmpty()) {
                for (Map.Entry<Vector3i, String> e : new ArrayList<>(placed.entrySet())) {
                    if (stackOn.contains(e.getValue()) && r.nextDouble() < stackChance) {
                        placed.put(new Vector3i(e.getKey()).add(0, 1, 0), stackIds.get(r.nextInt(stackIds.size())));
                    }
                }
            }
            return new Load(placed, empty);
        }
    }

    /** A trophy item of the asset pack: its id, hitbox type, kind (Head or Fish) and origin. */
    public record Trophy(String id, String hitbox, String kind, Origin origin) {
    }

    /** The place of a village: the environment of its ground (Env_Zone1_Plains) and its zone (Zone1), either empty when unknown. */
    public record Place(String environment, String zone) {
        public static final Place NONE = new Place("", "");
    }

    /** The kind of trophy that furnishes a building: the head of a creature (a whole fish is not drawn). */
    static final String HEAD = "Head";

    /** True when no group has an option. */
    public boolean isEmpty() {
        return roofs == null && beams == null && textiles.isEmpty() && awnings.isEmpty() && art.isEmpty() && cargo.isEmpty() && crops == null;
    }

    /** The climates of the "swaps" object (name to biome names), empty when there is none. Shared with the path styles. */
    static Map<String, Set<String>> climates(BsonDocument swaps) {
        Map<String, Set<String>> climates = new LinkedHashMap<>();
        if (swaps != null && swaps.containsKey("climates") && swaps.get("climates").isDocument()) {
            BsonDocument c = swaps.getDocument("climates");
            for (String k : c.keySet()) {
                Set<String> names = new java.util.LinkedHashSet<>();
                for (BsonValue v : array(c, k, "swaps.climates")) {
                    names.add(v.asString().getValue());
                }
                climates.put(k, Set.copyOf(names));
            }
        }
        return climates;
    }

    /** Parses the "swaps" object of the catalog. A field that is not valid throws IllegalArgumentException naming it. */
    static VillageSwaps parse(BsonDocument swaps) {
        Map<String, Set<String>> climates = climates(swaps);
        Family roofs = swaps.containsKey("roofs") ? family(swaps.getDocument("roofs"), "swaps.roofs", climates, false) : null;
        Family beams = swaps.containsKey("beams") ? family(swaps.getDocument("beams"), "swaps.beams", climates, false) : null;
        Family crops = swaps.containsKey("crops") ? family(swaps.getDocument("crops"), "swaps.crops", climates, true) : null;
        List<Accord> textiles = new ArrayList<>();
        if (swaps.containsKey("textiles")) {
            for (BsonValue v : array(swaps.getDocument("textiles"), "accords", "swaps.textiles")) {
                BsonDocument d = v.asDocument();
                textiles.add(new Accord(string(d, "curtain", "swaps.textiles"), string(d, "rug", "swaps.textiles"), biomes(d, climates)));
            }
        }
        List<String> awnings = new ArrayList<>();
        if (swaps.containsKey("awnings")) {
            for (BsonValue v : array(swaps.getDocument("awnings"), "colours", "swaps.awnings")) {
                awnings.add(v.asString().getValue());
            }
        }
        List<ArtSet> art = new ArrayList<>();
        if (swaps.containsKey("paintings")) {
            for (BsonValue v : array(swaps.getDocument("paintings"), "sets", "swaps.paintings")) {
                BsonDocument d = v.asDocument();
                if (d.containsKey("trophies")) {
                    // filled from the items of the asset pack once they are read, see withTrophies
                    art.add(new ArtSet(string(d, "name", "swaps.paintings"), List.of(), string(d, "trophies", "swaps.paintings"), Map.of()));
                    continue;
                }
                List<String> ids = new ArrayList<>();
                for (BsonValue id : array(d, "ids", "swaps.paintings")) {
                    ids.add(id.asString().getValue());
                }
                if (ids.size() < 2) {
                    throw new IllegalArgumentException("swaps.paintings: a set needs at least two ids");
                }
                art.add(new ArtSet(string(d, "name", "swaps.paintings"), List.copyOf(ids)));
            }
        }
        List<Cargo> cargo = new ArrayList<>();
        if (swaps.containsKey("cargo")) {
            for (BsonValue v : array(swaps, "cargo", "swaps")) {
                cargo.add(cargo(v.asDocument()));
            }
        }
        return new VillageSwaps(roofs, beams, List.copyOf(textiles), List.copyOf(awnings), List.copyOf(art), List.copyOf(cargo), crops, climates);
    }

    /** One entry of "cargo": prefab, cells ([x, y, z] lists), candidates and an optional stack (on, ids, chance). */
    private static Cargo cargo(BsonDocument d) {
        String where = "swaps.cargo";
        List<Vector3i> cells = new ArrayList<>();
        for (BsonValue c : array(d, "cells", where)) {
            if (!c.isArray() || c.asArray().size() != 3 || !c.asArray().stream().allMatch(BsonValue::isNumber)) {
                throw new IllegalArgumentException(where + ": a cell is [x, y, z]");
            }
            cells.add(new Vector3i(c.asArray().get(0).asNumber().intValue(), c.asArray().get(1).asNumber().intValue(), c.asArray().get(2).asNumber().intValue()));
        }
        List<String> candidates = new ArrayList<>();
        for (BsonValue c : array(d, "candidates", where)) {
            candidates.add(c.asString().getValue());
        }
        if (cells.isEmpty() || candidates.isEmpty()) {
            throw new IllegalArgumentException(where + ": cells and candidates must not be empty");
        }
        List<String> on = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        double chance = 0;
        if (d.containsKey("stack")) {
            BsonDocument st = d.getDocument("stack");
            for (BsonValue c : array(st, "on", where + ".stack")) {
                on.add(c.asString().getValue());
            }
            for (BsonValue c : array(st, "ids", where + ".stack")) {
                ids.add(c.asString().getValue());
            }
            chance = st.getNumber("chance").doubleValue();
            if (chance < 0 || chance > 1) {
                throw new IllegalArgumentException(where + ".stack: chance must be between 0 and 1");
            }
        }
        return new Cargo(string(d, "prefab", where), List.copyOf(cells), List.copyOf(candidates), List.copyOf(on), List.copyOf(ids), chance);
    }

    /** The biomes of an option: the names of its "biomes" list, each name that is a climate of the swaps replaced by the biomes of that climate. Empty: everywhere. */
    static Set<String> biomes(BsonDocument d, Map<String, Set<String>> climates) {
        Set<String> out = new java.util.LinkedHashSet<>();
        if (d.containsKey("biomes")) {
            for (BsonValue v : array(d, "biomes", "swaps option")) {
                String n = v.asString().getValue();
                Set<String> tag = climates.get(n);
                if (tag != null) {
                    out.addAll(tag);
                } else {
                    out.add(n);
                }
            }
        }
        return Set.copyOf(out);
    }

    private static Family family(BsonDocument d, String where, Map<String, Set<String>> climates, boolean restrictFirst) {
        List<String> to = new ArrayList<>();
        Map<String, Set<String>> only = new LinkedHashMap<>();
        for (BsonValue v : array(d, "to", where)) {
            if (v.isString()) {
                to.add(v.asString().getValue());
            } else {
                BsonDocument o = v.asDocument();
                String id = string(o, "id", where);
                to.add(id);
                Set<String> b = biomes(o, climates);
                if (!b.isEmpty()) {
                    only.put(id, b);
                }
            }
        }
        if (to.isEmpty()) {
            throw new IllegalArgumentException(where + ": to is empty");
        }
        if (!restrictFirst && only.containsKey(to.get(0))) {
            throw new IllegalArgumentException(where + ": the first option is the prefab's own and cannot be restricted");
        }
        return new Family(string(d, "from", where), List.copyOf(to), Map.copyOf(only));
    }

    private static BsonArray array(BsonDocument d, String field, String where) {
        if (!d.containsKey(field) || !d.get(field).isArray()) {
            throw new IllegalArgumentException(where + ": " + field + " missing or not an array");
        }
        return d.getArray(field);
    }

    private static String string(BsonDocument d, String field, String where) {
        if (!d.containsKey(field) || !d.get(field).isString()) {
            throw new IllegalArgumentException(where + ": " + field + " missing or not a string");
        }
        return d.getString(field).getValue();
    }

    // ---- existence ----

    /** The block ids a swap can produce, without the roof shapes and trunk forms (the stems and the colours). */
    List<String> targets() {
        List<String> out = new ArrayList<>();
        if (roofs != null) {
            out.addAll(roofs.to());
        }
        if (beams != null) {
            out.addAll(beams.to());
        }
        if (crops != null) {
            out.addAll(crops.to());
        }
        for (Accord a : textiles) {
            out.add("Cloth_Roof_" + a.curtain() + "_Flap");
            out.add("Cloth_Roof_" + a.rug() + "_Flat");
        }
        for (String c : awnings) {
            out.add("Cloth_Modern_" + c + "_Roof_Vertical_Flap");
            out.add("Cloth_Modern_" + c + "_Roof_Flat");
        }
        for (ArtSet s : art) {
            out.addAll(s.ids());
        }
        for (Cargo c : cargo) {
            out.addAll(c.candidates());
            out.addAll(c.stackIds());
        }
        return out;
    }

    /**
     * The swaps without the options whose block does not exist (a roof family needs its stem, an accord both of its cloths, a set
     * keeps its other ids). A group left without a choice is removed. missing receives the ids that were dropped.
     */
    VillageSwaps checked(Predicate<String> exists, List<String> missing) {
        Family r = roofs == null ? null : checkedFamily(roofs, exists, missing);
        Family b = beams == null ? null : checkedFamily(beams, exists, missing);
        Family k = crops == null ? null : checkedFamily(crops, exists, missing);
        List<Accord> t = new ArrayList<>();
        for (Accord a : textiles) {
            String flap = "Cloth_Roof_" + a.curtain() + "_Flap";
            String flat = "Cloth_Roof_" + a.rug() + "_Flat";
            if (exists.test(flap) && exists.test(flat)) {
                t.add(a);
            } else {
                missing.add(exists.test(flap) ? flat : flap);
            }
        }
        List<String> w = new ArrayList<>();
        for (String c : awnings) {
            String vertical = "Cloth_Modern_" + c + "_Roof_Vertical_Flap";
            String flat = "Cloth_Modern_" + c + "_Roof_Flat";
            if (exists.test(vertical) && exists.test(flat)) {
                w.add(c);
            } else {
                missing.add(exists.test(vertical) ? flat : vertical);
            }
        }
        List<ArtSet> sets = new ArrayList<>();
        for (ArtSet s : art) {
            List<String> ids = new ArrayList<>();
            for (String id : s.ids()) {
                if (exists.test(id)) {
                    ids.add(id);
                } else {
                    missing.add(id);
                }
            }
            if (ids.size() >= 2) {
                sets.add(new ArtSet(s.name(), List.copyOf(ids), s.hitbox(), s.origins()));
            }
        }
        List<Cargo> loads = new ArrayList<>();
        for (Cargo c : cargo) {
            List<String> candidates = new ArrayList<>();
            for (String id : c.candidates()) {
                if (exists.test(id)) {
                    candidates.add(id);
                } else {
                    missing.add(id);
                }
            }
            List<String> stackIds = new ArrayList<>();
            for (String id : c.stackIds()) {
                if (exists.test(id)) {
                    stackIds.add(id);
                } else {
                    missing.add(id);
                }
            }
            if (!candidates.isEmpty()) {
                loads.add(new Cargo(c.prefab(), c.cells(), List.copyOf(candidates), c.stackOn(), List.copyOf(stackIds), c.stackChance()));
            }
        }
        return new VillageSwaps(r, b, List.copyOf(t), List.copyOf(w), List.copyOf(sets), List.copyOf(loads), k, climates);
    }

    private static Family checkedFamily(Family f, Predicate<String> exists, List<String> missing) {
        List<String> to = new ArrayList<>();
        for (String stem : f.to()) {
            if (exists.test(stem)) {
                to.add(stem);
            } else {
                missing.add(stem);
            }
        }
        Map<String, Set<String>> only = new LinkedHashMap<>();
        for (String o : to) {
            if (f.only().containsKey(o)) {
                only.put(o, f.only().get(o));
            }
        }
        return to.size() < 2 ? null : new Family(f.from(), List.copyOf(to), Map.copyOf(only));
    }

    // ---- what a building draws ----

    /** A roof-shaped block of a wood or a stone (base name, without states). */
    private static final Pattern ROOF_SHAPE = Pattern.compile("^(Wood|Rock)_.+_Roof(_Flat|_Hollow|_Shallow|_Steep)?$");

    /**
     * The wood trim of a building that stays wood whatever the roof: the cells (paste frame) of wood trim blocks (any wood) that are not
     * part of the roof. A trim cell follows the roof only when all three hold: it lies above the top floor of the building, it is open to
     * the outside (its row along x or along z has no block of the prefab on one side, or nothing of the prefab stands above it), and it
     * touches a roof-shaped block directly or through other such cells (6 neighbours). Every floor (ground floor included, edges under the
     * walls included), every stair below the top floor and every covered trim cell stays wood. A floor is a layer where wood trim fills at
     * least half of the positions inside the walls (strictly inside the extent of its row along x and along z); without a floor every
     * layer counts as above it. One pass over the cells, read once with the prefab.
     */
    static Set<Vector3i> sheltered(Map<Vector3i, String> cells) {
        Map<Long, int[]> rowsX = new java.util.HashMap<>();
        Map<Long, int[]> rowsZ = new java.util.HashMap<>();
        Map<Long, Integer> tops = new java.util.HashMap<>();
        Map<Integer, int[]> layers = new java.util.TreeMap<>();
        for (Vector3i c : cells.keySet()) {
            int[] rx = rowsX.computeIfAbsent(key(c.y, c.z), k -> new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE});
            rx[0] = Math.min(rx[0], c.x);
            rx[1] = Math.max(rx[1], c.x);
            int[] rz = rowsZ.computeIfAbsent(key(c.y, c.x), k -> new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE});
            rz[0] = Math.min(rz[0], c.z);
            rz[1] = Math.max(rz[1], c.z);
            tops.merge(key(c.x, c.z), c.y, Math::max);
            int[] l = layers.computeIfAbsent(c.y, k -> new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE});
            l[0] = Math.min(l[0], c.x);
            l[1] = Math.max(l[1], c.x);
            l[2] = Math.min(l[2], c.z);
            l[3] = Math.max(l[3], c.z);
        }
        Set<Vector3i> trim = new java.util.HashSet<>();
        Set<Vector3i> roof = new java.util.HashSet<>();
        for (Map.Entry<Vector3i, String> e : cells.entrySet()) {
            Matcher m = PARTS.matcher(e.getValue());
            if (!m.matches()) {
                continue;
            }
            if (WOOD_TRIM.matcher(m.group(2)).matches()) {
                trim.add(e.getKey());
            } else if (ROOF_SHAPE.matcher(m.group(2)).matches()) {
                roof.add(e.getKey());
            }
        }
        // the top floor: the highest layer where wood trim fills half of the positions inside the walls
        int topFloor = Integer.MIN_VALUE;
        Vector3i probe = new Vector3i();
        for (Map.Entry<Integer, int[]> l : layers.entrySet()) {
            int y = l.getKey();
            int[] b = l.getValue();
            int inner = 0;
            int filled = 0;
            for (int x = b[0] + 1; x < b[1]; x++) {
                for (int z = b[2] + 1; z < b[3]; z++) {
                    if (inside(rowsX, rowsZ, x, y, z)) {
                        inner++;
                        if (trim.contains(probe.set(x, y, z))) {
                            filled++;
                        }
                    }
                }
            }
            if (inner > 0 && 2 * filled >= inner) {
                topFloor = y;
            }
        }
        // the trim that may follow the roof, then the part of it that a roof-shaped block reaches
        Set<Vector3i> open = new java.util.HashSet<>();
        for (Vector3i c : trim) {
            if (c.y > topFloor && (!inside(rowsX, rowsZ, c.x, c.y, c.z) || tops.get(key(c.x, c.z)) == c.y)) {
                open.add(c);
            }
        }
        Set<Vector3i> follows = new java.util.HashSet<>();
        java.util.ArrayDeque<Vector3i> queue = new java.util.ArrayDeque<>(roof);
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            Vector3i c = queue.poll();
            for (int[] d : sides) {
                Vector3i n = new Vector3i(c.x + d[0], c.y + d[1], c.z + d[2]);
                if (open.contains(n) && follows.add(n)) {
                    queue.add(n);
                }
            }
        }
        Set<Vector3i> out = new java.util.HashSet<>();
        for (Vector3i c : trim) {
            if (!follows.contains(c)) {
                out.add(new Vector3i(c));
            }
        }
        return Set.copyOf(out);
    }

    /** True when the row along x and the row along z of the cell, at its height, hold a block of the prefab on each side. */
    private static boolean inside(Map<Long, int[]> rowsX, Map<Long, int[]> rowsZ, int x, int y, int z) {
        int[] rx = rowsX.get(key(y, z));
        int[] rz = rowsZ.get(key(y, x));
        return rx != null && rz != null && x > rx[0] && x < rx[1] && z > rz[0] && z < rz[1];
    }

    private static long key(int a, int b) {
        return ((long) a << 32) ^ (b & 0xffffffffL);
    }

    /** What one building drew: an option index per group (ignored when the group is absent or the building has no such block) and the art seed. */
    public record Choice(int roof, int beam, int textile, int awning, long art, int crop) {
        /** The prefab as it is. */
        public static final Choice NONE = new Choice(0, 0, 0, 0, 0);

        public Choice(int roof, int beam, int textile, int awning, long art) {
            this(roof, beam, textile, awning, art, 0);
        }
    }

    /** True when the template holds a block the group renames. */
    boolean roofApplies(BuildingTemplate t) {
        return roofs != null && t.blocks().stream().anyMatch(n -> matchesFamily(base(n), roofs.from(), ROOF_SHAPES));
    }

    boolean beamApplies(BuildingTemplate t) {
        return beams != null && t.blocks().stream().anyMatch(n -> matchesFamily(base(n), beams.from(), BEAM_FORMS));
    }

    boolean cropApplies(BuildingTemplate t) {
        return crops != null && t.blocks().stream().anyMatch(n -> matchesFamily(base(n), crops.from(), CROP_FORMS));
    }

    boolean textileApplies(BuildingTemplate t) {
        return !textiles.isEmpty() && t.blocks().stream().anyMatch(n -> isTextile(base(n)));
    }

    boolean awningApplies(BuildingTemplate t) {
        return !awnings.isEmpty() && t.blocks().stream().anyMatch(n -> AWNING.matcher(base(n)).matches());
    }

    private static boolean isTextile(String base) {
        Matcher c = CURTAIN.matcher(base);
        Matcher r = RUG.matcher(base);
        return (c.matches() && !UNDYED.contains(c.group(1))) || (r.matches() && !UNDYED.contains(r.group(1)));
    }

    private static boolean matchesFamily(String base, String stem, List<String> shapes) {
        for (String s : shapes) {
            if (base.equals(stem + s)) {
                return true;
            }
        }
        return false;
    }

    private static String base(String name) {
        Matcher m = PARTS.matcher(name);
        return m.matches() ? m.group(2) : name;
    }

    /**
     * The renaming of one building: the block name after the biome look goes to the name its choice gives, or comes back unchanged
     * when no group matches or the new name does not exist. Pure, the same for every cell.
     */
    UnaryOperator<String> renamer(Choice c, BuildingTemplate t, Predicate<String> exists) {
        return renamer(c, t, exists, "");
    }

    /** The options allowed in a biome for each group: lists that are empty when the group does not apply to the template. */
    List<String> roofOptions(BuildingTemplate t, String biome) {
        return roofApplies(t) ? roofs.allowed(biome) : List.of();
    }

    List<String> beamOptions(BuildingTemplate t, String biome) {
        return beamApplies(t) ? beams.allowed(biome) : List.of();
    }

    /** The crops a field of the template may grow in a biome: empty when the template has no corn or the biome allows none (the corn stays). */
    List<String> cropOptions(BuildingTemplate t, String biome) {
        return cropApplies(t) ? crops.allowed(biome) : List.of();
    }

    List<Accord> accordOptions(BuildingTemplate t, String biome) {
        List<Accord> out = new ArrayList<>();
        if (textileApplies(t)) {
            for (Accord a : textiles) {
                if (a.biomes().isEmpty() || a.biomes().contains(biome)) {
                    out.add(a);
                }
            }
        }
        return out;
    }

    /**
     * The roof family a building is pasted with, or null when it keeps the prefab's own. A shape the new family lacks (a stone family has
     * no planks) keeps the roof as the prefab has it, for the whole building.
     */
    String roofTo(Choice c, BuildingTemplate t, Predicate<String> exists, String biome) {
        List<String> roofList = roofOptions(t, biome);
        if (roofList.isEmpty()) {
            return null;
        }
        String chosen = roofList.get(Math.floorMod(c.roof(), roofList.size()));
        return roofComplete(t, roofs.from(), chosen, exists) ? chosen : null;
    }

    /**
     * The cells that a building keeps as the prefab and the look have them whatever the roof: its floors, stairs and covered trim (see
     * {@link #sheltered}), when the roof turns to stone (a stone family renames the wood trim to cobble). A wood roof renames the trim with
     * it, so the interior stays wood.
     */
    Set<Vector3i> keptInside(Choice c, BuildingTemplate t, Predicate<String> exists, String biome) {
        String to = roofTo(c, t, exists, biome);
        return to == null || to.startsWith("Wood_") ? Set.of() : t.sheltered();
    }

    /** Same, for a biome name (without Tile. or Custom. prefix): only the options allowed there are drawn from. */
    UnaryOperator<String> renamer(Choice c, BuildingTemplate t, Predicate<String> exists, String biome) {
        List<String> roofList = roofOptions(t, biome);
        List<String> beamList = beamOptions(t, biome);
        List<Accord> accordList = accordOptions(t, biome);
        Family roof = roofList.isEmpty() ? null : roofs;
        Family beam = beamList.isEmpty() ? null : beams;
        Accord accord = accordList.isEmpty() ? null : accordList.get(Math.floorMod(c.textile(), accordList.size()));
        List<String> cropList = cropOptions(t, biome);
        String cropTo = cropList.isEmpty() ? null : cropList.get(Math.floorMod(c.crop(), cropList.size()));
        String awning = awningApplies(t) ? awnings.get(Math.floorMod(c.awning(), awnings.size())) : null;
        String roofTo = roofTo(c, t, exists, biome);
        String beamTo = beam == null ? null : beamList.get(Math.floorMod(c.beam(), beamList.size()));
        return name -> {
            Matcher m = PARTS.matcher(name);
            if (!m.matches()) {
                return name;
            }
            String base = m.group(2);
            String renamed = null;
            if (roofTo != null) {
                renamed = renameRoofFamily(base, roof.from(), roofTo);
            }
            if (renamed == null && beamTo != null) {
                renamed = renameStem(base, beam.from(), beamTo, BEAM_FORMS);
            }
            if (renamed == null && cropTo != null) {
                renamed = renameStem(base, crops.from(), cropTo, CROP_FORMS);
            }
            if (renamed == null && accord != null) {
                Matcher cm = CURTAIN.matcher(base);
                Matcher rm = RUG.matcher(base);
                if (cm.matches() && !UNDYED.contains(cm.group(1))) {
                    renamed = "Cloth_Roof_" + accord.curtain() + "_Flap";
                } else if (rm.matches() && !UNDYED.contains(rm.group(1))) {
                    renamed = "Cloth_Roof_" + accord.rug() + "_Flat";
                }
            }
            if (renamed == null && awning != null) {
                Matcher am = AWNING.matcher(base);
                if (am.matches()) {
                    renamed = "Cloth_Modern_" + awning + "_Roof_" + am.group(2);
                }
            }
            if (renamed == null || renamed.equals(base)) {
                return name;
            }
            String out = m.group(1) + renamed + (m.group(3) == null ? "" : m.group(3));
            return exists.test(out) ? out : name;
        };
    }

    /** The trim of a stone roof: each wooden shape goes to the same shape of the cobble of that stone (same texture). Fences and gates are not trim. */
    static final Map<String, String> STONE_TRIM = Map.of("_Stairs", "_Cobble_Stairs", "_Planks", "_Cobble", "_Planks_Half", "_Cobble_Half", "_Decorative", "_Cobble",
            "_Ornate", "_Cobble", "_Beam", "_Cobble_Beam");

    /** The name a block of the roof family and its trim takes in the family of to, or null when it is neither (or, for a stone, has no equivalent: see the empty string). */
    private static String renameRoofFamily(String base, String from, String to) {
        String renamed = renameStem(base, from, to, ROOF_SHAPES);
        if (renamed != null || !from.endsWith(ROOF_ENDING) || !to.endsWith(ROOF_ENDING)) {
            return renamed;
        }
        String wood = from.substring(0, from.length() - ROOF_ENDING.length());
        String woodTo = to.substring(0, to.length() - ROOF_ENDING.length());
        if (woodTo.startsWith("Wood_")) {
            return renameStem(base, wood, woodTo, TRIM_SHAPES);
        }
        String stone = woodTo.endsWith("_Cobble") ? woodTo.substring(0, woodTo.length() - "_Cobble".length()) : woodTo;
        for (String shape : TRIM_SHAPES) {
            if (base.equals(wood + shape)) {
                String mapped = STONE_TRIM.get(shape);
                return mapped == null ? stone + "_NoStoneShape" + shape : stone + mapped;
            }
        }
        return null;
    }

    /** True when every roof and trim block of the template exists in the family of to. */
    boolean roofComplete(BuildingTemplate t, String from, String to, Predicate<String> exists) {
        for (String name : t.blocks()) {
            Matcher m = PARTS.matcher(name);
            if (!m.matches()) {
                continue;
            }
            String renamed = renameRoofFamily(m.group(2), from, to);
            if (renamed != null && !exists.test(m.group(1) + renamed + (m.group(3) == null ? "" : m.group(3)))) {
                return false;
            }
        }
        return true;
    }

    private static String renameStem(String base, String from, String to, List<String> shapes) {
        for (String s : shapes) {
            if (base.equals(from + s)) {
                return to + s;
            }
        }
        return null;
    }

    /**
     * The swaps with their trophy sets filled from the trophy items of the asset pack: a set that names a hitbox gets, sorted by id, every
     * trophy of the kind {@link #HEAD} with that hitbox, with the origin of each. A set left without a trophy is removed.
     */
    VillageSwaps withTrophies(List<Trophy> trophies) {
        List<ArtSet> sets = new ArrayList<>();
        for (ArtSet s : art) {
            if (s.hitbox() == null) {
                sets.add(s);
                continue;
            }
            Map<String, Origin> origins = new java.util.TreeMap<>();
            for (Trophy t : trophies) {
                if (s.hitbox().equals(t.hitbox()) && HEAD.equals(t.kind())) {
                    origins.put(t.id(), t.origin());
                }
            }
            if (!origins.isEmpty()) {
                sets.add(new ArtSet(s.name(), List.copyOf(origins.keySet()), s.hitbox(), Map.copyOf(origins)));
            }
        }
        return new VillageSwaps(roofs, beams, textiles, awnings, List.copyOf(sets), cargo, crops, climates);
    }

    /**
     * The trophy items of a folder of the asset pack (Orbis_Trophy_*.json): hitbox of the block, and the Environment, Zone and Kind tags (a
     * trophy without a Kind tag is a head). A file that cannot be read is skipped, its name goes in unreadable.
     */
    static List<Trophy> readTrophies(java.nio.file.Path dir, List<String> unreadable) {
        List<Trophy> out = new ArrayList<>();
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(dir)) {
            for (java.nio.file.Path f : files.filter(p -> p.getFileName().toString().startsWith("Orbis_Trophy_") && p.getFileName().toString().endsWith(".json")).sorted().toList()) {
                String file = f.getFileName().toString();
                String id = file.substring(0, file.length() - ".json".length());
                try {
                    BsonDocument d = BsonDocument.parse(java.nio.file.Files.readString(f, java.nio.charset.StandardCharsets.UTF_8));
                    BsonDocument tags = d.getDocument("Tags");
                    String kind = tags.containsKey("Kind") && !tags.getArray("Kind").isEmpty() ? tags.getArray("Kind").get(0).asString().getValue() : HEAD;
                    out.add(new Trophy(id, d.getDocument("BlockType").getString("HitboxType").getValue(), kind,
                            new Origin(strings(tags, "Environment"), strings(tags, "Zone"))));
                } catch (RuntimeException e) {
                    unreadable.add(id);
                }
            }
        } catch (java.io.IOException e) {
            unreadable.add(dir.toString());
        }
        return out;
    }

    private static Set<String> strings(BsonDocument d, String field) {
        Set<String> out = new java.util.TreeSet<>();
        if (d.containsKey(field) && d.get(field).isArray()) {
            for (BsonValue v : d.getArray(field)) {
                out.add(v.asString().getValue());
            }
        }
        return Set.copyOf(out);
    }

    /** The cargo entry of a template's prefab, null when it has none. */
    Cargo cargoOf(BuildingTemplate t) {
        for (Cargo c : cargo) {
            if (c.prefab().equals(t.prefab())) {
                return c;
            }
        }
        return null;
    }

    /** The load of a building's cargo cells for its draw, null when its prefab has none. */
    Cargo.Load cargoFor(Choice c, BuildingTemplate t) {
        Cargo entry = cargoOf(t);
        return entry == null ? null : entry.load(c.art());
    }

    /** The art of a building at no known place, see {@link #artFor(Choice, BuildingTemplate, Place)}. */
    Map<Vector3i, String> artFor(Choice c, BuildingTemplate t) {
        return artFor(c, t, Place.NONE);
    }

    /**
     * The block each painting or trophy cell of a building gets: the cells of one set are given the ids of the set that suit the place (the
     * trophies of a set whose creature lives in the environment of the place, else its zone, then the trophies of the starting zone, see
     * {@link ArtSet#drawOrder}) in an order drawn from the art seed, so no id repeats within the building until the cells outnumber the ids. A cell whose block is in no set keeps its block. The cells are ordered by height, then z, then x, so the result does not depend on
     * the order of the template.
     */
    Map<Vector3i, String> artFor(Choice c, BuildingTemplate t, Place place) {
        Map<Vector3i, String> out = new LinkedHashMap<>();
        for (int s = 0; s < art.size(); s++) {
            ArtSet set = art.get(s);
            List<String> pool = set.drawOrder(place, c.art() * 31 + s);
            if (pool.isEmpty()) {
                continue;
            }
            int next = 0;
            for (BuildingTemplate.Art a : t.art()) {
                if (set.ids().contains(a.name())) {
                    out.put(new Vector3i(a.at()), pool.get(next++ % pool.size()));
                }
            }
        }
        return out;
    }
}
