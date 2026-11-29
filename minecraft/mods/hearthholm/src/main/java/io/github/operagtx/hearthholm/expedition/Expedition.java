package io.github.operagtx.hearthholm.expedition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.core.Professions;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

/**
 * Persistent state for an active or completed settlement expedition.
 * Stored in {@code Settlement.Extra3} with all fields optional/backwards-compatible.
 */
public record Expedition(
        UUID id,
        String destination,
        long departTick,
        long returnTick,
        long seed,
        List<StoredMember> members,
        int state,
        net.minecraft.core.BlockPos tablePos
) {
    public static final int STATE_GATHERING = 0;
    public static final int STATE_AWAY = 1;
    public static final int STATE_DONE = 2;

    public Expedition(UUID id, String destination, long departTick, long returnTick, long seed,
                      List<StoredMember> members, int state) {
        this(id, destination, departTick, returnTick, seed, members, state, net.minecraft.core.BlockPos.ZERO);
    }

    public static final Codec<Expedition> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(Expedition::id),
            Codec.STRING.fieldOf("destination").forGetter(Expedition::destination),
            Codec.LONG.optionalFieldOf("depart_tick", 0L).forGetter(Expedition::departTick),
            Codec.LONG.optionalFieldOf("return_tick", 0L).forGetter(Expedition::returnTick),
            Codec.LONG.optionalFieldOf("seed", 0L).forGetter(Expedition::seed),
            StoredMember.CODEC.listOf().optionalFieldOf("members", List.of()).forGetter(Expedition::members),
            Codec.INT.optionalFieldOf("state", STATE_AWAY).forGetter(Expedition::state),
            net.minecraft.core.BlockPos.CODEC.optionalFieldOf("table_pos", net.minecraft.core.BlockPos.ZERO).forGetter(Expedition::tablePos)
    ).apply(i, Expedition::new));

    public Expedition withState(int newState, List<StoredMember> updatedMembers) {
        return new Expedition(id, destination, departTick, returnTick, seed, updatedMembers, newState, tablePos);
    }

    /** Full serialized settler entity + summary metadata so the resident can leave and return intact. */
    public record StoredMember(
            UUID uuid,
            CompoundTag entityData,
            String name,
            Identifier profession,
            int level,
            int power,
            boolean packed
    ) {
        public StoredMember(UUID uuid, CompoundTag entityData) {
            this(uuid, entityData, "?", Professions.UNEMPLOYED_ID, 1, 10, !entityData.isEmpty());
        }

        public static final Codec<StoredMember> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("uuid").forGetter(StoredMember::uuid),
                CompoundTag.CODEC.optionalFieldOf("entity_data", new CompoundTag()).forGetter(StoredMember::entityData),
                Codec.STRING.optionalFieldOf("name", "?").forGetter(StoredMember::name),
                Identifier.CODEC.optionalFieldOf("profession", Professions.UNEMPLOYED_ID).forGetter(StoredMember::profession),
                Codec.INT.optionalFieldOf("level", 1).forGetter(StoredMember::level),
                Codec.INT.optionalFieldOf("power", 10).forGetter(StoredMember::power),
                Codec.BOOL.optionalFieldOf("packed", true).forGetter(StoredMember::packed)
        ).apply(i, StoredMember::new));

        public StoredMember withEntityData(CompoundTag tag) {
            return new StoredMember(uuid, tag, name, profession, level, power, true);
        }
    }

    /** Completed expedition summary saved for the Expedition Journal (newest first). */
    public record HistoryEntry(
            UUID id,
            String destination,
            long departTick,
            long returnTick,
            boolean success,
            List<String> memberNames,
            List<Component> events,
            List<ItemStack> lootSummary,
            int xpEach,
            String fallenName
    ) {
        public static final Codec<HistoryEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(HistoryEntry::id),
                Codec.STRING.fieldOf("destination").forGetter(HistoryEntry::destination),
                Codec.LONG.optionalFieldOf("depart_tick", 0L).forGetter(HistoryEntry::departTick),
                Codec.LONG.optionalFieldOf("return_tick", 0L).forGetter(HistoryEntry::returnTick),
                Codec.BOOL.optionalFieldOf("success", true).forGetter(HistoryEntry::success),
                Codec.STRING.listOf().optionalFieldOf("members", List.of()).forGetter(HistoryEntry::memberNames),
                ComponentSerialization.CODEC.listOf().optionalFieldOf("events", List.of()).forGetter(HistoryEntry::events),
                ItemStack.CODEC.listOf().optionalFieldOf("loot", List.of()).forGetter(HistoryEntry::lootSummary),
                Codec.INT.optionalFieldOf("xp_each", 0).forGetter(HistoryEntry::xpEach),
                Codec.STRING.optionalFieldOf("fallen", "").forGetter(HistoryEntry::fallenName)
        ).apply(i, HistoryEntry::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, HistoryEntry> STREAM_CODEC =
                StreamCodec.of(HistoryEntry::write, HistoryEntry::read);

        private static void write(RegistryFriendlyByteBuf b, HistoryEntry e) {
            UUIDUtil.STREAM_CODEC.encode(b, e.id);
            b.writeUtf(e.destination, 64);
            b.writeVarLong(e.departTick);
            b.writeVarLong(e.returnTick);
            b.writeBoolean(e.success);
            b.writeVarInt(e.memberNames.size());
            for (String s : e.memberNames) b.writeUtf(s, 64);
            b.writeVarInt(e.events.size());
            for (Component c : e.events) ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, c);
            b.writeVarInt(e.lootSummary.size());
            for (ItemStack st : e.lootSummary) ItemStack.OPTIONAL_STREAM_CODEC.encode(b, st);
            b.writeVarInt(e.xpEach);
            b.writeUtf(e.fallenName, 64);
        }

        private static HistoryEntry read(RegistryFriendlyByteBuf b) {
            UUID id = UUIDUtil.STREAM_CODEC.decode(b);
            String dest = b.readUtf(64);
            long dep = b.readVarLong();
            long ret = b.readVarLong();
            boolean ok = b.readBoolean();
            int mn = b.readVarInt();
            List<String> names = new java.util.ArrayList<>(mn);
            for (int i = 0; i < mn; i++) names.add(b.readUtf(64));
            int en = b.readVarInt();
            List<Component> evs = new java.util.ArrayList<>(en);
            for (int i = 0; i < en; i++) evs.add(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b));
            int ln = b.readVarInt();
            List<ItemStack> loot = new java.util.ArrayList<>(ln);
            for (int i = 0; i < ln; i++) loot.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(b));
            int xp = b.readVarInt();
            String fallen = b.readUtf(64);
            return new HistoryEntry(id, dest, dep, ret, ok, names, evs, loot, xp, fallen);
        }
    }
}
