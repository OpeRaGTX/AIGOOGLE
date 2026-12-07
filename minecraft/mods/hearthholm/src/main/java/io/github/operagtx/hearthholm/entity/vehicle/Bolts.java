package io.github.operagtx.hearthholm.entity.vehicle;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/**
 * Wave W3 "Special bolts": ballista ammunition after the laboratory research. Everything here is safe for the town:
 * the blast breaks no blocks and the flames are a short-lived patch that burns foes only, never spreading and never
 * setting blocks alight.
 * <ul>
 *   <li>{@link Kind#INCENDIARY}: the target and the foes around burn; a patch of flame stays on the ground for a while;</li>
 *   <li>{@link Kind#EXPLOSIVE}: a blast that hurts and throws back every foe around the hit;</li>
 *   <li>{@link Kind#CHAIN}: the bolt pierces up to three foes in a row.</li>
 * </ul>
 */
public final class Bolts {
    private Bolts() {}

    public enum Kind {
        ARROW(() -> Items.ARROW), INCENDIARY(() -> ModItems.INCENDIARY_BOLT), EXPLOSIVE(() -> ModItems.EXPLOSIVE_BOLT),
        CHAIN(() -> ModItems.CHAIN_BOLT);

        private final Supplier<Item> item;
        Kind(Supplier<Item> item) { this.item = item; }
        public Item item() { return item.get(); }
        public boolean special() { return this != ARROW; }

        public static @Nullable Kind of(ItemStack st) {
            for (Kind k : values()) if (!st.isEmpty() && st.is(k.item())) return k;
            return null;
        }
    }

    public static boolean isSpecial(ItemStack st) {
        Kind k = Kind.of(st);
        return k != null && k.special();
    }

    /** Arrows and bolts: anything a ballista can fire. */
    public static boolean isAmmo(ItemStack st) {
        return Kind.of(st) != null;
    }

    public static boolean researched(@Nullable Settlement s) {
        return Lab.has(s, LabTech.Tech.SPECIAL_BOLTS);
    }

    /** Whom the effects may hurt: foes only (a settler's bolt and a player's alike never hurt townsfolk). */
    static boolean victim(LivingEntity e, @Nullable LivingEntity shooter) {
        return e != shooter && e.isAlive() && TownGolemEntity.isFoe(e);
    }

    /**
     * The settler's pick for {@code target}: explosive into a crowd, incendiary at a foe that can burn, chain when foes
     * stand near each other; plain arrows otherwise or when it has no such bolt.
     */
    public static Kind choose(SettlerEntity s, ServerLevel level, LivingEntity target, boolean allowed) {
        if (allowed) {
            int near = level.getEntitiesOfClass(Mob.class, target.getBoundingBox().inflate(3.5), TownGolemEntity::isFoe).size();
            if (near >= 3 && has(s, Kind.EXPLOSIVE)) return Kind.EXPLOSIVE;
            if (!target.fireImmune() && !target.isInWaterOrRain() && target.getRemainingFireTicks() <= 0 && has(s, Kind.INCENDIARY))
                return Kind.INCENDIARY;
            if (near >= 2 && has(s, Kind.CHAIN)) return Kind.CHAIN;
        }
        if (has(s, Kind.ARROW)) return Kind.ARROW;
        if (allowed) for (Kind k : new Kind[]{Kind.CHAIN, Kind.INCENDIARY, Kind.EXPLOSIVE}) if (has(s, k)) return k;
        return Kind.ARROW;
    }

    private static boolean has(SettlerEntity s, Kind k) {
        return s.count(st -> st.is(k.item())) > 0;
    }

    /** The player's ammunition: the bolt in the main hand (once researched), else any arrow; null when out. */
    public static @Nullable Kind takeFor(Player p, boolean allowed) {
        ItemStack hand = p.getMainHandItem();
        Kind k = Kind.of(hand);
        if (k != null && (!k.special() || allowed)) {
            if (!p.getAbilities().instabuild) hand.shrink(1);
            return k;
        }
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (st.is(Items.ARROW)) {
                if (!p.getAbilities().instabuild) st.shrink(1);
                return Kind.ARROW;
            }
        }
        return p.getAbilities().instabuild ? Kind.ARROW : null;
    }

    // ---- effects ----

    /** A ring of flame on the ground: burns foes inside for {@link Balance#BOLT_FIRE_TICKS}, touches no block. */
    private record FirePatch(ServerLevel level, Vec3 at, @Nullable LivingEntity shooter, long until) {}

    private static final List<FirePatch> PATCHES = new ArrayList<>();

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Bolts::tick);
    }

    public static void reset() {
        PATCHES.clear();
    }

    public static int activePatches() { return PATCHES.size(); }

    public static void ignite(ServerLevel level, Vec3 at, @Nullable LivingEntity shooter, @Nullable LivingEntity hit) {
        if (hit != null && victim(hit, shooter)) hit.igniteForSeconds(Balance.BOLT_BURN_SECONDS);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(Balance.BOLT_FIRE_RADIUS), e -> victim(e, shooter)))
            e.igniteForSeconds(Balance.BOLT_BURN_SECONDS);
        PATCHES.add(new FirePatch(level, at, shooter, level.getGameTime() + Balance.BOLT_FIRE_TICKS));
        level.sendParticles(ParticleTypes.FLAME, at.x, at.y + 0.3, at.z, 30, 1.2, 0.2, 1.2, 0.04);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRECHARGE_USE, SoundSource.NEUTRAL, 1f, 0.9f);
    }

    /** A blast that hurts foes only and breaks nothing. */
    public static void blast(ServerLevel level, Vec3 at, @Nullable LivingEntity shooter, net.minecraft.world.entity.Entity bolt) {
        double r = Balance.BOLT_BLAST_RADIUS;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(r), e -> victim(e, shooter))) {
            double d = Math.sqrt(e.distanceToSqr(at));
            if (d > r) continue;
            float dmg = (float) Mth.lerp(d / r, Balance.BOLT_BLAST_DAMAGE, Balance.BOLT_BLAST_DAMAGE * 0.35);
            e.damageCooldownTime = 0;
            e.hurtServer(level, level.damageSources().explosion(bolt, shooter), dmg);
            Vec3 push = e.position().subtract(at).normalize().scale(0.9 * (1 - d / (r + 1)));
            e.push(push.x, 0.35, push.z);
            e.needsSync = true;
        }
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 0.2, at.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + 0.4, at.z, 16, 1.0, 0.4, 1.0, 0.02);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.NEUTRAL, 2f, 1.1f);
    }

    private static void tick(MinecraftServer server) {
        if (PATCHES.isEmpty()) return;
        for (Iterator<FirePatch> it = PATCHES.iterator(); it.hasNext(); ) {
            FirePatch p = it.next();
            long now = p.level.getGameTime();
            if (now >= p.until || p.level.getServer() != server) { it.remove(); continue; }
            if (now % 4 == 0) {
                double r = Balance.BOLT_FIRE_RADIUS;
                p.level.sendParticles(ParticleTypes.FLAME, p.at.x, p.at.y + 0.1, p.at.z, 6, r * 0.5, 0.05, r * 0.5, 0.01);
                if (now % 12 == 0) p.level.sendParticles(ParticleTypes.SMOKE, p.at.x, p.at.y + 0.4, p.at.z, 3, r * 0.4, 0.1, r * 0.4, 0.01);
            }
            if (now % 10 == 0)
                for (LivingEntity e : p.level.getEntitiesOfClass(LivingEntity.class, new AABB(p.at, p.at).inflate(Balance.BOLT_FIRE_RADIUS, 1.5, Balance.BOLT_FIRE_RADIUS),
                        e -> victim(e, p.shooter)))
                    if (e.getRemainingFireTicks() < 40) e.igniteForSeconds(3);
        }
    }
}
