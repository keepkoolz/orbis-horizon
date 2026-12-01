package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The role markers, the seats, the farm animals and the beds of a building prefab, in the frame of the prefab (relative to its anchor, as
 * the NPC points are). Markers keep the order in which the prefab lists them. A seat entry stands for one place, so a block with two places
 * appears twice with the same cell and rotation.
 */
public record ResidentLayout(List<Marker> markers, List<Seat> seats, List<Animal> animals, List<Bed> beds) {
    /** The layout of a building without residents. */
    static final ResidentLayout EMPTY = new ResidentLayout(List.of(), List.of(), List.of(), List.of());
    /** The game roles of the animals a farm keeps. */
    static final Set<String> LIVESTOCK_ROLES = Set.of("Chicken", "Chicken_Chick", "Cow", "Cow_Calf", "Sheep", "Sheep_Lamb");
    /** Beds a villager sleeps in. */
    static final java.util.Set<String> BED_BLOCKS = java.util.Set.of("Furniture_Tavern_Bed", "Furniture_Village_Bed");
    /** Fewest seats (places) of a tavern or an inn. */
    static final int MIN_SEATS = 4;
    /** Fewest trapper points of a cabin: the round of the trapper. */
    static final int MIN_TRAPPER_POINTS = 3;
    /** Fewest farmer points of a farm: the round of the farmer. */
    static final int MIN_FARMER_POINTS = 3;
    /** Fewest witch points of a witch house: the round of the witch. */
    static final int MIN_WITCH_POINTS = 3;
    /** Fewest waiters of a tavern or an inn. */
    static final int MIN_WAITERS = 2;

    /** Seat blocks of the bar: the patrons on them are those of the counter. */
    static final java.util.Set<String> BAR_STOOLS = java.util.Set.of("Furniture_Tavern_Stool", "Furniture_Faun_Stool");

    private static final String BARKEEPER = "Village_Barkeeper";
    private static final String GUEST = "Village_Guest";
    private static final String WAITER = "Village_Waiter";
    private static final String PILOT = "Village_Pilot";
    private static final String SHOPKEEPER = "Village_Shopkeeper";
    private static final String BAKER = "Village_Baker";
    private static final String TRAPPER = "Village_Trapper";
    private static final String FARMER = "Village_Farmer";
    private static final String WITCH = "Village_Witch";

    public ResidentLayout {
        markers = List.copyOf(markers);
        seats = List.copyOf(seats);
        animals = List.copyOf(animals);
        beds = List.copyOf(beds);
    }

    /** A layout without beds. */
    public ResidentLayout(List<Marker> markers, List<Seat> seats, List<Animal> animals) {
        this(markers, seats, animals, List.of());
    }

    /** A layout without animals nor beds. */
    public ResidentLayout(List<Marker> markers, List<Seat> seats) {
        this(markers, seats, List.of(), List.of());
    }

    /** A bed: the cell of its origin block (never a filler cell) and its rotation (0 to 3). */
    public record Bed(Vector3i cell, int rotation) {
    }

    /** A role marker: the NPC role, its cell and the rotation of the block (0 to 3), which gives the way the NPC faces. */
    public record Marker(String role, Vector3i cell, int rotation) {
    }

    /** A farm animal: its game role, its position (relative to the anchor of the prefab) and its yaw in radians. */
    public record Animal(String role, double x, double y, double z, float yawRadians) {
    }

    /** One seat place: the cell of the seat block, its rotation, and whether it is a stool of the bar. */
    public record Seat(Vector3i cell, int rotation, boolean bar) {
        public Seat(Vector3i cell, int rotation) {
            this(cell, rotation, false);
        }
    }

    /**
     * Reads a prefab document. seatBlocks maps the id of a seat block to its number of places. The rotation is the "rotation" field of
     * the block (see yaw), 0 when absent. Filler cells are skipped. A cell later set to Empty or to another block takes the last block.
     * The animals are the entities of the prefab whose NPC role is in LIVESTOCK_ROLES and that have a position, in the order of the
     * prefab, the position taken from the anchor.
     */
    static ResidentLayout parse(BsonDocument prefab, Map<String, Integer> seatBlocks) {
        int ax = number(prefab, "anchorX");
        int ay = number(prefab, "anchorY");
        int az = number(prefab, "anchorZ");
        Map<Vector3i, Object[]> cells = new LinkedHashMap<>();
        for (BsonValue v : prefab.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            String name = b.getString("name").getValue();
            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
            if (b.containsKey("filler") && b.getNumber("filler").intValue() != 0) {
                // A filler cell repeats the block of a multi-cell piece: only the root cell counts.
                continue;
            }
            boolean wanted = PrefabAnchors.RESIDENT_BLOCKS.containsKey(name) || seatBlocks.containsKey(name) || BED_BLOCKS.contains(name);
            if (!wanted) {
                cells.remove(at);
                continue;
            }
            cells.put(at, new Object[] {name, b.containsKey("rotation") ? yaw(b.getNumber("rotation").intValue()) : 0});
        }
        List<Marker> markers = new ArrayList<>();
        List<Seat> seats = new ArrayList<>();
        List<Bed> beds = new ArrayList<>();
        for (Map.Entry<Vector3i, Object[]> e : cells.entrySet()) {
            String name = (String) e.getValue()[0];
            int rotation = (Integer) e.getValue()[1];
            if (BED_BLOCKS.contains(name)) {
                beds.add(new Bed(e.getKey(), rotation));
                continue;
            }
            String role = PrefabAnchors.RESIDENT_BLOCKS.get(name);
            if (role != null) {
                markers.add(new Marker(role, e.getKey(), rotation));
                continue;
            }
            for (int i = 0; i < seatBlocks.get(name); i++) {
                seats.add(new Seat(e.getKey(), rotation, BAR_STOOLS.contains(name)));
            }
        }
        return new ResidentLayout(markers, seats, animals(prefab, ax, ay, az), beds);
    }

    /** The livestock entities of a prefab, with the anchor taken off their position. An entity that cannot be read is skipped. */
    private static List<Animal> animals(BsonDocument prefab, int ax, int ay, int az) {
        List<Animal> out = new ArrayList<>();
        for (BsonDocument c : npcEntities(prefab)) {
            String role = c.getDocument("NPC").getString("RoleName").getValue();
            BsonDocument at = c.containsKey("Transform") && c.get("Transform").isDocument() ? c.getDocument("Transform") : null;
            if (!LIVESTOCK_ROLES.contains(role) || at == null || !at.containsKey("Position") || !at.get("Position").isDocument()) {
                continue;
            }
            BsonDocument pos = at.getDocument("Position");
            if (!isNumber(pos, "X") || !isNumber(pos, "Y") || !isNumber(pos, "Z")) {
                continue;
            }
            float yaw = 0f;
            if (at.containsKey("Rotation") && at.get("Rotation").isDocument() && isNumber(at.getDocument("Rotation"), "Yaw")) {
                yaw = (float) at.getDocument("Rotation").getNumber("Yaw").doubleValue();
            }
            out.add(new Animal(role, pos.getNumber("X").doubleValue() - ax, pos.getNumber("Y").doubleValue() - ay,
                    pos.getNumber("Z").doubleValue() - az, yaw));
        }
        return out;
    }

    /** The NPC roles of the entities of a prefab that are not farm animals, in the order of the prefab (duplicates kept). */
    static List<String> otherNpcRoles(BsonDocument prefab) {
        List<String> out = new ArrayList<>();
        for (BsonDocument c : npcEntities(prefab)) {
            String role = c.getDocument("NPC").getString("RoleName").getValue();
            if (!LIVESTOCK_ROLES.contains(role)) {
                out.add(role);
            }
        }
        return out;
    }

    /** The Components of every entity of a prefab that has an NPC with a role name; the entities array may be absent. */
    private static List<BsonDocument> npcEntities(BsonDocument prefab) {
        List<BsonDocument> out = new ArrayList<>();
        if (!prefab.containsKey("entities") || !prefab.get("entities").isArray()) {
            return out;
        }
        BsonArray entities = prefab.getArray("entities");
        for (BsonValue v : entities) {
            if (!v.isDocument() || !v.asDocument().containsKey("Components") || !v.asDocument().get("Components").isDocument()) {
                continue;
            }
            BsonDocument c = v.asDocument().getDocument("Components");
            if (c.containsKey("NPC") && c.get("NPC").isDocument() && c.getDocument("NPC").containsKey("RoleName")
                    && c.getDocument("NPC").get("RoleName").isString()) {
                out.add(c);
            }
        }
        return out;
    }

    private static boolean isNumber(BsonDocument doc, String key) {
        return doc.containsKey(key) && doc.get(key).isNumber();
    }

    /**
     * The quarter turn about the vertical axis of a block rotation index. The game's RotationTuple index is roll * 16 + pitch * 4 + yaw
     * (each 0 to 3, a quarter turn each), so the yaw is the low two bits: 33 is yaw 1 with a roll of two quarter turns.
     */
    static int yaw(int rotationIndex) {
        return rotationIndex & 3;
    }

    private static int number(BsonDocument doc, String key) {
        return doc.containsKey(key) ? doc.getNumber(key).intValue() : 0;
    }

    private long count(String role) {
        return markers.stream().filter(m -> m.role().equals(role)).count();
    }

    /** Null when the layout suits a building of the type, else the reason it does not. */
    String validFor(String type) {
        switch (type == null ? "" : type) {
            case "tavern", "inn" -> {
                if (count(BARKEEPER) < 1) {
                    return "type " + type + " needs at least one barkeeper marker, found " + count(BARKEEPER);
                }
                if (count(GUEST) > 0 && !type.equals("inn")) {
                    return "type " + type + " takes no guest marker";
                }
                if (count(PILOT) != 1) {
                    return "type " + type + " needs exactly one pilot marker, found " + count(PILOT);
                }
                if (count(WAITER) < MIN_WAITERS) {
                    return "type " + type + " needs at least " + MIN_WAITERS + " waiter markers, found " + count(WAITER);
                }
                if (count(SHOPKEEPER) + count(BAKER) + count(TRAPPER) + count(FARMER) + count(WITCH) > 0) {
                    return "type " + type + " takes no shopkeeper, baker, trapper, farmer or witch marker";
                }
                if (seats.size() < MIN_SEATS) {
                    return "type " + type + " needs at least " + MIN_SEATS + " seats, found " + seats.size();
                }
                return null;
            }
            case "bakery" -> {
                if (count(SHOPKEEPER) != 1) {
                    return "type bakery needs exactly one shopkeeper marker, found " + count(SHOPKEEPER);
                }
                if (count(BAKER) != 1) {
                    return "type bakery needs exactly one baker marker, found " + count(BAKER);
                }
                if (markers.size() != 2) {
                    return "type bakery takes only a shopkeeper and a baker marker";
                }
                return null;
            }
            case "cabin" -> {
                if (count(TRAPPER) < MIN_TRAPPER_POINTS) {
                    return "type cabin needs at least " + MIN_TRAPPER_POINTS + " trapper markers, found " + count(TRAPPER);
                }
                if (markers.size() != count(TRAPPER)) {
                    return "type cabin takes only trapper markers";
                }
                return null;
            }
            case "farm" -> {
                if (count(FARMER) < MIN_FARMER_POINTS) {
                    return "type farm needs at least " + MIN_FARMER_POINTS + " farmer markers, found " + count(FARMER);
                }
                if (markers.size() != count(FARMER)) {
                    return "type farm takes only farmer markers";
                }
                return null;
            }
            case "witch" -> {
                if (count(WITCH) < MIN_WITCH_POINTS) {
                    return "type witch needs at least " + MIN_WITCH_POINTS + " witch markers, found " + count(WITCH);
                }
                if (markers.size() != count(WITCH)) {
                    return "type witch takes only witch markers";
                }
                return null;
            }
            default -> {
                return markers.isEmpty() ? null : "type " + type + " takes no role marker, found " + markers.size();
            }
        }
    }
}
