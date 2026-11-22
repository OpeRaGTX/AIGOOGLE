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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * The Herder (Скотовод): tends livestock inside the marked pen zone (or default pen area).
 * - Shears all sheep with ready fleece using shears from pockets or nearby chests.
 * - Culls excess adult animals beyond the configured quota per species.
 * - Breeds animals below the quota using feed fetched from chests near the marker or warehouse.
 * - Sweeps dropped wool, leather, meat, etc. in the pen and deposits them.
 * - Retains tools and feed during shift-end unloads.
 */
public final class HerderJob extends SiteJob {
    private long nextFeedSay;
    private long nextShearSay;

    public HerderJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.HERD_ID);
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
        if (isAnyFeed(st)) return Math.max(0, 16 - alreadyKept);
        return 0;
    }

    /** Generous search for chests: up to 8 blocks around the hay bundle, plus anything in the pen zone. */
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
            Task dep = depositTrip(st -> BaseJob.keptGear(s, st) || st.is(Items.SHEARS) || isAnyFeed(st));
            return dep == null ? new Wait(100) : dep;
        }

        boolean hasCustomZone = w.hasZone() && !w.zone().isEmpty();
        AABB zb = hasCustomZone ? w.zone().bounds(w.getBlockPos().getY() - 12, w.getBlockPos().getY() + 12)
                                : new AABB(w.getBlockPos()).inflate(16, 8, 16);
        if (zb == null) {
            s.setStatus("need_zone");
            return new Wait(100, Vec3.atCenterOf(w.getBlockPos()));
        }

        Predicate<BlockPos> inPen = p -> hasCustomZone ? w.zone().containsColumn(p.getX(), p.getZ())
                                                       : p.closerThan(w.getBlockPos(), 16.0);

        // 1. Pick up drops in the zone (chicken eggs, wool, feathers, leather, meat...)
        List<ItemEntity> items = s.level().getEntitiesOfClass(ItemEntity.class, zb,
                e -> e.isAlive() && !e.getItem().isEmpty() && inPen.test(e.blockPosition()));
        if (!items.isEmpty()) {
            // Prioritize chicken eggs first, then nearest livestock drop inside the entire pen zone
            ItemEntity item = Collections.min(items, Comparator
                    .comparingInt((ItemEntity e) -> e.getItem().is(Items.EGG) ? 0 : 1)
                    .thenComparingDouble(e -> e.distanceToSqr(s)));
            if (item.distanceToSqr(s) <= 5.0) {
                pickUpAround(s);
            } else {
                s.setStatus("collecting");
                return new Sequence(new MoveTo(item.position(), 1.6, 0.55), new Run(HerderJob::pickUpAround));
            }
        }

        List<Animal> animals = s.level().getEntitiesOfClass(Animal.class, zb,
                a -> a.isAlive() && inPen.test(a.blockPosition()));

        // 2. Shearing sheep (highest priority in tending)
        for (Animal a : animals) {
            if (a instanceof Sheep sheep && sheep.readyForShearing()) {
                boolean hasShears = s.getMainHandItem().is(Items.SHEARS) || s.count(st -> st.is(Items.SHEARS)) > 0;
                if (!hasShears) {
                    Task getShears = fetch(st -> st.is(Items.SHEARS), 1, "fetching_tool");
                    if (getShears != null) return getShears;
                    long now = s.level().getGameTime();
                    if (now >= nextShearSay) {
                        nextShearSay = now + 600;
                        io.github.operagtx.hearthholm.social.Social.say(s, "need_shears", 99);
                    }
                    s.setStatus("need_shears");
                    break;
                }
                s.setStatus("shearing");
                s.equipFromPockets(st -> st.is(Items.SHEARS));
                return new ShearTask(sheep);
            }
        }

        // 3. Culling excess animals beyond the species quota
        for (String animalType : WorkSiteTypes.HERD_ANIMALS) {
            int limit = w.herdLimit(animalType);
            List<Animal> adults = animals.stream().filter(a -> matchesType(a, animalType) && !a.isBaby()).toList();
            if (adults.size() > limit) {
                List<Animal> candidates = adults.stream().filter(a -> !a.isInLove()).toList();
                Animal toCull = Collections.min(candidates.isEmpty() ? adults : candidates,
                        Comparator.comparingDouble(a -> a.distanceToSqr(s)));
                boolean hasSword = s.getMainHandItem().is(ItemTags.SWORDS) || s.count(st -> st.is(ItemTags.SWORDS)) > 0;
                if (!hasSword) {
                    Task getSword = fetch(st -> st.is(ItemTags.SWORDS), 1, "fetching_tool");
                    if (getSword != null) return getSword;
                }
                s.setStatus("culling");
                s.equipFromPockets(st -> st.is(ItemTags.SWORDS));
                return new CullTask(toCull);
            }
        }

        // 4. Breeding: maintain the breeding stock and produce offspring for continuous food & loot supply
        for (String animalType : WorkSiteTypes.HERD_ANIMALS) {
            int limit = w.herdLimit(animalType);
            if (limit < 2) continue; // 0 or 1 means player does not want active breeding
            List<Animal> ofType = animals.stream().filter(a -> matchesType(a, animalType)).toList();
            long adultCount = ofType.stream().filter(a -> !a.isBaby()).count();
            long babyCount = ofType.size() - adultCount;
            // Breed as long as we have breeding stock (>=2 adults) and offspring backlog does not overwhelm pen
            if (adultCount >= 2 && babyCount < Math.max(4, limit)) {
                List<Animal> breedable = ofType.stream().filter(a -> !a.isBaby() && a.getAge() == 0 && !a.isInLove()).toList();
                if (!breedable.isEmpty()) {
                    Animal sample = breedable.get(0);
                    Predicate<ItemStack> feed = st -> sample.isFood(st);
                    boolean hasFeed = s.count(feed) > 0 || feed.test(s.getMainHandItem());
                    if (hasFeed) {
                        Animal target = Collections.min(breedable, Comparator.comparingDouble(a -> a.distanceToSqr(s)));
                        s.setStatus("breeding");
                        s.equipFromPockets(target::isFood);
                        return new BreedTask(target, breedable);
                    } else {
                        Task f = fetch(feed, 16, "fetching_feed");
                        if (f != null) return f;
                        long now = s.level().getGameTime();
                        if (now >= nextFeedSay) {
                            nextFeedSay = now + 600;
                            io.github.operagtx.hearthholm.social.Social.say(s, "need_feed", 99);
                        }
                        s.setStatus("need_feed");
                        continue;
                    }
                }
            }
        }

        // 5. If carrying eggs or livestock products and no pending animal tasks, drop them into the site chest or warehouse
        if (s.count(st -> st.is(Items.EGG)) > 0 || hasUnloadable(s, this)) {
            Task dep = depositTrip(st -> BaseJob.keptGear(s, st) || st.is(Items.SHEARS) || isAnyFeed(st));
            if (dep != null) return dep;
        }

        // 6. Everything is in order
        s.setStatus("herding");
        return new Wait(60, Vec3.atCenterOf(w.getBlockPos()));
    }

    public static void pickUpAround(SettlerEntity s) {
        boolean picked = false;
        for (ItemEntity e : s.level().getEntitiesOfClass(ItemEntity.class, s.getBoundingBox().inflate(3.5), ItemEntity::isAlive)) {
            if (e.getItem().isEmpty()) continue;
            ItemStack rest = s.inventory().addItem(e.getItem().copy());
            if (rest.isEmpty()) { e.discard(); picked = true; }
            else { e.setItem(rest); picked = true; }
        }
        if (picked) {
            s.level().playSound(null, s.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.3f, 1.4f);
        }
    }

    public static boolean matchesType(Animal animal, String type) {
        var et = animal.getType();
        return switch (type) {
            case "cow" -> et == EntityTypes.COW || et == EntityTypes.MOOSHROOM;
            case "sheep" -> et == EntityTypes.SHEEP;
            case "pig" -> et == EntityTypes.PIG;
            case "chicken" -> et == EntityTypes.CHICKEN;
            case "rabbit" -> et == EntityTypes.RABBIT;
            case "horse" -> et == EntityTypes.HORSE;
            case "donkey" -> et == EntityTypes.DONKEY || et == EntityTypes.MULE;
            case "llama" -> et == EntityTypes.LLAMA || et == EntityTypes.TRADER_LLAMA;
            case "goat" -> et == EntityTypes.GOAT;
            case "turtle" -> et == EntityTypes.TURTLE;
            case "fox" -> et == EntityTypes.FOX;
            case "panda" -> et == EntityTypes.PANDA;
            case "wolf" -> et == EntityTypes.WOLF;
            case "cat" -> et == EntityTypes.CAT || et == EntityTypes.OCELOT;
            case "strider" -> et == EntityTypes.STRIDER;
            case "hoglin" -> et == EntityTypes.HOGLIN;
            case "sniffer" -> et == EntityTypes.SNIFFER;
            case "armadillo" -> et == EntityTypes.ARMADILLO;
            case "frog" -> et == EntityTypes.FROG;
            case "camel" -> et == EntityTypes.CAMEL;
            case "axolotl" -> et == EntityTypes.AXOLOTL;
            default -> false;
        };
    }

    public static Predicate<ItemStack> feedFilter(String type) {
        return switch (type) {
            case "cow", "sheep", "goat" -> st -> st.is(Items.WHEAT);
            case "pig" -> st -> st.is(Items.CARROT) || st.is(Items.POTATO) || st.is(Items.BEETROOT);
            case "chicken" -> st -> st.is(Items.WHEAT_SEEDS) || st.is(Items.MELON_SEEDS) || st.is(Items.PUMPKIN_SEEDS) || st.is(Items.BEETROOT_SEEDS) || st.is(Items.TORCHFLOWER_SEEDS) || st.is(Items.PITCHER_POD);
            case "rabbit" -> st -> st.is(Items.CARROT) || st.is(Items.GOLDEN_CARROT) || st.is(Items.DANDELION);
            case "horse", "donkey" -> st -> st.is(Items.GOLDEN_APPLE) || st.is(Items.ENCHANTED_GOLDEN_APPLE) || st.is(Items.GOLDEN_CARROT);
            case "llama" -> st -> st.is(Items.HAY_BLOCK);
            case "turtle" -> st -> st.is(Items.SEAGRASS);
            case "fox" -> st -> st.is(Items.SWEET_BERRIES) || st.is(Items.GLOW_BERRIES);
            case "panda" -> st -> st.is(Items.BAMBOO);
            case "wolf" -> st -> st.is(Items.BEEF) || st.is(Items.COOKED_BEEF) || st.is(Items.PORKCHOP) || st.is(Items.COOKED_PORKCHOP) || st.is(Items.CHICKEN) || st.is(Items.COOKED_CHICKEN) || st.is(Items.MUTTON) || st.is(Items.COOKED_MUTTON) || st.is(Items.RABBIT) || st.is(Items.COOKED_RABBIT) || st.is(Items.ROTTEN_FLESH);
            case "cat" -> st -> st.is(Items.COD) || st.is(Items.SALMON);
            case "strider" -> st -> st.is(Items.WARPED_FUNGUS);
            case "hoglin" -> st -> st.is(Items.CRIMSON_FUNGUS);
            case "sniffer" -> st -> st.is(Items.TORCHFLOWER_SEEDS);
            case "armadillo" -> st -> st.is(Items.SPIDER_EYE);
            case "frog" -> st -> st.is(Items.SLIME_BALL);
            case "camel" -> st -> st.is(Items.CACTUS);
            case "axolotl" -> st -> st.is(Items.TROPICAL_FISH_BUCKET);
            default -> st -> false;
        };
    }

    public static boolean isAnyFeed(ItemStack st) {
        if (st.isEmpty()) return false;
        for (String animal : WorkSiteTypes.HERD_ANIMALS) {
            if (feedFilter(animal).test(st)) return true;
        }
        return false;
    }

    // ---- Tasks ---------------------------------------------------------------------------------

    private static class ShearTask implements Task {
        private final Sheep target;
        private int ticks;
        private int stuckTicks;
        private int detourAttempt;
        private Vec3 lastPos;

        public ShearTask(Sheep target) {
            this.target = target;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive() || !target.readyForShearing()) return Status.DONE;
            s.equipFromPockets(st -> st.is(Items.SHEARS));
            double distSq = s.distanceToSqr(target);
            if (distSq > 6.25) {
                navigateSmart(s, target, 0.55);
                return ++ticks > 600 ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(target, 30f, 30f);
            s.swingArm(InteractionHand.MAIN_HAND);
            ServerLevel sl = (ServerLevel) s.level();
            try {
                var m = target.getClass().getMethod("shear", ServerLevel.class, SoundSource.class, ItemStack.class);
                m.invoke(target, sl, SoundSource.PLAYERS, s.getMainHandItem());
            } catch (Throwable t) {
                try {
                    var m2 = target.getClass().getMethod("shear", SoundSource.class);
                    m2.invoke(target, SoundSource.PLAYERS);
                } catch (Throwable t2) {
                    target.setSheared(true);
                    sl.playSound(null, target.blockPosition(), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 1.0f, 1.0f);
                }
            }
            ItemStack tool = s.getMainHandItem();
            if (tool.is(Items.SHEARS)) {
                tool.hurtAndBreak(1, s, EquipmentSlot.MAINHAND);
            }
            s.gainXp(2);
            pickUpAround(s);
            return Status.DONE;
        }

        private void navigateSmart(SettlerEntity s, Animal t, double speed) {
            if (lastPos == null) lastPos = s.position();
            if (s.position().distanceToSqr(lastPos) < 0.04) stuckTicks++;
            else { stuckTicks = 0; lastPos = s.position(); }
            if (stuckTicks > 25 && stuckTicks % 25 == 0) {
                BlockPos detour = SmartRouting.findDetourWaypoint(s, t.position(), detourAttempt++);
                if (detour != null) s.getNavigation().moveTo(detour.getX() + 0.5, detour.getY(), detour.getZ() + 0.5, speed * s.moveFactor());
                else {
                    var alt = SmartRouting.findReachableApproach(s, t.position(), 2);
                    if (alt != null) s.getNavigation().moveTo(alt, speed * s.moveFactor());
                }
            } else if (ticks % 10 == 0) {
                s.getNavigation().moveTo(t, speed * s.moveFactor());
            }
        }
    }

    private static class CullTask implements Task {
        private final Animal target;
        private int ticks;
        private int attackCooldown;
        private int stuckTicks;
        private int detourAttempt;
        private Vec3 lastPos;

        public CullTask(Animal target) {
            this.target = target;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive()) {
                pickUpAround(s);
                s.gainXp(3);
                return Status.DONE;
            }
            s.equipFromPockets(st -> st.is(ItemTags.SWORDS));
            double distSq = s.distanceToSqr(target);
            if (distSq > 5.0) {
                if (lastPos == null) lastPos = s.position();
                if (s.position().distanceToSqr(lastPos) < 0.04) stuckTicks++;
                else { stuckTicks = 0; lastPos = s.position(); }
                if (stuckTicks > 25 && stuckTicks % 25 == 0) {
                    BlockPos detour = SmartRouting.findDetourWaypoint(s, target.position(), detourAttempt++);
                    if (detour != null) s.getNavigation().moveTo(detour.getX() + 0.5, detour.getY(), detour.getZ() + 0.5, 0.6 * s.moveFactor());
                } else if (ticks % 10 == 0) {
                    s.getNavigation().moveTo(target, 0.6 * s.moveFactor());
                }
                return ++ticks > 600 ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(target, 30f, 30f);
            if (--attackCooldown <= 0) {
                attackCooldown = 15;
                s.swingArm(InteractionHand.MAIN_HAND);
                s.doHurtTarget((ServerLevel) s.level(), target);
            }
            if (!target.isAlive()) {
                pickUpAround(s);
                s.gainXp(3);
                return Status.DONE;
            }
            return ++ticks > 600 ? Status.FAILED : Status.RUNNING;
        }
    }

    /**
     * Holds the species' favorite feed, lures nearby breedable animals toward the herder just like a
     * player holding food, navigates cleanly through pen fence gates via SmartRouting, and feeds the animal.
     */
    private static class BreedTask implements Task {
        private final Animal target;
        private final List<Animal> lureGroup;
        private int ticks;
        private int stuckTicks;
        private int detourAttempt;
        private Vec3 lastPos;

        public BreedTask(Animal target, List<Animal> lureGroup) {
            this.target = target;
            this.lureGroup = lureGroup;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive() || target.isInLove() || target.isBaby()) return Status.DONE;
            s.equipFromPockets(target::isFood);

            // Lure target & nearby breedable animals of the same species toward the herder while holding their food!
            if (target.isFood(s.getMainHandItem()) && ticks % 8 == 0) {
                for (Animal a : lureGroup) {
                    if (a.isAlive() && !a.isBaby() && !a.isInLove() && a.getAge() == 0 && a.distanceToSqr(s) <= 196.0) {
                        a.getLookControl().setLookAt(s, 30f, 30f);
                        a.getNavigation().moveTo(s, 1.15);
                    }
                }
            }

            double distSq = s.distanceToSqr(target);
            if (distSq > 6.25) {
                if (lastPos == null) lastPos = s.position();
                if (s.position().distanceToSqr(lastPos) < 0.04) stuckTicks++;
                else { stuckTicks = 0; lastPos = s.position(); }
                if (stuckTicks > 25 && stuckTicks % 25 == 0) {
                    BlockPos detour = SmartRouting.findDetourWaypoint(s, target.position(), detourAttempt++);
                    if (detour != null) {
                        s.getNavigation().moveTo(detour.getX() + 0.5, detour.getY(), detour.getZ() + 0.5, 0.58 * s.moveFactor());
                    } else {
                        var alt = SmartRouting.findReachableApproach(s, target.position(), 2);
                        if (alt != null) s.getNavigation().moveTo(alt, 0.58 * s.moveFactor());
                    }
                } else if (ticks % 10 == 0) {
                    s.getNavigation().moveTo(target, 0.55 * s.moveFactor());
                }
                return ++ticks > 500 ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(target, 30f, 30f);

            // Strict check: consume an item that the animal ACTUALLY eats in classic Minecraft
            ItemStack hand = s.getMainHandItem();
            ItemStack eaten = ItemStack.EMPTY;
            if (target.isFood(hand)) {
                eaten = hand.split(1);
                if (hand.isEmpty()) s.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            } else {
                eaten = s.takeFirst(target::isFood, 1);
            }

            // If no valid food for this animal was consumed, do NOT trigger love/breeding!
            if (eaten.isEmpty() || !target.isFood(eaten)) {
                return Status.FAILED;
            }

            s.swingArm(InteractionHand.MAIN_HAND);
            target.setInLove(null);
            target.level().broadcastEntityEvent(target, (byte) 18);
            target.playSound(SoundEvents.GENERIC_EAT.value(), 1.0f, 1.0f);
            s.gainXp(2);
            return Status.DONE;
        }
    }
}
