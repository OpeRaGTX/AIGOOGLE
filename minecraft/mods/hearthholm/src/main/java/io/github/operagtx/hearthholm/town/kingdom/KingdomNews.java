package io.github.operagtx.hearthholm.town.kingdom;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.town.gazette.GazetteIssue.NewsRow;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;

public final class KingdomNews extends SavedData {
    public static final Codec<KingdomNews> CODEC = NewsRow.CODEC.listOf().xmap(KingdomNews::new, n -> n.events);
    private static final SavedDataType<KingdomNews> TYPE = new SavedDataType<>(Hearthholm.id("kingdom_news"),
            () -> new KingdomNews(List.of()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final List<NewsRow> events;

    private KingdomNews(List<NewsRow> events) { this.events = new ArrayList<>(events); }

    public static KingdomNews get(MinecraftServer server) {
        var news = server.overworld().getDataStorage().computeIfAbsent(TYPE);
        long day = day(server);
        if (news.events.removeIf(e -> e.day() <= day - 7)) news.setDirty();
        return news;
    }

    public static long day(MinecraftServer server) { return 1 + server.overworld().getGameTime()/24000; }

    public static Component text(String key, Object... args) {
        return Component.translatable("kingdom.hearthholm." + key, args);
    }

    public static void add(MinecraftServer server, String type, Object... args) {
        var news = get(server);
        news.events.addFirst(new NewsRow(day(server), text(type, args)));
        news.setDirty();
    }

    public static void announce(MinecraftServer server, String type, Object... args) {
        add(server, type, args);
        server.getPlayerList().broadcastSystemMessage(text(type, args), false);
    }

    public List<NewsRow> recent() { return events.stream().limit(8).toList(); }
}
