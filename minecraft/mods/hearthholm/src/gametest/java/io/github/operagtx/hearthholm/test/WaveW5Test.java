package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.party.Party;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.Provisions;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W5: food at work.
 * <ol>
 *   <li>heavy labour: a miner at work gets hungry twice as fast as a cook;</li>
 *   <li>the double shift: refused on an empty warehouse, switched on at the town hall with food, the miner works
 *   faster and eats twice as much again, the shift ends by itself when the warehouse runs low, it survives saving;</li>
 *   <li>rations: "With me!" packs food from the warehouse; on the march far away hunger doubles; starving without a
 *   ration weakens; with an empty warehouse the fighter goes without one;</li>
 *   <li>expeditions and convoys pay a ration per day; short rations cost strength / a day;</li>
 *   <li>broth: the healer feeds a wounded settler a broth from the warehouse, healing doubles; a real healer at work
 *   does it on his own; wounds make the body eat more;</li>
 *   <li>screenshot of the double-shift page of the town hall (RU), labels fit.</li>
 * </ol>
 */
final class WaveW5Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW5Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W5 FAIL: " + m);
        }
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int t = 0; t < maxTicks; t += 10) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return t;
            ctx.waitTicks(10);
        }
        return -1;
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

    /** Takes every piece of food out of the warehouse (kept aside to put back later). */
    private static List<ItemStack> emptyFood(ServerLevel l, Settlement st) {
        List<ItemStack> out = new ArrayList<>();
        for (Container c : storage(l, st))
            for (int i = 0; i < c.getContainerSize(); i++)
                if (Storage.isFood(c.getItem(i))) out.add(c.removeItemNoUpdate(i));
        return out;
    }

    private static void stock(ServerLevel l, Settlement st, ItemStack... items) {
        for (ItemStack it : items) Storage.insert(storage(l, st), it);
    }

    private static Payloads.TownHallAction shift(String path) {
        return new Payloads.TownHallAction(DESK, Payloads.TownHallAction.DOUBLE_SHIFT, 0, path);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W5 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final Map<String, UUID> ids = new java.util.HashMap<>();
        Provisions.reset();

        // ---- 1. heavy labour ----------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos at = st.center.offset(4, 0, 6);
            SettlerEntity miner = adult(l, st, 31, at, Professions.MINER);
            SettlerEntity cook = adult(l, st, 32, at.offset(2, 0, 0), Professions.COOK);
            ids.put("miner", miner.getUUID());
            ids.put("cook", cook.getUUID());
            check(Provisions.workHungerPercent("miner") == 200 && Provisions.workHungerPercent("cook") == 100, "miner 200 %, cook 100 %");
            check(miner.isWorkTime(), "the test runs in work hours");
            float m = miner.hungerPerTick(), c = cook.hungerPerTick();
            log("W5 hunger miner=" + m + " cook=" + c);
            check(m > c * 1.9f && m < c * 2.1f, "a miner at work is hungry twice as fast as a cook: " + m + " / " + c);
        });

        // ---- 2. the double shift ------------------------------------------------------------------------------------
        final List<ItemStack> kept = new ArrayList<>();
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            p.teleportTo(l, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, java.util.Set.of(), 0f, 0f, false);
            SettlerEntity miner = (SettlerEntity) l.getEntity(ids.get("miner"));
            kept.addAll(emptyFood(l, st));
            SettlementService.handleTownHall(p, shift("miner"));
            check(st.doubleShift.isEmpty(), "an empty warehouse refuses the double shift");
            stock(l, st, new ItemStack(Items.BREAD, 64), new ItemStack(Items.BREAD, 64), new ItemStack(Items.COOKED_BEEF, 64));
            float speed0 = miner.workSpeed();
            int brk0 = miner.breakTicks(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), st.center.below(3));
            SettlementService.handleTownHall(p, shift("miner"));
            check(st.doubleShift.contains("miner"), "with food the town hall starts the miners' double shift");
            float speed1 = miner.workSpeed();
            int brk1 = miner.breakTicks(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), st.center.below(3));
            check(speed1 > speed0 * 1.4f, "double shift: faster work " + speed0 + " -> " + speed1);
            check(brk1 < brk0, "double shift: the miner digs faster " + brk0 + " -> " + brk1);
            check(Provisions.hungerFactor(miner) > 3.9f, "double shift: a miner eats 4x at work (2 heavy x 2 shift): " + Provisions.hungerFactor(miner));
            SettlerEntity cook = (SettlerEntity) l.getEntity(ids.get("cook"));
            check(Math.abs(Provisions.hungerFactor(cook) - 1f) < 0.01f, "the cook is not on the shift");
            // saving keeps it
            var tag = Settlement.CODEC.encodeStart(NbtOps.INSTANCE, st).getOrThrow();
            Settlement back = Settlement.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
            check(back.doubleShift.contains("miner"), "the double shift survives saving");
            // the warehouse runs low -> the shift ends by itself
            emptyFood(l, st);
            Provisions.checkFood(l, st);
            check(st.doubleShift.isEmpty() && Provisions.shiftsStopped == 1, "an empty warehouse ends the double shift");
            // on again for the screenshot later
            stock(l, st, new ItemStack(Items.BREAD, 64), new ItemStack(Items.BREAD, 64), new ItemStack(Items.COOKED_BEEF, 64));
            SettlementService.handleTownHall(p, shift("miner"));
            SettlementService.handleTownHall(p, shift("builder"));
            check(st.doubleShift.size() == 2, "two trades on a double shift");
        });

        // ---- 3. rations and the march -------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            SettlerEntity w = adult(l, st, 33, st.center.offset(-3, 0, 5), Professions.WARRIOR);
            ids.put("warrior", w.getUUID());
            Party.companion(p, w);
            check(w.inParty(), "the warrior follows the player");
            int pocket = Provisions.pocketNutrition(w);
            check(pocket >= Balance.RATION_PARTY_POINTS && Provisions.rationsPacked == 1, "a ration is packed from the warehouse: " + pocket);
            // far away: hunger x2; on the town's land: normal
            check(Math.abs(Provisions.hungerFactor(w) - 1f) < 0.01f, "on the town's land the march costs nothing extra: " + Provisions.hungerFactor(w));
            w.teleportTo(st.center.getX() + Balance.MARCH_FAR_BLOCKS + 40, st.center.getY() + 40, st.center.getZ());
            check(Math.abs(Provisions.hungerFactor(w) - Balance.MARCH_FAR_HUNGER_PERCENT / 100f) < 0.01f, "far from home a marcher eats twice as much: " + Provisions.hungerFactor(w));
            // starving without a ration
            w.inventory().clearContent();
            w.setFood(0);
            Provisions.marchTick(w);
            check(w.hasEffect(MobEffects.WEAKNESS) && w.hasThought("hungry_march"), "starving on the march weakens and saddens");
            w.teleportTo(st.center.getX() - 3, st.center.getY(), st.center.getZ() + 5);
            Party.companion(p, w);   // released
            check(!w.inParty(), "the warrior goes home");
            // no food in the warehouse: no ration
            List<ItemStack> held = emptyFood(l, st);
            SettlerEntity w2 = adult(l, st, 34, st.center.offset(-5, 0, 5), Professions.WARRIOR);
            ids.put("warrior2", w2.getUUID());
            Party.companion(p, w2);
            check(w2.inParty() && Provisions.rationsMissing == 1 && Provisions.pocketNutrition(w2) == 0, "an empty warehouse gives no ration");
            Party.companion(p, w2);
            for (ItemStack it : held) Storage.insert(storage(l, st), it);
        });

        // ---- 4. expeditions and convoys -----------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            int before = Storage.totalNutrition(storage(l, st));
            int pct = Provisions.expeditionRation(l, st, 2, 48000);
            int paid = before - Storage.totalNutrition(storage(l, st));
            check(pct == 100 && paid >= 2 * 2 * Balance.EXPEDITION_RATION_PER_DAY, "a full expedition ration: 100 %, paid " + paid);
            check(Provisions.convoyRation(storage(l, st), 2) == 0, "a fed convoy keeps its days");
            List<ItemStack> held = emptyFood(l, st);
            int pctShort = Provisions.expeditionRation(l, st, 2, 48000);
            check(pctShort == Balance.EXPEDITION_NO_RATION_POWER_PERCENT && Provisions.expeditionsShort == 1, "no ration: the expedition is weaker (" + pctShort + " %)");
            check(Provisions.convoyRation(storage(l, st), 2) == 1, "no ration: the convoy needs one more day");
            for (ItemStack it : held) Storage.insert(storage(l, st), it);
        });

        // ---- 5. broth -----------------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity healer = adult(l, st, 35, st.center.offset(2, 0, -4), Professions.HEALER);
            SettlerEntity patient = adult(l, st, 36, st.center.offset(3, 0, -4), Professions.FARMER);
            ids.put("healer", healer.getUUID());
            patient.setHealth(patient.getMaxHealth() * 0.4f);
            float wounded = Provisions.hungerFactor(patient);
            check(wounded >= Balance.WOUNDED_HUNGER_PERCENT / 100f - 0.01f, "a wounded body eats more: " + wounded);
            stock(l, st, new ItemStack(ModItems.food("broth"), 2), new ItemStack(Items.MUSHROOM_STEW, 1));
            int broths = Storage.count(storage(l, st), Provisions::isBroth);
            Provisions.serveBroth(healer, patient);
            check(patient.hasThought("warm_broth") && Provisions.brothsServed == 1, "the healer feeds the patient a broth");
            check(Storage.count(storage(l, st), Provisions::isBroth) == broths - 1, "the broth comes from the warehouse");
            check(Math.abs(Provisions.healBoost(patient) - Balance.BROTH_HEAL_PERCENT / 100f) < 0.01f, "broth doubles the healing");
            Provisions.serveBroth(healer, patient);
            check(Provisions.brothsServed == 1, "one bowl at a time");
            // a real healer at work: a second wounded settler
            SettlerEntity p2 = adult(l, st, 37, st.center.offset(5, 0, -4), Professions.FARMER);
            ids.put("p2", p2.getUUID());
            p2.setHealth(p2.getMaxHealth() * 0.4f);
            p2.setNoAi(true);
        });
        int fed = waitFor(ctx, sp, 1200, s -> {
            SettlerEntity p2 = (SettlerEntity) s.overworld().getEntity(ids.get("p2"));
            return p2 != null && (p2.hasThought("warm_broth") || p2.hasThought("warm_soup"));
        });
        log("W5 real healer fed after " + fed + " ticks");
        check(fed >= 0, "a healer at work feeds a wounded settler a soup on his own");

        // ---- 6. screenshot: the double-shift page ------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, java.util.Set.of(), 0f, 10f, false);
        });
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));   // the town hall actions above opened the hall on the overview
        ctx.waitTicks(5);
        TestKit.setLang(ctx, "ru_ru");
        TestKit.setWindow(ctx, 1280, 720);
        ctx.runOnClient(mc -> {
            try {
                var f = TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 1);
                var g = TownHallScreen.class.getDeclaredField("peopleSub");
                g.setAccessible(true);
                g.setInt(null, 1);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(15);
        List<String> cut = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("no screen"));
        check(cut.isEmpty(), "shift page labels fit: " + cut);
        ctx.takeScreenshot("hh_w5_shifts");
        ctx.runOnClient(mc -> {
            try {
                var f = TownHallScreen.class.getDeclaredField("lastTab");
                f.setAccessible(true);
                f.setInt(null, 0);
                var g = TownHallScreen.class.getDeclaredField("peopleSub");
                g.setAccessible(true);
                g.setInt(null, 0);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            mc.setScreenAndShow(null);
        });
        TestKit.setLang(ctx, "en_us");

        log("W5 counters packed=" + Provisions.rationsPacked + " missing=" + Provisions.rationsMissing + " broths=" + Provisions.brothsServed
                + " stopped=" + Provisions.shiftsStopped + " expShort=" + Provisions.expeditionsShort + " convoyShort=" + Provisions.convoysShort);
        log("W5 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
