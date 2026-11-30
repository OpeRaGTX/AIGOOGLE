package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.world.village.VillageResidents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Wave G3: 4-tab Village Elder diplomacy screen (Trade, Requests, Exchange, Alliance). */
public final class VillageElderScreen extends HhScreen {
    private static final int TAB_TRADE = 0, TAB_REQUESTS = 1, TAB_EXCHANGE = 2, TAB_ALLIANCE = 3;
    private static final int TRADE_ROWS = 5, TRADE_H = 25;
    private static final int EX_ROWS = 3, EX_H = 22;

    private Views.VillageElder view;
    private int tab = TAB_TRADE;
    private int tradeScroll;
    private int exScroll;

    public VillageElderScreen(Views.VillageElder view) {
        super(view.villageName(), 396, 236);
        this.view = view;
    }

    public static void show(Views.VillageElder view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof VillageElderScreen s && s.view.entityId() == view.entityId()) {
            s.view = view;
            s.clampScroll();
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new VillageElderScreen(view));
        }
    }

    private void clampScroll() {
        tradeScroll = Math.max(0, Math.min(tradeScroll, Math.max(0, view.offers().size() - TRADE_ROWS)));
        exScroll = Math.max(0, Math.min(exScroll, Math.max(0, view.myResidents().size() - EX_ROWS)));
    }

    private void send(int action, int arg, @Nullable UUID rid) {
        ClientPlayNetworking.send(new Payloads.VillageElderAction(view.entityId(), action, arg, rid));
    }

    @Override
    protected void init() {
        super.init();
        clampScroll();
        int x = left + 10;

        // 4 compact tabs matching Russian label widths
        String[] tabKeys = {"trade", "requests", "exchange", "alliance"};
        int tabW = 91;
        for (int i = 0; i < 4; i++) {
            int t = i;
            Button b = button(fitLabel(Component.translatable("gui.hearthholm.village.tab." + tabKeys[i]), tabW - 4),
                    x + i * (tabW + 4), top + 52, tabW, 16, btn -> {
                        tab = t;
                        rebuildWidgets();
                    });
            b.active = tab != i;
        }

        if (!view.ruins()) {
            switch (tab) {
                case TAB_TRADE -> initTrade(x);
                case TAB_REQUESTS -> initRequests(x);
                case TAB_EXCHANGE -> initExchange(x);
                case TAB_ALLIANCE -> initAlliance(x);
            }
        }

        button(fitLabel(Component.translatable("gui.hearthholm.close"), 84),
                left + panelW - 96, top + panelH - 22, 86, 16, b -> onClose());
    }

    private void initTrade(int x) {
        if (view.tradeBlocked()) return;
        int y0 = top + 76;
        for (int row = 0; row < TRADE_ROWS; row++) {
            int idx = tradeScroll + row;
            if (idx >= view.offers().size()) break;
            Views.VillageOffer o = view.offers().get(idx);
            int ry = y0 + row * TRADE_H;
            Component label = o.stockLeft() <= 0
                    ? Component.translatable("gui.hearthholm.village.sold_out")
                    : Component.translatable(o.buyFromVillage() ? "gui.hearthholm.village.buy_btn" : "gui.hearthholm.village.sell_btn", o.marks());
            Button act = button(fitLabel(label, 92), x + 272, ry + 3, 96, 18,
                    b -> send(Payloads.VillageElderAction.TRADE, o.index(), null));
            act.active = o.stockLeft() > 0 && (!o.buyFromVillage() || view.playerMarks() >= o.marks());
            Component tip = Component.translatable(o.buyFromVillage() ? "gui.hearthholm.village.trade_tip_buy" : "gui.hearthholm.village.trade_tip_sell",
                    o.marks(), o.stack().getCount() + "× " + o.stack().getHoverName().getString());
            act.setTooltip(Tooltip.create(tip));
        }
        if (view.offers().size() > TRADE_ROWS) {
            Button up = button(Component.literal("▲"), x, top + panelH - 22, 16, 16,
                    b -> { tradeScroll--; clampScroll(); rebuildWidgets(); });
            up.active = tradeScroll > 0;
            Button dn = button(Component.literal("▼"), x + 19, top + panelH - 22, 16, 16,
                    b -> { tradeScroll++; clampScroll(); rebuildWidgets(); });
            dn.active = tradeScroll + TRADE_ROWS < view.offers().size();
        }
    }

    private void initRequests(int x) {
        if (view.reqItem().isEmpty()) return;
        Button deliver = button(fitLabel(Component.translatable("gui.hearthholm.village.req_deliver"), 116),
                x + 128, top + 178, 120, 20,
                b -> send(Payloads.VillageElderAction.FULFILL_REQUEST, 0, null));
        deliver.active = view.reqHave() >= view.reqItem().getCount();
    }

    private void initExchange(int x) {
        Button hire = button(fitLabel(Component.translatable("gui.hearthholm.village.ex_hire", view.exchangeMarks()), 94),
                x + 272, top + 95, 98, 18,
                b -> send(Payloads.VillageElderAction.HIRE_SPECIALIST, 0, null));
        hire.active = view.canExchange() && view.playerMarks() >= view.exchangeMarks();

        int y0 = top + 140;
        for (int row = 0; row < EX_ROWS; row++) {
            int idx = exScroll + row;
            if (idx >= view.myResidents().size()) break;
            Views.VillageResidentOption r = view.myResidents().get(idx);
            int ry = y0 + row * EX_H;
            Button swap = button(fitLabel(Component.translatable("gui.hearthholm.village.ex_swap_btn"), 54),
                    x + 228, ry + 2, 58, 16,
                    b -> send(Payloads.VillageElderAction.SWAP_RESIDENT, 0, r.id()));
            swap.active = view.canExchange();

            Button sendBtn = button(fitLabel(Component.translatable("gui.hearthholm.village.ex_send_btn"), 76),
                    x + 290, ry + 2, 80, 16,
                    b -> send(Payloads.VillageElderAction.SEND_RESIDENT, 0, r.id()));
            sendBtn.active = view.hasSettlement();
        }
        if (view.myResidents().size() > EX_ROWS) {
            Button up = button(Component.literal("▲"), x, top + panelH - 22, 16, 16,
                    b -> { exScroll--; clampScroll(); rebuildWidgets(); });
            up.active = exScroll > 0;
            Button dn = button(Component.literal("▼"), x + 19, top + panelH - 22, 16, 16,
                    b -> { exScroll++; clampScroll(); rebuildWidgets(); });
            dn.active = exScroll + EX_ROWS < view.myResidents().size();
        }
    }

    private void initAlliance(int x) {
        if (view.ally()) return;
        Button form = button(fitLabel(Component.translatable("gui.hearthholm.village.ally_btn", view.allianceGiftMarks()), 196),
                x + 88, top + 174, 200, 20,
                b -> send(Payloads.VillageElderAction.FORM_ALLIANCE, 0, null));
        form.active = view.hasSettlement()
                && view.relation() >= Balance.VILLAGE_ALLIANCE_MIN_RELATION
                && view.playerMarks() >= view.allianceGiftMarks();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (tab == TAB_TRADE && view.offers().size() > TRADE_ROWS) {
            int prev = tradeScroll;
            tradeScroll += (scrollY > 0 ? -1 : 1);
            clampScroll();
            if (tradeScroll != prev) rebuildWidgets();
            return true;
        }
        if (tab == TAB_EXCHANGE && view.myResidents().size() > EX_ROWS) {
            int prev = exScroll;
            exScroll += (scrollY > 0 ? -1 : 1);
            clampScroll();
            if (exScroll != prev) rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 10;
        int y = top + 8;

        inset(g, x, y, 40, 40);
        face(g, view.elderLook(), VillageResidents.ELDER_PROF, x + 2, y + 2, 36);

        Component header = view.villageName().copy().append(Component.literal(" · ")).append(view.kindLabel());
        fitText(g, header, x + 46, y + 2, panelW - 150, TITLE, mx, my);

        Component marksLbl = Component.translatable("gui.hearthholm.village.marks", view.playerMarks());
        fitText(g, marksLbl, left + panelW - 96, y + 2, 86, WARN, mx, my);

        Component relStatus = view.ally()
                ? Component.translatable("gui.hearthholm.village.rel_ally")
                : view.relation() >= 30 ? Component.translatable("gui.hearthholm.village.rel_friendly")
                : view.relation() >= 0 ? Component.translatable("gui.hearthholm.village.rel_neutral")
                : view.relation() >= -40 ? Component.translatable("gui.hearthholm.village.rel_cold")
                : Component.translatable("gui.hearthholm.village.rel_hostile");
        int relColor = view.ally() ? 0xFFFFD35A : view.relation() >= 30 ? GOOD : view.relation() >= 0 ? TEXT : BAD;
        Component relLine = Component.translatable("gui.hearthholm.village.relation", view.relation(), relStatus);
        fitText(g, relLine, x + 46, y + 16, panelW - 150, relColor, mx, my);
        bar(g, x + 46, y + 29, 190, 6, (view.relation() + 100) / 200f, relColor);

        // Main content frame
        inset(g, x, top + 72, panelW - 20, 138);
        if (view.ruins()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.village.ruins"), x + 10, top + 92, panelW - 40, BAD);
            return;
        }

        switch (tab) {
            case TAB_TRADE -> drawTrade(g, x, mx, my);
            case TAB_REQUESTS -> drawRequests(g, x, mx, my);
            case TAB_EXCHANGE -> drawExchange(g, x, mx, my);
            case TAB_ALLIANCE -> drawAlliance(g, x, mx, my);
        }
    }

    private void drawTrade(GuiGraphicsExtractor g, int x, int mx, int my) {
        if (view.tradeBlocked()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.village.trade_blocked", view.relation()),
                    x + 10, top + 92, panelW - 40, BAD);
            return;
        }
        int y0 = top + 76;
        for (int row = 0; row < TRADE_ROWS; row++) {
            int idx = tradeScroll + row;
            if (idx >= view.offers().size()) break;
            Views.VillageOffer o = view.offers().get(idx);
            int ry = y0 + row * TRADE_H;
            inset(g, x + 6, ry + 3, 18, 18);
            g.item(o.stack(), x + 7, ry + 4);
            g.itemDecorations(font, o.stack(), x + 7, ry + 4);
            if (inside(mx, my, x + 6, ry + 3, 18, 18)) {
                g.setTooltipForNextFrame(font, o.stack(), mx, my);
            }
            fitText(g, o.stack().getHoverName(), x + 28, ry + 8, 178, o.stockLeft() > 0 ? TEXT : DIM, mx, my);
            Component stockLbl = Component.translatable("gui.hearthholm.village.stock", o.stockLeft());
            fitText(g, stockLbl, x + 210, ry + 8, 58, o.stockLeft() > 0 ? DIM : BAD, mx, my);
        }
    }

    private void drawRequests(GuiGraphicsExtractor g, int x, int mx, int my) {
        text(g, Component.translatable("gui.hearthholm.village.req_title"), x + 10, top + 80, TITLE);
        if (view.reqItem().isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.village.req_none"), x + 10, top + 98, panelW - 40, DIM);
            return;
        }
        Component desc = Component.translatable("gui.hearthholm.village.req_desc",
                view.reqItem().getCount(), view.reqItem().getHoverName(), view.reqDaysLeft());
        g.textWithWordWrap(font, desc, x + 10, top + 96, panelW - 40, TEXT);

        inset(g, x + 10, top + 126, 20, 20);
        g.item(view.reqItem(), x + 12, top + 128);
        g.itemDecorations(font, view.reqItem(), x + 12, top + 128);
        if (inside(mx, my, x + 10, top + 126, 20, 20)) {
            g.setTooltipForNextFrame(font, view.reqItem(), mx, my);
        }

        int need = Math.max(1, view.reqItem().getCount());
        int have = Math.min(need, view.reqHave());
        int col = view.reqHave() >= need ? GOOD : WARN;
        text(g, view.reqHave() + " / " + need, x + 38, top + 132, col);
        bar(g, x + 110, top + 133, 180, 7, have / (float) need, col);

        Component reward = view.reqScroll()
                ? Component.translatable("gui.hearthholm.village.req_reward_scroll", 12, view.reqMarks())
                : Component.translatable("gui.hearthholm.village.req_reward", 12, view.reqMarks());
        fitText(g, reward, x + 10, top + 156, panelW - 40, 0xFFFFD35A, mx, my);
    }

    private void drawExchange(GuiGraphicsExtractor g, int x, int mx, int my) {
        if (!view.hasSettlement()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.village.no_settlement"), x + 10, top + 90, panelW - 40, WARN);
            return;
        }
        if (view.relation() < Balance.VILLAGE_EXCHANGE_MIN_RELATION) {
            fitText(g, Component.translatable("gui.hearthholm.village.ex_need_rel", Balance.VILLAGE_EXCHANGE_MIN_RELATION, view.relation()),
                    x + 10, top + 78, panelW - 40, BAD, mx, my);
        } else if (view.exchangeSeasonUsed()) {
            fitText(g, Component.translatable("gui.hearthholm.village.ex_season_used"), x + 10, top + 78, panelW - 40, WARN, mx, my);
        } else {
            fitText(g, view.settlementName(), x + 10, top + 78, panelW - 40, GOOD, mx, my);
        }

        inset(g, x + 6, top + 92, panelW - 32, 24);
        Component profName = Professions.get(view.specialistProf()).label();
        fitText(g, Component.translatable("gui.hearthholm.village.ex_offer", profName),
                x + 12, top + 100, 250, TITLE, mx, my);

        fitText(g, Component.translatable("gui.hearthholm.village.ex_swap_list", Balance.VILLAGE_SEND_RESIDENT_RELATION),
                x + 10, top + 124, panelW - 40, TEXT, mx, my);
        if (view.myResidents().isEmpty()) {
            text(g, Component.translatable("gui.hearthholm.village.ex_no_res"), x + 10, top + 144, DIM);
            return;
        }
        int y0 = top + 140;
        for (int row = 0; row < EX_ROWS; row++) {
            int idx = exScroll + row;
            if (idx >= view.myResidents().size()) break;
            Views.VillageResidentOption r = view.myResidents().get(idx);
            int ry = y0 + row * EX_H;
            fitText(g, r.name(), x + 10, ry + 6, 110, TEXT, mx, my);
            Component pr = Professions.get(r.profession()).label().copy()
                    .append(Component.literal(" · " + r.level()));
            fitText(g, pr, x + 124, ry + 6, 98, DIM, mx, my);
        }
    }

    private void drawAlliance(GuiGraphicsExtractor g, int x, int mx, int my) {
        if (view.ally()) {
            text(g, Component.translatable("gui.hearthholm.village.ally_active"), x + 10, top + 84, 0xFFFFD35A);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.village.ally_active_desc"),
                    x + 10, top + 104, panelW - 40, GOOD);
            return;
        }
        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.village.ally_desc"),
                x + 10, top + 84, panelW - 40, TEXT);
        if (!view.hasSettlement()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.village.no_settlement"),
                    x + 10, top + 140, panelW - 40, WARN);
            return;
        }
        boolean relOk = view.relation() >= Balance.VILLAGE_ALLIANCE_MIN_RELATION;
        Component req = Component.translatable("gui.hearthholm.village.ally_req",
                Balance.VILLAGE_ALLIANCE_MIN_RELATION, view.allianceGiftMarks());
        fitText(g, req, x + 10, top + 144, panelW - 40, relOk ? GOOD : WARN, mx, my);
    }
}
