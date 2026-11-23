package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.FallenHero;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Dedication screen opened when placing or right-clicking a Memorial Stone.
 * Displays the current epitaph (if dedicated) and the 3 most recently deceased residents
 * so the player can choose who this monument honors.
 */
public final class MemorialScreen extends HhScreen {
    private Views.Memorial view;

    public MemorialScreen(Views.Memorial view) {
        super(Component.translatable("gui.hearthholm.memorial.title"), 396, 234);
        this.view = view;
    }

    public static void show(Views.Memorial view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof MemorialScreen s && s.view.pos().equals(view.pos())) {
            s.view = view;
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new MemorialScreen(view));
        }
    }

    private int listStartY() {
        return view.dedicated() && view.current() != null ? top + 74 : top + 40;
    }

    @Override
    protected void init() {
        super.init();
        int rowY = listStartY();
        List<FallenHero> recent = view.recentThree();
        for (int i = 0; i < recent.size(); i++) {
            FallenHero hero = recent.get(i);
            boolean selectedHere = view.dedicated() && view.current() != null && view.current().id().equals(hero.id());
            Component btnLbl = Component.translatable(selectedHere
                    ? "gui.hearthholm.memorial.chosen_btn"
                    : "gui.hearthholm.memorial.dedicate_btn");
            Button b = button(fitLabel(btnLbl, 82), left + panelW - 96, rowY + 11, 84, 16, btn ->
                    ClientPlayNetworking.send(new Payloads.DedicateMemorial(view.pos(), hero.id())));
            b.active = !selectedHere;
            if (hero.defender()) {
                b.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.memorial.defender_tip",
                        Balance.FALLEN_COMRADES_DMG_PERCENT, Balance.FALLEN_COMRADES_ARMOR, Balance.MOOD_FOR_THE_FALLEN)));
            }
            rowY += 42;
        }

        button(fitLabel(Component.translatable("gui.hearthholm.memorial.close_btn"), 72),
                left + panelW - 88, top + panelH - 22, 80, 16, b -> onClose());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 10;
        int y = top + 8;
        int rightEdge = left + panelW - 10;

        text(g, Component.translatable("gui.hearthholm.memorial.title"), x, y, TITLE);
        Component morale = Component.translatable(view.heroMoraleActive()
                ? "gui.hearthholm.memorial.morale_on"
                : "gui.hearthholm.memorial.morale_off");
        int mw = font.width(morale);
        g.text(font, morale, rightEdge - mw, y, view.heroMoraleActive() ? 0xFFFFD35A : DIM, false);
        if (view.heroMoraleActive() && inside(mx, my, rightEdge - mw, y - 1, mw, 10)) {
            g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.memorial.morale_tip",
                    Balance.FALLEN_COMRADES_DMG_PERCENT, Balance.FALLEN_COMRADES_ARMOR, Balance.MOOD_FOR_THE_FALLEN), mx, my);
        }

        if (view.dedicated() && view.current() != null) {
            FallenHero cur = view.current();
            Profession prof = Professions.get(cur.profession());
            inset(g, x, top + 22, panelW - 20, 34);
            g.outline(x, top + 22, panelW - 20, 34, cur.defender() ? 0xFFE8B84A : TRIM);
            face(g, cur.profile().appearance(), cur.profession(), x + 4, top + 25, 28);
            Component head = Component.translatable("gui.hearthholm.memorial.honoring", cur.profile().fullName());
            fitText(g, head, x + 38, top + 25, panelW - 68, cur.defender() ? 0xFFFFD35A : TITLE, mx, my);
            Component sub = prof.label().copy()
                    .append(" · ").append(Component.translatable("gui.hearthholm.memorial.level_day", cur.level(), cur.day()))
                    .append(" · ").append(cur.cause());
            fitText(g, sub, x + 38, top + 38, panelW - 68, TEXT, mx, my);
            text(g, Component.translatable("gui.hearthholm.memorial.choose_recent"), x, top + 61, TITLE);
        } else {
            text(g, Component.translatable("gui.hearthholm.memorial.choose_recent"), x, top + 26, TITLE);
        }

        List<FallenHero> recent = view.recentThree();
        int rowY = listStartY();
        if (recent.isEmpty()) {
            inset(g, x, rowY, panelW - 20, 64);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.memorial.none_fallen"),
                    x + 12, rowY + 18, panelW - 44, DIM);
        } else {
            for (FallenHero h : recent) {
                boolean selectedHere = view.dedicated() && view.current() != null && view.current().id().equals(h.id());
                boolean elsewhere = h.memorialPos() != null && !h.memorialPos().equals(view.pos());
                inset(g, x, rowY, panelW - 20, 38);
                if (selectedHere) g.outline(x, rowY, panelW - 20, 38, 0xFFFFD35A);
                else if (h.defender()) g.outline(x, rowY, panelW - 20, 38, 0xFF8E6D32);

                face(g, h.profile().appearance(), h.profession(), x + 4, rowY + 3, 32);
                Profession prof = Professions.get(h.profession());
                int textX = x + 42;
                int maxTextW = panelW - 150;

                Component title = h.profile().listName().copy()
                        .append(Component.literal(" · "))
                        .append(prof.label().copy().withColor(prof.color()))
                        .append(" (" + Component.translatable("gui.hearthholm.level", h.level()).getString() + ")");
                fitText(g, title, textX, rowY + 5, maxTextW, TITLE, mx, my);

                Component details = Component.translatable("gui.hearthholm.chronicle.day", h.day())
                        .append(" · ").append(h.cause());
                fitText(g, details, textX, rowY + 16, maxTextW, TEXT, mx, my);

                if (h.defender()) {
                    text(g, Component.translatable("gui.hearthholm.memorial.defender_badge"), textX, rowY + 26, 0xFFFFD35A);
                } else if (elsewhere) {
                    text(g, Component.translatable("gui.hearthholm.memorial.elsewhere"), textX, rowY + 26, DIM);
                } else {
                    text(g, Component.translatable("gui.hearthholm.memorial.civilian_badge"), textX, rowY + 26, DIM);
                }
                rowY += 42;
            }
        }

        text(g, fit(Component.translatable("gui.hearthholm.memorial.footer_hint"), panelW - 108),
                x, top + panelH - 18, DIM);
    }
}
