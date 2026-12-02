package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.goals.SettlerFleeGoal;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinerGear;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave N3: a miner is no fighter, but cave mobs killed him before. Every quarter second he sizes up the hostile mobs around him:
 * <ul>
 *   <li><b>fight</b> when a mob is within {@link Balance#MINER_THREAT_RANGE} blocks, at most {@link Balance#MINER_FIGHT_MAX_MOBS} are close, none is a
 *       brute (creeper, warden, ravager, ghast), his health is above {@link Balance#MINER_FIGHT_MIN_HP_PERCENT} percent and he has a sword: he draws it and
 *       uses the settler melee goal with {@link Balance#MINER_FIGHT_DAMAGE_PERCENT} percent damage and {@link Balance#MINER_FIGHT_SPEED_PERCENT} percent attack
 *       speed, and never chases further than {@link Balance#MINER_LEASH} blocks from where the fight began;</li>
 *   <li><b>flee</b> otherwise (also from mobs {@link Balance#MINER_WARY_RANGE} blocks away when he cannot fight): out of the mine to the marker, calling the
 *       guards ({@link Distress}) now and every five seconds, and back to work once nothing hostile is near.</li>
 * </ul>
 * He never targets owners, co-owners, settlers or pets (an owner is guarded by {@code SettlerEntity.setTarget}, the rest by the filter here).
 */
public final class MinerDefence {
    public enum Mode { NONE, FIGHT, FLEE }

    /** Per-settler state, held by the entity (not saved: after a reload he simply looks around again). */
    public static final class State {
        Mode mode = Mode.NONE;
        @Nullable Vec3 anchor;
        long seenAt, modeSince, distressAt;
        public Mode mode() { return mode; }
        public @Nullable Vec3 anchor() { return anchor; }
    }

    private static final Identifier DAMAGE_ID = Hearthholm.id("miner_fight_damage"), SPEED_ID = Hearthholm.id("miner_fight_speed");

    // test counters
    public static int fights, flees, distressCalls;
    public static List<SettlerEntity> lastAnswered = List.of();

    private MinerDefence() {}

    /** Brutes a miner never faces: they run from them. */
    private static boolean brute(Mob m) {
        return m instanceof Creeper || m instanceof Warden || m instanceof Ravager || m instanceof Ghast || !(m instanceof Enemy);
    }

    /** Hostile things worth a look: monsters, angry neutral mobs, whoever targets a settler or hurt him lately; never pets, settlers or players. */
    private static boolean threat(SettlerEntity s, Mob m) {
        if (m == s || !m.isAlive() || m instanceof SettlerEntity || NamedMobs.isPeaceful(m)) return false;
        if (m instanceof OwnableEntity o && o.getOwner() != null) return false;
        return SettlerFleeGoal.isThreatTo(s, m);
    }

    private static List<Mob> threats(SettlerEntity s, ServerLevel level) {
        double r = Balance.MINER_WARY_RANGE;
        List<Mob> out = new ArrayList<>(level.getEntitiesOfClass(Mob.class, s.getBoundingBox().inflate(r, 6, r),
                m -> threat(s, m) && s.distanceToSqr(m) <= r * r));
        LivingEntity hurtBy = s.getLastHurtByMob();   // whoever hit him within the last 5 seconds counts, even from afar
        if (hurtBy instanceof Mob m && s.tickCount - s.getLastHurtByMobTimestamp() < 100 && threat(s, m) && s.distanceToSqr(m) < 16 * 16 && !out.contains(m)) out.add(m);
        return out;
    }

    public static boolean canFight(SettlerEntity s) {
        return s.getHealth() > s.getMaxHealth() * Balance.MINER_FIGHT_MIN_HP_PERCENT / 100f && MinerGear.hasSword(s);
    }

    /** Every 5 ticks from the miner's AI step. */
    public static void tick(SettlerEntity s, ServerLevel level) {
        State st = s.minerState();
        long now = level.getGameTime();
        if (!s.isAlive() || !s.hasArrived() || s.isLeaving() || s.inParty()) {
            if (st.mode != Mode.NONE) set(s, st, Mode.NONE, now);
            return;
        }
        List<Mob> all = threats(s, level);
        if (all.isEmpty()) {
            if (st.mode != Mode.NONE && now - st.seenAt >= 40) set(s, st, Mode.NONE, now);
            return;
        }
        Mob nearest = null;
        double nd = Double.MAX_VALUE;
        List<Mob> near = new ArrayList<>();
        boolean closeBrute = false;
        LivingEntity hurtBy = s.tickCount - s.getLastHurtByMobTimestamp() < 100 ? s.getLastHurtByMob() : null;
        for (Mob m : all) {
            double d = s.distanceToSqr(m);
            double reach = brute(m) ? Balance.MINER_BRUTE_RANGE : Balance.MINER_THREAT_RANGE;
            if (d <= reach * reach || m == hurtBy) {   // whoever hit him lately is close enough, however far (an archer in the dark)
                near.add(m);
                if (brute(m)) closeBrute = true;
                if (d < nd) { nd = d; nearest = m; }
            }
        }
        if (s.isSleeping()) {   // a mob right next to the bed wakes him, the old behaviour of every civilian
            if (nd > 6.5 * 6.5) return;
            s.stopSleeping();
        }
        st.seenAt = now;
        boolean fighter = canFight(s);
        if (st.mode == Mode.FLEE) {
            if (near.isEmpty() && now - st.modeSince >= 300) { set(s, st, Mode.NONE, now); return; }   // an unreachable mob in the distance does not keep him out for ever
            if (now - st.distressAt >= 100 && nearest != null) callForHelp(s, nearest, st, now);
            return;
        }
        if (near.isEmpty()) {
            if (st.mode == Mode.FIGHT) return;                 // the last blows of a fight
            if (!fighter) set(s, st, Mode.FLEE, now, all.get(0)); // he cannot fight: from the wary distance, as every civilian runs
            return;
        }
        if (st.mode == Mode.FIGHT && st.anchor != null && s.position().distanceToSqr(st.anchor) > (double) Balance.MINER_LEASH * Balance.MINER_LEASH) {
            set(s, st, Mode.FLEE, now, nearest);               // dragged away from his spot: no chase, back to the mine entrance
            return;
        }
        if (closeBrute || near.size() > Balance.MINER_FIGHT_MAX_MOBS || !fighter) {
            set(s, st, Mode.FLEE, now, nearest);
            return;
        }
        if (st.mode != Mode.FIGHT) set(s, st, Mode.FIGHT, now, nearest);
        LivingEntity cur = s.getTarget();
        if (cur == null || !cur.isAlive() || (st.anchor != null && cur.position().distanceToSqr(st.anchor) > (double) Balance.MINER_LEASH * Balance.MINER_LEASH)) {
            Mob pick = null;
            double best = Double.MAX_VALUE;
            for (Mob m : near) {
                if (st.anchor != null && m.position().distanceToSqr(st.anchor) > (double) Balance.MINER_LEASH * Balance.MINER_LEASH) continue;
                double d = s.distanceToSqr(m);
                if (d < best) { best = d; pick = m; }
            }
            s.setTarget(pick);
        }
        if (!MinerGear.isSword(s.getMainHandItem())) s.equipFromPockets(MinerGear::isSword);
    }

    private static void set(SettlerEntity s, State st, Mode mode, long now) {
        set(s, st, mode, now, null);
    }

    private static void set(SettlerEntity s, State st, Mode mode, long now, @Nullable Mob cause) {
        if (st.mode == mode) return;
        Mode old = st.mode;
        st.mode = mode;
        st.modeSince = now;
        if (old == Mode.FIGHT) {
            penalty(s, false);
            s.setTarget(null);
            s.setAggressive(false);
        }
        switch (mode) {
            case FIGHT -> {
                st.anchor = s.position();
                penalty(s, true);
                if (s.getVehicle() instanceof SeatEntity) s.stopRiding();
                s.equipFromPockets(MinerGear::isSword);
                s.setStatus("miner_fight");
                Social.say(s, "miner_fight", 99);
                fights++;
            }
            case FLEE -> {
                s.setTarget(null);
                if (s.getVehicle() instanceof SeatEntity) s.stopRiding();
                s.setStatus("miner_flee");
                Social.say(s, "miner_flee", 99);
                flees++;
                if (cause != null) callForHelp(s, cause, st, now);
            }
            case NONE -> st.anchor = null;
        }
    }

    private static void callForHelp(SettlerEntity s, Mob attacker, State st, long now) {
        st.distressAt = now;
        distressCalls++;
        lastAnswered = Distress.raise(s, attacker);
    }

    /** The miner's blow is weaker than a fighter's while he fights; the modifiers go with the fight. */
    private static void penalty(SettlerEntity s, boolean on) {
        AttributeInstance dmg = s.getAttribute(Attributes.ATTACK_DAMAGE), spd = s.getAttribute(Attributes.ATTACK_SPEED);
        if (dmg != null) {
            dmg.removeModifier(DAMAGE_ID);
            if (on) dmg.addTransientModifier(new AttributeModifier(DAMAGE_ID, -(1.0 - Balance.MINER_FIGHT_DAMAGE_PERCENT / 100.0), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        if (spd != null) {
            spd.removeModifier(SPEED_ID);
            if (on) spd.addTransientModifier(new AttributeModifier(SPEED_ID, -(1.0 - Balance.MINER_FIGHT_SPEED_PERCENT / 100.0), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** Profession change, death, leaving: back to the neutral state (no penalty left on the attributes, no target). */
    public static void reset(SettlerEntity s) {
        State st = s.minerState();
        if (st.mode == Mode.NONE) return;
        if (st.mode == Mode.FIGHT) {
            penalty(s, false);
            s.setTarget(null);
        }
        st.mode = Mode.NONE;
        st.anchor = null;
    }
}
