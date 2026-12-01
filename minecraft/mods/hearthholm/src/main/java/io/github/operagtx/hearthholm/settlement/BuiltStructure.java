package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave P1: record of a finished settlement building used by carpenter/mason spare-time repair.
 * Persists broken block positions intentionally mined by players so craftsmen never restore them.
 */
public final class BuiltStructure {
    public static final int MAX_PLAYER_BROKEN = 512;

    public static final Codec<BuiltStructure> CODEC = RecordCodecBuilder.create(i -> i.group(
            Identifier.CODEC.fieldOf("blueprint").forGetter(s -> s.blueprintId),
            BlockPos.CODEC.fieldOf("origin").forGetter(s -> s.origin),
            Direction.CODEC.optionalFieldOf("facing", Direction.SOUTH).forGetter(s -> s.facing),
            BlockPos.CODEC.listOf().optionalFieldOf("player_broken", List.of()).forGetter(s -> List.copyOf(s.playerBroken))
    ).apply(i, BuiltStructure::new));

    public final Identifier blueprintId;
    public final BlockPos origin;
    public final Direction facing;
    public final Set<BlockPos> playerBroken = new LinkedHashSet<>();

    public BuiltStructure(Identifier blueprintId, BlockPos origin, Direction facing, Collection<BlockPos> playerBroken) {
        this.blueprintId = blueprintId;
        this.origin = origin.immutable();
        this.facing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        for (BlockPos p : playerBroken) {
            if (this.playerBroken.size() >= MAX_PLAYER_BROKEN) break;
            this.playerBroken.add(p.immutable());
        }
    }

    public @Nullable Blueprint blueprint() {
        return BlueprintLibrary.get(blueprintId);
    }

    public @Nullable AABB worldBox() {
        Blueprint bp = blueprint();
        return bp == null ? null : bp.worldBox(origin, facing);
    }

    public boolean contains(BlockPos p) {
        AABB box = worldBox();
        return box != null && box.contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
    }

    public boolean isPlayerBroken(BlockPos p) {
        return playerBroken.contains(p);
    }

    public boolean markPlayerBroken(BlockPos p) {
        if (playerBroken.size() >= MAX_PLAYER_BROKEN) return false;
        return playerBroken.add(p.immutable());
    }
}
