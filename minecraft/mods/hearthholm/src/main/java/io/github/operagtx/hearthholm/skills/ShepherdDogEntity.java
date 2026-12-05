package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.goals.OpenFenceGateGoal;
import io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob;
import io.github.operagtx.hearthholm.settlement.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import java.util.*;

public final class ShepherdDogEntity extends TamableAnimal {
    UUID town;
    private UUID master;
    private int rest;
    private Animal quarry;
    private long huntUntil;
    private final Set<UUID> drops = new LinkedHashSet<>();
    private final Set<UUID> existing = new HashSet<>();
    private List<AABB> pens = List.of();

    public ShepherdDogEntity(EntityType<? extends TamableAnimal> type, Level level) {
        super(type,level);
        setPersistenceRequired();
        getNavigation().setCanOpenDoors(true);
    }
    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH,Balance.DOG_HEALTH).add(Attributes.ATTACK_DAMAGE,Balance.DOG_DAMAGE)
                .add(Attributes.FOLLOW_RANGE,64).add(Attributes.MOVEMENT_SPEED,.32);
    }
    @Override protected void registerGoals() {
        goalSelector.addGoal(0,new FloatGoal(this));
        goalSelector.addGoal(1,new OpenFenceGateGoal(this,true));
    }
    @Override public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob mate) { return null; }
    @Override public boolean isFood(ItemStack stack) { return false; }
    private net.minecraft.world.entity.animal.wolf.WolfSoundVariant.WolfSoundSet voice() {
        return registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WOLF_SOUND_VARIANT)
                .getOrThrow(net.minecraft.world.entity.animal.wolf.WolfSoundVariants.CLASSIC).value().adultSounds();
    }
    @Override public float getVoicePitch() { return .9f; }
    @Override protected net.minecraft.sounds.SoundEvent getAmbientSound() { return voice().ambientSound().value(); }
    @Override protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) { return voice().hurtSound().value(); }
    @Override public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        return rest == 0 && !(source.getEntity() instanceof SettlerEntity) && super.hurtServer(level,source,amount);
    }
    public boolean recover(ServerLevel level) {
        setHealth(1);
        rest = Balance.DOG_REST_TICKS;
        quarry = null;
        getNavigation().stop();
        setInSittingPose(true);
        if (master != null && level.getEntity(master) instanceof SettlerEntity e) {
            BlockPos home = e.bed() != null ? e.bed() : e.blockPosition();
            teleportTo(home.getX()+.5,home.getY()+1,home.getZ()+.5);
            SettlementService.notifyOwner(e,Component.translatable("message.hearthholm.dog_hurt",getName()));
        }
        return false;
    }
    public void bind(SettlerEntity e) {
        if (master != null && level() instanceof ServerLevel sl && sl.getEntity(master) instanceof SettlerEntity old) old.skillState.dog = null;
        master = e.getUUID(); town = e.settlementId(); e.skillState.dog = getUUID();
        setTame(true,true); setOwner(e); setInSittingPose(false);
    }
    public boolean belongsTo(SettlerEntity e) { return e.getUUID().equals(master); }
    public UUID townId() { return town; }
    @Override protected boolean isImmobile() {   // its town sleeps: the dog waits where it stands
        return super.isImmobile() || !level().isClientSide() && io.github.operagtx.hearthholm.settlement.Dormancy.asleep(town);
    }
    public boolean available(ServerLevel level) {
        var st = SettlementService.manager(level).byId(town);
        var rec = st == null || master == null ? null : st.resident(master);
        return rec == null || !rec.profession.getPath().equals("herder") || rec.family.retired()
                || level.getEntity(master) instanceof SettlerEntity e && (e.isLeaving() || !Perks.active(e,"herder_hunter"));
    }
    public boolean inPen(int x,int y,int z) {
        for (var pen : pens) if (pen.contains(x+.5,y+.5,z+.5)) return true;
        return false;
    }
    public void track(Animal target) {
        if (rest > 0) return;
        if (quarry != target) {
            existing.clear();
            for (var item : loot(target)) existing.add(item.getUUID());
        }
        quarry = target; huntUntil = level().getGameTime()+5;
    }
    private List<ItemEntity> loot(Animal animal) {
        return level().getEntitiesOfClass(ItemEntity.class,animal.getBoundingBox().inflate(Balance.DOG_FETCH_RADIUS),
                item -> item.isAlive() && product(item.getItem()));
    }
    private static boolean product(ItemStack st) {
        return HerderJob.meat(st) || st.is(Items.LEATHER) || st.is(Items.RABBIT_HIDE) || st.is(Items.FEATHER) || st.is(ItemTags.WOOL);
    }
    public boolean collect(Animal target) {
        if (quarry != target || rest > 0) return false;
        for (var item : loot(target)) if (!existing.contains(item.getUUID()) && item.tickCount < 10) drops.add(item.getUUID());
        quarry = null;
        return !drops.isEmpty();
    }
    private void walk(double x,double y,double z) {
        var dest = BlockPos.containing(x,y,z);
        if (getNavigation().isDone() || !dest.equals(getNavigation().getTargetPos())) getNavigation().moveTo(x,y,z,1.15);
    }
    private void waitAt(BlockPos at) {
        if (at != null && at.distSqr(blockPosition()) > 6) {
            setInSittingPose(false);
            walk(at.getX()+.5,at.getY(),at.getZ()+.5);
        } else { getNavigation().stop(); setInSittingPose(true); }
    }
    @Override protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        assist(level);
    }
    public void assist(ServerLevel level) {
        if (rest > 0) { setInSittingPose(true); if (--rest == 0) setHealth(getMaxHealth()); return; }
        if (tickCount % 5 != 0) return;
        var st = SettlementService.manager(level).byId(town);
        if (st != null && (tickCount % 40 == 0 || tickCount == 5)) pens = HerderJob.pens(level,st);
        if (st == null || master == null || !(level.getEntity(master) instanceof SettlerEntity e)
                || e.isLeaving() || !Perks.active(e,"herder_hunter")) { waitAt(st == null ? null : st.center); return; }
        if (e.isSleeping() || e.isSleepTime()) { waitAt(e.bed() == null ? st.center : e.bed()); return; }
        setInSittingPose(false);
        if (!getMainHandItem().isEmpty()) {
            if (distanceToSqr(e) <= 5) { e.store(getMainHandItem().copy()); setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); }
            else walk(e.getX(),e.getY(),e.getZ());
            return;
        }
        for (var it = drops.iterator(); it.hasNext();) {
            if (!(level.getEntity(it.next()) instanceof ItemEntity item) || !item.isAlive()) { it.remove(); continue; }
            if (distanceToSqr(item) <= 4) { setItemSlot(EquipmentSlot.MAINHAND,item.getItem().copy()); item.discard(); it.remove(); }
            else walk(item.getX(),item.getY(),item.getZ());
            return;
        }
        LivingEntity foe = e.getLastHurtByMob();
        if (!(foe instanceof Enemy) || !foe.isAlive() || foe.distanceToSqr(e)>16*16) foe = null;
        if (quarry != null && level.getGameTime() <= huntUntil && HerderJob.huntable(level,st,quarry)) foe = quarry;
        if (foe != null && !inPen(foe.blockPosition().getX(),foe.blockPosition().getY(),foe.blockPosition().getZ())) {
            if (distanceToSqr(foe) <= 4) { if (tickCount % 15 == 0) doHurtTarget(level,foe); }
            else walk(foe.getX(),foe.getY(),foe.getZ());
            return;
        }
        if (distanceToSqr(e)>24*24 && level.canSeeSky(e.blockPosition())) teleportTo(e.getX(),e.getY(),e.getZ());
        else if (distanceToSqr(e)>36) walk(e.getX(),e.getY(),e.getZ());
        else if (tickCount % 1200 == 0) e.addThought("good_dog",2,1200);
    }
    @Override public InteractionResult mobInteract(Player p,InteractionHand hand) {
        if (level() instanceof ServerLevel sl && master != null && sl.getEntity(master) instanceof SettlerEntity e)
            p.sendSystemMessage(Component.translatable("message.hearthholm.dog_info",getName(),e.getName()));
        return InteractionResult.SUCCESS;
    }
    @Override protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if (master != null) out.store("Herder",UUIDUtil.CODEC,master);
        if (town != null) out.store("DogTown",UUIDUtil.CODEC,town);
        out.putInt("Rest",rest); out.store("Fetch",UUIDUtil.CODEC.listOf(),List.copyOf(drops));
    }
    @Override protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        town = in.read("DogTown",UUIDUtil.CODEC).orElse(null);
        master = in.read("Herder",UUIDUtil.CODEC).orElse(null);
        rest = in.getIntOr("Rest",0); drops.clear(); drops.addAll(in.read("Fetch",UUIDUtil.CODEC.listOf()).orElse(List.of()));
    }
}
