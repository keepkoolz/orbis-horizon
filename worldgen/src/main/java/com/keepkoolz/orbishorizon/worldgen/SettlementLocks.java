package com.keepkoolz.orbishorizon.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;

import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * What the extension hands Orbis Horizon to lock the buildings of a settlement (Buildings.lockSettlements). The village station is left
 * out: Orbis Horizon locks it as a station of the registry, with its own rules. Pure.
 */
final class SettlementLocks {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String STATION = "station";

    private SettlementLocks() {
    }

    /**
     * The identity of a settlement in its world: its kind and its cell, then its portal for a village of a temple portal and its centre
     * when forced, which never change once it is built. A portal village and a forced settlement share their cell with the settlement of
     * the land cell: the suffix tells them apart.
     */
    static String id(GeneratedVillages.Entry e) {
        String id = e.kind.name().toLowerCase(Locale.ROOT) + ":" + e.cellX + ":" + e.cellZ;
        if (e.portal != null) {
            id += ":portal:" + e.portal[0] + ":" + e.portal[1];
        }
        return e.forced ? id + ":" + e.sites.get(0)[0] + ":" + e.sites.get(0)[1] : id;
    }

    /** True for a settlement whose buildings stand in the world: built, or removed by an operator after some buildings were pasted. */
    static boolean lockable(GeneratedVillages.Entry e) {
        return !e.buildings.isEmpty() && (e.state == GeneratedVillages.State.BUILT || e.state == GeneratedVillages.State.REMOVED);
    }

    /**
     * The settlement as Orbis Horizon locks it: its name (null for a cabin) and its pasted buildings without the station. A house that
     * has a price carries it and the cell of its sign, and says whether a villager lives there (not for sale).
     */
    static GeneratedSettlement of(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        Map<Integer, SaleSigns.Wanted> sales = new HashMap<>();
        for (SaleSigns.Wanted w : SaleSigns.wanted(e, assets)) {
            sales.put(w.index(), w);
        }
        List<GeneratedSettlement.Building> out = new ArrayList<>();
        int i = -1;
        for (GeneratedVillages.Built b : e.buildings) {
            i++;
            if (STATION.equals(b.type())) {
                continue;
            }
            SaleSigns.Wanted w = sales.get(i);
            GeneratedSettlement.Sale sale = w == null ? null : sale(w);
            LodgingLayout lodging = assets.lodging(b.prefab());
            boolean locked = w != null || !lodging.rooms().isEmpty();
            out.add(building(b, sale, locked ? lodging.doors() : List.of(), lodging.rooms(), locked ? lodging.insides() : List.of()));
        }
        String name = e.kind == GeneratedVillages.Kind.CABIN ? null : e.name;
        try {
            return new GeneratedSettlement(id(e), name, out, place(e));
        } catch (LinkageError ex) {
            return new GeneratedSettlement(id(e), name, out);
        }
    }

    /** The world cell of a prefab cell of a pasted building: turned with the building, then moved to its origin. */
    static GeneratedSettlement.Cell cell(Vector3i paste, GeneratedVillages.Built b) {
        Vector3i at = b.rotation().rotateYaw(paste, new Vector3i()).add(b.x(), b.y(), b.z());
        return new GeneratedSettlement.Cell(at.x, at.y, at.z);
    }

    /**
     * One building. The doors of a priced house go with it, with the inside cell of each, and the rooms of an inn with the cells of their
     * doors. An Orbis Horizon without the inside cells lacks the nine-argument constructor: the building then gets the eight-argument one,
     * and one without the door records gets the six-argument one, without doors.
     */
    private static GeneratedSettlement.Building building(GeneratedVillages.Built b, GeneratedSettlement.Sale sale, List<Vector3i> doors,
                                                         List<InnRoom> innRooms, List<Vector3i> insides) {
        if (!doors.isEmpty()) {
            List<GeneratedSettlement.Cell> cells;
            List<GeneratedSettlement.Room> rooms;
            try {
                cells = new ArrayList<>();
                for (Vector3i d : doors) {
                    cells.add(cell(d, b));
                }
                rooms = new ArrayList<>();
                for (InnRoom r : innRooms) {
                    rooms.add(room(r, b));
                }
            } catch (RuntimeException ex) {
                return fallback(b, sale, ex);
            }
            if (!insides.isEmpty()) {
                try {
                    List<GeneratedSettlement.Cell> in = new ArrayList<>();
                    for (Vector3i i : insides) {
                        in.add(i == null ? null : cell(i, b));
                    }
                    return new GeneratedSettlement.Building(b.prefab(), b.x(), b.y(), b.z(), b.rotation(), sale, cells, rooms, in);
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("Inside cells of %s not handed over, the doors go without them", b.prefab());
                    WorldgenApi.telemetry().error("worldgen", ex, null, "village.doors");
                } catch (LinkageError ex) {
                    // an Orbis Horizon without the inside cells: the doors go without them
                }
            }
            try {
                return new GeneratedSettlement.Building(b.prefab(), b.x(), b.y(), b.z(), b.rotation(), sale, cells, rooms);
            } catch (RuntimeException | LinkageError ex) {
                return fallback(b, sale, ex);
            }
        }
        return new GeneratedSettlement.Building(b.prefab(), b.x(), b.y(), b.z(), b.rotation(), sale);
    }

    /** The building without doors, after the doors could not be handed over. A missing constructor stays quiet, any other error is reported. */
    private static GeneratedSettlement.Building fallback(GeneratedVillages.Built b, GeneratedSettlement.Sale sale, Throwable ex) {
        if (ex instanceof RuntimeException) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Doors of %s not handed over, the building is locked without them", b.prefab());
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.doors");
        }
        return new GeneratedSettlement.Building(b.prefab(), b.x(), b.y(), b.z(), b.rotation(), sale);
    }

    /** A room of an inn in the world: its box turned and moved like the building, its door and sign cells and the sign rotation. */
    private static GeneratedSettlement.Room room(InnRoom r, GeneratedVillages.Built b) {
        GeneratedSettlement.Cell a = cell(r.min(), b);
        GeneratedSettlement.Cell c = cell(r.max(), b);
        List<GeneratedSettlement.Cell> door = new ArrayList<>();
        for (Vector3i d : r.door()) {
            door.add(cell(d, b));
        }
        return new GeneratedSettlement.Room(
                new GeneratedSettlement.Cell(Math.min(a.x(), c.x()), Math.min(a.y(), c.y()), Math.min(a.z(), c.z())),
                new GeneratedSettlement.Cell(Math.max(a.x(), c.x()), Math.max(a.y(), c.y()), Math.max(a.z(), c.z())),
                door, cell(r.sign(), b), PrefabRotation.fromRotation(b.rotation()).getRotation(r.signRotation()));
    }

    /**
     * Where a village or hamlet stands, built or whose station was removed by an operator (its buildings stay): its kind, the centre of
     * its active site at the height of its first building, the reach of its area and, for a built village that builds its own station, the
     * origin of that station building (always null once the station is removed). Null for a cabin and for any other state. Pure.
     */
    static GeneratedSettlement.Place place(GeneratedVillages.Entry e) {
        if (e.state != GeneratedVillages.State.BUILT && e.state != GeneratedVillages.State.REMOVED || e.buildings.isEmpty() || e.sites.isEmpty()
                || e.kind != GeneratedVillages.Kind.VILLAGE && e.kind != GeneratedVillages.Kind.HAMLET) {
            return null;
        }
        int[] site = e.sites.get(Math.max(0, Math.min(e.active, e.sites.size() - 1)));
        boolean village = e.kind == GeneratedVillages.Kind.VILLAGE;
        GeneratedSettlement.Origin station = null;
        if (e.state == GeneratedVillages.State.BUILT && GeneratedVillages.ownStation(e)) {
            for (GeneratedVillages.Built b : e.buildings) {
                if (STATION.equals(b.type())) {
                    station = new GeneratedSettlement.Origin(b.x(), b.y(), b.z());
                    break;
                }
            }
        }
        return new GeneratedSettlement.Place(village ? "village" : "hamlet", site[0], e.buildings.get(0).y(), site[1],
                village ? RumourSpots.VILLAGE_REACH : RumourSpots.HAMLET_REACH, station);
    }

    /**
     * The sale record of a priced house. An Orbis Horizon without the resident flag lacks the five-field constructor: a house for sale then
     * gets the four-field one and a villager's house none (it stays locked, never offered).
     */
    private static GeneratedSettlement.Sale sale(SaleSigns.Wanted w) {
        try {
            return new GeneratedSettlement.Sale(w.price(), w.cell().x, w.cell().y, w.cell().z, !w.forSale());
        } catch (LinkageError ex) {
            return w.forSale() ? new GeneratedSettlement.Sale(w.price(), w.cell().x, w.cell().y, w.cell().z) : null;
        }
    }

    /**
     * The settlement as a one-item list, empty when it is not lockable or cannot be built (an Orbis Horizon older than the extension
     * lacks the sale records: the error stays here, the caller goes on). Never throws.
     */
    static List<GeneratedSettlement> single(GeneratedVillages.Entry e, VillageAssets.Loaded assets) {
        try {
            return lockable(e) ? List.of(of(e, assets)) : List.of();
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Settlement %s not prepared for locking", id(e));
            WorldgenApi.telemetry().error("worldgen", ex, null, "village.lock");
            return List.of();
        }
    }

    /** The lockable settlements among the entries; one that cannot be built is left out. Never throws. */
    static List<GeneratedSettlement> lockable(List<GeneratedVillages.Entry> entries) {
        List<GeneratedSettlement> out = new ArrayList<>();
        VillageAssets.Loaded assets = VillageAssets.current();
        for (GeneratedVillages.Entry e : entries) {
            out.addAll(single(e, assets));
        }
        return out;
    }
}
