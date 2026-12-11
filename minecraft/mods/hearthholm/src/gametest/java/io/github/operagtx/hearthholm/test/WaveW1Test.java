package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.client.screen.LabScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity;
import io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W1: the scientist-engineer. A laboratory with a research table; research queued in the tree (prerequisites, cascade
 * cancel), paid from the warehouse all at once and worked off at the table; assembled ballista and crop duster land in
 * the warehouse. An archer mans a ballista and shoots a far monster; the crop duster takes coal and seats the player;
 * a searchlight marks monsters at night and keeps natural spawns away.
 */
final class WaveW1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW1Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W1 FAIL: " + m);
        }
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

    private static Husk husk(ServerLevel l, BlockPos at) {
        Husk h = net.minecraft.world.entity.EntityTypes.HUSK.create(l, EntitySpawnReason.COMMAND);
        h.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        h.setPersistenceRequired();
        h.setNoAi(true);
        l.addFreshEntity(h);
        return h;
    }

    private static void act(ServerPlayer p, BlockPos table, int action, String arg, int index) {
        Lab.handle(p, new Payloads.LabAction(table, action, arg, index));
    }

    private static void fill(ServerLevel l, BlockPos chest, ItemStack... items) {
        l.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
        if (l.getBlockEntity(chest) instanceof Container c) for (int i = 0; i < items.length; i++) c.setItem(i, items[i]);
    }

    private static ItemStack st(net.minecraft.world.item.Item item, int n) { return new ItemStack(item, n); }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W1 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final UUID[] ids = new UUID[6];   // engineer, archer, ballista, husk, plane, glow husk
        final BlockPos table = O.offset(20, 0, -10);
        final boolean[] labOk = new boolean[1];
        int r0 = Balance.LAB_RESEARCH_TICKS, c0 = Balance.LAB_CRAFT_TICKS, p0 = Balance.LAB_PLANE_TICKS;
        Balance.LAB_RESEARCH_TICKS = 300;
        Balance.LAB_CRAFT_TICKS = 200;
        Balance.LAB_PLANE_TICKS = 300;

        // ---- 1. registrations and the laboratory ------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            check(Professions.ENGINEER != null && Professions.ENGINEER.id().equals(Workshop.LABORATORY.profession()), "the engineer profession is registered");
            check(ModItems.CROP_DUSTER != null && ModItems.BALLISTA != null && ModItems.SEARCHLIGHT != null, "W1 items are registered");
            check(Hearthholm.SEARCHLIGHT_POI != null, "the searchlight POI is registered");
            BlockState planks = Blocks.OAK_PLANKS.defaultBlockState(), roof = Blocks.SPRUCE_PLANKS.defaultBlockState();
            box(l, 17, 0, -11, 23, 3, -6, planks, roof);
            door(l, O.offset(20, 0, -6));
            for (int x = 18; x <= 22; x++) if (x != 20) l.setBlock(O.offset(x, 1, -6), Blocks.GLASS_PANE.defaultBlockState(), 3);
            l.setBlock(O.offset(18, 2, -10), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            l.setBlock(O.offset(22, 2, -10), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            l.setBlock(O.offset(18, 0, -10), Blocks.BOOKSHELF.defaultBlockState(), 3);
            l.setBlock(O.offset(22, 0, -10), Blocks.BOOKSHELF.defaultBlockState(), 3);
            l.setBlock(table, ModBlocks.RESEARCH_TABLE.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            SettlementService.onWorkshopPlaced(l, table, player(s));
            st.councilOff |= io.github.operagtx.hearthholm.town.council.Council.Area.HIRE.bit;
            st.rescan(l);
            labOk[0] = Lab.table(st, table) != null;
            check(labOk[0], "the research table makes a valid laboratory");
            log("W1 lab table=" + Lab.table(st, table) + " workshops=" + st.workshops.contains(table));
            for (var b : st.buildings)
                if (b.stations().contains(table) || b.anchor().equals(table))
                    log("W1 lab building roles=" + b.roles() + " problem=" + b.problem() + " size=" + b.size() + " stations=" + b.stations());
        });

        // ---- 2. the queue: prerequisites, the cap, cascade cancel -------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), table.getX() + 0.5, table.getY(), table.getZ() + 2.5, java.util.Set.of(), 180f, 20f, false);
            act(p, table, Payloads.LabAction.RESEARCH, "ballista", 0);
            check(st.lab.queue.isEmpty(), "a research whose prerequisite is not done or queued is refused");
            act(p, table, Payloads.LabAction.ASSEMBLE, "ballista", 0);
            check(st.lab.queue.isEmpty(), "a machine cannot be assembled before its research");
            for (String t : List.of("drafting", "ballista", "lenses", "searchlight")) act(p, table, Payloads.LabAction.RESEARCH, t, 0);
            check(st.lab.queue.equals(List.of("t:drafting", "t:ballista", "t:lenses", "t:searchlight")), "branches queue after their prerequisite: " + st.lab.queue);
            act(p, table, Payloads.LabAction.RESEARCH, "lenses", 0);
            check(st.lab.queue.size() == 4, "the same research is not queued twice");
            act(p, table, Payloads.LabAction.CANCEL, "", 2);
            check(st.lab.queue.equals(List.of("t:drafting", "t:ballista")), "cancelling lenses also drops the searchlight that needs it: " + st.lab.queue);
            for (String t : List.of("engine", "plane")) act(p, table, Payloads.LabAction.RESEARCH, t, 0);
            check(st.lab.queue.equals(List.of("t:drafting", "t:ballista", "t:engine", "t:plane")), "the engine branch queues: " + st.lab.queue);
        });

        // ---- 3. the engineer waits for materials, then pays all at once -------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity e = adult(l, st, 21, O.offset(20, 0, -8), Professions.ENGINEER);
            e.store(st(Items.BREAD, 8));
            ids[0] = e.getUUID();
        });
        ctx.waitTicks(200);
        final int[] paper0 = new int[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity e = l.getEntity(ids[0]) instanceof SettlerEntity x ? x : null;
            check(e != null && !st.lab.paid, "nothing is paid while the warehouse lacks paper");
            log("W1 engineer waiting: " + (e == null ? "-" : e.status().getString()));
            // a warehouse full of what the four researches and two machines need
            fill(l, O.offset(12, 0, 5), st(Items.PAPER, 64), st(Items.PAPER, 64), st(Items.BOOK, 8), st(Items.REDSTONE, 64),
                    st(Items.IRON_INGOT, 64), st(Items.IRON_INGOT, 64), st(Items.IRON_INGOT, 64), st(Items.IRON_INGOT, 64),
                    st(Items.STRING, 32), st(Items.GOLD_INGOT, 16), st(Items.COPPER_INGOT, 64), st(Items.COPPER_INGOT, 32),
                    st(Items.COAL, 64), st(Items.DIAMOND, 24), st(Items.CROSSBOW, 2));
            fill(l, O.offset(14, 0, 5), st(Items.IRON_BLOCK, 8), st(Items.REDSTONE_BLOCK, 4), st(Items.WOOL.white(), 32),
                    st(Items.BLAST_FURNACE, 2), st(Items.GLASS_PANE, 8), st(Items.OAK_PLANKS, 64), st(Items.OAK_PLANKS, 64),
                    st(Items.GLASS, 16), st(Items.GLOWSTONE, 4));
            st.rescan(l);
            paper0[0] = stock(s, Items.PAPER);
        });

        // ---- 4. research and assembly run through the queue -------------------------------------------------------------
        final boolean[] queuedBallista = new boolean[1], queuedPlane = new boolean[1], sawPaid = new boolean[1];
        final int[] paperAfterDrafting = {-1};
        final int[] done = new int[2];
        for (int t = 0; t < (labOk[0] ? 400 : 0) && !(done[0] >= 1 && done[1] >= 1); t++) {
            ctx.waitTicks(20);
            final int tick = t;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                if (st.lab.paid) sawPaid[0] = true;
                if (paperAfterDrafting[0] < 0 && st.lab.paid && "t:drafting".equals(st.lab.head())) paperAfterDrafting[0] = stock(s, Items.PAPER);
                if (!queuedBallista[0] && Lab.has(st, LabTech.Tech.BALLISTA)) {
                    act(p, table, Payloads.LabAction.ASSEMBLE, "ballista", 0);
                    queuedBallista[0] = st.lab.queue.contains("c:ballista");
                }
                if (!queuedPlane[0] && Lab.has(st, LabTech.Tech.PLANE)) {
                    act(p, table, Payloads.LabAction.ASSEMBLE, "plane", 0);
                    queuedPlane[0] = st.lab.queue.contains("c:plane");
                }
                done[0] = stock(s, ModItems.BALLISTA);
                done[1] = stock(s, ModItems.CROP_DUSTER);
                if (tick % 15 == 0 && l.getEntity(ids[0]) instanceof SettlerEntity e)
                    log("W1 t=" + tick * 20 + " engineer=" + e.status().getString() + " @" + e.blockPosition() + " queue=" + st.lab.queue
                            + " paid=" + st.lab.paid + " progress=" + st.lab.progress + " done=" + st.lab.done);
            });
        }
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(sawPaid[0], "the engineer pays the head of the queue from the warehouse");
            check(paperAfterDrafting[0] >= 0 && paperAfterDrafting[0] <= paper0[0] - 32, "drafting takes its 32 paper (" + paper0[0] + " -> " + paperAfterDrafting[0] + ")");
            for (LabTech.Tech t : List.of(LabTech.Tech.DRAFTING, LabTech.Tech.BALLISTA, LabTech.Tech.ENGINE, LabTech.Tech.PLANE))
                check(st.lab.has(t), "research done: " + t.id);
            check(!st.lab.has(LabTech.Tech.LENSES), "cancelled lenses stay unresearched");
            check(done[0] >= 1, "the assembled ballista lands in the warehouse");
            check(done[1] >= 1, "the assembled crop duster lands in the warehouse");
            long chron = st.chronicle.stream().filter(c -> ChronicleEntry.KIND_RESEARCH.equals(c.kind())).count();
            check(chron >= 4, "every finished research goes into the chronicle (" + chron + ")");
            log("W1 lab: done=" + st.lab.done + " queue=" + st.lab.queue + " ballistas=" + done[0] + " planes=" + done[1] + " chronicle=" + chron);
        });
        Balance.LAB_RESEARCH_TICKS = r0;
        Balance.LAB_CRAFT_TICKS = c0;
        Balance.LAB_PLANE_TICKS = p0;

        // ---- 5. the lab picture and the lab screen ----------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            act(p, table, Payloads.LabAction.RESEARCH, "lenses", 0);
            act(p, table, Payloads.LabAction.RESEARCH, "searchlight", 0);
            if (l.getEntity(ids[0]) instanceof SettlerEntity e) {
                e.setNoAi(true);
                e.snapTo(table.getX() + 0.5, table.getY(), table.getZ() + 1.6, -43f, 0f);
                e.setYHeadRot(-43f);
                e.setYBodyRot(-43f);
            }
            p.teleportTo(l, table.getX() + 2.2, table.getY() + 0.2, table.getZ() + 3.4, java.util.Set.of(), 145f, 22f, false);
            log("W1 lab queue for the screen=" + st.lab.queue);
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));   // every lab action reopens the screen for the player
        ctx.waitTicks(40);
        ctx.takeScreenshot("hh_w1_lab");
        sp.getServer().runOnServer(s -> Lab.open(player(s), town(s), table));
        ctx.waitForScreen(LabScreen.class);
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof LabScreen sc) check(sc.truncatedLabels().isEmpty(), "lab screen has truncated buttons: " + sc.truncatedLabels());
            else check(false, "the lab screen opens");
        });
        ctx.takeScreenshot("hh_w1_lab_screen");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        sp.getServer().runOnServer(s -> {
            if (s.overworld().getEntity(ids[0]) instanceof SettlerEntity e) e.setNoAi(false);
        });

        // ---- 6. an archer mans the ballista and shoots a far monster ----------------------------------------------------
        final BlockPos bpos = O.offset(-4, 0, -6), hpos = O.offset(-30, 0, -6);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (int dx = -40; dx <= -17; dx++)
                for (int dz = -10; dz <= -2; dz++) {
                    for (int dy = 0; dy <= 6; dy++) l.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    l.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 2; dy <= 6; dy++) l.setBlock(O.offset(dx, -dy, dz), Blocks.STONE.defaultBlockState(), 2);
                }
            BallistaEntity b = ModEntities.BALLISTA.create(l, EntitySpawnReason.COMMAND);
            b.snapTo(bpos.getX() + 0.5, bpos.getY(), bpos.getZ() + 0.5, 90f, 0f);
            b.setSettlementId(st.id);
            l.addFreshEntity(b);
            ids[2] = b.getUUID();
            SettlerEntity a = adult(l, st, 47, bpos.offset(3, 0, 2), Professions.ARCHER);
            a.store(st(Items.BOW, 1));
            a.store(st(Items.ARROW, 48));
            a.store(st(Items.BREAD, 8));
            ids[1] = a.getUUID();
        });
        final boolean[] manned = new boolean[1], shot = new boolean[1];
        for (int t = 0; t < 60 && !manned[0]; t++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                manned[0] = l.getEntity(ids[1]) instanceof SettlerEntity a && a.getVehicle() instanceof BallistaEntity;
            });
        }
        check(manned[0], "an archer sits down at the town's ballista");
        sp.getServer().runOnServer(s -> {
            Husk h = husk(s.overworld(), hpos);
            ids[3] = h.getUUID();
        });
        final float[] yaw = new float[2];
        for (int t = 0; t < 40 && !shot[0]; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                var h = l.getEntity(ids[3]);
                shot[0] = h == null || !h.isAlive() || (h instanceof Husk hu && hu.getHealth() < hu.getMaxHealth());
                if (l.getEntity(ids[2]) instanceof BallistaEntity b) yaw[1] = b.getYRot();
            });
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            var h = l.getEntity(ids[3]);
            log("W1 ballista: manned=" + manned[0] + " shot=" + shot[0] + " yaw=" + yaw[1] + " husk="
                    + (h instanceof Husk hu ? hu.getHealth() + "/" + hu.getMaxHealth() : "gone"));
            if (l.getEntity(ids[1]) instanceof SettlerEntity a) log("W1 archer=" + a.status().getString() + " arrows=" + a.count(x -> x.is(Items.ARROW)));
        });
        check(shot[0], "the ballista hits a monster " + (bpos.getX() - hpos.getX()) + " blocks away");
        check(Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw[1] - 90f)) < 20f, "the ballista turns to face the monster (yaw " + yaw[1] + ")");
        // a picture: the archer at the ballista, a target in the distance
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            var h = l.getEntity(ids[3]);
            if (h != null) h.discard();
            Husk target = husk(l, O.offset(-16, 0, -6));
            ids[3] = target.getUUID();
            player(s).teleportTo(l, bpos.getX() - 1.5, bpos.getY() + 0.8, bpos.getZ() + 3.4, java.util.Set.of(), -152f, 16f, false);
        });
        ctx.waitTicks(60);
        ctx.takeScreenshot("hh_w1_ballista");
        sp.getServer().runOnServer(s -> {
            var h = s.overworld().getEntity(ids[3]);
            if (h != null) h.discard();
            // the archer goes back to the ground: the ballista leaves (it would shoot the searchlight's test husk)
            if (s.overworld().getEntity(ids[2]) instanceof BallistaEntity b) {
                b.ejectPassengers();
                b.discard();
            }
        });

        // ---- 7. the crop duster: coal, seats, cargo ---------------------------------------------------------------------
        final BlockPos ppos = O.offset(-26, 0, -6);
        final UUID[] crew = new UUID[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            CropDusterEntity plane = ModEntities.CROP_DUSTER.create(l, EntitySpawnReason.COMMAND);
            plane.snapTo(ppos.getX() + 0.5, ppos.getY(), ppos.getZ() + 0.5, 0f, 0f);
            l.addFreshEntity(plane);
            ids[4] = plane.getUUID();
            p.teleportTo(l, ppos.getX() + 2.5, ppos.getY(), ppos.getZ() + 0.5, java.util.Set.of(), 90f, 10f, false);
            p.setItemInHand(InteractionHand.MAIN_HAND, st(Items.COAL, 5));
            plane.interact(p, InteractionHand.MAIN_HAND, plane.position());
            check(plane.fuel() == 5 * CropDusterEntity.fuelPerCoal(), "five coal fill " + 5 * Balance.PLANE_SECONDS_PER_COAL + " s of fuel (" + plane.fuel() + ")");
            check(p.getMainHandItem().isEmpty(), "the coal is used up");
            p.setItemInHand(InteractionHand.MAIN_HAND, st(Items.COAL_BLOCK, 1));
            plane.interact(p, InteractionHand.MAIN_HAND, plane.position());
            check(plane.fuel() == 14 * CropDusterEntity.fuelPerCoal(), "a coal block counts as nine coal");
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            plane.cargo().setItem(0, st(Items.WHEAT, 32));
            plane.interact(p, InteractionHand.MAIN_HAND, plane.position());
            check(p.getVehicle() == plane && plane.getControllingPassenger() == p, "the player boards and flies the crop duster");
        });
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            if (!(l.getEntity(ids[4]) instanceof CropDusterEntity plane)) { check(false, "the plane is still there"); return; }
            SettlerEntity rider = adult(l, town(s), 12, ppos.offset(1, 0, 0), Professions.ENGINEER);
            rider.setNoAi(true);
            boolean second = rider.startRiding(plane, true, true);
            check(second && plane.getPassengers().size() == 2, "the crop duster has a second seat");
            check(plane.getControllingPassenger() == player(s), "only the player in front steers");
            int before = plane.fuel();
            log("W1 plane seats=" + plane.getPassengers().size() + " fuel=" + before);
            ids[5] = rider.getUUID();
        });
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            if (!(l.getEntity(ids[4]) instanceof CropDusterEntity plane)) return;
            check(plane.fuel() < 14 * CropDusterEntity.fuelPerCoal(), "a piloted plane burns fuel (" + plane.fuel() + ")");
            ServerPlayer p = player(s);
            p.stopRiding();
            // a picture with two settlers seated: the one in the back moves up to the pilot's seat, a second one sits behind
            SettlerEntity back = adult(l, town(s), 14, ppos.offset(-1, 0, 0), Professions.ENGINEER);
            back.setNoAi(true);
            back.startRiding(plane, true, true);
            crew[0] = back.getUUID();
            check(plane.getControllingPassenger() == null, "a settler in the plane does not fly it");
            for (var e : plane.getPassengers()) log("W1 crew " + e.getName().getString() + " at " + e.position().subtract(plane.position()));
            p.teleportTo(l, ppos.getX() + 5.5, ppos.getY() + 1.2, ppos.getZ() + 4.5, java.util.Set.of(), 129f, 14f, false);
        });
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            if (!(s.overworld().getEntity(ids[4]) instanceof CropDusterEntity plane)) return;
            check(plane.getPassengers().size() == 2, "two settlers stay seated in the parked plane (" + plane.getPassengers().size() + ")");
            for (var e : plane.getPassengers()) log("W1 crew later " + e.getName().getString() + " at " + e.position().subtract(plane.position()));
        });
        ctx.takeScreenshot("hh_w1_plane");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            player(s).teleportTo(l, ppos.getX() - 3.5, ppos.getY() + 2.4, ppos.getZ() - 4.5, java.util.Set.of(), -35f, 30f, false);
        });
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_w1_plane_top");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            if (!(l.getEntity(ids[4]) instanceof CropDusterEntity plane)) return;
            for (UUID u : new UUID[]{ids[5], crew[0]}) if (u != null && l.getEntity(u) instanceof SettlerEntity r) r.discard();
            // turn first: a teleport throws the rider off the vehicle
            p.teleportTo(l, plane.getX() + 1.5, plane.getY(), plane.getZ(), java.util.Set.of(), 0f, 10f, false);
            p.startRiding(plane, true, true);
        });
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> check(player(s).getVehicle() instanceof CropDusterEntity, "the player sits in the plane for the picture"));
        ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
        ctx.waitTicks(30);
        ctx.takeScreenshot("hh_w1_plane_seated");
        ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

        // ---- 7b. a real flight with the keys and the mouse: take-off run, climb, a banked turn by mouse, a dive ----------
        final float[] t = new float[8];   // 0 y0, 1 maxY, 2 maxRoll, 3 speedLevel, 4 speedDive, 5 yawAfterTurn, 6 groundSpeed, 7 throttle
        final java.util.function.Consumer<String> probe = tag -> ctx.runOnClient(mc -> {
            if (!(mc.player != null && mc.player.getVehicle() instanceof CropDusterEntity cp)) { log("W1 flight " + tag + ": not in the plane"); return; }
            t[1] = Math.max(t[1], (float) cp.getY());
            t[2] = Math.max(t[2], Math.abs(cp.roll));
            log(String.format(java.util.Locale.ROOT, "W1 flight %s: y=%.1f speed=%.2f thr=%.2f yaw=%.0f pitch=%.0f roll=%.0f ground=%s",
                    tag, cp.getY() - t[0], cp.speed, cp.throttle, net.minecraft.util.Mth.wrapDegrees(cp.getYRot()), cp.getXRot(), cp.roll, cp.onGround()));
        });
        ctx.runOnClient(mc -> { if (mc.player != null && mc.player.getVehicle() instanceof CropDusterEntity cp) t[0] = (float) cp.getY(); });
        ctx.getInput().lookAt(0f, 0f);
        ctx.getInput().holdKey(o -> o.keyUp);   // full throttle, the lever stays there
        for (int i = 0; i < 6; i++) { ctx.waitTicks(10); probe.accept("run" + i); }
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.runOnClient(mc -> { if (mc.player.getVehicle() instanceof CropDusterEntity cp) { t[6] = cp.speed; t[7] = cp.throttle; } });
        ctx.getInput().lookAt(0f, -22f);   // pull up
        for (int i = 0; i < 8; i++) { ctx.waitTicks(10); probe.accept("climb" + i); }
        ctx.getInput().lookAt(0f, 0f);
        for (int i = 0; i < 3; i++) { ctx.waitTicks(10); probe.accept("level" + i); }
        ctx.runOnClient(mc -> { if (mc.player.getVehicle() instanceof CropDusterEntity cp) t[3] = cp.speed; });
        ctx.getInput().lookAt(-90f, 0f);   // look to the left wing tip: the plane banks and comes round by itself
        ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
        for (int i = 0; i < 8; i++) {
            ctx.waitTicks(i == 0 ? 7 : 10);
            probe.accept("turn" + i);
            if (i == 0) {
                ctx.takeScreenshot("hh_w1_plane_flight");
                ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
                ctx.waitTicks(1);
                ctx.takeScreenshot("hh_w1_plane_cockpit");   // banking: the cockpit stays level on screen, the horizon tilts
            }
        }
        ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
        ctx.runOnClient(mc -> { if (mc.player.getVehicle() instanceof CropDusterEntity cp) t[5] = net.minecraft.util.Mth.wrapDegrees(cp.getYRot()); });
        ctx.getInput().lookAt(-90f, 35f);   // dive
        for (int i = 0; i < 3; i++) { ctx.waitTicks(10); probe.accept("dive" + i); }
        ctx.runOnClient(mc -> { if (mc.player.getVehicle() instanceof CropDusterEntity cp) t[4] = cp.speed; });
        ctx.getInput().lookAt(-90f, -10f);
        ctx.waitTicks(20);
        probe.accept("recover");
        check(t[7] > 0.95f, "W held for 3 s opens the throttle fully (" + t[7] + ")");
        check(t[6] >= CropDusterEntity.TAKEOFF_SPEED, "a take-off run of 3 s reaches take-off speed (" + t[6] + ")");
        check(t[1] - t[0] >= 6f, "pulling the nose up climbs (" + (t[1] - t[0]) + " blocks)");
        check(t[2] >= 25f, "a mouse turn banks the wings (" + t[2] + " deg)");
        check(Math.abs(net.minecraft.util.Mth.wrapDegrees(t[5] + 90f)) < 25f, "the plane comes round to where the pilot looks (yaw " + t[5] + ")");
        check(t[4] > t[3], "a dive gains speed (" + t[3] + " -> " + t[4] + ")");

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            p.stopRiding();
            p.teleportTo(l, ppos.getX() + 0.5, ppos.getY(), ppos.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
            if (l.getEntity(ids[4]) instanceof CropDusterEntity plane) {
                plane.hurtServer(l, l.damageSources().playerAttack(p), 1000f);
                int dropped = l.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, plane.getBoundingBox().inflate(4),
                        ie -> ie.getItem().is(ModItems.CROP_DUSTER) || ie.getItem().is(Items.WHEAT)).size();
                check(dropped >= 2, "a broken plane drops itself and its cargo (" + dropped + ")");
            }
        });

        // ---- 8. the searchlight -----------------------------------------------------------------------------------------
        final BlockPos lamp = O.offset(-8, 0, -4);
        sp.getServer().runCommand("time set 18000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            l.setBlock(lamp, ModBlocks.SEARCHLIGHT.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.WEST), 3);
            Husk h = husk(l, O.offset(-24, 0, -4));
            ids[5] = h.getUUID();
        });
        ctx.waitTicks(100);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            boolean glowing = l.getEntity(ids[5]) instanceof Husk h && h.hasEffect(MobEffects.GLOWING);
            check(glowing, "at night the searchlight marks monsters with glowing");
            int poi = (int) l.getPoiManager().getCountInRange(p -> p.value() == Hearthholm.SEARCHLIGHT_POI, lamp, 4, PoiManager.Occupancy.ANY);
            check(poi > 0, "the searchlight is a point of interest");
            var z = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(l, EntitySpawnReason.NATURAL);
            z.snapTo(lamp.getX() + 10.5, lamp.getY(), lamp.getZ() + 0.5, 0f, 0f);
            check(!net.neoforged.neoforge.event.EventHooks.checkSpawnPosition(z, l, EntitySpawnReason.NATURAL), "no natural monster spawns near a searchlight");
            z.discard();
            log("W1 searchlight glowing=" + glowing + " poi=" + poi);
            player(s).teleportTo(l, lamp.getX() + 3.5, lamp.getY() + 0.8, lamp.getZ() + 3.5, java.util.Set.of(), 120f, 8f, false);
        });
        ctx.waitTicks(30);
        ctx.takeScreenshot("hh_w1_searchlight");
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runOnServer(s -> {
            var h = s.overworld().getEntity(ids[5]);
            if (h != null) h.discard();
        });
        log("W1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
