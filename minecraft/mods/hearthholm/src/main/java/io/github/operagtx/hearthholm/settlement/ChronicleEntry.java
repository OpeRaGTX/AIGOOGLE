package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/** One historical record in a settlement's Town Hall Chronicle (newest entries first). */
public record ChronicleEntry(
        long day,
        String kind,
        Component text,
        @Nullable UUID heroId,
        String subject,
        String detail
) {
    public ChronicleEntry(long day, String kind, Component text, @Nullable UUID heroId) {
        this(day, kind, text, heroId, "", "");
    }

    public static final int MAX_ENTRIES = 60;

    public static final String KIND_FOUNDED = "founded";
    public static final String KIND_TIER = "tier";
    public static final String KIND_FALLEN_HERO = "fallen_hero";
    public static final String KIND_FALLEN = "fallen";
    public static final String KIND_MEMORIAL = "memorial";
    public static final String KIND_RAID_WON = "raid_won";
    public static final String KIND_RAID_LOST = "raid_lost";
    public static final String KIND_MENTORSHIP = "mentorship";
    public static final String KIND_DEVOTED = "devoted";
    public static final String KIND_MASTER = "master";
    /** Wave T2: masterpieces crafted, gifted and sold. */
    public static final String KIND_MASTERPIECE = "masterpiece";
    public static final String KIND_MASTERPIECE_GIFT = "masterpiece_gift";
    public static final String KIND_MASTERPIECE_SOLD = "masterpiece_sold";
    public static final String KIND_FAIR = "fair";
    /** Wave F1: seasonal festivals. */
    public static final String KIND_FESTIVAL = "festival";
    public static final String KIND_WEDDING = "wedding";
    public static final String KIND_BIRTH = "birth";
    public static final String KIND_GROWN = "grown";
    public static final String KIND_EXPEDITION = "expedition";
    /** Wave N6: chapters of the main story. */
    public static final String KIND_STORY = "story";
    /** Wave G2: Ashborn forts cleared or captured as outposts. */
    public static final String KIND_FORT = "fort";
    /** Wave G3: neighbour village diplomacy, defence and ruins. */
    public static final String KIND_VILLAGE = "village";
    /** Wave G4: a great building stands. */
    public static final String KIND_GREAT_WORK = "great_work";
    /** Wave P1: craftsman building repairs after damage. */
    public static final String KIND_REPAIR = "repair";
    /** Wave B2: a play staged at the theatre / a new city district. */
    public static final String KIND_THEATRE = "theatre";
    public static final String KIND_DISTRICT = "district";
    /** Wave T3: inter-town roads, convoys, and migrants. */
    public static final String KIND_ROAD = "road";
    public static final String KIND_CONVOY = "convoy";
    public static final String KIND_MIGRANT = "migrant";
    /** Wave T4: the pier stood, the first trading ship. */
    public static final String KIND_HARBOR = "harbor";
    /** Wave V1: peaceful multiplayer diplomacy, trade, contest, aid, and union stone. */
    public static final String KIND_TRADE = "trade";
    public static final String KIND_CONTEST = "contest";
    public static final String KIND_UNION = "union";
    public static final String KIND_AID = "aid";
    public static final String KIND_RELATION = "relation";
    /** Wave U1: a housewarming and a family pet. */
    public static final String KIND_HOUSEWARMING = "housewarming";
    public static final String KIND_PET = "pet";
    /** Wave W1: the engineer finished a research or the first plane was assembled. */
    public static final String KIND_RESEARCH = "research";

    public static final Codec<ChronicleEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("day", 1L).forGetter(ChronicleEntry::day),
            Codec.STRING.optionalFieldOf("kind", KIND_FOUNDED).forGetter(ChronicleEntry::kind),
            ComponentSerialization.CODEC.optionalFieldOf("text", Component.empty()).forGetter(ChronicleEntry::text),
            UUIDUtil.CODEC.optionalFieldOf("hero_id").forGetter(e -> Optional.ofNullable(e.heroId())),
            Codec.STRING.optionalFieldOf("subject", "").forGetter(e -> e.subject() == null ? "" : e.subject()),
            Codec.STRING.optionalFieldOf("detail", "").forGetter(e -> e.detail() == null ? "" : e.detail())
    ).apply(i, (day, kind, text, hero, subj, det) -> new ChronicleEntry(day, kind, text, hero.orElse(null), subj, det)));

    public static final StreamCodec<RegistryFriendlyByteBuf, ChronicleEntry> STREAM_CODEC = StreamCodec.of(
            ChronicleEntry::write, ChronicleEntry::read);

    private static void write(RegistryFriendlyByteBuf b, ChronicleEntry e) {
        b.writeVarLong(e.day);
        b.writeUtf(e.kind, 32);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, e.text);
        b.writeBoolean(e.heroId != null);
        if (e.heroId != null) UUIDUtil.STREAM_CODEC.encode(b, e.heroId);
        b.writeUtf(e.subject == null ? "" : e.subject, 128);
        b.writeUtf(e.detail == null ? "" : e.detail, 128);
    }

    private static ChronicleEntry read(RegistryFriendlyByteBuf b) {
        long day = b.readVarLong();
        String kind = b.readUtf(32);
        Component text = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        UUID hero = b.readBoolean() ? UUIDUtil.STREAM_CODEC.decode(b) : null;
        String subject = b.isReadable() ? b.readUtf(128) : "";
        String detail = b.isReadable() ? b.readUtf(128) : "";
        return new ChronicleEntry(day, kind, text, hero, subject, detail);
    }
}
