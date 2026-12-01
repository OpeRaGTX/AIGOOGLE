package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.core.Balance;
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
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/**
 * Wave P1: Tailor spare-time clothing mending — restores C1 warm coats and wool hats
 * at or below half durability using 1 {@link ModItems#CLOTH} or 2 {@link Items#STRING}.
 */
public final class MendClothes {
    private MendClothes() {}

    public static boolean needsMending(SettlerEntity e) {
        if (!e.isAlive() || e.isSleeping()) return false;
        int half = Math.max(1, Balance.CLOTHING_MAX_DURABILITY) / 2;
        return (e.warmCoatDur() > 0 && e.warmCoatDur() <= half)
                || (e.woolHatDur() > 0 && e.woolHatDur() <= half);
    }

    public static @Nullable Task next(SettlerEntity tailor) {
        Settlement st = tailor.settlement();
        if (st == null || !(tailor.level() instanceof ServerLevel level)) return null;

        SettlerEntity target = level.getEntitiesOfClass(SettlerEntity.class, tailor.getBoundingBox().inflate(64),
                        x -> st.id.equals(x.settlementId()) && needsMending(x)).stream()
                .min(Comparator.comparingDouble(tailor::distanceToSqr))
                .orElse(null);
        if (target == null) return null;

        boolean hasCloth = tailor.count(stack -> stack.is(ModItems.CLOTH)) >= 1;
        boolean hasString = tailor.count(stack -> stack.is(Items.STRING)) >= 2;
        if (!hasCloth && !hasString) {
            BlockPos clothChest = SpareTime.findWith(level, st.storagePositions(), tailor.blockPosition(),
                    stack -> stack.is(ModItems.CLOTH));
            if (clothChest != null) {
                tailor.setStatus("fetching_mend_mat");
                Task fetch = new ContainerTrip(clothChest, (s, c) -> s.store(Storage.take(List.of(c), stack -> stack.is(ModItems.CLOTH), 1)));
                return new Sequence(fetch, new MendTask(target));
            }
            BlockPos stringChest = SpareTime.findWith(level, st.storagePositions(), tailor.blockPosition(),
                    stack -> stack.is(Items.STRING));
            if (stringChest != null) {
                tailor.setStatus("fetching_mend_mat");
                Task fetch = new ContainerTrip(stringChest, (s, c) -> s.store(Storage.take(List.of(c), stack -> stack.is(Items.STRING), 2)));
                return new Sequence(fetch, new MendTask(target));
            }
            return null;
        }
        return new MendTask(target);
    }

    private static final class MendTask implements Task {
        private final SettlerEntity target;
        private @Nullable MoveTo walk;
        private int ticks;

        MendTask(SettlerEntity target) {
            this.target = target;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive() || !(s.level() instanceof ServerLevel level)) return Status.FAILED;
            if (s.distanceToSqr(target) > 2.5 * 2.5) {
                if (walk == null || ticks++ % 30 == 0) walk = MoveTo.block(target.blockPosition(), 1.8);
                Status move = walk.tick(s);
                return move == Status.FAILED ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            target.getNavigation().stop();
            s.getLookControl().setLookAt(target);
            s.setStatus("mending_clothes", target.getName());
            ticks++;
            if (ticks % 10 == 1) {
                s.swingArm(InteractionHand.MAIN_HAND);
                level.playSound(null, target.blockPosition(), SoundEvents.WOOL_PLACE, SoundSource.NEUTRAL, 0.7f, 1.2f);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, target.getX(), target.getY() + 1.2, target.getZ(), 4, 0.25, 0.25, 0.25, 0.02);
            }
            if (ticks < 60) return Status.RUNNING;

            ItemStack cloth = s.takeFirst(stack -> stack.is(ModItems.CLOTH), 1);
            if (cloth.isEmpty()) {
                if (s.count(stack -> stack.is(Items.STRING)) < 2) return Status.FAILED;
                s.takeFirst(stack -> stack.is(Items.STRING), 2);
            }
            int maxDur = Math.max(1, Balance.CLOTHING_MAX_DURABILITY);
            target.setWarmClothing(target.warmCoatDur() > 0 ? maxDur : 0, target.woolHatDur() > 0 ? maxDur : 0);
            Social.say(target, "clothes_mended", 99);
            s.gainXp(3);
            Settlement st = s.settlement();
            if (st != null) {
                st.count("mended_clothes", 1);
                SettlementService.markDirty(s);
            }
            return Status.DONE;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (walk != null) walk.stop(s);
        }
    }
}
