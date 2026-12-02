package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.ExpeditionScreen;
import io.github.operagtx.hearthholm.client.screen.TradeScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.trader.TraderEntity;
import io.github.operagtx.hearthholm.expedition.Destinations;
import io.github.operagtx.hearthholm.expedition.Expeditions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.quest.StoryChain;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.HarborState;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.council.BlueprintFacts;
import io.github.operagtx.hearthholm.town.port.Harbor;
import io.github.operagtx.hearthholm.town.port.SeaTrip;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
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
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave T4 Client GameTest (HH_FAST_T4): the harbour.
 * 1. The pier (blueprint stamped west of the town hall): no water -> no harbour (message), water -> stands (renown,
 *    chronicle), a second post does not take over; the blueprint is tier 1 and the council never builds it.
 * 2. Fishing boats: three fishers, two boats - two sail (hidden, unhurt), the third waits, all bring a sea catch; a trip
 *    cut by a broken post ends at once, visible, with no catch.
 * 3. The trading ship: arrives at the post, deterministic offers, buying takes marks and the ship's own stock (not the
 *    caravan's), a far trade action is refused, the ship leaves.
 * 4. Sea expeditions: the board shows the sea destination only while the harbour stands; the dispatch check agrees.
 * 5. Codec round trip + an old save without the harbour; screenshots hh_t4_harbor, hh_t4_ship, hh_t4_board.
 */
final class WaveT4Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveT4Test() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("T4 FAIL: " + m);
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

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    private static Settlement town(MinecraftServer s) {
        return SettlementService.deskSettlement(s.overworld(), DESK);
    }

    private static SettlerEntity spawnFisher(ServerLevel sl, Settlement st, BlockPos pos) {
        SettlerEntity s = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        s.setup(SettlerProfile.random(sl.getRandom()), st.id);
        s.markArrived();
        s.setFood(SettlerEntity.MAX_FOOD);
        s.setHealth(s.getMaxHealth());
        s.setProfession(Professions.FISHER);
        s.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.FISHING_ROD));
        s.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(s);
        ResidentRecord rec = new ResidentRecord(s.getUUID(), s.profile());
        rec.profession = Professions.FISHER.id();
        st.residents.add(rec);
        st.assignBeds();
        s.syncRecord();
        return s;
    }

    private static int marks(ServerLevel sl, Settlement st) {
        int n = 0;
        for (Container c : Storage.resolve(sl, st.storagePositions()))
            for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(ModItems.HEARTH_MARK)) n += c.getItem(i).getCount();
        return n;
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("T4 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("title @a clear");

        // the pier: stake on the shore west of the hall, facing west; the deck runs x = -14 .. -26, z = 0 .. 6
        final BlockPos stake = O.offset(-12, 0, 3);
        final Direction facing = Direction.WEST;
        final BlockPos[] post = {null};
        final UUID[] fishers = new UUID[3];
        final UUID[] ship = {null};
        final int oldTrip = Balance.HARBOR_TRIP_TICKS;
        Balance.HARBOR_TRIP_TICKS = 240;   // test-only: short trips

        try {
            // ---- 1. the pier --------------------------------------------------------------------------------------
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                ServerPlayer p = player(s);
                p.setGameMode(GameType.CREATIVE);
                Settlement st = town(s);
                st.harbor = new HarborState();
                // a dry pit now (the water comes later), grass shore at x >= -13
                for (int dx = -44; dx <= -1; dx++) {
                    for (int dz = -10; dz <= 16; dz++) {
                        for (int dy = 0; dy <= 6; dy++) sl.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                        boolean sea = dx <= -14;
                        for (int dy = 1; dy <= 4; dy++) sl.setBlock(O.offset(dx, -dy, dz), sea ? Blocks.AIR.defaultBlockState() : Blocks.DIRT.defaultBlockState(), 2);
                        sl.setBlock(O.offset(dx, -5, dz), Blocks.STONE.defaultBlockState(), 2);
                        if (!sea) sl.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    }
                }
                Blueprint bp = BlueprintLibrary.get(Harbor.id());
                check(bp != null, "harbor blueprint missing");
                if (bp == null) return;
                check(BlueprintLibrary.requiredTier(bp.id()) == 1, "harbor blueprint should open at the hamlet");
                check(!BlueprintFacts.allowed(bp.id()), "the council must never build the harbor");
                for (Blueprint.BuildOp op : bp.ops(stake, facing)) {
                    if (op.clear()) continue;
                    if (op.state().getBlock() == ModBlocks.HARBOR_POST) continue;   // placed last, like a builder's heart block
                    sl.setBlock(op.pos(), op.state(), 3);
                }
                for (Blueprint.BuildOp op : bp.ops(stake, facing)) {
                    if (!op.clear() && op.state().getBlock() == ModBlocks.HARBOR_POST) {
                        sl.setBlock(op.pos(), op.state(), 3);
                        post[0] = op.pos();
                    }
                }
                check(post[0] != null && post[0].equals(st.harbor.post), "the mooring post did not register: " + st.harbor.post);
                if (post[0] == null) return;
                int built = Harbor.builtBlocks(sl, post[0]);
                log("T4 pier built blocks=" + built + " post=" + post[0].toShortString());
                check(built >= Balance.HARBOR_MIN_BLOCKS, "the stamped pier counts too few blocks: " + built);
                check(!st.harbor.stands && st.harbor.waterWarned, "a pier over a dry pit must not stand (and warns once)");
            });

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                int renown0 = st.renown;
                // fill the bay: 4 deep, the surface level with the deck
                for (int dx = -44; dx <= -14; dx++)
                    for (int dz = -10; dz <= 16; dz++)
                        for (int dy = 1; dy <= 4; dy++) {
                            BlockPos w = O.offset(dx, -dy, dz);
                            if (sl.getBlockState(w).isAir()) sl.setBlock(w, Blocks.WATER.defaultBlockState(), 2);
                        }
                Harbor.check(sl, st);
                int[] w = Harbor.water(sl, post[0]);
                log("T4 water=" + w[0] + " deep=" + w[1]);
                check(Harbor.stands(st), "the pier over open water must stand (water " + w[0] + ", deep " + w[1] + ")");
                check(st.renown == renown0 + Balance.HARBOR_RENOWN, "first pier gives renown " + Balance.HARBOR_RENOWN + ": " + (st.renown - renown0));
                check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_HARBOR.equals(c.kind())), "no chronicle entry for the pier");
                // a second post on the shore never takes over
                BlockPos second = O.offset(-12, 0, 10);
                sl.setBlock(second, ModBlocks.HARBOR_POST.defaultBlockState(), 3);
                check(post[0].equals(st.harbor.post), "a second post took over the working pier");
                sl.removeBlock(second, false);
            });

            // ---- 2. fishing boats ---------------------------------------------------------------------------------
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                for (int i = 0; i < 3; i++) {
                    BlockPos marker = O.offset(-13, 0, -6 + i * 3);
                    sl.setBlock(marker, ModBlocks.FISHING_MARKER.defaultBlockState().setValue(WorkSiteBlock.FACING, Direction.WEST), 3);
                    SettlementService.onWorkSitePlaced(sl, marker, p);
                    fishers[i] = spawnFisher(sl, st, O.offset(-10, 0, -6 + i * 3)).getUUID();
                }
                check(Harbor.boats(st) == Balance.HARBOR_BOATS, "boats below a town: " + Harbor.boats(st));
            });
            int sailed = waitFor(ctx, sp, 900, s -> town(s).harbor.atSea.size() >= Balance.HARBOR_BOATS);
            check(sailed >= 0, "two fishers did not take the boats out");
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                check(st.harbor.atSea.size() == Balance.HARBOR_BOATS, "more boats at sea than the harbour has: " + st.harbor.atSea.size());
                for (UUID id : st.harbor.atSea) {
                    SettlerEntity e = s.overworld().getEntity(id) instanceof SettlerEntity se ? se : null;
                    check(e != null && e.isInvisible() && e.atSea(), "a fisher at sea is visible");
                    if (e != null) {
                        float hp = e.getHealth();
                        e.hurtServer(s.overworld(), s.overworld().damageSources().generic(), 4f);
                        check(e.getHealth() == hp, "a fisher at sea took harm");
                    }
                }
            });
            int back = waitFor(ctx, sp, 1200, s -> town(s).stats.getOrDefault("sea_trips", 0) >= 2);
            check(back >= 0, "the two boats did not come back");
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                int caught = 0;
                for (UUID id : fishers) {
                    if (!(s.overworld().getEntity(id) instanceof SettlerEntity e)) continue;
                    if (st.harbor.lastTrip.containsKey(id) && !st.harbor.atSea.contains(id)) {
                        check(!e.isInvisible() && !e.atSea(), "a fisher back from the sea stays hidden");
                        for (ItemStack it : e.inventory().getItems()) if (it.is(net.minecraft.tags.ItemTags.FISHES)) caught += it.getCount();
                    }
                }
                log("T4 sea_trips=" + st.stats.getOrDefault("sea_trips", 0) + " sea_fish=" + st.stats.getOrDefault("sea_fish", 0) + " fish in pockets=" + caught);
                check(st.stats.getOrDefault("sea_fish", 0) > 0, "no fish from two sea trips");
            });
            // the third fisher takes a freed boat; breaking the post ends his trip with no catch
            int third = waitFor(ctx, sp, 900, s -> {
                Settlement st = town(s);
                for (UUID id : fishers) if (st.harbor.atSea.contains(id) && st.stats.getOrDefault("sea_trips", 0) == 2) return true;
                return false;
            });
            check(third >= 0, "the third fisher never got a boat");
            final UUID[] cut = {null};
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                cut[0] = st.harbor.atSea.isEmpty() ? null : st.harbor.atSea.iterator().next();
                sl.removeBlock(post[0], false);
                Harbor.check(sl, st);
                check(!Harbor.stands(st) && st.harbor.post == null, "a broken post leaves the harbour standing");
            });
            ctx.waitTicks(30);
            sp.getServer().runOnServer(s -> {
                Settlement st = town(s);
                check(st.harbor.atSea.isEmpty(), "boats stay at sea without a harbour");
                if (cut[0] != null && s.overworld().getEntity(cut[0]) instanceof SettlerEntity e) {
                    check(!e.isInvisible() && !e.atSea(), "the cut trip left the fisher hidden");
                }
                check(st.stats.getOrDefault("sea_trips", 0) == 2, "a cut trip counted as a finished one");
                SettlerEntity any = s.overworld().getEntity(fishers[0]) instanceof SettlerEntity e ? e : null;
                check(any == null || !Harbor.canSail(s.overworld(), st, any), "boats sail without a harbour");
                // the post goes back: the harbour stands again (no second renown)
                int renown0 = st.renown;
                s.overworld().setBlock(post[0], ModBlocks.HARBOR_POST.defaultBlockState().rotate(Blueprint.rotation(facing)), 3);
                check(Harbor.stands(st), "the restored post did not bring the harbour back");
                check(st.renown == renown0, "a restored pier gave renown again");
                // fishers stay ashore for the rest of the test
                for (UUID id : fishers) st.harbor.lastTrip.put(id, SettlementService.day(s.overworld()));
            });

            // ---- 3. the trading ship ------------------------------------------------------------------------------
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                ServerPlayer p = player(s);
                TraderEntity t = Harbor.shipArrive(sl, st);
                check(t != null && t.isShip() && st.harbor.shipHere(sl.getGameTime()), "the trading ship did not moor");
                if (t == null) return;
                ship[0] = t.getUUID();
                check(t.distanceToSqr(post[0].getX() + 0.5, post[0].getY(), post[0].getZ() + 0.5) < 16, "the sea merchant stands away from the post");
                List<CaravanCatalog.Offer> a = Harbor.shipOffers(st), b = Harbor.shipOffers(st);
                check(a.size() == Balance.HARBOR_SHIP_OFFERS, "ship offers below a town: " + a.size());
                boolean same = a.size() == b.size();
                for (int i = 0; same && i < a.size(); i++) same = ItemStack.matches(a.get(i).stack(), b.get(i).stack()) && a.get(i).price() == b.get(i).price();
                check(same, "ship offers are not deterministic for one visit");
                check(a.stream().noneMatch(o -> o.stack().is(Items.HEART_OF_THE_SEA)), "the heart of the sea is sold below a town");
                Views.Trade view = Caravan.view(sl, st, post[0], p, Harbor.SHIP_VENDOR);
                check(view.trader().getString().equals("Торговый корабль"), "ship trade title: " + view.trader().getString());

                Storage.insert(Storage.resolve(sl, st.storagePositions()), new ItemStack(ModItems.HEARTH_MARK, 64));
                int before = marks(sl, st);
                int caravanBefore = Caravan.boughtCount(st, -1, 0);
                // a far trade action is refused
                p.teleportTo(sl, post[0].getX() + 60.5, post[0].getY() + 2, post[0].getZ() + 0.5, Set.of(), 0f, 0f, false);
                Caravan.handle(p, new Payloads.TradeAction(post[0], Payloads.TradeAction.BUY, 0, Harbor.SHIP_VENDOR));
                check(marks(sl, st) == before, "a far trade action bought from the ship");
                p.teleportTo(sl, post[0].getX() + 1.5, post[0].getY(), post[0].getZ() + 0.5, Set.of(), 0f, 0f, false);
                Caravan.handle(p, new Payloads.TradeAction(post[0], Payloads.TradeAction.BUY, 0, Harbor.SHIP_VENDOR));
                int price = a.getFirst().price();
                check(marks(sl, st) == before - price, "buying from the ship took " + (before - marks(sl, st)) + " marks, price " + price);
                check(Caravan.remainingStock(st, Harbor.SHIP_VENDOR, 0, a.getFirst()) == a.getFirst().maxStock() - 1, "the ship stock did not go down");
                check(Caravan.boughtCount(st, -1, 0) == caravanBefore, "a ship purchase touched the caravan stock");
                look(p, post[0].getX() + 7.5, post[0].getY() + 6, post[0].getZ() + 9.5, post[0].getX() - 1.0, post[0].getY(), post[0].getZ() + 0.5);
            });
            ctx.waitTicks(4);
            ctx.setScreen(() -> null);   // the buy above re-sent the trade screen
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> { mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });
            ctx.takeScreenshot("hh_t4_harbor");

            sp.getServer().runOnServer(s -> {
                if (s.overworld().getEntity(ship[0]) instanceof TraderEntity t) Caravan.openFromTrader(player(s), t);
            });
            ctx.waitForScreen(TradeScreen.class);
            ctx.getInput().setCursorPos(6, 6);   // no tooltip over the offers
            ctx.waitTicks(8);
            ctx.takeScreenshot("hh_t4_ship");
            ctx.setScreen(() -> null);

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                Harbor.shipDepart(sl, st);
                check(!st.harbor.shipHere(sl.getGameTime()) && st.harbor.shipTrader == null, "the ship did not leave");
                check(Harbor.daysToShip(sl, st) == Balance.HARBOR_SHIP_PERIOD, "next ship not in " + Balance.HARBOR_SHIP_PERIOD + " days: " + Harbor.daysToShip(sl, st));
            });
            ctx.waitTicks(4);
            sp.getServer().runOnServer(s -> check(ship[0] == null || s.overworld().getEntity(ship[0]) == null, "the sea merchant stayed after the ship left"));

            // ---- 4. sea expeditions -------------------------------------------------------------------------------
            final BlockPos table = DESK.offset(-2, 0, 1);
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                sl.setBlock(table, ModBlocks.EXPEDITION_TABLE.defaultBlockState(), 3);
                String sea = Harbor.seaDestination(st);
                check(Destinations.byId(sea) != null, "sea destination not registered: " + sea);
                List<String> board = StoryChain.boardDestinations(st);
                check(board.contains(sea) && board.size() == 3, "the board misses the sea destination: " + board);
                check(Harbor.offersDestination(st, sea), "dispatch check refuses the sea destination on the board");
                Views.ExpeditionBoard v = Expeditions.buildBoardView(sl, st, table);
                check(v.destinations().stream().anyMatch(d -> d.id().equals(sea)), "board view without the sea destination");
                for (String other : Harbor.SEA_DESTINATIONS) {
                    if (!other.equals(sea)) check(!Harbor.offersDestination(st, other), "a sea destination not on the board is offered: " + other);
                }
                for (String id : Harbor.SEA_DESTINATIONS) check(!Destinations.all().contains(Destinations.byId(id)), "sea destination in the random rotation: " + id);
                player(s).teleportTo(sl, table.getX() + 0.5, table.getY(), table.getZ() + 2.5, Set.of(), 180f, 20f, false);
                Expeditions.openTable(player(s), table);
            });
            ctx.waitForScreen(ExpeditionScreen.class);
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(8);
            ctx.takeScreenshot("hh_t4_board");
            ctx.setScreen(() -> null);
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                String sea = Harbor.seaDestination(st);
                st.harbor.stands = false;
                check(!StoryChain.boardDestinations(st).contains(sea) || st.expeditionDestinations.contains(sea), "the board keeps the sea destination without a harbour");
                check(!Harbor.offersDestination(st, sea), "dispatch check offers the sea without a harbour");
                Harbor.check(sl, st);
                check(Harbor.stands(st), "the harbour did not come back on check");

                // ---- 5. codec ----------------------------------------------------------------------------------
                Tag tag = Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).result().orElse(null);
                Settlement back2 = tag == null ? null : Settlement.CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(null);
                check(back2 != null && back2.harbor.stands && post[0].equals(back2.harbor.post)
                        && back2.harbor.lastTrip.size() == st.harbor.lastTrip.size() && back2.harbor.atSea.isEmpty()
                        && back2.harbor.lastShipDay == st.harbor.lastShipDay, "settlement codec lost the harbour");
                if (tag instanceof net.minecraft.nbt.CompoundTag ct) {
                    net.minecraft.nbt.CompoundTag legacy = ct.copy();
                    legacy.remove("harbor");
                    Settlement old = Settlement.CODEC.parse(NbtOps.INSTANCE, legacy).result().orElse(null);
                    check(old != null && old.harbor.post == null && !old.harbor.stands, "an old save without the harbour failed to load");
                }
            });
        } finally {
            Balance.HARBOR_TRIP_TICKS = oldTrip;
        }

        log("T4 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " -> " + String.join("; ", FAILS)));
        if (!FAILS.isEmpty()) throw new AssertionError("T4 fails=" + FAILS.size() + ": " + String.join("; ", FAILS));
    }
}
