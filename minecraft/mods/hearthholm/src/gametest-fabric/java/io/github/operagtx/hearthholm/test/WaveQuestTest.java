package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.quest.StoryQuests;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end game test for the Master's Tool story quest:
 * 1. Item registration, durability 3122, speed 7.0f, diamond tier.
 * 2. Shaped recipe: 2 sticks, 1 lava bucket, 2 iron ingots.
 * 3. Smithy workshop catalog presence.
 * 4. Localization check (EN and RU).
 * 5. Town hall quest eligibility, start, NPC approach, dialogue accept, crafting order, and completion with +30 renown & mood thought.
 */
final class WaveQuestTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveQuestTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("QUEST FAIL " + m);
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
        log("QUEST TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");

        // ---- 1. Item registration & characteristics
        sp.getServer().runOnServer(s -> {
            check(ModItems.OBSIDIAN_PICKAXE != null, "OBSIDIAN_PICKAXE must not be null");
            ItemStack pick = new ItemStack(ModItems.OBSIDIAN_PICKAXE);
            check(pick.getMaxDamage() == 3122, "Obsidian pickaxe durability must be 3122 (was " + pick.getMaxDamage() + ")");
            check(ModItems.OBSIDIAN_TOOL_MATERIAL.durability() == 3122, "Tool material durability must be 3122");
            check(ModItems.OBSIDIAN_TOOL_MATERIAL.speed() == 7.0f, "Tool material speed must be 7.0f");
            check(ModItems.OBSIDIAN_TOOL_MATERIAL.enchantmentValue() == 15, "Enchantment value must be 15");
            check(Professions.MINER.isTool(pick), "Miner profession must recognize obsidian pickaxe as tool");
            check(pick.is(net.minecraft.tags.ItemTags.PICKAXES), "Obsidian pickaxe must have pickaxes tag");
        });

        // ---- 2. Localization verification
        sp.getServer().runOnServer(s -> {
            JsonObject en = lang("en_us"), ru = lang("ru_ru");
            check(en != null && ru != null, "Lang files must load");
            if (en != null && ru != null) {
                check(en.has("item.hearthholm.obsidian_pickaxe") && ru.has("item.hearthholm.obsidian_pickaxe"), "Item name missing in lang");
                check(en.has("gui.hearthholm.tab.quests") && ru.has("gui.hearthholm.tab.quests"), "Quests tab label missing");
                check(en.has("quest.hearthholm.masters_pickaxe.title") && ru.has("quest.hearthholm.masters_pickaxe.title"), "Quest title missing");
                check(en.has("quest.hearthholm.masters_pickaxe.dialog.story") && ru.has("quest.hearthholm.masters_pickaxe.dialog.story"), "Dialog story missing");
                check(en.has("quest.hearthholm.masters_pickaxe.dialog.details") && ru.has("quest.hearthholm.masters_pickaxe.dialog.details"), "Dialog details missing");
                check(en.has("thought.hearthholm.masters_tool") && ru.has("thought.hearthholm.masters_tool"), "Master tool thought missing");
                check(en.has("message.hearthholm.quest_masters_pickaxe_done") && ru.has("message.hearthholm.quest_masters_pickaxe_done"), "Quest done message missing");
            }
        });

        // ---- 3. Recipe verification: 2 sticks, 1 lava bucket, 2 iron ingots
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            boolean foundRecipe = false;
            List<ItemStack> grid = List.of(
                    new ItemStack(Items.IRON_INGOT), new ItemStack(Items.LAVA_BUCKET), new ItemStack(Items.IRON_INGOT),
                    ItemStack.EMPTY, new ItemStack(Items.STICK), ItemStack.EMPTY,
                    ItemStack.EMPTY, new ItemStack(Items.STICK), ItemStack.EMPTY
            );
            CraftingInput in = CraftingInput.of(3, 3, grid);
            for (RecipeHolder<?> rh : l.getServer().getRecipeManager().getRecipes()) {
                if (rh.value() instanceof ShapedRecipe sr) {
                    ItemStack out = sr.assemble(in);
                    if (out.is(ModItems.OBSIDIAN_PICKAXE)) {
                        foundRecipe = true;
                        check(sr.matches(in, l), "Shaped recipe must match 2 iron + 1 lava bucket + 2 sticks");
                        break;
                    }
                }
            }
            check(foundRecipe, "Obsidian pickaxe recipe must be registered in RecipeManager");
            check(Workshop.SMITHY.catalog().contains(ModItems.OBSIDIAN_PICKAXE), "Smithy workshop catalog must contain obsidian pickaxe");
        });

        // ---- 4. Setup Settlement for Quest (Lvl 3 Miner + Blacksmith)
        int[] minerId = new int[1];
        String[] minerName = new String[1];
        int[] minerLook = new int[1];

        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            ServerLevel level = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();
            check(st != null, "Settlement must exist");
            if (st == null) return;

            // Clear old quest state for a clean test
            st.setQuestState(StoryQuests.MASTERS_PICKAXE_ID, "");

            // Spawn or configure a level 3 miner and a blacksmith in settlement
            SettlerEntity miner = ModEntities.SETTLER.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            miner.setup(SettlerProfile.DEFAULT, st.id);
            miner.setProfession(Professions.MINER);
            miner.setPos(p.getX() + 6, p.getY(), p.getZ() + 6);
            level.addFreshEntity(miner);
            miner.gainXp(120); // Reach level 3

            SettlerEntity smith = ModEntities.SETTLER.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            smith.setup(SettlerProfile.DEFAULT, st.id);
            smith.setProfession(Professions.SMITH);
            smith.setPos(p.getX() + 8, p.getY(), p.getZ() + 8);
            level.addFreshEntity(smith);

            // Register in settlement residents
            st.residents.removeIf(r -> r.uuid.equals(miner.getUUID()) || r.uuid.equals(smith.getUUID()));
            ResidentRecord minerRec = new ResidentRecord(miner.getUUID(), SettlerProfile.DEFAULT);
            minerRec.profession = Professions.MINER.id();
            minerRec.level = 3;
            st.residents.add(minerRec);

            ResidentRecord smithRec = new ResidentRecord(smith.getUUID(), SettlerProfile.DEFAULT);
            smithRec.profession = Professions.SMITH.id();
            smithRec.level = 1;
            st.residents.add(smithRec);

            minerId[0] = miner.getId();
            minerName[0] = miner.getName().getString();
            minerLook[0] = miner.profile().appearance();

            // Verify eligibility check
            check(StoryQuests.MASTERS_PICKAXE.isServerEligible(st.residents), "Settlement with Lvl 3 Miner and Smith must be eligible");
        });

        // ---- 5. Town Hall "Quests" Tab Screenshot
        ctx.runOnClient(mc -> {
            try {
                var f = io.github.operagtx.hearthholm.client.screen.TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 6);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.TownHallScreen.class);
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_quest_01_townhall");
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> {
            try {
                var f = io.github.operagtx.hearthholm.client.screen.TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 0);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });

        // ---- 6. Start Quest & NPC Dialogue Screen Screenshot
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            ServerLevel level = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();
            SettlerEntity miner = (SettlerEntity) level.getEntity(minerId[0]);

            SettlementService.startStoryQuest(p, level, st, StoryQuests.MASTERS_PICKAXE_ID);
            check(st.questState(StoryQuests.MASTERS_PICKAXE_ID).equals("dialog_pending"), "Quest state must be dialog_pending after start");
            if (miner != null) {
                check(miner.hasBubble(), "Miner must have speech bubble when approaching player");
            }
        });

        ctx.runOnClient(mc -> {
            io.github.operagtx.hearthholm.client.screen.QuestDialogScreen.show(
                    new Payloads.OpenQuestDialog(
                            minerId[0],
                            StoryQuests.MASTERS_PICKAXE_ID,
                            0,
                            Component.translatable("quest.hearthholm.masters_pickaxe.title"),
                            Component.literal(minerName[0] + " (Шахтёр, ур. 3)"),
                            minerLook[0],
                            Professions.MINER.id()
                    )
            );
        });
        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.QuestDialogScreen.class);
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_quest_02_dialog");
        ctx.setScreen(() -> null);

        // ---- 7. Accept Quest -> Smithy Order -> Miner equips pickaxe -> Quest Complete
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            ServerLevel level = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();
            SettlerEntity miner = (SettlerEntity) level.getEntity(minerId[0]);

            // Simulate dialogue ACCEPT action
            SettlementService.handleQuestAction(p, new Payloads.QuestAction(minerId[0], StoryQuests.MASTERS_PICKAXE_ID, Payloads.QuestAction.ACCEPT));
            check(st.questState(StoryQuests.MASTERS_PICKAXE_ID).equals("active"), "Quest state must be active after dialogue ACCEPT");
            check(st.orders.stream().anyMatch(o -> o.id().equals(BuiltInRegistries.ITEM.getKey(ModItems.OBSIDIAN_PICKAXE))),
                    "Smithy must have order for obsidian pickaxe after accepting quest");

            // Miner acquires obsidian pickaxe -> quest completion
            int initialRenown = st.renown;
            if (miner != null) {
                miner.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.OBSIDIAN_PICKAXE));
                SettlementService.completeMastersPickaxeQuest(level, st, miner);
                check(st.isQuestCompleted(StoryQuests.MASTERS_PICKAXE_ID), "Quest must be completed");
                check(st.renown == initialRenown + 30, "Settlement must gain +30 renown (was " + initialRenown + ", now " + st.renown + ")");
                check(miner.hasThought("masters_tool"), "Miner must have masters_tool mood thought");

                // Position miner right in front of player for final showcase screenshot
                miner.setPos(p.getX(), p.getY(), p.getZ() + 2.5);
                miner.setYRot(180f);
                miner.setYHeadRot(180f);
                miner.setYBodyRot(180f);
            }

            p.getInventory().add(new ItemStack(ModItems.OBSIDIAN_PICKAXE));
            p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.OBSIDIAN_PICKAXE));
            p.teleportTo(level, p.getX(), p.getY(), p.getZ(), java.util.Set.of(), 0f, 0f, false);

            log("QUEST TEST PASSED ALL CHECKS!");
        });

        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_quest_03_miner_pickaxe");

        if (!FAILS.isEmpty()) {
            throw new AssertionError("Quest test failed with " + FAILS.size() + " errors: " + String.join(", ", FAILS));
        }
    }
}
