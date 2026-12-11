package io.github.operagtx.hearthholm.test;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.ExpeditionScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.expedition.*;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.FamilyData;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave N9 — World Expeditions:
 * (a) Cartographer's table, 3 board destinations, refresh after 3 days changes the board;
 * (b) Dispatch 3 settlers -> discarded from world, ResidentRecord has awayUntil, no leave(), beds kept;
 * (c) Settlement CODEC save/load preserves active expeditions, entityData NBT, destinations, and away flags;
 * (d) Return restores identical UUID/name/prof/level/inventory + loot, XP, HP (30..90%), Chronicle & Journal;
 * (e) Danger 5 fail with 100% death chance kills max 1 member and records Memorial death;
 * (f) Same seed & party produces strictly deterministic outcome and loot;
 * (g) Security: rejects stranger player, child, cross-settlement resident, and >4 members.
 */
final class WaveN9Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN9Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N9 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static Settlement town(MinecraftServer s) {
        return SettlementManager.get(s).all().iterator().next();
    }

    private static SettlerEntity spawnVeteran(ServerLevel sl, Settlement st, int nameIdx, boolean female,
                                              int presetIdx, BlockPos pos, io.github.operagtx.hearthholm.core.Profession prof, int xpVal) {
        SettlerProfile profile = new SettlerProfile(
                nameIdx, female, Appearance.PRESETS.get(presetIdx).pack(),
                List.of(8, 7, 7, 6, 8), List.of(Hearthholm.id("hardworking")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(SettlementService.day(sl)));
        e.setProfession(prof);
        e.setXp(prof.id(), xpVal);
        e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        e.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        e.inventory().addItem(new ItemStack(Items.APPLE, 3));
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);

        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void placeBed(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setLang(ctx, "ru_ru");

        final int savedDeathChance = Balance.EXPEDITION_DEATH_CHANCE_PERCENT;
        final BlockPos[] tableRef = new BlockPos[1];
        final List<String> initialBoard = new ArrayList<>();
        final UUID[] squadIds = new UUID[3];
        final BlockPos[] squadBeds = new BlockPos[3];
        final int[] preXp = new int[3];
        final String[] chosenDestId = new String[1];

        try {
            // ---- (a) Place Cartographer's Table, inspect 3-dest board, screenshot 1, refresh after 3 days ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                st.addRenown(400); // unlock all tiers

                BlockPos tablePos = O.offset(3, 0, -2);
                tableRef[0] = tablePos;
                BlockState tblState = ModBlocks.EXPEDITION_TABLE.defaultBlockState()
                        .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH);
                sl.setBlock(tablePos, tblState, 3);
                check(!tblState.isPathfindable(PathComputationType.LAND), "ExpeditionTableBlock must not be pathfindable");

                // Overflow buffer chest next to table
                sl.setBlock(tablePos.east(), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), 3);

                // Ensure enough beds inside town hall / cottages for 3 new veterans
                placeBed(sl, O.offset(-4, 0, -4));
                placeBed(sl, O.offset(-2, 0, -4));
                placeBed(sl, O.offset(0, 0, -4));
                st.rescan(sl);

                SettlerEntity s0 = spawnVeteran(sl, st, 2, false, 1, tablePos.west(), Professions.WARRIOR, Balance.LEVEL_XP[2]);
                SettlerEntity s1 = spawnVeteran(sl, st, 4, true, 3, tablePos.south(), Professions.ARCHER, Balance.LEVEL_XP[2]);
                SettlerEntity s2 = spawnVeteran(sl, st, 6, false, 5, tablePos.west().south(), Professions.MINER, Balance.LEVEL_XP[2]);
                squadIds[0] = s0.getUUID();
                squadIds[1] = s1.getUUID();
                squadIds[2] = s2.getUUID();
                preXp[0] = s0.xp(s0.professionId());
                preXp[1] = s1.xp(s1.professionId());
                preXp[2] = s2.xp(s2.professionId());
                st.assignBeds();
                for (int i = 0; i < 3; i++) {
                    ResidentRecord rr = st.resident(squadIds[i]);
                    check(rr != null && rr.bed != null, "Veteran " + i + " must have assigned bed");
                    squadBeds[i] = rr == null ? null : rr.bed;
                }

                // Teleport player beside the table and open screen
                ServerPlayer p = player(server);
                p.teleportTo(sl, tablePos.getX() + 0.5, tablePos.getY(), tablePos.getZ() + 2.2, Set.of(), 180f, 10f, false);
                Expeditions.openTable(p, tablePos);
            });

            ctx.waitForScreen(ExpeditionScreen.class);
            ctx.waitTicks(4);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof ExpeditionScreen sc) {
                    var v = sc.currentView();
                    check(v.destinations().size() == 3, "Board must show 3 destinations, got " + v.destinations().size());
                    check(sc.truncatedLabels().isEmpty(), "Board truncated labels: " + sc.truncatedLabels());
                    for (var d : v.destinations()) initialBoard.add(d.id());
                } else {
                    fail("ExpeditionScreen did not open");
                }
            });
            ctx.takeScreenshot("hh_n9_01_expedition_board");

            // Select 3 members on the UI for hh_n9_02_party_select
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof ExpeditionScreen sc) {
                    for (UUID id : squadIds) sc.toggleCandidate(id);
                    check(sc.truncatedLabels().isEmpty(), "Party select truncated labels: " + sc.truncatedLabels());
                    if (!sc.currentView().destinations().isEmpty()) {
                        chosenDestId[0] = sc.currentView().destinations().getFirst().id();
                    }
                }
            });
            ctx.waitTicks(2);
            ctx.takeScreenshot("hh_n9_02_party_select");
            ctx.setScreen(() -> null);

            // Check board rotation after EXPEDITION_REFRESH_DAYS (3 days = 72000 ticks)
            sp.getServer().runCommand("time add 72000");
            ctx.waitTicks(4);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                Expeditions.ensureBoard(sl, st);
                check(st.expeditionDestinations.size() == 3, "Refreshed board must still have 3 destinations");
                check(!new HashSet<>(initialBoard).equals(new HashSet<>(st.expeditionDestinations)),
                        "Board must change after 3 days: before=" + initialBoard + " after=" + st.expeditionDestinations);
                chosenDestId[0] = st.expeditionDestinations.getFirst();
            });

            // ---- (b) Dispatch 3 settlers -> absent from world, ResidentRecord preserved with awayUntil & bed ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                ServerPlayer p = player(server);

                Expeditions.handleDispatch(p, new Payloads.DispatchExpedition(
                        tableRef[0], chosenDestId[0], List.of(squadIds)));
                check(st.expeditions.size() == 1, "Dispatch must create 1 active expedition");
            });
            ctx.waitTicks(25);

            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                check(!st.expeditions.isEmpty() && st.expeditions.getFirst().state() == Expedition.STATE_AWAY,
                        "Expedition must enter STATE_AWAY");
                for (int i = 0; i < 3; i++) {
                    UUID id = squadIds[i];
                    check(sl.getEntity(id) == null, "Away settler entity " + i + " must be discarded from world");
                    ResidentRecord rr = st.resident(id);
                    check(rr != null && rr.isAway() && rr.awayUntil > sl.getGameTime(),
                            "Away ResidentRecord " + i + " must remain with valid awayUntil");
                    Component status = Expeditions.awayStatus(sl, st, rr);
                    check(!status.getString().isEmpty(), "Away status string must be formatted");
                }
                // Re-running assignBeds must NOT steal or null out beds of away residents
                st.assignBeds();
                for (int i = 0; i < 3; i++) {
                    ResidentRecord rr = st.resident(squadIds[i]);
                    check(rr != null && Objects.equals(squadBeds[i], rr.bed),
                            "Away resident bed must remain reserved after assignBeds");
                }
            });

            // ---- (c) Settlement CODEC roundtrip preserves expedition, NBT entityData, and away flags ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, sl.registryAccess());
                Tag encoded = Settlement.CODEC.encodeStart(ops, st).getOrThrow();
                Settlement decoded = Settlement.CODEC.parse(ops, encoded).getOrThrow();

                check(decoded.expeditions.size() == 1, "Decoded settlement must preserve active expedition");
                Expedition dExp = decoded.expeditions.getFirst();
                check(dExp.members().size() == 3, "Decoded expedition must keep 3 StoredMembers");
                for (Expedition.StoredMember m : dExp.members()) {
                    check(!m.entityData().isEmpty(), "StoredMember must carry serialized CompoundTag");
                }
                for (UUID id : squadIds) {
                    ResidentRecord dr = decoded.resident(id);
                    check(dr != null && dr.isAway(), "Decoded ResidentRecord must keep away state");
                }
            });

            // ---- (d) Fast-forward to return -> entities restored intact, loot + XP + HP + Journal/Chronicle ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                Expedition cur = st.expeditions.getFirst();
                Destinations.Destination dest = Destinations.byId(cur.destination());
                // Find a guaranteed winning seed near cur.seed() so part (d) cleanly verifies return loot/victory
                long winSeed = cur.seed();
                var table = sl.getServer().reloadableRegistries().getLootTable(
                        ResourceKey.create(Registries.LOOT_TABLE, dest.lootTable()));
                List<ExpeditionResolver.MemberInput> mInputs = cur.members().stream()
                        .map(m -> new ExpeditionResolver.MemberInput(m.uuid(), m.name(), m.profession(), m.level(), m.power()))
                        .toList();
                for (long candidateSeed = cur.seed(); candidateSeed < cur.seed() + 500; candidateSeed++) {
                    if (ExpeditionResolver.resolveDeterministic(candidateSeed, sl, st, dest, mInputs, table).success()) {
                        winSeed = candidateSeed;
                        break;
                    }
                }
                Expedition ready = new Expedition(cur.id(), cur.destination(), cur.departTick(),
                        sl.getGameTime(), winSeed, cur.members(), Expedition.STATE_AWAY, cur.tablePos());
                st.expeditions.set(0, ready);
            });
            ctx.waitTicks(25);

            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                check(st.expeditions.isEmpty(), "Completed expedition must clear active list");
                check(!st.expeditionHistory.isEmpty(), "Completed expedition must add Journal entry");
                check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_EXPEDITION.equals(c.kind())),
                        "Chronicle must log KIND_EXPEDITION");

                int totalItemsAcrossParty = 0;
                for (int i = 0; i < 3; i++) {
                    UUID id = squadIds[i];
                    ResidentRecord rr = st.resident(id);
                    check(rr != null && !rr.isAway() && rr.expeditionId == null, "Returned resident must clear away state");
                    SettlerEntity e = sl.getEntity(id) instanceof SettlerEntity se ? se : null;
                    check(e != null && e.isAlive(), "Returned settler " + i + " must exist with exact same UUID");
                    if (e != null) {
                        check(e.xp(e.professionId()) > preXp[i], "Returned settler must gain expedition XP");
                        check(e.hasItem(Items.APPLE), "Pre-departure inventory (apple) must survive expedition");
                        float hpPct = 100f * e.getHealth() / Math.max(1f, e.getMaxHealth());
                        check(hpPct >= Balance.EXPEDITION_HP_MIN_PERCENT - 2f && hpPct <= Balance.EXPEDITION_HP_MAX_PERCENT + 2f,
                                "Returned HP % must lie in 30..90%, got " + hpPct);
                        for (ItemStack stItem : e.inventory().getItems()) {
                            if (!stItem.isEmpty()) totalItemsAcrossParty += stItem.getCount();
                        }
                    }
                }
                check(totalItemsAcrossParty > 9, "Returned party must carry expedition loot in pockets, total=" + totalItemsAcrossParty);

                Expeditions.openTable(player(server), tableRef[0]);
            });

            ctx.waitForScreen(ExpeditionScreen.class);
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof ExpeditionScreen sc) {
                    sc.selectTab(2); // Journal tab
                    check(sc.truncatedLabels().isEmpty(), "Journal tab truncated labels: " + sc.truncatedLabels());
                }
            });
            ctx.waitTicks(2);
            ctx.takeScreenshot("hh_n9_03_return_journal");
            ctx.setScreen(() -> null);

            // ---- (e) Danger 5 fail with 100% death chance kills max 1 & records Memorial death ----
            Balance.EXPEDITION_DEATH_CHANCE_PERCENT = 100;
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                int fallenBefore = st.fallen.size();

                SettlerEntity victimCandidate = spawnVeteran(sl, st, 8, false, 2, tableRef[0], Professions.UNEMPLOYED, 0);
                SettlerEntity companion = spawnVeteran(sl, st, 9, true, 4, tableRef[0], Professions.UNEMPLOYED, 0);
                UUID idA = victimCandidate.getUUID();
                UUID idB = companion.getUUID();

                var outA = net.minecraft.world.level.storage.TagValueOutput.createWithContext(ProblemReporter.DISCARDING, sl.registryAccess());
                victimCandidate.saveWithoutId(outA);
                var outB = net.minecraft.world.level.storage.TagValueOutput.createWithContext(ProblemReporter.DISCARDING, sl.registryAccess());
                companion.saveWithoutId(outB);
                victimCandidate.discard();
                companion.discard();

                Expedition.StoredMember mA = new Expedition.StoredMember(idA, outA.buildResult(),
                        victimCandidate.profile().name().getString(), Professions.UNEMPLOYED_ID, 1, 15, true);
                Expedition.StoredMember mB = new Expedition.StoredMember(idB, outB.buildResult(),
                        companion.profile().name().getString(), Professions.UNEMPLOYED_ID, 1, 15, true);

                LootTable catacombsTable = sl.getServer().reloadableRegistries().getLootTable(
                        ResourceKey.create(Registries.LOOT_TABLE, Destinations.SUNKEN_CATACOMBS.lootTable()));
                List<ExpeditionResolver.MemberInput> weakInputs = List.of(
                        new ExpeditionResolver.MemberInput(mA.uuid(), mA.name(), mA.profession(), 1, 15),
                        new ExpeditionResolver.MemberInput(mB.uuid(), mB.name(), mB.profession(), 1, 15));
                long failSeed = 1L;
                for (long sCandidate = 1L; sCandidate < 500L; sCandidate++) {
                    var rTest = ExpeditionResolver.resolveDeterministic(sCandidate, sl, st, Destinations.SUNKEN_CATACOMBS, weakInputs, catacombsTable);
                    if (!rTest.success() && rTest.fallenId() != null) {
                        failSeed = sCandidate;
                        break;
                    }
                }

                Expedition doomExp = new Expedition(UUID.randomUUID(), Destinations.SUNKEN_CATACOMBS.id(),
                        sl.getGameTime() - 24000L, sl.getGameTime(), failSeed,
                        List.of(mA, mB), Expedition.STATE_AWAY, tableRef[0]);
                st.expeditions.add(doomExp);
                Expeditions.completeExpedition(sl, st, doomExp);

                check(st.fallen.size() == fallenBefore + 1,
                        "Danger-5 failure with 100% death chance must record exactly 1 fallen hero");
                boolean aDead = st.resident(idA) == null && sl.getEntity(idA) == null;
                boolean bAlive = st.resident(idB) != null && sl.getEntity(idB) != null;
                boolean reverse = st.resident(idB) == null && sl.getEntity(idB) == null && st.resident(idA) != null;
                check((aDead && bAlive) || reverse, "Exactly 1 member must perish and 1 return alive");

                // Clean up temporary test survivor so town stays tidy
                UUID survId = aDead ? idB : idA;
                if (sl.getEntity(survId) instanceof SettlerEntity su) su.discard();
                st.removeResident(survId);
            });
            Balance.EXPEDITION_DEATH_CHANCE_PERCENT = savedDeathChance;

            // ---- (f) Determinism check: identical seed + party yields identical results & loot ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                LootTable fortTable = sl.getServer().reloadableRegistries().getLootTable(
                        ResourceKey.create(Registries.LOOT_TABLE, Destinations.RUINED_FORT.lootTable()));
                List<ExpeditionResolver.MemberInput> sample = List.of(
                        new ExpeditionResolver.MemberInput(squadIds[0], "Иван", Professions.WARRIOR.id(), 3, 75),
                        new ExpeditionResolver.MemberInput(squadIds[1], "Ольга", Professions.ARCHER.id(), 2, 58));
                var r1 = ExpeditionResolver.resolveDeterministic(987654321L, sl, st, Destinations.RUINED_FORT, sample, fortTable);
                var r2 = ExpeditionResolver.resolveDeterministic(987654321L, sl, st, Destinations.RUINED_FORT, sample, fortTable);
                check(r1.success() == r2.success() && r1.successChance() == r2.successChance(), "Deterministic success/chance mismatch");
                check(r1.xpEach() == r2.xpEach() && Objects.equals(r1.fallenId(), r2.fallenId()), "Deterministic XP/fallen mismatch");
                check(r1.events().equals(r2.events()), "Deterministic event log mismatch");
                check(r1.finalHpPercent().equals(r2.finalHpPercent()), "Deterministic HP map mismatch");
                check(r1.loot().size() == r2.loot().size(), "Deterministic loot count mismatch");
                for (int i = 0; i < r1.loot().size(); i++) {
                    check(ItemStack.isSameItemSameComponents(r1.loot().get(i), r2.loot().get(i))
                                    && r1.loot().get(i).getCount() == r2.loot().get(i).getCount(),
                            "Deterministic loot item " + i + " mismatch");
                }
            });

            // ---- (g) Security: stranger / child / other settlement / 5th member rejected ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                ServerPlayer p = player(server);
                int beforeActive = st.expeditions.size();

                // 1) Child settler rejected
                SettlerEntity child = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
                SettlerProfile cp = SettlerProfile.random(sl.getRandom());
                child.setup(cp, st.id);
                child.markArrived();
                long d = SettlementService.day(sl);
                child.setFamily(new FamilyData(null, List.of(), List.of(), d, FamilyData.STAGE_CHILD, d, null, -1L, false));
                child.snapTo(tableRef[0].getX() + 0.5, tableRef[0].getY(), tableRef[0].getZ() + 0.5, 0f, 0f);
                sl.addFreshEntity(child);
                ResidentRecord cr = new ResidentRecord(child.getUUID(), cp);
                cr.family = child.family();
                st.residents.add(cr);
                child.syncRecord();
                Expeditions.handleDispatch(p, new Payloads.DispatchExpedition(tableRef[0], chosenDestId[0], List.of(child.getUUID())));
                check(st.expeditions.size() == beforeActive, "Child settler must be rejected from expedition dispatch");
                st.removeResident(child.getUUID());
                child.discard();

                // 2) Settler from another settlement rejected
                Settlement other = SettlementManager.get(server).create(UUID.randomUUID(), "Other", sl.dimension(), O.offset(80, 0, 80));
                SettlerEntity outsider = spawnVeteran(sl, other, 5, false, 1, O.offset(80, 0, 80), Professions.WARRIOR, 0);
                Expeditions.handleDispatch(p, new Payloads.DispatchExpedition(tableRef[0], chosenDestId[0], List.of(outsider.getUUID())));
                check(st.expeditions.size() == beforeActive, "Outsider settler must be rejected from expedition dispatch");
                outsider.discard();
                SettlementManager.get(server).remove(other.id);

                // 3) >4 members (5 unique members) rejected
                SettlerEntity extraA = spawnVeteran(sl, st, 1, false, 2, tableRef[0], Professions.WARRIOR, 0);
                SettlerEntity extraB = spawnVeteran(sl, st, 3, true, 6, tableRef[0], Professions.WARRIOR, 0);
                Expeditions.handleDispatch(p, new Payloads.DispatchExpedition(tableRef[0], chosenDestId[0],
                        List.of(squadIds[0], squadIds[1], squadIds[2], extraA.getUUID(), extraB.getUUID())));
                check(st.expeditions.size() == beforeActive, "Party of 5 (>4) must be rejected");
                st.removeResident(extraA.getUUID());
                st.removeResident(extraB.getUUID());
                extraA.discard();
                extraB.discard();

                // 4) Non-owner player (in Survival, not Creative bypass) rejected
                BlockPos foreignTable = O.offset(96, 0, 96);
                Settlement foreign = SettlementManager.get(server).create(UUID.randomUUID(), "StrangerOwner", sl.dimension(), foreignTable);
                foreign.expeditionDestinations.addAll(List.of(Destinations.ABANDONED_MINE.id(), Destinations.FOREST_SHRINE.id(), Destinations.ASH_CAMP.id()));
                sl.setBlock(foreignTable, ModBlocks.EXPEDITION_TABLE.defaultBlockState(), 3);
                SettlerEntity fGuard = spawnVeteran(sl, foreign, 2, false, 1, foreignTable, Professions.WARRIOR, 0);
                double savedDistX = p.getX(), savedDistY = p.getY(), savedDistZ = p.getZ();
                var prevMode = p.gameMode.getGameModeForPlayer();
                p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                p.teleportTo(sl, foreignTable.getX() + 0.5, foreignTable.getY(), foreignTable.getZ() + 2.0, Set.of(), 0f, 0f, false);
                Expeditions.handleDispatch(p, new Payloads.DispatchExpedition(foreignTable, Destinations.ABANDONED_MINE.id(), List.of(fGuard.getUUID())));
                check(foreign.expeditions.isEmpty(), "Non-owner player must not dispatch another settlement's expedition");
                p.setGameMode(prevMode);
                p.teleportTo(sl, savedDistX, savedDistY, savedDistZ, Set.of(), 0f, 0f, false);
                fGuard.discard();
                SettlementManager.get(server).remove(foreign.id);
                sl.setBlock(foreignTable, Blocks.AIR.defaultBlockState(), 3);
            });
        } finally {
            Balance.EXPEDITION_DEATH_CHANCE_PERCENT = savedDeathChance;
        }

        TestKit.setLang(ctx, "en_us");
        log("N9 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveN9Test failed: " + FAILS);
        }
    }
}
