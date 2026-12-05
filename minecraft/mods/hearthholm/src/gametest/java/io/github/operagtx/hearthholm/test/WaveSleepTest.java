package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.world.Seasons;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Sleeping towns (HH_FAST_SLEEP): a friend's town (its founder is a real player of this world, now offline) sleeps:
 * its residents stand still, take no damage and do not get hungry, a running raid is called off and the raider
 * vanishes, its fields do not grow, its days are not counted; the test player's own town stays awake, a town with a
 * made-up owner never sleeps. When the friend comes back (here: as co-owner), ages move on by the slept days.
 */
final class WaveSleepTest {
    private final List<String> failures = new ArrayList<>();

    private void check(boolean ok, String label) {
        if (!ok) { failures.add(label); log("SLEEP FAIL " + label); }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        new WaveSleepTest().exercise(ctx, sp);
    }

    private void exercise(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        UUID friend = UUID.randomUUID();
        UUID[] ids = new UUID[4];   // town, resident, raider, stranger town
        long[] born = new long[1];
        float[] food = new float[1];
        Path[] file = new Path[1];
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            try {
                file[0] = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(friend + ".dat");
                Files.createDirectories(file[0].getParent());
                Files.write(file[0], new byte[0]);   // the friend has played in this world
            } catch (java.io.IOException ex) { check(false, "player data file: " + ex); }
            BlockPos c0 = O.offset(-30, 0, -30);   // close enough to stay loaded
            BlockPos center = new BlockPos(c0.getX(), l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c0.getX(), c0.getZ()), c0.getZ());
            Settlement town = SettlementManager.get(server).create(friend, "Friend", l.dimension(), center);
            ids[0] = town.id;
            Settlement stranger = SettlementManager.get(server).create(UUID.randomUUID(), "Stranger", l.dimension(), O.offset(-140, 0, 0));
            ids[3] = stranger.id;
            long day = SettlementService.day(l);
            SettlerProfile profile = new SettlerProfile(3, true, Appearance.PRESETS.get(3).pack(), List.of(6, 5, 6, 5, 7),
                    List.of(Hearthholm.id("hardworking")), false, -1);
            SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
            e.setup(profile, town.id);
            e.markArrived();
            e.setFamily(FamilyData.adult(day));   // a real day stamp (negative ones mean "not set")
            e.setFood(10f);
            e.snapTo(center.getX() + 2.5, center.getY(), center.getZ() + 0.5, 0f, 0f);
            l.addFreshEntity(e);
            ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
            rec.family = e.family();
            town.residents.add(rec);
            ids[1] = e.getUUID();
            born[0] = e.family().bornDay();
            var raider = ModEntities.ASH_RAIDER.create(l, EntitySpawnReason.COMMAND);
            raider.snapTo(center.getX() + 8.5, center.getY(), center.getZ() + 0.5, 0f, 0f);
            raider.joinRaid(town.id, center);
            l.addFreshEntity(raider);
            ids[2] = raider.getUUID();
            town.raid.phase = RaidState.ACTIVE;
            town.raid.raiders.add(raider.getUUID());
            Dormancy.tick(server);
            check(Dormancy.asleep(town), "the friend's town sleeps while the friend is offline");
            check(!Dormancy.asleep(town(server)), "the player's own town stays awake");
            check(!Dormancy.asleep(stranger), "a town with a made-up owner never sleeps");
            check(town.raid.phase == RaidState.NONE && l.getEntity(ids[2]) == null, "the raid is called off and the raider vanishes");
            check(Seasons.cropGrowthPercent(l, center.offset(3, 0, 3)) == 0, "the sleeping town's fields do not grow");
            check(!e.hurtServer(l, l.damageSources().generic(), 10f) && e.getHealth() == e.getMaxHealth(), "a sleeping resident takes no damage");
            food[0] = e.food();
            e.getNavigation().moveTo(center.getX() + 12.5, center.getY(), center.getZ() + 0.5, 1.0);
        });
        ctx.waitTicks(60);
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            Settlement town = SettlementManager.get(server).byId(ids[0]);
            SettlerEntity e = (SettlerEntity) l.getEntity(ids[1]);
            log("SLEEP resident " + (e == null ? "missing" : e.position() + " food " + e.food() + " immobile-frozen " + Dormancy.frozen(e)));
            check(e != null && Math.abs(e.getX() - (town.center.getX() + 2.5)) < 0.3, "a sleeping resident stands still");
            check(e != null && e.food() == food[0], "a sleeping resident does not get hungry");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time add 48000");   // two days pass
        });
        ctx.waitTicks(5);
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            Settlement town = SettlementManager.get(server).byId(ids[0]);
            var p = player(server);
            town.civic.coOwners.add(new Civic.CoOwner(p.getUUID(), p.getScoreboardName()));   // the friend is back
            Dormancy.tick(server);
            check(!Dormancy.asleep(town), "the town wakes when a manager is online");
            SettlerEntity e = (SettlerEntity) l.getEntity(ids[1]);
            check(town.stats.getOrDefault("slept_days", 0) == 2, "two slept days counted, got " + town.stats.getOrDefault("slept_days", 0));
            log("SLEEP born " + born[0] + " -> entity " + (e == null ? "?" : e.family().bornDay()) + " record " + town.resident(ids[1]).family.bornDay()
                    + " stage " + (e == null ? "?" : e.family().stage() + "/" + e.family().stageSinceDay()) + " seen " + (e == null ? "?" : e.townSleptSeen()));
            check(e != null && e.family().bornDay() == born[0] + 2 && town.resident(ids[1]).family.bornDay() == born[0] + 2,
                    "ages move on by the slept days (entity and record)");
            check(e != null && e.hurtServer(l, l.damageSources().generic(), 2f), "an awake resident can be hurt again");
            // tidy up: the extra towns and their resident
            if (e != null) e.discard();
            SettlementManager.get(server).remove(ids[0]);
            SettlementManager.get(server).remove(ids[3]);
            try { Files.deleteIfExists(file[0]); } catch (java.io.IOException ignored) {}
            Dormancy.reset();
        });
        log("SLEEP RESULT: fails=" + failures.size() + " " + failures);
        if (!failures.isEmpty()) throw new AssertionError(failures);
    }
}
