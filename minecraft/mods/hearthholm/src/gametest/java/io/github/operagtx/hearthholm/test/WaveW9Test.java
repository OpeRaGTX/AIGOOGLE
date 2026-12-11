package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.combat.ShadowArts;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.samurai.NinjaEntity;
import io.github.operagtx.hearthholm.entity.samurai.SamuraiEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.threat.SamuraiWar;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.world.fort.FortData;
import io.github.operagtx.hearthholm.world.fort.FortKind;
import io.github.operagtx.hearthholm.world.fort.FortLoot;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W9: the samurai camp and the shadow arts.
 * <ol>
 *   <li>the dojo is a fort kind of its own (no captain, prisoners or raid link), with a blueprint and its own loot;</li>
 *   <li>declaring the war plans the camp 220..360 blocks from the town;</li>
 *   <li>the camp is raised, its chest takes the dojo loot, its garrison of samurai and ninjas spawns when a player comes
 *   close and drops the rare materials more often; screenshot of the camp;</li>
 *   <li>when the garrison falls the camp is cleared and a new one is planned ten days later;</li>
 *   <li>the tree runs down from parry: blade, mask, suit; the shadow arts also need the samurai trophy; the engineer assembles the mask; screenshot of the tree;</li>
 *   <li>a settler in the mask steps behind its foe.</li>
 * </ol>
 */
final class WaveW9Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW9Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W9 FAIL: " + m);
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

    private static final UUID[] FORT = new UUID[1];
    private static final float[] VIEW = new float[2];

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W9 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("gamerule spawn_mobs false");
        ShadowArts.reset();

        // ---- 1. the fort kind -------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            FortKind k = FortKind.byId("samurai_dojo");
            check(k == FortKind.SAMURAI_DOJO && k.samurai() && !k.hasCaptain() && !k.hasPrisoners() && !k.hasRift() && !k.affectsRaids(),
                    "the dojo is its own fort kind without captain, prisoners, rift or raid link");
            Blueprint bp = BlueprintLibrary.fort(k.id());
            JsonObject meta = BlueprintLibrary.fortMeta(k.id());
            check(bp != null && meta != null && meta.getAsJsonArray("garrison").size() == Balance.DOJO_GARRISON,
                    "the dojo blueprint and its garrison spots load");
            check(FortLoot.tableForKind("dojo") == FortLoot.LT_DOJO, "the dojo chest has its own loot table");
            check(s.reloadableRegistries().getLootTable(FortLoot.LT_DOJO) != net.minecraft.world.level.storage.loot.LootTable.EMPTY,
                    "the dojo loot table exists");
        });

        // ---- 2. the war plans the camp ----------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (String k : List.of(SamuraiWar.WAR, SamuraiWar.NEXT, SamuraiWar.DOJO_PLAN, SamuraiWar.DOJO_X, SamuraiWar.DOJO_Z,
                    SamuraiWar.DOJO_LIVE, SamuraiWar.DOJO_NEXT, SamuraiWar.DOJO_TRIES)) st.stats.remove(k);
            SamuraiWar.declare(l, st);
            int dx = st.stats.getOrDefault(SamuraiWar.DOJO_X, 0) - st.center.getX(), dz = st.stats.getOrDefault(SamuraiWar.DOJO_Z, 0) - st.center.getZ();
            double d = Math.sqrt(dx * dx + dz * dz);
            log("W9 planned camp at distance " + d);
            check(st.stats.getOrDefault(SamuraiWar.DOJO_PLAN, 0) == 1 && d >= Balance.DOJO_MIN_DIST - 1 && d <= Balance.DOJO_MAX_DIST + 1,
                    "the war plans the camp " + Balance.DOJO_MIN_DIST + ".." + Balance.DOJO_MAX_DIST + " blocks away: " + d);
        });

        // ---- 3. the camp is raised; the garrison spawns -----------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            int x = O.getX() + 90, z = O.getZ() + 6;
            l.getChunk(x >> 4, z >> 4);
            int y = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            FortData f = SamuraiWar.placeDojoAt(l, st, new BlockPos(x, y, z));
            check(f != null, "the camp is raised");
            if (f == null) return;
            FORT[0] = f.id;
            check(st.stats.getOrDefault(SamuraiWar.DOJO_LIVE, 0) == 1 && st.stats.getOrDefault(SamuraiWar.DOJO_PLAN, 0) == 0
                    && SamuraiWar.liveDojo(l, st) == f, "the town knows its standing camp");
            Blueprint bp = BlueprintLibrary.fort(FortKind.SAMURAI_DOJO.id());
            BlockPos chest = bp.toWorld(f.stake, f.facing, 8, 1, 14);
            boolean rare = false;
            if (l.getBlockEntity(chest) instanceof RandomizableContainerBlockEntity c) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    ItemStack it = c.getItem(i);
                    if (it.is(ModItems.TAMAHAGANE) || it.is(ModItems.SHADOW_SILK)) rare = true;
                }
            }
            check(l.getBlockState(chest).is(Blocks.CHEST) && rare, "the dojo chest holds tamahagane or shadow silk");
            BlockPos front = bp.toWorld(f.stake, f.facing, -5, 1, -7);
            double fy = f.stake.getY() + 9;
            double ddx = f.center.getX() + 0.5 - (front.getX() + 0.5), ddz = f.center.getZ() + 0.5 - (front.getZ() + 0.5);
            VIEW[0] = (float) (Math.toDegrees(Math.atan2(ddz, ddx)) - 90.0);
            VIEW[1] = (float) Math.toDegrees(Math.atan2(fy + 1.6 - (f.stake.getY() + 2), Math.sqrt(ddx * ddx + ddz * ddz)));
            ServerPlayer p = player(s);
            p.getAbilities().mayfly = true; p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(l, front.getX() + 0.5, fy, front.getZ() + 0.5, java.util.Set.of(), VIEW[0], VIEW[1], false);
        });
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            FortData f = io.github.operagtx.hearthholm.world.fort.FortStorage.get(s).byId(FORT[0]);
            if (f == null) return;
            check(f.isGarrisonSpawned() && f.garrisonIds.size() == Balance.DOJO_GARRISON, "the garrison spawns: " + f.garrisonIds.size());
            int samurai = 0, ninjas = 0, boosted = 0;
            for (UUID id : f.garrisonIds) {
                Entity e = l.getEntity(id);
                if (e instanceof NinjaEntity) ninjas++;
                else if (e instanceof SamuraiEntity) samurai++;
                if (e instanceof SamuraiEntity se) {
                    se.setNoAi(true);
                    if (se.materialChance(Balance.TAMAHAGANE_DROP_PERCENT) == Balance.DOJO_MATERIAL_DROP_PERCENT) boosted++;
                }
            }
            check(samurai >= 3 && ninjas >= 1 && samurai + ninjas == f.garrisonIds.size(), "samurai and ninjas guard the dojo: " + samurai + "/" + ninjas);
            check(boosted == samurai + ninjas, "the dojo guards drop the rare materials more often");
        });
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.getInput().lookAt(VIEW[0], VIEW[1]);
        ctx.waitTicks(40);
        ctx.takeScreenshot("hh_w9_dojo");

        // ---- 4. the camp falls -------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            FortData f = io.github.operagtx.hearthholm.world.fort.FortStorage.get(s).byId(FORT[0]);
            if (f == null) return;
            for (UUID id : List.copyOf(f.garrisonIds)) {
                if (l.getEntity(id) instanceof SamuraiEntity e) e.hurtServer(l, l.damageSources().playerAttack(p), 1000f);
            }
            check(f.isCleared(), "the camp is cleared when its garrison falls");
            long day = SettlementService.day(l);
            SamuraiWar.tickDojo(l, st, day);
            check(st.stats.getOrDefault(SamuraiWar.DOJO_LIVE, 0) == 0
                    && st.stats.getOrDefault(SamuraiWar.DOJO_NEXT, 0) == (int) (day + Balance.SAMURAI_RAID_DAYS),
                    "a new camp is planned ten days later");
            SamuraiWar.tickDojo(l, st, day);
            check(st.stats.getOrDefault(SamuraiWar.DOJO_PLAN, 0) == 0, "no new camp before its day");
            for (ItemEntity it : l.getEntitiesOfClass(ItemEntity.class, new AABB(f.center).inflate(24))) it.discard();
        });

        // ---- 5. the shadow arts -------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            LabTech.Tech mask = LabTech.Tech.NINJA_MASK, suit = LabTech.Tech.NINJA_SUIT;
            check(LabTech.Tech.SAMURAI_BLADE.requires.equals(List.of("parry")) && LabTech.Tech.SAMURAI_BLADE.col == LabTech.Tech.PARRY.col
                    && mask.col == LabTech.Tech.PARRY.col && suit.col == mask.col && LabTech.Tech.SAMURAI_BLADE.row == LabTech.Tech.PARRY.row + 1
                    && mask.row == LabTech.Tech.SAMURAI_BLADE.row + 1 && suit.row == mask.row + 1, "the branch runs straight down from parry");
            java.util.Set<String> cells = new java.util.HashSet<>();
            for (LabTech.Tech t : LabTech.Tech.values()) check(cells.add(t.col + ":" + t.row), "no two research nodes share a cell: " + t);
            check(mask.branch == LabTech.Branch.SHADOW && suit.branch == LabTech.Branch.SHADOW && mask.requires.equals(List.of("samurai_blade", SamuraiWar.TROPHY))
                    && suit.requires.equals(List.of("ninja_mask")), "the shadow branch: the mask after the trophy, the suit after the mask");
            st.lab.done.remove(SamuraiWar.TROPHY);
            st.lab.done.remove("ninja_mask");
            st.lab.done.remove("ninja_suit");
            st.lab.queue.clear();
            st.lab.done.add("samurai_blade");
            check(!st.lab.queueable(mask), "without the samurai trophy the shadow arts stay closed");
            st.lab.done.add(SamuraiWar.TROPHY);
            check(st.lab.queueable(mask) && !st.lab.queueable(suit), "the trophy opens the mask research");
            LabTech.Craft cm = LabTech.Craft.NINJA_MASK, cs = LabTech.Craft.NINJA_SUIT;
            check(cm.needs == mask && cm.result() == ModItems.NINJA_MASK && cs.needs == suit && cs.result() == ModItems.NINJA_SUIT,
                    "the engineer assembles the mask and the suit after their research");
            boolean rare = cm.costs().stream().anyMatch(c -> c.match().test(new ItemStack(ModItems.SHADOW_SILK)))
                    && cs.costs().stream().anyMatch(c -> c.match().test(new ItemStack(ModItems.TAMAHAGANE)));
            check(rare && cs.costs().size() >= 6, "the gear needs the rare materials");
            st.lab.done.add("ninja_mask");
            int built = st.lab.built;
            List<Container> stock = Storage.resolve(l, st.storagePositions());
            int before = Storage.count(stock, st0 -> st0.is(ModItems.NINJA_MASK));
            st.lab.queue.add("c:ninja_mask");
            Lab.finish(l, st, O, null);
            int after = Storage.count(Storage.resolve(l, st.storagePositions()), st0 -> st0.is(ModItems.NINJA_MASK));
            int dropped = 0;
            for (ItemEntity it : l.getEntitiesOfClass(ItemEntity.class, new AABB(O).inflate(3))) if (it.getItem().is(ModItems.NINJA_MASK)) { dropped++; it.discard(); }
            check(st.lab.built == built + 1 && (after > before || dropped > 0), "the engineer assembles a ninja mask");
            if (after > before) Storage.take(Storage.resolve(l, st.storagePositions()), st0 -> st0.is(ModItems.NINJA_MASK), after - before);
            for (String k : List.of("drafting", "fencing", "dual_wield", "parry", "samurai_blade")) st.lab.done.add(k);
            st.lab.queue.clear();
            st.lab.queue.addAll(List.of("t:ninja_suit", "c:ninja_mask"));
            Lab.open(player(s), st, O);
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof io.github.operagtx.hearthholm.client.screen.LabScreen ls) ls.select(LabTech.Tech.NINJA_SUIT);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_w9_lab");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));

        // ---- 6. a settler in the mask -------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos a = O.offset(-12, 0, -6);
            for (int x = -3; x <= 3; x++)
                for (int z = -2; z <= 7; z++) {
                    l.setBlock(a.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 3);
                    for (int y = 0; y < 4; y++) l.setBlock(a.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            player(s).getAbilities().flying = false;
            player(s).onUpdateAbilities();
            player(s).teleportTo(l, a.getX() + 2.5, a.getY(), a.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
            SettlerEntity g = adult(l, st, 45, a, Professions.GUARD);
            g.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.NINJA_MASK));
            Husk h = net.minecraft.world.entity.EntityTypes.HUSK.create(l, EntitySpawnReason.COMMAND);
            h.snapTo(a.getX() + 0.5, a.getY(), a.getZ() + 3.5, 180f, 0f);
            h.setYHeadRot(180f);
            h.setYBodyRot(180f);
            h.setNoAi(true);
            h.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
            h.setHealth(200);
            l.addFreshEntity(h);
            int steps = ShadowArts.steps;
            h.hurtServer(l, l.damageSources().mobAttack(g), 4f);
            log("W9 settler step: steps " + steps + " -> " + ShadowArts.steps + " settler z " + g.getZ() + " husk z " + h.getZ());
            check(ShadowArts.steps == steps + 1 && g.getZ() > h.getZ() + 0.4, "a settler in the mask steps behind its foe");
            h.discard();
            st.residents.removeIf(r -> r.uuid.equals(g.getUUID()));
            g.discard();
        });

        // ---- clean up -----------------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            for (String k : List.of(SamuraiWar.WAR, SamuraiWar.NEXT, SamuraiWar.DOJO_PLAN, SamuraiWar.DOJO_X, SamuraiWar.DOJO_Z,
                    SamuraiWar.DOJO_LIVE, SamuraiWar.DOJO_NEXT, SamuraiWar.DOJO_TRIES)) st.stats.remove(k);
            for (String k : List.of(SamuraiWar.TROPHY, "ninja_mask", "fencing", "dual_wield", "parry", "samurai_blade")) st.lab.done.remove(k);
            st.lab.queue.clear();
        });
        sp.getServer().runCommand("gamerule spawn_mobs true");

        log("W9 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
