package io.github.operagtx.hearthholm.entity.golem;

import io.github.operagtx.hearthholm.combat.NamedMobs;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.goals.OpenFenceGateGoal;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Dormancy;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.social.BubbleLines;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Q1: the common body of the player's stone pet and the four town golems (flower, giant, rift, wooden). A golem has a
 * character (speech lines and quotes), levels 1..5 (experience from fights and work), three orders (patrol the town,
 * follow me, stay here), never dies (it crumbles into a glowing heap that waits for repair materials) and slowly mends
 * itself out of a fight, faster near a house.
 */
public abstract class TownGolemEntity extends PathfinderMob {
    private static final EntityDataAccessor<Boolean> DATA_DORMANT = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_LEVEL = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_XP = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_CHARACTER = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_MODE = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_NAME = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Component> DATA_BUBBLE = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.COMPONENT);
    private static final EntityDataAccessor<Boolean> DATA_RETREAT = SynchedEntityData.defineId(TownGolemEntity.class, EntityDataSerializers.BOOLEAN);

    public static final int PATROL = 0, FOLLOW = 1, STAY = 2;
    public static final int MAX_LEVEL = 5;
    /** Experience needed for levels 1..5. */
    public static final int[] LEVEL_XP = {0, 40, 120, 260, 480};
    /** Followers further than this from their leader hop next to him (like a tamed wolf). */
    public static final int FOLLOW_TELEPORT = 20;
    public static final int DEFEND_RADIUS = 14;

    protected @Nullable UUID settlementId;
    /** The player who made the golem (the pet's master). */
    protected @Nullable UUID ownerPlayer;
    /** The player it follows in FOLLOW mode. */
    protected @Nullable UUID leader;
    protected @Nullable BlockPos stayPos;
    protected int attackAnim;
    private int bubbleTicks, chatCooldown = 200, sayCooldown, regenTicks, findTownTicks;
    private long lastFightTick = -10000;
    private @Nullable BlockPos shelterCache;
    private long shelterStamp = -10000;

    protected TownGolemEntity(EntityType<? extends TownGolemEntity> type, Level level) {
        super(type, level);
        getNavigation().setCanOpenDoors(true);
        setPersistenceRequired();
    }

    public abstract GolemKind kind();

    public static AttributeSupplier.Builder attributes(GolemKind k) {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, k.health)
                .add(Attributes.MOVEMENT_SPEED, k.speed)
                .add(Attributes.ATTACK_DAMAGE, Math.max(1, k.damage))
                .add(Attributes.ATTACK_KNOCKBACK, k == GolemKind.GIANT ? 1.6 : 0.6)
                .add(Attributes.KNOCKBACK_RESISTANCE, k == GolemKind.FLOWER ? 0.2 : k == GolemKind.GIANT ? 1.0 : 0.8)
                .add(Attributes.ARMOR, k.armor)
                .add(Attributes.FOLLOW_RANGE, 64)
                .add(Attributes.STEP_HEIGHT, k == GolemKind.GIANT ? 1.5 : 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(DATA_DORMANT, false);
        b.define(DATA_LEVEL, 1);
        b.define(DATA_XP, 0);
        b.define(DATA_CHARACTER, 0);
        b.define(DATA_MODE, PATROL);
        b.define(DATA_NAME, 0);
        b.define(DATA_BUBBLE, Component.empty());
        b.define(DATA_RETREAT, false);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(0, new OpenFenceGateGoal(this, true));   // wooden doors and palisade gates only (CLAUDE.md rule 4)
        goalSelector.addGoal(1, new RetreatGoal());
        registerKindGoals();
        goalSelector.addGoal(5, new FollowLeaderGoal());
        goalSelector.addGoal(6, new StayGoal());
        goalSelector.addGoal(7, new PatrolGoal());
        goalSelector.addGoal(9, new LookAtPlayerGoal(this, Player.class, 8f) {
            @Override public boolean canUse() { return !isDormant() && super.canUse(); }
        });
        goalSelector.addGoal(10, new RandomLookAroundGoal(this) {
            @Override public boolean canUse() { return !isDormant() && super.canUse(); }
        });
        if (fights()) targetSelector.addGoal(1, new DefendGoal());
    }

    /** Fighting / working goals of the kind (priorities 2..4). */
    protected abstract void registerKindGoals();

    /** True when the golem picks fights (the flower golem never does). */
    protected boolean fights() { return true; }

    // ---- binding -----------------------------------------------------------------------------------------------------

    /** A new golem: its town (null for the pet), its maker, a random character and name, level 1. */
    public void setup(@Nullable Settlement town, ServerPlayer maker) {
        settlementId = town == null ? null : town.id;
        ownerPlayer = maker.getUUID();
        entityData.set(DATA_CHARACTER, random.nextInt(GolemCharacter.values().length));
        entityData.set(DATA_NAME, random.nextInt(GolemKind.NAMES));
        if (kind() == GolemKind.PET) {
            leader = maker.getUUID();
            entityData.set(DATA_MODE, FOLLOW);
        }
        applyLevelStats();
        setHealth(getMaxHealth());
    }

    public @Nullable UUID townId() { return settlementId; }
    public @Nullable UUID ownerPlayer() { return ownerPlayer; }
    public @Nullable UUID leader() { return leader; }

    public @Nullable Settlement settlement() {
        if (settlementId == null || !(level() instanceof ServerLevel sl)) return null;
        return SettlementService.manager(sl).byId(settlementId);
    }

    /** The pet answers only its master; a town golem answers whoever may manage its town. */
    public boolean mayCommand(ServerPlayer p) {
        if (kind() == GolemKind.PET) return p.getUUID().equals(ownerPlayer);
        Settlement st = settlement();
        return st == null ? p.getUUID().equals(ownerPlayer) : SettlementService.canManage(p, st);
    }

    public @Nullable ServerPlayer leaderPlayer() {
        if (leader == null || !(level() instanceof ServerLevel sl)) return null;
        ServerPlayer p = sl.getServer().getPlayerList().getPlayer(leader);
        return p != null && p.isAlive() && !p.isSpectator() && p.level() == level() ? p : null;
    }

    // ---- orders ------------------------------------------------------------------------------------------------------

    public int mode() { return entityData.get(DATA_MODE); }

    public void order(int mode, @Nullable ServerPlayer by) {
        if (mode == PATROL && !kind().townGolem()) mode = STAY;
        entityData.set(DATA_MODE, mode);
        if (mode == FOLLOW && by != null) leader = by.getUUID();
        if (mode == STAY) stayPos = blockPosition();
        getNavigation().stop();
        say(mode == FOLLOW ? "follow" : mode == STAY ? "stay" : "patrol", true);
    }

    // ---- level & character -------------------------------------------------------------------------------------------

    public int golemLevel() { return entityData.get(DATA_LEVEL); }
    public int xp() { return entityData.get(DATA_XP); }
    public GolemCharacter character() { return GolemCharacter.values()[Math.floorMod(entityData.get(DATA_CHARACTER), GolemCharacter.values().length)]; }
    public int nameIndex() { return entityData.get(DATA_NAME); }
    public boolean isDormant() { return entityData.get(DATA_DORMANT); }
    public boolean isRetreating() { return entityData.get(DATA_RETREAT); }

    /** Experience still missing for the next level (0 at the top). */
    public int xpToNext() {
        int l = golemLevel();
        return l >= MAX_LEVEL ? 0 : Math.max(0, LEVEL_XP[l] - xp());
    }

    public void addXp(int amount) {
        if (amount <= 0 || level().isClientSide()) return;
        int xp = xp() + amount;
        entityData.set(DATA_XP, xp);
        int l = golemLevel();
        while (l < MAX_LEVEL && xp >= LEVEL_XP[l]) l++;
        if (l != golemLevel()) {
            entityData.set(DATA_LEVEL, l);
            float frac = getHealth() / getMaxHealth();
            applyLevelStats();
            setHealth(Math.max(1, getMaxHealth() * frac + 10));
            if (level() instanceof ServerLevel sl) {
                sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + getBbHeight() * 0.7, getZ(), 20, 0.5, 0.6, 0.5, 0.1);
                sl.playSound(null, blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.8f, 0.7f);
                say("levelup", true);
                tell(Component.translatable("message.hearthholm.tgolem_levelup", getName(), l).withStyle(ChatFormatting.GREEN));
            }
        }
    }

    /** Health, blow and power of the kind scaled by the level: +15% health and blow per level. */
    protected void applyLevelStats() {
        double m = 1 + 0.15 * (golemLevel() - 1);
        AttributeInstance hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(kind().health * m);
        AttributeInstance dmg = getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) dmg.setBaseValue(Math.max(1, kind().damage * m));
    }

    @Override
    public boolean killedEntity(ServerLevel level, LivingEntity victim, DamageSource source) {
        addXp(Math.max(2, (int) (victim.getMaxHealth() / 3)));
        say("victory", false);
        return super.killedEntity(level, victim, source);
    }

    @Override
    protected Component getTypeName() {
        return Component.translatable("golem.hearthholm.name." + kind().id + "." + Math.floorMod(nameIndex(), GolemKind.NAMES));
    }

    // ---- speech ------------------------------------------------------------------------------------------------------

    public Component bubble() { return entityData.get(DATA_BUBBLE); }
    public boolean hasBubble() { return !bubble().getString().isEmpty(); }

    /**
     * Says a line of its character ({@code golem.<character>.<situation>}) or, for {@code kind.<x>}, a line of its kind
     * ({@code golem.kind.<kind>.<x>}). Quiet for a while after each line unless {@code force}.
     */
    public boolean say(String situation, boolean force) {
        if (level().isClientSide() || (!force && sayCooldown > 0)) return false;
        String pool = situation.startsWith("kind.") ? "golem.kind." + kind().id + "." + situation.substring(5) : "golem." + character().id + "." + situation;
        int idx = BubbleLines.pickIndex(pool, random, -1);
        if (idx < 0) return false;
        entityData.set(DATA_BUBBLE, Component.translatable("bubble.hearthholm." + pool + "." + idx).withStyle(character().color));
        bubbleTicks = 90;
        sayCooldown = 160;
        return true;
    }

    /** A message to the town (or the pet's master). */
    protected void tell(Component msg) {
        if (!(level() instanceof ServerLevel sl)) return;
        Settlement st = settlement();
        if (st != null) {
            SettlementService.notify(sl, st, msg);
            return;
        }
        if (ownerPlayer != null) {
            ServerPlayer p = sl.getServer().getPlayerList().getPlayer(ownerPlayer);
            if (p != null) p.sendSystemMessage(msg);
        }
    }

    // ---- crumbling and repair ----------------------------------------------------------------------------------------

    /** Blows of friends never land: settlers, golems, spirits, the master and the town's managers. */
    protected boolean isFriendlyBlow(DamageSource source) {
        Entity by = source.getEntity();
        if (by == null && source.getDirectEntity() instanceof Projectile p) by = p.getOwner();
        if (by == null) return false;
        if (by instanceof SettlerEntity || by instanceof TownGolemEntity || by instanceof StoneGolemEntity || by instanceof ShardSpiritEntity) return true;
        if (by instanceof ServerPlayer sp) return sp.getUUID().equals(ownerPlayer) || sp.getUUID().equals(leader) || (settlement() != null && SettlementService.canManage(sp, settlement()));
        return false;
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurtServer(level, source, amount);
        if (isDormant() || isFriendlyBlow(source)) return false;
        lastFightTick = level.getGameTime();
        if (amount >= getHealth() - 0.5f) {
            super.hurtServer(level, source, Math.max(0, getHealth() - 1f));
            setHealth(1f);
            crumble(level);
            return true;
        }
        boolean hurt = super.hurtServer(level, source, amount);
        if (hurt && getHealth() < getMaxHealth() * 0.4f) say("hurt", false);
        return hurt;
    }

    protected void crumble(ServerLevel level) {
        entityData.set(DATA_DORMANT, true);
        entityData.set(DATA_RETREAT, false);
        setTarget(null);
        getNavigation().stop();
        ejectPassengers();
        setGlowingTag(true);   // the heap glows through walls: easy to find
        say("crumble", true);
        onCrumble(level);
        level.playSound(null, blockPosition(), crumbleSound(), SoundSource.NEUTRAL, 1.2f, 0.7f);
        level.sendParticles(ParticleTypes.POOF, getX(), getY() + 0.6, getZ(), 30, 0.5, 0.5, 0.5, 0.05);
        BlockPos p = blockPosition();
        tell(Component.translatable("message.hearthholm.tgolem_crumbled", getName(), p.getX(), p.getY(), p.getZ(),
                Component.translatable("golem.hearthholm.repair." + kind().id)).withStyle(ChatFormatting.GOLD));
    }

    protected void onCrumble(ServerLevel level) {}

    protected net.minecraft.sounds.SoundEvent crumbleSound() { return SoundEvents.DEEPSLATE_BREAK; }

    /** Adds health; a crumbled golem gets up again from half health. True when anything was mended. */
    public boolean repair(int hp) {
        if (getHealth() >= getMaxHealth() && !isDormant()) return false;
        setHealth(Math.min(getMaxHealth(), getHealth() + hp));
        if (level() instanceof ServerLevel sl) {
            sl.playSound(null, blockPosition(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.NEUTRAL, 1f, kind() == GolemKind.FLOWER ? 1.5f : 0.9f);
            sl.sendParticles(kind() == GolemKind.FLOWER ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.CRIT, getX(), getY() + 0.8, getZ(), 8, 0.4, 0.4, 0.4, 0.05);
            if (isDormant() && getHealth() >= getMaxHealth() / 2) {
                entityData.set(DATA_DORMANT, false);
                setGlowingTag(false);
                say("repaired", true);
            }
        }
        return true;
    }

    public boolean needsRepair() { return isDormant() || getHealth() < getMaxHealth() * 0.5f; }

    // ---- interaction -------------------------------------------------------------------------------------------------

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp) || !(level() instanceof ServerLevel)) return InteractionResult.SUCCESS;
        ItemStack held = player.getItemInHand(hand);
        int hp = kind().repairValue(held);
        if (hp > 0 && (isDormant() || getHealth() < getMaxHealth())) {
            if (repair(hp) && !player.getAbilities().instabuild) held.shrink(1);
            return InteractionResult.SUCCESS;
        }
        InteractionResult special = interactSpecial(sp, hand, held);
        if (special != null) return special;
        Golems.openScreen(sp, this);
        return InteractionResult.SUCCESS;
    }

    /** Kind-specific use (riding, the pet's bag); null = open the golem screen. */
    protected @Nullable InteractionResult interactSpecial(ServerPlayer player, InteractionHand hand, ItemStack held) { return null; }

    // ---- fight -------------------------------------------------------------------------------------------------------

    /** Hostile and fair game: not a named pet, not one of ours. */
    public static boolean isFoe(LivingEntity e) {
        return e instanceof Enemy && e.isAlive() && !(e instanceof TownGolemEntity) && !(e instanceof StoneGolemEntity)
                && !(e instanceof ShardSpiritEntity) && !NamedMobs.isPeaceful(e);
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        if (target instanceof Player || target instanceof SettlerEntity || target instanceof TownGolemEntity || target instanceof StoneGolemEntity
                || target instanceof io.github.operagtx.hearthholm.skills.ShepherdDogEntity || NamedMobs.isPeaceful(target)) return false;
        return super.canAttack(target);
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        LivingEntity t = target != null && (!canAttack(target) || isDormant()) ? null : target;
        if (t != null && getTarget() == null) say("fight", false);
        super.setTarget(t);
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        attackAnim = 10;
        level.broadcastEntityEvent(this, (byte) 4);
        lastFightTick = level.getGameTime();
        return super.doHurtTarget(level, target);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 4) attackAnim = 10;
        else super.handleEntityEvent(id);
    }

    public int attackAnim() { return attackAnim; }

    /** Where foes are looked for: the leader when following, otherwise the golem itself. */
    protected Entity defendAnchor() {
        if (mode() == FOLLOW) {
            ServerPlayer p = leaderPlayer();
            if (p != null && p.distanceToSqr(this) < 24 * 24) return p;
        }
        return this;
    }

    /** Low health: the golem leaves the fight for a house until it has mended (kinds that retreat). */
    protected boolean retreatsWhenHurt() { return false; }

    /** The flower golem hides indoors at night. */
    protected boolean hidesAtNight() { return false; }

    // ---- tick --------------------------------------------------------------------------------------------------------

    @Override
    public void aiStep() {
        super.aiStep();
        if (attackAnim > 0) attackAnim--;
        if (level().isClientSide()) return;
        ServerLevel sl = (ServerLevel) level();
        if (sayCooldown > 0) sayCooldown--;
        if (bubbleTicks > 0 && --bubbleTicks == 0) entityData.set(DATA_BUBBLE, Component.empty());
        if (isDormant()) {
            if (getTarget() != null) setTarget(null);
            if (tickCount % 40 == 0)   // a slow column of sparks above the heap
                sl.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 1.2, getZ(), 2, 0.05, 0.6, 0.05, 0.01);
            return;
        }
        if (settlementId == null && kind().townGolem() && --findTownTicks <= 0) {   // spawned from an egg: joins the town it stands in
            findTownTicks = 100;
            Settlement st = SettlementService.manager(sl).at(sl.dimension(), blockPosition());
            if (st != null) settlementId = st.id;
        }
        updateRetreat();
        if (mode() == FOLLOW && kind().townGolem() && leader != null && sl.getServer().getPlayerList().getPlayer(leader) == null) {
            entityData.set(DATA_MODE, PATROL);   // the leader left the game: back to the town
        }
        // mending out of a fight: slow anywhere, quick near a house
        if (getHealth() < getMaxHealth() && sl.getGameTime() - lastFightTick > 200) {
            BlockPos sh = shelter();
            boolean home = sh != null && sh.distSqr(blockPosition()) < 7 * 7;
            if (++regenTicks >= (home ? 15 : 60)) {
                regenTicks = 0;
                heal(1f);
            }
        }
        if (--chatCooldown <= 0) {
            chatCooldown = 900 + random.nextInt(900);
            if (sl.getNearestPlayer(this, 14) != null) say(random.nextInt(3) == 0 ? "quote" : random.nextBoolean() ? "idle" : "kind.idle", false);
        }
    }

    private void updateRetreat() {
        boolean r = isRetreating();
        if (retreatsWhenHurt()) {
            if (!r && getHealth() < getMaxHealth() * 0.3f) {
                r = true;
                say("kind.retreat", true);
            } else if (r && getHealth() >= getMaxHealth() * 0.75f) r = false;
        } else r = false;
        if (hidesAtNight() && level().isDarkOutside() && settlementId != null && mode() == PATROL) r = true;
        if (r != isRetreating()) entityData.set(DATA_RETREAT, r);
        if (r && getTarget() != null) setTarget(null);
    }

    @Override
    public boolean isImmobile() {
        return isDormant() || super.isImmobile() || !level().isClientSide() && Dormancy.asleep(settlementId);
    }

    // ---- places ------------------------------------------------------------------------------------------------------

    /** The nearest house or town hall of its town (cached for 10 s). */
    public @Nullable BlockPos shelter() {
        long now = level().getGameTime();
        if (now - shelterStamp < 200) return shelterCache;
        shelterStamp = now;
        shelterCache = null;
        Settlement st = settlement();
        if (st == null) return null;
        double best = Double.MAX_VALUE;
        for (BuildingRecord b : st.buildings) {
            if (!b.valid() || !(b.is(BuildingRecord.HOUSING) || b.is(BuildingRecord.HALL))) continue;
            double d = b.anchor().distSqr(blockPosition());
            if (d < best) { best = d; shelterCache = b.anchor(); }
        }
        if (shelterCache == null) shelterCache = st.center;
        return shelterCache;
    }

    /** A walkable random spot in the town (null when none found or the chunk is not loaded). */
    protected @Nullable BlockPos patrolSpot() {
        Settlement st = settlement();
        BlockPos c = st != null ? st.center : blockPosition();
        if (st != null && !st.contains(level().dimension(), blockPosition())) {   // out of town (after a trip): head home
            double dist = Math.sqrt(c.distSqr(blockPosition()));
            if (dist > 300 && level().hasChunk(c.getX() >> 4, c.getZ() >> 4)) {
                hopNear(level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c));
                return null;
            }
            Vec3 step = Vec3.atCenterOf(c).subtract(position()).multiply(1, 0, 1).normalize().scale(Math.min(dist, 28));
            int x = (int) Math.floor(getX() + step.x), z = (int) Math.floor(getZ() + step.z);
            if (!level().hasChunk(x >> 4, z >> 4)) return null;
            return new BlockPos(x, level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        }
        int r = st != null ? Math.min(st.radius() - 4, 40) : 10;
        if (r < 6) r = 6;
        for (int i = 0; i < 6; i++) {
            int x = c.getX() + random.nextInt(2 * r + 1) - r, z = c.getZ() + random.nextInt(2 * r + 1) - r;
            if ((long) (x - c.getX()) * (x - c.getX()) + (long) (z - c.getZ()) * (z - c.getZ()) > (long) r * r) continue;
            if (!level().hasChunk(x >> 4, z >> 4)) continue;
            int y = level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos p = new BlockPos(x, y, z);
            if (!level().getFluidState(p.below()).isEmpty()) continue;
            if (Math.abs(y - c.getY()) > 24) continue;
            return p;
        }
        return null;
    }

    /** Teleports next to {@code target} onto a free spot with a floor. */
    public boolean hopNear(BlockPos target) {
        for (int i = 0; i < 20; i++) {
            BlockPos p = target.offset(random.nextInt(5) - 2, random.nextInt(3) - 1, random.nextInt(5) - 2);
            BlockState floor = level().getBlockState(p.below());
            if (!floor.isFaceSturdy(level(), p.below(), Direction.UP)) continue;
            boolean free = true;
            for (int h = 0; h < Math.ceil(getBbHeight()); h++)
                if (!level().getBlockState(p.above(h)).getCollisionShape(level(), p.above(h)).isEmpty()) { free = false; break; }
            if (!free || !level().getFluidState(p).isEmpty()) continue;
            getNavigation().stop();
            teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            return true;
        }
        return false;
    }

    // ---- goals -------------------------------------------------------------------------------------------------------

    /** Hurt (or, for the flower golem, at night): off to the nearest house, fighting stops until it mends. */
    private final class RetreatGoal extends Goal {
        private int think;

        RetreatGoal() { setFlags(EnumSet.of(Flag.MOVE)); }

        @Override public boolean canUse() { return !isDormant() && isRetreating() && !isVehicle(); }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public void stop() { getNavigation().stop(); }

        @Override
        public void tick() {
            if (--think > 0) return;
            think = 20;
            BlockPos sh = shelter();
            if (sh == null) return;
            double d = sh.distSqr(blockPosition());
            double near = kind() == GolemKind.GIANT ? 5 : 1.5;
            if (d <= near * near) {
                getNavigation().stop();
                return;
            }
            if (d > 80 * 80) {
                hopNear(sh);
                return;
            }
            getNavigation().moveTo(sh.getX() + 0.5, sh.getY(), sh.getZ() + 0.5, 1.2);
        }
    }

    /** FOLLOW: keeps 3..5 blocks from its leader, hops next to him when left far behind. */
    private final class FollowLeaderGoal extends Goal {
        private int think;

        FollowLeaderGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }

        @Override public boolean canUse() { return !isDormant() && mode() == FOLLOW && !isVehicle() && leaderPlayer() != null; }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public void stop() { getNavigation().stop(); }

        @Override
        public void tick() {
            ServerPlayer p = leaderPlayer();
            if (p == null) return;
            getLookControl().setLookAt(p, 10f, getMaxHeadXRot());
            if (--think > 0) return;
            think = 10;
            double d = distanceToSqr(p);
            double keep = 3 + getBbWidth();
            if (d > FOLLOW_TELEPORT * FOLLOW_TELEPORT && !p.isPassenger() && p.onGround()) hopNear(p.blockPosition());
            else if (d > keep * keep) getNavigation().moveTo(p, d > 100 ? 1.25 : 1.0);
            else getNavigation().stop();
        }
    }

    /** STAY: holds its place (walks back after a fight). */
    private final class StayGoal extends Goal {
        StayGoal() { setFlags(EnumSet.of(Flag.MOVE)); }

        @Override public boolean canUse() { return !isDormant() && mode() == STAY && stayPos != null && stayPos.distSqr(blockPosition()) > 4; }
        @Override public boolean canContinueToUse() { return canUse() && !getNavigation().isDone(); }
        @Override public void start() { getNavigation().moveTo(stayPos.getX() + 0.5, stayPos.getY(), stayPos.getZ() + 0.5, 1.0); }
        @Override public void stop() { getNavigation().stop(); }
    }

    /** PATROL: walks between random spots of its town, lingering a little at each. */
    private final class PatrolGoal extends Goal {
        private @Nullable BlockPos spot;
        private int linger, walking;

        PatrolGoal() { setFlags(EnumSet.of(Flag.MOVE)); }

        @Override
        public boolean canUse() {
            if (isDormant() || mode() != PATROL || isVehicle() || !kind().townGolem() || settlementId == null) return false;
            if (linger > 0) { linger--; return false; }
            if (!patrolReady()) return false;
            spot = patrolSpot();
            return spot != null;
        }

        @Override public boolean canContinueToUse() { return spot != null && !getNavigation().isDone() && walking < 600 && mode() == PATROL; }

        @Override
        public void start() {
            walking = 0;
            getNavigation().moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0.8);
        }

        @Override public void tick() { walking++; }

        @Override
        public void stop() {
            linger = 60 + random.nextInt(140);
            spot = null;
            onPatrolStop();
        }
    }

    /** A kind can hold its patrol (the flower golem while it plants). */
    protected boolean patrolReady() { return true; }

    protected void onPatrolStop() {}

    /** Hostiles near the anchor (the golem, or its leader) and whoever goes for the leader or a settler. */
    private final class DefendGoal extends TargetGoal {
        private int cooldown;

        DefendGoal() { super(TownGolemEntity.this, false); }

        @Override
        public boolean canUse() {
            if (isDormant() || isRetreating() || --cooldown > 0) return false;
            cooldown = 10;
            LivingEntity t = pick();
            if (t == null) return false;
            targetMob = t;
            return true;
        }

        @Override
        public void start() {
            setTarget(targetMob);
            super.start();
        }

        private @Nullable LivingEntity pick() {
            Entity anchor = defendAnchor();
            int r = DEFEND_RADIUS;
            List<Mob> foes = level().getEntitiesOfClass(Mob.class, new AABB(anchor.blockPosition()).inflate(r, 6, r), TownGolemEntity::isFoe);
            LivingEntity best = null;
            double bd = Double.MAX_VALUE;
            for (Mob e : foes) {
                double d = e.distanceToSqr(TownGolemEntity.this);
                if (e.getTarget() != null && (e.getTarget() == anchor || e.getTarget() instanceof SettlerEntity)) d -= 1000;
                if (d < bd) { bd = d; best = e; }
            }
            return best;
        }
    }

    // ---- body --------------------------------------------------------------------------------------------------------

    @Override public boolean isPushable() { return false; }
    @Override public boolean canBreatheUnderwater() { return true; }
    @Override public boolean causeFallDamage(double fallDistance, float damageModifier, DamageSource damageSource) { return false; }
    @Override public boolean removeWhenFarAway(double distSqr) { return false; }
    @Override public boolean requiresCustomPersistence() { return true; }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.storeNullable("Settlement", UUIDUtil.CODEC, settlementId);
        out.storeNullable("OwnerPlayer", UUIDUtil.CODEC, ownerPlayer);
        out.storeNullable("Leader", UUIDUtil.CODEC, leader);
        out.storeNullable("StayPos", BlockPos.CODEC, stayPos);
        out.putBoolean("Dormant", isDormant());
        out.putInt("GolemLevel", golemLevel());
        out.putInt("GolemXp", xp());
        out.putInt("Character", entityData.get(DATA_CHARACTER));
        out.putInt("NameIdx", nameIndex());
        out.putInt("Mode", mode());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        settlementId = in.read("Settlement", UUIDUtil.CODEC).orElse(null);
        ownerPlayer = in.read("OwnerPlayer", UUIDUtil.CODEC).orElse(null);
        leader = in.read("Leader", UUIDUtil.CODEC).orElse(null);
        stayPos = in.read("StayPos", BlockPos.CODEC).orElse(null);
        entityData.set(DATA_DORMANT, in.getBooleanOr("Dormant", false));
        entityData.set(DATA_LEVEL, Math.max(1, Math.min(MAX_LEVEL, in.getIntOr("GolemLevel", 1))));
        entityData.set(DATA_XP, in.getIntOr("GolemXp", 0));
        entityData.set(DATA_CHARACTER, in.getIntOr("Character", 0));
        entityData.set(DATA_NAME, in.getIntOr("NameIdx", 0));
        entityData.set(DATA_MODE, in.getIntOr("Mode", kind() == GolemKind.PET ? FOLLOW : PATROL));
    }

    /** Debug/test: puts the golem straight at a level (experience set to that level's threshold). */
    public void forceLevel(int lvl) {
        lvl = Math.max(1, Math.min(MAX_LEVEL, lvl));
        entityData.set(DATA_LEVEL, lvl);
        entityData.set(DATA_XP, LEVEL_XP[lvl - 1]);
        applyLevelStats();
        setHealth(getMaxHealth());
    }

    protected Vec3 eyeFront(double forward, double up) {
        Vec3 look = Vec3.directionFromRotation(0, getYRot());
        return position().add(look.scale(forward)).add(0, up, 0);
    }
}
