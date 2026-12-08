package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.combat.ShadowArts;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.entity.samurai.NinjaEntity;
import io.github.operagtx.hearthholm.entity.samurai.SamuraiEntity;
import io.github.operagtx.hearthholm.entity.samurai.ShadowCloneEntity;
import io.github.operagtx.hearthholm.item.samurai.SamuraiBlade;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.SamuraiWar;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W8: the Samurai nation.
 * <ol>
 *   <li>the samurai blade research declares the war; the first raid is planned three days later;</li>
 *   <li>a samurai raid sends only samurai and ninjas (a small party, no chieftain); beating it gives the lab its trophy,
 *   plans the next samurai raid ten days later and gives the Ashborn their old date back;</li>
 *   <li>a samurai dashes at its foe;</li>
 *   <li>the ninja mask puts the wearer behind the foe, facing its back; the suit calls two shadow clones that leave
 *   the wearer alone and draw the foe; a ninja with a mask steps behind the player;</li>
 *   <li>loot: the worn gear and the rare materials drop (chances forced to 100 for the test);</li>
 *   <li>screenshot: a samurai, a masked ninja, a ninja in the suit and a shadow clone.</li>
 * </ol>
 */
final class WaveW8Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW8Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W8 FAIL: " + m);
        }
    }

    private static Husk dummy(ServerLevel l, BlockPos at, float yaw) {
        Husk h = net.minecraft.world.entity.EntityTypes.HUSK.create(l, EntitySpawnReason.COMMAND);
        h.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, 0f);
        h.setYHeadRot(yaw);
        h.setYBodyRot(yaw);
        h.setPersistenceRequired();
        h.setNoAi(true);
        h.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        h.setHealth(200);
        l.addFreshEntity(h);
        return h;
    }

    private static <T extends SamuraiEntity> T raider(ServerLevel l, EntityType<T> type, BlockPos at, float yaw) {
        T e = type.spawn(l, at, EntitySpawnReason.COMMAND);
        e.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, 0f);
        e.setYHeadRot(yaw);
        e.setYBodyRot(yaw);
        e.setPersistenceRequired();
        return e;
    }

    private static void arena(ServerLevel l, BlockPos a) {
        for (int x = -4; x <= 4; x++)
            for (int z = -2; z <= 8; z++) {
                l.setBlock(a.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 0; y < 4; y++) l.setBlock(a.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
            }
    }

    private static Entity ent(ServerLevel l, Map<String, UUID> ids, String key) {
        UUID u = ids.get(key);
        return u == null ? null : l.getEntity(u);
    }

    private static void discard(ServerLevel l, Map<String, UUID> ids) {
        for (UUID id : ids.values()) if (l.getEntity(id) != null) l.getEntity(id).discard();
        ids.clear();
        for (ShadowCloneEntity c : l.getEntitiesOfClass(ShadowCloneEntity.class, new AABB(O).inflate(64))) c.discard();
    }

    private static int dropped(ServerLevel l, BlockPos near, Item item) {
        int n = 0;
        for (ItemEntity it : l.getEntitiesOfClass(ItemEntity.class, new AABB(near).inflate(4))) if (it.getItem().is(item)) n += it.getItem().getCount();
        return n;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W8 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("gamerule spawn_mobs false");
        final Map<String, UUID> ids = new HashMap<>();
        final BlockPos arena = O.offset(-12, 0, -6);
        ShadowArts.reset();
        SamuraiBlade.reset();

        // ---- 1. the war is declared --------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (String k : List.of(SamuraiWar.WAR, SamuraiWar.NEXT, SamuraiWar.NATION, SamuraiWar.WON, SamuraiWar.LOST)) st.stats.remove(k);
            st.lab.done.remove(SamuraiWar.TROPHY);
            SamuraiWar.onResearch(l, st, LabTech.Tech.PARRY);
            check(!SamuraiWar.atWar(st), "other research does not anger the samurai");
            SamuraiWar.onResearch(l, st, LabTech.Tech.SAMURAI_BLADE);
            long day = SettlementService.day(l);
            check(SamuraiWar.atWar(st) && st.stats.get(SamuraiWar.NEXT) == day + Balance.SAMURAI_WAR_FIRST_DAYS,
                    "the blade research declares war, first raid in 3 days: " + st.stats.get(SamuraiWar.NEXT));
        });

        // ---- 2. a samurai raid, beaten -----------------------------------------------------------------------------------
        final long[] ashDay = new long[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (st.raid.phase != RaidState.NONE) Threats.cancelRaid(l, st);
            st.raid.nextDay = SettlementService.day(l) + 5;
            ashDay[0] = st.raid.nextDay;
            SamuraiWar.start(l, st, 1);
            check(SamuraiWar.samuraiRaid(st) && st.raid.phase == RaidState.WARNING && !st.raid.chieftain, "a samurai warning, no chieftain");
            Threats.startRaid(l, st);
            int samurai = 0, other = 0;
            for (UUID id : st.raid.raiders) {
                Entity e = l.getEntity(id);
                if (e instanceof SamuraiEntity) samurai++;
                else other++;
            }
            log("W8 raid: strength=" + st.raid.strength + " first wave samurai=" + samurai + " other=" + other);
            check(samurai > 0 && other == 0, "only samurai and ninjas come: " + samurai + "/" + other);
            check(st.raid.strength <= Balance.SAMURAI_RAID_MAX, "a small party: " + st.raid.strength);
        });
        for (int round = 0; round < 8; round++) {
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                for (UUID id : List.copyOf(st.raid.raiders))
                    if (l.getEntity(id) instanceof AshbornEntity a && a.isAlive()) a.hurtServer(l, l.damageSources().playerAttack(player(s)), 1000f);
            });
            ctx.waitTicks(25);
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            long day = SettlementService.day(l);
            log("W8 after raid: phase=" + st.raid.phase + " result=" + st.raid.lastResult + " killed=" + st.raid.killed
                    + " next samurai=" + st.stats.get(SamuraiWar.NEXT) + " ash=" + st.raid.nextDay);
            check(st.raid.phase == RaidState.NONE && st.raid.lastResult == RaidState.RESULT_WON, "the samurai raid is beaten");
            check(st.lab.done.contains(SamuraiWar.TROPHY) && st.stats.getOrDefault(SamuraiWar.WON, 0) == 1, "the lab gets the samurai trophy");
            check(st.stats.getOrDefault(SamuraiWar.NEXT, 0) == day + Balance.SAMURAI_RAID_DAYS, "the next samurai raid in 10 days");
            check(st.raid.nextDay == ashDay[0], "the Ashborn keep their own date: " + st.raid.nextDay + " vs " + ashDay[0]);
            check(!SamuraiWar.samuraiRaid(st), "the raid flag is cleared");
            for (ItemEntity it : l.getEntitiesOfClass(ItemEntity.class, new AABB(st.center).inflate(160))) it.discard();
        });

        // ---- 3. a samurai dashes at its foe ------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            arena(l, arena);
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 4.5, java.util.Set.of(), 180f, 0f, false);
            p.setHealth(p.getMaxHealth());
            SamuraiEntity sm = raider(l, ModEntities.SAMURAI, arena.offset(0, 0, 1), 0f);
            ids.put("sm", sm.getUUID());
            sm.setTarget(p);
            sm.readyDash();
            ids0[0] = SamuraiBlade.dashes;
        });
        ctx.waitTicks(20);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            log("W8 samurai dash: dashes " + ids0[0] + " -> " + SamuraiBlade.dashes + " player hp " + p.getHealth());
            check(SamuraiBlade.dashes > ids0[0], "the samurai dashes at the player");
            check(p.getHealth() < p.getMaxHealth(), "the dash cuts the player");
            p.setHealth(p.getMaxHealth());
            discard(l, ids);
        });

        // ---- 4. the ninja gear -------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            Husk h0 = dummy(l, arena.offset(0, 0, 4), 180f);   // faces -Z: its back is toward +Z
            Husk h = h0;
            ids.put("h", h.getUUID());
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 2.0, java.util.Set.of(), 0f, 0f, false);
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.NINJA_MASK));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
            ShadowArts.ready(p);
            p.attack(h);
            float yawErr = Math.abs(Mth.wrapDegrees(p.getYRot() - 180f));
            log("W8 mask: steps=" + ShadowArts.steps + " player z=" + p.getZ() + " husk z=" + h.getZ() + " yaw=" + p.getYRot() + " pitch=" + p.getXRot() + " hp " + h.getHealth());
            check(ShadowArts.steps == 1 && p.getZ() > h.getZ() + 0.5, "the mask puts the player behind the foe");
            check(yawErr < 5f && Math.abs(p.getXRot()) < 35f, "the player looks straight at the foe's back: yaw " + p.getYRot());
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 2.0, java.util.Set.of(), 0f, 0f, false);
            p.resetAttackStrengthTicker();
            h.discard();   // a fresh foe: no hurt-time shield from the last blow
            h = dummy(l, arena.offset(0, 0, 4), 180f);
            ids.put("h", h.getUUID());
            p.attack(h);
            check(ShadowArts.steps == 1 && p.getZ() < h.getZ(), "the mask has a cooldown");
            // the suit
            p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(ModItems.NINJA_SUIT));
            ShadowArts.ready(p);
            p.resetAttackStrengthTicker();
            h.discard();   // a fresh foe: no hurt-time shield from the last blow
            h = dummy(l, arena.offset(0, 0, 4), 180f);
            ids.put("h", h.getUUID());
            p.attack(h);
            final Husk hs = h;
            List<ShadowCloneEntity> clones = l.getEntitiesOfClass(ShadowCloneEntity.class, h.getBoundingBox().inflate(4));
            log("W8 suit: clones=" + clones.size() + " husk target=" + h.getTarget());
            check(ShadowArts.cloneCalls == 1 && clones.size() == 2, "the suit calls two clones: " + clones.size());
            check(!clones.isEmpty() && clones.stream().allMatch(c -> p.getUUID().equals(c.owner()) && !c.canAttack(p) && c.getTarget() == hs),
                    "the clones fight the foe and leave the player alone");
            check(h.getTarget() instanceof ShadowCloneEntity, "the foe turns on a clone");
            check(!clones.isEmpty() && clones.get(0).getMaxHealth() == Balance.SHADOW_CLONE_HEALTH, "a clone has 5 hearts");
            p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            discard(l, ids);
            // a masked ninja hits the player and steps behind
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 4.5, java.util.Set.of(), 0f, 0f, false);   // the player faces +Z
            NinjaEntity nj = raider(l, ModEntities.NINJA, arena.offset(0, 0, 6), 180f);
            nj.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.NINJA_MASK));
            nj.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            ids.put("nj", nj.getUUID());
            int before = ShadowArts.steps;
            nj.doHurtTarget(l, p);
            log("W8 ninja mask: player z=" + p.getZ() + " ninja z=" + nj.getZ());
            check(ShadowArts.steps == before + 1 && nj.getZ() < p.getZ(), "a masked ninja steps behind the player");
            p.setHealth(p.getMaxHealth());
            discard(l, ids);
        });

        // ---- 5. loot -------------------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            int g = Balance.NINJA_GEAR_DROP_PERCENT, t = Balance.TAMAHAGANE_DROP_PERCENT, k = Balance.SHADOW_SILK_DROP_PERCENT;
            Balance.NINJA_GEAR_DROP_PERCENT = 100;
            Balance.TAMAHAGANE_DROP_PERCENT = 100;
            Balance.SHADOW_SILK_DROP_PERCENT = 100;
            SamuraiEntity sm = raider(l, ModEntities.SAMURAI, arena.offset(-2, 0, 2), 0f);
            NinjaEntity nj = raider(l, ModEntities.NINJA, arena.offset(2, 0, 2), 0f);
            boolean mask = nj.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.NINJA_MASK), suit = nj.getItemBySlot(EquipmentSlot.CHEST).is(ModItems.NINJA_SUIT);
            check(mask != suit, "a ninja wears the mask or the suit");
            check(SamuraiBlade.isBlade(sm.getMainHandItem()) && SamuraiBlade.isBlade(nj.getMainHandItem()), "both carry samurai blades");
            Balance.NINJA_GEAR_DROP_PERCENT = g;
            Balance.TAMAHAGANE_DROP_PERCENT = t;
            Balance.SHADOW_SILK_DROP_PERCENT = k;
            Balance.TAMAHAGANE_DROP_PERCENT = 100;
            Balance.SHADOW_SILK_DROP_PERCENT = 100;
            sm.hurtServer(l, l.damageSources().playerAttack(p), 1000f);
            nj.hurtServer(l, l.damageSources().playerAttack(p), 1000f);
            Balance.TAMAHAGANE_DROP_PERCENT = t;
            Balance.SHADOW_SILK_DROP_PERCENT = k;
            int tama = dropped(l, arena.offset(-2, 0, 2), ModItems.TAMAHAGANE), silk = dropped(l, arena.offset(2, 0, 2), ModItems.SHADOW_SILK);
            int gear = dropped(l, arena.offset(2, 0, 2), ModItems.NINJA_MASK) + dropped(l, arena.offset(2, 0, 2), ModItems.NINJA_SUIT);
            int ash = dropped(l, arena.offset(-2, 0, 2), ModItems.ASH_SIGIL) + dropped(l, arena.offset(-2, 0, 2), net.minecraft.world.item.Items.CHARCOAL);
            log("W8 loot: tamahagane=" + tama + " silk=" + silk + " gear=" + gear + " ash=" + ash);
            check(tama >= 1 && silk >= 1, "the rare materials drop");
            check(gear == 1, "the ninja's worn gear drops (chance forced)");
            check(ash == 0, "no Ashborn loot from the samurai");
            for (ItemEntity it : l.getEntitiesOfClass(ItemEntity.class, new AABB(arena).inflate(12))) it.discard();
        });

        // ---- 6. screenshot ---------------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            arena(l, arena);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.SAMURAI_BLADE));
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() - 1.5, java.util.Set.of(), 0f, 8f, false);
            SamuraiEntity sm = raider(l, ModEntities.SAMURAI, arena.offset(-1, 0, 3), 180f);
            NinjaEntity a = raider(l, ModEntities.NINJA, arena.offset(1, 0, 3), 180f);
            a.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.NINJA_MASK));
            a.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            NinjaEntity b = raider(l, ModEntities.NINJA, arena.offset(-3, 0, 4), 160f);
            b.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            b.setItemSlot(EquipmentSlot.CHEST, new ItemStack(ModItems.NINJA_SUIT));
            ShadowCloneEntity c = ModEntities.SHADOW_CLONE.create(l, EntitySpawnReason.COMMAND);
            c.snapTo(arena.getX() + 3.5, arena.getY(), arena.getZ() + 4.5, 200f, 0f);
            c.setup(b, p);
            l.addFreshEntity(c);
            for (net.minecraft.world.entity.Mob m : List.<net.minecraft.world.entity.Mob>of(sm, a, b, c)) m.setNoAi(true);
            ids.put("sm", sm.getUUID());
            ids.put("a", a.getUUID());
            ids.put("b", b.getUUID());
            ids.put("c", c.getUUID());
        });
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.getInput().lookAt(0f, 8f);
        ctx.waitTicks(30);
        ctx.takeScreenshot("hh_w8_samurai");
        sp.getServer().runOnServer(s -> {
            discard(s.overworld(), ids);
            player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            Settlement st = town(s);
            for (String key : List.of(SamuraiWar.WAR, SamuraiWar.NEXT, SamuraiWar.WON)) st.stats.remove(key);
            st.lab.done.remove(SamuraiWar.TROPHY);
        });
        sp.getServer().runCommand("gamerule spawn_mobs true");

        log("W8 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }

    private static final int[] ids0 = new int[2];
}
