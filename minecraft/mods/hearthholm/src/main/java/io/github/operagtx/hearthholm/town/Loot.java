package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.entity.ashborn.RiftWispEntity;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/**
 * Wave I2: drops of hostile mobs killed by a settler or inside a settlement get a claim tag; guards and archers pick up tagged
 * drops (and the arrows an archer shot that lie on the ground) around their posts and carry them to the warehouse.
 */
public final class Loot {
    public static final String TAG = "hh_loot";

    private Loot() {}

    public static void init() {
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity.level() instanceof ServerLevel sl)) return;
            boolean hostile = entity instanceof Enemy
                    || (entity instanceof NeutralMob nm && nm.isAngry())
                    || (entity instanceof Mob m && m.getTarget() instanceof SettlerEntity);
            if (!hostile) return;
            boolean killedBySettler = source.getEntity() instanceof SettlerEntity
                    || entity.getLastHurtByMob() instanceof SettlerEntity;
            boolean inTown = SettlementService.manager(sl).at(sl.dimension(), entity.blockPosition()) != null;
            // wave N2: Ashborn raiders fall at the palisade or beyond it and the raid drops are the most valuable loot there is:
            // claim them whoever struck the blow, anywhere near the settlement, and keep them from despawning during the raid
            boolean ashborn = entity instanceof AshbornEntity || entity instanceof RiftWispEntity;
            boolean nearTown = ashborn && SettlementService.manager(sl).near(sl.dimension(), entity.blockPosition(), 48) != null;
            if (killedBySettler || inTown || nearTown) tagDrops(sl, entity.position(), ashborn);
        });
    }

    /** Marks fresh item drops around a point as town loot. */
    public static void tagDrops(ServerLevel level, Vec3 at) {
        tagDrops(level, at, false);
    }

    /** {@code valuable}: the drops also get the extended despawn timer (about half an hour instead of five minutes). */
    public static void tagDrops(ServerLevel level, Vec3 at, boolean valuable) {
        for (ItemEntity i : level.getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(4, 3, 4), e -> e.tickCount < 40)) {
            i.addTag(TAG);
            if (valuable) i.setExtendedLifetime();
        }
    }

    /** The closest claimable drop or loose own arrow within {@code radius} of {@code centre}. */
    public static @Nullable Entity nearest(SettlerEntity s, Vec3 centre, double radius) {
        AABB box = new AABB(centre, centre).inflate(radius, 4, radius);
        List<Entity> found = new java.util.ArrayList<>(s.level().getEntitiesOfClass(ItemEntity.class, box,
                e -> e.isAlive() && e.entityTags().contains(TAG) && !e.getItem().isEmpty()));
        if (io.github.operagtx.hearthholm.core.Professions.isShooter(s.professionId())) {
            found.addAll(s.level().getEntitiesOfClass(AbstractArrow.class, box, a -> a.isAlive() && a.getOwner() == s
                    && a.tickCount > 40 && a.getDeltaMovement().lengthSqr() < 1.0E-4));
        }
        return found.stream().min(Comparator.comparingDouble(s::distanceToSqr)).orElse(null);
    }

    public static boolean isLoot(Entity e) {
        return e instanceof ItemEntity || e instanceof AbstractArrow;
    }

    /** Puts what the entity holds into the settler's pockets; the rest of a stack stays on the ground. */
    public static void collect(SettlerEntity s, Entity e) {
        if (e instanceof ItemEntity item) {
            var rest = s.inventory().addItem(item.getItem().copy());
            if (rest.isEmpty()) item.discard(); else item.setItem(rest);
        } else if (e instanceof AbstractArrow arrow) {
            s.inventory().addItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW));
            arrow.discard();
        }
        s.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
    }
}
