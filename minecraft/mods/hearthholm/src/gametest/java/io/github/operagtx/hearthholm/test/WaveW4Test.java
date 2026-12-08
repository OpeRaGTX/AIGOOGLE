package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.TerritoryMapScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.Land;
import io.github.operagtx.hearthholm.settlement.Quarters;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.TerritoryMask;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.zone.WorkZone;
import io.github.operagtx.hearthholm.zone.ZoneMapService;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W4: the town's land, quarters bought with boundary stakes and the herder's hunting grounds.
 * <ol>
 *   <li>the automatic land is the old circle of the rank, its cell count fits the hall's budget;</li>
 *   <li>a neighbour founded close by: the two circles are split, no column belongs to both towns;</li>
 *   <li>painting the land on the hall map (C2S edits): erase here, paint there; over the budget is refused; a neighbour's
 *   cells are never taken; "back to the circle" restores the automatic land;</li>
 *   <li>two boundary stakes offer a quarter away from the town; a click buys it for hearth marks; it is the town's land,
 *   work sites in it register; a quarter over the neighbour or too far is refused; sneak-click twice gives one up;
 *   land and quarters survive saving;</li>
 *   <li>hunting grounds: no grounds - no prey; drawn grounds - only game inside them and never on the neighbour's land;
 *   a real herder kills the cow in the grounds and leaves the neighbour's cow alone.</li>
 * </ol>
 */
final class WaveW4Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW4Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W4 FAIL: " + m);
        }
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int t = 0; t < maxTicks; t += 10) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static SettlerEntity adult(ServerLevel l, Settlement st, int nameIdx, BlockPos pos, Profession prof) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 7, 5, 6), List.of(Hearthholm.id("hardworking")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(SettlementService.day(l)));
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        e.setProfession(prof);
        return e;
    }

    private static BlockPos ground(ServerLevel l, int x, int z) {
        return new BlockPos(x, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private static Animal cow(ServerLevel l, BlockPos at) {
        Animal c = EntityTypes.COW.create(l, EntitySpawnReason.COMMAND);
        c.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        c.setPersistenceRequired();
        c.setNoAi(true);
        l.addFreshEntity(c);
        return c;
    }

    /** Local grid cell of a world block on the hall map. */
    private static int lx(Settlement st, int x) { return Math.floorDiv(x, TerritoryMask.cellSize()) - st.closedZone.originCellX(st); }
    private static int lz(Settlement st, int z) { return Math.floorDiv(z, TerritoryMask.cellSize()) - st.closedZone.originCellZ(st); }

    private static Payloads.TerritoryEdit land(int op, int x0, int z0, int x1, int z1) {
        return new Payloads.TerritoryEdit(DESK, op, List.of(new Payloads.Rect(x0, z0, x1, z1)), Payloads.TerritoryEdit.LAYER_LAND);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W4 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final Map<String, UUID> ids = new java.util.HashMap<>();
        final int[] r = new int[1];
        final BlockPos[] qa = new BlockPos[2];

        // ---- 1. the automatic land ----------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            SettlementManager m = SettlementManager.get(s);
            Settlement st = town(s);
            Land.refresh(m);
            r[0] = st.radius();
            int budget = Land.budget(st), cells = st.land.cellCount();
            log("W4 land: radius=" + r[0] + " budget=" + budget + " cells=" + cells + " edited=" + st.land.edited);
            check(st.land.ready() && !st.land.edited, "the land is filled automatically and not marked as painted");
            check(cells > budget * 0.9 && cells < budget * 1.1, "automatic land fits the budget: " + cells + " of " + budget);
            BlockPos c = st.center;
            check(st.contains(Level.OVERWORLD, c.offset(r[0] - 6, 0, 0)), "inside the old circle is the town's land");
            check(!st.contains(Level.OVERWORLD, c.offset(r[0] + 8, 0, 0)), "beyond the old circle is not");
        });

        // ---- 2. a neighbour close by: the circles are split ---------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            SettlementManager m = SettlementManager.get(s);
            Settlement st = town(s);
            BlockPos nc = st.center.offset(r[0] + 24, 0, 0);
            Settlement nb = m.create(UUID.randomUUID(), "Neighbour", Level.OVERWORLD, nc);
            ids.put("nb", nb.id);
            Land.refresh(m);
            int both = 0, mine = 0, theirs = 0;
            for (int x = st.center.getX(); x <= nc.getX(); x += 2)
                for (int z = st.center.getZ() - 30; z <= st.center.getZ() + 30; z += 2) {
                    boolean a = st.inLand(x, z), b = nb.inLand(x, z);
                    if (a && b) both++;
                    if (a) mine++;
                    if (b) theirs++;
                }
            log("W4 split: mine=" + mine + " theirs=" + theirs + " both=" + both);
            check(both == 0, "no column belongs to both towns: " + both);
            check(mine > 0 && theirs > 0, "both towns keep land between them");
            check(m.at(Level.OVERWORLD, st.center.offset(6, 0, 0)) == st && m.at(Level.OVERWORLD, nc.offset(-6, 0, 0)) == nb, "each hall stands on its own land");
        });

        // ---- 3. painting the land on the hall map ----------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            SettlementManager m = SettlementManager.get(s);
            Settlement st = town(s);
            Settlement nb = m.byId(ids.get("nb"));
            ServerPlayer p = player(s);
            p.teleportTo(l, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
            BlockPos c = st.center;
            int before = st.land.cellCount();
            // erase a 4 x 4 cell patch on the west edge
            int wx = lx(st, c.getX() - r[0] + 10), wz = lz(st, c.getZ());
            check(TerritoryMask.handleEdit(p, land(Payloads.TerritoryEdit.CLEAR, wx, wz - 1, wx + 3, wz + 2)), "erasing land is applied");
            int erased = before - st.land.cellCount();
            check(erased > 0 && st.land.edited, "cells erased (" + erased + ") and the land marked as painted");
            check(!st.inLand(c.getX() - r[0] + 12, c.getZ()), "the erased patch is no longer the town's");
            // paint the same number of cells north, beyond the old circle
            int nx = lx(st, c.getX()), nz = lz(st, c.getZ() - r[0] - 6);
            int had = st.land.cellCount();
            check(TerritoryMask.handleEdit(p, land(Payloads.TerritoryEdit.SET, nx - 1, nz, nx + 1, nz + 1)), "painting within the budget is applied");
            check(st.land.cellCount() > had && st.inLand(c.getX(), c.getZ() - r[0] - 4), "the painted cells north are the town's land");
            // over the budget: refused, nothing changes
            int now = st.land.cellCount();
            int n = st.closedZone.size();
            check(!TerritoryMask.handleEdit(p, land(Payloads.TerritoryEdit.SET, 0, 0, n - 1, 9)), "painting past the budget is refused");
            check(st.land.cellCount() == now, "a refused stroke changes nothing");
            // the neighbour's cells: erase room first, then paint over the neighbour's hall - its cells stay its own
            TerritoryMask.handleEdit(p, land(Payloads.TerritoryEdit.CLEAR, wx, wz - 6, wx + 3, wz - 2));
            int ex = lx(st, nb.center.getX()), ez = lz(st, nb.center.getZ());
            if (ex >= 0 && ex < n) TerritoryMask.handleEdit(p, land(Payloads.TerritoryEdit.SET, ex - 1, ez - 1, Math.min(n - 1, ex + 1), ez + 1));
            check(!st.inLand(nb.center.getX(), nb.center.getZ()) && nb.inLand(nb.center.getX(), nb.center.getZ()), "a neighbour's land is never taken");
            // map snapshot carries land, foreign and budget
            Payloads.TerritoryMapData d = TerritoryMask.snapshot(l, st);
            int foreign = 0;
            for (long w : d.foreignBits()) foreign += Long.bitCount(w);
            check(d.landCells() == st.land.cellCount() && d.landBudget() == Land.budget(st) && foreign > 0, "the map shows land " + d.landCells() + "/" + d.landBudget() + ", foreign cells " + foreign);
            // back to the circle
            check(TerritoryMask.handleEdit(p, land(Payloads.TerritoryEdit.CLEAR_ALL, 0, 0, 0, 0)), "reset is applied");
            check(!st.land.edited && st.inLand(c.getX() - r[0] + 12, c.getZ()) && !st.inLand(c.getX(), c.getZ() - r[0] - 4), "reset restores the automatic circle");
        });

        ctx.runOnClient(mc -> mc.setScreenAndShow(null));   // the land edits above opened the hall map
        ctx.waitTicks(5);

        // ---- 4. a quarter with two boundary stakes ----------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            SettlementManager m = SettlementManager.get(s);
            Settlement st = town(s);
            ServerPlayer p = player(s);
            p.getInventory().add(new ItemStack(ModItems.HEARTH_MARK, 64));
            p.getInventory().add(new ItemStack(ModItems.HEARTH_MARK, 64));
            BlockPos c = st.center;
            // a quarter north-west, out of the town and away from the neighbour (east)
            BlockPos a = ground(l, c.getX() - 30, c.getZ() - r[0] - 40), b = ground(l, c.getX() - 7, c.getZ() - r[0] - 24);
            qa[0] = a; qa[1] = b;
            for (BlockPos q : new BlockPos[]{a, b}) {
                if (!l.getBlockState(q.below()).isSolid()) l.setBlock(q.below(), Blocks.DIRT.defaultBlockState(), 3);
                l.setBlock(q, ModBlocks.BOUNDARY_STAKE.defaultBlockState(), 3);
            }
            Quarters.reset();
            int marks0 = io.github.operagtx.hearthholm.town.Caravan.marks(l, st, p);
            Quarters.onPlaced(p, l, a);
            Quarters.onPlaced(p, l, b);
            check(Quarters.offers == 1, "two stakes make an offer: " + Quarters.offers);
            Land.Quarter q = Land.Quarter.of(a.getX(), a.getZ(), b.getX(), b.getZ());
            int price = Land.price(Land.newArea(st, q));
            Quarters.onUsed(p, l, b);
            check(Quarters.bought == 1 && st.land.quarters.contains(q), "a click on the stake buys the quarter");
            int marks1 = io.github.operagtx.hearthholm.town.Caravan.marks(l, st, p);
            check(marks0 - marks1 == price && price > 0, "the quarter costs " + price + " marks (paid " + (marks0 - marks1) + ")");
            int mx = (q.x0() + q.x1()) / 2, mz = (q.z0() + q.z1()) / 2;
            check(st.contains(Level.OVERWORLD, ground(l, mx, mz)) && m.at(Level.OVERWORLD, ground(l, mx, mz)) == st, "the quarter is the town's land, apart from the town");
            check(l.getBlockState(ground(l, a.getX(), b.getZ()).below()).is(ModBlocks.BOUNDARY_STAKE) || l.getBlockState(ground(l, a.getX(), b.getZ())).is(ModBlocks.BOUNDARY_STAKE)
                    || l.getBlockState(ground(l, b.getX(), a.getZ()).below()).is(ModBlocks.BOUNDARY_STAKE), "the other corners get stakes");
            // a work site inside the quarter registers, and the chunk scan finds it again
            BlockPos hm = ground(l, mx, mz);
            l.setBlock(hm, ModBlocks.HUNT_MARKER.defaultBlockState(), 3);
            SettlementService.onWorkSitePlaced(l, hm, null);
            check(st.sites.stream().anyMatch(rec -> rec.pos().equals(hm)), "a work site in the quarter belongs to the town");
            st.sites.removeIf(rec -> rec.pos().equals(hm));
            st.discoverWorkSites(l);
            check(st.sites.stream().anyMatch(rec -> rec.pos().equals(hm)), "the territory scan walks the quarter's chunks");
            l.setBlock(hm, Blocks.AIR.defaultBlockState(), 3);
            st.sites.removeIf(rec -> rec.pos().equals(hm));
            // refused: over the neighbour, too far
            Settlement nb = m.byId(ids.get("nb"));
            int offers = Quarters.offers;
            Quarters.onPlaced(p, l, ground(l, nb.center.getX() - r[0] - 40, nb.center.getZ() + 4).atY(nb.center.getY()));
            Quarters.onPlaced(p, l, nb.center.offset(4, 0, 4));
            check(Quarters.offers == offers && Quarters.bought == 1, "a quarter over the neighbour's land is refused");
            Quarters.reset();
            Quarters.onPlaced(p, l, c.offset(Balance.QUARTER_MAX_DISTANCE + 40, 0, 0));
            Quarters.onPlaced(p, l, c.offset(Balance.QUARTER_MAX_DISTANCE + 60, 0, 20));
            check(Quarters.offers == 0, "a quarter too far from the hall is refused");
            // give one up: sneak + click twice
            Land.Quarter small = Land.Quarter.of(c.getX() + 3, c.getZ() - r[0] - 70, c.getX() + 12, c.getZ() - r[0] - 62);
            Quarters.grant(l, st, small);
            p.setShiftKeyDown(true);
            BlockPos in = new BlockPos(small.x0() + 2, c.getY(), small.z0() + 2);
            Quarters.onUsed(p, l, in);
            Quarters.onUsed(p, l, in);
            p.setShiftKeyDown(false);
            check(Quarters.released == 1 && !st.land.quarters.contains(small), "sneak + click twice gives the quarter up");
            // saving keeps the land
            var tag = Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).getOrThrow();
            Settlement back = Settlement.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
            check(back.land.quarters.equals(st.land.quarters) && back.land.edited == st.land.edited && back.land.cellCount() == st.land.cellCount(),
                    "land and quarters survive saving");
            // an older save without the new fields: every town gets its own land, lab, harbour and closed zone (no shared default)
            net.minecraft.nbt.CompoundTag old = ((net.minecraft.nbt.CompoundTag) tag).copy();
            for (String k : new String[]{"land", "lab", "harbor", "closed_zone"}) old.remove(k);
            Settlement o1 = Settlement.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow(), o2 = Settlement.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow();
            check(o1.land != o2.land && o1.lab != o2.lab && o1.harbor != o2.harbor && o1.closedZone != o2.closedZone,
                    "towns loaded from an older save do not share one land / lab / harbour / closed zone");
            Quarters.reset();
            Quarters.onPlaced(p, l, a);   // the pending first corner glows while the stake is in hand (screenshot)
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.BOUNDARY_STAKE, 8));
            Vec3 eye = new Vec3(b.getX() + 6.5, b.getY() + 3, b.getZ() + 8.5);
            Vec3 at = new Vec3((a.getX() + b.getX()) / 2.0, a.getY(), (a.getZ() + b.getZ()) / 2.0);
            Vec3 dv = at.subtract(eye.add(0, 1.62, 0));
            float yaw = (float) (Mth.atan2(dv.z, dv.x) * Mth.RAD_TO_DEG) - 90f;
            float pitch = (float) -(Mth.atan2(dv.y, Math.sqrt(dv.x * dv.x + dv.z * dv.z)) * Mth.RAD_TO_DEG);
            p.teleportTo(l, eye.x, eye.y, eye.z, java.util.Set.of(), yaw, pitch, false);
        });
        ctx.waitTicks(50);
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));   // the map packet from the land edits can land late
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_w4_quarter");

        // the hall map, land layer
        Payloads.TerritoryMapData[] snap = new Payloads.TerritoryMapData[1];
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
            snap[0] = TerritoryMask.snapshot(s.overworld(), town(s));
        });
        ctx.runOnClient(mc -> TerritoryMapScreen.show(snap[0]));
        ctx.waitForScreen(TerritoryMapScreen.class);
        ctx.waitTicks(20);
        List<String> cut = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TerritoryMapScreen ts ? ts.truncatedLabels() : List.of("no screen"));
        check(cut.isEmpty(), "land map labels fit: " + cut);
        ctx.takeScreenshot("hh_w4_land_map");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        ctx.waitTicks(5);

        // ---- 5. hunting grounds ---------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            SettlementManager m = SettlementManager.get(s);
            Settlement st = town(s);
            Settlement nb = m.byId(ids.get("nb"));
            BlockPos c = st.center;
            // the sign between the town and the neighbour: its full grid also covers some of the neighbour's land
            BlockPos sign = ground(l, c.getX() + r[0] / 2 + 6, c.getZ() + 14);
            l.setBlock(sign, ModBlocks.HUNT_MARKER.defaultBlockState(), 3);
            SettlementService.onWorkSitePlaced(l, sign, null);
            ids.put("sign", new UUID(sign.asLong(), 0));
            Animal mineCow = cow(l, ground(l, sign.getX() - 6, sign.getZ() + 4));
            BlockPos nbSpot = ground(l, nb.center.getX() - 8, sign.getZ() + 4);
            Animal theirCow = cow(l, nbSpot);
            ids.put("mineCow", mineCow.getUUID());
            ids.put("theirCow", theirCow.getUUID());
            check(nb.inLand(nbSpot.getX(), nbSpot.getZ()), "the second cow stands on the neighbour's land");
            SettlerEntity herder = adult(l, st, 41, ground(l, sign.getX() - 2, sign.getZ()), Professions.HERDER);
            herder.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            ids.put("herder", herder.getUUID());
            check(HerderJob.grounds(l, st).isEmpty() && HerderJob.prey(l, herder, st) == null, "no hunting grounds drawn: no prey at all");
            WorkSiteBlockEntity w = (WorkSiteBlockEntity) l.getBlockEntity(sign);
            WorkZone z = w.zoneForEdit();
            z.setRect(WorkZone.SURFACE, 0, 0, z.size() - 1, z.size() - 1, true);
            w.zoneChanged();
            Animal prey = HerderJob.prey(l, herder, st);
            check(prey != null && prey.getUUID().equals(mineCow.getUUID()), "with grounds drawn the prey is the cow in them: " + (prey == null ? "none" : prey.getUUID()));
            check(!HerderJob.huntable(l, st, theirCow), "the cow on the neighbour's land is never game, even inside the grounds");
            // shrink the grounds to the west half: the cow outside them is no longer game
            z.setRect(WorkZone.SURFACE, z.cellX(mineCow.getBlockX()) + 2, 0, z.size() - 1, z.size() - 1, false);
            w.zoneChanged();
            check(HerderJob.huntable(l, st, mineCow), "the cow inside the shrunk grounds is still game");
            Animal outside = cow(l, ground(l, sign.getX() + 30, sign.getZ() - 4));
            ids.put("outsideCow", outside.getUUID());
            check(!st.land.ready() || !HerderJob.huntable(l, st, outside), "a cow outside the grounds is not game");
            mineCow.setNoAi(false);
            theirCow.setNoAi(false);
        });
        sp.getServer().runCommand("time set " + (Balance.WORKDAY_START_TICK + Balance.workdayTicks() * 6L / 10));   // the second half of the workday: hunting time
        int killed = waitFor(ctx, sp, 1600, s -> {
            var e = s.overworld().getEntity(ids.get("mineCow"));
            return e == null || !e.isAlive();
        });
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            log("W4 hunt: killed after " + killed + " ticks");
            check(killed >= 0, "the herder hunts the cow inside the grounds");
            var their = l.getEntity(ids.get("theirCow"));
            check(their != null && their.isAlive(), "the neighbour's cow stays alive");
            var out = l.getEntity(ids.get("outsideCow"));
            check(out != null && out.isAlive(), "the cow outside the grounds stays alive");
        });
        // the hunting grounds map
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            BlockPos sign = BlockPos.of(ids.get("sign").getMostSignificantBits());
            p.teleportTo(l, sign.getX() + 0.5, sign.getY(), sign.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
            if (l.getBlockEntity(sign) instanceof WorkSiteBlockEntity w) ZoneMapService.open(p, w, town(s));
        });
        ctx.waitTicks(30);
        ctx.takeScreenshot("hh_w4_hunt_map");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            for (String k : new String[]{"herder", "theirCow", "outsideCow"}) {
                UUID u = ids.get(k);
                if (u != null && l.getEntity(u) != null) l.getEntity(u).discard();
            }
            SettlementManager.get(s).remove(ids.get("nb"));
            Land.refresh(SettlementManager.get(s));
        });
        log("W4 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
