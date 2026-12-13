package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.block.PalisadeBlock;
import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Wave WAR3: the assault, run by {@link Armies} every 10 ticks while a campaign is at the walls.
 * <ul>
 *   <li>Fight: the soldiers head for the warehouse; only military fight (defender guards, warriors, archers... or the
 *   village guards), civilians are never touched, players only in answer to a hit. Soldiers do not open doors at the
 *   target: stuck at a door, palisade gate or palisade, they break it (the block is written down for repair).</li>
 *   <li>Retreat: a side gives up when it has lost at least half of its fighters and clearly more than the other side
 *   (+25 points or twice as much). The defenders give up -> loot; the attackers give up -> they go home, lost.</li>
 *   <li>Loot: dearest stacks first, from the warehouse, then every other chest of the town, up to 25% of the town's
 *   chest value; 9 pocket slots a soldier. A village gives its weekly stock by kind and some marks.</li>
 *   <li>Battlefield drops (everything of the fallen) last 10 minutes; the side holding the field takes them.</li>
 * </ul>
 */
public final class Assault {
    public static final int FIGHT = 0, LOOT = 1;
    public static final int POCKETS = 9;
    static final double CAP = 0.25;
    static final long FIGHT_MAX = 9600, LOOT_MAX = 3600;
    static final int BREAK_DOOR = 80, BREAK_PALISADE = 140;
    public static final String GUARD_TAG = "hh_war_guard:", DROP_TAG = "hh_war_drop:";

    /** Per soldier: the block being broken, progress, and the last progress toward its goal. */
    private record Breaking(BlockPos pos, int ticks) {}
    private static final Map<UUID, Breaking> BREAKING = new HashMap<>();
    private static final Map<UUID, double[]> PROGRESS = new HashMap<>();   // {best distance, game time}

    private Assault() {}

    // ---- queries ---------------------------------------------------------------------------------------------

    /** A soldier at the walls: it breaks doors instead of opening them. */
    public static boolean storming(SettlerEntity e) {
        if (e.campaignId() == null || !(e.level() instanceof ServerLevel sl)) return false;
        WarState.Campaign c = WarState.get(sl.getServer()).campaign(e.campaignId());
        return c != null && c.state == WarState.Campaign.ASSAULT;
    }

    public static boolean isVillageGuard(SettlerEntity e) {
        for (String t : e.entityTags()) if (t.startsWith(GUARD_TAG)) return true;
        return false;
    }

    static @Nullable UUID guardCampaign(SettlerEntity e) {
        for (String t : e.entityTags()) if (t.startsWith(GUARD_TAG)) return WarState.uuid(t.substring(GUARD_TAG.length()));
        return null;
    }

    /** The assault going on against this town right now, if any. */
    public static WarState.@Nullable Campaign against(MinecraftServer server, @Nullable UUID town) {
        if (town == null) return null;
        for (WarState.Campaign c : WarState.get(server).campaigns)
            if (c.state == WarState.Campaign.ASSAULT && c.target.equals(town)) return c;
        return null;
    }

    /** Two settlers on opposite sides of a war: a raider and a defender (or village guard) of its campaign. */
    public static boolean enemies(SettlerEntity a, SettlerEntity b) {
        if (!(a.level() instanceof ServerLevel sl)) return false;
        if (a.campaignId() == null && b.campaignId() == null) return false;
        SettlerEntity raider = a.campaignId() != null ? a : b, other = raider == a ? b : a;
        if (other.campaignId() != null) return false;
        WarState.Campaign c = WarState.get(sl.getServer()).campaign(raider.campaignId());
        if (c == null || !c.active()) return false;
        return c.village ? c.id.equals(guardCampaign(other)) : c.target.equals(other.settlementId()) && other.isCombatant() && !other.isChild();
    }

    public static boolean defendersRetreated(WarState.Campaign c) { return c.extra.getBooleanOr("def_ret", false); }

    public static int phase(WarState.Campaign c) { return c.extra.getIntOr("phase", FIGHT); }

    /** Fighters of the defending side near the target: the town's military at home, or the village guards. */
    public static List<SettlerEntity> defenders(ServerLevel level, WarState.Campaign c) {
        List<SettlerEntity> out = new ArrayList<>();
        AABB box = new AABB(c.targetPos).inflate(c.village ? 48 : radius(level.getServer(), c) + 24.0, 32, c.village ? 48 : radius(level.getServer(), c) + 24.0);
        for (SettlerEntity e : level.getEntitiesOfClass(SettlerEntity.class, box)) {
            if (!e.isAlive() || e.isChild()) continue;
            if (c.village ? c.id.equals(guardCampaign(e)) : isDefender(e, c)) out.add(e);
        }
        return out;
    }

    static boolean isDefender(SettlerEntity e, WarState.Campaign c) {
        return !c.village && c.target.equals(e.settlementId()) && e.isCombatant() && !e.onCampaign();
    }

    private static int radius(MinecraftServer server, WarState.Campaign c) {
        Settlement s = SettlementManager.get(server).byId(c.target);
        return s == null ? 48 : s.radius();
    }

    /** {@code mine} lost at least half and clearly more than {@code theirs}: this side gives up. */
    public static boolean retreats(double mine, double theirs) {
        return mine >= 0.5 && (mine >= theirs + 0.25 || mine >= 2 * theirs);
    }

    public static boolean breakable(BlockState st) {
        if (st.getBlock() instanceof PalisadeGateBlock || st.getBlock() instanceof PalisadeBlock) return true;
        return st.getBlock() instanceof DoorBlock && DoorBlock.isWoodenDoor(st);
    }

    // ---- the step ----------------------------------------------------------------------------------------------

    static void begin(ServerLevel level, WarState.Campaign c) {
        long now = level.getGameTime();
        io.github.operagtx.hearthholm.town.kingdom.KingdomNews.add(level.getServer(), "raid", c.attackerName, c.targetName);
        c.extra.putLong("a_t0", now);
        c.extra.putInt("att0", Math.max(1, c.soldiers.size()));
        c.extra.putInt("fallen0", c.extra.getIntOr("fallen", 0));
        c.extra.putInt("phase", FIGHT);
        if (c.village) spawnGuards(level, c);
        List<SettlerEntity> d = defenders(level, c);
        c.extra.putInt("def0", d.size());
        c.extra.putInt("def_dead", 0);
    }

    /** Returns false when the assault is over (the army turned home). */
    static boolean step(MinecraftServer server, ServerLevel level, WarState.Campaign c, List<SettlerEntity> alive, long now) {
        if (!c.extra.contains("a_t0")) begin(level, c);
        int att0 = c.extra.getIntOr("att0", 1), def0 = c.extra.getIntOr("def0", 0);
        double attLoss = (c.extra.getIntOr("fallen", 0) - c.extra.getIntOr("fallen0", 0)) / (double) att0;
        double defLoss = def0 == 0 ? 1.0 : c.extra.getIntOr("def_dead", 0) / (double) def0;
        if (phase(c) == FIGHT) {
            List<SettlerEntity> defs = defenders(level, c);
            boolean defGone = def0 == 0 || defs.isEmpty();
            if (!defGone && retreats(attLoss, defLoss)) { attackersRetreat(server, level, c, "war_retreat_att"); return false; }
            if (now - c.extra.getLongOr("a_t0", now) > FIGHT_MAX) { attackersRetreat(server, level, c, "war_retreat_time"); return false; }
            if (defGone || retreats(defLoss, attLoss)) {
                c.extra.putBoolean("def_ret", true);
                c.extra.putInt("phase", LOOT);
                c.extra.putLong("l_t0", now);
                for (SettlerEntity d : defs) { d.setTarget(null); d.setLastHurtByMob(null); }
                for (SettlerEntity e : alive) e.setTarget(null);
                startLoot(level, c);
                Armies.notifyBoth(server, c, def0 == 0 ? "war_no_defenders" : "war_def_retreat");
            }
        }
        if (phase(c) == FIGHT) fight(level, c, alive, now);
        else if (loot(level, c, alive, now)) { won(server, level, c); return false; }
        return true;
    }

    /** The cart waits a few blocks behind the army, on the side of home. */
    private static void cartBehind(ServerLevel level, WarState.Campaign c) {
        Vec3 p = Armies.pos(c);
        Vec3 back = Armies.flatDir(Vec3.atBottomCenterOf(c.targetPos), Vec3.atBottomCenterOf(c.origin));
        WarCarts.follow(level, c, p.add(back.scale(6)), 1.0, false);
    }

    private static void fight(ServerLevel level, WarState.Campaign c, List<SettlerEntity> alive, long now) {
        cartBehind(level, c);
        Vec3 goal = Vec3.atBottomCenterOf(storeGoal(level, c, null));
        for (SettlerEntity e : alive) {
            if (e.getTarget() != null) { BREAKING.remove(e.getUUID()); continue; }
            Armies.setGoal(e, goal, 1.1, false);
            breakThrough(level, c, e, goal, now);
        }
    }

    /** Stuck for 3 s with a door, gate or palisade in reach: break it (written down for the builders). */
    private static void breakThrough(ServerLevel level, WarState.Campaign c, SettlerEntity e, Vec3 goal, long now) {
        double d = Armies.flat(e.position(), goal);
        double[] p = PROGRESS.computeIfAbsent(e.getUUID(), k -> new double[]{d, now});
        Breaking b = BREAKING.get(e.getUUID());
        BlockPos door = b == null ? doorAhead(level, e, goal) : null;   // raiders smash the doors in their way at once
        if (door == null && d < p[0] - 1.0) { p[0] = d; p[1] = now; BREAKING.remove(e.getUUID()); return; }
        if (b == null) {
            if (door == null && (now - p[1] < 60 || d < 3)) return;
            BlockPos pick = door != null ? door : pickBlock(level, e, goal);
            if (pick == null) return;
            b = new Breaking(pick, 0);
        }
        BlockState st = level.getBlockState(b.pos());
        if (!breakable(st)) { BREAKING.remove(e.getUUID()); p[1] = now; return; }
        int need = st.getBlock() instanceof PalisadeBlock ? BREAK_PALISADE : BREAK_DOOR;
        int t = b.ticks() + 10;
        Armies.setGoal(e, e.position(), 0.8, true);
        e.getLookControl().setLookAt(Vec3.atCenterOf(b.pos()));
        e.getNavigation().stop();
        e.swingArm(InteractionHand.MAIN_HAND);
        level.playSound(null, b.pos(), st.getBlock() instanceof DoorBlock ? SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR : SoundEvents.WOOD_HIT, SoundSource.HOSTILE, 0.8f, 0.9f + level.getRandom().nextFloat() * 0.2f);
        level.destroyBlockProgress(e.getId(), b.pos(), Math.min(9, t * 10 / need));
        if (t >= need) {
            level.destroyBlockProgress(e.getId(), b.pos(), -1);
            Repairs.record(level.getServer(), c.target, level, b.pos());
            level.destroyBlock(b.pos(), false, e);
            BREAKING.remove(e.getUUID());
            p[1] = now;
            p[0] = d;
        } else BREAKING.put(e.getUUID(), new Breaking(b.pos(), t));
    }

    /** A wooden door or palisade gate (open or shut) on the next steps of the soldier's path, within 2 blocks. */
    private static @Nullable BlockPos doorAhead(ServerLevel level, SettlerEntity e, Vec3 goal) {
        var path = e.getNavigation().getPath();
        if (path == null || path.isDone()) return null;
        for (int i = path.getNextNodeIndex(); i < Math.min(path.getNodeCount(), path.getNextNodeIndex() + 3); i++) {
            BlockPos q = path.getNodePos(i);
            if (q.distToCenterSqr(e.position()) > 2.5 * 2.5) break;
            BlockState st = level.getBlockState(q);
            if (breakable(st) && !(st.getBlock() instanceof PalisadeBlock)) return q;
        }
        return null;
    }

    private static @Nullable BlockPos pickBlock(ServerLevel level, SettlerEntity e, Vec3 goal) {
        BlockPos base = e.blockPosition();
        BlockPos best = null;
        double bestD = 1e9;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy <= 1; dy++) {
            BlockPos q = base.offset(dx, dy, dz);
            BlockState st = level.getBlockState(q);
            if (!breakable(st)) continue;
            if (st.getBlock() instanceof DoorBlock && st.getValue(DoorBlock.OPEN)) continue;
            if (st.hasProperty(DoorBlock.HALF) && st.getValue(DoorBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) q = q.below();
            double dd = Vec3.atCenterOf(q).distanceToSqr(goal) + e.position().distanceToSqr(Vec3.atCenterOf(q)) * 2;
            if (dd < bestD) { bestD = dd; best = q; }
        }
        return best;
    }

    // ---- loot --------------------------------------------------------------------------------------------------

    /** The town's chests: the warehouse first, then every other building's containers. */
    static List<BlockPos> chests(MinecraftServer server, WarState.Campaign c) {
        Settlement s = SettlementManager.get(server).byId(c.target);
        if (s == null) return List.of();
        LinkedHashSet<BlockPos> out = new LinkedHashSet<>(s.storagePositions());
        for (BuildingRecord b : s.buildings) out.addAll(b.containers());
        return new ArrayList<>(out);
    }

    private static @Nullable Container container(ServerLevel level, BlockPos p) {
        if (!level.isLoaded(p)) return null;
        BlockEntity be = level.getBlockEntity(p);
        if (be instanceof net.minecraft.world.level.block.entity.ChestBlockEntity) {
            Container cc = net.minecraft.world.level.block.ChestBlock.getContainer(
                    (net.minecraft.world.level.block.ChestBlock) level.getBlockState(p).getBlock(), level.getBlockState(p), level, p, true);
            if (cc != null) return cc;
        }
        return be instanceof Container ct ? ct : null;
    }

    private static double value(@Nullable Container ct) {
        if (ct == null) return 0;
        double v = 0;
        for (int i = 0; i < ct.getContainerSize(); i++) v += LootValue.value(ct.getItem(i));
        return v;
    }

    private static void startLoot(ServerLevel level, WarState.Campaign c) {
        double total = 0;
        if (c.village) total = villageStockValue(level, c) / CAP;   // the village gives its whole stock
        else {
            Set<Container> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (BlockPos p : chests(level.getServer(), c)) {
                Container ct = container(level, p);
                if (ct != null && seen.add(ct)) total += value(ct);
            }
        }
        c.extra.putDouble("cap", total * CAP);
        c.extra.putDouble("got", 0);
    }

    /** One loot step; true when the loot is done. */
    private static boolean loot(ServerLevel level, WarState.Campaign c, List<SettlerEntity> alive, long now) {
        double cap = c.extra.getDoubleOr("cap", 0), got = c.extra.getDoubleOr("got", 0);
        if (got >= cap - 0.01 || now - c.extra.getLongOr("l_t0", now) > LOOT_MAX) return true;
        if (c.village) return lootVillage(level, c, alive);
        List<BlockPos> chests = chests(level.getServer(), c);
        boolean anyRoom = false, anyLeft = false;
        var cart = WarCarts.of(level, c);
        if (cart != null && !alive.isEmpty()) WarCarts.follow(level, c, alive.get(0).position(), 1.1, false);   // the cart rolls up to the looters
        for (SettlerEntity e : alive) {
            boolean toCart = pocketsFree(e) <= 0;
            if (toCart && (cart == null || cart.distanceToSqr(e) > 12 * 12 || !hasFreeSlot(cart.cargo()))) { Armies.setGoal(e, Armies.pos(c), 1.0, true); continue; }
            anyRoom = true;
            BlockPos best = null;
            double bestD = 1e9, bestU = 0;
            for (BlockPos p : chests) {   // the dearest thing in town first; the nearest chest among equals
                Container ct = container(level, p);
                if (ct == null || value(ct) <= 0) continue;
                anyLeft = true;
                double u = 0;
                for (int i = 0; i < ct.getContainerSize(); i++) u = Math.max(u, LootValue.unit(ct.getItem(i)));
                double d = e.position().distanceToSqr(Vec3.atCenterOf(p));
                if (u > bestU + 1e-6 || (Math.abs(u - bestU) <= 1e-6 && d < bestD)) { bestU = u; bestD = d; best = p; }
            }
            if (best == null) continue;
            if (bestD > 3.5 * 3.5 || !inReach(level, e, best)) { Armies.setGoal(e, Vec3.atBottomCenterOf(best), 1.1, false); breakThrough(level, c, e, Vec3.atCenterOf(best), now); continue; }
            Armies.setGoal(e, e.position(), 0.8, true);
            Container ct = container(level, best);
            int slot = -1;
            double bv = 0;
            for (int i = 0; i < ct.getContainerSize(); i++) {
                double u = LootValue.unit(ct.getItem(i));
                if (u > bv) { bv = u; slot = i; }
            }
            if (slot < 0) continue;
            ItemStack src = ct.getItem(slot);
            int n = (int) Math.min(src.getCount(), Math.max(1, Math.floor((cap - got) / bv)));
            ItemStack take = src.split(n);
            ct.setChanged();
            got += LootValue.value(take);
            ItemStack rest = toCart ? cart.take(War.markLoot(take)) : e.inventory().addItem(War.markLoot(take));
            if (!rest.isEmpty()) { ct.setItem(slot, rest.copyAndClear()); }   // pockets full after all: put it back
            e.swingArm(InteractionHand.MAIN_HAND);
            level.playSound(null, best, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 0.5f, 1.1f);
            c.extra.putDouble("got", got);
            if (got >= cap - 0.01) return true;
        }
        return !anyRoom || !anyLeft;
    }

    /** The soldier sees the chest: no wall between his eyes and it (no looting through walls). */
    static boolean inReach(ServerLevel level, SettlerEntity e, BlockPos chest) {
        var hit = level.clip(new net.minecraft.world.level.ClipContext(e.getEyePosition(), Vec3.atCenterOf(chest),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, e));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getBlockPos().equals(chest)
                || level.getBlockState(hit.getBlockPos()).getBlock() instanceof net.minecraft.world.level.block.ChestBlock;
    }

    /** Free loot slots of a soldier: 9 pockets, and only empty inventory slots count. */
    static int pocketsFree(SettlerEntity e) {
        int loot = 0, empty = 0;
        for (int i = 0; i < e.inventory().getContainerSize(); i++) {
            ItemStack st = e.inventory().getItem(i);
            if (st.isEmpty()) empty++;
            else if (War.isLoot(st)) loot++;
        }
        return Math.min(POCKETS - loot, empty);
    }

    // ---- villages ----------------------------------------------------------------------------------------------

    private static double villageStockValue(ServerLevel level, WarState.Campaign c) {
        double v = 0;
        for (ItemStack st : villageStock(level, c, false)) v += LootValue.value(st);
        return v;
    }

    /** The village's weekly stock by kind (logs, fish, ore...) and its purse of marks; {@code take} empties it. */
    private static List<ItemStack> villageStock(ServerLevel level, WarState.Campaign c, boolean take) {
        NeighbourState ns = NeighbourState.get(level.getServer());
        VillageData v = ns.byId(c.target);
        if (v == null) return List.of();
        List<ItemStack> out = new ArrayList<>(io.github.operagtx.hearthholm.world.village.VillageTrade.raidStock(level, v, ns, take));
        if (!c.extra.getBooleanOr("v_marks", false)) {
            out.add(new ItemStack(io.github.operagtx.hearthholm.registry.ModItems.HEARTH_MARK, Math.min(64, 8 + 2 * v.residentIds.size())));
            if (take) c.extra.putBoolean("v_marks", true);
        }
        return out;
    }

    private static boolean lootVillage(ServerLevel level, WarState.Campaign c, List<SettlerEntity> alive) {
        Vec3 centre = Vec3.atBottomCenterOf(c.targetPos);
        boolean near = false;
        for (SettlerEntity e : alive) {
            Armies.setGoal(e, centre, 1.0, false);
            if (Armies.flat(e.position(), centre) < 14) near = true;
        }
        if (!near) return false;
        List<ItemStack> stock = new ArrayList<>(villageStock(level, c, true));
        double got = c.extra.getDoubleOr("got", 0);
        for (ItemStack st : stock) {
            ItemStack rest = War.markLoot(st.copy());
            for (SettlerEntity e : alive) {
                if (rest.isEmpty()) break;
                if (pocketsFree(e) <= 0 && !hasMergeRoom(e, rest)) continue;
                int before = rest.getCount();
                rest = e.inventory().addItem(rest);
                got += LootValue.unit(st) * (before - rest.getCount());
            }
            var cart = WarCarts.of(level, c);
            if (!rest.isEmpty() && cart != null) {
                int before = rest.getCount();
                rest = cart.take(rest);
                got += LootValue.unit(st) * (before - rest.getCount());
            }
        }
        c.extra.putDouble("got", got);
        return true;
    }

    private static boolean hasFreeSlot(Container ct) {
        for (int i = 0; i < ct.getContainerSize(); i++) if (ct.getItem(i).isEmpty()) return true;
        return false;
    }

    private static boolean hasMergeRoom(SettlerEntity e, ItemStack st) {
        for (ItemStack x : e.inventory().getItems()) if (ItemStack.isSameItemSameComponents(x, st) && x.getCount() < x.getMaxStackSize()) return true;
        return false;
    }

    private static void spawnGuards(ServerLevel level, WarState.Campaign c) {
        VillageData v = NeighbourState.get(level.getServer()).byId(c.target);
        int n = Math.max(2, Math.min(5, 2 + (v == null ? 0 : v.residentIds.size()) / 3));
        RandomSource rnd = RandomSource.create(c.id.getLeastSignificantBits());
        for (int i = 0; i < n; i++) {
            SettlerEntity g = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
            if (g == null) continue;
            g.setup(SettlerProfile.random(rnd, false), null);
            g.markArrived();
            g.setProfession(Professions.GUARD);
            g.setPersistenceRequired();
            g.addTag(GUARD_TAG + c.id);
            g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            g.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            g.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
            g.setDropChance(EquipmentSlot.MAINHAND, 0f);
            BlockPos at = Armies.ground(level, c.targetPos.offset((i % 3 - 1) * 2, 0, (i / 3) * 2 - 1));
            g.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
            level.addFreshEntity(g);
        }
    }

    static void removeGuards(ServerLevel level, WarState.Campaign c) {
        if (!c.village) return;
        for (SettlerEntity g : level.getEntitiesOfClass(SettlerEntity.class, new AABB(c.targetPos).inflate(96, 48, 96)))
            if (c.id.equals(guardCampaign(g))) g.discard();
    }

    // ---- endings -----------------------------------------------------------------------------------------------

    private static void won(MinecraftServer server, ServerLevel level, WarState.Campaign c) {
        collectDrops(level, c, true);
        c.outcome = WarState.Campaign.OUT_WON;
        if (c.village) {
            long day = War.day(server);
            WarState st = WarState.get(server);
            st.grudges.put(c.target + "|" + c.attacker, day + War.VILLAGE_GRUDGE_DAYS);
            st.villageLooted.put(c.target, day);
            VillageData v = NeighbourState.get(server).byId(c.target);
            if (v != null) { v.addRelation(c.attacker, -40); NeighbourState.get(server).setDirty(); }
        }
        removeGuards(level, c);
        Armies.recall(server, c);
        c.outcome = WarState.Campaign.OUT_WON;
        Armies.notifyBoth(server, c, "war_looted");
        forget(c);
    }

    private static void attackersRetreat(MinecraftServer server, ServerLevel level, WarState.Campaign c, String key) {
        c.outcome = WarState.Campaign.OUT_LOST;
        Armies.recall(server, c);
        c.outcome = WarState.Campaign.OUT_LOST;
        collectDrops(level, c, false);
        removeGuards(level, c);
        Armies.notifyBoth(server, c, key);
        forget(c);
    }

    private static void forget(WarState.Campaign c) {
        for (UUID u : c.soldiers) { BREAKING.remove(u); PROGRESS.remove(u); }
    }

    /** The side holding the field takes the battlefield drops: the attackers into their pockets, the defenders to
     *  their warehouse. Done once per campaign. */
    static void collectDrops(ServerLevel level, WarState.Campaign c, boolean attackersWin) {
        if (c.extra.getBooleanOr("drops_done", false)) return;
        c.extra.putBoolean("drops_done", true);
        String tag = DROP_TAG + c.id;
        List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(c.targetPos).inflate(96, 48, 96), it -> it.entityTags().contains(tag));
        Settlement def = c.village ? null : SettlementManager.get(level.getServer()).byId(c.target);
        List<SettlerEntity> army = new ArrayList<>();
        for (UUID u : c.soldiers) if (level.getEntity(u) instanceof SettlerEntity e && e.isAlive()) army.add(e);
        for (ItemEntity it : drops) {
            ItemStack st = it.getItem().copy();
            if (attackersWin) {
                ItemStack rest = War.markLoot(st);
                for (SettlerEntity e : army) { if (rest.isEmpty()) break; if (pocketsFree(e) > 0 || hasMergeRoom(e, rest)) rest = e.inventory().addItem(rest); }
                var cart = WarCarts.of(level, c);
                if (!rest.isEmpty() && cart != null) rest = cart.take(rest);
                if (rest.isEmpty()) it.discard();
                else it.setItem(War.unmark(rest));
            } else if (def != null) {
                War.deliver(level.getServer(), def, st);
                it.discard();
            }
        }
    }

    /** A defender (or a village guard) falls: counted for the retreat rule; its drops are battlefield drops. */
    public static @Nullable UUID onDefenderDeath(ServerLevel level, SettlerEntity e) {
        UUID g = guardCampaign(e);
        WarState.Campaign c = g != null ? WarState.get(level.getServer()).campaign(g) : null;
        if (c == null && e.isCombatant() && !e.onCampaign()) c = against(level.getServer(), e.settlementId());
        if (c == null) return null;
        c.extra.putInt("def_dead", c.extra.getIntOr("def_dead", 0) + 1);
        WarState.get(level.getServer()).setDirty();
        return c.id;
    }

    /** The goal of the fight: the warehouse (its first chest), the hall, or the village centre. */
    static BlockPos storeGoal(ServerLevel level, WarState.Campaign c, @Nullable SettlerEntity e) {
        if (c.village) return c.targetPos;
        Settlement s = SettlementManager.get(level.getServer()).byId(c.target);
        if (s == null) return c.targetPos;
        List<BlockPos> st = s.storagePositions();
        return st.isEmpty() ? s.center : st.get(0);
    }

    public static void reset() { BREAKING.clear(); PROGRESS.clear(); }
}
