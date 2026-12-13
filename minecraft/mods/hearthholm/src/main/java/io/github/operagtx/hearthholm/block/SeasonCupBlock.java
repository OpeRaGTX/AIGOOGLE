package io.github.operagtx.hearthholm.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** SEA1: a season cup (gold, silver or bronze) for places 1-3. Decorative; right-click reads its engraving. */
public class SeasonCupBlock extends FacingEntityBlock {
    private static final VoxelShape SHAPE = box(3, 0, 3, 13, 12, 13);

    public SeasonCupBlock(Properties properties) { super(properties); }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPE; }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) { return false; }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new SeasonCupBlockEntity(pos, state); }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof net.minecraft.server.level.ServerPlayer sp && level.getBlockEntity(pos) instanceof SeasonCupBlockEntity cup && !cup.lines().isEmpty()) {
            Component line = Component.empty();
            for (Component c : cup.lines()) {
                if (!line.getString().isEmpty()) line = line.copy().append(" · ");
                line = line.copy().append(c);
            }
            sp.sendOverlayMessage(line);
        }
        return InteractionResult.SUCCESS;
    }
}
