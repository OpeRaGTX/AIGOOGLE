package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.Blueprint.BuildOp;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.*;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.IntConsumer;

/**
 * Builds blueprints either from the settlement's ordered Construction Queue ({@link BuildProject},
 * placed with the Construction Hammer) or from a legacy Construction Stake.
 * Clears terrain with the exact required tool (or bare hand if unavailable), fetches materials from
 * warehouse/chests, places layer by layer, and automatically advances to the next queued building.
 */
public final class BuilderJob extends SiteJob {
    private static final int LOOKAHEAD = 160;
    private static final int SCAN = 600;   // how far ahead the builder looks for a block it can place now

    private @Nullable UUID activeProjectId;
    private final long[] nextToolTryByKind = new long[ToolKit.Kind.values().length];

    public BuilderJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.CONSTRUCTION_ID);
    }

    @Override
    protected boolean available(Settlement st, WorkSiteBlockEntity w) {
        Blueprint bp = BlueprintLibrary.byIndex(w.option("blueprint"));
        return w.flag("build") && bp != null && BlueprintLibrary.isUnlocked(bp.id(), st.tier().index(), st.civic.unlocked) && super.available(st, w);
    }

    private @Nullable Task toolFor(BlockState state) {
        return ToolKit.ensureToolForBlock(settler, state, this, nextToolTryByKind);
    }

    /** Wave M1+: pickaxes, shovels and axes stay with the builder at shift end. */
    @Override
    public int shiftEndKeep(SettlerEntity s, ItemStack st, int keptSoFar) {
        return ToolKit.Kind.PICKAXE.matches(st) || ToolKit.Kind.SHOVEL.matches(st) || ToolKit.Kind.AXE.matches(st) ? st.getCount() : 0;
    }

    @Override
    protected List<BlockPos> dropOffs() {
        List<BlockPos> out = new ArrayList<>();
        Settlement st = settler.settlement();
        if (st != null && activeProjectId != null) {
            BuildProject proj = st.projectById(activeProjectId);
            if (proj != null) out.addAll(chestsNear(proj.origin, 6));
        }
        WorkSiteBlockEntity w = site();
        if (w != null) out.addAll(chestsNear(w.getBlockPos()));
        for (BlockPos p : storage()) if (!out.contains(p)) out.add(p);
        return out;
    }

    private @Nullable BuildProject claimQueuedProject(ServerLevel level, Settlement st) {
        // Pick the highest-priority active project in queue order (0 -> 1 -> 2)
        for (BuildProject p : st.buildQueue) {
            if (!p.active) continue;
            Blueprint bp = p.blueprint();
            if (bp == null || !BlueprintLibrary.isUnlocked(bp.id(), st.tier().index(), st.civic.unlocked)) continue;
            if (p.workerId != null && !p.workerId.equals(settler.getUUID())) {
                ResidentRecord other = st.resident(p.workerId);
                if (other != null && other.profession.equals(settler.professionId())) {
                    // Only keep the claim locked if that builder is alive, awake, and actually working nearby (not stranded far away)
                    if (level.getEntity(p.workerId) instanceof SettlerEntity otherEntity
                            && otherEntity.isAlive() && !otherEntity.isSleeping()
                            && otherEntity.blockPosition().distSqr(p.origin) <= 40 * 40) {
                        continue;
                    }
                }
            }
            // Release any previously claimed different project
            if (activeProjectId != null && !activeProjectId.equals(p.id)) {
                BuildProject old = st.projectById(activeProjectId);
                if (old != null && settler.getUUID().equals(old.workerId)) old.workerId = null;
            }
            p.workerId = settler.getUUID();
            activeProjectId = p.id;
            return p;
        }
        releaseProject(st);
        return null;
    }

    private void releaseProject(@Nullable Settlement st) {
        if (activeProjectId != null && st != null) {
            BuildProject old = st.projectById(activeProjectId);
            if (old != null && settler.getUUID().equals(old.workerId)) old.workerId = null;
        }
        activeProjectId = null;
    }

    @Override
    public void release(SettlerEntity s) {
        releaseProject(s.settlement());
        super.release(s);
    }

    @Override
    public boolean isBuildingPlayerProject() {
        Settlement st = settler.settlement();
        if (st != null && activeProjectId != null) {
            BuildProject proj = st.projectById(activeProjectId);
            if (proj != null) return !proj.council;
        }
        WorkSiteBlockEntity w = site();
        return w != null && w.flag("build");
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        ServerLevel level = (ServerLevel) s.level();
        Settlement st = s.settlement();

        // 1. Priority: build from the settlement's Construction Queue (placed via Construction Hammer)
        if (st != null && !st.buildQueue.isEmpty()) {
            BuildProject proj = claimQueuedProject(level, st);
            if (proj != null) {
                Blueprint bp = proj.blueprint();
                if (bp != null) {
                    return buildStep(s, level, bp, proj.origin, proj.facing, proj.progress,
                            p -> {
                                if (proj.progress != p) {
                                    proj.progress = p;
                                    SettlementService.markDirty(s);
                                }
                            },
                            () -> {
                                releaseProject(st);
                                SettlementService.finishQueuedConstruction(level, st, proj, bp, s);
                            });
                }
            }
        } else {
            releaseProject(st);
        }

        // 2. Fallback: legacy Construction Stake work site (backwards-compatible with old saves & tests)
        WorkSiteBlockEntity w = claim();
        if (w == null) {
            // wave K1: the stake carried away after a finished build goes to the warehouse chest
            Item stake = io.github.operagtx.hearthholm.registry.ModBlocks.CONSTRUCTION_STAKE.asItem();
            if (s.has(stake)) {
                Task dep = depositTrip(stack -> !stack.is(stake));
                if (dep != null) return dep;
            }
            if (st != null && !io.github.operagtx.hearthholm.town.road.RoadPath.hasMason(st)) {
                Task road = io.github.operagtx.hearthholm.town.road.RoadPath.next(s);
                if (road != null) return road;
            }
            if (st != null && !st.buildQueue.isEmpty()) {
                s.setStatus("waiting_start");
            }
            return new Wait(100);
        }
        Blueprint bp = BlueprintLibrary.byIndex(w.option("blueprint"));
        if (!w.flag("build") || bp == null) {
            if (st != null && !io.github.operagtx.hearthholm.town.road.RoadPath.hasMason(st)) {
                Task road = io.github.operagtx.hearthholm.town.road.RoadPath.next(s);
                if (road != null) return road;
            }
            s.setStatus("waiting_start");
            release(s);
            return new Wait(100);
        }
        return buildStep(s, level, bp, w.getBlockPos(), w.facing(), w.progress(),
                w::setProgress,
                () -> SettlementService.finishConstruction(level, w, bp, s));
    }

    /** Shared layer-by-layer build engine used for both queued Construction Hammer projects and legacy stakes. */
    private Task buildStep(SettlerEntity s, ServerLevel level, Blueprint bp, BlockPos origin, Direction facing,
                           int startProgress, IntConsumer setProgress, Runnable onComplete) {
        List<BuildOp> ops = bp.ops(origin, facing);
        int i = startProgress;
        for (int guard = 0; guard < 200 && i < ops.size(); guard++) {
            if (!done(level, ops.get(i))) break;
            i++;
        }
        setProgress.accept(i);
        if (i >= ops.size()) {
            onComplete.run();
            return new Wait(40);
        }
        if (pocketsFull()) {
            Set<Item> needed = needed(ops, i).keySet();
            if (settler.count(st -> needed.stream().noneMatch(it -> Blueprint.accepts(it, st)) && !Storage.isFood(st)) > 0) {
                Task dep = depositTrip(st -> needed.stream().anyMatch(it -> Blueprint.accepts(it, st)) || Storage.isFood(st));
                if (dep != null) return dep;
            }
        }
        BuildOp op = ops.get(i);
        int percent = i * 100 / ops.size();
        if (op.clear()) {
            s.setStatus("clearing", percent);
            if (level.getBlockState(op.pos()).getDestroySpeed(level, op.pos()) < 0) {
                setProgress.accept(i + 1);
                return new Wait(1);
            }
            Task tool = toolFor(level.getBlockState(op.pos()));
            if (tool != null) return tool;
            return new BreakBlock(op.pos(), null);
        }
        int firstMissing = -1;
        int sel = -1;
        Map<Item, Boolean> exactInStock = new HashMap<>();
        for (int j = i; j < ops.size() && j < i + SCAN; j++) {
            BuildOp c = ops.get(j);
            if (c.clear() || done(level, c)) continue;
            if (c.desk()) { sel = j; break; }
            if (!supported(level, c)) continue;
            Item cc = Blueprint.cost(c.state());
            if (cc != null && (pick(cc) == null || (Blueprint.anyKey(cc) == null && !settler.has(cc) && exactInStock.computeIfAbsent(cc, it -> findWith(dropOffs(), st -> st.is(it)) != null)))) {
                if (firstMissing < 0) firstMissing = j;
                continue;
            }
            sel = j;
            break;
        }
        if (sel < 0) {
            if (firstMissing >= 0) {
                Item cost = Blueprint.cost(ops.get(firstMissing).state());
                if (s.freeSlots() <= 1) {
                    Set<Item> soon = upcoming(level, ops, i, 24).keySet();
                    Task dep = depositTrip(st -> soon.stream().anyMatch(it -> Blueprint.accepts(it, st)) || Storage.isFood(st));
                    if (dep != null) return dep;
                }
                Task fetch = fetchMaterials(ops, i);
                if (fetch != null) return fetch;
                ItemStack shown = new ItemStack(cost);
                String any = Blueprint.anyKey(cost);
                Map<Item, Integer> rem = needed(ops, i);
                int count;
                if (any != null) {
                    count = 0;
                    for (Map.Entry<Item, Integer> e : rem.entrySet()) {
                        if (any.equals(Blueprint.anyKey(e.getKey()))) count += e.getValue();
                    }
                    count = Math.max(1, count);
                } else {
                    count = rem.getOrDefault(cost, 1);
                }
                Component name = any != null ? Component.translatable("gui.hearthholm.any." + any) : shown.getHoverName();
                s.setStatus("need_material", count, name);
            } else {
                // Recovery for "waiting_support" deadlock (e.g., an older save placed a top-slab above a hanging lantern):
                // 1) Check if an earlier block in ops[0..i) is missing or has the wrong SlabType and rewind to fix it.
                int repairIdx = findUnfinishedSupportOp(level, ops, i);
                if (repairIdx >= 0) {
                    setProgress.accept(repairIdx);
                    return new Wait(2);
                }
                // 2) If all earlier non-attached blocks are already placed and op[i] still cannot survive,
                //    skip the impossible decorative attachment cleanly instead of deadlocking at 99% forever.
                if (i < ops.size() && Blueprint.needsSupport(ops.get(i).state()) && !supported(level, ops.get(i))
                        && allSolidOpsPlaced(level, ops)) {
                    io.github.operagtx.hearthholm.Hearthholm.LOG.warn(
                            "Hearthholm builder skipping permanently unsupported attachment {} at {}",
                            ops.get(i).state(), ops.get(i).pos());
                    setProgress.accept(i + 1);
                    return new Wait(2);
                }
                s.setStatus("waiting_support");
            }
            return new Wait(200);
        }
        op = ops.get(sel);
        BlockState current = level.getBlockState(op.pos());
        if (!current.isAir() && !current.canBeReplaced()) {
            Task tool = toolFor(current);
            if (tool != null) return tool;
            return new BreakBlock(op.pos(), null);
        }
        if (op.desk()) {
            SettlementService.relocateDesk(level, s, op.pos(), op.state());
            if (sel == i) setProgress.accept(i + 1);
            return new Wait(5);
        }
        Item cost = Blueprint.cost(op.state());
        Item use = cost == null ? null : pick(cost);
        s.setStatus("building", percent);
        BlockState placed = use == null ? op.state() : Blueprint.variant(op.state(), use);
        BlockState companion = op.companionState() == null || use == null ? op.companionState() : Blueprint.variant(op.companionState(), use);
        int delay = Math.max(2, Balance.BUILD_DELAY_TICKS * 100 / (100 + Balance.BUILD_SKILL_PERCENT_PER_LEVEL * (s.level(s.professionId()) - 1)));
        delay = Math.max(2, Math.round(delay / io.github.operagtx.hearthholm.town.Provisions.shiftSpeed(s)));   // wave W5: double shift
        delay = io.github.operagtx.hearthholm.skills.CitySkills.delay(s,delay);
        delay = Math.max(2, Math.round(delay / io.github.operagtx.hearthholm.settlement.Clothing.winterWorkMultiplier(s)));
        final BuildOp placing = op;
        return new PlaceBlock(op.pos(), placed, use, delay, st -> {
            if (placing.companionPos() != null) level.setBlock(placing.companionPos(), companion, 3);
            st.gainXp(1);
            Settlement set = st.settlement();
            if (set != null) {
                set.count("placed", 1);
                if (set.stats.getOrDefault("placed", 0) % 20 == 0) set.addRenown(1);
                SettlementService.markDirty(st);
            }
        });
    }

    /** The item to place for {@code cost}: the exact one when carried, else any variant of the same group. */
    private @Nullable Item pick(Item cost) {
        if (settler.has(cost)) return cost;
        for (ItemStack st : settler.inventory().getItems()) if (Blueprint.accepts(cost, st)) return st.getItem();
        return null;
    }

    /** Wave K1: attachables (torch, ladder, door, button, sign, trapdoor...) need their support block first; never placed into air. */
    private static boolean supported(ServerLevel level, BuildOp op) {
        return !Blueprint.needsSupport(op.state()) || PlaceBlock.hasSupport(level, op.pos(), op.state());
    }

    /** Scans earlier non-clear ops for a missing or wrong-orientation support block (e.g. top-slab vs bottom-slab above a hanging lantern). */
    private static int findUnfinishedSupportOp(ServerLevel level, List<BuildOp> ops, int limit) {
        for (int k = 0; k < limit && k < ops.size(); k++) {
            BuildOp prev = ops.get(k);
            if (prev.clear() || Blueprint.needsSupport(prev.state())) continue;
            if (!done(level, prev)) return k;
        }
        return -1;
    }

    private static boolean allSolidOpsPlaced(ServerLevel level, List<BuildOp> ops) {
        for (BuildOp op : ops) {
            if (op.clear() || Blueprint.needsSupport(op.state())) continue;
            if (!done(level, op)) return false;
        }
        return true;
    }

    private static boolean done(ServerLevel level, BuildOp op) {
        BlockState current = level.getBlockState(op.pos());
        if (op.clear()) {
            if (Blueprint.sameKind(current.getBlock(), op.state().getBlock())) {
                if (current.getBlock() instanceof net.minecraft.world.level.block.SlabBlock
                        && op.state().getBlock() instanceof net.minecraft.world.level.block.SlabBlock) {
                    return current.getValue(net.minecraft.world.level.block.SlabBlock.TYPE)
                            == op.state().getValue(net.minecraft.world.level.block.SlabBlock.TYPE);
                }
                return true;
            }
            return current.getFluidState().isEmpty() && (current.isAir() || current.canBeReplaced());
        }
        if (!Blueprint.sameKind(current.getBlock(), op.state().getBlock())) return false;
        if (current.getBlock() instanceof net.minecraft.world.level.block.SlabBlock
                && op.state().getBlock() instanceof net.minecraft.world.level.block.SlabBlock) {
            return current.getValue(net.minecraft.world.level.block.SlabBlock.TYPE)
                    == op.state().getValue(net.minecraft.world.level.block.SlabBlock.TYPE);
        }
        return true;
    }

    private Map<Item, Integer> needed(List<BuildOp> ops, int from) {
        return upcoming(settler.level(), ops, from);
    }

    /** Materials for the next steps of a construction (also used by haulers to stock the site chest). */
    public static Map<Item, Integer> upcoming(net.minecraft.world.level.Level level, List<BuildOp> ops, int from) {
        return upcoming(level, ops, from, LOOKAHEAD);
    }

    public static Map<Item, Integer> upcoming(net.minecraft.world.level.Level level, List<BuildOp> ops, int from, int lookahead) {
        Map<Item, Integer> need = new LinkedHashMap<>();
        for (int i = from; i < ops.size() && i < from + lookahead; i++) {
            BuildOp op = ops.get(i);
            if (op.clear()) continue;
            Item it = Blueprint.cost(op.state());
            if (it != null && !Blueprint.sameKind(level.getBlockState(op.pos()).getBlock(), op.state().getBlock())) need.merge(it, 1, Integer::sum);
        }
        return need;
    }

    /** One warehouse trip that grabs as many of the upcoming materials as one chest offers. */
    private @Nullable Task fetchMaterials(List<BuildOp> ops, int from) {
        Map<Item, Integer> need = needed(ops, from);
        need.replaceAll((item, n) -> Math.max(0, n - settler.count(st -> findWith(dropOffs(), x -> x.is(item)) != null ? st.is(item) : Blueprint.accepts(item, st))));
        need.values().removeIf(n -> n <= 0);
        if (need.isEmpty()) return null;
        for (Item first : need.keySet()) {
            BlockPos chest = findWith(dropOffs(), st -> st.is(first));
            if (chest == null) chest = findWith(dropOffs(), st -> Blueprint.accepts(first, st));
            if (chest == null) continue;
            settler.setStatus("fetching_materials");
            return new ContainerTrip(chest, (s, c) -> takeAll(s, c, need));
        }
        return null;
    }

    private static void takeAll(SettlerEntity s, Container c, Map<Item, Integer> need) {
        for (Map.Entry<Item, Integer> e : need.entrySet()) {
            int left = e.getValue();
            while (left > 0 && s.freeSlots() > 1) {
                ItemStack got = Storage.take(List.of(c), st -> st.is(e.getKey()), Math.min(64, left));
                if (got.isEmpty()) break;
                left -= got.getCount();
                s.store(got);
            }
            while (left > 0 && s.freeSlots() > 1 && Storage.count(List.of(c), st -> st.is(e.getKey())) == 0) {
                ItemStack got = Storage.take(List.of(c), st -> Blueprint.accepts(e.getKey(), st), Math.min(64, left));
                if (got.isEmpty()) break;
                left -= got.getCount();
                s.store(got);
            }
        }
    }
}
