package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.world.damage.DamageEntry;
import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import io.github.operagtx.hearthholm.world.damage.DamageLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave B1: Carpenter &amp; Mason repair settlement blocks recorded in {@link Settlement#damageLog}
 * (damage caused by explosions, fire, or enemy mobs), restoring exact original {@link BlockState}s.
 * Never overwrites non-empty blocks and never repairs blocks broken by players or settlers.
 */
public final class RepairBuildings {
    private static final class DailySummary {
        int count;
        Component role = Component.empty();
        String workerName = "";
        final Map<String, Integer> reasons = new HashMap<>();
    }

    private static final Map<UUID, DailySummary> DAILY = new HashMap<>();

    private RepairBuildings() {}

    public static void reset() {
        DAILY.clear();
    }

    public static void invalidate(UUID settlementId) {
        // Kept for compatibility with existing callers; damageLog is live per settlement.
    }

    /** Registers a newly completed building in {@code Settlement.builtStructures} (kept for save compatibility). */
    public static void recordFinished(@Nullable Settlement s, Identifier blueprintId, BlockPos origin, Direction facing) {
        if (s == null || blueprintId == null) return;
        Direction dir = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        for (BuiltStructure bs : s.builtStructures) {
            if (bs.origin.equals(origin) && bs.blueprintId.equals(blueprintId) && bs.facing == dir) return;
        }
        BuiltStructure added = new BuiltStructure(blueprintId, origin, dir, List.of());
        AABB box = added.worldBox();
        if (box == null) return;
        s.builtStructures.removeIf(old -> {
            AABB ob = old.worldBox();
            return ob == null || ob.intersects(box);
        });
        s.builtStructures.add(added);
    }

    /** Marks a player-broken cell inside finished structures and clears any pending damage log entry there. */
    public static void onPlayerBreak(ServerLevel level, BlockPos pos) {
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) return;
        DamageLog.clearAt(level, pos);
        if (s.builtStructures.isEmpty()) return;
        boolean marked = false;
        for (BuiltStructure bs : s.builtStructures) {
            if (bs.contains(pos) && bs.markPlayerBroken(pos)) {
                marked = true;
            }
        }
        if (marked) {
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
        Block b = state.getBlock();
        return b instanceof TransparentBlock || (b instanceof IronBarsBlock && b != Blocks.IRON_BARS);
    }

    private static boolean hasOtherCraftsman(Settlement st, boolean wantCarpenter) {
        Identifier target = wantCarpenter ? Professions.CARPENTER.id() : Professions.MASON.id();
        for (ResidentRecord r : st.residents) {
            if (target.equals(r.profession)) return true;
        }
        return false;
    }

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

    private static boolean inside(List<AABB> boxes, BlockPos p) {
        for (AABB b : boxes) {
            if (b.inflate(1).contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)) return true;
        }
        return false;
    }

    private static boolean isEmptyOrReplaceable(ServerLevel level, BlockPos pos) {
        BlockState cur = level.getBlockState(pos);
        if (cur.isAir() || cur.is(BlockTags.FIRE)) return true;
        return cur.canBeReplaced() && cur.getFluidState().isEmpty();
    }

    private static @Nullable BlockPos companionPos(DamageEntry entry) {
        Block b = entry.state().getBlock();
        if (b instanceof DoorBlock) return entry.pos().above();
        if (b instanceof BedBlock) return entry.pos().relative(entry.state().getValue(BedBlock.FACING));
        return null;
    }

    private static boolean canPlaceEntry(ServerLevel level, DamageEntry entry) {
        if (!level.isLoaded(entry.pos()) || !isEmptyOrReplaceable(level, entry.pos())) return false;
        BlockPos comp = companionPos(entry);
        if (comp != null && (!level.isLoaded(comp) || !isEmptyOrReplaceable(level, comp))) return false;
        return true;
    }

    /** One entity query for all candidates (not one per logged block): drops cells with an enemy within 16 blocks. */
    private static void dropNearEnemies(ServerLevel level, List<DamageEntry> candidates) {
        if (candidates.isEmpty()) return;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (DamageEntry e : candidates) {
            BlockPos p = e.pos();
            x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); z0 = Math.min(z0, p.getZ());
            x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY()); z1 = Math.max(z1, p.getZ());
        }
        AABB all = new AABB(x0, y0, z0, x1 + 1, y1 + 1, z1 + 1).inflate(16);
        List<LivingEntity> enemies = level.getEntitiesOfClass(LivingEntity.class, all,
                e -> e.isAlive() && DamageHooks.isHostileEntity(e));
        if (enemies.isEmpty()) return;
        candidates.removeIf(c -> {
            AABB near = new AABB(c.pos()).inflate(16);
            for (LivingEntity en : enemies) if (near.intersects(en.getBoundingBox())) return true;
            return false;
        });
    }

    /**
     * Survival-friendly material (rule 3): ground blocks that only drop dirt or need Silk Touch are restored from dirt, stone
     * and deepslate from their cobbled forms. Everything else costs its own item, as in {@link Blueprint#cost}.
     */
    static @Nullable Item repairCost(BlockState state) {
        Block b = state.getBlock();
        if (b == Blocks.GRASS_BLOCK || b == Blocks.PODZOL || b == Blocks.MYCELIUM || b == Blocks.DIRT_PATH
                || b == Blocks.FARMLAND) {
            return net.minecraft.world.item.Items.DIRT;
        }
        if (b == Blocks.STONE) return net.minecraft.world.item.Items.COBBLESTONE;
        if (b == Blocks.DEEPSLATE) return net.minecraft.world.item.Items.COBBLED_DEEPSLATE;
        return Blueprint.cost(state);
    }

    private static boolean substituted(BlockState state) {
        Item own = Blueprint.cost(state);
        Item c = repairCost(state);
        return c != null && !c.equals(own);
    }

    private static boolean hasEnemyNear(ServerLevel level, BlockPos pos) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos).inflate(16),
                e -> e.isAlive() && DamageHooks.isHostileEntity(e)).isEmpty();
    }

    public static @Nullable Task next(SettlerEntity s, boolean carpenter) {
        Settlement st = s.settlement();
        if (st == null || st.damageLog.isEmpty() || st.alarm || st.raid.phase != RaidState.NONE
                || !(s.level() instanceof ServerLevel level)) {
            return null;
        }

        long now = level.getGameTime();
        List<AABB> building = activeConstructionBoxes(level, st);
        boolean otherPresent = hasOtherCraftsman(st, !carpenter);

        boolean pruned = false;
        List<DamageEntry> candidates = new ArrayList<>();
        Iterator<DamageEntry> it = st.damageLog.iterator();
        while (it.hasNext()) {
            DamageEntry entry = it.next();
            BlockPos pos = entry.pos();
            if (!level.isLoaded(pos)) continue;
            if (!DamageLog.shouldRecord(entry.state())) {
                it.remove();
                pruned = true;
                continue;
            }
            BlockPos comp = companionPos(entry);
            if (!isEmptyOrReplaceable(level, pos) || (comp != null && level.isLoaded(comp) && !isEmptyOrReplaceable(level, comp))) {
                // Non-empty block already occupies the cell (placed by player or world) — drop log entry.
                it.remove();
                pruned = true;
                continue;
            }
            if (now - entry.time() < Balance.REPAIR_DELAY_TICKS) continue;
            if (inside(building, pos)) continue;
            boolean wantsCarp = isCarpenterBlock(entry.state());
            if (otherPresent && wantsCarp != carpenter) continue;
            if (Blueprint.needsSupport(entry.state()) && !PlaceBlock.hasSupport(level, pos, entry.state())) continue;
            candidates.add(entry);
        }
        if (pruned) SettlementService.manager(level).setDirty();
        dropNearEnemies(level, candidates);
        if (candidates.isEmpty()) return null;

        // Lowest Y first (ground/wall before attached/upper blocks), then closest.
        candidates.sort(Comparator.comparingInt((DamageEntry e) -> e.pos().getY())
                .thenComparingDouble(e -> e.pos().distSqr(s.blockPosition())));

        Item lackingFirst = null;
        DamageEntry fetchLead = null;
        Item fetchCost = null;
        BlockPos fetchChest = null;
        boolean fetchExact = true;

        for (DamageEntry entry : candidates) {
            Item cost = repairCost(entry.state());
            Item carried = cost == null ? null : pickCarried(s, cost);
            if (cost == null || carried != null) {
                s.setStatus("repairing_building");
                return new GuardedRepairTask(entry, carried);
            }
            if (fetchLead == null) {
                BlockPos exactChest = SpareTime.findWith(level, st.storagePositions(), s.blockPosition(), stack -> stack.is(cost));
                if (exactChest != null) {
                    fetchLead = entry;
                    fetchCost = cost;
                    fetchChest = exactChest;
                    fetchExact = true;
                } else {
                    BlockPos groupChest = SpareTime.findWith(level, st.storagePositions(), s.blockPosition(),
                            stack -> Blueprint.accepts(cost, stack));
                    if (groupChest != null) {
                        fetchLead = entry;
                        fetchCost = cost;
                        fetchChest = groupChest;
                        fetchExact = false;
                    } else if (lackingFirst == null) {
                        lackingFirst = cost;
                    }
                }
            }
        }

        if (fetchLead != null && fetchCost != null && fetchChest != null) {
            Item chosenCost = fetchCost;
            boolean preferExact = fetchExact;
            List<DamageEntry> batch = new ArrayList<>();
            batch.add(fetchLead);
            if (companionPos(fetchLead) == null && !Blueprint.needsSupport(fetchLead.state())) {
                for (DamageEntry cand : candidates) {
                    if (batch.size() >= 8) break;
                    if (cand == fetchLead || companionPos(cand) != null || Blueprint.needsSupport(cand.state())) continue;
                    if (chosenCost.equals(repairCost(cand.state()))) {
                        batch.add(cand);
                    }
                }
            }
            int takeCount = batch.size();
            s.setStatus("fetching_repair_mat");
            Task[] tasks = new Task[takeCount + 1];
            tasks[0] = new ContainerTrip(fetchChest, (who, c) -> {
                ItemStack got = preferExact
                        ? Storage.take(List.of(c), stack -> stack.is(chosenCost), takeCount)
                        : ItemStack.EMPTY;
                if (got.isEmpty()) {
                    got = Storage.take(List.of(c), stack -> Blueprint.accepts(chosenCost, stack), takeCount);
                }
                who.store(got);
            });
            for (int i = 0; i < takeCount; i++) {
                tasks[i + 1] = new GuardedRepairTask(batch.get(i), null);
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

    /** Writes a once-a-day Chronicle repair summary attributing the dominant damage cause. */
    public static void flushDailyChronicle(ServerLevel level, Settlement s) {
        DailySummary sum = DAILY.remove(s.id);
        if (sum == null || sum.count <= 0) return;
        String dominant = DamageLog.REASON_MOB;
        int best = -1;
        for (Map.Entry<String, Integer> e : sum.reasons.entrySet()) {
            if (e.getValue() > best) {
                best = e.getValue();
                dominant = e.getKey();
            }
        }
        String key = switch (dominant) {
            case DamageLog.REASON_EXPLOSION -> "chronicle.hearthholm.repaired_explosion";
            case DamageLog.REASON_FIRE -> "chronicle.hearthholm.repaired_fire";
            default -> "chronicle.hearthholm.repaired_mob";
        };
        Component text = Component.translatable(key, sum.role, sum.workerName, sum.count);
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_REPAIR, text, null, sum.workerName, dominant);
    }

    private static final class GuardedRepairTask implements Task {
        private final DamageEntry entry;
        private final BlockPos pos;
        private @Nullable Item presetCarried;
        private @Nullable PlaceBlock inner;

        GuardedRepairTask(DamageEntry entry, @Nullable Item presetCarried) {
            this.entry = entry;
            this.pos = entry.pos().immutable();
            this.presetCarried = presetCarried;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!(s.level() instanceof ServerLevel sl) || !sl.isLoaded(pos)) return Status.FAILED;
            Settlement set = s.settlement();
            if (set == null || set.alarm || set.raid.phase != RaidState.NONE) return Status.FAILED;
            if (set.damageLog.stream().noneMatch(e -> e.pos().equals(pos))) return Status.FAILED;
            if (!canPlaceEntry(sl, entry)) {
                set.damageLog.removeIf(e -> e.pos().equals(pos));
                SettlementService.manager(sl).setDirty();
                return Status.FAILED;
            }
            if (hasEnemyNear(sl, pos)) return Status.FAILED;

            if (inner == null) {
                Item cost = repairCost(entry.state());
                Item carried = presetCarried != null ? presetCarried : (cost == null ? null : pickCarried(s, cost));
                if (cost != null && carried == null) return Status.FAILED;
                presetCarried = carried;
                BlockState placed = carried == null || substituted(entry.state())
                        ? entry.state() : Blueprint.variant(entry.state(), carried);
                s.setStatus("repairing_building");
                inner = new PlaceBlock(pos, placed, carried, 6, who -> {
                    completeCompanionHalf(sl, pos, placed);
                    PlaceBlock.reshapeAround(sl, pos);
                    who.gainXp(2);
                    Settlement st = who.settlement();
                    if (st != null) {
                        st.damageLog.removeIf(e -> e.pos().equals(pos));
                        st.count("repaired_blocks", 1);
                        DailySummary sum = DAILY.computeIfAbsent(st.id, k -> new DailySummary());
                        sum.count++;
                        sum.role = who.profession().label();
                        sum.workerName = who.getName().getString();
                        sum.reasons.merge(entry.reason(), 1, Integer::sum);
                        SettlementService.manager(sl).setDirty();
                    }
                });
            }
            return inner.tick(s);
        }

        private static void completeCompanionHalf(ServerLevel sl, BlockPos basePos, BlockState placed) {
            Block b = placed.getBlock();
            if (b instanceof DoorBlock) {
                BlockPos top = basePos.above();
                if (isEmptyOrReplaceable(sl, top)) {
                    sl.setBlock(top, placed.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
                    PlaceBlock.reshapeAround(sl, top);
                }
            } else if (b instanceof BedBlock) {
                BlockPos head = basePos.relative(placed.getValue(BedBlock.FACING));
                if (isEmptyOrReplaceable(sl, head)) {
                    sl.setBlock(head, placed.setValue(BedBlock.PART, BedPart.HEAD), 3);
                    PlaceBlock.reshapeAround(sl, head);
                }
            }
        }

        @Override
        public void stop(SettlerEntity s) {
            if (inner != null) inner.stop(s);
        }
    }
}
