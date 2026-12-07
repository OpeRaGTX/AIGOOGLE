package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.equipment.Equippable;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.WeakHashMap;

/** Guards and warriors pick up and upgrade to the best weapon and armour pieces from the post chests or warehouse. */
public final class CombatGear {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final WeakHashMap<SettlerEntity, Long> NEXT = new WeakHashMap<>();

    private CombatGear() {}

    public static void resetCooldown(SettlerEntity s) {
        NEXT.remove(s);
    }

    static @Nullable Task trip(SiteJob job, SettlerEntity s) {
        Task tool = job.toolTrip();
        if (tool != null) return tool;
        long now = s.level().getGameTime();
        if (NEXT.getOrDefault(s, 0L) > now) return null;
        NEXT.put(s, now + 2400);

        List<BlockPos> chests = job.dropOffs();
        if (meleeRole(s) && !s.getMainHandItem().is(ItemTags.SPEARS)
                && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(s.getMainHandItem())) {
            int curMax = s.profession().isTool(s.getMainHandItem()) ? s.getMainHandItem().getMaxDamage() : -1;
            BlockPos weaponChest = ToolKit.findBestChest(s, chests,
                    st -> s.profession().isTool(st) && st.getMaxDamage() > curMax);
            if (weaponChest != null) {
                s.setStatus("fetching_tool");
                return new ContainerTrip(weaponChest, (who, c) -> upgradeWeapon(who, c));
            }
        }
        for (EquipmentSlot slot : ARMOR) {
            ItemStack equipped = s.getItemBySlot(slot);
            if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(equipped)) continue;
            long curTier = armorTierScore(equipped);
            BlockPos chest = bestArmorChest(s, chests, slot, curTier);
            if (chest != null) {
                s.setStatus("fetching_armor");
                return new ContainerTrip(chest, CombatGear::equipAll);
            }
        }
        // wave W2: after "Dual wielding" a spare sword or axe goes into the off hand; the shield goes back to the chest
        if (meleeRole(s) && io.github.operagtx.hearthholm.combat.DualWield.isWeapon(s.getMainHandItem())
                && !io.github.operagtx.hearthholm.combat.DualWield.isWeapon(s.getOffhandItem())
                && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(s.getOffhandItem())
                && io.github.operagtx.hearthholm.combat.DualWield.allowed(s)) {
            BlockPos chest = job.findWith(chests, CombatGear::spareBlade);
            if (chest != null) {
                s.setStatus("fetching_tool");
                return new ContainerTrip(chest, CombatGear::takeSecondBlade);
            }
        }
        // wave L1: guards, warriors and their promotions carry a shield in the off hand when the storage has one
        if (meleeRole(s) && s.getOffhandItem().isEmpty()) {
            BlockPos chest = job.findWith(chests, st -> st.is(Items.SHIELD) && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(st));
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

    /** What a fighter keeps in the pockets when carrying loot home: weapons, armour, shield, arrows (for shooters), real food, salves, saddle (for cavalry), and masterpieces. */
    static boolean keep(SettlerEntity s, ItemStack st) {
        return io.github.operagtx.hearthholm.crafting.Masterpieces.is(st)
                || (io.github.operagtx.hearthholm.core.Professions.isShooter(s.professionId()) && st.is(Items.ARROW))
                || s.profession().isTool(st)
                || st.is(Items.SHIELD)
                || (s.professionId().equals(io.github.operagtx.hearthholm.core.Professions.CAVALRYMAN_ID)
                        && (st.is(Items.SADDLE) || st.is(Items.LEAD)))
                || st.has(DataComponents.EQUIPPABLE)
                || (st.has(DataComponents.FOOD) && !isMobFoodDrop(st))
                || st.is(io.github.operagtx.hearthholm.registry.ModItems.HEALING_SALVE);
    }

    private static boolean spareBlade(ItemStack st) {
        return io.github.operagtx.hearthholm.combat.DualWield.isWeapon(st) && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(st);
    }

    /** W2: the most durable spare blade of {@code c} into the off hand; what was there goes into the chest (or the swap is skipped). */
    public static void takeSecondBlade(SettlerEntity who, net.minecraft.world.Container c) {
        int best = -1;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (spareBlade(st) && (best < 0 || st.getMaxDamage() > c.getItem(best).getMaxDamage())) best = i;
        }
        if (best < 0) return;
        ItemStack old = who.getOffhandItem();
        ItemStack blade = c.getItem(best).split(1);
        if (!old.isEmpty()) {
            ItemStack left = Storage.insert(List.of(c), old.copy());
            if (!left.isEmpty()) {   // no room for the shield: put the blade back
                Storage.insert(List.of(c), blade);
                c.setChanged();
                return;
            }
        }
        who.setItemSlot(EquipmentSlot.OFFHAND, blade);
        c.setChanged();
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

    /** Ranks armour material strictly (netherite > shard > diamond > iron > chainmail > gold > leather), keeping gifted masterpieces unbeatable. */
    public static long armorTierScore(ItemStack st) {
        if (st.isEmpty()) return -1;
        ItemAttributeModifiers mods = st.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double armor = 0.0, toughness = 0.0;
        for (ItemAttributeModifiers.Entry entry : mods.modifiers()) {
            if (entry.attribute().equals(Attributes.ARMOR)) armor += entry.modifier().amount();
            else if (entry.attribute().equals(Attributes.ARMOR_TOUGHNESS)) toughness += entry.modifier().amount();
        }
        long bonus = io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) ? 1_000_000L : 0L;
        return bonus + Math.round(armor * 1000.0 + toughness * 200.0) + st.getMaxDamage();
    }

    private static long armorScore(ItemStack st) {
        return armorTierScore(st) * 10000L + Math.max(0, st.getMaxDamage() - st.getDamageValue());
    }

    private static @Nullable BlockPos bestArmorChest(SettlerEntity s, List<BlockPos> chests, EquipmentSlot slot, long minTier) {
        if (!(s.level() instanceof ServerLevel sl)) return null;
        BlockPos best = null;
        long bestScore = -1;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : chests) {
            if (!(sl.getBlockEntity(p) instanceof Container c)) continue;
            long sc = -1;
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(st)) continue;
                if (fits(st, slot) && armorTierScore(st) > minTier) {
                    sc = Math.max(sc, armorScore(st));
                }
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

    private static void upgradeWeapon(SettlerEntity s, Container c) {
        if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(s.getMainHandItem())) return;
        int curMax = s.profession().isTool(s.getMainHandItem()) ? s.getMainHandItem().getMaxDamage() : -1;
        int best = -1;
        long bestScore = -1;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) || !s.profession().isTool(st) || st.getMaxDamage() <= curMax) continue;
            long sc = ToolKit.score(st);
            if (sc > bestScore) { bestScore = sc; best = i; }
        }
        if (best < 0) return;
        ItemStack next = c.removeItem(best, 1);
        c.setChanged();
        ItemStack old = s.getMainHandItem();
        s.setItemSlot(EquipmentSlot.MAINHAND, next);
        if (!old.isEmpty()) {
            ItemStack rest = Storage.insert(c, old);
            if (!rest.isEmpty()) s.store(rest);
        }
    }

    private static void equipAll(SettlerEntity s, Container c) {
        for (EquipmentSlot slot : ARMOR) {
            ItemStack cur = s.getItemBySlot(slot);
            if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(cur)) continue;
            long curTier = armorTierScore(cur);
            int best = -1;
            long bestScore = -1;
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) || !fits(st, slot) || armorTierScore(st) <= curTier) continue;
                long sc = armorScore(st);
                if (sc > bestScore) { bestScore = sc; best = i; }
            }
            if (best < 0) continue;
            ItemStack piece = c.removeItem(best, 1);
            c.setChanged();
            s.setItemSlot(slot, piece);
            if (!cur.isEmpty()) {
                ItemStack rest = Storage.insert(c, cur);
                if (!rest.isEmpty()) s.store(rest);
            }
        }
    }
}
