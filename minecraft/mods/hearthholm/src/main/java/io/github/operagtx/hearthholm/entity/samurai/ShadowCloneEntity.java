package io.github.operagtx.hearthholm.entity.samurai;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Wave W8: a shadow clone called by the ninja suit. Weak (a few hearts, small blows), lives for
 * {@link Balance#SHADOW_CLONE_LIFE_TICKS} and fights its maker's foe - its job is to draw attacks and confuse.
 * It never hurts its maker or the maker's side, and is never saved (a reloaded clone fades at once).
 */
public class ShadowCloneEntity extends PathfinderMob {
    private @Nullable UUID owner;
    /** Which side the maker is on: true = the town (player or settler), false = the raiders. */
    private boolean townSide;
    private int life;

    public ShadowCloneEntity(EntityType<? extends ShadowCloneEntity> type, Level level) {
        super(type, level);
        this.xpReward = 0;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, Balance.SHADOW_CLONE_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.34)
                .add(Attributes.ATTACK_DAMAGE, Balance.SHADOW_CLONE_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, true));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
    }

    public void setup(LivingEntity maker, LivingEntity foe) {
        owner = maker.getUUID();
        townSide = maker instanceof Player || maker instanceof SettlerEntity;
        life = Balance.SHADOW_CLONE_LIFE_TICKS;
        setItemSlot(EquipmentSlot.MAINHAND, maker.getMainHandItem().copy());
        setDropChance(EquipmentSlot.MAINHAND, 0f);
        setTarget(foe);
    }

    public @Nullable UUID owner() {
        return owner;
    }

    @Override
    public boolean canAttack(LivingEntity t) {
        if (t.getUUID().equals(owner) || t instanceof ShadowCloneEntity) return false;
        if (townSide && (t instanceof Player || t instanceof SettlerEntity || t instanceof TownGolemEntity)) return false;
        if (!townSide && t instanceof AshbornEntity) return false;
        return super.canAttack(t);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel sl)) return;
        if (--life <= 0 || owner == null) fade(sl);
        else if (getTarget() != null && !getTarget().isAlive()) setTarget(null);
    }

    private void fade(ServerLevel sl) {
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 10, 0.3, 0.5, 0.3, 0.02);
        discard();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distSq) {
        return false;
    }
}
