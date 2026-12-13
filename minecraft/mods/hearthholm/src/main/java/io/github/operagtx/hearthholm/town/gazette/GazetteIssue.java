package io.github.operagtx.hearthholm.town.gazette;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave B1: one weekly issue of "The Herald" gazette, stored as translation keys and arguments so the
 * client screen renders natively in the player's language.
 */
public record GazetteIssue(
        int number,
        long day,
        String headlineKind,
        Component headlineTown,
        Component headlinePerson,
        Component headlineThing,
        Component balladTitle,
        List<NewsRow> news,
        List<GossipRow> gossip,
        List<AdRow> ads,
        Almanac almanac, List<NewsRow> kingdom, List<NewsRow> ranking
) {
    public record NewsRow(long day, Component text) {
        public static final Codec<NewsRow> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.optionalFieldOf("day", 1L).forGetter(NewsRow::day),
                ComponentSerialization.CODEC.optionalFieldOf("text", Component.empty()).forGetter(NewsRow::text)
        ).apply(i, NewsRow::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, NewsRow> STREAM_CODEC = StreamCodec.of(
                (b, r) -> {
                    b.writeVarLong(r.day);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, r.text);
                },
                b -> new NewsRow(b.readVarLong(), ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b)));
    }

    public record GossipRow(int variant, Component first, Component second) {
        public static final Codec<GossipRow> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("variant", 0).forGetter(GossipRow::variant),
                ComponentSerialization.CODEC.optionalFieldOf("first", Component.empty()).forGetter(GossipRow::first),
                ComponentSerialization.CODEC.optionalFieldOf("second", Component.empty()).forGetter(GossipRow::second)
        ).apply(i, GossipRow::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, GossipRow> STREAM_CODEC = StreamCodec.of(
                (b, r) -> {
                    b.writeVarInt(r.variant);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, r.first);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, r.second);
                },
                b -> new GossipRow(b.readVarInt(),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b)));
    }

    public record AdRow(String key, Component arg1, Component arg2) {
        public static final Codec<AdRow> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.optionalFieldOf("key", "beds").forGetter(AdRow::key),
                ComponentSerialization.CODEC.optionalFieldOf("arg1", Component.empty()).forGetter(AdRow::arg1),
                ComponentSerialization.CODEC.optionalFieldOf("arg2", Component.empty()).forGetter(AdRow::arg2)
        ).apply(i, AdRow::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, AdRow> STREAM_CODEC = StreamCodec.of(
                (b, r) -> {
                    b.writeUtf(r.key, 32);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, r.arg1);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, r.arg2);
                },
                b -> new AdRow(b.readUtf(32),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b)));
    }

    public record Almanac(int seasonOrdinal, int seasonDay, int seasonLen,
                          String nextFestivalKey, int nextFestivalDays, String weatherKey) {
        public static final Codec<Almanac> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("season", 0).forGetter(Almanac::seasonOrdinal),
                Codec.INT.optionalFieldOf("season_day", 1).forGetter(Almanac::seasonDay),
                Codec.INT.optionalFieldOf("season_len", 7).forGetter(Almanac::seasonLen),
                Codec.STRING.optionalFieldOf("festival", "").forGetter(Almanac::nextFestivalKey),
                Codec.INT.optionalFieldOf("festival_days", 0).forGetter(Almanac::nextFestivalDays),
                Codec.STRING.optionalFieldOf("weather", "clear").forGetter(Almanac::weatherKey)
        ).apply(i, Almanac::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, Almanac> STREAM_CODEC = StreamCodec.of(
                (b, a) -> {
                    b.writeVarInt(a.seasonOrdinal);
                    b.writeVarInt(a.seasonDay);
                    b.writeVarInt(a.seasonLen);
                    b.writeUtf(a.nextFestivalKey, 32);
                    b.writeVarInt(a.nextFestivalDays);
                    b.writeUtf(a.weatherKey, 16);
                },
                b -> new Almanac(b.readVarInt(), b.readVarInt(), b.readVarInt(),
                        b.readUtf(32), b.readVarInt(), b.readUtf(16)));
    }

    public static final Codec<GazetteIssue> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("number", 1).forGetter(GazetteIssue::number),
            Codec.LONG.optionalFieldOf("day", 7L).forGetter(GazetteIssue::day),
            Codec.STRING.optionalFieldOf("headline_kind", "quiet").forGetter(GazetteIssue::headlineKind),
            ComponentSerialization.CODEC.optionalFieldOf("headline_town", Component.empty()).forGetter(GazetteIssue::headlineTown),
            ComponentSerialization.CODEC.optionalFieldOf("headline_person", Component.empty()).forGetter(GazetteIssue::headlinePerson),
            ComponentSerialization.CODEC.optionalFieldOf("headline_thing", Component.empty()).forGetter(GazetteIssue::headlineThing),
            ComponentSerialization.CODEC.optionalFieldOf("ballad_title", Component.empty()).forGetter(GazetteIssue::balladTitle),
            NewsRow.CODEC.listOf().optionalFieldOf("news", List.of()).forGetter(GazetteIssue::news),
            GossipRow.CODEC.listOf().optionalFieldOf("gossip", List.of()).forGetter(GazetteIssue::gossip),
            AdRow.CODEC.listOf().optionalFieldOf("ads", List.of()).forGetter(GazetteIssue::ads),
            Almanac.CODEC.optionalFieldOf("almanac", new Almanac(0, 1, 7, "", 0, "clear")).forGetter(GazetteIssue::almanac),
            NewsRow.CODEC.listOf().optionalFieldOf("kingdom", List.of()).forGetter(GazetteIssue::kingdom),
            NewsRow.CODEC.listOf().optionalFieldOf("ranking", List.of()).forGetter(GazetteIssue::ranking)
    ).apply(i, GazetteIssue::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, GazetteIssue> STREAM_CODEC = StreamCodec.of(
            GazetteIssue::write, GazetteIssue::read);

    private static void write(RegistryFriendlyByteBuf b, GazetteIssue g) {
        b.writeVarInt(g.number);
        b.writeVarLong(g.day);
        b.writeUtf(g.headlineKind, 32);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, g.headlineTown);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, g.headlinePerson);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, g.headlineThing);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, g.balladTitle);
        writeList(b, g.news, NewsRow.STREAM_CODEC);
        writeList(b, g.gossip, GossipRow.STREAM_CODEC);
        writeList(b, g.ads, AdRow.STREAM_CODEC);
        Almanac.STREAM_CODEC.encode(b, g.almanac);
        writeList(b, g.kingdom, NewsRow.STREAM_CODEC);
        writeList(b, g.ranking, NewsRow.STREAM_CODEC);
    }

    private static GazetteIssue read(RegistryFriendlyByteBuf b) {
        int number = b.readVarInt();
        long day = b.readVarLong();
        String hk = b.readUtf(32);
        Component ht = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        Component hp = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        Component hth = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        Component bt = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        List<NewsRow> news = readList(b, NewsRow.STREAM_CODEC);
        List<GossipRow> gossip = readList(b, GossipRow.STREAM_CODEC);
        List<AdRow> ads = readList(b, AdRow.STREAM_CODEC);
        Almanac alm = Almanac.STREAM_CODEC.decode(b);
        return new GazetteIssue(number, day, hk, ht, hp, hth, bt, news, gossip, ads, alm,
                readList(b, NewsRow.STREAM_CODEC), readList(b, NewsRow.STREAM_CODEC));
    }

    private static <T> void writeList(RegistryFriendlyByteBuf b, List<T> list, StreamCodec<RegistryFriendlyByteBuf, T> codec) {
        b.writeVarInt(list.size());
        for (T item : list) codec.encode(b, item);
    }

    private static <T> List<T> readList(RegistryFriendlyByteBuf b, StreamCodec<RegistryFriendlyByteBuf, T> codec) {
        int n = b.readVarInt();
        List<T> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(codec.decode(b));
        return out;
    }
}
