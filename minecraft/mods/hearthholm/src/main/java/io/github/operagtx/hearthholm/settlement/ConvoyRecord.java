package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Wave T3/V1: an in-transit convoy stored on the destination {@link Settlement#convoys}.
 * Cargo, marks and serialized settler NBT survive chunk unloads, world reloads, and full warehouses.
 */
public record ConvoyRecord(
        UUID id,
        UUID from,
        String fromName,
        long departTick,
        long arriveTick,
        List<ItemStack> cargo,
        @Nullable UUID mover,
        CompoundTag moverData,
        @Nullable UUID partnerMover,
        CompoundTag partnerMoverData,
        @Nullable UUID bride,
        boolean fromVillage,
        String villageKind,
        boolean returning,
        int marks,
        String kind
) {
    public ConvoyRecord(UUID from, List<ItemStack> cargo, long arriveTick, @Nullable UUID mover, @Nullable UUID bride) {
        this(UUID.randomUUID(), from, "", 0L, arriveTick, cargo, mover, new CompoundTag(),
                null, new CompoundTag(), bride, false, "", false, 0, "");
    }

    public ConvoyRecord(UUID id, UUID from, String fromName, long departTick, long arriveTick,
                        List<ItemStack> cargo, @Nullable UUID mover, CompoundTag moverData,
                        @Nullable UUID partnerMover, CompoundTag partnerMoverData, @Nullable UUID bride,
                        boolean fromVillage, String villageKind, boolean returning) {
        this(id, from, fromName, departTick, arriveTick, cargo, mover, moverData, partnerMover,
                partnerMoverData, bride, fromVillage, villageKind, returning, 0, "");
    }

    public static final Codec<ConvoyRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.optionalFieldOf("id", UUID.randomUUID()).forGetter(ConvoyRecord::id),
            UUIDUtil.CODEC.fieldOf("from").forGetter(ConvoyRecord::from),
            Codec.STRING.optionalFieldOf("from_name", "").forGetter(ConvoyRecord::fromName),
            Codec.LONG.optionalFieldOf("depart_tick", 0L).forGetter(ConvoyRecord::departTick),
            Codec.LONG.optionalFieldOf("arrive_tick", 0L).forGetter(ConvoyRecord::arriveTick),
            ItemStack.CODEC.listOf().optionalFieldOf("cargo", List.of()).forGetter(c -> {
                List<ItemStack> clean = new ArrayList<>();
                for (ItemStack st : c.cargo()) if (!st.isEmpty()) clean.add(st);
                return clean;
            }),
            UUIDUtil.CODEC.optionalFieldOf("mover").forGetter(c -> Optional.ofNullable(c.mover())),
            CompoundTag.CODEC.optionalFieldOf("mover_data", new CompoundTag()).forGetter(ConvoyRecord::moverData),
            UUIDUtil.CODEC.optionalFieldOf("partner_mover").forGetter(c -> Optional.ofNullable(c.partnerMover())),
            CompoundTag.CODEC.optionalFieldOf("partner_mover_data", new CompoundTag()).forGetter(ConvoyRecord::partnerMoverData),
            UUIDUtil.CODEC.optionalFieldOf("bride").forGetter(c -> Optional.ofNullable(c.bride())),
            Codec.BOOL.optionalFieldOf("from_village", false).forGetter(ConvoyRecord::fromVillage),
            Codec.STRING.optionalFieldOf("village_kind", "").forGetter(ConvoyRecord::villageKind),
            Codec.BOOL.optionalFieldOf("returning", false).forGetter(ConvoyRecord::returning),
            Codec.INT.optionalFieldOf("marks", 0).forGetter(ConvoyRecord::marks),
            Codec.STRING.optionalFieldOf("kind", "").forGetter(ConvoyRecord::kind)
    ).apply(i, (id, from, fromName, dep, arr, cargo, mover, mData, pMover, pData, bride, fromVil, vKind, ret, marks, kind) ->
            new ConvoyRecord(id, from, fromName, dep, arr, List.copyOf(cargo),
                    mover.orElse(null), mData, pMover.orElse(null), pData,
                    bride.orElse(null), fromVil, vKind, ret, Math.max(0, marks), kind == null ? "" : kind)));

    public ConvoyRecord withRemainingCargo(List<ItemStack> remaining) {
        return withRemaining(remaining, marks);
    }

    public ConvoyRecord withRemaining(List<ItemStack> remaining, int remainingMarks) {
        return new ConvoyRecord(id, from, fromName, departTick, arriveTick, List.copyOf(remaining),
                null, new CompoundTag(), null, new CompoundTag(), null, fromVillage, villageKind, returning,
                Math.max(0, remainingMarks), kind);
    }

    public ConvoyRecord asReturning(long now) {
        return new ConvoyRecord(id, from, fromName, departTick, now, cargo,
                mover, moverData, partnerMover, partnerMoverData, null, false, "", true, marks, kind);
    }

    /** Compact history/status entry for the Roads screen's "Latest convoys" list. */
    public record ConvoyLog(
            UUID convoyId,
            UUID other,
            String otherName,
            boolean outgoing,
            long day,
            long arriveTick,
            Component summary,
            boolean arrived
    ) {
        public static final int MAX_LOGS = 10;

        public static final Codec<ConvoyLog> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.optionalFieldOf("convoy_id", UUID.randomUUID()).forGetter(ConvoyLog::convoyId),
                UUIDUtil.CODEC.fieldOf("other").forGetter(ConvoyLog::other),
                Codec.STRING.optionalFieldOf("other_name", "").forGetter(ConvoyLog::otherName),
                Codec.BOOL.optionalFieldOf("outgoing", false).forGetter(ConvoyLog::outgoing),
                Codec.LONG.optionalFieldOf("day", 1L).forGetter(ConvoyLog::day),
                Codec.LONG.optionalFieldOf("arrive_tick", 0L).forGetter(ConvoyLog::arriveTick),
                ComponentSerialization.CODEC.optionalFieldOf("summary", Component.empty()).forGetter(ConvoyLog::summary),
                Codec.BOOL.optionalFieldOf("arrived", false).forGetter(ConvoyLog::arrived)
        ).apply(i, ConvoyLog::new));

        public ConvoyLog markArrived(long arrivedDay) {
            return new ConvoyLog(convoyId, other, otherName, outgoing, arrivedDay, arriveTick, summary, true);
        }
    }
}
