package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.item.shard.ShardSwordItem;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.jobs.CombatGear;
import io.github.operagtx.hearthholm.entity.ashborn.AshRaiderEntity;
import io.github.operagtx.hearthholm.item.shard.ShardArmorAbilities;
import io.github.operagtx.hearthholm.item.shard.ShardGear;
import io.github.operagtx.hearthholm.item.shard.ShardToolAbilities;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave G1 Client GameTest:
 * Recipes, recipe_book.json & lang; tool/armor stats; pickaxe 3x3 + ore sense + safe block entities;
 * axe natural tree felling vs log wall; shovel 3x3 & 3x1 paths; hoe 3x3 tilling & mature crop replant;
 * sword Ashborn bonus damage, heal & forward dash; armor night vision, fire/fall reduction, path/snow speed,
 * full-set fire resistance & ash wave; miner & guard selecting shard gear over diamond.
 */
final class WaveG1Test {
    private static final List<String> FAILS = new ArrayList<>();
    private static final List<String> ALL_IDS = List.of(
            "steel_rod", "shard_pickaxe", "shard_axe", "shard_shovel", "shard_hoe",
            "shard_sword", "shard_helmet", "shard_chestplate", "shard_leggings", "shard_boots"
    );

    private WaveG1Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("G1 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static JsonObject lang(String code) {
        try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/lang/" + code + ".json")) {
            return in == null ? null : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonArray recipeBook() {
        try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/recipe_book.json")) {
            return in == null ? null : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int waited = 0; waited <= maxTicks; waited += 10) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return waited;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static void setSurvival(ServerPlayer p) {
        p.setGameMode(GameType.SURVIVAL);
        p.getAbilities().mayfly = false;
        p.getAbilities().flying = false;
        p.onUpdateAbilities();
    }

    private static void tp(ServerPlayer p, ServerLevel sl, double x, double y, double z, float yaw, float pitch) {
        p.teleportTo(sl, x, y, z, Set.of(), yaw, pitch, false);
    }

    private static void aim(ServerPlayer p, ServerLevel sl, double camX, double camY, double camZ, double tx, double ty, double tz) {
        double dx = tx - camX, dz = tz - camZ, dy = ty - (camY + 1.62);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
        p.teleportTo(sl, camX, camY, camZ, Set.of(), yaw, pitch, false);
    }

    private static void shot(ClientGameTestContext ctx, TestSingleplayerContext sp, String name, boolean hideGui) {
        if (hideGui) ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(8);
        ctx.takeScreenshot(name);
        if (hideGui) ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    private static SettlerEntity spawnResident(ServerLevel sl, Settlement st, int nameIdx, Profession prof, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(nameIdx, false, Appearance.PRESETS.get(0).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void putWarehouse(ServerLevel sl, Settlement st, ItemStack... stacks) {
        List<Container> boxes = Storage.resolve(sl, st.storagePositions());
        if (boxes.isEmpty()) throw new AssertionError("no warehouse chest");
        Container c = boxes.get(0);
        for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, ItemStack.EMPTY);
        for (int i = 0; i < stacks.length; i++) c.setItem(i, stacks[i]);
        c.setChanged();
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("G1 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        ctx.waitTicks(40);
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("difficulty normal");
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("gamerule fall_damage true");

        testRecipesStatsLang(sp);
        testItemsShowcase(ctx, sp);
        testPickaxe(ctx, sp);
        testAxe(ctx, sp);
        testShovelAndHoe(sp);
        testSword(ctx, sp);
        testArmor(ctx, sp);
        testSettlers(ctx, sp);

        log("G1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveG1Test failed: " + FAILS);
    }

    private static void testRecipesStatsLang(TestSingleplayerContext sp) {
        sp.getServer().runOnServer(server -> {
            Set<Identifier> recipeIds = new HashSet<>();
            for (var h : server.getRecipeManager().getRecipes()) {
                recipeIds.add(h.id().identifier());
            }
            for (String id : ALL_IDS) {
                check(recipeIds.contains(Hearthholm.id(id)), "recipe exists in RecipeManager: " + id);
            }

            JsonArray book = recipeBook();
            check(book != null, "recipe_book.json loaded");
            if (book != null) {
                Set<String> bookIds = new HashSet<>();
                for (JsonElement el : book) {
                    if (el.isJsonObject() && el.getAsJsonObject().has("id")) {
                        bookIds.add(el.getAsJsonObject().get("id").getAsString());
                    }
                }
                for (String id : ALL_IDS) {
                    check(bookIds.contains(id), "recipe_book.json contains " + id);
                }
            }

            JsonObject en = lang("en_us");
            JsonObject ru = lang("ru_ru");
            check(en != null && ru != null, "lang files loaded");
            if (en != null && ru != null) {
                for (String id : ALL_IDS) {
                    String k = "item.hearthholm." + id;
                    check(en.has(k) && ru.has(k), "lang key present EN+RU: " + k);
                    if (!id.equals("steel_rod")) {
                        String dk = k + ".desc";
                        check(en.has(dk) && ru.has(dk), "desc key present EN+RU: " + dk);
                    }
                }
            }

            // Stats check
            ItemStack pick = new ItemStack(ModItems.SHARD_PICKAXE);
            check(pick.getMaxDamage() == 1800, "pickaxe durability == 1800 (got " + pick.getMaxDamage() + ")");
            check(pick.getDestroySpeed(Blocks.STONE.defaultBlockState()) == 8.5f,
                    "pickaxe speed == 8.5 (got " + pick.getDestroySpeed(Blocks.STONE.defaultBlockState()) + ")");
            check(pick.getRarity() == Rarity.RARE, "pickaxe rarity RARE");
            check(pick.isValidRepairItem(new ItemStack(ModItems.RIFT_SHARD)), "pickaxe repaired by rift_shard");
            check(new ItemStack(ModItems.SHARD_SWORD).getMaxDamage() == 1800, "sword durability == 1800");
            check(new ItemStack(ModItems.SHARD_AXE).getMaxDamage() == 1800, "axe durability == 1800");
            check(new ItemStack(ModItems.SHARD_SHOVEL).getMaxDamage() == 1800, "shovel durability == 1800");
            check(new ItemStack(ModItems.SHARD_HOE).getMaxDamage() == 1800, "hoe durability == 1800");

            checkArmorStats(ModItems.SHARD_HELMET, 3.0, 2.5, 385, "helmet");
            checkArmorStats(ModItems.SHARD_CHESTPLATE, 8.0, 2.5, 560, "chestplate");
            checkArmorStats(ModItems.SHARD_LEGGINGS, 6.0, 2.5, 525, "leggings");
            checkArmorStats(ModItems.SHARD_BOOTS, 3.0, 2.5, 455, "boots");
        });
    }

    private static void checkArmorStats(Item item, double def, double tough, int dur, String label) {
        ItemStack st = new ItemStack(item);
        check(st.getRarity() == Rarity.RARE, label + " rarity RARE");
        check(st.getMaxDamage() == dur, label + " durability " + dur + " (got " + st.getMaxDamage() + ")");
        ItemAttributeModifiers mods = st.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double a = 0, t = 0;
        for (var e : mods.modifiers()) {
            if (e.attribute().equals(Attributes.ARMOR)) a += e.modifier().amount();
            if (e.attribute().equals(Attributes.ARMOR_TOUGHNESS)) t += e.modifier().amount();
        }
        check(Math.abs(a - def) < 0.01, label + " armor == " + def + " (got " + a + ")");
        check(Math.abs(t - tough) < 0.01, label + " toughness == " + tough + " (got " + t + ")");
        var eq = st.get(DataComponents.EQUIPPABLE);
        check(eq != null && eq.assetId().isPresent() && eq.assetId().get().equals(ShardGear.SHARD_ASSET),
                label + " equipment asset == hearthholm:shard");
    }

    private static void testItemsShowcase(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        List<GlowItemFrame> frames = new ArrayList<>();
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            BlockPos wallBase = O.offset(32, 0, -10);
            for (int dx = -2; dx <= 6; dx++) {
                for (int dz = -6; dz <= 1; dz++) {
                    sl.setBlock(wallBase.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                    for (int dy = 0; dy <= 5; dy++) {
                        sl.setBlock(wallBase.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            for (int dx = 0; dx <= 6; dx++) {
                for (int dy = 0; dy <= 3; dy++) {
                    sl.setBlock(wallBase.offset(dx, dy, 0), Blocks.STONE_BRICKS.defaultBlockState(), 3);
                }
            }
            Item[] items = {
                    ModItems.STEEL_ROD, ModItems.SHARD_PICKAXE, ModItems.SHARD_AXE, ModItems.SHARD_SHOVEL, ModItems.SHARD_HOE,
                    ModItems.SHARD_SWORD, ModItems.SHARD_HELMET, ModItems.SHARD_CHESTPLATE, ModItems.SHARD_LEGGINGS, ModItems.SHARD_BOOTS
            };
            for (int i = 0; i < items.length; i++) {
                int col = 1 + (i % 5);
                int row = 2 - (i / 5);
                BlockPos fp = wallBase.offset(col, row, -1);
                GlowItemFrame f = new GlowItemFrame(sl, fp, Direction.NORTH);
                f.setItem(new ItemStack(items[i]), false);
                sl.addFreshEntity(f);
                frames.add(f);
            }
            aim(p, sl, wallBase.getX() + 3.5, wallBase.getY() + 1.0, wallBase.getZ() - 4.4,
                    wallBase.getX() + 3.5, wallBase.getY() + 1.9, wallBase.getZ() + 0.0);
        });
        shot(ctx, sp, "hh_g1_01_items", true);
        sp.getServer().runOnServer(server -> frames.forEach(Entity::discard));
    }

    private static void testPickaxe(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        BlockPos wallOrigin = O.offset(48, 0, -10);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            setSurvival(p);
            // Build 5x5 stone wall at z=0, clear front area z=-5..-1
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -1; dy <= 4; dy++) {
                    for (int dz = -5; dz <= 2; dz++) {
                        sl.setBlock(wallOrigin.offset(dx, dy, dz),
                                dy == -1 ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 2; dy++) {
                    sl.setBlock(wallOrigin.offset(dx, dy, 0), Blocks.STONE.defaultBlockState(), 3);
                    sl.setBlock(wallOrigin.offset(dx, dy, 1), Blocks.DEEPSLATE.defaultBlockState(), 3);
                }
            }
            // Place a Chest (block entity) at top-left of 3x3 and Palisade (settlement block) at bottom-right
            BlockPos chestPos = wallOrigin.offset(-1, 2, 0);
            sl.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            if (sl.getBlockEntity(chestPos) instanceof Container c) c.setItem(0, new ItemStack(Items.APPLE, 3));
            BlockPos palisadePos = wallOrigin.offset(1, 0, 0);
            sl.setBlock(palisadePos, ModBlocks.PALISADE.defaultBlockState(), 3);

            // Ore blocks nearby for Ore Sense test
            sl.setBlock(wallOrigin.offset(0, 3, 2), Blocks.IRON_ORE.defaultBlockState(), 3);
            sl.setBlock(wallOrigin.offset(1, 3, 2), Blocks.DIAMOND_ORE.defaultBlockState(), 3);

            ItemStack pick = new ItemStack(ModItems.SHARD_PICKAXE);
            p.setItemInHand(InteractionHand.MAIN_HAND, pick);
            tp(p, sl, wallOrigin.getX() + 0.5, wallOrigin.getY(), wallOrigin.getZ() - 2.2, 0f, 0f);
            p.setShiftKeyDown(false);   // G1.3: the drill digs 3x3 standing, one block while sneaking

            BlockPos center = wallOrigin.offset(0, 1, 0);
            io.github.operagtx.hearthholm.platform.HhEvents.invokeAttackBlock(p, sl, InteractionHand.MAIN_HAND, center, Direction.NORTH);
            p.gameMode.destroyBlock(center);

            int brokenStone = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos bp = wallOrigin.offset(dx, dy, 0);
                    if (sl.getBlockState(bp).isAir()) brokenStone++;
                }
            }
            check(brokenStone == 7, "pickaxe 3x3 while standing broke 7 stone blocks (got " + brokenStone + ")");
            check(sl.getBlockState(chestPos).is(Blocks.CHEST), "pickaxe 3x3 kept chest untouched");
            check(sl.getBlockEntity(chestPos) instanceof Container c && c.getItem(0).is(Items.APPLE), "chest contents preserved");
            check(sl.getBlockState(palisadePos).is(ModBlocks.PALISADE), "pickaxe 3x3 kept settlement palisade untouched");
            check(p.getMainHandItem().getDamageValue() == 7,
                    "pickaxe took 7 durability (got " + p.getMainHandItem().getDamageValue() + ")");

            // Sneaking breaks only 1 block
            p.setShiftKeyDown(true);
            BlockPos single = wallOrigin.offset(0, 1, 1);
            int beforeDmg = p.getMainHandItem().getDamageValue();
            io.github.operagtx.hearthholm.platform.HhEvents.invokeAttackBlock(p, sl, InteractionHand.MAIN_HAND, single, Direction.NORTH);
            p.gameMode.destroyBlock(single);
            check(sl.getBlockState(single).isAir(), "sneaking pickaxe broke single center block");
            check(sl.getBlockState(wallOrigin.offset(1, 1, 1)).is(Blocks.DEEPSLATE), "sneaking pickaxe did NOT break 3x3 neighbor");
            check(p.getMainHandItem().getDamageValue() == beforeDmg + 1, "sneaking pickaxe took 1 durability");

            // Ore sense: mine stone until 10% roll triggers (up to 120 breaks)
            BlockPos senseStone = wallOrigin.offset(0, 0, 2);
            for (int i = 0; i < 120 && !ShardToolAbilities.isOreSenseOnCooldown(p); i++) {
                sl.setBlock(senseStone, Blocks.STONE.defaultBlockState(), 3);
                p.gameMode.destroyBlock(senseStone);
            }
            check(ShardToolAbilities.isOreSenseOnCooldown(p), "Ore Sense triggered and entered 10s cooldown");
            check(ShardToolAbilities.activeOreSenseCount(p) >= 2, "Ore Sense detected nearby ores");

            // Frame screenshot of the 3x3 hole with chest inside
            p.setShiftKeyDown(false);
            aim(p, sl, wallOrigin.getX() + 0.5, wallOrigin.getY() + 0.7, wallOrigin.getZ() - 4.2,
                    wallOrigin.getX() + 0.5, wallOrigin.getY() + 1.2, wallOrigin.getZ() + 0.5);
        });
        shot(ctx, sp, "hh_g1_03_pickaxe_3x3", true);
    }

    private static void testAxe(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        BlockPos area = O.offset(62, 0, -10);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            setSurvival(p);
            for (int dx = -4; dx <= 10; dx++) {
                for (int dz = -4; dz <= 6; dz++) {
                    sl.setBlock(area.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                    for (int dy = 0; dy <= 10; dy++) {
                        sl.setBlock(area.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            // 1. Natural tree at area (logs + persistent=false leaves)
            for (int dy = 0; dy < 5; dy++) sl.setBlock(area.offset(0, dy, 0), Blocks.OAK_LOG.defaultBlockState(), 3);
            BlockState natLeaf = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = 3; dy <= 5; dy++) {
                        BlockPos lp = area.offset(dx, dy, dz);
                        if (sl.getBlockState(lp).isAir()) sl.setBlock(lp, natLeaf, 3);
                    }
                }
            }
            // 2. Log wall / house frame at area + (6,0,0) with NO natural leaves (only persistent leaves on one spot to be strict)
            for (int dx = 6; dx <= 9; dx++) {
                for (int dy = 0; dy <= 3; dy++) {
                    sl.setBlock(area.offset(dx, dy, 0), Blocks.OAK_LOG.defaultBlockState(), 3);
                }
            }
            sl.setBlock(area.offset(7, 3, 1), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), 3);

            ItemStack axe = new ItemStack(ModItems.SHARD_AXE);
            p.setItemInHand(InteractionHand.MAIN_HAND, axe);
            p.setShiftKeyDown(false);
            tp(p, sl, area.getX() + 6.5, area.getY(), area.getZ() - 2.0, 0f, 0f);

            // Chop bottom of log wall -> only 1 log breaks
            p.gameMode.destroyBlock(area.offset(6, 0, 0));
            check(sl.getBlockState(area.offset(6, 0, 0)).isAir(), "log wall base broke");
            check(sl.getBlockState(area.offset(6, 1, 0)).is(Blocks.OAK_LOG), "log wall above stayed intact");
            check(sl.getBlockState(area.offset(7, 0, 0)).is(Blocks.OAK_LOG), "log wall neighbor stayed intact");

            // Chop base of natural tree -> all 5 logs fell
            int dmgBefore = p.getMainHandItem().getDamageValue();
            p.gameMode.destroyBlock(area);
            int remainingLogs = 0;
            for (int dy = 0; dy < 5; dy++) if (sl.getBlockState(area.offset(0, dy, 0)).is(Blocks.OAK_LOG)) remainingLogs++;
            check(remainingLogs == 0, "natural tree completely felled (remaining=" + remainingLogs + ")");
            check(p.getMainHandItem().getDamageValue() == dmgBefore + 5,
                    "axe took 5 durability for 5 logs (got " + (p.getMainHandItem().getDamageValue() - dmgBefore) + ")");
            int droppedLogs = sl.getEntitiesOfClass(ItemEntity.class, new AABB(area).inflate(4, 6, 4),
                    e -> e.getItem().is(Items.OAK_LOG)).stream().mapToInt(e -> e.getItem().getCount()).sum();
            check(droppedLogs == 5, "5 oak logs dropped where tree stood (got " + droppedLogs + ")");

            // Sneaking on small natural tree breaks only 1 log
            BlockPos sneakTree = area.offset(-2, 0, 2);
            sl.setBlock(sneakTree, Blocks.OAK_LOG.defaultBlockState(), 3);
            sl.setBlock(sneakTree.above(), Blocks.OAK_LOG.defaultBlockState(), 3);
            sl.setBlock(sneakTree.above(2), natLeaf, 3);
            sl.setBlock(sneakTree.above().north(), natLeaf, 3);
            sl.setBlock(sneakTree.above().south(), natLeaf, 3);
            p.setShiftKeyDown(true);
            p.gameMode.destroyBlock(sneakTree);
            check(sl.getBlockState(sneakTree.above()).is(Blocks.OAK_LOG), "sneaking with shard axe does not fell tree");
            p.setShiftKeyDown(false);

            aim(p, sl, area.getX() + 4.0, area.getY() + 1.5, area.getZ() - 6.5,
                    area.getX() + 4.0, area.getY() + 1.2, area.getZ() + 0.5);
        });
        shot(ctx, sp, "hh_g1_04_felled_tree", true);
    }

    private static void testShovelAndHoe(TestSingleplayerContext sp) {
        BlockPos area = O.offset(48, 0, 10);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            setSurvival(p);
            for (int dx = -4; dx <= 10; dx++) {
                for (int dz = -4; dz <= 6; dz++) {
                    sl.setBlock(area.offset(dx, -1, dz), Blocks.DIRT.defaultBlockState(), 3);
                    sl.setBlock(area.offset(dx, 0, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
            // Shovel 3x3 dirt while sneaking
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    sl.setBlock(area.offset(dx, 0, dz), Blocks.DIRT.defaultBlockState(), 3);
                }
            }
            ItemStack shovel = new ItemStack(ModItems.SHARD_SHOVEL);
            p.setItemInHand(InteractionHand.MAIN_HAND, shovel);
            tp(p, sl, area.getX() + 0.5, area.getY() + 1.0, area.getZ() + 0.5, 0f, 80f);
            p.setShiftKeyDown(true);
            io.github.operagtx.hearthholm.platform.HhEvents.invokeAttackBlock(p, sl, InteractionHand.MAIN_HAND, area, Direction.UP);
            p.gameMode.destroyBlock(area);
            int airCount = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (sl.getBlockState(area.offset(dx, 0, dz)).isAir()) airCount++;
                }
            }
            check(airCount == 9, "shovel 3x3 broke all 9 dirt blocks (got " + airCount + ")");
            p.setShiftKeyDown(false);

            // Shovel 3x1 path across view direction (player facing SOUTH -> across is EAST/WEST)
            BlockPos pathCenter = area.offset(4, -1, 0);
            for (int dx = -1; dx <= 1; dx++) {
                sl.setBlock(pathCenter.offset(dx, 0, 0), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            }
            tp(p, sl, pathCenter.getX() + 0.5, pathCenter.getY() + 1.0, pathCenter.getZ() - 1.5, 0f, 35f);
            int dmgBefore = p.getMainHandItem().getDamageValue();
            InteractionResult pathRes = p.getMainHandItem().useOn(new UseOnContext(sl, p, InteractionHand.MAIN_HAND,
                    p.getMainHandItem(), new BlockHitResult(Vec3.atCenterOf(pathCenter), Direction.UP, pathCenter, false)));
            check(pathRes.consumesAction(), "shovel path useOn succeeded");
            int pathBlocks = 0;
            for (int dx = -1; dx <= 1; dx++) {
                if (sl.getBlockState(pathCenter.offset(dx, 0, 0)).is(Blocks.DIRT_PATH)) pathBlocks++;
            }
            check(pathBlocks == 3, "shovel created 3x1 dirt_path across view (got " + pathBlocks + ")");
            check(p.getMainHandItem().getDamageValue() == dmgBefore + 3, "shovel path cost 3 durability");

            // Hoe 3x3 tilling
            BlockPos hoeCenter = area.offset(8, -1, 0);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    sl.setBlock(hoeCenter.offset(dx, 0, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                    sl.setBlock(hoeCenter.offset(dx, 1, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.SHARD_HOE));
            tp(p, sl, hoeCenter.getX() + 0.5, hoeCenter.getY() + 1.0, hoeCenter.getZ() - 2.0, 0f, 35f);
            InteractionResult tillRes = p.getMainHandItem().useOn(new UseOnContext(sl, p, InteractionHand.MAIN_HAND,
                    p.getMainHandItem(), new BlockHitResult(Vec3.atCenterOf(hoeCenter), Direction.UP, hoeCenter, false)));
            check(tillRes.consumesAction(), "hoe 3x3 till useOn succeeded");
            int farmland = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (sl.getBlockState(hoeCenter.offset(dx, 0, dz)).is(Blocks.FARMLAND)) farmland++;
                }
            }
            check(farmland == 9, "hoe tilled 3x3 farmland (got " + farmland + ")");

            // Hoe left-click harvest + replant mature wheat
            BlockPos cropPos = hoeCenter.above();
            sl.setBlock(cropPos, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 3);
            int hoeDmgBefore = p.getMainHandItem().getDamageValue();
            InteractionResult harvestRes = io.github.operagtx.hearthholm.platform.HhEvents.invokeAttackBlock(
                    p, sl, InteractionHand.MAIN_HAND, cropPos, Direction.UP);
            check(harvestRes == InteractionResult.SUCCESS, "hoe left-click mature crop returned SUCCESS");
            BlockState afterCrop = sl.getBlockState(cropPos);
            check(afterCrop.is(Blocks.WHEAT) && afterCrop.getValue(CropBlock.AGE) == 0,
                    "hoe replanted wheat at age 0 (got " + afterCrop + ")");
            int wheatDrops = sl.getEntitiesOfClass(ItemEntity.class, new AABB(cropPos).inflate(2),
                    e -> e.getItem().is(Items.WHEAT)).stream().mapToInt(e -> e.getItem().getCount()).sum();
            check(wheatDrops >= 1, "mature wheat harvest dropped wheat item (got " + wheatDrops + ")");
            check(p.getMainHandItem().getDamageValue() == hoeDmgBefore + 1, "hoe replant cost 1 durability");
        });
    }

    private static void testSword(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        BlockPos arena = O.offset(62, 0, 10);
        final UUID[] ashIds = new UUID[4];
        final UUID[] guardId = new UUID[1];
        final float[] dmgResults = new float[4]; // 0: player diamond, 1: player shard, 2: guard diamond, 3: guard shard

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            setSurvival(p);
            for (int dx = -4; dx <= 14; dx++) {
                for (int dz = -4; dz <= 14; dz++) {
                    sl.setBlock(arena.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 3);
                    for (int dy = 0; dy <= 4; dy++) sl.setBlock(arena.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
            for (int i = 0; i < 4; i++) {
                AshRaiderEntity r = ModEntities.ASH_RAIDER.create(sl, EntitySpawnReason.COMMAND);
                r.snapTo(arena.getX() + 0.5 + i * 2.5, arena.getY(), arena.getZ() + 2.0, 0f, 0f);
                r.setNoAi(true);
                r.setHealth(r.getMaxHealth());
                sl.addFreshEntity(r);
                ashIds[i] = r.getUUID();
            }
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            tp(p, sl, arena.getX() + 0.5, arena.getY(), arena.getZ(), 0f, 0f);

            SettlerEntity guard = spawnResident(sl, town(server), 3, Professions.GUARD, arena.offset(5, 0, 0));
            guard.setNoAi(true);
            guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
            guardId[0] = guard.getUUID();
        });
        // Wait 20 ticks so player attack cooldown & equipment attributes reach full strength
        ctx.waitTicks(20);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            AshRaiderEntity r1 = (AshRaiderEntity) sl.getEntity(ashIds[0]);
            float hpBefore1 = r1.getHealth();
            p.attack(r1);
            dmgResults[0] = hpBefore1 - r1.getHealth();

            SettlerEntity guard = (SettlerEntity) sl.getEntity(guardId[0]);
            AshRaiderEntity r3 = (AshRaiderEntity) sl.getEntity(ashIds[2]);
            float gh1 = r3.getHealth();
            guard.doHurtTarget(sl, r3);
            dmgResults[2] = gh1 - r3.getHealth();

            // Swap to Shard Sword on both player and guard, wait 20 ticks for attributes & attack bar
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.SHARD_SWORD));
            p.setHealth(12.0f);
            tp(p, sl, arena.getX() + 3.0, arena.getY(), arena.getZ(), 0f, 0f);
            guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.SHARD_SWORD));
        });
        ctx.waitTicks(20);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            AshRaiderEntity r2 = (AshRaiderEntity) sl.getEntity(ashIds[1]);
            float hpBefore2 = r2.getHealth();
            p.attack(r2);
            dmgResults[1] = hpBefore2 - r2.getHealth();

            SettlerEntity guard = (SettlerEntity) sl.getEntity(guardId[0]);
            AshRaiderEntity r4 = (AshRaiderEntity) sl.getEntity(ashIds[3]);
            float gh2 = r4.getHealth();
            guard.doHurtTarget(sl, r4);
            dmgResults[3] = gh2 - r4.getHealth();

            check(dmgResults[1] > dmgResults[0] + 1.5f,
                    "shard sword deals much more damage to Ashborn than diamond (" + dmgResults[1] + " vs " + dmgResults[0] + ")");
            check(p.getHealth() >= 13.9f, "shard sword heals player +2 HP on Ashborn hit (got " + p.getHealth() + ")");
            check(dmgResults[3] > dmgResults[2] + 1.5f,
                    "settler with shard sword deals more damage to Ashborn (" + dmgResults[3] + " vs " + dmgResults[2] + ")");

            town(server).removeResident(guard.getUUID());
            guard.discard();
            for (UUID id : ashIds) {
                Entity e = sl.getEntity(id);
                if (e != null) e.discard();
            }
            tp(p, sl, arena.getX() + 0.5, arena.getY(), arena.getZ() + 0.5, 0f, 0f);
            p.setDeltaMovement(Vec3.ZERO);
        });
        ctx.waitTicks(3);

        // Dash test (player facing SOUTH = +Z)
        final double[] dashStartZ = {0};
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            dashStartZ[0] = p.getZ();
            InteractionResult res = p.getMainHandItem().use(sl, p, InteractionHand.MAIN_HAND);
            check(res.consumesAction(), "shard sword dash use() consumed action");
            check(p.getCooldowns().isOnCooldown(p.getMainHandItem()), "shard sword entered dash cooldown");
        });
        ctx.waitTicks(20);
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            double dist = p.getZ() - dashStartZ[0];
            check(dist >= 4.0, "shard sword dash moved >= 4 blocks forward (got " + String.format("%.2f", dist) + ")");

            // Wall block test: dash must NOT pass through a 2-high stone wall
            ServerLevel sl = server.overworld();
            BlockPos wall = arena.offset(8, 0, 4);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = 0; dy <= 2; dy++) {
                    sl.setBlock(wall.offset(dx, dy, 0), Blocks.STONE.defaultBlockState(), 3);
                }
            }
            p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(p.getMainHandItem()));
            tp(p, sl, wall.getX() + 0.5, wall.getY(), wall.getZ() - 1.5, 0f, 0f);
            p.setDeltaMovement(Vec3.ZERO);
        });
        ctx.waitTicks(3);
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            p.getMainHandItem().use((ServerLevel) p.level(), p, InteractionHand.MAIN_HAND);
        });
        ctx.waitTicks(15);
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            check(p.getZ() < arena.getZ() + 4.2, "shard sword dash did not pass through solid wall (z=" + p.getZ() + ")");
        });
    }

    private static void testArmor(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        BlockPos cave = new BlockPos(O.getX() + 48, -40, O.getZ() + 28);
        BlockPos pad = O.offset(48, 0, 28);

        // 1. Helmet Night Vision underground (Y < 50, sky light 0)
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            setSurvival(p);
            p.removeAllEffects();
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.SHARD_HELMET));
            p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);

            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = -1; dy <= 3; dy++) {
                        boolean shell = Math.abs(dx) == 2 || Math.abs(dz) == 2 || dy == -1 || dy == 3;
                        sl.setBlock(cave.offset(dx, dy, dz), shell ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            tp(p, sl, cave.getX() + 0.5, cave.getY(), cave.getZ() + 0.5, 0f, 0f);
        });
        ctx.waitTicks(15);
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            check(p.hasEffect(MobEffects.NIGHT_VISION), "shard helmet grants Night Vision underground");
        });

        // 2. Chestplate fire reduction (without full set!), Boots fall reduction, Leggings speed on dirt_path & snow
        final float[] dmgCompare = new float[4]; // 0: fireDiamond, 1: fireShard, 2: fallDiamond, 3: fallShard
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            p.removeAllEffects();
            p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);

            for (int dx = -6; dx <= 8; dx++) {
                for (int dz = -6; dz <= 8; dz++) {
                    sl.setBlock(pad.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 3);
                    for (int dy = 0; dy <= 4; dy++) sl.setBlock(pad.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
            tp(p, sl, pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5, 0f, 0f);

            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            p.setHealth(20f);
            p.hurtServer(sl, sl.damageSources().inFire(), 10.0f);
            dmgCompare[0] = 20f - p.getHealth();
        });
        ctx.waitTicks(24);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(ModItems.SHARD_CHESTPLATE));
            p.setHealth(20f);
            p.hurtServer(sl, sl.damageSources().inFire(), 10.0f);
            dmgCompare[1] = 20f - p.getHealth();
            check(dmgCompare[0] > 0.5f && dmgCompare[1] < dmgCompare[0] * 0.72f,
                    "shard chestplate reduces fire damage ~40% (" + dmgCompare[1] + " vs " + dmgCompare[0] + ")");
        });
        ctx.waitTicks(24);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
            p.setHealth(20f);
            p.hurtServer(sl, sl.damageSources().fall(), 10.0f);
            dmgCompare[2] = 20f - p.getHealth();
        });
        ctx.waitTicks(24);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            p.setItemSlot(EquipmentSlot.FEET, new ItemStack(ModItems.SHARD_BOOTS));
            p.setHealth(20f);
            p.hurtServer(sl, sl.damageSources().fall(), 10.0f);
            dmgCompare[3] = 20f - p.getHealth();
            check(dmgCompare[2] > 0.5f && dmgCompare[3] < dmgCompare[2] * 0.65f,
                    "shard boots reduce fall damage ~50% (" + dmgCompare[3] + " vs " + dmgCompare[2] + ")");

            // Leggings speed on dirt_path vs snow vs stone (off to the side at x-5 so the screenshot pad stays clean)
            p.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(ModItems.SHARD_LEGGINGS));
            sl.setBlock(pad.offset(-5, -1, -4), Blocks.DIRT_PATH.defaultBlockState(), 3);
            sl.setBlock(pad.offset(-3, 0, -4), Blocks.SNOW.defaultBlockState(), 3);
            tp(p, sl, pad.getX() - 4.5, pad.getY() - 0.0625, pad.getZ() - 3.5, 0f, 0f);
            ShardArmorAbilities.tickArmorBuffs(p);
            check(p.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(ShardArmorAbilities.LEGGINGS_SPEED_ID),
                    "leggings add speed modifier on dirt_path");

            tp(p, sl, pad.getX() - 2.5, pad.getY() + 0.125, pad.getZ() - 3.5, 0f, 0f);
            ShardArmorAbilities.tickArmorBuffs(p);
            check(p.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(ShardArmorAbilities.LEGGINGS_SPEED_ID),
                    "leggings add speed modifier on snow layer");

            tp(p, sl, pad.getX() + 0.5, pad.getY(), pad.getZ() + 2.5, 0f, 5f);
            ShardArmorAbilities.tickArmorBuffs(p);
            check(!p.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(ShardArmorAbilities.LEGGINGS_SPEED_ID),
                    "leggings remove speed modifier on stone");

            // Full set + showcase pose for screenshot hh_g1_02_full_armor
            p.setHealth(20f);
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.SHARD_HELMET));
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(ModItems.SHARD_CHESTPLATE));
            p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(ModItems.SHARD_LEGGINGS));
            p.setItemSlot(EquipmentSlot.FEET, new ItemStack(ModItems.SHARD_BOOTS));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.SHARD_SWORD));
            ShardArmorAbilities.tickArmorBuffs(p);
            check(p.hasEffect(MobEffects.FIRE_RESISTANCE), "full shard armor grants Fire Resistance");
        });

        ctx.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        ctx.waitTicks(12);
        shot(ctx, sp, "hh_g1_02_full_armor", true);
        ctx.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));

        // 3. Full set Ash Wave when HP drops below 30%
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            tp(p, sl, pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5, 0f, 0f);

            AshRaiderEntity raider = ModEntities.ASH_RAIDER.create(sl, EntitySpawnReason.COMMAND);
            raider.snapTo(pad.getX() + 2.5, pad.getY(), pad.getZ() + 0.5, 0f, 0f);
            raider.setNoAi(true);
            sl.addFreshEntity(raider);

            Zombie zombie = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            zombie.snapTo(pad.getX() - 1.5, pad.getY(), pad.getZ() + 0.5, 0f, 0f);
            zombie.setNoAi(true);
            sl.addFreshEntity(zombie);

            float raiderHp0 = raider.getHealth();
            p.setHealth(7.0f);
            p.hurtServer(sl, sl.damageSources().mobAttack(zombie), 8.0f);

            check(ShardArmorAbilities.isAshWaveOnCooldown(p), "Ash Wave triggered below 30% HP and entered cooldown");
            check(raiderHp0 - raider.getHealth() >= 3.5f,
                    "Ash Wave dealt 4 damage to Ashborn (took " + (raiderHp0 - raider.getHealth()) + ")");
            check(raider.getDeltaMovement().horizontalDistance() > 0.3 && zombie.getDeltaMovement().horizontalDistance() > 0.3,
                    "Ash Wave knocked back hostile mobs in radius 4");

            raider.discard();
            zombie.discard();
            p.setHealth(20f);
        });
    }

    private static void testSettlers(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final UUID[] ids = new UUID[2];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            aim(p, sl, O.getX() + 8.5, O.getY() + 3.0, O.getZ() - 4.0, O.getX() + 12.5, O.getY() + 1.0, O.getZ() + 6.0);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.alarm = false;
            st.rescan(sl);

            // Put diamond BEFORE shard in warehouse slot order to prove score priority wins!
            putWarehouse(sl, st,
                    new ItemStack(Items.DIAMOND_PICKAXE), new ItemStack(ModItems.SHARD_PICKAXE),
                    new ItemStack(Items.DIAMOND_SWORD), new ItemStack(ModItems.SHARD_SWORD),
                    new ItemStack(Items.DIAMOND_HELMET), new ItemStack(ModItems.SHARD_HELMET),
                    new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(ModItems.SHARD_CHESTPLATE),
                    new ItemStack(Items.DIAMOND_LEGGINGS), new ItemStack(ModItems.SHARD_LEGGINGS),
                    new ItemStack(Items.DIAMOND_BOOTS), new ItemStack(ModItems.SHARD_BOOTS)
            );

            SettlerEntity miner = spawnResident(sl, st, 2, Professions.MINER, MINE.offset(0, 0, -1));
            SettlerEntity guard = spawnResident(sl, st, 5, Professions.GUARD, O.offset(11, 0, -1));
            guard.setShift(SettlerEntity.SHIFT_DAY);
            CombatGear.resetCooldown(guard);
            ids[0] = miner.getUUID();
            ids[1] = guard.getUUID();

            // Verify speed bonus on breakTicks
            miner.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_PICKAXE));
            int ticksDiamond = miner.breakTicks(Blocks.STONE.defaultBlockState(), MINE);
            miner.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.SHARD_PICKAXE));
            int ticksShard = miner.breakTicks(Blocks.STONE.defaultBlockState(), MINE);
            check(ticksShard <= ticksDiamond, "miner breakTicks with shard <= diamond (" + ticksShard + " vs " + ticksDiamond + ")");
            miner.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        });

        int waited = waitFor(ctx, sp, 900, server -> {
            SettlerEntity miner = server.overworld().getEntity(ids[0]) instanceof SettlerEntity e ? e : null;
            SettlerEntity guard = server.overworld().getEntity(ids[1]) instanceof SettlerEntity e ? e : null;
            if (miner == null || guard == null) return false;
            boolean mOk = miner.getMainHandItem().is(ModItems.SHARD_PICKAXE) || miner.count(st -> st.is(ModItems.SHARD_PICKAXE)) > 0;
            boolean gOk = guard.getMainHandItem().is(ModItems.SHARD_SWORD)
                    && guard.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.SHARD_HELMET)
                    && guard.getItemBySlot(EquipmentSlot.CHEST).is(ModItems.SHARD_CHESTPLATE)
                    && guard.getItemBySlot(EquipmentSlot.LEGS).is(ModItems.SHARD_LEGGINGS)
                    && guard.getItemBySlot(EquipmentSlot.FEET).is(ModItems.SHARD_BOOTS);
            return mOk && gOk;
        });

        sp.getServer().runOnServer(server -> {
            SettlerEntity miner = server.overworld().getEntity(ids[0]) instanceof SettlerEntity e ? e : null;
            SettlerEntity guard = server.overworld().getEntity(ids[1]) instanceof SettlerEntity e ? e : null;
            check(waited >= 0, "miner took shard pickaxe and guard took shard sword+armor (waited=" + waited + ")");
            if (miner != null) {
                boolean hasShard = miner.getMainHandItem().is(ModItems.SHARD_PICKAXE) || miner.count(st -> st.is(ModItems.SHARD_PICKAXE)) > 0;
                check(hasShard, "miner picked shard_pickaxe over diamond_pickaxe (hand=" + miner.getMainHandItem().getItem() + ")");
                town(server).removeResident(miner.getUUID());
                miner.discard();
            }
            if (guard != null) {
                check(guard.getMainHandItem().is(ModItems.SHARD_SWORD), "guard picked shard_sword (got " + guard.getMainHandItem().getItem() + ")");
                check(guard.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.SHARD_HELMET), "guard picked shard_helmet");
                check(guard.getItemBySlot(EquipmentSlot.CHEST).is(ModItems.SHARD_CHESTPLATE), "guard picked shard_chestplate");
                check(guard.getItemBySlot(EquipmentSlot.LEGS).is(ModItems.SHARD_LEGGINGS), "guard picked shard_leggings");
                check(guard.getItemBySlot(EquipmentSlot.FEET).is(ModItems.SHARD_BOOTS), "guard picked shard_boots");
                // G1.3: combat settlers get the player's abilities too (full-set fire resistance, sword heal, dash)
                ServerLevel gl = server.overworld();
                io.github.operagtx.hearthholm.item.shard.ShardSettlerAbilities.tick(guard, gl);
                check(guard.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE), "guard in full shard set has fire resistance");
                AshRaiderEntity foe = ModEntities.ASH_RAIDER.create(gl, EntitySpawnReason.COMMAND);
                for (int dx = 1; dx <= 7; dx++)   // a clear lane so the guard can see the foe
                    for (int dy = 0; dy <= 1; dy++)
                        gl.setBlock(guard.blockPosition().offset(dx, dy, 0), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                foe.snapTo(guard.getX() + 6.0, guard.getY(), guard.getZ(), 0f, 0f);
                foe.setNoAi(true);
                gl.addFreshEntity(foe);
                guard.setHealth(guard.getMaxHealth() - 6f);
                float hpBefore = guard.getHealth();
                ((ShardSwordItem) ModItems.SHARD_SWORD).postHurtEnemy(guard.getMainHandItem(), foe, guard);
                check(guard.getHealth() > hpBefore, "guard healed by shard sword hit on an Ashborn (" + hpBefore + " -> " + guard.getHealth() + ")");
                guard.setTarget(foe);
                guard.setOnGround(true);
                io.github.operagtx.hearthholm.item.shard.ShardSettlerAbilities.tick(guard, gl);
                check(io.github.operagtx.hearthholm.item.shard.ShardSettlerAbilities.isDashOnCooldown(guard)
                        && guard.getDeltaMovement().horizontalDistance() > 0.8, "guard dashed at an Ashborn 6 blocks away (v=" + guard.getDeltaMovement() + " target=" + guard.getTarget()
                        + " d=" + guard.distanceTo(foe) + " sight=" + guard.hasLineOfSight(foe) + " ground=" + guard.onGround()
                        + " ride=" + guard.isPassenger() + " sleep=" + guard.isSleeping() + ")");
                foe.discard();
                town(server).removeResident(guard.getUUID());
                guard.discard();
            }
        });
    }
}
