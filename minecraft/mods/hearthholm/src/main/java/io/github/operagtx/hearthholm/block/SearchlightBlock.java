package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Wave W1: the engineer's searchlight. Always burns (light 15); natural monster spawns are suppressed within
 * {@link Balance#SEARCHLIGHT_SPAWN_RADIUS} (see the spawn mixin), and at night every monster within
 * {@link Balance#SEARCHLIGHT_GLOW_RADIUS} is lit up (glowing) so archers and the player see it through walls. At night a
 * sweeping beam of light circles slowly over the town.
 */
public class SearchlightBlock extends HorizontalBlock {
    private static final int PERIOD = 40;

    public SearchlightBlock(Properties properties, VoxelShape shape) {
        super(properties, shape);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && !oldState.is(this)) level.scheduleTick(pos, this, PERIOD);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.isDarkOutside()) {
            int r = Balance.SEARCHLIGHT_GLOW_RADIUS;
            for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(pos).inflate(r, 24, r), TownGolemEntity::isFoe)) {
                if (m.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= r * r)
                    m.addEffect(new MobEffectInstance(MobEffects.GLOWING, PERIOD + 30, 0, true, false));
            }
        }
        level.scheduleTick(pos, this, PERIOD);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!level.isDarkOutside()) return;
        // a slow sweeping beam: a line of light motes leaving the lamp head, turning once in ~16 s
        float angle = (level.getGameTime() % 320) / 320f * Mth.TWO_PI;
        double dx = -Mth.sin(angle), dz = Mth.cos(angle);
        double x = pos.getX() + 0.5, y = pos.getY() + 1.0, z = pos.getZ() + 0.5;
        for (int i = 1; i <= 6; i++) {
            double d = i * 1.6 + random.nextDouble() * 0.8;
            level.addParticle(ParticleTypes.END_ROD, x + dx * d, y + d * 0.35, z + dz * d, 0, 0, 0);
        }
    }

    public static Direction facing(BlockState state) { return state.getValue(FACING); }
}
