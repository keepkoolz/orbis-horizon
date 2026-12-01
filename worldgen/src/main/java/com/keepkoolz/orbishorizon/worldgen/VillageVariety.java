package com.keepkoolz.orbishorizon.worldgen;

import com.keepkoolz.orbishorizon.api.BuildingVariation;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Predicate;

/**
 * What makes two buildings of the same prefab differ: the material swaps of the catalog, the paintings and the exterior decor that
 * is kept. Every draw is a pure function of the village seed, the building index and a redraw counter, so a restart gives the same
 * building. Two buildings of one prefab that stand close to each other never share the same effective draw.
 */
final class VillageVariety {
    /** Probability that a group of exterior decor is kept. */
    static final double EXTERIOR_KEEP = 0.5;
    /** Two buildings of one prefab whose centres are this near (in blocks) must differ. */
    static final double TWIN_RANGE = 20;
    /** Most redraws of a building that looks like a close twin. */
    static final int MAX_REDRAWS = 32;
    /** Type of the building that is never varied: its blocks are registered as a station. */
    private static final String STATION = "station";

    private VillageVariety() {
    }

    /**
     * What one building drew. keep holds one flag per exterior decor group of its template, true for a pinned group and false for a cleared one (next to the door).
     */
    record Draw(VillageSwaps.Choice choice, boolean[] keep) {
        static final Draw NONE = new Draw(VillageSwaps.Choice.NONE, new boolean[0]);

        @Override
        public boolean equals(Object o) {
            return o instanceof Draw d && d.choice.equals(choice) && java.util.Arrays.equals(d.keep, keep);
        }

        @Override
        public int hashCode() {
            return choice.hashCode() * 31 + java.util.Arrays.hashCode(keep);
        }
    }

    /** Mixes four numbers into one well spread seed. */
    static long mix(long a, long b, long c, long d) {
        long h = a * 0x9E3779B97F4A7C15L;
        h = Long.rotateLeft(h ^ b * 0xC2B2AE3D27D4EB4FL, 29) * 0x165667B19E3779F9L;
        h = Long.rotateLeft(h ^ c * 0x85EBCA77C2B2AE63L, 31) * 0x27D4EB2F165667C5L;
        h = Long.rotateLeft(h ^ d * 0x9FB21C651E98DF25L, 27) * 0x9E3779B97F4A7C15L;
        h ^= h >>> 32;
        return h;
    }

    /** The draw of a building for a redraw counter. */
    static Draw draw(long seed, int building, int attempt, BuildingTemplate t, VillageSwaps swaps) {
        SplittableRandom r = new SplittableRandom(mix(seed, building, attempt, 0x5A17));
        int roof = r.nextInt(1 << 20);
        int beam = r.nextInt(1 << 20);
        int textile = r.nextInt(1 << 20);
        int awning = r.nextInt(1 << 20);
        long art = r.nextLong();
        int crop = r.nextInt(1 << 20);
        boolean[] keep = new boolean[t.decor().size()];
        for (int g = 0; g < keep.length; g++) {
            VillageDecor.Group group = t.decor().get(g);
            keep[g] = !group.cleared() && (group.pinned() || VillageDecor.keeps(seed, building, g, attempt, EXTERIOR_KEEP));
        }
        return new Draw(new VillageSwaps.Choice(roof, beam, textile, awning, art, crop), keep);
    }

    /**
     * What a draw changes in the building that can be seen from the street, as a text: the roof, the beams and the awning among the options
     * allowed in the biome that apply to the template, and the exterior decor groups that stay. Empty when the template has none of these.
     */
    static String visible(Draw d, BuildingTemplate t, VillageSwaps swaps, String biome) {
        StringBuilder b = new StringBuilder();
        List<String> roofs = swaps.roofOptions(t, biome);
        if (!roofs.isEmpty()) {
            b.append("r").append(Math.floorMod(d.choice().roof(), roofs.size()));
        }
        List<String> beams = swaps.beamOptions(t, biome);
        if (!beams.isEmpty()) {
            b.append("b").append(Math.floorMod(d.choice().beam(), beams.size()));
        }
        if (swaps.awningApplies(t)) {
            b.append("a").append(Math.floorMod(d.choice().awning(), swaps.awnings().size()));
        }
        for (boolean k : d.keep()) {
            b.append(k ? '1' : '0');
        }
        Map<Vector3i, String> cargo = cargo(d, t, swaps);
        if (!cargo.isEmpty()) {
            b.append("c").append(cargo.hashCode());
        }
        return b.toString();
    }

    /**
     * The blocks a building carries on its cargo cells (a wagon bed) for its draw: none when its prefab has no cargo entry or when the decor
     * that holds the cargo (the cell under a bed cell) is dropped with its group. The cells left empty are in {@link #dropped}.
     */
    static Map<Vector3i, String> cargo(Draw d, BuildingTemplate t, VillageSwaps swaps) {
        VillageSwaps.Cargo entry = t == null ? null : swaps.cargoOf(t);
        if (entry == null) {
            return Map.of();
        }
        Set<Vector3i> dropped = dropped(d, t);
        for (Vector3i c : entry.cells()) {
            if (dropped.contains(new Vector3i(c).add(0, -1, 0))) {
                return Map.of();
            }
        }
        return entry.load(d.choice().art()).placed();
    }

    /** What a draw changes that is mostly seen inside: the curtains and rugs and the paintings. */
    static String inside(Draw d, BuildingTemplate t, VillageSwaps swaps, String biome) {
        return inside(d, t, swaps, biome, VillageSwaps.Place.NONE);
    }

    static String inside(Draw d, BuildingTemplate t, VillageSwaps swaps, String biome, VillageSwaps.Place place) {
        StringBuilder b = new StringBuilder();
        List<VillageSwaps.Accord> accords = swaps.accordOptions(t, biome);
        if (!accords.isEmpty()) {
            b.append("t").append(Math.floorMod(d.choice().textile(), accords.size()));
        }
        Map<Vector3i, String> art = swaps.artFor(d.choice(), t, place);
        if (!art.isEmpty()) {
            b.append("p").append(art.hashCode());
        }
        return b.toString();
    }

    /** Everything a draw changes: the visible effect, then the inside. Two draws with the same text give the same building. */
    static String effect(Draw d, BuildingTemplate t, VillageSwaps swaps, String biome) {
        return visible(d, t, swaps, biome) + "|" + inside(d, t, swaps, biome);
    }

    static String effect(Draw d, BuildingTemplate t, VillageSwaps swaps) {
        return effect(d, t, swaps, "");
    }

    /**
     * What two close buildings of one prefab must not share: the visible effect when the template has one (curtains and paintings never
     * count then), else the whole effect. Empty when nothing varies.
     */
    static String twinKey(Draw d, BuildingTemplate t, VillageSwaps swaps, String biome) {
        return twinKey(d, t, swaps, biome, VillageSwaps.Place.NONE);
    }

    static String twinKey(Draw d, BuildingTemplate t, VillageSwaps swaps, String biome, VillageSwaps.Place place) {
        String v = visible(d, t, swaps, biome);
        if (!v.isEmpty()) {
            return "V" + v;
        }
        String in = inside(d, t, swaps, biome, place);
        return in.isEmpty() ? "" : "I" + in;
    }

    private static double centre(int min, int max) {
        return (min + max) / 2.0;
    }

    /**
     * The draws of every building of a plan, in the order of the plan. A station is never varied. A building whose effect equals that of
     * an earlier building of the same prefab within TWIN_RANGE is drawn again, up to MAX_REDRAWS times (the last draw is kept then).
     */
    static List<Draw> draws(VillagePlan plan, long seed, VillageSwaps swaps, Map<String, BuildingTemplate> templates) {
        return draws(plan, seed, swaps, templates, "");
    }

    static List<Draw> draws(VillagePlan plan, long seed, VillageSwaps swaps, Map<String, BuildingTemplate> templates, String biome) {
        return draws(plan, seed, swaps, templates, biome, VillageSwaps.Place.NONE);
    }

    static List<Draw> draws(VillagePlan plan, long seed, VillageSwaps swaps, Map<String, BuildingTemplate> templates, String biome, VillageSwaps.Place place) {
        List<Draw> out = new ArrayList<>();
        List<String> effects = new ArrayList<>();
        List<VillagePlan.Placed> buildings = plan.buildings();
        for (int i = 0; i < buildings.size(); i++) {
            VillagePlan.Placed b = buildings.get(i);
            BuildingTemplate t = templates.get(b.prefab());
            if (t == null || STATION.equals(b.type())) {
                out.add(Draw.NONE);
                effects.add(null);
                continue;
            }
            Set<String> near = new HashSet<>();
            for (int j = 0; j < i; j++) {
                VillagePlan.Placed o = buildings.get(j);
                if (effects.get(j) != null && o.prefab().equals(b.prefab())) {
                    double dx = centre(b.minX(), b.maxX()) - centre(o.minX(), o.maxX());
                    double dz = centre(b.minZ(), b.maxZ()) - centre(o.minZ(), o.maxZ());
                    if (Math.sqrt(dx * dx + dz * dz) <= TWIN_RANGE) {
                        near.add(effects.get(j));
                    }
                }
            }
            Draw d = draw(seed, i, 0, t, swaps);
            String e = twinKey(d, t, swaps, biome, place);
            for (int attempt = 1; attempt <= MAX_REDRAWS && !e.isEmpty() && near.contains(e); attempt++) {
                d = draw(seed, i, attempt, t, swaps);
                e = twinKey(d, t, swaps, biome, place);
            }
            out.add(d);
            effects.add(e);
        }
        return out;
    }

    /** The cells of the decor groups that a draw drops. */
    static Set<Vector3i> dropped(Draw d, BuildingTemplate t) {
        Set<Vector3i> out = new HashSet<>();
        for (int g = 0; g < t.decor().size() && g < d.keep().length; g++) {
            if (!d.keep()[g]) {
                out.addAll(t.decor().get(g).cells());
            }
        }
        return out;
    }

    /** What a building is pasted with. exists tells whether a block id exists in the game. */
    static BuildingVariation variation(Draw d, BuildingTemplate t, VillageSwaps swaps, Predicate<String> exists) {
        return variation(d, t, swaps, exists, "");
    }

    static BuildingVariation variation(Draw d, BuildingTemplate t, VillageSwaps swaps, Predicate<String> exists, String biome) {
        return variation(d, t, swaps, exists, biome, VillageSwaps.Place.NONE);
    }

    static BuildingVariation variation(Draw d, BuildingTemplate t, VillageSwaps swaps, Predicate<String> exists, String biome, VillageSwaps.Place place) {
        return variation(d, t, swaps, exists, biome, place, ContainerLoot.ANY);
    }

    /** Same, and the chests of the building get the drop list of the zone of the place when droplistExists says the game has it. */
    static BuildingVariation variation(Draw d, BuildingTemplate t, VillageSwaps swaps, Predicate<String> exists, String biome, VillageSwaps.Place place,
                                       Predicate<String> droplistExists) {
        if (d == Draw.NONE || t == null) {
            return BuildingVariation.NONE;
        }
        boolean any = swaps.roofApplies(t) || swaps.beamApplies(t) || swaps.textileApplies(t) || swaps.awningApplies(t) || swaps.cropApplies(t);
        Map<Vector3i, String> cells = new LinkedHashMap<>(swaps.artFor(d.choice(), t, place));
        Set<Vector3i> dropped = dropped(d, t);
        Map<Vector3i, String> cargo = cargo(d, t, swaps);
        if (!cargo.isEmpty()) {
            cells.putAll(cargo);
            // the cells of the load that stay empty lose the block the prefab has there
            dropped = new HashSet<>(dropped);
            dropped.addAll(swaps.cargoOf(t).load(d.choice().art()).empty());
        }
        return new BuildingVariation(any ? swaps.renamer(d.choice(), t, exists, biome) : null, cells, dropped, ContainerLoot.cells(t, place, droplistExists),
                any ? swaps.keptInside(d.choice(), t, exists, biome) : Set.of());
    }
}
