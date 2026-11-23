package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders floating 3D epitaph inscriptions and subtle golden aura rims above Memorial Stones
 * so every fallen resident's monument is immediately recognizable in the world.
 */
public final class MemorialRenderer {
    private static final Map<BlockPos, Payloads.MemorialMarker> MARKERS = new ConcurrentHashMap<>();

    private MemorialRenderer() {}

    public static void update(java.util.List<Payloads.MemorialMarker> list) {
        MARKERS.clear();
        for (Payloads.MemorialMarker m : list) {
            MARKERS.put(m.pos(), m);
        }
    }

    public static void clear() {
        MARKERS.clear();
    }

    public static int count() {
        return MARKERS.size();
    }

    public static @org.jetbrains.annotations.Nullable Payloads.MemorialMarker get(BlockPos pos) {
        return MARKERS.get(pos);
    }
}
