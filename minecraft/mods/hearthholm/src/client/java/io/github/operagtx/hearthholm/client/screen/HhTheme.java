package io.github.operagtx.hearthholm.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Wave VIS3: the dark modern look of every Hearthholm screen and HUD panel. Deep slate panels with a soft drop shadow, a thin
 * steel border, a faint top highlight and a warm gold accent; bars with a light top edge; buttons in the same slate with a gold
 * edge on hover. One place for the palette, so all 26 screens and the HUD change together.
 */
public final class HhTheme {
    // palette
    public static final int BG_TOP = 0xF21A2029, BG_BOTTOM = 0xF20E1217, INSET = 0xFF161B23, INSET_EDGE = 0xFF2B3442;
    public static final int BORDER = 0xFF323C4B, BORDER_DARK = 0xFF07090C, HIGHLIGHT = 0x1CFFFFFF, SHADOW = 0x55000000;
    public static final int ACCENT = 0xFFFFD35A, ACCENT_SOFT = 0x66FFD35A, CYAN = 0xFF5CC8F0;
    public static final int TITLE = 0xFFF4F7FB, TEXT = 0xFFD5DCE6, DIM = 0xFF8C97A8;
    public static final int GOOD = 0xFF6FDB8F, BAD = 0xFFFF6B6B, WARN = 0xFFFFC857;
    // buttons
    private static final int BTN = 0xFF242C38, BTN_TOP = 0xFF2E3846, BTN_HOVER = 0xFF33404F, BTN_HOVER_TOP = 0xFF3E4D60, BTN_OFF = 0xFF1A1F27;

    private HhTheme() {}

    /** A floating panel: drop shadow, dark border, steel edge, slate gradient, a faint highlight along the top and a gold hairline. */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x - 1, y + h + 2, x + w + 3, y + h + 4, SHADOW);   // shadow below and to the right
        g.fill(x + w + 2, y + 1, x + w + 4, y + h + 2, SHADOW);
        g.fill(x - 2, y - 1, x + w + 2, y + h + 1, BORDER_DARK);   // corners cut by one pixel: a softer, rounded look
        g.fill(x - 1, y - 2, x + w + 1, y + h + 2, BORDER_DARK);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, BORDER);
        g.fillGradient(x, y, x + w, y + h, BG_TOP, BG_BOTTOM);
        g.fill(x, y, x + w, y + 1, HIGHLIGHT);
        g.fill(x + 6, y - 1, x + w - 6, y, ACCENT_SOFT);
    }

    /** A recessed area inside a panel (lists, maps, text boxes). */
    public static void inset(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, INSET);
        g.fill(x, y, x + w, y + 1, 0x40000000);   // inner shadow along the top
        g.outline(x, y, w, h, INSET_EDGE);
    }

    /** A progress bar with a dark track and a lit top edge. */
    public static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float frac, int color) {
        g.fill(x, y, x + w, y + h, 0xFF0A0D11);
        g.outline(x, y, w, h, 0xFF222A35);
        int fw = Math.round(Math.max(0, Math.min(1, frac)) * (w - 2));
        if (fw > 0) {
            g.fill(x + 1, y + 1, x + 1 + fw, y + h - 1, color);
            g.fill(x + 1, y + 1, x + 1 + fw, y + 2, 0x55FFFFFF);
            if (h > 4) g.fill(x + 1, y + h - 2, x + 1 + fw, y + h - 1, 0x33000000);
        }
    }

    /** A button face: slate, lighter when hovered with a gold edge, flat and dim when inactive. */
    public static void button(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hovered, boolean active) {
        g.fill(x, y + 1, x + w, y + h - 1, BORDER_DARK);
        g.fill(x + 1, y, x + w - 1, y + h, BORDER_DARK);
        if (!active) {
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, BTN_OFF);
            return;
        }
        g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, hovered ? BTN_HOVER_TOP : BTN_TOP, hovered ? BTN_HOVER : BTN);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, hovered ? 0x40FFFFFF : 0x22FFFFFF);
        if (hovered) {
            g.outline(x, y, w, h, ACCENT);
        }
    }

    /** A section header: text with a gold underline fading out to the right. */
    public static void header(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, net.minecraft.network.chat.Component text, int x, int y, int w) {
        g.text(font, text, x, y, TITLE, false);
        g.fillGradient(x, y + 10, x + w, y + 11, ACCENT, 0x00FFD35A);
    }
}
