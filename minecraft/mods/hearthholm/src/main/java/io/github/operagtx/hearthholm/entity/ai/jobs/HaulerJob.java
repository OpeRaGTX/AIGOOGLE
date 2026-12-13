package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.settlement.SeedPolicy;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.settlement.StoragePlanner;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.perf.Reservations;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Carries goods around the settlement and keeps the warehouse organized:
 * <ol>
 *   <li>Fixes items placed in chests whose {@link io.github.operagtx.hearthholm.settlement.ChestRole} rejects them.</li>
 *   <li>Keeps one stack of the next needed materials in the chest beside every active construction stake.</li>
 *   <li>Empties work-site chests into the warehouse (stacking into chests that already hold each item).</li>
 *   <li>Moves items out of general ({@code ALL}) chests into specialized chests when space is available.</li>
 *   <li>Consolidates identical items scattered across warehouse chests into one canonical chest/stack
 *       and compacts split partial stacks within chests.</li>
 * </ol>
 */
public final class HaulerJob extends BaseJob {
    private static final int SUPPLY_STACK = 64;

    private record DeliveryOrder(BlockPos target, ItemStack template, String statusKey, boolean exactComponents) {
        boolean matches(ItemStack stack) {
            if (stack.isEmpty()) return false;
            return exactComponents
                    ? ItemStack.isSameItemSameComponents(stack, template)
                    : stack.is(template.getItem());
        }
    }

    private @Nullable DeliveryOrder delivery;
    private long nextScan;

    public HaulerJob(SettlerEntity settler) {
        super(settler);
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel level)) return new Wait(100);
        if (delivery != null && hasCargoFor(s, delivery)) {
            DeliveryOrder order = delivery;
            delivery = null;
            s.setStatus(order.statusKey(), order.template().getHoverName());
            return new ContainerTrip(order.target(), (who, c) -> {
                for (int i = 0; i < who.inventory().getContainerSize(); i++) {
                    ItemStack it = who.inventory().getItem(i);
                    if (order.matches(it)) who.inventory().setItem(i, Storage.insert(c, it));
                }
                who.inventory().setChanged();
            });
        }
        delivery = null;
        if (settler.freeSlots() < settler.inventory().getContainerSize()) {
            Task t = depositTrip(x -> false);
            if (t != null) return t;
            return new Wait(200);
        }
        long now = level.getGameTime();
        if (now < nextScan) return new Wait(40);
        Set<BlockPos> warehouse = new HashSet<>(st.storagePositions());
        Task t = resortMismatched(level, st, warehouse);
        if (t == null) t = supply(level, st, warehouse);
        if (t == null) t = collect(level, st, warehouse);
        if (t == null) t = resortGeneral(level, st, warehouse);
        if (t == null) t = consolidateWarehouse(level, st);
        if (t != null) {
            nextScan = now + 20;
            return t;
        }
        nextScan = now + 160;
        s.setStatus("hauler_idle");
        return new Wait(100);
    }

    public void resetScan() {
        this.nextScan = 0;
    }

    private static boolean hasCargoFor(SettlerEntity s, DeliveryOrder order) {
        for (int i = 0; i < s.inventory().getContainerSize(); i++) {
            if (order.matches(s.inventory().getItem(i))) return true;
        }
        return false;
    }

    /** One stack of the next needed material into the chest beside an active construction stake. */
    private @Nullable Task supply(ServerLevel level, Settlement st, Set<BlockPos> warehouse) {
        for (Settlement.SiteRecord rec : st.sitesOf(WorkSiteTypes.CONSTRUCTION_ID)) {
            if (!level.isLoaded(rec.pos()) || !(level.getBlockEntity(rec.pos()) instanceof WorkSiteBlockEntity w) || !w.flag("build")) continue;
            Blueprint bp = BlueprintLibrary.byIndex(w.option("blueprint"));
            if (bp == null) continue;
            List<BlockPos> chests = chestsNear(rec.pos());
            chests.removeAll(warehouse);
            if (chests.isEmpty()) continue;
            if (!Reservations.free(settler, Reservations.Kind.SUPPLY, rec.pos().asLong())) continue;   // PERF2: another hauler supplies this site
            List<Container> site = Storage.resolve(level, chests);
            for (Map.Entry<Item, Integer> e : BuilderJob.upcoming(level, bp.ops(rec.pos(), w.facing()), w.progress()).entrySet()) {
                Item item = e.getKey();
                int want = Math.min(SUPPLY_STACK, Math.min(item.getDefaultMaxStackSize(), e.getValue()));
                int have = Storage.count(site, x -> x.is(item));
                if (have >= want) continue;
                BlockPos from = findWith(storage(), x -> x.is(item));
                if (from == null) continue;
                BlockPos target = findSpaceFor(chests, new ItemStack(item));
                if (target == null) break;
                int amount = want - have;
                ItemStack template = new ItemStack(item);
                Reservations.reserve(settler, Reservations.Kind.SUPPLY, rec.pos().asLong(), 1200);
                delivery = new DeliveryOrder(target, template, "supplying", false);
                settler.setStatus("supplying", template.getHoverName());
                return new ContainerTrip(from, (who, c) -> {
                    List<Container> all = Storage.resolve(level, st.storagePositions());
                    who.store(Storage.take(all, x -> x.is(item), amount));
                });
            }
        }
        return null;
    }

    /** Empties the produce out of chests next to work markers. */
    private @Nullable Task collect(ServerLevel level, Settlement st, Set<BlockPos> warehouse) {
        if (findSpace(storage()) == null) {
            settler.setStatus("storage_full");
            return null;
        }
        for (Settlement.SiteRecord rec : st.sites) {
            if (!rec.type().equals(WorkSiteTypes.CONSTRUCTION_ID)
                    && io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, rec.pos())) continue;
            if (!level.isLoaded(rec.pos()) || !(level.getBlockEntity(rec.pos()) instanceof WorkSiteBlockEntity w)) continue;
            Set<Item> blueprint = Set.of();
            if (rec.type().equals(WorkSiteTypes.CONSTRUCTION_ID)) {
                Blueprint bp = BlueprintLibrary.byIndex(w.option("blueprint"));
                blueprint = bp == null ? Set.of() : bp.materials().keySet();
            }
            for (BlockPos p : chestsNear(rec.pos())) {
                if (warehouse.contains(p) || !(level.getBlockEntity(p) instanceof Container c)) continue;
                if (!Reservations.free(settler, Reservations.Kind.LOAD, p.asLong())) continue;   // PERF2: another hauler empties this chest
                Map<Item, Integer> spare = spare(c, rec.type(), blueprint, level, st, w);
                if (spare.isEmpty()) continue;
                Reservations.reserve(settler, Reservations.Kind.LOAD, p.asLong(), 1200);
                settler.setStatus("hauling", w.type().label());
                return new ContainerTrip(p, (who, box) -> {
                    int moved = 0;
                    for (int i = 0; i < box.getContainerSize() && who.freeSlots() > 1; i++) {
                        ItemStack it = box.getItem(i);
                        Integer left = spare.get(it.getItem());
                        if (it.isEmpty() || left == null || left <= 0) continue;
                        ItemStack part = it.split(Math.min(left, it.getCount()));
                        spare.put(it.getItem(), left - part.getCount());
                        moved += part.getCount();
                        who.store(part);
                    }
                    box.setChanged();
                    Settlement set = who.settlement();
                    if (set != null && moved > 0) {
                        set.count("hauled", moved);
                        who.gainXp(1);
                        SettlementService.markDirty(who);
                    }
                });
            }
        }
        return null;
    }

    /**
     * Pass 1: Tagged chests containing rejected items (e.g. bread in mining chest, cobblestone in food chest).
     * Routes directly into the best matching chest (preferring chests that already hold that item).
     */
    public @Nullable Task resortMismatched(ServerLevel level, Settlement st, Set<BlockPos> warehouse) {
        if (warehouse.size() < 2 || settler.freeSlots() <= 1) return null;
        StoragePlanner.TransferPlan plan = StoragePlanner.planMismatchedMove(level, st, settler.inventory());
        return plan != null ? startWarehouseTransfer(level, plan) : null;
    }

    /**
     * Pass 2: General/unassigned chests containing items that have a specialized chest with space.
     * Routes directly into the specialized chest that already holds that item (or best canonical chest).
     */
    public @Nullable Task resortGeneral(ServerLevel level, Settlement st, Set<BlockPos> warehouse) {
        if (warehouse.size() < 2 || settler.freeSlots() <= 1) return null;
        StoragePlanner.TransferPlan plan = StoragePlanner.planGeneralToSpecializedMove(level, st, settler.inventory());
        return plan != null ? startWarehouseTransfer(level, plan) : null;
    }

    /**
     * Pass 3: Consolidates identical items scattered across warehouse chests of the same role tier
     * into one canonical chest/stack, then compacts split partial stacks inside individual chests.
     */
    public @Nullable Task consolidateWarehouse(ServerLevel level, Settlement st) {
        if (settler.freeSlots() <= 1) return null;
        StoragePlanner.TransferPlan plan = StoragePlanner.planConsolidationMove(level, st, settler.inventory());
        if (plan != null) return startWarehouseTransfer(level, plan);

        StoragePlanner.CompactionPlan compaction = StoragePlanner.planCompaction(level, st);
        if (compaction != null) return compactChest(compaction);
        return null;
    }

    public @Nullable Task resort(ServerLevel level, Settlement st, Set<BlockPos> warehouse) {
        Task t = resortMismatched(level, st, warehouse);
        if (t == null) t = resortGeneral(level, st, warehouse);
        if (t == null) t = consolidateWarehouse(level, st);
        return t;
    }

    /** Executes pickup for a planned warehouse transfer and queues direct delivery to {@code plan.to()}. */
    private Task startWarehouseTransfer(ServerLevel level, StoragePlanner.TransferPlan plan) {
        this.delivery = new DeliveryOrder(plan.to(), plan.template(), "sorting", true);
        settler.setStatus("sorting", plan.template().getHoverName());
        return new ContainerTrip(plan.from(), (who, box) -> {
            // Re-verify live target capacity & pocket capacity upon arrival so items are never dropped
            if (!level.isLoaded(plan.to()) || !(level.getBlockEntity(plan.to()) instanceof Container targetBox)) {
                this.delivery = null;
                return;
            }
            int targetCap = Storage.freeCapacityFor(targetBox, plan.template());
            int pocketCap = Storage.freeCapacityFor(who.inventory(), plan.template());
            int toTake = Math.min(plan.maxAmount(), Math.min(targetCap, pocketCap));
            if (toTake <= 0) {
                this.delivery = null;
                return;
            }
            List<ItemStack> takenStacks = Storage.takeExact(box, plan.template(), toTake);
            int moved = 0;
            for (ItemStack part : takenStacks) {
                moved += part.getCount();
                who.store(part);
            }
            if (moved <= 0) {
                this.delivery = null;
                return;
            }
            Settlement set = who.settlement();
            if (set != null) {
                set.count("hauled", moved);
                who.gainXp(1);
                SettlementService.markDirty(who);
            }
        });
    }

    /** Walks to a chest with fragmented partial stacks and merges them in-place. */
    private Task compactChest(StoragePlanner.CompactionPlan plan) {
        settler.setStatus("sorting", plan.sample().getHoverName());
        return new ContainerTrip(plan.pos(), (who, box) -> {
            int moved = Storage.compactStacks(box);
            if (moved > 0) {
                Settlement set = who.settlement();
                if (set != null) {
                    set.count("hauled", moved);
                    who.gainXp(1);
                    SettlementService.markDirty(who);
                }
            }
        });
    }

    /** How many of each item may be taken from a work-site chest. */
    private static Map<Item, Integer> spare(Container c, net.minecraft.resources.Identifier siteType, Set<Item> blueprint,
                                            ServerLevel level, Settlement st, WorkSiteBlockEntity site) {
        Map<Item, Integer> have = new HashMap<>();
        Set<Item> tools = new HashSet<>();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty()) continue;
            have.merge(s.getItem(), s.getCount(), Integer::sum);
            for (Profession p : Professions.REGISTRY.values()) if (p.isTool(s)) tools.add(s.getItem());
            if (s.isDamageableItem()) tools.add(s.getItem());
        }
        Map<Item, Integer> out = new HashMap<>();
        for (Map.Entry<Item, Integer> e : have.entrySet()) {
            Item it = e.getKey();
            if (tools.contains(it) || blueprint.contains(it)) continue;
            int keep = 0;
            if (it == Items.TORCH || it == Items.LADDER) keep = Integer.MAX_VALUE;
            else if (siteType.equals(WorkSiteTypes.FARM_ID) && SeedPolicy.isCapped(it)) keep = FarmerJob.reserveFor(site, it);   // wave S1: the farmer's planting reserve stays in his chest
            else if (siteType.equals(WorkSiteTypes.HERD_ID) && HerderJob.isAnyFeed(it.getDefaultInstance()) && !HerderJob.meat(it.getDefaultInstance())) keep = 32;   // R3: hunting meat goes to the warehouse
            else if (siteType.equals(WorkSiteTypes.FOREST_ID) && it.getDefaultInstance().is(ItemTags.SAPLINGS)) keep = 16;
            int n = e.getValue() - keep;
            if (siteType.equals(WorkSiteTypes.FARM_ID) && SeedPolicy.isCapped(it)) n = Math.min(n, SeedPolicy.room(level, st, it));   // wave S1: nothing above the warehouse cap is hauled
            if (n > 0) out.put(it, n);
        }
        return out;
    }
}
