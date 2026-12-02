package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.item.ItemStack;

/**
 * Wave T2: one masterpiece stored inside the settlement's Town Hall treasury.
 */
public record MasterpieceRecord(ItemStack stack, boolean exhibited) {
    public static final Codec<MasterpieceRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
            ItemStack.CODEC.fieldOf("stack").forGetter(MasterpieceRecord::stack),
            Codec.BOOL.optionalFieldOf("exhibited", false).forGetter(MasterpieceRecord::exhibited)
    ).apply(i, MasterpieceRecord::new));
}
