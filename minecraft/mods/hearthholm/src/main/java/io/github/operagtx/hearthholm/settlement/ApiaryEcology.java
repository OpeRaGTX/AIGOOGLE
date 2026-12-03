package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.world.Seasons;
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
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Pollination ecology: active beehives inside a settlement's Apiary work sites accelerate the growth
 * of nearby wheat and vegetable crops (carrots, potatoes, beetroots, etc.) on neighbouring farmland.
 * <p>Wave U1 raised the numbers again (pulse 200 ticks, 6 hives x 3 crops) and made it visible; pollinated farmer harvests give +1 produce and only the one seed to replant ({@link #pollinatedHarvest}).</p>
 * <p>Wave S1 numbers (all in {@link Balance}): one pulse per {@code APIARY_POLLINATION_INTERVAL_TICKS} (600 = 30 s), each of at most
 * {@code APIARY_MAX_HIVES} (3) active hives per apiary grows {@code APIARY_CROPS_PER_HIVE} (1) young crop within {@code APIARY_POLLINATION_RADIUS}
 * (10) blocks by ONE growth step, and not at all where the season stops growth. That is 40 steps per hive per day (about 6 extra ripe crops per hive per day);
 * before S1 it was a pulse every 5 s, 8 hives x 3 crops x a bone-meal jump of 2-5 steps = about 2500 steps per hive per day, which flooded the warehouse with seeds.</p>
 */
public final class ApiaryEcology {
    public static final int POLLINATION_RADIUS = 10;
    public static final int CROPS_PER_HIVE_PULSE = 1;

    /** Wave U1: hives counted by the last pulse of each town (transient: the next pulse refills it after a restart). */
    private static final Map<Settlement, List<BlockPos>> ACTIVE = new WeakHashMap<>();

    private ApiaryEcology() {}

    /** Wave U1: the active hives of the last pulse (read-only snapshot, empty before the first pulse). */
    public static List<BlockPos> activeHives(Settlement s) {
        List<BlockPos> l = ACTIVE.get(s);
        return l == null ? List.of() : List.copyOf(l);
    }

    /** Wave U1: a crop is pollinated when it lies within the pollination radius of an active hive of its town. */
    public static boolean isPollinated(Settlement s, BlockPos crop) {
        List<BlockPos> l = ACTIVE.get(s);
        if (l == null) return false;
        int r = Balance.APIARY_POLLINATION_RADIUS;
        for (BlockPos h : l) {
            if (Math.abs(h.getX() - crop.getX()) <= r && Math.abs(h.getZ() - crop.getZ()) <= r && Math.abs(h.getY() - crop.getY()) <= 3) return true;
        }
        return false;
    }

    /**
     * Wave U1: the farmer harvests a pollinated crop. Of the seeds (the replant item when it is not food) exactly one
     * stays in {@code drops} - the one the caller replants - the rest vanish; the produce gets {@code POLLINATED_BONUS} more.
     * Root crops (the replant item is the food itself) keep everything plus the bonus. Returns false (drops untouched)
     * when the crop is not pollinated.
     */
    public static boolean pollinatedHarvest(Settlement s, BlockPos crop, List<ItemStack> drops, Item replantItem) {
        if (s == null || !isPollinated(s, crop)) return false;
        boolean seedIsFood = new ItemStack(replantItem).has(DataComponents.FOOD);
        Item produce = null;
        int seedsKept = 0;
        for (ItemStack d : drops) {
            if (d.is(replantItem)) {
                if (seedIsFood) continue;
                int keep = Math.min(d.getCount(), 1 - seedsKept);
                d.setCount(keep);
                seedsKept += keep;
            } else if (produce == null && !d.isEmpty()) produce = d.getItem();
        }
        drops.removeIf(ItemStack::isEmpty);
        if (produce == null) produce = replantItem;
        if (Balance.POLLINATED_BONUS > 0) drops.add(new ItemStack(produce, Balance.POLLINATED_BONUS));
        s.count("pollinated", 1);
        if (s.stats.getOrDefault("pollinated", 0) % Math.max(1, Balance.POLLINATED_RENOWN_EVERY) == 0) s.addRenown(1);
        return true;
    }

    /** Periodic settlement tick (called every ~100 ticks from {@link SettlementEvents}). */
    public static void tick(ServerLevel level, Settlement s) {
        List<BlockPos> active = new ArrayList<>();
        for (Settlement.SiteRecord site : s.sites) {
            if (!WorkSiteTypes.APIARY_ID.equals(site.type())) continue;
            if (!level.isLoaded(site.pos())) continue;
            if (!(level.getBlockEntity(site.pos()) instanceof WorkSiteBlockEntity w)) continue;

            boolean hasCustomZone = w.hasZone() && !w.zone().isEmpty();
            AABB zb = hasCustomZone
                    ? w.zone().bounds(w.getBlockPos().getY() - 6, w.getBlockPos().getY() + 8)
                    : new AABB(w.getBlockPos()).inflate(16, 6, 16);
            if (zb == null) continue;

            List<Bee> bees = level.getEntitiesOfClass(Bee.class, zb.inflate(6), Bee::isAlive);
            boolean anyBeesInZone = !bees.isEmpty();
            List<BlockPos> grownHere = new ArrayList<>();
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

                active.add(p.immutable());
                pollinateAround(level, p.immutable(), Balance.APIARY_POLLINATION_RADIUS, Balance.APIARY_CROPS_PER_HIVE, grownHere);
                if (++hivesProcessed >= Balance.APIARY_MAX_HIVES) break;
            }
            // wave U1: one idle bee visibly flies to a crop the pulse grew (it returns to its hive by itself)
            if (!grownHere.isEmpty() && !bees.isEmpty()) {
                Bee bee = bees.get(level.getRandom().nextInt(bees.size()));
                if (!bee.isAngry() && bee.getNavigation().isDone()) {
                    BlockPos c = grownHere.get(level.getRandom().nextInt(grownHere.size()));
                    bee.getNavigation().moveTo(c.getX() + 0.5, c.getY() + 1.2, c.getZ() + 0.5, 1.0);
                }
            }
        }
        ACTIVE.put(s, active);
    }

    /**
     * Grows up to {@code maxCrops} immature {@link CropBlock}s within {@code radius} blocks of
     * {@code center} by one growth step each (none where the season stops growth). Returns how many crops actually grew.
     */
    public static int pollinateAround(ServerLevel level, BlockPos center, int radius, int maxCrops) {
        return pollinateAround(level, center, radius, maxCrops, null);
    }

    /** As above; the crops that grew are added to {@code grownOut} when it is not null (wave U1). */
    public static int pollinateAround(ServerLevel level, BlockPos center, int radius, int maxCrops, @org.jetbrains.annotations.Nullable List<BlockPos> grownOut) {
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
            if (before.getBlock() instanceof CropBlock crop && !crop.isMaxAge(before) && Seasons.cropGrowthPercent(level, cropPos) > 0) {
                level.setBlock(cropPos, crop.getStateForAge(crop.getAge(before) + 1), 2);
                level.sendParticles(ParticleTypes.WAX_ON,   // wave U1: the bees' work is visible and audible
                        cropPos.getX() + 0.5, cropPos.getY() + 0.6, cropPos.getZ() + 0.5,
                        4, 0.3, 0.2, 0.3, 0.02);
                if (level.getRandom().nextInt(3) == 0) level.playSound(null, cropPos, SoundEvents.BEE_POLLINATE, SoundSource.NEUTRAL, 0.5f, 1f);
                if (grownOut != null) grownOut.add(cropPos);
                grown++;
            }
        }
        return grown;
    }
}
