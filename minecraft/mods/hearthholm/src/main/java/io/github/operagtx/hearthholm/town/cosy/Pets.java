package io.github.operagtx.hearthholm.town.cosy;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.mixin.MobAccessor;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.feline.Cat;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Wave U1: family pets. Some families take in a stray cat or dog: a vanilla tamed {@link Cat} / {@link Wolf} whose
 * owner is the head of the family (a {@code TamableAnimal} owner may be any living entity in 26.x). The vanilla
 * follow-owner goal is replaced by {@link PetGoal}: follow the owner inside the town in daylight, otherwise stay home,
 * never teleport into a mine. The dog guards its house, joins the fight in a raid and backs off when badly hurt;
 * the family feeds it from the warehouse and tends its wounds. Residents never hurt pets.
 */
public final class Pets {
    public static final String TAG = "hearthholm_pet";
    public static final String KIND = "pet";

    private static final Map<UUID, Long> NEXT_HEAL = new HashMap<>();
    private static final Map<UUID, Boolean> RETREATING = new HashMap<>();

    private Pets() {}

    public static void reset() { NEXT_HEAL.clear(); RETREATING.clear(); }

    // ---- daily: adoption, food, owners -----------------------------------------------------------------------------

    public static void tick(ServerLevel level, Settlement s) {
        int day = (int) SettlementService.day(level);
        if (s.stats.getOrDefault("pet_day", -1) != day) {
            s.stats.put("pet_day", day);
            daily(level, s, day);
        }
        for (PetRecord r : List.copyOf(s.pets)) {
            if (!(level.getEntity(r.entity()) instanceof TamableAnimal pet) || !pet.isAlive()) continue;
            guard(level, s, r, pet);
            tend(level, s, r, pet);
        }
    }

    /** The daily round: owners follow the families, pets are fed, families may adopt one. */
    public static void daily(ServerLevel level, Settlement s, int day) {
        Map<BlockPos, List<ResidentRecord>> families = families(s);
        List<PetRecord> next = new ArrayList<>();
        for (PetRecord r : s.pets) {
            Entity e = level.getEntity(r.entity());
            if (e == null) {   // not loaded or gone: forget it after a few days without a sighting
                if (level.isLoaded(r.home()) && r.missingSince() >= 0 && day - r.missingSince() >= 3) continue;
                next.add(level.isLoaded(r.home()) && r.missingSince() < 0 ? r.withMissing(day) : r);
                continue;
            }
            r = r.withMissing(-1);
            r = rehome(level, s, r, families, e);
            r = feed(level, s, r, day);
            next.add(r);
        }
        s.pets.clear();
        s.pets.addAll(next);
        s.petGrief.values().removeIf(until -> until < day);
        adopt(level, s, families, day);
        SettlementService.manager(level).setDirty();
    }

    /** House anchor -> its residents, for houses with a family: two or more people, or a child. */
    public static Map<BlockPos, List<ResidentRecord>> families(Settlement s) {
        Map<BlockPos, List<ResidentRecord>> out = new HashMap<>();
        for (ResidentRecord r : s.residents) {
            if (r.bed == null || r.isAway()) continue;
            BuildingRecord b = s.buildingWithBed(r.bed);
            if (b == null || !Housewarming.isHouse(b)) continue;
            out.computeIfAbsent(b.anchor(), k -> new ArrayList<>()).add(r);
        }
        out.values().removeIf(l -> l.size() < 2 && l.stream().noneMatch(r -> r.family.isChild()));
        return out;
    }

    static @Nullable ResidentRecord head(List<ResidentRecord> family) {
        ResidentRecord best = null;
        for (ResidentRecord r : family) {
            if (r.family.isChild()) continue;
            if (best == null || r.family.bornDay() < best.family.bornDay()) best = r;
        }
        return best != null ? best : (family.isEmpty() ? null : family.getFirst());
    }

    /** The family moved out or the house is gone: the pet stays and joins the next family. */
    private static PetRecord rehome(ServerLevel level, Settlement s, PetRecord r, Map<BlockPos, List<ResidentRecord>> families, Entity e) {
        List<ResidentRecord> fam = families.get(r.home());
        ResidentRecord head = fam == null ? null : head(fam);
        if (head != null && head.uuid.equals(r.owner())) return r;
        if (head == null) {
            BlockPos oldHome = r.home();
            boolean houseStands = s.buildings.stream().anyMatch(b -> b.anchor().equals(oldHome));
            if (houseStands) return r.owner() == null ? r : r.withOwner(null, r.home());
            // the house is gone: the nearest family without a pet takes it in, otherwise it waits by the hall
            BlockPos best = null;
            for (BlockPos h : families.keySet()) {
                if (hasPet(s, h)) continue;
                if (best == null || h.distSqr(oldHome) < best.distSqr(oldHome)) best = h;
            }
            if (best == null) return r.withOwner(null, s.center);
            fam = families.get(best);
            head = head(fam);
            if (head == null) return r.withOwner(null, best);
            r = r.withOwner(head.uuid, best);
        } else {
            r = r.withOwner(head.uuid, r.home());
        }
        if (e instanceof TamableAnimal pet && level.getEntity(head.uuid) instanceof LivingEntity owner) pet.setOwner(owner);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.pet_new_family",
                Component.translatable(r.nameKey()), head.profile.name()).withStyle(ChatFormatting.GRAY));
        return r;
    }

    static boolean hasPet(Settlement s, BlockPos house) {
        for (PetRecord p : s.pets) if (p.home().equals(house)) return true;
        return false;
    }

    static Predicate<ItemStack> food(PetRecord r) {
        return r.isDog() ? st -> st.is(ItemTags.MEAT) : st -> st.is(ItemTags.FISHES);
    }

    /** One fish (cat) or one piece of meat (dog) a day from the warehouse; without food the pet stays and never starves. */
    private static PetRecord feed(ServerLevel level, Settlement s, PetRecord r, int day) {
        if (r.lastFedDay() == day) return r;
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        if (Storage.take(storage, food(r), 1).isEmpty()) return r;
        if (r.owner() != null) for (ResidentRecord m : families(s).getOrDefault(r.home(), List.of()))
            if (level.getEntity(m.uuid) instanceof SettlerEntity se && se.isAlive()) se.addThought("pet_fed", Balance.PET_MOOD, 24000L);
        return r.withFed(day);
    }

    private static void adopt(ServerLevel level, Settlement s, Map<BlockPos, List<ResidentRecord>> families, int day) {
        int cap = Math.min(Balance.PET_MAX_TOWN, families.size() / 2 + (families.size() == 1 ? 1 : 0));
        for (Map.Entry<BlockPos, List<ResidentRecord>> e : families.entrySet()) {
            if (s.pets.size() >= cap) return;
            BlockPos house = e.getKey();
            String since = "pet_house_" + house.asLong();
            int first = s.stats.computeIfAbsent(since, k -> day);
            if (day - first < Balance.PET_MIN_DAYS || hasPet(s, house)) continue;
            Long grief = s.petGrief.get(Long.toString(house.asLong()));
            if (grief != null && grief >= day) continue;
            if (level.getRandom().nextInt(100) >= Balance.PET_CHANCE_PCT || !level.isLoaded(house)) continue;
            ResidentRecord head = head(e.getValue());
            if (head == null) continue;
            spawnPet(level, s, house, head, day, level.getRandom().nextInt(100) < Balance.PET_CAT_PCT ? PetRecord.CAT : PetRecord.DOG);
        }
    }

    /** Spawns and registers a pet at the house; returns it (null if the spawn failed). Public for tests. */
    public static @Nullable TamableAnimal spawnPet(ServerLevel level, Settlement s, BlockPos house, ResidentRecord head, int day, String kind) {
        BlockPos at = standSpot(level, house);
        EntityType<? extends TamableAnimal> type = PetRecord.DOG.equals(kind) ? net.minecraft.world.entity.EntityTypes.WOLF : net.minecraft.world.entity.EntityTypes.CAT;
        TamableAnimal pet = type.spawn(level, at, EntitySpawnReason.MOB_SUMMONED);
        if (pet == null) return null;
        int name = level.getRandom().nextInt(Math.max(1, Balance.PET_NAMES));
        pet.setTame(true, true);
        if (level.getEntity(head.uuid) instanceof LivingEntity owner) pet.setOwner(owner);
        pet.setPersistenceRequired();
        pet.addTag(TAG);
        PetRecord r = new PetRecord(pet.getUUID(), kind, name, house, head.uuid, day, -1, -1);
        pet.setCustomName(Component.translatable(r.nameKey()));
        configure(pet);
        s.pets.add(r);
        Component kindName = Component.translatable("pet.hearthholm.kind." + kind);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.pet_adopted", head.profile.name(),
                Component.translatable(r.nameKey()), kindName).withStyle(ChatFormatting.GREEN));
        for (ResidentRecord m : families(s).getOrDefault(house, List.of(head)))
            if (level.getEntity(m.uuid) instanceof SettlerEntity se && se.isAlive()) se.addThought("pet_new", Balance.PET_MOOD, 48000L);
        int n = s.stats.getOrDefault("pets_adopted", 0) + 1;
        s.stats.put("pets_adopted", n);
        if (n <= 3) Memorials.recordEvent(level, s, ChronicleEntry.KIND_PET,
                Component.translatable("chronicle.hearthholm.pet", head.profile.name(), Component.translatable(r.nameKey()), kindName), null);
        level.sendParticles(ParticleTypes.HEART, pet.getX(), pet.getY() + 0.8, pet.getZ(), 5, 0.3, 0.3, 0.3, 0.02);
        SettlementService.manager(level).setDirty();
        return pet;
    }

    private static BlockPos standSpot(ServerLevel level, BlockPos house) {
        for (int r = 0; r <= 3; r++)
            for (BlockPos p : BlockPos.betweenClosed(house.offset(-r, -1, -r), house.offset(r, 1, r))) {
                if (level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                        && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)) return p.immutable();
            }
        return house;
    }

    // ---- every second: guarding, raids, retreat, care ---------------------------------------------------------------

    static boolean raid(Settlement s) { return s.raid.phase == RaidState.ACTIVE; }

    /** The dog goes for a hostile mob near its house (or, in a raid, near the house or the owner); never while backing off. */
    private static void guard(ServerLevel level, Settlement s, PetRecord r, TamableAnimal pet) {
        if (!(pet instanceof Wolf dog) || retreating(dog)) return;
        LivingEntity cur = dog.getTarget();
        if (cur != null && cur.isAlive()) return;
        boolean raid = raid(s);
        int radius = raid ? Balance.PET_RAID_RADIUS : Balance.PET_GUARD_RADIUS;
        LivingEntity owner = r.owner() == null ? null : level.getEntity(r.owner()) instanceof LivingEntity le ? le : null;
        Mob best = null;
        double bd = Double.MAX_VALUE;
        for (Vec3 c : raid && owner != null ? List.of(Vec3.atCenterOf(r.home()), owner.position()) : List.of(Vec3.atCenterOf(r.home()))) {
            for (Mob m : level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(c, c).inflate(radius),
                    m -> m.isAlive() && m instanceof Enemy && !(m instanceof Creeper) && !(m instanceof SettlerEntity))) {
                double d = m.distanceToSqr(dog);
                if (d < bd) { bd = d; best = m; }
            }
        }
        if (best != null) dog.setTarget(best);
    }

    /** Below {@code PET_RETREAT_HP_PCT} the dog backs off until it has healed to {@code PET_RETURN_HP_PCT}. */
    public static boolean retreating(TamableAnimal pet) {
        float pct = pet.getHealth() * 100f / Math.max(1f, pet.getMaxHealth());
        boolean was = RETREATING.getOrDefault(pet.getUUID(), false);
        boolean now = was ? pct < Balance.PET_RETURN_HP_PCT : pct <= Balance.PET_RETREAT_HP_PCT;
        if (now != was) {
            if (now) RETREATING.put(pet.getUUID(), true);
            else RETREATING.remove(pet.getUUID());
        }
        return now;
    }

    /** A family member tends a wounded pet in spare time: +{@code PET_HEAL_AMOUNT} per visit, food from the warehouse speeds it up. */
    private static void tend(ServerLevel level, Settlement s, PetRecord r, TamableAnimal pet) {
        if (pet.getHealth() >= pet.getMaxHealth() || raid(s) || s.alarm) return;
        long now = level.getGameTime();
        if (now < NEXT_HEAL.getOrDefault(pet.getUUID(), 0L)) return;
        if (pet instanceof Wolf w && w.getTarget() != null && !retreating(pet)) return;   // still fighting
        for (ResidentRecord m : families(s).getOrDefault(r.home(), List.of())) {
            if (m.family.isChild() || Errands.busy(m.uuid) || !(level.getEntity(m.uuid) instanceof SettlerEntity se) || !se.isAlive()
                    || se.isSleeping() || se.isWorkTime() || se.distanceToSqr(pet) > 48 * 48) continue;
            NEXT_HEAL.put(pet.getUUID(), now + 200);   // retried if the walk fails
            Errands.assign(m.uuid, new Errands.Errand(KIND, List.of(pet.blockPosition()), "pet_heal", "pet_heal", 40,
                    (who, stop) -> heal(level, s, r, pet, who), now + 600, false));
            return;
        }
    }

    private static boolean heal(ServerLevel level, Settlement s, PetRecord r, TamableAnimal pet, SettlerEntity who) {
        if (!pet.isAlive() || who.distanceToSqr(pet) > 25) return false;
        boolean fed = !Storage.take(Storage.resolve(level, s.storagePositions()), food(r), 1).isEmpty();
        pet.heal(Balance.PET_HEAL_AMOUNT);
        who.swingArm(InteractionHand.MAIN_HAND);
        who.getLookControl().setLookAt(pet);
        level.sendParticles(ParticleTypes.HEART, pet.getX(), pet.getY() + 0.8, pet.getZ(), 3, 0.3, 0.2, 0.3, 0.02);
        NEXT_HEAL.put(pet.getUUID(), level.getGameTime() + (long) Balance.PET_HEAL_TICKS * (fed ? 1 : 2));
        return true;
    }

    // ---- entity hooks ------------------------------------------------------------------------------------------

    public static boolean isPet(Entity e) {
        return e instanceof TamableAnimal && e.entityTags().contains(TAG);
    }

    /** Swaps the vanilla follow-owner goal (it would teleport the pet into a mine) for {@link PetGoal}. */
    public static void configure(TamableAnimal pet) {
        var goals = ((MobAccessor) pet).hearthholm$goalSelector();
        goals.removeAllGoals(g -> g instanceof FollowOwnerGoal);
        if (goals.getAvailableGoals().stream().noneMatch(w -> w.getGoal() instanceof PetGoal))
            goals.addGoal(pet instanceof Wolf ? 1 : 6, new PetGoal(pet));
    }

    public static void onEntityLoad(Entity e, ServerLevel level) {
        if (isPet(e)) configure((TamableAnimal) e);
    }

    public static @Nullable Settlement townOf(ServerLevel level, UUID pet) {
        for (Settlement s : SettlementManager.get(level.getServer()).all())
            for (PetRecord r : s.pets) if (r.entity().equals(pet)) return s;
        return null;
    }

    public static @Nullable PetRecord record(Settlement s, UUID pet) {
        for (PetRecord r : s.pets) if (r.entity().equals(pet)) return r;
        return null;
    }

    /** Residents never hurt pets (arrows, sweeps, stray blows). */
    public static boolean allowDamage(LivingEntity victim, DamageSource src, float amount) {
        if (!isPet(victim)) return true;
        return !(src.getEntity() instanceof SettlerEntity) && !(src.getDirectEntity() instanceof SettlerEntity);
    }

    /** The pet died: the family grieves and takes no new pet for a while. */
    public static void onDeath(LivingEntity e, DamageSource src) {
        if (!isPet(e) || !(e.level() instanceof ServerLevel level)) return;
        Settlement s = townOf(level, e.getUUID());
        if (s == null) return;
        PetRecord r = record(s, e.getUUID());
        if (r == null) return;
        s.pets.remove(r);
        RETREATING.remove(e.getUUID());
        NEXT_HEAL.remove(e.getUUID());
        int day = (int) SettlementService.day(level);
        s.petGrief.put(Long.toString(r.home().asLong()), (long) day + Balance.PET_GRIEF_DAYS);
        List<ResidentRecord> fam = families(s).getOrDefault(r.home(), List.of());
        for (ResidentRecord m : fam)
            if (level.getEntity(m.uuid) instanceof SettlerEntity se && se.isAlive()) se.addThought("pet_lost", -4, 24000L * Balance.PET_GRIEF_DAYS);
        ResidentRecord head = r.owner() == null ? null : s.resident(r.owner());
        Component family = head != null ? head.profile.name() : s.displayName();
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.pet_lost", Component.translatable(r.nameKey()), family).withStyle(ChatFormatting.GRAY));
        SettlementService.manager(level).setDirty();
    }

    /** A player right-clicks a town pet with an empty hand: who it is, whose, fed today. */
    public static InteractionResult onUseEntity(Player player, Level lvl, InteractionHand hand, Entity entity, @Nullable EntityHitResult hit) {
        if (lvl.isClientSide() || hand != InteractionHand.MAIN_HAND || !isPet(entity) || !player.getMainHandItem().isEmpty()
                || !(lvl instanceof ServerLevel level)) return InteractionResult.PASS;
        Settlement s = townOf(level, entity.getUUID());
        PetRecord r = s == null ? null : record(s, entity.getUUID());
        if (r == null) return InteractionResult.PASS;
        ResidentRecord head = r.owner() == null ? null : s.resident(r.owner());
        Component family = head != null ? head.profile.name() : s.displayName();
        boolean fed = r.lastFedDay() == SettlementService.day(level);
        player.sendSystemMessage(Component.translatable("message.hearthholm.pet_info", Component.translatable(r.nameKey()),
                Component.translatable("pet.hearthholm.kind." + r.kind()), family,
                Component.translatable(fed ? "message.hearthholm.pet_fed" : "message.hearthholm.pet_hungry")));
        return InteractionResult.SUCCESS;
    }

    // ---- the pet's own movement goal -----------------------------------------------------------------------------

    /**
     * Follows the owner inside the town in daylight (not into a mine), otherwise walks back home and stays within
     * {@code PET_HOME_RADIUS}. A dog below its retreat threshold drops its target and runs home. Never teleports
     * towards the owner; only a pet stranded far from home (over 64 blocks) is put back by its door.
     */
    static final class PetGoal extends Goal {
        private final TamableAnimal pet;
        private int cooldown;

        PetGoal(TamableAnimal pet) {
            this.pet = pet;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        private boolean backingOff() { return pet instanceof Wolf && retreating(pet); }

        @Override
        public boolean canUse() {
            if (pet.isOrderedToSit() || pet.isPassenger() || pet.isLeashed()) return false;
            if (backingOff()) return true;
            if (pet instanceof Wolf w && w.getTarget() != null) return false;
            return --cooldown <= 0;
        }

        /** Only the retreat keeps running (it must hold off the melee goal); the rest is a one-shot path order. */
        @Override
        public boolean canContinueToUse() { return backingOff(); }

        @Override
        public boolean requiresUpdateEveryTick() { return true; }

        @Override
        public void start() {
            cooldown = 20;
            order();
        }

        @Override
        public void tick() {
            if (!backingOff()) return;
            pet.setTarget(null);
            if (pet.getNavigation().isDone() && (pet.tickCount & 15) == 0) order();
        }

        private void order() {
            if (!(pet.level() instanceof ServerLevel level)) return;
            Settlement s = townOf(level, pet.getUUID());
            PetRecord r = s == null ? null : record(s, pet.getUUID());
            if (r == null) return;
            BlockPos home = r.home();
            boolean back = backingOff();
            if (back) pet.setTarget(null);
            LivingEntity owner = r.owner() == null ? null : level.getEntity(r.owner()) instanceof LivingEntity le ? le : null;
            long t = Math.floorMod(level.getOverworldClockTime(), 24000L);
            boolean followOwner = !back && owner != null && owner.isAlive() && t < 12000
                    && s.contains(level.dimension(), owner.blockPosition())
                    && !(owner instanceof SettlerEntity se && (se.isMiner() || se.isSleeping()))
                    && owner.blockPosition().distSqr(home) < 64 * 64;
            if (followOwner) {
                if (pet.distanceToSqr(owner) > 36) pet.getNavigation().moveTo(owner, 1.1);
                return;
            }
            double d = pet.blockPosition().distSqr(home);
            if (d > 64 * 64) {
                BlockPos spot = standSpot(level, home);
                pet.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
                pet.getNavigation().stop();
            } else if (d > (long) Balance.PET_HOME_RADIUS * Balance.PET_HOME_RADIUS || (back && d > 4)) {
                pet.getNavigation().moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, back ? 1.5 : 1.0);
            }
        }
    }
}
