package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Reworked Caravan Trade Screen:
 * <ul>
 *   <li>Left column: shuffled limited-stock offers (saplings, resources, blocks, mod foods, gear, enchanted books,
 *       rare recruit, occasional 100-mark collector's spawn egg) with live remaining stock counters and rich tooltips.</li>
 *   <li>Right column: expanded fair-economy sell list (warehouse surplus + player pockets), supporting both
 *       cheap bulk commodities (1 mark per large batch) and high-value gems/treasures (sold 1-by-1).</li>
 *   <li>Both columns scroll independently via mouse wheel or ▲/▼ buttons.</li>
 * </ul>
 */
public final class TradeScreen extends HhScreen {
    private static final int ROWS = 7, ROW_H = 23;
    private Views.Trade view;
    private int buyScroll;
    private int sellScroll;

    public TradeScreen(Views.Trade view) {
        super(Component.translatable("gui.hearthholm.trade"), 368, 236);
        this.view = view;
    }

    public static void show(Views.Trade view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof TradeScreen s) {
            s.view = view;
            s.clampScrolls();
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new TradeScreen(view));
        }
    }

    private void clampScrolls() {
        buyScroll = Math.max(0, Math.min(buyScroll, Math.max(0, view.offers().size() - ROWS)));
        sellScroll = Math.max(0, Math.min(sellScroll, Math.max(0, view.sells().size() - ROWS)));
    }

    public void scrollBuyToEnd() {
        buyScroll = Math.max(0, view.offers().size() - ROWS);
        sellScroll = Math.max(0, view.sells().size() - ROWS);
        rebuildWidgets();
    }

    private void send(int action, int index) {
        ClientPlayNetworking.send(new Payloads.TradeAction(view.pos(), action, index));
    }

    @Override
    protected void init() {
        super.init();
        clampScrolls();
        int y0 = top + 40;

        // Left column (Buy offers)
        for (int row = 0; row < ROWS; row++) {
            int idx = buyScroll + row;
            if (idx >= view.offers().size()) break;
            Views.TradeOffer o = view.offers().get(idx);
            Component btnLabel = o.soldOut()
                    ? Component.translatable("gui.hearthholm.sold_out_short")
                    : Component.translatable("gui.hearthholm.buy_for", o.price());
            Button b = button(btnLabel, left + 135, y0 + row * ROW_H, 42, 18, x -> send(Payloads.TradeAction.BUY, idx));
            b.active = !o.soldOut() && view.marks() >= o.price();
        }

        // Left scroll arrows if more than ROWS offers
        if (view.offers().size() > ROWS) {
            Button up = button(Component.literal("▲"), left + 151, top + 22, 12, 13, b -> { buyScroll--; clampScrolls(); rebuildWidgets(); });
            up.active = buyScroll > 0;
            Button dn = button(Component.literal("▼"), left + 165, top + 22, 12, 13, b -> { buyScroll++; clampScrolls(); rebuildWidgets(); });
            dn.active = buyScroll + ROWS < view.offers().size();
        }

        // Right column (Sell lines)
        for (int row = 0; row < ROWS; row++) {
            int idx = sellScroll + row;
            if (idx >= view.sells().size()) break;
            Views.SellLine l = view.sells().get(idx);
            int maxBatches = l.marksPerBatch() >= 5 ? 1 : Math.max(1, Math.min(l.spare(), 256) / l.batchSize());
            int batches = Math.min(l.spare() / l.batchSize(), maxBatches);
            int earn = batches * l.marksPerBatch();
            button(Component.translatable("gui.hearthholm.sell_for", earn), left + 314, y0 + row * ROW_H, 46, 18,
                    x -> send(Payloads.TradeAction.SELL, idx));
        }

        // Right scroll arrows if more than ROWS sell lines
        if (view.sells().size() > ROWS) {
            Button up = button(Component.literal("▲"), left + 334, top + 22, 12, 13, b -> { sellScroll--; clampScrolls(); rebuildWidgets(); });
            up.active = sellScroll > 0;
            Button dn = button(Component.literal("▼"), left + 348, top + 22, 12, 13, b -> { sellScroll++; clampScrolls(); rebuildWidgets(); });
            dn.active = sellScroll + ROWS < view.sells().size();
        }

        button(Component.translatable("gui.hearthholm.close"), left + panelW - 70, top + panelH - 22, 62, 16, b -> onClose());
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int dir = scrollY > 0 ? -1 : 1;
        if (mx < left + 184) {
            int prev = buyScroll;
            buyScroll += dir;
            clampScrolls();
            if (buyScroll != prev) rebuildWidgets();
            return true;
        } else {
            int prev = sellScroll;
            sellScroll += dir;
            clampScrolls();
            if (sellScroll != prev) rebuildWidgets();
            return true;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void line(GuiGraphicsExtractor g, Component c, int x, int y, int w, int color) {
        String str = c.getString();
        if (font.width(str) > w) str = font.plainSubstrByWidth(str, Math.max(0, w - font.width("…"))) + "…";
        g.text(font, str, x, y, color, false);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8;
        int rx = left + 190;
        text(g, view.trader(), x, top + 8, TITLE);
        Component marks = Component.translatable("gui.hearthholm.trade_marks", view.marks());
        text(g, marks, left + panelW - 8 - font.width(marks), top + 8, WARN);
        text(g, Component.translatable("gui.hearthholm.trade_buy"), x, top + 25, DIM);
        text(g, Component.translatable("gui.hearthholm.trade_sell"), rx, top + 25, DIM);
        g.fill(left + 183, top + 22, left + 184, top + panelH - 28, TRIM_DARK);

        int y0 = top + 40;
        if (view.offers().isEmpty()) {
            text(g, Component.translatable("gui.hearthholm.trade_nothing"), x, y0 + 4, DIM);
        }
        for (int row = 0; row < ROWS; row++) {
            int idx = buyScroll + row;
            if (idx >= view.offers().size()) break;
            Views.TradeOffer o = view.offers().get(idx);
            int y = y0 + row * ROW_H;
            inset(g, x - 1, y, 18, 18);
            g.item(o.stack(), x, y + 1);
            if (o.stack().getCount() > 1) g.itemDecorations(font, o.stack(), x, y + 1);

            line(g, o.label(), x + 21, y + 1, 102, o.soldOut() ? DIM : TEXT);
            String stockStr = o.soldOut()
                    ? Component.translatable("gui.hearthholm.trade_stock_empty").getString()
                    : Component.translatable("gui.hearthholm.trade_stock", o.remaining(), o.maxStock()).getString();
            line(g, Component.literal(stockStr), x + 21, y + 11, 102, o.soldOut() ? BAD : GOOD);

            if (inside(mx, my, x, y, 126, 19)) {
                if (o.stack().is(Items.ENCHANTED_BOOK)) {
                    g.setTooltipForNextFrame(font, o.stack(), mx, my);
                } else {
                    Component tip = o.label().copy().append(" (").append(stockStr).append(")");
                    g.setTooltipForNextFrame(font, tip, mx, my);
                }
            }
        }

        if (view.sells().isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.trade_no_surplus"), rx, y0 + 4, 165, DIM);
        }
        for (int row = 0; row < ROWS; row++) {
            int idx = sellScroll + row;
            if (idx >= view.sells().size()) break;
            Views.SellLine l = view.sells().get(idx);
            int y = y0 + row * ROW_H;
            ItemStack st = l.stack();
            inset(g, rx - 1, y, 18, 18);
            g.item(st, rx, y + 1);
            line(g, st.getHoverName(), rx + 21, y + 1, 100, TEXT);
            Component rateTxt = Component.translatable("gui.hearthholm.trade_sell_rate_short", l.batchSize(), l.marksPerBatch(), l.spare());
            line(g, rateTxt, rx + 21, y + 11, 100, DIM);
            if (inside(mx, my, rx, y, 122, 19)) {
                g.setTooltipForNextFrame(font,
                        Component.translatable("gui.hearthholm.trade_rate_full", st.getHoverName(), l.spare(), l.batchSize(), l.marksPerBatch()),
                        mx, my);
            }
        }

        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.trade_hint"), x, top + panelH - 25, panelW - 86, DIM);
    }
}
