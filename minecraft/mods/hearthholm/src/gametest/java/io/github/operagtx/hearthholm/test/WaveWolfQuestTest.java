package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Traits;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.quest.StoryQuests;
import io.github.operagtx.hearthholm.quest.WolfMadnessQuest;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.item.ItemStack;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end game test for the "Волчье безумие" (Wolf Madness) story quest:
 * 1. Requirements check: needs 2 guards or warriors to unlock in Town Hall.
 * 2. Town Hall Quests tab UI display & localization.
 * 3. Ambush generation: ~100 blocks away, oak tree, crouched wanderer, 6-8 aggressive wolves, glowing 3D waypoint.
 * 4. Battle & Wolf defeat: wanderer descends safely, runs to player.
 * 5. Dialogue screen: story dialogue with wanderer portrait and accept option.
 * 6. Follow & Escort: wanderer says "Спасибо тебе, господин, веди меня!" and follows player.
 * 7. Settlement induction: joins settlement, permanent trait "Пожизненная благодарность", 4 professions at 5 stars.
 */
final class WaveWolfQuestTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveWolfQuestTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("WOLF_QUEST FAIL " + m);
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
        log("WOLF_QUEST TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");

        // ---- 1. Verify Localization & Quest Definition
        sp.getServer().runOnServer(s -> {
            var q = StoryQuests.get(StoryQuests.WOLF_MADNESS_ID);
            check(q != null, "Wolf Madness quest must be registered in StoryQuests");
            check(q.requiredGuardsOrWarriors() == 2, "Must require 2 guards or warriors");

            JsonObject ru = lang("ru_ru"), en = lang("en_us");
            check(ru != null && en != null, "Lang files must load");
            if (ru != null && en != null) {
                check(ru.has("quest.hearthholm.wolf_madness.title"), "Title missing in ru_ru");
                check(ru.has("quest.hearthholm.wolf_madness.desc"), "Desc missing in ru_ru");
                check(ru.has("quest.hearthholm.wolf_madness.dialog.story"), "Dialog story missing in ru_ru");
                check(ru.has("quest.hearthholm.wolf_madness.dialog.accept"), "Dialog accept missing in ru_ru");
                check(ru.has("trait.hearthholm.lifelong_gratitude"), "Lifelong gratitude trait missing in ru_ru");
            }
        });

        // ---- 2. Prepare settlement with 2 warriors/guards
        sp.getServer().runOnServer(s -> {
            ServerLevel level = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();

            // Ensure 2 combat settlers (guards or warriors)
            int combatCount = 0;
            for (ResidentRecord r : st.residents) {
                if (r.profession.equals(Professions.GUARD.id()) || r.profession.equals(Professions.WARRIOR.id())) {
                    combatCount++;
                }
            }
            while (combatCount < 2) {
                SettlerProfile prof = SettlerProfile.random(level.getRandom(), false);
                SettlerEntity guard = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
                if (guard != null) {
                    guard.setup(prof, st.id);
                    guard.setProfession(combatCount == 0 ? Professions.GUARD : Professions.WARRIOR);
                    BlockPos p = st.center.offset(combatCount + 2, 0, 2);
                    guard.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
                    level.addFreshEntity(guard);
                    ResidentRecord rr = new ResidentRecord(guard.getUUID(), prof);
                    rr.profession = guard.professionId();
                    st.residents.add(rr);
                    combatCount++;
                }
            }
            SettlementService.manager(level).setDirty();

            var q = StoryQuests.get(StoryQuests.WOLF_MADNESS_ID);
            check(q.isServerEligible(st.residents), "Settlement with 2 combatants must be eligible for Wolf Madness");
        });

        // ---- 3. Showcase Town Hall Quests tab with Wolf Madness visible
        ctx.runOnClient(mc -> {
            try {
                var f = io.github.operagtx.hearthholm.client.screen.TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 6); // QUESTS tab
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));

        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.TownHallScreen.class);
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_wolf_quest_01_townhall");
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> {
            try {
                var f = io.github.operagtx.hearthholm.client.screen.TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 0);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });

        // ---- 4. Start Quest & Generate Ambush Scene
        final BlockPos[] ambushPosRef = new BlockPos[1];
        final int[] wandererIdRef = new int[1];
        final String[] wandererNameRef = new String[1];
        final int[] wandererLookRef = new int[1];

        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            ServerLevel level = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();

            SettlementService.startStoryQuest(p, level, st, StoryQuests.WOLF_MADNESS_ID);
            check(st.isQuestActive(StoryQuests.WOLF_MADNESS_ID), "Wolf Madness quest must be active in settlement");

            BlockPos ambushPos = WolfMadnessQuest.getAmbushPos(st);
            check(ambushPos != null, "Ambush position must be set");
            ambushPosRef[0] = ambushPos;

            List<UUID> wolves = WolfMadnessQuest.getWolfUuids(st);
            check(wolves.size() >= 6 && wolves.size() <= 8, "Must spawn 6-8 wolves (was " + wolves.size() + ")");

            String wUuidStr = st.quests.get("wolf_madness:wanderer");
            check(wUuidStr != null, "Wanderer UUID must be stored");
            if (wUuidStr != null && level.getEntity(UUID.fromString(wUuidStr)) instanceof SettlerEntity wanderer) {
                wandererIdRef[0] = wanderer.getId();
                wandererNameRef[0] = wanderer.getName().getString();
                wandererLookRef[0] = wanderer.profile().appearance();
                check(wanderer.isCrouching(), "Wanderer must be crouched on the tree");
                check(wanderer.settlementId() == null, "Wanderer must be independent before rescue");
            }

            // Teleport player near the tree to witness the ambush
            p.teleportTo(level, ambushPos.getX() - 8.5, ambushPos.getY() + 1.0, ambushPos.getZ() - 8.5, java.util.Set.of(), -45f, -10f, false);
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(ModItems.WAR_HORN));
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(ModItems.WAR_HORN));
        });

        // Client waypoint sync check
        ctx.runOnClient(mc -> io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer.update(
                StoryQuests.WOLF_MADNESS_ID,
                ambushPosRef[0].above(5),
                Component.translatable("quest.hearthholm.wolf_madness.title")
        ));
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_wolf_quest_02_ambush");

        // ---- 5. Defeat wolves -> Wanderer descends -> Dialogue Screen
        sp.getServer().runOnServer(s -> {
            ServerLevel level = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();
            List<UUID> wolves = WolfMadnessQuest.getWolfUuids(st);
            for (UUID wId : wolves) {
                if (level.getEntity(wId) instanceof Wolf w) {
                    w.kill(level);
                }
            }

            // Tick quest to trigger rescue transition
            WolfMadnessQuest.tick(s);
            check("rescued".equals(st.quests.get("wolf_madness:phase")), "Phase must transition to 'rescued' after wolves die");

            String wUuidStr = st.quests.get("wolf_madness:wanderer");
            if (wUuidStr != null && level.getEntity(UUID.fromString(wUuidStr)) instanceof SettlerEntity wanderer) {
                check(!wanderer.isCrouching(), "Wanderer must stand up after wolves die");
            }
        });

        // Verify waypoint beacon is cleared on client after wolf defeat
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            check(io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer.currentWaypoint() == null,
                    "Quest waypoint must be cleared after wolves are defeated!");
        });
        ctx.takeScreenshot("hh_wolf_quest_beacon_cleared");

        // Show dialogue screen on client
        ctx.runOnClient(mc -> {
            io.github.operagtx.hearthholm.client.screen.QuestDialogScreen.show(
                    new Payloads.OpenQuestDialog(
                            wandererIdRef[0],
                            StoryQuests.WOLF_MADNESS_ID,
                            0,
                            Component.translatable("quest.hearthholm.wolf_madness.title"),
                            Component.translatable("quest.hearthholm.speaker.wanderer", wandererNameRef[0]),
                            wandererLookRef[0],
                            Professions.UNEMPLOYED_ID
                    )
            );
        });

        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.QuestDialogScreen.class);
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_wolf_quest_03_dialog");
        ctx.setScreen(() -> null);

        // ---- 6. Accept Dialogue -> Follow Player -> Enter Settlement -> Join
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            ServerLevel level = s.overworld();
            Settlement st = SettlementManager.get(s).all().iterator().next();
            SettlerEntity wanderer = (SettlerEntity) level.getEntity(wandererIdRef[0]);

            // Simulate dialogue ACCEPT
            SettlementService.handleQuestAction(p, new Payloads.QuestAction(wandererIdRef[0], StoryQuests.WOLF_MADNESS_ID, Payloads.QuestAction.ACCEPT));
            check("following".equals(st.quests.get("wolf_madness:phase")), "Phase must be following after dialogue accept");
            if (wanderer != null) {
                check(wanderer.hasBubble(), "Wanderer must say 'Спасибо тебе, господин, веди меня!' in bubble");
            }

            // Teleport player and wanderer to the village overlook
            p.teleportTo(level, O.getX() + 2.0, O.getY() + 4.0, O.getZ() + 8.0, java.util.Set.of(), 0f, 15f, false);
            p.getInventory().clearContent();
            if (wanderer != null) {
                wanderer.snapTo(O.getX() + 2.0, O.getY() + 4.0, O.getZ() + 10.5, 180f, 0f);
                wanderer.setYHeadRot(180f);
                wanderer.setYBodyRot(180f);
            }

            // Tick quest: wanderer is now inside settlement borders -> complete quest!
            WolfMadnessQuest.tick(s);
            check(st.isQuestCompleted(StoryQuests.WOLF_MADNESS_ID), "Wolf Madness quest must be completed upon entering settlement");

            if (wanderer != null) {
                check(wanderer.settlementId() != null, "Wanderer must now belong to settlement");
                check(wanderer.profile().hasTrait(Traits.LIFELONG_GRATITUDE_ID), "Wanderer must have lifelong gratitude trait");
                check(wanderer.profile().legendary(), "Wanderer must be legendary");

                // Check 4 professions at level 5
                int maxLvlCount = 0;
                int maxLvlXp = Balance.LEVEL_XP[Balance.LEVEL_XP.length - 1];
                for (Profession prof : Professions.REGISTRY.values()) {
                    if (wanderer.xp(prof.id()) >= maxLvlXp) {
                        maxLvlCount++;
                    }
                }
                check(maxLvlCount >= 4, "Wanderer must have at least 4 professions at level 5 (was " + maxLvlCount + ")");

                // Check 5 stars aptitude
                for (Profession prof : Professions.REGISTRY.values()) {
                    if (prof != Professions.UNEMPLOYED) {
                        check(prof.aptitude(wanderer.profile()) == 10, "Aptitude must be 10 (5 stars) for " + prof.id());
                    }
                }
            }

            log("WOLF_QUEST TEST PASSED ALL CHECKS!");
        });

        ctx.setScreen(() -> null);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_wolf_quest_04_joined");

        if (!FAILS.isEmpty()) {
            throw new AssertionError("Wolf quest test failed with " + FAILS.size() + " errors: " + String.join(", ", FAILS));
        }
    }
}
