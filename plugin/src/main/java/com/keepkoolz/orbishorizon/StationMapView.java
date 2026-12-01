package com.keepkoolz.orbishorizon;

import java.util.ArrayList;
import java.util.List;

/** Projection of stations onto the journal map rectangle, and the dotted segments between linked stations. Pure geometry. */
final class StationMapView {

    /** Size of the map group over the two pages of the book. */
    static final int MAP_WIDTH = 976;
    static final int MAP_HEIGHT = 606;
    static final int MARGIN = 36;
    /** Radius of a station dot (a 20 x 20 picture), kept clear of dashes. */
    static final int DOT_RADIUS = 10;
    static final int LABEL_CHAR_WIDTH = 7;
    static final int LABEL_HEIGHT = 18;
    /** Distance between the centre of a dot and the start of its name, a few pixels past the dot edge. */
    static final int LABEL_GAP = 14;
    /** Most passes of {@link #spread}. */
    static final int SPREAD_PASSES = 30;
    /** Distance kept between a spread point and the edge of the map. */
    static final int SPREAD_MARGIN = 16;
    /** Size of the top right corner of the map where the bookmark ribbon hangs, kept free of stations. */
    static final int BOOKMARK_WIDTH = 70;
    static final int BOOKMARK_HEIGHT = 130;
    static final Rect BOOKMARK_ZONE = bookmarkZone(MAP_WIDTH);
    /** Size of the bottom left square of the map taken by the wind rose and its four letters, kept free of stations. */
    static final int COMPASS_BOX = 152;
    static final Rect COMPASS_ZONE = compassZone(MAP_HEIGHT);
    /** Zones of the map that stations keep out of. */
    static final List<Rect> FORBIDDEN_ZONES = List.of(BOOKMARK_ZONE, COMPASS_ZONE);
    /** Zones the map caption (top, between the margins of the page) and the route button (bottom right) take. */
    static final Rect CAPTION_ZONE = new Rect(80, 0, MAP_WIDTH - 160, 24);
    static final Rect ROUTE_BUTTON_ZONE = new Rect(MAP_WIDTH - 150, MAP_HEIGHT - 36, 150, 36);
    /** Zones the ink stamps keep out of, on top of the stations' own. */
    static final List<Rect> STAMP_FORBIDDEN_ZONES = List.of(BOOKMARK_ZONE, COMPASS_ZONE, CAPTION_ZONE, ROUTE_BUTTON_ZONE);
    /** Size of an ink stamp (a 48 x 48 picture), and the distance between two candidate positions. */
    static final int STAMP_SIZE = 48;
    static final int STAMP_STEP = 56;
    /** Most stamps on the map. */
    static final int MAX_STAMPS = 40;
    /** Largest random shift of a candidate from its grid position. */
    private static final int STAMP_JITTER = 4;
    /** Free pixels kept between a stamp and a station box, enough for the slack of the real name box. */
    private static final int STAMP_CLEARANCE = 6;
    static final int MAX_DASHES = 12;
    /** Pixels between two dots at the tightest. */
    private static final int DASH_SPACING = 14;

    private StationMapView() {
    }

    /** A pixel position inside the map rectangle. */
    record Point(int left, int top) {
    }

    /**
     * The station the player stands in: the nearest node whose marker point is within {@code radius} blocks (horizontal, inclusive,
     * as the discovery of a station) of (px, pz), or -1 when there is none or the position is unknown (NaN). The first of two
     * equally near nodes wins. Pure.
     */
    static int currentStation(List<StationRoutes.Node> nodes, double px, double pz, double radius) {
        if (Double.isNaN(px) || Double.isNaN(pz)) {
            return -1;
        }
        int best = -1;
        double bestSq = Double.MAX_VALUE;
        for (int i = 0; i < nodes.size(); i++) {
            StationRoutes.Node n = nodes.get(i);
            if (!SkyLog.stationInReach(px, pz, n.x(), n.z(), radius)) {
                continue;
            }
            double dx = n.x() - px, dz = n.z() - pz;
            double sq = dx * dx + dz * dz;
            if (sq < bestSq) {
                bestSq = sq;
                best = i;
            }
        }
        return best;
    }

    /**
     * Projects the nodes with one scale on both axes (north, -Z, at the top), centred in the rectangle. A zero extent on
     * both axes puts every point at the centre.
     */
    static List<Point> project(List<StationRoutes.Node> nodes, int width, int height, int margin) {
        List<Point> out = new ArrayList<>(nodes.size());
        if (nodes.isEmpty()) {
            return out;
        }
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (StationRoutes.Node n : nodes) {
            minX = Math.min(minX, n.x());
            maxX = Math.max(maxX, n.x());
            minZ = Math.min(minZ, n.z());
            maxZ = Math.max(maxZ, n.z());
        }
        double spanX = maxX - minX, spanZ = maxZ - minZ;
        double availW = Math.max(0, width - 2.0 * margin), availH = Math.max(0, height - 2.0 * margin);
        double scale;
        if (spanX <= 0 && spanZ <= 0) {
            scale = 0;
        } else if (spanX <= 0) {
            scale = availH / spanZ;
        } else if (spanZ <= 0) {
            scale = availW / spanX;
        } else {
            scale = Math.min(availW / spanX, availH / spanZ);
        }
        double offX = width / 2.0 - (minX + maxX) / 2.0 * scale;
        double offZ = height / 2.0 - (minZ + maxZ) / 2.0 * scale;
        for (StationRoutes.Node n : nodes) {
            out.add(new Point((int) Math.round(n.x() * scale + offX), (int) Math.round(n.z() * scale + offZ)));
        }
        return out;
    }

    /** Evenly spaced points strictly between a and b: at most {@code max}, one every 14 px at the tightest, none when closer. */
    static List<Point> dashes(Point a, Point b, int max) {
        return dashes(a, b, max, 0);
    }

    /**
     * Same, between the two ends moved {@code inset} px towards each other along the segment (the radius of a dot, so that
     * the dashes start at the edge of the dots and not on them).
     */
    static List<Point> dashes(Point a, Point b, int max, int inset) {
        List<Point> out = new ArrayList<>();
        double dx = b.left() - a.left(), dz = b.top() - a.top();
        double distance = Math.sqrt(dx * dx + dz * dz);
        double usable = distance - 2.0 * inset;
        if (usable <= 0) {
            return out;
        }
        int count = Math.min(max, (int) Math.floor(usable / DASH_SPACING) - 1);
        if (count <= 0) {
            return out;
        }
        double ux = dx / distance, uz = dz / distance;
        double startX = a.left() + ux * inset, startZ = a.top() + uz * inset;
        for (int i = 1; i <= count; i++) {
            double t = i / (double) (count + 1) * usable;
            out.add(new Point((int) Math.round(startX + ux * t), (int) Math.round(startZ + uz * t)));
        }
        return out;
    }

    /** A rectangle of the map, in pixels. */
    record Rect(int left, int top, int width, int height) {
    }

    /** The bookmark corner of a map of this width. */
    static Rect bookmarkZone(int width) {
        return new Rect(width - BOOKMARK_WIDTH, 0, BOOKMARK_WIDTH, BOOKMARK_HEIGHT);
    }

    /** The wind rose corner of a map of this height. */
    static Rect compassZone(int height) {
        return new Rect(0, height - COMPASS_BOX, COMPASS_BOX, COMPASS_BOX);
    }

    /**
     * Moves overlapping stations apart. The box of a station is its dot (20 x 20) and its name (18 high, 14 px from the dot centre) on
     * the side {@link #labels} picks. For each pair of overlapping boxes, in index order, the two points move apart by half
     * the overlap along the axis where it is smaller (the sign comes from the relative position, the lower index goes first
     * on a tie). After each pass every point is brought back inside the map margin and out of every forbidden rectangle. Stops
     * when nothing overlaps or after {@link #SPREAD_PASSES} passes. Returns new points, same order, input untouched.
     */
    static List<Point> spread(List<Point> points, List<Integer> labelWidths, int width, int height, List<Rect> forbidden) {
        int n = points.size();
        int[] x = new int[n], y = new int[n], w = new int[n];
        for (int i = 0; i < n; i++) {
            x[i] = points.get(i).left();
            y[i] = points.get(i).top();
            w[i] = labelWidths.get(i) == null ? 0 : labelWidths.get(i);
        }
        int[] boxI = new int[4], boxJ = new int[4];
        for (int pass = 0; pass < SPREAD_PASSES; pass++) {
            boolean moved = false;
            for (int i = 0; i < n; i++) {
                box(x[i], y[i], w[i], width, boxI);
                for (int j = i + 1; j < n; j++) {
                    box(x[j], y[j], w[j], width, boxJ);
                    int ox = Math.min(boxI[2], boxJ[2]) - Math.max(boxI[0], boxJ[0]);
                    int oy = Math.min(boxI[3], boxJ[3]) - Math.max(boxI[1], boxJ[1]);
                    if (ox <= 0 || oy <= 0) {
                        continue;
                    }
                    moved = true;
                    if (ox <= oy) {
                        int dir = boxI[0] + boxI[2] <= boxJ[0] + boxJ[2] ? 1 : -1;
                        x[i] -= dir * (ox / 2);
                        x[j] += dir * (ox - ox / 2);
                    } else {
                        int dir = boxI[1] + boxI[3] <= boxJ[1] + boxJ[3] ? 1 : -1;
                        y[i] -= dir * (oy / 2);
                        y[j] += dir * (oy - oy / 2);
                    }
                    box(x[i], y[i], w[i], width, boxI);
                }
            }
            for (int i = 0; i < n; i++) {
                x[i] = Math.max(SPREAD_MARGIN, Math.min(width - SPREAD_MARGIN, x[i]));
                y[i] = Math.max(SPREAD_MARGIN, Math.min(height - SPREAD_MARGIN, y[i]));
                for (Rect zone : forbidden) {
                    leaveZone(x, y, w, i, width, height, zone);
                }
            }
            if (!moved) {
                break;
            }
        }
        List<Point> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(new Point(x[i], y[i]));
        }
        return out;
    }

    /** Fills {left, top, right, bottom} of the station box for a point and a name width. */
    private static void box(int px, int py, int labelWidth, int width, int[] out) {
        boolean leftSide = px + LABEL_GAP + labelWidth > width;
        out[0] = leftSide ? Math.min(px - DOT_RADIUS, px - LABEL_GAP - labelWidth) : px - DOT_RADIUS;
        out[2] = leftSide ? px + DOT_RADIUS : Math.max(px + DOT_RADIUS, px + LABEL_GAP + labelWidth);
        out[1] = py - LABEL_HEIGHT / 2;
        out[3] = py + LABEL_HEIGHT / 2;
    }

    private static boolean meets(int[] box, Rect r) {
        return box[0] < r.left() + r.width() && r.left() < box[2] && box[1] < r.top() + r.height() && r.top() < box[3];
    }

    /** Moves point i out of the forbidden rectangle, whole box included, by the shortest way that stays in the map. */
    private static void leaveZone(int[] x, int[] y, int[] w, int i, int width, int height, Rect zone) {
        if (zone == null) {
            return;
        }
        int[] b = new int[4];
        box(x[i], y[i], w[i], width, b);
        if (!meets(b, zone)) {
            return;
        }
        // Shifts that bring the box just clear of the zone: down, up, right, left.
        int[][] ways = {
                {0, zone.top() + zone.height() - b[1]},
                {0, -(b[3] - zone.top())},
                {zone.left() + zone.width() - b[0], 0},
                {-(b[2] - zone.left()), 0}
        };
        java.util.Arrays.sort(ways, java.util.Comparator.comparingInt(m -> Math.abs(m[0]) + Math.abs(m[1])));
        for (int[] way : ways) {
            int nx = Math.max(SPREAD_MARGIN, Math.min(width - SPREAD_MARGIN, x[i] + way[0]));
            int ny = Math.max(SPREAD_MARGIN, Math.min(height - SPREAD_MARGIN, y[i] + way[1]));
            box(nx, ny, w[i], width, b);
            if (!meets(b, zone)) {
                x[i] = nx;
                y[i] = ny;
                return;
            }
        }
    }

    /** Where a name is written: the top left of its box, and whether it sits left of its dot (text ending 8 px before it). */
    record Label(int left, int top, boolean leftSide) {
    }

    /**
     * Places the name of every point (same index), vertically centred on its dot. A name starts 14 px right of its dot centre, or
     * ends 14 px left of it when it would pass the right edge. Width is estimated at 7 px per character and height is 18 px.
     * Boxes are kept inside the map.
     */
    static List<Label> labels(List<Point> points, List<String> names, int width, int height) {
        List<Label> out = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            int w = (names.get(i) == null ? 0 : names.get(i).length()) * LABEL_CHAR_WIDTH;
            boolean leftSide = p.left() + LABEL_GAP + w > width;
            int left = leftSide ? p.left() - LABEL_GAP - w : p.left() + LABEL_GAP;
            out.add(new Label(Math.max(0, left), clampTop(p.top() - LABEL_HEIGHT / 2, height), leftSide));
        }
        return out;
    }

    private static int clampTop(int top, int height) {
        return Math.max(0, Math.min(top, height - LABEL_HEIGHT));
    }

    /** An ink stamp: the top left of its 48 x 48 box and its texture name (for example MapPine). */
    record Stamp(int left, int top, String texture) {
    }

    /**
     * Ink stamps for the background of the map. Candidates sit on a grid of {@link #STAMP_STEP} px, each shifted by a few pixels drawn
     * from the seed, and are visited in an order shuffled by the seed. A candidate is kept when its box stays inside the map and
     * meets no station (dot and name box as in {@link #spread}, plus a small clearance), no forbidden zone and no stamp already
     * kept, until {@link #MAX_STAMPS} are placed. Its texture is chosen by the seed among those of the category of the nearest
     * station. No station gives no stamp. Pure: the same input gives the same stamps.
     */
    static List<Stamp> stamps(List<Point> dots, List<Integer> labelWidths, List<String> categories, List<Rect> forbidden,
                              int width, int height, long seed) {
        List<Stamp> out = new ArrayList<>();
        int n = dots.size();
        if (n == 0 || width < STAMP_SIZE || height < STAMP_SIZE) {
            return out;
        }
        int[][] boxes = new int[n][4];
        for (int i = 0; i < n; i++) {
            box(dots.get(i).left(), dots.get(i).top(), labelWidths.get(i) == null ? 0 : labelWidths.get(i), width, boxes[i]);
        }
        int cols = (width - STAMP_SIZE) / STAMP_STEP + 1, rows = (height - STAMP_SIZE) / STAMP_STEP + 1;
        int slackX = (width - STAMP_SIZE) - (cols - 1) * STAMP_STEP, slackY = (height - STAMP_SIZE) - (rows - 1) * STAMP_STEP;
        java.util.Random rng = new java.util.Random(seed);
        List<int[]> candidates = new ArrayList<>(cols * rows);
        for (int gy = 0; gy < rows; gy++) {
            for (int gx = 0; gx < cols; gx++) {
                int left = slackX / 2 + gx * STAMP_STEP + rng.nextInt(2 * STAMP_JITTER + 1) - STAMP_JITTER;
                int top = slackY / 2 + gy * STAMP_STEP + rng.nextInt(2 * STAMP_JITTER + 1) - STAMP_JITTER;
                candidates.add(new int[]{left, top, rng.nextInt(1 << 20)});
            }
        }
        java.util.Collections.shuffle(candidates, rng);
        int[] stamp = new int[4];
        for (int[] c : candidates) {
            if (out.size() >= MAX_STAMPS) {
                break;
            }
            int left = c[0], top = c[1];
            if (left < 0 || top < 0 || left + STAMP_SIZE > width || top + STAMP_SIZE > height) {
                continue;
            }
            stamp[0] = left - STAMP_CLEARANCE;
            stamp[1] = top - STAMP_CLEARANCE;
            stamp[2] = left + STAMP_SIZE + STAMP_CLEARANCE;
            stamp[3] = top + STAMP_SIZE + STAMP_CLEARANCE;
            boolean free = true;
            for (int i = 0; i < n && free; i++) {
                free = !overlaps(stamp, boxes[i]);
            }
            for (int i = 0; i < forbidden.size() && free; i++) {
                free = !meets(stamp, forbidden.get(i));
            }
            for (int i = 0; i < out.size() && free; i++) {
                Stamp o = out.get(i);
                free = !overlaps(stamp, new int[]{o.left(), o.top(), o.left() + STAMP_SIZE, o.top() + STAMP_SIZE});
            }
            if (!free) {
                continue;
            }
            int nearest = 0;
            long best = Long.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                long dx = dots.get(i).left() - (left + STAMP_SIZE / 2), dy = dots.get(i).top() - (top + STAMP_SIZE / 2);
                if (dx * dx + dy * dy < best) {
                    best = dx * dx + dy * dy;
                    nearest = i;
                }
            }
            List<String> textures = MapBiome.textures(categories.get(nearest));
            out.add(new Stamp(left, top, textures.get(c[2] % textures.size())));
        }
        return out;
    }

    private static boolean overlaps(int[] a, int[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }
}
