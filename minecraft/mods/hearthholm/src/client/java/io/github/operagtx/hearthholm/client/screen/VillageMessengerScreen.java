package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.world.village.VillageResidents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Wave G3: urgent call-for-help dialog opened when interacting with a village messenger. */
public final class VillageMessengerScreen extends HhScreen {
    private Views.VillageMessenger view;

    public VillageMessengerScreen(Views.VillageMessenger view) {
        super(Component.translatable("gui.hearthholm.messenger.title"), 324, 178);
        this.view = view;
    }

    public static void show(Views.VillageMessenger view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof VillageMessengerScreen s && s.view.entityId() == view.entityId()) {
            s.view = view;
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new VillageMessengerScreen(view));
        }
    }

    @Override
    protected void init() {
        super.init();
        int x = left + 12;
        Button accept = button(fitLabel(Component.translatable("gui.hearthholm.messenger.accept"), 136),
                x, top + panelH - 30, 140, 20, b -> {
                    ClientPlayNetworking.send(new Payloads.VillageMessengerAction(view.entityId(), Payloads.VillageMessengerAction.ACCEPT));
                    onClose();
                });
        accept.active = !view.alreadyAccepted();

        button(fitLabel(Component.translatable("gui.hearthholm.messenger.refuse"), 136),
                left + panelW - 152, top + panelH - 30, 140, 20, b -> {
                    ClientPlayNetworking.send(new Payloads.VillageMessengerAction(view.entityId(), Payloads.VillageMessengerAction.REFUSE));
                    onClose();
                });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 12;
        int y = top + 10;

        inset(g, x, y, 42, 42);
        face(g, view.messengerLook(), VillageResidents.MESSENGER_PROF, x + 2, y + 2, 38);

        fitText(g, Component.translatable("gui.hearthholm.messenger.title"), x + 50, y + 4, panelW - 76, WARN, mx, my);
        Component sub = view.villageName().copy().append(Component.literal(" · ")).append(view.kindLabel());
        fitText(g, sub, x + 50, y + 18, panelW - 76, TITLE, mx, my);

        inset(g, x, top + 58, panelW - 24, 62);
        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.messenger.plea", view.villageName()),
                x + 6, top + 64, panelW - 36, TEXT);

        fitText(g, Component.translatable("gui.hearthholm.messenger.meta", view.distanceBlocks(), view.hoursLeft()),
                x, top + 128, panelW - 24, DIM, mx, my);
    }
}
