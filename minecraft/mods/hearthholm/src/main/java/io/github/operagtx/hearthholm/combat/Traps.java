package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.block.IronTrapBlock;
import io.github.operagtx.hearthholm.block.IronTrapBlockEntity;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.TerritoryMask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R6: iron traps of the guards. Which traps are loaded, where hostile mobs walk inside each town (a heat map the guards
 * fill on their rounds), the best free spot for the next trap, and the smith's standing order for traps.
 */
public final class Traps {
    private static final Map<ResourceKey<Level>, Set<BlockPos>> LOADED = new HashMap<>();
    /** settlement id -> 2x2 cell -> {sightings, x, y, z of the last sighting}. Kept in memory: the guards re-learn it after a restart. */
    private static final Map<UUID, Map<Long, int[]>> HEAT = new HashMap<>();

    private Traps() {}

    public static Item item() { return ModBlocks.IRON_TRAP.asItem(); }

    public static void track(ServerLevel level, BlockPos pos) {
        LOADED.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(pos.immutable());
    }

    public static void untrack(ServerLevel level, BlockPos pos) {
        Set<BlockPos> s = LOADED.get(level.dimension());
        if (s != null) s.remove(pos);
    }

    public static void reset() {
        LOADED.clear();
        HEAT.clear();
    }

    /** Loaded traps inside the town. */
    public static List<BlockPos> of(ServerLevel level, Settlement st) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : LOADED.getOrDefault(level.dimension(), Set.of())) {
            if (st.contains(level.dimension(), p) && level.getBlockState(p).getBlock() instanceof IronTrapBlock) out.add(p);
        }
        return out;
    }

    /** A guard's look around: every hostile mob inside the town marks the ground it stands on. */
    public static void sample(ServerLevel level, Settlement st, BlockPos around, int radius) {
        Map<Long, int[]> heat = HEAT.computeIfAbsent(st.id, k -> new HashMap<>());
        for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(around).inflate(radius, 12, radius), e -> e instanceof Enemy && e.isAlive() && e.onGround())) {
            BlockPos p = m.blockPosition();
            if (!st.contains(level.dimension(), p) || TerritoryMask.closed(st, p)) continue;
            long key = (((long) (p.getX() >> 1)) << 32) ^ ((p.getZ() >> 1) & 0xffffffffL);
            int[] cell = heat.computeIfAbsent(key, k -> new int[4]);
            cell[0]++;
            cell[1] = p.getX();
            cell[2] = p.getY();
            cell[3] = p.getZ();
        }
    }

    /** Test hook: marks {@code n} sightings at {@code p}. */
    public static void markHeat(Settlement st, BlockPos p, int n) {
        Map<Long, int[]> heat = HEAT.computeIfAbsent(st.id, k -> new HashMap<>());
        long key = (((long) (p.getX() >> 1)) << 32) ^ ((p.getZ() >> 1) & 0xffffffffL);
        int[] cell = heat.computeIfAbsent(key, k -> new int[4]);
        cell[0] += n;
        cell[1] = p.getX();
        cell[2] = p.getY();
        cell[3] = p.getZ();
    }

    /** Ground where a trap may lie: open, on a sturdy floor, not on farmland, not in a doorway, inside the open town. */
    public static boolean canSet(ServerLevel level, Settlement st, BlockPos p) {
        if (!st.contains(level.dimension(), p) || TerritoryMask.closed(st, p)) return false;
        BlockState here = level.getBlockState(p);
        if (!(here.isAir() || here.canBeReplaced()) || !here.getFluidState().isEmpty()) return false;
        if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) return false;
        BlockState floor = level.getBlockState(p.below());
        if (!floor.isFaceSturdy(level, p.below(), Direction.UP) || floor.getBlock() instanceof FarmlandBlock || level.getBlockEntity(p.below()) != null) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(p.relative(d)).getBlock() instanceof DoorBlock) return false;
        }
        return true;
    }

    /** The busiest ground (enough sightings) without a trap within 4 blocks, or null. */
    public static @Nullable BlockPos bestSpot(ServerLevel level, Settlement st, List<BlockPos> traps) {
        Map<Long, int[]> heat = HEAT.get(st.id);
        if (heat == null) return null;
        List<int[]> cells = new ArrayList<>(heat.values());
        cells.sort((a, b) -> b[0] - a[0]);
        for (int[] c : cells) {
            if (c[0] < Balance.GUARD_TRAP_MIN_HEAT) break;
            BlockPos p = new BlockPos(c[1], c[2], c[3]);
            boolean near = false;
            for (BlockPos t : traps) if (t.distSqr(p) < 16) { near = true; break; }
            if (!near && canSet(level, st, p)) return p;
        }
        return null;
    }

    private static int heatNear(Settlement st, BlockPos p) {
        Map<Long, int[]> heat = HEAT.get(st.id);
        if (heat == null) return 0;
        int n = 0;
        for (int[] c : heat.values()) if ((c[1] - p.getX()) * (c[1] - p.getX()) + (c[3] - p.getZ()) * (c[3] - p.getZ()) <= 9) n += c[0];
        return n;
    }

    /** A set trap that has caught nothing for days while a much busier free spot waits: the guard moves it. */
    public static @Nullable BlockPos stale(ServerLevel level, Settlement st, List<BlockPos> traps) {
        long today = SettlementService.day(level);
        BlockPos better = bestSpot(level, st, traps);
        if (better == null) return null;
        int betterHeat = heatNear(st, better);
        for (BlockPos t : traps) {
            if (!(level.getBlockEntity(t) instanceof IronTrapBlockEntity be) || !level.getBlockState(t).getValue(IronTrapBlock.SET)) continue;
            long since = Math.max(be.placedDay(), be.lastCatchDay());
            if (since >= 0 && today - since >= Balance.GUARD_TRAP_MOVE_DAYS && betterHeat >= 2 * Math.max(1, heatNear(st, t))) return t;
        }
        return null;
    }

    /** The smith keeps traps in stock while a guard lives in town: enough for the full set plus a spare or two. */
    public static @Nullable Settlement.Order standingOrder(ServerLevel level, Settlement st, Map<Item, Integer> stock) {
        boolean guard = st.residents.stream().anyMatch(r -> r.profession.equals(Professions.GUARD.id()));
        if (!guard) return null;
        int placed = of(level, st).size();
        int target = Math.max(0, Balance.GUARD_TRAPS_MAX + Balance.TRAP_SPARE - placed);
        target = Math.min(target, Balance.GUARD_TRAPS_MAX);
        if (stock.getOrDefault(item(), 0) >= target) return null;
        return new Settlement.Order(item(), target);
    }
}
