package io.github.operagtx.treecapitator;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

@Mod("treecapitator")
public final class Treecapitator {
    // Drops fire synchronously, after the original log has been mined and paid for.
    private record Cut(ServerPlayer player, BlockPos dropAt, Tree tree) {}
    private static final ThreadLocal<Cut> ACTIVE = new ThreadLocal<>();

    public Treecapitator() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, Treecapitator::onDrops);
    }

    private static void onDrops(BlockDropsEvent event) {
        Cut running = ACTIVE.get();
        if (running != null) {
            // Cocoa and propagules may detach during neighbour updates without a breaker.
            BlockPos pos = event.getPos();
            if (event.getLevel() == running.player.level()
                    && (running.player == event.getBreaker() || event.getBreaker() == null)
                    && (running.tree.logs().contains(pos) || running.tree.crown().containsKey(pos)))
                gather(event, running.dropAt);
            return;
        }
        if (!(event.getBreaker() instanceof ServerPlayer player)) return;
        if (player.gameMode() != GameType.SURVIVAL || player.isShiftKeyDown()
                || !event.getTool().is(ItemTags.AXES) || !Tree.isTrunk(event.getState())) return;
        ServerLevel level = event.getLevel();
        BlockPos start = event.getPos().immutable();
        if (level.getBlockState(start).is(event.getState().getBlock())) return;
        Tree tree = Tree.find(level, start, event.getState());
        if (tree == null) return;

        // Keep items out of solid blocks even if a protection mod vetoes a later cut.
        gather(event, start);
        ACTIVE.set(new Cut(player, start, tree));
        try {
            ItemStack axe = player.getMainHandItem();
            for (BlockPos pos : tree.logs()) {
                if (pos.equals(start)) continue;
                if (axe.isEmpty() || !axe.is(ItemTags.AXES) || player.getMainHandItem() != axe
                        || !allowed(level, player, pos) || !level.getBlockState(pos).is(tree.wood())) return;
                // Routes through the usual protection, loot, durability and Unbreaking hooks.
                if (!player.gameMode.destroyBlock(pos) || level.getBlockState(pos).is(tree.wood())) return;
            }
            // The last log may have consumed the last point of durability.
            // Roll crown loot with the original enchantments, without charging for leaves.
            for (var entry : tree.crown().entrySet()) {
                BlockPos pos = entry.getKey();
                if (!allowed(level, player, pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (!state.is(entry.getValue()) || state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0
                        || CommonHooks.fireBlockBreak(level, player.gameMode(), player, pos, state).isCanceled()
                        || level.getBlockState(pos) != state) continue;
                ItemStack tool = event.getTool().copy();
                if (state.onDestroyedByPlayer(level, pos, player, tool, true, state.getFluidState())) {
                    state.getBlock().destroy(level, pos, state);
                    Block.dropResources(state, level, pos, null, player, tool);
                }
            }
        } finally {
            ACTIVE.remove();
        }
    }

    private static boolean allowed(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos)
            && player.mayInteract(level, pos)
            && !player.blockActionRestricted(level, pos, player.gameMode());
    }

    private static void gather(BlockDropsEvent event, BlockPos pos) {
        for (var item : event.getDrops()) {
            item.setPos(pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5);
            item.setDeltaMovement(0, 0, 0);
        }
    }
}
