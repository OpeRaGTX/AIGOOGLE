package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.MemorialStoneBlock;
import io.github.operagtx.hearthholm.client.render.MemorialRenderer;
import io.github.operagtx.hearthholm.client.screen.ChronicleScreen;
import io.github.operagtx.hearthholm.client.screen.MemorialScreen;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.social.Mentorship;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Memorials;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.locale.Language;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.ChatVisiblity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave 7 — Mentorship, Memorial Stone Heroes' Cemetery,
 * "For Fallen Comrades" Combat Morale & Town Hall Chronicle:
 * <ol>
 *   <li>Localization, speech bubbles, Memorial Stone non-colliding recipe + Chronicle recipe book entry + Masonry catalog + pathfinding;</li>
 *   <li>Mentorship: Lv5+ veteran near Lv1 novice doubles XP gain via both {@code workTick()} and {@code gainXp()}, renders overhead badges and Settler GUI indicator, logs Lv2 graduation;</li>
 *   <li>Deaths, Chronicle tab (all entries & fallen heroes sub-tabs), 3-most-recent Memorial Stone dedication picker GUI;</li>
 *   <li>3 distinct 3D carved stele variants, floating 3D world epitaphs, immediate +12% dmg / +2 armor / +10 mood "For Fallen Comrades" morale for living defenders & clean removal when broken;</li>
 *   <li>Old-save JSON backward compatibility for {@code fallen}, {@code chronicle}, {@code memorials}.</li>
 * </ol>
 */
final class Wave7MentorshipAndMemorialsTest {
    private static final List<String> FAILS = new ArrayList<>();

    private Wave7MentorshipAndMemorialsTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("WAVE7 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static SettlerEntity spawnResident(ServerLevel sl, Settlement st, int nameIdx, boolean female,
                                               int presetIdx, boolean legendary, int titleIdx,
                                               io.github.operagtx.hearthholm.core.Profession prof,
                                               BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(
                nameIdx, female, Appearance.PRESETS.get(presetIdx).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), legendary, titleIdx
        );
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        e.yBodyRot = 0f;
        e.yHeadRot = 0f;
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE7 MENTORSHIP & MEMORIALS TEST START");

        // Pre-trigger vanilla crafting advancements before language reload wait so screenshots are clean
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            p.getInventory().add(new ItemStack(Items.STONE_BRICKS, 4));
            p.getInventory().add(new ItemStack(Items.GOLD_INGOT, 2));
            p.getInventory().add(new ItemStack(Items.STONE_BRICK_SLAB, 4));
            p.getInventory().add(new ItemStack(ModBlocks.MEMORIAL_STONE, 4));
        });
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        ctx.waitTicks(110);
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        // ---- 1. Localization, bubbles, pathfinding, Masonry catalog & non-colliding recipe check ----
        ctx.runOnClient(mc -> {
            Language lang = Language.getInstance();
            for (String k : List.of(
                    "block.hearthholm.memorial_stone",
                    "gui.hearthholm.tab.chronicle",
                    "gui.hearthholm.chronicle.summary",
                    "gui.hearthholm.chronicle.morale_on",
                    "gui.hearthholm.chronicle.filter_all",
                    "gui.hearthholm.chronicle.filter_heroes",
                    "gui.hearthholm.memorial.title",
                    "gui.hearthholm.memorial.dedicate_btn",
                    "gui.hearthholm.memorial.chosen_btn",
                    "gui.hearthholm.memorial.close_btn",
                    "gui.hearthholm.mentorship.apprentice_badge",
                    "gui.hearthholm.mentorship.mentor_badge",
                    "gui.hearthholm.fallen_morale.badge",
                    "thought.hearthholm.mentoring",
                    "thought.hearthholm.mentored",
                    "thought.hearthholm.for_the_fallen",
                    "chronicle.hearthholm.fallen_hero",
                    "chronicle.hearthholm.memorial_dedicated",
                    "chronicle.hearthholm.mentorship_grad"
            )) {
                check(lang.has(k), "Missing Russian translation key: " + k);
            }
            for (String pool : List.of("mentor_teach", "mentor_learn", "for_the_fallen")) {
                int n = BubbleLines.count(pool);
                check(n >= 4, "Bubble pool " + pool + " must have >= 4 lines, got " + n);
                for (int i = 0; i < n; i++) {
                    check(lang.has("bubble.hearthholm." + pool + "." + i), "Missing bubble line " + pool + "." + i);
                }
            }
            boolean inChronicle = ChronicleScreen.recipes().stream().anyMatch(r -> "memorial_stone".equals(r.id()));
            check(inChronicle, "memorial_stone must appear in Chronicle Chapter 10 recipe book");
            check(Workshop.MASONRY.catalog().contains(ModBlocks.MEMORIAL_STONE.asItem()),
                    "memorial_stone must appear in Masonry workshop catalog");
            check(!ModBlocks.MEMORIAL_STONE.defaultBlockState().isPathfindable(PathComputationType.LAND),
                    "MemorialStoneBlock must override isPathfindable returning false for LAND");
        });

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            var all = new ArrayList<RecipeHolder<?>>(server.getRecipeManager().getRecipes());
            Optional<RecipeHolder<?>> memOpt = all.stream()
                    .filter(h -> h.id().identifier().equals(Hearthholm.id("memorial_stone")))
                    .findFirst();
            check(memOpt.isPresent(), "Recipe hearthholm:memorial_stone must exist");
            if (memOpt.isPresent() && memOpt.get().value() instanceof ShapedRecipe sr) {
                List<ItemStack> gridStacks = new ArrayList<>();
                for (Optional<Ingredient> oi : sr.getIngredients()) {
                    gridStacks.add(oi.flatMap(i -> i.items().findFirst().map(hh -> new ItemStack(hh.value()))).orElse(ItemStack.EMPTY));
                }
                CraftingInput input = CraftingInput.of(sr.getWidth(), sr.getHeight(), gridStacks);
                for (RecipeHolder<?> other : all) {
                    if (other == memOpt.get() || !(other.value() instanceof CraftingRecipe cr)) continue;
                    @SuppressWarnings("unchecked") Recipe<CraftingInput> rec = (Recipe<CraftingInput>) cr;
                    boolean dup;
                    try { dup = rec.matches(input, sl); } catch (RuntimeException e) { continue; }
                    check(!dup, "memorial_stone recipe collides with " + other.id().identifier());
                }
            }
            log("WAVE7 recipe/catalog/l10n checks OK");
        });

        // ---- 2. Prepare scenic plaza & Mentorship pair ----
        final BlockPos[] stageRef = new BlockPos[1];
        final SettlerEntity[] masterRef = new SettlerEntity[1];
        final SettlerEntity[] apprenticeRef = new SettlerEntity[1];
        final SettlerEntity[] controlRef = new SettlerEntity[1];
        final SettlerEntity[] guardRef = new SettlerEntity[1];
        final SettlerEntity[] archerRef = new SettlerEntity[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos stage = O.offset(0, 0, -10);
            stageRef[0] = stage;

            // Sunny open stone-trimmed grass lawn
            for (int dx = -8; dx <= 8; dx++) {
                for (int dz = -7; dz <= 7; dz++) {
                    boolean path = dz == 0 || dx == 0;
                    sl.setBlock(stage.offset(dx, -1, dz), (path ? Blocks.STONE_BRICKS : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
                    for (int dy = 0; dy <= 5; dy++) {
                        sl.setBlock(stage.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
            // Decorative anvil + furnace + lanterns beside mentorship zone
            sl.setBlock(stage.offset(-4, 0, -1), Blocks.ANVIL.defaultBlockState(), 3);
            sl.setBlock(stage.offset(-4, 0, 1), ModBlocks.MINE_MARKER.defaultBlockState(), 3);
            sl.setBlock(stage.offset(-3, 0, -2), Blocks.LANTERN.defaultBlockState(), 3);

            SettlerEntity master = spawnResident(sl, st, 3, false, 2, false, -1, Professions.MINER, stage.offset(-2, 0, 0));
            master.setXp(Professions.MINER.id(), Balance.LEVEL_XP[4] + 25); // Level 5 master!
            master.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_PICKAXE));

            SettlerEntity apprentice = spawnResident(sl, st, 7, true, 14, false, -1, Professions.MINER, stage.offset(0, 0, 0));
            apprentice.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));

            SettlerEntity control = spawnResident(sl, st, 12, false, 5, false, -1, Professions.MINER, stage.offset(32, 0, 0));
            control.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));

            st.assignBeds();
            masterRef[0] = master;
            apprenticeRef[0] = apprentice;
            controlRef[0] = control;

            // Verify branch-compatible military mentorship rule
            check(Mentorship.sameDiscipline(Professions.KNIGHT_ID, Professions.GUARD.id()), "Knight must mentor Guard");
            check(Mentorship.sameDiscipline(Professions.CROSSBOWMAN_ID, Professions.ARCHER.id()), "Crossbowman must mentor Archer");
            check(Mentorship.sameDiscipline(Professions.CAVALRYMAN_ID, Professions.WARRIOR.id()), "Cavalryman must mentor Warrior");
            check(!Mentorship.sameDiscipline(Professions.SMITH.id(), Professions.COOK.id()), "Different jobs must not mentor each other");
        });

        // Tick live server ~30 ticks so Mentorship.tick() fires naturally via SettlerEntity.customServerAiStep
        ctx.waitTicks(30);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity master = masterRef[0];
            SettlerEntity apprentice = apprenticeRef[0];
            SettlerEntity control = controlRef[0];

            check(master.level(Professions.MINER.id()) == 5, "Master must be level 5");
            check(apprentice.isBeingMentored(), "Novice within " + Balance.MENTOR_RADIUS + " blocks must be mentored");
            check(master.isMentoring(), "Level 5 veteran nearby must be mentoring");
            check(!control.isBeingMentored(), "Control novice 32 blocks away must NOT be mentored");
            check(apprentice.hasThought("mentored") && master.hasThought("mentoring"), "Both must gain mentorship thoughts");

            // Verify exact 2x XP gain via both workTick() and gainXp()
            int appBefore = apprentice.xp(Professions.MINER.id());
            int ctlBefore = control.xp(Professions.MINER.id());
            for (int t = 0; t < Balance.XP_WORK_TICKS; t++) {
                apprentice.workTick();
                control.workTick();
            }
            int appWorkDelta = apprentice.xp(Professions.MINER.id()) - appBefore;
            int ctlWorkDelta = control.xp(Professions.MINER.id()) - ctlBefore;
            log("WAVE7 workTick XP: apprentice=" + appWorkDelta + " control=" + ctlWorkDelta);
            check(ctlWorkDelta == 1 && appWorkDelta == 2,
                    "Mentored novice must gain 2x XP from workTick (expected 2 vs 1, got " + appWorkDelta + " vs " + ctlWorkDelta + ")");

            int appBeforeAct = apprentice.xp(Professions.MINER.id());
            int ctlBeforeAct = control.xp(Professions.MINER.id());
            apprentice.gainXp(10);
            control.gainXp(10);
            int appActDelta = apprentice.xp(Professions.MINER.id()) - appBeforeAct;
            int ctlActDelta = control.xp(Professions.MINER.id()) - ctlBeforeAct;
            check(ctlActDelta == 1 && appActDelta == 2,
                    "Mentored novice must gain 2x XP from gainXp (expected 2 vs 1, got " + appActDelta + " vs " + ctlActDelta + ")");

            // Stage duo cleanly side-by-side facing camera for screenshot!
            BlockPos stage = stageRef[0];
            master.setNoAi(true);
            apprentice.setNoAi(true);
            master.snapTo(stage.getX() - 1.1, stage.getY(), stage.getZ() + 0.5, 0f, 0f);
            master.yBodyRot = 0f; master.yHeadRot = 0f;
            apprentice.snapTo(stage.getX() + 0.9, stage.getY(), stage.getZ() + 0.5, 0f, 0f);
            apprentice.yBodyRot = 0f; apprentice.yHeadRot = 0f;
            master.showBubble(net.minecraft.network.chat.Component.translatable("bubble.hearthholm.mentor_teach.0"), 120);
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT,
                    apprentice.getX(), apprentice.getY() + 1.4, apprentice.getZ(), 12, 0.3, 0.4, 0.3, 0.05);

            ServerPlayer p = player(server);
            p.getInventory().clearContent();
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(sl, stage.getX() + 0.0, stage.getY() + 0.25, stage.getZ() + 4.4, Set.of(), 180f, 6f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.HIDDEN));
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_w7_01_mentorship_world");
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.FULL));

        // SettlerScreen on mentored Apprentice -> check badge + thought + zero truncated buttons
        sp.getServer().runOnServer(server -> SettlementService.openSettler(player(server), apprenticeRef[0]));
        ctx.waitForScreen(SettlerScreen.class);
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof SettlerScreen s) {
                check(s.truncatedLabels().isEmpty(), "Apprentice SettlerScreen truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w7_02_mentorship_gui");
        ctx.setScreen(() -> null);

        // Graduate novice to Lv2 while mentored -> verify Chronicle record!
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            SettlerEntity app = apprenticeRef[0];
            int needWork = Balance.LEVEL_XP[1] - app.xp(Professions.MINER.id());
            for (int t = 0; t < (needWork / 2 + 2) * Balance.XP_WORK_TICKS; t++) {
                if (app.level(Professions.MINER.id()) >= 2) break;
                app.workTick();
            }
            check(app.level(Professions.MINER.id()) == 2, "Apprentice must level up to 2 via workTick");
            boolean hasGrad = st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_MENTORSHIP.equals(c.kind()));
            check(hasGrad, "Chronicle must record mentorship graduation when mentored novice reaches Lv2");

            // Clean up mentorship settlers before cemetery scene
            for (SettlerEntity e : List.of(masterRef[0], apprenticeRef[0], controlRef[0])) {
                st.removeResident(e.getUUID());
                e.discard();
            }
            sl.setBlock(stageRef[0].offset(-4, 0, -1), Blocks.AIR.defaultBlockState(), 3);
            sl.setBlock(stageRef[0].offset(-4, 0, 1), Blocks.AIR.defaultBlockState(), 3);
            sl.setBlock(stageRef[0].offset(-3, 0, -2), Blocks.AIR.defaultBlockState(), 3);
        });

        // ---- 3. Fallen Residents, Chronicle & Memorial Stone 3-Hero Picker ----
        final BlockPos[] stonePositions = new BlockPos[4];
        final java.util.UUID[] warriorHeroId = new java.util.UUID[1];
        final java.util.UUID[] smithHeroId = new java.util.UUID[1];
        final java.util.UUID[] farmerHeroId = new java.util.UUID[1];
        final double[] baseAtk = new double[1];
        final double[] baseArmor = new double[1];
        final int[] renownAfterDeaths = new int[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos stage = stageRef[0];

            // Record 4 deaths chronologically -> oldest Hauler falls out of top-3, leaving Farmer, Smith, Warrior!
            SettlerEntity vOld = spawnResident(sl, st, 18, false, 1, false, -1, Professions.HAULER, stage.offset(0, 0, -6));
            SettlerEntity vFarmer = spawnResident(sl, st, 22, true, 11, false, -1, Professions.FARMER, stage.offset(0, 0, -6));
            vFarmer.setXp(Professions.FARMER.id(), Balance.LEVEL_XP[1] + 5); // Lv2
            SettlerEntity vSmith = spawnResident(sl, st, 15, false, 6, false, -1, Professions.SMITH, stage.offset(0, 0, -6));
            vSmith.setXp(Professions.SMITH.id(), Balance.LEVEL_XP[2] + 5); // Lv3
            // Legendary Warrior dies 250 blocks OUTSIDE settlement boundaries on a distant expedition!
            BlockPos farDeathPos = stage.offset(250, 0, 0);
            sl.getChunkAt(farDeathPos);
            sl.setBlock(farDeathPos.below(), Blocks.STONE.defaultBlockState(), 3);
            sl.setBlock(farDeathPos, Blocks.AIR.defaultBlockState(), 3);
            sl.setBlock(farDeathPos.above(), Blocks.AIR.defaultBlockState(), 3);
            check(!st.contains(sl.dimension(), farDeathPos), "Far expedition death test pos must lie outside settlement borders");

            SettlerEntity vWarrior = spawnResident(sl, st, 4, false, 8, true, 2, Professions.WARRIOR, farDeathPos);
            vWarrior.setXp(Professions.WARRIOR.id(), Balance.LEVEL_XP[3] + 10); // Lv4 legendary hero

            AshbornEntity killer = ModEntities.ASH_RAIDER.create(sl, EntitySpawnReason.COMMAND);
            killer.snapTo(stage.getX(), stage.getY(), stage.getZ() - 8, 0f, 0f);
            sl.addFreshEntity(killer);

            vOld.die(sl.damageSources().fall());
            vOld.discard();

            vFarmer.die(sl.damageSources().onFire());
            farmerHeroId[0] = vFarmer.getUUID();
            vFarmer.discard();

            vSmith.die(sl.damageSources().mobAttack(killer));
            smithHeroId[0] = vSmith.getUUID();
            vSmith.discard();

            int savedPhase = st.raid.phase;
            int savedRaidDeaths = st.raid.deaths;
            st.raid.phase = RaidState.ACTIVE;
            killer.snapTo(farDeathPos.getX() + 1.0, farDeathPos.getY(), farDeathPos.getZ(), 0f, 0f);
            net.minecraft.network.chat.Component expeditionCause = Memorials.classifyCause(vWarrior, sl.damageSources().generic(), st);
            check(expeditionCause.getString().equals(net.minecraft.network.chat.Component.translatable("chronicle.hearthholm.cause.expedition").getString()),
                    "Generic death outside village borders must classify as expedition cause, got: " + expeditionCause.getString());
            vWarrior.die(sl.damageSources().mobAttack(killer));
            st.raid.phase = savedPhase;
            check(st.raid.deaths == savedRaidDeaths, "Far outside death must NOT increment active village raid deaths");
            warriorHeroId[0] = vWarrior.getUUID();
            vWarrior.discard();
            killer.discard();

            check(st.fallen.size() == 4, "4 deaths should create 4 FallenHero records, got " + st.fallen.size());
            var top3 = Memorials.recentFallen(st, 3);
            check(top3.size() == 3
                            && top3.get(0).id().equals(warriorHeroId[0])
                            && top3.get(1).id().equals(smithHeroId[0])
                            && top3.get(2).id().equals(farmerHeroId[0]),
                    "recentFallen(3) must list 3 newest fallen residents (Warrior, Smith, Farmer)");
            check(!st.hasHeroMemorial(), "Hero morale must NOT activate before a hero memorial is dedicated");

            // Spawn living Guard & Archer defenders and measure baseline stats
            SettlerEntity guardLive = spawnResident(sl, st, 14, false, 3, false, -1, Professions.GUARD, stage.offset(-1, 0, 2));
            guardLive.setXp(Professions.GUARD.id(), Balance.LEVEL_XP[2] + 10);
            guardLive.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            guardLive.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            guardLive.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            guardLive.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            guardLive.setNoAi(true);
            guardLive.snapTo(stage.getX() - 4.4, stage.getY(), stage.getZ() + 0.2, -30f, 0f);
            guardLive.yBodyRot = -30f; guardLive.yHeadRot = -30f;

            SettlerEntity archerLive = spawnResident(sl, st, 25, true, 16, false, -1, Professions.ARCHER, stage.offset(2, 0, 2));
            archerLive.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            archerLive.setNoAi(true);
            archerLive.snapTo(stage.getX() + 4.4, stage.getY(), stage.getZ() + 0.2, 30f, 0f);
            archerLive.yBodyRot = 30f; archerLive.yHeadRot = 30f;

            st.assignBeds();
            guardLive.updateMood(true);
            archerLive.updateMood(true);

            guardRef[0] = guardLive;
            archerRef[0] = archerLive;
            baseAtk[0] = guardLive.getAttributeBaseValue(Attributes.ATTACK_DAMAGE);
            baseArmor[0] = guardLive.getAttributeBaseValue(Attributes.ARMOR);
            renownAfterDeaths[0] = st.renown;

            // Place Memorial Stone #1 via real placement hook (opens MemorialScreen immediately!)
            stonePositions[0] = stage.offset(0, 0, -1);
            stonePositions[1] = stage.offset(-3, 0, -1);
            stonePositions[2] = stage.offset(3, 0, -1);
            stonePositions[3] = stage.offset(6, 0, -1);

            ServerPlayer p = player(server);
            p.teleportTo(sl, stage.getX() + 0.5, stage.getY() + 0.35, stage.getZ() + 5.2, Set.of(), 180f, 10f, false);
            var placedState = ModBlocks.MEMORIAL_STONE.defaultBlockState().setValue(MemorialStoneBlock.FACING, Direction.SOUTH);
            sl.setBlock(stonePositions[0], placedState, 3);
            ModBlocks.MEMORIAL_STONE.setPlacedBy(sl, stonePositions[0], placedState, p, new ItemStack(ModBlocks.MEMORIAL_STONE));
        });

        ctx.waitForScreen(MemorialScreen.class);
        ctx.waitTicks(8);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof MemorialScreen s) {
                check(s.truncatedLabels().isEmpty(), "MemorialScreen picker truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w7_03_memorial_picker_gui");

        // Dedicate Stone #1 to fallen Legendary Warrior hero -> morale & buffs activate!
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            Memorials.dedicate(p, stonePositions[0], warriorHeroId[0]);
        });
        ctx.waitTicks(8);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof MemorialScreen s) {
                check(s.truncatedLabels().isEmpty(), "MemorialScreen dedicated truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w7_05_memorial_dedicated_gui");
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            SettlerEntity guardLive = guardRef[0];
            SettlerEntity archerLive = archerRef[0];
            var st1 = sl.getBlockState(stonePositions[0]);

            check(st1.getValue(MemorialStoneBlock.DEDICATED), "Hero stone must have DEDICATED=true");
            check(st1.getValue(MemorialStoneBlock.HERO_KIND) == 1, "Defender stone must have HERO_KIND=1");
            check(st1.getLightEmission() == 9, "Dedicated Memorial Stone must glow (light=9)");
            check(st.renown == renownAfterDeaths[0] + Balance.MEMORIAL_RENOWN, "Dedicating hero grants renown once");
            check(st.hasHeroMemorial(), "Settlement hasHeroMemorial() must now be true");
            check(guardLive.hasFallenComradesMorale() && archerLive.hasFallenComradesMorale(),
                    "Both Guard and Archer must gain For Fallen Comrades morale");
            check(guardLive.hasThought("for_the_fallen"), "Guard must have 'for_the_fallen' mood thought");

            double boostedAtk = guardLive.getAttributeBaseValue(Attributes.ATTACK_DAMAGE);
            double boostedArmor = guardLive.getAttributeBaseValue(Attributes.ARMOR);
            log("WAVE7 combat morale: atk=" + baseAtk[0] + "->" + boostedAtk + " armor=" + baseArmor[0] + "->" + boostedArmor);
            check(boostedAtk > baseAtk[0] * 1.11, "For Fallen Comrades must increase base ATTACK_DAMAGE by ~12%");
            check(Math.abs(boostedArmor - (baseArmor[0] + Balance.FALLEN_COMRADES_ARMOR)) < 0.01,
                    "For Fallen Comrades must increase base ARMOR by +" + Balance.FALLEN_COMRADES_ARMOR);

            // Re-dedicating the same hero onto the same stone must not double-grant renown or duplicate Chronicle entries
            int chronicleBeforeRededicate = st.chronicle.size();
            ServerPlayer p = player(server);
            Memorials.dedicate(p, stonePositions[0], warriorHeroId[0]);
            check(st.renown == renownAfterDeaths[0] + Balance.MEMORIAL_RENOWN, "Renown must be one-time per hero");
            check(st.chronicle.size() == chronicleBeforeRededicate, "Idempotent re-dedicate must not duplicate Chronicle entry");

            // Place & dedicate Stone #2 (Smith, KIND=2) and Stone #3 (Farmer, KIND=3 flowers) + Stone #4 (blank KIND=0)
            for (int k = 1; k <= 3; k++) {
                var sState = ModBlocks.MEMORIAL_STONE.defaultBlockState().setValue(MemorialStoneBlock.FACING, Direction.SOUTH);
                sl.setBlock(stonePositions[k], sState, 3);
                ModBlocks.MEMORIAL_STONE.setPlacedBy(sl, stonePositions[k], sState, p, new ItemStack(ModBlocks.MEMORIAL_STONE));
            }
            Memorials.dedicate(p, stonePositions[1], smithHeroId[0]);
            Memorials.dedicate(p, stonePositions[2], farmerHeroId[0]);
            check(sl.getBlockState(stonePositions[1]).getValue(MemorialStoneBlock.HERO_KIND) == 2, "Smith stone must have HERO_KIND=2");
            check(sl.getBlockState(stonePositions[2]).getValue(MemorialStoneBlock.HERO_KIND) == 3, "Farmer stone must have HERO_KIND=3");
            check(!sl.getBlockState(stonePositions[3]).getValue(MemorialStoneBlock.DEDICATED), "4th stone stays undedicated");

            // Clear stray item drops near stage and give Guard a patriotic speech bubble for scenic Heroes' Cemetery shot
            BlockPos stage = stageRef[0];
            for (var item : sl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(stage).inflate(16))) {
                item.discard();
            }
            guardLive.showBubble(net.minecraft.network.chat.Component.translatable("bubble.hearthholm.for_the_fallen.0"), 200);
            p.teleportTo(sl, stage.getX() + 0.8, stage.getY() + 1.35, stage.getZ() + 5.6, Set.of(), 180f, 10f, false);
        });
        ctx.waitTicks(5);
        ctx.setScreen(() -> null);
        sp.getConnection().waitForChunksRender();
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.HIDDEN));
        ctx.waitTicks(18);
        ctx.runOnClient(mc -> check(MemorialRenderer.count() >= 4, "MemorialRenderer must track all 4 stones"));
        ctx.takeScreenshot("hh_w7_04_heroes_cemetery_world");
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.FULL));

        // Guard's SettlerScreen showing "⚔ За павших" + "За павших товарищей! +10"
        sp.getServer().runOnServer(server -> SettlementService.openSettler(player(server), guardRef[0]));
        ctx.waitForScreen(SettlerScreen.class);
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof SettlerScreen s) {
                check(s.truncatedLabels().isEmpty(), "Morale Guard SettlerScreen truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w7_06_guard_morale_gui");
        ctx.setScreen(() -> null);

        // ---- 4. Town Hall Chronicle tab (All Entries & Fallen Heroes) ----
        sp.getServer().runOnServer(server -> SettlementService.openTownHall(player(server), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.chronicle");
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TownHallScreen s) {
                check(s.truncatedLabels().isEmpty(), "TownHall Chronicle tab truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w7_07_townhall_chronicle");

        ctx.clickScreenButton("gui.hearthholm.chronicle.filter_heroes");
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TownHallScreen s) {
                check(s.truncatedLabels().isEmpty(), "TownHall Chronicle Heroes tab truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w7_08_townhall_heroes");
        ctx.setScreen(() -> null);

        // Reset TownHall lastTab back to OVERVIEW cleanly
        ctx.runOnClient(mc -> {
            try {
                var f = TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 0);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });

        // ---- 5. Random Villager Memorial Visit (walks within 3 blocks, honors fallen hero) ----
        final SettlerEntity[] visitorRef = new SettlerEntity[1];
        sp.getServer().runCommand("time set 3000");
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos stage = stageRef[0];

            // Verify irregular multi-day spacing (never same fixed cadence, ~0.83..4 days)
            long minD = Long.MAX_VALUE, maxD = 0L;
            for (int i = 0; i < 40; i++) {
                long d = Memorials.nextVisitDelay(sl.getRandom());
                check(d >= 20000L && d <= 96000L, "Memorial visit delay out of irregular 1..4 day window: " + d);
                minD = Math.min(minD, d);
                maxD = Math.max(maxD, d);
            }
            check(maxD - minD > 25000L, "Memorial visit delays must vary naturally across days, spread=" + (maxD - minD));

            Memorials.tickSettlement(sl, st);
            check(st.nextMemorialVisitTick > sl.getGameTime(), "Settlement with dedicated monuments must schedule nextMemorialVisitTick");

            // Spawn an awake live villager on the stone/grass lawn ~7 blocks from the hero's monument
            SettlerEntity visitor = spawnResident(sl, st, 9, true, 12, false, -1, Professions.COOK, stage.offset(-5, 0, 3));
            visitor.snapTo(stage.getX() - 5.0, stage.getY(), stage.getZ() + 3.5, -135f, 0f);
            guardRef[0].showBubble(net.minecraft.network.chat.Component.empty(), 0);
            visitorRef[0] = visitor;
            boolean visitStarted = Memorials.startVisit(sl, st, visitor, stonePositions[0]);
            check(visitStarted && visitor.hasMemorialVisit(), "Memorials.startVisit must start a visit to the dedicated hero monument");
        });

        final boolean[] visitReady = {false};
        final net.minecraft.network.chat.Component honoringStatus = net.minecraft.network.chat.Component.translatable("status.hearthholm.honoring_memorial");
        for (int step = 0; step < 60 && !visitReady[0]; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                SettlerEntity visitor = visitorRef[0];
                if (visitor != null && visitor.hasBubble()
                        && "MemorialVisitActivity".equals(visitor.brain().currentActivity())
                        && honoringStatus.getString().equals(visitor.status().getString())) {
                    Vec3 stoneCenter = Vec3.atCenterOf(stonePositions[0]);
                    double dx = visitor.getX() - stoneCenter.x;
                    double dz = visitor.getZ() - stoneCenter.z;
                    double hDist = Math.sqrt(dx * dx + dz * dz);
                    if (hDist <= 3.1) {
                        visitReady[0] = true;
                        log("WAVE7 memorial visit honoring: hDist=" + String.format(java.util.Locale.ROOT, "%.2f", hDist)
                                + " bubble=" + visitor.bubble().getString());
                        check(!visitor.bubble().getString().contains("Tester"),
                                "Memorial visitor must speak tribute bubble, not ambient greeting: " + visitor.bubble().getString());
                    }
                }
            });
        }
        if (!visitReady[0]) {
            sp.getServer().runOnServer(server -> {
                SettlerEntity visitor = visitorRef[0];
                Vec3 stoneCenter = Vec3.atCenterOf(stonePositions[0]);
                double hDist = visitor == null ? -1 : Math.hypot(visitor.getX() - stoneCenter.x, visitor.getZ() - stoneCenter.z);
                log("WAVE7 visit debug timeout: act=" + (visitor == null ? "null" : visitor.brain().currentActivity())
                        + " status=" + (visitor == null ? "null" : visitor.status().getString())
                        + " hasVisit=" + (visitor != null && visitor.hasMemorialVisit())
                        + " hasBubble=" + (visitor != null && visitor.hasBubble())
                        + " hDist=" + hDist);
            });
        }
        check(visitReady[0], "Visitor must walk to within 3 blocks of Memorial Stone and speak a tribute bubble");

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity visitor = visitorRef[0];
            BlockPos stone = stonePositions[0];
            double sx = stone.getX() + 0.5, sz = stone.getZ() + 0.5;
            double vx = visitor.getX(), vz = visitor.getZ();
            double toX = sx - vx, toZ = sz - vz;
            double len = Math.max(0.5, Math.hypot(toX, toZ));
            double nx = toX / len, nz = toZ / len;
            double px = -nz, pz = nx;
            double midX = (sx + vx) * 0.5, midZ = (sz + vz) * 0.5;
            double camX = midX + px * 3.1 - nx * 1.2;
            double camZ = midZ + pz * 3.1 - nz * 1.2;
            double camY = stone.getY() + 0.25;
            double aimY = stone.getY() + 1.15;
            double lookDx = midX - camX, lookDz = midZ - camZ, lookDy = aimY - (camY + 1.62);
            float yaw = (float) (Math.toDegrees(Math.atan2(lookDz, lookDx)) - 90.0);
            float pitch = (float) (-Math.toDegrees(Math.atan2(lookDy, Math.hypot(lookDx, lookDz))));
            ServerPlayer p = player(server);
            p.teleportTo(sl, camX, camY, camZ, Set.of(), yaw, pitch, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.HIDDEN));
        ctx.waitTicks(4);
        ctx.takeScreenshot("hh_w7_09_memorial_visit_world");
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.FULL));

        // Let the reflection conclude and confirm mood thought + triggerRandomVisit scheduling
        ctx.waitTicks(Balance.MEMORIAL_VISIT_DURATION_TICKS + 35);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            SettlerEntity visitor = visitorRef[0];
            check(!visitor.hasMemorialVisit(), "Visitor should finish honoring memorial cleanly");
            check(visitor.hasThought("memorial_respect"), "Visitor must gain 'memorial_respect' mood thought after visit");

            st.nextMemorialVisitTick = sl.getGameTime() - 1;
            Memorials.tickSettlement(sl, st);
            check(st.nextMemorialVisitTick > sl.getGameTime() + 15000L,
                    "tickSettlement random visit trigger must reschedule next irregular visit in the future");
            if (visitor.hasMemorialVisit()) visitor.endMemorialVisit();
            st.removeResident(visitor.getUUID());
            visitor.discard();
        });

        // ---- 6. Breaking the hero stone removes morale & codec backward-compatibility check ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            SettlerEntity guardLive = guardRef[0];

            sl.destroyBlock(stonePositions[0], true);
            check(!st.hasHeroMemorial(), "Destroying only hero memorial must clear hasHeroMemorial()");
            check(!guardLive.hasFallenComradesMorale(), "Guard must lose Fallen Comrades morale once hero stone is broken");
            check(!guardLive.hasThought("for_the_fallen"), "Guard must lose 'for_the_fallen' thought");
            double revertedAtk = guardLive.getAttributeBaseValue(Attributes.ATTACK_DAMAGE);
            double revertedArmor = guardLive.getAttributeBaseValue(Attributes.ARMOR);
            check(Math.abs(revertedAtk - baseAtk[0]) < 0.01 && Math.abs(revertedArmor - baseArmor[0]) < 0.01,
                    "Guard ATK/ARMOR must revert when hero memorial breaks");

            // Codec round-trip & old-save backward-compatibility (missing fallen, chronicle, memorials, next_memorial_visit)
            JsonElement enc = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, st).getOrThrow();
            Settlement round = Settlement.CODEC.parse(JsonOps.INSTANCE, enc).getOrThrow();
            check(round.fallen.size() == st.fallen.size() && round.chronicle.size() == st.chronicle.size()
                            && round.memorials.size() == st.memorials.size()
                            && round.nextMemorialVisitTick == st.nextMemorialVisitTick,
                    "Settlement.CODEC must round-trip fallen/chronicle/memorials/next_memorial_visit");

            JsonObject oldObj = enc.getAsJsonObject().deepCopy();
            oldObj.remove("fallen");
            oldObj.remove("chronicle");
            oldObj.remove("memorials");
            oldObj.remove("next_memorial_visit");
            Settlement oldLoaded = Settlement.CODEC.parse(JsonOps.INSTANCE, oldObj).getOrThrow();
            check(oldLoaded.fallen.isEmpty() && oldLoaded.chronicle.isEmpty() && oldLoaded.memorials.isEmpty()
                            && oldLoaded.nextMemorialVisitTick == 0L,
                    "Old saves without Wave 7 fields must load cleanly with empty lists");

            // Clean up test blocks & entities cleanly
            for (int k = 1; k < stonePositions.length; k++) {
                if (stonePositions[k] != null) sl.setBlock(stonePositions[k], Blocks.AIR.defaultBlockState(), 3);
            }
            for (SettlerEntity e : List.of(guardRef[0], archerRef[0])) {
                st.removeResident(e.getUUID());
                e.discard();
            }
        });

        log("WAVE7 MENTORSHIP & MEMORIALS RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("Wave7MentorshipAndMemorialsTest failed: " + FAILS);
        }
    }
}
