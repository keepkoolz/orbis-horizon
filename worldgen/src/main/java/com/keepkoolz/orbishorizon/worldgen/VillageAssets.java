package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabStore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Level;

/** The village catalog and the building templates read from the prefabs it names, loaded once at startup. */
final class VillageAssets {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String CATALOG_PATH = "Server/Villages/catalog.json";
    private static final String ORDERS_PATH = "Server/Villages/orders.json";
    private static final String TROPHY_ITEMS = "Server/Item/Items/Furniture";
    private static final String STATION_TYPE = "station";
    private static final Loaded EMPTY = new Loaded(new VillageCatalog(List.of(), java.util.Set.of(), Map.of()), Map.of(), List.of());
    /** Block id of the swaps whose existence is tested only when the block registry answers for a block every game has. */
    private static final String PROBE_BLOCK = "Rock_Stone";
    private static volatile Loaded current = EMPTY;

    private VillageAssets() {
    }

    /**
     * The catalog without the variants that could not be used, the templates of the kept variants by prefab path, and one
     * warning per dropped variant. trees holds the extent of each tree prefab of the catalog that could be read.
     */
    record Loaded(VillageCatalog catalog, Map<String, BuildingTemplate> templates, List<String> warnings,
                  Map<String, VillageTrees.Template> trees, Map<String, ResidentLayout> layouts,
                  Map<String, List<org.joml.Vector3i>> roleCells, Map<String, SaleSign> saleSigns,
                  Map<String, LodgingLayout> lodging) {
        Loaded(VillageCatalog catalog, Map<String, BuildingTemplate> templates, List<String> warnings, Map<String, VillageTrees.Template> trees,
               Map<String, ResidentLayout> layouts, Map<String, List<org.joml.Vector3i>> roleCells, Map<String, SaleSign> saleSigns) {
            this(catalog, templates, warnings, trees, layouts, roleCells, saleSigns, Map.of());
        }

        Loaded(VillageCatalog catalog, Map<String, BuildingTemplate> templates, List<String> warnings, Map<String, VillageTrees.Template> trees,
               Map<String, ResidentLayout> layouts, Map<String, List<org.joml.Vector3i>> roleCells) {
            this(catalog, templates, warnings, trees, layouts, roleCells, Map.of(), Map.of());
        }

        Loaded(VillageCatalog catalog, Map<String, BuildingTemplate> templates, List<String> warnings, Map<String, VillageTrees.Template> trees) {
            this(catalog, templates, warnings, trees, Map.of(), Map.of(), Map.of(), Map.of());
        }

        Loaded(VillageCatalog catalog, Map<String, BuildingTemplate> templates, List<String> warnings) {
            this(catalog, templates, warnings, Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        }

        /** The "for sale" sign of a house prefab, null when the prefab has none or its type is not for sale. */
        SaleSign saleSign(String prefab) {
            return saleSigns.get(prefab);
        }

        /** The doors and rooms of the building of a prefab, NONE when it has none. */
        LodgingLayout lodging(String prefab) {
            return lodging.getOrDefault(prefab, LodgingLayout.NONE);
        }

        /** The residents of the building of a prefab: its role markers and seats, empty when it has none or its layout is not valid. */
        ResidentLayout layout(String prefab) {
            ResidentLayout l = layouts.get(prefab);
            return l == null ? ResidentLayout.EMPTY : l;
        }

        /** The cells of every role marker of a prefab, valid layout or not: the paste turns them back into air. */
        List<org.joml.Vector3i> roleCells(String prefab) {
            List<org.joml.Vector3i> cells = roleCells.get(prefab);
            return cells == null ? List.of() : cells;
        }

        /**
         * True when at least one building type keeps a variant. Without one no village can be laid out, so the site search is
         * skipped. A village whose station type has no variant is planned as a hamlet.
         */
        boolean usable() {
            for (VillageCatalog.BuildingType t : catalog.types()) {
                if (!t.variants().isEmpty()) {
                    return true;
                }
            }
            return false;
        }
    }

    /** The loaded data, never null: an empty catalog until load succeeds. */
    static Loaded current() {
        return current;
    }

    /**
     * Resolves the variants of c against the prefabs. prefabJson gives the JSON of a prefab path or null. A variant whose
     * prefab is missing or invalid is dropped with a warning, and so is a station variant without exactly one landing pad
     * or without exactly one NPC point, and a variant with several anchors for a type that is not central.
     */
    static Loaded resolve(VillageCatalog c, Function<String, String> prefabJson) {
        return resolve(c, prefabJson, null);
    }

    /**
     * Same, and with a block existence test the swaps lose the options whose block does not exist, with one warning for all of them. A
     * null test keeps the swaps as they are. A tree prefab that is missing or unreadable is dropped, with one warning for all of them.
     */
    static Loaded resolve(VillageCatalog c, Function<String, String> prefabJson, Predicate<String> blockExists) {
        return resolve(c, prefabJson, blockExists, List.of());
    }

    /** Same, with the trophy items of the asset pack: the trophy sets of the swaps are filled from them. */
    static Loaded resolve(VillageCatalog c, Function<String, String> prefabJson, Predicate<String> blockExists, List<VillageSwaps.Trophy> trophies) {
        Map<String, BuildingTemplate> templates = new LinkedHashMap<>();
        Map<String, ResidentLayout> layouts = new LinkedHashMap<>();
        Map<String, List<org.joml.Vector3i>> roleCells = new LinkedHashMap<>();
        Map<String, SaleSign> saleSigns = new LinkedHashMap<>();
        Map<String, LodgingLayout> lodging = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        List<VillageCatalog.BuildingType> types = new ArrayList<>();
        for (VillageCatalog.BuildingType t : c.types()) {
            List<VillageCatalog.Variant> kept = new ArrayList<>();
            for (VillageCatalog.Variant v : t.variants()) {
                String[] why = new String[1];
                BuildingTemplate template = template(v.prefab(), templates, prefabJson, why);
                String problem = why[0];
                if (problem == null && STATION_TYPE.equals(t.id()) && (template.pads() != 1 || template.npcPoints().size() != 1)) {
                    problem = "a station needs exactly one landing pad (7 x 7 layer centred on a Rock_Basalt) and exactly one NPC point";
                    template = null;
                }
                if (problem == null && !t.center() && template.central()) {
                    problem = "several " + PrefabAnchors.ANCHOR_BLOCK + " are allowed only for a central piece (center), a building has one";
                    template = null;
                }
                SaleSign sign = null;
                if (problem == null && t.salePrice() > 0) {
                    List<SaleSign> signs = saleSignsOf(v.prefab(), prefabJson);
                    if (signs.size() == 1) {
                        sign = signs.get(0);
                    } else {
                        problem = "a type with a sale price needs exactly one " + SaleSign.BLOCK + " in each variant, this one has " + signs.size();
                        template = null;
                    }
                }
                if (problem != null) {
                    warnings.add("Village building " + t.id() + ", variant " + v.prefab() + " dropped: " + problem);
                    continue;
                }
                if ("inn".equals(t.id())) {
                    lodging.put(v.prefab(), innLodging(v.prefab(), prefabJson));
                }
                if (sign != null) {
                    saleSigns.put(v.prefab(), sign);
                    lodging.put(v.prefab(), houseLodging(v.prefab(), prefabJson));
                }
                templates.put(v.prefab(), template.keepingDecor(java.util.Set.copyOf(t.keepDecor())));
                layouts.put(v.prefab(), layoutOf(t.id(), v.prefab(), prefabJson, c.seatBlocks(), warnings, roleCells));
                kept.add(v);
            }
            types.add(new VillageCatalog.BuildingType(t.id(), t.category(), List.copyOf(kept), t.hamlet(), t.village(), t.group(),
                    t.preferAtHouses(), t.center(), t.food(), t.keepDecor(), t.salePrice()));
        }
        List<VillageCatalog.Variant> cabins = new ArrayList<>();
        for (VillageCatalog.Variant v : c.cabins()) {
            String[] why = new String[1];
            BuildingTemplate template = template(v.prefab(), templates, prefabJson, why);
            if (why[0] == null && template.central()) {
                why[0] = "several " + PrefabAnchors.ANCHOR_BLOCK + " are allowed only for a central piece, a cabin has one";
            }
            if (why[0] != null) {
                warnings.add("Trapper cabin " + v.prefab() + " dropped: " + why[0]);
                continue;
            }
            templates.put(v.prefab(), template);
            layouts.put(v.prefab(), layoutOf("cabin", v.prefab(), prefabJson, c.seatBlocks(), warnings, roleCells));
            cabins.add(v);
        }
        List<VillageCatalog.Variant> witchHouses = new ArrayList<>();
        for (VillageCatalog.Variant v : c.witchHouses()) {
            String[] why = new String[1];
            BuildingTemplate template = template(v.prefab(), templates, prefabJson, why);
            if (why[0] == null && template.central()) {
                why[0] = "several " + PrefabAnchors.ANCHOR_BLOCK + " are allowed only for a central piece, a witch house has one";
            }
            if (why[0] != null) {
                warnings.add("Witch house " + v.prefab() + " dropped: " + why[0]);
                continue;
            }
            // a witch house keeps all its exterior decor: shelves, candles, statues and the nest are part of the house
            java.util.Set<String> decorIds = new java.util.HashSet<>();
            for (VillageDecor.Group g : template.decor()) {
                decorIds.addAll(g.ids());
            }
            templates.put(v.prefab(), template.keepingDecor(decorIds));
            layouts.put(v.prefab(), layoutOf("witch", v.prefab(), prefabJson, c.seatBlocks(), warnings, roleCells));
            witchHouses.add(v);
        }
        VillageSwaps swaps = c.swaps().withTrophies(trophies);
        if (blockExists != null && !swaps.isEmpty()) {
            List<String> missing = new ArrayList<>();
            swaps = swaps.checked(blockExists, missing);
            if (!missing.isEmpty()) {
                warnings.add("Village swaps: " + missing.size() + " block(s) do not exist and are not used (" + String.join(", ", missing.stream().distinct().limit(6).toList()) + ")");
            }
        }
        Map<String, VillageTrees.Template> trees = new LinkedHashMap<>();
        List<String> lost = new ArrayList<>();
        for (String prefab : VillageTrees.prefabsOf(c.trees())) {
            try {
                String json = prefabJson.apply(prefab);
                if (json == null) {
                    lost.add(prefab);
                } else {
                    trees.put(prefab, VillageTrees.read(prefab, json));
                }
            } catch (RuntimeException e) {
                lost.add(prefab);
            }
        }
        if (!lost.isEmpty()) {
            warnings.add("Village trees: " + lost.size() + " prefab(s) not found or unreadable and not used (" + String.join(", ", lost.stream().limit(3).toList()) + ")");
        }
        return new Loaded(new VillageCatalog(List.copyOf(types), c.biomes(), c.styles(), swaps, c.trees(), c.forestBiomes(), List.copyOf(cabins), c.seatBlocks(), List.copyOf(witchHouses), c.swampBiomes()),
                Map.copyOf(templates), List.copyOf(warnings), Map.copyOf(trees), Map.copyOf(layouts), Map.copyOf(roleCells), Map.copyOf(saleSigns), Map.copyOf(lodging));
    }

    /** The lodging of an inn prefab: its rooms and the cells of their doors, none when it cannot be read again. */
    private static LodgingLayout innLodging(String prefab, Function<String, String> prefabJson) {
        try {
            String json = prefabJson.apply(prefab);
            if (json == null) {
                return LodgingLayout.NONE;
            }
            List<InnRoom> rooms = InnRooms.of(json);
            List<org.joml.Vector3i> doors = new ArrayList<>();
            for (InnRoom r : rooms) {
                doors.addAll(r.door());
            }
            return new LodgingLayout(List.copyOf(doors), List.copyOf(rooms));
        } catch (RuntimeException e) {
            return LodgingLayout.NONE;
        }
    }

    /** The door cells of a priced house and the inside cell of each, none when the prefab cannot be read again. */
    private static LodgingLayout houseLodging(String prefab, Function<String, String> prefabJson) {
        try {
            String json = prefabJson.apply(prefab);
            if (json == null) {
                return LodgingLayout.NONE;
            }
            List<org.joml.Vector3i> doors = HouseDoors.of(json);
            List<org.joml.Vector3i> insides;
            try {
                insides = HouseDoors.insides(json);
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Inside cells of %s not read, its doors stay locked without them", prefab);
                WorldgenApi.telemetry().error("worldgen", e, null, "village.doors");
                insides = List.of();
            }
            return new LodgingLayout(List.copyOf(doors), List.of(), insides);
        } catch (RuntimeException e) {
            return LodgingLayout.NONE;
        }
    }

    /** The sale signs of a prefab, none when it cannot be read again. */
    private static List<SaleSign> saleSignsOf(String prefab, Function<String, String> prefabJson) {
        try {
            String json = prefabJson.apply(prefab);
            return json == null ? List.of() : SaleSign.find(json);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /**
     * The layout of a kept building prefab. A layout that does not suit the type, or a prefab that cannot be read again, gives an empty
     * layout with a warning: the building is built without residents.
     */
    private static ResidentLayout layoutOf(String type, String prefab, Function<String, String> prefabJson, Map<String, Integer> seatBlocks,
                                           List<String> warnings, Map<String, List<org.joml.Vector3i>> roleCells) {
        try {
            org.bson.BsonDocument doc = org.bson.BsonDocument.parse(prefabJson.apply(prefab));
            ResidentLayout layout = ResidentLayout.parse(doc, seatBlocks);
            if ("farm".equals(type)) {
                for (String role : ResidentLayout.otherNpcRoles(doc)) {
                    warnings.add("Farm animal role " + role + " ignored in prefab " + prefab);
                }
            }
            roleCells.put(prefab, layout.markers().stream().map(m -> m.cell()).toList());
            String problem = layout.validFor(type);
            if (problem == null) {
                return layout;
            }
            warnings.add("Village building " + type + ", prefab " + prefab + " has no residents: " + problem);
        } catch (RuntimeException e) {
            warnings.add("Village building " + type + ", prefab " + prefab + " has no residents: markers unreadable (" + e.getMessage() + ")");
        }
        return ResidentLayout.EMPTY;
    }

    /**
     * The template of a prefab: the one already read, else the prefab read and parsed. Null, with the problem in why[0], when the prefab
     * is missing, unreadable or refused by {@link PrefabAnchors}.
     */
    private static BuildingTemplate template(String prefab, Map<String, BuildingTemplate> templates, Function<String, String> prefabJson, String[] why) {
        BuildingTemplate known = templates.get(prefab);
        if (known != null) {
            return known;
        }
        String json;
        try {
            json = prefabJson.apply(prefab);
        } catch (RuntimeException e) {
            why[0] = "cannot be read (" + e.getMessage() + ")";
            return null;
        }
        if (json == null) {
            why[0] = "prefab not found";
            return null;
        }
        PrefabAnchors.Result r = PrefabAnchors.parse(prefab, json);
        if (r.error() != null) {
            why[0] = r.error();
            return null;
        }
        return r.template();
    }

    /**
     * Reads Server/Villages/catalog.json of the asset pack named packName (the plugin identifier) and the prefabs it lists
     * through the prefab store, then keeps the result for current(). A failure leaves an empty catalog and goes to telemetry.
     */
    static void load(String packName) {
        try {
            AssetPack pack = AssetModule.get().getAssetPack(packName);
            if (pack == null) {
                throw new IllegalStateException("asset pack " + packName + " not registered");
            }
            Path file = pack.getRoot().resolve(CATALOG_PATH);
            VillageCatalog catalog = VillageCatalog.parse(Files.readString(file, StandardCharsets.UTF_8));
            List<String> unreadable = new ArrayList<>();
            List<VillageSwaps.Trophy> trophies = VillageSwaps.readTrophies(pack.getRoot().resolve(TROPHY_ITEMS), unreadable);
            if (!unreadable.isEmpty()) {
                LOGGER.at(Level.WARNING).log("Village trophies: %d item file(s) cannot be read and are not used (%s)", unreadable.size(), String.join(", ", unreadable.stream().limit(3).toList()));
            }
            Loaded loaded = resolve(catalog, VillageAssets::readPrefab, blockTest(), trophies);
            for (String w : loaded.warnings()) {
                LOGGER.at(Level.WARNING).log("%s", w);
            }
            current = loaded;
            loadOrders(pack.getRoot().resolve(ORDERS_PATH));
        } catch (Exception e) {
            current = EMPTY;
            LOGGER.at(Level.WARNING).withCause(e).log("Villages: catalog not loaded, no village will be generated");
            try {
                WorldgenApi.telemetry().error("worldgen", e, null, "village.catalog");
            } catch (RuntimeException ignored) {
                // Telemetry is not available either.
            }
        }
    }

    /** Reads the order lists of the villagers. A file that cannot be read leaves no list: the villagers then ask for nothing. */
    private static void loadOrders(Path file) {
        try {
            VillagerOrderLists.set(VillagerOrderLists.parse(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            VillagerOrderLists.set(Map.of());
            LOGGER.at(Level.WARNING).withCause(e).log("Villages: order lists not loaded, villagers will ask for nothing");
            try {
                WorldgenApi.telemetry().error("worldgen", e, null, "village.orders");
            } catch (RuntimeException ignored) {
                // Telemetry is not available either.
            }
        }
    }

    /**
     * The block existence test of the game's registry, or null when the registry does not know a block every game has (assets not
     * loaded yet): the swaps then stay whole and the paste skips the names that do not exist.
     */
    private static Predicate<String> blockTest() {
        try {
            if (BlockType.getAssetMap().getIndex(PROBE_BLOCK) < 0) {
                return null;
            }
            return id -> BlockType.getAssetMap().getIndex(id) >= 0;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static String readPrefab(String prefab) {
        try {
            Path path = PrefabStore.get().findAssetPrefabPath(prefab);
            return path == null ? null : Files.readString(path, StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }
}
