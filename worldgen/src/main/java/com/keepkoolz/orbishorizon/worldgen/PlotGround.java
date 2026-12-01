package com.keepkoolz.orbishorizon.worldgen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Ground work of a building plot, without any world access. The levelled area is the footprint plus a margin (a rounded
 * rectangle): everything above the ground level is cut there, hollow cells under it are filled, and the top of every changed
 * column gets the surface block of the natural terrain nearby. Around it a fade band moves the ground from the plot level to the
 * natural height one block at a time, so the plot does not end in a wall. A column is written by one plot only: the one whose
 * footprint is nearest.
 */
final class PlotGround {
    /** Height above the pad beyond which a footprint column counts as a deep cut (a rock, a knoll: see CUT_SHARE and CUT_LIMIT). */
    static final int VILLAGE_PLOT_STEP = 4;
    /** Share of the footprint columns that may be cut by more than VILLAGE_PLOT_STEP: a bump is cut flush with the pad and fades back to the natural ground. */
    static final double CUT_SHARE = 0.15;
    /** No footprint column may be cut by more than this, whatever the share. */
    static final int CUT_LIMIT = 4 * VILLAGE_PLOT_STEP;
    /** No footprint column may need a fill deeper than this: a hollow of that depth would leave a plinth under the building. */
    static final int FILL_LIMIT = 2 * VILLAGE_PLOT_STEP;
    /** Width of the levelled band around the footprint. */
    static final int MARGIN = 3;
    /** Width of the levelled band on the side of the street. */
    static final int STREET_MARGIN = 4;
    /** Radius of the corners of the levelled area. */
    static final int CORNER_RADIUS = 3;
    /** Narrowest and widest fade band around the levelled area. */
    static final int FADE_MIN = 3;
    static final int FADE_MAX = 5;
    /** Cells of the access path, counted from the anchor outside the footprint, that are levelled with the plot. */
    static final int ACCESS_CELLS = 3;
    /** Furthest a column the plot writes can be from the footprint. */
    static final int REACH = STREET_MARGIN + FADE_MAX;
    /** Most cells filled under one column. */
    static final int FILL_DEPTH = 32;
    /** Cells above a changed column, over its natural top, from which plants and trees are cleared. */
    static final int CLEAR_ABOVE = 3;
    /** Most cells cleared above the top that was read for a column: the terrain of a spire past the scan of the ground. */
    static final int MAX_SPIRE = 40;
    /** Block used to fill when no neighbouring column has a surface block. */
    static final String FILL_DEFAULT = "Soil_Dirt";
    /** Columns this far (in blocks, past the fade band) are read for the surface block of the natural terrain. */
    private static final int SAMPLE_BAND = 3;
    private static final double NOISE_CELL = 2.5;
    /** Plots whose footprint is this near share their levels: the ground between them goes from one level to the other. */
    private static final int BLEND_RANGE = 12;
    /** Up to this distance a neighbouring plot weighs fully (the ground between two plots then goes from one level to the other in a line). */
    private static final int BLEND_FULL = 8;
    /** Columns of a neighbouring plot's fade, this far past its levelled margin, that link its levelled columns to the ones of this plot. */
    private static final int FREE_RING = 3;
    /** Passes that settle the fade columns of one plot among themselves. */
    private static final int RELAX_PASSES = 400;
    /** The most passes any relaxation has needed (for the tests: the cap is never reached). */
    static volatile int maxRelaxPasses;
    /** The slope of the fade (blocks per block) varies smoothly between these two along the outline of the plot. */
    private static final double SLOPE_MIN = 0.6;
    private static final double SLOPE_RANGE = 0.7;
    /** The step positions are shifted by an offset between OFFSET_MIN and OFFSET_MIN + OFFSET_RANGE blocks. */
    private static final double OFFSET_MIN = -1.4;
    private static final double OFFSET_RANGE = 2.2;
    /** A column that is above the plot level gets a gentler slope per block of difference, down to SLOPE_FLOOR of the slope: a wider band uphill. */
    /** Peak-to-peak size of the per-column jitter on the step positions, so the edge of a step is frayed instead of straight. */
    private static final double JITTER = 2.6;
    private static final double UPHILL_EASE = 0.07;
    private static final double SLOPE_FLOOR = 0.6;

    /** Blocks of level ground kept all round the paving disc of a round central piece (the fountain, the well). */
    static final double ROUND_FLAT = 2;
    /** Widest fade band around the levelled disc of a round central piece (it is cut where the plot may no longer write, REACH from its box). */
    static final int ROUND_FADE_MAX = 8;
    /** The slope of the round fade (blocks per block) varies smoothly between ROUND_SLOPE_MIN and ROUND_SLOPE_MIN + ROUND_SLOPE_RANGE. */
    private static final double ROUND_SLOPE_MIN = 0.45;
    private static final double ROUND_SLOPE_RANGE = 0.25;

    private static final String EMPTY = "Empty";

    /** The ground level chosen for a plot and the block writes that level it. */
    record Work(int groundY, List<PathPainter.BlockWrite> writes) {
    }

    /**
     * What a plot must leave alone and how it shares columns: the footprint columns of the buildings of the village, the road
     * columns, the lane columns among them, the buildings (a column is written by the plot whose footprint is nearest, the first
     * listed on a tie), the ground level of each building (null: the median of its footprint, read from the view) and the bounds
     * (minX, maxX, minZ, maxZ) of the area that is loaded and may be written, null for none. protect: the earthworks never touch a
     * structure of the game or of a player (see {@link Structures}): a plot whose footprint or levelled margin holds a structure block
     * is refused, a column that holds one is never written, and the fade routes around it.
     */
    record Site(Set<Long> footprints, Set<Long> roads, Set<Long> lanes, List<VillagePlan.Placed> buildings, int[] grounds, int[] bounds,
                boolean protect) {
        Site(Set<Long> footprints, Set<Long> roads, Set<Long> lanes, List<VillagePlan.Placed> buildings, int[] grounds, int[] bounds) {
            this(footprints, roads, lanes, buildings, grounds, bounds, false);
        }

        /** The same site with the structures protected. */
        Site protecting() {
            return new Site(footprints, roads, lanes, buildings, grounds, bounds, true);
        }

        static Site of(Set<Long> footprints) {
            return new Site(footprints, Set.of(), Set.of(), List.of(), null, null);
        }

        static Site of(Set<Long> footprints, Set<Long> roads, List<VillagePlan.Placed> buildings, int[] bounds) {
            return new Site(footprints, roads, roads, buildings, null, bounds);
        }
    }

    private PlotGround() {
    }

    /** The median surface height over the columns of the footprint (the upper one when the count is even). */
    static int medianGround(VillagePlan.Placed b, PathPainter.ColumnView view) {
        int[] ys = new int[(b.maxX() - b.minX() + 1) * (b.maxZ() - b.minZ() + 1)];
        int i = 0;
        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                ys[i++] = view.surfaceY(x, z);
            }
        }
        Arrays.sort(ys);
        return ys[ys.length / 2];
    }

    /** The levelling of a plot with no neighbour, see the Site variant. */
    static Work plan(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view) {
        return plan(b, t, view, Site.of(Set.of()));
    }

    /** The levelling of a plot whose only neighbours are footprints, see the Site variant. */
    static Work plan(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view, Set<Long> footprints) {
        return plan(b, t, view, Site.of(footprints));
    }

    /**
     * The ground of a footprint around a level: the columns cut by more than VILLAGE_PLOT_STEP, the deepest cut (natural ground above the
     * level) and the deepest fill (natural ground under it).
     */
    record Spread(int median, int deepCuts, int columns, int maxCut, int maxFill) {
        /** True when the plot can be levelled: no fill deeper than FILL_LIMIT, no cut beyond CUT_LIMIT, few deep cuts (at most CUT_SHARE of the columns). */
        boolean levellable() {
            return maxFill <= FILL_LIMIT && maxCut <= CUT_LIMIT && deepCuts <= (int) Math.floor(columns * CUT_SHARE);
        }

        /** The reason a footprint is refused, for the log. */
        String cause() {
            if (maxFill > FILL_LIMIT) {
                return "hollow, fill of " + maxFill + " blocks";
            }
            if (maxCut > CUT_LIMIT) {
                return "bump, cut of " + maxCut + " blocks";
            }
            return deepCuts + " of " + columns + " columns cut by more than " + VILLAGE_PLOT_STEP + " (largest cut " + maxCut + ")";
        }
    }

    /**
     * The columns (minX, maxX, minZ, maxZ) whose ground height a plot reads: the footprint widened by what the plot can write, the band sampled for
     * the surface block and the ring that joins it to its neighbours' columns, cut to the bounds of the site (null: no bounds). The builder reads them a few at a time
     * before planning, so the plan itself finds them in memory.
     */
    static int[] readBox(VillagePlan.Placed b, int[] bounds) {
        int out = REACH + SAMPLE_BAND + FREE_RING;
        int[] box = {b.minX() - out, b.maxX() + out, b.minZ() - out, b.maxZ() + out};
        if (bounds != null) {
            box[0] = Math.max(box[0], bounds[0]);
            box[1] = Math.min(box[1], bounds[1]);
            box[2] = Math.max(box[2], bounds[2]);
            box[3] = Math.min(box[3], bounds[3]);
        }
        return box;
    }

    /** The most the chosen level may stand above the median of the footprint and its margin: a spike on the edge does not lift the pad. */
    static final int RAISE_MAX = 2;

    /**
     * The level of a plot: the pad never sinks below the ground around it. It is the upper median of the natural heights of the
     * footprint and its margin (never under the median of the footprint alone), raised to one block under the highest column of the footprint edge (at most RAISE_MAX above the
     * median), so the building stands level with the uphill ground and the downhill side is filled rather than the uphill side cut.
     * Columns outside the bounds (minX, maxX, minZ, maxZ, null: none) are not read.
     */
    static int chooseLevel(VillagePlan.Placed b, PathPainter.ColumnView view, int[] bounds) {
        int w = b.maxX() - b.minX() + 1 + 2 * MARGIN;
        int d = b.maxZ() - b.minZ() + 1 + 2 * MARGIN;
        int[] ys = new int[w * d];
        int n = 0;
        for (int x = b.minX() - MARGIN; x <= b.maxX() + MARGIN; x++) {
            for (int z = b.minZ() - MARGIN; z <= b.maxZ() + MARGIN; z++) {
                if (bounds != null && (x < bounds[0] || x > bounds[1] || z < bounds[2] || z > bounds[3])) {
                    continue;
                }
                ys[n++] = view.surfaceY(x, z);
            }
        }
        Arrays.sort(ys, 0, n);
        int median = Math.max(ys[n / 2], medianGround(b, view));
        int level = Math.max(median, Math.min(median + RAISE_MAX, edgeHeight(b, view) - 1));
        if (level > median) {
            // The ground must be able to come down to the natural height within the fade: the lowest tenth of the ring at the reach
            // of the fade is at most FADE_MAX under the pad, else the level goes down a block at a time (to the median at worst).
            int ring = lowRing(b, view, bounds);
            level = Math.max(median, Math.min(level, ring + FADE_MAX));
        }
        return level;
    }

    /** The natural height the lowest tenth of the columns at MARGIN + FADE_MAX from the footprint reach (MAX_VALUE when none is read). */
    private static int lowRing(VillagePlan.Placed b, PathPainter.ColumnView view, int[] bounds) {
        int out = MARGIN + FADE_MAX;
        int[] ys = new int[(b.maxX() - b.minX() + 1 + 2 * out) * (b.maxZ() - b.minZ() + 1 + 2 * out)];
        int n = 0;
        for (int x = b.minX() - out; x <= b.maxX() + out; x++) {
            for (int z = b.minZ() - out; z <= b.maxZ() + out; z++) {
                boolean ring = x == b.minX() - out || x == b.maxX() + out || z == b.minZ() - out || z == b.maxZ() + out;
                if (ring && (bounds == null || x >= bounds[0] && x <= bounds[1] && z >= bounds[2] && z <= bounds[3])) {
                    ys[n++] = view.surfaceY(x, z);
                }
            }
        }
        if (n == 0) {
            return Integer.MAX_VALUE - FADE_MAX;
        }
        Arrays.sort(ys, 0, n);
        return ys[n / 10];
    }

    /**
     * The level a neighbour will most likely get, read from its footprint alone (the plot ground that was recorded for it is used when
     * there is one): the footprint median raised toward its highest edge column like chooseLevel, without reading its margin nor its ring.
     */
    static int estimate(VillagePlan.Placed b, PathPainter.ColumnView view) {
        int median = medianGround(b, view);
        return Math.max(median, Math.min(median + RAISE_MAX, edgeHeight(b, view) - 1));
    }

    /** The height that 80 % of the footprint edge columns do not exceed: one spike column does not lift the pad. */
    private static int edgeHeight(VillagePlan.Placed b, PathPainter.ColumnView view) {
        int[] ys = new int[2 * (b.maxX() - b.minX() + b.maxZ() - b.minZ() + 2)];
        int n = 0;
        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                if (x == b.minX() || x == b.maxX() || z == b.minZ() || z == b.maxZ()) {
                    ys[n++] = view.surfaceY(x, z);
                }
            }
        }
        Arrays.sort(ys, 0, n);
        return ys[(int) Math.floor(0.8 * (n - 1))];
    }

    /** How uneven the ground under the footprint is, around its chosen level. */
    static Spread spread(VillagePlan.Placed b, PathPainter.ColumnView view) {
        return spread(b, view, null);
    }

    /** The spread around the chosen level, or around the footprint median when that level cannot be levelled and the median can. */
    static Spread spread(VillagePlan.Placed b, PathPainter.ColumnView view, int[] bounds) {
        Spread chosen = spreadAt(b, view, chooseLevel(b, view, bounds));
        if (chosen.levellable()) {
            return chosen;
        }
        Spread plain = spreadAt(b, view, medianGround(b, view));
        return plain.levellable() ? plain : chosen;
    }

    private static Spread spreadAt(VillagePlan.Placed b, PathPainter.ColumnView view, int ground) {
        int deep = 0, cut = 0, fill = 0, columns = 0;
        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                int gap = view.surfaceY(x, z) - ground;
                columns++;
                cut = Math.max(cut, gap);
                fill = Math.max(fill, -gap);
                if (gap > VILLAGE_PLOT_STEP) {
                    deep++;
                }
            }
        }
        return new Spread(ground, deep, columns, cut, fill);
    }

    /**
     * The levelling of the plot, or null when the ground under the footprint cannot be levelled (see {@link Spread#levellable}): a
     * step of a block or two, and a small bump (a rock, a knoll) up to CUT_LIMIT high on at most CUT_SHARE of the columns, are cut flush with
     * the pad, the natural rock removed like soil, and the cut area fades back to the natural ground; a footprint with a hollow (a column
     * to fill deeper than FILL_LIMIT, which would leave a plinth), too many deep cuts or one beyond CUT_LIMIT is refused whatever the margin
     * and the fade find.
     */
    static Work plan(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view, Site site) {
        if (site.protect() && structureCause(b, t, view, site) != null) {
            return null;
        }
        Spread spread = spread(b, t, view, site.bounds());
        if (!spread.levellable()) {
            return null;
        }
        return plan(b, t, view, spread.median(), site);
    }

    /**
     * The spread of a plot around the level it would get: for a round central piece (see {@link BuildingTemplate.Paving}) the median of the
     * natural heights over its levelled disc, so the paving sits flush with the square around it (cut and fill balance), and the columns of
     * that disc; for a building, {@link #spread(VillagePlan.Placed, PathPainter.ColumnView, int[])}.
     */
    static Spread spread(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view, int[] bounds) {
        if (t == null || t.paving() == null) {
            return spread(b, view, bounds);
        }
        List<int[]> disc = roundDisc(b, t, bounds);
        if (disc.isEmpty()) {
            return spread(b, view, bounds);
        }
        int[] ys = new int[disc.size()];
        for (int i = 0; i < ys.length; i++) {
            ys[i] = view.surfaceY(disc.get(i)[0], disc.get(i)[1]);
        }
        int[] sorted = ys.clone();
        Arrays.sort(sorted);
        int level = sorted[sorted.length / 2];
        int deep = 0, cut = 0, fill = 0;
        for (int y : ys) {
            int gap = y - level;
            cut = Math.max(cut, gap);
            fill = Math.max(fill, -gap);
            if (gap > VILLAGE_PLOT_STEP) {
                deep++;
            }
        }
        return new Spread(level, deep, ys.length, cut, fill);
    }

    /** The columns {x, z} of the levelled disc of a round central piece (paving radius plus ROUND_FLAT), cut to the bounds (null: none). */
    static List<int[]> roundDisc(VillagePlan.Placed b, BuildingTemplate t, int[] bounds) {
        List<int[]> out = new ArrayList<>();
        double[] c = t.paving().world(b.rotation(), b.originX(), b.originZ());
        double r = t.paving().r() + ROUND_FLAT;
        for (int x = (int) Math.floor(c[0] - r); x <= (int) Math.ceil(c[0] + r); x++) {
            for (int z = (int) Math.floor(c[1] - r); z <= (int) Math.ceil(c[1] + r); z++) {
                if (Math.hypot(x - c[0], z - c[1]) <= r && (bounds == null || x >= bounds[0] && x <= bounds[1] && z >= bounds[2] && z <= bounds[3])) {
                    out.add(new int[] {x, z});
                }
            }
        }
        return out;
    }

    /** Levels to the given ground level, a plot whose level was decided earlier: the slope check is not made again. */
    static Work plan(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view, int ground, Set<Long> footprints) {
        return plan(b, t, view, ground, Site.of(footprints));
    }

    /**
     * Levels to the given ground level, a plot whose level was decided earlier: the slope check is not made again, whatever the
     * half levelled ground now says.
     *
     * <p>Levelled area: the footprint widened by MARGIN (STREET_MARGIN on the street side) with corners rounded to CORNER_RADIUS,
     * plus the first ACCESS_CELLS cells of the access path. There every non-empty cell above the ground level, up to the template
     * top plus two free blocks (or the natural top when higher), becomes Empty, the cells from the ground level down to just above
     * the natural surface are filled, and the top block of a column that changed is the surface block. Road columns are not
     * levelled, and the levelled columns next to one join the fade.
     *
     * <p>Fade: from the levelled area out to a distance of three to five blocks (wider for a larger height difference) the ground
     * moves from the plot level to the natural height, by at most the allowed gap of the distance, which grows by about a block
     * per block with an irregular contour. It never writes a footprint of another building, a road column or a column of
     * another plot, nor outside the bounds of the site.
     *
     * <p>A round central piece (see {@link BuildingTemplate.Paving}) levels a disc instead, roads of the square included, and fades round
     * it more gently (see Geometry.classifyRound).
     */
    static Work plan(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view, int ground, Site site) {
        int top = ground + 1 + Math.max(0, t.maxY() - t.anchor().y()) + 2;
        Geometry g = new Geometry(b, t, site, view, ground);
        Map<Long, Integer> heights = new HashMap<>();
        List<Col> cols = new ArrayList<>();
        for (int x = b.minX() - REACH - SAMPLE_BAND; x <= b.maxX() + REACH + SAMPLE_BAND; x++) {
            for (int z = b.minZ() - REACH - SAMPLE_BAND; z <= b.maxZ() + REACH + SAMPLE_BAND; z++) {
                Col c = g.classify(x, z);
                if (c != null) {
                    cols.add(c);
                }
            }
        }
        // The columns that hold a structure are never written, read for the ground, nor sampled for the surface block. A structure in the
        // levelled area refuses the plot (null). The fade columns next to one keep their natural height, so the fade routes around it.
        Set<Long> guard = Set.of();
        if (site.protect()) {
            guard = new HashSet<>();
            for (Col c : cols) {
                if (view.structure(c.x, c.z)) {
                    if (c.mode == Mode.LEVEL) {
                        return null;
                    }
                    guard.add(PathPainter.key(c.x, c.z));
                }
            }
            if (!guard.isEmpty()) {
                Set<Long> g2 = guard;
                cols.removeIf(c -> g2.contains(PathPainter.key(c.x, c.z)));
                int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (Col c : cols) {
                    if (c.mode == Mode.FADE) {
                        for (int[] a : around) {
                            if (g2.contains(PathPainter.key(c.x + a[0], c.z + a[1]))) {
                                c.pinned = true;
                                break;
                            }
                        }
                    }
                }
            }
        }
        // Heights are read for the columns that can be written and for the sample band, once.
        for (Col c : cols) {
            c.h = heights.computeIfAbsent(PathPainter.key(c.x, c.z), k -> view.surfaceY(c.x, c.z));
        }
        // The same profile for every plot, so two plots that meet agree on the columns between them. The band is FADE_MAX wide, but a
        // column whose natural height is already within the allowed gap stays as it is: where the ground is near the plot level the
        // band that is written is only 3 or so blocks wide.
        int width = FADE_MAX;
        // One noise for the whole village, so the contours of two plots that meet agree.
        int[] bnd = site.bounds();
        long seed = bnd != null ? bnd[0] * 73856093L ^ bnd[2] * 19349663L : siteSeed(b, site);
        String surface = surfaceBlock(b, view, cols, width);
        PlantCover cover = new PlantCover();
        for (Col c : cols) {
            if (sampled(c, width)) {
                cover.sample(view.blockAt(c.x, c.h, c.z), view.blockAt(c.x, c.h + 1, c.z));
            }
        }
        // Targets: the levelled columns at their level, the fade columns clamped to the allowed gap of their distance, kept between the
        // levels of the plots around them, and within a block of the roads they touch. The columns past the band keep their natural height.
        Map<Long, Col> byKey = new HashMap<>();
        for (Col c : cols) {
            byKey.put(PathPainter.key(c.x, c.z), c);
            c.plain = c.mode == Mode.FADE ? g.plainFactor(c.x, c.z) : 1;
            if (c.mode == Mode.SAMPLE || c.pinned) {
                // Past the band: natural ground, never written, but the last columns of the band stay within a block of it. A column next
                // to a structure keeps its natural height too.
                c.t = c.h;
            } else if (c.mode == Mode.LEVEL) {
                c.t = c.g;
            } else if (c.round) {
                // the round fade of a central piece: a gentle slope from the levelled disc, so the band is wider where the height
                // difference is larger, a column within the allowed gap of its distance keeps its natural height
                int allowed = roundAllowed(seed, c);
                if (Math.abs(c.h - c.g) <= allowed) {
                    c.t = c.h;
                } else {
                    c.movable = true;
                    int aim = Math.max(c.g - allowed, Math.min(c.g + allowed, c.h));
                    int[] between = g.between(c.x, c.z);
                    if (between != null) {
                        aim = Math.max(between[0], Math.min(between[1], aim));
                    }
                    c.range = g.foreignRoadRange(c.x, c.z, view, heights);
                    if (c.range != null) {
                        aim = Math.max(c.range[0], Math.min(c.range[1], aim));
                    }
                    c.t = aim;
                }
            } else if (c.plain >= 1 && c.d > bandWidth(seed, c, width) && Math.abs(c.h - c.g) <= c.d) {
                c.t = c.h;
            } else {
                c.movable = true;
                int allowed = c.plain >= 1 && c.d > bandWidth(seed, c, width) - 1 && Math.abs(c.h - c.g) <= c.d + 1 ? Integer.MAX_VALUE / 2 : allowed(seed, c);
                int aim = Math.max(c.g - allowed, Math.min(c.g + allowed, c.h));
                int[] between = g.between(c.x, c.z);
                if (between != null) {
                    aim = Math.max(between[0], Math.min(between[1], aim));
                }
                c.range = g.roadRange(c.x, c.z, view, heights);
                if (c.range != null) {
                    aim = Math.max(c.range[0], Math.min(c.range[1], aim));
                }
                c.t = aim;
            }
        }
        // The levelled columns of the plots around, written by them: fixed columns for the bounds, so the fade of this plot meets them.
        g.addNeighbourColumns(view, byKey, heights);
        // Two columns side by side never differ by more than a block, or than the natural gap between them when that is larger. The
        // columns that cannot move (levelled, or past the band) bound every fade column: a column cannot be further from a fixed one than
        // the sum of the allowed gaps along the way.
        relax(cols, byKey);
        List<PathPainter.BlockWrite> writes = new ArrayList<>();
        for (Col c : cols) {
            if (c.mode == Mode.SAMPLE || !c.movable && c.mode != Mode.LEVEL) {
                continue;
            }
            int target = c.t;
            int before = writes.size();
            if (!column(view, c, target, top, surface, c.mode == Mode.LEVEL, site.protect(), writes)) {
                // a structure block lies in the volume the column would cut (under the ground, or a tree wall): the column stays as it is,
                // and a plot that would leave a hole in its levelled area is refused
                if (c.mode == Mode.LEVEL) {
                    return null;
                }
                continue;
            }
            if (c.plant && (target != c.h || c.mode == Mode.LEVEL && writes.size() > before)) {
                String plant = cover.pick(seed, c.x, c.z);
                String there = target + 1 <= c.h ? EMPTY : view.blockAt(c.x, target + 1, c.z);
                if (plant != null && (there == null || EMPTY.equals(there) || GenClear.removable(there))) {
                    writes.add(new PathPainter.BlockWrite(c.x, target + 1, c.z, plant));
                }
            }
        }
        // the terrain that the cuts left without support (the top of a spire cut at its base, an overhang whose column was cut) goes too
        Set<Long> guarded = guard;
        writes.addAll(Floating.unsupported(writes, view, (x, z) -> {
            int[] box = site.bounds();
            long k = PathPainter.key(x, z);
            return (box == null || x >= box[0] && x <= box[1] && z >= box[2] && z <= box[3]) && !(site.footprints().contains(k) && !g.own(x, z)) && !site.roads().contains(k)
                    && !guarded.contains(k);
        }));
        return new Work(ground, Support.close(writes, view, FILL_DEFAULT, g.kept()));
    }

    /**
     * Where a structure (see {@link Structures}) lies in the area the plot levels (footprint, margin, access path and the way in front of
     * the door), as a text for the log, or null when there is none.
     */
    static String structureCause(VillagePlan.Placed b, BuildingTemplate t, PathPainter.ColumnView view, Site site) {
        Geometry g = new Geometry(b, t, site, view, 0);
        for (int x = b.minX() - REACH - SAMPLE_BAND; x <= b.maxX() + REACH + SAMPLE_BAND; x++) {
            for (int z = b.minZ() - REACH - SAMPLE_BAND; z <= b.maxZ() + REACH + SAMPLE_BAND; z++) {
                Col c = g.classify(x, z);
                if (c != null && c.mode == Mode.LEVEL && view.structure(x, z)) {
                    return "a structure stands in the levelled area at (" + x + ", " + z + ")";
                }
            }
        }
        return null;
    }

    /** The first ACCESS_CELLS road cells outside the footprint, walking from the anchor along the roads. */
    static Set<Long> access(VillagePlan.Placed b, Set<Long> roads) {
        return access(b, roads, b.anchorX(), b.anchorZ());
    }

    /** The first ACCESS_CELLS road cells outside the footprint of b, walking from the anchor column (ax, az) along the roads. */
    static Set<Long> access(VillagePlan.Placed b, Set<Long> roads, int ax, int az) {
        Set<Long> out = new HashSet<>();
        if (roads.isEmpty()) {
            return out;
        }
        Map<Long, Integer> depth = new HashMap<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        long anchor = PathPainter.key(ax, az);
        if (roads.contains(anchor)) {
            depth.put(anchor, own(b, ax, az) ? 0 : 1);
            queue.add(new int[] {ax, az});
        } else {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int x = ax + dx;
                    int z = az + dz;
                    long k = PathPainter.key(x, z);
                    if (roads.contains(k) && depth.putIfAbsent(k, own(b, x, z) ? 0 : 1) == null) {
                        queue.add(new int[] {x, z});
                    }
                }
            }
        }
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            int d = depth.get(PathPainter.key(c[0], c[1]));
            if (!own(b, c[0], c[1]) && d <= ACCESS_CELLS) {
                out.add(PathPainter.key(c[0], c[1]));
            }
            for (int[] a : around) {
                int x = c[0] + a[0];
                int z = c[1] + a[1];
                long k = PathPainter.key(x, z);
                int nd = d + (own(b, x, z) ? 0 : 1);
                if (roads.contains(k) && nd <= ACCESS_CELLS && !depth.containsKey(k)) {
                    depth.put(k, nd);
                    queue.add(new int[] {x, z});
                }
            }
        }
        return out;
    }

    private static boolean own(VillagePlan.Placed b, int x, int z) {
        return x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ();
    }

    /** The noise seed of a site with no bounds: the north-west corner of its buildings, so every plot of the site draws the same contours. */
    private static long siteSeed(VillagePlan.Placed b, Site site) {
        int minX = b.minX();
        int minZ = b.minZ();
        for (VillagePlan.Placed o : site.buildings()) {
            minX = Math.min(minX, o.minX());
            minZ = Math.min(minZ, o.minZ());
        }
        return minX * 73856093L ^ minZ * 19349663L;
    }

    /** The footprint columns of a building: its pad is never left with a hole, whatever the ground under it. */
    private static Set<Long> keptColumns(VillagePlan.Placed b) {
        Set<Long> out = new HashSet<>();
        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                out.add(PathPainter.key(x, z));
            }
        }
        return out;
    }

    /** Allowed difference between two columns side by side: a block, or the natural difference between them when that is larger. */
    private static int limit(Col a, Col b) {
        return Math.max(1, Math.abs(a.h - b.h));
    }

    /**
     * Moves the targets of the fade columns so that neighbouring columns respect limit(). Fixed columns keep their target. The target is the
     * aim clamped to the bounds the fixed columns give (columns of the neighbouring plots included, so two plots that meet agree on the
     * columns between them), then a few passes settle the fade columns among themselves.
     */
    private static void relax(List<Col> cols, Map<Long, Col> byKey) {
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        // Bounds from the fixed columns: shortest paths where an edge costs its allowed difference, started at the fixed targets.
        Map<Long, Integer> upper = bound(byKey, around, 1);
        Map<Long, Integer> lower = bound(byKey, around, -1);
        for (Col c : cols) {
            if (!c.movable) {
                continue;
            }
            Integer up = upper.get(PathPainter.key(c.x, c.z));
            Integer lo = lower.get(PathPainter.key(c.x, c.z));
            if (up != null && lo != null) {
                c.lo = Math.min(lo, up);
                c.hi = Math.max(lo, up);
                if (lo > up) {
                    c.lo = c.hi = (lo + up) / 2;
                }
                c.t = Math.max(c.lo, Math.min(c.hi, c.t));
            }
            if (c.range != null) {
                c.t = Math.max(c.range[0], Math.min(c.range[1], c.t));
            }
        }
        // Two monotone phases, so the passes always settle: first a column is lowered to within the allowed gap of every lower neighbour,
        // then raised to within the allowed gap of every higher one. Fixed columns never move, the bounds of the fixed columns and the road
        // ranges hold throughout. Only a layout that no profile can satisfy (two fixed columns too far apart for the distance between
        // them) keeps a step.
        for (int phase = 0; phase < 2; phase++) {
            for (int pass = 0; pass < RELAX_PASSES; pass++) {
                boolean changed = false;
                maxRelaxPasses = Math.max(maxRelaxPasses, pass + 1);
                for (int i = 0; i < cols.size(); i++) {
                    Col c = cols.get(pass % 2 == 0 ? i : cols.size() - 1 - i);
                    if (!c.movable) {
                        continue;
                    }
                    for (int[] a : around) {
                        Col n = byKey.get(PathPainter.key(c.x + a[0], c.z + a[1]));
                        if (n == null || n.free) {
                            continue;
                        }
                        int lim = limit(c, n);
                        int moved = phase == 0 ? Math.min(c.t, n.t + lim) : Math.max(c.t, n.t - lim);
                        moved = Math.max(c.lo, Math.min(c.hi, moved));
                        if (c.range != null) {
                            moved = Math.max(c.range[0], Math.min(c.range[1], moved));
                        }
                        if (moved != c.t) {
                            c.t = moved;
                            changed = true;
                        }
                    }
                }
                if (!changed) {
                    break;
                }
            }
        }
    }

    /** For every column, the least (sign 1) or the negated greatest (sign -1) of target + path cost over the fixed columns. */
    private static Map<Long, Integer> bound(Map<Long, Col> byKey, int[][] around, int sign) {
        Map<Long, Integer> best = new HashMap<>();
        java.util.PriorityQueue<long[]> queue = new java.util.PriorityQueue<>((p, q) -> Long.compare(p[0], q[0]));
        for (Map.Entry<Long, Col> e : byKey.entrySet()) {
            Col c = e.getValue();
            if (!c.movable && !c.free) {
                best.put(e.getKey(), sign * c.t);
                queue.add(new long[] {sign * c.t, e.getKey()});
            }
        }
        while (!queue.isEmpty()) {
            long[] q = queue.poll();
            Integer known = best.get(q[1]);
            if (known != null && known < q[0]) {
                continue;
            }
            Col c = byKey.get(q[1]);
            for (int[] a : around) {
                long nk = PathPainter.key(c.x + a[0], c.z + a[1]);
                Col n = byKey.get(nk);
                if (n == null) {
                    continue;
                }
                long cost = q[0] + limit(c, n);
                Integer old = best.get(nk);
                if (old == null || cost < old) {
                    best.put(nk, (int) cost);
                    queue.add(new long[] {cost, nk});
                }
            }
        }
        Map<Long, Integer> out = new HashMap<>();
        for (Map.Entry<Long, Integer> e : best.entrySet()) {
            out.put(e.getKey(), sign * e.getValue());
        }
        return out;
    }

    /** Writes of one column that must end at the target height. */
    private static boolean column(PathPainter.ColumnView view, Col c, int target, int top, String surface, boolean level, boolean protect,
                                  List<PathPainter.BlockWrite> writes) {
        int x = c.x;
        int z = c.z;
        int h = c.h;
        int mark = writes.size();
        if (target == h && !level) {
            // Unchanged ground of the fade: only the pebbles and webs on it go.
            String above = view.blockAt(x, h + 1, z);
            if (above != null && GenClear.debris(above)) {
                writes.add(new PathPainter.BlockWrite(x, h + 1, z, EMPTY));
            }
            return true;
        }
        // Cut: the ground above the target, and in the levelled area everything up to the template top.
        int cutTo = level ? Math.max(top, h) : h;
        int gap = 0;
        for (int y = target + 1; y <= cutTo; y++) {
            String id = view.blockAt(x, y, z);
            if (id != null && !EMPTY.equals(id)) {
                if (protect && Structures.cell(view, x, y, z)) {
                    writes.subList(mark, writes.size()).clear();
                    return false;
                }
                writes.add(new PathPainter.BlockWrite(x, y, z, EMPTY));
                gap = 0;
            } else {
                gap++;
            }
        }
        // Plants and trees left above the new top, over the natural top, and the natural terrain above what was read as the top (the scan of a
        // column stops a little over the sampled height, a spire can reach higher): up to the real top, three empty cells in a row end it.
        int limit = Math.max(h, target) + CLEAR_ABOVE;
        for (int y = Math.max(cutTo, target) + 1; y <= limit + MAX_SPIRE; y++) {
            if (y > limit && (gap >= CLEAR_ABOVE || target > h)) {
                break;
            }
            String id = view.blockAt(x, y, z);
            boolean clear = id != null && (GenClear.removable(id) || target <= h && Floating.terrain(id));
            if (clear && protect && Structures.cell(view, x, y, z)) {
                writes.subList(mark, writes.size()).clear();
                return false;
            }
            if (clear) {
                writes.add(new PathPainter.BlockWrite(x, y, z, EMPTY));
                gap = 0;
            } else {
                gap++;
            }
        }
        if (target > h) {
            // The top of the raised column is the surface block, the cells under it the block the fill rests on (dirt, sand).
            String under = target - 1 > h ? Support.fillOver(view.blockAt(x, h, z), FILL_DEFAULT) : surface;
            for (int y = target; y > h && y > target - FILL_DEPTH; y--) {
                writes.add(new PathPainter.BlockWrite(x, y, z, y == target ? surface : under));
            }
        } else if (target < h) {
            String there = view.blockAt(x, target, z);
            if (there != null && !surface.equals(there)) {
                writes.add(new PathPainter.BlockWrite(x, target, z, surface));
            }
        }
        return true;
    }

    /**
     * The most frequent top block of the natural columns just outside the fade band (alphabetical on a tie), else the most frequent
     * top block of the columns of the ring around the footprint, else FILL_DEFAULT.
     */
    private static String surfaceBlock(VillagePlan.Placed b, PathPainter.ColumnView view, List<Col> cols, int width) {
        Map<String, Integer> counts = new TreeMap<>();
        for (Col c : cols) {
            if (sampled(c, width)) {
                count(counts, view.blockAt(c.x, c.h, c.z));
            }
        }
        if (counts.isEmpty()) {
            int ring = MARGIN;
            for (int x = b.minX() - ring; x <= b.maxX() + ring; x++) {
                for (int z = b.minZ() - ring; z <= b.maxZ() + ring; z++) {
                    if (x == b.minX() - ring || x == b.maxX() + ring || z == b.minZ() - ring || z == b.maxZ() + ring) {
                        count(counts, view.blockAt(x, view.surfaceY(x, z), z));
                    }
                }
            }
        }
        String best = FILL_DEFAULT;
        int most = 0;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > most) {
                best = e.getKey();
                most = e.getValue();
            }
        }
        return best;
    }

    /**
     * Whether the column is read for the surface block and the plants of the natural ground: one column in two just past the fade band, or,
     * around a round central piece, past its fade band and off the roads (the square).
     */
    private static boolean sampled(Col c, int width) {
        if (((c.x ^ c.z) & 1) != 0) {
            return false;
        }
        if (c.round) {
            return c.mode == Mode.SAMPLE && !c.road;
        }
        return c.mode != Mode.LEVEL && c.d > width && c.d <= width + SAMPLE_BAND;
    }

    private static void count(Map<String, Integer> counts, String id) {
        if (id != null && !EMPTY.equals(id) && !GenClear.removable(id) && !Structures.is(id)) {
            counts.merge(id, 1, Integer::sum);
        }
    }

    /**
     * How far past the levelled area the fade of this column reaches: between FADE_MIN and max (the REACH bound) blocks, varying smoothly
     * along the outline, so the outer edge of the band is not a line. The last block of the band goes to the natural height, and a column whose natural
     * height is further from the plot level than its distance (a steep side) stays in the band to the REACH bound.
     */
    private static double bandWidth(long seed, Col c, int max) {
        double w = FADE_MIN + (max - FADE_MIN + 1) * stretch(noise(seed ^ 0x1B873593L, c.x, c.z));
        w += 2.0 * (hash(seed ^ 0x3C6EF372L, c.x, c.z) - 0.5);
        return Math.max(FADE_MIN, Math.min(max, w));
    }

    /**
     * The gap a fade column may have from the plot level: the distance past the levelled area scaled by a slope that varies smoothly
     * along the outline and moved by a smooth offset, so the steps do not run in lines parallel to the walls. The slope is gentler
     * where the ground is higher than the plot, which widens the band there (up to the bound of REACH).
     */
    private static int allowed(long seed, Col c) {
        double slope = SLOPE_MIN + SLOPE_RANGE * stretch(noise(seed ^ 0x5DEECE66DL, c.x, c.z));
        if (c.h > c.g) {
            slope *= Math.max(SLOPE_FLOOR, 1 - UPHILL_EASE * Math.min(c.h - c.g - 1, 4));
        }
        double offset = OFFSET_MIN + OFFSET_RANGE * stretch(noise(seed ^ 0x2545F4914F6CDD1DL, c.x, c.z));
        double jitter = JITTER * (hash(seed ^ 0x7F4A7C15L, c.x, c.z) - 0.5);
        double f = c.plain;
        return Math.max(0, (int) Math.floor((1 + f * (slope - 1)) * c.d + f * (offset + jitter)));
    }

    /**
     * The gap a fade column of a round central piece may have from the level: its distance past the levelled disc times a slope of about
     * one block every two that varies smoothly around the disc (no jitter, so the edge of the disc stays round).
     */
    private static int roundAllowed(long seed, Col c) {
        double slope = ROUND_SLOPE_MIN + ROUND_SLOPE_RANGE * stretch(noise(seed ^ 0x5DEECE66DL, c.x, c.z));
        return Math.max(0, (int) Math.floor(slope * c.d));
    }

    /** Stretches a value noise (concentrated around one half) to cover 0 to 1. */
    private static double stretch(double n) {
        return Math.max(0, Math.min(1, (n - 0.5) * 2.6 + 0.5));
    }

    /** Smooth value noise between 0 and 1, the same for the same seed and column. */
    static double noise(long seed, int x, int z) {
        int gx = (int) Math.floor(x / NOISE_CELL);
        int gz = (int) Math.floor(z / NOISE_CELL);
        double fx = x / NOISE_CELL - gx;
        double fz = z / NOISE_CELL - gz;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = hash(seed, gx, gz) * (1 - fx) + hash(seed, gx + 1, gz) * fx;
        double c = hash(seed, gx, gz + 1) * (1 - fx) + hash(seed, gx + 1, gz + 1) * fx;
        return a * (1 - fz) + c * fz;
    }

    private static double hash(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (h >>> 11) / (double) (1L << 53);
    }

    private enum Mode { LEVEL, FADE, SAMPLE }

    /** A column of the work area: how it is treated, its distance past the levelled area and its natural height. */
    private static final class Col {
        final int x;
        final int z;
        final Mode mode;
        final double d;
        int h;
        /** The ground level the column is levelled to or fades from: the plot level, blended with the neighbouring plots. */
        int g;
        /** The height the column ends at, and whether the fade may still move it. */
        int t;
        boolean movable;
        /** How much of the noise the fade takes: 0 on a lane (plain profile), growing from 0 at the boundary between two plots to 1 eight columns away. */
        double plain = 1;
        /** The heights the column may take next to a road (lowest, highest), or null. */
        int[] range;
        /** True for a column of a neighbouring plot's fade: it carries a bound between fixed columns but has no target here. */
        boolean free;
        /** The bounds the fixed columns give the target. */
        int lo = Integer.MIN_VALUE;
        int hi = Integer.MAX_VALUE;
        /** True for a fade column next to a column that holds a structure: it keeps its natural height. */
        boolean pinned;
        /** True when the column gets small plants again after it is restored (not a footprint, not the access path). */
        boolean plant;
        /** True for a column of the plot of a round central piece, and for a road column of it. */
        boolean round;
        boolean road;

        Col(int x, int z, Mode mode, double d) {
            this.x = x;
            this.z = z;
            this.mode = mode;
            this.d = d;
        }
    }

    /** Where the levelled area, the fade and the other plots lie around one footprint. */
    private static final class Geometry {
        private final VillagePlan.Placed b;
        private final Site site;
        private final int ground;
        private final int innerMinX;
        private final int innerMaxX;
        private final int innerMinZ;
        private final int innerMaxZ;
        private final Set<Long> access;
        /** The columns around the door's front cell and the access cells (one block all round): levelled with the plot like the access cells. */
        private final Set<Long> doorZone;
        /** The entrance zone (see {@link EntryZone}): at the pad level with nothing above, the fade starts beyond it. */
        private final Set<Long> entry;
        /** The lane columns that continue the access path beyond its levelled cells, within the fade band. */
        private final Set<Long> lane;
        private final int index;
        /** The near plots: footprint (minX, maxX, minZ, maxZ) and ground level. */
        private final List<int[]> near = new ArrayList<>();
        /** The world columns of the anchors: the one of the building, every anchor of a central piece. */
        private final List<int[]> anchors = new ArrayList<>();
        /** A round central piece (see {@link BuildingTemplate.Paving}): the world centre of its disc, its paving radius and its levelled radius. */
        private final boolean round;
        private double cx;
        private double cz;
        private double pave;
        private double flat;

        Geometry(VillagePlan.Placed b, BuildingTemplate t, Site site, PathPainter.ColumnView view, int ground) {
            this.b = b;
            this.site = site;
            this.ground = ground;
            BuildingTemplate.Side street = t.street().rotated(b.rotation());
            int extra = STREET_MARGIN - MARGIN;
            // a central piece (several anchors) faces no single street: the street margin goes all round
            boolean all = t.central();
            this.innerMinX = b.minX() - (all || street == BuildingTemplate.Side.WEST ? extra : 0);
            this.innerMaxX = b.maxX() + (all || street == BuildingTemplate.Side.EAST ? extra : 0);
            this.innerMinZ = b.minZ() - (all || street == BuildingTemplate.Side.NORTH ? extra : 0);
            this.innerMaxZ = b.maxZ() + (all || street == BuildingTemplate.Side.SOUTH ? extra : 0);
            if (all) {
                for (BuildingTemplate.Anchor a : t.anchors()) {
                    org.joml.Vector3i w = b.rotation().rotateYaw(new org.joml.Vector3i(a.at().x, 0, a.at().z), new org.joml.Vector3i());
                    anchors.add(new int[] {w.x + b.originX(), w.z + b.originZ()});
                }
            } else {
                anchors.add(new int[] {b.anchorX(), b.anchorZ()});
            }
            this.access = accessCells();
            this.lane = laneCells();
            this.doorZone = doorZone();
            this.entry = EntryZone.world(b, t);
            this.index = site.buildings().indexOf(b);
            this.round = t.paving() != null;
            if (round) {
                double[] c = t.paving().world(b.rotation(), b.originX(), b.originZ());
                cx = c[0];
                cz = c[1];
                pave = t.paving().r();
                flat = pave + ROUND_FLAT;
            }
            for (int i = 0; i < site.buildings().size(); i++) {
                VillagePlan.Placed o = site.buildings().get(i);
                int gap = (int) Math.sqrt(dist2Rect(o.minX(), o.maxX(), o.minZ(), o.maxZ()));
                if (i != index && gap <= BLEND_RANGE) {
                    int g = site.grounds() != null && i < site.grounds().length ? site.grounds()[i] : estimate(o, view);
                    near.add(new int[] {o.minX(), o.maxX(), o.minZ(), o.maxZ(), g});
                }
            }
        }

        private boolean own(int x, int z) {
            return x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ();
        }

        /**
         * The columns the plot never leaves with a hole (the support rule fills them down to its bound): the footprint, and the levelled disc
         * of a round central piece, so a cut that opens a cave there is filled like the pad.
         */
        Set<Long> kept() {
            Set<Long> out = keptColumns(b);
            if (round) {
                for (int x = (int) Math.floor(cx - flat); x <= (int) Math.ceil(cx + flat); x++) {
                    for (int z = (int) Math.floor(cz - flat); z <= (int) Math.ceil(cz + flat); z++) {
                        if (Math.hypot(x - cx, z - cz) <= flat) {
                            out.add(PathPainter.key(x, z));
                        }
                    }
                }
            }
            return out;
        }

        /**
         * The heights (lowest, highest) a fade column of a round central piece may take next to a road this plot does not write (one that
         * another plot owns, or past the reach of this one): within a block of each such road column it touches. Null when none.
         */
        int[] foreignRoadRange(int x, int z, PathPainter.ColumnView view, Map<Long, Integer> heights) {
            int lo = Integer.MIN_VALUE;
            int hi = Integer.MAX_VALUE;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int nx = x + dx;
                    int nz = z + dz;
                    long k = PathPainter.key(nx, nz);
                    if (site.roads().contains(k) && (!own(nx, nz) && site.footprints().contains(k) || lostToOther(nx, nz)
                            || dist2(nx, nz, b.minX(), b.maxX(), b.minZ(), b.maxZ()) > REACH * REACH)) {
                        int h = heights.computeIfAbsent(k, kk -> view.surfaceY(nx, nz));
                        lo = Math.max(lo, h - 1);
                        hi = Math.min(hi, h + 1);
                    }
                }
            }
            if (lo == Integer.MIN_VALUE) {
                return null;
            }
            if (lo > hi) {
                lo = hi = (lo + hi) / 2;
            }
            return new int[] {lo, hi};
        }

        /**
         * A column around a round central piece: level ground (roads of the square included, the painter lays them on it) within the paving
         * radius plus ROUND_FLAT of the centre of its disc, then a round fade band out to ROUND_FADE_MAX blocks, never further than REACH from the
         * box. The corners of the box past the disc are fade columns like the ground around. Columns past the band are sampled, never written.
         */
        private Col classifyRound(int x, int z, long k, boolean own) {
            if (!own && (site.footprints().contains(k) || lostToOther(x, z))) {
                return null;
            }
            boolean road = site.roads().contains(k);
            double rho = Math.hypot(x - cx, z - cz);
            Col c;
            if (rho <= flat) {
                c = new Col(x, z, Mode.LEVEL, 0);
                c.g = ground;
                c.plant = !road && rho > pave;
            } else {
                double d = rho - flat;
                for (int[] n : near) {
                    d = Math.min(d, Math.max(0, Math.sqrt(dist2(x, z, n[0], n[1], n[2], n[3])) - MARGIN));
                }
                boolean inReach = dist2(x, z, b.minX(), b.maxX(), b.minZ(), b.maxZ()) <= REACH * REACH;
                c = new Col(x, z, d <= ROUND_FADE_MAX && inReach ? Mode.FADE : Mode.SAMPLE, Math.max(d, 0.5));
                c.g = level(x, z);
                c.plant = c.mode != Mode.SAMPLE && !road;
            }
            c.round = true;
            c.road = road;
            return c;
        }

        /** Squared distance between this footprint and a rectangle (0 when they overlap). */
        private double dist2Rect(int minX, int maxX, int minZ, int maxZ) {
            int dx = Math.max(0, Math.max(minX - b.maxX(), b.minX() - maxX));
            int dz = Math.max(0, Math.max(minZ - b.maxZ(), b.minZ() - maxZ));
            return dx * dx + dz * dz;
        }

        /** The first ACCESS_CELLS road cells outside the footprint, walking from each anchor along the roads. */
        private Set<Long> accessCells() {
            Set<Long> out = new HashSet<>();
            for (int[] a : anchors) {
                out.addAll(PlotGround.access(b, site.roads(), a[0], a[1]));
            }
            return out;
        }

        /** The anchor and the access cells with the columns one block around them, except the lane that goes on: the way in front of the door. */
        private Set<Long> doorZone() {
            Set<Long> out = new HashSet<>();
            List<long[]> centres = new ArrayList<>();
            for (int[] a : anchors) {
                centres.add(new long[] {a[0], a[1]});
            }
            for (long a : access) {
                centres.add(new long[] {(int) (a >> 32), (int) a});
            }
            for (long[] c : centres) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long k = PathPainter.key((int) c[0] + dx, (int) c[1] + dz);
                        if (!lane.contains(k)) {
                            out.add(k);
                        }
                    }
                }
            }
            return out;
        }

        /** The lane cells that go on from the access cells, up to FADE_MAX cells away: the slope is caught along them. */
        private Set<Long> laneCells() {
            Set<Long> out = new HashSet<>();
            Map<Long, Integer> steps = new HashMap<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            for (long a : access) {
                steps.put(a, 0);
                queue.add(new int[] {(int) (a >> 32), (int) a});
            }
            int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            while (!queue.isEmpty()) {
                int[] c = queue.poll();
                int d = steps.get(PathPainter.key(c[0], c[1]));
                for (int[] a : around) {
                    long k = PathPainter.key(c[0] + a[0], c[1] + a[1]);
                    if (site.lanes().contains(k) && !access.contains(k) && !steps.containsKey(k) && d < FADE_MAX && !own(c[0] + a[0], c[1] + a[1])) {
                        steps.put(k, d + 1);
                        out.add(k);
                        queue.add(new int[] {c[0] + a[0], c[1] + a[1]});
                    }
                }
            }
            return out;
        }

        /** Squared distance from the column to the rectangle (inclusive bounds), 0 inside. */
        private static double dist2(int x, int z, int minX, int maxX, int minZ, int maxZ) {
            int dx = Math.max(0, Math.max(minX - x, x - maxX));
            int dz = Math.max(0, Math.max(minZ - z, z - maxZ));
            return dx * dx + dz * dz;
        }

        /** True when the footprint of another plot is nearer (or as near and listed first), so that plot writes the column. */
        private boolean lostToOther(int x, int z) {
            double mine = dist2(x, z, b.minX(), b.maxX(), b.minZ(), b.maxZ());
            for (int i = 0; i < site.buildings().size(); i++) {
                VillagePlan.Placed o = site.buildings().get(i);
                if (i == index) {
                    continue;
                }
                double theirs = dist2(x, z, o.minX(), o.maxX(), o.minZ(), o.maxZ());
                if (theirs <= REACH * REACH + 2 * REACH && (theirs < mine || theirs == mine && i < index)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The ground level of the column: the plot level, or between the plot levels when other plots are near, weighted by the
         * inverse of the distance to each footprint, so the ground goes from one level to the other between two buildings.
         */
        private int level(int x, int z) {
            if (near.isEmpty()) {
                return ground;
            }
            double sw = 1 / (Math.sqrt(dist2(x, z, b.minX(), b.maxX(), b.minZ(), b.maxZ())) + 0.5);
            double sg = sw * ground;
            for (int[] n : near) {
                double d = Math.sqrt(dist2(x, z, n[0], n[1], n[2], n[3]));
                if (d <= BLEND_RANGE) {
                    double w = Math.min(1, (BLEND_RANGE - d) / (BLEND_RANGE - BLEND_FULL)) / (d + 0.5);
                    sw += w;
                    sg += w * n[4];
                }
            }
            return (int) Math.round(sg / sw);
        }

        /** Adds, as fixed columns, the footprint and the levelled margin (3 blocks, corners rounded) of each near plot that lie in the area of this one. */
        void addNeighbourColumns(PathPainter.ColumnView view, Map<Long, Col> byKey, Map<Long, Integer> heights) {
            for (int[] n : near) {
                for (int x = n[0] - MARGIN - FREE_RING; x <= n[1] + MARGIN + FREE_RING; x++) {
                    for (int z = n[2] - MARGIN - FREE_RING; z <= n[3] + MARGIN + FREE_RING; z++) {
                        if (x < b.minX() - REACH - SAMPLE_BAND || x > b.maxX() + REACH + SAMPLE_BAND
                                || z < b.minZ() - REACH - SAMPLE_BAND || z > b.maxZ() + REACH + SAMPLE_BAND) {
                            continue;
                        }
                        long k = PathPainter.key(x, z);
                        if (byKey.containsKey(k) || site.roads().contains(k) && !site.footprints().contains(k)) {
                            continue;
                        }
                        double dist = Math.sqrt(dist2(x, z, n[0], n[1], n[2], n[3]));
                        if (dist > MARGIN + FREE_RING || site.footprints().contains(k) && dist > 0) {
                            continue;
                        }
                        int[] bounds = site.bounds();
                        if (bounds != null && (x < bounds[0] || x > bounds[1] || z < bounds[2] || z > bounds[3])) {
                            continue;
                        }
                        Col c = new Col(x, z, Mode.LEVEL, 0);
                        // Within a block of the levelled margin the allowed gap is 0: the fade of that plot is at the level there too.
                        c.free = dist >= MARGIN + 1;
                        c.g = dist == 0 ? n[4] : level(x, z);
                        c.t = c.g;
                        c.h = heights.computeIfAbsent(k, kk -> view.surfaceY(c.x, c.z));
                        byKey.put(k, c);
                    }
                }
            }
        }

        /**
         * The share of the noise a fade column takes: 0 on a lane, and next to another plot 0 within four columns of the line where the two plots own equally
         * many columns, 1 eight columns from it, so both plots agree there and the noise carries on either side.
         */
        double plainFactor(int x, int z) {
            if (lane.contains(PathPainter.key(x, z))) {
                return 0;
            }
            double mine = Math.sqrt(dist2(x, z, b.minX(), b.maxX(), b.minZ(), b.maxZ()));
            double f = 1;
            for (int i = 0; i < site.buildings().size(); i++) {
                VillagePlan.Placed o = site.buildings().get(i);
                if (i == index) {
                    continue;
                }
                double theirs = Math.sqrt(dist2(x, z, o.minX(), o.maxX(), o.minZ(), o.maxZ()));
                if (theirs <= REACH + 3) {
                    f = Math.min(f, Math.max(0, Math.abs(theirs - mine) - 4) / 4.0);
                }
            }
            return Math.min(1, f);
        }

        /** The lowest and highest level among this plot and the plots within BLEND_FULL of the column, null when no other plot is that near. */
        int[] between(int x, int z) {
            int lo = ground;
            int hi = ground;
            boolean any = false;
            for (int[] n : near) {
                if (Math.sqrt(dist2(x, z, n[0], n[1], n[2], n[3])) <= BLEND_FULL) {
                    lo = Math.min(lo, n[4]);
                    hi = Math.max(hi, n[4]);
                    any = true;
                }
            }
            return any ? new int[] {lo, hi} : null;
        }

        /** Distance in columns (1 or 2) to the nearest road column that is not part of this plot's own path, 0 when none is that near. */
        private int roadDistance(int x, int z) {
            int best = 0;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    long k = PathPainter.key(x + dx, z + dz);
                    if (site.roads().contains(k) && !access.contains(k) && !lane.contains(k)) {
                        int r = Math.max(Math.abs(dx), Math.abs(dz));
                        if (best == 0 || r < best) {
                            best = r;
                        }
                    }
                }
            }
            return best;
        }

        /** The heights (lowest, highest) a fade column next to a foreign road may take: within a block of each road column it touches. */
        int[] roadRange(int x, int z, PathPainter.ColumnView view, Map<Long, Integer> heights) {
            int lo = Integer.MIN_VALUE;
            int hi = Integer.MAX_VALUE;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long k = PathPainter.key(x + dx, z + dz);
                    if (site.roads().contains(k) && !access.contains(k) && !lane.contains(k)) {
                        int h = heights.computeIfAbsent(k, kk -> view.surfaceY(x + dx2(kk, x), z + dz2(kk, z)));
                        lo = Math.max(lo, h - 1);
                        hi = Math.min(hi, h + 1);
                    }
                }
            }
            if (lo == Integer.MIN_VALUE) {
                return null;
            }
            if (lo > hi) {
                lo = hi = (lo + hi) / 2;
            }
            return new int[] {lo, hi};
        }

        private static int dx2(long key, int x) {
            return (int) (key >> 32) - x;
        }

        private static int dz2(long key, int z) {
            return (int) key - z;
        }

        /** How the column is treated, or null when this plot never writes nor reads it. */
        Col classify(int x, int z) {
            int[] bounds = site.bounds();
            if (bounds != null && (x < bounds[0] || x > bounds[1] || z < bounds[2] || z > bounds[3])) {
                return null;
            }
            long k = PathPainter.key(x, z);
            boolean own = own(x, z);
            if (round) {
                return classifyRound(x, z, k, own);
            }
            if (!own && (site.footprints().contains(k) || lostToOther(x, z))) {
                return null;
            }
            boolean road = site.roads().contains(k);
            if (!own && road && !access.contains(k) && !lane.contains(k)) {
                return null;
            }
            double inner = Math.sqrt(dist2(x, z, innerMinX, innerMaxX, innerMinZ, innerMaxZ));
            double d = inner - MARGIN;
            for (long a : access) {
                d = Math.min(d, Math.hypot(x - (int) (a >> 32), z - (int) a));
            }
            // the fade starts beyond the entrance zone, as it does beyond the levelled area
            for (long a : entry) {
                d = Math.min(d, Math.hypot(x - (int) (a >> 32), z - (int) a));
            }
            // Past the levelled area of a neighbouring plot too: the fade of two plots that meet uses the nearest one.
            for (int[] n : near) {
                d = Math.min(d, Math.max(0, Math.sqrt(dist2(x, z, n[0], n[1], n[2], n[3])) - MARGIN));
            }
            Col c;
            if (own) {
                c = new Col(x, z, Mode.LEVEL, 0);
                c.g = ground;
                return c;
            }
            if (access.contains(k)) {
                c = new Col(x, z, Mode.LEVEL, 0);
                c.g = ground;
                return c;
            }
            if (entry.contains(k)) {
                // the entrance: the pad level exactly (not blended with the neighbours), nothing above, no plants
                c = new Col(x, z, Mode.LEVEL, 0);
                c.g = ground;
                return c;
            }
            if (doorZone.contains(k) && (roadDistance(x, z) != 1 || access.contains(k) || own)) {
                // the way in front of the door is never raised or hollowed by the fade
                c = new Col(x, z, Mode.LEVEL, 0);
                c.g = level(x, z);
                c.plant = true;
                return c;
            }
            if (lane.contains(k)) {
                c = new Col(x, z, Mode.FADE, Math.max(1, d));
                c.g = level(x, z);
                return c;
            }
            if (inner <= MARGIN) {
                int road2 = roadDistance(x, z);
                c = road2 > 0 ? new Col(x, z, Mode.FADE, road2) : new Col(x, z, Mode.LEVEL, 0);
            } else {
                c = new Col(x, z, d <= FADE_MAX ? Mode.FADE : Mode.SAMPLE, d);
            }
            c.g = level(x, z);
            c.plant = c.mode != Mode.SAMPLE;
            return c;
        }
    }
}
