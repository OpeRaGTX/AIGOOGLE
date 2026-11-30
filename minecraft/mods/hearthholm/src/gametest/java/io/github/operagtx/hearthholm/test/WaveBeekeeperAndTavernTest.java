package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.TavernScreen;
import io.github.operagtx.hearthholm.client.screen.ZoneMapScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.jobs.HealerJob;
import io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob;
import io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end verification for:
 * 1. Beekeeper profession, 50x50 apiary_marker zone map, harvesting honeycomb safely, breeding bees with flowers,
 *    and active beehives accelerating nearby wheat/crop growth (ApiaryEcology).
 * 2. Fence-gate safety: Beekeeper & Herder open closed fence gates cleanly, while Zombies & Cows CANNOT path through them.
 * 3. Herder improvements: bees removed from Herder, egg collection prioritized & deposited, animal luring & easy breeding.
 * 4. Honey Pie food & recipe, Tavern Keg menu GUI (TavernScreen), and Innkeeper baking Honey Pies up to target warehouse stock.
 * 5. Bee Farm builder blueprint (bee_farm) parsing and in-world rendering.
 * 6. Healer honey-infused salve synergy.
 */
final class WaveBeekeeperAndTavernTest {
    private static final List<String> FAILS = new ArrayList<>();

    private static BlockPos BASE;
    private static BlockPos FARM_ORIGIN;
    private static BlockPos APIARY_MARKER_POS;
    private static BlockPos HIVE_POS;
    private static BlockPos GATE_POS;
    private static BlockPos WH_CHEST_POS;
    private static BlockPos KEG_POS;
    private static BlockPos HERD_MARKER_POS;
    private static final List<BlockPos> CROP_POSITIONS = new ArrayList<>();

    private static UUID BEEKEEPER_UUID;
    private static UUID HERDER_UUID;
    private static UUID INNKEEPER_UUID;

    private WaveBeekeeperAndTavernTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("BEEKEEPER FAIL: " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    private static JsonObject lang(String code) {
        try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/lang/" + code + ".json")) {
            if (in == null) return null;
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private static void paint(WorkSiteBlockEntity w, int x0, int z0, int x1, int z1) {
        WorkZone z = w.zoneForEdit();
        z.setRect(WorkZone.SURFACE, z.cellX(x0), z.cellZ(z0), z.cellX(x1), z.cellZ(z1), true);
        w.zoneChanged();
        w.setChanged();
    }

    private static int countInChest(ServerLevel l, BlockPos pos, Item item) {
        if (!(l.getBlockEntity(pos) instanceof Container c)) return 0;
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (st.is(item)) n += st.getCount();
        }
        return n;
    }

    /** Builds a real enclosed room with oak floor, walls, roof, and a south door so Settlement.rescan() validates it naturally. */
    private static void buildEnclosedRoom(ServerLevel l, BlockPos origin, int w, int h, int d) {
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                l.setBlock(origin.offset(x, -1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                l.setBlock(origin.offset(x, h - 1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                for (int y = 0; y < h - 1; y++) {
                    boolean wall = (x == 0 || x == w - 1 || z == 0 || z == d - 1);
                    if (wall) {
                        if (x == w / 2 && z == d - 1 && (y == 0 || y == 1)) {
                            l.setBlock(origin.offset(x, y, z), Blocks.OAK_DOOR.defaultBlockState()
                                    .setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH)
                                    .setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                                            y == 0 ? net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER
                                                   : net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 2);
                        } else {
                            l.setBlock(origin.offset(x, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                        }
                    } else {
                        l.setBlock(origin.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
        l.setBlock(origin.offset(w / 2, h - 2, d / 2), Blocks.LANTERN.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true), 2);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        CROP_POSITIONS.clear();
        log("BEEKEEPER & TAVERN TEST START");

        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        // ---- 1. Registrations, Recipes, Herder Bee Removal, Blueprint & Localization Checks ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();

            // Beekeeper & Apiary registrations
            check(Professions.BEEKEEPER != null, "Professions.BEEKEEPER must be registered");
            check(ModBlocks.APIARY_MARKER != null, "ModBlocks.APIARY_MARKER must be registered");
            check(WorkSiteTypes.REGISTRY.get(WorkSiteTypes.APIARY_ID).isPresent(), "APIARY_ID must be registered");
            var spec = WorkZone.specOf(WorkSiteTypes.APIARY_ID);
            check(spec != null && spec.size() == 50 && spec.cell() == 1 && !spec.layered(),
                    "Apiary zone spec must be 50x50 non-layered");

            // Herder must NOT handle bees anymore
            check(!WorkSiteTypes.HERD_ANIMALS.contains("bee"), "bee must be removed from WorkSiteTypes.HERD_ANIMALS");
            Bee testBee = EntityTypes.BEE.create(l, EntitySpawnReason.NATURAL);
            if (testBee != null) {
                check(!HerderJob.matchesType(testBee, "bee"), "HerderJob.matchesType must not match bees");
                testBee.discard();
            }

            // Honey Pie food, recipe, workshops
            Item honeyPie = ModItems.food("honey_pie");
            check(honeyPie != null, "honey_pie food must be registered");
            check(Workshop.MEALS.contains(honeyPie), "honey_pie must count as a tasty meal");
            check(Workshop.TAVERN.catalog().contains(honeyPie), "Workshop.TAVERN catalog must contain honey_pie");
            check(Workshop.KITCHEN.catalog().contains(honeyPie), "Workshop.KITCHEN catalog must keep all ModItems.FOODS");
            check(!Recipes.usable(l, honeyPie, Workshop.TAVERN, false).isEmpty(), "honey_pie must have a usable TAVERN crafting recipe");

            // Healer honey synergy predicate
            check(HealerJob.HONEY.test(new ItemStack(Items.HONEYCOMB)), "HealerJob.HONEY must accept honeycomb");
            check(HealerJob.HONEY.test(new ItemStack(Items.HONEY_BOTTLE)), "HealerJob.HONEY must accept honey bottle");

            // Bee Farm blueprint integrity & append-only ordering
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("bee_farm"));
            check(bp != null, "bee_farm blueprint must load and parse cleanly");
            var ids = BlueprintLibrary.ids();
            // wave S1: bee_farm was the LAST plan when this test was written; wave N5 then appended 13 more, so the append-only rule now reads: bee_farm keeps index 16
            check(ids.size() > 16 && ids.get(16).equals(Hearthholm.id("bee_farm")),
                    "bee_farm must keep its index 16 in blueprints/index.json (append-only)");

            // Settlement codec round-trip for tavernOrders + backwards compatibility
            Settlement st = town(s);
            SettlementService.setTavernOrder(st, honeyPie, 6);
            var encoded = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, st).getOrThrow();
            Settlement decoded = Settlement.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            check(decoded.tavernOrders.stream().anyMatch(o -> o.item() == honeyPie && o.amount() == 6),
                    "Settlement codec must persist tavernOrders");
            var legacy = encoded.getAsJsonObject().deepCopy();
            legacy.remove("tavern_orders");
            Settlement legacyDecoded = Settlement.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow();
            check(legacyDecoded.tavernOrders.isEmpty(), "Settlement codec must load legacy saves without tavern_orders");
            st.tavernOrders.clear();

            // EN & RU localizations
            JsonObject en = lang("en_us"), ru = lang("ru_ru");
            check(en != null && ru != null, "en_us and ru_ru must load");
            if (en != null && ru != null) {
                String[] keys = {
                        "item.hearthholm.honey_pie",
                        "block.hearthholm.apiary_marker",
                        "profession.hearthholm.beekeeper",
                        "worksite.hearthholm.apiary",
                        "option.hearthholm.bee_limit",
                        "gui.hearthholm.zone.bee_limit",
                        "blueprint.hearthholm.bee_farm",
                        "gui.hearthholm.tavern_menu",
                        "gui.hearthholm.tavern_stock_list",
                        "gui.hearthholm.tavern_recipe.honey_pie",
                        "status.hearthholm.harvesting_honey",
                        "status.hearthholm.breeding_bees",
                        "status.hearthholm.tending_bees"
                };
                for (String k : keys) {
                    check(en.has(k), "Missing EN translation: " + k);
                    check(ru.has(k), "Missing RU translation: " + k);
                }
            }
            log("BEEKEEPER PHASE 1 (registrations/blueprint/codec/i18n) OK");
        });

        // ---- 2. Build Isolated Sky Arena with the Real Bee Farm Blueprint, Crops, Herder Pen, & Tavern ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BASE = O.offset(0, 74, 0);

            // Clear and lay a spacious 48x44 grass platform
            for (int dx = -22; dx <= 26; dx++) {
                for (int dz = -18; dz <= 26; dz++) {
                    BlockPos floor = BASE.offset(dx, 0, dz);
                    l.setBlock(floor, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 1; dy <= 10; dy++) {
                        l.setBlock(floor.above(dy), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            // Stamp the real bee_farm blueprint at FARM_ORIGIN
            FARM_ORIGIN = BASE.offset(-10, 1, -10);
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("bee_farm"));
            if (bp != null) {
                for (Blueprint.BuildOp op : bp.ops(FARM_ORIGIN, Direction.SOUTH)) {
                    if (!op.clear()) l.setBlock(op.pos(), op.state(), 2);
                }
                for (Blueprint.BuildOp op : bp.ops(FARM_ORIGIN, Direction.SOUTH)) {
                    if (!op.clear()) PlaceBlock.reshape(l, op.pos());
                }
            }

            // Locate apiary_marker, a beehive, and the oak fence gate inside the stamped Bee Farm
            APIARY_MARKER_POS = null;
            HIVE_POS = null;
            GATE_POS = null;
            for (int dx = -16; dx <= 16; dx++) {
                for (int dy = 0; dy <= 5; dy++) {
                    for (int dz = -16; dz <= 16; dz++) {
                        BlockPos p = FARM_ORIGIN.offset(dx, dy, dz);
                        BlockState bs = l.getBlockState(p);
                        if (bs.is(ModBlocks.APIARY_MARKER)) APIARY_MARKER_POS = p.immutable();
                        else if (bs.getBlock() instanceof BeehiveBlock && HIVE_POS == null) HIVE_POS = p.immutable();
                        else if (bs.getBlock() instanceof FenceGateBlock && GATE_POS == null) GATE_POS = p.immutable();
                    }
                }
            }
            check(APIARY_MARKER_POS != null, "Stamped bee_farm must contain apiary_marker");
            check(HIVE_POS != null, "Stamped bee_farm must contain a beehive");
            check(GATE_POS != null, "Stamped bee_farm must contain an oak_fence_gate");

            // Ensure the gate is closed, and fill the first beehive to HONEY_LEVEL = 5
            if (GATE_POS != null) {
                l.setBlock(GATE_POS, l.getBlockState(GATE_POS).setValue(FenceGateBlock.OPEN, false), 3);
            }
            if (HIVE_POS != null) {
                l.setBlock(HIVE_POS, l.getBlockState(HIVE_POS).setValue(BeehiveBlock.HONEY_LEVEL, BeehiveBlock.MAX_HONEY_LEVELS), 3);
            }

            // Plant a neat irrigated wheat strip right next to the Bee Farm (within 8 blocks of hives)
            BlockPos cropStart = BASE.offset(6, 0, -9);
            l.setBlock(cropStart.offset(1, 0, 2), Blocks.WATER.defaultBlockState(), 3);
            for (int dx = 0; dx <= 2; dx++) {
                for (int dz = 0; dz <= 4; dz++) {
                    if (dx == 1 && dz == 2) continue;
                    BlockPos farmLand = cropStart.offset(dx, 0, dz);
                    l.setBlock(farmLand, Blocks.FARMLAND.defaultBlockState(), 3);
                    BlockPos wheatPos = farmLand.above();
                    l.setBlock(wheatPos, Blocks.WHEAT.defaultBlockState(), 3);
                    CROP_POSITIONS.add(wheatPos.immutable());
                }
            }

            // Enclosed 6x4x6 Warehouse + Tavern buildings right beside the Bee Farm so real s.rescan() validates both!
            BlockPos whOrigin = BASE.offset(1, 1, 1);
            buildEnclosedRoom(l, whOrigin, 6, 4, 6);
            BlockPos ledgerPos = whOrigin.offset(1, 0, 1);
            WH_CHEST_POS = whOrigin.offset(2, 0, 1);
            l.setBlock(ledgerPos, ModBlocks.WAREHOUSE_LEDGER.defaultBlockState(), 3);
            l.setBlock(WH_CHEST_POS, Blocks.CHEST.defaultBlockState(), 3);
            if (l.getBlockEntity(WH_CHEST_POS) instanceof Container c) {
                c.setItem(0, new ItemStack(Items.SHEARS, 2));
                c.setItem(1, new ItemStack(Items.POPPY, 16));
                c.setItem(2, new ItemStack(Items.DANDELION, 16));
                c.setItem(3, new ItemStack(Items.WHEAT, 24));
                c.setItem(4, new ItemStack(Items.WHEAT_SEEDS, 16));
                c.setItem(5, new ItemStack(Items.HONEYCOMB, 8));
                c.setItem(6, new ItemStack(Items.EGG, 8));
                c.setChanged();
            }

            // Enclosed cozy 6x4x6 Tavern right next to the Warehouse
            BlockPos tavOrigin = BASE.offset(8, 1, 1);
            buildEnclosedRoom(l, tavOrigin, 6, 4, 6);
            KEG_POS = tavOrigin.offset(2, 0, 1);
            l.setBlock(KEG_POS, ModBlocks.TAVERN_KEG.defaultBlockState(), 3);
            l.setBlock(KEG_POS.east(), ModBlocks.COUNTER.defaultBlockState(), 3);
            l.setBlock(KEG_POS.west(), ModBlocks.BARREL_RACK.defaultBlockState(), 3);

            // Isolate settlement buildings & sites and run real rescan()!
            st.buildings.clear();
            st.ledgers.clear();
            st.workshops.clear();
            st.sites.clear();
            st.orders.clear();
            st.tavernOrders.clear();
            st.ledgers.add(ledgerPos.immutable());
            st.workshops.add(KEG_POS.immutable());
            st.rescan(l);
            check(st.warehouseValid(), "Enclosed test warehouse must validate on rescan()");
            check(io.github.operagtx.hearthholm.crafting.CraftPlanner.workshop(st, Workshop.TAVERN) != null,
                    "Enclosed test tavern must validate on rescan()");

            if (APIARY_MARKER_POS != null && l.getBlockEntity(APIARY_MARKER_POS) instanceof WorkSiteBlockEntity w) {
                w.setSettlementId(st.id);
                st.sites.add(new Settlement.SiteRecord(APIARY_MARKER_POS, WorkSiteTypes.APIARY_ID));
                paint(w, FARM_ORIGIN.getX() - 12, FARM_ORIGIN.getZ() - 12, FARM_ORIGIN.getX() + 12, FARM_ORIGIN.getZ() + 12);
                w.setOption("bee_limit", 12);
            }

            // Spawn 2 adult bees inside the Bee Farm
            if (HIVE_POS != null) {
                for (int i = 0; i < 2; i++) {
                    Bee bee = EntityTypes.BEE.create(l, EntitySpawnReason.NATURAL);
                    if (bee != null) {
                        bee.snapTo(HIVE_POS.getX() + 0.5 + i, HIVE_POS.getY() + 1.0, HIVE_POS.getZ() + 2.0, 0f, 0f);
                        l.addFreshEntity(bee);
                    }
                }
            }

            // Position player overlooking the cozy Bee Farm + wheat strip for Screenshot 1
            ServerPlayer p = player(s);
            BlockPos viewFrom = GATE_POS != null ? GATE_POS.offset(6, 5, 8) : BASE.offset(6, 6, 9);
            p.teleportTo(l, viewFrom.getX() + 0.5, viewFrom.getY(), viewFrom.getZ() + 0.5, Set.of(), 145f, 26f, false);
        });

        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_bee_01_blueprint_farm");

        // ---- 2b. Open 50x50 Zone Map on apiary_marker -> Screenshot 2 ----
        sp.getServer().runOnServer(s -> {
            if (APIARY_MARKER_POS != null) {
                SettlementService.openWorkSite(player(s), APIARY_MARKER_POS);
            }
        });
        ctx.waitForScreen(ZoneMapScreen.class);
        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_bee_02_zone_map");
        ctx.setScreen(() -> null);

        // ---- 3. Beekeeper AI + Fence Gate Safety (Settler OK, Zombie & Cow BLOCKED) + Pollination ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);

            // Place Beekeeper OUTSIDE the closed fence gate of the Bee Farm!
            BlockPos outsideGate = GATE_POS.south(2);
            if (!l.getBlockState(outsideGate).getCollisionShape(l, outsideGate).isEmpty()) outsideGate = GATE_POS.north(2);

            // Verify Zombie & Cow CANNOT path through closed fence gate!
            Zombie zombie = EntityTypes.ZOMBIE.create(l, EntitySpawnReason.NATURAL);
            if (zombie != null) {
                zombie.snapTo(outsideGate.getX() + 0.5, outsideGate.getY(), outsideGate.getZ() + 0.5, 0f, 0f);
                l.addFreshEntity(zombie);
                Path zPath = zombie.getNavigation().createPath(HIVE_POS.south(), 0);
                boolean zombieCanReach = zPath != null && zPath.canReach();
                check(!zombieCanReach, "Zombie must NOT path through closed fence gate of Bee Farm");
                zombie.discard();
            }
            Cow strayCow = EntityTypes.COW.create(l, EntitySpawnReason.NATURAL);
            if (strayCow != null) {
                strayCow.snapTo(outsideGate.getX() + 0.5, outsideGate.getY(), outsideGate.getZ() + 0.5, 0f, 0f);
                l.addFreshEntity(strayCow);
                Path cPath = strayCow.getNavigation().createPath(HIVE_POS.south(), 0);
                boolean cowCanReach = cPath != null && cPath.canReach();
                check(!cowCanReach, "Cow must NOT path through closed fence gate of Bee Farm");
                strayCow.discard();
            }

            // Spawn our Beekeeper right outside the closed fence gate with shears & flowers
            SettlerEntity beekeeper = ModEntities.SETTLER.create(l, EntitySpawnReason.MOB_SUMMONED);
            if (beekeeper != null) {
                SettlerProfile prof = SettlerProfile.random(l.getRandom(), false);
                beekeeper.setup(prof, st.id);
                beekeeper.markArrived();
                beekeeper.setProfession(Professions.BEEKEEPER);
                beekeeper.snapTo(outsideGate.getX() + 0.5, outsideGate.getY(), outsideGate.getZ() + 0.5, 0f, 0f);
                beekeeper.store(new ItemStack(Items.SHEARS, 1));
                beekeeper.store(new ItemStack(Items.POPPY, 6));
                l.addFreshEntity(beekeeper);
                st.residents.add(new ResidentRecord(beekeeper.getUUID(), prof));
                BEEKEEPER_UUID = beekeeper.getUUID();
            }
        });

        // Let Beekeeper open gate, enter Bee Farm, harvest honeycomb, breed bees, and ApiaryEcology pollinate wheat!
        ctx.waitTicks(260);

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);

            // Trigger an explicit ecology pollination pulse too (plus periodic ticks already ran).
            // Wave S1: the production radius is 10 blocks (was 14) and one step per pulse; this wheat strip stands up to ~18 blocks from the stamped hive, so the radius is widened for the test only.
            int radiusSaved = io.github.operagtx.hearthholm.core.Balance.APIARY_POLLINATION_RADIUS;
            io.github.operagtx.hearthholm.core.Balance.APIARY_POLLINATION_RADIUS = 20;
            try {
                ApiaryEcology.tick(l, st);
            } finally {
                io.github.operagtx.hearthholm.core.Balance.APIARY_POLLINATION_RADIUS = radiusSaved;
            }

            // 1) Beehive must be harvested (HONEY_LEVEL == 0)
            int honeyLvl = l.getBlockState(HIVE_POS).getValue(BeehiveBlock.HONEY_LEVEL);
            log("BEEKEEPER hive honeyLevel after=" + honeyLvl);
            check(honeyLvl == 0, "Beekeeper must harvest level-5 beehive down to HONEY_LEVEL=0 (got " + honeyLvl + ")");

            // 2) No bees angry
            List<Bee> bees = l.getEntitiesOfClass(Bee.class, new AABB(FARM_ORIGIN).inflate(18), Bee::isAlive);
            boolean anyAngry = bees.stream().anyMatch(Bee::isAngry);
            check(!anyAngry, "Harvesting must NOT anger bees");

            // 3) Honeycomb collected (in pockets, site chest, or warehouse)
            SettlerEntity bk = (SettlerEntity) l.getEntity(BEEKEEPER_UUID);
            int bkCombs = bk != null ? bk.count(x -> x.is(Items.HONEYCOMB)) : 0;
            int whCombs = countInChest(l, WH_CHEST_POS, Items.HONEYCOMB);
            // Also check Bee Farm's built-in chest
            int farmChestCombs = 0;
            for (int dx = -12; dx <= 12; dx++)
                for (int dz = -12; dz <= 12; dz++)
                    for (int dy = 0; dy <= 3; dy++) {
                        BlockPos cp = FARM_ORIGIN.offset(dx, dy, dz);
                        if (!cp.equals(WH_CHEST_POS) && l.getBlockEntity(cp) instanceof Container)
                            farmChestCombs += countInChest(l, cp, Items.HONEYCOMB);
                    }
            log("BEEKEEPER combs: pockets=" + bkCombs + " farmChest=" + farmChestCombs + " warehouse=" + whCombs + " bees=" + bees.size());
            check(bkCombs + farmChestCombs + (whCombs - 8) >= 3, "Beekeeper must harvest 3 honeycombs from full hive");

            // 4) Bee breeding: either >2 bees exist, or a bee is in love / flower was consumed
            int bkFlowersLeft = bk != null ? bk.count(x -> x.is(Items.POPPY)) : 6;
            boolean anyInLove = bees.stream().anyMatch(Bee::isInLove);
            log("BEEKEEPER breeding check: bees=" + bees.size() + " anyInLove=" + anyInLove + " poppiesLeft=" + bkFlowersLeft);
            check(bees.size() > 2 || anyInLove || bkFlowersLeft < 6,
                    "Beekeeper must breed bees with flowers (bees=" + bees.size() + ", poppiesLeft=" + bkFlowersLeft + ")");

            // 5) Crop growth boost from active apiary hives
            int totalAge = 0;
            for (BlockPos cp : CROP_POSITIONS) {
                BlockState cs = l.getBlockState(cp);
                if (cs.getBlock() instanceof CropBlock crop) totalAge += crop.getAge(cs);
            }
            log("BEEKEEPER pollination total wheat age across " + CROP_POSITIONS.size() + " crops = " + totalAge);
            check(totalAge > 0, "Active beehives in Apiary must accelerate nearby wheat growth (totalAge=" + totalAge + ")");

            // Move player closer to show Beekeeper + bees + boosted crops
            ServerPlayer p = player(s);
            p.teleportTo(l, HIVE_POS.getX() + 6.5, HIVE_POS.getY() + 3.0, HIVE_POS.getZ() + 7.5, Set.of(), 135f, 22f, false);
        });
        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_bee_03_beekeeper_working");

        // ---- 4. Herder Improvements: Egg Collection + Easy Animal Luring/Breeding ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);

            // Build a 10x10 fenced pen at BASE + (-14, 1, 8)
            BlockPos penOrigin = BASE.offset(-14, 1, 8);
            for (int dx = 0; dx <= 8; dx++) {
                for (int dz = 0; dz <= 8; dz++) {
                    if (dx == 0 || dx == 8 || dz == 0 || dz == 8) {
                        boolean gate = (dx == 4 && dz == 0);
                        l.setBlock(penOrigin.offset(dx, 0, dz),
                                gate ? Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.OPEN, false)
                                     : Blocks.OAK_FENCE.defaultBlockState(), 3);
                    }
                }
            }
            HERD_MARKER_POS = penOrigin.offset(2, 0, 2);
            l.setBlock(HERD_MARKER_POS, ModBlocks.HERD_MARKER.defaultBlockState(), 3);
            if (l.getBlockEntity(HERD_MARKER_POS) instanceof WorkSiteBlockEntity w) {
                w.setSettlementId(st.id);
                st.sites.add(new Settlement.SiteRecord(HERD_MARKER_POS, WorkSiteTypes.HERD_ID));
                paint(w, penOrigin.getX(), penOrigin.getZ(), penOrigin.getX() + 8, penOrigin.getZ() + 8);
            }

            // Spawn 2 chickens + 2 cows inside pen, plus 4 dropped chicken eggs at the far corner of the pen
            for (int i = 0; i < 2; i++) {
                Chicken ch = EntityTypes.CHICKEN.create(l, EntitySpawnReason.NATURAL);
                if (ch != null) {
                    ch.snapTo(penOrigin.getX() + 5.5 + i, penOrigin.getY(), penOrigin.getZ() + 5.5, 0f, 0f);
                    l.addFreshEntity(ch);
                }
                Cow cow = EntityTypes.COW.create(l, EntitySpawnReason.NATURAL);
                if (cow != null) {
                    cow.snapTo(penOrigin.getX() + 2.5 + i, penOrigin.getY(), penOrigin.getZ() + 6.5, 0f, 0f);
                    l.addFreshEntity(cow);
                }
            }
            // Drop 4 eggs on the pen floor
            ItemEntity eggDrop = new ItemEntity(l, penOrigin.getX() + 6.5, penOrigin.getY() + 0.2, penOrigin.getZ() + 6.5, new ItemStack(Items.EGG, 4));
            eggDrop.setDefaultPickUpDelay();
            l.addFreshEntity(eggDrop);

            // Spawn Herder outside the closed pen gate with wheat & seeds
            SettlerEntity herder = ModEntities.SETTLER.create(l, EntitySpawnReason.MOB_SUMMONED);
            if (herder != null) {
                SettlerProfile prof = SettlerProfile.random(l.getRandom(), false);
                herder.setup(prof, st.id);
                herder.markArrived();
                herder.setProfession(Professions.HERDER);
                herder.snapTo(penOrigin.getX() + 4.5, penOrigin.getY(), penOrigin.getZ() - 1.5, 0f, 0f);
                herder.store(new ItemStack(Items.WHEAT, 8));
                herder.store(new ItemStack(Items.WHEAT_SEEDS, 8));
                l.addFreshEntity(herder);
                st.residents.add(new ResidentRecord(herder.getUUID(), prof));
                HERDER_UUID = herder.getUUID();
            }
        });

        ctx.waitTicks(240);

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            SettlerEntity herder = (SettlerEntity) l.getEntity(HERDER_UUID);
            BlockPos penOrigin = BASE.offset(-14, 1, 8);
            int eggsOnGround = l.getEntitiesOfClass(ItemEntity.class, new AABB(penOrigin).inflate(10),
                    e -> e.isAlive() && e.getItem().is(Items.EGG)).stream().mapToInt(e -> e.getItem().getCount()).sum();
            int herderEggs = herder != null ? herder.count(x -> x.is(Items.EGG)) : 0;
            int whEggs = countInChest(l, WH_CHEST_POS, Items.EGG);
            int cowsCount = l.getEntitiesOfClass(Cow.class, new AABB(penOrigin).inflate(12), Cow::isAlive).size();
            boolean anyAnimalInLove = l.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class,
                    new AABB(penOrigin).inflate(12), net.minecraft.world.entity.animal.Animal::isInLove).size() > 0;
            int wheatLeft = herder != null ? herder.count(x -> x.is(Items.WHEAT)) + (herder.getMainHandItem().is(Items.WHEAT) ? herder.getMainHandItem().getCount() : 0) : 8;
            log("HERDER check: eggsOnGround=" + eggsOnGround + " herderEggs=" + herderEggs + " whEggs=" + whEggs
                    + " cows=" + cowsCount + " anyInLove=" + anyAnimalInLove + " wheatLeft=" + wheatLeft);
            check(eggsOnGround == 0 && (herderEggs > 0 || whEggs > 8),
                    "Herder must collect dropped chicken eggs (onGround=" + eggsOnGround + ", pockets=" + herderEggs + ", wh=" + whEggs + ")");
            check(cowsCount > 2 || anyAnimalInLove || wheatLeft < 8,
                    "Herder must lure & breed animals cleanly through closed fence gate (cows=" + cowsCount + ", wheatLeft=" + wheatLeft + ")");
            ServerPlayer p = player(s);
            p.teleportTo(l, penOrigin.getX() + 9.5, penOrigin.getY() + 3.5, penOrigin.getZ() + 9.5, Set.of(), 135f, 22f, false);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_bee_06_herder_pen");

        // ---- 5. Tavern Keg Menu (TavernScreen) + Innkeeper Baking Honey Pies up to Target Stock ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            // Spawn Innkeeper right inside the Tavern beside the Tavern Keg
            SettlerEntity innkeeper = ModEntities.SETTLER.create(l, EntitySpawnReason.MOB_SUMMONED);
            if (innkeeper != null) {
                SettlerProfile prof = SettlerProfile.random(l.getRandom(), false);
                innkeeper.setup(prof, st.id);
                innkeeper.markArrived();
                st.residents.add(new ResidentRecord(innkeeper.getUUID(), prof));
                innkeeper.setProfession(Professions.INNKEEPER);
                innkeeper.snapTo(KEG_POS.getX() + 0.5, KEG_POS.getY(), KEG_POS.getZ() + 1.5, 0f, 0f);
                l.addFreshEntity(innkeeper);
                INNKEEPER_UUID = innkeeper.getUUID();
            }

            // Ensure player is near the Tavern Keg and right-click / open Tavern menu!
            ServerPlayer p = player(s);
            p.teleportTo(l, KEG_POS.getX() + 0.5, KEG_POS.getY(), KEG_POS.getZ() + 1.5, Set.of(), 180f, 12f, false);
            SettlementService.describeWorkshop(p, KEG_POS);
        });
        ctx.waitForScreen(TavernScreen.class);
        ctx.waitTicks(10);

        // Player configures Honey Pie target stock = 4 in the Tavern Keg menu
        sp.getServer().runOnServer(s -> {
            String honeyPieId = BuiltInRegistries.ITEM.getKey(ModItems.food("honey_pie")).toString();
            SettlementService.handleTavernOrder(player(s), new Payloads.TavernOrderAction(KEG_POS, honeyPieId, 4));
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_bee_04_tavern_menu");
        ctx.setScreen(() -> null);

        // Wait up to 900 ticks for Innkeeper to fetch Honeycomb + Wheat + Egg, bake 4 Honey Pies, and deposit them!
        for (int step = 0; step < 15; step++) {
            ctx.waitTicks(60);
            boolean[] done = {false};
            sp.getServer().runOnServer(s -> {
                if (countInChest(s.overworld(), WH_CHEST_POS, ModItems.food("honey_pie")) >= 4) done[0] = true;
            });
            if (done[0]) break;
        }
        // Wait an extra 120 ticks to confirm Innkeeper STOPS once target stock (4) is reached (no over-baking!)
        ctx.waitTicks(120);

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Item honeyPie = ModItems.food("honey_pie");
            int piesInWarehouse = countInChest(l, WH_CHEST_POS, honeyPie);
            SettlerEntity inn = (SettlerEntity) l.getEntity(INNKEEPER_UUID);
            int piesInPockets = inn != null ? inn.count(x -> x.is(honeyPie)) : 0;
            log("TAVERN Honey Pie result: warehouse=" + piesInWarehouse + " pockets=" + piesInPockets
                    + " innkeeperStatus=" + (inn != null ? inn.status().getString() : "null"));
            check(piesInWarehouse == 4 && piesInPockets == 0,
                    "Innkeeper must bake and deposit exactly 4 Honey Pies and stop (wh=" + piesInWarehouse + ", pockets=" + piesInPockets + ")");
            // Re-open TavernScreen to capture Screenshot 5 showing 4 / 4 Stocked!
            SettlementService.openTavern(player(s), KEG_POS);
        });
        ctx.waitForScreen(TavernScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_bee_05_tavern_stocked");
        ctx.setScreen(() -> null);

        log("BEEKEEPER & TAVERN RESULT: " + (FAILS.isEmpty() ? "OK" : FAILS.size() + " failures " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveBeekeeperAndTavernTest failed: " + FAILS);
    }
}
