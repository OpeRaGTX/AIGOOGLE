package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import io.github.operagtx.hearthholm.mixin.LivingEntityAccessor;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wave W3: the two blade arts after "Dual wielding".
 * <ul>
 *   <li><b>Parry</b>: the use key with a blade in each hand opens a short window ({@link Balance#PARRY_WINDOW_TICKS});
 *   a melee blow from the front landing in it is turned aside - no damage, the attacker is stunned for a second, and
 *   the defender's next blow is a riposte ({@link Balance#RIPOSTE_MULT} damage). Settlers with two blades parry by
 *   chance ({@link Balance#SETTLER_PARRY_CHANCE}).</li>
 *   <li><b>Whirlwind</b>: sneak + attack with both hands charged cuts every foe within {@link Balance#WHIRLWIND_RADIUS}
 *   with both blades and spends both charges. Settlers spin when three or more foes press them.</li>
 * </ul>
 */
public final class BladeArts {
    private BladeArts() {}

    private static final Map<UUID, Long> PARRY_FROM = new HashMap<>();
    private static final Map<UUID, Long> PARRY_READY = new HashMap<>();
    /** Fighters (player or settler) whose next melee blow is a riposte, and until when. */
    private static final Map<UUID, Long> RIPOSTE = new HashMap<>();

    public static void register() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(BladeArts::allowDamage);
    }

    public static void reset() {
        PARRY_FROM.clear();
        PARRY_READY.clear();
        RIPOSTE.clear();
    }

    public static boolean parryResearched(SettlerEntity s) {
        return DualWield.allowed(s) && Lab.has(s.settlement(), LabTech.Tech.PARRY);
    }

    public static boolean whirlwindResearched(SettlerEntity s) {
        return DualWield.allowed(s) && Lab.has(s.settlement(), LabTech.Tech.WHIRLWIND);
    }

    public static void handle(ServerPlayer p, int kind) {
        if (!p.isAlive() || p.isSpectator() || !DualWield.armed(p)) return;
        if (kind == Payloads.BladeArt.PARRY) parry(p);
        else if (kind == Payloads.BladeArt.WHIRLWIND) whirlwind(p);
    }

    // ---- parry ----

    /** Opens the player's parry window (once per {@link Balance#PARRY_COOLDOWN_TICKS}). */
    public static boolean parry(ServerPlayer p) {
        if (!DualWield.allowed(p, LabTech.Tech.PARRY)) return false;
        long now = p.level().getGameTime();
        if (now < PARRY_READY.getOrDefault(p.getUUID(), 0L)) return false;
        PARRY_FROM.put(p.getUUID(), now);
        PARRY_READY.put(p.getUUID(), now + Balance.PARRY_COOLDOWN_TICKS);
        p.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, true);
        p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_ATTACK_WEAK, SoundSource.PLAYERS, 0.7f, 1.6f);
        return true;
    }

    public static boolean parrying(LivingEntity e) {
        Long from = PARRY_FROM.get(e.getUUID());
        return from != null && e.level().getGameTime() - from <= Balance.PARRY_WINDOW_TICKS;
    }

    public static boolean riposteReady(LivingEntity e) {
        return RIPOSTE.getOrDefault(e.getUUID(), 0L) >= e.level().getGameTime();
    }

    /** A melee blow from a living attacker standing in front of {@code victim}. */
    private static @org.jetbrains.annotations.Nullable LivingEntity meleeAttacker(LivingEntity victim, DamageSource source) {
        Entity direct = source.getDirectEntity();
        if (!(source.getEntity() instanceof LivingEntity attacker) || direct != attacker || direct instanceof Projectile) return null;
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION) || source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_SHIELD)) return null;
        Vec3 look = victim.getViewVector(1f).multiply(1, 0, 1);
        Vec3 to = attacker.position().subtract(victim.position()).multiply(1, 0, 1);
        if (look.lengthSqr() > 1e-4 && to.lengthSqr() > 1e-4 && look.normalize().dot(to.normalize()) < 0.0) return null;   // from behind
        return attacker;
    }

    private static boolean allowDamage(LivingEntity victim, DamageSource source, float amount) {
        if (!(victim.level() instanceof ServerLevel level) || amount <= 0) return true;
        if (victim instanceof ServerPlayer p) {
            if (!parrying(p) || !DualWield.armed(p)) return true;
            LivingEntity attacker = meleeAttacker(p, source);
            if (attacker == null) return true;
            parried(level, p, attacker);
            p.sendOverlayMessage(Component.translatable("message.hearthholm.parried"));
            PARRY_FROM.remove(p.getUUID());
            ((LivingEntityAccessor) p).hearthholm$setAttackStrengthTicker(1000);   // the riposte may follow at once
            return false;
        }
        if (victim instanceof SettlerEntity s && DualWield.armed(s) && parryResearched(s)) {
            LivingEntity attacker = meleeAttacker(s, source);
            if (attacker == null || s.getRandom().nextFloat() >= Balance.SETTLER_PARRY_CHANCE) return true;
            parried(level, s, attacker);
            return false;
        }
        return true;
    }

    /** The clang, the sparks, the stunned attacker and the riposte. */
    private static void parried(ServerLevel level, LivingEntity defender, LivingEntity attacker) {
        Vec3 mid = defender.getEyePosition().add(attacker.getEyePosition()).scale(0.5);
        level.sendParticles(ParticleTypes.CRIT, mid.x, mid.y, mid.z, 14, 0.2, 0.2, 0.2, 0.4);
        level.sendParticles(ParticleTypes.ENCHANTED_HIT, mid.x, mid.y, mid.z, 6, 0.15, 0.15, 0.15, 0.2);
        level.playSound(null, defender.blockPosition(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.PLAYERS, 1f, 1.5f);
        level.playSound(null, defender.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.25f, 1.9f);
        int t = Balance.PARRY_STUN_TICKS;
        attacker.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t, 5, false, true));
        attacker.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, t, 9, false, true));
        if (attacker instanceof Mob m) m.getNavigation().stop();
        Vec3 push = attacker.position().subtract(defender.position()).multiply(1, 0, 1);
        if (push.lengthSqr() > 1e-4) {
            push = push.normalize().scale(0.45);
            attacker.push(push.x, 0.1, push.z);
            attacker.needsSync = true;
        }
        defender.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, true);
        RIPOSTE.put(defender.getUUID(), level.getGameTime() + Balance.RIPOSTE_TICKS);
    }

    /** Called from the damage mixin: the riposte multiplies the defender's next melee blow. */
    public static float modifyIncoming(LivingEntity target, DamageSource source, float amount) {
        if (RIPOSTE.isEmpty() || !(source.getEntity() instanceof LivingEntity attacker) || source.getDirectEntity() != attacker) return amount;
        Long until = RIPOSTE.get(attacker.getUUID());
        if (until == null) return amount;
        RIPOSTE.remove(attacker.getUUID());
        if (until < attacker.level().getGameTime()) return amount;
        if (target.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY(0.6), target.getZ(), 20, 0.3, 0.4, 0.3, 0.5);
            level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1f, 0.8f);
        }
        return amount * Balance.RIPOSTE_MULT;
    }

    // ---- whirlwind ----

    /** Foes around {@code e} the whirlwind cuts: monsters, and any mob that is after {@code e}. */
    public static List<LivingEntity> around(LivingEntity e) {
        double r = Balance.WHIRLWIND_RADIUS;
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity le : e.level().getEntitiesOfClass(LivingEntity.class, e.getBoundingBox().inflate(r, 1.5, r), le -> le != e && le.isAlive())) {
            if (le.distanceToSqr(e) > r * r) continue;
            if (TownGolemEntity.isFoe(le) || (le instanceof Mob m && m.getTarget() == e)) out.add(le);
        }
        return out;
    }

    /** The player's whirlwind: both hands must be charged; both charges are spent. Returns the number of foes cut. */
    public static int whirlwind(ServerPlayer p) {
        if (!DualWield.allowed(p, LabTech.Tech.WHIRLWIND)) return 0;
        float offDelay = DualWield.attackDelay(p, p.getOffhandItem());
        long offTicks = DualWield.offTicks(p);
        if (p.getAttackStrengthScale(0.5f) < 0.9f || offTicks < 0.9f * offDelay) return 0;
        List<LivingEntity> foes = around(p);
        LivingEntityAccessor acc = (LivingEntityAccessor) p;
        int full = 1000;
        for (LivingEntity t : foes) {
            DualWield.openGuard(t);
            acc.hearthholm$setAttackStrengthTicker(full);
            p.attack(t);
            DualWield.openGuard(t);
            acc.hearthholm$setAttackStrengthTicker((int) Math.min(offTicks, 1000));
            DualWield.asMainHand(p, () -> {
                p.attack(t);
                return true;
            });
        }
        acc.hearthholm$setAttackStrengthTicker(0);
        DualWield.spendOff(p);
        p.resetLastActionTime();
        p.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        p.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, true);
        spinFx((ServerLevel) p.level(), p);
        return foes.size();
    }

    /** A settler's whirlwind: both blades on every foe around. */
    public static int whirlwind(SettlerEntity s, ServerLevel level) {
        List<LivingEntity> foes = around(s);
        for (LivingEntity t : foes) {
            DualWield.openGuard(t);
            s.doHurtTarget(level, t);
            DualWield.openGuard(t);
            DualWield.asMainHand(s, () -> s.doHurtTarget(level, t));
        }
        s.swingArm(InteractionHand.MAIN_HAND);
        s.swingArm(InteractionHand.OFF_HAND);
        spinFx(level, s);
        return foes.size();
    }

    private static void spinFx(ServerLevel level, LivingEntity e) {
        double r = Balance.WHIRLWIND_RADIUS * 0.7;
        for (int i = 0; i < 8; i++) {
            double a = i * Mth.TWO_PI / 8;
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, e.getX() + Math.cos(a) * r, e.getY(0.55), e.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
        level.playSound(null, e.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.2f, 0.7f);
    }

    /** Test hook: a player's parry window counts as open now. */
    public static void openParryForTest(Player p) {
        PARRY_FROM.put(p.getUUID(), p.level().getGameTime());
    }
}
