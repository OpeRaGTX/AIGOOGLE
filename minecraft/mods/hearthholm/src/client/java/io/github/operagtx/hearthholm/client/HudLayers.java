package io.github.operagtx.hearthholm.client;

import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;

import java.util.ArrayList;
import java.util.List;

/** HUD layers of the mod, collected at start-up and handed to NeoForge in {@link RegisterGuiLayersEvent}. */
public final class HudLayers {
    private record Pending(Identifier after, Identifier id, GuiLayer layer) {}
    private static final List<Pending> PENDING = new ArrayList<>();

    private HudLayers() {}

    /** Draws {@code layer} right above the vanilla layer {@code after} (see {@code VanillaGuiLayers}). */
    public static void attachAfter(Identifier after, Identifier id, GuiLayer layer) {
        PENDING.add(new Pending(after, id, layer));
    }

    /** Whether the mod declares a HUD layer with this id. */
    public static boolean has(Identifier id) {
        return PENDING.stream().anyMatch(p -> p.id().equals(id));
    }

    static void onRegisterLayers(RegisterGuiLayersEvent event) {
        // vanilla layers carry a "HUD visible" condition; ours get none from NeoForge, so F1 must hide them here
        for (Pending p : PENDING) event.registerAbove(p.after(), p.id(), (g, t) -> {
            if (!net.minecraft.client.Minecraft.getInstance().gui.hud.isHidden()) p.layer().render(g, t);
        });
    }
}
