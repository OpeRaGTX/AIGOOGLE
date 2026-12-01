package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.Blueprint.BuildOp;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave P1: Carpenter &amp; Mason repair damaged finished settlement buildings back to their blueprint.
 * Scans loaded structure boxes at most once every 600 ticks, skips any non-air/non-fire block
 * and any block broken intentionally by a player, and logs a daily Chronicle summary.
 */
public final class RepairBuildings {
    private static final int SCAN_INTERVAL_TICKS = 600;

    private record RepairTarget(BuildOp op, boolean carpenter) {}

    private static final class ScanCache {
        long scannedAt;
        final List<RepairTarget> wood = new ArrayList<>();
        final List<RepairTarget> stone = new ArrayList<>();
    }

    private static final class DailySummary {
        int count;
        Component role = Component.empty();
        String workerName = "";
    }

    private static final Map<UUID, ScanCache> SCANS = new HashMap<>();
    private static final Map<UUID, DailySummary> DAILY = new HashMap<>();

    private RepairBuildings() {}

    public static void reset() {
        SCANS.clear();
        DAILY.clear();
    }

    public static void invalidate(UUID settlementId) {
        SCANS.remove(settlementId);
    }

    /** Registers a newly completed building in {@code Settlement.builtStructures}. */
    public static void recordFinished(@Nullable Settlement s, Identifier blueprintId, BlockPos origin, Direction facing) {
        if (s == null || blueprintId == null) return;
        Direction dir = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        for (BuiltStructure bs : s.builtStructures) {
            if (bs.origin.equals(origin) && bs.blueprintId.equals(blueprintId) && bs.facing == dir) return;
        }
        s.builtStructures.add(new BuiltStructure(blueprintId, origin, dir, List.of()));
        invalidate(s.id);
    }

    /** Marks a player-broken cell inside any finished structure so craftsmen never restore intentional edits. */
    public static void onPlayerBreak(ServerLevel level, BlockPos pos) {
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null || s.builtStructures.isEmpty()) return;
        boolean marked = false;
        for (BuiltStructure bs : s.builtStructures) {
            if (bs.contains(pos) && bs.markPlayerBroken(pos)) {
                marked = true;
            }
        }
        if (marked) {
            invalidate(s.id);
            SettlementService.manager(level).setDirty();
        }
    }

    public static boolean isCarpenterBlock(BlockState state) {
        if (state.is(BlockTags.PLANKS) || state.is(BlockTags.LOGS) || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.WOODEN_SLABS) || state.is(BlockTags.WOODEN_FENCES)
                || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.WOODEN_DOORS)
                || state.is(BlockTags.WOODEN_TRAPDOORS) || state.is(BlockTags.WOODEN_BUTTONS)
                || state.is(BlockTags.WOODEN_PRESSURE_PLATES) || state.is(BlockTags.WOOL)
                || state.is(BlockTags.WOOL_CARPETS) || state.is(BlockTags.BEDS)
                || state.is(BlockTags.SIGNS) || state.is(BlockTags.MINEABLE_WITH_AXE)) {
            return true;
        }
        net.minecraft.world.level.block.Block b = state.getBlock();
        return b instanceof TransparentBlock || (b instanceof IronBarsBlock && b != Blocks.IRON_BARS);
    }

    private static boolean isDamagedCell(ServerLevel level, BuiltStructure bs, BlockPos pos) {
        if (!level.isLoaded(pos) || bs.isPlayerBroken(pos)) return false;
        BlockState cur = level.getBlockState(pos);
        return cur.isAir() || cur.is(BlockTags.FIRE);
    }

    private static ScanCache getOrScan(ServerLevel level, Settlement st) {
        long now = level.getGameTime();
        ScanCache cache = SCANS.get(st.id);
        if (cache != null && now - cache.scannedAt < SCAN_INTERVAL_TICKS) {
            return cache;
        }
        ScanCache next = new ScanCache();
        next.scannedAt = now;
        for (BuiltStructure bs : st.builtStructures) {
            if (!level.isLoaded(bs.origin)) continue;
            Blueprint bp = bs.blueprint();
            if (bp == null) continue;
            for (BuildOp op : bp.ops(bs.origin, bs.facing)) {
                if (op.clear() || op.desk()) continue;
                BlockPos pos = op.pos();
                if (!isDamagedCell(level, bs, pos)) continue;
                if (op.companionPos() != null && !isDamagedCell(level, bs, op.companionPos())) continue;
                if (Blueprint.needsSupport(op.state()) && !PlaceBlock.hasSupport(level, pos, op.state())) continue;
                (isCarpenterBlock(op.state()) ? next.wood : next.stone).add(new RepairTarget(op, isCarpenterBlock(op.state())));
            }
        }
        SCANS.put(st.id, next);
        return next;
    }

    public static @Nullable Task next(SettlerEntity s, boolean carpenter) {
        Settlement st = s.settlement();
        if (st == null || st.builtStructures.isEmpty() || !(s.level() instanceof ServerLevel level)) return null;
        ScanCache cache = getOrScan(level, st);
        List<RepairTarget> list = carpenter ? cache.wood : cache.stone;
        if (list.isEmpty()) return null;

        Item lackingFirst = null;
        RepairTarget fetchLead = null;
        Item fetchCost = null;
        BlockPos fetchChest = null;

        Iterator<RepairTarget> it = list.iterator();
        while (it.hasNext()) {
            RepairTarget target = it.next();
            BuildOp op = target.op();
            BlockPos pos = op.pos();
            BlockState cur = level.getBlockState(pos);
            if (!cur.isAir() && !cur.is(BlockTags.FIRE)) {
                it.remove();
                continue;
            }
            if (Blueprint.needsSupport(op.state()) && !PlaceBlock.hasSupport(level, pos, op.state())) {
                continue;
            }
            Item cost = Blueprint.cost(op.state());
            Item carried = cost == null ? null : pickCarried(s, cost);
            if (cost == null || carried != null) {
                it.remove();
                s.setStatus("repairing_building");
                return new GuardedRepairTask(op, carried);
            }
            if (fetchLead == null) {
                BlockPos chest = SpareTime.findWith(level, st.storagePositions(), s.blockPosition(), stack -> Blueprint.accepts(cost, stack));
                if (chest != null) {
                    fetchLead = target;
                    fetchCost = cost;
                    fetchChest = chest;
                } else if (lackingFirst == null) {
                    lackingFirst = cost;
                }
            }
        }
        if (fetchLead != null && fetchCost != null && fetchChest != null) {
            Item chosenCost = fetchCost;
            List<RepairTarget> batch = new ArrayList<>();
            batch.add(fetchLead);
            list.remove(fetchLead);
            Iterator<RepairTarget> more = list.iterator();
            while (more.hasNext() && batch.size() < 8) {
                RepairTarget next = more.next();
                if (!Blueprint.needsSupport(next.op().state())
                        && chosenCost.equals(Blueprint.cost(next.op().state()))) {
                    batch.add(next);
                    more.remove();
                }
            }
            int takeCount = batch.size();
            s.setStatus("fetching_repair_mat");
            Task[] tasks = new Task[takeCount + 1];
            tasks[0] = new ContainerTrip(fetchChest, (who, c) -> who.store(Storage.take(List.of(c),
                    stack -> Blueprint.accepts(chosenCost, stack), takeCount)));
            for (int i = 0; i < takeCount; i++) {
                tasks[i + 1] = new GuardedRepairTask(batch.get(i).op(), null);
            }
            return new Sequence(tasks);
        }
        if (lackingFirst != null) {
            s.setStatus("lacks", new ItemStack(lackingFirst).getHoverName(), Component.literal("1"));
        }
        return null;
    }

    private static @Nullable Item pickCarried(SettlerEntity s, Item cost) {
        if (s.has(cost)) return cost;
        for (ItemStack st : s.inventory().getItems()) {
            if (Blueprint.accepts(cost, st)) return st.getItem();
        }
        return null;
    }

    /** Writes a once-a-day repair Chronicle entry if any blocks were restored since yesterday. */
    public static void flushDailyChronicle(ServerLevel level, Settlement s) {
        DailySummary sum = DAILY.remove(s.id);
        if (sum == null || sum.count <= 0) return;
        Component text = Component.translatable("chronicle.hearthholm.repaired", sum.role, sum.workerName, sum.count);
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_REPAIR, text, null);
    }

    /** Wraps {@link PlaceBlock} with lazy material resolution and a continuous air/fire guard. */
    private static final class GuardedRepairTask implements Task {
        private final BlockPos pos;
        private final BuildOp op;
        private @Nullable Item presetCarried;
        private @Nullable PlaceBlock inner;
        private boolean done;

        GuardedRepairTask(BuildOp op, @Nullable Item presetCarried) {
            this.pos = op.pos().immutable();
            this.op = op;
            this.presetCarried = presetCarried;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!(s.level() instanceof ServerLevel sl) || !sl.isLoaded(pos)) return Status.FAILED;
            BlockState cur = sl.getBlockState(pos);
            if (!cur.isAir() && !cur.is(BlockTags.FIRE)) return Status.FAILED;
            if (op.companionPos() != null) {
                BlockState c2 = sl.getBlockState(op.companionPos());
                if (!c2.isAir() && !c2.is(BlockTags.FIRE)) return Status.FAILED;
            }
            if (inner == null) {
                Item cost = Blueprint.cost(op.state());
                Item carried = presetCarried != null ? presetCarried : (cost == null ? null : pickCarried(s, cost));
                if (cost != null && carried == null) return Status.FAILED;
                presetCarried = carried;
                BlockState placed = carried == null ? op.state() : Blueprint.variant(op.state(), carried);
                BlockState comp = op.companionState() == null || carried == null
                        ? op.companionState() : Blueprint.variant(op.companionState(), carried);
                s.setStatus("repairing_building");
                inner = new PlaceBlock(pos, placed, carried, 6, who -> {
                    if (op.companionPos() != null && comp != null) {
                        BlockState cCur = sl.getBlockState(op.companionPos());
                        if (cCur.isAir() || cCur.is(BlockTags.FIRE)) {
                            sl.setBlock(op.companionPos(), comp, 3);
                            PlaceBlock.reshapeAround(sl, op.companionPos());
                        }
                    }
                    who.gainXp(2);
                    Settlement set = who.settlement();
                    if (set != null) {
                        set.count("repaired_blocks", 1);
                        DailySummary sum = DAILY.computeIfAbsent(set.id, k -> new DailySummary());
                        sum.count++;
                        sum.role = who.profession().label();
                        sum.workerName = who.getName().getString();
                        SettlementService.markDirty(who);
                    }
                });
            }
            Status res = inner.tick(s);
            if (res == Status.DONE) done = true;
            return res;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (inner != null) inner.stop(s);
            if (!done && s.settlementId() != null) invalidate(s.settlementId());
        }
    }
}
