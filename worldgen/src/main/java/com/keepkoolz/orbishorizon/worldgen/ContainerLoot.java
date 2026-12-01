package com.keepkoolz.orbishorizon.worldgen;

import org.joml.Vector3i;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The loot of the chests of a village. A chest of a village prefab that holds an inventory gets a drop list of the game as the droplist of
 * its block component, the way the game's block spawners give their chests one: the game rolls the list once when the chest enters the
 * world (the Stash module: one roll of the list, each item in a slot drawn from the position of the chest, a few slots filled and the
 * others empty), then clears the droplist so the chest is never filled again, after a restart or when a player opens it.
 * <p>
 * The list is the lowest encounter tier of the zone of the village (Zone1_Encounters_Tier1 and its Zone2 and Zone3 equivalents), the
 * list the game gives its crude chests in the encounters of that zone. A village is never given more: the higher tiers add armour sets,
 * repair kits and potions, and Zone4 lists hold rare thorium gear. Barrels, crates, wardrobes and shelves of the prefabs are decoration
 * with no inventory, they stay as they are (the game gives a barrel or a crate its own list, Barrels, only when it is broken).
 */
final class ContainerLoot {
    /** The drop lists a village may give a chest, by zone: nothing outside this set is ever used. */
    static final Map<String, String> LISTS = Map.of(
            "Zone1", "Zone1_Encounters_Tier1",
            "Zone2", "Zone2_Encounters_Tier1",
            "Zone3", "Zone3_Encounters_Tier1");

    /** A chest of the game's furniture families: Furniture_<family>_Chest_Small or _Large, with the block state suffix of a chest that opens. */
    private static final Pattern CHEST = Pattern.compile("^\\*?Furniture_[A-Za-z]+_Chest_(Small|Large)(_State_Definitions_.*)?$");

    /** Any drop list exists (a test without the game's assets). */
    static final Predicate<String> ANY = id -> true;

    private ContainerLoot() {
    }

    /** True for the id of a chest block that opens on use. */
    static boolean isChest(String blockId) {
        return blockId != null && CHEST.matcher(blockId).matches();
    }

    /** True for a drop list a village may use. */
    static boolean allowed(String droplistId) {
        return LISTS.containsValue(droplistId);
    }

    /** The drop list of a zone (Zone1 to Zone3), null when the zone gets none (unknown, or a zone whose lists are richer than a village's). */
    static String droplist(String zone) {
        return zone == null ? null : LISTS.get(zone);
    }

    /**
     * The drop list of each chest cell of a building (paste frame) at a place: the list of the zone of the place when it exists in the game
     * (exists tells), for every chest of the template. Empty for an unknown zone or a list the game does not have.
     */
    static Map<Vector3i, String> cells(BuildingTemplate t, VillageSwaps.Place place, Predicate<String> exists) {
        Map<Vector3i, String> out = new LinkedHashMap<>();
        String list = place == null ? null : droplist(place.zone());
        if (list == null || t == null || !exists.test(list)) {
            return out;
        }
        for (BuildingTemplate.Art chest : t.chests()) {
            out.put(new Vector3i(chest.at()), list);
        }
        return out;
    }
}
