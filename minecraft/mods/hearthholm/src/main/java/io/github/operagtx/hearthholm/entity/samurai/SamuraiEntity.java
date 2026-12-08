package io.github.operagtx.hearthholm.entity.samurai;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.item.samurai.SamuraiBlade;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import org.jetbrains.annotations.Nullable;

/**
 * Wave W8: a samurai of the nation whose sword secrets the town stole. Marches on the town hall with the raid
 * machinery of the Ashborn (palisades, doors, targets), carries a samurai blade and dashes through its foes with it.
 * Drops: the blade (rare), tamahagane steel (rare); no Ashborn loot.
 */
public class SamuraiEntity extends AshbornEntity {
    private long dashReady;

    public SamuraiEntity(EntityType<? extends SamuraiEntity> type, Level level) {
        super(type, level);
        this.xpReward = 10;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return AshbornEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 26)
                .add(Attributes.MOVEMENT_SPEED, 0.31)
                .add(Attributes.ATTACK_DAMAGE, 2)
                .add(Attributes.ARMOR, 5);
    }

    @Override
    protected void equip(RandomSource random) {
        setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.SAMURAI_BLADE));
    }

    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason reason, @Nullable SpawnGroupData data) {
        SpawnGroupData out = super.finalizeSpawn(level, difficulty, reason, data);
        for (EquipmentSlot slot : EquipmentSlot.values()) setDropChance(slot, 0f);
        setDropChance(EquipmentSlot.MAINHAND, Balance.SAMURAI_BLADE_DROP_PERCENT / 100f);
        setDropChance(EquipmentSlot.HEAD, Balance.NINJA_GEAR_DROP_PERCENT / 100f);
        setDropChance(EquipmentSlot.CHEST, Balance.NINJA_GEAR_DROP_PERCENT / 100f);
        return out;
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (tickCount % 5 != 0 || !SamuraiBlade.isBlade(getMainHandItem())) return;
        LivingEntity t = getTarget();
        long now = level.getGameTime();
        if (t == null || !t.isAlive() || now < dashReady || !onGround() || isPassenger()) return;
        double d = distanceTo(t);
        if (d < Balance.SAMURAI_SETTLER_DASH_MIN_X10 / 10.0 || d > Balance.SAMURAI_SETTLER_DASH_MAX_X10 / 10.0 || !hasLineOfSight(t)) return;
        dashReady = now + Balance.SAMURAI_DASH_COOLDOWN_TICKS;
        getLookControl().setLookAt(t);
        swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        SamuraiBlade.dash(this, t.position().subtract(position()), InteractionHand.MAIN_HAND, Math.max(1.0, d - 1.0));
    }

    /** Test hook: the dash is ready now. */
    public void readyDash() {
        dashReady = 0;
    }

    /** Wave W9: the dojo garrison guards the rare materials and drops them more often. */
    public int materialChance(int base) {
        for (String t : entityTags()) {
            if (t.startsWith(io.github.operagtx.hearthholm.world.fort.FortGarrison.TAG_FORT)) return Math.max(base, Balance.DOJO_MATERIAL_DROP_PERCENT);
        }
        return base;
    }

    @Override
    protected boolean ashLoot() {
        return false;
    }

    @Override
    protected void extraLoot(ServerLevel level, RandomSource r) {
        if (r.nextInt(100) < materialChance(Balance.TAMAHAGANE_DROP_PERCENT)) spawnAtLocation(level, new ItemStack(ModItems.TAMAHAGANE));
        if (r.nextInt(100) < 15) spawnAtLocation(level, new ItemStack(ModItems.HEARTH_MARK));
    }
}
