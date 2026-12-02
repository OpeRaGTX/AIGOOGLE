package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Clothing;
import io.github.operagtx.hearthholm.settlement.Heating;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave C1 end-to-end Client GameTest:
 * Herder shearing over closed fence -> wool -> Weaver (loom_station) -> cloth -> Tailor (tailor_table)
 * -> warm_coat & wool_hat -> Autumn dressing (adults & child) -> Winter cold mitigation, work speed & early return
 * -> Daily wear-out & Tailor replacement -> Caravan trade -> Town Hall Goals UI row -> Recipes & pathfinding.
 */
final class WaveC1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveC1Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("C1 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static JsonObject lang(String code) {
        try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/lang/" + code + ".json")) {
            if (in == null) return null;
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonArray recipeBook() {
        try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/recipe_book.json")) {
            if (in == null) return null;
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int waited = 0; waited <= maxTicks; waited += 20) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return waited;
            ctx.waitTicks(20);
        }
        return -1;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
    }

    private static int warehouseCount(ServerLevel sl, Settlement st, net.minecraft.world.item.Item item) {
        return Storage.count(Storage.resolve(sl, st.storagePositions()), stack -> stack.is(item));
    }

    private static void insertStorage(ServerLevel sl, Settlement st, ItemStack... stacks) {
        List<Container> wh = Storage.resolve(sl, st.storagePositions());
        for (ItemStack stack : stacks) {
            ItemStack rem = Storage.insert(wh, stack.copy());
            if (!rem.isEmpty()) log("C1 warn: storage insert leftover " + rem);
        }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("C1 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000"); // Day 0 = Spring, daylight
        ctx.setScreen(() -> null);
        ctx.waitTicks(4);

        final BlockPos loomPos = O.offset(-10, 0, -10);
        final BlockPos tailorPos = O.offset(-5, 0, -10);
        final BlockPos herdPos = O.offset(-14, 0, 0);
        final BlockPos gatePos = O.offset(-15, 0, 0);
        final UUID[] weaverId = {null};
        final UUID[] tailorId = {null};
        final UUID[] herderId = {null};
        final UUID[] childId = {null};

        // ---- 1. Static checks: items, blocks, pathfinding, professions, recipes, recipe_book.json, localization ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            check(ModItems.CLOTH != null && ModItems.WARM_COAT != null && ModItems.WOOL_HAT != null, "C1 items must be registered");
            check(ModBlocks.LOOM_STATION != null && ModBlocks.TAILOR_TABLE != null, "C1 workshop blocks must be registered");
            check(Professions.WEAVER != null && Professions.TAILOR != null, "WEAVER and TAILOR professions must be registered");
            check(Workshop.WEAVING.role() == 1024 && Workshop.TAILORING.role() == 2048, "Workshop roles 1024/2048 expected");

            BlockState loomState = ModBlocks.LOOM_STATION.defaultBlockState();
            BlockState tailorState = ModBlocks.TAILOR_TABLE.defaultBlockState();
            check(!loomState.isPathfindable(PathComputationType.LAND), "loom_station must block LAND pathfinding");
            check(!tailorState.isPathfindable(PathComputationType.LAND), "tailor_table must block LAND pathfinding");

            var rm = server.getRecipeManager();
            for (String rName : List.of("loom_station", "tailor_table", "cloth", "warm_coat", "wool_hat")) {
                var key = ResourceKey.create(Registries.RECIPE, Hearthholm.id(rName));
                check(rm.byKey(key).isPresent(), "Recipe missing in RecipeManager: " + rName);
            }
            check(!Recipes.usable(sl, ModItems.CLOTH, Workshop.WEAVING, false).isEmpty(), "Weaver cloth recipe must index into Recipes");
            check(!Recipes.usable(sl, ModItems.WARM_COAT, Workshop.TAILORING, false).isEmpty(), "Tailor warm_coat recipe must index into Recipes");
            check(!Recipes.usable(sl, ModItems.WOOL_HAT, Workshop.TAILORING, false).isEmpty(), "Tailor wool_hat recipe must index into Recipes");

            JsonArray book = recipeBook();
            check(book != null, "recipe_book.json must be loadable");
            if (book != null) {
                for (String id : List.of("loom_station", "tailor_table", "cloth", "warm_coat", "wool_hat")) {
                    JsonObject found = null;
                    for (JsonElement el : book) {
                        JsonObject obj = el.getAsJsonObject();
                        if (id.equals(obj.get("id").getAsString())) { found = obj; break; }
                    }
                    check(found != null, "recipe_book.json missing entry for " + id);
                    if (found != null) {
                        String gridStr = found.get("grid").toString();
                        check(!gridStr.contains("oak_"), id + " recipe must not hardcode oak wood: " + gridStr);
                        check(!gridStr.contains("white_wool"), id + " recipe must not hardcode white wool: " + gridStr);
                    }
                }
            }

            JsonObject en = lang("en_us"), ru = lang("ru_ru");
            check(en != null && ru != null, "Lang files must be loadable");
            if (en != null && ru != null) {
                for (String k : List.of("item.hearthholm.cloth", "item.hearthholm.warm_coat", "item.hearthholm.wool_hat",
                        "block.hearthholm.loom_station", "block.hearthholm.tailor_table",
                        "workshop.hearthholm.weaving", "workshop.hearthholm.tailoring",
                        "profession.hearthholm.weaver", "profession.hearthholm.tailor",
                        "status.hearthholm.weaver_idle", "status.hearthholm.tailor_idle",
                        "gui.hearthholm.winter_clothing")) {
                    check(en.has(k) && ru.has(k), "Missing EN/RU lang key: " + k);
                }
            }
            log("C1 (1) static/recipes/lang OK");
        });

        // ---- 2. Setup workshop (unregistered direct setBlock -> discoverWorkSites + rescan) & closed sheep pen ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            topUp(server, 5);
            st.addRenown(400);

            // Expand warehouse storage by 1 empty double-capacity chest spot inside warehouse so nothing is full
            sl.setBlock(O.offset(13, 0, 2), Blocks.CHEST.defaultBlockState(), 3);

            // Flatten Textile Workshop pad (-14..0, z=-14..-4) and build cozy workshop with glass front windows
            for (int dx = -15; dx <= -1; dx++) {
                for (int dz = -14; dz <= -5; dz++) {
                    for (int dy = 0; dy <= 5; dy++) sl.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    sl.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                }
            }
            box(l(sl), -12, 0, -12, -3, 3, -6, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
            for (int x = -11; x <= -4; x++) {
                for (int z = -11; z <= -7; z++) sl.setBlock(O.offset(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
            }
            // Big glass pane viewing window along z=-6 and openable door at (-3, 0, -9)
            for (int x = -11; x <= -4; x++) {
                if (x == -8 || x == -7 || x == -6) continue;
                sl.setBlock(O.offset(x, 1, -6), Blocks.GLASS_PANE.defaultBlockState(), 3);
                sl.setBlock(O.offset(x, 2, -6), Blocks.GLASS_PANE.defaultBlockState(), 3);
            }
            door(sl, O.offset(-7, 0, -6));
            sl.setBlock(O.offset(-10, 2, -11), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(O.offset(-5, 2, -11), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(O.offset(-8, 0, -7), Blocks.LANTERN.defaultBlockState(), 3);

            // Direct setBlock bypassing setPlacedBy -> Settlement.discoverWorkSites must find BOTH!
            sl.setBlock(loomPos, ModBlocks.LOOM_STATION.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(tailorPos, ModBlocks.TAILOR_TABLE.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            // Test isolation: the S1 council must not hire a newcomer mid-test - an extra resident raises the
            // coat/hat targets after section 5 has measured them, so the tailor never reaches 'tailor_idle' in time.
            st.councilOff |= io.github.operagtx.hearthholm.town.council.Council.Area.HIRE.bit;
            boolean discovered = st.discoverWorkSites(sl);
            st.rescan(sl);
            check(discovered, "discoverWorkSites must return true for directly placed loom_station/tailor_table");
            check(st.workshops.contains(loomPos) && st.workshops.contains(tailorPos), "Settlement must register both C1 workstations");
            check(CraftPlanner.workshop(st, Workshop.WEAVING) != null, "WEAVING workshop must be valid after rescan");
            check(CraftPlanner.workshop(st, Workshop.TAILORING) != null, "TAILORING workshop must be valid after rescan");

            // Closed oak fence sheep pen west of hall (-19..-15, -2..2) with closed vanilla FenceGateBlock at (-15, 0, 0)
            for (int dx = -20; dx <= -13; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    for (int dy = 0; dy <= 4; dy++) sl.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    sl.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                }
            }
            for (int dx = -19; dx <= -15; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == -19 || dx == -15 || dz == -2 || dz == 2) {
                        sl.setBlock(O.offset(dx, 0, dz), Blocks.OAK_FENCE.defaultBlockState(), 3);
                    }
                }
            }
            sl.setBlock(gatePos, Blocks.OAK_FENCE_GATE.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, Direction.EAST)
                    .setValue(FenceGateBlock.OPEN, false), 3);

            sl.setBlock(herdPos, ModBlocks.HERD_MARKER.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.WEST), 3);
            SettlementService.onWorkSitePlaced(sl, herdPos, null);
            if (sl.getBlockEntity(herdPos) instanceof WorkSiteBlockEntity w) {
                WorkZone z = w.zoneForEdit();
                z.setRect(WorkZone.SURFACE, z.cellX(O.getX() - 19), z.cellZ(O.getZ() - 2),
                        z.cellX(O.getX() - 15), z.cellZ(O.getZ() + 2), true);
                w.zoneChanged();
                w.setOption("herd_limit", 10);
                w.setChanged();
            }

            for (int i = 0; i < 2; i++) {
                Sheep sh = EntityTypes.SHEEP.create(sl, EntitySpawnReason.NATURAL);
                sh.setPos(O.getX() - 16.5, O.getY(), O.getZ() - 0.5 + i);
                sh.setSheared(false);
                sl.addFreshEntity(sh);
            }

            // Stock shears + mixed wool + leather for weaver/tailor tests
            insertStorage(sl, st, new ItemStack(Items.SHEARS, 2));

            List<SettlerEntity> list = settlers(server);
            SettlerEntity herder = list.get(0);
            herderId[0] = herder.getUUID();
            herder.setProfession(Professions.HERDER);
            herder.teleportTo(herdPos.getX() + 0.5, herdPos.getY(), herdPos.getZ() + 0.5);

            log("C1 (2) workshop discovery & sheep pen ready");
        });

        // Wait for herder to shear sheep over closed fence without opening fence gate
        int shearedWait = waitFor(ctx, sp, 800, s -> {
            ServerLevel sl = s.overworld();
            List<Sheep> sheep = sl.getEntitiesOfClass(Sheep.class, new AABB(O.offset(-17, 0, 0)).inflate(6));
            long sheared = sheep.stream().filter(Sheep::isSheared).count();
            return sheared >= 2;
        });
        check(shearedWait >= 0, "Herder must shear both sheep inside closed pen");

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            check(!sl.getBlockState(gatePos).getValue(FenceGateBlock.OPEN), "Vanilla FenceGateBlock must remain closed (Herder reaches over fence)");
            int woolInWh = warehouseCount(sl, st, Items.WOOL.white());
            int woolInPocket = 0;
            if (sl.getEntity(herderId[0]) instanceof SettlerEntity h) {
                woolInPocket = h.count(stack -> stack.is(Items.WOOL.white()));
            }
            check(woolInWh + woolInPocket >= 2, "Herder shearing must yield wool in storage/pockets, got wh=" + woolInWh + " pocket=" + woolInPocket);
            log("C1 (3) herder shearing over fence OK: woolWh=" + woolInWh + " woolPocket=" + woolInPocket);
        });

        // ---- 4. Weaver weaves mixed-color wool (#minecraft:wool) -> cloth (3->2) + level speed ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            insertStorage(sl, st,
                    new ItemStack(Items.WOOL.white(), 6),
                    new ItemStack(Items.WOOL.brown(), 6),
                    new ItemStack(Items.WOOL.gray(), 6));
            List<SettlerEntity> list = settlers(server);
            SettlerEntity weaver = list.get(1);
            weaverId[0] = weaver.getUUID();
            weaver.inventory().clearContent();
            weaver.setProfession(Professions.WEAVER);
            weaver.teleportTo(loomPos.getX() + 0.5, loomPos.getY(), loomPos.getZ() + 1.5);

            float lv1Speed = weaver.workSpeed();
            check(weaver.level(Professions.WEAVER.id()) == 1, "New weaver starts at level 1");
            weaver.grantExpeditionXp(Balance.LEVEL_XP[4]);
            float lv5Speed = weaver.workSpeed();
            check(lv5Speed > lv1Speed, "Lv5 weaver must weave faster than Lv1: lv1=" + lv1Speed + " lv5=" + lv5Speed);
            weaver.brain().onProfessionChanged();
            look(player(server), loomPos.getX() + 2.5, loomPos.getY() + 1.6, loomPos.getZ() + 3.2,
                    loomPos.getX() + 0.5, loomPos.getY() + 0.8, loomPos.getZ() + 0.5);
        });

        // Wait until weaver is actively crafting/standing at the loom_station, close any open screen, and shoot hh_c1_01_weaver
        int weaveStartWait = waitFor(ctx, sp, 400, s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity w = sl.getEntity(weaverId[0]) instanceof SettlerEntity e ? e : null;
            return w != null && w.distanceToSqr(loomPos.getX() + 0.5, loomPos.getY(), loomPos.getZ() + 0.5) < 6.25
                    && (w.status().getString().contains("Делает") || w.status().getString().contains("Making")
                        || warehouseCount(sl, town(s), ModItems.CLOTH) >= 2);
        });
        check(weaveStartWait >= 0, "Weaver must weave mixed wool into cloth");
        ctx.setScreen(() -> null);
        sp.getServer().runOnServer(s -> look(player(s), loomPos.getX() + 2.2, loomPos.getY() + 1.4, loomPos.getZ() + 2.6,
                loomPos.getX() + 0.5, loomPos.getY() + 0.9, loomPos.getZ() + 0.6));
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_c1_01_weaver");

        int weaveFinishWait = waitFor(ctx, sp, 400, s -> warehouseCount(s.overworld(), town(s), ModItems.CLOTH) >= 8);
        check(weaveFinishWait >= 0, "Weaver must deposit woven cloth into warehouse");

        // ---- 5. Tailor sews coats & hats up to target = undressed + TAILOR_STOCK_SPARE, then idles ----
        sp.getServer().runCommand("time set 3000"); // ensure plenty of daylight workday for both batches
        final int[] coatTargetRef = {0}, hatTargetRef = {0};
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            int missingCoats = Clothing.missingCoatCount(sl, st);
            int missingHats = Clothing.missingHatCount(sl, st);
            coatTargetRef[0] = Clothing.tailorCoatTarget(sl, st);
            hatTargetRef[0] = Clothing.tailorHatTarget(sl, st);
            check(coatTargetRef[0] == missingCoats + Balance.TAILOR_STOCK_SPARE, "coatTarget mismatch");
            check(hatTargetRef[0] == missingHats + Balance.TAILOR_STOCK_SPARE, "hatTarget mismatch");

            // Seed most of the quota + plenty of cloth & leather so tailor sews remaining coats+hats up to target fast
            int preCoats = Math.max(0, coatTargetRef[0] - 2);
            int preHats = Math.max(0, hatTargetRef[0] - 2);
            insertStorage(sl, st,
                    new ItemStack(ModItems.WARM_COAT, preCoats),
                    new ItemStack(ModItems.WOOL_HAT, preHats),
                    new ItemStack(ModItems.CLOTH, 48),
                    new ItemStack(Items.LEATHER, 12));

            SettlerEntity tailor = settlers(server).get(2);
            tailorId[0] = tailor.getUUID();
            tailor.inventory().clearContent();
            tailor.setProfession(Professions.TAILOR);
            tailor.teleportTo(tailorPos.getX() + 0.5, tailorPos.getY(), tailorPos.getZ() + 1.5);
            look(player(server), tailorPos.getX() - 2.0, tailorPos.getY() + 1.6, tailorPos.getZ() + 3.2,
                    tailorPos.getX() + 0.5, tailorPos.getY() + 0.8, tailorPos.getZ() + 0.5);
        });

        int tailorActWait = waitFor(ctx, sp, 400, s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity t = sl.getEntity(tailorId[0]) instanceof SettlerEntity e ? e : null;
            return t != null && t.distanceToSqr(tailorPos.getX() + 0.5, tailorPos.getY(), tailorPos.getZ() + 0.5) < 9.0
                    && (t.status().getString().contains("Делает") || t.status().getString().contains("Making")
                        || warehouseCount(sl, town(s), ModItems.WARM_COAT) >= coatTargetRef[0]);
        });
        check(tailorActWait >= 0, "Tailor must sew at tailor_table");
        ctx.setScreen(() -> null);
        sp.getServer().runOnServer(s -> look(player(s), tailorPos.getX() - 1.8, tailorPos.getY() + 1.4, tailorPos.getZ() + 2.6,
                tailorPos.getX() + 0.5, tailorPos.getY() + 0.9, tailorPos.getZ() + 0.6));
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_c1_02_tailor");

        int[] tailorPoll = {0};
        int tailorDoneWait = waitFor(ctx, sp, 1500, s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            SettlerEntity t = sl.getEntity(tailorId[0]) instanceof SettlerEntity e ? e : null;
            if (tailorPoll[0]++ % 5 == 0) log("C1 tailor poll: coats=" + warehouseCount(sl, st, ModItems.WARM_COAT) + "/" + coatTargetRef[0]
                    + " hats=" + warehouseCount(sl, st, ModItems.WOOL_HAT) + "/" + hatTargetRef[0]
                    + " status=" + (t == null ? "null" : t.status().getString()));
            return warehouseCount(sl, st, ModItems.WARM_COAT) >= coatTargetRef[0]
                    && warehouseCount(sl, st, ModItems.WOOL_HAT) >= hatTargetRef[0]
                    && t != null && (t.status().getString().equals("Одежда сшита")
                        || t.status().getString().equals("Переводит дух"));   // targets met: idle or a short spare-time rest (P1 counts tailor_idle as idle)
        });
        check(tailorDoneWait >= 0, "Tailor must reach coat/hat targets and then idle or rest");
        if (tailorDoneWait < 0) sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            SettlerEntity t = sl.getEntity(tailorId[0]) instanceof SettlerEntity e ? e : null;
            log("C1 diag tailor: coats=" + warehouseCount(sl, st, ModItems.WARM_COAT) + "/" + coatTargetRef[0]
                    + " (now " + Clothing.tailorCoatTarget(sl, st) + ") hats=" + warehouseCount(sl, st, ModItems.WOOL_HAT)
                    + "/" + hatTargetRef[0] + " (now " + Clothing.tailorHatTarget(sl, st) + ") residents=" + st.residents.size()
                    + " status=" + (t == null ? "null" : t.status().getString()));
        });

        // ---- 6. Autumn dressing (adults + child) + ResidentRecord CODEC backward-compatibility ----
        sp.getServer().runCommand("time set " + (14L * 24000L + 3000L)); // Day 14 = Autumn day 1
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            SettlerProfile childProfile = SettlerProfile.random(RandomSource.create(9901), true);
            SettlerEntity child = ModEntities.SETTLER.create(sl, EntitySpawnReason.MOB_SUMMONED);
            child.setup(childProfile, st.id);
            long birthDay = SettlementService.day(sl);
            child.setFamily(new FamilyData(null, List.of(UUID.randomUUID(), UUID.randomUUID()), List.of(),
                    birthDay, FamilyData.STAGE_CHILD, birthDay));
            child.markArrived();
            child.snapTo(O.getX() - 6.0, O.getY(), O.getZ() + 2.0, 0f, 0f);
            sl.addFreshEntity(child);
            ResidentRecord childRec = new ResidentRecord(child.getUUID(), childProfile);
            childRec.family = child.family();
            st.residents.add(childRec);
            st.assignBeds();
            childId[0] = child.getUUID();

            // Provide one coat & hat for the newly added child and let autumn dressing equip everyone
            insertStorage(sl, st, new ItemStack(ModItems.WARM_COAT, 2), new ItemStack(ModItems.WOOL_HAT, 2));
            int dressedNow = Clothing.dressResidents(sl, st);
            check(dressedNow > 0, "Autumn dressing must equip residents");
            check(Clothing.dressedCount(sl, st) == st.residents.size(),
                    "Every resident including child must be dressed: " + Clothing.dressedCount(sl, st) + "/" + st.residents.size());
            check(child.isWarmlyDressed() && child.warmClothingMask() == 3, "Child must wear coat + hat");

            // CODEC round-trip + legacy decode compatibility
            childRec.warmCoatDur = 9;
            childRec.woolHatDur = 7;
            var encoded = ResidentRecord.CODEC.encodeStart(JsonOps.INSTANCE, childRec).getOrThrow();
            ResidentRecord decoded = ResidentRecord.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            check(decoded.warmCoatDur == 9 && decoded.woolHatDur == 7, "ResidentRecord CODEC must preserve clothing durability");
            JsonObject legacyJson = encoded.getAsJsonObject().deepCopy();
            legacyJson.remove("warm_coat_dur");
            legacyJson.remove("wool_hat_dur");
            ResidentRecord legacyDecoded = ResidentRecord.CODEC.parse(JsonOps.INSTANCE, legacyJson).getOrThrow();
            check(legacyDecoded.warmCoatDur == 0 && legacyDecoded.woolHatDur == 0, "Legacy ResidentRecord JSON must decode safely");
            child.setWarmClothing(Balance.CLOTHING_MAX_DURABILITY, Balance.CLOTHING_MAX_DURABILITY);
            log("C1 (6) autumn dressing (adults + child) & CODEC OK");
        });

        // ---- 7. Winter effects: work speed, early return, outdoor cold, unheated house half penalty ----
        sp.getServer().runCommand("time set " + (22L * 24000L + 5000L)); // Day 22 = Winter day 2
        ctx.waitTicks(25); // let season transition title fire before we clear it for clean screenshot
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            SettlerEntity subject = sl.getEntity(herderId[0]) instanceof SettlerEntity e ? e : settlers(server).getFirst();

            // Dressed checks first
            float dressedHerderSpeed = subject.workSpeed();
            subject.removeThought("cold");
            subject.snapTo(O.getX() - 4.0, O.getY(), O.getZ() + 12.0, 0f, 0f); // open sky outdoor
            Clothing.tickOutdoorCold(sl, st);
            check(!subject.hasThought("cold"), "Dressed resident outdoors in winter must NOT gain cold thought");

            // Undressed checks across outdoor jobs & early home schedule
            subject.setWarmClothing(0, 0);
            float undressedHerderSpeed = subject.workSpeed();
            float expectedRatio = Balance.WINTER_UNDRESSED_WORK_PERCENT / 100f;
            check(Math.abs(undressedHerderSpeed - dressedHerderSpeed * expectedRatio) < 0.02f,
                    "Undressed outdoor speed ratio mismatch: dressed=" + dressedHerderSpeed + " undressed=" + undressedHerderSpeed);

            for (var prof : List.of(Professions.LUMBERJACK, Professions.HERDER, Professions.FISHER, Professions.GUARD, Professions.BUILDER)) {
                subject.setProfession(prof);
                float mult = Clothing.winterWorkMultiplier(subject);
                check(Math.abs(mult - expectedRatio) < 0.01f, "Outdoor job " + prof.id() + " must scale to 60% when undressed");
            }
            subject.setProfession(Professions.HERDER);
            check(Clothing.earlyHomeTicks(subject) == Balance.WINTER_UNDRESSED_EARLY_HOME_TICKS,
                    "Undressed outdoor worker must have earlyHomeTicks=" + Balance.WINTER_UNDRESSED_EARLY_HOME_TICKS);

            // Undressed outdoors gains cold thought
            Clothing.tickOutdoorCold(sl, st);
            check(subject.hasThought("cold"), "Undressed resident outdoors in winter must gain cold thought");

            // Unheated house penalty: full MOOD_COLD when undressed vs MOOD_COLD / 2 when dressed
            List<Container> wh = Storage.resolve(sl, st.storagePositions());
            while (!Storage.take(wh, stack -> io.github.operagtx.hearthholm.crafting.Fuel.burn(stack) > 0, 99999).isEmpty()) {}
            st.stats.put(Heating.BUFFER, 0);
            SettlerEntity dressedPeer = sl.getEntity(childId[0]) instanceof SettlerEntity c ? c : settlers(server).get(1);
            dressedPeer.setWarmClothing(Balance.CLOTHING_MAX_DURABILITY, Balance.CLOTHING_MAX_DURABILITY);
            Heating.runDailyHeating(sl, st);
            int undressedCold = subject.thoughts().stream().filter(t -> t.id().equals("cold")).mapToInt(t -> t.value()).findFirst().orElse(0);
            int dressedCold = dressedPeer.thoughts().stream().filter(t -> t.id().equals("cold")).mapToInt(t -> t.value()).findFirst().orElse(0);
            check(undressedCold == Balance.MOOD_COLD, "Unheated undressed house penalty must be " + Balance.MOOD_COLD + ", got " + undressedCold);
            check(dressedCold == Balance.MOOD_COLD / 2, "Unheated dressed house penalty must be " + (Balance.MOOD_COLD / 2) + ", got " + dressedCold);

            // Re-dress subject, give coal so houses heat cleanly, lay crisp winter snow backdrop & line up dressed residents
            subject.setWarmClothing(Balance.CLOTHING_MAX_DURABILITY, Balance.CLOTHING_MAX_DURABILITY);
            subject.removeThought("cold");
            insertStorage(sl, st, new ItemStack(Items.COAL, 16));
            Heating.runDailyHeating(sl, st);

            BlockPos show = O.offset(-5, 0, 14);
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    BlockPos floor = show.offset(dx, -1, dz);
                    sl.setBlock(floor, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                    sl.setBlock(floor.above(), Blocks.SNOW.defaultBlockState(), 3);
                    for (int dy = 2; dy <= 5; dy++) sl.setBlock(show.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                }
            }
            List<SettlerEntity> showGroup = List.of(subject, dressedPeer,
                    sl.getEntity(weaverId[0]) instanceof SettlerEntity w ? w : settlers(server).get(1));
            for (int i = 0; i < showGroup.size(); i++) {
                SettlerEntity se = showGroup.get(i);
                if (!se.isWarmlyDressed()) se.setWarmClothing(Balance.CLOTHING_MAX_DURABILITY, Balance.CLOTHING_MAX_DURABILITY);
                se.setNoAi(true);
                se.snapTo(show.getX() - 1.5 + i * 1.5, show.getY(), show.getZ(), 0f, 0f);
                se.setYRot(0f); se.yBodyRot = 0f; se.yHeadRot = 0f;
            }
            look(player(server), show.getX(), show.getY() + 1.1, show.getZ() + 4.4,
                    show.getX(), show.getY() + 1.0, show.getZ());
        });
        ctx.setScreen(() -> null);
        sp.getServer().runCommand("title @a clear");
        sp.getConnection().waitForChunksRender();
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(12);
        ctx.takeScreenshot("hh_c1_03_winter_dressed");

        // Unfreeze showcase residents & run Wear-Out + Replacement + Caravan + Goals tab
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            for (SettlerEntity se : settlers(server)) se.setNoAi(false);

            // Empty existing coats/hats from warehouse so wear-out drops dressedCount to 0 and tailor crafts replacements
            List<Container> wh = Storage.resolve(sl, st.storagePositions());
            while (!Storage.take(wh, stack -> stack.is(ModItems.WARM_COAT) || stack.is(ModItems.WOOL_HAT), 9999).isEmpty()) {}

            // Reset clothing durability to exact max (in case auto daily wear ticked during winter switch) and step daily wear
            for (SettlerEntity se : settlers(server)) {
                se.setWarmClothing(Balance.CLOTHING_MAX_DURABILITY, Balance.CLOTHING_MAX_DURABILITY);
            }
            for (ResidentRecord rr : st.residents) {
                rr.warmCoatDur = Balance.CLOTHING_MAX_DURABILITY;
                rr.woolHatDur = Balance.CLOTHING_MAX_DURABILITY;
            }
            int wornDays = 0;
            for (int d = 0; d < Balance.CLOTHING_MAX_DURABILITY + 2; d++) {
                if (Clothing.dressedCount(sl, st) == 0) break;
                Clothing.applyDailyWear(sl, st);
                wornDays++;
            }
            check(wornDays == Balance.CLOTHING_MAX_DURABILITY, "Daily wear duration mismatch: wornDays=" + wornDays);
            check(Clothing.dressedCount(sl, st) == 0, "All warm garments must expire after max durability days");

            // Check Tailor immediately recognizes missing garments + spare target > 0 and crafts replacements
            check(Clothing.tailorCoatTarget(sl, st) == st.residents.size() + Balance.TAILOR_STOCK_SPARE,
                    "After wear-out tailor target must require coats for all residents + spare");
            insertStorage(sl, st, new ItemStack(ModItems.CLOTH, 64), new ItemStack(Items.LEATHER, 12));

            SettlerEntity tailor = sl.getEntity(tailorId[0]) instanceof SettlerEntity e ? e : null;
            if (tailor != null) {
                tailor.teleportTo(tailorPos.getX() + 0.5, tailorPos.getY(), tailorPos.getZ() + 1.5);
                tailor.brain().pause();
            }
        });

        // Switch time earlier into daytime so Tailor is actively working to verify replacement crafting
        sp.getServer().runCommand("time set " + (22L * 24000L + 2000L)); // Winter day daytime
        int replacementWait = waitFor(ctx, sp, 700, s -> warehouseCount(s.overworld(), town(s), ModItems.WARM_COAT) >= 1);
        check(replacementWait >= 0, "Tailor must sew replacement coat after garments wear out");

        // Caravan check & Town Hall Goals screenshot hh_c1_04_goals_clothing
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            check(CaravanCatalog.sellRates().stream().anyMatch(sr -> sr.item() == ModItems.CLOTH),
                    "CaravanCatalog must buy cloth");
            st.civic.caravanSeed = 100200;
            List<CaravanCatalog.Offer> offers = CaravanCatalog.generateOffers(sl, st);
            check(offers.stream().anyMatch(o -> o.stack().is(ModItems.WARM_COAT) && o.maxStock() <= 2 && o.basePrice() == Balance.CARAVAN_COAT_PRICE),
                    "Winter Caravan offers must include expensive warm_coat (stock 1-2)");

            // Supply enough coats/hats to dress residents partially/fully for a clear Goals readout
            insertStorage(sl, st, new ItemStack(ModItems.WARM_COAT, st.residents.size()), new ItemStack(ModItems.WOOL_HAT, st.residents.size()));
            Clothing.dressResidents(sl, st);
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
                check(s.truncatedLabels().isEmpty(), "Goals screen must not have truncated button labels: " + s.truncatedLabels());
                try {
                    var f = TownHallScreen.class.getDeclaredField("view");
                    f.setAccessible(true);
                    Views.Settlement v = (Views.Settlement) f.get(s);
                    Views.WinterReadiness wr = v.winter();
                    check(wr.visible(), "WinterReadiness must be visible in winter");
                    check(wr.clothingNeed() == v.residents() && wr.clothingHave() == v.residents(),
                            "Goals WinterReadiness clothing mismatch: " + wr.clothingHave() + "/" + wr.clothingNeed() + " vs " + v.residents());
                } catch (ReflectiveOperationException e) {
                    fail("Cannot inspect TownHallScreen view: " + e);
                }
            }
        });
        ctx.takeScreenshot("hh_c1_04_goals_clothing");
        ctx.setScreen(() -> null);

        // the redrawn 3D models of the loom station and the tailor table, side by side in daylight
        final BlockPos stand = O.offset(12, 0, 24);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            for (int dx = -4; dx <= 4; dx++)
                for (int dz = -5; dz <= 3; dz++) {
                    sl.setBlock(stand.offset(dx, -1, dz), Blocks.DIRT.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 4; dy++) sl.setBlock(stand.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                }
            sl.setBlock(stand.offset(-1, 0, 0), ModBlocks.LOOM_STATION.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.NORTH), 2);
            sl.setBlock(stand.offset(1, 0, 0), ModBlocks.TAILOR_TABLE.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.NORTH), 2);
            look(player(server), stand.getX() - 1.2, stand.getY() + 0.9, stand.getZ() - 2.6,
                    stand.getX() + 0.5, stand.getY() + 0.5, stand.getZ() + 0.5);
        });
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("title @a clear");
        sp.getConnection().waitForChunksRender();
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_c1_05_workstations");

        TestKit.setLang(ctx, "en_us");
        log("C1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveC1Test failed: " + FAILS);
    }

    private static ServerLevel l(ServerLevel sl) { return sl; }
}
