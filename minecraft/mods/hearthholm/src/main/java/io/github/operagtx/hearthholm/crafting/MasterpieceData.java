package io.github.operagtx.hearthholm.crafting;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

/**
 * Wave T2: immutable metadata component attached to every crafted masterpiece stack
 * ({@code hearthholm:masterpiece}). Persisted on the ItemStack and synced over the network.
 */
public record MasterpieceData(
        UUID maker,
        String makerName,
        String profession,
        String category,
        long day,
        String settlementId
) {
    public static final Codec<MasterpieceData> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("maker").forGetter(MasterpieceData::maker),
            Codec.STRING.fieldOf("maker_name").forGetter(MasterpieceData::makerName),
            Codec.STRING.fieldOf("profession").forGetter(MasterpieceData::profession),
            Codec.STRING.fieldOf("category").forGetter(MasterpieceData::category),
            Codec.LONG.fieldOf("day").forGetter(MasterpieceData::day),
            Codec.STRING.fieldOf("settlement_id").forGetter(MasterpieceData::settlementId)
    ).apply(i, MasterpieceData::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, MasterpieceData> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, MasterpieceData::maker,
            ByteBufCodecs.STRING_UTF8, MasterpieceData::makerName,
            ByteBufCodecs.STRING_UTF8, MasterpieceData::profession,
            ByteBufCodecs.STRING_UTF8, MasterpieceData::category,
            ByteBufCodecs.VAR_LONG, MasterpieceData::day,
            ByteBufCodecs.STRING_UTF8, MasterpieceData::settlementId,
            MasterpieceData::new
    );
}
