package io.github.operagtx.hearthholm.town.council;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Temporary militia duty entry persisted in {@code Settlement.Extra6} so citizens called to arms
 * during a raid always regain their original profession and return their issued weapon afterward.
 */
public record MilitiaRecord(UUID id, Identifier profession, Identifier weapon) {
    public static final Codec<MilitiaRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(MilitiaRecord::id),
            Identifier.CODEC.fieldOf("profession").forGetter(MilitiaRecord::profession),
            Identifier.CODEC.fieldOf("weapon").forGetter(MilitiaRecord::weapon)
    ).apply(i, MilitiaRecord::new));
}
