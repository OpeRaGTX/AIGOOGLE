package io.github.operagtx.hearthholm.party;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.BreakBlock;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/**
 * Wave R2: a miner who went "With me!" with the player. Besides following (done by {@code PartyActivity}) it lights dark
 * underground spots with torches from its pockets, picks up loot lying around (the player can toss things to it), digs ore
 * it can see near the player, and walks home on its own when the backpack is full or its health runs low. Fighting back is
 * the miner's usual self-defence.
 */
public final class MinerCompanion {
    private @Nullable Task task;
    private int nextLook, nextTorch, nextTorchSay;

    public static boolean isMiner(SettlerEntity s) {
        return s.professionId().equals(io.github.operagtx.hearthholm.core.Professions.MINER.id());
    }

    public static boolean ore(BlockState st) {
        return io.github.operagtx.hearthholm.entity.ai.jobs.MinerJob.isOre(st);
    }

    /** True while the miner is busy with its own thing this tick (the caller then skips following). */
    public boolean tick(SettlerEntity s, ServerPlayer owner, ServerLevel level, double distToOwner) {
        if (s.freeSlots() <= 0 || s.getHealth() < s.getMaxHealth() * Balance.COMPANION_HOME_HP_PCT / 100f) {
            String why = s.freeSlots() <= 0 ? "companion_home_full" : "companion_home_hurt";
            stop(s);
            s.leaveParty();
            s.say(s.freeSlots() <= 0 ? "companion_full" : "party_leave");
            Party.sendHome(level.getServer(), s);
            PartyRoster.get(level.getServer()).remove(s.getUUID());
            owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable("message.hearthholm." + why, s.getName()));
            return true;
        }
        if (s.getTarget() != null) { stop(s); return false; }
        if (task != null) {
            if (distToOwner > Balance.COMPANION_LEASH) { stop(s); return false; }   // never wander off: the player comes first
            Task.Status st = task.tick(s);
            if (st == Task.Status.RUNNING) return true;
            task.stop(s);
            task = null;
        }
        if (--nextTorch <= 0) {
            nextTorch = 20;
            torch(s, level);
        }
        if (--nextLook > 0) return false;
        nextLook = 20;
        ItemEntity loot = loot(s, level, owner);
        if (loot != null) {
            s.setStatus("companion_loot");
            task = new io.github.operagtx.hearthholm.entity.ai.tasks.Sequence(new MoveTo(loot.position(), 1.2, 1.0),
                    new io.github.operagtx.hearthholm.entity.ai.tasks.Run(MinerCompanion::pickUp));
            return true;
        }
        BlockPos ore = ore(s, level, owner);
        if (ore != null) {
            s.setStatus("companion_ore", level.getBlockState(ore).getBlock().getName());
            if (s.getRandom().nextInt(3) == 0) s.say("companion_ore");
            task = new BreakBlock(ore, drops -> {
                for (ItemStack d : drops) s.store(d);
                var set = s.settlement();
                if (set != null) set.count("companion_ore", 1);
            });
            return true;
        }
        return false;
    }

    public void stop(SettlerEntity s) {
        if (task != null) task.stop(s);
        task = null;
    }

    /** Lights the spot the miner stands on when it is dark and underground (no torches in broad daylight on the surface). */
    private void torch(SettlerEntity s, ServerLevel level) {
        BlockPos at = s.blockPosition();
        if (level.getBrightness(LightLayer.BLOCK, at) > Balance.COMPANION_TORCH_LIGHT || level.getBrightness(LightLayer.SKY, at) > 7) return;
        if (!level.getBlockState(at).isAir() || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) return;
        if (!s.takeItem(Items.TORCH, 1)) {
            if (s.tickCount >= nextTorchSay) {
                nextTorchSay = s.tickCount + 1200;
                s.say("companion_no_torches");
            }
            return;
        }
        level.setBlock(at, Blocks.TORCH.defaultBlockState(), 3);
        level.playSound(null, at, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 0.8f, 1.0f);
        s.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
        var set = s.settlement();
        if (set != null) set.count("companion_torch", 1);
    }

    private static @Nullable ItemEntity loot(SettlerEntity s, ServerLevel level, ServerPlayer owner) {
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, new AABB(s.blockPosition()).inflate(Balance.COMPANION_REACH, 3, Balance.COMPANION_REACH),
                e -> e.isAlive() && !e.hasPickUpDelay() && e.distanceToSqr(owner) < Balance.COMPANION_LEASH * Balance.COMPANION_LEASH);
        return items.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(s))).orElse(null);
    }

    private static void pickUp(SettlerEntity s) {
        for (ItemEntity e : s.level().getEntitiesOfClass(ItemEntity.class, s.getBoundingBox().inflate(1.6, 1.0, 1.6), x -> x.isAlive() && !x.hasPickUpDelay())) {
            if (s.freeSlots() <= 0) return;
            s.store(e.getItem().copy());
            e.discard();
            s.level().playSound(null, s.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.3f, 1.4f);
        }
    }

    /** The nearest ore the miner can see: open to the air, within reach of the miner and close to the player. */
    private static @Nullable BlockPos ore(SettlerEntity s, ServerLevel level, ServerPlayer owner) {
        int r = Balance.COMPANION_REACH;
        BlockPos c = s.blockPosition(), best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -2, -r), c.offset(r, 3, r))) {
            if (!ore(level.getBlockState(p))) continue;
            if (p.distSqr(owner.blockPosition()) > Balance.COMPANION_LEASH * Balance.COMPANION_LEASH) continue;
            boolean open = false;
            for (Direction d : Direction.values()) if (level.getBlockState(p.relative(d)).isAir()) { open = true; break; }
            if (!open) continue;
            double d = p.distSqr(c);
            if (d < bestD) { bestD = d; best = p.immutable(); }
        }
        return best;
    }
}
