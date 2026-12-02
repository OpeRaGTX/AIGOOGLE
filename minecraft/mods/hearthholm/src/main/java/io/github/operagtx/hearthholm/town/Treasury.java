package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.crafting.Masterpieces.Category;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.MasterpieceRecord;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wave T2: Town Hall treasury lifecycle (exhibit display, daily renown/mood bonuses, gifting to
 * fitting residents, taking to player inventory, selling during caravan/fair, and validated C2S handling).
 */
public final class Treasury {
    public static final int REQUEST_GAP_TICKS = 10;

    private static final Map<UUID, Long> LAST_REQUEST = new HashMap<>();
    /** Test diagnostics. */
    public static int served, throttled, rejected, applied;

    private Treasury() {}

    public static void reset() {
        LAST_REQUEST.clear();
        served = throttled = rejected = applied = 0;
    }

    public static int exhibitedCount(Settlement s) {
        int n = 0;
        for (MasterpieceRecord r : s.masterpieces) if (r.exhibited()) n++;
        return n;
    }

    public static boolean canSell(ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        return s.civic.caravanHere(now) || s.fairActive(now);
    }

    public static int sellPrice(ServerLevel level, Settlement s, ItemStack stack) {
        Category cat = Masterpieces.categoryOf(stack);
        int base = cat == null ? 30 : cat.basePrice();
        if (s.fairActive(level.getGameTime())) {
            return Math.max(1, base * Balance.MASTERPIECE_FAIR_PRICE_PCT / 100);
        }
        return base;
    }

    public static boolean isFitForGift(SettlerEntity target, ItemStack stack) {
        if (!target.isAlive() || target.isLeaving()) return false;
        Category cat = Masterpieces.categoryOf(stack);
        if (cat == null) return false;
        return switch (cat) {
            case WEAPON -> {
                if (!target.isCombatant() || target.isChild()) yield false;
                boolean ranged = stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem;
                yield ranged ? target.profession().isTool(stack) : !Professions.isShooter(target.professionId());
            }
            case ARMOR -> !target.isChild();
            case TOOL -> !target.isChild() && (target.profession().isTool(stack)
                    || (target.professionId().equals(Professions.BUILDER.id())
                    && (stack.is(ItemTags.PICKAXES) || stack.is(ItemTags.SHOVELS)
                    || stack.is(ItemTags.HOES) || stack.is(Items.SHEARS))));
            case FOOD, DECOR -> true;
        };
    }

    public static List<Payloads.MasterpiecesData.GiftTarget> giftTargets(ServerLevel level, Settlement s, ItemStack stack) {
        List<Payloads.MasterpiecesData.GiftTarget> out = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity se)) continue;
            if (!isFitForGift(se, stack)) continue;
            out.add(new Payloads.MasterpiecesData.GiftTarget(
                    r.uuid, se.getName().getString(), se.professionId(), se.level(se.professionId())));
        }
        return out;
    }

    public static Payloads.MasterpiecesData snapshot(ServerLevel level, Settlement s) {
        boolean sell = canSell(level, s);
        List<Payloads.MasterpiecesData.Entry> entries = new ArrayList<>(s.masterpieces.size());
        for (MasterpieceRecord r : s.masterpieces) {
            entries.add(new Payloads.MasterpiecesData.Entry(
                    r.stack(), r.exhibited(), sellPrice(level, s, r.stack()), giftTargets(level, s, r.stack())));
        }
        return new Payloads.MasterpiecesData(s.center, s.displayName(), sell, entries);
    }

    public static void handleRequest(ServerPlayer player, Payloads.MasterpiecesRequest req) {
        ServerLevel level = player.level();
        Settlement s = SettlementService.deskSettlement(level, req.desk());
        if (s == null || !SettlementService.canManage(player, s)) return;
        double maxDist = Balance.MASTERPIECE_REACH * 2.0;
        if (player.distanceToSqr(Vec3.atCenterOf(req.desk())) > maxDist * maxDist) return;
        send(player, level, s);
    }

    private static boolean send(ServerPlayer player, ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        Long last = LAST_REQUEST.get(player.getUUID());
        if (last != null && now - last < REQUEST_GAP_TICKS && now >= last) {
            throttled++;
            return false;
        }
        LAST_REQUEST.put(player.getUUID(), now);
        ServerPlayNetworking.send(player, snapshot(level, s));
        served++;
        return true;
    }

    public static boolean handleAction(ServerPlayer player, Payloads.MasterpiecesAction act) {
        ServerLevel level = player.level();
        Settlement s = SettlementService.deskSettlement(level, act.desk());
        if (s == null) {
            rejected++;
            return false;
        }
        if (!SettlementService.canManage(player, s)) {
            SettlementService.say(player, "not_owner", s.ownerName);
            rejected++;
            return false;
        }
        double reach = Balance.MASTERPIECE_REACH;
        if (player.distanceToSqr(Vec3.atCenterOf(act.desk())) > reach * reach) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.masterpiece_far").withStyle(ChatFormatting.RED));
            rejected++;
            return false;
        }
        if (act.index() < 0 || act.index() >= s.masterpieces.size()) {
            rejected++;
            return false;
        }

        MasterpieceRecord rec = s.masterpieces.get(act.index());
        ItemStack stack = rec.stack();
        boolean changed = switch (act.action()) {
            case Payloads.MasterpiecesAction.EXHIBIT -> exhibit(player, s, act.index(), rec, true);
            case Payloads.MasterpiecesAction.UNEXHIBIT -> exhibit(player, s, act.index(), rec, false);
            case Payloads.MasterpiecesAction.TAKE -> take(player, s, act.index(), stack);
            case Payloads.MasterpiecesAction.GIFT -> gift(player, level, s, act.index(), stack, act.residentId());
            case Payloads.MasterpiecesAction.SELL -> sell(player, level, s, act.index(), stack);
            default -> false;
        };

        if (!changed) {
            rejected++;
            return false;
        }

        SettlementService.manager(level).setDirty();
        applied++;
        LAST_REQUEST.remove(player.getUUID());
        ServerPlayNetworking.send(player, snapshot(level, s));
        return true;
    }

    private static boolean exhibit(ServerPlayer player, Settlement s, int index, MasterpieceRecord rec, boolean show) {
        if (rec.exhibited() == show) return false;
        if (show && exhibitedCount(s) >= Balance.MASTERPIECE_EXHIBIT_MAX) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.masterpiece_exhibit_full",
                    Balance.MASTERPIECE_EXHIBIT_MAX).withStyle(ChatFormatting.RED));
            return false;
        }
        s.masterpieces.set(index, new MasterpieceRecord(rec.stack(), show));
        return true;
    }

    private static boolean take(ServerPlayer player, Settlement s, int index, ItemStack stack) {
        if (player.getInventory().getFreeSlot() < 0) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.masterpiece_inventory_full").withStyle(ChatFormatting.RED));
            return false;
        }
        s.masterpieces.remove(index);
        player.getInventory().add(stack.copy());
        return true;
    }

    private static boolean gift(ServerPlayer player, ServerLevel level, Settlement s, int index, ItemStack stack,
                                @Nullable UUID residentId) {
        if (residentId == null || s.resident(residentId) == null
                || !(level.getEntity(residentId) instanceof SettlerEntity target)
                || !isFitForGift(target, stack)) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.masterpiece_gift_unfit").withStyle(ChatFormatting.RED));
            return false;
        }
        s.masterpieces.remove(index);
        ItemStack given = stack.copy();
        Category cat = Masterpieces.categoryOf(given);
        List<Container> storage = Storage.resolve(level, s.storagePositions());

        if (cat == Category.WEAPON || cat == Category.TOOL) {
            swapSlot(target, EquipmentSlot.MAINHAND, given, storage);
        } else if (cat == Category.ARMOR) {
            // C1 warm clothing is worn as durability on the settler, not in an armour slot (T2.3 review: a gifted
            // coat must not push a guard's real chestplate out to the warehouse).
            if (!given.is(ModItems.WARM_COAT) && !given.is(ModItems.WOOL_HAT)) {
                swapSlot(target, armorSlotOf(given), given, storage);
            }
            if (given.is(ModItems.WARM_COAT)) {
                target.setWarmClothing(Balance.CLOTHING_MAX_DURABILITY * Math.max(1, Balance.MASTERPIECE_DURABILITY_MULT),
                        target.woolHatDur());
            } else if (given.is(ModItems.WOOL_HAT)) {
                target.setWarmClothing(target.warmCoatDur(),
                        Balance.CLOTHING_MAX_DURABILITY * Math.max(1, Balance.MASTERPIECE_DURABILITY_MULT));
            }
        } else if (cat == Category.FOOD) {
            target.eat(given);
            target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, Balance.MASTERPIECE_FOOD_REGEN_SECONDS * 20, 0));
            target.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, Balance.MASTERPIECE_FOOD_ABSORB_SECONDS * 20, 0));
        }

        target.addThought("masterpiece_gift", Balance.MASTERPIECE_GIFT_MOOD, Balance.MASTERPIECE_GIFT_DAYS * 24000L);
        target.syncRecord();
        Component itemName = given.getHoverName();
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_MASTERPIECE_GIFT,
                Component.translatable("chronicle.hearthholm.masterpiece_gift", target.getName(), itemName),
                target.getUUID(), target.getName().getString(), itemName.getString());
        player.sendSystemMessage(Component.translatable("message.hearthholm.masterpiece_gifted", target.getName(), itemName)
                .withStyle(ChatFormatting.GOLD));
        Fx.levelUp(level, target.blockPosition(), false);
        return true;
    }

    private static EquipmentSlot armorSlotOf(ItemStack stack) {
        Equippable eq = stack.get(DataComponents.EQUIPPABLE);
        if (eq != null) return eq.slot();
        if (stack.is(Items.SHIELD) || stack.getItem() instanceof ShieldItem) return EquipmentSlot.OFFHAND;
        if (stack.is(ModItems.WOOL_HAT)) return EquipmentSlot.HEAD;
        return EquipmentSlot.CHEST;
    }

    private static void swapSlot(SettlerEntity target, EquipmentSlot slot, ItemStack next, List<Container> storage) {
        ItemStack prev = target.getItemBySlot(slot);
        target.setItemSlot(slot, next);
        if (!prev.isEmpty()) {
            ItemStack rest = Storage.insert(storage, prev);
            if (!rest.isEmpty()) target.store(rest);
        }
    }

    private static boolean sell(ServerPlayer player, ServerLevel level, Settlement s, int index, ItemStack stack) {
        if (!canSell(level, s)) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.masterpiece_sell_closed").withStyle(ChatFormatting.RED));
            return false;
        }
        int price = sellPrice(level, s, stack);
        s.masterpieces.remove(index);
        ItemStack marks = new ItemStack(ModItems.HEARTH_MARK, price);
        ItemStack rest = Storage.insert(Storage.resolve(level, s.storagePositions()), marks);
        if (!rest.isEmpty() && !player.getInventory().add(rest)) {
            level.addFreshEntity(new ItemEntity(level, player.getX(), player.getY() + 0.5, player.getZ(), rest));
        }
        Component itemName = stack.getHoverName();
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_MASTERPIECE_SOLD,
                Component.translatable("chronicle.hearthholm.masterpiece_sold", itemName, price),
                null, s.ownerName, itemName.getString());
        player.sendSystemMessage(Component.translatable("message.hearthholm.masterpiece_sold", price)
                .withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** Daily exhibition reward called once per new in-game day from {@code SettlementEvents}. */
    public static void onNewDay(ServerLevel level, Settlement s) {
        int exhibited = Math.min(Balance.MASTERPIECE_EXHIBIT_MAX, exhibitedCount(s));
        if (exhibited <= 0) return;
        s.addRenown(exhibited * Balance.MASTERPIECE_EXHIBIT_RENOWN);
        int mood = exhibited * Balance.MASTERPIECE_EXHIBIT_MOOD;
        for (ResidentRecord r : s.residents) {
            if (level.getEntity(r.uuid) instanceof SettlerEntity se && se.isAlive() && !se.isChild()) {
                se.addThought("town_treasures", mood, 24000L);
            }
        }
        SettlementService.manager(level).setDirty();
    }
}
