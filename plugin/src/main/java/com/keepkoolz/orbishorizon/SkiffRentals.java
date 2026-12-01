package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Rented skiffs: table Ownership.id to renter, world and the last moment somebody was aboard. A rented skiff vanishes
 * IDLE_MS after nobody is aboard. Stored in skiff-rentals.json (id, renter, world), written off the world thread, one
 * write at a time, at each change and at stop.
 */
final class SkiffRentals {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int VERSION = 1;
    /** Time without anybody aboard before the skiff vanishes. */
    static final long IDLE_MS = 30_000L;
    /** Minimum time between two checks of a world. */
    static final long CHECK_MS = 1_000L;

    /** A rental: who rents it, in which world, and when somebody was last aboard (not stored in the file). */
    record Rental(UUID renter, String world, long lastAboardMs) {
    }

    /** Where the rented skiff is. */
    enum State { ABOARD, EMPTY_PLACED, EMPTY_FLYING, UNLOADED, GONE }

    /** What to do with the rental. */
    enum Action { KEEP, REMOVE, LOAD, FORGET }

    private static final Map<UUID, Rental> RENTALS = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST_CHECK = new ConcurrentHashMap<>();
    /** Rentals whose box is being loaded (one request at a time per rental). */
    private static final Set<UUID> LOADING = ConcurrentHashMap.newKeySet();
    private static volatile Path file;
    private static ExecutorService writer;

    private SkiffRentals() {
    }

    /** Decision of one check: aboard keeps, flying waits, gone, placed or unloaded act after IDLE_MS (a flight being restored after a restart is briefly gone). */
    static Action step(State state, long lastAboardMs, long now) {
        boolean idle = now - lastAboardMs >= IDLE_MS;
        return switch (state) {
            case ABOARD, EMPTY_FLYING -> Action.KEEP;
            case EMPTY_PLACED -> idle ? Action.REMOVE : Action.KEEP;
            case UNLOADED -> idle ? Action.LOAD : Action.KEEP;
            case GONE -> idle ? Action.FORGET : Action.KEEP;
        };
    }

    /**
     * State of a rental from what the tick found: a flight (with somebody aboard or not), else a placed skiff in the registry
     * (box loaded or not, somebody in it or not), else nothing. Pure. A flight whose pilot is not cleared counts as occupied, so
     * a skiff in flight keeps its rental and the 30 s count starts once it is placed and empty.
     */
    static State stateOf(boolean flightFound, boolean flightOccupied, boolean entryFound, boolean loaded, boolean boxOccupied) {
        if (flightFound) {
            return flightOccupied ? State.ABOARD : State.EMPTY_FLYING;
        }
        if (!entryFound) {
            return State.GONE;
        }
        if (!loaded) {
            return State.UNLOADED;
        }
        return boxOccupied ? State.ABOARD : State.EMPTY_PLACED;
    }

    /**
     * Checks the rentals of this world at most once per CHECK_MS: an empty skiff vanishes IDLE_MS after the last player aboard,
     * its contents dropped in place. Returns at once when the world has no rental. World thread, never throws.
     */
    static void tick(Store<EntityStore> store, World world) {
        try {
            if (RENTALS.isEmpty()) {
                return;
            }
            String name = world.getName();
            long now = System.currentTimeMillis();
            Long last = LAST_CHECK.get(name);
            if (last != null && now - last < CHECK_MS) {
                return;
            }
            LAST_CHECK.put(name, now);
            Map<UUID, Rental> mine = inWorld(name);
            if (mine.isEmpty()) {
                return;
            }
            for (Map.Entry<UUID, Rental> e : mine.entrySet()) {
                try {
                    check(store, world, e.getKey(), e.getValue(), now);
                } catch (RuntimeException ex) {
                    LOGGER.at(Level.WARNING).withCause(ex).log("Skiff rental check failed");
                    Telemetry.error("boat.skiff.rent", ex, Deployables.STEAMBOAT_SKIFF_KIND, "tick");
                }
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Skiff rentals tick failed");
            Telemetry.error("boat.skiff.rent", e, Deployables.STEAMBOAT_SKIFF_KIND, "tick");
        }
    }

    private static void check(Store<EntityStore> store, World world, UUID id, Rental rental, long now) {
        AirshipFlight flight = null;
        for (AirshipFlight f : AirshipManager.get().flights()) {
            if (f.world == world && f.ownership != null && id.equals(f.ownership.id())) {
                flight = f;
                break;
            }
        }
        BalloonRegistry.Entry entry = null;
        int[] box = null;
        StructureShape shape = null;
        boolean loaded = false;
        boolean boxOccupied = false;
        if (flight == null) {
            for (BalloonRegistry.Entry e : BalloonRegistry.entriesOfKind(world, Deployables.STEAMBOAT_SKIFF_KIND)) {
                if (e.ownership() != null && id.equals(e.ownership().id())) {
                    entry = e;
                    break;
                }
            }
            if (entry != null) {
                shape = Deployables.STEAMBOAT_SKIFF.shapeOrNull();
                if (shape == null) {
                    if (LOGGER.at(Level.FINE).isEnabled()) {
                        LOGGER.at(Level.FINE).log("Skiff rental: shape unavailable, check skipped");
                    }
                    return;
                }
                box = SkiffPacker.worldBox(shape, new Vector3i(entry.x(), entry.y(), entry.z()), entry);
                loaded = SectionBlocks.sectionsLoaded(world.getChunkStore(), box[0], box[1], box[2], box[3], box[4], box[5]);
                if (loaded) {
                    boxOccupied = playerIn(store, world, box);
                }
            }
        }
        boolean flightOccupied = flight != null && (flight.pilotUuid != null || !flight.riders.isEmpty());
        State state = stateOf(flight != null, flightOccupied, entry != null, loaded, boxOccupied);
        if (state == State.ABOARD) {
            RENTALS.put(id, new Rental(rental.renter(), rental.world(), now));
            return;
        }
        switch (step(state, rental.lastAboardMs(), now)) {
            case FORGET -> forget(id);
            case LOAD -> load(world, id, box);
            case REMOVE -> vanish(store, world, id, rental, entry, shape);
            case KEEP -> {
            }
        }
    }

    private static boolean playerIn(Store<EntityStore> store, World world, int[] box) {
        for (PlayerRef pr : world.getPlayerRefs()) {
            Ref<EntityStore> ref = pr.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t != null) {
                Vector3d p = t.getPosition();
                if (SkiffPacker.inWidenedBox(box, p.x, p.y, p.z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Asks for the sections of the box, one request at a time per rental. The next check finds them loaded. */
    private static void load(World world, UUID id, int[] box) {
        if (box == null || !LOADING.add(id)) {
            return;
        }
        try {
            SectionBlocks.loadSections(world.getChunkStore(), box[0], box[1], box[2], box[3], box[4], box[5])
                    .whenComplete((v, t) -> LOADING.remove(id));
        } catch (RuntimeException e) {
            LOADING.remove(id);
            throw e;
        }
    }

    private static void vanish(Store<EntityStore> store, World world, UUID id, Rental rental, BalloonRegistry.Entry entry,
                               StructureShape shape) {
        Vector3i origin = new Vector3i(entry.x(), entry.y(), entry.z());
        StructureRemoval.Result removal = StructureRemoval.remove(store, world, Deployables.STEAMBOAT_SKIFF, shape, origin, entry.rotation());
        if (removal.error() != null) {
            return; // tried again at the next check
        }
        Integer line = AirshipManager.spec(Deployables.STEAMBOAT_SKIFF).waterlineY;
        if (line != null) {
            SteamboatWater.flood(world, shape, origin, entry.rotation(), line);
        }
        forget(id);
        PlayerRef renter = Universe.get().getPlayer(rental.renter());
        if (renter != null) {
            renter.sendMessage(Texts.t("skiff.rental.gone"));
        }
        Telemetry.count("boat.skiff.expired");
    }

    static void add(UUID structureId, UUID renter, String world) {
        if (structureId == null || renter == null || world == null) {
            return;
        }
        RENTALS.put(structureId, new Rental(renter, world, System.currentTimeMillis()));
        save();
    }

    static boolean renting(UUID renter) {
        if (renter == null) {
            return false;
        }
        for (Rental r : RENTALS.values()) {
            if (renter.equals(r.renter())) {
                return true;
            }
        }
        return false;
    }

    static boolean contains(UUID structureId) {
        return structureId != null && RENTALS.containsKey(structureId);
    }

    static void forget(UUID structureId) {
        if (structureId != null && RENTALS.remove(structureId) != null) {
            save();
        }
    }

    /** Copy of the rentals of a world. */
    static Map<UUID, Rental> inWorld(String world) {
        Map<UUID, Rental> out = new HashMap<>();
        for (Map.Entry<UUID, Rental> e : RENTALS.entrySet()) {
            if (e.getValue().world().equals(world)) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    static BsonDocument toBson(Map<UUID, Rental> rentals) {
        BsonArray list = new BsonArray();
        for (Map.Entry<UUID, Rental> e : rentals.entrySet()) {
            BsonDocument d = new BsonDocument();
            d.put("id", new BsonString(e.getKey().toString()));
            d.put("renter", new BsonString(e.getValue().renter().toString()));
            d.put("world", new BsonString(e.getValue().world()));
            list.add(d);
        }
        BsonDocument doc = new BsonDocument();
        doc.put("version", new BsonInt32(VERSION));
        doc.put("rentals", list);
        return doc;
    }

    /** Rentals of a document, each starting its grace at now. Unreadable entries are skipped. */
    static Map<UUID, Rental> fromBson(BsonDocument doc, long now) {
        Map<UUID, Rental> out = new HashMap<>();
        if (doc == null || !doc.isArray("rentals")) {
            return out;
        }
        for (BsonValue v : doc.getArray("rentals")) {
            try {
                BsonDocument d = v.asDocument();
                UUID id = UUID.fromString(d.getString("id").getValue());
                UUID renter = UUID.fromString(d.getString("renter").getValue());
                String world = d.getString("world").getValue();
                out.put(id, new Rental(renter, world, now));
            } catch (RuntimeException e) {
                LOGGER.at(Level.WARNING).log("Unreadable rental in skiff-rentals.json, ignored");
            }
        }
        return out;
    }

    static void start(Path dataDir) {
        file = dataDir.resolve("skiff-rentals.json");
        RENTALS.clear();
        synchronized (SkiffRentals.class) {
            if (writer == null) {
                writer = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "OrbisHorizon-SkiffRentals");
                    t.setDaemon(true);
                    return t;
                });
            }
        }
        Path f = file;
        if (!Files.isRegularFile(f)) {
            return;
        }
        try {
            RENTALS.putAll(fromBson(BsonDocument.parse(Files.readString(f, StandardCharsets.UTF_8)), System.currentTimeMillis()));
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("skiff-rentals.json unreadable, no rental kept: %s", f);
            Telemetry.error("boat.skiff.rentals", e, null, "load");
            RENTALS.clear();
        }
    }

    /** Final write, then the writer stops. */
    static void stop() {
        ExecutorService w;
        synchronized (SkiffRentals.class) {
            w = writer;
            writer = null;
        }
        if (w != null) {
            w.shutdown();
            try {
                w.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        write(toBson(new HashMap<>(RENTALS)));
    }

    private static void save() {
        ExecutorService w;
        synchronized (SkiffRentals.class) {
            w = writer;
        }
        if (w == null) {
            return;
        }
        try {
            BsonDocument doc = toBson(new HashMap<>(RENTALS));
            w.execute(() -> write(doc));
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Skiff rentals not written");
            Telemetry.error("boat.skiff.rentals", e, null, "save");
        }
    }

    /** Temporary file then atomic rename. */
    private static synchronized void write(BsonDocument doc) {
        Path f = file;
        if (f == null) {
            return;
        }
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, doc.toJson(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Skiff rentals not written");
            Telemetry.error("boat.skiff.rentals", e, null, "write");
        }
    }
}
