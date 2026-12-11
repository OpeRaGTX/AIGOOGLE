package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.town.Loot;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave N2: the owner's survival playtest bug list.
 * <ol>
 *   <li>a settler never keeps the sleeping pose after waking (orphaned sleep of a chunk reload, stale pose) while a real night's sleep still works;</li>
 *   <li>the smith smelts raw ore with coal into ingots, the nugget to ingot recipe is gone, a missing ore shows the "lacks" verdict;</li>
 *   <li>Ashborn raid drops are claimed, kept from despawning, collected by a guard (whole settlement, also during the alarm) and deposited;</li>
 *   <li>the rift core closes after N sword hits (pickaxe only scratches, mining is impossible);</li>
 *   <li>the town hall desk may be removed and placed anywhere in the radius within the grace period: residents and buildings stay, the center moves.</li>
 * </ol>
 */
final class WaveN2BugsTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN2BugsTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N2 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static void bed(ServerLevel sl, BlockPos foot, Direction facing) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, facing);
        sl.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
        sl.setBlock(foot.relative(facing), b.setValue(BedBlock.PART, BedPart.HEAD), 3);
    }

    private static SettlerEntity resident(ServerLevel sl, Settlement st, int nameIdx, boolean female, int preset, Profession prof, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(nameIdx, female, Appearance.PRESETS.get(preset).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1);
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

    private static void drop(MinecraftServer server, SettlerEntity e) {
        if (e == null) return;
        Settlement st = town(server);
        if (st != null) st.removeResident(e.getUUID());
        e.discard();
    }

    /** Puts the stacks into free slots of the warehouse chests (the blueprint stock already fills most of them: bulk blocks are overwritten when needed). */
    private static void addToWarehouse(ServerLevel sl, Settlement st, ItemStack... stacks) {
        List<Container> boxes = Storage.resolve(sl, st.storagePositions());
        for (ItemStack stack : stacks) {
            boolean placed = false;
            for (int pass = 0; pass < 2 && !placed; pass++) {
                for (Container c : boxes) {
                    for (int i = 0; i < c.getContainerSize() && !placed; i++) {
                        ItemStack cur = c.getItem(i);
                        if (pass == 0 ? cur.isEmpty() : (cur.is(Items.COBBLESTONE) || cur.is(Items.OAK_PLANKS) || cur.is(Items.SPRUCE_PLANKS) || cur.is(Items.OAK_LOG))) {
                            c.setItem(i, stack);
                            placed = true;
                        }
                    }
                    if (placed) break;
                }
            }
            if (!placed) throw new AssertionError("no room in the warehouse for " + stack);
        }
    }

    private static void aimCamera(ServerPlayer p, ServerLevel sl, double camX, double camY, double camZ, double tx, double ty, double tz) {
        double dx = tx - camX, dz = tz - camZ, dy = ty - (camY + 1.62);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        p.teleportTo(sl, camX, camY, camZ, Set.of(), yaw, pitch, false);
    }

    private static void shot(ClientGameTestContext ctx, TestSingleplayerContext sp, String name, boolean hideChat) {
        sp.getConnection().waitForChunksRender();
        if (hideChat) ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.HIDDEN));
        ctx.waitTicks(6);
        ctx.takeScreenshot(name);
        if (hideChat) ctx.runOnClient(mc -> mc.options.chatVisibility().set(ChatVisiblity.FULL));
    }

    /** The client's selected hotbar slot (what the first-person hand shows in the screenshot; the client tells the server). */
    private static void clientSlot(ClientGameTestContext ctx, int slot) {
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(slot));
        ctx.waitTicks(3);
    }

    private static String statusKey(SettlerEntity e) {
        return e.status().getContents() instanceof TranslatableContents tc ? tc.getKey() : e.status().getString();
    }

    // =====================================================================================================

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("N2 BUGS TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        ctx.waitTicks(80);
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runOnServer(server -> {
            Settlement st = town(server);
            st.alarm = false;
            st.rescan(server.overworld());
            log("N2 setup: center=" + st.center.toShortString() + " radius=" + st.radius() + " hall=" + st.hallValid() + " wh=" + st.warehouseValid()
                    + " residents=" + st.residents.size());
        });

        sleepPose(ctx, sp);
        smith(ctx, sp);
        loot(ctx, sp);
        rift(ctx, sp);
        hall(ctx, sp);

        log("N2 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveN2BugsTest failed: " + FAILS);
    }

    // ---- 1. sleeping pose ------------------------------------------------------------------------------

    private static void sleepPose(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final SettlerEntity[] f = new SettlerEntity[1];
        final BlockPos[] head = new BlockPos[1];
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            BlockPos pad = O.offset(-8, 0, 17);
            bed(sl, pad, Direction.SOUTH);
            head[0] = pad.south();
            SettlerEntity e = resident(sl, st, 3, false, 2, Professions.FARMER, pad.offset(5, 0, 0));
            e.record().bed = head[0];
            e.syncRecord();
            f[0] = e;
            // what a chunk reload does: vanilla restores the saved sleeping position and pose while the brain starts empty - here at day time
            boolean ok = e.startSleeping(head[0]);
            check(ok && e.isSleeping() && e.getPose() == Pose.SLEEPING, "forced sleep must put the settler to bed (started=" + ok + ")");
        });
        ctx.waitTicks(70);
        sp.getServer().runOnServer(server -> {
            SettlerEntity e = f[0];
            log("N2 sleep orphan: sleeping=" + e.isSleeping() + " pose=" + e.getPose() + " act=" + e.brain().currentActivity() + " pos=" + e.blockPosition().toShortString());
            check(!e.isSleeping() && e.getPose() != Pose.SLEEPING, "an orphaned sleep (day, brain not in the sleep activity) must end: sleeping=" + e.isSleeping() + " pose=" + e.getPose());
            // the safety net on its own: a stale SLEEPING pose without a sleeping position
            long fixes0 = e.sleepFixes();
            e.setPose(Pose.SLEEPING);
            check(e.getPose() == Pose.SLEEPING, "test setup: pose must be SLEEPING");
            f[0].getNavigation().stop();
            log("N2 sleep stale pose forced, fixes0=" + fixes0);
        });
        ctx.waitTicks(25);
        final long[] fixes = new long[1];
        sp.getServer().runOnServer(server -> {
            SettlerEntity e = f[0];
            fixes[0] = e.sleepFixes();
            log("N2 sleep stale pose: pose=" + e.getPose() + " fixes=" + fixes[0]);
            check(e.getPose() != Pose.SLEEPING, "the safety net must clear a stale SLEEPING pose");
            check(fixes[0] >= 1, "the safety net must count its fix");
        });
        // a genuine night's sleep must NOT be broken by the net
        sp.getServer().runCommand("time set 14000");
        boolean asleep = false;
        for (int i = 0; i < 90 && !asleep; i++) {
            ctx.waitTicks(10);
            final boolean[] a = {false};
            sp.getServer().runOnServer(server -> a[0] = f[0].isSleeping() && f[0].getPose() == Pose.SLEEPING);
            asleep = a[0];
        }
        check(asleep, "the settler must walk to his bed and sleep at night");
        sp.getServer().runCommand("time set 14000");
        ctx.waitTicks(100);
        sp.getServer().runOnServer(server -> {
            SettlerEntity e = f[0];
            log("N2 sleep night: sleeping=" + e.isSleeping() + " pose=" + e.getPose() + " fixes=" + e.sleepFixes() + " (was " + fixes[0] + ")");
            check(e.isSleeping() && e.getPose() == Pose.SLEEPING, "a settler asleep in his bed must stay asleep through the night");
            check(e.sleepFixes() == fixes[0], "the net must not touch a settler who sleeps properly");
        });
        sp.getServer().runCommand("time set 1000");
        boolean up = false;
        for (int i = 0; i < 40 && !up; i++) {
            ctx.waitTicks(10);
            final boolean[] a = {false};
            sp.getServer().runOnServer(server -> a[0] = !f[0].isSleeping() && f[0].getPose() != Pose.SLEEPING);
            up = a[0];
        }
        check(up, "in the morning the settler must get up with a standing pose");
        sp.getServer().runOnServer(server -> drop(server, f[0]));
        log("N2 sleep pose section done");
    }

    // ---- 2. smith: smelting -------------------------------------------------------------------------------

    private static void smith(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final SettlerEntity[] smith = new SettlerEntity[1];
        final BlockPos[] anvilRef = new BlockPos[1];
        final int[] ing0 = new int[1], raw0 = new int[1], coal0 = new int[1], nug0 = new int[1];
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            // recipes: ingots only by smelting/blasting, never by packing nuggets
            for (Item ingot : List.of(Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT)) {
                var opts = Recipes.usable(sl, ingot, Workshop.SMITHY, true);
                boolean anyCraft = opts.stream().anyMatch(o -> !o.cooking());
                boolean anyNugget = opts.stream().anyMatch(o -> o.inputs().stream().anyMatch(i -> i.items().anyMatch(h -> h.value() == Items.IRON_NUGGET || h.value() == Items.GOLD_NUGGET || h.value() == Items.COPPER_NUGGET)));
                log("N2 smith recipes " + ingot + ": options=" + opts.size() + " crafting=" + anyCraft + " nuggetInput=" + anyNugget);
                check(!opts.isEmpty(), "no way to make " + ingot);
                check(!anyCraft && !anyNugget, "the smith must not craft " + ingot + " from nuggets");
                check(opts.stream().allMatch(o -> o.cooking()), "every recipe for " + ingot + " must be smelting/blasting");
            }
            check(!Recipes.usable(sl, Items.IRON_NUGGET, Workshop.SMITHY, true).isEmpty(), "nuggets themselves stay craftable (from ingots) for the recipes that need them");
            check(Recipes.usable(sl, Items.IRON_INGOT, Workshop.SMITHY, false).isEmpty(), "smelting needs a furnace in the workshop");

            // a real smithy room: anvil + furnace + torch + bed + door
            BlockState planks = Blocks.OAK_PLANKS.defaultBlockState(), roof = Blocks.SPRUCE_PLANKS.defaultBlockState();
            box(sl, 16, 0, -11, 22, 3, -6, planks, roof);
            door(sl, O.offset(19, 0, -6));
            BlockPos anvil = O.offset(17, 0, -10);
            anvilRef[0] = anvil;
            sl.setBlock(anvil, ModBlocks.SMITH_ANVIL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(O.offset(21, 0, -10), Blocks.FURNACE.defaultBlockState().setValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT, true), 3);   // lit: it is the forge of the screenshot
            sl.setBlock(O.offset(19, 2, -10), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            bed(sl, O.offset(21, 0, -8), Direction.SOUTH);
            SettlementService.onWorkshopPlaced(sl, anvil, p);
            st.rescan(sl);
            BuildingRecord shop = CraftPlanner.workshop(st, Workshop.SMITHY);
            log("N2 smithy building: " + (shop == null ? "NONE" : "problem='" + shop.problem() + "' furnace=" + shop.has(BuildingRecord.FURNACE) + " stations=" + shop.stations().size()));
            check(shop != null && shop.valid() && shop.has(BuildingRecord.FURNACE), "the smithy room must be a valid building with a furnace");

            // the warehouse: ore, fuel and a decoy pile of nuggets
            addToWarehouse(sl, st, new ItemStack(Items.RAW_IRON, 12), new ItemStack(Items.COAL, 8), new ItemStack(Items.IRON_NUGGET, 27), new ItemStack(Items.IRON_ORE, 4));
            ing0[0] = stock(server, Items.IRON_INGOT);
            raw0[0] = stock(server, Items.RAW_IRON);
            coal0[0] = stock(server, Items.COAL);
            nug0[0] = stock(server, Items.IRON_NUGGET);
            // wave P1: idle smiths turn iron above GOODS_MIN_IRON into trade goods; the stock here is above it, so keep the ingots for this check
            Balance.GOODS_MIN_IRON = 10_000;
            SettlementService.setOrder(st, Items.IRON_INGOT, ing0[0] + 5);
            SettlementService.setOrder(st, Items.COPPER_INGOT, 4);   // no copper ore anywhere: the planner must say what is missing
            log("N2 smith stock: ingots=" + ing0[0] + " raw=" + raw0[0] + " coal=" + coal0[0] + " nuggets=" + nug0[0]);

            SettlerEntity s = resident(sl, st, 5, false, 4, Professions.SMITH, O.offset(19, 0, -8));
            smith[0] = s;
            // the lacking verdict for copper: ore missing -> a reason, no plan
            var stock = CraftPlanner.stock(Storage.resolve(sl, st.storagePositions()));
            var v = CraftPlanner.evaluate(sl, st, Workshop.SMITHY, new Settlement.Order(Items.COPPER_INGOT, 4), stock, shop, true);
            log("N2 smith copper verdict: plan=" + v.plan() + " status='" + v.status().getString() + "'");
            check(v.plan() == null, "copper ingots without copper ore must not be craftable");
            check(v.status().getString().length() > 3, "the missing ore must be explained");
        });

        boolean made = false;
        for (int i = 0; i < 90 && !made; i++) {
            ctx.waitTicks(40);
            final boolean[] ok = {false};
            sp.getServer().runOnServer(server -> ok[0] = stock(server, Items.IRON_INGOT) >= ing0[0] + 3);
            made = ok[0];
        }
        final boolean madeFinal = made;
        sp.getServer().runOnServer(server -> {
            Settlement st = town(server);
            int ing = stock(server, Items.IRON_INGOT), raw = stock(server, Items.RAW_IRON), coal = stock(server, Items.COAL), nug = stock(server, Items.IRON_NUGGET);
            long used = st.stats.getOrDefault(Fuel.USED, 0);
            log("N2 smith result: ingots " + ing0[0] + "->" + ing + " raw " + raw0[0] + "->" + raw + " coal " + coal0[0] + "->" + coal + " nuggets " + nug0[0] + "->" + nug
                    + " fuelUsed=" + used + " smithAct=" + smith[0].brain().currentActivity() + " status=" + statusKey(smith[0]));
            log("N2 smith pockets: " + smith[0].inventory().getItems().stream().filter(x -> !x.isEmpty()).map(ItemStack::toString).toList()
                    + " hand=" + smith[0].getMainHandItem() + " crafted=" + st.stats.getOrDefault("crafted", 0) + " smelted=" + st.stats.getOrDefault("smelted", 0)
                    + " furnace=" + (server.overworld().getBlockEntity(O.offset(21, 0, -10)) instanceof net.minecraft.world.Container f
                        ? java.util.List.of(f.getItem(0), f.getItem(1), f.getItem(2)) : "none"));
            check(madeFinal, "the smith did not smelt the ore into ingots");
            Balance.GOODS_MIN_IRON = 32;
            check(raw < raw0[0] || stock(server, Items.IRON_ORE) < 4, "ore must be consumed by smelting");
            check(coal < coal0[0] && used >= 1, "coal must be burnt as fuel");
            check(nug == nug0[0], "the nuggets must stay untouched (no nugget to ingot crafting)");
        });
        // second round for the screenshot: the smith at the anvil while the forge works
        sp.getServer().runOnServer(server -> {
            Settlement st = town(server);
            SettlementService.setOrder(st, Items.IRON_INGOT, stock(server, Items.IRON_INGOT) + 4);
        });
        boolean atAnvil = false;
        for (int i = 0; i < 160 && !atAnvil; i++) {
            ctx.waitTicks(5);
            final boolean[] ok = {false};
            sp.getServer().runOnServer(server -> ok[0] = smith[0].blockPosition().distSqr(anvilRef[0]) <= 9 && statusKey(smith[0]).endsWith("crafting"));
            atAnvil = ok[0];
        }
        log("N2 smith at the anvil crafting: " + atAnvil);
        sp.getServer().runOnServer(server -> {
            BlockPos a = anvilRef[0];
            aimCamera(player(server), server.overworld(), a.getX() + 3.4, a.getY(), a.getZ() + 3.4, a.getX() + 1.8, a.getY() + 0.7, a.getZ() + 0.5);   // from the room's middle: anvil, smith and furnace in one view
        });
        clientSlot(ctx, 7);
        shot(ctx, sp, "hh_n2_02_smith_smelting", true);
        sp.getServer().runOnServer(server -> {
            Settlement st = town(server);
            st.orders.removeIf(o -> o.item() == Items.IRON_INGOT || o.item() == Items.COPPER_INGOT);
            drop(server, smith[0]);
        });
        log("N2 smith section done");
    }

    // ---- 4. Ashborn loot ---------------------------------------------------------------------------------

    private static final Set<Item> VALUABLE = Set.of(Items.CHARCOAL, Items.FLINT, Items.IRON_NUGGET, ModItems.HEARTH_MARK, Items.IRON_INGOT, Items.LEATHER, Items.COAL);

    /** Spawns brutes at {@code at} and kills them with the guard's blow until some valuable drop lies there; returns the claimed drop entities. */
    private static List<ItemEntity> kill(ServerLevel sl, SettlerEntity guard, BlockPos at) {
        for (int attempt = 0; attempt < 25; attempt++) {
            AshbornEntity brute = ModEntities.ASH_BRUTE.create(sl, EntitySpawnReason.COMMAND);
            brute.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
            sl.addFreshEntity(brute);
            brute.hurtServer(sl, sl.damageSources().mobAttack(guard), 1000f);
            check(!brute.isAlive(), "the brute must die");
            List<ItemEntity> items = sl.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(5, 3, 5), e -> true);
            if (items.stream().anyMatch(i -> VALUABLE.contains(i.getItem().getItem()))) return items;
        }
        return List.of();
    }

    private static void loot(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final SettlerEntity[] guard = new SettlerEntity[1];
        final Map<Item, Integer> expected = new HashMap<>();
        final List<java.util.UUID> dropIds = new ArrayList<>();
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.alarm = false;
            BlockPos at = st.center.offset(20, 0, 0).atY(O.getY());
            SettlerEntity g = resident(sl, st, 6, false, 5, Professions.GUARD, O.offset(6, 0, 10));
            guard[0] = g;
            g.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            int fill = g.inventory().getContainerSize() - 3;   // three free slots: the first pickup makes the pockets "full" and the guard walks to the warehouse
            for (int i = 0; i < fill; i++) g.inventory().setItem(i, new ItemStack(Items.DIRT));
            List<ItemEntity> items = kill(sl, g, at);
            log("N2 loot drops: " + items.size() + " at " + at.toShortString() + " (center " + st.center.toShortString() + ", radius " + st.radius() + ")");
            check(!items.isEmpty(), "the brutes dropped nothing valuable in 25 attempts");
            for (ItemEntity i : items) {
                boolean tagged = i.entityTags().contains(Loot.TAG);
                check(tagged, "Ashborn drop " + i.getItem() + " is not claimed as town loot");
                check(i.getAge() < -1000, "Ashborn drop " + i.getItem() + " must have the extended despawn timer (age=" + i.getAge() + ")");
                if (VALUABLE.contains(i.getItem().getItem())) expected.merge(i.getItem().getItem(), i.getItem().getCount(), Integer::sum);
                dropIds.add(i.getUUID());
                i.setNoPickUpDelay();
            }
            for (Item it : expected.keySet()) log("N2 loot expects " + it + " x" + expected.get(it) + " in the warehouse (now " + stock(server, it) + ")");
            expected.replaceAll((it, n) -> n + stock(server, it));   // absolute target
        });
        boolean delivered = false;
        for (int i = 0; i < 120 && !delivered; i++) {
            ctx.waitTicks(20);
            sp.getServer().runCommand("time set 1000");
            final boolean[] ok = {false};
            sp.getServer().runOnServer(server -> {
                boolean all = true;
                for (var e : expected.entrySet()) if (stock(server, e.getKey()) < e.getValue()) all = false;
                ok[0] = all;
                if (i0(server) % 6 == 0) {
                    SettlerEntity g = guard[0];
                    log("N2 loot diag: guard=" + g.blockPosition().toShortString() + " act=" + g.brain().currentActivity() + " status=" + statusKey(g) + " free=" + g.freeSlots());
                }
            });
            delivered = ok[0];
        }
        final boolean deliveredFinal = delivered;
        sp.getServer().runOnServer(server -> {
            int left = 0;
            for (var id : dropIds) if (server.overworld().getEntity(id) instanceof ItemEntity ie && ie.isAlive() && VALUABLE.contains(ie.getItem().getItem())) left++;
            log("N2 loot delivered=" + deliveredFinal + " valuable drops still lying around=" + left);
            check(deliveredFinal, "the Ashborn loot was not picked up by the guard and delivered to the warehouse: wanted " + expected);
        });

        // the same during the alarm: the guard picks drops up before returning to the bell
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            SettlerEntity g = guard[0];
            g.inventory().clearContent();
            st.alarm = true;
            BlockPos at = st.center.offset(2, 0, 16).atY(O.getY());
            g.teleportTo(O.getX() + 6.5, O.getY(), O.getZ() + 10.5);
            dropIds.clear();
            List<ItemEntity> items = kill(sl, g, at);
            for (ItemEntity i : items) {
                i.setNoPickUpDelay();
                if (VALUABLE.contains(i.getItem().getItem())) dropIds.add(i.getUUID());
            }
            log("N2 alarm loot: " + dropIds.size() + " valuable drops, alarm=" + st.alarm);
            check(!dropIds.isEmpty(), "no valuable drop for the alarm scenario");
        });
        boolean picked = false;
        for (int i = 0; i < 60 && !picked; i++) {
            ctx.waitTicks(20);
            final boolean[] ok = {false};
            sp.getServer().runOnServer(server -> {
                SettlerEntity g = guard[0];
                ok[0] = g.count(x -> VALUABLE.contains(x.getItem())) > 0;
            });
            picked = ok[0];
        }
        final boolean pickedFinal = picked;
        sp.getServer().runOnServer(server -> {
            Settlement st = town(server);
            SettlerEntity g = guard[0];
            log("N2 alarm loot picked=" + pickedFinal + " act=" + g.brain().currentActivity() + " status=" + statusKey(g));
            check(pickedFinal, "a guard under the alarm must still pick up the claimed raid drops");
            st.alarm = false;
            g.inventory().clearContent();
            for (ItemEntity e : server.overworld().getEntitiesOfClass(ItemEntity.class, new AABB(st.center).inflate(60), x -> x.entityTags().contains(Loot.TAG))) e.discard();
            drop(server, guard[0]);
        });
        log("N2 loot section done");
    }

    private static int tickCounter;

    private static int i0(MinecraftServer server) {
        return tickCounter++;
    }

    // ---- 3. rift: sword hits ------------------------------------------------------------------------------

    private static void rift(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final BlockPos[] coreRef = new BlockPos[1];
        final int[] renown0 = new int[1];
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("gamemode survival @a");
        sp.getServer().runCommand("effect give @a minecraft:resistance 99999 4 true");
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            renown0[0] = st.renown;
            BlockPos core = Threats.forceRift(sl, st);
            check(core != null, "the rift must open");
            if (core == null) return;
            coreRef[0] = core;
            st.rift.nextWave = Long.MAX_VALUE;   // no monsters in the test: only the core is under test
            BlockState cs = sl.getBlockState(core);
            check(cs.getBlock() == ModBlocks.RIFT_CORE, "the core block must stand at " + core);
            check(cs.getDestroySpeed(sl, core) < 0, "the core must be unbreakable by mining (destroy speed " + cs.getDestroySpeed(sl, core) + ")");
            log("N2 rift core at " + core.toShortString() + " hp=" + st.rift.hp + " settlement center " + st.center.toShortString());
            p.getInventory().setItem(0, new ItemStack(Items.IRON_PICKAXE));
            p.getInventory().setItem(1, new ItemStack(Items.IRON_SWORD));
            p.getInventory().setSelectedSlot(0);
            int gy = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, core.getX() + 3, core.getZ() + 3);
            aimCamera(p, sl, core.getX() + 3.4, gy, core.getZ() + 3.4, core.getX() + 0.5, core.getY() + 0.6, core.getZ() + 0.5);
        });
        if (coreRef[0] == null) return;
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(30);
        // one pickaxe blow: only a scratch
        final int[] hpBefore = new int[1];
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            hpBefore[0] = st.rift.hp;
            var r = AttackBlockCallback.EVENT.invoker().interact(player(server), sl, InteractionHand.MAIN_HAND, coreRef[0], Direction.UP);
            log("N2 rift pickaxe blow: result=" + r + " hp " + hpBefore[0] + " -> " + st.rift.hp);
            check(hpBefore[0] - st.rift.hp == 1, "a pickaxe blow must only scratch the core for 1 (hp " + hpBefore[0] + " -> " + st.rift.hp + ")");
            check(st.rift.open(), "the rift must survive a pickaxe blow");
            player(server).getInventory().setSelectedSlot(1);
        });
        int hits = 0;
        boolean closed = false;
        for (int i = 0; i < 40 && !closed; i++) {
            ctx.waitTicks(16);
            final boolean[] c = {false};
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                var r = AttackBlockCallback.EVENT.invoker().interact(player(server), sl, InteractionHand.MAIN_HAND, coreRef[0], Direction.UP);
                log("N2 rift sword blow: result=" + r + " hp=" + st.rift.hp + " open=" + st.rift.open());
                c[0] = !st.rift.open();
            });
            hits++;
            closed = c[0];
            if (!closed && hits == 5) {
                clientSlot(ctx, 1);   // the sword in the hand
                shot(ctx, sp, "hh_n2_01_rift_sword", true);
            }
        }
        final int totalHits = hits;
        final boolean wasClosed = closed;
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            long shards = sl.getEntitiesOfClass(ItemEntity.class, new AABB(coreRef[0]).inflate(4), e -> e.getItem().is(ModItems.RIFT_SHARD)).size();
            log("N2 rift result: closed=" + wasClosed + " swordHits=" + totalHits + " coreBlock=" + sl.getBlockState(coreRef[0]).getBlock() + " shardStacks=" + shards
                    + " renown " + renown0[0] + "->" + st.renown + " closedCount=" + st.rift.closed + " open=" + st.rift.open());
            check(wasClosed && !st.rift.open(), "the rift must close after sword hits");
            check(totalHits >= 6 && totalHits <= 14, "an iron sword should need about ten blows, took " + totalHits);
            check(sl.getBlockState(coreRef[0]).isAir(), "the core block must be gone");
            check(shards >= 1, "closing the rift must drop shards");
            check(st.rift.closed >= 1, "the closed-rift counter must rise");
            check(st.renown >= renown0[0] + 30, "closing the rift must give renown (" + renown0[0] + " -> " + st.renown + ")");
            sl.getEntitiesOfClass(ItemEntity.class, new AABB(coreRef[0]).inflate(8), e -> true).forEach(ItemEntity::discard);
        });
        sp.getServer().runCommand("effect clear @a");
        sp.getServer().runCommand("gamemode creative @a");
        log("N2 rift section done");
    }

    // ---- 5. town hall relocation --------------------------------------------------------------------------

    private static String chatText(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var chat = mc.gui.hud.getChat();
                var f = chat.getClass().getDeclaredField("allMessages");
                f.setAccessible(true);
                StringBuilder sb = new StringBuilder();
                for (Object m : (List<?>) f.get(chat)) sb.append(((net.minecraft.client.multiplayer.chat.GuiMessage) m).content().getString()).append('\n');
                return sb.toString();
            } catch (ReflectiveOperationException e) {
                return "n/a " + e;
            }
        });
    }

    private static String overlayText(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var f = mc.gui.hud.getClass().getDeclaredField("overlayMessageString");
                f.setAccessible(true);
                Object o = f.get(mc.gui.hud);
                return o == null ? "" : ((Component) o).getString();
            } catch (ReflectiveOperationException e) {
                return "n/a " + e;
            }
        });
    }

    private static void hall(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final BlockPos[] oldDesk = new BlockPos[1];
        final BlockPos newDesk = O.offset(8, 0, 12);
        final int[] counts = new int[5];
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("gamemode creative @a");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.alarm = false;
            resident(sl, st, 7, false, 6, Professions.FARMER, st.center.offset(1, 0, -2));
            resident(sl, st, 8, true, 7, Professions.LUMBERJACK, st.center.offset(-1, 0, -2));
            st.rescan(sl);
            oldDesk[0] = st.center;
            counts[0] = st.residents.size();
            counts[1] = st.sites.size();
            counts[2] = st.storagePositions().size();
            counts[3] = st.buildings.size();
            counts[4] = st.radius();
            log("N2 hall before: center=" + st.center.toShortString() + " residents=" + counts[0] + " sites=" + counts[1] + " storage=" + counts[2] + " buildings=" + counts[3]
                    + " hallValid=" + st.hallValid());
            check(st.hallValid() && st.deskPresent, "test setup: a working town hall");
            sl.destroyBlock(oldDesk[0], false);   // the owner takes the desk away
        });
        ctx.waitTicks(10);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            long left = st.deskGraceUntil - sl.getGameTime();
            log("N2 hall removed: deskPresent=" + st.deskPresent + " graceLeft=" + left + " (expected about " + Balance.DESK_GRACE_TICKS + ")");
            check(!st.deskPresent, "removing the desk must be noticed");
            check(left > Balance.DESK_GRACE_TICKS - 200 && left <= Balance.DESK_GRACE_TICKS, "the grace period must be " + Balance.DESK_GRACE_TICKS + " ticks (left " + left + ")");
            check(Balance.DESK_GRACE_TICKS == 36000, "default grace must be 30 minutes");
            st.rescan(sl);
            check(st.hallValid(), "the settlement stays fully active: the hall still counts during the grace period");
            check(st.residents.size() == counts[0], "residents must stay");
            SettlementService.tickDeskGrace(sl, st);
        });
        ctx.waitTicks(4);
        String chat = chatText(ctx);
        String overlay = overlayText(ctx);
        final String expectChat = ctx.computeOnClient(mc -> Component.translatable("message.hearthholm.desk_removed_grace", 30, counts[4]).getString().substring(0, 40));
        String barPrefix = ctx.computeOnClient(mc -> net.minecraft.locale.Language.getInstance().getOrDefault("message.hearthholm.desk_grace_bar").split("%s")[0]);
        log("N2 hall chat has removal notice=" + chat.contains(expectChat) + " overlay='" + overlay + "' (prefix '" + barPrefix + "')");
        check(chat.contains(expectChat), "the owner must get a clear chat message about the removed town hall");
        check(overlay.contains(barPrefix.trim()), "the owner must see the action bar countdown: '" + overlay + "'");

        // the new desk 10 blocks away
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            ServerPlayer p = player(server);
            sl.setBlock(newDesk, ModBlocks.TOWN_HALL_DESK.defaultBlockState(), 3);
            SettlementService.onDeskPlaced(sl, newDesk, p);
            double dist = Math.sqrt(oldDesk[0].distSqr(newDesk));
            log("N2 hall relocated: dist=" + dist + " center=" + st.center.toShortString() + " deskPresent=" + st.deskPresent + " grace=" + st.deskGraceUntil
                    + " residents=" + st.residents.size() + " sites=" + st.sites.size() + " storage=" + st.storagePositions().size() + " buildings=" + st.buildings.size());
            check(dist > 8, "test setup: the new desk must be far from the old one");
            check(st.center.equals(newDesk), "the settlement center must move to the new desk");
            check(st.deskPresent && st.deskGraceUntil == 0, "the grace period must end with the new desk");
            check(st.residents.size() == counts[0], "residents must be kept");
            check(st.sites.size() == counts[1], "work sites must be kept");
            check(st.storagePositions().size() == counts[2], "the warehouse must be kept");
            check(st.warehouseValid(), "the warehouse building must stay valid");
            check(SettlementService.deskSettlement(sl, newDesk) == st, "the new desk must belong to the settlement");
            for (SettlerEntity e : settlers(server)) check(e.settlement() == st, "every settler still belongs to the settlement");
            aimCamera(p, sl, newDesk.getX() + 2.6, newDesk.getY(), newDesk.getZ() + 2.8, newDesk.getX() + 0.5, newDesk.getY() + 0.5, newDesk.getZ() + 0.5);
        });
        ctx.waitTicks(10);
        String chat2 = chatText(ctx);
        final String expectMoved = ctx.computeOnClient(mc -> net.minecraft.locale.Language.getInstance().getOrDefault("message.hearthholm.desk_relocated").split("%s")[0].trim());
        check(chat2.contains(expectMoved), "the player must be told that the hall moved");
        clientSlot(ctx, 7);
        shot(ctx, sp, "hh_n2_03_townhall_relocated", false);

        // after the grace period without a desk: the old behaviour (the hall stops counting), the desk can still be placed back
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            sl.destroyBlock(newDesk, false);
            check(!st.deskPresent && st.deskGraceUntil > 0, "second removal starts a new grace period");
            st.deskGraceUntil = sl.getGameTime() + 3;   // fast-forward: the grace runs out
        });
        ctx.waitTicks(50);
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = town(server);
            st.rescan(sl);
            log("N2 hall grace over: grace=" + st.deskGraceUntil + " hallValid=" + st.hallValid() + " deskPresent=" + st.deskPresent);
            check(st.deskGraceUntil == 0 && !st.hallValid(), "after the grace period the hall no longer counts (old behaviour)");
            BlockPos again = O.offset(4, 0, 12);
            sl.setBlock(again, ModBlocks.TOWN_HALL_DESK.defaultBlockState(), 3);
            SettlementService.onDeskPlaced(sl, again, player(server));
            check(st.deskPresent && st.center.equals(again), "the desk can still be placed back inside the settlement after the grace period");
            check(st.residents.size() == counts[0], "residents still kept");
        });
        String chat3 = chatText(ctx);
        final String expectOver = ctx.computeOnClient(mc -> Component.translatable("message.hearthholm.desk_grace_over").getString().substring(0, 25));
        check(chat3.contains(expectOver), "the owner must be told when the grace period is over");
        sp.getServer().runOnServer(server -> {
            Settlement st = town(server);
            for (SettlerEntity e : settlers(server)) if (e.professionId().equals(Professions.LUMBERJACK.id()) || e.professionId().equals(Professions.FARMER.id())) drop(server, e);
            log("N2 hall section done, residents now " + st.residents.size());
        });
    }
}
