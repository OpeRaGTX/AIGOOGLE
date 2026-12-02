package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.Blueprint.BuildOp;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave P1: §3 idle fallback — carries missing materials from the warehouse to a chest by an active
 * construction project/stake (1 helper per site, at most 4 consecutive trips per helper).
 */
public final class HelpConstruction {
    private static final int MAX_STREAK = 4;

    private record HelperClaim(UUID settlerId, long until) {}

    private static final Map<BlockPos, HelperClaim> CLAIMS = new HashMap<>();
    private static final Map<UUID, Integer> STREAK = new HashMap<>();

    private HelpConstruction() {}

    public static void reset() {
        CLAIMS.clear();
        STREAK.clear();
    }

    public static void clearStreak(UUID settlerId) {
        STREAK.remove(settlerId);
    }

    public static @Nullable Task next(SettlerEntity helper) {
        Settlement st = helper.settlement();
        if (st == null || !(helper.level() instanceof ServerLevel level)) return null;
        if (STREAK.getOrDefault(helper.getUUID(), 0) >= MAX_STREAK) {
            STREAK.remove(helper.getUUID());
            return null;
        }
        long now = level.getGameTime();
        CLAIMS.entrySet().removeIf(e -> e.getValue().until() < now);

        ActiveBuild target = findActiveBuild(level, st);
        if (target == null) return null;

        HelperClaim claim = CLAIMS.get(target.origin());
        if (claim != null && !claim.settlerId().equals(helper.getUUID())) return null;

        Set<BlockPos> warehouseSet = Set.copyOf(st.storagePositions());
        List<BlockPos> siteChests = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(target.origin().offset(-6, -2, -6), target.origin().offset(6, 2, 6))) {
            if (!warehouseSet.contains(p)
                    && !io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, p)
                    && level.isLoaded(p) && level.getBlockEntity(p) instanceof Container) {
                siteChests.add(p.immutable());
            }
        }
        if (siteChests.isEmpty()) return null;

        List<Container> siteContainers = Storage.resolve(level, siteChests);
        Map<Item, Integer> needed = new LinkedHashMap<>();
        List<BuildOp> ops = target.bp().ops(target.origin(), target.facing());
        for (int i = Math.max(0, target.progress()); i < ops.size(); i++) {
            BuildOp op = ops.get(i);
            if (op.clear()) continue;
            Item cost = Blueprint.cost(op.state());
            if (cost != null) needed.merge(cost, 1, Integer::sum);
        }
        if (needed.isEmpty()) return null;

        for (Map.Entry<Item, Integer> e : needed.entrySet()) {
            Item item = e.getKey();
            int want = Math.min(64, e.getValue());
            int atSite = Storage.count(siteContainers, stack -> Blueprint.accepts(item, stack));
            if (atSite >= want) continue;

            int needAmount = Math.min(64, want - atSite);
            BlockPos whChest = SpareTime.findWith(level, st.storagePositions(), helper.blockPosition(),
                    stack -> Blueprint.accepts(item, stack));
            if (whChest == null) continue;

            BlockPos destChest = SpareTime.findSpaceFor(level, siteChests, new ItemStack(item));
            if (destChest == null) continue;

            CLAIMS.put(target.origin(), new HelperClaim(helper.getUUID(), now + 400));
            STREAK.merge(helper.getUUID(), 1, Integer::sum);
            helper.setStatus("helping_build");
            Task take = new ContainerTrip(whChest, (who, c) -> who.store(Storage.take(List.of(c),
                    stack -> Blueprint.accepts(item, stack), needAmount)));
            Task drop = new ContainerTrip(destChest, (who, c) -> {
                for (int slot = 0; slot < who.inventory().getContainerSize(); slot++) {
                    ItemStack st2 = who.inventory().getItem(slot);
                    if (!st2.isEmpty() && Blueprint.accepts(item, st2)) {
                        who.inventory().setItem(slot, Storage.insert(c, st2));
                    }
                }
                who.inventory().setChanged();
                who.gainXp(1);
            });
            return new Sequence(take, drop);
        }
        return null;
    }

    private record ActiveBuild(BlockPos origin, Blueprint bp, Direction facing, int progress) {}

    private static @Nullable ActiveBuild findActiveBuild(ServerLevel level, Settlement st) {
        for (BuildProject p : st.buildQueue) {
            if (!p.active) continue;
            Blueprint bp = p.blueprint();
            if (bp != null) return new ActiveBuild(p.origin, bp, p.facing, p.progress);
        }
        for (Settlement.SiteRecord sr : st.sites) {
            if (!sr.type().equals(WorkSiteTypes.CONSTRUCTION_ID) || !level.isLoaded(sr.pos())) continue;
            if (level.getBlockEntity(sr.pos()) instanceof WorkSiteBlockEntity w && w.flag("build")) {
                Blueprint bp = BlueprintLibrary.byIndex(w.option("blueprint"));
                if (bp != null) return new ActiveBuild(w.getBlockPos(), bp, w.facing(), w.progress());
            }
        }
        return null;
    }
}
