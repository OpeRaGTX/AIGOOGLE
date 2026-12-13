package io.github.operagtx.hearthholm.town.protect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * PROT1: guests of each player town (Overworld saved data). A guest may build and break on the town's land, but may
 * not open the warehouse or use the war table. Managed with {@code /hearthholm guest} or the town hall's Owners tab.
 */
public final class Guests extends SavedData {
    private record Entry(UUID town, UUID player, String name) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("town").forGetter(Entry::town),
                UUIDUtil.CODEC.fieldOf("player").forGetter(Entry::player),
                Codec.STRING.optionalFieldOf("name", "").forGetter(Entry::name)
        ).apply(i, Entry::new));
    }

    public static final Codec<Guests> CODEC = Entry.CODEC.listOf().xmap(Guests::new, Guests::entries);

    private static final SavedDataType<Guests> TYPE = new SavedDataType<>(
            Hearthholm.id("guests"), Guests::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    /** town -> player -> name */
    private final Map<UUID, Map<UUID, String>> byTown = new LinkedHashMap<>();

    public Guests() {}

    private Guests(List<Entry> list) {
        for (Entry e : list) byTown.computeIfAbsent(e.town, k -> new LinkedHashMap<>()).put(e.player, e.name);
    }

    private List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        byTown.forEach((t, m) -> m.forEach((p, n) -> out.add(new Entry(t, p, n))));
        return out;
    }

    public static Guests get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean is(UUID town, UUID player) {
        Map<UUID, String> m = byTown.get(town);
        return m != null && m.containsKey(player);
    }

    public boolean add(UUID town, UUID player, String name) {
        Map<UUID, String> m = byTown.computeIfAbsent(town, k -> new LinkedHashMap<>());
        if (m.containsKey(player) || m.size() >= 64) return false;
        m.put(player, name);
        setDirty();
        return true;
    }

    public boolean remove(UUID town, UUID player) {
        Map<UUID, String> m = byTown.get(town);
        if (m == null || m.remove(player) == null) return false;
        if (m.isEmpty()) byTown.remove(town);
        setDirty();
        return true;
    }

    /** player -> name of a town's guests. */
    public Map<UUID, String> of(UUID town) {
        return byTown.getOrDefault(town, Map.of());
    }
}
