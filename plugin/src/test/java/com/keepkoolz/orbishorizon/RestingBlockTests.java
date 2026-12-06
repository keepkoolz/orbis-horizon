package com.keepkoolz.orbishorizon;

import org.joml.Vector3i;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Blocks resting on a structure that leaves: which groups go with it and which stay. */
final class RestingBlockTests {
    private RestingBlockTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        T[] tests = {RestingBlockTests::singleBlockOnDeck, RestingBlockTests::pileGoesTopFirst, RestingBlockTests::snowLayerIsOneGroup,
                RestingBlockTests::touchingAWallStays, RestingBlockTests::wideRoofStays, RestingBlockTests::fixedNeighbourStays,
                RestingBlockTests::climbingGroupStays, RestingBlockTests::blockInOpenBasketGoes, RestingBlockTests::onlyFreeGroupGoes,
                RestingBlockTests::emptyStructure, RestingBlockTests::budgetHoldsAndTerminates, RestingBlockTests::clearComesBeforeRemoval};
        String[] names = {"singleBlockOnDeck", "pileGoesTopFirst", "snowLayerIsOneGroup", "touchingAWallStays", "wideRoofStays",
                "fixedNeighbourStays", "climbingGroupStays", "blockInOpenBasketGoes", "onlyFreeGroupGoes", "emptyStructure",
                "budgetHoldsAndTerminates", "clearComesBeforeRemoval"};
        int n = 0;
        for (int i = 0; i < tests.length; i++) {
            try {
                tests[i].run();
                n++;
            } catch (Throwable e) {
                System.err.println("FAILED: " + names[i]);
                e.printStackTrace();
                System.exit(1);
            }
        }
        return n;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static Vector3i v(int x, int y, int z) {
        return new Vector3i(x, y, z);
    }

    /** A 3 x 1 x 3 deck at y = 10, x and z from 0 to 2. */
    private static Set<Vector3i> deck() {
        Set<Vector3i> s = new HashSet<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                s.add(v(x, 10, z));
            }
        }
        return s;
    }

    private static RestingBlocks.CellReader of(Map<Vector3i, RestingBlocks.Kind> cells) {
        return (x, y, z) -> cells.getOrDefault(v(x, y, z), RestingBlocks.Kind.EMPTY);
    }

    private static void loose(Map<Vector3i, RestingBlocks.Kind> m, Vector3i... cells) {
        for (Vector3i c : cells) {
            m.put(c, RestingBlocks.Kind.LOOSE);
        }
    }

    static void singleBlockOnDeck() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        loose(m, v(1, 11, 1), v(5, 11, 5));
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.equals(List.of(v(1, 11, 1))), "only the block on the deck is removed: " + r);
    }

    static void pileGoesTopFirst() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        loose(m, v(1, 11, 1), v(1, 12, 1), v(1, 13, 1));
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.equals(List.of(v(1, 13, 1), v(1, 12, 1), v(1, 11, 1))), "pile removed top first: " + r);
    }

    static void snowLayerIsOneGroup() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                loose(m, v(x, 11, z));
            }
        }
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.size() == 9, "the whole layer is removed: " + r.size());
    }

    static void touchingAWallStays() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        // A wall on the ground beside the deck, touching the block on the deck, and wide enough to reach the box edge.
        loose(m, v(2, 11, 1), v(3, 11, 1), v(3, 10, 1), v(3, 9, 1));
        // The wall continues out of the box so the search never ends free.
        loose(m, v(4, 11, 1));
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.isEmpty(), "block touching a wall stays: " + r);
    }

    static void wideRoofStays() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        for (int x = -3; x <= 5; x++) {
            for (int z = -3; z <= 5; z++) {
                loose(m, v(x, 11, z));
            }
        }
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.isEmpty(), "roof wider than the box stays: " + r);
    }

    static void fixedNeighbourStays() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        loose(m, v(1, 11, 1));
        m.put(v(2, 11, 1), RestingBlocks.Kind.FIXED);
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.isEmpty(), "block next to a fixed cell stays: " + r);
    }

    static void climbingGroupStays() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        for (int y = 11; y <= 10 + RestingBlocks.TOP_MARGIN + 3; y++) {
            loose(m, v(1, y, 1));
        }
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.isEmpty(), "group above the top margin stays: " + r);
    }

    static void blockInOpenBasketGoes() {
        // Floor 3 x 3 at y = 10, walls around at y = 11 and 12 except the centre column.
        Set<Vector3i> s = deck();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                if (x != 1 || z != 1) {
                    s.add(v(x, 11, z));
                    s.add(v(x, 12, z));
                }
            }
        }
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        loose(m, v(1, 11, 1));
        List<Vector3i> r = RestingBlocks.floating(s, of(m));
        check(r.equals(List.of(v(1, 11, 1))), "block in the basket is removed: " + r);
    }

    static void onlyFreeGroupGoes() {
        Map<Vector3i, RestingBlocks.Kind> m = new HashMap<>();
        loose(m, v(0, 11, 0));
        loose(m, v(2, 11, 2), v(3, 11, 2));
        m.put(v(4, 11, 2), RestingBlocks.Kind.FIXED);
        List<Vector3i> r = RestingBlocks.floating(deck(), of(m));
        check(r.equals(List.of(v(0, 11, 0))), "only the free group is removed: " + r);
    }

    static void emptyStructure() {
        check(RestingBlocks.floating(new HashSet<>(), (x, y, z) -> RestingBlocks.Kind.LOOSE).isEmpty(), "empty structure gives nothing");
    }

    static void budgetHoldsAndTerminates() {
        // A structure far wider than the budget with loose blocks everywhere above it: the search must stop and hold.
        Set<Vector3i> s = new HashSet<>();
        for (int x = 0; x < 300; x++) {
            for (int z = 0; z < 300; z++) {
                s.add(v(x, 10, z));
            }
        }
        int[] reads = {0};
        long start = System.nanoTime();
        List<Vector3i> r = RestingBlocks.floating(s, (x, y, z) -> {
            reads[0]++;
            return y > 10 ? RestingBlocks.Kind.LOOSE : RestingBlocks.Kind.EMPTY;
        });
        check(r.isEmpty(), "a huge group is held");
        check(reads[0] <= RestingBlocks.MAX_VISITED, "reads stay within the budget: " + reads[0]);
        check((System.nanoTime() - start) / 1_000_000 < 5000, "the search is fast");
    }

    static void clearComesBeforeRemoval() throws Exception {
        Path dir = Path.of("plugin/src/main/java/com/keepkoolz/orbishorizon");
        String balloon = Files.readString(dir.resolve("BalloonManager.java"));
        int from = balloon.indexOf("static int launchUntimed(");
        if (from < 0) {
            from = balloon.indexOf("launchUntimed(");
        }
        before(balloon.substring(from), "BalloonManager.launchUntimed");
        before(Files.readString(dir.resolve("StructureRemoval.java")), "StructureRemoval");
        String ship = Files.readString(dir.resolve("AirshipManager.java"));
        before(ship, "AirshipManager detach");
    }

    private static void before(String src, String where) {
        int clear = src.indexOf("RestingBlocks.clear(");
        int remove = src.indexOf("removeBlocks(");
        check(clear >= 0 && remove >= 0 && clear < remove, where + ": RestingBlocks.clear comes before removeBlocks");
    }
}
