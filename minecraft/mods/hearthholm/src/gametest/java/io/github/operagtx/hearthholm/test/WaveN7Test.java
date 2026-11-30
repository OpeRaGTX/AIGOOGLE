package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.client.ClientSeason;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Heating;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.world.Seasons;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave N7 (Seasons &amp; Winter):
 * <ol>
 *   <li>(a) Calendar math for days 0, 6, 7, 20, 27, 28 and {@code SEASONS_ENABLED=0};</li>
 *   <li>(b) Crop randomTick scaling: Winter outdoor 0%, Winter glass greenhouse 50%, Spring 125% &gt; Summer 100%,
 *       plus seasonal caravan modifiers &amp; {@code hh_n7_03_greenhouse};</li>
 *   <li>(c) Daily winter heating with 2 houses &amp; 2 coal (both heated, fuel consumed) vs empty warehouse (cold mood &amp; notice);</li>
 *   <li>(d) Town Hall Goals "Winter Readiness" counts matching formula &amp; {@code hh_n7_02_winter_readiness};</li>
 *   <li>(e) {@code SeasonSync} packet + winter view &amp; {@code hh_n7_01_winter_hud} (the HUD widget itself was removed in N7.5, the file name stays).</li>
 * </ol>
 */
final class WaveN7Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN7Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N7 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static List<BlockPos> buildWheatPlot(ServerLevel sl, BlockPos center, boolean glassRoof) {
        List<BlockPos> crops = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos ground = center.offset(dx, -1, dz);
                if (dx == 0 && dz == 0) {
                    sl.setBlock(ground, Blocks.WATER.defaultBlockState(), 3);
                    sl.setBlock(center, Blocks.AIR.defaultBlockState(), 3);
                    continue;
                }
                boolean wall = glassRoof && (Math.abs(dx) == 2 || Math.abs(dz) == 2);
                if (wall) {
                    sl.setBlock(ground, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                    boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                    for (int dy = 0; dy <= 2; dy++) {
                        sl.setBlock(center.offset(dx, dy, dz),
                                (corner ? Blocks.OAK_LOG : (dy == 0 ? Blocks.OAK_PLANKS : Blocks.GLASS)).defaultBlockState(), 3);
                    }
                } else {
                    sl.setBlock(ground, Blocks.FARMLAND.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.FarmlandBlock.MOISTURE, 7), 3);
                    sl.setBlock(center.offset(dx, 0, dz), Blocks.WHEAT.defaultBlockState(), 3);
                    crops.add(center.offset(dx, 0, dz).immutable());
                }
            }
        }
        if (glassRoof) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    sl.setBlock(center.offset(dx, 3, dz), Blocks.GLASS.defaultBlockState(), 3);
                }
            }
        }
        return crops;
    }

    private static void resetWheat(ServerLevel sl, List<BlockPos> crops) {
        for (BlockPos p : crops) {
            sl.setBlock(p, Blocks.WHEAT.defaultBlockState(), 3);
        }
    }

    private static int sumWheatAge(ServerLevel sl, List<BlockPos> crops) {
        int sum = 0;
        for (BlockPos p : crops) {
            BlockState st = sl.getBlockState(p);
            if (st.getBlock() instanceof CropBlock cb) sum += cb.getAge(st);
        }
        return sum;
    }

    /**
     * Wave S1: a large non-saturating sample for the seasonal speed: {@code rounds} times (all crops back to age 0, {@code ticksPerCrop} random ticks each),
     * returns the summed ages. A single 24 x 10 sample was too noisy for a 125 % versus 100 % comparison (flaky).
     */
    private static int sampleGrowth(ServerLevel sl, List<BlockPos> crops, int rounds, int ticksPerCrop) {
        int total = 0;
        for (int r = 0; r < rounds; r++) {
            resetWheat(sl, crops);
            tickWheat(sl, crops, ticksPerCrop);
            total += sumWheatAge(sl, crops);
        }
        return total;
    }

    private static void tickWheat(ServerLevel sl, List<BlockPos> crops, int ticksPerCrop) {
        for (int k = 0; k < ticksPerCrop; k++) {
            for (BlockPos p : crops) {
                BlockState st = sl.getBlockState(p);
                st.randomTick(sl, p, sl.getRandom());
            }
        }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("N7 VERIFY TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");

        // ---- (a) Pure calendar math & SEASONS_ENABLED=0 ----
        sp.getServer().runOnServer(server -> {
            check(Seasons.seasonForDay(0) == Seasons.Season.SPRING && Seasons.dayOfSeasonForDay(0) == 1 && Seasons.yearForDay(0) == 1,
                    "Day 0 must be Spring 1 Year 1");
            check(Seasons.seasonForDay(6) == Seasons.Season.SPRING && Seasons.dayOfSeasonForDay(6) == 7 && Seasons.yearForDay(6) == 1,
                    "Day 6 must be Spring 7 Year 1");
            check(Seasons.seasonForDay(7) == Seasons.Season.SUMMER && Seasons.dayOfSeasonForDay(7) == 1 && Seasons.yearForDay(7) == 1,
                    "Day 7 must be Summer 1 Year 1");
            check(Seasons.seasonForDay(20) == Seasons.Season.AUTUMN && Seasons.dayOfSeasonForDay(20) == 7 && Seasons.yearForDay(20) == 1,
                    "Day 20 must be Autumn 7 Year 1");
            check(Seasons.seasonForDay(27) == Seasons.Season.WINTER && Seasons.dayOfSeasonForDay(27) == 7 && Seasons.yearForDay(27) == 1,
                    "Day 27 must be Winter 7 Year 1");
            check(Seasons.seasonForDay(28) == Seasons.Season.SPRING && Seasons.dayOfSeasonForDay(28) == 1 && Seasons.yearForDay(28) == 2,
                    "Day 28 must be Spring 1 Year 2");

            int savedEnabled = Balance.SEASONS_ENABLED;
            try {
                Balance.SEASONS_ENABLED = 0;
                for (long d : new long[]{0, 6, 7, 20, 27, 28}) {
                    check(Seasons.seasonForDay(d) == Seasons.Season.SUMMER, "SEASONS_ENABLED=0 must force SUMMER for day " + d);
                }
            } finally {
                Balance.SEASONS_ENABLED = savedEnabled;
            }

            check(CaravanCatalog.seasonPriceModifier(Items.WHEAT_SEEDS, Seasons.Season.SPRING) == 80, "Spring seeds must be 80%");
            check(CaravanCatalog.seasonPriceModifier(Items.BREAD, Seasons.Season.AUTUMN) == 120, "Autumn food sell must be 120%");
            check(CaravanCatalog.seasonPriceModifier(Items.COAL, Seasons.Season.WINTER) == 130, "Winter coal must be 130%");
            log("N7 (a) calendar & seasonal prices OK");
        });

        // ---- (b) Crop growth: Winter outdoor vs greenhouse; Spring vs Summer ----
        final BlockPos[] outdoorRef = new BlockPos[1];
        final BlockPos[] greenRef = new BlockPos[1];
        final List<BlockPos> outdoorCrops = new ArrayList<>();
        final List<BlockPos> greenCrops = new ArrayList<>();

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos outCenter = O.offset(-10, 0, -6);
            BlockPos ghCenter = O.offset(-10, 0, 0);
            outdoorRef[0] = outCenter;
            greenRef[0] = ghCenter;
            outdoorCrops.addAll(buildWheatPlot(sl, outCenter, false));
            greenCrops.addAll(buildWheatPlot(sl, ghCenter, true));
        });

        // Spring (day 1) vs Summer (day 8): 150 rounds x 24 crops x 3 random ticks each (10800 random ticks, wave S1: statistically robust)
        final int[] springAge = {0};
        final int[] summerAge = {0};
        sp.getServer().runCommand("time set 28000"); // Day 1 = Spring
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            check(Seasons.cropGrowthPercent(sl, outdoorCrops.get(0)) == Balance.SEASON_GROWTH_PERCENT[0],
                    "Spring crop growth percent inside the settlement must be the configured " + Balance.SEASON_GROWTH_PERCENT[0]);
            springAge[0] = sampleGrowth(sl, outdoorCrops, 150, 3);
        });
        sp.getServer().runCommand("time set 196000"); // Day 8 = Summer
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            check(Seasons.cropGrowthPercent(sl, outdoorCrops.get(0)) == Balance.SEASON_GROWTH_PERCENT[1],
                    "Summer crop growth percent inside the settlement must be the configured " + Balance.SEASON_GROWTH_PERCENT[1]);
            summerAge[0] = sampleGrowth(sl, outdoorCrops, 150, 3);
        });

        // Winter (day 22 = Winter day 2/7)
        sp.getServer().runCommand("time set 532000"); // 22 * 24000 + 4000
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            check(Seasons.season(sl) == Seasons.Season.WINTER && Seasons.dayOfSeason(sl) == 2,
                    "Day 22 must be Winter day 2, got " + Seasons.season(sl) + " " + Seasons.dayOfSeason(sl));
            resetWheat(sl, outdoorCrops);
            resetWheat(sl, greenCrops);
            tickWheat(sl, outdoorCrops, 20);
            tickWheat(sl, greenCrops, 40);
            int winOut = sumWheatAge(sl, outdoorCrops);
            int winGh = sumWheatAge(sl, greenCrops);
            log("N7 (b) wheat ages: spring=" + springAge[0] + " summer=" + summerAge[0] + " winterOutdoor=" + winOut + " winterGreenhouse=" + winGh);
            // expected ratio = SEASON_GROWTH_PERCENT[0] / [1] (1.25); with ~1400 growth steps per season the noise is ~3 %, so require at least half of the configured gain
            int wantRatioPct = 100 + (Balance.SEASON_GROWTH_PERCENT[0] - Balance.SEASON_GROWTH_PERCENT[1]) / 2;
            check(springAge[0] * 100L >= summerAge[0] * (long) wantRatioPct,
                    "Spring growth (" + springAge[0] + ") must outpace Summer (" + summerAge[0] + ") by at least " + wantRatioPct + "%");
            check(winOut == 0, "Winter outdoor wheat must not grow, total age=" + winOut);
            check(winGh > 0, "Winter greenhouse wheat must grow, total age=" + winGh);

            // Position player overlooking greenhouse + dormant winter plot
            ServerPlayer p = player(server);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(sl, outdoorRef[0].getX() - 4.5, outdoorRef[0].getY() + 3.2, outdoorRef[0].getZ() + 3.2,
                    Set.of(), -68f, 25f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(120);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(4);
        ctx.takeScreenshot("hh_n7_03_greenhouse");

        // ---- (c) Winter heating: 2 houses + 2 coal -> heated; empty warehouse -> cold mood & owner notice ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            topUp(server, 2);
            // Remove the single kitchen bed so settlement has exactly 2 valid HOUSING buildings (Town Hall + Carpentry)
            sl.setBlock(O.offset(13, 0, -10), Blocks.AIR.defaultBlockState(), 3);
            sl.setBlock(O.offset(13, 0, -9), Blocks.AIR.defaultBlockState(), 3);
            st.rescan(sl);
            List<BuildingRecord> houses = Heating.validHouses(st);
            check(houses.size() == 2, "Expected 2 valid HOUSING buildings for heating test, got " + houses.size());

            List<SettlerEntity> res = settlers(server);
            check(res.size() >= 2, "Need >=2 settlers for heating check");
            if (houses.size() >= 2) {
                ResidentRecord r0 = st.resident(res.get(0).getUUID());
                ResidentRecord r1 = st.resident(res.get(1).getUUID());
                if (r0 != null && !houses.get(0).beds().isEmpty()) {
                    r0.bed = houses.get(0).beds().getFirst();
                }
                if (r1 != null && !houses.get(1).beds().isEmpty()) {
                    r1.bed = houses.get(1).beds().getFirst();
                }
            }

            // Strip all burnable fuel from warehouse storage (loop since Storage.take removes one kind per call)
            List<Container> wh = Storage.resolve(sl, st.storagePositions());
            while (!Storage.take(wh, stack -> Fuel.burn(stack) > 0, 99999).isEmpty()) {}
            st.stats.put(Heating.BUFFER, 0);
            Storage.insert(wh, new ItemStack(Items.COAL, 2));

            Heating.HeatingResult okRes = Heating.runDailyHeating(sl, st);
            int coalLeft = Storage.count(wh, stack -> stack.is(Items.COAL));
            check(okRes.houses() == 2 && okRes.heated() == 2, "Both houses must heat with 2 coal: " + okRes);
            check(coalLeft == 0, "Both coals must be consumed for 2 houses (left=" + coalLeft + ")");
            check(res.get(0).hasThought("warm_home") && !res.get(0).hasThought("cold"), "Settler 0 must gain warm_home thought");
            check(res.get(1).hasThought("warm_home") && !res.get(1).hasThought("cold"), "Settler 1 must gain warm_home thought");

            // Now empty warehouse & buffer -> unheated -> cold thought + notification
            while (!Storage.take(wh, stack -> Fuel.burn(stack) > 0, 99999).isEmpty()) {}
            st.stats.put(Heating.BUFFER, 0);
            Heating.HeatingResult coldRes = Heating.runDailyHeating(sl, st);
            check(coldRes.houses() == 2 && coldRes.heated() == 0 && coldRes.deficitUnits() > 0,
                    "With empty fuel both houses must be cold: " + coldRes);
            check(res.get(0).hasThought("cold") && !res.get(0).hasThought("warm_home"), "Settler 0 must get cold thought");
            check(res.get(1).hasThought("cold") && !res.get(1).hasThought("warm_home"), "Settler 1 must get cold thought");
            log("N7 (c) heating test OK: 2coal->heated=2, empty->heated=0");
        });

        // ---- (d) Town Hall Goals "Winter Readiness" + screenshot hh_n7_02_winter_readiness ----
        final int[] expectedFoodNeed = {0};
        final int[] expectedFuelNeed = {0};
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            int remainingWinterDays = Seasons.lengthDays() - Seasons.dayOfSeason(sl) + 1; // 7 - 2 + 1 = 6
            expectedFoodNeed[0] = st.residents.size() * remainingWinterDays * Balance.WINTER_FOOD_PER_RESIDENT_DAY;
            expectedFuelNeed[0] = Heating.validHouseCount(st) * remainingWinterDays * Balance.HEAT_PER_HOUSE_PER_DAY;
            SettlementService.openTownHall(player(server), DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        int tab = ctx.computeOnClient(mc -> {
            try {
                var f = TownHallScreen.class.getDeclaredField("tab");
                f.setAccessible(true);
                return f.getInt(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        if (tab != 8) ctx.clickScreenButton("gui.hearthholm.tab.goals");
        ctx.waitTicks(8);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TownHallScreen s) {
                check(s.truncatedLabels().isEmpty(), "TownHallScreen Goals tab has truncated buttons: " + s.truncatedLabels());
                try {
                    var f = TownHallScreen.class.getDeclaredField("view");
                    f.setAccessible(true);
                    Views.Settlement v = (Views.Settlement) f.get(s);
                    Views.WinterReadiness wr = v.winter();
                    check(wr.visible(), "WinterReadiness must be visible in Winter");
                    check(wr.foodNeed() == expectedFoodNeed[0], "foodNeed mismatch: " + wr.foodNeed() + " vs " + expectedFoodNeed[0]);
                    check(wr.fuelNeed() == expectedFuelNeed[0], "fuelNeed mismatch: " + wr.fuelNeed() + " vs " + expectedFuelNeed[0]);
                    log("N7 (d) WinterReadiness OK: food=" + wr.foodHave() + "/" + wr.foodNeed() + " fuel=" + wr.fuelHave() + "/" + wr.fuelNeed());
                } catch (ReflectiveOperationException e) {
                    fail("Cannot inspect TownHallScreen view: " + e);
                }
            }
        });
        ctx.takeScreenshot("hh_n7_02_winter_readiness");
        ctx.setScreen(() -> null);

        // ---- (e) SeasonSync & winter screenshot hh_n7_01_winter_hud (N7.5: no HUD widget any more, real snowfall instead) ----
        ctx.waitTicks(25);
        ctx.runOnClient(mc -> {
            check(ClientSeason.synced() && ClientSeason.enabled(), "ClientSeason must be synced and enabled");
            check(ClientSeason.season() == Seasons.Season.WINTER && ClientSeason.dayOfSeason() == 2,
                    "ClientSeason expected WINTER day 2, got " + ClientSeason.season() + " day " + ClientSeason.dayOfSeason());
            mc.gui.hud.getChat().clearMessages(true);
        });
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            p.teleportTo(server.overworld(), O.getX() + 12.0, O.getY() + 5.0, O.getZ() + 16.0,
                    Set.of(), 145f, 16f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(24);
        ctx.takeScreenshot("hh_n7_01_winter_hud");

        TestKit.setLang(ctx, "en_us");
        log("N7 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveN7Test failed: " + FAILS);
        }
    }
}
