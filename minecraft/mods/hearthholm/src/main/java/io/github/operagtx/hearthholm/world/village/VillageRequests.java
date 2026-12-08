package io.github.operagtx.hearthholm.world.village;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.world.fort.FortLoot;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Random;

/** Wave G3: neighbour village periodic supply requests with timer, relation gain/loss, marks, and rare blueprint scrolls. */
public final class VillageRequests {
    private record ReqTemplate(Item item, int count, int marks) {}

    private VillageRequests() {}

    private static List<ReqTemplate> pool(VillageKind kind) {
        return switch (kind) {
            case FOREST -> List.of(
                    new ReqTemplate(Items.IRON_INGOT, 6, 10),
                    new ReqTemplate(Items.BREAD, 12, 9),
                    new ReqTemplate(Items.WHEAT, 24, 9),
                    new ReqTemplate(Items.LANTERN, 4, 11)
            );
            case FISHING -> List.of(
                    new ReqTemplate(Items.WHEAT, 24, 9),
                    new ReqTemplate(Items.BREAD, 12, 10),
                    new ReqTemplate(Items.LANTERN, 4, 11),
                    new ReqTemplate(ModItems.CLOTH, 4, 12)
            );
            case MINING -> List.of(
                    new ReqTemplate(Items.BREAD, 14, 10),
                    new ReqTemplate(ModItems.CLOTH, 4, 12),
                    new ReqTemplate(Items.COOKED_COD, 12, 11),
                    new ReqTemplate(Items.TORCH, 32, 10)
            );
        };
    }

    public static void ensureActiveRequest(ServerLevel level, VillageData v, NeighbourState state) {
        if (v.isRuins()) return;
        if (!v.extra.reqItemId.isEmpty() && v.extra.reqCount > 0) return;

        long day = SettlementService.day(level);
        Random rnd = new Random(level.getSeed() ^ v.id.getMostSignificantBits() ^ day * 31L);
        List<ReqTemplate> candidates = pool(v.kind);
        ReqTemplate pick = candidates.get(rnd.nextInt(candidates.size()));
        boolean winter = io.github.operagtx.hearthholm.world.Seasons.season(level) == io.github.operagtx.hearthholm.world.Seasons.Season.WINTER;
        boolean famine = rnd.nextInt(100) < (winter ? Balance.VILLAGE_FAMINE_CHANCE_WINTER : Balance.VILLAGE_FAMINE_CHANCE);   // wave W6
        if (famine) {
            List<ReqTemplate> hunger = famine(v.kind);
            pick = hunger.get(rnd.nextInt(hunger.size()));
        }

        v.extra.reqItemId = BuiltInRegistries.ITEM.getKey(pick.item).toString();
        v.extra.reqCount = pick.count;
        v.extra.reqMarks = pick.marks;
        v.extra.reqScroll = rnd.nextInt(100) < 35;
        v.extra.reqDeadlineDay = day + Balance.VILLAGE_REQUEST_DAYS;
        state.setDirty();
        if (famine) announceFamine(level, v, pick);
    }

    /** Wave W6: a famine asks for a lot of one food and pays well (marks >= {@code VILLAGE_FAMINE_MARKS} mark it as one). */
    private static List<ReqTemplate> famine(VillageKind kind) {
        int m = Balance.VILLAGE_FAMINE_MARKS;
        return switch (kind) {
            case FOREST -> List.of(new ReqTemplate(Items.BREAD, 40, m + 6), new ReqTemplate(Items.BAKED_POTATO, 48, m + 4));
            case FISHING -> List.of(new ReqTemplate(Items.BREAD, 40, m + 6), new ReqTemplate(Items.COOKED_BEEF, 24, m + 8));
            case MINING -> List.of(new ReqTemplate(Items.BREAD, 48, m + 8), new ReqTemplate(Items.COOKED_COD, 32, m + 6),
                    new ReqTemplate(Items.BAKED_POTATO, 48, m + 4));
        };
    }

    public static boolean isFamine(VillageData v) {
        return v.extra.reqCount > 0 && v.extra.reqMarks >= Balance.VILLAGE_FAMINE_MARKS;
    }

    /** Test counter. */
    public static int faminesAnnounced;

    private static void announceFamine(ServerLevel level, VillageData v, ReqTemplate pick) {
        Component msg = Component.translatable("message.hearthholm.village_famine", v.displayName(), pick.count,
                new ItemStack(pick.item).getHoverName(), pick.marks).withStyle(ChatFormatting.GOLD);
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (!s.dimension.equals(level.dimension())) continue;
            if (NeighbourState.horizDist(s.center, v.center) <= Balance.VILLAGE_NEIGHBOUR_RADIUS) SettlementService.notify(level, s, msg);
        }
        faminesAnnounced++;
    }

    public static void tickRequestExpiry(ServerLevel level, VillageData v, NeighbourState state) {
        if (v.isRuins() || v.extra.reqItemId.isEmpty() || v.extra.reqCount <= 0) return;
        long day = SettlementService.day(level);
        if (day <= v.extra.reqDeadlineDay) return;

        Component msg = Component.translatable("message.hearthholm.village_req_expired", v.displayName())
                .withStyle(ChatFormatting.YELLOW);
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (!s.dimension.equals(level.dimension())) continue;
            if (NeighbourState.horizDist(s.center, v.center) <= Balance.VILLAGE_NEIGHBOUR_RADIUS) {
                v.addRelation(s.id, -5);
                VillageAlliance.checkAllianceBreak(level, v, s, state);
                SettlementService.notify(level, s, msg);
            }
        }
        clearRequest(v);
        state.setDirty();
    }

    public static ItemStack requestStack(VillageData v) {
        if (v.extra.reqItemId.isEmpty() || v.extra.reqCount <= 0) return ItemStack.EMPTY;
        Identifier id = Identifier.tryParse(v.extra.reqItemId);
        if (id == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(id).map(h -> h.value()).orElse(Items.AIR);
        if (item == Items.AIR) return ItemStack.EMPTY;
        return new ItemStack(item, v.extra.reqCount);
    }

    public static boolean fulfill(ServerPlayer player, ServerLevel level, VillageData v,
                                  @Nullable Settlement s, NeighbourState state) {
        if (v.isRuins()) return false;
        ItemStack need = requestStack(v);
        if (need.isEmpty()) return false;
        if (VillageTrade.countPlainItem(player.getInventory(), need.getItem()) < need.getCount()) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.village_need_items").withStyle(ChatFormatting.RED));
            return false;
        }
        VillageTrade.takePlainItem(player.getInventory(), need.getItem(), need.getCount());

        int relGain = isFamine(v) ? Balance.VILLAGE_FAMINE_RELATION : 12;   // wave W6: help in a famine is remembered
        if (s != null) {
            v.addRelation(s.id, relGain);
            v.extra.helpedSettlements.add(s.id);
        }
        int marks = Math.max(1, v.extra.reqMarks);
        VillageTrade.giveStack(player, level, new ItemStack(ModItems.HEARTH_MARK, marks));
        if (v.extra.reqScroll) {
            VillageTrade.giveStack(player, level, FortLoot.makeBlueprintScroll(level.getRandom()));
        }

        clearRequest(v);
        state.setDirty();
        level.playSound(null, player.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.0f, 1.1f);
        player.sendSystemMessage(Component.translatable("message.hearthholm.village_req_done",
                v.displayName(), relGain, marks).withStyle(ChatFormatting.GREEN));
        return true;
    }

    private static void clearRequest(VillageData v) {
        v.extra.reqItemId = "";
        v.extra.reqCount = 0;
        v.extra.reqMarks = 0;
        v.extra.reqScroll = false;
        v.extra.reqDeadlineDay = -1;
    }
}
