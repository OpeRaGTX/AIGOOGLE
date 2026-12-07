package io.github.operagtx.hearthholm.entity.vehicle;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave W1: town shooters (archers and crossbowmen) take the seat of a free ballista of their own town within
 * {@link Balance#BALLISTA_SEEK} blocks while they have arrows, and stay there for their shift. A ballista whose settler
 * stops "manning" it (sleep, meal, a different task) throws the settler off after a few seconds, so nobody gets stuck on it.
 */
public final class Ballistas {
    /** Ballista -> the settler walking to it, and until when (game time). */
    private static final Map<UUID, UUID> RESERVED = new HashMap<>();
    private static final Map<UUID, Long> RESERVED_UNTIL = new HashMap<>();
    public static final int MIN_ARROWS = 2;

    private Ballistas() {}

    /** The task that seats {@code s} on a free ballista nearby, or null. */
    public static @Nullable Task man(SettlerEntity s) {
        if (s.getVehicle() instanceof BallistaEntity b && b.isAlive()) return new Man(b);
        if (s.count(Bolts::isAmmo) < MIN_ARROWS) return null;
        BallistaEntity b = freeNear(s);
        if (b == null) return null;
        RESERVED.put(b.getUUID(), s.getUUID());
        RESERVED_UNTIL.put(b.getUUID(), s.level().getGameTime() + 400);
        s.setStatus("to_ballista");
        return new Sequence(MoveTo.block(b.blockPosition(), 2.2), new Man(b));
    }

    /** W3: sets a ballista (owned by the settlement there) at {@code at}; null when the spot is blocked. */
    public static @Nullable BallistaEntity install(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at, float yaw) {
        BallistaEntity b = io.github.operagtx.hearthholm.registry.ModEntities.BALLISTA.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        if (b == null) return null;
        b.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, 0);
        if (!level.noCollision(b.getBoundingBox())) return null;
        b.setYBodyRot(yaw);
        b.setYHeadRot(yaw);
        Settlement st = io.github.operagtx.hearthholm.settlement.SettlementService.manager(level).at(level.dimension(), at);
        if (st != null) b.setSettlementId(st.id);
        level.addFreshEntity(b);
        level.playSound(null, at, net.minecraft.sounds.SoundEvents.ANVIL_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 0.5f, 1.2f);
        return b;
    }

    /** W3: an empty ballista mount on a finished ballista tower of the settler's town within reach, or null. */
    public static net.minecraft.core.@Nullable BlockPos emptyMount(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null) return null;
        net.minecraft.world.level.Level level = s.level();
        double r = Balance.BALLISTA_SEEK;
        for (io.github.operagtx.hearthholm.settlement.BuiltStructure bs : st.builtStructures) {
            if (!bs.blueprintId.getPath().equals("ballista_tower") || bs.origin.distSqr(s.blockPosition()) > r * r) continue;
            net.minecraft.world.phys.AABB box = bs.worldBox();
            if (box == null || !level.isLoaded(net.minecraft.core.BlockPos.containing(box.getCenter()))) continue;
            for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(
                    net.minecraft.core.BlockPos.containing(box.minX, box.minY, box.minZ), net.minecraft.core.BlockPos.containing(box.maxX - 1, box.maxY - 1, box.maxZ - 1))) {
                if (level.getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.BallistaMountBlock
                        && io.github.operagtx.hearthholm.block.BallistaMountBlock.ballistaOn(level, p) == null && level.getBlockState(p.above()).isAir())
                    return p.immutable();
            }
        }
        return null;
    }

    /** W3: walks a ballista (already in the settler's pockets) up to the empty mount and sets it there. */
    public static Task rearm(net.minecraft.core.BlockPos mount) {
        return new Sequence(MoveTo.block(mount.above(), 2.5), new Task() {
            @Override
            public Status tick(SettlerEntity s) {
                if (!(s.level() instanceof net.minecraft.server.level.ServerLevel level)) return Status.FAILED;
                if (s.distanceToSqr(mount.getX() + 0.5, mount.getY() + 1, mount.getZ() + 0.5) > 4.5 * 4.5) return Status.FAILED;
                if (io.github.operagtx.hearthholm.block.BallistaMountBlock.ballistaOn(level, mount) != null) return Status.DONE;
                if (!s.has(io.github.operagtx.hearthholm.registry.ModItems.BALLISTA)) return Status.FAILED;
                if (install(level, mount.above(), s.getYRot()) == null) return Status.FAILED;
                s.takeItem(io.github.operagtx.hearthholm.registry.ModItems.BALLISTA, 1);
                s.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
                s.gainXp(2);
                return Status.DONE;
            }
        });
    }

    public static @Nullable BallistaEntity freeNear(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null) return null;
        double r = Balance.BALLISTA_SEEK;
        long now = s.level().getGameTime();
        BallistaEntity best = null;
        double bd = Double.MAX_VALUE;
        for (BallistaEntity b : s.level().getEntitiesOfClass(BallistaEntity.class, s.getBoundingBox().inflate(r, 16, r),
                b -> b.isAlive() && b.free() && st.id.equals(b.settlementId()))) {
            UUID who = RESERVED.get(b.getUUID());
            if (who != null && !who.equals(s.getUUID()) && RESERVED_UNTIL.getOrDefault(b.getUUID(), 0L) > now) continue;
            double d = b.distanceToSqr(s);
            if (d < bd) { bd = d; best = b; }
        }
        return best;
    }

    /** Sits on the ballista (the ballista aims and fires) for a time slice; ends with the shift or without arrows. */
    static final class Man implements Task {
        private final BallistaEntity b;
        private int ticks;
        private boolean slice;

        Man(BallistaEntity b) { this.b = b; }

        @Override
        public Status tick(SettlerEntity s) {
            if (!b.isAlive() || b.isRemoved()) return Status.FAILED;
            if (s.getVehicle() != b) {
                if (!b.free() || s.distanceToSqr(b) > 3.5 * 3.5) return Status.FAILED;
                if (!s.startRiding(b, true, true)) return Status.FAILED;
                RESERVED.remove(b.getUUID());
            }
            b.manned(s.level().getGameTime());
            s.setStatus("manning_ballista");
            if (s.count(Bolts::isAmmo) <= 0) {
                s.stopRiding();
                return Status.DONE;
            }
            if (++ticks >= 600) {
                slice = true;
                return Status.DONE;
            }
            return Status.RUNNING;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (!slice && s.getVehicle() == b) s.stopRiding();
        }
    }
}
