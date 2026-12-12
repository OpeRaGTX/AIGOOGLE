package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.party.Party;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * War-horn party: follow the leader (teleporting when more than 24 blocks behind or in another dimension), eat from
 * the own pockets or the leader's off hand when hungry, no settlement work. Fighting is done by the combat goals,
 * which pre-empt this activity whenever there is a target.
 */
public final class PartyActivity implements Activity {
    private final SettlerEntity s;
    private io.github.operagtx.hearthholm.entity.ai.Task mountTask;
    private int repath, chew, bubble, mountCooldown;
    /** Wave R2: a miner who came along with the "With me!" button has its own little jobs on the way. */
    private final io.github.operagtx.hearthholm.party.MinerCompanion miner = new io.github.operagtx.hearthholm.party.MinerCompanion();

    public PartyActivity(SettlerEntity s) { this.s = s; }

    @Override
    public boolean wants() {
        return s.partyOwner() != null && !s.isLeaving() && s.hasArrived();
    }

    @Override
    public void start() {
        if (s.isSleeping()) s.stopSleeping();
        mountTask = null;
        repath = 0;
        chew = 0;
        mountCooldown = 0;
        bubble = 200 + s.getRandom().nextInt(400);
    }

    private static boolean food(ItemStack st) {
        return !st.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(st) && Storage.isFood(st);
    }

    @Override
    public boolean tick() {
        if (s.partyOwner() == null || !(s.level() instanceof ServerLevel level)) return false;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(s.partyOwner());
        if (owner == null) {
            s.setStatus("party_waiting");
            s.getNavigation().stop();
            return true;
        }
        if (owner.level() != level) {
            Party.teleportNear(s, owner);
            return true;
        }
        double d = Math.sqrt(s.distanceToSqr(owner));
        if (d > 24) {
            Party.teleportNear(s, owner);
            return true;
        }
        if (s.food() < 8 && eat(owner, d)) return true;
        if (io.github.operagtx.hearthholm.party.MinerCompanion.isMiner(s) && miner.tick(s, owner, level, d)) return true;
        // Cavalryman mounts a nearby saddled horse if available before escorting the party leader
        if (mountCooldown > 0) mountCooldown--;
        if (mountTask != null) {
            var ms = mountTask.tick(s);
            if (ms == io.github.operagtx.hearthholm.entity.ai.Task.Status.RUNNING) return true;
            mountTask.stop(s);
            mountTask = null;
            if (ms == io.github.operagtx.hearthholm.entity.ai.Task.Status.FAILED) mountCooldown = 120;
        } else if (mountCooldown == 0 && !s.isPassenger() && s.getTarget() == null
                && s.professionId().equals(io.github.operagtx.hearthholm.core.Professions.CAVALRYMAN_ID)) {
            var horse = io.github.operagtx.hearthholm.combat.Cavalry.findSaddledHorse(s, s.settlement(), 20);
            if (horse != null) {
                mountTask = new io.github.operagtx.hearthholm.combat.Cavalry.MountHorseTask(horse);
                return true;
            }
            mountCooldown = 80;
        }
        s.setStatus("party_with", owner.getName());
        if (d > 4.5) {
            if (--repath <= 0) {
                repath = 10;
                var mount = io.github.operagtx.hearthholm.combat.Cavalry.mountOf(s);
                double spd = mount != null
                        ? io.github.operagtx.hearthholm.combat.Cavalry.navSpeed(mount, d > 12 ? 1.0 : 0.75)
                        : (d > 12 ? 1.0 : 0.75) * s.moveFactor();
                s.getNavigation().moveTo(owner, spd);
            }
        } else {
            s.getNavigation().stop();
            if (s.tickCount % 60 == 0) s.getLookControl().setLookAt(owner, 30f, 30f);
        }
        if (--bubble <= 0) {
            bubble = 600 + s.getRandom().nextInt(900);
            s.say("party_idle");
        }
        return true;
    }

    private boolean eat(ServerPlayer owner, double d) {
        ItemStack food = ItemStack.EMPTY;
        for (ItemStack st : s.inventory().getItems()) if (food(st)) { food = st; break; }
        if (food.isEmpty() && d < 6 && food(owner.getOffhandItem())) food = owner.getOffhandItem();
        if (food.isEmpty()) return false;
        s.setStatus("eating");
        s.getNavigation().stop();
        if (++chew % 8 == 0) s.swingArm(InteractionHand.MAIN_HAND);
        if (chew >= 32) {
            chew = 0;
            s.eat(food.split(1));
            s.inventory().setChanged();
        }
        return true;
    }

    @Override
    public void stop() {
        miner.stop(s);
        if (mountTask != null) mountTask.stop(s);
        mountTask = null;
        s.getNavigation().stop();
    }
}
