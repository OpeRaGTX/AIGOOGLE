package io.github.operagtx.hearthholm.world.damage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Wave B1: recorded block destroyed inside a settlement by a hostile source (explosion, fire, or enemy mob)
 * so the carpenter/mason can restore the exact original state.
 */
public record DamageEntry(
        BlockPos pos,
        BlockState state,
        String reason,
        long time
) {
    public static final Codec<DamageEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(DamageEntry::pos),
            BlockState.CODEC.optionalFieldOf("state", Blocks.AIR.defaultBlockState()).forGetter(DamageEntry::state),
            Codec.STRING.optionalFieldOf("reason", "mob").forGetter(DamageEntry::reason),
            Codec.LONG.optionalFieldOf("time", 0L).forGetter(DamageEntry::time)
    ).apply(i, DamageEntry::new));
}
