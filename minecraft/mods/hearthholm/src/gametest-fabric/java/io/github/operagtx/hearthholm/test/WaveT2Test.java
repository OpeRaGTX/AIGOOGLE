package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.client.screen.MasterpiecesScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.MasterpieceData;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.crafting.Masterpieces.Category;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.jobs.BaseJob;
import io.github.operagtx.hearthholm.entity.ai.jobs.CombatGear;
import io.github.operagtx.hearthholm.entity.ai.jobs.GuardJob;
import io.github.operagtx.hearthholm.entity.ai.jobs.ToolKit;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.CraftAtStation;
import io.github.operagtx.hearthholm.network.Payloads.MasterpiecesAction;
import io.github.operagtx.hearthholm.network.Payloads.MasterpiecesData;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModComponents;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.MasterpieceRecord;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.Treasury;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.council.CouncilTrade;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave T2 Client GameTest:
 * 1. Masterpiece creation via level-5 workshop crafter (level & cooldown gates, all 5 categories, bonuses, full treasury limit).
 * 2. Villager/system protection (Storage, CraftPlanner, CouncilTrade, ToolKit, CombatGear, pocket/eat/unload preservation).
 * 3. Town Hall Treasury actions (exhibit limit & daily renown/mood, gift filter/equip/chronicle, caravan/fair sell prices, take, C2S security).
 * 4. Codec persistence & old save backward compatibility + ItemStack component round-trip.
 * 5. Chronicle button + MasterpiecesScreen UI, real C2S actions, RU/EN 854x480 truncation checks & 3 screenshots.
 */
final class WaveT2Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveT2Test() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("T2 FAIL: " + m);
    }

    private static void check(boolean ok, String m) {
        if (!ok) fail(m);
    }

    private static SettlerEntity spawnResident(ServerLevel sl, Settlement st, BlockPos pos, Profession prof, int xp) {
        SettlerProfile profile = SettlerProfile.random(sl.getRandom());
        SettlerEntity s = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        s.setup(profile, st.id);
        s.markArrived();
        s.setFood(SettlerEntity.MAX_FOOD);
        s.setProfession(prof);
        s.setXp(prof.id(), xp);
        s.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(s);
        ResidentRecord rec = new ResidentRecord(s.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        s.syncRecord();
        return s;
    }

    private static void discardResident(Settlement st, SettlerEntity... list) {
        for (SettlerEntity e : list) {
            if (e != null) {
                st.removeResident(e.getUUID());
                if (!e.isRemoved()) e.discard();
            }
        }
    }

    private static double attrSum(ItemStack stack, Holder<Attribute> attr) {
        ItemAttributeModifiers mods = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double sum = 0.0;
        for (ItemAttributeModifiers.Entry entry : mods.modifiers()) {
            if (entry.attribute().equals(attr)) {
                sum += entry.modifier().amount();
            }
        }
        return sum;
    }

    private static double attrAmountOp(ItemStack stack, Holder<Attribute> attr, AttributeModifier.Operation op) {
        ItemAttributeModifiers mods = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double sum = 0.0;
        for (ItemAttributeModifiers.Entry entry : mods.modifiers()) {
            if (entry.attribute().equals(attr) && entry.modifier().operation() == op) {
                sum += entry.modifier().amount();
            }
        }
        return sum;
    }

    private static void runCraftBatch(ServerLevel sl, SettlerEntity crafter, BlockPos station, Workshop kind,
                                      Recipes.Option option, ItemStack... inputs) {
        for (ItemStack st : inputs) crafter.store(st.copy());
        crafter.snapTo(station.getX() + 1.0, station.getY(), station.getZ() + 0.5, 0f, 0f);
        CraftAtStation task = new CraftAtStation(station, kind, option, 1);
        Task.Status status = Task.Status.RUNNING;
        for (int t = 0; t < 80 && status == Task.Status.RUNNING; t++) {
            status = task.tick(crafter);
        }
        check(status == Task.Status.DONE, "CraftAtStation did not finish batch for " + option.output().getItem());
    }

    private static void clearChest(Container c) {
        for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, ItemStack.EMPTY);
        c.setChanged();
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        for (int t = 0; t < maxTicks; t += 4) {
            boolean[] ok = {false};
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(4);
        }
        return -1;
    }

    private static void lookAt(ServerPlayer p, ServerLevel l, double cx, double cy, double cz,
                               double tx, double ty, double tz) {
        double dx = tx - cx, dy = ty - cy, dz = tz - cz;
        double h = Math.hypot(dx, dz);
        float yaw = (float) (Math.atan2(-dx, dz) * (180.0 / Math.PI));
        float pitch = (float) (-Math.atan2(dy, h) * (180.0 / Math.PI));
        p.teleportTo(l, cx, cy, cz, Set.of(), yaw, pitch, false);
    }

    private static void setOwner(Settlement st, UUID id) {
        try {
            var f = Settlement.class.getField("owner");
            f.setAccessible(true);
            f.set(st, id);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("Wave T2 starting...");

        BlockPos anvilPos = O.offset(-10, 0, 12);
        BlockPos chestPos = O.offset(-12, 0, 12);

        final SettlerEntity[] refs = new SettlerEntity[5]; // [0]=smith5, [1]=smith4, [2]=guard, [3]=farmer, [4]=miner
        final ItemStack[] categorySamples = new ItemStack[5]; // sword, armor, pick, food, decor

        try {
            // =========================================================================
            // PART 1: CREATION, LEVEL & COOLDOWN GATES, CATEGORIES & FULL TREASURY
            // =========================================================================
            sp.getServer().runCommand("time set 3000");
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                st.masterpieces.clear();
                st.lastMasterpieceDay = -1000L;
                st.masterLastDay.clear();

                // Prepare clean work spot + Smithy anvil
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        sl.setBlock(anvilPos.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                        for (int dy = 0; dy <= 3; dy++) {
                            sl.setBlock(anvilPos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                        }
                    }
                }
                sl.setBlock(anvilPos, ModBlocks.SMITH_ANVIL.defaultBlockState(), 3);

                SettlerEntity smith5 = spawnResident(sl, st, anvilPos.offset(1, 0, 0), Professions.SMITH, Balance.LEVEL_XP[4]);
                SettlerEntity smith4 = spawnResident(sl, st, anvilPos.offset(2, 0, 0), Professions.SMITH, Balance.LEVEL_XP[3]);
                st.assignBeds();
                smith5.addThought("tasty_meal", 10, 24000L);
                smith4.addThought("tasty_meal", 10, 24000L);
                refs[0] = smith5;
                refs[1] = smith4;

                List<Recipes.Option> swordOpts = Recipes.usable(sl, Items.IRON_SWORD, Workshop.SMITHY, false);
                check(!swordOpts.isEmpty(), "Missing Iron Sword crafting option for Smithy");
                Recipes.Option swordOpt = swordOpts.getFirst();

                Masterpieces.forceChance = true;
                int renown0 = st.renown;
                int chron0 = st.chronicle.size();
                runCraftBatch(sl, smith5, anvilPos, Workshop.SMITHY, swordOpt,
                        new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.STICK, 1));

                check(smith5.count(x -> x.is(Items.IRON_SWORD) && !Masterpieces.is(x)) == 1,
                        "Level-5 smith must keep normal batch sword alongside treasury masterpiece");
                check(st.masterpieces.size() == 1, "Expected 1 masterpiece in treasury, got " + st.masterpieces.size());
                if (!st.masterpieces.isEmpty()) {
                    MasterpieceRecord rec = st.masterpieces.getFirst();
                    check(!rec.exhibited(), "Newly created masterpiece must not be exhibited yet");
                    ItemStack mpSword = rec.stack();
                    categorySamples[0] = mpSword.copy();

                    check(Masterpieces.is(mpSword), "Masterpiece missing hearthholm:masterpiece component");
                    MasterpieceData md = Masterpieces.data(mpSword);
                    check(md != null && md.makerName().equals(smith5.getName().getString())
                            && "weapon".equals(md.category()), "Masterpiece metadata mismatch: " + md);
                    check(mpSword.has(DataComponents.ITEM_NAME), "Masterpiece missing ITEM_NAME component");
                    String dispName = mpSword.getHoverName().getString();
                    check(dispName.contains("«") || dispName.contains("\""), "Masterpiece name missing epithet: " + dispName);
                    check(mpSword.get(DataComponents.RARITY) == Rarity.EPIC, "Masterpiece rarity must be EPIC");
                    check(Boolean.TRUE.equals(mpSword.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE)),
                            "Masterpiece must have enchantment glint override");
                    ItemLore lore = mpSword.get(DataComponents.LORE);
                    check(lore != null && lore.lines().size() == 3, "Masterpiece must have exactly 3 lore lines");

                    ItemStack baseSword = new ItemStack(Items.IRON_SWORD);
                    double baseDmg = attrSum(baseSword, Attributes.ATTACK_DAMAGE);
                    double mpDmg = attrSum(mpSword, Attributes.ATTACK_DAMAGE);
                    double baseAtkSpd = attrSum(baseSword, Attributes.ATTACK_SPEED);
                    double mpAtkSpd = attrSum(mpSword, Attributes.ATTACK_SPEED);
                    check(baseDmg > 0 && Math.abs((mpDmg - baseDmg) - Balance.MASTERPIECE_WEAPON_DAMAGE) < 0.001,
                            "Weapon attack damage mismatch: base=" + baseDmg + " mp=" + mpDmg);
                    check(Math.abs(mpAtkSpd - baseAtkSpd) < 0.001, "Vanilla attack speed was lost on weapon masterpiece");
                    check(mpSword.getMaxDamage() == baseSword.getMaxDamage() * Balance.MASTERPIECE_DURABILITY_MULT,
                            "Weapon durability multiplier mismatch");
                }
                check(smith5.hasThought("masterpiece_made"), "Creator missing thought masterpiece_made");
                check(st.renown >= renown0 + Balance.MASTERPIECE_RENOWN, "Settlement missing creation renown bonus");
                check(st.chronicle.size() > chron0 && st.chronicle.stream()
                        .anyMatch(c -> ChronicleEntry.KIND_MASTERPIECE.equals(c.kind())),
                        "Chronicle missing KIND_MASTERPIECE entry");

                // Level-4 smith must NEVER create a masterpiece (even after clearing town gap)
                st.lastMasterpieceDay = SettlementService.day(sl) - 10;
                runCraftBatch(sl, smith4, anvilPos, Workshop.SMITHY, swordOpt,
                        new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.STICK, 1));
                check(st.masterpieces.size() == 1, "Level-4 crafter must not produce a masterpiece");

                // Master cooldown (< MASTERPIECE_MASTER_GAP_DAYS): same smith5 blocked even when town gap passed
                st.lastMasterpieceDay = SettlementService.day(sl) - 2;
                runCraftBatch(sl, smith5, anvilPos, Workshop.SMITHY, swordOpt,
                        new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.STICK, 1));
                check(st.masterpieces.size() == 1, "Same master before MASTER_GAP_DAYS must not create second masterpiece");
            });

            // Advance time past MASTER_GAP_DAYS so real day difference increases cleanly
            sp.getServer().runCommand("time add 144000");
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                SettlerEntity smith5 = refs[0];

                // Test remaining 4 categories (ARMOR incl. C1 coat, TOOL, FOOD, DECOR)
                ItemStack mpArmor = Masterpieces.create(sl, st, smith5, new ItemStack(Items.IRON_CHESTPLATE));
                ItemStack baseArmor = new ItemStack(Items.IRON_CHESTPLATE);
                check(Masterpieces.categoryOf(mpArmor) == Category.ARMOR, "Chestplate must categorize as ARMOR");
                check(Math.abs(attrSum(mpArmor, Attributes.ARMOR) - (attrSum(baseArmor, Attributes.ARMOR) + Balance.MASTERPIECE_ARMOR)) < 0.001,
                        "Armor defense bonus mismatch");
                check(Math.abs(attrSum(mpArmor, Attributes.ARMOR_TOUGHNESS) - (attrSum(baseArmor, Attributes.ARMOR_TOUGHNESS) + Balance.MASTERPIECE_TOUGHNESS)) < 0.001,
                        "Armor toughness bonus mismatch");
                check(mpArmor.getMaxDamage() == baseArmor.getMaxDamage() * Balance.MASTERPIECE_DURABILITY_MULT,
                        "Armor durability multiplier mismatch");

                ItemStack baseCoat = new ItemStack(ModItems.WARM_COAT);
                ItemStack mpCoat = Masterpieces.create(sl, st, smith5, baseCoat);
                check(Masterpieces.categoryOf(mpCoat) == Category.ARMOR, "C1 Warm Coat must categorize as ARMOR");
                check(Math.abs(attrSum(mpCoat, Attributes.ARMOR) - Balance.MASTERPIECE_ARMOR) < 0.001
                        && Math.abs(attrSum(mpCoat, Attributes.ARMOR_TOUGHNESS) - Balance.MASTERPIECE_TOUGHNESS) < 0.001,
                        "C1 Warm Coat missing masterpiece armor/toughness bonus");
                check(mpCoat.getMaxDamage() == baseCoat.getMaxDamage() * Balance.MASTERPIECE_DURABILITY_MULT,
                        "C1 Warm Coat durability multiplier mismatch");

                ItemStack basePick = new ItemStack(Items.IRON_PICKAXE);
                ItemStack mpPick = Masterpieces.create(sl, st, smith5, basePick);
                check(Masterpieces.categoryOf(mpPick) == Category.TOOL, "Pickaxe must categorize as TOOL");
                check(mpPick.getMaxDamage() == basePick.getMaxDamage() * Balance.MASTERPIECE_TOOL_DURABILITY_MULT,
                        "Tool durability multiplier mismatch");
                check(Math.abs(attrAmountOp(mpPick, Attributes.BLOCK_BREAK_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE)
                        - (Balance.MASTERPIECE_TOOL_SPEED_PCT / 100.0)) < 0.001,
                        "Tool missing BLOCK_BREAK_SPEED modifier");
                smith5.setItemSlot(EquipmentSlot.MAINHAND, basePick.copy());
                int normalBreak = smith5.breakTicks(Blocks.OBSIDIAN.defaultBlockState(), anvilPos);
                smith5.setItemSlot(EquipmentSlot.MAINHAND, mpPick.copy());
                int mpBreak = smith5.breakTicks(Blocks.OBSIDIAN.defaultBlockState(), anvilPos);
                check(mpBreak < normalBreak, "Settler breakTicks must be faster with masterpiece tool: base=" + normalBreak + " mp=" + mpBreak);
                smith5.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);

                ItemStack mpFood = Masterpieces.create(sl, st, smith5, new ItemStack(ModItems.food("honey_pie")));
                check(Masterpieces.categoryOf(mpFood) == Category.FOOD, "Honey Pie must categorize as FOOD");
                p.removeAllEffects();
                mpFood.copy().finishUsingItem(sl, p);
                check(p.hasEffect(MobEffects.REGENERATION) && p.hasEffect(MobEffects.ABSORPTION),
                        "Eating masterpiece food must grant Regeneration + Absorption");
                p.removeAllEffects();

                ItemStack mpDecor = Masterpieces.create(sl, st, smith5, new ItemStack(ModBlocks.ROUND_TABLE.asItem()));
                check(Masterpieces.categoryOf(mpDecor) == Category.DECOR, "Round Table must categorize as DECOR");
                check(mpDecor.getCount() == 1 && mpDecor.getMaxStackSize() == 1, "DECOR masterpiece must have count=1 and maxStackSize=1");

                categorySamples[1] = mpArmor;
                categorySamples[2] = mpPick;
                categorySamples[3] = mpFood;
                categorySamples[4] = mpDecor;

                // Full treasury limit test (MASTERPIECE_TREASURY_MAX = 18)
                st.masterpieces.clear();
                for (int k = 0; k < Balance.MASTERPIECE_TREASURY_MAX; k++) {
                    st.masterpieces.add(new MasterpieceRecord(mpDecor.copy(), false));
                }
                st.lastMasterpieceDay = -1000L;
                st.masterLastDay.clear();
                st.stats.remove("t2_full_day");
                List<Recipes.Option> swordOpts = Recipes.usable(sl, Items.IRON_SWORD, Workshop.SMITHY, false);
                runCraftBatch(sl, smith5, anvilPos, Workshop.SMITHY, swordOpts.getFirst(),
                        new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.STICK, 1));
                check(st.masterpieces.size() == Balance.MASTERPIECE_TREASURY_MAX,
                        "Full treasury must block creating a 19th masterpiece");
                check(st.stats.getOrDefault("t2_full_day", Integer.MIN_VALUE) == (int) SettlementService.day(sl),
                        "Owner must be notified when treasury is full");

                // =========================================================================
                // PART 2: VILLAGER & SYSTEM PROTECTION
                // =========================================================================
                sl.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
                ChestBlockEntity testChest = (ChestBlockEntity) sl.getBlockEntity(chestPos);
                clearChest(testChest);

                ItemStack mpBread = Masterpieces.create(sl, st, smith5, new ItemStack(Items.BREAD));
                ItemStack mpGoods = Masterpieces.create(sl, st, smith5, new ItemStack(ModItems.CARPENTRY_GOODS));
                ItemStack mpDiamondSword = Masterpieces.create(sl, st, smith5, new ItemStack(Items.DIAMOND_SWORD));
                testChest.setItem(0, mpBread.copy());
                testChest.setItem(1, mpGoods.copy());
                testChest.setItem(2, mpPick.copy());
                testChest.setItem(3, mpArmor.copy());
                testChest.setItem(4, mpDiamondSword.copy());
                testChest.setChanged();

                SettlerEntity miner = spawnResident(sl, st, chestPos.offset(1, 0, 0), Professions.MINER, Balance.LEVEL_XP[2]);
                SettlerEntity guard = spawnResident(sl, st, chestPos.offset(0, 0, 1), Professions.GUARD, Balance.LEVEL_XP[2]);
                SettlerEntity farmer = spawnResident(sl, st, chestPos.offset(1, 0, 1), Professions.FARMER, Balance.LEVEL_XP[1]);
                refs[2] = guard;
                refs[3] = farmer;
                refs[4] = miner;

                check(Storage.count(List.of(testChest), x -> !x.isEmpty()) == 0, "Storage.count must ignore masterpieces");
                check(Storage.totalNutrition(List.of(testChest)) == 0, "Storage.totalNutrition must ignore masterpieces");
                check(Storage.take(List.of(testChest), x -> !x.isEmpty(), 10).isEmpty(), "Storage.take must never take masterpieces");
                check(Storage.takeExact(testChest, mpBread.copyWithCount(1), 1).isEmpty(), "Storage.takeExact must never take masterpieces");
                check(Storage.consumeNutrition(List.of(testChest), 1) == 0, "Storage.consumeNutrition must never eat masterpieces");
                check(CraftPlanner.stock(List.of(testChest)).isEmpty(), "CraftPlanner.stock must ignore masterpieces");
                check(ToolKit.findBestChest(miner, List.of(chestPos), x -> !x.isEmpty()) == null, "ToolKit.findBestChest must ignore masterpieces");
                check(!ToolKit.takeBest(miner, testChest, x -> !x.isEmpty()), "ToolKit.takeBest must never take masterpieces");

                // S4 CouncilTrade isolation & Guard swap test using the real settlement warehouse (snapshotted & restored cleanly)
                List<BlockPos> whPositions = List.copyOf(st.storagePositions());
                check(!whPositions.isEmpty(), "Expected settlement to have at least one warehouse chest");
                BlockPos whPos = whPositions.getFirst();
                List<Container> whContainers = Storage.resolve(sl, whPositions);
                List<List<ItemStack>> whBackup = new ArrayList<>(whContainers.size());
                for (Container wc : whContainers) {
                    List<ItemStack> copy = new ArrayList<>(wc.getContainerSize());
                    for (int sIdx = 0; sIdx < wc.getContainerSize(); sIdx++) copy.add(wc.getItem(sIdx).copy());
                    whBackup.add(copy);
                    clearChest(wc);
                }

                long savedCaravanEnd = st.civic.caravanEnd;
                long savedLastCaravan = st.civic.lastCaravan;

                Container mainWh = whContainers.getFirst();
                mainWh.setItem(0, mpGoods.copy());
                mainWh.setChanged();
                st.civic.caravanEnd = sl.getGameTime() + Caravan.STAY;
                st.civic.lastCaravan = SettlementService.day(sl);
                st.stats.remove(CouncilTrade.STAT_VISIT);
                CouncilTrade.session(sl, st);

                check(!mainWh.getItem(0).isEmpty() && Masterpieces.is(mainWh.getItem(0)),
                        "S4 CouncilTrade sold masterpiece from warehouse chest!");
                check(Storage.count(whContainers, x -> x.is(ModItems.HEARTH_MARK)) == 0,
                        "S4 CouncilTrade earned marks from warehouse masterpieces");

                // Guard holding gifted masterpiece iron sword must NOT swap to warehouse diamond sword
                clearChest(mainWh);
                mainWh.setItem(0, new ItemStack(Items.DIAMOND_SWORD));
                mainWh.setItem(1, new ItemStack(Items.DIAMOND_CHESTPLATE));
                mainWh.setChanged();
                guard.setItemSlot(EquipmentSlot.MAINHAND, categorySamples[0].copy());
                guard.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
                guard.setItemSlot(EquipmentSlot.CHEST, categorySamples[1].copy());
                guard.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
                guard.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
                guard.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
                CombatGear.resetCooldown(guard);
                Task gearTask = new GuardJob(guard).next(guard);
                check(!(gearTask instanceof ContainerTrip),
                        "Guard holding masterpiece sword/armor must not fetch warehouse diamond upgrade");
                check(Masterpieces.is(guard.getMainHandItem()), "Guard lost main-hand masterpiece");
                check(!guard.equipToolFrom(mainWh) || Masterpieces.is(guard.getMainHandItem()),
                        "equipToolFrom replaced guard's masterpiece");
                check(!mainWh.getItem(0).isEmpty() && mainWh.getItem(0).is(Items.DIAMOND_SWORD),
                        "Diamond sword in chest was unexpectedly taken");
                guard.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                guard.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                guard.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
                guard.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
                guard.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
                guard.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);

                // Settler pockets & BaseJob keepPlan protection
                miner.store(mpBread.copy());
                check(miner.count(x -> true) == 0, "SettlerEntity.count must exclude masterpieces");
                check(!miner.takeItem(Items.BREAD, 1), "SettlerEntity.takeItem must never consume masterpieces");
                check(miner.takeFirst(x -> true, 1).isEmpty(), "SettlerEntity.takeFirst must never take masterpieces");
                check(!BaseJob.hasUnloadable(miner, Professions.MINER.createJob(miner)),
                        "BaseJob shift-end keepPlan must preserve settler's pocket masterpieces");
                miner.inventory().clearContent();

                // Restore warehouse contents, remove test chest & restore caravan state
                for (int cIdx = 0; cIdx < whContainers.size(); cIdx++) {
                    Container wc = whContainers.get(cIdx);
                    List<ItemStack> orig = whBackup.get(cIdx);
                    for (int sIdx = 0; sIdx < wc.getContainerSize(); sIdx++) wc.setItem(sIdx, orig.get(sIdx));
                    wc.setChanged();
                }
                clearChest(testChest);
                sl.setBlock(chestPos, Blocks.AIR.defaultBlockState(), 3);
                st.civic.caravanEnd = savedCaravanEnd;
                st.civic.lastCaravan = savedLastCaravan;

                // =========================================================================
                // PART 3: TREASURY ACTIONS, EXHIBITION BONUS, TRADE & C2S SECURITY
                // =========================================================================
                Treasury.reset();
                p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 10f, false);
                st.civic.caravanEnd = -1L;
                st.fair.active = false;
                st.fair.endTick = -1L;

                st.masterpieces.clear();
                for (ItemStack smp : categorySamples) {
                    st.masterpieces.add(new MasterpieceRecord(smp.copy(), false));
                }
                ItemStack extraArmor = Masterpieces.create(sl, st, smith5, new ItemStack(Items.IRON_HELMET));
                st.masterpieces.add(new MasterpieceRecord(extraArmor, false));

                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.EXHIBIT, 0, null)), "Exhibit #1 failed");
                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.EXHIBIT, 1, null)), "Exhibit #2 failed");
                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.EXHIBIT, 2, null)), "Exhibit #3 failed");
                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.EXHIBIT, 3, null)),
                        "Exhibiting 4th masterpiece must be rejected (max 3)");
                check(Treasury.exhibitedCount(st) == Balance.MASTERPIECE_EXHIBIT_MAX, "Expected exhibitedCount == 3");

                int rBeforeEx = st.renown;
                Treasury.onNewDay(sl, st);
                check(st.renown == rBeforeEx + 3 * Balance.MASTERPIECE_EXHIBIT_RENOWN,
                        "Daily exhibition renown mismatch");
                check(guard.hasThought("town_treasures"), "Adult resident missing town_treasures daily mood thought");

                // Gift sword (index 0) -> farmer rejected, guard succeeds
                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.GIFT, 0, farmer.getUUID())),
                        "Gifting sword to farmer must be rejected");
                guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
                int preGiftWhStone = Storage.count(Storage.resolve(sl, st.storagePositions()), x -> x.is(Items.STONE_SWORD));
                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.GIFT, 0, guard.getUUID())),
                        "Gifting sword to guard failed");
                check(Masterpieces.is(guard.getMainHandItem()), "Gifted sword must be in guard's main hand");
                check(guard.hasThought("masterpiece_gift"), "Guard missing masterpiece_gift thought");
                check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_MASTERPIECE_GIFT.equals(c.kind())),
                        "Chronicle missing KIND_MASTERPIECE_GIFT");
                int postGiftWhStone = Storage.count(Storage.resolve(sl, st.storagePositions()), x -> x.is(Items.STONE_SWORD));
                check(postGiftWhStone > preGiftWhStone, "Guard's replaced stone sword should go to storage");
                guard.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);

                // T2.3 review: a gifted warm coat is worn as C1 clothing and keeps the guard's real chestplate on
                guard.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                guard.setWarmClothing(0, guard.woolHatDur());
                st.masterpieces.add(new io.github.operagtx.hearthholm.settlement.MasterpieceRecord(
                        Masterpieces.create(sl, st, smith5, new ItemStack(ModItems.WARM_COAT)), false));
                int coatIdx = st.masterpieces.size() - 1;
                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.GIFT, coatIdx, guard.getUUID())),
                        "Gifting a masterpiece coat to guard failed");
                check(guard.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE),
                        "Gifted coat must not replace the guard's iron chestplate");
                check(guard.warmCoatDur() > 0, "Gifted coat must be worn as warm clothing");
                guard.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);

                // Indices shifted after gift removed [0]; find DECOR & extraArmor dynamically
                int decorIdx = -1;
                for (int idx = 0; idx < st.masterpieces.size(); idx++) {
                    if (Masterpieces.categoryOf(st.masterpieces.get(idx).stack()) == Category.DECOR) {
                        decorIdx = idx;
                        break;
                    }
                }
                check(decorIdx >= 0, "Missing DECOR masterpiece for sell test");
                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.SELL, decorIdx, null)),
                        "Selling without caravan or fair must fail");

                // Caravan sell (base DECOR price = 30)
                st.civic.caravanEnd = sl.getGameTime() + Caravan.STAY;
                int marks0 = Storage.count(Storage.resolve(sl, st.storagePositions()), x -> x.is(ModItems.HEARTH_MARK));
                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.SELL, decorIdx, null)),
                        "Selling during caravan failed");
                int marks1 = Storage.count(Storage.resolve(sl, st.storagePositions()), x -> x.is(ModItems.HEARTH_MARK));
                check(marks1 - marks0 == Balance.MASTERPIECE_PRICE[Category.DECOR.ordinal()],
                        "Caravan sell price mismatch: got " + (marks1 - marks0));
                check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_MASTERPIECE_SOLD.equals(c.kind())),
                        "Chronicle missing KIND_MASTERPIECE_SOLD");

                // Fair sell (extra ARMOR base 50 -> 150% = 75)
                st.fair.active = true;
                st.fair.endTick = sl.getGameTime() + Caravan.STAY;
                int extraArmorIdx = st.masterpieces.size() - 1;
                int marks2 = Storage.count(Storage.resolve(sl, st.storagePositions()), x -> x.is(ModItems.HEARTH_MARK));
                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.SELL, extraArmorIdx, null)),
                        "Selling during fair failed");
                int marks3 = Storage.count(Storage.resolve(sl, st.storagePositions()), x -> x.is(ModItems.HEARTH_MARK));
                int expectedFair = Balance.MASTERPIECE_PRICE[Category.ARMOR.ordinal()] * Balance.MASTERPIECE_FAIR_PRICE_PCT / 100;
                check(marks3 - marks2 == expectedFair, "Fair sell price mismatch: expected=" + expectedFair + " got=" + (marks3 - marks2));
                st.civic.caravanEnd = -1L;
                st.fair.active = false;
                st.fair.endTick = -1L;

                // Take test: full inventory rejected -> cleared inventory succeeds with intact components
                p.getInventory().clearContent();
                for (int slot = 0; slot < 36; slot++) p.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.TAKE, 0, null)),
                        "TAKE with full player inventory must fail");
                p.getInventory().clearContent();
                int beforeTake = st.masterpieces.size();
                check(Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.TAKE, 0, null)),
                        "TAKE with free inventory failed");
                check(st.masterpieces.size() == beforeTake - 1, "TAKE did not remove item from treasury");
                ItemStack taken = ItemStack.EMPTY;
                for (int slot = 0; slot < p.getInventory().getContainerSize(); slot++) {
                    ItemStack stSlot = p.getInventory().getItem(slot);
                    if (Masterpieces.is(stSlot)) { taken = stSlot; break; }
                }
                check(!taken.isEmpty() && taken.has(DataComponents.ITEM_NAME)
                        && taken.get(DataComponents.RARITY) == Rarity.EPIC,
                        "Taken masterpiece missing components in player inventory");
                p.getInventory().clearContent();

                // C2S security: unauthorized owner, too far, out-of-bounds index
                UUID origOwner = st.owner;
                setOwner(st, UUID.randomUUID());
                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.UNEXHIBIT, 0, null)),
                        "C2S unauthorized owner must be rejected");
                setOwner(st, origOwner);

                p.teleportTo(sl, DESK.getX() + 24.0, DESK.getY(), DESK.getZ(), Set.of(), 0f, 0f, false);
                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.UNEXHIBIT, 0, null)),
                        "C2S player beyond MASTERPIECE_REACH must be rejected");
                p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 10f, false);

                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.EXHIBIT, -1, null)),
                        "Negative index C2S must be rejected");
                check(!Treasury.handleAction(p, new MasterpiecesAction(DESK, MasterpiecesAction.EXHIBIT, 999, null)),
                        "Out-of-bounds index C2S must be rejected");

                // =========================================================================
                // PART 4: PERSISTENCE & BACKWARD COMPATIBILITY
                // =========================================================================
                var ops = sl.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                st.masterpieces.clear();
                st.masterpieces.add(new MasterpieceRecord(categorySamples[0].copy(), true));
                st.masterpieces.add(new MasterpieceRecord(categorySamples[2].copy(), false));
                st.lastMasterpieceDay = 42L;
                st.masterLastDay.put(smith5.getUUID(), 42L);

                Tag encoded = Settlement.CODEC.encodeStart(ops, st).getOrThrow();
                Settlement decoded = Settlement.CODEC.parse(ops, encoded).getOrThrow();
                check(decoded.masterpieces.size() == 2
                        && decoded.masterpieces.get(0).exhibited()
                        && !decoded.masterpieces.get(1).exhibited()
                        && Masterpieces.is(decoded.masterpieces.get(0).stack()),
                        "Settlement.CODEC round-trip did not preserve masterpieces cleanly");
                check(decoded.lastMasterpieceDay == 42L
                        && Long.valueOf(42L).equals(decoded.masterLastDay.get(smith5.getUUID())),
                        "Settlement.CODEC round-trip did not preserve cooldown tracking");

                CompoundTag oldTag = ((CompoundTag) encoded).copy();
                oldTag.remove("masterpieces");
                oldTag.remove("last_masterpiece_day");
                oldTag.remove("master_last_day");
                Settlement legacyDecoded = Settlement.CODEC.parse(ops, oldTag).getOrThrow();
                check(legacyDecoded.masterpieces.isEmpty() && legacyDecoded.lastMasterpieceDay < 0
                        && legacyDecoded.masterLastDay.isEmpty(),
                        "Old save without T2 fields must decode safely with empty defaults");

                Tag stackTag = ItemStack.CODEC.encodeStart(ops, categorySamples[0]).getOrThrow();
                ItemStack decodedStack = ItemStack.CODEC.parse(ops, stackTag).getOrThrow();
                check(Masterpieces.is(decodedStack)
                        && Masterpieces.data(decodedStack) != null
                        && decodedStack.has(DataComponents.ITEM_NAME)
                        && decodedStack.get(DataComponents.LORE) != null,
                        "ItemStack.CODEC round-trip lost masterpiece component or lore");

                sl.setBlock(anvilPos, Blocks.AIR.defaultBlockState(), 3);
            });

            // =========================================================================
            // PART 5 & 6: CHRONICLE & MASTERPIECES UI, REAL C2S, RU/EN & 3 SCREENSHOTS
            // =========================================================================
            TestKit.setLang(ctx, "ru_ru"); // includes 120-tick wait for resource/toast fade
            TestKit.setWindow(ctx, 854, 480);
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                SettlerEntity smith5 = refs[0];
                SettlerEntity guard = refs[2];

                categorySamples[0] = Masterpieces.create(sl, st, smith5, new ItemStack(Items.IRON_SWORD));
                categorySamples[1] = Masterpieces.create(sl, st, smith5, new ItemStack(Items.IRON_CHESTPLATE));
                categorySamples[2] = Masterpieces.create(sl, st, smith5, new ItemStack(Items.IRON_PICKAXE));
                categorySamples[3] = Masterpieces.create(sl, st, smith5, new ItemStack(ModItems.food("honey_pie")));
                categorySamples[4] = Masterpieces.create(sl, st, smith5, new ItemStack(ModBlocks.ROUND_TABLE.asItem()));

                st.masterpieces.clear();
                st.masterpieces.add(new MasterpieceRecord(categorySamples[0].copy(), true));  // iron sword (exhibited)
                st.masterpieces.add(new MasterpieceRecord(categorySamples[1].copy(), false)); // chestplate
                st.masterpieces.add(new MasterpieceRecord(categorySamples[2].copy(), false)); // pickaxe
                st.masterpieces.add(new MasterpieceRecord(categorySamples[3].copy(), false)); // honey pie
                st.masterpieces.add(new MasterpieceRecord(categorySamples[4].copy(), true));  // round table (exhibited)
                st.civic.caravanEnd = -1L;
                st.fair.active = false;
                st.fair.endTick = -1L;

                st.chronicle.clear();
                st.chronicle.add(new ChronicleEntry(SettlementService.day(sl) + 1, ChronicleEntry.KIND_MASTERPIECE,
                        net.minecraft.network.chat.Component.translatable("chronicle.hearthholm.masterpiece",
                                smith5.getName(), smith5.profession().label(), categorySamples[0].getHoverName()),
                        smith5.getUUID(), smith5.getName().getString(), categorySamples[0].getHoverName().getString()));
                st.chronicle.add(new ChronicleEntry(SettlementService.day(sl) + 1, ChronicleEntry.KIND_MASTERPIECE_GIFT,
                        net.minecraft.network.chat.Component.translatable("chronicle.hearthholm.masterpiece_gift",
                                guard.getName(), categorySamples[1].getHoverName()),
                        guard.getUUID(), guard.getName().getString(), categorySamples[1].getHoverName().getString()));
                st.chronicle.add(new ChronicleEntry(SettlementService.day(sl) + 1, ChronicleEntry.KIND_MASTERPIECE_SOLD,
                        net.minecraft.network.chat.Component.translatable("chronicle.hearthholm.masterpiece_sold",
                                categorySamples[4].getHoverName(), 30),
                        null, st.ownerName, categorySamples[4].getHoverName().getString()));
                lookAt(p, sl, DESK.getX() + 0.5, DESK.getY() + 1.5, DESK.getZ() - 1.5,
                        DESK.getX() + 0.5, DESK.getY() + 0.5, DESK.getZ() + 0.5);
                SettlementService.openTownHall(p, DESK);
            });
            ctx.waitForScreen(TownHallScreen.class);
            ctx.waitTicks(8);
            TestKit.clickButtonKey(ctx, "gui.hearthholm.tab.chronicle");
            ctx.waitTicks(10);
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(5);

            List<String> chCutRu = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("not TownHallScreen"));
            log("T2 TownHall Chronicle RU 854x480 truncated=" + chCutRu);
            check(chCutRu.isEmpty(), "RU TownHall Chronicle 854x480 has truncated labels: " + chCutRu);
            ctx.takeScreenshot("hh_t2_chronicle");

            // Click Masterpieces button -> C2S MasterpiecesRequest -> S2C MasterpiecesData -> MasterpiecesScreen
            TestKit.clickButtonKey(ctx, "gui.hearthholm.masterpieces");
            ctx.waitForScreen(MasterpiecesScreen.class);
            ctx.waitTicks(10);

            List<String> msCutRu = ctx.computeOnClient(mc -> mc.gui.screen() instanceof MasterpiecesScreen ms ? ms.truncatedLabels() : List.of("not MasterpiecesScreen"));
            log("T2 MasterpiecesScreen RU 854x480 truncated=" + msCutRu);
            check(msCutRu.isEmpty(), "RU MasterpiecesScreen 854x480 has truncated labels: " + msCutRu);

            // Real C2S toggle via button click (unexhibit slot 0 -> exhibit slot 0)
            final int[] appliedBefore = {0};
            sp.getServer().runOnServer(s -> appliedBefore[0] = Treasury.applied);
            TestKit.clickButtonKey(ctx, "gui.hearthholm.masterpiece_unexhibit");
            int unexOk = waitFor(ctx, sp, 40, s -> Treasury.applied > appliedBefore[0] && Treasury.exhibitedCount(town(s)) == 1);
            check(unexOk >= 0, "Clicking Unexhibit did not update server via C2S");

            sp.getServer().runOnServer(s -> appliedBefore[0] = Treasury.applied);
            TestKit.clickButtonKey(ctx, "gui.hearthholm.masterpiece_exhibit");
            int exOk = waitFor(ctx, sp, 40, s -> Treasury.applied > appliedBefore[0] && Treasury.exhibitedCount(town(s)) == 2);
            check(exOk >= 0, "Clicking Exhibit did not update server via C2S");

            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(8);
            ctx.takeScreenshot("hh_t2_treasury");

            // Hover cursor directly over exhibited sword (slot 0) for full vanilla tooltip screenshot
            double[] hoverCoords = ctx.computeOnClient(mc -> {
                MasterpiecesScreen ms = (MasterpiecesScreen) mc.gui.screen();
                int[] c = ms.gridCellCenter(0);
                double sc = mc.getWindow().getGuiScale();
                return new double[]{c[0] * sc, c[1] * sc};
            });
            ctx.getInput().setCursorPos(hoverCoords[0], hoverCoords[1]);
            ctx.waitTicks(6);
            ctx.takeScreenshot("hh_t2_tooltip");

            // RU Gift picker truncation check
            ctx.getInput().setCursorPos(6, 6);
            TestKit.clickButtonKey(ctx, "gui.hearthholm.masterpiece_gift");
            ctx.waitTicks(6);
            List<String> giftCutRu = ctx.computeOnClient(mc -> mc.gui.screen() instanceof MasterpiecesScreen ms && ms.inGiftMode()
                    ? ms.truncatedLabels() : List.of("not in GiftMode"));
            log("T2 GiftPicker RU 854x480 truncated=" + giftCutRu);
            check(giftCutRu.isEmpty(), "RU GiftPicker 854x480 has truncated labels: " + giftCutRu);

            // Switch to EN 854x480 and check Chronicle + Masterpieces + GiftPicker without truncation
            ctx.setScreen(() -> null);
            TestKit.setLang(ctx, "en_us");
            TestKit.setWindow(ctx, 854, 480);
            sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
            ctx.waitForScreen(TownHallScreen.class);
            ctx.waitTicks(8);
            TestKit.clickButtonKey(ctx, "gui.hearthholm.tab.chronicle");
            ctx.waitTicks(8);
            List<String> chCutEn = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("not TownHallScreen"));
            log("T2 TownHall Chronicle EN 854x480 truncated=" + chCutEn);
            check(chCutEn.isEmpty(), "EN TownHall Chronicle 854x480 has truncated labels: " + chCutEn);

            TestKit.clickButtonKey(ctx, "gui.hearthholm.masterpieces");
            ctx.waitForScreen(MasterpiecesScreen.class);
            ctx.waitTicks(8);
            List<String> msCutEn = ctx.computeOnClient(mc -> mc.gui.screen() instanceof MasterpiecesScreen ms ? ms.truncatedLabels() : List.of("not MasterpiecesScreen"));
            log("T2 MasterpiecesScreen EN 854x480 truncated=" + msCutEn);
            check(msCutEn.isEmpty(), "EN MasterpiecesScreen 854x480 has truncated labels: " + msCutEn);

            TestKit.clickButtonKey(ctx, "gui.hearthholm.masterpiece_gift");
            ctx.waitTicks(6);
            List<String> giftCutEn = ctx.computeOnClient(mc -> mc.gui.screen() instanceof MasterpiecesScreen ms && ms.inGiftMode()
                    ? ms.truncatedLabels() : List.of("not in GiftMode"));
            log("T2 GiftPicker EN 854x480 truncated=" + giftCutEn);
            check(giftCutEn.isEmpty(), "EN GiftPicker 854x480 has truncated labels: " + giftCutEn);

            ctx.setScreen(() -> null);
        } finally {
            Masterpieces.forceChance = false;
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                Treasury.reset();
                discardResident(st, refs);
            });
        }

        log("T2 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " -> " + String.join("; ", FAILS)));
        if (!FAILS.isEmpty()) throw new AssertionError("T2 fails=" + FAILS.size() + ": " + String.join("; ", FAILS));
    }
}
