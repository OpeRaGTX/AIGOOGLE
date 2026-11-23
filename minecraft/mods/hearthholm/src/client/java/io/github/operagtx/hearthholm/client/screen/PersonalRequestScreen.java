package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Trait;
import io.github.operagtx.hearthholm.core.Traits;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.social.PersonalRequest;
import io.github.operagtx.hearthholm.social.PersonalRequestCatalog;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * Heartfelt personal request screen when interacting with a settler showing "!" above their head.
 * Displays the settler's portrait, personal story, item or placement goal, permanent "Devoted"
 * trait &amp; gift preview, plus a shortcut to open the regular Settler profile screen.
 */
public final class PersonalRequestScreen extends HhScreen {
    private static final int HEART_COL = 0xFFFF9A76;
    private Views.PersonalRequest view;
    private boolean confirmDecline;

    public PersonalRequestScreen(Views.PersonalRequest view) {
        super(view.title(), 378, 222);
        this.view = view;
    }

    public static void show(Views.PersonalRequest view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof PersonalRequestScreen s && s.view.entityId() == view.entityId()) {
            s.view = view;
            s.confirmDecline = false;
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new PersonalRequestScreen(view));
        }
    }

    private void send(int action) {
        ClientPlayNetworking.send(new Payloads.PersonalRequestAction(view.entityId(), action));
    }

    @Override
    protected void init() {
        super.init();

        // Top-right button to jump directly to the regular settler management profile
        Button profBtn = button(fitLabel(Component.translatable("gui.hearthholm.request.profile_btn"), 70),
                left + panelW - 86, top + 8, 76, 16, b -> send(Payloads.PersonalRequestAction.OPEN_PROFILE));
        profBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.request.profile_tip")));

        int by = top + panelH - 23;
        boolean canComplete = view.canComplete();

        // Primary action button (Complete immediately if ready, otherwise Promise to Help / waiting)
        if (canComplete) {
            Component label = view.kind() == PersonalRequestCatalog.KIND_PLACE_BLOCK
                    ? Component.translatable("gui.hearthholm.request.complete_block_btn")
                    : Component.translatable("gui.hearthholm.request.complete_item_btn");
            button(fitLabel(label, 154), left + 10, by, 162, 16, b -> {
                send(Payloads.PersonalRequestAction.COMPLETE);
                onClose();
            });
        } else if (view.state() == PersonalRequest.STATE_OFFERED) {
            Button acceptBtn = button(fitLabel(Component.translatable("gui.hearthholm.request.accept_btn"), 154),
                    left + 10, by, 162, 16, b -> {
                send(Payloads.PersonalRequestAction.ACCEPT);
                onClose();
            });
            acceptBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.request.accept_tip")));
        } else {
            Component waitLbl = view.kind() == PersonalRequestCatalog.KIND_PLACE_BLOCK
                    ? Component.translatable("gui.hearthholm.request.wait_block_btn")
                    : Component.translatable("gui.hearthholm.request.wait_item_btn", view.haveCount(), view.needCount());
            Button waitBtn = button(fitLabel(waitLbl, 154), left + 10, by, 162, 16, b -> {});
            waitBtn.active = false;
            waitBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.request.wait_tip")));
        }

        // Middle button: Later (just close, keep request active)
        button(fitLabel(Component.translatable("gui.hearthholm.request.later_btn"), 68),
                left + 178, by, 76, 16, b -> onClose());

        // Right button: Politely decline (two-step confirmation, zero mood penalty)
        Component declLbl = Component.translatable(confirmDecline
                ? "gui.hearthholm.request.decline_confirm"
                : "gui.hearthholm.request.decline_btn");
        Button declBtn = button(fitLabel(declLbl, 100), left + panelW - 116, by, 106, 16, b -> {
            if (confirmDecline) {
                send(Payloads.PersonalRequestAction.DECLINE);
                onClose();
            } else {
                confirmDecline = true;
                rebuildWidgets();
            }
        });
        declBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.request.decline_tip")));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 10;
        int y = top + 8;
        int innerW = panelW - 20;

        // Portrait with warm golden border
        inset(g, x, y, 44, 44);
        g.outline(x, y, 44, 44, view.canComplete() ? GOOD : WARN);
        face(g, view.look(), view.profession(), x + 2, y + 2, 40);

        int hx = x + 52;
        int hw = panelW - 150;
        Component headerName = Component.literal(view.canComplete() ? "✔ " : "! ")
                .append(view.settlerName());
        fitText(g, headerName, hx, y + 2, hw, view.canComplete() ? GOOD : 0xFFFFD35A, mx, my);

        Profession prof = Professions.get(view.profession());
        Component sub = prof.label().copy()
                .append(Component.literal(" · "))
                .append(view.title());
        fitText(g, sub, hx, y + 14, hw + 76, 0xFF000000 | prof.color(), mx, my);

        int stageIdx = view.canComplete() ? 2 : (view.state() == PersonalRequest.STATE_ACCEPTED ? 1 : 0);
        Component stageText = Component.translatable("gui.hearthholm.request.stage." + stageIdx);
        fitText(g, stageText, hx, y + 28, hw + 76, stageIdx == 2 ? GOOD : (stageIdx == 1 ? WARN : DIM), mx, my);

        // Speech box
        inset(g, x, top + 56, innerW, 48);
        g.textWithWordWrap(font, view.speech(), x + 6, top + 61, innerW - 12, TEXT);

        // Task box
        int ty = top + 108;
        inset(g, x, ty, innerW, 40);
        inset(g, x + 6, ty + 11, 18, 18);
        g.item(view.iconStack(), x + 7, ty + 12);
        if (view.iconStack().getCount() > 1) {
            g.itemDecorations(font, view.iconStack(), x + 7, ty + 12);
        }
        if (inside(mx, my, x + 6, ty + 11, 18, 18)) {
            g.setTooltipForNextFrame(font, view.iconStack(), mx, my);
        }

        text(g, Component.translatable("gui.hearthholm.request.task_header"), x + 30, ty + 5, TITLE);
        int statusW = 92;
        g.textWithWordWrap(font, view.taskDesc(), x + 30, ty + 16, innerW - 36 - statusW, TEXT);

        int sx = left + panelW - 14 - statusW;
        if (view.kind() == PersonalRequestCatalog.KIND_BRING_ITEM) {
            Component prog = Component.translatable("gui.hearthholm.request.have_need",
                    view.haveCount(), view.needCount());
            int col = view.haveCount() >= view.needCount() ? GOOD : WARN;
            g.text(font, fit(prog, statusW), left + panelW - 14 - font.width(fit(prog, statusW)), ty + 16, col, false);
        } else {
            Component stLbl = Component.translatable(view.blockReady()
                    ? "gui.hearthholm.request.block_ok"
                    : "gui.hearthholm.request.block_missing");
            String stFit = fit(stLbl, statusW);
            g.text(font, stFit, left + panelW - 14 - font.width(stFit), ty + 10, view.blockReady() ? GOOD : WARN, false);
            String coords = view.anchorPos().getX() + ", " + view.anchorPos().getY() + ", " + view.anchorPos().getZ();
            String cFit = fit(coords, statusW);
            g.text(font, cFit, left + panelW - 14 - font.width(cFit), ty + 23, DIM, false);
            if (inside(mx, my, sx, ty + 6, statusW, 30)) {
                g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.request.coords_tip", coords), mx, my);
            }
        }

        // Reward box
        int ry = top + 152;
        inset(g, x, ry, innerW, 42);
        text(g, Component.translatable("gui.hearthholm.request.reward_header"), x + 6, ry + 4, TITLE);

        Component traitLine = Component.translatable("gui.hearthholm.request.reward_trait");
        fitText(g, traitLine, x + 6, ry + 16, innerW - 58, HEART_COL, mx, my);
        if (inside(mx, my, x + 6, ry + 15, innerW - 58, 10)) {
            Trait devoted = Traits.REGISTRY.get(Traits.DEVOTED_ID).orElse(null);
            if (devoted != null) g.setTooltipForNextFrame(font, devoted.description(), mx, my);
        }

        Component bonusLine = Component.translatable("gui.hearthholm.request.reward_bonus",
                view.rewardStat(), view.rewardXp(), view.rewardRenown());
        fitText(g, bonusLine, x + 6, ry + 28, innerW - 58, GOOD, mx, my);

        // Thank-you gift icon on the right of the reward box
        if (!view.rewardGift().isEmpty()) {
            int gx = left + panelW - 36;
            int gy = ry + 14;
            inset(g, gx, gy, 18, 18);
            g.item(view.rewardGift(), gx + 1, gy + 1);
            if (view.rewardGift().getCount() > 1) {
                g.itemDecorations(font, view.rewardGift(), gx + 1, gy + 1);
            }
            if (inside(mx, my, gx, gy, 18, 18)) {
                g.setTooltipForNextFrame(font, view.rewardGift(), mx, my);
            }
            Component giftLbl = Component.translatable("gui.hearthholm.request.gift_label");
            g.text(font, giftLbl, gx - 4 - font.width(giftLbl), ry + 4, DIM, false);
        }
    }
}
