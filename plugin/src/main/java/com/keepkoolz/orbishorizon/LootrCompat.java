package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import java.lang.reflect.Method;
import java.util.logging.Level;

/**
 * Optional compatibility with the Lootr mod, by reflection only (no compile dependency). When Lootr is loaded, a chest of a generated
 * building that gets a drop list is written as a Lootr loot chest (the conversion Lootr applies to the chests of the block spawners), so
 * every player draws their own loot. Without Lootr nothing changes. Nothing here throws.
 */
final class LootrCompat {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String LOOT_CHEST = "Noobanidus_Lootr_LootChest";
    private static final String SAMPLE_CHEST = "Furniture_Crude_Chest_Small";

    /** What was found in Lootr. */
    private record Api(int block, ComponentType<ChunkStore, Component<ChunkStore>> lootType, Method from, Method get, Method config, Method canConvert) {
    }

    private static final Object LOCK = new Object();
    private static volatile boolean resolved;
    private static volatile Api api;
    private static volatile boolean disabled;

    private LootrCompat() {
    }

    /** True when Lootr is present, resolved and not disabled by an earlier failure. */
    static boolean available() {
        try {
            return !disabled && api() != null;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /**
     * The block index of the Lootr loot chest when Lootr accepts the conversion of this chest (its own configuration: conversion
     * disabled, minimum capacity), otherwise -1.
     */
    @SuppressWarnings("unchecked")
    static int chestFor(int chest, Object holder) {
        try {
            if (disabled || !(holder instanceof Holder<?> h)) {
                return -1;
            }
            Api a = api();
            if (a == null) {
                return -1;
            }
            ItemContainerBlock container = ((Holder<ChunkStore>) h).getComponent(ItemContainerBlock.getComponentType());
            BlockType type = BlockType.getAssetMap().getAsset(chest);
            if (container == null || type == null) {
                return -1;
            }
            Object config = a.config().invoke(a.get().invoke(null));
            return Boolean.TRUE.equals(a.canConvert().invoke(config, type, container)) ? a.block() : -1;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return -1;
        }
    }

    /**
     * Replaces the item container of the holder (already given its drop list) by the Lootr component, as Lootr does. False when the
     * holder has no container, or when the conversion failed (Lootr is then disabled for the rest of the run).
     */
    @SuppressWarnings("unchecked")
    static boolean convert(Holder<ChunkStore> holder, String originalBlock) {
        try {
            Api a = disabled ? null : api();
            if (a == null || holder == null) {
                return false;
            }
            ItemContainerBlock container = holder.getComponent(ItemContainerBlock.getComponentType());
            if (container == null) {
                return false;
            }
            Component<ChunkStore> loot = (Component<ChunkStore>) a.from().invoke(null, originalBlock, container);
            holder.removeComponent(ItemContainerBlock.getComponentType());
            holder.addComponent(a.lootType(), loot);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disabled = true;
            LOGGER.at(Level.WARNING).withCause(e).log("Lootr chest conversion failed, generated chests stay shared from now on");
            Telemetry.error("lootr", e, null, "convert");
            return false;
        }
    }

    private static Api api() {
        if (!resolved) {
            synchronized (LOCK) {
                if (!resolved) {
                    api = resolve();
                    resolved = true;
                }
            }
        }
        return api;
    }

    @SuppressWarnings("unchecked")
    private static Api resolve() {
        try {
            int block = BlockType.getAssetMap().getIndex(LOOT_CHEST);
            if (block < 0) {
                return null;
            }
            PluginBase plugin = PluginManager.get().getPlugin(new PluginIdentifier("Lootr", "Lootr"));
            if (plugin == null) {
                return null;
            }
            ClassLoader loader = plugin.getClass().getClassLoader();
            Class<?> loot = Class.forName("noobanidus.mods.lootr.block.ItemLootContainerBlock", true, loader);
            Class<?> main = Class.forName("noobanidus.mods.lootr.LootrPlugin", true, loader);
            Method typeOf = loot.getMethod("getLootComponentType");
            Method from = loot.getMethod("fromItemContainerBlock", String.class, ItemContainerBlock.class);
            Method get = main.getMethod("get");
            Method config = main.getMethod("getConfig");
            Method canConvert = config.getReturnType().getMethod("canBeConverted", BlockType.class, ItemContainerBlock.class);
            ComponentType<ChunkStore, Component<ChunkStore>> type = (ComponentType<ChunkStore, Component<ChunkStore>>) typeOf.invoke(null);
            if (type == null) {
                throw new IllegalStateException("Lootr has no loot chest component type");
            }
            BlockType sample = BlockType.getAssetMap().getAsset(SAMPLE_CHEST);
            Holder<ChunkStore> sampleHolder = sample == null ? null : sample.getBlockEntity();
            ItemContainerBlock sampleContainer = sampleHolder == null ? null : sampleHolder.getComponent(ItemContainerBlock.getComponentType());
            if (sampleContainer != null) {
                Object result = from.invoke(null, SAMPLE_CHEST, new ItemContainerBlock(sampleContainer));
                if (!type.getTypeClass().isInstance(result)) {
                    throw new IllegalStateException("Lootr built an unexpected component");
                }
            }
            LOGGER.at(Level.INFO).log("Lootr found: chests given a drop list become per-player loot chests");
            return new Api(block, type, from, get, config, canConvert);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Lootr is present but cannot be used (%s), generated chests stay shared", e.toString());
            Telemetry.error("lootr", e, null, "resolve");
            return null;
        }
    }
}
