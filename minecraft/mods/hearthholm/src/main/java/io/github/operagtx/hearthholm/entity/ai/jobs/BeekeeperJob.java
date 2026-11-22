package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Run;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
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
    private long nextFlowerSay;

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
        return st.is(ItemTags.BEE_FOOD) || st.is(ItemTags.FLOWERS)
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
        if (w != null) {
            out.addAll(chestsNear(w.getBlockPos(), 8));
            if (w.hasZone() && !w.zone().isEmpty()) {
                AABB zb = w.zone().bounds(w.getBlockPos().getY() - 4, w.getBlockPos().getY() + 4);
                if (zb != null) {
                    for (BlockPos p : BlockPos.betweenClosed(
                            BlockPos.containing(zb.minX, zb.minY, zb.minZ),
                            BlockPos.containing(zb.maxX, zb.maxY, zb.maxZ))) {
                        if (settler.level().getBlockEntity(p) instanceof Container && !out.contains(p)) {
                            out.add(p.immutable());
                        }
                    }
                }
            }
        }
        out.addAll(storage());
        return out;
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

        // 1. Collect loose honeycomb drops inside the apiary zone
        List<ItemEntity> drops = s.level().getEntitiesOfClass(ItemEntity.class, zb,
                e -> e.isAlive() && !e.getItem().isEmpty()
                        && (e.getItem().is(Items.HONEYCOMB) || e.getItem().is(Items.HONEY_BOTTLE))
                        && inZone.test(e.blockPosition()));
        if (!drops.isEmpty()) {
            ItemEntity drop = Collections.min(drops, Comparator.comparingDouble(e -> e.distanceToSqr(s)));
            if (drop.distanceToSqr(s) <= 5.0) {
                pickUpDrops(s);
            } else {
                s.setStatus("collecting");
                return new Sequence(new MoveTo(drop.position(), 1.8, 0.55), new Run(BeekeeperJob::pickUpDrops));
            }
        }

        // 2. Scan beehives and bee nests inside the zone
        List<BlockPos> allHives = new ArrayList<>();
        List<BlockPos> fullHives = new ArrayList<>();
        int minX = (int) Math.floor(zb.minX), maxX = (int) Math.floor(zb.maxX);
        int minY = Math.max(s.level().getMinY(), w.getBlockPos().getY() - 6);
        int maxY = Math.min(s.level().getMaxY() - 1, w.getBlockPos().getY() + 8);
        int minZ = (int) Math.floor(zb.minZ), maxZ = (int) Math.floor(zb.maxZ);
        for (BlockPos p : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (!inZone.test(p)) continue;
            BlockState st = s.level().getBlockState(p);
            if (st.getBlock() instanceof BeehiveBlock) {
                BlockPos imm = p.immutable();
                allHives.add(imm);
                if (st.getValue(BeehiveBlock.HONEY_LEVEL) >= BeehiveBlock.MAX_HONEY_LEVELS) {
                    fullHives.add(imm);
                }
            }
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
            s.setStatus("harvesting_honey");
            return new Sequence(MoveTo.block(targetHive, 2.5), new HarvestHiveTask(targetHive));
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

        // 5. Deliver harvested honeycomb to warehouse / site chests
        if (s.count(st -> st.is(Items.HONEYCOMB) || st.is(Items.HONEY_BOTTLE)) > 0) {
            Task dep = depositTrip(st -> BaseJob.keptGear(s, st) || st.is(Items.SHEARS) || isFlower(st));
            if (dep != null) {
                s.setStatus("delivering_goods");
                return dep;
            }
        }

        // 6. Patrol / tend peacefully near hives or marker
        s.setStatus("tending_bees");
        BlockPos watch = allHives.isEmpty() ? w.getBlockPos() : allHives.get(s.getRandom().nextInt(allHives.size()));
        if (s.blockPosition().distSqr(watch) > 25) {
            return MoveTo.block(watch, 2.5);
        }
        return new Wait(80, Vec3.atCenterOf(watch));
    }

    public static void pickUpDrops(SettlerEntity s) {
        boolean picked = false;
        for (ItemEntity e : s.level().getEntitiesOfClass(ItemEntity.class, s.getBoundingBox().inflate(3.0), ItemEntity::isAlive)) {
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
            if (distSq > 9.0) {
                if (lastPos == null) lastPos = s.position();
                if (s.position().distanceToSqr(lastPos) < 0.04) {
                    stuckTicks++;
                } else {
                    stuckTicks = 0;
                    lastPos = s.position();
                }
                if (stuckTicks > 25 && stuckTicks % 25 == 0) {
                    BlockPos detour = SmartRouting.findDetourWaypoint(s, target.position(), detourAttempt++);
                    if (detour != null) {
                        s.getNavigation().moveTo(detour.getX() + 0.5, detour.getY(), detour.getZ() + 0.5, 0.6 * s.moveFactor());
                    } else {
                        Path alt = SmartRouting.findReachableApproach(s, target.position(), 2);
                        if (alt != null) s.getNavigation().moveTo(alt, 0.6 * s.moveFactor());
                    }
                } else if (ticks % 10 == 0) {
                    s.getNavigation().moveTo(target, 0.55 * s.moveFactor());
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
