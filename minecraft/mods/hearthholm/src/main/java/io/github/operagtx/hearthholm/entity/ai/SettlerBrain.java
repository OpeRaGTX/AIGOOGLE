package io.github.operagtx.hearthholm.entity.ai;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.activity.*;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * Picks the most important activity every second and ticks it. Activities are listed by
 * priority; a higher one interrupts a lower one, which simply restarts later.
 */
public final class SettlerBrain {
    private final SettlerEntity settler;
    private final List<Activity> activities;
    private Activity current;
    private int evalCooldown;
    private Job job;
    private Identifier jobFor;

    public SettlerBrain(SettlerEntity settler) {
        this.settler = settler;
        this.activities = List.of(
                new io.github.operagtx.hearthholm.town.infirmary.WoundedActivity(settler),   // INF1: lies in the infirmary cot
                new io.github.operagtx.hearthholm.town.tournament.TournamentActivity(settler),   // TRN1: on the arena
                new LeaveActivity(settler),
                new ArriveActivity(settler),
                new io.github.operagtx.hearthholm.world.capital.CapitalFolk.FolkActivity(settler),   // SPN3: folk of the royal capital
                new io.github.operagtx.hearthholm.world.village.ForeignVillageActivity(settler),
                new QuestActivity(settler),
                new io.github.operagtx.hearthholm.town.war.MarchActivity(settler),   // wave WAR2: raid campaign
                new PartyActivity(settler),
                new AlarmActivity(settler),
                new ShiftEndActivity(settler),
                new SleepActivity(settler),
                new EatActivity(settler),
                new MedicActivity(settler),
                new BarracksActivity(settler),
                new io.github.operagtx.hearthholm.town.cosy.CosyActivity(settler),   // wave U1: housewarming, lamps, pet care
                new SeasonFestivalActivity(settler),   // wave F1: the seasonal festival day
                new FestivalActivity(settler),
                new FairActivity(settler),
                new io.github.operagtx.hearthholm.entity.ai.activity.TheatreActivity(settler),   // wave B2: show night
                new io.github.operagtx.hearthholm.entity.ai.activity.GazetteReadActivity(settler),
                new TavernActivity(settler),
                new ChatActivity(settler),
                new MemorialVisitActivity(settler),
                new ChildPlayActivity(settler),
                new WorkActivity(settler),
                new IdleActivity(settler));
    }

    public Job job() {
        Identifier p = settler.professionId();
        if (job == null || !p.equals(jobFor)) {
            if (job != null) job.release(settler);
            job = io.github.operagtx.hearthholm.api.ProfessionModules.createJob(settler);
            jobFor = p;
        }
        return job;
    }

    public void onProfessionChanged() {
        pause();
        if (job != null) {
            job.release(settler);
            job = null;
        }
    }

    public void pause() {
        if (current != null) {
            current.stop();
            current = null;
        }
        evalCooldown = 0;
    }

    public void tick() {
        if (!(current instanceof AlarmActivity) && settler.skillState.treat(settler, false)) return;
        if (--evalCooldown <= 0) {
            evalCooldown = far() ? 40 : 20;   // PERF1: far from every player, choosing the next activity can wait twice as long
            for (Activity a : activities) {
                if (a == current) break;
                if (a.wants()) {
                    if (current != null) current.stop();
                    current = a;
                    current.start();
                    break;
                }
            }
        }
        // wave N2 root cause: vanilla restores the saved sleeping position after a chunk reload while this brain starts empty,
        // so a settler could keep the SLEEPING pose and walk off to work lying down. Only the sleep activity may hold a bed.
        if (settler.isSleeping() && !(current instanceof SleepActivity || current instanceof io.github.operagtx.hearthholm.world.village.ForeignVillageActivity)) {
            settler.stopSleeping();
            settler.setPose(net.minecraft.world.entity.Pose.STANDING);
        }
        if (current != null && !current.tick()) {
            current.stop();
            current = null;
            evalCooldown = 0;
        }
    }

    private boolean far;
    private int farCheckAt = Integer.MIN_VALUE;

    /**
     * PERF1: no player within {@code aiFarDistance}, no alarm, no foe: nobody sees how quickly this settler picks its next
     * activity. Only that choice slows down; walking, working and fighting tick as always. Rechecked every 2 seconds.
     */
    private boolean far() {
        if (settler.tickCount - farCheckAt >= 40 || settler.tickCount < farCheckAt) {
            farCheckAt = settler.tickCount;
            int d = io.github.operagtx.hearthholm.perf.ServerConfig.aiFarDistance;
            far = !settler.level().hasNearbyAlivePlayer(settler.getX(), settler.getY(), settler.getZ(), d);
        }
        if (!far || settler.getTarget() != null) return false;
        var t = settler.settlement();
        return t == null || !t.alarm;
    }

    public String currentActivity() {
        return current == null ? "none" : current.getClass().getSimpleName();
    }
}
