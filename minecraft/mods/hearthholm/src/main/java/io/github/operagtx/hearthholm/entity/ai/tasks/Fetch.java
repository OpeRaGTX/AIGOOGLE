package io.github.operagtx.hearthholm.entity.ai.tasks;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import io.github.operagtx.hearthholm.town.Loot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Wave I2: walks to a dropped item (or a loose arrow) with detour routing and picks it up. */
public final class Fetch implements Task {
    private final Entity target;
    private int ticks, repath, stuck, detourAttempts, detourTicks;
    private @Nullable Vec3 last;
    private @Nullable BlockPos detour;

    public Fetch(Entity target) {
        this.target = target;
    }

    @Override
    public Status tick(SettlerEntity s) {
        if (!target.isAlive() || ++ticks > 600) return ticks > 600 ? Status.FAILED : Status.DONE;
        if (s.distanceToSqr(target) < 2.25) {
            Loot.collect(s, target);
            s.getNavigation().stop();
            return Status.DONE;
        }
        double moveSpeed = 0.75 * s.moveFactor();
        if (detour != null) {
            detourTicks++;
            if (s.position().distanceToSqr(Vec3.atBottomCenterOf(detour)) <= 2.56 || detourTicks >= 50) {
                detour = null;
                detourTicks = 0;
                repath = 0;
            }
        } else if (--repath <= 0) {
            repath = 20;
            if (!s.getNavigation().moveTo(target, moveSpeed)) {
                BlockPos wp = SmartRouting.findDetourWaypoint(s, target.position(), detourAttempts++);
                if (wp != null) {
                    detour = wp;
                    detourTicks = 0;
                    s.getNavigation().moveTo(wp.getX() + 0.5, wp.getY(), wp.getZ() + 0.5, moveSpeed);
                }
            }
        }
        if (ticks % 20 == 0) {
            if (last != null && last.distanceToSqr(s.position()) < 0.16) {
                stuck += 20;
            } else {
                stuck = 0;
            }
            last = s.position();
            if (stuck >= 20) {
                if (s.horizontalCollision && s.onGround()) s.getJumpControl().jump();
                BlockPos wp = SmartRouting.findDetourWaypoint(s, target.position(), detourAttempts++);
                if (wp != null) {
                    detour = wp;
                    detourTicks = 0;
                    s.getNavigation().moveTo(wp.getX() + 0.5, wp.getY(), wp.getZ() + 0.5, moveSpeed);
                }
            }
            if (stuck >= 140) return Status.FAILED;
        }
        return Status.RUNNING;
    }

    @Override
    public void stop(SettlerEntity s) {
        detour = null;
        s.getNavigation().stop();
    }
}
