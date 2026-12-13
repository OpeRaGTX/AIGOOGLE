package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.block.WorkshopBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.crafting.Workshop;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.*;

/** Wave S2: cached static facts (bed count, workshop roles, and council eligibility) per blueprint. */
public final class BlueprintFacts {
    public record Facts(int beds, Set<Workshop> workshops) {}
    public record WorkshopPlan(String path, Workshop kind) {}

    public static final List<String> HOUSING_ORDER = List.of(
            "small_house", "cottage", "family_house", "l_house", "townhouse", "farmhouse", "manor");

    public static final List<WorkshopPlan> WORKSHOP_PLANS = List.of(
            new WorkshopPlan("bakery", Workshop.KITCHEN),
            new WorkshopPlan("carpenter_shop", Workshop.CARPENTRY),
            new WorkshopPlan("smithy", Workshop.SMITHY),
            new WorkshopPlan("mason_yard", Workshop.MASONRY),
            new WorkshopPlan("herbalist_hut", Workshop.HERBALISM));

    private static final Set<String> FORBIDDEN = Set.of(
            "cathedral", "lighthouse", "great_forge", "founder_monument",
            "wall_section", "palisade_segment", "watchtower", "barracks", "town_hall",
            "harbor",           // wave T4: a pier needs the shore, only the player places it
            "union_monument",   // wave V1: shared Union Stone monument requires an agreed ally
            "pen_farm",          // wave U1
            "infirmary", "infirmary_2");   // INF1: the owner chooses where the cots go: the player brings the animals in, the council does not raise it

    private static final Map<Identifier, Facts> CACHE = new HashMap<>();

    private BlueprintFacts() {}

    public static synchronized Facts facts(Blueprint bp) {
        Facts cached = CACHE.get(bp.id());
        if (cached != null) return cached;
        int beds = 0;
        EnumSet<Workshop> workshops = EnumSet.noneOf(Workshop.class);
        for (int y = 0; y < bp.height(); y++) {
            for (int z = 0; z < bp.depth(); z++) {
                for (int x = 0; x < bp.width(); x++) {
                    BlockState s = bp.at(x, y, z);
                    if (s == null) continue;
                    if (s.getBlock() instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.FOOT) {
                        beds++;
                    }
                    if (s.getBlock() instanceof WorkshopBlock wb) {
                        workshops.add(wb.kind());
                    }
                }
            }
        }
        Facts f = new Facts(beds, Collections.unmodifiableSet(workshops));
        CACHE.put(bp.id(), f);
        return f;
    }

    public static int beds(Blueprint bp) {
        return facts(bp).beds();
    }

    public static Set<Workshop> workshops(Blueprint bp) {
        return facts(bp).workshops();
    }

    public static boolean allowed(Identifier id) {
        return !FORBIDDEN.contains(id.getPath());
    }
}
