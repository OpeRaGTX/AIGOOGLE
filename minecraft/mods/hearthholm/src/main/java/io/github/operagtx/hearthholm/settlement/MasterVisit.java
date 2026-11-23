package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistent state of the Traveling Master visiting a settlement's tavern.
 * Stored inside {@link Settlement} (optional field so existing saves load seamlessly).
 */
public final class MasterVisit {
    public static final int STAGE_GREET = 0;      // Waiting for fine tavern food treat
    public static final int STAGE_ERRAND = 1;     // Mini-errand active
    public static final int STAGE_REWARD = 2;     // Errand done: pick gift OR train a settler (+1 star)
    public static final int STAGE_FAREWELL = 3;   // Reward claimed, saying goodbye & leaving

    public long lastMasterDay = -1;
    public long masterEnd = -1;
    public @Nullable UUID entityId;
    public String archetypeId = "";
    public int visitSeed;
    public int stage = STAGE_GREET;
    public boolean departing;

    public boolean isHere(long gameTime) {
        return entityId != null && masterEnd > gameTime && !archetypeId.isEmpty();
    }

    public boolean hasActiveEntity() {
        return entityId != null && !archetypeId.isEmpty();
    }

    public void clearActive() {
        entityId = null;
        masterEnd = -1;
        archetypeId = "";
        stage = STAGE_GREET;
        departing = false;
    }

    public static final Codec<MasterVisit> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("last_day", -1L).forGetter(m -> m.lastMasterDay),
            Codec.LONG.optionalFieldOf("end_time", -1L).forGetter(m -> m.masterEnd),
            UUIDUtil.CODEC.optionalFieldOf("entity").forGetter(m -> Optional.ofNullable(m.entityId)),
            Codec.STRING.optionalFieldOf("archetype", "").forGetter(m -> m.archetypeId),
            Codec.INT.optionalFieldOf("seed", 0).forGetter(m -> m.visitSeed),
            Codec.INT.optionalFieldOf("stage", STAGE_GREET).forGetter(m -> m.stage),
            Codec.BOOL.optionalFieldOf("departing", false).forGetter(m -> m.departing)
    ).apply(i, (ld, end, ent, arch, seed, st, dep) -> {
        MasterVisit m = new MasterVisit();
        m.lastMasterDay = ld;
        m.masterEnd = end;
        m.entityId = ent.orElse(null);
        m.archetypeId = arch;
        m.visitSeed = seed;
        m.stage = st;
        m.departing = dep;
        return m;
    }));
}
