package com.keepkoolz.orbishorizon.worldgen;

import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The "for sale" sign of a house prefab: its cell in the paste frame and the block rotation (0 to 3) as written in the prefab. */
record SaleSign(Vector3i cell, int rotation) {
    /** Block id of the sign a house hangs next to its door. */
    static final String BLOCK = "Orbis_Village_Sign_For_Sale";
    /** Block id of the sign of a house lived in by a villager. */
    static final String VILLAGER_BLOCK = "Orbis_Village_Sign_Owner_Villager";

    /**
     * The sign blocks of a prefab JSON, the prefab anchor removed as PrefabAnchors.parse does. A block later replaced by Empty does not count.
     * Throws on an unreadable prefab.
     */
    static List<SaleSign> find(String prefabJson) {
        BsonDocument doc = BsonDocument.parse(prefabJson);
        int ax = doc.containsKey("anchorX") ? doc.getNumber("anchorX").intValue() : 0;
        int ay = doc.containsKey("anchorY") ? doc.getNumber("anchorY").intValue() : 0;
        int az = doc.containsKey("anchorZ") ? doc.getNumber("anchorZ").intValue() : 0;
        Map<Vector3i, Integer> signs = new LinkedHashMap<>();
        for (BsonValue v : doc.getArray("blocks")) {
            BsonDocument b = v.asDocument();
            Vector3i at = new Vector3i(b.getNumber("x").intValue() - ax, b.getNumber("y").intValue() - ay, b.getNumber("z").intValue() - az);
            if (b.getString("name").getValue().equals(BLOCK)) {
                signs.put(at, b.containsKey("rotation") ? Math.floorMod(b.getNumber("rotation").intValue(), 4) : 0);
            } else {
                signs.remove(at);
            }
        }
        List<SaleSign> out = new ArrayList<>();
        for (Map.Entry<Vector3i, Integer> e : signs.entrySet()) {
            out.add(new SaleSign(e.getKey(), e.getValue()));
        }
        return out;
    }
}
