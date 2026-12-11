package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshArcherEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.world.fort.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;

import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave G2 Client GameTest:
 * Safety rejection of player builds, camp placement + garrison + loot, fort raid link + towers + captain +
 * fort_map tracking, clearing (+25 renown, chronicle, raid link reset), cage gate + prisoner rescue,
 * outpost banner swap + -25% raid strength + tribute shards + no respawn, and FortStorage CODEC persistence.
 */
final class WaveG2Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveG2Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("G2 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int waited = 0; waited <= maxTicks; waited += 10) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return waited;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    private static void ensureFreeBeds(ServerLevel sl, Settlement s, int minFree) {
        int have = s.freeBeds();
        if (have >= minFree) return;
        BlockPos pad = O.offset(-10, 0, 10);
        for (int i = 0; i < (minFree - have + 1); i++) {
            BlockPos foot = pad.offset(i * 2, 0, 0);
            BlockPos head = foot.south();
            sl.setBlock(foot.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            sl.setBlock(head.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            sl.setBlock(foot, Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.FOOT), 3);
            sl.setBlock(head, Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.HEAD), 3);
        }
        s.rescan(sl);
    }

    private static int countChestItems(ServerLevel sl, FortData fort, boolean onlyShards) {
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(fort.kind.id());
        if (bp == null || meta == null) return 0;
        int sum = 0;
        for (JsonElement el : meta.getAsJsonArray("chests")) {
            JsonArray arr = el.getAsJsonObject().getAsJsonArray("pos");
            BlockPos cp = bp.toWorld(fort.stake, fort.facing, arr.get(0).getAsInt(), arr.get(1).getAsInt(), arr.get(2).getAsInt());
            if (sl.getBlockEntity(cp) instanceof Container c) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    ItemStack st = c.getItem(i);
                    if (st.isEmpty()) continue;
                    if (!onlyShards || st.is(ModItems.RIFT_SHARD)) sum += st.getCount();
                }
            }
        }
        return sum;
    }

    private static void killMember(ServerLevel sl, ServerPlayer killer, AshbornEntity mob) {
        mob.hurtServer(sl, sl.damageSources().playerAttack(killer), 9999f);
        if (mob.isAlive()) mob.kill(sl);
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("G2 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");

        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("title @a clear");
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.setGameMode(GameType.CREATIVE);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            look(p, O.getX() + 0.5, O.getY(), O.getZ() + 0.5, O.getX() + 5, O.getY(), O.getZ());
            Settlement st = SettlementService.manager(s.overworld()).at(s.overworld().dimension(), DESK);
            if (st != null) ensureFreeBeds(s.overworld(), st, 4);
        });
        sp.getConnection().waitForChunksRender();

        // 1. Safety rejection: non-natural planks in footprint
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            BlockPos unsafe = O.offset(30, 0, 140);
            sl.getChunk(unsafe.getX() >> 4, unsafe.getZ() >> 4);
            BlockPos blocker = unsafe.offset(0, 0, 5);
            sl.setBlock(blocker, Blocks.OAK_PLANKS.defaultBlockState(), 3);
            check(!FortPlacer.canPlaceAt(sl, FortKind.CAMP, unsafe, Direction.SOUTH, false),
                    "canPlaceAt rejected footprint containing oak_planks");
            check(FortPlacer.placeAt(sl, FortKind.CAMP, unsafe, Direction.SOUTH, true, false) == null,
                    "placeAt rejected footprint containing oak_planks");
            sl.setBlock(blocker, Blocks.AIR.defaultBlockState(), 3);
        });

        // 2. Place ash_camp far (>48) from player -> check chests & deferred spawn
        UUID[] campId = {null};
        BlockPos campStake = O.offset(-10, 0, -90);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            FortData camp = FortPlacer.placeAt(sl, FortKind.CAMP, campStake, Direction.SOUTH, true, false);
            check(camp != null, "ash_camp placed cleanly on flat ground");
            if (camp != null) {
                campId[0] = camp.id;
                check(countChestItems(sl, camp, false) > 0, "camp chest has loot items");
                check(countChestItems(sl, camp, true) >= 1, "camp chest has rift shards");
                check(!camp.isGarrisonSpawned(), "camp garrison waits until player approaches");
                look(player(s), camp.center.getX() - 8.5, camp.center.getY() + 6.5, camp.center.getZ() - 10.5,
                        camp.center.getX() + 0.5, camp.center.getY() + 1.5, camp.center.getZ() + 0.5);
            }
        });
        sp.getConnection().waitForChunksRender();
        int campWait = waitFor(ctx, sp, 100, s -> {
            FortData c = FortStorage.get(s).byId(campId[0]);
            return c != null && c.isGarrisonSpawned() && !c.garrisonIds.isEmpty();
        });
        check(campWait >= 0, "camp garrison spawned on approach (waited=" + campWait + ")");

        // Freeze camp mob movement briefly just for clean centered framing, then shoot hh_g2_01_camp
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_g2_01_camp");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        // Clear the camp and discard leftover camp raiders so only the upcoming ash_fort is active
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            FortData camp = FortStorage.get(s).byId(campId[0]);
            if (camp != null) {
                ServerPlayer p = player(s);
                for (UUID id : List.copyOf(camp.garrisonIds)) {
                    if (sl.getEntity(id) instanceof AshbornEntity a && a.isAlive()) killMember(sl, p, a);
                }
                check(camp.isCleared(), "camp cleared when raiders defeated");
                look(p, O.getX() + 0.5, O.getY(), O.getZ() + 0.5, O.getX() + 5, O.getY(), O.getZ());
            }
        });

        // 3. Place ash_fort within 400 blocks of settlement, check raid link & fort_map far -> near
        UUID[] fortId = {null};
        int[] baseStrength = {0};
        int[] baseRenown = {0};
        BlockPos fortStake = O.offset(120, 0, 60);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = SettlementService.manager(sl).at(sl.dimension(), DESK);
            check(st != null, "settlement exists");
            baseStrength[0] = Threats.strength(sl, st);
            baseRenown[0] = st.renown;

            FortData fort = FortPlacer.placeAt(sl, FortKind.FORT, fortStake, Direction.SOUTH, true, false);
            check(fort != null, "ash_fort placed cleanly on flat ground");
            if (fort != null) {
                fortId[0] = fort.id;
                check(countChestItems(sl, fort, false) >= 5, "fort + captain chests filled");
                check(countChestItems(sl, fort, true) >= 8, "fort + captain chests have rift shards (got " + countChestItems(sl, fort, true) + ")");
                check(!fort.isGarrisonSpawned(), "fort garrison does not spawn while player is >48 away");

                int boosted = Threats.strength(sl, st);
                check(boosted == baseStrength[0] + Balance.FORT_RAID_BONUS_RAIDER,
                        "uncleared fort within 400 blocks adds +" + Balance.FORT_RAID_BONUS_RAIDER + " raid strength (" + baseStrength[0] + " -> " + boosted + ")");
                OptionalInt dirOverride = FortManager.raidDirectionOverride(sl, st);
                check(dirOverride.isPresent() && dirOverride.getAsInt() == Threats.dirOf(st.center, fort.center),
                        "raid direction shifts toward fort within 400 blocks");

                // Test fort_map from afar
                ServerPlayer p = player(s);
                ItemStack map = new ItemStack(ModItems.FORT_MAP);
                p.setItemInHand(InteractionHand.MAIN_HAND, map);
                map.use(sl, p, InteractionHand.MAIN_HAND);
                check(FortManager.trailCount() > 0, "fort_map spawned particle trail when used from afar");
                check(!fort.isFound(), "fort not yet marked found from >40 blocks away");
                p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(map));

                // Move close (<40 blocks) so garrison spawns and fort_map marks it found
                look(p, fort.center.getX() - 18.0, fort.center.getY() + 16.0, fort.center.getZ() - 24.0,
                        fort.center.getX() + 0.5, fort.center.getY() + 1.0, fort.center.getZ() + 0.5);
                map.use(sl, p, InteractionHand.MAIN_HAND);
                check(fort.isFound(), "fort_map marks fort as found within 40 blocks");
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            }
        });
        sp.getConnection().waitForChunksRender();

        int fortWait = waitFor(ctx, sp, 100, s -> {
            FortData f = FortStorage.get(s).byId(fortId[0]);
            return f != null && f.isGarrisonSpawned() && f.garrisonIds.size() >= 8;
        });
        check(fortWait >= 0, "fort garrison + archers + captain spawned (waited=" + fortWait + ")");

        // Check archers on towers, captain in tent, prisoners in cage
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            FortData f = FortStorage.get(s).byId(fortId[0]);
            if (f != null) {
                int archersHigh = 0, caps = 0;
                String capTag = FortGarrison.TAG_CAPTAIN + f.id;
                for (UUID id : f.garrisonIds) {
                    if (sl.getEntity(id) instanceof AshbornEntity a) {
                        if (a instanceof AshArcherEntity && a.getBlockY() >= f.stake.getY() + 4) archersHigh++;
                        if (a.entityTags().contains(capTag)) caps++;
                    }
                }
                List<SettlerEntity> prisoners = sl.getEntitiesOfClass(SettlerEntity.class, f.worldBox().inflate(4),
                        FortPrisoners::isPrisoner);
                check(archersHigh >= 4, "archers standing on towers (" + archersHigh + ")");
                check(caps == 1, "captain spawned in fort (" + caps + ")");
                check(prisoners.size() >= 2 && prisoners.size() <= 4, "2-4 prisoners spawned in cage (" + prisoners.size() + ")");
            }
        });

        // Screenshots 2 & 3: aerial fort overview + tower archers close-up
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_g2_02_fort_air");

        sp.getServer().runOnServer(s -> {
            FortData f = FortStorage.get(s).byId(fortId[0]);
            if (f != null) {
                Blueprint bp = BlueprintLibrary.fort(f.kind.id());
                BlockPos towerArcher = bp.toWorld(f.stake, f.facing, 2, 6, 2);
                BlockPos cam = bp.toWorld(f.stake, f.facing, 8, 7, 7);
                look(player(s), cam.getX() + 0.5, cam.getY() + 0.6, cam.getZ() + 0.5,
                        towerArcher.getX() + 0.5, towerArcher.getY() + 0.6, towerArcher.getZ() + 0.5);
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_g2_03_towers");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        // 4. Clear the fort (kill captain and all garrison except 1) -> verify cleared + renown + chronicle + raid link cleared
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            FortData f = FortStorage.get(s).byId(fortId[0]);
            Settlement st = SettlementService.manager(sl).at(sl.dimension(), DESK);
            if (f != null && st != null) {
                String capTag = FortGarrison.TAG_CAPTAIN + f.id;
                List<AshbornEntity> list = new ArrayList<>();
                for (UUID id : List.copyOf(f.garrisonIds)) {
                    if (sl.getEntity(id) instanceof AshbornEntity a && a.isAlive()) list.add(a);
                }
                // Kill captain and all except 1 mob (still <= 2 allowed left)
                boolean sparedOne = false;
                for (AshbornEntity a : list) {
                    if (!a.entityTags().contains(capTag) && !sparedOne) {
                        sparedOne = true;
                        continue;
                    }
                    killMember(sl, p, a);
                }
                check(f.isCleared(), "fort marked cleared after captain & garrison defeated");
                check(st.renown == baseRenown[0] + Balance.FORT_CLEAR_RENOWN,
                        "clearing fort granted +" + Balance.FORT_CLEAR_RENOWN + " renown (" + baseRenown[0] + " -> " + st.renown + ")");
                check(st.chronicle.stream().anyMatch(e -> ChronicleEntry.KIND_FORT.equals(e.kind())),
                        "chronicle recorded cleared fort event");
                check(Threats.strength(sl, st) == baseStrength[0],
                        "clearing fort restored raid strength to baseline (" + Threats.strength(sl, st) + " vs " + baseStrength[0] + ")");
                check(FortManager.raidDirectionOverride(sl, st).isEmpty(),
                        "clearing fort removed raid direction override");
            }
        });

        // 5. Cage gate + Prisoners recruitment + hh_g2_04_prisoners
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            FortData f = FortStorage.get(s).byId(fortId[0]);
            Settlement st = SettlementService.manager(sl).at(sl.dimension(), DESK);
            if (f != null && st != null) {
                Blueprint bp = BlueprintLibrary.fort(f.kind.id());
                JsonObject meta = BlueprintLibrary.fortMeta(f.kind.id());
                JsonArray gArr = meta.getAsJsonArray("cage_gate");
                BlockPos gatePos = bp.toWorld(f.stake, f.facing, gArr.get(0).getAsInt(), gArr.get(1).getAsInt(), gArr.get(2).getAsInt());

                List<SettlerEntity> prisoners = sl.getEntitiesOfClass(SettlerEntity.class, f.worldBox().inflate(4),
                        FortPrisoners::isPrisoner);
                int resBefore = st.residents.size();
                if (!prisoners.isEmpty()) {
                    // Closed gate must refuse recruitment
                    FortPrisoners.onInteract(p, prisoners.getFirst());
                    check(st.residents.size() == resBefore, "closed cage gate prevented recruiting prisoner");
                    check(FortPrisoners.isPrisoner(prisoners.getFirst()), "prisoner stays captive while gate is closed");

                    // Open the cage gate (PalisadeGateBlock extends DoorBlock) and rescue
                    var gateState = sl.getBlockState(gatePos);
                    check(gateState.getBlock() instanceof PalisadeGateBlock, "cage gate is a PalisadeGateBlock");
                    if (gateState.getBlock() instanceof DoorBlock door) {
                        door.setOpen(p, sl, gateState, gatePos, true);
                    }
                    FortPrisoners.onInteract(p, prisoners.getFirst());
                    check(st.residents.size() > resBefore, "opening cage gate & talking recruited prisoners (" + resBefore + " -> " + st.residents.size() + ")");
                    check(!FortPrisoners.isPrisoner(prisoners.getFirst()), "freed settler no longer carries prisoner tag");
                    check(!prisoners.getFirst().hasArrived(), "freed prisoner starts walking via ArriveActivity");
                    check(prisoners.getFirst().bed() != null, "freed prisoner received a free bed");
                }
                BlockPos cam = bp.toWorld(f.stake, f.facing, 15, 1, 14);
                look(p, cam.getX() + 0.5, cam.getY() + 2.2, cam.getZ() + 0.5,
                        gatePos.getX() + 0.5, gatePos.getY() + 1.0, gatePos.getZ() + 1.5);
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(40);
        ctx.takeScreenshot("hh_g2_04_prisoners");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        // 6. Capture outpost via ash_war_banner -> check Hearth banner, -25% raid strength, tribute, no respawn, screenshot
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            ServerPlayer p = player(s);
            FortData f = FortStorage.get(s).byId(fortId[0]);
            Settlement st = SettlementService.manager(sl).at(sl.dimension(), DESK);
            if (f != null && st != null) {
                FortOutpost.onBannerUse(p, sl, f.bannerPos);
                check(sl.getBlockState(f.bannerPos).is(ModBlocks.HEARTH_BANNER), "ash banner swapped to hearth_banner");
                check(f.isCaptured(), "fort marked captured");
                check(FortManager.outpostCount(sl, st.id) >= 1, "settlement outpost count increased");
                int reduced = Threats.strength(sl, st);
                check(reduced <= Math.max(1, (baseStrength[0] * 75 + 50) / 100),
                        "captured outpost reduced raid strength by ~25% (" + baseStrength[0] + " -> " + reduced + ")");

                int shardsBefore = countChestItems(sl, f, true);
                boolean delivered = FortOutpost.deliverTribute(sl, f, FortStorage.get(s));
                int shardsAfter = countChestItems(sl, f, true);
                check(delivered && shardsAfter >= shardsBefore + Balance.FORT_OUTPOST_SHARDS_MIN,
                        "outpost tribute added 2-4 shards (" + shardsBefore + " -> " + shardsAfter + ")");

                // Verify garrison never respawns after capture
                f.garrisonIds.clear();
                f.lastRespawnDay = -20;
                FortManager.tick(s);
                check(f.garrisonIds.isEmpty(), "captured outpost does not regrow garrison");

                Blueprint bp = BlueprintLibrary.fort(f.kind.id());
                BlockPos cam = bp.toWorld(f.stake, f.facing, 12, 2, 12);
                look(p, cam.getX() + 0.5, cam.getY() + 0.6, cam.getZ() + 0.5,
                        f.bannerPos.getX() + 0.5, f.bannerPos.getY() + 0.8, f.bannerPos.getZ() + 0.5);
            }
        });
        sp.getConnection().waitForChunksRender();
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_g2_05_outpost_banner");
        ctx.getInput().pressKey(o -> o.keyToggleGui);

        // 7. Save/reload persistence check for FortStorage CODEC
        sp.getServer().runOnServer(s -> {
            FortStorage orig = FortStorage.get(s);
            Tag nbt = FortStorage.CODEC.encodeStart(NbtOps.INSTANCE, orig).getOrThrow();
            FortStorage decoded = FortStorage.CODEC.parse(NbtOps.INSTANCE, nbt).getOrThrow();
            check(decoded.all().size() == orig.all().size(), "FortStorage CODEC round-trip kept fort count");
            FortData df = decoded.byId(fortId[0]);
            FortData of = orig.byId(fortId[0]);
            check(df != null && of != null && df.isBuilt() && df.isCleared() && df.isCaptured()
                            && Objects.equals(df.ownerSettlement, of.ownerSettlement)
                            && df.bannerPos.equals(of.bannerPos) && df.kind == of.kind,
                    "FortStorage CODEC round-trip preserved fort flags, kind, bannerPos and owner");
            s.overworld().getDataStorage().saveAndJoin();
        });

        log("G2 RESULT: fails=" + FAILS.size() + " " + (FAILS.isEmpty() ? "PASS" : "FAIL " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveG2Test failed: " + String.join("; ", FAILS));
    }
}
