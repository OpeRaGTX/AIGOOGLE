package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.entity.golem.GiantGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.GolemKind;
import io.github.operagtx.hearthholm.entity.golem.PetGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.RiftGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.WoodGolemEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.social.BubbleLines;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Q1: the golem card - name, kind, character, level and experience, strength, its order, what its power does now, one
 * of its quotes, and the order buttons: "With me!", "Patrol", "Stay" (+ "Bag" for the pet, "Ride" for the wooden golem).
 */
public final class GolemScreen extends HhScreen {
    private final int entityId;
    private final Component quote;

    private GolemScreen(TownGolemEntity g) {
        super(g.getName(), 228, 196);
        entityId = g.getId();
        String pool = "golem." + g.character().id + ".quote";
        int n = Math.max(1, BubbleLines.count(pool));
        quote = Component.translatable("bubble.hearthholm." + pool + "." + (int) (Math.random() * n)).withStyle(ChatFormatting.ITALIC);
    }

    public static void show(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getEntity(entityId) instanceof TownGolemEntity g) mc.setScreenAndShow(new GolemScreen(g));
    }

    private TownGolemEntity golem() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getEntity(entityId) instanceof TownGolemEntity g ? g : null;
    }

    private void send(int action) {
        ClientPlayNetworking.send(new Payloads.GolemAction(entityId, action));
    }

    @Override
    protected void init() {
        super.init();
        TownGolemEntity g = golem();
        if (g == null) return;
        boolean town = g.kind().townGolem();
        int bx = left + 10, by = top + panelH - 44, bw = town ? 66 : 101;
        button(Component.translatable("gui.hearthholm.golem.follow"), bx, by, bw, 18, b -> { send(Payloads.GolemAction.FOLLOW); onClose(); });
        int x = bx + bw + 4;
        if (town) {
            button(Component.translatable("gui.hearthholm.golem.patrol"), x, by, bw, 18, b -> { send(Payloads.GolemAction.PATROL); onClose(); });
            x += bw + 4;
        }
        button(Component.translatable("gui.hearthholm.golem.stay"), x, by, bw, 18, b -> { send(Payloads.GolemAction.STAY); onClose(); });
        int y2 = by + 22;
        if (g instanceof PetGolemEntity) {
            button(Component.translatable("gui.hearthholm.golem.bag"), bx, y2, 101, 16, b -> send(Payloads.GolemAction.INVENTORY));
        } else if (g instanceof WoodGolemEntity) {
            button(Component.translatable("gui.hearthholm.golem.ride"), bx, y2, 101, 16, b -> { send(Payloads.GolemAction.RIDE); onClose(); });
        }
        button(Component.translatable("gui.hearthholm.golem.close"), left + panelW - 111, y2, 101, 16, b -> onClose());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        TownGolemEntity e = golem();
        if (e == null) {
            onClose();
            return;
        }
        GolemKind k = e.kind();
        int x = left + 10, y = top + 8, w = panelW - 20;
        text(g, e.getName(), x, y, TITLE);
        String kindName = fit(Component.translatable(k.translationKey()), w - font.width(e.getName()) - 10);
        text(g, kindName, left + panelW - 10 - font.width(kindName), y, DIM);
        y += 12;
        for (FormattedCharSequence line : font.split(Component.translatable("gui.hearthholm.golem.desc." + k.id), w)) {
            g.text(font, line, x, y, DIM, false);
            y += 10;
        }
        y += 2;
        inset(g, x - 2, y - 2, w + 4, 62);
        Component character = Component.translatable(e.character().translationKey()).withStyle(e.character().color);
        text(g, Component.translatable("gui.hearthholm.golem.level", e.golemLevel()), x + 2, y + 1, TITLE);
        text(g, Component.translatable("gui.hearthholm.golem.character", character), x + 70, y + 1, TEXT);
        y += 11;
        int lvl = e.golemLevel();
        if (lvl >= TownGolemEntity.MAX_LEVEL) {
            bar(g, x + 2, y, w - 4, 5, 1f, WARN);
            text(g, Component.translatable("gui.hearthholm.golem.xp_max"), x + 2, y + 7, DIM);
        } else {
            int from = TownGolemEntity.LEVEL_XP[lvl - 1], to = TownGolemEntity.LEVEL_XP[lvl];
            bar(g, x + 2, y, w - 4, 5, (e.xp() - from) / (float) Math.max(1, to - from), GOOD);
            text(g, Component.translatable("gui.hearthholm.golem.xp", e.xp(), to), x + 2, y + 7, DIM);
        }
        y += 18;
        float hp = e.getHealth() / e.getMaxHealth();
        text(g, Component.translatable("gui.hearthholm.golem.health", (int) Math.ceil(e.getHealth()), (int) Math.ceil(e.getMaxHealth())), x + 2, y, TEXT);
        bar(g, x + 110, y + 1, w - 112, 6, hp, hp > 0.5f ? GOOD : hp > 0.25f ? WARN : BAD);
        y += 11;
        Component status;
        int col = TEXT;
        if (e.isDormant()) {
            status = Component.translatable("gui.hearthholm.golem.dormant", Component.translatable("golem.hearthholm.repair." + k.id));
            col = BAD;
        } else if (e.isRetreating()) {
            status = Component.translatable("gui.hearthholm.golem.retreating");
            col = WARN;
        } else status = Component.translatable("gui.hearthholm.golem.mode", Component.translatable("gui.hearthholm.golem.mode." + e.mode()));
        text(g, fit(status, w - 4), x + 2, y, col);
        y += 11;
        text(g, fit(power(e), w - 4), x + 2, y, DIM);
        y += 16;
        List<FormattedCharSequence> q = font.split(Component.literal("« ").append(quote).append(" »"), w);
        for (int i = 0; i < Math.min(3, q.size()); i++) {
            g.text(font, q.get(i), x, y, 0xFFD8C8A8, false);
            y += 10;
        }
    }

    private static Component power(TownGolemEntity e) {
        if (e instanceof WoodGolemEntity w) return Component.translatable("gui.hearthholm.golem.power", (int) w.maxHurlDistance());
        if (e instanceof RiftGolemEntity r) return Component.translatable("gui.hearthholm.golem.spirits", r.spiritStrikes());
        if (e instanceof GiantGolemEntity) return Component.translatable("gui.hearthholm.golem.arrows");
        if (e.kind() == GolemKind.FLOWER) return Component.translatable("gui.hearthholm.golem.flowers", (700 - e.golemLevel() * 90 + 100) / 20);
        if (e instanceof PetGolemEntity p) return Component.translatable("gui.hearthholm.golem.bag_load." + Math.max(0, Math.min(3, p.load())));
        return Component.empty();
    }
}
