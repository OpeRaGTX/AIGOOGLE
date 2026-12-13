package io.github.operagtx.hearthholm.entity;

import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.ai.jobs.HealerJob;
import io.github.operagtx.hearthholm.item.HealingSalveItem;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Wave S1 (pure move out of {@link SettlerEntity}): the fighter's side of a settler: barracks and retreat spots, when a wounded fighter or an archer without
 * arrows withdraws, and the once-a-second military tick (healing, salves, the knight's taunt, "comrades" mood, the cavalryman dismounting).
 * {@code SettlerEntity} keeps the public methods and delegates here.
 */
final class SettlerMilitary {
    private SettlerMilitary() {}

    /** In a valid barracks (a weapon rack within 8 blocks and 3 levels). */
    static boolean inBarracks(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null) return false;
        for (BuildingRecord b : st.buildings) {
            if (!b.valid() || !b.is(io.github.operagtx.hearthholm.crafting.Workshop.BARRACKS.role())) continue;
            for (BlockPos p : b.stations()) if (p.distSqr(s.blockPosition()) <= 64 && Math.abs(p.getY() - s.getBlockY()) <= 3) return true;
        }
        return false;
    }

    /** The nearest weapon rack of a valid barracks, or null. */
    static @Nullable BlockPos barracksSpot(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null) return null;
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BuildingRecord b : st.buildings) {
            if (!b.valid() || !b.is(io.github.operagtx.hearthholm.crafting.Workshop.BARRACKS.role())) continue;
            for (BlockPos p : b.stations()) {
                double d = p.distSqr(s.blockPosition());
                if (d < bd) { bd = d; best = p; }
            }
        }
        return best;
    }

    /** Where a badly hurt fighter withdraws to: the nearest barracks rack, else the nearest healer. */
    static @Nullable BlockPos retreatSpot(SettlerEntity s) {
        BlockPos best = barracksSpot(s);
        if (best != null) return best;
        double bd = Double.MAX_VALUE;
        for (SettlerEntity o : s.level().getEntitiesOfClass(SettlerEntity.class, s.getBoundingBox().inflate(64, 16, 64),
                x -> x.isAlive() && x.professionId().equals(Professions.HEALER.id()) && Objects.equals(x.settlementId(), s.settlementId()))) {
            double d = o.distanceToSqr(s);
            if (d < bd) { bd = d; best = o.blockPosition(); }
        }
        return best;
    }

    static boolean wantsRetreat(SettlerEntity s) {
        if (!s.isCombatant() || s.inParty() || s.getHealth() >= s.getMaxHealth() * 0.3f) return false;   // cheap checks before the entity scan
        if (io.github.operagtx.hearthholm.town.tournament.Tournament.fighter(s)) return false;   // TRN1: no retreat from the arena
        BlockPos spot = retreatSpot(s);
        if (spot == null) return false;
        boolean atRecovery = inBarracks(s) || spot.distSqr(s.blockPosition()) <= 9;
        return !(atRecovery && !s.hasImmediateThreat(10.0));
    }

    /** True while a wounded fighter (< 70 % HP) is safely recovering unless an enemy breaches within 6 blocks. */
    static boolean isWoundedRecovering(SettlerEntity s) {
        return s.isCombatant() && !s.inParty() && s.getHealth() < s.getMaxHealth() * 0.7f
                && retreatSpot(s) != null && !s.hasImmediateThreat(6.0);
    }

    /** Wave J1: a melee weapon (sword or axe) in the pockets or the off hand that an archer without arrows could fall back on. */
    static boolean hasMeleeWeapon(SettlerEntity s) {
        Predicate<ItemStack> melee = st -> st.is(ItemTags.SWORDS) || st.is(ItemTags.AXES);
        return melee.test(s.getOffhandItem()) || s.count(melee) > 0;
    }

    /**
     * Wave J1: an archer out of arrows, facing an enemy, withdraws when it has no melee weapon to fall back on or is below half
     * health; otherwise it fights with what it has, as before.
     */
    static boolean wantsArcherRetreat(SettlerEntity s) {
        return s.isCombatant() && !s.inParty() && s.needsArrows() && s.getTarget() != null && s.getTarget().isAlive()
                && (!hasMeleeWeapon(s) || s.getHealth() < s.getMaxHealth() * 0.5f) && archerRetreatSpot(s) != null;
    }

    /** The nearest patrol post of this profession, else the warehouse. */
    static @Nullable BlockPos archerRetreatSpot(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null) return null;
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        Identifier site = s.profession().siteType();
        if (site != null) for (Settlement.SiteRecord r : st.sitesOf(site)) {
            double d = r.pos().distSqr(s.blockPosition());
            if (d < bd) { bd = d; best = r.pos(); }
        }
        if (best == null) for (BlockPos p : st.storagePositions()) {
            double d = p.distSqr(s.blockPosition());
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    /** Once a second: slow natural healing (fast in a barracks), salves, the knight's taunt, "comrades" mood. */
    static void tick(SettlerEntity s, ServerLevel sl) {
        io.github.operagtx.hearthholm.combat.NamedMobs.clearIfPeaceful(s);
        long now = sl.getGameTime();
        io.github.operagtx.hearthholm.item.shard.ShardSettlerAbilities.tick(s, sl);   // G1.3: shard armour buffs and the sword dash
        io.github.operagtx.hearthholm.item.samurai.SamuraiBlade.settlerTick(s, sl);   // W7: the samurai blade's dash
        // wave L1: a cavalryman gets off his horse when the shift is over (unless on raid alarm or in a war-horn party), when he retreats, sleeps, or is no cavalryman any more
        Settlement stNow = s.settlement();
        boolean emergency = s.inParty() || (stNow != null && (stNow.alarm || stNow.rift.open()));
        boolean canTetherForSleep = Cavalry.canTetherNow(sl, s);
        if (s.isPassenger() && Cavalry.mountOf(s) != null
                && (s.isRetreating() || s.isSleeping() || !s.professionId().equals(Professions.CAVALRYMAN_ID)
                    || (!s.isWorkTime() && s.getTarget() == null && !emergency && !canTetherForSleep)))
            Cavalry.dismount(s);
        boolean barracks = s.isCombatant() && inBarracks(s);
        if (s.getHealth() < s.getMaxHealth() && now - s.lastHurt() > 100 && !(s.isSleeping() && s.hasThought("cold"))) {
            if (s.food() > 4) s.heal(barracks ? 1.25f : 0.25f);
            else if (barracks) s.heal(Balance.BARRACKS_HUNGRY_HEAL_X100 / 100f);
        }
        if (barracks && !s.isSleeping()) {
            s.addThought("comrades", Balance.MOOD_COMRADES, 6000);
            if (s.getHealth() < s.getMaxHealth() && s.getRandom().nextInt(8) == 0)
                sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, s.getX(), s.getY() + 1.6, s.getZ(), 1, 0.2, 0.2, 0.2, 0.0);
        }
        if (s.getHealth() < s.getMaxHealth() * 0.5f && s.has(ModItems.HEALING_SALVE)
                && !HealerJob.healerNear(s, 24)) {
            s.takeItem(ModItems.HEALING_SALVE, 1);
            s.heal(HealingSalveItem.HEAL);
            sl.sendParticles(ParticleTypes.HEART, s.getX(), s.getY() + 1.9, s.getZ(), 4, 0.3, 0.2, 0.3, 0.02);
            sl.playSound(null, s.blockPosition(), SoundEvents.GENERIC_DRINK.value(), SoundSource.NEUTRAL, 0.7f, 1.2f);
            Settlement st = s.settlement();
            if (st != null) st.stats.merge("salves_used", 1, Integer::sum);
        }
        if (s.isKnight() && now >= s.nextTaunt() && s.getHealth() > s.getMaxHealth() * 0.35f) {
            int n = 0;
            for (Mob m : sl.getEntitiesOfClass(Mob.class, s.getBoundingBox().inflate(10, 4, 10),
                    x -> x instanceof net.minecraft.world.entity.monster.Enemy && x.isAlive() && x.getTarget() != null && x.getTarget() != s
                            && !io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(x))) {
                m.setTarget(s);
                n++;
            }
            if (n > 0) {
                s.setNextTaunt(now + 160);
                sl.sendParticles(ParticleTypes.ANGRY_VILLAGER, s.getX(), s.getY() + 2.2, s.getZ(), 6, 0.4, 0.3, 0.4, 0.0);
                sl.playSound(null, s.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.NEUTRAL, 0.5f, 1.7f);
                Social.say(s, "taunt", 99);
                Settlement st = s.settlement();
                if (st != null) st.stats.merge("taunts", 1, Integer::sum);
            }
        }
    }
}
