package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.registry.ModItems;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Client visual preview for Foreman's Hardhat (Каска прораба):
 * Uses Minecraft's native Gizmo GPU rendering (LevelRenderEvents.BEFORE_GIZMOS)
 * for crisp glowing wireframes and zero FPS impact.
 *
 * - In BOX mode:
 *     - If no corner selected: crisp glowing white box outline on targeted block.
 *     - If 1st corner selected: glowing cyan 3D bounding box spanning corner 1 to targeted block,
 *       with subtle inner wireframe for solid blocks inside the volume.
 * - In SINGLE mode:
 *     - Glowing gold box outline on targeted block.
 * - Active queued tasks:
 *     - Glowing amber box outlines for all designated blocks in the area.
 */
public final class ForemanPreview {
    private static int clientMode = 0; // 0 = BOX, 1 = SINGLE
    private static BlockPos clientFirstCorner = null;
    private static final Set<BlockPos> clientTasks = new HashSet<>();

    private ForemanPreview() {}

    public static void update(int mode, BlockPos firstCorner, List<BlockPos> tasks) {
        clientMode = mode;
        clientFirstCorner = firstCorner;
        clientTasks.clear();
        clientTasks.addAll(tasks);
    }

    public static void render(SubmitCustomGeometryEvent context) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return;

        ItemStack main = player.getMainHandItem();
        ItemStack off = player.getOffhandItem();
        boolean holding = (main.is(ModItems.FOREMAN_HARDHAT) || off.is(ModItems.FOREMAN_HARDHAT));
        if (!holding) return;

        HitResult hit = mc.hitResult;
        BlockPos lookingAt = (hit instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) ? bhr.getBlockPos() : null;

        if (clientMode == 0) { // BOX mode
            if (clientFirstCorner == null) {
                // Step 1: Target block highlight (ПКМ — выбрать блок)
                if (lookingAt != null) {
                    AABB box = new AABB(lookingAt).inflate(0.002);
                    Gizmos.cuboid(box, GizmoStyle.strokeAndFill(0xFFFFFFFF, 2.5f, 0x18FFFFFF));
                }
            } else {
                // Step 2: Confirmation box (ПКМ — подтвердить выделение)
                BlockPos p2 = (lookingAt != null) ? lookingAt : clientFirstCorner;
                AABB box = AABB.encapsulatingFullBlocks(clientFirstCorner, p2).inflate(0.002);
                // Outer glowing cyan frame with translucent blue fill
                Gizmos.cuboid(box, GizmoStyle.strokeAndFill(0xFF80D8FF, 3.0f, 0x2200B0FF));

                // Draw inner block grid for solid blocks if volume is reasonable (up to 1500 blocks)
                int xSpan = Math.abs(clientFirstCorner.getX() - p2.getX()) + 1;
                int ySpan = Math.abs(clientFirstCorner.getY() - p2.getY()) + 1;
                int zSpan = Math.abs(clientFirstCorner.getZ() - p2.getZ()) + 1;
                int volume = xSpan * ySpan * zSpan;

                if (volume <= 1500) {
                    int minX = Math.min(clientFirstCorner.getX(), p2.getX());
                    int maxX = Math.max(clientFirstCorner.getX(), p2.getX());
                    int minY = Math.min(clientFirstCorner.getY(), p2.getY());
                    int maxY = Math.max(clientFirstCorner.getY(), p2.getY());
                    int minZ = Math.min(clientFirstCorner.getZ(), p2.getZ());
                    int maxZ = Math.max(clientFirstCorner.getZ(), p2.getZ());

                    GizmoStyle innerStyle = GizmoStyle.stroke(0x6680D8FF, 1.2f);
                    for (BlockPos p : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
                        BlockState state = level.getBlockState(p);
                        if (!state.isAir() && state.getDestroySpeed(level, p) >= 0) {
                            Gizmos.cuboid(new AABB(p).inflate(0.001), innerStyle);
                        }
                    }
                }
            }
        } else { // SINGLE mode
            if (lookingAt != null) {
                AABB box = new AABB(lookingAt).inflate(0.002);
                Gizmos.cuboid(box, GizmoStyle.strokeAndFill(0xFFFFD54F, 2.5f, 0x20FFD54F));
            }
        }

        // Active queued tasks for miners (amber/gold glowing boxes)
        if (!clientTasks.isEmpty()) {
            GizmoStyle taskStyle = GizmoStyle.strokeAndFill(0xFFFFB74D, 2.0f, 0x28FF9800);
            for (BlockPos p : clientTasks) {
                if (level.getBlockState(p).isAir()) continue;
                if (player.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) <= 64 * 64) {
                    Gizmos.cuboid(new AABB(p).inflate(0.002), taskStyle);
                }
            }
        }
    }
}
