package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pollination ecology: active beehives inside a settlement's Apiary work sites accelerate the growth
 * of nearby wheat and vegetable crops (carrots, potatoes, beetroots, etc.) on neighbouring farmland.
 */
public final class ApiaryEcology {
    public static final int POLLINATION_RADIUS = 14;
    public static final int CROPS_PER_HIVE_PULSE = 3;

    private ApiaryEcology() {}

    /** Periodic settlement tick (called every ~100 ticks from {@link SettlementEvents}). */
    public static void tick(ServerLevel level, Settlement s) {
        for (Settlement.SiteRecord site : s.sites) {
            if (!WorkSiteTypes.APIARY_ID.equals(site.type())) continue;
            if (!level.isLoaded(site.pos())) continue;
            if (!(level.getBlockEntity(site.pos()) instanceof WorkSiteBlockEntity w)) continue;

            boolean hasCustomZone = w.hasZone() && !w.zone().isEmpty();
            AABB zb = hasCustomZone
                    ? w.zone().bounds(w.getBlockPos().getY() - 6, w.getBlockPos().getY() + 8)
                    : new AABB(w.getBlockPos()).inflate(16, 6, 16);
            if (zb == null) continue;

            boolean anyBeesInZone = !level.getEntitiesOfClass(Bee.class, zb.inflate(6), Bee::isAlive).isEmpty();
            int minX = (int) Math.floor(zb.minX), maxX = (int) Math.floor(zb.maxX);
            int minY = Math.max(level.getMinY(), w.getBlockPos().getY() - 6);
            int maxY = Math.min(level.getMaxY() - 1, w.getBlockPos().getY() + 8);
            int minZ = (int) Math.floor(zb.minZ), maxZ = (int) Math.floor(zb.maxZ);

            int hivesProcessed = 0;
            for (BlockPos p : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
                if (hasCustomZone && !w.zone().containsColumn(p.getX(), p.getZ())) continue;
                BlockState st = level.getBlockState(p);
                if (!(st.getBlock() instanceof BeehiveBlock)) continue;
                boolean hasOccupants = level.getBlockEntity(p) instanceof BeehiveBlockEntity bbe && bbe.getOccupantCount() > 0;
                if (!anyBeesInZone && !hasOccupants) continue;

                pollinateAround(level, p.immutable(), POLLINATION_RADIUS, CROPS_PER_HIVE_PULSE);
                if (++hivesProcessed >= 8) break;
            }
        }
    }

    /**
     * Accelerates up to {@code maxCrops} immature {@link CropBlock}s within {@code radius} blocks of
     * {@code center}. Returns how many crops actually grew.
     */
    public static int pollinateAround(ServerLevel level, BlockPos center, int radius, int maxCrops) {
        List<BlockPos> candidates = new ArrayList<>();
        int minY = Math.max(level.getMinY(), center.getY() - 3);
        int maxY = Math.min(level.getMaxY() - 1, center.getY() + 3);
        for (BlockPos p : BlockPos.betweenClosed(
                center.getX() - radius, minY, center.getZ() - radius,
                center.getX() + radius, maxY, center.getZ() + radius)) {
            if (!level.isLoaded(p)) continue;
            BlockState st = level.getBlockState(p);
            if (st.getBlock() instanceof CropBlock crop && !crop.isMaxAge(st)) {
                candidates.add(p.immutable());
            }
        }
        if (candidates.isEmpty()) return 0;
        Collections.shuffle(candidates, new java.util.Random(level.getRandom().nextLong()));
        int grown = 0;
        for (int i = 0; i < Math.min(maxCrops, candidates.size()); i++) {
            BlockPos cropPos = candidates.get(i);
            BlockState before = level.getBlockState(cropPos);
            if (before.getBlock() instanceof CropBlock crop && !crop.isMaxAge(before)) {
                crop.growCrops(level, cropPos, before);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                        cropPos.getX() + 0.5, cropPos.getY() + 0.6, cropPos.getZ() + 0.5,
                        3, 0.25, 0.15, 0.25, 0.02);
                grown++;
            }
        }
        return grown;
    }
}
