package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave R4 «Miner»: a measured workday of the miner at a default spiral mine - how much of the day goes to walking and
 * unloading and how many blocks get dug. The numbers are logged as a status histogram.
 */
final class WaveR4Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveR4Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("R4 FAIL: " + m);
        }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("R4 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 0");   // the start of the workday
        final UUID[] id = new UUID[1];
        final int[] mined0 = new int[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (l.getBlockEntity(MINE) instanceof WorkSiteBlockEntity w) {
                w.setOption("bottom_y", MINE.getY() - 28);
                log("R4 mine at " + MINE + " mode=" + w.option("mode") + " bottom=" + w.option("bottom_y") + " warehouse=" + st.storagePositions().stream().findFirst().orElse(null));
            }
            SettlerProfile profile = new SettlerProfile(51, false, Appearance.PRESETS.get(1).pack(), List.of(6, 5, 6, 5, 7),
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
            e.store(new ItemStack(Items.IRON_PICKAXE));
            e.store(new ItemStack(Items.IRON_SHOVEL));
            e.store(new ItemStack(Items.TORCH, 32));
            e.store(new ItemStack(Items.BREAD, 8));
            // pockets nearly full of odds and ends: the first unload trip comes at once
            Item[] odds = {Items.FLINT, Items.CLAY_BALL, Items.BONE, Items.STRING, Items.FEATHER, Items.PAPER, Items.SUGAR, Items.SNOWBALL,
                    Items.GUNPOWDER, Items.SLIME_BALL, Items.GLOWSTONE_DUST, Items.BRICK};
            for (Item it : odds) e.store(new ItemStack(it, 1));
            // a hauler lives in town (record only): the miner may unload into the chest at the stake
            ResidentRecord hauler = new ResidentRecord(UUID.randomUUID(), new SettlerProfile(52, true, Appearance.PRESETS.get(2).pack(),
                    List.of(5, 5, 5, 5, 5), List.of(), false, -1));
            hauler.profession = Professions.HAULER.id();
            st.residents.add(hauler);
            id[0] = e.getUUID();
            mined0[0] = st.stats.getOrDefault("mined", 0);
        });
        Map<String, Integer> hist = new TreeMap<>();
        final String[] cur = new String[1];
        int samples = 300;   // 300 x 20 = 6000 ticks
        for (int i = 0; i < samples; i++) {
            ctx.waitTicks(20);
            final int tick = i;
            sp.getServer().runOnServer(s -> {
                cur[0] = s.overworld().getEntity(id[0]) instanceof SettlerEntity e
                        ? e.status().getString().replaceAll("[0-9]+%?", "#") : "gone";
                if (tick % 25 == 0 && s.overworld().getEntity(id[0]) instanceof SettlerEntity e)
                    log("R4 t=" + tick * 20 + " status=" + e.status().getString() + " at=" + e.blockPosition() + " free=" + e.freeSlots()
                            + " mined=" + (town(s).stats.getOrDefault("mined", 0) - mined0[0]));
            });
            hist.merge(cur[0], 1, Integer::sum);
        }
        final int[] mined = new int[1];
        sp.getServer().runOnServer(s -> mined[0] = town(s).stats.getOrDefault("mined", 0) - mined0[0]);
        StringBuilder sb = new StringBuilder();
        hist.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue())
                .forEach(e -> sb.append("\n   ").append(e.getValue() * 100 / samples).append("% ").append(e.getKey()));
        log("R4 miner day: mined=" + mined[0] + " blocks in 6000 ticks; status share:" + sb);
        int digging = 0;
        for (var e : hist.entrySet()) if (e.getKey().startsWith("Mining") || e.getKey().startsWith("Mine")) digging += e.getValue();
        log("R4 digging share=" + digging * 100 / samples + "%");
        check(mined[0] > 0, "the miner digs at all");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            int odds = 0;
            for (BlockPos p : List.of(MINE.west(), MINE.east(), MINE.north(), MINE.south()))
                if (l.getBlockEntity(p) instanceof net.minecraft.world.Container c)
                    odds += io.github.operagtx.hearthholm.settlement.Storage.count(List.of(c), x -> x.is(Items.SUGAR) || x.is(Items.BONE) || x.is(Items.FEATHER));
            check(odds >= 3, "with a hauler in town the miner unloads into the chest at the mine stake, found " + odds);
            if (l.getEntity(id[0]) instanceof SettlerEntity e) {
                int waste = e.count(x -> x.is(Items.DIRT) || x.is(Items.GRAVEL) || x.is(Items.ANDESITE) || x.is(Items.DIORITE) || x.is(Items.GRANITE) || x.is(Items.TUFF));
                log("R4 pockets at the end: " + e.inventory().getItems().stream().filter(x -> !x.isEmpty()).map(ItemStack::toString).toList());
                check(waste <= 64 + 8, "waste rock stays in the mine (one filler stack is kept), carried " + waste);
            }
        });
        log("R4 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
