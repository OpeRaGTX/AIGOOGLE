package io.github.operagtx.hearthholm.town.cosy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Wave U1: a family pet. {@code entity} is the vanilla Cat or Wolf, {@code home} the house anchor it belongs to,
 * {@code owner} the head of the family (a resident; null while the house stands empty).
 */
public record PetRecord(UUID entity, String kind, int nameIndex, BlockPos home, @Nullable UUID owner,
                        long adoptedDay, long lastFedDay, long missingSince) {
    public static final String CAT = "cat", DOG = "dog";

    public static final Codec<PetRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.STRING_CODEC.fieldOf("entity").forGetter(PetRecord::entity),
            Codec.STRING.optionalFieldOf("kind", CAT).forGetter(PetRecord::kind),
            Codec.INT.optionalFieldOf("name", 0).forGetter(PetRecord::nameIndex),
            BlockPos.CODEC.fieldOf("home").forGetter(PetRecord::home),
            UUIDUtil.STRING_CODEC.optionalFieldOf("owner").forGetter(r -> Optional.ofNullable(r.owner())),
            Codec.LONG.optionalFieldOf("adopted", 0L).forGetter(PetRecord::adoptedDay),
            Codec.LONG.optionalFieldOf("fed", -1L).forGetter(PetRecord::lastFedDay),
            Codec.LONG.optionalFieldOf("missing", -1L).forGetter(PetRecord::missingSince)
    ).apply(i, (e, k, n, h, o, a, f, m) -> new PetRecord(e, k, n, h, o.orElse(null), a, f, m)));

    public boolean isDog() { return DOG.equals(kind); }

    public String nameKey() { return "pet.hearthholm.name." + kind + "." + nameIndex; }

    public PetRecord withOwner(@Nullable UUID o, BlockPos h) { return new PetRecord(entity, kind, nameIndex, h, o, adoptedDay, lastFedDay, missingSince); }

    public PetRecord withFed(long day) { return new PetRecord(entity, kind, nameIndex, home, owner, adoptedDay, day, missingSince); }

    public PetRecord withMissing(long day) { return new PetRecord(entity, kind, nameIndex, home, owner, adoptedDay, lastFedDay, day); }
}
