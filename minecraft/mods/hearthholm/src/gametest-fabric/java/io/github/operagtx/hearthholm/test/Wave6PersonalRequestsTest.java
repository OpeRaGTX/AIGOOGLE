package io.github.operagtx.hearthholm.test;

import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.client.screen.PersonalRequestScreen;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.core.Traits;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.social.PersonalRequest;
import io.github.operagtx.hearthholm.social.PersonalRequestCatalog;
import io.github.operagtx.hearthholm.social.PersonalRequests;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.locale.Language;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave 6 — Personal Settler Requests ("!" above residents):
 * <ol>
 *   <li>Overhead floating golden "!" badge &amp; Town Hall list indicator;</li>
 *   <li>Cook's signature cocoa pie request (BRING_ITEM): dialog UI, item hand-in, honey pie gift,
 *       permanent "Devoted" trait, +1 Wits, +40 XP, lasting warm mood thought;</li>
 *   <li>Smith's 1-diamond experiment request (BRING_ITEM): dialog UI, 1 diamond consumed,
 *       +1 Strength, 5 Hearth Marks reward &amp; "Devoted" trait;</li>
 *   <li>Guard's banner-at-post request (PLACE_BLOCK): dialog before placing, accepting, placing
 *       a Settlement Banner near Patrol Post, automatic server detection ("✔!" badge &amp; bubble),
 *       completion, "Devoted" trait + max HP boost, plus vanilla banner compatibility check;</li>
 *   <li>Settler profile screen with "♥ Преданный", zero button truncation in Russian, trait roll
 *       exclusion, max-active cap &amp; already-placed skip, codec backward-compatibility, and
 *       100% localization coverage across all 22 personal requests &amp; new speech bubbles.</li>
 * </ol>
 */
final class Wave6PersonalRequestsTest {
    private static final List<String> FAILS = new ArrayList<>();

    private Wave6PersonalRequestsTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("WAVE6 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static SettlerEntity spawnResident(ServerLevel sl, Settlement st, int nameIdx, boolean female,
                                               int presetIdx, io.github.operagtx.hearthholm.core.Profession prof,
                                               BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(
                nameIdx, female, Appearance.PRESETS.get(presetIdx).pack(),
                List.of(5, 5, 5, 5, 5), List.of(io.github.operagtx.hearthholm.Hearthholm.id("cheerful")), false, -1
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
        log("WAVE6 PERSONAL REQUESTS TEST START");
        // Pre-trigger vanilla recipe/diamond advancement toasts BEFORE setLang's 120-tick wait so GUI screenshots are spotless!
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            p.getInventory().add(new ItemStack(Items.COCOA_BEANS, 2));
            p.getInventory().add(new ItemStack(Items.DIAMOND, 2));
        });
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        // Wait out remaining chat fade (200 ticks total) & advancement toasts so screenshots are spotless
        ctx.waitTicks(110);
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        final SettlerEntity[] cookRef = new SettlerEntity[1];
        final SettlerEntity[] smithRef = new SettlerEntity[1];
        final SettlerEntity[] guardRef = new SettlerEntity[1];
        final BlockPos[] postRef = new BlockPos[1];
        final BlockPos[] bannerPosRef = new BlockPos[1];
        final float[] guardHpBefore = {0f};

        // ---- 1. Localization & Catalog completeness check on client (Russian) ----
        ctx.runOnClient(mc -> {
            Language lang = Language.getInstance();
            check(lang.has("trait.hearthholm.devoted"), "Missing trait.hearthholm.devoted");
            check(lang.has("trait.hearthholm.devoted.desc"), "Missing trait.hearthholm.devoted.desc");
            check(lang.has("thought.hearthholm.personal_helped"), "Missing thought.hearthholm.personal_helped");
            for (String pool : List.of("trait_devoted", "greet_devoted", "request_hint")) {
                int n = BubbleLines.count(pool);
                check(n >= 4, "Bubble pool " + pool + " must have >= 4 lines, got " + n);
                for (int i = 0; i < n; i++) {
                    check(lang.has("bubble.hearthholm." + pool + "." + i), "Missing bubble key " + pool + "." + i);
                }
            }
            check(PersonalRequestCatalog.ALL.size() >= 20, "Catalog should have >= 20 personal requests");
            for (PersonalRequestCatalog.Spec spec : PersonalRequestCatalog.ALL) {
                for (String suf : List.of("title", "speech", "task", "hint", "thanks")) {
                    String k = "request.hearthholm." + spec.id() + "." + suf;
                    check(lang.has(k), "Missing Russian translation key: " + k);
                }
            }
            log("WAVE6 L10N check: catalogSpecs=" + PersonalRequestCatalog.ALL.size());
        });

        // ---- 2. Setup scenic square with Cook, Smith, and Guard beside Patrol Post ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos stage = O.offset(0, 0, -6);

            // Clear a tidy sunny plaza for clear screenshots
            for (int dx = -6; dx <= 8; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    sl.setBlock(stage.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 5; dy++) {
                        sl.setBlock(stage.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            // Place a Patrol Post for the Guard
            BlockPos post = stage.offset(3, 0, 0);
            sl.setBlock(post, ModBlocks.PATROL_POST.defaultBlockState(), 3);
            SettlementService.onWorkSitePlaced(sl, post, null);
            postRef[0] = post;
            bannerPosRef[0] = post.offset(2, 0, 0);

            SettlerEntity cook = spawnResident(sl, st, 1, true, 12, Professions.COOK, stage.offset(-2, 0, 0));
            SettlerEntity smith = spawnResident(sl, st, 5, false, 4, Professions.SMITH, stage.offset(0, 0, 0));
            SettlerEntity guard = spawnResident(sl, st, 10, false, 8, Professions.GUARD, stage.offset(2, 0, 0));
            guard.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            guard.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            guardHpBefore[0] = guard.getMaxHealth();

            cookRef[0] = cook;
            smithRef[0] = smith;
            guardRef[0] = guard;
            st.assignBeds();

            // Freeze briefly for the scenic world shot with floating golden "!" above Cook & Guard
            cook.setNoAi(true);
            smith.setNoAi(true);
            guard.setNoAi(true);

            check(PersonalRequests.assign(sl, st, cook, "cook_cocoa"), "Must assign cook_cocoa");
            check(PersonalRequests.assign(sl, st, guard, "guard_banner"), "Must assign guard_banner");
            check(cook.requestBadge() == 1 && guard.requestBadge() == 1, "Both cook and guard must show golden '!' badge (1)");
            check(st.resident(cook.getUUID()).hasRequest && st.resident(guard.getUUID()).hasRequest,
                    "ResidentRecord.hasRequest must sync true for Town Hall UI");

            // Give Cook a bubble as well so we visually verify "!" floats cleanly ABOVE the speech bubble
            cook.showBubble(PersonalRequestCatalog.byId("cook_cocoa").bubbleHint(), 200);
            guard.showBubble(net.minecraft.network.chat.Component.empty(), 0);

            ServerPlayer p = player(server);
            p.getInventory().clearContent();
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(sl, stage.getX() + 0.5, stage.getY() + 0.2, stage.getZ() + 5.2, Set.of(), 180f, 5f, false);
        });

        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(12);
        ctx.takeScreenshot("hh_w6_01_exclamation_world");

        // ---- 3. Town Hall People tab screenshot showing golden "!" badge on residents ----
        sp.getServer().runOnServer(server -> SettlementService.openTownHall(player(server), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.people");
        ctx.waitTicks(6);
        ctx.takeScreenshot("hh_w6_02_townhall_badge");
        ctx.setScreen(() -> null);

        // ---- 4. SCENARIO 1: Cook's cocoa pie request (accept -> bring cocoa -> complete -> Devoted!) ----
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            p.getInventory().clearContent();
            PersonalRequests.openDialog(p, cookRef[0]);
        });
        ctx.waitForScreen(PersonalRequestScreen.class);
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof PersonalRequestScreen s) {
                check(s.truncatedLabels().isEmpty(), "Cook request screen (not ready) has truncated buttons: " + s.truncatedLabels());
            }
        });
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            // Accept first while missing cocoa
            PersonalRequests.handleAction(p, new Payloads.PersonalRequestAction(cookRef[0].getId(), Payloads.PersonalRequestAction.ACCEPT));
            check(cookRef[0].personalRequest() != null && cookRef[0].personalRequest().state() == PersonalRequest.STATE_ACCEPTED,
                    "Cook request must become STATE_ACCEPTED");
            // Give player 2 cocoa beans and reopen dialog for screenshot!
            p.getInventory().add(new ItemStack(Items.COCOA_BEANS, 2));
            PersonalRequests.openDialog(p, cookRef[0]);
        });
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof PersonalRequestScreen s) {
                check(s.truncatedLabels().isEmpty(), "Cook request screen (ready) has truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w6_03_cook_request_gui");
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            Settlement st = SettlementManager.get(server).all().iterator().next();
            SettlerEntity cook = cookRef[0];
            int witsBefore = cook.profile().stat(Stat.WITS);
            int xpBefore = cook.xp(Professions.COOK.id());
            int renownBefore = st.renown;

            PersonalRequests.handleAction(p, new Payloads.PersonalRequestAction(cook.getId(), Payloads.PersonalRequestAction.COMPLETE));

            int cocoaLeft = PersonalRequests.countItem(p, Items.COCOA_BEANS);
            int piesGot = PersonalRequests.countItem(p, ModItems.food("honey_pie"));
            int witsAfter = cook.profile().stat(Stat.WITS);
            int xpAfter = cook.xp(Professions.COOK.id());
            log("WAVE6 S1 cook: cocoaLeft=" + cocoaLeft + " honeyPies=" + piesGot
                    + " devoted=" + cook.hasTrait("devoted") + " wits=" + witsBefore + "->" + witsAfter
                    + " xp=" + xpBefore + "->" + xpAfter + " thought=" + cook.hasThought("personal_helped"));
            check(cocoaLeft == 0, "2 cocoa beans must be consumed");
            check(piesGot >= 2, "Player must receive 2 Honey Pies from grateful cook, got " + piesGot);
            check(cook.hasTrait("devoted"), "Cook must gain permanent 'Devoted' trait");
            check(witsAfter == witsBefore + 1, "Cook Wits must increase by +1");
            check(xpAfter >= xpBefore + Balance.PERSONAL_REQUEST_XP, "Cook must gain bonus XP");
            check(cook.hasThought("personal_helped"), "Cook must receive warm personal_helped thought");
            check(!cook.hasPersonalRequest() && cook.requestBadge() == 0, "Cook request badge must clear after completion");
            check(st.renown == renownBefore + Balance.PERSONAL_REQUEST_RENOWN, "Settlement renown must increase by +10");
        });

        // ---- 5. SCENARIO 2: Smith's 1-diamond experiment ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            ServerPlayer p = player(server);
            check(PersonalRequests.assign(sl, st, smithRef[0], "smith_diamond"), "Must assign smith_diamond");
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.DIAMOND, 2));
            PersonalRequests.openDialog(p, smithRef[0]);
        });
        ctx.waitForScreen(PersonalRequestScreen.class);
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof PersonalRequestScreen s) {
                check(s.truncatedLabels().isEmpty(), "Smith request screen has truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w6_04_smith_diamond_gui");
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            SettlerEntity smith = smithRef[0];
            int strBefore = smith.profile().stat(Stat.STRENGTH);
            PersonalRequests.handleAction(p, new Payloads.PersonalRequestAction(smith.getId(), Payloads.PersonalRequestAction.COMPLETE));
            int diaLeft = PersonalRequests.countItem(p, Items.DIAMOND);
            int marksGot = PersonalRequests.countItem(p, ModItems.HEARTH_MARK);
            log("WAVE6 S2 smith: diaLeft=" + diaLeft + " marksGot=" + marksGot
                    + " devoted=" + smith.hasTrait("devoted") + " str=" + strBefore + "->" + smith.profile().stat(Stat.STRENGTH));
            check(diaLeft == 1, "Must consume exactly 1 diamond (1 left), got " + diaLeft);
            check(marksGot >= 5, "Smith must gift 5 Hearth Marks, got " + marksGot);
            check(smith.hasTrait("devoted"), "Smith must gain 'Devoted' trait");
            check(smith.profile().stat(Stat.STRENGTH) == strBefore + 1, "Smith Strength must increase by +1");
        });

        // ---- 6. SCENARIO 3: Guard's banner-at-post request (PLACE_BLOCK -> auto-detect -> ✔! -> complete) ----
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            PersonalRequests.openDialog(p, guardRef[0]);
        });
        ctx.waitForScreen(PersonalRequestScreen.class);
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof PersonalRequestScreen s) {
                check(s.truncatedLabels().isEmpty(), "Guard banner screen has truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w6_05_guard_banner_gui");
        ctx.setScreen(() -> null);

        // Accept guard's request, then place a Settlement Banner next to his Patrol Post!
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            SettlerEntity guard = guardRef[0];
            PersonalRequests.handleAction(p, new Payloads.PersonalRequestAction(guard.getId(), Payloads.PersonalRequestAction.ACCEPT));
            check(guard.personalRequest().state() == PersonalRequest.STATE_ACCEPTED, "Guard request must be ACCEPTED");
            // Verify cannot complete before placing banner
            PersonalRequests.handleAction(p, new Payloads.PersonalRequestAction(guard.getId(), Payloads.PersonalRequestAction.COMPLETE));
            check(guard.hasPersonalRequest() && !guard.hasTrait("devoted"), "Guard request must NOT complete without a banner!");

            // Place a Settlement Banner 2 blocks from the Patrol Post!
            sl.setBlock(bannerPosRef[0], ModBlocks.SETTLEMENT_BANNER.defaultBlockState(), 3);
        });

        // Wait for any reopened dialog packet from the negative completion check to arrive, then close it cleanly!
        ctx.waitTicks(5);
        ctx.setScreen(() -> null);

        // Wait ~35 ticks so the 1-second PersonalRequests.tickSettlement automatically detects the banner!
        ctx.waitTicks(35);
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity guard = guardRef[0];
            log("WAVE6 S3a guard banner auto-detect: state=" + (guard.personalRequest() == null ? -1 : guard.personalRequest().state())
                    + " badge=" + guard.requestBadge() + " bubble='" + guard.bubble().getString() + "'");
            check(guard.personalRequest() != null && guard.personalRequest().isReady(),
                    "Guard must automatically detect the placed Settlement Banner and switch to STATE_READY!");
            check(guard.requestBadge() == 2, "Guard overhead badge must switch to green ready indicator (2)");

            // Position camera right in front of the Guard + Patrol Post + Settlement Banner!
            ServerPlayer p = player(server);
            p.getInventory().clearContent();
            BlockPos bp = postRef[0];
            p.teleportTo(sl, bp.getX() + 0.5, bp.getY() + 0.3, bp.getZ() + 4.8, Set.of(), 180f, 6f, false);
        });
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_w6_06_guard_banner_ready");

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            SettlerEntity guard = guardRef[0];
            int perBefore = guard.profile().stat(Stat.PERCEPTION);
            PersonalRequests.handleAction(p, new Payloads.PersonalRequestAction(guard.getId(), Payloads.PersonalRequestAction.COMPLETE));
            log("WAVE6 S3b guard done: devoted=" + guard.hasTrait("devoted")
                    + " per=" + perBefore + "->" + guard.profile().stat(Stat.PERCEPTION)
                    + " maxHp=" + guardHpBefore[0] + "->" + guard.getMaxHealth());
            check(guard.hasTrait("devoted"), "Guard must gain 'Devoted' trait after hanging banner");
            check(guard.profile().stat(Stat.PERCEPTION) == perBefore + 1, "Guard Perception must increase by +1");
            check(guard.getMaxHealth() > guardHpBefore[0], "Devoted trait (+2 HP) must raise guard max health");

            // Also verify vanilla banner (Blocks.BANNER.blue() / WALL_BANNER.red()) matches BlockRule.BANNER!
            PersonalRequestCatalog.Spec bannerSpec = PersonalRequestCatalog.byId("guard_banner");
            check(bannerSpec.matchesBlock(Blocks.BANNER.blue().defaultBlockState()), "Vanilla standing banner must satisfy guard_banner");
            check(bannerSpec.matchesBlock(Blocks.WALL_BANNER.red().defaultBlockState()), "Vanilla wall banner must satisfy guard_banner");
            check(bannerSpec.matchesBlock(ModBlocks.SETTLEMENT_BANNER.defaultBlockState()), "Settlement Banner must satisfy guard_banner");
            check(bannerSpec.matchesBlock(ModBlocks.CHIEFTAIN_BANNER.defaultBlockState()), "Chieftain Banner must satisfy guard_banner");
        });

        // ---- 7. SettlerScreen of our newly Devoted Cook ("♥ Преданный") ----
        sp.getServer().runOnServer(server -> SettlementService.openSettler(player(server), cookRef[0]));
        ctx.waitForScreen(SettlerScreen.class);
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof SettlerScreen s) {
                check(s.truncatedLabels().isEmpty(), "Devoted SettlerScreen has truncated buttons: " + s.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w6_07_devoted_settler_gui");
        ctx.setScreen(() -> null);

        // Also screenshot Town Hall People tab AFTER helping all 3 -> warm "♥" badges!
        sp.getServer().runOnServer(server -> SettlementService.openTownHall(player(server), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.people");
        ctx.waitTicks(6);
        ctx.takeScreenshot("hh_w6_08_townhall_devoted");
        ctx.setScreen(() -> null);

        // ---- 8. Invariants: Traits.roll exclusion, cap=2, skip already-placed, Codec backward compatibility ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();

            // 8a. Traits.roll must NEVER randomly assign DEVOTED_ID
            for (int i = 0; i < 200; i++) {
                List<net.minecraft.resources.Identifier> rolled = Traits.roll(sl.getRandom(), 2);
                check(!rolled.contains(Traits.DEVOTED_ID), "Traits.roll must NEVER roll DEVOTED_ID randomly!");
            }

            // 8b. PersonalRequest.CODEC round-trip
            PersonalRequest pr = new PersonalRequest("guard_banner", PersonalRequest.STATE_ACCEPTED, postRef[0], 100L, 48100L);
            var encPr = PersonalRequest.CODEC.encodeStart(JsonOps.INSTANCE, pr).getOrThrow();
            var decPr = PersonalRequest.CODEC.parse(JsonOps.INSTANCE, encPr).getOrThrow();
            check(decPr.equals(pr), "PersonalRequest.CODEC round-trip mismatch: " + decPr);

            // 8c. ResidentRecord.CODEC backward-compatibility (old JSON without has_request)
            ResidentRecord rr = st.resident(cookRef[0].getUUID());
            var encRr = ResidentRecord.CODEC.encodeStart(JsonOps.INSTANCE, rr).getOrThrow();
            var oldRrJson = encRr.getAsJsonObject().deepCopy();
            oldRrJson.remove("has_request");
            ResidentRecord oldRr = ResidentRecord.CODEC.parse(JsonOps.INSTANCE, oldRrJson).getOrThrow();
            check(!oldRr.hasRequest && oldRr.profile.hasTrait(Traits.DEVOTED_ID),
                    "Old ResidentRecord save without has_request must decode cleanly with hasRequest=false & devoted trait preserved");

            // 8d. Auto-spawn respects devoted exclusion & max active cap = 2, and skips guard_banner when banner already present!
            SettlerEntity extraGuard = spawnResident(sl, st, 20, false, 3, Professions.GUARD, postRef[0].offset(-1, 0, 1));
            SettlerEntity extraFarmer = spawnResident(sl, st, 21, true, 7, Professions.FARMER, postRef[0].offset(-2, 0, 1));
            SettlerEntity extraMiner = spawnResident(sl, st, 22, false, 9, Professions.MINER, postRef[0].offset(-3, 0, 1));

            // Assign random to extraGuard beside existing banner -> must NOT pick guard_banner!
            check(PersonalRequests.assignRandomFor(sl, st, extraGuard), "Extra guard should get an alternative request");
            check(!"guard_banner".equals(extraGuard.personalRequest().id()),
                    "Must skip guard_banner when a banner is already placed at the post!");
            check(PersonalRequests.assignRandomFor(sl, st, extraFarmer), "Extra farmer should get a request");
            // Active count is now 2 == PERSONAL_REQUEST_MAX_ACTIVE -> trySpawnOne must return null!
            SettlerEntity third = PersonalRequests.trySpawnOne(sl, st);
            check(third == null, "trySpawnOne must enforce PERSONAL_REQUEST_MAX_ACTIVE=" + Balance.PERSONAL_REQUEST_MAX_ACTIVE);

            // Clean up test entities
            for (SettlerEntity e : List.of(cookRef[0], smithRef[0], guardRef[0], extraGuard, extraFarmer, extraMiner)) {
                st.removeResident(e.getUUID());
                e.discard();
            }
            sl.setBlock(bannerPosRef[0], Blocks.AIR.defaultBlockState(), 3);
            sl.setBlock(postRef[0], Blocks.AIR.defaultBlockState(), 3);
        });

        log("WAVE6 PERSONAL REQUESTS RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("Wave6PersonalRequestsTest failed: " + FAILS);
        }
    }
}
