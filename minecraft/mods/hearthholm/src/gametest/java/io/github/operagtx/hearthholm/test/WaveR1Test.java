package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave R1 «Crafts»: the smith smelts the miner's ore in real furnaces (and slowly at the anvil without one), the lumberjack
 * burns logs above the stake limit into charcoal (saplings, then sticks, then logs as fuel), the carpenter works leather
 * (hides into leather, armour for bare fighters), the archer fletches arrows.
 */
final class WaveR1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveR1Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("R1 FAIL: " + m);
        }
    }

    private static SettlerEntity adult(ServerLevel sl, Settlement st, int nameIdx, BlockPos pos, io.github.operagtx.hearthholm.core.Profession prof) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 7), List.of(Hearthholm.id("hardworking")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(SettlementService.day(sl)));
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        e.setProfession(prof);
        return e;
    }

    private static int stockOf(MinecraftServer s, Item it) {
        Settlement st = town(s);
        return Storage.count(Storage.resolve(s.overworld(), st.storagePositions()), x -> x.is(it));
    }

    private static int stockOf(MinecraftServer s, java.util.function.Predicate<ItemStack> p) {
        Settlement st = town(s);
        return Storage.count(Storage.resolve(s.overworld(), st.storagePositions()), p);
    }

    private static void give(MinecraftServer s, ItemStack... stacks) {
        Settlement st = town(s);
        var storage = Storage.resolve(s.overworld(), st.storagePositions());
        for (ItemStack it : stacks) {
            ItemStack rest = Storage.insert(storage, it);
            check(rest.isEmpty(), "warehouse took " + it);
        }
    }

    private static void take(MinecraftServer s, java.util.function.Predicate<ItemStack> p) {
        Settlement st = town(s);
        var storage = Storage.resolve(s.overworld(), st.storagePositions());
        while (!Storage.take(storage, p, 64).isEmpty()) { }
    }

    private static boolean lit(ServerLevel l, BlockPos p) {
        return l.getBlockState(p).hasProperty(AbstractFurnaceBlock.LIT) && l.getBlockState(p).getValue(AbstractFurnaceBlock.LIT);
    }

    private static String kiln(ServerLevel l, BlockPos p) {
        if (!(l.getBlockEntity(p) instanceof AbstractFurnaceBlockEntity f)) return "none";
        return f.getItem(0) + "|" + f.getItem(1) + "|" + f.getItem(2) + (lit(l, p) ? " lit" : "");
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
        double dx = tx - x, dy = ty - y, dz = tz - z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("R1 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        int pile0 = Balance.KILN_COLLECT_PILE, fetch0 = Balance.KILN_FETCH_MAX, scan0 = Balance.KILN_SCAN_TICKS;
        Balance.KILN_COLLECT_PILE = 2;   // test pace: take results out early and fetch small loads
        Balance.KILN_FETCH_MAX = 8;
        Balance.KILN_SCAN_TICKS = 40;
        final BlockPos[] at = new BlockPos[6];   // anvil, furnace, blast furnace, charcoal furnace
        final UUID[] ids = new UUID[5];          // smith, lumberjack, carpenter, archer, guard
        final int[] logs0 = new int[1];

        // ---- 0. numbers, catalogue, stake option ------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            check(Workshop.forItem(Items.LEATHER_CHESTPLATE) == Workshop.CARPENTRY && Workshop.forItem(Items.SADDLE) == Workshop.CARPENTRY
                    && Workshop.forItem(Items.LEATHER) == Workshop.CARPENTRY, "the carpenter works leather (catalogue)");
            check(io.github.operagtx.hearthholm.entity.ai.jobs.SmithJob.ore(new ItemStack(Items.RAW_IRON))
                    && io.github.operagtx.hearthholm.entity.ai.jobs.SmithJob.ore(new ItemStack(Items.DEEPSLATE_GOLD_ORE))
                    && !io.github.operagtx.hearthholm.entity.ai.jobs.SmithJob.ore(new ItemStack(Items.IRON_INGOT)), "what counts as ore");
            if (s.overworld().getBlockEntity(FOREST) instanceof WorkSiteBlockEntity w)
                check(w.type().option("log_limit") != null && w.option("log_limit") == 0, "the forest stake has a log limit, off by default");
        });

        // ---- 1. set up: smithy with furnaces, charcoal furnace, warehouse stock, the four workers ------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.councilStock.clear();
            box(l, -9, 0, -11, -2, 3, -6, Blocks.COBBLESTONE.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
            door(l, O.offset(-5, 0, -6));
            at[0] = O.offset(-7, 0, -9);
            l.setBlock(at[0], ModBlocks.SMITH_ANVIL.defaultBlockState().setValue(io.github.operagtx.hearthholm.block.HorizontalBlock.FACING, Direction.SOUTH), 3);
            at[1] = O.offset(-5, 0, -10);
            at[2] = O.offset(-4, 0, -10);
            l.setBlock(at[1], Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH), 3);
            l.setBlock(at[2], Blocks.BLAST_FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH), 3);
            l.setBlock(O.offset(-6, 2, -10), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            SettlementService.onWorkshopPlaced(l, at[0], player(s));
            st.rescan(l);
            check(io.github.operagtx.hearthholm.crafting.CraftPlanner.workshop(st, Workshop.SMITHY) != null, "the test smithy is a valid workshop");
            at[3] = FOREST.offset(3, 0, -3);
            l.setBlock(at[3], Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.WEST), 3);
            if (l.getBlockEntity(FOREST) instanceof WorkSiteBlockEntity w) w.setOption("log_limit", 1);

            take(s, x -> x.is(Items.COAL) || x.is(Items.CHARCOAL) || x.is(net.minecraft.tags.ItemTags.SAPLINGS) || x.is(Items.STICK));
            give(s, new ItemStack(Items.RAW_IRON, 8), new ItemStack(Items.RAW_GOLD, 2), new ItemStack(Items.COAL, 6),
                    new ItemStack(Items.OAK_SAPLING, 20), new ItemStack(Items.STICK, 64),
                    new ItemStack(Items.RABBIT_HIDE, 8), new ItemStack(Items.LEATHER, 16),
                    new ItemStack(Items.FLINT, 8), new ItemStack(Items.FEATHER, 8));
            logs0[0] = stockOf(s, x -> x.is(net.minecraft.tags.ItemTags.LOGS_THAT_BURN));
            log("R1 warehouse logs=" + logs0[0] + " limit=64");
            check(logs0[0] > 64 + 8, "the warehouse holds surplus logs for charcoal, got " + logs0[0]);

            ids[0] = adult(l, st, 31, O.offset(-6, 0, -8), Professions.SMITH).getUUID();
            ids[1] = adult(l, st, 32, FOREST.offset(1, 0, 0), Professions.LUMBERJACK).getUUID();
            ids[2] = adult(l, st, 33, BENCH.south(2), Professions.CARPENTER).getUUID();
            ids[3] = adult(l, st, 34, O.offset(4, 0, 10), Professions.ARCHER).getUUID();
            SettlerEntity guard = adult(l, st, 35, O.offset(6, 0, 10), Professions.GUARD);
            ids[4] = guard.getUUID();
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET})
                guard.setItemSlot(slot, ItemStack.EMPTY);
            take(s, x -> x.is(Items.IRON_CHESTPLATE));   // the guard must not find better armour than leather
        });

        // ---- 2. let them work -----------------------------------------------------------------------------------------
        boolean oreLoaded = false, ingots = false, charcoal = false, leather = false, armour = false, arrows = false, shot = false;
        int ingots0 = 0;
        final int[] snap = new int[14];
        int lowInput = -1, overfed = 0;
        sp.getServer().runOnServer(s -> snap[0] = stockOf(s, Items.IRON_INGOT));
        ingots0 = snap[0];
        for (int i = 0; i < 150; i++) {   // up to 3000 ticks
            ctx.waitTicks(20);
            final int tick = i;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                snap[1] = stockOf(s, Items.RAW_IRON);
                snap[2] = stockOf(s, Items.IRON_INGOT);
                snap[3] = stockOf(s, Items.CHARCOAL);
                snap[4] = stockOf(s, Items.RABBIT_HIDE);
                snap[5] = stockOf(s, x -> x.is(Items.LEATHER_HELMET) || x.is(Items.LEATHER_CHESTPLATE) || x.is(Items.LEATHER_LEGGINGS) || x.is(Items.LEATHER_BOOTS));
                snap[6] = l.getEntity(ids[4]) instanceof SettlerEntity g && (g.getItemBySlot(EquipmentSlot.CHEST).is(Items.LEATHER_CHESTPLATE)
                        || g.getItemBySlot(EquipmentSlot.HEAD).is(Items.LEATHER_HELMET) || g.getItemBySlot(EquipmentSlot.FEET).is(Items.LEATHER_BOOTS)
                        || g.getItemBySlot(EquipmentSlot.LEGS).is(Items.LEATHER_LEGGINGS)) ? 1 : 0;
                snap[7] = town(s).stats.getOrDefault("fletched", 0);
                snap[8] = lit(l, at[1]) || lit(l, at[2]) ? 1 : 0;
                snap[9] = stockOf(s, x -> x.is(net.minecraft.tags.ItemTags.SAPLINGS));
                snap[10] = stockOf(s, x -> x.is(net.minecraft.tags.ItemTags.LOGS_THAT_BURN));
                snap[11] = stockOf(s, Items.FLINT);
                snap[12] = town(s).stats.getOrDefault("smelted", 0);
                snap[13] = l.getBlockEntity(at[3]) instanceof AbstractFurnaceBlockEntity cf ? cf.getItem(0).getCount() : 0;
                if (tick % 10 == 0) log("R1 t=" + tick + " raw=" + snap[1] + " ingots=" + snap[2] + " charcoal=" + snap[3] + " hides=" + snap[4]
                        + " leatherArmour=" + snap[5] + " guardWears=" + snap[6] + " fletched=" + snap[7] + " saplings=" + snap[9] + " logs=" + snap[10]
                        + " | furnace " + kiln(l, at[1]) + " | blast " + kiln(l, at[2]) + " | charcoal " + kiln(l, at[3]));
            });
            if (snap[1] < 8) oreLoaded = true;
            if (snap[12] >= 2) ingots = true;   // the smith also turns ingots into goods, so count what came out of the furnaces
            if (snap[10] < 64) {   // below the stake limit the lumberjack must not feed the charcoal furnace any more
                if (lowInput >= 0 && snap[13] > lowInput) overfed++;
                lowInput = snap[13];
            }
            if (snap[3] > 0) charcoal = true;
            if (snap[4] < 4) leather = true;
            if (snap[5] > 0 || snap[6] > 0) armour = true;
            if (snap[7] >= 4) arrows = true;
            if (!shot && snap[8] == 1) {
                shot = true;
                sp.getServer().runOnServer(s -> look(player(s), at[0].getX() + 0.5, at[0].getY() + 2.2, at[0].getZ() + 3.2, at[1].getX() + 0.5, at[1].getY() + 0.4, at[1].getZ() + 0.5));
                ctx.waitTicks(10);
                ctx.takeScreenshot("hh_r1_smithy");
            }
            if (oreLoaded && ingots && charcoal && leather && armour && arrows) break;
        }
        log("R1 results: oreLoaded=" + oreLoaded + " ingots=" + ingots + " charcoal=" + charcoal + " leather=" + leather + " armour=" + armour + " arrows=" + arrows);
        check(oreLoaded, "the smith takes the raw ore out of the warehouse to the furnaces");
        check(shot, "a smithy furnace burns");
        check(ingots, "smelted ingots come back to the warehouse");
        check(charcoal, "the lumberjack's surplus logs come back as charcoal");
        check(snap[9] <= Balance.KILN_KEEP_SAPLINGS, "spare saplings burn first (warehouse keeps " + Balance.KILN_KEEP_SAPLINGS + "), got " + snap[9]);
        check(overfed == 0, "below the stake limit no more logs go into the charcoal furnace, overfed samples=" + overfed);
        check(leather, "the carpenter turns rabbit hides into leather");
        check(armour, "the carpenter sews leather armour for a bare guard");
        check(arrows, "the archer fletches arrows, fletched=" + snap[7]);
        check(snap[11] < 8, "fletching uses flint from the warehouse");

        // ---- 3. no furnace: the smith smelts slowly at the anvil when idle ----------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            l.setBlock(at[1], Blocks.AIR.defaultBlockState(), 3);
            l.setBlock(at[2], Blocks.AIR.defaultBlockState(), 3);
            take(s, x -> x.is(Items.RAW_IRON));
            snap[0] = town(s).stats.getOrDefault("smelted", 0);
            give(s, new ItemStack(Items.RAW_GOLD, 2), new ItemStack(Items.COAL, 2));
        });
        boolean pit = false;
        for (int i = 0; i < 60 && !pit; i++) {   // up to 1200 ticks
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> snap[1] = town(s).stats.getOrDefault("smelted", 0));
            if (snap[1] > snap[0]) pit = true;
        }
        log("R1 pit: smelted " + snap[0] + " -> " + snap[1]);
        check(pit, "without a furnace the smith smelts ore at the anvil");

        Balance.KILN_COLLECT_PILE = pile0;
        Balance.KILN_FETCH_MAX = fetch0;
        Balance.KILN_SCAN_TICKS = scan0;
        log("R1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
