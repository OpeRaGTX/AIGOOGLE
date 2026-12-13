package io.github.operagtx.hearthholm.town.kingdom;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.gazette.GazetteIssue.NewsRow;
import io.github.operagtx.hearthholm.town.war.War;
import io.github.operagtx.hearthholm.town.war.WarState;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;
import static io.github.operagtx.hearthholm.town.kingdom.KingdomNews.text;

public final class KingdomSeason extends SavedData {
    public static final Codec<KingdomSeason> CODEC = CompoundTag.CODEC.xmap(KingdomSeason::new, s -> s.data.copy());
    private static final SavedDataType<KingdomSeason> TYPE = new SavedDataType<>(Hearthholm.id("kingdom_season"),
            () -> new KingdomSeason(new CompoundTag()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    final CompoundTag data;

    private KingdomSeason(CompoundTag data) {
        this.data = data;
        if (!data.contains("start")) {
            data.putLong("start", System.currentTimeMillis());
            setDirty();
        }
    }

    public static KingdomSeason get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public int number() { return data.getIntOr("number", 1); }
    public long start() { return data.getLongOr("start", 0); }
    public long length() { return ServerConfig.kingdomSeasonDays * 86400000L; }

    public static void init() {
        HhEvents.SERVER_TICK_END.register(s -> {
            if (s.getTickCount() != 1 && s.getTickCount() % 1200 != 0) return;
            KingdomSeason season = get(s);
            if (System.currentTimeMillis() - season.start() >= season.length()) season.end(s);
            else season.ranking(s);
        });
        HhEvents.COMMANDS.register((d,ctx,env) -> d.register(Commands.literal("hearthholm")
                .then(Commands.literal("season").executes(c -> {
                    var server = c.getSource().getServer();
                    var season = get(server);
                    c.getSource().sendSystemMessage(text("season", season.number()));
                    for (var row : season.table(server, Integer.MAX_VALUE)) c.getSource().sendSystemMessage(row.text());
                    return 1;
                }).then(Commands.literal("end").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> {
                            var server = c.getSource().getServer();
                            get(server).end(server);
                            return 1;
                        })))));
    }

    private CompoundTag town(MinecraftServer s, Settlement t) {
        String key = t.id.toString();
        var row = data.getCompoundOrEmpty(key);
        if (row.getIntOr("season", 0) != number()) {
            row.putInt("season", number());
            row.putInt("res", t.residents.size());
            row.putInt("renown", t.renown);
            row.putInt("honor", War.honor(s, t.id));
            row.putLong("trade", 0);
            row.putLong("war", 0);
            row.putLong("events", 0);
            data.put(key, row);
            setDirty();
        }
        return row;
    }

    public static Settlement home(MinecraftServer s, UUID player) {
        return SettlementManager.get(s).all().stream().filter(t -> SettlementService.isOwnerOrCoOwner(t, player))
                .min(Comparator.comparing((Settlement t) -> !t.owner.equals(player)).thenComparing(t -> t.id)).orElse(null);
    }

    public void add(MinecraftServer s, Settlement t, String category, long points) {
        if (t == null) return;
        var row = town(s,t);
        row.putLong(category, Math.addExact(row.getLongOr(category, 0), points));
        setDirty();
    }

    public static void trade(MinecraftServer s, UUID buyer, UUID seller, long gross) {
        var a = home(s,buyer);
        var b = home(s,seller);
        get(s).add(s,a,"trade",gross);
        if (a != b) get(s).add(s,b,"trade",gross);
    }

    public static void result(MinecraftServer s, WarState.Campaign c, boolean won) {
        var manager = SettlementManager.get(s);
        if (won) get(s).add(s,manager.byId(c.attacker),"war",ServerConfig.kingdomAttackPoints);
        else if (!c.village) get(s).add(s,manager.byId(c.target),"war",ServerConfig.kingdomDefensePoints);
        KingdomNews.add(s, won ? "victory" : "defense", c.attackerName, c.targetName);
    }

    public record Score(Settlement town, long growth, long trade, long war, long events) {
        public long points() { return growth + trade + war + events; }
        long value(int category) {
            return switch (category) {
                case 0 -> growth;
                case 1 -> trade;
                case 2 -> war;
                case 3 -> events;
                default -> throw new IllegalArgumentException();
            };
        }
    }

    public Score score(MinecraftServer s, Settlement t) {
        var row = town(s,t);
        return new Score(t, (long)(t.residents.size() - row.getIntOr("res",0)) * ServerConfig.kingdomGrowthPoints
                + t.renown - row.getIntOr("renown",0), row.getLongOr("trade",0)/ServerConfig.kingdomTradeDivisor,
                row.getLongOr("war",0) + War.honor(s,t.id) - row.getIntOr("honor",0), row.getLongOr("events",0));
    }

    public List<Score> ranking(MinecraftServer s) {
        List<Score> scores = new ArrayList<>();
        for (var t : SettlementManager.get(s).all()) scores.add(score(s,t));
        Map<UUID,Integer> ranks = new HashMap<>();
        for (int i = 0; i < 4; i++) {
            int category = i;
            scores.sort(Comparator.comparingLong((Score r) -> r.value(category)).reversed());
            int place = 1;
            for (int j = 0; j < scores.size(); j++) {
                Score r = scores.get(j);
                if (j > 0 && r.value(i) != scores.get(j-1).value(i)) place = j+1;
                ranks.merge(r.town.id, place, Integer::sum);
            }
        }
        scores.sort(Comparator.comparingInt((Score r) -> ranks.get(r.town.id))
                .thenComparing(Comparator.comparingLong(Score::points).reversed()).thenComparing(r -> r.town.id));
        if (!scores.isEmpty()) {
            var leader = scores.getFirst().town;
            if (!data.getStringOr("leader","").equals(leader.id.toString())) {
                data.putString("leader",leader.id.toString());
                KingdomNews.add(s,"leader",leader.displayName());
                setDirty();
            }
        }
        return scores;
    }

    public List<NewsRow> table(MinecraftServer s, int limit) {
        var rows = new ArrayList<NewsRow>();
        for (Score score : ranking(s)) {
            if (rows.size() >= limit) break;
            rows.add(new NewsRow(KingdomNews.day(s),text("rank", rows.size()+1, score.town.displayName(),
                    score.growth,score.trade,score.war,score.events)));
        }
        return rows;
    }

    public int titles(UUID id) { return data.getCompoundOrEmpty(id.toString()).getIntOr("titles",0); }

    public static Component title(int mask) {
        var result = Component.empty();
        for (int i = 0; i < 5; i++) if ((mask & (1 << i)) != 0) {
            if (!result.getString().isEmpty()) result.append(", ");
            result.append(text("title"+i));
        }
        return result;
    }

    private void award(MinecraftServer s, Settlement t, int category) {
        var row = town(s,t);
        row.putInt("titles", titles(t.id) | 1 << category);
        var patterns = s.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        var banner = new ItemStack(Items.BANNER.purple());
        banner.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers.Builder()
                .add(patterns.getOrThrow(BannerPatterns.BORDER), DyeColor.YELLOW)
                .add(patterns.getOrThrow(BannerPatterns.RHOMBUS_MIDDLE), DyeColor.YELLOW).build());
        Component title = text("title"+category);
        banner.set(DataComponents.CUSTOM_NAME, text("trophy",number(),title,t.displayName()));
        AuctionState.get(s).deliver(t.owner,banner);
        int prize = ServerConfig.kingdomPrizeMarks;
        boolean paid = StateTreasury.pay(s,t.owner,prize,"season_prize");
        KingdomNews.add(s,"award",number(),t.displayName(),title,paid ? prize : 0);
    }

    public void end(MinecraftServer s) {
        List<Score> scores = ranking(s);
        if (!scores.isEmpty()) {
            for (int i = 0; i < 4; i++) {
                int category = i;
                var winner = scores.stream().max(Comparator.comparingLong(r -> r.value(category))).orElseThrow();
                award(s,winner.town,i);
            }
            award(s,scores.getFirst().town,4);
        }
        SeasonRewards.award(s, this, scores);   // SEA1: cups, marks for 2-3, titles, the gilded desk
        data.putInt("number",number()+1);
        data.putLong("start",System.currentTimeMillis());
        data.remove("leader");
        for (var score : scores) town(s,score.town);
        StateTreasury.get(s).newSeason();
        KingdomNews.announce(s,"season",number());
        setDirty();
        SeasonRewards.refreshAll(s);
    }
}
