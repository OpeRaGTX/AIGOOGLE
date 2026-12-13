package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.menu.SettlerMenu;
import io.github.operagtx.hearthholm.entity.ai.Job;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.settlement.StoragePlanner;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Shared helpers for jobs: trips to chests and the warehouse, tools, deposits. */
public abstract class BaseJob implements Job {
    protected final SettlerEntity settler;
    private long nextToolTry, nextToolSay;

    protected BaseJob(SettlerEntity settler) {
        this.settler = settler;
    }

    // ---- containers -----------------------------------------------------------------------

    protected List<BlockPos> chestsNear(BlockPos pos) {
        return chestsNear(pos, 1);
    }

    protected List<BlockPos> chestsNear(BlockPos pos, int r) {
        List<BlockPos> out = new ArrayList<>();
        Settlement st = settler.settlement();
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-r, -1, -r), pos.offset(r, 1, r))) {
            if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, p)
                    && settler.level().getBlockEntity(p) instanceof Container) out.add(p.immutable());
        }
        return out;
    }

    protected List<BlockPos> storage() {
        Settlement st = settler.settlement();
        return st == null ? List.of() : st.storagePositions();
    }

    /** Where results go and supplies come from; site jobs put their marker chest first. */
    protected List<BlockPos> dropOffs() {
        return storage();
    }

    protected @Nullable BlockPos findWith(List<BlockPos> positions, Predicate<ItemStack> filter) {
        if (!(settler.level() instanceof ServerLevel sl)) return null;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : positions) {
            if (!(sl.getBlockEntity(p) instanceof Container c) || Storage.count(List.of(c), filter) == 0) continue;
            double d = p.distSqr(settler.blockPosition());
            if (d < bestDist) { bestDist = d; best = p; }
        }
        return best;
    }

    /** The container holding the best tool of the profession (best material, then least worn); the nearest one on a tie. */
    protected @Nullable BlockPos findBestTool(List<BlockPos> positions) {
        if (!(settler.level() instanceof ServerLevel sl)) return null;
        BlockPos best = null;
        long bestScore = -1;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : positions) {
            if (!(sl.getBlockEntity(p) instanceof Container c)) continue;
            long score = -1;
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (settler.profession().isTool(st)) score = Math.max(score, (long) st.getMaxDamage() * 10000L + (st.getMaxDamage() - st.getDamageValue()));
            }
            double d = p.distSqr(settler.blockPosition());
            if (score >= 0 && (score > bestScore || (score == bestScore && d < bestDist))) { bestScore = score; bestDist = d; best = p; }
        }
        return best;
    }

    protected @Nullable BlockPos findSpace(List<BlockPos> positions) {
        return findSpaceFor(positions, ItemStack.EMPTY);
    }

    protected @Nullable BlockPos findSpaceFor(List<BlockPos> positions, ItemStack sample) {
        if (!(settler.level() instanceof ServerLevel sl)) return null;
        for (BlockPos p : positions) {
            if (!(sl.getBlockEntity(p) instanceof Container c)) continue;
            if (sample.isEmpty()) {
                for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).isEmpty()) return p;
            } else {
                if (Storage.hasSpaceFor(c, sample)) return p;
            }
        }
        return null;
    }

    protected boolean pocketsFull() {
        return settler.freeSlots() <= 2;
    }

    /** Wave R4: a chest at the work site to unload into instead of the warehouse (a hauler carries it on), or null. */
    protected @Nullable BlockPos nearDropOff(ItemStack sample) { return null; }

    /** Unloads everything except what {@code keep} wants to carry, stacking into matching chests first. */
    protected @Nullable Task depositTrip(Predicate<ItemStack> keep) {
        ItemStack sample = ItemStack.EMPTY;
        for (int i = 0; i < settler.inventory().getContainerSize(); i++) {
            ItemStack st = settler.inventory().getItem(i);
            if (!st.isEmpty() && !keep.test(st)) { sample = st; break; }
        }
        Settlement set = settler.settlement();
        BlockPos target = sample.isEmpty() ? null : nearDropOff(sample);   // wave R4: e.g. the chest at the mine entrance
        final boolean near = target != null;
        if (target == null && set != null && !sample.isEmpty() && settler.level() instanceof ServerLevel sl) {
            target = StoragePlanner.findBestDepositTarget(sl, set, sample);
        }
        if (target == null) {
            target = findSpaceFor(dropOffs(), sample);
        }
        if (target == null) {
            settler.setStatus("storage_full");
            return null;
        }
        final ItemStack primarySample = sample.copy();
        final BlockPos chosenTarget = target;
        settler.setStatus(near ? "depositing_site" : "depositing");
        return new ContainerTrip(chosenTarget, (s, c) -> {
            ServerLevel sl = s.level() instanceof ServerLevel lv ? lv : null;
            for (int i = 0; i < s.inventory().getContainerSize(); i++) {
                ItemStack st = s.inventory().getItem(i);
                if (st.isEmpty() || keep.test(st)) continue;
                boolean isPrimary = !primarySample.isEmpty() && ItemStack.isSameItemSameComponents(st, primarySample);
                if (!near && !isPrimary && set != null && sl != null
                        && !StoragePlanner.isAcceptableDepositTarget(sl, set, chosenTarget, st)) {
                    // Leave stacks that belong in another chest (better role or existing matching stack) for the next trip
                    continue;
                }
                s.inventory().setItem(i, Storage.insert(c, st));
            }
            s.inventory().setChanged();
        });
    }

    // ---- wave K2: end of shift ------------------------------------------------------------

    @Override
    public @Nullable Task endOfShift(SettlerEntity s) {
        if (!hasUnloadable(s, this)) return null;
        ItemStack sample = ItemStack.EMPTY;
        int[] plan = keepPlan(s, this);
        for (int i = 0; i < plan.length; i++) {
            ItemStack it = s.inventory().getItem(i);
            if (it.getCount() > plan[i]) { sample = it; break; }
        }
        Settlement set = s.settlement();
        BlockPos target = null;
        if (set != null && !sample.isEmpty() && s.level() instanceof ServerLevel sl) {
            target = StoragePlanner.findBestDepositTarget(sl, set, sample);
        }
        if (target == null) {
            target = findSpaceFor(dropOffs(), sample);
        }
        if (target == null) {
            s.setStatus("storage_full");
            return null;
        }
        final ItemStack primarySample = sample.copy();
        final BlockPos chosenTarget = target;
        s.setStatus("depositing");
        return new ContainerTrip(chosenTarget, (st, c) -> unloadInto(st, this, c, set, chosenTarget, primarySample));
    }

    /** What a settler always keeps for the night: tools of the profession, weapons, armour, the shield, cavalry leads, arrows and gifted masterpieces. */
    static boolean keptGear(SettlerEntity s, ItemStack st) {
        return io.github.operagtx.hearthholm.crafting.Masterpieces.is(st)
                || s.profession().isTool(st) || SettlerMenu.isToolOrWeapon(st) || SettlerMenu.armorSlot(st) != null || st.is(Items.SHIELD)
                || (Professions.isShooter(s.professionId()) && st.is(ItemTags.ARROWS))
                || (s.professionId().equals(Professions.CAVALRYMAN_ID) && st.is(Items.LEAD));
    }

    /**
     * Wave M1: single source of truth for the shift-end unload. For every pocket slot, how many items stay with the settler: gear in full, the
     * job's food budget ({@link Job#shiftEndFood}), plus the job's own supplies ({@link Job#shiftEndKeep}, e.g. the miner's torches and ladders).
     * {@link #hasUnloadable} and {@link #unloadInto} both read this plan, so they can never disagree.
     */
    public static int[] keepPlan(SettlerEntity s, Job job) {
        int n = s.inventory().getContainerSize();
        int[] keep = new int[n];
        int food = job.shiftEndFood();
        java.util.Map<net.minecraft.world.item.Item, Integer> keptByItem = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) {
            ItemStack st = s.inventory().getItem(i);
            if (st.isEmpty()) continue;
            int k = 0;
            if (keptGear(s, st)) k = st.getCount();
            else if (Storage.isFood(st) && !CombatGear.isMobFoodDrop(st)) { k = Math.min(food, st.getCount()); food -= k; }
            int supply = job.shiftEndKeep(s, st, keptByItem.getOrDefault(st.getItem(), 0));
            k = Math.max(k, Math.min(st.getCount(), Math.max(0, supply)));
            keep[i] = k;
            keptByItem.merge(st.getItem(), k, Integer::sum);
        }
        return keep;
    }

    /** Whether any pocket holds something the shift-end unload would hand over. */
    public static boolean hasUnloadable(SettlerEntity s, Job job) {
        int[] keep = keepPlan(s, job);
        for (int i = 0; i < keep.length; i++) if (s.inventory().getItem(i).getCount() > keep[i]) return true;
        return false;
    }

    /** Moves everything the {@link #keepPlan} does not keep into {@code c}; stacks belonging in another warehouse chest wait for the next trip. */
    static void unloadInto(SettlerEntity s, Job job, Container c) {
        unloadInto(s, job, c, null, null, ItemStack.EMPTY);
    }

    static void unloadInto(SettlerEntity s, Job job, Container c, @Nullable Settlement set, @Nullable BlockPos chosenTarget, ItemStack primarySample) {
        int[] keep = keepPlan(s, job);
        ServerLevel sl = s.level() instanceof ServerLevel lv ? lv : null;
        for (int i = 0; i < keep.length; i++) {
            ItemStack st = s.inventory().getItem(i);
            if (st.isEmpty() || st.getCount() <= keep[i]) continue;
            boolean isPrimary = !primarySample.isEmpty() && ItemStack.isSameItemSameComponents(st, primarySample);
            if (!isPrimary && set != null && sl != null && chosenTarget != null
                    && !StoragePlanner.isAcceptableDepositTarget(sl, set, chosenTarget, st)) {
                continue;
            }
            net.minecraft.world.item.Item item = st.getItem();
            int before = st.getCount();
            if (keep[i] == 0) {
                ItemStack left = Storage.insert(c, st);
                s.inventory().setItem(i, left);
                io.github.operagtx.hearthholm.perf.SleepingWork.record(s, item, before - left.getCount());   // PERF3: the day's output
                continue;
            }
            ItemStack rest = Storage.insert(c, st.copyWithCount(st.getCount() - keep[i]));
            st.setCount(keep[i] + rest.getCount());
            io.github.operagtx.hearthholm.perf.SleepingWork.record(s, item, before - st.getCount());
        }
        s.inventory().setChanged();
    }

    /** Wave I1: jobs that cannot work without their tool (miner, lumberjack) return true and name it via {@link #toolKey()}. */
    protected boolean requiresTool() { return false; }

    /** Pause between look-ups for an optional tool (fighters re-arm faster: wave I2). */
    protected int toolRetryTicks() { return 2400; }

    /** "pickaxe", "axe"...: suffix of the {@code tool.hearthholm.*} name and of the {@code need_*} speech bubble. */
    protected String toolKey() { return "tool"; }

    /**
     * Makes sure a fitting tool is in the hand: takes one from the pockets, else walks to a chest next to the work site or the
     * warehouse and takes the best one there. Returns null when the settler holds a tool (or the job does not need one); for jobs that
     * require a tool and found none it shows a thought and a bubble and returns a waiting task.
     */
    protected @Nullable Task toolTrip() {
        if (settler.profession().isTool(settler.getMainHandItem())) return null;
        if (settler.equipToolFromPockets()) return null;
        boolean req = requiresTool();
        long now = settler.level().getGameTime();
        if (now < nextToolTry) return req ? noTool() : null;
        nextToolTry = now + (req ? 200 : toolRetryTicks());
        BlockPos p = findBestTool(dropOffs());
        if (p == null) return req ? noTool() : null;
        settler.setStatus("fetching_tool");
        return new ContainerTrip(p, (s, c) -> s.equipToolFrom(c));
    }

    /**
     * Nothing to do right now: wait at {@code spot} (the work site), but walk back there first when a trip (the warehouse,
     * a tool, feed) left the settler further than {@link Balance#IDLE_RETURN_DISTANCE} away - never "work" in the storeroom.
     */
    protected static Task idleAt(SettlerEntity s, net.minecraft.world.phys.Vec3 spot, int ticks) {
        double r = Balance.IDLE_RETURN_DISTANCE;
        if (s.position().distanceToSqr(spot) > r * r) return new io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo(spot, 4.0, 0.55).noHop();
        return new Wait(ticks, spot);
    }

    private Task noTool() {
        complainNoTool();
        return new Wait(100);
    }

    /** Status, thought and (rarely) a speech bubble: "I need a pickaxe". */
    protected void complainNoTool() {
        settler.setStatus("need_tool", Component.translatable("tool.hearthholm." + toolKey()));
        settler.addThought("no_tool", -4, 2400);
        long now = settler.level().getGameTime();
        if (now >= nextToolSay) {
            nextToolSay = now + 1200;
            io.github.operagtx.hearthholm.social.Social.say(settler, "need_" + toolKey(), 99);
        }
    }

    protected @Nullable Task fetch(Predicate<ItemStack> filter, int count, String statusKey) {
        BlockPos p = findWith(dropOffs(), filter);
        if (p == null) return null;
        settler.setStatus(statusKey);
        return new ContainerTrip(p, (s, c) -> s.store(Storage.take(List.of(c), filter, count)));
    }
}
