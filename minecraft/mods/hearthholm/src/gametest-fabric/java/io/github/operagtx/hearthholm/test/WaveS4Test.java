package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.expedition.Destinations;
import io.github.operagtx.hearthholm.expedition.Expedition;
import io.github.operagtx.hearthholm.expedition.ExpeditionResolver;
import io.github.operagtx.hearthholm.expedition.Expeditions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.quest.StoryChain;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.ThreatConfig;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.Festivals;
import io.github.operagtx.hearthholm.town.MerchantArchetype;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.council.CouncilDefense;
import io.github.operagtx.hearthholm.town.council.CouncilEvents;
import io.github.operagtx.hearthholm.town.council.CouncilTrade;
import io.github.operagtx.hearthholm.town.council.MilitiaRecord;
import io.github.operagtx.hearthholm.town.council.People;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave S4 (Town Council: Defence, Trade and Events), fast branch {@code HH_FAST_S4}:
 * <ol>
 *   <li>Codecs: {@code militia} + {@code s4_*} stats roundtrip and old-save compat without {@code militia};</li>
 *   <li>Guard posts: non-manual highest-aptitude unemployed filled (max 1/session), {@code guard_post} decree;</li>
 *   <li>Militia: called at &gt; ratio*fighters, capped by weapons/max, weapons sorted &amp; old hand item kept, exclusions, no mid-raid release, post-raid/toggle release, {@code militia_served}, {@code hh_s4_militia.png};</li>
 *   <li>Trade: surplus cobble above {@code reserve*3}, once per visit, buildQueue block protection, food/norm buying under budget &amp; 20-mark reserve, budget=0 guard, player pockets untouched, C2S {@code COUNCIL_BUDGET} security;</li>
 *   <li>Feast: daytime + mood&lt;20 + food&ge;3*cost + gap&ge;3d, food/gap/seasonal-festival guards;</li>
 *   <li>Expedition: table + &ge;2 non-manual idle + empty openings + chance &ge;85% ({@code hh_s4_expedition.png}), plus active/opening/chance guards;</li>
 *   <li>Toggles OFF disable all 3 areas;</li>
 *   <li>Player {@code Caravan.sell/buy} and {@code Expeditions.handleDispatch} regression;</li>
 *   <li>Council tab 3x3 grid + budget UI checks in EN &amp; RU ({@code truncatedLabels} empty, {@code hh_s4_council.png}).</li>
 * </ol>
 */
final class WaveS4Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveS4Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("S4 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static SettlerEntity spawnResident(ServerLevel l, Settlement st, BlockPos pos, Profession prof,
                                               int str, int end, int wits, int dex, int per,
                                               boolean child, int idx) {
        SettlerProfile profile = new SettlerProfile(
                idx % 10, idx % 2 == 1,
                Appearance.PRESETS.get(idx % Appearance.PRESETS.size()).pack(),
                List.of(str, end, wits, dex, per),
                List.of(),
                false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        if (e == null) throw new AssertionError("Failed to spawn SettlerEntity");
        e.setup(profile, st.id);
        e.markArrived();
        long day = SettlementService.day(l);
        FamilyData fam = child ? new FamilyData(null, List.of(), List.of(), day, FamilyData.STAGE_CHILD, day, null, -1L, false)
                : FamilyData.adult(day);
        e.setFamily(fam);
        if (!child) e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = child ? Professions.UNEMPLOYED_ID : prof.id();
        rec.family = fam;
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void clearSettlers(ServerLevel l, Settlement st) {
        for (ResidentRecord r : List.copyOf(st.residents)) {
            if (l.getEntity(r.uuid) instanceof SettlerEntity se) se.discard();
        }
        st.residents.clear();
        st.militia.clear();
    }

    private static void clearWarehouse(ServerLevel l, Settlement st) {
        for (Container c : Storage.resolve(l, st.storagePositions())) {
            c.clearContent();
            c.setChanged();
        }
    }

    private static void putWarehouse(ServerLevel l, Settlement st, Item item, int count) {
        List<Container> wh = Storage.resolve(l, st.storagePositions());
        int left = count;
        while (left > 0) {
            int part = Math.min(left, item.getDefaultMaxStackSize());
            Storage.insert(wh, new ItemStack(item, part));
            left -= part;
        }
    }

    private static int countPlayerItem(ServerPlayer p, Item item) {
        int total = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(item)) total += st.getCount();
        }
        return total;
    }

    private static String topDecreeKey(Settlement st) {
        if (st.decrees.isEmpty()) return "";
        return st.decrees.getFirst().text().getContents() instanceof TranslatableContents tc ? tc.getKey() : "";
    }

    private static BlockState marker(WorkSiteBlock b, Direction facing) {
        return b.defaultBlockState().setValue(WorkSiteBlock.FACING, facing);
    }

    private static void lookAt(ServerPlayer p, ServerLevel l, double camX, double camY, double camZ,
                               double targetX, double targetY, double targetZ) {
        double dx = targetX - camX;
        double dy = targetY - camY;
        double dz = targetZ - camZ;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));
        p.teleportTo(l, camX, camY, camZ, Set.of(), yaw, pitch, false);
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        for (int t = 0; t < maxTicks; t += 10) {
            final boolean[] ok = {false};
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static List<AshbornEntity> spawnMockRaid(ServerLevel l, Settlement st, BlockPos raiderAt, int count) {
        List<AshbornEntity> spawned = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            AshbornEntity a = ModEntities.ASH_RAIDER.create(l, EntitySpawnReason.EVENT);
            if (a == null) continue;
            a.snapTo(raiderAt.getX() + 0.5 + (i % 3), raiderAt.getY(), raiderAt.getZ() + 0.5 + (i / 3), 0f, 0f);
            a.setNoAi(true);
            a.joinRaid(st.id, st.center);
            l.addFreshEntity(a);
            st.raid.raiders.add(a.getUUID());
            spawned.add(a);
        }
        st.raid.phase = RaidState.ACTIVE;
        st.raid.strength = count;
        st.raid.spawned = count;
        st.raid.wavesLeft = 0;
        st.raid.lastResult = RaidState.RESULT_NONE;
        st.raid.phaseEnd = l.getGameTime() + 6000L;
        st.alarm = true;
        st.stats.put("auto_alarm", 1);
        return spawned;
    }

    private static void discardRaiders(ServerLevel l, Settlement st) {
        for (UUID id : List.copyOf(st.raid.raiders)) {
            if (l.getEntity(id) instanceof AshbornEntity a) a.discard();
        }
        st.raid.raiders.clear();
        for (AshbornEntity extra : l.getEntitiesOfClass(AshbornEntity.class, new AABB(O).inflate(96))) {
            extra.discard();
        }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE S4 TEST START");
        TestKit.setWindow(ctx, 1280, 720);
        boolean prevRifts = ThreatConfig.rifts;
        ThreatConfig.rifts = false;
        sp.getServer().runCommand("time set 6000");

        final BlockPos post1 = O.offset(-4, 0, -2);
        final BlockPos post2 = O.offset(18, 0, -2);
        final BlockPos bell = O.offset(4, 0, -3);
        final BlockPos stall = O.offset(-4, 0, 4);
        final BlockPos table = O.offset(9, 0, -3);

        try {
            // ---- 1. Codecs + world props setup ----
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                Council.reset();
                if (l.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) w.setOption("build", 0);
                st.renown = 400; // Village tier
                st.rescan(l);

                // Place plaza bell, patrol posts, market stall, and expedition table on clear courtyard ground
                l.setBlock(bell, ModBlocks.ALARM_BELL.defaultBlockState(), 3);
                if (!st.bells.contains(bell)) st.bells.add(bell.immutable());
                l.setBlock(post1, marker(ModBlocks.PATROL_POST, Direction.SOUTH), 3);
                SettlementService.onWorkSitePlaced(l, post1, player(s));
                l.setBlock(post2, marker(ModBlocks.PATROL_POST, Direction.SOUTH), 3);
                SettlementService.onWorkSitePlaced(l, post2, player(s));
                l.setBlock(stall, ModBlocks.MARKET_STALL.defaultBlockState(), 3);
                l.setBlock(stall.west(), Blocks.OAK_FENCE.defaultBlockState(), 3);
                Caravan.registerMarket(l, stall);
                l.setBlock(table, ModBlocks.EXPEDITION_TABLE.defaultBlockState(), 3);
                StoryChain.onTableSeen(l, st, table);

                // 1a. Settlement.CODEC roundtrip & old-save compat for militia + s4_*
                UUID mId = UUID.randomUUID();
                st.militia.add(new MilitiaRecord(mId, Professions.FARMER.id(), Hearthholm.id("diamond_sword")));
                st.stats.put(CouncilTrade.STAT_VISIT, 7);
                st.stats.put(CouncilTrade.STAT_SPENT, 9);
                st.stats.put(CouncilTrade.STAT_BUDGET, 2);
                st.stats.put("s4_expedition_day", 5);

                CompoundTag tag = (CompoundTag) Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).getOrThrow();
                Settlement dec = Settlement.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
                check(dec.militia.size() == 1
                        && dec.militia.getFirst().id().equals(mId)
                        && dec.militia.getFirst().profession().equals(Professions.FARMER.id())
                        && dec.militia.getFirst().weapon().equals(Hearthholm.id("diamond_sword")),
                        "militia record must survive Settlement.CODEC roundtrip");
                check(dec.stats.getOrDefault(CouncilTrade.STAT_VISIT, -1) == 7
                        && dec.stats.getOrDefault(CouncilTrade.STAT_SPENT, -1) == 9
                        && dec.stats.getOrDefault(CouncilTrade.STAT_BUDGET, -1) == 2
                        && dec.stats.getOrDefault("s4_expedition_day", -1) == 5,
                        "s4_* stats must survive Settlement.CODEC roundtrip");

                CompoundTag oldTag = tag.copy();
                oldTag.remove("militia");
                Settlement oldDec = Settlement.CODEC.parse(NbtOps.INSTANCE, oldTag).getOrThrow();
                check(oldDec.militia.isEmpty(), "old save without militia field must decode empty list");
                st.militia.clear();
                st.stats.clear();
                st.decrees.clear();
                log("S4 (1) codec & old-save ok");
            });

            // ---- 2. Guard posts: non-manual unemployed -> GUARD, manual skipped, max 1/session ----
            final UUID[] guardId = {null};
            final UUID[] manualId = {null};
            final UUID[] extraIdleId = {null};
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                clearSettlers(l, st);
                long day = SettlementService.day(l);

                // Isolate DEFENSE only
                st.councilOff = Council.Area.SUPPLY.bit | Council.Area.WORK.bit | Council.Area.HIRE.bit
                        | Council.Area.GROWTH.bit | Council.Area.BUILD.bit | Council.Area.PEOPLE.bit
                        | Council.Area.TRADE.bit | Council.Area.EVENTS.bit;

                SettlerEntity manual = spawnResident(l, st, bell.east(), Professions.UNEMPLOYED, 5, 5, 5, 9, 10, false, 0);
                People.markManual(st, manual.getUUID(), day);
                SettlerEntity uHigh = spawnResident(l, st, bell.west(), Professions.UNEMPLOYED, 6, 7, 5, 8, 9, false, 1);
                SettlerEntity uLow = spawnResident(l, st, bell.south(), Professions.UNEMPLOYED, 4, 5, 5, 4, 4, false, 2);

                manualId[0] = manual.getUUID();
                guardId[0] = uHigh.getUUID();
                extraIdleId[0] = uLow.getUUID();

                Council.run(l, st);
                check(uHigh.profession() == Professions.GUARD, "highest non-manual idle must take guard post, got " + uHigh.professionId());
                check(manual.profession() == Professions.UNEMPLOYED, "People.isManual idle must NOT take guard post");
                check(uLow.profession() == Professions.UNEMPLOYED, "at most 1 guard post filled per council session");
                check("council.hearthholm.guard_post".equals(topDecreeKey(st)),
                        "expected guard_post decree, got " + topDecreeKey(st));
                log("S4 (2) guard posts ok");
            });

            // Switch to RU right before Step 3 so hh_s4_militia.png + UI captures are crisp in RU
            TestKit.setLang(ctx, "ru_ru");

            // ---- 3. Militia: call-up, exclusions, no mid-raid release, screenshot, victory restore, toggle off release ----
            final UUID[] civ1Id = {null};
            final UUID[] civ2Id = {null};
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                discardRaiders(l, st);
                clearWarehouse(l, st);
                putWarehouse(l, st, Items.BREAD, 64);
                putWarehouse(l, st, Items.IRON_SWORD, 1);
                putWarehouse(l, st, Items.DIAMOND_SWORD, 1);

                // Discard the extra idle from #2, keep guard uHigh with iron sword
                if (l.getEntity(manualId[0]) instanceof SettlerEntity m) { m.discard(); st.removeResident(manualId[0]); }
                if (l.getEntity(extraIdleId[0]) instanceof SettlerEntity u) { u.discard(); st.removeResident(extraIdleId[0]); }
                if (l.getEntity(guardId[0]) instanceof SettlerEntity g) {
                    g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                    g.snapTo(bell.getX() + 0.5, bell.getY(), bell.getZ() - 1.2, 0f, 0f);
                }

                // Excluded civilians: healer, bard, child, wounded (< 70%)
                SettlerEntity healer = spawnResident(l, st, O.offset(6, 0, 4), Professions.HEALER, 4, 6, 9, 8, 9, false, 3);
                SettlerEntity bard = spawnResident(l, st, O.offset(6, 0, 5), Professions.BARD, 4, 6, 9, 8, 9, false, 4);
                SettlerEntity child = spawnResident(l, st, O.offset(5, 0, 5), Professions.UNEMPLOYED, 8, 8, 8, 9, 9, true, 5);
                SettlerEntity wounded = spawnResident(l, st, O.offset(3, 0, 5), Professions.MINER, 8, 8, 6, 8, 9, false, 6);
                wounded.setHealth(wounded.getMaxHealth() * 0.5f);

                // Eligible civilians: civ1 (FARMER holding IRON_HOE, xp=250), civ2 (CARPENTER, xp=180), civ3 (MASON, weaker per)
                SettlerEntity civ1 = spawnResident(l, st, bell.offset(-1, 0, 0), Professions.FARMER, 7, 7, 6, 9, 9, false, 7);
                civ1.setXp(Professions.FARMER.id(), 250);
                civ1.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_HOE));
                SettlerEntity civ2 = spawnResident(l, st, bell.offset(1, 0, 0), Professions.CARPENTER, 7, 7, 6, 8, 8, false, 8);
                civ2.setXp(Professions.CARPENTER.id(), 180);
                SettlerEntity civ3 = spawnResident(l, st, bell.offset(2, 0, 1), Professions.MASON, 5, 6, 6, 4, 4, false, 9);
                civ1Id[0] = civ1.getUUID();
                civ2Id[0] = civ2.getUUID();

                // 3a. Small raid: 2 raiders vs 1 fighter -> 2 <= 1*2 -> NO militia called
                spawnMockRaid(l, st, O.offset(-26, 0, 2), 2);
                CouncilDefense.tickMilitia(l, st);
                check(st.militia.isEmpty(), "2 raiders with 1 guard must NOT call militia, got " + st.militia.size());
                discardRaiders(l, st);
                st.raid.phase = RaidState.NONE;
                st.alarm = false;

                // 3b. Big raid: 6 raiders, 1 guard, 2 warehouse swords -> calls exactly 2 militia!
                spawnMockRaid(l, st, O.offset(-26, 0, 2), 6);
                CouncilDefense.tickMilitia(l, st);
                check(st.militia.size() == 2, "6 raiders + 1 guard + 2 swords must call 2 militia, got " + st.militia.size());
                check(!CouncilDefense.isMilitia(st, healer.getUUID())
                        && !CouncilDefense.isMilitia(st, bard.getUUID())
                        && !CouncilDefense.isMilitia(st, child.getUUID())
                        && !CouncilDefense.isMilitia(st, wounded.getUUID()),
                        "healer, bard, child, and wounded (<70%) must NOT be called to militia");
                check(civ1.profession() == Professions.GUARD && civ2.profession() == Professions.GUARD,
                        "called civilians must become temporary GUARD");
                check(civ1.getMainHandItem().is(Items.DIAMOND_SWORD) && civ2.getMainHandItem().is(Items.IRON_SWORD),
                        "militia must get best swords first: civ1=" + civ1.getMainHandItem() + " civ2=" + civ2.getMainHandItem());
                boolean hoePreserved = false;
                for (int i = 0; i < civ1.inventory().getContainerSize(); i++) {
                    if (civ1.inventory().getItem(i).is(Items.IRON_HOE)) hoePreserved = true;
                }
                check(hoePreserved, "civ1 previous main-hand IRON_HOE must move into settler inventory safely");
                check("council.hearthholm.militia_call".equals(topDecreeKey(st)),
                        "expected militia_call decree, got " + topDecreeKey(st));

                // 3c. Mid-raid tick must NOT release anyone while raid stays ACTIVE
                CouncilDefense.tickMilitia(l, st);
                check(st.militia.size() == 2 && civ1.profession() == Professions.GUARD,
                        "militia must NEVER be released mid-raid");
            });
            ctx.waitTicks(120);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                SettlerEntity g = (SettlerEntity) l.getEntity(guardId[0]);
                SettlerEntity civ1 = (SettlerEntity) l.getEntity(civ1Id[0]);
                SettlerEntity civ2 = (SettlerEntity) l.getEntity(civ2Id[0]);
                player(s).getInventory().clearContent();
                if (g != null) {
                    g.getNavigation().stop();
                    g.snapTo(bell.getX() + 1.2, bell.getY(), bell.getZ() + 1.2, 65f, 0f);
                }
                if (civ1 != null) {
                    civ1.getNavigation().stop();
                    civ1.snapTo(bell.getX() + 1.6, bell.getY(), bell.getZ(), 90f, 0f);
                }
                if (civ2 != null) {
                    civ2.getNavigation().stop();
                    civ2.snapTo(bell.getX() + 1.2, bell.getY(), bell.getZ() - 1.2, 115f, 0f);
                }
                lookAt(player(s), l, O.getX() + 0.8, O.getY() + 1.5, O.getZ() - 2.6,
                        bell.getX() + 0.9, bell.getY() + 0.9, bell.getZ());
            });
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.waitTicks(5);
            ctx.takeScreenshot("hh_s4_militia");

            // 3d. End raid (WON) -> professions restored, XP preserved, swords returned, militia_served thought, militia_release decree
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                discardRaiders(l, st);
                Threats.endRaid(l, st, true);
                CouncilDefense.tickMilitia(l, st);

                SettlerEntity civ1 = (SettlerEntity) l.getEntity(civ1Id[0]);
                SettlerEntity civ2 = (SettlerEntity) l.getEntity(civ2Id[0]);
                List<Container> wh = Storage.resolve(l, st.storagePositions());
                check(st.militia.isEmpty(), "militia list must clear after raid ends");
                check(civ1 != null && civ1.profession() == Professions.FARMER && civ1.xp(Professions.FARMER.id()) == 250,
                        "civ1 must regain FARMER & keep 250 XP");
                check(civ2 != null && civ2.profession() == Professions.CARPENTER && civ2.xp(Professions.CARPENTER.id()) == 180,
                        "civ2 must regain CARPENTER & keep 180 XP");
                check(civ1 != null && civ1.hasThought("militia_served") && civ2 != null && civ2.hasThought("militia_served"),
                        "winning raid must grant militia_served (+4) thought");
                check(Storage.count(wh, x -> x.is(Items.DIAMOND_SWORD)) == 1 && Storage.count(wh, x -> x.is(Items.IRON_SWORD)) == 1,
                        "both militia swords must return to warehouse");
                check("council.hearthholm.militia_release".equals(topDecreeKey(st)),
                        "expected militia_release decree, got " + topDecreeKey(st));

                // 3e. Toggling DEFENSE OFF mid-raid releases militia immediately
                spawnMockRaid(l, st, O.offset(-26, 0, 2), 6);
                CouncilDefense.tickMilitia(l, st);
                check(st.militia.size() == 2, "precondition: militia called again");
                Council.toggle(l, st, Council.Area.DEFENSE.bit);
                check(st.militia.isEmpty() && civ1.profession() == Professions.FARMER && civ2.profession() == Professions.CARPENTER,
                        "toggling DEFENSE off mid-raid must release militia immediately");
                check(Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(Items.DIAMOND_SWORD)) == 1,
                        "toggling DEFENSE off must return swords to warehouse");
                discardRaiders(l, st);
                Threats.endRaid(l, st, true);
                Council.toggle(l, st, Council.Area.DEFENSE.bit);
                log("S4 (3) militia & hh_s4_militia ok");
            });

            // ---- 4. Trade: surplus sell, reserve floor, single visit, buildQueue block, food/norm buying & budget, security ----
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                clearSettlers(l, st);
                // Keep 2 settlers -> foodShort threshold = 2 * 10 = 20 nutrition
                spawnResident(l, st, DESK.north(), Professions.MINER, 8, 7, 6, 6, 6, false, 1);
                spawnResident(l, st, DESK.south(), Professions.LUMBERJACK, 8, 7, 6, 6, 6, false, 2);

                st.councilOff = Council.Area.WORK.bit | Council.Area.HIRE.bit | Council.Area.GROWTH.bit
                        | Council.Area.BUILD.bit | Council.Area.PEOPLE.bit | Council.Area.DEFENSE.bit | Council.Area.EVENTS.bit;
                st.decrees.clear();
                st.buildQueue.clear();
                clearWarehouse(l, st);

                // Pick deterministic GROCER seed offering edible stack <= 10 marks
                int grocerSeed = -1;
                for (int seed = 100; seed < 800; seed++) {
                    st.civic.caravanSeed = seed;
                    MerchantArchetype a = MerchantArchetype.chooseAndRecord(st, seed);
                    if (a == MerchantArchetype.GROCER && Caravan.offers(l, st).stream()
                            .anyMatch(o -> "item".equals(o.kind()) && Storage.isFood(o.stack()) && o.price() <= 10)) {
                        grocerSeed = seed;
                        break;
                    }
                }
                check(grocerSeed >= 0, "must find GROCER seed with <=10 mark food offer");
                if (st.civic.trader != null && l.getEntity(st.civic.trader) != null) Caravan.depart(l, st);
                Caravan.arrive(l, st);
                st.civic.caravanSeed = grocerSeed;
                st.civic.caravanEnd = l.getGameTime() + Caravan.STAY;
                st.caravanBought.clear();
                st.civic.soldOut.clear();
                st.stats.remove(CouncilTrade.STAT_VISIT);
                st.stats.remove(CouncilTrade.STAT_SPENT);

                // 4a. 200 cobble <= keep (64*3=192 + 32=224) -> nothing sold; 256 cobble -> sells 2 batches leaving >= 192
                putWarehouse(l, st, Items.BREAD, 32); // food ok so only sell tests cleanly
                putWarehouse(l, st, Items.COBBLESTONE, 200);
                Council.run(l, st);
                int cobbleAfter200 = Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(Items.COBBLESTONE));
                check(cobbleAfter200 == 200, "200 cobble below 192+32 threshold must NOT sell, got " + cobbleAfter200);

                st.stats.remove(CouncilTrade.STAT_VISIT);
                putWarehouse(l, st, Items.COBBLESTONE, 56); // 256 total
                Council.run(l, st);
                int cobbleAfter256 = Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(Items.COBBLESTONE));
                int marksAfterSell = Caravan.marks(l, st, null);
                check(cobbleAfter256 >= 192 && cobbleAfter256 < 256,
                        "256 cobble must sell down to >= 192, got " + cobbleAfter256);
                check(marksAfterSell >= 2, "surplus cobble sale must add marks to warehouse, got " + marksAfterSell);
                check("council.hearthholm.trade_sold".equals(topDecreeKey(st)),
                        "expected trade_sold decree, got " + topDecreeKey(st));

                // Second council session in SAME visit must not sell or trade again
                int decreCountBefore = st.decrees.size();
                putWarehouse(l, st, Items.COBBLESTONE, 128);
                Council.run(l, st);
                check(st.decrees.size() == decreCountBefore, "second run in same caravan visit must be a no-op");

                // 4b. Active buildQueue blocks selling BlockItems (COBBLESTONE)
                st.buildQueue.add(BuildProject.create(Hearthholm.id("small_house"), O.offset(30, 0, 30), Direction.SOUTH));
                st.stats.remove(CouncilTrade.STAT_VISIT);
                int cobblePreBuild = Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(Items.COBBLESTONE));
                Council.run(l, st);
                int cobblePostBuild = Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(Items.COBBLESTONE));
                check(cobblePostBuild == cobblePreBuild, "active buildQueue must prevent council selling BlockItems");
                st.buildQueue.clear();

                // 4c. Food shortage + 40 WH marks + 50 player marks + budget 10 -> buys <=10, WH >= 20, player untouched!
                clearWarehouse(l, st);
                putWarehouse(l, st, ModItems.HEARTH_MARK, 40);
                ServerPlayer p = player(s);
                p.getInventory().clearContent();
                p.getInventory().add(new ItemStack(ModItems.HEARTH_MARK, 50));
                st.stats.put(CouncilTrade.STAT_BUDGET, 1); // 10 marks
                st.stats.remove(CouncilTrade.STAT_VISIT);
                st.caravanBought.clear();
                st.civic.soldOut.clear();

                Council.run(l, st);
                int spent = st.stats.getOrDefault(CouncilTrade.STAT_SPENT, -1);
                int whMarksAfter = Caravan.marks(l, st, null);
                int whFoodAfter = Storage.totalNutrition(Storage.resolve(l, st.storagePositions()));
                check(spent > 0 && spent <= 10, "council trade spent must be in 1..10 for budget=10, got " + spent);
                check(whMarksAfter >= Balance.COUNCIL_TRADE_MARK_RESERVE && whMarksAfter == 40 - spent,
                        "warehouse marks must stay >= 20 reserve & match 40-spent: whMarks=" + whMarksAfter + " spent=" + spent);
                check(countPlayerItem(p, ModItems.HEARTH_MARK) == 50,
                        "player pocket marks must NEVER be touched by council trade");
                check(whFoodAfter > 0, "council must have bought missing food into warehouse, nut=" + whFoodAfter);
                check("council.hearthholm.trade_bought".equals(topDecreeKey(st)),
                        "expected trade_bought decree, got " + topDecreeKey(st));

                // 4d. Budget 0 buys nothing
                clearWarehouse(l, st);
                putWarehouse(l, st, ModItems.HEARTH_MARK, 40);
                st.stats.put(CouncilTrade.STAT_BUDGET, 0);
                st.stats.remove(CouncilTrade.STAT_VISIT);
                Council.run(l, st);
                check(st.stats.getOrDefault(CouncilTrade.STAT_SPENT, -1) == 0 && Caravan.marks(l, st, null) == 40,
                        "budget=0 must prevent council buying anything");
                log("S4 (4a-4d) trade surplus, build block, buying, reserve & zero budget ok");
            });

            // 4e. C2S COUNCIL_BUDGET security: non-owner rejected, out-of-range index rejected
            final UUID[] realOwner = {null};
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                p.teleportTo(l, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 0f, false);
                realOwner[0] = st.owner;
                try {
                    var fOwner = Settlement.class.getDeclaredField("owner");
                    fOwner.setAccessible(true);
                    fOwner.set(st, UUID.randomUUID());
                } catch (ReflectiveOperationException ex) {
                    fail("Reflection failed setting non-owner: " + ex);
                }
            });
            sp.getServer().runCommand("gamemode survival @a");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> ClientPlayNetworking.send(new Payloads.TownHallAction(DESK, Payloads.TownHallAction.COUNCIL_BUDGET, 2, "")));
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                check(CouncilTrade.budgetMarks(st) == 0, "non-owner C2S COUNCIL_BUDGET must be rejected");
                try {
                    var fOwner = Settlement.class.getDeclaredField("owner");
                    fOwner.setAccessible(true);
                    fOwner.set(st, realOwner[0]);
                } catch (ReflectiveOperationException ex) {
                    fail("Reflection failed restoring owner: " + ex);
                }
            });
            ctx.runOnClient(mc -> ClientPlayNetworking.send(new Payloads.TownHallAction(DESK, Payloads.TownHallAction.COUNCIL_BUDGET, 99, "")));
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                check(CouncilTrade.budgetMarks(st) == 0, "out-of-range index C2S COUNCIL_BUDGET must be rejected");
            });
            ctx.setScreen(() -> null);
            sp.getServer().runCommand("gamemode creative @a");

            // ---- 5. Feast: mood < 20, food >= 3*cost, daytime, >= 3d gap, seasonal festival guard ----
            sp.getServer().runCommand("time set " + (5L * 24000L + 6000L)); // Day 5 noon (not seasonal festival day 3)
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                if (st.civic.caravanHere(l.getGameTime())) Caravan.depart(l, st);
                st.councilOff = ~(Council.Area.EVENTS.bit);
                st.decrees.clear();
                clearWarehouse(l, st);

                // Ensure >= FESTIVAL_MIN_RESIDENTS (5) adults so Festivals.isFestivalDay triggers cleanly
                while (st.residents.size() < Balance.FESTIVAL_MIN_RESIDENTS) {
                    spawnResident(l, st, bell, Professions.UNEMPLOYED, 6, 6, 6, 6, 6, false, st.residents.size() + 3);
                }

                // Make loaded adults sad (mood < 20) -SettlerEntity recomputes mood asynchronously every 20 ticks
                for (ResidentRecord r : st.residents) {
                    if (l.getEntity(r.uuid) instanceof SettlerEntity se) {
                        se.addThought("s4_gloomy", -40, 24000L);
                    }
                }
            });
            ctx.waitTicks(25);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                int needFood = Festival.cost(st) * Balance.COUNCIL_FEAST_FOOD_MULT;

                // Low food (< 3*cost) -> no feast
                putWarehouse(l, st, Items.BREAD, 1); // 5 nut < needFood
                st.lastFestival = SettlementService.day(l) - Balance.COUNCIL_FEAST_GAP_DAYS;
                Council.run(l, st);
                check(!Festival.active(l, st), "low food (<3*cost) must NOT start council feast");

                // Yesterday's festival -> no feast
                putWarehouse(l, st, Items.BREAD, Math.max(10, needFood));
                st.lastFestival = SettlementService.day(l) - 1;
                Council.run(l, st);
                check(!Festival.active(l, st), "recent festival (1d ago) must NOT start council feast");
            });

            // Seasonal festival day (day 3 -> clock 3*24000 + 6000) -> no feast
            sp.getServer().runCommand("time set " + (3L * 24000L + 6000L));
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                check(Festivals.isFestivalDay(l, st), "precondition: day 3 must be seasonal festival day");
                st.lastFestival = SettlementService.day(l) - Balance.COUNCIL_FEAST_GAP_DAYS;
                Council.run(l, st);
                check(!Festival.active(l, st), "seasonal festival day must NOT start council feast");
            });

            // Valid non-festival daytime (day 5 noon) -> starts feast!
            sp.getServer().runCommand("time set " + (5L * 24000L + 6000L));
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                st.festival.reset();
                st.lastFestival = SettlementService.day(l) - Balance.COUNCIL_FEAST_GAP_DAYS;
                Council.run(l, st);
                check(Festival.active(l, st), "valid low mood + >=3*cost food + gap>=3d must start council feast");
                check("council.hearthholm.feast".equals(topDecreeKey(st)),
                        "expected feast decree, got " + topDecreeKey(st));
                Festival.end(l, st);
                log("S4 (5) feast & guards ok");
            });

            // ---- 6. Expedition: table + no openings + >=2 non-manual idle + chance >= 85% + hh_s4_expedition.png ----
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                clearSettlers(l, st);
                st.expeditions.clear();
                st.stats.remove(CouncilEvents.STAT_EXPEDITION_DAY);
                st.alarm = false;
                st.raid.phase = RaidState.NONE;
                if (l.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) w.setOption("build", 0);

                // Occupy all workplace slots so Council.openings(l, st) is empty!
                spawnResident(l, st, FARM.south(), Professions.FARMER, 6, 6, 6, 6, 6, false, 1);
                spawnResident(l, st, MINE.south(), Professions.MINER, 6, 6, 6, 6, 6, false, 2);
                spawnResident(l, st, FOREST.south(), Professions.LUMBERJACK, 6, 6, 6, 6, 6, false, 3);
                spawnResident(l, st, BENCH.south(), Professions.CARPENTER, 6, 6, 6, 6, 6, false, 4);
                spawnResident(l, st, STOVE.south(), Professions.COOK, 6, 6, 6, 6, 6, false, 5);
                check(Council.openings(l, st).isEmpty(), "precondition: expected zero openings, got " + Council.openings(l, st));

                // Ensure abandoned_mine (danger=1, recPower=30) is on board and feast cooldown is recent
                st.expeditionDestinations.clear();
                st.expeditionDestinations.addAll(List.of("abandoned_mine", "ash_camp", "ruined_fort"));
                st.expeditionDestDay = SettlementService.day(l);
                st.lastFestival = SettlementService.day(l);

                // Keep all moods happy so feast doesn't fire here
                for (ResidentRecord r : st.residents) {
                    if (l.getEntity(r.uuid) instanceof SettlerEntity se) {
                        se.removeThought("s4_gloomy");
                        se.addThought("s4_happy", 50, 24000L);
                    }
                }
            });
            ctx.waitTicks(25);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);

                // 6a. Low-chance guard (< 85%): 2 naked lv1 weak idle cannot hit 85%
                SettlerEntity weak1 = spawnResident(l, st, table.west(8), Professions.UNEMPLOYED, 1, 1, 1, 1, 1, false, 6);
                SettlerEntity weak2 = spawnResident(l, st, table.west(9), Professions.UNEMPLOYED, 1, 1, 1, 1, 1, false, 7);
                Council.run(l, st);
                check(st.expeditions.isEmpty(), "low chance (<85%) idle group must NOT dispatch expedition");
                weak1.discard(); st.removeResident(weak1.getUUID());
                weak2.discard(); st.removeResident(weak2.getUUID());

                // 6b. 3 strong idle (standing ~7-9 blocks west on flat courtyard so STATE_GATHERING walks visibly toward table!) + 1 manual excluded
                long day = SettlementService.day(l);
                SettlerEntity manualIdle = spawnResident(l, st, O.offset(1, 0, -5), Professions.UNEMPLOYED, 10, 10, 10, 10, 10, false, 8);
                manualIdle.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
                People.markManual(st, manualIdle.getUUID(), day);
                manualId[0] = manualIdle.getUUID();

                SettlerEntity[] scouts = new SettlerEntity[3];
                for (int k = 0; k < 3; k++) {
                    SettlerEntity sc = spawnResident(l, st, O.offset(k, 0, -3), Professions.UNEMPLOYED, 10, 10, 8, 8, 10, false, k + 1);
                    sc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
                    sc.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                    sc.addThought("s4_happy", 50, 24000L);
                    scouts[k] = sc;
                }

                // Open slot guard check: temporarily make COOK slot open -> must NOT send expedition
                SettlerEntity cook = null;
                for (ResidentRecord r : st.residents) {
                    if (r.profession.equals(Professions.COOK.id()) && l.getEntity(r.uuid) instanceof SettlerEntity ce) { cook = ce; break; }
                }
                if (cook != null) cook.setProfession(Professions.UNEMPLOYED);
                SettlerEntity tmpManual = cook;
                if (tmpManual != null) People.markManual(st, tmpManual.getUUID(), day); // manual so excluded even as idle
                Council.run(l, st);
                check(st.expeditions.isEmpty(), "open workplace slot must block council expedition");
                if (tmpManual != null) {
                    st.stats.remove("s3_manual_" + tmpManual.getUUID());
                    tmpManual.setProfession(Professions.COOK);
                }

                // Clear for real council dispatch
                player(s).getInventory().clearContent();
                Council.run(l, st);
                check(st.expeditions.size() == 1, "council must dispatch expedition with table + >=2 idle + zero openings + >=85%, count=" + st.expeditions.size());
                if (!st.expeditions.isEmpty()) {
                    Expedition exp = st.expeditions.getFirst();
                    Destinations.Destination d = Destinations.byId(exp.destination());
                    check(d != null && d.danger() <= Balance.COUNCIL_EXPEDITION_MAX_DANGER,
                            "council expedition danger must be <= " + Balance.COUNCIL_EXPEDITION_MAX_DANGER + ", got " + (d == null ? "null" : d.danger()));
                    boolean containsManual = exp.members().stream().anyMatch(m -> m.uuid().equals(manualId[0]));
                    check(!containsManual, "People.isManual citizen must NEVER be sent on council expedition");
                    int totalPow = exp.members().stream().mapToInt(Expedition.StoredMember::power).sum();
                    check(d != null && ExpeditionResolver.successChance(totalPow, d) >= Balance.COUNCIL_EXPEDITION_MIN_CHANCE,
                            "dispatched council expedition chance must be >= 85");
                    check("council.hearthholm.expedition".equals(topDecreeKey(st)),
                            "expected expedition decree, got " + topDecreeKey(st));
                }
                lookAt(player(s), l, O.getX() + 13.0, O.getY() + 2.2, O.getZ() - 4.5,
                        O.getX() + 6.5, O.getY() + 0.8, O.getZ() - 2.8);
            });
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.waitTicks(12);
            ctx.takeScreenshot("hh_s4_expedition");

            // ---- 7. Disabled areas guard + active expedition guard ----
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                // Active expedition already running -> must NOT start a second expedition
                st.stats.remove(CouncilEvents.STAT_EXPEDITION_DAY);
                Council.run(l, st);
                check(st.expeditions.size() == 1, "active expedition must leave second slot for player");

                // Switch all 3 S4 areas OFF -> nothing runs
                if (Festival.active(l, st)) Festival.end(l, st);
                st.councilOff |= Council.Area.DEFENSE.bit | Council.Area.TRADE.bit | Council.Area.EVENTS.bit;
                SettlerEntity extraOff = spawnResident(l, st, bell, Professions.UNEMPLOYED, 9, 9, 9, 9, 9, false, 4);
                st.expeditions.clear();
                st.stats.remove(CouncilTrade.STAT_VISIT);
                st.stats.remove(CouncilEvents.STAT_EXPEDITION_DAY);
                putWarehouse(l, st, Items.COBBLESTONE, 320);
                extraOff.addThought("s4_gloomy", -50, 24000L);
                for (ResidentRecord r : st.residents) {
                    if (l.getEntity(r.uuid) instanceof SettlerEntity se) se.addThought("s4_gloomy", -40, 24000L);
                }
                putWarehouse(l, st, Items.BREAD, 64);
                st.lastFestival = SettlementService.day(l) - 4;
                if (!st.civic.caravanHere(l.getGameTime())) Caravan.arrive(l, st);

                int cobbleBefore = Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(Items.COBBLESTONE));
                Council.run(l, st);
                check(extraOff.profession() == Professions.UNEMPLOYED, "DEFENSE off must not fill guard post");
                check(!Festival.active(l, st) && st.expeditions.isEmpty(), "EVENTS off must start neither feast nor expedition");
                check(Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(Items.COBBLESTONE)) == cobbleBefore,
                        "TRADE off must not sell surplus");
                log("S4 (6-7) expedition, active-slot guard & S4 toggles OFF ok");
            });

            // ---- 8. Regression: Player buy, sell & Expeditions.handleDispatch unchanged ----
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                if (!st.civic.caravanHere(l.getGameTime())) Caravan.arrive(l, st);

                clearWarehouse(l, st);
                p.getInventory().clearContent();
                p.getInventory().add(new ItemStack(Items.COBBLESTONE, 32));
                int playerEarned = Caravan.sell(p, l, st, 0);
                check(playerEarned > 0 && countPlayerItem(p, Items.COBBLESTONE) == 0,
                        "player Caravan.sell must still sell from player inventory");

                List<CaravanCatalog.Offer> offers = Caravan.offers(l, st);
                int buyIdx = -1;
                for (int i = 0; i < offers.size(); i++) {
                    CaravanCatalog.Offer o = offers.get(i);
                    if ("item".equals(o.kind()) && Caravan.remainingStock(st, -1, i, o) > 0 && o.price() <= 20) {
                        buyIdx = i;
                        break;
                    }
                }
                check(buyIdx >= 0, "must find affordable item offer for player buy regression");
                if (buyIdx >= 0) {
                    int price = offers.get(buyIdx).price();
                    p.getInventory().add(new ItemStack(ModItems.HEARTH_MARK, price + 5));
                    check(Caravan.buy(p, l, st, buyIdx), "player Caravan.buy must succeed with player marks");
                }

                // Player dispatch via handleDispatch
                st.expeditions.clear();
                SettlerEntity pMember = null;
                for (ResidentRecord r : st.residents) {
                    if (!r.isAway() && l.getEntity(r.uuid) instanceof SettlerEntity se && Expeditions.isEligibleForExpedition(se)) {
                        pMember = se;
                        break;
                    }
                }
                p.teleportTo(l, table.getX() + 1.5, table.getY(), table.getZ() + 1.5, Set.of(), 0f, 0f, false);
                if (pMember != null) {
                    Expeditions.handleDispatch(p, new Payloads.DispatchExpedition(table, "abandoned_mine", List.of(pMember.getUUID())));
                    check(st.expeditions.size() == 1, "player Expeditions.handleDispatch must launch 1 expedition");
                }
                Caravan.depart(l, st);
                log("S4 (8) player buy/sell/dispatch regression ok");
            });
            ctx.setScreen(() -> null);

            // ---- 9 & 10. Council Tab 3x3 Grid + Budget Button UI Check & hh_s4_council.png ----
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                st.councilOff = 0;
                st.stats.put(CouncilTrade.STAT_BUDGET, 1); // 10 marks
                st.decrees.clear();
                ServerLevel l = s.overworld();
                Council.decree(l, st, Council.Area.DEFENSE,
                        net.minecraft.network.chat.Component.translatable("council.hearthholm.militia_release", 2), false);
                Council.decree(l, st, Council.Area.TRADE,
                        net.minecraft.network.chat.Component.translatable("council.hearthholm.trade_bought", "16 × Хлеб", 6), false);
                Council.decree(l, st, Council.Area.TRADE,
                        net.minecraft.network.chat.Component.translatable("council.hearthholm.trade_sold", "64 × Булыжник", 2), false);
                ServerPlayer p = player(s);
                p.teleportTo(l, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 180f, 12f, false);
                SettlementService.openTownHall(p, DESK);
            });
            ctx.waitForScreen(TownHallScreen.class);
            ctx.clickScreenButton("gui.hearthholm.tab.council");
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.waitTicks(110);
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                if (!(mc.gui.screen() instanceof TownHallScreen th)) { fail("TownHallScreen missing on Council tab"); return; }
                check(th.truncatedLabels().isEmpty(), "S4 Council tab RU truncated labels (10m): " + th.truncatedLabels());
                long gridOn = th.children().stream().filter(c -> c instanceof AbstractWidget w
                        && w.getMessage().getContents() instanceof TranslatableContents tc
                        && tc.getKey().equals("council.hearthholm.grid_on")).count();
                check(gridOn == 9, "expected 9 ON area buttons in 3x3 grid, got " + gridOn);
            });
            ctx.takeScreenshot("hh_s4_council");

            // Test clicking budget button cycles 10 -> 25 -> 50 -> off -> 10 via real C2S without truncation
            TestKit.clickButtonKey(ctx, "council.hearthholm.trade_budget"); // 10 -> 25
            check(waitFor(ctx, sp, 60, s -> CouncilTrade.budgetMarks(town(s)) == 25) >= 0,
                    "budget click 1 must update server to 25");
            ctx.waitTicks(5);
            TestKit.clickButtonKey(ctx, "council.hearthholm.trade_budget"); // 25 -> 50
            check(waitFor(ctx, sp, 60, s -> CouncilTrade.budgetMarks(town(s)) == 50) >= 0,
                    "budget click 2 must update server to 50");
            ctx.waitTicks(5);
            TestKit.clickButtonKey(ctx, "council.hearthholm.trade_budget"); // 50 -> 0 (off)
            check(waitFor(ctx, sp, 60, s -> CouncilTrade.budgetMarks(town(s)) == 0) >= 0,
                    "budget click 3 must update server to 0");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof TownHallScreen th) {
                    check(th.truncatedLabels().isEmpty(), "S4 Council tab RU truncated labels (budget_off): " + th.truncatedLabels());
                }
            });
            TestKit.clickButtonKey(ctx, "council.hearthholm.trade_budget_off"); // 0 -> 10
            check(waitFor(ctx, sp, 60, s -> CouncilTrade.budgetMarks(town(s)) == 10) >= 0,
                    "budget click 4 must cycle back to 10");

            // Check EN Council tab layout too
            ctx.setScreen(() -> null);
            TestKit.setLang(ctx, "en_us");
            sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
            ctx.waitForScreen(TownHallScreen.class);
            ctx.clickScreenButton("gui.hearthholm.tab.council");
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof TownHallScreen th) {
                    check(th.truncatedLabels().isEmpty(), "S4 Council tab EN truncated labels: " + th.truncatedLabels());
                }
            });
            ctx.setScreen(() -> null);
        } finally {
            ThreatConfig.rifts = prevRifts;
        }

        log("S4 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveS4Test failed: " + FAILS);
    }
}
