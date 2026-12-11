package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * R5 «Ore sense»: a level-5 miner at a spiral mine feels a buried iron pair and a buried diamond pair ~10-12 blocks off the plan, digs a
 * stair tunnel to each and mines them out.
 */
final class WaveR5Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveR5Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("R5 FAIL: " + m);
        }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("R5 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 0");
        final UUID[] id = new UUID[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (l.getBlockEntity(MINE) instanceof WorkSiteBlockEntity w) w.setOption("bottom_y", MINE.getY() - 28);
            SettlerProfile profile = new SettlerProfile(53, false, Appearance.PRESETS.get(1).pack(), List.of(6, 5, 6, 5, 7),
                    List.of(Hearthholm.id("hardworking")), false, -1);
            SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
            e.setup(profile, st.id);
            e.markArrived();
            e.setFamily(FamilyData.adult(SettlementService.day(l)));
            e.setFood(SettlerEntity.MAX_FOOD);
            BlockPos at = O.offset(0, 0, -4);
            e.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
            l.addFreshEntity(e);
            ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
            rec.family = e.family();
            st.residents.add(rec);
            e.syncRecord();
            e.setProfession(Professions.MINER);
            e.setXp(Professions.MINER.id(), Balance.LEVEL_XP[4]);   // level 5: rare ore too
            e.store(new ItemStack(Items.IRON_PICKAXE));
            e.store(new ItemStack(Items.IRON_SHOVEL));
            e.store(new ItemStack(Items.TORCH, 32));
            e.store(new ItemStack(Items.BREAD, 8));
            e.store(new ItemStack(Items.COBBLESTONE, 64));
            id[0] = e.getUUID();
            log("R5 miner level=" + e.level(Professions.MINER.id()));
        });
        // a wide stone mass around the tunnel mine (no other ore) with an iron pair and a diamond pair beyond the reach of the side branches
        final BlockPos[] iron = {MINE.offset(15, 0, 10), MINE.offset(15, 1, 10)}, diamond = {MINE.offset(-15, -1, 18), MINE.offset(-15, 0, 18)};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            for (int dz = 1; dz <= 34; dz++)
                for (int dx = -18; dx <= 18; dx++)
                    for (int dy = -1; dy <= 4; dy++) l.setBlock(MINE.offset(dx, dy, dz), Blocks.STONE.defaultBlockState(), 2);
            for (BlockPos p : iron) l.setBlock(p, Blocks.IRON_ORE.defaultBlockState(), 2);
            for (BlockPos p : diamond) l.setBlock(p, Blocks.DIAMOND_ORE.defaultBlockState(), 2);
            log("R5 iron " + iron[0] + ", diamond " + diamond[0] + ", mine " + MINE);
        });
        final boolean[] done = new boolean[2];
        final int[] sensed = new int[1];
        int t = 0;
        for (; t < 600 && !(done[0] && done[1]); t++) {
            ctx.waitTicks(20);
            final int tick = t;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                done[0] = !l.getBlockState(iron[0]).is(Blocks.IRON_ORE) && !l.getBlockState(iron[1]).is(Blocks.IRON_ORE);
                done[1] = !l.getBlockState(diamond[0]).is(Blocks.DIAMOND_ORE) && !l.getBlockState(diamond[1]).is(Blocks.DIAMOND_ORE);
                sensed[0] = town(s).stats.getOrDefault("ore_sensed", 0);
                if (tick % 25 == 0 && l.getEntity(id[0]) instanceof SettlerEntity e)
                    log("R5 t=" + tick * 20 + " status=" + e.status().getString() + " at=" + e.blockPosition() + " iron=" + done[0] + " diamond=" + done[1] + " sensed=" + sensed[0]);
            });
        }
        log("R5 after " + t * 20 + " ticks: iron mined=" + done[0] + " diamond mined=" + done[1] + " tunnels=" + sensed[0]);
        check(sensed[0] > 0, "the miner felt ore and dug towards it");
        check(done[1], "the diamonds 3 blocks off the side branches are mined out");
        check(done[0], "the iron 3 blocks off the side branches is mined out");
        sp.getServer().runOnServer(s -> {
            if (s.overworld().getEntity(id[0]) instanceof SettlerEntity e)
                log("R5 pockets: " + e.inventory().getItems().stream().filter(x -> !x.isEmpty()).map(ItemStack::toString).toList());
        });
        log("R5 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
