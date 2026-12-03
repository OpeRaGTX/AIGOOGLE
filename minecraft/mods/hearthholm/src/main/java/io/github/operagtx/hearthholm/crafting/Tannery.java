package io.github.operagtx.hearthholm.crafting;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Wave R1: the carpenter is also the town's leather worker. Without anybody ordering it, it turns rabbit hides into leather,
 * sews leather armour for fighters who have nothing in that slot (up to {@link Balance#TANNER_ARMOR_MAX} pieces of a kind in
 * the warehouse) and makes saddles for cavalry without one. Orders only appear when the materials are already there, so they
 * never show up as "stuck" on the board.
 */
public final class Tannery {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Item[] PIECES = {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS};
    private static final int[] COST = {5, 8, 7, 4};

    private Tannery() {}

    /** Leather goods the carpenter may make (also on the order board). */
    public static List<Item> catalog() {
        return List.of(Items.LEATHER, Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS,
                Items.SADDLE, Items.ITEM_FRAME, Items.BOOK, Items.BUNDLE);
    }

    public static List<Settlement.Order> orders(ServerLevel level, Settlement st, Map<Item, Integer> stock) {
        List<Settlement.Order> out = new ArrayList<>();
        int hides = stock.getOrDefault(Items.RABBIT_HIDE, 0);
        int leather = stock.getOrDefault(Items.LEATHER, 0);
        if (hides >= 4) out.add(new Settlement.Order(Items.LEATHER, leather + hides / 4));
        List<SettlerEntity> town = level.getEntitiesOfClass(SettlerEntity.class, new AABB(st.center).inflate(st.radius() + 24, 64, st.radius() + 24),
                e -> st.id.equals(e.settlementId()) && e.isAlive());
        int budget = leather;
        for (int i = 0; i < SLOTS.length; i++) {
            int bare = 0;
            for (SettlerEntity e : town) if (e.isCombatant() && e.getItemBySlot(SLOTS[i]).isEmpty()) bare++;
            int target = Math.min(Balance.TANNER_ARMOR_MAX, bare);
            int have = stock.getOrDefault(PIECES[i], 0);
            if (target <= have || budget < COST[i]) continue;
            budget -= COST[i];
            out.add(new Settlement.Order(PIECES[i], target));
        }
        int riders = 0;
        for (SettlerEntity e : town)
            if (e.profession().id().equals(Professions.CAVALRYMAN_ID) && e.count(s -> s.is(Items.SADDLE)) == 0) riders++;
        int saddles = stock.getOrDefault(Items.SADDLE, 0);
        if (riders > saddles && budget >= 3 && stock.getOrDefault(Items.IRON_INGOT, 0) > 0)
            out.add(new Settlement.Order(Items.SADDLE, Math.min(riders, Balance.TANNER_ARMOR_MAX)));
        return out;
    }
}
