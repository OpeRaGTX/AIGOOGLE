package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.registry.*;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.Fair;
import io.github.operagtx.hearthholm.town.auction.*;
import io.github.operagtx.hearthholm.town.kingdom.*;
import io.github.operagtx.hearthholm.test.harness.*;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.*;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** EVT1: the Royal Fair - bids, host choice, no auction tax, rare goods, three contests, prizes and host share. */
final class WaveEVT1Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("EVT1 FAIL " + msg);
        log("EVT1 ok " + msg);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            var level = s.overworld();
            var town = KingdomSeason.home(s, p.getUUID());
            check(town != null, "home town");
            var stall = O.offset(-11, 0, -5);
            level.setBlock(stall, ModBlocks.MARKET_STALL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            Caravan.registerMarket(level, stall);
            town.renown = 400;
            town.rescan(level);
            check(Fair.eligible(town), "town can hold a fair (tier " + town.tier().key() + ")");

            var market = new Auction(s);
            var acc = AuctionState.get(s);
            for (int i = 0; i < 8; i++) {
                p.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64));
                check(market.deposit(p, 64), "owner deposit " + i);
            }
            var trader = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Banker"));
            for (int i = 0; i < 16; i++) {
                trader.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64));
                check(market.deposit(trader, 64), "banker deposit " + i);
            }
            check(StateTreasury.collect(s, trader.getUUID(), 1000, "deposit"), "fund prizes");

            var fair = RoyalFair.get(s);
            long bal0 = acc.balance(p.getUUID()), tre0 = StateTreasury.get(s).balance();
            check(!fair.bid(p, ServerConfig.royalFairBid - 1) && acc.balance(p.getUUID()) == bal0, "low bid refused");
            check(fair.bid(p, ServerConfig.royalFairBid), "bid accepted");
            check(acc.balance(p.getUUID()) == bal0 - ServerConfig.royalFairBid
                    && StateTreasury.get(s).balance() == tre0 + ServerConfig.royalFairBid, "bid goes to the treasury");

            check(fair.start(s, null), "fair starts");
            check(fair.state() == RoyalFair.ACTIVE && town.id.equals(fair.host()), "bidder hosts the fair");
            check(town.fair.active && RoyalFair.activeIn(s, town), "market fair runs in the host");
            long gt = level.getGameTime();
            check(town.civic.caravanEnd >= gt + ServerConfig.royalFairMinutes * 1200L - 40
                    && town.fair.endTick >= gt + ServerConfig.royalFairMinutes * 1200L - 40, "caravan stays for the fair");
            check(RoyalFair.taxPercent(s) == 0, "no auction tax");
            check(Caravan.offersFor(level, town, 0).stream().anyMatch(o -> o.ref().startsWith("royal_")), "rare goods at vendor 0");
            check(!fair.start(s, town), "second start refused");

            // contests: harvest (count), catch (count), dish (nutrition + saturation)
            var a = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Alda"));
            var b = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Borin"));
            var wheat = new ItemStack(Items.WHEAT, 10);
            check(fair.enter(p, wheat) && wheat.isEmpty(), "harvest entry taken");
            var worse = new ItemStack(Items.WHEAT, 5);
            check(!fair.enter(p, worse) && worse.getCount() == 5, "worse entry refused and kept");
            check(fair.enter(a, new ItemStack(Items.CARROT, 20)), "harvest entry 2");
            check(fair.enter(b, new ItemStack(Items.POTATO, 64)), "harvest entry 3");
            var beef = new ItemStack(Items.COOKED_BEEF, 2);
            check(fair.enter(p, beef) && beef.getCount() == 1, "dish entry takes one");
            check(fair.enter(a, new ItemStack(Items.COD, 3)), "catch entry");
            check(!fair.enter(p, new ItemStack(Items.STONE, 3)), "stone is no entry");

            var ops = s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var tag = (CompoundTag) RoyalFair.CODEC.encodeStart(ops, fair).getOrThrow();
            var copy = RoyalFair.CODEC.parse(ops, tag).getOrThrow();
            check(copy.state() == RoyalFair.ACTIVE && town.id.equals(copy.host())
                    && tag.getCompoundOrEmpty("entries").getCompoundOrEmpty("harvest").size() == 3, "saved fair");

            var season = KingdomSeason.get(s);
            long ev0 = season.score(s, town).events(), bal1 = acc.balance(p.getUUID()), ren0 = town.renown;
            fair.end(s);
            check(fair.state() == RoyalFair.IDLE && fair.host() == null, "fair over");
            // p: harvest 3rd (10 pts, 30%) + dish 1st (30 pts, 100%) + host 30 pts
            check(season.score(s, town).events() - ev0 == 70, "event points " + (season.score(s, town).events() - ev0));
            long prize = ServerConfig.royalFairPrize * 30L / 100 + ServerConfig.royalFairPrize;
            check(acc.balance(p.getUUID()) - bal1 >= prize, "prizes paid " + (acc.balance(p.getUUID()) - bal1));
            check(acc.balance(b.getUUID()) == ServerConfig.royalFairPrize && acc.balance(a.getUUID()) >= ServerConfig.royalFairPrize * 160L / 100,
                    "other winners paid");
            check(town.renown >= ren0 + ServerConfig.royalFairRenown, "host renown " + (town.renown - ren0));
            check(!town.fair.active && !town.civic.caravanHere(level.getGameTime()), "caravan gone");
            check(RoyalFair.taxPercent(s) == ServerConfig.auctionTaxPercent, "tax back");
            check(KingdomNews.get(s).recent().size() >= 3, "news written");
        });
        sp.getServer().runCommand("hearthholm fair");
        ctx.waitTicks(5);
        log("EVT1 PASS");
    }
}
