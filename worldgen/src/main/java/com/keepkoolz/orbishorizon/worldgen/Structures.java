package com.keepkoolz.orbishorizon.worldgen;

/**
 * What the earthworks of a village never remove, replace or bury: the blocks of a structure of the game (a camp, a ruin, a temple) or of a
 * player, as opposed to natural terrain and vegetation. Pure functions of block ids, so a planning thread can use them on the ids the world
 * thread gathered with its reads.
 * <p>
 * A block is a structure block when the rules of {@link com.keepkoolz.orbishorizon.api.BuiltBlocks} class it as built (planks, bricks and
 * other worked stone, cloth, furniture, containers, decorations, fences, torches, doors, ropes) or when it is a worked block the generator
 * places as a prop (cobble, brick, ancient furniture, fire), except the path blocks the generator and the village roads use. A trunk, branch or root that touches a structure block is part of the structure too (the log walls of a hut), and a
 * column that holds a structure block is a structure column.
 */
final class Structures {
    /** The path of a village road and of the game's camps: natural ground. */
    private static final String PATH = "Soil_Pathway";
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

    private Structures() {
    }

    /** True for a block of a structure: built, and not a path block. A leading * (block state) is ignored. Null and air are not. */
    static boolean is(String id) {
        if (id == null || id.isEmpty() || "Empty".equals(id)) {
            return false;
        }
        String n = id.startsWith("*") ? id.substring(1) : id;
        if (n.startsWith(PATH)) {
            return false;
        }
        // the generator also places a few worked blocks as terrain props (cobble, clay brick, the crates and barrels of the ruins, fires): in
        // a camp or a ruin they are walls and furniture, so they count here
        return com.keepkoolz.orbishorizon.api.BuiltBlocks.isBuilt(n) || n.contains("_Brick") || n.contains("_Cobble") || n.startsWith("Furniture_")
                || n.startsWith("Cloth_") || n.startsWith("Build_") || n.equals("Deco_Fire");
    }

    /** True when the cell holds a structure block, or a tree wood block that touches one (the walls of a log hut). */
    static boolean cell(PathPainter.ColumnView view, int x, int y, int z) {
        String id = view.blockAt(x, y, z);
        if (is(id)) {
            return true;
        }
        if (id == null || !GenClear.isWood(id)) {
            return false;
        }
        for (int[] s : SIDES) {
            if (is(view.blockAt(x + s[0], y + s[1], z + s[2]))) {
                return true;
            }
        }
        return false;
    }

    /** True when a cell of the column from y = from to y = to (inclusive) is a structure cell. */
    static boolean column(PathPainter.ColumnView view, int x, int z, int from, int to) {
        for (int y = from; y <= to; y++) {
            if (cell(view, x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /** The first structure cell of the column from y = from to y = to, or Integer.MIN_VALUE. */
    static int firstIn(PathPainter.ColumnView view, int x, int z, int from, int to) {
        for (int y = from; y <= to; y++) {
            if (cell(view, x, y, z)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }
}
