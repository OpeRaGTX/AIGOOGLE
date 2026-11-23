package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.MasterVisit;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Interactive RPG dialog screen for the Traveling Master in the Tavern:
 * <ul>
 *   <li>Stage 0 (Treat): greet the rare guest and offer fine tavern food from inventory;</li>
 *   <li>Stage 1 (Errand): view &amp; deliver the master's themed mini-errand materials;</li>
 *   <li>Stage 2 (Reward): choose EITHER the masterwork gift bundle OR mentoring any resident (+1★ aptitude);</li>
 *   <li>Stage 3 (Farewell): warm goodbye before the master stands up and walks out of town.</li>
 * </ul>
 */
public final class MasterDialogScreen extends HhScreen {
    private static final int CAND_ROWS = 3, CAND_H = 20;
    private Views.MasterDialog view;
    private int candScroll;

    public MasterDialogScreen(Views.MasterDialog view) {
        super(view.masterName(), 376, 238);
        this.view = view;
    }

    public static void show(Views.MasterDialog view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof MasterDialogScreen s && s.view.entityId() == view.entityId()) {
            s.view = view;
            s.clampScroll();
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new MasterDialogScreen(view));
        }
    }

    private void clampScroll() {
        candScroll = Math.max(0, Math.min(candScroll, Math.max(0, view.candidates().size() - CAND_ROWS)));
    }

    private void send(int action, @Nullable UUID settlerId) {
        ClientPlayNetworking.send(new Payloads.MasterAction(view.entityId(), action, settlerId));
    }

    @Override
    protected void init() {
        super.init();
        clampScroll();
        int x = left + 10;

        if (view.stage() == MasterVisit.STAGE_GREET) {
            boolean hasTreat = !view.treatPreview().isEmpty();
            Component label = hasTreat
                    ? Component.translatable("gui.hearthholm.master.treat_btn", view.treatPreview().getHoverName())
                    : Component.translatable("gui.hearthholm.master.no_treat_btn");
            Button treatBtn = button(fitLabel(label, 210), x + 28, top + 148, 220, 20,
                    b -> send(Payloads.MasterAction.TREAT, null));
            treatBtn.active = hasTreat;
        } else if (view.stage() == MasterVisit.STAGE_ERRAND) {
            boolean ready = view.errandHave() >= view.errandNeed();
            Component label = Component.translatable("gui.hearthholm.master.deliver_btn",
                    Math.min(view.errandHave(), view.errandNeed()), view.errandNeed());
            Button delivBtn = button(fitLabel(label, 200), x + 28, top + 150, 210, 20,
                    b -> send(Payloads.MasterAction.DELIVER, null));
            delivBtn.active = ready;
        } else if (view.stage() == MasterVisit.STAGE_REWARD) {
            // Reward Option 1: Take masterwork gift
            button(fitLabel(Component.translatable("gui.hearthholm.master.take_gift_btn"), 110),
                    left + panelW - 122, top + 102, 112, 18,
                    b -> send(Payloads.MasterAction.CLAIM_GIFT, null));

            // Reward Option 2: Train a resident (+1★)
            int y0 = top + 144;
            for (int row = 0; row < CAND_ROWS; row++) {
                int idx = candScroll + row;
                if (idx >= view.candidates().size()) break;
                Views.TrainCandidate c = view.candidates().get(idx);
                button(fitLabel(Component.translatable("gui.hearthholm.master.train_btn"), 72),
                        left + panelW - 86, y0 + row * CAND_H, 76, 16,
                        b -> send(Payloads.MasterAction.TRAIN_SETTLER, c.id()));
            }
            if (view.candidates().size() > CAND_ROWS) {
                Button up = button(Component.literal("▲"), left + panelW - 36, top + 127, 12, 13,
                        b -> { candScroll--; clampScroll(); rebuildWidgets(); });
                up.active = candScroll > 0;
                Button dn = button(Component.literal("▼"), left + panelW - 22, top + 127, 12, 13,
                        b -> { candScroll++; clampScroll(); rebuildWidgets(); });
                dn.active = candScroll + CAND_ROWS < view.candidates().size();
            }
        }

        Component closeLabel = view.stage() == MasterVisit.STAGE_FAREWELL
                ? Component.translatable("gui.hearthholm.master.goodbye_btn")
                : Component.translatable("gui.hearthholm.close");
        button(fitLabel(closeLabel, 86), left + panelW - 98, top + panelH - 22, 88, 16, b -> onClose());
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (view.stage() == MasterVisit.STAGE_REWARD && view.candidates().size() > CAND_ROWS) {
            int prev = candScroll;
            candScroll += (scrollY > 0 ? -1 : 1);
            clampScroll();
            if (candScroll != prev) rebuildWidgets();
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
        int y = top + 10;

        // Portrait + Master Header
        inset(g, x, y, 44, 44);
        face(g, view.look(), view.outfitProfession(), x + 2, y + 2, 40);
        fitText(g, Component.literal("★ ").append(view.masterName()), x + 52, y + 2, panelW - 76, 0xFFFFD35A, mx, my);
        fitText(g, view.roleTitle(), x + 52, y + 14, panelW - 76, WARN, mx, my);

        // Stage progress header
        Component prog = Component.translatable("gui.hearthholm.master.stage." + Math.min(3, Math.max(0, view.stage())));
        fitText(g, prog, x + 52, y + 28, panelW - 76, view.stage() >= MasterVisit.STAGE_REWARD ? GOOD : DIM, mx, my);

        // Speech box
        inset(g, x, top + 58, panelW - 20, view.stage() == MasterVisit.STAGE_REWARD ? 36 : 52);
        g.textWithWordWrap(font, view.speech(), x + 6, top + 62, panelW - 32, TEXT);

        if (view.stage() == MasterVisit.STAGE_GREET) {
            inset(g, x, top + 116, panelW - 20, 62);
            text(g, Component.translatable("gui.hearthholm.master.treat_title"), x + 6, top + 122, TITLE);
            if (!view.treatPreview().isEmpty()) {
                inset(g, x + 6, top + 148, 18, 18);
                g.item(view.treatPreview(), x + 7, top + 149);
                if (inside(mx, my, x + 6, top + 148, 18, 18)) {
                    g.setTooltipForNextFrame(font, view.treatPreview(), mx, my);
                }
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.master.treat_ready"), x + 6, top + 134, panelW - 34, GOOD);
            } else {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.master.treat_hint"), x + 6, top + 134, panelW - 34, DIM);
            }
        } else if (view.stage() == MasterVisit.STAGE_ERRAND) {
            inset(g, x, top + 116, panelW - 20, 64);
            text(g, Component.translatable("gui.hearthholm.master.errand_title"), x + 6, top + 121, TITLE);
            g.textWithWordWrap(font, view.errandDesc(), x + 6, top + 133, panelW - 34, TEXT);
            inset(g, x + 6, top + 150, 18, 18);
            g.item(view.errandItem(), x + 7, top + 151);
            g.itemDecorations(font, view.errandItem(), x + 7, top + 151);
            if (inside(mx, my, x + 6, top + 150, 18, 18)) {
                g.setTooltipForNextFrame(font, view.errandItem(), mx, my);
            }
            int col = view.errandHave() >= view.errandNeed() ? GOOD : WARN;
            text(g, view.errandHave() + " / " + view.errandNeed(), left + panelW - 70, top + 156, col);
        } else if (view.stage() == MasterVisit.STAGE_REWARD) {
            // Option 1 box: Masterwork Gift
            inset(g, x, top + 98, panelW - 20, 26);
            int gx = x + 6;
            for (ItemStack gift : view.giftPreview()) {
                inset(g, gx, top + 102, 18, 18);
                g.item(gift, gx + 1, top + 103);
                if (gift.getCount() > 1) g.itemDecorations(font, gift, gx + 1, top + 103);
                if (inside(mx, my, gx, top + 102, 18, 18)) {
                    g.setTooltipForNextFrame(font, gift, mx, my);
                }
                gx += 21;
            }
            fitText(g, view.giftSummary(), gx + 4, top + 107, left + panelW - 126 - (gx + 4), TITLE, mx, my);

            // Option 2 box: Train a Settler (+1★ aptitude)
            text(g, view.trainSummary(), x, top + 129, TITLE);
            inset(g, x, top + 141, panelW - 20, CAND_ROWS * CAND_H + 6);
            if (view.candidates().isEmpty()) {
                text(g, Component.translatable("gui.hearthholm.master.no_residents"), x + 6, top + 150, DIM);
            }
            int y0 = top + 144;
            for (int row = 0; row < CAND_ROWS; row++) {
                int idx = candScroll + row;
                if (idx >= view.candidates().size()) break;
                Views.TrainCandidate c = view.candidates().get(idx);
                int ry = y0 + row * CAND_H;
                Component profLabel = Professions.get(c.profession()).label();
                fitText(g, c.name(), x + 6, ry + 4, 88, TEXT, mx, my);
                fitText(g, profLabel, x + 98, ry + 4, 72, DIM, mx, my);
                String starDelta = stars(c.currentAptitude()) + " → " + stars(c.boostedAptitude());
                text(g, starDelta, x + 174, ry + 4, c.boostedAptitude() > c.currentAptitude() ? GOOD : WARN);
            }
        } else {
            // Stage 3: Farewell
            inset(g, x, top + 118, panelW - 20, 44);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.master.farewell_note"), x + 8, top + 128, panelW - 36, GOOD);
        }
    }
}
