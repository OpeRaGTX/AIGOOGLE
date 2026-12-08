package io.github.operagtx.hearthholm.threat;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.world.WorldSitePlacer;
import io.github.operagtx.hearthholm.world.fort.FortData;
import io.github.operagtx.hearthholm.world.fort.FortKind;
import io.github.operagtx.hearthholm.world.fort.FortPlacer;
import io.github.operagtx.hearthholm.world.fort.FortStorage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Wave W8: the Samurai nation. When a town researches the samurai blade, the samurai learn that their secret sword
 * art was stolen and swear to destroy the town. From then on small samurai parties raid it every
 * {@link Balance#SAMURAI_RAID_DAYS} days (never on a festival day, during a rift or another raid). The raid runs on the
 * Ashborn raid machinery ({@link Threats}) with {@code raid_nation = 1} in the town's stats; the Ashborn raid schedule
 * is kept aside and restored when the samurai raid ends.
 * <p>Stats: {@code samurai_war} (1 = declared), {@code samurai_next} (day), {@code raid_nation}, {@code samurai_ash_next}
 * (the saved Ashborn day), {@code samurai_won} / {@code samurai_lost}.
 * <p>Wave W9: a samurai camp (a dojo, {@link FortKind#SAMURAI_DOJO}) is planned 220..360 blocks from the town when the
 * war is declared and is built once a player loads its chunks. Its garrison drops the rare materials more often. When it
 * is cleared, a new one is planned {@link Balance#SAMURAI_RAID_DAYS} days later. Stats: {@code samurai_dojo_plan},
 * {@code _x}, {@code _z}, {@code _tries}, {@code _live}, {@code _next}.
 */
public final class SamuraiWar {
    private SamuraiWar() {}

    public static final String WAR = "samurai_war", NEXT = "samurai_next", NATION = "raid_nation", ASH_NEXT = "samurai_ash_next",
            WON = "samurai_won", LOST = "samurai_lost";
    /** Lab marker of the first won samurai raid (unlocks the shadow arts, wave W9). */
    public static final String TROPHY = "samurai_trophy";
    public static final String DOJO_PLAN = "samurai_dojo_plan", DOJO_X = "samurai_dojo_x", DOJO_Z = "samurai_dojo_z",
            DOJO_TRIES = "samurai_dojo_tries", DOJO_LIVE = "samurai_dojo_live", DOJO_NEXT = "samurai_dojo_next";

    public static boolean atWar(Settlement s) {
        return s.stats.getOrDefault(WAR, 0) == 1;
    }

    public static boolean samuraiRaid(Settlement s) {
        return s.stats.getOrDefault(NATION, 0) == 1;
    }

    /** From the lab: the samurai blade research declares the war. */
    public static void onResearch(ServerLevel level, Settlement s, LabTech.Tech t) {
        if (t != LabTech.Tech.SAMURAI_BLADE || atWar(s)) return;
        declare(level, s);
    }

    public static void declare(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        s.stats.put(WAR, 1);
        s.stats.put(NEXT, (int) (day + Balance.SAMURAI_WAR_FIRST_DAYS));
        s.addChronicle(new ChronicleEntry(day + 1, ChronicleEntry.KIND_RAID_WON, Component.translatable("chronicle.hearthholm.samurai_war"), null));
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.samurai_war").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        planDojo(level, s);
        SettlementService.manager(level).setDirty();
    }

    // ---- wave W9: the samurai camp ----------------------------------------------------------------

    /** Once a second from {@link Threats#tick}: plans, builds and watches the town's samurai camp. */
    public static void tickDojo(ServerLevel level, Settlement s, long day) {
        if (!atWar(s) || !level.dimension().equals(Level.OVERWORLD) || !s.dimension.equals(Level.OVERWORLD)) return;
        if (s.stats.getOrDefault(DOJO_LIVE, 0) == 1) {
            if (liveDojo(level, s) == null) {
                s.stats.remove(DOJO_LIVE);
                s.stats.put(DOJO_NEXT, (int) (day + Balance.SAMURAI_RAID_DAYS));
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.samurai_dojo_cleared",
                        Balance.SAMURAI_RAID_DAYS).withStyle(ChatFormatting.GOLD));
                SettlementService.manager(level).setDirty();
            }
            return;
        }
        if (s.stats.getOrDefault(DOJO_PLAN, 0) != 1) {
            if (day >= s.stats.getOrDefault(DOJO_NEXT, 0)) planDojo(level, s);
            return;
        }
        BlockPos stake = new BlockPos(s.stats.get(DOJO_X), 64, s.stats.get(DOJO_Z));
        Blueprint bp = BlueprintLibrary.fort(FortKind.SAMURAI_DOJO.id());
        if (bp == null || !WorldSitePlacer.footprintChunksLoaded(level, bp, stake)) return;
        FortData f = FortPlacer.placeAt(level, FortKind.SAMURAI_DOJO, stake, facingTowards(stake, s.center), true, true);
        if (f != null) {
            dojoBuilt(level, s, f);
            return;
        }
        int tries = s.stats.getOrDefault(DOJO_TRIES, 0) + 1;
        if (tries >= 8) {                                   // no flat spot here: give up for a few days
            clearPlan(s);
            s.stats.put(DOJO_NEXT, (int) (day + 3));
        } else {                                            // shift along the circle around the town
            s.stats.put(DOJO_TRIES, tries);
            double a = Math.atan2(stake.getZ() - s.center.getZ(), stake.getX() - s.center.getX()) + 0.12;
            double r = Math.sqrt(stake.distSqr(new BlockPos(s.center.getX(), 64, s.center.getZ())));
            s.stats.put(DOJO_X, s.center.getX() + (int) Math.round(Math.cos(a) * r));
            s.stats.put(DOJO_Z, s.center.getZ() + (int) Math.round(Math.sin(a) * r));
        }
        SettlementService.manager(level).setDirty();
    }

    /** Picks the camp's spot and tells the town where the samurai stand. */
    public static void planDojo(ServerLevel level, Settlement s) {
        var rnd = level.getRandom();
        double a = rnd.nextDouble() * Math.PI * 2;
        int r = Balance.DOJO_MIN_DIST + rnd.nextInt(Math.max(1, Balance.DOJO_MAX_DIST - Balance.DOJO_MIN_DIST + 1));
        int x = s.center.getX() + (int) Math.round(Math.cos(a) * r), z = s.center.getZ() + (int) Math.round(Math.sin(a) * r);
        s.stats.put(DOJO_PLAN, 1);
        s.stats.put(DOJO_X, x);
        s.stats.put(DOJO_Z, z);
        s.stats.remove(DOJO_TRIES);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.samurai_dojo", r,
                Threats.direction(Threats.dirOf(s.center, new BlockPos(x, 64, z)))).withStyle(ChatFormatting.RED));
        SettlementService.manager(level).setDirty();
    }

    /** Test hook and builder: raises the camp at {@code stake} at once (no safety or distance checks). */
    public static @Nullable FortData placeDojoAt(ServerLevel level, Settlement s, BlockPos stake) {
        FortData f = FortPlacer.placeAt(level, FortKind.SAMURAI_DOJO, stake, facingTowards(stake, s.center), false, false);
        if (f != null) dojoBuilt(level, s, f);
        return f;
    }

    private static void dojoBuilt(ServerLevel level, Settlement s, FortData f) {
        clearPlan(s);
        s.stats.put(DOJO_LIVE, 1);
        s.stats.put(DOJO_X, f.center.getX());
        s.stats.put(DOJO_Z, f.center.getZ());
        SettlementService.manager(level).setDirty();
    }

    private static void clearPlan(Settlement s) {
        s.stats.remove(DOJO_PLAN);
        s.stats.remove(DOJO_TRIES);
    }

    /** The town's standing (uncleared) samurai camp, if any. */
    public static @Nullable FortData liveDojo(ServerLevel level, Settlement s) {
        int x = s.stats.getOrDefault(DOJO_X, s.center.getX()), z = s.stats.getOrDefault(DOJO_Z, s.center.getZ());
        for (FortData f : FortStorage.get(level.getServer()).all()) {
            if (!f.kind.samurai() || !f.isBuilt() || f.isDropped() || f.isCleared() || f.isCaptured()) continue;
            double dx = f.center.getX() - x, dz = f.center.getZ() - z;
            if (dx * dx + dz * dz <= 48.0 * 48.0) return f;
        }
        return null;
    }

    private static Direction facingTowards(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        return Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
    }

    /** Raid size: a small party. */
    public static int strength(Settlement s) {
        int n = Balance.SAMURAI_RAID_BASE + Balance.SAMURAI_RAID_PER_TIER * Threats.tierIndex(s) + s.stats.getOrDefault(WON, 0);
        return Math.max(2, Math.min(Balance.SAMURAI_RAID_MAX, n));
    }

    /** Called from {@link Threats#tick} when no raid runs: starts the samurai warning when one is due. */
    public static boolean tryStart(ServerLevel level, Settlement s, long day, long tod) {
        if (!atWar(s) || s.raid.phase != RaidState.NONE || s.rift.open() || s.residents.isEmpty()) return false;
        if (day < s.stats.getOrDefault(NEXT, Integer.MAX_VALUE) || tod < 12000 || tod >= 13000) return false;
        if (io.github.operagtx.hearthholm.town.Festivals.isFestivalDay(level, s)) return false;
        start(level, s, Threats.WARNING_TICKS);
        return true;
    }

    /** Starts the samurai warning (also a test hook). */
    public static void start(ServerLevel level, Settlement s, int warningTicks) {
        s.stats.put(NATION, 1);
        s.stats.put(ASH_NEXT, (int) s.raid.nextDay);
        Threats.startWarning(level, s, strength(s), warningTicks);
        s.raid.chieftain = false;
    }

    /** Which raider the spawner sends as the {@code n}-th of a samurai raid. */
    public static EntityType<? extends io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity> raiderType(int n) {
        return n % Balance.SAMURAI_NINJA_EVERY == Balance.SAMURAI_NINJA_EVERY - 1 ? ModEntities.NINJA : ModEntities.SAMURAI;
    }

    /** From {@link Threats#endRaid} / {@link Threats#cancelRaid}: the samurai schedule goes on, the Ashborn one is restored. */
    public static void onEnd(ServerLevel level, Settlement s, boolean won, boolean cancelled) {
        long day = SettlementService.day(level);
        s.stats.remove(NATION);
        int ash = s.stats.getOrDefault(ASH_NEXT, -1);
        s.stats.remove(ASH_NEXT);
        s.raid.nextDay = ash < 0 ? s.raid.nextDay : Math.max(ash, day + 1);
        s.stats.put(NEXT, (int) (day + Balance.SAMURAI_RAID_DAYS));
        if (cancelled) return;
        if (won) {
            s.count(WON, 1);
            if (!s.lab.done.contains(TROPHY)) {
                s.lab.done.add(TROPHY);
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.samurai_trophy").withStyle(ChatFormatting.AQUA));
            }
        } else s.count(LOST, 1);
    }
}
