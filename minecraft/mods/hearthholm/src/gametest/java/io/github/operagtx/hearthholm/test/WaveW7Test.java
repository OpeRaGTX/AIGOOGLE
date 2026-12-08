package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.combat.DualWield;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.item.samurai.SamuraiBlade;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W7: the samurai blade.
 * <ol>
 *   <li>a martial research after "Dual wielding"; the smith forges the blade only with it, and no crafting table can
 *   (there is no JSON recipe); the order shows the missing research;</li>
 *   <li>stats: a sword (dual-wieldable), faster than a diamond sword, tougher than one;</li>
 *   <li>the use key dashes 4 blocks forward and cuts every foe on the way (not the ones beside it), 15 s cooldown;
 *   a wall stops it; a blade in each hand dashes on its own cooldown;</li>
 *   <li>a settler with the blade dashes at its target;</li>
 *   <li>screenshots: the dash (first person) and the research tree with the new node.</li>
 * </ol>
 */
final class WaveW7Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW7Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W7 FAIL: " + m);
        }
    }

    private static Husk dummy(ServerLevel l, BlockPos at) {
        Husk h = net.minecraft.world.entity.EntityTypes.HUSK.create(l, EntitySpawnReason.COMMAND);
        h.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 180f, 0f);
        h.setPersistenceRequired();
        h.setNoAi(true);
        h.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        h.setHealth(200);
        l.addFreshEntity(h);
        return h;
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

    /** A flat stone floor with clear air above, x -2..2, z -1..8 around {@code a}. */
    private static void arena(ServerLevel l, BlockPos a) {
        for (int x = -2; x <= 2; x++)
            for (int z = -1; z <= 8; z++) {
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
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W7 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final Map<String, UUID> ids = new HashMap<>();
        final int[] ids0 = new int[2];
        final BlockPos arena = O.offset(-12, 0, -6);
        SamuraiBlade.reset();
        Item blade = ModItems.SAMURAI_BLADE;

        // ---- 1. research and the smith-only recipe ---------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            LabTech.Tech t = LabTech.Tech.SAMURAI_BLADE;
            check(t.branch == LabTech.Branch.MARTIAL && t.requires.equals(List.of("dual_wield")) && !t.costs().isEmpty(),
                    "the samurai blade is a priced martial research after dual wielding");
            check(Workshop.SMITHY.catalog().contains(blade), "the smithy can take orders for the blade");
            for (Workshop w : Workshop.values()) {
                check(Recipes.usable(l, blade, w, true).isEmpty(), "no recipe file makes the blade (" + w + ")");
            }
            st.lab.done.remove("samurai_blade");
            var shop = CraftPlanner.workshop(st, Workshop.SMITHY);
            if (shop == null) shop = CraftPlanner.workshop(st, Workshop.KITCHEN);   // any workshop record stands in for the evaluation
            log("W7 smithy=" + (CraftPlanner.workshop(st, Workshop.SMITHY) != null) + " shop=" + (shop != null));
            Map<Item, Integer> stock = new HashMap<>(Map.of(Items.IRON_INGOT, 64, Items.DIAMOND, 8, ModItems.STEEL_ROD, 8,
                    Items.LEATHER, 8, Items.OBSIDIAN, 4));
            Settlement.Order order = new Settlement.Order(blade, 1);
            CraftPlanner.Verdict v0 = CraftPlanner.evaluate(l, st, Workshop.SMITHY, order, stock, shop, true);
            log("W7 before research: " + v0.status().getString());
            check(v0.plan() == null && v0.status().getString().contains(net.minecraft.network.chat.Component.translatable("lab.hearthholm.tech.samurai_blade").getString()),
                    "before the research the order names the missing research: " + v0.status().getString());
            st.lab.done.add("dual_wield");
            st.lab.done.add("samurai_blade");
            check(Lab.has(st, LabTech.Tech.SAMURAI_BLADE), "the research is known");
            CraftPlanner.Verdict v1 = CraftPlanner.evaluate(l, st, Workshop.SMITHY, order, stock, shop, true);
            log("W7 after research: " + v1.status().getString() + " plan=" + (v1.plan() != null));
            check(v1.plan() != null && v1.plan().option().inputs().size() == SamuraiBlade.ingredients().size(), "after the research the smith forges it");
            stock.remove(Items.DIAMOND);
            CraftPlanner.Verdict v2 = CraftPlanner.evaluate(l, st, Workshop.SMITHY, order, stock, shop, true);
            check(v2.plan() == null, "no diamonds, no blade: " + v2.status().getString());
            CraftPlanner.Verdict v3 = CraftPlanner.evaluate(l, st, Workshop.CARPENTRY, order, stock, shop, true);
            check(v3.plan() == null, "the carpenter cannot make it");
        });

        // ---- 2. stats ----------------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            ItemStack b = new ItemStack(blade), d = new ItemStack(Items.DIAMOND_SWORD);
            check(b.is(ItemTags.SWORDS) && DualWield.isWeapon(b), "the blade is a sword and goes in either hand");
            check(b.getMaxDamage() > d.getMaxDamage(), "tougher than a diamond sword: " + b.getMaxDamage() + " vs " + d.getMaxDamage());
            float db = DualWield.attackDelay(p, b), dd = DualWield.attackDelay(p, d);
            log("W7 attack delay: blade " + db + " diamond " + dd);
            check(db < dd * 0.85f, "strikes faster than a diamond sword: " + db + " vs " + dd);
        });

        // ---- 3. the player's dash ----------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            arena(l, arena);
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);   // facing +Z
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(blade));
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(p.getMainHandItem()));
            ids.put("a", dummy(l, arena.offset(0, 0, 2)).getUUID());
            ids.put("b", dummy(l, arena.offset(0, 0, 3)).getUUID());
            ids.put("side", dummy(l, arena.offset(2, 0, 3)).getUUID());
        });
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            p.setYRot(0f);
            p.setXRot(0f);
            double z0 = p.getZ();
            InteractionResult r = p.getMainHandItem().use(l, p, InteractionHand.MAIN_HAND);
            double moved = p.getZ() - z0;
            float ha = ent(l, ids, "a") instanceof Husk h ? h.getHealth() : -1, hb = ent(l, ids, "b") instanceof Husk h ? h.getHealth() : -1;
            float hs = ent(l, ids, "side") instanceof Husk h ? h.getHealth() : -1;
            log("W7 dash: result=" + r + " moved=" + moved + " hp a=" + ha + " b=" + hb + " side=" + hs + " wear=" + p.getMainHandItem().getDamageValue());
            check(r instanceof InteractionResult.Success && moved > Balance.SAMURAI_DASH_BLOCKS - 0.3 && moved < Balance.SAMURAI_DASH_BLOCKS + 0.1,
                    "the dash moves 4 blocks forward: " + moved);
            float dmg = Balance.SAMURAI_DASH_DAMAGE_X10 / 10f;
            check(ha <= 200 - dmg * 0.85f && hb <= 200 - dmg * 0.85f,   // a husk's armour takes a little
                    "both foes on the way are cut: " + ha + ", " + hb);
            check(hs == 200f, "the foe beside the path is not cut: " + hs);
            check(p.getMainHandItem().getDamageValue() == 2, "each cut wears the blade once: " + p.getMainHandItem().getDamageValue());
            check(p.getCooldowns().isOnCooldown(p.getMainHandItem()), "the dash goes on cooldown");
            check(p.getMainHandItem().use(l, p, InteractionHand.MAIN_HAND) == InteractionResult.PASS, "no second dash while it recovers");
            check(SamuraiBlade.dashes == 1 && SamuraiBlade.cuts == 2, "counters: dashes " + SamuraiBlade.dashes + " cuts " + SamuraiBlade.cuts);
            discard(l, ids);
            // a wall two blocks ahead stops the dash
            p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(p.getMainHandItem()));
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
            for (int y = 0; y < 3; y++) l.setBlock(arena.offset(0, y, 2), Blocks.STONE.defaultBlockState(), 3);
            double z1 = p.getZ();
            p.getMainHandItem().use(l, p, InteractionHand.MAIN_HAND);
            check(p.getZ() - z1 < 1.3, "a wall stops the dash: " + (p.getZ() - z1));
            for (int y = 0; y < 3; y++) l.setBlock(arena.offset(0, y, 2), Blocks.AIR.defaultBlockState(), 3);
            // a blade in each hand: each dashes on its own
            p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(p.getMainHandItem()));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(blade));
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(blade));
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
            check(DualWield.allowed(p), "dual wielding is researched");
            p.getMainHandItem().use(l, p, InteractionHand.MAIN_HAND);
            check(!p.getCooldowns().isOnCooldown(p.getOffhandItem()), "the off-hand blade keeps its own dash");
            check(p.getOffhandItem().use(l, p, InteractionHand.OFF_HAND) instanceof InteractionResult.Success, "the off-hand blade dashes too");
        });

        // ---- 4. a settler dashes at its target ---------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            player(s).teleportTo(l, arena.getX() + 2.5, arena.getY(), arena.getZ() - 0.5, java.util.Set.of(), 0f, 0f, false);
            SettlerEntity g = adult(l, st, 44, arena, Professions.GUARD);
            g.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(blade));
            ids.put("guard", g.getUUID());
            ids.put("foe", dummy(l, arena.offset(0, 0, 4)).getUUID());
            g.setTarget((Husk) ent(l, ids, "foe"));
            ids0[0] = SamuraiBlade.settlerDashes;
            ids0[1] = SamuraiBlade.cuts;
        });
        ctx.waitTicks(3);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            if (!(ent(l, ids, "guard") instanceof SettlerEntity g) || !(ent(l, ids, "foe") instanceof Husk h)) {
                check(false, "guard and foe exist");
                return;
            }
            g.setTarget(h);
            double d0 = g.distanceTo(h);
            int before = ids0[0];
            if (SamuraiBlade.settlerDashes == before) SamuraiBlade.settlerTick(g, l);   // the military tick may have dashed already
            double d1 = g.distanceTo(h);
            log("W7 settler dash: ground=" + g.onGround() + " dist " + d0 + " -> " + d1 + " hp " + h.getHealth());
            check(SamuraiBlade.settlerDashes == before + 1 && d1 < 2.5, "the guard dashes at the foe: " + d0 + " -> " + d1);
            check(SamuraiBlade.cuts > ids0[1] && h.getHealth() < 200f, "the guard's dash cuts the foe: " + h.getHealth());
            SamuraiBlade.settlerTick(g, l);
            check(SamuraiBlade.settlerDashes == before + 1, "the guard's dash has a cooldown");
            discard(l, ids);
        });

        // ---- 5. screenshots: the dash and the research tree --------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            arena(l, arena);
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(blade));
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(blade));
            p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(p.getMainHandItem()));
            p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(p.getOffhandItem()));
            p.getCooldowns().removeCooldown(Hearthholm.id("samurai_dash_a"));   // the blades' own groups from section 3
            p.getCooldowns().removeCooldown(Hearthholm.id("samurai_dash_b"));
            ids.put("a", dummy(l, arena.offset(0, 0, 4)).getUUID());
            ids.put("b", dummy(l, arena.offset(1, 0, 7)).getUUID());
        });
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
        });
        ctx.getInput().lookAt(0f, 5f);
        ctx.waitTicks(30);
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(2);
        int dashes0 = SamuraiBlade.dashes;
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_w7_dash");
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> check(SamuraiBlade.dashes > dashes0, "the use key dashes in the real client (no parry swallows it)"));
        sp.getServer().runOnServer(s -> {
            discard(s.overworld(), ids);
            Settlement st = town(s);
            st.lab.done.add("drafting");
            st.lab.done.add("fencing");
            st.lab.done.remove("samurai_blade");
            st.lab.queue.clear();
            st.lab.queue.addAll(List.of("t:samurai_blade", "t:parry", "t:whirlwind", "t:special_bolts"));   // the two-column queue
            Lab.open(player(s), st, O);
        });
        ctx.runOnClient(mc -> mc.gui.toastManager().clear());
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_w7_lab");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            Settlement st = town(s);
            for (String t : List.of("fencing", "dual_wield", "samurai_blade")) st.lab.done.remove(t);
            st.lab.queue.clear();
        });

        log("W7 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
