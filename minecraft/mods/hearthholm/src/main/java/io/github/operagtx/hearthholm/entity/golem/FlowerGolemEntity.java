package io.github.operagtx.hearthholm.entity.golem;

import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;

/**
 * G1: the flower golem - a small walking mound of earth with a flower crown. It belongs to its town, not to a settler:
 * strolls through the town and every now and then grows a flower on bare earth or grass, makes friends with bees (they
 * calm down near it and fly to its flowers), runs from hostile mobs and hides in a house at night. Mended with bone meal,
 * flowers or earth.
 */
public class FlowerGolemEntity extends TownGolemEntity {
    private static final Block[] FLOWERS = {Blocks.POPPY, Blocks.DANDELION, Blocks.CORNFLOWER, Blocks.ALLIUM, Blocks.AZURE_BLUET,
            Blocks.OXEYE_DAISY, Blocks.RED_TULIP, Blocks.ORANGE_TULIP, Blocks.PINK_TULIP, Blocks.WHITE_TULIP, Blocks.LILY_OF_THE_VALLEY, Blocks.BLUE_ORCHID};

    private int plantCooldown = 200;
    private @Nullable BlockPos lastFlower;

    public FlowerGolemEntity(EntityType<? extends FlowerGolemEntity> type, Level level) {
        super(type, level);
    }

    @Override public GolemKind kind() { return GolemKind.FLOWER; }
    @Override protected boolean fights() { return false; }
    @Override protected boolean hidesAtNight() { return true; }
    @Override protected boolean retreatsWhenHurt() { return true; }

    @Override
    protected void registerKindGoals() {
        goalSelector.addGoal(2, new FleeGoal());
        goalSelector.addGoal(4, new PlantGoal());
    }

    /** Ticks between two flowers: quicker with the level. */
    private int plantInterval() { return 700 - golemLevel() * 90; }

    public @Nullable BlockPos lastFlower() { return lastFlower; }

    /** A spot of bare earth or grass near the golem where a flower may grow: open sky, few flowers around, in the town. */
    private @Nullable BlockPos flowerSpot(ServerLevel level) {
        Settlement st = settlement();
        int r = 4 + golemLevel();
        for (int i = 0; i < 16; i++) {
            BlockPos p = blockPosition().offset(random.nextInt(2 * r + 1) - r, random.nextInt(5) - 2, random.nextInt(2 * r + 1) - r);
            if (st != null && !st.contains(level.dimension(), p)) continue;
            BlockState here = level.getBlockState(p), soil = level.getBlockState(p.below());
            if (!here.isAir() || !(soil.is(BlockTags.DIRT) || soil.is(Blocks.GRASS_BLOCK))) continue;
            if (soil.is(Blocks.FARMLAND) || soil.is(Blocks.DIRT_PATH) || soil.is(Blocks.ROOTED_DIRT) || soil.is(Blocks.MUD)) continue;
            if (!level.canSeeSky(p) || !level.getFluidState(p).isEmpty()) continue;
            if (!FLOWERS[0].defaultBlockState().canSurvive(level, p)) continue;
            int around = 0;
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, -1, -2), p.offset(2, 1, 2))) {
                if (level.getBlockState(q).is(BlockTags.FLOWERS)) around++;
            }
            if (around >= 3) continue;
            return p.immutable();
        }
        return null;
    }

    /** Grows a flower now at {@code p} (tests and the planting goal). */
    public boolean plantAt(ServerLevel level, BlockPos p) {
        BlockState flower = FLOWERS[random.nextInt(FLOWERS.length)].defaultBlockState();
        if (!level.getBlockState(p).isAir() || !flower.canSurvive(level, p)) return false;
        level.setBlockAndUpdate(p, flower);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, p.getX() + 0.5, p.getY() + 0.4, p.getZ() + 0.5, 8, 0.3, 0.3, 0.3, 0.02);
        level.playSound(null, p, SoundEvents.FLOWERING_AZALEA_PLACE, SoundSource.NEUTRAL, 0.8f, 1.2f);
        lastFlower = p;
        addXp(1);
        Settlement st = settlement();
        if (st != null) st.count("golem_flowers", 1);
        if (random.nextInt(3) == 0) say("kind.plant", false);
        return true;
    }

    @Override protected boolean patrolReady() { return plantCooldown > 40; }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide() || isDormant()) return;
        if (plantCooldown > 0) plantCooldown--;
        if (tickCount % 60 == 0) befriendBees((ServerLevel) level());
    }

    /** Bees near the golem calm down, and idle ones fly to the flowers it grew. */
    private void befriendBees(ServerLevel level) {
        List<Bee> bees = level.getEntitiesOfClass(Bee.class, getBoundingBox().inflate(10));
        boolean friends = false;
        for (Bee b : bees) {
            if (b.isAngry()) {
                b.stopBeingAngry();
                b.setTarget(null);
                friends = true;
            }
            if (lastFlower != null && !b.hasSavedFlowerPos() && !b.hasNectar() && level.getBlockState(lastFlower).is(BlockTags.FLOWERS)) {
                b.setSavedFlowerPos(lastFlower);
                friends = true;
            }
            if (random.nextInt(6) == 0) {
                level.sendParticles(ParticleTypes.HEART, b.getX(), b.getY() + 0.4, b.getZ(), 1, 0.1, 0.1, 0.1, 0);
                friends = true;
            }
        }
        if (friends && random.nextInt(4) == 0) say("kind.bees", false);
    }

    /** Runs from any monster within 10 blocks, quicker than it walks, until it is 14 blocks away. */
    private final class FleeGoal extends Goal {
        private @Nullable LivingEntity threat;
        private int repath;

        FleeGoal() { setFlags(EnumSet.of(Flag.MOVE)); }

        private @Nullable LivingEntity nearestFoe() {
            LivingEntity best = null;
            double bd = Double.MAX_VALUE;
            for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(10, 4, 10), TownGolemEntity::isFoe)) {
                double d = e.distanceToSqr(FlowerGolemEntity.this);
                if (d < bd && d <= 100) { bd = d; best = e; }
            }
            return best;
        }

        @Override
        public boolean canUse() {
            if (isDormant() || tickCount % 4 != 0) return false;
            threat = nearestFoe();
            return threat != null;
        }

        @Override
        public boolean canContinueToUse() {
            return !isDormant() && threat != null && threat.isAlive() && threat.distanceToSqr(FlowerGolemEntity.this) < 14 * 14;
        }

        @Override
        public void start() {
            repath = 0;
            say("kind.flee", false);
        }

        @Override
        public void tick() {
            if (threat == null) return;
            if (--repath > 0 && !getNavigation().isDone()) return;
            repath = 12;
            Vec3 away = LandRandomPos.getPosAway(FlowerGolemEntity.this, 16, 6, threat.position());
            if (away != null) getNavigation().moveTo(away.x, away.y, away.z, 1.35);
        }

        @Override
        public void stop() {
            threat = null;
            getNavigation().stop();
        }
    }

    /** Walks to a spot of earth and grows a flower there, every half minute or so while out in the day. */
    private final class PlantGoal extends Goal {
        private @Nullable BlockPos spot;
        private int walking;

        PlantGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }

        @Override
        public boolean canUse() {
            if (isDormant() || isRetreating() || plantCooldown > 0 || settlementId == null || mode() == FOLLOW || level().isDarkOutside()) return false;
            spot = flowerSpot((ServerLevel) level());
            if (spot == null) plantCooldown = 100;
            return spot != null;
        }

        @Override public boolean canContinueToUse() { return spot != null && walking < 200 && !isRetreating(); }

        @Override
        public void start() {
            walking = 0;
            getNavigation().moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0.9);
        }

        @Override
        public void tick() {
            walking++;
            if (spot == null) return;
            getLookControl().setLookAt(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
            if (distanceToSqr(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5) < 2.6 * 2.6) {
                swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT);
                plantAt((ServerLevel) level(), spot);
                spot = null;
            }
        }

        @Override
        public void stop() {
            spot = null;
            plantCooldown = plantInterval() + random.nextInt(200);
            getNavigation().stop();
        }
    }

    @Override protected @Nullable SoundEvent getAmbientSound() { return null; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.ROOTED_DIRT_BREAK; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.ROOTED_DIRT_BREAK; }
    @Override protected SoundEvent crumbleSound() { return SoundEvents.ROOTED_DIRT_BREAK; }
    @Override public float getVoicePitch() { return 1.4f; }
    @Override protected void playStepSound(BlockPos pos, BlockState state) { playSound(SoundEvents.MOSS_STEP, 0.5f, 1.2f); }
}
