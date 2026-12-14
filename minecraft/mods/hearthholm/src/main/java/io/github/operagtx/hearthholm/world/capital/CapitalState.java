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

/** SPN2: where the royal capital stands (overworld), whether it is finished and whether it is protected. */
public final class CapitalState extends SavedData {
    public static final Codec<CapitalState> CODEC = CompoundTag.CODEC.xmap(CapitalState::new, CapitalState::save);
    private static final SavedDataType<CapitalState> TYPE = new SavedDataType<>(Hearthholm.id("capital"),
            () -> new CapitalState(new CompoundTag()), CODEC, DataFixTypes.LEVEL);

    /** local y = 0 (the ground) of the capital, at the plaza centre. */
    public @Nullable BlockPos origin;
    public boolean built, building, protect = true;
    /** SPN4: records (archery, race) and the hall of fame. */
    public CompoundTag games = new CompoundTag();

    private CapitalState(CompoundTag t) {
        if (t.contains("x")) origin = new BlockPos(t.getIntOr("x", 0), t.getIntOr("y", 64), t.getIntOr("z", 0));
        built = t.getBooleanOr("built", false);
        building = t.getBooleanOr("building", false);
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
        t.putBoolean("protect", protect);
        t.put("games", games.copy());
        return t;
    }

    public static CapitalState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public void changed() { setDirty(); }

    /** True inside the capital's walls-and-fields box (224 x 224, the whole height). */
    public boolean contains(BlockPos p, int inflate) {
        if (origin == null || !built) return false;
        int r = 112 + inflate;
        return p.getX() >= origin.getX() - r && p.getX() < origin.getX() + r
                && p.getZ() >= origin.getZ() - r && p.getZ() < origin.getZ() + r;
    }
}
