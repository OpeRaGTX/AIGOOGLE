package io.github.operagtx.hearthholm.threat;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;

/**
 * Wave W8: the Samurai nation. When a town researches the samurai blade, the samurai learn that their secret sword
 * art was stolen and swear to destroy the town. From then on small samurai parties raid it every
 * {@link Balance#SAMURAI_RAID_DAYS} days (never on a festival day, during a rift or another raid). The raid runs on the
 * Ashborn raid machinery ({@link Threats}) with {@code raid_nation = 1} in the town's stats; the Ashborn raid schedule
 * is kept aside and restored when the samurai raid ends.
 * <p>Stats: {@code samurai_war} (1 = declared), {@code samurai_next} (day), {@code raid_nation}, {@code samurai_ash_next}
 * (the saved Ashborn day), {@code samurai_won} / {@code samurai_lost}.
 */
public final class SamuraiWar {
    private SamuraiWar() {}

    public static final String WAR = "samurai_war", NEXT = "samurai_next", NATION = "raid_nation", ASH_NEXT = "samurai_ash_next",
            WON = "samurai_won", LOST = "samurai_lost";
    /** Lab marker of the first won samurai raid (unlocks the shadow arts, wave W9). */
    public static final String TROPHY = "samurai_trophy";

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
        SettlementService.manager(level).setDirty();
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
