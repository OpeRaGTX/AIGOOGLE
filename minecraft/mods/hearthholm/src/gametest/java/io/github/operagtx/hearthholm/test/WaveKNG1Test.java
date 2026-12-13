package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.screen.GazetteScreen;
import io.github.operagtx.hearthholm.registry.*;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.town.auction.*;
import io.github.operagtx.hearthholm.town.gazette.*;
import io.github.operagtx.hearthholm.town.kingdom.*;
import io.github.operagtx.hearthholm.town.war.*;
import io.github.operagtx.hearthholm.test.harness.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.*;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

final class WaveKNG1Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("KNG1 FAIL " + msg);
        log("KNG1 ok " + msg);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            var level = s.overworld();
            var season = KingdomSeason.get(s);
            var town = KingdomSeason.home(s,p.getUUID());
            check(town != null, "home town");
            var before = season.score(s,town);
            town.renown += 11;
            var trader = new FakePlayer(level, new GameProfile(UUID.randomUUID(),"Trader"));
            var market = new Auction(s);
            for (int i = 0; i < 41; i++) {
                trader.getInventory().setItem(0,new ItemStack(ModItems.HEARTH_MARK,64));
                check(market.deposit(trader,64),"deposit " + i);
            }
            check(StateTreasury.collect(s,trader.getUUID(),2500,"deposit"),"fund prizes");
            check(market.list(p,new ItemStack(Items.EMERALD),100) && market.buy(trader,1,1),"trade");
            var target = SettlementManager.get(s).create(trader.getUUID(),"Rival",level.dimension(),O.offset(140,0,0));
            var raid = new WarState.Campaign(UUID.randomUUID(),town.id,town.owner,target.id,false,List.of(),false,
                    0,0,0,0,town.center,target.center,"Home","Rival");
            raid.extra.putLong("a_t0",level.getGameTime());
            War.finish(s,raid,WarState.Campaign.OUT_WON);
            season.add(s,town,"events",3);
            var score = season.score(s,town);
            check(score.growth()-before.growth()==11 && score.trade()==10 && score.war()==50 && score.events()==3,
                    "growth, trade, assault and event scores");
            check(season.ranking(s).getFirst().town()==town && KingdomNews.get(s).recent().size()>=3,"leader and news");
            var board = DESK.offset(2,0,0);
            level.setBlock(board, ModBlocks.NOTICE_BOARD.defaultBlockState(),3);
            GazetteService.registerBoard(level,board);
            var issue = GazetteService.publishNow(level,town);
            check(issue != null && issue.kingdom().size()>=3 && issue.ranking().size()==2, "kingdom page");
            var ops = s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var saved = GazetteIssue.CODEC.parse(ops,GazetteIssue.CODEC.encodeStart(ops,issue).getOrThrow()).getOrThrow();
            check(saved.kingdom().size()==issue.kingdom().size() && saved.ranking().size()==2,"saved gazette");
            p.teleportTo(board.getX()+.5,board.getY(),board.getZ()+2.5);
            GazetteService.open(p,board);
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            check(mc.gui.screen() instanceof GazetteScreen,"gazette screen");
            ((GazetteScreen) mc.gui.screen()).toggleKingdom();
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_kng1_news");
        sp.getServer().runCommand("hearthholm season end");
        sp.getServer().runOnServer(s -> {
            var season = KingdomSeason.get(s);
            var p = player(s);
            var town = KingdomSeason.home(s,p.getUUID());
            var treasury = StateTreasury.get(s);
            var auction = AuctionState.get(s);
            check(season.number()==2 && season.score(s,town).points()==0 && season.titles(town.id)==31, "end and titles");
            check(treasury.balance()==5 && treasury.incomeSeason()==0 && auction.balance(p.getUUID())==2595,"prizes");
            var mail = auction.mail(p.getUUID());
            check(mail.size()==6 && mail.stream().filter(st -> st.has(DataComponents.BANNER_PATTERNS)).count()==5
                    && mail.stream().anyMatch(st -> st.is(ModBlocks.SEASON_CUP_GOLD.asItem())), "patterned trophies and the gold cup (SEA1)");
            var ops = s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var saved = KingdomSeason.CODEC.parse(ops,KingdomSeason.CODEC.encodeStart(ops,season).getOrThrow()).getOrThrow();
            var news = KingdomNews.get(s);
            var copy = KingdomNews.CODEC.parse(ops,KingdomNews.CODEC.encodeStart(ops,news).getOrThrow()).getOrThrow();
            check(saved.start()==season.start() && saved.titles(town.id)==31 && copy.recent().size()==8, "saved season and news");
        });
        log("KNG1 RESULT: fails=0");
    }
}
