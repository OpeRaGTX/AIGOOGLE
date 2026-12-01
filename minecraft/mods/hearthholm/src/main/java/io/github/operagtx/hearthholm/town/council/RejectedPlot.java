package io.github.operagtx.hearthholm.town.council;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;

/** Wave S2: a cancelled build site avoided by the council for {@code COUNCIL_REJECT_DAYS} days. */
public record RejectedPlot(BlockPos pos, long day) {
    public static final int MAX_ENTRIES = 16;

    public static final Codec<RejectedPlot> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(RejectedPlot::pos),
            Codec.LONG.optionalFieldOf("day", 0L).forGetter(RejectedPlot::day)
    ).apply(i, RejectedPlot::new));
}
