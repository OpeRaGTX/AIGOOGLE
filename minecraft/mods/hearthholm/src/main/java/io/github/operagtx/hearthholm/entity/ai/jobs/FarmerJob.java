package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/** Tills the field around the farm marker, sows, harvests ripe crops and replants. */
public final class FarmerJob extends SiteJob {
    private static final List<Item> SEEDS = List.of(Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO, Items.BEETROOT_SEEDS);
    private static final Set<Item> SEED_SET = Set.copyOf(SEEDS);
    private enum Action { HARVEST, PLANT, TILL }
    private long nextSeedFetch;

    public FarmerJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.FARM_ID);
    }

    @Override
    protected String toolKey() { return "hoe"; }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        WorkSiteBlockEntity w = claim();
        if (w == null) return new Wait(100);
        Task tool = toolTrip();
        if (tool != null) return tool;
        if (pocketsFull()) {
            int[] kept = {0};
            Task dep = depositTrip(st -> SEED_SET.contains(st.getItem()) && kept[0]++ < 2);
            return dep == null ? new Wait(200) : dep;
        }
        ServerLevel level = (ServerLevel) s.level();
        Item seed = chooseSeed(w);
        if (seed == null && level.getGameTime() >= nextSeedFetch) {
            nextSeedFetch = level.getGameTime() + 1200;
            int crop = w.option("crop");
            Task f = fetch(st -> crop == 0 ? SEED_SET.contains(st.getItem()) : st.is(SEEDS.get(crop - 1)), 32, "fetching_seeds");
            if (f != null) return f;
        }
        boolean hoe = ToolKit.hasTool(s, ToolKit.Kind.HOE);
        BlockPos center = w.getBlockPos();
        int r = w.option("radius");
        BlockPos bestPos = null;
        Action best = null;
        double bestDist = Double.MAX_VALUE;
        // wave L2: with a drawn zone (30 x 30) the candidates are the soil of its columns (rescanned every 100 ticks); without one, the old radius box
        Iterable<BlockPos> candidates = w.hasZone() ? zoneGrounds(level, center, w.zone()) : BlockPos.betweenClosed(center.offset(-r, -1, -r), center.offset(r, -1, r));
        for (BlockPos ground : candidates) {
            if (ground.getX() == center.getX() && ground.getZ() == center.getZ()) continue;
            Action a = actionFor(level, ground, seed != null, w.flag("till") && hoe);
            if (a == null) continue;
            double d = ground.distSqr(s.blockPosition()) + (a == Action.HARVEST ? 0 : 6);
            if (d < bestDist) { bestDist = d; bestPos = ground.immutable(); best = a; }
        }
        if (best == null) {
            if (!hoe && w.flag("till")) complainNoTool();   // wave I1: nothing to do without a hoe (tilling): say so
            else s.setStatus(seed == null ? "need_seeds" : "field_tended");
            return new Wait(160, Vec3.atCenterOf(center));
        }
        s.setStatus("farming");
        return new Work(bestPos, best, seed);
    }

    private List<BlockPos> grounds = List.of();
    private long nextGroundScan;
    private int groundZoneHash;

    /**
     * Wave L2: the soil of every drawn column: farmland, dirt, grass or path at the marker's level (one below, two below or level with it), found at most every
     * 100 ticks (the zone has up to 900 columns). Crops stand on the farmland, so their ground is the same block.
     */
    private List<BlockPos> zoneGrounds(ServerLevel level, BlockPos center, WorkZone zone) {
        long now = level.getGameTime();
        if (now < nextGroundScan && zone.contentHash() == groundZoneHash) return grounds;
        nextGroundScan = now + 100;
        groundZoneHash = zone.contentHash();
        List<BlockPos> out = new java.util.ArrayList<>();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        zone.forEachCell(WorkZone.SURFACE, (ix, iz) -> {
            for (int ox = 0; ox < zone.cell(); ox++) for (int oz = 0; oz < zone.cell(); oz++) {
                int x = zone.blockX(ix) + ox, z = zone.blockZ(iz) + oz;
                if (!level.hasChunkAt(mp.set(x, center.getY(), z))) continue;
                for (int dy : new int[]{-1, -2, 0}) {
                    BlockPos g = new BlockPos(x, center.getY() + dy, z);
                    BlockState st = level.getBlockState(g);
                    if (st.getBlock() instanceof FarmlandBlock || st.is(Blocks.DIRT) || st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.DIRT_PATH)) { out.add(g); break; }
                }
            }
        });
        grounds = out;
        return grounds;
    }

    private @Nullable Item chooseSeed(WorkSiteBlockEntity w) {
        int crop = w.option("crop");
        if (crop > 0) {
            Item it = SEEDS.get(crop - 1);
            return settler.has(it) ? it : null;
        }
        Item best = null;
        int bestCount = 0;
        for (Item it : SEEDS) {
            int c = settler.count(st -> st.is(it));
            if (c > bestCount) { bestCount = c; best = it; }
        }
        return best;
    }

    private static @Nullable Action actionFor(ServerLevel level, BlockPos ground, boolean haveSeed, boolean till) {
        BlockPos above = ground.above();
        BlockState top = level.getBlockState(above);
        if (top.getBlock() instanceof CropBlock crop) return crop.isMaxAge(top) ? Action.HARVEST : null;
        BlockState g = level.getBlockState(ground);
        boolean freeAbove = top.isAir() || (top.canBeReplaced() && top.getFluidState().isEmpty());
        if (g.getBlock() instanceof FarmlandBlock) return haveSeed && top.isAir() ? Action.PLANT : null;
        if (till && freeAbove && (g.is(Blocks.DIRT) || g.is(Blocks.GRASS_BLOCK) || g.is(Blocks.DIRT_PATH))) return Action.TILL;
        return null;
    }

    private final class Work implements Task {
        private final BlockPos ground;
        private final Action action;
        private final @Nullable Item seed;
        private final MoveTo walk;
        private int ticks;

        Work(BlockPos ground, Action action, @Nullable Item seed) {
            this.ground = ground;
            this.action = action;
            this.seed = seed;
            this.walk = new MoveTo(Vec3.atBottomCenterOf(ground.above()), 1.9, 0.6);
        }

        @Override
        public Status tick(SettlerEntity s) {
            Status st = walk.tick(s);
            if (st != Status.DONE) return st;
            s.getLookControl().setLookAt(Vec3.atCenterOf(ground));
            if (++ticks % 8 == 1) s.swingArm(InteractionHand.MAIN_HAND);
            if (ticks < Math.max(6, (int) (18 / s.workSpeed()))) return Status.RUNNING;
            ServerLevel level = (ServerLevel) s.level();
            BlockPos above = ground.above();
            switch (action) {
                case HARVEST -> {
                    ToolKit.stowToolToHand(s);
                    BlockState crop = level.getBlockState(above);
                    if (!(crop.getBlock() instanceof CropBlock cb) || !cb.isMaxAge(crop)) return Status.DONE;
                    List<ItemStack> drops = Block.getDrops(crop, level, above, null, s, s.getMainHandItem());
                    Item replantItem = crop.getBlock().asItem();
                    boolean replanted = false;
                    for (ItemStack d : drops) {
                        if (!replanted && d.is(replantItem)) { d.shrink(1); replanted = true; }
                        s.store(d);
                    }
                    if (!replanted) replanted = s.takeItem(replantItem, 1);
                    level.destroyBlock(above, false, s);
                    if (replanted) level.setBlock(above, cb.getStateForAge(0), 3);
                    s.gainXp(1);
                    Settlement set = s.settlement();
                    if (set != null) {
                        set.count("crops", 1);
                        if (set.stats.getOrDefault("crops", 0) % 12 == 0) set.addRenown(1);
                        SettlementService.markDirty(s);
                    }
                }
                case PLANT -> {
                    if (seed == null || !level.getBlockState(above).isAir() || !(level.getBlockState(ground).getBlock() instanceof FarmlandBlock)) return Status.DONE;
                    if (!(seed instanceof net.minecraft.world.item.BlockItem bi)) return Status.DONE;
                    BlockState state = bi.getBlock().defaultBlockState();
                    if (!state.canSurvive(level, above) || !s.takeItem(seed, 1)) return Status.DONE;
                    level.setBlock(above, state, 3);
                    level.playSound(null, above, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 0.8f, 1f);
                }
                case TILL -> {
                    ToolKit.equipBestFromPockets(s, ToolKit.Kind.HOE);
                    BlockState top = level.getBlockState(above);
                    if (!top.isAir()) level.destroyBlock(above, true, s);
                    level.setBlock(ground, Blocks.FARMLAND.defaultBlockState(), 3);
                    level.playSound(null, ground, SoundEvents.HOE_TILL.value(), SoundSource.BLOCKS, 0.9f, 1f);
                    ItemStack hoe = s.getMainHandItem();
                    if (ToolKit.Kind.HOE.matches(hoe) && hoe.isDamageableItem()) hoe.hurtAndBreak(1, s, EquipmentSlot.MAINHAND);
                }
            }
            return Status.DONE;
        }

        @Override
        public void stop(SettlerEntity s) { walk.stop(s); }
    }

}
