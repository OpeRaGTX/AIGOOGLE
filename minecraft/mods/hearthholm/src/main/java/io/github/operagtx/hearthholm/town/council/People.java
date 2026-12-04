package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.social.Mentorship;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave S3: autonomous town council care for people (area {@link Council.Area#PEOPLE}).
 * Assigns child apprenticeships toward practiced trades (preferring family trade when aptitude permits),
 * manages daytime master-watching lessons, promotes apprentices on coming of age, and retrains workers
 * who have lost their workplace for {@link Balance#COUNCIL_RETRAIN_WAIT_TICKS} continuous ticks.
 */
public final class People {
    private static final String MANUAL_PREFIX = "s3_manual_";
    private static final double WATCH_RANGE_SQR = 48.0 * 48.0;
    private static final int[] WATCH_RADII = {2, 3};

    /** Transient tick timestamp when each currently-excess worker lost their workplace. */
    private static final Map<UUID, Map<UUID, Long>> EXCESS_SINCE = new HashMap<>();

    private People() {}

    public static void reset() {
        EXCESS_SINCE.clear();
    }

    /** Records that the player manually set this resident's profession on {@code day}. */
    public static void markManual(Settlement st, UUID residentId, long day) {
        st.stats.put(MANUAL_PREFIX + residentId, (int) day);
        Map<UUID, Long> excess = EXCESS_SINCE.get(st.id);
        if (excess != null) excess.remove(residentId);
    }

    public static boolean isManual(Settlement st, UUID residentId, long today) {
        Integer setDay = st.stats.get(MANUAL_PREFIX + residentId);
        return setDay != null && today - setDay < Balance.COUNCIL_MANUAL_DAYS;
    }

    private static void pruneManual(Settlement st, long today) {
        st.stats.entrySet().removeIf(e -> {
            if (!e.getKey().startsWith(MANUAL_PREFIX)) return false;
            if (today - e.getValue() >= Balance.COUNCIL_MANUAL_DAYS) return true;
            try {
                UUID id = UUID.fromString(e.getKey().substring(MANUAL_PREFIX.length()));
                return st.resident(id) == null;
            } catch (IllegalArgumentException ex) {
                return true;
            }
        });
    }

    /** True if a trade can be learned by children and assigned by retraining (excludes combat, promoted, bard, builder, hauler). */
    public static boolean isEligibleTrade(@Nullable Identifier id) {
        if (id == null || id.equals(Professions.UNEMPLOYED_ID)) return false;
        Profession p = Professions.REGISTRY.get(id).orElse(null);
        return p != null
                && p != Professions.UNEMPLOYED
                && !p.isCombat()
                && !p.promotionOnly()
                && p != Professions.BARD
                && p != Professions.BUILDER
                && p != Professions.HAULER;
    }

    private static boolean hasWorkplaceType(Profession p) {
        if (p.siteType() != null) return true;
        for (Workshop w : Workshop.values()) {
            if (!w.profession().getPath().endsWith("_none") && w.profession().equals(p.id())) return true;
        }
        return false;
    }

    public static void session(ServerLevel level, Settlement st) {
        if (st.alarm) return;
        long today = SettlementService.day(level);
        pruneManual(st, today);
        assignApprentices(level, st);
        retrainIdleWorkers(level, st, today);
    }

    // ------------------------------------------------------------------------------------------------ apprenticeships

    private static void assignApprentices(ServerLevel level, Settlement st) {
        boolean dirty = st.apprentices.entrySet().removeIf(e -> {
            ResidentRecord r = st.resident(e.getKey());
            if (r == null || r.family.stage() != FamilyData.STAGE_CHILD) return true;
            if (level.getEntity(e.getKey()) instanceof SettlerEntity se) {
                return !se.isAlive() || !se.isChild() || se.isLeaving();
            }
            return false;
        });

        Map<Identifier, Integer> practiced = new LinkedHashMap<>();
        for (ResidentRecord r : st.residents) {
            if (r.family.stage() == FamilyData.STAGE_CHILD || r.family.retired() || r.isAway() || CouncilDefense.isMilitia(st, r.uuid)) continue;
            Identifier prof = r.profession;
            if (level.getEntity(r.uuid) instanceof SettlerEntity se) {
                if (!se.isAlive() || se.isChild() || se.isRetired() || se.isLeaving() || !se.hasArrived()) continue;
                prof = se.professionId();
            }
            if (isEligibleTrade(prof)) practiced.merge(prof, 1, Integer::sum);
        }
        if (practiced.isEmpty()) {
            if (dirty) SettlementService.manager(level).setDirty();
            return;
        }

        for (ResidentRecord r : List.copyOf(st.residents)) {
            if (r.family.stage() != FamilyData.STAGE_CHILD || st.apprentices.containsKey(r.uuid)) continue;
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity child)) continue;
            if (!child.isAlive() || !child.isChild() || child.isLeaving() || !child.hasArrived()) continue;

            Identifier chosen = null;
            boolean familyMatch = false;
            int bestApt = -1, bestWorkers = Integer.MAX_VALUE;
            for (UUID pid : child.family().parents()) {
                Identifier pTrade = parentTrade(level, st, pid);
                if (pTrade == null || !practiced.containsKey(pTrade)) continue;
                int apt = Professions.get(pTrade).aptitude(child.profile());
                if (apt < Balance.COUNCIL_FAMILY_APTITUDE_MIN) continue;
                int cnt = practiced.getOrDefault(pTrade, Integer.MAX_VALUE);
                if (apt > bestApt || (apt == bestApt && cnt < bestWorkers)) {
                    chosen = pTrade;
                    familyMatch = true;
                    bestApt = apt;
                    bestWorkers = cnt;
                }
            }

            if (chosen == null) {
                bestApt = -1;
                bestWorkers = Integer.MAX_VALUE;
                for (Map.Entry<Identifier, Integer> e : practiced.entrySet()) {
                    Identifier cand = e.getKey();
                    int apt = Professions.get(cand).aptitude(child.profile());
                    int cnt = e.getValue();
                    if (apt > bestApt
                            || (apt == bestApt && cnt < bestWorkers)
                            || (apt == bestApt && cnt == bestWorkers && chosen != null && cand.compareTo(chosen) < 0)) {
                        chosen = cand;
                        bestApt = apt;
                        bestWorkers = cnt;
                    }
                }
            }

            if (chosen != null) {
                st.apprentices.put(child.getUUID(), chosen);
                dirty = true;
                Council.decree(level, st, Council.Area.PEOPLE,
                        Component.translatable(familyMatch ? "council.hearthholm.apprentice_family" : "council.hearthholm.apprentice",
                                child.getName(), Professions.get(chosen).label()),
                        false);
            }
        }
        if (dirty) SettlementService.manager(level).setDirty();
    }

    private static @Nullable Identifier parentTrade(ServerLevel level, Settlement st, UUID parentId) {
        if (level.getEntity(parentId) instanceof SettlerEntity pe) {
            if (!pe.isAlive() || pe.isChild() || pe.isRetired() || pe.isLeaving()) return null;
            return pe.professionId();
        }
        ResidentRecord pr = st.resident(parentId);
        if (pr == null || pr.family.retired() || pr.isAway()) return null;
        return pr.profession;
    }

    /** Returns the child's active apprenticeship trade only while {@link Council.Area#PEOPLE} is enabled. */
    public static @Nullable Identifier apprenticeTrade(Settlement st, SettlerEntity child) {
        return Council.on(st, Council.Area.PEOPLE) ? st.apprentices.get(child.getUUID()) : null;
    }

    /** Finds a loaded working master of the child's trade within 48 blocks (parents preferred). */
    public static @Nullable SettlerEntity findMasterForWatch(ServerLevel level, Settlement st, SettlerEntity child) {
        if (st.alarm) return null;
        Identifier trade = apprenticeTrade(st, child);
        if (trade == null) return null;

        SettlerEntity best = null;
        boolean bestParent = false;
        double bestDistSq = WATCH_RANGE_SQR;
        for (SettlerEntity cand : level.getEntitiesOfClass(SettlerEntity.class,
                child.getBoundingBox().inflate(48.0, 16.0, 48.0),
                x -> x != child && st.id.equals(x.settlementId()) && !x.isChild() && trade.equals(x.professionId())
                        && Mentorship.isWorkingState(x)
                        && !io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, x.blockPosition()))) {
            double dSq = child.distanceToSqr(cand);
            if (dSq > WATCH_RANGE_SQR) continue;
            boolean isParent = child.family().parents().contains(cand.getUUID());
            if (best == null || (isParent && !bestParent) || (isParent == bestParent && dSq < bestDistSq)) {
                best = cand;
                bestParent = isParent;
                bestDistSq = dSq;
            }
        }
        return best;
    }

    /** Re-validates the currently watched master during a lesson. */
    public static @Nullable SettlerEntity validWatchMaster(ServerLevel level, Settlement st, SettlerEntity child, UUID masterId) {
        if (st.alarm) return null;
        Identifier trade = apprenticeTrade(st, child);
        if (trade == null) return null;
        if (!(level.getEntity(masterId) instanceof SettlerEntity m)) return null;
        if (!m.isAlive() || m.isChild() || !st.id.equals(m.settlementId()) || !trade.equals(m.professionId())) return null;
        if (io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, m.blockPosition())) return null;
        if (!Mentorship.isWorkingState(m) || child.distanceToSqr(m) > WATCH_RANGE_SQR) return null;
        return m;
    }

    /** Picks a walkable observation tile 2–3 blocks away from {@code master}, never on {@code master}'s own block. */
    public static BlockPos watchSpot(ServerLevel level, SettlerEntity master, SettlerEntity child) {
        Settlement st = child.settlement();
        BlockPos mc = master.blockPosition();
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int r : WATCH_RADII) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy : new int[]{0, -1, 1}) {
                        BlockPos pos = mc.offset(dx, dy, dz);
                        if (io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, pos)) continue;
                        if (!isWalkableSpot(level, pos)) continue;
                        double dSq = child.blockPosition().distSqr(pos);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            best = pos;
                        }
                    }
                }
            }
            if (best != null) return best;
        }
        return mc.relative(master.getDirection(), 2);
    }

    private static boolean isWalkableSpot(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) return false;
        if (level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty()) return false;
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty();
    }

    /** Grants apprentice experience (capped just below level {@link Balance#COUNCIL_APPRENTICE_MAX_LEVEL} + 1) and mood. */
    public static void onWatched(ServerLevel level, Settlement st, SettlerEntity child) {
        Identifier trade = apprenticeTrade(st, child);
        if (trade == null) return;
        int idx = Math.max(0, Math.min(Balance.LEVEL_XP.length - 1, Balance.COUNCIL_APPRENTICE_MAX_LEVEL));
        int cap = Math.max(0, Balance.LEVEL_XP[idx] - 1);
        int cur = child.xp(trade);
        int next = Math.min(cap, cur + Balance.COUNCIL_APPRENTICE_WATCH_XP);
        if (next > cur) child.setXp(trade, next);
        child.addThought("watched_master", 2, 6000);
        child.syncRecord();
        SettlementService.manager(level).setDirty();
    }

    /** Called by {@code Families.growUp}: promotes the apprentice into their learned trade if a workplace is open. */
    public static void onGrownUp(ServerLevel level, Settlement st, SettlerEntity child) {
        Identifier trade = st.apprentices.remove(child.getUUID());
        if (trade == null) return;
        SettlementService.manager(level).setDirty();
        if (!Council.on(st, Council.Area.PEOPLE)) return;

        Profession p = Professions.REGISTRY.get(trade).orElse(null);
        if (p == null || !isEligibleTrade(trade)) return;
        if (Council.openings(level, st).containsKey(trade)) {
            child.setProfession(p);
            Council.decree(level, st, Council.Area.PEOPLE,
                    Component.translatable("council.hearthholm.grown_trade", child.getName(), p.label()), true);
        } else {
            Council.decree(level, st, Council.Area.PEOPLE,
                    Component.translatable("council.hearthholm.grown_no_place", child.getName(), p.label()), false);
        }
    }

    // ------------------------------------------------------------------------------------------------ worker retraining

    private static void retrainIdleWorkers(ServerLevel level, Settlement st, long today) {
        long now = level.getOverworldClockTime();
        Map<UUID, Long> stExcess = EXCESS_SINCE.computeIfAbsent(st.id, k -> new HashMap<>());
        Map<Identifier, Integer> rawSlots = Council.slots(level, st);

        Map<Identifier, List<SettlerEntity>> byProf = new LinkedHashMap<>();
        for (ResidentRecord r : st.residents) {
            if (r.isAway() || CouncilDefense.isMilitia(st, r.uuid)) continue;
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e)) continue;
            if (!e.isAlive() || e.isChild() || e.isRetired() || e.isLeaving() || !e.hasArrived() || e.inParty()) continue;
            Identifier pid = e.professionId();
            if (!isEligibleTrade(pid)) continue;
            Profession prof = Professions.get(pid);
            if (!hasWorkplaceType(prof)) continue;
            byProf.computeIfAbsent(pid, k -> new ArrayList<>()).add(e);
        }

        Set<UUID> excessNow = new HashSet<>();
        List<SettlerEntity> ready = new ArrayList<>();
        for (Map.Entry<Identifier, List<SettlerEntity>> e : byProf.entrySet()) {
            Identifier pid = e.getKey();
            int slots = rawSlots.getOrDefault(pid, 0);
            List<SettlerEntity> workers = e.getValue();
            int excessCount = workers.size() - slots;
            if (excessCount <= 0) continue;

            workers.sort(Comparator.comparingInt((SettlerEntity s) -> s.effectiveLevel(pid))
                    .thenComparingInt(s -> s.xp(pid))
                    .thenComparing(SettlerEntity::getUUID));

            int picked = 0;
            for (SettlerEntity w : workers) {
                if (picked >= excessCount) break;
                if (w.effectiveLevel(pid) >= Balance.COUNCIL_RETRAIN_KEEP_LEVEL) continue;
                if (isManual(st, w.getUUID(), today)) continue;
                picked++;
                UUID wid = w.getUUID();
                excessNow.add(wid);
                Long since = stExcess.get(wid);
                if (since == null || now < since) {
                    stExcess.put(wid, now);
                } else if (now - since >= Balance.COUNCIL_RETRAIN_WAIT_TICKS) {
                    ready.add(w);
                }
            }
        }
        stExcess.keySet().retainAll(excessNow);
        if (ready.isEmpty()) return;

        boolean foodShort = Storage.totalNutrition(Storage.resolve(level, st.storagePositions()))
                < st.residents.size() * Balance.COUNCIL_FOOD_SHORT_PER_RESIDENT;
        int limit = Math.max(1, Balance.COUNCIL_RETRAIN_PER_SESSION);
        int done = 0;
        for (SettlerEntity w : ready) {
            if (done >= limit) break;
            Profession oldProf = w.profession();
            Map<Identifier, Integer> open = Council.openings(level, st);
            open.remove(oldProf.id());
            open.keySet().removeIf(id -> !isEligibleTrade(id));
            if (open.isEmpty()) return;

            boolean hasFood = foodShort && open.keySet().stream().anyMatch(Council::isFoodJob);
            Identifier bestJob = null;
            int bestApt = -1;
            for (Identifier id : open.keySet()) {
                if (hasFood && !Council.isFoodJob(id)) continue;
                int apt = Professions.get(id).aptitude(w.profile());
                if (bestJob == null || apt > bestApt) {
                    bestJob = id;
                    bestApt = apt;
                }
            }
            if (bestJob == null) continue;

            Profession newProf = Professions.get(bestJob);
            w.setProfession(newProf);
            stExcess.remove(w.getUUID());
            done++;
            Council.decree(level, st, Council.Area.PEOPLE,
                    Component.translatable("council.hearthholm.retrain", w.getName(), oldProf.label(), newProf.label()),
                    false);
        }
    }

    /** Child apprenticeship line sent in {@link io.github.operagtx.hearthholm.network.Views.Settler}. */
    public static Component apprenticeLabel(@Nullable Settlement st, SettlerEntity e) {
        if (st == null || !e.isChild()) return Component.empty();
        Identifier trade = st.apprentices.get(e.getUUID());
        if (trade == null) return Component.translatable("gui.hearthholm.apprentice_none");
        Profession p = Professions.get(trade);
        int lvl = e.effectiveLevel(trade);
        return lvl >= 2
                ? Component.translatable("gui.hearthholm.apprentice_progress", p.label(), lvl)
                : Component.translatable("gui.hearthholm.apprentice", p.label());
    }
}
