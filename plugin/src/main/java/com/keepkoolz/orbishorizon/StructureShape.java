package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Shape of the balloon, read once from the prefab: list of blocks with
 * their position relative to the prefab origin.
 */
public final class StructureShape {

    /**
     * Block used as a marker to find a placed balloon: the mod's burner, since
     * the removal of the brazier. The prefab brazier no longer exists.
     */
    public static final String ANCHOR_BLOCK = "Hotair_Balloon_Burner";
    /** Burner (fuel tank, flame in the "On" state), same as the marker. */
    public static final String BURNER_BLOCK = "Hotair_Balloon_Burner";
    /**
     * Basket seat: the 4 stools of the prefab, at the corners of the basket. On the ground they work
     * as in the game (Block_Seat, nothing was changed), in flight they receive the passengers.
     */
    public static final String SEAT_BLOCK = "Furniture_Crude_Stool";
    /**
     * Basket ladder. In flight it is folded: only the top cell of each column
     * of ladders (attached to the basket) exists. The other cells are "unfolded": placed with the prefab,
     * but not in the flight model, nor in the collisions, nor in the room tests.
     */
    public static final String LADDER_BLOCK = "Furniture_Kweebec_Ladder";

    /**
     * A prefab block. filler is the prefab's "filler" value: 0 for the origin cell of a block, non-zero for the other
     * cells of a multi-cell block (the engine bench is the origin cell only).
     */
    public record Cell(int x, int y, int z, String name, int filler) {
        public Cell(int x, int y, int z, String name) {
            this(x, y, z, name, 0);
        }

        /** Name without "*" prefix or state suffix (e.g. "_State_Definitions_OpenDoorOut"). */
        public String baseName() {
            String n = name.startsWith("*") ? name.substring(1) : name;
            int i = n.indexOf("_State_Definitions");
            return i >= 0 ? n.substring(0, i) : n;
        }

        public Vector3i rotated(Rotation rotation) {
            return rotation.rotateYaw(new Vector3i(x, y, z), new Vector3i());
        }
    }

    private final String prefabPath;
    private final List<Cell> cells;
    private final Cell anchor;
    private final Cell burner;
    private final List<Cell> seats;
    /** Cells of older placed structures that the current prefab no longer has: locked and removed, never pasted. */
    private final List<Cell> legacyCells;
    private final List<Cell> flightCells;
    private final List<Cell> unfoldedLadder;
    private final int flightBottomGap;
    /** the prefab cells by position (prefab frame), and the box that contains them. */
    private final java.util.Map<Long, Cell> byPosition = new java.util.HashMap<>();
    private final int[] bounds = new int[6];

    private StructureShape(String prefabPath, List<Cell> cells, Cell anchor, Cell burner, List<Cell> seats) {
        this(prefabPath, cells, anchor, burner, seats, List.of());
    }

    private StructureShape(String prefabPath, List<Cell> cells, Cell anchor, Cell burner, List<Cell> seats, List<Cell> legacyCells) {
        this.prefabPath = prefabPath;
        this.legacyCells = legacyCells;
        this.cells = cells;
        // a ladder cell is unfolded if another ladder is just above it.
        java.util.Set<java.util.List<Integer>> ladders = new java.util.HashSet<>();
        for (Cell c : cells) {
            if (LADDER_BLOCK.equals(c.baseName())) {
                ladders.add(java.util.List.of(c.x(), c.y(), c.z()));
            }
        }
        List<Cell> flight = new ArrayList<>(cells.size());
        List<Cell> unfolded = new ArrayList<>();
        int minAll = Integer.MAX_VALUE;
        int minFlight = Integer.MAX_VALUE;
        for (Cell c : cells) {
            minAll = Math.min(minAll, c.y());
            // the whole ladder is folded in flight, its top cell too (it stuck out of the basket, on the outside of
            // the nacelle wall, decision of the user). Every ladder cell yields to the terrain at landing like the unfolded ones.
            if (LADDER_BLOCK.equals(c.baseName())) {
                unfolded.add(c);
            } else {
                flight.add(c);
                minFlight = Math.min(minFlight, c.y());
            }
        }
        this.flightCells = Collections.unmodifiableList(flight);
        this.unfoldedLadder = Collections.unmodifiableList(unfolded);
        this.flightBottomGap = cells.isEmpty() ? 0 : minFlight - minAll;
        this.anchor = anchor;
        this.burner = burner;
        this.seats = seats;
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (Cell c : legacyCells) {
            b[0] = Math.min(b[0], c.x());
            b[1] = Math.min(b[1], c.y());
            b[2] = Math.min(b[2], c.z());
            b[3] = Math.max(b[3], c.x());
            b[4] = Math.max(b[4], c.y());
            b[5] = Math.max(b[5], c.z());
        }
        for (Cell c : cells) {
            byPosition.put(pack(c.x(), c.y(), c.z()), c);
            b[0] = Math.min(b[0], c.x());
            b[1] = Math.min(b[1], c.y());
            b[2] = Math.min(b[2], c.z());
            b[3] = Math.max(b[3], c.x());
            b[4] = Math.max(b[4], c.y());
            b[5] = Math.max(b[5], c.z());
        }
        System.arraycopy(b, 0, bounds, 0, 6);
    }

    /**
     * A shape with the same anchor, burner and seats as this one and other cells (the transport balloon with its
     * cage lowered or its side open, TransportCage.cells). The ladder, flight cells and bounds are recomputed.
     */
    /** Shape made of the given cells only, without anchor or burner (test hook). */
    static StructureShape ofCells(List<Cell> cells) {
        List<Cell> seatCells = new java.util.ArrayList<>();
        for (Cell c : cells) {
            if (SEAT_BLOCK.equals(c.baseName())) {
                seatCells.add(c);
            }
        }
        return new StructureShape("", Collections.unmodifiableList(cells), null, null, seatCells);
    }

    /**
     * Same shape with other cells. The anchor is re-read from the new cells at its position (a renamed anchor block, for
     * example a plank in the wood of the biome); the old anchor stays when no new cell is there.
     */
    /** Shape made of the given cells with an anchor and legacy cells (test hook). */
    static StructureShape ofCells(List<Cell> cells, Cell anchor, List<Cell> legacy) {
        return new StructureShape("", Collections.unmodifiableList(cells), anchor, null, List.of(),
                Collections.unmodifiableList(new ArrayList<>(legacy)));
    }

    StructureShape withCells(List<Cell> newCells) {
        Cell a = anchor;
        if (a != null) {
            for (Cell c : newCells) {
                if (c.x() == a.x() && c.y() == a.y() && c.z() == a.z() && c.filler() == a.filler()) {
                    a = c;
                    break;
                }
            }
        }
        return new StructureShape(prefabPath, Collections.unmodifiableList(newCells), a, burner, seats, legacyCells);
    }

    /** Same shape with legacy cells: cells of structures placed by an older prefab, counted in the bounds, locked and removed. */
    StructureShape withLegacyCells(List<Cell> legacy) {
        if (legacy == null || legacy.isEmpty()) {
            return this;
        }
        return new StructureShape(prefabPath, cells, anchor, burner, seats, Collections.unmodifiableList(new ArrayList<>(legacy)));
    }

    /** Legacy cells (prefab frame), never part of cells(). */
    List<Cell> legacyCells() {
        return legacyCells;
    }

    /** The legacy cell at this position (prefab frame), null if none. */
    Cell legacyAt(int x, int y, int z) {
        for (Cell c : legacyCells) {
            if (c.x() == x && c.y() == y && c.z() == z) {
                return c;
            }
        }
        return null;
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x + 512) << 40) | ((long) (y + 512) << 20) | (long) (z + 512);
    }

    /** True when the cell is the origin cell (filler 0) of a block of the given base name. */
    static boolean isMarker(Cell c, String blockName) {
        return c.filler() == 0 && blockName.equals(c.baseName());
    }

    public static StructureShape load(String prefabPath) throws IOException {
        return load(prefabPath, ANCHOR_BLOCK, true);
    }

    /**
     * Reads a prefab. anchorBlock is the marker block (unique). Without requireBurner (the tent), the prefab
     * does not need a burner and burner() returns null.
     */
    public static StructureShape load(String prefabPath, String anchorBlock, boolean requireBurner) throws IOException {
        return load(prefabPath, anchorBlock, requireBurner, null);
    }

    /**
     * Cells of any prefab, in the paste frame, for the structures that are not registered (the buildings of a village): no marker
     * block is needed and the first cell stands for the anchor.
     */
    public static StructureShape loadCells(String prefabPath) throws IOException {
        return load(prefabPath, null, false, null);
    }

    /** Same, with the anchor taken among the cells of its block at the prefab position anchorAt {x, y, z} (null: the last one). */
    public static StructureShape load(String prefabPath, String anchorBlock, boolean requireBurner, int[] anchorAt) throws IOException {
        Path path = PrefabStore.get().findAssetPrefabPath(prefabPath);
        if (path == null) {
            throw new IOException("Prefab not found: " + prefabPath);
        }
        BsonDocument doc = BsonDocument.parse(Files.readString(path, StandardCharsets.UTF_8));
        BsonArray blocks = doc.getArray("blocks");
        // The game removes the prefab anchor from the block coordinates when it loads a prefab: cells are in the paste frame.
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        List<Cell> cells = new ArrayList<>(blocks.size());
        Cell anchor = null;
        Cell burner = null;
        List<Cell> seats = new ArrayList<>();
        for (BsonValue v : blocks) {
            BsonDocument b = v.asDocument();
            if ("Empty".equals(b.getString("name").getValue())) {
                // An empty block only clears space when the prefab is pasted: it is no block of the structure.
                continue;
            }
            Cell c = new Cell(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay,
                    b.getNumber("z").intValue() - az, b.getString("name").getValue(),
                    b.containsKey("filler") ? b.getNumber("filler").intValue() : 0);
            cells.add(c);
            // Filler cells of a multi-cell block never serve as anchor or burner: only the origin cell does.
            if (anchorBlock != null && isMarker(c, anchorBlock) && (anchorAt == null || (c.x() == anchorAt[0] && c.y() == anchorAt[1] && c.z() == anchorAt[2]))) {
                anchor = c;
            }
            // With requireBurner the anchor is the burner (the transit balloon's own burner block is its anchor, not the standard one).
            if (anchorBlock != null && isMarker(c, requireBurner ? anchorBlock : BURNER_BLOCK)) {
                burner = c;
            }
            if (SEAT_BLOCK.equals(c.baseName())) {
                seats.add(c);
            }
        }
        // Stable order of the seats: by z then by x, in the prefab frame.
        seats.sort(Comparator.comparingInt(Cell::z).thenComparingInt(Cell::x));
        if (anchorBlock == null && !cells.isEmpty()) {
            // A building without a marker block: any cell stands for the anchor (nothing reads it).
            anchor = cells.get(0);
        }
        if (anchor == null) {
            throw new IOException("The prefab has no anchor block " + anchorBlock);
        }
        if (requireBurner && burner == null) {
            throw new IOException("The prefab has no burner " + anchorBlock);
        }
        return new StructureShape(prefabPath, Collections.unmodifiableList(cells), anchor, burner,
                Collections.unmodifiableList(seats));
    }

    public String prefabPath() {
        return prefabPath;
    }

    public List<Cell> cells() {
        return cells;
    }

    /**
     * Cells of the prefab in flight: all except the unfolded ladder cells. This is the list for collisions,
     * room tests (landing, resume), recognition at take-off and the
     * "in the air" test. The full prefab (`cells()`) is used for placement, block removal, chests
     * and the chunk computation.
     */
    public List<Cell> flightCells() {
        return flightCells;
    }

    /** Unfolded ladder cells (absent in flight, placed with the prefab unless the terrain occupies them). */
    public List<Cell> unfoldedLadder() {
        return unfoldedLadder;
    }

    /** Height, in cells, between the bottom of the full prefab and the bottom of the flight cells (the length of the unfolded ladder). */
    public int flightBottomGap() {
        return flightBottomGap;
    }

    public Cell anchor() {
        return anchor;
    }

    /** The burner, null for a prefab loaded without requireBurner. */
    public Cell burner() {
        return burner;
    }

    /** The seats (stools) of the basket, in the prefab frame. The passenger limit is their number. */
    public List<Cell> seats() {
        return seats;
    }

    /** The prefab cell at this position (prefab frame, before rotation), null if the prefab has no block there. */
    public Cell cellAt(int x, int y, int z) {
        return byPosition.get(pack(x, y, z));
    }

    /** The box {minX, minY, minZ, maxX, maxY, maxZ} that contains all the prefab blocks (prefab frame, before rotation), as a copy. */
    public int[] bounds() {
        return bounds.clone();
    }

    /** True if the position (prefab frame) is in the box that contains all the prefab blocks. */
    public boolean inBounds(int x, int y, int z) {
        return x >= bounds[0] && y >= bounds[1] && z >= bounds[2] && x <= bounds[3] && y <= bounds[4] && z <= bounds[5];
    }
}
