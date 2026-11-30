package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.client.screen.OrdersScreen;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.ZoneMapScreen;
import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.locale.Language;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end Client GameTest for Wave 8 improvements &amp; bugfixes:
 * <ol>
 *   <li>Localization parity &amp; full Smithy catalog recipe verification (including Smithing upgrades);</li>
 *   <li>Cavalryman keeps a lead across shifts, ties mount to a fence near bed before sleeping, unties &amp; remounts at dawn;</li>
 *   <li>Settlers close wooden doors &amp; paired double palisade gates behind themselves (including adopted open barriers) while NEVER opening vanilla FenceGateBlocks;</li>
 *   <li>Farmer separate {@code seed_limit}, surplus seed composting via ComposterBlock and Bone Meal crop fertilization;</li>
 *   <li>Expanded Smithy Orders GUI with clean pagination indicator and zero truncated labels;</li>
 *   <li>Archer lowest target priority while melee defenders stand nearby, 6-block kiting from &lt;2.2-block threats, and Lv3+ full stealth + 50% translucency;</li>
 *   <li>Barracks wounded-fighter recovery fix: wounded hungry fighters exit RetreatGoal cleanly inside barracks, eat from chests, and heal above 70% HP (plus empty-pantry fallback).</li>
 * </ol>
 */
final class Wave8FixesAndFeaturesTest {
    private static final List<String> FAILS = new ArrayList<>();

    private Wave8FixesAndFeaturesTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("WAVE8 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static void flattenPad(ServerLevel sl, BlockPos center, int rx, int rz, int height) {
        for (int dx = -rx; dx <= rx; dx++) {
            for (int dz = -rz; dz <= rz; dz++) {
                sl.setBlock(center.offset(dx, -2, dz), Blocks.DIRT.defaultBlockState(), 2);
                sl.setBlock(center.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                for (int dy = 0; dy <= height; dy++) {
                    sl.setBlock(center.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
    }

    private static SettlerEntity spawnResident(ServerLevel sl, Settlement st, int nameIdx, boolean female,
                                               int presetIdx, Profession prof, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(
                nameIdx, female, Appearance.PRESETS.get(presetIdx).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1
        );
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void placeDoor(ServerLevel sl, BlockPos lower, Block doorBlock, Direction facing, DoorHingeSide hinge) {
        BlockState base = doorBlock.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HINGE, hinge)
                .setValue(DoorBlock.OPEN, false);
        sl.setBlock(lower, base.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 3);
        sl.setBlock(lower.above(), base.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
    }

    private static void placeBed(ServerLevel sl, BlockPos foot, Direction facing) {
        sl.setBlock(foot, Blocks.BED.red().defaultBlockState()
                .setValue(BedBlock.FACING, facing)
                .setValue(BedBlock.PART, BedPart.FOOT), 3);
        sl.setBlock(foot.relative(facing), Blocks.BED.red().defaultBlockState()
                .setValue(BedBlock.FACING, facing)
                .setValue(BedBlock.PART, BedPart.HEAD), 3);
    }

    private static void placeChest(ServerLevel sl, BlockPos pos, ItemStack... stacks) {
        sl.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
        if (sl.getBlockEntity(pos) instanceof Container c) {
            for (int i = 0; i < stacks.length && i < c.getContainerSize(); i++) {
                c.setItem(i, stacks[i]);
            }
        }
    }

    private static void aimCamera(ServerPlayer p, ServerLevel sl, double camX, double camY, double camZ,
                                  double targetX, double targetY, double targetZ) {
        double dx = targetX - camX, dz = targetZ - camZ, dy = targetY - (camY + 1.62);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        p.teleportTo(sl, camX, camY, camZ, Set.of(), yaw, pitch, false);
    }

    private static void cleanWorldShot(ClientGameTestContext ctx, TestSingleplayerContext sp, String name) {
        sp.getServer().runOnServer(s -> player(s).getInventory().setSelectedSlot(1));
        sp.getConnection().waitForChunksRender();
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.HIDDEN));
        ctx.waitTicks(4);
        ctx.takeScreenshot(name);
        ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.FULL));
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("WAVE8 FIXES & FEATURES TEST START");

        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        ctx.waitTicks(120);   // let initial recipe/reload toasts clear completely
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 2000");

        // =========================================================================
        // 0. Localization & Full Smithy Catalog Recipe Integrity
        // =========================================================================
        ctx.runOnClient(mc -> {
            Language lang = Language.getInstance();
            for (String k : List.of(
                    "option.hearthholm.seed_limit",
                    "option.hearthholm.seed_limit.tip",
                    "status.hearthholm.tethering_horse",
                    "status.hearthholm.fetching_lead",
                    "status.hearthholm.composting",
                    "status.hearthholm.fertilizing",
                    "gui.hearthholm.stealth.badge",
                    "gui.hearthholm.stealth.tip"
            )) {
                check(lang.has(k), "Missing Russian translation key: " + k);
            }
        });

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            List<String> uncraftable = new ArrayList<>();
            for (Item it : Workshop.SMITHY.catalog()) {
                if (Recipes.usable(sl, it, Workshop.SMITHY, true).isEmpty()) {
                    uncraftable.add(it.toString());
                }
            }
            check(uncraftable.isEmpty(), "Uncraftable items in Workshop.SMITHY: " + uncraftable);
            for (Item keyItem : List.of(
                    Items.IRON_INGOT, Items.COPPER_INGOT, Items.GOLD_INGOT, Items.NETHERITE_INGOT,
                    Items.DIAMOND_BLOCK, Items.ANVIL, Items.COPPER_PICKAXE, Items.IRON_SPEAR,
                    Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, Items.NETHERITE_CHESTPLATE, Items.MACE
            )) {
                check(!Recipes.usable(sl, keyItem, Workshop.SMITHY, true).isEmpty(),
                        "Smithy missing usable recipe for " + keyItem);
            }
            check(Workshop.SMITHY.catalog().size() > 14, "Smithy catalog should span multiple Orders pages");
            log("WAVE8 Smithy recipes checked: total=" + Workshop.SMITHY.catalog().size() + " uncraftable=" + uncraftable);
        });

        // =========================================================================
        // 1. Cavalryman Lead & Horse Tethering Before Sleep + Reclaim at Dawn
        // =========================================================================
        final BlockPos[] cavYardRef = new BlockPos[1];
        final BlockPos[] fenceRef = new BlockPos[1];
        final SettlerEntity[] cavRef = new SettlerEntity[1];
        final Horse[] horseRef = new Horse[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.alarm = false;
            BlockPos yard = O.offset(-14, 0, -24);
            cavYardRef[0] = yard;
            flattenPad(sl, yard, 7, 7, 6);

            // Porch shelter with bed & nearby oak fence tie-post
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    sl.setBlock(yard.offset(dx, -1, dz), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                }
            }
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    sl.setBlock(yard.offset(-2, dy, dz), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                }
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    sl.setBlock(yard.offset(dx, 3, dz), Blocks.SPRUCE_SLAB.defaultBlockState(), 2);
                }
            }
            BlockPos cavBed = yard.offset(0, 0, -1);
            placeBed(sl, cavBed, Direction.NORTH);
            sl.setBlock(yard.offset(-1, 2, 0), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST), 3);

            BlockPos fence = yard.offset(3, 0, 2);
            sl.setBlock(fence, Blocks.OAK_FENCE.defaultBlockState(), 3);
            sl.setBlock(fence.above(), Blocks.TORCH.defaultBlockState(), 3);
            fenceRef[0] = fence;

            SettlerEntity cav = spawnResident(sl, st, 2, false, 3, Professions.CAVALRYMAN, yard.offset(6, 0, 6));
            cav.record().bed = cavBed;
            cav.syncRecord();
            cav.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            cav.store(new ItemStack(Items.LEAD, 1));
            cavRef[0] = cav;

            // Verify end-of-shift & combat loot gear retention NEVER strips the Cavalryman's Lead
            check(io.github.operagtx.hearthholm.entity.ai.jobs.BaseJob.keepPlan(cav, cav.brain().job())[0] >= 1
                            && !io.github.operagtx.hearthholm.entity.ai.jobs.BaseJob.hasUnloadable(cav, cav.brain().job()),
                    "Cavalryman must keep his Lead in both shift-end unload and CombatGear retention");

            Horse horse = EntityTypes.HORSE.spawn(sl, yard.offset(6, 0, 6), EntitySpawnReason.SPAWN_ITEM_USE);
            horse.setPersistenceRequired();
            horse.setTamed(true);
            horse.setOwner(player(server));
            horse.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            horseRef[0] = horse;
            check(Cavalry.mount(cav, horse), "Cavalryman test setup must mount horse cleanly");
        });

        // Evening off-duty / tavern window (t = 12000, BEFORE bedtime 12600) -> Cavalryman must STILL tether before going to tavern/sleep!
        sp.getServer().runCommand("time set 12000");
        final boolean[] tetheredOk = {false};
        for (int i = 0; i < 80; i++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                SettlerEntity cav = cavRef[0];
                Horse h = horseRef[0];
                if (!cav.isPassenger() && cav.tetheredHorseId() != null && h.isLeashed()) {
                    tetheredOk[0] = true;
                }
            });
            if (tetheredOk[0]) break;
        }
        ctx.waitTicks(12);   // let dismounted cavalryman step beside/onto his bed for a cleaner shot
        sp.getServer().runOnServer(server -> {
            SettlerEntity cav = cavRef[0];
            Horse h = horseRef[0];
            log("WAVE8 C1 tether: tetheredOk=" + tetheredOk[0] + " leashed=" + h.isLeashed()
                    + " tetheredId=" + cav.tetheredHorseId() + " fence=" + cav.tetheredFencePos()
                    + " cavPos=" + cav.blockPosition().toShortString() + " status='" + cav.status().getString() + "'");
            check(tetheredOk[0], "Cavalryman must tie his horse to nearby fence before sleeping");
            check(h.isLeashed(), "Horse must remain leashed to fence while Cavalryman sleeps");

            BlockPos f = fenceRef[0];
            BlockPos yard = cavYardRef[0];
            aimCamera(player(server), server.overworld(),
                    yard.getX() + 5.6, yard.getY() + 0.9, yard.getZ() + 5.2,
                    (f.getX() + yard.getX() + 0.5) * 0.5, f.getY() + 0.8, (f.getZ() + yard.getZ()) * 0.5);
        });
        cleanWorldShot(ctx, sp, "hh_w8_01_cavalry_tether_world");

        // Morning -> Cavalryman wakes, unties own horse, reclaims Lead & remounts!
        sp.getServer().runCommand("time set 1000");
        final boolean[] remountedOk = {false};
        for (int i = 0; i < 70; i++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                SettlerEntity cav = cavRef[0];
                Horse h = horseRef[0];
                if (cav.isCavalryMounted() && cav.getVehicle() == h && !h.isLeashed() && cav.has(Items.LEAD)) {
                    remountedOk[0] = true;
                }
            });
            if (remountedOk[0]) break;
        }
        sp.getServer().runOnServer(server -> {
            SettlerEntity cav = cavRef[0];
            Horse h = horseRef[0];
            log("WAVE8 C1 morning: remountedOk=" + remountedOk[0] + " hasLead=" + cav.has(Items.LEAD)
                    + " leashed=" + h.isLeashed());
            check(remountedOk[0], "Cavalryman must untie horse, reclaim Lead, and remount in the morning");
            // Also verify CombatLoot doesn't strip Lead even if Cavalryman holds extra cobble loot
            cav.store(new ItemStack(Items.COBBLESTONE, 2));
            boolean keepsLeadOverCobble = false;
            int[] plan = io.github.operagtx.hearthholm.entity.ai.jobs.BaseJob.keepPlan(cav, cav.brain().job());
            for (int idx = 0; idx < cav.inventory().getContainerSize(); idx++) {
                if (cav.inventory().getItem(idx).is(Items.LEAD) && plan[idx] >= 1) keepsLeadOverCobble = true;
            }
            check(keepsLeadOverCobble, "BaseJob keepPlan must preserve Lead alongside mob/stone loot");
            stCleanup(server, cavRef[0]);
            horseRef[0].discard();
        });

        // =========================================================================
        // 2. Auto-Closing Doors & Paired Palisade Gates (+ Vanilla FenceGate Sealed)
        // =========================================================================
        final BlockPos[] woodDoorRef = new BlockPos[1];
        final BlockPos[] gateLeftRef = new BlockPos[1];
        final BlockPos[] gateRightRef = new BlockPos[1];
        final BlockPos[] vanillaGateRef = new BlockPos[1];
        final SettlerEntity[] walkerRef = new SettlerEntity[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            BlockPos base = O.offset(6, 0, -24);
            flattenPad(sl, base, 6, 7, 5);

            // Wooden doorway wall at dz=-2
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = 0; dy <= 2; dy++) {
                    if (dx != 0 || dy == 2) sl.setBlock(base.offset(dx, dy, -2), Blocks.OAK_PLANKS.defaultBlockState(), 3);
                }
            }
            BlockPos wDoor = base.offset(0, 0, -2);
            placeDoor(sl, wDoor, Blocks.OAK_DOOR, Direction.SOUTH, DoorHingeSide.LEFT);
            woodDoorRef[0] = wDoor;

            // Paired double Palisade Gate wall at dz=+2
            for (int dx = -3; dx <= 3; dx++) {
                if (dx == 0 || dx == 1) continue;
                for (int dy = 0; dy <= 1; dy++) sl.setBlock(base.offset(dx, dy, 2), ModBlocks.PALISADE.defaultBlockState(), 3);
            }
            BlockPos gLeft = base.offset(0, 0, 2);
            BlockPos gRight = base.offset(1, 0, 2);
            placeDoor(sl, gLeft, ModBlocks.PALISADE_GATE, Direction.SOUTH, DoorHingeSide.RIGHT);
            placeDoor(sl, gRight, ModBlocks.PALISADE_GATE, Direction.SOUTH, DoorHingeSide.LEFT);
            gateLeftRef[0] = gLeft;
            gateRightRef[0] = gRight;

            // Adjacent sealed pen with vanilla Oak Fence Gate (strict Rule 4: never opened by NPC)
            for (int dx = 3; dx <= 6; dx++) {
                sl.setBlock(base.offset(dx, 0, -2), Blocks.OAK_FENCE.defaultBlockState(), 3);
                sl.setBlock(base.offset(dx, 0, 1), Blocks.OAK_FENCE.defaultBlockState(), 3);
            }
            BlockPos vGate = base.offset(4, 0, -2);
            sl.setBlock(vGate, Blocks.OAK_FENCE_GATE.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, Direction.SOUTH)
                    .setValue(FenceGateBlock.OPEN, false), 3);
            vanillaGateRef[0] = vGate;

            SettlerEntity walker = spawnResident(sl, st, 5, true, 1, Professions.UNEMPLOYED, base.offset(0, 0, -5));
            walkerRef[0] = walker;
            walker.getNavigation().moveTo(base.getX() + 0.5, base.getY(), base.getZ() + 5.5, 1.0);
        });

        final boolean[] sawWoodOpen = {false}, sawPalisadeOpen = {false};
        for (int i = 0; i < 60; i++) {
            ctx.waitTicks(4);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                SettlerEntity w = walkerRef[0];
                BlockPos dest = O.offset(6, 0, -18);
                if (w.getNavigation().isDone() && w.blockPosition().distSqr(dest) > 4) {
                    w.getNavigation().moveTo(dest.getX() + 0.5, dest.getY(), dest.getZ() + 0.5, 1.0);
                }
                if (sl.getBlockState(woodDoorRef[0]).getValue(DoorBlock.OPEN)) sawWoodOpen[0] = true;
                if (sl.getBlockState(gateLeftRef[0]).getValue(DoorBlock.OPEN)
                        && sl.getBlockState(gateRightRef[0]).getValue(DoorBlock.OPEN)) {
                    sawPalisadeOpen[0] = true;
                }
            });
        }
        ctx.waitTicks(30);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            boolean woodClosed = !sl.getBlockState(woodDoorRef[0]).getValue(DoorBlock.OPEN);
            boolean gLClosed = !sl.getBlockState(gateLeftRef[0]).getValue(DoorBlock.OPEN);
            boolean gRClosed = !sl.getBlockState(gateRightRef[0]).getValue(DoorBlock.OPEN);
            boolean vanillaStillClosed = !sl.getBlockState(vanillaGateRef[0]).getValue(FenceGateBlock.OPEN);
            log("WAVE8 C2 doors: sawWoodOpen=" + sawWoodOpen[0] + " woodClosed=" + woodClosed
                    + " sawPalisadeOpen=" + sawPalisadeOpen[0] + " pairClosed=" + (gLClosed && gRClosed)
                    + " vanillaClosed=" + vanillaStillClosed);
            check(sawWoodOpen[0] && woodClosed, "Wooden door must open for settler and close behind him");
            check(sawPalisadeOpen[0] && gLClosed && gRClosed, "Paired double palisade gates must both open and close behind settler");
            check(vanillaStillClosed, "Vanilla FenceGateBlock must remain strictly closed");

            // Test adopting & closing an ALREADY-OPEN wooden door when a settler passes through
            ((DoorBlock) Blocks.OAK_DOOR).setOpen(null, sl, sl.getBlockState(woodDoorRef[0]), woodDoorRef[0], true);
            SettlerEntity w = walkerRef[0];
            BlockPos northTarget = O.offset(6, 0, -29);
            w.getNavigation().moveTo(northTarget.getX() + 0.5, northTarget.getY(), northTarget.getZ() + 0.5, 1.0);
        });
        for (int i = 0; i < 80; i++) {
            ctx.waitTicks(4);
            boolean done = sp.getServer().computeOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlerEntity w = walkerRef[0];
                BlockPos northTarget = O.offset(6, 0, -29);
                if (w.getNavigation().isDone() && w.blockPosition().distSqr(northTarget) > 4) {
                    w.getNavigation().moveTo(northTarget.getX() + 0.5, northTarget.getY(), northTarget.getZ() + 0.5, 1.0);
                }
                boolean wOpen = sl.getBlockState(woodDoorRef[0]).getValue(DoorBlock.OPEN);
                boolean gLOpen = sl.getBlockState(gateLeftRef[0]).getValue(DoorBlock.OPEN);
                boolean gROpen = sl.getBlockState(gateRightRef[0]).getValue(DoorBlock.OPEN);
                return !wOpen && !gLOpen && !gROpen && w.blockPosition().getZ() <= northTarget.getZ() + 2;
            });
            if (done) break;
        }
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity w = walkerRef[0];
            w.getNavigation().stop();
            w.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 6, false, false));

            boolean woodOpen = sl.getBlockState(woodDoorRef[0]).getValue(DoorBlock.OPEN);
            boolean gateLeftOpen = sl.getBlockState(gateLeftRef[0]).getValue(DoorBlock.OPEN);
            boolean gateRightOpen = sl.getBlockState(gateRightRef[0]).getValue(DoorBlock.OPEN);
            boolean vanillaOpen = sl.getBlockState(vanillaGateRef[0]).getValue(FenceGateBlock.OPEN);
            log("WAVE8 C2 pre-shot state: woodOpen=" + woodOpen + " gateLeftOpen=" + gateLeftOpen
                    + " gateRightOpen=" + gateRightOpen + " vanillaOpen=" + vanillaOpen);
            check(!woodOpen, "Already-open wooden door passed by settler must be adopted and closed behind him");
            check(!gateLeftOpen && !gateRightOpen, "Paired double palisade gates must remain closed on return");
            check(!vanillaOpen, "Vanilla FenceGateBlock must remain strictly closed before shot");

            BlockPos base = O.offset(6, 0, -24);
            aimCamera(player(server), sl,
                    base.getX() + 1.0, base.getY() + 2.1, base.getZ() + 7.2,
                    base.getX() + 1.0, base.getY() + 1.0, base.getZ() + 1.2);
        });
        cleanWorldShot(ctx, sp, "hh_w8_02_doors_closed_world");
        // wave S1: the old check read the doors in ONE tick right after the screenshot and failed when the (slowed) settler was just passing a door.
        // A door may be open while someone walks through it; what must hold is that everything is closed again shortly after (poll up to 400 ticks).
        for (int i = 0; i < 80; i++) {
            boolean allClosed = sp.getServer().computeOnServer(s -> {
                ServerLevel sl = s.overworld();
                return !sl.getBlockState(woodDoorRef[0]).getValue(DoorBlock.OPEN) && !sl.getBlockState(gateLeftRef[0]).getValue(DoorBlock.OPEN)
                        && !sl.getBlockState(gateRightRef[0]).getValue(DoorBlock.OPEN);
            });
            if (allClosed) break;
            ctx.waitTicks(5);
        }
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            boolean woodOpen = sl.getBlockState(woodDoorRef[0]).getValue(DoorBlock.OPEN);
            boolean gateLeftOpen = sl.getBlockState(gateLeftRef[0]).getValue(DoorBlock.OPEN);
            boolean gateRightOpen = sl.getBlockState(gateRightRef[0]).getValue(DoorBlock.OPEN);
            boolean vanillaOpen = sl.getBlockState(vanillaGateRef[0]).getValue(FenceGateBlock.OPEN);
            log("WAVE8 C2 post-shot state: woodOpen=" + woodOpen + " gateLeftOpen=" + gateLeftOpen
                    + " gateRightOpen=" + gateRightOpen + " vanillaOpen=" + vanillaOpen);
            check(!woodOpen && !gateLeftOpen && !gateRightOpen && !vanillaOpen,
                    "All doors and gates must be closed again shortly after the capture (polled, a passing settler may hold one open for a moment)");
            stCleanup(server, walkerRef[0]);
        });

        // =========================================================================
        // 3. Farmer Batched Composter Priority, seed_limit & Bone Meal Fertilization
        // =========================================================================
        final BlockPos[] composterRef = new BlockPos[1];
        final BlockPos[] cropRef = new BlockPos[1];
        final BlockPos[] ripeCropRef = new BlockPos[1];
        final SettlerEntity[] farmerRef = new SettlerEntity[1];
        final int[] seedCapSaved = {Balance.SEED_STORAGE_CAP};

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            flattenPad(sl, FARM, 5, 5, 4);
            sl.setBlock(FARM, ModBlocks.FARM_MARKER.defaultBlockState().setValue(io.github.operagtx.hearthholm.block.HorizontalBlock.FACING, Direction.SOUTH), 3);
            SettlementService.onWorkSitePlaced(sl, FARM, player(server));

            BlockPos chest = FARM.west();
            placeChest(sl, chest, new ItemStack(Items.WHEAT_SEEDS, 16));

            BlockPos composter = FARM.east();
            sl.setBlock(composter, Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, 4), 3);
            composterRef[0] = composter;

            BlockPos water = FARM.south(2);
            sl.setBlock(water.below(), Blocks.WATER.defaultBlockState(), 3);
            BlockPos crop = FARM.offset(1, 0, 2);
            sl.setBlock(crop.below(), Blocks.FARMLAND.defaultBlockState(), 3);
            sl.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
            cropRef[0] = crop;

            BlockPos ripe = FARM.offset(-1, 0, 2);
            sl.setBlock(ripe.below(), Blocks.FARMLAND.defaultBlockState(), 3);
            sl.setBlock(ripe, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 3);
            ripeCropRef[0] = ripe;

            if (sl.getBlockEntity(FARM) instanceof WorkSiteBlockEntity be) {
                check(be.option("seed_limit") == 64, "Farm marker default seed_limit (the planting reserve) must be 64 (wave S1)");
                be.setOption("seed_limit", 16);
                check(be.option("seed_limit") == 16, "Farm marker seed_limit should update independently to 16");
            }
            // wave S1: seeds above the reserve are composted only when the warehouse cannot take them (storage cap reached): simulate a full seed store
            seedCapSaved[0] = Balance.SEED_STORAGE_CAP;
            Balance.SEED_STORAGE_CAP = 0;

            SettlerEntity farmer = spawnResident(sl, st, 7, true, 0, Professions.FARMER, FARM.north());
            farmer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_HOE));
            farmer.store(new ItemStack(Items.WHEAT_SEEDS, 64));
            farmerRef[0] = farmer;
        });

        // Open Farm ZoneMapScreen -> verify seed_limit UI & zero truncation -> Screenshot 3
        sp.getServer().runOnServer(server -> SettlementService.openWorkSite(player(server), FARM));
        ctx.waitForScreen(ZoneMapScreen.class);
        ctx.waitTicks(12);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof ZoneMapScreen zs) {
                check(zs.truncatedLabels().isEmpty(), "Farm ZoneMapScreen truncated labels: " + zs.truncatedLabels());
            } else {
                fail("Expected ZoneMapScreen to open for Farm marker");
            }
        });
        ctx.takeScreenshot("hh_w8_03_farmer_seed_limit_gui");
        ctx.setScreen(() -> null);

        // Let farmer prioritize batched seed composting FIRST, then fertilize young wheat and harvest ripe wheat -> Screenshot 4
        final boolean[] compostedFirstOk = {false}, sawBatchCompost = {false}, fertilizedOk = {false}, harvestedRipeOk = {false}, drainedBatch = {false};
        for (int i = 0; i < 160; i++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                SettlerEntity f = farmerRef[0];
                int pocketSeeds = f.count(st -> st.is(Items.WHEAT_SEEDS));
                int chestSeeds = sl.getBlockEntity(FARM.west()) instanceof Container c
                        ? Storage.count(List.of(c), st -> st.is(Items.WHEAT_SEEDS)) : 0;
                int totalSeeds = pocketSeeds + chestSeeds;
                BlockState ripeState = sl.getBlockState(ripeCropRef[0]);
                boolean ripeStillStanding = ripeState.getBlock() instanceof CropBlock cb && cb.isMaxAge(ripeState);
                if (totalSeeds < 80 && !sawBatchCompost[0]) {
                    sawBatchCompost[0] = true;
                    if (ripeStillStanding) compostedFirstOk[0] = true;
                }
                if (totalSeeds <= 40) drainedBatch[0] = true;
                if (!ripeStillStanding) harvestedRipeOk[0] = true;
                BlockState cs = sl.getBlockState(cropRef[0]);
                if (cs.getBlock() instanceof CropBlock && cs.getValue(CropBlock.AGE) > 0) {
                    fertilizedOk[0] = true;
                }
            });
            if (sawBatchCompost[0] && drainedBatch[0] && fertilizedOk[0] && harvestedRipeOk[0]) break;
        }
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity f = farmerRef[0];
            int pocketSeeds = f.count(st -> st.is(Items.WHEAT_SEEDS));
            int chestSeeds = sl.getBlockEntity(FARM.west()) instanceof Container c
                    ? Storage.count(List.of(c), st -> st.is(Items.WHEAT_SEEDS)) : 0;
            int totalSeeds = pocketSeeds + chestSeeds;
            log("WAVE8 C3 farmer: pocketSeeds=" + pocketSeeds + " chestSeeds=" + chestSeeds
                    + " totalSeeds=" + totalSeeds + " compostedFirst=" + compostedFirstOk[0]
                    + " fertilized=" + fertilizedOk[0] + " harvestedRipe=" + harvestedRipeOk[0]
                    + " status='" + f.status().getString() + "'");
            check(sawBatchCompost[0] && compostedFirstOk[0],
                    "Farmer must prioritize batched seed composting BEFORE chopping ripe wheat");
            check(totalSeeds <= 40, "Farmer batched composting should drain bulk surplus seeds toward seed_limit (got total=" + totalSeeds + ")");
            check(fertilizedOk[0], "Farmer must apply harvested Bone Meal onto immature wheat crops");
            check(harvestedRipeOk[0], "Farmer must proceed to harvest ripe wheat once composting/fertilizing is done");

            aimCamera(player(server), server.overworld(),
                    FARM.getX() + 3.8, FARM.getY() + 1.3, FARM.getZ() - 2.6,
                    FARM.getX() + 0.8, FARM.getY() + 0.6, FARM.getZ() + 0.9);
        });
        cleanWorldShot(ctx, sp, "hh_w8_04_farmer_composter_world");
        sp.getServer().runOnServer(server -> { Balance.SEED_STORAGE_CAP = seedCapSaved[0]; stCleanup(server, farmerRef[0]); });

        // =========================================================================
        // 4. OrdersScreen on Expanded Smithy Tab (Pagination + Zero Truncation)
        // =========================================================================
        sp.getServer().runOnServer(server -> SettlementService.openOrders(player(server), BOARD));
        ctx.waitForScreen(OrdersScreen.class);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof OrdersScreen os) {
                os.selectTab(Workshop.SMITHY);
            } else {
                fail("OrdersScreen failed to open");
            }
        });
        ctx.waitTicks(12);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof OrdersScreen os) {
                check(os.truncatedLabels().isEmpty(), "Smithy OrdersScreen truncated labels: " + os.truncatedLabels());
            }
        });
        ctx.takeScreenshot("hh_w8_05_smithy_catalog_gui");
        ctx.setScreen(() -> null);

        // =========================================================================
        // 5. Archer Priority, 6-Block Kiting & Lv3 Stealth (+ 50% Translucency GUI)
        // =========================================================================
        final BlockPos[] arenaRef = new BlockPos[1];
        final SettlerEntity[] archerRef = new SettlerEntity[1];
        final SettlerEntity[] warriorRef = new SettlerEntity[1];
        final Zombie[] zombieRef = new Zombie[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            BlockPos arena = O.offset(-14, 0, 22);
            arenaRef[0] = arena;
            flattenPad(sl, arena, 10, 10, 5);

            // 5a: Lv1 Archer closer (6 blocks) vs Warrior further (12 blocks) -> Zombie chooses Warrior!
            SettlerEntity archer = spawnResident(sl, st, 9, false, 2, Professions.ARCHER, arena);
            archer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            archer.store(new ItemStack(Items.ARROW, 32));
            archerRef[0] = archer;

            SettlerEntity warrior = spawnResident(sl, st, 11, false, 4, Professions.WARRIOR, arena.east(12));
            warrior.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            warriorRef[0] = warrior;

            Zombie z = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            z.snapTo(arena.getX() + 6.5, arena.getY(), arena.getZ() + 0.5, 90f, 0f);
            sl.addFreshEntity(z);
            z.setTarget(archer);   // direct attempt to target Archer must redirect to nearby Warrior!
            zombieRef[0] = z;

            check(z.getTarget() == warrior, "Hostile mob must prioritize Warrior defender over nearby Lv1 Archer");
            log("WAVE8 C5a target priority verified: redirected from closer Archer to Warrior");

            // 5b: Remove Warrior -> now Lv1 Archer can be targeted, and when Zombie comes <2 blocks, Archer kites to >= 5.5 blocks!
            stCleanup(server, warrior);
            z.setTarget(null);
            check(z.canAttack(archer), "Lv1 Archer with no other defenders nearby can be targeted");
            z.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200, 3, false, false));
            archer.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 3, false, false));
            z.snapTo(arena.getX() + 1.5, arena.getY(), arena.getZ() + 0.5, 90f, 0f);
            archer.setTarget(z);
        });

        final double[] maxKiteDist = {0.0};
        for (int i = 0; i < 30; i++) {
            ctx.waitTicks(3);
            sp.getServer().runOnServer(server -> {
                double d = archerRef[0].distanceTo(zombieRef[0]);
                if (d > maxKiteDist[0]) maxKiteDist[0] = d;
            });
            if (maxKiteDist[0] >= 5.5) break;
        }
        sp.getServer().runOnServer(server -> {
            log("WAVE8 C5b kite distance: maxDist=" + String.format("%.2f", maxKiteDist[0]));
            check(maxKiteDist[0] >= 5.5, "Archer must kite ~6 blocks away when enemy closes within 2 blocks (got " + maxKiteDist[0] + ")");

            // 5c: Promote Archer to Level 3 -> full Stealth + 50% translucency, mobs completely ignore!
            SettlerEntity a = archerRef[0];
            a.setXp(Professions.ARCHER.id(), Balance.LEVEL_XP[Balance.ARCHER_STEALTH_LEVEL - 1]);
            a.refreshCombatStats();
            a.snapTo(arenaRef[0].getX() + 0.5, arenaRef[0].getY(), arenaRef[0].getZ() + 0.5, 180f, 0f);
            a.setTarget(null);
            a.getNavigation().stop();

            Zombie z = zombieRef[0];
            z.setTarget(null);
            z.clearFire();
            z.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            z.snapTo(arenaRef[0].getX() - 2.2, arenaRef[0].getY(), arenaRef[0].getZ() + 1.2, -60f, 0f);
            z.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 400, 5, false, false));
            z.setTarget(a);   // must reject!

            AshbornEntity ash = ModEntities.ASH_RAIDER.create(server.overworld(), EntitySpawnReason.COMMAND);
            ash.snapTo(arenaRef[0].getX() + 2.6, arenaRef[0].getY(), arenaRef[0].getZ() + 1.2, 60f, 0f);
            server.overworld().addFreshEntity(ash);
            ash.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 400, 5, false, false));
            ash.setTarget(a);

            check(a.isArcherStealthed() && a.isStealthed(), "Lv3 Archer must report isStealthed()=true");
            check(!z.canAttack(a) && z.getTarget() == null, "Zombie must completely ignore Lv3 stealthed Archer");
            check(!ash.canAttack(a) && ash.getTarget() == null, "Ashborn must completely ignore Lv3 stealthed Archer");

            BlockPos ar = arenaRef[0];
            aimCamera(player(server), server.overworld(),
                    ar.getX() + 0.5, ar.getY() + 0.3, ar.getZ() + 5.0,
                    ar.getX() + 0.5, ar.getY() + 1.1, ar.getZ() + 0.5);
        });
        cleanWorldShot(ctx, sp, "hh_w8_06_archer_stealth_world");

        // Verify Lv3 Archer SettlerScreen badge & zero truncation -> Screenshot 7
        sp.getServer().runOnServer(server -> SettlementService.openSettler(player(server), archerRef[0]));
        ctx.waitForScreen(SettlerScreen.class);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof SettlerScreen ss) {
                check(ss.truncatedLabels().isEmpty(), "Stealthed Archer SettlerScreen truncated labels: " + ss.truncatedLabels());
            } else {
                fail("SettlerScreen failed to open for Lv3 Archer");
            }
        });
        ctx.takeScreenshot("hh_w8_07_archer_stealth_gui");
        ctx.setScreen(() -> null);
        sp.getServer().runOnServer(server -> {
            zombieRef[0].discard();
            for (AshbornEntity ash : server.overworld().getEntitiesOfClass(AshbornEntity.class, archerRef[0].getBoundingBox().inflate(12))) {
                ash.discard();
            }
            stCleanup(server, archerRef[0]);
        });

        // =========================================================================
        // 6. Barracks Wounded-Fighter Deadlock Fix (Eat + Fast Heal + Hungry Fallback)
        // =========================================================================
        final BlockPos[] barracksRef = new BlockPos[1];
        final SettlerEntity[] woundedRef = new SettlerEntity[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            BlockPos bar = O.offset(22, 0, -4);
            barracksRef[0] = bar;
            flattenPad(sl, bar, 5, 5, 6);

            // Enclosed bright spacious barracks room (7x5x7) near the warehouse so Eat + Barracks flow fast and clearly
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    sl.setBlock(bar.offset(dx, -1, dz), Blocks.STONE_BRICKS.defaultBlockState(), 2);
                    sl.setBlock(bar.offset(dx, 4, dz), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                    boolean edge = dx == -3 || dx == 3 || dz == -3 || dz == 3;
                    if (edge) {
                        for (int dy = 0; dy <= 3; dy++) {
                            if (dx == 0 && dz == 3 && (dy == 0 || dy == 1)) continue;
                            sl.setBlock(bar.offset(dx, dy, dz), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                        }
                    }
                }
            }
            placeDoor(sl, bar.offset(0, 0, 3), Blocks.OAK_DOOR, Direction.SOUTH, DoorHingeSide.LEFT);
            placeBed(sl, bar.offset(-1, 0, -2), Direction.NORTH);
            sl.setBlock(bar.offset(-2, 2, -2), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(bar.offset(0, 2, -2), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(bar.offset(2, 2, -2), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);

            BlockPos rack = bar.offset(2, 0, 0);
            sl.setBlock(rack, ModBlocks.WEAPON_RACK.defaultBlockState(), 3);
            SettlementService.onWorkshopPlaced(sl, rack, player(server));
            placeChest(sl, bar.offset(-2, 0, 1), new ItemStack(Items.BREAD, 16));
            st.rescan(sl);

            SettlerEntity w = spawnResident(sl, st, 12, false, 1, Professions.WARRIOR, bar.offset(0, 0, 5));
            w.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            w.setHealth(4.0f);   // ~10% HP -> triggers retreat (<30%)
            w.setFood(2.0f);     // BELOW old >4 starvation heal lock!
            woundedRef[0] = w;
            check(w.barracksSpot() != null, "Barracks room must register cleanly for wounded Warrior");
        });

        final boolean[] ateFood = {false}, healed70 = {false};
        for (int i = 0; i < 180; i++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                SettlerEntity w = woundedRef[0];
                if (w.food() > 4f) ateFood[0] = true;
                if (w.getHealth() >= w.getMaxHealth() * 0.7f) healed70[0] = true;
            });
            if (ateFood[0] && healed70[0]) break;
        }
        sp.getServer().runOnServer(server -> {
            SettlerEntity w = woundedRef[0];
            log("WAVE8 C6 barracks: ateFood=" + ateFood[0] + " healed70=" + healed70[0]
                    + " food=" + w.food() + " hp=" + w.getHealth() + "/" + w.getMaxHealth()
                    + " status='" + w.status().getString() + "'");
            check(ateFood[0], "Wounded hungry warrior must yield RetreatGoal inside barracks and eat food");
            check(healed70[0], "Wounded warrior in barracks must heal back above 70% HP instead of freezing");

            // Also verify empty-pantry hungry healing fallback (food=0 inside barracks still heals!)
            BlockPos bar = barracksRef[0];
            w.snapTo(bar.getX() + 1.0, bar.getY(), bar.getZ() + 0.5, 200f, 0f);
            w.getNavigation().stop();
            w.setHealth(6.0f);
            w.setFood(0.0f);
            if (server.overworld().getBlockEntity(O.offset(11, 0, 2)) instanceof Container wc) {
                for (int i = 0; i < wc.getContainerSize(); i++) {
                    if (wc.getItem(i).is(Items.BREAD)) wc.setItem(i, ItemStack.EMPTY);
                }
            }
        });
        ctx.waitTicks(65);
        sp.getServer().runOnServer(server -> {
            SettlerEntity w = woundedRef[0];
            check(w.getHealth() > 6.0f, "Hungry warrior inside barracks (food=0) must still steadily heal via fallback");
            if (server.overworld().getBlockEntity(O.offset(11, 0, 2)) instanceof Container wc) {
                wc.setItem(0, new ItemStack(Items.BREAD, 64));
                wc.setItem(1, new ItemStack(Items.BREAD, 64));
            }
            BlockPos bar = barracksRef[0];
            w.snapTo(bar.getX() + 0.8, bar.getY(), bar.getZ() + 0.2, 210f, 0f);
            aimCamera(player(server), server.overworld(),
                    bar.getX() - 1.8, bar.getY() + 0.4, bar.getZ() + 2.2,
                    bar.getX() + 1.1, bar.getY() + 0.9, bar.getZ() - 0.5);
        });
        cleanWorldShot(ctx, sp, "hh_w8_08_barracks_recovery_world");
        sp.getServer().runOnServer(server -> stCleanup(server, woundedRef[0]));

        log("WAVE8 FIXES & FEATURES RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("Wave8FixesAndFeaturesTest failed: " + FAILS);
        }
    }

    private static void stCleanup(net.minecraft.server.MinecraftServer server, SettlerEntity e) {
        if (e == null) return;
        Settlement st = town(server);
        if (st != null) st.removeResident(e.getUUID());
        e.discard();
    }
}
