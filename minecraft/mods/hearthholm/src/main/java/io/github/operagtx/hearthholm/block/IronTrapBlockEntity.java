package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.combat.Traps;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModBlockEntities;
import io.github.operagtx.hearthholm.registry.ModEffects;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** R6: what an iron trap holds - the caught mob, kept in place and bleeding - and how well the spot has paid off. */
public class IronTrapBlockEntity extends BlockEntity {
    private @Nullable UUID caught;
    private long placedDay = -1, lastCatchDay = -1;
    private int catches;
    private int bleed;
    private boolean tracked;

    public IronTrapBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.IRON_TRAP, pos, state);
    }

    public boolean holding() { return caught != null; }
    public int catches() { return catches; }
    public long placedDay() { return placedDay; }
    public long lastCatchDay() { return lastCatchDay; }

    public static void tick(Level level, BlockPos pos, BlockState state, IronTrapBlockEntity t) {
        if (!(level instanceof ServerLevel sl)) return;
        if (!t.tracked) {
            t.tracked = true;
            Traps.track(sl, pos);
            if (t.placedDay < 0) { t.placedDay = SettlementService.day(sl); t.setChanged(); }
        }
        if (t.caught == null) return;
        if (!(sl.getEntity(t.caught) instanceof LivingEntity mob) || !mob.isAlive()
                || mob.position().distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5) > 2.5 * 2.5) {
            t.caught = null;
            t.setChanged();
            return;
        }
        mob.addEffect(new MobEffectInstance(ModEffects.ENSNARED, 10, 0, false, false));
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5;
        if ((mob.getX() - cx) * (mob.getX() - cx) + (mob.getZ() - cz) * (mob.getZ() - cz) > 0.09) mob.teleportTo(cx, mob.getY(), cz);
        if (++t.bleed >= Balance.TRAP_BLEED_TICKS) {
            t.bleed = 0;
            mob.hurtServer(sl, sl.damageSources().generic(), Balance.TRAP_BLEED_DAMAGE);
            sl.sendParticles(ParticleTypes.DAMAGE_INDICATOR, mob.getX(), mob.getY() + 0.4, mob.getZ(), 2, 0.2, 0.1, 0.2, 0.05);
        }
    }

    /** A hostile mob stepped in: the jaws shut on it. Too big a mob (a boss) only takes the bite. */
    public void snap(ServerLevel level, Mob mob) {
        BlockState st = level.getBlockState(worldPosition);
        if (!(st.getBlock() instanceof IronTrapBlock)) return;
        level.setBlock(worldPosition, st.setValue(IronTrapBlock.SET, false), 3);
        level.playSound(null, worldPosition, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.2f, 0.7f);
        level.playSound(null, worldPosition, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 1f, 0.8f);
        level.sendParticles(ParticleTypes.CRIT, worldPosition.getX() + 0.5, worldPosition.getY() + 0.3, worldPosition.getZ() + 0.5, 10, 0.3, 0.1, 0.3, 0.1);
        mob.hurtServer(level, level.damageSources().generic(), Balance.TRAP_SNAP_DAMAGE);
        catches++;
        lastCatchDay = SettlementService.day(level);
        if (mob.isAlive() && mob.getMaxHealth() <= Balance.TRAP_MAX_HOLD_HEALTH) {
            caught = mob.getUUID();
            bleed = 0;
            mob.addEffect(new MobEffectInstance(ModEffects.ENSNARED, 10, 0, false, false));
            mob.teleportTo(worldPosition.getX() + 0.5, mob.getY(), worldPosition.getZ() + 0.5);
        }
        Settlement s = SettlementService.manager(level).at(level.dimension(), worldPosition);
        if (s != null) {
            s.count("trap_caught", 1);
            SettlementService.manager(level).setDirty();
        }
        setChanged();
    }

    /** Opens the jaws again (nothing is held). */
    public void rearm(ServerLevel level) {
        caught = null;
        IronTrapBlock.setOpen(level, worldPosition);
        setChanged();
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level instanceof ServerLevel sl) Traps.untrack(sl, worldPosition);
        tracked = false;
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.storeNullable("Caught", UUIDUtil.CODEC, caught);
        out.putLong("PlacedDay", placedDay);
        out.putLong("LastCatchDay", lastCatchDay);
        out.putInt("Catches", catches);
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        caught = in.read("Caught", UUIDUtil.CODEC).orElse(null);
        placedDay = in.getLongOr("PlacedDay", -1L);
        lastCatchDay = in.getLongOr("LastCatchDay", -1L);
        catches = in.getIntOr("Catches", 0);
    }
}
