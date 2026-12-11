package io.github.operagtx.hearthholm.town.diplomacy;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.world.village.ForeignVillageActivity;
import io.github.operagtx.hearthholm.world.village.VillageFeasts;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave V1: temporary guests from acquainted/allied player towns at town festivals,
 * festival waypoints, and player visit rewards.
 */
public final class NeighbourFeasts {
    public static final String TAG_GUEST_PREFIX = "hh_v1_guest:";
    public static final String WAYPOINT_PREFIX = "v1_feast:";

    private static final Set<String> SENT_STAMPS = new HashSet<>();

    private NeighbourFeasts() {}

    public static void reset() {
        SENT_STAMPS.clear();
    }

    public static boolean isGuest(SettlerEntity e) {
        return tagValue(e) != null;
    }

    public static @Nullable UUID hostTownOf(SettlerEntity e) {
        String raw = tagValue(e);
        if (raw == null) return null;
        int colon = raw.indexOf(':');
        String id = colon >= 0 ? raw.substring(colon + 1) : raw;
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** Called when {@link Festival#start} or {@link io.github.operagtx.hearthholm.town.Festivals#begin} begins a festival in B. */
    public static void onTownFestivalStart(ServerLevel level, Settlement b) {
        MinecraftServer server = level.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        long now = level.getGameTime();
        long day = SettlementService.day(level);
        long stamp = b.festivalActive(now) ? b.festivalStart : day * 10L + 1L;
        BlockPos sq = Festival.square(level, b);

        for (DiplomacyState.Pact p : List.copyOf(state.pacts)) {
            if (p.level() < Diplomacy.ACQUAINTED || !p.involves(b.id)) continue;
            if ((p.flagsOf(b.id) & Diplomacy.FEAST_INVITES) == 0) continue;

            Settlement a = mgr.byId(p.other(b.id));
            if (a == null || a.owner.equals(b.owner) || !a.dimension.equals(b.dimension)) continue;
            String once = b.id + "|" + a.id + "|" + stamp;
            if (!SENT_STAMPS.add(once)) continue;

            int spawned = spawnGuests(level, a, b, sq);
            if (spawned > 0) {
                SettlementService.notify(level, b, Component.translatable("message.hearthholm.neighbour_guests_arrived",
                        spawned, a.displayName()).withStyle(ChatFormatting.GOLD));
                giveMoodThought(level, b);
                ServerLevel aLevel = server.getLevel(a.dimension);
                if (aLevel != null && aLevel.isLoaded(a.center)) {
                    giveMoodThought(aLevel, a);
                }
            }

            Component inviteMsg = Component.translatable("message.hearthholm.feast_invite",
                    b.displayName(), sq.getX(), sq.getY(), sq.getZ()).withStyle(ChatFormatting.GOLD);
            Payloads.QuestWaypointSync wp = new Payloads.QuestWaypointSync(
                    WAYPOINT_PREFIX + b.id, sq.above(5), b.displayName());
            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                if (SettlementService.canManage(sp, a)) {
                    sp.sendSystemMessage(inviteMsg);
                    io.github.operagtx.hearthholm.network.Net.send(sp, wp);
                }
            }
        }
    }

    private static int spawnGuests(ServerLevel level, Settlement a, Settlement b, BlockPos sq) {
        if (a.residents.isEmpty()) return 0;
        RandomSource rnd = level.getRandom();
        int count = Math.min(Balance.V1_FEAST_GUESTS, a.residents.size());
        int spawned = 0;

        for (int i = 0; i < count; i++) {
            ResidentRecord rr = a.residents.get(i);
            SettlerEntity g = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
            if (g == null) continue;
            g.addTag(TAG_GUEST_PREFIX + a.id + ":" + b.id);
            g.setup(rr.profile, null);
            g.setCosmeticProfession(rr.profession);
            g.markArrived();
            g.setPersistenceRequired();
            BlockPos at = sq.offset(rnd.nextInt(5) - 2, 0, rnd.nextInt(5) - 2);
            g.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
            g.setCustomName(Component.translatable("entity.hearthholm.aid_helper_name", rr.profile.listName(), a.displayName()));
            g.setCustomNameVisible(true);
            level.addFreshEntity(g);
            spawned++;
        }
        return spawned;
    }

    private static void giveMoodThought(ServerLevel level, Settlement s) {
        for (ResidentRecord rr : s.residents) {
            if (rr.isAway()) continue;
            if (level.getEntity(rr.uuid) instanceof SettlerEntity se && se.isAlive() && !se.isChild()) {
                se.addThought("neighbour_feast", Balance.V1_FEAST_MOOD, 2400L);
            }
        }
    }

    /** Once-per-second check: awards gift marks + friendship when A's manager visits B's active festival square. */
    public static void tickVisit(ServerLevel bLevel, Settlement b) {
        long now = bLevel.getGameTime();
        if (!VillageFeasts.isFestivalRunning(b, now)) {
            clearWaypointsFor(bLevel.getServer(), b);
            return;
        }
        MinecraftServer server = bLevel.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        BlockPos sq = Festival.square(bLevel, b);
        double reachSq = 18.0 * 18.0;
        long day = SettlementService.day(bLevel);
        long stamp = b.festivalActive(now) ? b.festivalStart : day * 10L + 1L;

        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (sp.level() != bLevel || sp.blockPosition().distSqr(sq) > reachSq) continue;
            for (DiplomacyState.Pact p : List.copyOf(state.pacts)) {
                if (p.level() < Diplomacy.ACQUAINTED || !p.involves(b.id)) continue;
                Settlement a = mgr.byId(p.other(b.id));
                if (a == null || a.owner.equals(b.owner) || !SettlementService.canManage(sp, a)) continue;
                String visitKey = b.id + ":" + a.id + ":" + stamp;
                if (!state.feastVisited.add(visitKey)) continue;
                state.setDirty();

                Treaty.deliverOrQueue(server, a, b, List.of(), Balance.V1_FEAST_GIFT_MARKS, "refund");
                Diplomacy.addPoints(server, a.id, b.id, Balance.V1_POINTS_FEAST, null, day);
                Fx.festival(bLevel, sq, 10);
                sp.sendSystemMessage(Component.translatable("message.hearthholm.feast_gift",
                        b.displayName(), Balance.V1_FEAST_GIFT_MARKS).withStyle(ChatFormatting.GOLD));
                io.github.operagtx.hearthholm.network.Net.send(sp, new Payloads.QuestWaypointSync(
                        WAYPOINT_PREFIX + b.id, null, Component.empty()));
            }
        }
    }

    public static void syncJoinWaypoint(ServerPlayer sp) {
        ServerLevel sl = sp.level();
        MinecraftServer server = sl.getServer();
        SettlementManager mgr = SettlementManager.get(server);
        DiplomacyState state = DiplomacyState.get(server);
        for (Settlement b : mgr.all()) {
            if (!b.dimension.equals(sl.dimension())) continue;
            ServerLevel bLevel = server.getLevel(b.dimension);
            if (bLevel == null) continue;
            long now = bLevel.getGameTime();
            if (!VillageFeasts.isFestivalRunning(b, now)) continue;
            long day = SettlementService.day(bLevel);
            long stamp = b.festivalActive(now) ? b.festivalStart : day * 10L + 1L;
            BlockPos sq = Festival.square(bLevel, b);
            for (DiplomacyState.Pact p : state.pacts) {
                if (p.level() < Diplomacy.ACQUAINTED || !p.involves(b.id)) continue;
                if ((p.flagsOf(b.id) & Diplomacy.FEAST_INVITES) == 0) continue;
                Settlement a = mgr.byId(p.other(b.id));
                if (a == null || a.owner.equals(b.owner) || !SettlementService.canManage(sp, a)) continue;
                if (state.feastVisited.contains(b.id + ":" + a.id + ":" + stamp)) continue;
                io.github.operagtx.hearthholm.network.Net.send(sp, new Payloads.QuestWaypointSync(
                        WAYPOINT_PREFIX + b.id, sq.above(5), b.displayName()));
                break;
            }
        }
    }

    private static void clearWaypointsFor(MinecraftServer server, Settlement b) {
        String key = WAYPOINT_PREFIX + b.id;
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            // Waypoint renderer safely ignores clearing missing IDs
            io.github.operagtx.hearthholm.network.Net.send(sp, new Payloads.QuestWaypointSync(key, null, Component.empty()));
        }
    }

    public static boolean tickGuest(ServerLevel level, SettlerEntity s, ForeignVillageActivity act) {
        UUID hostId = hostTownOf(s);
        Settlement b = hostId == null ? null : SettlementManager.get(level.getServer()).byId(hostId);
        boolean active = b != null && b.dimension.equals(level.dimension()) && VillageFeasts.isFestivalRunning(b, level.getGameTime());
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
            BlockPos sq = Festival.square(level, b);
            Vec3 target = Vec3.atBottomCenterOf(sq).add(s.getRandom().nextInt(9) - 4, 0, s.getRandom().nextInt(9) - 4);
            act.setWalk(new MoveTo(target, 2.0, 0.42).noHop());
            return true;
        }

        if (!act.isDeparted()) {
            act.setDeparted(true);
            BlockPos exit = b != null ? SettlementService.arrivalSpot(level, b) : s.blockPosition().offset(16, 0, 16);
            act.setWalk(new MoveTo(Vec3.atBottomCenterOf(exit), 2.5, 0.5).noHop());
            act.setWaitTicks(160);
            return true;
        }
        if (act.currentWalk() != null && act.currentWalk().tick(s) == Task.Status.RUNNING && act.waitTicks() > 0) {
            act.setWaitTicks(act.waitTicks() - 1);
            return true;
        }
        s.discard();
        return false;
    }

    public static void onEntityLoad(Entity entity, ServerLevel level) {
        if (!(entity instanceof SettlerEntity se) || !isGuest(se)) return;
        UUID hostId = hostTownOf(se);
        Settlement b = hostId == null ? null : SettlementManager.get(level.getServer()).byId(hostId);
        if (b == null || !b.dimension.equals(level.dimension()) || !VillageFeasts.isFestivalRunning(b, level.getGameTime())) {
            se.discard();
        }
    }

    private static @Nullable String tagValue(SettlerEntity e) {
        for (String t : e.entityTags()) {
            if (t.startsWith(TAG_GUEST_PREFIX)) return t.substring(TAG_GUEST_PREFIX.length());
        }
        return null;
    }
}
