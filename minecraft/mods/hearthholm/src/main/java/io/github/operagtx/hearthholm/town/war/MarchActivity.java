package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Wave WAR2: a soldier on a raid campaign walks to the place {@link Armies} gives it (the slowest soldier leads,
 * the others keep their place in the formation), eats its rations when hungry and never goes back to town work.
 * Fighting is done by the combat goals, which pre-empt activities whenever there is a target.
 */
public final class MarchActivity implements Activity {
    private final SettlerEntity s;
    private int repath, chew, bubble;

    public MarchActivity(SettlerEntity s) { this.s = s; }

    @Override
    public boolean wants() {
        return s.onCampaign() && s.hasArrived() && !s.isLeaving();
    }

    @Override
    public void start() {
        if (s.isSleeping()) s.stopSleeping();
        repath = 0;
        bubble = 300 + s.getRandom().nextInt(600);
    }

    @Override
    public boolean tick() {
        if (!s.onCampaign() || !(s.level() instanceof ServerLevel level)) return false;
        WarState.Campaign c = WarState.get(level.getServer()).campaign(s.campaignId());
        if (c == null || !c.active()) {   // the campaign ended while this soldier was away (old save): back to town life
            s.joinCampaign(null);
            return false;
        }
        if (s.food() < 8 && eat()) return true;
        Armies.Goal g = Armies.goal(s.getUUID());
        s.setStatus(c.state == WarState.Campaign.RETURNING ? "war_return" : c.state == WarState.Campaign.ASSAULT ? "war_assault" : "war_march");
        if (g == null) {
            s.getNavigation().stop();
            return true;
        }
        double d2 = s.position().distanceToSqr(g.pos());
        if (d2 > (g.hold() ? 2.0 : 1.5) * (g.hold() ? 2.0 : 1.5)) {
            if (--repath <= 0 || s.getNavigation().isDone()) {
                repath = 10;
                s.getNavigation().moveTo(g.pos().x, g.pos().y, g.pos().z, g.speed() * s.moveFactor());
            }
        } else {
            s.getNavigation().stop();
        }
        if (--bubble <= 0) {
            bubble = 700 + s.getRandom().nextInt(900);
            s.say(c.state == WarState.Campaign.RETURNING ? "war_return" : "war_march");
        }
        return true;
    }

    private boolean eat() {
        ItemStack food = ItemStack.EMPTY;
        for (ItemStack st : s.inventory().getItems()) if (!st.isEmpty() && Storage.isFood(st)) { food = st; break; }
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
        s.getNavigation().stop();
    }
}
