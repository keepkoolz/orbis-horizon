package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The rule that a village (not a hamlet) ends with at least one food shop: when the shops of the layout are all given up, a food shop
 * takes the slot of a house (see {@link VillagePlan.Spare}). Pure helpers of the layout and of the construction.
 */
final class VillageFood {
    /** Most spare places the construction tries before it gives up (each one costs the plan of a plot). */
    static final int MAX_TRIES = 6;

    private VillageFood() {
    }

    /** True when the building is one of the food types. */
    static boolean isFood(VillagePlan.Placed b, Set<String> foodTypes) {
        return foodTypes.contains(b.type());
    }

    /** The plan with the house of the spare replaced, in the same place of the list, by its food shop. Other buildings and roads are kept, the spares on that house are gone. */
    static VillagePlan with(VillagePlan plan, VillagePlan.Spare spare) {
        List<VillagePlan.Placed> out = new ArrayList<>(plan.buildings());
        int i = out.indexOf(spare.house());
        if (i < 0) {
            return plan;
        }
        out.set(i, spare.food());
        List<VillagePlan.Spare> left = plan.spares().stream().filter(x -> !x.house().equals(spare.house())).toList();
        return new VillagePlan(plan.village(), List.copyOf(out), plan.roads(), plan.minX(), plan.maxX(), plan.minZ(), plan.maxZ(), left);
    }

    /**
     * The places to try, in order, for a village that has no food shop left: the spares whose house is still in the layout, those on a
     * house that is kept first (workable, indexed like the buildings of the plan), then those on a house whose own plot was refused, at most
     * {@link #MAX_TRIES}. Nothing for a hamlet.
     */
    static List<VillagePlan.Spare> candidates(VillagePlan plan, boolean[] workable) {
        List<VillagePlan.Spare> kept = new ArrayList<>(), refused = new ArrayList<>();
        if (!plan.village()) {
            return kept;
        }
        for (VillagePlan.Spare s : plan.spares()) {
            int i = plan.buildings().indexOf(s.house());
            if (i >= 0) {
                (workable[i] ? kept : refused).add(s);
            }
        }
        kept.addAll(refused);
        return kept.size() > MAX_TRIES ? new ArrayList<>(kept.subList(0, MAX_TRIES)) : kept;
    }

    /**
     * The plan as the registry says it was decided: the spare whose house is recorded as dropped and whose food shop is recorded (with a
     * ground level, or as dropped) replaces its house. A plan with no such record is returned as it is.
     */
    static VillagePlan applied(VillagePlan plan, Collection<String> dropped, Map<String, Integer> grounds) {
        if (!plan.village() || plan.spares().isEmpty() || dropped.isEmpty()) {
            return plan;
        }
        for (VillagePlan.Spare s : plan.spares()) {
            String food = VillageBuilder.key(s.food());
            if (dropped.contains(VillageBuilder.key(s.house())) && (grounds.containsKey(food) || dropped.contains(food))) {
                return with(plan, s);
            }
        }
        return plan;
    }
}
