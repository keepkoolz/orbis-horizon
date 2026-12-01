package com.keepkoolz.orbishorizon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The rumours of one player in one world: the ones being checked, the memories of the ones checked on the spot, and the day on which
 * each tavern told him one. Immutable: every change returns a new value, so a thread that holds one can read it without a lock.
 */
record PlayerRumours(List<Active> active, List<Verified> verified, Map<String, Long> heard, Set<String> discovered) {
    /** Rumours a player carries at most. */
    static final int MAX_ACTIVE = 3;

    /** Places of a source of the API a player has come across, kept at most (the oldest are dropped first). */
    static final int MAX_DISCOVERED = 2048;

    static final PlayerRumours EMPTY = new PlayerRumours(List.of(), List.of(), Map.of(), Set.of());

    /**
     * A rumour being checked. {@code precise} marks an exact point, otherwise the place lies in the zone around (cx, cz). {@code name}
     * and {@code sharedBy} may be null.
     */
    record Active(String id, String placeId, String kind, String name, int x, int y, int z, boolean precise, int cx, int cz,
                  String teller, long day, String sharedBy) {
    }

    /**
     * The memory of a rumour checked on the spot. {@code name} and {@code sharedBy} may be null. A {@code hidden} memory is erased from the
     * journal but still counts as a place the player knows, so no tavern tells about it again.
     */
    record Verified(String placeId, String kind, String name, int x, int y, int z, String teller, String sharedBy, long day, boolean hidden) {
        /** A memory shown in the journal. */
        Verified(String placeId, String kind, String name, int x, int y, int z, String teller, String sharedBy, long day) {
            this(placeId, kind, name, x, y, z, teller, sharedBy, day, false);
        }
    }

    /** Why a rumour is not taken. */
    enum Refusal { FULL, ALREADY_TODAY, ALREADY_ACTIVE, ALREADY_VERIFIED }

    PlayerRumours {
        active = List.copyOf(active);
        verified = List.copyOf(verified);
        heard = Map.copyOf(heard);
        // Insertion order is kept, so that the oldest ids are the ones dropped when the set is full.
        Set<String> kept = new LinkedHashSet<>(discovered);
        while (kept.size() > MAX_DISCOVERED) {
            kept.remove(kept.iterator().next());
        }
        discovered = java.util.Collections.unmodifiableSet(kept);
    }

    /** Without any place come across. */
    PlayerRumours(List<Active> active, List<Verified> verified, Map<String, Long> heard) {
        this(active, verified, heard, Set.of());
    }

    /** True when the player has come across that place of a source of the API. */
    boolean hasDiscovered(String placeId) {
        return discovered.contains(placeId);
    }

    /** With those places noted as come across. The same value when none is new. */
    PlayerRumours withDiscovered(Iterable<String> placeIds) {
        Set<String> next = new LinkedHashSet<>(discovered);
        boolean added = false;
        for (String id : placeIds) {
            added |= next.add(id);
        }
        return added ? new PlayerRumours(active, verified, heard, next) : this;
    }

    boolean isEmpty() {
        return active.isEmpty() && verified.isEmpty();
    }

    /** True when a rumour is being checked or a memory is shown in the journal (an erased memory does not count). */
    boolean hasVisible() {
        if (!active.isEmpty()) {
            return true;
        }
        for (Verified v : verified) {
            if (!v.hidden()) {
                return true;
            }
        }
        return false;
    }

    /** With the memory of that place erased from the journal, but still known. The same value when there is none or it is already erased. */
    PlayerRumours withMemoryHidden(String placeId) {
        Verified v = verifiedFor(placeId);
        if (v == null || v.hidden()) {
            return this;
        }
        List<Verified> next = new ArrayList<>(verified);
        next.replaceAll(m -> m == v ? new Verified(m.placeId(), m.kind(), m.name(), m.x(), m.y(), m.z(), m.teller(), m.sharedBy(), m.day(), true) : m);
        return new PlayerRumours(active, next, heard, discovered);
    }

    boolean knowsPlace(String placeId) {
        return activeFor(placeId) != null || verifiedFor(placeId) != null;
    }

    Active activeFor(String placeId) {
        for (Active a : active) {
            if (a.placeId().equals(placeId)) {
                return a;
            }
        }
        return null;
    }

    Active activeById(String id) {
        for (Active a : active) {
            if (a.id().equals(id)) {
                return a;
            }
        }
        return null;
    }

    Verified verifiedFor(String placeId) {
        for (Verified v : verified) {
            if (v.placeId().equals(placeId)) {
                return v;
            }
        }
        return null;
    }

    /** True when this tavern already told the player a rumour on that day. */
    boolean heardToday(String tavernId, long day) {
        Long d = heard.get(tavernId);
        return d != null && d == day;
    }

    /** Whether the player can take a rumour of that place: null when he can, else the first reason why not. Pure. */
    Refusal refusal(String placeId) {
        if (activeFor(placeId) != null) {
            return Refusal.ALREADY_ACTIVE;
        }
        if (verifiedFor(placeId) != null) {
            return Refusal.ALREADY_VERIFIED;
        }
        if (discovered.contains(placeId)) {
            return Refusal.ALREADY_VERIFIED; // a place already come across is as known as a checked one
        }
        if (active.size() >= MAX_ACTIVE) {
            return Refusal.FULL;
        }
        return null;
    }

    /**
     * Whether a tavern may give the player a rumour on that day: null when it may. The limit of three comes first, then the rumour
     * already told today by that tavern, then the reasons of the place.
     */
    Refusal refusalFromTavern(String tavernId, long day, String placeId) {
        if (active.size() >= MAX_ACTIVE) {
            return Refusal.FULL;
        }
        if (heardToday(tavernId, day)) {
            return Refusal.ALREADY_TODAY;
        }
        return refusal(placeId);
    }

    /** With the rumour added. Not checked: ask {@link #refusal} first. */
    PlayerRumours with(Active rumour) {
        List<Active> next = new ArrayList<>(active);
        next.add(rumour);
        return new PlayerRumours(next, verified, heard, discovered);
    }

    /** With the rumour added and the tavern noted for that day (the notes of the earlier days are dropped). */
    PlayerRumours withHeard(Active rumour, String tavernId, long day) {
        Map<String, Long> next = new HashMap<>();
        for (Map.Entry<String, Long> e : heard.entrySet()) {
            if (e.getValue() >= day) {
                next.put(e.getKey(), e.getValue());
            }
        }
        next.put(tavernId, day);
        List<Active> list = new ArrayList<>(active);
        list.add(rumour);
        return new PlayerRumours(list, verified, next, discovered);
    }

    /** Without the rumour of that id. The same value when there is none. */
    PlayerRumours without(String id) {
        if (activeById(id) == null) {
            return this;
        }
        List<Active> next = new ArrayList<>(active);
        next.removeIf(a -> a.id().equals(id));
        return new PlayerRumours(next, verified, heard, discovered);
    }

    /** With the rumour of the same id replaced by that one. The same value when there is none. */
    PlayerRumours withReplaced(Active rumour) {
        if (activeById(rumour.id()) == null) {
            return this;
        }
        List<Active> next = new ArrayList<>(active);
        next.replaceAll(a -> a.id().equals(rumour.id()) ? rumour : a);
        return new PlayerRumours(next, verified, heard, discovered);
    }

    /** With the rumour of that id moved from the ones being checked to the memories. The same value when there is none. */
    PlayerRumours verifiedAs(String id) {
        Active a = activeById(id);
        if (a == null) {
            return this;
        }
        List<Active> next = new ArrayList<>(active);
        next.remove(a);
        List<Verified> memories = new ArrayList<>(verified);
        if (verifiedFor(a.placeId()) == null) {
            memories.add(new Verified(a.placeId(), a.kind(), a.name(), a.x(), a.y(), a.z(), a.teller(), a.sharedBy(), a.day()));
        }
        return new PlayerRumours(next, memories, heard, discovered);
    }

    /** The copy of a rumour given to another player: same precision and centre, from the one who shares it. */
    static Active sharedCopy(Active from, String sharedBy) {
        return new Active(from.id(), from.placeId(), from.kind(), from.name(), from.x(), from.y(), from.z(), from.precise(), from.cx(), from.cz(),
                from.teller(), from.day(), sharedBy);
    }
}
