package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.SeedPolicy;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.world.Seasons;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tills the field around the farm marker, sows, harvests ripe crops, replants and fertilizes growing crops.
 * <p>Wave S1 seed budget (per seed type): the farmer keeps a planting reserve ({@link #reserve}, pocket + farm chest) and hands the rest to the warehouse
 * only while it holds fewer than {@link SeedPolicy#cap} of that item. Beyond that the surplus is composted into bone meal when a composter stands in the field,
 * else it is left lying where it fell (it despawns) - it is never picked up in the first place.</p>
 */
public final class FarmerJob extends SiteJob {
    private static final List<Item> SEEDS = List.of(Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO, Items.BEETROOT_SEEDS);
    private static final Set<Item> SEED_SET = Set.copyOf(SEEDS);
    private static final List<Item> COMPOSTABLE_SEEDS = List.of(
            Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS, Items.PUMPKIN_SEEDS,
            Items.MELON_SEEDS, Items.TORCHFLOWER_SEEDS, Items.PITCHER_POD);
    private static final int COMPOST_BATCH_TRIGGER = 16;
    private static final int COMPOST_BONE_MEAL_CAP = 16;
    /** Wave S1: with a composter in the field the farmer still picks up this many seeds above his limit (they are composted next). */
    private static final int COMPOST_PICKUP_BUFFER = 48;
    /** Wave S1: every item the warehouse cap applies to (seeds + carrots + potatoes + wheat). */
    private static final List<Item> CAPPED = List.of(Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS, Items.PUMPKIN_SEEDS, Items.MELON_SEEDS,
            Items.TORCHFLOWER_SEEDS, Items.PITCHER_POD, Items.CARROT, Items.POTATO, Items.WHEAT);
    private static final int CACHE_TTL = 40;

    private enum Action { HARVEST, PLANT, TILL }
    private long nextSeedFetch;
    private long nextFertilize;
    private final Map<Item, Integer> roomCache = new HashMap<>(), chestCache = new HashMap<>();
    private long cacheUntil;

    private List<BlockPos> grounds = List.of();
    private long nextGroundScan;
    private int groundZoneHash;

    private @Nullable BlockPos cachedComposter;
    private long nextComposterScan;
    private boolean compostingBatch;

    public FarmerJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.FARM_ID);
    }

    @Override
    protected String toolKey() { return "hoe"; }

    @Override
    public int shiftEndKeep(SettlerEntity s, ItemStack st, int alreadyKept) {
        if (st.is(Items.BONE_MEAL)) return Math.max(0, 64 - alreadyKept);
        Item item = st.getItem();
        if (!SeedPolicy.isCapped(item) || !(settler.level() instanceof ServerLevel level)) return 0;
        // wave S1: the reserve stays in the pockets; of the rest only what still fits under the warehouse cap is handed in (the remainder is shed next morning)
        int pockets = settler.count(x -> x.is(item));
        int target = Math.max(reserveFor(site(), item), pockets - room(level, item));
        return Math.max(0, target - alreadyKept);
    }

    /** Wave S1: the planting reserve per seed type (pocket + farm chest): the marker's option once the owner changed it, else {@link Balance#FARMER_SEED_RESERVE}. */
    public static int reserve(@Nullable WorkSiteBlockEntity w) {
        return w != null && w.hasOption("seed_limit") ? w.option("seed_limit") : Balance.FARMER_SEED_RESERVE;
    }

    /** Wave S1: the reserve of one item: the planting reserve for seeds and roots, none for the wheat crop (it is only a product). */
    public static int reserveFor(@Nullable WorkSiteBlockEntity w, Item item) {
        return SeedPolicy.isWheat(item) ? 0 : reserve(w);
    }

    private void refreshCaches(ServerLevel level) {
        long now = level.getGameTime();
        if (now >= cacheUntil) {
            roomCache.clear();
            chestCache.clear();
            cacheUntil = now + CACHE_TTL;
        }
    }

    /** Wave S1: how many more of {@code item} the warehouse accepts (cached for 40 ticks). */
    private int room(ServerLevel level, Item item) {
        refreshCaches(level);
        Settlement st = settler.settlement();
        if (st == null) return 0;
        return roomCache.computeIfAbsent(item, i -> SeedPolicy.room(level, st, i));
    }

    /** Wave S1: how many of {@code item} lie in the chests by the marker and the composter (cached for 40 ticks). */
    private int chestHeld(ServerLevel level, WorkSiteBlockEntity w, Item item) {
        refreshCaches(level);
        return chestCache.computeIfAbsent(item, i -> {
            int n = 0;
            for (BlockPos cp : farmChests(w.getBlockPos(), findComposter(level, w))) {
                if (level.getBlockEntity(cp) instanceof Container c) n += Storage.count(List.of(c), st -> st.is(i));
            }
            return n;
        });
    }

    /** Wave S1: most of {@code item} the farmer may hold in pockets + farm chests: the reserve plus what the warehouse can still take. */
    private int limit(ServerLevel level, WorkSiteBlockEntity w, Item item) {
        return reserveFor(w, item) + Math.min(room(level, item), 100_000);
    }

    /** Wave S1: of a harvested stack the farmer picks up only what fits his limit (plus the compost buffer for seeds when a composter stands by). */
    private int pickupAllowance(ServerLevel level, WorkSiteBlockEntity w, Item item, int count) {
        if (!SeedPolicy.isCapped(item)) return count;
        int held = settler.count(st -> st.is(item)) + chestHeld(level, w, item);
        int allow = limit(level, w, item) - held;
        if (SeedPolicy.isSeed(item)) return count;   // wave R3: every seed is picked up - the surplus becomes bone meal
        return Math.max(0, Math.min(count, allow));
    }

    /**
     * Wave S1: pockets must not carry more than the farmer's limit (reserve + warehouse room, with a composter the buffer twice over): the rest is
     * put down where he stands and despawns. {@code strict} (before a deposit trip) drops everything above the limit so the cap can never be exceeded.
     */
    private void shedSurplus(ServerLevel level, WorkSiteBlockEntity w, boolean strict) {
        boolean composter = findComposter(level, w) != null;
        for (Item item : CAPPED) {
            int pockets = settler.count(st -> st.is(item));
            if (pockets <= reserveFor(w, item)) continue;
            int allowed = limit(level, w, item) + (!strict && composter && SeedPolicy.isSeed(item) ? 2 * COMPOST_PICKUP_BUFFER : 0);
            int drop = Math.min(pockets, pockets + chestHeld(level, w, item) - allowed);
            while (drop > 0) {
                ItemStack out = settler.takeFirst(st -> st.is(item), drop);
                if (out.isEmpty()) break;
                drop -= out.getCount();
                compostByHand(level, out);   // wave R3: nothing is thrown away - the surplus rots into bone meal
            }
        }
    }

    /** Wave R3: compost layers gathered by hand (no composter): vanilla odds per item, seven layers make one bone meal. */
    private float handCompost;

    private void compostByHand(ServerLevel level, ItemStack st) {
        float odds = SeedPolicy.isSeed(st.getItem()) || SeedPolicy.isSapling(st.getItem()) ? 0.3f : 0.65f;
        handCompost += odds * st.getCount();
        int meal = (int) (handCompost / 7f);
        if (meal <= 0) return;
        handCompost -= meal * 7f;
        settler.store(new ItemStack(Items.BONE_MEAL, meal));
        level.playSound(null, settler.blockPosition(), SoundEvents.COMPOSTER_READY, SoundSource.BLOCKS, 0.6f, 1.0f);
        Settlement st2 = settler.settlement();
        if (st2 != null) st2.count("compost_by_hand", meal);
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        WorkSiteBlockEntity w = claim();
        if (w == null) return new Wait(100);
        Task tool = toolTrip();
        if (tool != null) return tool;

        ServerLevel level = (ServerLevel) s.level();
        BlockPos center = w.getBlockPos();
        BlockPos composter = findComposter(level, w);
        shedSurplus(level, w, false);
        int boneMealInPockets = s.count(st -> st.is(Items.BONE_MEAL));
        int totalExcess = composter != null ? totalExcessSeeds(level, w, composter) : 0;

        // 1. Top priority: batched composting & harvesting ready Bone Meal so fast crops never starve composting
        if (composter != null) {
            BlockState cs = level.getBlockState(composter);
            if (cs.is(Blocks.COMPOSTER)) {
                int cLvl = cs.getValue(ComposterBlock.LEVEL);
                if (cLvl == ComposterBlock.READY) {
                    s.setStatus("composting");
                    return new CompostTask(composter, w);
                }
                if (boneMealInPockets >= COMPOST_BONE_MEAL_CAP || totalExcess <= 0) {
                    compostingBatch = false;
                } else if (totalExcess >= COMPOST_BATCH_TRIGGER
                        || (pocketsFull() && excessCompostSeed(level, w) != null)) {
                    compostingBatch = true;
                }
                if (compostingBatch && cLvl <= 7) {
                    if (excessCompostSeed(level, w) != null) {
                        s.setStatus("composting");
                        return new CompostTask(composter, w);
                    }
                    if (!pocketsFull()) {
                        Task pull = pullExcessSeedsFromChests(level, w, composter);
                        if (pull != null) return pull;
                    }
                    compostingBatch = false;
                }
            }
        } else {
            compostingBatch = false;
        }

        // 2. Fertilize growing crops using obtained bone meal via vanilla BoneMealItem.growCrop
        if (boneMealInPockets > 0 && level.getGameTime() >= nextFertilize) {
            BlockPos immature = findImmatureCrop(level, w);
            if (immature != null) {
                // wave S1: bone meal sparingly; R3: much faster while plenty of it piles up from the seed surplus
                nextFertilize = level.getGameTime() + (boneMealInPockets >= COMPOST_BONE_MEAL_CAP ? Balance.FARMER_BONEMEAL_INTERVAL_TICKS / 8 : Balance.FARMER_BONEMEAL_INTERVAL_TICKS);
                s.setStatus("fertilizing");
                return new FertilizeTask(immature);
            }
        }

        if (pocketsFull()) {
            // wave S1: hand in everything above the reserve, but never more than the warehouse still takes
            shedSurplus(level, w, true);
            cacheUntil = 0;
            Set<ItemStack> keep = Collections.newSetFromMap(new IdentityHashMap<>());
            Map<Item, Integer> kept = new HashMap<>();
            for (ItemStack st : s.inventory().getItems()) {
                if (st.isEmpty()) continue;
                if (st.is(Items.BONE_MEAL) || (composter != null && SeedPolicy.isSapling(st.getItem()))) { keep.add(st); continue; }
                if (!SeedPolicy.isCapped(st.getItem()) || kept.getOrDefault(st.getItem(), 0) >= reserveFor(w, st.getItem())) continue;
                kept.merge(st.getItem(), st.getCount(), Integer::sum);
                keep.add(st);
            }
            Task dep = depositTrip(keep::contains);
            return dep == null ? new Wait(200) : dep;
        }

        Item seed = chooseSeed(w);
        if (seed == null && level.getGameTime() >= nextSeedFetch) {
            nextSeedFetch = level.getGameTime() + 1200;
            int crop = w.option("crop");
            Task f = fetch(st -> crop == 0 ? SEED_SET.contains(st.getItem()) : st.is(SEEDS.get(crop - 1)), 32, "fetching_seeds");
            if (f != null) return f;
        }
        boolean hoe = ToolKit.hasTool(s, ToolKit.Kind.HOE);
        int r = w.option("radius");
        BlockPos bestPos = null;
        Action best = null;
        double bestDist = Double.MAX_VALUE;
        // wave L2: with a drawn zone (30 x 30) the candidates are the soil of its columns (rescanned every 100 ticks); without one, the old radius box
        Iterable<BlockPos> candidates = w.hasZone() ? zoneGrounds(level, center, w.zone()) : BlockPos.betweenClosed(center.offset(-r, -1, -r), center.offset(r, -1, r));
        for (BlockPos ground : candidates) {
            if (ground.getX() == center.getX() && ground.getZ() == center.getZ()) continue;
            Action a = actionFor(level, ground, seed != null, w.flag("till") && hoe);
            if (a == null && io.github.operagtx.hearthholm.skills.FieldSkills.ripe(s,level.getBlockState(ground.above()))) a = Action.HARVEST;
            if (a == null) continue;
            if (!io.github.operagtx.hearthholm.perf.Reservations.free(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.CROP, ground.asLong())) continue;   // PERF2
            double d = ground.distSqr(s.blockPosition()) + (a == Action.HARVEST ? 0 : 6);
            if (d < bestDist) { bestDist = d; bestPos = ground.immutable(); best = a; }
        }
        if (best != null) {
            io.github.operagtx.hearthholm.perf.Reservations.reserve(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.CROP, bestPos.asLong(), 600);
            s.setStatus("farming");
            return new Work(bestPos, best, seed);
        }

        // 3. Field completely tended: clear small (< COMPOST_BATCH_TRIGGER) leftover excess seeds too
        if (composter != null && totalExcess > 0 && boneMealInPockets < COMPOST_BONE_MEAL_CAP) {
            BlockState cs = level.getBlockState(composter);
            if (cs.is(Blocks.COMPOSTER) && cs.getValue(ComposterBlock.LEVEL) <= 7) {
                compostingBatch = true;
                if (excessCompostSeed(level, w) != null) {
                    s.setStatus("composting");
                    return new CompostTask(composter, w);
                }
                Task pull = pullExcessSeedsFromChests(level, w, composter);
                if (pull != null) return pull;
            }
        }

        if (!hoe && w.flag("till")) complainNoTool();   // wave I1: nothing to do without a hoe (tilling): say so
        else if (Seasons.season(level) == Seasons.Season.WINTER && !Seasons.isSheltered(level, center.above())) s.setStatus("winter_rest");
        else s.setStatus(seed == null ? "need_seeds" : "field_tended");
        return idleAt(s, Vec3.atCenterOf(center), 160);
    }

    private List<BlockPos> farmChests(BlockPos marker, @Nullable BlockPos composter) {
        java.util.LinkedHashSet<BlockPos> set = new java.util.LinkedHashSet<>(chestsNear(marker, 2));
        if (composter != null) set.addAll(chestsNear(composter, 2));
        return List.copyOf(set);
    }

    private int totalExcessSeeds(ServerLevel level, WorkSiteBlockEntity w, @Nullable BlockPos composter) {
        int total = 0;
        for (Item item : COMPOSTABLE_SEEDS) {
            int over = settler.count(st -> st.is(item)) + chestHeld(level, w, item) - limit(level, w, item);
            if (over > 0) total += over;
        }
        for (ItemStack st : settler.inventory().getItems()) {
            if (!st.isEmpty() && SeedPolicy.isSapling(st.getItem())) total += st.getCount();
        }
        Settlement settlement = settler.settlement();
        if (settlement != null) {
            for (Map.Entry<Item, Integer> e : warehouseSaplings(level, settlement).entrySet()) {
                int over = e.getValue() - Balance.SAPLING_STORAGE_CAP;
                if (over > 0) total += over;
            }
        }
        return total;
    }

    private Map<Item, Integer> warehouseSaplings(ServerLevel level, Settlement st) {
        Map<Item, Integer> counts = new HashMap<>();
        for (BlockPos p : io.github.operagtx.hearthholm.settlement.StoragePlanner.uniqueWarehousePositions(st)) {
            if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof Container c)) continue;
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack stack = c.getItem(i);
                if (!stack.isEmpty() && SeedPolicy.isSapling(stack.getItem())) {
                    counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }
        }
        return counts;
    }

    private @Nullable Task pullExcessSeedsFromChests(ServerLevel level, WorkSiteBlockEntity w, @Nullable BlockPos composter) {
        List<BlockPos> nearChests = farmChests(w.getBlockPos(), composter);
        if (!nearChests.isEmpty()) {
            for (Item item : COMPOSTABLE_SEEDS) {
                int inPockets = settler.count(st -> st.is(item));
                int inChests = 0;
                BlockPos chosenChest = null;
                for (BlockPos cp : nearChests) {
                    if (!(level.getBlockEntity(cp) instanceof Container c)) continue;
                    int count = Storage.count(List.of(c), st -> st.is(item));
                    if (count > 0) {
                        inChests += count;
                        if (chosenChest == null) chosenChest = cp;
                    }
                }
                int excess = inPockets + inChests - limit(level, w, item);
                if (excess > 0 && chosenChest != null) {
                    int toTake = Math.min(64, Math.min(inChests, excess));
                    settler.setStatus("composting");
                    return new ContainerTrip(chosenChest, (s, c) -> s.store(Storage.take(List.of(c), st -> st.is(item), toTake)));
                }
            }
        }
        Settlement settlement = settler.settlement();
        if (settlement != null) {
            Map<Item, Integer> wh = warehouseSaplings(level, settlement);
            for (Map.Entry<Item, Integer> e : wh.entrySet()) {
                int excess = e.getValue() - Balance.SAPLING_STORAGE_CAP;
                if (excess <= 0) continue;
                Item sapling = e.getKey();
                BlockPos chest = findWith(settlement.storagePositions(), st -> st.is(sapling));
                if (chest != null) {
                    int toTake = Math.min(64, excess);
                    settler.setStatus("composting");
                    return new ContainerTrip(chest, (s, c) -> s.store(Storage.take(List.of(c), st -> st.is(sapling), toTake)));
                }
            }
        }
        return null;
    }

    /** A seed type (or surplus sapling) in the farmer's pockets eligible for composting, or null. */
    private @Nullable Item excessCompostSeed(ServerLevel level, WorkSiteBlockEntity w) {
        for (Item item : COMPOSTABLE_SEEDS) {
            if (settler.count(st -> st.is(item)) > limit(level, w, item)) return item;
        }
        for (ItemStack st : settler.inventory().getItems()) {
            if (!st.isEmpty() && SeedPolicy.isSapling(st.getItem())) return st.getItem();
        }
        return null;
    }

    /** Finds the nearest composter block inside the farmer's active zone (or radius), cached for 60 ticks. */
    private @Nullable BlockPos findComposter(ServerLevel level, WorkSiteBlockEntity w) {
        long now = level.getGameTime();
        if (now < nextComposterScan) {
            if (cachedComposter != null && level.isLoaded(cachedComposter) && level.getBlockState(cachedComposter).is(Blocks.COMPOSTER)) {
                return cachedComposter;
            }
            return null;
        }
        nextComposterScan = now + 60;
        BlockPos center = w.getBlockPos();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        if (w.hasZone()) {
            WorkZone zone = w.zone();
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            BlockPos[] bestRef = {null};
            double[] distRef = {Double.MAX_VALUE};
            zone.forEachCell(WorkZone.SURFACE, (ix, iz) -> {
                for (int ox = 0; ox < zone.cell(); ox++) for (int oz = 0; oz < zone.cell(); oz++) {
                    int x = zone.blockX(ix) + ox, z = zone.blockZ(iz) + oz;
                    if (!level.hasChunkAt(mp.set(x, center.getY(), z))) continue;
                    for (int dy = -1; dy <= 2; dy++) {
                        mp.set(x, center.getY() + dy, z);
                        if (level.getBlockState(mp).is(Blocks.COMPOSTER)) {
                            double d = mp.distSqr(settler.blockPosition());
                            if (d < distRef[0]) { distRef[0] = d; bestRef[0] = mp.immutable(); }
                        }
                    }
                }
            });
            best = bestRef[0];
        } else {
            int r = w.option("radius");
            for (BlockPos p : BlockPos.betweenClosed(center.offset(-r, -1, -r), center.offset(r, 2, r))) {
                if (level.isLoaded(p) && level.getBlockState(p).is(Blocks.COMPOSTER)) {
                    double d = p.distSqr(settler.blockPosition());
                    if (d < bestDist) { bestDist = d; best = p.immutable(); }
                }
            }
        }
        cachedComposter = best;
        return best;
    }

    /** Finds the nearest growing (not yet mature) crop in the farm work area for bone-meal fertilization. */
    private @Nullable BlockPos findImmatureCrop(ServerLevel level, WorkSiteBlockEntity w) {
        BlockPos center = w.getBlockPos();
        int r = w.option("radius");
        Iterable<BlockPos> candidates = w.hasZone()
                ? zoneGrounds(level, center, w.zone())
                : BlockPos.betweenClosed(center.offset(-r, -1, -r), center.offset(r, -1, r));
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos ground : candidates) {
            BlockPos above = ground.above();
            if (!level.isLoaded(above)) continue;
            BlockState top = level.getBlockState(above);
            if (top.getBlock() instanceof CropBlock cb && !cb.isMaxAge(top)) {
                double d = above.distSqr(settler.blockPosition());
                if (d < bestDist) { bestDist = d; best = above.immutable(); }
            }
        }
        return best;
    }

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
        if (Seasons.cropGrowthPercent(level, above) <= 0) return null; // Wave N7: do not sow/till outdoor fields in winter
        BlockState g = level.getBlockState(ground);
        boolean freeAbove = top.isAir() || (top.canBeReplaced() && top.getFluidState().isEmpty());
        if (g.getBlock() instanceof FarmlandBlock) return haveSeed && top.isAir() ? Action.PLANT : null;
        if (till && freeAbove && (g.is(Blocks.DIRT) || g.is(Blocks.GRASS_BLOCK) || g.is(Blocks.DIRT_PATH))) return Action.TILL;
        return null;
    }

    /** Inserts seeds above {@code seed_limit} into the farm composter and collects produced Bone Meal. */
    private final class CompostTask implements Task {
        private final BlockPos pos;
        private final WorkSiteBlockEntity workSite;
        private final MoveTo walk;
        private int actionCooldown;
        private int waitReadyTicks;

        CompostTask(BlockPos pos, WorkSiteBlockEntity workSite) {
            this.pos = pos;
            this.workSite = workSite;
            this.walk = new MoveTo(Vec3.atBottomCenterOf(pos), 2.1, 0.6);
        }

        @Override
        public Status tick(SettlerEntity s) {
            ServerLevel level = (ServerLevel) s.level();
            BlockState cs = level.getBlockState(pos);
            if (!cs.is(Blocks.COMPOSTER)) return Status.FAILED;
            Status move = walk.tick(s);
            if (move != Status.DONE) return move;

            s.getLookControl().setLookAt(Vec3.atCenterOf(pos));
            int lvl = cs.getValue(ComposterBlock.LEVEL);
            if (lvl == ComposterBlock.READY) {
                s.swingArm(InteractionHand.MAIN_HAND);
                ComposterBlock.extractProduce(s, cs, level, pos);
                for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.5))) {
                    if (drop.isAlive() && drop.getItem().is(Items.BONE_MEAL)) {
                        s.store(drop.getItem().copy());
                        drop.discard();
                    }
                }
                s.gainXp(1);
                if (s.count(x -> x.is(Items.BONE_MEAL)) < COMPOST_BONE_MEAL_CAP
                        && excessCompostSeed(level, workSite) != null) {
                    waitReadyTicks = 0;
                    actionCooldown = 3;
                    return Status.RUNNING;
                }
                return Status.DONE;
            }
            if (lvl == 7) {
                // Vanilla insertItem schedules a 20-tick ferment transition (level 7 -> 8)
                return ++waitReadyTicks <= 35 ? Status.RUNNING : Status.DONE;
            }
            if (--actionCooldown > 0) return Status.RUNNING;
            actionCooldown = 3;

            Item seed = excessCompostSeed(level, workSite);
            if (seed == null) return Status.DONE;

            ItemStack one = s.takeFirst(st -> st.is(seed), 1);
            if (one.isEmpty()) return Status.DONE;
            s.swingArm(InteractionHand.MAIN_HAND);
            BlockState updated = ComposterBlock.insertItem(s, cs, level, one, pos);
            if (!one.isEmpty()) s.store(one);
            if (updated.getValue(ComposterBlock.LEVEL) == 7) {
                waitReadyTicks = 0;
            }
            return Status.RUNNING;
        }

        @Override
        public void stop(SettlerEntity s) { walk.stop(s); }
    }

    /** Walks to an immature crop and applies Bone Meal using vanilla {@link BoneMealItem#growCrop}. */
    private final class FertilizeTask implements Task {
        private final BlockPos cropPos;
        private final MoveTo walk;
        private int ticks;

        FertilizeTask(BlockPos cropPos) {
            this.cropPos = cropPos;
            this.walk = new MoveTo(Vec3.atBottomCenterOf(cropPos), 2.1, 0.6);
        }

        @Override
        public Status tick(SettlerEntity s) {
            Status move = walk.tick(s);
            if (move != Status.DONE) return move;
            s.getLookControl().setLookAt(Vec3.atCenterOf(cropPos));
            if (++ticks % 4 == 1) s.swingArm(InteractionHand.MAIN_HAND);
            if (ticks < 6) return Status.RUNNING;

            ServerLevel level = (ServerLevel) s.level();
            BlockState st = level.getBlockState(cropPos);
            if (!(st.getBlock() instanceof CropBlock cb) || cb.isMaxAge(st)) return Status.DONE;

            ItemStack boneMeal = s.takeFirst(x -> x.is(Items.BONE_MEAL), 1);
            if (boneMeal.isEmpty()) return Status.DONE;

            if (BoneMealItem.growCrop(boneMeal, level, cropPos)) {
                level.levelEvent(1505, cropPos, 15);
                level.playSound(null, cropPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 0.9f, 1.0f);
                s.gainXp(1);
            } else if (!boneMeal.isEmpty()) {
                s.store(boneMeal);
            }
            return Status.DONE;
        }

        @Override
        public void stop(SettlerEntity s) { walk.stop(s); }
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
                    if (io.github.operagtx.hearthholm.skills.FieldSkills.harvestFruit(s,level,above,crop)) return Status.DONE;
                    if (!(crop.getBlock() instanceof CropBlock cb) || !cb.isMaxAge(crop)) return Status.DONE;
                    List<ItemStack> drops = new java.util.ArrayList<>(Block.getDrops(crop, level, above, null, s, s.getMainHandItem()));
                    Item replantItem = crop.getBlock().asItem();
                    if (io.github.operagtx.hearthholm.settlement.ApiaryEcology.pollinatedHarvest(s.settlement(), above, drops, replantItem)   // wave U1
                            && s.getRandom().nextInt(6) == 0) io.github.operagtx.hearthholm.social.Social.say(s, "harvest_pollinated", 3);
                    io.github.operagtx.hearthholm.skills.FieldSkills.bounty(s,crop.getBlock());
                    boolean replanted = false;
                    WorkSiteBlockEntity site = site();
                    for (ItemStack d : drops) {
                        if (!replanted && d.is(replantItem)) { d.shrink(1); replanted = true; }
                        if (d.isEmpty()) continue;
                        // wave S1: seeds / roots beyond the farmer's limit are not picked up: they stay lying where they fell
                        int take = site == null ? d.getCount() : pickupAllowance(level, site, d.getItem(), d.getCount());
                        if (take > 0) s.store(d.split(take));
                        if (!d.isEmpty()) Block.popResource(level, above, d);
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
