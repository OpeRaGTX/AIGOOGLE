package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Wave N7: Winter house heating and autumn/winter readiness calculations.
 * Each valid {@link BuildingRecord#HOUSING} building consumes {@link Balance#HEAT_PER_HOUSE_PER_DAY} fuel units
 * once per winter day (coal/charcoal/coal block first, then logs/planks). Unheated residents suffer cold mood,
 * higher hunger, and no HP recovery during sleep.
 */
public final class Heating {
    public static final String HEAT_DAY = "heat_day";
    public static final String BUFFER = "heat_buffer";
    public static final String AUTUMN_WARN_YEAR = "autumn_warn_year";

    public record HeatingResult(int houses, int heated, int deficitUnits) {}

    private Heating() {}

    public static List<BuildingRecord> validHouses(Settlement s) {
        List<BuildingRecord> out = new ArrayList<>();
        for (BuildingRecord b : s.buildings) {
            // wave N7.5: a room with only a cradle (no bed) is a nursery, not a house that needs heating
            if (b.valid() && b.is(BuildingRecord.HOUSING) && !b.beds().isEmpty()) out.add(b);
        }
        return out;
    }

    public static int validHouseCount(Settlement s) {
        return validHouses(s).size();
    }

    /** Containers whose fuel heats the houses: the chests of a woodshed (wave N5) first, then the warehouse. */
    public static List<Container> fuelStorage(ServerLevel level, Settlement s) {
        List<net.minecraft.core.BlockPos> woodshed = new ArrayList<>();
        for (net.minecraft.core.BlockPos p : io.github.operagtx.hearthholm.town.BuildingBonuses.found(s, io.github.operagtx.hearthholm.town.BuildingBonuses.WOODSHED)) {
            if (!TerritoryMask.closed(s, p)) woodshed.add(p);
        }
        List<Container> out = Storage.resolve(level, woodshed);
        out.addAll(Storage.resolve(level, s.storagePositions()));
        return out;
    }

    /** Total burn units of solid heating fuel (coal/charcoal/coal block/logs/planks) in {@code storage}. */
    public static int warehouseFuel(List<Container> storage) {
        int total = 0;
        for (Container c : storage) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (st.isEmpty()) continue;
                int burn = heatingBurnValue(st);
                if (burn > 0) total += burn * st.getCount();
            }
        }
        return total;
    }

    private static int heatingBurnValue(ItemStack st) {
        if (st.is(Items.COAL) || st.is(Items.CHARCOAL) || st.is(Items.COAL_BLOCK)) return Fuel.burn(st);
        int b = Fuel.burn(st);
        return b == 300 ? b : 0; // logs and planks
    }

    /**
     * Consumes {@code units} of heating fuel from buffer + warehouse (coal first, then logs/planks). All or nothing:
     * when buffer and warehouse together cannot pay the whole cost nothing is taken (wave N7.5, no wasted partial fuel).
     */
    public static boolean consumeHeatFuel(List<Container> storage, Settlement s, int units) {
        int buffer = s.stats.getOrDefault(BUFFER, 0);
        if (buffer >= units) {
            s.stats.put(BUFFER, buffer - units);
            return true;
        }
        if (buffer + warehouseFuel(storage) < units) return false;
        while (buffer < units) {
            ItemStack got = Storage.take(storage,
                    st -> st.is(Items.COAL) || st.is(Items.CHARCOAL) || st.is(Items.COAL_BLOCK), 1);
            if (got.isEmpty()) {
                got = Storage.take(storage, st -> Fuel.burn(st) == 300, 1);
            }
            if (got.isEmpty()) break;   // cannot happen after the check above; never loop forever
            buffer += Fuel.burn(got);
            s.count(Fuel.USED, 1);
        }
        if (buffer < units) {
            s.stats.put(BUFFER, buffer);   // keep what was already taken (inconsistent storage only)
            return false;
        }
        s.stats.put(BUFFER, buffer - units);
        return true;
    }

    /** Called once a second per settlement from {@link Seasons#tickSettlement}. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)) return;
        Seasons.Season season = Seasons.season(level);
        int year = Seasons.year(level);

        if (season == Seasons.Season.AUTUMN && Seasons.dayOfSeason(level) >= 3
                && s.stats.getOrDefault(AUTUMN_WARN_YEAR, 0) != year) {
            s.stats.put(AUTUMN_WARN_YEAR, year);
            Views.WinterReadiness wr = readiness(level, s);
            int missingFuel = Math.max(0, wr.fuelNeed() - wr.fuelHave());
            int missingFood = Math.max(0, wr.foodNeed() - wr.foodHave());
            int missingLogs = (missingFuel + 299) / 300;
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.winter_coming",
                    missingLogs, missingFood).withStyle(ChatFormatting.GOLD));
            SettlementService.manager(level).setDirty();
        }

        if (season != Seasons.Season.WINTER) return;
        int day = (int) SettlementService.day(level);
        if (s.stats.getOrDefault(HEAT_DAY, -1) == day) return;
        s.stats.put(HEAT_DAY, day);
        runDailyHeating(level, s);
    }

    /** Executes one day's winter heating pass for {@code s} (also callable directly by tests). */
    public static HeatingResult runDailyHeating(ServerLevel level, Settlement s) {
        List<BuildingRecord> houses = validHouses(s);
        List<Container> storage = fuelStorage(level, s);   // wave N5: woodshed chests + warehouse
        Set<BuildingRecord> heatedSet = new HashSet<>();
        int cost = Math.max(0, Balance.HEAT_PER_HOUSE_PER_DAY);
        int deficit = 0;

        boolean hearthNight = io.github.operagtx.hearthholm.town.Festivals.heatingWaived(level, s);   // wave F1: the Hearth night heats every house for free
        for (BuildingRecord house : houses) {
            if (hearthNight) {
                heatedSet.add(house);
            } else if (consumeHeatFuel(storage, s, cost)) {
                heatedSet.add(house);
            } else {
                int avail = s.stats.getOrDefault(BUFFER, 0) + warehouseFuel(storage);   // nothing was consumed: the fuel stays for later
                deficit += Math.max(0, cost - avail);
            }
        }

        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive()) continue;
            BuildingRecord home = e.bed() == null ? null : s.buildingWithBed(e.bed());
            if (home != null && heatedSet.contains(home)) {
                e.addThought("warm_home", Balance.MOOD_WARM_HOME, 24000);
                e.removeThought("cold");
            } else {
                int cold = Clothing.isDressed(e) ? Balance.MOOD_COLD / 2 : Balance.MOOD_COLD;
                e.addThought("cold", cold, 24000);
                e.removeThought("warm_home");
            }
        }

        int unheated = houses.size() - heatedSet.size();
        if (unheated > 0 && deficit > 0) {
            int missingLogs = Math.max(1, (deficit + 299) / 300);
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.houses_cold",
                    unheated, missingLogs).withStyle(ChatFormatting.AQUA));
        }
        SettlementService.manager(level).setDirty();
        return new HeatingResult(houses.size(), heatedSet.size(), deficit);
    }

    /** Computes Town Hall "Winter Readiness" figures (visible from mid-summer through the end of winter). */
    public static Views.WinterReadiness readiness(ServerLevel level, Settlement s) {
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)) {
            return Views.WinterReadiness.HIDDEN;
        }
        Seasons.Season season = Seasons.season(level);
        int dayOfSeason = Seasons.dayOfSeason(level);
        int len = Seasons.lengthDays();
        boolean visible = season == Seasons.Season.WINTER
                || season == Seasons.Season.AUTUMN
                || (season == Seasons.Season.SUMMER && dayOfSeason > len / 2);

        int winterDays = season == Seasons.Season.WINTER ? Math.max(1, len - dayOfSeason + 1) : len;
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        int foodHave = Storage.totalNutrition(storage);
        int foodNeed = s.residents.size() * winterDays * Balance.WINTER_FOOD_PER_RESIDENT_DAY;
        int fuelHave = s.stats.getOrDefault(BUFFER, 0) + warehouseFuel(fuelStorage(level, s));
        int fuelNeed = validHouseCount(s) * winterDays * Balance.HEAT_PER_HOUSE_PER_DAY;
        int clothingHave = Clothing.dressedCount(level, s);
        int clothingNeed = s.residents.size();
        return new Views.WinterReadiness(visible, foodHave, foodNeed, fuelHave, fuelNeed, clothingHave, clothingNeed);
    }
}
