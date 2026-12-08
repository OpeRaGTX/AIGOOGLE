package io.github.operagtx.hearthholm.world.fort;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.expedition.ExpeditionRewards;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Wave G2: fills fort chests once on build and handles rare blueprint scrolls dropped by captains/warcamps. */
public final class FortLoot {
    public static final ResourceKey<LootTable> LT_CAMP = table("fort/camp");
    public static final ResourceKey<LootTable> LT_FORT = table("fort/fort");
    public static final ResourceKey<LootTable> LT_DOJO = table("fort/dojo");   // wave W9
    public static final ResourceKey<LootTable> LT_CAPTAIN = table("fort/captain");
    public static final ResourceKey<LootTable> LT_WARCAMP = table("fort/warcamp");
    public static final String SCROLL_KEY = "hh_blueprint_scroll";

    private FortLoot() {}

    private static ResourceKey<LootTable> table(String path) {
        return ResourceKey.create(Registries.LOOT_TABLE, Hearthholm.id(path));
    }

    public static ResourceKey<LootTable> tableForKind(String kind) {
        return switch (kind) {
            case "captain" -> LT_CAPTAIN;
            case "warcamp" -> LT_WARCAMP;
            case "fort" -> LT_FORT;
            case "dojo" -> LT_DOJO;
            default -> LT_CAMP;
        };
    }

    /** Fills all fort chests listed in {@code meta} exactly once when the fort is built. */
    public static void fillChests(ServerLevel level, FortData fort, Blueprint bp, JsonObject meta) {
        JsonArray chests = meta.getAsJsonArray("chests");
        if (chests == null) return;
        RandomSource rnd = RandomSource.create(level.getSeed() ^ fort.stake.asLong());
        for (JsonElement el : chests) {
            JsonObject obj = el.getAsJsonObject();
            JsonArray p = obj.getAsJsonArray("pos");
            String kind = obj.get("kind").getAsString();
            BlockPos pos = bp.toWorld(fort.stake, fort.facing, p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt());
            if (!(level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity be)) continue;
            be.setLootTable(tableForKind(kind), level.getSeed() ^ pos.asLong());
            be.unpackLootTable(null);

            int scrollChance = "warcamp".equals(kind) ? Balance.FORT_WARCAMP_SCROLL_PERCENT
                    : "captain".equals(kind) ? Balance.FORT_CAPTAIN_SCROLL_PERCENT : 0;
            if (scrollChance > 0 && rnd.nextInt(100) < scrollChance) {
                insertIntoFirstEmpty(be, makeBlueprintScroll(rnd));
            }
            be.setChanged();
        }
    }

    private static void insertIntoFirstEmpty(RandomizableContainerBlockEntity be, ItemStack stack) {
        for (int i = 0; i < be.getContainerSize(); i++) {
            if (be.getItem(i).isEmpty()) {
                be.setItem(i, stack);
                return;
            }
        }
        be.setItem(0, stack);
    }

    public static ItemStack makeBlueprintScroll(RandomSource rnd) {
        List<String> plans = ExpeditionRewards.RARE_BLUEPRINT_IDS;
        String plan = plans.get(rnd.nextInt(plans.size()));
        return makeBlueprintScroll(plan);
    }

    public static ItemStack makeBlueprintScroll(String planId) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.CUSTOM_NAME, Component.translatable("item.hearthholm.blueprint_scroll",
                Component.translatable("blueprint.hearthholm." + planId)).withStyle(ChatFormatting.GOLD));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        CompoundTag tag = new CompoundTag();
        tag.putString(SCROLL_KEY, planId);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    /** Handles right-clicking a blueprint scroll from a fort chest; returns SUCCESS if the item was a scroll. */
    public static InteractionResult tryUseScroll(ServerPlayer player, ServerLevel level, ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null || cd.isEmpty()) return InteractionResult.PASS;
        CompoundTag tag = cd.copyTag();
        String planId = tag.getStringOr(SCROLL_KEY, "");
        if (planId.isEmpty()) return InteractionResult.PASS;

        Settlement s = nearestManaged(level, player);
        if (s == null) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.scroll_no_settlement").withStyle(ChatFormatting.RED));
            return InteractionResult.FAIL;
        }
        Component planName = Component.translatable("blueprint.hearthholm." + planId);
        if (!s.civic.unlocked.contains(planId)) {
            s.civic.unlocked.add(planId);
            player.sendSystemMessage(Component.translatable("message.hearthholm.scroll_unlocked", planName).withStyle(ChatFormatting.GOLD));
        } else {
            int bonusMarks = 15;
            ItemStack marks = new ItemStack(ModItems.HEARTH_MARK, bonusMarks);
            if (!player.getInventory().add(marks)) player.spawnAtLocation(level, marks);
            player.sendSystemMessage(Component.translatable("message.hearthholm.scroll_already_open", planName, bonusMarks).withStyle(ChatFormatting.YELLOW));
        }
        if (!player.isCreative()) stack.shrink(1);
        level.playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.7f, 1.2f);
        SettlementService.manager(level).setDirty();
        return InteractionResult.SUCCESS;
    }

    private static @Nullable Settlement nearestManaged(ServerLevel level, ServerPlayer player) {
        Settlement best = null;
        double bestDist = Double.MAX_VALUE;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (!s.dimension.equals(level.dimension()) || !SettlementService.canManage(player, s)) continue;
            double d = s.center.distSqr(player.blockPosition());
            if (d < bestDist) {
                bestDist = d;
                best = s;
            }
        }
        return best;
    }
}
