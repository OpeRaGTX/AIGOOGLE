package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Recipes.Option;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.spare.SpareTime;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.CraftAtStation;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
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
 * Wave C1: The Weaver (Ткач). Works at the loom_station inside a valid WEAVING room, turning any
 * {@code #minecraft:wool} (3 wool -> 2 cloth) via the standard {@link Recipes}/{@link CraftPlanner}
 * pipeline until warehouse cloth reaches {@link Balance#WEAVER_STOCK_CAP}. Higher levels weave faster
 * through {@link SettlerEntity#workSpeed()} inside {@link CraftAtStation}.
 */
public final class WeaverJob extends BaseJob {
    private @Nullable Option pendingOption;
    private @Nullable Map<Item, Integer> pendingTake;
    private int pendingBatches;
    private boolean fetched;
    private long nextPlan;

    public WeaverJob(SettlerEntity settler) {
        super(settler);
    }

    private @Nullable BlockPos station(@Nullable BuildingRecord shop) {
        if (shop == null) return null;
        BlockPos best = null;
        for (BlockPos p : shop.stations()) {
            if (!(settler.level().getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.WorkshopBlock wb)
                    || wb.kind() != Workshop.WEAVING) {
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

        BuildingRecord shop = CraftPlanner.workshop(st, Workshop.WEAVING);
        BlockPos station = station(shop);
        if (station == null) {
            clearPlan();
            s.setStatus("need_workshop", Workshop.WEAVING.label());
            return hasCargo() ? deposit() : new Wait(200);
        }

        if (fetched && pendingOption != null) {
            int ready = CraftPlanner.batches(pendingOption, CraftPlanner.stock(s.inventory().getItems()),
                    pendingBatches, new HashMap<>());
            Option opt = pendingOption;
            clearPlan();
            if (ready <= 0) return new Wait(20);
            s.setStatus("crafting", opt.output().getHoverName(), 0, ready);
            return new CraftAtStation(station, Workshop.WEAVING, opt, ready);
        }

        clearPlan();
        if (hasCargo()) return deposit();

        long now = level.getGameTime();
        if (now < nextPlan) return new Wait(20);

        List<Container> storage = Storage.resolve(level, st.storagePositions());
        Map<Item, Integer> stock = CraftPlanner.stock(storage);
        int cap = Math.max(Balance.WEAVER_STOCK_CAP, st.residents.size() * 10);
        int haveCloth = stock.getOrDefault(ModItems.CLOTH, 0);
        if (haveCloth >= cap) {
            return spareOrIdle(s, station, shop, now);
        }

        List<Option> opts = Recipes.usable(level, ModItems.CLOTH, Workshop.WEAVING, false);
        if (opts.isEmpty()) {
            return spareOrIdle(s, station, shop, now);
        }

        Option opt = opts.getFirst();
        int perBatch = Math.max(1, opt.output().getCount());
        int wantBatches = Math.min(4, (cap - haveCloth + perBatch - 1) / perBatch);
        Map<Item, Integer> take = new HashMap<>();
        int batches = CraftPlanner.batches(opt, stock, wantBatches, take);
        if (batches <= 0 || take.isEmpty()) {
            nextPlan = now + 80;
            return SpareTime.whileLacking(s, Workshop.WEAVING, station, shop,
                    () -> s.setStatus("lacks", opt.output().getHoverName(), CraftPlanner.lacking(opt, stock)));
        }

        Item first = take.keySet().iterator().next();
        BlockPos chest = findWith(storage(), stack -> stack.is(first));
        if (chest == null) return new Wait(40);

        pendingOption = opt;
        pendingTake = take;
        pendingBatches = batches;
        s.setStatus("fetching_ingredients", opt.output().getHoverName());
        return new ContainerTrip(chest, (who, c) -> {
            takeAll(level, st, pendingTake != null ? pendingTake : take);
            fetched = true;
        });
    }

    private Task spareOrIdle(SettlerEntity s, BlockPos station, @Nullable BuildingRecord shop, long now) {
        Task spare = SpareTime.next(s, Workshop.WEAVING, station, shop);
        if (spare != null) {
            nextPlan = now + 20;
            // a plain rest keeps "cloth woven" visible instead of "resting" (same as TailorJob, C1 fix)
            if (spare instanceof io.github.operagtx.hearthholm.entity.ai.spare.SpareRest.Rest) s.setStatus("weaver_idle");
            return spare;
        }
        nextPlan = now + 40;
        s.setStatus("weaver_idle");
        return new Wait(40);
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
