package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave P1: Weaver spare-time pasture assistance — when no herder is actively shearing,
 * fetches warehouse Shears and shears ready sheep over closed pen fences at 6-block reach
 * (never opens vanilla fence gates, Rule 4).
 */
public final class ShearHelp {
    private static final Map<UUID, Long> LAST_HELP = new HashMap<>();

    private ShearHelp() {}

    public static void reset() {
        LAST_HELP.clear();
    }

    public static @Nullable Task next(SettlerEntity weaver) {
        Settlement st = weaver.settlement();
        if (st == null || !(weaver.level() instanceof ServerLevel level)) return null;
        long now = level.getGameTime();
        if (now - LAST_HELP.getOrDefault(weaver.getUUID(), -1000L) < 40) return null;

        if (isHerderActivelyShearing(level, st)) return null;

        Sheep target = findReadySheep(level, weaver, st);
        if (target == null) return null;

        boolean hasShears = weaver.getMainHandItem().is(Items.SHEARS) || weaver.count(stack -> stack.is(Items.SHEARS)) > 0;
        if (!hasShears) {
            BlockPos chest = SpareTime.findWith(level, st.storagePositions(), weaver.blockPosition(), stack -> stack.is(Items.SHEARS));
            if (chest == null) return null;
            LAST_HELP.put(weaver.getUUID(), now);
            weaver.setStatus("fetching_tool");
            Task fetch = new ContainerTrip(chest, (s, c) -> {
                s.store(Storage.take(List.of(c), stack -> stack.is(Items.SHEARS), 1));
                s.equipFromPockets(stack -> stack.is(Items.SHEARS));
                s.setStatus("shearing_help");
            });
            return new Sequence(fetch, HerderJob.shearOverFenceTask(target));
        }

        LAST_HELP.put(weaver.getUUID(), now);
        weaver.setStatus("shearing_help");
        weaver.equipFromPockets(stack -> stack.is(Items.SHEARS));
        return HerderJob.shearOverFenceTask(target);
    }

    private static boolean isHerderActivelyShearing(ServerLevel level, Settlement st) {
        String shearText = Component.translatable("status.hearthholm.shearing").getString();
        for (ResidentRecord r : st.residents) {
            if (!r.profession.equals(Professions.HERDER.id())) continue;
            if (level.getEntity(r.uuid) instanceof SettlerEntity herder && herder.isAlive()
                    && !herder.isSleeping() && herder.isWorkTime()) {
                if (shearText.equals(herder.status().getString())) return true;
            }
        }
        return false;
    }

    private static @Nullable Sheep findReadySheep(ServerLevel level, SettlerEntity weaver, Settlement st) {
        List<Sheep> candidates = new ArrayList<>();
        for (Settlement.SiteRecord sr : st.sites) {
            if (!sr.type().equals(WorkSiteTypes.HERD_ID) || !level.isLoaded(sr.pos())) continue;
            if (level.getBlockEntity(sr.pos()) instanceof WorkSiteBlockEntity w && w.hasZone() && !w.zone().isEmpty()) {
                AABB zb = w.zone().bounds(sr.pos().getY() - 12, sr.pos().getY() + 12);
                if (zb != null) {
                    candidates.addAll(level.getEntitiesOfClass(Sheep.class, zb,
                            sh -> sh.isAlive() && sh.readyForShearing() && w.zone().containsColumn(sh.getBlockX(), sh.getBlockZ())));
                }
            } else {
                candidates.addAll(level.getEntitiesOfClass(Sheep.class, new AABB(sr.pos()).inflate(16, 8, 16),
                        sh -> sh.isAlive() && sh.readyForShearing()));
            }
        }
        if (candidates.isEmpty()) {
            candidates.addAll(level.getEntitiesOfClass(Sheep.class, new AABB(st.center).inflate(48, 12, 48),
                    sh -> sh.isAlive() && sh.readyForShearing()));
        }
        if (candidates.isEmpty()) return null;
        return Collections.min(candidates, Comparator.comparingDouble(weaver::distanceToSqr));
    }
}
