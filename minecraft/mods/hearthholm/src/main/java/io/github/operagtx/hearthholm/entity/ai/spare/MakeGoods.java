package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Recipes.Option;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.CraftAtStation;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

/**
 * Wave P1: §2 idle fallback — craftsmen craft trade goods up to {@link Balance#GOODS_CAP}
 * ONLY while keeping at least the configured raw reserve untouched in the warehouse.
 */
public final class MakeGoods {
    private record Rule(Item output, Predicate<ItemStack> reserveMatch, int reserve) {}

    /** Goods made today per settlement and workshop ({@code settlementId/kind} -> day, count); a day cap keeps marks from flooding. */
    private static final Map<String, long[]> MADE_TODAY = new HashMap<>();

    private MakeGoods() {}

    public static void reset() {
        MADE_TODAY.clear();
    }

    private static long[] today(ServerLevel level, Settlement st, Workshop kind) {
        long day = io.github.operagtx.hearthholm.settlement.SettlementService.day(level);
        long[] rec = MADE_TODAY.computeIfAbsent(st.id + "/" + kind.name(), k -> new long[]{day, 0});
        if (rec[0] != day) { rec[0] = day; rec[1] = 0; }
        return rec;
    }

    private static @Nullable Rule ruleFor(Workshop kind) {
        return switch (kind) {
            case CARPENTRY -> new Rule(ModItems.CARPENTRY_GOODS, st -> st.is(ItemTags.PLANKS), Balance.GOODS_MIN_PLANKS);
            case MASONRY -> new Rule(ModItems.MASONRY_GOODS, st -> st.is(ItemTags.STONE_CRAFTING_MATERIALS), Balance.GOODS_MIN_STONE);
            case SMITHY -> new Rule(ModItems.SMITHY_GOODS, st -> st.is(Items.IRON_INGOT), Balance.GOODS_MIN_IRON);
            case WEAVING -> new Rule(ModItems.WEAVING_GOODS, st -> st.is(ItemTags.WOOL), Balance.GOODS_MIN_WOOL);
            case TAILORING -> new Rule(ModItems.TAILORING_GOODS, st -> st.is(ModItems.CLOTH), Balance.GOODS_MIN_CLOTH);
            default -> null;
        };
    }

    public static @Nullable Task next(SettlerEntity s, Workshop kind, BlockPos station, @Nullable BuildingRecord shop) {
        Rule rule = ruleFor(kind);
        Settlement st = s.settlement();
        if (rule == null || rule.output() == null || st == null || shop == null || !(s.level() instanceof ServerLevel level)) {
            return null;
        }
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        Map<Item, Integer> fullStock = CraftPlanner.stock(storage);
        int haveGoods = fullStock.getOrDefault(rule.output(), 0);
        if (haveGoods >= Balance.GOODS_CAP) return null;
        long[] made = today(level, st, kind);
        int dayRoom = Balance.GOODS_PER_DAY - (int) made[1];
        if (dayRoom <= 0) return null;

        Map<Item, Integer> surplusStock = withholdReserve(fullStock, rule.reserveMatch(), rule.reserve());
        if (surplusStock == null) return null;

        List<Option> opts = Recipes.usable(level, rule.output(), kind, CraftPlanner.heat(kind, shop));
        if (opts.isEmpty()) return null;

        Option opt = opts.getFirst();
        int perBatch = Math.max(1, opt.output().getCount());
        int wantBatches = Math.min(4, (Math.min(Balance.GOODS_CAP - haveGoods, dayRoom) + perBatch - 1) / perBatch);
        Map<Item, Integer> take = new HashMap<>();
        int batches = CraftPlanner.batches(opt, surplusStock, wantBatches, take);
        if (batches <= 0 || take.isEmpty()) return null;

        Item first = take.keySet().iterator().next();
        BlockPos chest = SpareTime.findWith(level, st.storagePositions(), s.blockPosition(), stack -> stack.is(first));
        if (chest == null) return null;

        made[1] += (long) batches * perBatch;
        s.setStatus("making_goods", opt.output().getHoverName());
        Task fetch = new ContainerTrip(chest, (who, c) -> takeExact(level, st, who, take));
        Task craft = new CraftAtStation(station, kind, opt, batches);
        return new Sequence(fetch, craft);
    }

    private static @Nullable Map<Item, Integer> withholdReserve(Map<Item, Integer> stock,
                                                                Predicate<ItemStack> reserveMatch, int reserve) {
        int totalMatching = 0;
        List<Item> matchingKeys = new ArrayList<>();
        for (Map.Entry<Item, Integer> e : stock.entrySet()) {
            if (e.getValue() > 0 && reserveMatch.test(new ItemStack(e.getKey()))) {
                totalMatching += e.getValue();
                matchingKeys.add(e.getKey());
            }
        }
        if (totalMatching <= reserve) return null;

        Map<Item, Integer> adjusted = new HashMap<>(stock);
        matchingKeys.sort((a, b) -> Integer.compare(adjusted.getOrDefault(b, 0), adjusted.getOrDefault(a, 0)));
        int rem = reserve;
        for (Item item : matchingKeys) {
            if (rem <= 0) break;
            int have = adjusted.getOrDefault(item, 0);
            int hold = Math.min(rem, have);
            adjusted.put(item, have - hold);
            rem -= hold;
        }
        return adjusted;
    }

    private static void takeExact(ServerLevel level, Settlement st, SettlerEntity who, Map<Item, Integer> take) {
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        for (Map.Entry<Item, Integer> e : take.entrySet()) {
            int left = e.getValue();
            while (left > 0 && who.freeSlots() > 0) {
                ItemStack got = Storage.take(storage, stack -> stack.is(e.getKey()) && !stack.isDamaged(),
                        Math.min(left, e.getKey().getDefaultMaxStackSize()));
                if (got.isEmpty()) break;
                left -= got.getCount();
                who.store(got);
            }
        }
    }
}
