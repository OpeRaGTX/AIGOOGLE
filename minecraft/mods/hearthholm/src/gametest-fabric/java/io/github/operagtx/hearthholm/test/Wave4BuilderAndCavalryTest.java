package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.combat.CavalryChargeGoal;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.mixin.MobAccessor;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave 4 (Telegram MSG 266 &amp; MSG 267):
 * <ol>
 *   <li><b>Builder roof &amp; chimney completion</b>: builds the top gable roof layers + chimney_cap of {@code cottage}
 *       from ground level without circling the house, plus verifies high-tower reach &amp; scaffold-hop fallback.</li>
 *   <li><b>Cavalryman mounting already-saddled horse</b>: ignores a closer unsaddled horse and immediately mounts a
 *       player-tamed already-saddled horse with zero saddles in pockets, both during daytime work AND during a
 *       dusk raid alarm ({@code AlarmActivity}).</li>
 *   <li><b>Cavalryman steering &amp; riding on horseback</b>: {@code SettlerBrainGoal} stays active while mounted;
 *       rides 18+ blocks across a yard and cleanly opens &amp; rides through a closed double {@code PalisadeGateBlock}
 *       without ever opening a nearby vanilla {@code FenceGateBlock}.</li>
 *   <li><b>Cavalryman mounted horse-ram (~2-block knockback), turnaround &amp; mainhand weapon combat</b>: charges a
 *       live-AI armored Husk with an iron sword in hand, knocks it back ~2 blocks on horse ram impact, deals real
 *       mainhand weapon damage (durability wear + {@code weaponHits >= 2}), rides past, turns around ({@code turns >= 1}),
 *       charges &amp; rams again ({@code strikes >= 2}), and kills the target while staying mounted.</li>
 * </ol>
 */
final class Wave4BuilderAndCavalryTest {
    private static final List<String> FAILS = new ArrayList<>();

    private Wave4BuilderAndCavalryTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("WAVE4 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static CavalryChargeGoal chargeGoal(SettlerEntity e) {
        for (var w : ((MobAccessor) e).hearthholm$goalSelector().getAvailableGoals()) {
            if (w.getGoal() instanceof CavalryChargeGoal g) return g;
        }
        return null;
    }

    private static void placeDoublePalisadeGate(ServerLevel sl, BlockPos westPos, BlockPos eastPos, Direction facing) {
        BlockState lBot = ModBlocks.PALISADE_GATE.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
                .setValue(DoorBlock.OPEN, false)
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
        BlockState lTop = lBot.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        BlockState rBot = ModBlocks.PALISADE_GATE.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
                .setValue(DoorBlock.OPEN, false)
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
        BlockState rTop = rBot.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        sl.setBlock(westPos, lBot, 2);
        sl.setBlock(westPos.above(), lTop, 2);
        sl.setBlock(eastPos, rBot, 2);
        sl.setBlock(eastPos.above(), rTop, 2);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE4 VERIFY TEST START");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        // =========================================================================
        // SCENARIO 1: Builder completes cottage roof ridge & chimney_cap without circling
        // =========================================================================
        final BlockPos[] cottageOrigin = new BlockPos[1];
        final SettlerEntity[] builderRef = new SettlerEntity[1];
        final BuildProject[] cottageProjRef = new BuildProject[1];
        final BlockPos[] chimneyPosRef = new BlockPos[1];
        final int[] remainingRoofBlocks = {0};

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            st.buildQueue.clear();
            st.alarm = false;

            BlockPos origin = O.offset(-24, 0, -24);
            cottageOrigin[0] = origin;

            // Flatten build yard covering all of NORTH-facing cottage footprint (extends into -Z!)
            for (int dx = -6; dx <= 14; dx++) {
                for (int dz = -14; dz <= 6; dz++) {
                    for (int dy = -2; dy <= -1; dy++) {
                        sl.setBlock(origin.offset(dx, dy, dz), Blocks.DIRT.defaultBlockState(), 2);
                    }
                    sl.setBlock(origin.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 14; dy++) {
                        sl.setBlock(origin.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            Blueprint cottage = BlueprintLibrary.get(Hearthholm.id("cottage"));
            check(cottage != null, "cottage blueprint must exist");
            List<Blueprint.BuildOp> ops = cottage.ops(origin, Direction.NORTH);

            // Stamp lower walls & interior up to y = origin.y + 4, leaving upper roof ridge + chimney + chimney_cap unbuilt!
            int roofSplitY = origin.getY() + 5;
            Map<Item, Integer> neededRoof = new LinkedHashMap<>();
            int unbuilt = 0;
            for (Blueprint.BuildOp op : ops) {
                if (op.clear()) continue;
                if (op.state().is(ModBlocks.CHIMNEY_CAP)) {
                    chimneyPosRef[0] = op.pos().immutable();
                }
                if (op.pos().getY() < roofSplitY) {
                    sl.setBlock(op.pos(), op.state(), 2);
                    if (op.companionPos() != null && op.companionState() != null) {
                        sl.setBlock(op.companionPos(), op.companionState(), 2);
                    }
                } else {
                    unbuilt++;
                    Item cost = Blueprint.cost(op.state());
                    if (cost != null) neededRoof.merge(cost, 1, Integer::sum);
                }
            }
            remainingRoofBlocks[0] = unbuilt;
            check(unbuilt >= 8, "Expected >= 8 upper roof/chimney blocks to build (got " + unbuilt + ")");
            check(chimneyPosRef[0] != null, "cottage blueprint must have a chimney_cap");

            BuildProject proj = new BuildProject(UUID.randomUUID(), cottage.id(), origin, Direction.NORTH, 0, true);
            st.buildQueue.add(proj);
            cottageProjRef[0] = proj;

            SettlerEntity builder = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            builder.setup(SettlerProfile.random(sl.getRandom()), st.id);
            builder.markArrived();
            builder.setFood(SettlerEntity.MAX_FOOD);
            builder.setProfession(Professions.BUILDER);
            builder.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
            builder.store(new ItemStack(Items.IRON_AXE));
            builder.store(new ItemStack(Items.IRON_SHOVEL));
            for (Map.Entry<Item, Integer> e : neededRoof.entrySet()) {
                builder.store(new ItemStack(e.getKey(), e.getValue() + 4));
            }
            // Place builder outside on ground level right beside the cottage wall, exactly like msg_266.jpg
            builder.setPos(origin.getX() - 1.5, origin.getY(), origin.getZ() - 3.5);
            sl.addFreshEntity(builder);
            builderRef[0] = builder;
            log("WAVE4 S1 setup: unbuiltRoofBlocks=" + unbuilt + " chimney=" + chimneyPosRef[0].toShortString()
                    + " builder=" + builder.blockPosition().toShortString());
        });

        sp.getConnection().waitForChunksRender();
        final boolean[] roofDone = {false};
        final double[] totalBuilderWalk = {0.0};
        final Vec3[] lastBuilderPos = {null};
        final String[] lastStatus = {""};

        for (int step = 0; step < 90; step++) {
            ctx.waitTicks(5);
            final int sNum = step;
            sp.getServer().runOnServer(server -> {
                SettlerEntity b = builderRef[0];
                if (lastBuilderPos[0] != null) {
                    totalBuilderWalk[0] += Math.hypot(b.getX() - lastBuilderPos[0].x, b.getZ() - lastBuilderPos[0].z);
                }
                lastBuilderPos[0] = b.position();
                String stStr = b.status().getString();
                if (!stStr.equals(lastStatus[0]) || sNum % 10 == 0) {
                    lastStatus[0] = stStr;
                    log("WAVE4 S1 trace step=" + sNum + " pos=" + b.blockPosition().toShortString()
                            + " walk=" + String.format("%.1f", totalBuilderWalk[0]) + " status='" + stStr + "'");
                }
                Settlement st = SettlementManager.get(server).all().iterator().next();
                if (!st.buildQueue.contains(cottageProjRef[0])) {
                    roofDone[0] = true;
                }
            });
            if (roofDone[0]) break;
        }

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity b = builderRef[0];
            BlockState cap = sl.getBlockState(chimneyPosRef[0]);
            log("WAVE4 S1 RESULT: roofDone=" + roofDone[0] + " chimneyPlaced=" + cap.is(ModBlocks.CHIMNEY_CAP)
                    + " walkDist=" + String.format("%.1f", totalBuilderWalk[0])
                    + " status='" + b.status().getString() + "' builderPos=" + b.blockPosition().toShortString());
            check(roofDone[0], "Builder did not finish cottage roof & chimney project cleanly!");
            check(cap.is(ModBlocks.CHIMNEY_CAP), "Cottage chimney_cap was NOT placed at " + chimneyPosRef[0].toShortString());
            check(totalBuilderWalk[0] < 80.0, "Builder circled the house excessively (" + String.format("%.1f", totalBuilderWalk[0]) + " blocks walked)");

            // Also verify high-tower scaffold-hop fallback (13 blocks high > BUILDER_REACH_VERTICAL_X10/10)
            BlockPos tallPeak = cottageOrigin[0].offset(12, 13, 4);
            sl.setBlock(tallPeak.below(2), Blocks.COBBLESTONE.defaultBlockState(), 2);
            check(!b.canReachForBuild(tallPeak), "13-block tall spire should initially be above ground reach");
            boolean hopped = b.hopNearBuild(tallPeak);
            check(hopped && b.canReachForBuild(tallPeak), "hopNearBuild must place builder within build reach of ultra-tall tower block");
            sl.setBlock(tallPeak.below(2), Blocks.AIR.defaultBlockState(), 2); // clean up sky test block before photo
            // Return builder beside the cottage front-side for a crisp screenshot
            b.teleportTo(cottageOrigin[0].getX() - 1.5, cottageOrigin[0].getY(), cottageOrigin[0].getZ() - 1.5);
            b.getNavigation().stop();

            ServerPlayer p = player(server);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(sl, cottageOrigin[0].getX() - 5.5, cottageOrigin[0].getY() + 3.2, cottageOrigin[0].getZ() + 3.5,
                    Set.of(), -135f, 14f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(170);
        ctx.takeScreenshot("hh_w4_01_builder_roof_complete");
        sp.getServer().runOnServer(server -> {
            if (builderRef[0] != null) builderRef[0].discard();
        });

        // =========================================================================
        // SCENARIO 2: Cavalryman mounts ALREADY-SADDLED horse (ignoring closer unsaddled horse + raid alarm test!)
        // =========================================================================
        final BlockPos[] arenaRef = new BlockPos[1];
        final SettlerEntity[] cavRef = new SettlerEntity[1];
        final Horse[] saddledHorseRef = new Horse[1];
        final Horse[] unsaddledHorseRef = new Horse[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            st.alarm = false;
            BlockPos arena = O.offset(8, 0, -28);
            arenaRef[0] = arena;

            // Build large flat 48x30 grass/stone arena inside settlement territory
            for (int dx = -6; dx <= 42; dx++) {
                for (int dz = -14; dz <= 14; dz++) {
                    sl.setBlock(arena.offset(dx, -2, dz), Blocks.DIRT.defaultBlockState(), 2);
                    sl.setBlock(arena.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 8; dy++) {
                        sl.setBlock(arena.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            SettlerEntity cav = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            cav.setup(SettlerProfile.random(sl.getRandom()), st.id);
            cav.markArrived();
            cav.setFood(SettlerEntity.MAX_FOOD);
            cav.setProfession(Professions.CAVALRYMAN);
            cav.setXp(Professions.CAVALRYMAN_ID, Balance.LEVEL_XP[4]);
            cav.refreshCombatStats();
            cav.setHealth(cav.getMaxHealth());
            cav.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            cav.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            cav.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            cav.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            cav.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
            // Deliberately ZERO saddles in pockets!
            cav.setPos(arena.getX() + 2.5, arena.getY(), arena.getZ() + 0.5);
            sl.addFreshEntity(cav);
            cavRef[0] = cav;

            // Closer horse: UNSADDLED (4 blocks away)
            Horse unsaddled = EntityTypes.HORSE.spawn(sl, arena.offset(6, 0, 2), EntitySpawnReason.SPAWN_ITEM_USE);
            unsaddled.setPersistenceRequired();
            unsaddledHorseRef[0] = unsaddled;

            // Slightly further horse: PLAYER-TAMED & ALREADY SADDLED (9 blocks away) — exact msg_267.jpg case!
            Horse saddled = EntityTypes.HORSE.spawn(sl, arena.offset(11, 0, -1), EntitySpawnReason.SPAWN_ITEM_USE);
            saddled.setPersistenceRequired();
            saddled.setTamed(true);
            saddled.setOwner(player(server));
            saddled.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            saddledHorseRef[0] = saddled;

            log("WAVE4 S2 setup: cav=" + cav.blockPosition().toShortString()
                    + " unsaddledHorse=" + unsaddled.blockPosition().toShortString()
                    + " saddledHorse=" + saddled.blockPosition().toShortString()
                    + " horseSaddled=" + Cavalry.saddled(saddled));
        });

        final boolean[] mountedSaddled = {false};
        for (int step = 0; step < 50; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                SettlerEntity cav = cavRef[0];
                if (cav.isCavalryMounted() && cav.getVehicle() == saddledHorseRef[0]) {
                    mountedSaddled[0] = true;
                }
            });
            if (mountedSaddled[0]) break;
        }

        sp.getServer().runOnServer(server -> {
            SettlerEntity cav = cavRef[0];
            Horse sh = saddledHorseRef[0];
            double sit = cav.getY() - sh.getY();
            log("WAVE4 S2a RESULT: mountedSaddled=" + mountedSaddled[0] + " sit=" + String.format("%.2f", sit)
                    + " status='" + cav.status().getString() + "' brainActivity=" + cav.brain().currentActivity());
            check(mountedSaddled[0], "Cavalryman did NOT mount the already-saddled horse (status=" + cav.status().getString() + ")");
            check(sit > 0.0 && sit < 1.0, "Cavalryman seat height out of bounds: " + sit);

            // Photo of mounted cavalryman on the already-saddled horse
            ServerPlayer p = player(server);
            p.teleportTo(server.overworld(), sh.getX() - 4.5, sh.getY() + 2.2, sh.getZ() + 4.5, Set.of(), -135f, 12f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_w4_02_cavalry_mounted_saddled");

        // S2b: Dismount and verify dusk RAID ALARM mounting (exact msg_267.jpg dusk + raid scenario!)
        sp.getServer().runCommand("time set 12200");
        sp.getServer().runOnServer(server -> {
            Settlement st = SettlementManager.get(server).all().iterator().next();
            SettlerEntity cav = cavRef[0];
            Horse sh = saddledHorseRef[0];
            Cavalry.dismount(cav);
            cav.teleportTo(arenaRef[0].getX() + 2.5, arenaRef[0].getY(), arenaRef[0].getZ() + 0.5);
            sh.teleportTo(arenaRef[0].getX() + 9.5, arenaRef[0].getY(), arenaRef[0].getZ() + 0.5);
            unsaddledHorseRef[0].discard();
            st.alarm = true;
        });
        final boolean[] remountedOnAlarm = {false};
        for (int step = 0; step < 50; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                SettlerEntity cav = cavRef[0];
                if (cav.isCavalryMounted() && cav.getVehicle() == saddledHorseRef[0]) {
                    remountedOnAlarm[0] = true;
                }
            });
            if (remountedOnAlarm[0]) break;
        }
        sp.getServer().runOnServer(server -> {
            Settlement st = SettlementManager.get(server).all().iterator().next();
            st.alarm = false;
            log("WAVE4 S2b RESULT (dusk raid alarm): remountedOnAlarm=" + remountedOnAlarm[0]
                    + " activity=" + cavRef[0].brain().currentActivity());
            check(remountedOnAlarm[0], "Cavalryman did NOT mount already-saddled horse during dusk raid alarm!");
        });
        sp.getServer().runCommand("time set 3000");

        // =========================================================================
        // SCENARIO 3: Mounted steering & movement (18-block ride through double PalisadeGate, vanilla FenceGate stays closed!)
        // =========================================================================
        final BlockPos[] vanillaGateRef = new BlockPos[1];
        final BlockPos[] rideDestRef = new BlockPos[1];
        final MoveTo[] rideTaskRef = new MoveTo[1];
        final Vec3[] rideStartRef = new Vec3[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos arena = arenaRef[0];
            SettlerEntity cav = cavRef[0];
            Horse sh = saddledHorseRef[0];

            // Build palisade wall across X = arena.x + 12 with a closed double PalisadeGate at z = 0..1
            // and a closed vanilla oak FenceGate beside it (must NEVER be opened by NPC!)
            for (int dz = -10; dz <= 10; dz++) {
                if (dz == 0 || dz == 1) continue;
                if (dz == 5) {
                    sl.setBlock(arena.offset(12, 0, dz), Blocks.OAK_FENCE_GATE.defaultBlockState()
                            .setValue(FenceGateBlock.FACING, Direction.EAST)
                            .setValue(FenceGateBlock.OPEN, false), 2);
                    vanillaGateRef[0] = arena.offset(12, 0, dz).immutable();
                    continue;
                }
                sl.setBlock(arena.offset(12, 0, dz), ModBlocks.PALISADE.defaultBlockState(), 2);
                sl.setBlock(arena.offset(12, 1, dz), ModBlocks.PALISADE.defaultBlockState(), 2);
            }
            placeDoublePalisadeGate(sl, arena.offset(12, 0, 0), arena.offset(12, 0, 1), Direction.EAST);

            sh.teleportTo(arena.getX() + 3.5, arena.getY(), arena.getZ() + 0.5);
            sh.getNavigation().stop();
            rideStartRef[0] = sh.position();
            rideDestRef[0] = arena.offset(22, 0, 0);
            rideTaskRef[0] = new MoveTo(Vec3.atBottomCenterOf(rideDestRef[0]), 2.5, 0.7).noHop();
        });

        final boolean[] brainActiveMounted = {false};
        final boolean[] steeredThroughGate = {false};
        final boolean[] openedVanillaGate = {false};
        final boolean[] tookMidRidePhoto = {false};

        for (int step = 0; step < 70; step++) {
            ctx.waitTicks(3);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                SettlerEntity cav = cavRef[0];
                Horse sh = saddledHorseRef[0];
                if (!cav.brain().currentActivity().equals("none")) {
                    brainActiveMounted[0] = true;
                }
                if (sl.getBlockState(vanillaGateRef[0]).getValue(FenceGateBlock.OPEN)) {
                    openedVanillaGate[0] = true;
                }
                if (!steeredThroughGate[0]) {
                    Task.Status st = rideTaskRef[0].tick(cav);
                    if (st == Task.Status.DONE || sh.getX() >= arenaRef[0].getX() + 18.5) {
                        steeredThroughGate[0] = true;
                    }
                }
            });
            if (!tookMidRidePhoto[0] && (steeredThroughGate[0] || step == 28)) {
                tookMidRidePhoto[0] = true;
                sp.getServer().runOnServer(server -> {
                    Horse sh = saddledHorseRef[0];
                    player(server).teleportTo(server.overworld(), sh.getX() + 5.0, sh.getY() + 3.0, sh.getZ() + 6.5,
                            Set.of(), 145f, 18f, false);
                });
                ctx.waitTicks(4);
                ctx.takeScreenshot("hh_w4_03_cavalry_steering_patrol");
            }
            if (steeredThroughGate[0] && tookMidRidePhoto[0]) break;
        }

        sp.getServer().runOnServer(server -> {
            Horse sh = saddledHorseRef[0];
            SettlerEntity cav = cavRef[0];
            double rodeDist = Math.hypot(sh.getX() - rideStartRef[0].x, sh.getZ() - rideStartRef[0].z);
            log("WAVE4 S3 RESULT: steeredThroughGate=" + steeredThroughGate[0]
                    + " rodeDist=" + String.format("%.1f", rodeDist)
                    + " brainActiveMounted=" + brainActiveMounted[0]
                    + " stillMounted=" + cav.isCavalryMounted()
                    + " openedVanillaGate=" + openedVanillaGate[0]);
            check(brainActiveMounted[0], "SettlerBrain MUST remain active while mounted on a horse!");
            check(steeredThroughGate[0] && rodeDist >= 14.0, "Cavalryman could not steer horse through palisade gate (rodeDist=" + String.format("%.1f", rodeDist) + ")");
            check(cav.isCavalryMounted(), "Cavalryman dismounted unexpectedly while riding");
            check(!openedVanillaGate[0], "Mounted cavalryman MUST NEVER open vanilla FenceGateBlock!");

            // Clear the test palisade wall for open combat arena in Scenario 4
            ServerLevel sl = server.overworld();
            BlockPos arena = arenaRef[0];
            for (int dz = -10; dz <= 10; dz++) {
                sl.setBlock(arena.offset(12, 0, dz), Blocks.AIR.defaultBlockState(), 2);
                sl.setBlock(arena.offset(12, 1, dz), Blocks.AIR.defaultBlockState(), 2);
            }
        });

        // =========================================================================
        // SCENARIO 4: Mounted Horse-Ram (~2-block knockback!), Turnaround, Re-Charge & Mainhand Weapon Strikes!
        // =========================================================================
        final Husk[] huskRef = new Husk[1];
        final int[] prevStrikes = {0};
        final Vec3[] huskPosAtRam = {null};
        final int[] kbMeasureTicks = {0};
        final double[] maxObservedKnockback = {0.0};
        final boolean[] tookCombatPhoto = {false};

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos arena = arenaRef[0];
            SettlerEntity cav = cavRef[0];
            Horse sh = saddledHorseRef[0];

            // Position mounted cavalryman on west side of open arena, fresh iron sword in mainhand
            sh.teleportTo(arena.getX() + 4.5, arena.getY(), arena.getZ() + 0.5);
            sh.getNavigation().stop();
            cav.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            cav.setHealth(cav.getMaxHealth());
            CavalryChargeGoal g = chargeGoal(cav);
            if (g != null) { g.strikes = 0; g.turns = 0; g.weaponHits = 0; }

            // Spawn a LIVE-AI armored Husk (45 HP, 0 knockback resistance, slow walk so knockback is purely measurable!)
            Husk h = EntityTypes.HUSK.spawn(sl, arena.offset(20, 0, 0), EntitySpawnReason.SPAWN_ITEM_USE);
            h.setPersistenceRequired();
            Objects.requireNonNull(h.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(45.0);
            Objects.requireNonNull(h.getAttribute(Attributes.KNOCKBACK_RESISTANCE)).setBaseValue(0.0);
            Objects.requireNonNull(h.getAttribute(Attributes.MOVEMENT_SPEED)).setBaseValue(0.12);
            h.setHealth(45.0f);
            h.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            h.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            huskRef[0] = h;
            cav.setTarget(h);

            // Place camera right alongside the charge lane for an action screenshot
            player(server).teleportTo(sl, arena.getX() + 18.0, arena.getY() + 3.2, arena.getZ() + 10.5, Set.of(), 170f, 15f, false);
        });

        final boolean[] huskKilled = {false};
        for (int step = 0; step < 260; step++) {
            ctx.waitTicks(2);
            sp.getServer().runOnServer(server -> {
                SettlerEntity cav = cavRef[0];
                Husk h = huskRef[0];
                CavalryChargeGoal g = chargeGoal(cav);
                if (g != null && g.strikes > prevStrikes[0] && h != null && h.isAlive()) {
                    prevStrikes[0] = g.strikes;
                    huskPosAtRam[0] = h.position();
                    kbMeasureTicks[0] = 5; // 5 * 2 = 10 ticks after impact
                } else if (kbMeasureTicks[0] > 0 && h != null && h.isAlive()) {
                    kbMeasureTicks[0]--;
                    double pushed = Math.hypot(h.getX() - huskPosAtRam[0].x, h.getZ() - huskPosAtRam[0].z);
                    if (pushed > maxObservedKnockback[0]) maxObservedKnockback[0] = pushed;
                }
                if (h == null || !h.isAlive()) {
                    huskKilled[0] = true;
                }
            });
            if (!tookCombatPhoto[0] && prevStrikes[0] >= 1) {
                tookCombatPhoto[0] = true;
                sp.getServer().runOnServer(server -> {
                    Horse sh = saddledHorseRef[0];
                    player(server).teleportTo(server.overworld(), sh.getX() + 2.0, sh.getY() + 2.8, sh.getZ() + 7.5, Set.of(), 165f, 16f, false);
                });
                ctx.waitTicks(2);
                ctx.takeScreenshot("hh_w4_04_cavalry_charge_ram");
            }
            if (huskKilled[0]) break;
        }

        sp.getServer().runOnServer(server -> {
            SettlerEntity cav = cavRef[0];
            CavalryChargeGoal g = chargeGoal(cav);
            int swordWear = cav.getMainHandItem().getDamageValue();
            int strikes = g == null ? -1 : g.strikes;
            int turns = g == null ? -1 : g.turns;
            int weaponHits = g == null ? -1 : g.weaponHits;
            log("WAVE4 S4 RESULT: huskKilled=" + huskKilled[0]
                    + " strikes=" + strikes + " turns=" + turns + " weaponHits=" + weaponHits
                    + " swordWear=" + swordWear
                    + " maxRamKnockback=" + String.format("%.2f", maxObservedKnockback[0]) + " blocks"
                    + " stillMounted=" + cav.isCavalryMounted());

            check(huskKilled[0], "Mounted cavalryman did NOT kill the armored Husk!");
            check(strikes >= 2, "Cavalryman must perform multiple horse rams (strikes=" + strikes + ")");
            check(turns >= 1, "Cavalryman must ride past and turn around for another charge (turns=" + turns + ")");
            check(weaponHits >= 2 && swordWear >= 2, "Cavalryman must attack with his mainhand weapon (weaponHits=" + weaponHits + ", swordWear=" + swordWear + ")");
            check(maxObservedKnockback[0] >= 1.35 && maxObservedKnockback[0] <= 3.2,
                    "Horse ram knockback out of ~2-block target range! Measured " + String.format("%.2f", maxObservedKnockback[0]));
            check(cav.isCavalryMounted(), "Cavalryman must stay mounted throughout combat!");

            if (huskRef[0] != null && huskRef[0].isAlive()) huskRef[0].discard();
            if (saddledHorseRef[0] != null) saddledHorseRef[0].discard();
            if (cavRef[0] != null) cavRef[0].discard();
        });

        log("WAVE4 VERIFY RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("Wave4BuilderAndCavalryTest failed: " + FAILS);
        }
    }
}
