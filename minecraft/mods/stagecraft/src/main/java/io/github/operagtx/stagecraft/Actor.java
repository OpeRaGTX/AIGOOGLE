package io.github.operagtx.stagecraft;

import java.util.*;
import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;

public final class Actor extends PathfinderMob {
    private static final EntityDataAccessor<Integer> LOOK =
        SynchedEntityData.defineId(Actor.class, EntityDataSerializers.INT);
    Script script = new Script();
    BlockPos home = BlockPos.ZERO;
    final Director director = new Director(this);
    private int cursor, wait, cooldown;
    private LivingEntity target;
    private Vec3 destination;
    private boolean done;
    int revision;
    private static final Codec<Map<UUID,Integer>> BOOKMARKS =
        Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.intRange(0,Script.NODES-1));
    final Map<UUID,Integer> bookmarks = new HashMap<>();

    public Actor(EntityType<? extends Actor> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        for (var slot : List.of(EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD))
            setDropChance(slot, 0);
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(LOOK, 0);
    }
    public int look() { return entityData.get(LOOK); }
    void dress(Script s) {
        entityData.set(LOOK, s.look);
        hands(s.hand, s.offhand);
        setItemSlot(EquipmentSlot.HEAD, Stagecraft.prop(s.helmet));
    }
    void hands(String main, String off) {
        setItemSlot(EquipmentSlot.MAINHAND, Stagecraft.prop(main));
        setItemSlot(EquipmentSlot.OFFHAND, Stagecraft.prop(off));
    }
    void configure(Script s) {
        if (!Script.JSON.toJson(script.nodes).equals(Script.JSON.toJson(s.nodes))) bookmarks.clear();
        script = s;
        revision++;
        setCustomName(Component.literal(s.name));
        setCustomNameVisible(true);
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(s.hp);
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(s.damage);
        setHealth(s.hp);
        dress(s);
        resetMode();
    }
    void resetMode() {
        stopInPlace();
        setTarget(null);
        target = null;
        destination = null;
        cursor = wait = cooldown = 0;
        done = false;
        setDeltaMovement(Vec3.ZERO);
    }

    @Override protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p) {
            if (p.getItemInHand(hand).is(Stagecraft.WAND) && Stagecraft.author(p)) {
                if (!Wand.finish(p)) Protocol.editor(p, this);
            } else Protocol.interact(p, this);
        }
        return InteractionResult.SUCCESS;
    }
    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        return pose == Pose.CROUCHING ? EntityDimensions.scalable(.6f,1.5f).withEyeHeight(1.27f)
            : super.getDefaultDimensions(pose);
    }
    @Override public boolean isPushable() { return false; }
    @Override public void travel(Vec3 motion) {
        if (!director.playing()) super.travel(motion);
    }
    @Override protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (director.tick(level)) return;
        if (cooldown > 0) cooldown--;
        if (wait > 0) { wait--; return; }
        switch (script.mode) {
            case STILL -> getNavigation().stop();
            case ROAM -> roam(level);
            case PATROL -> patrol();
            case GUARD, HOSTILE, FOLLOW -> pursue(level);
        }
    }
    private void walk(Vec3 pos) {
        if (!getNavigation().isDone() && destination != null && destination.distanceToSqr(pos) < .6) return;
        destination = pos;
        if (!getNavigation().moveTo(pos.x, pos.y, pos.z, 0, script.speed / 100.0)) wait = 10;
    }
    private void roam(ServerLevel level) {
        if (!getNavigation().isDone()) return;
        int radius = script.range;
        for (int n = 0; n < 10; n++) {
            int x = random.nextInt(radius*2+1)-radius, z = random.nextInt(radius*2+1)-radius;
            if (x*x+z*z > radius*radius) continue;
            BlockPos pos = home.offset(x, 0, z);
            if (!level.hasChunkAt(pos)) continue;
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos feet = pos.above(dy);
                Vec3 goal = Vec3.atBottomCenterOf(feet);
                if (distanceToSqr(goal) > 2 && getNavigation().isStableDestination(feet)
                    && level.noBlockCollision(this, getBoundingBox().move(goal.subtract(position())))) {
                    walk(goal);
                    return;
                }
            }
        }
        wait = 10;
    }
    private void patrol() {
        if (done || script.route.isEmpty()) return;
        var pt = script.route.get(cursor);
        Vec3 goal = new Vec3(pt.x()+.5, pt.y(), pt.z()+.5);
        if (distanceToSqr(goal) > .85) { walk(goal); return; }
        getNavigation().stop();
        setYRot(pt.yaw());
        setYBodyRot(pt.yaw());
        setYHeadRot(pt.yaw());
        wait = pt.pause();
        if (++cursor >= script.route.size()) {
            done = !script.loop;
            cursor = 0;
        }
    }
    private boolean eligible(LivingEntity e) {
        if (e == null || e == this || !e.isAlive() || e.level() != level() || e.isSpectator()
            || distanceToSqr(e) > script.range * script.range) return false;
        return switch (script.mode) {
            case GUARD -> e instanceof Enemy && !(e instanceof Player)
                && e.distanceToSqr(Vec3.atBottomCenterOf(home)) <= script.range * script.range;
            case HOSTILE -> e instanceof Player p && !p.isCreative();
            case FOLLOW -> e instanceof Player p && (script.follow.isBlank()
                || p.getName().getString().equalsIgnoreCase(script.follow));
            default -> false;
        };
    }
    private void pursue(ServerLevel level) {
        if (!eligible(target)) {
            if (target != null) getNavigation().stop();
            target = null;
        }
        if (tickCount % 10 == 0 && (script.nearest || target == null)) {
            target = level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(script.range), this::eligible)
                .stream().min(Comparator.comparingDouble(e -> distanceToSqr(e))).orElse(null);
        }
        if (target == null) {
            Vec3 post = Vec3.atBottomCenterOf(home);
            if (script.returnHome && distanceToSqr(post) > .85) walk(post);
            else getNavigation().stop();
            return;
        }
        getLookControl().setLookAt(target, 30, 30);
        boolean follow = script.mode == Script.Mode.FOLLOW;
        if (follow ? distanceToSqr(target) > 4 : !isWithinMeleeAttackRange(target) || !hasLineOfSight(target)) {
            walk(target.position());
        } else {
            getNavigation().stop();
            if (!follow && cooldown == 0 && eligible(target)) {
                swingForAttack(InteractionHand.MAIN_HAND);
                doHurtTarget(level, target);
                cooldown = 20;
            }
        }
    }

    @Override protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.putString("Stagecraft", script.encode());
        out.putLong("Post", home.asLong());
        out.putInt("Waypoint", cursor);
        out.putBoolean("RouteDone", done);
        if (!bookmarks.isEmpty()) out.store("DialogueBookmarks",BOOKMARKS,bookmarks);
        director.save(out);
    }
    @Override protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        home = BlockPos.of(in.getLongOr("Post", blockPosition().asLong()));
        script = Script.decode(in.getStringOr("Stagecraft", script.encode()));
        cursor = Math.clamp(in.getIntOr("Waypoint", 0), 0, Math.max(0, script.route.size()-1));
        done = in.getBooleanOr("RouteDone", false);
        dress(script);
        bookmarks.clear();
        in.read("DialogueBookmarks",BOOKMARKS).ifPresent(bookmarks::putAll);
        director.load(in);
    }
    @Override public void onRemoval(RemovalReason reason) {
        if (level() instanceof ServerLevel) director.interrupt("NPC удалён или выгружен");
        super.onRemoval(reason);
    }
}
