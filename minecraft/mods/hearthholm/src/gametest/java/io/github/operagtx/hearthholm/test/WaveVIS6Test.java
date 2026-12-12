package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.client.screen.TerritoryMapScreen;
import io.github.operagtx.hearthholm.client.screen.ZoneMapScreen;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.TerritoryMask;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.zone.MapSampler;
import io.github.operagtx.hearthholm.zone.ZoneMapService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * VIS6: detailed maps. A small village is built next to the hall (three roofed houses, a path, a pond, a hill,
 * trees, a wheat field) with residents standing in it; the territory map and a zone map now carry the surface at
 * one pixel per block (relief, roofs, water) and the territory map names the town. Screenshots at fit and 2x zoom.
 */
final class WaveVIS6Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveVIS6Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("VIS6 FAIL: " + m);
        }
    }

    private static BlockPos ground(ServerLevel l, int x, int z) {
        return new BlockPos(x, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private static void box(ServerLevel l, int x0, int y0, int z0, int x1, int y1, int z1, Block b) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) l.setBlock(new BlockPos(x, y, z), b.defaultBlockState(), 2);
    }

    /** A 7x5 cottage: plank walls, a door gap, a roof of the given block one layer up. */
    private static void house(ServerLevel l, BlockPos at, Block roof) {
        int x = at.getX(), y = at.getY(), z = at.getZ();
        box(l, x, y, z, x + 6, y + 2, z + 4, Blocks.OAK_PLANKS);
        box(l, x + 1, y, z + 1, x + 5, y + 2, z + 3, Blocks.AIR);
        box(l, x + 3, y, z + 4, x + 3, y + 1, z + 4, Blocks.AIR);
        box(l, x - 1, y + 3, z - 1, x + 7, y + 3, z + 5, roof);
        box(l, x, y + 4, z, x + 6, y + 4, z + 4, roof);
        box(l, x + 1, y + 5, z + 1, x + 5, y + 5, z + 3, roof);
    }

    private static SettlerEntity resident(ServerLevel l, Settlement st, int nameIdx, Profession prof, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        e.setNoAi(true);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("weather clear");
        final BlockPos[] spots = new BlockPos[4];   // pond, roof, site, centre
        final List<Integer> ids = new ArrayList<>();
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos c = st.center;
            int gy = ground(l, c.getX() - 12, c.getZ() - 12).getY();
            // three cottages west of the hall with different roofs (the east holds the town's own buildings)
            house(l, new BlockPos(c.getX() - 22, gy, c.getZ() - 14), Blocks.BRICKS);
            house(l, new BlockPos(c.getX() - 32, gy, c.getZ() - 14), Blocks.DEEPSLATE_TILES);
            house(l, new BlockPos(c.getX() - 22, gy, c.getZ() - 2), Blocks.SPRUCE_PLANKS);
            house(l, new BlockPos(c.getX() - 32, gy, c.getZ() - 2), Blocks.ACACIA_PLANKS);
            spots[1] = new BlockPos(c.getX() - 19, gy + 5, c.getZ() - 12);
            // a path from the hall west between the houses, then south past the pond to the field
            for (int x = c.getX() - 38; x <= c.getX() - 3; x++) l.setBlock(new BlockPos(x, gy - 1, c.getZ() - 6), Blocks.DIRT_PATH.defaultBlockState(), 2);
            for (int z = c.getZ() - 6; z <= c.getZ() + 26; z++) l.setBlock(new BlockPos(c.getX() - 38, gy - 1, z), Blocks.DIRT_PATH.defaultBlockState(), 2);
            // a pond, deeper in the middle
            int px = c.getX() - 20, pz = c.getZ() + 18;
            for (int dx = -6; dx <= 6; dx++) for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx / 36.0 + dz * dz / 16.0 > 1) continue;
                int depth = dx * dx / 36.0 + dz * dz / 16.0 < 0.35 ? 3 : 1;
                for (int d = 1; d <= depth; d++) l.setBlock(new BlockPos(px + dx, gy - d, pz + dz), Blocks.WATER.defaultBlockState(), 2);
            }
            spots[0] = new BlockPos(px, gy - 1, pz);
            // a round hill north-west, up to six blocks high
            int hx = c.getX() - 26, hz = c.getZ() - 38;
            for (int dx = -11; dx <= 11; dx++) for (int dz = -11; dz <= 11; dz++) {
                double r = Math.sqrt(dx * dx + dz * dz);
                int h = (int) Math.round(6 - r * 0.6);
                if (h <= 0) continue;
                box(l, hx + dx, gy, hz + dz, hx + dx, gy + h - 2, hz + dz, Blocks.DIRT);
                l.setBlock(new BlockPos(hx + dx, gy + h - 1, hz + dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            }
            // a wheat field south-west, ripening from west to east
            for (int dx = 0; dx < 14; dx++) for (int dz = 0; dz < 8; dz++) {
                BlockPos f = new BlockPos(c.getX() - 54 + dx, gy - 1, c.getZ() + 18 + dz);
                l.setBlock(f, Blocks.FARMLAND.defaultBlockState(), 2);
                l.setBlock(f.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, dx % 8), 2);
            }
            spots[3] = c;
            // residents in the lanes
            Profession[] profs = {Professions.FARMER, Professions.LUMBERJACK, Professions.MINER, Professions.HERDER, Professions.UNEMPLOYED, Professions.GUARD};
            int[][] at = {{-10, -6}, {-27, -7}, {-36, -5}, {-38, 8}, {-6, -4}, {-40, 22}};
            for (int i = 0; i < profs.length; i++) ids.add(resident(l, st, 20 + i, profs[i], ground(l, c.getX() + at[i][0], c.getZ() + at[i][1])).getId());
        });
        // trees by command (vanilla features)
        int[][] trees = {{-8, -16}, {-12, -22}, {-44, -18}, {-46, -8}, {-48, 4}, {-6, 14}, {-30, 30}, {-12, 32}, {-50, -30}};
        for (int[] t : trees) {
            sp.getServer().runOnServer(s -> {
                BlockPos c = town(s).center;
                BlockPos g = ground(s.overworld(), c.getX() + t[0], c.getZ() + t[1]);
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(),
                        "place feature minecraft:oak " + g.getX() + " " + g.getY() + " " + g.getZ());
            });
        }
        ctx.waitTicks(10);

        // ---- territory map ----
        final Payloads.TerritoryMapData[] snap = new Payloads.TerritoryMapData[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            long t0 = System.nanoTime();
            snap[0] = TerritoryMask.snapshot(l, st);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            Payloads.TerritoryMapData d = snap[0];
            int side = d.size() * d.cell();
            log("VIS6 territory snapshot: " + ms + " ms, " + side + "x" + side + " detail, towns=" + d.towns().size());
            check(d.detail().length == side * side, "territory detail is one pixel per block (" + d.detail().length + " vs " + side * side + ")");
            check(ms < 250, "territory snapshot takes " + ms + " ms (< 250)");
            check(!d.towns().isEmpty() && d.towns().get(0).own(), "the town's own name label comes first");
            BlockPos p = spots[0], r = spots[1];
            int pi = (p.getZ() - d.originZ()) * side + (p.getX() - d.originX());
            int ri = (r.getZ() - d.originZ()) * side + (r.getX() - d.originX());
            check(((d.detail()[pi] & 0xFF) >> 2) == MapColor.WATER.id, "the pond is water on the detail map (got " + ((d.detail()[pi] & 0xFF) >> 2) + ")");
            int roof = (d.detail()[ri] & 0xFF) >> 2;
            check(roof == Blocks.BRICKS.defaultBlockState().getMapColor(l, r).id, "the brick roof shows its colour (got " + roof + ")");
            check(d.detail().length < MapSampler.MAX_DETAIL * MapSampler.MAX_DETAIL + 1, "detail stays within the cap");
        });
        ctx.runOnClient(mc -> {
            mc.gui.toastManager().clear();
            mc.gui.hud.getChat().clearMessages(true);
            TerritoryMapScreen.show(snap[0]);
        });
        ctx.waitForScreen(TerritoryMapScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_vis6_territory");
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TerritoryMapScreen ts && ts.widget() != null) {
                var w = ts.widget();
                w.zoomTo(1, w.x + w.viewSize / 2.0 + 20, w.y + w.viewSize / 2.0);
            }
        });
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_vis6_territory_zoom");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        ctx.waitTicks(5);

        // ---- a zone map (hunting grounds sign beside the field) ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos c = st.center;
            BlockPos sign = ground(l, c.getX() - 28, c.getZ() + 8);
            l.setBlock(sign, ModBlocks.HUNT_MARKER.defaultBlockState(), 3);
            SettlementService.onWorkSitePlaced(l, sign, null);
            spots[2] = sign;
            player(s).teleportTo(l, sign.getX() + 0.5, sign.getY(), sign.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
        });
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            if (l.getBlockEntity(spots[2]) instanceof WorkSiteBlockEntity w) {
                Payloads.ZoneMapData d = ZoneMapService.snapshot(l, w, town(s), io.github.operagtx.hearthholm.zone.WorkZone.SURFACE);
                check(d.hasDetail(), "the zone snapshot carries the detail (" + d.detail().length + " for " + d.size() + "x" + d.cell() + ")");
                ZoneMapService.open(player(s), w, town(s));
            } else check(false, "the hunting sign has its block entity");
        });
        ctx.waitForScreen(ZoneMapScreen.class);
        ctx.runOnClient(mc -> mc.gui.toastManager().clear());
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_vis6_zone");
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof ZoneMapScreen zs && zs.widget() != null) {
                var w = zs.widget();
                w.zoomTo(1, w.x + w.viewSize / 2.0, w.y + w.viewSize / 2.0);
            }
        });
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_vis6_zone_zoom");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        sp.getServer().runOnServer(s -> {
            for (int id : ids) if (s.overworld().getEntity(id) != null) s.overworld().getEntity(id).discard();
        });
        log("VIS6 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("VIS6 failed: " + FAILS);
    }
}
