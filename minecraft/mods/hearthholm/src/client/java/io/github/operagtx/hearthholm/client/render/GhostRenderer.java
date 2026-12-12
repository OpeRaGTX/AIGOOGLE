package io.github.operagtx.hearthholm.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave VIS2: the builder's ghost. Blueprint cells that are not built yet are drawn as the real block models (every face, slab, stair and
 * door in its true shape), translucent and tinted a cool blueprint blue, instead of flat camera-facing pictures.
 * <ul>
 *   <li>the lowest unbuilt layer — the one the builder works on next — is brighter and outlined, the layers above fade with height;</li>
 *   <li>faces between two ghost cubes are skipped, so a wall reads as a wall, not a milky stack of panes;</li>
 *   <li>a soft pulse (about 2 s) and a thin frame around the whole build make the ghost easy to spot.</li>
 * </ul>
 * Cells live for {@link #LIFE} ticks and are renewed by {@code GhostPreview} every 10 ticks: no state to keep in sync with the stake.
 */
public final class GhostRenderer {
    /** Ticks a shown cell stays when it is not renewed. */
    public static final int LIFE = 14;
    /** Blueprint blue the block textures are tinted towards. */
    private static final int BLUE = 0xFF9FD8FF;
    private static final Direction[] FACES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    private record Ghost(BlockState state, float alpha, long until) {}

    private static final Long2ObjectOpenHashMap<Ghost> GHOSTS = new Long2ObjectOpenHashMap<>();
    private static final List<BlockStateModelPart> PARTS = new ArrayList<>();

    private GhostRenderer() {}

    /** Shows (or renews) one ghost cell; {@code alpha > 0} dims it (a build waiting for the council). */
    public static void put(long gameTime, BlockPos pos, BlockState state, float alpha) {
        GHOSTS.put(pos.asLong(), new Ghost(state, alpha, gameTime + LIFE));
    }

    /** Ghost cells alive now (for tests). */
    public static int size() {
        return GHOSTS.size();
    }

    public static void clear() {
        GHOSTS.clear();
    }

    public static void render(SubmitCustomGeometryEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || GHOSTS.isEmpty()) return;
        long now = mc.level.getGameTime();
        GHOSTS.values().removeIf(g -> g.until < now);
        if (GHOSTS.isEmpty()) return;

        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (long k : GHOSTS.keySet()) {
            int x = BlockPos.getX(k), y = BlockPos.getY(k), z = BlockPos.getZ(k);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
            x0 = Math.min(x0, x); x1 = Math.max(x1, x); z0 = Math.min(z0, z); z1 = Math.max(z1, z);
        }
        final int lowest = minY, span = Math.max(1, maxY - minY);
        float t = (mc.level.getGameTime() % 40 + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)) / 40f;
        final float pulse = 0.5f + 0.5f * (float) Math.sin(t * Math.PI * 2);

        Vec3 cam = e.getLevelRenderState().cameraRenderState.pos;
        PoseStack ps = e.getPoseStack();
        var models = mc.getModelManager().getBlockStateModelSet();
        var colors = mc.getBlockColors();
        e.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS), (pose, vc) -> {
            QuadInstance quad = new QuadInstance();
            org.joml.Matrix4f base = new org.joml.Matrix4f(pose.pose());
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (var entry : GHOSTS.long2ObjectEntrySet()) {
                long key = entry.getLongKey();
                Ghost g = entry.getValue();
                int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
                boolean next = y == lowest;
                float a = next ? 0.52f + 0.12f * pulse : 0.40f - 0.18f * (y - lowest) / (float) span;
                if (g.alpha > 0f) a = Math.min(a, g.alpha + 0.1f);
                BlockStateModel model = models.get(g.state);
                PARTS.clear();
                model.collectParts(RandomSource.create(key), PARTS);
                pose.pose().set(base).translate((float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z));   // camera-relative in double: far worlds stay sharp
                for (BlockStateModelPart part : PARTS) {
                    for (Direction d : FACES) {
                        // skip a face hidden by a neighbouring ghost cube (or a real solid block): no milky stacks of panes
                        long nk = m.set(x, y, z).move(d).asLong();
                        Ghost n = GHOSTS.get(nk);
                        if (n != null && n.state.isSolidRender() && g.state.isSolidRender()) continue;
                        if (g.state.isSolidRender() && mc.level.getBlockState(m).isSolidRender()) continue;
                        emit(vc, pose, part.getQuads(d), quad, g.state, colors, a, next);
                    }
                    emit(vc, pose, part.getQuads(null), quad, g.state, colors, a, next);
                }
            }
            pose.pose().set(base);
        });

        // the frame of the whole build and an outline of the layer to build next
        Gizmos.cuboid(new AABB(x0, minY, z0, x1 + 1, maxY + 1, z1 + 1).inflate(0.02), GizmoStyle.stroke(ARGB.color((int) (90 + 60 * pulse), 0x9F, 0xD8, 0xFF), 1.5f));
        Gizmos.cuboid(new AABB(x0, lowest, z0, x1 + 1, lowest + 1, z1 + 1).inflate(0.01), GizmoStyle.stroke(ARGB.color((int) (150 + 90 * pulse), 0xFF, 0xE0, 0x80), 2.0f));
    }

    private static void emit(com.mojang.blaze3d.vertex.VertexConsumer vc, PoseStack.Pose pose, List<BakedQuad> quads, QuadInstance quad, BlockState state,
                             net.minecraft.client.color.block.BlockColors colors, float alpha, boolean next) {
        for (BakedQuad q : quads) {
            int tint = -1;
            int ti = q.materialInfo().tintIndex();
            if (ti >= 0) {
                BlockTintSource src = colors.getTintSource(state, ti);
                if (src != null) tint = 0xFF000000 | src.color(state);
            }
            int c = ARGB.multiply(tint, next ? 0xFFDDF2FF : BLUE);   // the next layer keeps more of its own colours
            quad.setColor(ARGB.color(Math.round(alpha * 255), ARGB.red(c), ARGB.green(c), ARGB.blue(c)));
            vc.putBakedQuad(pose, q, quad);
        }
    }
}
