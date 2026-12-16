package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.network.Payloads.TradingPostAction;
import io.github.operagtx.hearthholm.network.Payloads.TradingPostData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Wave V1: Trading Post UI allowing the owner to stock 9 lots from their hotbar,
 * set prices in marks (0..999), and withdraw unsold items.
 */
public final class TradingPostScreen extends HhScreen {
    private static final int GRID_COLS = 3, CELL = 38, GAP = 4;
    private static final int GX = 12, GY = 30, GW = 132, GH = 132;
    private static final int RX = 152, RY = 30, RW = 256, RH = 132;

    private TradingPostData data;
    private int selected;

    public TradingPostScreen(TradingPostData data) {
        super(Component.translatable("gui.hearthholm.trading_post_title", data.townName()), 420, 232);
        this.data = data;
    }

    public static void show(TradingPostData data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof TradingPostScreen ts && ts.data.pos().equals(data.pos())) {
            ts.data = data;
            ts.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new TradingPostScreen(data));
        }
    }

    private void sendAction(int action, int arg) {
        io.github.operagtx.hearthholm.client.ClientNet.send(new TradingPostAction(data.pos(), selected, action, arg));
    }

    @Override
    protected void init() {
        super.init();
        int bx = left + RX + 8;
        int bw = RW - 16;

        ItemStack sel = selected < data.slots().size() ? data.slots().get(selected) : ItemStack.EMPTY;
        int[] deltas = {-10, -1, 1, 10};
        for (int i = 0; i < deltas.length; i++) {
            int d = deltas[i];
            Button b = button(Component.literal((d > 0 ? "+" : "") + d), bx + i * 58, top + RY + 54, 54, 16,
                    x -> sendAction(TradingPostAction.DELTA_PRICE, d));
            b.active = !sel.isEmpty();
        }

        Button clearBtn = button(Component.translatable("gui.hearthholm.trading_post_clear_price"),
                bx, top + RY + 78, 114, 16, b -> sendAction(TradingPostAction.SET_PRICE, 0));
        clearBtn.active = !sel.isEmpty() && selectedPrice() > 0;

        Button takeBtn = button(Component.translatable("gui.hearthholm.trading_post_withdraw"),
                bx + bw - 114, top + RY + 78, 114, 16, b -> sendAction(TradingPostAction.WITHDRAW, 0));
        takeBtn.active = !sel.isEmpty();

        // Hotbar quick-deposit strip
        int hx = left + 12;
        int hw = 42;
        for (int i = 0; i < 9 && i < data.hotbar().size(); i++) {
            int slotIdx = i;
            ItemStack hs = data.hotbar().get(i);
            Button db = button(Component.literal("↑"), hx + i * 44, top + 196, hw, 16,
                    b -> sendAction(TradingPostAction.DEPOSIT, slotIdx));
            db.active = !hs.isEmpty();
        }
    }

    private int selectedPrice() {
        return selected < data.prices().length ? data.prices()[selected] : 0;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractBackground(g, mx, my, pt);
        inset(g, left + GX, top + GY, GW, GH);
        inset(g, left + RX, top + RY, RW, RH);
        inset(g, left + 8, top + 166, panelW - 16, 56);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        fitText(g, title, left + 10, top + 9, panelW - 20, TITLE, mx, my);

        int x0 = left + GX + 5;
        int y0 = top + GY + 5;
        for (int i = 0; i < 9; i++) {
            int cx = x0 + (i % GRID_COLS) * (CELL + GAP);
            int cy = y0 + (i / GRID_COLS) * (CELL + GAP);
            inset(g, cx, cy, CELL, CELL);
            if (i == selected) g.outline(cx, cy, CELL, CELL, 0xFFFFD35A);
            ItemStack st = i < data.slots().size() ? data.slots().get(i) : ItemStack.EMPTY;
            if (!st.isEmpty()) {
                g.item(st, cx + 11, cy + 4);
                g.itemDecorations(font, st, cx + 11, cy + 4);
                int pr = i < data.prices().length ? data.prices()[i] : 0;
                text(g, pr > 0 ? pr + "м" : "-", cx + 4, cy + 26, pr > 0 ? WARN : DIM);
            }
        }

        int rx = left + RX + 8;
        int rw = RW - 16;
        ItemStack sel = selected < data.slots().size() ? data.slots().get(selected) : ItemStack.EMPTY;
        if (sel.isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.trading_post_tip"), rx, top + RY + 12, rw, DIM);
        } else {
            fitText(g, Component.literal(sel.getCount() + "x ").append(sel.getHoverName()), rx, top + RY + 10, rw, TITLE, mx, my);
            int pr = selectedPrice();
            Component pLbl = pr > 0
                    ? Component.translatable("gui.hearthholm.trading_post_price", pr)
                    : Component.translatable("gui.hearthholm.trading_post_no_price");
            text(g, pLbl, rx, top + RY + 28, pr > 0 ? GOOD : DIM);
        }

        // Render hotbar preview items above deposit buttons
        text(g, Component.translatable("gui.hearthholm.trading_post_put", selected + 1), left + 14, top + 170, TITLE);
        int hx = left + 12;
        for (int i = 0; i < 9 && i < data.hotbar().size(); i++) {
            ItemStack hs = data.hotbar().get(i);
            if (!hs.isEmpty()) {
                g.item(hs, hx + i * 44 + 13, top + 179);
                g.itemDecorations(font, hs, hx + i * 44 + 13, top + 179);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            int x0 = left + GX + 5;
            int y0 = top + GY + 5;
            for (int i = 0; i < 9; i++) {
                int cx = x0 + (i % GRID_COLS) * (CELL + GAP);
                int cy = y0 + (i / GRID_COLS) * (CELL + GAP);
                if (inside(e.x(), e.y(), cx, cy, CELL, CELL)) {
                    selected = i;
                    rebuildWidgets();
                    return true;
                }
            }
        }
        return super.mouseClicked(e, dbl);
    }
}
