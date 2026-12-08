package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Wave W5 "food at work": what makes a town eat more, on purpose.
 * <ul>
 *   <li>Heavy labour: hunger during work hours by profession ({@link Balance#WORK_HUNGER_PERCENT}).</li>
 *   <li>Double shift: the player switches it on per profession at the town hall; faster work, twice the hunger;
 *       it stops by itself when the warehouse runs low.</li>
 *   <li>Rations: the horn party and "With me!" pack food from the warehouse; on the march outside the town's land
 *       settlers eat more, and without food they weaken. Expeditions and convoys pay a ration per day away.</li>
 *   <li>Healing broth: the healer feeds the wounded a soup from the warehouse; broth heals twice as fast.</li>
 * </ul>
 */
public final class Provisions {
    private Provisions() {}

    /** Soups that help the wounded (data tag, broth / stews / porridge / vanilla soups). */
    public static final TagKey<Item> HEALING_SOUPS = TagKey.create(Registries.ITEM, Hearthholm.id("healing_soups"));

    /** Test counters (reset by {@link #reset()}). */
    public static int rationsPacked, rationsMissing, brothsServed, shiftsStopped, expeditionsShort, convoysShort;

    public static void reset() {
        rationsPacked = rationsMissing = brothsServed = shiftsStopped = expeditionsShort = convoysShort = 0;
    }

    // ---- heavy labour ------------------------------------------------------------------------------------------------

    private static String parsedFrom;
    private static Map<String, Integer> parsed = Map.of();

    /** Percent of the base hunger during work hours for a profession path ("miner" -> 200). */
    public static int workHungerPercent(String path) {
        String src = Balance.WORK_HUNGER_PERCENT;
        if (!src.equals(parsedFrom)) {
            Map<String, Integer> m = new HashMap<>();
            for (String part : src.split(",")) {
                String[] kv = part.trim().split(":");
                if (kv.length != 2) continue;
                try { m.put(kv[0].trim(), Integer.parseInt(kv[1].trim())); } catch (NumberFormatException ignored) {}
            }
            parsed = m;
            parsedFrom = src;
        }
        return parsed.getOrDefault(path, 100);
    }

    /** Hunger multiplier from work, double shift, the march and wounds (cached by the settler once a second). */
    public static float hungerFactor(SettlerEntity e) {
        float f = 1f;
        Settlement st = e.settlement();
        if (e.inParty()) {
            f *= marchPercent(e, st) / 100f;
        } else if (e.isWorkTime()) {
            f *= workHungerPercent(e.professionId().getPath()) / 100f;
            if (onDoubleShift(e, st)) f *= Balance.DOUBLE_SHIFT_HUNGER_PERCENT / 100f;
        }
        if (e.getHealth() < e.getMaxHealth() * 0.7f) f *= Balance.WOUNDED_HUNGER_PERCENT / 100f;
        return f;
    }

    // ---- double shift ------------------------------------------------------------------------------------------------

    public static boolean onDoubleShift(SettlerEntity e, @Nullable Settlement st) {
        return st != null && !st.doubleShift.isEmpty() && st.doubleShift.contains(e.professionId().getPath());
    }

    /** Work speed multiplier of the double shift (only in work hours). */
    public static float shiftSpeed(SettlerEntity e) {
        if (!e.isWorkTime()) return 1f;
        Settlement st = e.settlement();
        float f = onDoubleShift(e, st) ? Balance.DOUBLE_SHIFT_SPEED_PERCENT / 100f : 1f;
        return f * Feasts.workBoost(e, st);   // wave W6: labour feast, hearty stew
    }

    /** Professions that can be put on a double shift: everybody with a trade (not the unemployed). */
    public static boolean shiftable(String path) {
        return !path.isEmpty() && !path.equals(Professions.UNEMPLOYED_ID.getPath()) && Professions.REGISTRY.get(Hearthholm.id(path)).isPresent();
    }

    /** Town hall button: toggles the double shift of one profession. Refused when the warehouse is too low. */
    public static void toggleShift(ServerLevel level, Settlement s, ServerPlayer player, String path) {
        if (!shiftable(path)) return;
        Component name = Professions.get(Hearthholm.id(path)).label();
        if (s.doubleShift.remove(path)) {
            SettlementService.say(player, "shift_off", name);
        } else {
            if (!foodEnough(level, s)) {
                SettlementService.say(player, "shift_no_food", minFood(s));
                return;
            }
            s.doubleShift.add(path);
            SettlementService.say(player, "shift_on", name);
        }
        SettlementManager.get(level.getServer()).setDirty();
    }

    private static int minFood(Settlement s) {
        return Math.max(1, s.residents.size()) * Balance.DOUBLE_SHIFT_MIN_FOOD_PER_RESIDENT;
    }

    private static boolean foodEnough(ServerLevel level, Settlement s) {
        return Storage.totalNutrition(Storage.resolve(level, s.storagePositions())) >= minFood(s);
    }

    /** Every 10 seconds per loaded town: the double shift ends when the warehouse runs low. */
    public static void tick(ServerLevel level, Settlement s) {
        if (s.doubleShift.isEmpty() || (level.getGameTime() / 20) % 10 != 0) return;   // called once a second
        checkFood(level, s);
    }

    /** Ends every double shift of the town when its warehouse holds less than the minimum. */
    public static void checkFood(ServerLevel level, Settlement s) {
        if (s.doubleShift.isEmpty() || foodEnough(level, s)) return;
        s.doubleShift.clear();
        shiftsStopped++;
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.shift_stopped").withStyle(ChatFormatting.GOLD));
        SettlementManager.get(level.getServer()).setDirty();
    }

    // ---- rations and the march ---------------------------------------------------------------------------------------

    /** Hunger percent of a party member: normal on the town's land, more outside, most far away or in another dimension. */
    static int marchPercent(SettlerEntity e, @Nullable Settlement st) {
        if (st == null) return 100;
        if (e.level().dimension() != st.dimension) return Balance.MARCH_FAR_HUNGER_PERCENT;
        if (st.inLand(e.getBlockX(), e.getBlockZ())) return 100;
        double dx = e.getX() - st.center.getX(), dz = e.getZ() - st.center.getZ();
        return dx * dx + dz * dz > (double) Balance.MARCH_FAR_BLOCKS * Balance.MARCH_FAR_BLOCKS
                ? Balance.MARCH_FAR_HUNGER_PERCENT : Balance.MARCH_HUNGER_PERCENT;
    }

    /** Portable food first (bread, meat, pies), soups and drinks last: they are what the healer and the tavern need. */
    private static boolean rationFood(ItemStack st) {
        return Storage.isFood(st) && !st.is(HEALING_SOUPS) && st.getMaxStackSize() > 1;
    }

    /**
     * Packs the party ration: food from the warehouse into the pocket until the settler carries
     * {@link Balance#RATION_PARTY_POINTS} nutrition. Returns the points carried afterwards.
     */
    public static int packRation(SettlerEntity e) {
        Settlement st = e.settlement();
        if (st == null || !(e.level() instanceof ServerLevel sl)) return 0;
        int carried = pocketNutrition(e);
        if (carried < Balance.RATION_PARTY_POINTS) {
            ServerLevel home = sl.getServer().getLevel(st.dimension);
            List<Container> storage = home == null ? List.of() : Storage.resolve(home, st.storagePositions());
            for (int guard = 0; guard < 16 && carried < Balance.RATION_PARTY_POINTS; guard++) {
                ItemStack probe = firstMatch(storage);
                if (probe.isEmpty()) break;
                int per = Math.max(1, Storage.nutrition(probe));
                int want = Math.max(1, (Balance.RATION_PARTY_POINTS - carried + per - 1) / per);
                ItemStack got = Storage.take(storage, st2 -> ItemStack.isSameItemSameComponents(st2, probe), want);
                if (got.isEmpty()) break;
                carried += Storage.nutrition(got) * got.getCount();
                ItemStack rest = e.inventory().addItem(got);
                if (!rest.isEmpty()) {
                    carried -= Storage.nutrition(rest) * rest.getCount();
                    Storage.insert(storage, rest);
                    break;
                }
            }
        }
        if (carried >= Balance.RATION_PARTY_POINTS / 2) {
            rationsPacked++;
            e.say("ration_packed");
        } else {
            rationsMissing++;
            e.say("ration_missing");
        }
        return carried;
    }

    private static ItemStack firstMatch(List<Container> storage) {
        for (Container c : storage)
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (!s.isEmpty() && !io.github.operagtx.hearthholm.crafting.Masterpieces.is(s) && rationFood(s)) return s.copyWithCount(1);
            }
        return ItemStack.EMPTY;
    }

    public static int pocketNutrition(SettlerEntity e) {
        int n = 0;
        for (ItemStack s : e.inventory().getItems()) n += Storage.nutrition(s) * s.getCount();
        return n;
    }

    /** Every 5 seconds for a party member: starving on the march weakens and saddens; a ration in the pocket is eaten by the party activity. */
    public static void marchTick(SettlerEntity e) {
        if (!e.inParty() || e.food() > 0) return;
        if (pocketNutrition(e) > 0) return;
        e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 140, 0, true, false));
        e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 140, 0, true, false));
        if (!e.hasThought("hungry_march")) {
            e.addThought("hungry_march", Balance.MARCH_STARVING_MOOD, 12000);
            e.say("ration_hungry");
        }
    }

    /**
     * Expedition ration: nutrition per member per day away, taken from the warehouse at dispatch. Returns the power
     * percent of the party (100 with the full ration, down to {@link Balance#EXPEDITION_NO_RATION_POWER_PERCENT}).
     */
    public static int expeditionRation(ServerLevel level, Settlement s, int members, long durationTicks) {
        int days = (int) Math.max(1, (durationTicks + 23999) / 24000);
        int need = members * days * Balance.EXPEDITION_RATION_PER_DAY;
        int paid = Storage.consumeNutrition(Storage.resolve(level, s.storagePositions()), need);
        if (paid >= need) return 100;
        expeditionsShort++;
        int pct = Balance.EXPEDITION_NO_RATION_POWER_PERCENT
                + (100 - Balance.EXPEDITION_NO_RATION_POWER_PERCENT) * paid / Math.max(1, need);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.expedition_short_ration", paid, need, pct)
                .withStyle(ChatFormatting.GOLD));
        return pct;
    }

    /** Convoy drivers' ration: per day on the road from the sending warehouse. Returns the extra days (1 when short). */
    public static int convoyRation(List<Container> storage, int days) {
        int need = Math.max(1, days) * Balance.CONVOY_RATION_PER_DAY;
        int paid = Storage.consumeNutrition(storage, need);
        if (paid >= need) return 0;
        convoysShort++;
        return 1;
    }

    // ---- healing broth -----------------------------------------------------------------------------------------------

    public static boolean isBroth(ItemStack st) {
        Item broth = ModItems.FOODS.get("broth");
        return broth != null && st.is(broth);
    }

    /**
     * The healer reaches a patient below 70 % health without a soup in them: feeds one from the healer's pocket or the
     * warehouse. The patient eats it (nutrition counts) and heals faster for {@link Balance#BROTH_TICKS}.
     */
    public static void serveBroth(SettlerEntity healer, SettlerEntity patient) {
        if (patient.getHealth() >= patient.getMaxHealth() * 0.7f) return;
        if (patient.hasThought("warm_broth") || patient.hasThought("warm_soup")) return;
        ItemStack soup = takeSoup(healer);
        if (soup.isEmpty()) return;
        boolean broth = isBroth(soup);
        patient.eat(soup);
        patient.addThought(broth ? "warm_broth" : "warm_soup", Balance.BROTH_MOOD, Balance.BROTH_TICKS);
        if (broth) patient.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 0, true, true));
        brothsServed++;
        patient.say("broth_thanks");
        if (healer.settlement() != null) healer.settlement().stats.merge("broths", 1, Integer::sum);
    }

    private static ItemStack takeSoup(SettlerEntity healer) {
        // broth first, then any soup; the pocket before the warehouse
        for (boolean wantBroth : new boolean[]{true, false}) {
            for (ItemStack st : healer.inventory().getItems()) {
                if (st.is(HEALING_SOUPS) && (!wantBroth || isBroth(st))) {
                    ItemStack one = st.split(1);
                    healer.inventory().setChanged();
                    return one;
                }
            }
            Settlement s = healer.settlement();
            if (s == null || !(healer.level() instanceof ServerLevel sl) || sl.dimension() != s.dimension) continue;
            ItemStack got = Storage.take(Storage.resolve(sl, s.storagePositions()),
                    st -> st.is(HEALING_SOUPS) && (!wantBroth || isBroth(st)), 1);
            if (!got.isEmpty()) return got;
        }
        return ItemStack.EMPTY;
    }

    /** Heal speed multiplier while the soup works. */
    public static float healBoost(SettlerEntity patient) {
        if (patient.hasThought("warm_broth")) return Balance.BROTH_HEAL_PERCENT / 100f;
        if (patient.hasThought("warm_soup")) return Balance.SOUP_HEAL_PERCENT / 100f;
        return 1f;
    }
}
