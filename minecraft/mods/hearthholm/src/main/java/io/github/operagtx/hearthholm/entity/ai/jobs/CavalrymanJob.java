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
    private long nextLeadFetch;

    public CavalrymanJob(SettlerEntity settler) {
        super(settler);
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        Settlement st = s.settlement();
        long now = s.level().getGameTime();
        if (st != null && !s.isPassenger() && s.getTarget() == null) {
            if (s.tetheredHorseId() != null && s.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                if (sl.getEntity(s.tetheredHorseId()) instanceof Horse owned && owned.isAlive() && !owned.isVehicle()) {
                    s.setStatus("mounting");
                    return new Cavalry.MountHorseTask(owned, true);
                }
                s.clearTetheredHorse();
            }
            // Fetch a Lead on foot BEFORE mounting so narrow 1-block warehouse doors never block the horse
            if (!s.has(Items.LEAD) && now >= nextLeadFetch) {
                net.minecraft.core.BlockPos leadChest = findWith(storage(), x -> x.is(Items.LEAD));
                if (leadChest != null) {
                    nextLeadFetch = now + 400;
                    s.setStatus("fetching_lead");
                    return new Cavalry.FetchLeadTask(leadChest);
                }
                nextLeadFetch = now + 400;
            }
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
        // If already mounted (e.g. loaded from an older save without a Lead), dismount near chest to pick up a Lead
        if (st != null && s.isCavalryMounted() && s.getTarget() == null && !s.has(Items.LEAD) && now >= nextLeadFetch) {
            nextLeadFetch = now + 400;
            net.minecraft.core.BlockPos leadChest = findWith(storage(), x -> x.is(Items.LEAD));
            if (leadChest != null) {
                s.setStatus("fetching_lead");
                return new Cavalry.FetchLeadTask(leadChest);
            }
        }
        return super.next(s);
    }

    /** Profession change or leaving: dismount and release tethered horse cleanly so it reverts to normal AI. */
    @Override
    public void release(SettlerEntity settler) {
        Cavalry.dismount(settler);
        if (settler.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            Cavalry.releaseTetheredHorse(sl, settler, true);
        }
        super.release(settler);
    }
}
