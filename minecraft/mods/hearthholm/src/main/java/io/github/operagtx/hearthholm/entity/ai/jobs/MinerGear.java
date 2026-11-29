package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.Equippable;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.WeakHashMap;

/**
 * Wave N3: the miner's self-defence kit. He takes the best sword from the post chest or the warehouse (kept in the pockets, drawn when a fight starts),
 * and wears armour the storage has for him: leather, chainmail, copper, golden or iron, never better than iron (the guards get the rest). A shield is
 * welcome too. Looked up at most every {@link Balance#MINER_GEAR_RETRY_TICKS}.
 */
public final class MinerGear {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Set<String> ARMOR_MATERIALS = Set.of("leather_", "chainmail_", "copper_", "golden_", "iron_");
    private static final WeakHashMap<SettlerEntity, Long> NEXT = new WeakHashMap<>();

    private MinerGear() {}

    public static boolean isSword(ItemStack st) {
        return st.is(ItemTags.SWORDS);
    }

    /** Armour a miner may wear: a humanoid armour piece of leather, chainmail, copper, gold or iron. */
    public static boolean allowedArmor(ItemStack st) {
        if (slotOf(st) == null) return false;
        var key = BuiltInRegistries.ITEM.getKey(st.getItem());
        if (!key.getNamespace().equals("minecraft")) return false;
        for (String m : ARMOR_MATERIALS) if (key.getPath().startsWith(m)) return true;
        return false;
    }

    private static @Nullable EquipmentSlot slotOf(ItemStack st) {
        Equippable eq = st.get(DataComponents.EQUIPPABLE);
        return eq != null && eq.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR ? eq.slot() : null;
    }

    public static boolean hasSword(SettlerEntity s) {
        return isSword(s.getMainHandItem()) || s.count(MinerGear::isSword) > 0;
    }

    /** A trip to the nearest chest holding something he lacks (sword, armour piece, shield), or null when he has all or the storage has nothing. */
    static @Nullable Task trip(MinerJob job, SettlerEntity s) {
        long now = s.level().getGameTime();
        if (NEXT.getOrDefault(s, 0L) > now) return null;
        NEXT.put(s, now + Balance.MINER_GEAR_RETRY_TICKS);
        if (!hasSword(s)) {
            BlockPos chest = bestChest(job, s, MinerGear::isSword);
            if (chest != null) {
                s.setStatus("fetching_armor");
                return new ContainerTrip(chest, (who, c) -> {
                    ToolKit.takeBest(who, c, MinerGear::isSword);
                });
            }
        }
        for (EquipmentSlot slot : ARMOR) {
            if (!s.getItemBySlot(slot).isEmpty()) continue;
            BlockPos chest = bestChest(job, s, st -> allowedArmor(st) && slotOf(st) == slot);
            if (chest != null) {
                s.setStatus("fetching_armor");
                return new ContainerTrip(chest, MinerGear::equipAll);
            }
        }
        if (s.getOffhandItem().isEmpty()) {
            BlockPos chest = bestChest(job, s, st -> st.is(Items.SHIELD));
            if (chest != null) {
                s.setStatus("fetching_armor");
                return new ContainerTrip(chest, (who, c) -> {
                    ItemStack shield = takeBestOf(c, st -> st.is(Items.SHIELD));
                    if (!shield.isEmpty()) who.setItemSlot(EquipmentSlot.OFFHAND, shield);
                });
            }
        }
        return null;
    }

    /** The chest (post chest first, then the warehouse) holding the best matching piece; the nearest one on a tie. */
    private static @Nullable BlockPos bestChest(MinerJob job, SettlerEntity s, java.util.function.Predicate<ItemStack> want) {
        if (!(s.level() instanceof net.minecraft.server.level.ServerLevel sl)) return null;
        BlockPos best = null;
        long bestScore = -1;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : job.dropOffs()) {
            if (!(sl.getBlockEntity(p) instanceof Container c)) continue;
            long sc = -1;
            for (int i = 0; i < c.getContainerSize(); i++) if (want.test(c.getItem(i))) sc = Math.max(sc, ToolKit.score(c.getItem(i)));
            double d = p.distSqr(s.blockPosition());
            if (sc >= 0 && (sc > bestScore || (sc == bestScore && d < bestDist))) { bestScore = sc; bestDist = d; best = p; }
        }
        return best;
    }

    /** Test hook: the next gear look-up may happen at once. */
    public static void resetCooldown(SettlerEntity s) {
        NEXT.remove(s);
    }

    private static void equipAll(SettlerEntity s, Container c) {
        for (EquipmentSlot slot : ARMOR) {
            if (!s.getItemBySlot(slot).isEmpty()) continue;
            ItemStack piece = takeBestOf(c, st -> allowedArmor(st) && slotOf(st) == slot);
            if (!piece.isEmpty()) s.setItemSlot(slot, piece);
        }
    }

    /** Removes one item (the sturdiest of the matches) from the container. */
    private static ItemStack takeBestOf(Container c, java.util.function.Predicate<ItemStack> want) {
        int best = -1;
        long bestScore = -1;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (!want.test(st)) continue;
            long sc = ToolKit.score(st);
            if (sc > bestScore) { bestScore = sc; best = i; }
        }
        if (best < 0) return ItemStack.EMPTY;
        ItemStack out = c.removeItem(best, 1);
        c.setChanged();
        return out;
    }
}
