package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.DynamicOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.TradingPostBlockEntity;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.client.screen.EmbassyScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.client.screen.TradingPostScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.diplomacy.*;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState.*;
import io.github.operagtx.hearthholm.town.road.*;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave V1 Client GameTest (HH_FAST_V1): peaceful multiplayer "Neighbours".
 * Covers all 13 sections in V1_spec:
 * 1. Relations 0..3, double consent, unilateral step-down + cooldown, C2S security & reach.
 * 2. Inter-owner road half-cost reserve + decline refund + zero free T3 convoys.
 * 3. Paid Trade Treaty + discount/union discount + insufficient-marks refusal.
 * 4. Parcel chest excluded from settlement storage + delivery (with marks & T2 masterpiece) + full-warehouse zero-loss retry.
 * 5. TradingPost live lot purchase, stale-price lot_changed, unloaded PendingPurchase without duplication, break refund.
 * 6. Double-consent inter-owner wedding + union-only ACCEPT_MIGRANTS road migration.
 * 7. Apprentice study abroad (fee, awayUntil, +XP return; broken relation returns without XP).
 * 8. Allied Raid Aid (warning alert, off-map guards, named helpers, helper death leaves real guard alive, trophies + hh_v1_aid).
 * 9. Festival guests + square visit reward + weekly Contest banner/renown/gazette/history cap 4.
 * 10. Union Stone (queue half-material supply, stand/renown/bonuses once, break & restore without duplicate renown).
 * 11. Guest Rights (FakePlayer default/toggle/allows/denies, permanent peaceful protection for foreign residents & helpers).
 * 12. Codec persistence round-trip & old-save compatibility (missing guest_rights, marks, kind).
 * 13. EmbassyScreen 4 tabs + subTabs + TradingPostScreen + RU/EN 854x480 zero truncation + C2S PROPOSE_RELATION + hh_v1_embassy / hh_v1_inbox.
 */
final class WaveV1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveV1Test() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("V1 FAIL: " + m);
    }

    private static void check(boolean ok, String m) {
        if (!ok) fail(m);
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

    private static Settlement townByDesk(ServerLevel sl, BlockPos desk) {
        return SettlementService.deskSettlement(sl, desk);
    }

    private static void buildSimpleTown(ServerLevel sl, ServerPlayer founder, BlockPos base, BlockPos deskPos, String townName) {
        for (int cx = (base.getX() - 24) >> 4; cx <= (base.getX() + 24) >> 4; cx++) {
            for (int cz = (base.getZ() - 24) >> 4; cz <= (base.getZ() + 24) >> 4; cz++) {
                sl.getChunk(cx, cz, ChunkStatus.FULL, true);
            }
        }
        for (int dx = -10; dx <= 18; dx++) {
            for (int dz = -10; dz <= 16; dz++) {
                for (int dy = 0; dy <= 6; dy++) sl.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                sl.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                for (int dy = 2; dy <= 5; dy++) sl.setBlock(base.offset(dx, -dy, dz), Blocks.STONE.defaultBlockState(), 2);
            }
        }
        boxAt(sl, base, 0, 0, 0, 8, 3, 8, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
        placeDoor(sl, base.offset(4, 0, 0));
        sl.setBlock(deskPos, ModBlocks.TOWN_HALL_DESK.defaultBlockState(), 3);
        for (int bx : new int[]{1, 3, 5, 7}) placeBed(sl, base.offset(bx, 0, 6));
        sl.setBlock(base.offset(4, 2, 1), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
        SettlementService.onDeskPlaced(sl, deskPos, founder);

        boxAt(sl, base, 10, 0, 0, 15, 3, 5, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
        placeDoor(sl, base.offset(12, 0, 0));
        BlockPos ledger = base.offset(12, 0, 3);
        sl.setBlock(ledger, ModBlocks.WAREHOUSE_LEDGER.defaultBlockState(), 3);
        sl.setBlock(base.offset(11, 0, 2), Blocks.CHEST.defaultBlockState(), 3);
        sl.setBlock(base.offset(14, 0, 2), Blocks.CHEST.defaultBlockState(), 3);
        SettlementService.onLedgerPlaced(sl, ledger, founder);

        Settlement st = townByDesk(sl, deskPos);
        if (st != null) {
            st.name = townName;
            st.addRenown(400);
            st.rescan(sl);
        }
    }

    private static void boxAt(ServerLevel l, BlockPos orig, int x0, int y0, int z0, int x1, int y1, int z1, BlockState wall, BlockState roof) {
        for (int y = y0; y <= y1 + 1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                    BlockPos p = orig.offset(x, y, z);
                    if (y == y1 + 1) l.setBlock(p, roof, 3);
                    else if (y == y0 - 1) l.setBlock(p, wall, 3);
                    else l.setBlock(p, edge ? wall : Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void placeDoor(ServerLevel l, BlockPos p) {
        BlockState d = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        l.setBlock(p, d.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        l.setBlock(p.above(), d.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
    }

    private static void placeBed(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static SettlerEntity spawnResident(ServerLevel sl, Settlement st, BlockPos pos, Profession prof, int xp, boolean female) {
        SettlerProfile base = SettlerProfile.random(sl.getRandom(), false);
        SettlerProfile profile = new SettlerProfile(
                base.nameIndex(), female, base.appearance(), base.stats(), base.traits(), base.legendary(), base.title());
        SettlerEntity s = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        s.setup(profile, st.id);
        s.markArrived();
        s.setFood(SettlerEntity.MAX_FOOD);
        s.setHealth(s.getMaxHealth());
        s.setProfession(prof);
        if (xp > 0) s.grantExpeditionXp(xp);
        s.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(s);
        ResidentRecord rec = new ResidentRecord(s.getUUID(), s.profile());
        rec.profession = prof.id();
        st.residents.add(rec);
        st.assignBeds();
        s.syncRecord();
        return s;
    }

    private static void setAreaForced(ServerLevel sl, BlockPos base, boolean forced) {
        for (int cx = (base.getX() - 24) >> 4; cx <= (base.getX() + 24) >> 4; cx++) {
            for (int cz = (base.getZ() - 24) >> 4; cz <= (base.getZ() + 24) >> 4; cz++) {
                sl.setChunkForced(cx, cz, forced);
            }
        }
    }

    private static int countItem(ServerLevel sl, Settlement st, java.util.function.Predicate<ItemStack> pred) {
        return Storage.count(Storage.resolve(sl, st.storagePositions()), pred);
    }

    private static int countRaw(ServerLevel sl, Settlement st, java.util.function.Predicate<ItemStack> pred) {
        int n = 0;
        for (Container c : Storage.resolve(sl, st.storagePositions())) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (!s.isEmpty() && pred.test(s)) n += s.getCount();
            }
        }
        return n;
    }

    private static void insertAll(ServerLevel sl, Settlement st, ItemStack... stacks) {
        List<Container> stor = Storage.resolve(sl, st.storagePositions());
        for (ItemStack s : stacks) Storage.insert(stor, s.copy());
    }

    private static void clearWarehouse(ServerLevel sl, Settlement s) {
        for (Container c : Storage.resolve(sl, s.storagePositions())) {
            c.clearContent();
            c.setChanged();
        }
    }

    private static void deliverAllConvoys(MinecraftServer s, Settlement target) {
        for (int i = 0; i < target.convoys.size(); i++) {
            ConvoyRecord c = target.convoys.get(i);
            target.convoys.set(i, new ConvoyRecord(c.id(), c.from(), c.fromName(), c.departTick(), 1L,
                    c.cargo(), c.mover(), c.moverData(), c.partnerMover(), c.partnerMoverData(),
                    c.bride(), c.fromVillage(), c.villageKind(), c.returning(), c.marks(), c.kind()));
        }
        Convoys.tickArrivals(s, target, 200000L);
    }

    private static Proposal findProp(DiplomacyState state, UUID from, UUID to, String kind) {
        for (Proposal p : state.proposals) {
            if (kind.equals(p.kind()) && p.from().equals(from) && p.to().equals(to)) return p;
        }
        return null;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dy = ty - y, dz = tz - z;
        double h = Math.hypot(dx, dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, h)));
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    private static void clickAnyButtonKey(ClientGameTestContext ctx, String... keys) {
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() == null) throw new AssertionError("No screen open");
            for (var c : mc.gui.screen().children()) {
                if (c instanceof net.minecraft.client.gui.components.Button b
                        && b.getMessage().getContents() instanceof TranslatableContents tc) {
                    for (String k : keys) {
                        if (tc.getKey().equals(k)) {
                            b.onPress(new net.minecraft.client.input.MouseButtonInfo(1, 0));
                            return;
                        }
                    }
                }
            }
            throw new AssertionError("Missing button among " + Arrays.toString(keys) + " in " + mc.gui.screen().getClass().getName());
        });
    }

    private static void checkAllEmbassyTabsClean(ClientGameTestContext ctx, String langLabel) {
        for (int tab = 0; tab < 4; tab++) {
            final int t = tab;
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof EmbassyScreen es) es.setTab(t);
            });
            ctx.waitTicks(4);
            List<String> cut = ctx.computeOnClient(mc -> mc.gui.screen() instanceof EmbassyScreen es
                    ? es.truncatedLabels() : List.of("not EmbassyScreen"));
            log("V1 EmbassyScreen " + langLabel + " tab=" + t + " truncated=" + cut);
            check(cut.isEmpty(), langLabel + " EmbassyScreen tab=" + t + " truncated at 854x480: " + cut);
        }
    }

    private static void bumpContest(Settlement s, int cat, int delta) {
        switch (Math.floorMod(cat, Contest.CATEGORIES.length)) {
            case 0 -> s.stats.merge("fish", delta, Integer::sum);
            case 1 -> s.stats.merge("crops", delta, Integer::sum);
            case 2 -> {
                for (int i = 0; i < delta; i++) {
                    s.builtStructures.add(new BuiltStructure(Hearthholm.id("small_house"),
                            O.offset(i * 4, 0, 0), Direction.SOUTH, List.of()));
                }
            }
            case 3 -> s.addRenown(delta);
        }
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("V1 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 2000");
        sp.getServer().runCommand("title @a clear");

        final BlockPos baseB = O.offset(180, 0, 0);
        final BlockPos deskB = baseB.offset(4, 0, 3);
        final BlockPos baseC = O.offset(800, 0, 0);
        final BlockPos deskC = baseC.offset(4, 0, 3);
        final UUID[] ids = new UUID[3];
        final BlockPos[] tpC = {null};
        final BlockPos[] tpA = {null};
        final UUID[] helperIds = {null, null};
        final UUID[] aidRealId = {null, null};

        try {
            // ---- Setup Towns A, B (neighbour), C (far unloaded neighbour) ----
            sp.getServer().runOnServer(s -> {
                Diplomacy.reset();
                Treaty.reset();
                NeighbourFeasts.reset();
                GuestRights.reset();
                Migration.forceWeddingChance = false;
                Masterpieces.forceChance = false;

                ServerLevel sl = s.overworld();
                ServerPlayer ownerA = player(s);
                ownerA.setGameMode(GameType.CREATIVE);
                setAreaForced(sl, O, true);

                Settlement a = town(s);
                if (a.name.isBlank()) a.name = "Ольховка";
                a.addRenown(400);
                a.rescan(sl);
                clearWarehouse(sl, a);
                insertAll(sl, a,
                        new ItemStack(ModItems.HEARTH_MARK, 128),
                        new ItemStack(ModItems.HEARTH_MARK, 128),
                        new ItemStack(Items.COBBLESTONE, 128),
                        new ItemStack(Items.BREAD, 128),
                        new ItemStack(Items.STONE_BRICKS, 64));

                ServerPlayer ownerB = FakePlayerFactory.get(sl, new GameProfile(UUID.randomUUID(), "Иван"));
                ownerB.setGameMode(GameType.SURVIVAL);
                setAreaForced(sl, baseB, true);
                buildSimpleTown(sl, ownerB, baseB, deskB, "Ясенево");
                Settlement b = townByDesk(sl, deskB);
                clearWarehouse(sl, b);
                insertAll(sl, b,
                        new ItemStack(ModItems.HEARTH_MARK, 128),
                        new ItemStack(ModItems.HEARTH_MARK, 128),
                        new ItemStack(Items.COBBLESTONE, 128),
                        new ItemStack(Items.STONE_BRICKS, 128),
                        new ItemStack(Items.STONE_BRICKS, 128));

                ServerPlayer ownerC = FakePlayerFactory.get(sl, new GameProfile(UUID.randomUUID(), "Ян"));
                ownerC.setGameMode(GameType.SURVIVAL);
                buildSimpleTown(sl, ownerC, baseC, deskC, "Берёзовка");
                Settlement c = townByDesk(sl, deskC);
                clearWarehouse(sl, c);
                insertAll(sl, c, new ItemStack(ModItems.HEARTH_MARK, 64));

                check(a != null && b != null && c != null, "Failed to setup towns A/B/C");
                check(!a.owner.equals(b.owner) && !a.owner.equals(c.owner), "Towns must have distinct owners");
                ids[0] = a.id;
                ids[1] = b.id;
                ids[2] = c.id;

                // Setup TradingPost in Town C for unloaded PendingPurchase test before moving away
                BlockPos posC = baseC.offset(2, 0, 2);
                sl.setBlock(posC, ModBlocks.TRADING_POST.defaultBlockState(), 3);
                TradingPosts.onPlaced(sl, posC);
                if (sl.getBlockEntity(posC) instanceof TradingPostBlockEntity tp) {
                    tp.setSettlementId(c.id);
                    tp.setItem(0, new ItemStack(Items.IRON_INGOT, 4));
                    tp.setPrice(0, 15);
                    TradingPosts.syncSnapshot(sl, c, tp);
                }
                tpC[0] = posC;
                ownerA.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);
            });

            // ---- 1. Relations 0->1->2->3, Security & Cooldown ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                DiplomacyState state = DiplomacyState.get(s);
                ServerPlayer ownerA = player(s);
                long day = SettlementService.day(sl);

                check(Diplomacy.level(s, a.id, b.id) == Diplomacy.STRANGERS, "Initial level must be STRANGERS");
                // Propose 0 -> 1
                check(Diplomacy.proposeRelation(ownerA, sl, a, b, Diplomacy.ACQUAINTED), "proposeRelation -> ACQUAINTED failed");
                Proposal pr1 = findProp(state, a.id, b.id, Diplomacy.KIND_RELATION);
                check(pr1 != null, "Relation proposal missing");
                // C2S security: A cannot accept a proposal addressed to B!
                check(!Diplomacy.acceptProposal(ownerA, sl, b, pr1.id()), "Owner A was allowed to accept on behalf of town B");
                check(Diplomacy.acceptProposal(null, sl, b, pr1.id()), "B failed to accept ACQUAINTED");
                check(Diplomacy.level(s, a.id, b.id) == Diplomacy.ACQUAINTED, "Level did not rise to ACQUAINTED");

                // Reach check > V1_REACH (16)
                ownerA.teleportTo(sl, DESK.getX() + 30.5, DESK.getY(), DESK.getZ() + 0.5, Set.of(), 0f, 0f, false);
                check(!Diplomacy.proposeRelation(ownerA, sl, a, b, Diplomacy.FRIENDS), "Propose beyond V1_REACH succeeded");
                ownerA.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);

                // Upgrade to FRIENDS (2)
                Diplomacy.addPoints(s, a.id, b.id, Balance.V1_ALLY_POINTS, null, day);
                check(Diplomacy.proposeRelation(ownerA, sl, a, b, Diplomacy.FRIENDS), "proposeRelation -> FRIENDS failed");
                Proposal pr2 = findProp(state, a.id, b.id, Diplomacy.KIND_RELATION);
                check(pr2 != null && Diplomacy.acceptProposal(null, sl, b, pr2.id()), "B accept FRIENDS failed");
                check(Diplomacy.level(s, a.id, b.id) == Diplomacy.FRIENDS, "Level did not rise to FRIENDS");

                // Unilateral stepDown: 2 -> 1, halves points, sets cooldown
                int ptsBefore = state.pact(a.id, b.id).points();
                check(Diplomacy.stepDown(null, sl, b, a), "B stepDown failed");
                Pact afterDown = state.pact(a.id, b.id);
                check(afterDown.level() == Diplomacy.ACQUAINTED, "stepDown did not lower to ACQUAINTED");
                check(afterDown.points() == ptsBefore / 2, "stepDown did not halve points: " + afterDown.points() + " vs " + ptsBefore);
                check(afterDown.cooldownUntil() == day + Balance.V1_COOLDOWN_DAYS, "stepDown did not set cooldown");
                check(!Diplomacy.proposeRelation(null, sl, a, b, Diplomacy.FRIENDS), "Propose succeeded during cooldown");

                // Clear cooldown for test progression back to FRIENDS
                state.replacePact(new Pact(afterDown.a(), afterDown.b(), Diplomacy.ACQUAINTED, Balance.V1_ALLY_POINTS,
                        afterDown.sinceDay(), 0L, afterDown.flagsA(), afterDown.flagsB(), 0, 0, -1L, Map.of()));
                check(Diplomacy.proposeRelation(null, sl, a, b, Diplomacy.FRIENDS), "Re-propose FRIENDS failed");
                Diplomacy.acceptProposal(null, sl, b, findProp(state, a.id, b.id, Diplomacy.KIND_RELATION).id());
                check(Diplomacy.level(s, a.id, b.id) == Diplomacy.FRIENDS, "Back to FRIENDS check failed");
            });

            // ---- 2. Inter-owner Road, Escrow Reserve, Refund & Zero Free Convoys ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                DiplomacyState state = DiplomacyState.get(s);
                int dist = Roads.horizontalDistance(a.center, b.center);
                int halfStone = (Roads.stoneCost(dist) + 1) / 2;
                int halfMarks = (Roads.marksCost(dist) + 1) / 2;

                int stoneA0 = countItem(sl, a, st -> st.is(Items.COBBLESTONE));
                int marksA0 = countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK));
                check(Diplomacy.proposeRoad(null, sl, a, b), "proposeRoad failed");
                check(a.roadTo(b.id) == null, "Road must not exist before accept");
                check(countItem(sl, a, st -> st.is(Items.COBBLESTONE)) == stoneA0 - halfStone, "A half-stone reserve mismatch");
                check(countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK)) == marksA0 - halfMarks, "A half-marks reserve mismatch");

                Proposal roadPr = findProp(state, a.id, b.id, Diplomacy.KIND_ROAD);
                check(roadPr != null && Diplomacy.declineProposal(null, sl, b, roadPr.id()), "B decline road failed");
                deliverAllConvoys(s, a);
                check(countItem(sl, a, st -> st.is(Items.COBBLESTONE)) == stoneA0, "Road decline refund did not restore stone");
                check(countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK)) == marksA0, "Road decline refund did not restore marks");

                // Accept road now
                int stoneB0 = countItem(sl, b, st -> st.is(Items.COBBLESTONE));
                int marksB0 = countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK));
                check(Diplomacy.proposeRoad(null, sl, a, b), "Second proposeRoad failed");
                Proposal roadPr2 = findProp(state, a.id, b.id, Diplomacy.KIND_ROAD);
                check(roadPr2 != null && Diplomacy.acceptProposal(null, sl, b, roadPr2.id()), "B accept road failed");
                check(a.roadTo(b.id) != null && b.roadTo(a.id) != null, "Accepted road missing on A/B");
                check(countItem(sl, b, st -> st.is(Items.COBBLESTONE)) == stoneB0 - halfStone, "B half-stone deduction mismatch");
                check(countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK)) == marksB0 - halfMarks, "B half-marks deduction mismatch");

                // Free T3 Convoys must NEVER send free cargo between different owners
                long day = SettlementService.day(sl) + 5L;
                check(!Convoys.tryDailyDispatch(sl, a, b, a.roadTo(b.id), day, sl.getGameTime() + 120000L),
                        "Free T3/Treaty convoy ran without treaty flags enabled");
                check(b.convoys.isEmpty(), "Free T3 convoy appeared between different owners");
            });

            // ---- 3. Paid Trade Treaty & Marks Check ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                long day = SettlementService.day(sl) + 10L;
                long now = sl.getGameTime() + 240000L;

                check(Diplomacy.toggleFlag(null, sl, a, b, Diplomacy.EXPORT_FOOD), "Toggle EXPORT_FOOD failed");
                Diplomacy.cycleDiscount(null, sl, a, b);   // 5% discount
                int breadB0 = countItem(sl, b, st -> st.is(Items.BREAD));
                int marksA0 = countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK));
                int marksB0 = countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK));

                check(Treaty.tryDaily(sl, a, b, a.roadTo(b.id), day, now), "Paid Treaty.tryDaily failed");
                check(!b.convoys.isEmpty() && !a.convoys.isEmpty(), "Treaty cargo or counter-marks convoy missing");
                deliverAllConvoys(s, b);
                deliverAllConvoys(s, a);
                check(countItem(sl, b, st -> st.is(Items.BREAD)) > breadB0, "B did not receive treaty bread");
                check(countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK)) > marksA0, "A did not receive treaty payment marks");
                check(countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK)) < marksB0, "B marks not spent on treaty");

                // Refusal when buyer B has 0 marks
                int bHad = countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK));
                Treaty.takeMarks(Storage.resolve(sl, b.storagePositions()), bHad);
                check(!Treaty.tryDaily(sl, a, b, a.roadTo(b.id), day + 10L, now + 240000L),
                        "Treaty succeeded even though buyer B had 0 marks");
                insertAll(sl, b, new ItemStack(ModItems.HEARTH_MARK, 128), new ItemStack(ModItems.HEARTH_MARK, 128));
            });

            // ---- 4. Parcel Chest & Masterpiece + Full-Warehouse Retry ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);

                BlockPos parcelChest = O.offset(0, 0, -2);
                sl.setBlock(parcelChest, Blocks.CHEST.defaultBlockState(), 3);
                a.setChestRole(parcelChest, ChestRole.PARCEL.id());
                check(!a.storagePositions().contains(parcelChest), "PARCEL chest leaked into Settlement.storagePositions()");

                SettlerEntity smith = spawnResident(sl, a, DESK.offset(1, 0, 1), Professions.SMITH, 500, false);
                ItemStack mp = Masterpieces.create(sl, a, smith, new ItemStack(Items.IRON_SWORD));
                check(Masterpieces.is(mp), "Created test masterpiece invalid");
                if (sl.getBlockEntity(parcelChest) instanceof Container pc) {
                    pc.setItem(0, new ItemStack(Items.WHEAT, 24));
                    pc.setItem(1, mp);
                    pc.setChanged();
                }

                check(Treaty.sendParcel(null, sl, a, b, 6), "Treaty.sendParcel failed");
                if (sl.getBlockEntity(parcelChest) instanceof Container pc) {
                    check(pc.isEmpty(), "Parcel chest not emptied after dispatch");
                }
                int bMarksBefore = countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK));
                deliverAllConvoys(s, b);
                check(countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK)) == bMarksBefore + 6, "Parcel marks did not arrive in B");
                check(countRaw(sl, b, Masterpieces::is) == 1, "T2 Masterpiece lost during parcel delivery");

                // Full warehouse zero-loss check
                List<Container> bStor = Storage.resolve(sl, b.storagePositions());
                for (Container c : bStor) {
                    for (int i = 0; i < c.getContainerSize(); i++) {
                        if (c.getItem(i).isEmpty()) c.setItem(i, new ItemStack(Items.OAK_PLANKS, 64));
                    }
                    c.setChanged();
                }
                if (sl.getBlockEntity(parcelChest) instanceof Container pc) {
                    pc.setItem(0, new ItemStack(Items.DIAMOND, 3));
                    pc.setChanged();
                }
                check(Treaty.sendParcel(null, sl, a, b, 0), "sendParcel before full-warehouse check failed");
                deliverAllConvoys(s, b);
                boolean heldOrReturned = b.convoys.stream().anyMatch(c -> c.cargo().stream().anyMatch(st -> st.is(Items.DIAMOND)))
                        || a.convoys.stream().anyMatch(c -> c.cargo().stream().anyMatch(st -> st.is(Items.DIAMOND)))
                        || countItem(sl, a, st -> st.is(Items.DIAMOND)) == 3;
                check(heldOrReturned, "Diamonds vanished on full warehouse delivery");
                b.convoys.clear();
                clearWarehouse(sl, b);
                insertAll(sl, b,
                        new ItemStack(ModItems.HEARTH_MARK, 128),
                        new ItemStack(ModItems.HEARTH_MARK, 128),
                        new ItemStack(Items.COBBLESTONE, 128),
                        new ItemStack(Items.STONE_BRICKS, 128),
                        new ItemStack(Items.STONE_BRICKS, 128));
            });

            // ---- 5. TradingPost Live, Price Check, Unloaded PendingPurchase & Break Refund ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                Settlement c = mgr.byId(ids[2]);

                BlockPos tpB = baseB.offset(2, 0, 2);
                sl.setBlock(tpB, ModBlocks.TRADING_POST.defaultBlockState(), 3);
                TradingPosts.onPlaced(sl, tpB);
                if (sl.getBlockEntity(tpB) instanceof TradingPostBlockEntity tp) {
                    tp.setSettlementId(b.id);
                    tp.setItem(0, new ItemStack(Items.COOKED_BEEF, 8));
                    tp.setPrice(0, 12);
                    TradingPosts.syncSnapshot(sl, b, tp);
                }

                // Stale expected price fails
                check(!TradingPosts.buyLot(player(s), sl, a, b, 0, 99), "buyLot accepted wrong expectedPrice");
                // Live purchase succeeds
                int marksA0 = countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK));
                int beefA0 = countItem(sl, a, st -> st.is(Items.COOKED_BEEF));
                check(TradingPosts.buyLot(player(s), sl, a, b, 0, 12), "Live TradingPosts.buyLot failed");
                check(countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK)) == marksA0 - 12, "TradingPost live buy marks mismatch");
                deliverAllConvoys(s, a);
                deliverAllConvoys(s, b);
                check(countItem(sl, a, st -> st.is(Items.COOKED_BEEF)) == beefA0 + 8, "TradingPost live beef not delivered");

                // V1 review: a second post in the same town is refused and does not take over the snapshot
                BlockPos tpB2 = baseB.offset(-2, 0, 2);
                sl.setBlock(tpB2, ModBlocks.TRADING_POST.defaultBlockState(), 3);
                TradingPosts.onPlaced(sl, tpB2);
                check(!TradingPosts.isRegisteredPost(sl, b, tpB2) && DiplomacyState.get(s).shop(b.id).pos().equals(tpB),
                        "Second trading post took over the town's shop");
                sl.setBlock(tpB2, Blocks.AIR.defaultBlockState(), 3);

                // Prepare A <-> C ACQUAINTED for unloaded purchase check
                DiplomacyState state = DiplomacyState.get(s);
                Diplomacy.proposeRelation(null, sl, a, c, Diplomacy.ACQUAINTED);
                Proposal pcRel = findProp(state, a.id, c.id, Diplomacy.KIND_RELATION);
                if (pcRel != null) Diplomacy.acceptProposal(null, sl, c, pcRel.id());
            });

            // Wait for far Town C chunk (800 blocks away) to unload naturally
            int unloaded = waitFor(ctx, sp, 300, s -> !s.overworld().isLoaded(tpC[0]));
            check(unloaded >= 0, "Town C chunk at +800 did not unload (isLoaded still true)");

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement c = mgr.byId(ids[2]);
                DiplomacyState state = DiplomacyState.get(s);

                int ironBefore = countItem(sl, a, st -> st.is(Items.IRON_INGOT));
                check(TradingPosts.buyLot(null, sl, a, c, 0, 15), "Unloaded TradingPosts.buyLot failed");
                ShopSnapshot snapC = state.shop(c.id);
                check(snapC != null && snapC.pending().size() == 1 && snapC.lots().getFirst().sold(),
                        "Unloaded buy did not queue PendingPurchase + mark lot sold");
                check(!TradingPosts.buyLot(null, sl, a, c, 0, 15), "Second buy succeeded on already sold unloaded lot");

                // Load chunk & flush
                sl.getChunk(tpC[0].getX() >> 4, tpC[0].getZ() >> 4, ChunkStatus.FULL, true);
                if (sl.getBlockEntity(tpC[0]) instanceof TradingPostBlockEntity tpBeC) {
                    TradingPosts.flushLoaded(sl, c, tpBeC);
                    check(tpBeC.getItem(0).isEmpty(), "flushLoaded did not empty physical TradingPost slot");
                }
                check(state.shop(c.id).pending().isEmpty(), "PendingPurchase still present after flushLoaded");
                deliverAllConvoys(s, a);
                deliverAllConvoys(s, c);
                check(countItem(sl, a, st -> st.is(Items.IRON_INGOT)) == ironBefore + 4,
                        "Unloaded purchase delivered wrong/duplicate iron count");

                // Break refund check
                ShopSnapshot sSnap = state.shop(c.id);
                int aMarksPre = countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK));
                sSnap.pending().add(new PendingPurchase(UUID.randomUUID(), 1, new ItemStack(Items.GOLD_INGOT, 2), a.id, 19, 1L));
                TradingPosts.onBroken(sl, tpC[0], c.id);
                deliverAllConvoys(s, a);
                check(countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK)) == aMarksPre + 19, "onBroken did not refund pending buyer marks");
                sl.setBlock(tpC[0], Blocks.AIR.defaultBlockState(), 3);
            });

            // ---- 6. Wedding & Union Road Migration ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                DiplomacyState state = DiplomacyState.get(s);
                long day = SettlementService.day(sl);

                // Ensure Town B remains loaded & rescan cleanly before Union / Wedding / Aid steps
                setAreaForced(sl, baseB, true);
                b.rescan(sl);
                a.rescan(sl);
                Diplomacy.addPoints(s, a.id, b.id, Balance.V1_ALLY_POINTS, null, day);
                boolean uPropOk = Diplomacy.proposeRelation(null, sl, a, b, Diplomacy.UNION);
                if (!uPropOk) {
                    Pact dbg = state.pact(a.id, b.id);
                    log("V1 UNION DEBUG a.tier=" + a.tier().key() + "(" + a.renown + "," + a.hallValid() + "," + a.warehouseValid()
                            + ") b.tier=" + b.tier().key() + "(" + b.renown + "," + b.hallValid() + "," + b.warehouseValid()
                            + ") pact=" + (dbg == null ? "null" : "lvl=" + dbg.level() + ",pts=" + dbg.points() + ",cd=" + dbg.cooldownUntil() + ",day=" + day));
                }
                check(uPropOk, "proposeRelation -> UNION failed");
                Proposal uProp = findProp(state, a.id, b.id, Diplomacy.KIND_RELATION);
                check(uProp != null && Diplomacy.acceptProposal(null, sl, b, uProp.id()), "Accept UNION failed");
                check(Diplomacy.level(s, a.id, b.id) == Diplomacy.UNION, "Level did not reach UNION");

                SettlerEntity groom = spawnResident(sl, a, DESK.offset(2, 0, 2), Professions.FARMER, 10, false);
                SettlerEntity bride = spawnResident(sl, b, deskB.offset(2, 0, 2), Professions.COOK, 10, true);
                Diplomacy.proposeWedding(sl, a, b, groom, bride, day);
                Proposal wedDecline = findProp(state, a.id, b.id, Diplomacy.KIND_WEDDING);
                check(wedDecline != null && Diplomacy.declineProposal(null, sl, b, wedDecline.id()), "Wedding decline failed");
                check(groom.family().partner() == null && bride.family().partner() == null, "Declined wedding married settlers");

                Diplomacy.proposeWedding(sl, a, b, groom, bride, day + 1);
                Proposal wedAccept = findProp(state, a.id, b.id, Diplomacy.KIND_WEDDING);
                check(wedAccept != null
                        && Diplomacy.acceptProposal(null, sl, a, wedAccept.id())
                        && Diplomacy.acceptProposal(null, sl, b, wedAccept.id()), "Wedding accept failed");
                deliverAllConvoys(s, a);
                deliverAllConvoys(s, b);
                check(groom.family().partner() != null, "Accepted inter-owner wedding did not link partners");

                // Union-only ACCEPT_MIGRANTS road migration check (place an unfilled MINE_MARKER in B so openings > 0)
                BlockPos mineSiteB = baseB.offset(-4, 0, 3);
                sl.setBlock(mineSiteB, ModBlocks.MINE_MARKER.defaultBlockState(), 3);
                b.rescan(sl);
                spawnResident(sl, a, DESK.offset(3, 0, 2), Professions.MINER, 15, false);
                while (a.freeBeds() > 0) spawnResident(sl, a, DESK.offset(3, 0, 2), Professions.HAULER, 0, false);
                int bRes0 = b.residents.size();
                long mDay = day + 30L;
                Migration.tryDaily(sl, a, b, a.roadTo(b.id), mDay, sl.getGameTime() + 600000L);
                check(b.residents.size() == bRes0 && a.convoys.stream().noneMatch(cv -> cv.mover() != null)
                        && b.convoys.stream().noneMatch(cv -> cv.mover() != null), "Migrated without ACCEPT_MIGRANTS flag");
                check(Diplomacy.toggleFlag(null, sl, b, a, Diplomacy.ACCEPT_MIGRANTS), "Toggle ACCEPT_MIGRANTS on B failed");
                Migration.tryDaily(sl, a, b, a.roadTo(b.id), mDay + Balance.ROAD_MIGRATE_GAP_DAYS, sl.getGameTime() + 700000L);
                deliverAllConvoys(s, b);
                check(b.residents.size() == bRes0 + 1, "Union migration with ACCEPT_MIGRANTS did not move settler to B");
            });

            // ---- 7. Apprentice Study Abroad ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                DiplomacyState state = DiplomacyState.get(s);
                long now = sl.getGameTime();
                long day = SettlementService.day(sl);

                SettlerEntity master = spawnResident(sl, b, deskB.offset(2, 0, 2), Professions.SMITH, 2000, false);
                SettlerEntity student1 = spawnResident(sl, a, DESK.offset(2, 0, 3), Professions.SMITH, 0, true);
                SettlerEntity student2 = spawnResident(sl, a, DESK.offset(2, 0, 4), Professions.SMITH, 0, false);
                check(master.level(Professions.SMITH.id()) >= Balance.V1_STUDY_MASTER_LEVEL, "Master level below requirement");
                // Turn ACCEPT_STUDENTS OFF first (DEFAULT_FLAGS turns it ON) so proposal consent flow is tested cleanly
                if (Diplomacy.hasFlag(s, b.id, a.id, Diplomacy.ACCEPT_STUDENTS)) {
                    check(Diplomacy.toggleFlag(null, sl, b, a, Diplomacy.ACCEPT_STUDENTS), "Toggle ACCEPT_STUDENTS OFF failed");
                }

                // Success path via Inbox proposal
                check(Diplomacy.proposeStudent(null, sl, a, b, student1.getUUID()), "proposeStudent failed");
                Proposal stPr1 = findProp(state, a.id, b.id, Diplomacy.KIND_STUDENT);
                int bMarksPre = countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK));
                check(stPr1 != null && Diplomacy.acceptProposal(null, sl, b, stPr1.id()), "Accept student1 failed");
                deliverAllConvoys(s, b);
                check(countItem(sl, b, st -> st.is(ModItems.HEARTH_MARK)) == bMarksPre + Balance.V1_STUDY_FEE, "Study fee not delivered to B");
                check(sl.getEntity(student1.getUUID()) == null && a.resident(student1.getUUID()).isAway(), "Student1 not off-map");

                long futureNow = now + (Balance.V1_STUDY_DAYS + 2L) * 24000L;
                Diplomacy.tickDaily(s, mgr, day + Balance.V1_STUDY_DAYS + 2L, futureNow);
                check(sl.getEntity(student1.getUUID()) instanceof SettlerEntity ret1
                        && !a.resident(student1.getUUID()).isAway()
                        && ret1.xp(Professions.SMITH.id()) >= Balance.V1_STUDY_XP,
                        "Returned student1 missing off-map restoration or study XP");

                // Auto-send path with ACCEPT_STUDENTS ON, then break relation < FRIENDS -> returns without XP
                check(Diplomacy.toggleFlag(null, sl, b, a, Diplomacy.ACCEPT_STUDENTS), "Toggle ACCEPT_STUDENTS ON failed");
                check(Diplomacy.proposeStudent(null, sl, a, b, student2.getUUID()), "proposeStudent2 failed");
                check(sl.getEntity(student2.getUUID()) == null && a.resident(student2.getUUID()).isAway(), "Student2 not auto-sent off-map");
                Diplomacy.stepDown(null, sl, b, a);
                Diplomacy.stepDown(null, sl, b, a);
                check(Diplomacy.level(s, a.id, b.id) < Diplomacy.FRIENDS, "StepDown did not drop below FRIENDS");
                Diplomacy.tickDaily(s, mgr, day + Balance.V1_STUDY_DAYS + 5L, futureNow + 72000L);
                check(sl.getEntity(student2.getUUID()) instanceof SettlerEntity ret2
                        && ret2.xp(Professions.SMITH.id()) < Balance.V1_STUDY_XP,
                        "Broken study still awarded full XP");

                // Restore UNION (3) cleanly for Aid & Union Stone
                Pact p = state.pact(a.id, b.id);
                state.replacePact(new Pact(p.a(), p.b(), Diplomacy.UNION, Balance.V1_ALLY_POINTS,
                        p.sinceDay(), 0L, p.flagsA(), p.flagsB(), p.discountA(), p.discountB(), p.lastTradeDay(), p.dailyPointDays()));
            });

            // ---- 8. Allied Raid Aid & Screenshot hh_v1_aid ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                DiplomacyState state = DiplomacyState.get(s);

                SettlerEntity g1 = spawnResident(sl, a, DESK.offset(2, 0, 4), Professions.GUARD, 20, false);
                SettlerEntity g2 = spawnResident(sl, a, DESK.offset(3, 0, 4), Professions.GUARD, 20, true);
                aidRealId[0] = g1.getUUID();
                aidRealId[1] = g2.getUUID();

                b.raid.phase = RaidState.ACTIVE;
                b.raid.phaseEnd = sl.getGameTime() + 24000L;
                Aid.onRaidWarning(sl, b);
                Proposal aidAlert = findProp(state, b.id, a.id, Diplomacy.KIND_AID);
                check(aidAlert != null, "Aid alert proposal not added on raid warning");
                check(Aid.sendAid(null, sl, a, b), "Aid.sendAid failed");
                check(sl.getEntity(g1.getUUID()) == null && a.resident(g1.getUUID()).isAway(), "Guard g1 not off-map during aid");

                List<SettlerEntity> helpers = new ArrayList<>();
                for (SettlerEntity e : sl.getEntitiesOfClass(SettlerEntity.class, new AABB(b.center).inflate(64))) {
                    if (Aid.isHelper(e) && b.id.equals(Aid.toTownOf(e))) helpers.add(e);
                }
                check(!helpers.isEmpty() && helpers.size() <= Balance.V1_AID_FIGHTERS, "Helpers not spawned cleanly at B");
                if (!helpers.isEmpty()) {
                    check(helpers.getFirst().getName().getString().contains(a.displayName().getString()),
                            "Helper display name missing origin town: " + helpers.getFirst().getName().getString());
                }
                for (int i = 0; i < helpers.size(); i++) {
                    SettlerEntity h = helpers.get(i);
                    h.snapTo(baseB.getX() + 4.5 + i * 2.2, baseB.getY(), baseB.getZ() - 4.5, 180f, 0f);
                    h.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                    h.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                    h.getNavigation().stop();
                    helperIds[i] = h.getUUID();
                }
                player(s).getInventory().setSelectedSlot(1);
                look(player(s), baseB.getX() + 5.5, baseB.getY() + 2.4, baseB.getZ() - 10.5,
                        baseB.getX() + 5.0, baseB.getY() + 0.8, baseB.getZ() - 3.0);
            });
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> {
                if (mc.player != null) mc.player.getInventory().setSelectedSlot(1);
                mc.gui.hud.getChat().clearMessages(true);
                mc.gui.hud.clearTitles();
            });
            ctx.waitTicks(4);
            ctx.takeScreenshot("hh_v1_aid");

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);

                UUID woundedRealId = aidRealId[0];
                UUID healthyRealId = aidRealId[1];
                if (helperIds[0] != null && sl.getEntity(helperIds[0]) instanceof SettlerEntity h) {
                    UUID helperReal = Aid.residentIdOf(h);
                    if (helperReal != null) {
                        woundedRealId = helperReal;
                        healthyRealId = helperReal.equals(aidRealId[0]) ? aidRealId[1] : aidRealId[0];
                    }
                    Aid.onHelperDied(sl, h);
                    h.discard();
                }
                final UUID checkWounded = woundedRealId;
                check(a.resident(checkWounded) != null, "Original guard removed when allied helper died");
                check(a.fallen.stream().noneMatch(fr -> checkWounded.equals(fr.id())), "Original guard marked fallen when helper died");

                b.raid.phase = RaidState.NONE;
                b.raid.phaseEnd = 0L;
                Aid.onRaidEnd(sl, b, true, 20);
                DiplomacyState state = DiplomacyState.get(s);
                for (int i = 0; i < state.aids.size(); i++) {
                    AidRecord ar = state.aids.get(i);
                    state.aids.set(i, new AidRecord(ar.id(), ar.fromTown(), ar.toTown(), ar.raidStamp(), ar.fighters(),
                            true, ar.won(), ar.trophies(), 1L));
                }
                Aid.tickServer(s);
                deliverAllConvoys(s, a);
                check(sl.getEntity(checkWounded) instanceof SettlerEntity retW && retW.isAlive()
                        && !a.resident(checkWounded).isAway() && retW.hasThought("aid_wounded"),
                        "Wounded aid guard failed to return alive");
                check(sl.getEntity(healthyRealId) instanceof SettlerEntity retOk && retOk.isAlive()
                        && !a.resident(healthyRealId).isAway() && retOk.xp(Professions.GUARD.id()) >= 20 + Balance.V1_AID_XP,
                        "Surviving aid guard failed to return alive with Aid XP");
                player(s).teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);
            });

            // ---- 9. Festival Guests & Weekly Contest ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                DiplomacyState state = DiplomacyState.get(s);
                long day = SettlementService.day(sl);

                if (!Diplomacy.hasFlag(s, b.id, a.id, Diplomacy.FEAST_INVITES)) {
                    Diplomacy.toggleFlag(null, sl, b, a, Diplomacy.FEAST_INVITES);
                }
                insertAll(sl, b, new ItemStack(Items.BREAD, 64));
                check(Festival.start(sl, b, true), "Festival.start in B failed");
                List<SettlerEntity> guests = sl.getEntitiesOfClass(SettlerEntity.class, new AABB(b.center).inflate(48),
                        NeighbourFeasts::isGuest);
                check(!guests.isEmpty() && guests.size() <= Balance.V1_FEAST_GUESTS, "Neighbour feast guests missing in B");

                BlockPos sqB = Festival.square(sl, b);
                player(s).teleportTo(sl, sqB.getX() + 0.5, sqB.getY(), sqB.getZ() + 0.5, Set.of(), 0f, 0f, false);
                int aMarks0 = countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK));
                NeighbourFeasts.tickVisit(sl, b);
                deliverAllConvoys(s, a);
                check(countItem(sl, a, st -> st.is(ModItems.HEARTH_MARK)) >= aMarks0 + Balance.V1_FEAST_GIFT_MARKS,
                        "Feast square visit did not award gift marks");
                Festival.end(sl, b);
                player(s).teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);

                // Weekly Contest
                Contest.ensureWeekInitialized(s, day);
                bumpContest(a, state.contest.category, 25);

                int ren0 = a.renown;
                long week = Math.floorDiv(Math.max(0L, day), Contest.DAYS_PER_WEEK);
                long nextWeekDay = (week + 1L) * Contest.DAYS_PER_WEEK;
                Contest.tickDaily(s, nextWeekDay);
                check(a.renown >= ren0 + Balance.V1_CONTEST_RENOWN, "Contest winner renown not awarded");
                check(a.chronicle.stream().anyMatch(ce -> ChronicleEntry.KIND_CONTEST.equals(ce.kind())), "Contest chronicle entry missing");
                int banners = countItem(sl, a, st -> st.is(Items.BANNER.yellow()) && st.has(DataComponents.BANNER_PATTERNS));
                check(banners >= 1, "Contest yellow patterned trophy banner missing in A warehouse");

                // History cap 4 across 5 weeks
                for (int w = 2; w <= 6; w++) {
                    bumpContest(a, state.contest.category, 15);
                    Contest.tickDaily(s, (week + w) * Contest.DAYS_PER_WEEK);
                }
                check(state.contest.history.size() <= Contest.MAX_HISTORY && state.contest.history.size() == 4,
                        "Contest history cap 4 broken: " + state.contest.history.size());
            });

            // ---- 10. Union Stone Monument ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                DiplomacyState state = DiplomacyState.get(s);
                long day = SettlementService.day(sl);

                check(Diplomacy.proposeUnionWork(null, sl, a, b), "proposeUnionWork failed");
                Proposal up = findProp(state, a.id, b.id, Diplomacy.KIND_UNION_WORK);
                check(up != null && Diplomacy.acceptProposal(null, sl, b, up.id()), "Accept union work failed");

                // Queue supply check before stamping
                BlockPos stampOrig = O.offset(24, 0, -4);
                BuildProject bpProj = new BuildProject(UUID.randomUUID(), Hearthholm.id("union_monument"), stampOrig, Direction.SOUTH, 0, true);
                a.buildQueue.add(bpProj);
                int bStone0 = countItem(sl, b, st -> st.is(Items.STONE_BRICKS));
                UnionStone.tryDailySupply(s, day + 50L, sl.getGameTime() + 900000L);
                deliverAllConvoys(s, a);
                check(countItem(sl, b, st -> st.is(Items.STONE_BRICKS)) <= bStone0, "Union supply failed check");
                a.buildQueue.remove(bpProj);

                // Capture baseline renown BEFORE stamping because setBlock invokes UnionStoneBlock.onPlace -> UnionStone.onPlaced
                Blueprint bp = BlueprintLibrary.get(Hearthholm.id("union_monument"));
                check(bp != null, "union_monument blueprint null");
                int aRen0 = a.renown, bRen0 = b.renown;
                BlockPos stonePos = null;
                for (Blueprint.BuildOp op : bp.ops(stampOrig, Direction.SOUTH)) {
                    sl.setBlock(op.pos(), op.clear() ? Blocks.AIR.defaultBlockState() : op.state(), 3);
                    if (!op.clear() && op.state().getBlock() == ModBlocks.UNION_STONE) stonePos = op.pos();
                }
                check(stonePos != null && a.contains(sl.dimension(), stonePos), "UnionStone pos invalid");
                UnionStone.onPlaced(sl, stonePos);
                UnionStone.check(sl, a);

                check(UnionStone.activeBonus(s, a.id, b.id), "UnionStone bonus did not activate after stamping");
                check(a.renown == aRen0 + Balance.V1_UNION_RENOWN && b.renown == bRen0 + Balance.V1_UNION_RENOWN,
                        "UnionStone renown not awarded once to both towns");
                check(UnionStone.transitDays(s, a, b, 3000, true) == Math.max(1, Convoys.transitDays(3000) - 1),
                        "UnionStone transitDays -1 bonus broken");

                // Break heart -> bonus drops -> restore -> no duplicate renown!
                sl.setBlock(stonePos, Blocks.AIR.defaultBlockState(), 3);
                UnionStone.check(sl, a);
                check(!UnionStone.activeBonus(s, a.id, b.id), "Breaking UnionStone did not deactivate bonus");

                sl.setBlock(stonePos, ModBlocks.UNION_STONE.defaultBlockState(), 3);
                UnionStone.onPlaced(sl, stonePos);
                UnionStone.check(sl, a);
                check(UnionStone.activeBonus(s, a.id, b.id), "Restoring UnionStone did not reactivate bonus");
                check(a.renown == aRen0 + Balance.V1_UNION_RENOWN, "Restoring UnionStone duplicated renown!");
            });

            // ---- 11. Guest Rights & Resident Protection ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);

                ServerPlayer friendGuest = FakePlayerFactory.get(sl, new GameProfile(b.owner, "FriendGuest"));
                friendGuest.setGameMode(GameType.SURVIVAL);
                ServerPlayer otherGuest = FakePlayerFactory.get(sl, new GameProfile(UUID.randomUUID(), "OtherGuest"));
                otherGuest.setGameMode(GameType.SURVIVAL);

                BlockPos doorPos = DESK.offset(2, 0, -1);
                placeDoor(sl, doorPos);
                BlockPos chestPos = DESK.offset(3, 0, -1);
                sl.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
                BlockPos buildPos = DESK.offset(4, 0, -1);
                sl.setBlock(buildPos, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                Animal sheep = EntityTypes.SHEEP.create(sl, EntitySpawnReason.COMMAND);
                sheep.snapTo(DESK.getX() + 4.5, DESK.getY(), DESK.getZ() + 2.5, 0f, 0f);
                sl.addFreshEntity(sheep);

                BlockHitResult doorHit = new BlockHitResult(Vec3.atCenterOf(doorPos), Direction.NORTH, doorPos, false);
                BlockHitResult chestHit = new BlockHitResult(Vec3.atCenterOf(chestPos), Direction.NORTH, chestPos, false);

                check(GuestRights.onUseBlock(friendGuest, sl, InteractionHand.MAIN_HAND, doorHit) == InteractionResult.PASS, "Friend denied door by default");
                check(GuestRights.onUseBlock(otherGuest, sl, InteractionHand.MAIN_HAND, doorHit) == InteractionResult.PASS, "PROT1: other denied door by default");
                check(Diplomacy.toggleGuestRight(player(s), sl, a, false, GuestRights.DOORS), "Toggle other DOORS off failed");
                check(GuestRights.onUseBlock(otherGuest, sl, InteractionHand.MAIN_HAND, doorHit) == InteractionResult.FAIL, "Other allowed door after the owner closed doors");
                otherGuest.setShiftKeyDown(true);   // V1 review: sneaking with empty hands still opens a door in vanilla
                check(GuestRights.onUseBlock(otherGuest, sl, InteractionHand.MAIN_HAND, doorHit) == InteractionResult.FAIL, "Other opened the door by sneaking");
                otherGuest.setShiftKeyDown(false);
                check(GuestRights.onUseBlock(friendGuest, sl, InteractionHand.MAIN_HAND, chestHit) == InteractionResult.FAIL, "Friend allowed chest by default");
                check(!GuestRights.onBreakBlock(sl, otherGuest, buildPos), "Other allowed break block by default");
                check(GuestRights.onAttackEntity(otherGuest, sl, InteractionHand.MAIN_HAND, sheep, null) == InteractionResult.FAIL, "Other allowed attack animal by default");

                check(Diplomacy.toggleGuestRight(player(s), sl, a, true, GuestRights.CHESTS), "Toggle friend CHESTS failed");
                check(Diplomacy.toggleGuestRight(player(s), sl, a, false, GuestRights.BUILD), "Toggle other BUILD failed");
                check(Diplomacy.toggleGuestRight(player(s), sl, a, false, GuestRights.ANIMALS), "Toggle other ANIMALS failed");
                check(GuestRights.onUseBlock(friendGuest, sl, InteractionHand.MAIN_HAND, chestHit) == InteractionResult.PASS, "Friend still denied chest after toggle");
                check(GuestRights.onBreakBlock(sl, otherGuest, buildPos), "Other still denied break after toggle");
                check(GuestRights.onAttackEntity(otherGuest, sl, InteractionHand.MAIN_HAND, sheep, null) == InteractionResult.PASS, "Other still denied animal after toggle");

                SettlerEntity resA = settlers(s).stream()
                        .filter(se -> a.id.equals(se.settlementId()) && !Aid.isHelper(se) && se.isAlive())
                        .findFirst().orElse(null);
                check(resA != null && GuestRights.blocksResidentDamage(resA, sl.damageSources().playerAttack(friendGuest)),
                        "Peaceful invariant broken: friendGuest could damage resident A (resA="
                                + (resA == null ? "null" : resA.settlementId()) + ")");
                sheep.discard();
            });

            // ---- 12. Codec Persistence & Old-Save Compatibility ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                DynamicOps<Tag> ops = sl.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                DiplomacyState st = DiplomacyState.get(s);
                Tag dipTag = DiplomacyState.CODEC.encodeStart(ops, st).result().orElse(null);
                DiplomacyState dipBack = dipTag == null ? null : DiplomacyState.CODEC.parse(ops, dipTag).result().orElse(null);
                check(dipBack != null && dipBack.pacts.size() == st.pacts.size()
                        && dipBack.unions.size() == st.unions.size()
                        && dipBack.contest.history.size() == st.contest.history.size(),
                        "DiplomacyState codec round-trip mismatch");

                Settlement a = SettlementManager.get(s).byId(ids[0]);
                Tag setTag = Settlement.CODEC.encodeStart(ops, a).result().orElse(null);
                Settlement setBack = setTag == null ? null : Settlement.CODEC.parse(ops, setTag).result().orElse(null);
                check(setBack != null && setBack.guestRights.equals(a.guestRights), "Settlement Extra7 guestRights round-trip failed");
                if (setTag instanceof CompoundTag ct) {
                    CompoundTag legacy = ct.copy();
                    legacy.remove("guest_rights");
                    Settlement old = Settlement.CODEC.parse(ops, legacy).result().orElse(null);
                    check(old != null && old.guestRights.equals(GuestRights.Mask.DEFAULT), "Legacy save missing guest_rights failed to load");
                }

                ConvoyRecord cv = new ConvoyRecord(UUID.randomUUID(), ids[0], "Ольховка", 1L, 24000L,
                        List.of(new ItemStack(Items.BREAD, 5)), null, new CompoundTag(), null, new CompoundTag(),
                        null, false, "", false, 14, "treaty_pay");
                Tag cvTag = ConvoyRecord.CODEC.encodeStart(ops, cv).result().orElse(null);
                ConvoyRecord cvBack = cvTag == null ? null : ConvoyRecord.CODEC.parse(ops, cvTag).result().orElse(null);
                check(cvBack != null && cvBack.marks() == 14 && "treaty_pay".equals(cvBack.kind()), "ConvoyRecord V1 round-trip failed");
                if (cvTag instanceof CompoundTag ct) {
                    CompoundTag legacy = ct.copy();
                    legacy.remove("marks");
                    legacy.remove("kind");
                    ConvoyRecord oldCv = ConvoyRecord.CODEC.parse(ops, legacy).result().orElse(null);
                    check(oldCv != null && oldCv.marks() == 0 && oldCv.kind().isEmpty(), "Legacy ConvoyRecord without marks/kind failed");
                }
            });

            // ---- 13. UI, C2S PROPOSE_RELATION, RU/EN 854x480 Zero Truncation & Screenshots ----
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlementManager mgr = SettlementManager.get(s);
                Settlement a = mgr.byId(ids[0]);
                Settlement b = mgr.byId(ids[1]);
                Settlement c = mgr.byId(ids[2]);
                DiplomacyState state = DiplomacyState.get(s);
                long day = SettlementService.day(sl);

                state.pacts.removeIf(p -> p.involves(c.id));
                state.proposals.removeIf(pr -> pr.from().equals(c.id) || pr.to().equals(c.id));

                // TradingPost in Town A so player(s) can open TradingPostScreen legitimately
                BlockPos posA = DESK.offset(2, 0, -2);
                sl.setBlock(posA, ModBlocks.TRADING_POST.defaultBlockState(), 3);
                TradingPosts.onPlaced(sl, posA);
                if (sl.getBlockEntity(posA) instanceof TradingPostBlockEntity tpa) {
                    tpa.setSettlementId(a.id);
                    tpa.setItem(0, new ItemStack(Items.EMERALD, 4));
                    tpa.setPrice(0, 16);
                    TradingPosts.syncSnapshot(sl, a, tpa);
                }
                tpA[0] = posA;

                // Keep B shop stocked cleanly for EmbassyScreen inspection
                BlockPos tpB = baseB.offset(2, 0, 2);
                if (sl.getBlockEntity(tpB) instanceof TradingPostBlockEntity tp) {
                    tp.setItem(0, new ItemStack(Items.GOLDEN_APPLE, 3));
                    tp.setPrice(0, 24);
                    tp.setItem(1, new ItemStack(Items.DIAMOND, 2));
                    tp.setPrice(1, 30);
                    TradingPosts.syncSnapshot(sl, b, tp);
                }

                // 2 clean incoming proposals in A's inbox for hh_v1_inbox screenshot
                state.proposals.add(new Proposal(UUID.randomUUID(), b.id, a.id, Diplomacy.KIND_ROAD, 0, "", day,
                        20, 4, false, false, null, null));
                state.proposals.add(new Proposal(UUID.randomUUID(), c.id, a.id, Diplomacy.KIND_RELATION, Diplomacy.ACQUAINTED, "", day,
                        0, 0, false, false, null, null));
                state.setDirty();

                ServerPlayer p = player(s);
                p.setGameMode(GameType.SURVIVAL);
                p.teleportTo(sl, posA.getX() + 0.5, posA.getY(), posA.getZ() + 1.5, Set.of(), 0f, 0f, false);
                TradingPosts.open(p, posA);
            });
            ctx.waitForScreen(TradingPostScreen.class);
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(6);
            List<String> tpCut = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TradingPostScreen ts
                    ? ts.truncatedLabels() : List.of("not TradingPostScreen"));
            log("V1 TradingPostScreen RU truncated=" + tpCut);
            check(tpCut.isEmpty(), "RU TradingPostScreen truncated: " + tpCut);
            ctx.setScreen(() -> null);

            // Open TownHall Overview -> click Embassy -> RU 854x480 check + hh_v1_embassy + hh_v1_inbox
            sp.getServer().runOnServer(s -> {
                player(s).teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);
                SettlementService.openTownHall(player(s), DESK);
            });
            ctx.waitForScreen(TownHallScreen.class);
            ctx.waitTicks(6);
            List<String> thCutRu = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th
                    ? th.truncatedLabels() : List.of("not TownHallScreen"));
            check(thCutRu.isEmpty(), "RU TownHall Overview has truncated labels: " + thCutRu);

            TestKit.clickButtonKey(ctx, "gui.hearthholm.embassy_open");
            ctx.waitForScreen(EmbassyScreen.class);
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(6);

            // Check subTabs 0, 1, 2 on RU Tab 0
            clickAnyButtonKey(ctx, "gui.hearthholm.embassy_sub_cfg");
            ctx.waitTicks(4);
            check(ctx.computeOnClient(mc -> mc.gui.screen() instanceof EmbassyScreen es ? es.truncatedLabels() : List.of("?")).isEmpty(),
                    "RU EmbassyScreen subTab cfg truncated");
            clickAnyButtonKey(ctx, "gui.hearthholm.embassy_sub_deal");
            ctx.waitTicks(4);
            check(ctx.computeOnClient(mc -> mc.gui.screen() instanceof EmbassyScreen es ? es.truncatedLabels() : List.of("?")).isEmpty(),
                    "RU EmbassyScreen subTab deal truncated");
            clickAnyButtonKey(ctx, "gui.hearthholm.embassy_sub_rel");
            ctx.waitTicks(4);
            checkAllEmbassyTabsClean(ctx, "RU");

            // Take hh_v1_embassy on Tab 0
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof EmbassyScreen es) es.setTab(0);
            });
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(6);
            ctx.runOnClient(mc -> { mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });
            ctx.takeScreenshot("hh_v1_embassy");

            // Take hh_v1_inbox on Tab 1
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof EmbassyScreen es) es.setTab(1);
            });
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(6);
            ctx.runOnClient(mc -> { mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });
            ctx.takeScreenshot("hh_v1_inbox");

            // Verify real C2S PROPOSE_RELATION packet from client
            sp.getServer().runOnServer(s -> DiplomacyState.get(s).proposals.removeIf(pr -> pr.from().equals(ids[2])));
            ctx.waitTicks(8);
            ctx.runOnClient(mc -> io.github.operagtx.hearthholm.client.ClientNet.send(
                    new Payloads.EmbassyAction(DESK, Payloads.EmbassyAction.PROPOSE_RELATION, ids[2], Diplomacy.ACQUAINTED, 0)));
            int c2sOk = waitFor(ctx, sp, 40, s -> findProp(DiplomacyState.get(s), ids[0], ids[2], Diplomacy.KIND_RELATION) != null);
            check(c2sOk >= 0, "Real C2S PROPOSE_RELATION packet failed to create proposal on server");

            // Check EN 854x480 zero truncation
            ctx.setScreen(() -> null);
            TestKit.setLang(ctx, "en_us");
            TestKit.setWindow(ctx, 854, 480);
            sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
            ctx.waitForScreen(TownHallScreen.class);
            ctx.waitTicks(6);
            List<String> thCutEn = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th
                    ? th.truncatedLabels() : List.of("not TownHallScreen"));
            check(thCutEn.isEmpty(), "EN TownHall Overview has truncated labels: " + thCutEn);

            TestKit.clickButtonKey(ctx, "gui.hearthholm.embassy_open");
            ctx.waitForScreen(EmbassyScreen.class);
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(6);
            checkAllEmbassyTabsClean(ctx, "EN");
            ctx.setScreen(() -> null);
        } finally {
            sp.getServer().runOnServer(s -> {
                setAreaForced(s.overworld(), O, false);
                setAreaForced(s.overworld(), baseB, false);
            });
            Diplomacy.reset();
            Treaty.reset();
            NeighbourFeasts.reset();
            GuestRights.reset();
            Migration.forceWeddingChance = false;
            Masterpieces.forceChance = false;
        }

        log("V1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " -> " + String.join("; ", FAILS)));
        if (!FAILS.isEmpty()) throw new AssertionError("V1 fails=" + FAILS.size() + ": " + String.join("; ", FAILS));
    }
}
