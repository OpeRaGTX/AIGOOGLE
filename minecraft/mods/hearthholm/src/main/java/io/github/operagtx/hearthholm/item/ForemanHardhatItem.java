package io.github.operagtx.hearthholm.item;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Foreman's Hardhat (Каска прораба):
 * - Right-click block in BOX mode: marks 1st corner, then 2nd corner confirms cuboid clearing zone.
 * - Sneak + Right-click: toggles between BOX and SINGLE block clearing modes.
 * - Right-click in air: cancels pending corner selection.
 * - Miners from the village prioritize clearing marked blocks, then resume regular mine work.
 */
public class ForemanHardhatItem extends Item {
    public static final int MODE_BOX = 0;
    public static final int MODE_SINGLE = 1;

    public static class PlayerState {
        public int mode = MODE_BOX;
        public @Nullable BlockPos firstCorner = null;
    }

    private static final Map<UUID, PlayerState> STATES = new HashMap<>();

    public ForemanHardhatItem(Properties properties) {
        super(properties);
    }

    public static PlayerState getState(Player player) {
        return STATES.computeIfAbsent(player.getUUID(), k -> new PlayerState());
    }

    public static void sync(ServerPlayer player, @Nullable Settlement settlement) {
        PlayerState state = getState(player);
        List<BlockPos> tasks = settlement != null ? List.copyOf(settlement.foremanTasks()) : List.of();
        ServerPlayNetworking.send(player, new Payloads.ForemanSync(state.mode, state.firstCorner, tasks));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BlockPos clickedPos = ctx.getClickedPos();

        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) {
                PlayerState state = getState(player);
                state.mode = (state.mode == MODE_BOX) ? MODE_SINGLE : MODE_BOX;
                state.firstCorner = null;

                if (state.mode == MODE_BOX) {
                    player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_mode_box").withStyle(ChatFormatting.YELLOW));
                } else {
                    player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_mode_single").withStyle(ChatFormatting.GOLD));
                }
                level.playSound(null, clickedPos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 1.2f);
                if (player instanceof ServerPlayer sp) {
                    Settlement s = findSettlementFor(level, player, clickedPos);
                    sync(sp, s);
                }
            }
            return InteractionResult.SUCCESS;
        }

        if (level.isClientSide()) return InteractionResult.SUCCESS;
        ServerPlayer sp = (ServerPlayer) player;
        PlayerState state = getState(player);

        Settlement s = findSettlementFor(level, player, clickedPos);
        if (s == null) {
            player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_no_settlement").withStyle(ChatFormatting.RED));
            level.playSound(null, clickedPos, SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7f, 1.0f);
            state.firstCorner = null;
            sync(sp, null);
            return InteractionResult.FAIL;
        }

        if (state.mode == MODE_BOX) {
            if (state.firstCorner == null) {
                state.firstCorner = clickedPos.immutable();
                player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_first_corner",
                        clickedPos.getX(), clickedPos.getY(), clickedPos.getZ()).withStyle(ChatFormatting.AQUA));
                level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8f, 1.0f);
                sync(sp, s);
                return InteractionResult.SUCCESS;
            } else {
                BlockPos p1 = state.firstCorner;
                BlockPos p2 = clickedPos;
                state.firstCorner = null;

                int minX = Math.min(p1.getX(), p2.getX());
                int maxX = Math.max(p1.getX(), p2.getX());
                int minY = Math.min(p1.getY(), p2.getY());
                int maxY = Math.max(p1.getY(), p2.getY());
                int minZ = Math.min(p1.getZ(), p2.getZ());
                int maxZ = Math.max(p1.getZ(), p2.getZ());

                if (maxX - minX > 48 || maxY - minY > 48 || maxZ - minZ > 48) {
                    player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_box_too_big").withStyle(ChatFormatting.RED));
                    level.playSound(null, clickedPos, SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7f, 1.0f);
                    sync(sp, s);
                    return InteractionResult.FAIL;
                }

                List<BlockPos> toMine = new ArrayList<>();
                List<BlockPos> alreadyIn = new ArrayList<>();
                for (BlockPos p : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
                    BlockState bs = level.getBlockState(p);
                    if (!bs.isAir() && bs.getDestroySpeed(level, p) >= 0 && (bs.getFluidState().isEmpty() || !bs.getCollisionShape(level, p).isEmpty())) {
                        BlockPos im = p.immutable();
                        if (s.foremanTasks().contains(im)) {
                            alreadyIn.add(im);
                        } else {
                            toMine.add(im);
                        }
                    }
                }

                if (toMine.isEmpty() && !alreadyIn.isEmpty()) {
                    // All solid blocks in the box were already selected: deselect/remove them
                    for (BlockPos p : alreadyIn) {
                        s.removeForemanTask(p);
                    }
                    player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_box_removed", alreadyIn.size()).withStyle(ChatFormatting.YELLOW));
                    level.playSound(null, clickedPos, SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.6f, 1.2f);
                } else {
                    s.addForemanTasks(toMine);
                    player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_box_confirmed", toMine.size()).withStyle(ChatFormatting.GREEN));
                    level.playSound(null, clickedPos, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.4f);
                }
                SettlementService.syncForemanTasks((ServerLevel) level, s);
                sync(sp, s);
                return InteractionResult.SUCCESS;
            }
        } else {
            // Mode SINGLE
            if (s.foremanTasks().contains(clickedPos)) {
                s.removeForemanTask(clickedPos);
                player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_single_removed",
                        clickedPos.getX(), clickedPos.getY(), clickedPos.getZ()).withStyle(ChatFormatting.GRAY));
                level.playSound(null, clickedPos, SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.5f, 1.4f);
            } else {
                BlockState bs = level.getBlockState(clickedPos);
                if (bs.isAir() || bs.getDestroySpeed(level, clickedPos) < 0) {
                    return InteractionResult.FAIL;
                }
                s.addForemanTasks(List.of(clickedPos.immutable()));
                player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_single_added",
                        clickedPos.getX(), clickedPos.getY(), clickedPos.getZ(), s.foremanTasks().size()).withStyle(ChatFormatting.GREEN));
                level.playSound(null, clickedPos, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.PLAYERS, 0.8f, 1.2f);
            }
            SettlementService.syncForemanTasks((ServerLevel) level, s);
            sync(sp, s);
            return InteractionResult.SUCCESS;
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) {
                PlayerState state = getState(player);
                state.mode = (state.mode == MODE_BOX) ? MODE_SINGLE : MODE_BOX;
                state.firstCorner = null;

                if (state.mode == MODE_BOX) {
                    player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_mode_box").withStyle(ChatFormatting.YELLOW));
                } else {
                    player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_mode_single").withStyle(ChatFormatting.GOLD));
                }
                level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 1.2f);
                if (player instanceof ServerPlayer sp) {
                    Settlement s = findSettlementFor(level, player, player.blockPosition());
                    sync(sp, s);
                }
            }
            return InteractionResult.SUCCESS;
        }

        PlayerState state = getState(player);
        if (state.firstCorner != null) {
            if (!level.isClientSide()) {
                state.firstCorner = null;
                player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_cancelled").withStyle(ChatFormatting.YELLOW));
                level.playSound(null, player.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.5f, 1.0f);
                if (player instanceof ServerPlayer sp) {
                    Settlement s = findSettlementFor(level, player, player.blockPosition());
                    sync(sp, s);
                }
            }
            return InteractionResult.SUCCESS;
        }

        // Right-clicking in air with no pending corner clears all active foreman tasks in the settlement
        if (!level.isClientSide()) {
            Settlement s = findSettlementFor(level, player, player.blockPosition());
            if (s != null && s.hasForemanTasks()) {
                int count = s.foremanTasks().size();
                s.clearForemanTasks();
                SettlementService.syncForemanTasks((ServerLevel) level, s);
                if (player instanceof ServerPlayer sp) sync(sp, s);
                player.sendOverlayMessage(Component.translatable("message.hearthholm.foreman_all_cleared", count).withStyle(ChatFormatting.YELLOW));
                level.playSound(null, player.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.6f, 1.2f);
                return InteractionResult.SUCCESS;
            }
        }

        return super.use(level, player, hand);
    }

    public static @Nullable Settlement findSettlementFor(Level level, Player player, BlockPos pos) {
        if (!(level instanceof ServerLevel sl)) return null;
        var m = SettlementService.manager(sl);
        Settlement at = m.at(sl.dimension(), pos);
        if (at != null) return at;
        Settlement near = m.near(sl.dimension(), pos, 96);
        if (near != null) return near;
        for (Settlement s : m.all()) {
            if (s.dimension.equals(sl.dimension()) && (s.owner.equals(player.getUUID()) || s.center.closerThan(pos, 128))) {
                return s;
            }
        }
        return null;
    }
}
