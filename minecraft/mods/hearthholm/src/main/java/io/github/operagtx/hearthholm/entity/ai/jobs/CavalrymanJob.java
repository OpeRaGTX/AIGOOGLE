package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Wave L1+: the warrior's mounted promotion.
 *
 * <p>Prioritizes any free already-saddled horse in the settlement; if only unsaddled horses exist,
 * fetches a saddle from storage and saddles one. Once mounted, runs the full {@link WarriorJob}
 * patrol/escort/hold/loot loop directly on horseback (steering via {@link Cavalry}), and charges
 * enemies in combat via {@link io.github.operagtx.hearthholm.combat.CavalryChargeGoal}.
 */
public final class CavalrymanJob extends WarriorJob {
    public CavalrymanJob(SettlerEntity settler) {
        super(settler);
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st != null && !s.isPassenger() && s.getTarget() == null) {
            Horse horse = Cavalry.findHorse(s, st);
            if (horse != null) {
                if (!Cavalry.saddled(horse) && !s.has(Items.SADDLE)) {
                    Task fetch = fetch(x -> x.is(Items.SADDLE), 1, "fetching_saddle");
                    if (fetch != null) return fetch;
                } else {
                    s.setStatus("mounting");
                    return new Cavalry.MountHorseTask(horse);
                }
            }
        }
        return super.next(s);
    }

    /** Profession change or leaving: dismount cleanly so the horse reverts to a normal horse. */
    @Override
    public void release(SettlerEntity settler) {
        Cavalry.dismount(settler);
        super.release(settler);
    }
}
