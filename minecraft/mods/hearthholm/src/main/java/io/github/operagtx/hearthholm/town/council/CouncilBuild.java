package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.settlement.ConstructionService;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.threat.RaidState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave S2: autonomous town council building planner. Picks a needed unlocked blueprint (beds, warehouse,
 * workshop, tavern/theatre), verifies a builder + warehouse materials, searches incrementally via {@link PlotFinder},
 * queues the project as a 1-day waiting ghost ({@code active = false, council = true}), and activates it on schedule
 * or when the player clicks Start Now / Cancel.
 */
public final class CouncilBuild {
    private record Need(Blueprint bp, String reason) {}

    private static final Map<UUID, Long> NO_BUILDER_DAY = new HashMap<>();
    private static final Map<UUID, Long> NO_MATERIALS_DAY = new HashMap<>();
    private static final Map<UUID, Long> NO_PLOT_DAY = new HashMap<>();

    private CouncilBuild() {}

    public static void reset() {
        NO_BUILDER_DAY.clear();
        NO_MATERIALS_DAY.clear();
        NO_PLOT_DAY.clear();
        PlotFinder.reset();
    }

    public static void session(ServerLevel level, Settlement st) {
        if (st.alarm || st.raid.phase != RaidState.NONE) return;

        long today = SettlementService.day(level);
        st.rejectedPlots.removeIf(rp -> today - rp.day() >= Balance.COUNCIL_REJECT_DAYS);

        // Activate waiting council proposal once notice time has elapsed
        BuildProject existing = findCouncilProject(st);
        if (existing != null) {
            if (!existing.active && existing.startAt > 0L && level.getOverworldClockTime() >= existing.startAt) {
                existing.active = true;
                existing.startAt = 0L;
                SettlementService.manager(level).setDirty();
                ConstructionService.syncBuildQueue(level, st);
                Blueprint bp = existing.blueprint();
                Council.decree(level, st, Council.Area.BUILD,
                        Component.translatable("council.hearthholm.build_start",
                                bp != null ? bp.label() : existing.blueprintId.getPath()),
                        false);
            }
            return;   // at most one council plan in the queue at a time
        }

        if (st.buildQueue.size() >= BuildProject.MAX_QUEUE) return;
        if (st.stats.getOrDefault("council_build_day", -1) == (int) today) return;

        Need need = pickNeed(level, st);
        if (need == null) return;
        Blueprint bp = need.bp();
        if (!BlueprintFacts.allowed(bp.id()) || isQueued(st, bp.id())) return;

        if (!hasBuilder(st)) {
            if (!Long.valueOf(today).equals(NO_BUILDER_DAY.get(st.id))) {
                NO_BUILDER_DAY.put(st.id, today);
                Council.decree(level, st, Council.Area.BUILD,
                        Component.translatable("council.hearthholm.build_no_builder", bp.label()), false);
            }
            return;
        }

        if (materialsPercent(level, st, bp) < Balance.COUNCIL_BUILD_MATERIALS_PERCENT) {
            if (!Long.valueOf(today).equals(NO_MATERIALS_DAY.get(st.id))) {
                NO_MATERIALS_DAY.put(st.id, today);
                Council.decree(level, st, Council.Area.BUILD,
                        Component.translatable("council.hearthholm.build_no_materials", bp.label()), false);
            }
            return;
        }

        PlotFinder.Result plot = PlotFinder.step(level, st, bp);
        if (plot.status() == PlotFinder.Status.FOUND && plot.origin() != null) {
            long startAt = level.getOverworldClockTime() + Balance.COUNCIL_BUILD_NOTICE_TICKS;
            BuildProject project = BuildProject.createCouncil(bp.id(), plot.origin(), plot.facing(), startAt);
            st.buildQueue.add(project);
            st.stats.put("council_build_day", (int) today);
            SettlementService.manager(level).setDirty();
            ConstructionService.syncBuildQueue(level, st);
            Council.decree(level, st, Council.Area.BUILD,
                    Component.translatable("council.hearthholm.build_propose",
                            bp.label(), plot.origin().getX(), plot.origin().getZ(),
                            Component.translatable("council.hearthholm.reason." + need.reason())),
                    true);
        } else if (plot.status() == PlotFinder.Status.EXHAUSTED) {
            if (!Long.valueOf(today).equals(NO_PLOT_DAY.get(st.id))) {
                NO_PLOT_DAY.put(st.id, today);
                Council.decree(level, st, Council.Area.BUILD,
                        Component.translatable("council.hearthholm.build_no_plot", bp.label()), false);
            }
        }
    }

    /** Server C2S action from Town Hall Council tab: arg 0 = start now, arg 1 = cancel & reject plot. */
    public static void handleAction(ServerLevel level, Settlement st, int arg) {
        BuildProject p = findWaitingCouncilProject(st);
        if (p == null) return;
        if (arg == 0) {
            startNow(level, st, p);
        } else if (arg == 1) {
            cancelAndReject(level, st, p);
        }
    }

    /** Called by {@link ConstructionService} when the player activates a waiting council project from the Hammer UI. */
    public static void onQueueStarted(ServerLevel level, Settlement st, BuildProject p) {
        if (!p.council) return;
        p.startAt = 0L;
        Blueprint bp = p.blueprint();
        Council.decree(level, st, Council.Area.BUILD,
                Component.translatable("council.hearthholm.build_started_now",
                        bp != null ? bp.label() : p.blueprintId.getPath()),
                false);
    }

    /** Called by {@link ConstructionService} when the player cancels a council project from the Hammer UI. */
    public static void onQueueRemoved(ServerLevel level, Settlement st, BuildProject p) {
        if (!p.council) return;
        rejectPlot(level, st, p.origin);
        PlotFinder.clear(st.id);
        Blueprint bp = p.blueprint();
        Council.decree(level, st, Council.Area.BUILD,
                Component.translatable("council.hearthholm.build_cancelled",
                        bp != null ? bp.label() : p.blueprintId.getPath()),
                false);
    }

    public static Component proposalLine(ServerLevel level, Settlement st) {
        BuildProject p = findWaitingCouncilProject(st);
        if (p == null) return Component.empty();
        Blueprint bp = p.blueprint();
        Component label = bp != null ? bp.label() : Component.literal(p.blueprintId.getPath());
        long left = Math.max(0L, p.startAt - level.getOverworldClockTime());
        int hours = (int) Math.max(1L, (left + 999L) / 1000L);
        return Component.translatable("council.hearthholm.proposal_line",
                label, p.origin.getX(), p.origin.getZ(), hours);
    }

    private static void startNow(ServerLevel level, Settlement st, BuildProject p) {
        p.active = true;
        p.startAt = 0L;
        SettlementService.manager(level).setDirty();
        ConstructionService.syncBuildQueue(level, st);
        Blueprint bp = p.blueprint();
        Council.decree(level, st, Council.Area.BUILD,
                Component.translatable("council.hearthholm.build_started_now",
                        bp != null ? bp.label() : p.blueprintId.getPath()),
                false);
    }

    private static void cancelAndReject(ServerLevel level, Settlement st, BuildProject p) {
        st.buildQueue.remove(p);
        rejectPlot(level, st, p.origin);
        PlotFinder.clear(st.id);
        SettlementService.manager(level).setDirty();
        ConstructionService.syncBuildQueue(level, st);
        Blueprint bp = p.blueprint();
        Council.decree(level, st, Council.Area.BUILD,
                Component.translatable("council.hearthholm.build_cancelled",
                        bp != null ? bp.label() : p.blueprintId.getPath()),
                false);
    }

    private static void rejectPlot(ServerLevel level, Settlement st, BlockPos pos) {
        st.rejectedPlots.add(0, new RejectedPlot(pos.immutable(), SettlementService.day(level)));
        while (st.rejectedPlots.size() > RejectedPlot.MAX_ENTRIES) {
            st.rejectedPlots.removeLast();
        }
    }

    public static @Nullable BuildProject findCouncilProject(Settlement st) {
        for (BuildProject p : st.buildQueue) {
            if (p.council) return p;
        }
        return null;
    }

    public static @Nullable BuildProject findWaitingCouncilProject(Settlement st) {
        for (BuildProject p : st.buildQueue) {
            // a council plan the player paused later (startAt == 0) is an ordinary paused project, not a waiting proposal
            if (p.council && !p.active && p.startAt > 0L) return p;
        }
        return null;
    }

    private static boolean isQueued(Settlement st, Identifier bpId) {
        for (BuildProject p : st.buildQueue) {
            if (p.blueprintId.equals(bpId)) return true;
        }
        return false;
    }

    private static boolean hasBuilder(Settlement st) {
        for (ResidentRecord r : st.residents) {
            if (r.profession.equals(Professions.BUILDER.id())) return true;
        }
        return false;
    }

    private static @Nullable Need pickNeed(ServerLevel level, Settlement st) {
        int tier = st.tier().index();

        // 1. Beds: freeBeds < 2 and room under resident cap
        if (st.freeBeds() < Balance.COUNCIL_FREE_BEDS_MIN && st.residents.size() < st.popCap()) {
            Blueprint best = null;
            int bestBeds = 0;
            for (String path : BlueprintFacts.HOUSING_ORDER) {
                Identifier id = Hearthholm.id(path);
                if (!BlueprintFacts.allowed(id) || !BlueprintLibrary.isUnlocked(id, tier, st.civic.unlocked)) continue;
                Blueprint bp = BlueprintLibrary.get(id);
                if (bp == null) continue;
                int beds = BlueprintFacts.beds(bp);
                if (beds > bestBeds) {
                    bestBeds = beds;
                    best = bp;
                }
            }
            if (best != null) return new Need(best, "beds");
        }

        // 2. Storage: >= 85% of warehouse container slots non-empty
        List<Container> boxes = Storage.resolve(level, st.storagePositions());
        if (!boxes.isEmpty()) {
            int totalSlots = 0, usedSlots = 0;
            for (Container c : boxes) {
                totalSlots += c.getContainerSize();
                for (int i = 0; i < c.getContainerSize(); i++) {
                    if (!c.getItem(i).isEmpty()) usedSlots++;
                }
            }
            if (totalSlots > 0 && usedSlots * 100 >= totalSlots * Balance.COUNCIL_STORAGE_FULL_PERCENT) {
                Blueprint wh = unlockedPlan(st, "warehouse");
                if (wh != null) return new Need(wh, "storage");
            }
        }

        // 3. Work: unemployed adults exist and no free non-combat openings
        if (!Council.idle(level, st).isEmpty() && Council.openings(level, st).isEmpty()) {
            for (BlueprintFacts.WorkshopPlan wp : BlueprintFacts.WORKSHOP_PLANS) {
                if (CraftPlanner.workshop(st, wp.kind()) != null) continue;
                Blueprint bp = unlockedPlan(st, wp.path());
                if (bp != null) return new Need(bp, "work");
            }
        }

        // 4. Leisure: tavern from Village (tier 2), theatre from Town (tier 3) when bard exists
        if (tier >= 2 && CraftPlanner.workshop(st, Workshop.TAVERN) == null) {
            Blueprint tavern = unlockedPlan(st, "tavern");
            if (tavern != null) return new Need(tavern, "leisure");
        }
        if (tier >= 3 && hasBard(st) && CraftPlanner.workshop(st, Workshop.THEATRE) == null) {
            Blueprint theatre = unlockedPlan(st, "theatre");
            if (theatre != null) return new Need(theatre, "leisure");
        }
        return null;
    }

    private static @Nullable Blueprint unlockedPlan(Settlement st, String path) {
        Identifier id = Hearthholm.id(path);
        if (!BlueprintFacts.allowed(id) || !BlueprintLibrary.isUnlocked(id, st.tier().index(), st.civic.unlocked)) {
            return null;
        }
        return BlueprintLibrary.get(id);
    }

    private static boolean hasBard(Settlement st) {
        for (ResidentRecord r : st.residents) {
            if (r.profession.equals(Professions.BARD.id())) return true;
        }
        return false;
    }

    /** Warehouse-only material coverage percent (0..100), honoring {@link Blueprint#accepts} without double counting. */
    public static int materialsPercent(ServerLevel level, Settlement st, Blueprint bp) {
        Map<Item, Integer> mats = bp.materials();
        if (mats.isEmpty()) return 100;
        Map<Item, Integer> pool = new LinkedHashMap<>();
        for (Container c : Storage.resolve(level, st.storagePositions())) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack stack = c.getItem(i);
                if (!stack.isEmpty()) pool.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        long totalNeed = 0, totalHave = 0;
        for (Map.Entry<Item, Integer> e : mats.entrySet()) {
            Item need = e.getKey();
            int req = e.getValue();
            totalNeed += req;
            int exact = Math.min(req, pool.getOrDefault(need, 0));
            if (exact > 0) {
                pool.computeIfPresent(need, (k, v) -> v - exact);
            }
            int have = exact;
            int rem = req - exact;
            if (rem > 0) {
                for (Map.Entry<Item, Integer> pe : pool.entrySet()) {
                    if (pe.getValue() <= 0 || pe.getKey() == need) continue;
                    if (!Blueprint.accepts(need, new ItemStack(pe.getKey()))) continue;
                    int take = Math.min(rem, pe.getValue());
                    pe.setValue(pe.getValue() - take);
                    have += take;
                    rem -= take;
                    if (rem == 0) break;
                }
            }
            totalHave += have;
        }
        return totalNeed == 0 ? 100 : (int) ((totalHave * 100L) / totalNeed);
    }
}
