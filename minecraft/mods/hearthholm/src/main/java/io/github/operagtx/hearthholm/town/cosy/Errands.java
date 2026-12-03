package io.github.operagtx.hearthholm.town.cosy;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wave U1: short errands the cosy systems hand to residents (go to the new house, light the lamps, tend the pet).
 * {@link CosyActivity} walks the stops in order. Runtime only: a restart simply drops them and the systems re-assign.
 */
public final class Errands {
    /** What happens when the resident reaches a stop; returns false to skip the linger there. */
    public interface StopAction { boolean at(SettlerEntity s, BlockPos stop); }

    /**
     * @param kind       owner system ("housewarming", "lights", "pet")
     * @param stops      the places to walk to, in order
     * @param status     status key shown above the head
     * @param bubble     bubble situation spoken at the stops (or null)
     * @param linger     ticks spent at each stop
     * @param duringWork may run during the resident's working hours (the night guard's lamp round)
     */
    public record Errand(String kind, List<BlockPos> stops, String status, @Nullable String bubble, int linger,
                         @Nullable StopAction action, long deadline, boolean duringWork) {}

    private static final Map<UUID, Errand> BY_SETTLER = new HashMap<>();

    private Errands() {}

    public static void assign(UUID settler, Errand e) { BY_SETTLER.put(settler, e); }

    public static @Nullable Errand get(UUID settler) { return BY_SETTLER.get(settler); }

    public static boolean busy(UUID settler) { return BY_SETTLER.containsKey(settler); }

    public static boolean busyWith(UUID settler, String kind) {
        Errand e = BY_SETTLER.get(settler);
        return e != null && e.kind().equals(kind);
    }

    /** Removes the errand only if it is still this one (a newer errand stays). */
    public static void finish(UUID settler, Errand e) { BY_SETTLER.remove(settler, e); }

    public static void cancel(UUID settler) { BY_SETTLER.remove(settler); }

    public static void cancelKind(String kind) { BY_SETTLER.values().removeIf(e -> e.kind().equals(kind)); }

    public static void reset() { BY_SETTLER.clear(); }
}
