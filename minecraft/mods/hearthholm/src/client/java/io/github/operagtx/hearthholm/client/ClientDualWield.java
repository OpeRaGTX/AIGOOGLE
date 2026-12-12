package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.combat.DualWield;
import io.github.operagtx.hearthholm.network.Payloads;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Wave W2: the client half of dual wielding. A left click at an entity while the main hand is still recharging (and the
 * off hand is ready) becomes an off-hand blow: the off arm swings here and the server strikes
 * ({@link Payloads.OffhandAttack}). A second thin bar under the crosshair shows the off hand's charge.
 */
public final class ClientDualWield {
    private ClientDualWield() {}

    private static boolean allowed;
    private static int flags;
    private static int offTicks = 1000;
    /** W3: client-side parry cooldown, so a held use key does not flood the server. */
    private static int parryCooldown;

    public static void register() {
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.DualWieldSync.TYPE, (p, ctx) -> ctx.client().execute(() -> { flags = p.flags(); allowed = p.allowed(); DualWield.clientAllowed = allowed; }));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post ev) -> {
            if (offTicks < 1000) offTicks++;
            if (parryCooldown > 0) parryCooldown--;
        });
        HudLayers.attachAfter(net.neoforged.neoforge.client.gui.VanillaGuiLayers.CROSSHAIR, Hearthholm.id("offhand_charge"), (g, tick) -> draw(g));
    }

    public static boolean allowed() { return allowed; }

    public static boolean can(int flag) { return (flags & flag) != 0; }

    /**
     * W3: the use key with a blade in each hand parries - unless the player looks at a block (doors, chests) or at a
     * friendly creature (a settler's menu). With a shard sword or a samurai blade in either hand the plain use key keeps its dash, and
     * parrying needs sneak + use.
     */
    public static boolean tryParry(Minecraft mc) {
        net.minecraft.client.player.LocalPlayer p = mc.player;
        if (!can(Payloads.DualWieldSync.PARRY) || p == null || mc.gameMode == null || mc.gameMode.isSpectator() || p.isHandsBusy() || !DualWield.armed(p)) return false;
        HitResult hit = mc.hitResult;
        if (hit != null && hit.getType() == HitResult.Type.BLOCK) return false;
        if (hit instanceof EntityHitResult eh && !(eh.getEntity() instanceof net.minecraft.world.entity.monster.Enemy)) return false;
        boolean shard = p.getMainHandItem().getItem() instanceof io.github.operagtx.hearthholm.item.shard.ShardSwordItem
                || p.getOffhandItem().getItem() instanceof io.github.operagtx.hearthholm.item.shard.ShardSwordItem
                || p.getMainHandItem().getItem() instanceof io.github.operagtx.hearthholm.item.samurai.SamuraiBladeItem   // W7: same as the shard sword
                || p.getOffhandItem().getItem() instanceof io.github.operagtx.hearthholm.item.samurai.SamuraiBladeItem;
        if (shard && !p.isShiftKeyDown()) return false;
        if (parryCooldown > 0) return true;   // swallowed: no use action while the parry recovers
        parryCooldown = io.github.operagtx.hearthholm.core.Balance.PARRY_COOLDOWN_TICKS;
        io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.BladeArt(Payloads.BladeArt.PARRY));
        p.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, false);
        return true;
    }

    /** W3: sneak + attack with both hands charged spins the whirlwind. */
    public static boolean tryWhirlwind(Minecraft mc) {
        net.minecraft.client.player.LocalPlayer p = mc.player;
        if (!can(Payloads.DualWieldSync.WHIRLWIND) || p == null || mc.gameMode == null || mc.gameMode.isSpectator() || p.isHandsBusy()
                || !p.isShiftKeyDown() || !DualWield.armed(p)) return false;
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK) return false;   // sneak-mining stays mining
        if (p.getAttackStrengthScale(0.5f) < 0.9f || offCharge(p) < 0.9f) return false;
        io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.BladeArt(Payloads.BladeArt.WHIRLWIND));
        p.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
        p.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, false);
        p.resetAttackStrengthTicker();
        offTicks = 0;
        return true;
    }

    /** The off hand's charge, 0..1. */
    public static float offCharge(Player p) {
        return Math.min(1f, offTicks / DualWield.attackDelay(p, p.getOffhandItem()));
    }

    /** Called before the vanilla attack; true when the click became an off-hand blow. */
    public static boolean tryOffhand(Minecraft mc) {
        net.minecraft.client.player.LocalPlayer p = mc.player;
        if (!allowed || p == null || mc.gameMode == null || mc.gameMode.isSpectator() || p.isHandsBusy()) return false;
        HitResult hit = mc.hitResult;
        if (!(hit instanceof EntityHitResult eh) || hit.getType() != HitResult.Type.ENTITY || !DualWield.armed(p)) return false;
        if (p.getAttackStrengthScale(0.5f) >= 0.9f || offCharge(p) < 0.9f) return false;
        Entity target = eh.getEntity();
        io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.OffhandAttack(target.getId()));
        p.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, false);
        offTicks = 0;
        return true;
    }

    private static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (!allowed || p == null || !mc.options.getCameraType().isFirstPerson() || !DualWield.armed(p)
                || mc.options.attackIndicator().get() != AttackIndicatorStatus.CROSSHAIR) return;
        float c = offCharge(p);
        if (c >= 1f) return;
        int x = g.guiWidth() / 2 - 8, y = g.guiHeight() / 2 - 7 + 22;
        g.fill(x - 1, y - 1, x + 17, y + 3, 0xA0000000);   // VIS3: outlined, with a lit tip
        g.fill(x, y, x + Math.round(16 * c), y + 2, io.github.operagtx.hearthholm.client.screen.HhTheme.CYAN);
        g.fill(x + Math.max(0, Math.round(16 * c) - 1), y, x + Math.round(16 * c), y + 2, 0xFFFFFFFF);
    }
}
