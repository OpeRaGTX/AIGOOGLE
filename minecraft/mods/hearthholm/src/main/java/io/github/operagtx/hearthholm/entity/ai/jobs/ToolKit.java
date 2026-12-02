package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * Universal smart tool selection for ALL block-breaking professions (Builder, Miner, Lumberjack, Farmer, etc.).
 *
 * <p>Core invariant:
 * <ol>
 *   <li>Every block maps to its exact required tool via {@link #requiredFor(BlockState)} (Pickaxe, Shovel, Axe, Hoe, Shears, or {@code null} for bare hand).</li>
 *   <li>If the settler already holds or carries the required tool, the best matching tool is equipped into the main hand.</li>
 *   <li>If not in inventory, {@link #ensureToolForBlock} fetches the best matching tool from storage/chests when available.</li>
 *   <li>If no matching tool exists in inventory OR storage (or the block needs no tool), any other tool in hand is stowed safely into pockets so the settler breaks the block with bare hands and NEVER wastes durability on the wrong tool.</li>
 * </ol>
 */
public final class ToolKit {
    private ToolKit() {}

    public enum Kind {
        PICKAXE(ItemTags.PICKAXES),
        SHOVEL(ItemTags.SHOVELS),
        AXE(ItemTags.AXES),
        HOE(ItemTags.HOES),
        SHEARS(null);

        private final @Nullable TagKey<Item> tag;

        Kind(@Nullable TagKey<Item> tag) {
            this.tag = tag;
        }

        public boolean matches(ItemStack st) {
            if (st.isEmpty()) return false;
            if (this == SHEARS) return st.is(Items.SHEARS);
            return tag != null && st.is(tag);
        }

        public Predicate<ItemStack> asPredicate() {
            return this::matches;
        }
    }

    /**
     * Legacy M1 helper (stone/ore -> pickaxe, soil -> shovel, else null).
     * Kept intact for backwards-compatible unit checks; all live jobs use {@link #requiredFor(BlockState)}.
     */
    public static @Nullable Kind kindFor(BlockState state) {
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) return Kind.PICKAXE;
        if (state.is(BlockTags.MINEABLE_WITH_SHOVEL)) return Kind.SHOVEL;
        return null;
    }

    /**
     * Complete universal block-to-tool mapping used by all block-breaking professions and {@code BreakBlock}.
     * Returns {@code null} when a block should be broken with bare hands (grass, flowers, crops, glass, torches, etc.).
     */
    public static @Nullable Kind requiredFor(BlockState state) {
        if (state.isAir()) return null;
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) return Kind.PICKAXE;
        if (state.is(BlockTags.MINEABLE_WITH_SHOVEL)) return Kind.SHOVEL;
        if (state.is(BlockTags.MINEABLE_WITH_AXE)) return Kind.AXE;
        if (state.is(BlockTags.WOOL) || state.is(Blocks.COBWEB)) return Kind.SHEARS;
        if (state.is(BlockTags.MINEABLE_WITH_HOE)) return Kind.HOE;
        return null;
    }

    /** True if {@code st} is any durability-consuming harvesting/mining tool or weapon that shouldn't be wasted on wrong blocks. */
    public static boolean isAnyTool(ItemStack st) {
        if (st.isEmpty()) return false;
        for (Kind k : Kind.values()) {
            if (k.matches(st)) return true;
        }
        return st.is(ItemTags.SWORDS) || st.isDamageableItem();
    }

    /** True if the settler carries a tool of {@code kind} in main hand or pockets. */
    public static boolean hasTool(SettlerEntity s, Kind kind) {
        if (kind.matches(s.getMainHandItem())) return true;
        for (int i = 0; i < s.inventory().getContainerSize(); i++) {
            if (kind.matches(s.inventory().getItem(i))) return true;
        }
        return false;
    }

    /** Best material first (with gifted masterpieces ranked highest), then the least worn. */
    public static long score(ItemStack st) {
        long base = (long) st.getMaxDamage() * 10000L + (st.getMaxDamage() - st.getDamageValue());
        return io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) ? 1_000_000_000L + base : base;
    }

    /**
     * Moves any tool currently in the settler's main hand into an empty pocket slot so the settler uses bare hands.
     * Returns true if main hand is now empty (or held a non-tool).
     */
    public static boolean stowToolToHand(SettlerEntity s) {
        ItemStack hand = s.getMainHandItem();
        if (hand.isEmpty() || !isAnyTool(hand)) return true;
        for (int i = 0; i < s.inventory().getContainerSize(); i++) {
            if (s.inventory().getItem(i).isEmpty()) {
                s.inventory().setItem(i, hand.copy());
                s.inventory().setChanged();
                s.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                return true;
            }
        }
        return false; // pockets completely full; BreakBlock still refuses to damage mismatched tools
    }

    /**
     * Equips the highest-scoring tool of {@code kind} from main hand or pockets into main hand.
     * Safely swaps the previous main-hand item into the freed pocket slot.
     */
    public static boolean equipBestFromPockets(SettlerEntity s, Kind kind) {
        ItemStack hand = s.getMainHandItem();
        long bestScore = kind.matches(hand) ? score(hand) : -1;
        int bestSlot = -1;
        for (int i = 0; i < s.inventory().getContainerSize(); i++) {
            ItemStack st = s.inventory().getItem(i);
            if (!kind.matches(st)) continue;
            long sc = score(st);
            if (sc > bestScore) {
                bestScore = sc;
                bestSlot = i;
            }
        }
        if (bestSlot >= 0) {
            ItemStack chosen = s.inventory().getItem(bestSlot);
            s.inventory().setItem(bestSlot, hand.isEmpty() ? ItemStack.EMPTY : hand.copy());
            s.inventory().setChanged();
            s.setItemSlot(EquipmentSlot.MAINHAND, chosen);
            return true;
        }
        return kind.matches(hand);
    }

    /**
     * Ensures main hand holds either the exact required tool for {@code state} (picked from pockets) OR bare hand.
     * Returns true if a matching tool is now held in main hand; false if switched to bare hand.
     */
    public static boolean equipForBlockOrHand(SettlerEntity s, BlockState state) {
        Kind need = requiredFor(state);
        if (need == null) {
            stowToolToHand(s);
            return false;
        }
        if (equipBestFromPockets(s, need)) return true;
        stowToolToHand(s);
        return false;
    }

    /**
     * Full smart-tool preparation before breaking {@code state}:
     * 1. No tool needed -> stows any tool to bare hand, returns null.
     * 2. Matching tool in hand/pockets -> equips best matching tool, returns null.
     * 3. Matching tool found in storage/chests (respecting retry cooldown) -> returns a ContainerTrip to fetch & equip it.
     * 4. No matching tool anywhere -> stows any wrong tool to bare hand so durability is never wasted, returns null.
     */
    public static @Nullable Task ensureToolForBlock(SettlerEntity s, BlockState state, BaseJob job, long[] cooldowns) {
        Kind need = requiredFor(state);
        if (need == null) {
            stowToolToHand(s);
            return null;
        }
        if (equipBestFromPockets(s, need)) return null;

        long now = s.level().getGameTime();
        if (now >= cooldowns[need.ordinal()]) {
            cooldowns[need.ordinal()] = now + Balance.BUILDER_TOOL_RETRY_TICKS;
            List<BlockPos> chests = job.dropOffs();
            BlockPos chest = findBestChest(s, chests, need.asPredicate());
            if (chest != null) {
                s.setStatus("fetching_tool");
                return new ContainerTrip(chest, (who, c) -> {
                    if (takeBest(who, c, need.asPredicate())) {
                        equipBestFromPockets(who, need);
                    }
                });
            }
        }
        // Not available in inventory or storage: switch to bare hand to avoid damaging a mismatched tool
        stowToolToHand(s);
        return null;
    }

    /** Finds the chest containing the highest-scoring matching item (nearest chest on a tie, skipping masterpieces). */
    public static @Nullable BlockPos findBestChest(SettlerEntity s, List<BlockPos> chests, Predicate<ItemStack> want) {
        if (!(s.level() instanceof net.minecraft.server.level.ServerLevel sl)) return null;
        BlockPos best = null;
        long bestScore = -1;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : chests) {
            if (!(sl.getBlockEntity(p) instanceof Container c)) continue;
            long sc = -1;
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (!st.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) && want.test(st)) sc = Math.max(sc, score(st));
            }
            if (sc < 0) continue;
            double d = p.distSqr(s.blockPosition());
            if (sc > bestScore || (sc == bestScore && d < bestDist)) {
                bestScore = sc;
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    /** Takes the best matching non-masterpiece tool out of {@code c} into the settler's pockets; false when none (or pockets full). */
    public static boolean takeBest(SettlerEntity s, Container c, Predicate<ItemStack> want) {
        int best = -1;
        long bestScore = -1;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (st.isEmpty() || io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) || !want.test(st)) continue;
            long sc = score(st);
            if (sc > bestScore) { bestScore = sc; best = i; }
        }
        if (best < 0) return false;
        ItemStack tool = c.removeItem(best, 1);
        c.setChanged();
        ItemStack rest = s.inventory().addItem(tool);
        if (!rest.isEmpty()) {   // pockets full: put it back, nothing is lost
            io.github.operagtx.hearthholm.settlement.Storage.insert(c, rest);
            return false;
        }
        return true;
    }
}
