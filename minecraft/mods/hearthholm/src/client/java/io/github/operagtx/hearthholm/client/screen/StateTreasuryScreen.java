package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.client.ClientNet;
import io.github.operagtx.hearthholm.network.Payloads.TreasuryAction;
import io.github.operagtx.hearthholm.network.Payloads.TreasuryView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

public final class StateTreasuryScreen extends HhScreen {
    private TreasuryView view;
    private int page;

    private StateTreasuryScreen(TreasuryView view) {
        super(Component.translatable("block.hearthholm.state_treasury"), 404, 224);
        this.view = view;
    }

    public static void show(TreasuryView view) {
        var mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof StateTreasuryScreen screen) {
            screen.view = view;
            screen.page = 0;
            screen.rebuildWidgets();
        } else mc.setScreenAndShow(new StateTreasuryScreen(view));
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("gui.hearthholm.treasury." + key, args);
    }

    @Override protected void init() {
        super.init();
        button(Component.literal("<"), left+340, top+6, 24, 16, b -> { page--; rebuildWidgets(); }).active = page > 0;
        button(Component.literal(">"), left+368, top+6, 24, 16, b -> { page++; rebuildWidgets(); })
                .active = (page+1)*8 < view.entries().size();
        if (!view.authorized()) return;
        EditBox amount = addRenderableWidget(new EditBox(font, left+12, top+191, 94, 18, tr("amount")));
        amount.setHint(tr("amount"));
        String[] keys = {"deposit", "withdraw", "take"};   // TRS2: "take" hands out marks into the inventory
        for (int i = 0; i < 3; i++) {
            int mode = i;
            button(tr(keys[i]), left+110+95*i, top+190, 91, 20, b -> {
                try {
                    int n = Integer.parseInt(amount.getValue());
                    if (n > 0) ClientNet.send(new TreasuryAction(mode, n));
                } catch (NumberFormatException ignored) {}
            });
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        panel(g, left, top, panelW, panelH);
        text(g, title, left+12, top+10, TITLE);
        text(g, tr("info", view.balance(), view.today(), view.season()), left+12, top+28, WARN);
        text(g, tr("market", view.turnover(), view.tax(), view.account()), left+12, top+41, TEXT);
        inset(g, left+10, top+56, 384, 108);
        for (int i = 0; i < 8 && page*8+i < view.entries().size(); i++) {
            var row = view.entries().get(page*8+i);
            text(g, tr("entry", row.day(), tr(row.reason()), row.amount()), left+16, top+62+i*12, row.amount()>0 ? GOOD : BAD);
        }
        text(g, tr(!view.accepted() ? "denied" : view.authorized() ? "account" : "readonly"), left+12, top+172,
                view.accepted() ? DIM : BAD);
        super.extractRenderState(g, mx, my, pt);
    }
}
