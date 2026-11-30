package io.github.operagtx.hearthholm.item.shard;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side tool & sword combat abilities for Wave G1 shard gear:
 * - Shard Pickaxe: 3x3 Rift Drill while sneaking, plus Ore Sense particle ping on mining stone.
 * - Shard Axe: tree felling up to 64 connected logs when >= 3 natural leaves touch the logs.
 * - Shard Shovel: 3x3 digging of shovel-mineable blocks while sneaking.
 * - Shard Hoe: left-click mature crop harvest + auto-replant using a seed from drops.
 * - Shard Sword: player heal cooldown helper on hitting Ashborn.
 */
public final class ShardToolAbilities {
    private ShardToolAbilities() {}

    private record FaceRecord(BlockPos pos, Direction face, long tick) {}
    private record OreSense(ResourceKey<Level> dimension, List<BlockPos> ores, long expiresAt) {}

    private static final ThreadLocal<Boolean> BREAKING_EXTRA = ThreadLocal.withInitial(() -> false);
    private static final Map<UUID, FaceRecord> LAST_BREAK_FACE = new HashMap<>();
    private static final Map<UUID, Long> ORE_SENSE_COOLDOWN = new HashMap<>();
    private static final Map<UUID, OreSense> ACTIVE_ORE_SENSE = new HashMap<>();
    private static final Map<UUID, Long> SWORD_HEAL_COOLDOWN = new HashMap<>();

    public static void init() {
        AttackBlockCallback.EVENT.register(ShardToolAbilities::onAttackBlock);
        PlayerBlockBreakEvents.AFTER.register(ShardToolAbilities::onBlockBroken);
        ServerTickEvents.END_SERVER_TICK.register(ShardToolAbilities::tickServer);
    }

    public static void reset() {
        LAST_BREAK_FACE.clear();
        ORE_SENSE_COOLDOWN.clear();
        ACTIVE_ORE_SENSE.clear();
        SWORD_HEAL_COOLDOWN.clear();
    }

    /** Players and combat settlers alike (G1.3). */
    public static void trySwordHeal(net.minecraft.world.entity.LivingEntity player) {
        long now = player.level().getGameTime();
        if (SWORD_HEAL_COOLDOWN.getOrDefault(player.getUUID(), 0L) > now) return;
        SWORD_HEAL_COOLDOWN.put(player.getUUID(), now + Balance.SHARD_SWORD_HEAL_COOLDOWN_TICKS);
        if (player.getHealth() < player.getMaxHealth()) {
            player.heal(Balance.SHARD_SWORD_HEAL_AMOUNT);
        }
        if (player.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.HEART, player.getX(), player.getY() + 1.8, player.getZ(), 3, 0.25, 0.2, 0.25, 0.02);
        }
    }

    public static boolean isOreSenseOnCooldown(ServerPlayer player) {
        return ORE_SENSE_COOLDOWN.getOrDefault(player.getUUID(), 0L) > player.level().getGameTime();
    }

    public static int activeOreSenseCount(ServerPlayer player) {
        OreSense s = ACTIVE_ORE_SENSE.get(player.getUUID());
        return s != null && s.expiresAt() > player.level().getGameTime() ? s.ores().size() : 0;
    }

    private static InteractionResult onAttackBlock(net.minecraft.world.entity.player.Player player, Level level, InteractionHand hand, BlockPos pos, Direction direction) {
        if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || player.isSpectator()
                || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.PASS;
        }
        LAST_BREAK_FACE.put(sp.getUUID(), new FaceRecord(pos.immutable(), direction, sl.getGameTime()));
        ItemStack tool = sp.getMainHandItem();
        if (tool.is(ModItems.SHARD_HOE)) {
            BlockState state = sl.getBlockState(pos);
            if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) {
                harvestAndReplant(sl, sp, pos, state, crop, tool);
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }

    private static void harvestAndReplant(ServerLevel sl, ServerPlayer sp, BlockPos pos, BlockState state, CropBlock crop, ItemStack tool) {
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(state, sl, pos, sl.getBlockEntity(pos), sp, tool));
        ItemStack clone = state.getCloneItemStack(sl, pos, true);
        Item seedItem = clone.isEmpty() ? crop.asItem() : clone.getItem();
        boolean replanted = false;
        if (seedItem != Items.AIR) {
            for (ItemStack d : drops) {
                if (!d.isEmpty() && d.is(seedItem)) {
                    d.shrink(1);
                    replanted = true;
                    break;
                }
            }
        }
        for (ItemStack d : drops) {
            if (!d.isEmpty()) {
                Block.popResource(sl, pos, d);
            }
        }
        if (replanted) {
            sl.setBlock(pos, crop.getStateForAge(0), 3);
        } else {
            sl.destroyBlock(pos, false);
        }
        sl.playSound(null, pos, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 0.8f, 1.0f);
        if (!sp.isCreative()) {
            tool.hurtAndBreak(1, sp, EquipmentSlot.MAINHAND);
        }
    }

    private static void onBlockBroken(Level level, net.minecraft.world.entity.player.Player player, BlockPos pos, BlockState state, net.minecraft.world.level.block.entity.BlockEntity be) {
        if (BREAKING_EXTRA.get() || level.isClientSide() || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return;
        }
        ItemStack tool = sp.getMainHandItem();
        if (tool.isEmpty()) return;

        if (tool.is(ModItems.SHARD_PICKAXE)) {
            if (!sp.isShiftKeyDown()) {   // G1.3 (owner): 3x3 by default, a single block while sneaking
                break3x3(sl, sp, pos, state, tool, true);
            }
            if (ShardGear.isStone(state)) {
                tryOreSense(sl, sp, pos);
            }
        } else if (tool.is(ModItems.SHARD_SHOVEL)) {
            if (sp.isShiftKeyDown() && state.is(BlockTags.MINEABLE_WITH_SHOVEL)) {
                break3x3(sl, sp, pos, state, tool, false);
            }
        } else if (tool.is(ModItems.SHARD_AXE)) {
            if (!sp.isShiftKeyDown() && state.is(BlockTags.LOGS)) {
                fellTree(sl, sp, pos, tool);
            }
        }
    }

    private static void break3x3(ServerLevel sl, ServerPlayer sp, BlockPos center, BlockState centerState, ItemStack tool, boolean pickaxeMode) {
        float centerHardness = centerState.getDestroySpeed(sl, center);
        if (centerHardness < 0.0f) return;
        Direction face = resolveFace(sp, center);
        List<BlockPos> targets = planeNeighbors(center, face);
        BREAKING_EXTRA.set(true);
        try {
            for (BlockPos p : targets) {
                if (!sp.isCreative() && tool.isEmpty()) break;
                if (!sl.mayInteract(sp, p)) continue;
                BlockState s = sl.getBlockState(p);
                if (s.isAir() || !s.getFluidState().isEmpty()) continue;
                if (s.hasBlockEntity() || sl.getBlockEntity(p) != null || ShardGear.isSettlementBlock(s)) continue;
                float h = s.getDestroySpeed(sl, p);
                if (h < 0.0f || h > centerHardness) continue;
                if (pickaxeMode ? !tool.isCorrectToolForDrops(s) : !s.is(BlockTags.MINEABLE_WITH_SHOVEL)) continue;
                Block.dropResources(s, sl, p, null, sp, tool);
                sl.destroyBlock(p, false);
                if (!sp.isCreative()) {
                    tool.hurtAndBreak(1, sp, EquipmentSlot.MAINHAND);
                }
            }
        } finally {
            BREAKING_EXTRA.set(false);
        }
    }

    private static Direction resolveFace(ServerPlayer sp, BlockPos pos) {
        FaceRecord rec = LAST_BREAK_FACE.get(sp.getUUID());
        if (rec != null && rec.pos.equals(pos) && sp.level().getGameTime() - rec.tick <= 200) {
            return rec.face;
        }
        Vec3 diff = Vec3.atCenterOf(pos).subtract(sp.getEyePosition());
        double ax = Math.abs(diff.x), ay = Math.abs(diff.y), az = Math.abs(diff.z);
        if (ay >= ax && ay >= az) return diff.y >= 0 ? Direction.DOWN : Direction.UP;
        if (ax >= az) return diff.x >= 0 ? Direction.WEST : Direction.EAST;
        return diff.z >= 0 ? Direction.NORTH : Direction.SOUTH;
    }

    private static List<BlockPos> planeNeighbors(BlockPos center, Direction face) {
        List<BlockPos> list = new ArrayList<>(8);
        Direction.Axis axis = face.getAxis();
        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) continue;
                BlockPos p = switch (axis) {
                    case Y -> center.offset(a, 0, b);
                    case X -> center.offset(0, a, b);
                    case Z -> center.offset(a, b, 0);
                };
                list.add(p);
            }
        }
        return list;
    }

    private static void fellTree(ServerLevel sl, ServerPlayer sp, BlockPos origin, ItemStack tool) {
        Set<BlockPos> visitedLogs = new LinkedHashSet<>();
        List<BlockPos> extraLogs = new ArrayList<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        visitedLogs.add(origin.immutable());
        queue.add(origin.immutable());

        while (!queue.isEmpty() && visitedLogs.size() < Balance.SHARD_AXE_MAX_LOGS) {
            BlockPos cur = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos nb = cur.offset(dx, dy, dz);
                        if (visitedLogs.contains(nb)) continue;
                        if (sl.getBlockState(nb).is(BlockTags.LOGS)) {
                            visitedLogs.add(nb);
                            extraLogs.add(nb);
                            queue.add(nb);
                            if (visitedLogs.size() >= Balance.SHARD_AXE_MAX_LOGS) break;
                        }
                    }
                    if (visitedLogs.size() >= Balance.SHARD_AXE_MAX_LOGS) break;
                }
                if (visitedLogs.size() >= Balance.SHARD_AXE_MAX_LOGS) break;
            }
        }

        if (extraLogs.isEmpty()) return;

        Set<BlockPos> naturalLeaves = new HashSet<>();
        outer:
        for (BlockPos logPos : visitedLogs) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos lp = logPos.offset(dx, dy, dz);
                        if (naturalLeaves.contains(lp)) continue;
                        BlockState ls = sl.getBlockState(lp);
                        if (ls.is(BlockTags.LEAVES) && ls.hasProperty(LeavesBlock.PERSISTENT) && !ls.getValue(LeavesBlock.PERSISTENT)) {
                            naturalLeaves.add(lp);
                            if (naturalLeaves.size() >= Balance.SHARD_AXE_MIN_NATURAL_LEAVES) break outer;
                        }
                    }
                }
            }
        }
        if (naturalLeaves.size() < Balance.SHARD_AXE_MIN_NATURAL_LEAVES) return;

        BREAKING_EXTRA.set(true);
        try {
            for (BlockPos logPos : extraLogs) {
                if (!sp.isCreative() && tool.isEmpty()) break;
                if (!sl.mayInteract(sp, logPos)) continue;
                BlockState ls = sl.getBlockState(logPos);
                if (!ls.is(BlockTags.LOGS)) continue;
                Block.dropResources(ls, sl, logPos, null, sp, tool);
                sl.destroyBlock(logPos, false);
                if (!sp.isCreative()) {
                    tool.hurtAndBreak(1, sp, EquipmentSlot.MAINHAND);
                }
            }
        } finally {
            BREAKING_EXTRA.set(false);
        }
    }

    private static void tryOreSense(ServerLevel sl, ServerPlayer sp, BlockPos origin) {
        long now = sl.getGameTime();
        if (ORE_SENSE_COOLDOWN.getOrDefault(sp.getUUID(), 0L) > now) return;
        if (sl.getRandom().nextInt(100) >= Balance.SHARD_PICK_ORE_SENSE_CHANCE_PERCENT) return;

        int r = Balance.SHARD_PICK_ORE_SENSE_RADIUS;
        List<BlockPos> ores = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(origin.offset(-r, -r, -r), origin.offset(r, r, r))) {
            if (ShardGear.isOre(sl.getBlockState(p))) {
                ores.add(p.immutable());
                if (ores.size() >= 48) break;
            }
        }
        ORE_SENSE_COOLDOWN.put(sp.getUUID(), now + Balance.SHARD_PICK_ORE_SENSE_COOLDOWN_TICKS);
        if (!ores.isEmpty()) {
            ACTIVE_ORE_SENSE.put(sp.getUUID(), new OreSense(sl.dimension(), ores, now + Balance.SHARD_PICK_ORE_SENSE_DURATION_TICKS));
            sendOreParticles(sl, sp, ores);
            sl.playSound(null, sp.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.7f, 1.3f);
        }
    }

    private static void tickServer(MinecraftServer server) {
        if (server.getTickCount() % 5 != 0 || ACTIVE_ORE_SENSE.isEmpty()) return;
        Iterator<Map.Entry<UUID, OreSense>> it = ACTIVE_ORE_SENSE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, OreSense> e = it.next();
            ServerPlayer sp = server.getPlayerList().getPlayer(e.getKey());
            if (sp == null || !(sp.level() instanceof ServerLevel sl) || !sl.dimension().equals(e.getValue().dimension())) {
                it.remove();
                continue;
            }
            if (sl.getGameTime() >= e.getValue().expiresAt()) {
                it.remove();
                continue;
            }
            sendOreParticles(sl, sp, e.getValue().ores());
        }
    }

    private static void sendOreParticles(ServerLevel sl, ServerPlayer sp, List<BlockPos> ores) {
        for (BlockPos p : ores) {
            if (sl.isLoaded(p) && ShardGear.isOre(sl.getBlockState(p))) {
                sl.sendParticles(sp, ParticleTypes.END_ROD, true, true, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 2, 0.35, 0.35, 0.35, 0.01);
            }
        }
    }
}
