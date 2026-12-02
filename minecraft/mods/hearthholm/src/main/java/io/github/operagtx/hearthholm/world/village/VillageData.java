package io.github.operagtx.hearthholm.world.village;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** Wave G3: persistent state for one NPC neighbour village across the world. */
public final class VillageData {
    public static final int F_BUILT = 1;
    public static final int F_DROPPED = 2;
    public static final int F_SPAWNED = 4;
    public static final int F_RUINS = 8;
    public static final int F_RAID_ACTIVE = 16;
    public static final int F_RAID_SPAWNED = 32;
    public static final int F_RAID_ACCEPTED = 64;

    public static final class Extra {
        public static final Codec<Extra> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("attempts", 0).forGetter(e -> e.attempts),
                Codec.LONG.optionalFieldOf("last_stock_week", -1L).forGetter(e -> e.lastStockWeek),
                Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("stock_bought", Map.of()).forGetter(e -> Map.copyOf(e.stockBought)),
                Codec.INT.optionalFieldOf("trade_counter", 0).forGetter(e -> e.tradeCounter),
                Codec.INT.optionalFieldOf("exchange_season", -1).forGetter(e -> e.exchangeSeasonKey),
                Codec.STRING.optionalFieldOf("req_item", "").forGetter(e -> e.reqItemId),
                Codec.INT.optionalFieldOf("req_count", 0).forGetter(e -> e.reqCount),
                Codec.INT.optionalFieldOf("req_marks", 0).forGetter(e -> e.reqMarks),
                Codec.BOOL.optionalFieldOf("req_scroll", false).forGetter(e -> e.reqScroll),
                Codec.LONG.optionalFieldOf("req_deadline", -1L).forGetter(e -> e.reqDeadlineDay),
                UUIDUtil.CODEC.listOf().optionalFieldOf("helped", List.of()).forGetter(e -> List.copyOf(e.helpedSettlements)),
                BlockPos.CODEC.listOf().optionalFieldOf("fire_decor", List.of()).forGetter(e -> List.copyOf(e.fireDecor)),
                Codec.LONG.optionalFieldOf("fire_until", -1L).forGetter(e -> e.fireDecorUntilDay),
                Codec.LONG.optionalFieldOf("feast_invited_day", -1L).forGetter(e -> e.feastInvitedDay),
                Codec.LONG.optionalFieldOf("feast_visited_day", -1L).forGetter(e -> e.feastVisitedDay),
                Codec.LONG.optionalFieldOf("last_wedding_day", -1000L).forGetter(e -> e.lastWeddingDay)
        ).apply(i, (attempts, stockWeek, bought, trades, exSeason, rItem, rCount, rMarks, rScroll, rDead, helped, fires, fireUntil, fInv, fVis, lWed) -> {
            Extra e = new Extra();
            e.attempts = attempts;
            e.lastStockWeek = stockWeek;
            e.stockBought.putAll(bought);
            e.tradeCounter = trades;
            e.exchangeSeasonKey = exSeason;
            e.reqItemId = rItem;
            e.reqCount = rCount;
            e.reqMarks = rMarks;
            e.reqScroll = rScroll;
            e.reqDeadlineDay = rDead;
            e.helpedSettlements.addAll(helped);
            e.fireDecor.addAll(fires);
            e.fireDecorUntilDay = fireUntil;
            e.feastInvitedDay = fInv;
            e.feastVisitedDay = fVis;
            e.lastWeddingDay = lWed;
            return e;
        }));

        public int attempts;
        public long lastStockWeek = -1;
        public final Map<String, Integer> stockBought = new HashMap<>();
        public int tradeCounter;
        public int exchangeSeasonKey = -1;
        public String reqItemId = "";
        public int reqCount;
        public int reqMarks;
        public boolean reqScroll;
        public long reqDeadlineDay = -1;
        public final Set<UUID> helpedSettlements = new LinkedHashSet<>();
        public final List<BlockPos> fireDecor = new ArrayList<>();
        public long fireDecorUntilDay = -1;
        public long feastInvitedDay = -1L;
        public long feastVisitedDay = -1L;
        public long lastWeddingDay = -1000L;
    }

    public static final class RaidExtra {
        public static final Codec<RaidExtra> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.optionalFieldOf("raid_target").forGetter(r -> Optional.ofNullable(r.raidTargetSettlement)),
                UUIDUtil.CODEC.optionalFieldOf("messenger").forGetter(r -> Optional.ofNullable(r.messengerId)),
                UUIDUtil.CODEC.listOf().optionalFieldOf("raiders", List.of()).forGetter(r -> List.copyOf(r.raiderIds)),
                Codec.LONG.optionalFieldOf("raid_start", -1L).forGetter(r -> r.raidStartTick),
                Codec.LONG.optionalFieldOf("raid_end", -1L).forGetter(r -> r.raidEndTick),
                Codec.LONG.optionalFieldOf("next_raid_day", -1L).forGetter(r -> r.nextRaidDay),
                Codec.INT.optionalFieldOf("unspawned_losses", 0).forGetter(r -> r.unspawnedLosses)
        ).apply(i, (target, messenger, raiders, start, end, nextDay, lost) -> {
            RaidExtra r = new RaidExtra();
            r.raidTargetSettlement = target.orElse(null);
            r.messengerId = messenger.orElse(null);
            r.raiderIds.addAll(raiders);
            r.raidStartTick = start;
            r.raidEndTick = end;
            r.nextRaidDay = nextDay;
            r.unspawnedLosses = lost;
            return r;
        }));

        public @Nullable UUID raidTargetSettlement;
        public @Nullable UUID messengerId;
        public final List<UUID> raiderIds = new ArrayList<>();
        public long raidStartTick = -1;
        public long raidEndTick = -1;
        public long nextRaidDay = -1;
        /** G3 review: residents lost before anyone visited (NPCs not spawned yet); spawnResidents spawns that many fewer. */
        public int unspawnedLosses;
    }

    public static final Codec<VillageData> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(v -> v.id),
            Codec.LONG.fieldOf("region_key").forGetter(v -> v.regionKey),
            Codec.STRING.fieldOf("kind").forGetter(v -> v.kind.id()),
            Codec.INT.optionalFieldOf("name_index", 0).forGetter(v -> v.nameIndex),
            BlockPos.CODEC.fieldOf("stake").forGetter(v -> v.stake),
            Codec.STRING.fieldOf("facing").forGetter(v -> v.facing.getName()),
            BlockPos.CODEC.optionalFieldOf("center", BlockPos.ZERO).forGetter(v -> v.center),
            Codec.INT.optionalFieldOf("flags", 0).forGetter(v -> v.flags),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("relations", Map.of()).forGetter(v -> Map.copyOf(v.relations)),
            UUIDUtil.CODEC.listOf().optionalFieldOf("allies", List.of()).forGetter(v -> List.copyOf(v.allies)),
            UUIDUtil.CODEC.listOf().optionalFieldOf("residents", List.of()).forGetter(v -> List.copyOf(v.residentIds)),
            UUIDUtil.CODEC.optionalFieldOf("elder_id").forGetter(v -> Optional.ofNullable(v.elderId)),
            Extra.CODEC.optionalFieldOf("extra", new Extra()).forGetter(v -> v.extra),
            RaidExtra.CODEC.optionalFieldOf("raid", new RaidExtra()).forGetter(v -> v.raid)
    ).apply(i, (id, regionKey, kindStr, nameIdx, stake, facingStr, center, flags, rels, allies, residents, elder, extra, raid) -> {
        Direction dir = Direction.byName(facingStr);
        if (dir == null || !dir.getAxis().isHorizontal()) dir = Direction.SOUTH;
        VillageData v = new VillageData(id, regionKey, VillageKind.byId(kindStr), nameIdx, stake, dir);
        v.center = center.equals(BlockPos.ZERO) ? stake : center;
        v.flags = flags;
        v.relations.putAll(rels);
        v.allies.addAll(allies);
        v.residentIds.addAll(residents);
        v.elderId = elder.orElse(null);
        v.extra = extra;
        v.raid = raid;
        return v;
    }));

    public final UUID id;
    public long regionKey;
    public VillageKind kind;
    public int nameIndex;
    public BlockPos stake;
    public Direction facing;
    public BlockPos center;
    public int flags;
    public final Map<String, Integer> relations = new HashMap<>();
    public final Set<UUID> allies = new LinkedHashSet<>();
    public final List<UUID> residentIds = new ArrayList<>();
    public @Nullable UUID elderId;
    public Extra extra = new Extra();
    public RaidExtra raid = new RaidExtra();

    private transient @Nullable AABB cachedBox;

    public VillageData(UUID id, long regionKey, VillageKind kind, int nameIndex, BlockPos stake, Direction facing) {
        this.id = id;
        this.regionKey = regionKey;
        this.kind = kind;
        this.nameIndex = Math.floorMod(nameIndex, 48);
        this.stake = stake.immutable();
        this.facing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        this.center = this.stake;
    }

    public Component displayName() {
        return Component.translatable("village.hearthholm.name." + Math.floorMod(nameIndex, 48));
    }

    public boolean flag(int bit) { return (flags & bit) != 0; }
    public void setFlag(int bit, boolean on) {
        if (on) flags |= bit; else flags &= ~bit;
    }

    public boolean isBuilt() { return flag(F_BUILT); }
    public void setBuilt(boolean on) { setFlag(F_BUILT, on); cachedBox = null; }
    public boolean isDropped() { return flag(F_DROPPED); }
    public void setDropped(boolean on) { setFlag(F_DROPPED, on); }
    public boolean isResidentsSpawned() { return flag(F_SPAWNED); }
    public void setResidentsSpawned(boolean on) { setFlag(F_SPAWNED, on); }
    public boolean isRuins() { return flag(F_RUINS); }
    public void setRuins(boolean on) { setFlag(F_RUINS, on); }
    public boolean isRaidActive() { return flag(F_RAID_ACTIVE); }
    public void setRaidActive(boolean on) { setFlag(F_RAID_ACTIVE, on); }
    public boolean isRaidSpawned() { return flag(F_RAID_SPAWNED); }
    public void setRaidSpawned(boolean on) { setFlag(F_RAID_SPAWNED, on); }
    public boolean isRaidAccepted() { return flag(F_RAID_ACCEPTED); }
    public void setRaidAccepted(boolean on) { setFlag(F_RAID_ACCEPTED, on); }

    public int relation(@Nullable UUID settlementId) {
        if (settlementId == null) return Balance.VILLAGE_RELATION_START;
        return relations.getOrDefault(settlementId.toString(), Balance.VILLAGE_RELATION_START);
    }

    public int addRelation(@Nullable UUID settlementId, int delta) {
        if (settlementId == null) return Balance.VILLAGE_RELATION_START;
        int next = Mth.clamp(relation(settlementId) + delta, -100, 100);
        relations.put(settlementId.toString(), next);
        return next;
    }

    public boolean isAlly(@Nullable UUID settlementId) {
        return settlementId != null && !isRuins() && allies.contains(settlementId);
    }

    public AABB worldBox() {
        if (cachedBox != null) return cachedBox;
        Blueprint bp = BlueprintLibrary.village(kind.id());
        cachedBox = bp != null ? bp.worldBox(stake, facing) : new AABB(stake).inflate(21);
        return cachedBox;
    }
}
