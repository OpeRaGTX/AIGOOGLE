package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.GreatWorks;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave G4 (orchestrator): the four great buildings. Places each blueprint (instant stamp) inside the test town, checks that it
 * stands, its effects (thoughts, raid hooks, mending, daily renown), losing it when the heart goes, the saved state, and takes
 * the screenshots {@code hh_g4_*}.
 */
final class WaveG4Test {
    private static final List<String> FAILS = new ArrayList<>();
    private static final String[] NAMES = {"cathedral", "lighthouse", "great_forge", "founder_monument"};
    /** Stakes relative to the town centre (facing south: the building lies 2 blocks behind the stake, +z). */
    private static final int[][] STAKES = {{-24, -38}, {-4, -36}, {12, -36}, {-30, 14}};

    private WaveG4Test() {}

    private static void check(boolean ok, String msg) {
        if (!ok) {
            FAILS.add(msg);
            log("G4 FAIL: " + msg);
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

    private static BlockPos stake(int i) {
        return O.offset(STAKES[i][0], 0, STAKES[i][1]);
    }

    /** Flat stone pad under the footprint, air above, then the blueprint ops (clear pass, then blocks with companions). */
    private static void stamp(ServerLevel sl, Blueprint bp, BlockPos stake) {
        BlockPos a = bp.toWorld(stake, Direction.SOUTH, 0, 0, 0), b = bp.toWorld(stake, Direction.SOUTH, bp.width() - 1, 0, bp.depth() - 1);
        int x0 = Math.min(a.getX(), b.getX()) - 2, x1 = Math.max(a.getX(), b.getX()) + 2;
        int z0 = Math.min(a.getZ(), b.getZ()) - 2, z1 = Math.max(a.getZ(), b.getZ()) + 2;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = a.getY() - 3; y < a.getY(); y++) sl.setBlock(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState(), 2);
                sl.setBlock(new BlockPos(x, a.getY(), z), Blocks.DIRT_PATH.defaultBlockState(), 2);
                for (int y = a.getY() + 1; y <= a.getY() + bp.height() + 3; y++) sl.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            }
        }
        G2ArtPreview.place(sl, bp, stake);
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("G4 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 5000");
        sp.getServer().runCommand("title @a clear");

        sp.getServer().runOnServer(s -> {
            topUp(s, 4);   // the fast-path town starts empty: residents for the thought and forge checks
            look(player(s), O.getX() + 0.5, O.getY() + 2, O.getZ() + 0.5, O.getX() + 3, O.getY(), O.getZ());
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        int[] renownBefore = {0};
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            renownBefore[0] = st.renown;
            for (int i = 0; i < NAMES.length; i++) {
                Blueprint bp = BlueprintLibrary.get(Hearthholm.id(NAMES[i]));
                check(bp != null, "blueprint " + NAMES[i] + " is registered");
                if (bp == null) continue;
                check(BlueprintLibrary.requiredTier(bp.id()) >= 2, NAMES[i] + " needs at least a village");
                stamp(sl, bp, stake(i));
                log("G4 placed " + NAMES[i] + " " + bp.width() + "x" + bp.height() + "x" + bp.depth());
            }
            GreatWorks.check(sl, st);
            for (GreatWorks.Kind k : GreatWorks.Kind.values()) {
                check(GreatWorks.stands(s, st, k), k.id() + " stands after its blueprint was built");
            }
            check(GreatWorks.standingCount(s, st) == 4, "all four great buildings stand (" + GreatWorks.standingCount(s, st) + ")");
            check(st.renown - renownBefore[0] >= 4 * Balance.GREAT_WORK_RENOWN,
                    "each finished great building gave " + Balance.GREAT_WORK_RENOWN + " renown (" + (st.renown - renownBefore[0]) + ")");
            check(st.chronicle.stream().filter(c -> "great_work".equals(c.kind())).count() >= 4, "chronicle lists the great buildings");

            // lighthouse: earlier and weaker raids
            check(GreatWorks.raidStrength(s, st, 10) == 8, "lighthouse makes a raid of 10 come with 8 (" + GreatWorks.raidStrength(s, st, 10) + ")");
            check(GreatWorks.raidStrength(s, st, 1) == 1, "a raid never drops below 1 raider");
            check(GreatWorks.raidWarningTicks(s, st, 1200) == 2400, "lighthouse doubles the raid warning");

            // great forge: mending
            SettlerEntity smith = null;
            for (ResidentRecord r : st.residents) {
                if (sl.getEntity(r.uuid) instanceof SettlerEntity e) { smith = e; break; }
            }
            check(smith != null, "a loaded resident for the forge check");
            if (smith != null) {
                ItemStack sword = new ItemStack(Items.IRON_SWORD);
                sword.setDamageValue(200);
                smith.setItemSlot(EquipmentSlot.MAINHAND, sword);
                int mended = GreatWorks.mendAll(sl, st);
                int after = smith.getItemBySlot(EquipmentSlot.MAINHAND).getDamageValue();
                check(mended >= 1 && after == 200 - Math.max(1, sword.getMaxDamage() * Balance.GREAT_FORGE_REPAIR_PERCENT / 100),
                        "great forge mends a worn sword by " + Balance.GREAT_FORGE_REPAIR_PERCENT + "% (200 -> " + after + ")");
            }

            // daily renown: cathedral + monument
            int r0 = st.renown;
            GreatWorks.State.get(s).setLastDay(st, SettlementService.day(sl) - 1);
            GreatWorks.tick(sl, st);
            check(st.renown - r0 == Balance.GREAT_CATHEDRAL_RENOWN + Balance.GREAT_MONUMENT_RENOWN,
                    "cathedral and monument add daily renown (" + (st.renown - r0) + ")");
        });

        // thoughts arrive on the next 100-tick pass
        ctx.waitTicks(110);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            int blessed = 0, proud = 0, seen = 0;
            for (ResidentRecord r : st.residents) {
                if (!(sl.getEntity(r.uuid) instanceof SettlerEntity e)) continue;
                seen++;
                if (e.hasThought("cathedral")) blessed++;
                if (e.hasThought("proud")) proud++;
            }
            check(seen > 0 && blessed == seen, "every resident has the cathedral thought (" + blessed + "/" + seen + ")");
            check(seen > 0 && proud == seen, "every resident is proud of the monument (" + proud + "/" + seen + ")");

            // the saved state survives a codec round trip
            var enc = GreatWorks.State.CODEC.encodeStart(NbtOps.INSTANCE, GreatWorks.State.get(s)).getOrThrow();
            var dec = GreatWorks.State.CODEC.parse(NbtOps.INSTANCE, enc).getOrThrow();
            check(dec.standing().size() == 4, "saved state keeps the four standing buildings (" + dec.standing().size() + ")");

            // taking the heart away: the building no longer counts; putting it back restores it
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("lighthouse"));
            BlockPos heart = bp.toWorld(stake(1), Direction.SOUTH, 5, 21, 5);
            check(sl.getBlockState(heart).is(ModBlocks.LIGHTHOUSE_FIRE), "lighthouse fire sits at its blueprint spot");
            sl.setBlock(heart, Blocks.AIR.defaultBlockState(), 3);
            GreatWorks.check(sl, st);
            check(!GreatWorks.stands(s, st, GreatWorks.Kind.LIGHTHOUSE), "lighthouse stops counting without its fire");
            check(GreatWorks.raidStrength(s, st, 10) == 10, "no lighthouse, no weaker raids");
            sl.setBlock(heart, ModBlocks.LIGHTHOUSE_FIRE.defaultBlockState(), 3);
            check(GreatWorks.stands(s, st, GreatWorks.Kind.LIGHTHOUSE), "relighting the fire restores the lighthouse");

            // a heart alone (no building around) does not count
            BlockPos lone = O.offset(-6, 1, 30);
            sl.setBlock(lone.below(), Blocks.STONE.defaultBlockState(), 3);
            sl.setBlock(lone, ModBlocks.GREAT_ANVIL.defaultBlockState(), 3);
            int lonely = GreatWorks.builtBlocks(sl, lone, GreatWorks.Kind.GREAT_FORGE);
            check(lonely < GreatWorks.Kind.GREAT_FORGE.minBlocks, "a lone great anvil is not a forge (" + lonely + " blocks)");
            sl.setBlock(lone, Blocks.AIR.defaultBlockState(), 3);
            GreatWorks.check(sl, st);
            check(GreatWorks.stands(s, st, GreatWorks.Kind.GREAT_FORGE), "a second anvil placed and removed elsewhere leaves the real forge standing");
            check(GreatWorks.standingCount(s, st) == 4, "still four great buildings after the checks (" + GreatWorks.standingCount(s, st) + ")");
        });

        // screenshots
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        shot(ctx, sp, 0, -9, 11, -14, 0, 4, 12, "hh_g4_cathedral");
        shot(ctx, sp, 0, 0, 2.2, 4.5, 0, 2.6, 22, "hh_g4_cathedral_inside");
        shot(ctx, sp, 1, -11, 6, -8, 0, 13, 6, "hh_g4_lighthouse");
        shot(ctx, sp, 1, -4, 20, 1.0, 0, 20.5, 5, "hh_g4_lighthouse_top");
        shot(ctx, sp, 2, -8, 7, -9, 0, 3, 7, "hh_g4_great_forge");
        shot(ctx, sp, 2, -2.5, 1.0, 3.2, 0, 0.6, 8.5, "hh_g4_great_forge_inside");
        shot(ctx, sp, 3, -7, 4, -5, 0, 3.5, 6, "hh_g4_founder_monument");
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        // the Town Hall overview lists the great buildings
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.TownHallScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_g4_overview");
        ctx.setScreen(() -> null);

        log("G4 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " FAIL " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveG4Test failed: " + String.join("; ", FAILS));
    }

    /** Camera at (dx, dy, dz) from the building's front-centre point and looking at (tx, ty, tz) in the same frame. */
    private static void shot(ClientGameTestContext ctx, TestSingleplayerContext sp, int i, double dx, double dy, double dz,
                             double tx, double ty, double tz, String name) {
        sp.getServer().runOnServer(s -> {
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id(NAMES[i]));
            BlockPos f = bp.toWorld(stake(i), Direction.SOUTH, bp.width() / 2, 0, 0);
            double fx = f.getX() + 0.5, fy = f.getY() + 1, fz = f.getZ() + 0.5;
            look(player(s), fx + dx, fy + dy, fz + dz, fx + tx, fy + ty, fz + tz);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(25);
        ctx.takeScreenshot(name);
    }
}
