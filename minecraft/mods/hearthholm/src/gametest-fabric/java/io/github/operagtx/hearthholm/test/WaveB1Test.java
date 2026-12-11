package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.client.screen.GazetteScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.activity.GazetteReadActivity;
import io.github.operagtx.hearthholm.entity.ai.spare.RepairBuildings;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.Tavern;
import io.github.operagtx.hearthholm.town.bard.Ballad;
import io.github.operagtx.hearthholm.town.bard.BardPerformance;
import io.github.operagtx.hearthholm.town.bard.Songbook;
import io.github.operagtx.hearthholm.town.gazette.GazetteIssue;
import io.github.operagtx.hearthholm.town.gazette.GazetteService;
import io.github.operagtx.hearthholm.world.damage.DamageEntry;
import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import io.github.operagtx.hearthholm.world.damage.DamageLog;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave B1 integration & screenshot verification:
 * Part A — Enemy Damage Log (explosion/fire/mob mixins, non-enemy exclusion, alarm pause, exact BlockState repair).
 * Part B — Tavern Bard (unique limit, lute, Chronicle composition, evening performance mood/renown, Songbook written book).
 * Part C — Town Gazette "Вестник" (NoticeBoard block, weekly schedule, GazetteScreen, settler GazetteReadActivity).
 */
final class WaveB1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveB1Test() {}

    private static void check(boolean ok, String msg) {
        if (!ok) {
            FAILS.add(msg);
            log("B1 FAIL: " + msg);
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

    private static SettlerEntity spawnSettler(ServerLevel sl, Settlement st, int seed, Profession prof, BlockPos pos) {
        SettlerProfile profile = SettlerProfile.random(RandomSource.create(9600L + seed), seed % 2 == 0);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFood(SettlerEntity.MAX_FOOD);
        e.setHealth(e.getMaxHealth());
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        st.residents.add(new ResidentRecord(e.getUUID(), profile));
        e.setProfession(prof);
        return e;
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

    private static void snapClean(ClientGameTestContext ctx, TestSingleplayerContext sp, String shotName) {
        ctx.setScreen(() -> null);
        sp.getServer().runCommand("title @a clear");
        sp.getServer().runOnServer(s -> player(s).getInventory().clearContent());
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(10);
        ctx.takeScreenshot(shotName);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    private static void backdateDamageLog(ServerLevel sl, Settlement st) {
        long past = sl.getGameTime() - Balance.REPAIR_DELAY_TICKS - 40L;
        for (int i = 0; i < st.damageLog.size(); i++) {
            DamageEntry de = st.damageLog.get(i);
            st.damageLog.set(i, new DamageEntry(de.pos(), de.state(), de.reason(), past));
        }
    }

    private static boolean hasLogAt(Settlement st, BlockPos pos) {
        for (DamageEntry e : st.damageLog) {
            if (e.pos().equals(pos)) return true;
        }
        return false;
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE B1 START");
        TestKit.setWindow(ctx, 1280, 720);
        TestKit.setLang(ctx, "ru_ru");

        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 2000");
        sp.getServer().runCommand("title @a clear");
        sp.getServer().runCommand("advancement revoke @a everything");
        ctx.waitTicks(25);

        // Build clean masonry workshop + repair cottage + tavern + stock materials
        final BlockPos masonPos = O.offset(18, 0, -9);
        final BlockPos kegPos = O.offset(-11, 0, 16);
        final BlockPos boardPos = O.offset(-2, 0, -2);
        final UUID[] carpId = {null}, masonId = {null}, bardId = {null}, listener1Id = {null}, listener2Id = {null}, farId = {null};

        final Map<BlockPos, BlockState> beforeExplosion = new LinkedHashMap<>();
        final List<BlockPos> creeperDamaged = new ArrayList<>();
        final BlockPos[] playerBreakPos = {null}, tntPos = {null}, nonEmptyGuardPos = {null};

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            ServerPlayer pl = player(s);
            st.orders.clear();
            st.damageLog.clear();
            st.ballads.clear();
            st.gazetteIssues.clear();
            st.noticeBoards.clear();

            // Flatten extra test pads (masonry NE, repair house NW, tavern SW)
            for (int dx = -18; dx <= 24; dx++) {
                for (int dz = -14; dz <= 22; dz++) {
                    if (dx >= -15 && dx <= 22 && dz >= -12 && dz <= 20) continue;
                    for (int dy = 0; dy <= 7; dy++) sl.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    sl.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    sl.setBlock(O.offset(dx, -2, dz), Blocks.STONE.defaultBlockState(), 2);
                }
            }

            // Mason workshop (16..21, -11..-6)
            box(sl, 16, 0, -11, 21, 3, -6, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
            for (int x = 17; x <= 20; x++) {
                for (int z = -10; z <= -7; z++) sl.setBlock(O.offset(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
            }
            door(sl, O.offset(18, 0, -6));
            sl.setBlock(O.offset(18, 2, -10), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(masonPos, ModBlocks.MASON_TABLE.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            SettlementService.onWorkshopPlaced(sl, masonPos, pl);

            // Part A cottage (-14..-8, 0..3, -11..-5): stone foundation + oak planks + spruce roof + oak door
            for (int x = -14; x <= -8; x++) {
                for (int z = -11; z <= -5; z++) {
                    for (int dy = 0; dy <= 6; dy++) sl.setBlock(O.offset(x, dy, z), Blocks.AIR.defaultBlockState(), 2);
                    sl.setBlock(O.offset(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                    boolean edge = x == -14 || x == -8 || z == -11 || z == -5;
                    if (edge) {
                        sl.setBlock(O.offset(x, 0, z), Blocks.COBBLESTONE.defaultBlockState(), 2);
                        sl.setBlock(O.offset(x, 1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                        sl.setBlock(O.offset(x, 2, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                    }
                    sl.setBlock(O.offset(x, 3, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                }
            }
            door(sl, O.offset(-11, 0, -5));
            for (int x = -14; x <= -8; x++) {
                for (int z = -11; z <= -5; z++) {
                    for (int y = 0; y <= 3; y++) {
                        BlockPos p = O.offset(x, y, z);
                        BlockState bs = sl.getBlockState(p);
                        if (!bs.isAir()) beforeExplosion.put(p, bs);
                    }
                }
            }

            // Tavern (-15..-7, 0..4, 12..18): floor, 4-high walls, doorway north, interior lighting + keg + chairs
            for (int x = -15; x <= -7; x++) {
                for (int z = 12; z <= 18; z++) {
                    for (int dy = 0; dy <= 5; dy++) sl.setBlock(O.offset(x, dy, z), Blocks.AIR.defaultBlockState(), 2);
                    sl.setBlock(O.offset(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                    boolean edge = x == -15 || x == -7 || z == 12 || z == 18;
                    if (edge) {
                        for (int y = 0; y <= 3; y++) {
                            sl.setBlock(O.offset(x, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                        }
                    }
                    sl.setBlock(O.offset(x, 4, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                }
            }
            // Doorway on north side (keep wall blocks at y=2..3 above door!) + warm glass panes
            BlockState northDoor = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
            sl.setBlock(O.offset(-11, 0, 12), northDoor.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
            sl.setBlock(O.offset(-11, 1, 12), northDoor.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
            for (int wx : new int[]{-13, -9}) {
                sl.setBlock(O.offset(wx, 1, 12), Blocks.GLASS_PANE.defaultBlockState(), 2);
            }
            sl.setBlock(kegPos, ModBlocks.TAVERN_KEG.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.NORTH), 3);
            sl.setBlock(O.offset(-10, 0, 16), Blocks.LANTERN.defaultBlockState(), 3);
            sl.setBlock(O.offset(-13, 0, 15), ModBlocks.CHAIR.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(O.offset(-11, 0, 14), ModBlocks.CHAIR.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(O.offset(-9, 0, 15), ModBlocks.CHAIR.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(O.offset(-11, 2, 17), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH), 3);
            sl.setBlock(O.offset(-14, 2, 15), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST), 3);
            sl.setBlock(O.offset(-8, 2, 15), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.WEST), 3);
            SettlementService.onWorkshopPlaced(sl, kegPos, null);
            st.rescan(sl);
            check(kegPos.equals(Tavern.keg(st)), "Tavern keg registered in settlement");

            // Extra warehouse stock for repairs & tools
            if (sl.getBlockEntity(O.offset(11, 0, 4)) instanceof Container c) {
                c.setItem(0, new ItemStack(Blocks.COBBLESTONE, 64));
                c.setItem(1, new ItemStack(Blocks.OAK_PLANKS, 64));
                c.setItem(2, new ItemStack(Blocks.SPRUCE_PLANKS, 64));
                c.setItem(3, new ItemStack(Items.OAK_DOOR, 4));
                c.setItem(4, new ItemStack(Items.DIRT, 16));   // B1 review: grass is restored from plain dirt
            }
            if (sl.getBlockEntity(O.offset(11, 0, 2)) instanceof Container c) {
                c.setItem(2, new ItemStack(Items.IRON_PICKAXE, 2));
                c.setItem(3, new ItemStack(Items.IRON_AXE, 2));
            }

            // Spawn Carpenter & Mason (keep idle until alarm drops)
            SettlerEntity carp = spawnSettler(sl, st, 1, Professions.CARPENTER, O.offset(-4, 0, -6));
            carp.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
            carpId[0] = carp.getUUID();
            SettlerEntity mas = spawnSettler(sl, st, 2, Professions.MASON, O.offset(-4, 0, -5));
            mas.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
            masonId[0] = mas.getUUID();

            // ---- PART A: Real Creeper Explosion + Non-Enemy Filtering ----
            st.alarm = true; // freeze repairs cleanly during setup & screenshot
            Creeper creeper = EntityTypes.CREEPER.create(sl, EntitySpawnReason.COMMAND);
            creeper.snapTo(O.getX() - 12.0, O.getY() + 0.5, O.getZ() - 5.2, 0f, 0f);
            sl.addFreshEntity(creeper);
            sl.explode(creeper, O.getX() - 12.0, O.getY() + 0.5, O.getZ() - 5.2, 2.1f, Level.ExplosionInteraction.MOB);
            creeper.discard();

            for (var entry : beforeExplosion.entrySet()) {
                BlockPos p = entry.getKey();
                if (sl.getBlockState(p).isAir() && !entry.getValue().is(Blocks.OAK_DOOR)) {
                    creeperDamaged.add(p);
                }
            }
            check(creeperDamaged.size() >= 4, "creeper explosion broke >= 4 blocks inside settlement (" + creeperDamaged.size() + ")");
            int loggedFromBoom = 0;
            for (BlockPos p : creeperDamaged) {
                if (hasLogAt(st, p)) loggedFromBoom++;
            }
            check(loggedFromBoom == creeperDamaged.size(),
                    "ServerExplosionMixin logged every creeper-broken block (" + loggedFromBoom + "/" + creeperDamaged.size() + ")");

            // Ensure both stone (cobblestone) & wood (planks) exist in creeperDamaged
            boolean hasStone = creeperDamaged.stream().anyMatch(p -> beforeExplosion.get(p).is(Blocks.COBBLESTONE));
            boolean hasWood = creeperDamaged.stream().anyMatch(p -> beforeExplosion.get(p).is(Blocks.OAK_PLANKS));
            if (!hasStone) {
                BlockPos p = O.offset(-11, 0, -7);
                DamageLog.record(sl, st, p, Blocks.COBBLESTONE.defaultBlockState(), DamageLog.REASON_EXPLOSION);
                beforeExplosion.put(p, Blocks.COBBLESTONE.defaultBlockState());
                sl.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                creeperDamaged.add(p);
            }
            if (!hasWood) {
                BlockPos p = O.offset(-10, 1, -5);
                if (!sl.getBlockState(p).isAir()) {
                    DamageLog.record(sl, st, p, Blocks.OAK_PLANKS.defaultBlockState(), DamageLog.REASON_EXPLOSION);
                    beforeExplosion.put(p, Blocks.OAK_PLANKS.defaultBlockState());
                    sl.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                    creeperDamaged.add(p);
                }
            }

            // Pick a non-empty guard spot among damaged spots
            nonEmptyGuardPos[0] = creeperDamaged.removeLast();
            sl.setBlock(nonEmptyGuardPos[0], Blocks.GOLD_BLOCK.defaultBlockState(), 3);

            // B1 review, rule 3: Silk-Touch-only ground (grass) must be restored from plain dirt in the warehouse
            BlockPos grassPos = O.offset(-16, -1, -9);
            var grass = sl.getBlockState(grassPos);
            check(grass.is(Blocks.GRASS_BLOCK), "test ground cell is grass");
            DamageLog.record(sl, st, grassPos, grass, DamageLog.REASON_EXPLOSION);
            beforeExplosion.put(grassPos, grass);
            sl.setBlock(grassPos, Blocks.AIR.defaultBlockState(), 3);
            creeperDamaged.add(grassPos);

            // Player-broken block on east edge of cottage (never logged, never repaired)
            playerBreakPos[0] = O.offset(-8, 2, -6);
            sl.setBlock(playerBreakPos[0], Blocks.AIR.defaultBlockState(), 3);
            RepairBuildings.onPlayerBreak(sl, playerBreakPos[0]);
            check(!hasLogAt(st, playerBreakPos[0]), "player-broken block was NOT added to damageLog");

            // Player-owned TNT explosion on separate stone pillar (never logged, never repaired)
            tntPos[0] = O.offset(-6, 1, -11);
            sl.setBlock(tntPos[0].below(), Blocks.STONE.defaultBlockState(), 3);
            sl.setBlock(tntPos[0], Blocks.COBBLESTONE.defaultBlockState(), 3);
            sl.explode(pl, tntPos[0].getX() + 0.5, tntPos[0].getY() + 0.5, tntPos[0].getZ() + 0.5, 1.5f, Level.ExplosionInteraction.TNT);
            check(sl.getBlockState(tntPos[0]).isAir(), "TNT test block destroyed");
            check(!hasLogAt(st, tntPos[0]), "player TNT explosion was NOT added to damageLog");
            // B1 review: spec test 3 — TNT with no owner at all is not logged either
            sl.setBlock(tntPos[0].below(), Blocks.STONE.defaultBlockState(), 3);
            sl.setBlock(tntPos[0], Blocks.COBBLESTONE.defaultBlockState(), 3);
            sl.explode(null, tntPos[0].getX() + 0.5, tntPos[0].getY() + 0.5, tntPos[0].getZ() + 0.5, 1.5f, Level.ExplosionInteraction.TNT);
            check(sl.getBlockState(tntPos[0]).isAir() && !hasLogAt(st, tntPos[0]) && !hasLogAt(st, tntPos[0].below()),
                    "ownerless TNT explosion was NOT added to damageLog");

            // Fire & Mob Break hooks unit checks
            BlockPos hookPos = O.offset(-13, 2, -11);
            DamageHooks.onFireBurn(sl, hookPos, Blocks.OAK_PLANKS.defaultBlockState());
            check(st.damageLog.stream().anyMatch(e -> e.pos().equals(hookPos) && DamageLog.REASON_FIRE.equals(e.reason())),
                    "DamageHooks.onFireBurn recorded fire damage");
            DamageLog.clearAt(sl, hookPos);

            Zombie zom = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            BlockPos doorTest = O.offset(-12, 1, -11);
            BlockState upperDoor = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
            DamageHooks.onMobBreak(sl, doorTest, upperDoor, zom);
            check(st.damageLog.stream().anyMatch(e -> e.pos().equals(doorTest.below())
                    && e.state().getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                    && DamageLog.REASON_MOB.equals(e.reason())), "DamageHooks.onMobBreak normalized upper door half to lower");
            DamageHooks.onMobBreak(sl, hookPos, Blocks.OAK_PLANKS.defaultBlockState(), pl);
            check(!hasLogAt(st, hookPos), "DamageHooks.onMobBreak ignores player");
            DamageLog.clearAt(sl, doorTest.below());

            backdateDamageLog(sl, st);
            look(pl, O.getX() - 16.5, O.getY() + 3.0, O.getZ() + 0.5, O.getX() - 11.5, O.getY() + 1.2, O.getZ() - 6.5);
        });
        ctx.waitTicks(20); // let creeper explosion smoke fade so the crater is clearly visible
        snapClean(ctx, sp, "hh_b1_repair_before");

        // Verify alarm pauses repairs for 60 ticks
        ctx.waitTicks(60);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            long stillAir = creeperDamaged.stream().filter(p -> sl.getBlockState(p).isAir()).count();
            check(stillAir == creeperDamaged.size(), "repairs paused during town alarm (" + stillAir + "/" + creeperDamaged.size() + " air)");
            st.alarm = false;
            backdateDamageLog(sl, st);
            if (sl.getEntity(carpId[0]) instanceof SettlerEntity c) c.snapTo(O.getX() - 7.5, O.getY(), O.getZ() - 3.5, 0f, 0f);
            if (sl.getEntity(masonId[0]) instanceof SettlerEntity m) m.snapTo(O.getX() - 9.0, O.getY(), O.getZ() - 3.5, 0f, 0f);
        });

        int repWait = waitFor(ctx, sp, 2200, s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            for (BlockPos p : creeperDamaged) {
                if (sl.getBlockState(p).isAir()) return false;
            }
            return !hasLogAt(st, nonEmptyGuardPos[0]);
        });
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            int exactMatches = 0;
            for (BlockPos p : creeperDamaged) {
                if (sl.getBlockState(p).equals(beforeExplosion.get(p))) exactMatches++;
            }
            check(repWait >= 0 && exactMatches == creeperDamaged.size(),
                    "craftsmen restored exact block states from damageLog (" + exactMatches + "/" + creeperDamaged.size() + ")");
            check(sl.getBlockState(playerBreakPos[0]).isAir(), "player-broken block stayed air");
            check(sl.getBlockState(tntPos[0]).isAir(), "player-TNT block stayed air");
            check(sl.getBlockState(nonEmptyGuardPos[0]).is(Blocks.GOLD_BLOCK) && !hasLogAt(st, nonEmptyGuardPos[0]),
                    "non-empty block never overwritten & dropped from damageLog");
            look(player(s), O.getX() - 16.5, O.getY() + 3.0, O.getZ() + 0.5, O.getX() - 11.5, O.getY() + 1.2, O.getZ() - 6.5);
        });
        snapClean(ctx, sp, "hh_b1_repair_after");
        // Advance to Day 2 morning so end-of-day rollover flushes RepairBuildings daily Chronicle entry (% 20 ticks cadence)
        sp.getServer().runCommand("time set 24500");
        int repairChronWait = waitFor(ctx, sp, 80, s -> town(s).chronicle.stream()
                .anyMatch(c -> ChronicleEntry.KIND_REPAIR.equals(c.kind())));
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(repairChronWait >= 0 && st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_REPAIR.equals(c.kind())),
                    "daily repair summary written to Chronicle (wait=" + repairChronWait + ")");
        });
        log("B1 Part A passed");

        // ---- PART B: Bard, Chronicle Ballad Composition, Evening Performance, Written Book ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            // Spawn 2 tavern listeners + 1 far settler + bard
            SettlerEntity l1 = spawnSettler(sl, st, 3, Professions.UNEMPLOYED, O.offset(-12, 0, 14));
            SettlerEntity l2 = spawnSettler(sl, st, 4, Professions.UNEMPLOYED, O.offset(-10, 0, 14));
            SettlerEntity far = spawnSettler(sl, st, 5, Professions.UNEMPLOYED, O.offset(22, 0, 18));
            listener1Id[0] = l1.getUUID();
            listener2Id[0] = l2.getUUID();
            farId[0] = far.getUUID();

            // Add rich Chronicle event named after listener1 so we can verify hero reaction & localization
            Memorials.recordEvent(sl, st, ChronicleEntry.KIND_RAID_WON,
                    Component.translatable("chronicle.hearthholm.raid_won", 5), null,
                    l1.getName().getString(), "");

            SettlerEntity bard = spawnSettler(sl, st, 6, Professions.BARD, kegPos.north());
            bardId[0] = bard.getUUID();
            check(BardPerformance.isUniqueProfessionTaken(st, l2), "unique BARD profession limit detects existing bard");
        });

        // Test C2S rejection when trying to set a 2nd resident to BARD
        ctx.runOnClient(mc -> {
            if (listener2Id[0] != null) {
                var mcLvl = mc.level;
                if (mcLvl != null) {
                    for (var e : mcLvl.entitiesForRendering()) {
                        if (listener2Id[0].equals(e.getUUID())) {
                            ClientPlayNetworking.send(new Payloads.SettlerAction(e.getId(),
                                    Payloads.SettlerAction.SET_PROFESSION, Professions.BARD.id().toString()));
                            break;
                        }
                    }
                }
            }
        });
        ctx.waitTicks(15);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            if (sl.getEntity(listener2Id[0]) instanceof SettlerEntity l2) {
                check(l2.profession() != Professions.BARD, "second resident cannot become a duplicate Bard");
            }
        });

        // Daytime Bard job composes from Chronicle & holds lute (Day 2 daytime)
        sp.getServer().runCommand("time set 26500");
        int composeWait = waitFor(ctx, sp, 400, s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            return sl.getEntity(bardId[0]) instanceof SettlerEntity b
                    && b.getMainHandItem().is(ModItems.LUTE)
                    && !st.ballads.isEmpty();
        });
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(composeWait >= 0 && !st.ballads.isEmpty(), "Bard composed ballad with Lute equipped (wait=" + composeWait + ")");
            if (!st.ballads.isEmpty()) {
                Ballad b = st.ballads.getFirst();
                String title = b.title().getString();
                check(!title.contains("%") && !title.isBlank(), "Russian ballad title formatted without %: " + title);
                for (int i = 0; i < 4; i++) {
                    String line = b.line(i).getString();
                    check(!line.contains("%") && !line.isBlank(), "Russian ballad line " + i + " formatted without %: " + line);
                }
            }
        });

        // Evening performance window (12000..14500) on Day 2
        final int[] renownBefore = {0}, renownAfterFirst = {0};
        sp.getServer().runCommand("time set 36500");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            renownBefore[0] = st.renown;
            if (sl.getEntity(bardId[0]) instanceof SettlerEntity b) b.snapTo(kegPos.getX() + 0.5, kegPos.getY(), kegPos.getZ() - 1.2, 180f, 0f);
            if (sl.getEntity(listener1Id[0]) instanceof SettlerEntity l1) l1.snapTo(kegPos.getX() - 1.5, kegPos.getY(), kegPos.getZ() - 2.0, 0f, 0f);
            if (sl.getEntity(listener2Id[0]) instanceof SettlerEntity l2) l2.snapTo(kegPos.getX() + 2.0, kegPos.getY(), kegPos.getZ() - 1.5, 0f, 0f);
            if (sl.getEntity(farId[0]) instanceof SettlerEntity f) {
                f.getNavigation().stop();
                f.snapTo(O.getX() + 24.0, O.getY(), O.getZ() + 20.0, 0f, 0f);
            }
        });
        int singWait = waitFor(ctx, sp, 400, s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            SettlerEntity active = BardPerformance.activeBard(sl, st);
            SettlerEntity l1 = sl.getEntity(listener1Id[0]) instanceof SettlerEntity e ? e : null;
            return active != null && !st.ballads.isEmpty() && st.ballads.getFirst().sung()
                    && l1 != null && l1.hasThought("ballad");
        });
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            renownAfterFirst[0] = st.renown;
            check(singWait >= 0, "Bard sang evening ballad in tavern (wait=" + singWait + ")");
            check(renownAfterFirst[0] == renownBefore[0] + Balance.BALLAD_RENOWN,
                    "singing new ballad awarded +" + Balance.BALLAD_RENOWN + " renown (got +" + (renownAfterFirst[0] - renownBefore[0]) + ")");
            if (sl.getEntity(listener1Id[0]) instanceof SettlerEntity l1) {
                check(l1.hasThought("ballad"), "nearby listener 1 gained ballad mood thought (+3)");
                check(!l1.isSleepTime(), "listener stays awake until 14500 during active performance");
            }
            if (sl.getEntity(listener2Id[0]) instanceof SettlerEntity l2) {
                check(l2.hasThought("ballad"), "nearby listener 2 gained ballad mood thought (+3)");
            }
            if (sl.getEntity(farId[0]) instanceof SettlerEntity f) {
                check(!f.hasThought("ballad"), "distant settler >12 blocks away did NOT get ballad mood");
            }
            look(player(s), O.getX() - 8.2, O.getY() + 0.5, O.getZ() + 13.0, O.getX() - 11.2, O.getY() + 1.0, O.getZ() + 15.8);
        });
        snapClean(ctx, sp, "hh_b1_bard");

        // Re-singing same sung ballad does NOT grant extra renown
        ctx.waitTicks(80);
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(st.renown == renownAfterFirst[0], "re-singing already-sung ballad grants +0 duplicate renown");
        });

        // Town Hall Songbook tab & Written Ballad Book (1 copy per ballad/day/player)
        sp.getServer().runOnServer(s -> {
            player(s).getInventory().clearContent();
            look(player(s), DESK.getX() + 0.5, DESK.getY() + 0.2, DESK.getZ() - 1.5, DESK.getX() + 0.5, DESK.getY() + 0.5, DESK.getZ() + 0.5);
            SettlementService.openTownHall(player(s), DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.clickScreenButton("gui.hearthholm.tab.chronicle");
        ctx.waitTicks(5);
        ctx.clickScreenButton("gui.hearthholm.chronicle.filter_songbook");
        ctx.waitTicks(5);
        ctx.clickScreenButton("gui.hearthholm.songbook.take");
        ctx.waitTicks(12);
        // Second click on same day should be refused (only 1 written book in inventory)
        ctx.clickScreenButton("gui.hearthholm.songbook.take");
        ctx.waitTicks(12);
        ctx.setScreen(() -> null);

        sp.getServer().runOnServer(s -> {
            ServerPlayer pl = player(s);
            int bookCount = 0;
            for (int i = 0; i < pl.getInventory().getContainerSize(); i++) {
                ItemStack st = pl.getInventory().getItem(i);
                if (st.is(Items.WRITTEN_BOOK)) {
                    bookCount += st.getCount();
                    WrittenBookContent content = st.get(DataComponents.WRITTEN_BOOK_CONTENT);
                    check(content != null && !content.pages().isEmpty(), "written ballad book has WrittenBookContent");
                    if (content != null) {
                        String pageText = content.pages().getFirst().raw().getString();
                        check(!pageText.contains("%") && !pageText.isBlank(), "written ballad book text contains no raw %");
                    }
                }
            }
            check(bookCount == 1, "exactly 1 copy given per ballad/day/player (got " + bookCount + ")");
        });
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            ItemStack clientBook = ItemStack.EMPTY;
            if (mc.player != null) {
                for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
                    ItemStack st = mc.player.getInventory().getItem(i);
                    if (st.is(Items.WRITTEN_BOOK)) { clientBook = st; break; }
                }
            }
            check(!clientBook.isEmpty(), "written ballad book synced to client inventory");
            if (!clientBook.isEmpty()) {
                mc.setScreenAndShow(new BookViewScreen(BookViewScreen.BookAccess.fromItem(clientBook)));
            }
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_b1_ballad_book");
        ctx.setScreen(() -> null);
        log("B1 Part B passed");

        // ---- PART C: Notice Board & Weekly Town Gazette ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            sl.setBlock(boardPos, ModBlocks.NOTICE_BOARD.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.NORTH), 3);
            check(st.noticeBoards.contains(boardPos), "NoticeBoardBlock registered in st.noticeBoards");
            check(!sl.getBlockState(boardPos).isPathfindable(PathComputationType.LAND),
                    "NoticeBoardBlock returns isPathfindable == false");
        });

        // Advance to Day 7 morning (6 * 24000 + 1200 = 145200) -> auto-publish Issue #1 (rich with Days 1-2 Chronicle & Ballad)
        sp.getServer().runCommand("time set 145200");
        int pub1Wait = waitFor(ctx, sp, 80, s -> !town(s).gazetteIssues.isEmpty());
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(pub1Wait >= 0 && st.gazetteIssues.size() == 1, "Day 7 morning tick published Gazette Issue #1");
            if (!st.gazetteIssues.isEmpty()) {
                GazetteIssue g = st.gazetteIssues.getFirst();
                check(g.number() == 1 && !g.news().isEmpty() && !g.ads().isEmpty(),
                        "Issue #1 has news (" + g.news().size() + ") and ads (" + g.ads().size() + ")");
                check(!g.balladTitle().getString().isBlank(), "Issue #1 includes latest Bard ballad spotlight");
                String hl = Component.translatable("gazette.hearthholm.headline." + g.headlineKind(),
                        g.headlineTown(), g.headlinePerson(), g.headlineThing()).getString();
                check(!hl.contains("%") && !hl.isBlank(), "Gazette Russian headline clean: " + hl);
                for (var n : g.news()) {
                    String ns = Component.translatable("gazette.hearthholm.news_line", n.day(), n.text()).getString();
                    check(!ns.contains("%"), "Gazette news clean: " + ns);
                }
                for (var gs : g.gossip()) {
                    String gss = Component.translatable("gazette.hearthholm.gossip." + gs.variant(), gs.first(), gs.second()).getString();
                    check(!gss.contains("%"), "Gazette gossip clean: " + gss);
                }
                for (var ad : g.ads()) {
                    String ads = Component.translatable("gazette.hearthholm.ad." + ad.key(), ad.arg1(), ad.arg2()).getString();
                    check(!ads.contains("%"), "Gazette ad clean: " + ads);
                }
            }
            // Open GazetteScreen within 8 blocks of boardPos while rich Issue #1 is active
            look(player(s), boardPos.getX() + 0.5, boardPos.getY() + 0.4, boardPos.getZ() - 2.5,
                    boardPos.getX() + 0.5, boardPos.getY() + 0.8, boardPos.getZ() + 0.5);
            GazetteService.open(player(s), boardPos);
        });
        ctx.waitForScreen(GazetteScreen.class);
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(12);
        ctx.takeScreenshot("hh_b1_gazette");
        ctx.setScreen(() -> null);

        // Day 8 must NOT auto-publish; Day 14 MUST auto-publish Issue #2; 8-issue cap enforced
        sp.getServer().runCommand("time set 169200");
        ctx.waitTicks(20);
        sp.getServer().runOnServer(s -> check(town(s).gazetteIssues.size() == 1, "Day 8 does NOT republish Gazette before 7 days"));

        sp.getServer().runCommand("time set 313200");
        int pub2Wait = waitFor(ctx, sp, 80, s -> town(s).gazetteIssues.size() == 2);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            check(pub2Wait >= 0 && st.gazetteIssues.size() == 2, "Day 14 morning tick published Gazette Issue #2");
            for (int i = 0; i < 8; i++) GazetteService.publishNow(sl, st);
            check(st.gazetteIssues.size() == GazetteService.MAX_ISSUES,
                    "Gazette keeps at most MAX_ISSUES=" + GazetteService.MAX_ISSUES + " (got " + st.gazetteIssues.size() + ")");
        });

        // Resident off-duty afternoon reads Notice Board naturally via SettlerBrain -> GazetteReadActivity
        sp.getServer().runCommand("time set 322000"); // Day 14 afternoon off-duty (!workTime && !sleepTime)
        sp.getServer().runOnServer(s -> {
            Balance.GAZETTE_READ_PERCENT = 100;
            GazetteReadActivity.reset();
            ServerLevel sl = s.overworld();
            if (sl.getEntity(listener1Id[0]) instanceof SettlerEntity reader) {
                reader.setFood(SettlerEntity.MAX_FOOD);
                reader.removeThought("fresh_news");
                reader.getNavigation().stop();
                reader.snapTo(boardPos.getX() + 3.5, boardPos.getY(), boardPos.getZ() - 2.5, 0f, 0f);
                reader.brain().pause();
            }
        });

        int readWait = waitFor(ctx, sp, 450, s -> {
            ServerLevel sl = s.overworld();
            return sl.getEntity(listener1Id[0]) instanceof SettlerEntity r && r.hasThought("fresh_news");
        });
        sp.getServer().runOnServer(s -> {
            Balance.GAZETTE_READ_PERCENT = 25;
            ServerLevel sl = s.overworld();
            SettlerEntity reader = sl.getEntity(listener1Id[0]) instanceof SettlerEntity e ? e : null;
            check(readWait >= 0 && reader != null && reader.hasThought("fresh_news"),
                    "resident naturally ran GazetteReadActivity & gained fresh_news thought (wait=" + readWait + ")");
            // Move other villagers out of the plaza foreground so the board + reader pose clearly
            if (sl.getEntity(listener2Id[0]) instanceof SettlerEntity l2) l2.snapTo(kegPos.getX(), kegPos.getY(), kegPos.getZ() - 1.5, 0f, 0f);
            if (sl.getEntity(carpId[0]) instanceof SettlerEntity c) c.snapTo(BENCH.getX(), BENCH.getY(), BENCH.getZ() + 1.0, 0f, 0f);
            if (sl.getEntity(masonId[0]) instanceof SettlerEntity m) m.snapTo(masonPos.getX(), masonPos.getY(), masonPos.getZ() + 1.0, 0f, 0f);
            if (reader != null) {
                reader.getNavigation().stop();
                reader.snapTo(boardPos.getX() - 0.85, boardPos.getY(), boardPos.getZ() - 1.05, -35f, 0f);
                reader.getLookControl().setLookAt(Vec3.atCenterOf(boardPos));
            }
            look(player(s), boardPos.getX() + 1.9, boardPos.getY() + 0.35, boardPos.getZ() - 2.8,
                    boardPos.getX() - 0.1, boardPos.getY() + 0.85, boardPos.getZ() + 0.2);
        });
        snapClean(ctx, sp, "hh_b1_board");
        log("B1 Part C passed");

        log("WAVE B1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " FAIL " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveB1Test failed: " + String.join("; ", FAILS));
        }
    }
}
