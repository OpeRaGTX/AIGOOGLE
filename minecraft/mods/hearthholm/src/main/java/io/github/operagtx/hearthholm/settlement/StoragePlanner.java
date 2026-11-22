package io.github.operagtx.hearthholm.settlement;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Centralized warehouse deposit & consolidation planner.
 *
 * <p>Provides a single source of truth shared by {@code BaseJob} (normal deposits) and {@code HaulerJob}
 * (re-sorting &amp; stack consolidation), guaranteeing that deposit placement and consolidation always
 * agree on the canonical home chest for every item and can never enter ping-pong loops.
 *
 * <h3>Canonical Ordering &amp; Loop-Freedom Invariant</h3>
 * <p>Within each {@link RoleTier} ({@code SPECIALIZED} &gt; {@code GENERAL} &gt; {@code FALLBACK}),
 * chests containing the same item+components key are totally ordered by:
 * <ol>
 *   <li>Higher existing count of that exact item+components in the chest;</li>
 *   <li>Deterministic {@link BlockPos#compareTo} ascending tie-breaker.</li>
 * </ol>
 * Every consolidation transfer moves {@code m > 0} items strictly from a lower-ranked {@code donor}
 * to a higher-ranked {@code target} with {@code freeCapacity > 0}. Under the potential function
 * {@code Phi = sum(count_i^2)}, every move increases {@code Phi} by {@code 2*m*(T - D + m) >= 2 > 0},
 * making cycles mathematically impossible.
 */
public final class StoragePlanner {
    private StoragePlanner() {}

    /** Priority tiers of a warehouse chest relative to a given ItemStack. */
    public enum RoleTier {
        /** Explicitly tagged chest ({@code role != ALL}) whose filter accepts the stack. */
        SPECIALIZED,
        /** Unassigned general chest ({@code role == ALL}). */
        GENERAL,
        /** Explicitly tagged chest whose filter rejects the stack (overflow fallback only). */
        FALLBACK
    }

    /** Planned warehouse item transfer between two distinct containers. */
    public record TransferPlan(
            BlockPos from,
            BlockPos to,
            ItemStack template,
            int maxAmount,
            String reason
    ) {}

    /** Planned in-place stack compaction inside a single container. */
    public record CompactionPlan(BlockPos pos, ItemStack sample) {}

    /** Map key identifying an exact item + DataComponents pair. */
    public static final class ItemKey {
        private final ItemStack template;
        private final int hash;

        public ItemKey(ItemStack stack) {
            this.template = stack.copyWithCount(1);
            this.hash = ItemStack.hashItemAndComponents(this.template);
        }

        public ItemStack template() {
            return template;
        }

        @Override
        public boolean equals(Object o) {
            return this == o || (o instanceof ItemKey other
                    && ItemStack.isSameItemSameComponents(this.template, other.template));
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private record TierItemKey(RoleTier tier, ItemKey item) {}

    private record ChestEntry(
            BlockPos pos,
            int count,
            boolean hasPartial,
            int freeCapacity
    ) {}

    /** Classifies {@code pos} into its {@link RoleTier} for {@code stack}. */
    public static RoleTier tierOf(Settlement st, BlockPos pos, ItemStack stack) {
        ChestRole role = ChestRole.byId(st.chestRole(pos));
        if (role == ChestRole.ALL) return RoleTier.GENERAL;
        return role.accepts(stack) ? RoleTier.SPECIALIZED : RoleTier.FALLBACK;
    }

    /** Deduplicated list of warehouse container positions. */
    public static List<BlockPos> uniqueWarehousePositions(Settlement st) {
        List<BlockPos> raw = st.storagePositions();
        if (raw.size() <= 1) return raw;
        return new ArrayList<>(new LinkedHashSet<>(raw));
    }

    /**
     * Finds the optimal warehouse chest for depositing {@code stack}:
     * <ol>
     *   <li>Strict role tier priority: {@code SPECIALIZED} &gt; {@code GENERAL} &gt; {@code FALLBACK}.</li>
     *   <li>Within the first tier that has free space: prefers the chest that already holds the most of
     *       the exact same item+components (so items naturally stack and group together), breaking ties by
     *       partial-stack presence and deterministic {@link BlockPos} order.</li>
     * </ol>
     */
    public static @Nullable BlockPos findBestDepositTarget(ServerLevel level, Settlement st, ItemStack stack) {
        return findBestDepositTarget(level, st, stack, null, EnumSet.allOf(RoleTier.class));
    }

    /**
     * Finds the best deposit target in {@code allowedTiers}, optionally excluding {@code excludePos}.
     */
    public static @Nullable BlockPos findBestDepositTarget(
            ServerLevel level,
            Settlement st,
            ItemStack stack,
            @Nullable BlockPos excludePos,
            Set<RoleTier> allowedTiers
    ) {
        if (stack.isEmpty() || allowedTiers.isEmpty()) return null;
        List<BlockPos> warehouse = uniqueWarehousePositions(st);
        if (warehouse.isEmpty()) return null;

        for (RoleTier tier : RoleTier.values()) {
            if (!allowedTiers.contains(tier)) continue;
            BlockPos bestPos = null;
            int bestCount = -1;
            boolean bestPartial = false;

            for (BlockPos p : warehouse) {
                if (p.equals(excludePos)) continue;
                if (tierOf(st, p, stack) != tier) continue;
                if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof Container c)) continue;
                if (Storage.freeCapacityFor(c, stack) <= 0) continue;

                int count = Storage.countExact(c, stack);
                boolean partial = count > 0 && Storage.hasPartialStack(c, stack);

                if (bestPos == null || isBetterDepositCandidate(p, count, partial, bestPos, bestCount, bestPartial)) {
                    bestPos = p;
                    bestCount = count;
                    bestPartial = partial;
                }
            }
            if (bestPos != null) return bestPos;
        }
        return null;
    }

    private static boolean isBetterDepositCandidate(
            BlockPos pos, int count, boolean partial,
            BlockPos bestPos, int bestCount, boolean bestPartial
    ) {
        // 1. Prefer chests that already hold more of this exact item (agrees with consolidation canonical home)
        if (count != bestCount) return count > bestCount;
        // 2. On equal count, prefer a chest with a partial stack ready to absorb items
        if (partial != bestPartial) return partial;
        // 3. Deterministic tie-breaker by BlockPos
        return pos.compareTo(bestPos) < 0;
    }

    /**
     * Returns true if {@code target} is the optimal deposit chest for {@code stack} (or no better chest exists).
     * Used during multi-item pocket unloading so items with a better home wait for their own chest.
     */
    public static boolean isAcceptableDepositTarget(ServerLevel level, Settlement st, BlockPos target, ItemStack stack) {
        BlockPos best = findBestDepositTarget(level, st, stack);
        return best == null || best.equals(target);
    }

    /**
     * Pass 1: Finds an item sitting inside a specialized chest whose {@link ChestRole} rejects it
     * (e.g. bread in a mining chest) and plans a transfer to the best valid {@code SPECIALIZED} or
     * {@code GENERAL} chest.
     */
    public static @Nullable TransferPlan planMismatchedMove(
            ServerLevel level,
            Settlement st,
            Container carrierInventory
    ) {
        List<BlockPos> warehouse = uniqueWarehousePositions(st);
        if (warehouse.size() < 2) return null;

        Set<RoleTier> validTiers = EnumSet.of(RoleTier.SPECIALIZED, RoleTier.GENERAL);
        for (BlockPos fromPos : warehouse) {
            if (!level.isLoaded(fromPos) || !(level.getBlockEntity(fromPos) instanceof Container fromContainer)) continue;
            ChestRole fromRole = ChestRole.byId(st.chestRole(fromPos));
            if (fromRole == ChestRole.ALL) continue;

            for (int i = 0; i < fromContainer.getContainerSize(); i++) {
                ItemStack stack = fromContainer.getItem(i);
                if (stack.isEmpty() || fromRole.accepts(stack)) continue;

                int carryCap = Storage.freeCapacityFor(carrierInventory, stack);
                if (carryCap <= 0) continue;

                BlockPos destPos = findBestDepositTarget(level, st, stack, fromPos, validTiers);
                if (destPos == null || !(level.getBlockEntity(destPos) instanceof Container destContainer)) continue;

                int targetCap = Storage.freeCapacityFor(destContainer, stack);
                int sourceCount = Storage.countExact(fromContainer, stack);
                int amount = Math.min(sourceCount, Math.min(targetCap, carryCap));
                if (amount <= 0) continue;

                return new TransferPlan(fromPos, destPos, stack.copyWithCount(1), amount, "mismatched");
            }
        }
        return null;
    }

    /**
     * Pass 2: Finds an item sitting inside a general ({@code ALL}) chest when a matching
     * {@code SPECIALIZED} chest has free capacity, and plans a transfer to the best such chest.
     */
    public static @Nullable TransferPlan planGeneralToSpecializedMove(
            ServerLevel level,
            Settlement st,
            Container carrierInventory
    ) {
        List<BlockPos> warehouse = uniqueWarehousePositions(st);
        if (warehouse.size() < 2) return null;

        Set<RoleTier> specializedOnly = EnumSet.of(RoleTier.SPECIALIZED);
        for (BlockPos fromPos : warehouse) {
            if (!level.isLoaded(fromPos) || !(level.getBlockEntity(fromPos) instanceof Container fromContainer)) continue;
            ChestRole fromRole = ChestRole.byId(st.chestRole(fromPos));
            if (fromRole != ChestRole.ALL) continue;

            for (int i = 0; i < fromContainer.getContainerSize(); i++) {
                ItemStack stack = fromContainer.getItem(i);
                if (stack.isEmpty()) continue;

                int carryCap = Storage.freeCapacityFor(carrierInventory, stack);
                if (carryCap <= 0) continue;

                BlockPos destPos = findBestDepositTarget(level, st, stack, fromPos, specializedOnly);
                if (destPos == null || !(level.getBlockEntity(destPos) instanceof Container destContainer)) continue;

                int targetCap = Storage.freeCapacityFor(destContainer, stack);
                int sourceCount = Storage.countExact(fromContainer, stack);
                int amount = Math.min(sourceCount, Math.min(targetCap, carryCap));
                if (amount <= 0) continue;

                return new TransferPlan(fromPos, destPos, stack.copyWithCount(1), amount, "specialized");
            }
        }
        return null;
    }

    /**
     * Pass 3a: Consolidates identical items scattered across multiple warehouse chests of the same
     * {@link RoleTier} ({@code SPECIALIZED} or {@code GENERAL}) into the canonical highest-ranked chest.
     *
     * <p>Prioritizes merging partial stacks (e.g. 16 wheat + 10 wheat -&gt; 26 wheat) before grouping
     * full stacks or non-stackable items.
     */
    public static @Nullable TransferPlan planConsolidationMove(
            ServerLevel level,
            Settlement st,
            Container carrierInventory
    ) {
        List<BlockPos> warehouse = uniqueWarehousePositions(st);
        if (warehouse.size() < 2) return null;

        // Index all loaded chests by (RoleTier, ItemKey)
        Map<TierItemKey, List<ChestEntry>> groups = new LinkedHashMap<>();
        for (BlockPos pos : warehouse) {
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof Container c)) continue;

            Map<ItemKey, Integer> seenInChest = new LinkedHashMap<>();
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (s.isEmpty()) continue;
                ItemKey key = new ItemKey(s);
                seenInChest.merge(key, s.getCount(), Integer::sum);
            }

            for (Map.Entry<ItemKey, Integer> e : seenInChest.entrySet()) {
                ItemKey key = e.getKey();
                ItemStack template = key.template();
                RoleTier tier = tierOf(st, pos, template);
                // Mismatched (FALLBACK) chests are handled by Pass 1, not consolidated amongst themselves
                if (tier == RoleTier.FALLBACK) continue;

                int count = e.getValue();
                boolean hasPartial = Storage.hasPartialStack(c, template);
                int freeCap = Storage.freeCapacityFor(c, template);
                groups.computeIfAbsent(new TierItemKey(tier, key), k -> new ArrayList<>())
                        .add(new ChestEntry(pos, count, hasPartial, freeCap));
            }
        }

        TransferPlan bestPlan = null;
        int bestPriority = -1;

        for (Map.Entry<TierItemKey, List<ChestEntry>> entry : groups.entrySet()) {
            List<ChestEntry> chests = entry.getValue();
            if (chests.size() < 2) continue;

            ItemStack template = entry.getKey().item().template();
            int carryCap = Storage.freeCapacityFor(carrierInventory, template);
            if (carryCap <= 0) continue;

            // Canonical order: highest item count first, then deterministic BlockPos ascending
            chests.sort((a, b) -> {
                int cmp = Integer.compare(b.count(), a.count());
                return cmp != 0 ? cmp : a.pos().compareTo(b.pos());
            });

            // Pick highest-ranked target chest that still has room
            int targetIdx = -1;
            for (int i = 0; i < chests.size() - 1; i++) {
                if (chests.get(i).freeCapacity() > 0) {
                    targetIdx = i;
                    break;
                }
            }
            if (targetIdx < 0) continue;

            ChestEntry target = chests.get(targetIdx);
            // Pick lowest-ranked donor chest (empties smallest scattered chest first)
            ChestEntry donor = chests.getLast();

            int amount = Math.min(donor.count(), Math.min(target.freeCapacity(), carryCap));
            if (amount <= 0) continue;

            int priority = (target.hasPartial() && donor.hasPartial()) ? 2
                    : (target.hasPartial() || donor.hasPartial()) ? 1
                    : 0;

            if (priority > bestPriority) {
                bestPriority = priority;
                bestPlan = new TransferPlan(donor.pos(), target.pos(), template, amount, "consolidate");
                if (bestPriority == 2) break; // Optimal partial-stack merge found
            }
        }
        return bestPlan;
    }

    /**
     * Pass 3b: Finds a warehouse chest that has multiple split partial stacks of the same stackable
     * item inside itself (e.g. 16 wheat in slot 0 and 10 wheat in slot 5) that can be compacted in-place.
     */
    public static @Nullable CompactionPlan planCompaction(ServerLevel level, Settlement st) {
        List<BlockPos> warehouse = uniqueWarehousePositions(st);
        warehouse.sort(BlockPos::compareTo);
        for (BlockPos pos : warehouse) {
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof Container c)) continue;
            ItemStack sample = Storage.firstFragmentedItem(c);
            if (!sample.isEmpty()) return new CompactionPlan(pos, sample);
        }
        return null;
    }
}
