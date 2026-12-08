package io.github.operagtx.hearthholm.entity.samurai;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Wave W8: a "samurai" who is really a ninja: lighter, faster, and wearing either the ninja mask (steps behind the one
 * it hits) or the ninja suit (calls two shadow clones). The gear works through {@link io.github.operagtx.hearthholm.combat.ShadowArts}
 * like on anybody else and drops at {@link Balance#NINJA_GEAR_DROP_PERCENT}. Drops shadow silk now and then.
 */
public class NinjaEntity extends SamuraiEntity {
    public NinjaEntity(EntityType<? extends NinjaEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return SamuraiEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.MOVEMENT_SPEED, 0.35)
                .add(Attributes.ARMOR, 3);
    }

    @Override
    protected void equip(RandomSource random) {
        super.equip(random);
        if (random.nextBoolean()) setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.NINJA_MASK));
        else setItemSlot(EquipmentSlot.CHEST, new ItemStack(ModItems.NINJA_SUIT));
    }

    @Override
    protected void extraLoot(ServerLevel level, RandomSource r) {
        if (r.nextInt(100) < materialChance(Balance.SHADOW_SILK_DROP_PERCENT)) spawnAtLocation(level, new ItemStack(ModItems.SHADOW_SILK));
        if (r.nextInt(100) < 15) spawnAtLocation(level, new ItemStack(ModItems.HEARTH_MARK));
    }
}
