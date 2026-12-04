package io.github.operagtx.hearthholm.entity.golem;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** R6: the bond between a miner and his stone golem. */
public final class StoneGolems {
    private StoneGolems() {}

    /** The loaded golem bound to {@code miner}, or null. */
    public static @Nullable StoneGolemEntity of(SettlerEntity miner) {
        if (!(miner.level() instanceof ServerLevel sl)) return null;
        UUID id = miner.getUUID();
        var found = sl.getEntities(ModEntities.STONE_GOLEM, g -> g.isAlive() && id.equals(g.owner()));
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The player used a golem heart on a settler: a miner without a golem gets one, standing up next to him. */
    public static void useHeart(ServerPlayer player, SettlerEntity miner, InteractionHand hand) {
        if (!(miner.level() instanceof ServerLevel sl)) return;
        if (!miner.professionId().equals(Professions.MINER.id())) {
            SettlementService.say(player, "golem_not_miner", miner.getName());
            return;
        }
        if (of(miner) != null) {
            SettlementService.say(player, "golem_has_one", miner.getName());
            return;
        }
        StoneGolemEntity g = ModEntities.STONE_GOLEM.create(sl, EntitySpawnReason.MOB_SUMMONED);
        if (g == null) return;
        BlockPos at = spotNear(sl, miner.blockPosition());
        g.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, miner.getYRot() + 180f, 0f);
        g.bind(miner);
        sl.addFreshEntity(g);
        ItemStack held = player.getItemInHand(hand);
        if (!player.getAbilities().instabuild) held.shrink(1);
        sl.playSound(null, at, SoundEvents.DEEPSLATE_PLACE, SoundSource.NEUTRAL, 1.2f, 0.6f);
        sl.playSound(null, at, SoundEvents.IRON_GOLEM_REPAIR, SoundSource.NEUTRAL, 1f, 0.7f);
        sl.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE_BRICKS.defaultBlockState()), at.getX() + 0.5, at.getY() + 0.6, at.getZ() + 0.5, 40, 0.4, 0.5, 0.4, 0.1);
        SettlementService.say(player, "golem_made", miner.getName());
    }

    /** A free spot with a floor next to {@code c} (the spot itself when nothing better). */
    static BlockPos spotNear(ServerLevel level, BlockPos c) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = c.relative(d);
            if (level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                    && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) return p;
        }
        return c;
    }
}
