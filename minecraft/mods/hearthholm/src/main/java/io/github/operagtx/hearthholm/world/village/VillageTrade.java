package io.github.operagtx.hearthholm.world.village;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Wave G3: village-specific barter catalog (buy & sell for hearth marks) with weekly stock and relation discounts. */
public final class VillageTrade {
    private record CatalogEntry(String id, boolean buyFromVillage, Item item, int count, int baseMarks, int maxStock) {}

    public record TradeLine(int index, boolean buyFromVillage, ItemStack stack, int marks, int stockLeft, int maxStock) {}

    private VillageTrade() {}

    private static List<CatalogEntry> catalog(VillageKind kind) {
        return switch (kind) {
            case FOREST -> List.of(
                    new CatalogEntry("f_logs", true, Items.SPRUCE_LOG, 16, 3, 8),
                    new CatalogEntry("f_planks", true, Items.SPRUCE_PLANKS, 32, 3, 8),
                    new CatalogEntry("f_saplings", true, Items.SPRUCE_SAPLING, 8, 2, 6),
                    new CatalogEntry("f_charcoal", true, Items.CHARCOAL, 16, 3, 6),
                    new CatalogEntry("f_sell_iron", false, Items.IRON_INGOT, 4, 4, 6),
                    new CatalogEntry("f_sell_raw_iron", false, Items.RAW_IRON, 8, 4, 4),
                    new CatalogEntry("f_sell_masonry", false, ModItems.MASONRY_GOODS, 1, 2, 8),
                    new CatalogEntry("f_sell_smithy", false, ModItems.SMITHY_GOODS, 1, 2, 8),
                    new CatalogEntry("f_sell_tailor", false, ModItems.TAILORING_GOODS, 1, 2, 8)
            );
            case FISHING -> List.of(
                    new CatalogEntry("w_cod", true, Items.COOKED_COD, 12, 3, 8),
                    new CatalogEntry("w_salmon", true, Items.COOKED_SALMON, 8, 3, 8),
                    new CatalogEntry("w_string", true, Items.STRING, 16, 3, 6),
                    new CatalogEntry("w_ink", true, Items.INK_SAC, 8, 3, 6),
                    new CatalogEntry("w_sell_wheat", false, Items.WHEAT, 24, 3, 6),
                    new CatalogEntry("w_sell_bread", false, Items.BREAD, 12, 3, 6),
                    new CatalogEntry("w_sell_carpentry", false, ModItems.CARPENTRY_GOODS, 1, 2, 8),
                    new CatalogEntry("w_sell_weaving", false, ModItems.WEAVING_GOODS, 1, 2, 8),
                    new CatalogEntry("w_sell_tailor", false, ModItems.TAILORING_GOODS, 1, 2, 8)
            );
            case MINING -> List.of(
                    new CatalogEntry("m_bricks", true, Items.STONE_BRICKS, 32, 3, 8),
                    new CatalogEntry("m_coal", true, Items.COAL, 16, 3, 8),
                    new CatalogEntry("m_iron", true, Items.IRON_INGOT, 4, 5, 5),
                    new CatalogEntry("m_copper", true, Items.COPPER_INGOT, 8, 3, 6),
                    new CatalogEntry("m_sell_bread", false, Items.BREAD, 12, 3, 6),
                    new CatalogEntry("m_sell_cloth", false, ModItems.CLOTH, 4, 5, 4),
                    new CatalogEntry("m_sell_carpentry", false, ModItems.CARPENTRY_GOODS, 1, 2, 8),
                    new CatalogEntry("m_sell_masonry", false, ModItems.MASONRY_GOODS, 1, 2, 8),
                    new CatalogEntry("m_sell_smithy", false, ModItems.SMITHY_GOODS, 1, 2, 8),
                    new CatalogEntry("m_sell_weaving", false, ModItems.WEAVING_GOODS, 1, 2, 8)
            );
        };
    }

    public static void ensureWeeklyStock(ServerLevel level, VillageData v, NeighbourState state) {
        long week = Math.floorDiv(SettlementService.day(level), 7L);
        if (v.extra.lastStockWeek != week) {
            v.extra.lastStockWeek = week;
            v.extra.stockBought.clear();
            state.setDirty();
        }
    }

    /** WAR3: what raiders carry off - the stock the village sells (logs, fish, ore by kind) still left this week;
     *  {@code take} empties it until the weekly refill. */
    public static List<ItemStack> raidStock(ServerLevel level, VillageData v, NeighbourState state, boolean take) {
        ensureWeeklyStock(level, v, state);
        List<ItemStack> out = new ArrayList<>();
        for (CatalogEntry e : catalog(v.kind)) {
            if (!e.buyFromVillage) continue;
            int left = Math.max(0, e.maxStock - v.extra.stockBought.getOrDefault(e.id, 0));
            int n = left * e.count;
            while (n > 0) {
                int k = Math.min(n, e.item.getDefaultMaxStackSize());
                out.add(new ItemStack(e.item, k));
                n -= k;
            }
            if (take) v.extra.stockBought.put(e.id, e.maxStock);
        }
        if (take) state.setDirty();
        return out;
    }

    public static boolean isTradeBlocked(VillageData v, @Nullable Settlement s) {
        if (v.isRuins()) return true;
        if (s == null) return false;
        int rel = v.relation(s.id);
        return rel < Balance.VILLAGE_TRADE_MIN_RELATION && !v.extra.helpedSettlements.contains(s.id);
    }

    public static int adjustedMarks(int baseMarks, boolean buyFromVillage, int relation, boolean ally) {
        if (!buyFromVillage) return baseMarks;
        int pct = 100;
        if (relation >= 40) pct -= 10;
        if (ally) pct -= 10;
        return Math.max(1, (baseMarks * pct + 50) / 100);
    }

    public static List<TradeLine> offersFor(ServerLevel level, VillageData v, @Nullable Settlement s, NeighbourState state) {
        ensureWeeklyStock(level, v, state);
        int rel = s != null ? v.relation(s.id) : Balance.VILLAGE_RELATION_START;
        boolean ally = s != null && v.isAlly(s.id);
        List<CatalogEntry> entries = catalog(v.kind);
        List<TradeLine> out = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            CatalogEntry e = entries.get(i);
            int used = v.extra.stockBought.getOrDefault(e.id, 0);
            int left = Math.max(0, e.maxStock - used);
            int marks = adjustedMarks(e.baseMarks, e.buyFromVillage, rel, ally);
            out.add(new TradeLine(i, e.buyFromVillage, new ItemStack(e.item, e.count), marks, left, e.maxStock));
        }
        return out;
    }

    public static boolean executeTrade(ServerPlayer player, ServerLevel level, VillageData v,
                                       @Nullable Settlement s, int index, NeighbourState state) {
        if (v.isRuins()) {
            player.sendSystemMessage(Component.translatable("gui.hearthholm.village.ruins").withStyle(ChatFormatting.RED));
            return false;
        }
        if (s != null && io.github.operagtx.hearthholm.town.war.War.villageRefusesTrade(level.getServer(), v.id, s.id)) {   // WAR3: a looted village remembers
            player.sendSystemMessage(Component.translatable("message.hearthholm.war_village_grudge").withStyle(ChatFormatting.RED));
            return false;
        }
        if (isTradeBlocked(v, s)) {
            player.sendSystemMessage(Component.translatable("gui.hearthholm.village.trade_blocked",
                    s == null ? 0 : v.relation(s.id)).withStyle(ChatFormatting.RED));
            return false;
        }
        ensureWeeklyStock(level, v, state);
        List<CatalogEntry> entries = catalog(v.kind);
        if (index < 0 || index >= entries.size()) return false;
        CatalogEntry entry = entries.get(index);
        int used = v.extra.stockBought.getOrDefault(entry.id, 0);
        if (used >= entry.maxStock) return false;

        int rel = s != null ? v.relation(s.id) : Balance.VILLAGE_RELATION_START;
        boolean ally = s != null && v.isAlly(s.id);
        int marks = adjustedMarks(entry.baseMarks, entry.buyFromVillage, rel, ally);
        Inventory inv = player.getInventory();

        if (entry.buyFromVillage) {
            if (countPlainItem(inv, ModItems.HEARTH_MARK) < marks) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.village_need_marks").withStyle(ChatFormatting.RED));
                return false;
            }
            takePlainItem(inv, ModItems.HEARTH_MARK, marks);
            giveStack(player, level, new ItemStack(entry.item, entry.count));
        } else {
            if (countPlainItem(inv, entry.item) < entry.count) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.village_need_items").withStyle(ChatFormatting.RED));
                return false;
            }
            takePlainItem(inv, entry.item, entry.count);
            giveStack(player, level, new ItemStack(ModItems.HEARTH_MARK, marks));
        }

        v.extra.stockBought.put(entry.id, used + 1);
        v.extra.tradeCounter++;
        if (s != null && v.extra.tradeCounter % 3 == 0) {
            v.addRelation(s.id, 1);
        }
        state.setDirty();
        level.playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.15f);
        player.sendSystemMessage(Component.translatable("message.hearthholm.village_trade_ok", v.displayName()).withStyle(ChatFormatting.GREEN));
        return true;
    }

    public static int countPlainItem(Inventory inv, Item item) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(item) && !st.has(DataComponents.CUSTOM_DATA)) {
                total += st.getCount();
            }
        }
        return total;
    }

    public static boolean takePlainItem(Inventory inv, Item item, int amount) {
        if (countPlainItem(inv, item) < amount) return false;
        int rem = amount;
        for (int i = 0; i < inv.getContainerSize() && rem > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(item) && !st.has(DataComponents.CUSTOM_DATA)) {
                int take = Math.min(rem, st.getCount());
                st.shrink(take);
                rem -= take;
            }
        }
        inv.setChanged();
        return true;
    }

    public static void giveStack(ServerPlayer player, ServerLevel level, ItemStack stack) {
        ItemStack copy = stack.copy();
        if (!player.getInventory().add(copy)) {
            player.spawnAtLocation(level, copy);
        }
        player.getInventory().setChanged();
    }
}
