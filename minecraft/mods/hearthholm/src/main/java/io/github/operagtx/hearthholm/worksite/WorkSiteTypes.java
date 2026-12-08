package io.github.operagtx.hearthholm.worksite;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.api.KeyedRegistry;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinePlanner;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;

import java.util.List;

public final class WorkSiteTypes {
    public static final KeyedRegistry<WorkSiteType> REGISTRY = new KeyedRegistry<>("work site");

    public static final Identifier CONSTRUCTION_ID = Hearthholm.id("construction");
    public static final Identifier MINE_ID = Hearthholm.id("mine");
    public static final Identifier FOREST_ID = Hearthholm.id("forest");
    public static final Identifier FARM_ID = Hearthholm.id("farm");
    public static final Identifier FISHING_ID = Hearthholm.id("fishing");
    public static final Identifier PATROL_ID = Hearthholm.id("patrol");
    public static final Identifier TERRITORY_ID = Hearthholm.id("territory");
    public static final Identifier HERD_ID = Hearthholm.id("herd");
    public static final Identifier APIARY_ID = Hearthholm.id("apiary");
    /** Wave W4: the herder's hunting grounds - drawn on a map; without one the herder never hunts. */
    public static final Identifier HUNT_ID = Hearthholm.id("hunt");
    public static final List<String> HERD_ANIMALS = List.of("cow", "sheep", "pig", "chicken", "rabbit", "horse", "donkey", "llama", "goat", "turtle", "fox", "panda", "wolf", "cat", "strider", "hoglin", "sniffer", "armadillo", "frog", "camel", "axolotl");

    private WorkSiteTypes() {}

    public static WorkSiteType get(Identifier id) {
        return REGISTRY.get(id).orElseThrow(() -> new IllegalStateException("Unknown work site " + id));
    }

    /** Wave L2: the outline of a drawn zone (y from {@code down} below to {@code up} above the block), else the old box. */
    private static AABB zoneOr(WorkSiteBlockEntity be, int down, int up, AABB fallback) {
        AABB zb = be.hasZone() ? be.zone().bounds(be.getBlockPos().getY() - down, be.getBlockPos().getY() + up) : null;
        return zb != null ? zb : fallback;
    }

    private static AABB around(BlockPos p, int r, int down, int up) {
        return new AABB(p.getX() - r, p.getY() - down, p.getZ() - r, p.getX() + r + 1, p.getY() + up, p.getZ() + r + 1);
    }

    public static void bootstrap() {
        REGISTRY.register(CONSTRUCTION_ID, new WorkSiteType(CONSTRUCTION_ID, Hearthholm.id("builder"), List.of(
                SiteOption.dynamic("blueprint", BlueprintLibrary::labelKeys),
                SiteOption.toggle("build", false),
                SiteOption.choice("stake", 0, "keep", "carry")), 0xF2B33D, be -> {
            Blueprint bp = BlueprintLibrary.byIndex(be.option("blueprint"));
            return bp == null ? null : bp.worldBox(be.getBlockPos(), be.facing());
        }));
        REGISTRY.register(MINE_ID, new WorkSiteType(MINE_ID, Hearthholm.id("miner"), List.of(
                SiteOption.choice("mode", 0, "spiral", "ladder", "tunnel"),
                SiteOption.range("bottom_y", -56, 316, 4, 40),   // wave G0: dig down to this world Y (old saves: marker Y - "depth")
                SiteOption.range("length", 8, 96, 8, 32),
                SiteOption.toggle("branches", true),
                SiteOption.toggle("torches", true),
                SiteOption.toggle("waste", false),   // wave R4: carry waste rock out too (off: it stays in the mine)
                SiteOption.toggle("ore_sense", true),   // R5: from level 3 the miner tunnels to ore he feels nearby
                SiteOption.choice("plan", 0, "auto", "drawn"),      // wave J3: automatic layout or the plan drawn on the map
                SiteOption.toggle("after", false),
                SiteOption.choice("direction", 0, "forward", "right", "left", "back", "all")), 0x9AA3AD, MinePlanner::previewBox));   // wave M2: which way the tunnel leaves the shared stair   // after: go back to the automatic layout when the drawn plan is done
        io.github.operagtx.hearthholm.zone.WorkZone.register(MINE_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.MINER);
        REGISTRY.register(FOREST_ID, new WorkSiteType(FOREST_ID, Hearthholm.id("lumberjack"), List.of(
                SiteOption.range("radius", 6, 24, 2, 12),
                SiteOption.toggle("replant", true),
                SiteOption.toggle("plant", true),
                SiteOption.range("log_limit", 0, 64, 1, 0)), 0x5FA04E, be -> {   // wave R1: stacks of logs kept, the rest becomes charcoal (0 = off)
            // wave J2: with a drawn zone the outline is the zone's bounding box
            AABB zb = be.hasZone() ? be.zone().bounds(be.getBlockPos().getY() - 1, be.getBlockPos().getY() + 10) : null;
            return zb != null ? zb : around(be.getBlockPos(), be.option("radius"), 1, 10);
        }));
        io.github.operagtx.hearthholm.zone.WorkZone.register(FOREST_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.LUMBERJACK);
        REGISTRY.register(FARM_ID, new WorkSiteType(FARM_ID, Hearthholm.id("farmer"), List.of(
                SiteOption.range("radius", 2, 8, 1, 4),
                SiteOption.choice("crop", 0, "auto", "wheat", "carrot", "potato", "beetroot"),
                SiteOption.toggle("till", true),
                SiteOption.range("seed_limit", 0, 128, 8, 64)), 0xD8C25A, be -> zoneOr(be, 1, 3, around(be.getBlockPos(), be.option("radius"), 1, 2))));
        io.github.operagtx.hearthholm.zone.WorkZone.register(FARM_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.FARMER);   // wave L2: 30 x 30
        REGISTRY.register(FISHING_ID, new WorkSiteType(FISHING_ID, Hearthholm.id("fisher"), List.of(
                SiteOption.toggle("keep_junk", false)), 0x4FA3C7, be -> zoneOr(be, 3, 2, around(be.getBlockPos(), 4, 2, 2))));
        io.github.operagtx.hearthholm.zone.WorkZone.register(FISHING_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.FISHER);   // wave L2: 10 x 10
        REGISTRY.register(PATROL_ID, new WorkSiteType(PATROL_ID, Hearthholm.id("guard"), List.of(
                SiteOption.range("wait", 5, 60, 5, 15),
                SiteOption.range("radius", 4, 24, 2, 8),
                SiteOption.choice("shift", 0, "always", "day", "night")), 0x6C7FD8, be -> around(be.getBlockPos(), be.option("radius"), 0, 3)));
        REGISTRY.register(TERRITORY_ID, new WorkSiteType(TERRITORY_ID, Hearthholm.id("warrior"), List.of(
                SiteOption.range("radius", 8, 48, 4, 16),
                SiteOption.choice("stance", 0, "patrol", "follow", "hold"),
                SiteOption.choice("shift", 0, "always", "day", "night")), 0xC9483C, be -> zoneOr(be, 1, 4, around(be.getBlockPos(), be.option("radius"), 0, 3))));
        io.github.operagtx.hearthholm.zone.WorkZone.register(TERRITORY_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.WARRIOR);   // wave L2: 50 x 50
        REGISTRY.register(HERD_ID, new WorkSiteType(HERD_ID, Hearthholm.id("herder"), List.of(
                SiteOption.choice("animal", 0, HERD_ANIMALS.toArray(String[]::new)),
                SiteOption.range("herd_limit", 0, 32, 1, 4)), 0xB89A43, be ->
                zoneOr(be, 6, 12, around(be.getBlockPos(), 8, 2, 6))));
        io.github.operagtx.hearthholm.zone.WorkZone.register(HERD_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.HERDER);
        REGISTRY.register(APIARY_ID, new WorkSiteType(APIARY_ID, Hearthholm.id("beekeeper"), List.of(
                SiteOption.range("bee_limit", 2, 24, 1, 12)), 0xE8B931, be ->
                zoneOr(be, 6, 12, around(be.getBlockPos(), 16, 4, 8))));
        io.github.operagtx.hearthholm.zone.WorkZone.register(APIARY_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.APIARY);
        REGISTRY.register(HUNT_ID, new WorkSiteType(HUNT_ID, Hearthholm.id("herder"), List.of(), 0x8A5A2B, be ->
                zoneOr(be, 8, 16, around(be.getBlockPos(), 6, 2, 4))));
        io.github.operagtx.hearthholm.zone.WorkZone.register(HUNT_ID, io.github.operagtx.hearthholm.zone.WorkZone.Spec.HUNT);   // wave W4: 128 x 128 blocks
    }
}
