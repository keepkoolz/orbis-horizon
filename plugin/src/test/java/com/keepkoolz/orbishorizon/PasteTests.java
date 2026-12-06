package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.keepkoolz.orbishorizon.api.BuildingVariation;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Tests of the mod's own paste: the cells of the plan against a reference read from the prefab JSON, slices, resume and budgets. */
final class PasteTests {
    private static final String[] PREFABS = {
            "worldgen/Server/Prefabs/Village/House_Small/House_Small_001.prefab.json",
            "worldgen/Server/Prefabs/Village/Inn/Inn_001.prefab.json",
            "worldgen/Server/Prefabs/Village/Station/Station_001.prefab.json",
    };
    private static final Rotation[] ROTATIONS = {Rotation.None, Rotation.Ninety, Rotation.OneEighty, Rotation.TwoSeventy};
    private static final PrefabRotation[] PREFAB_ROTATIONS = {PrefabRotation.ROTATION_0, PrefabRotation.ROTATION_90, PrefabRotation.ROTATION_180,
            PrefabRotation.ROTATION_270};

    private PasteTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        int[] n = {0};
        T[] tests = {PasteTests::planWritesTheRotatedPrefab, PasteTests::slicesWriteTheSameCellsOnce, PasteTests::budgetsAreRespected,
                PasteTests::resumeWritesTheSameFinalBlocks, PasteTests::variationAndLookAreFoldedIn, PasteTests::lastCellIsWrittenLast,
                PasteTests::fillerCellsKeepOnlyFluidAndComponents, PasteTests::unloadedSectionHoldsThePasteThenSkips,
                PasteTests::attachedBlocksFollowTheBlocksThatHoldThem, PasteTests::anotherBlockTypeDropsTheComponents, PasteTests::droplistsGoToContainersWithComponents,
                PasteTests::liquidsGoAfterTheBlocks, PasteTests::keptCellsSkipTheSwap, PasteTests::skippedCellsAreNotPasted,
                PasteTests::smallChestBecomesLootChest, PasteTests::unlistedChestStaysAndNoLootrChangesNothing, PasteTests::largeChestFreesItsFillerCell,
                PasteTests::largeChestFreesItsFillerCellTurned, PasteTests::lootrCompatNeverThrowsOutsideTheGame};
        String[] names = {"planWritesTheRotatedPrefab", "slicesWriteTheSameCellsOnce", "budgetsAreRespected", "resumeWritesTheSameFinalBlocks",
                "variationAndLookAreFoldedIn", "lastCellIsWrittenLast", "fillerCellsKeepOnlyFluidAndComponents",
                "unloadedSectionHoldsThePasteThenSkips", "attachedBlocksFollowTheBlocksThatHoldThem", "anotherBlockTypeDropsTheComponents", "droplistsGoToContainersWithComponents",
                "liquidsGoAfterTheBlocks", "keptCellsSkipTheSwap", "skippedCellsAreNotPasted",
                "smallChestBecomesLootChest", "unlistedChestStaysAndNoLootrChangesNothing", "largeChestFreesItsFillerCell",
                "largeChestFreesItsFillerCellTurned", "lootrCompatNeverThrowsOutsideTheGame"};
        for (int i = 0; i < tests.length; i++) {
            try {
                tests[i].run();
                n[0]++;
            } catch (Throwable e) {
                System.err.println("FAILED: " + names[i]);
                e.printStackTrace();
                System.exit(1);
            }
        }
        return n[0];
    }

    // ---- a prefab read from the JSON ----

    /** The names of the prefab, numbered in order of appearance. Empty is id 0. */
    private static final class Names implements PastePlan.Blocks {
        final Map<String, Integer> ids = new HashMap<>();
        final List<String> names = new ArrayList<>();
        int loot = -1;

        Names() {
            id0("Empty");
        }

        int id0(String name) {
            return ids.computeIfAbsent(name, k -> {
                names.add(k);
                return names.size() - 1;
            });
        }

        @Override
        public int id(String name) {
            Integer i = ids.get(name);
            return i == null ? -1 : i;
        }

        @Override
        public String name(int id) {
            return names.get(id);
        }

        @Override
        public boolean attached(int id) {
            String n = names.get(id);
            return n.contains("Window") || n.startsWith("Orbis_Chimney");
        }

        @Override
        public int lootChest(int chest, Object holder) {
            return holder != null ? loot : -1;
        }
    }

    private record Json(BsonDocument doc, Names names) {
    }

    private static Json json(String file) throws Exception {
        BsonDocument doc = BsonDocument.parse(Files.readString(Path.of(file)));
        Names names = new Names();
        for (BsonValue v : doc.getArray("blocks")) {
            names.id0(v.asDocument().getString("name").getValue());
        }
        return new Json(doc, names);
    }

    /** What the game's buffer hands the paste for a rotation: the position, rotation index and filler turned by PrefabRotation. */
    private static List<PastePlan.Raw> rawLikeTheGame(Json j, PrefabRotation rot) {
        BsonDocument doc = j.doc();
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        List<PastePlan.Raw> out = new ArrayList<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            int x = b.getNumber("x").intValue() - ax;
            int y = b.getNumber("y").intValue() - ay;
            int z = b.getNumber("z").intValue() - az;
            int rotation = b.containsKey("rotation") ? b.getNumber("rotation").intValue() : 0;
            int filler = b.containsKey("filler") ? b.getNumber("filler").intValue() : 0;
            int support = b.containsKey("support") ? b.getNumber("support").intValue() : 0;
            Object holder = b.containsKey("components") ? "holder@" + x + "," + y + "," + z : null;
            out.add(new PastePlan.Raw(rot.getX(x, z), y, rot.getZ(x, z), j.names().id(b.getString("name").getValue()), rot.getRotation(rotation),
                    rot.getFiller(filler), support, 0, 0, holder));
        }
        return out;
    }

    /** The cells a paste of the prefab must write, computed from the JSON without the paste classes: cell to {block, rotation}. */
    private static Map<Long, int[]> reference(Json j, Rotation rot) {
        BsonDocument doc = j.doc();
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        Map<Long, int[]> out = new HashMap<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            if (b.containsKey("filler") && b.getNumber("filler").intValue() != 0) {
                continue;
            }
            Vector3i p = rot.rotateYaw(new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay,
                    b.getNumber("z").intValue() - az), new Vector3i());
            int idx = b.containsKey("rotation") ? b.getNumber("rotation").intValue() : 0;
            RotationTuple t = RotationTuple.get(idx);
            int turned = RotationTuple.of(t.yaw().add(rot), t.pitch(), t.roll()).index();
            out.put(key(p.x, p.y, p.z), new int[] {j.names().id(b.getString("name").getValue()), turned});
        }
        return out;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 32768) << 40) | ((long) (y + 32768) << 20) | (z + 32768);
    }

    /** A world that remembers what is written in it. */
    private static final class Recorder implements PasteJob.Sink {
        final Map<Long, int[]> blocks = new HashMap<>();
        final Map<Long, Integer> blockWrites = new HashMap<>();
        final List<PastePlan.Entry> order = new ArrayList<>();
        final Set<Long> unloaded = new HashSet<>();
        int slices;
        int unloadedTries;

        @Override
        public void beginSlice() {
            slices++;
        }

        @Override
        public PasteJob.Result write(PastePlan.Entry e) {
            long k = key(e.x(), e.y(), e.z());
            if (unloaded.contains(k)) {
                unloadedTries++;
                return PasteJob.Result.UNLOADED;
            }
            order.add(e);
            if (e.writesBlock()) {
                blocks.put(k, new int[] {e.block(), e.rotation()});
                blockWrites.merge(k, 1, Integer::sum);
            }
            return PasteJob.Result.WRITTEN;
        }
    }

    private static void runAll(PasteJob job, int cells, long nanos) {
        int guard = 0;
        while (!job.done()) {
            int n = job.step(cells, nanos);
            if (n == 0 && !job.done()) {
                throw new AssertionError("no progress");
            }
            if (++guard > 100000) {
                throw new AssertionError("too many slices");
            }
        }
    }

    private static PasteJob job(List<PastePlan.Entry> plan, Recorder r) {
        return new PasteJob(plan, r, new int[] {0, 0, 0});
    }

    // ---- tests ----

    /** The cells written are exactly the origin cells of the rotated prefab, with the block id and the rotation index composed with the paste rotation. */
    static void planWritesTheRotatedPrefab() throws Exception {
        for (String file : PREFABS) {
            Json j = json(file);
            for (int r = 0; r < 4; r++) {
                Map<Long, int[]> expected = reference(j, ROTATIONS[r]);
                List<PastePlan.Raw> raw = rawLikeTheGame(j, PREFAB_ROTATIONS[r]);
                Recorder rec = new Recorder();
                runAll(job(PastePlan.plan(raw, j.names(), null, BuildingVariation.NONE, ROTATIONS[r], null), rec), 64, Long.MAX_VALUE);
                check(expected.size() == rec.blocks.size(), file + " rotation " + r + ": " + expected.size() + " cells expected, " + rec.blocks.size() + " written");
                for (Map.Entry<Long, int[]> e : expected.entrySet()) {
                    int[] got = rec.blocks.get(e.getKey());
                    check(got != null, file + " rotation " + r + ": a cell is missing");
                    check(got[0] == e.getValue()[0], file + " rotation " + r + ": block " + j.names().name(e.getValue()[0]) + " is " + j.names().name(got[0]));
                    check(got[1] == e.getValue()[1], file + " rotation " + r + ": rotation of " + j.names().name(got[0]) + " is " + got[1] + ", expected " + e.getValue()[1]);
                }
                for (int c : rec.blockWrites.values()) {
                    check(c == 1, "a cell is written twice");
                }
            }
        }
    }

    /** Slices of any size write the cells of the one-shot paste, in the same order. */
    static void slicesWriteTheSameCellsOnce() throws Exception {
        Json j = json(PREFABS[1]);
        List<PastePlan.Raw> raw = rawLikeTheGame(j, PrefabRotation.ROTATION_90);
        List<PastePlan.Entry> plan = PastePlan.plan(raw, j.names(), null, BuildingVariation.NONE, Rotation.Ninety, null);
        Recorder whole = new Recorder();
        runAll(job(plan, whole), Integer.MAX_VALUE, Long.MAX_VALUE);
        for (int size : new int[] {1, 7, 100, 1024}) {
            Recorder sliced = new Recorder();
            runAll(job(plan, sliced), size, Long.MAX_VALUE);
            check(sliced.order.equals(whole.order), "slice size " + size + " changes the order");
            check(sliced.blocks.keySet().equals(whole.blocks.keySet()), "slice size " + size + " changes the cells");
            check(sliced.slices == (plan.size() + size - 1) / size, "slice size " + size + ": " + sliced.slices + " slices");
        }
    }

    /** A slice never handles more cells than asked, handles at least one, and stops at once when the time is used up. */
    static void budgetsAreRespected() throws Exception {
        Json j = json(PREFABS[1]);
        List<PastePlan.Entry> plan = PastePlan.plan(rawLikeTheGame(j, PrefabRotation.ROTATION_0), j.names(), null, BuildingVariation.NONE, Rotation.None, null);
        check(plan.size() > 3000, "the inn is large");
        Recorder rec = new Recorder();
        PasteJob job = job(plan, rec);
        int total = 0;
        while (!job.done()) {
            int n = job.step(300, Long.MAX_VALUE);
            check(n >= 1 && n <= 300, "cells in a slice: " + n);
            total += n;
        }
        check(total == plan.size(), "all the cells are handled once");
        check(job.written() == job.total(), "written follows total");
        // no time left: one cell per slice
        Recorder rec2 = new Recorder();
        PasteJob job2 = job(plan, rec2);
        for (int i = 0; i < 25; i++) {
            check(job2.step(1000, 0L) == 1, "an empty time budget still moves by one cell");
        }
        check(job2.written() == 25, "25 slices, 25 cells");
        check(job2.nanos() > 0, "the time is counted");
        // a time budget bounds the slice
        Recorder rec3 = new Recorder();
        PasteJob job3 = job(plan, rec3);
        long start = System.nanoTime();
        job3.step(Integer.MAX_VALUE, 2_000_000L);
        check(System.nanoTime() - start < 200_000_000L, "a slice with 2 ms stops early");
    }

    /** A paste started again after a restart, at any point, leaves the blocks of the whole paste. */
    static void resumeWritesTheSameFinalBlocks() throws Exception {
        Json j = json(PREFABS[1]);
        List<PastePlan.Entry> plan = PastePlan.plan(rawLikeTheGame(j, PrefabRotation.ROTATION_180), j.names(), null, BuildingVariation.NONE, Rotation.OneEighty, null);
        Recorder whole = new Recorder();
        runAll(job(plan, whole), Integer.MAX_VALUE, Long.MAX_VALUE);
        for (int stop : new int[] {1, 500, 1700, plan.size() - 1}) {
            Recorder world = new Recorder();
            PasteJob first = job(plan, world);
            while (first.written() < stop) {
                first.step(Math.min(300, stop - first.written()), Long.MAX_VALUE);
            }
            // the server stops here: the next run builds the plan again and writes it from the first cell
            List<PastePlan.Entry> again = PastePlan.plan(rawLikeTheGame(j, PrefabRotation.ROTATION_180), j.names(), null, BuildingVariation.NONE, Rotation.OneEighty, null);
            runAll(job(again, world), 300, Long.MAX_VALUE);
            check(world.blocks.size() == whole.blocks.size(), "stop at " + stop + ": same number of cells");
            for (Map.Entry<Long, int[]> e : whole.blocks.entrySet()) {
                int[] got = world.blocks.get(e.getKey());
                check(got != null && got[0] == e.getValue()[0] && got[1] == e.getValue()[1], "stop at " + stop + ": a cell differs");
            }
        }
    }

    /** The place look, the swap, the replaced cells and the emptied cells give the blocks the old two-step flow (paste, then rewrite) gave. */
    static void variationAndLookAreFoldedIn() throws Exception {
        Json j = json(PREFABS[0]);
        Names n = j.names();
        // the look turns planks into another wood, the swap turns the other wood's roofs into a third kind
        for (String extra : new String[] {"Wood_Pine_Planks", "Wood_Pine_Roof", "Painting_X", "Rock_Basalt_Bricks"}) {
            n.id0(extra);
        }
        java.util.function.UnaryOperator<String> look = name -> name.equals("Wood_Hardwood_Planks") ? "Wood_Pine_Planks" : name;
        // a decor block of the prefab and a cell to replace, both read from the prefab
        List<PastePlan.Raw> raw = rawLikeTheGame(j, PrefabRotation.ROTATION_90);
        PastePlan.Raw painting = null;
        PastePlan.Raw decor = null;
        PastePlan.Raw decorFiller = null;
        for (PastePlan.Raw r : raw) {
            if (r.filler() == 0 && n.name(r.block()).equals("Furniture_Village_Wardrobe") && decor == null) {
                decor = r;
            }
            if (r.filler() == 0 && n.name(r.block()).equals("Furniture_Village_Window") && painting == null) {
                painting = r;
            }
            if (r.filler() != 0 && n.name(r.block()).equals("Furniture_Village_Wardrobe") && decorFiller == null) {
                decorFiller = r;
            }
        }
        check(painting != null && decor != null && decorFiller != null, "the prefab has the cells the test needs");
        // positions of the variation are in the prefab frame: turn the world cells back by the inverse rotation
        Vector3i paintingAt = Rotation.TwoSeventy.rotateYaw(new Vector3i(painting.x(), painting.y(), painting.z()), new Vector3i());
        Vector3i decorAt = Rotation.TwoSeventy.rotateYaw(new Vector3i(decor.x(), decor.y(), decor.z()), new Vector3i());
        Vector3i fillerAt = Rotation.TwoSeventy.rotateYaw(new Vector3i(decorFiller.x(), decorFiller.y(), decorFiller.z()), new Vector3i());
        BuildingVariation v = new BuildingVariation(name -> name.equals("Wood_Hardwood_Roof") ? "Wood_Pine_Roof" : name,
                Map.of(paintingAt, "Painting_X"), Set.of(decorAt, fillerAt));
        List<PastePlan.Entry> plan = PastePlan.plan(raw, n, look, v, Rotation.Ninety, null);
        Recorder rec = new Recorder();
        runAll(job(plan, rec), 100, Long.MAX_VALUE);
        int planks = 0;
        int roofs = 0;
        for (PastePlan.Raw r : raw) {
            if (r.filler() != 0) {
                continue;
            }
            int[] got = rec.blocks.get(key(r.x(), r.y(), r.z()));
            String name = n.name(r.block());
            if (r == painting) {
                check(got[0] == n.id("Painting_X") && got[1] == r.rotation(), "the replaced cell keeps its rotation");
            } else if (r == decor) {
                check(got[0] == PastePlan.EMPTY_ID, "the emptied decor block is air");
            } else if (name.equals("Wood_Hardwood_Planks")) {
                check(got[0] == n.id("Wood_Pine_Planks"), "the look renames the planks");
                planks++;
            } else if (name.equals("Wood_Hardwood_Roof")) {
                check(got[0] == n.id("Wood_Pine_Roof"), "the swap renames the roof");
                roofs++;
            } else {
                check(got[0] == r.block(), "another block is untouched: " + name);
            }
            check(r == decor || got[1] == r.rotation(), "the rotation stays");
        }
        check(planks > 0 && roofs > 0, "the prefab has planks and roofs");
        int[] gotFiller = rec.blocks.get(key(decorFiller.x(), decorFiller.y(), decorFiller.z()));
        check(gotFiller != null && gotFiller[0] == PastePlan.EMPTY_ID, "the filler cell of a dropped block is emptied too");
        // an unknown name is not written: the block of the prefab stays
        BuildingVariation unknown = new BuildingVariation(name -> name.equals("Wood_Hardwood_Roof") ? "No_Such_Block" : name, Map.of(), Set.of());
        Recorder rec2 = new Recorder();
        runAll(job(PastePlan.plan(raw, n, null, unknown, Rotation.Ninety, null), rec2), 100, Long.MAX_VALUE);
        for (PastePlan.Raw r : raw) {
            if (r.filler() == 0 && n.name(r.block()).equals("Wood_Hardwood_Roof")) {
                check(rec2.blocks.get(key(r.x(), r.y(), r.z()))[0] == r.block(), "an unknown swap leaves the block");
            }
        }
    }

    /**
     * The kept cells of a variation (the floors and stairs inside a building under a stone roof) get the look of the place but never the
     * swap, in every rotation: the sliced paste writes them as the look left them, the other cells of the same block are swapped.
     */
    static void keptCellsSkipTheSwap() throws Exception {
        Json j = json(PREFABS[0]);
        Names n = j.names();
        for (String extra : new String[] {"Rock_Slate_Cobble", "Rock_Slate_Cobble_Stairs", "Wood_Pine_Stairs"}) {
            n.id0(extra);
        }
        java.util.function.UnaryOperator<String> look = name -> name.equals("Wood_Hardwood_Stairs") ? "Wood_Pine_Stairs" : name;
        java.util.function.UnaryOperator<String> swap = name -> switch (name) {
            case "Wood_Hardwood_Planks" -> "Rock_Slate_Cobble";
            case "Wood_Pine_Stairs" -> "Rock_Slate_Cobble_Stairs";
            default -> name;
        };
        for (int r = 0; r < 4; r++) {
            List<PastePlan.Raw> raw = rawLikeTheGame(j, PREFAB_ROTATIONS[r]);
            Rotation back = ROTATIONS[(4 - r) % 4];
            // keep the planks and stairs of the ground floor and the stair flight (y below 3), leave the upper floor to the swap
            Set<Vector3i> kept = new java.util.HashSet<>();
            for (PastePlan.Raw c : raw) {
                String name = n.name(c.block());
                if (c.filler() == 0 && c.y() < 3 && (name.equals("Wood_Hardwood_Planks") || name.equals("Wood_Hardwood_Stairs"))) {
                    kept.add(back.rotateYaw(new Vector3i(c.x(), c.y(), c.z()), new Vector3i()));
                }
            }
            check(!kept.isEmpty(), "the small house has a wooden ground floor and stairs");
            BuildingVariation v = new BuildingVariation(swap, Map.of(), Set.of(), Map.of(), kept);
            Recorder rec = new Recorder();
            runAll(job(PastePlan.plan(raw, n, look, v, ROTATIONS[r], null), rec), 100, Long.MAX_VALUE);
            int keptSeen = 0;
            int swappedSeen = 0;
            for (PastePlan.Raw c : raw) {
                if (c.filler() != 0) {
                    continue;
                }
                String name = n.name(c.block());
                boolean planks = name.equals("Wood_Hardwood_Planks");
                boolean stairs = name.equals("Wood_Hardwood_Stairs");
                if (!planks && !stairs) {
                    continue;
                }
                String got = n.name(rec.blocks.get(key(c.x(), c.y(), c.z()))[0]);
                if (c.y() < 3) {
                    check(got.equals(planks ? "Wood_Hardwood_Planks" : "Wood_Pine_Stairs"), "rotation " + r + ": a kept cell is " + got);
                    keptSeen++;
                } else {
                    check(got.equals(planks ? "Rock_Slate_Cobble" : "Rock_Slate_Cobble_Stairs"), "rotation " + r + ": a cell that is not kept is " + got);
                    swappedSeen++;
                }
            }
            check(keptSeen == kept.size() && swappedSeen > 0, "rotation " + r + ": kept " + keptSeen + ", swapped " + swappedSeen);
        }
    }

    /** The cell named as the last one is the last block written, wherever it stands. */
    static void lastCellIsWrittenLast() throws Exception {
        Json j = json(PREFABS[0]);
        List<PastePlan.Raw> raw = rawLikeTheGame(j, PrefabRotation.ROTATION_0);
        // a cell low in the building
        PastePlan.Raw low = null;
        for (PastePlan.Raw r : raw) {
            if (r.filler() == 0 && r.block() != PastePlan.EMPTY_ID && (low == null || r.y() < low.y())) {
                low = r;
            }
        }
        Recorder rec = new Recorder();
        PasteJob job = job(PastePlan.plan(raw, j.names(), null, BuildingVariation.NONE, Rotation.None, new Vector3i(low.x(), low.y(), low.z())), rec);
        runAll(job, 50, Long.MAX_VALUE);
        PastePlan.Entry lastBlock = null;
        for (PastePlan.Entry e : rec.order) {
            if (e.writesBlock()) {
                lastBlock = e;
            }
        }
        check(lastBlock.x() == low.x() && lastBlock.y() == low.y() && lastBlock.z() == low.z(), "the named cell is the last block");
        int[] last = job.lastCell();
        check(last[0] == low.x() && last[1] == low.y() && last[2] == low.z(), "lastCell reports it");
        // without a named cell the highest layer comes last
        Recorder rec2 = new Recorder();
        runAll(job(PastePlan.plan(raw, j.names(), null, BuildingVariation.NONE, Rotation.None, null), rec2), 50, Long.MAX_VALUE);
        int prevY = Integer.MIN_VALUE;
        for (PastePlan.Entry e : rec2.order) {
            if (e.writesBlock() && !j.names().attached(e.block())) {
                check(e.y() >= prevY, "the plain blocks go from the bottom up");
                prevY = e.y();
            }
        }
    }

    /** The water of an empty cell is written after every block, the walls of its basin included, the named last cell still last. */
    static void liquidsGoAfterTheBlocks() throws Exception {
        Names n = new Names();
        int stone = n.id0("Rock_Stone");
        int water = 7;
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, 0, 0, stone, 0, 0, 0, 0, 0, null),
                new PastePlan.Raw(1, 0, 0, PastePlan.EMPTY_ID, 0, 0, 0, water, 8, null),
                new PastePlan.Raw(2, 0, 0, stone, 0, 0, 0, 0, 0, null),
                new PastePlan.Raw(1, -1, 0, stone, 0, 0, 0, 0, 0, null),
                new PastePlan.Raw(1, 1, 0, PastePlan.EMPTY_ID, 0, 0, 0, 0, 0, null),
                new PastePlan.Raw(1, 2, 0, stone, 0, 0, 0, 0, 0, null));
        List<PastePlan.Entry> plan = PastePlan.plan(raw, n, null, BuildingVariation.NONE, Rotation.None, null);
        eq(6, plan.size());
        PastePlan.Entry tail = plan.get(plan.size() - 1);
        check(tail.fluid() == water && tail.level() == 8 && tail.x() == 1 && tail.y() == 0, "the water goes after the blocks: " + tail);
        List<PastePlan.Entry> named = PastePlan.plan(raw, n, null, BuildingVariation.NONE, Rotation.None, new Vector3i(1, 2, 0));
        check(named.get(named.size() - 1).y() == 2 && named.get(named.size() - 2).fluid() == water, "the named last cell stays last");
    }

    /** The filler cell of a multi-cell block gets no block write: only its fluid and its components. */
    static void fillerCellsKeepOnlyFluidAndComponents() throws Exception {
        Names n = new Names();
        int bed = n.id0("Bed");
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, 0, 0, bed, 3, 0, 0, 0, 0, "origin"),
                new PastePlan.Raw(1, 0, 0, bed, 3, 1024, 0, 2, 5, "filler"),
                new PastePlan.Raw(2, 0, 0, bed, 3, 1024, 0, 0, 0, null));
        List<PastePlan.Entry> plan = PastePlan.plan(raw, n, null, BuildingVariation.NONE, Rotation.None, null);
        int blockWrites = 0;
        int fluidCells = 0;
        int components = 0;
        for (PastePlan.Entry e : plan) {
            if (e.writesBlock()) {
                blockWrites++;
            }
            if (e.fluid() != 0) {
                fluidCells++;
                check(!e.writesBlock() && e.level() == 5, "the fluid of the filler cell is kept");
            }
            if (e.holder() != null) {
                components++;
            }
        }
        check(blockWrites == 1, "one block write for a three cell block");
        check(fluidCells == 1 && components == 2, "fluid and components of the filler cells kept");
        check(plan.get(plan.size() - 1).block() == bed && !plan.get(plan.size() - 1).writesBlock(), "filler entries go after the blocks");
    }

    /** A cell whose section is not in memory holds the paste, which resumes when the section is back, and skips it after the stall limit. */
    static void unloadedSectionHoldsThePasteThenSkips() throws Exception {
        Names n = new Names();
        int stone = n.id0("Rock_Stone");
        List<PastePlan.Raw> raw = new ArrayList<>();
        for (int x = 0; x < 10; x++) {
            raw.add(new PastePlan.Raw(x, 0, 0, stone, 0, 0, 0, 0, 0, null));
        }
        Recorder rec = new Recorder();
        rec.unloaded.add(key(4, 0, 0));
        int[] skipped = {0};
        PasteJob job = job(PastePlan.plan(raw, n, null, BuildingVariation.NONE, Rotation.None, null), rec).onSkip(() -> skipped[0]++);
        check(job.step(100, Long.MAX_VALUE) == 4, "the slice stops at the cell that is not loaded");
        check(job.step(100, Long.MAX_VALUE) == 0 && !job.done(), "it waits");
        rec.unloaded.clear();
        check(job.step(100, Long.MAX_VALUE) == 6 && job.done(), "it resumes at the same cell");
        check(rec.blocks.size() == 10 && skipped[0] == 0, "nothing skipped");
        // a section that never comes back
        Recorder never = new Recorder();
        never.unloaded.add(key(4, 0, 0));
        PasteJob job2 = job(PastePlan.plan(raw, n, null, BuildingVariation.NONE, Rotation.None, null), never).onSkip(() -> skipped[0]++);
        int calls = 0;
        while (!job2.done() && calls < 1000) {
            job2.step(100, Long.MAX_VALUE);
            calls++;
        }
        check(job2.done() && calls <= PasteJob.STALL_LIMIT + 2, "the cell is skipped after the stall limit, " + calls + " calls");
        check(never.blocks.size() == 9 && skipped[0] == 1, "nine cells written, one skip reported once");
    }

    /** Blocks that need a support (torches, windows) are written after the blocks that hold them, across slice boundaries. */
    static void attachedBlocksFollowTheBlocksThatHoldThem() throws Exception {
        Json j = json(PREFABS[1]);
        List<PastePlan.Entry> plan = PastePlan.plan(rawLikeTheGame(j, PrefabRotation.ROTATION_270), j.names(), null, BuildingVariation.NONE, Rotation.TwoSeventy, null);
        int lastPlain = -1;
        int firstAttached = Integer.MAX_VALUE;
        for (int i = 0; i < plan.size(); i++) {
            PastePlan.Entry e = plan.get(i);
            if (!e.writesBlock()) {
                continue;
            }
            if (e.block() != PastePlan.EMPTY_ID && j.names().attached(e.block())) {
                firstAttached = Math.min(firstAttached, i);
            } else {
                lastPlain = i;
            }
        }
        check(firstAttached != Integer.MAX_VALUE, "the inn has windows");
        check(lastPlain < firstAttached, "every plain block comes before the first attached block");
    }

    /** A swapped or replaced cell does not keep the components of the prefab block under its new type. */
    static void anotherBlockTypeDropsTheComponents() throws Exception {
        Names n = new Names();
        int chest = n.id0("Chest_A");
        n.id0("Chest_B");
        int bed = n.id0("Bed");
        n.id0("Painting");
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, 0, 0, chest, 0, 0, 0, 0, 0, "c"), new PastePlan.Raw(1, 0, 0, bed, 0, 0, 0, 0, 0, "b"),
                new PastePlan.Raw(2, 0, 0, bed, 0, 0, 0, 0, 0, "p"));
        BuildingVariation v = new BuildingVariation(name -> name.equals("Chest_A") ? "Chest_B" : name, Map.of(new Vector3i(2, 0, 0), "Painting"), Set.of());
        Map<Integer, Object> holders = new HashMap<>();
        for (PastePlan.Entry e : PastePlan.plan(raw, n, null, v, Rotation.None, null)) {
            holders.put(e.x(), e.holder());
        }
        check(holders.get(0) == null, "a swapped block has no components of the old type");
        check("b".equals(holders.get(1)), "an unchanged block keeps its components");
        check(holders.get(2) == null, "a replaced block has no components of the old type");
    }

    /** A skipped cell (the ground of a round central piece outside its disc) has no entry at all, whatever the rotation; the others stay. */
    static void skippedCellsAreNotPasted() {
        Names n = new Names();
        int gravel = n.id0("Soil_Gravel");
        int stone = n.id0("Rock_Stone");
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, -1, 0, stone, 0, 0, 0, 0, 0, null), new PastePlan.Raw(3, -1, 0, gravel, 0, 0, 0, 0, 0, null),
                new PastePlan.Raw(3, 0, 0, stone, 0, 0, 0, 0, 0, null));
        BuildingVariation v = BuildingVariation.NONE.skipping(Set.of(new Vector3i(3, -1, 0)));
        check(!v.isNone(), "a variation with skipped cells is not nothing");
        Set<Long> cells = new java.util.HashSet<>();
        for (PastePlan.Entry e : PastePlan.plan(raw, n, null, v, Rotation.None, null)) {
            cells.add(key(e.x(), e.y(), e.z()));
        }
        eq(Set.of(key(0, -1, 0), key(3, 0, 0)), cells);
        // the cell turns with the paste: the raw cells come turned, the skipped cell is given in the prefab frame
        Vector3i at = Rotation.Ninety.rotateYaw(new Vector3i(3, -1, 0), new Vector3i());
        List<PastePlan.Raw> rotated = List.of(new PastePlan.Raw(0, -1, 0, stone, 0, 0, 0, 0, 0, null), new PastePlan.Raw(at.x, at.y, at.z, gravel, 0, 0, 0, 0, 0, null));
        eq(1, PastePlan.plan(rotated, n, null, v, Rotation.Ninety, null).size());
        eq(BuildingVariation.NONE, BuildingVariation.NONE.skipping(Set.of()));
    }

    static void droplistsGoToContainersWithComponents() {
        Names n = new Names();
        int chest = n.id0("Chest");
        int crate = n.id0("Crate");
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, 0, 0, chest, 0, 0, 0, 0, 0, "c"), new PastePlan.Raw(1, 0, 0, crate, 0, 0, 0, 0, 0, null),
                new PastePlan.Raw(2, 0, 0, chest, 0, 0, 0, 0, 0, null));
        // cells in the prefab frame, before the rotation: (0,0,0) and (2,0,0) are chests, only the first has components; (1,0,0) is a crate that is not listed
        BuildingVariation v = new BuildingVariation(null, Map.of(), Set.of(), Map.of(new Vector3i(0, 0, 0), "Zone1_Encounters_Tier1", new Vector3i(2, 0, 0), "Zone1_Encounters_Tier1"));
        check(!v.isNone(), "a variation with drop lists is not nothing");
        Map<Integer, String> lists = new HashMap<>();
        for (PastePlan.Entry e : PastePlan.plan(raw, n, null, v, Rotation.None, null)) {
            lists.put(e.x(), e.droplist());
        }
        eq("Zone1_Encounters_Tier1", lists.get(0));
        check(lists.get(1) == null, "a cell that is not listed gets no list");
        check(lists.get(2) == null, "a chest without components gets no list");
        // the cell turns with the paste
        Map<Integer, String> turned = new HashMap<>();
        for (PastePlan.Entry e : PastePlan.plan(raw, n, null, v, Rotation.Ninety, null)) {
            if (e.droplist() != null) {
                turned.put(e.z(), e.droplist());
            }
        }
        check(turned.size() == 1, "the list follows its chest through the rotation: " + turned);
        for (PastePlan.Entry e : PastePlan.plan(raw, n, null, BuildingVariation.NONE, Rotation.None, null)) {
            check(e.droplist() == null, "no variation, no list");
        }
    }

    private static BuildingVariation listed(Vector3i... cells) {
        Map<Vector3i, String> lists = new HashMap<>();
        for (Vector3i c : cells) {
            lists.put(c, "List");
        }
        return new BuildingVariation(null, Map.of(), Set.of(), lists);
    }

    private static PastePlan.Entry at(List<PastePlan.Entry> plan, int x, int y, int z) {
        for (PastePlan.Entry e : plan) {
            if (e.x() == x && e.y() == y && e.z() == z) {
                return e;
            }
        }
        throw new AssertionError("no entry at " + x + "," + y + "," + z);
    }

    static void smallChestBecomesLootChest() {
        Names n = new Names();
        int chest = n.id0("Chest");
        n.loot = n.id0("Loot");
        Object holder = "h";
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, 0, 0, chest, 3, 0, 5, 0, 0, holder));
        PastePlan.Entry e = at(PastePlan.plan(raw, n, null, listed(new Vector3i(0, 0, 0)), Rotation.None, null), 0, 0, 0);
        eq(n.loot, e.block());
        eq(3, e.rotation());
        eq(5, e.support());
        check(e.holder() == holder, "the prefab components stay");
        eq("List", e.droplist());
        eq(chest, e.lootOf());
        check(e.writes(), "the loot chest is written");
    }

    static void unlistedChestStaysAndNoLootrChangesNothing() {
        Names n = new Names();
        int chest = n.id0("Chest");
        n.loot = n.id0("Loot");
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, 0, 0, chest, 0, 0, 0, 0, 0, "a"), new PastePlan.Raw(1, 0, 0, chest, 0, 0, 0, 0, 0, "b"));
        List<PastePlan.Entry> plan = PastePlan.plan(raw, n, null, listed(new Vector3i(0, 0, 0)), Rotation.None, null);
        eq(chest, at(plan, 1, 0, 0).block());
        eq(-1, at(plan, 1, 0, 0).lootOf());
        n.loot = -1;
        List<PastePlan.Entry> without = PastePlan.plan(raw, n, null, listed(new Vector3i(0, 0, 0)), Rotation.None, null);
        eq(chest, at(without, 0, 0, 0).block());
        eq("List", at(without, 0, 0, 0).droplist());
        for (PastePlan.Entry e : without) {
            eq(-1, e.lootOf());
        }
    }

    static void largeChestFreesItsFillerCell() {
        Names n = new Names();
        int chest = n.id0("Chest");
        n.loot = n.id0("Loot");
        // the origin cell (0,0,0) and its filler cell at (-1,0,0): the filler holds the offset of the cell from its origin
        int filler = com.hypixel.hytale.server.core.util.FillerBlockUtil.pack(-1, 0, 0);
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(0, 0, 0, chest, 0, 0, 0, 0, 0, "h"),
                new PastePlan.Raw(-1, 0, 0, chest, 0, filler, 0, 7, 2, null));
        List<PastePlan.Entry> plan = PastePlan.plan(raw, n, null, listed(new Vector3i(0, 0, 0)), Rotation.None, null);
        PastePlan.Entry freed = at(plan, -1, 0, 0);
        eq(PastePlan.EMPTY_ID, freed.block());
        check(freed.writes(), "the freed cell is written");
        check(freed.holder() == null && freed.droplist() == null, "the freed cell has no components");
        eq(chest, freed.lootOf());
        eq(7, freed.fluid());
        eq(2, freed.level());
        n.loot = -1;
        PastePlan.Entry kept = at(PastePlan.plan(raw, n, null, listed(new Vector3i(0, 0, 0)), Rotation.None, null), -1, 0, 0);
        check(!kept.writes(), "without Lootr the filler cell only gets its fluid and components");
        eq(chest, kept.block());
    }

    static void largeChestFreesItsFillerCellTurned() {
        Names n = new Names();
        int chest = n.id0("Chest");
        n.loot = n.id0("Loot");
        // the prefab frame holds the origin (2,0,3) and its filler cell at (1,0,3); the game turns both cells and the filler offset
        Vector3i origin = Rotation.Ninety.rotateYaw(new Vector3i(2, 0, 3), new Vector3i());
        Vector3i cell = Rotation.Ninety.rotateYaw(new Vector3i(1, 0, 3), new Vector3i());
        Vector3i offset = new Vector3i(cell).sub(origin);
        int filler = com.hypixel.hytale.server.core.util.FillerBlockUtil.pack(offset.x, offset.y, offset.z);
        List<PastePlan.Raw> raw = List.of(new PastePlan.Raw(origin.x, origin.y, origin.z, chest, 1, 0, 0, 0, 0, "h"),
                new PastePlan.Raw(cell.x, cell.y, cell.z, chest, 1, filler, 0, 0, 0, null));
        List<PastePlan.Entry> plan = PastePlan.plan(raw, n, null, listed(new Vector3i(2, 0, 3)), Rotation.Ninety, null);
        eq(n.loot, at(plan, origin.x, origin.y, origin.z).block());
        PastePlan.Entry freed = at(plan, cell.x, cell.y, cell.z);
        eq(PastePlan.EMPTY_ID, freed.block());
        eq(chest, freed.lootOf());
        check(freed.writes(), "the freed cell is written");
    }

    static void lootrCompatNeverThrowsOutsideTheGame() {
        eq(-1, LootrCompat.chestFor(1, "x"));
        eq(-1, LootrCompat.chestFor(1, null));
    }

    private static void eq(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
