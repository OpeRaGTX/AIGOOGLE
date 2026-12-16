package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.tournament.Tournament;
import io.github.operagtx.hearthholm.world.capital.Capital;
import io.github.operagtx.hearthholm.world.capital.CapitalState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * SPN2: builds the royal capital away from the test town, checks the spawn point, the arena and a few
 * signature blocks, then takes aerial and street pictures (no HUD). Run with HH_FAST_SPN=1.
 */
final class WaveSPNTest {
    private static BlockPos C;

    private WaveSPNTest() {}

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
    }

    private static void shot(ClientGameTestContext ctx, TestSingleplayerContext sp, String name,
                             double x, double y, double z, double tx, double ty, double tz) {
        sp.getServer().runOnServer(s -> look(player(s), C.getX() + x + 0.5, C.getY() + y, C.getZ() + z + 0.5,
                C.getX() + tx + 0.5, C.getY() + ty, C.getZ() + tz + 0.5));
        ctx.waitTicks(60);
        try {
            sp.getConnection().waitForChunksRender(500);
        } catch (AssertionError e) {
            log("SPN " + name + ": chunks still rendering, taking the picture anyway");
        }
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.waitTicks(20);
        ctx.takeScreenshot("spn_" + name);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        TestKit.setWindow(ctx, 1280, 720);
        ctx.runOnClient(mc -> mc.options.renderDistance().set(14));
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("time set 5000");
        sp.getServer().runCommand("gamerule advance_time false");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            int x = O.getX() + 400, z = O.getZ();
            l.getChunk(x >> 4, z >> 4);
            C = new BlockPos(x, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
            log("SPN origin " + C);
            String err = Capital.start(l, C, player(s).getUUID());
            if (err != null) throw new AssertionError("capital start: " + err);
            player(s).teleportTo(l, C.getX() + 0.5, C.getY() + 80, C.getZ() + 0.5, Set.of(), 0f, 60f, false);
        });
        long t0 = System.currentTimeMillis();
        final boolean[] busy = {true};
        for (int i = 0; i < 600 && busy[0]; i++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> busy[0] = Capital.building());
            if (i % 10 == 0) log("SPN progress " + Capital.progress());
        }
        if (busy[0]) throw new AssertionError("capital still building after 600 s");
        log("SPN built in " + (System.currentTimeMillis() - t0) / 1000 + " s");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            CapitalState st = CapitalState.get(s);
            if (!st.built || !C.equals(st.origin)) throw new AssertionError("capital state " + st.built + " " + st.origin);
            BlockPos spawn = l.getRespawnData().pos();
            if (spawn.distManhattan(C.offset(0, 1, 52)) > 1) throw new AssertionError("spawn " + spawn);
            Tournament t = Tournament.get(s);
            if (!t.arenaSet() || !t.inArena(l, C.offset(-31, 1, -30))) throw new AssertionError("arena not set");
            int royal = 0, timber = 0, tapestry = 0;
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int x = -64; x < 64; x++)
                for (int z = -64; z < 64; z++)
                    for (int y = 0; y < 30; y++) {
                        var b = l.getBlockState(p.set(C.getX() + x, C.getY() + y, C.getZ() + z));
                        if (b.is(ModBlocks.ROYAL_TILES) || b.is(ModBlocks.ROYAL_TILE_STAIRS)) royal++;
                        if (b.is(ModBlocks.TIMBER_CROSS) || b.is(ModBlocks.TIMBER_BRACE_LEFT) || b.is(ModBlocks.TIMBER_BRACE_RIGHT)) timber++;
                        if (b.is(ModBlocks.ROYAL_TAPESTRY)) tapestry++;
                    }
            log("SPN blocks royal=" + royal + " timber=" + timber + " tapestry=" + tapestry);
            if (royal < 200 || timber < 200 || tapestry < 4) throw new AssertionError("capital looks empty");
            if (l.getBlockState(C.offset(0, 1, 52)).isSolidRender() || l.getBlockState(C.offset(0, 2, 52)).isSolidRender())
                throw new AssertionError("spawn is blocked");
            if (l.getBlockState(C.offset(0, 0, 52)).is(Blocks.AIR)) throw new AssertionError("spawn floats");
            // SPN3: folk on their posts, protection
            var box = new net.minecraft.world.phys.AABB(C).inflate(120, 60, 120);
            int folk = l.getEntities(io.github.operagtx.hearthholm.registry.ModEntities.SETTLER, box,
                    io.github.operagtx.hearthholm.world.capital.CapitalFolk::is).size();
            int horses = l.getEntities(net.minecraft.world.entity.EntityTypes.HORSE, box, h -> true).size();
            int fame = l.getEntities(net.minecraft.world.entity.EntityTypes.ARMOR_STAND, box, a -> true).size();
            log("SPN folk=" + folk + " horses=" + horses + " fame=" + fame);
            if (folk < 30 || horses < 4) throw new AssertionError("capital folk " + folk + " horses " + horses);
            ServerPlayer pl = player(s);
            BlockPos wall = C.offset(0, 1, 40);
            pl.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            boolean survivalBuild = io.github.operagtx.hearthholm.town.protect.Protection.mayBuild(l, pl, wall, false);
            pl.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            boolean creativeBuild = io.github.operagtx.hearthholm.town.protect.Protection.mayBuild(l, pl, wall, false);
            if (survivalBuild || !creativeBuild) throw new AssertionError("protection survival=" + survivalBuild + " creative=" + creativeBuild);
            if (!io.github.operagtx.hearthholm.world.capital.CapitalGuard.protects(l, C.offset(100, 5, 100))
                    || io.github.operagtx.hearthholm.world.capital.CapitalGuard.protects(l, C.offset(130, 5, 0)))
                throw new AssertionError("capital box");
            io.github.operagtx.hearthholm.world.capital.CapitalGames.signpost(pl, C.offset(6, 1, 23));
        });
        // the first look of a new player: the south gate, the avenue and the plaza
        shot(ctx, sp, "spawn", 0, 1, 52, 0, 4, 0);
        shot(ctx, sp, "aerial_se", 55, 75, 75, 0, 0, -10);
        shot(ctx, sp, "aerial_top", 0, 160, 40, 0, 0, -8);
        shot(ctx, sp, "aerial_sw", -60, 55, 70, -10, 0, -10);
        shot(ctx, sp, "plaza", 0, 14, 15, 0, 2, -3);
        shot(ctx, sp, "arena", -10, 14, -12, -31, 2, -30);
        shot(ctx, sp, "market", -26, 8, 32, -46, 2, 20);
        shot(ctx, sp, "tavern", -6, 9, 34, 12, 5, 20);
        shot(ctx, sp, "hall", 6, 15, -4, 30, 4, -35);
        shot(ctx, sp, "castle", 48, 30, -50, 84, 16, -87);
        shot(ctx, sp, "race", 76, 24, 98, 87, 0, 26);
        shot(ctx, sp, "folk", 0, 3.5, 46, 0, 1.8, 56);   // gate guards at the south gate
        shot(ctx, sp, "gate_out", 0, 8, 100, 0, 6, 60);
        shot(ctx, sp, "street", 30, 2, 6, 0, 3, 6);
        log("SPN ok");
    }
}
