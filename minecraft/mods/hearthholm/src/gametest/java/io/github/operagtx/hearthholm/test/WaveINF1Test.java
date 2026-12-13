package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.BuiltStructure;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.infirmary.Infirmary;
import io.github.operagtx.hearthholm.town.war.War;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import java.util.*;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** INF1: defenders who fall at home go to an infirmary cot instead of dying; gear drops, level stays, they recover. */
final class WaveINF1Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("INF1 FAIL " + msg);
        log("INF1 ok " + msg);
    }

    private static void arm(SettlerEntity e) {
        e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        e.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
    }

    private static void kill(net.minecraft.server.level.ServerLevel l, SettlerEntity e) {
        e.hurtServer(l, l.damageSources().generic(), 10000f);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final UUID[] patient = new UUID[1];
        final BlockPos[] cot = new BlockPos[1];
        sp.getServer().runOnServer(s -> topUp(s, 4));
        ctx.waitTicks(20);
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var st = town(s);
            List<SettlerEntity> all = settlers(s);
            check(all.size() >= 3, "three residents (" + all.size() + ")");
            st.raid.phase = RaidState.ACTIVE;
            check(Infirmary.underAttack(s, st), "town under attack");

            // no infirmary: a fallen defender dies as before
            SettlerEntity a = all.get(0);
            arm(a);
            kill(l, a);
            check(!a.isAlive() && st.resident(a.getUUID()) == null, "no infirmary: dies for good");

            // an infirmary with one cot
            var bs = new BuiltStructure(Hearthholm.id("infirmary"), O.offset(-24, 0, 14), Direction.SOUTH, List.of());
            st.builtStructures.add(bs);
            AABB box = bs.worldBox();
            check(box != null, "infirmary box");
            BlockPos head = BlockPos.containing(box.getCenter().x, bs.origin.getY() + 1, box.getCenter().z);
            for (BlockPos p : List.of(head, head.north(), head.above(), head.north().above(), head.above(2), head.north().above(2)))
                l.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            l.setBlock(head.north(), Blocks.BED.white().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.FOOT), 3);
            l.setBlock(head, Blocks.BED.white().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.HEAD), 3);
            cot[0] = head;
            check(Infirmary.cots(l, st).equals(List.of(head)), "one cot found");
            check(!st.housingBeds().contains(head), "a cot is not a home bed");
            check(!Infirmary.healerOn(l, st), "no healer yet");

            SettlerEntity b = all.get(1);
            arm(b);
            int lvl = st.resident(b.getUUID()).level;
            BlockPos fell = b.blockPosition();
            kill(l, b);
            check(b.isAlive() && Infirmary.wounded(b) && b.getHealth() == 1f, "defender wounded, not dead");
            check(b.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty() && b.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "gear taken off");
            int dropped = l.getEntitiesOfClass(ItemEntity.class, new AABB(fell).inflate(3),
                    e -> e.getItem().is(Items.IRON_SWORD) || e.getItem().is(Items.IRON_HELMET)).size();
            check(dropped >= 2, "sword and helmet on the ground (" + dropped + ")");
            check(st.resident(b.getUUID()) != null && st.resident(b.getUUID()).level == lvl, "level and residence kept " + (st.resident(b.getUUID()) == null ? "no record" : st.resident(b.getUUID()).level + "/" + lvl));
            check(b.isSleeping() && head.equals(b.getSleepingPos().orElse(null)), "lies in the cot");
            var pt = Infirmary.get(s).patient(b.getUUID());
            check(pt != null && pt.until() == SettlementService.day(l) + 3, "3 days without a healer");
            b.hurtServer(l, l.damageSources().generic(), 50f);
            check(b.isAlive() && b.getHealth() == 1f, "no damage in the cot");
            check(War.soldiers(l, st).stream().noneMatch(e -> e == b), "not sent to war");

            SettlerEntity c = all.get(2);
            kill(l, c);
            check(!c.isAlive(), "infirmary full: dies");
            patient[0] = b.getUUID();

            var ops = s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var tag = (CompoundTag) Infirmary.CODEC.encodeStart(ops, Infirmary.get(s)).getOrThrow();
            check(Infirmary.CODEC.parse(ops, tag).getOrThrow().patient(b.getUUID()) != null, "saved");
            st.raid.phase = RaidState.NONE;
            check(!Infirmary.underAttack(s, st), "raid over");

            // a healer and a herbalist table in the infirmary: shorter recovery for the next patient
            l.setBlock(head.east(2), ModBlocks.HERBALIST_TABLE.defaultBlockState(), 3);
            topUp(s, 3);
            var healer = settlers(s).stream().filter(e -> e != b && st.resident(e.getUUID()) != null && !e.isChild()).findFirst().orElse(null);
            check(healer != null, "a healer");
            healer.setProfession(Professions.HEALER);
            check(Infirmary.healerOn(l, st), "healer on duty " + healer.professionId() + " child=" + healer.isChild() + " table=" + l.getBlockState(head.east(2)) + " inBox=" + Infirmary.inInfirmary(st, head.east(2)));
            var pl = p(s);
            pl.teleportTo(l, head.getX() + 2.5, head.getY(), head.getZ() + 2.5, java.util.Set.of(), 135f, 30f, false);
        });
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> { mc.setScreenAndShow(null); mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_inf1_cot");
        sp.getServer().runCommand("time add 72000");
        ctx.waitTicks(60);
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var b = (SettlerEntity) l.getEntity(patient[0]);
            check(b != null && !Infirmary.wounded(b) && !b.isSleeping() && b.getHealth() == b.getMaxHealth()
                    && !b.isInvulnerable() && Infirmary.get(s).patient(b.getUUID()) == null, "recovered after 3 days");
            var st = town(s);
            st.raid.phase = RaidState.ACTIVE;
            var d = settlers(s).stream().filter(e -> st.resident(e.getUUID()) != null && !e.isChild()
                    && !e.professionId().equals(Professions.HEALER.id())).findFirst().orElse(null);
            check(d != null, "another defender");
            kill(l, d);
            var pt = Infirmary.get(s).patient(d.getUUID());
            check(d.isAlive() && pt != null && pt.until() == SettlementService.day(l) + 2, "2 days with a healer");
            Infirmary.get(s).recoverAll(s, st.id);
            st.raid.phase = RaidState.NONE;
            check(!Infirmary.wounded(d), "operator recover");
        });
        sp.getServer().runCommand("hearthholm infirmary");
        log("INF1 RESULT: fails=0");
    }

    private static net.minecraft.server.level.ServerPlayer p(net.minecraft.server.MinecraftServer s) { return player(s); }
}
