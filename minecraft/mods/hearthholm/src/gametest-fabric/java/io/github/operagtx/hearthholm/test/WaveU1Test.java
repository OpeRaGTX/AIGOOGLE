package io.github.operagtx.hearthholm.test;

import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.LampPostBlock;
import io.github.operagtx.hearthholm.block.LitLanternBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.council.BlueprintFacts;
import io.github.operagtx.hearthholm.town.cosy.Housewarming;
import io.github.operagtx.hearthholm.town.cosy.PenFarm;
import io.github.operagtx.hearthholm.town.cosy.PetRecord;
import io.github.operagtx.hearthholm.town.cosy.Pets;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave U1 «Cosy»: pollinating bees (+1 produce, exactly one seed to replant), the pen farm blueprint (the herder works
 * over the fence, all gates stay shut), housewarming, evening lights, family pets (food, raid help, retreat, care).
 */
final class WaveU1Test {
    private static final List<String> FAILS = new ArrayList<>();
    private static BlockPos HOUSE0;   // house box corner (relative offsets from O)
    private static final List<UUID> FAMILY = new ArrayList<>();

    private WaveU1Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("U1 FAIL: " + m);
        }
    }

    private static int count(List<ItemStack> l, Item it) {
        int n = 0;
        for (ItemStack s : l) if (s.is(it)) n += s.getCount();
        return n;
    }

    private static void bedAt(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static SettlerEntity adult(ServerLevel sl, Settlement st, int nameIdx, boolean female, BlockPos pos, long day) {
        SettlerProfile profile = new SettlerProfile(nameIdx, female, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 7), List.of(Hearthholm.id("hardworking")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(day));
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static BuildingRecord houseRecord(Settlement st) {
        for (BuildingRecord b : st.buildings)
            for (BlockPos bed : b.beds()) if (bed.equals(HOUSE0.offset(1, 0, 2))) return b;
        return null;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        p.getAbilities().mayfly = true;   // hover: the shot keeps its angle
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
        double dx = tx - x, dy = ty - y, dz = tz - z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    private static void clearHud(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("U1 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        ctx.waitTicks(40);   // the cosy tick marks the town's lived-in houses (old-save rule) first

        // ---- 0. numbers, old houses marked silently -------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(Balance.APIARY_POLLINATION_INTERVAL_TICKS == 200 && Balance.APIARY_MAX_HIVES == 6 && Balance.APIARY_CROPS_PER_HIVE == 3
                    && Balance.POLLINATED_BONUS == 1, "U1 apiary numbers");
            check(st.housewarmInit, "the lived-in houses of an existing town are marked once, silently");
            check(ModBlocks.LAMP_POST.defaultBlockState().getValue(LampPostBlock.LIT)
                    && ModBlocks.HANGING_LANTERN.defaultBlockState().getValue(LitLanternBlock.LIT), "lamps default to lit (old saves keep shining)");
        });

        // ---- 1. bees ----------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos marker = O.offset(-14, 0, -10), hive = O.offset(-12, 0, -10);
            l.setBlock(marker, ModBlocks.APIARY_MARKER.defaultBlockState(), 3);
            SettlementService.onWorkSitePlaced(l, marker, player(s));
            l.setBlock(hive, Blocks.BEEHIVE.defaultBlockState(), 3);
            for (int dx = -2; dx <= 2; dx++) for (int dz = 1; dz <= 2; dz++) {
                BlockPos g = hive.offset(dx, -1, dz);
                l.setBlock(g, Blocks.FARMLAND.defaultBlockState(), 2);
                l.setBlock(g.above(), Blocks.WHEAT.defaultBlockState(), 3);
            }
            Bee bee = EntityTypes.BEE.create(l, EntitySpawnReason.COMMAND);
            if (bee != null) { bee.snapTo(hive.getX() + 0.5, hive.getY() + 2, hive.getZ() + 0.5, 0f, 0f); l.addFreshEntity(bee); }
            io.github.operagtx.hearthholm.settlement.ApiaryEcology.tick(l, st);
            var active = io.github.operagtx.hearthholm.settlement.ApiaryEcology.activeHives(st);
            check(active.contains(hive), "the hive counts as active after a pulse, got " + active);
            int grown = 0;
            for (int dx = -2; dx <= 2; dx++) for (int dz = 1; dz <= 2; dz++) {
                BlockState c = l.getBlockState(hive.offset(dx, 0, dz));
                if (c.getBlock() instanceof CropBlock cb) grown += cb.getAge(c);
            }
            check(grown == Balance.APIARY_CROPS_PER_HIVE, "one pulse grows " + Balance.APIARY_CROPS_PER_HIVE + " crops one step, got " + grown);

            // a pollinated wheat harvest: exactly one seed (the replant) and one extra wheat
            BlockPos crop = hive.offset(0, 0, 1);
            BlockState ripe = ((CropBlock) Blocks.WHEAT).getStateForAge(7);
            List<ItemStack> base = new ArrayList<>(Block.getDrops(ripe, l, crop, null));
            int wheat0 = count(base, Items.WHEAT), seeds0 = count(base, Items.WHEAT_SEEDS);
            List<ItemStack> drops = new ArrayList<>();
            for (ItemStack d : base) drops.add(d.copy());
            int renown0 = st.renown;
            boolean pol = io.github.operagtx.hearthholm.settlement.ApiaryEcology.pollinatedHarvest(st, crop, drops, Items.WHEAT_SEEDS);
            log("U1 bees: wheat " + wheat0 + "->" + count(drops, Items.WHEAT) + " seeds " + seeds0 + "->" + count(drops, Items.WHEAT_SEEDS));
            check(pol, "a crop by an active hive is pollinated");
            check(count(drops, Items.WHEAT_SEEDS) == 1, "pollinated wheat keeps exactly one seed, got " + count(drops, Items.WHEAT_SEEDS));
            check(count(drops, Items.WHEAT) == wheat0 + Balance.POLLINATED_BONUS, "pollinated wheat gives +1 wheat");
            check(st.stats.getOrDefault("pollinated", 0) >= 1 && st.renown >= renown0, "pollinated harvests are counted");
            // root crop: the produce is the seed, everything stays plus the bonus
            BlockState carrots = ((CropBlock) Blocks.CARROTS).getStateForAge(7);
            List<ItemStack> cd = new ArrayList<>(Block.getDrops(carrots, l, crop, null));
            int c0 = count(cd, Items.CARROT);
            io.github.operagtx.hearthholm.settlement.ApiaryEcology.pollinatedHarvest(st, crop, cd, Items.CARROT);
            check(count(cd, Items.CARROT) == c0 + 1, "pollinated carrots keep all and get +1, " + c0 + "->" + count(cd, Items.CARROT));
            // far away: not pollinated, drops untouched
            List<ItemStack> far = new ArrayList<>(Block.getDrops(ripe, l, O.offset(20, 0, 20), null));
            int farSeeds = count(far, Items.WHEAT_SEEDS);
            check(!io.github.operagtx.hearthholm.settlement.ApiaryEcology.pollinatedHarvest(st, O.offset(30, 0, 30), far, Items.WHEAT_SEEDS)
                    && count(far, Items.WHEAT_SEEDS) == farSeeds, "a crop far from the hives is unchanged");
        });

        // ---- 2. pen farm ------------------------------------------------------------------------------------------
        final BlockPos stake = O.offset(-2, 0, -30);
        final UUID[] herderId = new UUID[1];
        final List<BlockPos> gates = new ArrayList<>();
        final int[] gateOpen = {0}, inPen = {0};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("pen_farm"));
            check(bp != null, "pen_farm blueprint loads");
            if (bp == null) return;
            check(bp.width() == 21 && bp.depth() == 15 && bp.height() == 13, "the barn is 21x15x13, got " + bp.width() + "x" + bp.depth() + "x" + bp.height());
            check(BlueprintLibrary.isUnlocked(bp.id(), 0, List.of()), "pen_farm is open from the start");
            check(!BlueprintFacts.allowed(bp.id()), "the council does not raise a pen farm");
            BlockPos a = bp.toWorld(stake, Direction.SOUTH, 0, 0, 0), b = bp.toWorld(stake, Direction.SOUTH, bp.width() - 1, 0, bp.depth() - 1);
            for (int x = Math.min(a.getX(), b.getX()) - 2; x <= Math.max(a.getX(), b.getX()) + 2; x++)
                for (int z = Math.min(a.getZ(), b.getZ()) - 2; z <= Math.max(a.getZ(), b.getZ()) + 2; z++) {
                    for (int y = a.getY() - 3; y < a.getY(); y++) l.setBlock(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState(), 2);
                    l.setBlock(new BlockPos(x, a.getY(), z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int y = a.getY() + 1; y <= a.getY() + 14; y++) l.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            G2ArtPreview.place(l, bp, stake);
            BlockPos m = bp.toWorld(stake, Direction.SOUTH, 10, 1, 7);
            check(l.getBlockState(m).is(ModBlocks.HERD_MARKER), "the pasture marker stands in the walkway, got " + l.getBlockState(m));
            SettlementService.onWorkSitePlaced(l, m, null);
            boolean zoned = PenFarm.onFinished(l, st, bp, stake, Direction.SOUTH);
            check(zoned && l.getBlockEntity(m) instanceof WorkSiteBlockEntity w && w.hasZone(), "the finished pen farm sets the pasture zone");
            for (int z : new int[]{5, 9}) for (int x : new int[]{2, 7, 12, 17}) gates.add(bp.toWorld(stake, Direction.SOUTH, x, 1, z));
            for (BlockPos g : gates) check(l.getBlockState(g).getBlock() instanceof FenceGateBlock, "gate at " + g);
            // the stalls are bare floor under a roof: nothing an animal could jump on to get over a fence
            int clutter = 0, roofGaps = 0;
            for (int z = 1; z <= 13; z++) for (int x = 1; x <= 19; x++) {
                boolean penCell = (z <= 4 || z >= 10) && x % 5 != 0;
                if (penCell && !l.getBlockState(bp.toWorld(stake, Direction.SOUTH, x, 1, z)).isAir()) clutter++;
                boolean roofed = false;
                for (int y = 4; y <= 12 && !roofed; y++) roofed = !l.getBlockState(bp.toWorld(stake, Direction.SOUTH, x, y, z)).isAir();
                if (!roofed) roofGaps++;
            }
            check(clutter == 0, "the stalls hold nothing to climb on, cluttered cells=" + clutter);
            check(roofGaps == 0, "the barn is roofed over every cell, gaps=" + roofGaps);
            if (l.getBlockEntity(m) instanceof WorkSiteBlockEntity w) {
                w.setOption("animal", 1); w.setOption("herd_limit", 4);   // sheep
                w.setOption("animal", 0); w.setOption("herd_limit", 4);   // cows
            }
            // two sheep and two cows in four different pens
            int[][] pens = {{2, 2}, {7, 2}, {12, 11}, {17, 11}};
            for (int i = 0; i < pens.length; i++) {
                BlockPos p = bp.toWorld(stake, Direction.SOUTH, pens[i][0], 1, pens[i][1]);
                var e = (i < 2 ? EntityTypes.SHEEP : EntityTypes.COW).create(l, EntitySpawnReason.COMMAND);
                if (e == null) continue;
                e.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
                e.setPersistenceRequired();
                l.addFreshEntity(e);
            }
            BlockPos walk = bp.toWorld(stake, Direction.SOUTH, 3, 1, 7);
            SettlerEntity h = adult(l, st, 21, false, walk, SettlementService.day(l));
            h.setProfession(Professions.HERDER);
            h.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.SHEARS));
            h.store(new ItemStack(Items.WHEAT, 16));
            herderId[0] = h.getUUID();
            look(player(s), m.getX() - 19.0, m.getY() + 5.0, m.getZ() - 15.0, m.getX() + 0.5, m.getY() + 2.0, m.getZ() - 2.0);
        });
        ctx.waitTicks(20);
        clearHud(ctx);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_u1_barn");
        Blueprint pen = BlueprintLibrary.get(Hearthholm.id("pen_farm"));
        boolean sheared = false;
        for (int i = 0; i < 120 && pen != null; i++) {   // up to 2400 ticks
            ctx.waitTicks(20);
            final boolean[] got = {false};
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                for (BlockPos g : gates) if (l.getBlockState(g).getBlock() instanceof FenceGateBlock && l.getBlockState(g).getValue(FenceGateBlock.OPEN)) gateOpen[0]++;
                if (l.getEntity(herderId[0]) instanceof SettlerEntity h) {
                    BlockPos hp = h.blockPosition();
                    for (int z = 0; z < 15; z++) for (int x = 0; x < 21; x++) {
                        boolean penCell = (z >= 1 && z <= 4 || z >= 10 && z <= 13) && x % 5 != 0;
                        if (penCell && pen.toWorld(stake, Direction.SOUTH, x, 1, z).equals(hp)) inPen[0]++;
                    }
                }
                for (Sheep sh : l.getEntitiesOfClass(Sheep.class, new net.minecraft.world.phys.AABB(stake).inflate(30))) if (sh.isSheared()) got[0] = true;
            });
            if (got[0]) { sheared = true; break; }
        }
        log("U1 pen farm: sheared=" + sheared + " gateOpenSamples=" + gateOpen[0] + " herderInPen=" + inPen[0]);
        check(sheared, "the herder shears a sheep over the fence");
        check(gateOpen[0] == 0, "no pen gate is ever opened (rule 4), open samples=" + gateOpen[0]);
        check(inPen[0] == 0, "the herder never stands inside a pen, samples=" + inPen[0]);
        sp.getServer().runOnServer(s -> {   // inside: from the west doorway along the walkway
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("pen_farm"));
            BlockPos m = bp.toWorld(stake, Direction.SOUTH, 10, 1, 7);
            look(player(s), m.getX() - 8.5, m.getY() + 0.2, m.getZ() + 0.5, m.getX() + 6.0, m.getY() + 0.6, m.getZ() + 0.5);
        });
        clearHud(ctx);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_u1_pen_farm");

        // ---- 3. housewarming --------------------------------------------------------------------------------------
        sp.getServer().runCommand("time set 6000");
        final int[] renownBefore = {0};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            HOUSE0 = O.offset(16, 0, -11);
            BlockState planks = Blocks.OAK_PLANKS.defaultBlockState(), spruce = Blocks.SPRUCE_PLANKS.defaultBlockState();
            box(l, 16, 0, -11, 22, 3, -6, planks, spruce);
            door(l, O.offset(19, 0, -6));
            bedAt(l, HOUSE0.offset(1, 0, 1));
            bedAt(l, HOUSE0.offset(3, 0, 1));
            l.setBlock(HOUSE0.offset(5, 0, 3), Blocks.CHEST.defaultBlockState(), 3);
            l.setBlock(HOUSE0.offset(5, 0, 1), Blocks.CANDLE.defaultBlockState().setValue(CandleBlock.LIT, false), 3);
            l.setBlock(HOUSE0.offset(3, 3, 3), ModBlocks.HANGING_LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true).setValue(LitLanternBlock.LIT, false), 3);
            l.setBlock(O.offset(17, 0, -4), ModBlocks.LAMP_POST.defaultBlockState().setValue(LampPostBlock.LIT, false), 3);   // by the door
            l.setBlock(O.offset(-6, 0, 18), ModBlocks.LAMP_POST.defaultBlockState().setValue(LampPostBlock.LIT, false), 3);   // street
            l.setBlock(O.offset(-8, 0, 18), Blocks.CAMPFIRE.defaultBlockState(), 3);
            long day = SettlementService.day(l);
            FAMILY.clear();
            FAMILY.add(adult(l, st, 31, false, HOUSE0.offset(2, 0, 3), day).getUUID());
            FAMILY.add(adult(l, st, 32, true, HOUSE0.offset(3, 0, 3), day).getUUID());
            st.rescan(l);
            BuildingRecord house = houseRecord(st);
            check(house != null && house.is(BuildingRecord.HOUSING), "the test house is a house");
            if (house != null) {
                List<BlockPos> beds = house.beds();
                for (int i = 0; i < FAMILY.size() && i < beds.size(); i++) st.resident(FAMILY.get(i)).bed = beds.get(i);
            }
            renownBefore[0] = st.renown;
        });
        ctx.waitTicks(40);   // the house is seen lived in during the day
        sp.getServer().runCommand("time set 11300");   // the housewarming window, after the R4 workday (ends at 11160)
        boolean done = false;
        i0 = 0;
        for (int i = 0; i < 100 && !done; i++) {   // up to 2000 ticks
            ctx.waitTicks(20);
            final boolean[] d = {false};
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                BuildingRecord h = houseRecord(st);
                d[0] = h != null && st.housewarmed.contains(h.anchor());
                if (Housewarming.active(st) && i0 == 0) {
                    i0 = 1;
                    look(player(s), HOUSE0.getX() + 7.5, HOUSE0.getY() + 3.5, HOUSE0.getZ() + 13.0, HOUSE0.getX() + 3.5, HOUSE0.getY() + 1, HOUSE0.getZ() + 6.5);
                }
            });
            done = d[0];
            if (!done && i == 45) {
                clearHud(ctx);
                ctx.takeScreenshot("hh_u1_housewarming");
            }
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BuildingRecord h = houseRecord(st);
            check(h != null && st.housewarmed.contains(h.anchor()), "the new house had its housewarming");
            int gifts = 0;
            if (l.getBlockEntity(HOUSE0.offset(5, 0, 3)) instanceof Container c)
                for (int i = 0; i < c.getContainerSize(); i++) if (!c.getItem(i).isEmpty()) gifts += c.getItem(i).getCount();
            log("U1 housewarming: gifts in the house chest=" + gifts + " renown " + renownBefore[0] + "->" + st.renown + " count=" + st.stats.getOrDefault("housewarmings", 0));
            check(gifts >= 1, "the guests leave gifts in the house chest");
            int hostsHappy = 0;
            for (UUID u : FAMILY) if (l.getEntity(u) instanceof SettlerEntity e && e.hasThought("housewarming_host")) hostsHappy++;
            check(hostsHappy == FAMILY.size(), "both new residents get the housewarming thought, got " + hostsHappy);
            boolean chron = st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_HOUSEWARMING.equals(c.kind()));
            check(chron, "the housewarming is in the chronicle");
            if (st.tier().index() <= 1) check(st.renown - renownBefore[0] >= Balance.HOUSEWARMING_EARLY_RENOWN, "early towns earn renown for a housewarming");
            check(h == null || !Housewarming.startNow(l, st, h), "a house never has a second housewarming");
        });

        // ---- 4. evening lights -----------------------------------------------------------------------------------
        sp.getServer().runCommand("time set 11600");
        boolean homeLit = false;
        for (int i = 0; i < 40 && !homeLit; i++) {   // up to 800 ticks for the family to light its candles
            ctx.waitTicks(20);
            final boolean[] lit = {false};
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                lit[0] = l.getBlockState(HOUSE0.offset(5, 0, 1)).getValue(CandleBlock.LIT)
                        && l.getBlockState(HOUSE0.offset(3, 3, 3)).getValue(LitLanternBlock.LIT);
            });
            homeLit = lit[0];
        }
        check(homeLit, "the family lights its own candle and lantern in the evening");
        sp.getServer().runCommand("time set 13600");   // after the round: everything in town glows
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            BlockPos street = O.offset(-6, 0, 18);
            check(l.getBlockState(street).getValue(LampPostBlock.LIT), "the street lamp is lit at night");
            check(l.getBrightness(LightLayer.BLOCK, street) == 15, "a lit lamp gives light 15, got " + l.getBrightness(LightLayer.BLOCK, street));
            check(l.getBlockState(O.offset(17, 0, -4)).getValue(LampPostBlock.LIT), "the lamp by the door is lit");
            look(player(s), HOUSE0.getX() + 7.5, HOUSE0.getY() + 2.6, HOUSE0.getZ() + 12.5, HOUSE0.getX() + 2.0, HOUSE0.getY() + 1.0, HOUSE0.getZ() + 5.0);
        });
        sp.getServer().runCommand("time set 18000");
        ctx.waitTicks(30);
        clearHud(ctx);
        ctx.takeScreenshot("hh_u1_lights");
        sp.getServer().runCommand("time set 2000");   // past dawn: whatever still burns goes out
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            BlockPos street = O.offset(-6, 0, 18);
            check(!l.getBlockState(street).getValue(LampPostBlock.LIT), "the street lamp is out in the day");
            check(l.getBrightness(LightLayer.BLOCK, street) < 15, "an unlit lamp gives no light");
            check(!l.getBlockState(HOUSE0.offset(5, 0, 1)).getValue(CandleBlock.LIT), "the candle is out in the day");
            check(l.getBlockState(O.offset(-8, 0, 18)).getValue(CampfireBlock.LIT), "campfires are never touched");
            // the player toggles a lamp with an empty hand
            BlockPos lamp = O.offset(17, 0, -4);
            LitLanternBlock.toggle(l.getBlockState(lamp), l, lamp, LampPostBlock.LIT);
            check(l.getBlockState(lamp).getValue(LampPostBlock.LIT), "a lamp toggles on");
        });

        // ---- 5. pets ----------------------------------------------------------------------------------------------
        sp.getServer().runCommand("time set 11300");   // after work (R4: the workday ends at 11160), before bed: the family has spare time for the pet
        final UUID[] cat = new UUID[1], dog = new UUID[1], zombie = new UUID[1];
        final int[] savedChance = {Balance.PET_CHANCE_PCT, Balance.PET_MIN_DAYS};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BuildingRecord h = houseRecord(st);
            if (h == null) return;
            Balance.PET_CHANCE_PCT = 100;
            Balance.PET_MIN_DAYS = 0;
            int day = (int) SettlementService.day(l);
            st.pets.clear();
            check(Pets.families(st).containsKey(h.anchor()), "the two residents of the house are a family");
            Pets.daily(l, st, day + 1);
            PetRecord r = st.pets.stream().filter(p -> p.home().equals(h.anchor())).findFirst().orElse(null);
            check(r != null, "the family takes in a pet");
            if (r == null) return;
            cat[0] = r.entity();
            var e = l.getEntity(r.entity());
            check(e instanceof TamableAnimal t && t.isTame() && t.getCustomName() != null && e.entityTags().contains(Pets.TAG), "the pet is tame, named and tagged");
            check(e instanceof TamableAnimal t2 && t2.getOwner() != null && FAMILY.contains(t2.getOwner().getUUID()), "the pet's owner is the head of the family");
            check(st.pets.size() <= Math.min(Balance.PET_MAX_TOWN, Math.max(1, Pets.families(st).size() / 2 + (Pets.families(st).size() == 1 ? 1 : 0))), "town pet cap");
            // food: one fish or meat a day from the warehouse
            BlockPos chest = O.offset(11, 0, 2);
            if (l.getBlockEntity(chest) instanceof Container c) { c.setItem(20, new ItemStack(Items.COD, 2)); c.setItem(21, new ItemStack(Items.BEEF, 2)); }
            Pets.daily(l, st, day + 2);
            PetRecord fed = Pets.record(st, r.entity());
            check(fed != null && fed.lastFedDay() == day + 2, "the pet is fed from the warehouse");
            boolean thought = false;
            for (UUID u : FAMILY) if (l.getEntity(u) instanceof SettlerEntity se && se.hasThought("pet_fed")) thought = true;
            check(thought, "a fed pet cheers the family");
            if (l.getBlockEntity(chest) instanceof Container c) { c.setItem(20, ItemStack.EMPTY); c.setItem(21, ItemStack.EMPTY); }
            // residents never hurt pets
            if (e instanceof TamableAnimal t && l.getEntity(FAMILY.getFirst()) instanceof SettlerEntity se) {
                float hp = t.getHealth();
                t.hurtServer(l, l.damageSources().mobAttack(se), 4f);
                check(t.getHealth() >= hp, "a resident's blow does not hurt the pet");
            }
            // a dog for the raid part
            ResidentRecord head = st.resident(FAMILY.getFirst());
            TamableAnimal d = Pets.spawnPet(l, st, h.anchor(), head, day + 2, PetRecord.DOG);
            check(d instanceof Wolf, "a dog spawns");
            if (d == null) return;
            dog[0] = d.getUUID();
            st.raid.phase = RaidState.ACTIVE;
            Zombie z = EntityTypes.ZOMBIE.create(l, EntitySpawnReason.COMMAND);
            if (z != null) {
                BlockPos zp = h.anchor().offset(0, 0, 9);
                z.snapTo(zp.getX() + 0.5, O.getY(), zp.getZ() + 0.5, 0f, 0f);
                z.setPersistenceRequired();
                l.addFreshEntity(z);
                zombie[0] = z.getUUID();
            }
            Pets.tick(l, st);
            check(d.getTarget() != null && d.getTarget().getUUID().equals(zombie[0]), "in a raid the dog goes for the raider near its house");
            d.setHealth(d.getMaxHealth() * 0.3f);
        });
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (dog[0] == null) return;
            Pets.tick(l, st);
            if (l.getEntity(dog[0]) instanceof Wolf d) {
                check(Pets.retreating(d), "a badly hurt dog backs off");
                check(d.getTarget() == null, "a retreating dog drops its target");
            }
            if (zombie[0] != null && l.getEntity(zombie[0]) != null) l.getEntity(zombie[0]).discard();
            st.raid.phase = RaidState.NONE;
        });
        boolean healed = false;
        for (int i = 0; i < 40 && !healed && dog[0] != null; i++) {   // up to 800 ticks for the family to tend the dog
            ctx.waitTicks(20);
            final boolean[] h = {false};
            sp.getServer().runOnServer(s -> {
                if (s.overworld().getEntity(dog[0]) instanceof Wolf d) h[0] = d.getHealth() > d.getMaxHealth() * 0.3f + 1f;
            });
            healed = h[0];
        }
        check(healed, "the family tends the wounded dog");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            if (cat[0] != null && l.getEntity(cat[0]) != null) {
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                check(Pets.onUseEntity(p, l, InteractionHand.MAIN_HAND, l.getEntity(cat[0]), null) == InteractionResult.SUCCESS, "right-click shows the pet's info");
                // the pet dies: the family grieves and takes no new pet for a while
                var c = l.getEntity(cat[0]);
                ((TamableAnimal) c).kill(l);
                BuildingRecord h = houseRecord(st);
                check(Pets.record(st, cat[0]) == null, "a dead pet leaves the records");
                check(h != null && st.petGrief.containsKey(Long.toString(h.anchor().asLong())), "the family grieves");
                boolean sad = false;
                for (UUID u : FAMILY) if (l.getEntity(u) instanceof SettlerEntity se && se.hasThought("pet_lost")) sad = true;
                check(sad, "the family misses the pet");
            }
            // codec: pets, housewarmed and the init flag survive
            var enc = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, st).getOrThrow();
            Settlement back = Settlement.CODEC.parse(JsonOps.INSTANCE, enc).getOrThrow();
            check(back.pets.size() == st.pets.size() && back.housewarmed.equals(st.housewarmed) && back.housewarmInit
                    && back.petGrief.equals(st.petGrief), "U1 fields survive the codec");
            Balance.PET_CHANCE_PCT = savedChance[0];
            Balance.PET_MIN_DAYS = savedChance[1];
        });
        sp.getServer().runCommand("time set 1000");

        log("U1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " -> " + String.join("; ", FAILS)));
        if (!FAILS.isEmpty()) throw new AssertionError("U1 fails=" + FAILS.size() + ": " + String.join("; ", FAILS));
    }

    private static int i0;
}
