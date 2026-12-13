package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.client.ClientNet;
import io.github.operagtx.hearthholm.network.Payloads.ContractAction;
import io.github.operagtx.hearthholm.network.Payloads.ContractRow;
import io.github.operagtx.hearthholm.network.Payloads.ContractView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** ORD1: the kingdom's order board - contracts list, take / deliver / cancel, and a new contract from the held item. */
public final class ContractBoardScreen extends HhScreen {
    private static final int ROWS = 6, ROW_H = 22, LIST_Y = 40;
    private ContractView view;
    private int page;
    private long selected = -1;
    private EditBox count, pay, days;
    private String countText = "64", payText = "64", daysText = "3";

    private ContractBoardScreen(ContractView view) {
        super(Component.translatable("block.hearthholm.contract_board"), 420, 244);
        this.view = view;
    }

    public static void show(ContractView view) {
        var mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof ContractBoardScreen screen) {
            screen.view = view;
            screen.rebuildWidgets();
        } else mc.setScreenAndShow(new ContractBoardScreen(view));
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("gui.hearthholm.contracts." + key, args);
    }

    private ContractRow row() {
        for (var r : view.rows()) if (r.id() == selected) return r;
        return null;
    }

    private void send(int mode, long id) {
        int c = parse(count), d = parse(days);
        long p = parse(pay);
        ClientNet.send(new ContractAction(mode, id, c, p, d));
    }

    private static int parse(EditBox box) {
        try { return Integer.parseInt(box.getValue().trim()); } catch (NumberFormatException e) { return 0; }
    }

    @Override protected void init() {
        super.init();
        int pages = Math.max(1, (view.rows().size() + ROWS - 1) / ROWS);
        page = Math.min(page, pages - 1);
        button(Component.literal("<"), left+356, top+8, 24, 16, b -> { page--; rebuildWidgets(); }).active = page > 0;
        button(Component.literal(">"), left+384, top+8, 24, 16, b -> { page++; rebuildWidgets(); }).active = page+1 < pages;
        var r = row();
        int f = r == null ? 0 : r.flags();
        String[] keys = {"take", "deliver", "deliver_store", "cancel"};
        int[] modes = {ContractAction.TAKE, ContractAction.DELIVER, ContractAction.DELIVER_STORE, ContractAction.CANCEL};
        int[] need = {2, 4, 4, 8};
        for (int i = 0; i < 4; i++) {
            int mode = modes[i];
            Button b = button(tr(keys[i]), left+12+100*i, top+182, 96, 20, x -> { if (row() != null) send(mode, selected); });
            b.active = (f & need[i]) != 0;
        }
        count = field(left+122, countText, "count", 44);
        pay = field(left+170, payText, "pay", 60);
        days = field(left+234, daysText, "days", 30);
        button(tr("create"), left+268, top+206, 140, 20, b -> send(ContractAction.CREATE, 0));
    }

    private EditBox field(int x, String value, String hint, int w) {
        EditBox box = addRenderableWidget(new EditBox(font, x, top+207, w, 18, tr(hint)));
        box.setValue(value);
        box.setHint(tr(hint));
        box.setResponder(v -> { countText = count == null ? countText : count.getValue();
            payText = pay == null ? payText : pay.getValue(); daysText = days == null ? daysText : days.getValue(); });
        return box;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        int x = (int) event.x() - left, y = (int) event.y() - top - LIST_Y;
        if (x >= 10 && x < 410 && y >= 0 && y < ROWS*ROW_H) {
            int i = page*ROWS + y/ROW_H;
            if (i < view.rows().size()) {
                long id = view.rows().get(i).id();
                selected = selected == id ? -1 : id;
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseClicked(event, twice);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        panel(g, left, top, panelW, panelH);
        text(g, title, left+12, top+10, TITLE);
        text(g, tr("account", view.balance(), view.frozen()), left+12, top+24, WARN);
        if (!view.town().isEmpty()) text(g, fitLabel(tr("town", view.town()), 180), left+170, top+10, DIM);
        inset(g, left+10, top+LIST_Y-2, 400, ROWS*ROW_H+4);
        if (view.rows().isEmpty()) text(g, tr("empty"), left+18, top+LIST_Y+8, DIM);
        for (int i = 0; i < ROWS && page*ROWS+i < view.rows().size(); i++) {
            var r = view.rows().get(page*ROWS+i);
            int y = top+LIST_Y+i*ROW_H;
            if (r.id() == selected) g.fill(left+11, y, left+409, y+ROW_H-1, 0x40FFD35A);
            else if ((r.flags() & 1) != 0) g.fill(left+11, y, left+409, y+ROW_H-1, 0x1A5CC8F0);
            g.item(r.proto(), left+14, y+2);
            if (mx >= left+12 && mx < left+32 && my >= y && my < y+ROW_H) g.setTooltipForNextFrame(font, r.proto(), mx, my);
            text(g, fitLabel(tr("goods", r.proto().getHoverName(), r.delivered(), r.wanted()), 200), left+36, y+2, TEXT);
            Component who = r.executor().isEmpty() ? tr("by", r.customer()) : tr("by_for", r.customer(), r.executor());
            text(g, fitLabel(who, 200), left+36, y+12, DIM);
            text(g, tr("pay_line", r.pay(), r.paid()), left+244, y+2, WARN);
            int color = switch (r.state()) { case 0 -> TEXT; case 1 -> HhTheme.CYAN; case 2 -> GOOD; default -> BAD; };
            Component state = r.state() <= 1 ? tr("state_left_" + r.state(), r.daysLeft()) : tr("state_" + r.state());
            text(g, fitLabel(state, 160), left+244, y+12, color);
        }
        text(g, tr("new"), left+12, top+212, TEXT);
        if (!view.msg().isEmpty())
            text(g, fitLabel(tr(view.msg()), 396), left+12, top+231, view.msg().equals("ok") ? GOOD : BAD);
        else text(g, fitLabel(tr("hint"), 396), left+12, top+231, DIM);
        super.extractRenderState(g, mx, my, pt);
    }
}
