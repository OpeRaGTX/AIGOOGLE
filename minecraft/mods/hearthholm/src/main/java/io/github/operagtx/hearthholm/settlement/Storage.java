package io.github.operagtx.hearthholm.settlement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Helpers to read and move items in a set of containers (warehouse chests, site chests). */
public final class Storage {
    private Storage() {}

    public static List<Container> resolve(ServerLevel level, List<BlockPos> positions) {
        List<Container> out = new ArrayList<>();
        for (BlockPos p : positions) {
            if (level.isLoaded(p) && level.getBlockEntity(p) instanceof Container c) out.add(c);
        }
        return out;
    }

    public static int nutrition(ItemStack stack) {
        FoodProperties food = stack.get(DataComponents.FOOD);
        return food == null ? 0 : food.nutrition();
    }

    public static boolean isFood(ItemStack stack) {
        return nutrition(stack) > 0;
    }

    public static int count(List<Container> containers, Predicate<ItemStack> filter) {
        int n = 0;
        for (Container c : containers)
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (!s.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(s) && filter.test(s)) n += s.getCount();
            }
        return n;
    }

    public static int totalNutrition(List<Container> containers) {
        int n = 0;
        for (Container c : containers)
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (!io.github.operagtx.hearthholm.crafting.Masterpieces.is(s)) n += nutrition(s) * s.getCount();
            }
        return n;
    }

    /** Takes up to {@code max} items of the first matching kind. */
    public static ItemStack take(List<Container> containers, Predicate<ItemStack> filter, int max) {
        ItemStack taken = ItemStack.EMPTY;
        for (Container c : containers) {
            for (int i = 0; i < c.getContainerSize() && (taken.isEmpty() || taken.getCount() < max); i++) {
                ItemStack s = c.getItem(i);
                if (s.isEmpty() || io.github.operagtx.hearthholm.crafting.Masterpieces.is(s) || !filter.test(s)) continue;
                if (!taken.isEmpty() && !ItemStack.isSameItemSameComponents(taken, s)) continue;
                int want = max - (taken.isEmpty() ? 0 : taken.getCount());
                ItemStack part = s.split(Math.min(want, taken.isEmpty() ? Math.min(max, s.getMaxStackSize()) : want));
                if (taken.isEmpty()) taken = part; else taken.grow(part.getCount());
                c.setChanged();
            }
            if (!taken.isEmpty() && taken.getCount() >= max) break;
        }
        return taken;
    }

    /** Inserts as much as fits; returns the remainder. */
    public static ItemStack insert(List<Container> containers, ItemStack stack) {
        ItemStack rest = stack.copy();
        for (Container c : containers) {
            rest = insert(c, rest);
            if (rest.isEmpty()) break;
        }
        return rest;
    }

    public static ItemStack insert(Container c, ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack rest = stack.copy();
        int maxStack = Math.min(rest.getMaxStackSize(), c.getMaxStackSize());
        for (int i = 0; i < c.getContainerSize() && !rest.isEmpty(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, rest) && s.getCount() < maxStack) {
                int move = Math.min(rest.getCount(), maxStack - s.getCount());
                s.grow(move);
                rest.shrink(move);
                c.setChanged();
            }
        }
        for (int i = 0; i < c.getContainerSize() && !rest.isEmpty(); i++) {
            if (c.getItem(i).isEmpty() && c.canPlaceItem(i, rest)) {
                c.setItem(i, rest.split(Math.min(rest.getCount(), maxStack)));
                c.setChanged();
            }
        }
        return rest;
    }

    /** Checks whether container {@code c} can accept at least one item from {@code stack}. */
    public static boolean hasSpaceFor(Container c, ItemStack stack) {
        return freeCapacityFor(c, stack) > 0;
    }

    /**
     * Exact total count of {@code stack} (matching item + components) that can fit into {@code c},
     * counting both room in existing partial stacks and empty slots that accept {@code stack}.
     */
    public static int freeCapacityFor(Container c, ItemStack stack) {
        if (stack.isEmpty()) return 0;
        int maxStack = Math.min(stack.getMaxStackSize(), c.getMaxStackSize());
        if (maxStack <= 0) return 0;
        int capacity = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty()) {
                if (c.canPlaceItem(i, stack)) capacity += maxStack;
            } else if (ItemStack.isSameItemSameComponents(s, stack) && s.getCount() < maxStack) {
                capacity += maxStack - s.getCount();
            }
        }
        return capacity;
    }

    /** Total count of items in {@code c} with identical item and DataComponents to {@code template}. */
    public static int countExact(Container c, ItemStack template) {
        if (template.isEmpty()) return 0;
        int total = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, template)) {
                total += s.getCount();
            }
        }
        return total;
    }

    /** True if {@code c} contains at least one non-full stack matching {@code template} that can absorb more items. */
    public static boolean hasPartialStack(Container c, ItemStack template) {
        if (template.isEmpty()) return false;
        int maxStack = Math.min(template.getMaxStackSize(), c.getMaxStackSize());
        if (maxStack <= 1) return false;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, template) && s.getCount() < maxStack) {
                return true;
            }
        }
        return false;
    }

    /**
     * Takes up to {@code maxAmount} items matching {@code template} (same item + components) from {@code c},
     * draining smaller/partial stacks first so slots are freed cleanly.
     * Returned stacks always respect {@code template.getMaxStackSize()}.
     */
    public static List<ItemStack> takeExact(Container c, ItemStack template, int maxAmount) {
        List<ItemStack> out = new ArrayList<>();
        if (template.isEmpty() || maxAmount <= 0) return out;

        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(s) && ItemStack.isSameItemSameComponents(s, template)) {
                slots.add(i);
            }
        }
        // Drain smallest (partial) stacks first to maximize emptied slots
        slots.sort((a, b) -> Integer.compare(c.getItem(a).getCount(), c.getItem(b).getCount()));

        int remaining = maxAmount;
        int maxStack = template.getMaxStackSize();
        boolean changed = false;
        for (int idx : slots) {
            if (remaining <= 0) break;
            ItemStack s = c.getItem(idx);
            if (s.isEmpty()) continue;
            int take = Math.min(remaining, s.getCount());
            ItemStack part = s.split(take);
            remaining -= part.getCount();
            changed = true;
            // Merge into output list while respecting maxStackSize
            for (ItemStack existing : out) {
                if (part.isEmpty()) break;
                if (existing.getCount() < maxStack) {
                    int add = Math.min(part.getCount(), maxStack - existing.getCount());
                    existing.grow(add);
                    part.shrink(add);
                }
            }
            if (!part.isEmpty()) {
                out.add(part);
            }
        }
        if (changed) c.setChanged();
        return out;
    }

    /**
     * True if {@code c} holds two or more non-full stacks of the same stackable item+components
     * that can be merged together in-place.
     */
    public static boolean hasFragmentedStacks(Container c) {
        return !firstFragmentedItem(c).isEmpty();
    }

    /**
     * Returns a copy (count 1) of the first stackable item that appears in two or more partial stacks
     * inside {@code c}, or {@link ItemStack#EMPTY} if all stacks are already compact.
     */
    public static ItemStack firstFragmentedItem(Container c) {
        int containerMax = c.getMaxStackSize();
        int size = c.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack a = c.getItem(i);
            if (a.isEmpty()) continue;
            int maxStack = Math.min(a.getMaxStackSize(), containerMax);
            if (maxStack <= 1 || a.getCount() >= maxStack) continue;
            for (int j = i + 1; j < size; j++) {
                ItemStack b = c.getItem(j);
                if (!b.isEmpty() && b.getCount() < maxStack && ItemStack.isSameItemSameComponents(a, b)) {
                    return a.copyWithCount(1);
                }
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * Compacts split partial stacks of identical item+components inside {@code c} into the earliest slots.
     * Returns total number of items shifted between slots (0 if already compact).
     */
    public static int compactStacks(Container c) {
        int containerMax = c.getMaxStackSize();
        int size = c.getContainerSize();
        int moved = 0;
        for (int i = 0; i < size; i++) {
            ItemStack target = c.getItem(i);
            if (target.isEmpty()) continue;
            int maxStack = Math.min(target.getMaxStackSize(), containerMax);
            if (maxStack <= 1 || target.getCount() >= maxStack) continue;
            for (int j = i + 1; j < size && target.getCount() < maxStack; j++) {
                ItemStack donor = c.getItem(j);
                if (donor.isEmpty() || !ItemStack.isSameItemSameComponents(target, donor)) continue;
                int shift = Math.min(donor.getCount(), maxStack - target.getCount());
                if (shift <= 0) continue;
                target.grow(shift);
                donor.shrink(shift);
                if (donor.isEmpty()) c.setItem(j, ItemStack.EMPTY);
                moved += shift;
            }
        }
        if (moved > 0) c.setChanged();
        return moved;
    }

    /** Removes food worth at least {@code points} nutrition, cheapest items first is not attempted: simple order. */
    public static int consumeNutrition(List<Container> containers, int points) {
        int paid = 0;
        for (Container c : containers)
            for (int i = 0; i < c.getContainerSize() && paid < points; i++) {
                ItemStack s = c.getItem(i);
                if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(s)) continue;
                int n = nutrition(s);
                while (n > 0 && !s.isEmpty() && paid < points) {
                    s.shrink(1);
                    paid += n;
                    c.setChanged();
                }
            }
        return paid;
    }
}
