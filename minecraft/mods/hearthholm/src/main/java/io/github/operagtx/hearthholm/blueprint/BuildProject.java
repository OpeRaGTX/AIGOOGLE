package io.github.operagtx.hearthholm.blueprint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * One building queued for construction via the Construction Hammer (or managed from a Construction Stake).
 * Persisted in {@code Settlement.buildQueue} (max {@link #MAX_QUEUE} entries).
 */
public final class BuildProject {
    public static final int MAX_QUEUE = 3;

    public static final Codec<BuildProject> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(p -> p.id),
            Identifier.CODEC.fieldOf("blueprint").forGetter(p -> p.blueprintId),
            BlockPos.CODEC.fieldOf("origin").forGetter(p -> p.origin),
            Codec.INT.optionalFieldOf("facing", Direction.SOUTH.get2DDataValue()).forGetter(p -> p.facing.get2DDataValue()),
            Codec.INT.optionalFieldOf("progress", 0).forGetter(p -> p.progress),
            Codec.BOOL.optionalFieldOf("active", true).forGetter(p -> p.active),
            Codec.BOOL.optionalFieldOf("council", false).forGetter(p -> p.council),
            Codec.LONG.optionalFieldOf("start_at", 0L).forGetter(p -> p.startAt)
    ).apply(i, (id, bp, origin, facingOrd, progress, active, council, startAt) -> {
        Direction dir = Direction.from2DDataValue(facingOrd);
        if (!dir.getAxis().isHorizontal()) dir = Direction.SOUTH;
        return new BuildProject(id, bp, origin, dir, Math.max(0, progress), active, council, startAt);
    }));

    public final UUID id;
    public final Identifier blueprintId;
    public final BlockPos origin;
    public final Direction facing;
    public int progress;
    public boolean active;
    public final boolean council;
    public long startAt;
    /** Runtime-only: UUID of the Builder settler currently working on this project. */
    public @Nullable UUID workerId;

    public BuildProject(UUID id, Identifier blueprintId, BlockPos origin, Direction facing, int progress, boolean active) {
        this(id, blueprintId, origin, facing, progress, active, false, 0L);
    }

    public BuildProject(UUID id, Identifier blueprintId, BlockPos origin, Direction facing,
                        int progress, boolean active, boolean council, long startAt) {
        this.id = id;
        this.blueprintId = blueprintId;
        this.origin = origin.immutable();
        this.facing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        this.progress = progress;
        this.active = active;
        this.council = council;
        this.startAt = Math.max(0L, startAt);
    }

    public static BuildProject create(Identifier blueprintId, BlockPos origin, Direction facing) {
        return new BuildProject(UUID.randomUUID(), blueprintId, origin, facing, 0, true);
    }

    public static BuildProject createCouncil(Identifier blueprintId, BlockPos origin, Direction facing, long startAt) {
        return new BuildProject(UUID.randomUUID(), blueprintId, origin, facing, 0, false, true, startAt);
    }

    public @Nullable Blueprint blueprint() {
        return BlueprintLibrary.get(blueprintId);
    }

    public int totalOps() {
        Blueprint bp = blueprint();
        return bp == null ? 0 : bp.ops(origin, facing).size();
    }
}
