package io.github.operagtx.hearthholm.world.capital;

import io.github.operagtx.hearthholm.platform.HhEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** Retire only actors created by this mod. Loading an old chunk after moving or rebuilding the capital
 * must not restore another set of guards, horses or display stands. Untagged livestock are never culled. */
final class CapitalActors {
    static final String STOCK = "hh_capital_stock", FAME = "hh_capital_fame", HORSE = "hh_capital_horse";
    private static final String GENERATION = "hh_capital_generation";

    private CapitalActors() {}

    static void init() {
        HhEvents.ENTITY_LOAD.register((entity, level) -> {
            if (level.dimension() == Level.OVERWORLD && managed(entity)) {
                retireIfStale(entity, CapitalState.get(level.getServer()));
            }
        });
    }

    static void add(ServerLevel level, Entity entity, int generation) {
        entity.getPersistentData().putInt(GENERATION, generation);
        level.addFreshEntity(entity);
    }

    private static boolean managed(Entity e) {
        var tags = e.entityTags();
        return tags.contains(CapitalFolk.TAG) || tags.contains(HORSE) || tags.contains(FAME) || tags.contains(STOCK);
    }

    private static void retireIfStale(Entity entity, CapitalState state) {
        int generation = entity.getPersistentData().getIntOr(GENERATION, 0);
        if (generation != state.generation && !(state.building && generation == state.attempt))
            entity.discard();
    }

    static void retireLoaded(ServerLevel level, @Nullable BlockPos origin, CapitalState state) {
        if (origin == null) return;
        var box = new AABB(origin).inflate(125, 90, 125);
        for (Entity e : level.getEntitiesOfClass(Entity.class, box, CapitalActors::managed)) retireIfStale(e, state);
    }
}
