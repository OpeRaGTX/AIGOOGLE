package io.github.operagtx.hearthholm.town.bard;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;

/**
 * Wave B1: a ballad composed by the settlement's bard from a Chronicle event.
 * Stores translation parameters rather than baked strings so titles and verses render in each viewer's language.
 */
public record Ballad(
        String kind,
        int variant,
        Component townName,
        Component person,
        Component thing,
        long day,
        boolean sung,
        String sourceKey
) {
    public Ballad withSung() {
        return sung ? this : new Ballad(kind, variant, townName, person, thing, day, true, sourceKey);
    }

    public Component title() {
        return Component.translatable("ballad.hearthholm." + kind + "." + variant + ".title", townName, person, thing);
    }

    public Component line(int index) {
        return Component.translatable("ballad.hearthholm." + kind + "." + variant + "." + index, townName, person, thing);
    }

    public static final Codec<Ballad> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.optionalFieldOf("kind", "generic").forGetter(Ballad::kind),
            Codec.INT.optionalFieldOf("variant", 0).forGetter(Ballad::variant),
            ComponentSerialization.CODEC.optionalFieldOf("town", Component.empty()).forGetter(Ballad::townName),
            ComponentSerialization.CODEC.optionalFieldOf("person", Component.empty()).forGetter(Ballad::person),
            ComponentSerialization.CODEC.optionalFieldOf("thing", Component.empty()).forGetter(Ballad::thing),
            Codec.LONG.optionalFieldOf("day", 1L).forGetter(Ballad::day),
            Codec.BOOL.optionalFieldOf("sung", false).forGetter(Ballad::sung),
            Codec.STRING.optionalFieldOf("source_key", "").forGetter(Ballad::sourceKey)
    ).apply(i, Ballad::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, Ballad> STREAM_CODEC = StreamCodec.of(
            Ballad::write, Ballad::read);

    private static void write(RegistryFriendlyByteBuf b, Ballad v) {
        b.writeUtf(v.kind, 32);
        b.writeVarInt(v.variant);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, v.townName);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, v.person);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, v.thing);
        b.writeVarLong(v.day);
        b.writeBoolean(v.sung);
        b.writeUtf(v.sourceKey, 96);
    }

    private static Ballad read(RegistryFriendlyByteBuf b) {
        String kind = b.readUtf(32);
        int variant = b.readVarInt();
        Component town = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        Component person = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        Component thing = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        long day = b.readVarLong();
        boolean sung = b.readBoolean();
        String sourceKey = b.readUtf(96);
        return new Ballad(kind, variant, town, person, thing, day, sung, sourceKey);
    }
}
