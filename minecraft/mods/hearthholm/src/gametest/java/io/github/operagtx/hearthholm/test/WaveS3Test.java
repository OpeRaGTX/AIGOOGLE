package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.council.People;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave S3 (Council Cares for People), fast branch {@code HH_FAST_S3}:
 * <ol>
 *   <li>Codecs: {@code Settlement.apprentices} persisted, missing -> empty (old saves), {@code s3_manual_} persisted;</li>
 *   <li>Child trade selection: family trade (aptitude &ge; 4 -&gt; {@code apprentice_family}), unemployed parents -&gt; max aptitude practiced trade ({@code apprentice}), no masters -&gt; no entry;</li>
 *   <li>Daytime lesson: child watches working farmer -&gt; {@code apprentice_watch} ({@code hh_s3_apprentice.png}), gains XP &amp; {@code watched_master}, capped below level 3;</li>
 *   <li>Child card RU UI ({@code hh_s3_card.png});</li>
 *   <li>Coming of age: open spot -&gt; chosen trade, XP kept, {@code grown_trade}, entry removed; no spot -&gt; {@code UNEMPLOYED}, {@code grown_no_place};</li>
 *   <li>Retraining: waits {@code COUNCIL_RETRAIN_WAIT_TICKS}, resets timer if site returns, preserves old XP, logs {@code retrain};</li>
 *   <li>Masters (&ge; 4) never retrained; C2S {@code SET_PROFESSION} shields worker for {@code COUNCIL_MANUAL_DAYS} (3) days, then allows retraining;</li>
 *   <li>Guard, Hauler, Builder, Bard excluded from retraining and child apprenticeships;</li>
 *   <li>PEOPLE toggle off disables assignment, retraining, and grown-up promotion; max 2 retrainings per session;</li>
 *   <li>Council tab RU UI with 6 areas &amp; retraining decree ({@code hh_s3_council.png}).</li>
 * </ol>
 */
final class WaveS3Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveS3Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("S3 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static SettlerEntity spawnResident(ServerLevel l, Settlement st, BlockPos pos, Profession prof,
                                               int str, int end, int wits, int dex, int per,
                                               boolean child, List<UUID> parents, int idx) {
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
        FamilyData fam = new FamilyData(null, parents, List.of(),
                child ? day : day - 20,
                child ? FamilyData.STAGE_CHILD : FamilyData.STAGE_ADULT,
                day, null, -1L, false);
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

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        for (int t = 0; t < maxTicks; t += 10) {
            final boolean[] ok = {false};
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static String topDecreeKey(Settlement st) {
        if (st.decrees.isEmpty()) return "";
        return st.decrees.getFirst().text().getContents() instanceof TranslatableContents tc ? tc.getKey() : "";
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

    private static BlockState marker(WorkSiteBlock b, Direction facing) {
        return b.defaultBlockState().setValue(WorkSiteBlock.FACING, facing);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE S3 TEST START");
        TestKit.setWindow(ctx, 1280, 720);
        TestKit.setLang(ctx, "en_us");
        ctx.waitTicks(5);

        final UUID[] famChildId = {null};
        final UUID[] unempChildId = {null};
        final UUID[] farmerParentId = {null};
        final UUID[] smithMasterId = {null};
        final UUID[] manualWorkerId = {null};
        final UUID[] lumberId = {null};
        final BlockPos[] extraFarms = new BlockPos[2];

        // ---- 1. Codecs + empty town test + child trade selection ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.reset();
            st.rescan(l);
            if (l.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) w.setOption("build", 0);

            // 1a. Settlement.CODEC roundtrip for apprentices + s3_manual_ + old-save compat
            UUID dummyChild = UUID.randomUUID();
            st.apprentices.put(dummyChild, Professions.FARMER.id());
            People.markManual(st, dummyChild, SettlementService.day(l));
            CompoundTag tag = (CompoundTag) Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).getOrThrow();
            Settlement dec = Settlement.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
            check(Professions.FARMER.id().equals(dec.apprentices.get(dummyChild)),
                    "apprentices must survive Settlement.CODEC roundtrip");
            check(dec.stats.containsKey("s3_manual_" + dummyChild),
                    "s3_manual_ mark must survive Settlement.CODEC roundtrip");
            CompoundTag oldTag = tag.copy();
            oldTag.remove("apprentices");
            Settlement oldDec = Settlement.CODEC.parse(NbtOps.INSTANCE, oldTag).getOrThrow();
            check(oldDec.apprentices.isEmpty(), "old save without apprentices must decode empty map");
            st.apprentices.clear();
            st.stats.clear();

            // Disable other council areas during isolated People checks
            st.councilOff = Council.Area.SUPPLY.bit | Council.Area.WORK.bit | Council.Area.HIRE.bit
                    | Council.Area.GROWTH.bit | Council.Area.BUILD.bit
                    | Council.Area.DEFENSE.bit | Council.Area.TRADE.bit | Council.Area.EVENTS.bit;
            st.decrees.clear();
            st.addRenown(150);

            // 2c. Unemployed parents + NO practicing masters in town -> child gets NO apprentice entry
            SettlerEntity uParentA = spawnResident(l, st, DESK.north(), Professions.UNEMPLOYED, 5, 5, 5, 5, 5, false, List.of(), 1);
            SettlerEntity uParentB = spawnResident(l, st, DESK.north(), Professions.UNEMPLOYED, 5, 5, 5, 5, 5, false, List.of(), 2);
            SettlerEntity noMasterChild = spawnResident(l, st, O.offset(-2, 0, 12), Professions.UNEMPLOYED, 8, 8, 8, 8, 8,
                    true, List.of(uParentA.getUUID(), uParentB.getUUID()), 3);
            Council.run(l, st);
            check(!st.apprentices.containsKey(noMasterChild.getUUID()),
                    "child must not get apprentice entry when no masters work in town");
            check(st.decrees.isEmpty(), "no apprentice decree when no practiced trade exists");

            // 2b. Practiced trades exist (FARMER + SMITH); unemployed parents -> highest aptitude practiced trade (SMITH)
            // Keep SMITH vs FARMER practiced; smith stats: STR=10, WITS=8, END=2, DEX=2, PER=2 -> SMITH apt=8, FARMER apt=4
            SettlerEntity smithMaster = spawnResident(l, st, BENCH.south(), Professions.SMITH, 9, 6, 7, 6, 5, false, List.of(), 4);
            SettlerEntity farmerParent = spawnResident(l, st, FARM.west(), Professions.FARMER, 5, 8, 8, 7, 5, false, List.of(), 5);
            farmerParent.inventory().addItem(new ItemStack(Items.IRON_HOE));
            farmerParent.inventory().addItem(new ItemStack(Items.WHEAT_SEEDS, 48));
            smithMasterId[0] = smithMaster.getUUID();
            farmerParentId[0] = farmerParent.getUUID();

            st.apprentices.clear();
            st.decrees.clear();
            noMasterChild.discard();
            st.removeResident(noMasterChild.getUUID());

            // Child 1: unemployed parents, strongly suited for SMITH (aptitude 8 vs FARMER 4)
            SettlerEntity childUnemp = spawnResident(l, st, O.offset(0, 0, 12), Professions.UNEMPLOYED,
                    10, 2, 8, 2, 2, true, List.of(uParentA.getUUID(), uParentB.getUUID()), 6);
            unempChildId[0] = childUnemp.getUUID();
            Council.run(l, st);
            check(Professions.SMITH.id().equals(st.apprentices.get(childUnemp.getUUID())),
                    "unemployed-parent child must pick highest-aptitude practiced trade SMITH, got " + st.apprentices.get(childUnemp.getUUID()));
            check("council.hearthholm.apprentice".equals(topDecreeKey(st)),
                    "expected apprentice decree, got " + topDecreeKey(st));

            // 2a. Family trade: child whose parent is FARMER with FARMER aptitude >= 4 (even if SMITH aptitude is higher!)
            // Stats: STR=10, END=6, WITS=6, DEX=6, PER=2 -> SMITH apt=8, FARMER apt=6 >= 4 -> prefers family FARMER
            SettlerEntity famChild = spawnResident(l, st, FARM.offset(-2, 0, 0), Professions.UNEMPLOYED,
                    10, 6, 6, 6, 2, true, List.of(farmerParent.getUUID(), uParentB.getUUID()), 7);
            famChildId[0] = famChild.getUUID();
            Council.run(l, st);
            check(Professions.FARMER.id().equals(st.apprentices.get(famChild.getUUID())),
                    "child with FARMER parent & aptitude>=4 must pick family trade FARMER, got " + st.apprentices.get(famChild.getUUID()));
            check("council.hearthholm.apprentice_family".equals(topDecreeKey(st)),
                    "expected apprentice_family decree, got " + topDecreeKey(st));

            // 7/8 partial: excluded professions (GUARD, HAULER, BUILDER, BARD) must NEVER be chosen for children
            SettlerEntity onlyChild = spawnResident(l, st, O.offset(2, 0, 2), Professions.UNEMPLOYED, 9, 9, 9, 9, 9, true, List.of(), 8);
            // Set smithMaster & farmerParent away cleanly in temporary test? Instead test isEligibleTrade directly too:
            check(!People.isEligibleTrade(Professions.GUARD.id())
                    && !People.isEligibleTrade(Professions.WARRIOR.id())
                    && !People.isEligibleTrade(Professions.ARCHER.id())
                    && !People.isEligibleTrade(Professions.KNIGHT_ID)
                    && !People.isEligibleTrade(Professions.CROSSBOWMAN_ID)
                    && !People.isEligibleTrade(Professions.CAVALRYMAN_ID)
                    && !People.isEligibleTrade(Professions.HAULER.id())
                    && !People.isEligibleTrade(Professions.BUILDER.id())
                    && !People.isEligibleTrade(Professions.BARD.id()),
                    "combat/promoted/hauler/builder/bard must NOT be eligible trades");
            onlyChild.discard();
            st.removeResident(onlyChild.getUUID());
            log("S3 (1-2) codecs & trade selection ok");
        });

        // ---- 3. Real daytime watching lesson -> status apprentice_watch -> screenshot -> XP & watched_master ----
        sp.getServer().runCommand("time set 3000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            // Prepare open farmland + growing wheat around FARM so farmerParent works steadily at FARM in open air
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    BlockPos ground = FARM.offset(dx, -1, dz);
                    if (l.getBlockState(ground).is(Blocks.GRASS_BLOCK) || l.getBlockState(ground).is(Blocks.DIRT)) {
                        l.setBlock(ground, Blocks.FARMLAND.defaultBlockState(), 3);
                    }
                }
            }
            SettlerEntity farmer = (SettlerEntity) l.getEntity(farmerParentId[0]);
            SettlerEntity famChild = (SettlerEntity) l.getEntity(famChildId[0]);
            if (farmer != null && famChild != null) {
                farmer.setFood(SettlerEntity.MAX_FOOD);
                famChild.setFood(SettlerEntity.MAX_FOOD);
                farmer.snapTo(FARM.getX() + 0.5, FARM.getY(), FARM.getZ() + 0.5, 0f, 0f);
                famChild.snapTo(FARM.getX() - 2.5, FARM.getY(), FARM.getZ() - 0.5, 0f, 0f);
            }
        });

        int watchStartWait = waitFor(ctx, sp, 900, s -> {
            SettlerEntity c = (SettlerEntity) s.overworld().getEntity(famChildId[0]);
            return c != null && c.status().getContents() instanceof TranslatableContents tc
                    && tc.getKey().equals("status.hearthholm.apprentice_watch");
        });
        check(watchStartWait >= 0, "apprentice child must start watching working farmer (apprentice_watch)");
        log("S3 (3a) watch started after " + watchStartWait + " ticks");

        // Switch to RU for screenshots & verify unobstructed open-air angle of child watching farmer
        TestKit.setLang(ctx, "ru_ru");
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            SettlerEntity c = (SettlerEntity) l.getEntity(famChildId[0]);
            SettlerEntity f = (SettlerEntity) l.getEntity(farmerParentId[0]);
            double tx = f != null && c != null ? (c.getX() + f.getX()) * 0.5 : FARM.getX() + 0.5;
            double ty = (f != null ? f.getY() : FARM.getY()) + 0.9;
            double tz = f != null && c != null ? (c.getZ() + f.getZ()) * 0.5 : FARM.getZ() + 0.5;
            double[][] vantages = {
                    {tx - 4.2, ty + 2.0, tz + 3.2},
                    {tx - 4.5, ty + 2.0, tz - 1.5},
                    {tx + 1.5, ty + 2.0, tz + 4.5},
                    {tx - 4.8, ty + 2.4, tz}
            };
            double[] picked = vantages[0];
            for (double[] v : vantages) {
                boolean clear = true;
                for (int stp = 0; stp <= 12; stp++) {
                    double k = stp / 14.0;
                    BlockPos bp = BlockPos.containing(v[0] + (tx - v[0]) * k, v[1] + (ty - v[1]) * k, v[2] + (tz - v[2]) * k);
                    if (!l.getBlockState(bp).isAir()) { clear = false; break; }
                }
                if (clear) { picked = v; break; }
            }
            lookAt(player(s), l, picked[0], picked[1], picked[2], tx, ty, tz);
        });
        sp.getServer().runCommand("title @a clear");
        sp.getServer().runOnServer(s -> player(s).getInventory().clearContent());
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(110);
        sp.getServer().runOnServer(s -> {
            SettlerEntity c = (SettlerEntity) s.overworld().getEntity(famChildId[0]);
            SettlerEntity f = (SettlerEntity) s.overworld().getEntity(farmerParentId[0]);
            if (c != null && f != null) {
                log("S3 pre-snap watch status=" + c.status().getString() + " distSq=" + c.distanceToSqr(f));
            }
        });
        ctx.setScreen(() -> null);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_s3_apprentice");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        // Wait for lesson completion (600 ticks total from watch arrival)
        int lessonDoneWait = waitFor(ctx, sp, 1400, s -> {
            SettlerEntity c = (SettlerEntity) s.overworld().getEntity(famChildId[0]);
            return c != null && c.xp(Professions.FARMER.id()) >= Balance.COUNCIL_APPRENTICE_WATCH_XP
                    && c.hasThought("watched_master");
        });
        check(lessonDoneWait >= 0, "completed watch lesson must grant FARMER xp & watched_master thought");
        log("S3 (3b) watch finished extra wait=" + lessonDoneWait + " ticks");

        // ---- 4. Apprentice child SettlerScreen RU screenshot hh_s3_card.png ----
        sp.getServer().runOnServer(s -> {
            SettlerEntity c = (SettlerEntity) s.overworld().getEntity(famChildId[0]);
            if (c != null) {
                lookAt(player(s), s.overworld(), c.getX() - 2.0, c.getY() + 1.4, c.getZ() - 2.0, c.getX(), c.getY() + 0.8, c.getZ());
                SettlementService.openSettler(player(s), c);
            }
        });
        ctx.waitForScreen(SettlerScreen.class);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(110);
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof SettlerScreen sc)) { fail("SettlerScreen missing for child card"); return; }
            check(sc.truncatedLabels().isEmpty(), "S3 child SettlerScreen RU truncated labels: " + sc.truncatedLabels());
        });
        ctx.takeScreenshot("hh_s3_card");
        ctx.setScreen(() -> null);

        TestKit.setLang(ctx, "en_us");
        ctx.waitTicks(5);

        // ---- 3c (cap) + 5 (Grow-up: grown_trade vs grown_no_place) ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity famChild = (SettlerEntity) l.getEntity(famChildId[0]);
            SettlerEntity childUnemp = (SettlerEntity) l.getEntity(unempChildId[0]);
            check(famChild != null && childUnemp != null, "children missing before growUp check");
            if (famChild == null || childUnemp == null) return;

            // Near level-2 ceiling -> one more watched lesson must clamp at LEVEL_XP[2] - 1 (still level 2!)
            int ceiling = Balance.LEVEL_XP[Balance.COUNCIL_APPRENTICE_MAX_LEVEL] - 1;
            famChild.setXp(Professions.FARMER.id(), ceiling - 4);
            People.onWatched(l, st, famChild);
            check(famChild.xp(Professions.FARMER.id()) == ceiling,
                    "apprentice XP must clamp at LEVEL_XP[2]-1=" + ceiling + ", got " + famChild.xp(Professions.FARMER.id()));
            check(famChild.level(Professions.FARMER.id()) == Balance.COUNCIL_APPRENTICE_MAX_LEVEL,
                    "apprentice max level must stay " + Balance.COUNCIL_APPRENTICE_MAX_LEVEL);

            // Open a 2nd farm plot so farmer trade has a free opening upon growUp
            extraFarms[0] = O.offset(-8, 0, -10);
            l.setBlock(extraFarms[0], marker(ModBlocks.FARM_MARKER, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(l, extraFarms[0], player(s));
            check(Council.openings(l, st).getOrDefault(Professions.FARMER.id(), 0) == 1, "expected 1 free farmer opening");

            Families.growUp(l, st, famChild, SettlementService.day(l));
            check(famChild.profession() == Professions.FARMER,
                    "grown apprentice with free opening must become FARMER, got " + famChild.professionId());
            check(famChild.xp(Professions.FARMER.id()) == ceiling && famChild.level(Professions.FARMER.id()) == 2,
                    "grown apprentice must keep child XP & level");
            check(!st.apprentices.containsKey(famChild.getUUID()), "grown child must be removed from apprentices");
            check("council.hearthholm.grown_trade".equals(topDecreeKey(st)),
                    "expected grown_trade decree, got " + topDecreeKey(st));

            // childUnemp (SMITH apprentice) grows up with NO smithy open -> UNEMPLOYED + grown_no_place
            Families.growUp(l, st, childUnemp, SettlementService.day(l));
            check(childUnemp.profession() == Professions.UNEMPLOYED,
                    "grown apprentice with no opening must remain UNEMPLOYED");
            check(!st.apprentices.containsKey(childUnemp.getUUID()), "apprentice entry must still be removed");
            check("council.hearthholm.grown_no_place".equals(topDecreeKey(st)),
                    "expected grown_no_place decree, got " + topDecreeKey(st));
            log("S3 (3c, 5) cap & growUp ok");
        });

        // ---- 6. Retraining + timer reset when site returns + old XP preserved ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity farmerChildAdult = (SettlerEntity) l.getEntity(famChildId[0]);
            SettlerEntity lumber = spawnResident(l, st, FOREST, Professions.LUMBERJACK, 2, 10, 9, 1, 1, false, List.of(), 9);
            lumber.setXp(Professions.LUMBERJACK.id(), 45);
            lumberId[0] = lumber.getUUID();

            // Place 3rd farm so farmer opening exists cleanly
            extraFarms[1] = O.offset(-12, 0, -10);
            l.setBlock(extraFarms[1], marker(ModBlocks.FARM_MARKER, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(l, extraFarms[1], player(s));
            // Ensure free FARMER slot exists even if famChild took extraFarms[0]
            check(Council.openings(l, st).getOrDefault(Professions.FARMER.id(), 0) >= 1,
                    "expected >= 1 free FARMER opening for retraining");

            // Remove FOREST marker -> lumberjack loses workplace
            l.setBlock(FOREST, Blocks.AIR.defaultBlockState(), 3);
            SettlementService.onWorkSiteRemoved(l, FOREST, player(s).getUUID());
            Council.run(l, st);
            check(lumber.profession() == Professions.LUMBERJACK, "lumberjack must wait immediately after losing site");
        });

        sp.getServer().runCommand("time add 6000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            SettlerEntity lumber = (SettlerEntity) l.getEntity(lumberId[0]);
            check(lumber != null && lumber.profession() == Professions.LUMBERJACK,
                    "before COUNCIL_RETRAIN_WAIT_TICKS worker must remain LUMBERJACK");
            // Restore FOREST -> resets excess timer
            l.setBlock(FOREST, marker(ModBlocks.FOREST_MARKER, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(l, FOREST, player(s));
            Council.run(l, st);
            // Remove FOREST again
            l.setBlock(FOREST, Blocks.AIR.defaultBlockState(), 3);
            SettlementService.onWorkSiteRemoved(l, FOREST, player(s).getUUID());
            Council.run(l, st);
        });

        sp.getServer().runCommand("time add 7000");   // 7000 < 12000 from second removal (would be > 12000 if timer hadn't reset)
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            SettlerEntity lumber = (SettlerEntity) l.getEntity(lumberId[0]);
            check(lumber != null && lumber.profession() == Professions.LUMBERJACK,
                    "restoring site must reset wait timer so 7000 ticks after 2nd removal still keeps LUMBERJACK");
        });

        sp.getServer().runCommand("time add 6000");   // 7000 + 6000 = 13000 >= 12000
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            SettlerEntity lumber = (SettlerEntity) l.getEntity(lumberId[0]);
            check(lumber != null && lumber.profession() == Professions.FARMER,
                    "after continuous 12000+ ticks idle worker must retrain to FARMER, got " + (lumber == null ? "null" : lumber.professionId()));
            check(lumber != null && lumber.xp(Professions.LUMBERJACK.id()) == 45,
                    "retraining must preserve old LUMBERJACK XP=45, got " + (lumber == null ? -1 : lumber.xp(Professions.LUMBERJACK.id())));
            check("council.hearthholm.retrain".equals(topDecreeKey(st)),
                    "expected retrain decree, got " + topDecreeKey(st));
            log("S3 (6) retraining + timer reset + XP preserved ok");
        });

        // ---- 7. Master (lvl >= 4) & real C2S SET_PROFESSION manual protection (3 days) ----
        final UUID[] masterId = {null};
        sp.getServer().runCommand("time set 24100");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity master = spawnResident(l, st, DESK.north(), Professions.LUMBERJACK, 8, 7, 6, 7, 5, false, List.of(), 10);
            master.setXp(Professions.LUMBERJACK.id(), Balance.LEVEL_XP[3]);   // Level 4 master
            masterId[0] = master.getUUID();

            // Extra free mine so opening definitely exists
            BlockPos mine2 = O.offset(-14, 0, -4);
            l.setBlock(mine2, marker(ModBlocks.MINE_MARKER, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(l, mine2, player(s));

            SettlerEntity manualWorker = spawnResident(l, st, DESK.north(), Professions.UNEMPLOYED, 7, 7, 7, 7, 7, false, List.of(), 11);
            manualWorkerId[0] = manualWorker.getUUID();
            lookAt(player(s), l, manualWorker.getX(), manualWorker.getY() + 1.5, manualWorker.getZ() + 2.5,
                    manualWorker.getX(), manualWorker.getY() + 0.8, manualWorker.getZ());
            SettlementService.openSettler(player(s), manualWorker);
        });
        ctx.waitForScreen(SettlerScreen.class);
        ctx.clickScreenButton("profession.hearthholm.lumberjack");
        int manualC2sWait = waitFor(ctx, sp, 100, s -> {
            SettlerEntity w = (SettlerEntity) s.overworld().getEntity(manualWorkerId[0]);
            return w != null && w.profession() == Professions.LUMBERJACK
                    && town(s).stats.containsKey("s3_manual_" + manualWorkerId[0]);
        });
        check(manualC2sWait >= 0, "C2S SET_PROFESSION must set LUMBERJACK and record s3_manual_ mark");
        ctx.setScreen(() -> null);

        // Day 1 -> +13000 ticks (still day 1, diff=0 < 3) -> master & manualWorker protected
        sp.getServer().runOnServer(s -> Council.run(s.overworld(), town(s)));
        sp.getServer().runCommand("time add 13000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            SettlerEntity master = (SettlerEntity) l.getEntity(masterId[0]);
            SettlerEntity manualWorker = (SettlerEntity) l.getEntity(manualWorkerId[0]);
            check(master != null && master.profession() == Professions.LUMBERJACK,
                    "level-4 master must NEVER be retrained");
            check(manualWorker != null && manualWorker.profession() == Professions.LUMBERJACK,
                    "manual SET_PROFESSION must protect worker inside 3 days");
        });

        // Day 3 (diff = 2 < 3) -> +13000 ticks (still day 3) -> still protected!
        sp.getServer().runCommand("time set 72100");
        sp.getServer().runOnServer(s -> Council.run(s.overworld(), town(s)));
        sp.getServer().runCommand("time add 13000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            SettlerEntity manualWorker = (SettlerEntity) l.getEntity(manualWorkerId[0]);
            SettlerEntity master = (SettlerEntity) l.getEntity(masterId[0]);
            check(master != null && master.profession() == Professions.LUMBERJACK, "master still protected");
            check(manualWorker != null && manualWorker.profession() == Professions.LUMBERJACK,
                    "day-2 manual worker must still be protected (needs 3 days)");
        });

        // Day 4 (diff = 3 >= 3) -> Council.run starts wait -> +13000 ticks -> MUST retrain
        sp.getServer().runCommand("time set 96100");
        sp.getServer().runOnServer(s -> Council.run(s.overworld(), town(s)));
        sp.getServer().runCommand("time add 13000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            SettlerEntity manualWorker = (SettlerEntity) l.getEntity(manualWorkerId[0]);
            check(manualWorker != null && manualWorker.profession() != Professions.LUMBERJACK,
                    "after 3 manual days + half day excess wait, manual worker must retrain, still "
                            + (manualWorker == null ? "null" : manualWorker.professionId()));
            log("S3 (7) master protection & 3-day C2S manual shield ok");
        });

        // ---- 8 & 9. Excluded professions + PEOPLE toggle off + max 2 per session ----
        final UUID[] excludedIds = new UUID[4];
        final UUID[] disabledChildId = {null};
        final UUID[] offLumberId = {null};
        final UUID[] batchLumberIds = new UUID[3];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            // Spawn GUARD, HAULER, BUILDER, BARD without sites/tavern while openings exist
            excludedIds[0] = spawnResident(l, st, DESK.north(), Professions.GUARD, 7, 7, 7, 7, 7, false, List.of(), 12).getUUID();
            excludedIds[1] = spawnResident(l, st, DESK.north(), Professions.HAULER, 7, 7, 7, 7, 7, false, List.of(), 13).getUUID();
            excludedIds[2] = spawnResident(l, st, DESK.north(), Professions.BUILDER, 7, 7, 7, 7, 7, false, List.of(), 14).getUUID();
            excludedIds[3] = spawnResident(l, st, DESK.north(), Professions.BARD, 7, 7, 7, 7, 7, false, List.of(), 15).getUUID();
            Council.run(l, st);
        });
        sp.getServer().runCommand("time add 13000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            check(((SettlerEntity) l.getEntity(excludedIds[0])).profession() == Professions.GUARD, "GUARD must never retrain");
            check(((SettlerEntity) l.getEntity(excludedIds[1])).profession() == Professions.HAULER, "HAULER must never retrain");
            check(((SettlerEntity) l.getEntity(excludedIds[2])).profession() == Professions.BUILDER, "BUILDER must never retrain");
            check(((SettlerEntity) l.getEntity(excludedIds[3])).profession() == Professions.BARD, "BARD must never retrain");

            // Pre-populate a child apprentice before disabling PEOPLE -> when PEOPLE is OFF, growUp leaves them UNEMPLOYED
            SettlerEntity offPreChild = spawnResident(l, st, DESK.north(), Professions.UNEMPLOYED, 7, 8, 8, 7, 5, true, List.of(), 16);
            st.apprentices.put(offPreChild.getUUID(), Professions.MINER.id());

            Council.toggle(l, st, Council.Area.PEOPLE.bit);
            check(!Council.on(st, Council.Area.PEOPLE), "PEOPLE area must be toggled OFF");

            SettlerEntity offChild = spawnResident(l, st, DESK.north(), Professions.UNEMPLOYED, 7, 8, 8, 7, 5, true, List.of(), 17);
            disabledChildId[0] = offChild.getUUID();
            SettlerEntity offLumber = spawnResident(l, st, DESK.north(), Professions.LUMBERJACK, 7, 7, 7, 7, 7, false, List.of(), 18);
            offLumberId[0] = offLumber.getUUID();
            Council.run(l, st);
            check(!st.apprentices.containsKey(disabledChildId[0]), "with PEOPLE off, child must not pick trade");

            Families.growUp(l, st, offPreChild, SettlementService.day(l));
            check(offPreChild.profession() == Professions.UNEMPLOYED, "with PEOPLE off, grown apprentice must stay UNEMPLOYED");
        });
        sp.getServer().runCommand("time add 13000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            check(((SettlerEntity) l.getEntity(offLumberId[0])).profession() == Professions.LUMBERJACK,
                    "with PEOPLE off, idle worker must not retrain");

            // Turn PEOPLE back ON and clean old offLumber before batch-3 test
            SettlerEntity ol = (SettlerEntity) l.getEntity(offLumberId[0]);
            if (ol != null) { st.removeResident(ol.getUUID()); ol.discard(); }
            Council.toggle(l, st, Council.Area.PEOPLE.bit);
            check(Council.on(st, Council.Area.PEOPLE), "PEOPLE area must toggle back ON");

            // Ensure at least 3 open FARM/MINE slots cleanly
            BlockPos mine3 = O.offset(-14, 0, -8);
            BlockPos mine4 = O.offset(-14, 0, -12);
            l.setBlock(mine3, marker(ModBlocks.MINE_MARKER, Direction.SOUTH), 3);
            l.setBlock(mine4, marker(ModBlocks.MINE_MARKER, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(l, mine3, player(s));
            SettlementService.onWorkSitePlaced(l, mine4, player(s));

            for (int k = 0; k < 3; k++) {
                SettlerEntity b = spawnResident(l, st, DESK.north(), Professions.LUMBERJACK, 7, 7, 7, 7, 7, false, List.of(), 20 + k);
                batchLumberIds[k] = b.getUUID();
            }
            Council.run(l, st);
        });
        sp.getServer().runCommand("time add 13000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            int retrained = 0;
            for (UUID id : batchLumberIds) {
                SettlerEntity e = (SettlerEntity) l.getEntity(id);
                if (e != null && e.profession() != Professions.LUMBERJACK) retrained++;
            }
            check(retrained == Balance.COUNCIL_RETRAIN_PER_SESSION,
                    "single council session must retrain at most " + Balance.COUNCIL_RETRAIN_PER_SESSION + ", got " + retrained);
            check("council.hearthholm.retrain".equals(topDecreeKey(st)),
                    "latest decree must be retrain, got " + topDecreeKey(st));
            log("S3 (8-9) exclusions, PEOPLE toggle off, and cap=2/session ok");
        });

        // ---- 10. Council Tab RU Screenshot hh_s3_council.png (6 areas + retrain decree) ----
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            st.councilOff = 0;
            ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 180f, 12f, false);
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
            check(th.truncatedLabels().isEmpty(), "S3 Council tab RU truncated labels: " + th.truncatedLabels());
            long areaButtons = th.children().stream().filter(c -> c instanceof AbstractWidget w
                    && w.getMessage().getContents() instanceof TranslatableContents tc
                    && tc.getKey().equals("council.hearthholm.grid_on")).count();
            check(areaButtons == Council.Area.values().length,
                    "expected " + Council.Area.values().length + " ON area buttons, got " + areaButtons);
        });
        ctx.takeScreenshot("hh_s3_council");
        ctx.setScreen(() -> null);

        TestKit.setLang(ctx, "en_us");
        log("S3 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveS3Test failed: " + FAILS);
    }
}
