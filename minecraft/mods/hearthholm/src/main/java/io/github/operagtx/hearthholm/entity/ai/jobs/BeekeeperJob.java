package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Run;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * The Beekeeper (Пчеловод): tends beehives and bee nests inside the marked 50x50 apiary zone.
 * - Safely harvests honeycomb from full beehives/nests (HONEY_LEVEL >= 5) without angering bees.
 * - Breeds bees up to available hive capacity and the configured bee_limit using flowers from storage,
 *   gently luring bees toward the beekeeper while holding flowers.
 * - Collects dropped honeycomb and deposits it into storage so Innkeepers can bake Honey Pies and
 *   Healers can brew honey-infused healing salves.
 * - Active beehives in the apiary zone also accelerate nearby crop growth (see {@code ApiaryEcology}).
 */
public final class BeekeeperJob extends SiteJob {
    /** 6-block reach so beekeepers tend hives, breed bees, and collect drops cleanly over closed apiary fences. */
    public static final double INTERACT_REACH = 6.0;
    public static final double INTERACT_REACH_SQR = INTERACT_REACH * INTERACT_REACH;

    private long nextFlowerSay;
    // wave S1: the hive / chest block scans (up to 30 x 30 x 15 blocks) run at most every Balance.BEEKEEPER_SCAN_TICKS, or at once when the marker / zone changes
    private List<BlockPos> hiveCache = List.of();
    private long nextHiveScan;
    private int hiveKey;
    private List<BlockPos> chestCache = List.of();
    private long nextChestScan;
    private int chestKey;

    public BeekeeperJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.APIARY_ID);
    }

    @Override
    protected String toolKey() {
        return "shears";
    }

    @Override
    protected boolean requiresTool() {
        return false;
    }

    @Override
    public int shiftEndKeep(SettlerEntity s, ItemStack st, int alreadyKept) {
        if (isFlower(st)) return Math.max(0, 16 - alreadyKept);
        return 0;
    }

    public static boolean isFlower(ItemStack st) {
        if (st.isEmpty()) return false;
        return st.is(ItemTags.BEE_FOOD)
                || st.is(Items.DANDELION) || st.is(Items.POPPY) || st.is(Items.BLUE_ORCHID)
                || st.is(Items.ALLIUM) || st.is(Items.AZURE_BLUET) || st.is(Items.OXEYE_DAISY)
                || st.is(Items.CORNFLOWER) || st.is(Items.LILY_OF_THE_VALLEY) || st.is(Items.SUNFLOWER)
                || st.is(Items.LILAC) || st.is(Items.ROSE_BUSH) || st.is(Items.PEONY);
    }

    /** Looks in site chests within 8 blocks of the apiary marker, inside the zone, plus settlement warehouse. */
    @Override
    protected List<BlockPos> dropOffs() {
        List<BlockPos> out = new ArrayList<>();
        WorkSiteBlockEntity w = site();
        if (w != null) out.addAll(siteChests(w));
        out.addAll(storage());
        return out;
    }

    /** Wave S1: chests by the marker and inside the zone, rescanned at most every {@code Balance.BEEKEEPER_SCAN_TICKS} (the old version walked the whole zone on every call). */
    private List<BlockPos> siteChests(WorkSiteBlockEntity w) {
        long now = settler.level().getGameTime();
        int key = scanKey(w);
        Settlement st = settler.settlement();
        if (now < nextChestScan && key == chestKey) {
            List<BlockPos> live = new ArrayList<>(chestCache.size());
            for (BlockPos p : chestCache) {
                if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, p)
                        && settler.level().getBlockEntity(p) instanceof Container) live.add(p);
            }
            return live;
        }
        nextChestScan = now + Balance.BEEKEEPER_SCAN_TICKS;
        chestKey = key;
        List<BlockPos> out = new ArrayList<>(chestsNear(w.getBlockPos(), 8));
        if (w.hasZone() && !w.zone().isEmpty()) {
            AABB zb = w.zone().bounds(w.getBlockPos().getY() - 4, w.getBlockPos().getY() + 4);
            if (zb != null) {
                for (BlockPos p : BlockPos.betweenClosed(
                        BlockPos.containing(zb.minX, zb.minY, zb.minZ),
                        BlockPos.containing(zb.maxX, zb.maxY, zb.maxZ))) {
                    if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, p)
                            && settler.level().getBlockEntity(p) instanceof Container && !out.contains(p)) {
                        out.add(p.immutable());
                    }
                }
            }
        }
        chestCache = out;
        return new ArrayList<>(out);
    }

    private static int scanKey(WorkSiteBlockEntity w) {
        return w.getBlockPos().hashCode() * 31 + (w.hasZone() && !w.zone().isEmpty() ? w.zone().contentHash() : 0);
    }

    /** Wave S1: every beehive / bee nest inside the zone; the block scan is cached, the cached positions are re-checked on every call. */
    private List<BlockPos> hivesInZone(ServerLevel level, WorkSiteBlockEntity w, AABB zb, Predicate<BlockPos> inZone) {
        long now = level.getGameTime();
        int key = scanKey(w);
        if (now >= nextHiveScan || key != hiveKey) {
            nextHiveScan = now + Balance.BEEKEEPER_SCAN_TICKS;
            hiveKey = key;
            List<BlockPos> found = new ArrayList<>();
            int minX = (int) Math.floor(zb.minX), maxX = (int) Math.floor(zb.maxX);
            int minY = Math.max(level.getMinY(), w.getBlockPos().getY() - 6);
            int maxY = Math.min(level.getMaxY() - 1, w.getBlockPos().getY() + 8);
            int minZ = (int) Math.floor(zb.minZ), maxZ = (int) Math.floor(zb.maxZ);
            for (BlockPos p : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
                if (!inZone.test(p)) continue;
                if (level.getBlockState(p).getBlock() instanceof BeehiveBlock) found.add(p.immutable());
            }
            hiveCache = found;
        }
        List<BlockPos> live = new ArrayList<>(hiveCache.size());
        for (BlockPos p : hiveCache) if (level.getBlockState(p).getBlock() instanceof BeehiveBlock) live.add(p);
        return live;
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        WorkSiteBlockEntity w = claim();
        if (w == null) return new Wait(100);

        if (pocketsFull()) {
            Task dep = depositTrip(st -> BaseJob.keptGear(s, st) || st.is(Items.SHEARS) || isFlower(st));
            return dep == null ? new Wait(100) : dep;
        }

        boolean hasCustomZone = w.hasZone() && !w.zone().isEmpty();
        AABB zb = hasCustomZone
                ? w.zone().bounds(w.getBlockPos().getY() - 8, w.getBlockPos().getY() + 10)
                : new AABB(w.getBlockPos()).inflate(16, 8, 16);
        if (zb == null) {
            s.setStatus("need_zone");
            return new Wait(100, Vec3.atCenterOf(w.getBlockPos()));
        }

        Predicate<BlockPos> inZone = p -> hasCustomZone
                ? w.zone().containsColumn(p.getX(), p.getZ())
                : p.closerThan(w.getBlockPos(), 16.5);

        // 1. Collect loose honeycomb drops inside the apiary zone (up to 6 blocks over closed fences)
        List<ItemEntity> drops = s.level().getEntitiesOfClass(ItemEntity.class, zb,
                e -> e.isAlive() && !e.getItem().isEmpty()
                        && (e.getItem().is(Items.HONEYCOMB) || e.getItem().is(Items.HONEY_BOTTLE))
                        && inZone.test(e.blockPosition()));
        if (!drops.isEmpty()) {
            ItemEntity drop = Collections.min(drops, Comparator.comparingDouble(e -> e.distanceToSqr(s)));
            if (drop.distanceToSqr(s) <= INTERACT_REACH_SQR) {
                pickUpDrops(s);
            } else {
                s.setStatus("collecting");
                return new Sequence(new MoveTo(drop.position(), 5.2, 0.55).noHop(), new Run(BeekeeperJob::pickUpDrops));
            }
        }

        // 2. Beehives and bee nests inside the zone (wave S1: cached block scan)
        ServerLevel level = (ServerLevel) s.level();
        List<BlockPos> allHives = hivesInZone(level, w, zb, inZone);
        List<BlockPos> fullHives = new ArrayList<>();
        for (BlockPos p : allHives) {
            if (level.getBlockState(p).getValue(BeehiveBlock.HONEY_LEVEL) >= BeehiveBlock.MAX_HONEY_LEVELS
                    && io.github.operagtx.hearthholm.perf.Reservations.free(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.HIVE, p.asLong())) fullHives.add(p);   // PERF2
        }

        // 3. Harvest full hives safely (prefer shears if available; gentle gloved harvest otherwise)
        if (!fullHives.isEmpty()) {
            boolean hasShears = s.getMainHandItem().is(Items.SHEARS) || s.count(st -> st.is(Items.SHEARS)) > 0;
            if (!hasShears) {
                Task getShears = fetch(st -> st.is(Items.SHEARS), 1, "fetching_tool");
                if (getShears != null) return getShears;
            }
            BlockPos targetHive = Collections.min(fullHives, Comparator.comparingDouble(p -> p.distToCenterSqr(s.position())));
            s.equipFromPockets(st -> st.is(Items.SHEARS));
            io.github.operagtx.hearthholm.perf.Reservations.reserve(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.HIVE, targetHive.asLong(), 1200);
            s.setStatus("harvesting_honey");
            return new Sequence(MoveTo.block(targetHive, 5.2).noHop(), new HarvestHiveTask(targetHive));
        }

        // 4. Breed bees within hive capacity and configured bee_limit using flowers from storage
        int configuredLimit = w.option("bee_limit");
        int hiveCapacity = allHives.isEmpty() ? configuredLimit : Math.min(configuredLimit, Math.max(2, allHives.size() * 3));
        List<Bee> bees = s.level().getEntitiesOfClass(Bee.class, zb,
                b -> b.isAlive() && inZone.test(b.blockPosition()));
        if (bees.size() < hiveCapacity) {
            List<Bee> breedable = bees.stream()
                    .filter(b -> !b.isBaby() && b.getAge() == 0 && !b.isInLove())
                    .toList();
            if (breedable.size() >= 1 && bees.stream().filter(b -> !b.isBaby()).count() >= 2) {
                boolean hasFlower = isFlower(s.getMainHandItem()) || s.count(BeekeeperJob::isFlower) > 0;
                if (hasFlower) {
                    Bee target = Collections.min(breedable, Comparator.comparingDouble(b -> b.distanceToSqr(s)));
                    s.equipFromPockets(BeekeeperJob::isFlower);
                    s.setStatus("breeding_bees");
                    return new BreedBeeTask(target, bees);
                } else {
                    Task f = fetch(BeekeeperJob::isFlower, 16, "fetching_flowers");
                    if (f != null) return f;
                    long now = s.level().getGameTime();
                    if (now >= nextFlowerSay) {
                        nextFlowerSay = now + 600;
                        io.github.operagtx.hearthholm.social.Social.say(s, "need_flowers", 99);
                    }
                    s.setStatus("need_flowers");
                }
            }
        }

        // 5. Honeycomb and honey stay in the pockets until they are full (above) or the shift ends (ShiftEndActivity)

        // 6. Patrol / tend peacefully near hives or marker
        s.setStatus("tending_bees");
        BlockPos watch = allHives.isEmpty() ? w.getBlockPos() : allHives.get(s.getRandom().nextInt(allHives.size()));
        if (s.blockPosition().distSqr(watch) > 36) {
            return MoveTo.block(watch, 5.2).noHop();
        }
        return new Wait(80, Vec3.atCenterOf(watch));
    }

    public static void pickUpDrops(SettlerEntity s) {
        boolean picked = false;
        for (ItemEntity e : s.level().getEntitiesOfClass(ItemEntity.class, s.getBoundingBox().inflate(INTERACT_REACH), ItemEntity::isAlive)) {
            if (!e.getItem().is(Items.HONEYCOMB) && !e.getItem().is(Items.HONEY_BOTTLE)) continue;
            ItemStack rest = s.inventory().addItem(e.getItem().copy());
            if (rest.isEmpty()) { e.discard(); picked = true; }
            else { e.setItem(rest); picked = true; }
        }
        if (picked) {
            s.level().playSound(null, s.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.3f, 1.4f);
        }
    }

    /** Safely harvests honeycomb from a full beehive without angering bees. */
    private static final class HarvestHiveTask implements Task {
        private final BlockPos hivePos;
        private int ticks;

        HarvestHiveTask(BlockPos hivePos) {
            this.hivePos = hivePos;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!(s.level() instanceof ServerLevel sl)) return Status.FAILED;
            BlockState state = sl.getBlockState(hivePos);
            if (!(state.getBlock() instanceof BeehiveBlock)) return Status.DONE;
            if (state.getValue(BeehiveBlock.HONEY_LEVEL) < BeehiveBlock.MAX_HONEY_LEVELS) return Status.DONE;

            Vec3 center = Vec3.atCenterOf(hivePos);
            s.getNavigation().stop();
            s.getLookControl().setLookAt(center.x, center.y, center.z);
            ticks++;
            if (ticks % 10 == 1) s.swingArm(InteractionHand.MAIN_HAND);
            if (ticks % 8 == 0) {
                sl.sendParticles(ParticleTypes.SMOKE, center.x, center.y + 0.4, center.z, 2, 0.25, 0.15, 0.25, 0.01);
            }
            boolean hasShears = s.getMainHandItem().is(Items.SHEARS);
            int duration = Math.max(16, Math.round((hasShears ? 24 : 40) / s.workSpeed()));
            if (ticks < duration) return Status.RUNNING;

            // Reset honey level gently without angering bees
            sl.setBlock(hivePos, state.setValue(BeehiveBlock.HONEY_LEVEL, 0), 3);
            sl.playSound(null, hivePos, SoundEvents.BEEHIVE_SHEAR, SoundSource.BLOCKS, 1.0f, 1.0f);
            sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, center.x, center.y + 0.5, center.z, 6, 0.35, 0.3, 0.35, 0.04);

            // Calm any nearby bees so the skilled beekeeper never triggers a swarm
            for (Bee b : sl.getEntitiesOfClass(Bee.class, new AABB(hivePos).inflate(10))) {
                b.stopBeingAngry();
            }

            // Store harvested honeycomb directly in pockets (drop overflow if pockets are full)
            ItemStack comb = new ItemStack(Items.HONEYCOMB, 3);
            ItemStack leftover = s.inventory().addItem(comb);
            if (!leftover.isEmpty()) {
                net.minecraft.world.level.block.Block.popResource(sl, hivePos, leftover);
            }
            if (hasShears) {
                s.getMainHandItem().hurtAndBreak(1, s, EquipmentSlot.MAINHAND);
            }
            s.gainXp(2);
            return Status.DONE;
        }
    }

    /** Lures and feeds a bee with a flower from the beekeeper's hand. */
    private static final class BreedBeeTask implements Task {
        private final Bee target;
        private final List<Bee> nearbyBees;
        private int ticks;
        private int stuckTicks;
        private int detourAttempt;
        private Vec3 lastPos;

        BreedBeeTask(Bee target, List<Bee> nearbyBees) {
            this.target = target;
            this.nearbyBees = nearbyBees;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive() || target.isInLove() || target.isBaby()) return Status.DONE;
            s.equipFromPockets(BeekeeperJob::isFlower);
            if (!BeekeeperJob.isFlower(s.getMainHandItem()) && s.count(BeekeeperJob::isFlower) <= 0) {
                return Status.FAILED;
            }

            // Gently lure nearby breedable bees toward the beekeeper while holding flowers
            if (ticks % 10 == 0) {
                for (Bee b : nearbyBees) {
                    if (b.isAlive() && !b.isBaby() && !b.isInLove() && b.getAge() == 0 && b.distanceToSqr(s) <= 144.0) {
                        b.getLookControl().setLookAt(s, 30f, 30f);
                        b.getNavigation().moveTo(s, 1.15);
                    }
                }
            }

            double distSq = s.distanceToSqr(target);
            if (distSq > INTERACT_REACH_SQR) {
                if (ticks % 16 == 0 || s.getNavigation().isDone()) {
                    Path alt = SmartRouting.findReachableApproach(s, target.position(), 5);
                    if (alt != null) {
                        s.getNavigation().moveTo(alt, 0.58 * s.moveFactor());
                    } else {
                        s.getNavigation().moveTo(target, 0.55 * s.moveFactor());
                    }
                }
                return ++ticks > 400 ? Status.FAILED : Status.RUNNING;
            }

            s.getNavigation().stop();
            s.getLookControl().setLookAt(target, 30f, 30f);

            ItemStack hand = s.getMainHandItem();
            ItemStack consumed;
            if (isFlower(hand)) {
                consumed = hand.split(1);
                if (hand.isEmpty()) s.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            } else {
                consumed = s.takeFirst(BeekeeperJob::isFlower, 1);
            }
            if (consumed.isEmpty()) return Status.FAILED;

            s.swingArm(InteractionHand.MAIN_HAND);
            target.setInLove(null);
            target.level().broadcastEntityEvent(target, (byte) 18);
            target.playSound(SoundEvents.GENERIC_EAT.value(), 0.7f, 1.3f);
            if (s.level() instanceof ServerLevel sl) {
                sl.sendParticles(ParticleTypes.HEART, target.getX(), target.getY() + 0.4, target.getZ(), 4, 0.25, 0.2, 0.25, 0.02);
            }
            s.gainXp(2);
            return Status.DONE;
        }
    }
}
