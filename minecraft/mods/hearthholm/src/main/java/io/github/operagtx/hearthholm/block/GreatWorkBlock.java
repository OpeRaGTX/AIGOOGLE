package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.town.GreatWorks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.Consumer;

/**
 * Wave G4: the heart of a great building (cathedral altar, lighthouse fire, great anvil, founder's plinth). Placed by a
 * player or a builder, it registers with the settlement it stands in; the building counts once enough of its blueprint
 * stands around it ({@link GreatWorks}). Pathfinding is blocked by {@link HorizontalBlock}.
 */
public class GreatWorkBlock extends HorizontalBlock {
    private final GreatWorks.Kind kind;

    public GreatWorkBlock(Properties properties, VoxelShape shape, GreatWorks.Kind kind) {
        super(properties, shape);
        this.kind = kind;
    }

    public GreatWorks.Kind kind() {
        return kind;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel sl && !oldState.is(this)) GreatWorks.onHeartPlaced(sl, pos, kind);
    }

    /** The block item shows what the building gives. */
    public static void tooltip(GreatWorks.Kind kind, Consumer<Component> out) {
        out.accept(Component.translatable("tooltip.hearthholm.great_work." + kind.id()).withStyle(net.minecraft.ChatFormatting.GRAY));
        out.accept(Component.translatable("tooltip.hearthholm.great_work_hint", Component.translatable("blueprint.hearthholm." + kind.blueprint()))
                .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    }

    /** Block item with the bonus tooltip. */
    public static final class HeartItem extends net.minecraft.world.item.BlockItem {
        private final GreatWorks.Kind kind;

        public HeartItem(GreatWorkBlock block, Item.Properties p) {
            super(block, p);
            this.kind = block.kind;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
            tooltip(kind, tooltip);
        }
    }
}
