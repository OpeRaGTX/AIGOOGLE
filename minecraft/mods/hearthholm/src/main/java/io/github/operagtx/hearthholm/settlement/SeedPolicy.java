package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.core.Balance;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Set;

/**
 * Wave S1: how many seeds / farm crops the settlement keeps in its warehouse. Seeds are only a means to sow the next crop, so the warehouse holds at most
 * {@link Balance#SEED_STORAGE_CAP} per seed type; food crops have higher caps ({@link Balance#ROOT_CROP_STORAGE_CAP} for carrots and potatoes,
 * {@link Balance#WHEAT_STORAGE_CAP} for wheat); the farmer composts (seeds) or leaves what does not fit instead of filling chest after chest.
 */
public final class SeedPolicy {
    private static final Set<Item> SEEDS = Set.of(Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS, Items.PUMPKIN_SEEDS, Items.MELON_SEEDS,
            Items.TORCHFLOWER_SEEDS, Items.PITCHER_POD);
    private static final Set<Item> ROOTS = Set.of(Items.CARROT, Items.POTATO);

    private SeedPolicy() {}

    /** Seeds that can be composted into bone meal. */
    public static boolean isSeed(Item item) { return SEEDS.contains(item); }

    public static boolean isRoot(Item item) { return ROOTS.contains(item); }

    /** The wheat crop item (not the seeds). */
    public static boolean isWheat(Item item) { return item == Items.WHEAT; }

    /** Wave P1: tree saplings capped in warehouse at {@link Balance#SAPLING_STORAGE_CAP} per species. */
    public static boolean isSapling(Item item) { return item.builtInRegistryHolder().is(ItemTags.SAPLINGS); }

    /** Items the cap applies to. */
    public static boolean isCapped(Item item) { return isSeed(item) || isRoot(item) || isWheat(item) || isSapling(item); }

    public static Set<Item> seeds() { return SEEDS; }

    public static Set<Item> roots() { return ROOTS; }

    /** Warehouse cap of {@code item}; {@link Integer#MAX_VALUE} for everything the cap does not apply to. */
    public static int cap(Item item) {
        if (isSeed(item)) return Balance.SEED_STORAGE_CAP;
        if (isRoot(item)) return Balance.ROOT_CROP_STORAGE_CAP;
        if (isWheat(item)) return Balance.WHEAT_STORAGE_CAP;
        if (isSapling(item)) return Balance.SAPLING_STORAGE_CAP;
        return Integer.MAX_VALUE;
    }

    /** Wave R3: some forest stake of the town burns surplus logs into charcoal (its log limit is set), so saplings are fuel. */
    public static boolean charcoal(ServerLevel level, Settlement st) {
        for (Settlement.SiteRecord r : st.sitesOf(io.github.operagtx.hearthholm.worksite.WorkSiteTypes.FOREST_ID)) {
            if (level.isLoaded(r.pos()) && level.getBlockEntity(r.pos()) instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity w
                    && w.option("log_limit") > 0) return true;
        }
        return false;
    }

    /** How many of {@code item} the settlement's warehouse chests hold right now. */
    public static int stored(ServerLevel level, Settlement st, Item item) {
        int n = 0;
        for (BlockPos p : StoragePlanner.uniqueWarehousePositions(st)) {
            if (level.isLoaded(p) && level.getBlockEntity(p) instanceof Container c) n += Storage.count(List.of(c), s -> s.is(item));
        }
        return n;
    }

    /** How many more of {@code item} may still be deposited into the warehouse (0 once the cap is reached). */
    public static int room(ServerLevel level, Settlement st, Item item) {
        if (isSapling(item) && charcoal(level, st)) return Integer.MAX_VALUE;   // wave R3: every sapling is charcoal fuel
        int cap = cap(item);
        return cap == Integer.MAX_VALUE ? Integer.MAX_VALUE : Math.max(0, cap - stored(level, st, item));
    }
}
