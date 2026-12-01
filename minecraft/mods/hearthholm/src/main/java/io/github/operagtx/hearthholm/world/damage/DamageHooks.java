package io.github.operagtx.hearthholm.world.damage;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Wave B1: cheap entry points invoked by vanilla mixins and Ashborn barrier-breaking goals.
 * Always verifies settlement bounds before recording.
 */
public final class DamageHooks {
    private DamageHooks() {}

    public static boolean isHostileEntity(@Nullable Entity e) {
        return e instanceof Enemy || e instanceof AshbornEntity;
    }

    public static boolean isHostileSource(@Nullable Entity direct, @Nullable Entity indirect) {
        if (direct instanceof Player || indirect instanceof Player
                || direct instanceof SettlerEntity || indirect instanceof SettlerEntity) {
            return false;
        }
        if (isHostileEntity(indirect) || isHostileEntity(direct)) return true;
        return direct instanceof Projectile proj && isHostileEntity(proj.getOwner());
    }

    public static void onExplosion(ServerExplosion explosion, List<BlockPos> targetBlocks) {
        if (targetBlocks.isEmpty()) return;
        Explosion.BlockInteraction mode = explosion.getBlockInteraction();
        if (mode == Explosion.BlockInteraction.KEEP || mode == Explosion.BlockInteraction.TRIGGER_BLOCK) return;
        if (!isHostileSource(explosion.getDirectSourceEntity(), explosion.getIndirectSourceEntity())) return;

        ServerLevel level = explosion.level();
        SettlementManager mgr = SettlementService.manager(level);
        if (mgr.all().isEmpty()) return;
        for (BlockPos pos : targetBlocks) {
            Settlement s = mgr.at(level.dimension(), pos);
            if (s != null) {
                DamageLog.record(level, s, pos, level.getBlockState(pos), DamageLog.REASON_EXPLOSION);
            }
        }
    }

    public static void onFireBurn(ServerLevel level, BlockPos pos, BlockState oldState) {
        SettlementManager mgr = SettlementService.manager(level);
        if (mgr.all().isEmpty()) return;
        Settlement s = mgr.at(level.dimension(), pos);
        if (s != null) {
            DamageLog.record(level, s, pos, oldState, DamageLog.REASON_FIRE);
        }
    }

    public static void onMobBreak(ServerLevel level, BlockPos pos, BlockState oldState, @Nullable Entity mob) {
        if (!isHostileEntity(mob)) return;
        SettlementManager mgr = SettlementService.manager(level);
        if (mgr.all().isEmpty()) return;
        Settlement s = mgr.at(level.dimension(), pos);
        if (s != null) {
            DamageLog.record(level, s, pos, oldState, DamageLog.REASON_MOB);
        }
    }
}
