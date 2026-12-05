package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.block.IronTrapBlock;
import io.github.operagtx.hearthholm.block.IronTrapBlockEntity;
import io.github.operagtx.hearthholm.combat.Traps;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.StoneGolems;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEffects;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.FamilyData;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * R6: the miner's stone golem (made from a golem heart, defends, takes the miner's load and hauls it to the warehouse,
 * crumbles instead of dying and is mended by the smith) and the guard's iron traps (a trap holds a hostile mob in place
 * without letting it strike, the guard re-arms sprung traps and lays new ones on the ground where monsters walk).
 */
final class WaveR6Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveR6Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("R6 FAIL: " + m);
        }
    }

    private static SettlerEntity adult(ServerLevel l, Settlement st, int nameIdx, BlockPos pos, Profession prof) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 7), List.of(Hearthholm.id("hardworking")), false, -1);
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
        l.addFreshEntity(h);
        return h;
    }

    private static StoneGolemEntity golem(ServerLevel l, UUID id) {
        return l.getEntity(id) instanceof StoneGolemEntity g ? g : null;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("R6 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final UUID[] ids = new UUID[6];   // miner, golem, husk, guard, smith, trapped husk

        // ---- 1. the golem heart ---------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity m = adult(l, st, 53, O.offset(0, 0, -4), Professions.MINER);
            m.store(new ItemStack(Items.IRON_PICKAXE));
            m.store(new ItemStack(Items.IRON_SHOVEL));
            m.store(new ItemStack(Items.TORCH, 32));
            m.store(new ItemStack(Items.BREAD, 8));
            ids[0] = m.getUUID();
            ServerPlayer p = player(s);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.GOLEM_HEART, 2));
            StoneGolems.useHeart(p, m, InteractionHand.MAIN_HAND);
            StoneGolemEntity g = StoneGolems.of(m);
            check(g != null, "the golem heart raises a golem bound to the miner");
            if (g != null) ids[1] = g.getUUID();
            StoneGolems.useHeart(p, m, InteractionHand.MAIN_HAND);
            int golems = l.getEntities(ModEntities.STONE_GOLEM, x -> x.isAlive()).size();
            check(golems == 1, "one golem per miner (found " + golems + ")");
            log("R6 heart: golem=" + (g != null) + " golems=" + golems + " hearts left=" + p.getMainHandItem().getCount());
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
        ctx.waitTicks(60);

        // ---- 2. the golem fights for the miner --------------------------------------------------------------------------
        final boolean[] defended = new boolean[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            StoneGolemEntity g = golem(l, ids[1]);
            if (g == null) return;
            Husk h = husk(l, g.blockPosition().offset(3, 0, 0));
            ids[2] = h.getUUID();
            log("R6 husk at " + h.blockPosition() + " golem at " + g.blockPosition());
        });
        for (int t = 0; t < 30 && !defended[0]; t++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                var e = l.getEntity(ids[2]);
                if (e instanceof Husk h && h.getLastHurtByMob() instanceof StoneGolemEntity) defended[0] = true;
                if (e == null || !e.isAlive()) defended[0] |= golem(l, ids[1]) != null && golem(l, ids[1]).getLastHurtMob() != null;
            });
        }
        check(defended[0], "the golem strikes a hostile mob near its miner");
        sp.getServer().runOnServer(s -> {
            var e = s.overworld().getEntity(ids[2]);
            if (e != null) e.discard();
            // a name-tagged husk is a pet, not a foe; a golem whose bond went stale finds the town's miner again
            ServerLevel l = s.overworld();
            StoneGolemEntity g = golem(l, ids[1]);
            if (g == null) return;
            Husk pet = husk(l, g.blockPosition().offset(3, 0, 0));
            pet.setNoAi(true);
            pet.setCustomName(net.minecraft.network.chat.Component.literal("Bob"));
            ids[2] = pet.getUUID();
            try {
                var f = StoneGolemEntity.class.getDeclaredField("owner");
                f.setAccessible(true);
                f.set(g, UUID.randomUUID());
            } catch (ReflectiveOperationException ex) { check(false, "golem owner field: " + ex); }
        });
        ctx.waitTicks(60);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            StoneGolemEntity g = golem(l, ids[1]);
            var pet = l.getEntity(ids[2]) instanceof Husk h ? h : null;
            check(g != null && pet != null && g.getTarget() != pet && pet.getHealth() == pet.getMaxHealth(), "the golem leaves a name-tagged mob alone");
            check(g != null && ids[0].equals(g.owner()), "a golem with a stale bond goes back to the town's miner");
            if (pet != null) pet.discard();
        });

        // ---- 3. the miner unloads into the golem, the golem hauls to the warehouse -------------------------------------
        final int[] andesite0 = new int[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            andesite0[0] = stock(s, Items.ANDESITE);
            if (!(l.getEntity(ids[0]) instanceof SettlerEntity m)) return;
            var inv = m.inventory();
            int free = 0;
            for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).isEmpty()) free++;
            for (int i = 0; i < inv.getContainerSize() && free > 1; i++)
                if (inv.getItem(i).isEmpty()) {
                    inv.setItem(i, new ItemStack(Items.ANDESITE, 64));
                    free--;
                }
            log("R6 miner pockets filled with andesite, free=" + free + " size=" + inv.getContainerSize());
        });
        final int[] hauls = new int[1], loads = new int[1], andesite = new int[1];
        final boolean[] sawHauling = new boolean[1];
        for (int t = 0; t < 180 && !(hauls[0] > 0 && andesite[0] > andesite0[0]); t++) {
            ctx.waitTicks(20);
            final int tick = t;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                hauls[0] = st.stats.getOrDefault("golem_hauls", 0);
                loads[0] = st.stats.getOrDefault("golem_loads", 0);
                andesite[0] = stock(s, Items.ANDESITE);
                StoneGolemEntity g = golem(l, ids[1]);
                if (g != null && g.isHauling()) sawHauling[0] = true;
                if (tick % 15 == 0 && l.getEntity(ids[0]) instanceof SettlerEntity m)
                    log("R6 t=" + tick * 20 + " miner=" + m.status().getString() + " @" + m.blockPosition() + " golem@" + (g == null ? "-" : g.blockPosition()
                            + " free=" + g.freeSlots() + " hauling=" + g.isHauling()) + " loads=" + loads[0] + " hauls=" + hauls[0] + " andesite=" + andesite[0]);
            });
        }
        log("R6 haul: loads=" + loads[0] + " hauls=" + hauls[0] + " andesite " + andesite0[0] + " -> " + andesite[0] + " sawHauling=" + sawHauling[0]);
        check(loads[0] > 0, "the miner unloads into the golem");
        check(sawHauling[0] && hauls[0] > 0, "the full golem walks to the warehouse");
        check(andesite[0] >= andesite0[0] + 64 * 10, "the golem's load ends up in the warehouse chests");

        // ---- 4. crumbles instead of dying, the smith mends it -----------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            StoneGolemEntity g = golem(l, ids[1]);
            if (g == null) return;
            g.snapTo(O.getX() + 18.5, O.getY(), O.getZ() - 3.5, 0f, 0f);
            g.hurtServer(l, l.damageSources().generic(), 1000f);
            check(g.isAlive() && g.isDormant(), "a beaten golem crumbles into a heap but stays");
            g.hurtServer(l, l.damageSources().generic(), 1000f);
            check(g.isAlive(), "a crumbled heap takes no more damage");
            // a smithy (anvil, lit furnace, bed, door) east of the kitchen
            BlockState planks = Blocks.OAK_PLANKS.defaultBlockState(), roof = Blocks.SPRUCE_PLANKS.defaultBlockState();
            box(l, 16, 0, -11, 22, 3, -6, planks, roof);
            door(l, O.offset(19, 0, -6));
            BlockPos anvil = O.offset(17, 0, -10);
            l.setBlock(anvil, ModBlocks.SMITH_ANVIL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            l.setBlock(O.offset(21, 0, -10), Blocks.FURNACE.defaultBlockState(), 3);
            l.setBlock(O.offset(19, 2, -10), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
            l.setBlock(O.offset(21, 0, -7), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
            l.setBlock(O.offset(21, 0, -8), b.setValue(BedBlock.PART, BedPart.FOOT), 3);
            SettlementService.onWorkshopPlaced(l, anvil, player(s));
            st.rescan(l);
            SettlerEntity smith = adult(l, st, 31, O.offset(19, 0, -4), Professions.SMITH);
            ids[4] = smith.getUUID();
            log("R6 golem crumbled at " + g.blockPosition() + " inTown=" + st.contains(l.dimension(), g.blockPosition()) + " hp=" + g.getHealth());
        });
        final boolean[] mended = new boolean[1];
        for (int t = 0; t < 120 && !mended[0]; t++) {
            ctx.waitTicks(20);
            final int tick = t;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                StoneGolemEntity g = golem(l, ids[1]);
                mended[0] = g != null && !g.isDormant();
                if (tick % 15 == 0 && l.getEntity(ids[4]) instanceof SettlerEntity smith)
                    log("R6 t=" + tick * 20 + " smith=" + smith.status().getString() + " @" + smith.blockPosition() + " golem hp=" + (g == null ? -1 : g.getHealth()));
            });
        }
        check(mended[0], "the smith mends the crumbled golem with iron and stone");
        sp.getServer().runOnServer(s -> log("R6 repaired=" + town(s).stats.getOrDefault("golem_repaired", 0)));

        // ---- 5. a trap holds a husk in place, harmless ------------------------------------------------------------------
        final BlockPos trap = O.offset(-6, 0, 10), heat = O.offset(-9, 0, 17);
        final float[] hp0 = new float[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            l.setBlock(trap, ModBlocks.IRON_TRAP.defaultBlockState(), 3);
            Husk h = husk(l, trap);
            hp0[0] = h.getHealth();
            ids[5] = h.getUUID();
            if (l.getEntity(ids[0]) instanceof SettlerEntity m) h.setTarget(m);
        });
        ctx.waitTicks(60);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            boolean sprung = l.getBlockState(trap).getBlock() instanceof IronTrapBlock && !l.getBlockState(trap).getValue(IronTrapBlock.SET);
            check(sprung, "the trap snaps shut on a hostile mob");
            if (!(l.getEntity(ids[5]) instanceof Husk h)) {
                check(false, "the trapped husk is still there");
                return;
            }
            double off = Math.hypot(h.getX() - trap.getX() - 0.5, h.getZ() - trap.getZ() - 0.5);
            log("R6 trap: sprung=" + sprung + " hp " + hp0[0] + " -> " + h.getHealth() + " off=" + off + " ensnared=" + h.hasEffect(ModEffects.ENSNARED)
                    + " target=" + h.getTarget() + " holding=" + (l.getBlockEntity(trap) instanceof IronTrapBlockEntity be && be.holding()));
            check(h.hasEffect(ModEffects.ENSNARED), "the caught husk is ensnared");
            check(off < 0.5, "the caught husk stays on the trap");
            check(h.getTarget() == null, "the caught husk cannot go for anyone");
            check(h.getHealth() <= hp0[0] - Balance.TRAP_SNAP_DAMAGE, "the jaws bite");
            h.kill(l);
        });
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            check(l.getBlockEntity(trap) instanceof IronTrapBlockEntity be && !be.holding(), "the trap lets go of a dead mob");
            log("R6 caught=" + town(s).stats.getOrDefault("trap_caught", 0) + " inTown(trap)=" + town(s).contains(l.dimension(), trap)
                    + " inTown(heat)=" + town(s).contains(l.dimension(), heat));
        });

        // ---- 6. the guard re-arms the sprung trap and lays a new one where monsters walk ------------------------------
        int cd0 = Balance.GUARD_TRAP_COOLDOWN_TICKS;
        Balance.GUARD_TRAP_COOLDOWN_TICKS = 40;
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (l.getBlockEntity(O.offset(11, 0, 2)) instanceof Container c) c.setItem(20, new ItemStack(Traps.item(), 4));
            Traps.markHeat(st, heat, 10);
            SettlerEntity guard = adult(l, st, 44, O.offset(3, 0, 12), Professions.GUARD);
            guard.setShift(SettlerEntity.SHIFT_DAY);
            ids[3] = guard.getUUID();
        });
        final boolean[] rearmed = new boolean[1], laid = new boolean[1];
        for (int t = 0; t < 120 && !(rearmed[0] && laid[0]); t++) {
            ctx.waitTicks(20);
            final int tick = t;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                rearmed[0] = l.getBlockState(trap).getBlock() instanceof IronTrapBlock && l.getBlockState(trap).getValue(IronTrapBlock.SET);
                for (BlockPos p : BlockPos.betweenClosed(heat.offset(-2, -1, -2), heat.offset(2, 1, 2)))
                    if (l.getBlockState(p).getBlock() instanceof IronTrapBlock) laid[0] = true;
                if (tick % 15 == 0 && l.getEntity(ids[3]) instanceof SettlerEntity g)
                    log("R6 t=" + tick * 20 + " guard=" + g.status().getString() + " @" + g.blockPosition() + " rearmed=" + rearmed[0] + " laid=" + laid[0]);
            });
        }
        Balance.GUARD_TRAP_COOLDOWN_TICKS = cd0;
        check(rearmed[0], "the guard sets the sprung trap again");
        check(laid[0], "the guard lays a trap on the ground where monsters walk");
        sp.getServer().runOnServer(s -> log("R6 traps set=" + town(s).stats.getOrDefault("trap_set", 0) + " reset=" + town(s).stats.getOrDefault("trap_reset", 0)));

        // ---- 7. a picture of the golem and the traps --------------------------------------------------------------------
        final BlockPos stage = O.offset(-6, 0, 4);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            StoneGolemEntity g = golem(l, ids[1]);
            if (g == null) return;
            g.setNoAi(true);
            g.snapTo(stage.getX() + 0.5, stage.getY(), stage.getZ() + 0.5, 180f, 0f);
            g.setYHeadRot(180f);
            g.setYBodyRot(180f);
            for (int i = 0; i < 13; i++) g.cargo().setItem(i, new ItemStack(Items.IRON_ORE, 8));
            g.cargo().setChanged();
            l.setBlock(stage.offset(2, 0, 0), ModBlocks.IRON_TRAP.defaultBlockState(), 3);
            l.setBlock(stage.offset(-2, 0, 0), ModBlocks.IRON_TRAP.defaultBlockState().setValue(IronTrapBlock.SET, false), 3);
            log("R6 stage golem load=" + g.load());
        });
        sp.getServer().runCommand("tp @p " + (stage.getX() + 0.5) + " " + (stage.getY() + 0.4) + " " + (stage.getZ() - 3.2) + " 0 20");
        ctx.waitTicks(40);
        ctx.takeScreenshot("hh_r6_golem");
        sp.getServer().runCommand("tp @p " + (stage.getX() - 1.5) + " " + (stage.getY() + 0.4) + " " + (stage.getZ() + 3.5) + " -145 22");
        ctx.waitTicks(30);
        ctx.takeScreenshot("hh_r6_golem_back");
        log("R6 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
