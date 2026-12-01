package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayList;
import java.util.List;

/**
 * The settlements of the registry (built or planned) as places of rumour, kept as an immutable copy that the registry replaces at each change:
 * the source of the rumours reads it from the world thread without taking the lock of the registry. Pure, holds no API type.
 */
final class RumourSpots {
    /** Reach of the area of a village around its site (site radius and the extra of the planned area). */
    static final int VILLAGE_REACH = VillageSites.VILLAGE_RADIUS + VillagePlanner.SITE_EXTRA;
    static final int HAMLET_REACH = VillageSites.HAMLET_RADIUS + VillagePlanner.SITE_EXTRA;

    /** One settlement: its identity, kind, anchor, optional name and the reach of its area. */
    record Spot(String world, String id, String kind, int x, int y, int z, String name, int reach) {
    }

    private static volatile List<Spot> current = List.of();

    private RumourSpots() {
    }

    static List<Spot> current() {
        return current;
    }

    /** Replaces the copy with the settlements of the entries that stand built. Called with the registry lock held. */
    static void refresh(List<GeneratedVillages.Entry> entries) {
        try {
            current = of(entries);
        } catch (RuntimeException e) {
            current = List.of();
        }
    }

    /** Ground level given to a planned settlement whose layout holds no height yet: only the map marker reads it. */
    static final int DEFAULT_Y = 64;

    /**
     * The settlements of the entries that a client can tell about: a village, a hamlet, a trapper cabin or a witch house, built (with at
     * least one building) or planned. An entry that is abandoned or removed is no spot. The anchor is the centre of the active site. The
     * height is the ground of the first building, else the highest sample of the layout heights at the site, else {@link #DEFAULT_Y}
     * (the check of a rumour is horizontal). The name is the one of the entry (null before the village or hamlet is built, and always
     * for a cabin or a witch house). A planned cabin is a spot only when its layout or its forced kind tells whether it is a witch
     * house: an entry whose layout is not planned yet (after a restart) is left out until then. The id is the one of the entry, not
     * of its site, so an entry that moves to another site keeps it.
     */
    static List<Spot> of(List<GeneratedVillages.Entry> entries) {
        List<Spot> out = new ArrayList<>();
        for (GeneratedVillages.Entry e : entries) {
            boolean built = e.state == GeneratedVillages.State.BUILT;
            if (!built && e.state != GeneratedVillages.State.PLANNED || built && e.buildings.isEmpty() || e.sites.isEmpty()) {
                continue;
            }
            int[] site = e.sites.get(Math.max(0, Math.min(e.active, e.sites.size() - 1)));
            String kind;
            int reach;
            switch (e.kind) {
                case VILLAGE -> {
                    kind = "village";
                    reach = VILLAGE_REACH;
                }
                case HAMLET -> {
                    kind = "hamlet";
                    reach = HAMLET_REACH;
                }
                default -> {
                    Boolean witch = isWitch(e);
                    if (witch == null) {
                        continue;
                    }
                    kind = witch ? "witch" : "cabin";
                    reach = 0;
                }
            }
            int y;
            if (!e.buildings.isEmpty()) {
                y = e.buildings.get(0).y();
            } else {
                VillageBuilder.HeightGrid grid = e.heights;
                y = grid == null ? DEFAULT_Y : grid.hint(site[0], site[1]);
            }
            String name = e.kind == GeneratedVillages.Kind.CABIN ? null : e.name;
            out.add(new Spot(e.world, SettlementLocks.id(e), kind, site[0], y, site[1], name, reach));
        }
        return List.copyOf(out);
    }

    /**
     * Whether the dwelling of a cabin entry is a witch house: the type of its first building, else the forced kind, else the type of its
     * planned layout. Null when none of these is known.
     */
    private static Boolean isWitch(GeneratedVillages.Entry e) {
        if (!e.buildings.isEmpty()) {
            return CabinPlanner.WITCH_TYPE.equals(e.buildings.get(0).type());
        }
        if (e.witch) {
            return true;
        }
        VillagePlan plan = e.plan;
        if (plan == null || plan.buildings().isEmpty()) {
            return null;
        }
        return CabinPlanner.WITCH_TYPE.equals(plan.buildings().get(0).type());
    }

    /** The spot of that world and id, or null. */
    static Spot find(List<Spot> spots, String world, String id) {
        for (Spot s : spots) {
            if (s.id().equals(id) && s.world().equals(world)) {
                return s;
            }
        }
        return null;
    }

    /** True when the copy holds at least one spot of the world: an empty copy may be an unreadable registry, not a world without settlements. */
    static boolean hasWorld(List<Spot> spots, String world) {
        for (Spot s : spots) {
            if (s.world().equals(world)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The spots of the world within {@code maxDistance} blocks (horizontal) of the point, leaving out the settlement whose area contains
     * the point (the one of the tavern). Order of the registry.
     */
    static List<Spot> near(List<Spot> spots, String world, int x, int z, int maxDistance) {
        List<Spot> out = new ArrayList<>();
        for (Spot s : spots) {
            if (!s.world().equals(world)) {
                continue;
            }
            double d = Math.hypot((double) s.x() - x, (double) s.z() - z);
            if (d > maxDistance || d <= s.reach()) {
                continue;
            }
            out.add(s);
        }
        return out;
    }

    /**
     * The settlements of the world the player at (x, z) is at: within {@code radius} blocks of the anchor, or inside the area of the
     * settlement (its reach), which {@link #near} leaves out. Order of the registry.
     */
    static List<Spot> around(List<Spot> spots, String world, int x, int z, int radius) {
        List<Spot> out = new ArrayList<>();
        for (Spot s : spots) {
            if (s.world().equals(world) && Math.hypot((double) s.x() - x, (double) s.z() - z) <= Math.max(radius, s.reach())) {
                out.add(s);
            }
        }
        return out;
    }
}
