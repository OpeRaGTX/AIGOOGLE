package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.Districts;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave S1 (Town Council), fast branch {@code HH_FAST_S1}:
 * <ol>
 *   <li>Settlement.CODEC persistence of {@code councilOff} &amp; {@code decrees} (cap 24) + old-save compatibility;</li>
 *   <li>SUPPLY: spare worker tools, 16 torches, cook meal target, real Smith crafting, player override, off toggle;</li>
 *   <li>WORK: idle adults fill free non-combat/non-bard sites with food priority when hungry (FARMER before LUMBERJACK) &amp; max aptitude, off toggle;</li>
 *   <li>HIRE: max 1/day, legendary first, bed + popCap + food reserve guard, warehouse-only payment + screenshot;</li>
 *   <li>GROWTH: auto-found next district when ready (null player), off toggle;</li>
 *   <li>Alarm suppresses council session;</li>
 *   <li>10-tab Town Hall strip fits cleanly in EN and RU ({@code panelW=420});</li>
 *   <li>Council tab UI + C2S {@code COUNCIL_TOGGLE} switch + RU screenshots ({@code hh_s1_council}, {@code hh_s1_council_off}).</li>
 * </ol>
 */
final class WaveS1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveS1Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("S1 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static void placeBed(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static void clearFoodFromWarehouse(ServerLevel l, Settlement st) {
        for (Container c : Storage.resolve(l, st.storagePositions())) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (!s.isEmpty() && Storage.isFood(s)) c.setItem(i, ItemStack.EMPTY);
            }
            c.setChanged();
        }
    }

    private static void removeItemFromWarehouse(ServerLevel l, Settlement st, Item item) {
        for (Container c : Storage.resolve(l, st.storagePositions())) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                if (c.getItem(i).is(item)) c.setItem(i, ItemStack.EMPTY);
            }
            c.setChanged();
        }
    }

    private static SettlerEntity spawnAdult(ServerLevel l, Settlement st, BlockPos pos, Profession prof,
                                            int str, int end, int wits, int dex, boolean legendary) {
        SettlerProfile profile = new SettlerProfile(
                Math.abs(str * 7 + wits * 3) % 10, false,
                Appearance.PRESETS.get((str + wits) % Appearance.PRESETS.size()).pack(),
                List.of(str, end, wits, dex, 6),
                List.of(Hearthholm.id("hardworking")),
                legendary, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        if (e == null) throw new AssertionError("Failed to spawn SettlerEntity");
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void snapClean(ClientGameTestContext ctx, TestSingleplayerContext sp, String shotName) {
        ctx.waitTicks(5);
        ctx.setScreen(() -> null);
        sp.getServer().runCommand("title @a clear");
        sp.getServer().runOnServer(s -> player(s).getInventory().clearContent());
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(110);   // let any vanilla recipe/advancement toast fade before screenshot
        ctx.setScreen(() -> null);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(10);
        ctx.takeScreenshot(shotName);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        for (int t = 0; t < maxTicks; t += 10) {
            final boolean[] ok = {false};
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(10);
        }
        return -1;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE S1 TEST START");
        TestKit.setWindow(ctx, 1280, 720);
        TestKit.setLang(ctx, "en_us");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1500");

        final BlockPos[] anvilPos = {null};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
            BlockState spruce = Blocks.SPRUCE_PLANKS.defaultBlockState();
            // Smithy east of kitchen (close to warehouse)
            box(l, 16, 0, -11, 22, 3, -6, planks, spruce);
            door(l, O.offset(19, 0, -6));
            anvilPos[0] = O.offset(17, 0, -10);
            l.setBlock(anvilPos[0], ModBlocks.SMITH_ANVIL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            l.setBlock(O.offset(21, 0, -10), Blocks.BLAST_FURNACE.defaultBlockState(), 3);
            l.setBlock(O.offset(19, 2, -10), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            placeBed(l, O.offset(19, 0, -10));
            placeBed(l, O.offset(21, 0, -8));
            SettlementService.onWorkshopPlaced(l, anvilPos[0], p);

            // Patrol post (GUARD - combat role, council must NEVER assign)
            BlockPos patrol = O.offset(-5, 0, 2);
            l.setBlock(patrol, ModBlocks.PATROL_POST.defaultBlockState().setValue(WorkSiteBlock.FACING, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(l, patrol, p);

            // Keep construction stake paused during S1 council tests so builder slot stays deterministic
            if (l.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) w.setOption("build", 0);

            st.rescan(l);
            st.councilOff = 0;
            st.decrees.clear();
            st.councilStock.clear();
            st.orders.clear();
        });

        // ---- 1. Codec & old-save compatibility ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.councilOff = Council.Area.SUPPLY.bit | Council.Area.GROWTH.bit;
            for (int i = 0; i < 28; i++) {
                Council.decree(l, st, Council.Area.WORK, Component.literal("decree-" + i), false);
            }
            check(st.decrees.size() == Council.MAX_DECREES, "decrees capped at " + Council.MAX_DECREES + ", got " + st.decrees.size());
            CompoundTag tag = (CompoundTag) Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).getOrThrow();
            Settlement decoded = Settlement.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
            check(decoded.councilOff == st.councilOff, "codec councilOff roundtrip mismatch: " + decoded.councilOff);
            check(decoded.decrees.size() == Council.MAX_DECREES, "codec decrees roundtrip size mismatch: " + decoded.decrees.size());
            check(decoded.decrees.getFirst().text().getString().equals("decree-27"), "codec newest decree order mismatch");

            CompoundTag oldTag = tag.copy();
            oldTag.remove("council_off");
            oldTag.remove("decrees");
            Settlement oldDecoded = Settlement.CODEC.parse(NbtOps.INSTANCE, oldTag).getOrThrow();
            check(oldDecoded.councilOff == 0 && oldDecoded.decrees.isEmpty(), "old save without S1 fields must decode cleanly");

            st.councilOff = 0;
            st.decrees.clear();
            st.councilStock.clear();
            log("S1 (1) codec & old-save ok");
        });

        // ---- 2. SUPPLY: spare tools, torches, mealTarget, real Smith crafting, override, off toggle ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.rescan(l);
            removeItemFromWarehouse(l, st, Items.IRON_HOE);
            removeItemFromWarehouse(l, st, Items.IRON_PICKAXE);
            removeItemFromWarehouse(l, st, Items.IRON_AXE);
            removeItemFromWarehouse(l, st, Items.TORCH);
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.IRON_INGOT, 64));
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.STICK, 64));
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.OAK_PLANKS, 64));
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.COAL, 32));

            spawnAdult(l, st, anvilPos[0].south(), Professions.SMITH, 8, 8, 8, 8, false);
            spawnAdult(l, st, BENCH.south(), Professions.CARPENTER, 8, 8, 8, 8, false);
            spawnAdult(l, st, STOVE.south(), Professions.COOK, 7, 7, 8, 7, false);
            spawnAdult(l, st, FARM.north(), Professions.FARMER, 6, 7, 6, 6, false);
            spawnAdult(l, st, MINE.north(), Professions.MINER, 8, 7, 5, 5, false);
            spawnAdult(l, st, FOREST.south(), Professions.LUMBERJACK, 8, 7, 5, 5, false);

            var smithyRec = CraftPlanner.workshop(st, Workshop.SMITHY);
            check(smithyRec != null, "smithy must be valid for SUPPLY test");
            Council.run(l, st);
            check(st.councilStock.getOrDefault(Items.IRON_HOE, 0) == 1, "expected 1 spare iron hoe, got " + st.councilStock.get(Items.IRON_HOE));
            check(st.councilStock.getOrDefault(Items.IRON_PICKAXE, 0) == 1, "expected 1 spare iron pickaxe");
            check(st.councilStock.getOrDefault(Items.IRON_AXE, 0) == 1, "expected 1 spare iron axe");
            check(st.councilStock.getOrDefault(Items.TORCH, 0) == Balance.COUNCIL_TORCHES, "expected " + Balance.COUNCIL_TORCHES + " torches");

            var smithOrders = CraftPlanner.ordersFor(st, Workshop.SMITHY);
            check(smithOrders.stream().anyMatch(o -> o.item() == Items.IRON_HOE && o.amount() == 1), "CraftPlanner.ordersFor must include council IRON_HOE");
            check(CraftPlanner.choose(l, st, Workshop.SMITHY, smithyRec) != null, "CraftPlanner.choose must pick a council tool when stock is 0");

            // Player order wins over council target for the same item
            SettlementService.setOrder(st, Items.IRON_HOE, 5);
            var overrideOrders = CraftPlanner.ordersFor(st, Workshop.SMITHY);
            long hoeOrders = overrideOrders.stream().filter(o -> o.item() == Items.IRON_HOE).count();
            int hoeTarget = overrideOrders.stream().filter(o -> o.item() == Items.IRON_HOE).mapToInt(Settlement.Order::amount).findFirst().orElse(-1);
            check(hoeOrders == 1 && hoeTarget == 5, "player order (5) must override council stock without duplicate");
            SettlementService.setOrder(st, Items.IRON_HOE, 0);

            // Increasing miners to 3 raises pickaxe target from 1 to 2 and logs stock_changed
            spawnAdult(l, st, MINE.north(), Professions.MINER, 7, 7, 5, 5, false);
            spawnAdult(l, st, MINE.north(), Professions.MINER, 7, 7, 5, 5, false);
            Council.run(l, st);
            check(st.councilStock.getOrDefault(Items.IRON_PICKAXE, 0) == 2, "3 miners -> ceil(3/2)=2 spare pickaxes, got " + st.councilStock.get(Items.IRON_PICKAXE));

            int expectMeals = Math.max(Workshop.DEFAULT_MEALS, st.residents.size() * Balance.COUNCIL_MEALS_PER_RESIDENT);
            check(Council.mealTarget(st) == expectMeals, "mealTarget mismatch: " + Council.mealTarget(st) + " vs " + expectMeals);

            Council.toggle(l, st, Council.Area.SUPPLY.bit);
            check(!Council.on(st, Council.Area.SUPPLY) && st.councilStock.isEmpty(), "SUPPLY off must clear councilStock");
            check(Council.mealTarget(st) == Workshop.DEFAULT_MEALS, "SUPPLY off must restore DEFAULT_MEALS");
            Council.toggle(l, st, Council.Area.SUPPLY.bit);
            Council.run(l, st);
        });

        int smithCraftWait = waitFor(ctx, sp, 600, s ->
                stock(s, Items.IRON_HOE) >= 1 || stock(s, Items.IRON_PICKAXE) >= 1 || stock(s, Items.IRON_AXE) >= 1);
        check(smithCraftWait >= 0, "real Smith must craft at least one council spare tool into warehouse");
        log("S1 (2) SUPPLY + real Smith craft wait=" + smithCraftWait + " ticks");

        // ---- 3. WORK: food priority (FARMER before LUMBERJACK) when hungry, best aptitude, never guard/bard, off toggle ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (SettlerEntity e : settlers(s)) {
                if (e.profession() == Professions.FARMER || e.profession() == Professions.LUMBERJACK) {
                    e.discard();
                    st.residents.removeIf(r -> r.uuid.equals(e.getUUID()));
                }
            }
            clearFoodFromWarehouse(l, st);
            st.councilOff = Council.Area.HIRE.bit | Council.Area.GROWTH.bit
                    | Council.Area.BUILD.bit | Council.Area.PEOPLE.bit
                    | Council.Area.DEFENSE.bit | Council.Area.TRADE.bit | Council.Area.EVENTS.bit;
            var opens = Council.openings(l, st);
            check(!opens.containsKey(Professions.GUARD.id()) && !opens.containsKey(Professions.WARRIOR.id())
                    && !opens.containsKey(Professions.ARCHER.id()) && !opens.containsKey(Professions.BARD.id()),
                    "council openings must exclude combat & bard: " + opens.keySet());
            check(opens.containsKey(Professions.FARMER.id()) && opens.containsKey(Professions.LUMBERJACK.id()),
                    "expected FARMER & LUMBERJACK openings, got " + opens);

            SettlerEntity idle1 = spawnAdult(l, st, DESK.north(), Professions.UNEMPLOYED, 8, 8, 8, 8, false);
            Council.run(l, st);
            check(idle1.profession() == Professions.FARMER, "when food is short, council must pick food job FARMER before LUMBERJACK, got " + idle1.professionId());

            // Restore food, verify only LUMBERJACK is open, then spawn low & high aptitude unemployed
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.BREAD, 64));
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.BREAD, 64));
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.BREAD, 64));
            var openNow = Council.openings(l, st);
            check(openNow.size() == 1 && openNow.getOrDefault(Professions.LUMBERJACK.id(), 0) == 1,
                    "expected only 1 LUMBERJACK opening for aptitude test, got " + openNow);

            SettlerEntity lowApt = spawnAdult(l, st, DESK.north(), Professions.UNEMPLOYED, 2, 2, 2, 2, false);
            SettlerEntity highApt = spawnAdult(l, st, DESK.north(), Professions.UNEMPLOYED, 10, 10, 8, 8, false);
            Council.run(l, st);
            check(highApt.profession() == Professions.LUMBERJACK && lowApt.profession() == Professions.UNEMPLOYED,
                    "council must assign highest aptitude settler to single free FOREST: high=" + highApt.professionId() + " low=" + lowApt.professionId());

            // Open a MINER slot again -> toggle WORK off -> lowApt must stay unemployed
            for (SettlerEntity e : settlers(s)) {
                if (e.profession() == Professions.MINER) {
                    e.discard();
                    st.residents.removeIf(r -> r.uuid.equals(e.getUUID()));
                    break;
                }
            }
            Council.toggle(l, st, Council.Area.WORK.bit);
            Council.run(l, st);
            check(lowApt.profession() == Professions.UNEMPLOYED, "with WORK off, unemployed settler must remain unemployed");
            Council.toggle(l, st, Council.Area.WORK.bit);
            lowApt.discard();
            st.residents.removeIf(r -> r.uuid.equals(lowApt.getUUID()));
            log("S1 (3) WORK ok");
        });

        // ---- 4. HIRE: bed check, food reserve + warehouse-only payment, 1/day limit, legendary first, screenshot ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            st.addRenown(6000);
            st.rescan(l);
            st.councilOff = Council.Area.GROWTH.bit
                    | Council.Area.BUILD.bit | Council.Area.PEOPLE.bit
                    | Council.Area.DEFENSE.bit | Council.Area.TRADE.bit | Council.Area.EVENTS.bit;
            st.stats.remove("council_hire_day");
            if (st.candidates.size() < 2) {
                st.candidates.add(new SettlerProfile(1, false, Appearance.PRESETS.get(0).pack(), List.of(5, 5, 5, 5, 5), List.of(), false, -1));
                st.candidates.add(new SettlerProfile(2, true, Appearance.PRESETS.get(1).pack(), List.of(6, 6, 6, 6, 6), List.of(), false, -1));
            }

            // Case A: 0 free beds -> must not hire
            List<SettlerEntity> tempFill = new ArrayList<>();
            while (st.freeBeds() > 0 && st.residents.size() < st.popCap()) {
                tempFill.add(spawnAdult(l, st, DESK.north(), Professions.FARMER, 5, 5, 5, 5, false));
                st.assignBeds();
            }
            int countNoBed = st.residents.size();
            Council.run(l, st);
            check(st.residents.size() == countNoBed, "HIRE must skip when freeBeds == 0");
            for (SettlerEntity e : tempFill) {
                e.discard();
                st.residents.removeIf(r -> r.uuid.equals(e.getUUID()));
            }
            st.assignBeds();
            check(st.freeBeds() > 0, "expected >= 1 free bed after releasing temp settlers");

            // Case B: warehouse low food EVEN when player holds 3 stacks of bread -> must not hire
            clearFoodFromWarehouse(l, st);
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.BREAD, 64));
            p.getInventory().add(new ItemStack(Items.BREAD, 64));
            p.getInventory().add(new ItemStack(Items.BREAD, 64));
            int beforeLowFood = st.residents.size();
            Council.run(l, st);
            check(st.residents.size() == beforeLowFood, "HIRE must check warehouse reserve only and skip");

            // Case C: warehouse funded + legendary candidate 2nd -> hires legendary, spends warehouse only
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.BREAD, 64));
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.BREAD, 64));
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.BREAD, 64));
            SettlerProfile normalProf = new SettlerProfile(1, false, Appearance.PRESETS.get(0).pack(), List.of(5, 5, 5, 5, 5), List.of(), false, -1);
            SettlerProfile legendProf = new SettlerProfile(2, true, Appearance.PRESETS.get(1).pack(), List.of(9, 9, 9, 9, 9), List.of(Hearthholm.id("brave")), true, -1);
            st.candidates.clear();
            st.candidates.add(normalProf);
            st.candidates.add(legendProf);

            int foodBefore = Storage.totalNutrition(Storage.resolve(l, st.storagePositions()));
            int cost = st.hireCost();
            int resBefore = st.residents.size();
            int playerBreadBefore = p.getInventory().countItem(Items.BREAD);
            Council.run(l, st);
            int foodAfter = Storage.totalNutrition(Storage.resolve(l, st.storagePositions()));
            check(st.residents.size() == resBefore + 1, "HIRE must add 1 resident, before=" + resBefore + " after=" + st.residents.size());
            check(st.candidates.size() == 1 && !st.candidates.getFirst().legendary(), "HIRE must prefer legendary candidate");
            check(p.getInventory().countItem(Items.BREAD) == playerBreadBefore, "HIRE must never spend player inventory bread");
            check(foodBefore - foodAfter >= cost, "HIRE must consume warehouse food >= cost (" + cost + "), spent=" + (foodBefore - foodAfter));

            // Case D: 1/day cap
            Council.run(l, st);
            check(st.residents.size() == resBefore + 1, "HIRE max 1 newcomer per day");

            // Case E (review): no extra mouths - unemployed already outnumber the free workplaces -> nobody new
            int offBefore = st.councilOff;
            st.councilOff |= Council.Area.WORK.bit;   // keep the idle ones idle for this check
            int free = 0;
            for (int v : Council.openings(l, st).values()) free += v;
            List<SettlerEntity> idlers = new ArrayList<>();
            for (int i = 0; i <= free; i++) idlers.add(spawnAdult(l, st, DESK.north(), Professions.UNEMPLOYED, 5, 5, 5, 5, false));
            st.assignBeds();
            st.stats.remove("council_hire_day");
            Storage.insert(Storage.resolve(l, st.storagePositions()), new ItemStack(Items.BREAD, 64));
            int resIdle = st.residents.size();
            boolean bedLeft = st.freeBeds() > 0 && st.residents.size() < st.popCap();
            Council.run(l, st);
            check(!bedLeft || st.residents.size() == resIdle, "HIRE skips while the unemployed (" + idlers.size() + ") outnumber free workplaces (" + free + ")");
            for (SettlerEntity e : idlers) {
                e.discard();
                st.residents.removeIf(r -> r.uuid.equals(e.getUUID()));
            }
            st.assignBeds();
            st.councilOff = offBefore;
            st.stats.put("council_hire_day", (int) SettlementService.day(l));

            ResidentRecord hiredRec = st.residents.getLast();
            if (l.getEntity(hiredRec.uuid) instanceof SettlerEntity he) {
                he.getNavigation().stop();
                he.snapTo(O.getX() + 4.5, O.getY(), O.getZ() - 2.0, 180f, 0f);
                he.setYHeadRot(180f);
            }
            p.teleportTo(l, O.getX() + 6.2, O.getY() + 0.4, O.getZ() - 4.8, Set.of(), 27f, 5f, false);
        });
        ctx.waitTicks(100);
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            ResidentRecord hiredRec = st.residents.getLast();
            if (s.overworld().getEntity(hiredRec.uuid) instanceof SettlerEntity he) {
                he.getNavigation().stop();
                he.snapTo(O.getX() + 4.5, O.getY(), O.getZ() - 1.5, 207f, 0f);
                he.setYHeadRot(207f);
            }
        });
        snapClean(ctx, sp, "hh_s1_newcomer");

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            int beforeDay2 = st.residents.size();
            Council.toggle(l, st, Council.Area.HIRE.bit);
            st.stats.remove("council_hire_day");
            Council.run(l, st);
            check(st.residents.size() == beforeDay2, "HIRE off toggle must suppress hiring on next day");
            Council.toggle(l, st, Council.Area.HIRE.bit);
            log("S1 (4) HIRE ok");
        });

        // ---- 5. GROWTH: auto-found district when ready, off toggle ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
            BlockState spruce = Blocks.SPRUCE_PLANKS.defaultBlockState();
            // Three enclosed dorms each <= 13 blocks wide (< RoomScanner.MAX_SPAN=20): 12 + 12 + 10 + 9 existing = 43 beds (>= 36)
            box(l, -15, 0, -11, -2, 3, -3, planks, spruce);
            door(l, O.offset(-8, 0, -3));
            for (int bx = -14; bx <= -4; bx += 2) {
                placeBed(l, O.offset(bx, 0, -10));
                placeBed(l, O.offset(bx, 0, -6));
            }
            box(l, -16, 0, 18, -4, 3, 24, planks, spruce);
            door(l, O.offset(-10, 0, 18));
            for (int bx = -15; bx <= -5; bx += 2) {
                placeBed(l, O.offset(bx, 0, 19));
                placeBed(l, O.offset(bx, 0, 22));
            }
            box(l, -3, 0, 18, 8, 3, 24, planks, spruce);
            door(l, O.offset(2, 0, 18));
            for (int bx = -2; bx <= 7; bx++) {
                if (bx == 2) continue;   // keep lower door half reachable by RoomScanner
                placeBed(l, O.offset(bx, 0, 19));
                placeBed(l, O.offset(bx, 0, 22));
            }

            st.addRenown(30000);
            st.rescan(l);
            int cap = st.popCap();
            SettlerProfile filler = new SettlerProfile(0, false, Appearance.PRESETS.get(0).pack(), List.of(5, 5, 5, 5, 5), List.of(), false, -1);
            while (st.residents.size() < cap) {
                st.residents.add(new ResidentRecord(UUID.randomUUID(), filler));
            }
            st.assignBeds();
            log("S1 (5) district readiness: districts=" + st.districts + " tier=" + st.tier().key()
                    + " cap=" + cap + " res=" + st.residents.size() + " beds=" + st.housingBeds().size() + " ready=" + Districts.ready(st));
            check(Districts.ready(st), "setup must satisfy Districts.ready(st)");

            st.councilOff = 0;
            int beforeDistricts = st.districts;
            Council.run(l, st);
            check(st.districts == beforeDistricts + 1, "GROWTH must auto-found next district when ready");
            check(!st.decrees.isEmpty() && st.decrees.getFirst().area().equals("growth"), "GROWTH must log growth decree");

            int cap2 = st.popCap();
            while (st.residents.size() < cap2) {
                st.residents.add(new ResidentRecord(UUID.randomUUID(), filler));
            }
            st.assignBeds();
            check(Districts.ready(st), "district 2 setup must also satisfy Districts.ready");
            Council.toggle(l, st, Council.Area.GROWTH.bit);
            Council.run(l, st);
            check(st.districts == beforeDistricts + 1, "with GROWTH off, council must NOT found district");
            Council.toggle(l, st, Council.Area.GROWTH.bit);
            log("S1 (5) GROWTH ok");
        });

        // ---- 6. Alarm skips council run ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.alarm = true;
            int decreesBefore = st.decrees.size();
            int districtsBefore = st.districts;
            Council.run(l, st);
            check(st.decrees.size() == decreesBefore && st.districts == districtsBefore, "alarm must suppress Council.run completely");
            st.alarm = false;
            log("S1 (6) alarm ok");
        });

        // ---- 7 & 8. 10-tab fit (EN + RU), Council UI, C2S COUNCIL_TOGGLE, screenshots ----
        tabStrip(ctx, sp, "en_us");
        TestKit.setLang(ctx, "ru_ru");
        tabStrip(ctx, sp, "ru_ru");

        // Keep top decrees focused on genuine council actions before shooting hh_s1_council.png
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.councilOff = 0;
            st.decrees.removeIf(d -> !d.area().equals("growth") && !d.area().equals("hire")
                    && !d.area().equals("work") && !d.area().equals("supply"));
            // Keep only the non-toggle action decrees at the top for crisp visual inspection
            while (st.decrees.size() > 6 && st.decrees.getFirst().text().getString().contains("теперь")) {
                st.decrees.removeFirst();
            }
            st.decrees.removeIf(d -> {
                String k = d.text().getContents() instanceof TranslatableContents tc ? tc.getKey() : "";
                return k.equals("council.hearthholm.area_on") || k.equals("council.hearthholm.area_off");
            });
            ServerPlayer p = player(s);
            p.getInventory().clearContent();
            p.teleportTo(l, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 180f, 12f, false);
            SettlementService.openTownHall(p, DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.council");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(110);
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof TownHallScreen th)) { fail("TownHallScreen missing on Council tab"); return; }
            check(th.truncatedLabels().isEmpty(), "Council tab RU truncated labels: " + th.truncatedLabels());
        });
        ctx.takeScreenshot("hh_s1_council");

        // Toggle first area (SUPPLY) OFF via real C2S button click
        TestKit.clickButtonKey(ctx, "council.hearthholm.grid_on");
        int toggleWait = waitFor(ctx, sp, 100, s -> (town(s).councilOff & Council.Area.SUPPLY.bit) != 0);
        check(toggleWait >= 0, "clicking grid_on must toggle SUPPLY off on server via C2S");
        ctx.waitTicks(15);
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof TownHallScreen th)) { fail("TownHallScreen missing after COUNCIL_TOGGLE"); return; }
            check(th.truncatedLabels().isEmpty(), "Council tab RU off state truncated labels: " + th.truncatedLabels());
            boolean hasOffBtn = th.children().stream().anyMatch(c -> c instanceof AbstractWidget w
                    && w.getMessage().getContents() instanceof TranslatableContents tc
                    && tc.getKey().equals("council.hearthholm.grid_off"));
            check(hasOffBtn, "after C2S toggle, UI must show grid_off button");
        });
        ctx.takeScreenshot("hh_s1_council_off");

        ctx.setScreen(() -> null);
        TestKit.setLang(ctx, "en_us");
        log("S1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveS1Test failed: " + FAILS);
    }

    private static void tabStrip(ClientGameTestContext ctx, TestSingleplayerContext sp, String lang) {
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 180f, 12f, false);
            SettlementService.openTownHall(p, DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof TownHallScreen th)) { fail(lang + ": no town hall screen"); return; }
            int panelRight = (th.width + 420) / 2, panelLeft = (th.width - 420) / 2;
            int tabs = 0;
            for (var c : th.children()) {
                if (!(c instanceof AbstractWidget w) || w.getHeight() != 16 || w.getWidth() > 95) continue;
                if (w.getY() != (th.height - 232) / 2 + 30) continue;
                tabs++;
                check(w.getX() >= panelLeft && w.getX() + w.getWidth() <= panelRight,
                        lang + ": tab '" + w.getMessage().getString() + "' leaves panel [" + panelLeft + "," + panelRight + "]");
                String label = w.getMessage().getString();
                check(!label.endsWith("…"), lang + ": tab label cut: " + label);
                check(mc.font.width(label) <= w.getWidth() - 2, lang + ": tab '" + label + "' wider than its button");
            }
            check(tabs == 10, lang + ": expected 10 tabs in the strip, found " + tabs);
        });
        ctx.setScreen(() -> null);
    }
}
