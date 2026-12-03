package io.github.operagtx.hearthholm.entity.ai.tasks;

import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.crafting.Kilns;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Predicate;

/**
 * Wave R1: smelting without a furnace - the smith's forge fire at the anvil, the lumberjack's charcoal pit at the stake. Slow:
 * one item per {@code ticksPer}, fuel burnt from the pockets (sources tried in order), smoke and crackle while it works.
 */
public final class BurnAtSpot implements Task {
    private final BlockPos spot;
    private final Predicate<ItemStack> input;
    private final List<Predicate<ItemStack>> fuels;
    private final int ticksPer, max;
    private final String status;
    private final @org.jetbrains.annotations.Nullable String stat;
    private final MoveTo approach;
    private int ticks, done, buffer;

    public BurnAtSpot(BlockPos spot, Predicate<ItemStack> input, List<Predicate<ItemStack>> fuels, int ticksPer, int max, String status, @org.jetbrains.annotations.Nullable String stat) {
        this.stat = stat;
        this.spot = spot.immutable();
        this.input = input;
        this.fuels = fuels;
        this.ticksPer = ticksPer;
        this.max = max;
        this.status = status;
        this.approach = MoveTo.block(spot, 2.2);
    }

    public int done() { return done; }

    @Override
    public Status tick(SettlerEntity s) {
        Status st = approach.tick(s);
        if (st != Status.DONE) return st;
        ServerLevel level = (ServerLevel) s.level();
        s.getNavigation().stop();
        Vec3 top = Vec3.atCenterOf(spot).add(0, 0.6, 0);
        s.getLookControl().setLookAt(top);
        ticks++;
        if (ticks % 10 == 1) {
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, top.x, top.y + 0.2, top.z, 1, 0.15, 0.05, 0.15, 0.01);
            level.sendParticles(ParticleTypes.FLAME, top.x, top.y - 0.1, top.z, 2, 0.2, 0.05, 0.2, 0.01);
        }
        if (ticks % 40 == 1) level.playSound(null, spot, SoundEvents.CAMPFIRE_CRACKLE, SoundSource.BLOCKS, 0.8f, 0.9f + level.getRandom().nextFloat() * 0.2f);
        if (ticks % 20 == 1) s.swingArm(InteractionHand.MAIN_HAND);
        if (ticks < ticksPer) return Status.RUNNING;
        ticks = 0;
        int slot = -1;
        ItemStack res = ItemStack.EMPTY;
        for (int i = 0; i < s.inventory().getContainerSize(); i++) {
            ItemStack it = s.inventory().getItem(i);
            if (it.isEmpty() || Masterpieces.is(it) || !input.test(it)) continue;
            res = Kilns.result(level, Blocks.FURNACE.defaultBlockState(), it);
            if (!res.isEmpty()) { slot = i; break; }
        }
        if (slot < 0) return done > 0 ? Status.DONE : Status.FAILED;
        while (buffer < Kilns.UNITS_PER_ITEM) {
            int got = burnOne(s, slot);
            if (got <= 0) {
                s.setStatus("kiln_no_fuel");
                return done > 0 ? Status.DONE : Status.FAILED;
            }
            buffer += got;
        }
        ItemStack in = s.inventory().getItem(slot);
        if (in.isEmpty() || !input.test(in)) return done > 0 ? Status.DONE : Status.FAILED;   // the fuel used the last input
        buffer -= Kilns.UNITS_PER_ITEM;
        in.shrink(1);
        s.inventory().setChanged();
        s.store(res.copy());
        s.gainXp(1);
        if (stat != null && s.settlement() != null) s.settlement().count(stat, 1);
        done++;
        s.setStatus(status, res.getHoverName(), done, max);
        level.sendParticles(ParticleTypes.LAVA, top.x, top.y, top.z, 2, 0.1, 0.05, 0.1, 0.01);
        return done >= max ? Status.DONE : Status.RUNNING;
    }

    /** Burns one fuel item from the pockets, never the last item of the input stack being smelted. */
    private int burnOne(SettlerEntity s, int inputSlot) {
        for (Predicate<ItemStack> src : fuels) {
            for (int i = 0; i < s.inventory().getContainerSize(); i++) {
                ItemStack it = s.inventory().getItem(i);
                if (it.isEmpty() || Masterpieces.is(it) || !src.test(it) || Fuel.burn(it) <= 0) continue;
                if (i == inputSlot && it.getCount() <= 1) continue;
                int u = Fuel.burn(it);
                it.shrink(1);
                s.inventory().setChanged();
                return u;
            }
        }
        return 0;
    }

    @Override
    public void stop(SettlerEntity s) {
        approach.stop(s);
    }
}
