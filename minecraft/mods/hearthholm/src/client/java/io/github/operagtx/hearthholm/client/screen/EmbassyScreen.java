package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Payloads.EmbassyAction;
import io.github.operagtx.hearthholm.network.Payloads.EmbassyData;
import io.github.operagtx.hearthholm.town.diplomacy.Diplomacy;
import io.github.operagtx.hearthholm.town.diplomacy.GuestRights;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Wave V1: Peaceful multiplayer Embassy screen with 4 tabs:
 * Towns (relations, settings, road, parcel, shop, student, Union Stone), Proposals (inbox/outgoing),
 * Contest (weekly competition & history), and Guest Rights (2x5 permissions matrix).
 */
public final class EmbassyScreen extends HhScreen {
    private static final int LX = 8, LY = 42, LW = 148, LH = 182, ROW_H = 29;
    private static final int RX = 160, RY = 42, RW = 252, RH = 182;
    private static final int INBOX_ROWS = 4, LOT_ROWS = 4;

    private EmbassyData data;
    private final @Nullable Screen parent;
    private int tab;          // 0=Towns, 1=Inbox, 2=Contest, 3=Rights
    private int subTab;       // inside Tab 0: 0=Relations, 1=Settings, 2=Deals & Shop
    private boolean shopView; // inside subTab 2: browse neighbour's lots
    private int selected;
    private int listScroll;
    private int inboxScroll;
    private int lotScroll;
    private int parcelMarks;
    private int studentIdx;
    private boolean confirmLower;

    public EmbassyScreen(EmbassyData data, @Nullable Screen parent) {
        super(Component.translatable("gui.hearthholm.embassy_title", data.townName()), 420, 232);
        this.data = data;
        this.parent = parent;
    }

    public static void show(EmbassyData data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof EmbassyScreen es && es.data.desk().equals(data.desk())) {
            es.update(data);
        } else {
            Screen back = mc.gui.screen() instanceof TownHallScreen th ? th : null;
            mc.setScreenAndShow(new EmbassyScreen(data, back));
        }
    }

    private void update(EmbassyData next) {
        this.data = next;
        this.confirmLower = false;
        if (next.neighbours().isEmpty()) {
            selected = 0;
        } else if (selected >= next.neighbours().size()) {
            selected = next.neighbours().size() - 1;
        }
        rebuildWidgets();
    }

    public EmbassyData data() { return data; }
    public int currentTab() { return tab; }
    public void setTab(int t) { this.tab = t; this.confirmLower = false; rebuildWidgets(); }

    private void sendAction(int kind, UUID target, int arg, int arg2) {
        io.github.operagtx.hearthholm.client.ClientNet.send(new EmbassyAction(data.desk(), kind, target, arg, arg2));
    }

    private static int incomingCount(EmbassyData d) {
        int n = 0;
        for (var p : d.inbox()) if (p.incoming()) n++;
        return n;
    }

    @Override
    protected void init() {
        super.init();
        if (parent != null) {
            button(Component.translatable("gui.hearthholm.roads_back"),
                    left + panelW - 76, top + 6, 68, 14,
                    b -> minecraft.setScreenAndShow(parent));
        }

        int inN = incomingCount(data);
        Component inboxLbl = inN > 0
                ? Component.translatable("gui.hearthholm.embassy_tab_inbox_n", inN)
                : Component.translatable("gui.hearthholm.embassy_tab_inbox");
        int[] widths = {76, 120, 82, 114};
        Component[] labels = {
                Component.translatable("gui.hearthholm.embassy_tab_towns"),
                inboxLbl,
                Component.translatable("gui.hearthholm.embassy_tab_contest"),
                Component.translatable("gui.hearthholm.embassy_tab_rights")
        };
        int tx = left + 8;
        for (int i = 0; i < 4; i++) {
            int idx = i;
            Button b = button(labels[i], tx, top + 24, widths[i], 14, x -> {
                tab = idx;
                confirmLower = false;
                shopView = false;
                rebuildWidgets();
            });
            b.active = tab != i;
            tx += widths[i] + 4;
        }

        switch (tab) {
            case 0 -> initTownsTab();
            case 1 -> initInboxTab();
            case 2 -> {}
            case 3 -> initRightsTab();
        }
    }

    private void initTownsTab() {
        if (data.neighbours().isEmpty()) return;
        selected = Math.max(0, Math.min(selected, data.neighbours().size() - 1));
        var n = data.neighbours().get(selected);
        int bx = left + RX + 6;
        int bw = RW - 12;

        // 3 compact sub-tabs inside neighbour card
        Component[] subLabels = {
                Component.translatable("gui.hearthholm.embassy_sub_rel"),
                Component.translatable("gui.hearthholm.embassy_sub_cfg"),
                Component.translatable("gui.hearthholm.embassy_sub_deal")
        };
        int[] subW = {72, 74, 90};
        int sx = bx;
        for (int i = 0; i < 3; i++) {
            int si = i;
            Button sb = button(subLabels[i], sx, top + 74, subW[i], 14, x -> {
                subTab = si;
                shopView = false;
                confirmLower = false;
                rebuildWidgets();
            });
            sb.active = subTab != i;
            sx += subW[i] + 2;
        }

        if (subTab == 0) {
            if (n.relation() < Diplomacy.UNION) {
                int nextRel = n.relation() + 1;
                Button prop = button(Component.translatable("gui.hearthholm.embassy_propose",
                                Component.translatable("gui.hearthholm.relation." + nextRel)),
                        bx, top + 162, bw, 16,
                        b -> sendAction(EmbassyAction.PROPOSE_RELATION, n.id(), nextRel, 0));
                boolean canPropose = !n.pendingRelation() && n.cooldownDays() == 0
                        && (nextRel != Diplomacy.FRIENDS || n.points() >= Balance.V1_FRIENDS_POINTS)
                        && (nextRel != Diplomacy.UNION || (n.points() >= Balance.V1_ALLY_POINTS && n.unionEligibleTier()));
                prop.active = canPropose;
            }
            if (n.relation() > Diplomacy.STRANGERS) {
                int prevRel = n.relation() - 1;
                Component lbl = confirmLower
                        ? Component.translatable("gui.hearthholm.embassy_confirm_lower")
                        : Component.translatable("gui.hearthholm.embassy_lower",
                                Component.translatable("gui.hearthholm.relation." + prevRel));
                Button down = button(lbl, bx, top + 182, bw, 16, b -> {
                    if (!confirmLower) {
                        confirmLower = true;
                        rebuildWidgets();
                    } else {
                        confirmLower = false;
                        sendAction(EmbassyAction.STEP_DOWN, n.id(), prevRel, 0);
                    }
                });
                down.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.embassy_lower_confirm",
                        Component.translatable("gui.hearthholm.relation." + prevRel))));
            }
        } else if (subTab == 1) {
            if (n.relation() < Diplomacy.ACQUAINTED) return;
            String[] flagKeys = {
                    "gui.hearthholm.embassy_flag_export_food",
                    "gui.hearthholm.embassy_flag_export_goods",
                    "gui.hearthholm.embassy_flag_migrants",
                    "gui.hearthholm.embassy_flag_auto_aid",
                    "gui.hearthholm.embassy_flag_feasts",
                    "gui.hearthholm.embassy_flag_students"
            };
            int fy = top + 92;
            for (int i = 0; i < Diplomacy.FLAG_BITS.length; i++) {
                int bit = Diplomacy.FLAG_BITS[i];
                boolean on = (n.flags() & bit) != 0;
                Component lbl = Component.literal(on ? "✔ " : "• ")
                        .append(Component.translatable(flagKeys[i]))
                        .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY);
                Button fb = button(lbl, bx, fy + i * 16, bw, 15,
                        b -> sendAction(EmbassyAction.TOGGLE_FLAG, n.id(), bit, 0));
                if ((bit == Diplomacy.EXPORT_FOOD || bit == Diplomacy.EXPORT_GOODS || bit == Diplomacy.ACCEPT_STUDENTS)
                        && n.relation() < Diplomacy.FRIENDS) {
                    fb.active = false;
                }
                if ((bit == Diplomacy.ACCEPT_MIGRANTS || bit == Diplomacy.AUTO_AID) && n.relation() < Diplomacy.UNION) {
                    fb.active = false;
                }
            }
            Button discBtn = button(Component.translatable("gui.hearthholm.embassy_discount", n.discount()),
                    bx, top + 190, bw, 15,
                    b -> sendAction(EmbassyAction.CYCLE_DISCOUNT, n.id(), 0, 0));
            discBtn.active = n.relation() >= Diplomacy.FRIENDS;
            discBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.embassy_discount.tip")));
        } else {
            if (n.relation() < Diplomacy.ACQUAINTED) return;
            if (shopView) {
                button(Component.translatable("gui.hearthholm.roads_back"), bx, top + 92, 68, 14, b -> {
                    shopView = false;
                    rebuildWidgets();
                });
                int ly = top + 110;
                int maxScroll = Math.max(0, n.lots().size() - LOT_ROWS);
                lotScroll = Math.max(0, Math.min(lotScroll, maxScroll));
                for (int i = lotScroll; i < n.lots().size() && i < lotScroll + LOT_ROWS; i++, ly += 26) {
                    var lot = n.lots().get(i);
                    Button buy = button(Component.translatable("gui.hearthholm.lot_buy"),
                            bx + bw - 56, ly + 2, 54, 15,
                            b -> sendAction(EmbassyAction.BUY_LOT, n.id(), lot.slot(), lot.price()));
                    buy.active = data.warehouseMarks() >= lot.price();
                    buy.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.lot_buy.tip")));
                }
                return;
            }

            // Road + Shop row
            if (n.roadLinked()) {
                button(Component.translatable("gui.hearthholm.road_close"), bx, top + 101, 118, 15,
                        b -> sendAction(EmbassyAction.CLOSE_ROAD, n.id(), 0, 0));
            } else {
                Button rb = button(Component.translatable("gui.hearthholm.embassy_road_propose"),
                        bx, top + 101, 118, 15,
                        b -> sendAction(EmbassyAction.PROPOSE_ROAD, n.id(), 0, 0));
                rb.active = n.relation() >= Diplomacy.FRIENDS && !n.pendingRoad() && !data.atRoadLimit() && !data.relocating();
                rb.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.road_half_cost",
                        n.roadStoneHalf(), n.roadMarksHalf())));
            }
            Button shopBtn = button(Component.translatable("gui.hearthholm.embassy_shop"), bx + 122, top + 101, 120, 15, b -> {
                shopView = true;
                lotScroll = 0;
                rebuildWidgets();
            });
            shopBtn.active = !n.lots().isEmpty();

            // Parcel row
            button(Component.literal("-"), bx, top + 131, 16, 15, b -> {
                parcelMarks = Math.max(0, parcelMarks - 4);
                rebuildWidgets();
            });
            button(Component.literal("+"), bx + 18, top + 131, 16, 15, b -> {
                parcelMarks = Math.min(Balance.V1_PARCEL_MAX_MARKS, parcelMarks + 4);
                rebuildWidgets();
            });
            Button sendParcel = button(Component.translatable("gui.hearthholm.embassy_parcel"),
                    bx + 104, top + 131, 138, 15,
                    b -> sendAction(EmbassyAction.SEND_PARCEL, n.id(), parcelMarks, 0));
            sendParcel.active = data.parcelItems() > 0 || (parcelMarks > 0 && data.warehouseMarks() >= parcelMarks);
            sendParcel.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.embassy_parcel.tip")));

            // Student row
            if (n.students().isEmpty()) {
                Button stBtn = button(Component.translatable("gui.hearthholm.embassy_student"),
                        bx, top + 161, bw, 15, b -> {});
                stBtn.active = false;
            } else {
                studentIdx = Math.floorMod(studentIdx, n.students().size());
                var cand = n.students().get(studentIdx);
                button(cand.name(), bx, top + 161, 102, 15, b -> {
                    studentIdx = (studentIdx + 1) % n.students().size();
                    rebuildWidgets();
                });
                Button sendSt = button(Component.translatable("gui.hearthholm.embassy_student"),
                        bx + 106, top + 161, 136, 15,
                        b -> sendAction(EmbassyAction.SEND_STUDENT, n.id(), 0, studentIdx));
                sendSt.active = !n.pendingStudent() && data.warehouseMarks() >= Balance.V1_STUDY_FEE;
                sendSt.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.embassy_student.tip",
                        Balance.V1_STUDY_DAYS, Balance.V1_STUDY_FEE)));
            }

            // Union Stone row
            if (!n.unionAgreed()) {
                Button ub = button(Component.translatable("gui.hearthholm.embassy_union_propose"),
                        bx, top + 194, bw, 15,
                        b -> sendAction(EmbassyAction.PROPOSE_UNION, n.id(), 0, 0));
                ub.active = n.relation() >= Diplomacy.UNION && !n.pendingUnion();
            }
        }
    }

    private void initInboxTab() {
        List<EmbassyData.ProposalView> inbox = data.inbox();
        if (inbox.isEmpty()) return;
        int maxScroll = Math.max(0, inbox.size() - INBOX_ROWS);
        inboxScroll = Math.max(0, Math.min(inboxScroll, maxScroll));
        int y = top + 48;
        for (int i = inboxScroll; i < inbox.size() && i < inboxScroll + INBOX_ROWS; i++, y += 40) {
            var pv = inbox.get(i);
            int bx = left + panelW - 154;
            if (pv.incoming()) {
                if (Diplomacy.KIND_AID.equals(pv.kind())) {
                    button(Component.translatable("gui.hearthholm.proposal_aid_send"),
                            left + panelW - 134, y + 16, 120, 15,
                            b -> sendAction(EmbassyAction.ACCEPT, pv.id(), 0, 0));
                } else {
                    button(Component.translatable("gui.hearthholm.inbox_accept"),
                            bx, y + 16, 66, 15,
                            b -> sendAction(EmbassyAction.ACCEPT, pv.id(), 0, 0));
                    button(Component.translatable("gui.hearthholm.inbox_decline"),
                            bx + 70, y + 16, 72, 15,
                            b -> sendAction(EmbassyAction.DECLINE, pv.id(), 0, 0));
                }
            } else {
                button(Component.translatable("gui.hearthholm.inbox_withdraw"),
                        left + panelW - 96, y + 16, 82, 15,
                        b -> sendAction(EmbassyAction.WITHDRAW, pv.id(), 0, 0));
            }
        }
    }

    private void initRightsTab() {
        int y = top + 72;
        for (int i = 0; i < GuestRights.BITS.length; i++, y += 22) {
            int bit = GuestRights.BITS[i];
            boolean fOn = (data.rightsFriends() & bit) != 0;
            boolean oOn = (data.rightsOthers() & bit) != 0;
            button(Component.literal(fOn ? "✔" : "✖").withStyle(fOn ? ChatFormatting.GREEN : ChatFormatting.RED),
                    left + 236, y, 64, 16,
                    b -> sendAction(EmbassyAction.TOGGLE_RIGHT, new UUID(0, 0), 1, bit));
            button(Component.literal(oOn ? "✔" : "✖").withStyle(oOn ? ChatFormatting.GREEN : ChatFormatting.RED),
                    left + 324, y, 64, 16,
                    b -> sendAction(EmbassyAction.TOGGLE_RIGHT, new UUID(0, 0), 0, bit));
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractBackground(g, mx, my, pt);
        if (tab == 0 && !data.neighbours().isEmpty()) {
            inset(g, left + LX, top + LY, LW, LH);
            inset(g, left + RX, top + RY, RW, RH);
        } else {
            inset(g, left + 8, top + 42, panelW - 16, 182);
            if (tab == 1 && !data.inbox().isEmpty()) {
                int y = top + 48;
                for (int i = inboxScroll; i < data.inbox().size() && i < inboxScroll + INBOX_ROWS; i++, y += 40) {
                    inset(g, left + 12, y, panelW - 24, 36);
                }
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        fitText(g, title, left + 10, top + 9, panelW - 96, TITLE, mx, my);

        switch (tab) {
            case 0 -> drawTowns(g, mx, my);
            case 1 -> drawInbox(g, mx, my);
            case 2 -> drawContest(g, mx, my);
            case 3 -> drawRights(g, mx, my);
        }
    }

    private void drawTowns(GuiGraphicsExtractor g, int mx, int my) {
        if (data.neighbours().isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.embassy_empty"),
                    left + 20, top + 64, panelW - 40, DIM);
            return;
        }
        int maxVis = LH / ROW_H;
        int maxScroll = Math.max(0, data.neighbours().size() - maxVis);
        listScroll = Math.max(0, Math.min(listScroll, maxScroll));

        int y = top + LY + 4;
        for (int i = listScroll; i < data.neighbours().size() && i < listScroll + maxVis; i++, y += ROW_H) {
            var n = data.neighbours().get(i);
            boolean sel = i == selected;
            inset(g, left + LX + 3, y, LW - 6, ROW_H - 3);
            if (sel) g.outline(left + LX + 3, y, LW - 6, ROW_H - 3, 0xFFFFD35A);
            Component rel = Component.translatable("gui.hearthholm.relation." + n.relation());
            int c = n.relation() >= Diplomacy.UNION ? 0xFFFFD35A : n.relation() >= Diplomacy.FRIENDS ? GOOD : n.relation() == 1 ? WARN : DIM;
            fitText(g, n.name(), left + LX + 7, y + 3, LW - 14, sel ? TITLE : TEXT, mx, my);
            fitText(g, Component.translatable("gui.hearthholm.embassy_town_line", n.ownerName(), rel, n.distance()),
                    left + LX + 7, y + 14, LW - 14, c, mx, my);
        }

        selected = Math.max(0, Math.min(selected, data.neighbours().size() - 1));
        var n = data.neighbours().get(selected);
        int x = left + RX + 6;
        int w = RW - 12;

        fitText(g, n.name(), x, top + RY + 5, w, TITLE, mx, my);
        fitText(g, Component.translatable("gui.hearthholm.embassy_owner", n.ownerName())
                        .append(" · ").append(Component.translatable("gui.hearthholm.road_distance", n.distance())),
                x, top + RY + 15, w, DIM, mx, my);
        Component relLine = Component.translatable("gui.hearthholm.embassy_relation",
                Component.translatable("gui.hearthholm.relation." + n.relation()));
        Component ptsLine = Component.translatable("gui.hearthholm.embassy_points", n.points(), Balance.V1_POINTS_MAX);
        fitText(g, Component.empty().append(relLine).append("  ").append(ptsLine),
                x, top + RY + 24, w, n.relation() >= Diplomacy.FRIENDS ? GOOD : TEXT, mx, my);

        if (subTab == 0) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.relation." + n.relation() + ".tip"),
                    x, top + 94, w, TEXT);
            if (n.pendingRelation()) {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.embassy_pending"), x, top + 140, w, WARN);
            } else if (n.cooldownDays() > 0) {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.embassy_cooldown", n.cooldownDays()),
                        x, top + 140, w, RED_ERR);
            } else if (n.relation() == Diplomacy.ACQUAINTED && n.points() < Balance.V1_FRIENDS_POINTS) {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.embassy_need_points", Balance.V1_FRIENDS_POINTS),
                        x, top + 140, w, DIM);
            } else if (n.relation() == Diplomacy.FRIENDS && (n.points() < Balance.V1_ALLY_POINTS || !n.unionEligibleTier())) {
                Component msg = n.points() < Balance.V1_ALLY_POINTS
                        ? Component.translatable("gui.hearthholm.embassy_need_points", Balance.V1_ALLY_POINTS)
                        : Component.translatable("gui.hearthholm.embassy_need_tier");
                g.textWithWordWrap(font, msg, x, top + 140, w, DIM);
            }
        } else if (subTab == 1) {
            if (n.relation() < Diplomacy.ACQUAINTED) {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.embassy_locked",
                        Component.translatable("gui.hearthholm.relation.1")), x, top + 102, w, DIM);
            }
        } else {
            if (n.relation() < Diplomacy.ACQUAINTED) {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.embassy_locked",
                        Component.translatable("gui.hearthholm.relation.1")), x, top + 102, w, DIM);
                return;
            }
            if (shopView) {
                fitText(g, Component.translatable("gui.hearthholm.embassy_shop"), x + 76, top + 94, w - 76, TITLE, mx, my);
                if (n.lots().isEmpty()) {
                    g.textWithWordWrap(font, Component.translatable("gui.hearthholm.embassy_shop_none"), x, top + 114, w, DIM);
                } else {
                    int ly = top + 110;
                    for (int i = lotScroll; i < n.lots().size() && i < lotScroll + LOT_ROWS; i++, ly += 26) {
                        var lot = n.lots().get(i);
                        inset(g, x, ly, w - 60, 22);
                        g.item(lot.stack(), x + 3, ly + 3);
                        g.itemDecorations(font, lot.stack(), x + 3, ly + 3);
                        Component lbl = Component.translatable("gui.hearthholm.lot_line",
                                Component.literal(lot.stack().getCount() + "x ").append(lot.stack().getHoverName()),
                                lot.price());
                        fitText(g, lbl, x + 24, ly + 6, w - 88, TEXT, mx, my);
                    }
                }
                return;
            }
            text(g, Component.translatable(n.roadLinked() ? "gui.hearthholm.embassy_road_built" : "gui.hearthholm.embassy_road_none"),
                    x, top + 91, n.roadLinked() ? GOOD : DIM);
            text(g, Component.translatable("gui.hearthholm.embassy_parcel"), x, top + 120, TITLE);
            text(g, Component.translatable("gui.hearthholm.embassy_parcel_marks", parcelMarks), x + 38, top + 134, WARN);
            if (n.students().isEmpty()) {
                fitText(g, Component.translatable("gui.hearthholm.embassy_student_none"), x, top + 151, w, DIM, mx, my);
            } else {
                text(g, Component.translatable("gui.hearthholm.embassy_student"), x, top + 151, TITLE);
            }
            if (n.unionStands()) {
                fitText(g, Component.translatable("gui.hearthholm.embassy_union_stands"), x, top + 183, w, 0xFFFFD35A, mx, my);
            } else if (n.unionAgreed()) {
                fitText(g, Component.translatable("gui.hearthholm.embassy_union_agreed"), x, top + 183, w, GOOD, mx, my);
            } else {
                text(g, Component.translatable("gui.hearthholm.embassy_union"), x, top + 183, TITLE);
            }
        }
    }

    private static final int RED_ERR = 0xFFFF7A7A;

    private void drawInbox(GuiGraphicsExtractor g, int mx, int my) {
        if (data.inbox().isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.inbox_empty"),
                    left + 20, top + 64, panelW - 40, DIM);
            return;
        }
        int y = top + 48;
        for (int i = inboxScroll; i < data.inbox().size() && i < inboxScroll + INBOX_ROWS; i++, y += 40) {
            var pv = data.inbox().get(i);
            Component dir = Component.translatable(pv.incoming() ? "gui.hearthholm.inbox_incoming" : "gui.hearthholm.inbox_outgoing");
            text(g, dir, left + 18, y + 4, pv.incoming() ? 0xFFFFD35A : DIM);
            text(g, Component.translatable("gui.hearthholm.inbox_expires", pv.expiresDays()), left + 106, y + 4, DIM);
            g.textWithWordWrap(font, pv.line(), left + 18, y + 15, panelW - 180, TEXT);
        }
    }

    private void drawContest(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 16;
        if (!data.contestActive()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.contest_none"), x, top + 54, panelW - 32, DIM);
        } else {
            text(g, Component.translatable("gui.hearthholm.contest_week", data.contestCategory(), data.contestDaysLeft()),
                    x, top + 50, TITLE);
            int y = top + 66;
            for (int i = 0; i < data.contestRows().size() && i < 6; i++, y += 13) {
                var cr = data.contestRows().get(i);
                fitText(g, Component.translatable("gui.hearthholm.contest_row", cr.place(), cr.townName(), cr.score()),
                        x + 4, y, panelW - 40, cr.place() == 1 ? 0xFFFFD35A : TEXT, mx, my);
            }
        }
        if (!data.pastContests().isEmpty()) {
            int py = top + 152;
            text(g, Component.translatable("gui.hearthholm.contest_past"), x, py, TITLE);
            py += 12;
            for (int i = 0; i < data.pastContests().size() && i < 4; i++, py += 11) {
                var pc = data.pastContests().get(i);
                fitText(g, Component.translatable("gui.hearthholm.contest_past_row", pc.category(), pc.winners()),
                        x + 4, py, panelW - 40, TEXT, mx, my);
            }
        }
    }

    private void drawRights(GuiGraphicsExtractor g, int mx, int my) {
        text(g, Component.translatable("gui.hearthholm.rights_title"), left + 16, top + 48, TITLE);
        fitText(g, Component.translatable("gui.hearthholm.rights_friends"), left + 220, top + 60, 96, GOOD, mx, my);
        fitText(g, Component.translatable("gui.hearthholm.rights_others"), left + 314, top + 60, 94, WARN, mx, my);
        String[] keys = {"doors", "trade", "chests", "build", "animals"};
        int y = top + 76;
        for (String k : keys) {
            fitText(g, Component.translatable("gui.hearthholm.rights." + k), left + 18, y, 198, TEXT, mx, my);
            y += 22;
        }
        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.rights.tip"),
                left + 16, top + 190, panelW - 32, DIM);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (tab == 0 && e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && inside(e.x(), e.y(), left + LX, top + LY, LW, LH) && !data.neighbours().isEmpty()) {
            int relY = (int) e.y() - (top + LY + 4);
            if (relY >= 0) {
                int idx = listScroll + relY / ROW_H;
                if (idx >= 0 && idx < data.neighbours().size() && idx < listScroll + (LH / ROW_H)) {
                    selected = idx;
                    confirmLower = false;
                    shopView = false;
                    rebuildWidgets();
                    return true;
                }
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int dir = (int) Math.signum(sy);
        if (tab == 0 && inside(mx, my, left + LX, top + LY, LW, LH)) {
            int max = Math.max(0, data.neighbours().size() - (LH / ROW_H));
            listScroll = Math.max(0, Math.min(max, listScroll - dir));
            return true;
        }
        if (tab == 1) {
            int max = Math.max(0, data.inbox().size() - INBOX_ROWS);
            int next = Math.max(0, Math.min(max, inboxScroll - dir));
            if (next != inboxScroll) {
                inboxScroll = next;
                rebuildWidgets();
            }
            return true;
        }
        if (tab == 0 && shopView && !data.neighbours().isEmpty()) {
            int max = Math.max(0, data.neighbours().get(selected).lots().size() - LOT_ROWS);
            int next = Math.max(0, Math.min(max, lotScroll - dir));
            if (next != lotScroll) {
                lotScroll = next;
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }
}
