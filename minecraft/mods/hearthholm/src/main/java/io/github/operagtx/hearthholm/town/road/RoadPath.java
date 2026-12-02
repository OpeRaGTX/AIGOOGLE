package io.github.operagtx.hearthholm.town.road;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.spare.PaveTrails;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave T3: Lays {@link Blocks#DIRT_PATH} straight from the town hall toward each linked town up to the
 * territory edge. Works independently of {@code paveTrails}; performed by Masons in spare time or by Builders
 * when no Mason lives in town.
 */
public final class RoadPath {
    private static final Map<UUID, Set<Long>> DONE_COLUMNS = new HashMap<>();

    private RoadPath() {}

    public static void reset() {
        DONE_COLUMNS.clear();
    }

    public static void invalidate(UUID settlementId) {
        DONE_COLUMNS.remove(settlementId);
    }

    public static boolean hasMason(Settlement st) {
        for (ResidentRecord r : st.residents) {
            if (!r.isAway() && r.profession.equals(Professions.MASON.id())) return true;
        }
        return false;
    }

    public static @Nullable Task next(SettlerEntity worker) {
        Settlement st = worker.settlement();
        if (st == null || st.roads.isEmpty() || !(worker.level() instanceof ServerLevel level)) return null;

        SettlementManager mgr = SettlementManager.get(level.getServer());
        Set<Long> done = DONE_COLUMNS.computeIfAbsent(st.id, k -> new HashSet<>());
        List<BlockPos> batch = new ArrayList<>();
        int maxRadius = st.radius();

        for (RoadLink link : st.roads) {
            Settlement other = mgr.byId(link.other());
            if (other == null || !other.dimension.equals(st.dimension)) continue;

            List<long[]> cols = lineColumns(st.center, other.center, maxRadius, Balance.ROAD_PATH_WIDTH);
            for (long[] xz : cols) {
                if (batch.size() >= Balance.ROAD_PATH_BLOCKS_PER_TASK) break;
                int x = (int) xz[0];
                int z = (int) xz[1];
                long packed = packXZ(x, z);
                if (done.contains(packed)) continue;
                BlockPos probe = new BlockPos(x, st.center.getY(), z);
                if (!level.isLoaded(probe)) continue;

                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockPos pos = new BlockPos(x, y, z);
                if (level.getBlockState(pos).is(Blocks.DIRT_PATH)) {
                    done.add(packed);
                    continue;
                }
                if (canLay(level, st, pos)) {
                    batch.add(pos);
                } else {
                    done.add(packed);
                }
            }
            if (batch.size() >= Balance.ROAD_PATH_BLOCKS_PER_TASK) break;
        }

        if (batch.isEmpty()) return null;
        return new LayRoadTask(batch);
    }

    public static List<long[]> lineColumns(BlockPos from, BlockPos to, int maxRadius, int width) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double len = Math.hypot(dx, dz);
        if (len < 1.0) return List.of();

        double ux = dx / len;
        double uz = dz / len;
        double px = -uz;
        double pz = ux;
        int endStep = Math.min((int) Math.floor(len), maxRadius);
        int maxR2 = maxRadius * maxRadius;

        Set<Long> seen = new LinkedHashSet<>();
        List<long[]> out = new ArrayList<>();
        int wCount = Math.max(1, width);
        double half = (wCount - 1) * 0.5;

        for (double dist = 1.0; dist <= endStep; dist += 0.5) {
            for (int w = 0; w < wCount; w++) {
                double lat = w - half;
                int x = (int) Math.round(from.getX() + ux * dist + px * lat);
                int z = (int) Math.round(from.getZ() + uz * dist + pz * lat);
                int rdx = x - from.getX(), rdz = z - from.getZ();
                if (rdx * rdx + rdz * rdz > maxR2) continue;
                long key = packXZ(x, z);
                if (seen.add(key)) {
                    out.add(new long[]{x, z});
                }
            }
        }
        return out;
    }

    public static boolean canLay(ServerLevel level, Settlement st, BlockPos pos) {
        if (TerritoryMask.closed(st, pos)) return false;
        if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) return false;
        if (!PaveTrails.canPave(level, st, pos)) return false;
        return !insideBuildingOrPlot(level, st, pos);
    }

    private static boolean insideBuildingOrPlot(ServerLevel level, Settlement st, BlockPos pos) {
        double px = pos.getX() + 0.5, py = pos.getY() + 0.5, pz = pos.getZ() + 0.5;
        for (BuiltStructure bs : st.builtStructures) {
            AABB box = bs.worldBox();
            if (box != null && inXZ(box, px, pz) && py >= box.minY - 2 && py <= box.maxY + 2) return true;
        }
        for (BuildProject proj : st.buildQueue) {
            Blueprint bp = proj.blueprint();
            if (bp == null) continue;
            AABB box = bp.worldBox(proj.origin, proj.facing);
            if (inXZ(box, px, pz)) return true;
        }
        for (BuildingRecord b : st.buildings) {
            if (Math.abs(pos.getY() - b.anchor().getY()) > 4) continue;
            int minX = b.anchor().getX(), maxX = minX, minZ = b.anchor().getZ(), maxZ = minZ;
            for (BlockPos p : b.beds()) {
                minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
                minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
            }
            for (BlockPos p : b.containers()) {
                minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
                minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
            }
            for (BlockPos p : b.stations()) {
                minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
                minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
            }
            for (BlockPos p : b.cradles()) {
                minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
                minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
            }
            boolean hasInterior = !b.beds().isEmpty() || !b.containers().isEmpty()
                    || !b.stations().isEmpty() || !b.cradles().isEmpty();
            int pad = hasInterior ? 1 : Math.max(1, Math.min(4, (int) Math.floor(Math.sqrt(Math.max(1, b.size())) / 2.0)));
            if (pos.getX() >= minX - pad && pos.getX() <= maxX + pad
                    && pos.getZ() >= minZ - pad && pos.getZ() <= maxZ + pad) {
                return true;
            }
            if (!level.canSeeSky(pos.above()) && pos.distManhattan(b.anchor()) <= 16) return true;
        }
        return false;
    }

    private static boolean inXZ(AABB box, double x, double z) {
        return x >= box.minX && x <= box.maxX && z >= box.minZ && z <= box.maxZ;
    }

    private static long packXZ(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xffffffffL);
    }

    private static final class LayRoadTask implements Task {
        private final List<BlockPos> targets;
        private int idx;
        private @Nullable MoveTo walk;
        private int ticks;

        LayRoadTask(List<BlockPos> targets) {
            this.targets = List.copyOf(targets);
            this.walk = MoveTo.block(targets.getFirst().above(), 2.8);
        }

        @Override
        public Status tick(SettlerEntity s) {
            Settlement st = s.settlement();
            if (st == null || st.roads.isEmpty() || !(s.level() instanceof ServerLevel level)) return Status.FAILED;
            if (idx >= targets.size()) return Status.DONE;
            s.setStatus(Component.translatable("status.hearthholm.laying_road"));

            BlockPos target = targets.get(idx);
            if (walk != null) {
                Status move = walk.tick(s);
                if (move != Status.DONE) return move;
                walk = null;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(Vec3.atCenterOf(target));

            Set<Long> done = DONE_COLUMNS.computeIfAbsent(st.id, k -> new HashSet<>());
            if (!canLay(level, st, target)) {
                done.add(packXZ(target.getX(), target.getZ()));
                return advance();
            }
            if (++ticks % 4 == 1) {
                s.swingArm(InteractionHand.MAIN_HAND);
                level.playSound(null, target, SoundEvents.SHOVEL_FLATTEN.value(), SoundSource.BLOCKS, 0.7f, 1.0f);
            }
            if (ticks < 8) return Status.RUNNING;

            BlockState old = level.getBlockState(target);
            if (!level.getBlockState(target.above()).isAir()) level.destroyBlock(target.above(), false);
            level.setBlock(target, Blocks.DIRT_PATH.defaultBlockState(), 3);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, old),
                    target.getX() + 0.5, target.getY() + 1.0, target.getZ() + 0.5, 6, 0.25, 0.05, 0.25, 0.02);
            done.add(packXZ(target.getX(), target.getZ()));
            st.count("paved_trails", 1);
            s.gainXp(1);
            SettlementService.markDirty(s);
            return advance();
        }

        private Status advance() {
            idx++;
            ticks = 0;
            if (idx >= targets.size()) return Status.DONE;
            walk = MoveTo.block(targets.get(idx).above(), 2.8);
            return Status.RUNNING;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (walk != null) walk.stop(s);
        }
    }
}
