package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import io.github.operagtx.hearthholm.core.Balance;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Walks the route of all patrol posts (in placement order) day and night. */
public class GuardJob extends SiteJob {
    private int postIndex;

    public GuardJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.PATROL_ID);
    }

    @Override protected boolean exclusive() { return false; }
    @Override protected int toolRetryTicks() { return Balance.WEAPON_RETRY_TICKS; }

    /** Patrol posts of the settlement, in route order (excluding closed territory). */
    private List<Settlement.SiteRecord> posts(Settlement st) {
        List<Settlement.SiteRecord> posts = new ArrayList<>();
        for (Settlement.SiteRecord r : st.sitesOf(WorkSiteTypes.PATROL_ID)) {
            if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, r.pos())) posts.add(r);
        }
        posts.sort(Comparator.comparingLong(r -> r.pos().asLong()));
        return posts;
    }

    /** Chests next to the post nearest to the guard come first (weapons, arrows), then the warehouse. */
    @Override
    protected List<BlockPos> dropOffs() {
        List<BlockPos> out = new ArrayList<>();
        Settlement st = settler.settlement();
        if (st != null) {
            BlockPos near = null;
            double best = Double.MAX_VALUE;
            for (Settlement.SiteRecord r : st.sitesOf(WorkSiteTypes.PATROL_ID)) {
                double d = r.pos().distSqr(settler.blockPosition());
                if (d < best) { best = d; near = r.pos(); }
            }
            if (near != null) out.addAll(chestsNear(near, 3));
        }
        out.addAll(storage());
        return out;
    }

    /** Loot of the fallen: walk to a claimable drop inside the patrol radius, and carry the haul home when pockets fill or the shift ends. */
    private @Nullable Task lootTask(SettlerEntity s, Settlement st, List<Settlement.SiteRecord> posts) {
        List<CombatLoot.SearchZone> zones = new ArrayList<>();
        if (posts.isEmpty()) {
            zones.add(new CombatLoot.SearchZone(Vec3.atBottomCenterOf(st.center), 12));
        } else {
            for (Settlement.SiteRecord r : posts) {
                if (!s.level().isLoaded(r.pos())) continue;
                int radius = s.level().getBlockEntity(r.pos()) instanceof WorkSiteBlockEntity w ? w.option("radius") : 8;
                zones.add(new CombatLoot.SearchZone(Vec3.atBottomCenterOf(r.pos()), radius));
            }
        }
        return CombatLoot.nextTask(this, s, zones);
    }

    @Override
    public int shiftEndKeep(SettlerEntity settler, net.minecraft.world.item.ItemStack stack, int keptSoFar) {
        if (stack.is(io.github.operagtx.hearthholm.registry.ModItems.HEALING_SALVE)) return Math.max(0, 4 - keptSoFar);
        if (stack.is(io.github.operagtx.hearthholm.combat.Traps.item())) return Balance.GUARD_TRAPS_CARRY;   // R6: traps stay in the pockets
        return 0;
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        Task gear = CombatGear.trip(this, s);
        if (gear != null) return gear;
        Settlement st = s.settlement();
        if (st == null) return new Wait(100);
        List<Settlement.SiteRecord> posts = posts(st);
        Task loot = lootTask(s, st, posts);
        if (loot != null) return loot;
        Task light = lightTown(s, st);
        if (light != null) return light;
        Task trap = trapTask(s, st);
        if (trap != null) return trap;
        if (posts.isEmpty()) {
            s.setStatus("patrolling_hall");
            for (int attempt = 0; attempt < 6; attempt++) {
                Vec3 t = Vec3.atBottomCenterOf(st.center).add(s.getRandom().nextInt(21) - 10, 0, s.getRandom().nextInt(21) - 10);
                if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, net.minecraft.util.Mth.floor(t.x), net.minecraft.util.Mth.floor(t.z))) {
                    return new Sequence(new MoveTo(t, 2, 0.55), new Wait(60));
                }
            }
            return new Wait(60);
        }
        BlockPos post = posts.get(postIndex++ % posts.size()).pos();
        int wait = 15 * 20;
        int radius = 6;
        if (s.level().getBlockEntity(post) instanceof WorkSiteBlockEntity w) {
            wait = w.option("wait") * 20;
            radius = w.option("radius");
        }
        s.setStatus("patrolling");
        Vec3 look = Vec3.atCenterOf(post).add(s.getRandom().nextInt(2 * radius + 1) - radius, 1, s.getRandom().nextInt(2 * radius + 1) - radius);
        return new Sequence(MoveTo.block(post, 2.2), new Wait(wait, look));
    }

    private long nextTorch, nextTrap;

    /**
     * R6: iron traps. On each round the guard notes where hostile mobs walk inside the town; then sets sprung traps
     * again, moves a trap that has caught nothing for days to a busier spot, and lays new traps (up to GUARD_TRAPS_MAX)
     * on the busiest ground, taking them from the warehouse a few at a time.
     */
    private @Nullable Task trapTask(SettlerEntity s, Settlement st) {
        long now = s.level().getGameTime();
        if (now < nextTrap) return null;
        nextTrap = now + Balance.GUARD_TRAP_COOLDOWN_TICKS;
        var level = (net.minecraft.server.level.ServerLevel) s.level();
        io.github.operagtx.hearthholm.combat.Traps.sample(level, st, s.blockPosition(), 48);
        List<BlockPos> traps = io.github.operagtx.hearthholm.combat.Traps.of(level, st);
        traps.sort(Comparator.comparingDouble(p -> p.distSqr(s.blockPosition())));
        for (BlockPos p : traps) {
            if (level.getBlockState(p).getValue(io.github.operagtx.hearthholm.block.IronTrapBlock.SET)) continue;
            if (level.getBlockEntity(p) instanceof io.github.operagtx.hearthholm.block.IronTrapBlockEntity be && be.holding()) continue;   // its prey is the fight's business
            s.setStatus("resetting_trap");
            return new Sequence(MoveTo.block(p, 1.8), new io.github.operagtx.hearthholm.entity.ai.tasks.Run(who -> {
                if (level.getBlockEntity(p) instanceof io.github.operagtx.hearthholm.block.IronTrapBlockEntity be && !be.holding()) {
                    be.rearm(level);
                    who.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
                    who.gainXp(1);
                    st.count("trap_reset", 1);
                }
            }));
        }
        BlockPos stale = io.github.operagtx.hearthholm.combat.Traps.stale(level, st, traps);
        if (stale != null) {
            s.setStatus("moving_trap");
            return new Sequence(MoveTo.block(stale, 1.8), new io.github.operagtx.hearthholm.entity.ai.tasks.Run(who -> {
                if (!(level.getBlockState(stale).getBlock() instanceof io.github.operagtx.hearthholm.block.IronTrapBlock)) return;
                level.removeBlock(stale, false);
                who.store(new net.minecraft.world.item.ItemStack(io.github.operagtx.hearthholm.combat.Traps.item()));
                who.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
                level.playSound(null, stale, net.minecraft.sounds.SoundEvents.CHAIN_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1f);
                nextTrap = 0;   // lay it down on the new spot right away
            }));
        }
        if (traps.size() >= Balance.GUARD_TRAPS_MAX) return null;
        BlockPos spot = io.github.operagtx.hearthholm.combat.Traps.bestSpot(level, st, traps);
        if (spot == null) return null;
        var item = io.github.operagtx.hearthholm.combat.Traps.item();
        if (!s.has(item)) {
            Task f = fetch(x -> x.is(item), Balance.GUARD_TRAPS_CARRY, "fetching_traps");
            if (f != null) nextTrap = now;
            return f;
        }
        s.setStatus("setting_trap");
        return new Sequence(MoveTo.block(spot, 1.8), new io.github.operagtx.hearthholm.entity.ai.tasks.Run(who -> {
            if (!io.github.operagtx.hearthholm.combat.Traps.canSet(level, st, spot) || !who.takeItem(item, 1)) return;
            level.setBlock(spot, io.github.operagtx.hearthholm.registry.ModBlocks.IRON_TRAP.defaultBlockState(), 3);
            level.playSound(null, spot, net.minecraft.sounds.SoundEvents.CHAIN_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 0.9f, 1f);
            level.playSound(null, spot, net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_OPEN, net.minecraft.sounds.SoundSource.BLOCKS, 0.7f, 1.3f);
            who.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
            who.getLookControl().setLookAt(Vec3.atCenterOf(spot));
            who.gainXp(1);
            st.count("trap_set", 1);
        }));
    }

    private static boolean coal(net.minecraft.world.item.ItemStack x) {
        return x.is(net.minecraft.world.item.Items.COAL) || x.is(net.minecraft.world.item.Items.CHARCOAL);
    }

    /**
     * Wave R2: on the round the guard lights dark open-air spots of the town where monsters could spawn - a few torches per
     * round, from the post chest or the warehouse, or made on the spot from coal/charcoal and a stick.
     */
    private @Nullable Task lightTown(SettlerEntity s, Settlement st) {
        long now = s.level().getGameTime();
        if (now < nextTorch) return null;
        nextTorch = now + Balance.GUARD_TORCH_COOLDOWN_TICKS;
        var level = (net.minecraft.server.level.ServerLevel) s.level();
        List<BlockPos> dark = darkSpots(level, s, st, Balance.GUARD_TORCHES_PER_ROUND);
        if (dark.isEmpty()) return null;
        var torch = net.minecraft.world.item.Items.TORCH;
        if (s.count(x -> x.is(torch)) == 0) makeTorches(s);
        if (s.count(x -> x.is(torch)) == 0) {
            Task f = fetch(x -> x.is(torch), 16, "fetching_torches");
            if (f == null && s.count(GuardJob::coal) == 0) f = fetch(GuardJob::coal, 4, "fetching_torches");
            else if (f == null && s.count(x -> x.is(net.minecraft.world.item.Items.STICK)) == 0)
                f = fetch(x -> x.is(net.minecraft.world.item.Items.STICK), 4, "fetching_torches");
            if (f != null) { nextTorch = now + 100; return f; }   // perf: a failed trip must not rescan every tick
            nextTorch = now + Balance.GUARD_TORCH_COOLDOWN_TICKS * 3L;   // nothing to light the town with
            return null;
        }
        s.setStatus("lighting_town");
        List<Task> steps = new ArrayList<>();
        io.github.operagtx.hearthholm.perf.Reservations.release(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.TORCH);
        for (BlockPos p : dark) io.github.operagtx.hearthholm.perf.Reservations.add(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.TORCH,
                io.github.operagtx.hearthholm.perf.Reservations.key(p), 2400);
        for (BlockPos p : dark) {
            steps.add(MoveTo.block(p, 2.5));
            steps.add(new io.github.operagtx.hearthholm.entity.ai.tasks.Run(who -> placeTorch(who, p)));
        }
        return new Sequence(steps.toArray(new Task[0]));
    }

    /** Coal or charcoal plus a stick make four torches, the way a player would at a crafting table. */
    private static void makeTorches(SettlerEntity s) {
        while (s.count(GuardJob::coal) > 0 && s.count(x -> x.is(net.minecraft.world.item.Items.STICK)) > 0 && s.freeSlots() >= 0) {
            if (!s.takeItem(net.minecraft.world.item.Items.CHARCOAL, 1) && !s.takeItem(net.minecraft.world.item.Items.COAL, 1)) return;
            s.takeItem(net.minecraft.world.item.Items.STICK, 1);
            s.store(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TORCH, 4));
        }
    }

    private static void placeTorch(SettlerEntity s, BlockPos p) {
        var level = (net.minecraft.server.level.ServerLevel) s.level();
        io.github.operagtx.hearthholm.perf.Reservations.release(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.TORCH,
                io.github.operagtx.hearthholm.perf.Reservations.key(p));   // PERF2: the patch is lit (or cannot be): free it
        if (!darkSpot(level, p) || !s.takeItem(net.minecraft.world.item.Items.TORCH, 1)) return;
        level.setBlock(p, net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState(), 3);
        level.playSound(null, p, net.minecraft.sounds.SoundEvents.WOOD_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1.0f);
        s.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
        s.getLookControl().setLookAt(Vec3.atCenterOf(p));
        s.gainXp(1);
        Settlement st = s.settlement();
        if (st != null) st.count("guard_torch", 1);
    }

    /** Open-air spot on a solid floor where no light reaches: a mob could spawn there tonight. */
    public static boolean darkSpot(net.minecraft.world.level.Level level, BlockPos p) {
        if (!level.getBlockState(p).isAir() || !level.getBlockState(p.above()).isAir()) return false;
        BlockPos b = p.below();
        var floor = level.getBlockState(b);
        if (!floor.isFaceSturdy(level, b, net.minecraft.core.Direction.UP) || floor.is(net.minecraft.tags.BlockTags.LEAVES)
                || floor.getBlock() instanceof net.minecraft.world.level.block.FarmlandBlock || level.getBlockEntity(b) != null) return false;
        if (!level.canSeeSky(p)) return false;
        return level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, p) == 0;
    }

    /** Up to {@code max} dark spots around the guard inside the town, nearest first, spread out so one torch covers its patch. */
    public static List<BlockPos> darkSpots(net.minecraft.server.level.ServerLevel level, SettlerEntity s, Settlement st, int max) {
        List<net.minecraft.world.phys.AABB> zones = new ArrayList<>();
        for (Settlement.SiteRecord r : st.sites) {
            if (level.isLoaded(r.pos()) && level.getBlockEntity(r.pos()) instanceof WorkSiteBlockEntity w && w.hasZone()) {
                var b = w.zone().bounds(r.pos().getY() - 16, r.pos().getY() + 16);
                if (b != null) zones.add(b);
            }
        }
        int r = Balance.GUARD_TORCH_SCAN;
        BlockPos c = s.blockPosition();
        List<BlockPos> found = new ArrayList<>();
        // perf (load test): a dark spot sees the sky and stands on a solid floor, so only the top of each column can be one
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            int x = c.getX() + dx, z = c.getZ() + dz;
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
            if (Math.abs(y - c.getY()) > 3) continue;
            BlockPos p = m.set(x, y, z);
            if (!st.contains(level.dimension(), p) || io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, p)) continue;
            if (!darkSpot(level, p)) continue;
            Vec3 v = Vec3.atCenterOf(p);
            boolean inZone = false;
            for (var zb : zones) if (zb.contains(v)) { inZone = true; break; }
            if (!inZone) found.add(p.immutable());
        }
        found.sort(Comparator.comparingDouble(p -> p.distSqr(c)));
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : found) {
            if (io.github.operagtx.hearthholm.perf.Reservations.heldNear(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.TORCH, p, 8)) continue;   // PERF2: another guard lights this patch
            boolean near = false;
            for (BlockPos o : out) if (o.distSqr(p) < 64) { near = true; break; }
            if (near) continue;
            out.add(p);
            if (out.size() >= max) break;
        }
        return out;
    }
}
