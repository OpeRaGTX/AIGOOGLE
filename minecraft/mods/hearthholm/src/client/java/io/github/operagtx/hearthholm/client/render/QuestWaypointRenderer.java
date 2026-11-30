package io.github.operagtx.hearthholm.client.render;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Renders glowing waypoint marker and beacon pillar in the world when a story quest has an active objective.
 */
public final class QuestWaypointRenderer {
    private static @Nullable String activeQuestId = null;
    private static @Nullable BlockPos waypointPos = null;
    private static Component waypointLabel = Component.empty();

    private QuestWaypointRenderer() {}

    public static void update(@Nullable String questId, @Nullable BlockPos pos, Component label) {
        if (pos == null && questId != null && activeQuestId != null && !activeQuestId.equals(questId)) return;
        activeQuestId = questId;
        waypointPos = pos;
        waypointLabel = label;
    }

    public static @Nullable BlockPos currentWaypoint() {
        return waypointPos;
    }

    public static Component currentLabel() {
        return waypointLabel;
    }

    public static void render(LevelRenderContext context) {
        if (waypointPos == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        BlockPos pos = waypointPos;

        // Tall glowing beacon beam rising up 64 blocks
        AABB beam = new AABB(pos.getX() + 0.1, pos.getY() - 5, pos.getZ() + 0.1,
                             pos.getX() + 0.9, pos.getY() + 60, pos.getZ() + 0.9);
        Gizmos.cuboid(beam, GizmoStyle.strokeAndFill(0xFFFF9900, 3.0f, 0x40FF7700));

        // Highlight cuboid around tree zone
        AABB area = new AABB(pos.getX() - 3.2, pos.getY() - 5, pos.getZ() - 3.2,
                             pos.getX() + 4.2, pos.getY() + 7.0, pos.getZ() + 4.2);
        Gizmos.cuboid(area, GizmoStyle.stroke(0xFFFF4400, 2.5f));

        // Floating label
        int dist = (int) Math.sqrt(mc.player.blockPosition().distSqr(pos));
        String text = "⚔ " + waypointLabel.getString() + " [" + dist + "m]";
        TextGizmo.Style style = TextGizmo.Style.forColorAndCentered(0xFFFFD35A).withScale(1.3f);
        Gizmos.billboardText(text, Vec3.atCenterOf(pos.above(3)), style);
    }
}
