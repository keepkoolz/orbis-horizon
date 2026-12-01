package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.Message;
import com.keepkoolz.orbishorizon.api.RumourPlace;

import java.util.ArrayList;
import java.util.List;

/** Keys of the texts of the rumours, and the texts built from a place. */
final class RumourTexts {
    /** The kinds of places a rumour can tell about, then "place" for any other kind a source may return. */
    static final List<String> KINDS = List.of("village", "hamlet", "cabin", "witch", "skeleton_outpost", "mage_tower", "trork_castle",
            "outlander_camp", "outlander_temple", "temple", "place");
    /** Versions of the vague answer of each kind of place. */
    static final int VAGUE_VARIANTS = 3;
    /** Versions of the sentence of the barkeeper who points at the client. */
    static final int POINTS_TO_VARIANTS = 3;

    private RumourTexts() {
    }

    /** The kind used by the texts: the kind itself when it is a known one, else "place". */
    static String kind(String kind) {
        return kind != null && KINDS.contains(kind) ? kind : "place";
    }

    /** Translated name of a kind of place ("Temple"), the key relative to the chat prefix being {@code rumour.kind.<kind>}. */
    static Message kindName(String kind) {
        return Texts.t("rumour.kind." + kind(kind));
    }

    /** Translated phrase of a direction of the compass ("to the north-east"). */
    static Message direction(RumourDraw.Direction direction) {
        return Texts.t("rumour.dir." + direction.key());
    }

    /** Translated phrase of a distance in words ("not far"). */
    static Message distance(RumourDraw.Distance distance) {
        return Texts.t("rumour.distance." + distance.key());
    }

    /** The vague version of a place told by a client, seen from the tavern: one of the versions of its kind, drawn by {@code variant} (0 to 2). */
    static Message vague(RumourPlace place, String teller, int tavernX, int tavernZ, int variant) {
        RumourDraw.Direction dir = RumourDraw.direction(tavernX, tavernZ, place.x(), place.z());
        RumourDraw.Distance distance = RumourDraw.distanceWord(RumourDraw.distance(tavernX, tavernZ, place.x(), place.z()));
        return Texts.t("rumour.vague." + kind(place.kind()) + "." + (1 + Math.floorMod(variant, VAGUE_VARIANTS)))
                .param("name", teller).param("dir", direction(dir)).param("distance", distance(distance));
    }

    /** Every key of a rumour text built from a kind, a direction or a distance, relative to the chat prefix. */
    static List<String> generatedKeys() {
        List<String> keys = new ArrayList<>();
        for (String kind : KINDS) {
            keys.add("rumour.kind." + kind);
            for (int i = 1; i <= VAGUE_VARIANTS; i++) {
                keys.add("rumour.vague." + kind + "." + i);
            }
        }
        for (RumourDraw.Direction d : RumourDraw.Direction.values()) {
            keys.add("rumour.dir." + d.key());
        }
        for (RumourDraw.Distance d : RumourDraw.Distance.values()) {
            keys.add("rumour.distance." + d.key());
        }
        for (int i = 1; i <= POINTS_TO_VARIANTS; i++) {
            keys.add("rumour.barkeeper.pointsTo" + i + ".female");
            keys.add("rumour.barkeeper.pointsTo" + i + ".male");
        }
        keys.add("village.resident.gossip.name.female");
        keys.add("village.resident.gossip.name.male");
        return keys;
    }
}
