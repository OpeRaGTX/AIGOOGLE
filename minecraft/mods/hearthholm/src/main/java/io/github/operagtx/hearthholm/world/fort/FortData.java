package io.github.operagtx.hearthholm.world.fort;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.threat.RiftState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Wave G2: persistent state of one Ashborn camp, fort or warcamp (pending or already built). */
public final class FortData {
    public static final int F_BUILT = 1;
    public static final int F_GARRISON_SPAWNED = 2;
    public static final int F_CLEARED = 4;
    public static final int F_CAPTURED = 8;
    public static final int F_CAPTAIN_DEAD = 16;
    public static final int F_RIFT_CLOSED = 32;
    public static final int F_FOUND = 64;
    public static final int F_DROPPED = 128;
    public static final int F_UNDER_RETAKE = 256;

    public static final Codec<FortData> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(f -> f.id),
            Codec.LONG.fieldOf("region_key").forGetter(f -> f.regionKey),
            Codec.STRING.fieldOf("kind").forGetter(f -> f.kind.id()),
            BlockPos.CODEC.fieldOf("stake").forGetter(f -> f.stake),
            Codec.STRING.fieldOf("facing").forGetter(f -> f.facing.getName()),
            BlockPos.CODEC.optionalFieldOf("center", BlockPos.ZERO).forGetter(f -> f.center),
            BlockPos.CODEC.optionalFieldOf("banner_pos", BlockPos.ZERO).forGetter(f -> f.bannerPos),
            Codec.INT.optionalFieldOf("flags", 0).forGetter(f -> f.flags),
            Codec.INT.optionalFieldOf("attempts", 0).forGetter(f -> f.attempts),
            UUIDUtil.CODEC.optionalFieldOf("owner").forGetter(f -> Optional.ofNullable(f.ownerSettlement)),
            Codec.LONG.optionalFieldOf("last_respawn_day", -1L).forGetter(f -> f.lastRespawnDay),
            Codec.LONG.optionalFieldOf("last_tribute_day", -1L).forGetter(f -> f.lastTributeDay),
            Codec.LONG.optionalFieldOf("last_retake_day", -1L).forGetter(f -> f.lastRetakeCheckDay),
            Codec.LONG.optionalFieldOf("retake_end_tick", -1L).forGetter(f -> f.retakeEndTick),
            Codec.INT.optionalFieldOf("rift_hp", RiftState.MAX_HP).forGetter(f -> f.riftHp),
            UUIDUtil.CODEC.listOf().optionalFieldOf("garrison", List.of()).forGetter(f -> List.copyOf(f.garrisonIds))
    ).apply(i, (id, regionKey, kindStr, stake, facingStr, center, bannerPos, flags, attempts, owner,
                lastRespawn, lastTribute, lastRetake, retakeEnd, riftHp, garrison) -> {
        Direction dir = Direction.byName(facingStr);
        if (dir == null || !dir.getAxis().isHorizontal()) dir = Direction.SOUTH;
        FortData f = new FortData(id, regionKey, FortKind.byId(kindStr), stake, dir);
        f.center = center.equals(BlockPos.ZERO) ? stake : center;
        f.bannerPos = bannerPos.equals(BlockPos.ZERO) ? stake : bannerPos;
        f.flags = flags;
        f.attempts = attempts;
        f.ownerSettlement = owner.orElse(null);
        f.lastRespawnDay = lastRespawn;
        f.lastTributeDay = lastTribute;
        f.lastRetakeCheckDay = lastRetake;
        f.retakeEndTick = retakeEnd;
        f.riftHp = riftHp;
        f.garrisonIds.addAll(garrison);
        return f;
    }));

    public final UUID id;
    public long regionKey;
    public FortKind kind;
    public BlockPos stake;
    public Direction facing;
    public BlockPos center;
    public BlockPos bannerPos;
    public int flags;
    public int attempts;
    public @Nullable UUID ownerSettlement;
    public long lastRespawnDay = -1;
    public long lastTributeDay = -1;
    public long lastRetakeCheckDay = -1;
    public long retakeEndTick = -1;
    public int riftHp = RiftState.MAX_HP;
    public final List<UUID> garrisonIds = new ArrayList<>();

    // Transient runtime state
    public transient boolean alarmed;
    public transient long nextWispTick;
    private transient @Nullable AABB cachedBox;

    public FortData(UUID id, long regionKey, FortKind kind, BlockPos stake, Direction facing) {
        this.id = id;
        this.regionKey = regionKey;
        this.kind = kind;
        this.stake = stake.immutable();
        this.facing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        this.center = this.stake;
        this.bannerPos = this.stake;
    }

    public static long packRegion(int rx, int rz) {
        return ((long) rx << 32) | (rz & 0xffffffffL);
    }

    public static int regionX(long key) {
        return (int) (key >> 32);
    }

    public static int regionZ(long key) {
        return (int) key;
    }

    public boolean flag(int bit) { return (flags & bit) != 0; }
    public void setFlag(int bit, boolean on) {
        if (on) flags |= bit; else flags &= ~bit;
    }

    public boolean isBuilt() { return flag(F_BUILT); }
    public void setBuilt(boolean on) { setFlag(F_BUILT, on); cachedBox = null; }
    public boolean isGarrisonSpawned() { return flag(F_GARRISON_SPAWNED); }
    public void setGarrisonSpawned(boolean on) { setFlag(F_GARRISON_SPAWNED, on); }
    public boolean isCleared() { return flag(F_CLEARED); }
    public void setCleared(boolean on) { setFlag(F_CLEARED, on); }
    public boolean isCaptured() { return flag(F_CAPTURED); }
    public void setCaptured(boolean on) { setFlag(F_CAPTURED, on); }
    public boolean isCaptainDead() { return flag(F_CAPTAIN_DEAD); }
    public void setCaptainDead(boolean on) { setFlag(F_CAPTAIN_DEAD, on); }
    public boolean isRiftClosed() { return flag(F_RIFT_CLOSED); }
    public void setRiftClosed(boolean on) { setFlag(F_RIFT_CLOSED, on); }
    public boolean isFound() { return flag(F_FOUND); }
    public void setFound(boolean on) { setFlag(F_FOUND, on); }
    public boolean isDropped() { return flag(F_DROPPED); }
    public void setDropped(boolean on) { setFlag(F_DROPPED, on); }
    public boolean isUnderRetake() { return flag(F_UNDER_RETAKE); }
    public void setUnderRetake(boolean on) { setFlag(F_UNDER_RETAKE, on); }

    public AABB worldBox() {
        if (cachedBox != null) return cachedBox;
        Blueprint bp = BlueprintLibrary.fort(kind.id());
        cachedBox = bp != null ? bp.worldBox(stake, facing) : new AABB(stake).inflate(16);
        return cachedBox;
    }
}
