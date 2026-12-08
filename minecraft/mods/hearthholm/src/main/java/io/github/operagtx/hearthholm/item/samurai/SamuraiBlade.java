package io.github.operagtx.hearthholm.item.samurai;

import io.github.operagtx.hearthholm.combat.DualWield;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wave W7: the samurai blade's dash, its smith-only forging, and the settlers who carry it.
 * <ul>
 *   <li>{@link #dash}: a flash step of up to {@link Balance#SAMURAI_DASH_BLOCKS} blocks along the look (stops at walls,
 *   steps up one block), cutting every foe whose body the path crosses for {@link Balance#SAMURAI_DASH_DAMAGE_X10}/10.
 *   Works for any living entity - players, settlers, and later the samurai raiders.</li>
 *   <li>{@link #forgeOptions}: the smith's only recipe for it, offered once the town has the research. There is no
 *   JSON recipe, so a crafting table never makes it.</li>
 *   <li>{@link #settlerTick}: a settler with a blade dashes at its target when it is 2..4.5 blocks away and in sight.</li>
 * </ul>
 */
public final class SamuraiBlade {
    private SamuraiBlade() {}

    /** Test counters. */
    public static int dashes, cuts, settlerDashes;
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_OFF = new HashMap<>();

    public static void reset() {
        dashes = cuts = settlerDashes = 0;
        COOLDOWN.clear();
        COOLDOWN_OFF.clear();
    }

    public static boolean isBlade(ItemStack st) {
        return st.getItem() instanceof SamuraiBladeItem;
    }

    // ---- the dash ----

    /** Dashes {@code e} along {@code dir}; returns the number of foes cut. Server side only. */
    public static int dash(LivingEntity e, Vec3 dir, InteractionHand hand) {
        return dash(e, dir, hand, Balance.SAMURAI_DASH_BLOCKS);
    }

    /** As {@link #dash(LivingEntity, Vec3, InteractionHand)}, but no farther than {@code maxBlocks}. */
    public static int dash(LivingEntity e, Vec3 dir, InteractionHand hand, double maxBlocks) {
        if (!(e.level() instanceof ServerLevel sl)) return 0;
        Vec3 horiz = new Vec3(dir.x, 0, dir.z);
        if (horiz.lengthSqr() < 1.0e-4) horiz = Vec3.directionFromRotation(0f, e.getYRot());
        horiz = horiz.normalize();
        Vec3 start = e.position();
        Vec3 end = start;
        double step = 0.25;
        double limit = Math.min(Balance.SAMURAI_DASH_BLOCKS, maxBlocks);
        for (double d = step; d <= limit + 1.0e-6; d += step) {
            Vec3 p = new Vec3(start.x + horiz.x * d, end.y, start.z + horiz.z * d);
            AABB box = e.getBoundingBox().move(p.subtract(start));
            if (!sl.noCollision(e, box)) {
                AABB up = box.move(0, 1.0, 0);
                if (!sl.noCollision(e, up)) break;   // a wall: stop before it
                p = p.add(0, 1.0, 0);
            }
            end = p;
        }
        List<LivingEntity> hit = victims(e, start, end);
        DamageSource src = e instanceof Player pl ? sl.damageSources().playerAttack(pl) : sl.damageSources().mobAttack(e);
        float dmg = Balance.SAMURAI_DASH_DAMAGE_X10 / 10f;
        for (LivingEntity t : hit) {
            if (t.hurtServer(sl, src, dmg)) {
                cuts++;
                t.knockback(0.35, -horiz.x, -horiz.z, src, (float) dmg, false);
                sl.sendParticles(ParticleTypes.SWEEP_ATTACK, t.getX(), t.getY(0.6), t.getZ(), 1, 0, 0, 0, 0);
                if (e instanceof Mob m && m.getTarget() == null) m.setTarget(t);
                if (e instanceof Player pl) pl.setLastHurtMob(t);
            }
        }
        // the trail, then the step itself
        Vec3 path = end.subtract(start);
        int n = Math.max(2, (int) (path.length() * 3));
        for (int i = 0; i <= n; i++) {
            Vec3 p = start.add(path.scale(i / (double) n));
            sl.sendParticles(ParticleTypes.CLOUD, p.x, p.y + 0.9, p.z, 1, 0.05, 0.15, 0.05, 0.0);
            if (i % 2 == 0) sl.sendParticles(ParticleTypes.CRIT, p.x, p.y + 1.0, p.z, 2, 0.1, 0.2, 0.1, 0.1);
        }
        e.teleportTo(end.x, end.y, end.z);
        e.setDeltaMovement(horiz.x * 0.25, Math.min(0, e.getDeltaMovement().y), horiz.z * 0.25);
        e.needsSync = true;
        e.syncVelocity = true;
        e.resetFallDistance();
        sl.playSound(null, e.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0f, 1.45f);
        if (!hit.isEmpty()) sl.playSound(null, e.blockPosition(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.0f, 1.2f);
        ItemStack blade = e.getItemInHand(hand);
        if (isBlade(blade) && !hit.isEmpty()) {
            blade.hurtAndBreak(hit.size(), e, hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
        }
        dashes++;
        return hit.size();
    }

    /** Foes whose body the path from {@code a} to {@code b} crosses. */
    static List<LivingEntity> victims(LivingEntity e, Vec3 a, Vec3 b) {
        AABB sweep = e.getBoundingBox().expandTowards(b.subtract(a)).inflate(0.6, 0.4, 0.6);
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity le : e.level().getEntitiesOfClass(LivingEntity.class, sweep, le -> le != e && le.isAlive() && !le.isSpectator())) {
            if (!foe(e, le)) continue;
            if (distXZToSegment(le.position(), a, b) > le.getBbWidth() / 2 + 0.9) continue;
            out.add(le);
        }
        return out;
    }

    /** Who the dash may cut: the dasher's target and whoever hunts it; for town folk also every hostile monster. */
    public static boolean foe(LivingEntity e, LivingEntity le) {
        if (e instanceof Mob m && m.getTarget() == le) return true;
        if (le instanceof Mob m && m.getTarget() == e) return true;
        if (e.getLastHurtMob() == le) return true;
        if (e instanceof io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity)   // W8: a samurai raider cuts the town's folk
            return le instanceof Player || le instanceof SettlerEntity || le instanceof TownGolemEntity;
        if (e instanceof Player || e instanceof SettlerEntity) return TownGolemEntity.isFoe(le);
        return false;
    }

    private static double distXZToSegment(Vec3 p, Vec3 a, Vec3 b) {
        double dx = b.x - a.x, dz = b.z - a.z;
        double len2 = dx * dx + dz * dz;
        double t = len2 < 1.0e-6 ? 0 : Math.max(0, Math.min(1, ((p.x - a.x) * dx + (p.z - a.z) * dz) / len2));
        double cx = a.x + dx * t - p.x, cz = a.z + dz * t - p.z;
        return Math.sqrt(cx * cx + cz * cz);
    }

    // ---- the smith's recipe ----

    /** The ingredients, one entry per item (the planner counts repeated entries). */
    public static List<Ingredient> ingredients() {
        List<Ingredient> l = new ArrayList<>();
        for (int i = 0; i < 6; i++) l.add(Ingredient.of(Items.IRON_INGOT));
        for (int i = 0; i < 2; i++) l.add(Ingredient.of(Items.DIAMOND));
        for (int i = 0; i < 2; i++) l.add(Ingredient.of(ModItems.STEEL_ROD));
        for (int i = 0; i < 2; i++) l.add(Ingredient.of(Items.LEATHER));
        l.add(Ingredient.of(Items.OBSIDIAN));
        return l;
    }

    public static boolean researched(Settlement st) {
        return Lab.has(st, LabTech.Tech.SAMURAI_BLADE);
    }

    /** Called by the planner for the smithy: adds the blade's recipe when the town knows it. */
    public static void forgeOptions(Settlement st, Item item, List<Recipes.Option> opts) {
        if (item == ModItems.SAMURAI_BLADE && researched(st)) {
            opts.add(new Recipes.Option(item, new ItemStack(item), ingredients(), RecipeType.CRAFTING));
        }
    }

    // ---- settlers ----

    /** Once a second from the military tick: a settler with a blade dashes at its target. */
    public static void settlerTick(SettlerEntity s, ServerLevel sl) {
        boolean main = isBlade(s.getMainHandItem());
        boolean off = isBlade(s.getOffhandItem()) && DualWield.allowed(s);
        if (!main && !off) return;
        LivingEntity target = s.getTarget();
        if (target == null || !target.isAlive() || s.isPassenger() || !s.onGround() || s.isSleeping()) return;
        double d = s.distanceTo(target);
        if (d < Balance.SAMURAI_SETTLER_DASH_MIN_X10 / 10.0 || d > Balance.SAMURAI_SETTLER_DASH_MAX_X10 / 10.0) return;
        if (!s.hasLineOfSight(target)) return;
        long now = sl.getGameTime();
        Map<UUID, Long> cd = main && COOLDOWN.getOrDefault(s.getUUID(), 0L) <= now ? COOLDOWN
                : off && COOLDOWN_OFF.getOrDefault(s.getUUID(), 0L) <= now ? COOLDOWN_OFF : null;
        if (cd == null) return;
        cd.put(s.getUUID(), now + Balance.SAMURAI_DASH_COOLDOWN_TICKS);
        InteractionHand hand = cd == COOLDOWN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        s.swingArm(hand);
        s.getLookControl().setLookAt(target);
        dash(s, target.position().subtract(s.position()), hand, Math.max(1.0, d - 1.0));   // stop at arm's length
        settlerDashes++;
    }
}
