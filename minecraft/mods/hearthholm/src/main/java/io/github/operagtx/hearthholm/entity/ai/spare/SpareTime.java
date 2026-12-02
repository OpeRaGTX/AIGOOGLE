package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.settlement.StoragePlanner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * Wave P1: spare-time priority dispatcher for all crafter professions when no player orders await:
 * (1) profession specialty craft, (2) surplus trade goods, (3) hauling materials to active builds, (4) rest.
 * Also hosts shared container helpers so no spare-time class duplicates storage lookup loops.
 */
public final class SpareTime {
    private SpareTime() {}

    public static @Nullable Task next(SettlerEntity s, Workshop kind, BlockPos station, @Nullable BuildingRecord shop) {
        Task duty = specialty(s, kind);
        if (duty != null) {
            HelpConstruction.clearStreak(s.getUUID());
            return duty;
        }
        if (kind != Workshop.KITCHEN) {
            Task goods = MakeGoods.next(s, kind, station, shop);
            if (goods != null) {
                HelpConstruction.clearStreak(s.getUUID());
                return goods;
            }
        }
        Task build = HelpConstruction.next(s);
        if (build != null) {
            return build;
        }
        HelpConstruction.clearStreak(s.getUUID());
        return SpareRest.next(s, station);
    }

    private static @Nullable Task specialty(SettlerEntity s, Workshop kind) {
        return switch (kind) {
            case CARPENTRY -> RepairBuildings.next(s, true);
            case MASONRY -> {
                Task rep = RepairBuildings.next(s, false);
                if (rep != null) yield rep;
                Task road = io.github.operagtx.hearthholm.town.road.RoadPath.next(s);
                yield road != null ? road : PaveTrails.next(s);
            }
            case SMITHY -> SharpenWeapons.next(s);
            case KITCHEN -> LunchRound.next(s);
            case TAILORING -> MendClothes.next(s);
            case WEAVING -> ShearHelp.next(s);
            default -> null;
        };
    }

    /**
     * Spare time while an order lacks ingredients: the same useful work, but a rest keeps the "lacks X" status (what the player must
     * bring) instead of "resting", so the reason is still visible on the settler.
     */
    public static Task whileLacking(SettlerEntity s, Workshop kind, BlockPos station, @Nullable BuildingRecord shop, Runnable lacksStatus) {
        Task t = next(s, kind, station, shop);
        if (t == null || t instanceof SpareRest.Rest) lacksStatus.run();
        return t != null ? t : new io.github.operagtx.hearthholm.entity.ai.tasks.Wait(60);
    }

    public static void reset() {
        RepairBuildings.reset();
        LunchRound.reset();
        HelpConstruction.reset();
        ShearHelp.reset();
        SpareRest.reset();
        MakeGoods.reset();
    }

    public static @Nullable BlockPos findWith(ServerLevel level, List<BlockPos> positions,
                                              BlockPos near, Predicate<ItemStack> filter) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : positions) {
            if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof Container c)) continue;
            if (Storage.count(List.of(c), filter) == 0) continue;
            double d = p.distSqr(near);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    public static @Nullable BlockPos findSpaceFor(ServerLevel level, List<BlockPos> positions, ItemStack sample) {
        for (BlockPos p : positions) {
            if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof Container c)) continue;
            if (sample.isEmpty()) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    if (c.getItem(i).isEmpty()) return p;
                }
            } else if (Storage.hasSpaceFor(c, sample)) {
                return p;
            }
        }
        return null;
    }

    public static @Nullable BlockPos bestDepositChest(ServerLevel level, Settlement st, ItemStack sample) {
        BlockPos p = StoragePlanner.findBestDepositTarget(level, st, sample);
        return p != null ? p : findSpaceFor(level, st.storagePositions(), sample);
    }
}
