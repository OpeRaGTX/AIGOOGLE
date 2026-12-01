package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/**
 * Wave P1: Smith spare-time weapon sharpening — uses 1 Flint from the warehouse to grant
 * a temporary {@code +SHARPEN_DAMAGE_X10 / 10} attack bonus for {@code SHARPEN_TICKS},
 * persisted on {@link SettlerEntity} and restored cleanly on world reload.
 */
public final class SharpenWeapons {
    public static final Identifier MODIFIER_ID = Hearthholm.id("smith_sharpen");

    private SharpenWeapons() {}

    /** Applies or removes the transient attack damage modifier matching {@link SettlerEntity#sharpenedUntil()}. */
    public static void syncModifier(SettlerEntity e) {
        if (e.level().isClientSide()) return;
        AttributeInstance atk = e.getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk == null) return;
        boolean active = e.sharpenedUntil() > e.level().getGameTime();
        if (active) {
            atk.addOrUpdateTransientModifier(new AttributeModifier(
                    MODIFIER_ID, Balance.SHARPEN_DAMAGE_X10 / 10.0, AttributeModifier.Operation.ADD_VALUE));
        } else {
            atk.removeModifier(MODIFIER_ID);
        }
    }

    private static boolean canSharpen(SettlerEntity fighter, long now) {
        if (!fighter.isAlive() || fighter.isSleeping() || fighter.inParty() || !fighter.isCombatant()) return false;
        if (inFight(fighter)) return false;   // never hold a fighter still in the middle of a fight
        if (fighter.sharpenedUntil() > now) return false;
        ItemStack weapon = fighter.getMainHandItem();
        if (weapon.isEmpty() || weapon.is(Items.BOW) || weapon.is(Items.CROSSBOW)) return false;
        return weapon.is(ItemTags.SWORDS) || weapon.is(ItemTags.AXES) || weapon.isDamageableItem();
    }

    private static boolean inFight(SettlerEntity fighter) {
        LivingEntity t = fighter.getTarget();
        return (t != null && t.isAlive()) || fighter.getLastHurtByMobTimestamp() + 100 > fighter.tickCount;
    }

    public static @Nullable Task next(SettlerEntity smith) {
        Settlement st = smith.settlement();
        if (st == null || !(smith.level() instanceof ServerLevel level)) return null;
        long now = level.getGameTime();
        SettlerEntity target = level.getEntitiesOfClass(SettlerEntity.class, smith.getBoundingBox().inflate(64),
                        x -> x != smith && st.id.equals(x.settlementId()) && canSharpen(x, now)).stream()
                .min(Comparator.comparingDouble(smith::distanceToSqr))
                .orElse(null);
        if (target == null) return null;

        if (!smith.has(Items.FLINT)) {
            BlockPos chest = SpareTime.findWith(level, st.storagePositions(), smith.blockPosition(), stack -> stack.is(Items.FLINT));
            if (chest == null) return null;
            smith.setStatus("fetching_flint");
            Task fetch = new ContainerTrip(chest, (s, c) -> s.store(Storage.take(List.of(c), stack -> stack.is(Items.FLINT), 1)));
            return new Sequence(fetch, new SharpenTask(target));
        }
        return new SharpenTask(target);
    }

    private static final class SharpenTask implements Task {
        private final SettlerEntity target;
        private @Nullable MoveTo walk;
        private int ticks;

        SharpenTask(SettlerEntity target) {
            this.target = target;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive() || inFight(target) || !(s.level() instanceof ServerLevel level)) return Status.FAILED;
            if (s.distanceToSqr(target) > 2.5 * 2.5) {
                if (walk == null || ticks++ % 30 == 0) walk = MoveTo.block(target.blockPosition(), 1.8);
                Status st = walk.tick(s);
                return st == Status.FAILED ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            target.getNavigation().stop();
            s.getLookControl().setLookAt(target);
            s.setStatus("sharpening", target.getName());
            ticks++;
            if (ticks % 10 == 1) {
                s.swingArm(InteractionHand.MAIN_HAND);
                level.playSound(null, target.blockPosition(), SoundEvents.GRINDSTONE_USE, SoundSource.NEUTRAL, 0.8f, 1.15f);
                level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.0, target.getZ(), 5, 0.25, 0.2, 0.25, 0.08);
            }
            if (ticks < 60) return Status.RUNNING;

            ItemStack flint = s.takeFirst(st -> st.is(Items.FLINT), 1);
            if (flint.isEmpty()) return Status.FAILED;
            target.setSharpenedUntil(level.getGameTime() + Balance.SHARPEN_TICKS);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, target.getX(), target.getY() + 1.6, target.getZ(), 6, 0.3, 0.2, 0.3, 0.02);
            Social.say(target, "sharpened", 99);
            s.gainXp(3);
            Settlement st = s.settlement();
            if (st != null) {
                st.count("sharpened", 1);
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
