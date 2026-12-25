package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.BuildingVariation;
import com.keepkoolz.orbishorizon.api.TerrainProbe;
import org.bson.BsonDocument;
import org.joml.Vector3i;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.Collectors;

/** Tests of the village generation. */
public class VillageTests {
    static void villageMarkersGiveOnly() throws Exception {
        for (String id : List.of("Orbis_Village_Anchor", "Orbis_Village_Npc_Spawn_Point")) {
            BsonDocument d = BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Item/Items/Village/" + id + ".json")));
            check(!d.containsKey("Categories"), id + " must not be in the creative inventory");
            check(d.getDocument("BlockType").getString("Material").getValue().equals("Empty"), id + " must be traversable");
        }
    }

    static void anchorsReadFromPrefab() {
        PrefabAnchors.Result r = PrefabAnchors.parse("Village/House_Small/A", prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[][] {{1, 1, 2}}));
        check(r.error() == null, r.error());
        eq(new Vector3i(2, 1, 6), r.template().anchor());
        eq(BuildingTemplate.Side.SOUTH, r.template().street());
        eq(1, r.template().npcPoints().size());
        eq(new Vector3i(1, 1, 2), r.template().npcPoints().get(0));
        eq(0, r.template().minX());
        eq(4, r.template().maxX());
        eq(5, r.template().maxZ());
        eq(3, r.template().maxY());
        eq(0, r.template().minY());
        check(r.template().quay() == null, "no quay");
    }

    static void anchorMissingOrDoubleRefused() {
        check(PrefabAnchors.parse("p", prefabJson(5, 4, 6, null, new int[0][])).error() != null, "no anchor");
        // two anchors make a central piece: only a type with center keeps it
        BuildingTemplate two = PrefabAnchors.parse("p", prefabJsonTwoAnchors()).template();
        check(two != null && two.central() && two.anchors().size() == 2, "two anchors parse as a central piece");
        String json = prefabJsonTwoAnchors();
        VillageAssets.Loaded house = VillageAssets.resolve(VillageCatalog.parse(testCatalog("house_small", "Village/Two/Two_001")), p -> json);
        eq(0, house.catalog().types().get(0).variants().size());
        check(house.warnings().size() == 1 && house.warnings().get(0).contains("central"), "a building with two anchors is dropped: " + house.warnings());
        String central = testCatalog("fountain", "Village/Two/Two_001").replace("\"village\":{", "\"center\":true,\"village\":{");
        VillageAssets.Loaded fountain = VillageAssets.resolve(VillageCatalog.parse(central), p -> json);
        eq(1, fountain.catalog().types().get(0).variants().size());
    }

    static final String FOUNTAIN = "worldgen/Server/Prefabs/Village/Fountain/Fountain_001.prefab.json";

    /** The shipped fountain: four anchors on the outer edge, one per side, the basin water and its rim block the way. */
    static void fountainHasFourAnchors() throws Exception {
        PrefabAnchors.Result r = PrefabAnchors.parse("Village/Fountain/Fountain_001", Files.readString(Path.of(FOUNTAIN)));
        check(r.error() == null, r.error());
        BuildingTemplate t = r.template();
        check(t.central(), "the fountain is a central piece");
        java.util.Map<BuildingTemplate.Side, Vector3i> bySide = new java.util.EnumMap<>(BuildingTemplate.Side.class);
        for (BuildingTemplate.Anchor a : t.anchors()) {
            bySide.put(a.side(), a.at());
            check(!t.solidAt(a.at().x, a.at().z), "anchor column open at " + a.at());
        }
        eq(new Vector3i(0, 0, 3), bySide.get(BuildingTemplate.Side.NORTH));
        eq(new Vector3i(-1, 0, 15), bySide.get(BuildingTemplate.Side.SOUTH));
        eq(new Vector3i(6, 0, 9), bySide.get(BuildingTemplate.Side.EAST));
        eq(new Vector3i(-6, 0, 8), bySide.get(BuildingTemplate.Side.WEST));
        eq(t.anchors().get(0).at(), t.anchor());
        eq(BuildingTemplate.Side.NORTH, t.street());
        eq(-1, t.minY());
        // basin water (-1, 0, 8) and rim (-3, 0, 9) are blocked, the gravel square around is open
        check(t.solidAt(-1, 8) && t.solidAt(-3, 9) && t.solidAt(-1, 9), "the basin is closed to the paths");
        check(!t.solidAt(-5, 9) && !t.solidAt(4, 4), "the paving is open");
        eq(1, t.decor().size()); // the statue
    }

    /**
     * The basin holds its water: under each water cell a block or water, and around the lowest layer a block or water on every side (a
     * cell may hold a block and water, the stairs of the jet).
     */
    static void fountainBasinHoldsWater() throws Exception {
        BsonDocument d = BsonDocument.parse(Files.readString(Path.of(FOUNTAIN)));
        Set<Vector3i> blocks = new java.util.HashSet<>();
        for (org.bson.BsonValue v : d.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            if (!b.getString("name").getValue().equals("Empty") && !b.getString("name").getValue().equals(PrefabAnchors.ANCHOR_BLOCK)) {
                blocks.add(new Vector3i(b.getNumber("x").intValue(), b.getNumber("y").intValue(), b.getNumber("z").intValue()));
            }
        }
        Set<Vector3i> water = new java.util.HashSet<>();
        for (org.bson.BsonValue v : d.getArray("fluids")) {
            BsonDocument f = v.asDocument();
            if (!f.getString("name").getValue().equals("Empty")) {
                water.add(new Vector3i(f.getNumber("x").intValue(), f.getNumber("y").intValue(), f.getNumber("z").intValue()));
            }
        }
        eq(36, water.size());
        int low = water.stream().mapToInt(c -> c.y).min().orElseThrow();
        for (Vector3i c : water) {
            Vector3i below = new Vector3i(c.x, c.y - 1, c.z);
            check(blocks.contains(below) || water.contains(below), "water over nothing at " + c);
            if (c.y == low) {
                for (int[] n : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    Vector3i side = new Vector3i(c.x + n[0], c.y, c.z + n[1]);
                    check(blocks.contains(side) || water.contains(side), "the basin is open at " + side);
                }
            }
        }
        eq(0, d.containsKey("entities") ? d.getArray("entities").size() : 0);
    }

    /**
     * Villages planned with the shipped fountain: its box is centred on the square, every anchor is a road joined to a street, the main
     * street aims at one of them, no road lies on the basin, and the only road cells inside its box are the anchors and the strip from an
     * anchor to the edge of its side. The plan is the same twice.
     */
    static void planJoinsEveryAnchorOfTheFountain() throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        BuildingTemplate f = PrefabAnchors.parse("Test/fountain", Files.readString(Path.of(FOUNTAIN))).template();
        m.put("Test/fountain", f);
        VillageCatalog c = shippedCatalogWithTestVariants();
        int fountains = 0;
        for (long s = 0; s < 120; s++) {
            if (s % 3 == 0) {
                continue;
            }
            VillagePlan p = VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, true, "Zone1_Tier1", c, m);
            if (p == null) {
                continue;
            }
            check(p.equals(VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, true, "Zone1_Tier1", c, m)), "same plan twice, seed " + s);
            java.util.Map<Long, String> roads = new java.util.HashMap<>();
            for (VillagePlan.RoadCell r : p.roads()) {
                roads.put(key(r.x(), r.z()), r.style());
            }
            for (VillagePlan.Placed b : p.buildings()) {
                if (!b.type().equals("fountain")) {
                    continue;
                }
                fountains++;
                check(Math.abs((b.minX() + b.maxX()) / 2.0 - 768) <= 1 && Math.abs((b.minZ() + b.maxZ()) / 2.0 - 768) <= 1,
                        "fountain centred on the square, seed " + s);
                Set<Long> allowed = new java.util.HashSet<>();
                for (BuildingTemplate.Anchor a : f.anchors()) {
                    Vector3i w = b.rotation().rotateYaw(new Vector3i(a.at().x, 0, a.at().z), new Vector3i()).add(b.originX(), 0, b.originZ());
                    BuildingTemplate.Side out = a.side().rotated(b.rotation());
                    for (int x = w.x, z = w.z; inside(b, x, z); x += out.dx(), z += out.dz()) {
                        allowed.add(key(x, z));
                    }
                    check(roads.containsKey(key(w.x, w.z)), "fountain anchor is a road, seed " + s + " at " + w);
                    check(reachesStreet(roads, w.x, w.z), "fountain anchor joined to a street, seed " + s + " at " + w);
                }
                Set<Long> solid = solidColumns(b, f);
                Set<Long> paved = f.pavingColumns(b.rotation(), b.originX(), b.originZ());
                for (VillagePlan.RoadCell r : p.roads()) {
                    check(!solid.contains(key(r.x(), r.z())), "road on the basin, seed " + s + " at " + r);
                    if (paved.contains(key(r.x(), r.z()))) {
                        check(allowed.contains(key(r.x(), r.z())), "road across the fountain paving, seed " + s + " at " + r);
                    }
                }
                roundSquareAround(b, f, roads, "fountain, seed " + s);
            }
        }
        check(fountains >= 20, "fountains planned: " + fountains);
    }

    static final String WELL = "worldgen/Server/Prefabs/Village/Well/Well_001.prefab.json";

    /**
     * The square around a round central piece is round: every column of the ring just past its paving disc (up to two blocks short of
     * PLAZA_RING) is a road of the square, and every anchor is a road.
     */
    private static void roundSquareAround(VillagePlan.Placed b, BuildingTemplate t, java.util.Map<Long, String> roads, String what) {
        double[] c = t.paving().world(b.rotation(), b.originX(), b.originZ());
        double r = t.paving().r();
        Set<Long> paved = t.pavingColumns(b.rotation(), b.originX(), b.originZ());
        int ring = 0;
        for (int x = (int) Math.floor(c[0] - r - 3); x <= (int) Math.ceil(c[0] + r + 3); x++) {
            for (int z = (int) Math.floor(c[1] - r - 3); z <= (int) Math.ceil(c[1] + r + 3); z++) {
                double rho = Math.hypot(x - c[0], z - c[1]);
                if (rho > r && rho <= r + VillagePlanner.PLAZA_RING - 1 && !paved.contains(key(x, z))) {
                    check(roads.containsKey(key(x, z)), "the square goes round the paving of the " + what + " at " + x + " " + z);
                    ring++;
                }
            }
        }
        check(ring > 20, "a ring of square around the " + what + ": " + ring);
    }

    /**
     * The fountain and the well are round: the paving disc holds every solid column (basin, ledge) and every anchor, the corners of the box
     * are off it, every ground-layer cell the paste writes is on it (the cells outside are skipped, and none of them touches water), and the
     * box corners are off it.
     */
    static void centralPiecesAreRound() throws Exception {
        for (String path : new String[] {FOUNTAIN, WELL}) {
            BuildingTemplate t = PrefabAnchors.parse("Test/round", Files.readString(Path.of(path))).template();
            BuildingTemplate.Paving disc = t.paving();
            check(disc != null, "a central piece has a paving disc: " + path);
            System.out.println("paving of " + path + ": centre " + disc.cx() + " " + disc.cz() + ", radius " + disc.r() + ", skipped " + t.pavingSkipped().size());
            for (int x = t.minX(); x <= t.maxX(); x++) {
                for (int z = t.minZ(); z <= t.maxZ(); z++) {
                    if (t.solidAt(x, z)) {
                        check(Math.hypot(x - disc.cx(), z - disc.cz()) + BuildingTemplate.Paving.RING <= disc.r() + 1e-9, "a ring of paving around " + x + " " + z);
                    }
                    boolean pasted = t.groundAt(x, z) && !t.pavingSkipped().contains(new Vector3i(x, t.anchor().y - 1, z));
                    if (pasted) {
                        check(disc.contains(x, z), "a ground cell of " + path + " pasted off the disc at " + x + " " + z);
                    }
                }
            }
            for (BuildingTemplate.Anchor a : t.anchors()) {
                check(disc.contains(a.at().x, a.at().z), "the anchor " + a.at() + " is on the paving");
            }
            for (int[] corner : new int[][] {{t.minX(), t.minZ()}, {t.maxX(), t.minZ()}, {t.minX(), t.maxZ()}, {t.maxX(), t.maxZ()}}) {
                check(!disc.contains(corner[0], corner[1]), "a corner of the box is off the paving: " + corner[0] + " " + corner[1]);
            }
            for (Vector3i k : t.pavingSkipped()) {
                eq(t.anchor().y - 1, k.y);
                check(!disc.contains(k.x, k.z), "a skipped cell lies off the disc");
            }
            // no skipped cell holds the water up: none is under, beside or above a water cell
            BsonDocument d = BsonDocument.parse(Files.readString(Path.of(path)));
            for (org.bson.BsonValue v : d.getArray("fluids")) {
                BsonDocument f = v.asDocument();
                if (f.getString("name").getValue().equals("Empty")) {
                    continue;
                }
                int x = f.getNumber("x").intValue(), y = f.getNumber("y").intValue(), z = f.getNumber("z").intValue();
                for (int[] n : new int[][] {{0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}}) {
                    check(!t.pavingSkipped().contains(new Vector3i(x + n[0], y + n[1], z + n[2])), "a skipped cell next to water at " + x + " " + y + " " + z);
                }
            }
            // the paving turns with the paste: a rotated piece paves the turned columns
            for (Rotation rot : Rotation.values()) {
                Set<Long> paved = t.pavingColumns(rot, 100, -50);
                double[] c = disc.world(rot, 100, -50);
                for (int x = t.minX(); x <= t.maxX(); x++) {
                    for (int z = t.minZ(); z <= t.maxZ(); z++) {
                        Vector3i w = rot.rotateYaw(new Vector3i(x, 0, z), new Vector3i()).add(100, 0, -50);
                        eq(disc.contains(x, z), paved.contains(key(w.x, w.z)));
                        check(Math.abs(Math.hypot(w.x - c[0], w.z - c[1]) - Math.hypot(x - disc.cx(), z - disc.cz())) < 1e-9, "the centre turns with the paste");
                    }
                }
            }
        }
        BuildingTemplate f = PrefabAnchors.parse("Test/round", Files.readString(Path.of(FOUNTAIN))).template();
        check(!f.pavingSkipped().isEmpty(), "the fountain loses the square corners of its gravel");
        check(PrefabAnchors.parse("Test/house", Files.readString(Path.of("worldgen/Server/Prefabs/Village/House_Small/House_Small_001.prefab.json"))).template().paving() == null,
                "a building has no paving disc");
    }

    /**
     * The shipped well: four anchors on the outer edge, one per side, the ledge closes the shaft to the paths, the shaft mouth is not a bare
     * column of the pad (the pad would cover the water) and the grass of the corners is.
     */
    static void wellHasFourAnchors() throws Exception {
        PrefabAnchors.Result r = PrefabAnchors.parse("Village/Well/Well_001", Files.readString(Path.of(WELL)));
        check(r.error() == null, r.error());
        BuildingTemplate t = r.template();
        check(t.central(), "the well is a central piece");
        eq(4, t.anchors().size());
        java.util.Map<BuildingTemplate.Side, Vector3i> bySide = new java.util.EnumMap<>(BuildingTemplate.Side.class);
        for (BuildingTemplate.Anchor a : t.anchors()) {
            bySide.put(a.side(), a.at());
            check(!t.solidAt(a.at().x, a.at().z), "anchor column open at " + a.at());
        }
        eq(new Vector3i(4, 0, -4), bySide.get(BuildingTemplate.Side.NORTH));
        eq(new Vector3i(5, 0, 3), bySide.get(BuildingTemplate.Side.SOUTH));
        eq(new Vector3i(8, 0, -1), bySide.get(BuildingTemplate.Side.EAST));
        eq(new Vector3i(1, 0, 0), bySide.get(BuildingTemplate.Side.WEST));
        eq(1, t.minX());
        eq(8, t.maxX());
        eq(-4, t.minZ());
        eq(3, t.maxZ());
        eq(-9, t.minY());
        // the ledge (stairs and beams of the rim) and the posts close the way, the paving around is open
        check(t.solidAt(3, -2) && t.solidAt(6, 1) && t.solidAt(3, 0), "the ledge is closed to the paths");
        check(!t.solidAt(2, -3) && !t.solidAt(7, 2), "the paving is open");
        // the mouth of the shaft keeps its air through the pad, the grass at the edge is bare (apron)
        check(t.groundAt(4, -1) && t.groundAt(4, 0) && t.groundAt(5, 0) && t.groundAt(5, -1), "the shaft mouth is not a bare column");
        check(!t.groundAt(1, -4) && !t.groundAt(8, -4) && !t.groundAt(1, 3) && !t.groundAt(8, 3), "the corners are bare");
        Set<Long> bare = t.bareColumns(Rotation.None, 0, 0);
        check(bare.size() >= 10 && bare.size() <= 24, "bare columns of the well: " + bare.size());
        // the rope sits under the flat roof of the well, so only the bucket on the ground is exterior decor, kept one time in two
        eq(1, t.decor().size());
        BsonDocument d = BsonDocument.parse(Files.readString(Path.of(WELL)));
        for (org.bson.BsonValue v : d.getArray("blocks")) {
            String n = v.asDocument().getString("name").getValue();
            check(!n.startsWith("Wood_Ash_Trunk") && !n.startsWith("Wood_Oak_Trunk") && !n.equals("Soil_Grass_Full"),
                    "no tree remnant and no natural grass in the well: " + n);
        }
    }

    /**
     * The shaft holds its water: 32 cells of water in a 2 x 2 shaft, all in Empty cells (or the rope), under each one a block or water,
     * on every layer a block or water on each side, and the mouth carved through the ground layer. The paste writes the water after the
     * blocks (PastePlan phase of the empty cells with a liquid).
     */
    static void wellShaftHoldsWater() throws Exception {
        BsonDocument d = BsonDocument.parse(Files.readString(Path.of(WELL)));
        Set<Vector3i> blocks = new java.util.HashSet<>();
        Set<Vector3i> empty = new java.util.HashSet<>();
        for (org.bson.BsonValue v : d.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            Vector3i at = new Vector3i(b.getNumber("x").intValue(), b.getNumber("y").intValue(), b.getNumber("z").intValue());
            if (b.getString("name").getValue().equals("Empty")) {
                empty.add(at);
            } else if (!b.getString("name").getValue().equals(PrefabAnchors.ANCHOR_BLOCK)) {
                blocks.add(at);
            }
        }
        Set<Vector3i> water = new java.util.HashSet<>();
        Set<Vector3i> fluidCells = new java.util.HashSet<>();
        for (org.bson.BsonValue v : d.getArray("fluids")) {
            BsonDocument f = v.asDocument();
            Vector3i at = new Vector3i(f.getNumber("x").intValue(), f.getNumber("y").intValue(), f.getNumber("z").intValue());
            fluidCells.add(at);
            if (!f.getString("name").getValue().equals("Empty")) {
                water.add(at);
            }
        }
        eq(32, water.size());
        int low = water.stream().mapToInt(c -> c.y).min().orElseThrow();
        int high = water.stream().mapToInt(c -> c.y).max().orElseThrow();
        eq(-9, low);
        eq(-2, high);
        for (Vector3i c : water) {
            check(c.x >= 4 && c.x <= 5 && c.z >= -1 && c.z <= 0, "water inside the shaft at " + c);
            check(empty.contains(c) || blocks.contains(c), "water in a written cell at " + c);
            Vector3i below = new Vector3i(c.x, c.y - 1, c.z);
            if (c.y > low) {
                check(water.contains(below), "water over water at " + c);
            } else {
                check(blocks.contains(below) || !fluidCells.contains(below), "the shaft floor at " + c);
            }
            for (int[] n : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                Vector3i side = new Vector3i(c.x + n[0], c.y, c.z + n[1]);
                check(blocks.contains(side) && !empty.contains(side) || water.contains(side), "the shaft is open at " + side);
            }
        }
        // the cell over the top of the water is air and the mouth is written as air through the ground layer
        for (int x = 4; x <= 5; x++) {
            for (int z = -1; z <= 0; z++) {
                Vector3i mouth = new Vector3i(x, -1, z);
                check(empty.contains(mouth) || blocks.contains(mouth), "the mouth is written at " + mouth);
                check(!blocks.contains(new Vector3i(x, 0, z)) || (x == 5 && z == -1), "nothing but the rope over the water at " + x + " " + z);
                check(!blocks.contains(new Vector3i(x, -1, z)) || (x == 5 && z == -1), "the mouth is open at " + x + " " + z);
            }
        }
        eq(0, d.containsKey("entities") ? d.getArray("entities").size() : 0);
    }

    /**
     * Hamlets and villages planned with the shipped well (and the shipped fountain): the well box is centred on the square, every anchor is
     * a road joined to a street, no road lies on the ledge, the only road cells inside the box are the strips from an anchor to the edge of
     * its side, a settlement never has both centre pieces, a hamlet gets a well and a village a fountain or a well, and the plan is the
     * same twice.
     */
    static void planJoinsEveryAnchorOfTheWell() throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        BuildingTemplate f = PrefabAnchors.parse("Test/fountain", Files.readString(Path.of(FOUNTAIN))).template();
        BuildingTemplate w = PrefabAnchors.parse("Test/well", Files.readString(Path.of(WELL))).template();
        m.put("Test/fountain", f);
        m.put("Test/well", w);
        VillageCatalog c = shippedCatalogWithTestVariants();
        int hamletWells = 0, hamlets = 0, villageWells = 0, villageFountains = 0, villages = 0;
        for (long s = 0; s < 400; s++) {
            boolean village = s % 3 != 0;
            VillagePlan p = VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, village, "Zone1_Tier1", c, m);
            if (p == null) {
                continue;
            }
            check(p.equals(VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, village, "Zone1_Tier1", c, m)), "same plan twice, seed " + s);
            if (p.village()) {
                villages++;
            } else {
                hamlets++;
            }
            int centres = 0;
            java.util.Map<Long, String> roads = new java.util.HashMap<>();
            for (VillagePlan.RoadCell r : p.roads()) {
                roads.put(key(r.x(), r.z()), r.style());
            }
            for (VillagePlan.Placed b : p.buildings()) {
                if (b.type().equals("fountain")) {
                    centres++;
                    check(p.village(), "a hamlet has no fountain, seed " + s);
                    villageFountains++;
                }
                if (!b.type().equals("well")) {
                    continue;
                }
                centres++;
                if (p.village()) {
                    villageWells++;
                } else {
                    hamletWells++;
                }
                check(Math.abs((b.minX() + b.maxX()) / 2.0 - 768) <= 1 && Math.abs((b.minZ() + b.maxZ()) / 2.0 - 768) <= 1,
                        "well centred on the square, seed " + s);
                Set<Long> allowed = new java.util.HashSet<>();
                int joined = 0;
                for (BuildingTemplate.Anchor a : w.anchors()) {
                    Vector3i at = b.rotation().rotateYaw(new Vector3i(a.at().x, 0, a.at().z), new Vector3i()).add(b.originX(), 0, b.originZ());
                    BuildingTemplate.Side out = a.side().rotated(b.rotation());
                    for (int x = at.x, z = at.z; inside(b, x, z); x += out.dx(), z += out.dz()) {
                        allowed.add(key(x, z));
                    }
                    if (roads.containsKey(key(at.x, at.z))) {
                        joined++;
                        check(reachesStreet(roads, at.x, at.z), "well anchor joined to a street, seed " + s + " at " + at);
                    }
                }
                check(joined >= 1, "at least one anchor of the well is a road, seed " + s);
                Set<Long> solid = solidColumns(b, w);
                Set<Long> paved = w.pavingColumns(b.rotation(), b.originX(), b.originZ());
                for (VillagePlan.RoadCell r : p.roads()) {
                    check(!solid.contains(key(r.x(), r.z())), "road on the well, seed " + s + " at " + r);
                    if (paved.contains(key(r.x(), r.z()))) {
                        check(allowed.contains(key(r.x(), r.z())), "road across the well paving, seed " + s + " at " + r);
                    }
                }
                roundSquareAround(b, w, roads, "well, seed " + s);
                // every road cell on the paving disc ends on an anchor: walking along the strip reaches one of them
                for (VillagePlan.RoadCell r : p.roads()) {
                    if (!paved.contains(key(r.x(), r.z()))) {
                        continue;
                    }
                    boolean ends = false;
                    for (BuildingTemplate.Anchor a : w.anchors()) {
                        Vector3i at = b.rotation().rotateYaw(new Vector3i(a.at().x, 0, a.at().z), new Vector3i()).add(b.originX(), 0, b.originZ());
                        BuildingTemplate.Side out = a.side().rotated(b.rotation());
                        for (int x = at.x, z = at.z; inside(b, x, z) && !ends; x += out.dx(), z += out.dz()) {
                            ends = x == r.x() && z == r.z();
                        }
                    }
                    check(ends, "road cell of the well box on no anchor strip, seed " + s + " at " + r);
                }
            }
            check(centres <= 1, "never two centre pieces, seed " + s + ": " + centres);
        }
        System.out.println("wells over 400 seeds: hamlets " + hamletWells + " of " + hamlets + ", villages " + villageWells + " wells and " + villageFountains + " fountains of " + villages);
        check(hamletWells >= 20, "hamlet wells planned: " + hamletWells);
        check(villageWells >= 10 && villageFountains >= 2 * villageWells - 60 && villageFountains <= 3 * villageWells + 20,
                "village wells and fountains: " + villageWells + " " + villageFountains);
    }

    /** The catalog lists the decor ids the well always keeps: its rope and its bucket stay for every seed, while another building still drops decor. */
    static void wellKeepsItsRopeAndBucket() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageCatalog.BuildingType well = c.types().stream().filter(t -> t.id().equals("well")).findFirst().orElseThrow();
        eq(List.of("Deco_Rope", "Container_Bucket"), well.keepDecor());
        VillageAssets.Loaded loaded = VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        });
        BuildingTemplate t = loaded.templates().get("Village/Well/Well_001.prefab.json");
        check(t != null, "the well resolves: " + loaded.warnings());
        eq(1, t.decor().size()); // the rope is under the flat roof, always kept as interior decor
        for (VillageDecor.Group g : t.decor()) {
            check(g.pinned() && !g.cleared(), "a decor group of the well is pinned");
        }
        for (long s = 0; s < 500; s++) {
            VillageVariety.Draw d = VillageVariety.draw(s, (int) (s % 9), (int) (s % 3), t, loaded.catalog().swaps());
            for (boolean k : d.keep()) {
                check(k, "the well drops decor, seed " + s);
            }
        }
        // another building keeps its draw: some of its exterior decor is dropped for some seed
        BuildingTemplate other = loaded.templates().get("Village/Tavern/Tavern_001.prefab.json");
        check(other != null && other.decor().stream().anyMatch(g -> !g.pinned() && !g.cleared()), "the tavern has exterior decor that can be dropped");
        boolean dropped = false;
        for (long s = 0; s < 200 && !dropped; s++) {
            for (boolean k : VillageVariety.draw(s, 0, 0, other, loaded.catalog().swaps()).keep()) {
                dropped |= !k;
            }
        }
        check(dropped, "another building still drops some decor");
    }

    /** The draw keeps at most one central piece, whatever the seed, and the shipped chances give the hamlet a well half of the time. */
    static void drawKeepsOneCentralPiece() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        int hamletWells = 0, villageFountains = 0, villageWells = 0, villageNone = 0, n = 4000;
        for (long s = 0; s < n; s++) {
            for (boolean village : new boolean[] {false, true}) {
                List<VillageComposition.Pick> picks = VillageComposition.draw(new java.util.SplittableRandom(s * 2 + (village ? 1 : 0)), c, village, "Zone1_Tier1");
                long centres = picks.stream().filter(VillageComposition.Pick::center).count();
                check(centres <= 1, "one centre at most, seed " + s);
                boolean well = picks.stream().anyMatch(p -> p.type().equals("well"));
                boolean fountain = picks.stream().anyMatch(p -> p.type().equals("fountain"));
                if (!village) {
                    check(!fountain, "no fountain in a hamlet");
                    hamletWells += well ? 1 : 0;
                } else {
                    villageWells += well ? 1 : 0;
                    villageFountains += fountain ? 1 : 0;
                    villageNone += centres == 0 ? 1 : 0;
                }
            }
        }
        check(Math.abs(hamletWells / (double) n - 0.5) < 0.04, "hamlet wells " + hamletWells + " of " + n);
        check(Math.abs(villageFountains / (double) n - 0.5) < 0.04, "village fountains " + villageFountains + " of " + n);
        check(Math.abs(villageWells / (double) n - 0.25) < 0.04, "village wells " + villageWells + " of " + n);
        eq(n, villageNone + villageWells + villageFountains);
    }

    /** Breadth-first walk on road cells, 4 neighbours, from a cell to a street cell. */
    private static boolean reachesStreet(java.util.Map<Long, String> roads, int x0, int z0) {
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        Set<Long> seen = new java.util.HashSet<>();
        q.add(new int[] {x0, z0});
        seen.add(key(x0, z0));
        while (!q.isEmpty()) {
            int[] cur = q.poll();
            if ("street".equals(roads.get(key(cur[0], cur[1])))) {
                return true;
            }
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                long k = key(cur[0] + d[0], cur[1] + d[1]);
                if (roads.containsKey(k) && seen.add(k)) {
                    q.add(new int[] {cur[0] + d[0], cur[1] + d[1]});
                }
            }
        }
        return false;
    }

    /** The main street leaves the square aimed at an anchor of the central piece: its heading is the direction of one of them. */
    static void mainStreetAimsAtAnAnchor() {
        double[][] angles = {{0.1, Math.PI / 2, Math.PI, -Math.PI / 2}, {0.3, 2.0, -3.0, -1.2}};
        double[] aim = VillageSkeleton.aimAtAnchor(0.25, angles);
        eq(0.3, aim[0]);
        eq(1.0, aim[1]);
        aim = VillageSkeleton.aimAtAnchor(3.1, angles);
        eq(Math.PI, aim[0]);
        eq(0.0, aim[1]);
        // across the turn of the circle
        aim = VillageSkeleton.aimAtAnchor(2 * Math.PI - 0.05, angles);
        eq(0.1, aim[0]);
    }

    static void anchorInsideFootprintRefused() {
        check(PrefabAnchors.parse("p", prefabJson(5, 4, 6, new int[] {2, 1, 3}, new int[0][])).error() != null, "anchor not on an edge");
    }

    static void anchorOnCornerTieRefused() {
        check(PrefabAnchors.parse("p", prefabJson(5, 4, 6, new int[] {0, 1, 0}, new int[0][])).error() != null, "corner is a tie");
    }

    static void anchorOnEdgeAndFarRefused() {
        eq(BuildingTemplate.Side.WEST, PrefabAnchors.parse("p", prefabJson(5, 4, 6, new int[] {-1, 1, 2}, new int[0][])).template().street());
        eq(BuildingTemplate.Side.NORTH, PrefabAnchors.parse("p", prefabJson(5, 4, 6, new int[] {2, 1, 0}, new int[0][])).template().street());
        check(PrefabAnchors.parse("p", prefabJson(5, 4, 6, new int[] {2, 1, 8}, new int[0][])).error() != null, "two blocks outside");
    }

    static void prefabAnchorOffsetIsRemoved() {
        String json = prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[][] {{1, 1, 2}}).replace("\"anchorX\": 0", "\"anchorX\": 10").replace("\"anchorZ\": 0", "\"anchorZ\": 3");
        PrefabAnchors.Result r = PrefabAnchors.parse("p", json);
        check(r.error() == null, r.error());
        eq(-10, r.template().minX());
        eq(-3, r.template().minZ());
        eq(new Vector3i(-8, 1, 3), r.template().anchor());
    }

    /** A prefab of 9 x 4 x 10 blocks with its anchor one block south of it, and the given Rock_Basalt blocks added (they replace the stone). */
    static String padPrefab(int[][] basalts, int[][] npcs) {
        String json = prefabJson(9, 4, 10, new int[] {4, 1, 10}, npcs);
        StringBuilder extra = new StringBuilder();
        for (int[] b : basalts) {
            marker(extra, PrefabAnchors.QUAY_BLOCK, b);
        }
        extra.setLength(extra.length() - 1);
        return json.substring(0, json.length() - 2) + "," + extra + "]}";
    }

    static void quayIsPadCentre() {
        PrefabAnchors.Result r = PrefabAnchors.parse("p", padPrefab(new int[][] {{4, 0, 4}}, new int[0][]));
        check(r.error() == null, r.error());
        eq(new Vector3i(4, 0, 4), r.template().quay());
        eq(9, r.template().maxZ());
        // the frame has the prefab anchor removed
        String shifted = padPrefab(new int[][] {{4, 0, 4}}, new int[0][]).replace("\"anchorX\": 0", "\"anchorX\": 10").replace("\"anchorZ\": 0", "\"anchorZ\": 3");
        PrefabAnchors.Result s = PrefabAnchors.parse("p", shifted);
        check(s.error() == null, s.error());
        eq(new Vector3i(-6, 0, 1), s.template().quay());
    }

    static void basaltWithoutPadIsIgnored() {
        // on a corner (its 7 x 7 layer leaves the prefab), above the stone (nothing around it)
        for (int[] at : new int[][] {{0, 0, 0}, {4, 4, 4}}) {
            PrefabAnchors.Result r = PrefabAnchors.parse("p", padPrefab(new int[][] {at}, new int[0][]));
            check(r.error() == null, r.error());
            check(r.template().quay() == null, "no quay for a basalt at " + java.util.Arrays.toString(at));
        }
        String hole = padPrefab(new int[][] {{4, 0, 4}}, new int[0][]);
        hole = hole.substring(0, hole.length() - 2) + ",{\"x\": 2, \"y\": 0, \"z\": 5, \"name\": \"Empty\"}]}";
        check(PrefabAnchors.quaysOf(hole).isEmpty(), "an Empty cell in the layer is no pad");
        // a village marker in the layer is no pad either
        check(PrefabAnchors.quaysOf(padPrefab(new int[][] {{4, 0, 4}}, new int[][] {{4, 0, 2}})).isEmpty(), "a marker in the layer is no pad");
        eq(1, PrefabAnchors.quaysOf(padPrefab(new int[][] {{4, 0, 4}}, new int[][] {{4, 1, 2}})).size());
    }

    static void twoPadsDropOnlyAStation() {
        String two = padPrefab(new int[][] {{4, 0, 4}, {4, 0, 5}}, new int[][] {{1, 1, 2}});
        PrefabAnchors.Result r = PrefabAnchors.parse("S/Two", two);
        check(r.error() == null, r.error());
        eq(2, r.template().pads());
        check(r.template().quay() == null, "no single quay");
        VillageAssets.Loaded house = VillageAssets.resolve(VillageCatalog.parse(testCatalog("house_small", "H/Two")), p -> two);
        eq(1, house.catalog().types().get(0).variants().size());
        VillageAssets.Loaded station = VillageAssets.resolve(VillageCatalog.parse(testCatalog("station", "S/Two")), p -> two);
        eq(0, station.catalog().types().get(0).variants().size());
        eq(1, station.warnings().size());
    }

    static void shippedStationQuay() throws Exception {
        String json = Files.readString(Path.of("worldgen/Server/Prefabs/Village/Station/Station_001.prefab.json"));
        eq(List.of(new Vector3i(1, 6, -11)), PrefabAnchors.quaysOf(json));
        // the shipped station has its anchor and its NPC point: the variant is kept
        VillageCatalog c = VillageCatalog.parse(testCatalog("station", "Village/Station/Station_001"));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> json);
        eq(1, l.catalog().types().get(0).variants().size());
        eq(0, l.warnings().size());
    }

    static void minYBelowAnchor() {
        String json = prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[0][]).replace("\"blocks\": [", "\"blocks\": [{\"x\": 0, \"y\": -2, \"z\": 0, \"name\": \"Rock_Stone\"},");
        eq(-2, PrefabAnchors.parse("p", json).template().minY());
    }

    static void sideRotatesLikeThePaste() {
        for (BuildingTemplate.Side s : BuildingTemplate.Side.values()) {
            for (Rotation r : Rotation.VALUES) {
                Vector3i v = r.rotateYaw(new Vector3i(s.dx(), 0, s.dz()), new Vector3i());
                BuildingTemplate.Side t = s.rotated(r);
                check(t.dx() == v.x && t.dz() == v.z, s + " " + r);
            }
        }
        eq(new int[] {0, -1}, new int[] {BuildingTemplate.Side.NORTH.dx(), BuildingTemplate.Side.NORTH.dz()}.clone());
    }

    static void catalogParsesShippedFile() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        eq(Set.of("station", "tavern", "inn", "bakery", "farm", "house_small", "house_medium", "fountain", "well"),
                c.types().stream().map(VillageCatalog.BuildingType::id).collect(Collectors.toSet()));
        VillageCatalog.BuildingType inn = c.types().stream().filter(t -> t.id().equals("inn")).findFirst().orElseThrow();
        eq(0.0, inn.hamlet().chance());
        eq("inn", inn.group());
        eq(6, inn.preferAtHouses());
        check(c.biomes().contains("Plains_Shire"), "plains allowed");
        check(c.biomes().contains("Plains_Temple"), "the temple plains are allowed");
        eq(75, c.styles().get("street").groundDensity());
    }

    private static String salePriceCatalog(String category, String price) {
        return "{\"types\":[{\"id\":\"h\",\"category\":\"" + category + "\",\"variants\":[],\"salePrice\":" + price
                + ",\"hamlet\":{\"min\":0,\"max\":1,\"chance\":1},\"village\":{\"min\":0,\"max\":1,\"chance\":1}}],\"biomes\":[],\"styles\":{}}";
    }

    static void catalogReadsSalePrice() {
        VillageCatalog c = VillageCatalog.parse(salePriceCatalog("RESIDENTIAL", "200"));
        eq(200, c.types().get(0).salePrice());
        VillageCatalog none = VillageCatalog.parse(testCatalog("house_small", "A"));
        eq(0, none.types().get(0).salePrice());
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> null);
        eq(200, l.catalog().types().get(0).salePrice());
    }

    static void catalogRefusesBadSalePrice() {
        String[][] bad = {{"PUBLIC", "200"}, {"RESIDENTIAL", "0"}, {"RESIDENTIAL", "-5"}, {"RESIDENTIAL", "\"200\""}, {"RESIDENTIAL", "2.5"}};
        for (String[] b : bad) {
            try {
                VillageCatalog.parse(salePriceCatalog(b[0], b[1]));
                check(false, "salePrice accepted: " + b[0] + " " + b[1]);
            } catch (IllegalArgumentException expected) {
            }
        }
    }

    static void shippedCatalogPrices() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        for (VillageCatalog.BuildingType t : c.types()) {
            int expected = t.id().equals("house_small") ? 200 : t.id().equals("house_medium") ? 500 : 0;
            eq(expected, t.salePrice());
        }
    }

    private static final String[] HOUSE_PREFABS = {"House_Small/House_Small_001", "House_Small/House_Small_002",
            "House_Medium/House_Medium_001", "House_Medium/House_Medium_002"};

    static void shippedHousesHaveOneSaleSign() throws Exception {
        for (String name : HOUSE_PREFABS) {
            String json = Files.readString(Path.of("worldgen/Server/Prefabs/Village/" + name + ".prefab.json"));
            List<SaleSign> signs = SaleSign.find(json);
            eq(1, signs.size());
            SaleSign s = signs.get(0);
            PrefabAnchors.Result r = PrefabAnchors.parse("Village/" + name, json);
            BuildingTemplate t = r.template();
            eq(t.anchor().y + 2, s.cell().y);
            java.util.Map<org.joml.Vector3i, String> cells = new java.util.HashMap<>();
            BsonDocument d = BsonDocument.parse(json);
            int ax = d.getNumber("anchorX").intValue();
            int ay = d.getNumber("anchorY").intValue();
            int az = d.getNumber("anchorZ").intValue();
            for (org.bson.BsonValue v : d.getArray("blocks")) {
                BsonDocument b = v.asDocument();
                org.joml.Vector3i at = new org.joml.Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
                if (b.getString("name").getValue().equals("Empty")) {
                    cells.remove(at);
                } else {
                    cells.put(at, b.getString("name").getValue());
                }
            }
            BuildingTemplate.Side street = t.street();
            org.joml.Vector3i behind = new org.joml.Vector3i(s.cell().x - street.dx(), s.cell().y, s.cell().z - street.dz());
            org.joml.Vector3i front = new org.joml.Vector3i(s.cell().x + street.dx(), s.cell().y, s.cell().z + street.dz());
            String back = cells.get(behind);
            check(back != null && !PrefabAnchors.isMarker(back) && !back.equals("Orbis_Village_Sign_For_Sale"), name + " beam behind the sign: " + back);
            check(cells.get(front) == null, name + " nothing in front of the sign: " + cells.get(front));
            // the hooks of the sign model are on its +x side, turned by the block rotation like a paste: they go into the beam behind it,
            // so the board stands out from the facade toward the street
            org.joml.Vector3i hooks = Rotation.values()[s.rotation()].rotateYaw(new org.joml.Vector3i(1, 0, 0), new org.joml.Vector3i());
            eq(-street.dx(), hooks.x);
            eq(-street.dz(), hooks.z);
        }
    }

    static VillageAssets.Loaded shippedAssets() {
        VillageCatalog c;
        try {
            c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        });
    }

    /** A built village with a station, a tavern and six houses turned each way. */
    static GeneratedVillages.Entry saleVillage() {
        GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, -2, 77L, GeneratedVillages.Kind.VILLAGE, List.<int[]>of(new int[] {100, 200}));
        e.state = GeneratedVillages.State.BUILT;
        e.buildings.add(new GeneratedVillages.Built("station", "Village/Station/Station_001.prefab.json", 90, 70, 190, Rotation.None, List.of()));
        e.buildings.add(new GeneratedVillages.Built("tavern", "Village/Tavern/Tavern_001.prefab.json", 120, 70, 190, Rotation.Ninety, List.of()));
        Rotation[] rot = {Rotation.None, Rotation.Ninety, Rotation.OneEighty, Rotation.TwoSeventy, Rotation.None, Rotation.OneEighty};
        String[] prefab = {"House_Small/House_Small_001", "House_Small/House_Small_002", "House_Medium/House_Medium_001",
                "House_Medium/House_Medium_002", "House_Small/House_Small_001", "House_Medium/House_Medium_001"};
        for (int i = 0; i < 6; i++) {
            e.buildings.add(new GeneratedVillages.Built(prefab[i].startsWith("House_Small") ? "house_small" : "house_medium",
                    "Village/" + prefab[i] + ".prefab.json", 100 + 20 * i, 70, 210, rot[i], List.of()));
        }
        return e;
    }

    static void ownerSignActions() {
        eq(SaleSigns.Action.PLACE_SALE, SaleSigns.action(true, null));
        eq(SaleSigns.Action.PLACE_SALE, SaleSigns.action(true, "Empty"));
        eq(SaleSigns.Action.NONE, SaleSigns.action(true, "Orbis_Village_Sign_For_Sale"));
        eq(SaleSigns.Action.NONE, SaleSigns.action(true, "Furniture_Village_Bed"));
        eq(SaleSigns.Action.PLACE_VILLAGER, SaleSigns.action(false, null));
        eq(SaleSigns.Action.PLACE_VILLAGER, SaleSigns.action(false, "Empty"));
        eq(SaleSigns.Action.PLACE_VILLAGER, SaleSigns.action(false, "Orbis_Village_Sign_For_Sale"));
        eq(SaleSigns.Action.NONE, SaleSigns.action(false, "Orbis_Village_Sign_Owner_Villager"));
        eq(SaleSigns.Action.NONE, SaleSigns.action(false, "Furniture_Village_Bed"));
        eq(SaleSigns.Action.NONE, SaleSigns.action(true, "Orbis_Village_Sign_Owner_Player"));
    }

    static void wantedFollowsDrawAndRotation() {
        VillageAssets.Loaded assets = shippedAssets();
        GeneratedVillages.Entry e = saleVillage();
        List<SaleSigns.Wanted> wanted = SaleSigns.wanted(e, assets);
        eq(6, wanted.size());
        List<String> types = new java.util.ArrayList<>();
        long[] seeds = new long[e.buildings.size()];
        for (int i = 0; i < seeds.length; i++) {
            types.add(e.buildings.get(i).type());
            seeds[i] = SettlementResidents.buildingSeed(e, i);
        }
        java.util.BitSet draw = SaleDraw.forSale(types, seeds, t -> "house_small".equals(t) ? 200 : "house_medium".equals(t) ? 500 : 0);
        for (int n = 0; n < wanted.size(); n++) {
            SaleSigns.Wanted w = wanted.get(n);
            eq(n + 2, w.index());
            eq(draw.get(w.index()), w.forSale());
            GeneratedVillages.Built b = e.buildings.get(w.index());
            eq("house_small".equals(b.type()) ? 200 : 500, w.price());
            SaleSign s = assets.saleSign(b.prefab());
            Vector3i expected = b.rotation().rotateYaw(s.cell(), new Vector3i()).add(new Vector3i(b.x(), b.y(), b.z()));
            eq(expected, w.cell());
            eq((s.rotation() + b.rotation().ordinal()) % 4, w.rotation());
        }
        check(draw.cardinality() >= 1 && draw.cardinality() < 6, "the draw keeps at least one house each way");
        eq(0, SaleSigns.wanted(e, new VillageAssets.Loaded(assets.catalog(), assets.templates(), List.of())).size());
    }

    static void ownerSignsPersists() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry a = r.add("w", 1, 2, 5L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        GeneratedVillages.Entry b = r.add("w", 3, 4, 6L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {30, 40}));
        check(r.ownerSigns(a).isEmpty(), "nothing handled by default");
        r.markOwnerSigns(b, List.of(2, 5));
        r.load(tmp);
        List<GeneratedVillages.Entry> back = r.entries("w");
        eq(2, back.size());
        check(r.ownerSigns(back.get(0)).isEmpty(), "an entry saved without the key reads nothing handled");
        java.util.BitSet h = r.ownerSigns(back.get(1));
        eq(2, h.cardinality());
        check(h.get(2) && h.get(5) && !h.get(3), "the handled indexes are read back");
        h.set(3);
        check(!r.ownerSigns(back.get(1)).get(3), "the copy is detached");
    }

    static void ownerSignsTrackingMigrates() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry e = saleVillage();
        GeneratedVillages.Entry saved = r.add("w", 7, 8, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        for (GeneratedVillages.Built b : e.buildings) {
            r.addBuilt(saved, b);
        }
        JsonFiles.flush();
        Path file = tmp.resolve("generated-villages.json");
        String json = Files.readString(file);
        check(!json.contains("ownerSigns"), "nothing handled is not written");
        // the formats of the previous lot: a handled list and the whole-settlement flag
        Files.writeString(file, json.replaceFirst("\"world\"", "\"saleHandled\": [1, 2], \"saleSigns\": true, \"world\""));
        r.load(tmp);
        GeneratedVillages.Entry back = r.entries("w").get(0);
        eq(e.buildings.size(), back.buildings.size());
        check(r.ownerSigns(back).isEmpty(), "houses handled by the previous lot are not recorded as handled");
        eq(back.buildings.size(), r.legacyHandled(back).cardinality());
        r.markOwnerSigns(back, List.of(3));
        JsonFiles.flush();
        String after = Files.readString(file);
        check(!after.contains("saleHandled") && !after.contains("saleSigns"), "the old keys are dropped: " + after);
        check(after.contains("ownerSigns"), "the new key is written");
        r.load(tmp);
        java.util.BitSet h = r.ownerSigns(r.entries("w").get(0));
        eq(1, h.cardinality());
        check(h.get(3), "ownerSigns survives a round trip");
    }

    static void legacyHandledHouses() {
        VillageAssets.Loaded assets = shippedAssets();
        GeneratedVillages.Entry e = saleVillage();
        List<SaleSigns.Wanted> wanted = SaleSigns.wanted(e, assets);
        java.util.BitSet legacy = new java.util.BitSet();
        legacy.set(0, e.buildings.size());
        java.util.BitSet handled = new java.util.BitSet();
        List<Integer> adopted = SaleSigns.adopted(wanted, handled, legacy);
        for (SaleSigns.Wanted w : wanted) {
            eq(w.forSale(), adopted.contains(w.index()));
            if (w.forSale()) {
                // a house bought under the previous format: its cell is empty and nothing is placed
                eq(SaleSigns.Action.PLACE_SALE, SaleSigns.action(true, null));
            } else {
                eq(SaleSigns.Action.PLACE_VILLAGER, SaleSigns.action(false, "Orbis_Village_Sign_For_Sale"));
            }
        }
        check(!adopted.isEmpty(), "a house for sale is adopted");
        for (int i : adopted) handled.set(i);
        eq(0, SaleSigns.adopted(wanted, handled, legacy).size());
        List<SaleSigns.Wanted> left = SaleSigns.remaining(wanted, handled);
        check(left.stream().noneMatch(SaleSigns.Wanted::forSale), "adopted houses end up handled");
        check(!left.isEmpty(), "villager houses are still processed");
        eq(0, SaleSigns.adopted(wanted, new java.util.BitSet(), new java.util.BitSet()).size());
    }

    static void everyPricedHouseIsDeclared() {
        VillageAssets.Loaded assets = shippedAssets();
        GeneratedVillages.Entry e = saleVillage();
        List<SaleSigns.Wanted> wanted = SaleSigns.wanted(e, assets);
        com.keepkoolz.orbishorizon.api.GeneratedSettlement g = SettlementLocks.of(e, assets);
        eq(7, g.buildings().size());
        int sales = 0;
        int residents = 0;
        for (SaleSigns.Wanted w : wanted) {
            GeneratedVillages.Built eb = e.buildings.get(w.index());
            com.keepkoolz.orbishorizon.api.GeneratedSettlement.Building b = null;
            for (var cand : g.buildings()) {
                if (cand.prefab().equals(eb.prefab()) && cand.x() == eb.x() && cand.z() == eb.z()) b = cand;
            }
            check(b != null && b.sale() != null, "a sale for priced house " + w.index());
            eq(w.price(), b.sale().price());
            eq(w.cell().x, b.sale().x());
            eq(w.cell().z, b.sale().z());
            eq(!w.forSale(), b.sale().resident());
            if (w.forSale()) sales++; else residents++;
        }
        eq(6, wanted.size());
        check(sales >= 1 && residents >= 1, "both kinds present: " + sales + "/" + residents);
        for (var b : g.buildings()) {
            if (b.prefab().contains("Tavern")) check(b.sale() == null, "no sale for the tavern");
        }
    }

    static void handledHousesAreNeverActedOnAgain() {
        VillageAssets.Loaded assets = shippedAssets();
        GeneratedVillages.Entry e = saleVillage();
        List<SaleSigns.Wanted> wanted = SaleSigns.wanted(e, assets);
        SaleSigns.Wanted forSale = wanted.stream().filter(SaleSigns.Wanted::forSale).findFirst().get();
        // its cell is empty (the sign was taken away by a purchase) and the draw still says for sale: the action alone would place it
        eq(SaleSigns.Action.PLACE_SALE, SaleSigns.action(forSale.forSale(), null));
        java.util.BitSet handled = new java.util.BitSet();
        eq(wanted.size(), SaleSigns.remaining(wanted, handled).size());
        handled.set(forSale.index());
        List<SaleSigns.Wanted> left = SaleSigns.remaining(wanted, handled);
        eq(wanted.size() - 1, left.size());
        check(left.stream().noneMatch(w -> w.index() == forSale.index()), "a handled index is left out");
        for (SaleSigns.Wanted w : wanted) {
            handled.set(w.index());
        }
        eq(0, SaleSigns.remaining(wanted, handled).size());
    }

    static void singleLockSettlement() {
        VillageAssets.Loaded assets = shippedAssets();
        GeneratedVillages.Entry e = saleVillage();
        e.state = GeneratedVillages.State.PLANNED;
        eq(0, SettlementLocks.single(e, assets).size());
        e.state = GeneratedVillages.State.BUILT;
        eq(1, SettlementLocks.single(e, assets).size());
        eq(1, SettlementLocks.lockable(List.of(e)).size());
    }

    private static String signPrefab(int signs) {
        StringBuilder add = new StringBuilder();
        for (int i = 0; i < signs; i++) {
            add.append(",{\"x\": ").append(i).append(", \"y\": 2, \"z\": 1, \"name\": \"Orbis_Village_Sign_For_Sale\", \"rotation\": 2}");
        }
        String json = prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[0][]);
        return json.substring(0, json.length() - 2) + add + "]}";
    }

    static void saleTypeWithoutSignIsDropped() {
        String catalog = "{\"types\":[{\"id\":\"house_small\",\"category\":\"RESIDENTIAL\",\"salePrice\":200,\"variants\":["
                + "{\"prefab\":\"S/None\",\"zones\":[]},{\"prefab\":\"S/Two\",\"zones\":[]},{\"prefab\":\"S/One\",\"zones\":[]}],"
                + "\"hamlet\":{\"min\":0,\"max\":1,\"chance\":1},\"village\":{\"min\":0,\"max\":1,\"chance\":1}},"
                + "{\"id\":\"house_medium\",\"category\":\"RESIDENTIAL\",\"variants\":[{\"prefab\":\"S/Free\",\"zones\":[]}],"
                + "\"hamlet\":{\"min\":0,\"max\":1,\"chance\":1},\"village\":{\"min\":0,\"max\":1,\"chance\":1}}],\"biomes\":[],\"styles\":{}}";
        VillageAssets.Loaded l = VillageAssets.resolve(VillageCatalog.parse(catalog),
                p -> p.equals("S/None") || p.equals("S/Free") ? signPrefab(0) : p.equals("S/Two") ? signPrefab(2) : signPrefab(1));
        eq(1, l.catalog().types().get(0).variants().size());
        eq("S/One", l.catalog().types().get(0).variants().get(0).prefab());
        eq(1, l.catalog().types().get(1).variants().size());
        eq(2, l.warnings().size());
        check(l.warnings().get(0).contains("S/None") && l.warnings().get(1).contains("S/Two"), "one warning per dropped variant: " + l.warnings());
        check(l.saleSign("S/One") != null, "sign of the kept variant");
        check(l.saleSign("S/Free") == null, "no sign for a type without a price");
        check(l.saleSign("S/None") == null, "no sign for a dropped variant");
    }

    static void saleSignOfLoadedHouse() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        });
        for (String name : HOUSE_PREFABS) {
            check(l.saleSign("Village/" + name + ".prefab.json") != null, "sign of " + name);
        }
        check(l.saleSign("Village/Tavern/Tavern_001.prefab.json") == null, "no sign for a tavern");
    }

    static void saleDrawRules() {
        java.util.function.ToIntFunction<String> price = t -> t.startsWith("house") ? 200 : 0;
        eq(true, SaleDraw.forSale(List.of("station", "house_small"), new long[] {1, 2}, price).get(1));
        SplittableRandom rnd = new SplittableRandom(7);
        long sold = 0;
        long houses = 0;
        for (int n = 2; n <= 12; n++) {
            for (int k = 0; k < 10000; k++) {
                List<String> types = new java.util.ArrayList<>();
                types.add("station");
                types.add("tavern");
                long[] seeds = new long[n + 2];
                for (int i = 0; i < n; i++) {
                    types.add(i % 2 == 0 ? "house_small" : "house_medium");
                }
                for (int i = 0; i < seeds.length; i++) {
                    seeds[i] = rnd.nextLong();
                }
                java.util.BitSet bits = SaleDraw.forSale(types, seeds, price);
                check(!bits.get(0) && !bits.get(1), "a type without a price is for sale");
                int count = bits.cardinality();
                check(count >= 1, "no house for sale with " + n + " houses");
                check(count < n, "every house for sale with " + n + " houses");
                eq(bits, SaleDraw.forSale(types, seeds, price));
                if (n == 9) {
                    sold += count;
                    houses += n;
                }
            }
        }
        double ratio = sold / (double) houses;
        check(ratio > 0.30 && ratio < 0.40, "mean share " + ratio);
    }

    static void catalogRejectsBadRule() {
        try {
            VillageCatalog.parse("{\"types\":[{\"id\":\"x\",\"category\":\"PUBLIC\",\"variants\":[],\"hamlet\":{\"min\":3,\"max\":1,\"chance\":1},\"village\":{\"min\":0,\"max\":1,\"chance\":1}}],\"biomes\":[],\"styles\":{}}");
            check(false, "min > max accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    static void catalogDropsMissingVariant() {
        VillageCatalog c = VillageCatalog.parse(testCatalog("house_small", "Village/House_Small/A", "Village/House_Small/Missing"));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> p.endsWith("/A") ? prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[0][]) : null);
        eq(1, l.catalog().types().get(0).variants().size());
        eq(1, l.warnings().size());
        check(l.templates().containsKey("Village/House_Small/A"), "template kept");
    }

    static void stationNeedsQuayAndOneNpc() {
        String ok = padPrefab(new int[][] {{4, 0, 4}}, new int[][] {{1, 1, 2}});
        String noQuay = prefabJson(9, 4, 10, new int[] {4, 1, 10}, new int[][] {{1, 1, 2}});
        String twoNpc = padPrefab(new int[][] {{4, 0, 4}}, new int[][] {{1, 1, 2}, {1, 1, 3}});
        VillageCatalog c = VillageCatalog.parse(testCatalog("station", "S/Ok", "S/NoQuay", "S/TwoNpc"));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> p.equals("S/Ok") ? ok : p.equals("S/NoQuay") ? noQuay : twoNpc);
        eq(1, l.catalog().types().get(0).variants().size());
        eq(2, l.warnings().size());
    }

    static void catalogDropsInvalidPrefab() {
        VillageCatalog c = VillageCatalog.parse(testCatalog("house_small", "Village/House_Small/A"));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> prefabJson(5, 4, 6, null, new int[0][]));
        eq(0, l.catalog().types().get(0).variants().size());
        eq(1, l.warnings().size());
        check(l.templates().isEmpty(), "no template");
    }

    static void sitePrefersBiomeCore() {
        List<int[]> s = VillageSites.find(1L, 0, 0, biomeProbe(x -> x >= 0 && x < 1024 ? "Tile.Plains_Shire" : "Tile.Forest_Fir", (x, z) -> 120),
                Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of());
        check(!s.isEmpty(), "site found");
        check(s.get(0)[0] >= 256 && s.get(0)[0] <= 768, "main site away from the forest edge: " + s.get(0)[0]);
    }

    static void siteRefusesRelief() {
        check(VillageSites.find(1L, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120 + (x / 8) % 12), Set.of("Plains_Shire"),
                VillageSites.VILLAGE_RADIUS, List.of()).isEmpty(), "relief of 11 refused");
    }

    static void siteKeepsSpacing() {
        List<int[]> s = VillageSites.find(1L, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), Set.of("Plains_Shire"),
                VillageSites.VILLAGE_RADIUS, List.of(new int[] {768, 768}));
        check(!s.isEmpty(), "sites found");
        for (int[] p : s) {
            check(Math.hypot(p[0] - 768, p[1] - 768) >= VillageSites.SETTLEMENT_SPACING, "400 blocks kept");
        }
    }

    static void siteCountsProbeCalls() {
        int[] calls = {0};
        com.keepkoolz.orbishorizon.api.TerrainProbe inner = biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
        com.keepkoolz.orbishorizon.api.TerrainProbe p = new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) { return inner.height(x, z); }
            public String zone(int x, int z) { return inner.zone(x, z); }
            public String biome(int x, int z) { calls[0]++; return inner.biome(x, z); }
        };
        VillageSites.find(1L, 0, 0, p, Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of());
        check(calls[0] <= 576, "biome grid only: " + calls[0]);
    }

    static void siteTriesAtMostTwentyFourCandidates() {
        int[] calls = {0};
        com.keepkoolz.orbishorizon.api.TerrainProbe p = new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) { calls[0]++; return ((x / 8) + (z / 8)) % 2 == 0 ? 120 : 140; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { return "Plains_Shire"; }
        };
        check(VillageSites.find(1L, 0, 0, p, Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of()).isEmpty(), "none flat");
        eq(24, VillageSites.MAX_TRIED);
        check(calls[0] > 0 && calls[0] <= 24 * 4, "flatness reads of at most 24 candidates: " + calls[0]);
    }

    /** A probe with the given biome by x and height by (x, z); the zone is a land zone. */
    static com.keepkoolz.orbishorizon.api.TerrainProbe biomeProbe(java.util.function.IntFunction<String> biome, java.util.function.BiFunction<Integer, Integer, Integer> height) {
        return new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) { return height.apply(x, z); }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { return biome.apply(x); }
        };
    }

    static void compositionRules() throws Exception {
        VillageCatalog c = shippedCatalogWithTestVariants();
        boolean reachedSixHouses = false;
        for (long s = 0; s < 500; s++) {
            List<VillageComposition.Pick> v = VillageComposition.draw(new SplittableRandom(s), c, true, "Zone1_Tier1");
            List<VillageComposition.Pick> h = VillageComposition.draw(new SplittableRandom(s), c, false, "Zone1_Tier1");
            eq(1L, v.stream().filter(p -> p.type().equals("station")).count());
            eq(1L, v.stream().filter(p -> p.type().equals("tavern") || p.type().equals("inn")).count());
            eq(0L, h.stream().filter(p -> p.type().equals("station") || p.type().equals("inn")).count());
            long houses = v.stream().filter(p -> p.category() == VillageCatalog.Category.RESIDENTIAL).count();
            for (List<VillageComposition.Pick> list : List.of(v, h)) {
                for (VillageComposition.Pick p : list) {
                    if (p.category() == VillageCatalog.Category.PUBLIC) {
                        eq(1L, list.stream().filter(q -> q.type().equals(p.type())).count());
                    }
                }
            }
            if (houses >= 6) {
                reachedSixHouses = true;
                check(v.stream().anyMatch(p -> p.type().equals("inn")), "inn preferred from 6 houses");
            }
            eq("station", v.get(0).type());
        }
        check(reachedSixHouses, "some seed reached 6 houses");
    }

    static void compositionGroupSkipsUnavailableMember() {
        VillageCatalog.Rule once = new VillageCatalog.Rule(1, 1, 1);
        VillageCatalog.Rule few = new VillageCatalog.Rule(1, 2, 1);
        VillageCatalog c = new VillageCatalog(List.of(
                new VillageCatalog.BuildingType("tavern", VillageCatalog.Category.PUBLIC, List.of(variant("T", Set.of("Zone3"))), once, once, "inn", 0, false),
                new VillageCatalog.BuildingType("inn", VillageCatalog.Category.PUBLIC, List.of(variant("I", Set.of())), once, once, "inn", 6, false),
                new VillageCatalog.BuildingType("house_small", VillageCatalog.Category.RESIDENTIAL, List.of(variant("H", Set.of())), few, few, "", 0, false)),
                Set.of(), java.util.Map.of());
        for (long s = 0; s < 50; s++) {
            List<String> types = VillageComposition.draw(new SplittableRandom(s), c, true, "Zone1_Tier1").stream().map(VillageComposition.Pick::type).toList();
            check(types.contains("inn") && !types.contains("tavern"), "inn when tavern is not drawable in the zone");
        }
    }

    static void compositionPrefersZoneVariant() {
        VillageCatalog c = catalogWithVariants("house_small", variant("A", Set.of()), variant("Snow", Set.of("Zone3")));
        List<VillageComposition.Pick> small = VillageComposition.draw(new SplittableRandom(1), c, false, "Zone3_Tier2").stream()
                .filter(p -> p.type().equals("house_small")).toList();
        check(!small.isEmpty(), "houses drawn");
        check(small.stream().allMatch(p -> p.prefab().endsWith("Snow")), "zone variant first");
    }

    static void compositionSkipsTypeWithoutVariant() {
        VillageCatalog c = catalogWithVariants("house_small");
        eq(0, VillageComposition.draw(new SplittableRandom(1), c, false, "Zone1_Tier1").size());
    }

    // ---- plan ----

    static void planDeterministic() throws Exception {
        for (String layout : LAYOUTS) {
            eq(plan(42L, layout), plan(42L, layout));
            eq(plan(43L, layout), plan(43L, layout));
        }
    }

    static void planNoOverlap() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p == null) {
                    continue;
                }
                for (int i = 0; i < p.buildings().size(); i++) {
                    for (int j = i + 1; j < p.buildings().size(); j++) {
                        check(!overlap(p.buildings().get(i), p.buildings().get(j)), "buildings overlap, seed " + s + " " + layout);
                    }
                }
                for (VillagePlan.RoadCell r : p.roads()) {
                    check(p.buildings().stream().noneMatch(b -> inside(b, r.x(), r.z()) && !(b.anchorX() == r.x() && b.anchorZ() == r.z())), "road in a building, seed " + s + " " + layout);
                }
            }
        }
    }

    static void planAnchorsReachStreet() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p != null) {
                    check(allAnchorsConnected(p), "anchor not connected, seed " + s + " " + layout);
                }
            }
        }
    }

    static void planNotAligned() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p != null && p.buildings().size() >= 4) {
                    check(!collinear(p) && distinctRotations(p) >= 2, "aligned village, seed " + s + " " + layout);
                }
            }
        }
    }

    static void planVillageHasStation() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p != null && p.village()) {
                    check(p.buildings().stream().anyMatch(b -> b.type().equals("station")), "village without station, seed " + s + " " + layout);
                }
            }
        }
    }

    static void planStationTooBigBecomesHamlet() throws Exception {
        VillagePlan p = planWithStationSize(400, 400, 7L);
        check(p == null || !p.village(), "a station without room turns the village into a hamlet");
    }

    static void planBoundsAndChunks() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 40; s++) {
                VillagePlan p = plan(s, layout);
                if (p == null) {
                    continue;
                }
                for (VillagePlan.Placed b : p.buildings()) {
                    check(b.minX() - VillagePlan.MARGIN >= p.minX() && b.maxX() + VillagePlan.MARGIN <= p.maxX() && b.minZ() - VillagePlan.MARGIN >= p.minZ() && b.maxZ() + VillagePlan.MARGIN <= p.maxZ(), "bounds keep the margin, seed " + s + " " + layout);
                }
                for (VillagePlan.RoadCell r : p.roads()) {
                    check(r.x() - VillagePlan.MARGIN >= p.minX() && r.x() + VillagePlan.MARGIN <= p.maxX() && r.z() - VillagePlan.MARGIN >= p.minZ() && r.z() + VillagePlan.MARGIN <= p.maxZ(), "bounds keep the margin around roads, seed " + s + " " + layout);
                }
                long[] first = p.chunks().get(0);
                eq(Math.floorDiv(p.minX(), 32), (int) first[0]);
                eq(Math.floorDiv(p.minZ(), 32), (int) first[1]);
                eq((Math.floorDiv(p.maxX(), 32) - Math.floorDiv(p.minX(), 32) + 1) * (Math.floorDiv(p.maxZ(), 32) - Math.floorDiv(p.minZ(), 32) + 1), p.chunks().size());
            }
        }
    }

    static void planPlacesMostBuildings() throws Exception {
        for (String layout : LAYOUTS) {
            int villages = 0, planned = 0, stations = 0;
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p != null) {
                    planned++;
                    if (p.village()) {
                        villages++;
                    }
                }
            }
            check(planned >= 150, "most sites give a plan, got " + planned);
            check(villages >= 60, "many villages keep their station, got " + villages);
        }
    }

    static void planExtentWithinSite() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p == null) {
                    continue;
                }
                double limit = (p.village() ? VillageSites.VILLAGE_RADIUS : VillageSites.HAMLET_RADIUS) + 8;
                for (VillagePlan.Placed b : p.buildings()) {
                    for (int[] c : new int[][] {{b.minX(), b.minZ()}, {b.minX(), b.maxZ()}, {b.maxX(), b.minZ()}, {b.maxX(), b.maxZ()}}) {
                        check(Math.hypot(c[0] - 768, c[1] - 768) <= limit, "building outside the checked area, seed " + s + " " + layout);
                    }
                }
                for (VillagePlan.RoadCell r : p.roads()) {
                    check(Math.hypot(r.x() - 768, r.z() - 768) <= limit, "road outside the checked area, seed " + s + " " + layout);
                }
            }
        }
    }

    static void planRoadsOneNetwork() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p == null) {
                    continue;
                }
                java.util.Set<Long> cells = new java.util.HashSet<>();
                for (VillagePlan.RoadCell r : p.roads()) {
                    cells.add(key(r.x(), r.z()));
                }
                check(!p.roads().isEmpty(), "a plan has roads, seed " + s + " " + layout);
                VillagePlan.RoadCell f = p.roads().get(0);
                java.util.Set<Long> seen = new java.util.HashSet<>(List.of(key(f.x(), f.z())));
                java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>(List.of(new int[] {f.x(), f.z()}));
                while (!q.isEmpty()) {
                    int[] c = q.poll();
                    for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        if (cells.contains(key(c[0] + d[0], c[1] + d[1])) && seen.add(key(c[0] + d[0], c[1] + d[1]))) {
                            q.add(new int[] {c[0] + d[0], c[1] + d[1]});
                        }
                    }
                }
                eq(cells.size(), seen.size());
            }
        }
    }


    // ---- density ----

    /** Plan metrics over seeds: neighbour gaps, bounding radius, road per building. */
    record Density(int plans, double gap, double radius, double radiusPerBuilding, double roadsPerBuilding, double radius11, int count11, double centroid) {
    }

    static Density density(java.util.function.LongFunction<VillagePlan> planner, boolean villagesOnly) {
        int plans = 0, n11 = 0;
        double gap = 0, radius = 0, perB = 0, roads = 0, r11 = 0, centroid = 0;
        for (long s = 0; s < 200; s++) {
            VillagePlan p = planner.apply(s);
            if (p == null || villagesOnly && !p.village()) {
                continue;
            }
            plans++;
            double g = 0, r = 0;
            for (VillagePlan.Placed a : p.buildings()) {
                int best = Integer.MAX_VALUE;
                for (VillagePlan.Placed b : p.buildings()) {
                    if (a != b) {
                        int dx = Math.max(0, Math.max(a.minX() - b.maxX(), b.minX() - a.maxX()));
                        int dz = Math.max(0, Math.max(a.minZ() - b.maxZ(), b.minZ() - a.maxZ()));
                        best = Math.min(best, Math.max(dx, dz));
                    }
                }
                g += best == Integer.MAX_VALUE ? 0 : best;
                for (int[] c : new int[][] {{a.minX(), a.minZ()}, {a.minX(), a.maxZ()}, {a.maxX(), a.minZ()}, {a.maxX(), a.maxZ()}}) {
                    r = Math.max(r, Math.hypot(c[0] - 768, c[1] - 768));
                }
            }
            double cx = 0, cz = 0;
            for (VillagePlan.Placed a : p.buildings()) {
                cx += (a.minX() + a.maxX()) / 2.0 - 768;
                cz += (a.minZ() + a.maxZ()) / 2.0 - 768;
            }
            centroid += Math.hypot(cx, cz) / p.buildings().size();
            gap += g / p.buildings().size();
            radius += r;
            perB += r / p.buildings().size();
            roads += (double) p.roads().size() / p.buildings().size();
            if (p.buildings().size() >= 10 && p.buildings().size() <= 12) {
                n11++;
                r11 += r;
            }
        }
        return new Density(plans, gap / plans, radius / plans, perB / plans, roads / plans, n11 == 0 ? 0 : r11 / n11, n11, centroid / plans);
    }

    /** Averages of the first planner with 3 to 6 block gaps over the same 200 seeds and shipped prefabs (neighbour gap, bounding radius). */
    private static final double BEFORE_VILLAGE_GAP = 13.1, BEFORE_VILLAGE_RADIUS = 87.2, BEFORE_HAMLET_GAP = 12.5, BEFORE_HAMLET_RADIUS = 48.5;

    /**
     * Over 200 seeds with the shipped prefabs, villages and hamlets are packed clearly tighter than the reference averages above: the gap to the nearest neighbour at most 80 percent of it and the bounding radius at most 90 percent. Prints the figures
     * and the plan time per call.
     */
    static void planIsDenserThanBefore() throws Exception {
        Map<String, BuildingTemplate> shipped = shippedTemplates();
        VillagePlanner.plan(1, 1, 1, 768, 768, true, "Zone1_Tier1", catalogWithLayout("streets"), shipped);
        for (String layout : LAYOUTS) {
            VillageCatalog catalog = catalogWithLayout(layout);
            for (boolean villages : new boolean[] {true, false}) {
                long t0 = System.nanoTime();
                Density d = density(s -> VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, villages, "Zone1_Tier1", catalog, shipped), villages);
                double ms = (System.nanoTime() - t0) / 1e6 / 200;
                System.out.printf("density %s %s: centroid %.1f from the square, gap %.1f, radius %.1f, radius with 10 to 12 buildings %.1f (%d plans), road cells per building %.0f, %.1f ms per plan%n",
                        layout, villages ? "villages" : "hamlets", d.centroid(), d.gap(), d.radius(), d.radius11(), d.count11(), d.roadsPerBuilding(), ms);
                check(d.gap() <= 0.8 * (villages ? BEFORE_VILLAGE_GAP : BEFORE_HAMLET_GAP), layout + " gap " + d.gap());
                check(d.radius() <= 0.9 * (villages ? BEFORE_VILLAGE_RADIUS : BEFORE_HAMLET_RADIUS), layout + " radius " + d.radius());
                check(ms < 50, layout + " plan time " + ms);
                check(d.centroid() <= 10, layout + " centroid " + d.centroid());
            }
        }
    }

    /** Bounded breadth-first distances over road cells (4 neighbours) from a start cell. */
    private static Map<Long, Integer> roadDistances(Set<Long> roads, long start) {
        Map<Long, Integer> dist = new java.util.HashMap<>();
        java.util.ArrayDeque<Long> q = new java.util.ArrayDeque<>();
        dist.put(start, 0);
        q.add(start);
        while (!q.isEmpty()) {
            long c = q.poll();
            int x = (int) (c >> 32), z = (int) c;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                long k = key(x + d[0], z + d[1]);
                if (roads.contains(k) && !dist.containsKey(k)) {
                    dist.put(k, dist.get(c) + 1);
                    q.add(k);
                }
            }
        }
        return dist;
    }

    /**
     * No dead roads: every road cell outside the square lies within 16 cells of a cheapest way from a building or from the end of the
     * entrance street to the square, that is d(building, cell) + d(cell, square) is at most the way length plus 32 (the way is weighted to follow the street centre, so it can be a little longer than the shortest one). The roads are
     * one network and it reaches every anchor.
     */
    static void planHasNoDeadRoads() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlanner.Planned planned = VillagePlanner.planned(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", catalogWithLayout(layout), templates(21, 21));
                if (planned == null) {
                    continue;
                }
                VillagePlan p = planned.plan();
                Set<Long> roads = new java.util.HashSet<>();
                for (VillagePlan.RoadCell r : p.roads()) {
                    roads.add(key(r.x(), r.z()));
                }
                long square = -1;
                long bestD = Long.MAX_VALUE;
                for (long k : roads) {
                    long dx = (int) (k >> 32) - 768, dz = (int) k - 768;
                    if (dx * dx + dz * dz < bestD) {
                        bestD = dx * dx + dz * dz;
                        square = k;
                    }
                }
                Map<Long, Integer> toSquare = roadDistances(roads, square);
                eq(roads.size(), toSquare.size());
                long far = key(planned.entryX(), planned.entryZ());
                check(roads.contains(far), "the entrance street ends on a road cell, seed " + s + " " + layout);
                List<Map<Long, Integer>> from = new java.util.ArrayList<>();
                List<Integer> length = new java.util.ArrayList<>();
                List<Long> starts = new java.util.ArrayList<>();
                Map<String, BuildingTemplate> boxes = templates(21, 21);
                for (VillagePlan.Placed b : p.buildings()) {
                    starts.add(key(b.anchorX(), b.anchorZ()));
                    // the road kept in front of the facade also serves the building
                    BuildingTemplate.Side f = boxes.get(b.prefab()).street().rotated(b.rotation());
                    for (int a = (f.dx() != 0 ? b.minZ() : b.minX()) - 2; a <= (f.dx() != 0 ? b.maxZ() : b.maxX()) + 2; a++) {
                        int x = f.dx() > 0 ? b.maxX() : f.dx() < 0 ? b.minX() : a, z = f.dz() > 0 ? b.maxZ() : f.dz() < 0 ? b.minZ() : a;
                        for (int step = 1; step <= 14; step++) {
                            long k = key(x + f.dx() * step, z + f.dz() * step);
                            if (roads.contains(k)) {
                                starts.add(k);
                                break;
                            }
                        }
                    }
                }
                starts.add(far);
                for (long st : starts) {
                    check(roads.contains(st), "a start is a road cell, seed " + s + " " + layout);
                    from.add(roadDistances(roads, st));
                    length.add(toSquare.get(st));
                }
                for (long k : roads) {
                    long dx = (int) (k >> 32) - 768, dz = (int) k - 768;
                    if (dx * dx + dz * dz <= 11 * 11) {
                        continue;
                    }
                    boolean near = false;
                    for (int i = 0; i < from.size() && !near; i++) {
                        near = from.get(i).get(k) + toSquare.get(k) <= length.get(i) + 32;
                    }
                    check(near, "dead road cell " + (int) (k >> 32) + "," + (int) k + ", seed " + s + " " + layout);
                }
            }
        }
    }

    /** A hamlet has no closed road loop: no part of the ground, bigger than a square around a well, is walled in by roads. */
    static void hamletHasNoLoop() throws Exception {
        int hamlets = 0;
        for (long s = 0; s < 200; s++) {
            VillagePlan p = VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, false, "Zone1_Tier1", catalogWithLayout("streets"), templates(21, 21));
            if (p == null) {
                continue;
            }
            hamlets++;
            Set<Long> roads = new java.util.HashSet<>();
            for (VillagePlan.RoadCell r : p.roads()) {
                roads.add(key(r.x(), r.z()));
            }
            int x0 = p.minX() - 1, x1 = p.maxX() + 1, z0 = p.minZ() - 1, z1 = p.maxZ() + 1;
            Set<Long> outside = new java.util.HashSet<>();
            java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
            q.add(new int[] {x0, z0});
            outside.add(key(x0, z0));
            while (!q.isEmpty()) {
                int[] c = q.poll();
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int x = c[0] + d[0], z = c[1] + d[1];
                    if (x >= x0 && x <= x1 && z >= z0 && z <= z1 && !roads.contains(key(x, z)) && outside.add(key(x, z))) {
                        q.add(new int[] {x, z});
                    }
                }
            }
            int walled = (x1 - x0 + 1) * (z1 - z0 + 1) - outside.size() - roads.size();
            check(walled <= 120, "hamlet ring, seed " + s + ": " + walled + " cells walled in by roads");
        }
        check(hamlets > 100, "hamlets are planned: " + hamlets);
    }

    /** In a village with 6 or more houses, two houses face each other across a street (their doors turned to each other). */
    static void villageHousesStandOnBothSides() throws Exception {
        Map<String, BuildingTemplate> templates = templates(21, 21);
        for (String layout : LAYOUTS) {
            int villages = 0, both = 0;
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout);
                if (p == null || !p.village()) {
                    continue;
                }
                List<VillagePlan.Placed> houses = p.buildings().stream().filter(b -> b.type().startsWith("house")).toList();
                if (houses.size() < 6) {
                    continue;
                }
                villages++;
                boolean found = false;
                for (int i = 0; i < houses.size() && !found; i++) {
                    for (int j = i + 1; j < houses.size() && !found; j++) {
                        found = facingAcross(houses.get(i), houses.get(j), templates);
                    }
                }
                both += found ? 1 : 0;
            }
            System.out.println("villages with houses on both sides of a street, " + layout + ": " + both + " of " + villages);
            check(villages >= 20, layout + " villages with 6 houses: " + villages);
            check(both >= villages * 0.95, layout + " houses on both sides: " + both + " of " + villages);
        }
    }

    /**
     * Whether two buildings face each other: each one has the other in front of its door (doors not turned the same way, which
     * happens when they stand on the two sides of a street), the facades 6 to 40 blocks apart and at most 30 blocks out of line.
     */
    private static boolean facingAcross(VillagePlan.Placed a, VillagePlan.Placed b, Map<String, BuildingTemplate> templates) {
        BuildingTemplate.Side fa = templates.get(a.prefab()).street().rotated(a.rotation());
        BuildingTemplate.Side fb = templates.get(b.prefab()).street().rotated(b.rotation());
        if (fa == fb) {
            return false;
        }
        int dx = b.anchorX() - a.anchorX(), dz = b.anchorZ() - a.anchorZ();
        int frontA = dx * fa.dx() + dz * fa.dz(), frontB = -dx * fb.dx() - dz * fb.dz();
        int lateral = Math.min(Math.abs(dx * fa.dz() - dz * fa.dx()), Math.abs(dx * fb.dz() - dz * fb.dx()));
        return frontA >= 6 && frontB >= 6 && frontA <= 40 && frontB <= 40 && lateral <= 30;
    }

    /** The catalog has no layout field any more: one that still has it is read, its field ignored. */
    static void catalogLayoutsFieldIsIgnored() throws Exception {
        String json = testCatalog("house_small", "H/A").replace("\"biomes\"", "\"layouts\":{\"streets\":2,\"rings\":0.5},\"biomes\"");
        VillageCatalog c = VillageCatalog.parse(json);
        eq(1, c.types().size());
        VillageCatalog bad = VillageCatalog.parse(testCatalog("house_small", "H/A").replace("\"biomes\"", "\"layouts\":[1],\"biomes\""));
        eq(1, bad.types().size());
        check(!Files.readString(Path.of("worldgen/Server/Villages/catalog.json")).contains("layouts"), "the shipped catalog has no layouts");
    }

    /** The template sets of the property tests: boxes, and the shipped prefabs for the types that have one. */
    static Map<String, BuildingTemplate> templateSet(boolean shipped) throws Exception {
        return shipped ? shippedTemplates() : templates(21, 21);
    }

    static VillagePlan plan(long s, String layout, boolean shipped) throws Exception {
        return VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", catalogWithLayout(layout), templateSet(shipped));
    }

    /**
     * With the shipped prefabs as well as boxes: no overlap, no road in a building, anchors connected, one road network without a
     * cell that is joined only by a corner.
     */
    static void planKeepsItsInvariantsWithShippedPrefabs() throws Exception {
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout, true);
                if (p == null) {
                    continue;
                }
                for (int i = 0; i < p.buildings().size(); i++) {
                    for (int j = i + 1; j < p.buildings().size(); j++) {
                        check(!overlap(p.buildings().get(i), p.buildings().get(j)), "buildings overlap, seed " + s + " " + layout);
                    }
                }
                check(allAnchorsConnected(p), "anchor not connected, seed " + s + " " + layout);
                Set<Long> cells = new java.util.HashSet<>();
                for (VillagePlan.RoadCell r : p.roads()) {
                    cells.add(key(r.x(), r.z()));
                }
                VillagePlan.RoadCell f = p.roads().get(0);
                eq(cells.size(), roadDistances(cells, key(f.x(), f.z())).size());
            }
        }
    }

    /**
     * Road in front of the facade: for each building, in at least 80 percent of the columns of its street facade (two columns past each end
     * included) a road cell lies within 14 blocks straight in front of it.
     */
    static void everyBuildingHasRoadInFrontOfItsFacade() throws Exception {
        for (boolean shipped : new boolean[] {false, true}) {
            Map<String, BuildingTemplate> templates = templateSet(shipped);
            for (String layout : LAYOUTS) {
                int buildings = 0, covered = 0;
                for (long s = 0; s < 200; s++) {
                    VillagePlan p = plan(s, layout, shipped);
                    if (p == null) {
                        continue;
                    }
                    Set<Long> roads = new java.util.HashSet<>();
                    for (VillagePlan.RoadCell r : p.roads()) {
                        roads.add(key(r.x(), r.z()));
                    }
                    for (VillagePlan.Placed b : p.buildings()) {
                        BuildingTemplate.Side f = templates.get(b.prefab()).street().rotated(b.rotation());
                        int total = 0, with = 0;
                        int from = f.dx() != 0 ? b.minZ() - 2 : b.minX() - 2, to = f.dx() != 0 ? b.maxZ() + 2 : b.maxX() + 2;
                        for (int a = from; a <= to; a++) {
                            int x = f.dx() > 0 ? b.maxX() : f.dx() < 0 ? b.minX() : a, z = f.dz() > 0 ? b.maxZ() : f.dz() < 0 ? b.minZ() : a;
                            total++;
                            for (int step = 1; step <= 14; step++) {
                                if (roads.contains(key(x + f.dx() * step, z + f.dz() * step))) {
                                    with++;
                                    break;
                                }
                            }
                        }
                        buildings++;
                        covered += with >= 0.8 * total ? 1 : 0;
                        check(with >= 0.8 * total, "facade without road: " + b.type() + " seed " + s + " " + layout + " (" + with + " of " + total + ")");
                    }
                }
                check(buildings > 500, "buildings measured: " + buildings);
            }
        }
    }

    /**
     * Every building's access junction lies on a painted road: its anchor is a road cell, the cells around the anchor reach a street
     * through road cells of the plan, and the first road cell straight in front of the anchor is within 14 blocks (no building stands
     * along a lane that was not painted).
     */
    static void everyAccessJunctionIsOnAPaintedRoad() throws Exception {
        Map<String, BuildingTemplate> templates = templateSet(true);
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout, true);
                if (p == null) {
                    continue;
                }
                check(allAnchorsConnected(p), "anchor connected to a street, seed " + s + " " + layout);
                Set<Long> roads = new java.util.HashSet<>();
                for (VillagePlan.RoadCell r : p.roads()) {
                    roads.add(key(r.x(), r.z()));
                }
                for (VillagePlan.Placed b : p.buildings()) {
                    BuildingTemplate.Side f = templates.get(b.prefab()).street().rotated(b.rotation());
                    boolean front = false;
                    for (int step = 1; step <= 14 && !front; step++) {
                        front = roads.contains(key(b.anchorX() + f.dx() * step, b.anchorZ() + f.dz() * step));
                    }
                    check(front || b.type().equals("fountain"), "road in front of the anchor, seed " + s + " " + layout + " " + b.type());
                }
            }
        }
    }

    // ---- recessed doors ----

    /**
     * A solid box of w x 4 x d blocks (x 0..w-1, z 0..d-1) without the cut-out x in cut[0]..cut[1], z in cut[2]..cut[3] (Empty cells),
     * plus the anchor and the extra blocks at the given cells with the parallel names. Later blocks replace earlier ones.
     */
    private static String boxWithRecess(int w, int d, int[] cut, int[] anchor, int[][] extraAt, String[] extraName) {
        StringBuilder b = new StringBuilder("{\"version\": 8, \"blockIdVersion\": 11, \"anchorX\": 0, \"anchorY\": 0, \"anchorZ\": 0, \"blocks\": [");
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < d; z++) {
                    boolean out = cut != null && x >= cut[0] && x <= cut[1] && z >= cut[2] && z <= cut[3];
                    b.append("{\"x\": ").append(x).append(", \"y\": ").append(y).append(", \"z\": ").append(z)
                            .append(", \"name\": \"").append(out ? "Empty" : "Rock_Stone").append("\"},");
                }
            }
        }
        marker(b, PrefabAnchors.ANCHOR_BLOCK, anchor);
        for (int i = 0; i < extraAt.length; i++) {
            marker(b, extraName[i], extraAt[i]);
        }
        b.setLength(b.length() - 1);
        return b.append("]}").toString();
    }

    /** A 12 x 9 block with an 8 x 3 recess open to the east, a two block high door at its back and the anchor in front of it. */
    private static String recessedPrefab() {
        return boxWithRecess(12, 9, new int[] {4, 11, 3, 5}, new int[] {4, 0, 4},
                new int[][] {{3, 0, 4}, {3, 1, 4}, {4, 0, 3}, {5, 0, 4}},
                new String[] {"*Furniture_Tavern_Door_State_Definitions_CloseDoorIn", "*Furniture_Tavern_Door_State_Definitions_CloseDoorIn",
                        "*Furniture_Village_Trapdoor_State_Definitions_OpenDoorOut", "Wood_Hardwood_Fence_Gate"});
    }

    static BuildingTemplate recessedTemplate(String name) {
        PrefabAnchors.Result r = PrefabAnchors.parse(name, recessedPrefab());
        check(r.error() == null, "recessed prefab parses: " + r.error());
        return r.template();
    }

    static void recessedDoorGivesTheStreetSide() {
        BuildingTemplate t = recessedTemplate("p");
        eq(BuildingTemplate.Side.EAST, t.street());
        eq(new Vector3i(4, 0, 4), t.anchor());
        eq(7, t.facadeInset());
        check(!t.solidAt(8, 4) && t.solidAt(2, 4) && t.solidAt(8, 0) && t.solidAt(8, 8), "the recess is open and its walls are solid");
        check(!t.solidAt(-1, 0) && !t.solidAt(12, 0), "outside the box is not solid");
    }

    static void doorWithAnchorDeepInsideWorks() {
        String json = boxWithRecess(13, 13, new int[] {6, 12, 6, 6}, new int[] {6, 0, 6}, new int[][] {{5, 0, 6}},
                new String[] {"Furniture_Village_Door_State_Definitions_CloseDoorOut"});
        PrefabAnchors.Result r = PrefabAnchors.parse("p", json);
        check(r.error() == null, "door and deep anchor: " + r.error());
        eq(BuildingTemplate.Side.EAST, r.template().street());
        eq(6, r.template().facadeInset());
    }

    static void doorAboveTheAnchorHeightCounts() {
        String json = boxWithRecess(13, 13, new int[] {6, 12, 6, 6}, new int[] {6, 0, 6}, new int[][] {{6, 1, 5}},
                new String[] {"Furniture_Village_Door_State_Definitions_CloseDoorOut"});
        eq(BuildingTemplate.Side.SOUTH, PrefabAnchors.parse("p", json).template().street());
    }

    static void disagreeingDoorsRefused() {
        String json = boxWithRecess(13, 13, null, new int[] {6, 0, 6}, new int[][] {{5, 0, 6}, {6, 0, 5}},
                new String[] {"Furniture_Village_Door_State_Definitions_CloseDoorOut", "Furniture_Village_Door_State_Definitions_CloseDoorOut"});
        PrefabAnchors.Result r = PrefabAnchors.parse("p", json);
        check(r.error() != null && r.error().contains("agree"), "doors that disagree: " + r.error());
    }

    static void trapdoorAndGateAreNotDoors() {
        String json = boxWithRecess(13, 13, new int[] {6, 12, 6, 6}, new int[] {6, 0, 6}, new int[][] {{5, 0, 6}, {7, 0, 6}},
                new String[] {"*Furniture_Village_Trapdoor_State_Definitions_OpenDoorOut", "Wood_Hardwood_Fence_Gate"});
        check(PrefabAnchors.parse("p", json).error() != null, "trapdoor and fence gate give no street side");
    }

    static void shippedPrefabsKeepTheirStreetSide() throws Exception {
        BuildingTemplate inn = PrefabAnchors.parse("Village/Inn/Inn_001", Files.readString(Path.of("worldgen/Server/Prefabs/Village/Inn/Inn_001.prefab.json"))).template();
        check(inn != null, "inn parses");
        eq(BuildingTemplate.Side.EAST, inn.street());
        eq(new Vector3i(-11, 0, -1), inn.anchor());
        eq(-23, inn.minX());
        eq(-2, inn.maxX());
        eq(9, inn.facadeInset());
        BuildingTemplate bakery = PrefabAnchors.parse("b", Files.readString(Path.of("worldgen/Server/Prefabs/Village/Bakery/Bakery_001.prefab.json"))).template();
        check(bakery != null, "bakery parses");
        eq(BuildingTemplate.Side.NORTH, bakery.street());
        BuildingTemplate small = PrefabAnchors.parse("h", Files.readString(Path.of("worldgen/Server/Prefabs/Village/House_Small/House_Small_001.prefab.json"))).template();
        check(small != null, "house parses");
        eq(BuildingTemplate.Side.WEST, small.street());
        PrefabAnchors.Result station = PrefabAnchors.parse("s", Files.readString(Path.of("worldgen/Server/Prefabs/Village/Station/Station_001.prefab.json")));
        check(station.template() != null, "station parses: " + station.error());
        eq(BuildingTemplate.Side.SOUTH, station.template().street());
    }


    static void recessWithOverhangAndGrassStaysWalkable() {
        String json = boxWithRecess(12, 9, new int[] {4, 11, 3, 5}, new int[] {4, 0, 4},
                new int[][] {{3, 0, 4}, {3, 1, 4}, {5, 3, 4}, {6, 3, 4}, {6, 5, 4}, {7, 0, 4}, {8, 0, 3}, {9, 1, 5}},
                new String[] {"*Furniture_Tavern_Door_State_Definitions_CloseDoorIn", "*Furniture_Tavern_Door_State_Definitions_CloseDoorIn",
                        "Wood_Hardwood_Roof_Hollow", "Wood_Hardwood_Roof_Hollow", "Wood_Hardwood_Planks", "Plant_Grass_Lush_Short",
                        "Plant_Grass_Lush_Short", "Plant_Flower_Common_Red"});
        PrefabAnchors.Result r = PrefabAnchors.parse("p", json);
        check(r.error() == null, "recess with overhang and grass: " + r.error());
        BuildingTemplate t = r.template();
        check(!t.solidAt(4, 4) && !t.solidAt(5, 4) && !t.solidAt(6, 4) && !t.solidAt(7, 4) && !t.solidAt(8, 3) && !t.solidAt(9, 5),
                "overhangs above the headroom and vegetation do not block");
    }

    static void boxedInAnchorIsDropped() {
        // a door and an anchor deep inside a solid box: no way out
        String json = boxWithRecess(13, 13, null, new int[] {6, 0, 6}, new int[][] {{5, 0, 6}},
                new String[] {"Furniture_Village_Door_State_Definitions_CloseDoorOut"});
        PrefabAnchors.Result r = PrefabAnchors.parse("Village/Boxed/Boxed_001", json);
        check(r.template() == null && r.error().contains("walkable") && r.error().contains("Village/Boxed/Boxed_001"), "boxed in: " + r.error());
        // a recess closed by a wall of blocks at head height one block above the anchor
        String wall = boxWithRecess(12, 9, new int[] {4, 11, 3, 5}, new int[] {4, 0, 4},
                new int[][] {{3, 0, 4}, {5, 1, 4}, {4, 1, 3}, {4, 1, 5}},
                new String[] {"Furniture_Village_Door_State_Definitions_CloseDoorIn", "Wood_Hardwood_Fence", "Wood_Hardwood_Fence", "Wood_Hardwood_Fence"});
        check(PrefabAnchors.parse("p", wall).error() != null, "fence at head height closes the recess");
        VillageCatalog c = VillageCatalog.parse(testCatalog("house_small", "Village/Boxed/Boxed_001"));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> json);
        eq(0, l.catalog().types().get(0).variants().size());
        eq(1, l.warnings().size());
        check(l.warnings().get(0).contains("Village/Boxed/Boxed_001"), "warning names the prefab: " + l.warnings().get(0));
    }

    /** The shipped prefabs as templates of the planner, over the test ones for types without a shipped prefab. */
    static Map<String, BuildingTemplate> shippedTemplates() throws Exception {
        Map<String, BuildingTemplate> m = templates(21, 21);
        for (String[] e : new String[][] {{"station", "Station"}, {"inn", "Inn"}, {"bakery", "Bakery"}, {"farm", "Farm"}, {"house_small", "House_Small"}, {"house_medium", "House_Medium"}}) {
            Path f = Path.of("worldgen/Server/Prefabs/Village/" + e[1] + "/" + e[1] + "_001.prefab.json");
            PrefabAnchors.Result r = PrefabAnchors.parse("Test/" + e[0], Files.readString(f));
            check(r.template() != null, e[1] + " parses: " + r.error());
            m.put("Test/" + e[0], r.template());
        }
        return m;
    }

    static void planPlacesTheShippedInn() throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        Map<String, Integer> count = new java.util.TreeMap<>();
        for (long s = 0; s < 200; s++) {
            VillagePlan p = VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", shippedCatalogWithTestVariants(), m);
            if (p == null) {
                continue;
            }
            check(allAnchorsConnected(p), "shipped anchors connected, seed " + s);
            for (VillagePlan.Placed b : p.buildings()) {
                count.merge(b.type(), 1, Integer::sum);
            }
        }
        System.out.println("shipped placements over 200 seeds: " + count);
        check(count.getOrDefault("inn", 0) > 50, "the shipped inn is placed: " + count);
    }

    /** The world columns of the solid cells of the template placed as the building says. */
    private static Set<Long> solidColumns(VillagePlan.Placed b, BuildingTemplate t) {
        Set<Long> out = new java.util.HashSet<>();
        for (int x = t.minX(); x <= t.maxX(); x++) {
            for (int z = t.minZ(); z <= t.maxZ(); z++) {
                if (t.solidAt(x, z)) {
                    Vector3i v = b.rotation().rotateYaw(new Vector3i(x, 0, z), new Vector3i());
                    out.add(key(b.originX() + v.x, b.originZ() + v.z));
                }
            }
        }
        return out;
    }

    /** Templates of the property test: the small and medium houses have a recessed door. */
    static Map<String, BuildingTemplate> recessedTemplates() {
        Map<String, BuildingTemplate> m = templates(21, 21);
        m.put("Test/house_medium", recessedTemplate("Test/house_medium"));
        m.put("Test/house_small", recessedTemplate("Test/house_small"));
        return m;
    }

    static VillagePlan recessedPlan(long s) throws Exception {
        return VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", shippedCatalogWithTestVariants(), recessedTemplates());
    }

    static void planRecessedDoorsStayConnectedAndClear() throws Exception {
        Map<String, BuildingTemplate> templates = recessedTemplates();
        int recessed = 0, plans = 0;
        for (long s = 0; s < 200; s++) {
            VillagePlan p = recessedPlan(s);
            if (p == null) {
                continue;
            }
            plans++;
            check(allAnchorsConnected(p), "recessed anchor not connected, seed " + s);
            for (int i = 0; i < p.buildings().size(); i++) {
                for (int j = i + 1; j < p.buildings().size(); j++) {
                    check(!overlap(p.buildings().get(i), p.buildings().get(j)), "buildings overlap, seed " + s);
                }
            }
            for (VillagePlan.Placed b : p.buildings()) {
                BuildingTemplate t = templates.get(b.prefab());
                Set<Long> solid = solidColumns(b, t);
                boolean isRecessed = t.facadeInset() > 1;
                recessed += isRecessed ? 1 : 0;
                for (VillagePlan.RoadCell r : p.roads()) {
                    if (inside(b, r.x(), r.z())) {
                        boolean anchor = b.anchorX() == r.x() && b.anchorZ() == r.z();
                        check(anchor || (isRecessed && !solid.contains(key(r.x(), r.z())) && r.style().equals("lane")), "road in a building, seed " + s);
                    }
                }
            }
        }
        check(plans > 100, "most seeds give a plan: " + plans);
        check(recessed > 100, "recessed buildings are placed: " + recessed);
    }

    static void planRecessedFacadeNearTheRoad() throws Exception {
        Map<String, BuildingTemplate> templates = recessedTemplates();
        int counted = 0, near = 0;
        for (long s = 0; s < 200; s++) {
            VillagePlan p = recessedPlan(s);
            if (p == null) {
                continue;
            }
            for (VillagePlan.Placed b : p.buildings()) {
                BuildingTemplate t = templates.get(b.prefab());
                if (t.facadeInset() <= 1) {
                    continue;
                }
                int best = Integer.MAX_VALUE;
                for (VillagePlan.RoadCell r : p.roads()) {
                    if (r.style().equals("street")) {
                        int dx = Math.max(0, Math.max(b.minX() - r.x(), r.x() - b.maxX()));
                        int dz = Math.max(0, Math.max(b.minZ() - r.z(), r.z() - b.maxZ()));
                        best = Math.min(best, Math.max(dx, dz));
                    }
                }
                counted++;
                // the nearest street cell is d + 1 = 3 to 5 cells from the box (facade 2 to 4 free cells from the road edge)
                check(best >= VillagePlanner.ROAD_MARGIN + 1, "margin kept, seed " + s + ": " + best);
                near += best <= 5 ? 1 : 0;
            }
        }
        check(counted > 50, "recessed buildings measured: " + counted);
        System.out.println("recessed buildings with the facade 2 to 4 cells from the road edge: " + near + " of " + counted);
        check(near * 2 >= counted, "most recessed facades are 2 to 4 cells from the road edge: " + near + " of " + counted);
    }

    /** Over 200 seeds, the median station anchor is within 35 blocks of the centre and public buildings average nearer than houses (5 blocks). */
    static void planPublicsNearerThanHouses() throws Exception {
        for (String layout : LAYOUTS) {
            double pub = 0, house = 0;
            int pubN = 0, houseN = 0;
            List<Double> stations = new java.util.ArrayList<>();
            for (long s = 0; s < 200; s++) {
                VillagePlan p = plan(s, layout, true);
                if (p == null) {
                    continue;
                }
                for (VillagePlan.Placed b : p.buildings()) {
                    double d = Math.hypot(b.anchorX() - 768, b.anchorZ() - 768);
                    if (b.type().startsWith("house")) {
                        house += d;
                        houseN++;
                    } else if (!b.type().equals("fountain")) {
                        pub += d;
                        pubN++;
                        if (b.type().equals("station")) {
                            stations.add(d);
                        }
                    }
                }
            }
            java.util.Collections.sort(stations);
            check(!stations.isEmpty() && stations.get(stations.size() / 2) <= 35, layout + " median station distance " + stations.get(stations.size() / 2));
            System.out.println("publics against houses, mean distance to the centre, " + layout + ": " + pub / pubN + " against " + house / houseN);
            check(pub / pubN <= house / houseN - 5, layout + " public buildings nearer the centre than houses: " + pub / pubN + " against " + house / houseN);
        }
    }

    private static final String[] PUBLIC_TYPES = {"tavern", "inn", "bakery", "farm", "fountain"};

    static Map<String, BuildingTemplate> templates(int stationW, int stationD) {
        Map<String, BuildingTemplate> m = new java.util.HashMap<>();
        for (String id : new String[] {"station", "tavern", "inn", "bakery", "farm", "fountain", "house_small", "house_medium"}) {
            BuildingTemplate t;
            if (id.equals("station")) {
                t = new BuildingTemplate("Test/" + id, 0, stationW - 1, 0, 4, 0, stationD - 1, new Vector3i(stationW / 2, 1, stationD - 1),
                        BuildingTemplate.Side.SOUTH, List.of(new Vector3i(2, 1, 2)), new Vector3i(stationW / 2, 0, 5));
            } else if (id.equals("fountain")) {
                t = new BuildingTemplate("Test/" + id, 0, 4, 0, 4, 0, 4, new Vector3i(2, 1, 5), BuildingTemplate.Side.SOUTH, List.of(), null);
            } else if (java.util.Arrays.asList(PUBLIC_TYPES).contains(id)) {
                t = new BuildingTemplate("Test/" + id, 0, 10, 0, 4, 0, 12, new Vector3i(5, 1, 12), BuildingTemplate.Side.SOUTH, List.of(new Vector3i(3, 1, 3)), null);
            } else {
                t = new BuildingTemplate("Test/" + id, 0, 6, 0, 4, 0, 8, new Vector3i(3, 1, 9), BuildingTemplate.Side.SOUTH, List.of(new Vector3i(2, 1, 2)), null);
            }
            m.put(t.prefab(), t);
        }
        return m;
    }

    static VillagePlan planWithStationSize(int w, int d, long s) throws Exception {
        return VillagePlanner.plan(s, 3, -2, 768, 768, true, "Zone1_Tier1", shippedCatalogWithTestVariants(), templates(w, d));
    }

    static final String[] LAYOUTS = {"streets"};

    /** The shipped catalog with test variants (the layout argument of the tests is the one street layout). */
    static VillageCatalog catalogWithLayout(String layout) throws Exception {
        return shippedCatalogWithTestVariants();
    }

    /** Two villages out of three, the rest hamlets, over many seeds, laid out as given (a hamlet always has its own street layout). */
    static VillagePlan plan(long s, String layout) throws Exception {
        return VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", catalogWithLayout(layout), templates(21, 21));
    }

    static VillagePlan plan(long s) throws Exception {
        return plan(s, "streets");
    }

    private static boolean overlap(VillagePlan.Placed a, VillagePlan.Placed b) {
        return a.minX() <= b.maxX() && b.minX() <= a.maxX() && a.minZ() <= b.maxZ() && b.minZ() <= a.maxZ();
    }

    private static boolean inside(VillagePlan.Placed b, int x, int z) {
        return x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ();
    }

    /** Breadth-first walk on road cells, 4 neighbours, from each anchor to a street cell. */
    private static boolean allAnchorsConnected(VillagePlan p) {
        java.util.Map<Long, String> roads = new java.util.HashMap<>();
        for (VillagePlan.RoadCell r : p.roads()) {
            roads.put(key(r.x(), r.z()), r.style());
        }
        for (VillagePlan.Placed b : p.buildings()) {
            java.util.ArrayDeque<long[]> q = new java.util.ArrayDeque<>();
            java.util.Set<Long> seen = new java.util.HashSet<>();
            if (!roads.containsKey(key(b.anchorX(), b.anchorZ()))) {
                return false;
            }
            q.add(new long[] {b.anchorX(), b.anchorZ()});
            seen.add(key(b.anchorX(), b.anchorZ()));
            boolean reached = false;
            while (!q.isEmpty() && !reached) {
                long[] c = q.poll();
                if ("street".equals(roads.get(key((int) c[0], (int) c[1])))) {
                    reached = true;
                    break;
                }
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    long k = key((int) c[0] + d[0], (int) c[1] + d[1]);
                    if (roads.containsKey(k) && seen.add(k)) {
                        q.add(new long[] {c[0] + d[0], c[1] + d[1]});
                    }
                }
            }
            if (!reached) {
                return false;
            }
        }
        return true;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    private static boolean collinear(VillagePlan p) {
        VillagePlan.Placed a = p.buildings().get(0), b = p.buildings().get(1);
        for (VillagePlan.Placed c : p.buildings()) {
            long cross = (long) (b.anchorX() - a.anchorX()) * (c.anchorZ() - a.anchorZ()) - (long) (b.anchorZ() - a.anchorZ()) * (c.anchorX() - a.anchorX());
            if (cross != 0) {
                return false;
            }
        }
        return true;
    }

    private static int distinctRotations(VillagePlan p) {
        return (int) p.buildings().stream().map(VillagePlan.Placed::rotation).distinct().count();
    }

    static VillageCatalog shippedCatalogWithTestVariants() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        List<VillageCatalog.BuildingType> types = new java.util.ArrayList<>();
        for (VillageCatalog.BuildingType t : c.types()) {
            types.add(new VillageCatalog.BuildingType(t.id(), t.category(), List.of(variant("Test/" + t.id(), Set.of())),
                    t.hamlet(), t.village(), t.group(), t.preferAtHouses(), t.center(), t.food()));
        }
        return new VillageCatalog(types, c.biomes(), c.styles(), VillageSwaps.NONE, VillageTrees.Catalog.NONE, c.forestBiomes());
    }

    static VillageCatalog catalogWithVariants(String id, VillageCatalog.Variant... variants) {
        VillageCatalog.Rule rule = new VillageCatalog.Rule(1, 3, 1);
        return new VillageCatalog(List.of(new VillageCatalog.BuildingType(id, VillageCatalog.Category.RESIDENTIAL,
                List.of(variants), rule, rule, "", 0, false)), Set.of(), java.util.Map.of());
    }

    static VillageCatalog.Variant variant(String prefab, Set<String> zones) {
        return new VillageCatalog.Variant(prefab, zones);
    }

    /** A catalog with one type of the given id and one variant per prefab path. */
    static String testCatalog(String id, String... prefabs) {
        StringBuilder v = new StringBuilder();
        for (String p : prefabs) {
            v.append(v.length() == 0 ? "" : ",").append("{\"prefab\":\"").append(p).append("\",\"zones\":[]}");
        }
        return "{\"types\":[{\"id\":\"" + id + "\",\"category\":\"RESIDENTIAL\",\"variants\":[" + v
                + "],\"hamlet\":{\"min\":0,\"max\":1,\"chance\":1},\"village\":{\"min\":0,\"max\":1,\"chance\":1}}],\"biomes\":[],\"styles\":{}}";
    }

    static String prefabJson(int w, int h, int d, int[] anchor, int[][] npcs) {
        StringBuilder b = new StringBuilder("{\"version\": 8, \"blockIdVersion\": 11, \"anchorX\": 0, \"anchorY\": 0, \"anchorZ\": 0, \"blocks\": [");
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < d; z++) {
                    b.append("{\"x\": ").append(x).append(", \"y\": ").append(y).append(", \"z\": ").append(z).append(", \"name\": \"Rock_Stone\"},");
                }
            }
        }
        if (anchor != null) {
            marker(b, PrefabAnchors.ANCHOR_BLOCK, anchor);
        }
        for (int[] n : npcs) {
            marker(b, PrefabAnchors.NPC_BLOCK, n);
        }
        b.setLength(b.length() - 1);
        return b.append("]}").toString();
    }

    static String prefabJsonTwoAnchors() {
        String json = prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[0][]);
        return json.replace("\"blocks\": [", "\"blocks\": [{\"x\": 2, \"y\": 1, \"z\": -1, \"name\": \"" + PrefabAnchors.ANCHOR_BLOCK + "\"},");
    }

    private static void marker(StringBuilder b, String name, int[] p) {
        b.append("{\"x\": ").append(p[0]).append(", \"y\": ").append(p[1]).append(", \"z\": ").append(p[2]).append(", \"name\": \"").append(name).append("\"},");
    }

    static void pathGroundDensity() {
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 99, 0, "street"), styles(), Set.of(), flatView(120, "Soil_Grass"), 3L);
        long ground = w.stream().filter(b -> b.z() == 0 && b.y() == 120 && Set.of("Soil_Pathway", "Soil_Mud_Dry").contains(b.block())).count();
        check(ground > 0.65 * 100 && ground < 0.85 * 100, "about 75% of the path cells: " + ground);
    }

    static void pathOutlineAndProtection() {
        Set<Long> prot = Set.of(PathPainter.key(50, 0));
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 99, 0, "street"), styles(), prot, flatView(120, "Soil_Grass"), 3L);
        check(w.stream().noneMatch(b -> b.x() == 50 && b.z() == 0), "protected column untouched");
        check(w.stream().anyMatch(b -> b.z() == 3 && b.block().startsWith("Soil_Grass")), "outline 2 blocks beside a 3 wide street");
        check(w.stream().noneMatch(b -> Math.abs(b.z()) > 3 && b.y() == 120), "no outline beyond its width");
    }

    static void pathHalfBlockOnStep() {
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 20, 0, "street"), styles(), Set.of(), stepView(120, 121, 10), 3L);
        check(w.stream().anyMatch(b -> b.y() == 121 && b.x() == 9 && b.block().equals("Soil_Pathway_Half")), "half block at the foot of the step");
    }

    static void pathClearsVegetationOnRoad() {
        PathPainter.ColumnView grassy = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 120;
            }

            public String blockAt(int x, int y, int z) {
                return y <= 120 ? "Soil_Grass" : y == 121 ? "Plant_Grass_Lush" : "Empty";
            }
        };
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 9, 0, "street"), styles(), Set.of(), grassy, 3L);
        check(w.stream().anyMatch(b -> b.x() == 5 && b.z() == 0 && b.y() == 121 && b.block().equals("Empty")), "plant on the road removed");
    }

    static void pathDeterministicAndOrderFree() {
        List<VillagePlan.RoadCell> cells = line(0, 0, 30, 0, "street");
        List<PathPainter.BlockWrite> a = PathPainter.paint(cells, styles(), Set.of(), flatView(120, "Soil_Grass"), 9L);
        List<VillagePlan.RoadCell> rev = new java.util.ArrayList<>(cells);
        java.util.Collections.reverse(rev);
        List<PathPainter.BlockWrite> b = PathPainter.paint(rev, styles(), Set.of(), flatView(120, "Soil_Grass"), 9L);
        eq(new java.util.HashSet<>(a), new java.util.HashSet<>(b));
    }

    /** The painted outline and foliage of a road follow the climate: no grass in a desert, no desert sand in the plains. */
    static void pathStylesFollowTheClimate() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        Set<String> grass = Set.of("Soil_Grass", "Soil_Grass_Deep", "Soil_Grass_Cold", "Soil_Snow", "Plant_Grass_Winter_Short", "Plant_Grass_Snowy_Short");
        for (String biome : List.of("", "Plains_Shire", "Plains_Frozen_Frost", "Desert_Red", "Desert_Rock", "Desert_Oasis", "Savannah_Plains", "Plains_Frozen", "Plains_Tundra", "Plains_Birch", "Plains_Temple")) {
            Map<String, VillageCatalog.PathStyle> styles = new java.util.HashMap<>(c.stylesFor(biome));
            styles.remove(Apron.STYLE);
            boolean arid = biome.startsWith("Desert") || biome.startsWith("Savannah");
            if (biome.isEmpty() || biome.equals("Plains_Shire")) {
                for (VillageCatalog.PathStyle st : styles.values()) {
                    eq(List.of("Soil_Grass_Deep", "Soil_Grass"), st.outline());
                }
            }
            Set<String> allowed = new java.util.HashSet<>();
            for (VillageCatalog.PathStyle st : styles.values()) {
                allowed.addAll(st.blocks());
            }
            boolean any = false;
            for (long seed = 1; seed <= 6; seed++) {
                for (String style : List.of("street", "lane")) {
                    List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 40, 0, style), styles, Set.of(), flatView(120, arid ? "Soil_Sand" : "Soil_Grass"), seed);
                    for (PathPainter.BlockWrite b : w) {
                        if (b.block().equals("Empty")) {
                            continue;
                        }
                        any = true;
                        check(allowed.contains(b.block()) || b.block().startsWith("Soil_Pathway"), biome + " paints " + b.block());
                        if (arid) {
                            check(!grass.contains(b.block()), biome + " paints a green or snowy block " + b.block());
                        }
                    }
                }
            }
            check(any, biome + " paints something");
            if (biome.startsWith("Desert") || biome.equals("Savannah_Plains")) {
                for (VillageCatalog.PathStyle st : styles.values()) {
                    check(st.outline().stream().noneMatch(grass::contains), biome + " outline has no grass");
                    check(st.foliage().stream().allMatch(f -> f.equals("Plant_Grass_Dry") || f.equals("Plant_Grass_Arid_Short")), biome + " foliage is dry");
                    check(!st.outline().isEmpty(), biome + " has an outline");
                }
            }
            if (biome.equals("Plains_Birch") || biome.equals("Plains_Temple") || biome.isEmpty() || biome.equals("Plains_Shire")) {
                for (VillageCatalog.PathStyle st : styles.values()) {
                    eq(List.of("Soil_Grass_Deep", "Soil_Grass"), st.outline());
                    check(st.foliage().isEmpty(), "temperate keeps no foliage");
                }
            }
        }
    }

    private static List<VillagePlan.RoadCell> line(int x0, int z0, int x1, int z1, String style) {
        List<VillagePlan.RoadCell> cells = new java.util.ArrayList<>();
        int width = style.equals("street") ? 3 : 2;
        int first = style.equals("street") ? z0 - 1 : z0;
        for (int x = x0; x <= x1; x++) {
            for (int z = first; z < first + width; z++) {
                cells.add(new VillagePlan.RoadCell(x, z, style));
            }
        }
        return cells;
    }

    private static Map<String, VillageCatalog.PathStyle> styles() {
        VillageCatalog.PathStyle s = new VillageCatalog.PathStyle(List.of("Soil_Pathway", "Soil_Mud_Dry"), 75, List.of("Soil_Grass_Deep"), 2, 60,
                List.of("Plant_Grass_Lush"), 20, 1, List.of("Soil_Pathway_Half"));
        return Map.of("street", s, "lane", s);
    }

    static void plotCutsAboveAndFillsBelow() {
        PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), bumpyView(120, 2));
        check(w != null, "plot accepted");
        eq(121, w.groundY());
        check(w.writes().stream().anyMatch(b -> b.y() > 121), "something is cut");
        check(w.writes().stream().anyMatch(b -> b.y() <= 121), "something is filled");
        check(w.writes().stream().filter(b -> b.y() > 121).allMatch(b -> b.block().equals("Empty")), "cut to air above the ground");
        check(w.writes().stream().filter(b -> b.y() <= 121).noneMatch(b -> b.block().equals("Empty")), "fill below with soil");
        assertFlush(w, bumpyView(120, 2), -2, 8, -2, 10);
    }

    static void plotFillsUnderVegetationAndCutsOverhangs() {
        // Hollow at 118..120 under a plant at 119, a cliff column rising to 150, a ring column with a plant above it.
        PathPainter.ColumnView base = bumpyView(120, 0);
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                if (x == 2 && z == 2) {
                    return 117;
                }
                return x == -1 && z == 3 ? 150 : base.surfaceY(x, z);
            }

            public String blockAt(int x, int y, int z) {
                if (x == 2 && z == 2) {
                    return y <= 117 ? "Soil_Grass" : y == 119 ? "Plant_Grass_Lush" : "Empty";
                }
                if (x == -1 && z == 3) {
                    return y <= 150 ? "Soil_Grass" : "Empty";
                }
                if (x == -3 && z == 4) {
                    return y <= 120 ? "Soil_Grass" : y == 125 ? "Plant_Grass_Lush" : "Empty";
                }
                return base.blockAt(x, y, z);
            }
        };
        PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), view);
        check(w != null, "plot accepted");
        eq(120, w.groundY());
        check(w.writes().stream().anyMatch(b -> b.x() == 2 && b.z() == 2 && b.y() == 118 && !b.block().equals("Empty")), "hollow under the plant filled");
        check(w.writes().stream().anyMatch(b -> b.x() == 2 && b.z() == 2 && b.y() == 119 && !b.block().equals("Empty")), "plant cell replaced by soil");
        check(w.writes().stream().anyMatch(b -> b.x() == -1 && b.z() == 3 && b.y() == 145 && b.block().equals("Empty")), "cliff above the template top cut");
        check(w.writes().stream().anyMatch(b -> b.x() == -3 && b.z() == 4 && b.y() == 125 && b.block().equals("Empty")), "ring vegetation cleared");
        assertFlush(w, view, -2, 8, -2, 10);
    }

    /** Every column of the box is solid at the ground level and Empty up to ground + 32 once the writes are applied. */
    private static void assertFlush(PlotGround.Work w, PathPainter.ColumnView view, int minX, int maxX, int minZ, int maxZ) {
        java.util.Map<String, String> over = new java.util.HashMap<>();
        for (PathPainter.BlockWrite b : w.writes()) {
            over.put(b.x() + "," + b.y() + "," + b.z(), b.block());
        }
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = w.groundY() - 3; y <= w.groundY() + 32; y++) {
                    String id = over.getOrDefault(x + "," + y + "," + z, view.blockAt(x, y, z));
                    boolean empty = id.equals("Empty");
                    check(y <= w.groundY() ? !empty : empty, "flush at " + x + "," + y + "," + z + " was " + id);
                }
            }
        }
    }

    /** Terraces of one block, every 8 columns along x and 9 along z, shifted by the offsets. */
    private static PathPainter.ColumnView gentleTerraces(int ox, int oz, boolean twoAxes) {
        return columns((x, z) -> 100 + Math.floorDiv(x + ox, 8) + (twoAxes ? Math.floorDiv(z + oz, 9) : 0));
    }

    /**
     * The longest run of columns along one line whose step is made by the earthworks (equal natural heights, different final heights),
     * counting only the fade band: pairs with a column within 4 of a footprint (the pad and its margin) are left out.
     */
    private static int longestMadeStep(PathPainter.ColumnView natural, PathPainter.ColumnView after, int minX, int maxX, int minZ, int maxZ,
                                       List<VillagePlan.Placed> plots) {
        int longest = 0;
        for (int dir = 0; dir < 2; dir++) {
            int ax0 = dir == 0 ? minX : minZ, ax1 = dir == 0 ? maxX : maxZ, bx0 = dir == 0 ? minZ : minX, bx1 = dir == 0 ? maxZ : maxX;
            for (int a = ax0; a < ax1; a++) {
                int run = 0;
                for (int c = bx0; c <= bx1; c++) {
                    int x1 = dir == 0 ? a : c, z1 = dir == 0 ? c : a;
                    int x2 = dir == 0 ? a + 1 : c, z2 = dir == 0 ? c : a + 1;
                    boolean made = natural.surfaceY(x1, z1) == natural.surfaceY(x2, z2) && after.surfaceY(x1, z1) != after.surfaceY(x2, z2)
                            && !nearPlot(plots, x1, z1) && !nearPlot(plots, x2, z2);
                    run = made ? run + 1 : 0;
                    longest = Math.max(longest, run);
                }
            }
        }
        return longest;
    }

    private static boolean nearPlot(List<VillagePlan.Placed> plots, int x, int z) {
        for (VillagePlan.Placed p : plots) {
            double dx = Math.max(0, Math.max(p.minX() - x, x - p.maxX()));
            double dz = Math.max(0, Math.max(p.minZ() - z, z - p.maxZ()));
            if (Math.hypot(dx, dz) <= 4.0) {
                return true;
            }
        }
        return false;
    }

    /** The longest straight made step over a family of terrains for one plot, after checking the level and the adjacent steps. */
    private static int worstStraightStep(java.util.function.IntFunction<PathPainter.ColumnView> terrains, int count) {
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        BuildingTemplate t = template(7, 9);
        int worst = 0;
        for (int i = 0; i < count; i++) {
            PathPainter.ColumnView view = terrains.apply(i);
            PlotGround.Work w = PlotGround.plan(a, t, view, PlotGround.Site.of(footprintsOf(a)));
            if (w == null) {
                continue;
            }
            check(w.groundY() >= PlotGround.medianGround(a, view), "pad not under the median: " + w.groundY() + " in terrain " + i);
            PathPainter.ColumnView after = applied(view, w.writes());
            checkSteps(view, after, -PlotGround.REACH, 6 + PlotGround.REACH, -PlotGround.REACH, 8 + PlotGround.REACH, "terrain " + i);
            int lm = longestMadeStep(view, after, -PlotGround.REACH, 6 + PlotGround.REACH, -PlotGround.REACH, 8 + PlotGround.REACH, List.of(a));
            worst = Math.max(worst, lm);
            eq(w.writes(), PlotGround.plan(a, t, view, PlotGround.Site.of(footprintsOf(a))).writes());
        }
        return worst;
    }

    private static void checkSteps(PathPainter.ColumnView view, PathPainter.ColumnView after, int minX, int maxX, int minZ, int maxZ, String what) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                    int x2 = x + d[0], z2 = z + d[1];
                    if (x2 > maxX || z2 > maxZ) {
                        continue;
                    }
                    int step = Math.abs(after.surfaceY(x, z) - after.surfaceY(x2, z2));
                    int limit = Math.max(1, Math.abs(view.surfaceY(x, z) - view.surfaceY(x2, z2)));
                    check(step <= limit, "adjacent step " + step + " > " + limit + " at " + x + "," + z + " in " + what);
                }
            }
        }
    }

    /** The longest straight made step of a fade band, in columns: its length is what shows as a man-made line. */
    private static final int MAX_STRAIGHT_STEP = 6;

    static void plotOnGentleTerracesIsNeverSunkAndHasNoLongStraightStep() {
        int worst = worstStraightStep(i -> gentleTerraces(i % 8, (i / 8) % 9, i >= 72), 144);
        System.out.println("gentle terraces: longest made step in the fade band " + worst + " cells, relaxation passes at most " + PlotGround.maxRelaxPasses);
        check(worst <= MAX_STRAIGHT_STEP, "a straight made step of " + worst + " cells");
        check(PlotGround.maxRelaxPasses < 400, "the relaxation settles: " + PlotGround.maxRelaxPasses);
    }

    static void oneSpikeOnTheEdgeDoesNotLiftThePad() {
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        PathPainter.ColumnView spike = columns((x, z) -> x == 0 && z == 4 ? 108 : 100);
        eq(100, PlotGround.chooseLevel(a, spike, null));
        PathPainter.ColumnView rise = columns((x, z) -> x >= 3 ? 102 : 100);
        check(PlotGround.chooseLevel(a, rise, null) >= 101, "an uphill side lifts the pad");
        PathPainter.ColumnView wall = columns((x, z) -> x >= 3 ? 110 : 100);
        check(PlotGround.chooseLevel(a, wall, null) <= PlotGround.medianGround(a, wall) + PlotGround.RAISE_MAX, "a high uphill edge is cut, not filled under");
    }

    static void plotOnSteeperAndRoughGroundHasNoLongStraightStep() {
        int steep = worstStraightStep(i -> columns((x, z) -> 100 + 2 * Math.floorDiv(x + i % 9, 8) + Math.floorDiv(z + i / 9, 9)), 72);
        int rough = worstStraightStep(i -> columns((x, z) -> 100 + Math.floorDiv(x + i % 7, 7) + Math.floorDiv(z + i % 5, 8) + (hashNoise(i, x, z) % 5 == 0 ? 1 : 0)), 60);
        System.out.println("two-block terraces: longest made step " + steep + ", rough ground " + rough + ", relaxation passes at most " + PlotGround.maxRelaxPasses);
        // On two-block terraces a pad can sit four blocks over the ground on one side: the ramp has no room to wander (a block per column).
        check(steep <= 14, "steep ground: a straight made step of " + steep + " cells");
        check(rough <= MAX_STRAIGHT_STEP, "rough ground: a straight made step of " + rough + " cells");
        check(PlotGround.maxRelaxPasses < 400, "the relaxation settles: " + PlotGround.maxRelaxPasses);
    }

    /** A hamlet-like row of 3 to 5 plots 6 to 14 apart along a street, on one-block terraces: no long straight made step in any fade band, steps within the limit. */
    static void plotsAlongAStreetOnTerracesHaveNoLongStraightStep() {
        int worst = 0;
        for (int i = 0; i < 40; i++) {
            int count = 3 + i % 3;
            List<VillagePlan.Placed> plots = new java.util.ArrayList<>();
            int x = 0;
            for (int k = 0; k < count; k++) {
                plots.add(placed(x, 0, 7, 9));
                x += 7 + 6 + (i * 3 + k * 5) % 9;
            }
            final int shift = i;
            PathPainter.ColumnView view = columns((px, pz) -> 100 + Math.floorDiv(px + shift, 9) + Math.floorDiv(pz + shift * 2, 10));
            Set<Long> feet = footprintsOf(plots.toArray(new VillagePlan.Placed[0]));
            Set<Long> roads = new java.util.HashSet<>();
            for (int rx = -5; rx <= x; rx++) {
                roads.add(PathPainter.key(rx, 12));
            }
            PlotGround.Site site = new PlotGround.Site(feet, roads, Set.of(), plots, null, new int[] {-14, x + 14, -14, 26});
            List<List<PathPainter.BlockWrite>> lists = new java.util.ArrayList<>();
            for (VillagePlan.Placed p : plots) {
                PlotGround.Work w = PlotGround.plan(p, template(7, 9), view, site);
                check(w != null, "plot planned");
                lists.add(w.writes());
            }
            @SuppressWarnings("unchecked")
            PathPainter.ColumnView after = applied(view, lists.toArray(new List[0]));
            worst = Math.max(worst, longestMadeStep(view, after, -10, x + 10, -10, 22, plots));
        }
        System.out.println("hamlet rows on terraces: longest made step in the fade bands " + worst + " cells");
        check(worst <= MAX_STRAIGHT_STEP + 2, "a straight made step of " + worst + " cells between plots");
    }

    static void plotBesideNeighbourOnTerracesLeavesItsFootprintAndReadsNothingFar() {
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        VillagePlan.Placed n = placed(12, 0, 7, 9);
        PathPainter.ColumnView base = gentleTerraces(3, 4, true);
        int[] far = {0};
        PathPainter.ColumnView counting = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                int[] box = PlotGround.readBox(a, null);
                int[] nbox = PlotGround.readBox(n, null);
                boolean inA = x >= box[0] && x <= box[1] && z >= box[2] && z <= box[3];
                boolean inN = x >= nbox[0] && x <= nbox[1] && z >= nbox[2] && z <= nbox[3];
                if (!inA && !inN) {
                    far[0]++;
                }
                return base.surfaceY(x, z);
            }

            public String blockAt(int x, int y, int z) {
                return base.blockAt(x, y, z);
            }
        };
        PlotGround.Site site = PlotGround.Site.of(footprintsOf(a, n), Set.of(), List.of(a, n), null);
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), counting, site);
        check(w != null, "plan");
        eq(0, far[0]);
        check(w.writes().stream().noneMatch(b -> b.x() >= 12 && b.x() <= 18 && b.z() >= 0 && b.z() <= 8), "the neighbour footprint is untouched");
    }

    private static List<String> apronBlocks(String biome) throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageCatalog.PathStyle style = c.stylesFor(biome).get(Apron.STYLE);
        check(style != null, "the shipped catalog has an apron style");
        return style.ground();
    }

    static void apronIsRaggedOnThePadOutsideFootprintsAndRoads() throws Exception {
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        VillagePlan.Placed other = placed(12, 0, 7, 9);
        PathPainter.ColumnView view = columns((x, z) -> 120);
        Set<Long> roads = new java.util.HashSet<>();
        for (int x = -1; x <= 7; x++) {
            roads.add(PathPainter.key(x, 11));
        }
        Set<Long> blocked = new java.util.HashSet<>(footprintsOf(a, other));
        blocked.addAll(roads);
        List<String> blocks = apronBlocks("Plains_Birch");
        int widest = 0, narrowest = 99;
        for (long seed = 0; seed < 40; seed++) {
            List<PathPainter.BlockWrite> w = Apron.plan(a, 120, view, blocked, blocks, seed, false);
            eq(w, Apron.plan(a, 120, view, blocked, blocks, seed, false));
            Set<Long> cells = new java.util.HashSet<>();
            for (PathPainter.BlockWrite b : w) {
                eq(120, b.y());
                check(blocks.contains(b.block()), "apron material " + b.block());
                check(!blocked.contains(PathPainter.key(b.x(), b.z())), "never a footprint or a road");
                double dx = Math.max(0, Math.max(a.minX() - b.x(), b.x() - a.maxX()));
                double dz = Math.max(0, Math.max(a.minZ() - b.z(), b.z() - a.maxZ()));
                check(Math.hypot(dx, dz) <= Apron.MAX_WIDTH, "within the maximum width");
                cells.add(PathPainter.key(b.x(), b.z()));
            }
            // width along the north side (z < 0), between 1 and 3 with a ragged edge
            for (int x = 0; x <= 6; x++) {
                int width = 0;
                while (width < Apron.MAX_WIDTH && cells.contains(PathPainter.key(x, -1 - width))) {
                    width++;
                }
                check(width >= 1, "the apron touches the wall at x=" + x);
                widest = Math.max(widest, width);
                narrowest = Math.min(narrowest, width);
            }
        }
        check(narrowest == 1 && widest == Apron.MAX_WIDTH, "ragged width " + narrowest + " to " + widest);
        // only soil on the pad level: a column that is higher, or already something else, is left alone
        PathPainter.ColumnView uneven = columns((x, z) -> x < -1 ? 121 : 120);
        check(Apron.plan(a, 120, uneven, blocked, blocks, 3, false).stream().noneMatch(b -> b.x() < -1), "columns off the pad level are left alone");
    }

    static void apronAndPadRepairCoverBareColumnsUnderEaves() throws Exception {
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        // a roof one block wider than the walls on every side, five blocks above the pad: the columns under it have their surface at the roof
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            private boolean roof(int x, int z) {
                return x >= -1 && x <= 7 && z >= -1 && z <= 9;
            }

            public int surfaceY(int x, int z) {
                return roof(x, z) ? 125 : 120;
            }

            public String blockAt(int x, int y, int z) {
                if (y == 125 && roof(x, z)) {
                    return "Wood_Hardwood_Roof";
                }
                return y <= 120 && y > 0 ? "Soil_Grass" : "Empty";
            }
        };
        Set<Long> bare = new java.util.HashSet<>();
        for (int x = 0; x <= 6; x++) {
            for (int z = 0; z <= 3; z++) {
                bare.add(PathPainter.key(x, z));
            }
        }
        List<String> blocks = List.of("Soil_Gravel", "Rock_Stone");
        long seed = 77;
        List<PathPainter.BlockWrite> pad = PadRepair.plan(a, bare, 120, view, blocks, seed);
        for (long k : bare) {
            int x = (int) (k >> 32), z = (int) k;
            PathPainter.BlockWrite w = pad.stream().filter(b -> b.x() == x && b.z() == z && b.y() == 120).findFirst().orElse(null);
            check(w != null && blocks.contains(w.block()), "the pad repair writes the apron material at " + x + "," + z);
            eq(Apron.material(seed, x, z, blocks), w.block());
        }
        PathPainter.ColumnView padded = applied(view, pad);
        List<PathPainter.BlockWrite> apron = Apron.plan(a, 120, view, footprintsOf(a), blocks, seed, false, bare);
        Set<Long> covered = new java.util.HashSet<>();
        for (PathPainter.BlockWrite w : apron) {
            covered.add(PathPainter.key(w.x(), w.z()));
        }
        for (int x = -1; x <= 7; x++) {
            for (int z = -1; z <= 9; z++) {
                boolean inBox = x >= 0 && x <= 6 && z >= 0 && z <= 8;
                if (inBox && !bare.contains(PathPainter.key(x, z))) {
                    check(!covered.contains(PathPainter.key(x, z)), "the apron stays off the covered column " + x + "," + z);
                } else if (inBox || x == -1 || x == 7 || z == -1 || z == 9) {
                    check(covered.contains(PathPainter.key(x, z)), "the apron reaches the column under the eave " + x + "," + z);
                }
            }
        }
        // a plant above a bare column is cleared by the apron, never a block of the prefab
        check(apron.stream().noneMatch(b -> b.block().equals("Empty") && b.y() != 121), "only the cell above the pad is cleared");
        check(padded.blockAt(0, 120, 0) != null, "view applies");
    }

    static void doorFrontCellAndAccessCellsAreLevelAndFree() {
        VillagePlan.Placed a = new VillagePlan.Placed("house", "p", 0, 0, Rotation.None, 3, 9, 0, 6, 0, 8);
        // natural ground 123 under the plot, one higher on both sides of the way in front of the door
        PathPainter.ColumnView view = columns((x, z) -> z >= 9 && (x == 1 || x == 2 || x == 4 || x == 5) && z <= 13 ? 124 : 123);
        Set<Long> roads = new java.util.HashSet<>();
        for (int z = 9; z <= 25; z++) {
            roads.add(PathPainter.key(3, z));
        }
        for (int seed = 0; seed < 30; seed++) {
            final int off = seed;
            VillagePlan.Placed b = new VillagePlan.Placed("house", "p", 0, off, Rotation.None, 3, 9 + off, 0, 6, off, 8 + off);
            PathPainter.ColumnView v = columns((x, z) -> z >= 9 + off && (x == 1 || x == 2 || x == 4 || x == 5) && z <= 13 + off ? 124 : 123);
            Set<Long> r = new java.util.HashSet<>();
            for (int z = 9 + off; z <= 25 + off; z++) {
                r.add(PathPainter.key(3, z));
            }
            PlotGround.Work w = PlotGround.plan(b, template(7, 9), v, 123, PlotGround.Site.of(footprintsOf(b), r, List.of(b), null));
            PathPainter.ColumnView after = applied(v, w.writes());
            for (int z = 9; z <= 12; z++) {
                for (int x = 2; x <= 4; x++) {
                    eq(123, after.surfaceY(x, z + off));
                    eq("Empty", after.blockAt(x, 124, z + off));
                }
            }
        }
        check(a.anchorZ() == 9 && view.surfaceY(3, 9) == 123, "setup");
    }

    static void doorDecorOfTheShippedHousesIsNeverKept() throws Exception {
        int cleared = 0;
        for (String n : new String[] {"Inn", "Bakery", "House_Small", "House_Medium"}) {
            PrefabAnchors.Result r = PrefabAnchors.parse("Test/" + n, Files.readString(Path.of("worldgen/Server/Prefabs/Village/" + n + "/" + n + "_001.prefab.json")));
            BuildingTemplate t = r.template();
            cleared += (int) t.decor().stream().filter(VillageDecor.Group::cleared).count();
            for (int s = 0; s < 200; s++) {
                java.util.Set<Vector3i> dropped = VillageVariety.dropped(VillageVariety.draw(s, s % 5, 0, t, VillageSwaps.NONE), t);
                for (VillageDecor.Group g : t.decor()) {
                    for (Vector3i c : g.cells()) {
                        if (Math.abs(c.x - t.anchor().x) <= 1 && Math.abs(c.z - t.anchor().z) <= 1 && Math.abs(c.y - t.anchor().y) <= 1) {
                            check(dropped.contains(c), n + ": decor next to the door is kept at " + c);
                        }
                    }
                }
            }
        }
        check(cleared > 0, "the shipped houses have decor next to the door");
    }

    /** A world of flat soil up to 120 with extra blocks, whose surface scan stops three blocks over the sampled ground (a spire reaches past it). */
    private static PathPainter.ColumnView terrainWith(java.util.Map<String, String> extra) {
        return new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                int top = 120;
                for (int y = 123; y > 120; y--) {
                    if (Support.solid(blockAt(x, y, z))) {
                        return y;
                    }
                }
                return top;
            }

            public String blockAt(int x, int y, int z) {
                String id = extra.get(x + "," + y + "," + z);
                return id != null ? id : y <= 120 && y > 0 ? "Soil_Grass" : "Empty";
            }
        };
    }

    static void spireCutAtItsBaseLeavesNothingFloating() {
        java.util.Map<String, String> extra = new java.util.HashMap<>();
        // a 12 high spire straddling the edge of the levelled area (the footprint ends at x 9, the levelled margin at 12), with a mushroom cap that
        // hangs over columns the plot does not touch
        for (int x = 11; x <= 13; x++) {
            for (int z = 3; z <= 5; z++) {
                for (int y = 121; y <= 132; y++) {
                    extra.put(x + "," + y + "," + z, y == 132 ? "Soil_Grass" : y > 128 ? "Rock_Stone" : "Soil_Dirt");
                }
            }
        }
        for (int x = 14; x <= 22; x++) {
            for (int z = 3; z <= 5; z++) {
                for (int y = 130; y <= 132; y++) {
                    extra.put(x + "," + y + "," + z, "Rock_Stone");
                }
            }
        }
        // a natural overhang far from the plot, outside its area: never touched
        for (int x = 60; x <= 62; x++) {
            for (int y = 126; y <= 128; y++) {
                extra.put(x + "," + y + ",4", "Rock_Stone");
            }
        }
        PathPainter.ColumnView view = terrainWith(extra);
        VillagePlan.Placed a = placed(0, 0, 10, 9);
        PlotGround.Work w = PlotGround.plan(a, template(10, 9), view, 120, PlotGround.Site.of(footprintsOf(a), Set.of(), List.of(a), new int[] {-20, 40, -20, 30}));
        check(w != null, "plan");
        PathPainter.ColumnView after = applied(view, w.writes());
        Set<String> solid = new java.util.HashSet<>();
        for (int x = -15; x <= 70; x++) {
            for (int z = -15; z <= 25; z++) {
                for (int y = 121; y <= 140; y++) {
                    if (Support.solid(after.blockAt(x, y, z))) {
                        solid.add(x + "," + y + "," + z);
                    }
                }
            }
        }
        // every solid block above the ground reaches the ground through solid blocks
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        Set<String> rooted = new java.util.HashSet<>();
        for (String c : solid) {
            String[] p = c.split(",");
            int x = Integer.parseInt(p[0]), y = Integer.parseInt(p[1]), z = Integer.parseInt(p[2]);
            if (Support.solid(after.blockAt(x, y - 1, z)) && y == 121) {
                queue.add(new int[] {x, y, z});
                rooted.add(c);
            }
        }
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] d : new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                String key = (c[0] + d[0]) + "," + (c[1] + d[1]) + "," + (c[2] + d[2]);
                if (solid.contains(key) && rooted.add(key)) {
                    queue.add(new int[] {c[0] + d[0], c[1] + d[1], c[2] + d[2]});
                }
            }
        }
        for (String c : solid) {
            // the natural overhang far away floats by itself and is not ours
            check(rooted.contains(c) || Integer.parseInt(c.split(",")[0]) >= 50, "floating block at " + c);
        }
        // the spire columns the plot cuts are cut whole, the cap that hung from them is gone, the overhang outside the plot area is still there
        check(!solid.contains("11,132,4") && !solid.contains("11,126,4"), "the cut column is gone up to its real top");
        check(!solid.contains("19,131,4"), "the cap over untouched columns does not float");
        check(solid.contains("61,127,4") && solid.contains("60,126,4"), "an overhang outside the plot area is untouched");
        check(w.writes().stream().noneMatch(b -> b.x() >= 50), "nothing written far from the plot");
    }

    static void apronMaterialsFollowTheClimate() throws Exception {
        for (String biome : new String[] {"Plains_Birch", "Plains_Frozen", "Savannah_Plains", "Desert_Red", "Desert_Oasis", ""}) {
            List<String> blocks = apronBlocks(biome);
            check(!blocks.isEmpty(), "materials for " + biome);
        }
        check(apronBlocks("Plains_Birch").stream().allMatch(b -> b.equals("Soil_Gravel") || b.equals("Rock_Stone")), "temperate gravel and stone");
        check(apronBlocks("Savannah_Plains").stream().allMatch(b -> b.equals("Soil_Gravel_Sand") || b.equals("Soil_Dirt_Dry") || b.equals("Rock_Sandstone")),
                "arid sandy gravel and dry dirt");
        check(apronBlocks("Plains_Frozen").stream().allMatch(b -> b.equals("Soil_Gravel") || b.equals("Rock_Stone") || b.equals("Rock_Slate")), "cold gravel and stone");
        eq("Desert_Red", Apron.biomeOfSurface("Soil_Sand_Red"));
        eq("Plains_Frozen", Apron.biomeOfSurface("Soil_Snow"));
        eq("", Apron.biomeOfSurface("Soil_Grass"));
    }

    static void plotTooSteepDropsBuilding() {
        check(PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), slopeView(110, 2)) == null, "a slope that needs a fill deeper than FILL_LIMIT is refused");
    }

    static void plotWithRecordedGroundSkipsSlopeCheck() {
        PathPainter.ColumnView steep = slopeView(110, 2);
        check(PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), steep) == null, "slope refused when decided");
        PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), steep, 114, java.util.Set.of());
        check(w != null, "recorded level is not checked again");
        eq(114, w.groundY());
    }

    static void plotWritesAvoidNeighbourFootprint() {
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        VillagePlan.Placed b = placed(9, 0, 7, 9);
        PathPainter.ColumnView view = columns((x, z) -> x <= 6 ? 120 : x <= 8 ? 118 : 130);
        java.util.Set<Long> footprints = new java.util.HashSet<>();
        for (VillagePlan.Placed p : List.of(a, b)) {
            for (int x = p.minX(); x <= p.maxX(); x++) {
                for (int z = p.minZ(); z <= p.maxZ(); z++) {
                    footprints.add(PathPainter.key(x, z));
                }
            }
        }
        PlotGround.Work wa = PlotGround.plan(a, template(7, 9), view, 120, footprints);
        PlotGround.Work wb = PlotGround.plan(b, template(7, 9), view, 130, footprints);
        check(!wa.writes().isEmpty() && !wb.writes().isEmpty(), "both plots write");
        check(wa.writes().stream().noneMatch(w -> w.x() >= 9 && w.x() <= 15 && w.z() >= 0 && w.z() <= 8), "plot A leaves footprint B");
        check(wb.writes().stream().noneMatch(w -> w.x() >= 0 && w.x() <= 6 && w.z() >= 0 && w.z() <= 8), "plot B leaves footprint A");
        check(wa.writes().stream().anyMatch(w -> w.x() == 7 || w.x() == 8), "plot A still levels its margin");
    }

    // ---- plot ground: fade, rounded corners, shared columns, surfaces, plants ----

    /** The shipped fountain or well placed at (ox, oz) with a rotation, as the planner places it. */
    private static VillagePlan.Placed placedRound(String type, BuildingTemplate t, int ox, int oz, Rotation rot) {
        Vector3i a = rot.rotateYaw(new Vector3i(t.minX(), 0, t.minZ()), new Vector3i());
        Vector3i b = rot.rotateYaw(new Vector3i(t.maxX(), 0, t.maxZ()), new Vector3i());
        Vector3i an = rot.rotateYaw(new Vector3i(t.anchor()), new Vector3i());
        return new VillagePlan.Placed(type, t.prefab(), ox, oz, rot, ox + an.x, oz + an.z, ox + Math.min(a.x, b.x), ox + Math.max(a.x, b.x),
                oz + Math.min(a.z, b.z), oz + Math.max(a.z, b.z));
    }

    /** The roads of a round square around a central piece: a disc of the paving radius plus four, off the paving, and a street leaving east. */
    private static Set<Long> roundSquare(VillagePlan.Placed b, BuildingTemplate t) {
        Set<Long> roads = new java.util.HashSet<>();
        double[] c = t.paving().world(b.rotation(), b.originX(), b.originZ());
        double r = t.paving().r();
        Set<Long> paved = t.pavingColumns(b.rotation(), b.originX(), b.originZ());
        for (int x = (int) c[0] - 30; x <= (int) c[0] + 30; x++) {
            for (int z = (int) c[1] - 30; z <= (int) c[1] + 30; z++) {
                double rho = Math.hypot(x - c[0], z - c[1]);
                boolean street = x > c[0] && Math.abs(z - c[1]) <= 2;
                if ((rho <= r + 4 || street) && !paved.contains(key(x, z))) {
                    roads.add(key(x, z));
                }
            }
        }
        return roads;
    }

    /**
     * The plot of the fountain and of the well on a slope (one block every three, both axes), with the round square around: the
     * levelled area is a disc (every column within the paving radius plus ROUND_FLAT ends at the level, the roads of the square included,
     * and no column brought to the level lies further than three blocks past it), nothing changes past the round band,
     * no two neighbouring columns of the fade differ by more than a block, and the plan is the same twice.
     */
    static void roundPlotIsLevelAndSmooth() throws Exception {
        for (String path : new String[] {FOUNTAIN, WELL}) {
            BuildingTemplate t = PrefabAnchors.parse("Test/round", Files.readString(Path.of(path))).template();
            for (Rotation rot : new Rotation[] {Rotation.None, Rotation.Ninety}) {
                VillagePlan.Placed b = placedRound("well", t, 0, 0, rot);
                PathPainter.ColumnView view = columns((x, z) -> 100 + Math.floorDiv(x + z, 3));
                Set<Long> roads = roundSquare(b, t);
                PlotGround.Site site = PlotGround.Site.of(footprintsOf(b), roads, List.of(b), null);
                PlotGround.Work w = PlotGround.plan(b, t, view, site);
                check(w != null, "the round plot is levelled: " + path);
                eq(w.writes(), PlotGround.plan(b, t, view, site).writes());
                PathPainter.ColumnView after = applied(view, w.writes());
                double[] c = t.paving().world(b.rotation(), b.originX(), b.originZ());
                double flat = t.paving().r() + PlotGround.ROUND_FLAT;
                int level = w.groundY();
                int roadsLevelled = 0, changed = 0;
                for (int x = (int) c[0] - 26; x <= (int) c[0] + 26; x++) {
                    for (int z = (int) c[1] - 26; z <= (int) c[1] + 26; z++) {
                        double rho = Math.hypot(x - c[0], z - c[1]);
                        int y = after.surfaceY(x, z);
                        if (rho <= flat) {
                            eq(level, y);
                            roadsLevelled += roads.contains(key(x, z)) && view.surfaceY(x, z) != level ? 1 : 0;
                        } else if (y == level && view.surfaceY(x, z) != level) {
                            check(rho <= flat + 3, "a column brought to the level " + (rho - flat) + " blocks past the disc at " + x + " " + z + " (" + path + ")");
                        }
                        if (y != view.surfaceY(x, z)) {
                            check(rho <= flat + PlotGround.ROUND_FADE_MAX + 1, "a column changed past the round band at " + x + " " + z);
                            changed++;
                        }
                        for (int[] n : new int[][] {{1, 0}, {0, 1}}) {
                            int y2 = after.surfaceY(x + n[0], z + n[1]);
                            check(Math.abs(y - y2) <= 1, "a step of " + Math.abs(y - y2) + " at " + x + " " + z + " (" + path + ", " + rot + ")");
                        }
                    }
                }
                check(roadsLevelled > 10, "the square on the disc is levelled with the paving: " + roadsLevelled);
                check(changed > roadsLevelled, "the fade changes the slope around the disc");
            }
        }
    }

    /**
     * A cave under the levelled disc of the fountain: the cut opens its roof (the level is a block under the ground) and the cave is deeper
     * than the support rule looks; the column is filled, no hole is left in the disc nor in the fade.
     */
    static void roundPlotFillsACave() throws Exception {
        BuildingTemplate t = PrefabAnchors.parse("Test/round", Files.readString(Path.of(FOUNTAIN))).template();
        VillagePlan.Placed b = placedRound("fountain", t, 0, 0, Rotation.None);
        double[] c = t.paving().world(b.rotation(), b.originX(), b.originZ());
        double flat = t.paving().r() + PlotGround.ROUND_FLAT;
        int caveX = (int) Math.round(c[0] + flat - 1);
        int caveZ = (int) Math.round(c[1]);
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 100;
            }

            public String blockAt(int x, int y, int z) {
                boolean cave = Math.abs(x - caveX) <= 1 && Math.abs(z - caveZ) <= 1 && y >= 50 && y < 100;
                return y <= 100 && y > 0 && !cave ? "Soil_Grass" : "Empty";
            }
        };
        PlotGround.Work w = PlotGround.plan(b, t, view, 99, PlotGround.Site.of(footprintsOf(b), roundSquare(b, t), List.of(b), null));
        PathPainter.ColumnView after = applied(view, w.writes());
        for (int x = caveX - 1; x <= caveX + 1; x++) {
            for (int z = caveZ - 1; z <= caveZ + 1; z++) {
                if (Math.hypot(x - c[0], z - c[1]) <= flat) {
                    check(!after.blockAt(x, 99, z).equals("Empty"), "the cut opened the cave at " + x + " " + z);
                    check(!after.blockAt(x, 98, z).equals("Empty"), "the cave under the disc is filled at " + x + " " + z);
                }
            }
        }
    }

    /** The ground after the writes, as a view: blocks overlaid, surface = highest non-empty block that is not removable. */
    private static PathPainter.ColumnView applied(PathPainter.ColumnView base, List<PathPainter.BlockWrite>... lists) {
        java.util.Map<String, String> over = new java.util.HashMap<>();
        for (List<PathPainter.BlockWrite> l : lists) {
            for (PathPainter.BlockWrite w : l) {
                over.put(w.x() + "," + w.y() + "," + w.z(), w.block());
            }
        }
        return new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                for (int y = 200; y > 0; y--) {
                    String id = blockAt(x, y, z);
                    if (!id.equals("Empty") && !GenClear.removable(id)) {
                        return y;
                    }
                }
                return 0;
            }

            public String blockAt(int x, int y, int z) {
                String id = over.get(x + "," + y + "," + z);
                return id != null ? id : base.blockAt(x, y, z);
            }
        };
    }

    private static Set<Long> footprintsOf(VillagePlan.Placed... all) {
        Set<Long> out = new java.util.HashSet<>();
        for (VillagePlan.Placed p : all) {
            for (int x = p.minX(); x <= p.maxX(); x++) {
                for (int z = p.minZ(); z <= p.maxZ(); z++) {
                    out.add(PathPainter.key(x, z));
                }
            }
        }
        return out;
    }

    static void plotFadeSteps() {
        // Natural ground rises one block every two columns, a 3 block slope under the footprint.
        PathPainter.ColumnView view = columns((x, z) -> 119 + Math.floorDiv(x, 2));
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        VillagePlan.Placed neighbour = placed(14, 0, 7, 9);
        Set<Long> feet = footprintsOf(a, neighbour);
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, PlotGround.Site.of(feet, Set.of(), List.of(a, neighbour), null));
        check(w != null, "plot accepted");
        eq(120, w.groundY());
        PathPainter.ColumnView after = applied(view, w.writes());
        for (int x = -12; x <= 8; x++) {
            for (int z = -12; z <= 20; z++) {
                int h = after.surfaceY(x, z);
                check(Math.abs(h - after.surfaceY(x + 1, z)) <= 1, "no step above one block along x at " + x + "," + z);
                check(Math.abs(h - after.surfaceY(x, z + 1)) <= 1, "no step above one block along z at " + x + "," + z);
            }
        }
        // The levelled area is flat at the ground level, its corner is rounded (the corner of the plain rectangle is not levelled).
        eq(w.groundY(), after.surfaceY(-3, 4));
        eq(w.groundY(), after.surfaceY(3, -3));
        check(after.surfaceY(-3, -3) != w.groundY(), "the corner of the rectangle is rounded off");
        check(w.writes().stream().noneMatch(b -> b.x() >= 14 && b.x() <= 20 && b.z() >= 0 && b.z() <= 8), "neighbour footprint untouched");
    }

    static void plotFadeWidensWithTheGap() {
        // A 5 block gap under the plot: the writes reach further than for flat ground, never beyond FADE_MAX past the levelled area.
        PathPainter.ColumnView view = columns((x, z) -> x < 0 ? 114 : 120);
        PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), view, 120, java.util.Set.of());
        int reach = w.writes().stream().mapToInt(b -> -b.x()).max().orElse(0);
        check(reach >= 5 && reach <= PlotGround.MARGIN + PlotGround.FADE_MAX, "fade reach " + reach);
    }

    static void plotStaysInBounds() {
        PathPainter.ColumnView view = columns((x, z) -> 120 + Math.floorDiv(x, 2));
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, 123,
                PlotGround.Site.of(footprintsOf(a), Set.of(), List.of(a), new int[] {-2, 9, -2, 11}));
        check(w.writes().stream().allMatch(b -> b.x() >= -2 && b.x() <= 9 && b.z() >= -2 && b.z() <= 11), "writes stay in the bounds");
    }

    static void plotNeverWritesRoads() {
        PathPainter.ColumnView view = columns((x, z) -> 120 + Math.floorDiv(x, 2));
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        Set<Long> roads = new java.util.HashSet<>();
        for (int z = -8; z <= 20; z++) {
            roads.add(PathPainter.key(-2, z));
            roads.add(PathPainter.key(-3, z));
        }
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, 123, PlotGround.Site.of(footprintsOf(a), roads, List.of(a), null));
        check(!w.writes().isEmpty(), "writes");
        check(w.writes().stream().noneMatch(b -> roads.contains(PathPainter.key(b.x(), b.z()))), "road columns are not written");
    }

    // ---- structures: the earthworks never cut, fill over or bury a block that is not terrain or vegetation ----

    /** A hut of planks with a brick roof and an open interior on the natural ground of the columns x0..x1, z0..z1, and a log wall touching it. */
    private static List<PathPainter.BlockWrite> hut(PathPainter.ColumnView terrain, int x0, int x1, int z0, int z1, boolean logWall) {
        List<PathPainter.BlockWrite> cells = new java.util.ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int h = terrain.surfaceY(x, z);
                boolean inside = x > x0 && x < x1 && z > z0 && z < z1;
                for (int y = h + 1; y <= h + 3; y++) {
                    if (!inside) {
                        cells.add(new PathPainter.BlockWrite(x, y, z, "Wood_Softwood_Planks"));
                    }
                }
                cells.add(new PathPainter.BlockWrite(x, h + 4, z, "Rock_Volcanic_Brick"));
            }
        }
        if (logWall) {
            int h = terrain.surfaceY(x0 - 1, z0 + 2);
            for (int y = h + 1; y <= h + 3; y++) {
                cells.add(new PathPainter.BlockWrite(x0 - 1, y, z0 + 2, "Wood_Beech_Trunk"));
            }
        }
        return cells;
    }

    private static boolean inColumns(PathPainter.BlockWrite w, int x0, int x1, int z0, int z1) {
        return w.x() >= x0 && w.x() <= x1 && w.z() >= z0 && w.z() <= z1;
    }

    static void structureBlockTable() {
        for (String id : new String[] {"Wood_Softwood_Planks", "Wood_Hardwood_Beam", "Rock_Volcanic_Brick", "Soil_Clay_Brick", "Cloth_Roof_Leather",
                "Furniture_Crude_Torch", "Furniture_Village_Crate", "Deco_Rope", "Wood_Softwood_Fence", "*Wood_Softwood_Stairs"}) {
            check(Structures.is(id), id + " is a structure block");
        }
        for (String id : new String[] {"Soil_Grass", "Soil_Dirt", "Soil_Sand", "Soil_Gravel", "Soil_Snow", "Soil_Clay_Red", "Rock_Stone", "Rock_Marble",
                "Soil_Pathway", "Soil_Pathway_Half", "Plant_Grass_Sharp", "Plant_Leaves_Oak", "Wood_Oak_Trunk", "Deco_Bone_Full", "Rubble_Stone", "Empty"}) {
            check(!Structures.is(id), id + " is not a structure block");
        }
        check(!Structures.is(null), "null is not a structure block");
    }

    static void plotLeavesAStructureIntact() {
        PathPainter.ColumnView natural = columns((x, z) -> 120 + Math.floorDiv(x, 4));
        List<PathPainter.BlockWrite> hut = hut(natural, 14, 17, 2, 6, true);
        PathPainter.ColumnView view = applied(natural, hut);
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        Set<Long> feet = footprintsOf(a);
        PlotGround.Work open = PlotGround.plan(a, template(7, 9), view, 120, PlotGround.Site.of(feet, Set.of(), List.of(a), null));
        check(open.writes().stream().anyMatch(w -> inColumns(w, 13, 17, 2, 6)), "without protection the earthworks do reach the hut");
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, 120, PlotGround.Site.of(feet, Set.of(), List.of(a), null).protecting());
        check(w != null && !w.writes().isEmpty(), "plot planned next to the hut");
        check(w.writes().stream().noneMatch(b -> inColumns(b, 13, 17, 2, 6)), "no write in a column of the hut");
        java.util.Set<String> cells = new java.util.HashSet<>();
        for (PathPainter.BlockWrite c : hut) {
            cells.add(c.x() + "," + c.y() + "," + c.z());
        }
        check(w.writes().stream().noneMatch(b -> cells.contains(b.x() + "," + b.y() + "," + b.z())), "no cell of the hut is written");
        PathPainter.ColumnView after = applied(natural, w.writes());
        for (int x = -12; x <= 20; x++) {
            for (int z = -12; z <= 20; z++) {
                int h = after.surfaceY(x, z);
                check(Math.abs(h - after.surfaceY(x + 1, z)) <= 1, "fade around the hut: step along x at " + x + "," + z);
                check(Math.abs(h - after.surfaceY(x, z + 1)) <= 1, "fade around the hut: step along z at " + x + "," + z);
            }
        }
        eq(w.writes(), PlotGround.plan(a, template(7, 9), view, 120, PlotGround.Site.of(feet, Set.of(), List.of(a), null).protecting()).writes());
    }

    static void plotOverlappingAStructureIsDropped() {
        PathPainter.ColumnView natural = flatView(120, "Soil_Grass");
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        Set<Long> feet = footprintsOf(a);
        // a plank on the margin, a plank on the footprint
        for (int[] at : new int[][] {{-2, 3}, {3, 4}, {7, -2}}) {
            PathPainter.ColumnView view = applied(natural, List.of(new PathPainter.BlockWrite(at[0], 121, at[1], "Wood_Softwood_Planks")));
            PlotGround.Site site = PlotGround.Site.of(feet, Set.of(), List.of(a), null);
            check(PlotGround.plan(a, template(7, 9), view, site) != null, "unprotected, the plot is planned over the plank at " + at[0] + "," + at[1]);
            check(PlotGround.plan(a, template(7, 9), view, site.protecting()) == null, "the plot over the plank at " + at[0] + "," + at[1] + " is dropped");
            check(PlotGround.plan(a, template(7, 9), view, 120, site.protecting()) == null, "same at a recorded level at " + at[0] + "," + at[1]);
            check(PlotGround.structureCause(a, template(7, 9), view, site.protecting()) != null, "the cause is known at " + at[0] + "," + at[1]);
        }
        // a plank beyond the fade does not matter
        PathPainter.ColumnView far = applied(natural, List.of(new PathPainter.BlockWrite(30, 121, 3, "Wood_Softwood_Planks")));
        check(PlotGround.plan(a, template(7, 9), far, PlotGround.Site.of(feet, Set.of(), List.of(a), null).protecting()) != null, "a structure far away keeps the plot");
    }

    static void plotCutRefusedUnderTheGround() {
        // a brick floor buried under the soil of the margin: the cut would remove it, the plot is refused
        PathPainter.ColumnView natural = columns((x, z) -> 120);
        PathPainter.ColumnView view = applied(natural, List.of(new PathPainter.BlockWrite(-1, 119, 4, "Rock_Volcanic_Brick")));
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        PlotGround.Site site = PlotGround.Site.of(footprintsOf(a), Set.of(), List.of(a), null).protecting();
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), applied(natural, List.of(new PathPainter.BlockWrite(-1, 121, 4, "Wood_Softwood_Planks"))), 120, site);
        check(w == null, "a structure above the level in the margin refuses the plot");
        check(PlotGround.plan(a, template(7, 9), view, 120, site) != null, "a block under the level is not in the way");
    }

    static void roadNeverPaintedOverAStructure() {
        PathPainter.ColumnView natural = flatView(120, "Soil_Grass");
        PathPainter.ColumnView view = applied(natural, hut(natural, 8, 10, -1, 1, false));
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 20, 0, "street"), styles(), Set.of(), view, 11L);
        check(!w.isEmpty(), "the road is painted");
        check(w.stream().noneMatch(b -> inColumns(b, 8, 10, -1, 1)), "nothing is painted in a column of the hut");
        check(w.stream().anyMatch(b -> b.x() == 7 || b.x() == 11), "the road goes on beside it");
    }

    static void apronNeverOverAStructure() {
        PathPainter.ColumnView natural = flatView(120, "Soil_Grass");
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        List<String> blocks = List.of("Soil_Gravel", "Rock_Stone");
        PathPainter.ColumnView view = applied(natural, List.of(new PathPainter.BlockWrite(-1, 121, 4, "Wood_Softwood_Fence"),
                new PathPainter.BlockWrite(-1, 120, 5, "Soil_Clay_Brick")));
        check(Apron.plan(a, 120, natural, footprintsOf(a), blocks, 5, false).stream().anyMatch(w -> w.x() == -1 && (w.z() == 4 || w.z() == 5)), "control: the apron covers the column");
        List<PathPainter.BlockWrite> w = Apron.plan(a, 120, view, footprintsOf(a), blocks, 5, false);
        check(w.stream().noneMatch(b -> b.x() == -1 && (b.z() == 4 || b.z() == 5)), "no apron over a structure block or under a fence");
    }

    static void floatingKeepsAStructureOverhang() {
        PathPainter.ColumnView natural = columns((x, z) -> 100);
        // a ledge of planks with soil on it at (5, 102..103, 5), the ground under it cut by the unit
        PathPainter.ColumnView view = applied(natural, List.of(new PathPainter.BlockWrite(5, 102, 5, "Wood_Softwood_Planks"),
                new PathPainter.BlockWrite(5, 103, 5, "Soil_Dirt"), new PathPainter.BlockWrite(6, 102, 5, "Rock_Volcanic_Brick")));
        List<PathPainter.BlockWrite> cut = List.of(new PathPainter.BlockWrite(5, 100, 5, "Empty"), new PathPainter.BlockWrite(5, 101, 5, "Empty"),
                new PathPainter.BlockWrite(6, 101, 5, "Empty"));
        List<PathPainter.BlockWrite> gone = Floating.unsupported(cut, view, (x, z) -> true);
        check(gone.stream().noneMatch(b -> b.y() >= 102), "the structure overhang and what rests on it stay: " + gone);
        check(!Floating.terrain("Rock_Volcanic_Brick") && !Floating.terrain("Soil_Clay_Brick") && !Floating.terrain("Wood_Softwood_Planks"), "worked blocks are not terrain");
    }

    static void treeCutKeepsTheLogsOfAHut() {
        Trees hut = new Trees();
        for (int y = 1; y <= 3; y++) {
            hut.put(0, y, 0, "Wood_Beech_Trunk");
        }
        hut.put(1, 2, 0, "Wood_Softwood_Planks");
        check(hut.cut(List.of(new TreeCut.Touched(0, 2, 0, true))) == 0, "wood that touches planks is part of the hut and stays");
        Trees tree = new Trees();
        for (int y = 1; y <= 3; y++) {
            tree.put(0, y, 0, "Wood_Beech_Trunk");
        }
        check(tree.cut(List.of(new TreeCut.Touched(0, 2, 0, true))) == 3, "control: the same logs without a wall are a tree and go");
        Trees floating = new Trees();
        for (int y = 5; y <= 7; y++) {
            floating.put(0, y, 0, "Wood_Beech_Trunk");
        }
        floating.put(1, 6, 0, "Furniture_Crude_Torch");
        check(floating.cut(List.of(new TreeCut.Touched(0, 6, 0, true))) == 0, "logs that touch a torch bracket or a rope are kept even unsupported");
    }

    static void plotAccessPathIsOnTheLevel() {
        // The anchor is one block south of the footprint, the lane runs south from it.
        VillagePlan.Placed a = new VillagePlan.Placed("house", "p", 0, 0, Rotation.None, 3, 9, 0, 6, 0, 8);
        PathPainter.ColumnView view = columns((x, z) -> 123 - Math.min(5, Math.max(0, z - 9)));
        Set<Long> roads = new java.util.HashSet<>();
        for (int z = 9; z <= 20; z++) {
            roads.add(PathPainter.key(3, z));
            roads.add(PathPainter.key(4, z));
        }
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, 123, PlotGround.Site.of(footprintsOf(a), roads, List.of(a), null));
        PathPainter.ColumnView after = applied(view, w.writes());
        for (int z = 9; z <= 11; z++) {
            eq(123, after.surfaceY(3, z));
        }
        check(after.surfaceY(3, 16) < 123, "the slope is caught further along the lane");
    }

    static void plotPlansTwoCloseBuildingsWithoutHole() {
        // Two plots 4 columns apart, 4 blocks of difference between them: whatever the order, no cavity and no write on the other footprint.
        PathPainter.ColumnView view = columns((x, z) -> x <= 8 ? 120 : 124);
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        VillagePlan.Placed b = placed(10, 0, 7, 9);
        Set<Long> feet = footprintsOf(a, b);
        PlotGround.Site site = PlotGround.Site.of(feet, Set.of(), List.of(a, b), null);
        PlotGround.Work wa = PlotGround.plan(a, template(7, 9), view, 120, site);
        PlotGround.Work wb = PlotGround.plan(b, template(7, 9), view, 124, site);
        check(wa.writes().stream().noneMatch(w -> feet.contains(PathPainter.key(w.x(), w.z())) && !(w.x() <= 6)), "A leaves the footprint of B");
        check(wb.writes().stream().noneMatch(w -> w.x() <= 6 && w.z() >= 0 && w.z() <= 8), "B leaves the footprint of A");
        java.util.Set<String> seenColumns = new java.util.HashSet<>();
        for (PathPainter.BlockWrite w : wa.writes()) {
            seenColumns.add(w.x() + "," + w.z());
        }
        for (PathPainter.BlockWrite w : wb.writes()) {
            check(!seenColumns.contains(w.x() + "," + w.z()), "a column is written by one plot only: " + w.x() + "," + w.z());
        }
        for (PathPainter.ColumnView after : List.of(applied(view, wa.writes(), wb.writes()), applied(view, wb.writes(), wa.writes()))) {
            for (int x = -12; x <= 28; x++) {
                for (int z = -12; z <= 20; z++) {
                    int top = after.surfaceY(x, z);
                    for (int y = 100; y <= top; y++) {
                        check(!after.blockAt(x, y, z).equals("Empty"), "cavity at " + x + "," + y + "," + z);
                    }
                }
            }
        }
    }

    static void plotRestoresTheNaturalSurface() {
        // Sand on top of dirt: every column the plot changes ends with sand on top, and pebbles are gone from the levelled area and the fade.
        PathPainter.ColumnView base = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 120 + switch (Math.floorMod(x + 2 * z, 5)) {
                    case 0 -> 2;
                    case 3 -> -2;
                    default -> 0;
                };
            }

            public String blockAt(int x, int y, int z) {
                int h = surfaceY(x, z);
                if (y == h + 1 && Math.floorMod(x * 7 + z * 3, 4) == 0) {
                    return "Rubble_Stone";
                }
                return y > h ? "Empty" : y == h ? "Soil_Sand" : "Soil_Dirt";
            }
        };
        PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), base);
        check(w != null, "plot accepted");
        PathPainter.ColumnView after = applied(base, w.writes());
        for (int x = -6; x <= 12; x++) {
            for (int z = -6; z <= 15; z++) {
                final int fx = x;
                final int fz = z;
                boolean changed = w.writes().stream().anyMatch(b -> b.x() == fx && b.z() == fz && !b.block().equals("Empty"));
                if (changed) {
                    int h = after.surfaceY(x, z);
                    eq("Soil_Sand", after.blockAt(x, h, z));
                }
            }
        }
        for (int x = -6; x <= 12; x++) {
            check(!after.blockAt(x, after.surfaceY(x, 4) + 1, 4).startsWith("Rubble_"), "pebble left at " + x + ",4");
        }
        for (int z = -6; z <= 15; z++) {
            check(!after.blockAt(3, after.surfaceY(3, z) + 1, z).startsWith("Rubble_"), "pebble left at 3," + z);
        }
    }

    static void plotReplantsLikeTheSurroundings() {
        PathPainter.ColumnView base = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 120 + switch (Math.floorMod(x + z, 4)) {
                    case 0 -> 2;
                    case 2 -> -2;
                    default -> 0;
                };
            }

            public String blockAt(int x, int y, int z) {
                int h = surfaceY(x, z);
                if (y == h + 1) {
                    int r = Math.floorMod(x * 7919 + z * 104729, 10);
                    return r < 2 ? "Plant_Grass_Lush" : r < 4 ? "Plant_Flower_Common_Red" : "Empty";
                }
                return y > h ? "Empty" : "Soil_Grass";
            }
        };
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        Set<Long> roads = new java.util.HashSet<>();
        for (int z = -8; z <= 20; z++) {
            roads.add(PathPainter.key(-3, z));
        }
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), base, 120, PlotGround.Site.of(footprintsOf(a), roads, List.of(a), null));
        int planted = 0;
        int columns = 0;
        java.util.Set<String> kinds = new java.util.HashSet<>();
        for (PathPainter.BlockWrite b : w.writes()) {
            if (b.block().startsWith("Plant_")) {
                planted++;
                kinds.add(b.block());
                check(b.x() < 0 || b.x() > 6 || b.z() < 0 || b.z() > 8, "no plant on the footprint");
                check(!roads.contains(PathPainter.key(b.x(), b.z())), "no plant on a road");
                check(b.y() == applied(base, w.writes()).surfaceY(b.x(), b.z()) + 1, "a plant stands on the surface, one block high");
                check(b.y() <= base.surfaceY(b.x(), b.z()) || base.blockAt(b.x(), b.y(), b.z()).equals("Empty") || GenClear.removable(base.blockAt(b.x(), b.y(), b.z())), "a plant goes into an empty or removable cell");
            }
        }
        java.util.Set<String> cols = new java.util.HashSet<>();
        for (PathPainter.BlockWrite b : w.writes()) {
            cols.add(b.x() + "," + b.z());
        }
        columns = cols.size();
        double density = planted / (double) columns;
        check(planted > 20 && density > 0.1 && density < 0.6, "density about the sampled 0.4 of the surroundings: " + density);
        check(kinds.equals(Set.of("Plant_Grass_Lush", "Plant_Flower_Common_Red")), "the kinds of the surroundings: " + kinds);
        // The same plot gives the same plants.
        PlotGround.Work again = PlotGround.plan(a, template(7, 9), base, 120, PlotGround.Site.of(footprintsOf(a), roads, List.of(a), null));
        eq(w.writes(), again.writes());
    }

    // ---- paths: nothing is ever dug out of the terrain ----

    static void pathNeverDigsTheGround() {
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 120 + (Math.floorMod(x * 3 + z, 7) == 0 ? 1 : 0) + (x > 15 ? 1 : 0);
            }

            public String blockAt(int x, int y, int z) {
                int h = surfaceY(x, z);
                if (y == h + 1) {
                    return switch (Math.floorMod(x + 2 * z, 5)) {
                        case 0 -> "Plant_Grass_Lush";
                        case 1 -> "Rubble_Stone";
                        default -> "Empty";
                    };
                }
                return y > h ? "Empty" : "Soil_Grass";
            }
        };
        for (long seed = 0; seed < 20; seed++) {
            List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 40, 0, "street"), styles(), Set.of(PathPainter.key(20, 0)), view, seed);
            for (PathPainter.BlockWrite b : w) {
                int h = view.surfaceY(b.x(), b.z());
                check(b.y() >= h, "no write below the surface at " + b.x() + "," + b.y() + "," + b.z());
                if (b.block().equals("Empty")) {
                    check(b.y() > h && GenClear.removable(view.blockAt(b.x(), b.y(), b.z())), "air only over removable plants at " + b.x() + "," + b.y() + "," + b.z());
                }
            }
        }
    }

    static void pathClearsPebblesBesideTheRoad() {
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 120;
            }

            public String blockAt(int x, int y, int z) {
                return y <= 120 ? "Soil_Grass" : y == 121 ? "Rubble_Stone" : "Empty";
            }
        };
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 20, 0, "street"), styles(), Set.of(), view, 5L);
        for (int z : new int[] {-3, -2, 2, 3}) {
            int zz = z;
            check(w.stream().anyMatch(b -> b.x() == 10 && b.z() == zz && b.y() == 121 && !b.block().startsWith("Rubble_")), "pebble beside the road replaced at z " + z);
        }
    }

    // ---- trees ----

    /** A world of air over soil up to y 0, with trees put in by hand. */
    private static final class Trees implements TreeCut.Blocks {
        final java.util.Map<Long, String> blocks = new java.util.HashMap<>();

        void put(int x, int y, int z, String id) {
            blocks.put(TreeCut.key(x, y, z), id);
        }

        void tree(int x, int z, int height, int crown) {
            for (int y = 1; y <= height; y++) {
                put(x, y, z, "Wood_Oak_Trunk");
            }
            for (int dx = -crown; dx <= crown; dx++) {
                for (int dy = -1; dy <= 2; dy++) {
                    for (int dz = -crown; dz <= crown; dz++) {
                        if ((dx != 0 || dz != 0 || dy > 0) && blocks.get(TreeCut.key(x + dx, height + dy, z + dz)) == null) {
                            put(x + dx, height + dy, z + dz, "Plant_Leaves_Oak");
                        }
                    }
                }
            }
        }

        public String at(int x, int y, int z) {
            String id = blocks.get(TreeCut.key(x, y, z));
            return id != null ? id : y <= 0 ? "Soil_Grass" : "Empty";
        }

        public boolean solid(int x, int y, int z) {
            String id = at(x, y, z);
            return !id.equals("Empty") && !GenClear.removable(id);
        }

        public boolean inside(int x, int z) {
            return Math.abs(x) <= 200 && Math.abs(z) <= 200;
        }

        long count() {
            return blocks.values().stream().filter(id -> GenClear.isTree(id)).count();
        }

        /** Applies the cutter to the touched cells, erasing what it says. */
        int cut(List<TreeCut.Touched> touched) {
            int erased = 0;
            for (int[] e : new TreeCut.Cutter(this, touched).evaluate(touched).erase()) {
                blocks.remove(TreeCut.key(e[0], e[1], e[2]));
                erased++;
            }
            return erased;
        }
    }

    static void settlementSettleCoversTheChunksOfThePlanWithItsMargin() {
        // chunks are 32 blocks wide
        List<int[]> a = SettlementSettle.chunks(0, 0, 31, 31, SettlementSettle.MARGIN);
        eq(9, a.size());
        check(a.get(0)[0] == -1 && a.get(0)[1] == -1 && a.get(8)[0] == 1 && a.get(8)[1] == 1, "chunks -1 to 1 on both axes");
        List<int[]> b = SettlementSettle.chunks(-33, -1, -33, -1, 0);
        eq(1, b.size());
        check(b.get(0)[0] == -2 && b.get(0)[1] == -1, "negative coordinates floor to their chunk: " + b.get(0)[0] + "," + b.get(0)[1]);
        // a village plan of 200 blocks and its margin
        int n = SettlementSettle.chunks(-100, -100, 100, 100, SettlementSettle.MARGIN).size();
        check(n >= 49 && n <= 100, "chunks of a large village: " + n);
    }

    static void settlementSettleSliceStopsAtTheDeadlineInsideASection() {
        List<int[]> chunks = SettlementSettle.chunks(0, 0, 0, 0, 0);
        eq(1, chunks.size());
        long[] now = {0};
        // every section holds 10 blocks to mark, one per time unit, a section ends when its ten are marked
        SettlementSettle.Marker marker = (cx, cy, cz, state, deadline) -> {
            int n = 0;
            while (state[0] < 9) {
                state[0]++;
                now[0]++;
                n++;
                if (now[0] >= deadline && state[0] < 9) {
                    return n;
                }
            }
            state[1] = 1;
            return n;
        };
        SettlementSettle.Slicer slicer = new SettlementSettle.Slicer(chunks, marker, () -> now[0]);
        int slices = 0;
        long worst = 0;
        while (true) {
            long start = now[0];
            boolean done = slicer.runSlice(start + 4);
            worst = Math.max(worst, now[0] - start);
            slices++;
            check(slices < 1000, "the walk ends");
            if (done) {
                break;
            }
        }
        eq(SettlementSettle.SECTIONS, slicer.sections);
        eq(100L, slicer.blocks);
        check(worst <= 4, "no slice goes past its deadline by more than the unit of work: " + worst);
        check(slices >= 25, "the work is spread over many slices: " + slices);
    }

    static void treeCrownLeftAfterTrunkCutIsRemoved() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 2);
        long before = w.count();
        // The plot removed the lower trunk (y 1 to 4).
        List<TreeCut.Touched> touched = new java.util.ArrayList<>();
        for (int y = 1; y <= 4; y++) {
            w.blocks.remove(TreeCut.key(0, y, 0));
            touched.add(new TreeCut.Touched(0, y, 0, true));
        }
        w.cut(touched);
        eq(0L, w.count());
        check(before > 50, "a real tree was built");
    }

    static void treeWithTouchedTrunkIsRemovedWholeEvenOnSolidGround() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 2);
        // A fill replaced the base cell with soil: the trunk above stands on it, but it was cut.
        w.put(0, 1, 0, "Soil_Grass");
        w.put(0, 2, 0, "Soil_Grass");
        w.blocks.remove(TreeCut.key(0, 3, 0));
        w.cut(List.of(new TreeCut.Touched(0, 3, 0, true)));
        eq(0L, w.count());
    }

    static void treeNotTouchedStays() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 2);
        w.tree(30, 30, 8, 2);
        long other = w.count() / 2;
        w.blocks.remove(TreeCut.key(0, 2, 0));
        w.cut(List.of(new TreeCut.Touched(0, 2, 0, true)));
        eq(other, w.count());
        check(w.at(30, 4, 30).equals("Wood_Oak_Trunk"), "far tree intact");
    }

    static void treeTrimmedCrownOnlyKeepsTheTree() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 2);
        // The plot cut leaves at one side: the trunk is intact on the ground, the tree stays.
        w.blocks.remove(TreeCut.key(2, 8, 0));
        w.cut(List.of(new TreeCut.Touched(2, 8, 0, false)));
        check(w.at(0, 1, 0).equals("Wood_Oak_Trunk") && w.at(0, 8, 0).equals("Wood_Oak_Trunk"), "trunk kept");
        check(w.at(1, 8, 0).equals("Plant_Leaves_Oak"), "leaves near the trunk kept");
    }

    static void treeSharedCanopyStaysWithTheOtherTrunk() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 3);
        w.tree(4, 0, 8, 3);
        List<TreeCut.Touched> touched = new java.util.ArrayList<>();
        for (int y = 1; y <= 3; y++) {
            w.blocks.remove(TreeCut.key(0, y, 0));
            touched.add(new TreeCut.Touched(0, y, 0, true));
        }
        w.cut(touched);
        check(w.at(0, 8, 0).equals("Empty"), "the cut tree is gone");
        check(w.at(4, 5, 0).equals("Wood_Oak_Trunk") && w.at(4, 8, 0).equals("Wood_Oak_Trunk"), "the other trunk stays");
        check(w.at(5, 8, 0).equals("Plant_Leaves_Oak"), "its crown stays");
    }

    static void treeFloatingGroupOnNothingIsRemoved() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 2);
        // The ground under the trunk was dug away and the trunk base removed too: seeds at the soil.
        for (int y = -2; y <= 1; y++) {
            w.blocks.put(TreeCut.key(0, y, 0), "Empty");
        }
        w.cut(List.of(new TreeCut.Touched(0, 1, 0, true)));
        eq(0L, w.count());
    }

    static void treeGroupBoundsAreRespected() {
        Trees tall = new Trees();
        for (int y = 1; y <= 110; y++) {
            tall.put(0, y, 0, "Wood_Oak_Trunk");
        }
        TreeCut.Result t = new TreeCut.Cutter(tall, List.of(new TreeCut.Touched(0, 30, 0, true))).evaluate(List.of(new TreeCut.Touched(0, 30, 0, true)));
        eq(1, t.tooBig());
        check(t.erase().isEmpty(), "a wood component over the height bound is left alone");
    }

    static void treeHugeCanopyStillRemovesTheTouchedTrunk() {
        Trees w = new Trees();
        for (int y = 1; y <= 4; y++) {
            w.put(0, y, 0, "Wood_Oak_Trunk");
        }
        for (int x = -35; x < 35; x++) {
            for (int z = -35; z < 35; z++) {
                w.put(x, 5, z, "Plant_Leaves_Oak");
            }
        }
        w.blocks.remove(TreeCut.key(0, 2, 0));
        w.cut(List.of(new TreeCut.Touched(0, 2, 0, true)));
        check(w.at(0, 1, 0).equals("Empty") && w.at(0, 3, 0).equals("Empty") && w.at(0, 4, 0).equals("Empty"), "the trunk is gone");
        check(w.at(0, 5, 0).equals("Empty"), "the leaves over it, held by nothing, are gone");
        check(w.at(30, 5, 30).equals("Empty") && w.at(-35, 5, -35).equals("Empty"), "every leaf joined to the tree, held by nothing, is gone");
    }

    static void treeTooBigLeafSearchCutsTheNearLeaves() {
        Trees w = new Trees();
        for (int y = 1; y <= 4; y++) {
            w.put(0, y, 0, "Wood_Oak_Trunk");
        }
        for (int x = -50; x < 50; x++) {
            for (int z = -50; z < 50; z++) {
                w.put(x, 5, z, "Plant_Leaves_Oak");
            }
        }
        w.blocks.remove(TreeCut.key(0, 2, 0));
        TreeCut.Result r = new TreeCut.Cutter(w, List.of(new TreeCut.Touched(0, 2, 0, true))).evaluate(List.of(new TreeCut.Touched(0, 2, 0, true)));
        eq(0, r.tooBig());
        java.util.Set<String> gone = new java.util.HashSet<>();
        for (int[] e : r.erase()) {
            gone.add(e[0] + "," + e[1] + "," + e[2]);
        }
        check(gone.contains("0,1,0") && gone.contains("0,3,0") && gone.contains("0,4,0"), "the wood goes");
        check(gone.contains("0,5,0") && gone.contains("9,5,0") && gone.contains("-9,5,0"), "the leaves within nine steps of the wood go");
        check(!gone.contains("10,5,0") && !gone.contains("40,5,40"), "the leaves further than that stay: " + r.erase().size());
    }

    static void treeInAForestCanopyIsCutWithoutTheCanopy() {
        Trees w = new Trees();
        int n = 14, step = 5;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                w.tree(i * step, j * step, 8, 3);
            }
        }
        int cx = 7 * step, cz = 7 * step;
        List<TreeCut.Touched> touched = new java.util.ArrayList<>();
        for (int y = 1; y <= 4; y++) {
            w.blocks.remove(TreeCut.key(cx, y, cz));
            touched.add(new TreeCut.Touched(cx, y, cz, true));
        }
        long leaves = w.blocks.values().stream().filter(GenClear::isLeaf).count();
        check(leaves > 2 * TreeCut.MAX_LEAVES, "the canopy is one mass of more leaves than a search takes: " + leaves);
        TreeCut.Result r = new TreeCut.Cutter(w, touched).evaluate(touched);
        eq(0, r.tooBig());
        for (int[] e : r.erase()) {
            w.blocks.remove(TreeCut.key(e[0], e[1], e[2]));
        }
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                boolean cut = i == 7 && j == 7;
                check(w.at(i * step, 8, j * step).equals(cut ? "Empty" : "Wood_Oak_Trunk"), "trunk " + i + "," + j + (cut ? " goes" : " stays"));
            }
        }
        check(w.at(cx, 9, cz).equals("Empty"), "the leaves over the cut trunk, held by no wood, go");
        check(w.at(cx + 4, 8, cz).equals("Plant_Leaves_Oak") && w.at(cx - 4, 8, cz).equals("Plant_Leaves_Oak"), "the leaves a neighbour holds stay");
        check(r.erase().size() < 700, "only the cut tree and the leaves around it: " + r.erase().size());
        int floating = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int y = 7; y <= 10; y++) {
                    if (GenClear.isLeaf(w.at(cx + dx, y, cz + dz)) && !heldWithinReach(w, cx + dx, y, cz + dz)) {
                        floating++;
                    }
                }
            }
        }
        eq(0, floating);
    }

    /** True when wood touches the leaf or a leaf at most LEAF_REACH leaf steps away, through leaves. */
    private static boolean heldWithinReach(Trees w, int x, int y, int z) {
        java.util.Set<Long> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        queue.add(new int[] {x, y, z, 1});
        seen.add(TreeCut.key(x, y, z));
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        String id = w.at(c[0] + dx, c[1] + dy, c[2] + dz);
                        if (GenClear.isWood(id)) {
                            return true;
                        }
                        if (GenClear.isLeaf(id) && c[3] < TreeCut.LEAF_REACH && seen.add(TreeCut.key(c[0] + dx, c[1] + dy, c[2] + dz))) {
                            queue.add(new int[] {c[0] + dx, c[1] + dy, c[2] + dz, c[3] + 1});
                        }
                    }
                }
            }
        }
        return false;
    }

    /** The blocks of a game tree prefab as {x, y, z, wood ? 1 : 0} and names, from Assets.zip (null when it is not on this machine). */
    private static Map<int[], String> gameTree(String prefab) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(System.getProperty("user.home") + "/repositories/hytale/server-ref/Assets.zip")) {
            var entry = zip.getEntry("Server/Prefabs/Trees/" + prefab);
            BsonDocument doc = BsonDocument.parse(new String(zip.getInputStream(entry).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            Map<int[], String> out = new java.util.LinkedHashMap<>();
            for (var b : doc.getArray("blocks")) {
                BsonDocument d = b.asDocument();
                out.put(new int[] {d.getNumber("x").intValue(), d.getNumber("y").intValue(), d.getNumber("z").intValue()}, d.getString("name").getValue());
            }
            return out;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * A forest of game tree prefabs on a grid with touching crowns, one tree cut at its foot: no leaf of the cut tree is left without wood
     * within LEAF_REACH steps, the neighbours keep their trunks, the canopy search is not thrown away.
     */
    static void treeCutInAForestOfGamePrefabsLeavesNoFloatingLeaf() {
        String[][] forests = {
                {"Fir/Stage_3/Fir_Stage3_001.prefab.json", "Fir/Stage_2/Fir_Stage2_001.prefab.json", "Fir/Stage_3/Fir_Stage3_002.prefab.json", "Fir/Stage_2/Fir_Stage2_002.prefab.json", "7"},
                {"Redwood/Stage_3/Redwood_Stage3_001.prefab.json", "Redwood/Stage_2/Redwood_Stage2_001.prefab.json", "Redwood/Stage_1/Redwood_Stage1_001.prefab.json", "Redwood/Stage_3/Redwood_Stage3_001.prefab.json", "10"},
                {"Cedar/Stage_3/Cedar_Stage3_001.prefab.json", "Cedar/Stage_2/Cedar_Stage2_001.prefab.json", "Cedar/Stage_3/Cedar_Stage3_002.prefab.json", "Cedar/Stage_2/Cedar_Stage2_002.prefab.json", "8"},
                {"Birch/Stage_3/Birch_Stage3_001.prefab.json", "Birch/Stage_3/Birch_Stage3_002.prefab.json", "Birch/Stage_2/Birch_Stage2_001.prefab.json", "Birch/Stage_3/Birch_Stage3_003.prefab.json", "9"},
                {"Aspen/Stage_3/Aspen_Stage3_001.prefab.json", "Aspen/Stage_2/Aspen_Stage2_001.prefab.json", "Aspen/Stage_3/Aspen_Stage3_002.prefab.json", "Aspen/Stage_2/Aspen_Stage2_002.prefab.json", "9"},
                {"Azure/Stage_3/Azure_Stage3_001.prefab.json", "Azure/Stage_2/Azure_Stage2_001.prefab.json", "Azure/Stage_3/Azure_Stage3_001.prefab.json", "Azure/Stage_2/Azure_Stage2_001.prefab.json", "10"},
                {"Oak/Stage_4/Oak_Stage4_001.prefab.json", "Oak/Stage_3/Oak_Stage3_001.prefab.json", "Oak/Stage_4/Oak_Stage4_002.prefab.json", "Oak/Stage_3/Oak_Stage3_002.prefab.json", "10"},
                {"Oak/Stage_4/Oak_Stage4_003.prefab.json", "Oak/Stage_3/Oak_Stage3_003.prefab.json", "Oak/Stage_5/Oak_Stage5_001.prefab.json", "Oak/Stage_4/Oak_Stage4_004.prefab.json", "11"}};
        for (String[] forest : forests) {
            int step = Integer.parseInt(forest[4]);
            List<Map<int[], String>> prefabs = new java.util.ArrayList<>();
            for (int i = 0; i < 4; i++) {
                Map<int[], String> t = gameTree(forest[i]);
                if (t == null) {
                    System.out.println("game tree prefabs not checked (Assets.zip not on this machine)");
                    return;
                }
                prefabs.add(t);
            }
            Trees w = new Trees();
            int n = 5;
            int minWood = Integer.MAX_VALUE;
            for (var t : prefabs) {
                for (var e : t.entrySet()) {
                    if (GenClear.isWood(e.getValue())) {
                        minWood = Math.min(minWood, e.getKey()[1]);
                    }
                }
            }
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    for (var e : prefabs.get((i * 3 + j) % 4).entrySet()) {
                        w.put(i * step + e.getKey()[0], e.getKey()[1] - minWood + 1, j * step + e.getKey()[2], e.getValue());
                    }
                }
            }
            int cx = 2 * step, cz = 2 * step;
            List<TreeCut.Touched> touched = new java.util.ArrayList<>();
            for (var e : prefabs.get((2 * 3 + 2) % 4).entrySet()) {
                int y = e.getKey()[1] - minWood + 1;
                if (GenClear.isWood(e.getValue()) && y <= 4) {
                    int x = cx + e.getKey()[0], z = cz + e.getKey()[2];
                    if (w.blocks.remove(TreeCut.key(x, y, z)) != null) {
                        touched.add(new TreeCut.Touched(x, y, z, true));
                    }
                }
            }
            check(!touched.isEmpty(), "the trunk of the tree at the middle was found");
            java.util.Set<Long> own = new java.util.HashSet<>();
            for (var e : prefabs.get((2 * 3 + 2) % 4).entrySet()) {
                if (GenClear.isLeaf(e.getValue())) {
                    own.add(TreeCut.key(cx + e.getKey()[0], e.getKey()[1] - minWood + 1, cz + e.getKey()[2]));
                }
            }
            TreeCut.Result r = new TreeCut.Cutter(w, touched).evaluate(touched);
            check(r.tooBig() == 0, forest[0] + ": tooBig " + r.tooBig() + ", erase " + r.erase().size());
            for (int[] e : r.erase()) {
                w.blocks.remove(TreeCut.key(e[0], e[1], e[2]));
            }
            int floating = 0, left = 0;
            for (long k : own) {
                int x = (int) (k >> 38), y = (int) (k & 0xFFF), z = (int) ((k >> 12) & 0x3FFFFFF);
                x = x << 6 >> 6;
                z = z << 6 >> 6;
                if (GenClear.isLeaf(w.at(x, y, z))) {
                    left++;
                    if (!heldWithinReach(w, x, y, z)) {
                        floating++;
                    }
                }
            }
            System.out.println("game prefab forest " + forest[0] + ": erased " + r.erase().size() + " cells, " + left + " leaves of the cut crown left, " + floating + " without wood");
            eq(0, floating);
        }
    }

    /** A tree batch of a continuous canopy read through a planning unit: same cells as the direct search, few reads per batch. */
    static void treeBatchInACanopyReadsOnlyNearTheTree() {
        Trees w = new Trees();
        int n = 14, step = 5;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                w.tree(i * step, j * step, 8, 3);
            }
        }
        int cx = 7 * step, cz = 7 * step;
        List<TreeCut.Touched> touched = new java.util.ArrayList<>();
        List<int[]> seeds = new java.util.ArrayList<>();
        for (int y = 1; y <= 4; y++) {
            w.blocks.remove(TreeCut.key(cx, y, cz));
            touched.add(new TreeCut.Touched(cx, y, cz, true));
            seeds.add(new int[] {cx, y, cz});
        }
        List<int[]> direct = new TreeCut.Cutter(w, touched).evaluate(touched).erase();
        int[] reads = {0};
        CellCache.Source source = (x, y, z, into) -> {
            reads[0]++;
            into.put(TreeCut.key(x, y, z), w.at(x, y, z), CellCache.LOADED | (w.solid(x, y, z) ? CellCache.SOLID : 0));
        };
        CellView[] current = new CellView[1];
        TreeCut.Cutter cutter = new TreeCut.Cutter(new TreeCut.Blocks() {
            public String at(int x, int y, int z) { return current[0].at(x, y, z); }
            public boolean solid(int x, int y, int z) { return current[0].solid(x, y, z); }
            public boolean inside(int x, int z) { return w.inside(x, z); }
        }, touched);
        int[] stats = new int[2];
        TreeCut.Result r = planOffThread(new PlanUnit<>(v -> {
            cutter.rollback();
            cutter.mark();
            current[0] = v;
            return cutter.evaluate(touched);
        }, (x, z) -> 0, 0, 220, PlanUnit.Ahead.TREE, Runnable::run).around(seeds), source, 1024, stats);
        check(r != null, "the unit does not give up");
        eq(direct.size(), r.erase().size());
        long leaves = w.blocks.values().stream().filter(GenClear::isLeaf).count();
        check(reads[0] < leaves / 2, "the batch reads " + reads[0] + " cells of a canopy of " + leaves + " leaves");
        check(stats[1] <= 1024 && stats[0] <= 6, "within the budget of a tick and a few rounds: reads per tick " + stats[1] + ", rounds " + stats[0]);
        System.out.println("tree batch in a canopy of " + leaves + " leaves: " + reads[0] + " cells read, " + stats[0] + " rounds, worst tick " + stats[1] + " reads");
    }

    static void treeNeighbourOfABigTreeIsJudgedOnItsOwn() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 2);
        for (int x = 100; x < 190; x++) {
            for (int z = -50; z < 50; z++) {
                w.put(x, 20, z, "Plant_Leaves_Oak");
            }
        }
        for (int y = 1; y <= 12; y++) {
            w.put(95, y, 0, "Wood_Oak_Trunk");
        }
        w.put(96, 12, 0, "Plant_Leaves_Oak");
        for (int x = 97; x < 100; x++) {
            w.put(x, 12, 0, "Plant_Leaves_Oak");
        }
        List<TreeCut.Touched> touched = new java.util.ArrayList<>();
        for (int y = 1; y <= 4; y++) {
            w.blocks.remove(TreeCut.key(0, y, 0));
            touched.add(new TreeCut.Touched(0, y, 0, true));
        }
        touched.add(new TreeCut.Touched(95, 5, 0, true));
        w.blocks.remove(TreeCut.key(95, 5, 0));
        w.cut(touched);
        eq(0L, w.blocks.entrySet().stream().filter(e -> (int) (e.getKey() >> 38) < 50 && GenClear.isTree(e.getValue())).count());
    }

    static void treeFarTipLeavesGoWithTheTree() {
        // A conifer-like tree: leaves hang at the end of a long branch, further than 4 steps from the trunk through leaves, but joined.
        Trees w = new Trees();
        for (int y = 1; y <= 10; y++) {
            w.put(0, y, 0, "Wood_Oak_Trunk");
        }
        for (int x = 1; x <= 12; x++) {
            w.put(x, 8, 0, "Wood_Oak_Branch_Long");
        }
        for (int x = 1; x <= 14; x++) {
            w.put(x, 9, 0, "Plant_Leaves_Oak");
        }
        w.blocks.remove(TreeCut.key(0, 2, 0));
        w.cut(List.of(new TreeCut.Touched(0, 2, 0, true), new TreeCut.Touched(0, 1, 0, true)));
        eq(0L, w.count());
    }

    static void treeTouchingCrownsOnlyTheCutTreeGoes() {
        Trees w = new Trees();
        w.tree(0, 0, 8, 3);
        w.tree(5, 0, 8, 3);
        w.tree(10, 0, 8, 3);
        List<TreeCut.Touched> touched = new java.util.ArrayList<>();
        w.blocks.remove(TreeCut.key(5, 3, 0));
        touched.add(new TreeCut.Touched(5, 3, 0, true));
        w.cut(touched);
        check(w.at(0, 8, 0).equals("Wood_Oak_Trunk") && w.at(10, 8, 0).equals("Wood_Oak_Trunk"), "the other trunks stay");
        check(w.at(5, 8, 0).equals("Empty") && w.at(5, 1, 0).equals("Empty") && w.at(5, 4, 0).equals("Empty"), "the cut tree is gone");
        check(w.at(-3, 8, 0).equals("Plant_Leaves_Oak") && w.at(13, 8, 0).equals("Plant_Leaves_Oak"), "their outer leaves stay");
    }

    static void pathRegionsGiveTheSameRoadAsTheWholeNetwork() {
        for (long seed = 0; seed < 6; seed++) {
            VillagePlan p;
            try {
                p = plan(seed);
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
            if (p == null) {
                continue;
            }
            PathPainter.ColumnView view = stepView(120, 122, 40, "Soil_Grass");
            PathPainter.Painter painter = PathPainter.prepare(p.roads(), styles(), Set.of());
            Set<PathPainter.BlockWrite> whole = new java.util.HashSet<>(painter.paint(view, seed, null));
            Set<PathPainter.BlockWrite> parts = new java.util.HashSet<>();
            List<PathPainter.Region> regions = painter.regions(16);
            check(regions.size() > 1, "the network has several regions");
            for (PathPainter.Region r : regions) {
                for (PathPainter.BlockWrite w : painter.paint(view, seed, r)) {
                    check(r.has(PathPainter.key(w.x(), w.z())), "a region writes only its own columns");
                    parts.add(w);
                }
            }
            eq(whole, parts);
        }
    }

    static void pathPaintingTwiceChangesNothing() {
        // A step in the ground: the half blocks laid by the first painting are not taken for ground by the second.
        PathPainter.ColumnView view = stepView(120, 121, 10);
        PathPainter.Painter painter = PathPainter.prepare(line(0, 0, 20, 0, "street"), styles(), Set.of());
        List<PathPainter.BlockWrite> first = painter.paint(view, 3L, null);
        PathPainter.ColumnView after = applied(view, first);
        List<PathPainter.BlockWrite> second = painter.paint(after, 3L, null);
        for (PathPainter.BlockWrite w : second) {
            check(w.block().equals(after.blockAt(w.x(), w.y(), w.z())), "second painting rewrites " + w.x() + "," + w.y() + "," + w.z() + " as " + w.block() + " over " + after.blockAt(w.x(), w.y(), w.z()));
        }
        check(first.stream().anyMatch(b -> b.block().equals("Soil_Pathway_Half")), "the step got a half block");
    }

    static void treeThickTrunkAndRootSlabAreGround() {
        // A 2 x 2 trunk buried three deep, and a slab of roots: the ground is the soil level, and clearing never leaves air in the ground.
        Trees w = new Trees();
        for (int y = -3; y <= 6; y++) {
            for (int x = 0; x <= 1; x++) {
                for (int z = 0; z <= 1; z++) {
                    w.put(x, y, z, "Wood_Oak_Trunk_Full");
                }
            }
        }
        for (int x = 5; x <= 9; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = -2; y <= 0; y++) {
                    w.put(x, y, z, "Wood_Oak_Roots");
                }
            }
        }
        for (int x = 0; x <= 1; x++) {
            for (int z = 0; z <= 1; z++) {
                eq(0, Surface.of(w, x, z, 20, -10, -10));
            }
        }
        for (int x = 5; x <= 9; x++) {
            for (int z = 5; z <= 9; z++) {
                eq(0, Surface.of(w, x, z, 20, -10, -10));
            }
        }
        for (int y = -3; y <= 0; y++) {
            for (int x = 0; x <= 1; x++) {
                for (int z = 0; z <= 1; z++) {
                    check(!Surface.clearedTo(w, x, y, z).equals("Empty"), "buried trunk cell is filled with soil at " + x + "," + y + "," + z);
                }
            }
        }
        check(!Surface.clearedTo(w, 7, -1, 7).equals("Empty"), "the inner cell of a root slab is filled with soil");
        eq("Empty", Surface.clearedTo(w, 0, 3, 0));
    }

    static void treeBuriedTrunkIsGroundNotVegetation() {
        // A trunk buried three deep in soil, standing above the ground: the ground of its column is the soil beside it.
        Trees w = new Trees();
        for (int y = -3; y <= 6; y++) {
            w.put(0, y, 0, "Wood_Oak_Trunk");
        }
        Surface.Cells cells = w;
        eq(0, Surface.of(cells, 0, 0, 20, -10, -10));
        // The trunk standing alone on bare ground keeps being skipped.
        Trees free = new Trees();
        for (int y = 1; y <= 6; y++) {
            free.put(0, y, 0, "Wood_Oak_Trunk");
        }
        eq(0, Surface.of(free, 0, 0, 20, -10, -10));
    }

    static void buriedTrunkLeavesNoPit() {
        Trees w = new Trees();
        for (int y = -3; y <= 6; y++) {
            w.put(0, y, 0, "Wood_Oak_Trunk");
        }
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return Surface.of(w, x, z, 30, -10, -10);
            }

            public String blockAt(int x, int y, int z) {
                return w.at(x, y, z);
            }
        };
        // Under a road: the stack above the ground goes, nothing at or below the surrounding ground becomes air, the road is on it.
        List<PathPainter.BlockWrite> paint = PathPainter.paint(List.of(new VillagePlan.RoadCell(0, 0, "street")), styles(), Set.of(), view, 3L);
        check(paint.stream().noneMatch(b -> b.block().equals("Empty") && b.y() <= 0), "no pit under the road");
        // Tree cut: the buried cells are replaced by the soil around, never by air.
        for (int y = -3; y <= 0; y++) {
            eq("Soil_Grass", Surface.clearedTo(w, 0, y, 0));
        }
        eq("Empty", Surface.clearedTo(w, 0, 3, 0));
        // In a fade band of a plot: no air at or below the surrounding ground.
        PathPainter.ColumnView after = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return Surface.of(w, x, z, 30, -10, -10);
            }

            public String blockAt(int x, int y, int z) {
                return w.at(x, y, z);
            }
        };
        VillagePlan.Placed a = placed(-20, -4, 7, 9);
        PlotGround.Work work = PlotGround.plan(a, template(7, 9), after, 0, PlotGround.Site.of(footprintsOf(a)));
        check(work.writes().stream().noneMatch(b -> b.x() == 0 && b.z() == 0 && b.block().equals("Empty") && b.y() <= 0), "no pit in the fade band");
    }

    static void removableCoversTwoWordTreesButNotMossBlocks() {
        check(GenClear.removable("Wood_Fig_Blue_Trunk") && GenClear.isTrunk("Wood_Fig_Blue_Roots"), "two word species");
        check(GenClear.removable("Wood_Wisteria_Wild_Branch_Long") && GenClear.isWood("Wood_Wisteria_Wild_Branch_Long"), "two word branch");
        check(!GenClear.removable("Plant_Moss_Block_Green") && !GenClear.removable("Plant_Coral_Block_Green"), "moss and coral blocks are terrain");
        check(GenClear.debris("Rubble_Stone") && !GenClear.debris("Plant_Grass_Lush") && !GenClear.debris("Wood_Oak_Trunk"), "debris");
    }

    static void plotsOnAContinuousSlopeLeaveNoWallBetweenThem() {
        for (int bx : new int[] {10, 11, 13}) {
            PathPainter.ColumnView view = columns((x, z) -> 120 + Math.floorDiv(x, 3));
            VillagePlan.Placed a = placed(0, 0, 7, 9);
            VillagePlan.Placed b = placed(bx, 0, 7, 9);
            Set<Long> feet = footprintsOf(a, b);
            PlotGround.Site site = PlotGround.Site.of(feet, Set.of(), List.of(a, b), null);
            PlotGround.Work wa = PlotGround.plan(a, template(7, 9), view, site);
            PlotGround.Work wb = PlotGround.plan(b, template(7, 9), view, site);
            PathPainter.ColumnView after = applied(view, wa.writes(), wb.writes());
            int worst = 0;
            for (int x = -10; x <= bx + 16; x++) {
                for (int z = -10; z <= 18; z++) {
                    for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                        if (feet.contains(PathPainter.key(x, z)) || feet.contains(PathPainter.key(x + d[0], z + d[1]))) {
                            continue;
                        }
                        int stp = Math.abs(after.surfaceY(x, z) - after.surfaceY(x + d[0], z + d[1]));
                        worst = Math.max(worst, stp);
                    }
                }
            }
            check(worst <= 1, "no wall between plots at gap " + (bx - 6) + ": step " + worst);
        }
    }

    static void plotsBetweenMoundsAndRampsLeaveNoTwoBlockStep() {
        for (int mode = 0; mode < 2; mode++) {
            for (int gap = 4; gap <= 12; gap++) {
                final int g2 = 7 + gap;
                final int md = mode;
                // mode 0: a linear ramp between the footprints; mode 1: the second plot on a mound with natural flanks of 1 per block
                PathPainter.ColumnView view = columns((x, z) -> md == 0 ? 120 + Math.max(0, Math.min(4, (int) Math.round((x - 6) * 4.0 / (g2 - 6))))
                        : 120 + Math.max(0, Math.min(4, 4 - Math.max(Math.max(g2 - x, x - (g2 + 6)), Math.max(-z, z - 8)))));
                VillagePlan.Placed a = placed(0, 0, 7, 9);
                VillagePlan.Placed b = placed(g2, 0, 7, 9);
                Set<Long> feet = footprintsOf(a, b);
                PlotGround.Site site = new PlotGround.Site(feet, Set.of(), Set.of(), List.of(a, b), new int[] {120, 124}, null);
                PlotGround.Work wa = PlotGround.plan(a, template(7, 9), view, 120, site);
                PlotGround.Work wb = PlotGround.plan(b, template(7, 9), view, 124, site);
                PathPainter.ColumnView after = applied(view, wa.writes(), wb.writes());
                int worst = 0;
                int lowest = 1000;
                for (int x = -2; x <= g2 + 9; x++) {
                    for (int z = -2; z <= 10; z++) {
                        if (x > 6 && x < g2 && z >= 0 && z <= 8) {
                            lowest = Math.min(lowest, after.surfaceY(x, z));
                        }
                        for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                            if (feet.contains(PathPainter.key(x, z)) || feet.contains(PathPainter.key(x + d[0], z + d[1]))) {
                                continue;
                            }
                            int step = Math.abs(after.surfaceY(x, z) - after.surfaceY(x + d[0], z + d[1]));
                            int natural = Math.abs(view.surfaceY(x, z) - view.surfaceY(x + d[0], z + d[1]));
                                                        worst = Math.max(worst, step - Math.max(1, natural));
                        }
                    }
                }
                check(worst <= 0, "no step above max(1, natural) at gap " + gap + " mode " + mode + ": over by " + worst);
                check(lowest >= 120, "no dip below both plot levels between them at gap " + gap + " mode " + mode + ": " + lowest);
            }
        }
    }

    static void plotLaneStepsDownWithoutTrench() {
        // The house stands at 123, its lane runs south and the ground drops to 120: the first 3 lane cells are on the level,
        // the lane then steps by one block at most, and the columns beside it follow.
        VillagePlan.Placed a = new VillagePlan.Placed("house", "p", 0, 0, Rotation.None, 3, 9, 0, 6, 0, 8);
        PathPainter.ColumnView view = columns((x, z) -> z <= 8 ? 123 : 120);
        Set<Long> roads = new java.util.HashSet<>();
        for (int z = 9; z <= 25; z++) {
            roads.add(PathPainter.key(3, z));
        }
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, 123, PlotGround.Site.of(footprintsOf(a), roads, List.of(a), null));
        PathPainter.ColumnView after = applied(view, w.writes());
        for (int z = 9; z <= 11; z++) {
            eq(123, after.surfaceY(3, z));
        }
        check(after.surfaceY(3, 12) < 123 || after.surfaceY(3, 13) < 123, "the level ends after the third cell");
        for (int z = 9; z <= 20; z++) {
            check(Math.abs(after.surfaceY(3, z) - after.surfaceY(3, z + 1)) <= 1, "lane step at z " + z);
            check(Math.abs(after.surfaceY(3, z) - after.surfaceY(2, z)) <= 1 && Math.abs(after.surfaceY(3, z) - after.surfaceY(4, z)) <= 1, "no trench beside the lane at z " + z);
        }
        eq(120, after.surfaceY(3, 18));
    }

    static void plotNextToAStreetStaysWithinABlockOfIt() {
        // A street along x = -3, natural ground 120 there, the plot at 123: the columns touching the street are within a block of it.
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        PathPainter.ColumnView view = columns((x, z) -> x < 0 ? 120 : 123);
        Set<Long> roads = new java.util.HashSet<>();
        for (int z = -10; z <= 20; z++) {
            roads.add(PathPainter.key(-3, z));
        }
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, 123, PlotGround.Site.of(footprintsOf(a), roads, List.of(a), null));
        PathPainter.ColumnView after = applied(view, w.writes());
        for (int z = 0; z <= 8; z++) {
            check(Math.abs(after.surfaceY(-2, z) - 120) <= 1 && Math.abs(after.surfaceY(-4, z) - 120) <= 1, "columns touching the street at z " + z);
        }
    }

    static void plotOfKeptBuildingsIgnoresDroppedOnes() {
        // A dropped neighbour listed in the site owns the columns past the middle: the plot stops there. Without it, the plot goes on.
        PathPainter.ColumnView view = columns((x, z) -> x <= 6 ? 120 : 117);
        VillagePlan.Placed a = placed(0, 0, 7, 9);
        VillagePlan.Placed dropped = placed(11, 0, 7, 9);
        PlotGround.Work with = PlotGround.plan(a, template(7, 9), view, 120, PlotGround.Site.of(footprintsOf(a, dropped), Set.of(), List.of(a, dropped), null));
        PlotGround.Work without = PlotGround.plan(a, template(7, 9), view, 120, PlotGround.Site.of(footprintsOf(a), Set.of(), List.of(a), null));
        int maxWith = with.writes().stream().mapToInt(PathPainter.BlockWrite::x).max().orElse(0);
        int maxWithout = without.writes().stream().mapToInt(PathPainter.BlockWrite::x).max().orElse(0);
        check(maxWithout > maxWith, "the kept plot reaches further: " + maxWithout + " against " + maxWith);
        // The lane of a dropped building is not in the roads: its columns are levelled like terrain.
        Set<Long> keptRoads = Set.of(PathPainter.key(20, 4));
        PlotGround.Work lane = PlotGround.plan(a, template(7, 9), view, 120, PlotGround.Site.of(footprintsOf(a), keptRoads, List.of(a), null));
        check(lane.writes().stream().anyMatch(b -> b.x() == 9 && b.z() == 4), "the former lane columns are written");
    }

    static void plotAccessLevelsThreeCells() {
        VillagePlan.Placed a = new VillagePlan.Placed("house", "p", 0, 0, Rotation.None, 3, 9, 0, 6, 0, 8);
        PathPainter.ColumnView view = columns((x, z) -> z <= 8 ? 123 : 120);
        Set<Long> roads = new java.util.HashSet<>();
        for (int z = 9; z <= 25; z++) {
            roads.add(PathPainter.key(3, z));
        }
        PlotGround.Work w = PlotGround.plan(a, template(7, 9), view, 123, PlotGround.Site.of(footprintsOf(a), roads, List.of(a), null));
        PathPainter.ColumnView after = applied(view, w.writes());
        // The margin beside the lane is levelled up to the margin of 4 on the street side (south): z 9 to 12; the lane cells z 9 to 11 are access.
        eq(123, after.surfaceY(3, 11));
        check(after.surfaceY(3, 15) < 123, "the lane is not levelled past the access cells and the street margin");
    }

    static void plotRoadStripGetsPlantsLikeTheSurroundings() {
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 120;
            }

            public String blockAt(int x, int y, int z) {
                if (y == 121) {
                    int r = Math.floorMod(x * 7919 + z * 104729, 10);
                    return Math.abs(z) > 3 ? (r < 4 ? "Plant_Flower_Common_Red" : "Empty") : "Empty";
                }
                return y <= 120 ? "Soil_Grass" : "Empty";
            }
        };
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 60, 0, "street"), styles(), Set.of(), view, 5L);
        long flowers = w.stream().filter(b -> b.block().equals("Plant_Flower_Common_Red")).count();
        check(flowers > 20, "the strip beside the road is planted like the surroundings: " + flowers);
        check(w.stream().filter(b -> b.block().equals("Plant_Flower_Common_Red")).allMatch(b -> (b.x() < 0 || b.x() > 60 || Math.abs(b.z()) >= 2) && b.y() == 121), "never on the road, one block high");
    }

    static void plotFillsWithNeighbourSoil() {
        PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), bumpyView(120, 2));
        List<PathPainter.BlockWrite> low = w.writes().stream().filter(b -> b.y() <= 120).toList();
        check(low.stream().allMatch(b -> b.block().equals("Soil_Grass") || b.block().equals("Soil_Dirt")), "soil of the neighbours, dirt under the surface");
        // only the top block of a filled column is the surface block: the cell under another written cell is dirt
        java.util.Set<String> written = low.stream().map(b -> b.x() + "," + b.y() + "," + b.z()).collect(Collectors.toSet());
        check(low.stream().filter(b -> written.contains(b.x() + "," + (b.y() + 1) + "," + b.z())).allMatch(b -> b.block().equals("Soil_Dirt")),
                "cells under the top are dirt");
        check(low.stream().anyMatch(b -> b.block().equals("Soil_Dirt")), "some fill is dirt");
    }

    private static VillagePlan.Placed placed(int x, int z, int w, int d) {
        return new VillagePlan.Placed("house", "p", x, z, Rotation.None, x, z, x, x + w - 1, z, z + d - 1);
    }

    private static BuildingTemplate template(int w, int d) {
        return new BuildingTemplate("p", 0, w - 1, 0, 8, 0, d - 1, new Vector3i(3, 1, 0), BuildingTemplate.Side.SOUTH, List.of(), null);
    }

    /** Ground at y, half the columns raised or lowered by amp, solid below, "Soil_Grass" everywhere. */
    private static PathPainter.ColumnView bumpyView(int y, int amp) {
        return columns((x, z) -> y + switch (Math.floorMod(x + z, 4)) {
            case 0 -> amp;
            case 2 -> -amp;
            default -> 0;
        });
    }

    private static PathPainter.ColumnView slopeView(int low, int perColumn) {
        return columns((x, z) -> low + (Math.max(0, x) + Math.max(0, z)) * perColumn);
    }

    /** Level ground at y, except the columns outside the footprint and its margin on the west that sit at low. */
    private static PathPainter.ColumnView holeView(int y, int low) {
        return columns((x, z) -> x < -2 ? low : y);
    }

    private static PathPainter.ColumnView columns(java.util.function.IntBinaryOperator height2) {
        return new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return height2.applyAsInt(x, z);
            }

            public String blockAt(int x, int y, int z) {
                return y <= surfaceY(x, z) && y > 0 ? "Soil_Grass" : "Empty";
            }
        };
    }

    private static PathPainter.ColumnView flatView(int y, String ground) {
        return stepView(y, y, Integer.MAX_VALUE, ground);
    }

    private static PathPainter.ColumnView stepView(int low, int high, int stepX) {
        return stepView(low, high, stepX, "Soil_Grass");
    }

    private static PathPainter.ColumnView stepView(int low, int high, int stepX, String ground) {
        return new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return x >= stepX ? high : low;
            }

            public String blockAt(int x, int y, int z) {
                return y <= surfaceY(x, z) ? ground : "Empty";
            }
        };
    }

    static void villageRegistryKeepsStep() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 0, 0, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        r.setStep(e, 3);
        r.load(tmp);
        eq(3, r.entries("w").get(0).step);
    }

    static void villageRegistryBadFile() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        Files.writeString(tmp.resolve("generated-villages.json"), "{oops");
        GeneratedVillages.get().load(tmp);
        check(Files.exists(tmp.resolve("generated-villages.json.bad")), "renamed .bad");
        check(GeneratedVillages.get().entries("w").isEmpty(), "empty registry");
    }

    static void villageRegistryKeepsBuildingsAndState() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 1, -2, 5L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {10, 20}, new int[] {30, 40}));
        r.addBuilt(e, new GeneratedVillages.Built("house", "Village/House/A", 1, 64, 2, Rotation.Ninety, List.of(new Vector3i(3, 65, 4))));
        r.setState(e, GeneratedVillages.State.BUILT);
        check(r.advance(e), "next site");
        check(!r.advance(e), "no site left");
        r.load(tmp);
        GeneratedVillages.Entry b = r.entries("w").get(0);
        eq(GeneratedVillages.State.BUILT, b.state);
        eq(GeneratedVillages.Kind.HAMLET, b.kind);
        eq(1, b.active);
        eq(0, b.step);
        eq(2, b.sites.size());
        eq(1, b.buildings.size());
        eq(Rotation.Ninety, b.buildings.get(0).rotation());
        eq(new Vector3i(3, 65, 4), b.buildings.get(0).npcPoints().get(0));
        eq(1, r.positions("w", false).size());
        eq(30, r.positions("w", false).get(0)[0]);
        r.setState(b, GeneratedVillages.State.ABANDONED);
        eq(0, r.positions("w", false).size());
    }

    static void villageRegistryForgetsWorldAndCountsPlanned() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry a = r.add("w", 0, 0, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        GeneratedVillages.Entry b = r.add("w", 1, 0, 9L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {1100, 20}));
        GeneratedVillages.Entry other = r.add("other", 0, 0, 9L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {10, 20}));
        check(r.hasPlanned("w") && r.hasPlanned("other") && !r.hasPlanned("none"), "planned by world");
        r.setState(a, GeneratedVillages.State.BUILT);
        check(r.hasPlanned("w"), "b still planned");
        r.setState(b, GeneratedVillages.State.BUILT);
        check(!r.hasPlanned("w"), "none planned left");
        r.forgetWorld("w");
        eq(0, r.entries("w").size());
        eq(1, r.entries("other").size());
        eq(GeneratedVillages.State.ABANDONED, a.state);
        eq(GeneratedVillages.State.ABANDONED, b.state);
        eq(GeneratedVillages.State.PLANNED, other.state);
        r.load(tmp);
        eq(0, r.entries("w").size());
        eq(1, r.entries("other").size());
    }

    static void villageRegistryKeepsDroppedNameAndKind() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 0, 0, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}, new int[] {30, 40}));
        eq(0, e.dropped.size());
        r.setPlots(e, List.of("house|A|1|2", "barn|B|5|6"), java.util.Map.of("station|S|0|0", 71, "hall|H|9|9", 64));
        r.setName(e, "Eldermere");
        r.setKind(e, GeneratedVillages.Kind.HAMLET);
        r.load(tmp);
        GeneratedVillages.Entry b = r.entries("w").get(0);
        eq(List.of("house|A|1|2", "barn|B|5|6"), List.copyOf(b.dropped));
        eq("Eldermere", b.name);
        eq(2, b.grounds.size());
        eq(71, b.grounds.get("station|S|0|0"));
        eq(64, b.grounds.get("hall|H|9|9"));
        eq(GeneratedVillages.Kind.HAMLET, b.kind);
        check(r.advance(b), "next site");
        eq(0, b.dropped.size());
        eq(0, b.grounds.size());
        r.load(tmp);
        eq(0, r.entries("w").get(0).dropped.size());
        eq(0, r.entries("w").get(0).grounds.size());
    }

    private static VillagePlan.Placed placed(String type, String prefab, int x, int z) {
        return new VillagePlan.Placed(type, prefab, x, z, Rotation.None, x, z, x, x + 4, z, z + 4);
    }

    static void keptDecisionUsesRecordNotGround() {
        List<VillagePlan.Placed> b = List.of(placed("station", "S", 0, 0), placed("house", "H", 10, 0), placed("barn", "B", 20, 0));
        boolean[] none = VillageBuilder.keptFlags(b, List.of(), List.of());
        check(none[0] && none[1] && none[2], "nothing dropped, all kept");
        boolean[] drop = VillageBuilder.keptFlags(b, List.of(VillageBuilder.key(b.get(1))), List.of());
        check(drop[0] && !drop[1] && drop[2], "a recorded drop is not kept");
        GeneratedVillages.Built pasted = new GeneratedVillages.Built("house", "H", 10, 64, 0, Rotation.None, List.of());
        boolean[] built = VillageBuilder.keptFlags(b, List.of(VillageBuilder.key(b.get(1))), List.of(pasted));
        check(built[1], "a pasted building is kept whatever the record says");
    }

    static void villageForgetLeavesNoPlannedEntry() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 0, 0, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        eq(GeneratedVillages.State.PLANNED, e.state);
        r.forget(e);
        check(e.state != GeneratedVillages.State.PLANNED, "forgotten entry is no longer PLANNED");
        check(r.entries("w").isEmpty(), "entry removed");
        eq(0, r.positions("w", false).size());
    }

    static void villagesSettingDefaultsOn() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        WorldgenSettings.load(tmp, tmp.resolve("none"));
        check(WorldgenSettings.villages(), "on by default");
        WorldgenSettings.setVillages(false);
        WorldgenSettings.load(tmp, tmp.resolve("none"));
        check(!WorldgenSettings.villages(), "off kept");
        WorldgenSettings.setVillages(true);
    }

    static void villagesSettingAbsentKeyReadsOn() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        Files.writeString(tmp.resolve("worldgen-settings.json"), "{\"worldgenEnabled\":true}");
        WorldgenSettings.load(tmp, tmp.resolve("none"));
        check(WorldgenSettings.villages(), "absent key reads on");
    }

    static VillageAssets.Loaded testAssets() throws Exception {
        return new VillageAssets.Loaded(shippedCatalogWithTestVariants(), templates(21, 21), List.of());
    }

    static void cellTriesVillageThenStation() throws Exception {
        VillagePlanning.Outcome o = VillagePlanning.planCell(1L, 0, 0, biomeProbe(x -> "Forest_Swamp", (x, z) -> 120), testAssets(), List.of(), List.of(), true);
        check(o.kind() == null && o.station() != null, "no permitted biome: station alone");
        o = VillagePlanning.planCell(1L, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), testAssets(), List.of(), List.of(), true);
        check(o.kind() != null && o.plan() != null && !o.sites().isEmpty() && o.station() == null, "plains: village or hamlet");
    }

    static void settlesCellFollowsTheChance() {
        int half = 0;
        for (int cx = -25; cx < 25; cx++) {
            for (int cz = -10; cz < 10; cz++) {
                check(!VillagePlanning.settlesCell(7L, cx, cz, 0), "0 never");
                check(!VillagePlanning.settlesCell(7L, cx, cz, -5), "below 0 never");
                check(VillagePlanning.settlesCell(7L, cx, cz, 100), "100 always");
                check(VillagePlanning.settlesCell(7L, cx, cz, 150), "above 100 always");
                eq(VillagePlanning.settlesCell(7L, cx, cz, 50), VillagePlanning.settlesCell(7L, cx, cz, 50));
                check(!VillagePlanning.settlesCell(7L, cx, cz, 25) || VillagePlanning.settlesCell(7L, cx, cz, 60), "raising the chance only adds");
                if (VillagePlanning.settlesCell(7L, cx, cz, 50)) half++;
            }
        }
        check(half >= 350 && half <= 650, "share at 50: " + half + " of 1000");
    }

    static void villageChanceZeroGivesStationAndCabin() throws Exception {
        var probe = biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
        VillageAssets.Loaded assets = testAssets();
        VillagePlanning.Outcome full = VillagePlanning.planCell(1L, 0, 0, probe, assets, List.of(), List.of(), true, (cx, cz) -> false, List.of(), List.of(), null, 100);
        check(full.kind() != null, "100: village or hamlet");
        VillagePlanning.Outcome none = VillagePlanning.planCell(1L, 0, 0, probe, assets, List.of(), List.of(), true, (cx, cz) -> false, List.of(), List.of(), null, 0);
        check(none.kind() == null && none.station() != null, "0: lone station");
    }

    static void villagesOffGivesStation() throws Exception {
        VillagePlanning.Outcome o = VillagePlanning.planCell(1L, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), testAssets(), List.of(), List.of(), false);
        check(o.kind() == null && o.station() != null, "setting off");
    }

    static void cellWithoutCatalogTypesGivesStation() throws Exception {
        VillageAssets.Loaded empty = new VillageAssets.Loaded(new VillageCatalog(List.of(), Set.of("Plains_Shire"), Map.of()), Map.of(), List.of());
        VillagePlanning.Outcome o = VillagePlanning.planCell(1L, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), empty, List.of(), List.of(), true);
        check(o.kind() == null && o.station() != null, "no catalog types");
    }

    static void cellWithTypesWithoutVariantsGivesStationWithoutSiteSearch() throws Exception {
        VillageCatalog c = VillageCatalog.parse(testCatalog("house_small", "Village/House_Small/A"));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> prefabJson(5, 4, 6, null, new int[0][]));
        check(!l.usable(), "no kept variant");
        VillagePlanning.Outcome o = VillagePlanning.planCell(1L, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), l, List.of(), List.of(), true);
        check(o.kind() == null && o.station() != null, "lone station");
        check(testAssets().usable(), "test assets usable");
    }

    static void cellDrawsVillageTwoOutOfThree() throws Exception {
        int villages = 0, hamlets = 0;
        VillageAssets.Loaded assets = testAssets();
        for (int cx = 0; cx < 60; cx++) {
            VillagePlanning.Outcome o = VillagePlanning.planCell(7L, cx, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), assets, List.of(), List.of(), true);
            if (o.kind() == GeneratedVillages.Kind.VILLAGE) villages++;
            if (o.kind() == GeneratedVillages.Kind.HAMLET) hamlets++;
        }
        check(villages > hamlets && hamlets > 0, "ratio villages " + villages + " hamlets " + hamlets);
        VillagePlanning.Outcome again = VillagePlanning.planCell(7L, 5, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), assets, List.of(), List.of(), true);
        eq(again.kind(), VillagePlanning.planCell(7L, 5, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), assets, List.of(), List.of(), true).kind());
    }

    static void hamletIgnoresStationSpacing() throws Exception {
        boolean closeHamlet = false;
        VillageAssets.Loaded assets = testAssets();
        for (int cx = 0; cx < 30 && !closeHamlet; cx++) {
            int[] station = {cx * 1536 + 768, 768};
            VillagePlanning.Outcome o = VillagePlanning.planCell(3L, cx, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), assets, List.of(station), List.of(), true);
            if (o.kind() == GeneratedVillages.Kind.HAMLET) {
                check(o.plan() != null && !o.plan().village(), "hamlet plan");
                closeHamlet = Math.hypot(o.sites().get(0)[0] - station[0], o.sites().get(0)[1] - station[1]) < 900;
            }
        }
        check(closeHamlet, "a hamlet was planned within 900 blocks of a station");
    }

    static void villageSpacingRule() {
        List<int[]> air = List.of(new int[] {0, 0});
        List<int[]> villages = List.of(new int[] {2000, 0});
        check(VillagePlanning.keepsSpacing(new int[] {500, 0}, air, villages), "a village or hamlet 500 blocks from a station is served by it");
        check(!VillagePlanning.keepsSpacing(new int[] {30, 0}, air, villages), "within 40 blocks of a station");
        check(!VillagePlanning.keepsSpacing(new int[] {1700, 0}, air, villages), "within 400 blocks of a village or hamlet");
        check(VillagePlanning.keepsSpacing(new int[] {1500, 0}, air, villages), "far enough from both, a village 500 blocks away is fine");
    }

    static void stationSiteAvoidsPlannedVillage() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedStations g = GeneratedStations.get();
        g.load(tmp);
        try {
            g.setExtraAir(w -> w.equals("w") ? List.of(new int[] {500, 500}) : List.of());
            check(g.otherSitesForTest("w").stream().anyMatch(p -> p[0] == 500 && p[1] == 500), "planned village counts for spacing");
            check(g.otherSitesForTest("other").isEmpty(), "other world untouched");
            GeneratedStations.Entry e = g.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 3000, 3000, Rotation.None, false));
            List<int[]> others = GenerationListener.otherSites(g.entries("w"), e, List.of());
            check(others.stream().anyMatch(p -> p[0] == 500 && p[1] == 500), "otherSites holds the village station");
            check(!GenerationListener.keepsSpacing(e, new WorldStationPlanner.Site(600, 600, Rotation.None), others), "site near the village refused");
            check(GenerationListener.keepsSpacing(e, new WorldStationPlanner.Site(3000, 3000, Rotation.None), others), "far site kept");
        } finally {
            g.setExtraAir(null);
        }
    }

    static void stationCategoriesBackfill() throws Exception {
        Path tmp = Files.createTempDirectory("categories");
        GeneratedStations g = GeneratedStations.get();
        GeneratedVillages v = GeneratedVillages.get();
        g.load(tmp);
        v.load(tmp);
        try {
            // A village of a land cell, a village of a portal, a lone station of a portal, a lone station of a land cell.
            GeneratedVillages.Entry land = v.add("w", 0, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {100, 100}));
            GeneratedVillages.Entry portal = v.add("w", 1, 0, 2L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {2100, 100}), null,
                    null, null, new int[] {2000, 90}, false);
            v.addBuilt(land, new GeneratedVillages.Built("station", "p", 100, 64, 100, Rotation.None, List.of()));
            v.addBuilt(portal, new GeneratedVillages.Built("station", "p", 2100, 64, 100, Rotation.None, List.of()));
            g.addBuiltVillageStation("w", 100, 100, Rotation.None);
            g.addBuiltVillageStation("w", 2100, 100, Rotation.None);
            GeneratedStations.Entry lone = g.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 5000, 0,
                    Rotation.None, false), GeneratedStations.Origin.PORTAL);
            GeneratedStations.Entry cell = g.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 7000, 0,
                    Rotation.None, false), GeneratedStations.Origin.LAND);
            GeneratedStations.Entry planned = g.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 9000, 0,
                    Rotation.None, false), GeneratedStations.Origin.LAND);
            g.setState(lone, GeneratedStations.State.BUILT);
            g.setState(cell, GeneratedStations.State.BUILT);
            GeneratedStations.Entry sea = g.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.BOAT, 8000, 0,
                    Rotation.None, false), GeneratedStations.Origin.PORTAL);
            g.setState(sea, GeneratedStations.State.BUILT);
            var vs = v.entries("w");
            eq(com.keepkoolz.orbishorizon.api.StationCategory.SEA, WorldgenReconcile.categoryOf(sea, vs));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.VILLAGE, WorldgenReconcile.categoryOf(g.entries("w").get(0), vs));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.PORTAL_VILLAGE, WorldgenReconcile.categoryOf(g.entries("w").get(1), vs));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.PORTAL, WorldgenReconcile.categoryOf(lone, vs));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.STATION, WorldgenReconcile.categoryOf(cell, vs));
            // The backfill sets each BUILT station once, and a second run changes nothing.
            java.util.Map<String, com.keepkoolz.orbishorizon.api.StationCategory> stored = new java.util.HashMap<>();
            var fake = (com.keepkoolz.orbishorizon.api.Stations) java.lang.reflect.Proxy.newProxyInstance(
                    VillageTests.class.getClassLoader(), new Class<?>[] {com.keepkoolz.orbishorizon.api.Stations.class},
                    (proxy, m, args) -> switch (m.getName()) {
                        case "networkTrusted" -> true;
                        case "setCategory" -> stored.put(args[1] + ":" + args[2], (com.keepkoolz.orbishorizon.api.StationCategory) args[3])
                                != args[3];
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            // a sea station stored as PORTAL by an earlier version is corrected
            stored.put("8000:0", com.keepkoolz.orbishorizon.api.StationCategory.PORTAL);
            eq(5, WorldgenReconcile.backfillCategories(g, v, fake));
            eq(0, WorldgenReconcile.backfillCategories(g, v, fake));
            eq(5, stored.size());
            eq(com.keepkoolz.orbishorizon.api.StationCategory.SEA, stored.get("8000:0"));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.VILLAGE, stored.get("100:100"));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.PORTAL_VILLAGE, stored.get("2100:100"));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.PORTAL, stored.get("5000:0"));
            eq(com.keepkoolz.orbishorizon.api.StationCategory.STATION, stored.get("7000:0"));
            check(!stored.containsKey("9000:0"), "a planned station is not categorised");
        } finally {
            g.load(tmp.resolve("none"));
            v.load(tmp.resolve("none"));
        }
    }

    static void builtVillageStationIsPersisted() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedStations g = GeneratedStations.get();
        g.load(tmp);
        g.addBuiltVillageStation("w", 40, -60, Rotation.Ninety);
        JsonFiles.flush();
        check(Files.readString(tmp.resolve("generated-stations.json")).contains("\"village\": true"), "village key written");
        g.load(tmp);
        GeneratedStations.Entry e = g.entries("w").get(0);
        eq(com.keepkoolz.orbishorizon.api.StationKinds.AIR, e.kind);
        check(e.village, "village flag read back");
        eq(GeneratedStations.State.BUILT, e.state);
        eq(GeneratedStations.Origin.LAND, e.origin);
        eq(Rotation.Ninety, e.rotation);
        eq(1, g.positions("w", com.keepkoolz.orbishorizon.api.StationKinds.AIR).size());
        g.load(tmp.resolve("none"));
        g.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 1, 1, Rotation.None, false));
        check(!g.entries("w").get(0).village, "plain entry is not a village");
    }

    static void builderStepsInOrder() {
        eq(List.of("LOAD", "PLOTS", "TREES", "ROADS", "BUILDINGS", "TREES_PLANT", "REGISTER", "DONE"),
                java.util.Arrays.stream(VillageBuilder.Step.values()).map(Enum::name).toList());
        eq(VillageBuilder.Step.DONE, VillageBuilder.next(VillageBuilder.Step.REGISTER));
        eq(VillageBuilder.Step.DONE, VillageBuilder.next(VillageBuilder.Step.DONE));
        eq(VillageBuilder.Step.PLOTS, VillageBuilder.next(VillageBuilder.Step.LOAD));
        eq(1024, VillageBuilder.WRITES_PER_TICK);
    }

    private static java.util.List<VillagePlan.RoadCell> lane(int x0, int z0, int x1, int z1) {
        java.util.List<VillagePlan.RoadCell> out = new java.util.ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                out.add(new VillagePlan.RoadCell(x, z, "lane"));
            }
        }
        return out;
    }

    static void droppedBuildingTakesItsAccessPath() {
        java.util.List<VillagePlan.RoadCell> roads = new java.util.ArrayList<>(lane(10, 0, 11, 6));
        roads.add(new VillagePlan.RoadCell(10, -1, "street"));
        java.util.List<VillagePlan.RoadCell> out = VillageBuilder.dropAccess(roads, 10, 6, List.of(new int[] {40, 40}));
        eq(1, out.size());
        eq("street", out.get(0).style());
    }

    static void sharedAccessPathStays() {
        java.util.List<VillagePlan.RoadCell> roads = new java.util.ArrayList<>(lane(10, 0, 11, 6));
        eq(roads.size(), VillageBuilder.dropAccess(roads, 10, 6, List.of(new int[] {11, 0})).size());
    }

    static void accessPathWithoutLaneNearAnchorStays() {
        java.util.List<VillagePlan.RoadCell> roads = lane(10, 0, 11, 6);
        eq(roads.size(), VillageBuilder.dropAccess(roads, 30, 30, List.of()).size());
    }

    // ---- decor, swaps, twins, trees ----

    private static void block(StringBuilder b, String name, int x, int y, int z) {
        marker(b, name, new int[] {x, y, z});
    }

    private static void block(StringBuilder b, String name, int x, int y, int z, int filler) {
        b.append("{\"x\": ").append(x).append(", \"y\": ").append(y).append(", \"z\": ").append(z).append(", \"name\": \"").append(name)
                .append("\", \"filler\": ").append(filler).append("},");
    }

    /**
     * A 5 x 5 floor with a roof over its three northern rows, the anchor south of it, an NPC point in the room, a chair under the
     * roof, a bench of two blocks and a lantern in the open, and the given extra blocks.
     */
    private static BuildingTemplate decorHouse(java.util.function.Consumer<StringBuilder> extra) {
        StringBuilder b = new StringBuilder("{\"version\": 8, \"blockIdVersion\": 11, \"anchorX\": 0, \"anchorY\": 0, \"anchorZ\": 0, \"blocks\": [");
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                block(b, "Rock_Stone", x, 0, z);
                if (z <= 2) {
                    block(b, "Wood_Hardwood_Roof", x, 3, z);
                }
            }
        }
        marker(b, PrefabAnchors.ANCHOR_BLOCK, new int[] {2, 1, 5});
        marker(b, PrefabAnchors.NPC_BLOCK, new int[] {0, 1, 0});
        block(b, "Furniture_Tavern_Chair", 3, 1, 1);
        block(b, "Furniture_Tavern_Bench", 0, 1, 3);
        block(b, "Furniture_Tavern_Bench", 0, 1, 4);
        block(b, "Deco_Lantern", 4, 1, 4);
        extra.accept(b);
        b.setLength(b.length() - 1);
        PrefabAnchors.Result r = PrefabAnchors.parse("Test/decor", b.append("]}").toString());
        check(r.error() == null, r.error());
        return r.template();
    }

    private static boolean groupHas(BuildingTemplate t, int x, int y, int z) {
        return t.decor().stream().anyMatch(g -> g.cells().contains(new Vector3i(x, y, z)));
    }

    static void decorFindsExteriorGroups() {
        BuildingTemplate t = decorHouse(b -> { });
        eq(2, t.decor().size());
        check(groupHas(t, 0, 1, 3) && groupHas(t, 0, 1, 4), "the bench is one exterior group");
        check(groupHas(t, 4, 1, 4), "the lantern is an exterior group");
        check(!groupHas(t, 3, 1, 1), "the chair under the roof is interior");
        check(t.decor().stream().noneMatch(VillageDecor.Group::pinned), "nothing is pinned here");
        check(t.decor().stream().noneMatch(g -> g.cells().size() == 3), "bench and lantern are two groups");
    }

    static void decorInteriorAlwaysKeptExteriorHalf() {
        BuildingTemplate t = decorHouse(b -> { });
        Vector3i chair = new Vector3i(3, 1, 1);
        int benchKept = 0, lanternKept = 0;
        int draws = 2000;
        for (int s = 0; s < draws; s++) {
            VillageVariety.Draw d = VillageVariety.draw(s, s % 7, 0, t, VillageSwaps.NONE);
            java.util.Set<Vector3i> dropped = VillageVariety.dropped(d, t);
            check(!dropped.contains(chair), "interior chair dropped, seed " + s);
            check(!dropped.contains(t.anchor()) && t.npcPoints().stream().noneMatch(dropped::contains), "marker dropped, seed " + s);
            benchKept += dropped.contains(new Vector3i(0, 1, 3)) ? 0 : 1;
            check(dropped.contains(new Vector3i(0, 1, 3)) == dropped.contains(new Vector3i(0, 1, 4)), "the bench goes whole, seed " + s);
            lanternKept += dropped.contains(new Vector3i(4, 1, 4)) ? 0 : 1;
        }
        check(Math.abs(benchKept / (double) draws - 0.5) < 0.05, "bench kept about half: " + benchKept);
        check(Math.abs(lanternKept / (double) draws - 0.5) < 0.05, "lantern kept about half: " + lanternKept);
    }

    static void decorDrawIsDeterministicPerSeedBuildingAndAttempt() {
        BuildingTemplate t = decorHouse(b -> { });
        for (int s = 0; s < 50; s++) {
            eq(VillageVariety.dropped(VillageVariety.draw(s, 3, 0, t, VillageSwaps.NONE), t), VillageVariety.dropped(VillageVariety.draw(s, 3, 0, t, VillageSwaps.NONE), t));
        }
        boolean otherBuilding = false, otherAttempt = false;
        for (int s = 0; s < 50; s++) {
            otherBuilding |= !VillageVariety.dropped(VillageVariety.draw(s, 3, 0, t, VillageSwaps.NONE), t).equals(VillageVariety.dropped(VillageVariety.draw(s, 4, 0, t, VillageSwaps.NONE), t));
            otherAttempt |= !VillageVariety.dropped(VillageVariety.draw(s, 3, 0, t, VillageSwaps.NONE), t).equals(VillageVariety.dropped(VillageVariety.draw(s, 3, 1, t, VillageSwaps.NONE), t));
        }
        check(otherBuilding && otherAttempt, "the draw depends on the building index and the redraw counter");
    }

    static void decorNextToTheDoorIsAlwaysDroppedAndNextToAnNpcPointKept() {
        // a stool on the neighbour cell of the anchor (the door's front cell) in the open: always dropped, a stool further away is a normal draw
        BuildingTemplate t = decorHouse(b -> {
            block(b, "Furniture_Tavern_Stool", 1, 1, 5);
            block(b, "Furniture_Tavern_Stool", 4, 1, 3);
        });
        VillageDecor.Group cleared = t.decor().stream().filter(g -> g.cells().contains(new Vector3i(1, 1, 5))).findFirst().orElseThrow();
        check(cleared.cleared() && !cleared.pinned(), "a group within one block of the anchor is cleared");
        VillageDecor.Group far = t.decor().stream().filter(g -> g.cells().contains(new Vector3i(4, 1, 3))).findFirst().orElseThrow();
        check(!far.cleared(), "a group two blocks from the anchor stays a draw");
        int farKept = 0;
        for (int s = 0; s < 300; s++) {
            java.util.Set<Vector3i> dropped = VillageVariety.dropped(VillageVariety.draw(s, 0, 0, t, VillageSwaps.NONE), t);
            check(dropped.contains(new Vector3i(1, 1, 5)), "decor next to the door kept, seed " + s);
            farKept += dropped.contains(new Vector3i(4, 1, 3)) ? 0 : 1;
        }
        check(farKept > 50 && farKept < 250, "far decor kept about half: " + farKept);
        // an NPC point pins the groups around it, but the door wins when both apply
        VillageDecor.Cell stool = new VillageDecor.Cell(new Vector3i(10, 1, 10), "Furniture_Tavern_Stool", 0);
        VillageDecor.Group pinned = VillageDecor.exteriorGroups(List.of(stool), List.of(new Vector3i(10, 1, 11)), new Vector3i(0, 1, 0)).get(0);
        check(pinned.pinned() && !pinned.cleared(), "pinned by the NPC point");
        VillageDecor.Group both = VillageDecor.exteriorGroups(List.of(stool), List.of(new Vector3i(10, 1, 11)), new Vector3i(10, 1, 9)).get(0);
        check(both.cleared() && !both.pinned(), "the door wins over a pin");
    }

    static void decorLeavesWallsDoorsAndSignsAlone() {
        BuildingTemplate t = decorHouse(b -> {
            block(b, "Furniture_Tavern_Window", 4, 1, 3);
            block(b, "*Furniture_Village_Door_State_Definitions_CloseDoorIn", 3, 1, 4);
            block(b, "*Furniture_Village_Trapdoor_State_Definitions_OpenDoorOut", 2, 0, 3);
            block(b, "Orbis_Village_Sign_Inn", 2, 2, 4);
            block(b, "Orbis_Tavern_Painting_Bear", 0, 2, 3);
            block(b, "Deco_Iron_Bars", 3, 2, 4);
        });
        eq(2, t.decor().size());
        for (String n : new String[] {"Furniture_Tavern_Window", "Furniture_Village_Door", "Furniture_Village_Trapdoor", "Orbis_Village_Sign_Inn",
                "Orbis_Tavern_Painting_Bear", "Deco_Iron_Bars"}) {
            check(!VillageDecor.isDecor(n), n + " is not decor");
        }
        check(VillageDecor.isDecor("*Furniture_Tavern_Chair") && VillageDecor.isDecor("Container_Bucket_State_Filled_Milk") && VillageDecor.isDecor("Deco_Lantern_Ceiling")
                && VillageDecor.isDecor("Food_Bread") && VillageDecor.isDecor("Orbis_Tavern_Settle"), "decor ids");
    }

    static void decorMultiCellBlockHalfUnderAnOverhangStays() {
        // a bed whose head is in the open (z = 3) and whose foot is under the roof (z = 2): one unit, so interior, never cut
        BuildingTemplate t = decorHouse(b -> {
            block(b, "Furniture_Tavern_Bed", 1, 1, 2);
            block(b, "Furniture_Tavern_Bed", 1, 1, 3, 1 << 5);
        });
        check(!groupHas(t, 1, 1, 3) && !groupHas(t, 1, 1, 2), "a unit with a roofed cell is interior");
        eq(1, VillageDecor.fillerOffset(1 << 5).z);
        eq(-1, VillageDecor.fillerOffset(31 << 5).z);
        eq(1, VillageDecor.fillerOffset(1 << 10).y);
        eq(-1, VillageDecor.fillerOffset(31).x);
    }

    static void decorShippedPrefabsHaveGroupsAndKeepTheirRooms() throws Exception {
        for (String n : new String[] {"Inn", "Bakery", "House_Small", "House_Medium"}) {
            PrefabAnchors.Result r = PrefabAnchors.parse("Test/" + n, Files.readString(Path.of("worldgen/Server/Prefabs/Village/" + n + "/" + n + "_001.prefab.json")));
            check(r.error() == null, r.error());
            BuildingTemplate t = r.template();
            int cells = t.decor().stream().mapToInt(g -> g.cells().size()).sum();
            System.out.println("exterior decor of " + n + ": " + t.decor().size() + " groups, " + cells + " cells, " + t.decor().stream().filter(VillageDecor.Group::pinned).count() + " pinned");
            for (VillageDecor.Group g : t.decor()) {
                check(!g.cells().contains(t.anchor()) && t.npcPoints().stream().noneMatch(g.cells()::contains), n + ": a group holds a marker");
            }
        }
    }

    // swaps

    private static VillageSwaps shippedSwaps() throws Exception {
        return VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json"))).swaps().withTrophies(shippedTrophies());
    }

    /** The trophy items of the mod's asset pack, read as the game reads them at startup. */
    private static List<VillageSwaps.Trophy> shippedTrophies() {
        List<String> unreadable = new java.util.ArrayList<>();
        List<VillageSwaps.Trophy> out = VillageSwaps.readTrophies(Path.of("worldgen/Server/Item/Items/Furniture"), unreadable);
        eq(List.of(), unreadable);
        return out;
    }

    private static final java.util.function.Predicate<String> ANY_BLOCK = n -> true;

    private static BuildingTemplate blocksTemplate(String... names) {
        BuildingTemplate t = template(5, 5);
        return new BuildingTemplate(t.prefab(), t.minX(), t.maxX(), t.minY(), t.maxY(), t.minZ(), t.maxZ(), t.anchor(), t.street(), t.npcPoints(), t.quay(),
                t.pads(), t.top(), t.solid(), List.of(), List.of(), Set.of(names));
    }

    static void swapsRenameARoofFamilyKeepingShapeAndState() {
        VillageSwaps s = new VillageSwaps(new VillageSwaps.Family("Wood_Hardwood_Roof", List.of("Wood_Hardwood_Roof", "Wood_Darkwood_Roof")), null, List.of(), List.of(), List.of());
        BuildingTemplate t = blocksTemplate("Wood_Hardwood_Roof_Steep");
        check(s.roofApplies(t), "roof applies");
        var rename = s.renamer(new VillageSwaps.Choice(1, 0, 0, 0, 0), t, ANY_BLOCK);
        eq("Wood_Darkwood_Roof", rename.apply("Wood_Hardwood_Roof"));
        eq("*Wood_Darkwood_Roof_Hollow_State_Definitions_Corner_Left", rename.apply("*Wood_Hardwood_Roof_Hollow_State_Definitions_Corner_Left"));
        eq("Wood_Darkwood_Planks", rename.apply("Wood_Hardwood_Planks"));
        eq("*Wood_Darkwood_Stairs_State_Definitions_Corner_Left", rename.apply("*Wood_Hardwood_Stairs_State_Definitions_Corner_Left"));
        eq("Wood_Darkwood_Planks_Half", rename.apply("Wood_Hardwood_Planks_Half"));
        eq("Wood_Softwood_Planks", rename.apply("Wood_Softwood_Planks"));
        eq("Wood_Softwood_Roof_Steep", rename.apply("Wood_Softwood_Roof_Steep"));
        var keep = s.renamer(new VillageSwaps.Choice(0, 0, 0, 0, 0), t, ANY_BLOCK);
        eq("Wood_Hardwood_Roof_Flat", keep.apply("Wood_Hardwood_Roof_Flat"));
    }

    static void swapsStoneRoofIgnoresFencesAndGates() {
        VillageSwaps s = new VillageSwaps(new VillageSwaps.Family("Wood_Hardwood_Roof", List.of("Wood_Hardwood_Roof", "Rock_Slate_Cobble_Roof")), null, List.of(), List.of(), List.of());
        BuildingTemplate t = blocksTemplate("Wood_Hardwood_Roof_Steep", "Wood_Hardwood_Stairs", "Wood_Hardwood_Planks", "Wood_Hardwood_Fence", "Wood_Hardwood_Fence_Gate");
        java.util.function.Predicate<String> exists = n -> !n.contains("NoStoneShape");
        var rename = s.renamer(new VillageSwaps.Choice(1, 0, 0, 0, 0), t, exists);
        eq("Rock_Slate_Cobble_Roof_Steep", rename.apply("Wood_Hardwood_Roof_Steep"));
        eq("Rock_Slate_Cobble_Stairs", rename.apply("Wood_Hardwood_Stairs"));
        eq("Rock_Slate_Cobble", rename.apply("Wood_Hardwood_Planks"));
        eq("Wood_Hardwood_Fence_Gate", rename.apply("Wood_Hardwood_Fence_Gate"));
        eq("Wood_Hardwood_Fence", rename.apply("Wood_Hardwood_Fence"));
    }

    static void swapsLeaveARoofShapeMissingInTheTargetFamily() {
        VillageSwaps s = new VillageSwaps(new VillageSwaps.Family("Wood_Hardwood_Roof", List.of("Wood_Hardwood_Roof", "Rock_Slate_Brick_Roof")), null, List.of(), List.of(), List.of());
        BuildingTemplate t = blocksTemplate("Wood_Hardwood_Roof_Hollow");
        java.util.function.Predicate<String> exists = n -> !n.contains("Rock_Slate_Brick_Roof_Hollow");
        var rename = s.renamer(new VillageSwaps.Choice(1, 0, 0, 0, 0), t, exists);
        eq("Wood_Hardwood_Roof_Hollow", rename.apply("Wood_Hardwood_Roof_Hollow"));
        eq("*Wood_Hardwood_Roof_Hollow_State_Definitions_Corner_Right", rename.apply("*Wood_Hardwood_Roof_Hollow_State_Definitions_Corner_Right"));
        // one shape missing in the family keeps the whole building as the prefab has it: never two materials
        eq("Wood_Hardwood_Roof_Steep", rename.apply("Wood_Hardwood_Roof_Steep"));
        eq("Wood_Hardwood_Planks", rename.apply("Wood_Hardwood_Planks"));
        // a building without that shape is renamed
        BuildingTemplate steep = blocksTemplate("Wood_Hardwood_Roof_Steep");
        eq("Rock_Slate_Brick_Roof_Steep", s.renamer(new VillageSwaps.Choice(1, 0, 0, 0, 0), steep, exists).apply("Wood_Hardwood_Roof_Steep"));
    }

    /**
     * For every shipped village prefab (mirrors included), every biome and every roof option, the floors and stairs inside the building
     * (the sheltered wood trim) never end up as a Rock block, and the trim that is open to the outside still follows a stone roof.
     */
    static void swapsKeepInteriorFloorsAndStairsWood() throws Exception {
        java.util.Set<String> ids = assetIds();
        java.util.function.Predicate<String> exists = ids == null ? ANY_BLOCK : n -> ids.contains(n.startsWith("*") ? n.substring(1).replaceAll("_State_Definitions_.*", "") : n);
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        int stoneBuildings = 0, shelteredKept = 0, exteriorStone = 0;
        try (var dirs = Files.list(Path.of("worldgen/Server/Prefabs/Village"))) {
            for (Path dir : dirs.filter(Files::isDirectory).sorted().collect(Collectors.toList())) {
                try (var files = Files.list(dir)) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".prefab.json")).sorted().collect(Collectors.toList())) {
                        String json = Files.readString(file);
                        PrefabAnchors.Result r = PrefabAnchors.parse("Test/" + file.getFileName(), json);
                        check(r.error() == null, file + " " + r.error());
                        BuildingTemplate t = r.template();
                        BsonDocument doc = BsonDocument.parse(json);
                        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
                        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
                        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
                        Map<Vector3i, String> cells = new java.util.HashMap<>();
                        for (var v : doc.getArray("blocks")) {
                            BsonDocument b = v.asDocument();
                            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
                            if (b.getString("name").getValue().equals("Empty")) {
                                cells.remove(at);
                            } else {
                                cells.put(at, b.getString("name").getValue());
                            }
                        }
                        for (Vector3i cell : t.sheltered()) {
                            check(cells.get(cell).replaceFirst("^\\*", "").startsWith("Wood_"), file + " sheltered cell " + cell + " is " + cells.get(cell));
                        }
                        for (String biome : c.biomes()) {
                            for (int i = 0; i < s.roofs().allowed(biome).size(); i++) {
                                VillageVariety.Draw d = new VillageVariety.Draw(new VillageSwaps.Choice(i, 0, 0, 0, 0), new boolean[t.decor().size()]);
                                BuildingVariation v = VillageVariety.variation(d, t, s, exists, biome);
                                if (v.rename() == null) {
                                    continue;
                                }
                                boolean stone = false;
                                for (Map.Entry<Vector3i, String> e : cells.entrySet()) {
                                    String in = e.getValue().replaceFirst("^\\*", "");
                                    String out = v.swappedAt(e.getKey(), e.getValue()).replaceFirst("^\\*", "");
                                    stone |= out.startsWith("Rock_") && in.startsWith("Wood_");
                                    if (t.sheltered().contains(e.getKey())) {
                                        check(!out.startsWith("Rock_"), file + " " + biome + " roof " + i + ": interior " + e.getKey() + " " + in + " became " + out);
                                        check(out.equals(in) || out.startsWith("Wood_"), file + " " + biome + ": interior " + e.getKey() + " became " + out);
                                        if (!v.kept().isEmpty()) {
                                            shelteredKept++;
                                        }
                                    } else if (out.startsWith("Rock_") && in.startsWith("Wood_") && !in.contains("_Roof")) {
                                        exteriorStone++;
                                    }
                                }
                                if (stone) {
                                    stoneBuildings++;
                                    check(!v.kept().isEmpty() || t.sheltered().isEmpty(), file + " " + biome + " stone roof keeps its interior");
                                }
                            }
                        }
                    }
                }
            }
        }
        check(stoneBuildings > 0, "some buildings draw a stone roof");
        check(shelteredKept > 0, "interior cells are kept under stone roofs");
        check(exteriorStone > 0, "the exterior trim still follows a stone roof");
    }

    /** The blocks of a shipped prefab in the paste frame (anchor removed, Empty cells dropped). */
    private static Map<Vector3i, String> prefabCells(String json) {
        BsonDocument doc = BsonDocument.parse(json);
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        Map<Vector3i, String> cells = new java.util.HashMap<>();
        for (var v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
            String name = b.getString("name").getValue();
            if (name.equals("Empty")) {
                cells.remove(at);
            } else {
                cells.put(at, name);
            }
        }
        return cells;
    }

    private static String plain(String name) {
        return name.replaceFirst("^\\*", "").replaceFirst("_State_Definitions_.*", "");
    }

    /**
     * For every shipped prefab and its mirror, every biome and every roof option: no cell of a floor level ends as Rock_ when the prefab has
     * wood there, nor any stair that has a block of the building (not a roof shape) within 3 cells above it. Floor levels are found here
     * independently of the swap code: the layers where wood blocks (any wood, any shape but roof shapes) cover most of the positions
     * strictly inside the walls (the bounding box of the layer shrunk by one on each side).
     */
    static void swapsKeepEveryFloorAndCoveredStairWood() throws Exception {
        java.util.Set<String> ids = assetIds();
        java.util.function.Predicate<String> exists = ids == null ? ANY_BLOCK : n -> ids.contains(n.startsWith("*") ? n.substring(1).replaceAll("_State_Definitions_.*", "") : n);
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        java.util.regex.Pattern roofShape = java.util.regex.Pattern.compile(".*_Roof(_Flat|_Hollow|_Shallow|_Steep)?$");
        int floorCells = 0, stairCells = 0, stoneBuildings = 0;
        java.util.Set<String> seen = new java.util.TreeSet<>();
        try (var dirs = Files.list(Path.of("worldgen/Server/Prefabs/Village"))) {
            for (Path dir : dirs.filter(Files::isDirectory).sorted().collect(Collectors.toList())) {
                try (var files = Files.list(dir)) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".prefab.json")).sorted().collect(Collectors.toList())) {
                        String json = Files.readString(file);
                        PrefabAnchors.Result r = PrefabAnchors.parse("Test/" + file.getFileName(), json);
                        check(r.error() == null, file + " " + r.error());
                        BuildingTemplate t = r.template();
                        Map<Vector3i, String> cells = prefabCells(json);
                        seen.add(file.getFileName().toString());
                        // floor levels: wood (not a roof shape) on at least half of the positions inside the layer's box
                        java.util.Set<Integer> floors = new java.util.TreeSet<>();
                        Map<Integer, int[]> box = new java.util.TreeMap<>();
                        for (Vector3i at : cells.keySet()) {
                            int[] b = box.computeIfAbsent(at.y, k -> new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE});
                            b[0] = Math.min(b[0], at.x);
                            b[1] = Math.max(b[1], at.x);
                            b[2] = Math.min(b[2], at.z);
                            b[3] = Math.max(b[3], at.z);
                        }
                        for (Map.Entry<Integer, int[]> e : box.entrySet()) {
                            int[] b = e.getValue();
                            int inner = 0, wood = 0;
                            for (int x = b[0] + 1; x < b[1]; x++) {
                                for (int z = b[2] + 1; z < b[3]; z++) {
                                    inner++;
                                    String n = cells.get(new Vector3i(x, e.getKey(), z));
                                    if (n != null && plain(n).startsWith("Wood_") && !roofShape.matcher(plain(n)).matches()) {
                                        wood++;
                                    }
                                }
                            }
                            if (inner > 0 && 2 * wood >= inner) {
                                floors.add(e.getKey());
                            }
                        }
                        // the cells that must stay wood: wood cells (not roof shapes) of a floor level, and covered wood stairs
                        java.util.Set<Vector3i> mustStay = new java.util.HashSet<>();
                        for (Map.Entry<Vector3i, String> e : cells.entrySet()) {
                            String n = plain(e.getValue());
                            if (!n.startsWith("Wood_") || roofShape.matcher(n).matches()) {
                                continue;
                            }
                            Vector3i at = e.getKey();
                            if (floors.contains(at.y)) {
                                mustStay.add(at);
                                floorCells++;
                            } else if (n.endsWith("_Stairs")) {
                                for (int k = 1; k <= 3; k++) {
                                    String above = cells.get(new Vector3i(at.x, at.y + k, at.z));
                                    if (above != null && !roofShape.matcher(plain(above)).matches() && !plain(above).startsWith("Orbis_Village")) {
                                        mustStay.add(at);
                                        stairCells++;
                                        break;
                                    }
                                }
                            }
                        }
                        for (String biome : c.biomes()) {
                            for (int i = 0; i < s.roofs().allowed(biome).size(); i++) {
                                VillageVariety.Draw d = new VillageVariety.Draw(new VillageSwaps.Choice(i, 0, 0, 0, 0), new boolean[t.decor().size()]);
                                BuildingVariation v = VillageVariety.variation(d, t, s, exists, biome);
                                if (v.rename() == null) {
                                    continue;
                                }
                                boolean stone = false;
                                for (Map.Entry<Vector3i, String> e : cells.entrySet()) {
                                    String out = plain(v.swappedAt(e.getKey(), e.getValue()));
                                    stone |= out.startsWith("Rock_") && plain(e.getValue()).startsWith("Wood_");
                                    if (mustStay.contains(e.getKey())) {
                                        check(!out.startsWith("Rock_"), file.getFileName() + " " + biome + " roof " + s.roofs().allowed(biome).get(i) + ": "
                                                + (floors.contains(e.getKey().y) ? "floor" : "stair") + " " + e.getKey() + " " + plain(e.getValue()) + " became " + out);
                                    }
                                }
                                if (stone) {
                                    stoneBuildings++;
                                }
                            }
                        }
                    }
                }
            }
        }
        for (String p : new String[] {"House_Small_001", "House_Small_002", "House_Medium_001", "House_Medium_002", "Inn_001", "Inn_002", "Bakery_001",
                "Bakery_002", "Tavern_001", "Tavern_002", "Station_001", "Station_002", "Cabin_001", "Cabin_002", "Well_001", "Fountain_001"}) {
            check(seen.contains(p + ".prefab.json"), "prefab checked: " + p);
        }
        check(floorCells > 0 && stairCells > 0, "floors " + floorCells + ", stairs " + stairCells);
        check(stoneBuildings > 0, "some buildings draw a stone roof");
    }

    /**
     * The small house and its mirror, by named cells: the ground floor (y -1) and the upper floor (y 3) from corner to corner, and the
     * five wooden stairs of the flight, stay wood under every stone roof of the catalog; the slate roof still turns the roof to slate.
     */
    static void smallHouseFloorsAndStairsStayWood() throws Exception {
        java.util.Set<String> ids = assetIds();
        java.util.function.Predicate<String> exists = ids == null ? ANY_BLOCK : n -> ids.contains(n.startsWith("*") ? n.substring(1).replaceAll("_State_Definitions_.*", "") : n);
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        Map<String, int[][]> named = Map.of(
                "House_Small_001", new int[][] {{5, -1, -1}, {13, -1, 3}, {9, -1, 1}, {5, 3, -1}, {13, 3, 5}, {8, 0, -1}, {9, 1, -1}, {10, 2, -1}, {7, 3, -1}, {11, 3, -1}},
                "House_Small_002", new int[][] {{5, -1, -1}, {13, -1, 1}, {9, -1, -1}, {5, 3, -1}, {13, 3, 1}, {8, 0, 1}, {9, 1, 1}, {10, 2, 1}, {7, 3, 1}, {11, 3, 1}});
        int stoneRoofs = 0;
        for (Map.Entry<String, int[][]> p : named.entrySet()) {
            String json = Files.readString(Path.of("worldgen/Server/Prefabs/Village/House_Small/" + p.getKey() + ".prefab.json"));
            BuildingTemplate t = PrefabAnchors.parse("Test/" + p.getKey(), json).template();
            Map<Vector3i, String> cells = prefabCells(json);
            for (int[] at : p.getValue()) {
                Vector3i cell = new Vector3i(at[0], at[1], at[2]);
                String in = plain(cells.getOrDefault(cell, "none"));
                check(in.equals("Wood_Hardwood_Planks") || in.equals("Wood_Hardwood_Stairs"), p.getKey() + " " + cell + " is " + in);
                check(t.sheltered().contains(cell), p.getKey() + " " + cell + " stays wood");
            }
            for (String biome : c.biomes()) {
                List<String> roofs = s.roofs().allowed(biome);
                for (int i = 0; i < roofs.size(); i++) {
                    if (roofs.get(i).startsWith("Wood_")) {
                        continue;
                    }
                    BuildingVariation v = VillageVariety.variation(new VillageVariety.Draw(new VillageSwaps.Choice(i, 0, 0, 0, 0), new boolean[t.decor().size()]),
                            t, s, exists, biome);
                    if (v.rename() == null || v.swapped("Wood_Hardwood_Roof").equals("Wood_Hardwood_Roof")) {
                        continue;
                    }
                    stoneRoofs++;
                    for (int[] at : p.getValue()) {
                        Vector3i cell = new Vector3i(at[0], at[1], at[2]);
                        String out = plain(v.swappedAt(cell, cells.get(cell)));
                        check(out.startsWith("Wood_Hardwood_"), p.getKey() + " " + biome + " " + roofs.get(i) + ": " + cell + " became " + out);
                    }
                }
            }
        }
        check(stoneRoofs > 0, "a stone roof is drawn for the small house");
    }

    /** For every shipped prefab and every roof option allowed in any climate, no roof or trim block keeps the prefab's own family beside a renamed roof. */
    static void swapsRoofAndTrimNeverMixFamilies() throws Exception {
        java.util.Set<String> ids = assetIds();
        if (ids == null) {
            System.out.println("roof and trim families not checked against Assets.zip (not on this machine)");
        }
        java.util.function.Predicate<String> exists = ids == null ? ANY_BLOCK : n -> ids.contains(n.startsWith("*") ? n.substring(1).replaceAll("_State_Definitions_.*", "") : n);
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        String wood = s.roofs().from().replace("_Roof", "");
        java.util.Set<String> options = new java.util.TreeSet<>(s.roofs().to());
        check(options.stream().allMatch(o -> o.endsWith("_Roof")), "roof options: " + options);
        int renamedBuildings = 0;
        for (String n : new String[] {"Inn", "Bakery", "House_Small", "House_Medium", "Station"}) {
            PrefabAnchors.Result r = PrefabAnchors.parse("Test/" + n, Files.readString(Path.of("worldgen/Server/Prefabs/Village/" + n + "/" + n + "_001.prefab.json")));
            check(r.error() == null, r.error());
            BuildingTemplate t = r.template();
            for (String biome : c.biomes()) {
                for (int i = 0; i < s.roofs().allowed(biome).size(); i++) {
                    var rename = s.renamer(new VillageSwaps.Choice(i, 0, 0, 0, 0), t, exists, biome);
                    java.util.Set<String> roofFamilies = new java.util.TreeSet<>(), trimFamilies = new java.util.TreeSet<>();
                    for (String name : t.blocks()) {
                        String base = name.replaceFirst("^\\*", "").replaceFirst("_State_Definitions_.*", "");
                        String out = rename.apply(name).replaceFirst("^\\*", "").replaceFirst("_State_Definitions_.*", "");
                        for (String shape : VillageSwaps.ROOF_SHAPES) {
                            if (base.equals(s.roofs().from() + shape)) {
                                roofFamilies.add(out.substring(0, out.length() - shape.length()));
                            }
                        }
                        for (String shape : VillageSwaps.TRIM_SHAPES) {
                            if (base.equals(wood + shape)) {
                                check(exists.test(rename.apply(name)), n + " " + biome + ": " + rename.apply(name) + " exists");
                                // the trim is renamed with the roof: never left in the prefab's own wood beside another roof
                                trimFamilies.add(out.startsWith(wood) ? s.roofs().from() : "renamed");
                            }
                        }
                    }
                    if (roofFamilies.isEmpty()) {
                        continue;
                    }
                    check(roofFamilies.size() == 1, n + " " + biome + " roof in one family: " + roofFamilies);
                    if (!trimFamilies.isEmpty()) {
                        boolean own = roofFamilies.contains(s.roofs().from());
                        check(trimFamilies.equals(java.util.Set.of(own ? s.roofs().from() : "renamed")), n + " " + biome + " roof " + roofFamilies + " and trim " + trimFamilies);
                    }
                    if (!roofFamilies.contains(s.roofs().from())) {
                        renamedBuildings++;
                    }
                }
            }
        }
        check(renamedBuildings > 0, "some buildings draw another roof");
    }

    static void gorgeAndRiverPlainsAreVillageBiomes() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        java.util.List<String> wanted = new java.util.ArrayList<>(List.of("Plains_Gorge", "River_Plains_Smooth", "River_Plains_Gorge"));
        // every River_<permitted plains> custom of the game assets is a permitted biome too
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(System.getProperty("user.home") + "/repositories/hytale/server-ref/Assets.zip")) {
            java.util.Set<String> plains = new java.util.HashSet<>();
            for (String b : c.biomes()) {
                if (b.startsWith("Plains_")) {
                    plains.add(b.substring(7));
                }
            }
            zip.stream().forEach(e -> {
                String n = e.getName();
                String file = n.substring(n.lastIndexOf('/') + 1);
                if (n.startsWith("Server/World/Default/Zones/") && file.startsWith("Custom.River_Plains_") && file.endsWith(".json")) {
                    String name = file.substring(7, file.length() - 5);
                    String kind = name.substring("River_Plains_".length());
                    if (plains.contains(kind) && !wanted.contains(name)) {
                        wanted.add(name);
                    }
                }
            });
        } catch (java.io.IOException ex) {
            System.out.println("river plains not listed from Assets.zip (not on this machine)");
        }
        VillageAssets.Loaded assets = testAssets();
        VillageSwaps swaps = c.swaps();
        for (String biome : wanted) {
            check(c.biomes().contains(biome), biome + " is a catalog biome");
            check(swaps.roofs().allowed(biome).size() > 1 && swaps.beams().allowed(biome).size() > 1, biome + " is in the temperate climate");
            check(!c.stylesFor(biome).get(Apron.STYLE).ground().isEmpty() && c.stylesFor(biome).containsKey("street"), biome + " has the temperate styles");
            for (String prefix : new String[] {"", "Tile.", "Custom."}) {
                var probe = biomeProbe(x -> prefix + biome, (x, z) -> 120);
                VillagePlanning.Outcome o = VillagePlanning.planCell(1L, 0, 0, probe, assets, List.of(), List.of(), true);
                check(o.kind() != null && o.plan() != null, biome + " takes a village or a hamlet (" + prefix + ")");
            }
            check(VillagePlanning.planPortal(3L, 0, 0, biomeProbe(x -> biome, (x, z) -> 120), assets, List.of(), List.of(), true, NO_OLD, List.of()) != null,
                    "portal village on " + biome);
        }
        check(wanted.size() >= 3, "wanted " + wanted);
        // the others stay refused
        for (String refused : new String[] {"River_Forest_Gully", "Lake_Plains_Shire", "Valley_Plains_Shire", "Forest_Swamp"}) {
            check(!c.biomes().contains(refused), refused + " is not a village biome");
        }
    }

    // ---- forest biomes ----

    private static final Set<String> FOREST_BIOMES = Set.of("Forest_Aspen", "Forest_Azure", "Forest_Birch", "Forest_Cedar",
            "Forest_Cedar_Mixed", "Forest_Fir", "Forest_Flower", "Forest_Frozen", "Forest_Frozen_Light", "Forest_Redwood", "Forest_Tundra",
            "Savannah_Forest");

    static void catalogForestBiomesAreParsedAndTheOthersAbsent() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        eq(FOREST_BIOMES, c.forestBiomes());
        check(c.biomes().containsAll(FOREST_BIOMES), "the forest biomes are permitted biomes");
        for (String b : c.biomes()) {
            boolean forestName = b.startsWith("Forest_") || b.contains("_Forest_") || b.endsWith("_Forest");
            check(!forestName || FOREST_BIOMES.contains(b), b + " is a forest biome of the catalog");
            check(!b.endsWith("_Trork") && !b.endsWith("_Kweebec") && !b.startsWith("Lake_") && !b.startsWith("Valley_"), b + " is no camp, lake or valley");
        }
        for (String refused : new String[] {"Forest_Swamp", "Forest_Gully", "Forest_Moss", "Forest_Autumn", "Forest_Ghost", "Forest_Burned", "Forest_Roots", "River_Forest_Aspen",
                "River_Forest_Gully", "Forest_Aspen_Trork", "Forest_Aspen_Kweebec", "Valley_Forest_Cedar", "Lake_Forest_Frozen"}) {
            check(!c.biomes().contains(refused) && !c.forestBiomes().contains(refused), refused + " is not a village biome");
        }
        // a forest biome that is not a permitted biome is refused, an absent list is empty
        try {
            VillageCatalog.parse("{\"types\":[],\"biomes\":[\"A\"],\"forestBiomes\":[\"B\"],\"styles\":{}}");
            check(false, "forestBiomes outside biomes accepted");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("forestBiomes") && expected.getMessage().contains("B"), expected.getMessage());
        }
        eq(Set.of(), VillageCatalog.parse("{\"types\":[],\"biomes\":[\"A\"],\"styles\":{}}").forestBiomes());
        eq(Set.of("A"), VillageCatalog.parse("{\"types\":[],\"biomes\":[\"A\"],\"forestBiomes\":[\"A\"],\"styles\":{}}").forestBiomes());
    }

    static void forestBiomesHaveClimatesTreesAndGroundStyles() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        for (String b : FOREST_BIOMES) {
            String like = b.equals("Savannah_Forest") ? "Savannah_Plains"
                    : Set.of("Forest_Aspen", "Forest_Azure", "Forest_Birch", "Forest_Flower").contains(b) ? "Plains_Birch" : "Plains_Tundra";
            eq(s.roofs().allowed(like), s.roofs().allowed(b));
            eq(s.beams().allowed(like), s.beams().allowed(b));
            check(s.roofs().allowed(b).size() > 1, b + " has roof options");
            long groups = c.trees().groups().stream().filter(g -> g.biomes().contains(b)).count();
            eq(1L, groups);
            VillageCatalog.PathStyle street = c.stylesFor(b).get("street");
            check(!street.outline().isEmpty() && !street.ground().isEmpty(), b + " has a road style");
        }
        List<String> frozen = c.stylesFor("Forest_Frozen").get("street").outline();
        check(frozen.contains("Soil_Snow") && frozen.contains("Soil_Grass_Cold") && !frozen.contains("Soil_Grass") && !frozen.contains("Soil_Sand"), "frozen forest road edge " + frozen);
        List<String> fir = c.stylesFor("Forest_Fir").get("lane").outline();
        check(fir.contains("Soil_Grass_Cold") && !fir.contains("Soil_Snow") && !fir.contains("Soil_Leaves"), "fir forest road edge " + fir);
        check(c.stylesFor("Forest_Redwood").get("street").outline().containsAll(List.of("Soil_Needles", "Soil_Leaves", "Soil_Grass_Cold")), "redwood forest road edge");
        check(c.stylesFor("Forest_Birch").get("street").outline().containsAll(List.of("Soil_Leaves", "Soil_Grass")), "birch forest road edge");
        check(c.stylesFor("Savannah_Forest").get("street").outline().contains("Soil_Grass_Dry"), "dry forest road edge");
        check(c.stylesFor("Forest_Frozen").get("street").foliage().contains("Plant_Grass_Snowy_Short"), "frozen forest foliage");
        check(c.stylesFor("Savannah_Forest").get(Apron.STYLE).ground().contains("Soil_Gravel_Sand"), "dry forest apron");
        java.util.Set<String> ids = assetIds();
        if (ids == null) {
            System.out.println("forest road blocks not checked against Assets.zip (not on this machine)");
            return;
        }
        for (String b : FOREST_BIOMES) {
            for (VillageCatalog.PathStyle st : c.stylesFor(b).values()) {
                for (String id : st.blocks()) {
                    check(ids.contains(id), b + ": " + id + " exists in the game");
                }
            }
        }
    }

    /** Biome "Forest_Fir" inside the area, "Plains_Shire" outside, flat ground, counting every biome read. */
    private static com.keepkoolz.orbishorizon.api.TerrainProbe woodProbe(java.util.function.BiPredicate<Integer, Integer> inWood, String outside, int[] reads) {
        return new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) { return 120; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { if (reads != null) { reads[0]++; } return inWood.test(x, z) ? "Tile.Forest_Fir" : outside; }
        };
    }

    private static final Set<String> FIR_ONLY = Set.of("Forest_Fir");
    private static final Set<String> FIR_AND_SHIRE = Set.of("Forest_Fir", "Plains_Shire");

    static void forestBeltSamplesBeyondTheExtentOfEachSize() {
        eq(88, ForestBelt.extent(VillageSites.VILLAGE_RADIUS));
        eq(56, ForestBelt.extent(VillageSites.HAMLET_RADIUS));
        eq(32, ForestBelt.width(VillageSites.VILLAGE_RADIUS));
        eq(24, ForestBelt.width(VillageSites.HAMLET_RADIUS));
        eq(80, ForestBelt.SHARE_PERCENT);
        for (int radius : new int[] {VillageSites.VILLAGE_RADIUS, VillageSites.HAMLET_RADIUS}) {
            int lo = ForestBelt.extent(radius) + ForestBelt.width(radius) / ForestBelt.RINGS - 1, hi = ForestBelt.extent(radius) + ForestBelt.width(radius) + 1;
            double[] range = {Double.MAX_VALUE, 0};
            int[] reads = {0};
            var probe = new com.keepkoolz.orbishorizon.api.TerrainProbe() {
                public int height(int x, int z) { return 120; }
                public String zone(int x, int z) { return "Zone1_Tier1"; }
                public String biome(int x, int z) {
                    reads[0]++;
                    double d = Math.hypot(x - 1000, z + 500);
                    range[0] = Math.min(range[0], d);
                    range[1] = Math.max(range[1], d);
                    return reads[0] % 5 == 0 ? "Plains_Shire" : "Forest_Fir";
                }
            };
            ForestBelt.Verdict v = ForestBelt.check(probe, FIR_ONLY, 1000, -500, radius);
            check(v.enough() && v.total() == ForestBelt.samples(radius) && reads[0] <= v.total(), "four in five is enough: " + v);
            check(range[0] >= lo && range[1] <= hi, "samples between " + lo + " and " + hi + " blocks: " + range[0] + " to " + range[1]);
        }
        check(ForestBelt.samples(VillageSites.VILLAGE_RADIUS) > ForestBelt.samples(VillageSites.HAMLET_RADIUS), "a village samples a wider belt than a hamlet");
        int total = ForestBelt.samples(VillageSites.VILLAGE_RADIUS);
        int[] reads = {0};
        ForestBelt.Verdict none = ForestBelt.check(woodProbe((x, z) -> false, "Plains_Shire", reads), FIR_ONLY, 0, 0, VillageSites.VILLAGE_RADIUS);
        check(!none.enough() && reads[0] <= total - ForestBelt.SHARE_PERCENT * total / 100 + 2, "no forest stops the reading early: " + reads[0] + " of " + total);
    }

    static void forestBeltAcceptsTheInsideOfAForestAndRefusesItsEdge() {
        int edge = 2000;
        var halfPlane = woodProbe((x, z) -> x < edge, "Plains_Shire", null);
        int v = VillageSites.VILLAGE_RADIUS, h = VillageSites.HAMLET_RADIUS;
        check(ForestBelt.check(halfPlane, FIR_ONLY, edge - 300, 0, v).enough(), "deep in the forest");
        check(ForestBelt.check(halfPlane, FIR_ONLY, edge - ForestBelt.extent(v) - ForestBelt.width(v) - 5, 0, v).enough(), "a belt of forest all around");
        check(!ForestBelt.check(halfPlane, FIR_ONLY, edge - 10, 0, v).enough(), "at the edge, plains on one side");
        check(!ForestBelt.check(halfPlane, FIR_ONLY, edge + 10, 0, h).enough(), "on the plains side of the edge");
        // each size is judged on its own extent: 70 blocks from the edge a hamlet has its belt of forest, a village does not
        check(ForestBelt.check(halfPlane, FIR_ONLY, edge - 70, 0, h).enough(), "a hamlet 70 blocks from the edge");
        check(!ForestBelt.check(halfPlane, FIR_ONLY, edge - 70, 0, v).enough(), "a village 70 blocks from the edge");
        // a small wood is swallowed whole
        var wood = woodProbe((x, z) -> Math.hypot(x - 500, z - 500) < 60, "Plains_Shire", null);
        check(!ForestBelt.check(wood, FIR_ONLY, 500, 500, h).enough() && !ForestBelt.check(wood, FIR_ONLY, 500, 500, v).enough(), "a wood the settlement swallows");
        // only the forest biomes of the catalog count: water, a camp or another biome in the belt is no forest
        var swamp = woodProbe((x, z) -> false, "Tile.Forest_Swamp", null);
        check(!ForestBelt.check(swamp, FIR_ONLY, 0, 0, h).enough(), "a swamp is not forest");
        check(ForestBelt.applies(halfPlane, FIR_ONLY, edge - 5, 0) && !ForestBelt.applies(halfPlane, FIR_ONLY, edge + 5, 0) && !ForestBelt.applies(halfPlane, Set.of(), edge - 5, 0),
                "the rule applies to a centre in a forest biome only");
    }

    static void siteSearchInALargeForestIsUnchanged() {
        int[] reads = {0};
        var forest = woodProbe((x, z) -> true, "Plains_Shire", reads);
        for (int radius : new int[] {VillageSites.VILLAGE_RADIUS, VillageSites.HAMLET_RADIUS}) {
            List<int[]> ruled = VillageSites.find(1L, 0, 0, forest, FIR_ONLY, radius, List.of(), VillageSites.MAX_VILLAGE_SITES, VillageSites.MAX_VILLAGE_TRIED, List.of(), null, FIR_ONLY);
            List<int[]> free = VillageSites.find(1L, 0, 0, forest, FIR_ONLY, radius, List.of(), VillageSites.MAX_VILLAGE_SITES, VillageSites.MAX_VILLAGE_TRIED, List.of(), null, Set.of());
            check(!ruled.isEmpty(), "sites in the middle of a large forest");
            eq(free.stream().map(java.util.Arrays::toString).toList(), ruled.stream().map(java.util.Arrays::toString).toList());
        }
        // the belts of the sites kept cost at most their samples on top of the grid
        reads[0] = 0;
        VillageSites.find(1L, 0, 0, forest, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), VillageSites.MAX_VILLAGE_SITES, VillageSites.MAX_VILLAGE_TRIED, List.of(), null, FIR_ONLY);
        check(reads[0] <= 576 + VillageSites.MAX_VILLAGE_SITES * ForestBelt.samples(VillageSites.VILLAGE_RADIUS) + 8 * 576, "biome reads " + reads[0]);
    }

    static void siteSearchRefusesASmallWoodAndAForestEdge() {
        // the only permitted ground is a wood of 60 blocks around the middle (less than the inner ring of the belt of a hamlet) of the cell: without the rule a village goes there
        var wood = woodProbe((x, z) -> Math.hypot(x - 768, z - 768) < 60, "Tile.Forest_Swamp", null);
        for (int radius : new int[] {VillageSites.VILLAGE_RADIUS, VillageSites.HAMLET_RADIUS}) {
            List<int[]> free = VillageSites.find(1L, 0, 0, wood, FIR_ONLY, radius, List.of(), VillageSites.MAX_VILLAGE_SITES, VillageSites.MAX_VILLAGE_TRIED, List.of(), null, Set.of());
            check(!free.isEmpty(), "control: the wood takes a settlement without the rule (radius " + radius + ")");
            List<String> why = new java.util.ArrayList<>();
            List<int[]> ruled = VillageSites.find(1L, 0, 0, wood, FIR_ONLY, radius, List.of(), VillageSites.MAX_VILLAGE_SITES, VillageSites.MAX_VILLAGE_TRIED, List.of(),
                    (x, z, reason) -> why.add(reason), FIR_ONLY);
            check(ruled.isEmpty(), "a small wood is refused (radius " + radius + ")");
            check(why.stream().anyMatch(r -> r.startsWith("forest belt too thin")), "the reason is the belt: " + why);
        }
        // a strip of forest 160 blocks wide: the belt of a village reaches the plains on both sides
        var strip = woodProbe((x, z) -> x >= 700 && x < 860, "Tile.Forest_Swamp", null);
        check(!VillageSites.find(1L, 0, 0, strip, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), 8, 48, List.of(), null, Set.of()).isEmpty(), "control: the strip takes a village without the rule");
        check(VillageSites.find(1L, 0, 0, strip, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), 8, 48, List.of(), null, FIR_ONLY).isEmpty(), "a strip of forest is refused");
        // the edge of a forest: the sites kept are well inside it
        var edge = woodProbe((x, z) -> x < 900, "Tile.Forest_Swamp", null);
        List<int[]> inside = VillageSites.find(1L, 0, 0, edge, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), 8, 48, List.of(), null, FIR_ONLY);
        check(!inside.isEmpty(), "sites well inside the forest");
        for (int[] site : inside) {
            check(site[0] <= 900 - 60, "no site within 60 blocks of the edge: " + site[0]);
        }
    }

    static void siteSearchKeepsTodaysResultForAPlainsCentre() {
        // a wood of 60 blocks near the middle of a plain: for a plains centre the wood stays a forbidden biome, as before the forests
        for (int[] at : new int[][] {{768, 768}, {600, 900}, {900, 600}}) {
            var world = woodProbe((x, z) -> Math.hypot(x - at[0], z - at[1]) < 60, "Plains_Shire", null);
            for (int radius : new int[] {VillageSites.VILLAGE_RADIUS, VillageSites.HAMLET_RADIUS}) {
                List<int[]> today = VillageSites.find(1L, 0, 0, world, Set.of("Plains_Shire"), radius, List.of(), 8, 48, List.of(), null, Set.of());
                List<int[]> ruled = VillageSites.find(1L, 0, 0, world, FIR_AND_SHIRE, radius, List.of(), 8, 48, List.of(), null, FIR_ONLY);
                check(today.size() >= 3, "control sites " + today.size());
                eq(today.stream().map(java.util.Arrays::toString).toList(), ruled.stream().map(java.util.Arrays::toString).toList());
                for (int[] site : ruled) {
                    check(Math.hypot(site[0] - at[0], site[1] - at[1]) >= 60, "no plains-centred site on the wood");
                }
            }
        }
    }

    static void siteSearchBeltCapDoesNotEndTheSearch() {
        // a large forest where the ground near the portal is too uneven: the sites that fail on relief cost no belt check
        var rough = new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) { return Math.hypot(x, z) < 100 ? 100 + Math.floorMod(x / 8 + z / 8, 2) * 30 : 120; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { return "Tile.Forest_Fir"; }
        };
        List<int[]> sites = VillageSites.findAroundPortal(0, 0, rough, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null, FIR_ONLY);
        check(!sites.isEmpty(), "a flat site beyond the rough ground is found in a large forest");
    }

    static void siteRefusalAppliesThePointRules() {
        int v = VillageSites.VILLAGE_RADIUS, h = VillageSites.HAMLET_RADIUS;
        var plain = biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
        check(VillageSites.siteRefusal(plain, FIR_AND_SHIRE, FIR_ONLY, 10, 20, v) == null, "a flat dry plain is accepted");
        check(VillageSites.siteRefusal(plain, FIR_AND_SHIRE, FIR_ONLY, 10, 20, h) == null, "a flat dry plain is accepted for a hamlet");
        // only the biome at the centre counts: a forbidden one gives its name, a forbidden biome on the circle does not refuse
        eq(VillageSites.REFUSED_BIOME + "Plains_Shire", VillageSites.siteRefusal(plain, FIR_ONLY, FIR_ONLY, 10, 20, v));
        var edge = biomeProbe(x -> x < 100 ? "Plains_Shire" : "Desert_Dune", (x, z) -> 120);
        check(VillageSites.siteRefusal(edge, Set.of("Plains_Shire"), Set.of(), 50, 0, v) == null, "a plains centre near a forbidden biome is accepted");
        eq(VillageSites.REFUSED_BIOME + "Desert_Dune", VillageSites.siteRefusal(edge, Set.of("Plains_Shire"), Set.of(), 150, 0, v));
        // valley, river and camp variants count as their base biome
        var valley = biomeProbe(x -> "Valley_Plains_Shire", (x, z) -> 120);
        check(VillageSites.siteRefusal(valley, FIR_AND_SHIRE, FIR_ONLY, 0, 0, v) == null, "a valley of an allowed plain is accepted");
        eq("Plains_Smooth", VillageSites.forcedBiome("Plains_Smooth_Trork"));
        eq("Plains_Birch", VillageSites.forcedBiome("River_Plains_Birch_Kweebec"));
        eq("Glacier", VillageSites.forcedBiome("Valley_Glacier"));
        eq("Desert_Barren", VillageSites.forcedBiome("Desert_Barren"));
        // uneven ground, then water
        var rough = biomeProbe(x -> "Plains_Shire", (x, z) -> 120 + Math.floorMod(x / 8, 2) * 40);
        eq(VillageSites.REFUSED_RELIEF, VillageSites.siteRefusal(rough, FIR_AND_SHIRE, FIR_ONLY, 0, 0, v));
        var lake = biomeProbe(x -> "Plains_Shire", (x, z) -> Math.hypot(x - 20, z) < 10 ? com.keepkoolz.orbishorizon.api.Terrain.SEA_LEVEL - 5 : 120);
        eq(VillageSites.REFUSED_RELIEF, VillageSites.siteRefusal(lake, FIR_AND_SHIRE, FIR_ONLY, 0, 0, v));
        // a forest centre needs its belt: a small wood is refused, a large forest accepted
        var wood = woodProbe((x, z) -> Math.hypot(x - 500, z - 500) < 60, "Plains_Shire", null);
        eq(VillageSites.REFUSED_FOREST, VillageSites.siteRefusal(wood, FIR_AND_SHIRE, FIR_ONLY, 500, 500, h));
        var large = woodProbe((x, z) -> true, "Plains_Shire", null);
        check(VillageSites.siteRefusal(large, FIR_ONLY, FIR_ONLY, 500, 500, v) == null, "the middle of a large forest is accepted");
        // a plains centre next to a small wood is accepted: the wood around is not read
        check(VillageSites.siteRefusal(wood, FIR_AND_SHIRE, FIR_ONLY, 500 + 100, 500, h) == null, "a plains centre beside a wood is accepted");
    }

    static void forcedEntryIsSavedAndNeverMoves() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get(); r.load(tmp);
        GeneratedVillages.Entry normal = r.add("w", 1, 2, 5L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        check(!normal.forced, "an entry is not forced by default");
        GeneratedVillages.Entry f = r.add("w", 1, 2, 5L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {12, 22}), null, null, null, null, true, "Plains_Shire", true);
        check(f.forced && f.fallback, "forced hamlet");
        r.load(tmp);
        List<GeneratedVillages.Entry> back = r.entries("w");
        eq(2, back.size());
        check(!back.get(0).forced, "the normal entry stays normal");
        check(back.get(1).forced, "forced is read back");
        eq(GeneratedVillages.Kind.HAMLET, back.get(1).kind);
        check(!GeneratedVillages.plansVillage(back.get(1)), "a forced hamlet plans a hamlet layout");
        GeneratedVillages.Entry fv = new GeneratedVillages.Entry("w", 0, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.<int[]>of(new int[] {0, 0}));
        fv.forced = true;
        check(GeneratedVillages.plansVillage(fv), "a forced village plans a village layout whatever its cell draws");
        check(!GeneratedVillages.displaceable(fv), "a forced entry is never displaced");
        check(!GenerationListener.moveVillage(r, fv), "a forced entry never moves");
        eq(0, fv.active);
        check(!SettlementLocks.id(fv).equals(SettlementLocks.id(new GeneratedVillages.Entry("w", 0, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.<int[]>of(new int[] {0, 0})))),
                "a forced settlement has its own lock identity in its cell");
        GeneratedVillages.Entry landHamlet = new GeneratedVillages.Entry("w", -1, 0, 5L, GeneratedVillages.Kind.HAMLET, List.<int[]>of(new int[] {-1120, 352}));
        GeneratedVillages.Entry portalHamlet = new GeneratedVillages.Entry("w", -1, 0, 7L, GeneratedVillages.Kind.HAMLET, List.<int[]>of(new int[] {-680, 225}),
                new int[] {-608, 390}, false);
        eq("hamlet:-1:0", SettlementLocks.id(landHamlet));
        eq("hamlet:-1:0:portal:-608:390", SettlementLocks.id(portalHamlet));
        // a forced entry is built on explored terrain whatever the setting, and decides BUILD on old loaded chunks
        check(GenerationListener.buildsOnOldTerrain(false, fv) && GenerationListener.buildsOnOldTerrain(true, normal) && !GenerationListener.buildsOnOldTerrain(false, normal),
                "old terrain rule");
        List<long[]> chunks = List.of(new long[] {0, 0}, new long[] {1, 0});
        eq(GenerationListener.Decision.BUILD, GenerationListener.decide(chunks, c -> false, c -> true, GenerationListener.buildsOnOldTerrain(false, fv)));
        eq(GenerationListener.Decision.ABANDON, GenerationListener.decide(chunks, c -> false, c -> true, GenerationListener.buildsOnOldTerrain(false, normal)));
        // reviving never takes a forced entry up
        fv.state = GeneratedVillages.State.ABANDONED;
        eq(0, GenerationListener.reviveVillages(r, List.of(fv), List.of()).size());
    }

    static void portalSearchFollowsTheForestRule() {
        var wood = woodProbe((x, z) -> Math.hypot(x - 150, z) < 100, "Plains_Shire", null);
        List<String> why = new java.util.ArrayList<>();
        List<int[]> sites = VillageSites.findAroundPortal(0, 0, wood, FIR_AND_SHIRE, VillageSites.VILLAGE_RADIUS, List.of(), List.of(), (x, z, r) -> why.add(r), FIR_ONLY);
        check(!sites.isEmpty(), "a plains site is found around the portal");
        for (int[] site : sites) {
            check(Math.hypot(site[0] - 150, site[1]) >= 100, "no site centred in the small wood: " + java.util.Arrays.toString(site));
        }
        check(why.stream().anyMatch(r -> r.startsWith("forest belt too thin")), "the wood candidates are refused for their belt: " + why.size());
        var large = woodProbe((x, z) -> true, "Plains_Shire", null);
        check(!VillageSites.findAroundPortal(0, 0, large, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null, FIR_ONLY).isEmpty(), "a village in a large forest around the portal");
        // for a plains centre the wood stays a forbidden biome: the same sites as with no forest biome at all
        List<int[]> today = VillageSites.findAroundPortal(0, 0, wood, Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null, Set.of());
        List<int[]> ruled = VillageSites.findAroundPortal(0, 0, wood, FIR_AND_SHIRE, VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null, FIR_ONLY);
        eq(today.stream().map(java.util.Arrays::toString).toList(), ruled.stream().map(java.util.Arrays::toString).toList());
        var onlyWood = woodProbe((x, z) -> Math.hypot(x - 150, z) < 100, "Tile.Forest_Swamp", null);
        check(VillageSites.findAroundPortal(0, 0, onlyWood, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null, Set.of()).size() > 0, "control: without the rule the small wood takes a portal village");
        check(VillageSites.findAroundPortal(0, 0, onlyWood, FIR_ONLY, VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null, FIR_ONLY).isEmpty(), "a small wood around the portal is refused");
    }

    static void forestCellPlansAVillageOnlyInALargeForest() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        check(assets.catalog().biomes().contains("Forest_Fir") && assets.catalog().forestBiomes().contains("Forest_Fir"), "the test catalog keeps the forest biomes");
        VillagePlanning.Outcome big = VillagePlanning.planCell(1L, 0, 0, woodProbe((x, z) -> true, "Plains_Shire", null), assets, List.of(), List.of(), true);
        check(big.kind() != null && big.plan() != null && !big.sites().isEmpty() && big.station() == null, "a village or a hamlet in a large forest");
        VillagePlanning.Outcome again = VillagePlanning.planCell(1L, 0, 0, woodProbe((x, z) -> true, "Plains_Shire", null), assets, List.of(), List.of(), true);
        eq(big.kind(), again.kind());
        eq(big.sites().stream().map(java.util.Arrays::toString).toList(), again.sites().stream().map(java.util.Arrays::toString).toList());
        eq(big.plan().buildings().size(), again.plan().buildings().size());
        var wood = woodProbe((x, z) -> Math.hypot(x - 768, z - 768) < 60, "Tile.Forest_Swamp", null);
        VillagePlanning.Outcome small = VillagePlanning.planCell(1L, 0, 0, wood, assets, List.of(), List.of(), true);
        check(small.kind() == null && small.station() != null, "a small wood gives a lone station");
        // the same wood is a village site in a world that has the rule off (no forest biomes in the catalog)
        VillageAssets.Loaded noRule = new VillageAssets.Loaded(new VillageCatalog(assets.catalog().types(), assets.catalog().biomes(), assets.catalog().styles()), assets.templates(), List.of());
        VillagePlanning.Outcome free = VillagePlanning.planCell(1L, 0, 0, wood, noRule, List.of(), List.of(), true);
        check(free.kind() != null, "control: without forest biomes the small wood takes a settlement");
    }

    static void swapsFollowTheRealBiomeMapping() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        Class<?> table = Class.forName("com.keepkoolz.orbishorizon.BiomeWoodTable");
        java.lang.reflect.Field f = table.getDeclaredField("SPECIES");
        f.setAccessible(true);
        @SuppressWarnings("unchecked") Map<String, String> species = (Map<String, String>) f.get(null);
        Set<String> coldWoods = Set.of("Fir", "Redwood", "Cedar"), aridWoods = Set.of("Dry", "Palm", "Palo", "Gumboab", "Bottletree");
        Set<String> coldRoofs = Set.of("Wood_Hardwood_Roof", "Wood_Darkwood_Roof", "Wood_Softwood_Roof", "Rock_Slate_Cobble_Roof");
        Set<String> aridRoofs = Set.of("Wood_Hardwood_Roof", "Wood_Lightwood_Roof", "Rock_Sandstone_Cobble_Roof", "Rock_Lime_Cobble_Roof");
        Set<String> coldBeams = Set.of("Wood_Ash_Trunk", "Wood_Aspen_Trunk", "Wood_Fir_Trunk", "Wood_Cedar_Trunk");
        Set<String> aridBeams = Set.of("Wood_Ash_Trunk", "Wood_Dry_Trunk", "Wood_Palo_Trunk");
        Set<String> notTemperate = Set.of("Wood_Fir_Trunk", "Wood_Cedar_Trunk", "Wood_Dry_Trunk", "Wood_Palo_Trunk", "Rock_Sandstone_Cobble_Roof");
        int mapped = 0;
        for (String biome : c.biomes()) {
            Set<String> woods = new java.util.HashSet<>();
            for (Map.Entry<String, String> e : species.entrySet()) {
                if (e.getKey().endsWith("/" + biome) || e.getKey().endsWith("_" + biome)) {
                    woods.add(e.getValue());
                }
            }
            check(s.roofs().allowed(biome).size() > 1 && s.beams().allowed(biome).size() > 1, biome + " has options");
            check(s.roofs().allowed(biome).contains(s.roofs().from()) && s.beams().allowed(biome).contains(s.beams().from()), biome + " keeps the prefab's own");
            if (woods.isEmpty()) {
                continue;
            }
            mapped++;
            boolean cold = coldWoods.containsAll(woods), arid = aridWoods.containsAll(woods);
            check(cold || arid || woods.stream().noneMatch(w -> coldWoods.contains(w) || aridWoods.contains(w)), biome + " mixes climates " + woods);
            if (cold) {
                check(coldRoofs.containsAll(s.roofs().allowed(biome)) && coldBeams.containsAll(s.beams().allowed(biome)), biome + " is cold, options " + s.roofs().allowed(biome) + s.beams().allowed(biome));
            } else if (arid) {
                check(aridRoofs.containsAll(s.roofs().allowed(biome)) && aridBeams.containsAll(s.beams().allowed(biome)), biome + " is arid, options " + s.roofs().allowed(biome) + s.beams().allowed(biome));
            } else {
                check(s.roofs().allowed(biome).stream().noneMatch(notTemperate::contains) && s.beams().allowed(biome).stream().noneMatch(notTemperate::contains), biome + " is temperate");
            }
        }
        check(mapped >= 8, "most catalog biomes are in the wood table: " + mapped);
        // the drawn renaming only ever gives an allowed option
        BuildingTemplate t = blocksTemplate("Wood_Hardwood_Roof_Steep", "Wood_Ash_Trunk");
        for (String biome : new String[] {"Plains_Frozen", "Plains_Tundra", "Desert_Red", "Savannah_Plains", "Plains_Birch"}) {
            Set<String> roofs = new java.util.HashSet<>(), beams = new java.util.HashSet<>();
            for (int i = 0; i < 300; i++) {
                var rename = s.renamer(new VillageSwaps.Choice(i * 7919, i * 104729, 0, 0, 0), t, ANY_BLOCK, biome);
                roofs.add(rename.apply("Wood_Hardwood_Roof_Steep"));
                beams.add(rename.apply("Wood_Ash_Trunk"));
            }
            check(s.roofs().allowed(biome).stream().map(o -> o + "_Steep").collect(Collectors.toSet()).equals(roofs), biome + " roofs drawn: " + roofs);
            check(new java.util.HashSet<>(s.beams().allowed(biome)).equals(beams), biome + " beams drawn: " + beams);
        }
        check(com.keepkoolz.orbishorizon.api.BuildingVariation.NONE.isNone(), "NONE changes nothing");
        eq("x", com.keepkoolz.orbishorizon.api.BuildingVariation.NONE.swapped("x"));
    }

    static void swapsBeamsFollowTheirFormAndState() {
        VillageSwaps s = new VillageSwaps(null, new VillageSwaps.Family("Wood_Ash_Trunk", List.of("Wood_Ash_Trunk", "Wood_Oak_Trunk")), List.of(), List.of(), List.of());
        BuildingTemplate t = blocksTemplate("Wood_Ash_Trunk");
        var rename = s.renamer(new VillageSwaps.Choice(0, 1, 0, 0, 0), t, ANY_BLOCK);
        eq("Wood_Oak_Trunk", rename.apply("Wood_Ash_Trunk"));
        eq("Wood_Oak_Trunk_Full", rename.apply("Wood_Ash_Trunk_Full"));
        eq("Wood_Ash_Roots", rename.apply("Wood_Ash_Roots"));
    }

    private static final String CORN = "Plant_Crop_Corn_Block_Eternal";

    /** The shipped farm prefabs (and their mirror) plant corn, wheat, carrot and potato: the crop swap renames the corn only. */
    static void swapsCropsTurnTheCornOfAFarmIntoACropOfItsClimate() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        check(s.crops() != null, "the catalog has crops");
        eq(CORN, s.crops().from());
        java.util.Map<String, java.util.Set<String>> climates = s.climates();
        java.util.Set<String> ids = assetIds();
        if (ids == null) {
            System.out.println("crop ids not checked against Assets.zip (not on this machine)");
        }
        for (String n : new String[] {"001", "002"}) {
            BuildingTemplate farm = shippedTemplate("Farm", n);
            check(s.cropApplies(farm), "crops apply to Farm_" + n);
            for (String id : s.crops().to()) {
                check(ids == null || ids.contains(id), id + " exists");
            }
            for (String biome : c.biomes()) {
                java.util.Set<String> climate = new java.util.HashSet<>();
                for (var e : climates.entrySet()) {
                    if (e.getValue().contains(biome)) {
                        climate.add(e.getKey());
                    }
                }
                check(climate.size() == 1, biome + " has one climate: " + climate);
                List<String> options = s.cropOptions(farm, biome);
                List<String> expected = climate.contains("arid") ? List.of("Plant_Crop_Chilli_Block_Eternal", "Plant_Crop_Tomato_Block_Eternal")
                        : climate.contains("cold") ? List.of("Plant_Crop_Turnip_Block_Eternal", "Plant_Crop_Cauliflower_Block_Eternal") : List.of(CORN);
                eq(expected, options);
                for (int i = 0; i < options.size(); i++) {
                    var rename = s.renamer(new VillageSwaps.Choice(0, 0, 0, 0, 0, i), farm, ANY_BLOCK, biome);
                    eq(options.get(i), rename.apply(CORN));
                    for (String keep : new String[] {"Plant_Crop_Wheat_Block_Eternal", "Plant_Crop_Carrot_Block_Eternal", "Plant_Crop_Potato_Block_Eternal",
                            "Plant_Crop_Turnip_Block_Eternal", "Plant_Crop_Pumpkin_Block_Eternal", "Soil_Grass_Full"}) {
                        eq(keep, rename.apply(keep));
                    }
                }
            }
        }
        // a biome that is in no climate and an unknown biome keep the corn, and so does a crop that does not exist
        BuildingTemplate farm = shippedTemplate("Farm", "001");
        eq(List.of(), s.cropOptions(farm, "Swamp_Marsh"));
        eq(CORN, s.renamer(new VillageSwaps.Choice(0, 0, 0, 0, 0, 3), farm, ANY_BLOCK, "").apply(CORN));
        eq(CORN, s.renamer(new VillageSwaps.Choice(0, 0, 0, 0, 0, 0), farm, n -> !n.contains("Chilli"), "Desert_Red").apply(CORN));
        // the state suffix and the star of a block stay
        eq("*Plant_Crop_Turnip_Block_Eternal_State_Definitions_X", s.renamer(new VillageSwaps.Choice(0, 0, 0, 0, 0, 0), farm, ANY_BLOCK, "Plains_Shire")
                .apply("*Plant_Crop_Corn_Block_Eternal_State_Definitions_X"));
        // a house has no corn
        check(!s.cropApplies(shippedTemplate("House_Small")), "no crops in a house");
        // the draw is a function of the seed: the same building draws the same crop
        eq(VillageVariety.draw(7L, 2, 0, farm, s), VillageVariety.draw(7L, 2, 0, farm, s));
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int seed = 0; seed < 40; seed++) {
            VillageVariety.Draw d = VillageVariety.draw(seed, 1, 0, farm, s);
            seen.add(VillageVariety.variation(d, farm, s, ANY_BLOCK, "Desert_Red").swapped(CORN));
        }
        eq(java.util.Set.of("Plant_Crop_Chilli_Block_Eternal", "Plant_Crop_Tomato_Block_Eternal"), seen);
    }

    /** The crop group is read with its climates: a first option can be restricted, an empty list throws, a group in a catalog without climates parses. */
    static void swapsCropsParse() {
        VillageSwaps s = VillageSwaps.parse(BsonDocument.parse("{\"climates\": {\"hot\": [\"A\"]}, \"crops\": {\"from\": \"X\", \"to\": [{\"id\": \"X\", \"biomes\": [\"B\"]}, "
                + "{\"id\": \"Y\", \"biomes\": [\"hot\"]}]}}"));
        eq(List.of("X"), s.crops().allowed("B"));
        eq(List.of("Y"), s.crops().allowed("A"));
        eq(List.of(), s.crops().allowed("C"));
        eq(java.util.Set.of("A"), s.climates().get("hot"));
        check(!s.isEmpty(), "crops alone are a swap");
        boolean threw = false;
        try {
            VillageSwaps.parse(BsonDocument.parse("{\"crops\": {\"from\": \"X\", \"to\": []}}"));
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "an empty crop list is refused");
        eq(null, VillageSwaps.parse(BsonDocument.parse("{}")).crops());
        // a roof family still refuses a restricted first option
        threw = false;
        try {
            VillageSwaps.parse(BsonDocument.parse("{\"roofs\": {\"from\": \"X\", \"to\": [{\"id\": \"X\", \"biomes\": [\"B\"]}, \"Y\"]}}"));
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "the first roof option stays unrestricted");
    }

    static void swapsTextilesTakeTheirAccordOnCurtainsAndRugs() {
        VillageSwaps s = new VillageSwaps(null, null, List.of(new VillageSwaps.Accord("Blue", "Red"), new VillageSwaps.Accord("White", "Blue")), List.of(), List.of());
        BuildingTemplate t = blocksTemplate("Cloth_Roof_Orange_Flap", "Cloth_Roof_Red_Flat");
        var rename = s.renamer(new VillageSwaps.Choice(0, 0, 1, 0, 0), t, ANY_BLOCK);
        eq("Cloth_Roof_White_Flap", rename.apply("Cloth_Roof_Orange_Flap"));
        eq("Cloth_Roof_White_Flap", rename.apply("Cloth_Roof_Blue_Flap"));
        eq("Cloth_Roof_Blue_Flat", rename.apply("Cloth_Roof_Red_Flat"));
        eq("Cloth_Roof_Hide_Flat", rename.apply("Cloth_Roof_Hide_Flat"));
        eq("Cloth_Roof_Leather_Flat", rename.apply("Cloth_Roof_Leather_Flat"));
        eq("Cloth_Roof_Leather_Flap", rename.apply("Cloth_Roof_Leather_Flap"));
        eq("Cloth_Roof_Red", rename.apply("Cloth_Roof_Red"));
        eq("Cloth_Modern_Red_Roof_Flat", rename.apply("Cloth_Modern_Red_Roof_Flat"));
        // a colour that does not exist leaves the block as it is
        var none = s.renamer(new VillageSwaps.Choice(0, 0, 1, 0, 0), t, n -> !n.equals("Cloth_Roof_White_Flap"));
        eq("Cloth_Roof_Orange_Flap", none.apply("Cloth_Roof_Orange_Flap"));
        eq("Cloth_Roof_Blue_Flat", none.apply("Cloth_Roof_Red_Flat"));
    }

    static void swapsAwningsKeepOneColourForFlapAndFlat() {
        VillageSwaps s = new VillageSwaps(null, null, List.of(), List.of("Red", "DarkGreen"), List.of());
        BuildingTemplate t = blocksTemplate("Cloth_Modern_Red_Roof_Vertical_Flap");
        var rename = s.renamer(new VillageSwaps.Choice(0, 0, 0, 1, 0), t, ANY_BLOCK);
        eq("Cloth_Modern_DarkGreen_Roof_Vertical_Flap", rename.apply("Cloth_Modern_Red_Roof_Vertical_Flap"));
        eq("Cloth_Modern_DarkGreen_Roof_Flat", rename.apply("Cloth_Modern_Red_Roof_Flat"));
    }

    static void swapsPaintingsAreNeverRepeatedInABuildingAndKeepTheirSize() throws Exception {
        VillageSwaps s = shippedSwaps();
        check(s.art().size() == 3, "three art sets");
        List<BuildingTemplate.Art> art = new java.util.ArrayList<>();
        int i = 0;
        for (String id : new String[] {"Bear", "Bison", "Moose", "Ram", "Stag"}) {
            art.add(new BuildingTemplate.Art(new Vector3i(i++, 2, 0), "Orbis_Trophy_" + id));
        }
        art.add(new BuildingTemplate.Art(new Vector3i(9, 2, 0), "Orbis_Trophy_Fox"));
        for (String id : new String[] {"Balloon", "Bear", "Dragon", "Feran", "Fish", "Fox", "Horse", "Lighthouse", "Owl", "Sheep"}) {
            art.add(new BuildingTemplate.Art(new Vector3i(i++, 3, 0), "Orbis_Tavern_Painting_" + id));
        }
        BuildingTemplate base = blocksTemplate();
        BuildingTemplate t = new BuildingTemplate(base.prefab(), base.minX(), base.maxX(), base.minY(), base.maxY(), base.minZ(), base.maxZ(), base.anchor(), base.street(),
                base.npcPoints(), base.quay(), base.pads(), base.top(), base.solid(), List.of(), List.copyOf(art), Set.of());
        java.util.Set<String> changed = new java.util.HashSet<>();
        for (long seed = 0; seed < 300; seed++) {
            Map<Vector3i, String> out = s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, seed), t);
            eq(art.size(), out.size());
            check(new java.util.HashSet<>(out.values()).size() == out.size(), "no painting or trophy twice in a building, seed " + seed);
            for (BuildingTemplate.Art a : art) {
                String to = out.get(a.at());
                boolean large = Set.of("Bear", "Bison", "Moose", "Ram", "Stag").contains(a.name().substring("Orbis_Trophy_".length()));
                if (a.name().startsWith("Orbis_Trophy_")) {
                    check(s.art().get(large ? 1 : 2).ids().contains(to), a.name() + " becomes " + to + ": same size");
                } else {
                    check(s.art().get(0).ids().contains(to), a.name() + " becomes " + to);
                }
                changed.add(to);
            }
        }
        check(changed.size() > 20, "the draws use many ids: " + changed.size());
        eq(s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, 7), t), s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, 7), t));
    }

    static void swapsPaintingSetsShareTheirHitbox() throws Exception {
        VillageSwaps s = shippedSwaps();
        for (VillageSwaps.ArtSet set : s.art()) {
            java.util.Set<String> boxes = new java.util.HashSet<>();
            for (String id : set.ids()) {
                BsonDocument d = BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Item/Items/Furniture/" + id + ".json")));
                boxes.add(d.getDocument("BlockType").getString("HitboxType").getValue());
            }
            eq(1, boxes.size());
        }
        eq("Painting_2x2", BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Item/Items/Furniture/Orbis_Trophy_Bear.json"))).getDocument("BlockType").getString("HitboxType").getValue());
    }

    // ---- trophies follow the local wildlife ----

    private static BuildingTemplate trophyRoom(int big, int small) {
        BuildingTemplate base = blocksTemplate();
        List<BuildingTemplate.Art> art = new java.util.ArrayList<>();
        String[] bigs = {"Stag", "Bear", "Moose", "Bison", "Wolf"};
        String[] smalls = {"Fox", "Boar", "Doe"};
        for (int i = 0; i < big; i++) {
            art.add(new BuildingTemplate.Art(new Vector3i(i, 2, 0), "Orbis_Trophy_" + bigs[i]));
        }
        for (int i = 0; i < small; i++) {
            art.add(new BuildingTemplate.Art(new Vector3i(i, 3, 0), "Orbis_Trophy_" + smalls[i]));
        }
        return new BuildingTemplate(base.prefab(), base.minX(), base.maxX(), base.minY(), base.maxY(), base.minZ(), base.maxZ(), base.anchor(), base.street(),
                base.npcPoints(), base.quay(), base.pads(), base.top(), base.solid(), List.of(), List.copyOf(art), Set.of());
    }

    /** Draws the trophies of a room over many seeds at a place and checks each one with the origin tags of the item files. */
    private static java.util.Set<String> trophiesAt(VillageSwaps s, VillageSwaps.Place place, int big, int small, java.util.function.Predicate<VillageSwaps.Origin> suits,
                                                  boolean noDuplicate) {
        java.util.Map<String, VillageSwaps.Trophy> items = new java.util.HashMap<>();
        for (VillageSwaps.Trophy t : shippedTrophies()) {
            items.put(t.id(), t);
        }
        BuildingTemplate room = trophyRoom(big, small);
        java.util.Set<String> used = new java.util.TreeSet<>();
        for (long seed = 0; seed < 400; seed++) {
            Map<Vector3i, String> out = s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, seed), room, place);
            eq(out, s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, seed), room, place));
            eq(big + small, out.size());
            java.util.Set<String> inBuilding = new java.util.HashSet<>();
            for (BuildingTemplate.Art a : room.art()) {
                String to = out.get(a.at());
                VillageSwaps.Trophy t = items.get(to);
                check(t != null, to + " is a trophy item");
                check(suits.test(t.origin()), to + " does not live at " + place + ": " + t.origin());
                eq(items.get(a.name()).hitbox(), t.hitbox());
                eq("Head", t.kind());
                inBuilding.add(to);
                used.add(to);
            }
            if (noDuplicate) {
                eq(big + small, inBuilding.size());
            }
        }
        return used;
    }

    static void trophiesKeepToTheEnvironmentOfTheVillage() throws Exception {
        VillageSwaps s = shippedSwaps();
        // glacial Zone3: only creatures of that environment (polar bear, bison, snow leopard, white wolf, mouflon), size kept, no twin in a building
        java.util.Set<String> glacial = trophiesAt(s, new VillageSwaps.Place("Env_Zone3_Glacial", "Zone3"), 3, 1, o -> o.environments().contains("Env_Zone3_Glacial"), true);
        eq(java.util.Set.of("Orbis_Trophy_Bear_Polar", "Orbis_Trophy_Bison", "Orbis_Trophy_Snow_Leopard", "Orbis_Trophy_Wolf_White", "Orbis_Trophy_Mouflon"), glacial);
        // plains of Zone1: never a polar bear
        java.util.Set<String> plains = trophiesAt(s, new VillageSwaps.Place("Env_Zone1_Plains", "Zone1"), 2, 2, o -> o.environments().contains("Env_Zone1_Plains"), true);
        eq(java.util.Set.of("Orbis_Trophy_Stag", "Orbis_Trophy_Wolf", "Orbis_Trophy_Doe", "Orbis_Trophy_Fox"), plains);
        check(!plains.contains("Orbis_Trophy_Bear_Polar"), "no polar bear on the plains");
        java.util.Set<String> savanna = trophiesAt(s, new VillageSwaps.Place("Env_Zone2_Savanna", "Zone2"), 2, 2, o -> o.environments().contains("Env_Zone2_Savanna"), true);
        eq(java.util.Set.of("Orbis_Trophy_Antelope", "Orbis_Trophy_Sabertooth", "Orbis_Trophy_Hyena", "Orbis_Trophy_Warthog"), savanna);
    }

    static void trophiesFallBackToTheZoneThenToThePrefab() throws Exception {
        VillageSwaps s = shippedSwaps();
        // an environment no trophy lists: the creatures of the zone
        java.util.Set<String> zone3 = trophiesAt(s, new VillageSwaps.Place("Env_Zone3_Somewhere", "Zone3"), 2, 2, o -> o.zones().contains("Zone3"), true);
        check(zone3.contains("Orbis_Trophy_Moose") && zone3.contains("Orbis_Trophy_Bear_Polar"), "every creature of Zone3 may be drawn: " + zone3);
        java.util.Set<String> zone1 = trophiesAt(s, new VillageSwaps.Place("", "Zone1"), 2, 2, o -> o.zones().contains("Zone1"), true);
        check(!zone1.contains("Orbis_Trophy_Bear_Polar") && !zone1.contains("Orbis_Trophy_Sabertooth"), "no creature of another zone: " + zone1);
        // a zone with no trophy: the starting-zone heads, no twin in a room
        BuildingTemplate room = trophyRoom(2, 1);
        for (long seed = 0; seed < 100; seed++) {
            Map<Vector3i, String> out = s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, seed), room, new VillageSwaps.Place("Env_Zone4_Wastes", "Zone4"));
            eq(3, out.size());
            eq(3, new java.util.HashSet<>(out.values()).size());
            for (String id : out.values()) {
                check(java.util.Set.of("Orbis_Trophy_Bear", "Orbis_Trophy_Goat", "Orbis_Trophy_Stag", "Orbis_Trophy_Wolf", "Orbis_Trophy_Boar", "Orbis_Trophy_Doe", "Orbis_Trophy_Fox").contains(id), id);
            }
        }
        // an unknown place draws from the whole set, as before
        eq(room.art().size(), s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, 5), room).size());
        // paintings are not trophies: they ignore the place
        BuildingTemplate base = blocksTemplate();
        BuildingTemplate pic = new BuildingTemplate(base.prefab(), base.minX(), base.maxX(), base.minY(), base.maxY(), base.minZ(), base.maxZ(), base.anchor(), base.street(),
                base.npcPoints(), base.quay(), base.pads(), base.top(), base.solid(), List.of(),
                List.of(new BuildingTemplate.Art(new Vector3i(0, 2, 0), "Orbis_Tavern_Painting_Bear")), Set.of());
        eq(1, s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, 5), pic, new VillageSwaps.Place("Env_Zone4_Wastes", "Zone4")).size());
    }

    static void trophiesCompleteWithTheStartingZoneWithoutTwins() throws Exception {
        VillageSwaps s = shippedSwaps();
        VillageSwaps.Place plateaus = new VillageSwaps.Place("Env_Zone2_Plateaus", "Zone2");
        // plateaus: one local trophy of 2 x 2 (ram) and one of 1 x 1 (hyena), the other cells come from the starting zone, local ones first, no twin
        java.util.Set<String> start = java.util.Set.of("Orbis_Trophy_Bear", "Orbis_Trophy_Goat", "Orbis_Trophy_Stag", "Orbis_Trophy_Wolf", "Orbis_Trophy_Boar",
                "Orbis_Trophy_Doe", "Orbis_Trophy_Fox");
        java.util.Set<String> drawn = trophiesAt(s, plateaus, 5, 3, o -> o.environments().contains("Env_Zone2_Plateaus") || o.zones().contains("Zone1"), true);
        check(drawn.containsAll(java.util.Set.of("Orbis_Trophy_Ram", "Orbis_Trophy_Hyena")), "the local trophies are drawn: " + drawn);
        check(start.containsAll(drawn.stream().filter(id -> !id.equals("Orbis_Trophy_Ram") && !id.equals("Orbis_Trophy_Hyena")).toList()), "the rest is from the starting zone: " + drawn);
        BuildingTemplate room = trophyRoom(3, 2);
        java.util.Set<java.util.List<String>> orders = new java.util.HashSet<>();
        for (long seed = 0; seed < 200; seed++) {
            Map<Vector3i, String> out = s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, seed), room, plateaus);
            eq(out, s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, seed), room, plateaus));
            java.util.List<String> ids = room.art().stream().map(a -> out.get(a.at())).toList();
            check(ids.contains("Orbis_Trophy_Ram") && ids.contains("Orbis_Trophy_Hyena"), "local first: " + ids);
            orders.add(ids);
        }
        check(orders.size() > 10, "the completion varies with the seed: " + orders.size());
        // enough local trophies: only local ones (plains: 2 x 2 stag and wolf, 1 x 1 doe and fox)
        java.util.Set<String> plains = trophiesAt(s, new VillageSwaps.Place("Env_Zone1_Plains", "Zone1"), 2, 2, o -> o.environments().contains("Env_Zone1_Plains"), true);
        eq(java.util.Set.of("Orbis_Trophy_Stag", "Orbis_Trophy_Wolf", "Orbis_Trophy_Doe", "Orbis_Trophy_Fox"), plains);
        // more cells than local + starting trophies: an id may repeat, every cell is still filled
        BuildingTemplate crowd = trophyRoom(5, 3);
        eq(8, s.artFor(new VillageSwaps.Choice(0, 0, 0, 0, 3), crowd, new VillageSwaps.Place("Env_Zone3_Tundra", "Zone3")).size());
    }

    static void trophiesAreReadFromTheItemsNotFromAList() throws Exception {
        // every trophy of the pack has its tags, whole fish are not heads
        List<VillageSwaps.Trophy> items = shippedTrophies();
        eq(33, items.size());
        for (VillageSwaps.Trophy t : items) {
            check(t.kind().equals("Head") || t.kind().equals("Fish"), "kind of " + t.id());
            check(!t.origin().environments().isEmpty() && !t.origin().zones().isEmpty(), "origin of " + t.id());
            check(t.kind().equals("Fish") == t.id().matches("Orbis_Trophy_(Bluegill|Catfish|Frostgill|Minnow|Pike|Piranha|Piranha_Black|Salmon|Trout|Clownfish|Pufferfish|Tang_.*)"),
                    "fish are the whole-fish trophies: " + t.id());
        }
        VillageSwaps s = shippedSwaps();
        for (VillageSwaps.ArtSet set : s.art()) {
            if (set.hitbox() != null) {
                check(set.ids().size() >= 4, set.name() + " is filled from the items: " + set.ids());
                check(set.ids().stream().noneMatch(id -> id.contains("Minnow") || id.contains("Salmon") || id.contains("Tang")), "no fish in " + set.name());
            }
        }
        // a trophy added to the pack is picked up without touching the catalog
        List<VillageSwaps.Trophy> more = new java.util.ArrayList<>(items);
        more.add(new VillageSwaps.Trophy("Orbis_Trophy_Walrus", "Painting_2x2", "Head", new VillageSwaps.Origin(Set.of("Env_Zone3_Shores"), Set.of("Zone3"))));
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps plus = c.swaps().withTrophies(more);
        check(plus.art().get(1).ids().contains("Orbis_Trophy_Walrus") && !s.art().get(1).ids().contains("Orbis_Trophy_Walrus"), "a new trophy joins its set");
        check(!plus.art().get(2).ids().contains("Orbis_Trophy_Walrus"), "in the set of its size only");
        // a catalog without any trophy item has no trophy set
        check(c.swaps().withTrophies(List.of()).art().stream().noneMatch(a -> a.hitbox() != null), "no item, no trophy set");
    }

    static void villagePlaceVotesForTheEnvironmentOfItsGround() {
        VillagePlan plan = new VillagePlan(true, List.of(), List.of(), 0, 100, 0, 100);
        TerrainProbe probe = new TerrainProbe() {
            public int height(int x, int z) {
                return 100;
            }

            public String zone(int x, int z) {
                return "Zone3_Tier2";
            }

            public String biome(int x, int z) {
                return "Tile.Plains_Frozen";
            }

            public String environment(int x, int z) {
                // a camp (an encounter environment) in the middle, glacial ground around it
                return x >= 25 && x <= 75 && z >= 25 && z <= 75 ? "Env_Zone3_Encounters" : "Env_Zone3_Glacial";
            }
        };
        eq(new VillageSwaps.Place("Env_Zone3_Glacial", "Zone3"), VillageBuilder.placeOf(plan, probe));
        eq(new VillageSwaps.Place("", "Zone3"), VillageBuilder.placeOf(plan, new TerrainProbe() {
            public int height(int x, int z) {
                return 100;
            }

            public String zone(int x, int z) {
                return "Zone3_Tier2";
            }

            public String biome(int x, int z) {
                return "";
            }
        }));
    }

    // ---- chests filled like the zone's chests ----

    static void containerLootKnowsChestsOnly() {
        for (String id : new String[] {"Furniture_Village_Chest_Small", "Furniture_Crude_Chest_Small", "Furniture_Ancient_Chest_Small_State_Definitions_CloseWindow",
                "*Furniture_Ancient_Chest_Small_State_Definitions_CloseWindow", "Furniture_Tavern_Chest_Large"}) {
            check(ContainerLoot.isChest(id), id + " is a chest");
        }
        for (String id : new String[] {"Furniture_Village_Crate", "Furniture_Tavern_Barrel", "Orbis_Tavern_Barrel_Lying", "Furniture_Village_Wardrobe",
                "Furniture_Tavern_Wardrobe", "Furniture_Crude_Shelf", "Furniture_Village_Counter", "Container_Bucket_State_Filled_Milk", "Furniture_Ancient_Coffin", "Rock_Stone", null}) {
            check(!ContainerLoot.isChest(id), id + " holds no inventory: it is decoration");
        }
    }

    static void containerLootIsTheLowestEncounterTierOfTheZone() {
        eq("Zone1_Encounters_Tier1", ContainerLoot.droplist("Zone1"));
        eq("Zone2_Encounters_Tier1", ContainerLoot.droplist("Zone2"));
        eq("Zone3_Encounters_Tier1", ContainerLoot.droplist("Zone3"));
        check(ContainerLoot.droplist("Zone4") == null && ContainerLoot.droplist("") == null && ContainerLoot.droplist(null) == null && ContainerLoot.droplist("Ocean") == null,
                "no list for Zone4 (rare thorium gear), for the ocean or for an unknown zone");
        for (String zone : new String[] {"Zone1", "Zone2", "Zone3", "Zone4", "Zone0", "Ocean", "", "Zone9"}) {
            String list = ContainerLoot.droplist(zone);
            check(list == null || ContainerLoot.allowed(list), "the list of " + zone + " is in the allowed set");
        }
        eq(3, ContainerLoot.LISTS.size());
        check(!ContainerLoot.allowed("Zone1_Encounters_Tier2") && !ContainerLoot.allowed("Zone4_Encounters_Tier1") && !ContainerLoot.allowed("Barrels"), "no other list is allowed");
    }

    private static BuildingTemplate shippedTemplate(String name) throws Exception {
        String prefab = "Village/" + name + "/" + name + "_001";
        PrefabAnchors.Result r = PrefabAnchors.parse(prefab, Files.readString(Path.of("worldgen/Server/Prefabs/" + prefab + ".prefab.json")));
        check(r.template() != null, name + " parses: " + r.error());
        return r.template();
    }

    static void shippedBuildingsListTheirChestsOnly() throws Exception {
        eq(1, shippedTemplate("House_Small").chests().size());
        eq(1, shippedTemplate("House_Medium").chests().size());
        eq(1, shippedTemplate("Bakery").chests().size());
        eq(9, shippedTemplate("Inn").chests().size());
        eq(0, shippedTemplate("Station").chests().size());
        for (String name : new String[] {"House_Small", "House_Medium", "Bakery", "Inn"}) {
            for (BuildingTemplate.Art c : shippedTemplate(name).chests()) {
                check(ContainerLoot.isChest(c.name()), c.name() + " in " + name);
            }
            // the decoration containers (crates, barrels, wardrobes) are never listed
            check(shippedTemplate(name).chests().stream().noneMatch(c -> c.name().contains("Crate") || c.name().contains("Barrel") || c.name().contains("Wardrobe")), name);
        }
    }

    // ---- mirrored variants (scripts/mirror_prefab.py) ----

    private static final String[] MIRRORED_TYPES = {"Bakery", "Inn", "House_Small", "House_Medium", "Tavern", "Station", "Farm"};
    /** The mirrored buildings, the trapper cabin included (its two prefabs are in the cabin list of the catalog, not in a type). */
    private static final String[] MIRRORED = {"Bakery", "Inn", "House_Small", "House_Medium", "Tavern", "Station", "Cabin", "Farm"};

    private static BuildingTemplate shippedTemplate(String name, String number) throws Exception {
        String prefab = "Village/" + name + "/" + name + "_" + number;
        PrefabAnchors.Result r = PrefabAnchors.parse(prefab, Files.readString(Path.of("worldgen/Server/Prefabs/" + prefab + ".prefab.json")));
        check(r.template() != null, prefab + " parses: " + r.error());
        return r.template();
    }

    private static Set<String> doorStatesMerged(Set<String> ids) {
        return ids.stream().map(id -> id.replaceAll("_State_Definitions_(Close|Open)Door(In|Out)$", "_State_Definitions_$1Door"))
                .collect(Collectors.toSet());
    }

    static void mirroredVariantsMirrorTheirSource() throws Exception {
        for (String name : MIRRORED) {
            BuildingTemplate a = shippedTemplate(name, "001");
            BuildingTemplate b = shippedTemplate(name, "002");
            eq(a.street(), b.street());
            // the street to the north or south keeps the facade in place with a mirror across X, the others across Z
            boolean acrossX = a.street() == BuildingTemplate.Side.NORTH || a.street() == BuildingTemplate.Side.SOUTH;
            int sx = acrossX ? -1 : 1, sz = acrossX ? 1 : -1;
            eq(new Vector3i(sx * a.anchor().x, a.anchor().y, sz * a.anchor().z), b.anchor());
            eq(acrossX ? -a.maxX() : a.minX(), b.minX());
            eq(acrossX ? -a.minX() : a.maxX(), b.maxX());
            eq(acrossX ? a.minZ() : -a.maxZ(), b.minZ());
            eq(acrossX ? a.maxZ() : -a.minZ(), b.maxZ());
            eq(a.minY(), b.minY());
            eq(a.maxY(), b.maxY());
            // a mirrored door swaps its In and Out states, every other id is kept
            eq(doorStatesMerged(a.blocks()), doorStatesMerged(b.blocks()));
            eq(a.npcPoints().size(), b.npcPoints().size());
            for (Vector3i p : a.npcPoints()) {
                check(b.npcPoints().contains(new Vector3i(sx * p.x, p.y, sz * p.z)), name + " NPC point mirrored: " + p);
            }
            eq(a.chests().size(), b.chests().size());
            eq(a.art().size(), b.art().size());
            eq(a.decor().size(), b.decor().size());
            eq(a.pads(), b.pads());
            if (a.quay() == null) {
                check(b.quay() == null, name + " has no quay");
            } else {
                eq(new Vector3i(sx * a.quay().x, a.quay().y, sz * a.quay().z), b.quay());
            }
        }
    }

    static void mirroredVariantsAreInTheCatalog() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        }, n -> true);
        for (String name : MIRRORED_TYPES) {
            String source = "Village/" + name + "/" + name + "_001.prefab.json";
            String mirrored = "Village/" + name + "/" + name + "_002.prefab.json";
            VillageCatalog.BuildingType type = c.types().stream().filter(t -> t.variants().stream().anyMatch(v -> v.prefab().equals(source))).findFirst().orElse(null);
            check(type != null, source + " is in the catalog");
            check(type.variants().stream().anyMatch(v -> v.prefab().equals(mirrored) && v.zones().isEmpty()), mirrored + " is a general variant of " + type.id());
            check(l.templates().containsKey(mirrored), mirrored + " is kept: " + l.warnings());
        }
        check(l.warnings().stream().noneMatch(w -> w.contains("Village/") && w.contains("_002") && w.contains("dropped")), "no mirrored variant dropped: " + l.warnings());
        // the wagon of the mirrored medium house has its own cargo cells
        check(c.swaps().cargo().stream().anyMatch(g -> g.prefab().equals("Village/House_Medium/House_Medium_002.prefab.json")), "cargo of House_Medium_002");
    }

    /** The shipped farm: its type in the catalog with the shipped values, both variants resolved, no warning. */
    static void farmIsInTheCatalog() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageCatalog.BuildingType farm = c.types().stream().filter(t -> t.id().equals("farm")).findFirst().orElseThrow();
        eq(VillageCatalog.Category.PUBLIC, farm.category());
        eq("", farm.group());
        eq(0, farm.preferAtHouses());
        check(!farm.center(), "the farm is not a central piece");
        check(!farm.food(), "the farm is not a food shop");
        eq(1, farm.hamlet().min());
        eq(1, farm.hamlet().max());
        eq(0.3, farm.hamlet().chance());
        eq(1, farm.village().min());
        eq(1, farm.village().max());
        eq(0.667, farm.village().chance());
        eq(List.of("Wood_Hardwood_Fence", "Wood_Hardwood_Fence_Gate", "Coop_Chicken"), farm.keepDecor());
        eq(List.of("Village/Farm/Farm_001.prefab.json", "Village/Farm/Farm_002.prefab.json"), farm.variants().stream().map(VillageCatalog.Variant::prefab).toList());
        check(farm.variants().stream().allMatch(v -> v.zones().isEmpty()), "the farm variants are general");
        int index = c.types().indexOf(farm);
        eq("bakery", c.types().get(index - 1).id());
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        }, n -> true);
        VillageCatalog.BuildingType kept = l.catalog().types().stream().filter(t -> t.id().equals("farm")).findFirst().orElseThrow();
        eq(2, kept.variants().size());
        for (VillageCatalog.Variant v : kept.variants()) {
            check(l.templates().containsKey(v.prefab()), v.prefab() + " resolves: " + l.warnings());
            check(l.layout(v.prefab()).markers().size() >= 6, v.prefab() + " has a farmer round");
        }
        check(l.warnings().stream().noneMatch(w -> w.contains("Farm")), "no farm warning: " + l.warnings());
    }

    /**
     * The mirrored farm keeps every animal in its pen: for each entity of Farm_002, the cell under its position is the mirror of the cell under the
     * matching entity of Farm_001, on the same ground block, and the position is the continuous mirror (cell centres land on cell centres).
     */
    static void mirroredFarmKeepsAnimalsInTheirPen() throws Exception {
        org.bson.BsonDocument a = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Prefabs/Village/Farm/Farm_001.prefab.json")));
        org.bson.BsonDocument b = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Prefabs/Village/Farm/Farm_002.prefab.json")));
        Map<String, String> ground1 = groundOf(a), ground2 = groundOf(b);
        org.bson.BsonArray ea = a.getArray("entities"), eb = b.getArray("entities");
        check(ea.size() >= 11, "the farm keeps its animals: " + ea.size());
        eq(ea.size(), eb.size());
        int ax = a.getNumber("anchorX").intValue();
        for (int i = 0; i < ea.size(); i++) {
            org.bson.BsonDocument p1 = ea.get(i).asDocument().getDocument("Components").getDocument("Transform").getDocument("Position");
            org.bson.BsonDocument p2 = eb.get(i).asDocument().getDocument("Components").getDocument("Transform").getDocument("Position");
            int x1 = (int) Math.floor(p1.getDouble("X").getValue()), y1 = (int) Math.floor(p1.getDouble("Y").getValue()), z1 = (int) Math.floor(p1.getDouble("Z").getValue());
            int x2 = (int) Math.floor(p2.getDouble("X").getValue()), y2 = (int) Math.floor(p2.getDouble("Y").getValue()), z2 = (int) Math.floor(p2.getDouble("Z").getValue());
            eq(2 * ax - x1, x2);
            eq(y1, y2);
            eq(z1, z2);
            check(Math.abs(p1.getDouble("X").getValue() + p2.getDouble("X").getValue() - (2 * ax + 1)) < 1e-9, "continuous mirror of entity " + i);
            eq(p1.getDouble("Z").getValue(), p2.getDouble("Z").getValue());
            String g1 = ground1.get(x1 + "," + (y1 - 1) + "," + z1);
            eq(g1, ground2.get(x2 + "," + (y2 - 1) + "," + z2));
            org.bson.BsonDocument r1 = ea.get(i).asDocument().getDocument("Components").getDocument("Transform").getDocument("Rotation");
            org.bson.BsonDocument r2 = eb.get(i).asDocument().getDocument("Components").getDocument("Transform").getDocument("Rotation");
            check(Math.abs(r1.getDouble("Yaw").getValue() + r2.getDouble("Yaw").getValue()) < 1e-9, "yaw of entity " + i + " is flipped");
        }
    }

    /**
     * Every farm animal of both variants, in the four turns of the building, spawns on a free cell of its pen: the spawn cell and the cell
     * above hold no blocking block of the turned prefab (air, Empty and non-solid plants only), the cell below is solid ground of the
     * prefab, and the spawn cell is the turned image of the cell of its captured position. Neither variant holds a fluid.
     */
    static void farmAnimalsSpawnOnFreeCells() throws Exception {
        for (String name : new String[] {"Farm_001", "Farm_002"}) {
            BsonDocument doc = BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Prefabs/Village/Farm/" + name + ".prefab.json")));
            int ax = doc.getNumber("anchorX").intValue(), ay = doc.getNumber("anchorY").intValue(), az = doc.getNumber("anchorZ").intValue();
            // the ground of the pens is level: no water source or other fluid left from the capture
            for (org.bson.BsonValue v : doc.getArray("fluids")) {
                BsonDocument f = v.asDocument();
                check("Empty".equals(f.getString("name").getValue()), name + " fluid " + f.getString("name").getValue() + " at " + f.getNumber("x").intValue() + ","
                        + f.getNumber("y").intValue() + "," + f.getNumber("z").intValue());
            }
            ResidentLayout layout = ResidentLayout.parse(doc, Map.of());
            List<Vector3i> captured = new java.util.ArrayList<>();
            for (org.bson.BsonValue v : doc.getArray("entities")) {
                BsonDocument pos = v.asDocument().getDocument("Components").getDocument("Transform").getDocument("Position");
                captured.add(new Vector3i((int) Math.floor(pos.getNumber("X").doubleValue()) - ax, (int) Math.floor(pos.getNumber("Y").doubleValue()) - ay,
                        (int) Math.floor(pos.getNumber("Z").doubleValue()) - az));
            }
            eq(captured.size(), layout.animals().size());
            for (Rotation r : Rotation.values()) {
                Map<Vector3i, String> blocks = new java.util.HashMap<>();
                for (org.bson.BsonValue v : doc.getArray("blocks")) {
                    BsonDocument b = v.asDocument();
                    Vector3i cell = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
                    blocks.put(r.rotateYaw(cell, new Vector3i()), b.getString("name").getValue());
                }
                GeneratedVillages.Entry e = new GeneratedVillages.Entry("w", 3, 9, 77L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {0, 0}));
                e.buildings.add(new GeneratedVillages.Built("farm", "Village/Farm/" + name, 0, 0, 0, r, List.of()));
                e.state = GeneratedVillages.State.BUILT;
                List<com.keepkoolz.orbishorizon.api.ResidentSpec> animals = SettlementResidents.specs(e, p -> layout).stream()
                        .filter(s -> s.kind() == com.keepkoolz.orbishorizon.api.ResidentSpec.Kind.ANIMAL).toList();
                eq(captured.size(), animals.size());
                for (int k = 0; k < animals.size(); k++) {
                    com.keepkoolz.orbishorizon.api.ResidentSpec.Point p = animals.get(k).points().get(0);
                    Vector3i at = new Vector3i(p.x(), p.y(), p.z());
                    String where = name + " " + r + " " + animals.get(k).role() + " " + k + " at " + at;
                    eq(r.rotateYaw(captured.get(k), new Vector3i()), at);
                    check(!blocksAnimal(blocks.get(at)), where + " stands in " + blocks.get(at));
                    check(!blocksAnimal(blocks.get(new Vector3i(at.x, at.y + 1, at.z))), where + " has its head in " + blocks.get(new Vector3i(at.x, at.y + 1, at.z)));
                    check(solidGround(blocks.get(new Vector3i(at.x, at.y - 1, at.z))), where + " stands on " + blocks.get(new Vector3i(at.x, at.y - 1, at.z)));
                }
            }
        }
    }

    /** A block an animal cannot stand in: anything but air, Empty, a village marker and a plant that is not a block or a hay bundle. */
    private static boolean blocksAnimal(String name) {
        if (name == null || name.equals("Empty") || name.startsWith("Orbis_Village_")) {
            return false;
        }
        return !name.startsWith("Plant_") || name.contains("_Block") || name.contains("Hay");
    }

    /** A block an animal stands on: a block of the prefab that is neither Empty, a village marker nor a plant. */
    private static boolean solidGround(String name) {
        return name != null && !name.equals("Empty") && !name.startsWith("Orbis_Village_") && !name.startsWith("Plant_");
    }

    private static Map<String, String> groundOf(org.bson.BsonDocument doc) {
        Map<String, String> m = new java.util.HashMap<>();
        for (org.bson.BsonValue v : doc.getArray("blocks")) {
            org.bson.BsonDocument d = v.asDocument();
            String key = d.getNumber("x").intValue() + "," + d.getNumber("y").intValue() + "," + d.getNumber("z").intValue();
            if (d.getString("name").getValue().equals("Empty")) {
                m.remove(key);
            } else {
                m.put(key, d.getString("name").getValue());
            }
        }
        return m;
    }

    static void mirroredVariantIsNotATwinOfItsSource() throws Exception {
        VillageSwaps swaps = shippedSwaps();
        String source = "Village/House_Small/House_Small_001.prefab.json", mirrored = "Village/House_Small/House_Small_002.prefab.json";
        BuildingTemplate a = shippedTemplate("House_Small", "001"), b = shippedTemplate("House_Small", "002");
        Map<String, BuildingTemplate> templates = Map.of(source, a, mirrored, b);
        int sameLook = 0;
        for (long s = 0; s < 200; s++) {
            VillagePlan p = new VillagePlan(true, List.of(
                    new VillagePlan.Placed("house_small", source, 0, 0, Rotation.None, 0, 0, 0, 10, 0, 10),
                    new VillagePlan.Placed("house_small", mirrored, 12, 0, Rotation.None, 12, 0, 12, 22, 0, 10)), List.of(), -10, 40, -10, 20);
            List<VillageVariety.Draw> draws = VillageVariety.draws(p, s, swaps, templates, "Plains_Birch");
            // the mirrored house keeps its first draw, even when it looks like the house next to it
            eq(VillageVariety.draw(s, 1, 0, b, swaps), draws.get(1));
            if (VillageVariety.twinKey(draws.get(0), a, swaps, "Plains_Birch").equals(VillageVariety.twinKey(draws.get(1), b, swaps, "Plains_Birch"))) {
                sameLook++;
            }
        }
        check(sameLook > 0, "some seeds give both houses the same look");
    }

    static void villageChestsGetTheListOfTheirZone() throws Exception {
        VillageSwaps swaps = shippedSwaps();
        for (String name : new String[] {"House_Small", "Inn"}) {
            BuildingTemplate t = shippedTemplate(name);
            VillageVariety.Draw d = VillageVariety.draw(5, 1, 0, t, swaps);
            for (String zone : new String[] {"Zone1", "Zone2", "Zone3"}) {
                BuildingVariation v = VillageVariety.variation(d, t, swaps, ANY_BLOCK, "Plains_Birch", new VillageSwaps.Place("Env_" + zone + "_Plains", zone), ContainerLoot.ANY);
                eq(t.chests().size(), v.droplists().size());
                for (BuildingTemplate.Art c : t.chests()) {
                    eq(zone + "_Encounters_Tier1", v.droplists().get(c.at()));
                }
                eq(v.droplists(), VillageVariety.variation(d, t, swaps, ANY_BLOCK, "Plains_Birch", new VillageSwaps.Place("Env_" + zone + "_Plains", zone), ContainerLoot.ANY).droplists());
            }
            // an unknown or a rich zone leaves the chests as the prefab has them, and so does a game without the list
            for (VillageSwaps.Place place : new VillageSwaps.Place[] {VillageSwaps.Place.NONE, new VillageSwaps.Place("Env_Zone4_Wastes", "Zone4")}) {
                check(VillageVariety.variation(d, t, swaps, ANY_BLOCK, "Plains_Birch", place, ContainerLoot.ANY).droplists().isEmpty(), "no list at " + place);
            }
            check(VillageVariety.variation(d, t, swaps, ANY_BLOCK, "Plains_Birch", new VillageSwaps.Place("Env_Zone1_Plains", "Zone1"), id -> false).droplists().isEmpty(),
                    "no list the game does not have");
        }
        // a station is never varied: no chest list either
        BuildingTemplate station = shippedTemplate("Station");
        check(VillageVariety.variation(VillageVariety.Draw.NONE, station, swaps, ANY_BLOCK, "", new VillageSwaps.Place("Env_Zone1_Plains", "Zone1"), ContainerLoot.ANY).droplists().isEmpty(),
                "the station has no chest");
    }

    /** The lists of the game's drops, when the assets are on this machine: null otherwise. */
    private static java.util.Map<String, BsonDocument> gameDrops() {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(System.getProperty("user.home") + "/repositories/hytale/server-ref/Assets.zip")) {
            java.util.Map<String, BsonDocument> out = new java.util.TreeMap<>();
            for (java.util.Enumeration<? extends java.util.zip.ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                java.util.zip.ZipEntry z = e.nextElement();
                if (z.getName().startsWith("Server/Drops/Prefabs/") && z.getName().endsWith(".json")) {
                    String text = new String(zip.getInputStream(z).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    String id = z.getName().substring(z.getName().lastIndexOf('/') + 1, z.getName().length() - 5);
                    out.put(id, BsonDocument.parse(text));
                }
            }
            return out;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    /** The quality of each item of the game, by id. */
    private static java.util.Map<String, String> gameQualities() throws java.io.IOException {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(System.getProperty("user.home") + "/repositories/hytale/server-ref/Assets.zip")) {
            for (java.util.Enumeration<? extends java.util.zip.ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                java.util.zip.ZipEntry z = e.nextElement();
                if (z.getName().startsWith("Server/Item/Items/") && z.getName().endsWith(".json")) {
                    try {
                        BsonDocument d = BsonDocument.parse(new String(zip.getInputStream(z).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                        out.put(z.getName().substring(z.getName().lastIndexOf('/') + 1, z.getName().length() - 5), d.containsKey("Quality") ? d.getString("Quality").getValue() : "Default");
                    } catch (RuntimeException ex) {
                        // a file that is not plain JSON is not an item of a list
                    }
                }
            }
        }
        return out;
    }

    /** Every item of a drop container with the most stacks one roll gives, the largest quantity and whether an armour piece sits in a group that rolls more than once. */
    private record Loot(java.util.List<String> items, int maxStacks, int maxQuantity, boolean armourInRepeatedGroup) {
    }

    private static Loot lootOf(org.bson.BsonDocument container) {
        java.util.List<String> items = new java.util.ArrayList<>();
        int[] stats = {0, 0};
        boolean[] armour = {false};
        int stacks = walkLoot(container, items, stats, armour);
        return new Loot(items, stacks, stats[0], armour[0]);
    }

    /** The most stacks one roll of the container gives. */
    private static int walkLoot(BsonDocument c, java.util.List<String> items, int[] stats, boolean[] armour) {
        String type = c.getString("Type").getValue();
        switch (type) {
            case "Single" -> {
                BsonDocument item = c.getDocument("Item");
                items.add(item.getString("ItemId").getValue());
                stats[0] = Math.max(stats[0], item.containsKey("QuantityMax") ? item.getNumber("QuantityMax").intValue() : 1);
                return 1;
            }
            case "Empty" -> {
                return 0;
            }
            case "Multiple" -> {
                int sum = 0;
                for (org.bson.BsonValue v : c.getArray("Containers")) {
                    sum += walkLoot(v.asDocument(), items, stats, armour);
                }
                return sum;
            }
            case "Choice" -> {
                int most = 0;
                java.util.List<String> own = new java.util.ArrayList<>();
                for (org.bson.BsonValue v : c.getArray("Containers")) {
                    most = Math.max(most, walkLoot(v.asDocument(), own, stats, armour));
                }
                items.addAll(own);
                int rolls = c.containsKey("RollsMax") ? c.getNumber("RollsMax").intValue() : 1;
                if (rolls > 1 && own.stream().anyMatch(i -> i.startsWith("Armor_"))) {
                    armour[0] = true;
                }
                return most * rolls;
            }
            default -> throw new IllegalArgumentException("drop container " + type);
        }
    }

    static void chestListsStayModest() throws Exception {
        java.util.Map<String, BsonDocument> drops = gameDrops();
        if (drops == null) {
            System.out.println("chestListsStayModest: Assets.zip not on this machine, skipped");
            return;
        }
        java.util.Map<String, String> quality = gameQualities();
        for (String id : ContainerLoot.LISTS.values()) {
            BsonDocument list = drops.get(id);
            check(list != null, id + " exists in the game");
            Loot loot = lootOf(list.getDocument("Container"));
            check(loot.items().size() > 10, id + " has items");
            // one roll: a few stacks, far from the 20 slots of a chest ("never fill all slots")
            check(loot.maxStacks() <= 8, id + " gives at most " + loot.maxStacks() + " stacks in one roll");
            check(loot.maxQuantity() <= 10, id + " gives at most " + loot.maxQuantity() + " of one item");
            check(!loot.armourInRepeatedGroup(), id + " never gives two pieces of armour in one roll");
            for (String item : loot.items()) {
                String q = quality.getOrDefault(item, "?");
                check(!q.equals("Rare") && !q.equals("Epic") && !q.equals("Legendary") && !q.equals("?"), id + ": " + item + " is " + q);
            }
        }
        // the lists a village must not use do hold rare gear or are richer, which is why they are left out
        check(lootOf(drops.get("Zone4_Encounters_Tier1").getDocument("Container")).items().stream().anyMatch(i -> quality.getOrDefault(i, "").equals("Rare")), "Zone4 Tier1 holds rare items");
        check(lootOf(drops.get("Zone1_Encounters_Tier2").getDocument("Container")).items().stream().anyMatch(i -> i.startsWith("Armor_Copper_")), "Zone1 Tier2 holds armour");
        System.out.println("chest lists (items, most stacks of one roll): " + ContainerLoot.LISTS.values().stream().sorted().map(id -> {
            Loot l = lootOf(drops.get(id).getDocument("Container"));
            return id + " " + l.items().size() + " items, " + l.maxStacks() + " stacks";
        }).toList());
    }

    /** The block ids of the game's assets and the mod's, when the assets are on this machine. */
    private static java.util.Set<String> assetIds(String... pathParts) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(System.getProperty("user.home") + "/repositories/hytale/server-ref/Assets.zip")) {
            java.util.Set<String> ids = new java.util.HashSet<>();
            zip.stream().forEach(e -> {
                String n = e.getName();
                if (n.startsWith("Server/Item/Items/") && n.endsWith(".json")) {
                    ids.add(n.substring(n.lastIndexOf('/') + 1, n.length() - 5));
                }
                for (String p : pathParts) {
                    if (n.startsWith(p)) {
                        ids.add(n);
                    }
                }
            });
            try (var walk = Files.walk(Path.of("worldgen/Server/Item/Items"))) {
                walk.filter(p -> p.toString().endsWith(".json")).forEach(p -> ids.add(p.getFileName().toString().replace(".json", "")));
            }
            return ids;
        } catch (java.io.IOException e) {
            return null;
        }
    }

    static void swapsEveryCatalogTargetExists() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps s = c.swaps();
        check(!s.isEmpty() && s.roofs() != null && s.beams() != null && s.textiles().size() > 3 && s.awnings().size() > 2, "the shipped swaps are filled");
        check(s.roofs().to().get(0).equals(s.roofs().from()) && s.beams().to().get(0).equals(s.beams().from()), "the first option is the prefab's own");
        java.util.Set<String> ids = assetIds("Server/Prefabs/Trees/");
        if (ids == null) {
            System.out.println("swap targets not checked against Assets.zip (not on this machine)");
            for (String id : s.targets()) {
                check(id.startsWith("Wood_") || id.startsWith("Rock_") || id.startsWith("Cloth_") || id.startsWith("Orbis_"), "id shape " + id);
            }
            return;
        }
        List<String> missing = new java.util.ArrayList<>();
        VillageSwaps kept = s.checked(ids::contains, missing);
        eq(List.of(), missing);
        eq(s.roofs().to(), kept.roofs().to());
        eq(s.textiles(), kept.textiles());
        // every roof family has all five shapes, and every target of the swap with a state exists with the states of the prefabs
        for (String stem : s.roofs().to()) {
            for (String shape : VillageSwaps.ROOF_SHAPES) {
                check(ids.contains(stem + shape), stem + shape + " exists");
            }
        }
        for (VillageCatalog.BuildingType t : c.types()) {
            for (VillageCatalog.Variant v : t.variants()) {
                check(!v.prefab().isEmpty(), "variant");
            }
        }
        for (VillageTrees.Group g : c.trees().groups()) {
            for (String p : g.prefabs()) {
                check(ids.contains("Server/Prefabs/" + p), "tree prefab " + p + " exists");
            }
        }
    }

    static void swapsDropMissingOptionsOnce() throws Exception {
        VillageSwaps s = shippedSwaps();
        List<String> missing = new java.util.ArrayList<>();
        VillageSwaps kept = s.checked(n -> !n.equals("Wood_Redwood_Roof") && !n.equals("Cloth_Roof_Green_Flap") && !n.equals("Orbis_Trophy_Wolf"), missing);
        check(!kept.roofs().to().contains("Wood_Redwood_Roof"), "roof family without its stem is dropped");
        check(kept.textiles().stream().noneMatch(a -> a.curtain().equals("Green")) && kept.textiles().size() == s.textiles().size() - 1, "accord without its curtain is dropped");
        check(!kept.art().get(1).ids().contains("Orbis_Trophy_Wolf"), "missing trophy is dropped");
        eq(3, missing.size());
        VillageAssets.Loaded l = VillageAssets.resolve(VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json"))), p -> null, n -> !n.startsWith("Cloth_"));
        check(l.catalog().swaps().textiles().isEmpty() && l.catalog().swaps().awnings().isEmpty(), "cloths missing: textiles and awnings dropped");
        eq(1L, l.warnings().stream().filter(w -> w.startsWith("Village swaps")).count());
        eq(1L, l.warnings().stream().filter(w -> w.startsWith("Village trees")).count());
        check(l.trees().isEmpty(), "no tree prefab could be read");
    }

    static void swapsCatalogToleratesBadFields() throws Exception {
        String base = Files.readString(Path.of("worldgen/Server/Villages/catalog.json"));
        BsonDocument d = BsonDocument.parse(base);
        d.put("swaps", new org.bson.BsonString("no"));
        d.put("trees", new org.bson.BsonInt32(3));
        VillageCatalog c = VillageCatalog.parse(d.toJson());
        check(c.swaps().isEmpty() && c.trees().groups().isEmpty(), "bad swaps and trees give none");
        d.remove("swaps");
        d.remove("trees");
        VillageCatalog none = VillageCatalog.parse(d.toJson());
        check(none.swaps().isEmpty() && none.trees().groups().isEmpty(), "absent swaps and trees give none");
        check(!none.types().isEmpty(), "the rest of the catalog stays");
    }

    // twins

    static void twinsNeverStandCloseWithTheSameLook() throws Exception {
        VillageCatalog shipped = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageSwaps swaps = shipped.swaps();
        List<String> biomes = shipped.biomes().stream().sorted().toList();
        Map<String, BuildingTemplate> templates = templateSet(true);
        int plans = 0, pairs = 0, varied = 0;
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 130; s++) {
                VillagePlan p = plan(s, layout, true);
                if (p == null) {
                    continue;
                }
                plans++;
                String biome = biomes.get((int) (s % biomes.size()));
                List<VillageVariety.Draw> draws = VillageVariety.draws(p, s * 31 + 7, swaps, templates, biome);
                eq(p.buildings().size(), draws.size());
                eq(draws, VillageVariety.draws(p, s * 31 + 7, swaps, templates, biome));
                for (int i = 0; i < p.buildings().size(); i++) {
                    VillagePlan.Placed a = p.buildings().get(i);
                    if (a.type().equals("station")) {
                        check(draws.get(i) == VillageVariety.Draw.NONE, "a station is never varied");
                    }
                    for (int j = i + 1; j < p.buildings().size(); j++) {
                        VillagePlan.Placed b = p.buildings().get(j);
                        double dx = (a.minX() + a.maxX()) / 2.0 - (b.minX() + b.maxX()) / 2.0, dz = (a.minZ() + a.maxZ()) / 2.0 - (b.minZ() + b.maxZ()) / 2.0;
                        if (a.prefab().equals(b.prefab()) && !a.type().equals("station") && Math.sqrt(dx * dx + dz * dz) <= VillageVariety.TWIN_RANGE
                                && !VillageVariety.visible(draws.get(i), templates.get(a.prefab()), swaps, biome).isEmpty()) {
                            pairs++;
                            // seen from the street: the blocks a roof, a beam and an awning of the template become, and the decor that goes
                            String sa = streetLook(draws.get(i), templates.get(a.prefab()), swaps, biome);
                            String sb = streetLook(draws.get(j), templates.get(b.prefab()), swaps, biome);
                            check(!sa.equals(sb), "twins side by side from the street, seed " + s + " " + layout + " " + a.prefab());
                        }
                    }
                    if (!VillageVariety.visible(draws.get(i), templates.get(a.prefab()), swaps, biome).isEmpty()) {
                        varied++;
                    }
                }
            }
        }
        System.out.println("twins: " + plans + " plans, " + pairs + " close same-prefab pairs all different from the street, " + varied + " varied buildings");
        check(plans >= 100 && pairs > 50 && varied > 250, "enough plans and pairs were checked: " + plans + " " + pairs);
    }

    /** What the renaming and the dropped decor of a draw give on sample roof, beam and awning blocks, without curtains or paintings. */
    private static String streetLook(VillageVariety.Draw d, BuildingTemplate t, VillageSwaps swaps, String biome) {
        com.keepkoolz.orbishorizon.api.BuildingVariation v = VillageVariety.variation(d, t, swaps, ANY_BLOCK, biome);
        StringBuilder b = new StringBuilder();
        for (String n : new String[] {"Wood_Hardwood_Roof_Steep", "Wood_Ash_Trunk", "Cloth_Modern_Red_Roof_Flat"}) {
            b.append(v.swapped(n)).append(';');
        }
        b.append(v.dropped().stream().map(Vector3i::toString).sorted().toList());
        return b.toString();
    }

    static void varietyNeedsNoDrawForAStationOrAnUnknownPrefab() throws Exception {
        VillagePlan p = plan(3, "streets", true);
        VillageSwaps swaps = shippedSwaps();
        List<VillageVariety.Draw> draws = VillageVariety.draws(p, 5, swaps, Map.of());
        check(draws.stream().allMatch(d -> d == VillageVariety.Draw.NONE), "no template, no draw");
        check(VillageVariety.variation(VillageVariety.Draw.NONE, null, swaps, ANY_BLOCK).isNone(), "no draw, no variation");
    }

    static void varietyBuildsTheVariationOfADraw() throws Exception {
        BuildingTemplate t = decorHouse(b -> block(b, "Wood_Ash_Trunk", 0, 1, 0));
        VillageSwaps swaps = shippedSwaps();
        boolean dropped = false, swapped = false;
        for (int s = 0; s < 40; s++) {
            VillageVariety.Draw d = VillageVariety.draw(s, 0, 0, t, swaps);
            com.keepkoolz.orbishorizon.api.BuildingVariation v = VillageVariety.variation(d, t, swaps, ANY_BLOCK, "Plains_Birch");
            dropped |= !v.dropped().isEmpty();
            swapped |= v.rename() != null && !v.swapped("Wood_Hardwood_Roof").equals("Wood_Hardwood_Roof");
        }
        check(dropped && swapped, "a variation drops decor and swaps the roof");
    }

    // trees

    private static Map<String, VillageTrees.Template> treeTemplates(VillageTrees.Catalog c, int radius) {
        Map<String, VillageTrees.Template> m = new java.util.HashMap<>();
        for (String p : VillageTrees.prefabsOf(c)) {
            m.put(p, new VillageTrees.Template(p, radius, -3, 12));
        }
        return m;
    }

    private static String assetText(String entry) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(System.getProperty("user.home") + "/repositories/hytale/server-ref/Assets.zip")) {
            var e = zip.getEntry(entry);
            return e == null ? null : new String(zip.getInputStream(e).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            return null;
        }
    }

    static void treesStayClearOfRoadsFootprintsAnchorsAndTheStation() throws Exception {
        List<String> prefabs = List.of("Trees/Fir/Stage_1/Fir_Stage1_006.prefab.json", "Trees/Fir/Stage_1/Fir_Stage1_009.prefab.json",
                "Trees/Fir/Stage_1/Fir_Stage1_010.prefab.json", "Trees/Dry/Stage_1/Dry_Stage1_002.prefab.json");
        Map<String, VillageTrees.Template> templates = new java.util.HashMap<>();
        Map<String, BsonDocument> docs = new java.util.HashMap<>();
        for (String p : prefabs) {
            String json = assetText("Server/Prefabs/" + p);
            if (json == null) {
                System.out.println("tree clearance not checked against the real prefabs (Assets.zip not on this machine)");
                return;
            }
            templates.put(p, VillageTrees.read(p, json));
            docs.put(p, BsonDocument.parse(json));
        }
        check(templates.get(prefabs.get(3)).radius() >= 7, "Dry_Stage1_002 is a wide tree: " + templates.get(prefabs.get(3)).radius());
        VillageTrees.Catalog catalog = new VillageTrees.Catalog(30, 12, List.of(new VillageTrees.Group(Set.of("Test"), prefabs)));
        int plans = 0, trees = 0;
        java.util.Set<String> used = new java.util.HashSet<>();
        for (String layout : LAYOUTS) {
            for (long s = 0; s < 100; s++) {
                VillagePlan p = plan(s, layout, true);
                if (p == null) {
                    continue;
                }
                plans++;
                List<VillageTrees.Tree> out = VillageTrees.plan(p, null, p.roads(), s, "Test", catalog, templates);
                eq(out, VillageTrees.plan(p, null, p.roads(), s, "Test", catalog, templates));
                java.util.Set<Long> roads = new java.util.HashSet<>();
                for (VillagePlan.RoadCell r : p.roads()) {
                    roads.add(key(r.x(), r.z()));
                }
                for (VillageTrees.Tree t : out) {
                    trees++;
                    used.add(t.prefab());
                    BsonDocument doc = docs.get(t.prefab());
                    int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0, ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0, az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
                    for (var v : doc.getArray("blocks")) {
                        BsonDocument b = v.asDocument();
                        if (b.getString("name").getValue().equals("Empty")) {
                            continue;
                        }
                        Vector3i r = t.rotation().rotateYaw(new Vector3i(b.getNumber("x").intValue() - ax, 0, b.getNumber("z").intValue() - az), new Vector3i());
                        int x = t.x() + r.x, z = t.z() + r.z, up = b.getNumber("y").intValue() - ay;
                        boolean low = up <= VillageTrees.LOW_ROWS;
                        check(x >= p.minX() && x <= p.maxX() && z >= p.minZ() && z <= p.maxZ(), "tree block outside the area, seed " + s);
                        for (int dx = -1; dx <= 1 && low; dx++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                check(!roads.contains(key(x + dx, z + dz)), "a low branch or leaf on or beside a road, seed " + s + " " + t.prefab());
                            }
                        }
                        for (VillagePlan.Placed bd : p.buildings()) {
                            int dx = Math.max(Math.max(bd.minX() - x, x - bd.maxX()), 0), dz = Math.max(Math.max(bd.minZ() - z, z - bd.maxZ()), 0);
                            int need = bd.type().equals("station") ? VillageTrees.STATION_CLEAR : low ? VillageTrees.FOOTPRINT_CLEAR : VillageTrees.CANOPY_CLEAR;
                            check(Math.max(dx, dz) >= need, "tree block too near a " + bd.type() + ", seed " + s + " " + t.prefab() + " low=" + low);
                            if (low) {
                                check(Math.max(Math.abs(bd.anchorX() - x), Math.abs(bd.anchorZ() - z)) >= 2, "low tree block on an anchor");
                            }
                        }
                    }
                    for (VillagePlan.RoadCell r : p.roads()) {
                        check(Math.max(Math.abs(r.x() - t.x()), Math.abs(r.z() - t.z())) >= VillageTrees.ROAD_CLEAR, "trunk beside a road, seed " + s);
                    }
                    for (VillageTrees.Tree o : out) {
                        check(o == t || Math.max(Math.abs(o.x() - t.x()), Math.abs(o.z() - t.z())) >= VillageTrees.SPACING, "trees too close");
                    }
                }
            }
        }
        System.out.println("trees: " + trees + " over " + plans + " plans, prefabs used " + used.size());
        check(trees > plans && used.size() >= 3, "villages get trees of several prefabs: " + trees + " " + used);
    }

    static void treesNeedAGroupForTheBiomeAndADensity() throws Exception {
        VillageCatalog shipped = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageTrees.Catalog catalog = shipped.trees();
        Map<String, VillageTrees.Template> templates = treeTemplates(catalog, 3);
        VillagePlan p = plan(3, "streets", true);
        check(!VillageTrees.plan(p, null, p.roads(), 1, "Plains_Birch", catalog, templates).isEmpty(), "birch plains get trees");
        check(VillageTrees.plan(p, null, p.roads(), 1, "Nowhere", catalog, templates).isEmpty(), "no group, no tree");
        check(VillageTrees.plan(p, null, p.roads(), 1, "Plains_Birch", VillageTrees.Catalog.NONE, templates).isEmpty(), "no catalog, no tree");
        check(VillageTrees.plan(p, null, p.roads(), 1, "Plains_Birch", catalog, Map.of()).isEmpty(), "prefabs that could not be read are not planted");
        VillageTrees.Catalog dense = new VillageTrees.Catalog(40, 1000, catalog.groups());
        check(VillageTrees.plan(p, null, p.roads(), 1, "Plains_Birch", dense, templates).size() > VillageTrees.plan(p, null, p.roads(), 1, "Plains_Birch", catalog, templates).size(), "density counts");
        check(!java.util.Arrays.stream(Rotation.VALUES).findAny().isEmpty(), "rotations");
        eq(List.of("Forest_Aspen", "Forest_Birch", "Plains_Birch", "Plains_Tallgrass", "River_Plains_Birch", "River_Plains_Tallgrass", "River_Plains_Tallsgrass"), catalog.groups().get(0).biomes().stream().sorted().toList());
    }

    static void villageStepIsSavedByNameWithALegacyTable() throws Exception {
        eq(VillageBuilder.Step.REGISTER.ordinal(), GeneratedVillages.stepFrom(null, 5));
        eq(VillageBuilder.Step.DONE.ordinal(), GeneratedVillages.stepFrom(null, 6));
        eq(VillageBuilder.Step.DONE.ordinal(), GeneratedVillages.stepFrom(null, 40));
        eq(VillageBuilder.Step.ROADS.ordinal(), GeneratedVillages.stepFrom(null, 3));
        eq(VillageBuilder.Step.TREES_PLANT.ordinal(), GeneratedVillages.stepFrom("TREES_PLANT", 0));
        eq(VillageBuilder.Step.ROADS.ordinal(), GeneratedVillages.stepFrom("ROADS", 99));
        eq(VillageBuilder.Step.TREES.ordinal(), GeneratedVillages.stepFrom("NOPE", 2));
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 1, 1, 5L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {10, 20}));
        r.setStep(e, VillageBuilder.Step.TREES_PLANT.ordinal());
        r.load(tmp);
        eq(VillageBuilder.Step.TREES_PLANT.ordinal(), r.entries("w").get(0).step);
        // a file written before the step had a name: the number is read through the old table
        JsonFiles.flush();
        String text = Files.readString(tmp.resolve("generated-villages.json"));
        BsonDocument doc = BsonDocument.parse(text);
        BsonDocument first = doc.getArray("entries").get(0).asDocument();
        first.remove("stepName");
        first.put("step", new org.bson.BsonInt32(5));
        Files.writeString(tmp.resolve("generated-villages.json"), doc.toJson());
        r.load(tmp);
        eq(VillageBuilder.Step.REGISTER.ordinal(), r.entries("w").get(0).step);
    }

    static void treeBuilderPlantsAfterTheBuildings() {
        List<VillageBuilder.Step> steps = java.util.Arrays.asList(VillageBuilder.Step.values());
        check(steps.indexOf(VillageBuilder.Step.TREES_PLANT) == steps.indexOf(VillageBuilder.Step.BUILDINGS) + 1, "trees are planted right after the buildings");
        check(steps.indexOf(VillageBuilder.Step.TREES_PLANT) < steps.indexOf(VillageBuilder.Step.REGISTER), "and before the register");
        eq(VillageBuilder.Step.TREES_PLANT, VillageBuilder.next(VillageBuilder.Step.BUILDINGS));
        eq(VillageBuilder.Step.REGISTER, VillageBuilder.next(VillageBuilder.Step.TREES_PLANT));
    }

    // ---- robustness: abandon reasons, old terrain, refused sites, tick cost ----

    static void villageRegistryKeepsTheAbandonReason() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 0, 0, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}));
        eq(GeneratedVillages.Reason.UNKNOWN, e.reason);
        r.abandon(e, GeneratedVillages.Reason.OLD_TERRAIN);
        r.load(tmp);
        GeneratedVillages.Entry back = r.entries("w").get(0);
        eq(GeneratedVillages.State.ABANDONED, back.state);
        eq(GeneratedVillages.Reason.OLD_TERRAIN, back.reason);
        // a file written before the reason was kept, or with a name this version does not know
        JsonFiles.flush();
        BsonDocument doc = BsonDocument.parse(Files.readString(tmp.resolve("generated-villages.json")));
        BsonDocument first = doc.getArray("entries").get(0).asDocument();
        first.remove("reason");
        Files.writeString(tmp.resolve("generated-villages.json"), doc.toJson());
        r.load(tmp);
        eq(GeneratedVillages.Reason.UNKNOWN, r.entries("w").get(0).reason);
        first.put("reason", new org.bson.BsonString("NOPE"));
        Files.writeString(tmp.resolve("generated-villages.json"), doc.toJson());
        r.load(tmp);
        eq(GeneratedVillages.Reason.UNKNOWN, r.entries("w").get(0).reason);
        // a refusal for old terrain on one site stays whatever the last site says, an error wins over everything
        eq(GeneratedVillages.Reason.OLD_TERRAIN, GeneratedVillages.merge(GeneratedVillages.Reason.OLD_TERRAIN, GeneratedVillages.Reason.GROUND_REFUSED));
        eq(GeneratedVillages.Reason.ERROR, GeneratedVillages.merge(GeneratedVillages.Reason.OLD_TERRAIN, GeneratedVillages.Reason.ERROR));
        eq(GeneratedVillages.Reason.ERROR, GeneratedVillages.merge(GeneratedVillages.Reason.ERROR, GeneratedVillages.Reason.OLD_TERRAIN));
        eq(GeneratedVillages.Reason.GROUND_REFUSED, GeneratedVillages.merge(GeneratedVillages.Reason.UNKNOWN, GeneratedVillages.Reason.GROUND_REFUSED));
        GeneratedVillages.Entry n = r.add("w", 1, 0, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}, new int[] {500, 500}));
        r.note(n, GeneratedVillages.Reason.OLD_TERRAIN);
        r.advance(n);
        r.abandon(n, GeneratedVillages.Reason.GROUND_REFUSED);
        eq(GeneratedVillages.Reason.OLD_TERRAIN, n.reason);
        // a village that gets built carries no reason
        r.setState(n, GeneratedVillages.State.BUILT);
        eq(GeneratedVillages.Reason.UNKNOWN, n.reason);
    }

    static void oldChunksAreCountedInRealChunksOf32Blocks() {
        eq(32, 1 << VillagePlan.CHUNK_SHIFT);
        // old terrain exactly on the 3 x 3 chunks that hold the site and its reach: a count in 16-block chunks would look elsewhere
        int[] site = {1000, -600};
        java.util.Set<Long> asked = new java.util.HashSet<>();
        int cx0 = 1000 >> 5, cz0 = -600 >> 5;
        VillagePlanning.ChunkKnowledge known = (cx, cz) -> {
            asked.add(((long) cx << 32) | (cz & 0xffffffffL));
            return cx == cx0 && cz == cz0;
        };
        check(VillagePlanning.oldChunks(site, 8, known) == 1, "the chunk that holds the site is found");
        for (long k : asked) {
            check(Math.abs((int) (k >> 32) - cx0) <= 2 && Math.abs((int) k - cz0) <= 2, "only chunks around the site are asked");
        }
        eq(9, VillagePlanning.oldChunks(site, 8, (cx, cz) -> true));
    }

    static void constructionRefusalsHaveTheirOwnReasonAndAreNotRevived() throws Exception {
        eq(GeneratedVillages.Reason.PLAYER_BUILD, GeneratedVillages.merge(GeneratedVillages.Reason.OLD_TERRAIN, GeneratedVillages.Reason.PLAYER_BUILD));
        eq(GeneratedVillages.Reason.STRUCTURE, GeneratedVillages.merge(GeneratedVillages.Reason.STRUCTURE, GeneratedVillages.Reason.OLD_TERRAIN));
        check(!GeneratedVillages.revivable(GeneratedVillages.Reason.PLAYER_BUILD) && !GeneratedVillages.revivable(GeneratedVillages.Reason.STRUCTURE), "not revivable");
        eq("transit.cmd.stateMasculine.abandoned.structure", WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.STRUCTURE));
        eq("transit.cmd.stateMasculine.abandoned.playerBuild", WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.PLAYER_BUILD));
        for (String lang : new String[] {"en-US", "fr-FR"}) {
            String text = Files.readString(Path.of("worldgen/Server/Languages/" + lang + "/server.lang"));
            check(text.contains("abandoned.structure = ") && text.contains("abandoned.playerBuild = "), lang + " texts");
        }
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 0, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {100, 100}));
        r.note(e, GeneratedVillages.Reason.OLD_TERRAIN);
        r.abandon(e, GeneratedVillages.Reason.PLAYER_BUILD);
        eq(GeneratedVillages.Reason.PLAYER_BUILD, e.reason);
        eq(List.of(), GenerationListener.reviveVillages(r, r.entries("w"), List.of()));
    }

    static void aConvertedHamletKeepsItsKindAndIsDrawnAgainOnAnotherSite() throws Exception {
        GeneratedVillages.Kind v = GeneratedVillages.Kind.VILLAGE, h = GeneratedVillages.Kind.HAMLET;
        // a resumed build plans the village layout again: the saved hamlet stays one
        eq(h, GeneratedVillages.kindAfterReplan(h, true, true));
        eq(v, GeneratedVillages.kindAfterReplan(v, true, true));
        eq(h, GeneratedVillages.kindAfterReplan(v, true, false));
        eq(h, GeneratedVillages.kindAfterReplan(h, false, false));
        // a village without kept station is a hamlet, whatever the replan said
        eq(h, VillageBuilder.kindFor(v, false));
        eq(v, VillageBuilder.kindFor(v, true));
        eq(h, VillageBuilder.kindFor(h, true));
        // a revived converted hamlet is drawn as the village again, and still keeps the room of a station off its sites
        long seed = 0;
        while (!VillagePlanning.drawsVillage(seed, 0, 0)) {
            seed++;
        }
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 0, 0, seed, v, List.of(new int[] {100, 100}, new int[] {2000, 2000}));
        r.setKind(e, h);
        r.abandon(e, GeneratedVillages.Reason.OLD_TERRAIN);
        List<GeneratedVillages.Entry> revived = GenerationListener.reviveVillages(r, r.entries("w"), List.of(new int[] {110, 100}));
        eq(List.of(e), revived);
        eq(1, e.active);
        eq(v, e.kind);
        // advancing to the next site draws the kind again too
        GeneratedVillages.Entry f = r.add("w", 0, 1, seed, v, List.of(new int[] {10, 10}, new int[] {500, 500}));
        r.setKind(f, h);
        r.advance(f);
        eq(GeneratedVillages.drawnKind(f), f.kind);
    }

    static void aRestoredSaveForgetsTheAbandonedVillagesOfAnEarlierSession() throws Exception {
        GeneratedVillages.State b = GeneratedVillages.State.BUILT, p = GeneratedVillages.State.PLANNED, a = GeneratedVillages.State.ABANDONED;
        check(GenerationListener.staleVillage(b, true) && GenerationListener.staleVillage(b, false), "built: always");
        check(GenerationListener.staleVillage(p, false) && !GenerationListener.staleVillage(p, true), "planned: earlier session only");
        check(GenerationListener.staleVillage(a, false) && !GenerationListener.staleVillage(a, true), "abandoned: earlier session only");
        check(!GenerationListener.staleVillage(GeneratedVillages.State.REMOVED, false), "removed stays");
        // forgotten, such an entry is never revived next to the village the regenerated cell plans again
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry e = r.add("w", 0, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {100, 100}, new int[] {1400, 100}));
        r.abandon(e, GeneratedVillages.Reason.OLD_TERRAIN);
        r.load(tmp);
        GeneratedVillages.Entry back = r.entries("w").get(0);
        check(!back.thisSession && GenerationListener.staleVillage(back.state, back.thisSession), "an abandoned entry read from the file is stale");
        r.forget(back);
        eq(List.of(), GenerationListener.reviveVillages(r, r.entries("w"), List.of()));
    }

    static void abandonedVillageStateTextNamesItsReason() throws Exception {
        String base = "transit.cmd.stateMasculine.abandoned";
        eq(base + ".oldTerrain", WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.OLD_TERRAIN));
        eq(base + ".groundRefused", WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.GROUND_REFUSED));
        eq(base + ".unloaded", WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.UNLOADED));
        eq(base + ".error", WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.ERROR));
        eq(base, WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.UNKNOWN));
        eq(base, WorldgenCommands.villageStateKey(GeneratedVillages.State.ABANDONED, GeneratedVillages.Reason.OTHER));
        eq("transit.cmd.stateMasculine.planned", WorldgenCommands.villageStateKey(GeneratedVillages.State.PLANNED, GeneratedVillages.Reason.OLD_TERRAIN));
        for (String lang : new String[] {"en-US", "fr-FR"}) {
            String text = Files.readString(Path.of("worldgen/Server/Languages/" + lang + "/server.lang"));
            for (String key : new String[] {base, base + ".oldTerrain", base + ".groundRefused", base + ".unloaded", base + ".error"}) {
                check(text.contains("orbis_horizon.chat." + key + " = "), lang + " has " + key);
            }
        }
    }

    static void abandonedOldTerrainVillagesAreRevivedOnTheFirstSiteThatFits() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Kind v = GeneratedVillages.Kind.VILLAGE;
        GeneratedVillages.Entry built = r.add("w", 4, 0, 5L, v, List.of(new int[] {150, 150}));
        r.setState(built, GeneratedVillages.State.BUILT);
        GeneratedVillages.Entry old = r.add("w", 0, 0, 1L, v, List.of(new int[] {100, 100}, new int[] {1500, 100}));
        r.abandon(old, GeneratedVillages.Reason.OLD_TERRAIN);
        GeneratedVillages.Entry ground = r.add("w", 1, 0, 2L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {3000, 3000}));
        r.abandon(ground, GeneratedVillages.Reason.GROUND_REFUSED);
        GeneratedVillages.Entry unknown = r.add("w", 2, 0, 3L, v, List.of(new int[] {5000, 5000}));
        r.abandon(unknown, GeneratedVillages.Reason.UNKNOWN);
        GeneratedVillages.Entry started = r.add("w", 3, 0, 4L, v, List.of(new int[] {7000, 7000}));
        r.setStep(started, VillageBuilder.Step.ROADS.ordinal());
        r.abandon(started, GeneratedVillages.Reason.OLD_TERRAIN);
        GeneratedVillages.Entry crowded = r.add("w", 5, 0, 6L, v, List.of(new int[] {160, 160}));
        r.abandon(crowded, GeneratedVillages.Reason.OLD_TERRAIN);
        GeneratedVillages.Entry near = r.add("w", 6, 0, 7L, v, List.of(new int[] {9000, 100}));
        r.abandon(near, GeneratedVillages.Reason.OLD_TERRAIN);
        List<GeneratedVillages.Entry> revived = GenerationListener.reviveVillages(r, r.entries("w"), List.of(new int[] {9000, 130}));
        eq(List.of(old, unknown), revived);
        eq(GeneratedVillages.State.PLANNED, old.state);
        eq(1, old.active);
        eq(0, old.step);
        check(old.plan == null && old.heights == null, "revived without layout: the planner thread plans it");
        eq(GeneratedVillages.Reason.UNKNOWN, old.reason);
        eq(GeneratedVillages.State.ABANDONED, ground.state);
        eq(GeneratedVillages.State.ABANDONED, started.state);
        eq(GeneratedVillages.State.ABANDONED, crowded.state);
        eq(GeneratedVillages.State.ABANDONED, near.state);
        // the revival is saved
        r.load(tmp);
        eq(GeneratedVillages.State.PLANNED, r.entries("w").get(1).state);
        eq(1, r.entries("w").get(1).active);
    }

    static void cellPutsTheVillageOnNewTerrainWhenASiteHasIt() throws Exception {
        var probe = biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
        VillagePlanning.Outcome base = VillagePlanning.planCell(1L, 0, 0, probe, testAssets(), List.of(), List.of(), true);
        check(base.plan() != null, "a plan on flat plains");
        int radius = VillagePlanning.drawsVillage(1L, 0, 0) ? VillageSites.VILLAGE_RADIUS : VillageSites.HAMLET_RADIUS;
        int[] first = base.sites().get(0);
        check(base.sites().size() > WorldStationPlanner.MAX_SITES && base.sites().size() <= VillageSites.MAX_VILLAGE_SITES,
                "more fallback sites than a station keeps: " + base.sites().size());
        int size = 1 << VillagePlan.CHUNK_SHIFT;
        VillagePlanning.ChunkKnowledge aroundFirst = (cx, cz) -> Math.abs(cx * size + size / 2 - first[0]) <= radius + 8 && Math.abs(cz * size + size / 2 - first[1]) <= radius + 8;
        check(VillagePlanning.oldChunks(first, radius, aroundFirst) > 30, "the first site stands on old chunks");
        VillagePlanning.Outcome o = VillagePlanning.planCell(1L, 0, 0, probe, testAssets(), List.of(), List.of(), true, aroundFirst);
        check(o.plan() != null && o.kind() != null, "still a village");
        check(VillagePlanning.oldChunks(o.sites().get(0), radius, aroundFirst) == 0, "the chosen site is on new terrain");
        eq(base.sites().size(), o.sites().size());
        boolean seenOld = false, keptFirst = false;
        for (int[] site : o.sites()) {
            boolean old = VillagePlanning.oldChunks(site, radius, aroundFirst) > 0;
            check(!(seenOld && !old), "the sites on new terrain come before the sites on old terrain");
            seenOld |= old;
            keptFirst |= java.util.Arrays.equals(site, first);
        }
        check(keptFirst && seenOld, "the site on old terrain is kept as a fallback");
        // everything old: the order is the same as without knowledge, nothing is refused
        VillagePlanning.Outcome all = VillagePlanning.planCell(1L, 0, 0, probe, testAssets(), List.of(), List.of(), true, (cx, cz) -> true);
        check(all.plan() != null, "old terrain everywhere still gives a plan");
        for (int i = 0; i < base.sites().size(); i++) {
            check(java.util.Arrays.equals(base.sites().get(i), all.sites().get(i)), "order unchanged when every site is old");
        }
        // sites keep their gap
        for (int i = 0; i < base.sites().size(); i++) {
            for (int j = i + 1; j < base.sites().size(); j++) {
                int[] a = base.sites().get(i), b = base.sites().get(j);
                check(Math.max(Math.abs(a[0] - b[0]), Math.abs(a[1] - b[1])) >= WorldStationPlanner.FALLBACK_GAP, "fallback sites keep their gap");
            }
        }
    }

    // ---- refused sites ----

    private static int hashNoise(long seed, int x, int z) {
        long h = seed * 0x9E3779B97F4A7C15L ^ x * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (int) (h & 0x7FFFFFFF);
    }

    /** The ground of a synthetic site: 1-block terraces every 6 to 10 blocks along x (and z when twoAxes), plus stray columns at the given share. */
    private static PathPainter.ColumnView terraced(long seed, boolean twoAxes, int strayPercent) {
        return terraced(seed, twoAxes, strayPercent, 6);
    }

    /** Same with the terraces every minStep to minStep + 4 blocks. */
    private static PathPainter.ColumnView terraced(long seed, boolean twoAxes, int strayPercent, int minStep) {
        SplittableRandom r = new SplittableRandom(seed);
        int sx = minStep + r.nextInt(5), sz = minStep + r.nextInt(5), ox = r.nextInt(20), oz = r.nextInt(20);
        return columns((x, z) -> {
            int h = 100 + Math.floorDiv(x + ox, sx) + (twoAxes ? Math.floorDiv(z + oz, sz) : 0);
            int n = hashNoise(seed, x, z);
            if (strayPercent > 0 && n % 100 < strayPercent) {
                h += (n / 100 % 2 == 0 ? 1 : -1) * (5 + n / 200 % 3);
            }
            return h;
        });
    }

    /** The old rule: every footprint column within VILLAGE_PLOT_STEP of the median. */
    private static boolean legacyKept(VillagePlan.Placed b, PathPainter.ColumnView view) {
        int median = PlotGround.medianGround(b, view);
        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                if (Math.abs(view.surfaceY(x, z) - median) > PlotGround.VILLAGE_PLOT_STEP) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Refusals of 200 synthetic sites: {sites planned, refused by the old rule, refused now, turned into hamlets now, buildings dropped by the old rule, now, buildings}. */
    private static int[] terraceRefusals(boolean twoAxes, int strayPercent) throws Exception {
        return terraceRefusals(twoAxes, strayPercent, 6);
    }

    private static int[] terraceRefusals(boolean twoAxes, int strayPercent, int minStep) throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        int[] out = new int[7];
        for (long s = 0; s < 200; s++) {
            VillagePlan p = VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", shippedCatalogWithTestVariants(), m);
            if (p == null) {
                continue;
            }
            out[0]++;
            PathPainter.ColumnView view = terraced(s, twoAxes, strayPercent, minStep);
            int keptOld = 0, keptNow = 0;
            boolean stationOld = false, stationNow = false, hasStation = false;
            for (VillagePlan.Placed b : p.buildings()) {
                boolean station = b.type().equals("station");
                hasStation |= station;
                out[6]++;
                if (legacyKept(b, view)) {
                    keptOld++;
                    stationOld |= station;
                } else {
                    out[4]++;
                }
                if (PlotGround.spread(b, view).levellable()) {
                    keptNow++;
                    stationNow |= station;
                } else {
                    out[5]++;
                }
            }
            if (keptOld < VillageBuilder.MIN_BUILDINGS || hasStation && !stationOld) {
                out[1]++;
            }
            VillageBuilder.Verdict v = VillageBuilder.verdict(p.village(), hasStation, keptNow, stationNow);
            if (v == VillageBuilder.Verdict.REFUSE) {
                out[2]++;
            } else if (v == VillageBuilder.Verdict.HAMLET && p.village()) {
                out[3]++;
            }
        }
        return out;
    }

    static void terracedGroundIsNotRefusedAndStrayColumnsAreLevelled() throws Exception {
        for (boolean twoAxes : new boolean[] {false, true}) {
            int[] t = terraceRefusals(twoAxes, 0);
            System.out.println("terraces " + (twoAxes ? "along x and z" : "along x") + ": " + t[0] + " sites, refused old/now " + t[1] + "/" + t[2]
                    + ", buildings dropped old/now " + t[4] + "/" + t[5] + " of " + t[6]);
            eq(0, t[1]);
            eq(0, t[2]);
            eq(0, t[5]);
        }
        int[] n = terraceRefusals(true, 1);
        System.out.println("terraces with 1% stray columns: " + n[0] + " sites, refused old/now " + n[1] + "/" + n[2] + ", turned into hamlets now " + n[3]
                + ", buildings dropped old/now " + n[4] + "/" + n[5] + " of " + n[6]);
        check(n[1] > 20, "the old rule refuses many sites with stray columns: " + n[1]);
        check(n[5] < n[4] / 4, "far fewer buildings are dropped now: " + n[5] + " against " + n[4]);
        check(n[2] <= n[1] / 4, "far fewer sites are refused now: " + n[2] + " against " + n[1]);
    }

    /** A site at the relief limit of a village (10 blocks over its disc) is 1-block terraces every 17 to 21 blocks: its plots are all levelled. */
    static void gentleTerracesAtTheReliefLimitKeepEveryPlot() throws Exception {
        eq(10, VillageSites.maxRelief(VillageSites.VILLAGE_RADIUS));
        eq(8, VillageSites.maxRelief(VillageSites.HAMLET_RADIUS));
        int[] t = terraceRefusals(false, 0, 17);
        System.out.println("gentle terraces: " + t[0] + " sites, refused " + t[2] + ", buildings dropped " + t[5] + " of " + t[6]);
        check(t[0] > 100, "plans " + t[0]);
        eq(0, t[2]);
        eq(0, t[5]);
        eq(0, terraceRefusals(true, 0, 17)[2]);
    }

    static void plotLevelsAFewStrayColumnsButNotMany() {
        VillagePlan.Placed b = placed(0, 0, 7, 9);
        BuildingTemplate t = template(7, 9);
        java.util.function.Function<int[][], PathPainter.ColumnView> pits = at -> columns((x, z) -> {
            for (int[] p : at) {
                if (p[0] == x && p[1] == z) {
                    return 120 + p[2];
                }
            }
            return 120;
        });
        // 63 columns: 9 may be cut by more than 4, any column may be filled by up to 8
        PathPainter.ColumnView three = pits.apply(new int[][] {{1, 1, -6}, {3, 4, -6}, {5, 6, 7}});
        PlotGround.Spread s3 = PlotGround.spread(b, three);
        eq(1, s3.deepCuts());
        eq(120, s3.median());
        PlotGround.Work w = PlotGround.plan(b, t, three);
        check(w != null, "two small pits and a bump are levelled");
        assertFlush(w, three, 0, 6, 0, 8);
        check(PlotGround.plan(b, t, pits.apply(new int[][] {{1, 1, -9}})) == null, "one hollow deeper than FILL_LIMIT is refused");
        check(PlotGround.plan(b, t, pits.apply(new int[][] {{1, 1, -8}})) != null, "a hollow of exactly FILL_LIMIT is filled");
        check(PlotGround.plan(b, t, pits.apply(new int[][] {{1, 1, 17}})) == null, "one bump past CUT_LIMIT is refused");
        check(PlotGround.plan(b, t, pits.apply(new int[][] {{1, 1, 16}})) != null, "a bump of exactly CUT_LIMIT is cut");
        // one-block steps are plain levelling
        PlotGround.Work steps = PlotGround.plan(b, t, stepView(120, 121, 3));
        check(steps != null, "a step of one block is levelled");
        assertFlush(steps, stepView(120, 121, 3), 0, 6, 0, 8);
    }

    /** A view whose columns inside the rectangle are rock bumps of the given height over a plain at 120. */
    private static PathPainter.ColumnView rockBumps(int x0, int x1, int z0, int z1, int height) {
        return new PathPainter.ColumnView() {
            private boolean bump(int x, int z) {
                return x >= x0 && x <= x1 && z >= z0 && z <= z1;
            }

            public int surfaceY(int x, int z) {
                return bump(x, z) ? 120 + height : 120;
            }

            public String blockAt(int x, int y, int z) {
                if (y <= 0 || y > surfaceY(x, z)) {
                    return "Empty";
                }
                return bump(x, z) && y > 120 ? "Rock_Stone" : "Soil_Grass";
            }
        };
    }

    static void smallBumpIsCutFlushAndAHollowIsStillRefused() {
        VillagePlan.Placed b = placed(0, 0, 7, 9);
        BuildingTemplate t = template(7, 9);
        // 7 columns, 11 above the pad: 7 of 63 is under 15 %
        PathPainter.ColumnView bump = rockBumps(2, 2, 2, 8, 11);
        PlotGround.Spread sp = PlotGround.spread(b, bump);
        eq(7, sp.deepCuts());
        eq(11, sp.maxCut());
        check(sp.levellable(), "7 columns cut by 11 are kept: " + sp.cause());
        PlotGround.Work w = PlotGround.plan(b, t, bump);
        check(w != null, "the footprint with a rock bump is levelled");
        assertFlush(w, bump, 0, 6, 0, 8);
        // the natural rock is removed like soil, and nothing is written above air
        for (PathPainter.BlockWrite wr : w.writes()) {
            if (wr.x() == 2 && wr.z() == 5) {
                check(wr.y() <= 120 + 11 && (wr.y() > 120 ? wr.block().equals("Empty") : !wr.block().equals("Empty")), "rock column cut: " + wr);
            }
        }
        // the cut area meets the natural ground within the fade: no solid block above air, and neighbours differ by a block or the natural gap
        PathPainter.ColumnView after = applied(bump, w.writes());
        for (int x = -12; x <= 18; x++) {
            for (int z = -12; z <= 20; z++) {
                int h = after.surfaceY(x, z);
                int natural = bump.surfaceY(x, z);
                for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                    int gap = Math.abs(h - after.surfaceY(x + d[0], z + d[1]));
                    int naturalGap = Math.abs(natural - bump.surfaceY(x + d[0], z + d[1]));
                    check(gap <= Math.max(1, naturalGap), "fade steps by a block at (" + x + ", " + z + "): " + gap);
                }
            }
        }
        // a hollow of the same size is refused
        PathPainter.ColumnView hollow = columns((x, z) -> x == 2 && z >= 2 && z <= 8 ? 120 - 11 : 120);
        PlotGround.Spread hs = PlotGround.spread(b, hollow);
        check(!hs.levellable() && hs.cause().startsWith("hollow"), "a hollow over 7 columns is refused: " + hs.cause());
        check(PlotGround.plan(b, t, hollow) == null, "no plan over a hollow");
        // too many bumps are refused
        PathPainter.ColumnView many = columns((x, z) -> x <= 1 ? 131 : 120);
        check(PlotGround.plan(b, t, many) == null, "18 columns of 63 cut by 11 are too many");
    }

    static void aVillageThatLosesItsStationPlotBecomesAHamlet() {
        VillageBuilder.Verdict keep = VillageBuilder.Verdict.KEEP, hamlet = VillageBuilder.Verdict.HAMLET, refuse = VillageBuilder.Verdict.REFUSE;
        eq(keep, VillageBuilder.verdict(true, true, 5, true));
        eq(hamlet, VillageBuilder.verdict(true, true, 5, false));
        eq(hamlet, VillageBuilder.verdict(true, true, VillageBuilder.MIN_BUILDINGS, false));
        eq(refuse, VillageBuilder.verdict(true, true, VillageBuilder.MIN_BUILDINGS - 1, true));
        eq(refuse, VillageBuilder.verdict(true, true, VillageBuilder.MIN_BUILDINGS - 1, false));
        eq(hamlet, VillageBuilder.verdict(true, false, 4, false));
        eq(keep, VillageBuilder.verdict(false, false, 3, false));
        eq(refuse, VillageBuilder.verdict(false, false, 2, false));
        eq(keep, VillageBuilder.verdict(true, true, VillageBuilder.MIN_BUILDINGS, true));
    }

    // ---- tick cost ----

    /** Cells of a world of air over soil up to y 0 that counts its reads. */
    private static final class CountingCells implements Surface.Cells {
        final Trees world;
        int reads;

        CountingCells(Trees world) {
            this.world = world;
        }

        public String at(int x, int y, int z) {
            reads++;
            return world.at(x, y, z);
        }

        public boolean solid(int x, int y, int z) {
            reads++;
            return world.solid(x, y, z);
        }
    }

    static void rootSlabLayersAreExaminedOnceForAllItsColumns() {
        Trees w = new Trees();
        for (int x = 0; x < 24; x++) {
            for (int z = 0; z < 24; z++) {
                for (int y = -2; y <= 0; y++) {
                    w.put(x, y, z, "Wood_Oak_Roots");
                }
            }
        }
        // a big slab (576 cells a layer, past the cap) and a small buried slab beside it, a free trunk on the ground
        for (int x = 40; x < 44; x++) {
            for (int z = 40; z < 44; z++) {
                for (int y = -2; y <= 0; y++) {
                    w.put(x, y, z, "Wood_Oak_Roots");
                }
            }
        }
        for (int y = 1; y <= 5; y++) {
            w.put(60, y, 60, "Wood_Oak_Trunk");
        }
        CountingCells plain = new CountingCells(w);
        CountingCells cached = new CountingCells(w);
        Surface.Layers layers = new Surface.Layers();
        for (int x = -2; x < 70; x++) {
            for (int z = -2; z < 70; z++) {
                int a = Surface.of(plain, x, z, 20, -10, -10);
                int b = Surface.of(cached, x, z, 20, -10, -10, layers);
                eq(a, b);
            }
        }
        System.out.println("surface of a root slab: " + plain.reads + " reads without the layer cache, " + cached.reads + " with it");
        check(cached.reads * 4 < plain.reads, "the layers are examined once: " + cached.reads + " against " + plain.reads);
    }

    static void aTreeTooBigToCutIsSearchedOnceNotFromEverySeed() {
        Trees w = new Trees();
        // a wooden wall taller than MAX_HEIGHT, joined all along, with cells of it touched
        for (int y = 1; y <= TreeCut.MAX_HEIGHT + 10; y++) {
            for (int x = 0; x < 3; x++) {
                w.put(x, y, 0, "Wood_Oak_Trunk");
            }
        }
        List<TreeCut.Touched> seeds = new java.util.ArrayList<>();
        for (int y = 5; y < 60; y += 3) {
            seeds.add(new TreeCut.Touched(1, y, 0, true));
        }
        TreeCut.Cutter cutter = new TreeCut.Cutter(w, seeds);
        TreeCut.Result first = cutter.evaluate(seeds.subList(0, 6));
        check(first.tooBig() >= 1 && first.erase().isEmpty(), "too tall: left alone");
        int firstReads = first.reads();
        TreeCut.Result second = cutter.evaluate(seeds.subList(6, seeds.size()));
        check(firstReads > 100, "the first search read the component: " + firstReads);
        check(second.reads() < firstReads / 4, "the component is marked done: " + second.reads() + " reads against " + firstReads);
        check(second.erase().isEmpty(), "still left alone");
    }

    static void sectionsThatUnloadedMidBuildAreWaitedForLongerThanTheFirstLoad() {
        check(VillageBuilder.loadTries(false) > VillageBuilder.loadTries(true), "waits longer once the build started");
        check(VillageBuilder.loadTries(true) >= 1, "the first load is tried");
    }

    static void replantSamplesTheSameColumnsOnBothSidesOfARegionSeam() {
        Map<Long, VillageCatalog.PathStyle> road = new java.util.HashMap<>();
        Map<Long, Object> outline = new java.util.HashMap<>();
        VillageCatalog.PathStyle style = styles().get("street");
        for (VillagePlan.RoadCell c : line(0, 0, 100, 0, "street")) {
            road.put(PathPainter.key(c.x(), c.z()), style);
        }
        for (int x = -3; x <= 103; x++) {
            for (int z = -4; z <= 4; z++) {
                long k = PathPainter.key(x, z);
                if (!road.containsKey(k)) {
                    outline.put(k, "x");
                }
            }
        }
        Set<Long> none = Set.of();
        List<PathPainter.Region> regions = PathPainter.prepare(line(0, 0, 100, 0, "street"), styles(), none).regions(16);
        check(regions.size() >= 6, "several regions: " + regions.size());
        List<Set<Long>> sets = new java.util.ArrayList<>();
        for (PathPainter.Region r : regions) {
            List<Long> cols = PathPainter.sampleColumns(road, outline, none, r);
            check(cols.size() <= 400, "a sample is bounded: " + cols.size());
            sets.add(new java.util.HashSet<>(cols));
            // same columns whatever the order the roads are held in
            Map<Long, VillageCatalog.PathStyle> reversed = new java.util.LinkedHashMap<>();
            List<Long> keys = new java.util.ArrayList<>(road.keySet());
            java.util.Collections.reverse(keys);
            for (long k : keys) {
                reversed.put(k, road.get(k));
            }
            eq(cols, PathPainter.sampleColumns(reversed, outline, none, r));
        }
        for (int i = 0; i + 1 < sets.size(); i++) {
            Set<Long> a = sets.get(i), b = sets.get(i + 1);
            if (a.isEmpty() || b.isEmpty()) {
                continue;
            }
            long shared = a.stream().filter(b::contains).count();
            check(shared * 3 >= Math.min(a.size(), b.size()), "neighbouring regions read mostly the same columns: " + shared + " of " + a.size() + " and " + b.size());
        }
    }

    /** A view that counts the block and surface reads of a unit of work (a surface read costs 8 block reads, as the scan of a column does), and remembers the surfaces. */
    private static final class CountingView implements PathPainter.ColumnView {
        final PathPainter.ColumnView inner;
        final Map<Long, Integer> surfaces = new java.util.HashMap<>();
        int reads;
        int blocks;

        CountingView(PathPainter.ColumnView inner) {
            this.inner = inner;
        }

        public int surfaceY(int x, int z) {
            return surfaces.computeIfAbsent(PathPainter.key(x, z), k -> {
                reads += 8;
                return inner.surfaceY(x, z);
            });
        }

        public String blockAt(int x, int y, int z) {
            reads++;
            blocks++;
            return inner.blockAt(x, y, z);
        }
    }

    /** The reads and writes of one unit of the build over 40 synthetic villages: the worst plot plan and road region. */
    static void worstUnitOfTheBuildIsMeasured() throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        int worstPlotReads = 0, worstPlotWrites = 0, worstRegionReads = 0, worstRegionWrites = 0;
        String worstPlot = "", worstRegion = "";
        for (long s = 0; s < 40; s++) {
            VillagePlan p = VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", shippedCatalogWithTestVariants(), m);
            if (p == null) {
                continue;
            }
            PathPainter.ColumnView ground = terraced(s, true, 0);
            PlotGround.Site site = new PlotGround.Site(footprintsOf(p.buildings().toArray(new VillagePlan.Placed[0])), Set.of(), Set.of(), p.buildings(), null,
                    new int[] {p.minX(), p.maxX(), p.minZ(), p.maxZ()});
            for (VillagePlan.Placed b : p.buildings()) {
                CountingView view = new CountingView(ground);
                PlotGround.Work w = PlotGround.plan(b, m.get(b.prefab()), view, site);
                if (w != null && view.reads > worstPlotReads) {
                    worstPlotReads = view.reads;
                    worstPlotWrites = w.writes().size();
                    worstPlot = b.type();
                }
            }
            PathPainter.Painter painter = PathPainter.prepare(p.roads(), styles(), Set.of());
            for (PathPainter.Region r : painter.regions(16)) {
                CountingView view = new CountingView(ground);
                List<PathPainter.BlockWrite> writes = painter.paint(view, s, r);
                if (view.reads > worstRegionReads) {
                    worstRegionReads = view.reads;
                    worstRegionWrites = writes.size();
                    worstRegion = "seed " + s;
                }
            }
        }
        System.out.println("worst unit over 40 villages: plot plan " + worstPlot + " " + worstPlotReads + " reads and " + worstPlotWrites + " writes, road region ("
                + worstRegion + ") " + worstRegionReads + " reads and " + worstRegionWrites + " writes, budget " + VillageBuilder.WRITES_PER_TICK + " per tick");
        check(worstPlotReads > 0 && worstRegionReads > 0, "the units were measured");
    }

    /** A world of cells for the planning thread: terraces around (768, 768) with grass, plants and a few trunks, solid as WorldColumns reads it. */
    private static class CellWorld implements CellCache.Source {
        final java.util.function.IntBinaryOperator height;
        final Map<Long, String> extra = new java.util.HashMap<>();
        int reads;

        CellWorld(long seed) {
            SplittableRandom r = new SplittableRandom(seed);
            int sx = 6 + r.nextInt(5), sz = 6 + r.nextInt(5), ox = r.nextInt(20), oz = r.nextInt(20);
            height = (x, z) -> 100 + Math.floorDiv(x - 768 + ox, sx) + Math.floorDiv(z - 768 + oz, sz);
            for (int x = 600; x <= 940; x++) {
                for (int z = 600; z <= 940; z++) {
                    int n = hashNoise(seed, x, z);
                    int h = height.applyAsInt(x, z);
                    if (n % 9 == 0) {
                        extra.put(TreeCut.key(x, h + 1, z), "Plant_Grass_Lush");
                    } else if (n % 401 == 0) {
                        for (int y = h - 1; y <= h + 5; y++) {
                            extra.put(TreeCut.key(x, y, z), "Wood_Oak_Trunk");
                        }
                    }
                }
            }
        }

        String id(int x, int y, int z) {
            String e = extra.get(TreeCut.key(x, y, z));
            if (e != null) {
                return e;
            }
            return y <= height.applyAsInt(x, z) ? "Soil_Grass" : "Empty";
        }

        @Override
        public void read(int x, int y, int z, CellCache into) {
            reads++;
            String id = id(x, y, z);
            int f = CellCache.LOADED | (Support.solid(id) ? CellCache.SOLID : 0);
            into.put(TreeCut.key(x, y, z), id, f);
        }

        int hint(int x, int z) {
            return height.applyAsInt(x, z) + 6;
        }
    }

    /** Runs a unit of planning to its end, budget reads per tick; the worst rounds and the most reads of a tick go to stats {rounds, reads}. */
    private static <T> T planOffThread(PlanUnit.Planner<T> planner, CellCache.Source source, java.util.function.IntBinaryOperator hint,
                                       java.util.concurrent.Executor executor, int budgetPerTick, int[] stats) {
        return planOffThread(new PlanUnit<>(planner, hint, 40, 220, PlanUnit.Ahead.COLUMN, executor), source, budgetPerTick, stats);
    }

    /** Same with a unit already set up (read-ahead mode, first reads); the result is null when the unit gave up. */
    private static <T> T planOffThread(PlanUnit<T> u, CellCache.Source source, int budgetPerTick, int[] stats) {
        int ticks = 0;
        long until = System.nanoTime() + 60_000_000_000L;
        while (true) {
            int[] budget = {budgetPerTick};
            boolean done = u.step(source, budget, () -> budget[0] > 0);
            stats[1] = Math.max(stats[1], u.takeReads());
            if (done) {
                break;
            }
            if (u.waiting()) {
                check(System.nanoTime() < until, "the planning thread answers");
                Thread.onSpinWait();
            } else {
                check(++ticks < 100_000, "the unit ends");
            }
        }
        stats[0] = Math.max(stats[0], u.rounds());
        return u.result();
    }

    /**
     * Plot plans, road regions and tree searches made on the planning thread from the cells the world thread reads for them give exactly
     * what the planner gives reading the world directly, within the read budget of each tick and in a few rounds.
     */
    static void plansOnThePlanningThreadGiveTheDirectResult() throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        java.util.concurrent.Executor inline = Runnable::run;
        int plots = 0, regions = 0;
        int[] stats = new int[2];
        int budget = 300;
        for (long s = 0; s < 5; s++) {
            VillagePlan p = VillagePlanner.plan(s, (int) (s % 7), (int) (s % 5) - 2, 768, 768, s % 3 != 0, "Zone1_Tier1", shippedCatalogWithTestVariants(), m);
            if (p == null) {
                continue;
            }
            CellWorld w = new CellWorld(s);
            java.util.function.IntBinaryOperator hint = w::hint;
            PlotGround.Site site = new PlotGround.Site(footprintsOf(p.buildings().toArray(new VillagePlan.Placed[0])), Set.of(), Set.of(), p.buildings(), null,
                    new int[] {p.minX(), p.maxX(), p.minZ(), p.maxZ()});
            for (VillagePlan.Placed b : p.buildings()) {
                BuildingTemplate t = m.get(b.prefab());
                PlotGround.Work direct = PlotGround.plan(b, t, CellView.direct(new CellCache(), w, hint, 40, 220), site);
                // one plot of each village on the real planning thread, the others inline
                java.util.concurrent.Executor ex = plots % 7 == 0 ? PlanUnit.executor() : inline;
                PlotGround.Work off = planOffThread(new PlanUnit<>(v -> PlotGround.plan(b, t, v, site), hint, 40, 220, PlanUnit.Ahead.COLUMN, ex)
                        .columns(PlotGround.readBox(b, site.bounds())), w, budget, stats);
                eq(direct == null, off == null);
                if (direct != null) {
                    eq(direct.groundY(), off.groundY());
                    eq(direct.writes(), off.writes());
                    plots++;
                }
            }
            PathPainter.Painter painter = PathPainter.prepare(p.roads(), styles(), Set.of());
            for (PathPainter.Region r : painter.regions(16)) {
                long seed = s;
                List<PathPainter.BlockWrite> direct = painter.paint(CellView.direct(new CellCache(), w, hint, 40, 220), seed, r);
                List<PathPainter.BlockWrite> off = planOffThread(new PlanUnit<>(v -> painter.paint(v, seed, r), hint, 40, 220, PlanUnit.Ahead.COLUMN, inline)
                        .columns(new int[] {r.minX() - 1, r.maxX() + 1, r.minZ() - 1, r.maxZ() + 1}), w, budget, stats);
                eq(direct, off);
                regions++;
            }
        }
        // a tree search through one cutter, batch after batch, as the builders run it
        Trees trees = new Trees();
        trees.tree(0, 0, 12, 4);
        trees.tree(40, 0, 12, 4);
        List<TreeCut.Touched> first = new java.util.ArrayList<>();
        for (int y = 1; y <= 5; y++) {
            trees.blocks.remove(TreeCut.key(0, y, 0));
            first.add(new TreeCut.Touched(0, y, 0, true));
        }
        List<TreeCut.Touched> second = new java.util.ArrayList<>();
        for (int y = 1; y <= 3; y++) {
            trees.blocks.remove(TreeCut.key(40, y, 0));
            second.add(new TreeCut.Touched(40, y, 0, true));
        }
        TreeCut.Cutter reference = new TreeCut.Cutter(trees, List.of());
        List<int[]> wholeErase = new java.util.ArrayList<>(reference.evaluate(first).erase());
        wholeErase.addAll(reference.evaluate(second).erase());
        CellCache.Source treeSource = (x, y, z, into) -> into.put(TreeCut.key(x, y, z), trees.at(x, y, z),
                CellCache.LOADED | (trees.solid(x, y, z) ? CellCache.SOLID : 0));
        CellView[] current = new CellView[1];
        TreeCut.Cutter cutter = new TreeCut.Cutter(new TreeCut.Blocks() {
            public String at(int x, int y, int z) {
                return current[0].at(x, y, z);
            }

            public boolean solid(int x, int y, int z) {
                return current[0].solid(x, y, z);
            }

            public boolean inside(int x, int z) {
                return trees.inside(x, z);
            }
        }, List.of());
        List<int[]> offErase = new java.util.ArrayList<>();
        int[] treeStats = new int[2];
        for (List<TreeCut.Touched> batch : List.of(first, second)) {
            List<int[]> seeds = new java.util.ArrayList<>();
            for (TreeCut.Touched t : batch) {
                seeds.add(new int[] {t.x(), t.y(), t.z()});
            }
            TreeCut.Result r = planOffThread(new PlanUnit<>(v -> {
                cutter.rollback();
                cutter.mark();
                current[0] = v;
                return cutter.evaluate(batch);
            }, (x, z) -> 0, 0, 220, PlanUnit.Ahead.TREE, inline).around(seeds), treeSource, 120, treeStats);
            cutter.commit();
            offErase.addAll(r.erase());
        }
        eq(wholeErase.size(), offErase.size());
        for (int i = 0; i < wholeErase.size(); i++) {
            check(java.util.Arrays.equals(wholeErase.get(i), offErase.get(i)), "the same cell is erased");
        }
        check(treeStats[0] <= 3, "the trees are read ahead: " + treeStats[0] + " rounds");
        check(plots > 10 && regions > 10, "units were compared: " + plots + " plots, " + regions + " regions");
        check(stats[1] <= budget && treeStats[1] <= 120, "no tick reads more than its budget: " + stats[1] + ", " + treeStats[1]);
        check(stats[0] <= 4, "the plans settle in a few rounds: " + stats[0]);
        System.out.println("plans on the planning thread: " + plots + " plots and " + regions + " road regions same as direct, worst " + stats[0]
                + " rounds, " + treeStats[0] + " rounds for a tree batch");
    }

    /**
     * Hard cases of the read-ahead: a plot over a ravine 80 blocks below the height hint, and a tree 60 blocks tall cut from its foot,
     * settle in a few rounds with the direct result. A planner that keeps asking for one new cell gives up past MAX_ROUNDS without raising.
     */
    static void readAheadKeepsRoundsLowAndGivesUpWithoutRaising() throws Exception {
        java.util.concurrent.Executor inline = Runnable::run;
        Map<String, BuildingTemplate> m = shippedTemplates();
        // a ravine: the ground drops 80 blocks below the hint on a band crossing the plot, the hint still says flat ground
        CellWorld ravine = new CellWorld(3) {
            @Override
            String id(int x, int y, int z) {
                int h = 150;
                int ground = x >= 760 && x <= 766 ? h - 80 : h;
                return y <= ground ? "Soil_Grass" : "Empty";
            }
        };
        java.util.function.IntBinaryOperator hint = (x, z) -> 156;
        VillagePlan.Placed b = null;
        BuildingTemplate t = null;
        for (long s = 0; s < 40 && b == null; s++) {
            VillagePlan p = VillagePlanner.plan(s, 1, 1, 768, 768, true, "Zone1_Tier1", shippedCatalogWithTestVariants(), m);
            if (p == null) {
                continue;
            }
            for (VillagePlan.Placed c : p.buildings()) {
                if (c.minX() <= 766 && c.maxX() >= 760) {
                    b = c;
                    t = m.get(c.prefab());
                    break;
                }
            }
        }
        check(b != null, "a building over the ravine");
        VillagePlan.Placed plot = b;
        BuildingTemplate tpl = t;
        int[] bounds = {plot.minX() - 40, plot.maxX() + 40, plot.minZ() - 40, plot.maxZ() + 40};
        PlotGround.Site site = new PlotGround.Site(footprintsOf(plot), Set.of(), Set.of(), List.of(plot), null, bounds);
        PlotGround.Work direct = PlotGround.plan(plot, tpl, CellView.direct(new CellCache(), ravine, hint, 20, 220), site);
        int[] stats = new int[2];
        PlotGround.Work off = planOffThread(new PlanUnit<>(v -> PlotGround.plan(plot, tpl, v, site), hint, 20, 220, PlanUnit.Ahead.COLUMN, inline)
                .columns(PlotGround.readBox(plot, bounds)), ravine, 500, stats);
        eq(direct == null, off == null);
        if (direct != null) {
            eq(direct.writes(), off.writes());
        }
        check(stats[0] <= 4, "the ravine is read ahead: " + stats[0] + " rounds");
        // a tall tree cut at its foot
        Trees trees = new Trees();
        trees.tree(0, 0, 60, 4);
        trees.blocks.remove(TreeCut.key(0, 1, 0));
        List<TreeCut.Touched> seeds = List.of(new TreeCut.Touched(0, 1, 0, true));
        List<int[]> reference = new TreeCut.Cutter(trees, List.of()).evaluate(seeds).erase();
        CellCache.Source treeSource = (x, y, z, into) -> into.put(TreeCut.key(x, y, z), trees.at(x, y, z),
                CellCache.LOADED | (trees.solid(x, y, z) ? CellCache.SOLID : 0));
        CellView[] current = new CellView[1];
        TreeCut.Cutter cutter = new TreeCut.Cutter(new TreeCut.Blocks() {
            public String at(int x, int y, int z) {
                return current[0].at(x, y, z);
            }

            public boolean solid(int x, int y, int z) {
                return current[0].solid(x, y, z);
            }

            public boolean inside(int x, int z) {
                return trees.inside(x, z);
            }
        }, List.of());
        int[] treeStats = new int[2];
        TreeCut.Result r = planOffThread(new PlanUnit<>(v -> {
            cutter.rollback();
            cutter.mark();
            current[0] = v;
            return cutter.evaluate(seeds);
        }, (x, z) -> 0, 0, 220, PlanUnit.Ahead.TREE, inline).around(List.of(new int[] {0, 1, 0})), treeSource, 1024, treeStats);
        check(r != null, "the tall tree is searched");
        eq(reference.size(), r.erase().size());
        check(reference.size() > 60, "the whole tree goes: " + reference.size());
        check(treeStats[0] <= 3, "the tall tree is read ahead: " + treeStats[0] + " rounds");
        // a planner that asks for one more cell at each round gives up, never raises
        CellCache.Source soil = (x, y, z, into) -> into.put(TreeCut.key(x, y, z), "Soil_Grass", CellCache.LOADED | CellCache.SOLID);
        PlanUnit<Integer> endless = new PlanUnit<>(v -> {
            int k = 0;
            while (!"Empty".equals(v.blockAt(k, 100, 0))) {
                k++;
            }
            return k;
        }, (x, z) -> 0, 0, 220, PlanUnit.Ahead.COLUMN, inline);
        Integer none = planOffThread(endless, soil, 1024, new int[2]);
        check(none == null && endless.failed(), "the endless planner gives up");
        eq(PlanUnit.MAX_ROUNDS, endless.rounds());
        // a cancelled unit never runs again
        PlanUnit<Integer> cancelled = new PlanUnit<>(v -> 1, (x, z) -> 0, 0, 220, PlanUnit.Ahead.COLUMN, r2 -> { });
        check(!cancelled.step(soil, new int[] {10}, () -> true), "the round is queued");
        cancelled.cancel();
        check(!cancelled.step(soil, new int[] {10}, () -> true) && !cancelled.waiting(), "a cancelled unit stays put");
    }

    /** A guessing view notes each missing cell once, answers rock up to the hint and air above, and never reads a source. */
    static void guessingViewNotesMissingCellsOnce() {
        CellCache cache = new CellCache();
        cache.put(TreeCut.key(5, 100, 5), "Plant_Grass_Lush", CellCache.LOADED);
        cache.put(TreeCut.key(5, 99, 5), "Soil_Dirt", CellCache.LOADED | CellCache.SOLID | CellCache.WATER);
        CellView v = CellView.guessing(cache, (x, z) -> 100, 40, 220);
        eq("Plant_Grass_Lush", v.blockAt(5, 100, 5));
        check(v.removable(5, 100, 5) && !v.solid(5, 100, 5), "a plant is removable, not solid");
        check(v.solid(5, 99, 5) && v.water(5, 99, 5), "flags are kept");
        eq(0, v.missing().size());
        eq(CellView.GUESS_GROUND, v.blockAt(6, 100, 6));
        eq("Empty", v.blockAt(6, 101, 6));
        check(v.solid(6, 100, 6) && !v.solid(6, 101, 6), "guess: rock up to the hint, air above");
        v.blockAt(6, 100, 6);
        eq(2, v.missing().size());
        // unloaded cells read as air and not loaded, like WorldColumns
        cache.put(TreeCut.key(7, 90, 7), null, 0);
        eq("Empty", v.blockAt(7, 90, 7));
        check(!v.loaded(7, 90, 7) && !v.solid(7, 90, 7) && !v.removable(7, 90, 7), "a cell out of memory");
        // the cache keeps growing past its first size
        for (int i = 0; i < 5000; i++) {
            cache.put(TreeCut.key(i, 64, -i), "Soil_Dirt", CellCache.SOLID);
        }
        check(cache.has(TreeCut.key(4999, 64, -4999)) && cache.has(TreeCut.key(5, 99, 5)), "the cache grows");
    }

    /**
     * The world thread never waits for the planning thread: with a planner that sleeps 2 s per round on a real thread, every step returns
     * within a few milliseconds, the result comes once the rounds are over, and the processor time of a round that slept is far below its
     * time on the planning thread. A read that stalls ends the reads of the tick at once.
     */
    static void aSlowPlannerNeverMakesATickWait() throws Exception {
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "test-planner");
            t.setDaemon(true);
            return t;
        });
        try {
            CellCache.Source soil = (x, y, z, into) -> into.put(TreeCut.key(x, y, z), y <= 64 ? "Soil_Grass" : "Empty",
                    CellCache.LOADED | (y <= 64 ? CellCache.SOLID : 0));
            PlanUnit<Integer> slow = new PlanUnit<>(v -> {
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return v.surfaceY(3, 3) + v.surfaceY(9, 9);
            }, (x, z) -> 64, 0, 220, PlanUnit.Ahead.COLUMN, ex);
            long worst = 0;
            int steps = 0;
            long until = System.nanoTime() + 30_000_000_000L;
            boolean done = false;
            while (!done) {
                int[] budget = {1024};
                long allowed = System.nanoTime() + 3_000_000L;
                long t0 = System.nanoTime();
                done = slow.step(soil, budget, () -> budget[0] > 0 && System.nanoTime() < allowed);
                worst = Math.max(worst, System.nanoTime() - t0);
                steps++;
                check(System.nanoTime() < until, "the slow planner answers");
                if (!done) {
                    Thread.sleep(5);
                }
            }
            check(!slow.failed(), "the slow unit is planned");
            eq(128, (int) slow.result());
            check(worst < 50_000_000L, "no step waited for the planning thread: worst " + worst / 1000 + " us");
            check(steps > 100, "the world thread came back many times: " + steps);
            String summary = slow.summary("slow unit");
            long planning = slow.workerTotal();
            check(planning >= 4_000_000_000L, "two rounds of 2 s on the planning thread: " + summary);
            check(summary.contains("processor "), "the journal line gives the processor time: " + summary);
            // a read that stalls ends the reads of the tick
            CellCache.Source stalling = (x, y, z, into) -> {
                try {
                    Thread.sleep(3);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                into.put(TreeCut.key(x, y, z), "Soil_Grass", CellCache.LOADED | CellCache.SOLID);
            };
            PlanUnit<Integer> stalled = new PlanUnit<>(v -> v.surfaceY(0, 0), (x, z) -> 64, 0, 220, PlanUnit.Ahead.COLUMN, r -> { })
                    .columns(new int[] {0, 4, 0, 4});
            int[] budget = {1024};
            stalled.step(stalling, budget, () -> true);
            eq(1, stalled.takeReads());
            check(stalled.takeSlowestRead() >= TickProbe.SLOW_OP_NANOS, "the stalled read is measured");
        } finally {
            ex.shutdownNow();
        }
    }

    /**
     * The registry files are written on their own thread: the last text handed for a file is the one on disk once flushed, a write
     * never blocks its caller on the disk, and loading a registry again sees what was saved before.
     */
    static void registryFilesAreWrittenOffTheCallingThread() throws Exception {
        Path dir = Files.createTempDirectory("orbis-json");
        Path f = dir.resolve("a.json");
        for (int i = 0; i < 200; i++) {
            JsonFiles.write(f, "{\"n\":" + i + "}");
        }
        check(JsonFiles.flush(), "the writes end");
        eq("{\"n\":199}", Files.readString(f));
        check(!Files.exists(dir.resolve("a.json.tmp")), "no temporary file left");
        GeneratedVillages g = GeneratedVillages.get();
        g.load(dir);
        GeneratedVillages.Entry e = g.add("w", 1, 2, 7L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {10, 20}));
        g.setStep(e, 3);
        g.load(dir);
        eq(1, g.entries("w").size());
        eq(3, g.entries("w").get(0).step);
        g.forgetWorld("w");
        check(JsonFiles.flush(), "flushed");
    }

    /**
     * Registry changes queued just before a stop are on disk once the stop path returns: the extension stop drains the writer (5 s at
     * most), and the writing thread is not a daemon.
     */
    static void registryChangesQueuedBeforeAStopAreOnDisk() throws Exception {
        Path dir = Files.createTempDirectory("orbis-stop");
        GeneratedVillages g = GeneratedVillages.get();
        g.load(dir);
        GeneratedVillages.Entry e = g.add("stop-w", 4, 5, 9L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {40, 50}));
        for (int step = 1; step <= 50; step++) {
            g.setStep(e, step);
        }
        for (int i = 0; i < 100; i++) {
            JsonFiles.write(dir.resolve("other.json"), "{\"i\":" + i + "}");
        }
        GenerationListener.stop();
        BsonDocument doc = BsonDocument.parse(Files.readString(dir.resolve("generated-villages.json")));
        eq(50, doc.getArray("entries").get(0).asDocument().getInt32("step").getValue());
        eq("{\"i\":99}", Files.readString(dir.resolve("other.json")));
        Thread writer = Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("OrbisHorizon-Worldgen-Save")).findFirst().orElse(null);
        check(writer == null || !writer.isDaemon(), "the writing thread is not a daemon");
        GenerationListener.start();
        g.forgetWorld("stop-w");
        check(JsonFiles.flush(), "flushed");
    }

    /** The portal is held as being planned from planningStarts to planningEnds, never below zero. */
    static void portalPlanningHoldsTheSettlementsUntilItEnds() {
        String w = "reserve-test";
        PortalReserve.clear();
        check(!PortalReserve.planning(w), "nothing planned yet");
        PortalReserve.planningStarts(w);
        PortalReserve.planningStarts(w);
        PortalReserve.planningEnds(w);
        check(PortalReserve.planning(w), "one portal still planned");
        PortalReserve.planningEnds(w);
        PortalReserve.planningEnds(w);
        check(!PortalReserve.planning(w), "all planned");
        PortalReserve.planningStarts(w);
        check(PortalReserve.planning(w), "the count never went below zero");
        PortalReserve.clear();
    }

    /**
     * The spawn temple of the in-game world: portal near (-601, 390), forests and rough ground on the nearer rings, a plain around
     * (-702, 169). More than sixteen candidates are refused for their relief before the plain is reached, and the portal still gets
     * its village there.
     */
    static void spawnPortalFindsThePlainBehindRoughRings() throws Exception {
        int px = -601, pz = 390, tx = -702, tz = 169;
        com.keepkoolz.orbishorizon.api.TerrainProbe probe = new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            boolean plain(int x, int z) {
                return Math.hypot(x - tx, z - tz) < 150;
            }

            public int height(int x, int z) {
                return plain(x, z) ? 120 : 110 + ((x * 7 + z * 13) & 31);
            }

            public String zone(int x, int z) {
                return "Zone1_Tier1";
            }

            public String biome(int x, int z) {
                return plain(x, z) || x < -620 ? "Plains_Shire" : "Forest_Gully";
            }
        };
        int[] relief = {0};
        List<int[]> sites = VillageSites.findAroundPortal(px, pz, probe, Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of(), List.of(),
                (x, z, why) -> {
                    if (why.equals("relief or water")) {
                        relief[0]++;
                    }
                });
        check(!sites.isEmpty(), "a site on the plain");
        int[] site = sites.get(0);
        check(Math.hypot(site[0] - tx, site[1] - tz) < 70, "the site is on the plain near (-702, 169): " + site[0] + ", " + site[1]);
        check(Math.hypot(site[0] - px, site[1] - pz) <= VillageSites.PORTAL_MAX + 1, "within the rings");
        check(relief[0] > 16, "more candidates refused for their relief than the former limit: " + relief[0]);
        // the hamlet seen in game at (-800, 160) is under the settlement spacing of that site: the portal village takes the room first
        check(Math.hypot(-800 - site[0], 160 - site[1]) < VillageSites.SETTLEMENT_SPACING, "the hamlet would be displaced");
        check(Math.hypot(-800 - (-598), 160 - 372) < PortalReserve.HOLD_RADIUS, "the hamlet waits for the portal");
        VillagePlanning.Outcome o = VillagePlanning.planPortal(7L, px, pz, probe, testAssets(), List.of(), List.of(), true, NO_OLD, List.of());
        check(o != null && o.plan().village(), "the portal gets its village");
        int[] at = o.sites().get(0);
        check(Math.hypot(at[0] - tx, at[1] - tz) < 70, "its village stands on the plain: " + at[0] + ", " + at[1]);
    }

    // ---- sea cells ----

    /** A coast that winds and has islands: sea east of a wavy line, an island, a lake, and a bay. */
    private static com.keepkoolz.orbishorizon.api.TerrainProbe windingCoast(long variant, long[] calls) {
        double shift = (variant % 7) * 53 + (variant % 3) * 11;
        return new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) {
                calls[0]++;
                double line = 650 + shift + 90 * Math.sin(z / (170.0 + variant % 5 * 20)) + 30 * Math.sin(z / 41.0 + variant);
                boolean sea = x >= line;
                boolean island = Math.hypot(x - (line - 300 - variant % 4 * 40), z - 400 - variant % 6 * 70) < 80;
                boolean lake = Math.hypot(x - 200, z - (700 + variant % 5 * 30)) < 60;
                return sea && !island || lake ? 100 : 120;
            }

            public String zone(int x, int z) {
                return x >= 560 + shift ? "Oceans" : "Zone1_Tier1";
            }

            public String biome(int x, int z) {
                return "";
            }
        };
    }

    /**
     * The shore candidates taken one at a time, nearest first, give the sites that computing every shore first gives, over winding coasts and
     * every cell of a row, and read fewer heights.
     */
    static void seaCellPlanningWalksOnlyTheNearestShores() {
        long lazyReads = 0, eagerReads = 0;
        int cells = 0, withSites = 0;
        for (long v = 0; v < 30; v++) {
            for (int cx = 0; cx < 2; cx++) {
                for (int cz = -1; cz < 2; cz++) {
                    long[] lazy = {0}, eager = {0};
                    List<int[]> existing = v % 3 == 0 ? List.of(new int[] {500 + cx * 1024, 300 + cz * 1024}) : List.of();
                    List<WorldStationPlanner.PlannedSite> a = WorldStationPlanner.planSeaCell(v, cx, cz, windingCoast(v, lazy), existing, false);
                    List<WorldStationPlanner.PlannedSite> b = WorldStationPlanner.planSeaCell(v, cx, cz, windingCoast(v, eager), existing, true);
                    eq(b, a);
                    lazyReads += lazy[0];
                    eagerReads += eager[0];
                    cells++;
                    if (!a.isEmpty()) {
                        withSites++;
                    }
                }
            }
        }
        check(withSites > cells / 3, "the winding coasts give stations: " + withSites + " of " + cells);
        check(lazyReads < eagerReads, "the lazy search reads less: " + lazyReads + " against " + eagerReads);
        System.out.println("sea cell planning over " + cells + " winding cells: " + lazyReads + " generator reads with the nearest shores only, " + eagerReads
                + " with every shore walked (" + withSites + " cells with stations)");
    }

    static void seaCellPlanningReadsEachColumnOnce() {
        long[] calls = {0};
        java.util.Set<Long> seen = new java.util.HashSet<>();
        com.keepkoolz.orbishorizon.api.TerrainProbe probe = new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) {
                calls[0]++;
                seen.add(((long) x << 32) | (z & 0xffffffffL));
                return x >= 700 ? 100 : 120;
            }

            public String zone(int x, int z) {
                return x >= 600 ? "Oceans" : "Zone1_Tier1";
            }

            public String biome(int x, int z) {
                return "";
            }
        };
        List<WorldStationPlanner.PlannedSite> sites = WorldStationPlanner.planSeaCell(5L, 0, 0, probe, List.of());
        check(!sites.isEmpty(), "a coast gives a station");
        eq((long) seen.size(), calls[0]);
        System.out.println("sea cell with a straight coast: " + calls[0] + " generator reads (about 78000 before the height memory, 22565 with it and every shore walked)");
        check(calls[0] < 40000, "the shore search does not read the same column again: " + calls[0]);
        // the memory gives the answers of the probe it wraps
        com.keepkoolz.orbishorizon.api.TerrainProbe memo = MemoProbe.of(probe);
        eq(MemoProbe.of(memo), memo);
        for (int x = 0; x < 50; x += 7) {
            eq(probe.height(x * 30, x), memo.height(x * 30, x));
            eq(probe.height(x * 30, x), memo.height(x * 30, x));
        }
    }

    // ---- roads ----

    static void prunerKeepsTheStreetsWhenTheSquareIsCovered() {
        PlanGrid g = new PlanGrid(30, 28);
        for (int x = 5; x < 55; x++) {
            for (int z = 28; z < 33; z++) {
                g.set(x, z, PlanGrid.STREET);
            }
        }
        // the square sits on the street and is covered by a building: no cell of it is a road
        for (int x = 28; x < 33; x++) {
            for (int z = 27; z < 34; z++) {
                g.plaza[z * g.side + x] = true;
                g.set(x, z, PlanGrid.BUILDING);
            }
        }
        int west = 30 * g.side + 8, east = 30 * g.side + 52;
        long before = java.util.stream.IntStream.range(0, g.grid.length).filter(i -> g.grid[i] == PlanGrid.STREET).count();
        RoadPruner.prune(g, new int[] {west, east});
        long after = java.util.stream.IntStream.range(0, g.grid.length).filter(i -> g.grid[i] == PlanGrid.STREET).count();
        check(after > 0, "the streets are not all erased: " + after + " of " + before + " left");
        check(g.grid[30 * g.side + 26] == PlanGrid.STREET || g.grid[30 * g.side + 34] == PlanGrid.STREET, "the street beside the square stays");
        // with a square that has road cells, the way it always worked
        PlanGrid h = new PlanGrid(30, 28);
        for (int x = 5; x < 55; x++) {
            for (int z = 28; z < 33; z++) {
                h.set(x, z, PlanGrid.STREET);
            }
        }
        for (int x = 28; x < 33; x++) {
            for (int z = 28; z < 33; z++) {
                h.plaza[z * h.side + x] = true;
            }
        }
        long whole = java.util.stream.IntStream.range(0, h.grid.length).filter(i -> h.grid[i] == PlanGrid.STREET).count();
        RoadPruner.prune(h, new int[] {west, east});
        long kept = java.util.stream.IntStream.range(0, h.grid.length).filter(i -> h.grid[i] == PlanGrid.STREET).count();
        check(kept * 10 >= whole * 9 && h.grid[30 * h.side + 20] == PlanGrid.STREET && h.grid[30 * h.side + 40] == PlanGrid.STREET, "a square with road cells still keeps the way between the targets: " + kept + " of " + whole);
    }

    // ---- clearance of a hamlet from the stations ----

    private static VillagePlan boxPlan(int x0, int z0, int x1, int z1) {
        VillagePlan.Placed b = new VillagePlan.Placed("house", "p", x0, z0, Rotation.None, x0, z0, x0, x1, z0, z1);
        int m = VillagePlan.MARGIN;
        return new VillagePlan(false, List.of(b), List.of(new VillagePlan.RoadCell(x1 + 3, z0, "lane")), x0 - m, x1 + 3 + m, z0 - m, z1 + m);
    }

    static void stationClearanceRule() {
        StationClearance.Station s = new StationClearance.Station(0, 0, 14);
        check(!StationClearance.clear(30, 40, 0, 10, s), "30 blocks from the position is too close");
        check(StationClearance.clear(40, 50, 0, 10, s), "40 blocks from the position and 26 from the structure keeps the room");
        check(StationClearance.clear(30, 40, 30, 40, s), "a box 42 blocks away on the diagonal keeps the room");
        StationClearance.Station wide = new StationClearance.Station(0, 0, 60);
        check(!StationClearance.clear(45, 55, 0, 10, wide), "inside the gap of a wide structure, though 45 from its position");
        check(StationClearance.clear(75, 85, 0, 10, wide), "15 from a wide structure");
    }

    static void stationClearanceOfPlan() {
        VillagePlan plan = boxPlan(100, 0, 110, 8);
        check(StationClearance.clear(plan, List.of()), "no station");
        check(!StationClearance.clear(plan, List.of(new StationClearance.Station(140, 0, 10))), "a footprint reach (9) and the road within 40 blocks");
        check(StationClearance.clear(plan, List.of(new StationClearance.Station(200, 0, 10))), "far");
    }

    private static boolean planTouchesClearance(VillagePlan plan, int sx, int sz, int half) {
        int reach = PlotGround.REACH;
        for (VillagePlan.Placed b : plan.buildings()) {
            for (int x = b.minX() - reach; x <= b.maxX() + reach; x++) {
                for (int z = b.minZ() - reach; z <= b.maxZ() + reach; z++) {
                    if (tooClose(x, z, sx, sz, half)) return true;
                }
            }
        }
        for (VillagePlan.RoadCell c : plan.roads()) {
            if (tooClose(c.x(), c.z(), sx, sz, half)) return true;
            if (tooClose(c.x() - reach, c.z() - reach, sx, sz, half) || tooClose(c.x() + reach, c.z() + reach, sx, sz, half)
                    || tooClose(c.x() - reach, c.z() + reach, sx, sz, half) || tooClose(c.x() + reach, c.z() - reach, sx, sz, half)) return true;
        }
        return false;
    }

    private static boolean tooClose(int x, int z, int sx, int sz, int half) {
        return Math.hypot(x - sx, z - sz) < StationClearance.POSITION
                || Math.max(Math.max(sx - half - x, x - (sx + half)), Math.max(sz - half - z, z - (sz + half))) < StationClearance.FOOTPRINT;
    }

    static void hamletNextToStationKeepsItsClearance() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int half = StationClearance.half(com.keepkoolz.orbishorizon.api.StationKinds.AIR);
        int hamlets = 0, moved = 0;
        for (long seed = 1; seed <= 200; seed++) {
            if (VillagePlanning.drawsVillage(seed, 0, 0)) {
                continue;
            }
            var probe = biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
            VillagePlanning.Outcome free = VillagePlanning.planCell(seed, 0, 0, probe, assets, List.of(), List.of(), true);
            if (free.kind() != GeneratedVillages.Kind.HAMLET) {
                continue;
            }
            int[] site = free.sites().get(0);
            for (int[] station : new int[][] {{site[0] + 45, site[1]}, {site[0], site[1] - 30}, {site[0] - 20, site[1] + 20}}) {
                VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, probe, assets, List.of(station), List.of(), true);
                if (o.kind() == GeneratedVillages.Kind.HAMLET) {
                    hamlets++;
                    check(!planTouchesClearance(o.plan(), station[0], station[1], half), "seed " + seed + ": a hamlet cell within the clearance of the station");
                    moved += o.sites().get(0)[0] != site[0] || o.sites().get(0)[1] != site[1] ? 1 : 0;
                    for (int[] s : o.sites()) {
                        check(Math.hypot(s[0] - station[0], s[1] - station[1]) >= StationClearance.POSITION, "a site within 40 blocks of the station is kept");
                    }
                }
                VillagePlanning.Outcome sea = VillagePlanning.planCell(seed, 0, 0, probe, assets, List.of(), List.of(), true, (cx, cz) -> false, List.of(station));
                if (sea.kind() == GeneratedVillages.Kind.HAMLET) {
                    check(!planTouchesClearance(sea.plan(), station[0], station[1], StationClearance.half(com.keepkoolz.orbishorizon.api.StationKinds.BOAT)),
                            "seed " + seed + ": a hamlet cell within the clearance of the sea station");
                }
            }
        }
        check(hamlets > 50 && moved > 10, "hamlets next to a station: " + hamlets + ", moved to another site: " + moved);
    }

    static void hamletMayStandSixtyToAHundredBlocksFromAStation() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int kept = 0, total = 0;
        for (long seed = 1; seed <= 200; seed++) {
            if (VillagePlanning.drawsVillage(seed, 0, 0)) {
                continue;
            }
            var probe = biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
            VillagePlanning.Outcome free = VillagePlanning.planCell(seed, 0, 0, probe, assets, List.of(), List.of(), true);
            if (free.kind() != GeneratedVillages.Kind.HAMLET) {
                continue;
            }
            int[] site = free.sites().get(0);
            for (int d : new int[] {60, 80, 100}) {
                total++;
                VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, probe, assets, List.of(new int[] {site[0] + d, site[1]}), List.of(), true);
                if (o.kind() == GeneratedVillages.Kind.HAMLET && o.sites().get(0)[0] == site[0] && o.sites().get(0)[1] == site[1]) {
                    kept++;
                }
            }
        }
        System.out.println("hamlets planned at their own site with a station at 60 to 100 blocks: " + kept + " of " + total);
        check(total > 100 && kept * 2 > total, "a hamlet may stand at 60 to 100 blocks from a station: " + kept + " of " + total);
    }

    static void hamletTreesStayInTheBand() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        VillageTrees.Catalog catalog = new VillageTrees.Catalog(40, 12, List.of(new VillageTrees.Group(Set.of("Plains_Shire"), List.of("T"))));
        Map<String, VillageTrees.Template> templates = Map.of("T", new VillageTrees.Template("T", 2, 0, 6));
        int trees = 0;
        for (long seed = 1; seed <= 100; seed++) {
            if (VillagePlanning.drawsVillage(seed, 0, 0)) {
                continue;
            }
            VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), assets, List.of(), List.of(), true);
            if (o.kind() != GeneratedVillages.Kind.HAMLET) {
                continue;
            }
            Set<Long> band = VillageTrees.band(o.plan().buildings(), o.plan().roads());
            for (VillageTrees.Tree t : VillageTrees.plan(o.plan(), null, o.plan().roads(), seed, "Plains_Shire", catalog, templates)) {
                trees++;
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        check(band.contains(PathPainter.key(t.x() + dx, t.z() + dz)), "a tree of a hamlet reaches past the band");
                    }
                }
            }
        }
        check(trees > 20, "hamlet trees checked: " + trees);
    }

    // ---- villages first: stationless villages, hamlet fallback, portal villages, stations after settlements ----

    private static boolean hasStationBuilding(VillagePlan p) {
        return p.buildings().stream().anyMatch(b -> b.type().equals("station"));
    }

    private static com.keepkoolz.orbishorizon.api.TerrainProbe plains() {
        return biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
    }

    /** Plains on a gentle slope: a disc of the village radius is too uneven, a disc of the hamlet radius is not. */
    private static com.keepkoolz.orbishorizon.api.TerrainProbe slope(double perBlock) {
        return biomeProbe(x -> "Plains_Shire", (x, z) -> 120 + (int) Math.floor(x * perBlock));
    }

    static void villageNextToAStationHasNoStationAndKeepsTheClearance() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int served = 0, own = 0;
        for (long seed = 1; seed <= 150; seed++) {
            if (!VillagePlanning.drawsVillage(seed, 0, 0)) {
                continue;
            }
            VillagePlanning.Outcome free = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(), List.of(), true);
            if (free.kind() != GeneratedVillages.Kind.VILLAGE) {
                continue;
            }
            check(free.serving() == null && hasStationBuilding(free.plan()), "seed " + seed + ": a village far from stations builds its own");
            own++;
            int[] site = free.sites().get(0);
            for (int[] station : new int[][] {{site[0] + 300, site[1]}, {site[0] - 100, site[1] + 600}, {site[0] + 70, site[1] - 20}}) {
                VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(station), List.of(), true);
                if (o.kind() != GeneratedVillages.Kind.VILLAGE) {
                    continue;
                }
                if (o.serving() == null) {
                    // moved to a site out of the station's reach: it builds its own
                    int[] building = VillagePlanning.stationOf(o.plan());
                    check(building != null && Math.hypot(building[0] - station[0], building[1] - station[1]) >= WorldStationPlanner.BALLOON_SPACING,
                            "seed " + seed + ": a village whose station building is out of reach of a station builds its own");
                    continue;
                }
                served++;
                check(o.serving()[0] == station[0] && o.serving()[1] == station[1], "seed " + seed + ": the station serves the village");
                check(o.plan().village() && !hasStationBuilding(o.plan()), "seed " + seed + ": a village layout without station");
                check(StationClearance.clear(o.plan(), StationClearance.of(List.of(station), List.of())), "seed " + seed + ": the clearance of the station");
                for (int[] sc : o.sites()) {
                    check(Math.hypot(sc[0] - station[0], sc[1] - station[1]) >= StationClearance.POSITION, "a site within 40 blocks of the station");
                }
            }
        }
        check(own > 20 && served > 40, "villages with their own station " + own + ", served by a station " + served);
    }

    static void villageKeepsFourHundredBlocksFromVillagesAndHamlets() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int checked = 0;
        for (long seed = 1; seed <= 100; seed++) {
            if (!VillagePlanning.drawsVillage(seed, 0, 0)) {
                continue;
            }
            VillagePlanning.Outcome free = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(), List.of(), true);
            int[] site = free.sites().get(0);
            int[] other = {site[0] + 300, site[1]};
            VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(), List.of(other), true);
            for (int[] sc : o.sites()) {
                check(Math.hypot(sc[0] - other[0], sc[1] - other[1]) >= VillageSites.SETTLEMENT_SPACING, "a site within 400 blocks of another village");
                checked++;
            }
        }
        check(checked > 20, "sites checked " + checked);
    }

    static void villageDrawWithoutSiteTriesAHamletBeforeALoneStation() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int fallback = 0, drawnHamlet = 0;
        for (long seed = 1; seed <= 150; seed++) {
            boolean drawsVillage = VillagePlanning.drawsVillage(seed, 0, 0);
            VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, slope(0.065), assets, List.of(), List.of(), true);
            if (o.kind() == null) {
                // no hamlet site either (the slope leaves few flat discs): a lone station, never a village
                check(o.plan() == null, "seed " + seed + ": nothing planned without a kind");
                continue;
            }
            check(o.kind() == GeneratedVillages.Kind.HAMLET && o.plan() != null && !o.plan().village(), "seed " + seed + ": a hamlet on the slope, kind " + o.kind());
            check(o.serving() == null, "a hamlet is served by nobody");
            check(o.fallback() == drawsVillage, "seed " + seed + ": the hamlet is a fallback only when the cell drew a village");
            if (drawsVillage) {
                fallback++;
            } else {
                drawnHamlet++;
            }
        }
        check(fallback > 30 && drawnHamlet > 15, "fallback hamlets " + fallback + ", drawn hamlets " + drawnHamlet);
    }

    static void landCellFallsBackToALoneStationLast() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int stations = 0;
        for (long seed = 1; seed <= 60; seed++) {
            // too uneven for a village or a hamlet, flat enough for a station
            VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, slope(0.09), assets, List.of(), List.of(), true);
            check(o.kind() == null && o.plan() == null, "seed " + seed + ": neither a village nor a hamlet");
            if (o.station() != null) {
                stations++;
            }
        }
        check(stations > 30, "lone stations " + stations);
    }

    static void villagePlanningIsDeterministicWithStations() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        for (long seed = 1; seed <= 40; seed++) {
            for (List<int[]> air : List.of(List.<int[]>of(), List.of(new int[] {800, 900}))) {
                VillagePlanning.Outcome a = VillagePlanning.planCell(seed, 0, 0, plains(), assets, air, List.of(), true);
                VillagePlanning.Outcome b = VillagePlanning.planCell(seed, 0, 0, plains(), assets, air, List.of(), true);
                eq(a.kind(), b.kind());
                eq(a.plan(), b.plan());
                eq(a.fallback(), b.fallback());
                eq(java.util.Arrays.toString(a.serving()), java.util.Arrays.toString(b.serving()));
                eq(a.sites().stream().map(java.util.Arrays::toString).toList(), b.sites().stream().map(java.util.Arrays::toString).toList());
            }
        }
    }

    static void stationlessVillageSurvivesResumeAndRegister() throws Exception {
        // the verdict of the plots: a village planned without station is never turned into a hamlet for lacking one
        eq(VillageBuilder.Verdict.KEEP, VillageBuilder.verdict(false, false, 5, false));
        eq(VillageBuilder.Verdict.REFUSE, VillageBuilder.verdict(false, false, VillageBuilder.MIN_BUILDINGS - 1, false));
        // a village that planned its own station and loses the plot still becomes a hamlet
        eq(VillageBuilder.Verdict.HAMLET, VillageBuilder.verdict(true, true, 5, false));
        eq(VillageBuilder.Verdict.HAMLET, VillageBuilder.verdict(true, false, 5, false));
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Kind v = GeneratedVillages.Kind.VILLAGE;
        GeneratedVillages.Entry served = r.add("w", 0, 0, 5L, v, List.of(new int[] {100, 100}), null, null, new int[] {400, 100}, null, false);
        GeneratedVillages.Entry own = r.add("w", 1, 0, 5L, v, List.of(new int[] {2000, 100}));
        GeneratedVillages.Entry hamlet = r.add("w", 2, 0, 5L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {4000, 100}));
        check(!GeneratedVillages.ownStation(served) && GeneratedVillages.ownStation(own) && !GeneratedVillages.ownStation(hamlet), "who builds a station");
        // survey: a stationless village keeps its kind, a village without served station and without kept station becomes a hamlet
        eq(v, VillageBuilder.kindFor(served.kind, false || served.serving != null));
        eq(GeneratedVillages.Kind.HAMLET, VillageBuilder.kindFor(own.kind, false || own.serving != null));
        // the registry keeps the serving station through a save and a load
        r.load(tmp);
        GeneratedVillages.Entry back = r.entries("w").get(0);
        check(back.serving != null && back.serving[0] == 400 && back.serving[1] == 100, "serving station read back");
        check(r.entries("w").get(1).serving == null && r.entries("w").get(1).portal == null, "own station village read back");
        check(!GeneratedVillages.ownStation(back), "still stationless after a load");
        // only the villages with a station of their own count as stations for the spacing of the stations
        eq(0, r.positions("w", true).size());
        r.setStation(r.entries("w").get(1), new int[] {2010, 110});
        eq(1, r.positions("w", true).size());
        eq(2010, r.positions("w", true).get(0)[0]);
        eq(3, r.positions("w", false).size());
        // settlements: the hamlet and the stationless village
        eq(2, r.settlements("w").size());
        // a revival or a move keeps the entry stationless only through a new plan: the serving station is forgotten until then
        r.abandon(back, GeneratedVillages.Reason.OLD_TERRAIN);
        List<GeneratedVillages.Entry> revived = GenerationListener.reviveVillages(r, r.entries("w"), List.of(new int[] {400, 100}));
        eq(List.of(back), revived);
        check(back.serving == null && back.state == GeneratedVillages.State.PLANNED, "revived entry waits for its plan");
        // a village next to a station is not turned away by the spacing
        check(VillagePlanning.keepsSpacing(new int[] {100, 100}, List.of(new int[] {400, 100}), List.of()), "a station 300 blocks away serves, it does not forbid");
    }

    static void portalAndFallbackEntriesPersist() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Entry p = r.add("w", 3, -1, 77L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {10, 20}, new int[] {30, 40}), null, null, null,
                new int[] {-5, 9}, false);
        GeneratedVillages.Entry f = r.add("w", 0, 0, 9L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {1, 2}), null, null, null, null, true);
        r.load(tmp);
        GeneratedVillages.Entry a = r.entries("w").get(0), b = r.entries("w").get(1);
        check(a.portal != null && a.portal[0] == -5 && a.portal[1] == 9 && !a.fallback, "portal read back");
        check(b.portal == null && b.fallback, "fallback read back");
        // a portal village always plans the village layout and is never drawn as a hamlet
        check(GeneratedVillages.plansVillage(a), "portal village layout");
        eq(GeneratedVillages.Kind.VILLAGE, GeneratedVillages.drawnKind(a));
        // the fallback hamlet keeps the hamlet layout and kind on every site and revival
        check(!GeneratedVillages.plansVillage(b), "hamlet layout");
        eq(GeneratedVillages.Kind.HAMLET, GeneratedVillages.drawnKind(b));
        r.advance(a);
        eq(GeneratedVillages.Kind.VILLAGE, a.kind);
        eq(1, a.active);
    }

    private static final com.keepkoolz.orbishorizon.worldgen.VillagePlanning.ChunkKnowledge NO_OLD = (cx, cz) -> false;

    static void portalGetsAVillageOnAPlain() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int villages = 0;
        for (long seed = 1; seed <= 20; seed++) {
            for (int[] portal : new int[][] {{0, 0}, {37, -80}, {-500, 300}}) {
                VillagePlanning.Outcome o = VillagePlanning.planPortal(seed, portal[0], portal[1], plains(), assets, List.of(), List.of(), true, NO_OLD, List.of());
                check(o != null, "seed " + seed + ": a village around the portal on a plain");
                villages++;
                eq(GeneratedVillages.Kind.VILLAGE, o.kind());
                check(o.plan().village() && hasStationBuilding(o.plan()) && o.serving() == null && o.station() == null, "its own station");
                int[] site = o.sites().get(0);
                double d = Math.hypot(site[0] - portal[0], site[1] - portal[1]);
                check(d >= VillageSites.PORTAL_MIN - 1 && d <= VillageSites.PORTAL_MAX, "centre between 60 and 250 blocks of the portal: " + d);
                int h = WorldStationPlanner.PORTAL_HALF;
                check(StationClearance.avoids(o.plan(), portal[0] - h, portal[0] + h, portal[1] - h, portal[1] + h), "the layout never touches the portal square");
                VillagePlanning.Outcome again = VillagePlanning.planPortal(seed, portal[0], portal[1], plains(), assets, List.of(), List.of(), true, NO_OLD, List.of());
                eq(o.plan(), again.plan());
                eq(o.sites().stream().map(java.util.Arrays::toString).toList(), again.sites().stream().map(java.util.Arrays::toString).toList());
            }
        }
        check(villages == 60, "villages " + villages);
    }

    static void templePlainsAreAVillageBiomeWithTemperateStyles() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        check(c.biomes().contains("Plains_Temple"), "Plains_Temple is permitted");
        eq(c.stylesFor("Plains_Birch").get("street").outline(), c.stylesFor("Plains_Temple").get("street").outline());
        eq(List.of("Soil_Grass_Deep", "Soil_Grass"), c.stylesFor("Plains_Temple").get("street").outline());
        eq("Plains_Temple", VillageSites.biomeName("Tile.Plains_Temple"));
        // the portal search accepts a plain made of that biome alone
        var probe = biomeProbe(x -> "Tile.Plains_Temple", (x, z) -> 120);
        check(!VillageSites.findAroundPortal(0, 0, probe, c.biomes(), VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null).isEmpty(),
                "portal sites on Plains_Temple");
    }

    /** The candidates of a portal search, read through the refusals of a probe that forbids every biome. */
    private static List<int[]> portalCandidates(int portalX, int portalZ) {
        List<int[]> seen = new java.util.ArrayList<>();
        VillageSites.findAroundPortal(portalX, portalZ, biomeProbe(x -> "Forest_Fir", (x, z) -> 120), Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS,
                List.of(), List.of(), (x, z, why) -> seen.add(new int[] {x, z}));
        return seen;
    }

    static void portalCandidatesReachTwoHundredFiftyBlocksNearestFirst() {
        List<int[]> a = portalCandidates(37, -80);
        check(a.size() > 200 && a.size() <= VillageSites.MAX_PORTAL_BIOME_TRIED, "candidates " + a.size());
        double last = 0, farthest = 0;
        int h = WorldStationPlanner.PORTAL_HALF;
        for (int[] c : a) {
            int dx = c[0] - 37, dz = c[1] + 80;
            double d = Math.hypot(dx, dz);
            check(d >= VillageSites.PORTAL_MIN - 1 && d <= VillageSites.PORTAL_MAX + 1, "candidate between 60 and 250 blocks: " + d);
            check(d + 1e-9 >= last - 1, "nearest first: " + d + " after " + last);
            last = Math.max(last, d);
            farthest = Math.max(farthest, d);
            check(Math.abs(dx) > h && Math.abs(dz) > h || Math.max(Math.abs(dx), Math.abs(dz)) > 2 * h, "never on the portal square");
        }
        check(farthest >= 235, "the search reaches the outer ring: " + farthest);
        // deterministic, and the same shape around any portal
        eq(a.stream().map(java.util.Arrays::toString).toList(), portalCandidates(37, -80).stream().map(java.util.Arrays::toString).toList());
        List<int[]> origin = portalCandidates(0, 0);
        for (int i = 0; i < origin.size(); i++) {
            eq(origin.get(i)[0] + 37, a.get(i)[0]);
            eq(origin.get(i)[1] - 80, a.get(i)[1]);
        }
    }

    static void portalVillageIsFoundBeyondTwoHundredBlocks() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int found = 0;
        for (long seed = 1; seed <= 10; seed++) {
            // the only permitted ground starts 120 blocks east, so that no village disc fits before 200 blocks
            var probe = biomeProbe(x -> x >= 120 ? "Plains_Shire" : "Forest_Swamp", (x, z) -> 120);
            VillagePlanning.Outcome o = VillagePlanning.planPortal(seed, 0, 0, probe, assets, List.of(), List.of(), true, NO_OLD, List.of());
            check(o != null, "seed " + seed + ": a village on the far plain");
            int[] site = o.sites().get(0);
            check(site[0] >= 200 && Math.hypot(site[0], site[1]) <= VillageSites.PORTAL_MAX, "site " + site[0] + ", " + site[1]);
            found++;
        }
        eq(10, found);
    }

    static void portalSearchStaysWithinItsBudget() {
        int[] biomeReads = {0}, heightReads = {0};
        var probe = new com.keepkoolz.orbishorizon.api.TerrainProbe() {
            public int height(int x, int z) { heightReads[0]++; return 100 + (x / 4 + z / 4) % 40; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { biomeReads[0]++; return "Plains_Shire"; }
        };
        check(VillageSites.findAroundPortal(0, 0, probe, Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of(), List.of(), null).isEmpty(), "no flat site");
        check(biomeReads[0] <= VillageSites.MAX_PORTAL_BIOME_TRIED * 9, "biome reads " + biomeReads[0]);
        int disc = (2 * (VillageSites.VILLAGE_RADIUS + 8) / VillageSites.VILLAGE_FLAT_STEP + 1);
        check(heightReads[0] <= VillageSites.MAX_PORTAL_FLAT_TRIED * disc * disc, "height reads " + heightReads[0]);
    }

    /** The pad of the shipped prefabs: every column of the box without a ground-layer block keeps a solid surface block at the pad level. */
    static void barePadColumnsKeepTheSurface() throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        Map<String, String> files = Map.of("Test/station", "Station", "Test/inn", "Inn", "Test/bakery", "Bakery", "Test/house_small", "House_Small", "Test/house_medium", "House_Medium");
        Map<String, List<int[]>> cells = new java.util.HashMap<>();
        for (Map.Entry<String, String> f : files.entrySet()) {
            org.bson.BsonDocument doc = org.bson.BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Prefabs/Village/" + f.getValue() + "/" + f.getValue() + "_001.prefab.json")));
            List<int[]> list = new java.util.ArrayList<>();
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                org.bson.BsonDocument d = v.asDocument();
                list.add(new int[] {d.getInt32("x").getValue(), d.getInt32("y").getValue(), d.getInt32("z").getValue()});
            }
            cells.put(f.getKey(), list);
        }
        int bareColumns = 0, repaired = 0, apronOnBare = 0, kinds = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (long seed = 0; seed < 40; seed++) {
            VillagePlan p = VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768, 768, seed % 3 != 0, "Zone1_Tier1", shippedCatalogWithTestVariants(), m);
            if (p == null) {
                continue;
            }
            for (VillagePlan.Placed b : p.buildings()) {
                BuildingTemplate t = m.get(b.prefab());
                if (!cells.containsKey(b.prefab())) {
                    continue;
                }
                seen.add(b.prefab());
                PathPainter.ColumnView natural = columns((x, z) -> 120);
                PlotGround.Work w = PlotGround.plan(b, t, natural, PlotGround.Site.of(footprintsOf(b)));
                if (w == null) {
                    continue;
                }
                int ground = w.groundY();
                // the world cells the paste writes, and the columns that have a block on their ground layer
                Set<Long> covered = new java.util.HashSet<>();
                java.util.Map<String, String> pasted = new java.util.HashMap<>();
                for (int[] c : cells.get(b.prefab())) {
                    org.joml.Vector3i at = b.rotation().rotateYaw(new org.joml.Vector3i(c[0], c[1], c[2]), new org.joml.Vector3i()).add(b.originX(), ground + 1, b.originZ());
                    pasted.put(at.x + "," + at.y + "," + at.z, "Rock_Stone");
                    if (c[1] == -1) {
                        covered.add(PathPainter.key(at.x, at.z));
                    }
                }
                Set<Long> bare = t.bareColumns(b.rotation(), b.originX(), b.originZ());
                Set<Long> expected = new java.util.HashSet<>();
                for (int x = b.minX(); x <= b.maxX(); x++) {
                    for (int z = b.minZ(); z <= b.maxZ(); z++) {
                        if (!covered.contains(PathPainter.key(x, z))) {
                            expected.add(PathPainter.key(x, z));
                        }
                    }
                }
                eq(expected, bare);
                bareColumns += bare.size();
                // the pad of the bare columns was lost, whatever the cause: the repair gives it back and nothing else
                PathPainter.ColumnView lost = new PathPainter.ColumnView() {
                    public int surfaceY(int x, int z) { return bare.contains(PathPainter.key(x, z)) ? ground - 1 : ground; }

                    public String blockAt(int x, int y, int z) {
                        String id = pasted.get(x + "," + y + "," + z);
                        if (id != null) {
                            return id;
                        }
                        if (bare.contains(PathPainter.key(x, z))) {
                            return y <= ground - 1 && y > 0 ? "Soil_Dirt" : "Empty";
                        }
                        return y <= ground && y > 0 ? "Soil_Grass" : "Empty";
                    }
                };
                List<PathPainter.BlockWrite> fix = PadRepair.plan(b, bare, ground, lost);
                PathPainter.ColumnView after = applied(lost, fix);
                for (long k : bare) {
                    int x = (int) (k >> 32), z = (int) k;
                    check(Support.solid(after.blockAt(x, ground, z)), "pad of " + b.type() + " at " + x + "," + z + " is solid");
                    repaired++;
                }
                for (PathPainter.BlockWrite wr : fix) {
                    check(bare.contains(PathPainter.key(wr.x(), wr.z())) && wr.y() <= ground, "the repair writes only bare columns at or under the pad: " + wr);
                    check(!wr.block().equals("Empty"), "the repair writes solid blocks");
                }
                eq(List.of(), PadRepair.plan(b, bare, ground, after));
                // the apron covers the bare columns of the box like the ground around, and never a column the prefab covers
                List<PathPainter.BlockWrite> apron = Apron.plan(b, ground, after, footprintsOf(b), List.of("Soil_Gravel"), seed, false, bare);
                for (PathPainter.BlockWrite wr : apron) {
                    boolean inside = wr.x() >= b.minX() && wr.x() <= b.maxX() && wr.z() >= b.minZ() && wr.z() <= b.maxZ();
                    if (inside) {
                        check(bare.contains(PathPainter.key(wr.x(), wr.z())), "the apron stays off the covered columns");
                        apronOnBare++;
                    }
                }
            }
        }
        check(seen.size() >= 4, "the shipped buildings are placed: " + seen);
        check(bareColumns > 0 && repaired == bareColumns, "bare columns " + bareColumns);
        check(apronOnBare > 0, "the apron reaches bare columns");
        System.out.println("bare pad columns repaired: " + repaired + ", apron cells on them: " + apronOnBare + " (" + seen.size() + " prefabs)");
    }

    /** The paste writes the cells that carry only a fluid (air): their columns are in the footprint, and bare like any column without ground layer. */
    static void footprintCoversTheFluidCellsOfAPrefab() {
        String json = prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[0][]);
        String fluids = "\"fluids\": [{\"x\": 2, \"y\": 0, \"z\": -1, \"name\": \"Empty\", \"level\": 0}, {\"x\": 5, \"y\": 0, \"z\": 2, \"name\": \"Empty\", \"level\": 0}, "
                + "{\"x\": 1, \"y\": 0, \"z\": 1, \"name\": \"Empty\", \"level\": 0}], ";
        BuildingTemplate plain = PrefabAnchors.parse("p", json).template();
        BuildingTemplate wide = PrefabAnchors.parse("p", json.replace("\"blocks\": [", fluids + "\"blocks\": [")).template();
        eq(0, plain.minZ());
        eq(4, plain.maxX());
        eq(-1, wide.minZ());
        eq(5, wide.maxX());
        eq(0, wide.minX());
        eq(5, wide.maxZ());
        eq(plain.minY(), wide.minY());
        eq(plain.maxY(), wide.maxY());
        check(!wide.groundAt(2, -1) && !wide.groundAt(5, 2), "the columns of the fluid cells have no ground layer block");
        check(wide.groundAt(2, 0) && wide.groundAt(1, 1), "the columns of the blocks keep theirs");
        Set<Long> bare = wide.bareColumns(Rotation.None, 100, 200);
        check(bare.contains(PathPainter.key(102, 199)) && bare.contains(PathPainter.key(105, 202)), "the fluid columns are bare");
        check(!bare.contains(PathPainter.key(101, 201)), "a column of blocks is not bare");
    }

    /**
     * The ground along the walls of every village prefab and its mirror, after the plot, the paste (the cells with a block and the cells with
     * only a fluid, which the game writes as air), the pad repair and the apron: no column next to a wall column is below the plot level, so
     * no one-block trench runs along a wall, whatever the rotation and the slope.
     */
    static void villagePrefabsLeaveNoTrenchAlongTheirWalls() throws Exception {
        List<Path> files;
        try (var walk = Files.walk(Path.of("worldgen/Server/Prefabs/Village"))) {
            files = walk.filter(f -> f.getFileName().toString().endsWith(".prefab.json")).sorted().toList();
        }
        check(files.size() >= 10, "the shipped prefabs are found: " + files.size());
        int checked = 0, trenchesBefore = 0;
        for (Path f : files) {
            String json = Files.readString(f);
            String name = f.getFileName().toString();
            BuildingTemplate t = PrefabAnchors.parse(name, json).template();
            check(t != null, name + " parses");
            org.bson.BsonDocument doc = org.bson.BsonDocument.parse(json);
            int ax = doc.getNumber("anchorX").intValue(), ay = doc.getNumber("anchorY").intValue(), az = doc.getNumber("anchorZ").intValue();
            // the cells the paste writes, in the paste frame: the fluid-only cells as air, then the blocks (the markers are air once recorded)
            List<Object[]> cells = new java.util.ArrayList<>();
            for (org.bson.BsonValue v : doc.getArray("fluids")) {
                org.bson.BsonDocument d = v.asDocument();
                cells.add(new Object[] {d.getNumber("x").intValue() - ax, d.getNumber("y").intValue() - ay, d.getNumber("z").intValue() - az, "Empty"});
            }
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                org.bson.BsonDocument d = v.asDocument();
                String block = d.getString("name").getValue();
                // a marker is air once the building is recorded, and it may stand a block outside the footprint (the anchor): not a cell of the building
                boolean marker = block.equals(PrefabAnchors.ANCHOR_BLOCK) || block.equals(PrefabAnchors.NPC_BLOCK);
                cells.add(new Object[] {d.getNumber("x").intValue() - ax, d.getNumber("y").intValue() - ay, d.getNumber("z").intValue() - az, marker ? "Empty" : block, marker});
            }
            for (Object[] c : cells) {
                if (c.length > 4 && (Boolean) c[4]) {
                    continue;
                }
                int x = (Integer) c[0], z = (Integer) c[2];
                check(x >= t.minX() && x <= t.maxX() && z >= t.minZ() && z <= t.maxZ(), name + ": the paste writes a column outside the footprint at " + x + "," + z);
            }
            for (Rotation rot : Rotation.values()) {
                int[] box = {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
                for (int cx : new int[] {t.minX(), t.maxX()}) {
                    for (int cz : new int[] {t.minZ(), t.maxZ()}) {
                        Vector3i v = rot.rotateYaw(new Vector3i(cx, 0, cz), new Vector3i());
                        box[0] = Math.min(box[0], v.x);
                        box[1] = Math.max(box[1], v.x);
                        box[2] = Math.min(box[2], v.z);
                        box[3] = Math.max(box[3], v.z);
                    }
                }
                VillagePlan.Placed b = new VillagePlan.Placed("house", name, 1000, 2000, rot, 1000, 2000, 1000 + box[0], 1000 + box[1], 2000 + box[2], 2000 + box[3]);
                Set<Long> bare = t.bareColumns(rot, b.originX(), b.originZ());
                for (int terrain = 0; terrain < 6; terrain++) {
                    final int shape = terrain;
                    PathPainter.ColumnView natural = columns((x, z) -> switch (shape) {
                        case 1 -> 120 + Math.floorDiv(x - 1000, 3);
                        case 2 -> 120 + Math.floorDiv(z - 2000, 3);
                        case 3 -> 120 - Math.floorDiv(z - 2000, 3);
                        case 4 -> 120 - Math.floorDiv(x - 1000, 3);
                        case 5 -> 120 + Math.floorMod(x * 7 + z * 13, 3);
                        default -> 120;
                    });
                    PlotGround.Work w = PlotGround.plan(b, t, natural, PlotGround.Site.of(footprintsOf(b)));
                    if (w == null) {
                        continue;
                    }
                    int ground = w.groundY();
                    List<PathPainter.BlockWrite> paste = new java.util.ArrayList<>();
                    Set<Long> walls = new java.util.HashSet<>();
                    for (Object[] c : cells) {
                        Vector3i at = rot.rotateYaw(new Vector3i((Integer) c[0], (Integer) c[1], (Integer) c[2]), new Vector3i()).add(b.originX(), ground + 1 - t.anchor().y, b.originZ());
                        paste.add(new PathPainter.BlockWrite(at.x, at.y, at.z, (String) c[3]));
                        if ((Integer) c[1] == t.anchor().y && PrefabAnchors.blocksWalking((String) c[3]) && !GenClear.removable((String) c[3])) {
                            walls.add(PathPainter.key(at.x, at.z));
                        }
                    }
                    // the columns of a water shaft (the well) are open on purpose, deep below the plot level: not a trench
                    Set<Long> shafts = new java.util.HashSet<>();
                    for (org.bson.BsonValue v : doc.getArray("fluids")) {
                        org.bson.BsonDocument d = v.asDocument();
                        if (!d.getString("name").getValue().equals("Empty")) {
                            Vector3i at = rot.rotateYaw(new Vector3i(d.getNumber("x").intValue() - ax, 0, d.getNumber("z").intValue() - az), new Vector3i())
                                    .add(b.originX(), 0, b.originZ());
                            shafts.add(PathPainter.key(at.x, at.z));
                        }
                    }
                    PathPainter.ColumnView pasted = applied(applied(natural, w.writes()), paste);
                    List<PathPainter.BlockWrite> pad = PadRepair.plan(b, bare, ground, pasted, List.of("Soil_Gravel"), 7L);
                    PathPainter.ColumnView padded = applied(pasted, pad);
                    List<PathPainter.BlockWrite> apron = Apron.plan(b, ground, padded, footprintsOf(b), List.of("Soil_Gravel"), 7L, name.startsWith("Station"), bare);
                    PathPainter.ColumnView after = applied(padded, apron);
                    if (name.startsWith("Well")) {
                        // the pad and the apron never cover the mouth of the shaft, and the water is still there below it
                        eq(4, shafts.size());
                        for (long k : shafts) {
                            int x = (int) (k >> 32), z = (int) k;
                            String mouth = after.blockAt(x, ground, z);
                            check(mouth == null || mouth.equals("Empty") || mouth.startsWith("Deco_"), name + " " + rot + " terrain " + shape + ": the shaft is covered by " + mouth);
                        }
                    }
                    for (long k : walls) {
                        int x = (int) (k >> 32), z = (int) k;
                        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            long nk = PathPainter.key(x + d[0], z + d[1]);
                            if (walls.contains(nk) || shafts.contains(nk) && name.startsWith("Well")) {
                                continue;
                            }
                            check(after.surfaceY(x + d[0], z + d[1]) >= ground, name + " " + rot + " terrain " + shape + ": a column next to a wall at " + (x + d[0]) + "," + (z + d[1])
                                    + " is at " + after.surfaceY(x + d[0], z + d[1]) + ", the plot level is " + ground);
                            checked++;
                        }
                    }
                    // before the repair, the same ground has a trench next to a wall when the paste cleared a column of the footprint without a ground layer block
                    for (long k : walls) {
                        int x = (int) (k >> 32), z = (int) k;
                        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            if (!walls.contains(PathPainter.key(x + d[0], z + d[1])) && !shafts.contains(PathPainter.key(x + d[0], z + d[1])) && pasted.surfaceY(x + d[0], z + d[1]) < ground) {
                                trenchesBefore++;
                            }
                        }
                    }
                }
            }
        }
        check(checked > 1000, "columns next to the walls are checked: " + checked);
        check(trenchesBefore > 0, "the paste alone leaves bare columns next to walls, which the repair fills");
        System.out.println("wall-adjacent columns checked on " + files.size() + " prefabs: " + checked + " (" + trenchesBefore + " were below the plot level after the paste alone)");
    }

    /** Time of one portal plan on a plain and on a plain that starts 200 blocks from the portal, printed for the record. */
    static void portalPlanTime() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        for (String scenario : List.of("plain", "plain beyond 200 blocks")) {
            boolean far = scenario.startsWith("plain beyond");
            long total = 0, worst = 0;
            int runs = 0;
            for (long seed = 1; seed <= 6; seed++) {
                var probe = far ? biomeProbe(x -> x >= 120 ? "Plains_Shire" : "Forest_Swamp", (x, z) -> 120) : plains();
                long t0 = System.nanoTime();
                VillagePlanning.planPortal(seed, 0, 0, probe, assets, List.of(), List.of(), true, NO_OLD, List.of());
                long ms = (System.nanoTime() - t0) / 1_000_000;
                total += ms;
                worst = Math.max(worst, ms);
                runs++;
            }
            System.out.println("portal plan, " + scenario + ": mean " + total / runs + " ms, worst " + worst + " ms over " + runs);
        }
    }

    static void portalWithoutASiteKeepsTheLoneStation() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        // too uneven for a village disc, flat enough for a station
        check(VillagePlanning.planPortal(3L, 0, 0, slope(0.07), assets, List.of(), List.of(), true, NO_OLD, List.of()) == null, "no village site");
        check(WorldStationPlanner.planPortal(0, 0, slope(0.07), List.of()) != null, "a lone station is still planned");
        // forest all around: no biome for a village
        check(VillagePlanning.planPortal(3L, 0, 0, biomeProbe(x -> "Forest_Swamp", (x, z) -> 120), assets, List.of(), List.of(), true, NO_OLD, List.of()) == null, "no biome");
        // villages off, or a station already at the portal
        check(VillagePlanning.planPortal(3L, 0, 0, plains(), assets, List.of(), List.of(), false, NO_OLD, List.of()) == null, "villages off");
        check(VillagePlanning.planPortal(3L, 0, 0, plains(), assets, List.of(new int[] {800, 0}), List.of(), true, NO_OLD, List.of()) == null,
                "a station within the portal rule");
    }

    static void portalVillageKeepsItsSpacing() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int checked = 0;
        for (long seed = 1; seed <= 15; seed++) {
            int[] station = {1000, 0}, village = {0, -450};
            VillagePlanning.Outcome o = VillagePlanning.planPortal(seed, 0, 0, plains(), assets, List.of(station), List.of(village), true, NO_OLD, List.of());
            if (o == null) {
                continue;
            }
            int[] at = VillagePlanning.stationOf(o.plan());
            check(at != null && Math.hypot(at[0] - station[0], at[1] - station[1]) >= WorldStationPlanner.BALLOON_SPACING, "the station building is 900 blocks from the station");
            for (int[] s : o.sites()) {
                check(Math.hypot(s[0] - village[0], s[1] - village[1]) >= VillageSites.SETTLEMENT_SPACING, "400 blocks from the village");
                checked++;
            }
        }
        check(checked > 5, "portal village sites checked " + checked);
    }

    static void landCellKeepsPortalVillageSpacing() throws Exception {
        // a land cell next to a village planned for a portal sees it as a village (400 blocks) with a station (900 blocks on the building)
        VillageAssets.Loaded assets = testAssets();
        VillagePlanning.Outcome portal = VillagePlanning.planPortal(5L, 0, 0, plains(), assets, List.of(), List.of(), true, NO_OLD, List.of());
        check(portal != null, "portal village");
        int[] at = portal.sites().get(0), station = VillagePlanning.stationOf(portal.plan());
        for (long seed = 1; seed <= 40; seed++) {
            VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(station), List.of(at), true);
            for (int[] s : o.sites()) {
                check(Math.hypot(s[0] - at[0], s[1] - at[1]) >= VillageSites.SETTLEMENT_SPACING, "a land village 400 blocks from the portal village");
            }
            if (o.kind() == GeneratedVillages.Kind.VILLAGE && o.serving() == null) {
                int[] own = VillagePlanning.stationOf(o.plan());
                check(own != null && Math.hypot(own[0] - station[0], own[1] - station[1]) >= WorldStationPlanner.BALLOON_SPACING,
                        "an own station 900 blocks from the portal station");
            }
        }
    }

    static void settlementsFourHundredBlocksApartAreBothPlanned() throws Exception {
        check(VillagePlanning.keepsSpacing(new int[] {450, 0}, List.of(), List.of(new int[] {0, 0})), "450 blocks apart");
        check(!VillagePlanning.keepsSpacing(new int[] {350, 0}, List.of(), List.of(new int[] {0, 0})), "350 blocks apart");
        List<int[]> free = VillageSites.find(1L, 0, 0, plains(), Set.of("Plains_Shire"), VillageSites.HAMLET_RADIUS, List.of());
        check(!free.isEmpty(), "sites found");
        int[] main = free.get(0);
        List<int[]> at450 = VillageSites.find(1L, 0, 0, plains(), Set.of("Plains_Shire"), VillageSites.HAMLET_RADIUS, List.of(new int[] {main[0] + 450, main[1]}));
        check(!at450.isEmpty() && at450.get(0)[0] == main[0] && at450.get(0)[1] == main[1], "the main site is kept next to a settlement 450 blocks away");
        List<int[]> at350 = VillageSites.find(1L, 0, 0, plains(), Set.of("Plains_Shire"), VillageSites.HAMLET_RADIUS, List.of(new int[] {main[0] + 350, main[1]}));
        for (int[] p : at350) {
            check(Math.hypot(p[0] - main[0] - 350, p[1] - main[1]) >= VillageSites.SETTLEMENT_SPACING, "a site 350 blocks from the settlement moves away");
        }
        // a stationless village or a hamlet counts for the spacing like a village
        VillageAssets.Loaded assets = testAssets();
        for (long seed = 1; seed <= 20; seed++) {
            VillagePlanning.Outcome first = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(), List.of(), true);
            if (first.kind() == null) {
                continue;
            }
            int[] a = first.sites().get(0);
            VillagePlanning.Outcome second = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(), List.of(new int[] {a[0] + 350, a[1]}), true);
            for (int[] s : second.sites()) {
                check(Math.hypot(s[0] - a[0] - 350, s[1] - a[1]) >= VillageSites.SETTLEMENT_SPACING, "seed " + seed + ": the second settlement moves");
            }
        }
    }

    static void villageStationIsMeasuredOnItsBuilding() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int own = 0, served = 0;
        for (long seed = 1; seed <= 120; seed++) {
            VillagePlanning.Outcome free = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(), List.of(), true);
            if (free.kind() != GeneratedVillages.Kind.VILLAGE || free.serving() != null) {
                continue;
            }
            int[] c = free.sites().get(0), sp = VillagePlanning.stationOf(free.plan());
            double d = Math.hypot(sp[0] - c[0], sp[1] - c[1]);
            if (d < 60) {
                continue;
            }
            double ux = (c[0] - sp[0]) / d, uz = (c[1] - sp[1]) / d;
            String zone = plains().zone(c[0], c[1]);
            // a station 950 blocks from the building, on the side of the centre: 850 or so from the centre
            int[] far = {(int) Math.round(sp[0] + ux * 950), (int) Math.round(sp[1] + uz * 950)};
            check(Math.hypot(far[0] - c[0], far[1] - c[1]) < WorldStationPlanner.BALLOON_SPACING, "the centre is within 900 blocks of the station");
            VillagePlanning.Sited keeps = VillagePlanning.planVillageSite(seed, 0, 0, c, true, zone, assets.catalog(), assets.templates(), List.of(far));
            check(keeps != null && keeps.serving() == null && hasStationBuilding(keeps.plan()), "seed " + seed + ": the village keeps its station");
            own++;
            // a station 850 blocks from the building: the village is served
            int[] near = {(int) Math.round(sp[0] + ux * 850), (int) Math.round(sp[1] + uz * 850)};
            VillagePlanning.Sited goes = VillagePlanning.planVillageSite(seed, 0, 0, c, true, zone, assets.catalog(), assets.templates(), List.of(near));
            check(goes != null && goes.serving() != null && goes.serving()[0] == near[0] && !hasStationBuilding(goes.plan()), "seed " + seed + ": the village goes stationless");
            served++;
            // the registry counts the station building, not the centre
            Path tmp = Files.createTempDirectory("villages");
            GeneratedVillages r = GeneratedVillages.get();
            r.load(tmp);
            r.add("w", 0, 0, seed, GeneratedVillages.Kind.VILLAGE, List.of(c), free.plan(), null, null, null, false);
            List<int[]> pos = r.positions("w", true);
            check(pos.size() == 1 && pos.get(0)[0] == sp[0] && pos.get(0)[1] == sp[1], "the station position of the entry is its building");
            check(r.positions("w", false).get(0)[0] == c[0], "the settlement position stays the centre");
        }
        check(own > 3 && served > 3, "villages checked " + own);
    }

    static void portalVillageNextToAHamletBeingBuilt() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int planned = 0;
        for (long seed = 1; seed <= 12; seed++) {
            int[] hamlet = {260, 0};
            VillagePlanning.Outcome o = VillagePlanning.planPortal(seed, 0, 0, plains(), assets, List.of(), List.of(hamlet), true, NO_OLD, List.of());
            if (o == null) {
                continue;
            }
            planned++;
            for (int[] s : o.sites()) {
                check(Math.hypot(s[0] - hamlet[0], s[1] - hamlet[1]) >= VillageSites.SETTLEMENT_SPACING, "400 blocks from the hamlet");
            }
            // another portal's station about 920 blocks away: the station building keeps 900 or the site is left out
            int[] station = {0, -920};
            VillagePlanning.Outcome p = VillagePlanning.planPortal(seed, 0, 0, plains(), assets, List.of(station), List.of(hamlet), true, NO_OLD, List.of());
            check(p != null, "seed " + seed + ": a village is planned for the portal next to the hamlet and the station");
            int[] at = VillagePlanning.stationOf(p.plan());
            check(Math.hypot(at[0] - station[0], at[1] - station[1]) >= WorldStationPlanner.BALLOON_SPACING, "the station building keeps 900 blocks");
        }
        check(planned > 5, "portal villages planned next to a hamlet " + planned);
    }

    static void halfBuiltVillageKeepsItsStationAfterARestart() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int checked = 0;
        for (long seed = 1; seed <= 40 && checked < 6; seed++) {
            VillagePlanning.Outcome free = VillagePlanning.planCell(seed, 0, 0, plains(), assets, List.of(), List.of(), true);
            if (free.kind() != GeneratedVillages.Kind.VILLAGE || free.serving() != null) {
                continue;
            }
            int[] c = free.sites().get(0), sp = VillagePlanning.stationOf(free.plan());
            Path tmp = Files.createTempDirectory("villages");
            GeneratedVillages r = GeneratedVillages.get();
            r.load(tmp);
            GeneratedVillages.Entry e = r.add("w", 0, 0, seed, GeneratedVillages.Kind.VILLAGE, List.of(c), free.plan());
            r.setStep(e, VillageBuilder.Step.PLOTS.ordinal());
            r.load(tmp);
            GeneratedVillages.Entry back = r.entries("w").get(0);
            check(back.plan == null && back.step > 0, "half built after the restart, without layout");
            int[] known = GeneratedVillages.stationOf(back);
            check(known != null && known[0] == sp[0] && known[1] == sp[1], "the saved station building is read back");
            List<int[]> pos = r.positions("w", true);
            check(pos.size() == 1 && pos.get(0)[0] == sp[0] && pos.get(0)[1] == sp[1], "the half-built village counts on its station building");
            WorldStationPlanner.PlannedSite lone = WorldStationPlanner.planLandCell(seed, 0, 0, plains(), pos, List.of());
            check(lone == null || Math.hypot(lone.x() - sp[0], lone.z() - sp[1]) >= WorldStationPlanner.BALLOON_SPACING, "a lone station keeps 900 blocks from it");
            checked++;
            // a file without the saved building: unknown (never the centre) until it is worked out again
            back.station = null;
            check(GeneratedVillages.stationOf(back) == null && r.positions("w", true).isEmpty(), "no centre stands in for an unknown station");
            GeneratedVillages.stationResolver = x -> new int[] {sp[0], sp[1]};
            try {
                r.resolveStation(back);
            } finally {
                GeneratedVillages.stationResolver = null;
            }
            check(back.station != null && back.station[0] == sp[0], "the station building is worked out again and kept");
            r.load(tmp);
            check(GeneratedVillages.stationOf(r.entries("w").get(0)) != null, "and saved");
        }
        check(checked > 2, "villages checked " + checked);
    }

    static void villageSpacingPlanningIsDeterministic() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        for (long seed = 1; seed <= 15; seed++) {
            List<int[]> air = List.of(new int[] {700, 300}), villages = List.of(new int[] {450, 100});
            VillagePlanning.Outcome a = VillagePlanning.planCell(seed, 0, 0, plains(), assets, air, villages, true);
            VillagePlanning.Outcome b = VillagePlanning.planCell(seed, 0, 0, plains(), assets, air, villages, true);
            eq(a.kind(), b.kind());
            check(a.plan() == null ? b.plan() == null : a.plan().equals(b.plan()), "seed " + seed + ": the same plan");
            eq(a.sites().size(), b.sites().size());
            for (int i = 0; i < a.sites().size(); i++) {
                check(java.util.Arrays.equals(a.sites().get(i), b.sites().get(i)), "seed " + seed + ": the same sites");
            }
        }
    }

    static void refusedSitesAreReportedWithTheirReason() throws Exception {
        List<String> reasons = new java.util.ArrayList<>();
        VillageSites.Refusals log = (x, z, why) -> reasons.add(why);
        Set<String> plainsOnly = Set.of("Plains_Shire");
        VillageSites.find(1L, 0, 0, slope(0.09), plainsOnly, VillageSites.VILLAGE_RADIUS, List.of(), VillageSites.MAX_VILLAGE_SITES,
                VillageSites.MAX_VILLAGE_TRIED, List.of(), log);
        check(reasons.contains("relief or water"), "relief refusals: " + reasons);
        reasons.clear();
        int[] best = VillageSites.find(1L, 0, 0, plains(), plainsOnly, VillageSites.VILLAGE_RADIUS, List.of()).get(0);
        VillageSites.find(1L, 0, 0, plains(), plainsOnly, VillageSites.VILLAGE_RADIUS, List.of(new int[] {best[0] + 100, best[1]}), VillageSites.MAX_VILLAGE_SITES,
                VillageSites.MAX_VILLAGE_TRIED, List.of(), log);
        check(reasons.contains("spacing to a village or hamlet"), "spacing refusals: " + reasons);
        reasons.clear();
        List<StationClearance.Station> lattice = new java.util.ArrayList<>();
        for (int x = 0; x < 1536; x += 32) {
            for (int z = 0; z < 1536; z += 32) {
                lattice.add(new StationClearance.Station(x, z, 14));
            }
        }
        VillageSites.find(1L, 0, 0, plains(), plainsOnly, VillageSites.VILLAGE_RADIUS, List.of(), VillageSites.MAX_VILLAGE_SITES,
                VillageSites.MAX_VILLAGE_TRIED, lattice, log);
        check(reasons.contains("station clearance"), "clearance refusals: " + reasons);
        reasons.clear();
        VillageSites.find(1L, 0, 0, biomeProbe(x -> "Forest_Fir", (x, z) -> 120), plainsOnly, VillageSites.VILLAGE_RADIUS, List.of(),
                VillageSites.MAX_VILLAGE_SITES, VillageSites.MAX_VILLAGE_TRIED, List.of(), log);
        check(reasons.contains("biome not permitted: Forest_Fir") && reasons.get(reasons.size() - 1).startsWith("no candidate"), "biome refusals: " + reasons.size());
        reasons.clear();
        VillageSites.findAroundPortal(0, 0, biomeProbe(x -> x < 100 ? "Plains_Shire" : "Forest_Fir", (x, z) -> 120), plainsOnly, VillageSites.VILLAGE_RADIUS,
                List.of(), List.of(), log);
        check(reasons.contains("biome Forest_Fir"), "portal biome refusals: " + reasons);
    }

    static void plannedCommandTargetsOneType() throws Exception {
        eq(WorldgenCommands.Target.ANY, WorldgenCommands.Target.of(null));
        eq(WorldgenCommands.Target.ANY, WorldgenCommands.Target.of("  "));
        eq(WorldgenCommands.Target.ANY, WorldgenCommands.Target.of("none"));
        eq(WorldgenCommands.Target.VILLAGE, WorldgenCommands.Target.of("Village"));
        eq(WorldgenCommands.Target.HAMLET, WorldgenCommands.Target.of("hamlet"));
        eq(WorldgenCommands.Target.BALLOON, WorldgenCommands.Target.of("balloon"));
        eq(WorldgenCommands.Target.BOAT, WorldgenCommands.Target.of("boat"));
        eq(WorldgenCommands.Target.CABIN, WorldgenCommands.Target.of("cabin"));
        eq(WorldgenCommands.Target.WITCH, WorldgenCommands.Target.of("Witch"));
        check(WorldgenCommands.Target.of("castle") == null, "an unknown type is refused");
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages vr = GeneratedVillages.get();
        vr.load(tmp);
        GeneratedVillages.Entry nearHamlet = vr.add("w", 0, 0, 1L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {100, 0}));
        GeneratedVillages.Entry farVillage = vr.add("w", 1, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {2000, 0}));
        GeneratedVillages.Entry builtVillage = vr.add("w", 2, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {50, 0}));
        vr.setState(builtVillage, GeneratedVillages.State.BUILT);
        GeneratedVillages.Entry nearWitch = vr.add("w", 3, 0, 1L, GeneratedVillages.Kind.CABIN, List.of(new int[] {600, 0}));
        GeneratedVillages.Entry farCabin = vr.add("w", 4, 0, 1L, GeneratedVillages.Kind.CABIN, List.of(new int[] {900, 0}));
        GeneratedStations sr = GeneratedStations.get();
        sr.load(tmp);
        GeneratedStations.Entry air = sr.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 400, 0, Rotation.None, false));
        GeneratedStations.Entry boat = sr.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.BOAT, 300, 0, Rotation.None, false));
        List<GeneratedVillages.Entry> villages = vr.entries("w");
        List<GeneratedStations.Entry> stations = sr.entries("w");
        eq(nearHamlet, WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.ANY));
        eq(nearHamlet, WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.HAMLET));
        eq(farVillage, WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.VILLAGE));
        check(WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.BALLOON) == null, "no village for a station type");
        check(WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.BOAT) == null, "no village for a boat");
        java.util.function.Predicate<GeneratedVillages.Entry> isWitch = v -> v == nearWitch;
        eq(farCabin, WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.CABIN, isWitch));
        eq(nearWitch, WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.WITCH, isWitch));
        eq(nearHamlet, WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.ANY, isWitch));
        check(WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0, WorldgenCommands.Target.WITCH, v -> false) == null, "no witch house without one");
        check(WorldgenCommands.nearestUnbuilt(stations, 0, 0, WorldgenCommands.Target.WITCH) == null, "no station for a witch house");
        eq(boat, WorldgenCommands.nearestUnbuilt(stations, 0, 0, WorldgenCommands.Target.ANY));
        eq(air, WorldgenCommands.nearestUnbuilt(stations, 0, 0, WorldgenCommands.Target.BALLOON));
        eq(boat, WorldgenCommands.nearestUnbuilt(stations, 0, 0, WorldgenCommands.Target.BOAT));
        check(WorldgenCommands.nearestUnbuilt(stations, 0, 0, WorldgenCommands.Target.VILLAGE) == null, "no station for a village");
        check(WorldgenCommands.nearestUnbuilt(stations, 0, 0, WorldgenCommands.Target.HAMLET) == null, "no station for a hamlet");
        // the built village is never a target, the type-less call keeps its old answer
        eq(nearHamlet, WorldgenCommands.nearestUnbuiltVillage(villages, 0, 0));
        eq(boat, WorldgenCommands.nearestUnbuilt(stations, 0, 0));
        for (String lang : new String[] {"en-US", "fr-FR"}) {
            String text = Files.readString(Path.of("worldgen/Server/Languages/" + lang + "/server.lang"));
            for (String key : new String[] {"commands.station.planned.type", "chat.transit.cmd.plannedUsage", "chat.transit.cmd.plannedNone.village",
                    "chat.transit.cmd.plannedNone.hamlet", "chat.transit.cmd.plannedNone.balloon", "chat.transit.cmd.plannedNone.boat", "chat.transit.cmd.plannedNone.cabin",
                    "chat.transit.cmd.plannedNone.witch", "chat.transit.cmd.plannedDone.witch"}) {
                check(text.contains("orbis_horizon." + key + " = "), lang + " " + key);
            }
        }
    }

    static void everySiteOfAPortalVillageKeepsItsLayoutOffThePortal() throws Exception {
        VillageAssets.Loaded assets = testAssets();
        int sites = 0, many = 0;
        for (long seed = 1; seed <= 15; seed++) {
            for (int[] portal : new int[][] {{0, 0}, {37, -80}}) {
                VillagePlanning.Outcome o = VillagePlanning.planPortal(seed, portal[0], portal[1], plains(), assets, List.of(), List.of(), true, NO_OLD, List.of());
                check(o != null, "a village for the portal");
                many += o.sites().size() > 1 ? 1 : 0;
                int h = WorldStationPlanner.PORTAL_HALF;
                for (int[] s : o.sites()) {
                    VillagePlan p = VillagePlanner.plan(VillagePlanning.portalSeed(seed, portal[0], portal[1]), WorldStationPlanner.landCellOf(portal[0]),
                            WorldStationPlanner.landCellOf(portal[1]), s[0], s[1], true, true, "Zone1_Tier1", assets.catalog(), assets.templates());
                    check(p != null && p.village() && StationClearance.avoids(p, portal[0] - h, portal[0] + h, portal[1] - h, portal[1] + h),
                            "a kept site of the portal village touches the portal square");
                    sites++;
                }
            }
        }
        check(sites > 30 && many > 5, "portal village sites checked " + sites + ", portals with fallback sites " + many);
    }

    static void portalVillageTakesTheRoomOfPlannedVillagesOnly() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        GeneratedVillages.Kind v = GeneratedVillages.Kind.VILLAGE, h = GeneratedVillages.Kind.HAMLET;
        VillagePlan plan = boxPlan(0, 0, 10, 10);
        GeneratedVillages.Entry planned = r.add("w", 0, 0, 1L, v, List.of(new int[] {300, 0}), plan, null);
        r.setStation(planned, new int[] {300, 0});
        GeneratedVillages.Entry plannedHamlet = r.add("w", 1, 0, 1L, h, List.of(new int[] {-350, 100}), plan, null);
        GeneratedVillages.Entry built = r.add("w", 2, 0, 1L, v, List.of(new int[] {600, 0}), plan, null);
        r.setState(built, GeneratedVillages.State.BUILT);
        GeneratedVillages.Entry started = r.add("w", 3, 0, 1L, v, List.of(new int[] {700, 0}), plan, null);
        r.setStep(started, VillageBuilder.Step.PLOTS.ordinal());
        GeneratedVillages.Entry noPlan = r.add("w", 4, 0, 1L, v, List.of(new int[] {300, 300}));
        GeneratedVillages.Entry portal = r.add("w", 5, 0, 1L, v, List.of(new int[] {0, 800}), plan, null, null, new int[] {0, 700}, false);
        GeneratedVillages.Entry far = r.add("w", 6, 0, 1L, v, List.of(new int[] {5000, 0}), plan, null);
        GeneratedVillages.Entry requested = r.add("w", 7, 0, 1L, v, List.of(new int[] {200, 0}), plan, null);
        // a construction that has only begun to load (requested, step 0) gives way like one that was not started
        eq(List.of(planned, plannedHamlet, far, requested), r.entries("w").stream().filter(GeneratedVillages::displaceable).toList());
        eq(List.of(planned, plannedHamlet, requested), GenerationListener.villagesNear(r.entries("w"), 0, 0, 0, 0));
        List<int[]> positions = List.of(new int[] {300, 0}, new int[] {-350, 100}, new int[] {5000, 0});
        eq(2, GenerationListener.without(positions, List.of(planned, plannedHamlet), false).size() == 1 ? 2 : 0);
        eq(2, GenerationListener.without(positions, List.of(planned, plannedHamlet), true).size());
        // a portal village is never taken up again by the revival: its portal gets a lone station instead
        r.abandon(portal, GeneratedVillages.Reason.OLD_TERRAIN);
        eq(List.of(), GenerationListener.reviveVillages(r, List.of(portal), List.of()));
    }

    static void aBuilderTakesLessTimeWhenTheWorldIsBusy() {
        long step = 50_000_000L;
        eq(TickBudget.BASE_NANOS, TickBudget.nanos(0, step, 0));
        eq(TickBudget.BASE_NANOS, TickBudget.nanos(20_000_000L, step, 0));
        eq(TickBudget.BUSY_NANOS, TickBudget.nanos(35_000_000L, step, 0));
        eq(TickBudget.BUSY_NANOS, TickBudget.nanos(49_000_000L, step, 5));
        // an overloaded world: the first ticks are skipped, then the builder goes on with the least time
        eq(0L, TickBudget.nanos(80_000_000L, step, 0));
        eq(0L, TickBudget.nanos(80_000_000L, step, TickBudget.MAX_SKIPS - 1));
        eq(TickBudget.MIN_NANOS, TickBudget.nanos(80_000_000L, step, TickBudget.MAX_SKIPS));
        // an unknown tick length never stops the builder
        eq(TickBudget.BASE_NANOS, TickBudget.nanos(80_000_000L, 0, 0));
        check(TickBudget.MIN_NANOS < TickBudget.BUSY_NANOS && TickBudget.BUSY_NANOS < TickBudget.BASE_NANOS, "the budgets shrink with the load");
    }

    static void settlementsNearTheSpawnTempleWaitForItsPortal() {
        int[] temple = {-598, 372};
        // Zefbris (-800, 160), 290 blocks from the temple zone, waits
        check(PortalReserve.holds(temple, false, 0, -800, 160), "a hamlet under the settlement spacing waits");
        check(PortalReserve.holds(temple, false, 1000, -598, 372), "on the zone itself");
        check(!PortalReserve.holds(temple, false, 0, -598 + PortalReserve.HOLD_RADIUS, 372), "past the radius it does not");
        check(!PortalReserve.holds(temple, false, 0, 1500, -900), "a far settlement never waits");
        check(!PortalReserve.holds(temple, true, 0, -800, 160), "the portal was seen: no wait");
        check(!PortalReserve.holds(temple, false, PortalReserve.MAX_HOLD_MS, -800, 160), "the wait ends");
        check(!PortalReserve.holds(null, false, 0, -800, 160), "a world without a known temple has no wait");
        check(PortalReserve.HOLD_RADIUS > VillageSites.SETTLEMENT_SPACING, "the radius covers the spacing");
    }

    static void aMovedStationKeepsItsRoomFromSettlementsOnItsNextSite() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedStations g = GeneratedStations.get();
        g.load(tmp);
        var air = com.keepkoolz.orbishorizon.api.StationKinds.AIR;
        WorldStationPlanner.Site near = new WorldStationPlanner.Site(1000, 0, Rotation.None), far = new WorldStationPlanner.Site(2000, 0, Rotation.None);
        StationClearance.Settlement hamlet = new StationClearance.Settlement(1010, 0, null, VillageSites.HAMLET_RADIUS + 32);
        GeneratedStations.Entry e = g.add("w", new WorldStationPlanner.PlannedSite(air, 0, 0, Rotation.None, false, List.of(near, far)));
        check(GenerationListener.moveToNextSite(g, e, List.of(), List.of(hamlet)) && e.active == 2, "the site beside the hamlet is skipped");
        GeneratedStations.Entry f = g.add("w", new WorldStationPlanner.PlannedSite(air, 0, 0, Rotation.None, false, List.of(near)));
        check(!GenerationListener.moveToNextSite(g, f, List.of(), List.of(hamlet)), "no other site: abandoned by the caller");
        GeneratedStations.Entry h = g.add("w", new WorldStationPlanner.PlannedSite(air, 0, 0, Rotation.None, false, List.of(near)));
        check(GenerationListener.moveToNextSite(g, h, List.of()) && h.active == 1, "without settlements the site is fine");
        GeneratedStations.Entry main = g.add("w", new WorldStationPlanner.PlannedSite(air, 1000, 0, Rotation.None, false, List.of(far)));
        eq(0, GenerationListener.firstFittingSite(main, List.of()));
        eq(1, GenerationListener.firstFittingSite(main, List.of(), List.of(hamlet)));
    }

    static void frozenFrostPlainsAreAVillageBiomeAndTheReliefLimitsAreWider() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        check(c.biomes().contains("Plains_Frozen_Frost") && c.biomes().contains("Plains_Frozen"), "both frozen plains");
        var frost = biomeProbe(x -> "Tile.Plains_Frozen_Frost", (x, z) -> 120);
        List<int[]> sites = VillageSites.find(1L, 0, 0, frost, c.biomes(), VillageSites.VILLAGE_RADIUS, List.of());
        check(!sites.isEmpty(), "a village site in the frozen frost plains");
        // 1 block every 20: 9 over a village disc, 5 over a hamlet disc
        var gentle = biomeProbe(x -> "Plains_Shire", (x, z) -> 120 + Math.floorDiv(x, 20));
        check(!VillageSites.find(1L, 0, 0, gentle, Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of()).isEmpty(), "9 blocks of relief over a village");
        var steep = biomeProbe(x -> "Plains_Shire", (x, z) -> 120 + Math.floorDiv(x, 14));
        check(VillageSites.find(1L, 0, 0, steep, Set.of("Plains_Shire"), VillageSites.VILLAGE_RADIUS, List.of()).isEmpty(), "12 blocks of relief over a village");
        check(!VillageSites.find(1L, 0, 0, steep, Set.of("Plains_Shire"), VillageSites.HAMLET_RADIUS, List.of()).isEmpty(), "8 blocks of relief over a hamlet");
    }

    private static boolean stationAwayFrom(WorldStationPlanner.PlannedSite s, StationClearance.Settlement settlement, int half) {
        if (!StationClearance.clear(settlement, s.x(), s.z(), half)) return false;
        for (WorldStationPlanner.Site f : s.fallbacks()) {
            if (!StationClearance.clear(settlement, f.x(), f.z(), half)) return false;
        }
        return true;
    }

    static void stationPlannedLaterKeepsItsRoomFromASettlement() throws Exception {
        int half = StationClearance.half(com.keepkoolz.orbishorizon.api.StationKinds.AIR);
        int moved = 0, total = 0;
        for (long seed = 1; seed <= 60; seed++) {
            WorldStationPlanner.PlannedSite free = WorldStationPlanner.planLandCell(seed, 0, 0, plains(), List.of());
            check(free != null, "a lone station on a plain");
            StationClearance.Settlement inMemory = new StationClearance.Settlement(free.x() + 20, free.z(), null, VillageSites.HAMLET_RADIUS + 32);
            StationClearance.Settlement withPlan = new StationClearance.Settlement(free.x(), free.z() + 30,
                    boxPlan(free.x() - 20, free.z() + 10, free.x() + 25, free.z() + 40), 0);
            for (StationClearance.Settlement settlement : List.of(inMemory, withPlan)) {
                check(!StationClearance.clear(settlement, free.x(), free.z(), half), "the settlement is next to the free site");
                WorldStationPlanner.PlannedSite o = WorldStationPlanner.planLandCell(seed, 0, 0, plains(), List.of(), List.of(settlement));
                total++;
                check(o != null, "another site is found");
                check(stationAwayFrom(o, settlement, half), "seed " + seed + ": a station within the clearance of a settlement");
                moved += o.x() != free.x() || o.z() != free.z() ? 1 : 0;
            }
        }
        check(moved == total, "every station moved off the settlement: " + moved + " of " + total);
    }

    static void portalStationKeepsItsRoomFromASettlement() throws Exception {
        int half = StationClearance.half(com.keepkoolz.orbishorizon.api.StationKinds.AIR);
        WorldStationPlanner.PlannedSite free = WorldStationPlanner.planPortal(0, 0, plains(), List.of());
        check(free != null, "a station beside the portal");
        StationClearance.Settlement settlement = new StationClearance.Settlement(free.x() + 10, free.z(), null, VillageSites.HAMLET_RADIUS + 32);
        WorldStationPlanner.PlannedSite o = WorldStationPlanner.planPortal(0, 0, plains(), List.of(), List.of(settlement));
        if (o != null) {
            check(stationAwayFrom(o, settlement, half), "a portal station within the clearance of a settlement");
        }
        // a settlement all around: no station beside the portal
        StationClearance.Settlement all = new StationClearance.Settlement(0, 0, null, 200);
        check(WorldStationPlanner.planPortal(0, 0, plains(), List.of(), List.of(all)) == null, "no room left beside the portal");
    }

    static void settlementsOfTheRegistryAreTheHamletsAndStationlessVillages() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages r = GeneratedVillages.get();
        r.load(tmp);
        r.add("w", 0, 0, 1L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {100, 100}));
        r.add("w", 1, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {3000, 100}), null, null, new int[] {3400, 100}, null, false);
        r.add("w", 2, 0, 1L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {6000, 100}));
        GeneratedVillages.Entry gone = r.add("w", 3, 0, 1L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {9000, 100}));
        r.abandon(gone, GeneratedVillages.Reason.OTHER);
        r.add("other", 0, 0, 1L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {100, 100}));
        List<StationClearance.Settlement> s = r.settlements("w");
        eq(2, s.size());
        // an abandoned one whose ground was written stays a settlement to keep away from
        GeneratedVillages.Entry half = r.add("w", 4, 0, 1L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {12000, 100}));
        r.setStep(half, 2);
        r.abandon(half, GeneratedVillages.Reason.OTHER);
        eq(3, r.settlements("w").size());
        check(!StationClearance.clear(r.settlements("w").get(2), 12020, 100, 14), "a station beside the half-built abandoned hamlet is refused");
        // a station that the builder moves to its next site keeps the clearance (StationBuilder.nextSite passes settlementsFor)
        GeneratedStations g = GeneratedStations.get();
        g.load(Files.createTempDirectory("villages"));
        WorldStationPlanner.Site near = new WorldStationPlanner.Site(12010, 100, Rotation.None), far = new WorldStationPlanner.Site(14000, 100, Rotation.None);
        GeneratedStations.Entry st = g.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 0, 0, Rotation.None, false, List.of(near, far)));
        check(!GenerationListener.settlementsFor(st, "w").isEmpty(), "an air entry has its settlements");
        check(GenerationListener.moveToNextSite(g, st, List.of(), GenerationListener.settlementsFor(st, "w")) && st.active == 2, "the site beside the settlement is skipped");
        eq(VillageSites.HAMLET_RADIUS + VillagePlanning.OLD_REACH, s.get(0).reach());
        eq(VillageSites.VILLAGE_RADIUS + VillagePlanning.OLD_REACH, s.get(1).reach());
        check(!StationClearance.clear(s.get(0), 120, 100, 14) && StationClearance.clear(s.get(0), 400, 100, 14), "a station 20 blocks from the hamlet is refused, one 300 blocks away is kept");
    }

    // ---- support of the blocks the earthworks write ----

    /** A world of single cells: block(x, y, z) says what is there, surface(x, z) is the ground height the planners read. */
    private interface Cells {
        String block(int x, int y, int z);
    }

    private static PathPainter.ColumnView cellView(Cells cells, java.util.function.IntBinaryOperator surface) {
        return new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return surface.applyAsInt(x, z);
            }

            public String blockAt(int x, int y, int z) {
                return cells.block(x, y, z);
            }
        };
    }

    /** The cells that a write makes solid over a cell that is not solid after all the writes: empty when no solid block floats. */
    private static List<String> floating(List<PathPainter.BlockWrite> writes, PathPainter.ColumnView view) {
        Map<String, String> after = new java.util.HashMap<>();
        for (PathPainter.BlockWrite w : writes) {
            after.put(w.x() + "," + w.y() + "," + w.z(), w.block());
        }
        java.util.function.Function<int[], String> at = c -> {
            String k = c[0] + "," + c[1] + "," + c[2];
            return after.containsKey(k) ? after.get(k) : view.blockAt(c[0], c[1], c[2]);
        };
        java.util.function.Predicate<String> solid = id -> id != null && !id.equals("Empty") && !GenClear.removable(id);
        List<String> out = new java.util.ArrayList<>();
        for (PathPainter.BlockWrite w : writes) {
            if (solid.test(w.block()) && !solid.test(view.blockAt(w.x(), w.y(), w.z())) && !solid.test(at.apply(new int[] {w.x(), w.y() - 1, w.z()}))) {
                out.add(w.block() + " at " + w.x() + "," + w.y() + "," + w.z());
            }
        }
        return out;
    }

    /** Ground of Soil_Grass up to 100, except the columns of a ledge: a ruin brick at 110 over air, and a stub of brick at 102 on air. */
    private static PathPainter.ColumnView ruinView() {
        return cellView((x, y, z) -> {
            if (x == -6 && z >= 0 && z <= 8) {
                return y == 110 ? "Rock_Stone_Brick" : y <= 100 ? "Soil_Grass" : "Empty";
            }
            if (x == -5 && z >= 0 && z <= 8) {
                return y == 102 ? "Rock_Stone_Brick" : y <= 100 ? "Soil_Grass" : "Empty";
            }
            return y <= 100 && y > 0 ? "Soil_Grass" : "Empty";
        }, (x, z) -> x == -6 && z >= 0 && z <= 8 ? 110 : x == -5 && z >= 0 && z <= 8 ? 102 : 100);
    }

    static void plotLeavesNoFloatingBlockNextToARuin() {
        PathPainter.ColumnView view = ruinView();
        PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), view, 100, java.util.Set.of());
        List<String> floats = floating(w.writes(), view);
        check(floats.isEmpty(), "plot writes over air: " + floats.stream().limit(5).toList());
        check(w.writes().stream().anyMatch(b -> b.x() == -6 || b.x() == -5), "the ruin columns are written");
    }

    static void plotLeavesNoFloatingBlockOnRandomRuins() {
        for (int seed = 0; seed < 60; seed++) {
            final int sd = seed;
            PathPainter.ColumnView view = cellView((x, y, z) -> {
                int h = 100 + Math.floorMod(x * 31 + z * 17 + sd, 5) - 2;
                boolean ledge = Math.floorMod(x * 7 + z * 13 + sd * 3, 11) == 0;
                if (ledge) {
                    return y == h + 6 ? "Rock_Stone_Brick" : y <= h - 3 && y > 0 ? "Soil_Grass" : "Empty";
                }
                return y <= h && y > 0 ? "Soil_Grass" : "Empty";
            }, (x, z) -> {
                int h = 100 + Math.floorMod(x * 31 + z * 17 + sd, 5) - 2;
                return Math.floorMod(x * 7 + z * 13 + sd * 3, 11) == 0 ? h + 6 : h;
            });
            PlotGround.Work w = PlotGround.plan(placed(0, 0, 7, 9), template(7, 9), view, 100, java.util.Set.of());
            List<String> floats = floating(w.writes(), view);
            check(floats.isEmpty(), "seed " + seed + ": plot writes over air: " + floats.stream().limit(5).toList());
        }
    }

    static void roadLeavesNoFloatingBlockOnAWrongSurface() {
        // the surface read says 120 on a column whose blocks end at 114: the road block would hang in the air
        PathPainter.ColumnView view = cellView((x, y, z) -> y <= (x == 5 ? 114 : 120) && y > 0 ? "Soil_Grass" : "Empty", (x, z) -> 120);
        List<PathPainter.BlockWrite> w = PathPainter.paint(line(0, 0, 9, 0, "street"), styles(), Set.of(), view, 3L);
        List<String> floats = floating(w, view);
        check(floats.isEmpty(), "road writes over air: " + floats);
        check(w.stream().anyMatch(b -> b.x() == 5 && b.y() == 115), "the column under the road block is filled");
    }

    static void supportFillsDownToTheGroundAndGivesUpWhenFar() {
        PathPainter.ColumnView view = cellView((x, y, z) -> y <= 100 && y > 0 ? "Soil_Dirt" : "Empty", (x, z) -> 100);
        List<PathPainter.BlockWrite> in = List.of(new PathPainter.BlockWrite(0, 105, 0, "Soil_Grass"), new PathPainter.BlockWrite(1, 140, 0, "Soil_Grass"),
                new PathPainter.BlockWrite(2, 101, 0, "Soil_Grass"), new PathPainter.BlockWrite(3, 106, 0, "Plant_Grass_Lush"));
        List<PathPainter.BlockWrite> out = Support.close(in, view, "Soil_Dirt");
        eq(5L, out.stream().filter(b -> b.x() == 0).count());
        check(out.stream().noneMatch(b -> b.x() == 1), "a write over a gap deeper than the fill is dropped");
        check(out.stream().anyMatch(b -> b.x() == 2 && b.y() == 101), "a supported write stays");
        check(out.stream().anyMatch(b -> b.x() == 3), "a plant needs no support");
        // a cell that was solid already is only replaced
        PathPainter.ColumnView ledge = cellView((x, y, z) -> y == 110 ? "Rock_Stone_Brick" : "Empty", (x, z) -> 110);
        eq(1, Support.close(List.of(new PathPainter.BlockWrite(0, 110, 0, "Soil_Grass")), ledge, "Soil_Dirt").size());
        // a cut under a write takes its support away
        List<PathPainter.BlockWrite> cut = Support.close(List.of(new PathPainter.BlockWrite(0, 100, 0, "Empty"), new PathPainter.BlockWrite(0, 101, 0, "Soil_Grass")), view, "Soil_Dirt");
        check(cut.stream().anyMatch(b -> b.y() == 100 && b.block().equals("Soil_Dirt")), "the cut cell is filled again under the write: " + cut);
    }

    /** The fill under a write rests on the block of the ground (sand stays sand, grass gives dirt), only the top keeps the written block. */
    static void supportFillsWithTheColumnFillBlock() {
        PathPainter.ColumnView grass = cellView((x, y, z) -> y == 100 ? "Soil_Grass" : y < 100 && y > 0 ? "Soil_Dirt" : "Empty", (x, z) -> 100);
        List<PathPainter.BlockWrite> a = Support.close(List.of(new PathPainter.BlockWrite(0, 105, 0, "Soil_Grass")), grass, "Soil_Dirt");
        eq(4L, a.stream().filter(b -> b.block().equals("Soil_Dirt")).count());
        eq(1L, a.stream().filter(b -> b.block().equals("Soil_Grass")).count());
        PathPainter.ColumnView sand = cellView((x, y, z) -> y <= 100 && y > 0 ? "Soil_Sand" : "Empty", (x, z) -> 100);
        List<PathPainter.BlockWrite> b = Support.close(List.of(new PathPainter.BlockWrite(0, 105, 0, "Soil_Sand")), sand, "Soil_Dirt");
        check(b.stream().allMatch(w -> w.block().equals("Soil_Sand")), "sand is filled with sand");
        PathPainter.ColumnView path = cellView((x, y, z) -> y == 100 ? "Soil_Pathway" : y < 100 && y > 0 ? "Rock_Stone" : "Empty", (x, z) -> 100);
        List<PathPainter.BlockWrite> c = Support.close(List.of(new PathPainter.BlockWrite(0, 103, 0, "Soil_Pathway")), path, "Soil_Dirt");
        eq(2L, c.stream().filter(w -> w.block().equals("Soil_Dirt")).count());
    }

    /** A search that reaches a section that is not loaded drops the write: the unloaded cells read as empty and a fill would be wrong. */
    static void supportDropsTheWriteOverAnUnloadedSection() {
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 100;
            }

            public String blockAt(int x, int y, int z) {
                return y <= 90 ? "Soil_Dirt" : "Empty";
            }

            public boolean loaded(int x, int y, int z) {
                return y > 96;
            }
        };
        List<PathPainter.BlockWrite> out = Support.close(List.of(new PathPainter.BlockWrite(0, 101, 0, "Soil_Grass")), view, "Soil_Dirt");
        check(out.isEmpty(), "dropped, not filled over unloaded cells: " + out);
    }

    /** A pad column over ground deeper than the fill reach is filled to the bound instead of left as a hole. */
    static void supportFillsAKeptColumnToTheBound() {
        PathPainter.ColumnView view = cellView((x, y, z) -> "Empty", (x, z) -> 100);
        List<PathPainter.BlockWrite> w = List.of(new PathPainter.BlockWrite(0, 100, 0, "Soil_Grass"));
        check(Support.close(w, view, "Soil_Dirt").isEmpty(), "dropped without a kept column");
        List<PathPainter.BlockWrite> kept = Support.close(w, view, "Soil_Dirt", Set.of(PathPainter.key(0, 0)));
        eq(Support.MAX_FILL + 1, kept.size());
        check(kept.stream().anyMatch(b -> b.y() == 100 && b.block().equals("Soil_Grass")), "the pad surface stays");
        check(kept.stream().allMatch(b -> b.y() >= 68 && b.y() <= 100), "filled down to the bound");
    }

    /** The support search reads the surface cell and the one under it, not the whole column down from the write. */
    static void supportSearchReadsLittle() {
        int[] reads = {0};
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 100;
            }

            public String blockAt(int x, int y, int z) {
                reads[0]++;
                return y <= 100 ? "Soil_Dirt" : "Empty";
            }
        };
        Support.close(List.of(new PathPainter.BlockWrite(0, 130, 0, "Soil_Grass")), view, "Soil_Dirt");
        check(reads[0] <= 4, "reads " + reads[0]);
    }

    /** After the earthworks, a block a later unit left without ground is held up again, or removed when there is no ground near. */
    static void supportHoldsUpABlockAfterALaterCut() {
        java.util.Map<Integer, String> world = new java.util.HashMap<>();
        for (int y = 1; y <= 90; y++) {
            world.put(y, "Soil_Dirt");
        }
        world.put(95, "Soil_Grass");
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 95;
            }

            public String blockAt(int x, int y, int z) {
                return world.getOrDefault(y, "Empty");
            }
        };
        List<PathPainter.BlockWrite> fill = Support.holdUp(view, 0, 95, 0, "Soil_Dirt");
        eq(4, fill.size());
        check(fill.stream().allMatch(b -> b.block().equals("Soil_Dirt") && b.y() >= 91 && b.y() <= 94), "the gap is filled with dirt");
        check(!Support.hangs(view, 0, 95, 0), "it has ground");
        for (int y = 1; y <= 90; y++) {
            world.remove(y);
        }
        check(Support.holdUp(view, 0, 95, 0, "Soil_Dirt").isEmpty(), "nothing to fill without ground");
        check(Support.hangs(view, 0, 95, 0), "it hangs over nothing");
    }

    // ---- lone station ground ----

    private static BuildingTemplate shippedStationTemplate() throws Exception {
        String json = Files.readString(Path.of("worldgen/Server/Prefabs/Village/Station/Station_001.prefab.json"));
        return PrefabAnchors.parse("Village/Station/Station_001", json).template();
    }

    private static int topAfter(PathPainter.ColumnView view, Map<String, String> after, int x, int z) {
        for (int y = 160; y > 60; y--) {
            String id = after.containsKey(x + "," + y + "," + z) ? after.get(x + "," + y + "," + z) : view.blockAt(x, y, z);
            if (id != null && !id.equals("Empty") && !GenClear.removable(id)) {
                return y;
            }
        }
        return 0;
    }

    private static Map<String, String> applied(List<PathPainter.BlockWrite> writes) {
        Map<String, String> after = new java.util.HashMap<>();
        for (PathPainter.BlockWrite w : writes) {
            after.put(w.x() + "," + w.y() + "," + w.z(), w.block());
        }
        return after;
    }

    /** The ground of a lone station on a slope blends like a village plot: no step above a block, rounded corners, no floating block, nothing high, same every time. */
    static void stationGroundBlendsIntoTheSlope() throws Exception {
        BuildingTemplate t = shippedStationTemplate();
        LoneStation.Shape shape = LoneStation.of("Village/Station/Station_001", t);
        for (Rotation rot : Rotation.VALUES) {
            VillagePlan.Placed b = LoneStation.placed(shape, 40, -20, rot);
            int[] bounds = {b.minX() - PlotGround.REACH - 4, b.maxX() + PlotGround.REACH + 4, b.minZ() - PlotGround.REACH - 4, b.maxZ() + PlotGround.REACH + 4};
            int ox = b.minX() - 4;
            PathPainter.ColumnView view = columns((x, z) -> 100 + Math.max(0, Math.min(2, Math.floorDiv(x - ox, 4))));
            PlotGround.Work w = LoneStation.earthworks(b, t, view, null, bounds);
            check(w != null, "the slope is levellable " + rot);
            PlotGround.Work again = LoneStation.earthworks(b, t, view, null, bounds);
            eq(w.writes(), again.writes());
            eq(w.groundY(), LoneStation.earthworks(b, t, view, w.groundY(), bounds).groundY());
            Map<String, String> after = applied(w.writes());
            for (int x = bounds[0]; x <= bounds[1]; x++) {
                for (int z = bounds[2]; z <= bounds[3]; z++) {
                    int h = topAfter(view, after, x, z);
                    if (x + 1 <= bounds[1]) {
                        check(Math.abs(h - topAfter(view, after, x + 1, z)) <= 1, "step above a block at " + x + "," + z + " " + rot);
                    }
                    if (z + 1 <= bounds[3]) {
                        check(Math.abs(h - topAfter(view, after, x, z + 1)) <= 1, "step above a block at " + x + "," + z + " " + rot);
                    }
                    if (x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ()) {
                        eq(w.groundY(), h);
                    }
                }
            }
            check(floating(w.writes(), view).isEmpty(), "no floating block " + rot + " " + floating(w.writes(), view));
            check(w.writes().stream().filter(x -> !x.block().equals("Empty")).allMatch(x -> x.y() <= w.groundY() + 1), "nothing is built above the ground level " + rot);
            // rounded corners: the middle of a side is levelled out to the margin, the corner square is not
            int mx = (b.minX() + b.maxX()) / 2, mz = (b.minZ() + b.maxZ()) / 2;
            int differing = 0;
            int c = PlotGround.MARGIN + 1;
            for (int[] corner : new int[][] {{b.minX() - c, b.minZ() - c}, {b.maxX() + c, b.minZ() - c}, {b.minX() - c, b.maxZ() + c}, {b.maxX() + c, b.maxZ() + c}}) {
                if (topAfter(view, after, corner[0], corner[1]) != w.groundY()) {
                    differing++;
                }
            }
            check(differing >= 1, "a corner of the margin square is not levelled " + rot); 
            int sidesLevel = 0;
            for (int[] side : new int[][] {{b.minX() - PlotGround.MARGIN, mz}, {b.maxX() + PlotGround.MARGIN, mz}, {mx, b.minZ() - PlotGround.MARGIN}, {mx, b.maxZ() + PlotGround.MARGIN}}) {
                if (topAfter(view, after, side[0], side[1]) == w.groundY()) {
                    sidesLevel++;
                }
            }
            check(sidesLevel >= 2, "the middle of the sides is levelled " + rot);
        }
    }

    /** A station on a hole of ground deeper than the fill reach is still filled flush under its pad. */
    static void stationPadIsFilledOverADeepHole() throws Exception {
        BuildingTemplate t = shippedStationTemplate();
        LoneStation.Shape shape = LoneStation.of("Village/Station/Station_001", t);
        VillagePlan.Placed b = LoneStation.placed(shape, 0, 0, Rotation.None);
        int[] bounds = {b.minX() - 13, b.maxX() + 13, b.minZ() - 13, b.maxZ() + 13};
        int cx = b.minX() + 2, cz = b.minZ() + 2;
        PathPainter.ColumnView view = new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return x == cx && z == cz ? 60 : 100;
            }

            public String blockAt(int x, int y, int z) {
                return y <= surfaceY(x, z) && y > 0 ? "Soil_Grass" : "Empty";
            }
        };
        PlotGround.Work w = LoneStation.earthworks(b, t, view, 100, bounds);
        Map<String, String> after = applied(w.writes());
        eq(100, topAfter(view, after, cx, cz));
        check(floating(w.writes(), view).isEmpty(), "nothing floats over the hole");
    }

    /** The shape of a lone station is the village station: its box holds the structure and the flight square around the quay, its boarding point is the quay. */
    static void stationShapeCoversTheFlightSquare() throws Exception {
        BuildingTemplate t = shippedStationTemplate();
        LoneStation.Shape shape = LoneStation.of("Village/Station/Station_001", t);
        check(shape.village(), "a village station");
        eq(new int[] {t.quay().x, t.quay().y, t.quay().z}, shape.boarding());
        for (Rotation rot : Rotation.VALUES) {
            int[] box = LoneStation.box(shape, 10, 20, rot);
            Vector3i q = rot.rotateYaw(new Vector3i(t.quay().x, 0, t.quay().z), new Vector3i());
            check(box[0] <= 10 + q.x - LoneStation.FLIGHT_HALF && box[2] >= 10 + q.x + LoneStation.FLIGHT_HALF, "flight square in x " + rot);
            check(box[1] <= 20 + q.z - LoneStation.FLIGHT_HALF && box[3] >= 20 + q.z + LoneStation.FLIGHT_HALF, "flight square in z " + rot);
            VillagePlan.Placed p = LoneStation.placed(shape, 10, 20, rot);
            check(box[0] <= p.minX() && box[2] >= p.maxX() && box[1] <= p.minZ() && box[3] >= p.maxZ(), "the structure is inside the box " + rot);
        }
    }

    static void clearedBuriedCellIsHeldUp() {
        // a buried trunk cell with air under it: the soil that replaces it is held up by a fill
        PathPainter.ColumnView view = cellView((x, y, z) -> y == 100 && x == 0 ? "Wood_Fir_Trunk" : (x != 0 && y == 100) ? "Soil_Dirt" : y <= 90 && y > 0 ? "Soil_Dirt" : "Empty", (x, z) -> 100);
        List<PathPainter.BlockWrite> w = Support.close(List.of(new PathPainter.BlockWrite(0, 100, 0, "Soil_Dirt")), view, "Soil_Dirt");
        eq(10, w.size());
        check(floating(w, view).isEmpty(), "no floating cell");
    }


    // ---- entrance zone and smoothing ----

    /** The shipped House_Small pasted at (100, 100) with a rotation: the placed building and its template. */
    private static VillagePlan.Placed shippedHouse(BuildingTemplate t, Rotation r) {
        Vector3i a = r.rotateYaw(new Vector3i(t.minX(), 0, t.minZ()), new Vector3i()).add(100, 0, 100);
        Vector3i b = r.rotateYaw(new Vector3i(t.maxX(), 0, t.maxZ()), new Vector3i()).add(100, 0, 100);
        Vector3i an = r.rotateYaw(new Vector3i(t.anchor().x, 0, t.anchor().z), new Vector3i()).add(100, 0, 100);
        return new VillagePlan.Placed("house_small", t.prefab(), 100, 100, r, an.x, an.z, Math.min(a.x, b.x), Math.max(a.x, b.x), Math.min(a.z, b.z), Math.max(a.z, b.z));
    }

    static void entryZoneStaysAtPadLevelOnASlope() throws Exception {
        BuildingTemplate t = PrefabAnchors.parse("h", Files.readString(Path.of("worldgen/Server/Prefabs/Village/House_Small/House_Small_001.prefab.json"))).template();
        for (Rotation r : Rotation.VALUES) {
            VillagePlan.Placed b = shippedHouse(t, r);
            Set<Long> zone = EntryZone.world(b, t);
            check(zone.contains(PathPainter.key(b.anchorX(), b.anchorZ())), "the anchor is in the zone " + r);
            int planned = 0;
            for (int[] dir : new int[][] {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}, {1, 0}, {0, 1}, {-1, 0}, {0, -1}}) {
                PathPainter.ColumnView view = columns((x, z) -> 100 + Math.floorDiv(dir[0] * x + dir[1] * z, 6));
                // with a street across at the given distance from the door, and the way from the door to it
                for (int cross : new int[] {-1, 3, 5, 7}) {
                    Set<Long> roads = new java.util.HashSet<>();
                    if (cross > 0) {
                        BuildingTemplate.Side side = t.street().rotated(r);
                        int lx = side.dx() != 0 ? 0 : 1;
                        int lz = side.dx() != 0 ? 1 : 0;
                        for (int l = -9; l <= 9; l++) {
                            roads.add(PathPainter.key(b.anchorX() + side.dx() * cross + lx * l, b.anchorZ() + side.dz() * cross + lz * l));
                        }
                        for (int k = 0; k <= cross; k++) {
                            roads.add(PathPainter.key(b.anchorX() + side.dx() * k, b.anchorZ() + side.dz() * k));
                        }
                    }
                    PlotGround.Site site = new PlotGround.Site(footprintsOf(b), roads, roads, List.of(b), null, null);
                    PlotGround.Work w = PlotGround.plan(b, t, view, site);
                    if (w == null) {
                        continue;
                    }
                    planned++;
                    PathPainter.ColumnView after = applied(view, w.writes());
                    for (long k : zone) {
                        if (roads.contains(k)) {
                            continue;
                        }
                        int x = (int) (k >> 32);
                        int z = (int) k;
                        eq(w.groundY(), after.surfaceY(x, z));
                        for (int y = w.groundY() + 1; y <= w.groundY() + 12; y++) {
                            check(after.blockAt(x, y, z).equals("Empty"), "nothing above the pad at " + x + "," + y + "," + z + " " + r);
                        }
                    }
                }
            }
            check(planned >= 12, "the house is planned on most slopes " + r + ": " + planned);
        }
    }

    static void entryZoneCoversTheWayInFrontOfTheDoor() throws Exception {
        BuildingTemplate t = PrefabAnchors.parse("h", Files.readString(Path.of("worldgen/Server/Prefabs/Village/House_Small/House_Small_001.prefab.json"))).template();
        Set<Long> zone = EntryZone.cells(t);
        // the door of House_Small faces west: three columns across, anchor and four cells out
        for (int k = 0; k <= EntryZone.DEPTH; k++) {
            for (int l = -1; l <= 1; l++) {
                check(zone.contains(PathPainter.key(t.anchor().x - k, t.anchor().z + l)), "zone cell " + k + "," + l);
            }
        }
        check(!zone.contains(PathPainter.key(t.anchor().x - EntryZone.DEPTH - 1, t.anchor().z)), "not deeper");
        check(!zone.contains(PathPainter.key(t.anchor().x - 1, t.anchor().z + 2)), "not wider");
        // exterior decor in the zone is cleared
        for (VillageDecor.Group g : t.decor()) {
            boolean inZone = g.cells().stream().anyMatch(c -> zone.contains(PathPainter.key(c.x, c.z)));
            check(!inZone || g.cleared(), "a group in the zone is cleared");
        }
        VillageDecor.Cell barrel = new VillageDecor.Cell(new Vector3i(1, 1, 5), "Furniture_Tavern_Barrel", 0);
        eq(false, VillageDecor.exteriorGroups(List.of(barrel), List.of(), new Vector3i(1, 1, 0), Set.of()).get(0).cleared());
        eq(true, VillageDecor.exteriorGroups(List.of(barrel), List.of(), new Vector3i(1, 1, 0), Set.of(PathPainter.key(1, 5))).get(0).cleared());
    }

    /** Flat ground at 100 with the given columns lowered or raised. */
    private static PathPainter.ColumnView dotted(Map<Long, Integer> offsets, Set<Long> structures) {
        return new PathPainter.ColumnView() {
            public int surfaceY(int x, int z) {
                return 100 + Math.floorDiv(x, 8) + offsets.getOrDefault(PathPainter.key(x, z), 0);
            }

            public String blockAt(int x, int y, int z) {
                return y <= surfaceY(x, z) && y > 0 ? "Soil_Grass" : "Empty";
            }

            public boolean structure(int x, int z) {
                return structures.contains(PathPainter.key(x, z));
            }
        };
    }

    private static Smoothing.Area smoothingArea() {
        VillagePlan.Placed house = new VillagePlan.Placed("house", "p", 0, 0, Rotation.None, 0, 0, 0, 5, 0, 5);
        Set<Long> roads = new java.util.HashSet<>();
        for (int x = 3; x <= 9; x++) {
            roads.add(PathPainter.key(x, -3));
        }
        return Smoothing.area(List.of(house), footprintsOf(house), roads, Set.of(), new int[] {-30, 30, -30, 30});
    }

    private static Map<Long, Integer> offsets(int amount, int[][] cells) {
        Map<Long, Integer> out = new java.util.HashMap<>();
        for (int[] c : cells) {
            out.put(PathPainter.key(c[0], c[1]), amount);
        }
        return out;
    }

    private static List<PathPainter.BlockWrite> smooth(PathPainter.ColumnView view, Smoothing.Area area) {
        List<PathPainter.BlockWrite> all = new java.util.ArrayList<>();
        for (int[] tile : area.tiles()) {
            PathPainter.ColumnView now = applied(view, all);
            PathPainter.ColumnView seen = new PathPainter.ColumnView() {
                public int surfaceY(int x, int z) {
                    return now.surfaceY(x, z);
                }

                public String blockAt(int x, int y, int z) {
                    return now.blockAt(x, y, z);
                }

                public boolean structure(int x, int z) {
                    return view.structure(x, z);
                }
            };
            List<PathPainter.BlockWrite> w = Smoothing.plan(seen, Smoothing.box(tile), area);
            all.addAll(w);
        }
        return all;
    }

    static void smoothingFillsTheScatteredPits() {
        Smoothing.Area area = smoothingArea();
        int[][] singles = {{-6, -6}, {12, 12}, {4, 12}, {-1, 2}, {6, -5}};
        int[][] pair = {{11, -6}, {12, -6}};
        int[][] triple = {{-6, 10}, {-6, 11}, {-5, 11}};
        Map<Long, Integer> pits = new java.util.HashMap<>();
        for (int[][] set : new int[][][] {singles, pair, triple}) {
            pits.putAll(offsets(-1, set));
        }
        PathPainter.ColumnView view = dotted(pits, Set.of());
        List<PathPainter.BlockWrite> writes = smooth(view, area);
        PathPainter.ColumnView after = applied(view, writes);
        for (int[][] set : new int[][][] {singles, pair, triple}) {
            for (int[] c : set) {
                eq(100 + Math.floorDiv(c[0], 8), after.surfaceY(c[0], c[1]));
                check(after.blockAt(c[0], after.surfaceY(c[0], c[1]), c[1]).equals("Soil_Grass"), "surface block on top");
            }
        }
        for (PathPainter.BlockWrite w : writes) {
            check(!area.fixed().contains(PathPainter.key(w.x(), w.z())), "no write in a footprint or a road at " + w.x() + "," + w.z());
        }
        // deterministic
        eq(writes, smooth(view, area));
    }

    static void smoothingLeavesDeepPitsStructuresAndFarColumns() {
        Smoothing.Area area = smoothingArea();
        Map<Long, Integer> offsets = new java.util.HashMap<>();
        offsets.putAll(offsets(-3, new int[][] {{12, -4}}));
        offsets.putAll(offsets(-1, new int[][] {{9, -8}, {-25, 0}}));
        offsets.putAll(offsets(-1, new int[][] {{-3, 3}, {-3, 4}, {-3, 5}, {-3, 6}}));
        PathPainter.ColumnView view = dotted(offsets, Set.of(PathPainter.key(9, -8)));
        List<PathPainter.BlockWrite> writes = smooth(view, area);
        PathPainter.ColumnView after = applied(view, writes);
        eq(view.surfaceY(12, -4), after.surfaceY(12, -4));
        eq(view.surfaceY(9, -8), after.surfaceY(9, -8));
        eq(view.surfaceY(-25, 0), after.surfaceY(-25, 0));
        for (int z = 3; z <= 6; z++) {
            eq(view.surfaceY(-3, z), after.surfaceY(-3, z));
        }
        check(writes.stream().noneMatch(w -> w.x() == 9 && w.z() == -8), "a structure column is not written");
    }

    static void smoothingCutsBumpsOnlyInTheFadeBand() {
        Smoothing.Area area = smoothingArea();
        Map<Long, Integer> offsets = offsets(1, new int[][] {{-6, 2}, {-2, 2}, {-1, 12}});
        PathPainter.ColumnView view = dotted(offsets, Set.of());
        PathPainter.ColumnView after = applied(view, smooth(view, area));
        eq(100 + Math.floorDiv(-6, 8), after.surfaceY(-6, 2));
        eq(view.surfaceY(-2, 2), after.surfaceY(-2, 2));
        // a bump inside the band keeps the surface block, a column that is not the highest of its neighbours stays
        check(after.blockAt(-6, after.surfaceY(-6, 2), 2).equals("Soil_Grass"), "bump top is the surface block");
    }

    static void smoothingKeepsAStepOfOneBlockNextToTheGroundItLeavesAlone() {
        // a pit of one block between a footprint wall column that stands two blocks above it and three natural columns
        Smoothing.Area area = smoothingArea();
        PathPainter.ColumnView view = dotted(offsets(-1, new int[][] {{-1, 2}}), Set.of());
        PathPainter.ColumnView after = applied(view, smooth(view, area));
        for (int[] d : new int[][] {{0, 2}, {-2, 2}, {-1, 1}, {-1, 3}}) {
            check(Math.abs(after.surfaceY(-1, 2) - after.surfaceY(-1 + (d[0] - -1), d[1])) <= 1, "step of at most a block");
        }
    }


    // ---- wagon cargo ----

    private static final List<String> CARGO_IDS = List.of("Furniture_Village_Crate", "Plant_Hay_Bundle", "Halloween_Basket_Straw", "Halloween_Basket_Pumpkin");

    private static BuildingTemplate shippedMedium() throws Exception {
        return PrefabAnchors.parse("Village/House_Medium/House_Medium_001.prefab.json",
                Files.readString(Path.of("worldgen/Server/Prefabs/Village/House_Medium/House_Medium_001.prefab.json"))).template();
    }

    static void cargoLoadsVaryWithinTheBedAndTheAllowedBlocks() throws Exception {
        VillageSwaps swaps = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json"))).swaps();
        VillageSwaps.Cargo cargo = swaps.cargo().get(0);
        eq("Village/House_Medium/House_Medium_001.prefab.json", cargo.prefab());
        eq(4, cargo.cells().size());
        eq(CARGO_IDS, cargo.candidates());
        Set<String> seen = new java.util.HashSet<>();
        boolean second = false, stacked = false, sparse = false, oneKind = false;
        for (long seed = 0; seed < 600; seed++) {
            VillageSwaps.Cargo.Load load = cargo.load(seed);
            eq(load.placed(), cargo.load(seed).placed());
            seen.add(load.placed().toString());
            java.util.Set<String> kinds = new java.util.HashSet<>();
            int bed = 0;
            for (Map.Entry<Vector3i, String> e : load.placed().entrySet()) {
                check(CARGO_IDS.contains(e.getValue()), "only allowed ids: " + e.getValue());
                if (cargo.cells().contains(e.getKey())) {
                    bed++;
                    kinds.add(e.getValue());
                } else {
                    // a second layer: over a hay bundle of the bed, hay only
                    check(cargo.cells().contains(new Vector3i(e.getKey()).add(0, -1, 0)), "stack over a bed cell");
                    eq("Plant_Hay_Bundle", load.placed().get(new Vector3i(e.getKey()).add(0, -1, 0)));
                    eq("Plant_Hay_Bundle", e.getValue());
                    stacked = true;
                }
            }
            check(bed >= 1, "at least one cell loaded");
            check(kinds.size() <= 2, "one or two kinds");
            second |= kinds.size() == 2;
            oneKind |= kinds.size() == 1;
            sparse |= bed < 4;
            for (Vector3i c : load.empty()) {
                check(cargo.cells().contains(c) && !load.placed().containsKey(c), "an empty cell is a bed cell without cargo");
            }
            eq(bed + load.empty().size(), 4);
        }
        check(seen.size() > 40, "loads vary across seeds: " + seen.size());
        check(second && stacked && sparse && oneKind, "all the shapes of loads occur");
    }

    static void cargoSitsOnTheWagonOfTheShippedPrefab() throws Exception {
        VillageSwaps.Cargo cargo = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json"))).swaps().cargo().get(0);
        BsonDocument prefab = BsonDocument.parse(Files.readString(Path.of("worldgen/Server/Prefabs/Village/House_Medium/House_Medium_001.prefab.json")));
        java.util.Map<String, String> at = new java.util.HashMap<>();
        prefab.getArray("blocks").forEach(b -> {
            BsonDocument d = b.asDocument();
            at.put(d.getNumber("x").intValue() + "," + d.getNumber("y").intValue() + "," + d.getNumber("z").intValue(), d.getString("name").getValue());
        });
        for (Vector3i c : cargo.cells()) {
            eq("Halloween_Wagon", at.get(c.x + "," + (c.y - 1) + "," + c.z));
            check(at.get(c.x + "," + (c.y + 1) + "," + c.z) == null, "nothing above the bed, room for a second layer");
            check(at.get(c.x + "," + (c.y + 2) + "," + c.z) == null, "nothing two cells above the bed");
        }
    }

    static void cargoFollowsTheDecorGroupOfTheWagon() throws Exception {
        BuildingTemplate t = shippedMedium();
        VillageSwaps swaps = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json"))).swaps();
        VillageSwaps.Cargo cargo = swaps.cargoOf(t);
        check(cargo != null, "the shipped prefab has a cargo entry");
        boolean kept = false, dropped = false;
        for (int s = 0; s < 80; s++) {
            VillageVariety.Draw d = VillageVariety.draw(s, s % 7, 0, t, swaps);
            Map<Vector3i, String> load = VillageVariety.cargo(d, t, swaps);
            boolean wagonDropped = VillageVariety.dropped(d, t).contains(new Vector3i(cargo.cells().get(0)).add(0, -1, 0));
            BuildingVariation v = VillageVariety.variation(d, t, swaps, n -> true);
            if (wagonDropped) {
                dropped = true;
                check(load.isEmpty(), "no cargo on a wagon that is not there");
                check(v.cells().keySet().stream().noneMatch(cargo.cells()::contains), "no cargo cell written");
            } else {
                kept = true;
                check(!load.isEmpty(), "a wagon that stays carries something");
                for (Map.Entry<Vector3i, String> e : load.entrySet()) {
                    eq(e.getValue(), v.cells().get(e.getKey()));
                }
                for (Vector3i c : cargo.load(d.choice().art()).empty()) {
                    check(v.dropped().contains(c), "an empty cell loses the block of the prefab");
                }
                check(VillageVariety.visible(d, t, swaps, "").contains("c"), "the load counts for the twins");
            }
        }
        check(kept && dropped, "both cases occur");
        // buildings with the same roof, beams and decor that stay still differ by their load
        Set<String> looks = new java.util.HashSet<>();
        for (long art = 0; art < 40; art++) {
            boolean[] keep = new boolean[t.decor().size()];
            java.util.Arrays.fill(keep, true);
            looks.add(VillageVariety.visible(new VillageVariety.Draw(new VillageSwaps.Choice(1, 1, 1, 1, art), keep), t, swaps, ""));
        }
        check(looks.size() > 10, "the load tells close twins apart: " + looks.size());
    }

    static void cargoOptionsThatDoNotExistAreDropped() throws Exception {
        VillageSwaps swaps = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json"))).swaps();
        List<String> missing = new java.util.ArrayList<>();
        VillageSwaps checked = swaps.checked(id -> !id.equals("Halloween_Basket_Pumpkin"), missing);
        check(!checked.cargo().get(0).candidates().contains("Halloween_Basket_Pumpkin"), "a missing block is not a candidate");
        eq(3, checked.cargo().get(0).candidates().size());
        check(missing.contains("Halloween_Basket_Pumpkin"), "reported");
        check(swaps.checked(id -> id.equals("Rock_Stone"), new java.util.ArrayList<>()).cargo().isEmpty(), "no candidate left, no cargo");
    }

    // ---- hostile spawn suppression ----

    static void suppressionAssetsAndSpot() throws Exception {
        for (int r : SettlementSuppression.RADII) {
            BsonDocument d = BsonDocument.parse(Files.readString(Path.of("worldgen/Server/NPC/Spawn/Suppression/" + SettlementSuppression.PREFIX + r + ".json")));
            eq(r, d.getNumber("SuppressionRadius").intValue());
            check(d.getBoolean("SuppressSpawnMarkers").getValue(), "spawn markers are suppressed too");
            List<String> groups = d.getArray("SuppressedGroups").stream().map(v -> v.asString().getValue()).toList();
            eq(List.of("Aggressive", "Outlander", "Scarak"), groups);
        }
        eq("Orbis_Village_Hostile_96", SettlementSuppression.assetFor(80));
        eq("Orbis_Village_Hostile_128", SettlementSuppression.assetFor(100));
        eq("Orbis_Village_Hostile_192", SettlementSuppression.assetFor(1000));
        check(SettlementSuppression.spot(List.of()) == null, "no building, no suppressor");
        List<GeneratedVillages.Built> hamlet = List.of(built(0, 64, 0), built(40, 66, 20), built(-30, 62, 10));
        SettlementSuppression.Spot spot = SettlementSuppression.spot(hamlet);
        eq(5, spot.x());
        eq(10, spot.z());
        eq(64, spot.y());
        // a hamlet of about 70 blocks: its farthest plot, the reach and the margin are within 128
        eq("Orbis_Village_Hostile_128", spot.id());
        SettlementSuppression.Spot village = SettlementSuppression.spot(List.of(built(-60, 64, -60), built(60, 64, 60)));
        eq("Orbis_Village_Hostile_160", village.id());
        eq("Orbis_Village_Hostile_192", SettlementSuppression.spot(List.of(built(-80, 64, -80), built(80, 64, 80))).id());
        check(SettlementSuppression.known(List.of(new SettlementSuppression.Spot(5, 70, 10, spot.id())), spot), "a suppressor of the same asset at the spot");
        check(!SettlementSuppression.known(List.of(new SettlementSuppression.Spot(5, 70, 10, "Orbis_Village_Hostile_96")), spot), "another asset");
        check(!SettlementSuppression.known(List.of(new SettlementSuppression.Spot(9, 70, 10, spot.id())), spot), "another place");
        check(!SettlementSuppression.known(List.of(), spot), "none known");
    }

    static void settlementMarkersAreFoundInTheirZone() {
        eq(96, SettlementSuppression.radiusOf("Orbis_Village_Hostile_96"));
        eq(192, SettlementSuppression.radiusOf("Orbis_Village_Hostile_192"));
        eq(0, SettlementSuppression.radiusOf("Orbis_Village_Hostile_x"));
        eq(0, SettlementSuppression.radiusOf("Other"));
        eq(0, SettlementSuppression.radiusOf(null));
        check(SettlementMarkers.zoneOf(null) == null, "no suppressor, no zone");
        SettlementMarkers.Zone hamlet = SettlementMarkers.zoneOf(SettlementSuppression.spot(List.of(built(0, 64, 0), built(40, 66, 20), built(-30, 62, 10))));
        eq(5.5, hamlet.x());
        eq(10.5, hamlet.z());
        eq(64.0, hamlet.y());
        eq(128, hamlet.radius());
        // the game's test: the sphere around the suppressor, the height counts
        check(SettlementMarkers.inside(hamlet, 5.5, 64, 10.5), "the centre");
        check(SettlementMarkers.inside(hamlet, 5.5 + 128, 64, 10.5), "on the edge");
        check(!SettlementMarkers.inside(hamlet, 5.5 + 128.5, 64, 10.5), "just outside");
        check(SettlementMarkers.inside(hamlet, 5.5 + 90, 64 + 90, 10.5), "inside in three dimensions (127.3)");
        check(!SettlementMarkers.inside(hamlet, 5.5 + 91, 64 + 91, 10.5), "far enough above to be outside");
        // the index by cell: a zone is found from any cell its box touches, including negative coordinates
        SettlementMarkers.Index index = new SettlementMarkers.Index();
        check(index.isEmpty(), "empty at first");
        SettlementMarkers.Zone west = new SettlementMarkers.Zone(-300.5, 70, -20.5, 96, "Orbis_Village_Hostile_96");
        check(index.add(west), "added");
        check(!index.add(west), "added once");
        check(index.add(hamlet), "second zone");
        java.util.function.Predicate<SettlementMarkers.Zone> all = z -> true;
        java.util.function.Predicate<SettlementMarkers.Zone> none = z -> false;
        eq(west, index.find(-300.5, 70, -20.5, all));
        eq(west, index.find(-340, 70, -60, all));
        check(index.find(-340, 70 + 90, -60, all) == null, "outside the sphere in the same cell");
        eq(hamlet, index.find(100, 64, 10, all));
        eq(hamlet, index.find(-100, 64, 10, all));
        check(index.find(1000, 64, 1000, all) == null, "far from every zone");
        check(index.find(5, 64, 10, none) == null, "a marker that is not hostile stays");
        // the role group filter stands in the marker test of the game: a marker of passive animals is kept, a hostile one is not
        java.util.Map<String, String> markerRole = java.util.Map.of("Trork_Guard", "Aggressive", "Trork_Brawler", "Aggressive", "Deer", "Prey");
        java.util.function.Function<String, java.util.function.Predicate<SettlementMarkers.Zone>> suppressedGroups =
                marker -> z -> java.util.Set.of("Aggressive", "Outlander", "Scarak").contains(markerRole.get(marker));
        eq(hamlet, SettlementMarkers.zoneToClear(index, 20, 64, 20, suppressedGroups.apply("Trork_Guard")));
        eq(hamlet, SettlementMarkers.zoneToClear(index, 20, 64, 20, suppressedGroups.apply("Trork_Brawler")));
        check(SettlementMarkers.zoneToClear(index, 20, 64, 20, suppressedGroups.apply("Deer")) == null, "a passive animal marker stays");
        check(SettlementMarkers.zoneToClear(index, 900, 64, 20, suppressedGroups.apply("Trork_Guard")) == null, "a hostile marker of a far camp stays");
        check(SettlementMarkers.zoneToClear(null, 20, 64, 20, all) == null, "a world without zone");
        eq(1, index.count(hamlet, 1));
        eq(3, index.count(hamlet, 2));
        // the cells: a negative coordinate falls in its own cell, not in the cell of its absolute value
        check(SettlementMarkers.cell(-1) == -1 && SettlementMarkers.cell(0) == 0 && SettlementMarkers.cell(255.9) == 0 && SettlementMarkers.cell(256) == 1, "cells");
        check(SettlementMarkers.key(-1, 2) != SettlementMarkers.key(2, -1) && SettlementMarkers.key(-1, 1) != SettlementMarkers.key(1, -1), "keys differ");
    }

    // ---- trapper cabins ----

    /** The test assets with the test small house as the only cabin. */
    static VillageAssets.Loaded cabinAssets() throws Exception {
        VillageCatalog c = shippedCatalogWithTestVariants();
        return new VillageAssets.Loaded(new VillageCatalog(c.types(), c.biomes(), c.styles(), c.swaps(), c.trees(), c.forestBiomes(),
                List.of(variant("Test/house_small", Set.of()))), templates(21, 21), List.of());
    }

    /** Fir woods of the radius on a lattice of the step (centres at k * step + offset), a swamp elsewhere: no village, no hamlet fits. */
    private static TerrainProbe woodsProbe(int step, int offset, int radius) {
        return new TerrainProbe() {
            public int height(int x, int z) { return 120; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) {
                int cx = Math.floorDiv(x - offset + step / 2, step) * step + offset, cz = Math.floorDiv(z - offset + step / 2, step) * step + offset;
                return Math.hypot(x - cx, z - cz) < radius ? "Tile.Forest_Fir" : "Tile.Forest_Swamp";
            }
        };
    }

    /** Balloon stations that serve every column of land cell (cx, cz): the cell gets no lone station. */
    private static List<int[]> servedCell(int cx, int cz) {
        int bx = cx * WorldStationPlanner.LAND_CELL, bz = cz * WorldStationPlanner.LAND_CELL;
        return List.of(new int[] {bx + 384, bz + 384}, new int[] {bx + 1152, bz + 384}, new int[] {bx + 384, bz + 1152}, new int[] {bx + 1152, bz + 1152});
    }

    private static final VillagePlanning.CabinContext NO_CABIN_YET = new VillagePlanning.CabinContext(List.of(), List.of(), List.of());

    static void shippedCabinFitsItsSite() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        }, n -> true);
        check(l.warnings().stream().noneMatch(w -> w.contains("Cabin")), "no cabin dropped: " + l.warnings());
        for (String n : new String[] {"001", "002"}) {
            BuildingTemplate t = shippedTemplate("Cabin", n);
            check(l.templates().containsKey("Village/Cabin/Cabin_" + n + ".prefab.json"), "cabin " + n + " kept");
            eq(1, t.anchors() == null ? 1 : t.anchors().size());
            // no exterior natural ground: the soil of the capture was removed, the stone foundation stays
            check(!t.blocks().contains("Soil_Grass_Full"), "no grass ground in the cabin " + n);
            check(t.blocks().contains("Rock_Stone"), "stone foundation");
            check(t.blocks().contains("Orbis_Trophy_Fox") && t.blocks().contains("Orbis_Trophy_Pike"), "trophies kept");
            // the house of the capture (13 x 11) and a ring of two walkable cells all round, set by four fluid cells at its corners
            eq(17, t.maxX() - t.minX() + 1);
            eq(15, t.maxZ() - t.minZ() + 1);
            check(t.maxX() - t.minX() + 1 <= 2 * CabinSites.CABIN_HALF && t.maxZ() - t.minZ() + 1 <= 2 * CabinSites.CABIN_HALF, "footprint in the square of a cabin");
        }
        Set<String> used = new java.util.HashSet<>();
        for (long seed = 0; seed < 80; seed++) {
            int x = 700 + (int) seed * 3, z = 900 - (int) seed;
            VillagePlan p = CabinPlanner.plan(seed, 0, 0, x, z, "Zone1_Tier1", l.catalog(), l.templates());
            check(p != null && p.buildings().size() == 1, "one building");
            VillagePlan.Placed b = p.buildings().get(0);
            used.add(b.prefab());
            check(b.prefab().startsWith("Village/Cabin/Cabin_00"), "cabin prefab: " + b.prefab());
            // the building and its path stay inside the square that stands for the cabin, and the plan inside the disc of the site
            check(b.minX() >= x - CabinSites.CABIN_HALF && b.maxX() <= x + CabinSites.CABIN_HALF
                    && b.minZ() >= z - CabinSites.CABIN_HALF && b.maxZ() <= z + CabinSites.CABIN_HALF, "building in CABIN_HALF");
            int outside = 0;
            for (VillagePlan.RoadCell r : p.roads()) {
                check(Math.max(Math.abs(r.x() - x), Math.abs(r.z() - z)) <= CabinSites.CABIN_RADIUS, "path in the disc of the site");
                boolean axis = r.x() == b.anchorX() || r.z() == b.anchorZ();
                boolean in = r.x() >= b.minX() && r.x() <= b.maxX() && r.z() >= b.minZ() && r.z() <= b.maxZ();
                if (axis && !in) {
                    outside++;
                }
            }
            // the path leaves the ring: CABIN_PATH cells on the axis of the door past the edge of the footprint
            eq(CabinPlanner.CABIN_PATH, outside);
            for (int[] corner : new int[][] {{b.minX(), b.minZ()}, {b.minX(), b.maxZ()}, {b.maxX(), b.minZ()}, {b.maxX(), b.maxZ()}}) {
                double d = Math.hypot(corner[0] - x, corner[1] - z);
                check(d <= CabinSites.CABIN_RADIUS, "corner in the disc of the site: " + d);
            }
        }
        eq(2, used.size());
    }

    /** The shipped witch houses: their list and the swamp biomes in the catalog, both prefabs resolved with a witch round and no warning. */
    static void witchHousesAreInTheCatalog() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        eq(List.of("Village/Witch/Witch_001.prefab.json", "Village/Witch/Witch_002.prefab.json"),
                c.witchHouses().stream().map(VillageCatalog.Variant::prefab).toList());
        check(c.witchHouses().stream().allMatch(v -> v.zones().isEmpty()), "the witch house variants are general");
        eq(Set.of("Forest_Swamp"), c.swampBiomes());
        String base = testCatalog("house_small", "Village/House_Small/A");
        eq(0, VillageCatalog.parse(base).witchHouses().size());
        eq(0, VillageCatalog.parse(base).swampBiomes().size());
        boolean refused = false;
        try {
            VillageCatalog.parse(base.substring(0, base.lastIndexOf('}')) + ",\"witchHouses\":[1]}");
        } catch (IllegalArgumentException e) {
            refused = e.getMessage().contains("witchHouses");
        }
        check(refused, "a witch house that is not an object is refused with the field named");
        refused = false;
        try {
            VillageCatalog.parse(base.replace("\"biomes\":[]", "\"biomes\":[\"Forest_Swamp\"],\"forestBiomes\":[\"Forest_Swamp\"],\"swampBiomes\":[\"Forest_Swamp\"]"));
        } catch (IllegalArgumentException e) {
            refused = e.getMessage().contains("forestBiomes") && e.getMessage().contains("swampBiomes");
        }
        check(refused, "a biome in both forestBiomes and swampBiomes is refused");
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        }, n -> true);
        eq(2, l.catalog().witchHouses().size());
        eq(Set.of("Forest_Swamp"), l.catalog().swampBiomes());
        for (VillageCatalog.Variant v : l.catalog().witchHouses()) {
            check(l.templates().containsKey(v.prefab()), v.prefab() + " resolves: " + l.warnings());
            eq(4, l.layout(v.prefab()).markers().size());
        }
        check(l.warnings().stream().noneMatch(w -> w.contains("Witch") || w.contains("witch")), "no witch warning: " + l.warnings());
        // a missing witch house is dropped with a warning
        VillageCatalog missing = VillageCatalog.parse(base.substring(0, base.lastIndexOf('}')) + ",\"witchHouses\":[{\"prefab\":\"Witch/A\"}]}");
        VillageAssets.Loaded none = VillageAssets.resolve(missing, p -> null);
        eq(0, none.catalog().witchHouses().size());
        check(none.warnings().stream().anyMatch(w -> w.startsWith("Witch house Witch/A dropped")), "the missing witch house is reported: " + none.warnings());
    }

    /** Both witch houses keep every exterior decor group the door does not clear, whatever the seed. */
    static void witchHousesKeepAllTheirExteriorDecor() throws Exception {
        VillageCatalog c = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        VillageAssets.Loaded loaded = VillageAssets.resolve(c, p -> {
            try {
                return Files.readString(Path.of("worldgen/Server/Prefabs/" + p));
            } catch (java.io.IOException e) {
                return null;
            }
        }, n -> true);
        for (VillageCatalog.Variant v : loaded.catalog().witchHouses()) {
            BuildingTemplate t = loaded.templates().get(v.prefab());
            check(t.decor().size() >= 11, v.prefab() + " has its exterior decor groups: " + t.decor().size());
            for (long s = 0; s < 200; s++) {
                VillageVariety.Draw d = VillageVariety.draw(s, (int) (s % 9), (int) (s % 3), t, loaded.catalog().swaps());
                for (int g = 0; g < d.keep().length; g++) {
                    check(d.keep()[g] == !t.decor().get(g).cleared(), v.prefab() + " keeps decor group " + g + ", seed " + s);
                }
            }
        }
    }

    /**
     * The shipped witch house and its mirror: the same blocks, a footprint of 17 x 18 columns, no grass left on the ground layer unless a block
     * stands on it, the garden, the pond and the three lamps kept as the pumpkin the game has, and every block an item of the game or of the mod.
     */
    static void shippedWitchPrefabsAreSound() throws Exception {
        java.util.Set<String> ids = assetIds();
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        for (String n : new String[] {"001", "002"}) {
            String json = Files.readString(Path.of("worldgen/Server/Prefabs/Village/Witch/Witch_" + n + ".prefab.json"));
            BuildingTemplate t = shippedTemplate("Witch", n);
            eq(17, t.maxX() - t.minX() + 1);
            eq(18, t.maxZ() - t.minZ() + 1);
            org.bson.BsonDocument doc = org.bson.BsonDocument.parse(json);
            java.util.Map<String, Integer> names = new java.util.TreeMap<>();
            java.util.Set<String> cells = new java.util.HashSet<>();
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                org.bson.BsonDocument b = v.asDocument();
                cells.add(b.getNumber("x").intValue() + "," + b.getNumber("y").intValue() + "," + b.getNumber("z").intValue());
            }
            for (org.bson.BsonValue v : doc.getArray("blocks")) {
                org.bson.BsonDocument b = v.asDocument();
                String name = b.getString("name").getValue();
                // a mirror swaps the In and Out states of a door, the only change of block id
                names.merge(name.replaceAll("(Close|Open)Door(In|Out)$", "$1Door"), 1, Integer::sum);
                int x = b.getNumber("x").intValue(), y = b.getNumber("y").intValue(), z = b.getNumber("z").intValue();
                if (y == -1 && name.startsWith("Soil_Grass")) {
                    check(cells.contains(x + ",0," + z), "Witch_" + n + ": grass at " + x + "," + z + " has a block on it");
                }
                if (ids != null && !name.equals("Empty")) {
                    String id = name.startsWith("*") ? name.substring(1).replaceAll("_State_Definitions_.*", "") : name;
                    check(ids.contains(id), "Witch_" + n + ": " + name + " is a block of the game or of the mod");
                }
            }
            eq(22, names.get("Soil_Dirt_Tilled"));
            eq(3, names.get("Deco_Halloween_Pumpkin_Scary"));
            eq(1, names.get("Alchemy_Cauldron"));
            eq(1, names.get("Orbis_Village_Anchor"));
            eq(4, names.get("Orbis_Village_Npc_Witch"));
            check(!names.containsKey(PrefabAnchors.NPC_BLOCK), "no generic NPC point");
            check(names.keySet().stream().noneMatch(k -> k.contains("Pumpkin_Lamp")), "no pumpkin lamp the game lacks");
            long water = 0;
            for (org.bson.BsonValue v : doc.getArray("fluids")) {
                water += v.asDocument().getString("name").getValue().equals("Water_Source") ? 1 : 0;
            }
            eq(3L, water);
            if (counts.isEmpty()) {
                counts.putAll(names);
            } else {
                eq(counts, names);
            }
        }
    }

    static void cabinCatalogEntryIsParsed() throws Exception {
        VillageCatalog shipped = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        eq(List.of("Village/Cabin/Cabin_001.prefab.json", "Village/Cabin/Cabin_002.prefab.json"),
                shipped.cabins().stream().map(VillageCatalog.Variant::prefab).toList());
        check(shipped.cabins().stream().allMatch(v -> v.zones().isEmpty()), "general cabin variants");
        String base = testCatalog("house_small", "Village/House_Small/A");
        eq(0, VillageCatalog.parse(base).cabins().size());
        String withCabins = base.substring(0, base.lastIndexOf('}')) + ",\"cabins\":[{\"prefab\":\"Cabin/A\",\"zones\":[\"Zone3\"]},{\"prefab\":\"Cabin/B\"}]}";
        VillageCatalog c = VillageCatalog.parse(withCabins);
        eq(2, c.cabins().size());
        eq(Set.of("Zone3"), c.cabins().get(0).zones());
        eq(Set.of(), c.cabins().get(1).zones());
        boolean refused = false;
        try {
            VillageCatalog.parse(base.substring(0, base.lastIndexOf('}')) + ",\"cabins\":[1]}");
        } catch (IllegalArgumentException e) {
            refused = e.getMessage().contains("cabins");
        }
        check(refused, "a cabin that is not an object is refused with the field named");
        // a missing prefab is dropped with a warning, a readable one keeps its template
        VillageAssets.Loaded l = VillageAssets.resolve(c, p -> p.equals("Cabin/A") ? prefabJson(5, 4, 6, new int[] {2, 1, 6}, new int[0][]) : null);
        eq(List.of("Cabin/A"), l.catalog().cabins().stream().map(VillageCatalog.Variant::prefab).toList());
        check(l.templates().containsKey("Cabin/A"), "the cabin template is read");
        check(l.warnings().stream().anyMatch(w -> w.startsWith("Trapper cabin Cabin/B dropped")), "the missing cabin is reported: " + l.warnings());
    }

    static void cabinPlanHasOneBuildingAndAShortPath() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        Set<Rotation> rotations = new java.util.HashSet<>();
        for (long seed = 0; seed < 60; seed++) {
            int x = 700 + (int) seed * 3, z = 900 - (int) seed;
            VillagePlan p = CabinPlanner.plan(seed, 0, 0, x, z, "Zone1_Tier1", assets.catalog(), assets.templates());
            check(p != null && !p.village() && p.buildings().size() == 1, "one building");
            VillagePlan.Placed b = p.buildings().get(0);
            eq(CabinPlanner.TYPE, b.type());
            eq("Test/house_small", b.prefab());
            rotations.add(b.rotation());
            check(Math.abs((b.minX() + b.maxX()) / 2 - x) <= 1 && Math.abs((b.minZ() + b.maxZ()) / 2 - z) <= 1, "the building is centred on the site");
            check(p.roads().stream().allMatch(r -> VillagePlanner.STYLE_LANE.equals(r.style())), "a lane path only");
            check(p.roads().stream().anyMatch(r -> r.x() == b.anchorX() && r.z() == b.anchorZ()), "the path starts in front of the door");
            check(p.roads().size() >= CabinPlanner.CABIN_PATH + 1 && p.roads().size() <= 3 * (CabinPlanner.CABIN_PATH + 1), "a short path: " + p.roads().size());
            for (VillagePlan.RoadCell r : p.roads()) {
                check(Math.abs(r.x() - b.anchorX()) + Math.abs(r.z() - b.anchorZ()) <= CabinPlanner.CABIN_PATH + 1, "path near the door");
                boolean inside = r.x() >= b.minX() && r.x() <= b.maxX() && r.z() >= b.minZ() && r.z() <= b.maxZ();
                check(!inside || r.x() == b.anchorX() && r.z() == b.anchorZ(), "no path cell in the footprint but the door one");
                check(r.x() > p.minX() && r.x() < p.maxX() && r.z() > p.minZ() && r.z() < p.maxZ(), "the bounds hold the path");
            }
            VillagePlan again = CabinPlanner.plan(seed, 0, 0, x, z, "Zone1_Tier1", assets.catalog(), assets.templates());
            eq(p, again);
        }
        check(rotations.size() == 4, "every rotation is drawn: " + rotations);
        // a catalog without cabin gives no layout
        check(CabinPlanner.plan(1L, 0, 0, 0, 0, "Zone1_Tier1", testAssets().catalog(), testAssets().templates()) == null, "no cabin prefab, no layout");
        // a variant of the zone wins over a general one
        VillageCatalog zoned = new VillageCatalog(List.of(), Set.of(), Map.of(), VillageSwaps.NONE, VillageTrees.Catalog.NONE, Set.of(),
                List.of(variant("Test/house_small", Set.of()), variant("Test/house_medium", Set.of("Zone3"))));
        eq("Test/house_medium", CabinPlanner.plan(1L, 0, 0, 0, 0, "Zone3_Tier1", zoned, assets.templates()).buildings().get(0).prefab());
        eq("Test/house_small", CabinPlanner.plan(1L, 0, 0, 0, 0, "Zone1_Tier1", zoned, assets.templates()).buildings().get(0).prefab());
    }

    static void forestCellWithoutVillageGetsACabin() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        // one wood of radius 95 in a swamp: the belt refuses a village and a hamlet everywhere, a cabin has its forest around it
        TerrainProbe wood = woodProbe((x, z) -> Math.hypot(x - 768, z - 768) < 95, "Tile.Forest_Swamp", null);
        VillagePlanning.Outcome o = VillagePlanning.planCell(1L, 0, 0, wood, assets, servedCell(0, 0), List.of(), true, (cx, cz) -> false,
                List.of(), List.of(), NO_CABIN_YET);
        check(o.kind() == null && o.station() == null, "no village, no hamlet, no station in a served cell");
        check(o.cabin() != null && o.cabin().plan().buildings().size() == 1, "a cabin");
        int[] s = o.cabin().sites().get(0);
        check(Math.hypot(s[0] - 768, s[1] - 768) + CabinSites.CABIN_RADIUS < 95, "the cabin stands in the wood: " + java.util.Arrays.toString(s));
        // same draw, same cabin
        VillagePlanning.Outcome again = VillagePlanning.planCell(1L, 0, 0, wood, assets, servedCell(0, 0), List.of(), true, (cx, cz) -> false,
                List.of(), List.of(), NO_CABIN_YET);
        eq(o.cabin().plan(), again.cabin().plan());
        eq(o.cabin().sites().stream().map(java.util.Arrays::toString).toList(), again.cabin().sites().stream().map(java.util.Arrays::toString).toList());
        // without the cabin context (and with villages off) there is no cabin
        check(VillagePlanning.planCell(1L, 0, 0, wood, assets, servedCell(0, 0), List.of(), true, (cx, cz) -> false, List.of(), List.of()).cabin() == null,
                "no cabin context, no cabin");
        check(VillagePlanning.planCell(1L, 0, 0, wood, assets, servedCell(0, 0), List.of(), false, (cx, cz) -> false, List.of(), List.of(), NO_CABIN_YET).cabin() == null,
                "villages off, no cabin");
        // a cell that already holds a cabin (a restored backup plans it again) gets no second one
        check(VillagePlanning.planCell(1L, 0, 0, wood, assets, servedCell(0, 0), List.of(), true, (cx, cz) -> false, List.of(), List.of(),
                new VillagePlanning.CabinContext(List.of(), List.of(), List.of(), List.of(), true)).cabin() == null, "one cabin per cell");
        // a cabin already standing 120 blocks away keeps this one out
        VillagePlanning.CabinContext near = new VillagePlanning.CabinContext(List.of(new int[] {s[0] + 120, s[1]}), List.of(), List.of());
        VillagePlanning.Outcome blocked = VillagePlanning.planCell(1L, 0, 0, wood, assets, servedCell(0, 0), List.of(), true, (cx, cz) -> false,
                List.of(), List.of(), near);
        check(blocked.cabin() == null || CabinSites.keeps(blocked.cabin().plan(), new CabinSites.Obstacles(List.of(), List.of(), near.cabins())) == null,
                "a second cabin keeps CABIN_SPACING");
    }

    /** The cabin assets with the test medium house as the only witch house and Forest_Swamp as the swamp biome. */
    private static VillageAssets.Loaded dwellingAssets() throws Exception {
        VillageAssets.Loaded base = cabinAssets();
        VillageCatalog c = base.catalog();
        return new VillageAssets.Loaded(new VillageCatalog(c.types(), c.biomes(), c.styles(), c.swaps(), c.trees(), c.forestBiomes(), c.cabins(), c.seatBlocks(),
                List.of(variant("Test/house_medium", Set.of())), Set.of("Forest_Swamp")), base.templates(), List.of());
    }

    /** Biome "Forest_Swamp" (or "Forest_Fir" when swamp is false) inside the disc, a biome without village or dwelling outside, flat dry ground, in the given zone. */
    private static TerrainProbe dwellingProbe(int cx, int cz, int radius, boolean swamp, String zone) {
        return new TerrainProbe() {
            public int height(int x, int z) { return 120; }
            public String zone(int x, int z) { return zone; }
            public String biome(int x, int z) {
                return Math.hypot(x - cx, z - cz) < radius ? (swamp ? "Tile.Forest_Swamp" : "Tile.Forest_Fir") : "Tile.Badlands_Test";
            }
        };
    }

    private static VillagePlanning.Outcome planDwelling(TerrainProbe probe, VillageAssets.Loaded assets) {
        return VillagePlanning.planCell(1L, 0, 0, probe, assets, servedCell(0, 0), List.of(), true, (cx, cz) -> false, List.of(), List.of(), NO_CABIN_YET);
    }

    static void swampSiteGetsAWitchHouse() throws Exception {
        VillageAssets.Loaded assets = dwellingAssets();
        VillagePlanning.Outcome o = planDwelling(dwellingProbe(768, 768, 95, true, "Zone1_Tier3"), assets);
        check(o.cabin() != null && o.cabin().plan().buildings().size() == 1, "a witch house in the swamp");
        VillagePlan.Placed b = o.cabin().plan().buildings().get(0);
        eq(CabinPlanner.WITCH_TYPE, b.type());
        eq("Test/house_medium", b.prefab());
        int[] s = o.cabin().sites().get(0);
        check(Math.hypot(s[0] - 768, s[1] - 768) + CabinSites.CABIN_RADIUS < 95, "the house stands in the swamp: " + java.util.Arrays.toString(s));
        // a catalog without witch houses leaves the swamp empty: never a trapper cabin there
        check(planDwelling(dwellingProbe(768, 768, 95, true, "Zone1_Tier3"), cabinAssets()).cabin() == null, "no witch house in the catalog, no dwelling in a swamp");
        // the swamp refused for villages stays refused
        check(o.kind() == null, "no village in the swamp");
    }

    static void forestSiteStillGetsACabin() throws Exception {
        VillagePlanning.Outcome o = planDwelling(dwellingProbe(768, 768, 95, false, "Zone1_Tier3"), dwellingAssets());
        check(o.cabin() != null, "a cabin in the forest");
        eq(CabinPlanner.TYPE, o.cabin().plan().buildings().get(0).type());
        eq("Test/house_small", o.cabin().plan().buildings().get(0).prefab());
    }

    static void noWitchHouseOutsideZoneOne() throws Exception {
        VillageAssets.Loaded assets = dwellingAssets();
        for (String zone : new String[] {"Zone4_Tier1", "Zone2_Tier1", "Zone3_Tier2"}) {
            check(planDwelling(dwellingProbe(768, 768, 95, true, zone), assets).cabin() == null, "no witch house in " + zone);
        }
        check(!CabinSites.swampSite(dwellingProbe(0, 0, 50, true, "Zone4_Tier1"), Set.of("Forest_Swamp"), 0, 0), "zone 4 is no swamp site");
        check(CabinSites.swampSite(dwellingProbe(0, 0, 50, true, "Zone1_Tier3"), Set.of("Forest_Swamp"), 0, 0), "zone 1 is a swamp site");
    }

    /** Flat ground at 116 with water (112) where the predicate holds, in the given zone. */
    private static TerrainProbe wetProbe(java.util.function.BiPredicate<Integer, Integer> water) {
        return new TerrainProbe() {
            public int height(int x, int z) { return water.test(x, z) ? 112 : 116; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { return "Tile.Forest_Swamp"; }
        };
    }

    static void swampWaterOutsideTheFootprintIsTolerated() {
        int r = CabinSites.CABIN_RADIUS + 4;
        // a pool on the east edge of the disc, outside the square of the footprint plus two blocks
        TerrainProbe pool = wetProbe((x, z) -> x >= 16);
        check(CabinSites.flatAndDry(pool, 0, 0, r, true), "a swamp house tolerates a pool outside its footprint");
        check(!CabinSites.flatAndDry(pool, 0, 0, r, false), "a cabin tolerates no water");
        // water all around the square, past a quarter of the disc
        TerrainProbe moat = wetProbe((x, z) -> Math.max(Math.abs(x), Math.abs(z)) >= 16);
        check(!CabinSites.flatAndDry(moat, 0, 0, r, true), "more than a quarter of water refuses the swamp site");
        // a dry disc is accepted
        check(CabinSites.flatAndDry(wetProbe((x, z) -> false), 0, 0, r, true), "a dry swamp site is accepted");
        // relief still counts
        check(!CabinSites.flatAndDry(new TerrainProbe() {
            public int height(int x, int z) { return 116 + (x >= 16 ? 8 : 0); }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { return "Tile.Forest_Swamp"; }
        }, 0, 0, r, true), "relief over CABIN_MAX_RELIEF refuses the swamp site");
    }

    /** The search reads the biome once per grid point and the zone only for a swamp biome. */
    static void cabinSearchReadsEachPointOnce() {
        int[] biomes = {0}, zones = {0};
        TerrainProbe counting = new TerrainProbe() {
            public int height(int x, int z) { return 120; }
            public String zone(int x, int z) { zones[0]++; return "Zone4_Tier1"; }
            public String biome(int x, int z) { biomes[0]++; return "Tile.Forest_Swamp"; }
        };
        check(CabinSites.find(1L, 0, 0, counting, Set.of("Forest_Fir"), Set.of("Forest_Swamp"), new CabinSites.Obstacles(List.of(), List.of(), List.of()), null).isEmpty(),
                "no site in zone 4");
        int side = WorldStationPlanner.LAND_CELL / CabinSites.CABIN_STEP;
        check(biomes[0] == zones[0] && biomes[0] <= side * side, "one biome read and one zone read per swamp point: " + biomes[0] + " and " + zones[0]);
        biomes[0] = 0;
        zones[0] = 0;
        TerrainProbe plains = new TerrainProbe() {
            public int height(int x, int z) { return 120; }
            public String zone(int x, int z) { zones[0]++; return "Zone1_Tier1"; }
            public String biome(int x, int z) { biomes[0]++; return "Tile.Plains_Shire"; }
        };
        CabinSites.find(1L, 0, 0, plains, Set.of("Forest_Fir"), Set.of("Forest_Swamp"), new CabinSites.Obstacles(List.of(), List.of(), List.of()), null);
        check(zones[0] == 0, "no zone read for a biome that is neither forest nor swamp: " + zones[0]);
    }

    static void waterUnderTheFootprintIsRefused() {
        int r = CabinSites.CABIN_RADIUS + 4;
        check(!CabinSites.flatAndDry(wetProbe((x, z) -> Math.abs(x - 4) < 3 && Math.abs(z) < 3), 0, 0, r, true), "water at the foot of the house");
        check(!CabinSites.flatAndDry(wetProbe((x, z) -> x >= 8 && x <= 12 && Math.abs(z) < 5), 0, 0, r, true), "water within two blocks of the footprint");
        check(!CabinSites.flatAndDry(wetProbe((x, z) -> x == 0 && z == 0), 0, 0, r, true), "water at the centre");
    }

    /** A puddle of one column between the samples of the relief grid (every 4 blocks from the edge of the disc) still refuses a swamp site. */
    static void swampPuddleBetweenReliefSamplesIsRefused() {
        int r = CabinSites.CABIN_RADIUS + 4;
        // the relief grid reads dx = -20, -16, ..., 20: (2, 2), (-6, 10) and (14, -2) are between its samples, inside the square of the house plus two
        for (int[] p : new int[][] {{2, 2}, {-6, 10}, {14, -2}}) {
            TerrainProbe puddle = wetProbe((x, z) -> x == p[0] && z == p[1]);
            check(!CabinSites.flatAndDry(puddle, 0, 0, r, true), "a puddle at " + p[0] + "," + p[1] + " refuses the swamp site");
        }
        // the same puddle outside the square is tolerated, and a forest site is read as before
        check(CabinSites.flatAndDry(wetProbe((x, z) -> x == 18 && z == 2), 0, 0, r, true), "a puddle outside the square is tolerated");
    }

    static void swampBeltNeedsSixtyPercent() {
        Set<String> swamp = Set.of("Forest_Swamp");
        // swamp on the west of x = edge only: the share of the belt that is swamp decides
        for (int edge = -60; edge <= 60; edge += 6) {
            int e = edge;
            TerrainProbe half = new TerrainProbe() {
                public int height(int x, int z) { return 116; }
                public String zone(int x, int z) { return "Zone1_Tier1"; }
                public String biome(int x, int z) { return x < e ? "Tile.Forest_Swamp" : "Tile.Plains_Shire"; }
            };
            ForestBelt.Verdict v = ForestBelt.check(half, swamp, 0, 0, CabinSites.CABIN_RADIUS, ForestBelt.SWAMP_SHARE_PERCENT);
            check(v.enough() == (v.forest() * 100 >= v.total() * ForestBelt.SWAMP_SHARE_PERCENT), "the verdict follows the 60 % share: " + v);
            eq(v.needed(), (v.total() * ForestBelt.SWAMP_SHARE_PERCENT + 99) / 100);
        }
        TerrainProbe allSwamp = wetProbe((x, z) -> false);
        check(ForestBelt.check(allSwamp, swamp, 0, 0, CabinSites.CABIN_RADIUS, ForestBelt.SWAMP_SHARE_PERCENT).enough(), "a full swamp belt");
        // 70 % of the belt: enough for a swamp (60 %), not for a forest (80 %)
        int[] n = {0};
        TerrainProbe seventy = new TerrainProbe() {
            public int height(int x, int z) { return 116; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { return n[0]++ % 10 < 7 ? "Tile.Forest_Swamp" : "Tile.Plains_Shire"; }
        };
        check(ForestBelt.check(seventy, swamp, 0, 0, CabinSites.CABIN_RADIUS, ForestBelt.SWAMP_SHARE_PERCENT).enough(), "70 % of swamp is enough for a witch house");
        n[0] = 0;
        check(!ForestBelt.check(seventy, swamp, 0, 0, CabinSites.CABIN_RADIUS).enough(), "70 % is not enough for a cabin");
    }

    /** A cabin of the registry read again keeps its type and its layout: the type of a built dwelling decides, not the biome of its site. */
    static void existingCabinsKeepTheirType() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        try {
            existingCabinsKeepTheirTypeIn(tmp);
        } finally {
            GeneratedVillages.get().load(tmp.resolve("none"));
            try (var walk = Files.walk(tmp)) {
                for (Path f : (Iterable<Path>) walk.sorted(java.util.Comparator.reverseOrder())::iterator) {
                    Files.deleteIfExists(f);
                }
            }
        }
    }

    /**
     * /orbishorizon station forcevillage cabin|witch: the argument names the kind, a forced witch house stays one on any biome (and a
     * forced cabin stays a cabin in a swamp), the flag survives the registry, and a forced dwelling leaves its cell free.
     */
    static void forcedDwellingsKeepTheirKind() throws Exception {
        eq(GenerationListener.Forcing.CABIN, WorldgenCommands.forcing("cabin"));
        eq(GenerationListener.Forcing.WITCH, WorldgenCommands.forcing(" Witch "));
        eq(GenerationListener.Forcing.VILLAGE, WorldgenCommands.forcing("village"));
        eq(GenerationListener.Forcing.HAMLET, WorldgenCommands.forcing("hamlet"));
        check(WorldgenCommands.forcing("castle") == null && WorldgenCommands.forcing(null) == null, "unknown kind refused");
        check(GenerationListener.Forcing.WITCH.dwelling() && GenerationListener.Forcing.CABIN.dwelling() && !GenerationListener.Forcing.VILLAGE.dwelling(),
                "dwelling kinds");
        Path tmp = Files.createTempDirectory("villages");
        try {
            VillageAssets.Loaded assets = dwellingAssets();
            GeneratedVillages vr = GeneratedVillages.get();
            vr.load(tmp);
            GeneratedVillages.Entry witch = vr.add("w", 0, 0, 5L, GeneratedVillages.Kind.CABIN, List.of(new int[] {500, 600}), null, null, null, null,
                    false, "Forest_Fir", true, true);
            GeneratedVillages.Entry cabin = vr.add("w", 1, 0, 5L, GeneratedVillages.Kind.CABIN, List.of(new int[] {2500, 600}), null, null, null, null,
                    false, "Forest_Swamp", true, false);
            check(!vr.hasCabin("w", 0, 0) && !vr.hasCabin("w", 1, 0), "a forced dwelling leaves its cell free");
            vr.load(tmp);
            GeneratedVillages.Entry w2 = vr.entries("w").get(0), c2 = vr.entries("w").get(1);
            check(w2.forced && w2.witch && c2.forced && !c2.witch, "forced and witch flags read back");
            check(GenerationListener.isWitchHouse(w2, dwellingProbe(500, 600, 1000, false, "Zone4_Tier4"), assets.catalog()), "a forced witch house in a forest");
            check(!GenerationListener.isWitchHouse(c2, dwellingProbe(2500, 600, 1000, true, "Zone1_Tier1"), assets.catalog()), "a forced cabin in a swamp");
            VillagePlan plan = CabinPlanner.plan(5L, 0, 0, 500, 600, "Zone4_Tier4", true, assets.catalog(), assets.templates());
            eq(CabinPlanner.WITCH_TYPE, plan.buildings().get(0).type());
        } finally {
            GeneratedVillages.get().load(tmp.resolve("none"));
            try (var walk = Files.walk(tmp)) {
                for (Path f : (Iterable<Path>) walk.sorted(java.util.Comparator.reverseOrder())::iterator) {
                    Files.deleteIfExists(f);
                }
            }
        }
    }

    private static void existingCabinsKeepTheirTypeIn(Path tmp) throws Exception {
        VillageAssets.Loaded assets = dwellingAssets();
        // a swamp at the site of a cabin built before the witch houses: the entry stays a cabin
        TerrainProbe swampAtSite = dwellingProbe(500, 600, 1000, true, "Zone1_Tier1");
        GeneratedVillages vr = GeneratedVillages.get();
        vr.load(tmp);
        GeneratedVillages.Entry cabin = vr.add("w", 0, 0, 5L, GeneratedVillages.Kind.CABIN, List.of(new int[] {500, 600}), null, null, null, null, false, "Forest_Fir");
        vr.addBuilt(cabin, new GeneratedVillages.Built("cabin", "Village/Cabin/Cabin_001.prefab.json", 490, 70, 590, Rotation.Ninety, List.of()));
        GeneratedVillages.Entry witch = vr.add("w", 1, 0, 5L, GeneratedVillages.Kind.CABIN, List.of(new int[] {2500, 600}), null, null, null, null, false, "Forest_Swamp");
        vr.addBuilt(witch, new GeneratedVillages.Built("witch", "Village/Witch/Witch_001.prefab.json", 2490, 70, 590, Rotation.None, List.of()));
        vr.load(tmp);
        GeneratedVillages.Entry c2 = vr.entries("w").get(0), w2 = vr.entries("w").get(1);
        eq("cabin", c2.buildings.get(0).type());
        eq("Village/Cabin/Cabin_001.prefab.json", c2.buildings.get(0).prefab());
        eq(Rotation.Ninety, c2.buildings.get(0).rotation());
        eq("witch", w2.buildings.get(0).type());
        check(!GenerationListener.isWitchHouse(c2, swampAtSite, assets.catalog()), "a built cabin stays a cabin on a swamp site");
        check(GenerationListener.isWitchHouse(w2, dwellingProbe(2500, 600, 1000, false, "Zone1_Tier1"), assets.catalog()), "a built witch house stays one");
        // a planned entry without buildings follows the biome of its site
        GeneratedVillages.Entry planned = vr.add("w", 2, 0, 5L, GeneratedVillages.Kind.CABIN, List.of(new int[] {500, 2600}), null, null, null, null, false, null);
        check(GenerationListener.isWitchHouse(planned, dwellingProbe(500, 2600, 1000, true, "Zone1_Tier1"), assets.catalog()), "a planned swamp site is a witch house");
        check(!GenerationListener.isWitchHouse(planned, dwellingProbe(500, 2600, 1000, false, "Zone1_Tier1"), assets.catalog()), "a planned forest site is a cabin");
        // the shared registry: one dwelling per cell, a witch house counts as a cabin for the spacing
        eq(GeneratedVillages.Kind.CABIN, w2.kind);
        check(vr.cabins("w", null).stream().anyMatch(p -> p[0] == 2500), "a witch house keeps the cabin spacing");
        check(vr.areas("w").stream().noneMatch(s -> s.x() == 2500), "a witch house is not a village area");
        // the plan of a cabin site is the same as with no witch houses in the catalog
        VillagePlan a = CabinPlanner.plan(3L, 0, 0, 700, 900, "Zone1_Tier1", assets.catalog(), assets.templates());
        VillagePlan b = CabinPlanner.plan(3L, 0, 0, 700, 900, "Zone1_Tier1", cabinAssets().catalog(), cabinAssets().templates());
        eq(a, b);
        eq(CabinPlanner.TYPE, a.buildings().get(0).type());
    }

    static void plainsCellNeverGetsACabin() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        // rough plains: no village, no hamlet, and no forest for a cabin
        TerrainProbe rough = biomeProbe(x -> "Plains_Shire", (x, z) -> 100 + Math.floorMod(x * 7 + z * 13, 31));
        for (long seed = 1; seed <= 4; seed++) {
            VillagePlanning.Outcome o = VillagePlanning.planCell(seed, 0, 0, rough, assets, servedCell(0, 0), List.of(), true, (cx, cz) -> false,
                    List.of(), List.of(), NO_CABIN_YET);
            check(o.cabin() == null, "no cabin on plains");
            VillagePlanning.Outcome flat = VillagePlanning.planCell(seed, 0, 0, biomeProbe(x -> "Plains_Shire", (x, z) -> 120), assets, List.of(), List.of(), true,
                    (cx, cz) -> false, List.of(), List.of(), NO_CABIN_YET);
            check(flat.kind() != null && flat.cabin() == null, "a settlement on flat plains, never a cabin");
        }
        VillagePlanning.Outcome swamp = VillagePlanning.planCell(1L, 0, 0, biomeProbe(x -> "Tile.Forest_Swamp", (x, z) -> 120), assets, servedCell(0, 0), List.of(), true,
                (cx, cz) -> false, List.of(), List.of(), NO_CABIN_YET);
        check(swamp.cabin() == null, "a forest that is not in forestBiomes gets no cabin");
    }

    static void cabinsKeepTheirSpacingOverManySeeds() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        TerrainProbe woods = woodsProbe(256, 0, 95);
        int half = StationClearance.half(com.keepkoolz.orbishorizon.api.StationKinds.AIR);
        int cabinsSeen = 0, stationsSeen = 0;
        for (long seed = 1; seed <= 4; seed++) {
            List<int[]> air = new java.util.ArrayList<>();
            List<int[]> cabins = new java.util.ArrayList<>();
            List<VillagePlan> cabinPlans = new java.util.ArrayList<>();
            List<StationClearance.Settlement> withCabins = new java.util.ArrayList<>();
            List<VillagePlan> settlements = new java.util.ArrayList<>();
            List<int[]> villages = new java.util.ArrayList<>();
            List<int[]> stationSites = new java.util.ArrayList<>();
            for (int cx = 0; cx < 3; cx++) {
                for (int cz = 0; cz < 3; cz++) {
                    List<StationClearance.Settlement> areas = new java.util.ArrayList<>();
                    for (int i = 0; i < settlements.size(); i++) {
                        areas.add(new StationClearance.Settlement(villages.get(i)[0], villages.get(i)[1], settlements.get(i), 0));
                    }
                    VillagePlanning.Outcome o = VillagePlanning.planCell(seed, cx, cz, woods, assets, air, villages, true, (a, b) -> false,
                            List.of(), List.of(), new VillagePlanning.CabinContext(cabins, areas, withCabins, stationSites, false));
                    if (o.kind() != null) {
                        villages.add(o.sites().get(0));
                        settlements.add(o.plan());
                        check(CabinSites.clearOfCabins(o.plan(), cabins), "a village keeps CABIN_CLEARANCE from the cabins");
                    }
                    if (o.station() != null) {
                        air.add(new int[] {o.station().x(), o.station().z()});
                        stationSites.add(new int[] {o.station().x(), o.station().z()});
                        for (WorldStationPlanner.Site f : o.station().fallbacks()) {
                            stationSites.add(new int[] {f.x(), f.z()});
                        }
                        stationsSeen++;
                    }
                    if (o.cabin() != null) {
                        int[] s = o.cabin().sites().get(0);
                        cabins.add(s);
                        cabinPlans.add(o.cabin().plan());
                        withCabins.add(new StationClearance.Settlement(s[0], s[1], null, CabinSites.stationReach()));
                        cabinsSeen++;
                    }
                }
            }
            for (int i = 0; i < cabins.size(); i++) {
                VillagePlan.Placed b = cabinPlans.get(i).buildings().get(0);
                for (int j = i + 1; j < cabins.size(); j++) {
                    check(Math.hypot(cabins.get(i)[0] - cabins.get(j)[0], cabins.get(i)[1] - cabins.get(j)[1]) >= CabinSites.CABIN_SPACING, "two cabins 200 blocks apart");
                }
                for (int[] a : stationSites) {
                    check(CabinSites.gap(b.minX(), b.maxX(), b.minZ(), b.maxZ(), a[0] - half, a[0] + half, a[1] - half, a[1] + half) >= CabinSites.CABIN_CLEARANCE,
                            "a cabin 150 blocks from every site of a station, fallbacks included (seed " + seed + ")");
                }
                for (VillagePlan v : settlements) {
                    for (VillagePlan.Placed vb : v.buildings()) {
                        check(CabinSites.gap(b.minX(), b.maxX(), b.minZ(), b.maxZ(), vb.minX(), vb.maxX(), vb.minZ(), vb.maxZ()) >= CabinSites.CABIN_CLEARANCE,
                                "a cabin 150 blocks from a village building");
                    }
                }
            }
        }
        check(cabinsSeen >= 8 && stationsSeen > 0, "cabins and stations share the woods: " + cabinsSeen + " cabins, " + stationsSeen + " stations");
        System.out.println("trapper cabins over 36 forest cells: " + cabinsSeen + " cabins, " + stationsSeen + " lone stations");
        // the spacing itself
        CabinSites.Obstacles one = new CabinSites.Obstacles(List.of(new StationClearance.Station(1000, 0, 20)), List.of(), List.of(new int[] {0, 0}));
        check(CabinSites.keeps(0, 199, CabinSites.CABIN_HALF, one) != null && CabinSites.keeps(0, 200, CabinSites.CABIN_HALF, one) == null, "CABIN_SPACING");
        int edge = 1000 - 20 - CabinSites.CABIN_CLEARANCE - CabinSites.CABIN_HALF;
        check(CabinSites.keeps(edge, 0, CabinSites.CABIN_HALF, one) == null && CabinSites.keeps(edge + 1, 0, CabinSites.CABIN_HALF, one) != null, "CABIN_CLEARANCE to a station");
    }

    static void stationNeededByTheNetworkIsNeverReplaced() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        TerrainProbe woods = woodsProbe(256, 0, 95);
        for (long seed = 1; seed <= 6; seed++) {
            VillagePlanning.Outcome before = VillagePlanning.planCell(seed, 0, 0, woods, assets, List.of(), List.of(), true, (a, b) -> false, List.of(), List.of());
            VillagePlanning.Outcome now = VillagePlanning.planCell(seed, 0, 0, woods, assets, List.of(), List.of(), true, (a, b) -> false, List.of(), List.of(), NO_CABIN_YET);
            check(before.station() != null, "the cell needs its station");
            eq(before.station(), now.station());
            // a cabin that would hold the whole cell gives way: the station is the one the network needs
            List<StationClearance.Settlement> everywhere = List.of(new StationClearance.Settlement(768, 768, null, 4000));
            VillagePlanning.Outcome held = VillagePlanning.planCell(seed, 0, 0, woods, assets, List.of(), List.of(), true, (a, b) -> false, List.of(), List.of(),
                    new VillagePlanning.CabinContext(List.of(new int[] {768, 768}), List.of(), everywhere));
            eq(before.station(), held.station());
        }
    }

    static void settlementsAreUnchangedWithoutCabins() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        List<TerrainProbe> probes = List.of(biomeProbe(x -> "Plains_Shire", (x, z) -> 120), woodProbe((x, z) -> true, "Plains_Shire", null),
                woodsProbe(256, 0, 95), woodProbe((x, z) -> Math.hypot(x - 768, z - 768) < 400, "Plains_Shire", null));
        for (TerrainProbe p : probes) {
            for (long seed = 1; seed <= 3; seed++) {
                VillagePlanning.Outcome before = VillagePlanning.planCell(seed, 0, 0, p, assets, List.of(), List.of(), true, (a, b) -> false, List.of(), List.of());
                VillagePlanning.Outcome now = VillagePlanning.planCell(seed, 0, 0, p, assets, List.of(), List.of(), true, (a, b) -> false, List.of(), List.of(), NO_CABIN_YET);
                eq(before.kind(), now.kind());
                eq(before.sites().stream().map(java.util.Arrays::toString).toList(), now.sites().stream().map(java.util.Arrays::toString).toList());
                eq(before.plan(), now.plan());
                eq(before.station(), now.station());
                check(now.kind() == null || now.cabin() == null, "a cabin only in a cell without settlement");
            }
        }
        // the portal village too, with no cabin in its way
        TerrainProbe plains = biomeProbe(x -> "Plains_Shire", (x, z) -> 120);
        VillagePlanning.Outcome a = VillagePlanning.planPortal(1L, 768, 768, plains, assets, List.of(), List.of(), true, (x, z) -> false, List.of());
        VillagePlanning.Outcome b = VillagePlanning.planPortal(1L, 768, 768, plains, assets, List.of(), List.of(), true, (x, z) -> false, List.of(), List.of());
        check(a != null && b != null, "a portal village on plains");
        eq(a.plan(), b.plan());
        // a cabin in the middle of the village keeps it away, by CABIN_CLEARANCE only
        VillagePlan.Placed first = a.plan().buildings().get(0);
        check(!CabinSites.clearOfCabins(a.plan(), List.<int[]>of(new int[] {first.minX(), first.minZ()})), "a cabin on a building");
        int far = first.maxX() + CabinSites.CABIN_CLEARANCE + CabinSites.CABIN_HALF + 200;
        check(CabinSites.clearOfCabins(a.plan(), List.<int[]>of(new int[] {a.plan().maxX() + CabinSites.CABIN_CLEARANCE + CabinSites.CABIN_HALF, first.minZ()})),
                "a cabin past CABIN_CLEARANCE does not stop the village (" + far + ")");
        VillagePlanning.Outcome away = VillagePlanning.planPortal(1L, 768, 768, plains, assets, List.of(), List.of(), true, (x, z) -> false, List.of(),
                List.<int[]>of(new int[] {first.minX(), first.minZ()}));
        check(away == null || CabinSites.clearOfCabins(away.plan(), List.<int[]>of(new int[] {first.minX(), first.minZ()})), "the portal village moves off the cabin");
    }

    static void cabinRegistryAndBiomeArePersisted() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages vr = GeneratedVillages.get();
        vr.load(tmp);
        GeneratedVillages.Entry cabin = vr.add("w", 0, 0, 5L, GeneratedVillages.Kind.CABIN, List.of(new int[] {100, 100}, new int[] {400, 100}), null, null,
                null, null, false, "Forest_Fir");
        GeneratedVillages.Entry hamlet = vr.add("w", 1, 0, 5L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {2000, 0}), null, null, null, null, false, "Plains_Shire");
        GeneratedVillages.Entry old = vr.add("w", 2, 0, 5L, GeneratedVillages.Kind.VILLAGE, List.of(new int[] {5000, 0}));
        check(vr.positions("w", false).stream().noneMatch(p -> p[0] == 100), "a cabin is not in the spacing of the settlements");
        eq(1, vr.cabins("w", null).size());
        eq(0, vr.cabins("w", cabin).size());
        check(vr.areas("w").stream().noneMatch(s -> s.x() == 100), "a cabin is not an area cabins keep away from");
        check(vr.settlements("w").stream().anyMatch(s -> s.x() == 100 && s.reach() == CabinSites.stationReach()), "a station keeps away from a cabin");
        check(vr.settlements("w", false).stream().noneMatch(s -> s.x() == 100), "unless the cabins are left out");
        check(!GeneratedVillages.plansVillage(cabin) && GeneratedVillages.drawnKind(cabin) == GeneratedVillages.Kind.CABIN, "a cabin is drawn as a cabin");
        vr.load(tmp);
        GeneratedVillages.Entry c2 = vr.entries("w").get(0);
        eq(GeneratedVillages.Kind.CABIN, c2.kind);
        eq("Forest_Fir", c2.biome);
        eq("Plains_Shire", vr.entries("w").get(1).biome);
        check(vr.entries("w").get(2).biome == null, "an entry without biome reads null");
        check(vr.advance(c2), "the cabin moves to its next site");
        eq(GeneratedVillages.Kind.CABIN, c2.kind);
        check(c2.biome == null, "the biome of the next site is read when it is planned");
        vr.setBiome(c2, "Forest_Birch");
        vr.load(tmp);
        eq("Forest_Birch", vr.entries("w").get(0).biome);
        eq(1, vr.entries("w").get(0).active);
        // an old file without the biome field still loads
        Path older = Files.createTempDirectory("villages");
        Files.writeString(older.resolve("generated-villages.json"), "{\"version\":1,\"entries\":[{\"world\":\"w\",\"cellX\":0,\"cellZ\":0,\"seed\":1,\"kind\":\"HAMLET\","
                + "\"state\":\"PLANNED\",\"step\":0,\"active\":0,\"sites\":[{\"x\":1,\"z\":2}],\"buildings\":[]}]}");
        vr.load(older);
        eq(1, vr.entries("w").size());
        check(vr.entries("w").get(0).biome == null, "old file: no biome");
        check(hamlet != null && old != null, "entries added");
        // the build: one building is enough for a cabin
        eq(1, VillageBuilder.minBuildings(GeneratedVillages.Kind.CABIN));
        eq(VillageBuilder.MIN_BUILDINGS, VillageBuilder.minBuildings(GeneratedVillages.Kind.HAMLET));
        eq(VillageBuilder.Verdict.KEEP, VillageBuilder.verdict(false, false, 1, false, 1));
        eq(VillageBuilder.Verdict.REFUSE, VillageBuilder.verdict(false, false, 0, false, 1));
        eq(VillageBuilder.Verdict.REFUSE, VillageBuilder.verdict(false, false, 1, false));
        eq("Generated cabin", VillageBuilder.logName(c2));
        GeneratedVillages.Entry witch = vr.add("w", 5, 5, 3L, GeneratedVillages.Kind.CABIN, List.of(new int[] {4000, 4000}));
        vr.addBuilt(witch, new GeneratedVillages.Built("witch", "Village/Witch/Witch_001.prefab.json", 3990, 70, 3990, Rotation.None, List.of()));
        eq("Generated witch house", VillageBuilder.logName(witch));
    }

    static void plannedCommandFindsCabins() throws Exception {
        eq(WorldgenCommands.Target.CABIN, WorldgenCommands.Target.of("Cabin"));
        eq("cabin", WorldgenCommands.kindWord(GeneratedVillages.Kind.CABIN));
        eq("transit.cmd.stateMasculine.", WorldgenCommands.stateKey("cabin"));
        eq("transit.cmd.stateMasculine.", WorldgenCommands.stateKey("witch"));
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages vr = GeneratedVillages.get();
        vr.load(tmp);
        GeneratedVillages.Entry hamlet = vr.add("w", 0, 0, 1L, GeneratedVillages.Kind.HAMLET, List.of(new int[] {100, 0}));
        GeneratedVillages.Entry cabin = vr.add("w", 1, 0, 1L, GeneratedVillages.Kind.CABIN, List.of(new int[] {900, 0}));
        List<GeneratedVillages.Entry> all = vr.entries("w");
        eq(hamlet, WorldgenCommands.nearestUnbuiltVillage(all, 0, 0, WorldgenCommands.Target.ANY));
        eq(cabin, WorldgenCommands.nearestUnbuiltVillage(all, 0, 0, WorldgenCommands.Target.CABIN));
        check(WorldgenCommands.nearestUnbuiltVillage(all, 1000, 0, WorldgenCommands.Target.HAMLET) == hamlet, "a hamlet target skips the cabin");
        check(WorldgenCommands.nearestUnbuiltVillage(all, 1000, 0, WorldgenCommands.Target.VILLAGE) == null, "a village target skips the cabin");
        GeneratedStations sr = GeneratedStations.get();
        sr.load(tmp);
        sr.add("w", new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 400, 0, Rotation.None, false));
        check(WorldgenCommands.nearestUnbuilt(sr.entries("w"), 0, 0, WorldgenCommands.Target.CABIN) == null, "no station for a cabin target");
    }

    static void cabinStaysAfterARestart() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        // a village with its layout in memory, and a cabin accepted 150 blocks from its nearest building
        VillagePlan village = VillagePlanner.plan(1L, 0, 0, 768, 768, true, "Zone1_Tier1", assets.catalog(), assets.templates());
        check(village != null, "a village layout");
        int east = village.buildings().stream().mapToInt(VillagePlan.Placed::maxX).max().getAsInt();
        VillagePlan cabin = CabinPlanner.plan(1L, 0, 0, east + CabinSites.CABIN_CLEARANCE + CabinSites.CABIN_HALF + 2, 768, "Zone1_Tier1", assets.catalog(), assets.templates());
        StationClearance.Settlement inMemory = new StationClearance.Settlement(768, 768, village, VillageSites.VILLAGE_RADIUS + VillagePlanning.OLD_REACH);
        StationClearance.Settlement afterRestart = new StationClearance.Settlement(768, 768, null, VillageSites.VILLAGE_RADIUS + VillagePlanning.OLD_REACH);
        check(CabinSites.keeps(cabin, new CabinSites.Obstacles(List.of(), List.of(inMemory), List.of())) == null, "accepted beside the village layout");
        check(CabinSites.keeps(cabin, new CabinSites.Obstacles(List.of(), List.of(afterRestart), List.of())) != null,
                "control: the square of a village without layout is wider than the layout");
        // replanned after a restart, in either order: the village layout back first or not yet
        check(CabinSites.keepsOnReplan(cabin, new CabinSites.Obstacles(List.of(), List.of(afterRestart), List.of())) == null, "the cabin stays before the village is replanned");
        check(CabinSites.keepsOnReplan(cabin, new CabinSites.Obstacles(List.of(), List.of(inMemory), List.of())) == null, "and after it");
        // stations and other cabins still count, by their exact positions
        int[] c = {(cabin.buildings().get(0).minX() + cabin.buildings().get(0).maxX()) / 2, 768};
        check(CabinSites.keepsOnReplan(cabin, new CabinSites.Obstacles(List.of(), List.of(), List.<int[]>of(new int[] {c[0] + 100, c[1]}))) != null, "another cabin counts");
        check(CabinSites.keepsOnReplan(cabin, new CabinSites.Obstacles(List.of(new StationClearance.Station(c[0] + 100, c[1], 20)), List.of(), List.of())) != null, "a station counts");
    }

    static void stationMovesAndRevivesBeforeCabins() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages vr = GeneratedVillages.get();
        vr.load(tmp);
        GeneratedStations sr = GeneratedStations.get();
        sr.load(tmp);
        // a lone station whose fallback sites all lie within the clearance of a cabin planned beside it, not started
        GeneratedVillages.Entry cabin = vr.add("w", 0, 0, 1L, GeneratedVillages.Kind.CABIN, List.of(new int[] {500, 500}));
        WorldStationPlanner.PlannedSite planned = new WorldStationPlanner.PlannedSite(com.keepkoolz.orbishorizon.api.StationKinds.AIR, 100, 100, Rotation.None, false,
                List.of(new WorldStationPlanner.Site(500, 400, Rotation.None), new WorldStationPlanner.Site(400, 500, Rotation.None)));
        GeneratedStations.Entry station = sr.add("w", planned, GeneratedStations.Origin.LAND);
        check(GeneratedVillages.yields(cabin), "a cabin not started gives way");
        check(vr.settlements("w", false).isEmpty(), "a cabin that gives way is not in the station's way");
        check(!GenerationListener.moveToNextSite(sr, station, List.of(), vr.settlements("w", true)), "control: with the cabin in the way, no fallback fits");
        // the move (old terrain, refused site) keeps the station: the cabin is moved off its new site afterwards
        GeneratedStations.Entry again = sr.add("w", planned, GeneratedStations.Origin.LAND);
        check(GenerationListener.moveToNextSite(sr, again, List.of(), GenerationListener.settlementsFor(again, "w")), "the station moves to its fallback");
        eq(1, again.active);
        // revived the same way
        GeneratedStations.Entry abandoned = sr.add("w", planned, GeneratedStations.Origin.LAND);
        sr.abandon(abandoned, GeneratedStations.Reason.OLD_TERRAIN);
        // its main site is now within BALLOON_SPACING of another station: only a fallback can take it up
        List<int[]> other = List.<int[]>of(new int[] {-400, -400});
        eq(-1, GenerationListener.firstFittingSite(abandoned, other, vr.settlements("w", true)));
        eq(1, GenerationListener.firstFittingSite(abandoned, other, vr.settlements("w", false)));
        // a cabin that has written its ground no longer gives way, and keeps the room of a hamlet building
        vr.setStep(cabin, 1);
        check(!GeneratedVillages.yields(cabin), "a started cabin stays");
        check(vr.settlements("w", false).stream().anyMatch(t -> t.x() == 500 && t.reach() == CabinSites.CABIN_HALF), "a started cabin keeps its building room");
        // every site of a planned station counts for a cabin
        check(sr.allSites("w", com.keepkoolz.orbishorizon.api.StationKinds.AIR).stream().anyMatch(p -> p[0] == 500 && p[1] == 400), "fallback sites are listed");
        check(vr.hasCabin("w", 0, 0) && !vr.hasCabin("w", 1, 0), "the cell holds its cabin");
    }

    static void portalVillageMovesACabinOnItsDiagonal() throws Exception {
        Path tmp = Files.createTempDirectory("villages");
        GeneratedVillages vr = GeneratedVillages.get();
        vr.load(tmp);
        VillageAssets.Loaded assets = cabinAssets();
        VillagePlan plan = CabinPlanner.plan(1L, 0, 0, 177, 177, "Zone1_Tier1", assets.catalog(), assets.templates());
        GeneratedVillages.Entry cabin = vr.add("w", 0, 0, 1L, GeneratedVillages.Kind.CABIN, List.of(new int[] {177, 177}), plan, null, null, null, false, "Forest_Fir");
        check(GeneratedVillages.displaceable(cabin), "a planned cabin gives way");
        check(GenerationListener.villagesNear(vr.entries("w"), 0, 0, 5000, 5000).contains(cabin), "a cabin on the diagonal of a portal village gives way");
        GeneratedVillages.Entry far = vr.add("w", 1, 0, 1L, GeneratedVillages.Kind.CABIN, List.of(new int[] {300, 0}), plan, null, null, null, false, "Forest_Fir");
        check(!GenerationListener.villagesNear(vr.entries("w"), 0, 0, 5000, 5000).contains(far), "a cabin far enough stays");
    }

    static void villagesAndCabinsKeepTheirRoomInEitherOrder() throws Exception {
        VillageAssets.Loaded assets = cabinAssets();
        TerrainProbe woods = woodsProbe(256, 0, 95);
        // cell 1 is flat plains (a settlement), cells 0 and 2 are fir woods in a swamp (cabins)
        TerrainProbe mixed = new TerrainProbe() {
            public int height(int x, int z) { return 120; }
            public String zone(int x, int z) { return "Zone1_Tier1"; }
            public String biome(int x, int z) { return Math.floorDiv(x, WorldStationPlanner.LAND_CELL) == 1 ? "Plains_Shire" : woods.biome(x, z); }
        };
        int settlementsSeen = 0, cabinsSeen = 0;
        for (int[] order : new int[][] {{0, 1, 2}, {1, 0, 2}, {2, 0, 1}}) {
            for (long seed = 1; seed <= 3; seed++) {
                List<int[]> air = new java.util.ArrayList<>(), cabins = new java.util.ArrayList<>(), villages = new java.util.ArrayList<>();
                List<VillagePlan> plans = new java.util.ArrayList<>(), cabinPlans = new java.util.ArrayList<>();
                List<StationClearance.Settlement> withCabins = new java.util.ArrayList<>();
                for (int cx : order) {
                    List<StationClearance.Settlement> areas = new java.util.ArrayList<>();
                    for (int i = 0; i < plans.size(); i++) {
                        areas.add(new StationClearance.Settlement(villages.get(i)[0], villages.get(i)[1], plans.get(i), 0));
                    }
                    VillagePlanning.Outcome o = VillagePlanning.planCell(seed, cx, 0, mixed, assets, air, villages, true, (a, b) -> false, List.of(), List.of(),
                            new VillagePlanning.CabinContext(cabins, areas, withCabins, air, false));
                    if (o.kind() != null) {
                        villages.add(o.sites().get(0));
                        plans.add(o.plan());
                        settlementsSeen++;
                    }
                    if (o.station() != null) {
                        air.add(new int[] {o.station().x(), o.station().z()});
                    }
                    if (o.cabin() != null) {
                        int[] c = o.cabin().sites().get(0);
                        cabins.add(c);
                        cabinPlans.add(o.cabin().plan());
                        withCabins.add(new StationClearance.Settlement(c[0], c[1], null, CabinSites.stationReach()));
                        cabinsSeen++;
                    }
                }
                for (VillagePlan v : plans) {
                    check(CabinSites.clearOfCabins(v, cabins), "a settlement keeps CABIN_CLEARANCE from the cabins, order " + java.util.Arrays.toString(order));
                    for (VillagePlan c : cabinPlans) {
                        VillagePlan.Placed b = c.buildings().get(0);
                        for (VillagePlan.Placed vb : v.buildings()) {
                            check(CabinSites.gap(b.minX(), b.maxX(), b.minZ(), b.maxZ(), vb.minX(), vb.maxX(), vb.minZ(), vb.maxZ()) >= CabinSites.CABIN_CLEARANCE,
                                    "150 blocks between a cabin and a village building, order " + java.util.Arrays.toString(order));
                        }
                    }
                }
            }
        }
        check(settlementsSeen > 0 && cabinsSeen > 0, "settlements and cabins side by side: " + settlementsSeen + " and " + cabinsSeen);
    }

    private static GeneratedVillages.Built built(int x, int y, int z) {
        return new GeneratedVillages.Built("house_small", "p", x, y, z, Rotation.None, List.of());
    }


    // ---- every village has a food shop ----

    /** The shipped prefabs of the food shops and houses (the tavern too) as templates of the planner, the test boxes for the rest. */
    private static Map<String, BuildingTemplate> foodTemplates() throws Exception {
        Map<String, BuildingTemplate> m = shippedTemplates();
        PrefabAnchors.Result r = PrefabAnchors.parse("Test/tavern", Files.readString(Path.of("worldgen/Server/Prefabs/Village/Tavern/Tavern_001.prefab.json")));
        check(r.template() != null, "the tavern parses: " + r.error());
        m.put("Test/tavern", r.template());
        return m;
    }

    private static boolean hasFood(VillagePlan p, VillageCatalog c) {
        return p.buildings().stream().anyMatch(b -> c.foodTypes().contains(b.type()));
    }

    static void catalogFoodFlag() throws Exception {
        VillageCatalog shipped = VillageCatalog.parse(Files.readString(Path.of("worldgen/Server/Villages/catalog.json")));
        eq(Set.of("tavern", "inn", "bakery"), shipped.foodTypes());
        for (VillageCatalog.BuildingType t : shipped.types()) {
            eq(Set.of("tavern", "inn", "bakery").contains(t.id()), t.food());
        }
        String json = testCatalog("house_small", "H/A");
        check(VillageCatalog.parse(json).foodTypes().isEmpty(), "no flag, no food shop");
        String pub = json.replace("RESIDENTIAL", "PUBLIC").replace("\"id\":\"house_small\"", "\"id\":\"house_small\",\"food\":true");
        eq(Set.of("house_small"), VillageCatalog.parse(pub).foodTypes());
        boolean threw = false;
        try {
            VillageCatalog.parse(json.replace("\"id\":\"house_small\"", "\"id\":\"house_small\",\"food\":true"));
        } catch (IllegalArgumentException e) {
            threw = e.getMessage().contains("PUBLIC");
        }
        check(threw, "a food shop that is not public is refused");
        threw = false;
        try {
            VillageCatalog.parse(pub.replace("\"food\":true", "\"food\":\"yes\""));
        } catch (IllegalArgumentException e) {
            threw = e.getMessage().contains("food");
        }
        check(threw, "a food flag that is not a boolean is refused");
    }

    static void everyVillageHasAFoodShop() throws Exception {
        VillageCatalog catalog = shippedCatalogWithTestVariants();
        Map<String, BuildingTemplate> m = foodTemplates();
        int villages = 0, spareOnly = 0, withSpares = 0;
        for (long seed = 0; seed < 400; seed++) {
            for (String zone : new String[] {"Zone1_Tier1", "Zone3_Tier2"}) {
                for (boolean station : new boolean[] {true, false}) {
                    VillagePlan p = VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768 + (int) (seed % 11) * 40, 768, true, station, zone, catalog, m);
                    if (p == null || !p.village()) {
                        continue;
                    }
                    villages++;
                    check(hasFood(p, catalog), "a village has a food shop, seed " + seed + " " + zone + " station " + station);
                    check(allAnchorsConnected(p), "anchors connected, seed " + seed);
                    withSpares += p.spares().isEmpty() ? 0 : 1;
                    if (p.buildings().stream().filter(b -> catalog.foodTypes().contains(b.type())).count() == 1 && p.buildings().stream()
                            .anyMatch(b -> b.type().equals("bakery")) && p.buildings().stream().noneMatch(b -> b.type().equals("inn") || b.type().equals("tavern"))) {
                        spareOnly++;
                    }
                }
            }
        }
        System.out.println("villages with a food shop: " + villages + " of which " + withSpares + " keep a spare place");
        check(villages > 1000, "enough villages: " + villages);
        check(withSpares > villages * 0.7, "most villages keep a spare place: " + withSpares + " of " + villages);
    }

    static void hamletsKeepTheirDraw() throws Exception {
        VillageCatalog catalog = shippedCatalogWithTestVariants();
        Map<String, BuildingTemplate> m = foodTemplates();
        int without = 0;
        for (long seed = 0; seed < 200; seed++) {
            VillagePlan p = VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768, 768, false, "Zone1_Tier1", catalog, m);
            if (p == null) {
                continue;
            }
            check(!p.village() && p.spares().isEmpty(), "a hamlet has no spare place");
            without += hasFood(p, catalog) ? 0 : 1;
        }
        check(without > 0, "some hamlets have no food shop: " + without);
    }

    static void villageTakesAFoodShopWhenTheDrawnOnesHaveNoPrefab() throws Exception {
        VillageCatalog catalog = shippedCatalogWithTestVariants();
        Map<String, BuildingTemplate> m = foodTemplates();
        m.remove("Test/inn");
        m.remove("Test/tavern");
        int bakeries = 0, villages = 0;
        for (long seed = 0; seed < 400; seed++) {
            VillagePlan p = VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768, 768, true, "Zone1_Tier1", catalog, m);
            if (p == null || !p.village()) {
                continue;
            }
            villages++;
            check(hasFood(p, catalog), "the bakery stands in for the missing inn, seed " + seed);
            eq(p, VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768, 768, true, "Zone1_Tier1", catalog, m));
            bakeries += p.buildings().stream().anyMatch(b -> b.type().equals("bakery")) ? 1 : 0;
        }
        eq(villages, bakeries);
        // no food prefab at all: nothing to place, the village is kept
        m.remove("Test/bakery");
        VillagePlan none = VillagePlanner.plan(5, 5, 0, 768, 768, true, "Zone1_Tier1", catalog, m);
        check(none != null && !hasFood(none, catalog) && none.spares().isEmpty(), "without any food prefab the village has none");
    }

    static void foodSparesStandOnHouseSlots() throws Exception {
        VillageCatalog catalog = shippedCatalogWithTestVariants();
        Map<String, BuildingTemplate> m = foodTemplates();
        int plans = 0, spares = 0;
        for (long seed = 0; seed < 150; seed++) {
            VillagePlan p = VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768, 768, true, "Zone1_Tier1", catalog, m);
            if (p == null || !p.village()) {
                continue;
            }
            plans++;
            eq(p.spares(), VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768, 768, true, "Zone1_Tier1", catalog, m).spares());
            check(p.spares().size() <= 8, "few spare places");
            for (VillagePlan.Spare s : p.spares()) {
                spares++;
                check(p.buildings().contains(s.house()), "the house of a spare is in the layout");
                check(!catalog.foodTypes().contains(s.house().type()) && !s.house().type().equals("station"), "a spare replaces a house: " + s.house().type());
                check(catalog.foodTypes().contains(s.food().type()), "a spare is a food shop");
                check(s.food().minX() >= p.minX() + VillagePlan.MARGIN && s.food().maxX() <= p.maxX() - VillagePlan.MARGIN
                        && s.food().minZ() >= p.minZ() + VillagePlan.MARGIN && s.food().maxZ() <= p.maxZ() - VillagePlan.MARGIN, "a spare is inside the area of the layout");
                VillagePlan swapped = VillageFood.with(p, s);
                eq(p.buildings().size(), swapped.buildings().size());
                check(allAnchorsConnected(swapped), "a swapped layout keeps its anchors connected, seed " + seed);
                List<VillagePlan.Placed> b = swapped.buildings();
                for (int i = 0; i < b.size(); i++) {
                    for (int j = i + 1; j < b.size(); j++) {
                        VillagePlan.Placed x = b.get(i), y = b.get(j);
                        check(x.minX() > y.maxX() || x.maxX() < y.minX() || x.minZ() > y.maxZ() || x.maxZ() < y.minZ(),
                                "no two buildings overlap after a swap, seed " + seed + ": " + x.type() + " and " + y.type());
                    }
                }
                Set<Long> roads = new java.util.HashSet<>();
                for (VillagePlan.RoadCell r : p.roads()) {
                    roads.add(key(r.x(), r.z()));
                }
                BuildingTemplate t = m.get(s.food().prefab());
                for (long c : solidColumns(s.food(), t)) {
                    check(!roads.contains(c) || c == key(s.food().anchorX(), s.food().anchorZ()), "no solid column of a spare on a road, seed " + seed);
                }
            }
        }
        System.out.println("spare places over " + plans + " villages: " + spares);
        check(spares > plans * 2, "spare places exist: " + spares);
    }

    /**
     * What the construction does when the ground refuses the food shops: the planner's spare places in the order of the builder, the first
     * whose plot is planned replaces its house, the record of the decision gives the same layout again.
     */
    static void foodShopTakesAHouseSlotWhenItsPlotIsRefused() throws Exception {
        VillageCatalog catalog = shippedCatalogWithTestVariants();
        Map<String, BuildingTemplate> m = foodTemplates();
        PathPainter.ColumnView natural = flatView(120, "Soil_Grass");
        int tried = 0, swappedCount = 0, sameHouseCount = 0;
        for (long seed = 0; seed < 120; seed++) {
            VillagePlan p = VillagePlanner.plan(seed, (int) (seed % 7), (int) (seed % 5) - 2, 768, 768, true, "Zone1_Tier1", catalog, m);
            if (p == null || !p.village() || p.spares().isEmpty()) {
                continue;
            }
            // a plank in the middle of every food shop of the layout: their plots are refused
            List<PathPainter.BlockWrite> planks = new java.util.ArrayList<>();
            for (VillagePlan.Placed b : p.buildings()) {
                if (catalog.foodTypes().contains(b.type())) {
                    planks.add(new PathPainter.BlockWrite((b.minX() + b.maxX()) / 2, 121, (b.minZ() + b.maxZ()) / 2, "Wood_Softwood_Planks"));
                }
            }
            PathPainter.ColumnView view = applied(natural, planks);
            int[] bounds = {p.minX(), p.maxX(), p.minZ(), p.maxZ()};
            boolean[] workable = new boolean[p.buildings().size()];
            for (int i = 0; i < workable.length; i++) {
                VillagePlan.Placed b = p.buildings().get(i);
                Set<Long> feet = footprintsOf(b);
                PlotGround.Work w = PlotGround.plan(b, m.get(b.prefab()), view, PlotGround.Site.of(feet, Set.of(), List.of(b), bounds).protecting());
                workable[i] = w != null;
                if (catalog.foodTypes().contains(b.type())) {
                    check(w == null, "the plank refuses the food shop, seed " + seed);
                }
            }
            tried++;
            List<VillagePlan.Spare> tries = VillageFood.candidates(p, workable);
            eq(tries, VillageFood.candidates(p, workable));
            check(tries.size() <= VillageFood.MAX_TRIES, "a bounded number of tries");
            boolean seenRefused = false;
            for (VillagePlan.Spare s : tries) {
                boolean kept = workable[p.buildings().indexOf(s.house())];
                seenRefused |= !kept;
                check(kept || seenRefused, "kept houses come before refused ones");
            }
            VillagePlan.Spare chosen = null;
            for (VillagePlan.Spare s : tries) {
                Set<Long> feet = new java.util.HashSet<>();
                List<VillagePlan.Placed> list = new java.util.ArrayList<>();
                for (int i = 0; i < p.buildings().size(); i++) {
                    VillagePlan.Placed b = p.buildings().get(i);
                    if (workable[i] && !b.equals(s.house())) {
                        list.add(b);
                    }
                }
                list.add(s.food());
                feet = footprintsOf(list.toArray(new VillagePlan.Placed[0]));
                if (PlotGround.plan(s.food(), m.get(s.food().prefab()), view, PlotGround.Site.of(feet, Set.of(), list, bounds).protecting()) != null) {
                    chosen = s;
                    break;
                }
            }
            if (chosen == null) {
                continue;
            }
            swappedCount++;
            VillagePlan swapped = VillageFood.with(p, chosen);
            check(hasFood(swapped, catalog), "the swap gives a food shop, seed " + seed);
            check(!swapped.buildings().contains(chosen.house()) && swapped.buildings().contains(chosen.food()), "the shop took the place of the house");
            // the record of the decision: the house dropped, the shop with its ground level
            List<String> dropped = new java.util.ArrayList<>();
            for (VillagePlan.Placed b : p.buildings()) {
                if (catalog.foodTypes().contains(b.type())) {
                    dropped.add(VillageBuilder.key(b));
                }
            }
            dropped.add(VillageBuilder.key(chosen.house()));
            Map<String, Integer> grounds = Map.of(VillageBuilder.key(chosen.food()), 120);
            eq(swapped, VillageFood.applied(p, dropped, grounds));
            eq(p, VillageFood.applied(p, List.of(VillageBuilder.key(chosen.house())), Map.of()));
            eq(p, VillageFood.applied(p, List.of(), grounds));
            boolean[] kept = VillageBuilder.keptFlags(swapped.buildings(), dropped, List.of());
            for (int i = 0; i < kept.length; i++) {
                VillagePlan.Placed b = swapped.buildings().get(i);
                check(kept[i] == !catalog.foodTypes().contains(b.type()) || b.equals(chosen.food()), "the food shop of the swap is kept, the refused ones are not");
            }
            sameHouseCount += chosen.house().type().startsWith("house") ? 1 : 0;
        }
        System.out.println("food shop refused: " + tried + " villages, " + swappedCount + " found a house slot");
        check(tried > 50, "villages tried: " + tried);
        check(swappedCount >= tried * 0.9, "the swap finds a slot in most villages: " + swappedCount + " of " + tried);
        eq(swappedCount, sameHouseCount);
    }

    private static void eq(Object expected, Object actual) {
        boolean same = expected instanceof int[] a && actual instanceof int[] c ? java.util.Arrays.equals(a, c) : java.util.Objects.equals(expected, actual);
        if (!same) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
