package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.TierGoals;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave B2: city districts. Past the top tier the resident cap grows by founding districts from the town hall's Goals tab, one
 * after another with no end (unless the server sets {@link Balance#POP_HARD_CAP}). District k needs:
 * <ul>
 *     <li>renown: the top tier's renown + k x {@link Balance#DISTRICT_RENOWN_STEP} (renown is not spent);</li>
 *     <li>the town is full (residents = current cap), so districts follow real growth;</li>
 *     <li>beds for the newcomers already built: housing beds >= current cap + {@link Balance#DISTRICT_POP}.</li>
 * </ul>
 * A district adds {@link Balance#DISTRICT_POP} residents and {@link Balance#DISTRICT_RADIUS} blocks of territory radius (up to
 * {@link Balance#DISTRICT_RADIUS_MAX}), a chronicle entry (ballad and gazette headline) and a name from a list.
 */
public final class Districts {
    public static final String RENOWN = "district_renown", FULL = "district_full", BEDS = "district_beds";
    public static final int NAMES = 12;

    private Districts() {}

    /** The k-th district's name (1-based): twelve named ones, then "District 13", ... */
    public static Component name(int k) {
        return k >= 1 && k <= NAMES ? Component.translatable("district.hearthholm." + (k - 1))
                : Component.translatable("district.hearthholm.numbered", k);
    }

    public static int renownFor(int k) {
        return Balance.TIER_RENOWN[Balance.TIER_RENOWN.length - 1] + k * Balance.DISTRICT_RENOWN_STEP;
    }

    private static boolean atHardCap(Settlement s) {
        return Balance.POP_HARD_CAP > 0 && s.popCap() >= Balance.POP_HARD_CAP;
    }

    /** The Goals tab past the top tier: the rows of the next district (district number in {@link TierGoals.Goals#district()}). */
    public static TierGoals.Goals goals(Settlement s) {
        if (atHardCap(s)) return new TierGoals.Goals(true, List.of(), List.of(), 0);
        int k = s.districts + 1;
        int cap = s.popCap();
        int people = s.residents.size();
        int beds = s.housingBeds().size();
        int needBeds = cap + Balance.DISTRICT_POP;
        List<TierGoals.Row> rows = new ArrayList<>();
        rows.add(new TierGoals.Row(RENOWN, Component.translatable("goal.hearthholm.renown"), s.renown, renownFor(k), s.renown >= renownFor(k),
                true, false, Component.empty()));
        rows.add(new TierGoals.Row(FULL, Component.translatable("goal.hearthholm.district_full"), people, cap, people >= cap, true, false,
                Component.translatable("goal.hearthholm.district_full_tip")));
        rows.add(new TierGoals.Row(BEDS, Component.translatable("goal.hearthholm.district_beds"), beds, needBeds, beds >= needBeds, true, false,
                Component.translatable("goal.hearthholm.district_beds_tip", Balance.DISTRICT_POP)));
        int radiusNow = s.radius();
        int radiusNext = Math.min(Balance.DISTRICT_RADIUS_MAX, radiusNow + Balance.DISTRICT_RADIUS);
        List<Component> unlocks = new ArrayList<>();
        unlocks.add(radiusNext > radiusNow
                ? Component.translatable("goal.hearthholm.unlock.district", Balance.DISTRICT_POP, radiusNext - radiusNow)
                : Component.translatable("goal.hearthholm.unlock.district_maxradius", Balance.DISTRICT_POP));
        unlocks.add(Component.translatable("gui.hearthholm.goals.districts", s.districts, cap));
        return new TierGoals.Goals(false, List.copyOf(rows), List.copyOf(unlocks), k);
    }

    public static boolean ready(Settlement s) {
        if (s.nextTier() != null || atHardCap(s)) return false;
        TierGoals.Goals g = goals(s);
        return g.district() > 0 && g.allDone() && s.hallValid() && s.warehouseValid();
    }

    /** The Goals tab button (owner checked by the caller): founds the next district if every row is done. */
    public static void found(ServerPlayer player, ServerLevel level, Settlement s) {
        foundBy(level, s, player);
    }

    /** Founds the next district; {@code player} null = the town council (wave S1) decided, no chat answers. */
    public static void foundBy(ServerLevel level, Settlement s, @org.jetbrains.annotations.Nullable ServerPlayer player) {
        if (atHardCap(s)) {
            if (player != null) player.sendSystemMessage(Component.translatable("message.hearthholm.district_hard_cap", Balance.POP_HARD_CAP).withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (!ready(s)) {
            if (player != null) player.sendSystemMessage(Component.translatable("message.hearthholm.district_not_ready").withStyle(ChatFormatting.YELLOW));
            return;
        }
        s.districts++;
        Component name = name(s.districts);
        Fx.levelUp(level, s.center, true);
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_DISTRICT,
                Component.translatable("chronicle.hearthholm.district", name, s.popCap()), null,
                s.ownerName, s.districts <= NAMES ? "district.hearthholm." + (s.districts - 1) : "");
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.district_founded", name, s.popCap())
                .withStyle(ChatFormatting.GOLD));
        for (Component c : s.rescan(level)) SettlementService.notify(level, s, c);   // the wider territory: find buildings now inside it
        SettlementService.manager(level).setDirty();
    }
}
