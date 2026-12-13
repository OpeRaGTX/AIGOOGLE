package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.entity.ashborn.AshChieftainEntity;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.registry.*;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.auction.*;
import io.github.operagtx.hearthholm.town.kingdom.*;
import io.github.operagtx.hearthholm.town.war.War;
import io.github.operagtx.hearthholm.test.harness.*;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.*;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** EVT2: the Great Rift - spot, boss, no PvP or war, waves on the nearest towns, rewards by contribution, ash on failure. */
final class WaveEVT2Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("EVT2 FAIL " + msg);
        log("EVT2 ok " + msg);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final BlockPos[] core = new BlockPos[1];
        sp.getServer().runOnServer(s -> topUp(s, 3));
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            var level = s.overworld();
            var town = KingdomSeason.home(s, p.getUUID());
            check(town != null && !town.residents.isEmpty(), "home town with residents");
            var banker = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Banker"));
            var market = new Auction(s);
            for (int i = 0; i < 20; i++) {
                banker.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64));
                check(market.deposit(banker, 64), "banker deposit " + i);
            }
            check(StateTreasury.collect(s, banker.getUUID(), 1200, "deposit"), "fund the pool");

            var rift = GreatRift.get(s);
            check(rift.open(s), "rift opens");
            var pos = rift.pos();
            core[0] = pos;
            check(rift.state() == GreatRift.ACTIVE && GreatRift.active(s) && pos != null, "rift active");
            double d = Math.sqrt(pos.distSqr(town.center));
            check(d >= ServerConfig.riftMinDistance - 1 && d <= ServerConfig.riftMaxDistance + 1, "spot distance " + (int) d);
            check(level.getBlockState(pos).is(ModBlocks.RIFT_CORE), "core placed");
            var bosses = level.getEntitiesOfClass(AshChieftainEntity.class, new AABB(pos).inflate(12));
            check(bosses.size() == 1 && bosses.getFirst().getMaxHealth() == 75f * Math.max(1, Math.min(8, s.getPlayerCount())),
                    "boss with scaled health");
            check(!rift.open(s), "second open refused");

            var foe = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Foe"));
            var pvp = level.damageSources().playerAttack(foe);
            var gm = p.gameMode();
            p.setGameMode(GameType.SURVIVAL);
            p.setHealth(20f);
            p.setInvulnerableTime(0);
            p.hurtServer(level, pvp, 4f);
            check(p.getHealth() == 20f, "no PvP while open");
            p.setInvulnerableTime(0);
            p.hurtServer(level, level.damageSources().generic(), 1f);
            check(p.getHealth() < 20f, "other damage allowed");
            p.setHealth(20f);
            p.setGameMode(gm);
            var rival = SettlementManager.get(s).create(foe.getUUID(), "Rival", level.dimension(), O.offset(140, 0, 0));
            check("rift".equals(War.blockReason(s, town, rival.id, false)), "war blocked by the rift");
        });
        ctx.waitTicks(260);   // first wave after 200 ticks
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            var level = s.overworld();
            var town = KingdomSeason.home(s, p.getUUID());
            var rift = GreatRift.get(s);
            check(town.raid.phase != RaidState.NONE, "wave raids the nearest town");
            var tag = (CompoundTag) GreatRift.CODEC.encodeStart(s.registryAccess().createSerializationContext(NbtOps.INSTANCE), rift).getOrThrow();
            check(tag.getCompoundOrEmpty("waves").contains(town.id.toString()), "wave recorded");

            var boss = level.getEntitiesOfClass(AshChieftainEntity.class, new AABB(core[0]).inflate(24)).getFirst();
            boss.hurtServer(level, level.damageSources().playerAttack(p), 10f);
            long c1 = rift.contribution(p.getUUID());
            check(c1 >= 1, "damage credited " + c1);
            var acc = AuctionState.get(s);
            var season = KingdomSeason.get(s);
            long bal0 = acc.balance(p.getUUID()), ev0 = season.score(s, town).events();
            long pool = Math.min(ServerConfig.riftPrizePool, StateTreasury.get(s).balance());
            boss.hurtServer(level, level.damageSources().playerAttack(p), 100000f);
            check(!boss.isAlive(), "boss slain");
            check(rift.state() == GreatRift.IDLE && !GreatRift.active(s), "rift closed on victory");
            long c = rift.contribution(p.getUUID());
            check(c >= c1 + 200, "boss kill credited " + c);
            check(acc.balance(p.getUUID()) - bal0 == pool, "pool paid to the only fighter " + (acc.balance(p.getUUID()) - bal0) + "/" + pool);
            check(season.score(s, town).events() - ev0 >= c / 10, "event points by contribution");
            check(!level.getBlockState(core[0]).is(ModBlocks.RIFT_CORE) && !level.getBlockState(core[0].offset(2, 0, 0)).is(Blocks.CRYING_OBSIDIAN),
                    "core removed");
            check(GreatRift.ashPercent(level) == 100, "no ash after victory");

            // failure: time is up (operator stop) -> ash on the crops
            int grow0 = Seasons.cropGrowthPercent(level, town.center);
            check(rift.open(s), "rift opens again");
            rift.finish(s, false);
            check(rift.state() == GreatRift.IDLE && level.getEntitiesOfClass(AshChieftainEntity.class, new AABB(rift.pos()).inflate(24)).isEmpty(),
                    "lost rift closed, boss gone");
            check(GreatRift.ashPercent(level) == ServerConfig.riftAshPercent, "ash " + GreatRift.ashPercent(level));
            int grow1 = Seasons.cropGrowthPercent(level, town.center);
            check(grow1 == grow0 * ServerConfig.riftAshPercent / 100, "crops grow slower " + grow0 + " -> " + grow1);
            check(!"rift".equals(War.blockReason(s, town, UUID.randomUUID(), false)), "war allowed again");
        });
        sp.getServer().runCommand("hearthholm rift");
        ctx.waitTicks(5);
        log("EVT2 PASS");
    }
}
