package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wave N4: persistent state of an active Market Fair inside {@link Settlement} (stored in {@code Extra3} under {@code "fair"}).
 * Every field is optional so saves from before N4 load with an inactive FairState.
 */
public final class FairState {
    public boolean active;
    public long startTick = -1L;
    public long endTick = -1L;
    public long seed;
    public final List<UUID> vendors = new ArrayList<>();
    public final List<BlockPos> stalls = new ArrayList<>();

    public FairState() {}

    public FairState(boolean active, long startTick, long endTick, long seed, List<UUID> vendors, List<BlockPos> stalls) {
        this.active = active;
        this.startTick = startTick;
        this.endTick = endTick;
        this.seed = seed;
        this.vendors.addAll(vendors);
        this.stalls.addAll(stalls);
    }

    public static final Codec<FairState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.BOOL.optionalFieldOf("active", false).forGetter(f -> f.active),
            Codec.LONG.optionalFieldOf("start_tick", -1L).forGetter(f -> f.startTick),
            Codec.LONG.optionalFieldOf("end_tick", -1L).forGetter(f -> f.endTick),
            Codec.LONG.optionalFieldOf("seed", 0L).forGetter(f -> f.seed),
            UUIDUtil.CODEC.listOf().optionalFieldOf("vendors", List.of()).forGetter(f -> List.copyOf(f.vendors)),
            BlockPos.CODEC.listOf().optionalFieldOf("stalls", List.of()).forGetter(f -> List.copyOf(f.stalls))
    ).apply(i, FairState::new));
}
