package io.github.operagtx.hearthholm.test;

import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.TheatreCurtainBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.render.SettlerTextures;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Districts;
import io.github.operagtx.hearthholm.town.theatre.TheatrePlays;
import io.github.operagtx.hearthholm.town.theatre.TheatreShow;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;

import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave B2: city districts past the top tier (goals, founding, caps, codec) and the theatre (blueprint, costume trunk as the
 * station, the show night: casting, costumes, marks, seated audience, the ten lines in order, applause, mood, renown, chronicle,
 * rotation, the 3-day period, the alarm calling it off), costume skins, the stage curtain.
 */
final class WaveB2Test {
    private static final List<String> FAILS = new ArrayList<>();
    private static final long BASE = 5L * 24000L;

    private WaveB2Test() {}

    private static void check(boolean ok, String msg) {
        if (!ok) {
            FAILS.add(msg);
            log("B2 FAIL: " + msg);
        } else {
            log("B2 ok: " + msg);
        }
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int t = 0; t < maxTicks; t += 10) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static SettlerEntity spawn(ServerLevel sl, Settlement st, int seed, Profession prof, BlockPos pos) {
        SettlerProfile profile = SettlerProfile.random(RandomSource.create(52000L + seed), false);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFood(SettlerEntity.MAX_FOOD);
        e.setHealth(e.getMaxHealth());
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        st.residents.add(new ResidentRecord(e.getUUID(), profile));
        e.setProfession(prof);
        return e;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
    }

    private static void snap(ClientGameTestContext ctx, TestSingleplayerContext sp, String name) {
        ctx.setScreen(() -> null);
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(10);
        ctx.takeScreenshot(name);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    private static String bubbleKey(SettlerEntity e) {
        Component b = e.bubble();
        return b.getContents() instanceof TranslatableContents tc ? tc.getKey() : b.getString();
    }

    private static SettlerEntity get(ServerLevel sl, UUID id) {
        return sl.getEntity(id) instanceof SettlerEntity e ? e : null;
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE B2 START");
        TestKit.setWindow(ctx, 1280, 720);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("gamerule doMobSpawning false");
        sp.getServer().runCommand("time set " + (BASE + 2000));
        ctx.waitTicks(20);

        // ============================================================== part A: districts
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            st.rescan(sl);
            st.renown = Balance.TIER_RENOWN[Balance.TIER_RENOWN.length - 1] + 1200;
            check(st.nextTier() == null, "town is at the top tier (" + st.tier().key() + ", hall " + st.hallValid() + ", wh " + st.warehouseValid() + ")");
            check(st.popCap() == Balance.TIER_POP[Balance.TIER_POP.length - 1] && st.radius() == Balance.TIER_RADIUS[Balance.TIER_RADIUS.length - 1],
                    "no district yet: cap " + st.popCap() + ", radius " + st.radius());
            TierGoals.Goals g = TierGoals.compute(st);
            check(!g.maxTier() && g.district() == 1 && g.rows().size() == 3, "goals past the top tier are those of district 1 (" + g.district() + ", rows " + g.rows().size() + ")");
            check(g.row(Districts.RENOWN) != null && g.row(Districts.RENOWN).done() && g.row(Districts.RENOWN).required() == Districts.renownFor(1),
                    "district 1 needs top-tier renown + " + Balance.DISTRICT_RENOWN_STEP);
            check(!g.allDone() && !Districts.ready(st), "not ready while the town is not full and has no spare beds");
            Districts.found(player(s), sl, st);
            check(st.districts == 0, "founding refused while not ready");

            // fill the town (record-only residents) and give it beds for the newcomers, then found district 1
            List<ResidentRecord> fake = new ArrayList<>();
            while (st.residents.size() < st.popCap()) {
                ResidentRecord r = new ResidentRecord(UUID.randomUUID(), SettlerProfile.random(RandomSource.create(800 + fake.size()), false));
                fake.add(r);
                st.residents.add(r);
            }
            List<BlockPos> beds = new ArrayList<>();
            for (int i = 0; i < st.popCap() + Balance.DISTRICT_POP; i++) beds.add(O.offset(-60 + i, 0, -60));
            st.buildings.add(new BuildingRecord(BuildingRecord.HOUSING, O.offset(-60, 0, -60), beds, List.of(), 0, 40, "", List.of(), 0));
            TierGoals.Goals g2 = TierGoals.compute(st);
            check(g2.allDone() && Districts.ready(st), "ready once full, with beds built and the renown reached");
            int chronicleBefore = st.chronicle.size();
            int capBefore = st.popCap(), radiusBefore = st.radius();
            Districts.found(player(s), sl, st);
            check(st.districts == 1, "district 1 founded");
            check(st.popCap() == capBefore + Balance.DISTRICT_POP, "cap +" + Balance.DISTRICT_POP + " (" + capBefore + " -> " + st.popCap() + ")");
            check(st.radius() == radiusBefore + Balance.DISTRICT_RADIUS, "radius +" + Balance.DISTRICT_RADIUS + " (" + radiusBefore + " -> " + st.radius() + ")");
            check(st.chronicle.size() > chronicleBefore && ChronicleEntry.KIND_DISTRICT.equals(st.chronicle.getLast().kind())
                            || st.chronicle.stream().anyMatch(e -> ChronicleEntry.KIND_DISTRICT.equals(e.kind())),
                    "district written in the chronicle");
            TierGoals.Goals g3 = TierGoals.compute(st);
            check(g3.district() == 2 && g3.row(Districts.RENOWN).required() == Districts.renownFor(2) && !g3.row(Districts.RENOWN).done(),
                    "district 2 needs more renown (" + Districts.renownFor(2) + ")");
            Districts.found(player(s), sl, st);
            check(st.districts == 1, "district 2 refused without its renown");

            int keep = Balance.POP_HARD_CAP;
            Balance.POP_HARD_CAP = st.popCap();
            check(TierGoals.compute(st).maxTier(), "server hard cap reached: no more districts offered");
            Balance.POP_HARD_CAP = keep;
            st.districts = 40;
            check(st.radius() == Balance.DISTRICT_RADIUS_MAX, "radius stops at DISTRICT_RADIUS_MAX (" + st.radius() + ")");
            check(st.popCap() == Balance.TIER_POP[Balance.TIER_POP.length - 1] + 40 * Balance.DISTRICT_POP, "the cap keeps growing past the radius ceiling (" + st.popCap() + ")");
            st.districts = 1;
            st.residents.removeAll(fake);

            st.theatreLastDay = 3;
            st.theatrePlay = 2;
            var enc = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, st).getOrThrow();
            Settlement back = Settlement.CODEC.parse(JsonOps.INSTANCE, enc).getOrThrow();
            check(back.districts == 1 && back.theatreLastDay == 3 && back.theatrePlay == 2, "codec keeps districts and the theatre schedule");
            var obj = enc.getAsJsonObject();
            obj.remove("districts");
            obj.remove("theatre_last_day");
            obj.remove("theatre_play");
            Settlement old = Settlement.CODEC.parse(JsonOps.INSTANCE, obj).getOrThrow();
            check(old.districts == 0 && old.theatreLastDay == -1 && old.theatrePlay == 0, "an old save (no B2 fields) loads with defaults");
            st.theatreLastDay = -1;
            st.theatrePlay = 0;
            st.renown = Districts.renownFor(1) + 500;
            look(player(s), DESK.getX() + 0.5, DESK.getY() + 0.2, DESK.getZ() - 1.5, DESK.getX() + 0.5, DESK.getY() + 0.5, DESK.getZ() + 0.5);
            SettlementService.openTownHall(player(s), DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.goals");
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_b2_district");
        ctx.setScreen(() -> null);

        // ============================================================== part B: the theatre
        final BlockPos[] trunk = {null};
        final Direction[] front = {Direction.NORTH};
        final UUID[] bard = {null};
        final List<UUID> audience = new ArrayList<>();
        final List<UUID> lineup = new ArrayList<>();
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            ServerPlayer pl = player(s);
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("theatre"));
            check(bp != null && BlueprintLibrary.requiredTier(Hearthholm.id("theatre")) == 3, "theatre blueprint loaded, unlocked at the town tier");
            if (bp == null) return;
            BlockPos stake = O.offset(36, 0, -2);
            AABB box = bp.worldBox(stake, Direction.SOUTH);
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX - 3, box.minY, box.minZ - 3), BlockPos.containing(box.maxX + 3, box.maxY + 2, box.maxZ + 3))) {
                if (p.getY() < O.getY()) continue;
                sl.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            }
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX - 3, O.getY() - 1, box.minZ - 3), BlockPos.containing(box.maxX + 3, O.getY() - 1, box.maxZ + 3))) {
                sl.setBlock(p, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                sl.setBlock(p.below(), Blocks.STONE.defaultBlockState(), 2);
            }
            for (var op : bp.ops(stake, Direction.SOUTH)) {
                if (op.clear()) { sl.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2); continue; }
                sl.setBlock(op.pos(), op.state(), 2);
                if (op.companionPos() != null) sl.setBlock(op.companionPos(), op.companionState(), 2);
            }
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
                if (sl.getBlockState(p).is(ModBlocks.COSTUME_TRUNK)) trunk[0] = p.immutable();
            }
            check(trunk[0] != null, "the blueprint has a costume trunk");
            if (trunk[0] == null) return;
            SettlementService.onWorkshopPlaced(sl, trunk[0], pl);
            st.rescan(sl);
            check(trunk[0].equals(TheatreShow.trunk(st)), "the theatre is recognised as a building with the trunk as its station");
            check(st.buildings.stream().anyMatch(b -> b.is(Workshop.THEATRE.role()) && b.valid()), "theatre room valid");
            front[0] = TheatreShow.front(sl, trunk[0]);
            int seats = TheatreShow.seats(sl, trunk[0]);
            check(seats >= Balance.THEATRE_SEATS_MIN && seats >= 18, "18 chairs count as seats (" + seats + ")");
            check(TheatreShow.problem(sl, st) != null, "no bard yet: no show (" + TheatreShow.problem(sl, st).getString() + ")");
            check(!ModBlocks.COSTUME_TRUNK.defaultBlockState().isPathfindable(PathComputationType.LAND), "costume trunk blocks A* (rule 5)");
            check(ModBlocks.THEATRE_CURTAIN.defaultBlockState().isPathfindable(PathComputationType.LAND), "curtain is walk-through cloth");
            // a stacked pair of curtains: only the lowest shows the fringe
            BlockPos c0 = O.offset(30, 0, 14);
            sl.setBlock(c0, ModBlocks.THEATRE_CURTAIN.defaultBlockState(), 3);
            sl.setBlock(c0.above(), ModBlocks.THEATRE_CURTAIN.defaultBlockState(), 3);
            sl.setBlock(c0, sl.getBlockState(c0).updateShape(sl, sl, c0, Direction.DOWN, c0.below(), sl.getBlockState(c0.below()), sl.getRandom()), 3);
            sl.setBlock(c0.above(), sl.getBlockState(c0.above()).updateShape(sl, sl, c0.above(), Direction.DOWN, c0, sl.getBlockState(c0), sl.getRandom()), 3);
            check(sl.getBlockState(c0).getValue(TheatreCurtainBlock.BOTTOM) && !sl.getBlockState(c0.above()).getValue(TheatreCurtainBlock.BOTTOM),
                    "curtain fringe only on the lowest block");
            sl.setBlock(c0, Blocks.AIR.defaultBlockState(), 3);
            sl.setBlock(c0.above(), Blocks.AIR.defaultBlockState(), 3);
            check(s.getRecipeManager().getRecipes().stream().anyMatch(h -> h.id().identifier().equals(Hearthholm.id("costume_trunk")))
                            && s.getRecipeManager().getRecipes().stream().anyMatch(h -> h.id().identifier().equals(Hearthholm.id("theatre_curtain"))),
                    "trunk and curtain recipes exist");

            // the cast: a bard, four residents in the hall; plus a costume line-up outside (no AI) for the screenshot
            BlockPos hall = trunk[0].relative(front[0], 6).below();
            bard[0] = spawn(sl, st, 1, Professions.BARD, trunk[0].relative(front[0], 2)).getUUID();
            for (int i = 0; i < 4; i++) {
                audience.add(spawn(sl, st, 10 + i, Professions.UNEMPLOYED, hall.relative(front[0].getClockWise(), i - 2)).getUUID());
            }
            BlockPos row = trunk[0].relative(front[0]);
            float yaw = front[0].toYRot();
            for (int i = 0; i < 4; i++) {
                SettlerEntity e = spawn(sl, st, 30 + i, Professions.UNEMPLOYED, row.relative(front[0].getClockWise(), i * 2 - 3));
                e.setNoAi(true);
                e.setYRot(yaw);
                e.setYHeadRot(yaw);
                e.setYBodyRot(yaw);
                e.setCostume(i + 1);
                lineup.add(e.getUUID());
            }
            check(TheatreShow.problem(sl, st) == null, "with a bard and the seats the theatre is ready");
            BlockPos eye = trunk[0].relative(front[0], 5);
            look(pl, eye.getX() + 0.5, eye.getY() + 0.4, eye.getZ() + 0.5, row.getX() + 0.5, row.getY() + 1.0, row.getZ() + 0.5);
        });
        ctx.waitTicks(30);
        ctx.runOnClient(mc -> {
            for (String c : SettlerTextures.COSTUMES) {
                check(mc.getResourceManager().getResource(Hearthholm.id("textures/entity/settler/profession/costume_" + c + "_wide.png")).isPresent()
                        && mc.getResourceManager().getResource(Hearthholm.id("textures/entity/settler/profession/costume_" + c + "_slim.png")).isPresent(),
                        "costume textures for " + c);
            }
            check(SettlerTextures.get(0, Professions.UNEMPLOYED_ID, 1 << 2).getPath().contains("costume_king")
                    && !SettlerTextures.get(0, Professions.UNEMPLOYED_ID, 3).getPath().contains("costume"), "the costume replaces the outfit in the composed skin");
        });
        snap(ctx, sp, "hh_b2_costumes");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            for (UUID id : lineup) {
                SettlerEntity e = get(sl, id);
                if (e != null) e.discard();
                st.residents.removeIf(r -> r.uuid.equals(id));
            }
            if (trunk[0] != null) {
                BlockPos door = trunk[0].relative(front[0], 13);
                look(player(s), door.getX() + 7.5, door.getY() + 6.0, door.getZ() + (front[0] == Direction.NORTH ? -6.5 : 7.5),
                        trunk[0].getX() + 0.5, trunk[0].getY() + 1.0, trunk[0].getZ() + 0.5);
            }
        });
        if (trunk[0] == null) { finish(); return; }
        snap(ctx, sp, "hh_b2_theatre");

        // ---- show night: announce and cast
        sp.getServer().runCommand("time set " + (BASE + 9100));
        int cast = waitFor(ctx, sp, 80, s -> TheatreShow.active(town(s)) != null);
        final UUID[] actors = {null, null};
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            TheatreShow.Show sh = TheatreShow.active(st);
            check(cast >= 0 && sh != null, "the show is announced and cast at the end of the workday");
            if (sh == null) return;
            actors[0] = sh.actorA;
            actors[1] = sh.actorB;
            check(!sh.actorA.equals(sh.actorB) && !sh.actorA.equals(bard[0]) && !sh.actorB.equals(bard[0]) && sh.bard.equals(bard[0]),
                    "two different actors, the bard narrates");
            check(sh.play == 0 && "knight_ash".equals(sh.playDef().id()), "first play of the rotation");
        });
        if (actors[0] == null) { finish(); return; }

        // ---- gathering: costumes, marks, seats
        sp.getServer().runCommand("time set " + (BASE + 11000));
        int dressed = waitFor(ctx, sp, 900, s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity a = get(sl, actors[0]), b = get(sl, actors[1]);
            if (a == null || b == null || a.costume() == 0 || b.costume() == 0) return false;
            int seated = 0;
            for (UUID id : audience) {
                SettlerEntity e = get(sl, id);
                if (e != null && e.getVehicle() instanceof SeatEntity) seated++;
            }
            return seated >= 2;
        });
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity a = get(sl, actors[0]), b = get(sl, actors[1]);
            TheatrePlays.Play play = TheatreShow.active(town(s)).playDef();
            check(dressed >= 0, "actors dressed and the audience seated (" + dressed + " ticks)");
            check(a != null && a.costume() == play.costumeA() && b != null && b.costume() == play.costumeB(), "each actor wears the role's costume");
            int seated = 0;
            for (UUID id : audience) {
                SettlerEntity e = get(sl, id);
                if (e != null && e.getVehicle() instanceof SeatEntity) seated++;
            }
            log("B2 seated=" + seated);
        });
        waitFor(ctx, sp, 400, s -> {
            ServerLevel sl = s.overworld();
            for (int r = 0; r < 3; r++) {
                SettlerEntity e = get(sl, r == 0 ? bard[0] : actors[r - 1]);
                if (e == null || e.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(TheatreShow.mark(sl, trunk[0], r))) > 2.5) return false;
            }
            return true;
        });
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            for (int r = 0; r < 3; r++) {
                SettlerEntity e = get(sl, r == 0 ? bard[0] : actors[r - 1]);
                double d = e == null ? 99 : Math.sqrt(e.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(TheatreShow.mark(sl, trunk[0], r))));
                check(d <= 1.6, "role " + r + " on the stage mark (" + String.format("%.1f", d) + " blocks)");
            }
        });

        // ---- the play: ten lines in order, each over its speaker
        int[] lineOk = {0};
        for (int i = 0; i < TheatrePlays.LINES; i++) {
            sp.getServer().runCommand("time set " + (BASE + TheatreShow.CURTAIN + (long) i * Balance.THEATRE_LINE_TICKS + 5));
            ctx.waitTicks(25);
            final int line = i;
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                TheatreShow.Show sh = TheatreShow.active(town(s));
                if (sh == null) return;
                TheatrePlays.Play play = sh.playDef();
                int role = play.roles()[line];
                SettlerEntity sp2 = get(sl, role == 0 ? sh.bard : role == 1 ? sh.actorA : sh.actorB);
                String want = "play.hearthholm." + play.id() + "." + line;
                if (sp2 != null && want.equals(bubbleKey(sp2))) lineOk[0]++;
                else log("B2 line " + line + " bubble=" + (sp2 == null ? "null" : bubbleKey(sp2)));
            });
            if (i == 4) {
                sp.getServer().runOnServer(s -> {
                    BlockPos eye = trunk[0].relative(front[0], 6);
                    look(player(s), eye.getX() + 0.5, eye.getY() + 0.2, eye.getZ() + 0.5, trunk[0].getX() + 0.5, trunk[0].getY() + 1.2, trunk[0].getZ() + 0.5);
                });
                ctx.waitTicks(5);
                snap(ctx, sp, "hh_b2_play");
            }
        }
        check(lineOk[0] == TheatrePlays.LINES, "all ten lines spoken by the right role (" + lineOk[0] + "/10)");

        // ---- applause and the end
        final int[] renownBefore = {0};
        sp.getServer().runOnServer(s -> renownBefore[0] = town(s).renown);
        sp.getServer().runCommand("time set " + (BASE + TheatreShow.CURTAIN + (long) TheatrePlays.LINES * Balance.THEATRE_LINE_TICKS + 60));
        ctx.waitTicks(45);
        sp.getServer().runOnServer(s -> {
            TheatreShow.Show sh = TheatreShow.active(town(s));
            log("B2 applause: show=" + (sh != null) + " finished=" + (sh != null && sh.finished()) + " watchers="
                    + (sh == null ? -1 : TheatreShow.watchers(s.overworld(), town(s), sh, trunk[0]).size()) + " trunk=" + TheatreShow.trunk(town(s)));
        });
        snap(ctx, sp, "hh_b2_applause");
        sp.getServer().runCommand("time set " + (BASE + TheatreShow.CURTAIN + (long) TheatrePlays.LINES * Balance.THEATRE_LINE_TICKS + 440));
        int over = waitFor(ctx, sp, 100, s -> TheatreShow.active(town(s)) != null && TheatreShow.active(town(s)).finished());
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            check(over >= 0, "the show ends after the applause");
            int moved = 0;
            for (UUID id : audience) {
                SettlerEntity e = get(sl, id);
                if (e != null && e.hasThought("theatre")) moved++;
            }
            check(moved >= 2, "spectators got the theatre mood (" + moved + "/4)");
            for (UUID id : actors) {
                SettlerEntity e = get(sl, id);
                check(e != null && e.hasThought("theatre_star") && e.costume() == 0, "actor applauded and out of costume");
            }
            check(st.renown >= renownBefore[0] + Balance.THEATRE_RENOWN, "renown +" + (st.renown - renownBefore[0]));
            check(st.chronicle.stream().anyMatch(e -> ChronicleEntry.KIND_THEATRE.equals(e.kind()) && "play.hearthholm.knight_ash.title".equals(e.detail())),
                    "the play is written in the chronicle");
            check(st.theatreLastDay == SettlementService.day(sl) && st.theatrePlay == 1, "schedule saved, next play in the rotation");
        });

        // ---- next evening: too early for another show
        sp.getServer().runCommand("time set " + (BASE + 24000 + 9100));
        ctx.waitTicks(45);
        sp.getServer().runOnServer(s -> check(TheatreShow.active(town(s)) == null, "no show the next evening (every " + Balance.THEATRE_PERIOD_DAYS + " days)"));

        // ---- the alarm calls a show off
        sp.getServer().runOnServer(s -> town(s).theatreLastDay = -1);
        sp.getServer().runCommand("time set " + (BASE + 24000 + 9300));
        int again = waitFor(ctx, sp, 80, s -> TheatreShow.active(town(s)) != null);
        sp.getServer().runCommand("time set " + (BASE + 24000 + 11000));
        waitFor(ctx, sp, 600, s -> {
            TheatreShow.Show sh = TheatreShow.active(town(s));
            SettlerEntity a = sh == null ? null : get(s.overworld(), sh.actorA);
            return a != null && a.costume() != 0;
        });
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(again >= 0 && TheatreShow.active(st) != null && TheatreShow.active(st).play == 1, "the next play is cast when its day comes");
            st.alarm = true;
        });
        ctx.waitTicks(45);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            check(TheatreShow.active(st) == null, "the alarm calls the show off");
            boolean anyCostume = false;
            for (SettlerEntity e : sl.getEntitiesOfClass(SettlerEntity.class, new AABB(trunk[0]).inflate(20))) anyCostume |= e.costume() != 0;
            check(!anyCostume, "nobody stays in costume after the show is called off");
            check(st.theatreLastDay == -1, "a cancelled show does not count as played");
            st.alarm = false;
        });
        finish();
    }

    private static void finish() {
        log("WAVE B2 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " FAIL " + FAILS));
    }
}
