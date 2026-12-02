package io.github.operagtx.hearthholm.world.village;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.social.BubbleLines;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Wave G3: lightweight brain activity for foreign village NPCs, messengers, and allied defenders
 * so they reuse {@link SettlerEntity} cleanly without full town-hall jobs or needs decay.
 */
public final class ForeignVillageActivity implements Activity {
    private final SettlerEntity s;
    private @Nullable MoveTo walk;
    private int wait;
    private int pointIndex;
    private boolean departed;

    public ForeignVillageActivity(SettlerEntity s) {
        this.s = s;
    }

    @Override
    public boolean wants() {
        return VillageResidents.isForeign(s)
                || io.github.operagtx.hearthholm.town.diplomacy.Aid.isHelper(s)
                || io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.isGuest(s);
    }

    @Override
    public void stop() {
        if (s.isSleeping()) s.stopSleeping();
        if (walk != null) walk.stop(s);
        walk = null;
        departed = false;
    }

    public @Nullable MoveTo currentWalk() {
        return walk;
    }

    public void setWalk(@Nullable MoveTo next) {
        if (this.walk != null && this.walk != next) this.walk.stop(s);
        this.walk = next;
    }

    public boolean isDeparted() {
        return departed;
    }

    public void setDeparted(boolean departed) {
        this.departed = departed;
    }

    public int waitTicks() {
        return wait;
    }

    public void setWaitTicks(int wait) {
        this.wait = wait;
    }

    @Override
    public boolean tick() {
        if (!(s.level() instanceof ServerLevel sl)) return true;
        s.setFood(SettlerEntity.MAX_FOOD);

        if (io.github.operagtx.hearthholm.town.diplomacy.Aid.isHelper(s)) {
            return io.github.operagtx.hearthholm.town.diplomacy.Aid.tickHelper(sl, s, this);
        }
        if (io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.isGuest(s)) {
            return io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.tickGuest(sl, s, this);
        }
        if (VillageResidents.isGuest(s)) {
            return VillageFeasts.tickGuest(sl, s, this);
        }
        if (VillageResidents.isAlly(s)) {
            return VillageAlliance.tickAlly(sl, s, this);
        }
        if (VillageResidents.isMessenger(s)) {
            return VillageAid.tickMessenger(sl, s, this);
        }

        // G3 review: a resident lost while its chunk was unloaded (refused call, ruins) is no longer on the village roll;
        // it vanishes on its first tick instead of wandering the ruins forever
        var vid = VillageResidents.villageIdOf(s);
        VillageData owner = vid == null ? null : NeighbourState.get(sl.getServer()).byId(vid);
        if (owner == null || owner.isRuins() || !owner.residentIds.contains(s.getUUID())) {
            s.discard();
            return false;
        }
        if (s.getUUID().equals(owner.elderId) && !VillageResidents.isElder(s)) {
            s.setCosmeticProfession(VillageResidents.ELDER_PROF);   // promoted while unloaded
            s.addTag(VillageResidents.TAG_ELDER);
        }
        UUIDKey resolved = resolveVillage(sl);
        if (resolved == null) {
            if (walk != null) walk.tick(s);
            return true;
        }
        VillageData v = resolved.v;
        Blueprint bp = resolved.bp;
        JsonObject meta = resolved.meta;

        // During a raid on their village, non-combat villagers shelter near the hall
        if (v.isRaidActive()) {
            if (s.isSleeping()) s.stopSleeping();
            s.setStatus("village_resident");
            JsonArray e = meta.getAsJsonArray("elder");
            BlockPos shelter = e != null ? VillageResidents.worldPos(bp, v, e) : v.center;
            stepWalkToward(shelter, 3.0);
            return true;
        }

        // Elder stays near the elder marker by day (and even at dusk if a player is close)
        long tod = Math.floorMod(sl.getOverworldClockTime(), 24000L);
        boolean night = tod >= 12800L && tod < 23400L;
        boolean playerNear = sl.getNearestPlayer(s, 9.0) != null;

        if (night && !(VillageResidents.isElder(s) && playerNear)) {
            BlockPos bedPos = assignedBed(v, bp, meta);
            if (bedPos != null && !s.isSleeping()) {
                BlockState bs = sl.getBlockState(bedPos);
                if (bs.getBlock() instanceof BedBlock) {
                    BlockPos sleepTarget = bs.getValue(BedBlock.PART) == BedPart.FOOT
                            ? bedPos.relative(bs.getValue(BedBlock.FACING))
                            : bedPos;
                    if (s.blockPosition().distSqr(sleepTarget) <= 6.25) {
                        BlockState hs = sl.getBlockState(sleepTarget);
                        if (hs.getBlock() instanceof BedBlock && !hs.getValue(BedBlock.OCCUPIED)) {
                            s.startSleeping(sleepTarget);
                            setWalk(null);
                            return true;
                        }
                    } else {
                        if (walk == null) setWalk(MoveTo.block(sleepTarget, 1.8));
                        else if (walk.tick(s) != Task.Status.RUNNING) setWalk(null);
                        return true;
                    }
                }
            }
            if (s.isSleeping()) {
                s.setStatus("sleeping");
                return true;
            }
        } else if (s.isSleeping()) {
            s.stopSleeping();
        }

        if (VillageResidents.isElder(s)) {
            s.setStatus("village_elder");
            JsonArray e = meta.getAsJsonArray("elder");
            BlockPos post = e != null ? VillageResidents.worldPos(bp, v, e) : v.center;
            Player near = sl.getNearestPlayer(s, 7.0);
            if (near != null) {
                s.getLookControl().setLookAt(near, 30f, 30f);
                if (s.blockPosition().distSqr(post) > 16) stepWalkToward(post, 1.8);
                else if (walk != null) setWalk(null);
            } else if (s.blockPosition().distSqr(post) > 9) {
                stepWalkToward(post, 1.8);
            } else if (walk != null) {
                if (walk.tick(s) != Task.Status.RUNNING) setWalk(null);
            }
            maybeAmbientBubble(sl, v);
            return true;
        }

        // Regular village resident daytime routine: stroll between work/market/resident markers
        s.setStatus("village_resident");
        if (walk != null) {
            if (walk.tick(s) != Task.Status.RUNNING) setWalk(null);
            return true;
        }
        if (--wait > 0) return true;
        wait = 100 + s.getRandom().nextInt(160);
        BlockPos dest = pickStrollTarget(v, bp, meta);
        if (dest != null) {
            setWalk(new MoveTo(Vec3.atBottomCenterOf(dest), 2.2, 0.42).noHop());
        }
        maybeAmbientBubble(sl, v);
        return true;
    }

    private void stepWalkToward(BlockPos target, double reach) {
        if (walk != null) {
            if (walk.tick(s) != Task.Status.RUNNING) setWalk(null);
            return;
        }
        if (s.blockPosition().distSqr(target) > reach * reach) {
            setWalk(new MoveTo(Vec3.atBottomCenterOf(target), reach, 0.45).noHop());
        }
    }

    private @Nullable BlockPos assignedBed(VillageData v, Blueprint bp, JsonObject meta) {
        int idx = v.residentIds.indexOf(s.getUUID());
        if (idx < 0) idx = Math.abs(s.getUUID().hashCode());
        return VillageResidents.markerPos(bp, v, meta, "beds", idx);
    }

    private @Nullable BlockPos pickStrollTarget(VillageData v, Blueprint bp, JsonObject meta) {
        pointIndex++;
        if (pointIndex % 3 == 0) {
            BlockPos m = VillageResidents.markerPos(bp, v, meta, "market", pointIndex);
            if (m != null) return m;
        }
        return VillageResidents.markerPos(bp, v, meta, "residents", pointIndex);
    }

    private void maybeAmbientBubble(ServerLevel sl, VillageData v) {
        if (s.hasBubble() || s.tickCount % 140 != 0 || s.getRandom().nextInt(3) != 0) return;
        Settlement near = SettlementManager.get(sl.getServer()).near(sl.dimension(), v.center, 1200);
        int rel = near != null ? v.relation(near.id) : 10;
        String pool = rel < 0 ? "village_cold" : "village_ambient";
        int idx = BubbleLines.pickIndex(pool, s.getRandom(), -1);
        if (idx >= 0) {
            Component line = BubbleLines.line(pool, idx, v.displayName().getString(), "");
            if (line != null) s.showBubble(line, 80);
        }
    }

    private record UUIDKey(VillageData v, Blueprint bp, JsonObject meta) {}

    private @Nullable UUIDKey resolveVillage(ServerLevel sl) {
        var vid = VillageResidents.villageIdOf(s);
        if (vid == null) return null;
        VillageData v = NeighbourState.get(sl.getServer()).byId(vid);
        if (v == null || v.isRuins()) return null;
        Blueprint bp = BlueprintLibrary.village(v.kind.id());
        JsonObject meta = BlueprintLibrary.villageMeta(v.kind.id());
        if (bp == null || meta == null) return null;
        return new UUIDKey(v, bp, meta);
    }
}
