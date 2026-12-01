package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/** Draws the list of buildings of a village or hamlet from the catalog. */
final class VillageComposition {
    private VillageComposition() {
    }

    /** One building to place: its type, the chosen prefab and what the layout needs to know about it. */
    record Pick(String type, String prefab, VillageCatalog.Category category, boolean center) {
    }

    /**
     * Draws the buildings, sorted as station, inn group, center, other public buildings, medium houses, small houses.
     * Only one center type is kept: the chance of a later one applies when no earlier one was drawn (the fountain, then the well).
     * Houses are drawn first so that the inn group can prefer the inn from enough houses. A type without variant is
     * never drawn. The zone is the part of the village zone before the first underscore.
     */
    static List<Pick> draw(SplittableRandom rnd, VillageCatalog c, boolean village, String zone) {
        return draw(rnd, c, village, zone, true);
    }

    /**
     * Same as the four-argument draw. Without a station the station type is drawn like any other and then left out, so the other
     * buildings are the ones the same draw gives with a station.
     */
    static List<Pick> draw(SplittableRandom rnd, VillageCatalog c, boolean village, String zone, boolean withStation) {
        String zoneKey = zoneKey(zone);
        List<Pick> picks = new ArrayList<>();
        int houses = 0;
        for (VillageCatalog.BuildingType t : c.types()) {
            if (t.category() == VillageCatalog.Category.RESIDENTIAL) {
                houses += drawType(rnd, t, village, zoneKey, picks);
            }
        }
        Map<String, List<VillageCatalog.BuildingType>> groups = new LinkedHashMap<>();
        for (VillageCatalog.BuildingType t : c.types()) {
            if (t.category() != VillageCatalog.Category.PUBLIC) {
                continue;
            }
            if (t.group().isEmpty()) {
                if (t.center() && picks.stream().anyMatch(Pick::center)) {
                    // one central piece at most: a later center type is drawn only when no earlier one was
                    continue;
                }
                drawType(rnd, t, village, zoneKey, picks);
            } else {
                groups.computeIfAbsent(t.group(), k -> new ArrayList<>()).add(t);
            }
        }
        for (List<VillageCatalog.BuildingType> members : groups.values()) {
            VillageCatalog.BuildingType chosen = null;
            for (VillageCatalog.BuildingType t : members) {
                if (rule(t, village).max() > 0 && variant(null, t, zoneKey) != null) {
                    if (t.preferAtHouses() > 0 && houses >= t.preferAtHouses()) {
                        chosen = t;
                        break;
                    }
                    if (chosen == null) {
                        chosen = t;
                    }
                }
            }
            if (chosen != null) {
                drawType(rnd, chosen, village, zoneKey, picks);
            }
        }
        picks.sort(Comparator.comparingInt(p -> rank(p, c)));
        if (!withStation) {
            picks.removeIf(p -> p.type().equals("station"));
        }
        return picks;
    }

    /** The part of the village zone before the first underscore. */
    static String zoneKey(String zone) {
        return zone == null ? "" : zone.contains("_") ? zone.substring(0, zone.indexOf('_')) : zone;
    }

    /** Whether the picked building is a food shop of the catalog. */
    static boolean isFood(VillageCatalog c, String type) {
        for (VillageCatalog.BuildingType t : c.types()) {
            if (t.food() && t.id().equals(type)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The food shop a village takes when the draw gave none that has a template: the first food type of the catalog that has a variant
     * of the zone (or a general one) with a template, a variant drawn between those with a template. Null when no food type can be built.
     */
    static Pick foodFallback(SplittableRandom rnd, VillageCatalog c, String zone, Map<String, BuildingTemplate> templates) {
        String zoneKey = zoneKey(zone);
        for (VillageCatalog.BuildingType t : c.types()) {
            if (!t.food()) {
                continue;
            }
            List<VillageCatalog.Variant> pool = usable(t, zoneKey, templates);
            if (!pool.isEmpty()) {
                return new Pick(t.id(), pool.get(rnd.nextInt(pool.size())).prefab(), t.category(), t.center());
            }
        }
        return null;
    }

    /** The variants of a type for a zone (those of the zone, else the general ones) that have a template. */
    static List<VillageCatalog.Variant> usable(VillageCatalog.BuildingType t, String zoneKey, Map<String, BuildingTemplate> templates) {
        List<VillageCatalog.Variant> pool = t.variants().stream().filter(v -> v.zones().contains(zoneKey)).toList();
        if (pool.isEmpty()) {
            pool = t.variants().stream().filter(v -> v.zones().isEmpty()).toList();
        }
        return pool.stream().filter(v -> templates.containsKey(v.prefab())).toList();
    }

    private static int rank(Pick p, VillageCatalog c) {
        if (p.category() == VillageCatalog.Category.RESIDENTIAL) {
            return p.type().equals("house_medium") ? 4 : p.type().equals("house_small") ? 5 : 6;
        }
        if (p.type().equals("station")) {
            return 0;
        }
        for (VillageCatalog.BuildingType t : c.types()) {
            if (t.id().equals(p.type()) && !t.group().isEmpty()) {
                return 1;
            }
        }
        return p.center() ? 2 : 3;
    }

    private static VillageCatalog.Rule rule(VillageCatalog.BuildingType t, boolean village) {
        return village ? t.village() : t.hamlet();
    }

    private static int drawType(SplittableRandom rnd, VillageCatalog.BuildingType t, boolean village, String zoneKey, List<Pick> out) {
        if (t.variants().isEmpty()) {
            return 0;
        }
        VillageCatalog.Rule r = rule(t, village);
        if (r.max() <= 0 || rnd.nextDouble() >= r.chance()) {
            return 0;
        }
        int count = r.min() + rnd.nextInt(r.max() - r.min() + 1);
        if (t.category() == VillageCatalog.Category.PUBLIC) {
            count = Math.min(count, 1);
        }
        for (int i = 0; i < count; i++) {
            VillageCatalog.Variant v = variant(rnd, t, zoneKey);
            if (v == null) {
                return i;
            }
            out.add(new Pick(t.id(), v.prefab(), t.category(), t.center()));
        }
        return count;
    }

    /** A variant of the zone if there is one, otherwise a general variant, otherwise none. Without a random source it only tells whether one is usable. */
    private static VillageCatalog.Variant variant(SplittableRandom rnd, VillageCatalog.BuildingType t, String zoneKey) {
        List<VillageCatalog.Variant> pool = t.variants().stream().filter(v -> v.zones().contains(zoneKey)).toList();
        if (pool.isEmpty()) {
            pool = t.variants().stream().filter(v -> v.zones().isEmpty()).toList();
        }
        if (pool.isEmpty()) {
            return null;
        }
        return rnd == null ? pool.get(0) : pool.get(rnd.nextInt(pool.size()));
    }
}
