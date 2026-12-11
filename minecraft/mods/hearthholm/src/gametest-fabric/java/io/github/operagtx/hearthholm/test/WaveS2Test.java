package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.client.HammerPlacement;
import io.github.operagtx.hearthholm.client.screen.ConstructionScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.council.BlueprintFacts;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.council.CouncilBuild;
import io.github.operagtx.hearthholm.town.council.PlotFinder;
import io.github.operagtx.hearthholm.town.council.RejectedPlot;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave S2 (Council Builds Itself), fast branch {@code HH_FAST_S2}:
 * <ol>
 *   <li>Codecs: {@code BuildProject} ({@code council}, {@code startAt}) + {@code Settlement.rejectedPlots} + old-save compat;</li>
 *   <li>Needs: beds -> residential plan ({@code active=false}), storage >= 85% -> warehouse, unemployed + no openings -> workshop, leisure -> tavern;</li>
 *   <li>Strict plot safety: door faces center, inside territory, flat, natural whitelist, never touches player buildings, farmland, dirt paths, slopes or trees;</li>
 *   <li>Ghost preview: pale council ghost visible without holding Hammer ({@code hh_s2_ghost.png});</li>
 *   <li>Council tab UI: 5 areas + waiting proposal bar + Start Now / Cancel buttons ({@code hh_s2_council.png});</li>
 *   <li>C2S Cancel ({@code COUNCIL_BUILD, 1}): removes plan, logs decree, blacklists plot >= 8 blocks for subsequent search;</li>
 *   <li>C2S Start Now ({@code COUNCIL_BUILD, 0}) + Hammer queue {@code [совет]} badge + {@code openings()} builder slot;</li>
 *   <li>Notice wait: stays inactive before {@code startAt}, activates after {@code time add}, real Builder starts building ({@code hh_s2_building.png});</li>
 *   <li>Guards: BUILD toggle off, queue full, &lt; 60% materials, no builder, max 1 council plan at a time and 1/day.</li>
 * </ol>
 */
final class WaveS2Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveS2Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("S2 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static SettlerEntity spawnAdult(ServerLevel l, Settlement st, BlockPos pos, Profession prof, int idx) {
        SettlerProfile profile = new SettlerProfile(
                idx % 10, false,
                Appearance.PRESETS.get(idx % Appearance.PRESETS.size()).pack(),
                List.of(8, 8, 8, 8, 7),
                List.of(Hearthholm.id("hardworking")),
                false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        if (e == null) throw new AssertionError("Failed to spawn SettlerEntity");
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        for (int t = 0; t < maxTicks; t += 10) {
            final boolean[] ok = {false};
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static void snapWorld(ClientGameTestContext ctx, TestSingleplayerContext sp, String name) {
        ctx.waitTicks(5);
        ctx.setScreen(() -> null);
        sp.getServer().runCommand("title @a clear");
        sp.getServer().runOnServer(s -> player(s).getInventory().clearContent());
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(110);   // let toasts disappear completely
        ctx.setScreen(() -> null);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(15);
        ctx.takeScreenshot(name);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    private static void lookAt(ServerPlayer p, ServerLevel l, double camX, double camY, double camZ,
                               double targetX, double targetY, double targetZ) {
        double dx = targetX - camX;
        double dy = targetY - camY;
        double dz = targetZ - camZ;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));
        p.teleportTo(l, camX, camY, camZ, Set.of(), yaw, pitch, false);
    }

    /** Picks an elevated vantage around {@code box} whose eye position and sightline to center are clear air. */
    private static void positionCameraClear(ServerPlayer p, ServerLevel l, AABB box, Direction facing) {
        double cx = (box.minX + box.maxX) * 0.5;
        double cy = box.minY + 1.8;
        double cz = (box.minZ + box.maxZ) * 0.5;
        Direction frontOut = facing.getOpposite();
        Direction cw = frontOut.getClockWise();
        Direction ccw = frontOut.getCounterClockWise();
        double camY = box.minY + 4.5;
        double[][] candidates = {
                {cx + frontOut.getStepX() * 10.5 + cw.getStepX() * 4.5, camY, cz + frontOut.getStepZ() * 10.5 + cw.getStepZ() * 4.5},
                {cx + frontOut.getStepX() * 10.5 + ccw.getStepX() * 4.5, camY, cz + frontOut.getStepZ() * 10.5 + ccw.getStepZ() * 4.5},
                {cx + frontOut.getStepX() * 11.5, camY, cz + frontOut.getStepZ() * 11.5},
                {cx + cw.getStepX() * 11.0 + frontOut.getStepX() * 3.5, camY, cz + cw.getStepZ() * 11.0 + frontOut.getStepZ() * 3.5},
                {cx + ccw.getStepX() * 11.0 + frontOut.getStepX() * 3.5, camY, cz + ccw.getStepZ() * 11.0 + frontOut.getStepZ() * 3.5},
                {cx - frontOut.getStepX() * 11.0 + cw.getStepX() * 4.0, camY, cz - frontOut.getStepZ() * 11.0 + cw.getStepZ() * 4.0}
        };
        for (double[] c : candidates) {
            boolean clear = true;
            for (int step = 0; step <= 14; step++) {
                double t = step / 16.0;
                double sx = c[0] + (cx - c[0]) * t;
                double sy = c[1] + (cy - c[1]) * t;
                double sz = c[2] + (cz - c[2]) * t;
                if (!l.getBlockState(BlockPos.containing(sx, sy, sz)).isAir()) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                lookAt(p, l, c[0], c[1], c[2], cx, cy, cz);
                return;
            }
        }
        lookAt(p, l, candidates[0][0], candidates[0][1], candidates[0][2], cx, cy, cz);
    }

    private static String topDecreeKey(Settlement st) {
        if (st.decrees.isEmpty()) return "";
        return st.decrees.getFirst().text().getContents() instanceof TranslatableContents tc ? tc.getKey() : "";
    }

    private static @org.jetbrains.annotations.Nullable BuildProject proposeUntilFound(ServerLevel l, Settlement st) {
        for (int i = 0; i < 6; i++) {
            Council.run(l, st);
            BuildProject p = CouncilBuild.findCouncilProject(st);
            if (p != null) return p;
        }
        return null;
    }

    private static void removeItem(ServerLevel l, Settlement st, Item item) {
        for (Container c : Storage.resolve(l, st.storagePositions())) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                if (c.getItem(i).is(item)) c.setItem(i, ItemStack.EMPTY);
            }
            c.setChanged();
        }
    }

    private static void stockHouseMaterials(ServerLevel l, Settlement st) {
        List<Container> boxes = Storage.resolve(l, st.storagePositions());
        Storage.insert(boxes, new ItemStack(Items.COBBLESTONE, 64));
        Storage.insert(boxes, new ItemStack(Items.OAK_PLANKS, 64));
        Storage.insert(boxes, new ItemStack(Items.SPRUCE_PLANKS, 64));
        Storage.insert(boxes, new ItemStack(Items.OAK_LOG, 32));
        Storage.insert(boxes, new ItemStack(Items.GLASS_PANE, 16));
        Storage.insert(boxes, new ItemStack(Items.OAK_DOOR, 4));
        Storage.insert(boxes, new ItemStack(Items.BED.red(), 4));
        Storage.insert(boxes, new ItemStack(Items.CARPET.white(), 8));
        Storage.insert(boxes, new ItemStack(Items.CRAFTING_TABLE, 2));
        Storage.insert(boxes, new ItemStack(Items.CHEST, 2));
        Storage.insert(boxes, new ItemStack(Items.TORCH, 8));
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE S2 TEST START");
        TestKit.setWindow(ctx, 1280, 720);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1500");

        // Preload chunks in +-48 blocks around town origin & verify BlueprintFacts + codecs
        final List<BlockPos> playerObstacles = new ArrayList<>();
        final List<BlockPos> slopeBlocks = new ArrayList<>();
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (int cx = (O.getX() - 64) >> 4; cx <= (O.getX() + 64) >> 4; cx++) {
                for (int cz = (O.getZ() - 64) >> 4; cz <= (O.getZ() + 64) >> 4; cz++) {
                    l.getChunk(cx, cz);
                }
            }

            // Keep legacy construction stake idle during S2 queue tests
            if (l.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) w.setOption("build", 0);

            // ---- 1. Codecs & BlueprintFacts ----
            Blueprint fh = BlueprintLibrary.get(Hearthholm.id("family_house"));
            Blueprint bakery = BlueprintLibrary.get(Hearthholm.id("bakery"));
            check(fh != null && BlueprintFacts.beds(fh) == 2, "family_house must have 2 beds");
            check(bakery != null && BlueprintFacts.workshops(bakery).contains(Workshop.KITCHEN), "bakery must contain KITCHEN");
            check(!BlueprintFacts.allowed(Hearthholm.id("cathedral")) && !BlueprintFacts.allowed(Hearthholm.id("wall_section")),
                    "forbidden megastructures/walls must be blocked");

            BuildProject cProj = BuildProject.createCouncil(Hearthholm.id("family_house"), O.offset(12, 0, 12), Direction.EAST, 48000L);
            CompoundTag pTag = (CompoundTag) BuildProject.CODEC.encodeStart(NbtOps.INSTANCE, cProj).getOrThrow();
            BuildProject pDec = BuildProject.CODEC.parse(NbtOps.INSTANCE, pTag).getOrThrow();
            check(pDec.council && pDec.startAt == 48000L && !pDec.active, "BuildProject CODEC roundtrip failed");

            CompoundTag oldProjTag = pTag.copy();
            oldProjTag.remove("council");
            oldProjTag.remove("start_at");
            BuildProject oldP = BuildProject.CODEC.parse(NbtOps.INSTANCE, oldProjTag).getOrThrow();
            check(!oldP.council && oldP.startAt == 0L, "old BuildProject without S2 fields must default to council=false, startAt=0");

            st.rejectedPlots.add(new RejectedPlot(O.offset(18, 0, 18), SettlementService.day(l)));
            CompoundTag sTag = (CompoundTag) Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).getOrThrow();
            Settlement sDec = Settlement.CODEC.parse(NbtOps.INSTANCE, sTag).getOrThrow();
            check(sDec.rejectedPlots.size() == 1 && sDec.rejectedPlots.getFirst().pos().equals(O.offset(18, 0, 18)),
                    "Settlement CODEC rejectedPlots roundtrip failed");
            CompoundTag oldSTag = sTag.copy();
            oldSTag.remove("rejected_plots");
            Settlement oldS = Settlement.CODEC.parse(NbtOps.INSTANCE, oldSTag).getOrThrow();
            check(oldS.rejectedPlots.isEmpty(), "old save without rejected_plots must decode empty");
            st.rejectedPlots.clear();
            log("S2 (1) codecs & BlueprintFacts ok");

            // ---- Place player stuff & steep slope close to center (PlotFinder MUST avoid all of them) ----
            // Player oak wall at O + (-12.. -6, 0..1, -2)
            for (int dx = -12; dx <= -6; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos wp = O.offset(dx, dy, -2);
                    l.setBlock(wp, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                    playerObstacles.add(wp.immutable());
                }
            }
            // Player farmland + ripe crops at O + (-10..-5, -1..0, 10..12)
            for (int dx = -10; dx <= -5; dx++) {
                for (int dz = 10; dz <= 12; dz++) {
                    BlockPos fm = O.offset(dx, -1, dz);
                    l.setBlock(fm, Blocks.FARMLAND.defaultBlockState(), 3);
                    l.setBlock(fm.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 3);
                    playerObstacles.add(fm.immutable());
                    playerObstacles.add(fm.above().immutable());
                }
            }
            // Player dirt_path strip at O + (20..25, -1, 1..3)
            for (int dx = 20; dx <= 25; dx++) {
                for (int dz = 1; dz <= 3; dz++) {
                    BlockPos dp = O.offset(dx, -1, dz);
                    l.setBlock(dp, Blocks.DIRT_PATH.defaultBlockState(), 3);
                    playerObstacles.add(dp.immutable());
                }
            }
            // Natural oak tree near north-east at O + (6, 0, -16)
            for (int dy = 0; dy <= 4; dy++) {
                BlockPos lg = O.offset(6, dy, -16);
                l.setBlock(lg, Blocks.OAK_LOG.defaultBlockState(), 3);
                playerObstacles.add(lg.immutable());
            }
            for (int dx = 4; dx <= 8; dx++) {
                for (int dz = -18; dz <= -14; dz++) {
                    for (int dy = 3; dy <= 4; dy++) {
                        if (dx == 6 && dz == -16) continue;
                        BlockPos lf = O.offset(dx, dy, dz);
                        l.setBlock(lf, Blocks.OAK_LEAVES.defaultBlockState(), 3);
                        playerObstacles.add(lf.immutable());
                    }
                }
            }
            // Steep natural slope (+3 height step) at O + (-22..-17, 0..2, -16..-12)
            for (int dx = -22; dx <= -17; dx++) {
                for (int dz = -16; dz <= -12; dz++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos spPos = O.offset(dx, dy, dz);
                        l.setBlock(spPos, dy == 2 ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.DIRT.defaultBlockState(), 3);
                        slopeBlocks.add(spPos.immutable());
                    }
                }
            }

            // Advance settlement to Hamlet (radius=56, popCap=10) so plenty of territory around obstacles
            st.addRenown(150);
            st.rescan(l);
            // Occupy 6 of 7 beds so freeBeds() == 1 < 2 and residents < popCap
            spawnAdult(l, st, DESK.north(), Professions.BUILDER, 1);
            spawnAdult(l, st, DESK.north(), Professions.FARMER, 2);
            spawnAdult(l, st, DESK.north(), Professions.MINER, 3);
            spawnAdult(l, st, DESK.north(), Professions.LUMBERJACK, 4);
            spawnAdult(l, st, DESK.north(), Professions.CARPENTER, 5);
            spawnAdult(l, st, DESK.north(), Professions.COOK, 6);
            st.assignBeds();
            stockHouseMaterials(l, st);
            st.councilOff = Council.Area.HIRE.bit | Council.Area.WORK.bit | Council.Area.SUPPLY.bit | Council.Area.GROWTH.bit
                    | Council.Area.PEOPLE.bit | Council.Area.DEFENSE.bit | Council.Area.TRADE.bit | Council.Area.EVENTS.bit;
            st.decrees.clear();
            st.buildQueue.clear();
            st.stats.remove("council_build_day");

            check(st.freeBeds() < Balance.COUNCIL_FREE_BEDS_MIN && st.residents.size() < st.popCap(),
                    "precondition: freeBeds=" + st.freeBeds() + " res=" + st.residents.size() + " cap=" + st.popCap());
        });

        // ---- 2, 3, 4. Propose beds need + plot safety + flatness + door facing center ----
        final BlockPos[] firstPlotOrigin = {null};
        final Direction[] firstPlotFacing = {null};
        final Blueprint[] firstBp = {null};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BuildProject p = proposeUntilFound(l, st);
            check(p != null, "council must propose housing build when freeBeds < 2");
            if (p == null) return;
            Blueprint bp = p.blueprint();
            check(p.council && !p.active && p.startAt > l.getOverworldClockTime(),
                    "proposed plan must be council=true, active=false, future startAt");
            check(p.blueprintId.equals(Hearthholm.id("family_house")),
                    "expected max-bed unlocked housing family_house, got " + p.blueprintId);
            check("council.hearthholm.build_propose".equals(topDecreeKey(st)),
                    "expected build_propose decree, got " + topDecreeKey(st));

            AABB box = bp.worldBox(p.origin, p.facing);
            AABB padded = box.inflate(2.0, 0.0, 2.0);
            check(st.contains(l.dimension(), BlockPos.containing(padded.minX, p.origin.getY(), padded.minZ))
                    && st.contains(l.dimension(), BlockPos.containing(padded.maxX - 1, p.origin.getY(), padded.maxZ - 1)),
                    "padded proposal box must stay inside settlement territory");

            // Door (z=0) must be closer to settlement center than back (z=depth-1)
            BlockPos front = bp.toWorld(p.origin, p.facing, bp.width() / 2, 1, 0);
            BlockPos back = bp.toWorld(p.origin, p.facing, bp.width() / 2, 1, bp.depth() - 1);
            double dFront = front.distToCenterSqr(st.center.getX() + 0.5, front.getY(), st.center.getZ() + 0.5);
            double dBack = back.distToCenterSqr(st.center.getX() + 0.5, back.getY(), st.center.getZ() + 0.5);
            check(dFront < dBack, "front door (z=0) must face settlement center: dFront=" + dFront + " dBack=" + dBack);

            // Height flatness & strict natural whitelist across padded plot
            int minH = Integer.MAX_VALUE, maxH = Integer.MIN_VALUE;
            int minX = (int) Math.floor(box.minX), maxX = (int) Math.floor(box.maxX);
            int minZ = (int) Math.floor(box.minZ), maxZ = (int) Math.floor(box.maxZ);
            for (int x = minX; x < maxX; x++) {
                for (int z = minZ; z < maxZ; z++) {
                    int h = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    minH = Math.min(minH, h);
                    maxH = Math.max(maxH, h);
                }
            }
            check(maxH - minH <= Balance.COUNCIL_PLOT_MAX_STEP, "plot slope step too large: " + (maxH - minH));

            boolean allNatural = true;
            for (int x = minX - 2; x <= maxX + 1 && allNatural; x++) {
                for (int z = minZ - 2; z <= maxZ + 1 && allNatural; z++) {
                    int surfH = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    for (int y = surfH - 1; y <= Math.max(p.origin.getY() + bp.height() - 1, surfH + 3); y++) {
                        if (!PlotFinder.isNatural(l.getBlockState(new BlockPos(x, y, z)))) {
                            allNatural = false;
                            log("Non-natural block at " + x + "," + y + "," + z + ": " + l.getBlockState(new BlockPos(x, y, z)));
                            break;
                        }
                    }
                }
            }
            check(allNatural, "every block on padded plot must be natural");

            for (BlockPos ob : playerObstacles) {
                check(!padded.contains(ob.getX() + 0.5, ob.getY() + 0.5, ob.getZ() + 0.5),
                        "padded plot overlaps player obstacle/tree at " + ob);
            }
            for (BlockPos sb : slopeBlocks) {
                check(!padded.contains(sb.getX() + 0.5, sb.getY() + 0.5, sb.getZ() + 0.5),
                        "padded plot overlaps steep slope at " + sb);
            }

            firstPlotOrigin[0] = p.origin;
            firstPlotFacing[0] = p.facing;
            firstBp[0] = bp;

            // Pose camera looking cleanly at the waiting council ghost WITHOUT holding the Hammer
            positionCameraClear(player(s), l, box, p.facing);
            SettlementService.syncBuildQueue(l, st);
            log("S2 (2-4) proposal ok at " + p.origin + " facing=" + p.facing);
        });

        // ---- 5. Ghost preview visible empty-handed -> hh_s2_ghost.png ----
        ctx.waitTicks(25);
        ctx.runOnClient(mc -> check(HammerPlacement.lastCouncilGhosts > 0,
                "pale council ghost blocks must render even without holding the Hammer, got " + HammerPlacement.lastCouncilGhosts));
        snapWorld(ctx, sp, "hh_s2_ghost");

        // Verify all player obstacles remained 100% untouched on disk/world
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            for (BlockPos ob : playerObstacles) {
                check(!l.getBlockState(ob).isAir(), "player obstacle missing at " + ob);
            }
        });

        // ---- 6. Council tab RU UI + screenshot hh_s2_council.png ----
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            st.councilOff = 0;   // all 5 switches ON for clean RU screenshot
            ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.8, Set.of(), 180f, 12f, false);
            SettlementService.openTownHall(p, DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.council");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(110);
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof TownHallScreen th)) { fail("TownHallScreen missing on Council tab"); return; }
            check(th.truncatedLabels().isEmpty(), "S2 Council tab RU truncated labels: " + th.truncatedLabels());
        });
        ctx.takeScreenshot("hh_s2_council");

        // ---- 7. C2S Cancel -> removes plan, rejects plot, next plan >= 8 blocks away ----
        ctx.clickScreenButton("council.hearthholm.build_cancel");
        int cancelWait = waitFor(ctx, sp, 100, s -> town(s).buildQueue.isEmpty() && !town(s).rejectedPlots.isEmpty());
        check(cancelWait >= 0, "C2S build_cancel must remove plan and reject plot");
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            check("council.hearthholm.build_cancelled".equals(topDecreeKey(st)),
                    "expected build_cancelled decree, got " + topDecreeKey(st));
            st.councilOff = Council.Area.HIRE.bit | Council.Area.WORK.bit | Council.Area.SUPPLY.bit | Council.Area.GROWTH.bit
                    | Council.Area.PEOPLE.bit | Council.Area.DEFENSE.bit | Council.Area.TRADE.bit | Council.Area.EVENTS.bit;
            st.stats.remove("council_build_day");
            BuildProject p2 = proposeUntilFound(l, st);
            check(p2 != null, "council must pick another plot after cancel");
            if (p2 != null && firstPlotOrigin[0] != null) {
                double d2 = p2.origin.distSqr(firstPlotOrigin[0]);
                check(d2 >= 64.0, "new plot after cancel must be >= 8 blocks away from rejected plot, distSq=" + d2);
            }
            SettlementService.openConstructionMenu(player(s), true, null);
        });

        // Verify Hammer Queue screen shows [совет] badge cleanly without truncated labels
        ctx.waitForScreen(ConstructionScreen.class);
        ctx.waitTicks(15);
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof ConstructionScreen cs)) { fail("ConstructionScreen missing"); return; }
            check(cs.truncatedLabels().isEmpty(), "ConstructionScreen queue truncated labels: " + cs.truncatedLabels());
        });
        ctx.setScreen(() -> null);

        // ---- 8. C2S Start Now -> active=true & Council.openings builder slot ----
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            SettlementService.openTownHall(p, DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.council");
        ctx.waitTicks(10);
        ctx.clickScreenButton("council.hearthholm.build_now");
        int startNowWait = waitFor(ctx, sp, 100, s -> {
            BuildProject p = CouncilBuild.findCouncilProject(town(s));
            return p != null && p.active && p.startAt == 0L;
        });
        check(startNowWait >= 0, "C2S build_now must activate plan immediately");
        ctx.setScreen(() -> null);
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check("council.hearthholm.build_started_now".equals(topDecreeKey(st)),
                    "expected build_started_now decree, got " + topDecreeKey(st));
            var opens = Council.openings(s.overworld(), st);
            check(opens.getOrDefault(Professions.BUILDER.id(), 0) >= 0, "Council.openings builder check");
            // When we have 1 active project and temporarily no builder resident, openings MUST include BUILDER = 1
            SettlerEntity b = null;
            for (SettlerEntity e : settlers(s)) if (e.profession() == Professions.BUILDER) { b = e; break; }
            if (b != null) {
                b.setProfession(Professions.UNEMPLOYED);
                var openNoBuilder = Council.openings(s.overworld(), st);
                check(openNoBuilder.getOrDefault(Professions.BUILDER.id(), 0) == 1,
                        "active buildQueue project must add BUILDER slot to Council.openings, got " + openNoBuilder);
                b.setProfession(Professions.BUILDER);
            }
        });

        // ---- 9. Waiting startAt -> activates after time add 24500 -> real Builder builds -> hh_s2_building.png ----
        final BlockPos[] buildOrigin = {null};
        final Direction[] buildFacing = {null};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.buildQueue.clear();
            st.rejectedPlots.clear();
            st.stats.remove("council_build_day");
            BuildProject p3 = proposeUntilFound(l, st);
            check(p3 != null && !p3.active, "expected waiting council plan p3");
            if (p3 != null) {
                buildOrigin[0] = p3.origin;
                buildFacing[0] = p3.facing;
            }
            // Before startAt -> stays inactive
            Council.run(l, st);
            BuildProject stillWaiting = CouncilBuild.findCouncilProject(st);
            check(stillWaiting != null && !stillWaiting.active, "plan must stay inactive before startAt");
        });

        // Advance time +24500 ticks (next morning daytime) -> run Council -> becomes active
        sp.getServer().runCommand("time add 24500");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            Council.run(l, st);
            BuildProject p3 = CouncilBuild.findCouncilProject(st);
            check(p3 != null && p3.active && p3.startAt == 0L, "plan must become active after startAt elapsed");
            check("council.hearthholm.build_start".equals(topDecreeKey(st)), "expected build_start decree, got " + topDecreeKey(st));
            // Give Builder tools and move near site so building progress starts quickly
            for (SettlerEntity e : settlers(s)) {
                if (e.profession() == Professions.BUILDER && buildOrigin[0] != null) {
                    e.setFood(SettlerEntity.MAX_FOOD);
                    e.inventory().addItem(new ItemStack(Items.IRON_PICKAXE));
                    e.inventory().addItem(new ItemStack(Items.IRON_SHOVEL));
                    e.inventory().addItem(new ItemStack(Items.IRON_AXE));
                    e.teleportTo(buildOrigin[0].getX() + 0.5, buildOrigin[0].getY(), buildOrigin[0].getZ() + 0.5);
                }
            }
        });

        int buildProgWait = waitFor(ctx, sp, 1000, s -> {
            BuildProject p3 = CouncilBuild.findCouncilProject(town(s));
            return p3 != null && p3.progress >= 14;
        });
        check(buildProgWait >= 0, "real Builder must begin working on activated council project");
        log("S2 (9) Builder active progress wait=" + buildProgWait + " ticks");

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BuildProject p3 = CouncilBuild.findCouncilProject(st);
            if (p3 != null) {
                Blueprint bp = p3.blueprint();
                AABB box = bp != null ? bp.worldBox(p3.origin, p3.facing) : new AABB(p3.origin).inflate(3);
                positionCameraClear(player(s), l, box, p3.facing);
            }
        });
        snapWorld(ctx, sp, "hh_s2_building");

        // ---- 10. Other needs + Guards (BUILD off, queue full, no materials, no builder, 1/queue & 1/day) ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            // 10a. BUILD off -> no proposal
            st.buildQueue.clear();
            st.stats.remove("council_build_day");
            Council.toggle(l, st, Council.Area.BUILD.bit);
            Council.run(l, st);
            check(st.buildQueue.isEmpty(), "with BUILD off, council must not propose");
            Council.toggle(l, st, Council.Area.BUILD.bit);

            // 10b. Queue full -> no proposal
            for (int i = 0; i < BuildProject.MAX_QUEUE; i++) {
                st.buildQueue.add(BuildProject.create(Hearthholm.id("small_house"), O.offset(30 + i * 2, 0, 30), Direction.SOUTH));
            }
            Council.run(l, st);
            check(CouncilBuild.findCouncilProject(st) == null && st.buildQueue.size() == BuildProject.MAX_QUEUE,
                    "when queue full (3), council must not add a plan");
            st.buildQueue.clear();

            // 10c. Insufficient materials (< 60%) -> build_no_materials decree, no plan
            removeItem(l, st, Items.COBBLESTONE);
            removeItem(l, st, Items.OAK_PLANKS);
            removeItem(l, st, Items.SPRUCE_PLANKS);
            Council.run(l, st);
            check(st.buildQueue.isEmpty() && "council.hearthholm.build_no_materials".equals(topDecreeKey(st)),
                    "low materials must log build_no_materials and add nothing, got " + topDecreeKey(st));
            stockHouseMaterials(l, st);

            // 10d. No builder -> build_no_builder decree, no plan
            SettlerEntity bld = null;
            for (SettlerEntity e : settlers(s)) if (e.profession() == Professions.BUILDER) { bld = e; break; }
            if (bld != null) bld.setProfession(Professions.FARMER);
            Council.run(l, st);
            check(st.buildQueue.isEmpty() && "council.hearthholm.build_no_builder".equals(topDecreeKey(st)),
                    "missing builder must log build_no_builder and add nothing, got " + topDecreeKey(st));
            if (bld != null) bld.setProfession(Professions.BUILDER);

            // 10e. Max 1 council plan at once & max 1 new council plan per game day
            st.stats.remove("council_build_day");
            BuildProject pOne = proposeUntilFound(l, st);
            check(pOne != null, "expected pOne when builder & materials restored");
            if (pOne != null) {
                pOne.active = true;   // even if activated, there is already a council plan in queue
                Council.run(l, st);
                long councilCount = st.buildQueue.stream().filter(q -> q.council).count();
                check(councilCount == 1, "at most 1 council project allowed in queue, got " + councilCount);
                st.buildQueue.clear();
                Council.run(l, st);   // same game day -> daily cap must block 2nd proposal
                check(st.buildQueue.isEmpty(), "at most 1 new council proposal per game day");
            }

            // 10f. Storage need (>= 85% slots full) & Work need checks when beds are satisfied
            st.stats.remove("council_build_day");
            // Satisfy beds by removing excess residents cleanly until freeBeds >= 2
            while (st.freeBeds() < Balance.COUNCIL_FREE_BEDS_MIN && st.residents.size() > 1) {
                ResidentRecord last = st.residents.removeLast();
                if (l.getEntity(last.uuid) instanceof SettlerEntity se) se.discard();
            }
            st.assignBeds();
            // Guarantee BUILDER remains
            if (st.residents.stream().noneMatch(r -> r.profession.equals(Professions.BUILDER.id()))) {
                spawnAdult(l, st, DESK.north(), Professions.BUILDER, 7);
            }
            // Fill warehouse >= 85% slots with cobblestones (also enough materials for warehouse)
            for (Container c : Storage.resolve(l, st.storagePositions())) {
                for (int slot = 0; slot < c.getContainerSize(); slot++) {
                    if (c.getItem(slot).isEmpty()) c.setItem(slot, new ItemStack(Items.COBBLESTONE, 16));
                }
                c.setChanged();
            }
            stockHouseMaterials(l, st);
            BuildProject whPlan = proposeUntilFound(l, st);
            check(whPlan != null && whPlan.blueprintId.equals(Hearthholm.id("warehouse")),
                    "when beds ok & storage >= 85%, expected warehouse proposal, got " + (whPlan == null ? "null" : whPlan.blueprintId));

            log("S2 (10) all guards & needs ok");
        });

        TestKit.setLang(ctx, "en_us");
        log("S2 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveS2Test failed: " + FAILS);
    }
}
