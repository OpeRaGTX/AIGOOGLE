package io.github.operagtx.hearthholm.test;

import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.FestivalState;
import io.github.operagtx.hearthholm.settlement.Heating;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.threat.Defense;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.ThreatConfig;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.Festivals;
import io.github.operagtx.hearthholm.settlement.Festival;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave F1 (seasonal festivals), one run for all four festivals + alarm day:
 * announcement the day before, requirements, decorations (placed on air only, tracked, persisted through a codec round trip,
 * fully removed - the plaza region is identical to the snapshot before), residents gather (&gt;= 60 %), per festival:
 * Sowing (romance boost, farmers late), Midsummer (race, resident wins, then the player wins marks), Harvest (forced fair,
 * contest hand-in validated: too far / closed / no management rights / success), Hearth night (free heating, gifts, children),
 * alarm cancels the festival, no raid on a festival day. Screenshots {@code hh_f1_*.png}.
 */
final class WaveF1Test {
    private static final List<String> FAILS = new ArrayList<>();
    private static final String[] KEYS = {"sowing", "games", "harvest", "hearth"};
    private static final long[] DAYS = {3, 10, 17, 24};   // day 4 of spring, summer, autumn, winter (7-day seasons)
    private static final int RESIDENTS = 6;

    private static final UUID[] IDS = new UUID[RESIDENTS + 1];
    private static BlockPos desk;
    private static BlockPos stall;

    private WaveF1Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("F1 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static long clock(long day, long tod) {
        return day * 24000L + tod;
    }

    private static void setClock(TestSingleplayerContext sp, long day, long tod) {
        sp.getServer().runCommand("time set " + clock(day, tod));
    }

    private static void onServer(TestSingleplayerContext sp, java.util.function.Consumer<MinecraftServer> r) {
        sp.getServer().runOnServer(r::accept);
    }

    /** Polls the server every second until {@code cond} holds; returns the waited ticks or -1 on timeout. */
    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int waited = 0; waited <= maxTicks; waited += 20) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return waited;
            ctx.waitTicks(20);
        }
        return -1;
    }

    private static Map<BlockPos, BlockState> snapshot(ServerLevel sl, BlockPos c) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int dx = -9; dx <= 9; dx++)
            for (int dz = -9; dz <= 9; dz++)
                for (int dy = -2; dy <= 4; dy++) {
                    BlockPos p = c.offset(dx, dy, dz);
                    m.put(p, sl.getBlockState(p));
                }
        return m;
    }

    /** Number of positions whose block differs from the snapshot (doors, snow layers and the vanilla water/fire flicker are ignored). */
    private static int changed(ServerLevel sl, Map<BlockPos, BlockState> before) {
        int n = 0;
        StringBuilder sb = new StringBuilder();
        for (var e : before.entrySet()) {
            BlockState now = sl.getBlockState(e.getKey()), was = e.getValue();
            if (now == was || was.getBlock() instanceof DoorBlock || now.getBlock() instanceof DoorBlock) continue;
            if (was.is(Blocks.SNOW) || now.is(Blocks.SNOW)) continue;
            // the test forest's logs kill the grass under them over time (random tick): not ours
            BlockState above = before.get(e.getKey().above());
            if (was.is(Blocks.GRASS_BLOCK) && now.is(Blocks.DIRT) && above != null && above.is(net.minecraft.tags.BlockTags.LOGS)) continue;
            if (n++ < 6) sb.append(e.getKey().toShortString()).append(' ').append(was).append(" -> ").append(now).append("; ");
        }
        if (n > 0) log("F1 diff: " + sb);
        return n;
    }

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).is(item)) n += p.getInventory().getItem(i).getCount();
        return n;
    }

    private static SettlerEntity spawn(ServerLevel sl, Settlement st, int i, BlockPos pos, boolean child, long day) {
        SettlerProfile profile = SettlerProfile.random(RandomSource.create(4100 + i));
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        FamilyData fd = FamilyData.adult(day);
        e.setFamily(child ? fd.withStage(FamilyData.STAGE_CHILD, day) : fd);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static SettlerEntity res(ServerLevel sl, int i) {
        return sl.getEntity(IDS[i]) instanceof SettlerEntity e ? e : null;
    }

    private static void feed(ServerLevel sl) {
        for (int i = 0; i < IDS.length; i++) {
            SettlerEntity e = IDS[i] == null ? null : res(sl, i);
            if (e != null) e.setFood(SettlerEntity.MAX_FOOD);
        }
    }

    private static void placeBed(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    /** Camera: the player stands {@code dist} blocks south-west of the point, a little above, and looks at it. */
    private static void look(MinecraftServer server, BlockPos at, double dist, double up) {
        ServerLevel sl = server.overworld();
        ServerPlayer p = player(server);
        double x = at.getX() + 0.5 - dist * 0.7, z = at.getZ() + 0.5 + dist * 0.7, y = at.getY() + up;
        double dx = at.getX() + 0.5 - x, dz = at.getZ() + 0.5 - z, dy = at.getY() + 1.2 - y;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        p.teleportTo(sl, x, y, z, java.util.Set.of(), yaw, pitch, false);
    }

    /** The settlement owner is final; the test swaps it by reflection (as N4 does) to play a visitor without management rights. */
    private static void setOwner(Settlement s, UUID id) {
        try {
            var f = Settlement.class.getDeclaredField("owner");
            f.setAccessible(true);
            f.set(s, id);
        } catch (ReflectiveOperationException ex) {
            fail("owner swap failed: " + ex);
        }
    }

    private static Settlement st(MinecraftServer s) {
        return town(s);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("F1 VERIFY TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        setClock(sp, 2, 200);   // spring, day 3 of 7: the day before the Sowing day

        // ---- setup: a village with tier >= Village, 6 residents (one unemployed pair with friendly affinity), a market stall, a cottage ----
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            desk = DESK;
            s.addRenown(400 - s.renown);
            s.stats.put("tier_seen", s.tier().index() + 1);
            s.raid.nextDay = 999999L;
            s.rift.nextDay = 999999L;
            long day = SettlementService.day(sl);
            for (int i = 0; i < RESIDENTS; i++) IDS[i] = spawn(sl, s, i, O.offset(-3 - (i % 3), 0, 1 + (i / 3) * 2), false, day).getUUID();
            // a cottage with a bed (a second house for the heating check), north-west of the hall
            box(sl, -14, 0, -11, -8, 3, -6, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
            door(sl, O.offset(-11, 0, -6));
            placeBed(sl, O.offset(-12, 0, -10));
            sl.setBlock(O.offset(-10, 2, -10), Blocks.LANTERN.defaultBlockState(), 3);
            // a market stall so that the Harvest day can start a real fair
            stall = O.offset(-11, 0, -3);
            sl.setBlock(stall, ModBlocks.MARKET_STALL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            Caravan.registerMarket(sl, stall);
            s.rescan(sl);
            log("F1 setup: tier=" + s.tier().key() + " residents=" + s.residents.size() + " houses=" + Heating.validHouseCount(s)
                    + " eligible=" + Festivals.eligible(s) + " daysUntilFestival=" + Festivals.daysUntil(sl, day));
            s.square = O.offset(-8, 0, 18);   // open ground south-west of the village (the default square is a narrow street here)
            check(Festivals.eligible(s), "village must qualify for festivals (tier " + s.tier().index() + ", residents " + s.residents.size() + ")");
            check(Festivals.daysUntil(sl, day) == 1, "Sowing day is tomorrow, got " + Festivals.daysUntil(sl, day));
            // old save without the festival key loads idle
            var enc = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, s).getOrThrow().getAsJsonObject();
            enc.remove("festival");
            Settlement old = Settlement.CODEC.parse(JsonOps.INSTANCE, enc).getOrThrow();
            check(old.festival.phase == FestivalState.NONE && old.festival.decor.isEmpty() && old.festival.type.isEmpty(), "old save without 'festival' must load idle");
        });
        ctx.waitTicks(40);   // let the residents settle

        // ---- the day before: one chat line (announcement); no decorations yet; below the minimum nothing happens ----
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            Festivals.tick(sl, s);
            check(s.festival.announced == 3, "the festival must be announced one day ahead (announced=" + s.festival.announced + ")");
            check(s.festival.decor.isEmpty() && s.festival.phase == FestivalState.NONE, "nothing is decorated the day before");
        });
        setClock(sp, 3, 100);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            int min = Balance.FESTIVAL_MIN_RESIDENTS;
            Balance.FESTIVAL_MIN_RESIDENTS = RESIDENTS + 1;
            Festivals.tick(sl, s);
            check(s.festival.phase == FestivalState.NONE && s.festival.decor.isEmpty() && !Festivals.isFestivalDay(sl, s), "below the resident minimum there is no festival");
            Balance.FESTIVAL_MIN_RESIDENTS = min;
            // Sowing boost is on for this day: couples with affinity 55 start courting (threshold 70 - 20)
            SettlerEntity a = res(sl, 0), b = res(sl, 1);
            check(Festivals.sowingBoost(sl, s), "Sowing day: the romance boost must be on");
            a.addAffinity(b.getUUID(), 55 - a.affinity(b.getUUID()));
            b.addAffinity(a.getUUID(), 55 - b.affinity(a.getUUID()));
            Families.tickRomanceAndWeddings(sl, s);
            check(a.family().courting() != null || a.family().partner() != null, "Sowing day: affinity 55 must be enough to start courting");
            // the same couple on an ordinary day (day 2 of the season)
            a.setFamily(FamilyData.adult(0));
            b.setFamily(FamilyData.adult(0));
        });
        setClock(sp, 4, 100);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            SettlerEntity a = res(sl, 0), b = res(sl, 1);
            check(!Festivals.sowingBoost(sl, s), "an ordinary day has no romance boost");
            a.addAffinity(b.getUUID(), 55 - a.affinity(b.getUUID()));
            b.addAffinity(a.getUUID(), 55 - b.affinity(a.getUUID()));
            Families.tickRomanceAndWeddings(sl, s);
            check(a.family().courting() == null && a.family().partner() == null, "ordinary day: affinity 55 is not enough to start courting");
            a.setFamily(FamilyData.adult(0));
            b.setFamily(FamilyData.adult(0));
        });

        for (int i = 0; i < 4; i++) festival(ctx, sp, i);
        alarmDay(ctx, sp);

        TestKit.setLang(ctx, "en_us");
        log("F1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveF1Test failed: " + FAILS);
    }

    /** One festival from the morning prep to the cleaned-up evening. */
    private static void festival(ClientGameTestContext ctx, TestSingleplayerContext sp, int idx) {
        String key = KEYS[idx];
        long day = DAYS[idx];
        String tag = "F1[" + key + "] ";
        Object[] box = new Object[2];   // 0: plaza, 1: snapshot
        int[] renown0 = new int[1];

        if (idx == 2) {   // Harvest: the season snapshot of the farmers' output is taken on day 1 of autumn
            setClock(sp, 14, 100);
            onServer(sp, server -> {
                Settlement s = st(server);
                Festivals.tick(server.overworld(), s);
                s.count("crops", 160);   // 160 crops harvested by the residents during the season
            });
        }
        setClock(sp, day - 1, 3000);   // the day before: the square as it is, the snapshot of the blocks
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            if (idx == 3) {   // Hearth night: a child, and the heating check on the festival day itself
                spawn(sl, s, 6, O.offset(-3, 0, 6), true, SettlementService.day(sl));
                IDS[RESIDENTS] = s.residents.getLast().uuid;
                s.stats.put(Heating.BUFFER, 0);
            }
            feed(sl);
            BlockPos sq = Festival.square(sl, s);
            box[0] = sq;
            box[1] = snapshot(sl, sq);
            renown0[0] = s.renown;
        });
        setClock(sp, day, 100);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            BlockPos sq = (BlockPos) box[0];
            @SuppressWarnings("unchecked") Map<BlockPos, BlockState> before = (Map<BlockPos, BlockState>) box[1];
            check(Festivals.isFestivalDay(sl, s) && Festivals.typeOn(day).key.equals(key), tag + "calendar: day " + day + " must be the " + key + " festival");
            Festivals.tick(sl, s);
            FestivalState f = s.festival;
            check(f.phase == FestivalState.PREP && key.equals(f.type), tag + "morning prep must start (phase=" + f.phase + " type=" + f.type + ")");
            int n = f.decor.size();
            check(n >= 6 && n <= Balance.FESTIVAL_DECOR_CAP, tag + "decorations 6.." + Balance.FESTIVAL_DECOR_CAP + ", got " + n);
            for (FestivalState.Deco d : f.decor) check(before.get(d.pos()) != null && before.get(d.pos()).isAir() || !before.containsKey(d.pos()), tag + "decoration over a block at " + d.pos());
            if (idx == 1) check(f.bellPos != null && sl.getBlockState(f.bellPos).is(Blocks.BELL), tag + "the festival bell must stand");
            if (idx == 3) {
                boolean fire = false;
                for (FestivalState.Deco d : f.decor) if (d.block().equals("minecraft:campfire") && sl.getBlockState(d.pos()).is(Blocks.CAMPFIRE)) fire = true;
                check(fire, tag + "the Hearth night bonfire must burn");
                // heating is free on the Hearth night
                int houses = Heating.validHouseCount(s);
                int fuel0 = Heating.warehouseFuel(Heating.fuelStorage(sl, s)) + s.stats.getOrDefault(Heating.BUFFER, 0);
                check(houses >= 1 && fuel0 > 0, tag + "need houses (" + houses + ") and fuel (" + fuel0 + ") for the heating check");
                var r = Heating.runDailyHeating(sl, s);
                int fuel1 = Heating.warehouseFuel(Heating.fuelStorage(sl, s)) + s.stats.getOrDefault(Heating.BUFFER, 0);
                check(r.heated() == r.houses() && r.deficitUnits() == 0 && fuel1 == fuel0,
                        tag + "heating must be free: houses=" + r.houses() + " heated=" + r.heated() + " fuel " + fuel0 + "->" + fuel1);
                log(tag + "heating waived: houses=" + r.houses() + " heated=" + r.heated() + " fuel " + fuel0 + "->" + fuel1);
            }
            if (idx == 2) {
                check(s.fair.active && s.civic.caravanHere(sl.getGameTime()), tag + "the Harvest fair must force the market fair (fair=" + s.fair.active + ")");
            }
            // persistence: encode, decode, continue with the decoded state (as after a restart)
            var enc = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, s).getOrThrow().getAsJsonObject();
            Settlement rt = Settlement.CODEC.parse(JsonOps.INSTANCE, enc).getOrThrow();
            check(rt.festival.decor.size() == n && rt.festival.phase == FestivalState.PREP && key.equals(rt.festival.type)
                    && java.util.Objects.equals(rt.festival.bellPos, f.bellPos), tag + "the festival state must survive a save round trip");
            s.festival = rt.festival;
            log(tag + "prep: decorations=" + n + " plaza=" + sq.toShortString());
        });

        // noon: the residents gather
        setClock(sp, day, 6100);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            // everybody is far away (25+ blocks from the square) when the festival opens: the gathering is real walking
            for (int i = 0; i < IDS.length; i++) {
                SettlerEntity e = IDS[i] == null ? null : res(sl, i);
                if (e != null) e.teleportTo(O.getX() - 6 + i, O.getY(), O.getZ() - 3);
            }
            check(Festivals.gatheredPercent(sl, st(server)) == 0, tag + "the residents must start far from the square (20+ blocks)");
            feed(sl);
            Festivals.tick(server.overworld(), st(server));
            check(st(server).festival.phase == FestivalState.ACTIVE, tag + "noon: phase must be ACTIVE");
        });
        int gathered = waitFor(ctx, sp, 1800, server -> {
            feed(server.overworld());
            return Festivals.gatheredPercent(server.overworld(), st(server)) >= 60;
        });
        check(gathered >= 0, tag + "at least 60% of the residents must gather at the square within 90 s");
        log(tag + "gathered >= 60% after " + gathered + " ticks");
        ctx.waitTicks(130);   // the title fades, the picture shows the square
        onServer(sp, server -> {
            Settlement s = st(server);
            log(tag + "attended=" + s.festival.attended + " gathered=" + Festivals.gatheredPercent(server.overworld(), s) + "%");
            look(server, (BlockPos) box[0], 8.5, 3.5);
        });
        if (idx != 3) {
            ctx.waitTicks(15);
            ctx.takeScreenshot("hh_f1_" + key);
        }

        switch (idx) {
            case 0 -> sowing(ctx, sp);
            case 1 -> games(ctx, sp);
            case 2 -> harvest(ctx, sp, box);
            default -> hearth(ctx, sp, box);
        }

        // dusk: the feast
        setClock(sp, day, 12100);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            feed(sl);
            Festivals.tick(sl, s);
            check(s.festival.phase == FestivalState.FEAST, tag + "dusk: phase must be FEAST");
            int guests = 0;
            for (int i = 0; i < RESIDENTS; i++) if (res(sl, i).hasThought("festival_feast")) guests++;
            check(guests >= 3, tag + "the feast thought must reach the guests (" + guests + ")");
            if (idx == 0) s.raid.nextDay = day;   // a raid is due today, but it must not start on a festival day
        });
        if (idx == 0) {
            setClock(sp, day, 12500);
            onServer(sp, server -> {
                ServerLevel sl = server.overworld();
                Settlement s = st(server);
                if (ThreatConfig.raids) {
                    Threats.tick(sl, s);
                    check(s.raid.phase == RaidState.NONE, tag + "a raid must never start on a festival day");
                    log(tag + "raid due today but not started: phase=" + s.raid.phase);
                } else log(tag + "raids disabled in the config: raid check skipped");
                s.raid.nextDay = 999999L;
            });
        }

        // the end: rewards, decorations gone
        setClock(sp, day, 14600);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            @SuppressWarnings("unchecked") Map<BlockPos, BlockState> before = (Map<BlockPos, BlockState>) box[1];
            int chron0 = s.chronicle.size();
            int renownBefore = s.renown;
            Festivals.tick(sl, s);
            check(s.festival.phase == FestivalState.DONE, tag + "end: phase must be DONE (" + s.festival.phase + ")");
            check(s.festival.decor.isEmpty(), tag + "all decorations must be removed from the state");
            int diff = changed(sl, before);
            check(diff == 0, tag + "the square must look exactly as before the festival (" + diff + " blocks differ)");
            int expect = Balance.FESTIVAL_RENOWN + (idx == 2 ? Math.min(Balance.FESTIVAL_FARM_RENOWN_CAP, 160 / Balance.FESTIVAL_FARM_POINTS_PER_RENOWN) : 0);
            check(s.renown - renownBefore == expect, tag + "renown +" + expect + " expected at the end, got +" + (s.renown - renownBefore));
            check(s.chronicle.size() > chron0 && ChronicleEntry.KIND_FESTIVAL.equals(s.chronicle.getFirst().kind()), tag + "a chronicle entry is required");
            int happy = 0;
            for (int i = 0; i < RESIDENTS; i++) if (res(sl, i).hasThought("festival_" + key)) happy++;
            check(happy * 100 >= RESIDENTS * 60, tag + "the festival thought for the attendees (" + happy + "/" + RESIDENTS + ")");
            log(tag + "end: renown +" + (s.renown - renownBefore) + " attended=" + s.festival.attended + " thoughts=" + happy + "/" + RESIDENTS + " changedBlocks=" + diff);
            if (idx == 1) {   // the contest is closed outside of the Harvest fair
                ServerPlayer p = player(server);
                p.getInventory().add(new ItemStack(Items.WHEAT, 5));
                int code = Festivals.handIn(p, sl, s, desk);
                check(code == Festivals.HI_CLOSED && count(p, Items.WHEAT) >= 5, tag + "hand-in outside the Harvest fair must be refused and take nothing");
                p.getInventory().clearContent();
            }
        });
        // next calendar day: the state closes quietly
        setClock(sp, day + 1, 200);
        onServer(sp, server -> {
            Settlement s = st(server);
            Festivals.tick(server.overworld(), s);
            check(s.festival.phase == FestivalState.NONE && s.festival.decor.isEmpty(), tag + "next day: the state is idle again");
            if (idx == 2) Caravan.depart(server.overworld(), s);
        });
    }

    private static void sowing(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            SettlerEntity farmer = res(sl, 5);
            var prev = farmer.profession();
            farmer.setProfession(Professions.FARMER);
            check(!Festivals.attending(sl, s, farmer), "F1[sowing] the farmers sow first: not at the square at noon");
            farmer.setProfession(prev);
            check(Festivals.attending(sl, s, farmer), "F1[sowing] everybody else attends at noon");
            SettlerEntity a = res(sl, 2), b = res(sl, 3);
            a.addAffinity(b.getUUID(), 55 - a.affinity(b.getUUID()));
            b.addAffinity(a.getUUID(), 55 - b.affinity(a.getUUID()));
            Families.tickRomanceAndWeddings(sl, s);
            check(a.family().courting() != null || a.family().partner() != null, "F1[sowing] a couple with affinity 55 starts courting on Sowing day");
        });
    }

    private static void games(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        // a resident wins the first race (nobody touches the bell)
        int started = waitFor(ctx, sp, 600, server -> st(server).festival.raceStart >= 0);
        check(started >= 0, "F1[games] the race must start once the residents are gathered");
        ctx.waitTicks(25);
        onServer(sp, server -> look(server, st(server).festival.bellPos, 9.0, 3.5));
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_f1_games_race");
        int ended = waitFor(ctx, sp, 1200, server -> st(server).festival.raceEnd >= 0);
        check(ended >= 0, "F1[games] the race must end (a resident reaches the bell or the time is up)");
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            FestivalState f = s.festival;
            check(f.raceWinner != null && Festivals.resident(sl, f.raceWinner) != null, "F1[games] a resident must win the race");
            if (f.raceWinner != null && Festivals.resident(sl, f.raceWinner) != null) {
                check(Festivals.resident(sl, f.raceWinner).hasThought("festival_champion"), "F1[games] the winner gets the champion thought");
            }
            log("F1[games] race: started after " + started + " ticks, ended after " + ended + " ticks, winner is a resident: " + (f.raceWinner != null));
            // second race: the player touches the bell first
            f.raceStart = -1L;
            f.raceEnd = -1L;
            f.raceWinner = null;
        });
        setClock(sp, DAYS[1], 8100);   // the race start time has come
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            ServerPlayer p = player(server);
            Festivals.tick(sl, s);
            check(s.festival.raceRunning(), "F1[games] second race must start");
            BlockPos bell = s.festival.bellPos;
            p.teleportTo(sl, bell.getX() + 0.5, bell.getY(), bell.getZ() + 1.5, java.util.Set.of(), 180f, 10f, false);
            p.getInventory().clearContent();
            int renown0 = s.renown;
            boolean touched = Festivals.onBellTouched(sl, p, bell);
            int marks = count(p, ModItems.HEARTH_MARK);
            check(touched && p.getUUID().equals(s.festival.raceWinner), "F1[games] the player touching the bell first wins");
            check(marks == Balance.FESTIVAL_RACE_MARKS, "F1[games] the race prize is " + Balance.FESTIVAL_RACE_MARKS + " marks, got " + marks);
            check(s.renown - renown0 == Balance.FESTIVAL_RACE_RENOWN, "F1[games] the race prize includes renown");
            Festivals.onBellTouched(sl, p, bell);
            check(count(p, ModItems.HEARTH_MARK) == marks, "F1[games] a second touch pays nothing");
            log("F1[games] the player won the race: marks=" + marks);
            p.getInventory().clearContent();
        });
    }

    private static void harvest(ClientGameTestContext ctx, TestSingleplayerContext sp, Object[] box) {
        // Overview with the festival line and the hand-in button
        onServer(sp, server -> {
            ServerPlayer p = player(server);
            p.teleportTo(server.overworld(), desk.getX() + 0.5, desk.getY(), desk.getZ() - 1.5, java.util.Set.of(), 0f, 10f, false);
            SettlementService.openTownHall(p, desk);
        });
        ctx.waitTicks(25);
        ctx.getInput().setCursorPos(6, 6);   // no tooltip over the buttons
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_f1_overview");
        ctx.setScreen(() -> null);
        ctx.waitTicks(5);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            ServerPlayer p = player(server);
            check(Festivals.contestOpen(sl, s), "F1[harvest] the contest must be open");
            // 1. too far: nothing is taken
            p.teleportTo(sl, desk.getX() + 0.5 + 20, desk.getY(), desk.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.WHEAT, 64));
            p.getInventory().add(new ItemStack(Items.CARROT, 32));
            p.getInventory().add(new ItemStack(Items.POTATO, 16));
            p.getInventory().add(new ItemStack(Items.COBBLESTONE, 10));
            int code = Festivals.handIn(p, sl, s, desk);
            check(code == Festivals.HI_TOO_FAR && count(p, Items.WHEAT) == 64, "F1[harvest] too far from the desk: refused, nothing taken (code " + code + ")");
            // 2. nothing to hand in
            ServerPlayer p2 = p;
            p2.teleportTo(sl, desk.getX() + 0.5, desk.getY(), desk.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
            ItemStack keep = p.getInventory().getItem(3).copy();
            // 3. success through the real C2S entry as a player WITHOUT management rights
            UUID owner = s.owner;
            setOwner(s, UUID.randomUUID());
            p.setGameMode(GameType.SURVIVAL);
            check(!SettlementService.canManage(p, s), "F1[harvest] test player must have no management rights");
            int marks0 = count(p, ModItems.HEARTH_MARK), renown0 = s.renown;
            int whWheat0 = Storage.count(Storage.resolve(sl, s.storagePositions()), x -> x.is(Items.WHEAT));
            SettlementService.handleTownHall(p, new Payloads.TownHallAction(desk, Payloads.TownHallAction.FEST_HANDIN, 0, ""));
            int points = 64 + 32 + 16 + 3 * Balance.FESTIVAL_CONTEST_VARIETY_POINTS;
            int expMarks = points / Balance.FESTIVAL_CONTEST_POINTS_PER_MARK;
            int expRenown = Math.min(Balance.FESTIVAL_CONTEST_RENOWN_CAP, points / Balance.FESTIVAL_CONTEST_POINTS_PER_RENOWN);
            int whWheat1 = Storage.count(Storage.resolve(sl, s.storagePositions()), x -> x.is(Items.WHEAT));
            check(count(p, ModItems.HEARTH_MARK) - marks0 == expMarks, "F1[harvest] marks: expected +" + expMarks + ", got +" + (count(p, ModItems.HEARTH_MARK) - marks0));
            check(s.renown - renown0 == expRenown, "F1[harvest] renown: expected +" + expRenown + ", got +" + (s.renown - renown0));
            check(count(p, Items.WHEAT) + (whWheat1 - whWheat0) == 64 && count(p, Items.WHEAT) < 64, "F1[harvest] the wheat moves from the player to the warehouse");
            check(count(p, Items.CARROT) == 0 && count(p, Items.COBBLESTONE) == 10, "F1[harvest] only crops are taken");
            check(s.festival.contestPoints == points && s.festival.contestKinds.size() == 3, "F1[harvest] contest points/kinds recorded (" + s.festival.contestPoints + "/" + s.festival.contestKinds.size() + ")");
            // 4. a second hand-in with nothing left
            int code2 = Festivals.handIn(p, sl, s, desk);
            check(code2 == Festivals.HI_NOTHING, "F1[harvest] nothing left to hand in");
            // 5. repeat hand-in of already-submitted kind earns only count points, NOT repeat variety bonus
            p.getInventory().add(new ItemStack(Items.WHEAT, 1));
            int codeRepeat = Festivals.handIn(p, sl, s, desk);
            check(codeRepeat == Festivals.HI_OK && s.festival.contestPoints == points + 1 && s.festival.contestKinds.size() == 3,
                    "F1[harvest] repeat crop kind must not re-award variety bonus (points=" + s.festival.contestPoints + " kinds=" + s.festival.contestKinds.size() + ")");
            // 6. full warehouse overflow rejects cleanly without consuming crops or awarding dupe points/marks
            List<Container> wh = Storage.resolve(sl, s.storagePositions());
            List<List<ItemStack>> savedWh = new ArrayList<>();
            for (Container c : wh) {
                List<ItemStack> snap = new ArrayList<>(c.getContainerSize());
                for (int slot = 0; slot < c.getContainerSize(); slot++) {
                    snap.add(c.getItem(slot).copy());
                    c.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
                }
                savedWh.add(snap);
            }
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.WHEAT, 16));
            int marksFull0 = count(p, ModItems.HEARTH_MARK);
            int renownFull0 = s.renown;
            int ptsFull0 = s.festival.contestPoints;
            int codeFull = Festivals.handIn(p, sl, s, desk);
            check(codeFull == Festivals.HI_NOTHING && count(p, Items.WHEAT) == 16
                            && count(p, ModItems.HEARTH_MARK) == marksFull0 && s.renown == renownFull0
                            && s.festival.contestPoints == ptsFull0,
                    "F1[harvest] full warehouse must keep all 16 wheat and award 0 points/marks (code=" + codeFull + ")");
            for (int ci = 0; ci < wh.size(); ci++) {
                Container c = wh.get(ci);
                List<ItemStack> snap = savedWh.get(ci);
                for (int slot = 0; slot < c.getContainerSize(); slot++) {
                    c.setItem(slot, snap.get(slot));
                }
            }
            setOwner(s, owner);
            p.setGameMode(GameType.CREATIVE);
            p.getInventory().clearContent();
            log("F1[harvest] contest: points=" + points + " marks=" + expMarks + " renown=" + expRenown + " fair=" + s.fair.active);
        });
    }

    private static void hearth(ClientGameTestContext ctx, TestSingleplayerContext sp, Object[] box) {
        // dusk glow around the bonfire for the picture
        setClock(sp, DAYS[3], 11700);
        ctx.waitTicks(60);
        onServer(sp, server -> look(server, (BlockPos) box[0], 7.5, 3.0));
        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_f1_hearth");
        setClock(sp, DAYS[3], 12100);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            feed(sl);
            Festivals.tick(sl, s);
            int gifts = s.stats.getOrDefault("hearth_gifts", 0);
            int received = 0;
            for (int i = 0; i < RESIDENTS; i++) if (res(sl, i).hasThought("gift_received")) received++;
            check(received >= 3, "F1[hearth] gifts: the residents receive presents (" + received + ")");
            check(gifts >= 1, "F1[hearth] real gift items change hands when the warehouse has food (" + gifts + ")");
            check(res(sl, RESIDENTS).hasThought("hearth_child"), "F1[hearth] the child gets the extra thought");
            log("F1[hearth] gifts: items=" + gifts + " received=" + received + " child thought=" + res(sl, RESIDENTS).hasThought("hearth_child"));
        });
        // control: the same heating pass on an ordinary winter day (festival rules off) burns fuel
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            int min = Balance.FESTIVAL_MIN_RESIDENTS;
            Balance.FESTIVAL_MIN_RESIDENTS = 99;
            s.stats.put(Heating.BUFFER, 0);
            int fuel0 = Heating.warehouseFuel(Heating.fuelStorage(sl, s));
            check(!Festivals.heatingWaived(sl, s), "F1[hearth] without the festival the heating is not waived");
            var r = Heating.runDailyHeating(sl, s);
            int fuel1 = Heating.warehouseFuel(Heating.fuelStorage(sl, s)) + s.stats.getOrDefault(Heating.BUFFER, 0);
            Balance.FESTIVAL_MIN_RESIDENTS = min;
            check(fuel1 < fuel0, "F1[hearth] control: an ordinary winter day burns fuel (" + fuel0 + "->" + fuel1 + ", heated " + r.heated() + "/" + r.houses() + ")");
            log("F1[hearth] control: ordinary day burns fuel " + fuel0 + "->" + fuel1);
        });
    }

    /** Day 4 of the second spring: the alarm cancels the festival, the decorations vanish, the residents leave the square. */
    private static void alarmDay(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        long day = 31;   // 28 + 3
        setClock(sp, day, 100);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            feed(sl);
            Festivals.tick(sl, s);
            check(s.festival.phase == FestivalState.PREP && !s.festival.decor.isEmpty(), "F1[alarm] second spring: the festival starts again (phase " + s.festival.phase + ")");
        });
        setClock(sp, day, 6100);
        onServer(sp, server -> Festivals.tick(server.overworld(), st(server)));
        int g = waitFor(ctx, sp, 1200, server -> Festivals.gatheredPercent(server.overworld(), st(server)) >= 50);
        check(g >= 0, "F1[alarm] residents gather before the alarm");
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            Defense.setAlarm(sl, s, true, null);
            Festivals.tick(sl, s);
            check(s.festival.phase == FestivalState.CANCELLED, "F1[alarm] the alarm must cancel the festival (phase " + s.festival.phase + ")");
            check(s.festival.decor.isEmpty(), "F1[alarm] the decorations must vanish at once");
            check(!Festivals.attending(sl, s, res(sl, 0)), "F1[alarm] nobody attends a cancelled festival");
        });
        ctx.waitTicks(80);
        onServer(sp, server -> {
            ServerLevel sl = server.overworld();
            Settlement s = st(server);
            int still = 0;
            for (int i = 0; i < RESIDENTS; i++) if ("SeasonFestivalActivity".equals(res(sl, i).brain().currentActivity())) still++;
            check(still == 0, "F1[alarm] no resident may keep celebrating during the alarm (" + still + ")");
            Defense.setAlarm(sl, s, false, null);
            s.stats.remove("auto_alarm");
        });
        setClock(sp, day + 1, 200);
        onServer(sp, server -> {
            Festivals.tick(server.overworld(), st(server));
            check(st(server).festival.phase == FestivalState.NONE, "F1[alarm] the next day starts clean");
        });
    }
}
