package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Tavern Keg screen: lets the player choose the mandatory warehouse stock of Tavern specialties
 * (Honey Pie, Honey Bun, Mead, Ale, Cider, Herbal Tea). The Innkeeper bakes/brews them by day
 * until warehouse stock reaches each target, then delivers them to storage.
 */
public final class TavernScreen extends HhScreen {
    private static final int ROW = 26, ROWS = 6, LIST_W = 212;
    private Views.Orders view;
    private int selectedIdx;
    private int amount = 8;
    private int scroll;

    public TavernScreen(Views.Orders view) {
        super(Component.translatable("gui.hearthholm.tavern_menu"), 364, 214);
        this.view = view;
        syncAmountFromSelection();
    }

    public static void show(Views.Orders view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof TavernScreen s && s.view.board().equals(view.board())) {
            s.view = view;
            s.selectedIdx = Math.max(0, Math.min(s.selectedIdx, Math.max(0, view.lines().size() - 1)));
            s.syncAmountFromSelection();
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new TavernScreen(view));
        }
    }

    private void syncAmountFromSelection() {
        if (view.lines().isEmpty()) return;
        Views.OrderLine l = view.lines().get(selectedIdx);
        amount = l.target() > 0 ? l.target() : 8;
    }

    private void send(Item item, int target) {
        ClientPlayNetworking.send(new Payloads.TavernOrderAction(
                view.board(), BuiltInRegistries.ITEM.getKey(item).toString(), target));
    }

    private int px() { return left + LIST_W + 16; }

    @Override
    protected void init() {
        super.init();
        if (view.lines().isEmpty()) return;
        Views.OrderLine sel = view.lines().get(selectedIdx);
        Item selItem = BuiltInRegistries.ITEM.getValue(sel.item());

        int ay = top + 104;
        int[] steps = {-8, -1, 1, 8};
        int[] xs = {px(), px() + 24, px() + 86, px() + 104};
        int[] ws = {22, 16, 16, 24};
        for (int i = 0; i < steps.length; i++) {
            int d = steps[i];
            button(Component.literal((d > 0 ? "+" : "") + d), xs[i], ay, ws[i], 14,
                    b -> amount = Math.max(1, Math.min(999, amount + d)));
        }
        button(Component.translatable(sel.target() > 0 ? "gui.hearthholm.order_update" : "gui.hearthholm.order_set"),
                px(), ay + 18, 128, 16, b -> send(selItem, amount));

        if (sel.target() > 0) {
            button(Component.translatable("gui.hearthholm.tavern_clear"),
                    px(), ay + 38, 128, 14, b -> send(selItem, 0));
        }

        // Quick clear buttons on rows with active targets
        for (int i = scroll; i < view.lines().size() && i < scroll + ROWS; i++) {
            Views.OrderLine l = view.lines().get(i);
            if (l.target() <= 0) continue;
            int y = top + 34 + (i - scroll) * ROW;
            Item item = BuiltInRegistries.ITEM.getValue(l.item());
            Button x = button(Component.literal("✖"), left + LIST_W - 6, y + 6, 12, 12, b -> send(item, 0));
            x.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.order_remove")));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        text(g, Component.translatable("gui.hearthholm.tavern_menu").append(" · ").append(view.name()), left + 8, top + 7, TITLE);

        // Left: Tavern specialties & warehouse stock
        int lx = left + 8;
        text(g, Component.translatable("gui.hearthholm.tavern_stock_list"), lx, top + 22, DIM);
        List<Views.OrderLine> lines = view.lines();
        for (int i = scroll; i < lines.size() && i < scroll + ROWS; i++) {
            Views.OrderLine l = lines.get(i);
            int y = top + 34 + (i - scroll) * ROW;
            boolean isSel = i == selectedIdx;
            boolean hover = inside(mx, my, lx, y, LIST_W - 16, ROW - 2);
            if (isSel) {
                g.fill(lx - 1, y - 1, lx + LIST_W + 1, y + ROW - 1, TRIM);
            }
            g.fill(lx, y, lx + LIST_W, y + ROW - 2, isSel ? 0xFF423222 : (hover ? 0xFF3A2D20 : BG2));
            ItemStack st = new ItemStack(BuiltInRegistries.ITEM.getValue(l.item()));
            g.item(st, lx + 3, y + 4);
            String count = l.target() > 0 ? (l.stock() + " / " + l.target()) : (l.stock() + " / —");
            int cw = font.width(count);
            int nameMaxW = LIST_W - 44 - cw;
            text(g, font.plainSubstrByWidth(st.getHoverName().getString(), Math.max(24, nameMaxW)), lx + 23, y + 3, TEXT);
            int countCol = l.target() > 0 ? (l.stock() >= l.target() ? GOOD : WARN) : DIM;
            text(g, count, lx + LIST_W - 18 - cw, y + 3, countCol);
            text(g, font.plainSubstrByWidth(l.status().getString(), LIST_W - 42), lx + 23, y + 13, l.color());
            if (hover) g.setTooltipForNextFrame(font, l.status(), mx, my);
        }

        // Right: Tavern status & target editor
        int x = px(), w = panelW - LIST_W - 24;
        inset(g, x - 4, top + 18, w + 8, panelH - 26);

        if (!view.shops().isEmpty()) {
            Views.ShopInfo info = view.shops().getFirst();
            Component shop = Component.translatable(info.workshop() ? "gui.hearthholm.shop_ok" : "gui.hearthholm.shop_missing", Workshop.TAVERN.label());
            text(g, font.plainSubstrByWidth(shop.getString(), w), x, top + 24, info.workshop() ? GOOD : BAD);
            Component workers = Component.translatable("gui.hearthholm.tavern_innkeepers", info.crafters());
            text(g, font.plainSubstrByWidth(workers.getString(), w), x, top + 35, info.crafters() > 0 ? TEXT : WARN);
        }

        if (!lines.isEmpty()) {
            Views.OrderLine sel = lines.get(selectedIdx);
            Item selItem = BuiltInRegistries.ITEM.getValue(sel.item());
            ItemStack st = new ItemStack(selItem);
            g.fill(x, top + 50, x + 20, top + 70, 0xFF120D09);
            g.item(st, x + 2, top + 52);
            text(g, font.plainSubstrByWidth(st.getHoverName().getString(), w - 24), x + 24, top + 52, TITLE);
            text(g, Component.translatable("gui.hearthholm.tavern_in_stock", sel.stock()), x + 24, top + 63, DIM);

            // Recipe hint line for Honey Pie / Tavern specialties
            String hintKey = "gui.hearthholm.tavern_recipe." + sel.item().getPath();
            Component hint = Component.translatableWithFallback(hintKey, "");
            if (!hint.getString().isEmpty()) {
                g.textWithWordWrap(font, hint, x, top + 76, w, 0xFFE6C886);
            }

            String a = String.valueOf(amount);
            text(g, a, x + 63 - font.width(a) / 2, top + 107, TEXT);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.tavern_explain", amount, st.getHoverName()),
                    x, top + 160, w, DIM);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        List<Views.OrderLine> lines = view.lines();
        for (int i = scroll; i < lines.size() && i < scroll + ROWS; i++) {
            int y = top + 34 + (i - scroll) * ROW;
            if (inside(e.x(), e.y(), left + 8, y, LIST_W - 18, ROW - 2)) {
                selectedIdx = i;
                syncAmountFromSelection();
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (mx < px() - 6) {
            scroll = Math.max(0, Math.min(Math.max(0, view.lines().size() - ROWS), scroll - (int) Math.signum(sy)));
            rebuildWidgets();
            return true;
        }
        amount = Math.max(1, Math.min(999, amount + (int) Math.signum(sy)));
        return true;
    }
}
