package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Festival;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wave W6 "the table and the market": the player chooses what a feast is for, the cook makes dishes that help a
 * trade, and hungry neighbours ask for food.
 * <ul>
 *   <li>Feasts ({@link Kind}): the town hall starts a regular feast or one of three big ones that cost
 *   {@link Balance#FEAST_COST_MULT} times the food and work for {@link Balance#FEAST_DAYS} days: mood, weddings and
 *   births, or faster work.</li>
 *   <li>Helping dishes: hearty stew (heavy trades work faster for a day, haste for the player) and field bread
 *   (absorption for fighters and the player). The cook keeps some in stock when the town has such workers.</li>
 *   <li>Famine: a player's town that runs out of food is announced to the other towns nearby once a day.</li>
 * </ul>
 * The state lives in {@code Settlement.stats}: {@code feast_kind}, {@code feast_until} (day), {@code famine_news} (day).
 */
public final class Feasts {
    private Feasts() {}

    public enum Kind {
        REGULAR, MOOD, WEDDING, WORK;
        public int costMult() { return this == REGULAR ? 1 : Balance.FEAST_COST_MULT; }
        public String key() { return name().toLowerCase(java.util.Locale.ROOT); }
        public static Kind of(int i) { return i >= 0 && i < values().length ? values()[i] : REGULAR; }
    }

    /** Test counters. */
    public static int feastsStarted, heartyEaten, fieldEaten, famineNews;

    public static void reset() {
        feastsStarted = heartyEaten = fieldEaten = famineNews = 0;
    }

    // ---- feasts ------------------------------------------------------------------------------------------------------

    public static int cost(Settlement s, Kind kind) {
        return Festival.cost(s) * kind.costMult();
    }

    /** Town hall button: starts the feast of the chosen kind. False when it runs already or the food is short. */
    public static boolean start(ServerLevel level, Settlement s, Kind kind, @Nullable ServerPlayer player) {
        if (!Festival.start(level, s, true, kind.costMult())) return false;
        feastsStarted++;
        if (kind == Kind.REGULAR) return true;
        long day = SettlementService.day(level);
        s.stats.put("feast_kind", kind.ordinal());
        s.stats.put("feast_until", (int) (day + Balance.FEAST_DAYS - 1));
        long ticks = Balance.FEAST_DAYS * 24000L;
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e)) continue;
            switch (kind) {
                case MOOD -> e.addThought("grand_feast", Balance.FEAST_MOOD, ticks);
                case WEDDING -> e.addThought("wedding_feast", Balance.FEAST_WEDDING_MOOD, ticks);
                case WORK -> e.addThought("labour_feast", 4, ticks);
                default -> {}
            }
        }
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.feast_" + kind.key(), Balance.FEAST_DAYS)
                .withStyle(ChatFormatting.GOLD));
        SettlementManager.get(level.getServer()).setDirty();
        return true;
    }

    /** The big feast that still works today, or null. */
    public static @Nullable Kind active(Settlement s, long day) {
        int k = s.stats.getOrDefault("feast_kind", 0);
        if (k <= 0 || day > s.stats.getOrDefault("feast_until", -1)) return null;
        return Kind.of(k);
    }

    /** Weddings and births come sooner during a wedding feast (see {@code Families}). */
    public static boolean weddingBoost(ServerLevel level, Settlement s) {
        return active(s, SettlementService.day(level)) == Kind.WEDDING;
    }

    // ---- helping dishes ----------------------------------------------------------------------------------------------

    private static final Set<String> HEAVY = Set.of("miner", "lumberjack", "builder", "mason", "smith");

    public static @Nullable Item hearty() { return ModItems.FOODS.get("hearty_stew"); }
    public static @Nullable Item field() { return ModItems.FOODS.get("field_bread"); }

    public static boolean heavyTrade(SettlerEntity e) { return HEAVY.contains(e.professionId().getPath()); }

    public static boolean isHelpingDish(ItemStack st) {
        Item h = hearty(), f = field();
        return (h != null && st.is(h)) || (f != null && st.is(f));
    }

    /** Whether this settler should eat the dish: hearty stew for heavy trades, field bread for fighters, anything else for all. */
    public static boolean suits(SettlerEntity e, ItemStack st) {
        Item h = hearty(), f = field();
        if (h != null && st.is(h)) return heavyTrade(e);
        if (f != null && st.is(f)) return e.isCombatant();
        return true;
    }

    /** Settler ate something: the helping dishes work. */
    public static void onEat(SettlerEntity e, ItemStack st) {
        Item h = hearty(), f = field();
        if (h != null && st.is(h)) {
            heartyEaten++;
            e.addThought("hearty_meal", Balance.HEARTY_MOOD, Balance.HEARTY_TICKS);
        } else if (f != null && st.is(f)) {
            fieldEaten++;
            e.addThought("field_bread", 2, Balance.FIELD_BREAD_TICKS);
            e.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, Balance.FIELD_BREAD_TICKS, Balance.FIELD_BREAD_ABSORPTION, true, true));
        }
    }

    /** Work speed multiplier from the labour feast and the hearty stew (multiplied into the double-shift factor). */
    public static float workBoost(SettlerEntity e, @Nullable Settlement st) {
        float f = 1f;
        if (st != null && st.stats.getOrDefault("feast_kind", 0) == Kind.WORK.ordinal()
                && e.level() instanceof ServerLevel sl && active(st, SettlementService.day(sl)) == Kind.WORK) {
            f *= Balance.FEAST_WORK_PERCENT / 100f;
        }
        if (heavyTrade(e) && e.hasThought("hearty_meal")) f *= Balance.HEARTY_WORK_PERCENT / 100f;
        return f;
    }

    /**
     * The cook's standing orders for helping dishes (before the everyday meals): as many as there are residents who
     * want them, at most {@link Balance#HELPING_DISH_MAX}.
     */
    public static List<Settlement.Order> dishOrders(Settlement st, Map<Item, Integer> stock) {
        List<Settlement.Order> out = new ArrayList<>();
        int heavy = 0, fighters = 0;
        for (ResidentRecord r : st.residents) {
            if (r.isAway()) continue;
            String p = r.profession.getPath();
            if (HEAVY.contains(p)) heavy++;
            if (Professions.get(r.profession).isCombat()) fighters++;
        }
        Item h = hearty(), f = field();
        if (h != null && heavy > 0) {
            int want = Math.min(Balance.HELPING_DISH_MAX, heavy * Balance.HELPING_DISH_PER_WORKER);
            if (stock.getOrDefault(h, 0) < want) out.add(new Settlement.Order(h, want));
        }
        if (f != null && fighters > 0) {
            int want = Math.min(Balance.HELPING_DISH_MAX, fighters * Balance.HELPING_DISH_PER_WORKER);
            if (stock.getOrDefault(f, 0) < want) out.add(new Settlement.Order(f, want));
        }
        return out;
    }

    // ---- hungry neighbours -------------------------------------------------------------------------------------------

    public static boolean starving(ServerLevel level, Settlement s) {
        if (s.residents.isEmpty() || !s.warehouseValid()) return false;
        int food = Storage.totalNutrition(Storage.resolve(level, s.storagePositions()));
        return food < s.residents.size() * Balance.TOWN_FAMINE_FOOD_PER_RESIDENT;
    }

    /** Once a day per loaded town: a starving town is announced to the other players' towns nearby. */
    public static void tickFamine(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        if (s.stats.getOrDefault("famine_news", -1) == (int) day) return;
        if (Math.floorMod(level.getOverworldClockTime(), 24000L) < 3000) return;   // late morning, once the day is under way
        s.stats.put("famine_news", (int) day);
        if (!starving(level, s)) return;
        int told = 0;
        for (Settlement o : SettlementManager.get(level.getServer()).all()) {
            if (o == s || o.owner.equals(s.owner) || !o.dimension.equals(s.dimension)) continue;
            double dx = o.center.getX() - s.center.getX(), dz = o.center.getZ() - s.center.getZ();
            if (dx * dx + dz * dz > (double) Balance.TOWN_FAMINE_NEWS_RADIUS * Balance.TOWN_FAMINE_NEWS_RADIUS) continue;
            SettlementService.notify(level, o, Component.translatable("message.hearthholm.town_famine", s.displayName(), s.ownerName)
                    .withStyle(ChatFormatting.GOLD));
            told++;
        }
        if (told > 0) famineNews++;
        SettlementManager.get(level.getServer()).setDirty();
    }
}
