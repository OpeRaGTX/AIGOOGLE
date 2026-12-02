package io.github.operagtx.hearthholm.town.diplomacy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave V1: world-level diplomacy SavedData ({@code hearthholm:diplomacy}) shared across all settlements.
 * Every record stays within DFU's 16-field limit and uses {@code optionalFieldOf} for save compatibility.
 */
public final class DiplomacyState extends SavedData {
    public static final int DEFAULT_FLAGS = 16 | 32; // FEAST_INVITES | ACCEPT_STUDENTS

    public record Pact(
            UUID a,
            UUID b,
            int level,
            int points,
            long sinceDay,
            long cooldownUntil,
            int flagsA,
            int flagsB,
            int discountA,
            int discountB,
            long lastTradeDay,
            Map<String, Long> dailyPointDays
    ) {
        public static final Codec<Pact> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("a").forGetter(Pact::a),
                UUIDUtil.CODEC.fieldOf("b").forGetter(Pact::b),
                Codec.INT.optionalFieldOf("level", 0).forGetter(Pact::level),
                Codec.INT.optionalFieldOf("points", 0).forGetter(Pact::points),
                Codec.LONG.optionalFieldOf("since_day", 0L).forGetter(Pact::sinceDay),
                Codec.LONG.optionalFieldOf("cooldown_until", 0L).forGetter(Pact::cooldownUntil),
                Codec.INT.optionalFieldOf("flags_a", DEFAULT_FLAGS).forGetter(Pact::flagsA),
                Codec.INT.optionalFieldOf("flags_b", DEFAULT_FLAGS).forGetter(Pact::flagsB),
                Codec.INT.optionalFieldOf("discount_a", 0).forGetter(Pact::discountA),
                Codec.INT.optionalFieldOf("discount_b", 0).forGetter(Pact::discountB),
                Codec.LONG.optionalFieldOf("last_trade_day", -1000L).forGetter(Pact::lastTradeDay),
                Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("daily_point_days", Map.of()).forGetter(Pact::dailyPointDays)
        ).apply(i, (a, b, lvl, pts, since, cd, fa, fb, da, db, ltd, dp) ->
                new Pact(a, b, lvl, pts, since, cd, fa, fb, da, db, ltd, Map.copyOf(dp))));

        public boolean involves(UUID id) {
            return a.equals(id) || b.equals(id);
        }

        public UUID other(UUID self) {
            return a.equals(self) ? b : a;
        }

        public int flagsOf(UUID town) {
            return a.equals(town) ? flagsA : b.equals(town) ? flagsB : DEFAULT_FLAGS;
        }

        public int discountOf(UUID town) {
            return a.equals(town) ? discountA : b.equals(town) ? discountB : 0;
        }

        public Pact withLevel(int nextLevel, long day) {
            return new Pact(a, b, nextLevel, points, day, cooldownUntil, flagsA, flagsB, discountA, discountB, lastTradeDay, dailyPointDays);
        }

        public Pact withPoints(int nextPoints, Map<String, Long> nextDays) {
            return new Pact(a, b, level, nextPoints, sinceDay, cooldownUntil, flagsA, flagsB, discountA, discountB, lastTradeDay, Map.copyOf(nextDays));
        }

        public Pact withCooldown(long until) {
            return new Pact(a, b, level, points, sinceDay, until, flagsA, flagsB, discountA, discountB, lastTradeDay, dailyPointDays);
        }

        public Pact withFlags(UUID town, int nextFlags) {
            return a.equals(town)
                    ? new Pact(a, b, level, points, sinceDay, cooldownUntil, nextFlags, flagsB, discountA, discountB, lastTradeDay, dailyPointDays)
                    : new Pact(a, b, level, points, sinceDay, cooldownUntil, flagsA, nextFlags, discountA, discountB, lastTradeDay, dailyPointDays);
        }

        public Pact withDiscount(UUID town, int nextDisc) {
            return a.equals(town)
                    ? new Pact(a, b, level, points, sinceDay, cooldownUntil, flagsA, flagsB, nextDisc, discountB, lastTradeDay, dailyPointDays)
                    : new Pact(a, b, level, points, sinceDay, cooldownUntil, flagsA, flagsB, discountA, nextDisc, lastTradeDay, dailyPointDays);
        }

        public Pact withLastTradeDay(long day) {
            return new Pact(a, b, level, points, sinceDay, cooldownUntil, flagsA, flagsB, discountA, discountB, day, dailyPointDays);
        }
    }

    public record Proposal(
            UUID id,
            UUID from,
            UUID to,
            String kind,
            int arg,
            String text,
            long day,
            int reservedStone,
            int reservedMarks,
            boolean fromAccepted,
            boolean toAccepted,
            @Nullable UUID extra1,
            @Nullable UUID extra2
    ) {
        public static final Codec<Proposal> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.optionalFieldOf("id", UUID.randomUUID()).forGetter(Proposal::id),
                UUIDUtil.CODEC.fieldOf("from").forGetter(Proposal::from),
                UUIDUtil.CODEC.fieldOf("to").forGetter(Proposal::to),
                Codec.STRING.optionalFieldOf("kind", "").forGetter(Proposal::kind),
                Codec.INT.optionalFieldOf("arg", 0).forGetter(Proposal::arg),
                Codec.STRING.optionalFieldOf("text", "").forGetter(Proposal::text),
                Codec.LONG.optionalFieldOf("day", 0L).forGetter(Proposal::day),
                Codec.INT.optionalFieldOf("reserved_stone", 0).forGetter(Proposal::reservedStone),
                Codec.INT.optionalFieldOf("reserved_marks", 0).forGetter(Proposal::reservedMarks),
                Codec.BOOL.optionalFieldOf("from_accepted", false).forGetter(Proposal::fromAccepted),
                Codec.BOOL.optionalFieldOf("to_accepted", false).forGetter(Proposal::toAccepted),
                UUIDUtil.CODEC.optionalFieldOf("extra1").forGetter(p -> Optional.ofNullable(p.extra1())),
                UUIDUtil.CODEC.optionalFieldOf("extra2").forGetter(p -> Optional.ofNullable(p.extra2()))
        ).apply(i, (id, f, t, k, a, txt, d, rs, rm, fa, ta, e1, e2) ->
                new Proposal(id, f, t, k, a, txt, d, Math.max(0, rs), Math.max(0, rm), fa, ta, e1.orElse(null), e2.orElse(null))));

        public Proposal withAccepted(boolean byFrom) {
            return byFrom
                    ? new Proposal(id, from, to, kind, arg, text, day, reservedStone, reservedMarks, true, toAccepted, extra1, extra2)
                    : new Proposal(id, from, to, kind, arg, text, day, reservedStone, reservedMarks, fromAccepted, true, extra1, extra2);
        }
    }

    public record LotEntry(int slot, ItemStack stack, int price, boolean sold) {
        public static final Codec<LotEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("slot", 0).forGetter(LotEntry::slot),
                ItemStack.CODEC.optionalFieldOf("stack", ItemStack.EMPTY).forGetter(LotEntry::stack),
                Codec.INT.optionalFieldOf("price", 0).forGetter(LotEntry::price),
                Codec.BOOL.optionalFieldOf("sold", false).forGetter(LotEntry::sold)
        ).apply(i, LotEntry::new));

        public LotEntry asSold() {
            return new LotEntry(slot, stack, price, true);
        }
    }

    public record PendingPurchase(UUID id, int slot, ItemStack expectedStack, UUID buyerTown, int price, long day) {
        public static final Codec<PendingPurchase> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.optionalFieldOf("id", UUID.randomUUID()).forGetter(PendingPurchase::id),
                Codec.INT.optionalFieldOf("slot", 0).forGetter(PendingPurchase::slot),
                ItemStack.CODEC.optionalFieldOf("expected_stack", ItemStack.EMPTY).forGetter(PendingPurchase::expectedStack),
                UUIDUtil.CODEC.fieldOf("buyer_town").forGetter(PendingPurchase::buyerTown),
                Codec.INT.optionalFieldOf("price", 0).forGetter(PendingPurchase::price),
                Codec.LONG.optionalFieldOf("day", 0L).forGetter(PendingPurchase::day)
        ).apply(i, PendingPurchase::new));
    }

    public record ShopSnapshot(UUID townId, BlockPos pos, List<LotEntry> lots, List<PendingPurchase> pending) {
        public static final Codec<ShopSnapshot> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("town_id").forGetter(ShopSnapshot::townId),
                BlockPos.CODEC.fieldOf("pos").forGetter(ShopSnapshot::pos),
                LotEntry.CODEC.listOf().optionalFieldOf("lots", List.of()).forGetter(ShopSnapshot::lots),
                PendingPurchase.CODEC.listOf().optionalFieldOf("pending", List.of()).forGetter(ShopSnapshot::pending)
        ).apply(i, (t, p, l, pd) -> new ShopSnapshot(t, p, new ArrayList<>(l), new ArrayList<>(pd))));
    }

    public record StudyRecord(
            UUID id,
            UUID homeTown,
            UUID hostTown,
            UUID studentId,
            UUID masterId,
            CompoundTag entityData,
            long returnTick,
            boolean cancelled
    ) {
        public static final Codec<StudyRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.optionalFieldOf("id", UUID.randomUUID()).forGetter(StudyRecord::id),
                UUIDUtil.CODEC.fieldOf("home_town").forGetter(StudyRecord::homeTown),
                UUIDUtil.CODEC.fieldOf("host_town").forGetter(StudyRecord::hostTown),
                UUIDUtil.CODEC.fieldOf("student_id").forGetter(StudyRecord::studentId),
                UUIDUtil.CODEC.fieldOf("master_id").forGetter(StudyRecord::masterId),
                CompoundTag.CODEC.optionalFieldOf("entity_data", new CompoundTag()).forGetter(StudyRecord::entityData),
                Codec.LONG.optionalFieldOf("return_tick", 0L).forGetter(StudyRecord::returnTick),
                Codec.BOOL.optionalFieldOf("cancelled", false).forGetter(StudyRecord::cancelled)
        ).apply(i, StudyRecord::new));

        public StudyRecord asCancelled() {
            return new StudyRecord(id, homeTown, hostTown, studentId, masterId, entityData, returnTick, true);
        }
    }

    public record AidFighter(UUID residentId, UUID helperId, CompoundTag entityData, boolean wounded) {
        public static final Codec<AidFighter> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("resident_id").forGetter(AidFighter::residentId),
                UUIDUtil.CODEC.fieldOf("helper_id").forGetter(AidFighter::helperId),
                CompoundTag.CODEC.optionalFieldOf("entity_data", new CompoundTag()).forGetter(AidFighter::entityData),
                Codec.BOOL.optionalFieldOf("wounded", false).forGetter(AidFighter::wounded)
        ).apply(i, AidFighter::new));

        public AidFighter asWounded() {
            return new AidFighter(residentId, helperId, entityData, true);
        }
    }

    public record AidRecord(
            UUID id,
            UUID fromTown,
            UUID toTown,
            long raidStamp,
            List<AidFighter> fighters,
            boolean raidEnded,
            boolean won,
            List<ItemStack> trophies,
            long returnTick
    ) {
        public static final Codec<AidRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.optionalFieldOf("id", UUID.randomUUID()).forGetter(AidRecord::id),
                UUIDUtil.CODEC.fieldOf("from_town").forGetter(AidRecord::fromTown),
                UUIDUtil.CODEC.fieldOf("to_town").forGetter(AidRecord::toTown),
                Codec.LONG.optionalFieldOf("raid_stamp", 0L).forGetter(AidRecord::raidStamp),
                AidFighter.CODEC.listOf().optionalFieldOf("fighters", List.of()).forGetter(AidRecord::fighters),
                Codec.BOOL.optionalFieldOf("raid_ended", false).forGetter(AidRecord::raidEnded),
                Codec.BOOL.optionalFieldOf("won", false).forGetter(AidRecord::won),
                ItemStack.CODEC.listOf().optionalFieldOf("trophies", List.of()).forGetter(AidRecord::trophies),
                Codec.LONG.optionalFieldOf("return_tick", 0L).forGetter(AidRecord::returnTick)
        ).apply(i, (id, f, t, rs, fig, ended, w, tr, rt) ->
                new AidRecord(id, f, t, rs, new ArrayList<>(fig), ended, w, List.copyOf(tr), rt)));

        public AidRecord withRaidEnded(boolean victory, List<ItemStack> trophyList, long retTick) {
            return new AidRecord(id, fromTown, toTown, raidStamp, fighters, true, victory, List.copyOf(trophyList), retTick);
        }
    }

    public record ContestResult(long week, int category, List<String> winners, int topScore) {
        public static final Codec<ContestResult> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.optionalFieldOf("week", 0L).forGetter(ContestResult::week),
                Codec.INT.optionalFieldOf("category", 0).forGetter(ContestResult::category),
                Codec.STRING.listOf().optionalFieldOf("winners", List.of()).forGetter(ContestResult::winners),
                Codec.INT.optionalFieldOf("top_score", 0).forGetter(ContestResult::topScore)
        ).apply(i, ContestResult::new));
    }

    public static final class ContestState {
        public static final Codec<ContestState> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.optionalFieldOf("week_number", -1L).forGetter(c -> c.weekNumber),
                Codec.INT.optionalFieldOf("category", 0).forGetter(c -> c.category),
                Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.INT).optionalFieldOf("baselines", Map.of()).forGetter(c -> c.baselines),
                ContestResult.CODEC.listOf().optionalFieldOf("history", List.of()).forGetter(c -> c.history)
        ).apply(i, ContestState::new));

        public long weekNumber = -1L;
        public int category = 0;
        public final Map<UUID, Integer> baselines = new HashMap<>();
        public final List<ContestResult> history = new ArrayList<>();

        public ContestState() {}

        public ContestState(long weekNumber, int category, Map<UUID, Integer> baselines, List<ContestResult> history) {
            this.weekNumber = weekNumber;
            this.category = category;
            this.baselines.putAll(baselines);
            this.history.addAll(history);
        }
    }

    public record UnionRecord(
            UUID a,
            UUID b,
            boolean agreed,
            @Nullable UUID builderTown,
            @Nullable BlockPos stonePos,
            boolean stands,
            boolean renownAwarded,
            long lastSupplyDay
    ) {
        public static final Codec<UnionRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("a").forGetter(UnionRecord::a),
                UUIDUtil.CODEC.fieldOf("b").forGetter(UnionRecord::b),
                Codec.BOOL.optionalFieldOf("agreed", false).forGetter(UnionRecord::agreed),
                UUIDUtil.CODEC.optionalFieldOf("builder_town").forGetter(u -> Optional.ofNullable(u.builderTown())),
                BlockPos.CODEC.optionalFieldOf("stone_pos").forGetter(u -> Optional.ofNullable(u.stonePos())),
                Codec.BOOL.optionalFieldOf("stands", false).forGetter(UnionRecord::stands),
                Codec.BOOL.optionalFieldOf("renown_awarded", false).forGetter(UnionRecord::renownAwarded),
                Codec.LONG.optionalFieldOf("last_supply_day", -1L).forGetter(UnionRecord::lastSupplyDay)
        ).apply(i, (a, b, ag, bt, sp, st, ra, ls) ->
                new UnionRecord(a, b, ag, bt.orElse(null), sp.orElse(null), st, ra, ls)));

        public boolean involves(UUID id) {
            return a.equals(id) || b.equals(id);
        }

        public UUID other(UUID id) {
            return a.equals(id) ? b : a;
        }
    }

    public static final Codec<DiplomacyState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Pact.CODEC.listOf().optionalFieldOf("pacts", List.of()).forGetter(s -> s.pacts),
            Proposal.CODEC.listOf().optionalFieldOf("proposals", List.of()).forGetter(s -> s.proposals),
            ShopSnapshot.CODEC.listOf().optionalFieldOf("shops", List.of()).forGetter(s -> s.shops),
            StudyRecord.CODEC.listOf().optionalFieldOf("studies", List.of()).forGetter(s -> s.studies),
            AidRecord.CODEC.listOf().optionalFieldOf("aids", List.of()).forGetter(s -> s.aids),
            ContestState.CODEC.optionalFieldOf("contest").forGetter(s -> Optional.of(s.contest)),
            UnionRecord.CODEC.listOf().optionalFieldOf("unions", List.of()).forGetter(s -> s.unions),
            Codec.STRING.listOf().optionalFieldOf("feast_visited", List.of()).forGetter(s -> List.copyOf(s.feastVisited)),
            Codec.STRING.listOf().optionalFieldOf("aid_warned", List.of()).forGetter(s -> List.copyOf(s.aidWarned))
    ).apply(i, (pacts, props, shops, studies, aids, contest, unions, fv, aw) -> {
        DiplomacyState d = new DiplomacyState();
        d.pacts.addAll(pacts);
        d.proposals.addAll(props);
        d.shops.addAll(shops);
        d.studies.addAll(studies);
        d.aids.addAll(aids);
        d.contest = contest.orElseGet(ContestState::new);
        d.unions.addAll(unions);
        d.feastVisited.addAll(fv);
        d.aidWarned.addAll(aw);
        return d;
    }));

    private static final SavedDataType<DiplomacyState> TYPE = new SavedDataType<>(
            Hearthholm.id("diplomacy"), DiplomacyState::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    public final List<Pact> pacts = new ArrayList<>();
    public final List<Proposal> proposals = new ArrayList<>();
    public final List<ShopSnapshot> shops = new ArrayList<>();
    public final List<StudyRecord> studies = new ArrayList<>();
    public final List<AidRecord> aids = new ArrayList<>();
    public ContestState contest = new ContestState();
    public final List<UnionRecord> unions = new ArrayList<>();
    public final Set<String> feastVisited = new RecentKeys();
    public final Set<String> aidWarned = new RecentKeys();

    /** V1 review: "already done" keys per festival / raid; only the latest ones matter, so the save does not grow forever. */
    private static final class RecentKeys extends java.util.LinkedHashSet<String> {
        private static final int MAX = 256;

        @Override
        public boolean add(String key) {
            boolean added = super.add(key);
            while (size() > MAX) remove(iterator().next());
            return added;
        }
    }

    public DiplomacyState() {}

    public static DiplomacyState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public static UUID minUuid(UUID x, UUID y) {
        return x.compareTo(y) <= 0 ? x : y;
    }

    public static UUID maxUuid(UUID x, UUID y) {
        return x.compareTo(y) <= 0 ? y : x;
    }

    public @Nullable Pact pact(UUID x, UUID y) {
        UUID a = minUuid(x, y), b = maxUuid(x, y);
        for (Pact p : pacts) {
            if (p.a().equals(a) && p.b().equals(b)) return p;
        }
        return null;
    }

    public Pact getOrCreatePact(UUID x, UUID y, long day) {
        Pact cur = pact(x, y);
        if (cur != null) return cur;
        Pact fresh = new Pact(minUuid(x, y), maxUuid(x, y), 0, 0, day, 0L, DEFAULT_FLAGS, DEFAULT_FLAGS, 0, 0, -1000L, Map.of());
        pacts.add(fresh);
        setDirty();
        return fresh;
    }

    public void replacePact(Pact next) {
        for (int i = 0; i < pacts.size(); i++) {
            Pact p = pacts.get(i);
            if (p.a().equals(next.a()) && p.b().equals(next.b())) {
                pacts.set(i, next);
                setDirty();
                return;
            }
        }
        pacts.add(next);
        setDirty();
    }

    public @Nullable ShopSnapshot shop(UUID townId) {
        for (ShopSnapshot s : shops) {
            if (s.townId().equals(townId)) return s;
        }
        return null;
    }

    public void putShop(ShopSnapshot snap) {
        for (int i = 0; i < shops.size(); i++) {
            if (shops.get(i).townId().equals(snap.townId())) {
                shops.set(i, snap);
                setDirty();
                return;
            }
        }
        shops.add(snap);
        setDirty();
    }

    public @Nullable UnionRecord union(UUID x, UUID y) {
        UUID a = minUuid(x, y), b = maxUuid(x, y);
        for (UnionRecord u : unions) {
            if (u.a().equals(a) && u.b().equals(b)) return u;
        }
        return null;
    }

    public void replaceUnion(UnionRecord next) {
        for (int i = 0; i < unions.size(); i++) {
            UnionRecord u = unions.get(i);
            if (u.a().equals(next.a()) && u.b().equals(next.b())) {
                unions.set(i, next);
                setDirty();
                return;
            }
        }
        unions.add(next);
        setDirty();
    }
}
