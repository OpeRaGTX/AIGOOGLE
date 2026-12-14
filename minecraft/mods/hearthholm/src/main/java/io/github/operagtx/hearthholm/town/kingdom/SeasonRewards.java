package io.github.operagtx.hearthholm.town.kingdom;

import io.github.operagtx.hearthholm.block.TownHallDeskBlock;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * SEA1: what the top three towns take home when a season ends. Places 1-3 get a cup (gold, silver, bronze) engraved with
 * the season, place and town; places 2-3 get marks from the treasury (place 1 already takes the season prize); the owners
 * and co-owners wear a title before their name in chat and Tab for the whole next season; the winner's town hall desk
 * turns gilded until the next winner is crowned. Stored in {@link KingdomSeason}'s data ("podium").
 */
public final class SeasonRewards {
    private SeasonRewards() {}

    static final ChatFormatting[] COLORS = {ChatFormatting.GOLD, ChatFormatting.GRAY, ChatFormatting.RED};

    public static void init() {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.NameFormat e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                Component prefix = prefix(p.level().getServer(), p.getUUID());
                if (prefix != null) e.setDisplayname(prefix.copy().append(e.getDisplayname()));
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.TabListNameFormat e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                Component prefix = prefix(p.level().getServer(), p.getUUID());
                if (prefix != null) e.setDisplayName(prefix.copy().append(e.getDisplayName() != null ? e.getDisplayName() : p.getName()));
            }
        });
        HhEvents.PLAYER_JOIN.register(SeasonRewards::refresh);
    }

    /** The place (1..3) a player's town took last season, or 0. */
    public static int place(MinecraftServer s, UUID player) {
        var season = KingdomSeason.get(s);
        CompoundTag podium = season.data.getCompoundOrEmpty("podium");
        if (podium.getIntOr("season", -1) != season.number() - 1) return 0;
        return podium.getCompoundOrEmpty("players").getIntOr(player.toString(), 0);
    }

    static Component prefix(MinecraftServer s, UUID player) {
        int place = place(s, player);
        if (place < 1 || place > 3) return null;
        return Component.literal("[").append(Component.translatable("kingdom.hearthholm.prefix" + place)).append("] ")
                .withStyle(COLORS[place - 1]);
    }

    static void refresh(ServerPlayer p) {
        p.refreshDisplayName();
        p.refreshTabListName();
    }

    /** Hands out the podium. Called by {@link KingdomSeason#end} before the season number moves on. */
    static void award(MinecraftServer s, KingdomSeason season, List<KingdomSeason.Score> ranking) {
        int number = season.number();
        CompoundTag players = new CompoundTag();
        List<Component> names = new ArrayList<>();
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            Settlement town = ranking.get(i).town();
            int place = i + 1;
            ItemStack cup = new ItemStack(ModBlocks.SEASON_CUPS[i]);
            cup.set(DataComponents.LORE, new ItemLore(List.of(
                    Component.translatable("kingdom.hearthholm.cup_line", number, place).withStyle(COLORS[i]),
                    town.displayName().copy().withStyle(ChatFormatting.WHITE))));
            AuctionState.get(s).deliver(town.owner, cup);
            long marks = place == 2 ? ServerConfig.seasonSilverMarks : place == 3 ? ServerConfig.seasonBronzeMarks : 0;
            if (marks > 0) StateTreasury.pay(s, town.owner, marks, "season_place");
            players.putInt(town.owner.toString(), place);
            for (var c : town.civic.coOwners) if (!players.contains(c.id().toString())) players.putInt(c.id().toString(), place);
            names.add(town.displayName());
        }
        io.github.operagtx.hearthholm.world.capital.CapitalGames.onPodium(s, number, ranking);   // SPN4: the hall of fame
        CompoundTag podium = new CompoundTag();
        podium.putInt("season", number);
        podium.put("players", players);
        if (!ranking.isEmpty()) podium.putString("winner", ranking.getFirst().town().id.toString());
        String oldWinner = season.data.getCompoundOrEmpty("podium").getStringOr("winner", "");
        season.data.put("podium", podium);
        season.setDirty();
        if (!names.isEmpty()) {
            Object[] args = {number, names.get(0), names.size() > 1 ? names.get(1) : "—", names.size() > 2 ? names.get(2) : "—"};
            KingdomNews.announce(s, "podium", args);
        }
        // the gilded desk moves to the new winner
        for (Settlement t : SettlementManager.get(s).all()) {
            String id = t.id.toString();
            if (id.equals(oldWinner) || !ranking.isEmpty() && t == ranking.getFirst().town()) gild(s, t, !ranking.isEmpty() && t == ranking.getFirst().town());
        }
    }

    /** Called after the season number moved on: names in chat and Tab pick up the new titles. */
    static void refreshAll(MinecraftServer s) {
        for (ServerPlayer p : s.getPlayerList().getPlayers()) refresh(p);
    }

    public static void gild(MinecraftServer s, Settlement t, boolean on) {
        ServerLevel level = s.getLevel(t.dimension);
        if (level == null || t.center == null) return;
        BlockState st = level.getBlockState(t.center);
        if (st.getBlock() instanceof TownHallDeskBlock && st.getValue(TownHallDeskBlock.GILDED) != on)
            level.setBlock(t.center, st.setValue(TownHallDeskBlock.GILDED, on), 3);
    }

    /** A desk put down again by the winner keeps its gold. */
    public static boolean gildedFor(MinecraftServer s, Settlement t) {
        var season = KingdomSeason.get(s);
        CompoundTag podium = season.data.getCompoundOrEmpty("podium");
        return podium.getIntOr("season", -1) == season.number() - 1 && t.id.toString().equals(podium.getStringOr("winner", ""));
    }

}
