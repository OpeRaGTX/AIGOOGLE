package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave P1: Cook midday lunch round (tod 5000..7000) — packs the cheapest cooked meals from
 * the warehouse, equips {@link ModItems#LUNCH_BASKET}, and feeds up to 8 outdoor workers per day
 * (miners at their mine entrance) with the {@code hot_lunch} mood thought and speech bubble.
 */
public final class LunchRound {
    private static final int MAX_PER_ROUND = 8;
    private static final Map<UUID, Long> FED_DAY = new HashMap<>();
    private static final Map<UUID, Integer> COOK_COUNT = new HashMap<>();
    private static long trackedDay = -1L;

    private LunchRound() {}

    public static void reset() {
        FED_DAY.clear();
        COOK_COUNT.clear();
        trackedDay = -1L;
    }

    private static boolean isOutdoorWorker(SettlerEntity e) {
        Identifier p = e.professionId();
        return p.equals(Professions.FARMER.id())
                || p.equals(Professions.LUMBERJACK.id())
                || p.equals(Professions.HERDER.id())
                || p.equals(Professions.FISHER.id())
                || p.equals(Professions.BUILDER.id())
                || p.equals(Professions.MINER.id());
    }

    public static @Nullable Task next(SettlerEntity cook) {
        Settlement st = cook.settlement();
        if (st == null || !(cook.level() instanceof ServerLevel level)) return null;
        // a round cut short by a save/quit leaves the basket in hand (the task that would put it away is gone)
        if (cook.getMainHandItem().is(ModItems.LUNCH_BASKET)) cook.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (tod < 5000L || tod > 7000L) return null;

        long day = SettlementService.day(level);
        if (day != trackedDay) {
            trackedDay = day;
            FED_DAY.clear();
            COOK_COUNT.clear();
        }
        int room = MAX_PER_ROUND - COOK_COUNT.getOrDefault(cook.getUUID(), 0);
        if (room <= 0) return null;

        List<SettlerEntity> targets = new ArrayList<>(level.getEntitiesOfClass(SettlerEntity.class, cook.getBoundingBox().inflate(96),
                x -> x != cook && x.isAlive() && !x.isSleeping() && !x.isLeaving()
                        && st.id.equals(x.settlementId()) && isOutdoorWorker(x)
                        && FED_DAY.getOrDefault(x.getUUID(), -1L) != day));
        if (targets.isEmpty()) return null;
        targets.sort(Comparator.comparingDouble(cook::distanceToSqr));
        int want = Math.min(room, targets.size());

        List<Task> seq = new ArrayList<>(want + 1);
        Item meal = findCarriedMeal(cook);
        if (meal == null) {
            BlockPos chest = findCheapestMealChest(level, st, cook.blockPosition());
            if (chest == null) return null;
            cook.setStatus("packing_lunch");
            seq.add(new ContainerTrip(chest, (who, c) -> {
                ItemStack picked = takeCheapestMealBatch(c, want);
                if (!picked.isEmpty()) who.store(picked);
            }));
        }
        for (int i = 0; i < want; i++) {
            SettlerEntity target = targets.get(i);
            seq.add(new DeliverTask(target, deliverTargetPos(st, target), meal));
        }
        return seq.size() == 1 ? seq.getFirst() : new Sequence(seq.toArray(Task[]::new));
    }

    private static @Nullable Item findCarriedMeal(SettlerEntity cook) {
        Item fallbackBread = null;
        for (ItemStack st : cook.inventory().getItems()) {
            if (st.isEmpty()) continue;
            if (Workshop.MEALS.contains(st.getItem()) && !st.is(Items.BREAD) && Storage.nutrition(st) > 0) {
                return st.getItem();
            }
            if (st.is(Items.BREAD)) fallbackBread = Items.BREAD;
        }
        return fallbackBread;
    }

    private static @Nullable BlockPos findCheapestMealChest(ServerLevel level, Settlement st, BlockPos near) {
        BlockPos best = null;
        int bestNut = Integer.MAX_VALUE;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : st.storagePositions()) {
            if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof Container c)) continue;
            int minN = cheapestNutrition(c);
            if (minN == Integer.MAX_VALUE) continue;
            double d = p.distSqr(near);
            if (minN < bestNut || (minN == bestNut && d < bestDist)) {
                bestNut = minN;
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private static int cheapestNutrition(Container c) {
        int best = Integer.MAX_VALUE;
        boolean hasBread = false;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (st.isEmpty()) continue;
            if (Workshop.MEALS.contains(st.getItem()) && Storage.nutrition(st) > 0 && !st.is(Items.BREAD)) {
                best = Math.min(best, Storage.nutrition(st));
            } else if (st.is(Items.BREAD)) {
                hasBread = true;
            }
        }
        if (best < Integer.MAX_VALUE) return best;
        return hasBread ? 1000 : Integer.MAX_VALUE;
    }

    private static ItemStack takeCheapestMealBatch(Container c, int max) {
        Item bestItem = null;
        int bestScore = Integer.MAX_VALUE;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (st.isEmpty()) continue;
            if (Workshop.MEALS.contains(st.getItem()) && Storage.nutrition(st) > 0 && !st.is(Items.BREAD)) {
                int n = Storage.nutrition(st);
                if (n < bestScore) {
                    bestScore = n;
                    bestItem = st.getItem();
                }
            } else if (st.is(Items.BREAD) && bestItem == null) {
                bestScore = 1000;
                bestItem = Items.BREAD;
            }
        }
        if (bestItem == null) return ItemStack.EMPTY;
        Item chosen = bestItem;
        return Storage.take(List.of(c), s -> s.is(chosen), max);
    }

    private static BlockPos deliverTargetPos(Settlement st, SettlerEntity worker) {
        if (worker.professionId().equals(Professions.MINER.id())) {
            BlockPos entrance = null;
            double best = Double.MAX_VALUE;
            for (Settlement.SiteRecord sr : st.sites) {
                if (!sr.type().equals(WorkSiteTypes.MINE_ID)) continue;
                double d = sr.pos().distSqr(worker.blockPosition());
                if (d < best) {
                    best = d;
                    entrance = sr.pos();
                }
            }
            if (entrance != null && worker.getY() < entrance.getY() - 4.0) {
                return entrance;
            }
        }
        return worker.blockPosition();
    }

    private static final class DeliverTask implements Task {
        private final SettlerEntity worker;
        private final BlockPos targetPos;
        private final @Nullable Item meal;
        private @Nullable MoveTo walk;
        private ItemStack savedHand = ItemStack.EMPTY;
        private boolean swappedBasket;
        private int ticks;
        private int serveTicks;

        DeliverTask(SettlerEntity worker, BlockPos targetPos, @Nullable Item meal) {
            this.worker = worker;
            this.targetPos = targetPos.immutable();
            this.meal = meal;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!worker.isAlive() || !(s.level() instanceof ServerLevel level)) return Status.FAILED;
            if (!swappedBasket) {
                swappedBasket = true;
                savedHand = s.getMainHandItem().copy();
                s.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.LUNCH_BASKET));
            }
            s.setStatus("delivering_lunch", worker.getName());

            BlockPos dest = worker.professionId().equals(Professions.MINER.id()) && worker.getY() < targetPos.getY() - 4.0
                    ? targetPos : worker.blockPosition();
            double dSq = s.blockPosition().distSqr(dest);
            if (dSq > 3.0 * 3.0 && serveTicks == 0) {
                if (walk == null || ticks++ % 30 == 0) walk = MoveTo.block(dest, 2.2);
                Status move = walk.tick(s);
                return move == Status.FAILED ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            if (worker.blockPosition().distSqr(s.blockPosition()) <= 16.0) {
                worker.getNavigation().stop();
                worker.getLookControl().setLookAt(s);
            }
            s.getLookControl().setLookAt(worker);
            serveTicks++;
            if (serveTicks % 10 == 1) {
                s.swingArm(InteractionHand.MAIN_HAND);
            }
            if (serveTicks < 40) return Status.RUNNING;

            ItemStack portion = meal != null ? s.takeFirst(st -> st.is(meal), 1) : ItemStack.EMPTY;
            if (portion.isEmpty()) {
                Item carried = findCarriedMeal(s);
                if (carried != null) portion = s.takeFirst(st -> st.is(carried), 1);
            }
            if (portion.isEmpty()) portion = s.takeFirst(Storage::isFood, 1);
            if (portion.isEmpty()) return Status.FAILED;

            worker.eat(portion);
            worker.addThought("hot_lunch", Balance.LUNCH_MOOD, 18000);
            level.playSound(null, worker.blockPosition(), SoundEvents.GENERIC_EAT.value(), SoundSource.NEUTRAL, 0.8f, 1.0f);
            Social.say(worker, "hot_lunch", 99);

            long day = SettlementService.day(level);
            FED_DAY.put(worker.getUUID(), day);
            COOK_COUNT.merge(s.getUUID(), 1, Integer::sum);
            s.gainXp(2);
            Settlement st = s.settlement();
            if (st != null) {
                st.count("lunches_served", 1);
                SettlementService.markDirty(s);
            }
            return Status.DONE;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (walk != null) walk.stop(s);
            if (swappedBasket) {
                s.setItemSlot(EquipmentSlot.MAINHAND, savedHand);
                swappedBasket = false;
            }
        }
    }
}
