package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.expedition.Destinations;
import io.github.operagtx.hearthholm.expedition.Expedition;
import io.github.operagtx.hearthholm.expedition.ExpeditionResolver;
import io.github.operagtx.hearthholm.expedition.Expeditions;
import io.github.operagtx.hearthholm.quest.StoryChain;
import io.github.operagtx.hearthholm.settlement.Festival;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Festivals;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Wave S4: council area {@link Council.Area#EVENTS} ("События").
 * Throws a morale-lifting feast when spirits are low and food reserves are plentiful, and sends
 * otherwise unemployable citizens on low-danger expeditions when success chance reaches
 * {@link Balance#COUNCIL_EXPEDITION_MIN_CHANCE}% while always leaving one expedition slot free for the player.
 */
public final class CouncilEvents {
    public static final String STAT_EXPEDITION_DAY = "s4_expedition_day";

    private CouncilEvents() {}

    public static void session(ServerLevel level, Settlement st) {
        maybeFeast(level, st);
        maybeExpedition(level, st);
    }

    private static void maybeFeast(ServerLevel level, Settlement st) {
        if (st.residents.isEmpty()) return;
        if (Festival.active(level, st) || Festivals.isFestivalDay(level, st)) return;

        long today = SettlementService.day(level);
        if (st.lastFestival >= 0 && today - st.lastFestival < Balance.COUNCIL_FEAST_GAP_DAYS) return;

        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (tod < 4000L || tod > 10000L) return;

        double moodSum = 0.0;
        int adults = 0;
        for (ResidentRecord r : st.residents) {
            if (r.isAway()) continue;
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e)) continue;
            if (!e.isAlive() || !e.hasArrived() || e.isLeaving() || e.isChild()) continue;
            moodSum += e.mood();
            adults++;
        }
        if (adults <= 0 || moodSum / adults >= Balance.COUNCIL_FEAST_MOOD) return;

        int cost = Festival.cost(st);
        if (cost <= 0) return;
        int food = Storage.totalNutrition(Storage.resolve(level, st.storagePositions()));
        if (food < cost * Balance.COUNCIL_FEAST_FOOD_MULT) return;

        if (Festival.start(level, st, true)) {
            Council.decree(level, st, Council.Area.EVENTS,
                    Component.translatable("council.hearthholm.feast", cost), true);
        }
    }

    private static void maybeExpedition(ServerLevel level, Settlement st) {
        if (!StoryChain.tableValid(level, st)) return;
        BlockPos tablePos = st.story.tablePos;
        if (tablePos == null) return;

        for (Expedition ex : st.expeditions) {
            if (ex.state() != Expedition.STATE_DONE) return;
        }
        if (st.alarm || st.raid.phase != RaidState.NONE) return;

        long today = SettlementService.day(level);
        int lastDay = st.stats.getOrDefault(STAT_EXPEDITION_DAY, Integer.MIN_VALUE);
        if (lastDay != Integer.MIN_VALUE && today - lastDay < Balance.COUNCIL_EXPEDITION_GAP_DAYS) return;

        if (!Council.openings(level, st).isEmpty()) return;

        List<SettlerEntity> candidates = new ArrayList<>();
        for (SettlerEntity e : Council.idle(level, st)) {
            if (!People.isManual(st, e.getUUID(), today) && Expeditions.isEligibleForExpedition(e)) {
                candidates.add(e);
            }
        }
        if (candidates.size() < Balance.COUNCIL_EXPEDITION_MIN_IDLE) return;

        Expeditions.ensureBoard(level, st);
        int maxParty = Math.max(1, Balance.EXPEDITION_MAX_PARTY);

        Destinations.Destination bestDest = null;
        List<SettlerEntity> bestParty = null;
        int bestChance = -1;

        for (String destId : st.expeditionDestinations) {
            Destinations.Destination d = Destinations.byId(destId);
            if (d == null || st.tier().index() < d.minTier()) continue;
            if (d.danger() > Balance.COUNCIL_EXPEDITION_MAX_DANGER) continue;

            List<SettlerEntity> ranked = new ArrayList<>(candidates);
            ranked.sort(Comparator.comparingInt((SettlerEntity e) -> -ExpeditionResolver.memberPower(e, d))
                    .thenComparing(SettlerEntity::getUUID));
            List<SettlerEntity> party = List.copyOf(ranked.subList(0, Math.min(maxParty, ranked.size())));

            int totalPower = 0;
            for (SettlerEntity e : party) totalPower += ExpeditionResolver.memberPower(e, d);
            int chance = ExpeditionResolver.successChance(totalPower, d);
            if (chance < Balance.COUNCIL_EXPEDITION_MIN_CHANCE) continue;

            if (bestDest == null
                    || chance > bestChance
                    || (chance == bestChance && d.durationDays() < bestDest.durationDays())
                    || (chance == bestChance && d.durationDays() == bestDest.durationDays() && d.danger() < bestDest.danger())) {
                bestDest = d;
                bestParty = party;
                bestChance = chance;
            }
        }

        if (bestDest == null || bestParty == null) return;

        Expeditions.dispatch(level, st, bestDest, bestParty, tablePos);
        st.stats.put(STAT_EXPEDITION_DAY, (int) today);
        SettlementService.manager(level).setDirty();
        Council.decree(level, st, Council.Area.EVENTS,
                Component.translatable("council.hearthholm.expedition", bestDest.title(), bestParty.size(), bestChance),
                true);
    }
}
