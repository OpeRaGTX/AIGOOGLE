package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.settlement.ChestRole;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * Renders in-world 3D role badges/plaques on tagged settlement chests.
 * Uses native Minecraft Gizmos for crisp visuals and zero FPS overhead.
 * No hover or crosshair text is displayed.
 */
public final class ChestBadgeRenderer {
    private static final Map<BlockPos, String> ROLES = new HashMap<>();

    private ChestBadgeRenderer() {}

    public static void update(Map<BlockPos, String> map) {
        ROLES.clear();
        ROLES.putAll(map);
        System.out.println("ChestBadgeRenderer: updated roles count=" + ROLES.size() + " roles=" + ROLES);
    }

    public static int rolesCount() {
        return ROLES.size();
    }

    public static void render(LevelRenderContext context) {
        if (ROLES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return;

        // Visible only within 5 blocks as requested by user
        double maxDistSq = 5.0 * 5.0;

        for (var entry : ROLES.entrySet()) {
            BlockPos pos = entry.getKey();
            String roleId = entry.getValue();
            if (roleId == null || roleId.isEmpty() || "all".equalsIgnoreCase(roleId)) continue;

            if (player.getEyePosition().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > maxDistSq) continue;
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;

            ChestRole role = ChestRole.byId(roleId);
            int stroke = role.color();
            int fill = (stroke & 0x00FFFFFF) | 0x25000000;

            // Crisp glowing wireframe around chest in role color
            AABB chestBox = new AABB(pos.getX() + 0.05, pos.getY(), pos.getZ() + 0.05,
                                     pos.getX() + 0.95, pos.getY() + 0.89, pos.getZ() + 0.95);
            Gizmos.cuboid(chestBox, GizmoStyle.strokeAndFill(stroke, 2.2f, fill));

            // Floating role icon directly above the chest for 360-degree recognition
            Gizmos.billboardTextOverBlock(role.icon(), pos, 0, stroke, 0.9f);
        }
    }
}
