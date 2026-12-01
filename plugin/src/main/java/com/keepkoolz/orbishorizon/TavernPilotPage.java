package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Window of the pilot of a tavern: his line, the price, and the list of the player's vehicles that can get a pilot (name, type,
 * distance). A click hires the pilot for that vehicle ({@link TavernPilotHire#hire}). The pilot stays reserved for the player
 * while the window is open; closing the window releases him.
 */
final class TavernPilotPage extends InteractiveCustomUIPage<TavernPilotPage.Data> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Vehicle", Codec.STRING), (d, v) -> d.vehicle = v, d -> d.vehicle).add()
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String vehicle;
        String action;
    }

    private final World world;
    private final String placeKey;
    private final long specSeed;
    private List<BalloonRegistry.Entry> listed = new ArrayList<>();
    private boolean finished;

    TavernPilotPage(PlayerRef player, World world, String placeKey, long specSeed) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.world = world;
        this.placeKey = placeKey;
        this.specSeed = specSeed;
    }

    /** Opens the window for a player who holds the pilot. On the world thread. */
    static boolean open(World world, Store<EntityStore> store, Ref<EntityStore> player, PlayerRef ref, String placeKey,
                        long specSeed) {
        try {
            Player p = store.getComponent(player, Player.getComponentType());
            if (p == null) {
                return false;
            }
            p.getPageManager().openCustomPage(player, store, new TavernPilotPage(ref, world, placeKey, specSeed));
            return true;
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Tavern pilot window not opened");
            Telemetry.error("residents", e, null, "pilot.open");
            return false;
        }
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        cmd.append("Pages/Village_TavernPilot.ui");
        cmd.set("#TitleText.Text", Texts.t("village.pilot.hire.title"));
        cmd.set("#Greeting.Text", Texts.t("village.pilot.greeting"));
        cmd.set("#HirePrice.Text", Texts.ui("crew.hirePrice")
                .param("gold", PilotContract.PRICE.get(PilotContract.GOLD))
                .param("silver", PilotContract.PRICE.get(PilotContract.SILVER))
                .param("essence", PilotContract.PRICE.get(PilotContract.ESSENCE)));
        cmd.set("#CloseButton.Text", Texts.ui("close"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "Close"));
        Vector3d from = new Vector3d();
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        if (t != null) {
            from = new Vector3d(t.getPosition());
        }
        listed = TavernPilotHire.vehicles(world, playerRef.getUuid(), from);
        cmd.set("#Header.Visible", !listed.isEmpty());
        cmd.set("#None.Visible", listed.isEmpty());
        if (listed.isEmpty()) {
            cmd.set("#None.Text", Texts.t("village.pilot.hire.none"));
        }
        cmd.clear("#List");
        for (int i = 0; i < listed.size(); i++) {
            BalloonRegistry.Entry e = listed.get(i);
            String sel = "#List[" + i + "]";
            cmd.append("#List", "Pages/Village_TavernPilotEntry.ui");
            cmd.set(sel + " #Name.Text", VehicleRecall.nameOf(e.id(), e.kind(), playerRef));
            cmd.set(sel + " #Cat.Text", VehicleNames.typeLabel(playerRef, e.kind()));
            cmd.set(sel + " #Dist.Text", Texts.t("village.pilot.hire.distance")
                    .param("n", (int) Math.round(Math.sqrt(TavernPilotHire.distanceSq(e, from)))));
            cmd.set(sel + " #Action.Text", Texts.t("village.pilot.hire.button"));
            events.addEventBinding(CustomUIEventBindingType.Activating, sel, EventData.of("Vehicle", String.valueOf(i)));
        }
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        try {
            if (data.vehicle == null) {
                release();
                close();
                return;
            }
            int i = Integer.parseInt(data.vehicle);
            if (i < 0 || i >= listed.size()) {
                release();
                close();
                return;
            }
            BalloonRegistry.Entry e = listed.get(i);
            Message refused = TavernPilotHire.hire(store, ref, playerRef, world, placeKey, specSeed,
                    new Vector3i(e.x(), e.y(), e.z()), e.rotation(), e.kind());
            if (refused != null) {
                playerRef.sendMessage(refused);
            }
            release();
            close();
        } catch (RuntimeException ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Tavern pilot window event failed");
            Telemetry.error("residents", ex, null, "pilot.event");
            release();
            close();
        }
    }

    @Override
    public void onDismiss(Ref<EntityStore> ref, Store<EntityStore> store) {
        release();
    }

    /** Releases the pilot when the window closes without a hiring (a hiring has already released him). */
    private void release() {
        if (!finished) {
            finished = true;
            if (VillageResidentInteraction.holdsPilot(placeKey, playerRef.getUuid())) {
                VillageResidentInteraction.releasePilot(placeKey);
            }
        }
    }
}
