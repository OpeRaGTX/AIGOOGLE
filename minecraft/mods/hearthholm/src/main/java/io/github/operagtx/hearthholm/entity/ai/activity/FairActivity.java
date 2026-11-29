package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Wave N4: During an active Market Fair, off-duty settlers stroll between market stalls,
 * browse wares, and occasionally "make a purchase" with cheerful particles, sounds, and fair bubbles.
 */
public final class FairActivity implements Activity {
    private final SettlerEntity s;
    private @Nullable MoveTo walk;
    private @Nullable BlockPos targetStall;
    private int browseTicks;
    private long lastFairStart = -1L;

    public FairActivity(SettlerEntity s) {
        this.s = s;
    }

    private @Nullable Settlement active() {
        Settlement st = s.settlement();
        if (st == null || st.alarm || !(s.level() instanceof ServerLevel sl)) return null;
        return st.fairActive(sl.getGameTime()) && !st.fair.stalls.isEmpty() ? st : null;
    }

    @Override
    public boolean wants() {
        return !s.isLeaving() && s.hasArrived() && !s.isSleeping() && !s.inParty()
                && s.getTarget() == null && !s.isWorkTime() && active() != null;
    }

    @Override
    public void start() {
        walk = null;
        targetStall = null;
        browseTicks = 0;
    }

    @Override
    public boolean tick() {
        Settlement st = active();
        if (st == null || s.isWorkTime() || s.isSleeping() || !(s.level() instanceof ServerLevel sl)) return false;
        s.setStatus("fair");

        List<BlockPos> stalls = st.fair.stalls;
        if (targetStall == null || !stalls.contains(targetStall)) {
            targetStall = pickStall(stalls, s.getRandom());
            walk = null;
            browseTicks = 0;
        }
        if (targetStall == null) return false;

        if (walk != null) {
            Task.Status status = walk.tick(s);
            if (status == Task.Status.RUNNING) return true;
            walk = null;
            if (status == Task.Status.DONE) {
                onArriveAtStall(sl, st);
            } else {
                targetStall = pickStall(stalls, s.getRandom());
                browseTicks = 20;
            }
            return true;
        }

        if (s.blockPosition().distSqr(targetStall) > 9.0) {
            Vec3 dest = Vec3.atBottomCenterOf(targetStall).add(
                    s.getRandom().nextInt(3) - 1, 0, s.getRandom().nextInt(3) - 1);
            walk = new MoveTo(dest, 1.0, 2.5).noHop();
            return true;
        }

        if (browseTicks <= 0) {
            onArriveAtStall(sl, st);
            return true;
        }

        s.getLookControl().setLookAt(Vec3.atCenterOf(targetStall));
        if (--browseTicks <= 0) {
            BlockPos next = pickStall(stalls, s.getRandom());
            targetStall = next;
            if (next != null) {
                Vec3 dest = Vec3.atBottomCenterOf(next).add(
                        s.getRandom().nextInt(3) - 1, 0, s.getRandom().nextInt(3) - 1);
                walk = new MoveTo(dest, 1.0, 2.5).noHop();
            }
        }
        return true;
    }

    private void onArriveAtStall(ServerLevel sl, Settlement st) {
        if (lastFairStart != st.fair.startTick) {
            lastFairStart = st.fair.startTick;
            s.addThought("fair", Balance.MOOD_FAIR, 24000);
        }
        browseTicks = 70 + s.getRandom().nextInt(70);
        if (s.getRandom().nextInt(3) == 0) {
            sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, s.getX(), s.getY() + 1.8, s.getZ(), 4, 0.3, 0.2, 0.3, 0.05);
            sl.playSound(null, s.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.35f, 1.05f);
        }
        if (s.getRandom().nextInt(2) == 0) {
            Social.say(s, "fair", 4);
        }
    }

    private static @Nullable BlockPos pickStall(List<BlockPos> stalls, RandomSource r) {
        return stalls.isEmpty() ? null : stalls.get(r.nextInt(stalls.size()));
    }

    @Override
    public void stop() {
        if (walk != null) walk.stop(s);
        walk = null;
        targetStall = null;
    }
}
