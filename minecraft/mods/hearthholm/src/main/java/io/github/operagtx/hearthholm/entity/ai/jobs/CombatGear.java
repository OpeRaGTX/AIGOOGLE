package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.Equippable;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.WeakHashMap;

/** Guards and warriors pick up a weapon and missing armour pieces from the warehouse. */
final class CombatGear {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final WeakHashMap<SettlerEntity, Long> NEXT = new WeakHashMap<>();

    private CombatGear() {}

    static @Nullable Task trip(SiteJob job, SettlerEntity s) {
        Task tool = job.toolTrip();
        if (tool != null) return tool;
        long now = s.level().getGameTime();
        if (NEXT.getOrDefault(s, 0L) > now) return null;
        NEXT.put(s, now + 2400);
        for (EquipmentSlot slot : ARMOR) {
            if (!s.getItemBySlot(slot).isEmpty()) continue;
            BlockPos chest = job.findWith(job.storage(), st -> fits(st, slot));
            if (chest != null) {
                s.setStatus("fetching_armor");
                return new ContainerTrip(chest, CombatGear::equipAll);
            }
        }
        // wave L1: guards, warriors and their promotions carry a shield in the off hand when the storage has one
        if (meleeRole(s) && s.getOffhandItem().isEmpty()) {
            BlockPos chest = job.findWith(job.storage(), st -> st.is(Items.SHIELD));
            if (chest != null) {
                s.setStatus("fetching_armor");
                return new ContainerTrip(chest, (who, c) -> {
                    ItemStack shield = Storage.take(List.of(c), st -> st.is(Items.SHIELD), 1);
                    if (!shield.isEmpty()) who.setItemSlot(EquipmentSlot.OFFHAND, shield);
                });
            }
        }
        return null;
    }

    /** Monster food drops that should always be handed into the warehouse rather than kept as rations. */
    public static boolean isMobFoodDrop(ItemStack st) {
        return st.is(Items.ROTTEN_FLESH)
                || st.is(Items.SPIDER_EYE)
                || st.is(Items.POISONOUS_POTATO)
                || st.is(Items.PUFFERFISH);
    }

    /** What a fighter keeps in the pockets when carrying loot home: weapons, armour, shield, arrows (for shooters), real food, salves, saddle (for cavalry). */
    static boolean keep(SettlerEntity s, ItemStack st) {
        return (io.github.operagtx.hearthholm.core.Professions.isShooter(s.professionId()) && st.is(Items.ARROW))
                || s.profession().isTool(st)
                || st.is(Items.SHIELD)
                || (s.professionId().equals(io.github.operagtx.hearthholm.core.Professions.CAVALRYMAN_ID)
                        && (st.is(Items.SADDLE) || st.is(Items.LEAD)))
                || st.has(DataComponents.EQUIPPABLE)
                || (st.has(DataComponents.FOOD) && !isMobFoodDrop(st))
                || st.is(io.github.operagtx.hearthholm.registry.ModItems.HEALING_SALVE);
    }

    /** The roles that fight in melee and so use a shield (archers and crossbowmen need a free hand for the string). */
    private static boolean meleeRole(SettlerEntity s) {
        String p = s.professionId().getPath();
        return p.equals("guard") || p.equals("warrior") || p.equals("knight") || p.equals("cavalryman");
    }

    private static boolean fits(ItemStack st, EquipmentSlot slot) {
        Equippable eq = st.get(DataComponents.EQUIPPABLE);
        return eq != null && eq.slot() == slot;
    }

    private static void equipAll(SettlerEntity s, Container c) {
        for (EquipmentSlot slot : ARMOR) {
            if (!s.getItemBySlot(slot).isEmpty()) continue;
            ItemStack piece = Storage.take(List.of(c), st -> fits(st, slot), 1);
            if (!piece.isEmpty()) s.setItemSlot(slot, piece);
        }
    }
}
