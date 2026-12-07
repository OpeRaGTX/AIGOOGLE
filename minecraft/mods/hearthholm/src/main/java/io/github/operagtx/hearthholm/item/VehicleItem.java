package io.github.operagtx.hearthholm.item;

import io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.AABB;

import java.util.function.Supplier;

/**
 * Wave W1: places an engineer-built machine (the crop duster or a ballista) on the clicked block, facing away from the
 * player. A ballista remembers the settlement it stands in, so only that town's shooters take its seat.
 */
public class VehicleItem extends Item {
    private final Supplier<EntityType<? extends Mob>> type;

    public VehicleItem(Properties properties, Supplier<EntityType<? extends Mob>> type) {
        super(properties);
        this.type = type;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        BlockPos at = ctx.getClickedPos().relative(ctx.getClickedFace());
        EntityType<? extends Mob> t = type.get();
        AABB box = t.getDimensions().makeBoundingBox(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        if (!level.noCollision(box)) return InteractionResult.FAIL;
        Mob mob = t.create(level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (mob == null) return InteractionResult.FAIL;
        float yaw = ctx.getPlayer() == null ? 0 : ctx.getPlayer().getYRot();
        mob.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, 0);
        mob.setYBodyRot(yaw);
        mob.setYHeadRot(yaw);
        if (mob instanceof BallistaEntity b) {
            Settlement s = SettlementService.manager(level).at(level.dimension(), at);
            if (s != null) b.setSettlementId(s.id);
        }
        if (ctx.getItemInHand().has(net.minecraft.core.component.DataComponents.CUSTOM_NAME))
            mob.setCustomName(ctx.getItemInHand().getHoverName());
        level.addFreshEntity(mob);
        level.playSound(null, at, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.5f, 1.2f);
        if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) ctx.getItemInHand().shrink(1);
        return InteractionResult.SUCCESS;
    }
}
