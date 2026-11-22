package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.network.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * RPG-style dialogue screen for settlement quests.
 * Centered at the bottom with NPC portrait, speaker title, story narration and player choices.
 */
public final class QuestDialogScreen extends HhScreen {
    private static final int OBS_BG = 0xF0130F1C, OBS_BORDER = 0xFF5D2A82, OBS_TRIM = 0xFF36184C;
    private static final int OPT_BG = 0x88201530, OPT_HOVER = 0xDD441866;
    private final Payloads.OpenQuestDialog data;
    private int stage;
    private int autoCloseTicks = 100; // 5 seconds timer for wolf madness quest

    public QuestDialogScreen(Payloads.OpenQuestDialog data) {
        super(data.title(), 430, 136);
        this.data = data;
        this.stage = data.stage();
    }

    public static void show(Payloads.OpenQuestDialog data) {
        Minecraft.getInstance().setScreenAndShow(new QuestDialogScreen(data));
    }

    @Override
    public void tick() {
        super.tick();
        if ("wolf_madness".equals(data.questId())) {
            if (--autoCloseTicks <= 0) {
                sendAction(Payloads.QuestAction.ACCEPT);
                onClose();
            }
        }
    }

    @Override
    protected void init() {
        left = (width - panelW) / 2;
        top = height - panelH - 24;

        // Close button '✕'
        button(Component.literal("✕"), left + panelW - 16, top + 4, 12, 12, b -> {
            sendAction(Payloads.QuestAction.CANCEL);
            onClose();
        });

        int optX = left + 56;
        int optW = panelW - 64;

        Component acceptLabel = "wolf_madness".equals(data.questId())
                ? Component.translatable("quest.hearthholm.wolf_madness.dialog.accept")
                : Component.translatable("quest.hearthholm.dialog.accept");

        if (stage == 0) {
            Button acceptBtn = button(Component.literal("▶ ").append(acceptLabel),
                    optX, top + 74, optW, 15, b -> {
                sendAction(Payloads.QuestAction.ACCEPT);
                onClose();
            });
            Button infoBtn = button(Component.literal("▶ ").append(Component.translatable("quest.hearthholm.dialog.info")),
                    optX, top + 92, optW, 15, b -> {
                stage = 1;
                rebuildWidgets();
            });
            Button laterBtn = button(Component.translatable("quest.hearthholm.dialog.later"),
                    optX, top + 110, optW, 15, b -> {
                sendAction(Payloads.QuestAction.CANCEL);
                onClose();
            });
        } else {
            Button acceptBtn = button(Component.literal("▶ ").append(acceptLabel),
                    optX, top + 74, optW, 15, b -> {
                sendAction(Payloads.QuestAction.ACCEPT);
                onClose();
            });
            Button backBtn = button(Component.literal("◀ ").append(Component.translatable("quest.hearthholm.dialog.back")),
                    optX, top + 94, optW / 2 - 2, 15, b -> {
                stage = 0;
                rebuildWidgets();
            });
            Button laterBtn = button(Component.translatable("quest.hearthholm.dialog.later"),
                    optX + optW / 2 + 2, top + 94, optW / 2 - 2, 15, b -> {
                sendAction(Payloads.QuestAction.CANCEL);
                onClose();
            });
        }
    }

    private void sendAction(int action) {
        ClientPlayNetworking.send(new Payloads.QuestAction(data.entityId(), data.questId(), action));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        // Dark obsidian panel with glowing purple border
        g.fill(left - 2, top - 2, left + panelW + 2, top + panelH + 2, OBS_TRIM);
        g.outline(left - 1, top - 1, panelW + 2, panelH + 2, OBS_BORDER);
        g.fill(left, top, left + panelW, top + panelH, OBS_BG);

        // Portrait frame on left
        int px = left + 8, py = top + 8;
        g.fill(px - 1, py - 1, px + 37, py + 37, OBS_TRIM);
        g.outline(px, py, 36, 36, OBS_BORDER);
        g.fill(px + 1, py + 1, px + 35, py + 35, 0xFF1B1425);
        face(g, data.look(), data.profession(), px + 2, py + 2, 32);

        // Speaker name in gold
        g.text(font, data.speakerName(), left + 56, top + 7, 0xFFFFD35A, false);

        // Dialogue text wrapped
        Component body = Component.translatable(stage == 0
                ? "quest.hearthholm." + data.questId() + ".dialog.story"
                : "quest.hearthholm." + data.questId() + ".dialog.details");
        g.textWithWordWrap(font, body, left + 56, top + 20, panelW - 68, TEXT);
    }
}
