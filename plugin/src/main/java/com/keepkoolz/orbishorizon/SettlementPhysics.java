package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * What the world generation asks of the game once a settlement is built: the block physics of the plants of the chunks it covers (the
 * idea of the game command /chunk forcetick, narrowed to the blocks that can lose their support) so that tree pieces nothing holds break, and the clean-up of the items they drop. Both run on the world thread and
 * never throw.
 */
final class SettlementPhysics {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    
    private SettlementPhysics() {
    }

    /**
     * Marks as ticking the blocks of one section that can lose their support (the plants: leaves, bracket fungi, vines, moss, fruit),
     * and only them: the game ticks each marked block once, a block nothing holds breaks and drops its item, the others are ignored.
     * Marking the whole section (the command /chunk forcetick) costs the game a pass over 32 768 blocks per section in one tick.
     * Work stops at deadlineNanos (System.nanoTime) and resumes from state: state[0] is the last block index handled (start at -1),
     * state[1] becomes 1 once the section is finished (also for a section that is not loaded or holds no plant). Returns the blocks
     * marked by this call. World thread, never throws.
     */
    static int markTickingSection(ChunkStore store, int chunkX, int chunkY, int chunkZ, int[] state, long deadlineNanos) {
        int marked = 0;
        try {
            Ref<ChunkStore> ref = store.getChunkSectionReference(chunkX, chunkY, chunkZ);
            if (ref == null || !ref.isValid()) {
                state[1] = 1;
                return 0;
            }
            Store<ChunkStore> chunks = store.getStore();
            BlockSection blocks = chunks.getComponent(ref, BlockSection.getComponentType());
            ChunkSection section = chunks.getComponent(ref, ChunkSection.getComponentType());
            if (blocks == null || section == null || blocks.isSolidAir()) {
                state[1] = 1;
                return 0;
            }
            IntList plants = new IntArrayList();
            blocks.forEachValue(id -> {
                if (isPlant(id)) {
                    plants.add(id);
                }
            });
            if (plants.isEmpty()) {
                state[1] = 1;
                return 0;
            }
            IntList found = new IntArrayList();
            blocks.find(plants, (java.util.function.IntConsumer) found::add);
            found.sort(null);
            boolean changed = false;
            int done = 0;
            for (int k = 0; k < found.size(); k++) {
                int index = found.getInt(k);
                if (index <= state[0]) {
                    continue;
                }
                changed |= blocks.setTicking(index, true);
                state[0] = index;
                marked++;
                if ((++done & 63) == 0 && System.nanoTime() >= deadlineNanos && k + 1 < found.size()) {
                    if (changed) {
                        section.markNeedsSaving();
                    }
                    return marked;
                }
            }
            if (changed) {
                section.markNeedsSaving();
            }
            state[1] = 1;
        } catch (RuntimeException | LinkageError ex) {
            state[1] = 1;
            LOGGER.at(Level.WARNING).withCause(ex).log("Settlement physics: section (%d, %d, %d) not ticked", chunkX, chunkY, chunkZ);
        }
        return marked;
    }

    /** True for the blocks that hold on to something: the plants, grass left out (it sits on the ground the settlement levelled). */
    private static boolean isPlant(int id) {
        BlockType type = BlockType.getAssetMap().getAsset(id);
        String key = type == null ? null : type.getId();
        return key != null && key.startsWith("Plant_") && !key.startsWith("Plant_Grass");
    }

    /** Removes the item entities in the box, and only them (the query asks for the item component). */
    static int removeDroppedItems(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        AtomicInteger removed = new AtomicInteger();
        try {
            Store<EntityStore> store = world.getEntityStore().getStore();
            store.forEachChunk(Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType()), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    TransformComponent t = chunk.getComponent(i, TransformComponent.getComponentType());
                    if (t == null) {
                        continue;
                    }
                    var p = t.getPosition();
                    if (p.x() >= minX && p.x() < maxX + 1 && p.y() >= minY && p.y() < maxY + 1 && p.z() >= minZ && p.z() < maxZ + 1) {
                        buffer.tryRemoveEntity(chunk.getReferenceTo(i), RemoveReason.REMOVE);
                        removed.incrementAndGet();
                    }
                }
            });
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.at(Level.WARNING).withCause(ex).log("Settlement physics: dropped items not removed");
        }
        return removed.get();
    }
}
