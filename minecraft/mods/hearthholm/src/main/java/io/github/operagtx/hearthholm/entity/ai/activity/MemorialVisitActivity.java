package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.block.MemorialStoneBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Quiet remembrance visit: on irregular days a random villager steps aside from routine work,
 * walks to within 3 blocks of a dedicated Memorial Stone, speaks a brief tribute, and returns to life.
 */
public final class MemorialVisitActivity implements Activity {
    private final SettlerEntity s;
    private @Nullable BlockPos stonePos;
    private @Nullable BlockPos standSpot;
    private @Nullable MoveTo walk;
    private boolean arrived;
    private int respectTicks;
    private boolean spoke;
    private boolean gestured;

    public MemorialVisitActivity(SettlerEntity s) {
        this.s = s;
    }

    private boolean isValidStone(ServerLevel sl, BlockPos pos) {
        if (!sl.isLoaded(pos)) return false;
        BlockState bs = sl.getBlockState(pos);
        return bs.getBlock() instanceof MemorialStoneBlock && bs.getValue(MemorialStoneBlock.DEDICATED);
    }

    @Override
    public boolean wants() {
        if (!s.hasMemorialVisit() || s.isLeaving() || !s.hasArrived() || s.isSleeping()
                || s.inParty() || s.getTarget() != null || s.isRetreating()
                || !(s.level() instanceof ServerLevel sl)) {
            if (s.hasMemorialVisit() && (s.isLeaving() || s.inParty() || s.getTarget() != null || s.isRetreating())) {
                s.endMemorialVisit();
            }
            return false;
        }
        Settlement st = s.settlement();
        if (st != null && (st.alarm || st.raid.phase == RaidState.ACTIVE || st.rift.open())) {
            s.endMemorialVisit();
            return false;
        }
        BlockPos pos = s.memorialVisitPos();
        if (pos == null || sl.getGameTime() > s.memorialVisitDeadline() || !isValidStone(sl, pos)) {
            s.endMemorialVisit();
            return false;
        }
        return true;
    }

    @Override
    public void start() {
        if (s.isCavalryMounted()) {
            io.github.operagtx.hearthholm.combat.Cavalry.dismount(s);
        }
        stonePos = s.memorialVisitPos();
        arrived = false;
        respectTicks = 0;
        spoke = false;
        gestured = false;
        standSpot = null;
        walk = null;
        if (stonePos != null && s.level() instanceof ServerLevel sl) {
            standSpot = Memorials.pickVisitSpot(sl, stonePos);
            walk = standSpot != null
                    ? new MoveTo(Vec3.atBottomCenterOf(standSpot), 1.4, 0.56).noHop()
                    : new MoveTo(Vec3.atBottomCenterOf(stonePos), 2.4, 0.56).noHop();
        }
    }

    @Override
    public boolean tick() {
        if (!s.hasMemorialVisit() || stonePos == null || !(s.level() instanceof ServerLevel sl)) {
            s.endMemorialVisit();
            return false;
        }
        Settlement st = s.settlement();
        if (st != null && (st.alarm || st.raid.phase == RaidState.ACTIVE || st.rift.open())) {
            s.endMemorialVisit();
            return false;
        }
        if (sl.getGameTime() > s.memorialVisitDeadline() || !isValidStone(sl, stonePos)) {
            s.endMemorialVisit();
            return false;
        }

        double maxReach = Balance.MEMORIAL_VISIT_REACH_X10 / 10.0;
        double dx = s.getX() - (stonePos.getX() + 0.5);
        double dz = s.getZ() - (stonePos.getZ() + 0.5);
        double horizDistSqr = dx * dx + dz * dz;
        double maxReachSqr = maxReach * maxReach;

        if (!arrived) {
            s.setStatus("going_memorial");
            if (horizDistSqr <= 2.4 * 2.4 && Math.abs(s.getY() - stonePos.getY()) <= 1.5
                    && (standSpot == null || s.position().distanceToSqr(Vec3.atBottomCenterOf(standSpot)) <= 1.5 * 1.5)) {
                arrived = true;
                if (walk != null) { walk.stop(s); walk = null; }
                return true;
            }
            if (walk != null) {
                Task.Status stWalk = walk.tick(s);
                if (stWalk == Task.Status.DONE) {
                    if (horizDistSqr <= maxReachSqr) {
                        arrived = true;
                        walk = null;
                    } else {
                        walk = new MoveTo(Vec3.atBottomCenterOf(stonePos), 2.4, 0.56).noHop();
                    }
                    return true;
                }
                if (stWalk == Task.Status.FAILED) {
                    if (horizDistSqr <= maxReachSqr) {
                        arrived = true;
                        walk = null;
                        return true;
                    }
                    s.endMemorialVisit();
                    return false;
                }
            }
            if (standSpot == null && horizDistSqr <= 2.5 * 2.5) {
                arrived = true;
                if (walk != null) { walk.stop(s); walk = null; }
            }
            return true;
        }

        // Standing within 3 blocks of the Memorial Stone: face it quietly, speak a tribute, add mood
        s.getNavigation().stop();
        s.setStatus("honoring_memorial");

        Vec3 targetCenter = Vec3.atCenterOf(stonePos).add(0.0, 0.35, 0.0);
        s.getLookControl().setLookAt(targetCenter.x, targetCenter.y, targetCenter.z, 35f, 35f);
        float yaw = (float) (Math.toDegrees(Math.atan2(stonePos.getZ() + 0.5 - s.getZ(), stonePos.getX() + 0.5 - s.getX())) - 90.0);
        s.setYRot(yaw);
        s.yBodyRot = yaw;
        s.yHeadRot = yaw;

        respectTicks++;
        if (respectTicks == 15 && !spoke) {
            spoke = true;
            String prefix = s.memorialVisitDefender()
                    ? "bubble.hearthholm.memorial_visit_hero."
                    : "bubble.hearthholm.memorial_visit.";
            int idx = s.getRandom().nextInt(4);
            Component heroName = s.memorialVisitHeroName().getString().isEmpty()
                    ? Component.literal("...")
                    : s.memorialVisitHeroName();
            Component line = Component.translatable(prefix + idx, heroName)
                    .withStyle(s.profile().legendary() ? ChatFormatting.GOLD : ChatFormatting.WHITE);
            s.showBubble(line, 110);
            float pitch = 0.75f + (s.profile().nameIndex() % 9) * 0.05f + (s.profile().female() ? 0.3f : 0f);
            sl.playSound(null, s.blockPosition(), ModSounds.MURMUR, SoundSource.NEUTRAL, 0.35f, pitch);
        }
        if (respectTicks == 45 && !gestured) {
            gestured = true;
            s.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT);
            sl.sendParticles(ParticleTypes.END_ROD, stonePos.getX() + 0.5, stonePos.getY() + 1.25, stonePos.getZ() + 0.5,
                    4, 0.16, 0.16, 0.16, 0.01);
            sl.sendParticles(ParticleTypes.FLAME, stonePos.getX() + 0.5, stonePos.getY() + 1.20, stonePos.getZ() + 0.5,
                    3, 0.06, 0.04, 0.06, 0.005);
        }
        if (respectTicks >= Balance.MEMORIAL_VISIT_DURATION_TICKS) {
            s.addThought("memorial_respect", Balance.MOOD_MEMORIAL_RESPECT, 12000);
            s.updateMood(true);
            s.syncRecord();
            s.endMemorialVisit();
            return false;
        }
        return true;
    }

    @Override
    public void stop() {
        if (walk != null) {
            walk.stop(s);
            walk = null;
        }
        s.endMemorialVisit();
        s.getNavigation().stop();
    }
}
