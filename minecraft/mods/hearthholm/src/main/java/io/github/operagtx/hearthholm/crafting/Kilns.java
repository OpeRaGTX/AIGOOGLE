package io.github.operagtx.hearthholm.crafting;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Wave R1: real vanilla furnaces worked by settlers (the smith's ore furnaces, the lumberjack's charcoal furnace). Settlers put
 * the input and enough fuel into the furnace, the furnace smelts on its own, and later the settler takes the result out. Only
 * plain furnaces and blast furnaces count; smokers are the cook's business.
 */
public final class Kilns {
    public static final int IN = 0, FUEL = 1, OUT = 2;
    /** Burn units one smelted item costs (a vanilla furnace; a blast furnace burns twice as fast but cooks twice as fast). */
    public static final int UNITS_PER_ITEM = 200;

    private Kilns() {}

    public static boolean kiln(BlockState s, boolean blast) {
        return s.is(Blocks.FURNACE) || (blast && s.is(Blocks.BLAST_FURNACE));
    }

    /** Furnaces (and blast furnaces when allowed) in a box around {@code c}, nearest first. */
    public static List<BlockPos> near(ServerLevel level, BlockPos c, int r, int dy, boolean blast) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -dy, -r), c.offset(r, dy, r))) {
            if (!level.isLoaded(p) || !kiln(level.getBlockState(p), blast)) continue;
            if (level.getBlockEntity(p) instanceof AbstractFurnaceBlockEntity) out.add(p.immutable());
        }
        out.sort(Comparator.comparingDouble(p -> p.distSqr(c)));
        return out;
    }

    /** What one {@code input} item becomes in this furnace, or empty when it has no recipe there. */
    public static ItemStack result(ServerLevel level, BlockState kiln, ItemStack input) {
        if (input.isEmpty()) return ItemStack.EMPTY;
        SingleRecipeInput in = new SingleRecipeInput(input.copyWithCount(1));
        RecipeManager rm = level.recipeAccess();
        if (kiln.is(Blocks.BLAST_FURNACE))
            return rm.getRecipeFor(RecipeType.BLASTING, in, level).map(h -> h.value().assemble(in)).orElse(ItemStack.EMPTY);
        return rm.getRecipeFor(RecipeType.SMELTING, in, level).map(h -> h.value().assemble(in)).orElse(ItemStack.EMPTY);
    }

    /** How many more of {@code input} the furnace can take now (0 when it is busy with something else or its output would clash). */
    public static int room(ServerLevel level, BlockPos pos, ItemStack input) {
        if (!(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity f)) return 0;
        ItemStack res = result(level, level.getBlockState(pos), input);
        if (res.isEmpty()) return 0;
        ItemStack out = f.getItem(OUT);
        if (!out.isEmpty() && (!ItemStack.isSameItemSameComponents(out, res) || out.getCount() + res.getCount() > out.getMaxStackSize())) return 0;
        ItemStack in = f.getItem(IN);
        if (in.isEmpty()) return input.getMaxStackSize();
        return ItemStack.isSameItemSameComponents(in, input) ? in.getMaxStackSize() - in.getCount() : 0;
    }

    /** Whether there is something to take out: the batch is done, or enough has piled up to be worth the walk. */
    public static boolean ready(ServerLevel level, BlockPos pos, int pile) {
        if (!(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity f)) return false;
        ItemStack out = f.getItem(OUT);
        return !out.isEmpty() && (f.getItem(IN).isEmpty() || out.getCount() >= pile);
    }

    /** Burn units held in the fuel slot. */
    public static int fuelUnits(Container f) {
        ItemStack fuel = f.getItem(FUEL);
        return fuel.isEmpty() ? 0 : Fuel.burn(fuel) * fuel.getCount();
    }

    /**
     * Moves up to {@code max} items matching {@code input} from the pockets into the furnace, then tops up the fuel slot from the
     * pockets (sources tried in order) so the whole input slot can be smelted. Returns how many input items went in.
     */
    public static int load(SettlerEntity s, Container f, ServerLevel level, BlockPos pos, Predicate<ItemStack> input, int max,
                           List<Predicate<ItemStack>> fuels) {
        int loaded = 0;
        var inv = s.inventory();
        for (int i = 0; i < inv.getContainerSize() && loaded < max; i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty() || Masterpieces.is(st) || !input.test(st)) continue;
            int room = room(level, pos, st);
            if (room <= 0) continue;
            int k = Math.min(Math.min(room, st.getCount()), max - loaded);
            ItemStack in = f.getItem(IN);
            if (in.isEmpty()) f.setItem(IN, st.split(k));
            else { in.grow(k); st.shrink(k); }
            loaded += k;
        }
        int need = f.getItem(IN).getCount() * UNITS_PER_ITEM - fuelUnits(f);
        for (Predicate<ItemStack> src : fuels) {
            for (int i = 0; i < inv.getContainerSize() && need > 0; i++) {
                ItemStack st = inv.getItem(i);
                if (st.isEmpty() || Masterpieces.is(st) || !src.test(st) || Fuel.burn(st) <= 0) continue;
                ItemStack slot = f.getItem(FUEL);
                if (!slot.isEmpty() && !ItemStack.isSameItemSameComponents(slot, st)) continue;
                int per = Fuel.burn(st);
                int k = Math.min(st.getCount(), (need + per - 1) / per);
                if (!slot.isEmpty()) k = Math.min(k, slot.getMaxStackSize() - slot.getCount());
                if (k <= 0) continue;
                if (slot.isEmpty()) f.setItem(FUEL, st.split(k));
                else { slot.grow(k); st.shrink(k); }
                need -= k * per;
            }
        }
        f.setChanged();
        inv.setChanged();
        return loaded;
    }

    /** Takes the furnace output into the pockets; returns the stack taken (empty when none or no room). */
    public static ItemStack collect(SettlerEntity s, Container f) {
        ItemStack out = f.getItem(OUT);
        if (out.isEmpty() || s.freeSlots() <= 0) return ItemStack.EMPTY;
        ItemStack taken = out.copy();
        f.setItem(OUT, ItemStack.EMPTY);
        f.setChanged();
        s.store(taken.copy());
        return taken;
    }
}
