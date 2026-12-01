package io.github.operagtx.hearthholm.world.damage;

import io.github.operagtx.hearthholm.block.*;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.jetbrains.annotations.Nullable;

/**
 * Wave B1: settlement damage journal recording blocks destroyed by hostile explosions, fire, or enemy mobs
 * so craftsmen restore the exact block state without touching player- or villager-broken blocks.
 */
public final class DamageLog {
    public static final String REASON_EXPLOSION = "explosion";
    public static final String REASON_FIRE = "fire";
    public static final String REASON_MOB = "mob";

    private DamageLog() {}

    public static boolean shouldRecord(BlockState state) {
        if (state.isAir() || state.is(BlockTags.FIRE) || !state.getFluidState().isEmpty()) return false;
        if (state.getBlock() instanceof CropBlock || state.is(BlockTags.SAPLINGS) || state.is(BlockTags.FLOWERS)
                || state.is(BlockTags.REPLACEABLE) || state.is(BlockTags.LEAVES)) {
            return false;
        }
        Block b = state.getBlock();
        if (b.asItem() == Items.AIR) return false;
        // Unique/block-entity settlement blocks are re-placed by the player to prevent duplicates.
        return !(b instanceof TownHallDeskBlock
                || b instanceof WorkSiteBlock
                || b instanceof WarehouseLedgerBlock
                || b instanceof WorkshopBlock
                || b instanceof MemorialStoneBlock
                || b instanceof GreatWorkBlock
                || b instanceof NoticeBoardBlock);
    }

    public static void record(ServerLevel level, @Nullable Settlement s, BlockPos pos, BlockState state, String reason) {
        if (s == null || !shouldRecord(state) || !s.contains(level.dimension(), pos)) return;

        BlockPos storePos = pos.immutable();
        BlockState storeState = state;
        if (state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) {
            storePos = storePos.below();
            storeState = state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        } else if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) {
            storePos = storePos.relative(state.getValue(BedBlock.FACING).getOpposite());
            storeState = state.setValue(BedBlock.PART, BedPart.FOOT);
        }

        final BlockPos targetPos = storePos;
        s.damageLog.removeIf(e -> e.pos().equals(targetPos));
        s.damageLog.add(new DamageEntry(targetPos, storeState, reason, level.getGameTime()));
        int cap = Math.max(16, Balance.DAMAGE_LOG_CAP);
        while (s.damageLog.size() > cap) {
            s.damageLog.removeFirst();
        }
        SettlementService.manager(level).setDirty();
    }

    public static void clearAt(ServerLevel level, BlockPos pos) {
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null || s.damageLog.isEmpty()) return;
        if (s.damageLog.removeIf(e -> e.pos().equals(pos))) {
            SettlementService.manager(level).setDirty();
        }
    }
}
