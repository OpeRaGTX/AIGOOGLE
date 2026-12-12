package io.github.operagtx.hearthholm.entity;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Wave VIS7: what a walking settler visibly carries in both arms. The goods in the work inventory (not tools,
 * weapons or armour) are counted per item; from {@link #MIN_GOODS} on, the most plentiful one is shown as the load.
 */
public final class CarryLoad {
    /** Fewer goods than this fit in a pocket: no load shown. */
    public static final int MIN_GOODS = 8;
    /** The load stays shown this many ticks after the settler stops (no flicker between path legs). */
    public static final int GRACE_TICKS = 30;

    private CarryLoad() {}

    /** The item to show (count 1), or EMPTY. */
    public static ItemStack pick(SettlerEntity s) {
        var inv = s.inventory();
        Map<Item, Integer> counts = new HashMap<>();
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty() || !goods(s, st)) continue;
            counts.merge(st.getItem(), st.getCount(), Integer::sum);
            total += st.getCount();
        }
        if (total < MIN_GOODS) return ItemStack.EMPTY;
        Item best = null;
        int most = 0;
        for (var e : counts.entrySet()) if (e.getValue() > most) { most = e.getValue(); best = e.getKey(); }
        return best == null ? ItemStack.EMPTY : new ItemStack(best);
    }

    /** Goods: anything that is not a tool, weapon or piece of armour (those hang on the belt or are worn). */
    static boolean goods(SettlerEntity s, ItemStack st) {
        if (st.isDamageableItem()) return false;
        if (s.profession().isTool(st)) return false;
        var eq = st.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
        return eq == null;
    }
}
