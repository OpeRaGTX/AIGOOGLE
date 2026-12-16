package io.github.operagtx.hearthholm.world.capital;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/** SPN2: where the royal capital stands (overworld), whether it is finished and whether it is protected. */
public final class CapitalState extends SavedData {
    public static final Codec<CapitalState> CODEC = CompoundTag.CODEC.xmap(CapitalState::new, CapitalState::save);
    private static final SavedDataType<CapitalState> TYPE = new SavedDataType<>(Hearthholm.id("capital"),
            () -> new CapitalState(new CompoundTag()), CODEC, DataFixTypes.LEVEL);

    /** local y = 0 (the ground) of the capital, at the plaza centre. */
    public @Nullable BlockPos origin;
    public boolean built, building, protect = true;
    // Never move the live origin before a rebuild actually succeeds. An old, interrupted build has no
    // pending coordinates, so loading the mod must NOT stamp the replacement blueprint over that world.
    @Nullable BlockPos pending;
    boolean legacyInterrupted;
    int generation, attempt;
    private @Nullable CapitalMap map;
    private boolean mapFailed;
    /** SPN4: records (archery, race) and the hall of fame. */
    public CompoundTag games = new CompoundTag();

    private CapitalState(CompoundTag t) {
        if (t.contains("x")) origin = new BlockPos(t.getIntOr("x", 0), t.getIntOr("y", 64), t.getIntOr("z", 0));
        built = t.getBooleanOr("built", false);
        generation = t.getIntOr("generation", 0);
        attempt = t.getIntOr("attempt", generation);
        if (t.getBooleanOr("building", false) && t.contains("pending"))
            pending = BlockPos.of(t.getLongOr("pending", 0));
        building = pending != null;
        legacyInterrupted = t.getBooleanOr("legacyInterrupted", false)
                || t.getBooleanOr("building", false) && !building;
        protect = t.getBooleanOr("protect", true);
        games = t.getCompoundOrEmpty("games").copy();
    }

    private CompoundTag save() {
        CompoundTag t = new CompoundTag();
        if (origin != null) {
            t.putInt("x", origin.getX());
            t.putInt("y", origin.getY());
            t.putInt("z", origin.getZ());
        }
        t.putBoolean("built", built);
        t.putBoolean("building", building);
        if (pending != null) t.putLong("pending", pending.asLong());
        t.putBoolean("legacyInterrupted", legacyInterrupted);
        t.putInt("generation", generation);
        t.putInt("attempt", attempt);
        t.putBoolean("protect", protect);
        t.put("games", games.copy());
        return t;
    }

    public static CapitalState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public void changed() { setDirty(); }

    void begin(BlockPos at) {
        pending = at.immutable();
        building = true;
        attempt++;
        changed();
    }

    void finish(@Nullable CapitalMap completed) {
        if (completed != null) {
            origin = completed.origin;
            built = true;
            legacyInterrupted = false;
            generation = attempt;
            map = completed;
            mapFailed = false;
        }
        pending = null;
        building = false;
        changed();
    }

    /** A completed pre-upgrade town keeps its original paths, targets and arena until build force. */
    @Nullable CapitalMap map() {
        if (!built || origin == null || mapFailed) return null;
        if (map == null) {
            try {
                map = new CapitalMap(origin, CapitalData.loadMarks(generation == 0));
            } catch (IOException | RuntimeException error) {
                mapFailed = true;
                Hearthholm.LOG.error("capital: cannot read landmarks, suppressing activities", error);
            }
        }
        return map;
    }

    /** The last completed capital AND any construction site are protected across their full height. */
    public boolean contains(BlockPos p, int inflate) {
        return built && inside(origin, p, inflate) || inside(pending, p, inflate);
    }

    /** Inclusive XZ footprint of a prospective NPC village or fort, even while protection is off. */
    public boolean overlaps(int minX, int minZ, int maxX, int maxZ) {
        return built && overlaps(origin, minX, minZ, maxX, maxZ) || overlaps(pending, minX, minZ, maxX, maxZ);
    }

    private static boolean overlaps(@Nullable BlockPos center, int minX, int minZ, int maxX, int maxZ) {
        if (center == null) return false;
        int r = CapitalData.WIDTH / 2;
        return minX < center.getX() + r && maxX >= center.getX() - r
                && minZ < center.getZ() + r && maxZ >= center.getZ() - r;
    }

    private static boolean inside(@Nullable BlockPos center, BlockPos p, int inflate) {
        if (center == null) return false;
        int r = CapitalData.WIDTH / 2 + inflate;
        return p.getX() >= center.getX() - r && p.getX() < center.getX() + r
                && p.getZ() >= center.getZ() - r && p.getZ() < center.getZ() + r;
    }
}
