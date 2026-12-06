package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.util.FastRandom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferCall;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** The game side of the mod's own paste: reading a prefab buffer the way the game's paste does, and writing the cells into the world. */
final class WorldPaste {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Block write flag: no particles (the game's paste writes with 0 and spawns particles for every block). */
    static final int SETTINGS = 4;

    private WorldPaste() {
    }

    /** The block types of the game. */
    static final PastePlan.Blocks BLOCKS = new PastePlan.Blocks() {
        @Override
        public int id(String name) {
            return name == null ? -1 : BlockType.getAssetMap().getIndex(name);
        }

        @Override
        public String name(int id) {
            BlockType t = BlockType.getAssetMap().getAsset(id);
            return t == null ? null : t.getId();
        }

        @Override
        public boolean attached(int id) {
            BlockType t = BlockType.getAssetMap().getAsset(id);
            return t != null && t.hasSupport();
        }

        @Override
        public int lootChest(int chest, Object holder) {
            return LootrCompat.chestFor(chest, holder);
        }
    };

    /**
     * The cells of a prefab buffer for a paste rotation, as the game's paste receives them from the buffer (positions turned by the
     * rotation, rotation index composed, filler turned, fluid, support value, components). The seed draws the blocks that have a chance.
     * Never touches the world.
     */
    static List<PastePlan.Raw> capture(IPrefabBuffer buffer, Rotation rotation, long seed) {
        List<PastePlan.Raw> out = new ArrayList<>(Math.max(16, buffer.getColumnCount() * 4));
        PrefabBufferCall call = new PrefabBufferCall(new FastRandom(seed), PrefabRotation.fromRotation(rotation));
        buffer.forEach(IPrefabBuffer.iterateAllColumns(),
                (x, y, z, block, holder, support, rot, filler, c, fluid, level) ->
                        out.add(new PastePlan.Raw(x, y, z, block, rot, filler, support, fluid, level, holder)),
                (a, b, entities, c) -> { },
                (a, b, c, path, d, e, f, weights, rotation2, call2) -> { },
                call);
        return out;
    }

    /** Writes plan entries into a world, relative to an origin. World thread. The section references live for one slice only. */
    static final class Sink implements PasteJob.Sink {
        private final World world;
        private final ChunkStore chunks;
        private final Store<ChunkStore> store;
        private final int ox;
        private final int oy;
        private final int oz;
        private final Map<Long, Sec> sections = new HashMap<>();
        private final Map<Integer, BlockType> types = new HashMap<>();
        private boolean failed;

        Sink(World world, int ox, int oy, int oz) {
            this.world = world;
            this.chunks = world.getChunkStore();
            this.store = chunks.getStore();
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
        }

        private record Sec(Ref<ChunkStore> ref, ChunkSection section, BlockSection blocks, BlockComponentSection components,
                           HeightmapColumn heightmap, FluidSection fluids) {
        }

        @Override
        public void beginSlice() {
            sections.clear();
        }

        private Sec section(int x, int y, int z) {
            long k = ((long) ChunkUtil.chunkCoordinate(x) << 42) ^ ((long) ChunkUtil.chunkCoordinate(y) << 21) ^ ChunkUtil.chunkCoordinate(z);
            Sec s = sections.get(k);
            if (s != null) {
                return s;
            }
            Ref<ChunkStore> ref = chunks.getChunkSectionReferenceAtBlock(x, y, z);
            if (ref == null || !ref.isValid()) {
                return null;
            }
            ChunkSection cs = store.getComponent(ref, ChunkSection.getComponentType());
            BlockSection bs = store.getComponent(ref, BlockSection.getComponentType());
            if (cs == null || bs == null) {
                return null;
            }
            HeightmapColumn hm = store.getComponent(cs.getChunkColumnReference(), HeightmapColumn.getComponentType());
            BlockComponentSection bcs = store.getComponent(ref, BlockComponentSection.getComponentType());
            FluidSection fs = store.ensureAndGetComponent(ref, FluidSection.getComponentType());
            s = new Sec(ref, cs, bs, bcs, hm, fs);
            sections.put(k, s);
            return s;
        }

        private BlockType type(int id) {
            return types.computeIfAbsent(id, i -> BlockType.getAssetMap().getAsset(i));
        }

        @SuppressWarnings("unchecked")
        @Override
        public PasteJob.Result write(PastePlan.Entry e) {
            int x = ox + e.x();
            int y = oy + e.y();
            int z = oz + e.z();
            if (BalloonManager.outOfHeight(y)) {
                return PasteJob.Result.SKIPPED;
            }
            try {
                if (e.lootOf() >= 0 && e.block() == PastePlan.EMPTY_ID && !LootrCompat.available()) {
                    // a freed cell of a large chest that is written as the game's chest after all: the chest writes its own cells
                    return PasteJob.Result.SKIPPED;
                }
                Sec s = section(x, y, z);
                if (s == null) {
                    return PasteJob.Result.UNLOADED;
                }
                // the fluid first, as the game's paste does: the cells of a building are cleared of water
                if (e.fluid() != 0 || e.level() != 0 || s.fluids().getFluidId(x, y, z) != 0) {
                    s.fluids().setFluid(x, y, z, e.fluid(), (byte) e.level());
                }
                Holder<ChunkStore> holder = null;
                int blockId = e.block();
                if (e.holder() != null && s.components() != null) {
                    holder = ((Holder<ChunkStore>) e.holder()).clone();
                    if (e.droplist() != null) {
                        // the game rolls this list once when the container enters the world (Stash module), fills a few slots, then clears it
                        ItemContainerBlock container = holder.getComponent(ItemContainerBlock.getComponentType());
                        if (container != null) {
                            container.setDroplist(e.droplist());
                        }
                    }
                    if (e.lootOf() >= 0 && e.block() != PastePlan.EMPTY_ID) {
                        // the chest becomes a Lootr loot chest, or stays the game's chest when the conversion fails
                        BlockType original = type(e.lootOf());
                        if (original == null || !LootrCompat.convert(holder, original.getId())) {
                            blockId = e.lootOf();
                        }
                    }
                }
                if (holder == null && e.lootOf() >= 0 && e.block() != PastePlan.EMPTY_ID) {
                    // no components can be written here: a loot chest would keep its defaults (no list), so the game's chest is written
                    blockId = e.lootOf();
                }
                BlockType type = type(blockId);
                if (type == null) {
                    return PasteJob.Result.SKIPPED;
                }
                if (e.writesBlock()) {
                    BlockOperations.setBlock(chunks, s.ref(), s.section(), s.blocks(), s.components(), s.heightmap(), x, y, z, blockId, type,
                            e.rotation(), 0, SETTINGS);
                    if (e.support() != 0) {
                        BlockPhysics.setSupportValue(store, s.ref(), x, y, z, e.support());
                    }
                }
                if (holder != null) {
                    BlockEntity.setBlockEntity(store, s.ref(), s.components(), x, y, z, type, e.rotation(), holder);
                }
                return PasteJob.Result.WRITTEN;
            } catch (RuntimeException | LinkageError ex) {
                if (!failed) {
                    failed = true;
                    LOGGER.at(Level.WARNING).withCause(ex).log("Paste cell not written at (%d, %d, %d)", x, y, z);
                    Telemetry.error("deploy", ex, null, "paste.cell");
                }
                return PasteJob.Result.SKIPPED;
            }
        }
    }
}
