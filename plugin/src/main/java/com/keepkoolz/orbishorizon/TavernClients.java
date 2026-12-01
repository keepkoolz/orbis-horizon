package com.keepkoolz.orbishorizon;

import com.keepkoolz.orbishorizon.api.ResidentSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The client of the day of a tavern or an inn: the one seat, among the seats taken that day, whose client knows a rumour. Pure
 * functions of the declared residents and the day, so every call of the same day gives the same seat.
 */
final class TavernClients {
    private TavernClients() {
    }

    /** Identifier of the building of a place: the place id without its last segment ("village:3:patron_bar" gives "village:3"). */
    static String tavernId(String placeId) {
        int cut = placeId.lastIndexOf(':');
        return cut < 0 ? placeId : placeId.substring(0, cut);
    }

    /** True for the seats of the clients of a tavern or an inn (the bar stools and the other seats), never the guests or the pilot. */
    static boolean isClientSpec(ResidentSpec spec) {
        return spec.kind() == ResidentSpec.Kind.PATRONS && VillageResidents.PATRON_ROLE.equals(spec.role());
    }

    /** True when a seat key ("village:3:patron_bar:2") is a stool at the bar, false at a table. */
    static boolean seatAtBar(String key) {
        return TavernClients.tavernId(key).endsWith("_bar");
    }

    /**
     * The registry key of the seat of the client of the day of a building, or null when no seat is taken that day or none of the
     * taken seats has a registered resident. Only a seat whose resident exists can be the client, so the barkeeper never sends the
     * player to an empty seat. Pure: {@code registered} tells which keys have a resident.
     */
    static String dailyClientKey(List<ResidentSpec> specs, String tavernId, long day, Predicate<String> registered) {
        List<String> keys = new ArrayList<>();
        long seed = 0;
        for (ResidentSpec spec : specs) {
            if (!isClientSpec(spec) || !tavernId.equals(tavernId(spec.placeId()))) {
                continue;
            }
            seed = spec.seed();
            for (ResidentPlan.Wanted w : ResidentPlan.wanted(spec, day, null)) {
                if (registered.test(w.key())) {
                    keys.add(w.key());
                }
            }
        }
        return RumourDraw.dailyClient(seed, day, keys);
    }

    /** The point of the seat of a key on a day, or null when no spec of the list wants that seat that day. */
    static ResidentSpec.Point seatPoint(List<ResidentSpec> specs, String key, long day) {
        ResidentSpec spec = specOfKey(specs, key);
        if (spec == null) {
            return null;
        }
        for (ResidentPlan.Wanted w : ResidentPlan.wanted(spec, day, null)) {
            if (w.key().equals(key)) {
                return w.point();
            }
        }
        return null;
    }

    /** Where a seat is compared with the barkeeper of its building. */
    enum Floor {
        SAME, UPSTAIRS, DOWNSTAIRS
    }

    /** Height gap (blocks) from which a seat counts as another floor than the barkeeper. */
    static final int FLOOR_GAP = 3;

    /** The floor of a seat against the barkeeper: another floor when the heights differ by {@link #FLOOR_GAP} or more. Pure. */
    static Floor floorOf(int seatY, int barkeeperY) {
        int gap = seatY - barkeeperY;
        return gap >= FLOOR_GAP ? Floor.UPSTAIRS : gap <= -FLOOR_GAP ? Floor.DOWNSTAIRS : Floor.SAME;
    }

    /** Text key (without the chat prefix) of the place the barkeeper names for a seat: the floor alone when it is not the barkeeper's (whatever the seat), else the bar or a table. Pure. */
    static String spotKey(boolean atBar, Floor floor) {
        return switch (floor) {
            case UPSTAIRS -> "rumour.spot.upstairs";
            case DOWNSTAIRS -> "rumour.spot.downstairs";
            default -> atBar ? "rumour.spot.bar" : "rumour.spot.table";
        };
    }

    /** The spec that owns a seat key ("place:index"), or null. */
    static ResidentSpec specOfKey(List<ResidentSpec> specs, String key) {
        for (ResidentSpec spec : specs) {
            if (isClientSpec(spec) && key.startsWith(spec.placeId() + ":")) {
                return spec;
            }
        }
        return null;
    }
}
