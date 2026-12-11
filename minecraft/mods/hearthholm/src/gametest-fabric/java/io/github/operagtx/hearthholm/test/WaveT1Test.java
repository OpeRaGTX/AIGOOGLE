package io.github.operagtx.hearthholm.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.TerritoryMapScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.client.screen.ZoneMapWidget;
import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.combat.NamedMobs;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.entity.ai.jobs.BaseJob;
import io.github.operagtx.hearthholm.entity.ashborn.AshRaiderEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.TerritoryMask;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.council.PlotFinder;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.zone.ZoneMapService;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave T1 Client GameTest:
 * 1. Named non-mod hostile mobs (name-tagged farm mobs) are ignored by all combat roles & AoE/stray projectiles
 *    until they hurt a SettlerEntity (hitting a player does not provoke); mod enemies, raiders & rift mobs remain hostiles;
 *    {@code hearthholm_provoked} persists across save/load.
 * 2. Settlement 4x4 closed territory mask (TerritoryMask): Codec + backward compatibility without {@code closed_zone},
 *    exclusion from housing beds/cradles, warehouse chests, PlotFinder, workshops/work sites, C2S security & throttling,
 *    WalkNodeEvaluator blocking with spec exceptions (combat chase, exiting from inside, player build stake),
 *    Town Hall Overview & TerritoryMapScreen live mouse painting + RU/EN non-truncated labels + 3 screenshots.
 */
final class WaveT1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveT1Test() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("T1 FAIL: " + m);
    }

    private static void check(boolean ok, String m) {
        if (!ok) fail(m);
    }

    private static SettlerEntity spawnAdult(ServerLevel sl, Settlement st, BlockPos pos, Profession prof) {
        return spawnAdult(sl, st, pos, prof, false);
    }

    private static SettlerEntity spawnAdult(ServerLevel sl, Settlement st, BlockPos pos, Profession prof, boolean register) {
        SettlerProfile profile = SettlerProfile.random(sl.getRandom());
        SettlerEntity s = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        s.setup(profile, st.id);
        s.markArrived();
        s.setFood(SettlerEntity.MAX_FOOD);
        s.setProfession(prof);
        s.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(s);
        if (register) {
            ResidentRecord rec = new ResidentRecord(s.getUUID(), profile);
            rec.profession = prof.id();
            st.residents.add(rec);
            s.syncRecord();
        }
        return s;
    }

    private static void clearBox(ServerLevel sl, BlockPos min, BlockPos max, boolean floor) {
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int z = min.getZ(); z <= max.getZ(); z++) {
                if (floor) sl.setBlock(new BlockPos(x, min.getY() - 1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                for (int y = min.getY(); y <= max.getY(); y++) {
                    sl.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
    }

    private static void placeRoom(ServerLevel sl, BlockPos min, BlockPos max, BlockPos doorFoot, Direction facing) {
        clearBox(sl, min, max, true);
        int y0 = min.getY(), yTop = max.getY();
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int z = min.getZ(); z <= max.getZ(); z++) {
                sl.setBlock(new BlockPos(x, y0 - 1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                sl.setBlock(new BlockPos(x, yTop, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                boolean wall = x == min.getX() || x == max.getX() || z == min.getZ() || z == max.getZ();
                if (wall) {
                    for (int y = y0; y < yTop; y++) {
                        sl.setBlock(new BlockPos(x, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                    }
                }
            }
        }
        BlockState dLow = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.OPEN, false);
        sl.setBlock(doorFoot, dLow, 2);
        sl.setBlock(doorFoot.above(), dLow.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
        sl.setBlock(min.offset(1, 2, 1), Blocks.TORCH.defaultBlockState(), 2);
    }

    private static void placeBed(ServerLevel sl, BlockPos foot, Direction facing) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, facing);
        sl.setBlock(foot.relative(facing), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        sl.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static void lookAt(ServerPlayer p, ServerLevel l, double cx, double cy, double cz,
                               double tx, double ty, double tz) {
        double dx = tx - cx, dy = ty - cy, dz = tz - cz;
        double h = Math.hypot(dx, dz);
        float yaw = (float) (Math.atan2(-dx, dz) * (180.0 / Math.PI));
        float pitch = (float) (-Math.atan2(dy, h) * (180.0 / Math.PI));
        p.teleportTo(l, cx, cy, cz, Set.of(), yaw, pitch, false);
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        for (int t = 0; t < maxTicks; t += 4) {
            boolean[] ok = {false};
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(4);
        }
        return -1;
    }

    private static void discardAll(Entity... entities) {
        for (Entity e : entities) {
            if (e != null && !e.isRemoved()) e.discard();
        }
    }

    private static void setOwner(Settlement st, UUID id) {
        try {
            var f = Settlement.class.getField("owner");
            f.setAccessible(true);
            f.set(st, id);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Payloads.TerritoryEdit editRect(BlockPos desk, Settlement st, int op, int x0, int z0, int x1, int z1) {
        int c = TerritoryMask.cellSize();
        int ox = st.closedZone.originCellX(st);
        int oz = st.closedZone.originCellZ(st);
        int lx0 = Math.floorDiv(Math.min(x0, x1), c) - ox;
        int lz0 = Math.floorDiv(Math.min(z0, z1), c) - oz;
        int lx1 = Math.floorDiv(Math.max(x0, x1), c) - ox;
        int lz1 = Math.floorDiv(Math.max(z0, z1), c) - oz;
        return new Payloads.TerritoryEdit(desk, op, List.of(new Payloads.Rect(lx0, lz0, lx1, lz1)), Payloads.TerritoryEdit.LAYER_CLOSED);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE T1 TEST START");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        // =========================================================================
        // PART 1: NAMED MOBS PROTECTION, PROVOCATION, AOE, EXCEPTIONS & SCREENSHOT
        // =========================================================================
        final BlockPos farmPen = O.offset(-18, 0, 10);
        final Zombie[] farmZombieRef = new Zombie[1];
        final SettlerEntity[] fighters = new SettlerEntity[4]; // guard, warrior, archer, knight

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            st.closedZone.clearAll();
            st.alarm = false;
            check(st.contains(sl.dimension(), farmPen), "farmPen must lie inside settlement radius");

            // Tidy shaded iron-farm exhibit (3x3 fenced pen + adjacent 3x3 sentry pen so Guard stays beside "Ферма" on camera)
            clearBox(sl, farmPen.offset(-6, 0, -5), farmPen.offset(7, 5, 6), true);
            for (int dx = -2; dx <= 3; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    sl.setBlock(farmPen.offset(dx, 3, dz), Blocks.OAK_SLAB.defaultBlockState(), 2);
                }
            }
            for (int dx : new int[]{-2, 3}) {
                for (int dy = 0; dy <= 2; dy++) {
                    sl.setBlock(farmPen.offset(dx, dy, -2), Blocks.OAK_LOG.defaultBlockState(), 2);
                }
            }
            for (int dx = -1; dx <= 3; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx == 0 && dz == 0) || (dx == 2 && dz == 0)) continue;
                    sl.setBlock(farmPen.offset(dx, 0, dz), Blocks.OAK_FENCE.defaultBlockState(), 2);
                }
            }
            // Iron farm cues + guard patrol post so the Guard stands visibly beside "Ферма"
            sl.setBlock(farmPen.offset(-3, 0, 0), Blocks.IRON_BLOCK.defaultBlockState(), 2);
            sl.setBlock(farmPen.offset(-3, 0, 1), Blocks.HAY_BLOCK.defaultBlockState(), 2);
            sl.setBlock(farmPen.offset(4, 0, 1), Blocks.CHEST.defaultBlockState(), 2);
            sl.setBlock(farmPen.offset(4, 0, 0), ModBlocks.PATROL_POST.defaultBlockState(), 2);
            sl.setBlock(farmPen.offset(-1, 2, -1), Blocks.LANTERN.defaultBlockState(), 2);
            st.rescan(sl);

            Zombie namedFarm = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            namedFarm.setCustomName(Component.literal("Ферма"));
            namedFarm.setCustomNameVisible(true);
            namedFarm.setPersistenceRequired();
            namedFarm.snapTo(farmPen.getX() + 0.5, farmPen.getY(), farmPen.getZ() + 0.5, 0f, 0f);
            sl.addFreshEntity(namedFarm);
            farmZombieRef[0] = namedFarm;

            // Spawn Guard right beside "Ферма" in the sentry pen, plus Warrior, Archer, Knight nearby
            SettlerEntity guard = spawnAdult(sl, st, farmPen.offset(2, 0, 0), Professions.GUARD);
            guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            guard.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            guard.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            guard.setYRot(90f);
            guard.setYHeadRot(90f);

            SettlerEntity warrior = spawnAdult(sl, st, farmPen.offset(-3, 0, -1), Professions.WARRIOR);
            warrior.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));

            SettlerEntity archer = spawnAdult(sl, st, farmPen.offset(5, 0, -1), Professions.ARCHER);
            archer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            archer.store(new ItemStack(Items.ARROW, 32));

            SettlerEntity knight = spawnAdult(sl, st, farmPen.offset(-4, 0, -2), Professions.KNIGHT);
            knight.setXp(Professions.KNIGHT_ID, Balance.LEVEL_XP[4]);
            knight.refreshCombatStats();
            knight.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.SHARD_SWORD));
            knight.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModItems.SHARD_HELMET));
            knight.setItemSlot(EquipmentSlot.CHEST, new ItemStack(ModItems.SHARD_CHESTPLATE));
            knight.setItemSlot(EquipmentSlot.LEGS, new ItemStack(ModItems.SHARD_LEGGINGS));
            knight.setItemSlot(EquipmentSlot.FEET, new ItemStack(ModItems.SHARD_BOOTS));

            fighters[0] = guard;
            fighters[1] = warrior;
            fighters[2] = archer;
            fighters[3] = knight;

            ServerPlayer cam = player(s);
            cam.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            cam.getInventory().setSelectedSlot(1);
            lookAt(cam, sl,
                    farmPen.getX() + 1.5, farmPen.getY() + 2.3, farmPen.getZ() + 5.8,
                    farmPen.getX() + 1.3, farmPen.getY() + 1.0, farmPen.getZ() + 0.3);
        });

        TestKit.setLang(ctx, "ru_ru");
        TestKit.setWindow(ctx, 1280, 720);
        sp.getConnection().waitForChunksRender();
        // Wait 120 ticks so any advancement/recipe toast disappears completely before taking the farm screenshot
        for (int i = 0; i < 6; i++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                Zombie z = farmZombieRef[0];
                check(z.isAlive() && z.getHealth() == z.getMaxHealth(), "named farm zombie hurt early");
                for (SettlerEntity f : fighters) check(f.getTarget() != z, "fighter targeted peaceful named zombie: " + f.professionId());
            });
        }
        ctx.takeScreenshot("hh_t1_farm");

        // Continue up to 600 ticks total beside guard, warrior, archer and knight
        for (int i = 0; i < 24; i++) {
            ctx.waitTicks(20);
            sp.getServer().runOnServer(s -> {
                Zombie z = farmZombieRef[0];
                check(z.isAlive() && z.getHealth() == z.getMaxHealth(), "named farm zombie hurt during 600t watch");
                for (SettlerEntity f : fighters) check(f.getTarget() != z, "fighter targeted peaceful farm zombie during 600t watch");
            });
        }

        // Control & AoE / Player-hit / Provocation / NBT / Exceptions in shaded combat pavilion
        final BlockPos pit = O.offset(-18, 0, -10);
        final BlockPos safePos = pit.offset(4, 0, 0);
        final Zombie[] pitRefs = new Zombie[5]; // [0]=unnamed, [1]=safeBuddy, [2]=unnamed2, [3]=unnamedCav, [4]=provoked
        final Skeleton[] skelRef = new Skeleton[1];
        final AshRaiderEntity[] ashRef = new AshRaiderEntity[1];
        final Horse[] horseRef = new Horse[1];
        final SettlerEntity[] extraSettlers = new SettlerEntity[2]; // [0]=cavalryman, [1]=victim

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            clearBox(sl, pit.offset(-8, 0, -8), pit.offset(8, 6, 8), true);
            // Dark roof so no undead catches fire in daytime
            for (int dx = -7; dx <= 7; dx++) {
                for (int dz = -7; dz <= 7; dz++) {
                    sl.setBlock(pit.offset(dx, 4, dz), Blocks.STONE_SLAB.defaultBlockState(), 2);
                }
            }
            // Open-top 3x3x2 glass booth for safeBuddy so fighters/unnamed can get right next to it (inside Ash Wave / Cavalry ram box)
            // without safeBuddy physically punching any fighter and self-provoking
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    sl.setBlock(safePos.offset(dx, 0, dz), Blocks.GLASS.defaultBlockState(), 2);
                    sl.setBlock(safePos.offset(dx, 1, dz), Blocks.GLASS.defaultBlockState(), 2);
                }
            }
            for (SettlerEntity f : fighters) {
                f.snapTo(pit.getX() - 3.5, pit.getY(), pit.getZ() + 0.5, 0f, 0f);
                f.setHealth(f.getMaxHealth());
                f.getNavigation().stop();
                f.setTarget(null);
            }

            // Unnamed zombie control -> killed
            Zombie unnamed = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            unnamed.snapTo(pit.getX() + 0.5, pit.getY(), pit.getZ() + 0.5, 0f, 0f);
            sl.addFreshEntity(unnamed);
            pitRefs[0] = unnamed;

            // Peaceful named zombie inside open-top glass booth (immobile) -> zero collateral damage
            Zombie safeBuddy = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            safeBuddy.setCustomName(Component.literal("Бережок"));
            safeBuddy.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
            safeBuddy.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
            safeBuddy.snapTo(safePos.getX() + 0.5, safePos.getY(), safePos.getZ() + 0.5, 0f, 0f);
            sl.addFreshEntity(safeBuddy);
            pitRefs[1] = safeBuddy;
        });

        int unnamedDead = waitFor(ctx, sp, 160, s -> pitRefs[0].isDeadOrDying());
        check(unnamedDead >= 0, "unnamed zombie was NOT killed by fighters");
        sp.getServer().runOnServer(s -> check(pitRefs[1].isAlive() && pitRefs[1].getHealth() == pitRefs[1].getMaxHealth(),
                "peaceful named zombie took collateral damage during unnamed fight"));

        // Knight Shard-Armor Ash Wave + melee sweep + Stray Archer Arrow check
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Zombie safe = pitRefs[1];
            SettlerEntity knight = fighters[3];
            SettlerEntity archer = fighters[2];

            Zombie unnamed2 = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            unnamed2.snapTo(safePos.getX() - 1.5, safePos.getY(), safePos.getZ() + 0.5, 0f, 0f);
            sl.addFreshEntity(unnamed2);
            pitRefs[2] = unnamed2;

            knight.snapTo(safePos.getX() - 2.3, safePos.getY(), safePos.getZ() + 0.5, -90f, 0f);
            knight.setTarget(unnamed2);
            // Trigger Knight Hurt -> ShardArmorAbilities.onAfterDamage Ash Wave within 4.5 blocks (reaches safeBuddy inside glass!)
            knight.hurtServer(sl, unnamed2.damageSources().mobAttack(unnamed2), 1.0f);

            // Stray arrow owned by Archer dropping straight through open booth top onto peaceful named zombie
            ItemStack bow = archer.getMainHandItem();
            ItemStack ammo = new ItemStack(Items.ARROW);
            AbstractArrow stray = ProjectileUtil.getMobArrow(archer, ammo, 1.0f, bow);
            stray.setPos(safe.getX(), safe.getEyeY() + 1.0, safe.getZ());
            Projectile.spawnProjectileUsingShoot(stray, sl, ammo, 0.0, -1.0, 0.0, 2.0f, 0.0f);
        });
        int knightKilled2 = waitFor(ctx, sp, 120, s -> pitRefs[2].isDeadOrDying());
        check(knightKilled2 >= 0, "knight did not defeat unnamed zombie near safeBuddy");
        sp.getServer().runOnServer(s -> {
            Zombie safe = pitRefs[1];
            check(safe.isAlive() && safe.getHealth() == safe.getMaxHealth(),
                    "peaceful named zombie took AoE / Ash Wave / stray arrow damage! hp=" + safe.getHealth());
        });

        // Mounted Cavalryman Ram + Bystander check
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            Horse h = EntityTypes.HORSE.spawn(sl, pit.offset(-3, 0, 0), EntitySpawnReason.SPAWN_ITEM_USE);
            h.setTamed(true);
            h.setOwner(player(s));
            h.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            horseRef[0] = h;

            SettlerEntity cav = spawnAdult(sl, st, pit.offset(-3, 0, 0), Professions.CAVALRYMAN);
            cav.setXp(Professions.CAVALRYMAN_ID, Balance.LEVEL_XP[4]);
            cav.refreshCombatStats();
            cav.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            Cavalry.mount(cav, h);
            extraSettlers[0] = cav;

            Zombie unnamedCav = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            unnamedCav.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
            unnamedCav.snapTo(safePos.getX() - 1.5, safePos.getY(), safePos.getZ() + 0.5, 0f, 0f);
            sl.addFreshEntity(unnamedCav);
            pitRefs[3] = unnamedCav;
            cav.setTarget(unnamedCav);
        });
        int cavDone = waitFor(ctx, sp, 160, s -> pitRefs[3].isDeadOrDying() || pitRefs[3].getHealth() < pitRefs[3].getMaxHealth());
        check(cavDone >= 0, "cavalryman failed to damage/ram unnamed target");
        sp.getServer().runOnServer(s -> {
            Zombie safe = pitRefs[1];
            check(safe.isAlive() && safe.getHealth() == safe.getMaxHealth(),
                    "cavalry charge/ram damaged peaceful named zombie beside target! hp=" + safe.getHealth());
            check(extraSettlers[0].getTarget() != safe, "cavalryman targeted peaceful named zombie");
            discardAll(extraSettlers[0], horseRef[0]);
            extraSettlers[0] = null;
            horseRef[0] = null;
            // Remove glass booth so player & later victim settler can interact directly with safeBuddy
            clearBox(s.overworld(), safePos.offset(-1, 0, -1), safePos.offset(1, 2, 1), false);
        });

        // Player hit does NOT provoke; Settler hit DOES provoke + NBT persistence + Skeleton arrow provoke + Exceptions
        sp.getServer().runCommand("gamemode survival @a");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            Zombie safe = pitRefs[1];
            // Keep fighters outside immobile safeBuddy's melee range during peaceful hold after player hit
            for (SettlerEntity f : fighters) {
                f.snapTo(safe.getX() - 4.5, safe.getY(), safe.getZ(), 0f, 0f);
                f.getNavigation().stop();
                f.setTarget(null);
            }
            p.teleportTo(sl, safe.getX() + 1.0, safe.getY(), safe.getZ(), Set.of(), 90f, 0f, false);
            safe.doHurtTarget(sl, p);
            check(!safe.entityTags().contains(NamedMobs.PROVOKED_TAG), "hitting player must NOT add hearthholm_provoked tag");
            check(NamedMobs.isPeaceful(safe), "hitting player must leave mob peaceful");
            lookAt(p, sl, pit.getX() + 0.5, pit.getY() + 4.5, pit.getZ() + 10.0, pit.getX() + 0.5, pit.getY() + 1.0, pit.getZ());
        });
        sp.getServer().runCommand("gamemode creative @a");
        ctx.waitTicks(30);
        sp.getServer().runOnServer(s -> {
            Zombie safe = pitRefs[1];
            check(safe.isAlive() && safe.getHealth() == safe.getMaxHealth(),
                    "fighters attacked named zombie after it hit only the player!");

            // Now hurt a SettlerEntity -> MUST provoke, persist in NBT, and get killed
            safe.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.23);
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            SettlerEntity victim = spawnAdult(sl, st, safe.blockPosition().offset(1, 0, 0), Professions.UNEMPLOYED);
            victim.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            extraSettlers[1] = victim;
            safe.doHurtTarget(sl, victim);
            check(safe.entityTags().contains(NamedMobs.PROVOKED_TAG), "hurting settler did NOT add hearthholm_provoked");
            check(!NamedMobs.isPeaceful(safe), "provoked zombie still reported as peaceful");

            // NBT persistence check
            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, sl.registryAccess());
            safe.saveWithoutId(out);
            CompoundTag zNbt = out.buildResult();
            Zombie reloaded = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.LOAD);
            reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, sl.registryAccess(), zNbt));
            check(reloaded.entityTags().contains(NamedMobs.PROVOKED_TAG), "hearthholm_provoked lost across save/load");
            check(!NamedMobs.isPeaceful(reloaded), "reloaded provoked zombie treated as peaceful");
            reloaded.discard();

            pitRefs[4] = safe;
            fighters[0].setPos(safe.getX() - 2.0, safe.getY(), safe.getZ());
            fighters[1].setPos(safe.getX() + 2.0, safe.getY(), safe.getZ());
        });
        int provokedDead = waitFor(ctx, sp, 160, s -> pitRefs[4].isDeadOrDying());
        check(provokedDead >= 0, "fighters did NOT kill provoked named zombie");

        // Named Skeleton arrow provocation + Mod/Raid/Rift exceptions
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            SettlerEntity victim = extraSettlers[1];
            victim.setHealth(victim.getMaxHealth());

            Skeleton skel = EntityTypes.SKELETON.create(sl, EntitySpawnReason.COMMAND);
            skel.setCustomName(Component.literal("Лучница"));
            skel.setPos(victim.getX() - 3.0, victim.getY(), victim.getZ());
            sl.addFreshEntity(skel);
            skelRef[0] = skel;
            check(NamedMobs.isPeaceful(skel), "freshly named skeleton must be peaceful");

            ItemStack ammo = new ItemStack(Items.ARROW);
            AbstractArrow arrow = ProjectileUtil.getMobArrow(skel, ammo, 1.0f, new ItemStack(Items.BOW));
            arrow.setPos(victim.getX() - 0.7, victim.getEyeY() - 0.1, victim.getZ());
            Projectile.spawnProjectileUsingShoot(arrow, sl, ammo, 1.0, 0.0, 0.0, 2.0f, 0.0f);
        });
        int skelProvoked = waitFor(ctx, sp, 40, s -> !NamedMobs.isPeaceful(skelRef[0]) && skelRef[0].entityTags().contains(NamedMobs.PROVOKED_TAG));
        check(skelProvoked >= 0, "named skeleton projectile hit on settler did NOT provoke it");
        int skelKilled = waitFor(ctx, sp, 160, s -> skelRef[0].isDeadOrDying());
        check(skelKilled >= 0, "fighters did not kill provoked skeleton");

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            AshRaiderEntity ash = ModEntities.ASH_RAIDER.create(sl, EntitySpawnReason.COMMAND);
            ash.setCustomName(Component.literal("Капитан Пепла"));
            ash.setPos(pit.getX() + 1.5, pit.getY(), pit.getZ());
            sl.addFreshEntity(ash);
            ashRef[0] = ash;
            check(!NamedMobs.isPeaceful(ash), "mod ash enemy with custom name must NEVER be peaceful");

            Zombie raidNamed = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            raidNamed.setCustomName(Component.literal("Грабитель"));
            raidNamed.setPos(pit.getX(), pit.getY(), pit.getZ());
            sl.addFreshEntity(raidNamed);
            st.raid.raiders.add(raidNamed.getUUID());
            check(!NamedMobs.isPeaceful(raidNamed), "named raid member must NEVER be peaceful");
            st.raid.raiders.remove(raidNamed.getUUID());
            raidNamed.discard();

            Zombie riftNamed = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            riftNamed.setCustomName(Component.literal("Осколочник"));
            riftNamed.addTag(NamedMobs.RIFT_MOB_TAG);
            riftNamed.setPos(pit.getX(), pit.getY(), pit.getZ());
            sl.addFreshEntity(riftNamed);
            check(!NamedMobs.isPeaceful(riftNamed), "named rift mob must NEVER be peaceful");
            riftNamed.discard();

            fighters[0].setPos(ash.getX() - 2.0, ash.getY(), ash.getZ());
            fighters[1].setPos(ash.getX() + 2.0, ash.getY(), ash.getZ());
        });
        int ashKilled = waitFor(ctx, sp, 160, s -> ashRef[0].isDeadOrDying());
        check(ashKilled >= 0, "fighters did NOT kill named mod enemy");

        // Clean up Part 1 temporary actors & pit
        sp.getServer().runOnServer(s -> {
            discardAll(farmZombieRef[0], extraSettlers[1]);
            for (SettlerEntity f : fighters) discardAll(f);
            clearBox(s.overworld(), farmPen.offset(-6, 0, -5), farmPen.offset(7, 5, 6), true);
            clearBox(s.overworld(), pit.offset(-8, 0, -8), pit.offset(8, 6, 8), true);
            town(s).sites.removeIf(sr -> sr.pos().equals(farmPen.offset(4, 0, 0)));
            town(s).rescan(s.overworld());
        });

        // =========================================================================
        // PART 2: TERRITORY MASK (CODEC, BEDS, CHESTS, PLOTFINDER, NAV, C2S, UI)
        // =========================================================================
        final BlockPos house1Min = O.offset(-14, 0, 8);
        final BlockPos house1BedFoot = house1Min.offset(2, 0, 1);
        final BlockPos house1BedHead = house1BedFoot.south();
        final BlockPos house2Min = O.offset(-14, 0, -6); // strictly distinct 4x4 cell from house1 & DESK
        final BlockPos house2BedFoot = house2Min.offset(2, 0, 1);
        final BlockPos house2BedHead = house2BedFoot.south();
        final BlockPos house2Cradle = house2Min.offset(3, 0, 1);
        final BlockPos[] whChestRef = new BlockPos[1];
        final SettlerEntity[] bedsTesterRef = new SettlerEntity[1];
        final SettlerEntity[] walkerRef = new SettlerEntity[1];
        final SettlerEntity[] walkGuardRef = new SettlerEntity[1];
        final Zombie[] closedTargetRef = new Zombie[1];

        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            // Position player within TERRITORY_EDIT_REACH (16) of DESK before server edit calls
            p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 0f, false);
            st.closedZone.clearAll();
            check(st.closedZone.isEmpty(), "closedZone must start empty by default");

            // 1. Codec & old save compatibility
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                    O.getX() - 4, O.getZ() - 4, O.getX(), O.getZ()));
            int expectedCells = st.closedZone.closedCount();
            check(expectedCells >= 1, "expected closed cells for codec test");
            CompoundTag encoded = (CompoundTag) Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).getOrThrow();
            check(encoded.contains("closed_zone"), "encoded Settlement NBT missing closed_zone");
            Settlement decoded = Settlement.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
            check(decoded.closedZone.closedCount() == expectedCells, "decoded closedCount mismatch");

            CompoundTag oldSave = encoded.copy();
            oldSave.remove("closed_zone");
            Settlement decodedOld = Settlement.CODEC.parse(NbtOps.INSTANCE, oldSave).getOrThrow();
            check(decodedOld.closedZone.isEmpty(), "old save without closed_zone must load with empty mask");
            st.closedZone.clearAll();
            st.assignBeds();

            // 2. Beds & Cradles
            placeRoom(sl, house1Min, house1Min.offset(5, 3, 5), house1Min.offset(5, 0, 2), Direction.WEST);
            placeBed(sl, house1BedFoot, Direction.SOUTH);
            placeRoom(sl, house2Min, house2Min.offset(5, 3, 5), house2Min.offset(5, 0, 2), Direction.WEST);
            placeBed(sl, house2BedFoot, Direction.SOUTH);
            sl.setBlock(house2Cradle, ModBlocks.CRADLE.defaultBlockState(), 2);

            st.rescan(sl);
            st.assignBeds();
            SettlerEntity sleepy = spawnAdult(sl, st, house2Min.offset(2, 0, 3), Professions.UNEMPLOYED, true);
            bedsTesterRef[0] = sleepy;
            st.resident(sleepy.getUUID()).bed = house2BedHead;
            st.assignBeds();
            int bedsOpen0 = st.housingBeds().size();
            int cradles0 = st.housingCradles().size();
            int free0 = st.freeBeds();
            check(st.housingBeds().contains(house1BedHead), "house1BedHead not counted before closing");
            check(st.housingBeds().contains(house2BedHead), "house2BedHead not counted before closing");
            check(st.housingCradles().contains(house2Cradle), "house2Cradle not counted before closing");
            check(house2BedHead.equals(sleepy.bed()), "sleepy settler had no bed assigned at house2BedHead before closing test");

            // Close house2's beds/cradles cell -> beds/cradles dropped from count, resident unassigned from house2BedHead
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                    house2Min.getX(), house2Min.getZ(), house2Min.getX() + 5, house2Min.getZ() + 5));
            check(st.housingBeds().size() == bedsOpen0 - 1, "closed bed still counted in housingBeds()");
            check(st.housingCradles().size() == cradles0 - 1, "closed cradle still counted in housingCradles()");
            check(st.freeBeds() < free0, "freeBeds did not decrease after closing house2 bed");
            check(TerritoryMask.countClosedBeds(st) >= 1, "countClosedBeds did not detect closed bed");
            if (house2BedHead.equals(sleepy.bed()) || (sleepy.bed() != null && TerritoryMask.closed(st, sleepy.bed()))) {
                fail("sleepy settler remained assigned to closed bed " + sleepy.bed());
            }

            // Valid housing count still includes house2 (glory/tier building preserved)
            long housingRooms = st.buildings.stream().filter(b -> b.valid() && b.is(BuildingRecord.HOUSING) && b.beds().contains(house2BedHead)).count();
            check(housingRooms == 1, "closing house2 bed must keep BuildingRecord housing valid");

            // Reopen -> beds return
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.CLEAR_ALL, 0, 0, 0, 0));
            check(st.housingBeds().size() == bedsOpen0, "reopening territory did not restore housingBeds()");
            check(st.housingCradles().size() == cradles0, "reopening territory did not restore housingCradles()");
            check(TerritoryMask.countClosedBeds(st) == 0, "countClosedBeds non-zero after clearAll");

            // 3. Warehouse chests excluded
            List<BlockPos> stor0 = st.storagePositions();
            check(!stor0.isEmpty(), "expected starter warehouse chest in storagePositions()");
            BlockPos whChest = stor0.getFirst();
            whChestRef[0] = whChest;
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                    whChest.getX() - 4, whChest.getZ() - 4, whChest.getX() + 4, whChest.getZ() + 4));
            check(!st.storagePositions().contains(whChest), "closed warehouse chest still in storagePositions()");
            check(ZoneMapService.chestNear(sl, whChest) == null, "ZoneMapService.chestNear returned closed chest");
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.CLEAR_ALL, 0, 0, 0, 0));
            check(st.storagePositions().contains(whChest), "reopened chest missing from storagePositions()");

            // 4. PlotFinder avoids closed cells
            Blueprint cottage = BlueprintLibrary.get(Hearthholm.id("cottage"));
            check(cottage != null, "cottage blueprint missing");
            BlockPos firstPlot = null;
            for (int step = 0; step < 30; step++) {
                PlotFinder.Result res = PlotFinder.step(sl, st, cottage);
                if (res.status() == PlotFinder.Status.FOUND) {
                    firstPlot = res.origin();
                    break;
                }
            }
            if (firstPlot != null) {
                TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                        firstPlot.getX(), firstPlot.getZ(), firstPlot.getX(), firstPlot.getZ()));
                BlockPos nextPlot = null;
                for (int step = 0; step < 40; step++) {
                    PlotFinder.Result res = PlotFinder.step(sl, st, cottage);
                    if (res.status() == PlotFinder.Status.FOUND) {
                        nextPlot = res.origin();
                        break;
                    }
                    if (res.status() == PlotFinder.Status.EXHAUSTED) break;
                }
                if (nextPlot != null) {
                    check(!TerritoryMask.closed(st, nextPlot), "PlotFinder returned a plot origin inside closed zone!");
                    check(!nextPlot.equals(firstPlot), "PlotFinder returned the exact closed plot again!");
                }
                TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.CLEAR_ALL, 0, 0, 0, 0));
            }

            // 5. Workshop & WorkSite excluded when in closed cell
            check(CraftPlanner.workshop(st, Workshop.CARPENTRY) != null, "starter carpentry missing before close");
            check(Council.slots(sl, st).getOrDefault(Professions.CARPENTER.id(), 0) > 0, "Council.slots missing carpenter initially");
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                    BENCH.getX(), BENCH.getZ(), BENCH.getX(), BENCH.getZ()));
            check(CraftPlanner.workshop(st, Workshop.CARPENTRY) == null, "CraftPlanner.workshop returned closed carpentry");
            check(!Council.slots(sl, st).containsKey(Professions.CARPENTER.id()), "Council.slots included closed carpentry");
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.CLEAR_ALL, 0, 0, 0, 0));

            WorkSiteBlockEntity farmBe = (WorkSiteBlockEntity) sl.getBlockEntity(FARM);
            check(farmBe != null, "starter FARM work site missing");
            if (farmBe != null) {
                TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                        FARM.getX(), FARM.getZ(), FARM.getX(), FARM.getZ()));
                check(!Council.slots(sl, st).containsKey(Professions.FARMER.id()), "Council.slots included closed FARM work site");
                int closedFlag = SettlementService.siteView(sl, farmBe, st).values().getOrDefault("_closed", 0);
                check(closedFlag == 1, "WorkSite view _closed != 1 when inside closed cell");
                TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.CLEAR_ALL, 0, 0, 0, 0));
                check(SettlementService.siteView(sl, farmBe, st).values().getOrDefault("_closed", 0) == 0, "_closed stayed 1 after reopen");
            }

            // 6. Out-of-radius mask inactive until territory reaches it
            int farDist = st.radius() + 12;
            BlockPos farPos = st.center.offset(farDist, 0, 0);
            int fc = TerritoryMask.cellSize();
            int flx = Math.floorDiv(farPos.getX(), fc) - st.closedZone.originCellX(st);
            int flz = Math.floorDiv(farPos.getZ(), fc) - st.closedZone.originCellZ(st);
            st.closedZone.ensureOrigin(st);
            st.closedZone.setRect(flx, flz, flx, flz, true);
            check(!TerritoryMask.closed(st, farPos), "closed cell outside current territory radius must not activate yet");
            st.closedZone.clearAll();

            // 7. C2S security & throttling (switch to survival briefly so canManage checks ownership strictly)
        });
        sp.getServer().runCommand("gamemode survival @a");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            TerritoryMask.reset();
            UUID origOwner = st.owner;
            try {
                p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 0f, false);
                setOwner(st, UUID.randomUUID());
                check(!TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                        O.getX(), O.getZ(), O.getX(), O.getZ())), "non-owner edit must be rejected");
                setOwner(st, origOwner);

                p.teleportTo(sl, DESK.getX() + Balance.TERRITORY_EDIT_REACH + 10.0, DESK.getY(), DESK.getZ(), Set.of(), 0f, 0f, false);
                check(!TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                        O.getX(), O.getZ(), O.getX(), O.getZ())), "far player edit (>16 blocks) must be rejected");

                p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 0f, false);
                check(!TerritoryMask.handleEdit(p, new Payloads.TerritoryEdit(DESK, Payloads.TerritoryEdit.SET,
                        List.of(new Payloads.Rect(-1, 0, Balance.TERRITORY_MASK_CELLS, 0)), Payloads.TerritoryEdit.LAYER_CLOSED)), "out-of-bounds rect must be rejected");
                check(TerritoryMask.rejected >= 3, "expected >=3 rejected edits, got " + TerritoryMask.rejected);

                TerritoryMask.handleRequest(p, new Payloads.TerritoryMapRequest(DESK));
                TerritoryMask.handleRequest(p, new Payloads.TerritoryMapRequest(DESK));
                check(TerritoryMask.throttled >= 1, "expected throttled rapid TerritoryMapRequest");
            } finally {
                setOwner(st, origOwner);
            }
        });
        sp.getServer().runCommand("gamemode creative @a");

        // 8. Navigation: detour around closed barrier, exit when already inside, combat chase exception
        final BlockPos navYard = O.offset(-10, 0, -22);
        final BlockPos navDest = navYard.offset(14, 0, 0);
        final boolean[] navCrossedClosed = {false};
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            clearBox(sl, navYard.offset(-2, 0, -10), navYard.offset(16, 4, 10), true);
            st.closedZone.clearAll();

            // Close a 4x12 barrier in the middle (leaving +/-8 Z cleanly open for smooth detour)
            BlockPos bar = navYard.offset(7, 0, 0);
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                    bar.getX(), bar.getZ() - 4, bar.getX(), bar.getZ() + 4));

            SettlerEntity walker = spawnAdult(sl, st, navYard, Professions.UNEMPLOYED);
            walkerRef[0] = walker;
        });
        ctx.waitTicks(3); // allow ground settle (onGround = true) before calling GroundPathNavigation.createPath
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            SettlerEntity walker = walkerRef[0];
            Path detour = walker.getNavigation().createPath(navDest, 0);
            check(detour != null && detour.canReach(), "walker could not plan detour path around closed barrier");
            if (detour != null) {
                for (int i = 0; i < detour.getNodeCount(); i++) {
                    Node node = detour.getNode(i);
                    if (TerritoryMask.closed(st, node.x, node.z)) {
                        fail("detour path entered closed node (" + node.x + "," + node.z + ")");
                        break;
                    }
                }
                walker.getNavigation().moveTo(detour, 1.0);
            }
        });

        // Tick live detour walk up to 160 ticks
        for (int t = 0; t < 40; t++) {
            ctx.waitTicks(4);
            boolean[] arrived = {false};
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                SettlerEntity w = walkerRef[0];
                if (TerritoryMask.closed(st, w.blockPosition())) navCrossedClosed[0] = true;
                if (w.blockPosition().distManhattan(navDest) <= 3) {
                    arrived[0] = true;
                } else if (w.getNavigation().isDone()) {
                    w.getNavigation().moveTo(navDest.getX() + 0.5, navDest.getY(), navDest.getZ() + 0.5, 1.0);
                }
            });
            if (arrived[0]) break;
        }
        sp.getServer().runOnServer(s -> {
            SettlerEntity w = walkerRef[0];
            check(!navCrossedClosed[0], "walker stepped inside closed barrier while detouring!");
            check(w.blockPosition().distManhattan(navDest) <= 4,
                    "walker failed to reach destination around closed zone: at " + w.blockPosition().toShortString());

            // Exit exception: settler standing inside closed cell walks out cleanly
            Settlement st = town(s);
            BlockPos inside = navYard.offset(7, 0, 0);
            w.snapTo(inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5, 0f, 0f);
            w.getNavigation().stop();
            check(TerritoryMask.closed(st, w.blockPosition()), "setup: walker not inside closed cell");
            check(TerritoryMask.mayEnterClosed(w, st), "settler already inside closed cell must be allowed out");
            Path exitPath = w.getNavigation().createPath(navYard, 0);
            check(exitPath != null && exitPath.canReach(), "settler trapped inside closed cell could not plan exit");
            if (exitPath != null) w.getNavigation().moveTo(exitPath, 1.0);
        });
        int exited = waitFor(ctx, sp, 100, s -> !TerritoryMask.closed(town(s), walkerRef[0].blockPosition()));
        check(exited >= 0, "settler inside closed cell did not walk out");

        // Combat chase exception: Guard with living target inside closed cell may path into it
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            BlockPos inside = navYard.offset(7, 0, 0);
            SettlerEntity g = spawnAdult(sl, st, navYard, Professions.GUARD);
            g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            walkGuardRef[0] = g;
            Zombie z = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            z.snapTo(inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5, 0f, 0f);
            sl.addFreshEntity(z);
            closedTargetRef[0] = z;
            g.setTarget(z);
        });
        ctx.waitTicks(3);
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            SettlerEntity g = walkGuardRef[0];
            Zombie z = closedTargetRef[0];
            check(TerritoryMask.mayEnterClosed(g, st), "guard with living target must be allowed to enter closed zone");
            Path chasePath = g.getNavigation().createPath(z.blockPosition(), 0);
            check(chasePath != null && chasePath.canReach(), "guard chasing target inside closed cell could not path");

            discardAll(walkerRef[0], walkGuardRef[0], closedTargetRef[0]);
            st.closedZone.clearAll();
        });

        // =========================================================================
        // PART 3: UI SCREENS, LIVE MOUSE PAINTING C2S, RU/EN LABELS & SCREENSHOTS
        // =========================================================================
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            st.rescan(sl);
            st.assignBeds();
            // Paint closed zone covering house2 + warehouse chest area so markers and bed counts clearly reflect both open & closed
            BlockPos wh = whChestRef[0];
            TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                    house2Min.getX() - 1, house2Min.getZ() - 1, house2Min.getX() + 5, house2Min.getZ() + 5));
            if (wh != null) {
                TerritoryMask.handleEdit(p, editRect(DESK, st, Payloads.TerritoryEdit.SET,
                        wh.getX(), wh.getZ(), wh.getX(), wh.getZ()));
            }
            check(st.freeBeds() >= 0 && TerritoryMask.countClosedBeds(st) >= 1,
                    "screenshot prep expected >=1 closed bed");
            p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 10f, false);
        });

        TestKit.setLang(ctx, "ru_ru");
        TestKit.setWindow(ctx, 1280, 720);
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(12);
        List<String> thCutRu = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("not TownHallScreen"));
        log("T1 TownHallScreen RU 1280x720 truncated=" + thCutRu);
        check(thCutRu.isEmpty(), "RU TownHallScreen 1280x720 has truncated labels: " + thCutRu);
        ctx.takeScreenshot("hh_t1_beds");

        // Open TerritoryMapScreen via Overview button
        TestKit.clickButtonKey(ctx, "gui.hearthholm.territory_map");
        ctx.waitForScreen(TerritoryMapScreen.class);
        ctx.runOnClient(mc -> ((TerritoryMapScreen) mc.gui.screen()).setLandMode(false));   // W4: the map opens on the land layer
        ctx.waitTicks(18);
        List<String> mapCutRuBig = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TerritoryMapScreen ts ? ts.truncatedLabels() : List.of("not TerritoryMapScreen"));
        log("T1 TerritoryMapScreen RU 1280x720 truncated=" + mapCutRuBig);
        check(mapCutRuBig.isEmpty(), "RU TerritoryMapScreen 1280x720 has truncated labels: " + mapCutRuBig);

        // Live client mouse drag painting over the TerritoryMapScreen widget -> real C2S TerritoryEdit packet!
        final int[] countsBefore = new int[2]; // [0]=applied, [1]=closedCount
        sp.getServer().runOnServer(s -> {
            countsBefore[0] = TerritoryMask.applied;
            countsBefore[1] = town(s).closedZone.closedCount();
        });
        ctx.runOnClient(mc -> {
            TerritoryMapScreen ts = (TerritoryMapScreen) mc.gui.screen();
            ZoneMapWidget wd = ts.widget();
            int ppc = wd.ppc();
            int mid = ts.data().size() / 2;
            wd.setTool(ZoneMapWidget.Tool.BRUSH);
            wd.setBrush(2);
            double x0 = wd.x + (mid + 3) * ppc + 1;
            double z0 = wd.y + (mid + 3) * ppc + 1;
            wd.mouseClicked(x0, z0, InputConstants.MOUSE_BUTTON_LEFT);
            wd.mouseDragged(x0 + 2 * ppc, z0, InputConstants.MOUSE_BUTTON_LEFT, 2 * ppc, 0);
            wd.mouseReleased(x0 + 2 * ppc, z0, InputConstants.MOUSE_BUTTON_LEFT);
        });
        int c2sApplied = waitFor(ctx, sp, 40, s -> TerritoryMask.applied > countsBefore[0]
                && town(s).closedZone.closedCount() > countsBefore[1]);
        check(c2sApplied >= 0, "live client brush drag on TerritoryMapScreen did not apply via C2S");
        ctx.runOnClient(mc -> ((TerritoryMapScreen) mc.gui.screen()).widget().setZoom(1));
        ctx.waitTicks(16);
        ctx.takeScreenshot("hh_t1_map");

        // Verify small RU (854x480) and small EN (854x480) label fits on both screens
        TestKit.setWindow(ctx, 854, 480);
        ctx.waitTicks(10);
        List<String> mapCutRuSmall = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TerritoryMapScreen ts ? ts.truncatedLabels() : List.of("not TerritoryMapScreen"));
        log("T1 TerritoryMapScreen RU 854x480 truncated=" + mapCutRuSmall);
        check(mapCutRuSmall.isEmpty(), "RU TerritoryMapScreen 854x480 has truncated labels: " + mapCutRuSmall);

        ctx.setScreen(() -> null);
        ctx.waitTicks(6);
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(6);
        List<String> thCutRuSmall = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("not TownHallScreen"));
        log("T1 TownHallScreen RU 854x480 truncated=" + thCutRuSmall);
        check(thCutRuSmall.isEmpty(), "RU TownHallScreen 854x480 has truncated labels: " + thCutRuSmall);

        TestKit.setLang(ctx, "en_us");
        TestKit.setWindow(ctx, 854, 480);
        ctx.waitTicks(6);
        List<String> thCutEnSmall = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("not TownHallScreen"));
        log("T1 TownHallScreen EN 854x480 truncated=" + thCutEnSmall);
        check(thCutEnSmall.isEmpty(), "EN TownHallScreen 854x480 has truncated labels: " + thCutEnSmall);

        TestKit.clickButtonKey(ctx, "gui.hearthholm.territory_map");
        ctx.waitForScreen(TerritoryMapScreen.class);
        ctx.waitTicks(14);
        List<String> mapCutEnSmall = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TerritoryMapScreen ts ? ts.truncatedLabels() : List.of("not TerritoryMapScreen"));
        log("T1 TerritoryMapScreen EN 854x480 truncated=" + mapCutEnSmall);
        check(mapCutEnSmall.isEmpty(), "EN TerritoryMapScreen 854x480 has truncated labels: " + mapCutEnSmall);

        ctx.setScreen(() -> null);
        sp.getServer().runOnServer(s -> {
            if (bedsTesterRef[0] != null) town(s).removeResident(bedsTesterRef[0].getUUID());
            discardAll(bedsTesterRef[0]);
            town(s).closedZone.clearAll();
            town(s).assignBeds();
        });

        log("T1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " -> " + String.join("; ", FAILS)));
        if (!FAILS.isEmpty()) throw new AssertionError("T1 fails=" + FAILS.size() + ": " + String.join("; ", FAILS));
    }
}
