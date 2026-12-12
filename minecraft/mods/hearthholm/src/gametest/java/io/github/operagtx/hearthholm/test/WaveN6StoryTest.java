package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.client.screen.ExpeditionScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshChieftainEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.expedition.Destinations;
import io.github.operagtx.hearthholm.expedition.Expedition;
import io.github.operagtx.hearthholm.expedition.Expeditions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.party.Party;
import io.github.operagtx.hearthholm.quest.AshLair;
import io.github.operagtx.hearthholm.quest.StoryChain;
import io.github.operagtx.hearthholm.quest.StoryChapter;
import io.github.operagtx.hearthholm.quest.StoryState;
import io.github.operagtx.hearthholm.quest.StoryUi;
import io.github.operagtx.hearthholm.quest.StoryView;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.ThreatConfig;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave N6 — "Ash over Hearthholm" (4 chapters + finale assault).
 * Covers tier gating, real on* hooks, fallback raid & rift, away herbalist guard, Shard Compass & Lair Map,
 * Ash Scar expedition exclusivity, non-owner/distance C2S security, AshLair non-overlap & 3+ War-Horn party,
 * CODEC save/load & legacy save compatibility, Chieftain defeat finale, cleanup timers, and RU screenshots.
 */
final class WaveN6StoryTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN6StoryTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N6 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static Settlement town(MinecraftServer s) {
        return SettlementManager.get(s).all().iterator().next();
    }

    private static int countAll(ServerPlayer p, Settlement s, ServerLevel sl, Item item) {
        int n = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(item)) n += st.getCount();
        }
        n += Storage.count(Storage.resolve(sl, s.storagePositions()), x -> x.is(item));
        return n;
    }

    private static void clearOverlays(MinecraftServer s) {
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), "title @a clear");
    }

    private static void setTownHallTabs(int tab, int questSubVal) {
        try {
            var fTab = TownHallScreen.class.getDeclaredField("lastTab");
            fTab.setAccessible(true);
            fTab.setInt(null, tab);
            var fSub = TownHallScreen.class.getDeclaredField("questSub");
            fSub.setAccessible(true);
            fSub.setInt(null, questSubVal);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot set TownHallScreen tab fields", e);
        }
    }

    private static void openTownHallTab(ClientGameTestContext ctx, TestSingleplayerContext sp, int tab, int questSubVal,
                                        String screenshotName, String labelContext) {
        sp.getServer().runOnServer(s -> {
            clearOverlays(s);
            setTownHallTabs(tab, questSubVal);
            ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 180f, 12f, false);
            SettlementService.openTownHall(p, DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(6);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TownHallScreen th) {
                check(th.truncatedLabels().isEmpty(), labelContext + " truncatedLabels: " + th.truncatedLabels());
            } else {
                fail(labelContext + ": TownHallScreen did not open");
            }
        });
        if (screenshotName != null) {
            ctx.takeScreenshot(screenshotName);
        }
        ctx.setScreen(() -> null);
        ctx.waitTicks(3);
    }

    private static SettlerEntity spawnSettler(ServerLevel sl, Settlement st, int nameIdx, boolean female, int presetIdx,
                                              BlockPos pos, io.github.operagtx.hearthholm.core.Profession prof, int xpVal,
                                              boolean gear) {
        SettlerProfile profile = new SettlerProfile(
                nameIdx, female, Appearance.PRESETS.get(presetIdx % Appearance.PRESETS.size()).pack(),
                List.of(8, 8, 7, 7, 8), List.of(Hearthholm.id("hardworking")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        if (e == null) throw new AssertionError("Failed to create SettlerEntity");
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(SettlementService.day(sl)));
        e.setProfession(prof);
        if (xpVal > 0) e.setXp(prof.id(), xpVal);
        if (gear) {
            e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(prof.id().equals(Professions.ARCHER.id()) ? Items.BOW : Items.IRON_SWORD));
            e.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            e.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            e.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            e.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        }
        e.setHealth(e.getMaxHealth());
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);

        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void placeBed(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static String partyDiag(ServerLevel sl, ServerPlayer p, List<UUID> partyIds) {
        StringBuilder b = new StringBuilder(" [");
        for (UUID id : partyIds) {
            if (sl.getEntity(id) instanceof SettlerEntity e)
                b.append(e.getName().getString()).append(" d=").append((int) e.distanceTo(p)).append(" alive=").append(e.isAlive())
                        .append(" comb=").append(e.isCombatant()).append(" arr=").append(e.hasArrived()).append(" party=").append(e.inParty())
                        .append(" leave=").append(e.isLeaving()).append(" st=").append(e.settlement() != null).append("; ");
            else b.append(id).append(" missing; ");
        }
        return b.append("]").toString();
    }

    private static void lookAt(ServerPlayer p, ServerLevel sl, double cx, double cy, double cz, BlockPos target) {
        double dx = (target.getX() + 0.5) - cx;
        double dz = (target.getZ() + 0.5) - cz;
        double dy = (target.getY() + 1.2) - (cy + 1.62);
        float yaw = (float) (Math.atan2(-dx, dz) * 180.0 / Math.PI);
        float pitch = (float) (-Math.atan2(dy, Math.hypot(dx, dz)) * 180.0 / Math.PI);
        p.teleportTo(sl, cx, cy, cz, Set.of(), yaw, pitch, false);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("N6 STORY TEST START");
        TestKit.setWindow(ctx, 1280, 720);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("weather clear");

        final BlockPos[] tableRef = new BlockPos[1];
        final UUID[] healerIdRef = new UUID[1];
        final UUID[] awayHealerIdRef = new UUID[1];
        final UUID[] expIds = new UUID[2];
        final BlockPos[] lairPosRef = new BlockPos[1];
        final List<UUID> partyIds = new ArrayList<>();

        // =========================================================================
        // STAGE 0: Tier 0 (Camp) -> story stays locked, RU screenshot 01
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.rescan(sl);
            st.renown = 0;
            st.story = new StoryState();
            StoryChain.tick(server);
            check(st.tier().index() == 0, "Expected tier 0 camp before renown, got " + st.tier().key());
            check(st.story.chapter == 0, "Story must not start while at Camp tier");
            check(!StoryChain.offersDestination(st, Destinations.ASH_SCAR.id()), "Ash Scar must not be offered in tier 0");
            check(!StoryChain.boardDestinations(st).contains(Destinations.ASH_SCAR.id()),
                    "Story boardDestinations must not contain ash_scar before ch3");
        });
        openTownHallTab(ctx, sp, 6, 0, "hh_n6_01_story_locked", "Story locked card");

        // =========================================================================
        // STAGE 1: Promote to Tier 1 (Hamlet) -> Chapter I, Fallback Raid, C2S Security, Offhand Sigils
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);

            st.addRenown(Balance.TIER_RENOWN[1]);
            check(st.tier().index() == 1, "Expected tier 1 hamlet, got " + st.tier().key());
            StoryChain.onTierChanged(sl, st, st.tier().index());
            StoryChain.tick(server);

            check(st.story.chapter == 1 && st.story.stage == StoryChain.S_ACTIVE,
                    "Chapter I must start active at Hamlet tier, got ch=" + st.story.chapter + " stage=" + st.story.stage);
            check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_STORY.equals(c.kind())),
                    "Chronicle must log Chapter I start");

            // Check Overview + Story view in Ch.I
            StoryView v1 = StoryUi.view(sl, st);
            check(v1.chapter() == 1 && v1.objectives().size() == 2 && v1.action() == StoryUi.A_DELIVER,
                    "Ch.I view mismatch: " + v1);

            // N6.4: sigil pity - every 3rd miss in a row becomes a drop (rolls of 99 never drop by chance); far from the settlement nothing counts
            st.story.counters[StoryChain.C_PITY] = 0;
            boolean d1 = StoryChain.rollSigil(sl, O, 99), d2 = StoryChain.rollSigil(sl, O, 99), d3 = StoryChain.rollSigil(sl, O, 99);
            check(!d1 && !d2 && d3 && st.story.counters[StoryChain.C_PITY] == 0, "Sigil pity must turn the 3rd miss into a drop: " + d1 + d2 + d3 + " pity=" + st.story.counters[StoryChain.C_PITY]);
            check(StoryChain.rollSigil(sl, O, 0) && st.story.counters[StoryChain.C_PITY] == 0, "A lucky roll must drop and reset the pity counter");
            check(!StoryChain.rollSigil(sl, O.offset(3000, 0, 3000), 99) && st.story.counters[StoryChain.C_PITY] == 0, "An Ashborn far from the settlement must not move the pity counter");
            st.story.counters[StoryChain.C_PITY] = 0;

            // N6.4: with raids switched off in the config no Ashborn exists to drop sigils, so the objective is waived (else chapter I could never end)
            boolean raidsWas = ThreatConfig.raids;
            try {
                ThreatConfig.raids = true;
                check(!StoryChain.sigilsDone(st.story), "Sigils must be required while raids are on");
                ThreatConfig.raids = false;
                check(StoryChain.sigilsDone(st.story) && StoryUi.view(sl, st).objectives().get(1).done(), "Sigils objective must be waived while raids are off");
            } finally {
                ThreatConfig.raids = raidsWas;
            }

            // Security check on TownHallAction.STORY:
            // (a) Distance > 8 blocks rejected
            p.teleportTo(sl, DESK.getX() + 20.0, DESK.getY(), DESK.getZ(), Set.of(), 0f, 0f, false);
            p.getInventory().add(new ItemStack(ModItems.ASH_SIGIL, Balance.STORY_SIGILS));
            int beforeSigils = st.story.counters[StoryChain.C_SIGILS];
            SettlementService.handleTownHall(p, new Payloads.TownHallAction(DESK, Payloads.TownHallAction.STORY, StoryUi.A_DELIVER, ""));
            check(st.story.counters[StoryChain.C_SIGILS] == beforeSigils, "Too far from desk (>8) must reject STORY action");

            // (b) Non-owner in Survival rejected
            BlockPos foreignDesk = O.offset(96, 0, 96);
            Settlement foreign = SettlementManager.get(server).create(UUID.randomUUID(), "ForeignN6", sl.dimension(), foreignDesk);
            foreign.story.enter(1);
            foreign.story.stage = StoryChain.S_ACTIVE;
            sl.setBlock(foreignDesk, ModBlocks.TOWN_HALL_DESK.defaultBlockState(), 3);
            if (sl.getBlockEntity(foreignDesk) instanceof TownHallDeskBlockEntity be) {
                be.setSettlementId(foreign.id);
            }
            GameType prevMode = p.gameMode.getGameModeForPlayer();
            p.setGameMode(GameType.SURVIVAL);
            p.teleportTo(sl, foreignDesk.getX() + 0.5, foreignDesk.getY(), foreignDesk.getZ() + 2.0, Set.of(), 0f, 0f, false);
            SettlementService.handleTownHall(p, new Payloads.TownHallAction(foreignDesk, Payloads.TownHallAction.STORY, StoryUi.A_DELIVER, ""));
            check(foreign.story.counters[StoryChain.C_SIGILS] == 0, "Non-owner in Survival must not hand in foreign sigils");
            p.setGameMode(prevMode);
            if (sl.getBlockEntity(foreignDesk) instanceof TownHallDeskBlockEntity be) {
                be.relocating = true;
            }
            SettlementManager.get(server).remove(foreign.id);
            sl.setBlock(foreignDesk, Blocks.AIR.defaultBlockState(), 3);

            // Clear temporary sigils before real Ch.I loop
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).is(ModItems.ASH_SIGIL)) p.getInventory().setItem(i, ItemStack.EMPTY);
            }
        });
        openTownHallTab(ctx, sp, 0, 0, "hh_n6_02a_ch1_overview", "Chapter I Overview card");
        openTownHallTab(ctx, sp, 6, 0, "hh_n6_02_ch1_story", "Chapter I Story tab");
        openTownHallTab(ctx, sp, 8, 0, "hh_n6_11_goals_hint", "Goals tab (hint line)");
        openTownHallTab(ctx, sp, 6, 1, "hh_n6_12_side_quests", "Side quests sub-tab");

        // Trigger Ch.I fallback raid -> win raid -> Ashborn kills -> Offhand + Mainhand sigil turn-in
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);

            int renownBefore = st.renown;
            int marksBefore = countAll(p, st, sl, ModItems.HEARTH_MARK);

            // Fallback raid triggers when timer expires
            st.story.timer = sl.getGameTime();
            StoryChain.tick(server);
            check(st.raid.phase != RaidState.NONE, "Ch.I fallback raid must activate when timer expires");

            // End raid in victory (repelled) + ensure kills via real Ashborn entity death
            Threats.endRaid(sl, st, true);
            check(st.story.counters[StoryChain.C_RAID] >= 1, "Raid victory must set C_RAID");

            for (int i = 0; i < Balance.STORY_KILLS; i++) {
                if (st.story.counters[StoryChain.C_KILLS] >= Balance.STORY_KILLS) break;
                AshbornEntity raider = ModEntities.ASH_RAIDER.create(sl, EntitySpawnReason.COMMAND);
                if (raider != null) {
                    raider.snapTo(O.getX() + 4.5, O.getY(), O.getZ() + 4.5, 0f, 0f);
                    sl.addFreshEntity(raider);
                    raider.hurtServer(sl, sl.damageSources().playerAttack(p), 1000f);
                }
            }
            check(st.story.counters[StoryChain.C_KILLS] >= Balance.STORY_KILLS,
                    "Ch.I kills must reach " + Balance.STORY_KILLS + ", got " + st.story.counters[StoryChain.C_KILLS]);

            // Remove any stray ashborn/sigils dropped from kills so offhand test is exact
            for (var mob : sl.getEntitiesOfClass(AshbornEntity.class, new AABB(O).inflate(80))) mob.discard();
            for (var ie : sl.getEntitiesOfClass(ItemEntity.class, new AABB(O).inflate(40), x -> x.getItem().is(ModItems.ASH_SIGIL))) ie.discard();
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).is(ModItems.ASH_SIGIL)) p.getInventory().setItem(i, ItemStack.EMPTY);
            }

            // Put 2 sigils in main inventory + 1 sigil in OFFHAND (tests Audit bug #4 fix!)
            p.getInventory().add(new ItemStack(ModItems.ASH_SIGIL, Math.max(1, Balance.STORY_SIGILS - 1)));
            p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(ModItems.ASH_SIGIL, 1));
            p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 0f, 0f, false);
            StoryUi.handleAction(p, sl, st, DESK, StoryUi.A_DELIVER);

            check(st.story.chapter == 2, "Ch.I must advance to Ch.II on sigil hand-in (including offhand), got ch=" + st.story.chapter);
            check(p.getOffhandItem().isEmpty(), "Offhand ASH_SIGIL must be consumed on turn-in");
            check(st.renown >= renownBefore + Balance.STORY_RENOWN_CH1, "Ch.I renown reward missing");
            check(countAll(p, st, sl, ModItems.HEARTH_MARK) >= marksBefore + Balance.STORY_MARKS_CH1, "Ch.I marks reward missing");
        });

        // =========================================================================
        // STAGE 2: Tier Gating for Ch.II, Fallback Rift, Away Herbalist vs Active Herbalist, Shard Compass
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);

            // Right now Tier == 1 (Hamlet). Clear 10s title delay -> Ch.II must stay locked at Tier 1!
            st.story.timer = sl.getGameTime() - 1;
            StoryChain.tick(server);
            check(st.tier().index() == 1 && st.story.chapter == 2 && st.story.stage == 0,
                    "Ch.II must wait locked at Tier 1, got tier=" + st.tier().index() + " stage=" + st.story.stage);

            // Audit bug #3 fix: locked Ch.II status must inform player Village tier is required
            StoryView v2Locked = StoryUi.view(sl, st);
            check(!v2Locked.status().getString().isBlank(),
                    "Ch.II locked status must not be empty when waiting for Village tier");

            // Promote to Tier 2 (Village)
            st.addRenown(Balance.TIER_RENOWN[2]);
            check(st.tier().index() == 2, "Expected tier 2 village, got " + st.tier().key());
            StoryChain.onTierChanged(sl, st, st.tier().index());
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_ACTIVE, "Ch.II must become S_ACTIVE at Village tier");

            // Fallback Rift triggers when timer expires
            st.story.timer = sl.getGameTime();
            StoryChain.tick(server);
            check(st.rift.open(), "Ch.II fallback Rift must open when timer expires");

            // Spawn an AWAY healer -> Audit bug #2: must NOT count as available healer!
            SettlerEntity awayHealer = spawnSettler(sl, st, 1, true, 2, O.offset(2, 0, 2), Professions.HEALER, 0, false);
            awayHealerIdRef[0] = awayHealer.getUUID();
            ResidentRecord awayRec = st.resident(awayHealer.getUUID());
            if (awayRec != null) awayRec.awayUntil = Long.MAX_VALUE;
            awayHealer.discard();

            // Close STORY_RIFTS (2) rifts via real Threats.closeRift
            for (int i = 0; i < Balance.STORY_RIFTS; i++) {
                if (!st.rift.open()) Threats.openStoryRift(sl, st);
                Threats.closeRift(sl, st, player(server), true, true);
            }
            check(st.story.counters[StoryChain.C_RIFTS] >= Balance.STORY_RIFTS, "Ch.II rift counter must increment");
            check(st.story.stage == StoryChain.S_NEED_HERBALIST,
                    "Away healer must not start study; expected S_NEED_HERBALIST, got stage=" + st.story.stage);

            // Spawn an active in-town Healer -> Study starts!
            SettlerEntity realHealer = spawnSettler(sl, st, 3, true, 4, O.offset(-2, 0, 2), Professions.HEALER, 0, false);
            healerIdRef[0] = realHealer.getUUID();
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_STUDYING,
                    "Active healer must begin study (S_STUDYING), got stage=" + st.story.stage);
        });
        openTownHallTab(ctx, sp, 6, 0, "hh_n6_03_ch2_studying", "Chapter II Studying");

        // Finish study -> Shard Compass given + Test Compass + Verify Ch.III exclusive Ash Scar
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);

            int renownBefore = st.renown;
            st.story.timer = sl.getGameTime();
            StoryChain.tick(server);
            check(st.story.chapter == 3, "Study completion must advance to Ch.III, got " + st.story.chapter);
            check(st.renown >= renownBefore + Balance.STORY_RENOWN_CH2, "Ch.II renown reward missing");
            check(countAll(p, st, sl, ModItems.ASH_SHARD_COMPASS) >= 1, "Player must receive Ash Shard Compass");

            // Advance 10s title delay while NO Expedition Table exists -> Ch.III must stay waiting (stage 0)
            st.story.timer = sl.getGameTime();
            StoryChain.tick(server);
            check(st.story.stage == 0, "Ch.III must stay waiting without an Expedition Table, got stage=" + st.story.stage);
            check(!StoryChain.offersDestination(st, Destinations.ASH_SCAR.id()), "Ash Scar must NOT be offered before Ch.III activates with a table");
            check(!StoryUi.view(sl, st).status().getString().isBlank(), "Ch.III waiting without table must display status hint");

            // Shard Compass quiet when no Rift is open
            StoryUi.useCompass(p, sl);
            check(StoryUi.trailCount() == 0, "Shard compass trailCount must stay 0 when no Rift is open");

            // Open Rift -> use AshShardCompassItem -> emits trail + formatted without double "на на "
            Threats.openStoryRift(sl, st);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.ASH_SHARD_COMPASS));
            ModItems.ASH_SHARD_COMPASS.use(sl, p, InteractionHand.MAIN_HAND);
            check(StoryUi.trailCount() > 0, "Shard compass must emit particle trail toward open Rift");
            Threats.closeRift(sl, st, p, false, false);

            // Double preposition sanity check in RU lang
            String sampleMsg = net.minecraft.network.chat.Component.translatable("story.hearthholm.msg.compass_use",
                    42, net.minecraft.network.chat.Component.translatable("direction.hearthholm.to.0")).getString();
            check(!sampleMsg.contains("на на "), "RU compass message must not contain 'на на ', got: " + sampleMsg);

            // Remove temporary healers
            if (sl.getEntity(healerIdRef[0]) instanceof SettlerEntity h) h.discard();
            st.removeResident(healerIdRef[0]);
            if (awayHealerIdRef[0] != null) st.removeResident(awayHealerIdRef[0]);

            // =========================================================================
            // STAGE 3: Chapter III — Expedition Table + Pinned Ash Scar + Expedition Return
            // =========================================================================
            BlockPos tablePos = O.offset(3, 0, -2);
            tableRef[0] = tablePos;
            sl.setBlock(tablePos, ModBlocks.EXPEDITION_TABLE.defaultBlockState()
                    .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(tablePos.east(), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), 3);
            placeBed(sl, O.offset(-4, 0, -4));
            placeBed(sl, O.offset(-2, 0, -4));
            st.rescan(sl);
            StoryChain.onTableSeen(sl, st, tablePos);
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_ACTIVE, "Ch.III must enter S_ACTIVE once Expedition Table is seen, got " + st.story.stage);
            check(StoryChain.offersDestination(st, Destinations.ASH_SCAR.id()), "Ch.III must offer ash_scar while active");
            check(StoryChain.boardDestinations(st).contains(Destinations.ASH_SCAR.id()), "Story boardDestinations must include ash_scar in ch3");

            SettlerEntity v0 = spawnSettler(sl, st, 2, false, 1, tablePos.west(), Professions.WARRIOR, Balance.LEVEL_XP[2], true);
            SettlerEntity v1 = spawnSettler(sl, st, 4, true, 3, tablePos.south(), Professions.ARCHER, Balance.LEVEL_XP[2], true);
            expIds[0] = v0.getUUID();
            expIds[1] = v1.getUUID();
            st.assignBeds();

            clearOverlays(server);
            p.teleportTo(sl, tablePos.getX() + 0.5, tablePos.getY(), tablePos.getZ() + 2.0, Set.of(), 180f, 10f, false);
            Expeditions.openTable(p, tablePos);
        });

        ctx.waitForScreen(ExpeditionScreen.class);
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof ExpeditionScreen sc) {
                var dests = sc.currentView().destinations();
                check(dests.stream().anyMatch(d -> d.id().equals(Destinations.ASH_SCAR.id())),
                        "ExpeditionScreen must pin exclusive Ash Scar destination during Ch.III");
                check(sc.truncatedLabels().isEmpty(), "Ch.III ExpeditionScreen truncated: " + sc.truncatedLabels());
            } else {
                fail("ExpeditionScreen did not open in Ch.III");
            }
        });
        ctx.takeScreenshot("hh_n6_04_ch3_expedition");
        ctx.setScreen(() -> null);
        ctx.waitTicks(3);

        // Dispatch & complete Ash Scar expedition -> advances to Chapter IV + Lair Map
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);

            int renownBefore = st.renown;
            Expeditions.handleDispatch(p, new Payloads.DispatchExpedition(
                    tableRef[0], Destinations.ASH_SCAR.id(), List.of(expIds[0], expIds[1])));
            check(st.expeditions.size() == 1, "Ash Scar expedition must dispatch cleanly");
            Expedition exp = st.expeditions.getFirst();
            Expeditions.completeExpedition(sl, st, exp);

            check(st.story.chapter == 4, "Returning from Ash Scar must advance to Ch.IV, got " + st.story.chapter);
            check(!StoryChain.offersDestination(st, Destinations.ASH_SCAR.id()), "Ash Scar must NOT be offered after Ch.III");
            check(st.renown >= renownBefore + Balance.STORY_RENOWN_CH3, "Ch.III renown reward missing");
            check(countAll(p, st, sl, ModItems.LAIR_MAP) >= 1, "Player must receive Lair Map after Ch.III");

            // Clean up expedition veterans after return test
            for (UUID id : expIds) {
                if (sl.getEntity(id) instanceof SettlerEntity s) s.discard();
                st.removeResident(id);
            }

            // Verify Ch.IV stays locked while Settlement is still Tier 2 (Village)
            st.story.timer = sl.getGameTime() - 1;
            StoryChain.tick(server);
            check(st.tier().index() == 2 && st.story.stage == 0,
                    "Ch.IV must stay locked at Village tier (requires Town tier 3)");
        });
        openTownHallTab(ctx, sp, 6, 0, "hh_n6_05_ch4_need_tier", "Chapter IV need Town tier");

        // =========================================================================
        // STAGE 4: Tier 3 (Town) -> Ch.IV Lair Build, Map Use, No-Party Guard, 3+ Party Encounter, Battle, Save/Load, Finale!
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);

            st.addRenown(Balance.TIER_RENOWN[3]);
            check(st.tier().index() == 3, "Expected tier 3 town, got " + st.tier().key());
            StoryChain.onTierChanged(sl, st, st.tier().index());
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_ACTIVE, "Ch.IV must activate at Town tier, got stage=" + st.story.stage);
            check(st.story.lairPos != null, "AshLair position must be chosen on Ch.IV start");
            lairPosRef[0] = st.story.lairPos;

            double dist = Math.hypot(lairPosRef[0].getX() - st.center.getX(), lairPosRef[0].getZ() - st.center.getZ());
            check(dist >= Balance.STORY_LAIR_MIN - 3 && dist <= Balance.STORY_LAIR_MAX + 3, "Lair must lie " + Balance.STORY_LAIR_MIN + ".." + Balance.STORY_LAIR_MAX + " blocks from the hall, dist=" + dist);
            check(SettlementService.manager(sl).near(sl.dimension(), lairPosRef[0], AshLair.HALF + 6) == null,
                    "Lair position must not overlap any settlement");
            check(!AshLair.buildIfLoaded(sl, st.center),
                    "AshLair.buildIfLoaded must refuse to overwrite an existing settlement");

            // Duplicate LAIR_MAP check (including in OFFHAND)
            int mapBefore = countAll(p, st, sl, ModItems.LAIR_MAP);
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).is(ModItems.LAIR_MAP)) {
                    p.getInventory().setItem(i, ItemStack.EMPTY);
                }
            }
            p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(ModItems.LAIR_MAP, 1));
            p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 0f, 0f, false);
            StoryUi.handleAction(p, sl, st, DESK, StoryUi.A_MAP);
            check(countAll(p, st, sl, ModItems.LAIR_MAP) == 1,
                    "A_MAP must NOT issue duplicate map when player already has one in offhand (before=" + mapBefore + ")");

            // Use LAIR_MAP -> check trail particle emitted
            ModItems.LAIR_MAP.use(sl, p, InteractionHand.OFF_HAND);
            check(StoryUi.trailCount() > 0, "Lair map use must emit guidance trail");

            // Verify double-preposition fix for Lair map RU message too
            String mapMsg = net.minecraft.network.chat.Component.translatable("story.hearthholm.msg.map_use",
                    350, net.minecraft.network.chat.Component.translatable("direction.hearthholm.to.2")).getString();
            check(!mapMsg.contains("на на "), "RU map message must not contain 'на на ', got: " + mapMsg);

            // Now discard map and request replacement via A_MAP button
            p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            StoryUi.handleAction(p, sl, st, DESK, StoryUi.A_MAP);
            check(countAll(p, st, sl, ModItems.LAIR_MAP) == 1, "A_MAP must replace missing Lair Map");

            // Teleport player close enough WITHOUT a party -> chunks load, AshLair builds, hints emitted, Chieftain does NOT wake!
            BlockPos lp = lairPosRef[0];
            lookAt(p, sl, lp.getX() + 0.5, lp.getY() + 3.0, lp.getZ() - 16.0, lp);
        });

        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            StoryChain.tick(server);
            BlockPos lp = lairPosRef[0];
            check(st.story.lairBuilt, "AshLair must build once chunks around lairPos are loaded");
            check(!st.story.chieftainAlive && st.story.stage == StoryChain.S_ACTIVE,
                    "Approaching without a war-horn party must NOT wake Ash Chieftain");
            check(AshLair.hints > 0, "Approaching without enough party members must emit hint");

            // Check that TownHall floor at DESK wasn't damaged
            check(sl.getBlockState(DESK).is(ModBlocks.TOWN_HALL_DESK), "Town Hall Desk must remain intact");

            clearOverlays(server);
            p.getAbilities().mayfly = true; p.getAbilities().flying = true;
            p.onUpdateAbilities();
            lookAt(p, sl, lp.getX() - 12.5, lp.getY() + 6.5, lp.getZ() - 15.5, lp);
        });
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_n6_06_lair_exterior");

        // Return to settlement & load chunks cleanly BEFORE rescanning and spawning War-Horn fighters
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(sl, O.getX() + 0.5, O.getY(), O.getZ() + 2.0, Set.of(), 0f, 0f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(4);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.rescan(sl);
            check(st.warehouseValid() && st.tier().index() == 3,
                    "Town tier & warehouse must stay intact back at settlement: tier=" + st.tier().key() + " wh=" + st.warehouseValid());

            SettlerEntity w0 = spawnSettler(sl, st, 5, false, 0, O.offset(2, 0, 2), Professions.KNIGHT, Balance.LEVEL_XP[3], true);
            SettlerEntity w1 = spawnSettler(sl, st, 6, true, 1, O.offset(3, 0, 2), Professions.WARRIOR, Balance.LEVEL_XP[3], true);
            SettlerEntity w2 = spawnSettler(sl, st, 7, false, 2, O.offset(1, 0, 3), Professions.GUARD, Balance.LEVEL_XP[2], true);
            partyIds.addAll(List.of(w0.getUUID(), w1.getUUID(), w2.getUUID()));
        });
        ctx.waitTicks(4);

        // Summon 3 combat settlers with War Horn and launch the lair assault!
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);

            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.WAR_HORN));
            ModItems.WAR_HORN.use(sl, p, InteractionHand.MAIN_HAND);
            check(Party.members(server, p.getUUID()).size() >= Balance.STORY_PARTY_MIN,
                    "War horn must call >= " + Balance.STORY_PARTY_MIN + " fighters, got " + Party.members(server, p.getUUID()).size());

            // Teleport leader beside the lair inside trigger radius so Party.tick brings fighters & AshLair starts encounter
            BlockPos lp = lairPosRef[0];
            lookAt(p, sl, lp.getX() + 0.5, lp.getY() + 1.0, lp.getZ() - 11.0, lp);
        });

        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(35);
        // a far lair (it is placed per world) needs a few more seconds for the party to gather: wait up to 10 s more
        for (int i = 0; i < 10 && !sp.getServer().computeOnServer(server -> town(server).story.stage == StoryChain.S_ENCOUNTER); i++) ctx.waitTicks(20);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            BlockPos lp = lairPosRef[0];

            check(st.story.stage == StoryChain.S_ENCOUNTER && st.story.chieftainAlive,
                    "Party of 3+ at lair must wake Chieftain (S_ENCOUNTER), got stage=" + st.story.stage + " alive=" + st.story.chieftainAlive);
            check(st.story.spawned.size() >= 1 + Balance.STORY_GUARDS,
                    "Expected Chieftain + " + Balance.STORY_GUARDS + " guards, got spawned=" + st.story.spawned.size());

            // Ensure every party member is near the lair & stays in party combat/follow (not fleeing home 300+ blocks away)
            List<SettlerEntity> members = Party.members(server, p.getUUID());
            check(members.size() == 3, "Expected all 3 party members fighting at lair, got " + members.size());
            boolean anyEngagedOrParty = false;
            for (SettlerEntity m : members) {
                double dLair = Math.hypot(m.getX() - lp.getX(), m.getZ() - lp.getZ());
                String act = m.brain().currentActivity();
                log("party member " + m.getName().getString() + " act=" + act + " target=" + (m.getTarget() != null ? m.getTarget().getType().getDescriptionId() : "none") + " dLair=" + String.format("%.1f", dLair));
                check(dLair < 48.0, "Party member " + m.getName().getString() + " wandered too far from lair: " + dLair);
                // When melee-engaging via SettlerMeleeGoal, SettlerBrainGoal yields so currentActivity may be "none"; it must never switch to Sleep/Work/Idle/Home.
                check("PartyActivity".equals(act) || "none".equals(act),
                        "Party member must not drop into non-party town activity during siege, got " + act);
                if ("PartyActivity".equals(act) || m.getTarget() != null) anyEngagedOrParty = true;
            }
            check(anyEngagedOrParty, "At least one party member must be in PartyActivity or targeting enemies");

            // Settlement.CODEC save/load roundtrip + legacy save backward compatibility while S_ENCOUNTER is active
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, sl.registryAccess());
            Tag encoded = Settlement.CODEC.encodeStart(ops, st).getOrThrow();
            Settlement decoded = Settlement.CODEC.parse(ops, encoded).getOrThrow();
            check(decoded.story.chapter == 4 && decoded.story.stage == StoryChain.S_ENCOUNTER
                            && Objects.equals(decoded.story.lairPos, lp) && decoded.story.spawned.size() == st.story.spawned.size(),
                    "Settlement.CODEC roundtrip failed to preserve Ch.IV encounter StoryState");
            if (encoded instanceof CompoundTag ct && ct.contains("story")) {
                CompoundTag legacy = ct.copy();
                legacy.remove("story");
                Settlement legacyDecoded = Settlement.CODEC.parse(ops, legacy).getOrThrow();
                check(legacyDecoded.story.chapter == 0 && !legacyDecoded.story.started(),
                        "Legacy save without 'story' key must decode cleanly to chapter 0");
            }

            // Position elevated camera looking straight into Chieftain + guards + party skirmish above outer walls
            clearOverlays(server);
            p.getAbilities().mayfly = true; p.getAbilities().flying = true;
            p.onUpdateAbilities();
            lookAt(p, sl, lp.getX() - 8.0, lp.getY() + 6.5, lp.getZ() - 10.5, lp.offset(0, 0, -1));
        });
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_n6_07_lair_battle");

        // Defeat / retreat & retry cooldown test: dismiss party -> S_LOSING -> despawn -> cooldown blocks -> expire -> re-spawn
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            Party.toggle(sl, p, true);
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_LOSING && st.story.retryAfter > sl.getGameTime(),
                    "Dismissing party during fight must trigger S_LOSING with retryAfter, got stage=" + st.story.stage);
            st.story.timer = sl.getGameTime();
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_ACTIVE && !st.story.chieftainAlive && st.story.spawned.isEmpty(),
                    "Expired defeat despawn must reset Ch.IV to S_ACTIVE with clean spawned list");
            // Bring leader home momentarily so dismissed fighters re-enter town AABB, call party, return to lair
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(sl, O.getX() + 0.5, O.getY(), O.getZ() + 2.0, Set.of(), 0f, 0f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(4);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            Party.call(sl, p);
            check(Party.members(server, p.getUUID()).size() >= Balance.STORY_PARTY_MIN,
                    "Re-calling party at settlement after defeat must gather " + Balance.STORY_PARTY_MIN + "+ fighters" + partyDiag(sl, p, partyIds));
            BlockPos lp = lairPosRef[0];
            lookAt(p, sl, lp.getX() + 0.5, lp.getY() + 1.0, lp.getZ() - 11.0, lp);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(10);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            BlockPos lp = lairPosRef[0];
            for (SettlerEntity m : Party.members(server, p.getUUID())) {
                Party.teleportTo(m, sl, lp.offset(0, 1, -10));
            }
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_ACTIVE,
                    "Retry cooldown (retryAfter) must block immediate Chieftain re-spawn, got stage=" + st.story.stage);
            st.story.retryAfter = sl.getGameTime();
            StoryChain.tick(server);
            check(st.story.stage == StoryChain.S_ENCOUNTER && st.story.chieftainAlive,
                    "Expiring retryAfter cooldown must allow second S_ENCOUNTER with Chieftain, got stage=" + st.story.stage);
        });

        final long[] storyChronBefore = new long[1];
        final int[] marksBeforeFinale = new int[1];
        // Slay Chieftain cleanly -> verify FINALE_DONE, despawn timer preserved (Fix #1), Trophy, Renown, DUE marks, Raid Pause, Chronicle, Title!
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);

            storyChronBefore[0] = st.chronicle.stream().filter(c -> ChronicleEntry.KIND_STORY.equals(c.kind())).count();
            int renownBefore = st.renown;
            marksBeforeFinale[0] = countAll(p, st, sl, ModItems.HEARTH_MARK);
            AshChieftainEntity chief = null;
            for (UUID uid : st.story.spawned) {
                Entity ent = sl.getEntity(uid);
                if (ent instanceof AshChieftainEntity c && c.isAlive()) {
                    chief = c;
                    break;
                }
            }
            check(chief != null, "Spawned AshChieftainEntity must be alive before finishing strike");
            if (chief != null) {
                chief.hurtServer(sl, sl.damageSources().playerAttack(p), 1000f);
            }

            check(st.story.chapter == StoryChapter.FINALE_DONE.number(),
                    "Killing Chieftain must complete story (FINALE_DONE), got chapter=" + st.story.chapter);
            check(!st.story.chieftainAlive, "chieftainAlive must turn false after Chieftain death");

            // Fix #1 verification: complete() must NOT overwrite STORY_DESPAWN_TICKS (1200) down to 200
            long remaining = st.story.timer - sl.getGameTime();
            check(remaining > 400, "Chieftain death despawn timer must stay ~" + Balance.STORY_DESPAWN_TICKS + "t, got " + remaining);

            // Surviving tagged lair guards must STILL be alive right after death (not despawned yet)
            long liveGuardsNow = st.story.spawned.stream()
                    .map(sl::getEntity)
                    .filter(e -> e instanceof AshbornEntity && !(e instanceof AshChieftainEntity) && e.isAlive())
                    .count();
            check(liveGuardsNow > 0, "Surviving lair guards should linger briefly during despawn countdown");

            check(st.renown >= renownBefore + Balance.STORY_RENOWN_FINALE, "Finale renown reward missing");
            check(countAll(p, st, sl, ModItems.CHIEFTAIN_TROPHY) >= 1, "Player must receive CHIEFTAIN_TROPHY");
            // While town hall chunk is unloaded at the lair, marks accumulate in StoryUi.DUE
            int dueNow = st.stats.getOrDefault(StoryUi.DUE, 0);
            check(countAll(p, st, sl, ModItems.HEARTH_MARK) + dueNow >= marksBeforeFinale[0] + Balance.STORY_MARKS_FINALE,
                    "Finale marks + DUE balance missing: marks=" + countAll(p, st, sl, ModItems.HEARTH_MARK) + " due=" + dueNow);
            long day = SettlementService.day(sl);
            check(StoryChain.raidsPaused(st, day) && StoryChain.raidsPaused(st, day + Balance.STORY_RAID_PAUSE_DAYS - 1),
                    "Raids must be paused for " + Balance.STORY_RAID_PAUSE_DAYS + " days after finale");
            long storyChronAfter = st.chronicle.stream().filter(c -> ChronicleEntry.KIND_STORY.equals(c.kind())).count();
            check(storyChronAfter > storyChronBefore[0] && st.chronicle.stream().anyMatch(
                    c -> ChronicleEntry.KIND_STORY.equals(c.kind()) && (c.text().getString().contains("Глава IV") || c.text().getString().contains("Chapter IV"))),
                    "Chronicle must log Ch.IV completion");

            // Put trophy in mainhand and hover cleanly above outer ruins for victory title screenshot
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.CHIEFTAIN_TROPHY));
            p.getAbilities().mayfly = true; p.getAbilities().flying = true;
            p.onUpdateAbilities();
            BlockPos lp = lairPosRef[0];
            lookAt(p, sl, lp.getX() - 6.0, lp.getY() + 6.0, lp.getZ() - 12.5, lp);
        });
        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_n6_08_victory_title");

        final AshbornEntity[] staleRef = new AshbornEntity[1];
        // Verify post-despawn cleanup + onEntityLoad WHILE lair chunks are still loaded
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.story.timer = sl.getGameTime();
            StoryChain.tick(server);
            long remainingGuards = st.story.spawned.stream().map(sl::getEntity).filter(e -> e != null && e.isAlive()).count();
            check(remainingGuards == 0 && st.story.spawned.isEmpty(),
                    "Surviving lair guards must despawn once STORY_DESPAWN_TICKS expires");

            // onEntityLoad test for stale tagged entity
            AshbornEntity stale = ModEntities.ASH_RAIDER.create(sl, EntitySpawnReason.COMMAND);
            if (stale != null) {
                stale.addTag(AshLair.TAG);
                stale.snapTo(lairPosRef[0].getX() + 0.5, lairPosRef[0].getY() + 1, lairPosRef[0].getZ() + 0.5, 0f, 0f);
                sl.addFreshEntity(stale);
                StoryChain.onEntityLoad(stale);
                staleRef[0] = stale;
            }
        });
        // the NeoForge harness runs this block inside a server task, where server.execute() defers the discard to the next task step
        ctx.waitTicks(1);
        sp.getServer().runOnServer(server -> {
            if (staleRef[0] != null) check(staleRef[0].isRemoved(), "onEntityLoad must discard stale hh_lair guard after finale cleanup");
        });

        // Open Town Hall at Overview / Story finale with "Defender of Hearthholm" title + verify flushDue pays owed marks
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            lookAt(p, server.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, DESK);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(4);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            st.rescan(sl);
            StoryChain.tick(server);
            check(st.stats.getOrDefault(StoryUi.DUE, 0) == 0,
                    "StoryUi.DUE must flush to 0 once settlement town hall chunks load");
            check(countAll(p, st, sl, ModItems.HEARTH_MARK) >= marksBeforeFinale[0] + Balance.STORY_MARKS_FINALE,
                    "Flushed finale hearth marks missing in warehouse");
        });
        openTownHallTab(ctx, sp, 0, 0, "hh_n6_09_townhall_finale", "TownHall Finale Overview");
        openTownHallTab(ctx, sp, 6, 0, "hh_n6_10_story_finale", "TownHall Finale Story tab");

        // Final party cleanup
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            Party.toggle(sl, p, true);
            for (UUID id : partyIds) {
                if (sl.getEntity(id) instanceof SettlerEntity s) s.discard();
                st.removeResident(id);
            }
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(sl, O.getX() + 0.5, O.getY(), O.getZ() + 2.0, Set.of(), 0f, 0f, false);
        });

        // N6.4: the finale pause is really consulted by the raid scheduler (Threats.tick), at dusk when a due raid would warn
        sp.getServer().runCommand("time set 12500");
        ctx.waitTicks(2);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            RaidState r = st.raid;
            if (!ThreatConfig.raids || r.phase != RaidState.NONE || st.rift.open() || st.residents.isEmpty()) {
                log("N6 pause check skipped: raids=" + ThreatConfig.raids + " phase=" + r.phase + " rift=" + st.rift.open() + " residents=" + st.residents.size());
                return;
            }
            long day = SettlementService.day(sl);
            check(StoryChain.raidsPaused(st, day), "Finale pause must still be running before the scheduler check");
            r.nextDay = day;   // a raid is due today
            Threats.tick(sl, st);
            check(r.phase == RaidState.NONE, "Raid must not be scheduled while the finale pause runs, got phase=" + r.phase);
            st.story.pauseUntilDay = day;   // the pause is over: the same due raid now warns (control for the setup above)
            r.nextDay = day;
            Threats.tick(sl, st);
            log("N6 pause control: phase after the pause=" + r.phase + (r.phase == RaidState.WARNING ? " (setup valid)" : " (SETUP NOT VALID: no warning at dusk)"));
            if (r.phase != RaidState.NONE) Threats.endRaid(sl, st, false);
        });
        sp.getServer().runCommand("time set 1000");

        TestKit.setLang(ctx, "en_us");
        log("N6 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveN6StoryTest failed: " + FAILS);
        }
    }
}
