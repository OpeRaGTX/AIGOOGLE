package io.github.operagtx.hearthholm.town.diplomacy;

import io.github.operagtx.hearthholm.block.TradingPostBlock;
import io.github.operagtx.hearthholm.block.TradingPostBlockEntity;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState.*;
import io.github.operagtx.hearthholm.town.road.Convoys;
import io.github.operagtx.hearthholm.town.road.Roads;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wave V1: manages player trading posts, live & unloaded lot snapshots, remote Embassy shop purchases,
 * and {@code TradingPostScreen} C2S synchronization.
 */
public final class TradingPosts {
    private TradingPosts() {}

    public static void onPlaced(ServerLevel level, BlockPos pos) {
        MinecraftServer server = level.getServer();
        Settlement s = SettlementManager.get(server).at(level.dimension(), pos);
        ServerPlayer placer = nearestPlacer(level, pos);
        if (s == null) {
            if (placer != null) {
                placer.sendSystemMessage(Component.translatable("message.hearthholm.trading_post_outside")
                        .withStyle(ChatFormatting.RED));
            }
            return;
        }
        if (!isRegisteredPost(level, s, pos)) {
            if (placer != null) {
                placer.sendSystemMessage(Component.translatable("message.hearthholm.trading_post_other")
                        .withStyle(ChatFormatting.RED));
            }
            return;
        }
        if (level.getBlockEntity(pos) instanceof TradingPostBlockEntity tp) {
            tp.setSettlementId(s.id);
            syncSnapshot(level, s, tp);
        }
    }

    public static void onBroken(ServerLevel level, BlockPos pos, @Nullable UUID townId) {
        MinecraftServer server = level.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        ShopSnapshot removed = null;
        for (int i = 0; i < state.shops.size(); i++) {
            ShopSnapshot snap = state.shops.get(i);
            if (snap.pos().equals(pos) && (townId == null || snap.townId().equals(townId))) {
                removed = state.shops.remove(i);
                state.setDirty();
                break;
            }
        }
        if (removed != null && !removed.pending().isEmpty()) {
            Settlement seller = mgr.byId(removed.townId());
            for (PendingPurchase pp : removed.pending()) {
                Settlement buyer = mgr.byId(pp.buyerTown());
                if (buyer != null && pp.price() > 0) {
                    Treaty.deliverOrQueue(server, buyer, seller, List.of(), pp.price(), "refund");
                }
            }
        }
    }

    /** Periodic 1/s & 1/min hook: flushes any pending unloaded purchases when a post reloads, and refreshes loaded snapshots. */
    public static void tickServer(MinecraftServer server) {
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        boolean minute = server.getTickCount() % 1200 == 0;

        for (ShopSnapshot snap : List.copyOf(state.shops)) {
            if (snap.pending().isEmpty() && !minute) continue;
            Settlement s = mgr.byId(snap.townId());
            if (s == null) {
                if (!snap.pending().isEmpty()) {
                    onRemovedTown(server, snap.townId());
                }
                continue;
            }
            ServerLevel sl = server.getLevel(s.dimension);
            if (sl == null || !sl.isLoaded(snap.pos())) continue;
            if (sl.getBlockEntity(snap.pos()) instanceof TradingPostBlockEntity tp) {
                if (!snap.pending().isEmpty()) {
                    flushLoaded(sl, s, tp);
                } else if (minute) {
                    syncSnapshot(sl, s, tp);
                }
            }
        }
    }

    public static void onRemovedTown(MinecraftServer server, UUID removedId) {
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        for (int i = state.shops.size() - 1; i >= 0; i--) {
            ShopSnapshot snap = state.shops.get(i);
            if (snap.townId().equals(removedId)) {
                for (PendingPurchase pp : snap.pending()) {
                    Settlement buyer = mgr.byId(pp.buyerTown());
                    if (buyer != null && pp.price() > 0) {
                        Treaty.deliverOrQueue(server, buyer, null, List.of(), pp.price(), "refund");
                    }
                }
                state.shops.remove(i);
                state.setDirty();
            }
        }
    }

    public static void flushLoaded(ServerLevel sl, Settlement s, TradingPostBlockEntity tp) {
        MinecraftServer server = sl.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        ShopSnapshot snap = state.shop(s.id);
        if (snap == null || snap.pending().isEmpty()) return;

        SettlementManager mgr = SettlementManager.get(server);
        long now = sl.getGameTime();
        long day = SettlementService.day(sl);
        List<PendingPurchase> queue = new ArrayList<>(snap.pending());
        snap.pending().clear();

        for (PendingPurchase pp : queue) {
            Settlement buyer = mgr.byId(pp.buyerTown());
            ItemStack cur = tp.getItem(pp.slot());
            int curPrice = tp.price(pp.slot());
            boolean valid = !cur.isEmpty() && curPrice == pp.price()
                    && cur.getCount() >= pp.expectedStack().getCount()
                    && ItemStack.isSameItemSameComponents(cur, pp.expectedStack());
            if (!valid || buyer == null) {
                if (buyer != null && pp.price() > 0) {
                    Treaty.deliverOrQueue(server, buyer, s, List.of(), pp.price(), "refund");
                    SettlementService.notify(server.getLevel(buyer.dimension), buyer,
                            Component.translatable("message.hearthholm.lot_changed").withStyle(ChatFormatting.YELLOW));
                }
                continue;
            }
            ItemStack goods = tp.removeItem(pp.slot(), pp.expectedStack().getCount());
            if (tp.getItem(pp.slot()).isEmpty()) tp.setPrice(pp.slot(), 0);
            dispatchSoldLot(server, sl, s, buyer, goods, pp.price(), day, now);
        }
        syncSnapshot(sl, s, tp);
    }

    /** The town's one working post: no snapshot yet, this very post, or the registered one is gone (unloaded counts as still there). */
    public static boolean isRegisteredPost(ServerLevel level, Settlement s, BlockPos pos) {
        ShopSnapshot snap = DiplomacyState.get(level.getServer()).shop(s.id);
        if (snap == null || snap.pos().equals(pos)) return true;
        return level.isLoaded(snap.pos()) && !(level.getBlockState(snap.pos()).getBlock() instanceof TradingPostBlock);
    }

    public static void syncSnapshot(ServerLevel level, Settlement s, TradingPostBlockEntity tp) {
        DiplomacyState state = DiplomacyState.get(level.getServer());
        ShopSnapshot prev = state.shop(s.id);
        if (prev != null && !prev.pos().equals(tp.getBlockPos()) && !prev.pending().isEmpty()) {
            // V1 review: the old post is gone; buyers of its unsent lots get their marks back instead of losing them
            SettlementManager mgr = SettlementManager.get(level.getServer());
            for (PendingPurchase pp : prev.pending()) {
                Settlement buyer = mgr.byId(pp.buyerTown());
                if (buyer != null && pp.price() > 0) Treaty.deliverOrQueue(level.getServer(), buyer, s, List.of(), pp.price(), "refund");
            }
            prev.pending().clear();
        }
        List<PendingPurchase> pending = prev != null && prev.pos().equals(tp.getBlockPos())
                ? new ArrayList<>(prev.pending())
                : new ArrayList<>();
        List<LotEntry> lots = new ArrayList<>();
        for (int i = 0; i < TradingPostBlockEntity.SIZE; i++) {
            ItemStack st = tp.getItem(i);
            int price = tp.price(i);
            if (st.isEmpty() || price <= 0) continue;
            final int slot = i;
            boolean alreadyPending = pending.stream().anyMatch(p -> p.slot() == slot);
            lots.add(new LotEntry(i, st.copy(), price, alreadyPending));
        }
        state.putShop(new ShopSnapshot(s.id, tp.getBlockPos().immutable(), lots, pending));
    }

    public static List<LotEntry> visibleLots(MinecraftServer server, UUID sellerTownId) {
        DiplomacyState state = DiplomacyState.get(server);
        Settlement seller = SettlementManager.get(server).byId(sellerTownId);
        if (seller == null) return List.of();
        ShopSnapshot snap = state.shop(sellerTownId);
        if (snap == null) return List.of();

        ServerLevel sl = server.getLevel(seller.dimension);
        if (sl != null && sl.isLoaded(snap.pos()) && sl.getBlockEntity(snap.pos()) instanceof TradingPostBlockEntity tp) {
            flushLoaded(sl, seller, tp);
            snap = state.shop(sellerTownId);
        }
        if (snap == null) return List.of();
        List<LotEntry> out = new ArrayList<>();
        for (LotEntry le : snap.lots()) {
            if (!le.sold() && !le.stack().isEmpty() && le.price() > 0) out.add(le);
        }
        return out;
    }

    public static boolean buyLot(@Nullable ServerPlayer player, ServerLevel buyerLevel,
                                 Settlement buyer, Settlement seller, int slot, int expectedPrice) {
        MinecraftServer server = buyerLevel.getServer();
        if (buyer.id.equals(seller.id) || buyer.owner.equals(seller.owner)
                || !buyer.dimension.equals(seller.dimension)) return false;
        if (Diplomacy.level(server, buyer.id, seller.id) < Diplomacy.ACQUAINTED) return false;
        if (slot < 0 || slot >= TradingPostBlockEntity.SIZE) return false;

        DiplomacyState state = DiplomacyState.get(server);
        ShopSnapshot snap = state.shop(seller.id);
        if (snap == null) {
            sendLotChanged(player);
            return false;
        }

        List<Container> bStorage = Storage.resolve(buyerLevel, buyer.storagePositions());
        int bMarks = Storage.count(bStorage, st -> st.is(ModItems.HEARTH_MARK));

        ServerLevel sellerLevel = server.getLevel(seller.dimension);
        long now = buyerLevel.getGameTime();
        long day = SettlementService.day(buyerLevel);

        if (sellerLevel != null && sellerLevel.isLoaded(snap.pos())
                && sellerLevel.getBlockEntity(snap.pos()) instanceof TradingPostBlockEntity tp) {
            flushLoaded(sellerLevel, seller, tp);
            ItemStack cur = tp.getItem(slot);
            int curPrice = tp.price(slot);
            if (cur.isEmpty() || curPrice <= 0 || curPrice != expectedPrice) {
                syncSnapshot(sellerLevel, seller, tp);
                sendLotChanged(player);
                return false;
            }
            if (bMarks < curPrice) {
                sendNoMarks(player);
                return false;
            }
            if (Treaty.takeMarks(bStorage, curPrice) < curPrice) {
                sendNoMarks(player);
                return false;
            }
            ItemStack goods = cur.copy();
            tp.setItem(slot, ItemStack.EMPTY);
            tp.setPrice(slot, 0);
            tp.setChanged();
            syncSnapshot(sellerLevel, seller, tp);
            dispatchSoldLot(server, sellerLevel, seller, buyer, goods, curPrice, day, now);
            return true;
        }

        // Unloaded seller trading post: verify snapshot & enqueue PendingPurchase (no duplication!)
        LotEntry match = null;
        int matchIdx = -1;
        for (int i = 0; i < snap.lots().size(); i++) {
            LotEntry le = snap.lots().get(i);
            if (le.slot() == slot) {
                match = le;
                matchIdx = i;
                break;
            }
        }
        if (match == null || match.sold() || match.stack().isEmpty() || match.price() <= 0 || match.price() != expectedPrice) {
            sendLotChanged(player);
            return false;
        }
        if (bMarks < match.price() || Treaty.takeMarks(bStorage, match.price()) < match.price()) {
            sendNoMarks(player);
            return false;
        }
        snap.lots().set(matchIdx, match.asSold());
        snap.pending().add(new PendingPurchase(UUID.randomUUID(), slot, match.stack().copy(), buyer.id, match.price(), day));
        state.setDirty();
        SettlementService.manager(buyerLevel).setDirty();

        Component itemName = Convoys.cargoSummary(List.of(match.stack()), false);
        SettlementService.notify(buyerLevel, buyer, Component.translatable("message.hearthholm.lot_bought",
                itemName, seller.displayName(), match.price()).withStyle(ChatFormatting.GREEN));
        Diplomacy.addPoints(server, buyer.id, seller.id, Balance.V1_POINTS_TRADE, "trade", day);
        return true;
    }

    private static void dispatchSoldLot(MinecraftServer server, ServerLevel sellerLevel,
                                        Settlement seller, Settlement buyer, ItemStack goods, int price, long day, long now) {
        int dist = Roads.horizontalDistance(seller.center, buyer.center);
        boolean hasRoad = seller.roadTo(buyer.id) != null;
        int days = UnionStone.transitDays(server, seller, buyer, dist, hasRoad);
        long arriveTick = now + days * 24000L;
        UUID cargoId = UUID.randomUUID();
        UUID payId = UUID.randomUUID();

        buyer.convoys.add(new ConvoyRecord(cargoId, seller.id, seller.displayName().getString(), now, arriveTick,
                List.of(goods.copy()), null, new net.minecraft.nbt.CompoundTag(),
                null, new net.minecraft.nbt.CompoundTag(), null, false, "", false, 0, "lot"));
        seller.convoys.add(new ConvoyRecord(payId, buyer.id, buyer.displayName().getString(), now, arriveTick,
                List.of(), null, new net.minecraft.nbt.CompoundTag(),
                null, new net.minecraft.nbt.CompoundTag(), null, false, "", false, price, "marks"));

        Component itemText = Convoys.cargoSummary(List.of(goods), false);
        long dispDay = day + 1L;
        seller.recordConvoyLog(new ConvoyRecord.ConvoyLog(cargoId, buyer.id, buyer.displayName().getString(), true, dispDay, arriveTick, itemText, false));
        buyer.recordConvoyLog(new ConvoyRecord.ConvoyLog(cargoId, seller.id, seller.displayName().getString(), false, dispDay, arriveTick, itemText, false));
        Diplomacy.addPoints(server, seller.id, buyer.id, Balance.V1_POINTS_TRADE, "trade", day);
        SettlementManager.get(server).setDirty();

        SettlementService.notify(server.getLevel(buyer.dimension), buyer, Component.translatable("message.hearthholm.lot_bought",
                itemText, seller.displayName(), price).withStyle(ChatFormatting.GREEN));
        SettlementService.notify(sellerLevel, seller, Component.translatable("message.hearthholm.lot_sold",
                itemText, buyer.displayName(), price).withStyle(ChatFormatting.GOLD));
        Memorials.recordEvent(sellerLevel, seller, ChronicleEntry.KIND_TRADE,
                Component.translatable("chronicle.hearthholm.trade", buyer.displayName(), itemText), null);
        ServerLevel bLvl = server.getLevel(buyer.dimension);
        if (bLvl != null) {
            Memorials.recordEvent(bLvl, buyer, ChronicleEntry.KIND_TRADE,
                    Component.translatable("chronicle.hearthholm.trade", seller.displayName(), itemText), null);
        }
    }

    public static void open(ServerPlayer player, BlockPos pos) {
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 64.0) return;
        ServerLevel sl = player.level();
        Settlement s = SettlementManager.get(sl.getServer()).at(sl.dimension(), pos);
        if (s == null) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.trading_post_outside").withStyle(ChatFormatting.RED));
            return;
        }
        if (!(sl.getBlockEntity(pos) instanceof TradingPostBlockEntity tp)) return;
        if (!isRegisteredPost(sl, s, pos)) {   // V1 review: a second post must not take over the town's lots and paid purchases
            player.sendSystemMessage(Component.translatable("message.hearthholm.trading_post_other").withStyle(ChatFormatting.RED));
            return;
        }
        flushLoaded(sl, s, tp);
        if (!SettlementService.canManage(player, s)) {
            player.sendSystemMessage(Component.translatable("gui.hearthholm.trading_post_tip").withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (tp.settlementId() == null) {
            onPlaced(sl, pos);
        }
        sendScreen(player, s, tp);
    }

    public static void handleAction(ServerPlayer player, Payloads.TradingPostAction p) {
        if (player.distanceToSqr(p.pos().getX() + 0.5, p.pos().getY() + 0.5, p.pos().getZ() + 0.5) > 64.0) return;
        ServerLevel sl = player.level();
        Settlement s = SettlementManager.get(sl.getServer()).at(sl.dimension(), p.pos());
        if (s == null || !SettlementService.canManage(player, s)) return;
        if (!(sl.getBlockEntity(p.pos()) instanceof TradingPostBlockEntity tp)) return;
        if (p.slot() < 0 || p.slot() >= TradingPostBlockEntity.SIZE) return;
        if (!isRegisteredPost(sl, s, p.pos())) return;

        flushLoaded(sl, s, tp);
        switch (p.action()) {
            case Payloads.TradingPostAction.DEPOSIT -> {
                int invIdx = p.arg();
                Inventory inv = player.getInventory();
                if (invIdx < 0 || invIdx >= 9) break;
                ItemStack inHand = inv.getItem(invIdx);
                if (inHand.isEmpty()) break;
                ItemStack cur = tp.getItem(p.slot());
                if (cur.isEmpty()) {
                    tp.setItem(p.slot(), inHand.copy());
                    inv.setItem(invIdx, ItemStack.EMPTY);
                    if (tp.price(p.slot()) <= 0) tp.setPrice(p.slot(), 1);
                    inv.setChanged();
                } else if (ItemStack.isSameItemSameComponents(cur, inHand) && cur.getCount() < cur.getMaxStackSize()) {
                    int add = Math.min(inHand.getCount(), cur.getMaxStackSize() - cur.getCount());
                    cur.grow(add);
                    inHand.shrink(add);
                    tp.setChanged();
                    inv.setChanged();
                }
                sl.playSound(null, p.pos(), SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.7f, 1.1f);
            }
            case Payloads.TradingPostAction.WITHDRAW -> {
                ItemStack cur = tp.getItem(p.slot());
                if (cur.isEmpty()) break;
                ItemStack moving = cur.copy();
                if (!player.getInventory().add(moving)) {
                    tp.setItem(p.slot(), moving);
                    break;
                }
                tp.setItem(p.slot(), ItemStack.EMPTY);
                tp.setPrice(p.slot(), 0);
                player.getInventory().setChanged();
                sl.playSound(null, p.pos(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 1.0f);
            }
            case Payloads.TradingPostAction.SET_PRICE -> tp.setPrice(p.slot(), p.arg());
            case Payloads.TradingPostAction.DELTA_PRICE -> tp.setPrice(p.slot(), tp.price(p.slot()) + p.arg());
            default -> {}
        }
        syncSnapshot(sl, s, tp);
        sendScreen(player, s, tp);
    }

    private static void sendScreen(ServerPlayer player, Settlement s, TradingPostBlockEntity tp) {
        List<ItemStack> slots = new ArrayList<>(TradingPostBlockEntity.SIZE);
        for (int i = 0; i < TradingPostBlockEntity.SIZE; i++) {
            slots.add(tp.getItem(i).copy());
        }
        List<ItemStack> hotbar = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) {
            hotbar.add(player.getInventory().getItem(i).copy());
        }
        ServerPlayNetworking.send(player, new Payloads.TradingPostData(
                tp.getBlockPos().immutable(), s.displayName(), slots, tp.pricesCopy(), hotbar));
    }

    private static void sendLotChanged(@Nullable ServerPlayer p) {
        if (p != null) {
            p.sendSystemMessage(Component.translatable("message.hearthholm.lot_changed").withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void sendNoMarks(@Nullable ServerPlayer p) {
        if (p != null) {
            p.sendSystemMessage(Component.translatable("message.hearthholm.lot_no_marks").withStyle(ChatFormatting.RED));
        }
    }

    private static @Nullable ServerPlayer nearestPlacer(ServerLevel level, BlockPos pos) {
        ServerPlayer best = null;
        double bestDist = 64.0;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level() != level) continue;
            double d = sp.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            if (d < bestDist) {
                bestDist = d;
                best = sp;
            }
        }
        return best;
    }
}
