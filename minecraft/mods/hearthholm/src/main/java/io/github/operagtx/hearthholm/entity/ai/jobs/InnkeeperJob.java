package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The Innkeeper (Трактирщик):
 * - By day, fulfills stock orders configured in the Tavern Keg menu (baking Honey Pies from
 *   honeycomb + wheat + eggs, brewing Mead/Ale/Cider/Herbal Tea, etc.) and deposits the goods
 *   into the warehouse via StoragePlanner.
 * - When all Tavern orders are stocked, keeps the tavern tidy behind the keg.
 * - In the evening, TavernActivity takes over to serve guests gathered in the tavern.
 */
public final class InnkeeperJob extends CrafterJob {
    public InnkeeperJob(SettlerEntity settler) {
        super(settler, Workshop.TAVERN);
    }

    @Override
    protected Task idleTask(SettlerEntity s, BlockPos station) {
        s.setStatus("tavern_prep");
        if (s.blockPosition().distSqr(station) > 25) return MoveTo.block(station, 3);
        return new Wait(200, Vec3.atCenterOf(station));
    }
}
