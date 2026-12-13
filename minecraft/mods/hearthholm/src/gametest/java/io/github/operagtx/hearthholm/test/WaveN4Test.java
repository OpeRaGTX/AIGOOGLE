package io.github.operagtx.hearthholm.test;

import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.client.screen.TradeScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.trader.TraderEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.Fair;
import io.github.operagtx.hearthholm.town.MerchantArchetype;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave N4:
 * <ol>
 *   <li>(a) Merchant archetypes (no back-to-back repeats), tier-scaled offer counts, &plusmn;15% price variance, zero blueprints/empty stacks;</li>
 *   <li>(b) Purchasing livestock spawns a live leashed animal at the market; limited stock locks at 0;</li>
 *   <li>(c) High-demand sell items pay +50% marks and display with gold Demand marker in TradeScreen;</li>
 *   <li>(d) Market Fair at Village+ with market stalls: day-before notice, 200% stay, up to 3 extra vendors of distinct archetypes,
 *       +20% sell bonus, settlers visiting in FairActivity (+4 mood), stall break cleanup, save round-trip, and renown + chronicle on end;</li>
 *   <li>(e) C2S security validation on TradeAction (range, invalid indices, non-owner).</li>
 * </ol>
 */
final class WaveN4Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN4Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N4 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("N4 VERIFY TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        // ---- (a) 20 visits across tiers: archetypes never repeat twice, count matches tier, variance +-15% ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            int savedRenown = st.renown;
            int savedSeed = st.civic.caravanSeed;
            Integer savedArch = st.stats.get("last_archetype");
            Integer savedArchSeed = st.stats.get("caravan_arch_seed");

            int[] tierRenowns = {80, 320, 1050, 3100};
            MerchantArchetype prev = null;
            for (int v = 0; v < 20; v++) {
                int tierTarget = (v % 4) + 1;
                st.renown = tierRenowns[tierTarget - 1];
                int seed = 50000 + v * 7919;
                st.civic.caravanSeed = seed;
                MerchantArchetype arch = MerchantArchetype.chooseAndRecord(st, seed);
                check(prev == null || arch != prev, "Archetype repeated back-to-back on visit " + v + ": " + arch);
                prev = arch;

                List<CaravanCatalog.Offer> offers = Caravan.offers(sl, st);
                int expectedCount = Balance.CARAVAN_OFFERS_BY_TIER[st.tier().index()];
                check(offers.size() == expectedCount,
                        "Visit " + v + " tier=" + st.tier().key() + " expected " + expectedCount + " offers, got " + offers.size());

                for (CaravanCatalog.Offer o : offers) {
                    check(o != null && o.stack() != null && !o.stack().isEmpty(), "Null or empty offer stack on visit " + v);
                    check(!"blueprint".equals(o.kind()), "Blueprint offer forbidden on visit " + v);
                    int minP = Math.max(1, (o.basePrice() * (100 - Balance.CARAVAN_PRICE_VARIANCE_PERCENT) + 50) / 100);
                    int maxP = Math.max(1, (o.basePrice() * (100 + Balance.CARAVAN_PRICE_VARIANCE_PERCENT) + 50) / 100);
                    check(o.price() >= minP && o.price() <= maxP,
                            "Offer price " + o.price() + " outside +-15% [" + minP + "," + maxP + "] for base " + o.basePrice());
                }
            }
            st.renown = Math.max(savedRenown, 120); // Hamlet (below Village) for parts (b)-(c)
            st.civic.caravanSeed = savedSeed;
            if (savedArch == null) st.stats.remove("last_archetype");
            else st.stats.put("last_archetype", savedArch);
            if (savedArchSeed == null) st.stats.remove("caravan_arch_seed");
            else st.stats.put("caravan_arch_seed", savedArchSeed);
            log("N4 (a) 20-visit archetype/tier/variance check OK");
        });

        // ---- (b) & (c): Buy Cow (spawns leashed at market), exhaust stock, sell +50% demand item, screenshot TradeScreen ----
        final BlockPos[] stall1Ref = new BlockPos[1];
        final BlockPos[] stall2Ref = new BlockPos[1];
        final BlockPos[] fenceRef = new BlockPos[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);

            // Place stall1 + fence on the open flat plaza west of Town Hall (never overlapping existing buildings)
            BlockPos stall1 = O.offset(-11, 0, -5);
            BlockPos fence = stall1.offset(-2, 0, 0);
            sl.setBlock(stall1, ModBlocks.MARKET_STALL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(fence, Blocks.OAK_FENCE.defaultBlockState(), 3);
            Caravan.registerMarket(sl, stall1);
            stall1Ref[0] = stall1;
            fenceRef[0] = fence;

            // Keep Hamlet tier (no Fair yet) and find a seed where main caravan is FARMER with a "cow" offer
            st.renown = 120;
            st.stats.put("tier_seen", 2);
            st.stats.remove("last_archetype");
            st.stats.remove("caravan_arch_seed");

            var trader = Caravan.arrive(sl, st);
            check(trader != null && !st.fair.active, "Caravan arrives at Hamlet without starting Fair");

            int cowSeed = -1;
            for (int cand = 1000; cand < 2000; cand++) {
                st.civic.caravanSeed = cand;
                st.stats.put("last_archetype", MerchantArchetype.FARMER.ordinal());
                st.stats.put("caravan_arch_seed", cand);
                for (var o : Caravan.offers(sl, st)) {
                    if ("animal".equals(o.kind()) && "cow".equals(o.ref())) {
                        cowSeed = cand;
                        break;
                    }
                }
                if (cowSeed >= 0) break;
            }
            check(cowSeed >= 0, "Must find a Farmer seed offering a live cow");
            st.caravanBought.clear();
            st.civic.soldOut.clear();

            // Stock marks + high-demand items in player inventory for selling & TradeScreen screenshot
            var wh = Storage.resolve(sl, st.storagePositions());
            Storage.insert(wh, new ItemStack(ModItems.HEARTH_MARK, 300));
            p.getInventory().clearContent();
            Set<Item> demanded = CaravanCatalog.demandedItems(st.civic.caravanSeed);
            check(demanded.size() == Balance.CARAVAN_DEMAND_COUNT, "Expected 2 demanded items, got " + demanded.size());
            for (Item dItem : demanded) {
                p.getInventory().add(new ItemStack(dItem, 32));
            }
            p.getInventory().add(new ItemStack(Items.COBBLESTONE, 64));

            // Check sell list has demanded items at +50%
            var sells = Caravan.sells(sl, st, p);
            int demandIdx = -1;
            int expectedMarks = 0;
            for (int i = 0; i < sells.size(); i++) {
                var line = sells.get(i);
                if (line.demanded()) {
                    demandIdx = i;
                    int baseRate = 1;
                    for (var sr : CaravanCatalog.sellRates()) {
                        if (sr.item() == line.stack().getItem()) { baseRate = sr.marksPerBatch(); break; }
                    }
                    expectedMarks = CaravanCatalog.effectiveSellMarks(baseRate, true, false);
                    check(line.marksPerBatch() == expectedMarks,
                            "Demanded item marks " + line.marksPerBatch() + " != expected +50% " + expectedMarks);
                    break;
                }
            }
            check(demandIdx >= 0, "Sell list must expose demanded item with demanded=true");

            int marksBeforeSell = Caravan.marks(sl, st, p);
            int earned = Caravan.sell(p, sl, st, demandIdx);
            check(earned > 0 && Caravan.marks(sl, st, p) == marksBeforeSell + earned,
                    "Selling demanded item must grant +50% payout: earned=" + earned);
            check(earned % expectedMarks == 0, "Earned " + earned + " must be multiple of +50% rate " + expectedMarks);
            log("N4 (c) demanded sell earned=" + earned + " ratePerBatch=" + expectedMarks);

            // Re-top one demanded item so TradeScreen screenshot clearly shows the golden Demand badge!
            p.getInventory().add(new ItemStack(demanded.iterator().next(), 32));

            // Buy the Cow offer and check live Cow spawned & leashed to fence
            List<CaravanCatalog.Offer> offers = Caravan.offers(sl, st);
            int cowIdx = -1;
            for (int i = 0; i < offers.size(); i++) {
                if ("animal".equals(offers.get(i).kind()) && "cow".equals(offers.get(i).ref())) {
                    cowIdx = i;
                    break;
                }
            }
            int cowsBefore = sl.getEntitiesOfClass(Cow.class, new AABB(stall1).inflate(16)).size();
            check(Caravan.buy(p, sl, st, cowIdx), "Buying cow offer must succeed");
            List<Cow> cowsAfter = sl.getEntitiesOfClass(Cow.class, new AABB(stall1).inflate(16));
            check(cowsAfter.size() == cowsBefore + 1, "Cow entity must spawn near market stall");
            boolean anyLeashed = cowsAfter.stream().anyMatch(Cow::isLeashed);
            check(anyLeashed, "Purchased cow must be leashed to the nearby fence");

            // Exhaust offer 0 stock down to 0 and verify server rejects further buy
            int max0 = offers.get(0).maxStock();
            for (int k = Caravan.boughtCount(st, 0); k < max0; k++) {
                check(Caravan.buy(p, sl, st, 0), "Buying slot 0 up to maxStock must succeed");
            }
            check(Caravan.remainingStock(st, 0, offers.get(0)) == 0, "Remaining stock must reach 0");
            check(!Caravan.buy(p, sl, st, 0), "Server must reject purchase when stock is 0");
            log("N4 (b) cowSpawnLeashed=" + anyLeashed + " soldOutRejected=true");

            // Open TradeScreen for screenshot hh_n4_01_caravan_archetype
            p.teleportTo(sl, stall1.getX() + 0.5, stall1.getY(), stall1.getZ() + 3.0, Set.of(), 180f, 10f, false);
            Caravan.openFromBlock(p, stall1);
        });

        ctx.waitForScreen(TradeScreen.class);
        ctx.waitTicks(120); // allow any achievement/recipe toast to fade cleanly
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TradeScreen ts) {
                check(ts.truncatedLabels().isEmpty(), "TradeScreen has truncated buttons: " + ts.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_n4_01_caravan_archetype");
        ctx.setScreen(() -> null);

        // ---- (d) Market Fair: 2 stalls, Village+, day-before notice, 200% stay, 2 vendors, FairActivity, +20% sell, end ----
        sp.getServer().runCommand("time set 147000"); // Day 6 daytime so lastCaravan=0 triggers day-before Fair notice
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            Caravan.depart(sl, st);

            // Add 2nd stall and upgrade to Village tier
            BlockPos stall2 = stall1Ref[0].offset(5, 0, 0);
            sl.setBlock(stall2, ModBlocks.MARKET_STALL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            Caravan.registerMarket(sl, stall2);
            stall2Ref[0] = stall2;
            st.renown = 400;
            st.rescan(sl);
            check(st.hallValid() && st.warehouseValid(), "Hall and warehouse must remain valid for Fair");
            check(st.tier().index() >= 2 && Fair.eligible(st), "Village with 2 stalls must be Fair eligible (tier=" + st.tier().key() + " markets=" + st.civic.markets.size() + ")");

            // Day-before announcement check (day 6 == 0 + PERIOD - 1)
            st.civic.lastCaravan = 0;
            st.civic.caravanEnd = -1;
            st.stats.remove("fair_announce_day");
            Caravan.tick(sl, st);
            check(st.stats.getOrDefault("fair_announce_day", -1) == (int) SettlementService.day(sl),
                    "Fair day-before announcement must fire 1 day before caravan arrival");

            // Start Fair via Caravan.arrive
            var mainTrader = Caravan.arrive(sl, st);
            check(mainTrader != null, "Main caravan trader must spawn for Fair");
            check(st.fair.active && st.fairActive(sl.getGameTime()), "Fair must activate at Village+ with stalls");
            long duration = st.civic.caravanEnd - st.fair.startTick;
            long expectedDur = (long) Caravan.STAY * Balance.FAIR_STAY_PERCENT / 100L;
            check(duration == expectedDur, "Fair duration must be 200% of STAY (" + duration + " vs " + expectedDur + ")");
            check(st.fair.vendors.size() == 2, "Expected 2 street vendors for 2 stalls, got " + st.fair.vendors.size());

            MerchantArchetype mainArch = MerchantArchetype.current(st);
            for (int i = 0; i < 2; i++) {
                var ent = sl.getEntity(st.fair.vendors.get(i));
                check(ent instanceof TraderEntity te && te.isFairVendor(), "Vendor " + i + " must be TraderEntity with isFairVendor=true");
                MerchantArchetype vArch = Fair.vendorArchetype(st, i);
                check(vArch != mainArch, "Fair vendor " + i + " archetype must differ from main caravan (" + vArch + " vs " + mainArch + ")");
                check(!Caravan.offersFor(sl, st, i).isEmpty(), "Fair vendor " + i + " must have 5-6 offers");
            }

            // Check +20% sell bonus during Fair
            ServerPlayer p = player(server);
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(ModItems.food("honey_pie"), 4));
            var fairSells = Caravan.sells(sl, st, p);
            boolean checkedFairBonus = false;
            Set<Item> demandedNow = CaravanCatalog.demandedItems(st.civic.caravanSeed);
            for (var line : fairSells) {
                if (line.stack().is(ModItems.food("honey_pie"))) {
                    int exp = CaravanCatalog.effectiveSellMarks(3, demandedNow.contains(line.stack().getItem()), true);
                    check(line.marksPerBatch() == exp && exp >= 4, "Fair sell bonus +20% failed for honey_pie: got " + line.marksPerBatch());
                    checkedFairBonus = true;
                }
            }
            check(checkedFairBonus, "Honey pie sell line missing during Fair");

            // Position main trader neatly between stalls for overview photo and put 2 settlers in leisure nearby
            mainTrader.snapTo(stall1Ref[0].getX() + 2.5, stall1Ref[0].getY(), stall1Ref[0].getZ() + 0.5, 0f, 0f);
            topUp(server, 2);
            List<SettlerEntity> residents = settlers(server);
            for (int i = 0; i < Math.min(2, residents.size()); i++) {
                SettlerEntity se = residents.get(i);
                se.setFood(SettlerEntity.MAX_FOOD);
                se.snapTo(stall1Ref[0].getX() + 1.5 + i * 3.0, stall1Ref[0].getY(), stall1Ref[0].getZ() + 5.0, 0f, 0f);
                se.brain().pause();
            }
        });

        // Switch to leisure time (day 6 + 11500 ticks: the R4 workday ends at 11160, sleep starts at 12600) so settlers run FairActivity
        sp.getServer().runCommand("time set 155500");
        sp.getServer().runOnServer(server -> {
            for (SettlerEntity se : settlers(server)) se.brain().pause();
        });
        final boolean[] fairActivitySeen = {false};
        final boolean[] fairThoughtSeen = {false};
        for (int step = 0; step < 60; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                for (SettlerEntity se : settlers(server)) {
                    if ("FairActivity".equals(se.brain().currentActivity())) fairActivitySeen[0] = true;
                    if (se.hasThought("fair")) fairThoughtSeen[0] = true;
                }
            });
            if (fairActivitySeen[0] && fairThoughtSeen[0]) break;
        }
        sp.getServer().runOnServer(server -> {
            if (!fairActivitySeen[0]) {
                Settlement dst = town(server);
                long gt = server.overworld().getGameTime();
                log("N4 DIAG fairActive=" + dst.fairActive(gt) + " stalls=" + dst.fair.stalls.size() + " alarm=" + dst.alarm
                        );
                for (SettlerEntity se : settlers(server))
                    log("N4 DIAG " + se.getName().getString() + " prof=" + se.professionId() + " work=" + se.isWorkTime()
                            + " arrived=" + se.hasArrived() + " sleeping=" + se.isSleeping() + " party=" + se.inParty()
                            + " target=" + se.getTarget() + " leaving=" + se.isLeaving() + " act=" + se.brain().currentActivity()
                            + " status=" + se.status().getString());
            }
            check(fairActivitySeen[0], "At least one settler must enter FairActivity during leisure");
            check(fairThoughtSeen[0], "Settler visiting fair stall must gain 'fair' thought (+4)");
            ServerPlayer p = player(server);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            BlockPos mid = stall1Ref[0].offset(2, 0, 0);
            p.teleportTo(server.overworld(), mid.getX() + 0.5, mid.getY() + 3.2, mid.getZ() + 7.5, Set.of(), 180f, 22f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_n4_02_fair_overview");
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.waitTicks(4);

        // Open street vendor #0 TradeScreen and screenshot hh_n4_03_fair_vendor
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            var vendor0 = (TraderEntity) sl.getEntity(st.fair.vendors.getFirst());
            check(vendor0 != null, "Fair vendor 0 entity must be loaded");
            p.teleportTo(sl, vendor0.getX(), vendor0.getY(), vendor0.getZ() + 2.0, Set.of(), 180f, 5f, false);
            Caravan.openFromTrader(p, vendor0);
        });
        ctx.waitForScreen(TradeScreen.class);
        ctx.waitTicks(8);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TradeScreen ts) {
                try {
                    var f = TradeScreen.class.getDeclaredField("view");
                    f.setAccessible(true);
                    var v = (io.github.operagtx.hearthholm.network.Views.Trade) f.get(ts);
                    check(v.vendorIndex() == 0 && v.fairActive(), "Street vendor TradeScreen must carry vendorIndex=0 and fairActive=true");
                } catch (ReflectiveOperationException e) {
                    fail("Cannot inspect TradeScreen view: " + e);
                }
            }
        });
        ctx.takeScreenshot("hh_n4_03_fair_vendor");
        ctx.setScreen(() -> null);

        // Verify Town Hall Overview shows Fair status without truncated labels
        sp.getServer().runOnServer(server -> SettlementService.openTownHall(player(server), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TownHallScreen th) {
                check(th.truncatedLabels().isEmpty(), "TownHallScreen Overview has truncated buttons: " + th.truncatedLabels());
            }
        });
        ctx.setScreen(() -> null);

        // Verify breaking stall #1 removes vendor #1, codec round-trip & backwards compatibility, and Fair end grants renown + chronicle
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            UUID v1Id = st.fair.vendors.get(1);
            sl.setBlock(stall2Ref[0], Blocks.AIR.defaultBlockState(), 3);
            Caravan.tick(sl, st);
            check(!Fair.isVendorValid(sl, st, 1) && sl.getEntity(v1Id) == null,
                    "Breaking market stall during fair must dismiss its street vendor");
            check(Fair.isVendorValid(sl, st, 0), "Vendor 0 must remain active when stall 1 is intact");

            // Settlement.CODEC round-trip with FairState AND backwards compatibility without "fair"
            var encoded = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, st).getOrThrow().getAsJsonObject();
            Settlement roundTrip = Settlement.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            check(roundTrip.fair.active && roundTrip.fair.stalls.size() == 2 && roundTrip.fair.seed == st.fair.seed,
                    "Settlement.CODEC round-trip must preserve FairState");
            encoded.remove("fair");
            Settlement oldSave = Settlement.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            check(!oldSave.fair.active && oldSave.fair.vendors.isEmpty() && oldSave.fair.stalls.isEmpty(),
                    "Old save without 'fair' key must load with inactive FairState");

            // End Fair -> +FAIR_RENOWN and ChronicleEntry.KIND_FAIR
            int renownBeforeEnd = st.renown;
            int chronBefore = st.chronicle.size();
            Caravan.depart(sl, st);
            check(!st.fair.active && st.fair.vendors.isEmpty(), "Fair must be inactive after departure");
            check(st.renown == renownBeforeEnd + Balance.FAIR_RENOWN,
                    "Fair end must award +" + Balance.FAIR_RENOWN + " renown (" + renownBeforeEnd + "->" + st.renown + ")");
            check(st.chronicle.size() > chronBefore && ChronicleEntry.KIND_FAIR.equals(st.chronicle.getFirst().kind()),
                    "Fair end must record KIND_FAIR in settlement chronicle");

            // ---- (e) Security checks on TradeAction ----
            Caravan.arrive(sl, st);
            int stock0Before = Caravan.boughtCount(st, 0);
            int marksBeforeSec = Caravan.marks(sl, st, player(server));
            ServerPlayer p = player(server);

            // 1. Far position (> TRADE_RANGE_SQR)
            Caravan.handle(p, new Payloads.TradeAction(stall1Ref[0].offset(50, 0, 50), Payloads.TradeAction.BUY, 0, -1));
            // 2. Invalid vendor index
            Caravan.handle(p, new Payloads.TradeAction(stall1Ref[0], Payloads.TradeAction.BUY, 0, 99));
            Caravan.handle(p, new Payloads.TradeAction(stall1Ref[0], Payloads.TradeAction.BUY, 0, -2));
            // 3. Out-of-bounds offer index
            Caravan.handle(p, new Payloads.TradeAction(stall1Ref[0], Payloads.TradeAction.BUY, 999, -1));
            Caravan.handle(p, new Payloads.TradeAction(stall1Ref[0], Payloads.TradeAction.BUY, -1, -1));
            // 4. Non-owner in survival mode
            p.setGameMode(GameType.SURVIVAL);
            UUID origOwner = st.owner;
            try {
                // Verify SettlementService.canManage denies non-owner in survival and Caravan.handle rejects
                var fOwner = Settlement.class.getDeclaredField("owner");
                fOwner.setAccessible(true);
                fOwner.set(st, UUID.randomUUID());
                p.teleportTo(sl, stall1Ref[0].getX() + 0.5, stall1Ref[0].getY(), stall1Ref[0].getZ() + 2.0, Set.of(), 180f, 0f, false);
                Caravan.handle(p, new Payloads.TradeAction(stall1Ref[0], Payloads.TradeAction.BUY, 0, -1));
                fOwner.set(st, origOwner);
            } catch (ReflectiveOperationException ex) {
                fail("Reflection error during security check: " + ex);
            } finally {
                p.setGameMode(GameType.CREATIVE);
            }
            check(Caravan.boughtCount(st, 0) == stock0Before && Caravan.marks(sl, st, p) == marksBeforeSec,
                    "Security checks failed: unauthorized/invalid TradeAction altered stock or marks!");
            Caravan.depart(sl, st);
            log("N4 (d)&(e) Fair + security checks OK");
        });

        TestKit.setLang(ctx, "en_us");
        log("N4 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveN4Test failed: " + FAILS);
        }
    }
}
