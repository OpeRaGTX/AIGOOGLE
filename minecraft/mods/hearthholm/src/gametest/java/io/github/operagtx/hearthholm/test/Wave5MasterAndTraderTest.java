package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.MasterDialogScreen;
import io.github.operagtx.hearthholm.client.screen.TradeScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.master.TavernMasterEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.Tavern;
import io.github.operagtx.hearthholm.town.TavernMasters;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave 5:
 * <ol>
 *   <li><b>Reworked Caravan Trader</b>: shuffled limited-stock offers (ZERO blueprints across 50 seeds),
 *       fair tiered selling economy (cheap bulk 32 cobble = 1 mark, mid honey pie = 3 marks, rare diamond = 12 marks
 *       sold 1-by-1), real enchanted books, and 100-mark collector's mob spawn egg.</li>
 *   <li><b>Traveling Master in the Tavern</b>: full 4-phase lifecycle — spawns at village edge, walks into tavern
 *       without opening vanilla fence gates, sits on an indoor tavern chair, interacts through all dialog stages
 *       (treat fine meal -> deliver mini-errand -> train resident +1★ aptitude &amp; XP, plus gift reward check),
 *       stands up and gracefully walks back out of town.</li>
 * </ol>
 */
final class Wave5MasterAndTraderTest {
    private static final List<String> FAILS = new ArrayList<>();

    private Wave5MasterAndTraderTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("WAVE5 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE5 VERIFY TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        // =========================================================================
        // SCENARIO 1: Reworked Caravan Trader (shuffled stock, fair economy, no blueprints, book, 100m spawn egg!)
        // =========================================================================
        final BlockPos[] traderPosRef = new BlockPos[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            ServerPlayer p = player(server);
            st.renown = Math.max(st.renown, 120); // Hamlet+

            // 1a. Verify ZERO blueprints across 50 random seeds AND genuine shuffling between visits!
            Set<String> firstSignatures = new HashSet<>();
            int eggAppearances = 0;
            for (int seed = 1; seed <= 50; seed++) {
                st.civic.caravanSeed = seed * 9973;
                List<CaravanCatalog.Offer> offers = Caravan.offers(sl, st);
                check(offers.size() >= 8, "Expected >= 8 rotating caravan offers for seed " + seed);
                for (CaravanCatalog.Offer o : offers) {
                    check(!o.kind().equals("blueprint"), "Caravan must NEVER sell blueprints! Found on seed " + seed);
                    if (o.kind().equals("egg")) {
                        eggAppearances++;
                        check(o.price() == Balance.PRICE_COLLECTOR_EGG && o.maxStock() == 1,
                                "Collector egg must be 100 marks with maxStock=1");
                    }
                }
                firstSignatures.add(offers.get(0).stack().getItem().toString() + "|" + offers.get(2).stack().getItem());
            }
            log("WAVE5 S1a shuffle: uniqueAssortments=" + firstSignatures.size() + "/50 eggAppearances=" + eggAppearances + "/50");
            check(firstSignatures.size() >= 15, "Caravan offers must genuinely shuffle across visits (unique=" + firstSignatures.size() + ")");
            check(eggAppearances >= 8 && eggAppearances <= 42, "Collector spawn egg should appear randomly (~45%), got " + eggAppearances + "/50");

            // 1b. Spawn actual Caravan with seed 100100 (guaranteed collector egg + enchanted book + full rotating mix!)
            var trader = Caravan.arrive(sl, st);
            check(trader != null, "Caravan trader must spawn");
            st.civic.caravanSeed = 100100;
            st.caravanBought.clear();
            st.civic.soldOut.clear();
            traderPosRef[0] = trader.blockPosition().immutable();

            // Stock warehouse & player inventory with tiered sellable items + marks
            var wh = Storage.resolve(sl, st.storagePositions());
            Storage.insert(wh, new ItemStack(Items.COBBLESTONE, 128));
            Storage.insert(wh, new ItemStack(ModItems.HEARTH_MARK, 220));
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.WHEAT, 32));
            p.getInventory().add(new ItemStack(ModItems.food("honey_pie"), 6));
            p.getInventory().add(new ItemStack(Items.DIAMOND, 2));
            p.getInventory().add(new ItemStack(Items.EMERALD, 2));

            // Check sell list includes bulk cheap (cobble/wheat = 1m), mid (honey_pie = 3m), rare (diamond = 12m, emerald = 5m)
            var sells = Caravan.sells(sl, st, p);
            boolean hasCobble = false, hasWheat = false, hasHoneyPie = false, hasDiamond = false;
            int cobbleIdx = -1, honeyPieIdx = -1, diamondIdx = -1;
            for (int i = 0; i < sells.size(); i++) {
                var line = sells.get(i);
                if (line.stack().is(Items.COBBLESTONE)) { hasCobble = true; cobbleIdx = i; check(line.batchSize() == 32 && line.marksPerBatch() == 1, "Cobble rate should be 32->1m"); }
                if (line.stack().is(Items.WHEAT)) { hasWheat = true; check(line.batchSize() == 16 && line.marksPerBatch() == 1, "Wheat rate should be 16->1m"); }
                if (line.stack().is(ModItems.food("honey_pie"))) { hasHoneyPie = true; honeyPieIdx = i; check(line.marksPerBatch() == 3, "Honey pie should pay 3m per 2"); }
                if (line.stack().is(Items.DIAMOND)) { hasDiamond = true; diamondIdx = i; check(line.batchSize() == 1 && line.marksPerBatch() == 12, "Diamond should pay 12m per 1"); }
            }
            check(hasCobble && hasWheat && hasHoneyPie && hasDiamond,
                    "Sell list missing tiered items: cobble=" + hasCobble + " wheat=" + hasWheat + " honeyPie=" + hasHoneyPie + " diamond=" + hasDiamond);

            // Sell 1 diamond (must sell ONLY 1 per click for 12 marks, leaving 1 diamond safely in player inventory!)
            int marksBefore = Caravan.marks(sl, st, p);
            int diaEarned = Caravan.sell(p, sl, st, diamondIdx);
            int diaLeft = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).is(Items.DIAMOND)) diaLeft += p.getInventory().getItem(i).getCount();
            }
            log("WAVE5 S1b sell diamond: earned=" + diaEarned + " diamondsLeft=" + diaLeft + " marks=" + marksBefore + "->" + Caravan.marks(sl, st, p));
            check(diaEarned == 12 && diaLeft == 1, "Selling diamond must earn 12 marks and sell 1-by-1 (earned=" + diaEarned + ", left=" + diaLeft + ")");

            // Sell honey pies & cobblestone
            var sells2 = Caravan.sells(sl, st, p);
            int pieEarned = 0;
            for (int i = 0; i < sells2.size(); i++) {
                if (sells2.get(i).stack().is(ModItems.food("honey_pie"))) { pieEarned = Caravan.sell(p, sl, st, i); break; }
            }
            check(pieEarned == 9, "Selling 6 honey pies (3 batches * 3m) must earn 9 marks, got " + pieEarned);

            // Open TradeScreen for Russian UI screenshot BEFORE buying out stock!
            p.teleportTo(sl, trader.getX() + 0.5, trader.getY(), trader.getZ() + 3.0, Set.of(), 180f, 10f, false);
            Caravan.openFromTrader(p, trader);
        });

        ctx.waitForScreen(TradeScreen.class);
        ctx.waitTicks(120);
        ctx.takeScreenshot("hh_w5_01_trader_reworked_gui");
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TradeScreen ts) ts.scrollBuyToEnd();
        });
        ctx.waitTicks(4);
        ctx.takeScreenshot("hh_w5_01b_trader_rare_offers");
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            ServerPlayer p = player(server);
            List<CaravanCatalog.Offer> offers = Caravan.offers(sl, st);

            // Buy slot 0 repeatedly until its limited stock runs out, then verify blocked!
            int max0 = offers.get(0).maxStock();
            for (int k = 0; k < max0; k++) {
                check(Caravan.buy(p, sl, st, 0), "Purchase " + (k + 1) + "/" + max0 + " of slot 0 must succeed");
            }
            check(Caravan.remainingStock(st, 0, offers.get(0)) == 0, "Slot 0 remaining stock must reach 0");
            check(!Caravan.buy(p, sl, st, 0), "Buying sold-out slot 0 must be rejected!");

            // Buy the Enchanted Book and verify real STORED_ENCHANTMENTS
            int bookIdx = -1, eggIdx = -1;
            for (int i = 0; i < offers.size(); i++) {
                if (offers.get(i).kind().equals("book")) bookIdx = i;
                if (offers.get(i).kind().equals("egg")) eggIdx = i;
            }
            check(bookIdx >= 0 && eggIdx >= 0, "Caravan seed 100100 must include enchanted book & collector spawn egg");
            check(offers.get(bookIdx).price() == Balance.PRICE_ENCHANTED_BOOK && Balance.PRICE_ENCHANTED_BOOK == 50,
                    "Enchanted book must cost exactly 50 marks, got " + offers.get(bookIdx).price());
            int marksBeforeBook = Caravan.marks(sl, st, p);
            check(Caravan.buy(p, sl, st, bookIdx), "Buying enchanted book must succeed");
            check(Caravan.marks(sl, st, p) == marksBeforeBook - offers.get(bookIdx).price(), "Marks must decrease by book price");
            boolean foundRealBook = false;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack stItem = p.getInventory().getItem(i);
                if (stItem.is(Items.ENCHANTED_BOOK)) {
                    ItemEnchantments ench = stItem.get(DataComponents.STORED_ENCHANTMENTS);
                    if (ench != null && !ench.isEmpty()) foundRealBook = true;
                }
            }
            check(foundRealBook, "Player must receive a real Enchanted Book with stored enchantments!");

            // Buy the 100-Mark Collector's Spawn Egg!
            int marksBeforeEgg = Caravan.marks(sl, st, p);
            check(Caravan.buy(p, sl, st, eggIdx), "Buying 100-mark collector spawn egg must succeed");
            check(Caravan.marks(sl, st, p) == marksBeforeEgg - 100, "Collector spawn egg must cost exactly 100 marks");
            check(!Caravan.buy(p, sl, st, eggIdx), "Collector spawn egg (stock=1) must be sold out after buying");
            boolean foundEgg = false;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).is(offers.get(eggIdx).stack().getItem())) foundEgg = true;
            }
            check(foundEgg, "Player must receive the purchased collector spawn egg!");
            log("WAVE5 S1 RESULT: limitedStockOK=true bookEnchanted=" + foundRealBook + " collectorEgg100m=" + foundEgg);
            Caravan.depart(sl, st);
        });

        // =========================================================================
        // SCENARIO 2: Traveling Master in the Tavern (Entry -> Sit -> Dialog Stages -> +1★ Training -> Graceful Exit!)
        // =========================================================================
        final BlockPos[] tavBaseRef = new BlockPos[1];
        final BlockPos[] tavKegRef = new BlockPos[1];
        final BlockPos[] vanillaGateRef = new BlockPos[1];
        final TavernMasterEntity[] masterRef = new TavernMasterEntity[1];
        final SettlerEntity[] traineeRef = new SettlerEntity[1];
        final int[] strBefore = {0}, endBefore = {0}, aptBefore = {0};

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();

            // Stamp a real Tavern blueprint cleanly inside the settlement
            BlockPos base = O.offset(-20, 0, 14);
            tavBaseRef[0] = base;
            for (int dx = -8; dx <= 24; dx++) {
                for (int dz = -14; dz <= 18; dz++) {
                    sl.setBlock(base.offset(dx, -2, dz), Blocks.DIRT.defaultBlockState(), 2);
                    sl.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 14; dy++) {
                        sl.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
            Blueprint tavBp = BlueprintLibrary.get(Hearthholm.id("tavern"));
            check(tavBp != null, "tavern blueprint must exist");
            for (Blueprint.BuildOp op : tavBp.ops(base, Direction.SOUTH)) {
                if (op.clear()) continue;
                sl.setBlock(op.pos(), op.state(), 2);
                if (op.state().getBlock() instanceof io.github.operagtx.hearthholm.block.WorkshopBlock) {
                    if (!st.workshops.contains(op.pos())) st.workshops.add(op.pos().immutable());
                }
                if (op.companionPos() != null && op.companionState() != null) {
                    sl.setBlock(op.companionPos(), op.companionState(), 2);
                }
            }
            // Place a closed vanilla fence gate nearby to verify master NEVER opens vanilla fence gates
            BlockPos vGate = base.offset(-3, 0, 2);
            sl.setBlock(vGate, Blocks.OAK_FENCE_GATE.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, Direction.EAST)
                    .setValue(FenceGateBlock.OPEN, false), 2);
            vanillaGateRef[0] = vGate;

            st.rescan(sl);
            BlockPos keg = Tavern.keg(st);
            check(keg != null, "Tavern must be detected as a valid tavern with a keg!");
            tavKegRef[0] = keg;

            // Create a resident Warrior with known mid stats (STR=5, END=5 -> aptitude 5 -> 3 stars) so +2 => 7 => 4 stars!
            SettlerProfile prof = new SettlerProfile(3, false, Appearance.PRESETS.get(10).pack(),
                    List.of(5, 5, 5, 5, 5), List.of(), false, -1);
            SettlerEntity warrior = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            warrior.setup(prof, st.id);
            warrior.markArrived();
            warrior.setProfession(Professions.WARRIOR);
            warrior.setFood(SettlerEntity.MAX_FOOD);
            warrior.setPos(keg.getX() + 0.5, keg.getY(), keg.getZ() + 2.5);
            sl.addFreshEntity(warrior);
            ResidentRecord wRec = new ResidentRecord(warrior.getUUID(), prof);
            wRec.profession = Professions.WARRIOR.id();
            st.residents.add(wRec);
            warrior.syncRecord();
            traineeRef[0] = warrior;
            strBefore[0] = warrior.profile().stat(Stat.STRENGTH);
            endBefore[0] = warrior.profile().stat(Stat.ENDURANCE);
            aptBefore[0] = Professions.WARRIOR.aptitude(warrior.profile());

            // Spawn Traveling Master (Weaponsmith — Мастер Альдрик) at village edge!
            TavernMasterEntity master = TavernMasters.arrive(sl, st, "weaponsmith");
            check(master != null, "Traveling Master must spawn at village edge");
            masterRef[0] = master;
            log("WAVE5 S2 setup: keg=" + keg.toShortString() + " masterSpawn=" + master.blockPosition().toShortString()
                    + " traineeAptBefore=" + aptBefore[0] + " (STR=" + strBefore[0] + ", END=" + endBefore[0] + ")");
        });

        sp.getConnection().waitForChunksRender();

        // Wait for master to walk from village edge INTO the tavern and sit down!
        final boolean[] arrivedInTavern = {false};
        final boolean[] satDown = {false};
        for (int step = 0; step < 90; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                TavernMasterEntity m = masterRef[0];
                if (m.phase() == TavernMasterEntity.PHASE_IN_TAVERN) arrivedInTavern[0] = true;
                if (m.getVehicle() instanceof SeatEntity) satDown[0] = true;
            });
            if (arrivedInTavern[0] && satDown[0]) break;
        }

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            TavernMasterEntity m = masterRef[0];
            boolean openedVanilla = sl.getBlockState(vanillaGateRef[0]).getValue(FenceGateBlock.OPEN);
            log("WAVE5 S2a arrival: arrivedInTavern=" + arrivedInTavern[0] + " satDown=" + satDown[0]
                    + " masterPos=" + m.blockPosition().toShortString() + " openedVanillaGate=" + openedVanilla);
            check(arrivedInTavern[0], "Traveling Master must walk from village edge into the tavern!");
            check(satDown[0], "Traveling Master must sit on an indoor tavern seat!");
            check(!openedVanilla, "Traveling Master must NEVER open vanilla FenceGateBlock!");

            // Camera inside tavern looking at seated Master Aldric from the front-side!
            ServerPlayer p = player(server);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            double cx = m.getX() + 1.9, cy = m.getY() + 0.1, cz = m.getZ() - 1.7;
            float yaw = (float) (Math.toDegrees(Math.atan2(m.getZ() - cz, m.getX() - cx)) - 90.0);
            p.teleportTo(sl, cx, cy, cz, Set.of(), yaw, 8f, false);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_w5_02_master_in_tavern");

        // Stage 0 -> Open dialog with Honey Pie in inventory & take screenshot
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            Settlement st = SettlementManager.get(server).all().iterator().next();
            TavernMasters.Archetype arch = TavernMasters.byId(st.masterVisit.archetypeId);
            TavernMasters.Errand err = TavernMasters.errandFor(arch, st.masterVisit.visitSeed);
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(ModItems.food("honey_pie"), 2));
            p.getInventory().add(new ItemStack(err.item(), err.count()));
            TavernMasters.interact(p, masterRef[0]);
        });
        ctx.waitForScreen(MasterDialogScreen.class);
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_w5_03_master_dialog_treat");

        // Perform Stage 0 (TREAT) -> Stage 1 (DELIVER) -> screenshot Stage 2 (REWARD CHOICE: Gift vs Train +1★)!
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            Settlement st = SettlementManager.get(server).all().iterator().next();
            int eid = masterRef[0].getId();
            TavernMasters.handleAction(p, new Payloads.MasterAction(eid, Payloads.MasterAction.TREAT, null));
            check(st.masterVisit.stage == MasterVisit.STAGE_ERRAND, "After treating fine meal, stage must be STAGE_ERRAND (1)");
            TavernMasters.handleAction(p, new Payloads.MasterAction(eid, Payloads.MasterAction.DELIVER, null));
            check(st.masterVisit.stage == MasterVisit.STAGE_REWARD, "After delivering errand items, stage must be STAGE_REWARD (2)");
        });
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_w5_04_master_dialog_reward");

        // Choose TRAIN_SETTLER on our Warrior -> verify +2 STR, +2 END, +1★ aptitude star, +50 XP, master_trained thought!
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            Settlement st = SettlementManager.get(server).all().iterator().next();
            SettlerEntity warrior = traineeRef[0];
            int eid = masterRef[0].getId();
            TavernMasters.handleAction(p, new Payloads.MasterAction(eid, Payloads.MasterAction.TRAIN_SETTLER, warrior.getUUID()));
            int strAfter = warrior.profile().stat(Stat.STRENGTH);
            int endAfter = warrior.profile().stat(Stat.ENDURANCE);
            int aptAfter = Professions.WARRIOR.aptitude(warrior.profile());
            int starsBefore = Math.max(1, Math.min(5, (aptBefore[0] + 1) / 2));
            int starsAfter = Math.max(1, Math.min(5, (aptAfter + 1) / 2));
            log("WAVE5 S2b training: STR " + strBefore[0] + "->" + strAfter + " END " + endBefore[0] + "->" + endAfter
                    + " stars " + starsBefore + "->" + starsAfter + " xp=" + warrior.xp(Professions.WARRIOR.id())
                    + " thought=" + warrior.hasThought("master_trained"));
            check(strAfter == strBefore[0] + 2 && endAfter == endBefore[0] + 2, "Training must boost STR & END by +2");
            check(starsAfter == starsBefore + 1, "Training must increase warrior aptitude by +1 full star (" + starsBefore + "->" + starsAfter + ")");
            check(warrior.xp(Professions.WARRIOR.id()) >= Balance.MASTER_TRAIN_XP, "Trained settler must receive bonus XP");
            check(warrior.hasThought("master_trained"), "Trained settler must receive happy master_trained thought");
            check(st.masterVisit.stage == MasterVisit.STAGE_FAREWELL, "Stage must advance to STAGE_FAREWELL");
        });
        ctx.waitTicks(8);
        ctx.setScreen(() -> null);
        ctx.waitTicks(4);

        // Phase 4: Wait for Master Aldric to stand up, begin walking out of town, photograph departure, and despawn cleanly!
        final boolean[] startedDeparting = {false};
        final boolean[] tookDepartPhoto = {false};
        final boolean[] finishedDeparture = {false};
        for (int step = 0; step < 120; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                TavernMasterEntity m = masterRef[0];
                Settlement st = SettlementManager.get(server).all().iterator().next();
                if (m.isAlive() && m.phase() == TavernMasterEntity.PHASE_DEPARTING && !m.isPassenger()) {
                    startedDeparting[0] = true;
                }
                if (m.isRemoved() && st.masterVisit.entityId == null) {
                    finishedDeparture[0] = true;
                }
            });
            if (startedDeparting[0] && !tookDepartPhoto[0]) {
                tookDepartPhoto[0] = true;
                ctx.waitTicks(55);
                ctx.setScreen(() -> null);
                sp.getServer().runOnServer(server -> {
                    TavernMasterEntity m = masterRef[0];
                    if (m.isAlive()) {
                        ServerPlayer p = player(server);
                        p.getAbilities().mayfly = true; p.getAbilities().flying = true;
                        p.onUpdateAbilities();
                        double cx = m.getX() + 3.2, cy = m.getY() + 2.2, cz = m.getZ() + 3.8;
                        float yaw = (float) (Math.toDegrees(Math.atan2(m.getZ() - cz, m.getX() - cx)) - 90.0);
                        p.teleportTo(server.overworld(), cx, cy, cz, Set.of(), yaw, 18f, false);
                    }
                });
                ctx.waitTicks(4);
                ctx.takeScreenshot("hh_w5_05_master_departing");
            }
            if (finishedDeparture[0]) break;
        }

        // Also quick-verify Gift Path with Alchemist archetype (grants Healing Salves + Mead + Enchanted Book!)
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            ServerPlayer p = player(server);
            log("WAVE5 S2c departure: startedDeparting=" + startedDeparting[0] + " finishedDeparture=" + finishedDeparture[0]);
            check(startedDeparting[0], "Master must stand up and enter PHASE_DEPARTING after farewell");
            check(finishedDeparture[0], "Master must walk out of the village and clear active visit cleanly!");

            TavernMasterEntity alch = TavernMasters.arrive(sl, st, "alchemist");
            check(alch != null, "Alchemist master must spawn");
            st.masterVisit.stage = MasterVisit.STAGE_REWARD;
            p.getInventory().clearContent();
            p.teleportTo(sl, alch.getX(), alch.getY(), alch.getZ() + 2.0, Set.of(), 180f, 0f, false);
            TavernMasters.handleAction(p, new Payloads.MasterAction(alch.getId(), Payloads.MasterAction.CLAIM_GIFT, null));
            boolean gotSalve = false, gotBook = false;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack it = p.getInventory().getItem(i);
                if (it.is(ModItems.HEALING_SALVE)) gotSalve = true;
                if (it.is(Items.ENCHANTED_BOOK) && it.get(DataComponents.STORED_ENCHANTMENTS) != null
                        && !it.get(DataComponents.STORED_ENCHANTMENTS).isEmpty()) gotBook = true;
            }
            check(gotSalve && gotBook, "Alchemist gift must award Healing Salves + Enchanted Book (salve=" + gotSalve + ", book=" + gotBook + ")");
            TavernMasters.finishDeparture(sl, alch);
            if (traineeRef[0] != null) traineeRef[0].discard();
        });

        log("WAVE5 VERIFY RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("Wave5MasterAndTraderTest failed: " + FAILS);
        }
    }
}
