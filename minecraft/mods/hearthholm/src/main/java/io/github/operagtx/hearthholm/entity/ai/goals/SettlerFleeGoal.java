package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

/**
 * All non-combatant (civilian) settlers flee from any hostile mob capable of attacking them
 * (monsters, slimes, phantoms, raiders, angry wolves, or mobs actively targeting a settler).
 * Military professions ({@link SettlerEntity#isCombatant()}) stand their ground and fight.
 */
public final class SettlerFleeGoal extends AvoidEntityGoal<LivingEntity> {
    private static final double SLEEP_WAKE_DIST_SQR = 6.5 * 6.5;
    private final SettlerEntity settler;

    public SettlerFleeGoal(SettlerEntity settler) {
        super(
                settler,
                LivingEntity.class,
                e -> isThreatTo(settler, e) && (!settler.isSleeping() || settler.distanceToSqr(e) <= SLEEP_WAKE_DIST_SQR),
                12.0f,
                1.0,
                1.25,
                EntitySelector.NO_CREATIVE_OR_SPECTATOR
        );
        this.settler = settler;
    }

    /** True if {@code e} is a hostile mob or angry creature that can attack this settler. */
    public static boolean isThreatTo(SettlerEntity settler, LivingEntity e) {
        if (e == settler || !e.isAlive() || e instanceof SettlerEntity || e instanceof Player) return false;
        if (e instanceof Enemy) return true;
        if (e instanceof NeutralMob nm && nm.isAngry()) return true;
        if (e instanceof Mob m) {
            LivingEntity target = m.getTarget();
            if (target == settler || target instanceof SettlerEntity) return true;
        }
        return settler.getLastHurtByMob() == e;
    }

    @Override
    public boolean canUse() {
        if (settler.isCombatant() || settler.isMiner() || !settler.isAlive()) return false;   // wave N3: the miner decides for himself (MinerDefence, MinerEscapeGoal)
        return super.canUse();
    }

    @Override
    public boolean canContinueToUse() {
        if (settler.isCombatant() || settler.isMiner() || !settler.isAlive()) return false;
        return super.canContinueToUse();
    }

    @Override
    public void start() {
        if (settler.getVehicle() instanceof SeatEntity) {
            settler.stopRiding();
        }
        if (settler.isSleeping()) {
            settler.stopSleeping();
        }
        settler.setStatus("fleeing");
        super.start();
    }
}
