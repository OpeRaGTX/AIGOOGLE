package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.block.TownHallDeskBlock;
import io.github.operagtx.hearthholm.client.screen.ChronicleScreen;
import io.github.operagtx.hearthholm.client.screen.HhScreen;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * CHR: the pictures of the Founder's Chronicle. World scenes (no HUD) of a small showcase street and the town hall UI
 * (overview, hire, a settler card, the mine stake) in English, Russian and Ukrainian. Window 1280x720 at GUI scale 2;
 * {@code tools/chr_shots.py} crops (UI rectangles logged as "CHRSHOT rect") and shrinks them into
 * {@code textures/gui/chronicle/}. Run with HH_FAST_CHRSHOT=1.
 */
final class WaveCHRShotTest {
    private static BlockPos R;
    private record Built(Blueprint bp, BlockPos min, BlockPos max, List<Blueprint.BuildOp> ops) {}

    private WaveCHRShotTest() {}

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
    }

    private static Built build(ServerLevel l, String name, BlockPos stake) {
        Blueprint bp = BlueprintLibrary.get(Hearthholm.id(name));
        if (bp == null) throw new AssertionError("blueprint missing: " + name);
        var ops = bp.ops(stake, Direction.SOUTH);
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (var op : ops) {
            if (op.clear()) { l.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2); continue; }
            l.setBlock(op.pos(), op.state(), 3);
            if (op.companionPos() != null) l.setBlock(op.companionPos(), op.companionState(), 3);
            if (op.state().isAir()) continue;
            BlockPos q = op.pos();
            x0 = Math.min(x0, q.getX()); y0 = Math.min(y0, q.getY()); z0 = Math.min(z0, q.getZ());
            x1 = Math.max(x1, q.getX()); y1 = Math.max(y1, q.getY()); z1 = Math.max(z1, q.getZ());
        }
        return new Built(bp, new BlockPos(x0, y0, z0), new BlockPos(x1, y1, z1), ops);
    }

    private static BlockPos find(ServerLevel l, Built b, Block block) {
        return find(l, b, st -> st.is(block));
    }

    private static BlockPos find(ServerLevel l, Built b, java.util.function.Predicate<BlockState> what) {
        for (int x = b.min().getX(); x <= b.max().getX(); x++)
            for (int y = b.min().getY(); y <= b.max().getY(); y++)
                for (int z = b.min().getZ(); z <= b.max().getZ(); z++) {
                    BlockPos q = new BlockPos(x, y, z);
                    if (what.test(l.getBlockState(q))) return q;
                }
        return null;
    }

    /** Puts the camera inside the building, in the free spot on the target's floor farthest from it, looking at it. */
    private static void inside(ServerLevel l, ServerPlayer p, Built b, BlockPos target) {
        double best = -1;
        BlockPos cam = target;
        for (int x = b.min().getX() + 1; x < b.max().getX(); x++)
            for (int z = b.min().getZ() + 1; z < b.max().getZ(); z++) {
                BlockPos q = new BlockPos(x, target.getY(), z);
                if (!l.getBlockState(q).isAir() || !l.getBlockState(q.above()).isAir() || !l.getBlockState(q.below()).isSolid()) continue;
                double d = q.distSqr(target);
                if (d > best && d < 64) { best = d; cam = q; }
            }
        look(p, cam.getX() + 0.5, cam.getY() + 0.3, cam.getZ() + 0.5, target.getX() + 0.5, target.getY() + 0.4, target.getZ() + 0.5);
    }

    private static SettlerEntity settler(ServerLevel sl, Settlement st, int seed, Profession prof, double x, double y, double z, float yaw) {
        SettlerProfile profile = SettlerProfile.random(RandomSource.create(4100L + seed), seed % 2 == 0);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFood(SettlerEntity.MAX_FOOD);
        e.setHealth(e.getMaxHealth());
        e.snapTo(x, y, z, yaw, 0f);
        e.setYHeadRot(yaw);
        e.setYBodyRot(yaw);
        sl.addFreshEntity(e);
        st.residents.add(new ResidentRecord(e.getUUID(), profile));
        e.setProfession(prof);
        e.setNoAi(true);
        return e;
    }

    private static void world(ClientGameTestContext ctx, TestSingleplayerContext sp, String name) {
        ctx.setScreen(() -> null);
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(30);
        ctx.takeScreenshot("chr_" + name);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    private static void ui(ClientGameTestContext ctx, String name, String lang) {
        ctx.waitTicks(8);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof HhScreen h) {
                int[] b = h.bounds();
                log("CHRSHOT rect chr_" + name + "_" + lang + " " + b[0] + " " + b[1] + " " + b[2] + " " + b[3]);
            }
        });
        ctx.takeScreenshot("chr_" + name + "_" + lang);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        TestKit.setWindow(ctx, 1280, 720);
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("weather clear");
        final BlockPos[] at = new BlockPos[8];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            p.getInventory().clearContent();
            R = O.offset(260, 0, 0);
            for (int dx = -30; dx <= 70; dx++)
                for (int dz = -30; dz <= 60; dz++) {
                    for (int dy = 0; dy <= 24; dy++) l.setBlock(R.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    l.setBlock(R.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    l.setBlock(R.offset(dx, -2, dz), Blocks.DIRT.defaultBlockState(), 2);
                }
            // a dirt path along the street
            for (int dx = -30; dx <= 70; dx++) for (int dz = 17; dz <= 19; dz++) l.setBlock(R.offset(dx, -1, dz), Blocks.DIRT_PATH.defaultBlockState(), 2);
            Settlement st = town(s);
            Built house = build(l, "small_house", R);
            Built ware = build(l, "warehouse", R.offset(20, 0, 0));
            Built tav = build(l, "tavern", R.offset(42, 0, 0));
            log("CHRSHOT house " + house.min().toShortString() + ".." + house.max().toShortString() + " warehouse " + ware.min().toShortString()
                    + ".." + ware.max().toShortString() + " tavern " + tav.min().toShortString() + ".." + tav.max().toShortString());
            at[0] = find(l, house, st0 -> st0.getBlock() instanceof net.minecraft.world.level.block.BedBlock);
            at[1] = find(l, ware, ModBlocks.WAREHOUSE_LEDGER);
            at[2] = find(l, tav, ModBlocks.TAVERN_KEG);
            log("CHRSHOT targets bed=" + at[0] + " ledger=" + at[1] + " keg=" + at[2]);
            // a field across the street: farmland and ripe wheat round a water line, the farmer's barrel at the corner
            BlockPos f = R.offset(0, 0, 26);
            for (int dx = 0; dx < 13; dx++)
                for (int dz = 0; dz < 9; dz++) {
                    BlockPos q = f.offset(dx, -1, dz);
                    if (dz == 4) { l.setBlock(q, Blocks.WATER.defaultBlockState(), 2); continue; }
                    l.setBlock(q, Blocks.FARMLAND.defaultBlockState(), 2);
                    BlockState crop = (dx < 4 ? Blocks.CARROTS : dx < 8 ? Blocks.WHEAT : Blocks.POTATOES).defaultBlockState();
                    l.setBlock(q.above(), crop.setValue(CropBlock.AGE, dx % 5 == 2 ? 4 : 7), 2);
                }
            l.setBlock(f.offset(-1, 0, -1), ModBlocks.FARM_MARKER.defaultBlockState(), 3);
            at[3] = f;
            SettlerEntity farmer = settler(l, st, 1, Professions.FARMER, f.getX() + 5.5, f.getY(), f.getZ() + 2.5, 200f);
            farmer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_HOE));
            settler(l, st, 2, Professions.FARMER, f.getX() + 9.5, f.getY(), f.getZ() + 6.5, 160f).setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.WHEAT));
            // people on the street
            settler(l, st, 3, Professions.CARPENTER, R.getX() + 12.5, R.getY(), R.getZ() + 18.5, 0f);
            settler(l, st, 4, Professions.COOK, R.getX() + 14.0, R.getY(), R.getZ() + 18.2, 90f);
            settler(l, st, 5, Professions.INNKEEPER, at[2] != null ? at[2].getX() + 0.5 : R.getX() + 46.5, R.getY(), at[2] != null ? at[2].getZ() + 1.5 : R.getZ() + 4.5, 180f);
            // a palisade line with a gate east of the field
            BlockPos pal = R.offset(24, 0, 30);
            for (int i = 0; i < 15; i++) {
                if (i == 7) continue;
                l.setBlock(pal.offset(i, 0, 0), ModBlocks.PALISADE.defaultBlockState(), 3);
            }
            l.setBlock(pal.offset(7, 0, 0), ModBlocks.PALISADE_GATE.defaultBlockState(), 3);
            at[4] = pal.offset(7, 0, 0);
            settler(l, st, 6, Professions.GUARD, pal.getX() + 5.5, pal.getY(), pal.getZ() - 2.5, 0f).setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            settler(l, st, 7, Professions.GUARD, pal.getX() + 9.5, pal.getY(), pal.getZ() - 2.0, 20f).setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            // the podium: a gilded desk and three cups on stone plinths
            BlockPos pod = R.offset(50, 0, 30);
            l.setBlock(pod.offset(2, 0, 2), ModBlocks.TOWN_HALL_DESK.defaultBlockState().setValue(TownHallDeskBlock.GILDED, true), 3);
            l.setBlock(pod.offset(-1, 0, 2), Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
            l.setBlock(pod.offset(-1, 1, 2), Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
            l.setBlock(pod.offset(-1, 2, 2), ModBlocks.SEASON_CUP_GOLD.defaultBlockState(), 3);
            l.setBlock(pod.offset(-2, 0, 2), Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
            l.setBlock(pod.offset(-2, 1, 2), ModBlocks.SEASON_CUP_SILVER.defaultBlockState(), 3);
            l.setBlock(pod.offset(0, 0, 2), Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
            l.setBlock(pod.offset(0, 1, 2), ModBlocks.SEASON_CUP_BRONZE.defaultBlockState(), 3);
            at[5] = pod;
        });
        ctx.waitTicks(20);

        // ---- world scenes
        sp.getServer().runOnServer(s -> look(player(s), R.getX() - 4.5, R.getY() + 6, R.getZ() + 27.5, R.getX() + 22, R.getY() + 2, R.getZ() + 8));
        world(ctx, sp, "town");
        sp.getServer().runOnServer(s -> { if (at[0] != null) inside(s.overworld(), player(s), build0(s, "small_house", R), at[0]); });
        world(ctx, sp, "house");
        sp.getServer().runOnServer(s -> { if (at[1] != null) inside(s.overworld(), player(s), build0(s, "warehouse", R.offset(20, 0, 0)), at[1]); });
        world(ctx, sp, "warehouse");
        sp.getServer().runOnServer(s -> { if (at[2] != null) inside(s.overworld(), player(s), build0(s, "tavern", R.offset(42, 0, 0)), at[2]); });
        world(ctx, sp, "tavern");
        sp.getServer().runOnServer(s -> look(player(s), at[3].getX() - 2.5, at[3].getY() + 3.2, at[3].getZ() - 2.5, at[3].getX() + 6.5, at[3].getY(), at[3].getZ() + 4.5));
        world(ctx, sp, "farm");
        sp.getServer().runOnServer(s -> look(player(s), at[4].getX() - 2.5, at[4].getY() + 1.2, at[4].getZ() - 7.5, at[4].getX() + 0.5, at[4].getY() + 1, at[4].getZ()));
        world(ctx, sp, "palisade");
        sp.getServer().runOnServer(s -> look(player(s), at[5].getX() + 0.5, at[5].getY() + 1.8, at[5].getZ() + 6.5, at[5].getX() + 0.5, at[5].getY() + 1, at[5].getZ() + 2));
        world(ctx, sp, "podium");

        // ---- the UI in three languages
        final java.util.UUID[] miner = new java.util.UUID[1];
        // back home first: after the showcase 260 blocks away the town's chunks are unloaded and the miner would vanish with them
        sp.getServer().runOnServer(s -> player(s).teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 3.5, java.util.Set.of(), 0f, 20f, false));
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {   // a fast wave starts from a world without the mine marker
            var l = s.overworld();
            if (!(l.getBlockEntity(MINE) instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity)) {
                l.setBlock(MINE, ModBlocks.MINE_MARKER.defaultBlockState(), 3);
                SettlementService.onWorkSitePlaced(l, MINE, player(s));
            }
        });
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            SettlerEntity m = settler(s.overworld(), st, 11, Professions.MINER, DESK.getX() + 1.5, DESK.getY(), DESK.getZ() + 1.5, 0f);
            m.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
            miner[0] = m.getUUID();
        });
        for (String lang : new String[]{"en_us", "ru_ru", "uk_ua"}) {
            TestKit.setLang(ctx, lang);
            sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
            ctx.waitForScreen(TownHallScreen.class);
            ctx.clickScreenButton("gui.hearthholm.tab.overview");
            ui(ctx, "hall", lang);
            ctx.clickScreenButton("gui.hearthholm.tab.hire");
            ui(ctx, "hire", lang);
            ctx.setScreen(() -> null);
            sp.getServer().runOnServer(s -> {
                if (s.overworld().getEntity(miner[0]) instanceof SettlerEntity m) SettlementService.openSettler(player(s), m);
                else throw new AssertionError("CHRSHOT miner gone");
            });
            ctx.waitForScreen(SettlerScreen.class);
            ui(ctx, "settler", lang);
            ctx.setScreen(() -> null);
            sp.getServer().runOnServer(s -> SettlementService.openWorkSite(player(s), MINE));
            ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.ZoneMapScreen.class);   // the miner's stone opens its zone map
            ui(ctx, "mine", lang);
            ctx.setScreen(() -> null);
            // the chronicle itself, for the report
            ctx.runOnClient(mc -> ChronicleScreen.openArticle("town_hall_desk"));
            ctx.waitForScreen(ChronicleScreen.class);
            ctx.waitTicks(10);
            ctx.takeScreenshot("chr_book_" + lang);
            if (lang.equals("ru_ru")) {   // a tour of the book for the report: path + contents, a chapter title, a picture, a long item list, extras
                Runnable[] tour = {() -> ChronicleScreen.openSpread(0), () -> ChronicleScreen.openChapter(1), () -> ChronicleScreen.openArticle("hire"),
                        () -> ChronicleScreen.openArticle("food"), () -> ChronicleScreen.openArticle("palisade"), () -> ChronicleScreen.openArticle("furniture")};
                for (int i = 0; i < tour.length; i++) {
                    Runnable r = tour[i];
                    ctx.runOnClient(mc -> r.run());
                    ctx.waitTicks(6);
                    ctx.takeScreenshot("chr_tour_" + i);
                }
            }
            ctx.setScreen(() -> null);
        }
        TestKit.setLang(ctx, "en_us");
        log("CHRSHOT done");
    }

    /** The bounds of an already built showcase blueprint (no rebuild: the ops are only measured). */
    private static Built build0(net.minecraft.server.MinecraftServer s, String name, BlockPos stake) {
        Blueprint bp = BlueprintLibrary.get(Hearthholm.id(name));
        var ops = bp.ops(stake, Direction.SOUTH);
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (var op : ops) {
            if (op.clear() || op.state().isAir()) continue;
            BlockPos q = op.pos();
            x0 = Math.min(x0, q.getX()); y0 = Math.min(y0, q.getY()); z0 = Math.min(z0, q.getZ());
            x1 = Math.max(x1, q.getX()); y1 = Math.max(y1, q.getY()); z1 = Math.max(z1, q.getZ());
        }
        return new Built(bp, new BlockPos(x0, y0, z0), new BlockPos(x1, y1, z1), ops);
    }
}
