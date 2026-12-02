package io.github.operagtx.hearthholm.world.village;

import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.road.Convoys;
import io.github.operagtx.hearthholm.town.road.Migration;
import io.github.operagtx.hearthholm.town.road.Roads;
import io.github.operagtx.hearthholm.world.fort.FortLoot;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave T3: allied village guests at town festivals, village feast invitations & gifts,
 * and cross-community weddings between allied villages and player towns.
 */
public final class VillageFeasts {
    public static final String FEAST_WAYPOINT_PREFIX = "village_feast:";

    /** Test-only hook: forces allied village wedding roll to succeed on eligible days. */
    public static boolean forceVillageWeddingChance = false;

    private static final Set<String> SENT_FESTIVAL_KEYS = new HashSet<>();

    private VillageFeasts() {}

    public static void reset() {
        forceVillageWeddingChance = false;
        SENT_FESTIVAL_KEYS.clear();
    }

    public static boolean isFestivalRunning(Settlement s, long now) {
        return s.festivalActive(now) || s.festival.running();
    }

    /** Called when {@link Festival#start} or {@link Festivals#begin} begins a town celebration. */
    public static void onTownFestivalStart(ServerLevel level, Settlement s) {
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        NeighbourState state = NeighbourState.get(level.getServer());
        List<VillageData> neighbours = state.neighboursOf(s.center, Balance.VILLAGE_NEIGHBOUR_RADIUS);
        if (neighbours.isEmpty()) return;

        long now = level.getGameTime();
        long day = SettlementService.day(level);
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        long thoughtDuration = s.festivalActive(now)
                ? Math.max(400L, s.festivalEnd - now)
                : Math.max(400L, Balance.FESTIVAL_END_TOD - tod);
        long stamp = s.festivalActive(now) ? s.festivalStart : day * 10L + 1L;

        BlockPos sq = Festival.square(level, s);
        boolean anyGuests = false;

        for (VillageData v : neighbours) {
            if (!v.isAlly(s.id) || v.isRuins() || v.isRaidActive()) continue;
            String onceKey = s.id + "|" + v.id + "|" + stamp;
            if (!SENT_FESTIVAL_KEYS.add(onceKey)) continue;

            int spawned = spawnGuests(level, v, s, sq);
            if (spawned > 0) {
                anyGuests = true;
                v.addRelation(s.id, Balance.VILLAGE_GUEST_FRIENDSHIP);
                state.setDirty();
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.village_guests_arrived",
                        v.displayName(), spawned).withStyle(ChatFormatting.GOLD));
            }
        }

        if (anyGuests) {
            for (ResidentRecord rr : s.residents) {
                if (rr.isAway()) continue;
                if (level.getEntity(rr.uuid) instanceof SettlerEntity se && se.isAlive() && !se.isChild()) {
                    se.addThought("village_guests", Balance.VILLAGE_GUEST_MOOD, thoughtDuration);
                }
            }
        }
    }

    private static int spawnGuests(ServerLevel level, VillageData v, Settlement s, BlockPos sq) {
        RandomSource rnd = level.getRandom();
        Identifier[] outfits = VillageResidents.themedOutfits(v.kind);
        BlockPos gateSpot = !s.gates.isEmpty() ? s.gates.get(rnd.nextInt(s.gates.size())) : SettlementService.arrivalSpot(level, s);
        if (!level.isLoaded(gateSpot)) gateSpot = sq;
        String guestTag = VillageResidents.TAG_GUEST_PREFIX + v.id + ":" + s.id;

        int spawned = 0;
        for (int i = 0; i < Balance.VILLAGE_GUESTS; i++) {
            SettlerEntity g = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
            if (g == null) continue;
            BlockPos at = gateSpot.offset(rnd.nextInt(3) - 1, 0, rnd.nextInt(3) - 1);
            g.setup(SettlerProfile.random(rnd, false), null);
            g.setCosmeticProfession(outfits[i % outfits.length]);
            g.markArrived();
            g.setPersistenceRequired();
            g.addTag(guestTag);
            g.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
            level.addFreshEntity(g);

            int idx = BubbleLines.pickIndex("village_ambient", rnd, -1);
            if (idx >= 0) {
                Component line = BubbleLines.line("village_ambient", idx, v.displayName().getString(), "");
                if (line != null) g.showBubble(line, 100);
            }
            spawned++;
        }
        return spawned;
    }

    /** AI tick for allied festival guests inside {@link ForeignVillageActivity}. */
    public static boolean tickGuest(ServerLevel level, SettlerEntity s, ForeignVillageActivity act) {
        UUID sid = VillageResidents.targetSettlementOf(s);
        Settlement st = sid == null ? null : SettlementManager.get(level.getServer()).byId(sid);
        boolean active = st != null && st.dimension.equals(level.dimension()) && isFestivalRunning(st, level.getGameTime());
        s.setStatus("village_resident");

        if (active && !act.isDeparted()) {
            if (act.currentWalk() != null) {
                if (act.currentWalk().tick(s) != Task.Status.RUNNING) act.setWalk(null);
                return true;
            }
            if (act.waitTicks() > 0) {
                act.setWaitTicks(act.waitTicks() - 1);
                return true;
            }
            act.setWaitTicks(50 + s.getRandom().nextInt(60));
            BlockPos sq = Festival.square(level, st);
            Vec3 target = Vec3.atBottomCenterOf(sq).add(s.getRandom().nextInt(9) - 4, 0, s.getRandom().nextInt(9) - 4);
            act.setWalk(new MoveTo(target, 2.0, 0.42).noHop());
            return true;
        }

        if (!act.isDeparted()) {
            act.setDeparted(true);
            BlockPos exit = st != null ? SettlementService.arrivalSpot(level, st) : s.blockPosition().offset(16, 0, 16);
            act.setWalk(new MoveTo(Vec3.atBottomCenterOf(exit), 2.5, 0.5).noHop());
            act.setWaitTicks(220);
            return true;
        }

        if (act.currentWalk() != null && act.currentWalk().tick(s) == Task.Status.RUNNING && act.waitTicks() > 0) {
            act.setWaitTicks(act.waitTicks() - 1);
            return true;
        }
        s.discard();
        return false;
    }

    /** Removes stale festival guests when their chunk reloads after the town's festival already ended. */
    public static void onEntityLoad(Entity entity, ServerLevel level) {
        if (!(entity instanceof SettlerEntity se) || !VillageResidents.isGuest(se)) return;
        UUID sid = VillageResidents.targetSettlementOf(se);
        Settlement st = sid == null ? null : SettlementManager.get(level.getServer()).byId(sid);
        if (st == null || !st.dimension.equals(level.dimension()) || !isFestivalRunning(st, level.getGameTime())) {
            se.discard();
        }
    }

    public static int daysUntilNextFeast(long day, VillageData v) {
        int gap = Math.max(1, Balance.VILLAGE_FEAST_GAP_DAYS);
        int offset = Math.floorMod(v.id.hashCode(), gap);
        int mod = Math.floorMod((int) day, gap);
        int diff = Math.floorMod(offset - mod, gap);
        return diff;
    }

    /** Once-per-second village feast and village wedding upkeep called from {@link VillageManager#tick}. */
    public static void tick(ServerLevel overworld, VillageData v, long day, NeighbourState state) {
        if (v.isRuins() || v.allies.isEmpty()) return;

        int nextDays = daysUntilNextFeast(day, v);
        boolean feastToday = nextDays == 0;
        if (feastToday) {
            if (v.extra.feastInvitedDay != day) {
                v.extra.feastInvitedDay = day;
                state.setDirty();
                sendFeastInvites(overworld, v);
            }
            if (v.extra.feastVisitedDay != day) {
                checkPlayerFeastVisit(overworld, v, day, state);
            }
        } else if (v.extra.feastInvitedDay >= 0 && v.extra.feastInvitedDay < day) {
            v.extra.feastInvitedDay = -1L;
            state.setDirty();
            clearFeastWaypoints(overworld, v);
        }

        if (!v.isRaidActive() && day - v.extra.lastWeddingDay >= Balance.ROAD_WEDDING_GAP_DAYS) {
            tryVillageWedding(overworld, v, day, state);
        }
    }

    private static void sendFeastInvites(ServerLevel overworld, VillageData v) {
        SettlementManager mgr = SettlementManager.get(overworld.getServer());
        Set<UUID> owners = new HashSet<>();
        for (UUID sid : v.allies) {
            Settlement s = mgr.byId(sid);
            if (s != null) owners.add(s.owner);
        }
        Component msg = Component.translatable("message.hearthholm.village_feast_invite", v.displayName())
                .withStyle(ChatFormatting.GOLD);
        Payloads.QuestWaypointSync wp = new Payloads.QuestWaypointSync(
                FEAST_WAYPOINT_PREFIX + v.id, v.center.above(5), v.displayName());
        for (ServerPlayer sp : overworld.getServer().getPlayerList().getPlayers()) {
            if (owners.contains(sp.getUUID()) || isCoOwnerOfAnyAlly(sp, v, mgr)) {
                sp.sendSystemMessage(msg);
                ServerPlayNetworking.send(sp, wp);
            }
        }
    }

    private static boolean isCoOwnerOfAnyAlly(ServerPlayer sp, VillageData v, SettlementManager mgr) {
        for (UUID sid : v.allies) {
            Settlement s = mgr.byId(sid);
            if (s != null && SettlementService.canManage(sp, s)) return true;
        }
        return false;
    }

    private static void checkPlayerFeastVisit(ServerLevel overworld, VillageData v, long day, NeighbourState state) {
        double reachSq = (double) Balance.VILLAGE_FEAST_REACH * Balance.VILLAGE_FEAST_REACH;
        SettlementManager mgr = SettlementManager.get(overworld.getServer());
        ServerPlayer visitor = null;
        for (ServerPlayer sp : overworld.getServer().getPlayerList().getPlayers()) {
            if (sp.level() == overworld && sp.blockPosition().distSqr(v.center) <= reachSq
                    && isCoOwnerOfAnyAlly(sp, v, mgr)) {
                visitor = sp;
                break;
            }
        }
        if (visitor == null) return;

        v.extra.feastVisitedDay = day;
        for (UUID sid : v.allies) {
            v.addRelation(sid, Balance.VILLAGE_FEAST_FRIENDSHIP);
        }
        state.setDirty();

        giveOrDrop(visitor, overworld, new ItemStack(ModItems.HEARTH_MARK, Balance.VILLAGE_FEAST_GIFT_MARKS));
        if (overworld.getRandom().nextInt(100) < Balance.VILLAGE_FEAST_SCROLL_PCT) {
            giveOrDrop(visitor, overworld, FortLoot.makeBlueprintScroll(overworld.getRandom()));
        }

        if (overworld.isLoaded(v.center)) {
            Fx.festival(overworld, v.center, 12);
            overworld.playSound(null, v.center, SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.0f, 1.1f);
        }
        visitor.sendSystemMessage(Component.translatable("message.hearthholm.village_feast_visited",
                v.displayName(), Balance.VILLAGE_FEAST_GIFT_MARKS).withStyle(ChatFormatting.GOLD));
        clearFeastWaypoints(overworld, v);
    }

    private static void giveOrDrop(ServerPlayer player, ServerLevel level, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.spawnAtLocation(level, stack);
        }
    }

    private static void clearFeastWaypoints(ServerLevel level, VillageData v) {
        Payloads.QuestWaypointSync clear = new Payloads.QuestWaypointSync(FEAST_WAYPOINT_PREFIX + v.id, null, Component.empty());
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(sp, clear);
        }
    }

    public static void syncJoinWaypoint(ServerPlayer sp, NeighbourState state) {
        ServerLevel sl = sp.level();
        if (!sl.dimension().equals(Level.OVERWORLD)) return;
        long day = SettlementService.day(sl);
        SettlementManager mgr = SettlementManager.get(sl.getServer());
        for (VillageData v : state.all()) {
            if (v.isRuins() || v.allies.isEmpty()) continue;
            if (daysUntilNextFeast(day, v) == 0 && v.extra.feastVisitedDay != day && isCoOwnerOfAnyAlly(sp, v, mgr)) {
                ServerPlayNetworking.send(sp, new Payloads.QuestWaypointSync(
                        FEAST_WAYPOINT_PREFIX + v.id, v.center.above(5), v.displayName()));
            }
        }
    }

    private static void tryVillageWedding(ServerLevel overworld, VillageData v, long day, NeighbourState state) {
        if (!forceVillageWeddingChance && overworld.getRandom().nextInt(100) >= Balance.VILLAGE_WEDDING_CHANCE_PCT) {
            return;
        }
        if (!hasSpareNonElder(v)) return;

        SettlementManager mgr = SettlementManager.get(overworld.getServer());
        Settlement chosenTown = null;
        SettlerEntity chosenPartner = null;
        int bestDist = Integer.MAX_VALUE;

        for (UUID sid : v.allies) {
            Settlement s = mgr.byId(sid);
            if (s == null || !s.dimension.equals(overworld.dimension()) || !overworld.isLoaded(s.center)) continue;
            int dist = Roads.horizontalDistance(s.center, v.center);
            if (dist > Balance.VILLAGE_NEIGHBOUR_RADIUS) continue;
            if (v.relation(s.id) < Balance.VILLAGE_WEDDING_MIN_FRIENDSHIP) continue;
            if (s.freeBeds() <= 0 || s.residents.size() >= s.popCap()) continue;
            List<SettlerEntity> singles = Migration.eligibleSingles(overworld, s);
            if (singles.isEmpty()) continue;
            if (dist < bestDist) {
                bestDist = dist;
                chosenTown = s;
                chosenPartner = singles.getFirst();
            }
        }
        if (chosenTown == null || chosenPartner == null) return;

        if (!removeOneNonElder(overworld, v)) return;

        int days = Convoys.transitDays(bestDist);
        long now = overworld.getGameTime();
        long arriveTick = now + days * 24000L;
        chosenTown.convoys.add(new ConvoyRecord(UUID.randomUUID(), v.id, v.displayName().getString(),
                now, arriveTick, List.of(), null, new net.minecraft.nbt.CompoundTag(),
                null, new net.minecraft.nbt.CompoundTag(), chosenPartner.getUUID(), true, v.kind.id(), false));

        v.extra.lastWeddingDay = day;
        state.setDirty();
        mgr.setDirty();
    }

    private static boolean hasSpareNonElder(VillageData v) {
        if (v.isResidentsSpawned()) {
            int nonElders = 0;
            for (UUID id : v.residentIds) if (!id.equals(v.elderId)) nonElders++;
            return nonElders >= 1;
        }
        var meta = BlueprintLibrary.villageMeta(v.kind.id());
        var beds = meta == null ? null : meta.getAsJsonArray("beds");
        int total = beds != null && !beds.isEmpty() ? beds.size() : 7;
        return total - Math.max(0, v.raid.unspawnedLosses) >= 2;
    }

    private static boolean removeOneNonElder(ServerLevel level, VillageData v) {
        if (!v.isResidentsSpawned()) {
            v.raid.unspawnedLosses++;
            return true;
        }
        for (int i = 0; i < v.residentIds.size(); i++) {
            UUID uid = v.residentIds.get(i);
            if (uid.equals(v.elderId)) continue;
            v.residentIds.remove(i);
            if (level.getEntity(uid) instanceof SettlerEntity se) {
                se.discard();
            }
            return true;
        }
        return false;
    }
}
