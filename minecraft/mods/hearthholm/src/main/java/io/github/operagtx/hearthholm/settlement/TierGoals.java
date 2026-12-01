package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/**
 * "What do I need for the next tier": explains row by row the very condition {@link Settlement#meetsTier} checks
 * (renown, and from hamlet on a valid town hall and warehouse), plus what the next tier unlocks. Wave N1.
 */
public final class TierGoals {
    private TierGoals() {}

    private static final StreamCodec<RegistryFriendlyByteBuf, Component> COMP = ComponentSerialization.TRUSTED_STREAM_CODEC;

    /**
     * One line of the goal list.
     *
     * @param id   stable id ("renown", "hall", "warehouse", "residents")
     * @param bar  numeric row (draws {@code current/required} and a progress bar); otherwise just a check mark
     * @param info shown for orientation only, the tier check does not need it (resident cap of the next tier)
     * @param tip  what to do about a missing requirement (empty when done or not applicable)
     */
    public record Row(String id, Component label, int current, int required, boolean done, boolean bar, boolean info, Component tip) {
        static void write(RegistryFriendlyByteBuf b, Row r) {
            b.writeUtf(r.id);
            COMP.encode(b, r.label);
            b.writeVarInt(r.current);
            b.writeVarInt(r.required);
            b.writeBoolean(r.done);
            b.writeBoolean(r.bar);
            b.writeBoolean(r.info);
            COMP.encode(b, r.tip);
        }

        static Row read(RegistryFriendlyByteBuf b) {
            return new Row(b.readUtf(), COMP.decode(b), b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readBoolean(), b.readBoolean(), COMP.decode(b));
        }

        public float fraction() {
            return required <= 0 ? 1f : Math.max(0f, Math.min(1f, current / (float) required));
        }
    }

    /**
     * The goals of one settlement.
     *
     * @param maxTier  the settlement already is at the highest tier (no rows)
     * @param unlocks  what the next tier brings: blueprints, territory radius, resident cap
     * @param district wave B2: past the top tier, the number of the district these rows are for (0 = tier goals)
     */
    public record Goals(boolean maxTier, List<Row> rows, List<Component> unlocks, int district) {
        public Goals(boolean maxTier, List<Row> rows, List<Component> unlocks) {
            this(maxTier, rows, unlocks, 0);
        }

        /** "No data" (a view written by an older version): the client falls back to the plain renown line. */
        public static final Goals NONE = new Goals(false, List.of(), List.of());
        public static final StreamCodec<RegistryFriendlyByteBuf, Goals> CODEC = StreamCodec.of(Goals::write, Goals::read);

        static void write(RegistryFriendlyByteBuf b, Goals g) {
            b.writeBoolean(g.maxTier);
            b.writeVarInt(g.rows.size());
            for (Row r : g.rows) Row.write(b, r);
            b.writeVarInt(g.unlocks.size());
            for (Component c : g.unlocks) COMP.encode(b, c);
            b.writeVarInt(g.district);
        }

        static Goals read(RegistryFriendlyByteBuf b) {
            boolean max = b.readBoolean();
            List<Row> rows = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) rows.add(Row.read(b));
            List<Component> unlocks = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) unlocks.add(COMP.decode(b));
            return new Goals(max, List.copyOf(rows), List.copyOf(unlocks), b.readVarInt());
        }

        /** Every row the tier check really needs is done (info rows do not count). */
        public boolean allDone() {
            for (Row r : rows) if (!r.info && !r.done) return false;
            return true;
        }

        public Row row(String id) {
            for (Row r : rows) if (r.id.equals(id)) return r;
            return null;
        }
    }

    public static final String RENOWN = "renown", HALL = "hall", WAREHOUSE = "warehouse", RESIDENTS = "residents";

    public static Goals compute(Settlement s) {
        SettlementTier next = s.nextTier();
        if (next == null) return io.github.operagtx.hearthholm.town.Districts.goals(s);   // wave B2: districts past the top tier
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(RENOWN, Component.translatable("goal.hearthholm.renown"), s.renown, next.renown(), s.renown >= next.renown(), true, false, Component.empty()));
        if (next.needsBuildings()) {
            rows.add(building(s, BuildingRecord.HALL, HALL, "gui.hearthholm.hall", "hint.hearthholm.build_hall", s.hallValid()));
            rows.add(building(s, BuildingRecord.WAREHOUSE, WAREHOUSE, "gui.hearthholm.warehouse", "hint.hearthholm.build_warehouse", s.warehouseValid()));
        }
        int people = s.residents.size();
        rows.add(new Row(RESIDENTS, Component.translatable("goal.hearthholm.residents"), people, next.popCap(), people >= next.popCap(), true, true,
                Component.translatable("goal.hearthholm.residents_tip")));
        return new Goals(false, List.copyOf(rows), unlocks(s.tier(), next));
    }

    private static Row building(Settlement s, int role, String id, String labelKey, String missingHint, boolean valid) {
        Component tip = Component.empty();
        if (!valid) {
            tip = Component.translatable(missingHint);
            for (BuildingRecord b : s.buildings) {
                if (b.is(role) && !b.valid()) { tip = Component.translatable("problem.hearthholm." + b.problem()); break; }
            }
        }
        return new Row(id, Component.translatable(labelKey), valid ? 1 : 0, 1, valid, false, false, tip);
    }

    private static List<Component> unlocks(SettlementTier cur, SettlementTier next) {
        List<Component> out = new ArrayList<>();
        List<String> bps = BlueprintLibrary.unlockedAt(next.index());
        if (!bps.isEmpty()) {
            // wave N6: the Goals tab shows this on ONE line: at most two names, the rest as a count ("... и ещё 6")
            int shown = Math.min(bps.size(), 2);
            MutableComponent names = Component.empty();
            for (int i = 0; i < shown; i++)
                names.append(i == 0 ? Component.empty() : Component.literal(", ")).append(Component.translatable("blueprint.hearthholm." + bps.get(i)));
            out.add(bps.size() > shown ? Component.translatable("goal.hearthholm.unlock.blueprints_more", names, bps.size() - shown)
                    : Component.translatable("goal.hearthholm.unlock.blueprints", names));
        }
        out.add(Component.translatable("goal.hearthholm.unlock.radius", cur.radius(), next.radius()));
        out.add(Component.translatable("goal.hearthholm.unlock.cap", cur.popCap(), next.popCap()));
        return List.copyOf(out);
    }

    /** One chat line: what to aim for after reaching a tier (or that there is nothing higher). */
    public static Component nextGoalLine(Settlement s) {
        SettlementTier next = s.nextTier();
        if (next == null) return Component.translatable("gui.hearthholm.goals.district_title", s.districts + 1,
                io.github.operagtx.hearthholm.town.Districts.name(s.districts + 1));   // wave B2
        return Component.translatable(next.needsBuildings() ? "message.hearthholm.tier_next" : "message.hearthholm.tier_next_renown",
                next.label(), next.renown());
    }
}
