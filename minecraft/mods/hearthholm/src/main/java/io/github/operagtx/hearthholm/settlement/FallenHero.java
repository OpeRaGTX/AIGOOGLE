package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.core.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistent record of a deceased settlement resident stored in the Town Hall Chronicle
 * and selectable when dedicating a Memorial Stone.
 */
public record FallenHero(
        UUID id,
        SettlerProfile profile,
        Identifier profession,
        int level,
        boolean defender,
        long day,
        Component cause,
        @Nullable BlockPos memorialPos,
        boolean renownAwarded
) {
    public static final Codec<FallenHero> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(FallenHero::id),
            SettlerProfile.CODEC.fieldOf("profile").forGetter(FallenHero::profile),
            Identifier.CODEC.fieldOf("profession").forGetter(FallenHero::profession),
            Codec.INT.optionalFieldOf("level", 1).forGetter(FallenHero::level),
            Codec.BOOL.optionalFieldOf("defender", false).forGetter(FallenHero::defender),
            Codec.LONG.optionalFieldOf("day", 1L).forGetter(FallenHero::day),
            ComponentSerialization.CODEC.optionalFieldOf("cause", Component.empty()).forGetter(FallenHero::cause),
            BlockPos.CODEC.optionalFieldOf("memorial_pos").forGetter(h -> Optional.ofNullable(h.memorialPos())),
            Codec.BOOL.optionalFieldOf("renown_awarded", false).forGetter(FallenHero::renownAwarded)
    ).apply(i, (id, profile, prof, lvl, def, day, cause, pos, ren) ->
            new FallenHero(id, profile, prof, lvl, def, day, cause, pos.orElse(null), ren)));

    public static final StreamCodec<RegistryFriendlyByteBuf, FallenHero> STREAM_CODEC = StreamCodec.of(
            FallenHero::write, FallenHero::read);

    private static void write(RegistryFriendlyByteBuf b, FallenHero h) {
        UUIDUtil.STREAM_CODEC.encode(b, h.id);
        SettlerProfile.STREAM_CODEC.encode(b, h.profile);
        Identifier.STREAM_CODEC.encode(b, h.profession);
        b.writeVarInt(h.level);
        b.writeBoolean(h.defender);
        b.writeVarLong(h.day);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, h.cause);
        b.writeBoolean(h.memorialPos != null);
        if (h.memorialPos != null) b.writeBlockPos(h.memorialPos);
        b.writeBoolean(h.renownAwarded);
    }

    private static FallenHero read(RegistryFriendlyByteBuf b) {
        UUID id = UUIDUtil.STREAM_CODEC.decode(b);
        SettlerProfile profile = SettlerProfile.STREAM_CODEC.decode(b);
        Identifier prof = Identifier.STREAM_CODEC.decode(b);
        int lvl = b.readVarInt();
        boolean def = b.readBoolean();
        long day = b.readVarLong();
        Component cause = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
        BlockPos pos = b.readBoolean() ? b.readBlockPos() : null;
        boolean ren = b.readBoolean();
        return new FallenHero(id, profile, prof, lvl, def, day, cause, pos, ren);
    }

    public FallenHero withMemorial(@Nullable BlockPos pos, boolean awardRenown) {
        return new FallenHero(id, profile, profession, level, defender, day, cause, pos, renownAwarded || awardRenown);
    }

    /** Visual monument style matching who rests here: 1 = defender (sword & shield crest), 2 = crafter/worker (anvil crest), 3 = civilian/harvester (floral wreath). */
    public int stoneKind() {
        if (defender || Professions.get(profession).isCombat()) return 1;
        String path = profession.getPath();
        return switch (path) {
            case "builder", "miner", "lumberjack", "carpenter", "mason", "smith", "cook", "hauler" -> 2;
            default -> 3;
        };
    }
}
