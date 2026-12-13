package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.expedition.Expedition;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A sleeping town (owner's request, multiplayer): while neither the founder nor any co-owner is online, the town is on
 * pause. Its residents, golems, shepherd dogs and pets stand still and take no damage, nobody works or eats, no raid
 * or story event comes, convoys and migration stop, crops on its land do not grow, and its days are not counted:
 * when a manager comes back, ages, deadlines and expedition timers are moved forward by the slept time.
 * <p>
 * Only towns whose founder or co-owner is a real player of this world (a player data file exists) can sleep, so
 * test and NPC towns with made-up owners always stay awake. Singleplayer: the host owns their own town and is online.
 * State lives in {@link Settlement#stats}: {@code asleep_since_sec}, {@code asleep_since_day}, {@code slept_days}.
 */
public final class Dormancy {
    private Dormancy() {}

    private static final Set<UUID> ASLEEP = ConcurrentHashMap.newKeySet();
    /** Overworld-and-other claims of the sleeping towns: dimension, x, z, radius (crop growth check). */
    private static volatile List<Claim> claims = List.of();
    private static final Map<UUID, Boolean> KNOWN_PLAYERS = new HashMap<>();
    private static long knownStamp = Long.MIN_VALUE;

    private record Claim(net.minecraft.resources.ResourceKey<Level> dim, int x, int z, int r) {}

    public static void reset() { ASLEEP.clear(); claims = List.of(); KNOWN_PLAYERS.clear(); knownStamp = Long.MIN_VALUE; }

    /** Whether the town is asleep right now (server side; false for null). */
    public static boolean asleep(@Nullable UUID town) { return town != null && ASLEEP.contains(town); }

    public static boolean asleep(Settlement s) { return s != null && asleep(s.id); }

    /** A settler of a sleeping town (server side). */
    public static boolean frozen(SettlerEntity e) { return !e.level().isClientSide() && asleep(e.settlementId()); }

    /** Crops and saplings at {@code pos} stand still on a sleeping town's land. */
    public static boolean asleepAt(ServerLevel level, BlockPos pos) {
        List<Claim> c = claims;
        if (c.isEmpty()) return false;
        for (Claim k : c) {
            if (!k.dim.equals(level.dimension())) continue;
            long dx = pos.getX() - k.x, dz = pos.getZ() - k.z;
            if (dx * dx + dz * dz <= (long) k.r * k.r) return true;
        }
        return false;
    }

    /** Fabric ALLOW_DAMAGE: nothing of a sleeping town gets hurt (only /kill and the void get through). */
    public static boolean allowDamage(LivingEntity victim, DamageSource source, float amount) {
        if (ASLEEP.isEmpty() || source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
        if (io.github.operagtx.hearthholm.town.tournament.Tournament.fighter(victim)) return true;   // TRN1: the arena decides
        return !asleep(townOf(victim));
    }

    /** The town an entity belongs to: a resident, a miner's golem, a herder's dog or a family pet. */
    public static @Nullable UUID townOf(LivingEntity e) {
        if (e instanceof SettlerEntity s) return s.settlementId();
        if (e instanceof io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity g) return g.townId();
        if (e instanceof io.github.operagtx.hearthholm.entity.golem.TownGolemEntity g) return g.townId();   // Q1
        if (e instanceof io.github.operagtx.hearthholm.skills.ShepherdDogEntity d) return d.townId();
        if (e.level() instanceof ServerLevel level && io.github.operagtx.hearthholm.town.cosy.Pets.isPet(e)) {
            Settlement s = io.github.operagtx.hearthholm.town.cosy.Pets.townOf(level, e.getUUID());
            return s == null ? null : s.id;
        }
        return null;
    }

    // ---- every second, before every other settlement system ------------------------------------------------------

    public static void tick(MinecraftServer server) {
        SettlementManager m = SettlementManager.get(server);
        long now = server.overworld().getGameTime();
        long day = SettlementService.day(server.overworld());
        if (now - knownStamp >= 1200 || now < knownStamp) { KNOWN_PLAYERS.clear(); knownStamp = now; }
        List<Claim> sleeping = new ArrayList<>();
        for (Settlement s : m.all()) {
            boolean sleep = Balance.DORMANT_TOWNS != 0 && canSleep(server, s) && !managerOnline(server, s)
                    && !io.github.operagtx.hearthholm.town.war.War.atWar(server, s.id);   // WAR2: a town at war never sleeps (offline defenders can be raided)
            boolean was = s.stats.containsKey("asleep_since_day");
            if (sleep && !was) fallAsleep(server, s, now, day);
            else if (!sleep && was) wake(server, s, now, day);
            if (sleep) {
                ASLEEP.add(s.id);
                sleeping.add(new Claim(s.dimension, s.center.getX(), s.center.getZ(), s.radius()));
            } else ASLEEP.remove(s.id);
        }
        claims = List.copyOf(sleeping);
    }

    private static boolean managerOnline(MinecraftServer server, Settlement s) {
        if (server.getPlayerList().getPlayer(s.owner) != null) return true;
        for (Civic.CoOwner c : s.civic.coOwners) if (server.getPlayerList().getPlayer(c.id()) != null) return true;
        return false;
    }

    /** A town sleeps only when a manager of it is a real player of this world (has played here). */
    private static boolean canSleep(MinecraftServer server, Settlement s) {
        if (knownPlayer(server, s.owner)) return true;
        for (Civic.CoOwner c : s.civic.coOwners) if (knownPlayer(server, c.id())) return true;
        return false;
    }

    private static boolean knownPlayer(MinecraftServer server, UUID id) {
        return KNOWN_PLAYERS.computeIfAbsent(id, k -> {
            if (server.getPlayerList().getPlayer(k) != null) return true;
            try {
                return Files.exists(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(k + ".dat"));
            } catch (RuntimeException ex) {
                return false;
            }
        });
    }

    private static void fallAsleep(MinecraftServer server, Settlement s, long now, long day) {
        s.stats.put("asleep_since_sec", (int) (now / 20));
        s.stats.put("asleep_since_day", (int) day);
        ServerLevel level = server.getLevel(s.dimension);
        if (level != null && s.raid.phase != io.github.operagtx.hearthholm.threat.RaidState.NONE)
            io.github.operagtx.hearthholm.threat.Threats.cancelRaid(level, s);   // the raid is called off, the raiders vanish
        SettlementManager.get(server).setDirty();
        io.github.operagtx.hearthholm.Hearthholm.LOG.info("Town {} falls asleep: no manager online", s.id);
    }

    private static void wake(MinecraftServer server, Settlement s, long now, long day) {
        long sinceTick = (long) s.stats.remove("asleep_since_sec") * 20L;
        int sinceDay = s.stats.remove("asleep_since_day");
        long ticks = Math.max(0L, now - sinceTick);
        int days = (int) Math.max(0L, day - sinceDay);
        if (s.deskGraceUntil > 0) s.deskGraceUntil += ticks;
        if (s.festivalEnd > 0 && s.festivalEnd > sinceTick) { s.festivalStart += ticks; s.festivalEnd += ticks; }
        for (int i = 0; i < s.expeditions.size(); i++) {
            Expedition x = s.expeditions.get(i);
            s.expeditions.set(i, new Expedition(x.id(), x.destination(), x.departTick() + ticks, x.returnTick() + ticks,
                    x.seed(), x.members(), x.state(), x.tablePos()));
        }
        if (days > 0) {
            if (s.raid.nextDay >= 0) s.raid.nextDay += days;
            if (s.rift.nextDay >= 0) s.rift.nextDay += days;
            for (ResidentRecord r : s.residents) r.family = r.family.shifted(days);
            s.stats.merge("slept_days", days, Integer::sum);
            ServerLevel level = server.getLevel(s.dimension);
            if (level != null) {   // PERF3: the town kept working at a tenth of its pace
                int made = io.github.operagtx.hearthholm.perf.SleepingWork.produce(level, s, days);
                if (made > 0) {
                    s.stats.put("slept_goods", made);
                    io.github.operagtx.hearthholm.Hearthholm.LOG.info("Town {} made {} goods while asleep", s.id, made);
                }
            }
            if (level != null) for (ResidentRecord r : s.residents)
                if (level.getEntity(r.uuid) instanceof SettlerEntity e) catchUp(e, s);
        }
        SettlementManager.get(server).setDirty();
        io.github.operagtx.hearthholm.Hearthholm.LOG.info("Town {} wakes up after {} days ({} ticks)", s.id, days, ticks);
        if (days > 0) {
            int goods = s.stats.getOrDefault("slept_goods", 0);
            s.stats.remove("slept_goods");
            Component msg = goods > 0
                    ? Component.translatable("message.hearthholm.town_woke_goods", s.displayName(), days, goods).withStyle(ChatFormatting.GRAY)
                    : Component.translatable("message.hearthholm.town_woke", s.displayName(), days).withStyle(ChatFormatting.GRAY);
            ServerPlayer owner = server.getPlayerList().getPlayer(s.owner);
            if (owner != null) owner.sendSystemMessage(msg);
            for (Civic.CoOwner c : s.civic.coOwners) {
                ServerPlayer p = server.getPlayerList().getPlayer(c.id());
                if (p != null) p.sendSystemMessage(msg);
            }
        }
    }

    /** A resident loaded after its town woke moves its family days forward by the days the town slept. */
    public static void catchUp(SettlerEntity e, @Nullable Settlement s) {
        if (s == null) return;
        int total = s.stats.getOrDefault("slept_days", 0);
        int seen = e.townSleptSeen();
        if (seen >= total) return;
        e.setFamily(e.family().shifted(total - seen));
        e.setTownSleptSeen(total);
    }

    /** A settler joining a town starts counting from the town's present slept days. */
    public static int sleptDays(@Nullable Settlement s) { return s == null ? 0 : s.stats.getOrDefault("slept_days", 0); }
}
