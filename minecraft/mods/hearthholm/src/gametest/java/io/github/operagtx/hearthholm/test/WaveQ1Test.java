package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.golem.FlowerGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.GiantGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.GolemKind;
import io.github.operagtx.hearthholm.entity.golem.Golems;
import io.github.operagtx.hearthholm.entity.golem.PetGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.RiftGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.WoodGolemEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Q1: the player's pet stone golem and the four town golems - hearts and recipes, orders, the pet's bag and loyalty,
 * the flower golem's flowers, fear and night shelter, the giant's archer, the rift golem's spirits and distance, the
 * wooden golem's monster throw and the hurl of its rider (60+ blocks at level 5, no fall damage), crumbling and repair,
 * levels, the golem screen.
 */
final class WaveQ1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveQ1Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("Q1 FAIL: " + m);
        } else log("Q1 ok: " + m);
    }

    private static Husk husk(ServerLevel l, BlockPos at, boolean ai) {
        Husk h = net.minecraft.world.entity.EntityTypes.HUSK.create(l, EntitySpawnReason.COMMAND);
        h.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        h.setPersistenceRequired();
        if (!ai) h.setNoAi(true);
        l.addFreshEntity(h);
        return h;
    }

    private static void diag(ServerLevel l, String tag, TownGolemEntity t) {
        if (t == null) { log("Q1 diag " + tag + ": null"); return; }
        BlockPos b = t.blockPosition();
        log("Q1 diag " + tag + ": pos=" + b + " at=" + l.getBlockState(b) + " below=" + l.getBlockState(b.below()) + " mode=" + t.mode()
                + " dormant=" + t.isDormant() + " immobile=" + t.isImmobile() + " asleep=" + io.github.operagtx.hearthholm.settlement.Dormancy.asleep(t.townId())
                + " retreat=" + t.isRetreating() + " hp=" + t.getHealth() + "/" + t.getMaxHealth() + " noAi=" + t.isNoAi() + " navDone=" + t.getNavigation().isDone()
                + " dark=" + l.isDarkOutside() + " shelter=" + t.shelter());
    }

    @SuppressWarnings("unchecked")
    private static <T extends Entity> T get(ServerLevel l, UUID id, Class<T> c) {
        Entity e = id == null ? null : l.getEntity(id);
        return c.isInstance(e) ? (T) e : null;
    }

    private static BlockPos ground(ServerLevel l, int x, int z) {
        return new BlockPos(x, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private static void clearFoes(ServerLevel l) {
        for (Husk h : l.getEntitiesOfClass(Husk.class, new AABB(O).inflate(80))) h.discard();
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("Q1 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("gamerule doMobSpawning false");
        sp.getServer().runCommand("difficulty normal");
        final UUID[] g = new UUID[5];   // pet, flower, giant, rift, wood
        final BlockPos base = O.offset(16, 0, 16);

        // ---- 1. hearts and recipes -----------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            p.teleportTo(base.getX() + 0.5, base.getY() + 1, base.getZ() - 3.5);
            for (String r : new String[]{"flower_golem_heart", "giant_golem_heart", "rift_golem_heart", "wood_golem_heart", "golem_heart"}) {
                check(s.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, Hearthholm.id(r))).isPresent(), "recipe " + r + " is loaded");
            }
            GolemKind[] kinds = GolemKind.values();
            for (int i = 0; i < kinds.length; i++) {
                ItemStack heart = new ItemStack(kinds[i] == GolemKind.PET ? ModItems.GOLEM_HEART : kinds[i] == GolemKind.FLOWER ? ModItems.FLOWER_GOLEM_HEART
                        : kinds[i] == GolemKind.GIANT ? ModItems.GIANT_GOLEM_HEART : kinds[i] == GolemKind.RIFT ? ModItems.RIFT_GOLEM_HEART : ModItems.WOOD_GOLEM_HEART, 2);
                TownGolemEntity t = Golems.raise(p, kinds[i], base.offset(-6 + i * 3, 0, 0), heart);
                check(t != null && heart.getCount() == 1, kinds[i].id + " golem rises from its heart (heart spent)");
                if (t != null) g[i] = t.getUUID();
            }
            Settlement st = town(s);
            for (int i = 1; i < 5; i++) {
                TownGolemEntity t = get(l, g[i], TownGolemEntity.class);
                check(t != null && st.id.equals(t.townId()), kinds[i].id + " golem belongs to the town");
            }
            PetGolemEntity pet = get(l, g[0], PetGolemEntity.class);
            check(pet != null && p.getUUID().equals(pet.ownerPlayer()) && pet.mode() == TownGolemEntity.FOLLOW, "the pet belongs to its maker and follows him");
            ItemStack outside = new ItemStack(ModItems.FLOWER_GOLEM_HEART);
            check(Golems.raise(p, GolemKind.FLOWER, ground(l, O.getX() + 600, O.getZ() + 600), outside) == null && outside.getCount() == 1,
                    "a town golem heart does nothing outside the town");
            log("Q1 characters: " + java.util.Arrays.stream(g).map(id -> {
                TownGolemEntity t = get(l, id, TownGolemEntity.class);
                return t == null ? "-" : t.kind().id + "=" + t.character().id + "/" + t.getName().getString();
            }).toList());
        });
        ctx.waitTicks(20);

        // ---- 2. the pet: follows, carries, fights for its master ------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            PetGolemEntity pet = get(l, g[0], PetGolemEntity.class);
            if (pet == null) return;
            ItemStack left = pet.accept(new ItemStack(Items.COBBLESTONE, 64 * 10));
            check(left.isEmpty() && pet.usedSlots() == 10 && pet.load() >= 2, "the pet's bag takes the master's things (load " + pet.load() + ")");
            for (int i = 1; i < 5; i++) {   // the town golems stay put (and out of the fights) for now
                TownGolemEntity t = get(l, g[i], TownGolemEntity.class);
                if (t != null) { t.order(TownGolemEntity.STAY, null); if (i > 1) t.setNoAi(true); }
            }
            player(s).teleportTo(base.getX() + 12.5, base.getY() + 1, base.getZ() + 6.5);
        });
        final double[] petDist = {99};
        for (int t = 0; t < 20 && petDist[0] > 5; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                PetGolemEntity pet = get(s.overworld(), g[0], PetGolemEntity.class);
                if (pet != null) petDist[0] = pet.distanceTo(player(s));
            });
        }
        check(petDist[0] <= 5, "the pet follows its master (" + String.format("%.1f", petDist[0]) + " blocks)");
        final UUID[] foe = new UUID[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            foe[0] = husk(l, p.blockPosition().offset(4, 0, 2), true).getUUID();
        });
        final boolean[] petWon = {false};
        for (int t = 0; t < 30 && !petWon[0]; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                Husk h = get(s.overworld(), foe[0], Husk.class);
                PetGolemEntity pet = get(s.overworld(), g[0], PetGolemEntity.class);
                petWon[0] = (h == null || !h.isAlive()) && pet != null && pet.xp() > 0;
            });
        }
        check(petWon[0], "the pet kills a monster near its master and gains experience");

        // ---- 3. the flower golem -------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            clearFoes(l);
            PetGolemEntity pet = get(l, g[0], PetGolemEntity.class);   // the pet waits aside: the flower golem's monster is not for it
            if (pet != null) { pet.teleportTo(base.getX() + 30.5, base.getY() + 1, base.getZ() + 30.5); pet.order(TownGolemEntity.STAY, null); }
            FlowerGolemEntity f = get(l, g[1], FlowerGolemEntity.class);
            if (f == null) return;
            f.order(TownGolemEntity.PATROL, null);
            for (int dx = -8; dx <= 8; dx++)   // a patch of bare grass around it, nothing growing
                for (int dz = -8; dz <= 8; dz++) {
                    BlockPos q = f.blockPosition().offset(dx, 0, dz);
                    if (!l.getBlockState(q).isAir() && l.getBlockState(q).canBeReplaced()) l.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
                    if (l.getBlockState(q).isAir() && l.getBlockState(q.below()).isSolidRender()) l.setBlock(q.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                }
            BlockPos spot = f.blockPosition().offset(2, 0, 2);
            for (BlockPos q : BlockPos.betweenClosed(f.blockPosition().offset(-3, 0, -3), f.blockPosition().offset(3, 0, 3))) {
                if (q.distManhattan(f.blockPosition()) >= 2 && l.getBlockState(q).isAir() && l.getBlockState(q.below()).is(Blocks.GRASS_BLOCK)) { spot = q.immutable(); break; }
            }
            boolean planted = f.plantAt(l, spot) && l.getBlockState(spot).is(net.minecraft.tags.BlockTags.FLOWERS);
            if (!planted) log("Q1 diag spot " + spot + " at=" + l.getBlockState(spot) + " below=" + l.getBlockState(spot.below()));
            diag(l, "flower", f);
            check(planted, "the flower golem grows a flower on bare grass");
        });
        final int[] flowers = {0};
        for (int t = 0; t < 70 && flowers[0] < 2; t++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> flowers[0] = town(s).stats.getOrDefault("golem_flowers", 0));
        }
        check(flowers[0] >= 2, "the flower golem plants flowers by itself while patrolling (" + flowers[0] + ")");
        final double[] fleeFrom = new double[2];
        final Vec3[] fleeAt = new Vec3[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            FlowerGolemEntity f = get(l, g[1], FlowerGolemEntity.class);
            if (f == null) return;
            Husk h = husk(l, f.blockPosition().offset(3, 0, 0), false);
            h.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);   // the town guards must not end this lesson early
            h.setHealth(1000f);
            foe[0] = h.getUUID();
            fleeAt[0] = h.position();
            fleeFrom[0] = f.distanceTo(h);
        });
        ctx.waitTicks(80);
        sp.getServer().runOnServer(s -> {
            FlowerGolemEntity f = get(s.overworld(), g[1], FlowerGolemEntity.class);
            Husk h = get(s.overworld(), foe[0], Husk.class);
            fleeFrom[1] = f != null ? Math.sqrt(f.distanceToSqr(fleeAt[0])) : 0;
            diag(s.overworld(), "flower-flee", f);
            if (h != null) h.discard();
        });
        check(fleeFrom[1] > fleeFrom[0] + 3, String.format("the flower golem runs from a monster (%.1f -> %.1f)", fleeFrom[0], fleeFrom[1]));
        sp.getServer().runCommand("time set 14000");
        final double[] shelterDist = {99};
        final boolean[] hiding = {false};
        for (int t = 0; t < 40 && shelterDist[0] > 2.5; t++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                FlowerGolemEntity f = get(s.overworld(), g[1], FlowerGolemEntity.class);
                if (f == null || f.shelter() == null) return;
                hiding[0] |= f.isRetreating();
                shelterDist[0] = Math.sqrt(f.shelter().distSqr(f.blockPosition()));
            });
        }
        check(hiding[0] && shelterDist[0] <= 2.5, String.format("at night the flower golem hides in a house (%.1f blocks from it)", shelterDist[0]));
        sp.getServer().runCommand("time set 1000");

        // ---- 4. the giant: its archer shoots its own arrows ------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            for (int i = 2; i < 5; i++) {
                TownGolemEntity t = get(s.overworld(), g[i], TownGolemEntity.class);
                if (t != null) t.setNoAi(false);
            }
        });
        final int[] arrowsInTown = new int[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            arrowsInTown[0] = stock(s, Items.ARROW);
            GiantGolemEntity gi = get(l, g[2], GiantGolemEntity.class);
            if (gi == null) return;
            gi.order(TownGolemEntity.STAY, null);
            foe[0] = husk(l, gi.blockPosition().offset(0, 0, 11), false).getUUID();
        });
        final boolean[] shot = {false};
        final int[] pickable = {0};
        for (int t = 0; t < 30 && !shot[0]; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                GiantGolemEntity gi = get(l, g[2], GiantGolemEntity.class);
                Husk h = get(l, foe[0], Husk.class);
                for (AbstractArrow a : l.getEntitiesOfClass(AbstractArrow.class, new AABB(O).inflate(80))) if (a.pickup == AbstractArrow.Pickup.ALLOWED) pickable[0]++;
                shot[0] = gi != null && gi.arrowsShot() > 0 && (h == null || h.getHealth() < h.getMaxHealth());
            });
        }
        check(shot[0], "the giant's little archer shoots and hits a monster");
        sp.getServer().runOnServer(s -> check(stock(s, Items.ARROW) == arrowsInTown[0] && pickable[0] == 0,
                "the archer's arrows are its own (warehouse arrows " + arrowsInTown[0] + " -> " + stock(s, Items.ARROW) + ", pickable " + pickable[0] + ")"));
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            clearFoes(l);
            GiantGolemEntity gi = get(l, g[2], GiantGolemEntity.class);
            if (gi == null) return;
            gi.order(TownGolemEntity.PATROL, null);
            gi.setHealth(gi.getMaxHealth() * 0.2f);
        });
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            GiantGolemEntity gi = get(s.overworld(), g[2], GiantGolemEntity.class);
            diag(s.overworld(), "giant-retreat", gi);
            check(gi != null && gi.isRetreating(), "the giant retreats to a house at low health");
            if (gi != null) { gi.setHealth(gi.getMaxHealth()); gi.order(TownGolemEntity.STAY, null); }
        });
        ctx.waitTicks(30);
        sp.getServer().runOnServer(s -> {
            GiantGolemEntity gi = get(s.overworld(), g[2], GiantGolemEntity.class);
            check(gi != null && !gi.isRetreating(), "mended, the giant goes back to work");
        });

        // ---- 5. the rift golem: two shard spirits, distance -----------------------------------------------------------
        final int[] maxSpirits = {0};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            RiftGolemEntity r = get(l, g[3], RiftGolemEntity.class);
            if (r == null) return;
            r.order(TownGolemEntity.PATROL, null);
            GiantGolemEntity gi = get(l, g[2], GiantGolemEntity.class);   // keep the others out of this fight
            if (gi != null) { gi.teleportTo(base.getX() - 30.5, base.getY() + 1, base.getZ() + 30.5); gi.order(TownGolemEntity.STAY, null); }
            PetGolemEntity pet = get(l, g[0], PetGolemEntity.class);
            if (pet != null) { pet.teleportTo(base.getX() + 30.5, base.getY() + 1, base.getZ() + 30.5); pet.order(TownGolemEntity.STAY, null); }
            WoodGolemEntity wo = get(l, g[4], WoodGolemEntity.class);
            if (wo != null) { wo.teleportTo(base.getX() + 30.5, base.getY() + 1, base.getZ() - 30.5); wo.order(TownGolemEntity.STAY, null); }
            diag(l, "rift", r);
            Husk h = husk(l, r.blockPosition().offset(4, 0, 0), true);
            h.setTarget(r);
            foe[0] = h.getUUID();
        });
        final double[] riftDist = {0};
        final boolean[] riftWon = {false};
        for (int t = 0; t < 40 && !riftWon[0]; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                RiftGolemEntity r = get(l, g[3], RiftGolemEntity.class);
                Husk h = get(l, foe[0], Husk.class);
                if (r == null) return;
                maxSpirits[0] = Math.max(maxSpirits[0], r.spirits(l).size());
                if (h != null && h.isAlive()) riftDist[0] = Math.max(riftDist[0], r.distanceTo(h));
                riftWon[0] = h == null || !h.isAlive();
            });
        }
        check(maxSpirits[0] == 2, "the rift golem summons two shard spirits at a time (max seen " + maxSpirits[0] + ")");
        check(riftWon[0], "the shard spirits kill the monster");
        check(riftDist[0] >= 6, String.format("the rift golem keeps its distance (up to %.1f blocks)", riftDist[0]));
        final int[] spiritsLeft = {9};
        for (int t = 0; t < 40 && spiritsLeft[0] > 0; t++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                RiftGolemEntity r = get(s.overworld(), g[3], RiftGolemEntity.class);
                spiritsLeft[0] = r == null ? 0 : r.spirits(s.overworld()).size();
            });
        }
        check(spiritsLeft[0] == 0, "the spirits fade after their strikes");

        // ---- 6. the wooden golem: grabs and hurls a monster ------------------------------------------------------------
        final Vec3[] huskFrom = new Vec3[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            clearFoes(l);
            WoodGolemEntity w = get(l, g[4], WoodGolemEntity.class);
            if (w == null) return;
            w.forceLevel(3);
            Husk h = husk(l, w.blockPosition().offset(2, 0, 0), true);
            h.setTarget(w);
            foe[0] = h.getUUID();
            huskFrom[0] = h.position();
        });
        final double[] flung = {0};
        for (int t = 0; t < 40 && flung[0] < 8; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                WoodGolemEntity w = get(l, g[4], WoodGolemEntity.class);
                Husk h = get(l, foe[0], Husk.class);
                if (w == null || w.thrownTotal() == 0) return;
                if (h == null) { flung[0] = 99; return; }
                flung[0] = Math.max(flung[0], Math.max(h.position().subtract(huskFrom[0]).horizontalDistance(), h.getY() - huskFrom[0].y));
            });
        }
        check(flung[0] >= 8, String.format("the wooden golem grabs a monster and hurls it (%.1f blocks)", flung[0]));

        // ---- 7. ride the wooden golem and get hurled 60+ blocks, landing softly -----------------------------------------
        final Vec3[] from = new Vec3[1];
        final float[] hp0 = new float[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            clearFoes(l);
            WoodGolemEntity w = get(l, g[4], WoodGolemEntity.class);
            ServerPlayer p = player(s);
            if (w == null) return;
            w.forceLevel(5);
            w.order(TownGolemEntity.STAY, null);
            p.teleportTo(w.getX() + 1, w.getY(), w.getZ());
            w.mount(p);
            check(p.getVehicle() == w, "the player rides the wooden golem");
        });
        sp.getServer().runCommand("gamemode survival @a");
        ctx.waitTicks(20);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            WoodGolemEntity w = get(l, g[4], WoodGolemEntity.class);
            ServerPlayer p = player(s);
            if (w == null) return;
            p.setYRot(45f);
            p.setXRot(-30f);
            from[0] = p.position();
            hp0[0] = p.getHealth();
            check(p.getControlledVehicle() == w && w.canJump(), "the rider controls the golem (jump bar)");
            w.handleStartJump(100);
            log("Q1 hurl planned " + Golems.lastHurl);
        });
        final double[] flew = {0};
        final boolean[] landed = {false};
        for (int t = 0; t < 30 && !landed[0]; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                ServerPlayer p = player(s);
                flew[0] = Math.max(flew[0], p.position().subtract(from[0]).horizontalDistance());
                landed[0] = !Golems.isHurled(p) && p.onGround() && flew[0] > 3;
            });
        }
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            log(String.format("Q1 hurl: flew %.1f blocks, health %.1f -> %.1f", flew[0], hp0[0], p.getHealth()));
            check(flew[0] >= 55, String.format("a level-5 wooden golem hurls its rider far (%.1f blocks)", flew[0]));
            check(landed[0] && p.getHealth() >= hp0[0] - 0.01f, "the hurled rider lands without fall damage");
        });
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            WoodGolemEntity w = get(l, g[4], WoodGolemEntity.class);
            if (w == null) return;
            check(w.mode() == TownGolemEntity.STAY, "the golem waits where its rider left it");
            try {   // a minute passes without a rider
                var f = WoodGolemEntity.class.getDeclaredField("riderLeftAt");
                f.setAccessible(true);
                f.setLong(w, l.getGameTime() - WoodGolemEntity.RETURN_AFTER - 5);
            } catch (ReflectiveOperationException ex) { check(false, "riderLeftAt: " + ex); }
        });
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            WoodGolemEntity w = get(s.overworld(), g[4], WoodGolemEntity.class);
            check(w != null && w.mode() == TownGolemEntity.PATROL, "unridden for a minute, the wooden golem goes back to patrol the town");
            player(s).teleportTo(base.getX() + 0.5, base.getY() + 1, base.getZ() - 4.5);
        });

        // ---- 8. crumble, repair, levels, orders --------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            GiantGolemEntity gi = get(l, g[2], GiantGolemEntity.class);
            if (gi == null) return;
            Husk h = husk(l, gi.blockPosition().offset(3, 0, 0), false);
            gi.hurtServer(l, l.damageSources().mobAttack(h), 10000f);
            h.discard();
            check(gi.isAlive() && gi.isDormant() && gi.hasGlowingTag(), "a fatal blow crumbles the giant into a glowing heap instead of killing it");
            check(!gi.hurtServer(l, l.damageSources().generic(), 5f), "the heap cannot be hurt further");
            int n = 0;
            while (gi.isDormant() && n < 30) { gi.repair(GolemKind.GIANT.repairValue(new ItemStack(Items.IRON_INGOT))); n++; }
            check(!gi.isDormant() && !gi.hasGlowingTag(), "iron ingots mend the giant (" + n + " ingots)");
            RiftGolemEntity r = get(l, g[3], RiftGolemEntity.class);
            if (r != null) {
                float hp = r.getMaxHealth();
                int strikes = r.spiritStrikes();
                r.addXp(TownGolemEntity.LEVEL_XP[4]);
                check(r.golemLevel() == 5 && r.getMaxHealth() > hp && r.spiritStrikes() > strikes,
                        "experience raises a golem to level 5 (health " + hp + " -> " + r.getMaxHealth() + ", strikes " + strikes + " -> " + r.spiritStrikes() + ")");
            }
            FlowerGolemEntity f = get(l, g[1], FlowerGolemEntity.class);
            if (f != null) {
                ServerPlayer p = player(s);
                f.order(TownGolemEntity.FOLLOW, p);
                check(f.mode() == TownGolemEntity.FOLLOW && p.getUUID().equals(f.leader()), "\"With me!\" makes a town golem follow the player");
                f.order(TownGolemEntity.PATROL, p);
            }
        });

        // ---- 9. screen and pictures ---------------------------------------------------------------------------------------
        final BlockPos stage = O.offset(4, 0, -44);   // open land outside the houses
        sp.getServer().runCommand("tp @p " + (stage.getX() + 2.5) + " " + (stage.getY() + 3) + " " + (stage.getZ() - 11.5) + " 0 12");
        ctx.waitTicks(60);   // the chunks there load
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            clearFoes(l);
            String[] kinds = {"pet", "flower", "giant", "rift", "wood"};
            int[] xs = {-5, -2, 2, 6, 9};
            for (int i = 0; i < 5; i++) {
                TownGolemEntity t = get(l, g[i], TownGolemEntity.class);
                if (t == null) continue;
                t.setNoAi(true);
                t.snapTo(stage.getX() + xs[i] + 0.5, ground(l, stage.getX() + xs[i], stage.getZ()).getY(), stage.getZ() + 0.5, 180f, 0f);
                t.setYHeadRot(180f);
                t.setYBodyRot(180f);
                t.say(i % 2 == 0 ? "quote" : "greet", true);
                log("Q1 stage " + kinds[i] + " at " + t.blockPosition());
            }
            RiftGolemEntity r = get(l, g[3], RiftGolemEntity.class);
            if (r != null) {
                Husk h = husk(l, stage.offset(6, 0, -12), false);
                r.summon(l, h);
                for (var sp2 : r.spirits(l)) sp2.setNoAi(true);
                h.discard();
            }
        });
        sp.getServer().runCommand("tp @p " + (stage.getX() + 2.5) + " " + (stage.getY() + 2.5) + " " + (stage.getZ() - 11.5) + " 0 12");
        ctx.waitTicks(40);
        ctx.takeScreenshot("hh_q1_golems");
        sp.getServer().runCommand("tp @p " + (stage.getX() + 7.5) + " " + (stage.getY() + 1.2) + " " + (stage.getZ() + 6.5) + " 150 10");
        ctx.waitTicks(30);
        ctx.takeScreenshot("hh_q1_golems_back");
        sp.getServer().runOnServer(s -> {
            PetGolemEntity pet = get(s.overworld(), g[0], PetGolemEntity.class);
            if (pet != null) Golems.openScreen(player(s), pet);
        });
        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.GolemScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_q1_screen_pet");
        log("Q1 ok: the golem screen opens");
        ctx.setScreen(() -> null);
        sp.getServer().runOnServer(s -> {
            WoodGolemEntity w = get(s.overworld(), g[4], WoodGolemEntity.class);
            if (w != null) Golems.openScreen(player(s), w);
        });
        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.GolemScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_q1_screen_wood");
        ctx.setScreen(() -> null);
        log("Q1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) log("WAVE Q1 FAILED");
    }
}
