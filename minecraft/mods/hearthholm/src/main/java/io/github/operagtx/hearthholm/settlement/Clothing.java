package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Set;

/**
 * Wave C1: Warm winter clothing lifecycle, dressing, wear, cold mitigation, and outdoor work penalties.
 * Kept outside {@link SettlerEntity} and {@link SettlementService} to avoid bloating core classes.
 */
public final class Clothing {
    public static final String WEAR_DAY = "clothing_wear_day";

    private static final Set<Identifier> OUTDOOR_PROFESSIONS = Set.of(
            Hearthholm.id("lumberjack"),
            Hearthholm.id("herder"),
            Hearthholm.id("fisher"),
            Hearthholm.id("guard"),
            Hearthholm.id("builder")
    );

    private Clothing() {}

    public static boolean isOutdoorProfession(Identifier prof) {
        return OUTDOOR_PROFESSIONS.contains(prof);
    }

    public static boolean isDressed(SettlerEntity e) {
        return e.hasWarmCoat() && e.hasWoolHat();
    }

    public static boolean isDressed(ResidentRecord r) {
        return r.warmCoatDur > 0 && r.woolHatDur > 0;
    }

    /** Counts residents (including children) who currently have both warm coat and wool hat. */
    public static int dressedCount(ServerLevel level, Settlement s) {
        int dressed = 0;
        for (ResidentRecord r : s.residents) {
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()) {
                if (isDressed(e)) dressed++;
            } else if (isDressed(r)) {
                dressed++;
            }
        }
        return dressed;
    }

    public static int missingCoatCount(ServerLevel level, Settlement s) {
        int missing = 0;
        for (ResidentRecord r : s.residents) {
            boolean hasCoat = level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()
                    ? e.hasWarmCoat() : r.warmCoatDur > 0;
            if (!hasCoat) missing++;
        }
        return missing;
    }

    public static int missingHatCount(ServerLevel level, Settlement s) {
        int missing = 0;
        for (ResidentRecord r : s.residents) {
            boolean hasHat = level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()
                    ? e.hasWoolHat() : r.woolHatDur > 0;
            if (!hasHat) missing++;
        }
        return missing;
    }

    public static int tailorCoatTarget(ServerLevel level, Settlement s) {
        return missingCoatCount(level, s) + Math.max(0, Balance.TAILOR_STOCK_SPARE);
    }

    public static int tailorHatTarget(ServerLevel level, Settlement s) {
        return missingHatCount(level, s) + Math.max(0, Balance.TAILOR_STOCK_SPARE);
    }

    /**
     * Equips missing warm coats and wool hats on residents (including children) from warehouse storage
     * during autumn and winter. Returns number of garments equipped.
     */
    public static int dressResidents(ServerLevel level, Settlement s) {
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        if (storage.isEmpty()) return 0;
        int equipped = 0;
        int maxDur = Math.max(1, Balance.CLOTHING_MAX_DURABILITY);
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive()) continue;
            int coat = e.warmCoatDur();
            int hat = e.woolHatDur();
            boolean changed = false;
            if (coat <= 0) {
                ItemStack got = Storage.take(storage, st -> st.is(ModItems.WARM_COAT), 1);
                if (!got.isEmpty()) {
                    coat = maxDur;
                    equipped++;
                    changed = true;
                }
            }
            if (hat <= 0) {
                ItemStack got = Storage.take(storage, st -> st.is(ModItems.WOOL_HAT), 1);
                if (!got.isEmpty()) {
                    hat = maxDur;
                    equipped++;
                    changed = true;
                }
            }
            if (changed) e.setWarmClothing(coat, hat);
        }
        if (equipped > 0) SettlementService.manager(level).setDirty();
        return equipped;
    }

    /**
     * Reduces clothing durability once per winter day; worn-out garments hit 0 and disappear so the
     * tailor crafts replacements. Returns total garments that wore out in this pass.
     */
    public static int applyDailyWear(ServerLevel level, Settlement s) {
        int wear = Math.max(0, Balance.CLOTHING_WEAR_PER_DAY);
        if (wear == 0) return 0;
        int wornOut = 0;
        boolean changed = false;
        for (ResidentRecord r : s.residents) {
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()) {
                int oldCoat = e.warmCoatDur(), oldHat = e.woolHatDur();
                if (oldCoat > 0 || oldHat > 0) {
                    int newCoat = Math.max(0, oldCoat - wear);
                    int newHat = Math.max(0, oldHat - wear);
                    if (oldCoat > 0 && newCoat == 0) wornOut++;
                    if (oldHat > 0 && newHat == 0) wornOut++;
                    e.setWarmClothing(newCoat, newHat);
                    changed = true;
                }
            } else if (r.warmCoatDur > 0 || r.woolHatDur > 0) {
                int oldCoat = r.warmCoatDur, oldHat = r.woolHatDur;
                r.warmCoatDur = Math.max(0, oldCoat - wear);
                r.woolHatDur = Math.max(0, oldHat - wear);
                if (oldCoat > 0 && r.warmCoatDur == 0) wornOut++;
                if (oldHat > 0 && r.woolHatDur == 0) wornOut++;
                changed = true;
            }
        }
        if (changed) SettlementService.manager(level).setDirty();
        return wornOut;
    }

    /** Undressed residents outdoors in winter suffer the "cold" thought; dressed ones do not. */
    public static void tickOutdoorCold(ServerLevel level, Settlement s) {
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)
                || Seasons.season(level) != Seasons.Season.WINTER) {
            return;
        }
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive()) continue;
            if (e.isSleeping() || Seasons.isSheltered(level, e.blockPosition())) continue;
            if (!isDressed(e)) {
                e.addThought("cold", Balance.MOOD_COLD, 6000);
            }
        }
    }

    /** Periodic settlement hook called once per second from {@link Seasons#tickSettlement}. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)) return;
        Seasons.Season season = Seasons.season(level);
        if ((level.getGameTime() / 20) % 10 == 0) {
            if (season == Seasons.Season.AUTUMN || season == Seasons.Season.WINTER) {
                dressResidents(level, s);
            }
            if (season == Seasons.Season.WINTER) {
                tickOutdoorCold(level, s);
            }
        }
        if (season != Seasons.Season.WINTER) return;
        int day = (int) SettlementService.day(level);
        if (s.stats.getOrDefault(WEAR_DAY, -1) == day) return;
        s.stats.put(WEAR_DAY, day);
        applyDailyWear(level, s);
    }

    /** Multiplier on work speed for outdoor professions during winter when lacking warm clothing. */
    public static float winterWorkMultiplier(SettlerEntity s) {
        if (isUndressedWinterOutdoor(s)) {
            return Math.max(10, Balance.WINTER_UNDRESSED_WORK_PERCENT) / 100f;
        }
        return 1.0f;
    }

    /** How many ticks earlier an undressed outdoor worker finishes shift in winter. */
    public static int earlyHomeTicks(SettlerEntity s) {
        return isUndressedWinterOutdoor(s) ? Math.max(0, Balance.WINTER_UNDRESSED_EARLY_HOME_TICKS) : 0;
    }

    private static boolean isUndressedWinterOutdoor(SettlerEntity s) {
        if (Balance.SEASONS_ENABLED == 0) return false;
        if (!(s.level() instanceof ServerLevel sl) || !sl.dimension().equals(Level.OVERWORLD)) return false;
        if (Seasons.season(sl) != Seasons.Season.WINTER) return false;
        return isOutdoorProfession(s.professionId()) && !isDressed(s);
    }
}
