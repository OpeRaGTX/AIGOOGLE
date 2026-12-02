package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Districts;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteType;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave S1: the town council. Once every {@link #PERIOD} game ticks it reviews what the settlement needs
 * and acts autonomously; any area can be switched off in the Town Hall "Council" tab.
 */
public final class Council {
    public enum Area {
        SUPPLY(1, "supply"),
        WORK(2, "work"),
        HIRE(4, "hire"),
        GROWTH(8, "growth"),
        BUILD(16, "build"),
        PEOPLE(32, "people"),
        DEFENSE(64, "defense"),
        TRADE(128, "trade"),
        EVENTS(256, "events");

        public final int bit;
        public final String key;

        Area(int bit, String key) {
            this.bit = bit;
            this.key = key;
        }

        public Component label() {
            return Component.translatable("council.hearthholm.area." + key);
        }

        public static @Nullable Area byBit(int bit) {
            for (Area a : values()) {
                if (a.bit == bit) return a;
            }
            return null;
        }
    }

    public static final int MAX_DECREES = 24, PERIOD = 1000;

    /** Tools a working profession may need, best first; the first one a staffed workshop can make is stocked. */
    private static final Item[] TOOLS = {
            Items.IRON_HOE, Items.IRON_AXE, Items.IRON_PICKAXE, Items.IRON_SHOVEL, Items.SHEARS,
            Items.STONE_HOE, Items.STONE_AXE, Items.STONE_PICKAXE, Items.STONE_SHOVEL,
            Items.WOODEN_HOE, Items.WOODEN_AXE, Items.WOODEN_PICKAXE, Items.WOODEN_SHOVEL
    };
    private static final Set<String> FOOD_JOBS = Set.of("farmer", "fisher", "cook");
    private static final Map<UUID, Long> LAST_RUN = new HashMap<>();
    /** review S1: the day a norm of an item was last written as a decree, so a norm that moves during a day does not spam the list. */
    private static final Map<UUID, Map<Item, Long>> STOCK_DECREE_DAY = new HashMap<>();

    private Council() {}

    public static void reset() {
        LAST_RUN.clear();
        STOCK_DECREE_DAY.clear();
        CouncilBuild.reset();
        People.reset();
    }

    static boolean isFoodJob(Identifier id) {
        return FOOD_JOBS.contains(id.getPath());
    }

    public static boolean on(Settlement st, Area a) {
        return (st.councilOff & a.bit) == 0;
    }

    /** Town hall button (owner verified by caller): toggles an area between council and manual control. */
    public static void toggle(ServerLevel level, Settlement st, int bit) {
        Area a = Area.byBit(bit);
        if (a == null) return;
        st.councilOff ^= a.bit;
        if (!on(st, a) && a == Area.SUPPLY) {
            st.councilStock.clear();
        }
        if (!on(st, a) && a == Area.DEFENSE) {
            CouncilDefense.releaseAll(level, st, false);
        }
        decree(level, st, a,
                Component.translatable(on(st, a) ? "council.hearthholm.area_on" : "council.hearthholm.area_off", a.label()),
                false);
    }

    public static void decree(ServerLevel level, Settlement st, Area area, Component text, boolean announce) {
        st.decrees.add(0, new Decree(SettlementService.day(level) + 1, area.key, text));
        while (st.decrees.size() > MAX_DECREES) {
            st.decrees.removeLast();
        }
        if (announce) {
            SettlementService.notify(level, st,
                    Component.translatable("council.hearthholm.announce", text).withStyle(ChatFormatting.AQUA));
        }
        SettlementService.manager(level).setDirty();
    }

    /** Called once a second per settlement from {@link SettlementEvents}; waits {@link #PERIOD} after startup/reset. */
    public static void tick(ServerLevel level, Settlement st) {
        CouncilDefense.tickMilitia(level, st);
        long now = level.getGameTime();
        Long last = LAST_RUN.get(st.id);
        if (last == null) {
            LAST_RUN.put(st.id, now);
            return;
        }
        if (now - last < PERIOD) return;
        LAST_RUN.put(st.id, now);
        run(level, st);
    }

    /** Runs one council session (also invoked directly by tests). */
    public static void run(ServerLevel level, Settlement st) {
        if (st.alarm) return;
        if (on(st, Area.SUPPLY)) supply(level, st);
        else st.councilStock.clear();
        if (on(st, Area.WORK)) work(level, st);
        if (on(st, Area.PEOPLE)) People.session(level, st);
        if (on(st, Area.DEFENSE)) CouncilDefense.fillGuardPosts(level, st);
        if (on(st, Area.HIRE)) hire(level, st);
        if (on(st, Area.BUILD)) CouncilBuild.session(level, st);
        if (on(st, Area.TRADE)) CouncilTrade.session(level, st);
        if (on(st, Area.EVENTS)) CouncilEvents.session(level, st);
        if (on(st, Area.GROWTH) && Districts.ready(st)) {
            int before = st.districts;
            Districts.foundBy(level, st, null);
            if (st.districts > before) {
                decree(level, st, Area.GROWTH,
                        Component.translatable("council.hearthholm.district", Districts.name(st.districts)), true);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ supply

    /** Meals kept by an idle cook: 32 by default, or 3 per resident while SUPPLY is enabled. */
    public static int mealTarget(Settlement st) {
        return on(st, Area.SUPPLY)
                ? Math.max(Workshop.DEFAULT_MEALS, st.residents.size() * Balance.COUNCIL_MEALS_PER_RESIDENT)
                : Workshop.DEFAULT_MEALS;
    }

    static void supply(ServerLevel level, Settlement st) {
        Map<Item, Integer> want = new LinkedHashMap<>();
        Map<Identifier, Integer> workers = new HashMap<>();
        for (ResidentRecord r : st.residents) {
            workers.merge(r.profession, 1, Integer::sum);
        }
        for (Map.Entry<Identifier, Integer> e : workers.entrySet()) {
            Profession p = Professions.get(e.getKey());
            if (p == Professions.UNEMPLOYED || p.isCombat()) continue;
            Item tool = makeableTool(st, p);
            if (tool != null) {
                want.merge(tool, Math.min(Balance.COUNCIL_SPARE_TOOLS_MAX, (e.getValue() + 1) / 2), Integer::sum);
            }
        }
        if (makeable(st, Items.TORCH)) {
            want.put(Items.TORCH, Balance.COUNCIL_TORCHES);
        }
        if (!want.equals(st.councilStock)) {
            Map<Item, Integer> prev = new LinkedHashMap<>(st.councilStock);
            st.councilStock.clear();
            st.councilStock.putAll(want);
            long day = SettlementService.day(level);
            Map<Item, Long> written = STOCK_DECREE_DAY.computeIfAbsent(st.id, k -> new HashMap<>());
            for (Map.Entry<Item, Integer> e : want.entrySet()) {
                Item it = e.getKey();
                int count = e.getValue();
                Integer old = prev.get(it);
                if (old != null && old != count && Long.valueOf(day).equals(written.get(it))) continue;   // already told today
                if (old == null || old != count) written.put(it, day);
                if (old == null) {
                    decree(level, st, Area.SUPPLY,
                            Component.translatable("council.hearthholm.stock", new ItemStack(it).getHoverName(), count), false);
                } else if (old != count) {
                    decree(level, st, Area.SUPPLY,
                            Component.translatable("council.hearthholm.stock_changed", new ItemStack(it).getHoverName(), count), false);
                }
            }
        }
    }

    private static @Nullable Item makeableTool(Settlement st, Profession p) {
        for (Item it : TOOLS) {
            if (p.isTool(new ItemStack(it)) && makeable(st, it)) return it;
        }
        return null;
    }

    /** True when a valid workshop containing {@code item} in its catalogue has a crafter in town. */
    static boolean makeable(Settlement st, Item item) {
        for (Workshop w : Workshop.values()) {
            if (!w.hasCatalog() || !w.catalog().contains(item)) continue;
            if (CraftPlanner.workshop(st, w) != null && CraftPlanner.hasCrafter(st, w)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------ work

    /** Total non-combat, non-promotion, non-unique workplace slots before subtracting assigned workers. */
    public static Map<Identifier, Integer> slots(ServerLevel level, Settlement st) {
        Map<Identifier, Integer> slots = new LinkedHashMap<>();
        for (Settlement.SiteRecord sr : st.sites) {
            Identifier type = sr.type();
            if (type.equals(WorkSiteTypes.PATROL_ID) || type.equals(WorkSiteTypes.TERRITORY_ID)) continue;
            if (!type.equals(WorkSiteTypes.CONSTRUCTION_ID)
                    && io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, sr.pos())) continue;
            if (type.equals(WorkSiteTypes.CONSTRUCTION_ID)
                    && !(level.isLoaded(sr.pos()) && level.getBlockEntity(sr.pos()) instanceof WorkSiteBlockEntity w && w.flag("build"))) {
                continue;
            }
            WorkSiteType wt = WorkSiteTypes.REGISTRY.get(type).orElse(null);
            if (wt != null) slots.merge(wt.profession(), 1, Integer::sum);
        }
        for (Workshop w : Workshop.values()) {
            if (w.profession().getPath().endsWith("_none") || CraftPlanner.workshop(st, w) == null) continue;
            slots.merge(w.profession(), 1, Integer::sum);
        }
        for (io.github.operagtx.hearthholm.blueprint.BuildProject p : st.buildQueue) {
            if (p.active) slots.merge(Professions.BUILDER.id(), 1, Integer::sum);
        }
        slots.keySet().removeIf(id -> {
            Profession p = Professions.REGISTRY.get(id).orElse(null);
            return p == null || p == Professions.UNEMPLOYED || p == Professions.BARD || p.promotionOnly() || p.isCombat();
        });
        return slots;
    }

    /** Free non-combat, non-promotion, non-unique workplaces minus already employed residents. */
    public static Map<Identifier, Integer> openings(ServerLevel level, Settlement st) {
        Map<Identifier, Integer> slots = slots(level, st);
        for (ResidentRecord r : st.residents) {
            slots.computeIfPresent(r.profession, (k, v) -> v - 1);
        }
        slots.values().removeIf(v -> v <= 0);
        return slots;
    }

    /** Unemployed adults in town who could take a job now. */
    static List<SettlerEntity> idle(ServerLevel level, Settlement st) {
        List<SettlerEntity> idle = new ArrayList<>();
        for (ResidentRecord r : st.residents) {
            if (!r.profession.equals(Professions.UNEMPLOYED_ID) || r.isAway() || CouncilDefense.isMilitia(st, r.uuid)) continue;
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()
                    && !e.isChild() && !e.isRetired() && !e.isLeaving() && e.hasArrived() && !e.inParty()) {
                idle.add(e);
            }
        }
        return idle;
    }

    static void work(ServerLevel level, Settlement st) {
        boolean foodShort = Storage.totalNutrition(Storage.resolve(level, st.storagePositions()))
                < st.residents.size() * Balance.COUNCIL_FOOD_SHORT_PER_RESIDENT;
        for (int guard = 0; guard < 8; guard++) {
            Map<Identifier, Integer> open = openings(level, st);
            if (open.isEmpty()) return;
            List<SettlerEntity> idle = idle(level, st);
            if (idle.isEmpty()) return;
            Identifier job = null;
            for (Identifier id : open.keySet()) {
                if (job == null || (foodShort && FOOD_JOBS.contains(id.getPath()) && !FOOD_JOBS.contains(job.getPath()))) {
                    job = id;
                }
            }
            Profession p = Professions.get(job);
            SettlerEntity best = null;
            for (SettlerEntity e : idle) {
                if (best == null || p.aptitude(e.profile()) > p.aptitude(best.profile())) best = e;
            }
            best.setProfession(p);
            decree(level, st, Area.WORK,
                    Component.translatable("council.hearthholm.work", best.getName(), p.label()), false);
        }
    }

    // ------------------------------------------------------------------------------------------------ newcomers

    static void hire(ServerLevel level, Settlement st) {
        long day = SettlementService.day(level);
        if (st.stats.getOrDefault("council_hire_day", -1) == (int) day) return;
        if (st.candidates.isEmpty() || st.residents.size() >= st.popCap() || st.freeBeds() <= 0) return;
        int cost = st.hireCost();
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        int food = Storage.totalNutrition(storage);
        if (food < cost + st.residents.size() * Balance.COUNCIL_FOOD_RESERVE_PER_RESIDENT) return;
        // review S1: no extra mouths - while the unemployed already outnumber the free workplaces, nobody new is taken in
        int idle = idle(level, st).size();
        int free = 0;
        for (int v : openings(level, st).values()) free += v;
        if (idle > 0 && idle >= free) return;
        int pick = 0;
        for (int i = 0; i < st.candidates.size(); i++) {
            if (st.candidates.get(i).legendary()) {
                pick = i;
                break;
            }
        }
        SettlerEntity e = SettlementService.spawnHire(level, st, pick);
        if (e == null) return;
        Storage.consumeNutrition(storage, cost);
        st.stats.put("council_hire_day", (int) day);
        decree(level, st, Area.HIRE, Component.translatable("council.hearthholm.hire", e.getName(), cost), true);
    }
}
