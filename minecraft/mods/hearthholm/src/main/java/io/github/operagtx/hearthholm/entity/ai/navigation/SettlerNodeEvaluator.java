package io.github.operagtx.hearthholm.entity.ai.navigation;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Wave NAV1: settlers prefer roads. A walkable node whose floor is a road block ({@code #hearthholm:settler_road}:
 * dirt paths, gravel, cobble, bricks, planks) or a well-trodden trail cell keeps the vanilla cost; any other walkable
 * node costs {@link #OFFROAD_MALUS} more, so A* takes a road when it is at most ~50% longer than the straight line.
 * The extra cost is applied as a maximum (never added twice to a cached node), so it is idempotent.
 * Everything else (palisades as fences, gates, closed territory) stays in {@code WalkNodeEvaluatorMixin}.
 */
public class SettlerNodeEvaluator extends WalkNodeEvaluator {
    public static final TagKey<Block> ROAD = TagKey.create(Registries.BLOCK, Hearthholm.id("settler_road"));
    /** Extra A* cost of one off-road step (a road step costs 1.0, an off-road one 1.0 + this). */
    public static final float OFFROAD_MALUS = 0.6f;
    /** Trail heat (wave P1) from which a trodden cell counts as a road. */
    public static final int TRAIL_ROAD_HEAT = 40;

    private final BlockPos.MutableBlockPos floor = new BlockPos.MutableBlockPos();
    private @Nullable Map<BlockPos, Integer> trailHeat;

    @Override
    public void prepare(PathNavigationRegion level, Mob entity) {
        super.prepare(level, entity);
        SettlerEntity settler = entity instanceof SettlerEntity se ? se : (entity.getFirstPassenger() instanceof SettlerEntity rider ? rider : null);
        Settlement st = settler == null ? null : settler.settlement();
        this.trailHeat = st == null || st.trailHeat.isEmpty() ? null : st.trailHeat;
    }

    @Override
    public void done() {
        super.done();
        this.trailHeat = null;
    }

    @Override
    protected @Nullable Node findAcceptedNode(int x, int y, int z, int jumpSize, double nodeHeight, Direction travelDirection, PathType blockPathTypeCurrent) {
        Node node = super.findAcceptedNode(x, y, z, jumpSize, nodeHeight, travelDirection, blockPathTypeCurrent);
        if (node != null && node.costMalus >= 0f && node.costMalus < OFFROAD_MALUS && node.type == PathType.WALKABLE && !isRoad(node.x, node.y, node.z)) {
            node.costMalus = OFFROAD_MALUS;
        }
        return node;
    }

    /** True if the floor under the stand position (x, y, z) is a road block or a trodden trail. */
    public boolean isRoad(int x, int y, int z) {
        floor.set(x, y - 1, z);
        if (currentContext.getBlockState(floor).is(ROAD)) return true;
        if (currentContext.getBlockState(floor.set(x, y, z)).is(ROAD)) return true;   // slabs and paths sit in the stand block
        Map<BlockPos, Integer> heat = trailHeat;
        if (heat == null) return false;
        Integer h = heat.get(floor.set(x, y - 1, z));
        return h != null && h >= TRAIL_ROAD_HEAT;
    }
}
