package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.keepkoolz.orbishorizon.api.GeneratedSettlement;
import com.keepkoolz.orbishorizon.api.ResidentSpec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Settlements known, shared and greeted: the store, its file, and the forgetting of a world made again. */
final class SettlementTests {
    private SettlementTests() {
    }

    interface T {
        void run() throws Exception;
    }

    static int runAll() {
        T[] tests = {SettlementTests::learnShareGreetOnce, SettlementTests::knownFollowsTheSharingSetting, SettlementTests::knownSettlementsFileRoundTrip,
                SettlementTests::oneBadPlayerEntryKeepsTheRest, SettlementTests::landingFallsBackToStationZonesOnly,
                SettlementTests::recreatedWorldForgetsKnownSettlements, SettlementTests::incompletePlaceKeepsTheSettlement,
                SettlementTests::outcomeRules, SettlementTests::inAreaIsADisc, SettlementTests::stationThenAreaGivesOneTitle,
                SettlementTests::noNameNoDiscovery, SettlementTests::settlementTextsInBothLanguages,
                SettlementTests::settlementMarkerNames, SettlementTests::shareTextsInBothLanguages,
                SettlementTests::areaVisitedUsesTheRadius, SettlementTests::settlementDestinationsSkipStationsAndNames,
                SettlementTests::settlementDestinationsKeepAPlaceWhoseStationLeft, SettlementTests::settlementsComeAfterStations,
                SettlementTests::knownSettlementNeedsAVisit, SettlementTests::arrivalStaysOutsideTheArea,
                SettlementTests::arrivalFromTheCentreGoesEast, SettlementTests::landingRefusesTheArea,
                SettlementTests::voyageSettlementsTextInBothLanguages,
                SettlementTests::barkeeperFindsItsSettlement, SettlementTests::greetingTextInBothLanguages,
                SettlementTests::compassRangeIsAHorizontalDisc, SettlementTests::compassHidesAtThePlace,
                SettlementTests::compassSendsByMapState, SettlementTests::compassFollowKeepsOnePlace,
                SettlementTests::followMenuChoice, SettlementTests::followRefreshMarks, SettlementTests::mapVisibilityTracksPlayers};
        String[] names = {"learnShareGreetOnce", "knownFollowsTheSharingSetting", "knownSettlementsFileRoundTrip",
                "oneBadPlayerEntryKeepsTheRest", "landingFallsBackToStationZonesOnly",
                "recreatedWorldForgetsKnownSettlements", "incompletePlaceKeepsTheSettlement",
                "outcomeRules", "inAreaIsADisc", "stationThenAreaGivesOneTitle", "noNameNoDiscovery", "settlementTextsInBothLanguages",
                "settlementMarkerNames", "shareTextsInBothLanguages",
                "areaVisitedUsesTheRadius", "settlementDestinationsSkipStationsAndNames",
                "settlementDestinationsKeepAPlaceWhoseStationLeft", "settlementsComeAfterStations", "knownSettlementNeedsAVisit",
                "arrivalStaysOutsideTheArea", "arrivalFromTheCentreGoesEast", "landingRefusesTheArea",
                "voyageSettlementsTextInBothLanguages",
                "barkeeperFindsItsSettlement", "greetingTextInBothLanguages",
                "compassRangeIsAHorizontalDisc", "compassHidesAtThePlace",
                "compassSendsByMapState", "compassFollowKeepsOnePlace",
                "followMenuChoice", "followRefreshMarks", "mapVisibilityTracksPlayers"};
        int n = 0;
        for (int i = 0; i < tests.length; i++) {
            try {
                tests[i].run();
                n++;
            } catch (Throwable e) {
                System.err.println("FAILED: " + names[i]);
                e.printStackTrace();
                System.exit(1);
            } finally {
                VillageLocks.setSource(null);
            }
        }
        return n;
    }

    static void learnShareGreetOnce() {
        KnownSettlements k = new KnownSettlements();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        check(k.add("w", a, "village:1:2"), "first add");
        check(!k.add("w", a, "village:1:2"), "second add");
        check(k.share("w", "village:1:2"), "first share");
        check(!k.share("w", "village:1:2"), "second share");
        check(k.greet("w", a, "village:1:2"), "first greeting");
        check(!k.greet("w", a, "village:1:2"), "second greeting");
        check(k.add("w", b, "village:1:2"), "another player adds");
        check(k.greet("w", b, "village:1:2"), "another player is greeted");
        check(k.add("other", a, "village:1:2"), "another world adds");
    }

    static void knownFollowsTheSharingSetting() {
        KnownSettlements k = new KnownSettlements();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        k.add("w", a, "hamlet:3:4");
        k.share("w", "hamlet:3:4");
        check(k.known("w", b, "hamlet:3:4", true), "shared is known with sharing on");
        check(!k.known("w", b, "hamlet:3:4", false), "shared is unknown with sharing off");
        check(!k.knownPersonally("w", b, "hamlet:3:4"), "not known personally");
        check(k.knownPersonally("w", a, "hamlet:3:4"), "own discovery is personal");
        check(k.known("w", a, "hamlet:3:4", false), "own discovery needs no sharing");
        check(k.isShared("w", "hamlet:3:4"), "shared");
        check(!k.isShared("other", "hamlet:3:4"), "not shared in another world");
    }

    static void knownSettlementsFileRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("known-settlements");
        try {
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            KnownSettlements k = new KnownSettlements();
            k.load(dir);
            k.add("w", a, "village:1:2");
            k.add("w", b, "hamlet:3:4");
            k.share("w", "hamlet:3:4");
            k.greet("w", a, "village:1:2");
            k.save();
            KnownSettlements r = new KnownSettlements();
            r.load(dir);
            check(r.knownPersonally("w", a, "village:1:2"), "personal read back");
            check(r.knownPersonally("w", b, "hamlet:3:4"), "other player read back");
            check(!r.knownPersonally("w", b, "village:1:2"), "nothing invented");
            check(r.isShared("w", "hamlet:3:4"), "shared read back");
            check(!r.greet("w", a, "village:1:2"), "greeting read back");
            check(r.greet("w", b, "village:1:2"), "other player not greeted");
            // a file of the wrong shape is set aside and read as empty
            Files.writeString(dir.resolve("known-settlements.json"), "{\"players\": 3}");
            KnownSettlements bad = new KnownSettlements();
            bad.load(dir);
            check(!bad.knownPersonally("w", a, "village:1:2"), "bad file read empty");
            check(Files.exists(dir.resolve("known-settlements.json.bad")), "bad file renamed");
            check(!Files.exists(dir.resolve("known-settlements.json")), "bad file moved away");
        } finally {
            deleteTree(dir);
        }
    }

    static void oneBadPlayerEntryKeepsTheRest() throws Exception {
        Path dir = Files.createTempDirectory("known-settlements");
        try {
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            Files.writeString(dir.resolve("known-settlements.json"), "{\"players\": {\"w\": {\"" + a + "\": [\"village:1:2\"], \""
                    + b + "\": 3}, \"bad\": 7}}");
            KnownSettlements k = new KnownSettlements();
            k.load(dir);
            check(k.knownPersonally("w", a, "village:1:2"), "the good entry is read");
            check(!k.knownPersonally("w", b, "village:1:2"), "the bad entry is skipped");
            check(Files.exists(dir.resolve("known-settlements.json")), "the file stays");
            check(!Files.exists(dir.resolve("known-settlements.json.bad")), "the file is not set aside");
        } finally {
            deleteTree(dir);
        }
    }

    static void landingFallsBackToStationZonesOnly() {
        List<double[]> areas = List.of(new double[] {100, 200, 88});
        List<int[]> candidates = List.of(new int[] {100, 200}, new int[] {110, 200}, new int[] {120, 200});
        BalloonVoyage.Landing l = BalloonVoyage.chooseColumn(List.of(), areas, null, Rotation.None, candidates);
        check(!l.forced(), "a column clear of the station zones is not a forced landing");
        check(l.column() == candidates.get(0), "the first column clear of the zones is chosen");
        BalloonVoyage.Landing clear = BalloonVoyage.chooseColumn(List.of(), areas, null, Rotation.None,
                List.of(new int[] {100, 200}, new int[] {500, 200}));
        eq(500, clear.column()[0]);
        check(!clear.forced(), "a column clear of both is chosen first");
    }

    static void recreatedWorldForgetsKnownSettlements() throws Exception {
        Path dir = Files.createTempDirectory("known-settlements");
        Path locks = Files.createTempDirectory("village-locks");
        try {
            KnownSettlements k = KnownSettlements.get();
            k.load(dir);
            VillageLocks.init(locks);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 1, 0, 0}, rotation));
            UUID first = UUID.randomUUID();
            UUID player = UUID.randomUUID();
            GeneratedSettlement s = new GeneratedSettlement("village:1:2", "Brume",
                    List.of(new GeneratedSettlement.Building("Village/Inn/Inn_001.prefab.json", 10, 70, 5, Rotation.None)), null);
            VillageLocks.register("w", first, List.of(s));
            KnownSettlements.learn("w", player, "village:1:2");
            KnownSettlements.learn("keep", player, "village:1:2");
            VillageLocks.prepareWorld("w", first);
            check(k.known("w", player, "village:1:2", true), "same world keeps what is known");
            VillageLocks.prepareWorld("w", UUID.randomUUID());
            check(!k.known("w", player, "village:1:2", true), "a world made again forgets what was known");
            check(k.known("keep", player, "village:1:2", true), "another world is kept");
            KnownSettlements r = new KnownSettlements();
            r.load(dir);
            check(!r.knownPersonally("w", player, "village:1:2"), "forgetting is saved");
            check(r.knownPersonally("keep", player, "village:1:2"), "other world saved");
        } finally {
            KnownSettlements.get().load(Files.createTempDirectory("known-settlements-reset"));
            VillageLocks.init(locks);
            deleteTree(dir);
            deleteTree(locks);
        }
    }

    static void incompletePlaceKeepsTheSettlement() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 1, 0, 0}, rotation));
            GeneratedSettlement.Place place = new GeneratedSettlement.Place("village", 100, 70, 200, 88, new GeneratedSettlement.Origin(90, 70, 190));
            GeneratedSettlement s = new GeneratedSettlement("village:1:2", "Brume",
                    List.of(new GeneratedSettlement.Building("Village/Inn/Inn_001.prefab.json", 10, 70, 5, Rotation.None)), place);
            VillageLocks.register("w", UUID.randomUUID(), List.of(s));
            VillageLocks.flush();
            Path f = dir.resolve(VillageLocks.FILE_NAME);
            String text = Files.readString(f);
            check(text.contains("\"radius\""), "radius written");
            // the place loses its radius
            Files.writeString(f, text.replaceFirst("\"radius\"", "\"radiusGone\""));
            VillageLocks.init(dir);
            VillageLocks.Settlement read = VillageLocks.byId("w", "village:1:2");
            check(read != null, "settlement read");
            eq(1, read.buildings.size());
            eq(null, read.place);
            eq("Brume", read.name);
            check(!Files.exists(dir.resolve(VillageLocks.FILE_NAME + ".bad")), "file not set aside");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void outcomeRules() {
        eq(SettlementDiscovery.Outcome.NONE, SettlementDiscovery.outcome(false, true, false));
        eq(SettlementDiscovery.Outcome.TITLE, SettlementDiscovery.outcome(true, false, false));
        eq(SettlementDiscovery.Outcome.TITLE, SettlementDiscovery.outcome(true, true, false));
        eq(SettlementDiscovery.Outcome.SILENT, SettlementDiscovery.outcome(true, true, true));
    }

    static void inAreaIsADisc() {
        GeneratedSettlement.Place p = new GeneratedSettlement.Place("village", 100, 70, 200, 88, null);
        check(SettlementDiscovery.inArea(188, 200, p), "on the edge east");
        check(!SettlementDiscovery.inArea(189, 200, p), "just outside east");
        check(SettlementDiscovery.inArea(162, 262, p), "diagonal inside");
        check(!SettlementDiscovery.inArea(163, 263, p), "diagonal outside");
    }

    static void stationThenAreaGivesOneTitle() {
        KnownSettlements k = new KnownSettlements();
        UUID player = UUID.randomUUID();
        // reached first through its station, then through its area
        eq(SettlementDiscovery.Outcome.TITLE, SettlementDiscovery.decide(k, "w", player, "village:1:2", true, false));
        eq(SettlementDiscovery.Outcome.NONE, SettlementDiscovery.decide(k, "w", player, "village:1:2", true, true));
        // a station already known before the settlement was learned stays silent
        eq(SettlementDiscovery.Outcome.SILENT, SettlementDiscovery.decide(k, "w", player, "village:3:4", true, true));
        eq(SettlementDiscovery.Outcome.NONE, SettlementDiscovery.decide(k, "w", player, "village:3:4", true, true));
    }

    static void noNameNoDiscovery() throws Exception {
        Path dir = Files.createTempDirectory("village-locks");
        try {
            VillageLocks.init(dir);
            VillageLocks.setSource((prefab, rotation) -> VillageLockCells.of(new int[] {0, 0, 0, 1, 0, 0}, rotation));
            GeneratedSettlement.Place place = new GeneratedSettlement.Place("hamlet", 100, 70, 200, 60, null);
            GeneratedSettlement s = new GeneratedSettlement("hamlet:1:2", null,
                    List.of(new GeneratedSettlement.Building("Village/Inn/Inn_001.prefab.json", 10, 70, 5, Rotation.None)), place);
            VillageLocks.register("w", UUID.randomUUID(), List.of(s));
            check(VillageLocks.places("w").isEmpty(), "a place without a name is not listed");
        } finally {
            VillageLocks.init(dir);
            deleteTree(dir);
        }
    }

    static void settlementTextsInBothLanguages() throws Exception {
        for (String lang : new String[] {"en-US", "fr-FR"}) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String key : new String[] {"discovered.village", "discovered.hamlet", "discoveredName", "discoveredShared"}) {
                check(text.contains("orbis_horizon.chat.settlement." + key + " = "), lang + " lacks " + key);
            }
        }
    }

    static void settlementMarkerNames() {
        eq("orbishorizon map sharesettlement 100 -200", SettlementMarkerProvider.shareCommand(100, -200));
        eq("Hamlet.png", SettlementMarkerProvider.icon("hamlet"));
        eq("Village.png", SettlementMarkerProvider.icon("village"));
        eq("server.orbis_horizon.map.menu.shareVillage", SettlementMarkerProvider.menuKey("village"));
        eq("server.orbis_horizon.map.menu.shareHamlet", SettlementMarkerProvider.menuKey("hamlet"));
        eq("orbis_horizon_settlements", SettlementMarkerProvider.PROVIDER_ID);
        for (String icon : new String[] {"Village.png", "Hamlet.png"}) {
            check(Files.exists(Path.of("Common/UI/WorldMap/MapMarkers/" + icon)), icon + " is missing");
        }
    }

    static void compassRangeIsAHorizontalDisc() {
        check(CompassRange.onCompass(10, 20, 10, 20), "same point");
        check(CompassRange.onCompass(0, 0, 512, 0), "512 on x");
        check(CompassRange.onCompass(0, 0, 0, -512), "512 on z");
        check(!CompassRange.onCompass(0, 0, 512.01, 0), "512.01 on x");
        check(CompassRange.onCompass(0, 0, 362, 362), "diagonal inside");
        check(!CompassRange.onCompass(0, 0, 363, 363), "diagonal outside");
        check(CompassRange.onCompass(-100, -200, -600, -200), "negative coordinates, 500 away");
        check(CompassRange.onCompass(-100, -200, 412, -200), "negative viewer, exactly 512");
        check(!CompassRange.onCompass(-100, -200, -613, -200), "negative coordinates, 513 away");
    }

    static void compassHidesAtThePlace() {
        check(CompassRange.hidden(0, 0, 10, 0, true), "here hides within the range");
        check(!CompassRange.hidden(0, 0, 10, 0, false), "close and not here stays");
        check(CompassRange.hidden(0, 0, 513, 0, false), "out of range hides");
        // Station: 40 blocks around the marker point, no owner place.
        org.joml.Vector3d st = new org.joml.Vector3d(1000, 70, 1000);
        check(StationMarkerProvider.atStation(1039, 1000, st, null), "39 from the station");
        check(StationMarkerProvider.atStation(1040, 1000, st, null), "40 from the station");
        check(!StationMarkerProvider.atStation(1041, 1000, st, null), "41 from the station");
        check(StationMarkerProvider.atStation(1000, 960, st, null), "40 on z");
        check(!StationMarkerProvider.atStation(1030, 1030, st, null), "diagonal 42");
        // Place: inside the radius hides, just outside does not.
        GeneratedSettlement.Place place = new GeneratedSettlement.Place("village", 100, 70, 200, 88, new GeneratedSettlement.Origin(90, 70, 190));
        check(SettlementDiscovery.inArea(188, 200, place), "exactly on the radius");
        check(!SettlementDiscovery.inArea(189, 200, place), "just outside the radius");
        // Village station: hidden in the village area although more than 40 blocks from the station.
        org.joml.Vector3d vst = new org.joml.Vector3d(90.5, 71, 190.5);
        check(StationMarkerProvider.atStation(170, 200, vst, place), "in the village, 80 from the station");
        check(!StationMarkerProvider.atStation(170, 200, vst, null), "same spot, no owner place");
        check(!StationMarkerProvider.atStation(200, 200, vst, place), "outside the village and the station reach");
        check(StationMarkerProvider.atStation(100, 200, vst, place), "near the station");
    }

    static void compassSendsByMapState() {
        org.joml.Vector3d v = new org.joml.Vector3d(0, 70, 0);
        check(CompassRange.send(true, v, 5000, 0, false, false), "map open, far");
        check(CompassRange.send(true, v, 10, 0, true, false), "map open, at the place");
        check(CompassRange.send(false, null, 5000, 0, true, false), "unknown viewer");
        check(!CompassRange.send(false, v, 513, 0, false, false), "map closed, far");
        check(!CompassRange.send(false, v, 10, 0, true, false), "map closed, at the place");
        check(CompassRange.send(false, v, 300, 0, false, false), "map closed, near and not at the place");
        check(CompassRange.send(false, v, 5000, 0, false, true), "map closed, far and followed");
        check(!CompassRange.send(false, v, 10, 0, true, true), "map closed, followed and at the place");
        check(!CompassRange.send(false, v, 5000, 0, false, false), "map closed, far, not followed");
    }

    static void compassFollowKeepsOnePlace() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        try {
            CompassFollow.Target t1 = new CompassFollow.Target("w", CompassFollow.stationId(1, 2, 3), "One");
            CompassFollow.Target t2 = new CompassFollow.Target("w", CompassFollow.settlementId("s1"), "Two");
            check(CompassFollow.follow(a, t1) == null, "nothing followed before");
            check(CompassFollow.isFollowed(a, "w", t1.markerId()), "followed");
            check(!CompassFollow.isFollowed(a, "other", t1.markerId()), "world sensitive");
            check(!CompassFollow.isFollowed(b, "w", t1.markerId()), "other player");
            check(CompassFollow.follow(a, t2) == t1, "follow returns the previous target");
            check(!CompassFollow.isFollowed(a, "w", t1.markerId()) && CompassFollow.isFollowed(a, "w", t2.markerId()), "one target per player");
            check(!CompassFollow.clearIfFollowed(a, "w", t1.markerId()), "other marker not cleared");
            check(!CompassFollow.clearIfFollowed(a, "other", t2.markerId()), "other world not cleared");
            check(CompassFollow.isFollowed(a, "w", t2.markerId()), "still followed");
            check(CompassFollow.clearIfFollowed(a, "w", t2.markerId()), "matching target cleared");
            check(!CompassFollow.isFollowed(a, "w", t2.markerId()), "cleared");
            CompassFollow.follow(a, t1);
            check(CompassFollow.unfollow(a) == t1 && CompassFollow.unfollow(a) == null, "unfollow returns the target once");
            CompassFollow.follow(b, t2);
            CompassFollow.forget(b);
            check(!CompassFollow.isFollowed(b, "w", t2.markerId()), "forgotten");
            check(CompassFollow.follow(null, t1) == null && !CompassFollow.isFollowed(null, "w", t1.markerId()), "null player");
            CompassFollow.follow(a, t1);
            CompassFollow.follow(b, t2);
            CompassFollow.clearAll();
            check(!CompassFollow.isFollowed(a, "w", t1.markerId()) && !CompassFollow.isFollowed(b, "w", t2.markerId()), "cleared all");
        } finally {
            CompassFollow.clearAll();
        }
    }

    static void followRefreshMarks() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        try {
            check(!CompassFollow.takeRefresh(a, "m1"), "nothing pending");
            CompassFollow.refreshLater(a, "m1", null, "m2");
            CompassFollow.refreshLater(null, "m1");
            check(!CompassFollow.takeRefresh(b, "m1") && !CompassFollow.takeRefresh(null, "m1"), "unknown player");
            check(CompassFollow.takeRefresh(a, "m1"), "pending id taken");
            check(!CompassFollow.takeRefresh(a, "m1"), "taken id is gone");
            check(!CompassFollow.takeRefresh(a, null), "null id");
            CompassFollow.forget(a);
            check(!CompassFollow.takeRefresh(a, "m2"), "forget clears");
            CompassFollow.refreshLater(b, "m3");
            CompassFollow.clearAll();
            check(!CompassFollow.takeRefresh(b, "m3"), "clearAll clears");
        } finally {
            CompassFollow.clearAll();
        }
    }

    static void followMenuChoice() {
        String cmd = CompassFollow.followStationCommand(10, 64, -20);
        eq("server.orbis_horizon.map.menu.follow", CompassFollow.menuKey(false));
        eq("server.orbis_horizon.map.menu.unfollow", CompassFollow.menuKey(true));
        eq(cmd, CompassFollow.menuCommand(false, cmd));
        eq("orbishorizon map unfollow", CompassFollow.menuCommand(true, cmd));
        eq("orbishorizon map followstation 10 64 -20", cmd);
        eq("orbishorizon map followsettlement 100 -200", CompassFollow.followSettlementCommand(100, -200));
        for (String c : new String[] {cmd, CompassFollow.followSettlementCommand(1, 2), CompassFollow.unfollowCommand()}) {
            check(!c.startsWith("/") && c.equals(c.toLowerCase()), "lower case, no leading slash: " + c);
        }
        eq("orbis_horizon_stations:1,2,3", CompassFollow.stationId(1, 2, 3));
        eq("orbis_horizon_settlements:abc", CompassFollow.settlementId("abc"));
    }

static void mapVisibilityTracksPlayers() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        try {
            check(!MapVisibility.isOpen(a), "closed by default");
            MapVisibility.set(a, true);
            check(MapVisibility.isOpen(a) && !MapVisibility.isOpen(b), "only a is open");
            MapVisibility.set(a, false);
            check(!MapVisibility.isOpen(a), "closed again");
            MapVisibility.set(b, true);
            MapVisibility.forget(b);
            check(!MapVisibility.isOpen(b), "forgotten");
            check(!MapVisibility.isOpen(null), "null player");
        } finally {
            MapVisibility.stop();
        }
    }

    static void shareTextsInBothLanguages() throws Exception {
        String[] keys = {"orbis_horizon.map.menu.shareVillage", "orbis_horizon.map.menu.shareHamlet",
                "orbis_horizon.chat.map.settlement.notFound", "orbis_horizon.chat.map.settlement.unknown",
                "orbis_horizon.chat.map.settlement.alreadyShared", "orbis_horizon.chat.map.settlement.shared",
                "orbis_horizon.chat.map.settlement.error", "orbis_horizon.commands.map.shareSettlement.desc",
                "orbis_horizon.commands.map.shareSettlement.x", "orbis_horizon.commands.map.shareSettlement.z",
                "orbis_horizon.map.menu.follow", "orbis_horizon.map.menu.unfollow", "orbis_horizon.chat.map.follow.started",
                "orbis_horizon.chat.map.follow.stopped", "orbis_horizon.chat.map.follow.none",
                "orbis_horizon.commands.map.followStation.desc", "orbis_horizon.commands.map.followSettlement.desc",
                "orbis_horizon.commands.map.unfollow.desc"};
        for (String lang : new String[] {"en-US", "fr-FR"}) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            for (String key : keys) {
                check(text.contains(key + " = "), lang + " lacks " + key);
            }
        }
    }

    private static VillageLocks.Settlement settlement(String id, String name, GeneratedSettlement.Place place) {
        VillageLocks.Settlement s = new VillageLocks.Settlement("w", id, UUID.randomUUID(), name, false);
        s.place = place;
        return s;
    }

    static void areaVisitedUsesTheRadius() {
        SkyLog empty = new SkyLog();
        check(!empty.areaVisited(100, 200, 88), "empty log");
        check(!empty.markerVisited(160, 200), "empty log marker");
        SkyLog sky = new SkyLog();
        sky.record(160, 200);
        check(sky.areaVisited(100, 200, 88), "cell inside the radius");
        check(!sky.areaVisited(100, 200, 32), "cell outside the radius");
        check(sky.markerVisited(160, 200), "marker on the cell");
    }

    static void settlementDestinationsSkipStationsAndNames() {
        GeneratedSettlement.Place withStation = new GeneratedSettlement.Place("village", 0, 70, 0, 88, new GeneratedSettlement.Origin(1, 70, 1));
        GeneratedSettlement.Place hamlet = new GeneratedSettlement.Place("hamlet", 300, 65, 400, 56, null);
        GeneratedSettlement.Place unnamed = new GeneratedSettlement.Place("hamlet", 600, 65, 600, 56, null);
        List<VoyagePlanner.Destination> out = VoyagePlanner.settlementDestinations(List.of(
                settlement("village:1:1", "Brume", withStation), settlement("hamlet:2:2", "Aube", hamlet),
                settlement("hamlet:3:3", null, unnamed), settlement("hamlet:4:4", "Sans lieu", null)));
        eq(1, out.size());
        VoyagePlanner.Destination d = out.get(0);
        eq("Aube", d.name());
        eq(VoyagePlanner.Kind.SETTLEMENT, d.kind());
        eq(300.5, d.x());
        eq(400.5, d.z());
        eq(65, d.groundY());
        eq(56, d.reach());
        eq(null, d.station());
    }

    static void settlementDestinationsKeepAPlaceWhoseStationLeft() {
        GeneratedSettlement.Place p = new GeneratedSettlement.Place("village", 0, 70, 0, 88, new GeneratedSettlement.Origin(1, 70, 1));
        List<VillageLocks.Settlement> all = List.of(settlement("village:1:1", "Brume", p));
        eq(0, VoyagePlanner.settlementDestinations(all, place -> true).size());
        eq(1, VoyagePlanner.settlementDestinations(all, place -> false).size());
    }

    static void settlementsComeAfterStations() {
        VoyagePlanner.Destination station = new VoyagePlanner.Destination("Gare", VoyagePlanner.Kind.STATION, 500, 0, 70,
                new SkyLog.Reached(1, 2, 3));
        VoyagePlanner.Destination place = new VoyagePlanner.Destination("Aube", VoyagePlanner.Kind.SETTLEMENT, 100, 0, 70, null, 56);
        List<VoyagePlanner.Destination> out = VoyagePlanner.list(List.of(place, station), 0, 0);
        eq("Gare", out.get(0).name());
        eq("Aube", out.get(1).name());
    }

    static void knownSettlementNeedsAVisit() {
        VoyagePlanner.Destination place = new VoyagePlanner.Destination("Aube", VoyagePlanner.Kind.SETTLEMENT, 100, 200, 70, null, 88);
        SkyLog near = new SkyLog();
        near.record(160, 200);
        SkyLog far = new SkyLog();
        far.record(1000, 1000);
        eq(1, VoyagePlanner.known(List.of(place), near).size());
        eq(0, VoyagePlanner.known(List.of(place), far).size());
        eq(0, VoyagePlanner.known(List.of(place), new SkyLog()).size());
    }

    static void arrivalStaysOutsideTheArea() {
        double[] a = VoyagePlanner.settlementArrival(100, 200, 88, 400, 200);
        eq(210.0, a[0]);
        eq(200.0, a[1]);
    }

    static void arrivalFromTheCentreGoesEast() {
        double[] a = VoyagePlanner.settlementArrival(100, 200, 56, 100, 200);
        eq(178.0, a[0]);
        eq(200.0, a[1]);
    }

    static void landingRefusesTheArea() {
        List<double[]> areas = List.of(new double[] {100, 200, 88});
        List<int[]> candidates = List.of(new int[] {200, 200}, new int[] {210, 200});
        int[] c = BalloonVoyage.firstClear(List.of(), areas, null, Rotation.None, candidates);
        eq(210, c[0]);
        eq(200, c[1]);
        check(BalloonVoyage.firstClear(List.of(), List.of(), null, Rotation.None, candidates)[0] == 200, "no area keeps the first column");
    }

    static void voyageSettlementsTextInBothLanguages() throws Exception {
        for (String lang : new String[] {"en-US", "fr-FR"}) {
            String text = Files.readString(Path.of("Server/Languages/" + lang + "/server.lang"));
            check(text.contains("orbis_horizon.ui.voyage.settlements = "), lang + " lacks voyage.settlements");
        }
    }

    static void barkeeperFindsItsSettlement() {
        ResidentSpec barman = barkeeper("a");
        ResidentSpec other = barkeeper("b");
        ResidentSpec absent = barkeeper("c");
        java.util.Map<String, List<ResidentSpec>> declared = java.util.Map.of("village:1:2", List.of(barman), "hamlet:4:5", List.of(other));
        eq("village:1:2", VillageResidents.settlementIdOf(declared, barman));
        eq("hamlet:4:5", VillageResidents.settlementIdOf(declared, other));
        eq(null, VillageResidents.settlementIdOf(declared, absent));
        eq(null, VillageResidents.settlementIdOf("no such world", barman));
    }

    private static ResidentSpec barkeeper(String placeId) {
        return new ResidentSpec(placeId, VillageResidents.BARKEEPER_ROLE, ResidentSpec.Kind.STANDING,
                List.of(new ResidentSpec.Point(0, 70, 0, 0f)), "tavern", 1L);
    }

    static void greetingTextInBothLanguages() throws Exception {
        for (String lang : new String[] {"en-US", "fr-FR"}) {
            boolean found = false;
            for (String line : Files.readAllLines(Path.of("Server/Languages/" + lang + "/server.lang"))) {
                if (line.startsWith("orbis_horizon.chat.village.resident.barkeeper.welcome = ")) {
                    found = true;
                    check(line.contains("{name}"), lang + " welcome lacks {name}");
                }
            }
            check(found, lang + " lacks barkeeper.welcome");
        }
    }

    private static void deleteTree(Path dir) throws Exception {
        if (!Files.exists(dir)) {
            return;
        }
        try (var w = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) w.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(p);
            }
        }
    }

    private static void eq(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
