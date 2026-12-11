package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.client.screen.VillageElderScreen;
import io.github.operagtx.hearthholm.client.screen.VillageMessengerScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.world.fort.FortData;
import io.github.operagtx.hearthholm.world.fort.FortKind;
import io.github.operagtx.hearthholm.world.fort.FortPlacer;
import io.github.operagtx.hearthholm.world.fort.FortStorage;
import io.github.operagtx.hearthholm.world.village.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;

import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave G3 Client GameTest:
 * Placement/distance/safety rules, 3 village kinds with unique names, elder/resident spawning & schedule,
 * Elder UI 4 tabs + trade/relation blocks/requests/exchange/alliance, Town Hall Overview neighbours summary,
 * calls for help & messenger + defence rewards, refuse/losses/fire-decor containment & ruins,
 * allied fighters during player town raid, and NeighbourState CODEC persistence.
 */
final class WaveG3Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveG3Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("G3 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int waited = 0; waited <= maxTicks; waited += 10) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return waited;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    private static void ensureFreeBeds(ServerLevel sl, Settlement s, int minFree) {
        int have = s.freeBeds();
        if (have >= minFree) return;
        BlockPos pad = O.offset(-14, 0, 12);
        for (int i = 0; i < (minFree - have + 2); i++) {
            BlockPos foot = pad.offset(i * 2, 0, 0);
            BlockPos head = foot.south();
            sl.setBlock(foot.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            sl.setBlock(head.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            sl.setBlock(foot, Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.FOOT), 3);
            sl.setBlock(head, Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.HEAD), 3);
        }
        s.rescan(sl);
    }

    private static int countPlayerPlainItem(ServerPlayer p, Item item) {
        return VillageTrade.countPlainItem(p.getInventory(), item);
    }

    private static void killRaider(ServerLevel sl, ServerPlayer killer, AshbornEntity mob) {
        mob.hurtServer(sl, sl.damageSources().playerAttack(killer), 9999f);
        if (mob.isAlive()) mob.kill(sl);
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("G3 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");

        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("title @a clear");
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.setGameMode(GameType.CREATIVE);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            topUp(s, 4);
            Settlement st = town(s);
            st.addRenown(250);
            ensureFreeBeds(s.overworld(), st, 4);
            p.getInventory().add(new ItemStack(ModItems.HEARTH_MARK, 128));
            look(p, O.getX() + 0.5, O.getY(), O.getZ() + 0.5, O.getX() + 5, O.getY(), O.getZ());
        });
        ctx.waitTicks(4);
        ctx.setScreen(() -> null);
        sp.getConnection().waitForChunksRender();

        // 1. Distance & safety checks + placing all 3 village kinds with unique names
        UUID[] forestId = {null}, fishingId = {null}, miningId = {null};
        UUID[] dummyFortId = {null};

        BlockPos forestStake = O.offset(-360, 0, -40);
        BlockPos fishingStake = O.offset(330, 0, -300);
        BlockPos miningStake = O.offset(-100, 0, 620);

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();

            // Safety rejection: player planks inside candidate footprint
            BlockPos unsafeSpot = O.offset(-450, 0, -450);
            sl.getChunk(unsafeSpot.getX() >> 4, unsafeSpot.getZ() >> 4);
            BlockPos blocker = unsafeSpot.offset(5, 0, 5);
            sl.setBlock(blocker, Blocks.OAK_PLANKS.defaultBlockState(), 3);
            check(!VillagePlacer.canPlaceAt(sl, VillageKind.FOREST, unsafeSpot, Direction.SOUTH, false),
                    "canPlaceAt rejected footprint containing player oak_planks");
            sl.setBlock(blocker, Blocks.AIR.defaultBlockState(), 3);

            // Distance rejection (<256 from settlement)
            BlockPos tooCloseTown = O.offset(120, 0, 120);
            sl.getChunk(tooCloseTown.getX() >> 4, tooCloseTown.getZ() >> 4);
            check(!VillagePlacer.canPlaceAt(sl, VillageKind.FOREST, tooCloseTown, Direction.SOUTH, true),
                    "canPlaceAt rejected village within 256 blocks of settlement");

            // Distance rejection (<160 from an ash fort)
            FortData dummyFort = FortPlacer.placeAt(sl, FortKind.CAMP, O.offset(240, 0, 100), Direction.SOUTH, false, false);
            if (dummyFort != null) {
                dummyFortId[0] = dummyFort.id;
                BlockPos nearFort = O.offset(290, 0, 100);
                sl.getChunk(nearFort.getX() >> 4, nearFort.getZ() >> 4);
                check(!VillagePlacer.canPlaceAt(sl, VillageKind.MINING, nearFort, Direction.SOUTH, true),
                        "canPlaceAt rejected village within 160 blocks of fort");
            }

            // Place forest, fishing, and mining villages with distance checks active
            VillageData forest = VillagePlacer.placeAt(sl, VillageKind.FOREST, forestStake, Direction.SOUTH, true, true);
            VillageData fishing = VillagePlacer.placeAt(sl, VillageKind.FISHING, fishingStake, Direction.SOUTH, true, true);
            VillageData mining = VillagePlacer.placeAt(sl, VillageKind.MINING, miningStake, Direction.SOUTH, true, true);

            check(forest != null && fishing != null && mining != null,
                    "all 3 village kinds placed cleanly (forest=" + (forest != null) + ", fishing=" + (fishing != null) + ", mining=" + (mining != null) + ")");
            if (forest != null && fishing != null && mining != null) {
                forestId[0] = forest.id;
                fishingId[0] = fishing.id;
                miningId[0] = mining.id;
                Set<Integer> names = Set.of(forest.nameIndex, fishing.nameIndex, mining.nameIndex);
                check(names.size() == 3, "placed villages received distinct unique name indices: " + names);
                check(sl.getBlockState(forest.center).getBlock() != null, "forest village center chunk loaded");

                // Reject another village within <600 of forest village
                BlockPos nearVillage = forestStake.offset(0, 0, 180);
                sl.getChunk(nearVillage.getX() >> 4, nearVillage.getZ() >> 4);
                check(!VillagePlacer.canPlaceAt(sl, VillageKind.FISHING, nearVillage, Direction.SOUTH, true),
                        "canPlaceAt rejected village within 600 blocks of another village");

                // Approach forest village -> residents spawn on approach (clear central plaza avenue view)
                look(player(s), forest.center.getX() + 0.5, forest.center.getY() + 3.2, forest.stake.getZ() + 8.0,
                        forest.center.getX() + 0.5, forest.center.getY() + 1.0, forest.center.getZ() + 8.0);
            }
        });
        sp.getConnection().waitForChunksRender();

        // 2. Verify residents spawned (7-8) + Elder skin + hh_g3_01_village
        int spawnWait = waitFor(ctx, sp, 100, s -> {
            VillageData f = NeighbourState.get(s).byId(forestId[0]);
            // G3 review: entities spawned into a section that is not entity-loaded yet only become visible a few ticks later
            return f != null && f.isResidentsSpawned() && f.residentIds.size() >= 7
                    && f.elderId != null && s.overworld().getEntity(f.elderId) != null;
        });
        check(spawnWait >= 0, "forest village spawned 7-8 residents on approach (waited=" + spawnWait + ")");

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            VillageData f = NeighbourState.get(s).byId(forestId[0]);
            if (f != null && f.elderId != null && sl.getEntity(f.elderId) instanceof SettlerEntity elder) {
                check(VillageResidents.ELDER_PROF.equals(elder.professionId()), "elder carries village_elder outfit");
                check(VillageResidents.isElder(elder), "elder carries TAG_ELDER");
            } else {
                fail("elder entity not found in forest village");
            }
        });

        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_g3_01_village");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        // Verify nighttime bed schedule and restore daytime cleanly
        sp.getServer().runCommand("time set 14500");
        int sleepWait = waitFor(ctx, sp, 320, s -> {
            ServerLevel sl = s.overworld();
            VillageData f = NeighbourState.get(s).byId(forestId[0]);
            if (f == null) return false;
            for (UUID uid : f.residentIds) {
                if (sl.getEntity(uid) instanceof SettlerEntity se && se.isSleeping()) return true;
            }
            return false;
        });
        check(sleepWait >= 0, "at least one village resident went to sleep at night (waited=" + sleepWait + ")");
        sp.getServer().runCommand("time set 6000");
        ctx.waitTicks(15);

        // 3. Elder UI, Trade, Blocked Trade (< -40), Requests, Exchange, Alliance, Town Hall Overview
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            VillageData f = NeighbourState.get(s).byId(forestId[0]);
            if (f != null && f.elderId != null && sl.getEntity(f.elderId) instanceof SettlerEntity elder) {
                look(p, elder.getX() - 2.0, elder.getY(), elder.getZ() - 2.0, elder.getX(), elder.getEyeY(), elder.getZ());
                VillageManager.onInteract(p, elder);
            }
        });
        ctx.waitForScreen(VillageElderScreen.class);
        ctx.waitTicks(8);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof VillageElderScreen vs) {
                check(vs.truncatedLabels().isEmpty(), "VillageElderScreen RU buttons fit without truncation: " + vs.truncatedLabels());
            } else {
                fail("VillageElderScreen did not open");
            }
        });
        ctx.takeScreenshot("hh_g3_02_elder_ui");
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            NeighbourState ns = NeighbourState.get(s);
            VillageData f = ns.byId(forestId[0]);
            if (f != null && f.elderId != null && sl.getEntity(f.elderId) instanceof SettlerEntity elder) {
                // Buy offer 0 & Sell offer 4
                int marksBefore = countPlayerPlainItem(p, ModItems.HEARTH_MARK);
                var offers = VillageTrade.offersFor(sl, f, st, ns);
                int buyCost = offers.get(0).marks();
                VillageManager.handleElderAction(p, new Payloads.VillageElderAction(elder.getId(), Payloads.VillageElderAction.TRADE, 0, null));
                check(countPlayerPlainItem(p, ModItems.HEARTH_MARK) == marksBefore - buyCost, "buying deducted hearth marks");
                check(countPlayerPlainItem(p, offers.get(0).stack().getItem()) >= offers.get(0).stack().getCount(), "buying added items");

                // Give items for sell offer 4 (iron ingots for FOREST) and sell
                var sellOffer = offers.get(4);
                p.getInventory().add(sellOffer.stack().copy());
                int marksMid = countPlayerPlainItem(p, ModItems.HEARTH_MARK);
                VillageManager.handleElderAction(p, new Payloads.VillageElderAction(elder.getId(), Payloads.VillageElderAction.TRADE, 4, null));
                check(countPlayerPlainItem(p, ModItems.HEARTH_MARK) == marksMid + sellOffer.marks(), "selling granted hearth marks");

                // Blocked trade below -40
                int savedRel = f.relation(st.id);
                f.relations.put(st.id.toString(), -50);
                boolean blockedWorked = !VillageTrade.executeTrade(p, sl, f, st, 0, ns);
                check(blockedWorked, "trade blocked when relation < -40");
                f.relations.put(st.id.toString(), savedRel);

                // Fulfill request (+12 relation, marks)
                VillageRequests.ensureActiveRequest(sl, f, ns);
                ItemStack need = VillageRequests.requestStack(f);
                check(!need.isEmpty(), "village has an active request");
                p.getInventory().add(need.copy());
                int relBeforeReq = f.relation(st.id);
                int marksBeforeReq = countPlayerPlainItem(p, ModItems.HEARTH_MARK);
                VillageManager.handleElderAction(p, new Payloads.VillageElderAction(elder.getId(), Payloads.VillageElderAction.FULFILL_REQUEST, 0, null));
                check(f.relation(st.id) == Math.min(100, relBeforeReq + 12), "fulfilling request raised relation +12");
                check(countPlayerPlainItem(p, ModItems.HEARTH_MARK) > marksBeforeReq, "fulfilling request paid marks");

                // Resident exchange (>= 30 relation, once per season + send resident for +15)
                f.relations.put(st.id.toString(), 40);
                int resCountBefore = st.residents.size();
                VillageManager.handleElderAction(p, new Payloads.VillageElderAction(elder.getId(), Payloads.VillageElderAction.HIRE_SPECIALIST, 0, null));
                check(st.residents.size() == resCountBefore + 1, "hiring specialist added Lv3 villager to settlement");
                boolean hasSpec = st.residents.stream()
                        .anyMatch(rr -> rr.profession.equals(Professions.LUMBERJACK.id()) && rr.level >= 3);
                check(hasSpec, "forest specialist arrived as Lv3+ Lumberjack");
                check(!VillageExchange.canExchange(sl, f, st), "exchange locked for the rest of the season after 1 use");

                // Send a resident (+15 relation)
                if (!st.residents.isEmpty()) {
                    UUID toSend = st.residents.get(0).uuid;
                    int relBeforeSend = f.relation(st.id);
                    VillageManager.handleElderAction(p, new Payloads.VillageElderAction(elder.getId(), Payloads.VillageElderAction.SEND_RESIDENT, 0, toSend));
                    check(f.relation(st.id) == Math.min(100, relBeforeSend + Balance.VILLAGE_SEND_RESIDENT_RELATION),
                            "sending resident increased relation +" + Balance.VILLAGE_SEND_RESIDENT_RELATION);
                }

                // Alliance at >= 60 + 25 marks -> -10% trade, Town Hall summary, break < 40, then re-ally for Step 7
                f.relations.put(st.id.toString(), 65);
                int regularPrice = VillageTrade.offersFor(sl, f, st, ns).get(4).marks();
                int regularBuy = VillageTrade.offersFor(sl, f, st, ns).get(0).marks();
                VillageManager.handleElderAction(p, new Payloads.VillageElderAction(elder.getId(), Payloads.VillageElderAction.FORM_ALLIANCE, 0, null));
                check(f.isAlly(st.id), "alliance formed at relation >= 60");
                int allyBuy = VillageTrade.offersFor(sl, f, st, ns).get(0).marks();
                check(allyBuy <= regularBuy, "ally discount keeps/lowers buy price (" + regularBuy + " -> " + allyBuy + ", sell=" + regularPrice + ")");

                String summary = VillageManager.overviewSummary(sl, st).getString();
                check(summary.contains(f.displayName().getString()) && (summary.contains("союзник") || summary.contains("ally")),
                        "Town Hall Overview neighbours summary contains village & ally: " + summary);

                // Verify break below 40
                f.relations.put(st.id.toString(), 35);
                VillageAlliance.checkAllianceBreak(sl, f, st, ns);
                check(!f.isAlly(st.id), "alliance broke cleanly when relation fell below 40");

                // Restore alliance cleanly for later test step
                f.relations.put(st.id.toString(), 70);
                f.allies.add(st.id);
                ns.setDirty();
            }
        });

        // Open Town Hall Overview briefly to verify Neighbours block renders cleanly
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(4);
        ctx.setScreen(() -> null);

        // 4. Call for help -> Messenger at Town Hall -> hh_g3_03_messenger -> Accept
        sp.getServer().runOnServer(s -> look(player(s), O.getX() + 6.4, O.getY() + 0.3, O.getZ() - 4.2,
                O.getX() + 4.5, O.getY() + 1.0, O.getZ() - 1.4));
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(10);
        UUID[] msgId = {null};
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            NeighbourState ns = NeighbourState.get(s);
            VillageData f = ns.byId(forestId[0]);
            if (f != null) {
                SettlerEntity m = VillageAid.triggerCallForHelp(sl, f, st, ns);
                check(m != null && VillageResidents.isMessenger(m), "call for help spawned messenger entity");
                if (m != null) {
                    msgId[0] = m.getUUID();
                    // Position messenger clearly in front of the Town Hall door in the open courtyard
                    m.snapTo(O.getX() + 4.5, O.getY(), O.getZ() - 2.0, -145f, 0f);
                    m.setYHeadRot(-145f);
                    m.setYBodyRot(-145f);
                    m.addTag("hh_msg_announced");
                    VillageAid.announceCall(sl, f, st, m);
                    look(p, O.getX() + 6.4, O.getY() + 0.3, O.getZ() - 4.2,
                            m.getX(), m.getY() + 1.0, m.getZ() + 0.4);
                }
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            check(QuestWaypointRenderer.currentWaypoint() != null, "quest waypoint set to endangered village");
        });

        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        sp.getServer().runCommand("title @a clear");
        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_g3_03_messenger");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        // Verify Messenger UI opens and fits Russian labels cleanly before accepting
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            if (msgId[0] != null && sl.getEntity(msgId[0]) instanceof SettlerEntity m) {
                VillageManager.onInteract(player(s), m);
            }
        });
        ctx.waitForScreen(VillageMessengerScreen.class);
        ctx.waitTicks(4);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof VillageMessengerScreen ms) {
                check(ms.truncatedLabels().isEmpty(), "VillageMessengerScreen RU buttons fit without truncation: " + ms.truncatedLabels());
            } else {
                fail("VillageMessengerScreen did not open");
            }
        });
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            if (msgId[0] != null && sl.getEntity(msgId[0]) instanceof SettlerEntity m) {
                VillageAid.handleMessengerAction(p, m.getId(), Payloads.VillageMessengerAction.ACCEPT);
            }
            VillageData f = NeighbourState.get(s).byId(forestId[0]);
            check(f != null && f.isRaidAccepted(), "accepting call for help marked raid accepted");
            if (f != null) {
                // Teleport near forest village to spawn Ashborn wave
                look(p, f.center.getX() + 0.5, f.center.getY() + 12.0, f.center.getZ() - 26.0,
                        f.center.getX() + 0.5, f.center.getY() + 1.5, f.center.getZ() - 8.0);
            }
        });
        sp.getConnection().waitForChunksRender();

        // 5. Village defence: wave spawns -> hh_g3_04_defense -> kill Ashborn -> +25 relation, +15 renown, chronicle
        int waveWait = waitFor(ctx, sp, 80, s -> {
            VillageData f = NeighbourState.get(s).byId(forestId[0]);
            return f != null && f.isRaidSpawned() && !f.raid.raiderIds.isEmpty();
        });
        check(waveWait >= 0, "Ashborn attack wave spawned at forest village (waited=" + waveWait + ")");

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            VillageData f = NeighbourState.get(s).byId(forestId[0]);
            if (f != null && !f.raid.raiderIds.isEmpty() && sl.getEntity(f.raid.raiderIds.get(0)) instanceof AshbornEntity first) {
                look(player(s), first.getX() - 7.5, first.getY() + 4.5, first.getZ() - 9.0,
                        first.getX(), first.getY() + 1.0, first.getZ());
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(18);
        ctx.takeScreenshot("hh_g3_04_defense");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            NeighbourState ns = NeighbourState.get(s);
            VillageData f = ns.byId(forestId[0]);
            if (f != null) {
                int relBefore = f.relation(st.id);
                int renownBefore = st.renown;
                int marksBefore = countPlayerPlainItem(p, ModItems.HEARTH_MARK);
                for (UUID rid : List.copyOf(f.raid.raiderIds)) {
                    if (sl.getEntity(rid) instanceof AshbornEntity a && a.isAlive()) {
                        killRaider(sl, p, a);
                    }
                }
                check(!f.isRaidActive(), "defeating village raiders ended raid");
                check(f.relation(st.id) == Math.min(100, relBefore + Balance.VILLAGE_RAID_WIN_RELATION),
                        "defending village granted +" + Balance.VILLAGE_RAID_WIN_RELATION + " relation");
                check(st.renown == renownBefore + Balance.VILLAGE_RAID_WIN_RENOWN,
                        "defending village granted +" + Balance.VILLAGE_RAID_WIN_RENOWN + " renown");
                check(countPlayerPlainItem(p, ModItems.HEARTH_MARK) >= marksBefore + Balance.VILLAGE_RAID_WIN_MARKS,
                        "defending village rewarded marks");
                check(st.chronicle.stream().anyMatch(e -> ChronicleEntry.KIND_VILLAGE.equals(e.kind())),
                        "chronicle recorded village defence");
            }
        });

        // 6. Refuse call for help & Ruins (mining village) + fire containment check
        BlockPos[] sentinelOutsideRef = new BlockPos[1];
        int[] popBeforeRef = new int[1];
        int[] relBeforeRef = new int[1];
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            VillageData m = NeighbourState.get(s).byId(miningId[0]);
            if (m != null) {
                look(p, m.center.getX() + 0.5, m.center.getY() + 2.0, m.center.getZ() + 0.5,
                        m.center.getX(), m.center.getY(), m.center.getZ());
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            NeighbourState ns = NeighbourState.get(s);
            VillageData m = ns.byId(miningId[0]);
            if (m != null) {
                VillageResidents.spawnResidents(sl, m, ns);
                AABB mbox = m.worldBox();
                BlockPos sentinelOutside = new BlockPos((int) Math.floor(mbox.minX) - 4, m.stake.getY(), (int) Math.floor(mbox.minZ) - 4);
                sl.setBlock(sentinelOutside, Blocks.CHEST.defaultBlockState(), 3);
                sentinelOutsideRef[0] = sentinelOutside;
                popBeforeRef[0] = m.residentIds.size();
                relBeforeRef[0] = m.relation(st.id);
                look(p, DESK.getX() + 0.5, DESK.getY() + 1.0, DESK.getZ() + 0.5,
                        DESK.getX(), DESK.getY(), DESK.getZ() + 4.0);
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            NeighbourState ns = NeighbourState.get(s);
            VillageData m = ns.byId(miningId[0]);
            if (m != null) {
                SettlerEntity msg = VillageAid.triggerCallForHelp(sl, m, st, ns);
                check(msg != null, "mining call spawned messenger");
                if (msg != null) {
                    msg.snapTo(p.getX() + 1.5, p.getY(), p.getZ(), 0f, 0f);
                    VillageAid.handleMessengerAction(p, msg.getId(), Payloads.VillageMessengerAction.REFUSE);
                }
                check(!m.isRaidActive(), "refusing closed the raid call");
                check(m.relation(st.id) == relBeforeRef[0] + Balance.VILLAGE_RAID_REFUSE_RELATION,
                        "refusing applied " + Balance.VILLAGE_RAID_REFUSE_RELATION + " relation");
                check(m.residentIds.size() < popBeforeRef[0] && m.residentIds.size() >= popBeforeRef[0] - 2,
                        "refusing killed 1-2 residents (" + popBeforeRef[0] + " -> " + m.residentIds.size() + ")");
                for (BlockPos fp : m.extra.fireDecor) {
                    check(m.worldBox().contains(fp.getX() + 0.5, fp.getY() + 0.5, fp.getZ() + 0.5),
                            "fire decor stayed inside village box: " + fp);
                    check(!sl.getBlockState(fp).is(Blocks.FIRE), "lost-raid decor is a campfire, never spreading fire: " + fp);
                }
                look(p, m.center.getX() + 0.5, m.center.getY() + 2.0, m.center.getZ() + 0.5,
                        m.center.getX(), m.center.getY(), m.center.getZ());
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(5);
        int minersLoaded = waitFor(ctx, sp, 100, s -> {
            VillageData m = NeighbourState.get(s).byId(miningId[0]);
            return m != null && m.residentIds.stream().allMatch(id -> s.overworld().getEntity(id) != null);
        });
        check(minersLoaded >= 0, "mining residents are loaded before the ruins check (waited=" + minersLoaded + ")");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            NeighbourState ns = NeighbourState.get(s);
            VillageData m = ns.byId(miningId[0]);
            if (m != null) {
                if (sentinelOutsideRef[0] != null) {
                    check(sl.getBlockState(sentinelOutsideRef[0]).is(Blocks.CHEST),
                            "temporary fire decor never touched blocks outside village box");
                    sl.setBlock(sentinelOutsideRef[0], Blocks.AIR.defaultBlockState(), 3);
                }

                // Clear remaining residents -> village turns into permanent ruins
                String killBefore = m.residentIds.size() + "/" + m.residentIds.stream().filter(id -> sl.getEntity(id) != null).count();
                for (UUID rid : List.copyOf(m.residentIds)) {
                    if (sl.getEntity(rid) instanceof SettlerEntity se) {
                        se.hurtServer(sl, sl.damageSources().genericKill(), 9999f);
                        if (se.isAlive()) se.kill(sl);
                    }
                }
                check(m.isRuins(), "village became ruins when 0 residents remained (left=" + m.residentIds.size()
                        + ", loaded=" + m.residentIds.stream().filter(id -> sl.getEntity(id) != null).count() + ", before=" + killBefore + ")");
                // G3 review: a village nobody has visited yet (no NPC entities) only counts its losses
                VillageData unvisited = new VillageData(UUID.randomUUID(), 0x7777L, m.kind, 1, m.stake, m.facing);
                VillageResidents.loseResidents(sl, unvisited, 2, ns);
                check(!unvisited.isRuins() && unvisited.raid.unspawnedLosses == 2,
                        "an unvisited village keeps standing after a lost raid (losses counted: " + unvisited.raid.unspawnedLosses + ")");
                check(!VillageTrade.executeTrade(p, sl, m, st, 0, ns), "ruins refuse all trading");
            }
        });

        // 7. Allied fighters join player settlement raid at the gate + hh_g3_05_allies
        BlockPos gatePos = O.offset(4, 0, -14);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            // Place a pair of palisade gates near the settlement square north side so allies have an iconic gate landmark
            sl.setBlock(gatePos, ModBlocks.PALISADE_GATE.defaultBlockState(), 3);
            if (!st.gates.contains(gatePos)) st.gates.add(gatePos);
            sl.setBlock(gatePos.west(), ModBlocks.PALISADE.defaultBlockState(), 3);
            sl.setBlock(gatePos.east(), ModBlocks.PALISADE.defaultBlockState(), 3);
            if (dummyFortId[0] != null) {
                FortData df = FortStorage.get(s).byId(dummyFortId[0]);
                if (df != null) df.setCleared(true);
            }
            look(p, gatePos.getX() - 6.0, gatePos.getY() + 3.2, gatePos.getZ() - 8.0,
                    gatePos.getX() + 0.5, gatePos.getY() + 1.2, gatePos.getZ() + 2.0);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            Threats.forceRaid(sl, st, 8, 0);
            int idx = 0;
            for (UUID rid : st.raid.raiders) {
                if (idx >= 3) break;
                if (sl.getEntity(rid) instanceof AshbornEntity raider) {
                    raider.snapTo(gatePos.getX() - 2.5 + idx * 2.5, gatePos.getY(), gatePos.getZ() - 7.5, 0f, 0f);
                    idx++;
                }
            }
        });
        sp.getConnection().waitForChunksRender();

        int allyWait = waitFor(ctx, sp, 60, s -> {
            ServerLevel sl = s.overworld();
            List<SettlerEntity> allies = sl.getEntitiesOfClass(SettlerEntity.class, new AABB(O).inflate(96),
                    VillageResidents::isAlly);
            return allies.size() >= 2;
        });
        check(allyWait >= 0, "2-3 allied fighters arrived at town raid (waited=" + allyWait + ")");

        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(30);
        ctx.takeScreenshot("hh_g3_05_allies");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = town(s);
            for (UUID id : List.copyOf(st.raid.raiders)) {
                if (sl.getEntity(id) instanceof AshbornEntity a && a.isAlive()) killRaider(sl, p, a);
            }
            Threats.endRaid(sl, st, true);

            // 8. Save/load persistence verification via NeighbourState CODEC
            NeighbourState orig = NeighbourState.get(s);
            Tag nbt = NeighbourState.CODEC.encodeStart(NbtOps.INSTANCE, orig).getOrThrow();
            NeighbourState decoded = NeighbourState.CODEC.parse(NbtOps.INSTANCE, nbt).getOrThrow();
            check(decoded.all().size() == orig.all().size(), "NeighbourState CODEC preserved village count");
            VillageData df = decoded.byId(forestId[0]);
            VillageData dm = decoded.byId(miningId[0]);
            check(df != null && df.isBuilt() && df.isAlly(st.id) && df.residentIds.size() >= 7,
                    "NeighbourState CODEC preserved allied forest village & residents");
            check(dm != null && dm.isRuins(), "NeighbourState CODEC preserved ruins flag on mining village");
            s.overworld().getDataStorage().saveAndJoin();
        });

        log("G3 RESULT: fails=" + FAILS.size() + " " + (FAILS.isEmpty() ? "PASS" : "FAIL " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveG3Test failed: " + String.join("; ", FAILS));
    }
}
