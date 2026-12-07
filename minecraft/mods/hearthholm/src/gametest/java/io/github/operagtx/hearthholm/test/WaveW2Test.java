package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.ClientDualWield;
import io.github.operagtx.hearthholm.combat.DualWield;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.jobs.CombatGear;
import io.github.operagtx.hearthholm.entity.ai.jobs.GuardJob;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.item.shard.ShardSettlerAbilities;
import io.github.operagtx.hearthholm.mixin.LivingEntityAccessor;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W2: dual wielding. The martial branch of the research tree (Fencing -> Dual wielding); before the research nothing
 * changes. After it: the player's off-hand blow (server call and a real left click through the client mixin) uses the
 * off-hand weapon with its own cooldown and keeps the main hand's charge; a dual-wielding guard strikes with both
 * blades; a guard takes a spare blade from the warehouse instead of the shield; two shard swords dash separately for
 * the player and for a settler.
 */
final class WaveW2Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW2Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W2 FAIL: " + m);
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

    /** A sturdy, still target: 200 health, no AI. */
    private static Husk dummy(ServerLevel l, BlockPos at, float yaw) {
        Husk h = net.minecraft.world.entity.EntityTypes.HUSK.create(l, EntitySpawnReason.COMMAND);
        h.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, 0f);
        h.setPersistenceRequired();
        h.setNoAi(true);
        h.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        h.setHealth(200);
        l.addFreshEntity(h);
        return h;
    }

    private static ItemStack enduring(net.minecraft.world.item.Item item) {
        return new ItemStack(item);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W2 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final UUID[] ids = new UUID[6];   // dummy, guard (blades), guard (fetch), guard (shard), dummy 2
        final BlockPos arena = O.offset(-12, 0, -6);
        final float[] hp = new float[4];

        // ---- 1. the tree: a martial branch with two nodes ---------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(LabTech.Tech.FENCING.requires.equals(List.of("drafting")), "Fencing needs Drafting");
            check(LabTech.Tech.DUAL_WIELD.requires.equals(List.of("fencing")), "Dual wielding needs Fencing");
            check(LabTech.Tech.FENCING.branch == LabTech.Branch.MARTIAL && LabTech.Tech.DUAL_WIELD.branch == LabTech.Branch.MARTIAL,
                    "both nodes sit in the martial branch");
            check(!LabTech.Tech.DUAL_WIELD.costs().isEmpty(), "Dual wielding has a price");
            st.lab.done.remove("fencing");
            st.lab.done.remove("dual_wield");
            check(!DualWield.allowed(player(s)), "no dual wielding before the research");
        });

        // ---- 2. before the research the off hand does nothing -----------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            l.setBlock(arena.below(), Blocks.STONE.defaultBlockState(), 3);
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 0.5, java.util.Set.of(), 0f, 10f, false);
            p.setItemInHand(InteractionHand.MAIN_HAND, enduring(Items.IRON_SWORD));
            p.setItemInHand(InteractionHand.OFF_HAND, enduring(Items.DIAMOND_SWORD));
            Husk h = dummy(l, arena.offset(0, 0, 2), 180f);
            ids[0] = h.getUUID();
            DualWield.handleOffhandAttack(p, h.getId());
            check(h.getHealth() == 200f && p.getOffhandItem().getDamageValue() == 0, "without the research the off hand cannot strike");
        });

        // ---- 3. the research: the flag reaches the client -----------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            st.lab.done.add("drafting");
            st.lab.done.add("fencing");
            st.lab.done.add("dual_wield");
            check(DualWield.allowed(player(s)), "the research allows dual wielding to the town's player");
        });
        ctx.waitTicks(45);
        final boolean[] synced = new boolean[1];
        ctx.runOnClient(mc -> synced[0] = ClientDualWield.allowed());
        check(synced[0], "the client learns about the research");

        // ---- 4. the server-side off-hand blow ---------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            if (!(l.getEntity(ids[0]) instanceof Husk h)) { check(false, "the dummy is there"); return; }
            LivingEntityAccessor acc = (LivingEntityAccessor) p;
            acc.hearthholm$setAttackStrengthTicker(100);
            p.attack(h);
            hp[0] = h.getHealth();
            check(hp[0] < 200f, "the main-hand blow lands: " + hp[0]);
            acc.hearthholm$setAttackStrengthTicker(2);   // the main hand is recharging
            DualWield.handleOffhandAttack(p, h.getId());
            hp[1] = h.getHealth();
            log("W2 player blows: main -> " + hp[0] + ", off -> " + hp[1]);
            check(hp[1] < hp[0] - 4f, "the off-hand blow right after the main one deals full damage: " + hp[0] + " -> " + hp[1]);
            check(acc.hearthholm$attackStrengthTicker() == 2, "the main hand keeps its own charge");
            check(p.getMainHandItem().is(Items.IRON_SWORD) && p.getOffhandItem().is(Items.DIAMOND_SWORD), "the hands are back in place");
            check(p.getOffhandItem().getDamageValue() > 0, "the off-hand blade wears from its blow");
            check(p.getAttributeValue(Attributes.ATTACK_DAMAGE) < 7.5, "the main hand's damage is the iron sword's again: " + p.getAttributeValue(Attributes.ATTACK_DAMAGE));
            DualWield.handleOffhandAttack(p, h.getId());
            check(h.getHealth() == hp[1], "the off hand has its own cooldown (no blow 0 ticks later)");
        });

        // ---- 5. a real left click: the second click while the main hand recharges strikes with the off hand ---------------
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.getOffhandItem().setDamageValue(0);
            p.getMainHandItem().setDamageValue(0);
            if (s.overworld().getEntity(ids[0]) instanceof Husk h) {
                h.setHealth(200);
                p.teleportTo(s.overworld(), h.getX(), h.getY(), h.getZ() - 2.6, java.util.Set.of(), 0f, 8f, false);
            }
        });
        ctx.runOnClient(mc -> {
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
        });
        ctx.getInput().lookAt(0f, 8f);
        ctx.waitTicks(40);
        ctx.getInput().pressKey(o -> o.keyAttack);
        ctx.waitTicks(3);
        ctx.getInput().pressKey(o -> o.keyAttack);
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_w2_offhand");
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            float h = s.overworld().getEntity(ids[0]) instanceof Husk x ? x.getHealth() : -1;
            log("W2 clicks: husk=" + h + " main dmg=" + p.getMainHandItem().getDamageValue() + " off dmg=" + p.getOffhandItem().getDamageValue());
            check(p.getMainHandItem().getDamageValue() > 0, "the first click strikes with the main hand");
            check(p.getOffhandItem().getDamageValue() > 0, "the second click (main hand recharging) strikes with the off hand");
            check(h > 0 && h < 200f - 9f, "both clicks deal real damage: " + h);
        });

        // ---- 6. a dual-wielding guard strikes with both blades -----------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            if (l.getEntity(ids[0]) instanceof Husk old) old.discard();
            Husk h = dummy(l, arena.offset(0, 0, 3), 180f);
            ids[0] = h.getUUID();
            SettlerEntity g = adult(l, st, 47, arena.offset(0, 0, 1), Professions.GUARD);
            g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            g.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.IRON_AXE));
            g.setTarget(h);
            ids[1] = g.getUUID();
            p.teleportTo(l, arena.getX() + 4.3, arena.getY() + 0.2, arena.getZ() + 2.6, java.util.Set.of(), 90f, 8f, false);
        });
        final boolean[] shot = new boolean[1];
        for (int t = 0; t < 10; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                if (s.overworld().getEntity(ids[1]) instanceof SettlerEntity g && s.overworld().getEntity(ids[0]) instanceof Husk h) {
                    if (g.getTarget() != h) g.setTarget(h);
                    h.setHealth(200);
                }
            });
            if (t == 5) ctx.runOnClient(mc -> {
                mc.gui.hud.getChat().clearMessages(true);
                mc.gui.hud.clearTitles();
            });
            if (t == 6 && !shot[0]) {
                ctx.takeScreenshot("hh_w2_guard");
                shot[0] = true;
            }
        }
        sp.getServer().runOnServer(s -> {
            if (!(s.overworld().getEntity(ids[1]) instanceof SettlerEntity g)) { check(false, "the guard is there"); return; }
            int main = g.getMainHandItem().getDamageValue(), off = g.getOffhandItem().getDamageValue();
            log("W2 guard blows (wear): main=" + main + " off=" + off + " status=" + g.status().getString());
            check(main > 0, "the guard strikes with the main-hand sword");
            check(off > 0, "the guard strikes with the off-hand axe too");
            check(g.getOffhandItem().is(Items.IRON_AXE) && g.getMainHandItem().is(Items.IRON_SWORD), "the guard's blades stay in their hands");
            g.setTarget(null);
        });

        // ---- 7. a guard trades the shield for a spare blade from the warehouse -------------------------------------------
        final boolean[] traded = new boolean[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos chestPos = O.offset(12, 0, 5);
            l.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            if (l.getBlockEntity(chestPos) instanceof Container c) {
                for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, ItemStack.EMPTY);
                c.setItem(0, new ItemStack(Items.STONE_SWORD));
                c.setItem(1, new ItemStack(Items.DIAMOND_SWORD));
            }
            st.rescan(l);
            check(st.storagePositions().contains(chestPos), "the test chest belongs to the warehouse");
            SettlerEntity g = adult(l, st, 61, O.offset(12, 0, 6), Professions.GUARD);
            g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));   // no main-hand upgrade trip first
            g.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            g.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));   // no armour trip first
            g.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
            g.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
            g.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
            ids[2] = g.getUUID();
            CombatGear.resetCooldown(g);
            var task = new GuardJob(g).next(g);
            check(task instanceof ContainerTrip, "a guard with a shield plans a trip for a spare blade: " + task);
            // what the trip does at the chest (walking there is the ordinary chest trip)
            g.setNoAi(true);
            if (l.getBlockEntity(chestPos) instanceof Container c) CombatGear.takeSecondBlade(g, c);
            traded[0] = g.getOffhandItem().is(Items.DIAMOND_SWORD);
        });
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            SettlerEntity g = l.getEntity(ids[2]) instanceof SettlerEntity x ? x : null;
            log("W2 fetch guard: off=" + (g == null ? "-" : g.getOffhandItem()) + " status=" + (g == null ? "-" : g.status().getString()));
            check(traded[0], "the guard takes the best spare blade (diamond) into the off hand");
            boolean shieldBack = l.getBlockEntity(O.offset(12, 0, 5)) instanceof Container c
                    && io.github.operagtx.hearthholm.settlement.Storage.count(List.of(c), st -> st.is(Items.SHIELD)) == 1;
            check(shieldBack, "the shield goes back to the warehouse chest");
            if (g != null) g.discard();
            l.setBlock(O.offset(12, 0, 5), Blocks.AIR.defaultBlockState(), 3);
        });

        // ---- 8. two shard swords: separate dashes for the player and for a settler -------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() - 4.5, java.util.Set.of(), 0f, 0f, false);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.SHARD_SWORD));
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ModItems.SHARD_SWORD));
            st.lab.done.remove("dual_wield");
            InteractionResult before = p.getOffhandItem().use(l, p, InteractionHand.OFF_HAND);
            check(before == InteractionResult.PASS, "without the research the off-hand shard sword does not dash: " + before);
            st.lab.done.add("dual_wield");
            InteractionResult a = p.getMainHandItem().use(l, p, InteractionHand.MAIN_HAND);
            InteractionResult b = p.getOffhandItem().use(l, p, InteractionHand.OFF_HAND);
            var ga = p.getMainHandItem().get(DataComponents.USE_COOLDOWN);
            var gb = p.getOffhandItem().get(DataComponents.USE_COOLDOWN);
            log("W2 shard dashes: main=" + a + " off=" + b + " groups=" + ga + " / " + gb);
            check(a != InteractionResult.PASS && b != InteractionResult.PASS, "both shard swords dash, one after the other");
            check(p.getCooldowns().isOnCooldown(p.getMainHandItem()) && p.getCooldowns().isOnCooldown(p.getOffhandItem()), "each sword has its dash on cooldown");
            check(ga != null && gb != null && !ga.cooldownGroup().equals(gb.cooldownGroup()), "the two swords have separate cooldown groups");
            if (ga != null) ga.cooldownGroup().ifPresent(id -> p.getCooldowns().removeCooldown(id));
            if (gb != null) gb.cooldownGroup().ifPresent(id -> p.getCooldowns().removeCooldown(id));
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);

            SettlerEntity g = adult(l, st, 33, arena.offset(-6, 0, -1), Professions.GUARD);
            g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.SHARD_SWORD));
            g.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(ModItems.SHARD_SWORD));
            ids[3] = g.getUUID();
            Husk h = dummy(l, arena.offset(-6, 0, 5), 180f);
            ids[4] = h.getUUID();
        });
        ctx.waitTicks(20);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            if (!(l.getEntity(ids[3]) instanceof SettlerEntity g) || !(l.getEntity(ids[4]) instanceof Husk h)) { check(false, "the shard guard is there"); return; }
            g.snapTo(h.getX(), h.getY(), h.getZ() - 6.0, 0f, 0f);
            g.setOnGround(true);
            g.setTarget(h);
            ShardSettlerAbilities.reset();   // the guard may already have dashed at the dummy by itself
            ShardSettlerAbilities.tick(g, l);
            boolean first = ShardSettlerAbilities.isDashOnCooldown(g) && !ShardSettlerAbilities.isOffDashOnCooldown(g);
            g.snapTo(h.getX(), h.getY(), h.getZ() - 6.0, 0f, 0f);
            g.setOnGround(true);
            ShardSettlerAbilities.tick(g, l);
            log("W2 settler dashes: main=" + ShardSettlerAbilities.isDashOnCooldown(g) + " off=" + ShardSettlerAbilities.isOffDashOnCooldown(g));
            check(first, "the settler's first dash uses the main-hand sword");
            check(ShardSettlerAbilities.isOffDashOnCooldown(g), "the settler's second shard sword dashes on its own cooldown");
        });

        // ---- 9. the research table shows the new branch ------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            for (int i = 0; i <= 4; i++) if (ids[i] != null && l.getEntity(ids[i]) != null) l.getEntity(ids[i]).discard();
            Settlement st = town(s);
            st.lab.done.remove("dual_wield");
            Lab.open(player(s), st, O);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_w2_lab");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            st.lab.done.remove("fencing");
        });

        log("W2 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
