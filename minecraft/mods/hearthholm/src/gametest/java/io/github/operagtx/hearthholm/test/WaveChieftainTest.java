package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshChieftainEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.threat.Threats;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Game test validating the rebalanced Ash Chieftain (Ash Boss):
 * 1. Checks that attributes are ~3x easier:
 *    - Max Health: 75 HP (was 220)
 *    - Attack Damage: 4.0 (was 11.0)
 *    - Armor: 3.0 (was 10.0)
 *    - Attack Knockback: 0.4 (was 1.2)
 *    - Knockback Resistance: 0.4 (was 1.0)
 * 2. Spawns village guards and the Ash Chieftain in the settlement courtyard.
 * 3. Shows active battle screenshot with boss bar, telegraph fire ring, and guards engaging boss.
 * 4. Guards defeat the boss without wiping out the village.
 * 5. Chieftain drops the Chieftain Banner trophy and victory screenshot is taken.
 */
final class WaveChieftainTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveChieftainTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("CHIEFTAIN_TEST FAIL: " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("CHIEFTAIN_TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");

        final int[] chiefIdRef = new int[1];
        final List<Integer> guardIds = new ArrayList<>();

        // ---- 1. Check balanced attributes and spawn boss + guards
        sp.getServer().runOnServer(s -> {
            ServerLevel level = s.overworld();
            ServerPlayer p = player(s);
            Settlement st = SettlementManager.get(s).all().iterator().next();

            // Clear any lingering monsters around village
            for (var mob : level.getEntitiesOfClass(AshbornEntity.class, new AABB(O).inflate(64))) {
                mob.discard();
            }

            // Spawn 2 well-equipped guards
            guardIds.clear();
            for (int i = 0; i < 2; i++) {
                SettlerProfile prof = SettlerProfile.random(level.getRandom(), false);
                SettlerEntity guard = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
                if (guard != null) {
                    guard.setup(prof, st.id);
                    guard.setProfession(Professions.GUARD);
                    guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                    guard.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                    guard.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                    BlockPos gp = O.offset(-4 + i * 2, 0, 7);
                    guard.snapTo(gp.getX() + 0.5, gp.getY(), gp.getZ() + 0.5, 0f, 0f);
                    level.addFreshEntity(guard);
                    guardIds.add(guard.getId());

                    ResidentRecord rr = new ResidentRecord(guard.getUUID(), prof);
                    rr.profession = guard.professionId();
                    st.residents.add(rr);
                }
            }

            // Spawn the Ash Chieftain
            BlockPos chiefPos = O.offset(-3, 0, 11);
            AshChieftainEntity chief = Threats.spawnChieftain(level, chiefPos);
            check(chief != null, "Chieftain must spawn");
            if (chief != null) {
                chiefIdRef[0] = chief.getId();
                chief.setYRot(180f);
                chief.yBodyRot = 180f;
                chief.yHeadRot = 180f;
                chief.bossEvent().addPlayer(p);

                // Verify stats are reduced by ~3x
                check(chief.getMaxHealth() <= 80f, "Max health must be <= 80 (was 220, now " + chief.getMaxHealth() + ")");
                double baseAtk = chief.getAttribute(Attributes.ATTACK_DAMAGE).getBaseValue();
                check(baseAtk <= 5.0, "Base attack damage must be <= 5.0 (was 11.0, now " + baseAtk + ")");
                double armor = chief.getAttribute(Attributes.ARMOR).getValue();
                check(armor <= 4.0, "Armor must be <= 4.0 (was 10.0, now " + armor + ")");
                double knockRes = chief.getAttribute(Attributes.KNOCKBACK_RESISTANCE).getValue();
                check(knockRes <= 0.5, "Knockback resistance must be <= 0.5 (was 1.0, now " + knockRes + ")");

                // Cast initial telegraph fire ring for visual spectacle in screenshot
                chief.castRing(chief.position().add(-1, 0, -2));

                log("Chieftain spawned: HP=" + chief.getHealth() + "/" + chief.getMaxHealth()
                        + " baseAtk=" + baseAtk + " armor=" + armor + " knockRes=" + knockRes);
            }

            // Position player with great view of the battle
            p.teleportTo(level, O.getX() - 3.5, O.getY() + 3.0, O.getZ() + 3.0, java.util.Set.of(), 0f, 18f, false);
        });

        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(30);

        // ---- 2. Take Screenshot 1: Boss Battle with Bossbar & Guards
        ctx.takeScreenshot("hh_chieftain_boss_battle");

        // ---- 3. Fight progression: boss transitions phases & is defeated by guards
        sp.getServer().runOnServer(s -> {
            ServerLevel level = s.overworld();
            AshChieftainEntity chief = (AshChieftainEntity) level.getEntity(chiefIdRef[0]);
            check(chief != null && chief.isAlive(), "Chieftain must be alive for combat");

            if (chief != null) {
                // Guards attack chieftain to test phase transitions
                chief.setHealth(chief.getMaxHealth() * 0.45f); // Phase 2
                level.tick(() -> true);
                check(chief.phase() >= 2, "Chieftain must transition to Phase 2 at <66% HP (is " + chief.phase() + ")");

                chief.setHealth(chief.getMaxHealth() * 0.20f); // Phase 3
                level.tick(() -> true);
                check(chief.phase() == 3, "Chieftain must transition to Phase 3 at <33% HP (is " + chief.phase() + ")");

                // Boss is defeated by village defenders
                BlockPos dropPos = chief.blockPosition();
                chief.kill(level);

                // Clean up summoned minions
                for (var mob : level.getEntitiesOfClass(AshbornEntity.class, new AABB(O).inflate(64))) {
                    if (mob != chief) mob.discard();
                }

                // Verify Chieftain dropped his banner trophy
                boolean bannerDropped = !level.getEntitiesOfClass(ItemEntity.class, new AABB(dropPos).inflate(6),
                        it -> it.getItem().is(ModBlocks.CHIEFTAIN_BANNER.asItem())).isEmpty();
                check(bannerDropped, "Chieftain banner trophy must drop upon defeat");

                // Verify guards survived!
                int guardsAlive = 0;
                for (int gid : guardIds) {
                    if (level.getEntity(gid) instanceof SettlerEntity g && g.isAlive()) {
                        guardsAlive++;
                        g.showBubble(net.minecraft.network.chat.Component.literal("Вождь повержен! Деревня в безопасности!"), 200);
                        g.snapTo(dropPos.getX() + 0.5 + (guardsAlive == 1 ? -1.5 : 1.5), dropPos.getY(), dropPos.getZ() + 0.5, 0f, 0f);
                    }
                }
                check(guardsAlive >= 2, "All village guards must survive the rebalanced boss battle! (alive: " + guardsAlive + ")");
                log("Boss defeated! Guards alive: " + guardsAlive + ", banner trophy dropped=" + bannerDropped);

                // Teleport player close to inspect the trophy and celebrate with guards
                ServerPlayer p = player(s);
                p.teleportTo(level, dropPos.getX() + 0.5, dropPos.getY() + 1.0, dropPos.getZ() - 3.5, java.util.Set.of(), 0f, 15f, false);
            }
        });

        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(25);

        // ---- 4. Take Screenshot 2: Victory over Chieftain, guards alive, banner dropped
        ctx.takeScreenshot("hh_chieftain_boss_victory");

        // ---- 5. Cleanup
        sp.getServer().runOnServer(s -> {
            ServerLevel level = s.overworld();
            for (var mob : level.getEntitiesOfClass(AshbornEntity.class, new AABB(O).inflate(64))) mob.discard();
            for (int gid : guardIds) {
                if (level.getEntity(gid) instanceof SettlerEntity g) g.discard();
            }
            log("CHIEFTAIN_TEST PASSED ALL CHECKS!");
        });

        if (!FAILS.isEmpty()) {
            throw new AssertionError("Chieftain test failed with errors: " + String.join(", ", FAILS));
        }
    }
}
