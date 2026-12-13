package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.trader.TraderEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.animal.equine.TraderLlama;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The trader caravan and Fair hub: every {@link #PERIOD} in-game days (from hamlet on) a specialized trader
 * ({@link MerchantArchetype}) arrives at the market, buys surplus &amp; player goods (with +50% high-demand items
 * and +20% during a {@link Fair}), and offers a tier-scaled assortment including livestock animals (never blueprints).
 */
public final class Caravan {
    public static final int PERIOD = 7, STAY = 24000, TRADE_RANGE_SQR = 20 * 20;

    private Caravan() {}

    // ---- offers & stock tracking ------------------------------------------------------------------------

    /** Main caravan offers for this visit. */
    public static List<CaravanCatalog.Offer> offers(@Nullable ServerLevel level, Settlement s) {
        return CaravanCatalog.generateOffers(level, s);
    }

    /** Convenience overload kept for callers without a ServerLevel reference. */
    public static List<CaravanCatalog.Offer> offers(Settlement s) {
        return CaravanCatalog.generateOffers(null, s);
    }

    /** Offers for either the main caravan ({@code vendorIndex == -1}) or a Fair street vendor. */
    public static List<CaravanCatalog.Offer> offersFor(@Nullable ServerLevel level, Settlement s, int vendorIndex) {
        List<CaravanCatalog.Offer> raw = rawOffersFor(level, s, vendorIndex);
        float f = level == null ? 1f : io.github.operagtx.hearthholm.town.war.War.priceFactor(level.getServer(), s.id);   // WAR1: low honor, dearer goods
        if (f == 1f) return raw;
        List<CaravanCatalog.Offer> out = new ArrayList<>(raw.size());
        for (CaravanCatalog.Offer o : raw)
            out.add(new CaravanCatalog.Offer(o.kind(), o.stack(), Math.max(1, Math.round(o.price() * f)), o.maxStock(), o.ref(), o.basePrice()));
        return out;
    }

    private static List<CaravanCatalog.Offer> rawOffersFor(@Nullable ServerLevel level, Settlement s, int vendorIndex) {
        if (vendorIndex == io.github.operagtx.hearthholm.town.port.Harbor.SHIP_VENDOR) return io.github.operagtx.hearthholm.town.port.Harbor.shipOffers(s);   // wave T4
        if (vendorIndex < 0) return offers(level, s);
        MerchantArchetype arch = Fair.vendorArchetype(s, vendorIndex);
        List<CaravanCatalog.Offer> base = CaravanCatalog.generateVendorOffers(level, s, arch, vendorIndex);
        List<CaravanCatalog.Offer> rare = io.github.operagtx.hearthholm.town.kingdom.RoyalFair.rareOffers(level, s, vendorIndex);   // EVT1
        if (rare.isEmpty()) return base;
        List<CaravanCatalog.Offer> all = new ArrayList<>(base);
        all.addAll(rare);
        return all;
    }

    /** Counts the animals bought during the current visit (cleared together with the stock when a new caravan arrives). */
    private static final String ANIMALS_KEY = "animals";

    private static String stockKey(int vendorIndex, int index) {
        if (vendorIndex == io.github.operagtx.hearthholm.town.port.Harbor.SHIP_VENDOR) return "s:" + index;   // wave T4: the trading ship keeps its own stock
        return vendorIndex < 0 ? Integer.toString(index) : "v" + vendorIndex + ":" + index;
    }

    public static int boughtCount(Settlement s, int index) {
        return boughtCount(s, -1, index);
    }

    public static int boughtCount(Settlement s, int vendorIndex, int index) {
        int count = s.caravanBought.getOrDefault(stockKey(vendorIndex, index), 0);
        if (vendorIndex == -1 && count == 0 && s.civic.soldOut.contains(index)) return 999;
        return count;
    }

    public static int remainingStock(Settlement s, int index, CaravanCatalog.Offer o) {
        return remainingStock(s, -1, index, o);
    }

    public static int remainingStock(Settlement s, int vendorIndex, int index, CaravanCatalog.Offer o) {
        return Math.max(0, o.maxStock() - boughtCount(s, vendorIndex, index));
    }

    private static boolean soldOut(Settlement s, int vendorIndex, int index, CaravanCatalog.Offer o) {
        return remainingStock(s, vendorIndex, index, o) <= 0;
    }

    /** Sellable items from the settlement warehouse surplus (above reserve). */
    public static List<Views.SellLine> sells(ServerLevel level, Settlement s) {
        return sells(level, s, null);
    }

    /**
     * Sellable items from BOTH warehouse surplus (above reserve) AND the trading player's inventory,
     * applying high-demand (+50%) and active fair (+20%) bonuses, sorted with demanded items first.
     */
    public static List<Views.SellLine> sells(ServerLevel level, Settlement s, @Nullable ServerPlayer player) {
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        Set<Item> demanded = CaravanCatalog.demandedItems(s.civic.caravanSeed);
        boolean fair = s.fairActive(level.getGameTime());
        Seasons.Season season = Seasons.season(level);
        List<Views.SellLine> highDemand = new ArrayList<>();
        List<Views.SellLine> normal = new ArrayList<>();
        for (CaravanCatalog.SellRate r : CaravanCatalog.sellRates()) {
            int whSpare = Math.max(0, Storage.count(storage, st -> st.is(r.item())) - r.reserve());
            int invCount = player != null ? countInPlayer(player, r.item()) : 0;
            int total = whSpare + invCount;
            if (total >= r.batchSize()) {
                boolean isDemanded = demanded.contains(r.item());
                int marks = sellMarksPerBatch(r, isDemanded, fair, season);
                Views.SellLine line = new Views.SellLine(new ItemStack(r.item()), total, r.batchSize(), marks, isDemanded);
                if (isDemanded) highDemand.add(line);
                else normal.add(line);
            }
        }
        highDemand.addAll(normal);
        return highDemand;
    }

    private static int sellMarksPerBatch(CaravanCatalog.SellRate r, boolean demanded, boolean fair, Seasons.Season season) {
        int marks = CaravanCatalog.effectiveSellMarks(r.marksPerBatch(), demanded, fair);
        if (season == Seasons.Season.AUTUMN) {
            int sMod = CaravanCatalog.seasonPriceModifier(r.item(), season);
            if (sMod != 100) marks = Math.max(1, (marks * sMod + 50) / 100);
        }
        return marks;
    }

    public static int marks(ServerLevel level, Settlement s) {
        return marks(level, s, null);
    }

    /** Total Hearth Marks available across settlement warehouse + player inventory. */
    public static int marks(ServerLevel level, Settlement s, @Nullable ServerPlayer player) {
        int wh = Storage.count(Storage.resolve(level, s.storagePositions()), st -> st.is(ModItems.HEARTH_MARK));
        int inv = player != null ? countInPlayer(player, ModItems.HEARTH_MARK) : 0;
        return wh + inv;
    }

    private static int countInPlayer(ServerPlayer player, Item item) {
        Inventory inv = player.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) && st.is(item)) n += st.getCount();
        }
        return n;
    }

    private static int takeFromPlayer(ServerPlayer player, Item item, int amount) {
        Inventory inv = player.getInventory();
        int left = amount;
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty() || io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) || !st.is(item)) continue;
            int take = Math.min(left, st.getCount());
            st.shrink(take);
            left -= take;
        }
        inv.setChanged();
        return amount - left;
    }

    public static Views.Trade view(ServerLevel level, Settlement s, BlockPos pos) {
        return view(level, s, pos, null, -1);
    }

    public static Views.Trade view(ServerLevel level, Settlement s, BlockPos pos, @Nullable ServerPlayer player) {
        return view(level, s, pos, player, -1);
    }

    public static Views.Trade view(ServerLevel level, Settlement s, BlockPos pos, @Nullable ServerPlayer player, int vendorIndex) {
        List<Views.TradeOffer> offers = new ArrayList<>();
        List<CaravanCatalog.Offer> all = offersFor(level, s, vendorIndex);
        for (int i = 0; i < all.size(); i++) {
            CaravanCatalog.Offer o = all.get(i);
            int rem = remainingStock(s, vendorIndex, i, o);
            offers.add(new Views.TradeOffer(o.stack(), o.price(), CaravanCatalog.offerLabel(o), rem, o.maxStock()));
        }
        Component title;
        if (vendorIndex == io.github.operagtx.hearthholm.town.port.Harbor.SHIP_VENDOR) {   // wave T4
            title = Component.translatable("trade.hearthholm.ship_title");
        } else {
            MerchantArchetype arch = vendorIndex < 0 ? MerchantArchetype.current(s) : Fair.vendorArchetype(s, vendorIndex);
            title = vendorIndex < 0
                    ? Component.translatable("trade.hearthholm.caravan_title", arch.label())
                    : Component.translatable("trade.hearthholm.vendor_title", arch.label());
        }
        return new Views.Trade(pos, title, marks(level, s, player), offers, sells(level, s, player),
                vendorIndex, s.fairActive(level.getGameTime()));
    }

    // ---- arrival and departure ---------------------------------------------------------------------------

    public static @Nullable BlockPos market(ServerLevel level, Settlement s) {
        for (BlockPos p : s.civic.markets) if (level.isLoaded(p)) return p;
        return null;
    }

    /** Where the caravan sets up: a market stall, else the square. */
    public static BlockPos spot(ServerLevel level, Settlement s) {
        BlockPos m = market(level, s);
        return m != null ? m : Festival.square(level, s);
    }

    /** Once a second per settlement. */
    public static void tick(ServerLevel level, Settlement s) {
        Civic c = s.civic;
        long now = level.getGameTime();
        Fair.tick(level, s);
        if (c.caravanEnd > 0 && now >= c.caravanEnd) {
            depart(level, s);
            return;
        }
        if (c.caravanHere(now) || s.residents.isEmpty() || s.tier().index() < 1) return;
        long day = SettlementService.day(level);
        if (c.lastCaravan == -1) {
            c.lastCaravan = day;
            SettlementService.manager(level).setDirty();
            return;
        }
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (day >= c.lastCaravan + PERIOD && tod >= 1000 && tod < 3000) arrive(level, s);
    }

    /** The caravan arrives (also called by tests). Returns the main trader, or null when it could not be placed. */
    public static @Nullable TraderEntity arrive(ServerLevel level, Settlement s) {
        Civic c = s.civic;
        if (s.fair.active) Fair.end(level, s);
        BlockPos spot = spot(level, s);
        BlockPos from = spawnPoint(level, spot);
        TraderEntity trader = ModEntities.TRADER.create(level, EntitySpawnReason.EVENT);
        if (trader == null) return null;
        int seed = MerchantArchetype.consumeNextSeed(s, level.getRandom().nextInt());
        MerchantArchetype arch = MerchantArchetype.chooseAndRecord(s, seed);

        trader.setPos(from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
        trader.setCaravan(s.id, spot);
        trader.setArchetype(arch.key());
        level.addFreshEntity(trader);

        TraderLlama llama = EntityTypes.TRADER_LLAMA.create(level, EntitySpawnReason.EVENT);
        if (llama != null) {
            llama.setPos(from.getX() + 1.5, from.getY(), from.getZ() + 0.5);
            llama.setPersistenceRequired();
            level.addFreshEntity(llama);
            llama.setLeashedTo(trader, true);
            c.llama = llama.getUUID();
        }
        c.trader = trader.getUUID();
        c.lastCaravan = SettlementService.day(level);
        c.caravanEnd = level.getGameTime() + STAY;
        c.caravanSeed = seed;
        c.soldOut.clear();
        s.caravanBought.keySet().removeIf(k -> !k.startsWith("s:"));   // wave T4: the trading ship keeps its stock
        s.count("caravans", 1);
        Fx.caravan(level, spot);

        if (Fair.eligible(s)) {
            Fair.start(level, s, arch);
        } else {
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.caravan_arrived_type",
                    arch.label()).withStyle(ChatFormatting.GOLD));
        }
        io.github.operagtx.hearthholm.world.fort.FortManager.maybeCaravanRumour(level, s);
        SettlementService.manager(level).setDirty();
        return trader;
    }

    private static BlockPos spawnPoint(ServerLevel level, BlockPos spot) {
        for (int i = 0; i < 12; i++) {
            double ang = (i * 0.9) + 0.4;
            int x = spot.getX() + (int) Math.round(Math.cos(ang) * 14), z = spot.getZ() + (int) Math.round(Math.sin(ang) * 14);
            if (!level.isLoaded(new BlockPos(x, spot.getY(), z))) continue;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (Math.abs(y - spot.getY()) <= 3 && level.getFluidState(new BlockPos(x, y - 1, z)).isEmpty()) return new BlockPos(x, y, z);
        }
        return spot;
    }

    /** The caravan packs up (also ends any running Market Fair). */
    public static void depart(ServerLevel level, Settlement s) {
        Fair.end(level, s);
        Civic c = s.civic;
        for (UUID id : new UUID[]{c.trader, c.llama}) {
            if (id == null) continue;
            Entity e = level.getEntity(id);
            if (e != null) {
                level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 1, e.getZ(), 8, 0.3, 0.5, 0.3, 0.02);
                e.discard();
            }
        }
        c.trader = null;
        c.llama = null;
        c.caravanEnd = -1;
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.caravan_left").withStyle(ChatFormatting.GRAY));
        SettlementService.manager(level).setDirty();
    }

    /** A trader that outlived its caravan (or its settlement): remove him and the llama on his lead. */
    public static void discardWithLlama(ServerLevel level, TraderEntity t) {
        for (TraderLlama l : level.getEntitiesOfClass(TraderLlama.class, t.getBoundingBox().inflate(16), x -> x.getLeashHolder() == t)) l.discard();
        t.discard();
    }

    public static void registerMarket(ServerLevel level, BlockPos pos) {
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null || s.civic.markets.contains(pos)) return;
        s.civic.markets.add(pos.immutable());
        SettlementService.manager(level).setDirty();
    }

    // ---- trading -----------------------------------------------------------------------------------------

    public static void openFromBlock(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) { SettlementService.say(player, "outside"); return; }
        int vendorIdx = -1;
        if (s.fairActive(level.getGameTime())) {
            int stallIdx = s.fair.stalls.indexOf(pos);
            if (stallIdx >= 0 && Fair.isVendorValid(level, s, stallIdx)) vendorIdx = stallIdx;
        }
        open(player, level, s, pos, vendorIdx);
    }

    public static void openFromTrader(ServerPlayer player, TraderEntity trader) {
        ServerLevel level = player.level();
        SettlementManager mgr = SettlementService.manager(level);
        Settlement s = trader.settlementId() != null ? mgr.byId(trader.settlementId()) : null;
        if (s == null) {
            for (Settlement cand : mgr.all()) {
                if (trader.getUUID().equals(cand.civic.trader) || cand.fair.vendors.contains(trader.getUUID())) {
                    s = cand;
                    break;
                }
            }
        }
        if (s == null) return;
        if (trader.isShip()) {   // wave T4: the sea merchant at the harbour
            if (trader.getUUID().equals(s.harbor.shipTrader)) open(player, level, s, trader.blockPosition(), io.github.operagtx.hearthholm.town.port.Harbor.SHIP_VENDOR);
        } else if (trader.isFairVendor()) {
            if (!Fair.isVendorValid(level, s, trader.vendorIndex())) return;
            open(player, level, s, trader.blockPosition(), trader.vendorIndex());
        } else if (trader.getUUID().equals(s.civic.trader)) {
            open(player, level, s, trader.blockPosition(), -1);
        }
    }

    private static void open(ServerPlayer player, ServerLevel level, Settlement s, BlockPos pos, int vendorIndex) {
        if (!SettlementService.canManage(player, s)) { SettlementService.say(player, "not_owner", s.ownerName); return; }
        if (vendorIndex == io.github.operagtx.hearthholm.town.port.Harbor.SHIP_VENDOR) {
            if (!s.harbor.shipHere(level.getGameTime())) return;
        } else if (!s.civic.caravanHere(level.getGameTime())) {
            long days = Math.max(0, s.civic.lastCaravan + PERIOD - SettlementService.day(level));
            SettlementService.say(player, "caravan_none", days);
            return;
        }
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTrade(view(level, s, pos, player, vendorIndex)));
    }

    public static void handle(ServerPlayer player, Payloads.TradeAction a) {
        if (a.action() != Payloads.TradeAction.REFRESH
                && a.action() != Payloads.TradeAction.BUY
                && a.action() != Payloads.TradeAction.SELL) {
            return;
        }
        ServerLevel level = player.level();
        if (player.distanceToSqr(Vec3.atCenterOf(a.pos())) > TRADE_RANGE_SQR) return;
        Settlement s = SettlementService.manager(level).at(level.dimension(), a.pos());
        if (s == null || !SettlementService.canManage(player, s)) return;

        int vendorIdx = a.vendorIndex();
        boolean ship = vendorIdx == io.github.operagtx.hearthholm.town.port.Harbor.SHIP_VENDOR;
        if (vendorIdx < -1 && !ship) return;
        if (!(ship ? s.harbor.shipHere(level.getGameTime()) : s.civic.caravanHere(level.getGameTime()))) return;
        if (ship) {   // wave T4: near the mooring post or the sea merchant
            Entity sea = s.harbor.shipTrader != null ? level.getEntity(s.harbor.shipTrader) : null;
            boolean nearPost = s.harbor.post != null && a.pos().distSqr(s.harbor.post) <= TRADE_RANGE_SQR;
            boolean nearMerchant = sea != null && a.pos().distSqr(sea.blockPosition()) <= TRADE_RANGE_SQR;
            if (!nearPost && !nearMerchant) return;
        } else if (vendorIdx >= 0) {
            if (!Fair.isVendorValid(level, s, vendorIdx)) return;
            BlockPos stall = s.fair.stalls.get(vendorIdx);
            Entity vendorEnt = level.getEntity(s.fair.vendors.get(vendorIdx));
            boolean nearStall = player.distanceToSqr(Vec3.atCenterOf(stall)) <= TRADE_RANGE_SQR
                    && a.pos().distSqr(stall) <= TRADE_RANGE_SQR;
            boolean nearVendor = vendorEnt != null && player.distanceToSqr(vendorEnt) <= TRADE_RANGE_SQR
                    && a.pos().distSqr(vendorEnt.blockPosition()) <= TRADE_RANGE_SQR;
            if (!nearStall && !nearVendor) return;
        } else {
            Entity mainTrader = s.civic.trader != null ? level.getEntity(s.civic.trader) : null;
            boolean validAnchor = s.civic.markets.contains(a.pos())
                    || a.pos().distSqr(spot(level, s)) <= TRADE_RANGE_SQR
                    || (mainTrader != null && a.pos().distSqr(mainTrader.blockPosition()) <= TRADE_RANGE_SQR);
            if (!validAnchor) return;
        }

        if (a.action() == Payloads.TradeAction.BUY) {
            buy(player, level, s, vendorIdx, a.index());
        } else if (a.action() == Payloads.TradeAction.SELL) {
            sell(player, level, s, a.index());
        }
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTrade(view(level, s, a.pos(), player, vendorIdx)));
    }

    private static void drop(ServerLevel level, Settlement s, ItemStack rest) {
        if (rest.isEmpty()) return;
        BlockPos p = spot(level, s);
        level.addFreshEntity(new ItemEntity(level, p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5, rest));
    }

    private static void giveOrStore(ServerPlayer player, ServerLevel level, Settlement s, List<Container> storage, ItemStack stack, boolean toPlayerFirst) {
        if (stack.isEmpty()) return;
        if (toPlayerFirst) {
            ItemStack copy = stack.copy();
            if (!player.getInventory().add(copy) && !copy.isEmpty()) {
                drop(level, s, Storage.insert(storage, copy));
            }
            return;
        }
        drop(level, s, Storage.insert(storage, stack.copy()));
    }

    /** Buys 1 unit of offer {@code index} from the main caravan. */
    public static boolean buy(ServerPlayer player, ServerLevel level, Settlement s, int index) {
        return buy(player, level, s, -1, index);
    }

    /** Buys 1 unit of offer {@code index} from main caravan ({@code vendorIndex == -1}) or a Fair vendor. */
    public static boolean buy(ServerPlayer player, ServerLevel level, Settlement s, int vendorIndex, int index) {
        if (vendorIndex >= 0 && !Fair.isVendorValid(level, s, vendorIndex)) return false;
        List<CaravanCatalog.Offer> all = offersFor(level, s, vendorIndex);
        if (index < 0 || index >= all.size()) return false;
        CaravanCatalog.Offer o = all.get(index);
        if (soldOut(s, vendorIndex, index, o)) { SettlementService.say(player, "trade_sold_out"); return false; }

        List<Container> storage = Storage.resolve(level, s.storagePositions());
        if (marks(level, s, player) < o.price()) {
            SettlementService.say(player, "trade_no_marks", o.price());
            return false;
        }

        // wave N7.5: animals are created and added to the world BEFORE any mark is taken, with a cap per caravan visit
        boolean animal = "animal".equals(o.kind());
        if (animal) {
            if (s.caravanBought.getOrDefault(ANIMALS_KEY, 0) >= Balance.CARAVAN_MAX_ANIMALS_PER_VISIT) {
                SettlementService.say(player, "trade_animal_cap", Balance.CARAVAN_MAX_ANIMALS_PER_VISIT);
                return false;
            }
            if (!spawnPurchasedAnimal(level, s, o.ref(), player)) {
                SettlementService.say(player, "trade_animal_failed");
                return false;
            }
            s.caravanBought.merge(ANIMALS_KEY, 1, Integer::sum);
        }

        // Pay from warehouse first, then player's pockets
        int left = takeWarehouseMarks(storage, o.price());
        if (left > 0) {
            left -= takeFromPlayer(player, ModItems.HEARTH_MARK, left);
        }

        recordPurchase(s, vendorIndex, index, o);

        switch (o.kind()) {
            case "hire" -> {
                SettlerProfile p = SettlerProfile.random(level.getRandom(), true);
                s.candidates.add(0, p);
                player.sendSystemMessage(Component.translatable("message.hearthholm.trade_hire", p.name()).withStyle(ChatFormatting.GREEN));
            }
            case "animal" -> { /* already spawned above */ }
            case "egg", "book" -> giveOrStore(player, level, s, storage, o.stack(), true);
            default -> giveOrStore(player, level, s, storage, o.stack(), o.stack().is(ModItems.FORT_MAP));
        }
        s.count("caravan_bought", o.price());
        level.playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.8f, 1.2f);
        SettlementService.manager(level).setDirty();
        return true;
    }

    /** Town-level purchase of 1 {@code "item"} offer paid exclusively from warehouse marks (player untouched). */
    public static boolean buyForTown(ServerLevel level, Settlement s, int vendorIndex, int index) {
        if (vendorIndex >= 0 && !Fair.isVendorValid(level, s, vendorIndex)) return false;
        List<CaravanCatalog.Offer> all = offersFor(level, s, vendorIndex);
        if (index < 0 || index >= all.size()) return false;
        CaravanCatalog.Offer o = all.get(index);
        if (!"item".equals(o.kind()) || soldOut(s, vendorIndex, index, o)) return false;
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        if (marks(level, s, null) < o.price()) return false;
        if (takeWarehouseMarks(storage, o.price()) > 0) return false;
        recordPurchase(s, vendorIndex, index, o);
        drop(level, s, Storage.insert(storage, o.stack().copy()));
        s.count("caravan_bought", o.price());
        SettlementService.manager(level).setDirty();
        return true;
    }

    /** Wave W4: takes {@code amount} hearth marks - the warehouse first, then the player's pockets; false (nothing taken) when short. */
    public static boolean payMarks(ServerLevel level, Settlement s, ServerPlayer player, int amount) {
        if (amount <= 0) return true;
        if (marks(level, s, player) < amount) return false;
        int left = takeWarehouseMarks(Storage.resolve(level, s.storagePositions()), amount);
        if (left > 0) left -= takeFromPlayer(player, ModItems.HEARTH_MARK, left);
        return left <= 0;
    }

    private static int takeWarehouseMarks(List<Container> storage, int amount) {
        int left = amount;
        while (left > 0) {
            ItemStack got = Storage.take(storage, st -> st.is(ModItems.HEARTH_MARK), left);
            if (got.isEmpty()) break;
            left -= got.getCount();
        }
        return left;
    }

    private static void recordPurchase(Settlement s, int vendorIndex, int index, CaravanCatalog.Offer o) {
        String key = stockKey(vendorIndex, index);
        int nowBought = boughtCount(s, vendorIndex, index) + 1;
        s.caravanBought.put(key, nowBought);
        if (vendorIndex == -1 && nowBought >= o.maxStock() && !s.civic.soldOut.contains(index)) {
            s.civic.soldOut.add(index);
        }
    }

    private static void insertMarks(ServerLevel level, Settlement s, List<Container> storage, int marks) {
        int rest = marks;
        while (rest > 0) {
            int part = Math.min(rest, 64);
            drop(level, s, Storage.insert(storage, new ItemStack(ModItems.HEARTH_MARK, part)));
            rest -= part;
        }
    }

    private static boolean spawnPurchasedAnimal(ServerLevel level, Settlement s, String ref, ServerPlayer player) {
        EntityType<? extends Mob> type = switch (ref) {
            case "cow" -> EntityTypes.COW;
            case "sheep" -> EntityTypes.SHEEP;
            case "pig" -> EntityTypes.PIG;
            case "chicken" -> EntityTypes.CHICKEN;
            case "horse" -> EntityTypes.HORSE;
            default -> EntityTypes.COW;
        };
        BlockPos marketPos = spot(level, s);
        BlockPos fence = findNearestFence(level, marketPos, 6);
        BlockPos spawnPos = openAnimalSpot(level, fence != null ? fence : marketPos);
        Mob mob = type.create(level, EntitySpawnReason.EVENT);
        if (mob == null) return false;
        mob.snapTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, level.getRandom().nextFloat() * 360f, 0f);
        mob.setPersistenceRequired();
        if (mob instanceof Horse horse) {
            horse.setTamed(true);
            horse.setOwner(player);
        }
        if (!level.addFreshEntity(mob)) return false;
        if (fence != null) {
            LeashFenceKnotEntity knot = LeashFenceKnotEntity.getOrCreateKnot(level, fence);
            mob.setLeashedTo(knot, true);
        }
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, mob.getX(), mob.getY() + 0.8, mob.getZ(), 10, 0.4, 0.3, 0.4, 0.05);
        player.sendSystemMessage(Component.translatable("message.hearthholm.trade_animal",
                Component.translatable("trade.hearthholm.animal." + ref)).withStyle(ChatFormatting.GREEN));
        return true;
    }

    private static @Nullable BlockPos findNearestFence(ServerLevel level, BlockPos center, int radius) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-radius, -2, -radius), center.offset(radius, 2, radius))) {
            if (!level.isLoaded(p) || !level.getBlockState(p).is(BlockTags.FENCES)) continue;
            double d = p.distSqr(center);
            if (d < bestD) {
                bestD = d;
                best = p.immutable();
            }
        }
        return best;
    }

    private static BlockPos openAnimalSpot(ServerLevel level, BlockPos near) {
        int[][] offsets = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}};
        for (int[] o : offsets) {
            BlockPos p = near.offset(o[0], 0, o[1]);
            if (level.isLoaded(p)
                    && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                    && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) {
                return p;
            }
        }
        return near.above();
    }

    /**
     * Sells spare warehouse stock + player inventory items of line {@code index}; returns marks earned.
     * High-value treasures ({@code marksPerBatch >= 5}) sell 1 batch per click so players never dump diamonds by mistake;
     * bulk commodities sell up to 256 items per click.
     */
    public static int sell(ServerPlayer player, ServerLevel level, Settlement s, int index) {
        List<Views.SellLine> lines = sells(level, s, player);
        if (index < 0 || index >= lines.size()) return 0;
        Views.SellLine l = lines.get(index);
        int maxBatches = l.marksPerBatch() >= 5 ? 1 : Math.max(1, Math.min(l.spare(), 256) / l.batchSize());
        int batches = Math.min(l.spare() / l.batchSize(), maxBatches);
        int wantItems = batches * l.batchSize();
        if (wantItems <= 0) return 0;

        List<Container> storage = Storage.resolve(level, s.storagePositions());
        int reserve = 0;
        for (CaravanCatalog.SellRate r : CaravanCatalog.sellRates()) {
            if (r.item() == l.stack().getItem()) { reserve = r.reserve(); break; }
        }
        int whSpare = Math.max(0, Storage.count(storage, st -> st.is(l.stack().getItem())) - reserve);
        int takeWh = Math.min(wantItems, whSpare);
        int taken = 0;
        while (taken < takeWh) {
            ItemStack got = Storage.take(storage, st -> st.is(l.stack().getItem()), takeWh - taken);
            if (got.isEmpty()) break;
            taken += got.getCount();
        }
        if (taken < wantItems) {
            taken += takeFromPlayer(player, l.stack().getItem(), wantItems - taken);
        }

        int actualBatches = taken / l.batchSize();
        if (actualBatches <= 0) return 0;
        int marks = actualBatches * l.marksPerBatch();
        insertMarks(level, s, storage, marks);
        s.count("caravan_sold", marks);
        level.playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.8f, 0.9f);
        SettlementService.manager(level).setDirty();
        return marks;
    }

    /** Town-level sale of up to {@code batches} surplus warehouse batches (respects {@code rate.reserve()}; returns marks earned). */
    public static int sellForTown(ServerLevel level, Settlement s, CaravanCatalog.SellRate rate, int batches) {
        if (batches <= 0) return 0;
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        int whSpare = Math.max(0, Storage.count(storage, st -> st.is(rate.item())) - rate.reserve());
        int wantBatches = Math.min(batches, whSpare / rate.batchSize());
        int wantItems = wantBatches * rate.batchSize();
        if (wantItems <= 0) return 0;

        int taken = 0;
        while (taken < wantItems) {
            ItemStack got = Storage.take(storage, st -> st.is(rate.item()), wantItems - taken);
            if (got.isEmpty()) break;
            taken += got.getCount();
        }
        int actualBatches = taken / rate.batchSize();
        int rem = taken - actualBatches * rate.batchSize();
        if (rem > 0) drop(level, s, Storage.insert(storage, new ItemStack(rate.item(), rem)));
        if (actualBatches <= 0) return 0;

        boolean isDemanded = CaravanCatalog.demandedItems(s.civic.caravanSeed).contains(rate.item());
        int marks = actualBatches * sellMarksPerBatch(rate, isDemanded, s.fairActive(level.getGameTime()), Seasons.season(level));
        insertMarks(level, s, storage, marks);
        s.count("caravan_sold", marks);
        SettlementService.manager(level).setDirty();
        return marks;
    }
}
