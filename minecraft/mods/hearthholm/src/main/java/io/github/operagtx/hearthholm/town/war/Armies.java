package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave WAR2: armies on the map. An army is "virtual" while no player is near it: its soldiers are stored (like an
 * expedition) and its position moves along the straight line at the speed of the slowest soldier, which costs nothing
 * and goes on while the owner is offline. When a player comes within {@link #NEAR} blocks (the owner walking with it,
 * a defender riding out to meet it, anyone) or it reaches the target, it materializes: the soldiers walk for real in
 * formation behind the slowest one, the chunks around them stay loaded, and they can be attacked. Far from every player
 * again for 10 s and out of combat, it goes virtual again. Home again, the soldiers rejoin town life and the campaign ends.
 */
public final class Armies {
    public static final double NEAR = 48, FAR = 80, ARRIVE = 40, HOME = 14, STRAGGLER = 24;
    public static final int COLUMN = 0, LINE = 1, WEDGE = 2, FORMATIONS = 3;
    private static final int STEP = 10;   // ticks between march steps

    /** Where a soldier should be and how fast (a factor of its walk speed); {@code hold}: stand there. */
    public record Goal(Vec3 pos, double speed, boolean hold) {}

    private static final Map<UUID, Goal> GOALS = new HashMap<>();

    private Armies() {}

    public static @Nullable Goal goal(UUID soldier) { return GOALS.get(soldier); }

    public static void reset() { GOALS.clear(); }

    /** WAR3: the assault places its soldiers itself. */
    static void setGoal(net.minecraft.world.entity.Entity e, Vec3 pos, double speed, boolean hold) { GOALS.put(e.getUUID(), new Goal(pos, speed, hold)); }

    static void forget(UUID id) { GOALS.remove(id); }

    /** Tests: let an entity stand still for a screenshot (the next march step gives it a goal again). */
    public static void forgetForTest(UUID id) { GOALS.remove(id); }

    // ---- campaign fields in Campaign.extra -----------------------------------------------------------------

    public static Vec3 pos(WarState.Campaign c) {
        if (!c.extra.contains("px")) return Vec3.atBottomCenterOf(c.origin);
        return new Vec3(c.extra.getDoubleOr("px", 0), c.extra.getDoubleOr("py", 64), c.extra.getDoubleOr("pz", 0));
    }

    static void setPos(WarState.Campaign c, Vec3 p) {
        c.extra.putDouble("px", p.x);
        c.extra.putDouble("py", p.y);
        c.extra.putDouble("pz", p.z);
    }

    public static boolean virtual(WarState.Campaign c) { return c.extra.getBooleanOr("virtual", false); }

    public static @Nullable BlockPos rally(WarState.Campaign c) {
        return c.extra.contains("rally") ? BlockPos.of(c.extra.getLongOr("rally", 0)) : null;
    }

    public static int formation(WarState.Campaign c) { return c.extra.getIntOr("form", COLUMN); }

    public static double speed(WarState.Campaign c) { return Math.max(1.0, c.extra.getDoubleOr("speed", 3.0)); }

    /** Called by {@link War#dispatch}: the soldiers join the campaign and the army starts at home, materialized. */
    static void start(ServerLevel level, WarState.Campaign c, List<SettlerEntity> army, double speed) {
        Vec3 p = Vec3.ZERO;
        for (SettlerEntity e : army) {
            e.joinCampaign(c.id);
            e.setStatus("war_march");
            p = p.add(e.position());
        }
        setPos(c, p.scale(1.0 / Math.max(1, army.size())));
        if (c.cart) WarCarts.spawn(level, c, pos(c).add(0, 0, 2));   // WAR3
        c.extra.putDouble("speed", speed);
        c.extra.putBoolean("marched", true);
        c.extra.putBoolean("virtual", false);
        c.extra.putLong("prog_t", level.getGameTime());
        c.extra.putDouble("prog_d", 1e9);
    }

    // ---- ticking -------------------------------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % STEP != 0) return;
        WarState st = WarState.get(server);
        for (WarState.Campaign c : List.copyOf(st.campaigns)) {
            if (!c.active()) continue;
            try {
                step(server, st, c);
            } catch (RuntimeException ex) {
                Hearthholm.LOG.error("War campaign {} step failed", c.id, ex);
            }
        }
    }

    private static void step(MinecraftServer server, WarState st, WarState.Campaign c) {
        Settlement home = SettlementManager.get(server).byId(c.attacker);
        ServerLevel level = home == null ? null : server.getLevel(home.dimension);
        if (home == null || level == null) {   // the town is gone: the army disbands
            releaseChunks(server, c);
            War.finish(server, c, WarState.Campaign.OUT_LOST);
            return;
        }
        long now = level.getGameTime();
        boolean virt = virtual(c);
        List<SettlerEntity> alive = virt ? List.of() : alive(level, c);
        if (c.soldiers.isEmpty() || (!virt && alive.isEmpty() && !anyLoadedMissing(level, home, c))) {
            releaseChunks(server, c);
            if (c.state != WarState.Campaign.RETURNING) notifyBoth(server, c, "war_army_lost");
            WarCarts.abandon(level, c);   // WAR3: no army left - the cart is smashed, its cargo spills
            if (c.state == WarState.Campaign.ASSAULT || c.outcome == WarState.Campaign.OUT_WON) {   // WAR3: the loot never got home
                ServerLevel tl = level;
                Assault.collectDrops(tl, c, false);
                Assault.removeGuards(tl, c);
            }
            War.finish(server, c, c.state == WarState.Campaign.RETURNING && c.outcome != WarState.Campaign.OUT_NONE && c.outcome != WarState.Campaign.OUT_WON ? c.outcome : WarState.Campaign.OUT_LOST);
            return;
        }
        Vec3 p = virt ? pos(c) : centre(alive);
        boolean returning = c.state == WarState.Campaign.RETURNING, assault = c.state == WarState.Campaign.ASSAULT;
        BlockPos rally = returning ? null : rally(c);
        Vec3 dest = Vec3.atBottomCenterOf(returning ? c.origin : rally != null ? rally : c.targetPos);
        double dist = flat(p, dest);

        if (returning && dist <= HOME) { comeHome(server, level, home, c, alive); return; }
        if (!returning && !assault && rally == null && dist <= ARRIVE) {
            c.state = WarState.Campaign.ASSAULT;
            assault = true;
            notifyBoth(server, c, "war_arrived");
            st.setDirty();
        }
        boolean wantReal = assault || playerNear(level, p, virt ? NEAR : FAR);
        if (virt && wantReal) {
            alive = materialize(level, home, c, p, dest);
            virt = false;
            c.extra.putInt("calm", 0);
        } else if (!virt && !wantReal) {
            boolean fighting = false;
            for (SettlerEntity e : alive) if (e.getTarget() != null) { fighting = true; break; }
            int calm = fighting ? 0 : c.extra.getIntOr("calm", 0) + 1;
            c.extra.putInt("calm", calm);
            if (calm >= 200 / STEP) { virtualize(level, home, c, alive, p); virt = true; }
        }
        if (assault && !virt) {   // WAR3: the assault runs its own goals (fight, break through, loot)
            forceChunks(level, c, c.targetPos);
            if (!alive.isEmpty()) Assault.step(server, level, c, alive, now);
            if (!alive.isEmpty()) setPos(c, centre(alive));
            c.etaTick = now;
            st.setDirty();
            return;
        }
        boolean hold = assault || (rally != null && dist <= 3);
        if (virt) {
            if (!hold) {
                double stepLen = Math.min(dist, speed(c) * STEP / 20.0);
                Vec3 dir = flatDir(p, dest);
                p = new Vec3(p.x + dir.x * stepLen, p.y, p.z + dir.z * stepLen);
            }
            setPos(c, p);
        } else {
            marchReal(level, c, alive, dest, hold, now);
            setPos(c, centre(alive));
        }
        c.etaTick = now + Math.round(flat(pos(c), Vec3.atBottomCenterOf(returning ? c.origin : c.targetPos)) / speed(c) * 20.0);
        st.setDirty();
    }

    /** Soldiers in the world; the dead are taken off the list (a dead settler's resident record is gone). */
    private static List<SettlerEntity> alive(ServerLevel level, WarState.Campaign c) {
        List<SettlerEntity> out = new ArrayList<>();
        for (UUID u : c.soldiers) if (level.getEntity(u) instanceof SettlerEntity e && e.isAlive()) out.add(e);
        return out;
    }

    /** Some soldier is neither in the world nor dead (an unloaded chunk): do not call the army lost yet. */
    private static boolean anyLoadedMissing(ServerLevel level, Settlement home, WarState.Campaign c) {
        for (UUID u : c.soldiers) if (home.resident(u) != null && level.getEntity(u) == null) return true;
        return false;
    }

    public static void onSoldierDeath(MinecraftServer server, UUID campaign, UUID soldier) {
        WarState st = WarState.get(server);
        WarState.Campaign c = st.campaign(campaign);
        if (c == null) return;
        c.soldiers.remove(soldier);
        c.extra.putInt("fallen", c.extra.getIntOr("fallen", 0) + 1);
        GOALS.remove(soldier);
        st.setDirty();
    }

    private static boolean playerNear(ServerLevel level, Vec3 p, double r) {
        for (ServerPlayer pl : level.players()) {
            if (pl.isSpectator() || pl instanceof net.neoforged.neoforge.common.util.FakePlayer) continue;
            if (flat(pl.position(), p) <= r) return true;
        }
        return false;
    }

    // ---- the real march ------------------------------------------------------------------------------------

    private static void marchReal(ServerLevel level, WarState.Campaign c, List<SettlerEntity> alive, Vec3 dest, boolean hold, long now) {
        if (alive.isEmpty()) return;
        SettlerEntity leader = alive.get(0);
        for (SettlerEntity e : alive) if (e.getAttributeBaseValue(Attributes.MOVEMENT_SPEED) < leader.getAttributeBaseValue(Attributes.MOVEMENT_SPEED)) leader = e;
        Vec3 lp = leader.position();
        Vec3 dir = flatDir(lp, dest);
        double dist = flat(lp, dest);
        Vec3 anchor = hold ? (c.state == WarState.Campaign.ASSAULT ? pos(c) : dest) : lp;
        forceChunks(level, c, BlockPos.containing(lp));
        // stuck: the leader makes no progress for 12 s -> the army hops 10 blocks ahead on firm ground
        if (!hold) {
            double best = c.extra.getDoubleOr("prog_d", 1e9);
            if (dist < best - 3) { c.extra.putDouble("prog_d", dist); c.extra.putLong("prog_t", now); }
            else if (now - c.extra.getLongOr("prog_t", now) > 240) {
                Vec3 hop = lp.add(dir.scale(Math.min(10, dist)));
                for (SettlerEntity e : alive) io.github.operagtx.hearthholm.party.Party.teleportTo(e, level, ground(level, BlockPos.containing(hop)));
                c.extra.putLong("prog_t", now);
                c.extra.putDouble("prog_d", dist - Math.min(10, dist));
                return;
            }
        }
        int form = formation(c);
        int i = 0;
        for (SettlerEntity e : alive) {
            Vec3 slot;
            if (e == leader && !hold) {
                slot = lp.add(dir.scale(Math.min(16, dist)));
                GOALS.put(e.getUUID(), new Goal(slot, 1.0, false));
                continue;
            }
            int k = hold ? i : i + 1;
            slot = anchor.add(offset(form, k, alive.size(), dir));
            i++;
            if (flat(e.position(), lp) > STRAGGLER && e.getTarget() == null)
                io.github.operagtx.hearthholm.party.Party.teleportTo(e, level, ground(level, BlockPos.containing(slot)));
            GOALS.put(e.getUUID(), new Goal(slot, hold ? 0.8 : 1.15, hold));
        }
        WarCarts.follow(level, c, anchor.add(dir.scale(-(2.5 + 1.8 * alive.size()))), hold ? 0.8 : 1.1, hold);   // WAR3: the cart at the tail
    }

    /** The k-th place of a formation around the anchor, facing {@code dir} (k = 0 is the anchor itself). */
    static Vec3 offset(int form, int k, int n, Vec3 dir) {
        Vec3 right = new Vec3(-dir.z, 0, dir.x);
        double f, r;
        switch (form) {
            case LINE -> { f = 0; r = (k - (n - 1) / 2.0) * 1.8; }
            case WEDGE -> { int row = (k + 1) / 2; f = -1.6 * row; r = (k % 2 == 0 ? 1 : -1) * 1.6 * row; }
            default -> { f = -1.8 * k; r = 0; }
        }
        return dir.scale(f).add(right.scale(r));
    }

    // ---- virtual <-> real ----------------------------------------------------------------------------------

    private static List<SettlerEntity> materialize(ServerLevel level, Settlement home, WarState.Campaign c, Vec3 p, Vec3 dest) {
        BlockPos base = BlockPos.containing(p);
        forceChunks(level, c, base);
        level.getChunk(base.getX() >> 4, base.getZ() >> 4);
        long virtTicks = level.getGameTime() - c.extra.getLongOr("vt", level.getGameTime());
        int rations = (int) (virtTicks / 24000L);   // a ration a day on the road
        Vec3 dir = flatDir(p, dest);
        List<SettlerEntity> out = new ArrayList<>();
        ListTag stored = c.extra.getListOrEmpty("stored");
        int k = 0;
        for (Tag t : stored) {
            if (!(t instanceof CompoundTag x)) continue;
            UUID u = WarState.uuid(x.getStringOr("u", ""));
            if (u == null || !c.soldiers.contains(u) || level.getEntity(u) != null) continue;
            SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.LOAD);
            if (e == null) continue;
            try {
                e.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), x.getCompoundOrEmpty("data")));
            } catch (RuntimeException ex) {
                Hearthholm.LOG.warn("War soldier {} could not be restored: {}", u, ex.toString());
                continue;
            }
            e.setUUID(u);
            BlockPos at = ground(level, BlockPos.containing(p.add(offset(formation(c), k++, stored.size(), dir))));
            e.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, (float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), 0f);
            e.setDeltaMovement(Vec3.ZERO);
            e.joinCampaign(c.id);
            for (int r = 0; r < rations; r++) {
                ItemStack food = ItemStack.EMPTY;
                for (ItemStack st : e.inventory().getItems()) if (Storage.isFood(st)) { food = st; break; }
                if (food.isEmpty()) { e.setFood(Math.max(0, e.food() - 8)); break; }
                e.eat(food.split(1));
            }
            level.addFreshEntity(e);
            level.sendParticles(ParticleTypes.CLOUD, e.getX(), e.getY() + 0.3, e.getZ(), 4, 0.3, 0.1, 0.3, 0.01);
            ResidentRecord rr = home.resident(u);
            if (rr != null) rr.awayUntil = 0L;
            out.add(e);
        }
        c.extra.remove("stored");
        WarCarts.materialize(level, c, p.add(dir.scale(-(2.5 + 1.8 * out.size()))));   // WAR3
        c.extra.putBoolean("virtual", false);
        c.extra.putLong("prog_t", level.getGameTime());
        c.extra.putDouble("prog_d", 1e9);
        return out;
    }

    private static void virtualize(ServerLevel level, Settlement home, WarState.Campaign c, List<SettlerEntity> alive, Vec3 p) {
        ListTag stored = new ListTag();
        for (SettlerEntity e : alive) {
            e.setTarget(null);
            e.getNavigation().stop();
            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            e.saveWithoutId(out);
            CompoundTag x = new CompoundTag();
            x.putString("u", e.getUUID().toString());
            x.put("data", out.buildResult());
            stored.add(x);
            ResidentRecord rr = home.resident(e.getUUID());
            if (rr != null) rr.awayUntil = 1L;
            GOALS.remove(e.getUUID());
            e.discard();
        }
        c.extra.put("stored", stored);
        WarCarts.virtualize(level, c);   // WAR3
        c.extra.putBoolean("virtual", true);
        c.extra.putLong("vt", level.getGameTime());
        setPos(c, p);
        releaseChunks(level.getServer(), c);
    }

    /** A virtual army whose campaign ends at once (tribute paid, town gone): the soldiers reappear at home. */
    static void materializeAtHome(ServerLevel level, Settlement home, WarState.Campaign c) {
        materialize(level, home, c, Vec3.atBottomCenterOf(c.origin), Vec3.atBottomCenterOf(c.origin));
    }

    private static void comeHome(MinecraftServer server, ServerLevel level, Settlement home, WarState.Campaign c, List<SettlerEntity> alive) {
        if (virtual(c)) alive = materialize(level, home, c, Vec3.atBottomCenterOf(c.origin), Vec3.atBottomCenterOf(c.origin));
        int loot = WarCarts.unload(level, home, c);   // WAR3
        for (SettlerEntity e : alive) {
            e.joinCampaign(null);
            GOALS.remove(e.getUUID());
            ResidentRecord rr = home.resident(e.getUUID());
            if (rr != null) rr.awayUntil = 0L;
            loot += War.depositLoot(level, home, e);
        }
        releaseChunks(server, c);
        War.finish(server, c, c.outcome == WarState.Campaign.OUT_NONE ? WarState.Campaign.OUT_RECALLED : c.outcome);
        SettlementService.notify(level, home, Component.translatable("message.hearthholm.war_home", alive.size(), c.targetName).withStyle(ChatFormatting.GOLD));
        if (c.outcome == WarState.Campaign.OUT_WON)
            SettlementService.notify(level, home, Component.translatable("message.hearthholm.war_home_loot", loot).withStyle(ChatFormatting.GREEN));
    }

    /** Recall or retreat: the army turns home (the march engine walks it back). */
    public static boolean recall(MinecraftServer server, WarState.Campaign c) {
        if (c.state == WarState.Campaign.RETURNING || c.state == WarState.Campaign.DONE) return false;
        c.state = WarState.Campaign.RETURNING;
        if (c.outcome == WarState.Campaign.OUT_NONE) c.outcome = WarState.Campaign.OUT_RECALLED;
        c.extra.remove("rally");
        c.extra.putDouble("prog_d", 1e9);
        WarState.get(server).setDirty();
        return true;
    }

    // ---- banner orders ---------------------------------------------------------------------------------------

    /** Banner on a block: the army marches to this point and stands there. */
    public static boolean setRally(MinecraftServer server, WarState.Campaign c, BlockPos at) {
        if (c.state != WarState.Campaign.MARCHING && c.state != WarState.Campaign.ASSAULT) return false;
        c.extra.putLong("rally", at.asLong());
        c.extra.putDouble("prog_d", 1e9);
        WarState.get(server).setDirty();
        return true;
    }

    /** Banner in the air: drop the rally point and march on to the target. */
    public static boolean resume(MinecraftServer server, WarState.Campaign c) {
        if (!c.extra.contains("rally")) return false;
        c.extra.remove("rally");
        c.extra.putDouble("prog_d", 1e9);
        WarState.get(server).setDirty();
        return true;
    }

    /** Sneak + banner in the air: the next formation. */
    public static int cycleFormation(MinecraftServer server, WarState.Campaign c) {
        int f = (formation(c) + 1) % FORMATIONS;
        c.extra.putInt("form", f);
        WarState.get(server).setDirty();
        return f;
    }

    /** Banner on a creature: every soldier that is materialized and close turns on it. Never on players. */
    public static int orderAttack(MinecraftServer server, WarState.Campaign c, net.minecraft.world.entity.LivingEntity target) {
        if (target instanceof net.minecraft.world.entity.player.Player || virtual(c)) return 0;
        ServerLevel level = server.overworld();
        int n = 0;
        for (UUID id : c.soldiers) {
            if (!(level.getEntity(id) instanceof SettlerEntity e) || !e.isAlive() || e == target) continue;
            if (target instanceof SettlerEntity t && c.id.equals(t.campaignId())) continue;
            if (e.distanceToSqr(target) > 64 * 64) continue;
            e.setTarget(target);
            n++;
        }
        return n;
    }

    // ---- chunks --------------------------------------------------------------------------------------------

    private static void forceChunks(ServerLevel level, WarState.Campaign c, BlockPos at) {
        int cx = at.getX() >> 4, cz = at.getZ() >> 4;
        long key = ChunkPos.pack(cx, cz);
        if (c.extra.getLongOr("fc_at", Long.MIN_VALUE) == key) return;
        Set<Long> want = new HashSet<>();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) want.add(ChunkPos.pack(cx + dx, cz + dz));
        Set<Long> had = forced(c);
        for (long k : had) if (!want.contains(k)) level.setChunkForced(ChunkPos.getX(k), ChunkPos.getZ(k), false);
        for (long k : want) if (!had.contains(k)) level.setChunkForced(ChunkPos.getX(k), ChunkPos.getZ(k), true);
        ListTag l = new ListTag();
        for (long k : want) l.add(LongTag.valueOf(k));
        c.extra.put("fc", l);
        c.extra.putLong("fc_at", key);
    }

    private static Set<Long> forced(WarState.Campaign c) {
        Set<Long> out = new HashSet<>();
        for (Tag t : c.extra.getListOrEmpty("fc")) if (t instanceof LongTag lt) out.add(lt.longValue());
        return out;
    }

    static void releaseChunks(MinecraftServer server, WarState.Campaign c) {
        Settlement home = SettlementManager.get(server).byId(c.attacker);
        ServerLevel level = home == null ? server.overworld() : server.getLevel(home.dimension);
        if (level != null) for (long k : forced(c)) level.setChunkForced(ChunkPos.getX(k), ChunkPos.getZ(k), false);
        c.extra.remove("fc");
        c.extra.remove("fc_at");
        for (UUID u : c.soldiers) GOALS.remove(u);
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    static double flat(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    static Vec3 flatDir(Vec3 from, Vec3 to) {
        Vec3 d = new Vec3(to.x - from.x, 0, to.z - from.z);
        double l = d.length();
        return l < 1e-4 ? new Vec3(0, 0, 1) : d.scale(1 / l);
    }

    private static Vec3 centre(List<SettlerEntity> alive) {
        if (alive.isEmpty()) return Vec3.ZERO;
        Vec3 p = Vec3.ZERO;
        for (SettlerEntity e : alive) p = p.add(e.position());
        return p.scale(1.0 / alive.size());
    }

    /** The surface at a column (loads the chunk), nudged off water to dry land within 12 blocks when there is some. */
    static BlockPos ground(ServerLevel level, BlockPos at) {
        level.getChunk(at.getX() >> 4, at.getZ() >> 4);
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
        if (level.getFluidState(top.below()).isEmpty() && level.getFluidState(top).isEmpty()) return top;
        for (int r = 2; r <= 12; r += 2) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.relative(d, r));
                if (level.isLoaded(q) && level.getFluidState(q.below()).isEmpty() && level.getFluidState(q).isEmpty()) return q;
            }
        }
        return top;
    }

    static void notifyBoth(MinecraftServer server, WarState.Campaign c, String key) {
        SettlementManager mgr = SettlementManager.get(server);
        for (UUID id : new UUID[]{c.attacker, c.target}) {
            Settlement s = mgr.byId(id);
            if (s == null) continue;
            ServerLevel l = server.getLevel(s.dimension);
            if (l != null) SettlementService.notify(l, s, Component.translatable("message.hearthholm." + key, c.attackerName, c.targetName, c.soldiers.size())
                    .withStyle(id.equals(c.attacker) ? ChatFormatting.GOLD : ChatFormatting.RED));
        }
    }
}
