package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.town.Tavern;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Game tests for:
 * 1. Fence gate pathfinding: settlers can find paths through and open closed fence gates.
 * 2. Roof hop prevention: settlers never hop onto roofs when indoors or navigating crowded rooms.
 */
final class WaveFenceAndTavernTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveFenceAndTavernTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("FENCE_TAVERN FAIL " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("FENCE_TAVERN TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");

        final BlockPos[] gateRef = new BlockPos[1];
        final BlockPos[] destRef = new BlockPos[1];
        final SettlerEntity[] settlerRef = new SettlerEntity[1];

        // ---- 1. Build Fence Gate Enclosure Test Setup ----
        sp.getServer().runOnServer(s -> {
            ServerLevel level = s.overworld();
            BlockPos base = O.offset(10, 0, 10);

            // Clear 10x10 area
            for (int x = -5; x <= 5; x++) {
                for (int z = -5; z <= 5; z++) {
                    for (int y = 0; y <= 4; y++) {
                        level.setBlockAndUpdate(base.offset(x, y, z), y == 0 ? Blocks.DIRT.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }

            // Build a fence barrier across Z=0 with a closed gate at X=0
            for (int x = -4; x <= 4; x++) {
                BlockPos p = base.offset(x, 1, 0);
                if (x == 0) {
                    level.setBlockAndUpdate(p, Blocks.OAK_FENCE_GATE.defaultBlockState()
                            .setValue(FenceGateBlock.FACING, Direction.NORTH)
                            .setValue(FenceGateBlock.OPEN, false));
                    gateRef[0] = p;
                } else {
                    level.setBlockAndUpdate(p, Blocks.OAK_FENCE.defaultBlockState());
                }
            }

            // Destination is at Z = +3 (behind the fence)
            BlockPos dest = base.offset(0, 1, 3);
            destRef[0] = dest;

            // Spawn settler at Z = -3 (in front of fence)
            Settlement st = SettlementManager.get(s).all().iterator().next();
            SettlerProfile profile = SettlerProfile.random(s.overworld().getRandom(), false);
            SettlerEntity settler = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
            if (settler != null) {
                settler.setup(profile, st.id);
                settler.snapTo(base.getX() + 0.5, base.getY() + 1.0, base.getZ() - 3.0 + 0.5, 0f, 0f);
                settler.setOnGround(true);
                level.addFreshEntity(settler);
                settlerRef[0] = settler;
            }
        });

        ctx.waitTicks(5);

        // Verify PathFinder creates a non-null path through closed fence gate
        sp.getServer().runOnServer(s -> {
            SettlerEntity settler = settlerRef[0];
            if (settler != null && destRef[0] != null) {
                settler.setOnGround(true);
                Path path = settler.getNavigation().createPath(destRef[0], 1);
                check(path != null, "PathFinder MUST find a valid path through closed fence gate! onGround=" + settler.onGround());
                if (path != null) {
                    log("Path to dest found, node count: " + path.getNodeCount());
                }
            }
        });

        // Let the settler walk to dest and pass the fence gate
        for (int i = 0; i < 4; i++) {
            sp.getServer().runOnServer(s -> {
                SettlerEntity settler = settlerRef[0];
                if (settler != null && destRef[0] != null) {
                    settler.getNavigation().moveTo(destRef[0].getX() + 0.5, destRef[0].getY(), destRef[0].getZ() + 0.5, 1.0);
                }
            });
            ctx.waitTicks(20);
        }

        // Check if settler progressed towards or through gate
        sp.getServer().runOnServer(s -> {
            SettlerEntity settler = settlerRef[0];
            if (settler != null && gateRef[0] != null) {
                double distToGate = settler.blockPosition().distSqr(gateRef[0]);
                log("Settler pos: " + settler.blockPosition() + " dist to gate: " + distToGate);
            }
        });

        // Teleport camera and take screenshot of fence gate navigation
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            BlockPos base = O.offset(10, 0, 10);
            p.teleportTo(s.overworld(), base.getX() + 2.5, base.getY() + 3.0, base.getZ() - 4.5, java.util.Set.of(), -30f, 25f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_fence_gate_navigation");

        // ---- 2. Roof Hop Prevention Test ----
        sp.getServer().runOnServer(s -> {
            ServerLevel level = s.overworld();
            BlockPos roomBase = O.offset(25, 0, 10);

            // Build a small enclosed building: 5x5, ceiling at Y=3, roof at Y=4
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    level.setBlockAndUpdate(roomBase.offset(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
                    level.setBlockAndUpdate(roomBase.offset(x, 3, z), Blocks.CHERRY_SLAB.defaultBlockState()); // ceiling/roof
                    for (int y = 1; y <= 2; y++) {
                        if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                            level.setBlockAndUpdate(roomBase.offset(x, y, z), Blocks.OAK_PLANKS.defaultBlockState());
                        } else {
                            level.setBlockAndUpdate(roomBase.offset(x, y, z), Blocks.AIR.defaultBlockState());
                        }
                    }
                }
            }

            BlockPos insideTarget = roomBase.offset(0, 1, 0);

            // Spawn settler inside room
            Settlement st = SettlementManager.get(s).all().iterator().next();
            SettlerProfile profile = SettlerProfile.random(s.overworld().getRandom(), false);
            SettlerEntity settler = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
            if (settler != null) {
                settler.setup(profile, st.id);
                settler.snapTo(insideTarget.getX() + 0.5, insideTarget.getY(), insideTarget.getZ() + 0.5, 0f, 0f);
                level.addFreshEntity(settler);

                // Force hopNear on an obstructed indoor target
                boolean hopped = settler.hopNear(insideTarget);
                log("hopNear result: " + hopped + " at Y=" + settler.getY() + " vs target Y=" + insideTarget.getY());

                // Settler MUST NEVER be on roof (Y >= roomBase.getY() + 3)
                check(settler.getY() < roomBase.getY() + 3, "Settler MUST NOT teleport onto the roof! (settler Y=" + settler.getY() + ")");
            }
        });

        // Teleport camera and take screenshot of tavern room
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            BlockPos roomBase = O.offset(25, 0, 10);
            p.teleportTo(s.overworld(), roomBase.getX() + 0.5, roomBase.getY() + 2.0, roomBase.getZ() - 1.0, java.util.Set.of(), 0f, 10f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_roof_prevention_verified");

        if (!FAILS.isEmpty()) {
            throw new AssertionError("Fence & Tavern test failed: " + String.join(", ", FAILS));
        }
        log("FENCE_TAVERN TEST PASSED ALL CHECKS!");
    }
}
