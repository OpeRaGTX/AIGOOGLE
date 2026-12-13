package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.client.render.SettlerTextures;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Shared look of Hearthholm screens: the dark modern panels of {@link HhTheme} (wave VIS3; before: dark timber with brass trim). */
public abstract class HhScreen extends Screen {
    public static final int BG = HhTheme.BG_BOTTOM, BG2 = HhTheme.INSET, TRIM = HhTheme.BORDER, TRIM_DARK = HhTheme.INSET_EDGE;
    public static final int TITLE = HhTheme.TITLE, TEXT = HhTheme.TEXT, DIM = HhTheme.DIM, GOOD = HhTheme.GOOD, BAD = HhTheme.BAD, WARN = HhTheme.WARN;

    protected int left, top;
    protected final int panelW, panelH;

    protected HhScreen(Component title, int w, int h) {
        super(title);
        this.panelW = w;
        this.panelH = h;
    }

    @Override
    protected void init() {
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
    }

    private static long lastOpenSound;

    /** Wave VIS5: a paper swish with a small chime when a Hearthholm panel opens (not on every tab re-init). */
    @Override
    public void added() {
        super.added();
        long now = net.minecraft.util.Util.getMillis();
        if (now - lastOpenSound < 400) return;
        lastOpenSound = now;
        net.minecraft.client.Minecraft.getInstance().getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(io.github.operagtx.hearthholm.registry.ModSounds.UI_OPEN, 1.0F));
    }

    /** Tests: the panel rectangle in GUI pixels (left, top, width, height). */
    public int[] bounds() { return new int[]{left, top, panelW, panelH}; }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractBackground(g, mx, my, pt);
        panel(g, left, top, panelW, panelH);
    }

    protected static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        HhTheme.panel(g, x, y, w, h);
    }

    protected static void inset(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        HhTheme.inset(g, x, y, w, h);
    }

    protected static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float frac, int color) {
        HhTheme.bar(g, x, y, w, h, frac, color);
    }

    protected void text(GuiGraphicsExtractor g, Component c, int x, int y, int color) {
        g.text(font, c, x, y, color, false);
    }

    protected void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.text(font, s, x, y, color, false);
    }

    /** Text cut to {@code maxW} pixels with an ellipsis. */
    protected String fit(String s, int maxW) {
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxW - font.width("…"))) + "…";
    }

    /** The component itself when it fits (keeps its translation key), else a cut copy with an ellipsis. */
    protected Component fitLabel(Component c, int maxW) {
        return font.width(c.getString()) <= maxW ? c : Component.literal(fit(c.getString(), maxW));
    }

    protected String fit(Component c, int maxW) {
        return fit(c.getString(), maxW);
    }

    /** Draws truncated text; shows the full text as a tooltip when the mouse is over it and it was cut. */
    protected void fitText(GuiGraphicsExtractor g, Component c, int x, int y, int maxW, int color, int mx, int my) {
        String shown = fit(c, maxW);
        g.text(font, shown, x, y, color, false);
        if (!shown.equals(c.getString()) && inside(mx, my, x, y - 1, maxW, 10)) g.setTooltipForNextFrame(font, c, mx, my);
    }

    /** Settler face from the composed skin (front of head + hat layer). */
    protected static void face(GuiGraphicsExtractor g, int look, Identifier profession, int x, int y, int size) {
        Identifier tex = SettlerTextures.get(look, profession);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 8, 8, size, size, 8, 8, 64, 64);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 40, 8, size, size, 8, 8, 64, 64);
    }

    protected static String stars(int aptitude) {
        int n = Math.max(1, Math.min(5, (aptitude + 1) / 2));
        return "★".repeat(n) + "☆".repeat(5 - n);
    }

    protected static List<Profession> bestFor(SettlerProfile p, int count) {
        List<Profession> list = new ArrayList<>();
        for (Profession pr : Professions.REGISTRY.values()) if (pr != Professions.UNEMPLOYED) list.add(pr);
        list.sort(Comparator.comparingInt((Profession pr) -> -pr.aptitude(p)));
        return list.subList(0, Math.min(count, list.size()));
    }

    protected static int moodColor(int mood) {
        return mood >= 20 ? GOOD : mood >= -20 ? WARN : BAD;
    }

    protected static String moodFace(int mood) {
        return mood >= 20 ? "☺" : mood >= -20 ? "•" : "☹";
    }

    protected Button button(Component label, int x, int y, int w, int h, Button.OnPress press) {
        return addRenderableWidget(Button.builder(label, press).bounds(x, y, w, h).build());
    }

    /** Buttons whose label was cut with an ellipsis (the client test checks that none is). */
    public List<String> truncatedLabels() {
        List<String> out = new ArrayList<>();
        for (var c : children()) {
            if (c instanceof Button b) {
                String msg = b.getMessage().getString();
                boolean allowedEllipsis = b.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                        && ("gui.hearthholm.roads_open".equals(tc.getKey()) || "gui.hearthholm.embassy_open".equals(tc.getKey()))
                        && font.width(msg) <= b.getWidth() - 4;
                if (!allowedEllipsis && msg.endsWith("…")) {
                    out.add(msg);
                }
            }
        }
        return out;
    }

    protected boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
