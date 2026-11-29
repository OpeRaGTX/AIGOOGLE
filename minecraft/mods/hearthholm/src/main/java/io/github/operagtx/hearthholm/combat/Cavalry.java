package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.mixin.MobAccessor;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Cavalry mount management: finding, saddling, boarding, steering, reload recovery, and dismounting.
 *
 * <p>Architecture:
 * <ul>
 *   <li>In MC 26.3, non-player {@code Mob} passengers do not drive {@code Horse.travelRidden()}, so instead
 *       {@link SettlerEntity#getNavigation()} delegates to the horse's {@code GroundPathNavigation} while mounted
 *       and {@link io.github.operagtx.hearthholm.entity.ai.goals.SettlerBrainGoal} stays active while cavalry-mounted.</li>
 *   <li>{@link HeldGoal} suppresses the horse's wandering/panic/tempt goals (keeping {@code Flag.JUMP} free so
 *       vanilla {@code FloatGoal} still swims), while {@link #tickMounted(SettlerEntity)} clears grazing/rearing
 *       flags every tick so {@code AbstractHorse.isImmobile()} never freezes the horse mid-patrol or mid-charge.</li>
 *   <li>Transient attribute modifiers give the horse full-settlement {@code FOLLOW_RANGE} (&ge; 64) and a brisk
 *       minimum speed floor while ridden, and are removed cleanly on dismount.</li>
 * </ul>
 */
public final class Cavalry {
    /** Entity tag of a horse currently carrying a cavalryman. Removed on dismount to restore normal horse AI. */
    public static final String TAG = "hh_cavalry_mount";

    private static final Identifier FOLLOW_RANGE_MOD = Hearthholm.id("cavalry_follow_range");
    private static final Identifier MIN_SPEED_MOD = Hearthholm.id("cavalry_min_speed");

    private Cavalry() {}

    /** The horse this settler currently rides as a cavalryman, or null. */
    public static @Nullable Horse mountOf(SettlerEntity s) {
        return s.getVehicle() instanceof Horse h && h.entityTags().contains(TAG) ? h : null;
    }

    /** True if the horse already wears a saddle (whether placed by a player or a cavalryman). */
    public static boolean saddled(Horse h) {
        return h.isSaddled() || !h.getItemBySlot(EquipmentSlot.SADDLE).isEmpty();
    }

    /**
     * Finds the best free adult horse in the settlement or near the cavalryman.
     * Always prioritizes horses that ALREADY wear a saddle over unsaddled horses, then nearest distance.
     */
    public static @Nullable Horse findHorse(SettlerEntity s, Settlement st) {
        if (!(s.level() instanceof ServerLevel sl)) return null;
        int r = Math.max(24, st.radius() + 12);
        Set<Horse> candidates = new LinkedHashSet<>();
        candidates.addAll(sl.getEntitiesOfClass(Horse.class, new AABB(st.center).inflate(r, 24, r), Cavalry::isFreeMount));
        candidates.addAll(sl.getEntitiesOfClass(Horse.class, s.getBoundingBox().inflate(24, 12, 24), Cavalry::isFreeMount));
        return candidates.stream()
                .min(Comparator.comparing((Horse h) -> !saddled(h))
                        .thenComparingDouble(s::distanceToSqr))
                .orElse(null);
    }

    /** Finds the nearest free already-saddled horse within {@code maxRange} blocks (used for quick raid/party mounting). */
    public static @Nullable Horse findSaddledHorse(SettlerEntity s, @Nullable Settlement st, double maxRange) {
        if (!(s.level() instanceof ServerLevel sl)) return null;
        AABB box = s.getBoundingBox().inflate(maxRange, 12, maxRange);
        return sl.getEntitiesOfClass(Horse.class, box, h -> isFreeMount(h) && saddled(h)).stream()
                .min(Comparator.comparingDouble(s::distanceToSqr))
                .orElse(null);
    }

    private static boolean isFreeMount(Horse h) {
        return h.isAlive() && !h.isVehicle() && !h.isBaby() && !h.isLeashed();
    }

    /**
     * Ensures {@code h} wears a saddle: returns true immediately if already saddled (e.g. saddled by the player),
     * otherwise moves one saddle from the settler's pockets onto the horse.
     */
    public static boolean saddleFromPockets(SettlerEntity s, Horse h) {
        if (saddled(h)) return true;
        ItemStack saddle = s.takeFirst(st -> st.is(Items.SADDLE), 1);
        if (saddle.isEmpty()) return false;
        h.setTamed(true);
        h.setItemSlot(EquipmentSlot.SADDLE, saddle);
        if (h.level() instanceof ServerLevel sl) {
            sl.playSound(null, h.blockPosition(), SoundEvents.HORSE_SADDLE.value(), SoundSource.NEUTRAL, 0.8f, 1.0f);
        }
        return saddled(h);
    }

    /** Boards {@code h}, clears any grazing/rearing immobility, and hands navigation control to the cavalryman. */
    public static boolean mount(SettlerEntity s, Horse h) {
        if (!h.isAlive() || h.isVehicle() || !saddled(h)) return false;
        h.setTamed(true);
        h.setEating(false);
        h.clearStanding();
        h.addTag(TAG);
        configureMount(h);
        if (s.startRiding(h, true, true)) {
            s.getNavigation().stop();
            return true;
        }
        Hearthholm.LOG.warn("Cavalryman {} could not board the horse at {} (passengers {}, vehicle {})",
                s.getName().getString(), h.blockPosition(), h.getPassengers().size(), s.getVehicle());
        releaseMount(h);
        return false;
    }

    /** Gets off the horse and restores all vanilla horse AI, navigation, and attributes. */
    public static void dismount(SettlerEntity s) {
        if (s.getVehicle() instanceof Horse h) {
            releaseMount(h);
            s.stopRiding();
        }
    }

    /** Finds the closest fence post near {@code nearPos} that has a safe standing spot for a horse beside it. */
    public static @Nullable BlockPos findNearestFence(ServerLevel level, BlockPos nearPos, int radius) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(
                nearPos.offset(-radius, -8, -radius),
                nearPos.offset(radius, 4, radius))) {
            if (!level.isLoaded(p)) continue;
            BlockState st = level.getBlockState(p);
            if (!st.is(BlockTags.FENCES)) continue;
            if (safeSpotAdjacentTo(level, p) == null) continue;
            double distSq = p.distSqr(nearPos);
            double closedWindowPenalty = level.getBlockState(p.above()).isAir() ? 0.0 : 80.0;
            double indoorPenalty = level.canSeeSky(p.above()) ? 0.0 : 120.0;
            double score = distSq + closedWindowPenalty + indoorPenalty;
            if (score < bestScore) {
                bestScore = score;
                best = p.immutable();
            }
        }
        return best;
    }

    /** Finds a hitching fence near the cavalryman's bed, else near his position, else near the settlement center. */
    public static @Nullable BlockPos findTetherFence(ServerLevel level, SettlerEntity s) {
        BlockPos bed = s.bed();
        if (bed != null) {
            BlockPos nearBed = findNearestFence(level, bed, Balance.CAVALRY_TETHER_RADIUS);
            if (nearBed != null) return nearBed;
        }
        BlockPos nearSelf = findNearestFence(level, s.blockPosition(), Balance.CAVALRY_TETHER_RADIUS);
        if (nearSelf != null) return nearSelf;
        Settlement st = s.settlement();
        return st != null ? findNearestFence(level, st.center, Balance.CAVALRY_TETHER_RADIUS) : null;
    }

    /** True when the cavalryman carries a Lead and a safe hitching fence is available. */
    public static boolean canTetherNow(ServerLevel level, SettlerEntity s) {
        return s.has(Items.LEAD) && findTetherFence(level, s) != null;
    }

    private static @Nullable BlockPos safeSpotAdjacentTo(ServerLevel level, BlockPos fencePos) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int dy : new int[]{0, -1, 1}) {
                BlockPos adj = fencePos.relative(d).offset(0, dy, 0);
                if (SmartRouting.isSafeStandPos(level, adj, false)) return adj.immutable();
            }
        }
        return null;
    }

    /**
     * Dismounts the cavalryman, consumes one Lead from his pockets, ties his horse to a fence knot
     * near his bed, and remembers the tethered horse + fence for morning untying.
     */
    public static boolean tieHorseToFence(SettlerEntity s, Horse h, BlockPos fencePos) {
        if (!(s.level() instanceof ServerLevel sl) || !h.isAlive()) return false;
        if (!sl.isLoaded(fencePos) || !sl.getBlockState(fencePos).is(BlockTags.FENCES)) return false;
        if (!s.takeItem(Items.LEAD, 1)) return false;

        dismount(s);
        if (h.blockPosition().distSqr(fencePos) > 16) {
            BlockPos spot = safeSpotAdjacentTo(sl, fencePos);
            if (spot != null) {
                h.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
            }
        }
        LeashFenceKnotEntity knot = LeashFenceKnotEntity.getOrCreateKnot(sl, fencePos);
        knot.playPlacementSound();
        h.setLeashedTo(knot, true);
        s.setTetheredHorse(h.getUUID(), fencePos.immutable());
        return h.isLeashed();
    }

    /** Unties a previously tethered horse, removes the empty knot cleanly, and puts the Lead back in pockets. */
    public static boolean untieAndReclaimLead(SettlerEntity s, Horse h) {
        boolean reclaimed = false;
        // Only reclaim our own fence-knot lead; a lead a player attached stays theirs.
        if (h.isLeashed() && h.getLeashHolder() instanceof LeashFenceKnotEntity) {
            Entity holder = h.getLeashHolder();
            h.removeLeash();
            s.store(new ItemStack(Items.LEAD));
            reclaimed = true;
            if (holder instanceof LeashFenceKnotEntity knot && knot.isAlive()
                    && Leashable.leashableLeashedTo(knot).isEmpty()) {
                knot.discard();
            }
        }
        s.clearTetheredHorse();
        return reclaimed;
    }

    /** Releases any horse still tied by {@code s} (on death, dismissal, or profession change). */
    public static void releaseTetheredHorse(ServerLevel sl, SettlerEntity s, boolean reclaimLead) {
        var horseId = s.tetheredHorseId();
        if (horseId == null) return;
        if (sl.getEntity(horseId) instanceof Horse h && h.isAlive()) {
            if (reclaimLead) {
                untieAndReclaimLead(s, h);
                return;
            }
            if (h.isLeashed()) {
                Entity holder = h.getLeashHolder();
                h.removeLeash();
                if (holder instanceof LeashFenceKnotEntity knot && knot.isAlive()
                        && Leashable.leashableLeashedTo(knot).isEmpty()) {
                    knot.discard();
                }
            }
        }
        s.clearTetheredHorse();
    }

    /**
     * Called every server tick while a cavalryman rides his horse:
     * <ul>
     *   <li>Re-applies {@link #configureMount(Horse)} if lost across save/reload;</li>
     *   <li>Clears {@code isEating()} and {@code isStanding()} so {@code AbstractHorse.isImmobile()} never freezes movement;</li>
     *   <li>Keeps rider body facing aligned smoothly with the mount when riding.</li>
     * </ul>
     */
    public static void tickMounted(SettlerEntity s) {
        Horse h = mountOf(s);
        if (h == null) return;
        configureMount(h);
        if (h.isEating()) h.setEating(false);
        if (h.isStanding()) h.clearStanding();
        if (s.getTarget() == null) {
            s.yBodyRot = h.yBodyRot;
        }
    }

    /** Installs {@link HeldGoal}, enables gate/door pathing, and ensures adequate follow range &amp; speed floor. */
    public static void configureMount(Horse h) {
        var selector = ((MobAccessor) h).hearthholm$goalSelector();
        if (selector.getAvailableGoals().stream().noneMatch(w -> w.getGoal() instanceof HeldGoal)) {
            selector.addGoal(0, new HeldGoal(h));
        }
        if (h.getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
        }
        h.setPathfindingMalus(PathType.DOOR_WOOD_CLOSED, 0.0f);
        h.setPathfindingMalus(PathType.WALKABLE_DOOR, 0.0f);

        AttributeInstance follow = h.getAttribute(Attributes.FOLLOW_RANGE);
        if (follow != null && !follow.hasModifier(FOLLOW_RANGE_MOD)) {
            double needed = Math.max(0.0, 64.0 - follow.getBaseValue());
            if (needed > 0.01) {
                follow.addOrUpdateTransientModifier(new AttributeModifier(FOLLOW_RANGE_MOD, needed, AttributeModifier.Operation.ADD_VALUE));
            }
        }
        AttributeInstance speed = h.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && !speed.hasModifier(MIN_SPEED_MOD)) {
            double minSpeed = Balance.CAVALRY_MIN_SPEED_X100 / 100.0;
            double boost = minSpeed - speed.getBaseValue();
            if (boost > 0.005) {
                speed.addOrUpdateTransientModifier(new AttributeModifier(MIN_SPEED_MOD, boost, AttributeModifier.Operation.ADD_VALUE));
            }
        }
    }

    /** Restores the horse to an ordinary vanilla horse when the cavalryman dismounts. */
    public static void releaseMount(Horse h) {
        h.removeTag(TAG);
        h.getNavigation().stop();
        if (h.getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(false);
        }
        AttributeInstance follow = h.getAttribute(Attributes.FOLLOW_RANGE);
        if (follow != null) follow.removeModifier(FOLLOW_RANGE_MOD);
        AttributeInstance speed = h.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(MIN_SPEED_MOD);
    }

    /** Converts a foot-task speed parameter into a responsive mounted trot/canter speed for {@link Horse#getNavigation()}. */
    public static double navSpeed(Horse h, double requestedFootSpeed) {
        if (requestedFootSpeed <= 0.65) return 1.05;
        if (requestedFootSpeed <= 0.85) return 1.20;
        return 1.35;
    }

    /** Full combat charge gallop speed multiplier for {@link Horse#getNavigation()}. */
    public static double chargeSpeed(Horse h) {
        return Math.max(1.45, Balance.CAVALRY_CHARGE_SPEED_X10 / 10.0);
    }

    /** Unstuck hop that relocates a mounted horse &amp; rider together onto safe ground near {@code target}. */
    public static boolean hopMountNear(SettlerEntity s, Horse h, Vec3 target) {
        Level level = h.level();
        BlockPos center = BlockPos.containing(target);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-3, -1, -3), center.offset(3, 1, 3))) {
            if (!SmartRouting.isSafeStandPos(level, p, false)) continue;
            if (!level.noCollision(h, h.getBoundingBox().move(p.getX() + 0.5 - h.getX(), p.getY() - h.getY(), p.getZ() + 0.5 - h.getZ()))) continue;
            double d = p.distToCenterSqr(target);
            if (d < bestDist) {
                bestDist = d;
                best = p.immutable();
            }
        }
        if (best == null) return false;
        if (level instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.POOF, h.getX(), h.getY() + 0.6, h.getZ(), 6, 0.3, 0.3, 0.3, 0.02);
        }
        h.getNavigation().stop();
        h.teleportTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
        return true;
    }

    /** Teleports a mounted cavalryman AND his horse together (e.g. war-horn party summon / dimension change). */
    public static void teleportMounted(SettlerEntity s, ServerLevel dest, Vec3 at) {
        Horse h = mountOf(s);
        if (h == null) {
            s.teleportTo(at.x, at.y, at.z);
            return;
        }
        h.getNavigation().stop();
        if (h.level() == dest) {
            h.teleportTo(at.x, at.y, at.z);
        } else {
            s.stopRiding();
            var movedHorse = h.teleport(new TeleportTransition(dest, at, Vec3.ZERO, h.getYRot(), 0f, TeleportTransition.DO_NOTHING));
            var movedRider = s.teleport(new TeleportTransition(dest, at, Vec3.ZERO, s.getYRot(), 0f, TeleportTransition.DO_NOTHING));
            if (movedHorse instanceof Horse nh && movedRider instanceof SettlerEntity ns) {
                mount(ns, nh);
            }
        }
    }

    /** Where the horse stands (or the settler's own block position when on foot). */
    public static BlockPos feet(SettlerEntity s) {
        return s.getVehicle() != null ? s.getVehicle().blockPosition() : s.blockPosition();
    }

    /**
     * Top-priority goal on a cavalry mount that blocks vanilla wandering/panic/tempt goals while ridden.
     * Deliberately leaves {@code Flag.JUMP} free so vanilla {@code FloatGoal} keeps the horse swimming in water.
     */
    private static final class HeldGoal extends Goal {
        private final Horse horse;

        HeldGoal(Horse horse) {
            this.horse = horse;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!horse.entityTags().contains(TAG)) return false;
            if (!horse.isVehicle() || !(horse.getFirstPassenger() instanceof SettlerEntity)) {
                releaseMount(horse);
                return false;
            }
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            return canUse();
        }

        @Override
        public boolean isInterruptable() {
            return false;
        }

        @Override
        public void tick() {
            if (horse.isEating()) horse.setEating(false);
            if (horse.isStanding()) horse.clearStanding();
        }
    }

    /**
     * Live-tracking mount task: follows the horse's real-time position (even while the horse wanders),
     * saddles it if needed (or mounts immediately if already saddled), and aborts cleanly if unreachable.
     */
    public static final class MountHorseTask implements Task {
        private static final double MOUNT_REACH_SQR = 3.4 * 3.4;
        private static final int MAX_TICKS = 260;

        private final Horse horse;
        private final boolean reclaimOwnLeash;
        private int ticks;
        private int repath;

        public MountHorseTask(Horse horse) {
            this(horse, false);
        }

        public MountHorseTask(Horse horse, boolean reclaimOwnLeash) {
            this.horse = horse;
            this.reclaimOwnLeash = reclaimOwnLeash;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (s.isCavalryMounted()) return Status.DONE;
            if (!horse.isAlive() || horse.isVehicle() || horse.level() != s.level()
                    || (!reclaimOwnLeash && horse.isLeashed())) {
                return Status.FAILED;
            }
            if (!saddled(horse) && !s.has(Items.SADDLE)) {
                return Status.FAILED;
            }
            s.setStatus("mounting");
            if (s.distanceToSqr(horse) <= MOUNT_REACH_SQR) {
                s.getNavigation().stop();
                s.getLookControl().setLookAt(horse, 30f, 30f);
                if (reclaimOwnLeash) {
                    untieAndReclaimLead(s, horse);
                }
                if (saddleFromPockets(s, horse) && mount(s, horse)) {
                    return Status.DONE;
                }
                return Status.FAILED;
            }
            ticks++;
            if (ticks > MAX_TICKS) {
                return Status.FAILED;
            }
            if (--repath <= 0 || s.getNavigation().isDone()) {
                repath = 8;
                double spd = 1.0 * s.moveFactor();
                Path path = s.getNavigation().createPath(horse, 1);
                if (path != null && path.getNodeCount() > 0) {
                    s.getNavigation().moveTo(path, spd);
                } else {
                    Path approach = SmartRouting.findReachableApproach(s, horse.position(), 3);
                    if (approach != null) {
                        s.getNavigation().moveTo(approach, spd);
                    } else {
                        s.getNavigation().moveTo(horse, spd);
                    }
                }
            }
            if (ticks % 20 == 0 && s.horizontalCollision && s.onGround()) {
                BlockPos ahead = s.blockPosition().relative(s.getDirection());
                if (!s.level().getBlockState(ahead).getCollisionShape(s.level(), ahead).isEmpty()
                        && s.level().getBlockState(ahead).getCollisionShape(s.level(), ahead).max(Direction.Axis.Y) <= 1.05
                        && s.level().getBlockState(ahead.above()).getCollisionShape(s.level(), ahead.above()).isEmpty()) {
                    s.getJumpControl().jump();
                }
            }
            return Status.RUNNING;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (!s.isCavalryMounted()) {
                s.getNavigation().stop();
            }
        }
    }

    /**
     * Fetches a Lead from {@code chestPos}: if already mounted, rides to the building perimeter first,
     * dismounts outside narrow warehouse doors, collects 1 Lead on foot, and lets {@code CavalrymanJob} remount.
     */
    public static final class FetchLeadTask implements Task {
        private final BlockPos chestPos;
        private @Nullable MoveTo rideOutside;
        private @Nullable ContainerTrip trip;

        public FetchLeadTask(BlockPos chestPos) {
            this.chestPos = chestPos.immutable();
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (s.has(Items.LEAD)) return Status.DONE;
            if (s.isCavalryMounted()) {
                s.setStatus("fetching_lead");
                if (feet(s).distSqr(chestPos) <= 36) {
                    dismount(s);
                    rideOutside = null;
                } else {
                    if (rideOutside == null) rideOutside = MoveTo.block(chestPos, 4.5);
                    Status r = rideOutside.tick(s);
                    if (r == Status.RUNNING) return Status.RUNNING;
                    dismount(s);
                    rideOutside = null;
                }
            }
            if (trip == null) {
                s.setStatus("fetching_lead");
                trip = new ContainerTrip(chestPos, (who, c) ->
                        who.store(Storage.take(java.util.List.of(c), st -> st.is(Items.LEAD), 1)));
            }
            return trip.tick(s);
        }

        @Override
        public void stop(SettlerEntity s) {
            if (rideOutside != null) rideOutside.stop(s);
            if (trip != null) trip.stop(s);
        }
    }
}
