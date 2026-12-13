package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.screen.TournamentScreen;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.Auction;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.kingdom.KingdomSeason;
import io.github.operagtx.hearthholm.town.tournament.Tournament;
import io.github.operagtx.hearthholm.town.tournament.TournamentNet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.*;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;
import static io.github.operagtx.hearthholm.test.WaveTRN1Test.*;

/** TRN2: spectators' bets - the fee to the treasury, proportional shares to the mark, refunds; winners' rewards. */
final class WaveTRN2Test {
    private static void ok(boolean ok, String msg) {
        if (!ok) throw new AssertionError("TRN2 FAIL " + msg);
        log("TRN2 ok " + msg);
    }

    private static final UUID[] FANS = {UUID.nameUUIDFromBytes("fan1".getBytes()), UUID.nameUUIDFromBytes("fan2".getBytes()),
            UUID.nameUUIDFromBytes("fan3".getBytes())};

    private static FakePlayer fan(MinecraftServer s, int i) {
        return new FakePlayer(s.overworld(), new GameProfile(FANS[i], "Fan" + (i + 1)));
    }

    /** Knocks out every fighter of side {@code loser} with a blow from the other side (AI off for both teams). */
    private static void knockOut(MinecraftServer s, int loser) {
        var t = Tournament.get(s);
        var l = s.overworld();
        var hitter = (SettlerEntity) l.getEntity(t.sides[1 - loser].fighters.getFirst());
        for (UUID id : t.sides[loser].fighters) {
            var e = (SettlerEntity) l.getEntity(id);
            e.setInvulnerableTime(0);
            e.hurtServer(l, l.damageSources().mobAttack(hitter), 1000f);
        }
    }

    private static void freeze(MinecraftServer s, boolean on) {
        var t = Tournament.get(s);
        for (var side : t.sides) for (UUID id : side.fighters) {
            var e = (SettlerEntity) s.overworld().getEntity(id);
            if (e != null) { e.setNoAi(on); e.setHealth(e.getMaxHealth()); }
        }
    }

    private static void wake(MinecraftServer s, List<UUID> a, List<UUID> b) {
        for (var list : List.of(a, b)) for (UUID id : list) if (s.overworld().getEntity(id) instanceof SettlerEntity e) e.setNoAi(false);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        List<UUID> ours = new ArrayList<>(), theirs = new ArrayList<>();
        final long[] v = new long[12];
        sp.getServer().runOnServer(s -> {
            topUp(s, 2);
            BlockPos r = O.offset(140, 0, 0);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) s.overworld().setChunkForced((r.getX() >> 4) + dx, (r.getZ() >> 4) + dz, true);
        });
        ctx.waitTicks(60);
        sp.getServer().runOnServer(s -> {
            setup(s, ours, theirs);
            ServerConfig.tournamentCountdown = 14;
            ServerConfig.tournamentFight = 30;
            var market = new Auction(s);
            for (int i = 0; i < 3; i++) {
                var f = fan(s, i);
                for (int k = 0; k < 5; k++) { f.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64)); market.deposit(f, 64); }
            }
            var p = player(s);
            ok("err_bets_closed".equals(Tournament.bet(fan(s, 0), Tournament.A, 10)), "no bets without a match");
            ok(Tournament.announce(p, 1, 25, false, List.of()) == null, "announced");
            ok("err_bets_closed".equals(Tournament.bet(fan(s, 0), Tournament.A, 10)), "no bets before the challenge is accepted");
            ok(Tournament.join(WaveTRN1Test.foe(s.overworld()), List.of()) == null, "accepted");
            var a = AuctionState.get(s);
            for (int i = 0; i < 3; i++) v[i] = a.balance(FANS[i]);
            ok("err_side".equals(Tournament.bet(fan(s, 0), 5, 10)), "side must be A or B");
            ok("err_money".equals(Tournament.bet(fan(s, 0), Tournament.A, v[0] + 1)), "no bet beyond the account");
            ok(Tournament.bet(fan(s, 0), Tournament.A, 100) == null && Tournament.bet(fan(s, 1), Tournament.A, 50) == null
                    && Tournament.bet(fan(s, 2), Tournament.B, 200) == null, "three bets");
            var t = Tournament.get(s);
            ok(t.pool(Tournament.A) == 150 && t.pool(Tournament.B) == 200 && a.frozen(FANS[2]) == 200, "pools and frozen marks");
            v[3] = StateTreasury.get(s).balance();
            var town = town(s);
            v[4] = town.renown;
            v[5] = KingdomSeason.get(s).score(s, town).events();
            v[6] = a.balance(p.getUUID());
            TournamentNet.send(p, "");
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> { ok(mc.gui.screen() instanceof TournamentScreen, "screen with both sides"); mc.gui.hud.getChat().clearMessages(true); });
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_trn2_bets");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        waitPhase(ctx, sp, Tournament.FIGHT, 25);
        sp.getServer().runOnServer(s -> {
            freeze(s, true);
            var t = Tournament.get(s);
            var mine = (SettlerEntity) s.overworld().getEntity(t.sides[0].fighters.getFirst());
            v[7] = mine.xp(mine.professionId());
            v[8] = mine.getUUID().getMostSignificantBits();
            v[9] = mine.getUUID().getLeastSignificantBits();
            ok("err_bets_closed".equals(Tournament.bet(fan(s, 0), Tournament.A, 10)), "no bets once the fight is on");
            knockOut(s, Tournament.B);
        });
        waitPhase(ctx, sp, Tournament.IDLE, 10);
        sp.getServer().runOnServer(s -> {
            wake(s, ours, theirs);
            var a = AuctionState.get(s);
            // lose 200: fee 10, pot 190 -> 190*100/150 = 126, 190*50/150 = 63, the remainder 1 also to the treasury
            ok(a.balance(FANS[0]) == v[0] + 126 && a.balance(FANS[1]) == v[1] + 63 && a.balance(FANS[2]) == v[2] - 200,
                    "shares: +126, +63, -200 (" + (a.balance(FANS[0]) - v[0]) + ", " + (a.balance(FANS[1]) - v[1]) + ", " + (a.balance(FANS[2]) - v[2]) + ")");
            ok(StateTreasury.get(s).balance() == v[3] + 11, "fee 10 and the remainder 1 in the treasury");
            ok(StateTreasury.get(s).entries().getFirst().reason().equals("tournament_fee"), "journal: tournament fee");
            for (int i = 0; i < 3; i++) ok(a.frozen(FANS[i]) == 0, "nothing frozen for fan " + (i + 1));
            ok(a.balance(player(s).getUUID()) == v[6] + 25 + 25, "winner gets both stakes");
            var town = town(s);
            ok(town.renown == v[4] + ServerConfig.tournamentRenown, "renown +" + ServerConfig.tournamentRenown);
            ok(KingdomSeason.get(s).score(s, town).events() == v[5] + ServerConfig.tournamentPoints, "season event points");
            var mine = (SettlerEntity) s.overworld().getEntity(new UUID(v[8], v[9]));
            ok(mine.xp(mine.professionId()) >= v[7] + ServerConfig.tournamentXp, "fighter xp");

            // second win the same day: no season points; nobody bet on the winner -> refund
            var p = player(s);
            ok(Tournament.announce(p, 1, 5, false, List.of()) == null && Tournament.join(WaveTRN1Test.foe(s.overworld()), List.of()) == null, "rematch");
            ok(Tournament.bet(fan(s, 2), Tournament.B, 40) == null, "a bet on B only");
            v[0] = a.balance(FANS[2]);
            v[5] = KingdomSeason.get(s).score(s, town).events();
            v[3] = StateTreasury.get(s).balance();
        });
        waitPhase(ctx, sp, Tournament.FIGHT, 25);
        sp.getServer().runOnServer(s -> { freeze(s, true); knockOut(s, Tournament.B); });
        waitPhase(ctx, sp, Tournament.IDLE, 10);
        sp.getServer().runOnServer(s -> {
            wake(s, ours, theirs);
            var a = AuctionState.get(s);
            ok(a.balance(FANS[2]) == v[0] + 40 && a.frozen(FANS[2]) == 0, "no bet on the winner: refund");
            ok(StateTreasury.get(s).balance() == v[3], "no fee when refunded");
            ok(KingdomSeason.get(s).score(s, town(s)).events() == v[5], "season points once a day per pair");

            // a draw refunds every bet
            var p = player(s);
            ServerConfig.tournamentFight = 10;
            ok(Tournament.announce(p, 1, 5, false, List.of()) == null && Tournament.join(WaveTRN1Test.foe(s.overworld()), List.of()) == null, "third match");
            ok(Tournament.bet(fan(s, 0), Tournament.A, 30) == null && Tournament.bet(fan(s, 1), Tournament.B, 70) == null, "bets on both");
            v[0] = a.balance(FANS[0]); v[1] = a.balance(FANS[1]);
        });
        waitPhase(ctx, sp, Tournament.FIGHT, 25);
        sp.getServer().runOnServer(s -> freeze(s, true));
        waitPhase(ctx, sp, Tournament.IDLE, 20);
        sp.getServer().runOnServer(s -> {
            wake(s, ours, theirs);
            var a = AuctionState.get(s);
            ok(a.balance(FANS[0]) == v[0] + 30 && a.balance(FANS[1]) == v[1] + 70, "draw: every bet back");
            ServerConfig.tournamentCountdown = 300; ServerConfig.tournamentFight = 300; ServerConfig.tournamentWait = 1800;
        });
        log("TRN2 RESULT: fails=0");
    }
}
