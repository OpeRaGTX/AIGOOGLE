package io.github.operagtx.hearthholm.entity;

import io.github.operagtx.hearthholm.skills.PerkHooks;
import io.github.operagtx.hearthholm.skills.Perks;
import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Trait;
import io.github.operagtx.hearthholm.entity.ai.SettlerBrain;
import io.github.operagtx.hearthholm.entity.ai.goals.*;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import io.github.operagtx.hearthholm.crafting.Workshop;

import java.util.*;
import java.util.function.Predicate;

/**
 * A hired settler. Holds its needs and inventory; all decisions are made by {@link SettlerBrain}
 * (activities: leave, arrive, sleep, eat, work, idle) running inside one vanilla goal, while
 * vanilla goals handle swimming, doors, fleeing and combat.
 */
public class SettlerEntity extends PathfinderMob {
    private static final EntityDataAccessor<Integer> DATA_LOOK = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> DATA_PROFESSION = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_NAME = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Component> DATA_STATUS = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.COMPONENT);
    private static final EntityDataAccessor<Component> DATA_BUBBLE = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.COMPONENT);
    /** 0 = no personal request, 1 = golden "!" (active request), 2 = green "✔" (block request ready to turn in). */
    private static final EntityDataAccessor<Integer> DATA_REQUEST_BADGE = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.INT);
    /** Mentorship badge: 0 = none, 1 = apprentice (2x XP near master), 2 = Lv5+ master mentoring a novice. */
    private static final EntityDataAccessor<Integer> DATA_MENTOR_STATE = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.INT);
    /** True when a shooter reaches Archer Stealth level (ignored by hostiles, 50% translucent to players). */
    private static final EntityDataAccessor<Boolean> DATA_STEALTH = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.BOOLEAN);
    /** Wave N8: life stage synced to client (0 = child, 1 = adult, 2 = elder). */
    private static final EntityDataAccessor<Byte> DATA_STAGE = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.BYTE);
    /** Wave C1: warm winter clothing bitmask synced to client (bit 1 = coat, bit 2 = hat). */
    private static final EntityDataAccessor<Byte> DATA_WARM_CLOTHING = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.BYTE);
    /** Wave VIS1: work pose at a workshop station, 0 = none, else {@code Workshop.ordinal() + 1} (client animation only, not saved). */
    private static final EntityDataAccessor<Byte> DATA_WORK_POSE = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_GESTURE = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.BYTE);   // VIS5
    private static final EntityDataAccessor<net.minecraft.world.item.ItemStack> DATA_CARRY = SynchedEntityData.defineId(SettlerEntity.class, EntityDataSerializers.ITEM_STACK);   // VIS7
    private int gestureLeft;
    private static final Codec<Map<String, Integer>> AFFINITY_CODEC = Codec.unboundedMap(Codec.STRING, Codec.INT);
    private static final Codec<Map<String, Integer>> XP_CODEC = Codec.unboundedMap(Codec.STRING, Codec.INT);
    public static final int[] LEVEL_XP = io.github.operagtx.hearthholm.core.Balance.LEVEL_XP;   // wave I1: one curve for all professions, tunable
    public static final float MAX_FOOD = 20f;

    private SettlerProfile profile = SettlerProfile.DEFAULT;
    private @Nullable UUID settlementId;
    private SimpleContainer inventory = new SimpleContainer(18);
    private float food = MAX_FOOD;
    private float mood = 10f;
    private int unhappyTicks;
    private boolean warnedUnhappy;
    private boolean sleptLastNight = true;
    private boolean leaving;
    private boolean arrived = true;
    private long lastHurt = -100000;
    /** Timed mood entries ("Saw the festival +12"), saved. */
    private final List<Thought> thoughts = new ArrayList<>();
    private boolean moodDirty;
    /** Affinity towards other settlers (uuid string to -100..100), saved. */
    private final Map<String, Integer> affinity = new HashMap<>();
    private int bubbleTicks, sayCooldown = 200;
    private long greetedUntil, lastChatDay = -1, festivalSeen = -1;
    private final Map<String, Integer> lastBubble = new HashMap<>();
    private @Nullable UUID chatPartner;
    private boolean chatInitiator;
    private long chatDeadline;
    public final PerkHooks skillState = new PerkHooks();
    public final java.util.Set<String> perks = new java.util.HashSet<>();

    private final Map<String, Integer> xp = new HashMap<>();
    private List<MoodEntry> moodEntries = List.of();
    private final SettlerBrain brain;
    /** The player whose war-horn party this settler belongs to (saved); null at home. */
    private @Nullable UUID partyOwner;
    private long nextTaunt;
    private boolean retreating;
    /**
     * Wave I2/J1: duty shift of a fighter, saved. 0 = post default (follows the shift of the post; the old saved value, so old
     * saves behave as before), 1 day, 2 night, 3 = always (explicit, overrides the post).
     */
    public static final int SHIFT_POST = 0, SHIFT_DAY = 1, SHIFT_NIGHT = 2, SHIFT_ALWAYS = 3;
    private final SettlerSchedule schedule = new SettlerSchedule();   // wave S1: the shift setting, the post shift and the unload bookkeeping
    private @Nullable net.minecraft.server.level.ServerPlayer questPlayerTarget;
    private @Nullable String questApproachingId;
    private @Nullable io.github.operagtx.hearthholm.social.PersonalRequest personalRequest;
    private long nextPersonalRequestTick;
    private long mentorStateUntil;
    private @Nullable UUID mentorPartnerId;
    private Component mentorPartnerName = Component.empty();
    private @Nullable BlockPos memorialVisitPos;
    private Component memorialVisitHeroName = Component.empty();
    private boolean memorialVisitDefender;
    private long memorialVisitDeadline;
    private @Nullable UUID tetheredHorseId;
    private @Nullable BlockPos tetheredFencePos;
    private io.github.operagtx.hearthholm.social.FamilyData family = io.github.operagtx.hearthholm.social.FamilyData.EMPTY;
    /** Wave N7.5: pending family fix-ups are applied once on the first server tick after load / restore. */
    private boolean familyChecked;
    /** Wave N7.5: winter flag refreshed once a second instead of recomputing the calendar every tick. */
    private boolean winterCached;
    private int winterCachedTick = -100;
    /** Wave C1: remaining winter-day durability of warm coat and wool hat (0 = none). */
    private int warmCoatDur, woolHatDur;
    /** Wave P1: game time until which this fighter's weapon is sharpened (+damage modifier). */
    private long sharpenedUntil;

    public SettlerEntity(EntityType<? extends SettlerEntity> type, Level level) {
        super(type, level);
        this.brain = new SettlerBrain(this);
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
        }
        setPathfindingMalus(PathType.DOOR_WOOD_CLOSED, 0.0f);
        setPathfindingMalus(PathType.WALKABLE_DOOR, 0.0f);
        setCanPickUpLoot(false);
    }

    /** Wave NAV1: road-preferring A* and crowd avoidance (see {@link io.github.operagtx.hearthholm.entity.ai.navigation.SettlerPathNavigation}). */
    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new io.github.operagtx.hearthholm.entity.ai.navigation.SettlerPathNavigation(this, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.MOVEMENT_SPEED, 0.5)
                .add(Attributes.ATTACK_DAMAGE, 1.5)
                .add(Attributes.ATTACK_SPEED, 4.0)
                .add(Attributes.STEP_HEIGHT, 1.0)
                .add(Attributes.FOLLOW_RANGE, 64);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new io.github.operagtx.hearthholm.entity.ai.goals.OpenFenceGateGoal(this, true));
        goalSelector.addGoal(1, new SettlerRetreatGoal(this));
        goalSelector.addGoal(1, new io.github.operagtx.hearthholm.entity.ai.goals.MinerEscapeGoal(this));   // wave N3
        goalSelector.addGoal(2, new SettlerFleeGoal(this));
        goalSelector.addGoal(2, new SettlerRangedGoal(this));
        goalSelector.addGoal(2, new io.github.operagtx.hearthholm.combat.CavalryChargeGoal(this));   // wave L1
        goalSelector.addGoal(2, new SettlerMeleeGoal(this));
        goalSelector.addGoal(5, new SettlerBrainGoal(this));
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 6f));
        goalSelector.addGoal(9, new RandomLookAroundGoal(this));
        targetSelector.addGoal(0, new io.github.operagtx.hearthholm.town.tournament.TournamentTargetGoal(this));   // TRN1
        targetSelector.addGoal(0, new PartyTargetGoal(this));
        targetSelector.addGoal(1, new SettlerDefendGoal(this));
        targetSelector.addGoal(1, new io.github.operagtx.hearthholm.entity.ai.goals.WarTargetGoal(this));   // WAR3
        targetSelector.addGoal(2, new SettlerTargetGoal(this));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_LOOK, 0);
        builder.define(DATA_NAME, 0);
        builder.define(DATA_PROFESSION, Professions.UNEMPLOYED_ID.toString());
        builder.define(DATA_STATUS, Component.empty());
        builder.define(DATA_BUBBLE, Component.empty());
        builder.define(DATA_REQUEST_BADGE, 0);
        builder.define(DATA_MENTOR_STATE, 0);
        builder.define(DATA_STEALTH, false);
        builder.define(DATA_STAGE, (byte) io.github.operagtx.hearthholm.social.FamilyData.STAGE_ADULT);
        builder.define(DATA_WARM_CLOTHING, (byte) 0);
        builder.define(DATA_WORK_POSE, (byte) 0);
        builder.define(DATA_GESTURE, (byte) 0);
        builder.define(DATA_CARRY, net.minecraft.world.item.ItemStack.EMPTY);
    }

    // ---- identity -------------------------------------------------------------------------

    public void setup(SettlerProfile profile, UUID settlementId) {
        this.profile = profile;
        this.settlementId = settlementId;
        this.townSleptSeen = io.github.operagtx.hearthholm.settlement.Dormancy.sleptDays(settlement());
        this.arrived = false;
        if (level() instanceof ServerLevel sl && family.bornDay() < 0) {
            this.family = io.github.operagtx.hearthholm.social.FamilyData.adult(SettlementService.day(sl));
            entityData.set(DATA_STAGE, (byte) this.family.stage());
        }
        entityData.set(DATA_LOOK, profile.appearance());
        entityData.set(DATA_NAME, profile.nameIndex() | (profile.female() ? 1 << 16 : 0));
        refreshCombatStats();
        setHealth(getMaxHealth());
        refreshName();
    }

    public io.github.operagtx.hearthholm.social.FamilyData family() { return family; }

    public int warmCoatDur() { return warmCoatDur; }
    public int woolHatDur() { return woolHatDur; }
    public boolean hasWarmCoat() { return warmCoatDur > 0; }
    public boolean hasWoolHat() { return woolHatDur > 0; }
    public boolean isWarmlyDressed() { return warmCoatDur > 0 && woolHatDur > 0; }
    /** Wave VIS1: the workshop this settler is crafting at (its arms animate), or null. */
    public @Nullable Workshop workPose() {
        int v = entityData.get(DATA_WORK_POSE);
        var all = Workshop.values();
        return v <= 0 || v > all.length ? null : all[v - 1];
    }

    public void setWorkPose(@Nullable Workshop kind) {
        byte v = (byte) (kind == null ? 0 : kind.ordinal() + 1);
        if (entityData.get(DATA_WORK_POSE) != v) entityData.set(DATA_WORK_POSE, v);
    }

    /** Wave VIS5: body language going with the current speech bubble. */
    public Gestures gesture() { return Gestures.byId(entityData.get(DATA_GESTURE)); }

    public void setGesture(Gestures g, int ticks) {
        byte v = (byte) g.ordinal();
        if (entityData.get(DATA_GESTURE) != v) entityData.set(DATA_GESTURE, v);
        gestureLeft = g == Gestures.NONE ? 0 : ticks;
    }

    /** Wave VIS7: the load carried in both arms while walking (EMPTY: none). Synced, not saved. */
    public net.minecraft.world.item.ItemStack carried() { return entityData.get(DATA_CARRY); }

    private int carryGrace;
    private double carryLastX = Double.NaN, carryLastZ;

    /** Server, every 10 ticks: shows the main goods item while the settler walks with a full bag. */
    private void updateCarry() {
        double moved = Double.isNaN(carryLastX) ? 0 : (getX() - carryLastX) * (getX() - carryLastX) + (getZ() - carryLastZ) * (getZ() - carryLastZ);
        carryLastX = getX();
        carryLastZ = getZ();
        boolean walking = (!isNoAi() && !getNavigation().isDone()) || moved > 0.09;   // a path to follow, or 0.3+ blocks in 10 ticks
        net.minecraft.world.item.ItemStack want = walking && getTarget() == null && !isPassenger() && !isChild()
                && !isSleeping() && workPose() == null && !isStealthed() ? CarryLoad.pick(this) : net.minecraft.world.item.ItemStack.EMPTY;
        net.minecraft.world.item.ItemStack cur = entityData.get(DATA_CARRY);
        if (want.isEmpty() && !cur.isEmpty() && carryGrace > 0 && getTarget() == null) {
            carryGrace -= 10;
            return;
        }
        if (!want.isEmpty()) carryGrace = CarryLoad.GRACE_TICKS;
        if (cur.isEmpty() != want.isEmpty() || !net.minecraft.world.item.ItemStack.isSameItem(cur, want)) entityData.set(DATA_CARRY, want);
    }

    public int warmClothingMask() { return entityData.get(DATA_WARM_CLOTHING) & 0xFF; }

    /** Wave B2: stage costume (1..7, 0 = none) in bits 2-4 of the synced clothing byte; not saved, a show puts it on and takes it off. */
    public int costume() { return (entityData.get(DATA_WARM_CLOTHING) >> 2) & 7; }

    public void setCostume(int costume) {
        int bits = entityData.get(DATA_WARM_CLOTHING) & 3;
        entityData.set(DATA_WARM_CLOTHING, (byte) (bits | ((costume & 7) << 2)));
    }
    public long sharpenedUntil() { return sharpenedUntil; }

    public void setSharpenedUntil(long untilTick) {
        this.sharpenedUntil = Math.max(0L, untilTick);
        io.github.operagtx.hearthholm.entity.ai.spare.SharpenWeapons.syncModifier(this);
    }

    public void setWarmClothing(int coatDur, int hatDur) {
        this.warmCoatDur = Math.max(0, coatDur);
        this.woolHatDur = Math.max(0, hatDur);
        int mask = (this.warmCoatDur > 0 ? 1 : 0) | (this.woolHatDur > 0 ? 2 : 0);
        entityData.set(DATA_WARM_CLOTHING, (byte) (mask | (costume() << 2)));   // wave B2: keep a stage costume on
        syncRecord();
    }

    public void setFamily(io.github.operagtx.hearthholm.social.FamilyData f) {
        this.family = f == null ? io.github.operagtx.hearthholm.social.FamilyData.EMPTY : f;
        entityData.set(DATA_STAGE, (byte) this.family.stage());
        refreshCombatStats();
        refreshName();
        syncRecord();
    }

    public int stage() {
        return level().isClientSide() ? entityData.get(DATA_STAGE) : family.stage();
    }

    public boolean isChild() { return stage() == io.github.operagtx.hearthholm.social.FamilyData.STAGE_CHILD; }
    public boolean isAdult() { return stage() == io.github.operagtx.hearthholm.social.FamilyData.STAGE_ADULT; }
    public boolean isElder() { return stage() == io.github.operagtx.hearthholm.social.FamilyData.STAGE_ELDER; }
    public boolean isRetired() { return !level().isClientSide() && family.retired(); }

    public void applyElderAppearance() {
        Appearance ap = profile.look();
        if (!ap.elder()) {
            Appearance aged = new Appearance(ap.skin(), ap.hairStyle(), ap.hairColor(), ap.eyes(),
                    ap.beard(), ap.shirt(), ap.pants(), ap.female(), ap.outfit(), ap.headwear(), true);
            int packed = aged.pack();
            this.profile = new SettlerProfile(profile.nameIndex(), profile.female(), packed,
                    profile.stats(), profile.traits(), profile.legendary(), profile.title());
            entityData.set(DATA_LOOK, packed);
            syncRecord();
        }
    }

    public SettlerProfile profile() { return profile; }
    public int lookBits() { return entityData.get(DATA_LOOK); }
    public @Nullable UUID settlementId() { return settlementId; }
    public SimpleContainer inventory() { return inventory; }
    public SettlerBrain brain() { return brain; }
    public float food() { return food; }
    public void setFood(float v) { food = Mth.clamp(v, 0f, MAX_FOOD); }
    public float mood() { return mood; }
    public List<MoodEntry> moodEntries() { return moodEntries; }
    public boolean isLeaving() { return leaving; }
    public boolean hasArrived() { return arrived; }
    public void markArrived() { arrived = true; }

    /** Sleeping towns: how many slept days of its town this settler's family days already account for. */
    private int townSleptSeen;
    public int townSleptSeen() { return townSleptSeen; }
    public void setTownSleptSeen(int v) { townSleptSeen = v; }

    /** Wave G2: attaches a freed fort prisoner to a settlement so it walks there via ArriveActivity. */
    public void assignSettlement(@Nullable UUID settlementId) {
        this.settlementId = settlementId;
        this.townSleptSeen = io.github.operagtx.hearthholm.settlement.Dormancy.sleptDays(settlement());
        this.arrived = false;
        this.food = MAX_FOOD;
        this.mood = 0f;
        this.unhappyTicks = 0;
        syncRecord();
    }

    /** Wave T3: moves this restored resident to a new town without resetting needs or identity. */
    public void transferSettlement(UUID settlementId) {
        this.settlementId = settlementId;
        this.townSleptSeen = io.github.operagtx.hearthholm.settlement.Dormancy.sleptDays(settlement());
        this.arrived = true;
        this.leaving = false;
        this.partyOwner = null;
        this.unhappyTicks = 0;
        this.warnedUnhappy = false;
    }
    public boolean sleptLastNight() { return sleptLastNight; }
    public boolean hadTastyMeal() { return hasThought("tasty_meal"); }
    public void setSleptLastNight(boolean v) { sleptLastNight = v; }

    // ---- thoughts, bubbles, relationships ---------------------------------------------------

    public List<Thought> thoughts() { return thoughts; }

    public boolean hasThought(String id) {
        long now = level().getGameTime();
        for (Thought t : thoughts) if (t.id().equals(id) && t.expiry() > now) return true;
        return false;
    }

    /** Adds or refreshes a thought; it fades after {@code duration} ticks. */
    public void addThought(String id, int value, long duration) {
        putThought(id, value, duration);
        moodDirty = true;
    }

    public void removeThought(String id) {
        if (thoughts.removeIf(t -> t.id().equals(id))) {
            moodDirty = true;
        }
    }

    private void putThought(String id, int value, long duration) {
        thoughts.removeIf(t -> t.id().equals(id));
        thoughts.add(new Thought(id, value, level().getGameTime() + duration));
    }

    public Component bubble() { return entityData.get(DATA_BUBBLE); }
    public boolean hasBubble() { return !bubble().getString().isEmpty(); }

    public void showBubble(Component line, int ticks) {
        entityData.set(DATA_BUBBLE, line);
        bubbleTicks = ticks;
    }

    public void approachPlayerForQuest(net.minecraft.server.level.ServerPlayer player, String questId) {
        this.questPlayerTarget = player;
        this.questApproachingId = questId;
        this.showBubble(Component.literal("..."), 6000);
        this.brain.pause();
    }

    public @Nullable net.minecraft.server.level.ServerPlayer questPlayerTarget() { return questPlayerTarget; }
    public @Nullable String questApproachingId() { return questApproachingId; }
    public void clearQuestApproach() {
        this.questPlayerTarget = null;
        this.questApproachingId = null;
    }

    // ---- personal requests ("!") ------------------------------------------------------------

    public @Nullable io.github.operagtx.hearthholm.social.PersonalRequest personalRequest() { return personalRequest; }
    public boolean hasPersonalRequest() { return personalRequest != null; }
    public int requestBadge() { return entityData.get(DATA_REQUEST_BADGE); }
    public void setRequestBadge(int badge) { entityData.set(DATA_REQUEST_BADGE, badge); }
    public void setCosmeticProfession(Identifier id) {
        entityData.set(DATA_PROFESSION, id.toString());
        refreshName();
    }
    public long nextPersonalRequestTick() { return nextPersonalRequestTick; }

    public void setPersonalRequest(@Nullable io.github.operagtx.hearthholm.social.PersonalRequest req) {
        this.personalRequest = req;
        entityData.set(DATA_REQUEST_BADGE, req == null ? 0 : (req.isReady() ? 2 : 1));
        syncRecord();
    }

    public void clearPersonalRequest(long cooldownUntil) {
        this.personalRequest = null;
        if (cooldownUntil > this.nextPersonalRequestTick) this.nextPersonalRequestTick = cooldownUntil;
        entityData.set(DATA_REQUEST_BADGE, 0);
        syncRecord();
    }

    // ---- mentorship & fallen comrades morale ------------------------------------------------

    public int mentorState() { return entityData.get(DATA_MENTOR_STATE); }
    public boolean isBeingMentored() { return mentorState() == 1; }
    public boolean isMentoring() { return mentorState() == 2; }
    public long mentorStateUntil() { return mentorStateUntil; }
    public Component mentorPartnerName() { return mentorPartnerName; }

    public void setMentorship(int state, @Nullable UUID partnerId, Component partnerName, long until) {
        entityData.set(DATA_MENTOR_STATE, state);
        this.mentorPartnerId = partnerId;
        this.mentorPartnerName = partnerName == null ? Component.empty() : partnerName;
        this.mentorStateUntil = until;
    }

    public void clearMentorship() {
        entityData.set(DATA_MENTOR_STATE, 0);
        this.mentorPartnerId = null;
        this.mentorPartnerName = Component.empty();
        this.mentorStateUntil = 0;
    }

    /** Combatants gain "For Fallen Comrades" morale while a defender's Memorial Stone stands in the village. */
    public boolean hasFallenComradesMorale() {
        if (!isCombatant()) return false;
        Settlement s = settlement();
        return s != null && s.hasHeroMemorial();
    }

    public boolean hasMemorialVisit() { return memorialVisitPos != null; }
    public @Nullable BlockPos memorialVisitPos() { return memorialVisitPos; }
    public Component memorialVisitHeroName() { return memorialVisitHeroName; }
    public boolean memorialVisitDefender() { return memorialVisitDefender; }
    public long memorialVisitDeadline() { return memorialVisitDeadline; }

    public void beginMemorialVisit(BlockPos stonePos, Component heroName, boolean defender, long deadline) {
        this.memorialVisitPos = stonePos;
        this.memorialVisitHeroName = heroName == null ? Component.empty() : heroName;
        this.memorialVisitDefender = defender;
        this.memorialVisitDeadline = deadline;
        brain.pause();
    }

    public void endMemorialVisit() {
        this.memorialVisitPos = null;
        this.memorialVisitHeroName = Component.empty();
        this.memorialVisitDefender = false;
        this.memorialVisitDeadline = 0L;
    }

    public @Nullable UUID tetheredHorseId() { return tetheredHorseId; }
    public @Nullable BlockPos tetheredFencePos() { return tetheredFencePos; }

    public void setTetheredHorse(@Nullable UUID horseId, @Nullable BlockPos fencePos) {
        this.tetheredHorseId = horseId;
        this.tetheredFencePos = fencePos;
    }

    public void clearTetheredHorse() {
        this.tetheredHorseId = null;
        this.tetheredFencePos = null;
    }

    public boolean isArcherStealthed() {
        return Professions.isShooter(professionId()) && effectiveLevel(professionId()) >= io.github.operagtx.hearthholm.core.Balance.ARCHER_STEALTH_LEVEL;
    }

    public boolean isStealthed() {
        return entityData.get(DATA_STEALTH);
    }

    public boolean hasImmediateThreat(double radius) {
        return !level().getEntitiesOfClass(Mob.class, getBoundingBox().inflate(radius, 4, radius),
                m -> m instanceof net.minecraft.world.entity.monster.Enemy && m.isAlive()).isEmpty();
    }

    /**
     * Grants the permanent "Devoted" trait, +1 to a fitting stat, bonus XP, and a warm mood thought
     * after the player fulfills this settler's personal request.
     */
    public void applyPersonalRequestReward(io.github.operagtx.hearthholm.core.Stat statToBoost, int bonusXp) {
        List<Integer> updated = new ArrayList<>();
        for (io.github.operagtx.hearthholm.core.Stat st : io.github.operagtx.hearthholm.core.Stat.values()) {
            int val = profile.stat(st);
            if (st == statToBoost) val = Math.min(10, val + 1);
            updated.add(val);
        }
        this.profile = profile.withStats(updated).withTrait(io.github.operagtx.hearthholm.core.Traits.DEVOTED_ID);
        if (bonusXp > 0) addXp(bonusXp);
        refreshCombatStats();
        refreshName();
        addThought("personal_helped", io.github.operagtx.hearthholm.core.Balance.MOOD_PERSONAL_HELPED, 48000);
        updateMood(true);
        syncRecord();
        SettlementService.markDirty(this);
    }

    public int sayCooldown() { return sayCooldown; }
    public void setSayCooldown(int v) { sayCooldown = v; }
    public long greetedUntil() { return greetedUntil; }
    public void setGreetedUntil(long v) { greetedUntil = v; }
    public long festivalSeen() { return festivalSeen; }
    public void setFestivalSeen(long v) { festivalSeen = v; }
    public int lastBubbleIndex(String situation) { return lastBubble.getOrDefault(situation, -1); }
    public void rememberBubble(String situation, int idx) { lastBubble.put(situation, idx); }

    /** Says a line right now (ignores the cooldown, not the nearby-bubble limit unless {@code cap} is 99). */
    public boolean say(String situation) {
        return Social.say(this, situation, 4);
    }

    public Map<String, Integer> affinityMap() { return affinity; }

    public int affinity(UUID other) { return affinity.getOrDefault(other.toString(), 0); }

    public void addAffinity(UUID other, int delta) {
        affinity.merge(other.toString(), delta, (a, b) -> Mth.clamp(a + b, -100, 100));
        affinity.computeIfPresent(other.toString(), (k, v) -> Mth.clamp(v, -100, 100));
    }

    /** Closest friend (affinity &gt; 0) or rival (affinity &lt; 0); null when there is none (or they left). */
    public @Nullable Map.Entry<UUID, Integer> bestRelation(boolean friend) {
        Settlement s = settlement();
        Map.Entry<UUID, Integer> best = null;
        for (Map.Entry<String, Integer> e : affinity.entrySet()) {
            int v = e.getValue();
            if (friend ? v <= 0 : v >= 0) continue;
            UUID id;
            try { id = UUID.fromString(e.getKey()); } catch (IllegalArgumentException ex) { continue; }
            if (s != null && s.resident(id) == null) continue;
            if (best == null || (friend ? v > best.getValue() : v < best.getValue())) best = Map.entry(id, v);
        }
        return best;
    }

    public boolean canChat(long day) {
        return hasArrived() && !isLeaving() && !isSleeping() && chatPartner == null && lastChatDay != day
                && getTarget() == null && !isCombatant() && brain.currentActivity().matches("WorkActivity|IdleActivity|none");
    }

    public void beginChat(UUID partner, boolean initiator, long deadline, long day) {
        chatPartner = partner;
        chatInitiator = initiator;
        chatDeadline = deadline;
        lastChatDay = day;
        brain.pause();
    }

    public void endChat() { chatPartner = null; }
    public @Nullable UUID chatPartnerId() { return chatPartner; }
    public boolean isChatInitiator() { return chatInitiator; }
    public long chatDeadline() { return chatDeadline; }

    public @Nullable SettlerEntity partner() {
        if (chatPartner == null || !(level() instanceof ServerLevel sl)) return null;
        return sl.getEntity(chatPartner) instanceof SettlerEntity p && p.isAlive() && getUUID().equals(p.chatPartner) ? p : null;
    }

    public Identifier professionId() {
        Identifier id = Identifier.tryParse(entityData.get(DATA_PROFESSION));
        return id == null ? Professions.UNEMPLOYED_ID : id;
    }

    public Profession profession() {
        return Professions.get(professionId());
    }

    public void setProfession(Profession p) {
        if ((isChild() || isRetired()) && p != Professions.UNEMPLOYED) return;
        if (p.id().equals(professionId())) return;
        if (isMiner()) {   // wave N3: no fight penalty, no chunk ticket left behind
            io.github.operagtx.hearthholm.combat.MinerDefence.reset(this);
            io.github.operagtx.hearthholm.entity.ai.jobs.MinerTickets.release(this);
        }
        brain.onProfessionChanged();
        if (!level().isClientSide()) io.github.operagtx.hearthholm.perf.Reservations.releaseAll(this);   // PERF2
        entityData.set(DATA_PROFESSION, p.id().toString());
        if (personalRequest != null) {
            var spec = io.github.operagtx.hearthholm.social.PersonalRequestCatalog.byId(personalRequest.id());
            if (spec == null || !spec.matchesProfession(p.id())) {
                clearPersonalRequest(0);
            }
        }
        refreshCombatStats();
        refreshName();
        syncRecord();
    }

    public boolean isCombatant() {
        return profession().isCombat();
    }

    // ---- wave N3: the miner defends himself (weaker than a fighter) ----------------------------

    private final io.github.operagtx.hearthholm.combat.MinerDefence.State minerState = new io.github.operagtx.hearthholm.combat.MinerDefence.State();

    public io.github.operagtx.hearthholm.combat.MinerDefence.State minerState() { return minerState; }
    public boolean isMiner() { return profession() == Professions.MINER; }
    public boolean minerFighting() { return minerState.mode() == io.github.operagtx.hearthholm.combat.MinerDefence.Mode.FIGHT && isMiner(); }
    public boolean minerFleeing() { return minerState.mode() == io.github.operagtx.hearthholm.combat.MinerDefence.Mode.FLEE && isMiner(); }
    /** Whether the melee goal may swing for this settler: fighters always, a miner while his defence says "fight". */
    public boolean fightsInMelee() { return isCombatant() || minerFighting(); }

    // ---- wave D: party, combat strength, healing, shield, taunt ----------------------------------

    public @Nullable UUID partyOwner() { return partyOwner; }
    /** Away from town duties: following a war-horn leader or (wave WAR2) marching on a raid campaign. */
    public boolean inParty() { return partyOwner != null || campaignId != null; }

    /** Wave WAR2: the raid campaign this soldier marches in, or null. */
    private @Nullable UUID campaignId;
    public @Nullable UUID campaignId() { return campaignId; }
    public boolean onCampaign() { return campaignId != null; }

    public void joinCampaign(@Nullable UUID id) {
        campaignId = id;
        brain.pause();
        getNavigation().stop();
        if (isSleeping()) stopSleeping();
        setTarget(null);
        syncRecord();
    }

    public void joinParty(UUID owner) {
        if (isChild() || isRetired()) return;
        partyOwner = owner;
        io.github.operagtx.hearthholm.party.Party.markOwner(owner);
        io.github.operagtx.hearthholm.party.Party.remember(this);
        brain.pause();
        getNavigation().stop();
        if (isSleeping()) stopSleeping();
        setTarget(null);
        setStatus("party_with");
        syncRecord();
    }

    public void leaveParty() {
        if (partyOwner == null) return;
        partyOwner = null;
        brain.pause();
        getNavigation().stop();
        setTarget(null);
    }

    public boolean isRetreating() { return retreating; }
    public void setRetreating(boolean v) { retreating = v; }

    public boolean isKnight() { return professionId().equals(Professions.KNIGHT_ID); }

    public boolean isBuildingPlayerProject() { return brain.job().isBuildingPlayerProject(); }

    /** Wave L1: an archer holding a bow, or a crossbowman holding a crossbow. */
    public boolean shootsWithHeld() {
        Identifier p = professionId();
        return (p.equals(Professions.ARCHER.id()) && getMainHandItem().is(Items.BOW)) || (p.equals(Professions.CROSSBOWMAN_ID) && getMainHandItem().is(Items.CROSSBOW));
    }

    /** A settler fighting with a bow and with arrows left shoots instead of swinging. */
    public boolean isRanged() {
        return shootsWithHeld() && has(Items.ARROW);
    }

    /** An archer with a bow in hand and no arrows left. */
    public boolean needsArrows() {
        return shootsWithHeld() && !has(Items.ARROW);
    }

    /**
     * Wave I2: combat settlers move at the speed of a player: walking 4.3 b/s, chasing a target (or retreating) 5.6 b/s,
     * whatever speed factor the task asked for (traits do not change it). Mobs accelerate with speed squared, hence the square roots.
     */
    @Override
    public void setSpeed(float v) {
        if (v > 0.0001f && isCombatant()) {
            LivingEntity t = getTarget();
            boolean sprint = retreating || (t != null && t.isAlive());
            float walk = (float) Math.sqrt((double) io.github.operagtx.hearthholm.core.Balance.COMBAT_WALK_BPS_X10 / io.github.operagtx.hearthholm.core.Balance.COMBAT_SPRINT_BPS_X10);
            v = (float) getAttributeValue(Attributes.MOVEMENT_SPEED) * (sprint ? 1f : walk);
        } else if (v > 0.0001f) {
            // Peaceful settlers: speed 0.5 x a factor of 1.0-1.35 (fleeing, hurrying) gave 11-20 b/s, twice a sprinting player. Cap at a player's sprint.
            float cap = (float) Math.sqrt(io.github.operagtx.hearthholm.core.Balance.COMBAT_SPRINT_BPS_X10 / 10.0 / io.github.operagtx.hearthholm.core.Balance.COMBAT_BPS_PER_ATTR_SQ);
            v = Math.min(v, isChild() ? cap * 0.9f : cap);
        }
        super.setSpeed(v);
    }

    /** Test hooks: a goal with the highest priority (the game test drives a settler along a line with it). */
    public void addTestGoal(net.minecraft.world.entity.ai.goal.Goal g) { goalSelector.addGoal(0, g); }
    public void removeTestGoal(net.minecraft.world.entity.ai.goal.Goal g) { goalSelector.removeGoal(g); }

    // ---- wave J1: inventory screen pause -----------------------------------------------------

    private long inventoryHeldUntil;
    private @Nullable UUID inventoryViewer;

    /** Called every tick by the open inventory menu: the settler stands still and looks at the viewer. */
    public void holdForInventory(Player viewer) {
        inventoryHeldUntil = level().getGameTime() + 8;
        inventoryViewer = viewer.getUUID();
        getNavigation().stop();
    }

    public void releaseInventory() {
        inventoryHeldUntil = 0;
        inventoryViewer = null;
    }

    /** True while a player has the inventory screen of this settler open. */
    public boolean isInventoryOpen() {
        return inventoryHeldUntil > level().getGameTime();
    }

    @Override
    protected boolean isImmobile() {
        // sleeping towns: a resident of a town whose managers are all offline stands still - no AI, needs, work or XP
        return super.isImmobile() || isInventoryOpen() || io.github.operagtx.hearthholm.settlement.Dormancy.frozen(this);
    }

    @Override
    public void tick() {
        long perfT0 = level().isClientSide() ? 0 : System.nanoTime();   // PERF1: what this settler costs, for /hearthholm perf
        tickInner();
        if (perfT0 != 0) io.github.operagtx.hearthholm.perf.PathStats.settlerTick(this, System.nanoTime() - perfT0);
    }

    private void tickInner() {
        super.tick();
        if (gestureLeft > 0 && --gestureLeft == 0 && !level().isClientSide()) entityData.set(DATA_GESTURE, (byte) 0);   // VIS5
        if (!level().isClientSide() && (tickCount + getId()) % 10 == 0) updateCarry();   // VIS7
        if (!level().isClientSide() && isCavalryMounted() && !io.github.operagtx.hearthholm.settlement.Dormancy.frozen(this)) {
            io.github.operagtx.hearthholm.combat.Cavalry.tickMounted(this);
        }
        if (!level().isClientSide() && inventoryViewer != null && isInventoryOpen()
                && level() instanceof ServerLevel sl && sl.getPlayerByUUID(inventoryViewer) instanceof Player p) {
            getNavigation().stop();
            double dx = p.getX() - getX(), dz = p.getZ() - getZ(), dy = p.getEyeY() - getEyeY();
            float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
            float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
            setYRot(yaw);
            setYHeadRot(yaw);
            setYBodyRot(yaw);
            setXRot(pitch);
        }
    }

    // ---- wave I2: shifts ---------------------------------------------------------------------

    public int shift() { return schedule.shift; }

    public void setShift(int v) {
        schedule.shift = Mth.clamp(v, SHIFT_POST, SHIFT_ALWAYS);
        syncRecord();
    }

    /** The shift in force: the own setting, else the shift of the nearest post of the profession (the post screen), else always. */
    public int effectiveShift() { return schedule.effectiveShift(this); }


    /** Whether this settler is on duty (working hours of the shift, awake and not leaving). */
    public boolean isOnDuty() {
        return isWorkTime() && !isLeaving();
    }

    /** True when the working period ends within {@code ticks}: the time to carry loot home. */
    public boolean shiftEndsWithin(int ticks) {
        return isWorkTime() && !schedule.workAt(this, Math.floorMod(dayTime() + ticks, 24000L));
    }

    /**
     * Health, damage and natural armour of combat settlers grow with level (a guard or warrior starts sturdier
     * than a civilian and gains with every level), knights get a large bonus on top. Gear adds its own attributes.
     */
    public void refreshCombatStats() {
        int lvl = effectiveLevel(professionId());
        var role = io.github.operagtx.hearthholm.combat.CombatRoles.of(professionId());
        float hp = 20 + profile.stat(io.github.operagtx.hearthholm.core.Stat.ENDURANCE) / 2f;
        for (Trait t : profile.traitList()) hp += t.maxHealthBonus();
        double atk = 1 + profile.stat(io.github.operagtx.hearthholm.core.Stat.STRENGTH) * 0.25;
        double armor = 0, toughness = 0;
        if (isCombatant()) {
            hp += 20 + 4 * (lvl - 1);
            // wave I2: a bare hand hits for 1 like a player's; the held weapon adds its own vanilla damage through its attribute modifiers
            atk = 1 + profile.stat(io.github.operagtx.hearthholm.core.Stat.STRENGTH) * io.github.operagtx.hearthholm.core.Balance.COMBAT_DMG_PER_STRENGTH_PCT / 100.0
                    + io.github.operagtx.hearthholm.core.Balance.COMBAT_DMG_PER_LEVEL_PCT / 100.0 * (lvl - 1);
            armor = 2 + 0.5 * (lvl - 1);
            toughness = 2;
            if (isKnight()) { hp += 24; atk += io.github.operagtx.hearthholm.core.Balance.KNIGHT_DMG_BONUS_PCT / 100.0; armor += 3; toughness += 2; }
            if (hasFallenComradesMorale()) {
                atk *= (1.0 + io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_DMG_PERCENT / 100.0);
                armor += io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_ARMOR;
            }
            hp = hp * role.hpPercent() / 100f;   // wave L1: guard 100%, warrior 90%, archer 81% of the guard's health
        }
        if (hasTrait("devoted")) atk += 0.5;
        var maxHp = Objects.requireNonNull(getAttribute(Attributes.MAX_HEALTH));
        float old = getMaxHealth();
        if (Math.abs(maxHp.getBaseValue() - hp) > 0.01) {
            maxHp.setBaseValue(hp);
            setHealth(Math.min(hp, Math.max(1f, getHealth() * (hp / Math.max(1f, old)))));
        }
        Objects.requireNonNull(getAttribute(Attributes.ATTACK_DAMAGE)).setBaseValue(atk);
        // wave I2: movement attribute = chasing speed of a sprinting player; walking is derived in setSpeed
        Objects.requireNonNull(getAttribute(Attributes.MOVEMENT_SPEED)).setBaseValue(isCombatant()
                ? Math.sqrt(io.github.operagtx.hearthholm.core.Balance.COMBAT_SPRINT_BPS_X10 * role.speedPercent() / 100.0 / 10.0 / io.github.operagtx.hearthholm.core.Balance.COMBAT_BPS_PER_ATTR_SQ)
                : (isChild() ? 0.5 * 0.9 : 0.5));   // wave L1: guard 80%, warrior and archer 100%; wave N8: child 0.9x
        inventory = io.github.operagtx.hearthholm.skills.HaulerBag.resize(this, inventory);
        var scaleAttr = getAttribute(Attributes.SCALE);
        if (scaleAttr != null) {
            scaleAttr.setBaseValue(isChild() ? 0.55 : 1.0);
            refreshDimensions();
        }
        Objects.requireNonNull(getAttribute(Attributes.FOLLOW_RANGE)).setBaseValue(Math.max(64, role.distressRadius() + 8));   // full-settlement A* pathing without premature cutoffs
        Objects.requireNonNull(getAttribute(Attributes.ARMOR)).setBaseValue(armor);
        Objects.requireNonNull(getAttribute(Attributes.ARMOR_TOUGHNESS)).setBaseValue(toughness);
        entityData.set(DATA_STEALTH, isArcherStealthed());
        io.github.operagtx.hearthholm.entity.ai.spare.SharpenWeapons.syncModifier(this);
    }

    /** Test hook and promotion: sets the experience of a profession. */
    public void setXp(Identifier profession, int value) {
        xp.put(profession.toString(), value);
        refreshCombatStats();
    }

    /** In a valid barracks (see {@link SettlerMilitary#inBarracks}). */
    public boolean inBarracks() { return SettlerMilitary.inBarracks(this); }

    /** The nearest weapon rack of a valid barracks, or null. */
    public @Nullable BlockPos barracksSpot() { return SettlerMilitary.barracksSpot(this); }

    /** Where a badly hurt fighter withdraws to: the nearest barracks rack, else the nearest healer. */
    public @Nullable BlockPos retreatSpot() { return SettlerMilitary.retreatSpot(this); }

    public boolean wantsRetreat() { return SettlerMilitary.wantsRetreat(this); }

    /** True while a wounded fighter (< 70 % HP) is safely recovering unless an enemy breaches within 6 blocks. */
    public boolean isWoundedRecovering() { return SettlerMilitary.isWoundedRecovering(this); }

    /** Wave J1: a melee weapon (sword or axe) in the pockets or the off hand that an archer without arrows could fall back on. */
    public boolean hasMeleeWeapon() { return SettlerMilitary.hasMeleeWeapon(this); }

    /** Wave J1: an archer out of arrows, facing an enemy, withdraws when it has no melee weapon to fall back on or is below half health. */
    public boolean wantsArcherRetreat() { return SettlerMilitary.wantsArcherRetreat(this); }

    /** The nearest patrol post of this profession, else the warehouse. */
    public @Nullable BlockPos archerRetreatSpot() { return SettlerMilitary.archerRetreatSpot(this); }

    /** Once a second: slow natural healing (fast in a barracks), salves, the knight's taunt, "comrades" mood (see {@link SettlerMilitary#tick}). */
    private void tickMilitary(ServerLevel sl) { SettlerMilitary.tick(this, sl); }

    long lastHurt() { return lastHurt; }
    long nextTaunt() { return nextTaunt; }
    void setNextTaunt(long t) { nextTaunt = t; }

    /** Wave L1: while a cavalryman rides his horse, every walking task steers the HORSE (see {@code combat/Cavalry}). */
    @Override
    public net.minecraft.world.entity.ai.navigation.PathNavigation getNavigation() {
        var horse = io.github.operagtx.hearthholm.combat.Cavalry.mountOf(this);
        return horse != null ? horse.getNavigation() : super.getNavigation();
    }

    /** Wave L1: sits on a horse as a cavalryman. */
    public boolean isCavalryMounted() { return io.github.operagtx.hearthholm.combat.Cavalry.mountOf(this) != null; }

    /** Combatants defend inside the settlement, their territory, or a perimeter just outside walls/gates. */
    public boolean canDefend(LivingEntity target) {
        if (io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(target)) return false;
        if (io.github.operagtx.hearthholm.world.village.VillageAlliance.isAllyDefending(this, target)
                || io.github.operagtx.hearthholm.town.diplomacy.Aid.isHelperDefending(this, target)) return true;
        Settlement s = settlement();
        if (s != null && s.contains(level().dimension(), target.blockPosition())) return true;
        if (inParty() && distanceToSqr(target) < 28 * 28 && Math.abs(target.getY() - getY()) <= 8.0) return true;
        if (brain.job().defends(this, target)) return true;
        return distanceToSqr(target) < 22 * 22 && Math.abs(target.getY() - getY()) <= 6.0;
    }

    public Component status() { return entityData.get(DATA_STATUS); }

    public void setStatus(Component status) {
        if (!status.equals(entityData.get(DATA_STATUS))) entityData.set(DATA_STATUS, status);
    }

    /** Wave T4: out at sea in a harbour boat (hidden at the mooring post, takes no harm). Runtime only: never saved. */
    private boolean atSea;

    public boolean atSea() { return atSea; }

    public void setAtSea(boolean v) {
        atSea = v;
        setInvisible(v);
    }

    public void setStatus(String key, Object... args) {
        setStatus(Component.translatable("status.hearthholm." + key, args));
    }

    @Override
    public Component getName() {
        if (isCustomNameVisible() && hasCustomName()) return getCustomName();
        if (level().isClientSide()) {
            int n = entityData.get(DATA_NAME);
            return Component.translatable("settler.hearthholm.name." + ((n >> 16 & 1) == 1 ? "f" : "m") + "." + (n & 0xFFFF));
        }
        return profile.name();
    }

    public void refreshName() {
        if (io.github.operagtx.hearthholm.town.diplomacy.Aid.isHelper(this)
                || io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.isGuest(this)) {
            Component v1Name = io.github.operagtx.hearthholm.town.diplomacy.Aid.customDisplayName(this);
            if (v1Name != null) setCustomName(v1Name);
            return;
        }
        Profession p = profession();
        Component customRole = io.github.operagtx.hearthholm.world.village.VillageResidents.customRoleLabel(professionId());
        Component roleLbl = customRole != null ? customRole
                : isChild() ? Component.translatable("gui.hearthholm.stage.child").withStyle(ChatFormatting.AQUA)
                : p.label().copy().withColor(p.color());
        setCustomName(Component.empty().append(profile.fullName())
                .append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                .append(roleLbl));
        setCustomNameVisible(false);
    }

    // ---- settlement -----------------------------------------------------------------------

    public @Nullable Settlement settlement() {
        if (settlementId == null || !(level() instanceof ServerLevel sl)) return null;
        return SettlementManager.get(sl.getServer()).byId(settlementId);
    }

    public @Nullable ResidentRecord record() {
        Settlement s = settlement();
        return s == null ? null : s.resident(getUUID());
    }

    public @Nullable BlockPos bed() {
        ResidentRecord r = record();
        return r == null ? null : r.bed;
    }

    public void syncRecord() {
        ResidentRecord r = record();
        if (r == null) return;
        r.profile = profile;
        r.profession = professionId();
        r.mood = Math.round(mood);
        r.food = Math.round(food);
        r.status = status();
        r.lastPos = blockPosition();
        r.effectiveLevel = effectiveLevel(professionId());
        r.perks = java.util.Set.copyOf(perks);
        r.level = level(professionId());
        r.hp = Math.round(getHealth());
        r.maxHp = Math.round(getMaxHealth());
        r.hasRequest = personalRequest != null;
        r.family = family;
        r.warmCoatDur = warmCoatDur;
        r.woolHatDur = woolHatDur;
    }

    /**
     * Applies mentorship training from a Traveling Master: boosts the master's specialty stats
     * (+2 each -> +1 full aptitude star), grants profession XP, refreshes combat stats, adds a
     * lasting positive mood thought, and syncs the settlement record.
     */
    public void applyMasterTraining(List<io.github.operagtx.hearthholm.core.Stat> statsToBoost, int statDelta, int bonusXp) {
        List<Integer> updated = new ArrayList<>();
        for (io.github.operagtx.hearthholm.core.Stat st : io.github.operagtx.hearthholm.core.Stat.values()) {
            int val = profile.stat(st);
            if (statsToBoost.contains(st)) {
                val = Math.min(10, val + statDelta);
            }
            updated.add(val);
        }
        this.profile = profile.withStats(updated);
        if (bonusXp > 0) {
            addXp(bonusXp);
        }
        refreshCombatStats();
        addThought("master_trained", 12, 48000);
        syncRecord();
        SettlementService.markDirty(this);
        if (level() instanceof ServerLevel sl) {
            io.github.operagtx.hearthholm.town.Fx.levelUp(sl, blockPosition(), false);
            sl.sendParticles(ParticleTypes.ENCHANT, getX(), getY() + 1.5, getZ(), 24, 0.5, 0.7, 0.5, 0.25);
        }
    }

    // ---- skills ---------------------------------------------------------------------------

    public int xp(Identifier profession) {
        return xp.getOrDefault(profession.toString(), 0);
    }

    public int effectiveLevel(Identifier profession) {
        return Math.max(level(profession), level(Perks.source(profession)));
    }

    public int level(Identifier profession) {
        int v = xp(profession), lvl = 1;
        for (int i = 1; i < LEVEL_XP.length; i++) if (v >= LEVEL_XP[i]) lvl = i + 1;
        return lvl;
    }

    private int xpFraction, workTicks;

    /** Action XP (a block mined, a crop picked): only a small share counts, the main source is {@link #workTick()}. */
    public void gainXp(int amount) {
        xpFraction += amount * io.github.operagtx.hearthholm.social.Mentorship.xpFactor(this) * io.github.operagtx.hearthholm.core.Balance.XP_ACTION_PERCENT;
        int whole = xpFraction / 100;
        xpFraction %= 100;
        if (whole > 0) addXp(whole);
    }

    /** Called every tick the settler is busy with a job task: one XP point per {@code XP_WORK_TICKS} ticks. */
    public void workTick() {
        workTicks += io.github.operagtx.hearthholm.social.Mentorship.xpFactor(this);
        while (workTicks >= io.github.operagtx.hearthholm.core.Balance.XP_WORK_TICKS) {
            workTicks -= io.github.operagtx.hearthholm.core.Balance.XP_WORK_TICKS;
            addXp(1);
        }
    }

    public void grantExpeditionXp(int amount) {
        if (amount > 0) addXp(amount);
    }

    /** Wave N5: remainder (percent points) of the library's extra XP. */
    private int libraryXpFraction;

    private void addXp(int amount) {
        int libraryPct = io.github.operagtx.hearthholm.town.BuildingBonuses.libraryXpPercent(this);   // wave N5: a library within reach of the bed
        if (libraryPct > 0 && amount > 0) {
            libraryXpFraction += amount * libraryPct;
            amount += libraryXpFraction / 100;
            libraryXpFraction %= 100;
        }
        Identifier p = professionId();
        int before = level(p);
        boolean wasMentored = isBeingMentored();
        xp.merge(p.toString(), amount, Integer::sum);
        int after = level(p);
        if (after > before) refreshCombatStats();
        if (after > before && level() instanceof ServerLevel sl) {
            io.github.operagtx.hearthholm.town.Fx.levelUp(sl, blockPosition(), false);
            addThought("proud", io.github.operagtx.hearthholm.core.Balance.MOOD_PROUD, 24000);
            io.github.operagtx.hearthholm.skills.PerkShop.ready(this, before, after);
            Social.say(this, "levelup", 4);
            SettlementService.notifyOwner(this, Component.translatable("message.hearthholm.level_up", getName(), profession().label(), after));
            if (before == 1 && wasMentored) {
                io.github.operagtx.hearthholm.social.Mentorship.onApprenticeGraduated(sl, this);
            }
        }
    }

    /** Overall work speed multiplier from aptitude, level, mood, traits and hunger. */
    public float workSpeed() {
        Profession p = profession();
        float apt = 0.6f + p.aptitude(profile) * 0.08f;
        float lvl = 1f + 0.1f * (effectiveLevel(p.id()) - 1);
        float moodF = 1f + Mth.clamp(mood, -100, 100) / 200f;
        float trait = 1f;
        for (Trait t : profile.traitList()) trait *= t.workSpeed();
        if (isElder()) trait *= io.github.operagtx.hearthholm.core.Balance.FAMILY_ELDER_WORK_PERCENT / 100f;
        float hunger = food <= 0 ? 0.6f : 1f;
        float clothing = io.github.operagtx.hearthholm.settlement.Clothing.winterWorkMultiplier(this);
        float shift = io.github.operagtx.hearthholm.town.Provisions.shiftSpeed(this);   // wave W5: double shift
        return Math.max(0.2f, apt * lvl * moodF * trait * hunger * clothing * shift);
    }

    public float moveFactor() {
        float f = 1f;
        for (Trait t : profile.traitList()) f *= t.moveSpeed();
        return f;
    }

    public int luck() {
        int l = effectiveLevel(professionId()) / 2;
        for (Trait t : profile.traitList()) l += t.luck();
        return l;
    }

    public boolean hasTrait(String path) {
        return profile.hasTrait(Hearthholm.id(path));
    }

    /**
     * Wave I1: the vanilla time a player without enchantments needs with the held tool (hardness x 30 / speed, x 100 / speed when the
     * tool is wrong for a block that needs one), stretched by {@code BREAK_PACE_PERCENT} and shortened a little by level, traits and hunger.
     */
    public int breakTicks(BlockState state, BlockPos pos) {
        float hardness = state.getDestroySpeed(level(), pos);
        ItemStack tool = getMainHandItem();
        float speed = tool.isEmpty() ? 1f : Math.max(1f, tool.getDestroySpeed(state));
        if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(tool)) {
            speed *= 1f + io.github.operagtx.hearthholm.core.Balance.MASTERPIECE_TOOL_SPEED_PCT / 100f;
        }
        boolean harvest = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
        float vanilla = hardness * (harvest ? 30f : 100f) / speed;
        float skill = 1f + io.github.operagtx.hearthholm.core.Balance.BREAK_SKILL_PERCENT_PER_LEVEL / 100f * (effectiveLevel(professionId()) - 1);
        for (Trait t : profile.traitList()) skill *= t.workSpeed();
        if (isElder()) skill *= io.github.operagtx.hearthholm.core.Balance.FAMILY_ELDER_WORK_PERCENT / 100f;
        if (food <= 0) skill *= 0.6f;
        skill *= io.github.operagtx.hearthholm.settlement.Clothing.winterWorkMultiplier(this);
        skill *= io.github.operagtx.hearthholm.town.Provisions.shiftSpeed(this);   // wave W5: double shift
        float ticks = vanilla * io.github.operagtx.hearthholm.core.Balance.BREAK_PACE_PERCENT / 100f / Math.max(0.3f, skill);
        ticks *= minerSlowdown();
        return Mth.clamp(Mth.ceil(ticks), 4, 1200);
    }

    /**
     * Wave K2: a miner digs {@code MINER_SLOW_PERCENT_AT_LEVEL1} percent of the usual time at level 1 (twice as slow), the factor falls in even steps
     * and is 1 (the old pace) from {@code MINER_FULL_PACE_LEVEL}. Other professions (the builder clearing a plot) are not affected.
     */
    public float minerSlowdown() {
        if (!professionId().equals(Professions.MINER.id())) return 1f;
        int full = Math.max(2, io.github.operagtx.hearthholm.core.Balance.MINER_FULL_PACE_LEVEL);
        float slow = io.github.operagtx.hearthholm.core.Balance.MINER_SLOW_PERCENT_AT_LEVEL1 / 100f;
        int lvl = Mth.clamp(effectiveLevel(professionId()), 1, full);
        return slow - (slow - 1f) * (lvl - 1) / (full - 1);
    }

    // ---- inventory ------------------------------------------------------------------------

    public void store(List<ItemStack> stacks) {
        for (ItemStack s : stacks) store(s);
    }

    public void store(ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack rest = inventory.addItem(stack.copy());
        if (!rest.isEmpty() && level() instanceof ServerLevel sl) spawnAtLocation(sl, rest);
    }

    public int count(Predicate<ItemStack> filter) {
        int n = 0;
        for (ItemStack s : inventory.getItems()) {
            if (!s.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(s) && filter.test(s)) n += s.getCount();
        }
        return n;
    }

    public boolean has(Item item) {
        return count(s -> s.is(item)) > 0;
    }

    public boolean takeItem(Item item, int amount) {
        if (count(s -> s.is(item)) < amount) return false;
        int left = amount;
        for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
            ItemStack s = inventory.getItem(i);
            if (s.isEmpty() || io.github.operagtx.hearthholm.crafting.Masterpieces.is(s) || !s.is(item)) continue;
            int take = Math.min(left, s.getCount());
            s.shrink(take);
            left -= take;
        }
        inventory.setChanged();
        return true;
    }

    public ItemStack takeFirst(Predicate<ItemStack> filter, int max) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (!s.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(s) && filter.test(s)) {
                ItemStack out = s.split(max);
                inventory.setChanged();
                return out;
            }
        }
        return ItemStack.EMPTY;
    }

    public int freeSlots() {
        int n = 0;
        for (ItemStack s : inventory.getItems()) if (s.isEmpty()) n++;
        return n;
    }

    /** Puts a fitting tool from a container into the main hand (old one goes into the container, skipping masterpieces). */
    public boolean equipToolFrom(net.minecraft.world.Container c) {
        Profession p = profession();
        if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(getMainHandItem()) || p.isTool(getMainHandItem())) return true;
        int best = -1;
        long bestScore = -1;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) || !p.isTool(st)) continue;
            long score = (long) st.getMaxDamage() * 10000L + (st.getMaxDamage() - st.getDamageValue());   // best material first, then least worn
            if (score > bestScore) { bestScore = score; best = i; }
        }
        if (best < 0) return false;
        ItemStack tool = c.removeItem(best, 1);
        c.setChanged();
        ItemStack old = getMainHandItem();
        setItemSlot(EquipmentSlot.MAINHAND, tool);
        if (!old.isEmpty()) {
            ItemStack rest = Storage.insert(c, old);
            if (!rest.isEmpty()) store(rest);
        }
        return true;
    }

    /** Moves a fitting tool from the pockets into the main hand; false when there is none. */
    public boolean equipToolFromPockets() {
        return equipFromPockets(profession()::isTool);
    }

    /** Wave M1: swaps the first pocket item matching {@code want} into the main hand (the old hand item goes into that pocket); true if the hand holds a match afterwards. */
    public boolean equipFromPockets(java.util.function.Predicate<ItemStack> want) {
        if (want.test(getMainHandItem())) return true;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack st = inventory.getItem(i);
            if (!want.test(st)) continue;
            ItemStack old = getMainHandItem();
            setItemSlot(EquipmentSlot.MAINHAND, st.copy());
            inventory.setItem(i, old);
            return true;
        }
        return false;
    }

    public void swingArm(InteractionHand hand) {
        swing(hand, SwingAnimation.DEFAULT);
    }

    // ---- needs ----------------------------------------------------------------------------

    public long dayTime() {
        return Math.floorMod(level().getOverworldClockTime(), 24000L);
    }

    public boolean isSleepTime() {
        return schedule.sleepAt(this, dayTime());
    }



    // ---- wave K2: end-of-shift unload bookkeeping (not saved: after a reload the next workday starts the cycle again) ----------

    /** Called by the work activity every tick it works. */
    public void markWorked() { schedule.lastWorkTick = level().getGameTime(); }

    /** Worked since the last unload, the shift is over and the settler is not asleep: time to hand the pockets over. */
    public boolean shiftUnloadDue() {
        return schedule.lastWorkTick > schedule.lastUnloadTick && !isWorkTime() && !isSleeping() && profession() != Professions.UNEMPLOYED;
    }

    public void markUnloaded() { schedule.lastUnloadTick = level().getGameTime(); }

    public boolean isWorkTime() {
        if (isChild() || isRetired()) return false;
        return schedule.workAt(this, dayTime());
    }

    public boolean isLunchTime() {
        long t = dayTime();
        return t >= 5800 && t < 6800;
    }

    public void eat(ItemStack stack) {
        io.github.operagtx.hearthholm.skills.ArtisanSkills.eat(this,stack);
        int n = Storage.nutrition(stack);
        if (n <= 0) return;
        food = Math.min(MAX_FOOD, food + n);
        io.github.operagtx.hearthholm.town.Feasts.onEat(this, stack);   // wave W6: helping dishes
        if (Workshop.MEALS.contains(stack.getItem())) {
            addThought("tasty_meal", io.github.operagtx.hearthholm.core.Balance.MOOD_TASTY_MEAL, 24000);
            Social.say(this, "tasty", 4);
        }
        if (level() instanceof ServerLevel sl) {
            sl.playSound(null, blockPosition(), SoundEvents.GENERIC_EAT.value(), SoundSource.NEUTRAL, 0.6f, 1f);
            sl.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, stack.getItem()),
                    getX(), getEyeY() - 0.2, getZ(), 6, 0.15, 0.1, 0.15, 0.05);
        }
        swingArm(InteractionHand.MAIN_HAND);
    }

    /** Food points lost per tick: 1/1800 times {@code Balance.HUNGER_RATE_PERCENT} (wave M1: 250 = 2.5x), traits, winter/cold modifiers, halved asleep. */
    public float hungerPerTick() {
        float rate = io.github.operagtx.hearthholm.core.Balance.HUNGER_RATE_PERCENT / 100f / 1800f;
        for (Trait t : profile.traitList()) rate *= t.hungerRate();
        if (isWinterCached()) {
            rate *= io.github.operagtx.hearthholm.core.Balance.WINTER_HUNGER_PERCENT / 100f;
        }
        if (hasThought("cold")) {
            rate *= io.github.operagtx.hearthholm.core.Balance.COLD_HUNGER_PERCENT / 100f;
        }
        if (isChild()) rate *= 0.5f;
        if (isSleeping()) rate *= 0.5f;
        return rate * provisionsFactor();
    }

    private float provisionsFactorCached = 1f;
    private int provisionsCachedTick = -100;

    /** Wave W5: heavy labour, double shift, the march and wounds; looked up once a second. */
    private float provisionsFactor() {
        if (tickCount - provisionsCachedTick >= 20 || tickCount < provisionsCachedTick) {
            provisionsCachedTick = tickCount;
            provisionsFactorCached = level() instanceof ServerLevel ? io.github.operagtx.hearthholm.town.Provisions.hungerFactor(this) : 1f;
        }
        return provisionsFactorCached;
    }

    /** The season is looked up at most once per second per settler (it only changes with the day). */
    private boolean isWinterCached() {
        if (tickCount - winterCachedTick >= 20 || tickCount < winterCachedTick) {
            winterCachedTick = tickCount;
            winterCached = level() instanceof ServerLevel sl
                    && io.github.operagtx.hearthholm.world.Seasons.season(sl) == io.github.operagtx.hearthholm.world.Seasons.Season.WINTER;
        }
        return winterCached;
    }

    private void tickNeeds() {
        if (settlementId == null) {
            if (bubbleTicks > 0 && --bubbleTicks == 0) entityData.set(DATA_BUBBLE, Component.empty());
            return;
        }
        food = Math.max(isChild() ? 4f : 0f, food - hungerPerTick());
        if (partyOwner != null && tickCount % 100 == 0) io.github.operagtx.hearthholm.town.Provisions.marchTick(this);   // wave W5
        if (tickCount % 600 == 0) updateMood(true);
        else if (moodDirty && tickCount % 20 == 0) updateMood(false);
        if (tickCount % 20 == 0) checkQuestProgress();
        if (bubbleTicks > 0 && --bubbleTicks == 0) entityData.set(DATA_BUBBLE, Component.empty());
        if (tickCount % 40 == 0) Social.ambient(this);
        if ((tickCount + getId()) % 200 == 0) Social.relations(this);
    }

    public boolean hasItem(net.minecraft.world.item.Item item) {
        if (getMainHandItem().is(item) || getOffhandItem().is(item)) return true;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(item)) return true;
        }
        return false;
    }

    private void checkQuestProgress() {
        if (!(level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        Settlement s = settlement();
        if (s != null && s.isQuestActive("masters_pickaxe") && professionId().equals(io.github.operagtx.hearthholm.core.Professions.MINER.id())) {
            if (hasItem(io.github.operagtx.hearthholm.registry.ModItems.OBSIDIAN_PICKAXE)) {
                SettlementService.completeMastersPickaxeQuest(sl, s, this);
            }
        }
    }

    public void updateMood(boolean regular) {
        moodDirty = false;
        long now = level().getGameTime();
        thoughts.removeIf(t -> t.expiry() <= now);
        List<MoodEntry> entries = new ArrayList<>();
        if (food >= 14) entries.add(MoodEntry.of("fed", 10));
        else if (food <= 0) entries.add(MoodEntry.of("starving", -40));
        else if (food < 6) entries.add(MoodEntry.of("hungry", -20));
        BlockPos bed = bed();
        Settlement s = settlement();
        if (bed != null) {
            entries.add(MoodEntry.of("own_bed", 10));
            BuildingRecord home = s == null ? null : s.buildingWithBed(bed);
            if (home != null && home.comfort() > 0) entries.add(MoodEntry.of("cozy_home", home.comfort() * 2));
            if (home != null && home.comfort() >= 8) putThought("pretty_home", 6, 24000);
        } else {
            entries.add(MoodEntry.of("no_bed", -25));
        }
        entries.add(sleptLastNight ? MoodEntry.of("rested", 5) : MoodEntry.of("tired", -15));
        Profession p = profession();
        if (p == Professions.UNEMPLOYED) {
            if (!isChild() && !isRetired()) entries.add(MoodEntry.of("idle", -5));
        } else if (p.aptitude(profile) >= 7) entries.add(MoodEntry.of("loves_job", 10));
        else if (p.aptitude(profile) <= 3) entries.add(MoodEntry.of("hates_job", -8));
        if (level().getGameTime() - lastHurt < 2400) entries.add(MoodEntry.of("hurt", -10));
        if (level().isRainingAt(blockPosition())) putThought("wet", -3, 1800);
        if (profile.legendary()) entries.add(MoodEntry.thought("legend", 5));
        if (s != null && s.trophyInHall) entries.add(MoodEntry.thought("trophy", 5));
        for (Thought t : thoughts) entries.add(MoodEntry.thought(t.id(), t.value()));
        if (s != null && s.residents.stream().anyMatch(r -> Professions.get(r.profession).isCombat()))
            entries.add(MoodEntry.of("protected", 5));
        for (Trait t : profile.traitList()) if (t.mood() != 0) entries.add(new MoodEntry(t.label(), t.mood()));
        moodEntries = List.copyOf(entries);

        int target = 0;
        for (MoodEntry e : entries) target += e.value();
        target = Mth.clamp(target, -100, 100);
        if (!regular) return;
        mood += Mth.clamp(target - mood, -8f, 8f);

        if (mood <= -40 && !isChild()) {   // wave N7.5: children never walk out of the settlement
            boolean devoted = hasTrait("devoted");
            unhappyTicks += devoted ? 300 : 600;
            if (!warnedUnhappy && unhappyTicks >= 24000) {
                warnedUnhappy = true;
                SettlementService.notifyOwner(this, Component.translatable("message.hearthholm.unhappy", getName()).withStyle(ChatFormatting.GOLD));
            }
            if (!devoted && unhappyTicks >= 72000) leave(Component.translatable("message.hearthholm.left_unhappy", getName()));
        } else {
            unhappyTicks = Math.max(0, unhappyTicks - 1200);
            if (unhappyTicks == 0) warnedUnhappy = false;
        }
    }

    /** Leaves the settlement: walks away and disappears. */
    public void leave(Component message) {
        if (leaving) return;
        leaving = true;
        brain.onProfessionChanged();
        Settlement s = settlement();
        if (s != null) {
            SettlementService.notifyOwner(this, message.copy().withStyle(ChatFormatting.RED));
            if (level() instanceof ServerLevel sl) io.github.operagtx.hearthholm.social.Families.onResidentGone(sl, s, getUUID());   // wave N7.5
            s.removeResident(getUUID());
            SettlementService.markDirty(this);
        }
        setStatus("leaving");
    }

    // ---- movement helpers -----------------------------------------------------------------

    public boolean canReach(BlockPos pos) {
        return canReach(pos, 4.6, 3.2);
    }

    /** Wave L0: reach with explicit limits (eye distance, vertical offset of the block's centre from the feet), e.g. the lumberjack's longer chopping reach. */
    public boolean canReach(BlockPos pos, double eyeDistance, double maxDy) { return SettlerReach.canReach(this, pos, eyeDistance, maxDy); }

    /** Extended construction reach of the builder (see {@link SettlerReach#canReachForBuild}); other professions keep the standard {@link #canReach(BlockPos)}. */
    public boolean canReachForBuild(BlockPos pos) { return SettlerReach.canReachForBuild(this, pos); }

    /** Builder-only scaffold/roof hop fallback (see {@link SettlerReach#hopNearBuild}). */
    public boolean hopNearBuild(BlockPos target) { return SettlerReach.hopNearBuild(this, target); }

    /** Short "unstuck" hop to a free standing spot near the target (see {@link SettlerReach#hopNear}). */
    public boolean hopNear(BlockPos target) { return SettlerReach.hopNear(this, target); }

    // ---- wave N2: sleep-pose safety net -------------------------------------------------------



    private final SettlerSleepGuard sleepGuard = new SettlerSleepGuard();

    /** How many times the safety net had to stand a settler up (tests, diagnostics). */
    public long sleepFixes() { return sleepGuard.fixes(); }

    /** Every 10 ticks: a settler must never walk around lying down (see {@link SettlerSleepGuard}). */
    public void sleepSafetyNet() { sleepGuard.tick(this); }

    // ---- vanilla hooks --------------------------------------------------------------------

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (!familyChecked) {   // wave N7.5: fix-ups queued while this settler was unloaded or away (partner died / left)
            familyChecked = true;
            io.github.operagtx.hearthholm.social.Families.applyPending(level, this);
        }
        if (family.bornDay() < 0) {
            setFamily(family.withBornDay(SettlementService.day(level)));
        }
        if (tickCount % 20 == 0) io.github.operagtx.hearthholm.settlement.Dormancy.catchUp(this, settlement());   // its town slept: ages move on
        tickNeeds();
        skillState.tick(this, level);
        if (isMiner()) {   // wave N3: his own chunk ticket and his fight-or-flee decision
            io.github.operagtx.hearthholm.entity.ai.jobs.MinerTickets.tick(this, level);
            if (tickCount % 5 == 0) io.github.operagtx.hearthholm.combat.MinerDefence.tick(this, level);
        }
        if (tickCount % 10 == 0) sleepSafetyNet();
        if (tickCount % 20 == 0) {
            tickMilitary(level);
            io.github.operagtx.hearthholm.social.Mentorship.tick(level, this);
            io.github.operagtx.hearthholm.entity.ai.spare.SharpenWeapons.syncModifier(this);
        }
        if (tickCount % 100 == 0) {
            io.github.operagtx.hearthholm.town.Decor.tick(this);
            if (settlementId != null && settlement() == null && !leaving) leave(Component.translatable("message.hearthholm.left_unhappy", getName()));
            syncRecord();
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (atSea && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;   // wave T4: out in a boat
        // TRN1: on the tournament arena the two teams may hit each other (the tournament filters everything else)
        boolean arena = source.getEntity() instanceof SettlerEntity foe && io.github.operagtx.hearthholm.town.tournament.Tournament.opponents(foe, this);
        if (!arena && io.github.operagtx.hearthholm.town.diplomacy.GuestRights.blocksResidentDamage(this, source)) return false;   // wave V1
        if (!arena && io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.isGuest(this)
                && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        if (!arena && io.github.operagtx.hearthholm.world.village.VillageResidents.ignoresDamage(this, source)) return false;   // wave G3
        if (source.getEntity() instanceof io.github.operagtx.hearthholm.entity.golem.TownGolemEntity || source.getEntity() instanceof io.github.operagtx.hearthholm.entity.golem.ShardSpiritEntity) return false;   // Q1: golems and spirits never hurt settlers
        if (!arena && source.getEntity() instanceof SettlerEntity by && !io.github.operagtx.hearthholm.town.war.Assault.enemies(by, this)) return false;   // no friendly fire (arrows, stray blows): it would start a brawl; WAR3: enemies at war do fight
        amount = io.github.operagtx.hearthholm.combat.Shields.reduce(this, level, source, amount);   // wave L1: any fighter with a shield in the off hand
        boolean hurt = super.hurtServer(level, source, PerkHooks.damage(this, amount));
        if (hurt && isProtectedOwner(source.getEntity())) {   // wave M1: an owner's stray blow hurts but never starts a fight
            setLastHurtByMob(null);
            if (getTarget() == source.getEntity()) setTarget(null);
        }
        if (hurt) {
            lastHurt = level.getGameTime();
            io.github.operagtx.hearthholm.combat.NamedMobs.provokeFrom(source);
            LivingEntity attacker = io.github.operagtx.hearthholm.combat.NamedMobs.livingAttacker(source);
            if (attacker != null && !(attacker instanceof Player) && !arena) {
                SettlementService.callGuards(this, attacker);
            }
        }
        return hurt;
    }

    // ---- wave M1: owners are never fought by their own settlers -----------------------------------
    /** True for the founder or a co-owner of this settler's settlement. The single gate used by canAttack/setTarget/hurtServer. */
    public boolean isProtectedOwner(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        Settlement st = settlement();
        return st != null && SettlementService.isOwnerOrCoOwner(st, p.getUUID());
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        if (target instanceof io.github.operagtx.hearthholm.skills.ShepherdDogEntity) return false;
        if (isChild() || (target instanceof SettlerEntity se && se.isChild())) return false;
        if (io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(target)) return false;
        return !isProtectedOwner(target) && super.canAttack(target);
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (isProtectedOwner(target) || isChild() || (target instanceof SettlerEntity se && se.isChild())
                || io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(target)) target = null;
        super.setTarget(target);
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        if ((isCombatant() || isMiner()) && target instanceof LivingEntity le
                && io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(le)) return false;
        boolean hit = skillState.strike(this, () -> super.doHurtTarget(level, target));
        if (hit && fightsInMelee() && target instanceof LivingEntity le) {
            skillState.finishDash(this, le);
            gainXp(le.isDeadOrDying() ? 6 : 1);
            ItemStack weapon = getMainHandItem();
            if (weapon.isDamageableItem() && !weapon.is(Items.BOW)) weapon.hurtAndBreak(1, this, EquipmentSlot.MAINHAND);   // wave I2: weapons wear out
        }
        return hit;
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        if (!level().isClientSide()) io.github.operagtx.hearthholm.entity.ai.jobs.MinerTickets.release(this);   // wave N3
        if (!level().isClientSide()) io.github.operagtx.hearthholm.perf.Reservations.releaseAll(this);   // PERF2: free the targets it held
        super.remove(reason);
    }

    @Override
    public void die(DamageSource source) {
        // the perks (knight's oath, healer's last chance) and the infirmary (INF1) may save a settler: ask before anything is recorded
        if (level() instanceof ServerLevel && !isRemoved() && !io.github.operagtx.hearthholm.platform.HhEvents.allowDeath(this, source)) return;
        if (level() instanceof ServerLevel sl && !isRemoved()) {
            io.github.operagtx.hearthholm.combat.MinerDefence.reset(this);   // wave N3
            io.github.operagtx.hearthholm.entity.ai.jobs.MinerTickets.release(this);
            endMemorialVisit();
            if (tetheredHorseId != null) {
                io.github.operagtx.hearthholm.combat.Cavalry.releaseTetheredHorse(sl, this, false);
            }
            Settlement s = settlement();
            if (s != null) {
                boolean nearHome = sl.dimension().equals(s.dimension)
                        && blockPosition().distSqr(s.center) <= (long) (s.radius() + 32) * (s.radius() + 32);
                if (nearHome) {
                    io.github.operagtx.hearthholm.threat.Threats.onSettlerDied(sl, s);
                }
                if (!leaving) {
                    io.github.operagtx.hearthholm.town.Memorials.recordDeath(sl, s, this, source);
                }
                SettlementService.notifyOwner(this, Component.translatable("message.hearthholm.died", getName(),
                        source.getLocalizedDeathMessage(this)).withStyle(ChatFormatting.RED));
                io.github.operagtx.hearthholm.social.Families.onSettlerDied(sl, s, this);
                s.removeResident(getUUID());
                SettlementService.markDirty(this);
            } else if (io.github.operagtx.hearthholm.world.village.VillageResidents.isVillageNpc(this)) {
                io.github.operagtx.hearthholm.world.village.VillageResidents.onNpcDied(sl, this);
            } else if (io.github.operagtx.hearthholm.town.diplomacy.Aid.isHelper(this)) {
                io.github.operagtx.hearthholm.town.diplomacy.Aid.onHelperDied(sl, this);
            }
            if (partyOwner != null) {
                io.github.operagtx.hearthholm.party.PartyRoster.get(sl.getServer()).remove(getUUID());
            }
            java.util.UUID war = io.github.operagtx.hearthholm.town.war.WarRules.warOf(sl, this);   // WAR3: the fallen drop everything
            if (campaignId != null) io.github.operagtx.hearthholm.town.war.Armies.onSoldierDeath(sl.getServer(), campaignId, getUUID());   // WAR2
            brain.onProfessionChanged();
            if (war != null) {
                for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                    ItemStack eq = getItemBySlot(slot);
                    if (eq.isEmpty()) continue;
                    io.github.operagtx.hearthholm.town.war.WarRules.markDrop(spawnAtLocation(sl, eq.copy()), war);
                    setItemSlot(slot, ItemStack.EMPTY);
                }
            }
            for (ItemStack st : inventory.removeAllItems()) {
                net.minecraft.world.entity.item.ItemEntity it = spawnAtLocation(sl, io.github.operagtx.hearthholm.town.war.War.unmark(st));
                if (war != null) io.github.operagtx.hearthholm.town.war.WarRules.markDrop(it, war);
            }
        }
        super.die(source);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp) {
            SettlementService.interactSettler(sp, this, hand);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean requiresCustomPersistence() {
        return true;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.store("Profile", SettlerProfile.CODEC, profile);
        out.storeNullable("Settlement", UUIDUtil.CODEC, settlementId);
        out.putInt("TownSleptSeen", townSleptSeen);
        out.putString("Profession", professionId().toString());
        out.putFloat("Food", food);
        out.putFloat("Mood", mood);
        out.putInt("Unhappy", unhappyTicks);
        out.putBoolean("Slept", sleptLastNight);
        out.putBoolean("Leaving", leaving);
        out.putBoolean("Arrived", arrived);
        out.store("Thoughts", Thought.CODEC.listOf(), List.copyOf(thoughts));
        out.store("Affinity", AFFINITY_CODEC, Map.copyOf(affinity));
        out.storeNullable("PartyOwner", UUIDUtil.CODEC, partyOwner);
        out.storeNullable("Campaign", UUIDUtil.CODEC, campaignId);
        out.putLong("LastChatDay", lastChatDay);
        skillState.save(out);
        out.store("Perks", Perks.CODEC, perks);
        out.store("Xp", XP_CODEC, Map.copyOf(xp));
        out.putInt("Shift", schedule.shift);
        out.storeNullable("PersonalRequest", io.github.operagtx.hearthholm.social.PersonalRequest.CODEC, personalRequest);
        out.putLong("NextPersonalRequest", nextPersonalRequestTick);
        out.storeNullable("TetheredHorse", UUIDUtil.CODEC, tetheredHorseId);
        out.storeNullable("TetheredFence", BlockPos.CODEC, tetheredFencePos);
        out.store("Family", io.github.operagtx.hearthholm.social.FamilyData.CODEC, family);
        out.putInt("WarmCoatDur", warmCoatDur);
        out.putInt("WoolHatDur", woolHatDur);
        out.putLong("SharpenedUntil", sharpenedUntil);
        inventory.storeAsItemList(out.list("Inventory", ItemStack.CODEC));
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        profile = in.read("Profile", SettlerProfile.CODEC).orElse(SettlerProfile.DEFAULT);
        settlementId = in.read("Settlement", UUIDUtil.CODEC).orElse(null);
        townSleptSeen = in.getIntOr("TownSleptSeen", 0);
        entityData.set(DATA_PROFESSION, in.getStringOr("Profession", Professions.UNEMPLOYED_ID.toString()));
        entityData.set(DATA_LOOK, profile.appearance());
        entityData.set(DATA_NAME, profile.nameIndex() | (profile.female() ? 1 << 16 : 0));
        food = in.getFloatOr("Food", MAX_FOOD);
        mood = in.getFloatOr("Mood", 10f);
        unhappyTicks = in.getIntOr("Unhappy", 0);
        sleptLastNight = in.getBooleanOr("Slept", true);
        leaving = in.getBooleanOr("Leaving", false);
        arrived = in.getBooleanOr("Arrived", true);
        thoughts.clear();
        in.read("Thoughts", Thought.CODEC.listOf()).ifPresent(thoughts::addAll);
        long legacyTasty = in.getLongOr("TastyUntil", -1L);
        if (legacyTasty > 0 && thoughts.stream().noneMatch(t -> t.id().equals("tasty_meal"))) thoughts.add(new Thought("tasty_meal", 8, legacyTasty));
        affinity.clear();
        in.read("Affinity", AFFINITY_CODEC).ifPresent(affinity::putAll);
        partyOwner = in.read("PartyOwner", UUIDUtil.CODEC).orElse(null);
        campaignId = in.read("Campaign", UUIDUtil.CODEC).orElse(null);
        if (partyOwner != null) io.github.operagtx.hearthholm.party.Party.markOwner(partyOwner);
        lastChatDay = in.getLongOr("LastChatDay", -1L);
        skillState.load(in);
        perks.clear();
        perks.addAll(in.read("Perks", Perks.CODEC).orElse(java.util.Set.of()));
        xp.clear();
        in.read("Xp", XP_CODEC).ifPresent(xp::putAll);
        schedule.shift = in.getIntOr("Shift", SHIFT_POST);
        personalRequest = in.read("PersonalRequest", io.github.operagtx.hearthholm.social.PersonalRequest.CODEC).orElse(null);
        nextPersonalRequestTick = in.getLongOr("NextPersonalRequest", 0L);
        tetheredHorseId = in.read("TetheredHorse", UUIDUtil.CODEC).orElse(null);
        tetheredFencePos = in.read("TetheredFence", BlockPos.CODEC).orElse(null);
        family = in.read("Family", io.github.operagtx.hearthholm.social.FamilyData.CODEC)
                .orElse(io.github.operagtx.hearthholm.social.FamilyData.EMPTY);
        entityData.set(DATA_STAGE, (byte) family.stage());
        setWarmClothing(in.getIntOr("WarmCoatDur", 0), in.getIntOr("WoolHatDur", 0));
        sharpenedUntil = in.getLongOr("SharpenedUntil", 0L);
        entityData.set(DATA_REQUEST_BADGE, personalRequest == null ? 0 : (personalRequest.isReady() ? 2 : 1));
        inventory = io.github.operagtx.hearthholm.skills.HaulerBag.resize(this, inventory);
        inventory.fromItemList(in.listOrEmpty("Inventory", ItemStack.CODEC));
        refreshCombatStats();
        refreshName();
    }
}
