package io.github.operagtx.hearthholm.town.council;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;

/** Wave S1: one decision of the town council, shown in the town hall's Council tab ("Day 12: ..."). */
public record Decree(long day, String area, Component text) {
    public static final Codec<Decree> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("day", 0L).forGetter(Decree::day),
            Codec.STRING.optionalFieldOf("area", "").forGetter(Decree::area),
            ComponentSerialization.CODEC.optionalFieldOf("text", Component.empty()).forGetter(Decree::text)
    ).apply(i, Decree::new));

    public Component line() {
        return Component.translatable("council.hearthholm.decree_line", day, text);
    }
}
