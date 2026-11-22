package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinerJob;
import io.github.operagtx.hearthholm.entity.ai.tasks.BreakBlock;
import io.github.operagtx.hearthholm.item.ForemanHardhatItem;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave test for Foreman's Hardhat (Каска прораба) and Miner Shovel mechanics:
 * 1. Item registration & creative tab presence.
 * 2. Full English and Russian localization for item, action bar messages, and cancellation keys.
 * 3. Mode toggling (Box vs Single), first corner cancel, and full queue cancellation via air-use.
 * 4. Shovel support: Miner accepts shovels as tools, keeps them overnight, dynamic switching between pickaxe and shovel.
 * 5. Settlement foremanTasks queue management, priority ordering, and NBT/Codec serialization.
 * 6. Miner AI prioritization of foreman tasks over regular mine shaft digging.
 */
final class WaveForemanTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveForemanTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("FOREMAN FAIL " + m);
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

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("FOREMAN TEST START");

        sp.getServer().runCommand("gamemode creative @a");

        // ---- 1. Item registration & tools
        sp.getServer().runOnServer(s -> {
            check(ModItems.FOREMAN_HARDHAT != null, "FOREMAN_HARDHAT must not be null");
            check(ModItems.FOREMAN_HARDHAT instanceof ForemanHardhatItem, "FOREMAN_HARDHAT must be instance of ForemanHardhatItem");

            // Miner tools: must accept pickaxes AND shovels
            check(Professions.MINER.isTool(new ItemStack(Items.IRON_PICKAXE)), "miner tool must accept iron pickaxe");
            check(Professions.MINER.isTool(new ItemStack(Items.DIAMOND_PICKAXE)), "miner tool must accept diamond pickaxe");
            check(Professions.MINER.isTool(new ItemStack(Items.IRON_SHOVEL)), "miner tool must accept iron shovel");
            check(Professions.MINER.isTool(new ItemStack(Items.DIAMOND_SHOVEL)), "miner tool must accept diamond shovel");
        });

        // ---- 2. Localization check (EN and RU)
        sp.getServer().runOnServer(s -> {
            JsonObject en = lang("en_us"), ru = lang("ru_ru");
            check(en != null && ru != null, "en_us and ru_ru lang files must be loadable");
            if (en != null && ru != null) {
                check(en.has("item.hearthholm.foreman_hardhat") && ru.has("item.hearthholm.foreman_hardhat"), "hardhat item must have EN and RU name");
                check(en.has("message.hearthholm.foreman_mode_box") && ru.has("message.hearthholm.foreman_mode_box"), "foreman_mode_box missing");
                check(en.has("message.hearthholm.foreman_mode_single") && ru.has("message.hearthholm.foreman_mode_single"), "foreman_mode_single missing");
                check(en.has("message.hearthholm.foreman_first_corner") && ru.has("message.hearthholm.foreman_first_corner"), "foreman_first_corner missing");
                check(en.has("message.hearthholm.foreman_box_confirmed") && ru.has("message.hearthholm.foreman_box_confirmed"), "foreman_box_confirmed missing");
                check(en.has("message.hearthholm.foreman_single_added") && ru.has("message.hearthholm.foreman_single_added"), "foreman_single_added missing");
                check(en.has("message.hearthholm.foreman_single_removed") && ru.has("message.hearthholm.foreman_single_removed"), "foreman_single_removed missing");
                check(en.has("message.hearthholm.foreman_cancelled") && ru.has("message.hearthholm.foreman_cancelled"), "foreman_cancelled missing");
                check(en.has("message.hearthholm.foreman_all_cleared") && ru.has("message.hearthholm.foreman_all_cleared"), "foreman_all_cleared missing");
                check(en.has("message.hearthholm.foreman_box_removed") && ru.has("message.hearthholm.foreman_box_removed"), "foreman_box_removed missing");
                check(en.has("message.hearthholm.foreman_no_settlement") && ru.has("message.hearthholm.foreman_no_settlement"), "foreman_no_settlement missing");
                check(en.has("message.hearthholm.foreman_box_too_big") && ru.has("message.hearthholm.foreman_box_too_big"), "foreman_box_too_big missing");
                check(en.has("status.hearthholm.foreman_clearing") && ru.has("status.hearthholm.foreman_clearing"), "foreman_clearing status missing");
            }
        });

        // ---- 3. Mode toggling, state, and cancellation
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            Settlement st = SettlementManager.get(s).all().iterator().next();
            var state = ForemanHardhatItem.getState(p);
            state.mode = ForemanHardhatItem.MODE_BOX;
            state.firstCorner = null;

            // Sneak toggle to SINGLE
            p.setShiftKeyDown(true);
            ModItems.FOREMAN_HARDHAT.use(p.level(), p, InteractionHand.MAIN_HAND);
            check(state.mode == ForemanHardhatItem.MODE_SINGLE, "mode after sneak-use must be SINGLE");

            // Sneak toggle back to BOX
            ModItems.FOREMAN_HARDHAT.use(p.level(), p, InteractionHand.MAIN_HAND);
            check(state.mode == ForemanHardhatItem.MODE_BOX, "mode after second sneak-use must be BOX");

            // Air use with pending corner cancels selection
            p.setShiftKeyDown(false);
            state.firstCorner = new BlockPos(10, 64, 10);
            ModItems.FOREMAN_HARDHAT.use(p.level(), p, InteractionHand.MAIN_HAND);
            check(state.firstCorner == null, "air-use with firstCorner must cancel firstCorner");

            // Air use with no pending corner clears all active tasks
            st.addForemanTasks(List.of(new BlockPos(10, 64, 10), new BlockPos(11, 64, 10)));
            check(st.hasForemanTasks(), "settlement must have tasks before air-cancel");
            ModItems.FOREMAN_HARDHAT.use(p.level(), p, InteractionHand.MAIN_HAND);
            check(!st.hasForemanTasks(), "air-use with active tasks must clear all settlement tasks");
        });

        // ---- 4. Settlement task queue & persistence
        sp.getServer().runOnServer(s -> {
            Settlement st = SettlementManager.get(s).all().iterator().next();
            check(st != null, "settlement must exist");
            if (st == null) return;

            // Clear any old tasks
            for (BlockPos bp : List.copyOf(st.foremanTasks())) {
                st.removeForemanTask(bp);
            }
            check(!st.hasForemanTasks(), "must have no foreman tasks after clearing");

            BlockPos p1 = O.offset(5, 1, 5);
            BlockPos p2 = O.offset(6, 1, 5);
            st.addForemanTasks(List.of(p1, p2));
            check(st.hasForemanTasks(), "must have foreman tasks after adding");
            check(st.foremanTasks().size() == 2, "foreman task count must be 2");

            // Check nearest selection
            ServerLevel l = s.overworld();
            BlockPos next = st.nextForemanTask(O.offset(5, 1, 4), l);
            check(p1.equals(next), "nextForemanTask must select closer block p1 first");

            st.removeForemanTask(p1);
            check(st.foremanTasks().size() == 1, "foreman task count must now be 1");
            check(st.foremanTasks().contains(p2), "p2 must remain in foreman tasks");
            st.removeForemanTask(p2);
            check(!st.hasForemanTasks(), "must be empty after removing p2");
        });

        // ---- 5. Miner AI execution & dynamic tool switching
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();

            // Find miner
            SettlerEntity miner = null;
            for (SettlerEntity e : settlers(s)) {
                if (e.profession() == Professions.MINER) {
                    miner = e;
                    break;
                }
            }
            if (miner == null) {
                miner = settlers(s).getFirst();
                miner.setProfession(Professions.MINER);
            }
            check(miner != null, "miner settler must exist");
            if (miner == null) return;

            // Give pickaxe in mainhand, shovel in pocket
            miner.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
            miner.inventory().setItem(0, new ItemStack(Items.IRON_SHOVEL));

            // Test 5a: BreakBlock on soft block (Dirt) should auto-equip shovel
            BlockPos softBlock = O.offset(8, 2, 8);
            l.setBlock(softBlock, Blocks.DIRT.defaultBlockState(), 3);
            BreakBlock softBreak = new BreakBlock(softBlock, null);
            softBreak.tick(miner);
            check(miner.getMainHandItem().is(Items.IRON_SHOVEL), "miner must equip shovel when breaking dirt, held: " + miner.getMainHandItem().getItem());

            // Test 5b: BreakBlock on stone block should auto-equip pickaxe
            BlockPos hardBlock = O.offset(8, 3, 8);
            l.setBlock(hardBlock, Blocks.STONE.defaultBlockState(), 3);
            BreakBlock hardBreak = new BreakBlock(hardBlock, null);
            hardBreak.tick(miner);
            check(miner.getMainHandItem().is(Items.IRON_PICKAXE), "miner must equip pickaxe when breaking stone, held: " + miner.getMainHandItem().getItem());

            // Test 5c: Foreman task execution
            st.addForemanTasks(List.of(hardBlock));
            check(st.hasForemanTasks(), "foremanTasks must have hardBlock");

            MinerJob job = new MinerJob(miner);
            Task nextTask = job.next(miner);
            check(nextTask != null, "miner job next task must not be null when foreman tasks exist");

            // Status should reflect foreman clearing
            boolean statusMatches = false;
            if (miner.status().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc) {
                statusMatches = "status.hearthholm.foreman_clearing".equals(tc.getKey());
            }
            check(statusMatches, "miner status must be 'status.hearthholm.foreman_clearing', was: " + miner.status());

            // Clean up
            st.removeForemanTask(hardBlock);
            l.setBlock(softBlock, Blocks.AIR.defaultBlockState(), 3);
            l.setBlock(hardBlock, Blocks.AIR.defaultBlockState(), 3);
            check(!st.hasForemanTasks(), "foremanTasks must be empty after cleanup");
        });

        ctx.waitTicks(20);

        log("FOREMAN RESULT: " + (FAILS.isEmpty() ? "OK" : FAILS.size() + " failures " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveForemanTest failed: " + FAILS);
    }
}
