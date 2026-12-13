package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.block.SeasonCupBlockEntity;
import io.github.operagtx.hearthholm.block.TownHallDeskBlock;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.Auction;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.kingdom.KingdomSeason;
import io.github.operagtx.hearthholm.town.kingdom.SeasonRewards;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** SEA1: the season podium - cups with engraving, marks for 2-3, titles in chat and Tab, the gilded desk. */
final class WaveSEA1Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("SEA1 FAIL " + msg);
        log("SEA1 ok " + msg);
    }

    private static ItemStack mailed(MinecraftServer s, UUID who, Block cup) {
        return AuctionState.get(s).mail(who).stream().filter(x -> x.is(cup.asItem())).findFirst().orElse(ItemStack.EMPTY);
    }

    private static boolean titled(Component c, int place) {
        return c != null && c.toString().contains("kingdom.hearthholm.prefix" + place);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final UUID[] rivals = new UUID[2];
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var p = player(s);
            var season = KingdomSeason.get(s);
            Settlement home = KingdomSeason.home(s, p.getUUID());
            check(home != null && l.getBlockState(home.center).getBlock() instanceof TownHallDeskBlock, "home town with a desk");
            var market = new Auction(s);
            for (int i = 0; i < 20; i++) { p.getInventory().setItem(8, new ItemStack(ModItems.HEARTH_MARK, 64)); market.deposit(p, 64); }
            check(StateTreasury.collect(s, p.getUUID(), 1200, "test"), "treasury funded");
            io.github.operagtx.hearthholm.perf.ServerConfig.kingdomPrizeMarks = 0;   // the five category prizes are KNG1's; here only the podium pays
            var silver = new FakePlayer(l, new GameProfile(UUID.randomUUID(), "Silver"));
            var bronze = new FakePlayer(l, new GameProfile(UUID.randomUUID(), "Bronze"));
            rivals[0] = silver.getUUID(); rivals[1] = bronze.getUUID();
            var t2 = SettlementManager.get(s).create(silver.getUUID(), "Silver", l.dimension(), O.offset(160, 0, 0));
            var t3 = SettlementManager.get(s).create(bronze.getUUID(), "Bronze", l.dimension(), O.offset(-160, 0, 0));
            season.add(s, home, "events", 900);
            season.add(s, t2, "events", 600);
            season.add(s, t3, "events", 300);
            check(season.ranking(s).get(0).town() == home && season.ranking(s).get(1).town() == t2, "ranking 1-2-3");
        });
        sp.getServer().runCommand("hearthholm season end");
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var p = player(s);
            var auction = AuctionState.get(s);
            Settlement home = KingdomSeason.home(s, p.getUUID());
            ItemStack gold = mailed(s, p.getUUID(), ModBlocks.SEASON_CUP_GOLD);
            check(!gold.isEmpty() && gold.get(DataComponents.LORE).lines().size() == 2
                    && gold.get(DataComponents.LORE).lines().get(0).toString().contains("kingdom.hearthholm.cup_line"), "gold cup with engraving");
            check(!mailed(s, rivals[0], ModBlocks.SEASON_CUP_SILVER).isEmpty() && !mailed(s, rivals[1], ModBlocks.SEASON_CUP_BRONZE).isEmpty(), "silver and bronze cups");
            check(auction.balance(rivals[0]) == 300 && auction.balance(rivals[1]) == 150, "marks for places 2 and 3");
            check(SeasonRewards.place(s, p.getUUID()) == 1 && SeasonRewards.place(s, rivals[0]) == 2, "places remembered");
            check(titled(p.getDisplayName(), 1), "title in chat name: " + p.getDisplayName().getString());
            check(titled(p.getTabListDisplayName(), 1), "title in Tab");
            check(l.getBlockState(home.center).getValue(TownHallDeskBlock.GILDED), "the champion's desk is gilded");

            // the cups on a shelf of stone by the desk: placed, read, broken - the engraving stays
            BlockPos row = home.center.offset(-2, 0, 2);
            Block[] cups = ModBlocks.SEASON_CUPS;
            for (int i = 0; i < 3; i++) {
                BlockPos at = row.offset(i * 2 - 2, 0, 0);
                l.setBlock(at.below(), Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
                l.setBlock(at, cups[i].defaultBlockState(), 3);
                ItemStack item = i == 0 ? gold : i == 1 ? mailed(s, rivals[0], cups[1]) : mailed(s, rivals[1], cups[2]);
                if (l.getBlockEntity(at) instanceof SeasonCupBlockEntity be) {
                    be.applyComponentsFromItemStack(item);
                    be.setChanged();
                }
            }
            var be = (SeasonCupBlockEntity) l.getBlockEntity(row.offset(-2, 0, 0));
            check(be.lines().size() == 2, "placed cup keeps the engraving");
            var drops = Block.getDrops(l.getBlockState(row.offset(-2, 0, 0)), l, row.offset(-2, 0, 0), be);
            check(drops.size() == 1 && drops.getFirst().has(DataComponents.LORE), "broken cup drops with the engraving");
            p.sendSystemMessage(Component.empty().append(p.getDisplayName()).append(": ").append(Component.literal("GG!")));
            p.teleportTo(l, home.center.getX() + 0.5, home.center.getY(), home.center.getZ() + 5.5, Set.of(), 180f, 25f, false);
        });
        ctx.waitTicks(30);
        ctx.runOnClient(mc -> { mc.gui.toastManager().clear(); mc.gui.hud.clearTitles(); });
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_sea1_podium");

        // next season, another champion: the gold moves on
        sp.getServer().runOnServer(s -> {
            var season = KingdomSeason.get(s);
            var t2 = KingdomSeason.home(s, rivals[0]);
            season.add(s, t2, "events", 5000);
        });
        sp.getServer().runCommand("hearthholm season end");
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            Settlement home = KingdomSeason.home(s, p.getUUID());
            check(!s.overworld().getBlockState(home.center).getValue(TownHallDeskBlock.GILDED), "old champion's desk loses the gold");
            check(SeasonRewards.place(s, rivals[0]) == 1 && !titled(p.getDisplayName(), 1), "new champion, old title gone");
        });
        log("SEA1 RESULT: fails=0");
    }
}
