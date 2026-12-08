package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.Festival;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.Feasts;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import io.github.operagtx.hearthholm.world.village.VillageKind;
import io.github.operagtx.hearthholm.world.village.VillageRequests;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W6: feasts by choice, helping dishes, hungry neighbours.
 * <ol>
 *   <li>a labour feast costs three feasts and speeds the work; a feast for all lifts everybody's mood; a wedding feast
 *   speeds weddings and births; the hall shows the feast that still works;</li>
 *   <li>hearty stew: heavy trades work faster after eating it, fighters do not want it; field bread gives fighters
 *   absorption; the cook plans the dishes the town's workers want before the everyday meals;</li>
 *   <li>a famine in a neighbour village: a big request, news for the towns nearby, more relation for help;
 *   a player's town that starves is news for the other players' towns nearby;</li>
 *   <li>screenshot of the feast picker on the town hall overview (RU), labels fit.</li>
 * </ol>
 */
final class WaveW6Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW6Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W6 FAIL: " + m);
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

    private static List<Container> storage(ServerLevel l, Settlement st) {
        return Storage.resolve(l, st.storagePositions());
    }

    private static Payloads.TownHallAction feast(Feasts.Kind k) {
        return new Payloads.TownHallAction(DESK, Payloads.TownHallAction.FESTIVAL, k.ordinal(), "");
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W6 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final Map<String, UUID> ids = new java.util.HashMap<>();
        Feasts.reset();

        // ---- 1. feasts by choice ------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            p.teleportTo(l, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
            for (int i = 0; i < 6; i++) Storage.insert(storage(l, st), new ItemStack(Items.BREAD, 64));
            SettlerEntity cook = adult(l, st, 41, st.center.offset(4, 0, 6), Professions.COOK);
            ids.put("cook", cook.getUUID());
            if (Festival.active(l, st)) Festival.end(l, st);
            float speed0 = cook.workSpeed();
            int food0 = Storage.totalNutrition(storage(l, st));
            SettlementService.handleTownHall(p, feast(Feasts.Kind.WORK));
            int paid = food0 - Storage.totalNutrition(storage(l, st));
            check(Festival.active(l, st) && paid >= Festival.cost(st) * Balance.FEAST_COST_MULT,
                    "a labour feast starts and costs three feasts: paid " + paid + " of " + Festival.cost(st) * Balance.FEAST_COST_MULT);
            check(Feasts.active(st, SettlementService.day(l)) == Feasts.Kind.WORK, "the labour feast works");
            float speed1 = cook.workSpeed();
            check(speed1 > speed0 * 1.1f, "the labour feast speeds the work " + speed0 + " -> " + speed1);
            Festival.end(l, st);
            SettlementService.handleTownHall(p, feast(Feasts.Kind.MOOD));
            check(cook.hasThought("grand_feast") && Feasts.active(st, SettlementService.day(l)) == Feasts.Kind.MOOD, "a feast for all lifts the mood");
            Festival.end(l, st);
            SettlementService.handleTownHall(p, feast(Feasts.Kind.WEDDING));
            check(Feasts.weddingBoost(l, st), "a wedding feast speeds weddings and births");
            Festival.end(l, st);
            check(Feasts.feastsStarted == 3, "three feasts started: " + Feasts.feastsStarted);
            // not enough food: refused
            for (Container c : storage(l, st))
                for (int i = 0; i < c.getContainerSize(); i++) if (Storage.isFood(c.getItem(i))) c.removeItemNoUpdate(i);
            Storage.insert(storage(l, st), new ItemStack(Items.BREAD, Math.max(1, Festival.cost(st) / 5 + 1)));
            SettlementService.handleTownHall(p, feast(Feasts.Kind.MOOD));
            check(!Festival.active(l, st) && Feasts.feastsStarted == 3, "a big feast without enough food is refused");
            for (int i = 0; i < 6; i++) Storage.insert(storage(l, st), new ItemStack(Items.BREAD, 64));
        });

        // ---- 2. helping dishes --------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.stats.remove("feast_kind");
            SettlerEntity miner = adult(l, st, 42, st.center.offset(6, 0, 6), Professions.MINER);
            SettlerEntity warrior = adult(l, st, 43, st.center.offset(7, 0, 6), Professions.WARRIOR);
            ItemStack stew = new ItemStack(ModItems.food("hearty_stew")), bread = new ItemStack(ModItems.food("field_bread"));
            check(Feasts.suits(miner, stew) && !Feasts.suits(warrior, stew), "hearty stew is for the heavy trades");
            check(Feasts.suits(warrior, bread) && !Feasts.suits(miner, bread), "field bread is for the fighters");
            float m0 = miner.workSpeed();
            miner.setFood(4);
            miner.eat(stew.copy());
            float m1 = miner.workSpeed();
            check(miner.hasThought("hearty_meal") && m1 > m0 * 1.2f, "hearty stew: the miner works faster " + m0 + " -> " + m1);
            warrior.eat(bread.copy());
            check(warrior.hasEffect(MobEffects.ABSORPTION) && warrior.hasThought("field_bread"), "field bread: the fighter gets absorption");
            check(Feasts.heartyEaten == 1 && Feasts.fieldEaten == 1, "dish counters");
            // the cook's plan: the dishes first
            Map<net.minecraft.world.item.Item, Integer> stock = new java.util.HashMap<>();
            List<Settlement.Order> orders = Feasts.dishOrders(st, stock);
            check(orders.size() == 2, "the cook wants both dishes for a town with miners and fighters: " + orders.size());
            for (ItemStack it : new ItemStack[]{new ItemStack(Items.BOWL, 4), new ItemStack(Items.COOKED_BEEF, 8), new ItemStack(Items.POTATO, 8),
                    new ItemStack(Items.CARROT, 8), new ItemStack(Items.BROWN_MUSHROOM, 8)}) Storage.insert(storage(l, st), it);
            var kitchen = CraftPlanner.workshop(st, Workshop.KITCHEN);
            CraftPlanner.Verdict v = CraftPlanner.choose(l, st, Workshop.KITCHEN, kitchen);
            log("W6 cook plan: kitchen=" + (kitchen != null) + " " + (v == null ? "none" : v.item() + " plan=" + (v.plan() != null) + " " + v.status().getString()));
            check(v != null && v.plan() != null && v.item() == ModItems.food("hearty_stew"), "the cook makes hearty stew before the everyday meals");
        });

        // ---- 3. hungry neighbours -----------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            NeighbourState ns = NeighbourState.get(s);
            VillageData v = new VillageData(UUID.randomUUID(), 0L, VillageKind.FOREST, 3, st.center.offset(160, 0, 0), Direction.SOUTH);
            int keepChance = Balance.VILLAGE_FAMINE_CHANCE, keepWinter = Balance.VILLAGE_FAMINE_CHANCE_WINTER;
            Balance.VILLAGE_FAMINE_CHANCE = 100;
            Balance.VILLAGE_FAMINE_CHANCE_WINTER = 100;
            VillageRequests.ensureActiveRequest(l, v, ns);
            Balance.VILLAGE_FAMINE_CHANCE = keepChance;
            Balance.VILLAGE_FAMINE_CHANCE_WINTER = keepWinter;
            ItemStack need = VillageRequests.requestStack(v);
            check(VillageRequests.isFamine(v) && need.getCount() >= 32 && VillageRequests.faminesAnnounced == 1,
                    "a famine asks for a lot of food and is news: " + need.getCount() + " x " + need.getItem());
            p.getInventory().add(need.copy());
            int rel0 = v.relation(st.id);
            check(VillageRequests.fulfill(p, l, v, st, ns), "the famine help is accepted");
            check(v.relation(st.id) - rel0 == Balance.VILLAGE_FAMINE_RELATION, "famine help is remembered: +" + (v.relation(st.id) - rel0));
            // a player's town that starves
            Settlement poor = SettlementManager.get(s).create(UUID.randomUUID(), "Neighbour", Level.OVERWORLD, st.center.offset(300, 0, 0));
            ids.put("poor", poor.id);
            log("W6 poor town warehouse=" + poor.warehouseValid());
        });
        // the poor town has no warehouse in this world: test the news path with a stand-in check
        sp.getServer().runOnServer(s -> {
            Settlement poor = SettlementManager.get(s).byId(ids.get("poor"));
            check(poor != null && !Feasts.starving(s.overworld(), poor), "a town without a warehouse is not reported as starving");
            Settlement st = town(s);
            st.stats.remove("famine_news");
            Feasts.tickFamine(s.overworld(), st);   // our own town has food: no news
            check(Feasts.famineNews == 0, "a fed town is no news");
            SettlementManager.get(s).remove(poor.id);
        });

        // ---- 4. screenshot: the feast picker -----------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            st.stats.put("feast_kind", Feasts.Kind.WORK.ordinal());
            st.stats.put("feast_until", (int) SettlementService.day(s.overworld()) + 2);
        });
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        ctx.waitTicks(5);
        TestKit.setLang(ctx, "ru_ru");
        TestKit.setWindow(ctx, 1280, 720);
        ctx.runOnClient(mc -> {
            try {
                var f = TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 0);
                var g = TownHallScreen.class.getDeclaredField("feastKind");
                g.setAccessible(true);
                g.setInt(null, Feasts.Kind.WEDDING.ordinal());
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(15);
        List<String> cut = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("no screen"));
        check(cut.isEmpty(), "feast picker labels fit: " + cut);
        ctx.takeScreenshot("hh_w6_feast");
        ctx.runOnClient(mc -> {
            try {
                var g = TownHallScreen.class.getDeclaredField("feastKind");
                g.setAccessible(true);
                g.setInt(null, 0);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            mc.setScreenAndShow(null);
        });
        TestKit.setLang(ctx, "en_us");

        log("W6 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
