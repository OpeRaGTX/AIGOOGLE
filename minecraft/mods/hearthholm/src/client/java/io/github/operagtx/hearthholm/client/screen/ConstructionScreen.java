package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.client.HammerPlacement;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.SettlementTier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Unified Construction Menu opened by:
 * - Construction Hammer (Shift + RMB): defaults to Blueprints tab, with Build Queue tab right beside it.
 * - Construction Stake (RMB anywhere in settlement when queue is active, or via Queue button): opens Build Queue tab.
 *
 * Clicking any building in the Queue opens its full control panel: progress bar, missing materials checkmarks,
 * Build ON/OFF toggle, "Order missing materials", move up/down in queue, or cancel.
 */
public final class ConstructionScreen extends HhScreen {
    private static final int TAB_BLUEPRINTS = 0, TAB_QUEUE = 1;
    private static final int BP_ROWS = 9, BP_ROW_H = 18, BP_LIST_W = 144;
    private static final int Q_ROW_H = 52;

    private Views.ConstructionMenu view;
    private int tab;
    private int selectedBpIdx;
    private int bpScroll;
    private @Nullable UUID inspectedProjectId;

    public ConstructionScreen(Views.ConstructionMenu view) {
        super(Component.translatable("gui.hearthholm.construction_menu"), 388, 236);
        this.view = view;
        this.tab = view.openQueueTab() ? TAB_QUEUE : TAB_BLUEPRINTS;
    }

    public static void show(Views.ConstructionMenu view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof ConstructionScreen s) {
            s.view = view;
            if (s.inspectedProjectId != null && s.findProject(s.inspectedProjectId) == null) {
                s.inspectedProjectId = null;
            }
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new ConstructionScreen(view));
        }
    }

    public void openProject(UUID projectId) {
        tab = TAB_QUEUE;
        inspectedProjectId = projectId;
        rebuildWidgets();
    }

    public void switchTab(int targetTab) {
        tab = targetTab;
        if (targetTab == TAB_BLUEPRINTS) inspectedProjectId = null;
        rebuildWidgets();
    }

    private @Nullable Views.QueuedBuild findProject(@Nullable UUID id) {
        if (id == null) return null;
        for (Views.QueuedBuild q : view.queue()) if (q.id().equals(id)) return q;
        return null;
    }

    /** Wave S1: "Locked: needs <tier>" or "Locked: plan scroll only" (the rare plans no tier opens). */
    private static Component lockedText(Blueprint bp) {
        return BlueprintLibrary.isScrollOnly(bp.id()) ? Component.translatable("gui.hearthholm.needs_scroll")
                : Component.translatable("gui.hearthholm.needs_tier", SettlementTier.TIERS.get(BlueprintLibrary.requiredTier(bp.id())).label());
    }

    private int lockedTier(int bpIdx) {
        Blueprint bp = BlueprintLibrary.byIndex(bpIdx);
        if (bp == null) return -1;
        if (BlueprintLibrary.isUnlocked(bp.id(), view.tierIndex(), view.unlocked())) return -1;
        return BlueprintLibrary.requiredTier(bp.id());
    }

    private void sendQueueAction(UUID projectId, int action) {
        ClientPlayNetworking.send(new Payloads.BuildQueueAction(projectId, action, view.stakePos()));
    }

    @Override
    protected void init() {
        super.init();

        // Top tabs: [Blueprints] [Queue (N/3)]
        int tabY = top + 20;
        Button bpTab = button(Component.translatable("gui.hearthholm.tab.blueprints"), left + 8, tabY, 118, 16, b -> {
            tab = TAB_BLUEPRINTS;
            inspectedProjectId = null;
            rebuildWidgets();
        });
        bpTab.active = tab != TAB_BLUEPRINTS;

        Component qLabel = Component.translatable("gui.hearthholm.tab.queue", view.queue().size(), BuildProject.MAX_QUEUE);
        Button qTab = button(qLabel, left + 130, tabY, 134, 16, b -> {
            tab = TAB_QUEUE;
            inspectedProjectId = null;
            rebuildWidgets();
        });
        qTab.active = tab != TAB_QUEUE || inspectedProjectId != null;

        if (tab == TAB_BLUEPRINTS) {
            initBlueprintsTab();
        } else if (inspectedProjectId != null) {
            initProjectDetail();
        } else {
            initQueueList();
        }
    }

    private void initBlueprintsTab() {
        List<Identifier> ids = BlueprintLibrary.ids();
        if (ids.isEmpty()) return;
        selectedBpIdx = Math.max(0, Math.min(selectedBpIdx, ids.size() - 1));
        Blueprint bp = BlueprintLibrary.byIndex(selectedBpIdx);
        boolean locked = lockedTier(selectedBpIdx) >= 0;
        boolean queueFull = view.queue().size() >= BuildProject.MAX_QUEUE;

        int rx = left + BP_LIST_W + 16;
        int rw = panelW - BP_LIST_W - 24;
        Button placeBtn = button(Component.translatable("gui.hearthholm.hammer_select_place"),
                rx, top + panelH - 26, rw, 18, b -> {
                    if (bp != null) {
                        HammerPlacement.startPreview(bp.id());
                        onClose();
                    }
                });
        placeBtn.active = bp != null && !locked && !queueFull;
        if (locked) {
            placeBtn.setTooltip(Tooltip.create(lockedText(bp)));
        } else if (queueFull) {
            placeBtn.setTooltip(Tooltip.create(Component.translatable("message.hearthholm.queue_full", BuildProject.MAX_QUEUE)));
        }
    }

    private void initQueueList() {
        List<Views.QueuedBuild> queue = view.queue();
        int lx = left + 8, lw = panelW - 16;
        for (int i = 0; i < queue.size(); i++) {
            Views.QueuedBuild q = queue.get(i);
            int y = top + 44 + i * (Q_ROW_H + 6);
            int idx = i;

            Button open = button(Component.translatable("gui.hearthholm.queue_manage"),
                    lx + lw - 122, y + 6, 62, 16, b -> openProject(q.id()));
            open.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.queue_manage.tip")));

            Button up = button(Component.literal("▲"), lx + lw - 56, y + 6, 16, 16,
                    b -> sendQueueAction(q.id(), Payloads.BuildQueueAction.MOVE_UP));
            up.active = idx > 0;
            up.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.queue_up")));

            Button down = button(Component.literal("▼"), lx + lw - 38, y + 6, 16, 16,
                    b -> sendQueueAction(q.id(), Payloads.BuildQueueAction.MOVE_DOWN));
            down.active = idx < queue.size() - 1;
            down.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.queue_down")));

            Button cancel = button(Component.literal("✖"), lx + lw - 20, y + 6, 16, 16,
                    b -> sendQueueAction(q.id(), Payloads.BuildQueueAction.CANCEL));
            cancel.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.queue_cancel")));

            Button toggle = button(Component.translatable(q.active() ? "gui.hearthholm.build_on" : "gui.hearthholm.build_off"),
                    lx + lw - 122, y + 26, 118, 16,
                    b -> sendQueueAction(q.id(), Payloads.BuildQueueAction.TOGGLE_ACTIVE));
            toggle.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.build_toggle.tip")));
        }
    }

    private void initProjectDetail() {
        Views.QueuedBuild q = findProject(inspectedProjectId);
        if (q == null) {
            inspectedProjectId = null;
            initQueueList();
            return;
        }
        int x = left + 8, w = panelW - 16;
        button(Component.translatable("gui.hearthholm.back_to_queue"), x, top + 42, 92, 16, b -> {
            inspectedProjectId = null;
            rebuildWidgets();
        });

        // Build ON / OFF toggle
        button(Component.translatable(q.active() ? "gui.hearthholm.build_on" : "gui.hearthholm.build_off"),
                x, top + panelH - 26, 118, 18,
                b -> sendQueueAction(q.id(), Payloads.BuildQueueAction.TOGGLE_ACTIVE));

        // Order missing materials button
        Blueprint bp = BlueprintLibrary.get(q.blueprintId());
        int missing = 0;
        if (bp != null) {
            List<Blueprint.Material> mats = bp.materialList();
            for (int i = 0; i < mats.size(); i++) {
                int have = i < q.stock().length ? q.stock()[i] : 0;
                if (have < mats.get(i).count()) missing++;
            }
        }
        Button orderBtn = button(fitLabel(Component.translatable("gui.hearthholm.order_missing"), 160),
                x + 122, top + panelH - 26, 166, 18,
                b -> sendQueueAction(q.id(), Payloads.BuildQueueAction.ORDER_MISSING));
        orderBtn.active = missing > 0;
        orderBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.order_missing.tip")));

        // Cancel build button
        button(Component.translatable("gui.hearthholm.queue_cancel_short"),
                x + w - 76, top + panelH - 26, 76, 18, b -> {
                    sendQueueAction(q.id(), Payloads.BuildQueueAction.CANCEL);
                    inspectedProjectId = null;
                });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        text(g, Component.translatable("gui.hearthholm.construction_menu").append(" · ").append(view.settlementName()),
                left + 8, top + 7, TITLE);

        if (tab == TAB_BLUEPRINTS) {
            renderBlueprintsTab(g, mx, my);
        } else if (inspectedProjectId != null) {
            renderProjectDetail(g, mx, my);
        } else {
            renderQueueList(g, mx, my);
        }
    }

    private void renderBlueprintsTab(GuiGraphicsExtractor g, int mx, int my) {
        List<Identifier> ids = BlueprintLibrary.ids();
        int lx = left + 8, ly = top + 42;
        inset(g, lx - 2, ly - 2, BP_LIST_W + 4, BP_ROWS * BP_ROW_H + 4);

        for (int i = bpScroll; i < ids.size() && i < bpScroll + BP_ROWS; i++) {
            int y = ly + (i - bpScroll) * BP_ROW_H;
            Blueprint bp = BlueprintLibrary.byIndex(i);
            if (bp == null) continue;
            boolean sel = i == selectedBpIdx;
            boolean locked = lockedTier(i) >= 0;
            boolean hover = inside(mx, my, lx, y, BP_LIST_W, BP_ROW_H - 1);
            if (sel) g.fill(lx - 1, y - 1, lx + BP_LIST_W + 1, y + BP_ROW_H, TRIM);
            g.fill(lx, y, lx + BP_LIST_W, y + BP_ROW_H - 1, sel ? 0xFF423222 : (hover ? 0xFF3A2D20 : BG2));
            String name = (locked ? "🔒 " : "") + bp.label().getString();
            text(g, font.plainSubstrByWidth(name, BP_LIST_W - 8), lx + 4, y + 4, locked ? DIM : (sel ? TITLE : TEXT));
            if (hover) {   // wave N5: the short description of the plan as a tooltip (only plans that have one)
                String descKey = bp.labelKey() + ".desc";
                if (net.minecraft.locale.Language.getInstance().has(descKey))
                    g.setTooltipForNextFrame(font, font.split(Component.translatable(descKey), 190), mx, my);
            }
        }
        if (ids.size() > BP_ROWS) {
            text(g, (bpScroll + 1) + "-" + Math.min(ids.size(), bpScroll + BP_ROWS) + " / " + ids.size(),
                    lx, top + panelH - 14, DIM);
        }

        // Right detail panel
        int rx = left + BP_LIST_W + 16, rw = panelW - BP_LIST_W - 24;
        inset(g, rx - 4, ly - 2, rw + 8, panelH - 50);
        Blueprint bp = BlueprintLibrary.byIndex(selectedBpIdx);
        if (bp != null) {
            text(g, bp.label(), rx, ly + 2, TITLE);
            int lock = lockedTier(selectedBpIdx);
            if (lock >= 0) {
                text(g, lockedText(bp), rx, ly + 14, BAD);
            } else {
                text(g, Component.translatable("gui.hearthholm.materials", bp.width(), bp.depth(), bp.height()),
                        rx, ly + 14, DIM);
            }
            int[] haveArr = selectedBpIdx < view.blueprintStocks().size() ? view.blueprintStocks().get(selectedBpIdx) : new int[0];
            drawMaterialsGrid(g, bp, haveArr, rx, ly + 28, 10, mx, my);
            if (view.queue().size() >= BuildProject.MAX_QUEUE) {
                text(g, Component.translatable("message.hearthholm.queue_full", BuildProject.MAX_QUEUE),
                        rx, top + panelH - 38, BAD);
            }
        }
    }

    private void renderQueueList(GuiGraphicsExtractor g, int mx, int my) {
        List<Views.QueuedBuild> queue = view.queue();
        int lx = left + 8, lw = panelW - 16;
        if (queue.isEmpty()) {
            inset(g, lx, top + 44, lw, 120);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.queue_empty"),
                    lx + 10, top + 64, lw - 20, DIM);
            return;
        }
        for (int i = 0; i < queue.size(); i++) {
            Views.QueuedBuild q = queue.get(i);
            int y = top + 44 + i * (Q_ROW_H + 6);
            boolean hover = inside(mx, my, lx, y, lw - 126, Q_ROW_H);
            g.fill(lx - 1, y - 1, lx + lw + 1, y + Q_ROW_H + 1, i == 0 && q.active() ? TRIM : 0xFF3E3022);
            g.fill(lx, y, lx + lw, y + Q_ROW_H, hover ? 0xFF3A2D20 : BG2);

            Blueprint bp = BlueprintLibrary.get(q.blueprintId());
            String titleStr = "#" + (i + 1) + "  " + (bp != null ? bp.label().getString() : q.blueprintId().getPath());
            int titleColor = q.active() ? TITLE : DIM;
            if (q.council()) {
                String badge = "[" + Component.translatable("gui.hearthholm.queue.council").getString() + "]";
                int badgeW = font.width(badge);
                int maxTitleW = Math.max(40, lw - 144 - badgeW);
                String drawnTitle = font.plainSubstrByWidth(titleStr, maxTitleW);
                text(g, drawnTitle, lx + 6, y + 5, titleColor);
                int bx = lx + 6 + font.width(drawnTitle) + 4;
                text(g, badge, bx, y + 5, 0xFF55D6D6);
                if (inside(mx, my, bx, y + 4, badgeW, 10)) {
                    g.setTooltipForNextFrame(font, font.split(Component.translatable("gui.hearthholm.queue.council_tip"), 200), mx, my);
                }
            } else {
                text(g, font.plainSubstrByWidth(titleStr, lw - 140), lx + 6, y + 5, titleColor);
            }

            int pct = q.total() > 0 ? q.progress() * 100 / q.total() : 0;
            String coords = "(" + q.origin().getX() + ", " + q.origin().getY() + ", " + q.origin().getZ() + ")  ·  " + pct + "%";
            text(g, coords, lx + 6, y + 17, DIM);
            text(g, font.plainSubstrByWidth(q.status().getString(), lw - 140), lx + 6, y + 28, q.active() ? WARN : DIM);

            float frac = q.total() > 0 ? (float) q.progress() / q.total() : 0f;
            bar(g, lx + 6, y + 41, lw - 138, 5, frac, q.active() ? 0xFF7FC24A : 0xFF777777);
        }
        text(g, fit(Component.translatable("gui.hearthholm.queue_click_hint"), lw), lx, top + panelH - 14, DIM);
    }

    private void renderProjectDetail(GuiGraphicsExtractor g, int mx, int my) {
        Views.QueuedBuild q = findProject(inspectedProjectId);
        if (q == null) return;
        Blueprint bp = BlueprintLibrary.get(q.blueprintId());
        int x = left + 8, w = panelW - 16;

        String name = bp != null ? bp.label().getString() : q.blueprintId().getPath();
        String head = name + "  (" + (q.total() > 0 ? q.progress() * 100 / q.total() : 0) + "%)";
        if (q.council()) {
            String badge = "[" + Component.translatable("gui.hearthholm.queue.council").getString() + "]";
            int badgeW = font.width(badge);
            String drawnHead = font.plainSubstrByWidth(head, Math.max(40, w - 108 - badgeW));
            text(g, drawnHead, x + 100, top + 46, TITLE);
            int bx = x + 100 + font.width(drawnHead) + 4;
            text(g, badge, bx, top + 46, 0xFF55D6D6);
            if (inside(mx, my, bx, top + 45, badgeW, 10)) {
                g.setTooltipForNextFrame(font, font.split(Component.translatable("gui.hearthholm.queue.council_tip"), 200), mx, my);
            }
        } else {
            text(g, head, x + 100, top + 46, TITLE);
        }

        int infoY = top + 64;
        fitText(g, Component.translatable("gui.hearthholm.worker").append(": ").append(q.worker()), x, infoY, w / 2, TEXT, mx, my);
        text(g, "X " + q.origin().getX() + "  Y " + q.origin().getY() + "  Z " + q.origin().getZ(), x + w / 2 + 8, infoY, DIM);
        fitText(g, q.status(), x, infoY + 11, w, q.active() ? WARN : BAD, mx, my);

        float frac = q.total() > 0 ? (float) q.progress() / q.total() : 0f;
        bar(g, x, infoY + 23, w, 6, frac, q.active() ? 0xFF7FC24A : 0xFF777777);
        if (inside(mx, my, x, infoY + 22, w, 8)) {
            g.setTooltipForNextFrame(font, Component.literal(q.progress() + " / " + q.total()), mx, my);
        }

        if (bp != null) {
            text(g, Component.translatable("gui.hearthholm.materials", bp.width(), bp.depth(), bp.height()), x, infoY + 34, DIM);
            drawMaterialsGrid(g, bp, q.stock(), x, infoY + 46, 18, mx, my);
        }
    }

    private void drawMaterialsGrid(GuiGraphicsExtractor g, Blueprint bp, int[] haveArr, int x, int y, int cols, int mx, int my) {
        int i = 0;
        for (Blueprint.Material m : bp.materialList()) {
            int ix = x + (i % cols) * 20;
            int iy = y + (i / cols) * 20;
            if (iy > top + panelH - 46) break;
            ItemStack st = new ItemStack(m.icon(), Math.min(99, m.count()));
            int have = i < haveArr.length ? haveArr[i] : 0;
            g.item(st, ix, iy);
            g.itemDecorations(font, st, ix, iy, String.valueOf(m.count()));
            WorkSiteScreen.mark(g, ix + 9, iy - 3, have >= m.count());
            if (inside(mx, my, ix, iy, 16, 16)) {
                Component name = m.anyKey() != null ? Component.translatable("gui.hearthholm.any." + m.anyKey()) : st.getHoverName();
                Component tip = Component.empty().append(name).append(" ×" + m.count()).append(Component.literal("  "))
                        .append(Component.translatable("gui.hearthholm.in_stock", have, m.count())
                                .withStyle(have >= m.count() ? ChatFormatting.GREEN : ChatFormatting.RED));
                if (m.anyKey() == null && Blueprint.isWoodVariant(m.icon())) {
                    tip = tip.copy().append(Component.translatable("gui.hearthholm.or_wood").withStyle(ChatFormatting.GRAY));
                }
                g.setTooltipForNextFrame(font, tip, mx, my);
            }
            i++;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (tab == TAB_BLUEPRINTS) {
            List<Identifier> ids = BlueprintLibrary.ids();
            int lx = left + 8, ly = top + 42;
            for (int i = bpScroll; i < ids.size() && i < bpScroll + BP_ROWS; i++) {
                int y = ly + (i - bpScroll) * BP_ROW_H;
                if (inside(e.x(), e.y(), lx, y, BP_LIST_W, BP_ROW_H - 1)) {
                    selectedBpIdx = i;
                    rebuildWidgets();
                    return true;
                }
            }
        } else if (inspectedProjectId == null) {
            List<Views.QueuedBuild> queue = view.queue();
            int lx = left + 8, lw = panelW - 16;
            for (int i = 0; i < queue.size(); i++) {
                int y = top + 44 + i * (Q_ROW_H + 6);
                if (inside(e.x(), e.y(), lx, y, lw - 126, Q_ROW_H)) {
                    openProject(queue.get(i).id());
                    return true;
                }
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (tab == TAB_BLUEPRINTS) {
            int maxScroll = Math.max(0, BlueprintLibrary.ids().size() - BP_ROWS);
            bpScroll = Math.max(0, Math.min(maxScroll, bpScroll - (int) Math.signum(sy)));
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }
}
