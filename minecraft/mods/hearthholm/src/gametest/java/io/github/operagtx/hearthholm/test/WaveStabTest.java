package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.expedition.ExpeditionRewards;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ApiaryEcology;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.SeedPolicy;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.world.Seasons;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave S1 (stabilization + farmer seed flood), fast branch {@code HH_FAST_S1}:
 * <ol>
 *   <li>(a) the numbers: defaults of the new Balance values, scroll-only rare plans (no tier opens them);</li>
 *   <li>(b) apiary pollination: ONE growth step per hive per pulse, 40 pulses a day, none in winter;</li>
 *   <li>(c) a day of harvests with a hive nearby: the seeds in the warehouse never exceed the cap, the farmer keeps only the reserve, the surplus stays on the ground;</li>
 *   <li>(d) the seasonal growth multiplier applies only inside a settlement's claim (and everywhere with {@code SEASONS_WORLDWIDE_CROPS = 1});</li>
 *   <li>(e) the Town Hall tab strip fits the panel in EN and RU (screenshots {@code hh_s1_*}).</li>
 * </ol>
 */
final class WaveStabTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveStabTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("S1 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static int wheatAge(ServerLevel sl, List<BlockPos> crops) {
        int sum = 0;
        for (BlockPos p : crops) {
            BlockState st = sl.getBlockState(p);
            if (st.getBlock() instanceof CropBlock cb) sum += cb.getAge(st);
        }
        return sum;
    }

    private static void plant(ServerLevel sl, List<BlockPos> crops, int age) {
        for (BlockPos p : crops) {
            sl.setBlock(p.below(), Blocks.FARMLAND.defaultBlockState().setValue(FarmlandBlock.MOISTURE, 7), 3);
            sl.setBlock(p, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, age), 3);
        }
    }

    private static int groundItems(ServerLevel sl, BlockPos around, Item item) {
        int n = 0;
        for (ItemEntity e : sl.getEntitiesOfClass(ItemEntity.class, new AABB(around).inflate(14, 6, 14), x -> x.isAlive() && x.getItem().is(item))) n += e.getItem().getCount();
        return n;
    }

    private static SettlerEntity spawnFarmer(ServerLevel sl, Settlement st, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(3, false, Appearance.PRESETS.get(2).pack(), List.of(6, 5, 6, 5, 5),
                List.of(Hearthholm.id("brave")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(Professions.FARMER);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_HOE));
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = Professions.FARMER.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("S1 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");

        // ---- (a) numbers and scroll-only plans ----
        sp.getServer().runOnServer(server -> {
            check(Balance.FARMER_SEED_RESERVE == 64 && Balance.SEED_STORAGE_CAP == 128, "seed reserve/cap defaults must be 64/128");
            check(Balance.ROOT_CROP_STORAGE_CAP == 1280 && Balance.WHEAT_STORAGE_CAP == 1920, "root/wheat caps must be 1280 (20 stacks) / 1920 (30 stacks)");
            check(Balance.APIARY_MAX_HIVES == 6 && Balance.APIARY_CROPS_PER_HIVE == 3 && Balance.APIARY_POLLINATION_INTERVAL_TICKS == 200,   // wave U1 numbers
                    "pollination defaults must be 6 hives / 3 crops / 200 ticks (wave U1)");
            check(Balance.SEASONS_WORLDWIDE_CROPS == 0, "SEASONS_WORLDWIDE_CROPS must default to 0");
            check(SeedPolicy.cap(Items.WHEAT_SEEDS) == 128 && SeedPolicy.cap(Items.POTATO) == 1280 && SeedPolicy.cap(Items.CARROT) == 1280
                    && SeedPolicy.cap(Items.WHEAT) == 1920 && SeedPolicy.cap(Items.STONE) == Integer.MAX_VALUE, "SeedPolicy caps");
            for (String r : ExpeditionRewards.RARE_BLUEPRINT_IDS) {
                var id = Hearthholm.id(r);
                check(BlueprintLibrary.isScrollOnly(id), r + " must be scroll-only");
                for (int tier = 0; tier <= 4; tier++) check(!BlueprintLibrary.isUnlocked(id, tier, List.of()), r + " must stay locked at tier " + tier);
                check(BlueprintLibrary.isUnlocked(id, 0, List.of(r)), r + " must open with the scroll");
                for (int tier = 0; tier <= 4; tier++) check(!BlueprintLibrary.unlockedAt(tier).contains(r), r + " must not be listed as a tier unlock");
            }
            Settlement city = town(server);
            city.addRenown(5000);
            var roll = ExpeditionRewards.rollBonus(city, 3, RandomSource.create(5));
            check(roll.unlockedBlueprintId() != null, "even a big settlement must still roll a rare plan scroll, got " + roll);
            log("S1 (a) numbers ok; tier=" + city.tier().key() + " roll=" + roll.unlockedBlueprintId());
            city.renown = 0;
        });

        // ---- (b) pollination: one step per pulse ----
        final BlockPos hive = O.offset(-10, 0, -8);
        final List<BlockPos> plot = new ArrayList<>();
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos p = hive.offset(dx, 0, dz);
                sl.setBlock(p.above(), Blocks.AIR.defaultBlockState(), 2);
                plot.add(p);
            }
            plant(sl, plot, 0);
            sl.setBlock(hive, Blocks.BEEHIVE.defaultBlockState(), 3);
        });
        sp.getServer().runCommand("time set 1000");   // spring: crops grow
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            int before = wheatAge(sl, plot);
            // wave U1 raised the numbers on purpose (bees help the farmer again; pollinated harvests keep only one seed): 10 pulses, one step per crop
            int pulses = 10;
            int grown = 0;
            for (int i = 0; i < pulses; i++) grown += ApiaryEcology.pollinateAround(sl, hive, Balance.APIARY_POLLINATION_RADIUS, Balance.APIARY_CROPS_PER_HIVE);
            int steps = wheatAge(sl, plot) - before;
            int want = pulses * Balance.APIARY_CROPS_PER_HIVE;
            log("S1 (b) one hive, " + pulses + " pulses: growth steps=" + steps + " crops touched=" + grown + " (before S1: a bone-meal jump of 2-5 steps per crop)");
            check(steps == want && grown == want, "a hive must give exactly one growth step per crop and pulse (" + want + "), got " + steps + "/" + grown);
        });
        sp.getServer().runCommand("time set 532000");   // winter: outdoor crops do not grow, pollination neither
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            plant(sl, plot, 0);
            int grown = 0;
            for (int i = 0; i < 20; i++) grown += ApiaryEcology.pollinateAround(sl, hive, Balance.APIARY_POLLINATION_RADIUS, 3);
            check(grown == 0 && wheatAge(sl, plot) == 0, "no pollination in winter, got " + grown);
        });
        sp.getServer().runCommand("time set 1000");

        // ---- (c) a day of harvests with a hive nearby ----
        final BlockPos fieldOrigin = FARM.offset(-2, 0, 2);
        final List<BlockPos> field = new ArrayList<>();
        final SettlerEntity[] farmer = new SettlerEntity[1];
        final int[] saved = new int[4];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.rescan(sl);
            for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) field.add(fieldOrigin.offset(dx, 0, dz).immutable());
            plant(sl, field, 7);
            saved[0] = Balance.FARMER_SEED_RESERVE; saved[1] = Balance.SEED_STORAGE_CAP; saved[2] = Balance.WHEAT_STORAGE_CAP; saved[3] = Balance.ROOT_CROP_STORAGE_CAP;
            int seedsStored = SeedPolicy.stored(sl, st, Items.WHEAT_SEEDS), wheatStored = SeedPolicy.stored(sl, st, Items.WHEAT);
            log("S1 (c) warehouse before: seeds=" + seedsStored + " wheat=" + wheatStored);
            // small numbers so the cap is reached in three rounds: reserve 4, seeds may reach stored + 8, wheat stored + 12
            Balance.FARMER_SEED_RESERVE = 4;
            Balance.SEED_STORAGE_CAP = seedsStored + 8;
            Balance.WHEAT_STORAGE_CAP = wheatStored + 12;
            if (sl.getBlockEntity(FARM) instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity fw) fw.setOption("till", 0);   // only the 16 prepared crops: no tilling of the whole box
            farmer[0] = spawnFarmer(sl, st, FARM.north());
        });
        final int[] seedCap = {0}, wheatCap = {0};
        sp.getServer().runOnServer(server -> { seedCap[0] = Balance.SEED_STORAGE_CAP; wheatCap[0] = Balance.WHEAT_STORAGE_CAP; });
        final int[] harvested = {0};
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 120; i++) {   // up to 2400 ticks for the farmer to cut the 16 ripe crops
                ctx.waitTicks(20);
                final boolean[] done = {false};
                sp.getServer().runOnServer(server -> {
                    ServerLevel sl = server.overworld();
                    int ripe = 0;
                    for (BlockPos p : field) { BlockState st = sl.getBlockState(p); if (st.getBlock() instanceof CropBlock cb && cb.isMaxAge(st)) ripe++; }
                    done[0] = ripe == 0;
                });
                if (done[0]) break;
            }
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                int pockets = farmer[0].count(x -> x.is(Items.WHEAT_SEEDS));
                int stored = SeedPolicy.stored(sl, st, Items.WHEAT_SEEDS);
                int wheatPockets = farmer[0].count(x -> x.is(Items.WHEAT));
                log("S1 (c) round: seeds pockets=" + pockets + " warehouse=" + stored + " onGround=" + groundItems(sl, FARM, Items.WHEAT_SEEDS)
                        + "; wheat pockets=" + wheatPockets + " warehouse=" + SeedPolicy.stored(sl, st, Items.WHEAT) + " onGround=" + groundItems(sl, FARM, Items.WHEAT));
                check(stored <= seedCap[0], "seeds in the warehouse " + stored + " exceed the cap " + seedCap[0]);
                check(pockets <= Balance.FARMER_SEED_RESERVE + Math.max(0, seedCap[0] - stored), "farmer holds " + pockets + " seeds, more than reserve + room");
                harvested[0] += 16;
                // the hive ripens the field again within "a day" of pulses: 16 crops from age 6 need 16 pulses
                plant(sl, field, 6);
                int pulses = 0;
                for (int i = 0; i < 40 && wheatAge(sl, field) < 16 * 7; i++, pulses++) ApiaryEcology.pollinateAround(sl, fieldOrigin.offset(2, 0, 2), 10, Balance.APIARY_CROPS_PER_HIVE);
                check(wheatAge(sl, field) == 16 * 7, "the hive must ripen the 16 crops, pulses=" + pulses);
            });
        }
        // end of the shift: what the farmer hands in must still fit under the caps
        sp.getServer().runCommand("time set 9600");
        ctx.waitTicks(900);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            int stored = SeedPolicy.stored(sl, st, Items.WHEAT_SEEDS), wheat = SeedPolicy.stored(sl, st, Items.WHEAT);
            int ground = groundItems(sl, FARM, Items.WHEAT_SEEDS) + groundItems(sl, FARM, Items.WHEAT);
            log("S1 (c) after the shift: seeds warehouse=" + stored + "/" + seedCap[0] + " pockets=" + farmer[0].count(x -> x.is(Items.WHEAT_SEEDS))
                    + " wheat warehouse=" + wheat + "/" + wheatCap[0] + " left on the ground=" + ground);
            check(stored <= seedCap[0], "after the shift the warehouse holds " + stored + " seeds, cap " + seedCap[0]);
            check(wheat <= wheatCap[0], "after the shift the warehouse holds " + wheat + " wheat, cap " + wheatCap[0]);
            check(farmer[0].count(x -> x.is(Items.WHEAT_SEEDS)) <= Balance.FARMER_SEED_RESERVE + Math.max(0, seedCap[0] - stored) + 1, "the farmer keeps only the reserve at night");
            check(ground > 0, "the surplus must stay on the ground (3 rounds of 16 crops produce far more than the caps allow)");
            Balance.FARMER_SEED_RESERVE = saved[0];
            Balance.SEED_STORAGE_CAP = saved[1];
            Balance.WHEAT_STORAGE_CAP = saved[2];
            Balance.ROOT_CROP_STORAGE_CAP = saved[3];
            farmer[0].discard();
        });
        sp.getServer().runCommand("time set 1000");

        // ---- (d) seasonal growth only inside a settlement's claim ----
        sp.getServer().runCommand("time set 532000");   // winter, day 2
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            BlockPos inside = O.offset(-10, 0, -6);
            BlockPos outside = O.offset(st.radius() + 150, 0, 0);
            sl.getChunk(outside);   // load the chunk
            Seasons.invalidateTerritory();
            check(Seasons.inTerritory(sl, inside) && !Seasons.inTerritory(sl, outside), "territory lookup: inside/outside");
            check(Seasons.cropGrowthPercent(sl, inside.above()) == 0, "winter outdoor crop inside the claim must not grow");
            check(Seasons.cropGrowthPercent(sl, outside) == 100, "a crop far outside every claim keeps vanilla growth in winter, got " + Seasons.cropGrowthPercent(sl, outside));
            int saveFlag = Balance.SEASONS_WORLDWIDE_CROPS;
            Balance.SEASONS_WORLDWIDE_CROPS = 1;
            check(Seasons.cropGrowthPercent(sl, outside) == 0, "with SEASONS_WORLDWIDE_CROPS=1 winter stops crops everywhere");
            Balance.SEASONS_WORLDWIDE_CROPS = saveFlag;
            // a real random-tick sample outside the claim: it grows in winter
            BlockPos base = new BlockPos(outside.getX(), sl.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, outside.getX(), outside.getZ()) + 1, outside.getZ());
            List<BlockPos> far = new ArrayList<>();
            for (int dx = 0; dx < 5; dx++) for (int dz = 0; dz < 5; dz++) {
                BlockPos p = base.offset(dx, 0, dz);
                for (int dy = 0; dy <= 3; dy++) sl.setBlock(p.above(dy), Blocks.AIR.defaultBlockState(), 2);
                far.add(p);
            }
            int total = 0;
            for (int r = 0; r < 40; r++) {
                plant(sl, far, 0);
                for (BlockPos p : far) for (int k = 0; k < 3; k++) sl.getBlockState(p).randomTick(sl, p, sl.getRandom());
                total += wheatAge(sl, far);
            }
            log("S1 (d) winter growth outside the claim: age sum=" + total + " (inside the claim: 0)");
            check(total > 0, "wheat outside every settlement must still grow in winter");
        });
        sp.getServer().runCommand("time set 1000");

        // ---- (e) the Town Hall tab strip fits in EN and RU ----
        tabStrip(ctx, sp, "en_us", "hh_s1_01_tabs_en");
        tabStrip(ctx, sp, "ru_ru", "hh_s1_02_tabs_ru");
        TestKit.setLang(ctx, "en_us");

        log("S1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveS1Test failed: " + FAILS);
    }

    private static void tabStrip(ClientGameTestContext ctx, TestSingleplayerContext sp, String lang, String shot) {
        TestKit.setLang(ctx, lang);
        sp.getServer().runOnServer(s -> {
            net.minecraft.server.level.ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, java.util.Set.of(), 180f, 12f, false);
            SettlementService.openTownHall(p, DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof TownHallScreen th)) { fail(lang + ": no town hall screen"); return; }
            int panelRight = (th.width + 420) / 2, panelLeft = (th.width - 420) / 2;
            int tabs = 0;
            for (var c : th.children()) {
                if (!(c instanceof AbstractWidget w) || w.getHeight() != 16 || w.getWidth() > 90) continue;
                if (w.getY() != (th.height - 232) / 2 + 30) continue;   // the tab row
                tabs++;
                check(w.getX() >= panelLeft && w.getX() + w.getWidth() <= panelRight, lang + ": tab '" + w.getMessage().getString() + "' leaves the panel");
                String label = w.getMessage().getString();
                check(!label.endsWith("…"), lang + ": tab label cut: " + label);
                check(mc.font.width(label) <= w.getWidth() - 2, lang + ": tab '" + label + "' wider than its button");
            }
            check(tabs == 10, lang + ": expected 10 tabs in the strip, found " + tabs);
        });
        ctx.takeScreenshot(shot);
        ctx.setScreen(() -> null);
    }
}
