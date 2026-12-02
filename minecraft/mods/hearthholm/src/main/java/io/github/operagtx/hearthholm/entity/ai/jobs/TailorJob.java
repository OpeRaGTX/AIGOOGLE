package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Recipes.Option;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.spare.MendClothes;
import io.github.operagtx.hearthholm.entity.ai.spare.SpareTime;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.CraftAtStation;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Clothing;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Wave C1: The Tailor (Портной). Works at the tailor_table inside a valid TAILORING room, sewing
 * warm coats (5 cloth + 1 leather) and wool hats (3 cloth) via {@link Recipes}/{@link CraftPlanner} until
 * warehouse stock reaches {@code residentsWithoutGarment + TAILOR_STOCK_SPARE}, then idles.
 */
public final class TailorJob extends BaseJob {
    private @Nullable Option pendingOption;
    private @Nullable Map<Item, Integer> pendingTake;
    private int pendingBatches;
    private boolean fetched;
    private long nextPlan;

    public TailorJob(SettlerEntity settler) {
        super(settler);
    }

    private @Nullable BlockPos station(@Nullable BuildingRecord shop) {
        if (shop == null) return null;
        BlockPos best = null;
        for (BlockPos p : shop.stations()) {
            if (!(settler.level().getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.WorkshopBlock wb)
                    || wb.kind() != Workshop.TAILORING) {
                continue;
            }
            if (best == null || p.distSqr(settler.blockPosition()) < best.distSqr(settler.blockPosition())) best = p;
        }
        return best;
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel level)) return new Wait(100);

        BuildingRecord shop = CraftPlanner.workshop(st, Workshop.TAILORING);
        BlockPos station = station(shop);
        if (station == null) {
            clearPlan();
            s.setStatus("need_workshop", Workshop.TAILORING.label());
            return hasCargo() ? deposit() : new Wait(200);
        }

        if (fetched && pendingOption != null) {
            int ready = CraftPlanner.batches(pendingOption, CraftPlanner.stock(s.inventory().getItems()),
                    pendingBatches, new HashMap<>());
            Option opt = pendingOption;
            clearPlan();
            if (ready <= 0) return new Wait(20);
            s.setStatus("crafting", opt.output().getHoverName(), 0, ready);
            return new CraftAtStation(station, Workshop.TAILORING, opt, ready);
        }

        clearPlan();
        if (hasCargo()) return deposit();

        if (Seasons.season(level) == Seasons.Season.WINTER) {
            Task mend = MendClothes.next(s);
            if (mend != null) return mend;
        }

        long now = level.getGameTime();
        if (now < nextPlan) return new Wait(20);

        List<Container> storage = Storage.resolve(level, st.storagePositions());
        Map<Item, Integer> stock = CraftPlanner.stock(storage);

        int coatTarget = Clothing.tailorCoatTarget(level, st);
        int hatTarget = Clothing.tailorHatTarget(level, st);
        int coatsHave = stock.getOrDefault(ModItems.WARM_COAT, 0);
        int hatsHave = stock.getOrDefault(ModItems.WOOL_HAT, 0);

        if (coatsHave >= coatTarget && hatsHave >= hatTarget) {
            return spareOrIdle(s, station, shop, now);
        }

        // Try coats first if needed; if lacking leather, fall back to hats so cloth isn't wasted idling
        if (coatsHave < coatTarget) {
            Task t = tryPlan(level, st, station, ModItems.WARM_COAT, coatTarget - coatsHave, stock);
            if (t != null) return t;
        }
        if (hatsHave < hatTarget) {
            Task t = tryPlan(level, st, station, ModItems.WOOL_HAT, hatTarget - hatsHave, stock);
            if (t != null) return t;
        }

        nextPlan = now + 80;
        Item lackingItem = coatsHave < coatTarget ? ModItems.WARM_COAT : ModItems.WOOL_HAT;
        List<Option> lackOpts = Recipes.usable(level, lackingItem, Workshop.TAILORING, false);
        return SpareTime.whileLacking(s, Workshop.TAILORING, station, shop, () -> {
            if (!lackOpts.isEmpty()) s.setStatus("lacks", lackOpts.getFirst().output().getHoverName(), CraftPlanner.lacking(lackOpts.getFirst(), stock));
        });
    }

    private Task spareOrIdle(SettlerEntity s, BlockPos station, @Nullable BuildingRecord shop, long now) {
        Task spare = SpareTime.next(s, Workshop.TAILORING, station, shop);
        if (spare != null) {
            nextPlan = now + 20;
            // a plain rest keeps "clothing sewn" visible instead of "resting" (like SpareTime.whileLacking keeps "lacks X")
            if (spare instanceof io.github.operagtx.hearthholm.entity.ai.spare.SpareRest.Rest) s.setStatus("tailor_idle");
            return spare;
        }
        nextPlan = now + 40;
        s.setStatus("tailor_idle");
        return new Wait(40);
    }

    private @Nullable Task tryPlan(ServerLevel level, Settlement st, BlockPos station, Item item, int deficit,
                                   Map<Item, Integer> stock) {
        List<Option> opts = Recipes.usable(level, item, Workshop.TAILORING, false);
        if (opts.isEmpty()) return null;
        Option opt = opts.getFirst();
        int perBatch = Math.max(1, opt.output().getCount());
        int wantBatches = Math.min(4, (deficit + perBatch - 1) / perBatch);
        Map<Item, Integer> take = new HashMap<>();
        int batches = CraftPlanner.batches(opt, stock, wantBatches, take);
        if (batches <= 0 || take.isEmpty()) return null;

        Item first = take.keySet().iterator().next();
        BlockPos chest = findWith(storage(), stack -> stack.is(first));
        if (chest == null) return null;

        pendingOption = opt;
        pendingTake = take;
        pendingBatches = batches;
        settler.setStatus("fetching_ingredients", opt.output().getHoverName());
        return new ContainerTrip(chest, (who, c) -> {
            takeAll(level, st, pendingTake != null ? pendingTake : take);
            fetched = true;
        });
    }

    private void takeAll(ServerLevel level, Settlement st, Map<Item, Integer> take) {
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        for (Map.Entry<Item, Integer> e : take.entrySet()) {
            int left = e.getValue();
            while (left > 0 && settler.freeSlots() > 0) {
                ItemStack got = Storage.take(storage, stack -> stack.is(e.getKey()) && !stack.isDamaged(),
                        Math.min(left, e.getKey().getDefaultMaxStackSize()));
                if (got.isEmpty()) break;
                left -= got.getCount();
                settler.store(got);
            }
        }
    }

    private boolean hasCargo() {
        return settler.freeSlots() < settler.inventory().getContainerSize();
    }

    private Task deposit() {
        Task t = depositTrip(stack -> false);
        if (t == null) return new Wait(160);
        settler.setStatus("delivering_goods");
        return t;
    }

    private void clearPlan() {
        pendingOption = null;
        pendingTake = null;
        pendingBatches = 0;
        fetched = false;
    }

    @Override
    public void pause(SettlerEntity s) {
        if (!fetched) clearPlan();
    }

    @Override
    public void release(SettlerEntity s) {
        clearPlan();
    }
}
