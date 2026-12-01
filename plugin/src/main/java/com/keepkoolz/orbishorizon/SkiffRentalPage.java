package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Window of a maritime station master: rents a skiff at the berth, hires a pilot, buys the station contract. Opened by
 * StationMaster.onTalk, which has already reserved the master for the player. The reservation is released when the page ends,
 * whatever the cause (button, Escape through onDismiss); StationMaster.tickReservations is the safety net for the others.
 */
final class SkiffRentalPage extends InteractiveCustomUIPage<SkiffRentalPage.Data> {

    static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final TransitNetwork.Station station;
    private boolean finished;

    SkiffRentalPage(PlayerRef player, TransitNetwork.Station station) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.station = station;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        cmd.append("Pages/Transit_SkiffRental.ui");
        TransitUiTexts.skiffRental(cmd, StationSpec.of(station.kind).titleKey());
        events.addEventBinding(CustomUIEventBindingType.Activating, "#RentButton", EventData.of("Action", "Rent"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#HireButton", EventData.of("Action", "Hire"));
        cmd.set("#HireButton.Visible", StationMasterActions.hireAllowed());
        cmd.set("#HirePrice.Visible", StationMasterActions.hireAllowed());
        events.addEventBinding(CustomUIEventBindingType.Activating, "#ContractButton", EventData.of("Action", "Contract"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "Close"));
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        if ("Rent".equals(data.action)) {
            if (!StationMaster.holds(station, playerRef.getUuid())) {
                playerRef.sendMessage(Texts.t("transit.master.expired"));
                finished = true;
                close();
                return;
            }
            World world = store.getExternalData().getWorld();
            SkiffRental.rent(store, ref, playerRef, world, station);
        } else if ("Hire".equals(data.action)) {
            if (!StationMasterActions.hire(store, ref, playerRef, station)) {
                finished = true;
                close();
                return;
            }
        } else if ("Contract".equals(data.action)) {
            if (!StationMasterActions.contract(store, ref, playerRef, station)) {
                finished = true;
                close();
                return;
            }
        }
        finish();
        close();
    }

    @Override
    public void onDismiss(Ref<EntityStore> ref, Store<EntityStore> store) {
        finish();
    }

    /** Releases the master once. */
    private void finish() {
        if (!finished) {
            finished = true;
            StationMaster.release(station, playerRef.getUuid());
        }
    }
}
