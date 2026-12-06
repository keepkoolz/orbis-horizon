package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.keepkoolz.orbishorizon.api.ResidentSpec;
import org.joml.Vector3f;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * The residents of the buildings of a generated settlement, as the extension declares them to Orbis Horizon: one barkeeper, waiters,
 * patrons and a pilot for a tavern or an inn, a shopkeeper and a baker for a bakery, a trapper walking round his cabin, a farmer walking round his farm with its animals, a witch walking round the cauldron inside her house. The cells come from the role markers and the seats
 * of the prefab, turned and moved like the pasted building. Planning is pure.
 */
final class SettlementResidents {
    private static final com.hypixel.hytale.logger.HytaleLogger LOGGER = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
    private static final String BARKEEPER = "Village_Barkeeper";
    private static final String WAITER = "Village_Waiter";
    private static final String PILOT = "Village_Pilot";
    private static final String SHOPKEEPER = "Village_Shopkeeper";
    private static final String BAKER = "Village_Baker";
    private static final String TRAPPER = "Village_Trapper";
    private static final String FARMER = "Village_Farmer";
    private static final String WITCH = "Village_Witch";
    private static final String GUEST = "Village_Guest";
    private static final String PATRON = "Village_Patron";
    private static final String OWNER = "Village_Owner";
    /** Mixed into the seed of the settlement so that the day seats of the villagers do not repeat another draw. */
    private static final long OWNER_SALT = 0x2545F4914F6CDD1DL;
    private static final String PEDDLER = "Village_Peddler";
    /** Mixed into the resident seed of a tavern or an inn to draw the table of its peddler. */
    private static final long PEDDLER_SALT = 0x7F4A7C15D1B54A32L;
    private static final String PEDDLER_SHOP = "peddler";
    private static final String TAVERN_SHOP = "tavern";
    private static final String BAKERY_SHOP = "bakery";
    private static final String TRAPPER_SHOP = "trapper";
    private static final String FARMER_SHOP = "farmer";
    private static final String FARMER_WARM_SHOP = "farmer_warm";
    private static final String FARMER_COLD_SHOP = "farmer_cold";
    private static final String WITCH_SHOP = "witch";

    private SettlementResidents() {
    }

    /**
     * The shop of the farmer of a settlement standing in a biome, from the climates of the catalog (swaps.climates, biome names without
     * prefix): "farmer_warm" in an arid biome, "farmer_cold" in a cold one, "farmer" (the temperate crops) in a temperate biome, in a biome
     * of no climate, when the biome is unknown and when there are no climates. Pure.
     */
    static String farmerShop(String biome, Map<String, Set<String>> climates) {
        if (biome == null || climates == null) {
            return FARMER_SHOP;
        }
        if (climates.getOrDefault("arid", Set.of()).contains(biome)) {
            return FARMER_WARM_SHOP;
        }
        if (climates.getOrDefault("cold", Set.of()).contains(biome)) {
            return FARMER_COLD_SHOP;
        }
        return FARMER_SHOP;
    }

    /** The residents of every tavern, inn, bakery, cabin, farm and witch house of the entry; layouts gives the layout of a prefab. */
    static List<ResidentSpec> specs(GeneratedVillages.Entry e, Function<String, ResidentLayout> layouts) {
        return plan(e, layouts).specs();
    }

    /** Same, with the climates of the catalog that choose the farmer shop. */
    static List<ResidentSpec> specs(GeneratedVillages.Entry e, Function<String, ResidentLayout> layouts, Map<String, Set<String>> climates) {
        return plan(e, layouts, List.of(), climates).specs();
    }

    /** The residents of an entry and whether every building that draws residents was planned (none failed or lacks a layout). */
    record Plan(List<ResidentSpec> specs, boolean complete) {
    }

    static Plan plan(GeneratedVillages.Entry e, Function<String, ResidentLayout> layouts) {
        return plan(e, layouts, List.of());
    }

    /**
     * Same, with the priced houses of the entry (see SaleSigns.wanted): each one that is not for sale gets a villager owner. The seats the
     * owners take for the day are no longer places of the patrons of their building.
     */
    static Plan plan(GeneratedVillages.Entry e, Function<String, ResidentLayout> layouts, List<SaleSigns.Wanted> wanted) {
        return plan(e, layouts, wanted, Map.of());
    }

    /** Same, with the climates of the catalog (swaps.climates) that choose the farmer shop: none gives the temperate shop everywhere. */
    static Plan plan(GeneratedVillages.Entry e, Function<String, ResidentLayout> layouts, List<SaleSigns.Wanted> wanted, Map<String, Set<String>> climates) {
        List<ResidentSpec> out = new ArrayList<>();
        boolean complete = true;
        String village = SettlementLocks.id(e);
        List<ResidentSpec> owners = new ArrayList<>();
        Map<Integer, Set<Integer>> taken = new HashMap<>();
        try {
            owners(e, layouts, wanted, owners, taken, climates);
        } catch (RuntimeException | LinkageError ex) {
            // an older Orbis Horizon lacks the owner kind: the other residents are declared without the owners
            LOGGER.at(Level.WARNING).withCause(ex).log("Owners of %s not planned", village);
            if (ex instanceof RuntimeException) {
                WorldgenApi.telemetry().error("residents", ex, null, "owners");
            }
            owners.clear();
            taken.clear();
        }
        int i = 0;
        for (GeneratedVillages.Built b : e.buildings) {
            try {
                ResidentLayout layout = layouts.apply(b.prefab());
                if (layout == null && drawsResidents(b)) {
                    complete = false;
                }
                add(out, village, i, residentSeed(e, i), b, layout, taken.getOrDefault(i, Set.of()), farmerShop(e.biome, climates));
            } catch (RuntimeException ex) {
                LOGGER.at(Level.WARNING).withCause(ex).log("Residents of building %d of %s not planned", i, village);
                if (drawsResidents(b)) {
                    complete = false;
                }
            }
            i++;
        }
        out.addAll(owners);
        return new Plan(out, complete);
    }

    /**
     * The villager owners: one per house that is not for sale and has a bed. Points: the bed (with its gaze), the sign cell of the
     * house, and the seat for the day when the settlement has a tavern, an inn or a bakery with a seat left. The seats come from a
     * draw on the seed of the settlement, one per owner in the order of the houses, no two the same cell. taken receives, by building
     * index, the layout seats the owners took (every place of their cell), which the patrons of the building lose.
     */
    private static void owners(GeneratedVillages.Entry e, Function<String, ResidentLayout> layouts, List<SaleSigns.Wanted> wanted,
                               List<ResidentSpec> out, Map<Integer, Set<Integer>> taken,
                               Map<String, Set<String>> climates) {
        List<SaleSigns.Wanted> houses = new ArrayList<>();
        List<ResidentLayout.Bed> beds = new ArrayList<>();
        for (SaleSigns.Wanted w : wanted) {
            if (w.forSale() || w.index() >= e.buildings.size()) {
                continue;
            }
            ResidentLayout layout = layouts.apply(e.buildings.get(w.index()).prefab());
            if (layout != null && !layout.beds().isEmpty()) {
                houses.add(w);
                beds.add(layout.beds().get(0));
            }
        }
        if (houses.isEmpty()) {
            return;
        }
        // the places of the day: one entry per cell (building index, cell), in reading order, bar stools left out
        List<int[]> places = new ArrayList<>();
        int i = 0;
        for (GeneratedVillages.Built b : e.buildings) {
            if ("tavern".equals(b.type()) || "inn".equals(b.type()) || "bakery".equals(b.type())) {
                ResidentLayout layout = layouts.apply(b.prefab());
                if (layout != null) {
                    Set<Vector3i> seen = new HashSet<>();
                    if ("tavern".equals(b.type()) || "inn".equals(b.type())) {
                        ResidentLayout.Seat peddler = peddlerSeat(layout, residentSeed(e, i));
                        if (peddler != null) {
                            seen.add(peddler.cell());
                        }
                    }
                    for (int k = 0; k < layout.seats().size(); k++) {
                        ResidentLayout.Seat seat = layout.seats().get(k);
                        if (!seat.bar() && seen.add(seat.cell())) {
                            places.add(new int[] {i, k});
                        }
                    }
                }
            }
            i++;
        }
        String village = SettlementLocks.id(e);
        long state = withSite(e, mix(mix(e.seed) ^ OWNER_SALT ^ ((long) e.cellX * 0x9E3779B97F4A7C15L) ^ ((long) e.cellZ * 0xD1B54A32D192ED03L)));
        for (int n = 0; n < houses.size(); n++) {
            SaleSigns.Wanted w = houses.get(n);
            GeneratedVillages.Built b = e.buildings.get(w.index());
            ResidentLayout.Bed bed = beds.get(n);
            Vector3i at = world(b.rotation(), new Vector3i(b.x(), b.y(), b.z()), bed.cell());
            List<ResidentSpec.Point> points = new ArrayList<>();
            points.add(new ResidentSpec.Point(at.x, at.y, at.z, yawDegrees(b.rotation(), bed.rotation())));
            points.add(new ResidentSpec.Point(w.cell().x, w.cell().y, w.cell().z, 0f));
            if (!places.isEmpty()) {
                state = mix(state + 0x9E3779B97F4A7C15L);
                int[] pick = places.remove((int) Long.remainderUnsigned(state, places.size()));
                GeneratedVillages.Built place = e.buildings.get(pick[0]);
                ResidentLayout placeLayout = layouts.apply(place.prefab());
                Vector3i cell = placeLayout.seats().get(pick[1]).cell();
                Vector3i seat = world(place.rotation(), new Vector3i(place.x(), place.y(), place.z()), cell);
                points.add(new ResidentSpec.Point(seat.x, seat.y, seat.z, 0f));
                Set<Integer> gone = taken.computeIfAbsent(pick[0], k -> new HashSet<>());
                for (int k = 0; k < placeLayout.seats().size(); k++) {
                    if (placeLayout.seats().get(k).cell().equals(cell)) {
                        gone.add(k);
                    }
                }
            }
            out.add(owner(placeId(village, w.index(), OWNER), points, residentSeed(e, w.index()), VillagerOrderLists.current(VillagerOrderLists.climateOf(e.biome, climates))));
        }
    }

    /** An owner spec with its orders. An Orbis Horizon without the orders lacks the seven-argument constructor: the owner then has none. */
    private static ResidentSpec owner(String placeId, List<ResidentSpec.Point> points, long seed, List<VillagerOrderLists.Entry> orders) {
        try {
            List<ResidentSpec.Order> list = new ArrayList<>();
            for (VillagerOrderLists.Entry o : orders) {
                list.add(new ResidentSpec.Order(o.item(), o.quantity()));
            }
            return new ResidentSpec(placeId, OWNER, ResidentSpec.Kind.OWNER, points, null, seed, list);
        } catch (RuntimeException | LinkageError ex) {
            return new ResidentSpec(placeId, OWNER, ResidentSpec.Kind.OWNER, points, null, seed);
        }
    }

    private static boolean drawsResidents(GeneratedVillages.Built b) {
        return "tavern".equals(b.type()) || "inn".equals(b.type()) || "bakery".equals(b.type()) || "cabin".equals(b.type())
                || "farm".equals(b.type()) || "witch".equals(b.type());
    }

    /**
     * The draw of building i of an entry: a SplitMix64 mix of the seed of the entry, its cell, its kind and the index, so that two
     * settlements of the same world seed but another cell do not share their draws.
     */
    static long buildingSeed(GeneratedVillages.Entry e, int i) {
        long h = mix(e.seed);
        h = mix(h ^ ((long) e.cellX * 0x9E3779B97F4A7C15L));
        h = mix(h ^ ((long) e.cellZ * 0xD1B54A32D192ED03L));
        h = mix(h ^ ((long) e.kind.ordinal() * 0x8CB92BA72F3D8DD7L));
        return mix(h ^ ((long) i * 0xAEF17502108EF2D9L));
    }

    /**
     * The draw of the residents of building i: the building seed, mixed with the centre of a forced entry. Forced entries share the
     * cell, the world seed and the kind of the settlement of their cell, so without their centre two of them would draw the same
     * residents. The houses for sale keep the building seed, so the signs of a built settlement never move.
     */
    static long residentSeed(GeneratedVillages.Entry e, int i) {
        return withSite(e, buildingSeed(e, i));
    }

    /** A seed mixed with the centre of a forced entry, unchanged for any other entry. */
    private static long withSite(GeneratedVillages.Entry e, long seed) {
        if (!e.forced || e.sites.isEmpty()) {
            return seed;
        }
        int[] site = e.sites.get(0);
        long h = mix(seed ^ ((long) site[0] * 0xC2B2AE3D27D4EB4FL));
        return mix(h ^ ((long) site[1] * 0x165667B19E3779F9L));
    }

    /** The finaliser of SplitMix64. */
    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static void add(List<ResidentSpec> out, String village, int i, long seed, GeneratedVillages.Built b, ResidentLayout layout,
                            Set<Integer> taken, String farmerShop) {
        boolean drinks = "tavern".equals(b.type()) || "inn".equals(b.type());
        boolean bakery = "bakery".equals(b.type());
        boolean cabin = "cabin".equals(b.type());
        boolean farm = "farm".equals(b.type());
        boolean witch = "witch".equals(b.type());
        if ((!drinks && !bakery && !cabin && !farm && !witch) || layout == null) {
            return;
        }
        Vector3i origin = new Vector3i(b.x(), b.y(), b.z());
        if (drinks) {
            barkeeper(out, village, i, seed, b, origin, layout);
            walker(out, village, i, seed, b, origin, layout, WAITER, null);
            ResidentLayout.Seat pilotSeat = pilotSeat(out, village, i, b, origin, layout);
            if (pilotSeat != null) {
                Vector3i at = world(b.rotation(), origin, pilotSeat.cell());
                out.add(new ResidentSpec(placeId(village, i, PILOT), PILOT, ResidentSpec.Kind.PILOT,
                        List.of(new ResidentSpec.Point(at.x, at.y, at.z, pilotYaw(out, village, i, at))), null, seed));
            } else {
                standing(out, village, i, seed, b, origin, layout, PILOT, ResidentSpec.Kind.PILOT, null);
            }
            patrons(out, village, i, seed, b, origin, layout, true, pilotSeat, Set.of());
            Set<Integer> excluded = taken;
            // A main mod without Kind.PEDDLER throws a LinkageError here: only the peddler is lost, and the patrons keep every seat.
            // The owners still skip the cell of the peddler (peddlerSeat touches no API type), which is harmless.
            try {
                ResidentLayout.Seat peddlerSeat = peddlerSeat(layout, seed);
                if (peddlerSeat != null) {
                    Vector3i at = world(b.rotation(), origin, peddlerSeat.cell());
                    ResidentSpec peddler = new ResidentSpec(placeId(village, i, PEDDLER), PEDDLER, ResidentSpec.Kind.PEDDLER,
                            List.of(new ResidentSpec.Point(at.x, at.y, at.z, 0f)), PEDDLER_SHOP, seed);
                    Set<Integer> withPeddler = new HashSet<>(taken);
                    for (int k = 0; k < layout.seats().size(); k++) {
                        if (layout.seats().get(k).cell().equals(peddlerSeat.cell())) {
                            withPeddler.add(k);
                        }
                    }
                    out.add(peddler);
                    excluded = withPeddler;
                }
            } catch (LinkageError e) {
                LOGGER.at(Level.WARNING).withCause(e).log("Peddler of %s not declared, the main mod does not know it", village);
            }
            patrons(out, village, i, seed, b, origin, layout, false, null, excluded);
            if ("inn".equals(b.type())) {
                guests(out, village, i, seed, b, origin, layout);
            }
        } else if (cabin) {
            walker(out, village, i, seed, b, origin, layout, TRAPPER, TRAPPER_SHOP);
        } else if (farm) {
            walker(out, village, i, seed, b, origin, layout, FARMER, farmerShop);
            animals(out, village, i, seed, b, origin, layout);
        } else if (witch) {
            walker(out, village, i, seed, b, origin, layout, WITCH, WITCH_SHOP);
        } else {
            standing(out, village, i, seed, b, origin, layout, SHOPKEEPER, ResidentSpec.Kind.STANDING, BAKERY_SHOP);
            standing(out, village, i, seed, b, origin, layout, BAKER, ResidentSpec.Kind.STANDING, null);
        }
    }

    private static String placeId(String village, int i, String role) {
        String r = role.startsWith("Village_") ? role.substring("Village_".length()) : role;
        return village + ":" + i + ":" + r.toLowerCase(Locale.ROOT);
    }

    /**
     * The barkeeper: every barkeeper marker. The first point is its place, the marker nearest to the centre of the barkeeper markers
     * (the middle of the counter, the first in reading order on a tie), the others follow in reading order.
     */
    private static void barkeeper(List<ResidentSpec> out, String village, int i, long seed, GeneratedVillages.Built b, Vector3i origin,
                                  ResidentLayout layout) {
        List<ResidentLayout.Marker> marks = new ArrayList<>();
        for (ResidentLayout.Marker m : layout.markers()) {
            if (BARKEEPER.equals(m.role())) {
                marks.add(m);
            }
        }
        if (marks.isEmpty()) {
            return;
        }
        int best = middleIndex(marks);
        List<ResidentSpec.Point> points = new ArrayList<>();
        points.add(point(b.rotation(), origin, marks.get(best)));
        for (int k = 0; k < marks.size(); k++) {
            if (k != best) {
                points.add(point(b.rotation(), origin, marks.get(k)));
            }
        }
        out.add(new ResidentSpec(placeId(village, i, BARKEEPER), BARKEEPER, ResidentSpec.Kind.STANDING, points, TAVERN_SHOP, seed));
    }

    /** The index of the marker nearest to the centre of the markers, the first in list order on a tie. */
    private static int middleIndex(List<ResidentLayout.Marker> marks) {
        double cx = 0;
        double cy = 0;
        double cz = 0;
        for (ResidentLayout.Marker m : marks) {
            cx += m.cell().x;
            cy += m.cell().y;
            cz += m.cell().z;
        }
        cx /= marks.size();
        cy /= marks.size();
        cz /= marks.size();
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int k = 0; k < marks.size(); k++) {
            Vector3i c = marks.get(k).cell();
            double d = (c.x - cx) * (c.x - cx) + (c.y - cy) * (c.y - cy) + (c.z - cz) * (c.z - cz);
            if (d < bestDistance) {
                bestDistance = d;
                best = k;
            }
        }
        return best;
    }

    /** The middle barkeeper marker of a layout (the place of the barkeeper), or null without a barkeeper marker. */
    static ResidentLayout.Marker barkeeperMiddle(ResidentLayout layout) {
        List<ResidentLayout.Marker> marks = new ArrayList<>();
        for (ResidentLayout.Marker m : layout.markers()) {
            if (BARKEEPER.equals(m.role())) {
                marks.add(m);
            }
        }
        return marks.isEmpty() ? null : marks.get(middleIndex(marks));
    }

    /**
     * The table seat of the peddler: one seat per cell outside the bar on the floor of the barkeeper, in reading order (y, z, x),
     * drawn by the seed. Null without a barkeeper marker or a candidate. Pure, so the owners and the declaration agree.
     */
    static ResidentLayout.Seat peddlerSeat(ResidentLayout layout, long seed) {
        ResidentLayout.Marker middle = barkeeperMiddle(layout);
        if (middle == null) {
            return null;
        }
        List<ResidentLayout.Seat> candidates = new ArrayList<>();
        Set<Vector3i> seen = new HashSet<>();
        for (ResidentLayout.Seat s : layout.seats()) {
            if (!s.bar() && s.cell().y == middle.cell().y && seen.add(s.cell())) {
                candidates.add(s);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        candidates.sort((a, c) -> readsBefore(a.cell(), c.cell()) ? -1 : readsBefore(c.cell(), a.cell()) ? 1 : 0);
        return candidates.get((int) Long.remainderUnsigned(mix(seed ^ PEDDLER_SALT), candidates.size()));
    }

    /** The guests of the rooms of an inn: one point per guest marker, with the gaze of the marker. */
    private static void guests(List<ResidentSpec> out, String village, int i, long seed, GeneratedVillages.Built b, Vector3i origin,
                               ResidentLayout layout) {
        List<ResidentSpec.Point> places = new ArrayList<>();
        for (ResidentLayout.Marker m : layout.markers()) {
            if (GUEST.equals(m.role())) {
                places.add(point(b.rotation(), origin, m));
            }
        }
        if (!places.isEmpty()) {
            out.add(new ResidentSpec(placeId(village, i, GUEST), PATRON, ResidentSpec.Kind.GUESTS, places, null, seed));
        }
    }

    /** One resident of a role at its first marker. */
    private static void standing(List<ResidentSpec> out, String village, int i, long seed, GeneratedVillages.Built b, Vector3i origin,
                                 ResidentLayout layout, String role, ResidentSpec.Kind kind, String shop) {
        for (ResidentLayout.Marker m : layout.markers()) {
            if (role.equals(m.role())) {
                out.add(new ResidentSpec(placeId(village, i, role), role, kind, List.of(point(b.rotation(), origin, m)), shop, seed));
                return;
            }
        }
    }

    /**
     * The animals of a farm: one spec per animal of the prefab. Its cell is the cell of its position in the frame of the prefab, turned
     * and moved like a marker (the main mod spawns it at the centre of that cell), with its turned gaze.
     */
    private static void animals(List<ResidentSpec> out, String village, int i, long seed, GeneratedVillages.Built b, Vector3i origin,
                                ResidentLayout layout) {
        int n = 0;
        for (ResidentLayout.Animal a : layout.animals()) {
            Vector3i at = world(b.rotation(), origin, animalCell(a));
            float yaw = entityYawDegrees(b.rotation(), a.yawRadians());
            out.add(new ResidentSpec(placeId(village, i, "animal") + ":" + n, a.role(), ResidentSpec.Kind.ANIMAL,
                    List.of(new ResidentSpec.Point(at.x, at.y, at.z, yaw)), null, seed));
            n++;
        }
    }

    /** A walker (the waiter, the trapper, the farmer, the witch), whose round is every marker of its role in the order of the prefab (at least two). */
    private static void walker(List<ResidentSpec> out, String village, int i, long seed, GeneratedVillages.Built b, Vector3i origin,
                               ResidentLayout layout, String role, String shop) {
        List<ResidentSpec.Point> round = new ArrayList<>();
        for (ResidentLayout.Marker m : layout.markers()) {
            if (role.equals(m.role())) {
                round.add(point(b.rotation(), origin, m));
            }
        }
        if (round.size() >= 2) {
            out.add(new ResidentSpec(placeId(village, i, role), role, ResidentSpec.Kind.WALKER, round, shop, seed));
        }
    }

    /**
     * One spec for the seat places of the bar (stools, id ending in patron_bar) or for the other seats of the building (id ending in
     * patron): the main mod reads the gaze from the seat block. No spec when the group has no seat.
     */
    private static void patrons(List<ResidentSpec> out, String village, int i, long seed, GeneratedVillages.Built b, Vector3i origin,
                                ResidentLayout layout, boolean bar, ResidentLayout.Seat taken, Set<Integer> excluded) {
        List<ResidentSpec.Point> places = new ArrayList<>();
        boolean skipped = taken == null;
        ResidentSpec.Point home = barkeeperHome(out, village, i);
        for (int k = 0; k < layout.seats().size(); k++) {
            ResidentLayout.Seat s = layout.seats().get(k);
            if (atBar(s, b, origin, home) != bar || excluded.contains(k)) {
                continue;
            }
            if (!skipped && s == taken) {
                skipped = true;
                continue;
            }
            Vector3i at = world(b.rotation(), origin, s.cell());
            places.add(new ResidentSpec.Point(at.x, at.y, at.z, 0f));
        }
        if (!places.isEmpty()) {
            out.add(new ResidentSpec(placeId(village, i, PATRON) + (bar ? "_bar" : ""), PATRON, ResidentSpec.Kind.PATRONS, places, null, seed));
        }
    }

    /**
     * True for a bar stool on the floor of the barkeeper home: a stool of an upper floor is a seat like the others, its patron keeps
     * the gaze of the stool. Without a barkeeper every stool is at the bar.
     */
    private static boolean atBar(ResidentLayout.Seat s, GeneratedVillages.Built b, Vector3i origin, ResidentSpec.Point home) {
        return s.bar() && (home == null || world(b.rotation(), origin, s.cell()).y == home.y());
    }

    /** The home of the barkeeper (first point of its spec) of a building, or null when it has none. */
    private static ResidentSpec.Point barkeeperHome(List<ResidentSpec> out, String village, int i) {
        String id = placeId(village, i, BARKEEPER);
        for (ResidentSpec s : out) {
            if (s.placeId().equals(id) && !s.points().isEmpty()) {
                return s.points().get(0);
            }
        }
        return null;
    }

    /**
     * The bar seat of the pilot: with at least two bar seats on the floor of the barkeeper home and a pilot marker, the bar seat of that
     * floor farthest from the barkeeper home (horizontal distance, the first in reading order y, z, x on a tie). Stools of the upper
     * floors are not at the bar (see {@link #atBar}). Null otherwise: the pilot then stands at its marker.
     */
    private static ResidentLayout.Seat pilotSeat(List<ResidentSpec> out, String village, int i, GeneratedVillages.Built b, Vector3i origin,
                                                 ResidentLayout layout) {
        boolean marker = false;
        for (ResidentLayout.Marker m : layout.markers()) {
            marker |= PILOT.equals(m.role());
        }
        ResidentSpec.Point home = barkeeperHome(out, village, i);
        if (!marker || home == null) {
            return null;
        }
        List<ResidentLayout.Seat> bar = new ArrayList<>();
        for (ResidentLayout.Seat s : layout.seats()) {
            if (atBar(s, b, origin, home)) {
                bar.add(s);
            }
        }
        if (bar.size() < 2) {
            return null;
        }
        ResidentLayout.Seat best = null;
        long bestD = -1;
        for (ResidentLayout.Seat s : bar) {
            Vector3i at = world(b.rotation(), origin, s.cell());
            long dx = at.x - home.x();
            long dz = at.z - home.z();
            long d = dx * dx + dz * dz;
            if (d > bestD || (d == bestD && readsBefore(s.cell(), best.cell()))) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    private static boolean readsBefore(Vector3i a, Vector3i c) {
        if (a.y != c.y) {
            return a.y < c.y;
        }
        if (a.z != c.z) {
            return a.z < c.z;
        }
        return a.x < c.x;
    }

    /** The yaw in degrees that faces the barkeeper home from a cell (forward = (-sin yaw, -cos yaw)), 0 without a barkeeper. */
    private static float pilotYaw(List<ResidentSpec> out, String village, int i, Vector3i at) {
        ResidentSpec.Point home = barkeeperHome(out, village, i);
        if (home == null) {
            return 0f;
        }
        double dx = home.x() - at.x;
        double dz = home.z() - at.z;
        if (dx == 0 && dz == 0) {
            return 0f;
        }
        return (float) Math.toDegrees(Math.atan2(-dx, -dz));
    }

    /** The cell of an animal in the frame of the prefab: the cell that holds its position. Pure. */
    static Vector3i animalCell(ResidentLayout.Animal a) {
        return new Vector3i((int) Math.floor(a.x()), (int) Math.floor(a.y()), (int) Math.floor(a.z()));
    }

    private static Vector3i world(Rotation rotation, Vector3i origin, Vector3i cell) {
        return rotation.rotateYaw(cell, new Vector3i()).add(origin);
    }

    private static ResidentSpec.Point point(Rotation rotation, Vector3i origin, ResidentLayout.Marker m) {
        Vector3i at = world(rotation, origin, m.cell());
        return new ResidentSpec.Point(at.x, at.y, at.z, yawDegrees(rotation, m.rotation()));
    }

    /**
     * The gaze in degrees of a marker turned by quarter turns in a building turned by rotation. A marker with no turn looks towards +z in
     * the frame of the prefab and each quarter turn adds 90 degrees (a left turn seen from above, as the yaw of an entity); the
     * direction is turned like a cell and read with the convention of the station master: forward = (-sin yaw, -cos yaw).
     */
    static float yawDegrees(Rotation rotation, int quarterTurns) {
        return entityYawDegrees(rotation, Math.toRadians(180.0 + 90.0 * quarterTurns));
    }

    /** The gaze in degrees of an entity of yaw own (radians, in the frame of the prefab) in a building turned by rotation. */
    static float entityYawDegrees(Rotation rotation, double own) {
        Vector3f forward = rotation.rotateYaw(new Vector3f((float) -Math.sin(own), 0f, (float) -Math.cos(own)), new Vector3f());
        return (float) Math.toDegrees(Math.atan2(-forward.x, -forward.z));
    }

    /** Declares the residents of a settlement to Orbis Horizon. Any thread, never throws. */
    static void declare(World world, GeneratedVillages.Entry e) {
        try {
            VillageAssets.Loaded assets = VillageAssets.current();
            if (!assets.usable()) {
                return;
            }
            Plan plan = plan(e, assets::layout, wantedOf(e, assets), assets.catalog().swaps().climates());
            WorldgenApi.declareResidents(world, SettlementLocks.id(e), plan.specs(), plan.complete());
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Residents of %s not declared", SettlementLocks.id(e));
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.residents");
        }
    }

    /** The priced houses of the entry, none when they cannot be drawn. */
    private static List<SaleSigns.Wanted> wantedOf(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        try {
            return SaleSigns.wanted(e, assets);
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Houses of %s not drawn", SettlementLocks.id(e));
            WorldgenApi.telemetry().error("residents", ex, null, "wanted");
            return List.of();
        }
    }

    /** The settlements whose residents live in the world: those whose buildings are locked (built, or removed with buildings standing). */
    static List<GeneratedVillages.Entry> declarable(List<GeneratedVillages.Entry> entries) {
        List<GeneratedVillages.Entry> out = new java.util.ArrayList<>();
        for (GeneratedVillages.Entry e : entries) {
            if (SettlementLocks.lockable(e)) {
                out.add(e);
            }
        }
        return out;
    }

    /** World start: declares the residents of every settlement whose buildings stand (as long as they are locked). Never throws. */
    static void declareBuilt(World world) {
        try {
            if (!GeneratedStations.get().sameWorld(world.getName(), world.getWorldConfig().getUuid())) {
                return;
            }
            for (GeneratedVillages.Entry e : declarable(GeneratedVillages.get().entries(world.getName()))) {
                declare(world, e);
            }
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Residents of %s not declared", world.getName());
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.residents");
        }
    }
}
