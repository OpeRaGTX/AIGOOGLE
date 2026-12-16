package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.protect.Protection;
import io.github.operagtx.hearthholm.town.tournament.Tournament;
import io.github.operagtx.hearthholm.world.capital.Capital;
import io.github.operagtx.hearthholm.world.capital.CapitalData;
import io.github.operagtx.hearthholm.world.capital.CapitalFolk;
import io.github.operagtx.hearthholm.world.capital.CapitalGames;
import io.github.operagtx.hearthholm.world.capital.CapitalGuard;
import io.github.operagtx.hearthholm.world.capital.CapitalState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * HH_FAST_SPN=1: exercise the actual operator commands in a fresh, isolated test world.
 * HH_SPN_SMOKE=1 skips the screenshot tour. Current-world assertions follow packaged marks; V1 is a migration fixture.
 */
final class WaveSPNTest {
    private static BlockPos C;

    private WaveSPNTest() {}

    private static void command(MinecraftServer s, String subcommand) {
        command(s, subcommand, 1);
    }

    private static void command(MinecraftServer s, String subcommand, int expected) {
        int[] result = {-1};
        var source = player(s).createCommandSourceStack().withCallback((success, value) -> result[0] = value);
        s.getCommands().performPrefixedCommand(source, "hearthholm spawn " + subcommand);
        check(result[0] == expected, "command " + subcommand + " returned " + result[0] + " instead of " + expected);
    }

    private static BlockPos at(JsonElement e) {
        var a = e.getAsJsonArray();
        return C.offset(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("SPN " + message);
    }

    private static void checkLegacySave() {
        CompoundTag save = new CompoundTag(), games = new CompoundTag();
        save.putInt("x", -65);
        save.putInt("y", 72);
        save.putInt("z", 20);
        save.putBoolean("built", true);
        save.putBoolean("protect", false);
        games.putInt("race", 2375);
        save.put("games", games);
        var st = CapitalState.CODEC.parse(NbtOps.INSTANCE, save).getOrThrow();
        check(st.built && !st.protect && !st.building && new BlockPos(-65, 72, 20).equals(st.origin)
                && st.games.getIntOr("race", 0) == 2375, "legacy save lost data");
        save.putBoolean("built", false);
        save.putBoolean("building", true);
        check(!CapitalState.CODEC.parse(NbtOps.INSTANCE, save).getOrThrow().building, "auto-started interrupted old map");
    }

    private static void checkBlocks(ServerLevel level) {
        CapitalData data;
        try {
            data = CapitalData.load(BuiltInRegistries.BLOCK);
        } catch (IOException e) {
            throw new AssertionError("cannot load capital palette", e);
        }
        boolean[] custom = new boolean[data.palette.length];
        for (int id = 0; id < custom.length; id++)
            custom[id] = BuiltInRegistries.BLOCK.getKey(data.palette[id].getBlock()).getNamespace().equals("hearthholm");
        int total = 0, royal = 0, timber = 0, tapestry = 0, windows = 0, boxes = 0, treasuries = 0;
        for (int i = 0; i < data.voxels.length; i++) {
            var plan = data.palette[data.voxels[i]];
            if (!custom[data.voxels[i]]) continue;
            boolean roof = plan.is(ModBlocks.ROYAL_TILES) || plan.is(ModBlocks.ROYAL_TILE_STAIRS);
            boolean beam = plan.is(ModBlocks.TIMBER_CROSS) || plan.is(ModBlocks.TIMBER_BRACE_LEFT)
                    || plan.is(ModBlocks.TIMBER_BRACE_RIGHT);
            int column = i / data.h, x = column / data.d - data.half(), z = column % data.d - data.half();
            if (data.edgeDist(x, z) < data.margin) continue;
            var p = C.offset(x, i % data.h + data.yBottom, z);
            var b = level.getBlockState(p);
            if (!b.is(plan.getBlock())) throw new AssertionError("SPN expected " + plan + " at " + p + ", found " + b);
            total++;
            if (b.is(ModBlocks.STATE_TREASURY)) {
                treasuries++;
                check(GlobalPos.of(level.dimension(), p).equals(StateTreasury.get(level.getServer()).block()),
                        "treasury registration mismatch at " + p);
            }
            if (roof) royal++;
            if (beam) timber++;
            if (b.is(ModBlocks.ROYAL_TAPESTRY)) tapestry++;
            if (b.is(ModBlocks.LEADED_WINDOW)) {
                windows++;
                check(b.getLightEmission(level, p) == 12, "window luminance " + p);
            }
            if (b.is(ModBlocks.ROYAL_FLOWER_BOX)) {
                boxes++;
                check(b.canSurvive(level, p) && !b.isPathfindable(PathComputationType.LAND), "unsupported or passable planter " + p);
            }
        }
        log("SPN custom blocks=" + total + " treasury=" + treasuries + " royal=" + royal + " timber=" + timber + " tapestry=" + tapestry + " windows=" + windows + " planters=" + boxes);
        check(treasuries == 1 && royal >= 200 && timber >= 200 && tapestry >= 4 && windows > 0 && boxes > 0, "missing signature detail");
    }

    private static JsonObject marks() {
        try {
            return CapitalData.loadMarks();
        } catch (IOException e) {
            throw new AssertionError("cannot read packaged capital marks", e);
        }
    }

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
        ctx.waitTicks(50);
        try {
            sp.getConnection().waitForChunksRender(false, 180);
        } catch (AssertionError e) {
            log("SPN " + name + ": chunks still rendering, taking the picture anyway");
        }
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.waitTicks(12);
        ctx.takeScreenshot("spn_" + name);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    /** Only inspect the build footprint; other systems can manage tickets in the distant test settlement. */
    private static Set<Long> forced(ServerLevel level) {
        Set<Long> result = new HashSet<>();
        for (long pos : level.getForceLoadedChunks()) {
            int x = ChunkPos.getX(pos), z = ChunkPos.getZ(pos);
            if (x >= (C.getX() - 112 >> 4) && x <= (C.getX() + 111 >> 4)
                    && z >= (C.getZ() - 112 >> 4) && z <= (C.getZ() + 111 >> 4)) result.add(pos);
        }
        return result;
    }

    /** In this isolated world the builder is the only source of loading-only 120 tick tickets. */
    private static int siteTickets(ServerLevel level) {
        var storage = level.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
        int found = 0;
        for (int x = (C.getX() - 112) >> 4; x <= (C.getX() + 111) >> 4; x++)
            for (int z = (C.getZ() - 112) >> 4; z <= (C.getZ() + 111) >> 4; z++)
                for (var ticket : storage.getTickets(ChunkPos.pack(x, z))) {
                    var type = ticket.getType();
                    if (type.flags() == TicketType.FLAG_LOADING && type.timeout() == 120L) found++;
                }
        return found;
    }

    /** Start as an operator on the ground, then get safely out of the way. */
    private static void start(MinecraftServer s, boolean force) {
        if (force) command(s, "tp"); // test a same-site rebuild from the gate, NOT the centre
        else look(player(s), C.getX() + 0.5, C.getY() + 1, C.getZ() + 0.5, C.getX(), C.getY() + 1, C.getZ() - 5);
        command(s, force ? "build force" : "build");
        check(Capital.building(), "build did not start");
        command(s, "info");
        command(s, "tp", 0);
        look(player(s), C.getX() + 0.5, C.getY() + 70, C.getZ() + 0.5, C.getX(), C.getY() + 110, C.getZ() - 5);
    }

    private static void checkCompleted(MinecraftServer s, Set<Long> before, JsonObject m) {
        ServerLevel l = s.overworld();
        CapitalState st = CapitalState.get(s);
        check(st.built && !st.building && C.equals(st.origin), "wrong completion state or centre: " + st.origin);
        check(forced(l).equals(before), "lost or leaked forced chunks after completion");
        BlockPos spawn = at(m.getAsJsonObject("spawn").get("pos"));
        check(spawn.equals(l.getRespawnData().pos()), "world spawn differs from mark");
        check(!l.getBlockState(spawn.below()).isAir() && l.getBlockState(spawn).getCollisionShape(l, spawn).isEmpty()
                && l.getBlockState(spawn.above()).getCollisionShape(l, spawn.above()).isEmpty(), "unsafe spawn");
        command(s, "tp");
        ServerPlayer pl = player(s);
        check(pl.blockPosition().equals(spawn), "tp did not land on the spawn mark");
        float yaw = m.getAsJsonObject("spawn").get("yaw").getAsFloat();
        check(Math.abs(net.minecraft.util.Mth.wrapDegrees(pl.getYRot() - yaw)) < 0.01, "tp does not face the plaza");
        var arena = m.getAsJsonObject("arena");
        BlockPos lo = at(arena.get("lo")), hi = at(arena.get("hi")), table = at(arena.get("table"));
        BlockPos sign = at(m.get("signpost")), lectern = at(m.getAsJsonObject("archery").get("lectern"));
        check(l.getBlockState(table).is(ModBlocks.TOURNAMENT_TABLE), "missing tournament table at " + table);
        check(GlobalPos.of(l.dimension(), table).equals(Tournament.get(s).table), "wrong registered tournament table");
        for (var e : m.getAsJsonArray("signposts")) check(l.getBlockState(at(e)).is(ModBlocks.SIGNPOST), "missing sign " + at(e));
        check(l.getBlockState(sign).is(ModBlocks.SIGNPOST), "missing signpost");
        check(l.getBlockState(lectern).is(Blocks.LECTERN), "missing archery lectern");
        for (JsonElement e : m.getAsJsonObject("archery").getAsJsonArray("targets"))
            check(l.getBlockState(at(e)).is(Blocks.TARGET), "missing target at " + at(e));
        Tournament t = Tournament.get(s);
        check(t.arenaSet() && t.inArena(l, lo) && t.inArena(l, hi) && !t.inArena(l, spawn), "arena bounds");
        BlockPos inside = lo.offset(2, 0, 2), outside = C.offset(112, 1, 0);
        check(CapitalGuard.protects(l, C.offset(-112, 1, -112)) && CapitalGuard.protects(l, C.offset(111, 3, 111))
                && !CapitalGuard.protects(l, outside) && !CapitalGuard.protects(l, C.offset(-113, 3, 0)), "protection bounds");
        check(CapitalGuard.allowsPvp(l, lo, hi) && !CapitalGuard.allowsPvp(l, lo, lo.west())
                && !CapitalGuard.allowsPvp(l, lo.below(), inside) && !CapitalGuard.allowsPvp(l, inside, hi.above())
                && !CapitalGuard.allowsPvp(l, spawn, inside) && !CapitalGuard.allowsPvp(l, inside, spawn)
                && !CapitalGuard.allowsPvp(l, outside, spawn) && !CapitalGuard.allowsPvp(l, spawn, outside)
                && CapitalGuard.allowsPvp(l, outside, outside.east()), "PvP boundary or arena leakage");
        pl.setGameMode(GameType.SURVIVAL);
        check(!Protection.mayBuild(l, pl, spawn.below(), false), "survival can build at spawn");
        var floor = l.getBlockState(spawn.below());
        pl.gameMode.destroyBlock(spawn.below());
        check(l.getBlockState(spawn.below()) == floor, "survival broke spawn floor");
        for (var pos : new BlockPos[]{table, sign, lectern})
            check(Protection.mayUse(l, pl, pos, l.getBlockState(pos)), "survival cannot use public block " + pos);
        CapitalGames.signpost(pl, sign);
        pl.setGameMode(GameType.CREATIVE);
        check(Protection.mayBuild(l, pl, spawn.below(), false), "operator in creative is blocked");
        command(s, "protect off");
        check(!CapitalGuard.protects(l, spawn), "protect off failed");
        command(s, "protect on");
        check(CapitalGuard.protects(l, spawn), "protect on failed");
        command(s, "info");
        command(s, "build", 0);
        check(!Capital.building(), "ordinary build overwrote an existing capital");
        var box = new AABB(C).inflate(112, 60, 112);
        var folk = l.getEntities(ModEntities.SETTLER, box, CapitalFolk::is);
        long guards = folk.stream().filter(n -> n.entityTags().contains("hh_capital_kind:gate_guard")
                || n.entityTags().contains("hh_capital_kind:wall_guard")).count();
        var mounts = l.getEntities(EntityTypes.HORSE, box, CapitalGames::isRaceHorse);
        int horses = mounts.size();
        for (var mount : mounts) {
            var saddle = mount.getItemBySlot(EquipmentSlot.SADDLE);
            check(saddle.is(Items.SADDLE) && saddle.isEnchanted(), "missing secured racing saddle");
        }
        int fame = l.getEntities(EntityTypes.ARMOR_STAND, box, a -> a.entityTags().contains("hh_capital_fame")).size();
        log("SPN folk=" + folk.size() + " guards=" + guards + " horses=" + horses + " fame=" + fame);
        check(folk.size() == m.getAsJsonArray("npc").size() + 4 && guards >= 8 && horses == 4, "missing or duplicated population");
        check(fame <= m.getAsJsonArray("plinths").size(), "too many hall stands");
        log("SPN spawn, tp, protection, PvP, signpost, archery, tournament and population verified");
    }

    private static void waitForBuild(ClientGameTestContext ctx, TestSingleplayerContext sp, Set<Long> before) {
        long t0 = System.nanoTime();
        int ticks = 0, peakExtra = 0, peakTickets = 0, prev = -1;
        while (true) {
            ctx.waitTick();
            ticks++;
            int[] sample = sp.getServer().computeOnServer(s -> new int[]{Capital.progress(), forced(s.overworld()).size(), siteTickets(s.overworld())});
            peakExtra = Math.max(peakExtra, sample[1] - before.size());
            peakTickets = Math.max(peakTickets, sample[2]);
            check(peakTickets <= 3 && peakExtra == 0, "excess chunk tickets");
            if (sample[0] < 0) {
                check(sample[2] == 0 && peakTickets > 0, "ticket leak or no observed builder tickets");
                break;
            }
            check(sample[0] >= prev && sample[0] <= 100, "progress regressed: " + prev + " -> " + sample[0]);
            prev = sample[0];
            if (ticks % 100 == 0) log("SPN tick=" + ticks + " progress=" + prev + "% extra forced=" + (sample[1] - before.size()));
            check(ticks < 12000, "build timed out");
        }
        log("SPN complete in " + ticks + " gated ticks / " + ((System.nanoTime() - t0) / 1_000_000)
                + " ms wall time, peak observed extra force-loads=" + peakExtra + " peak site tickets=" + peakTickets);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        checkLegacySave();
        boolean smoke = System.getenv("HH_SPN_SMOKE") != null;
        TestKit.setWindow(ctx, 640, 360); // no need to render the construction at full resolution
        ctx.runOnClient(mc -> mc.options.renderDistance().set(9));
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("time set 5000");
        sp.getServer().runCommand("gamerule advance_time false");
        sp.getServer().runCommand("weather clear");
        JsonObject m = marks();
        Set<Long> before = sp.getServer().computeOnServer(s -> {
            ServerLevel l = s.overworld();
            command(s, "build", 0); // standing at the registered test settlement
            check(!Capital.building(), "overwrote an existing settlement");
            log("SPN refused a conflicting site over a player town");
            int x = O.getX() + 403, z = O.getZ() - 5; // intentionally offset from a chunk boundary
            l.getChunk(x >> 4, z >> 4);
            int y = Math.max(l.getMinY() + 15, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1);
            C = new BlockPos(x, y, z);
            // Low superflat terrain exercises backfill. A pillar and the two outside markers test trimming/clipping.
            for (int dy = 0; dy < 80; dy++) l.setBlock(C.offset(10, dy, 0), Blocks.STONE.defaultBlockState(), 3);
            l.setBlock(C, Blocks.STONE.defaultBlockState(), 3);
            for (int dx : new int[]{-113, 112}) l.setBlock(C.offset(dx, 2, 0), Blocks.EMERALD_BLOCK.defaultBlockState(), 3);
            l.setChunkForced(x >> 4, z >> 4, true);
            Set<Long> saved = forced(l);
            log("SPN origin " + C + ", existing forceloads=" + saved.size());
            start(s, false);
            return saved;
        });
        ctx.waitTicks(3);
        sp.getServer().runOnServer(s -> {
            command(s, "cancel");
            check(!Capital.building() && !CapitalState.get(s).building, "cancel failed");
            check(forced(s.overworld()).equals(before) && siteTickets(s.overworld()) == 0, "cancel leaked or removed tickets");
            log("SPN cancelled cleanly; restarting build");
            start(s, false);
        });
        waitForBuild(ctx, sp, before);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            check(l.getBlockState(C.offset(10, 79, 0)).isAir(), "pillar above design was not trimmed");
            for (int dx : new int[]{-113, 112})
                check(l.getBlockState(C.offset(dx, 2, 0)).is(Blocks.EMERALD_BLOCK), "modified terrain outside footprint");
            checkCompleted(s, before, m);
            start(s, true);
            command(s, "cancel");
            check(!Capital.building() && CapitalState.get(s).built && C.equals(CapitalState.get(s).origin)
                    && CapitalGuard.protects(l, C), "cancelling a force build lost previous capital");
            check(forced(l).equals(before) && siteTickets(l) == 0, "force cancel changed a pre-existing ticket or leaked one");
            log("SPN force + cancel retained prior state and protection");
            checkBlocks(l);
            look(player(s), C.getX() + 113.5, C.getY() + 1, C.getZ() + 0.5, C.getX(), C.getY(), C.getZ());
            command(s, "build force", 0);
            check(!Capital.building(), "partially overlapping force build accepted");
            // Legacy tower in what must now be open sky: rebuild must replace, not paste over, its predecessor.
            for (int x = 4; x <= 8; x++) for (int y = 42; y <= 45; y++) {
                var p = C.offset(x, y, 3);
                check(l.getBlockState(p).isAir(), "bad replacement sentinel location " + p);
                l.setBlock(p, Blocks.EMERALD_BLOCK.defaultBlockState(), 3);
            }
            // The server allows only one table. In V1 it sat in a later chunk than the replacement.
            // A normal paste tried to place both at once, causing onPlace() to delete the new table.
            BlockPos oldTable = C.offset(-7, 1, -13);
            l.removeBlock(at(m.getAsJsonObject("arena").get("table")), false);
            var old = GlobalPos.of(l.dimension(), oldTable);
            check(Tournament.get(s).setArena(l.dimension(), C.offset(-47, 1, -41), C.offset(-15, 7, -19), old),
                    "cannot stage legacy tournament");
            l.setBlock(oldTable, ModBlocks.TOURNAMENT_TABLE.defaultBlockState(), 3);
            check(l.getBlockState(oldTable).is(ModBlocks.TOURNAMENT_TABLE), "cannot stage legacy tournament table");
            CapitalState.get(s).games.putInt("race", 2375);
            start(s, true);
        });
        waitForBuild(ctx, sp, before);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            checkCompleted(s, before, m);
            check(CapitalState.get(s).games.getIntOr("race", 0) == 2375, "force wiped the race record");
            check(!l.getBlockState(C.offset(-7, 1, -13)).is(ModBlocks.TOURNAMENT_TABLE), "old table survived replacement");
            checkBlocks(l);
            for (int x = 4; x <= 8; x++) for (int y = 42; y <= 45; y++)
                check(l.getBlockState(C.offset(x, y, 3)).isAir(), "legacy tower survived rebuild");
            l.setChunkForced(C.getX() >> 4, C.getZ() >> 4, false);
            log("SPN force from gate cleared old structure at original centre, retained records and population");
        });
        if (!smoke) {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(13));
            TestKit.setWindow(ctx, 1280, 720);
            BlockPos p = at(m.getAsJsonObject("spawn").get("pos")).subtract(C);
            shot(ctx, sp, "spawn", p.getX(), p.getY(), p.getZ(), 0, 6, 10);
            shot(ctx, sp, "plaza", 3, 13, 29, 0, 5, 3);
            shot(ctx, sp, "market", -12, 6, 26, -24, 3, 3);
            shot(ctx, sp, "arena", -9, 19, -14, -37, 2, -39);
            shot(ctx, sp, "hall", 5, 16, -8, 37, 4, -40);
            shot(ctx, sp, "hall_inside", 24, 3, -40, 50, 6, -40);
            shot(ctx, sp, "race", 94, 19, 64, 70, 2, 16);
            shot(ctx, sp, "castle", 30, 14, -72, 67, 17, -87);
            shot(ctx, sp, "folk", 0, 3.5, 46, 0, 1.8, 56); // gate guards at the south gate
            shot(ctx, sp, "gate_out", 0, 9, 99, 0, 6, 60);
            shot(ctx, sp, "aerial_top", 0, 158, 1, 0, 0, 0);
        }
        log("SPN ok");
    }
}
