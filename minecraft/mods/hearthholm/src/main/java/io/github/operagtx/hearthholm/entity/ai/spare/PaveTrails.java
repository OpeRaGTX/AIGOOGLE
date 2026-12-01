package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Wave P1: Mason idle duty #2 — converts heavily trodden grass/dirt cells in {@link Settlement#trailHeat}
 * into {@code minecraft:dirt_path} when Town Hall "Pave trails" toggle is enabled.
 */
public final class PaveTrails {
    private static final Set<net.minecraft.resources.Identifier> EXCLUDED_SITES = Set.of(
            WorkSiteTypes.FARM_ID, WorkSiteTypes.HERD_ID, WorkSiteTypes.FOREST_ID);

    private PaveTrails() {}

    public static @Nullable Task next(SettlerEntity mason) {
        Settlement st = mason.settlement();
        if (st == null || !st.paveTrails || st.trailHeat.isEmpty() || !(mason.level() instanceof ServerLevel level)) {
            return null;
        }
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        Iterator<Map.Entry<BlockPos, Integer>> it = st.trailHeat.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, Integer> e = it.next();
            if (e.getValue() < Balance.TRAIL_HEAT) continue;
            BlockPos pos = e.getKey();
            if (!level.isLoaded(pos)) continue;
            if (!canPave(level, st, pos)) {
                it.remove();
                continue;
            }
            double d = pos.distSqr(mason.blockPosition());
            if (d < bestDist) {
                bestDist = d;
                best = pos;
            }
        }
        return best == null ? null : new PaveTask(best);
    }

    public static boolean canPave(ServerLevel level, Settlement st, BlockPos pos) {
        if (!clearAbove(level.getBlockState(pos.above()))) return false;
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.GRASS_BLOCK) && !state.is(Blocks.DIRT) && !state.is(Blocks.COARSE_DIRT)
                && !state.is(Blocks.PODZOL) && !state.is(Blocks.ROOTED_DIRT)) {
            return false;
        }
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            if (level.isLoaded(near) && level.getBlockState(near).is(Blocks.FARMLAND)) return false;
        }
        for (Settlement.SiteRecord sr : st.sites) {
            if (!EXCLUDED_SITES.contains(sr.type())) continue;
            if (level.isLoaded(sr.pos()) && level.getBlockEntity(sr.pos()) instanceof WorkSiteBlockEntity w) {
                if (w.hasZone() && !w.zone().isEmpty()) {
                    if (w.zone().containsColumn(pos.getX(), pos.getZ())) return false;
                } else {
                    int r = w.option("radius");
                    int dx = pos.getX() - sr.pos().getX(), dz = pos.getZ() - sr.pos().getZ();
                    if (dx * dx + dz * dz <= r * r && Math.abs(pos.getY() - sr.pos().getY()) <= 6) return false;
                }
            }
        }
        return true;
    }

    /** Air, or a grass tuft / fern / dead bush the shovel clears away (never a flower, snow, water or a placed block). */
    private static boolean clearAbove(BlockState above) {
        if (above.isAir()) return true;
        return above.canBeReplaced() && above.getFluidState().isEmpty() && !above.is(BlockTags.FLOWERS)
                && !above.is(Blocks.SNOW) && !above.is(BlockTags.FIRE);
    }

    private static final class PaveTask implements Task {
        private final BlockPos target;
        private final MoveTo walk;
        private int ticks;

        PaveTask(BlockPos target) {
            this.target = target.immutable();
            this.walk = MoveTo.block(target.above(), 2.2);
        }

        @Override
        public Status tick(SettlerEntity s) {
            Settlement st = s.settlement();
            if (st == null || !st.paveTrails || !(s.level() instanceof ServerLevel level)) return Status.FAILED;
            s.setStatus("paving_trails");
            Status move = walk.tick(s);
            if (move != Status.DONE) return move;
            s.getNavigation().stop();
            s.getLookControl().setLookAt(Vec3.atCenterOf(target));
            if (!canPave(level, st, target)) {
                st.trailHeat.remove(target);
                return Status.DONE;
            }
            if (++ticks % 6 == 1) {
                s.swingArm(InteractionHand.MAIN_HAND);
                level.playSound(null, target, SoundEvents.SHOVEL_FLATTEN.value(), SoundSource.BLOCKS, 0.7f, 1.0f);
            }
            if (ticks < 20) return Status.RUNNING;
            BlockState old = level.getBlockState(target);
            if (!level.getBlockState(target.above()).isAir()) level.destroyBlock(target.above(), false);
            level.setBlock(target, Blocks.DIRT_PATH.defaultBlockState(), 3);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, old),
                    target.getX() + 0.5, target.getY() + 1.0, target.getZ() + 0.5, 6, 0.25, 0.05, 0.25, 0.02);
            st.trailHeat.remove(target);
            st.count("paved_trails", 1);
            s.gainXp(1);
            SettlementService.markDirty(s);
            return Status.DONE;
        }

        @Override
        public void stop(SettlerEntity s) {
            walk.stop(s);
        }
    }
}
