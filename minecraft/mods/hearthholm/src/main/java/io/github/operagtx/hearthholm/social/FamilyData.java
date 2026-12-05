package io.github.operagtx.hearthholm.social;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Wave N8: Persistent family & life-stage state on a settler (and synced to {@code ResidentRecord}).
 * Stages: 0 = child, 1 = adult, 2 = elder. All Codec fields are optional so older saves load cleanly.
 */
public record FamilyData(
        @Nullable UUID partner,
        List<UUID> parents,
        List<UUID> children,
        long bornDay,
        int stage,
        long stageSinceDay,
        @Nullable UUID courting,
        long courtingSinceDay,
        boolean retired
) {
    public static final int STAGE_CHILD = 0;
    public static final int STAGE_ADULT = 1;
    public static final int STAGE_ELDER = 2;

    public static final FamilyData EMPTY = new FamilyData(null, List.of(), List.of(), -1L, STAGE_ADULT, -1L, null, -1L, false);

    public FamilyData(@Nullable UUID partner, List<UUID> parents, List<UUID> children, long bornDay, int stage, long stageSinceDay) {
        this(partner, parents, children, bornDay, stage, stageSinceDay, null, -1L, false);
    }

    public static FamilyData adult(long day) {
        return new FamilyData(null, List.of(), List.of(), day, STAGE_ADULT, day, null, -1L, false);
    }

    public static final Codec<FamilyData> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.optionalFieldOf("partner").forGetter(f -> Optional.ofNullable(f.partner)),
            UUIDUtil.CODEC.listOf().optionalFieldOf("parents", List.of()).forGetter(FamilyData::parents),
            UUIDUtil.CODEC.listOf().optionalFieldOf("children", List.of()).forGetter(FamilyData::children),
            Codec.LONG.optionalFieldOf("born_day", -1L).forGetter(FamilyData::bornDay),
            Codec.INT.optionalFieldOf("stage", STAGE_ADULT).forGetter(FamilyData::stage),
            Codec.LONG.optionalFieldOf("stage_since_day", -1L).forGetter(FamilyData::stageSinceDay),
            UUIDUtil.CODEC.optionalFieldOf("courting").forGetter(f -> Optional.ofNullable(f.courting)),
            Codec.LONG.optionalFieldOf("courting_since_day", -1L).forGetter(FamilyData::courtingSinceDay),
            Codec.BOOL.optionalFieldOf("retired", false).forGetter(FamilyData::retired)
    ).apply(i, (partner, parents, children, bornDay, stage, stageSince, courting, courtSince, retired) ->
            new FamilyData(partner.orElse(null), List.copyOf(parents), List.copyOf(children), bornDay, stage, stageSince,
                    courting.orElse(null), courtSince, retired)));

    public boolean isChild() { return stage == STAGE_CHILD; }
    public boolean isAdult() { return stage == STAGE_ADULT; }
    public boolean isElder() { return stage == STAGE_ELDER; }

    /** Sleeping towns: every day stamp moves forward by {@code days}, as if the slept days never happened. */
    public FamilyData shifted(long days) {
        if (days == 0) return this;
        return new FamilyData(partner, parents, children, bornDay < 0 ? bornDay : bornDay + days, stage,
                stageSinceDay < 0 ? stageSinceDay : stageSinceDay + days, courting,
                courtingSinceDay < 0 ? courtingSinceDay : courtingSinceDay + days, retired);
    }

    public FamilyData withBornDay(long day) {
        long sDay = stageSinceDay < 0 ? day : stageSinceDay;
        return new FamilyData(partner, parents, children, day, stage, sDay, courting, courtingSinceDay, retired);
    }

    public FamilyData withPartner(@Nullable UUID newPartner) {
        return new FamilyData(newPartner, parents, children, bornDay, stage, stageSinceDay, null, -1L, retired);
    }

    public FamilyData withCourting(@Nullable UUID target, long day) {
        return new FamilyData(partner, parents, children, bornDay, stage, stageSinceDay, target, day, retired);
    }

    public FamilyData withChild(UUID childId) {
        if (children.contains(childId)) return this;
        List<UUID> copy = new ArrayList<>(children);
        copy.add(childId);
        return new FamilyData(partner, parents, List.copyOf(copy), bornDay, stage, stageSinceDay, courting, courtingSinceDay, retired);
    }

    public FamilyData withStage(int newStage, long day) {
        return new FamilyData(partner, parents, children, bornDay < 0 ? day : bornDay, newStage, day, courting, courtingSinceDay, retired);
    }

    public FamilyData withRetired(boolean value) {
        return new FamilyData(partner, parents, children, bornDay, stage, stageSinceDay, courting, courtingSinceDay, value);
    }

    /** Wave N7.5: drops a (gone) child from the children list. */
    public FamilyData withoutChild(UUID childId) {
        if (!children.contains(childId)) return this;
        List<UUID> copy = new ArrayList<>(children);
        copy.remove(childId);
        return new FamilyData(partner, parents, List.copyOf(copy), bornDay, stage, stageSinceDay, courting, courtingSinceDay, retired);
    }
}
