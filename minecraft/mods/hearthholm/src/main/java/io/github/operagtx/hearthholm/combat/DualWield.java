package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.mixin.LivingEntityAccessor;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Wave W2 "Dual wielding": after the laboratory research a sword or an axe in each hand. Each hand has its own swing
 * cooldown, so with both blades ready a fighter strikes twice as often; the off-hand blow deals full damage with the
 * off-hand weapon (its damage, speed, enchantments, durability).
 * <ul>
 *   <li>player: a left click while the main hand is still recharging strikes with the off hand
 *   ({@link Payloads.OffhandAttack}, validated here);</li>
 *   <li>settlers: {@code SettlerMeleeGoal} keeps a second cooldown for the off hand;</li>
 *   <li>the blow itself: {@link #asMainHand} swaps the hands (items and their attribute modifiers) for one call, so the
 *   vanilla attack code runs unchanged with the off-hand weapon.</li>
 * </ul>
 */
public final class DualWield {
    private DualWield() {}

    /** Game time of each player's last off-hand blow. */
    private static final Map<UUID, Long> LAST_OFF = new HashMap<>();
    /** The flag last sent to each player (so the client knows when to offer off-hand blows). */
    private static final Map<ServerPlayer, Integer> SENT = new java.util.WeakHashMap<>();   // a new player object after a reconnect gets the flag again

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(DualWield::tick);
        // a charged main-hand blow of a dual-wielding player lands even right after their own off-hand blow
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!level.isClientSide() && player instanceof ServerPlayer sp && armed(sp)
                    && sp.getAttackStrengthScale(0.5f) >= 0.9f && allowed(sp)) openGuard(entity);
            return net.minecraft.world.InteractionResult.PASS;
        });
    }

    /**
     * The target's hurt cooldown (half a second in vanilla) would swallow the second blade's blow, which comes about
     * every 6 ticks; a charged blow of a dual wielder clears it. Weak, spammed blows never do.
     */
    public static void openGuard(Entity target) {
        if (target instanceof LivingEntity le) le.damageCooldownTime = 0;
    }

    public static void reset() {
        LAST_OFF.clear();
        SENT.clear();
    }

    /** Swords (the shard sword too) and axes. */
    public static boolean isWeapon(ItemStack st) {
        return !st.isEmpty() && (st.is(ItemTags.SWORDS) || st.is(ItemTags.AXES));
    }

    public static boolean armed(LivingEntity e) {
        return isWeapon(e.getMainHandItem()) && isWeapon(e.getOffhandItem());
    }

    public static boolean researched(@Nullable Settlement s) {
        return Lab.has(s, LabTech.Tech.DUAL_WIELD);
    }

    /** A player may dual-wield once any settlement they manage has the research. */
    public static boolean allowed(ServerPlayer p) {
        return allowed(p, LabTech.Tech.DUAL_WIELD);
    }

    /** W3: a settlement the player manages has {@code tech} (and dual wielding). */
    public static boolean allowed(ServerPlayer p, LabTech.Tech tech) {
        for (Settlement s : SettlementService.manager(p.level()).all()) {
            if (researched(s) && Lab.has(s, tech) && SettlementService.canManage(p, s)) return true;
        }
        return false;
    }

    /** W3: the flags of {@link Payloads.DualWieldSync}. */
    public static int flags(ServerPlayer p) {
        int f = 0;
        for (Settlement s : SettlementService.manager(p.level()).all()) {
            if (!researched(s) || !SettlementService.canManage(p, s)) continue;
            f |= Payloads.DualWieldSync.DUAL;
            if (Lab.has(s, LabTech.Tech.PARRY)) f |= Payloads.DualWieldSync.PARRY;
            if (Lab.has(s, LabTech.Tech.WHIRLWIND)) f |= Payloads.DualWieldSync.WHIRLWIND;
        }
        return f;
    }

    /** Set by the client from {@link Payloads.DualWieldSync}, so client-side item code predicts the same as the server. */
    public static volatile boolean clientAllowed;

    /** Either side: the server checks the settlements, the client uses the synced flag. */
    public static boolean allowedFor(Player p) {
        return p instanceof ServerPlayer sp ? allowed(sp) : clientAllowed;
    }

    public static boolean allowed(SettlerEntity s) {
        return researched(s.settlement());
    }

    /** Ticks between two blows of {@code weapon} held by {@code e} (the vanilla 20 / attack speed). */
    public static float attackDelay(LivingEntity e, ItemStack weapon) {
        double speed = e.getAttributeValue(Attributes.ATTACK_SPEED) - addOf(e.getMainHandItem(), Attributes.ATTACK_SPEED)
                + addOf(weapon, Attributes.ATTACK_SPEED);
        return (float) (20.0 / Math.max(0.5, speed));
    }

    private static double addOf(ItemStack st, Holder<Attribute> attr) {
        double[] sum = {0};
        if (!st.isEmpty() && !st.isBroken()) st.forEachModifier(EquipmentSlot.MAINHAND, (a, m) -> {
            if (a.equals(attr) && m.operation() == AttributeModifier.Operation.ADD_VALUE) sum[0] += m.amount();
        });
        return sum[0];
    }

    /**
     * Runs {@code blow} with the hands swapped: the off-hand weapon sits in the main hand with its attribute modifiers
     * (damage, speed) applied, then everything is put back. A weapon that broke during the blow stays gone.
     */
    public static boolean asMainHand(LivingEntity e, BooleanSupplier blow) {
        ItemStack main = e.getMainHandItem(), off = e.getOffhandItem();
        swapModifiers(e, main, off);
        e.setItemSlot(EquipmentSlot.MAINHAND, off);
        e.setItemSlot(EquipmentSlot.OFFHAND, main);
        try {
            return blow.getAsBoolean();
        } finally {
            ItemStack used = e.getMainHandItem();
            e.setItemSlot(EquipmentSlot.MAINHAND, main);
            e.setItemSlot(EquipmentSlot.OFFHAND, used);
            swapModifiers(e, used, main);
        }
    }

    /** Takes the main-hand modifiers of {@code from} off and puts those of {@code to} on. */
    private static void swapModifiers(LivingEntity e, ItemStack from, ItemStack to) {
        if (!from.isEmpty()) from.forEachModifier(EquipmentSlot.MAINHAND, (a, m) -> {
            AttributeInstance inst = e.getAttributes().getInstance(a);
            if (inst != null) inst.removeModifier(m.id());
        });
        if (!to.isEmpty() && !to.isBroken()) to.forEachModifier(EquipmentSlot.MAINHAND, (a, m) -> {
            AttributeInstance inst = e.getAttributes().getInstance(a);
            if (inst != null) {
                inst.removeModifier(m.id());
                inst.addTransientModifier(m);
            }
        });
    }

    // ---- player ----

    /** W3: marks the off hand as just used (the whirlwind spends both charges). */
    public static void spendOff(Player p) {
        LAST_OFF.put(p.getUUID(), p.level().getGameTime());
    }

    /** Ticks since the player's last off-hand blow (large when never). */
    public static long offTicks(Player p) {
        Long last = LAST_OFF.get(p.getUUID());
        return last == null ? 100000L : p.level().getGameTime() - last;
    }

    /** The client asked for an off-hand blow at {@code entityId}. */
    public static void handleOffhandAttack(ServerPlayer p, int entityId) {
        if (!p.isAlive() || p.isSpectator() || !armed(p) || !allowed(p)) return;
        Entity target = p.level().getEntity(entityId);
        if (target == null || target == p || !p.isWithinEntityInteractionRange(target, 1.0)) return;
        long ticks = offTicks(p);
        if (ticks < 3) return;   // no faster than the client can click with a real cooldown
        p.resetLastActionTime();
        LAST_OFF.put(p.getUUID(), p.level().getGameTime());
        LivingEntityAccessor acc = (LivingEntityAccessor) p;
        int mainTicker = acc.hearthholm$attackStrengthTicker();
        acc.hearthholm$setAttackStrengthTicker((int) Math.min(ticks, 1000));
        p.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, false);
        if (ticks >= 0.9f * attackDelay(p, p.getOffhandItem())) openGuard(target);
        try {
            asMainHand(p, () -> {
                p.attack(target);
                return true;
            });
        } finally {
            acc.hearthholm$setAttackStrengthTicker(mainTicker);
        }
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            int now = flags(p);
            Integer was = SENT.put(p, now);
            if (was == null || was != now) ServerPlayNetworking.send(p, new Payloads.DualWieldSync(now));
        }
    }
}
