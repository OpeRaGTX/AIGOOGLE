package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.crafting.Kilns;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.BurnAtSpot;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Wave R1: one settler's furnace round. Fetches input plus just enough fuel from the warehouse, loads the furnaces around a
 * centre (the smithy anvil, the forest stake), comes back to take the results out; with no furnace at all and {@code pit}
 * allowed it smelts slowly on the spot ({@link BurnAtSpot}). Plain state in memory: after a reload the settler simply carries
 * what it holds to the warehouse and starts over.
 */
final class KilnWork {
    /** A fuel source in the warehouse: what matches, and how many of it must stay there. */
    record FuelSource(Predicate<ItemStack> match, int keep) {}

    /** Fixed per job: furnace search box, whether blast furnaces count, what is smelted, status keys. */
    record Spec(int radius, int dy, boolean blast, Predicate<ItemStack> input, String stat) {}

    private long nextScan;
    private int pending;   // input items fetched for the furnaces and not yet loaded
    private boolean pitPending;
    private int collected;

    boolean busy() { return pending > 0 || pitPending; }

    /** Whether the next call will look at the furnaces and the warehouse (callers compute costly inputs only then). */
    boolean scanDue(long now) { return now >= nextScan; }

    /** Items taken out of furnaces since the last call (the lumberjack then carries its charcoal home). */
    int takeCollected() { int n = collected; collected = 0; return n; }

    /**
     * The next furnace step, or null when there is nothing to do now. {@code want} is how many input items the warehouse can
     * spare; {@code fuels} are tried in order both when fetching and when loading.
     */
    @Nullable Task next(BaseJob job, SettlerEntity s, Settlement st, BlockPos center, Spec spec, int want, List<FuelSource> fuels, boolean pit) {
        ServerLevel level = (ServerLevel) s.level();
        List<Predicate<ItemStack>> fuelOrder = new ArrayList<>();
        for (FuelSource f : fuels) fuelOrder.add(f.match());
        int inPockets = s.count(spec.input());
        if ((pending > 0 || pitPending) && inPockets <= 0) { pending = 0; pitPending = false; }
        List<BlockPos> kilns = Kilns.near(level, center, spec.radius(), spec.dy(), spec.blast());
        if (pitPending) {
            pitPending = false;
            if (kilns.isEmpty()) {
                s.setStatus("kiln_pit", firstInput(s, spec).getHoverName());
                return new BurnAtSpot(center, spec.input(), fuelOrder, Balance.KILN_PIT_TICKS, Math.min(inPockets, Balance.KILN_PIT_BATCH), "kiln_pit_progress", spec.stat());
            }
            pending = inPockets;
        }
        if (pending > 0) {
            ItemStack sample = firstInput(s, spec);
            for (BlockPos k : kilns) {
                if (Kilns.room(level, k, sample) <= 0) continue;
                s.setStatus("kiln_load", sample.getHoverName());
                return new ContainerTrip(k, (who, c) -> pending = Math.max(0, pending - Kilns.load(who, c, level, k, spec.input(), pending, fuelOrder)));
            }
            pending = 0;   // nowhere to put it: the leftovers go back with the next deposit
        }
        long now = level.getGameTime();
        if (now < nextScan) return null;
        nextScan = now + Balance.KILN_SCAN_TICKS;
        if (s.freeSlots() > 0) {
            for (BlockPos k : kilns) {
                if (!Kilns.ready(level, k, Balance.KILN_COLLECT_PILE)) continue;
                if (!(level.getBlockEntity(k) instanceof Container f)) continue;
                s.setStatus("kiln_collect", f.getItem(Kilns.OUT).getHoverName());
                nextScan = now;
                return new ContainerTrip(k, (who, c) -> {
                    int got = Kilns.collect(who, c).getCount();
                    collected += got;
                    st.count(spec.stat(), got);
                });
            }
        }
        if (want <= 0 || s.freeSlots() < 3) return null;
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        ItemStack sample = ItemStack.EMPTY;
        for (Container c : storage) {
            for (int i = 0; i < c.getContainerSize() && sample.isEmpty(); i++) {
                ItemStack it = c.getItem(i);
                if (!it.isEmpty() && spec.input().test(it)) sample = it.copyWithCount(1);
            }
        }
        if (sample.isEmpty()) return null;
        boolean usePit = kilns.isEmpty();
        if (usePit && !pit) return null;
        int room = 0;
        for (BlockPos k : kilns) room += Kilns.room(level, k, sample);
        int n = Math.min(want, usePit ? Balance.KILN_PIT_BATCH : Math.min(room, Balance.KILN_FETCH_MAX));
        if (n <= 0) return null;
        int fuelUnits = 0;
        for (FuelSource f : fuels) {
            int spare = Math.max(0, Storage.count(storage, f.match()) - f.keep());
            if (f.match().test(sample)) spare = Math.max(0, spare - n);   // the input itself also burns (logs): do not count it twice
            fuelUnits += spare * Math.max(0, Fuel.burn(sampleOf(storage, f.match())));
        }
        n = Math.min(n, fuelUnits / Kilns.UNITS_PER_ITEM);
        if (n <= 0) {
            s.setStatus("kiln_no_fuel");
            return null;
        }
        BlockPos chest = job.findWith(job.storage(), spec.input());
        if (chest == null) return null;
        final int take = n;
        s.setStatus("kiln_fetch", sample.getHoverName());
        return new ContainerTrip(chest, (who, c) -> {
            List<Container> all = Storage.resolve(level, st.storagePositions());
            int got = 0;
            while (got < take) {
                ItemStack part = Storage.take(all, spec.input(), take - got);
                if (part.isEmpty()) break;
                got += part.getCount();
                who.store(part);
            }
            int units = got * Kilns.UNITS_PER_ITEM;
            for (FuelSource f : fuels) {
                while (units > 0) {
                    int spare = Storage.count(all, f.match()) - f.keep();
                    if (spare <= 0) break;
                    int per = Math.max(1, Fuel.burn(sampleOf(all, f.match())));
                    ItemStack part = Storage.take(all, f.match(), Math.min(spare, (units + per - 1) / per));
                    if (part.isEmpty()) break;
                    units -= part.getCount() * Math.max(0, Fuel.burn(part));
                    who.store(part);
                }
            }
            if (got > 0) {
                if (usePit) pitPending = true;
                else pending = got;
            }
        });
    }

    private static ItemStack firstInput(SettlerEntity s, Spec spec) {
        for (ItemStack it : s.inventory().getItems()) if (!it.isEmpty() && spec.input().test(it)) return it;
        return ItemStack.EMPTY;
    }

    private static ItemStack sampleOf(List<Container> storage, Predicate<ItemStack> match) {
        for (Container c : storage)
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack it = c.getItem(i);
                if (!it.isEmpty() && match.test(it)) return it;
            }
        return ItemStack.EMPTY;
    }
}
