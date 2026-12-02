package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.settlement.ChestRole;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Interface for assigning sorting roles to settlement chests.
 */
public final class ChestRoleScreen extends HhScreen {
    private final BlockPos pos;
    private final String currentRole;

    public ChestRoleScreen(BlockPos pos, String currentRole) {
        super(Component.translatable("gui.hearthholm.chest_role.title"), 260, 224);
        this.pos = pos;
        this.currentRole = currentRole != null ? currentRole : "all";
    }

    public static void show(BlockPos pos, String role) {
        Minecraft.getInstance().setScreenAndShow(new ChestRoleScreen(pos, role));
    }

    @Override
    protected void init() {
        super.init();

        int bx = left + 14;
        int by = top + 32;
        int bw = panelW - 28;
        int bh = 18;

        List<ChestRole> roles = ChestRole.all();
        for (int i = 0; i < roles.size(); i++) {
            ChestRole role = roles.get(i);
            boolean selected = role.id().equalsIgnoreCase(currentRole);
            Component label = Component.literal(role.icon() + " ").append(fitLabel(role.title(), bw - 28));
            if (selected) {
                label = Component.literal(role.icon() + " ✔ ").append(fitLabel(role.title(), bw - 38));
            }

            Button btn = button(label, bx, by + i * 20, bw, bh, b -> {
                ClientPlayNetworking.send(new Payloads.SetChestRole(pos, role.id()));
                onClose();
            });
            if (selected) {
                btn.active = false; // already selected
            }
        }

        // Close button
        button(Component.translatable("gui.hearthholm.cancel"), bx, top + panelH - 22, bw, 16, b -> onClose());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        text(g, Component.translatable("gui.hearthholm.chest_role.title"), left + 14, top + 10, TITLE);
        text(g, Component.translatable("gui.hearthholm.chest_role.desc"), left + 14, top + 22, DIM);
    }
}
