package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.*;
import io.github.operagtx.hearthholm.settlement.SeedPolicy;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.minecraft.world.level.levelgen.Heightmap;
import io.github.operagtx.hearthholm.perf.Reservations;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** Fells whole trees inside the forest zone, clears their leaves, collects drops and replants. */
public final class LumberjackJob extends SiteJob {
    private final Set<BlockPos> ignored = new HashSet<>();
    /** Wave L0: trees the lumberjack could not reach (leaves or terrain in the way) and the game time until which he leaves them alone. */
    private final Map<BlockPos, Long> resting = new HashMap<>();
    /** Wave J2: trees found in the drawn zone (base logs), rescanned every few seconds - the zone is too big to scan per task. */
    private List<BlockPos> zoneTrees = List.of();
    private static final int SAPLING_POCKET_RESERVE = 8;
    private long nextZoneScan;
    private List<BlockPos> boxTrees = List.of();   // polish: radius-mode tree cache
    private long nextBoxScan;
    private @Nullable BlockPos boxCenter;
    private int boxRadius = -1;
    private final Map<net.minecraft.world.item.Item, Integer> saplingRoomCache = new HashMap<>();
    private long saplingCacheUntil;
    private final long[] nextToolTryByKind = new long[ToolKit.Kind.values().length];

    public LumberjackJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.FOREST_ID);
    }

    @Override
    protected boolean requiresTool() { return false; }

    @Override
    protected String toolKey() { return "axe"; }

    private int saplingRoom(ServerLevel level, net.minecraft.world.item.Item item) {
        long now = level.getGameTime();
        if (now >= saplingCacheUntil) {
            saplingRoomCache.clear();
            saplingCacheUntil = now + 40;
        }
        Settlement st = settler.settlement();
        if (st == null) return 0;
        return saplingRoomCache.computeIfAbsent(item, i -> SeedPolicy.room(level, st, i));
    }

    private int saplingAllowance(ServerLevel level, net.minecraft.world.item.Item item, int count) {
        if (!SeedPolicy.isSapling(item)) return count;
        int limit = SAPLING_POCKET_RESERVE + Math.min(saplingRoom(level, item), 100_000);
        int held = settler.count(st -> st.is(item));
        return Math.max(0, Math.min(count, limit - held));
    }

    private void shedSurplusSaplings(ServerLevel level) {
        for (int i = 0; i < settler.inventory().getContainerSize(); i++) {
            ItemStack st = settler.inventory().getItem(i);
            if (st.isEmpty() || !SeedPolicy.isSapling(st.getItem())) continue;
            net.minecraft.world.item.Item item = st.getItem();
            int allowed = SAPLING_POCKET_RESERVE + Math.min(saplingRoom(level, item), 100_000);
            int drop = settler.count(x -> x.is(item)) - allowed;
            if (drop > 0) {
                ItemStack out = settler.takeFirst(x -> x.is(item), drop);
                if (!out.isEmpty()) Block.popResource(level, settler.blockPosition(), out);
            }
        }
    }

    @Override
    public int shiftEndKeep(SettlerEntity s, ItemStack st, int keptSoFar) {
        if (ToolKit.Kind.AXE.matches(st)) return st.getCount();
        if (SeedPolicy.isSapling(st.getItem()) && s.level() instanceof ServerLevel level) {
            int pockets = s.count(x -> x.is(st.getItem()));
            int target = Math.max(SAPLING_POCKET_RESERVE, pockets - saplingRoom(level, st.getItem()));
            return Math.max(0, target - keptSoFar);
        }
        return 0;
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        WorkSiteBlockEntity w = claim();
        if (w == null) return new Wait(100);
        ServerLevel level = (ServerLevel) s.level();
        shedSurplusSaplings(level);
        if (pocketsFull()) {
            saplingCacheUntil = 0;
            Map<net.minecraft.world.item.Item, Integer> keepTarget = new HashMap<>();
            Map<net.minecraft.world.item.Item, Integer> keptSoFar = new HashMap<>();
            Set<ItemStack> keep = Collections.newSetFromMap(new IdentityHashMap<>());
            for (ItemStack st : s.inventory().getItems()) {
                if (st.isEmpty()) continue;
                if (Storage.isFood(st)) { keep.add(st); continue; }
                if (!SeedPolicy.isSapling(st.getItem())) continue;
                net.minecraft.world.item.Item item = st.getItem();
                int target = keepTarget.computeIfAbsent(item, it ->
                        Math.max(SAPLING_POCKET_RESERVE, s.count(x -> x.is(it)) - saplingRoom(level, it)));
                if (keptSoFar.getOrDefault(item, 0) < target) {
                    keptSoFar.merge(item, st.getCount(), Integer::sum);
                    keep.add(st);
                }
            }
            Task dep = depositTrip(keep::contains);
            return dep == null ? new Wait(200) : dep;
        }
        Task charcoal = charcoal(level, s, w);
        if (charcoal != null) return charcoal;
        int r = w.option("radius");
        BlockPos c = w.getBlockPos();
        WorkZone mapZone = w.hasZone() ? w.zone() : null;   // wave J2: a drawn zone replaces the radius box
        AABB zone = mapZone != null ? mapZone.bounds(c.getY() - 40, c.getY() + 60) : new AABB(c).inflate(r + 1, 6, r + 1);
        List<ItemEntity> items = s.level().getEntitiesOfClass(ItemEntity.class, zone,
                e -> e.isAlive() && wanted(e.getItem())
                        && saplingAllowance(level, e.getItem().getItem(), e.getItem().getCount()) > 0
                        && (mapZone == null || mapZone.containsColumn(e.getBlockX(), e.getBlockZ())));
        if (!items.isEmpty()) {
            ItemEntity item = Collections.min(items, Comparator.comparingDouble(e -> e.distanceToSqr(s)));
            s.setStatus("collecting");
            return new Sequence(new MoveTo(item.position(), 1.3, 0.7), new Run(LumberjackJob::pickUpAround));
        }
        BlockPos tree = mapZone != null ? findZoneTree((ServerLevel) s.level(), mapZone) : findTree((ServerLevel) s.level(), c, r);
        if (tree == null) {
            Task plant = mapZone != null ? plantInZone((ServerLevel) s.level(), w, mapZone) : plantSpare((ServerLevel) s.level(), w);
            if (plant != null) return plant;
            s.setStatus("no_trees");
            return idleAt(s, Vec3.atCenterOf(c), 200);
        }
        Task tool = ToolKit.ensureToolForBlock(s, s.level().getBlockState(tree), this, nextToolTryByKind);
        if (tool != null) return tool;
        s.setStatus("chopping");
        return new Fell(tree, w.flag("replant"));
    }

    private static final KilnWork.Spec CHARCOAL_KILNS = new KilnWork.Spec(io.github.operagtx.hearthholm.core.Balance.KILN_RADIUS,
            io.github.operagtx.hearthholm.core.Balance.KILN_DY, false, st -> st.is(net.minecraft.tags.ItemTags.LOGS_THAT_BURN), "charcoal_burnt");
    private final KilnWork kilns = new KilnWork();

    /**
     * Wave R1: with a log limit on the stake, logs in the warehouse above that many stacks are burnt into charcoal in the furnaces
     * by the stake (or in a slow pit at the stake without one). Fuel: spare saplings first, then spare sticks, then surplus logs.
     */
    private @Nullable Task charcoal(ServerLevel level, SettlerEntity s, WorkSiteBlockEntity w) {
        kilns.takeCollected();
        if (!kilns.busy() && s.count(st -> st.is(net.minecraft.world.item.Items.CHARCOAL)) > 0) {   // from the furnace or the pit
            Task dep = depositTrip(st -> !st.is(net.minecraft.world.item.Items.CHARCOAL));
            if (dep != null) { s.setStatus("delivering_goods"); return dep; }
        }
        Settlement st = s.settlement();
        int limit = w.option("log_limit");
        if (st == null || (limit <= 0 && !kilns.busy())) return null;
        var storage = Storage.resolve(level, st.storagePositions());
        int keepLogs = limit * 64;
        int want = limit <= 0 ? 0 : Math.max(0, Storage.count(storage, CHARCOAL_KILNS.input()) - keepLogs);
        List<KilnWork.FuelSource> fuel = List.of(
                new KilnWork.FuelSource(x -> x.is(net.minecraft.tags.ItemTags.SAPLINGS), io.github.operagtx.hearthholm.core.Balance.KILN_KEEP_SAPLINGS),
                new KilnWork.FuelSource(x -> x.is(net.minecraft.world.item.Items.STICK), io.github.operagtx.hearthholm.core.Balance.KILN_KEEP_STICKS),
                new KilnWork.FuelSource(CHARCOAL_KILNS.input(), keepLogs));
        return kilns.next(this, s, st, w.getBlockPos(), CHARCOAL_KILNS, want, fuel, true);
    }

    /** Wave K2 (reverts the J1 filter): the sweep picks up every drop again, junk included; the shift-end unload empties the pockets. */
    public static boolean wanted(ItemStack st) {
        return !st.isEmpty();
    }

    static void pickUpAround(SettlerEntity s) {
        if (!(s.level() instanceof ServerLevel level)) return;
        LumberjackJob job = s.brain().job() instanceof LumberjackJob lj ? lj : null;
        for (ItemEntity e : s.level().getEntitiesOfClass(ItemEntity.class, s.getBoundingBox().inflate(1.8), x -> wanted(x.getItem()))) {
            ItemStack st = e.getItem();
            if (job != null && SeedPolicy.isSapling(st.getItem())) {
                int take = job.saplingAllowance(level, st.getItem(), st.getCount());
                if (take <= 0) continue;
                ItemStack part = st.copyWithCount(take);
                ItemStack rest = s.inventory().addItem(part);
                int taken = take - rest.getCount();
                if (taken > 0) {
                    st.shrink(taken);
                    if (st.isEmpty()) e.discard(); else e.setItem(st);
                }
            } else {
                ItemStack rest = s.inventory().addItem(st.copy());
                if (rest.isEmpty()) e.discard(); else e.setItem(rest);
            }
        }
        s.level().playSound(null, s.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.3f, 1.4f);
    }

    static boolean isTreeGround(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PALE_MOSS_BLOCK)
                || state.is(Blocks.MUD) || state.is(Blocks.MUDDY_MANGROVE_ROOTS) || state.is(Blocks.FARMLAND);
    }

    /** Base logs in the radius box; the box is rescanned at most every 100 ticks (or when the stake or radius changes), like the drawn zone. */
    private @Nullable BlockPos findTree(ServerLevel level, BlockPos c, int r) {
        long now = level.getGameTime();
        if (now >= nextBoxScan || !c.equals(boxCenter) || r != boxRadius) {
            nextBoxScan = now + 100;
            boxCenter = c;
            boxRadius = r;
            List<BlockPos> found = new ArrayList<>();
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -12, -r), c.offset(r, 24, r))) {
                if (level.getBlockState(p).is(BlockTags.LOGS) && isTreeGround(level.getBlockState(p.below()))) found.add(p.immutable());
            }
            boxTrees = found;
        }
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : boxTrees) {
            if (ignored.contains(p) || resting(p, now) || !level.getBlockState(p).is(BlockTags.LOGS)) continue;
            if (!Reservations.free(settler, Reservations.Kind.TREE, Reservations.key(p))) continue;   // PERF2: another lumberjack's tree
            double d = p.distSqr(settler.blockPosition());
            if (d < bestDist) { bestDist = d; best = p; }
        }
        if (best != null) Reservations.reserve(settler, Reservations.Kind.TREE, Reservations.key(best), 1200);
        return best;
    }

    /** Wave J2: the nearest tree whose base log is in a drawn cell; the zone is rescanned at most every 100 ticks. */
    private @Nullable BlockPos findZoneTree(ServerLevel level, WorkZone zone) {
        long now = level.getGameTime();
        if (now >= nextZoneScan) {
            nextZoneScan = now + 100;
            zoneTrees = scanZoneTrees(level, zone);
        }
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : zoneTrees) {
            if (ignored.contains(p) || resting(p, now) || !level.getBlockState(p).is(BlockTags.LOGS)) continue;
            if (!Reservations.free(settler, Reservations.Kind.TREE, Reservations.key(p))) continue;   // PERF2: another lumberjack's tree
            double d = p.distSqr(settler.blockPosition());
            if (d < bestDist) { bestDist = d; best = p; }
        }
        if (best != null) Reservations.reserve(settler, Reservations.Kind.TREE, Reservations.key(best), 1200);
        return best;
    }

    /** Base logs (log on dirt with logs or leaves above) found through the heightmap, one lookup per block column of the zone. */
    private List<BlockPos> scanZoneTrees(ServerLevel level, WorkZone zone) {
        List<BlockPos> out = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        zone.forEachCell(WorkZone.SURFACE, (ix, iz) -> {
            for (int dx = 0; dx < zone.cell(); dx++) {
                for (int dz = 0; dz < zone.cell(); dz++) {
                    int x = zone.blockX(ix) + dx, z = zone.blockZ(iz) + dz;
                    if (!level.hasChunkAt(m.set(x, level.getMinY(), z))) continue;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                    if (!level.getBlockState(m.set(x, y, z)).is(BlockTags.LOGS)) continue;
                    while (y > level.getMinY() && level.getBlockState(m.set(x, y - 1, z)).is(BlockTags.LOGS)) y--;
                    if (!isTreeGround(level.getBlockState(m.set(x, y - 1, z)))) continue;
                    out.add(new BlockPos(x, y, z));
                }
            }
        });
        return out;
    }

    /** Wave J2: with the toggle on, plants a sapling (pocket, else the site chest or warehouse) on a free dirt cell of the zone. */
    private @Nullable Task plantInZone(ServerLevel level, WorkSiteBlockEntity w, WorkZone zone) {
        if (!w.flag("plant")) return null;
        ItemStack sapling = ItemStack.EMPTY;
        for (ItemStack st : settler.inventory().getItems()) if (st.is(ItemTags.SAPLINGS)) { sapling = st; break; }
        if (sapling.isEmpty()) return fetch(st -> st.is(ItemTags.SAPLINGS), 8, "fetching_saplings");
        if (!(sapling.getItem() instanceof BlockItem bi)) return null;
        for (int tries = 0; tries < 40; tries++) {
            BlockPos col = zone.randomColumn(WorkZone.SURFACE, settler.getRandom(), w.getBlockPos().getY());
            if (col == null) return null;
            if (!level.hasChunkAt(col)) continue;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, col.getX(), col.getZ());
            BlockPos q = new BlockPos(col.getX(), y, col.getZ());
            if (!level.getBlockState(q).isAir() || !level.getBlockState(q.below()).is(BlockTags.DIRT)) continue;
            if (crowded(level, q)) continue;
            BlockState state = bi.getBlock().defaultBlockState();
            if (!state.canSurvive(level, q)) continue;
            settler.setStatus("planting");
            return new PlaceBlock(q, state, sapling.getItem(), null);
        }
        return null;
    }

    private @Nullable Task plantSpare(ServerLevel level, WorkSiteBlockEntity w) {
        if (!w.flag("replant")) return null;
        ItemStack sapling = ItemStack.EMPTY;
        for (ItemStack st : settler.inventory().getItems()) if (st.is(ItemTags.SAPLINGS)) { sapling = st; break; }
        if (sapling.isEmpty() || !(sapling.getItem() instanceof BlockItem bi)) return null;
        int r = w.option("radius");
        BlockPos c = w.getBlockPos();
        for (int tries = 0; tries < 24; tries++) {
            BlockPos p = c.offset(settler.getRandom().nextInt(2 * r + 1) - r, 0, settler.getRandom().nextInt(2 * r + 1) - r);
            for (int dy = 3; dy >= -3; dy--) {
                BlockPos q = p.above(dy);
                if (!level.getBlockState(q).isAir() || !level.getBlockState(q.below()).is(BlockTags.DIRT)) continue;
                if (crowded(level, q)) break;
                BlockState state = bi.getBlock().defaultBlockState();
                if (!state.canSurvive(level, q)) break;
                settler.setStatus("planting");
                return new PlaceBlock(q, state, sapling.getItem(), null);
            }
        }
        return null;
    }

    private static boolean crowded(ServerLevel level, BlockPos p) {
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, -1, -2), p.offset(2, 3, 2))) {
            BlockState st = level.getBlockState(q);
            if (st.is(BlockTags.LOGS) || st.is(BlockTags.SAPLINGS)) return true;
        }
        return false;
    }

    /** Chops at the trunk, then the whole tree comes down at once. */
    private static final double CHOP_DY = 4.5;

    /** Wave L0: the eye-to-trunk distance the lumberjack chops from (a little more than a plain arm's reach, so a tree behind leaves is still felled). */
    private static double chopReach() { return Balance.LUMBER_CHOP_REACH_X10 / 10.0; }

    private boolean resting(BlockPos p, long now) {
        Long until = resting.get(p);
        if (until == null) return false;
        if (now >= until) { resting.remove(p); return false; }
        return true;
    }

    /**
     * Wave L0: walk to a tree and fell it. When leaves or terrain keep him from getting close he chops from where he stands as long as the trunk is within
     * {@link #chopReach()}; after {@code LUMBER_APPROACH_TICKS} of walking he does so as soon as the trunk is in reach. A tree he cannot reach at all
     * rests for {@code LUMBER_TREE_REST_TICKS}, so he picks another one instead of staring at it forever (the old behaviour: the same tree again and again).
     */
    private final class Fell implements Task {
        private final BlockPos base;
        private final MoveTo walk;
        private final Chop chop;
        private boolean chopping;
        private int ticks;

        Fell(BlockPos base, boolean replant) {
            this.base = base.immutable();
            this.walk = MoveTo.block(base, 2.6);
            this.chop = new Chop(base, replant);
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!chopping) {
                ticks++;
                boolean inReach = s.canReach(base, chopReach(), CHOP_DY);
                Status st = inReach && ticks >= Balance.LUMBER_APPROACH_TICKS ? Status.DONE : walk.tick(s);
                if (st == Status.RUNNING) return st;
                walk.stop(s);
                if (st == Status.FAILED && !inReach) return giveUp(s);
                chopping = true;
            }
            Status st = chop.tick(s);
            return st == Status.FAILED ? giveUp(s) : st;
        }

        private Status giveUp(SettlerEntity s) {
            resting.put(base, s.level().getGameTime() + Balance.LUMBER_TREE_REST_TICKS);
            return Status.FAILED;
        }

        @Override
        public void stop(SettlerEntity s) {
            walk.stop(s);
            chop.stop(s);
        }
    }

    private final class Chop implements Task {
        private final BlockPos base;
        private final boolean replant;
        private int ticks;
        private int needed = -1;
        private List<BlockPos> logs;

        Chop(BlockPos base, boolean replant) {
            this.base = base;
            this.replant = replant;
        }

        @Override
        public Status tick(SettlerEntity s) {
            ServerLevel level = (ServerLevel) s.level();
            BlockState baseState = level.getBlockState(base);
            if (!baseState.is(BlockTags.LOGS)) return Status.DONE;
            if (!s.canReach(base, chopReach(), CHOP_DY) && !s.hopNear(base)) return Status.FAILED;
            if (logs == null) {
                logs = connectedLogs(level, base);
                if (countLeaves(level, logs) < 2 && !isPillar(level, logs, base)) {
                    ignored.add(base);
                    return Status.FAILED;
                }
                float tool = Math.max(1f, s.getMainHandItem().getDestroySpeed(baseState));
                int lvl = s.level(s.professionId());
                // Level 1: 4.0x slower (4x needed ticks).
                // Level 5: 2.0x slower (2x needed ticks).
                float slowFactor = Math.max(1.5f, 4.0f - 0.5f * (lvl - 1));
                needed = (int) (((40 + logs.size() * 10) * slowFactor) / (s.workSpeed() * (0.6f + tool * 0.25f)));
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(Vec3.atCenterOf(base));
            if (++ticks % 6 == 1) {
                s.swingArm(InteractionHand.MAIN_HAND);
                io.github.operagtx.hearthholm.town.Fx.chop(level, base, baseState);
            }
            level.destroyBlockProgress(s.getId(), base, Math.min(9, ticks * 10 / Math.max(1, needed)));
            if (ticks < needed) return Status.RUNNING;
            level.destroyBlockProgress(s.getId(), base, -1);
            fell(s, level, baseState);
            return Status.DONE;
        }

        private void fell(SettlerEntity s, ServerLevel level, BlockState baseState) {
            ToolKit.equipForBlockOrHand(s, baseState);
            ItemStack tool = s.getMainHandItem();
            boolean hasAxe = ToolKit.Kind.AXE.matches(tool);
            Block saplingHint = null;
            int n = 0;
            Set<BlockPos> leaves = leavesAround(level, logs);
            for (BlockPos p : logs) {
                BlockState st = level.getBlockState(p);
                s.store(Block.getDrops(st, level, p, null, s, hasAxe ? tool : ItemStack.EMPTY));
                if (n++ % 3 == 0) level.destroyBlock(p, false, s); else level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }
            for (BlockPos p : leaves) {
                BlockState st = level.getBlockState(p);
                for (ItemStack d : Block.getDrops(st, level, p, null, s, ItemStack.EMPTY)) {
                    if (saplingHint == null && d.is(ItemTags.SAPLINGS) && d.getItem() instanceof BlockItem bi) saplingHint = bi.getBlock();
                    if (SeedPolicy.isSapling(d.getItem())) {
                        int allow = saplingAllowance(level, d.getItem(), d.getCount());
                        if (allow > 0) s.store(d.split(allow));
                        if (!d.isEmpty()) Block.popResource(level, p, d);
                    } else {
                        s.store(d);
                    }
                }
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }
            level.playSound(null, base, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 0.5f, 0.7f);
            if (hasAxe && tool.isDamageableItem()) tool.hurtAndBreak(Math.max(1, logs.size() / 2), s, EquipmentSlot.MAINHAND);
            if (replant && level.getBlockState(base).isAir() && isTreeGround(level.getBlockState(base.below()))) {
                ItemStack sap = ItemStack.EMPTY;
                for (ItemStack st : s.inventory().getItems()) {
                    if (st.is(ItemTags.SAPLINGS) && (saplingHint == null || (st.getItem() instanceof BlockItem bi && bi.getBlock() == saplingHint))) { sap = st; break; }
                }
                if (sap.isEmpty()) for (ItemStack st : s.inventory().getItems()) if (st.is(ItemTags.SAPLINGS)) { sap = st; break; }
                if (!sap.isEmpty() && sap.getItem() instanceof BlockItem bi) {
                    level.setBlock(base, bi.getBlock().defaultBlockState(), 3);
                    sap.shrink(1);
                    s.inventory().setChanged();
                }
            }
            s.gainXp(Math.max(1, logs.size() / 2));
            Settlement st = s.settlement();
            if (st != null) {
                st.count("logs", logs.size());
                st.addRenown(Math.max(1, logs.size() / 12));
                SettlementService.markDirty(s);
            }
        }
    }

    static boolean isPillar(ServerLevel level, List<BlockPos> logs, BlockPos base) {
        if (logs.isEmpty() || logs.size() > 32) return false;
        if (!isTreeGround(level.getBlockState(base.below()))) return false;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : logs) {
            minX = Math.min(minX, p.getX());
            maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ());
            maxZ = Math.max(maxZ, p.getZ());
        }
        if (maxX - minX > 4 || maxZ - minZ > 4) return false;
        for (BlockPos p : logs) {
            for (BlockPos adj : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 0, 1))) {
                BlockState st = level.getBlockState(adj);
                if (st.is(BlockTags.BEDS) || st.is(BlockTags.DOORS) || st.is(BlockTags.WALLS) || st.is(Blocks.CHEST) || st.is(Blocks.BARREL)) {
                    return false;
                }
            }
        }
        return true;
    }

    static List<BlockPos> connectedLogs(ServerLevel level, BlockPos base) {
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        q.add(base);
        seen.add(base);
        while (!q.isEmpty() && out.size() < 256) {
            BlockPos p = q.poll();
            out.add(p);
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = p.offset(dx, dy, dz);
                        if (Math.abs(n.getX() - base.getX()) > 8 || Math.abs(n.getZ() - base.getZ()) > 8 || n.getY() < base.getY() - 2 || n.getY() - base.getY() > 32) continue;
                        if (seen.add(n) && level.getBlockState(n).is(BlockTags.LOGS)) q.add(n);
                    }
        }
        return out;
    }

    static int countLeaves(ServerLevel level, List<BlockPos> logs) {
        int n = 0;
        for (BlockPos p : logs)
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                BlockState st = level.getBlockState(q);
                if (st.getBlock() instanceof LeavesBlock && !st.getValue(LeavesBlock.PERSISTENT) && ++n >= 3) return n;
            }
        return n;
    }

    static Set<BlockPos> leavesAround(ServerLevel level, List<BlockPos> logs) {
        Set<BlockPos> logSet = new HashSet<>(logs);
        Set<BlockPos> out = new HashSet<>();
        for (BlockPos p : logs)
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-3, -2, -3), p.offset(3, 3, 3))) {
                if (out.size() > 800) return out;
                BlockState st = level.getBlockState(q);
                if (st.getBlock() instanceof LeavesBlock && !st.getValue(LeavesBlock.PERSISTENT)) {
                    boolean belongsToOther = false;
                    for (BlockPos adj : BlockPos.betweenClosed(q.offset(-2, -2, -2), q.offset(2, 2, 2))) {
                        if (!logSet.contains(adj) && level.getBlockState(adj).is(BlockTags.LOGS)) {
                            belongsToOther = true;
                            break;
                        }
                    }
                    if (!belongsToOther) out.add(q.immutable());
                }
            }
        return out;
    }
}
