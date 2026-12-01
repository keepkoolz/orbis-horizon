package com.keepkoolz.orbishorizon.api;

import org.joml.Vector3i;

import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * What differs between two pastes of the same building prefab. Cells are in the paste frame of the prefab (the anchor of the prefab
 * removed, before the rotation). Applied by {@link Buildings#paste} after the wood and the stone of the place.
 *
 * @param rename maps a block id as the place look left it to the id it becomes, or returns it unchanged; null leaves every block. It
 *        works on the result of the look, so a block that the look renamed is renamed again only when this function still knows its
 *        new name (the look picks the wood species, this picks among the variants that keep it). An id that does not exist is not written.
 * @param cells the blocks that are replaced at one cell by the id of the value (paintings and trophies). The rotation of the cell stays.
 * @param dropped the cells that are emptied: every cell of a decor block, the filler cells of a multi-cell block included
 * @param droplists the container cells (a chest that holds an inventory in the prefab) that are given a drop list: the id of the value is
 *        set as the droplist of the block component of the cell, which the game rolls once when the container is added to the world (see
 *        the Stash module of the game) and then clears. A cell without block components in the prefab is left alone.
 * @param kept the cells that rename never touches: they keep the id the look left there (the interior floors and stairs of a building
 *        whose roof turns to stone stay wood)
 * @param skipped the cells that are not pasted at all: the world keeps what it has there (the ground-layer cells of a round central piece
 *        outside its paving disc)
 */
public record BuildingVariation(UnaryOperator<String> rename, Map<Vector3i, String> cells, Set<Vector3i> dropped, Map<Vector3i, String> droplists,
                                Set<Vector3i> kept, Set<Vector3i> skipped) {
    /** The prefab as it is. */
    public static final BuildingVariation NONE = new BuildingVariation(null, Map.of(), Set.of());

    public BuildingVariation {
        cells = cells == null ? Map.of() : Map.copyOf(cells);
        dropped = dropped == null ? Set.of() : Set.copyOf(dropped);
        droplists = droplists == null ? Map.of() : Map.copyOf(droplists);
        kept = kept == null ? Set.of() : Set.copyOf(kept);
        skipped = skipped == null ? Set.of() : Set.copyOf(skipped);
    }

    public BuildingVariation(UnaryOperator<String> rename, Map<Vector3i, String> cells, Set<Vector3i> dropped, Map<Vector3i, String> droplists,
                             Set<Vector3i> kept) {
        this(rename, cells, dropped, droplists, kept, Set.of());
    }

    /** The same variation with these cells left out of the paste. */
    public BuildingVariation skipping(Set<Vector3i> cells) {
        if (cells == null || cells.isEmpty()) {
            return this;
        }
        return new BuildingVariation(rename, this.cells, dropped, droplists, kept, cells);
    }

    public BuildingVariation(UnaryOperator<String> rename, Map<Vector3i, String> cells, Set<Vector3i> dropped, Map<Vector3i, String> droplists) {
        this(rename, cells, dropped, droplists, Set.of());
    }

    public BuildingVariation(UnaryOperator<String> rename, Map<Vector3i, String> cells, Set<Vector3i> dropped) {
        this(rename, cells, dropped, Map.of());
    }

    /** True when the variation changes nothing. */
    public boolean isNone() {
        return rename == null && cells.isEmpty() && dropped.isEmpty() && droplists.isEmpty() && skipped.isEmpty();
    }

    /** The id a block takes after the swap, given the id the biome look left in its cell (the same id when nothing applies). */
    public String swapped(String afterLook) {
        if (rename == null || afterLook == null) {
            return afterLook;
        }
        String out = rename.apply(afterLook);
        return out == null ? afterLook : out;
    }

    /** The id a block takes at one cell (paste frame): the id the look left when the cell is kept, else {@link #swapped}. */
    public String swappedAt(Vector3i cell, String afterLook) {
        return kept.contains(cell) ? afterLook : swapped(afterLook);
    }
}
