package io.github.operagtx.hearthholm.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side MineColonies-style placement controller for the Construction Hammer (Молот стройки):
 * - {@link State#PREVIEWING}: live 3D ghost + golden wireframe follows the player's cursor as they walk around.
 * - 1st Right-Click -> {@link State#NUDGING}: locks the ghost in place; Arrow keys (↑ ↓ ← →) nudge +/- 1 block
 *   horizontally, PgUp/PgDn adjust Y height, R rotates 90°, Escape cancels.
 * - 2nd Right-Click -> confirms and sends {@link Payloads.EnqueueBuild} to add the building to the Build Queue (max 3).
 * - Also renders synced 3D ghosts + outlines for all buildings currently queued in the settlement!
 */
public final class HammerPlacement {
    public enum State { IDLE, PREVIEWING, NUDGING }

    private static State state = State.IDLE;
    private static @Nullable Identifier selectedBlueprint;
    private static @Nullable BlockPos anchorPos;
    private static Direction facing = Direction.SOUTH;
    private static final List<Payloads.QueuedGhost> queuedGhosts = new ArrayList<>();
    /** Last ghost count spawned for the active hammer preview (readable by tests). */
    public static int lastHammerGhosts;
    /** Last ghost count spawned for waiting council proposals (readable by tests). */
    public static int lastCouncilGhosts;

    // Edge-triggered key states so one press = exactly 1 block nudge or 1 rotation
    private static boolean prevUp, prevDown, prevLeft, prevRight, prevPgUp, prevPgDn, prevR;

    private HammerPlacement() {}

    public static State state() { return state; }
    public static @Nullable Identifier selectedBlueprint() { return selectedBlueprint; }
    public static @Nullable BlockPos anchor() { return anchorPos; }
    public static Direction facing() { return facing; }
    public static List<Payloads.QueuedGhost> queuedGhosts() { return List.copyOf(queuedGhosts); }

    public static void updateQueuedGhosts(List<Payloads.QueuedGhost> ghosts) {
        queuedGhosts.clear();
        queuedGhosts.addAll(ghosts);
    }

    public static void reset() {
        state = State.IDLE;
        selectedBlueprint = null;
        anchorPos = null;
        queuedGhosts.clear();
        lastHammerGhosts = 0;
    }

    /** Called from ConstructionScreen when the player picks a blueprint to place with the hammer. */
    public static void startPreview(Identifier blueprintId) {
        selectedBlueprint = blueprintId;
        state = State.PREVIEWING;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            facing = mc.player.getDirection();
            if (!facing.getAxis().isHorizontal()) facing = Direction.SOUTH;
            anchorPos = computeAimAnchor(mc);
            Blueprint bp = BlueprintLibrary.get(blueprintId);
            if (bp != null) {
                mc.player.sendOverlayMessage(Component.translatable("message.hearthholm.hammer_previewing", bp.label())
                        .withStyle(ChatFormatting.GOLD));
            }
        }
    }

    /** Explicitly locks the ghost at a given position & facing (used by both RMB and automated tests). */
    public static void lockAt(BlockPos pos, Direction dir) {
        if (selectedBlueprint == null) return;
        anchorPos = pos.immutable();
        facing = dir.getAxis().isHorizontal() ? dir : Direction.SOUTH;
        state = State.NUDGING;
    }

    /** Moves the locked ghost by 1 block in {@code dir}. */
    public static void nudge(Direction dir) {
        if (state != State.NUDGING || anchorPos == null) return;
        anchorPos = anchorPos.relative(dir);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.35f, 1.4f);
            mc.player.sendOverlayMessage(Component.translatable("message.hearthholm.hammer_nudging_coords",
                    anchorPos.getX(), anchorPos.getY(), anchorPos.getZ()).withStyle(ChatFormatting.AQUA));
        }
    }

    /** Rotates the ghost 90° clockwise. */
    public static void rotate() {
        if (state == State.IDLE) return;
        facing = facing.getClockWise();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.45f, 1.15f);
        }
    }

    /** Cancels active placement mode. */
    public static void cancel() {
        state = State.IDLE;
        anchorPos = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendOverlayMessage(Component.translatable("message.hearthholm.hammer_cancelled").withStyle(ChatFormatting.GRAY));
        }
    }

    /** Confirms the locked ghost and sends {@link Payloads.EnqueueBuild} to the server. */
    public static boolean confirm() {
        if (state != State.NUDGING || selectedBlueprint == null || anchorPos == null) return false;
        ClientPlayNetworking.send(new Payloads.EnqueueBuild(selectedBlueprint, anchorPos, facing.get2DDataValue()));
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f);
        }
        state = State.IDLE;
        anchorPos = null;
        return true;
    }

    /** Wired to {@link io.github.operagtx.hearthholm.item.ConstructionHammerItem#CLIENT_RIGHT_CLICK}. */
    public static void onRightClick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        if (state == State.IDLE || selectedBlueprint == null) {
            // No blueprint chosen yet: open the Construction Menu on the Blueprints tab!
            ClientPlayNetworking.send(new Payloads.OpenConstructionRequest(false, null));
            return;
        }
        if (state == State.PREVIEWING) {
            BlockPos pos = computeAimAnchor(mc);
            if (pos == null) pos = player.blockPosition();
            lockAt(pos, facing);
            player.playSound(SoundEvents.WOODEN_BUTTON_CLICK_ON, 0.7f, 1.1f);
            player.sendOverlayMessage(Component.translatable("message.hearthholm.hammer_locked").withStyle(ChatFormatting.AQUA));
            return;
        }
        if (state == State.NUDGING) {
            confirm();
        }
    }

    private static boolean holdingHammer(LocalPlayer p) {
        return p.getMainHandItem().is(ModItems.CONSTRUCTION_HAMMER) || p.getOffhandItem().is(ModItems.CONSTRUCTION_HAMMER);
    }

    private static @Nullable BlockPos computeAimAnchor(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return null;
        HitResult hit = p.pick(16.0, 0.0f, false);
        if (hit instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
            return bhr.getBlockPos().above();
        }
        return p.blockPosition().relative(p.getDirection(), 4);
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return;

        boolean holding = holdingHammer(player);

        // Poll keyboard arrow keys & R when holding Hammer with no screen open
        if (holding && mc.gui.screen() == null && state != State.IDLE) {
            boolean up = InputConstants.isKeyDown(InputConstants.KEY_UP);
            boolean down = InputConstants.isKeyDown(InputConstants.KEY_DOWN);
            boolean left = InputConstants.isKeyDown(InputConstants.KEY_LEFT);
            boolean right = InputConstants.isKeyDown(InputConstants.KEY_RIGHT);
            boolean pgUp = InputConstants.isKeyDown(InputConstants.KEY_PAGEUP);
            boolean pgDn = InputConstants.isKeyDown(InputConstants.KEY_PAGEDOWN);
            boolean rKey = InputConstants.isKeyDown(InputConstants.KEY_R);

            if (rKey && !prevR) rotate();

            if (state == State.NUDGING) {
                Direction fwd = player.getDirection();
                if (!fwd.getAxis().isHorizontal()) fwd = Direction.SOUTH;
                if (up && !prevUp) nudge(fwd);
                if (down && !prevDown) nudge(fwd.getOpposite());
                if (left && !prevLeft) nudge(fwd.getCounterClockWise());
                if (right && !prevRight) nudge(fwd.getClockWise());
                if (pgUp && !prevPgUp) nudge(Direction.UP);
                if (pgDn && !prevPgDn) nudge(Direction.DOWN);
            }

            prevUp = up; prevDown = down; prevLeft = left; prevRight = right;
            prevPgUp = pgUp; prevPgDn = pgDn; prevR = rKey;
        } else {
            prevUp = prevDown = prevLeft = prevRight = prevPgUp = prevPgDn = prevR = false;
        }

        // Update live aiming anchor while PREVIEWING
        if (holding && state == State.PREVIEWING && selectedBlueprint != null) {
            anchorPos = computeAimAnchor(mc);
        }

        // Refresh 3D ghost block particles every 10 ticks
        if (level.getGameTime() % 10 != 0) return;

        if (holding && state != State.IDLE && selectedBlueprint != null && anchorPos != null) {
            Blueprint bp = BlueprintLibrary.get(selectedBlueprint);
            if (bp != null) {
                lastHammerGhosts = GhostPreview.showBlueprint(level, player, bp, anchorPos, facing);
                // Keep subtle actionbar reminder visible while placing
                if (mc.gui.screen() == null && level.getGameTime() % 30 == 0) {
                    if (state == State.PREVIEWING) {
                        player.sendOverlayMessage(Component.translatable("message.hearthholm.hammer_previewing", bp.label())
                                .withStyle(ChatFormatting.GOLD));
                    } else {
                        player.sendOverlayMessage(Component.translatable("message.hearthholm.hammer_locked")
                                .withStyle(ChatFormatting.AQUA));
                    }
                }
            }
        }

        // Also show 3D ghost blocks for queued buildings when holding the Hammer, or paler ghosts for waiting council plans always
        int councilShown = 0;
        if (!queuedGhosts.isEmpty()) {
            for (Payloads.QueuedGhost g : queuedGhosts) {
                boolean councilWaiting = g.council() && !g.active();
                if (!holding && !councilWaiting) continue;
                if (player.distanceToSqr(g.origin().getX() + 0.5, g.origin().getY(), g.origin().getZ() + 0.5) > GhostPreview.RANGE * GhostPreview.RANGE) {
                    continue;
                }
                Blueprint bp = BlueprintLibrary.get(g.blueprintId());
                if (bp != null) {
                    Direction dir = Direction.from2DDataValue(g.facing());
                    int shown = GhostPreview.showBlueprint(level, player, bp, g.origin(), dir, councilWaiting ? 0.15f : 0f);
                    if (councilWaiting) councilShown += shown;
                }
            }
        }
        lastCouncilGhosts = councilShown;
    }

    /** Crisp glowing GPU wireframe bounding boxes rendered via LevelRenderEvents.BEFORE_GIZMOS. */
    public static void render(LevelRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return;
        boolean holding = holdingHammer(player);

        // 1. Active Hammer placement box (Gold = aiming/previewing, Bright Cyan-Emerald = locked & nudging)
        if (holding && state != State.IDLE && selectedBlueprint != null && anchorPos != null) {
            Blueprint bp = BlueprintLibrary.get(selectedBlueprint);
            if (bp != null) {
                AABB box = bp.worldBox(anchorPos, facing).inflate(0.02);
                GizmoStyle style = (state == State.NUDGING)
                        ? GizmoStyle.strokeAndFill(0xFF40F2D0, 3.0f, 0x2000E5B0)
                        : GizmoStyle.strokeAndFill(0xFFFFD54F, 2.5f, 0x18FFB300);
                Gizmos.cuboid(box, style);
            }
        }

        // 2. Queued buildings outlines (Green = active building, Gray = paused, Pale Sky-Blue = waiting council proposal)
        for (Payloads.QueuedGhost g : queuedGhosts) {
            boolean councilWaiting = g.council() && !g.active();
            if (!holding && !councilWaiting) continue;
            if (player.distanceToSqr(g.origin().getX() + 0.5, g.origin().getY(), g.origin().getZ() + 0.5) > 64 * 64) continue;
            Blueprint bp = BlueprintLibrary.get(g.blueprintId());
            if (bp == null) continue;
            Direction dir = Direction.from2DDataValue(g.facing());
            AABB box = bp.worldBox(g.origin(), dir).inflate(0.01);
            GizmoStyle style = g.active()
                    ? GizmoStyle.strokeAndFill(0xFF8FD46B, 2.0f, 0x146FE04A)
                    : councilWaiting
                            ? GizmoStyle.strokeAndFill(0x66A8E0FF, 1.5f, 0x0C88D0FF)
                            : GizmoStyle.stroke(0xAA999999, 1.5f);
            Gizmos.cuboid(box, style);
        }
    }
}
