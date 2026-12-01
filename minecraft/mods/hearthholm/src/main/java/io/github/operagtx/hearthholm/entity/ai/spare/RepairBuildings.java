package io.github.operagtx.hearthholm.entity.ai.spare;

import net.minecraft.world.phys.AABB;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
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
        LEGACY_CHECKED.clear();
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
        BuiltStructure added = new BuiltStructure(blueprintId, origin, dir, List.of());
        AABB box = added.worldBox();
        if (box == null) return;
        // the new building stands where an older one stood (a rebuild or an upgrade on the same stake): the old plan is void,
        // or the carpenter would "repair" the old walls into the new doorways
        s.builtStructures.removeIf(old -> { AABB ob = old.worldBox(); return ob == null || ob.intersects(box); });
        s.builtStructures.add(added);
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
        discoverLegacy(level, st);
        List<AABB> building = activeConstructionBoxes(level, st);
        for (BuiltStructure bs : st.builtStructures) {
            if (!level.isLoaded(bs.origin)) continue;
            Blueprint bp = bs.blueprint();
            if (bp == null) continue;
            for (BuildOp op : bp.ops(bs.origin, bs.facing)) {
                if (op.clear() || op.desk()) continue;
                BlockPos pos = op.pos();
                if (inside(building, pos)) continue;
                if (!isDamagedCell(level, bs, pos)) continue;
                if (op.companionPos() != null && !isDamagedCell(level, bs, op.companionPos())) continue;
                if (Blueprint.needsSupport(op.state()) && !PlaceBlock.hasSupport(level, pos, op.state())) continue;
                (isCarpenterBlock(op.state()) ? next.wood : next.stone).add(new RepairTarget(op, isCarpenterBlock(op.state())));
            }
        }
        SCANS.put(st.id, next);
        return next;
    }

    private static boolean inside(List<AABB> boxes, BlockPos p) {
        for (AABB b : boxes) if (b.inflate(1).contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)) return true;
        return false;
    }

    /** Boxes of the constructions under way: queued projects that are active and construction stakes with building switched on. */
    static List<AABB> activeConstructionBoxes(ServerLevel level, Settlement st) {
        List<AABB> out = new ArrayList<>();
        for (BuildProject p : st.buildQueue) {
            Blueprint bp = p.blueprint();
            if (p.active && bp != null) out.add(bp.worldBox(p.origin, p.facing));
        }
        for (Settlement.SiteRecord sr : st.sites) {
            if (!sr.type().equals(WorkSiteTypes.CONSTRUCTION_ID) || !level.isLoaded(sr.pos())) continue;
            if (level.getBlockEntity(sr.pos()) instanceof WorkSiteBlockEntity w && w.flag("build")) {
                Blueprint bp = BlueprintLibrary.byIndex(w.option("blueprint"));
                if (bp != null) out.add(bp.worldBox(w.getBlockPos(), w.facing()));
            }
        }
        return out;
    }

    /** Settlements already checked for buildings finished before P1 (once per server run). */
    private static final Set<UUID> LEGACY_CHECKED = new HashSet<>();

    /**
     * Buildings finished before wave P1 were never recorded. A construction stake that still stands remembers its blueprint and facing:
     * when at least 90% of that blueprint's blocks are in place in the world, the building is recorded as finished there.
     */
    private static void discoverLegacy(ServerLevel level, Settlement st) {
        if (LEGACY_CHECKED.contains(st.id)) return;
        boolean allLoaded = true;
        for (Settlement.SiteRecord sr : st.sites) {
            if (!sr.type().equals(WorkSiteTypes.CONSTRUCTION_ID)) continue;
            if (!level.isLoaded(sr.pos())) { allLoaded = false; continue; }
            if (!(level.getBlockEntity(sr.pos()) instanceof WorkSiteBlockEntity w) || w.flag("build")) continue;
            Blueprint bp = BlueprintLibrary.byIndex(w.option("blueprint"));
            if (bp == null) continue;
            int total = 0, matched = 0;
            for (BuildOp op : bp.ops(w.getBlockPos(), w.facing())) {
                if (op.clear() || op.desk()) continue;
                total++;
                BlockState cur = level.getBlockState(op.pos());
                if (cur.getBlock() == op.state().getBlock()) { matched++; continue; }
                Item cost = Blueprint.cost(op.state());
                if (cost != null && !cur.isAir() && Blueprint.accepts(cost, new ItemStack(cur.getBlock().asItem()))) matched++;
            }
            if (total >= 20 && matched * 10 >= total * 9) {
                int before = st.builtStructures.size();
                recordFinished(st, bp.id(), w.getBlockPos(), w.facing());
                if (st.builtStructures.size() != before) SettlementService.manager(level).setDirty();
            }
        }
        if (allLoaded) LEGACY_CHECKED.add(st.id);
    }

    public static @Nullable Task next(SettlerEntity s, boolean carpenter) {
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel level)) return null;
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
