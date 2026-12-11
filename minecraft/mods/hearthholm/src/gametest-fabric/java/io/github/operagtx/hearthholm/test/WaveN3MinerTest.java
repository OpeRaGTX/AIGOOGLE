package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.combat.MinerDefence;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinePlanner;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinerGear;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinerTickets;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave N3: the miner works at depth with the player far away and defends himself (weaker than a guard).
 * <ol>
 *   <li>(d) a miner picks the best sword and iron armour (never diamond) from the warehouse and wears it;</li>
 *   <li>(a) a miner digging at y = -48 keeps mining while the player is 900 blocks away (his chunk ticket), hangs extra torches in the dark, and the
 *       ticket is released when the shift is over;</li>
 *   <li>(b) with a sword and full health he kills a zombie that appears beside him, at 70 percent of the damage;</li>
 *   <li>(c) at low health, or against a creeper, he runs to the mine entrance and the guards are called.</li>
 * </ol>
 */
final class WaveN3MinerTest {
    private static final List<String> FAILS = new ArrayList<>();
    /** The marker of the deep mine (facing south), the room north of it and the arena around. */
    private static BlockPos M;
    private static UUID MINER, GUARD;

    private WaveN3MinerTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N3 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static SettlerEntity resident(ServerLevel sl, Settlement st, int nameIdx, boolean female, int preset, Profession prof, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(nameIdx, female, Appearance.PRESETS.get(preset).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void drop(MinecraftServer server, SettlerEntity e) {
        if (e == null) return;
        Settlement st = town(server);
        if (st != null) st.removeResident(e.getUUID());
        e.discard();
    }

    private static SettlerEntity ent(MinecraftServer s, UUID id) {
        return id != null && s.overworld().getEntity(id) instanceof SettlerEntity e ? e : null;
    }

    private static int mined(MinecraftServer s) {
        return town(s).stats.getOrDefault("mined", 0);
    }

    /** Puts the stacks into free slots of the warehouse chests (bulk blocks are overwritten when no slot is free). */
    private static void addToWarehouse(ServerLevel sl, Settlement st, ItemStack... stacks) {
        List<Container> boxes = Storage.resolve(sl, st.storagePositions());
        for (ItemStack stack : stacks) {
            boolean placed = false;
            for (int pass = 0; pass < 2 && !placed; pass++) {
                for (Container c : boxes) {
                    for (int i = 0; i < c.getContainerSize() && !placed; i++) {
                        ItemStack cur = c.getItem(i);
                        if (pass == 0 ? cur.isEmpty() : (cur.is(Items.COBBLESTONE) || cur.is(Items.OAK_PLANKS) || cur.is(Items.SPRUCE_PLANKS) || cur.is(Items.OAK_LOG))) {
                            c.setItem(i, stack);
                            placed = true;
                        }
                    }
                    if (placed) break;
                }
            }
            if (!placed) throw new AssertionError("no room in the warehouse for " + stack);
        }
    }

    private static void aim(ServerPlayer p, ServerLevel sl, double camX, double camY, double camZ, double tx, double ty, double tz) {
        double dx = tx - camX, dz = tz - camZ, dy = ty - (camY + 1.62);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        p.teleportTo(sl, camX, camY, camZ, Set.of(), yaw, pitch, false);
    }

    private static void shot(ClientGameTestContext ctx, TestSingleplayerContext sp, String name) {
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(6);
        ctx.takeScreenshot(name);
    }

    private static void day(TestSingleplayerContext sp) {
        sp.getServer().runCommand("time set 1000");
    }

    // =====================================================================================================

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("N3 MINER TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        ctx.waitTicks(60);
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("difficulty normal");
        day(sp);
        final int[] oldDist = new int[2];
        sp.getServer().runOnServer(server -> {
            Settlement st = town(server);
            st.alarm = false;
            st.rescan(server.overworld());
            log("N3 setup: center=" + st.center.toShortString() + " radius=" + st.radius() + " residents=" + st.residents.size() + " owner online="
                    + SettlementService.isOwnerOrCoOwner(st, player(server).getUUID()));
            oldDist[0] = server.getPlayerList().getViewDistance();
            oldDist[1] = server.getPlayerList().getSimulationDistance();
            server.getPlayerList().setViewDistance(5);         // the player is "far" after 5 chunks, and the far world loads quickly
            server.getPlayerList().setSimulationDistance(4);
        });
        for (String rule : new String[]{"gamerule spawn_mobs false", "gamerule doMobSpawning false", "gamerule spawn_chunk_radius 0", "gamerule spawnChunkRadius 0"}) {
            try { sp.getServer().runCommand(rule); } catch (RuntimeException ex) { log("N3 command failed (ignored): " + rule); }
        }
        final int dMiss = Balance.MINER_GEAR_RETRY_TICKS, dGrace = Balance.MINER_TICKET_GRACE_TICKS;
        try {
            gear(ctx, sp);
            deepSetup(ctx, sp);
            deepFar(ctx, sp);
            release(ctx, sp);
            fight(ctx, sp);
            flee(ctx, sp);
        } finally {
            Balance.MINER_GEAR_RETRY_TICKS = dMiss;
            Balance.MINER_TICKET_GRACE_TICKS = dGrace;
            sp.getServer().runOnServer(server -> {
                server.getPlayerList().setViewDistance(oldDist[0]);
                server.getPlayerList().setSimulationDistance(oldDist[1]);
            });
        }
        log("N3 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveN3MinerTest failed: " + FAILS);
    }

    // ---- (d) sword and iron armour from the warehouse --------------------------------------------------

    private static void gear(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final UUID[] a = new UUID[1];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            Balance.MINER_GEAR_RETRY_TICKS = 40;
            addToWarehouse(sl, st, new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.IRON_HELMET), new ItemStack(Items.IRON_LEGGINGS),
                    new ItemStack(Items.IRON_BOOTS), new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(Items.SHIELD));
            check(MinerGear.allowedArmor(new ItemStack(Items.IRON_HELMET)) && MinerGear.allowedArmor(new ItemStack(Items.LEATHER_BOOTS))
                    && MinerGear.allowedArmor(new ItemStack(Items.CHAINMAIL_CHESTPLATE)), "iron, leather and chainmail armour are allowed for a miner");
            check(!MinerGear.allowedArmor(new ItemStack(Items.DIAMOND_HELMET)) && !MinerGear.allowedArmor(new ItemStack(Items.NETHERITE_CHESTPLATE))
                    && !MinerGear.allowedArmor(new ItemStack(Items.IRON_SWORD)), "diamond and netherite armour (and a sword) are not miner armour");
            SettlerEntity e = resident(sl, st, 1, false, 0, Professions.MINER, MINE.offset(0, 0, -2));
            e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
            a[0] = e.getUUID();
            log("N3 gear: miner " + e.getName().getString() + " starts bare at " + e.blockPosition().toShortString());
        });
        boolean done = false;
        String last = "";
        for (int round = 0; round < 110 && !done; round++) {
            ctx.waitTicks(20);
            day(sp);
            final boolean[] ok = {false};
            final String[] what = {""};
            sp.getServer().runOnServer(server -> {
                SettlerEntity e = ent(server, a[0]);
                if (e == null) return;
                boolean sword = e.count(st -> st.is(Items.DIAMOND_SWORD)) > 0;
                ok[0] = sword && e.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) && e.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE)
                        && e.getItemBySlot(EquipmentSlot.LEGS).is(Items.IRON_LEGGINGS) && e.getItemBySlot(EquipmentSlot.FEET).is(Items.IRON_BOOTS);
                what[0] = "sword=" + sword + " head=" + e.getItemBySlot(EquipmentSlot.HEAD).getItem() + " chest=" + e.getItemBySlot(EquipmentSlot.CHEST).getItem()
                        + " legs=" + e.getItemBySlot(EquipmentSlot.LEGS).getItem() + " feet=" + e.getItemBySlot(EquipmentSlot.FEET).getItem()
                        + " off=" + e.getOffhandItem().getItem() + " status=" + e.status().getString() + " at " + e.blockPosition().toShortString();
            });
            done = ok[0];
            last = what[0];
            if (round % 10 == 0) log("N3 gear poll " + round + ": " + last);
        }
        log("N3 gear result: " + last);
        check(done, "the miner must fetch the best sword and the iron armour from the warehouse: " + last);
        // the shield comes with a later trip: give it a few more seconds, it is optional
        ctx.waitTicks(100);
        sp.getServer().runOnServer(server -> {
            SettlerEntity e = ent(server, a[0]);
            if (e == null) return;
            check(!e.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET) && !e.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE),
                    "a miner never wears diamond armour: head=" + e.getItemBySlot(EquipmentSlot.HEAD).getItem());
            log("N3 gear offhand=" + e.getOffhandItem().getItem() + " (shield is optional)");
            // a quiet pose for the picture, in daylight in front of the camera
            BlockPos at = O.offset(18, 0, 8);
            e.getNavigation().stop();
            e.brain().pause();
            e.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 180f, 0f);
            e.setNoAi(true);
            ServerPlayer p = player(server);
            aim(p, server.overworld(), at.getX() + 0.5, at.getY(), at.getZ() - 2.6, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
        });
        ctx.waitTicks(30);
        shot(ctx, sp, "hh_n3_03_miner_armor");
        sp.getServer().runOnServer(server -> {
            SettlerEntity e = ent(server, a[0]);
            if (e != null) { e.setNoAi(false); drop(server, e); }
        });
    }

    // ---- the deep mine ---------------------------------------------------------------------------------

    private static void deepSetup(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            M = new BlockPos(O.getX() + 12, -48, O.getZ() + 6);
            BlockState rock = Blocks.DEEPSLATE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
            for (int x = M.getX() - 8; x <= M.getX() + 8; x++)
                for (int z = M.getZ() - 18; z <= M.getZ() + 44; z++)
                    for (int y = M.getY() - 3; y <= M.getY() + 6; y++) sl.setBlock(new BlockPos(x, y, z), rock, 2);
            for (int x = M.getX() - 5; x <= M.getX() + 5; x++)       // the room north of the marker, 11 x 15 blocks, the row of the marker included
                for (int z = M.getZ() - 14; z <= M.getZ(); z++)
                    for (int y = M.getY(); y <= M.getY() + 3; y++) sl.setBlock(new BlockPos(x, y, z), air, 2);
            sl.setBlock(M, ModBlocks.MINE_MARKER.defaultBlockState().setValue(WorkSiteBlock.FACING, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(sl, M, p);
            sl.setBlock(M.east(), Blocks.CHEST.defaultBlockState(), 3);
            if (sl.getBlockEntity(M.east()) instanceof Container c) c.setItem(0, new ItemStack(Items.IRON_PICKAXE));
            WorkSiteBlockEntity w = (WorkSiteBlockEntity) sl.getBlockEntity(M);
            w.setOption("mode", 2);
            w.setOption("length", 40);
            w.setOption("branches", 0);
            w.setOption("torches", 0);   // no planned torches: the extra torches of the light check must light the tunnel
            w.setProgress(0);
            sl.setBlock(M.offset(-4, 0, -14), Blocks.TORCH.defaultBlockState(), 3);
            sl.setBlock(M.offset(4, 0, -14), Blocks.TORCH.defaultBlockState(), 3);
            sl.setBlock(M.offset(-4, 0, -2), Blocks.TORCH.defaultBlockState(), 3);   // the room is lit, the tunnel is not
            Balance.BREAK_PACE_PERCENT = 40;
            SettlerEntity b = resident(sl, st, 4, false, 3, Professions.MINER, M.offset(0, 0, -2));
            b.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
            b.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            b.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            b.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            b.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
            b.store(new ItemStack(Items.TORCH, 40));
            b.store(new ItemStack(Items.BREAD, 16));
            b.store(new ItemStack(Items.IRON_SWORD));
            MINER = b.getUUID();
            log("N3 deep: marker " + M.toShortString() + " registered=" + st.sitesOf(io.github.operagtx.hearthholm.worksite.WorkSiteTypes.MINE_ID).stream().anyMatch(r -> r.pos().equals(M))
                    + " miner at " + b.blockPosition().toShortString() + " ticket cap=" + Balance.MINER_TICKETS_MAX);
        });
        day(sp);
        ctx.waitTicks(40);
    }

    private static int torchesInTunnel(ServerLevel sl) {
        int n = 0;
        for (int x = M.getX() - 3; x <= M.getX() + 3; x++)
            for (int z = M.getZ() + 1; z <= M.getZ() + 44; z++)
                for (int y = M.getY(); y <= M.getY() + 3; y++) {
                    BlockState s = sl.getBlockState(new BlockPos(x, y, z));
                    if (s.is(Blocks.TORCH) || s.is(Blocks.WALL_TORCH)) n++;
                }
        return n;
    }

    // ---- (a) mining with the player far away -----------------------------------------------------------

    private static void deepFar(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        // 1. near: the miner starts to dig, takes his ticket
        final int[] m0 = new int[1];
        for (int round = 0; round < 40; round++) {
            ctx.waitTicks(20);
            day(sp);
            sp.getServer().runOnServer(server -> {
                SettlerEntity b = ent(server, MINER);
                if (b != null && round_log(b, server)) m0[0] = mined(server);
            });
            if (m0[0] >= 4) break;
        }
        final boolean[] held = new boolean[1];
        sp.getServer().runOnServer(server -> {
            held[0] = MinerTickets.holds(MINER);
            log("N3 near: mined=" + mined(server) + " ticket held=" + held[0] + " chunk=" + MinerTickets.chunkOf(MINER));
        });
        check(m0[0] >= 4, "the deep miner must start digging while the player is near: mined=" + m0[0]);
        check(held[0], "a miner on shift in his mine takes a chunk ticket");

        // 2. far: the player 900 blocks away
        final int[] before = new int[3];
        final double[] dist = new double[1];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity b = ent(server, MINER);
            before[0] = mined(server);
            before[1] = b.tickCount;
            before[2] = torchesInTunnel(sl);
            ServerPlayer p = player(server);
            p.setNoGravity(true);
            p.teleportTo(sl, O.getX() + 640, 140, O.getZ() + 640, Set.of(), 0f, 0f, false);
            dist[0] = Math.sqrt(p.distanceToSqr(b));
            log("N3 far: player teleported, distance " + (int) dist[0] + " blocks, mined=" + before[0] + " miner y=" + b.getBlockY());
        });
        final int[] bad = new int[3];   // samples: miner missing, chunk not entity-ticking, ticket missing
        final int[] last = new int[2];
        for (int round = 0; round < 7; round++) {
            ctx.waitTicks(100);
            day(sp);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                SettlerEntity b = ent(server, MINER);
                if (b == null) { bad[0]++; log("N3 far sample: the miner is not loaded"); return; }
                boolean ticking = sl.isPositionEntityTicking(b.blockPosition());
                if (!ticking) bad[1]++;
                if (!MinerTickets.holds(MINER)) bad[2]++;
                last[0] = mined(server);
                last[1] = b.tickCount;
                log("N3 far sample: mined=" + last[0] + " tick=" + b.tickCount + " pos=" + b.blockPosition().toShortString() + " entityTicking=" + ticking
                        + " ticket=" + MinerTickets.holds(MINER) + " activity=" + b.brain().currentActivity() + " status=" + b.status().getString()
                        + " light=" + sl.getMaxLocalRawBrightness(b.blockPosition()) + " torches=" + torchesInTunnel(sl)
                        + " dist=" + (int) Math.sqrt(player(server).distanceToSqr(b)));
            });
        }
        log("N3 far result: mined " + before[0] + " -> " + last[0] + ", miner ticks " + before[1] + " -> " + last[1] + ", bad samples " + java.util.Arrays.toString(bad));
        check(dist[0] > 200, "the player must be far away: " + dist[0]);
        check(bad[0] == 0 && bad[1] == 0 && bad[2] == 0, "while the player is far the miner stays loaded, simulated and ticketed: " + java.util.Arrays.toString(bad));
        check(last[0] - before[0] >= 8, "the miner keeps mining with the player far away: " + before[0] + " -> " + last[0]);
        check(last[1] - before[1] >= 500, "the miner entity keeps ticking: " + before[1] + " -> " + last[1]);
        final int[] torches = new int[1];
        sp.getServer().runOnServer(server -> torches[0] = torchesInTunnel(server.overworld()));
        log("N3 extra torches in the tunnel: " + before[2] + " -> " + torches[0]);
        check(torches[0] > before[2], "in the dark tunnel the miner hangs extra torches: " + before[2] + " -> " + torches[0]);

        // 3. back: the picture of the miner at work
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity b = ent(server, MINER);
            ServerPlayer p = player(server);
            BlockPos at = b != null ? b.blockPosition() : M.offset(0, 0, 8);
            double camX = M.getX() - 0.5, camZ = M.getZ() - 4.5;
            // behind the miner in the free lane, far enough for the torches he hung to be in the picture
            search:
            for (int z = Math.max(M.getZ() + 2, at.getZ() - 7); z < at.getZ() - 2; z++) {
                for (int x : new int[]{M.getX() - 1, M.getX()}) {
                    BlockPos c = new BlockPos(x, M.getY(), z);
                    if (sl.getBlockState(c).isAir() && sl.getBlockState(c.above()).isAir() && x != at.getX()) { camX = x + 0.5; camZ = z + 0.5; break search; }
                }
            }
            aim(p, sl, camX, M.getY(), camZ, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
            log("N3 back: camera x=" + camX + " z=" + camZ + " miner at " + at.toShortString());
        });
        ctx.waitTicks(60);
        shot(ctx, sp, "hh_n3_01_miner_deep");
    }

    private static boolean round_log(SettlerEntity b, MinecraftServer server) {
        log("N3 near: mined=" + mined(server) + " pos=" + b.blockPosition().toShortString() + " act=" + b.brain().currentActivity() + " status=" + b.status().getString()
                + " hand=" + b.getMainHandItem().getItem());
        return true;
    }

    // ---- (a) the ticket goes when the shift is over ----------------------------------------------------

    private static void release(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final BlockPos[] pos = new BlockPos[1];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity b = ent(server, MINER);
            Balance.MINER_TICKET_GRACE_TICKS = 60;
            pos[0] = b.blockPosition();
            check(MinerTickets.holds(MINER), "the miner still holds his ticket before the shift ends");
            ServerPlayer p = player(server);
            p.teleportTo(sl, O.getX() - 640, 140, O.getZ() - 640, Set.of(), 0f, 0f, false);
        });
        int releasedAt = -1;
        for (int round = 0; round < 40; round++) {
            sp.getServer().runCommand("time set 13500");   // night: the shift is over
            ctx.waitTicks(20);
            final boolean[] held = new boolean[1];
            sp.getServer().runOnServer(server -> held[0] = MinerTickets.holds(MINER));
            if (round % 5 == 0) log("N3 release poll " + round + ": ticket=" + held[0]);
            if (!held[0]) { releasedAt = round * 20; break; }
        }
        log("N3 release: ticket gone after " + releasedAt + " ticks of night");
        check(releasedAt >= 0, "the ticket must be released after the shift ended (grace " + Balance.MINER_TICKET_GRACE_TICKS + " ticks)");
        ctx.waitTicks(160);   // the 5 second timeout of the ticket itself
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            boolean ticking = sl.isPositionEntityTicking(pos[0]);
            log("N3 release: miner chunk entity-ticking after the ticket expired: " + ticking + ", held miners=" + MinerTickets.heldCount());
            check(!ticking, "without the ticket the far chunk of the miner is not simulated any more");
            check(MinerTickets.heldCount() == 0, "no miner ticket is left: " + MinerTickets.heldCount());
        });
        // morning, the player returns into the room
        day(sp);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Balance.MINER_TICKET_GRACE_TICKS = 1200;
            aim(player(server), sl, M.getX() + 4.5, M.getY(), M.getZ() - 12.5, M.getX() + 0.5, M.getY() + 1.0, M.getZ() - 5.0);
        });
        for (int i = 0; i < 40; i++) {
            ctx.waitTicks(10);
            day(sp);
            final boolean[] back = new boolean[1];
            sp.getServer().runOnServer(server -> back[0] = ent(server, MINER) != null);
            if (back[0]) break;
        }
        ctx.waitTicks(40);
    }

    // ---- (b) a zombie next to a miner with a sword ----------------------------------------------------

    private static Mob spawn(ServerLevel sl, EntityType<? extends Mob> type, double x, double z) {
        Mob m = type.create(sl, EntitySpawnReason.COMMAND);
        m.snapTo(x, M.getY(), z, 0f, 0f);
        m.setPersistenceRequired();
        sl.addFreshEntity(m);
        return m;
    }

    /** The miner stops digging (the plan counts as done) and stands in the room at {@code at}. */
    private static void calmMiner(MinecraftServer server, SettlerEntity b, double x, double z, float hp) {
        ServerLevel sl = server.overworld();
        WorkSiteBlockEntity w = (WorkSiteBlockEntity) sl.getBlockEntity(M);
        if (w != null) w.setProgress(MinePlanner.plan(w).steps().size());
        b.getNavigation().stop();
        b.setTarget(null);
        b.setHealth(Math.min(b.getMaxHealth(), hp));
        b.teleportTo(x, M.getY(), z);
    }

    private static void fight(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final int[] f0 = new int[3];
        final UUID[] zid = new UUID[1];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity b = ent(server, MINER);
            check(b != null, "the deep miner is back for the fight test");
            if (b == null) return;
            calmMiner(server, b, M.getX() + 0.5, M.getZ() - 5.5, b.getMaxHealth());
            f0[0] = MinerDefence.fights;
            f0[1] = MinerDefence.flees;
            Mob z = spawn(sl, EntityTypes.ZOMBIE, M.getX() - 3.5, M.getZ() - 5.5);
            z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(30);
            z.setHealth(30);
            zid[0] = z.getUUID();
            sl.setBlock(M.offset(-5, 0, -6), Blocks.TORCH.defaultBlockState(), 3);
            sl.setBlock(M.offset(5, 0, -6), Blocks.TORCH.defaultBlockState(), 3);
            sl.setBlock(M.offset(1, 0, -9), Blocks.TORCH.defaultBlockState(), 3);
            aim(player(server), sl, M.getX() + 2.5, M.getY(), M.getZ() - 9.0, M.getX() - 1.5, M.getY() + 1.0, M.getZ() - 5.5);
            log("N3 fight: miner hp=" + b.getHealth() + "/" + b.getMaxHealth() + " sword=" + MinerGear.hasSword(b) + " zombie at " + z.blockPosition().toShortString());
        });
        double fightDmg = -1;
        boolean shotDone = false, killed = false, sawFight = false;
        int fightTicks = 0;
        for (int round = 0; round < 80 && !killed; round++) {
            ctx.waitTicks(10);
            final double[] dmg = {-1};
            final boolean[] st = new boolean[3];   // fighting, zombie dead, miner dead
            sp.getServer().runOnServer(server -> {
                SettlerEntity b = ent(server, MINER);
                Entity z = server.overworld().getEntity(zid[0]);
                st[2] = b == null || !b.isAlive();
                st[1] = z == null || !z.isAlive();
                if (b != null) {
                    st[0] = b.minerFighting();
                    dmg[0] = b.getAttributeValue(Attributes.ATTACK_DAMAGE);
                    if (round_diag(b)) log("N3 fight: mode=" + b.minerState().mode() + " miner hp=" + String.format("%.1f", b.getHealth()) + " hand=" + b.getMainHandItem().getItem()
                            + " target=" + (b.getTarget() == null ? "none" : b.getTarget().getType().toShortString()) + " zombie hp=" + (z instanceof Mob m ? String.format("%.1f", m.getHealth()) : "dead")
                            + " dmg=" + String.format("%.2f", dmg[0]));
                }
            });
            if (st[0]) { sawFight = true; fightTicks += 10; if (fightDmg < 0) fightDmg = dmg[0]; }
            if (sawFight && !shotDone && fightTicks >= 20 && !st[1]) {
                shot(ctx, sp, "hh_n3_02_miner_fights");
                shotDone = true;
            }
            if (st[1]) killed = true;
            if (st[2]) { fail("the miner died in the zombie fight"); break; }
        }
        if (!shotDone) log("N3 fight: no screenshot taken mid-fight (the zombie died first or no fight began)");
        check(sawFight, "a miner with a sword and full health fights a zombie next to him");
        check(killed, "the miner kills the zombie");
        ctx.waitTicks(80);
        final double fd = fightDmg;
        sp.getServer().runOnServer(server -> {
            SettlerEntity b = ent(server, MINER);
            Mob z = (Mob) server.overworld().getEntity(zid[0]);
            if (z != null) z.discard();
            if (b == null) { fail("the miner is gone after the fight"); return; }
            log("N3 fight result: fights " + f0[0] + " -> " + MinerDefence.fights + ", flees " + f0[1] + " -> " + MinerDefence.flees + ", miner hp " + String.format("%.1f", b.getHealth())
                    + "/" + b.getMaxHealth() + " mode=" + b.minerState().mode());
            check(MinerDefence.fights == f0[0] + 1, "exactly one fight was started: " + f0[0] + " -> " + MinerDefence.fights);
            check(MinerDefence.flees == f0[1], "a single zombie against a healthy armed miner is no reason to flee: " + f0[1] + " -> " + MinerDefence.flees);
            check(b.isAlive(), "the miner survives");
            check(b.minerState().mode() == MinerDefence.Mode.NONE, "after the fight the miner is calm again: " + b.minerState().mode());
            // the penalty: his blow in the fight is 70 percent of the same blow when calm
            b.equipFromPockets(MinerGear::isSword);
            double calm = b.getAttributeValue(Attributes.ATTACK_DAMAGE);
            double ratio = fd / calm;
            log("N3 fight damage: in the fight " + String.format("%.2f", fd) + ", calm with the same sword " + String.format("%.2f", calm) + ", ratio " + String.format("%.2f", ratio));
            check(calm > 0 && Math.abs(ratio - Balance.MINER_FIGHT_DAMAGE_PERCENT / 100.0) < 0.03, "the miner fights at " + Balance.MINER_FIGHT_DAMAGE_PERCENT + "% damage: ratio " + ratio);
        });
    }

    private static int diagN;

    private static boolean round_diag(SettlerEntity b) {
        return (diagN++ % 3) == 0;
    }

    // ---- (c) flight and the call for the guards ------------------------------------------------------

    private static void flee(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        // c1: badly hurt, a zombie comes; a guard stands in the room and must be called
        final UUID[] zid = new UUID[1];
        final int[] c0 = new int[3];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            SettlerEntity b = ent(server, MINER);
            if (b == null) { fail("no miner for the flight test"); return; }
            calmMiner(server, b, M.getX() + 0.5, M.getZ() - 10.5, b.getMaxHealth() * 0.3f);
            SettlerEntity g = resident(sl, st, 6, true, 1, Professions.GUARD, new BlockPos(M.getX() + 4, M.getY(), M.getZ() - 12));
            g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            GUARD = g.getUUID();
            c0[0] = MinerDefence.fights;
            c0[1] = MinerDefence.flees;
            c0[2] = MinerDefence.distressCalls;
            Mob z = spawn(sl, EntityTypes.ZOMBIE, M.getX() - 3.5, M.getZ() - 12.5);
            zid[0] = z.getUUID();
            log("N3 flee 1: miner hp=" + String.format("%.1f", b.getHealth()) + "/" + b.getMaxHealth() + " at " + b.blockPosition().toShortString() + ", zombie at " + z.blockPosition().toShortString());
        });
        boolean fled = false, answered = false, guardTargeted = false;
        double minDist = 99;
        for (int round = 0; round < 40; round++) {
            ctx.waitTicks(10);
            final double[] d = {99};
            final boolean[] flag = new boolean[3];
            sp.getServer().runOnServer(server -> {
                SettlerEntity b = ent(server, MINER);
                SettlerEntity g = ent(server, GUARD);
                if (b == null) return;
                d[0] = Math.sqrt(b.distanceToSqr(M.getX() + 0.5, M.getY(), M.getZ() + 0.5));
                flag[0] = b.minerFleeing();
                flag[1] = !MinerDefence.lastAnswered.isEmpty() && g != null && MinerDefence.lastAnswered.contains(g);
                flag[2] = g != null && g.getTarget() != null;
                if (round_diag(b)) log("N3 flee 1: mode=" + b.minerState().mode() + " dist to the marker=" + String.format("%.1f", d[0]) + " status=" + b.status().getString()
                        + " guard target=" + (g == null || g.getTarget() == null ? "none" : g.getTarget().getType().toShortString()));
            });
            fled |= flag[0];
            answered |= flag[1];
            guardTargeted |= flag[2];
            minDist = Math.min(minDist, d[0]);
        }
        final boolean fl = fled, an = answered, gt = guardTargeted;
        final double md = minDist;
        sp.getServer().runOnServer(server -> {
            log("N3 flee 1 result: fled=" + fl + " guard answered=" + an + " guard targeted=" + gt + " closest to the marker=" + String.format("%.1f", md)
                    + " fights " + c0[0] + " -> " + MinerDefence.fights + " flees " + c0[1] + " -> " + MinerDefence.flees + " distress " + c0[2] + " -> " + MinerDefence.distressCalls);
            check(fl && MinerDefence.flees > c0[1], "a badly hurt miner flees from the zombie");
            check(MinerDefence.fights == c0[0], "a miner below half health never fights");
            check(MinerDefence.distressCalls > c0[2], "the fleeing miner calls for help");
            check(an && gt, "the guard answers the call: answered=" + an + " targeted=" + gt);
            check(md <= 3.6, "he runs to the mine entrance (marker): closest " + md);
            SettlerEntity b = ent(server, MINER);
            check(b != null && b.isAlive(), "the fleeing miner survives");
            Mob z = (Mob) server.overworld().getEntity(zid[0]);
            if (z != null) z.discard();
            SettlerEntity g = ent(server, GUARD);
            drop(server, g);
        });

        // c2: healthy and armed, but a creeper: he always runs
        final UUID[] cid = new UUID[1];
        final int[] k0 = new int[3];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity b = ent(server, MINER);
            if (b == null) return;
            calmMiner(server, b, M.getX() + 0.5, M.getZ() - 10.5, b.getMaxHealth());
            b.getNavigation().stop();
            k0[0] = MinerDefence.fights;
            k0[1] = MinerDefence.flees;
            k0[2] = MinerDefence.distressCalls;
            Mob c = spawn(sl, EntityTypes.CREEPER, M.getX() + 0.5, M.getZ() - 13.5);
            c.setNoAi(true);   // never explodes: it only has to stand there
            cid[0] = c.getUUID();
            log("N3 flee 2: miner hp=" + String.format("%.1f", b.getHealth()) + " sword=" + MinerGear.hasSword(b) + ", creeper 3 blocks away");
        });
        boolean fled2 = false;
        double min2 = 99;
        for (int round = 0; round < 30; round++) {
            ctx.waitTicks(10);
            final double[] d = {99};
            final boolean[] flag = new boolean[1];
            sp.getServer().runOnServer(server -> {
                SettlerEntity b = ent(server, MINER);
                if (b == null) return;
                d[0] = Math.sqrt(b.distanceToSqr(M.getX() + 0.5, M.getY(), M.getZ() + 0.5));
                flag[0] = b.minerFleeing();
            });
            fled2 |= flag[0];
            min2 = Math.min(min2, d[0]);
        }
        final boolean f2 = fled2;
        final double m2 = min2;
        sp.getServer().runOnServer(server -> {
            log("N3 flee 2 result: fled=" + f2 + " closest to the marker=" + String.format("%.1f", m2) + " fights " + k0[0] + " -> " + MinerDefence.fights
                    + " flees " + k0[1] + " -> " + MinerDefence.flees + " distress " + k0[2] + " -> " + MinerDefence.distressCalls);
            check(f2 && MinerDefence.flees > k0[1], "a healthy armed miner still flees from a creeper");
            check(MinerDefence.fights == k0[0], "a miner never fights a creeper");
            check(MinerDefence.distressCalls > k0[2], "the guards are called against the creeper too");
            check(m2 <= 3.6, "he runs to the mine entrance (marker): closest " + m2);
            Mob c = (Mob) server.overworld().getEntity(cid[0]);
            if (c != null) c.discard();
            SettlerEntity b = ent(server, MINER);
            check(b != null && b.isAlive(), "the miner survives the creeper");
        });
        // the creeper is gone: he calms down and goes back to the plan
        ctx.waitTicks(120);
        sp.getServer().runOnServer(server -> {
            SettlerEntity b = ent(server, MINER);
            log("N3 flee 3: after the creeper is gone mode=" + (b == null ? "?" : b.minerState().mode().toString()));
            check(b != null && b.minerState().mode() == MinerDefence.Mode.NONE, "with nothing hostile near the miner is calm again");
        });
    }
}
