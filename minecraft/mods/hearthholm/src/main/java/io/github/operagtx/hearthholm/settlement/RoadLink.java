package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.UUID;

/**
 * Wave T3: persistent symmetric road link stored on each of the two connected player towns.
 * Flag bits: {@link #CONVOY_FOOD} = 1, {@link #CONVOY_GOODS} = 2, {@link #MIGRATION} = 4.
 */
public record RoadLink(
        UUID other,
        long builtDay,
        int flags,
        long lastConvoyDay,
        long lastMigrateDay,
        long lastWeddingDay
) {
    public static final int CONVOY_FOOD = 1;
    public static final int CONVOY_GOODS = 2;
    public static final int MIGRATION = 4;
    public static final int DEFAULT_FLAGS = CONVOY_FOOD | CONVOY_GOODS | MIGRATION;

    public static final Codec<RoadLink> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("other").forGetter(RoadLink::other),
            Codec.LONG.optionalFieldOf("built_day", 0L).forGetter(RoadLink::builtDay),
            Codec.INT.optionalFieldOf("flags", DEFAULT_FLAGS).forGetter(RoadLink::flags),
            Codec.LONG.optionalFieldOf("last_convoy_day", -1000L).forGetter(RoadLink::lastConvoyDay),
            Codec.LONG.optionalFieldOf("last_migrate_day", -1000L).forGetter(RoadLink::lastMigrateDay),
            Codec.LONG.optionalFieldOf("last_wedding_day", -1000L).forGetter(RoadLink::lastWeddingDay)
    ).apply(i, RoadLink::new));

    public RoadLink(UUID other, long builtDay) {
        this(other, builtDay, DEFAULT_FLAGS, -1000L, -1000L, -1000L);
    }

    public boolean hasFlag(int bit) {
        return (flags & bit) != 0;
    }

    public RoadLink withFlagToggled(int bit) {
        return new RoadLink(other, builtDay, flags ^ bit, lastConvoyDay, lastMigrateDay, lastWeddingDay);
    }

    public RoadLink withLastConvoyDay(long day) {
        return new RoadLink(other, builtDay, flags, day, lastMigrateDay, lastWeddingDay);
    }

    public RoadLink withLastMigrateDay(long day) {
        return new RoadLink(other, builtDay, flags, lastConvoyDay, day, lastWeddingDay);
    }

    public RoadLink withLastWeddingDay(long day) {
        return new RoadLink(other, builtDay, flags, lastConvoyDay, lastMigrateDay, day);
    }
}
