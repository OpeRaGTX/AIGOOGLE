package io.github.operagtx.hearthholm.town.diplomacy;

import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.party.PartyRoster;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.social.Mentorship;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState.*;
import io.github.operagtx.hearthholm.town.road.Convoys;
import io.github.operagtx.hearthholm.town.road.Migration;
import io.github.operagtx.hearthholm.town.road.Roads;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave V1: peaceful diplomacy between towns owned by different players.
 * Handles relation steps, flags, discounts, inbox proposals, road reserve escrows,
 * double-consent weddings, apprentice exchange studies, and Embassy networking.
 */
public final class Diplomacy {
    public static final int STRANGERS = 0, ACQUAINTED = 1, FRIENDS = 2, UNION = 3;

    public static final int EXPORT_FOOD = 1;
    public static final int EXPORT_GOODS = 2;
    public static final int ACCEPT_MIGRANTS = 4;
    public static final int AUTO_AID = 8;
    public static final int FEAST_INVITES = 16;
    public static final int ACCEPT_STUDENTS = 32;
    public static final int[] FLAG_BITS = {EXPORT_FOOD, EXPORT_GOODS, ACCEPT_MIGRANTS, AUTO_AID, FEAST_INVITES, ACCEPT_STUDENTS};

    public static final String KIND_RELATION = "relation";
    public static final String KIND_ROAD = "road";
    public static final String KIND_WEDDING = "wedding";
    public static final String KIND_STUDENT = "student";
    public static final String KIND_UNION_WORK = "union_work";
    public static final String KIND_AID = "aid";

    private static final int[] DISCOUNTS = {0, 10, 20};
    private static final int THROTTLE_TICKS = 5;
    private static final Map<UUID, Long> LAST_ACTION_TICK = new HashMap<>();
    private static long lastServerDay = Long.MIN_VALUE;

    private Diplomacy() {}

    public static void reset() {
        LAST_ACTION_TICK.clear();
        lastServerDay = Long.MIN_VALUE;
        Treaty.reset();
        NeighbourFeasts.reset();
        GuestRights.reset();
    }

    public static int level(MinecraftServer server, @Nullable UUID a, @Nullable UUID b) {
        if (a == null || b == null || a.equals(b)) return 0;
        Pact p = DiplomacyState.get(server).pact(a, b);
        return p == null ? 0 : p.level();
    }

    public static @Nullable Pact pact(MinecraftServer server, UUID a, UUID b) {
        return DiplomacyState.get(server).pact(a, b);
    }

    public static boolean hasFlag(MinecraftServer server, UUID town, UUID towards, int bit) {
        Pact p = DiplomacyState.get(server).pact(town, towards);
        int flags = p != null ? p.flagsOf(town) : DiplomacyState.DEFAULT_FLAGS;
        return (flags & bit) != 0;
    }

    public static boolean isFriendWith(MinecraftServer server, Settlement targetTown, UUID playerUuid) {
        for (Settlement s : SettlementManager.get(server).all()) {
            if (!SettlementService.isOwnerOrCoOwner(s, playerUuid)) continue;
            if (level(server, targetTown.id, s.id) >= FRIENDS) return true;
        }
        return false;
    }

    public static Component relationLabel(int lvl) {
        return Component.translatable("gui.hearthholm.relation." + Math.max(0, Math.min(3, lvl)));
    }

    public static void addPoints(MinecraftServer server, UUID a, UUID b, int delta, @Nullable String dailyKey, long day) {
        if (delta <= 0 || a.equals(b)) return;
        DiplomacyState state = DiplomacyState.get(server);
        warRelation(server, a, b, delta, dailyKey, day, state);
        Pact p = state.pact(a, b);
        if (p == null || p.level() < ACQUAINTED) return;
        Map<String, Long> days = new HashMap<>(p.dailyPointDays());
        if (dailyKey != null) {
            Long last = days.get(dailyKey);
            if (last != null && last >= day) return;
            days.put(dailyKey, day);
        }
        int next = Math.min(Balance.V1_POINTS_MAX, p.points() + delta);
        state.replacePact(p.withPoints(next, days));
    }

    /** WAR1: the -100..100 pair relation follows the same deeds: trade +1 a day, a feast +5, help +10 (and +3 honor). */
    private static void warRelation(MinecraftServer server, UUID a, UUID b, int delta, @Nullable String dailyKey, long day, DiplomacyState state) {
        if (dailyKey != null) {
            Pact p = state.pact(a, b);
            Long last = p == null ? null : p.dailyPointDays().get(dailyKey);
            if (last != null && last >= day) return;
        }
        int rel = delta == Balance.V1_POINTS_AID ? 10 : delta == Balance.V1_POINTS_FEAST ? 5 : 1;
        io.github.operagtx.hearthholm.town.war.War.addRelation(server, a, b, rel);
        if (delta == Balance.V1_POINTS_AID) io.github.operagtx.hearthholm.town.war.War.addHonor(server, a, io.github.operagtx.hearthholm.town.war.War.HONOR_ALLY_AID);
    }

    // ---- Proposals & Relations ---------------------------------------------------------------------------

    public static boolean proposeRelation(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b, int targetLevel) {
        if (!validDifferentTowns(player, a, b, false)) return false;
        MinecraftServer server = level.getServer();
        long day = SettlementService.day(level);
        DiplomacyState state = DiplomacyState.get(server);
        Pact p = state.getOrCreatePact(a.id, b.id, day);

        if (targetLevel != p.level() + 1 || targetLevel < ACQUAINTED || targetLevel > UNION) return false;
        if (targetLevel >= FRIENDS && (io.github.operagtx.hearthholm.town.war.War.isTraitor(server, a.id) || io.github.operagtx.hearthholm.town.war.War.isTraitor(server, b.id))) {
            notifyErr(player, Component.translatable("message.hearthholm.war_traitor_no_pact"));   // WAR1: a traitor makes no friends for 30 days
            return false;
        }
        if (day < p.cooldownUntil()) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_cooldown", p.cooldownUntil() - day));
            return false;
        }
        if (targetLevel == FRIENDS && p.points() < Balance.V1_FRIENDS_POINTS) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_need_points", Balance.V1_FRIENDS_POINTS));
            return false;
        }
        if (targetLevel == UNION) {
            if (p.points() < Balance.V1_ALLY_POINTS) {
                notifyErr(player, Component.translatable("gui.hearthholm.embassy_need_points", Balance.V1_ALLY_POINTS));
                return false;
            }
            if (a.tier().index() < 2 || b.tier().index() < 2) {
                notifyErr(player, Component.translatable("gui.hearthholm.embassy_need_tier"));
                return false;
            }
        }
        if (hasPendingBetween(state, a.id, b.id, KIND_RELATION)) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_pending"));
            return false;
        }

        state.proposals.add(new Proposal(UUID.randomUUID(), a.id, b.id, KIND_RELATION, targetLevel, "", day,
                0, 0, false, false, null, null));
        state.setDirty();
        announceNewProposal(server, a, b, player);
        return true;
    }

    public static boolean stepDown(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b) {
        if (!validDifferentTowns(player, a, b, true)) return false;
        MinecraftServer server = level.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        Pact p = state.pact(a.id, b.id);
        if (p == null || p.level() <= STRANGERS) return false;

        long day = SettlementService.day(level);
        int nextLevel = p.level() - 1;
        int nextPoints = p.points() / 2;
        Pact updated = new Pact(p.a(), p.b(), nextLevel, nextPoints, p.sinceDay(), day + Balance.V1_COOLDOWN_DAYS,
                p.flagsA(), p.flagsB(), p.discountA(), p.discountB(), p.lastTradeDay(), p.dailyPointDays());
        state.replacePact(updated);

        // Extinguish union stone bonus if no longer union (road itself stays built per V1 spec §0/§2)
        if (nextLevel < UNION) {
            UnionRecord u = state.union(a.id, b.id);
            if (u != null && u.stands()) {
                state.replaceUnion(new UnionRecord(u.a(), u.b(), u.agreed(), u.builderTown(), u.stonePos(),
                        false, u.renownAwarded(), u.lastSupplyDay()));
            }
        }

        // Cancel higher-tier pending proposals cleanly, refunding any road reserves without loss
        SettlementManager mgr = SettlementManager.get(server);
        for (int i = state.proposals.size() - 1; i >= 0; i--) {
            Proposal pr = state.proposals.get(i);
            if (!between(pr, a.id, b.id)) continue;
            boolean invalidate = switch (pr.kind()) {
                case KIND_UNION_WORK -> nextLevel < UNION;
                case KIND_ROAD, KIND_WEDDING, KIND_STUDENT -> nextLevel < FRIENDS;
                case KIND_RELATION -> pr.arg() > nextLevel + 1;
                default -> false;
            };
            if (invalidate) {
                state.proposals.remove(i);
                refundRoadReserve(server, mgr, pr);
            }
        }
        state.setDirty();

        Component lvlName = relationLabel(nextLevel);
        SettlementService.notify(level, a, Component.translatable("message.hearthholm.relation_down",
                a.displayName(), lvlName).withStyle(ChatFormatting.YELLOW));
        ServerLevel bLvl = server.getLevel(b.dimension);
        if (bLvl != null) {
            SettlementService.notify(bLvl, b, Component.translatable("message.hearthholm.relation_down",
                    a.displayName(), lvlName).withStyle(ChatFormatting.RED));
        }
        return true;
    }

    public static boolean proposeRoad(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b) {
        if (!validDifferentTowns(player, a, b, true)) return false;
        MinecraftServer server = level.getServer();
        long now = level.getGameTime();
        long day = SettlementService.day(level);
        if (level(server, a.id, b.id) < FRIENDS) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_locked", relationLabel(FRIENDS)));
            return false;
        }
        if (Roads.isRelocating(a, now) || Roads.isRelocating(b, now)) return false;
        int dist = Roads.horizontalDistance(a.center, b.center);
        if (dist > Balance.ROAD_MAX_DISTANCE) {
            notifyErr(player, Component.translatable("message.hearthholm.road_too_far"));
            return false;
        }
        if (a.roadTo(b.id) != null) return false;
        if (a.roads.size() >= Balance.ROAD_MAX_PER_TOWN || b.roads.size() >= Balance.ROAD_MAX_PER_TOWN) {
            notifyErr(player, Component.translatable("message.hearthholm.road_limit", Balance.ROAD_MAX_PER_TOWN));
            return false;
        }
        DiplomacyState state = DiplomacyState.get(server);
        if (hasPendingBetween(state, a.id, b.id, KIND_ROAD)) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_pending"));
            return false;
        }

        int stoneTotal = Roads.stoneCost(dist);
        int marksTotal = Roads.marksCost(dist);
        int stoneReserve = (stoneTotal + 1) / 2;
        int marksReserve = (marksTotal + 1) / 2;

        List<Container> aStorage = Storage.resolve(level, a.storagePositions());
        int stoneHave = Storage.count(aStorage, Roads::isRoadStone);
        int marksHave = Storage.count(aStorage, st -> st.is(ModItems.HEARTH_MARK));
        if (stoneHave < stoneReserve || marksHave < marksReserve) {
            notifyErr(player, Component.translatable("message.hearthholm.road_cost_missing", stoneReserve, marksReserve));
            return false;
        }

        takeExactCount(aStorage, Roads::isRoadStone, stoneReserve);
        takeExactCount(aStorage, st -> st.is(ModItems.HEARTH_MARK), marksReserve);

        state.proposals.add(new Proposal(UUID.randomUUID(), a.id, b.id, KIND_ROAD, dist, "", day,
                stoneReserve, marksReserve, false, false, null, null));
        state.setDirty();
        SettlementManager.get(server).setDirty();
        announceNewProposal(server, a, b, player);
        return true;
    }

    public static void proposeWedding(ServerLevel aLevel, Settlement a, Settlement b, SettlerEntity sa, SettlerEntity sb, long day) {
        MinecraftServer server = aLevel.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        if (hasPendingBetween(state, a.id, b.id, KIND_WEDDING)) return;
        state.proposals.add(new Proposal(UUID.randomUUID(), a.id, b.id, KIND_WEDDING, 0,
                sa.profile().listName().getString() + "|" + sb.profile().listName().getString(),
                day, 0, 0, false, false, sa.getUUID(), sb.getUUID()));
        state.setDirty();
        SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.embassy_new_proposal", b.displayName()).withStyle(ChatFormatting.LIGHT_PURPLE));
        ServerLevel bLvl = server.getLevel(b.dimension);
        if (bLvl != null) {
            SettlementService.notify(bLvl, b, Component.translatable("message.hearthholm.embassy_new_proposal", a.displayName()).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    public static boolean proposeStudent(@Nullable ServerPlayer player, ServerLevel aLevel, Settlement a, Settlement b, UUID studentId) {
        if (!validDifferentTowns(player, a, b, true)) return false;
        MinecraftServer server = aLevel.getServer();
        if (level(server, a.id, b.id) < FRIENDS) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_locked", relationLabel(FRIENDS)));
            return false;
        }
        SettlerEntity student = validStudentEntity(aLevel, a, studentId);
        if (student == null) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_student_none"));
            return false;
        }
        ResidentRecord master = findMasterForStudent(server, b, student.professionId());
        if (master == null) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_student_none"));
            return false;
        }
        DiplomacyState state = DiplomacyState.get(server);
        if (hasPendingBetween(state, a.id, b.id, KIND_STUDENT)) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_pending"));
            return false;
        }
        int marksHave = Storage.count(Storage.resolve(aLevel, a.storagePositions()), st -> st.is(ModItems.HEARTH_MARK));
        if (marksHave < Balance.V1_STUDY_FEE) {
            notifyErr(player, Component.translatable("message.hearthholm.lot_no_marks"));
            return false;
        }

        if (hasFlag(server, b.id, a.id, ACCEPT_STUDENTS)) {
            return executeStudentSend(player, aLevel, a, b, student, master);
        }

        long day = SettlementService.day(aLevel);
        state.proposals.add(new Proposal(UUID.randomUUID(), a.id, b.id, KIND_STUDENT, 0,
                student.profile().listName().getString() + "|" + student.professionId(),
                day, 0, 0, false, false, studentId, master.uuid));
        state.setDirty();
        announceNewProposal(server, a, b, player);
        return true;
    }

    public static boolean proposeUnionWork(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b) {
        if (!validDifferentTowns(player, a, b, true)) return false;
        MinecraftServer server = level.getServer();
        if (level(server, a.id, b.id) < UNION) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_locked", relationLabel(UNION)));
            return false;
        }
        DiplomacyState state = DiplomacyState.get(server);
        UnionRecord cur = state.union(a.id, b.id);
        if (cur != null && cur.agreed()) return false;
        if (hasPendingBetween(state, a.id, b.id, KIND_UNION_WORK)) {
            notifyErr(player, Component.translatable("gui.hearthholm.embassy_pending"));
            return false;
        }
        long day = SettlementService.day(level);
        state.proposals.add(new Proposal(UUID.randomUUID(), a.id, b.id, KIND_UNION_WORK, 0, "", day,
                0, 0, false, false, null, null));
        state.setDirty();
        announceNewProposal(server, a, b, player);
        return true;
    }

    // ---- Inbox Accept / Decline / Withdraw ---------------------------------------------------------------

    public static boolean acceptProposal(@Nullable ServerPlayer player, ServerLevel actorLevel, Settlement actor, UUID propId) {
        if (!canManageAtDesk(player, actor)) return false;
        MinecraftServer server = actorLevel.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        long day = SettlementService.day(actorLevel);

        int idx = indexOfProposal(state, propId);
        if (idx < 0) return false;
        Proposal pr = state.proposals.get(idx);

        if (KIND_AID.equals(pr.kind()) && pr.to().equals(actor.id)) {
            Settlement target = mgr.byId(pr.from());
            if (target == null) {
                state.proposals.remove(idx);
                state.setDirty();
                return false;
            }
            return Aid.sendAid(player, actorLevel, actor, target);
        }

        if (KIND_WEDDING.equals(pr.kind())) {
            boolean isFrom = pr.from().equals(actor.id);
            boolean isTo = pr.to().equals(actor.id);
            if (!isFrom && !isTo) return false;
            Proposal marked = pr.withAccepted(isFrom);
            if (!(marked.fromAccepted() && marked.toAccepted())) {
                state.proposals.set(idx, marked);
                state.setDirty();
                return true;
            }
            io.github.operagtx.hearthholm.town.war.War.addRelation(server, pr.from(), pr.to(), 15);   // WAR1: a wedding binds the towns
            Settlement a = mgr.byId(marked.from());
            Settlement b = mgr.byId(marked.to());
            state.proposals.remove(idx);
            state.setDirty();
            if (a == null || b == null || level(server, a.id, b.id) < FRIENDS) {
                notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
                return false;
            }
            ServerLevel aLvl = server.getLevel(a.dimension);
            ServerLevel bLvl = server.getLevel(b.dimension);
            if (aLvl == null || bLvl == null || !aLvl.isLoaded(a.center) || !bLvl.isLoaded(b.center)) {
                notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
                return false;
            }
            SettlerEntity sA = Migration.findSingleIfLoaded(aLvl, a, marked.extra1());
            SettlerEntity sB = Migration.findSingleIfLoaded(bLvl, b, marked.extra2());
            if (sA == null || sB == null || Families.isCloseRelative(sA.family(), sB.getUUID(), sB.family(), sA.getUUID())) {
                notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
                return false;
            }
            if (!Migration.executeInterTownWedding(aLvl, bLvl, a, b, sA, sB, day, actorLevel.getGameTime())) {
                notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
                return false;
            }
            addPoints(server, a.id, b.id, Balance.V1_POINTS_WEDDING, null, day);
            return true;
        }

        if (!pr.to().equals(actor.id)) return false;
        Settlement from = mgr.byId(pr.from());
        if (from == null) {
            state.proposals.remove(idx);
            state.setDirty();
            return false;
        }

        return switch (pr.kind()) {
            case KIND_RELATION -> acceptRelation(player, server, state, mgr, idx, pr, from, actor, day);
            case KIND_ROAD -> acceptRoad(player, actorLevel, server, state, mgr, idx, pr, from, actor, day);
            case KIND_STUDENT -> acceptStudent(player, actorLevel, server, state, idx, pr, from, actor);
            case KIND_UNION_WORK -> {
                if (level(server, from.id, actor.id) < UNION) {
                    notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
                    yield false;
                }
                state.proposals.remove(idx);
                state.replaceUnion(new UnionRecord(DiplomacyState.minUuid(from.id, actor.id), DiplomacyState.maxUuid(from.id, actor.id),
                        true, null, null, false, false, -1L));
                state.setDirty();
                SettlementService.notify(actorLevel, actor, Component.translatable("gui.hearthholm.embassy_union_agreed").withStyle(ChatFormatting.GOLD));
                ServerLevel fLvl = server.getLevel(from.dimension);
                if (fLvl != null) SettlementService.notify(fLvl, from, Component.translatable("gui.hearthholm.embassy_union_agreed").withStyle(ChatFormatting.GOLD));
                yield true;
            }
            default -> false;
        };
    }

    private static boolean acceptRelation(@Nullable ServerPlayer player, MinecraftServer server, DiplomacyState state,
                                          SettlementManager mgr, int idx, Proposal pr, Settlement from, Settlement to, long day) {
        Pact p = state.getOrCreatePact(from.id, to.id, day);
        int target = pr.arg();
        boolean valid = target == p.level() + 1 && target >= ACQUAINTED && target <= UNION
                && (target != FRIENDS || p.points() >= Balance.V1_FRIENDS_POINTS)
                && (target != UNION || (p.points() >= Balance.V1_ALLY_POINTS && from.tier().index() >= 2 && to.tier().index() >= 2));
        if (!valid) {
            notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
            return false;
        }
        state.proposals.remove(idx);
        state.replacePact(p.withLevel(target, day));
        state.setDirty();

        Component relName = relationLabel(target);
        ServerLevel fLvl = server.getLevel(from.dimension);
        ServerLevel tLvl = server.getLevel(to.dimension);
        if (fLvl != null) {
            SettlementService.notify(fLvl, from, Component.translatable("message.hearthholm.relation_up", to.displayName(), relName).withStyle(ChatFormatting.GOLD));
            Memorials.recordEvent(fLvl, from, ChronicleEntry.KIND_RELATION,
                    Component.translatable("chronicle.hearthholm.relation", to.displayName(), relName), null);
        }
        if (tLvl != null) {
            SettlementService.notify(tLvl, to, Component.translatable("message.hearthholm.relation_up", from.displayName(), relName).withStyle(ChatFormatting.GOLD));
            Memorials.recordEvent(tLvl, to, ChronicleEntry.KIND_RELATION,
                    Component.translatable("chronicle.hearthholm.relation", from.displayName(), relName), null);
        }
        return true;
    }

    private static boolean acceptRoad(@Nullable ServerPlayer player, ServerLevel bLevel, MinecraftServer server, DiplomacyState state,
                                      SettlementManager mgr, int idx, Proposal pr, Settlement a, Settlement b, long day) {
        long now = bLevel.getGameTime();
        if (level(server, a.id, b.id) < FRIENDS || a.roadTo(b.id) != null
                || a.roads.size() >= Balance.ROAD_MAX_PER_TOWN || b.roads.size() >= Balance.ROAD_MAX_PER_TOWN
                || Roads.isRelocating(a, now) || Roads.isRelocating(b, now)) {
            notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
            return false;
        }
        int dist = Roads.horizontalDistance(a.center, b.center);
        int stoneNeed = Math.max(0, Roads.stoneCost(dist) - pr.reservedStone());
        int marksNeed = Math.max(0, Roads.marksCost(dist) - pr.reservedMarks());
        List<Container> bStorage = Storage.resolve(bLevel, b.storagePositions());
        if (Storage.count(bStorage, Roads::isRoadStone) < stoneNeed
                || Storage.count(bStorage, st -> st.is(ModItems.HEARTH_MARK)) < marksNeed) {
            notifyErr(player, Component.translatable("message.hearthholm.road_cost_missing", stoneNeed, marksNeed));
            return false;
        }
        takeExactCount(bStorage, Roads::isRoadStone, stoneNeed);
        takeExactCount(bStorage, st -> st.is(ModItems.HEARTH_MARK), marksNeed);

        state.proposals.remove(idx);
        state.setDirty();
        Roads.linkVerifiedRoad(server, a, b, day);
        return true;
    }

    private static boolean acceptStudent(@Nullable ServerPlayer player, ServerLevel bLevel, MinecraftServer server, DiplomacyState state,
                                         int idx, Proposal pr, Settlement a, Settlement b) {
        ServerLevel aLevel = server.getLevel(a.dimension);
        SettlerEntity student = aLevel != null && aLevel.isLoaded(a.center) && pr.extra1() != null
                ? validStudentEntity(aLevel, a, pr.extra1()) : null;
        ResidentRecord master = student != null ? findMasterForStudent(server, b, student.professionId()) : null;
        if (level(server, a.id, b.id) < FRIENDS || student == null || master == null
                || Storage.count(Storage.resolve(aLevel, a.storagePositions()), st -> st.is(ModItems.HEARTH_MARK)) < Balance.V1_STUDY_FEE) {
            notifyErr(player, Component.translatable("message.hearthholm.embassy_conditions_changed"));
            return false;
        }
        state.proposals.remove(idx);
        state.setDirty();
        return executeStudentSend(player, aLevel, a, b, student, master);
    }

    public static boolean declineProposal(@Nullable ServerPlayer player, ServerLevel level, Settlement actor, UUID propId) {
        if (!canManageAtDesk(player, actor)) return false;
        MinecraftServer server = level.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        int idx = indexOfProposal(state, propId);
        if (idx < 0) return false;
        Proposal pr = state.proposals.get(idx);
        if (!pr.to().equals(actor.id) && !(KIND_WEDDING.equals(pr.kind()) && pr.from().equals(actor.id))) return false;

        state.proposals.remove(idx);
        state.setDirty();
        refundRoadReserve(server, mgr, pr);

        Settlement other = mgr.byId(pr.from().equals(actor.id) ? pr.to() : pr.from());
        if (other != null) {
            ServerLevel oLvl = server.getLevel(other.dimension);
            if (oLvl != null) {
                SettlementService.notify(oLvl, other, Component.translatable("message.hearthholm.embassy_declined",
                        actor.displayName()).withStyle(ChatFormatting.YELLOW));
            }
            if (KIND_WEDDING.equals(pr.kind())) {
                long day = SettlementService.day(level);
                RoadLink la = actor.roadTo(other.id);
                if (la != null) actor.replaceRoad(la.withLastWeddingDay(day));
                RoadLink lb = other.roadTo(actor.id);
                if (lb != null) other.replaceRoad(lb.withLastWeddingDay(day));
                mgr.setDirty();
            }
        }
        return true;
    }

    public static boolean withdrawProposal(@Nullable ServerPlayer player, ServerLevel level, Settlement actor, UUID propId) {
        if (!canManageAtDesk(player, actor)) return false;
        MinecraftServer server = level.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        int idx = indexOfProposal(state, propId);
        if (idx < 0) return false;
        Proposal pr = state.proposals.get(idx);
        if (!pr.from().equals(actor.id)) return false;

        state.proposals.remove(idx);
        state.setDirty();
        refundRoadReserve(server, mgr, pr);
        return true;
    }

    private static void refundRoadReserve(MinecraftServer server, SettlementManager mgr, Proposal pr) {
        if (!KIND_ROAD.equals(pr.kind()) || (pr.reservedStone() <= 0 && pr.reservedMarks() <= 0)) return;
        Settlement from = mgr.byId(pr.from());
        if (from == null) return;
        Settlement to = mgr.byId(pr.to());

        List<ItemStack> items = new ArrayList<>();
        int left = pr.reservedStone();
        while (left > 0) {
            int batch = Math.min(64, left);
            items.add(new ItemStack(Items.COBBLESTONE, batch));
            left -= batch;
        }
        Treaty.deliverOrQueue(server, from, to, items, pr.reservedMarks(), "refund");
        ServerLevel fLvl = server.getLevel(from.dimension);
        if (fLvl != null) {
            SettlementService.notify(fLvl, from, Component.translatable("message.hearthholm.road_neighbour_refund")
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    // ---- Student Execution & Return ----------------------------------------------------------------------

    private static @Nullable SettlerEntity validStudentEntity(ServerLevel level, Settlement a, UUID id) {
        ResidentRecord rr = a.resident(id);
        if (rr == null || rr.isAway() || a.apprentices.containsKey(id)) return null;
        if (!(level.getEntity(id) instanceof SettlerEntity se) || !se.isAlive()) return null;
        if (se.isChild() || se.isRetired() || se.isLeaving() || !se.hasArrived()) return null;
        Identifier profId = se.professionId();
        if (Professions.UNEMPLOYED_ID.equals(profId)) return null;
        return se.effectiveLevel(profId) < Balance.V1_STUDY_MASTER_LEVEL ? se : null;
    }

    private static @Nullable ResidentRecord findMasterForStudent(MinecraftServer server, Settlement b, Identifier studentProf) {
        ServerLevel bLvl = server.getLevel(b.dimension);
        for (ResidentRecord r : b.residents) {
            if (bLvl != null && bLvl.isLoaded(b.center) && r.isAway()) continue;
            if (Math.max(r.level,r.effectiveLevel) >= Balance.V1_STUDY_MASTER_LEVEL && Mentorship.sameDiscipline(r.profession, studentProf)) {
                return r;
            }
        }
        return null;
    }

    public static List<SettlerEntity> eligibleStudents(ServerLevel aLevel, Settlement a, Settlement b) {
        if (level(aLevel.getServer(), a.id, b.id) < FRIENDS) return List.of();
        List<SettlerEntity> out = new ArrayList<>();
        for (ResidentRecord rr : a.residents) {
            SettlerEntity se = validStudentEntity(aLevel, a, rr.uuid);
            if (se != null && findMasterForStudent(aLevel.getServer(), b, se.professionId()) != null) {
                out.add(se);
            }
        }
        return out;
    }

    private static boolean executeStudentSend(@Nullable ServerPlayer player, ServerLevel aLevel, Settlement a, Settlement b,
                                              SettlerEntity student, ResidentRecord master) {
        List<Container> aStorage = Storage.resolve(aLevel, a.storagePositions());
        if (Treaty.takeMarks(aStorage, Balance.V1_STUDY_FEE) < Balance.V1_STUDY_FEE) {
            notifyErr(player, Component.translatable("message.hearthholm.lot_no_marks"));
            return false;
        }
        if (student.isSleeping()) student.stopSleeping();
        if (student.isPassenger()) student.stopRiding();
        Cavalry.releaseTetheredHorse(aLevel, student, false);
        student.endMemorialVisit();
        if (student.inParty()) {
            student.leaveParty();
            PartyRoster.get(aLevel.getServer()).remove(student.getUUID());
        }
        student.setTarget(null);
        student.setLastHurtByMob(null);
        student.getNavigation().stop();
        student.brain().onProfessionChanged();

        long now = aLevel.getGameTime();
        long day = SettlementService.day(aLevel);
        long returnTick = now + Balance.V1_STUDY_DAYS * 24000L;
        ResidentRecord rr = a.resident(student.getUUID());
        if (rr != null) {
            rr.awayUntil = returnTick;
        }
        student.setStatus(Component.translatable("message.hearthholm.student_sent",
                student.profile().listName(), b.displayName(), Balance.V1_STUDY_DAYS));
        student.syncRecord();

        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, aLevel.registryAccess());
        student.saveWithoutId(out);
        CompoundTag nbt = out.buildResult();
        Component studentName = student.profile().listName();
        student.discard();

        MinecraftServer server = aLevel.getServer();
        int dist = Roads.horizontalDistance(a.center, b.center);
        int feeDays = UnionStone.transitDays(server, a, b, dist, a.roadTo(b.id) != null);
        b.convoys.add(new ConvoyRecord(UUID.randomUUID(), a.id, a.displayName().getString(), now, now + feeDays * 24000L,
                List.of(), null, new CompoundTag(), null, new CompoundTag(), null, false, "", false, Balance.V1_STUDY_FEE, "study_fee"));

        DiplomacyState state = DiplomacyState.get(server);
        state.studies.add(new StudyRecord(UUID.randomUUID(), a.id, b.id, student.getUUID(), master.uuid, nbt, returnTick, false));
        state.setDirty();
        SettlementManager.get(server).setDirty();

        SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.student_sent",
                studentName, b.displayName(), Balance.V1_STUDY_DAYS).withStyle(ChatFormatting.AQUA));
        ServerLevel bLevel = server.getLevel(b.dimension);
        if (bLevel != null) {
            SettlementService.notify(bLevel, b, Component.translatable("message.hearthholm.student_arrived",
                    a.displayName()).withStyle(ChatFormatting.AQUA));
        }
        return true;
    }

    public static void tickStudies(MinecraftServer server, long now, long day) {
        DiplomacyState state = DiplomacyState.get(server);
        if (state.studies.isEmpty()) return;
        SettlementManager mgr = SettlementManager.get(server);

        for (int i = state.studies.size() - 1; i >= 0; i--) {
            StudyRecord rec = state.studies.get(i);
            if (now < rec.returnTick()) continue;

            Settlement a = mgr.byId(rec.homeTown());
            if (a == null) {
                state.studies.remove(i);
                state.setDirty();
                continue;
            }
            ServerLevel aLevel = server.getLevel(a.dimension);
            if (aLevel == null || !aLevel.isLoaded(a.center)) continue;

            Settlement b = mgr.byId(rec.hostTown());
            boolean ok = b != null && !rec.cancelled() && level(server, a.id, b.id) >= FRIENDS;

            ResidentRecord rr = a.resident(rec.studentId());
            if (rr != null && rr.expeditionId == null) {
                rr.awayUntil = 0L;
            }
            SettlerEntity restored = restoreStudent(aLevel, a, rr, rec);
            if (restored != null) {
                if (ok) {
                    restored.grantExpeditionXp(Balance.V1_STUDY_XP);
                    restored.addThought("studied_abroad", 4, 24000L);
                    SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.student_back",
                            restored.profile().listName(), Balance.V1_STUDY_XP).withStyle(ChatFormatting.GOLD));
                    ServerLevel bLvl = server.getLevel(b.dimension);
                    if (bLvl != null && bLvl.getEntity(rec.masterId()) instanceof SettlerEntity master) {
                        master.grantExpeditionXp(Balance.V1_STUDY_MASTER_XP);
                    }
                    addPoints(server, a.id, b.id, Balance.V1_POINTS_STUDY, "study", day);
                } else {
                    SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.student_back_empty",
                            restored.profile().listName()).withStyle(ChatFormatting.YELLOW));
                }
                restored.setStatus("idle");
                restored.syncRecord();
            }

            state.studies.remove(i);
            state.setDirty();
            mgr.setDirty();
        }
    }

    private static @Nullable SettlerEntity restoreStudent(ServerLevel aLevel, Settlement a, @Nullable ResidentRecord rr, StudyRecord rec) {
        if (aLevel.getEntity(rec.studentId()) instanceof SettlerEntity already) return already;
        SettlerEntity e = ModEntities.SETTLER.create(aLevel, EntitySpawnReason.LOAD);
        if (e == null) return null;
        if (!rec.entityData().isEmpty()) {
            try {
                e.load(TagValueInput.create(ProblemReporter.DISCARDING, aLevel.registryAccess(), rec.entityData()));
            } catch (RuntimeException ex) {
                if (rr != null) e.setup(rr.profile, a.id);
            }
        } else if (rr != null) {
            e.setup(rr.profile, a.id);
        }
        e.setUUID(rec.studentId());
        e.transferSettlement(a.id);
        BlockPos spot = SettlementService.arrivalSpot(aLevel, a);
        e.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, aLevel.getRandom().nextFloat() * 360f, 0f);
        e.setDeltaMovement(Vec3.ZERO);
        e.setTarget(null);
        e.setLastHurtByMob(null);
        e.stopSleeping();
        e.markArrived();
        aLevel.addFreshEntity(e);
        if (rr == null) {
            a.residents.add(new ResidentRecord(rec.studentId(), e.profile()));
        }
        aLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER, e.getX(), e.getY() + 1.0, e.getZ(), 8, 0.3, 0.4, 0.3, 0.02);
        return e;
    }

    // ---- Flags, Discount, Lifecycle & Server Ticks -------------------------------------------------------

    public static boolean toggleFlag(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b, int bit) {
        if (!validDifferentTowns(player, a, b, false)) return false;
        if ((bit & (EXPORT_FOOD | EXPORT_GOODS | ACCEPT_MIGRANTS | AUTO_AID | FEAST_INVITES | ACCEPT_STUDENTS)) == 0
                || Integer.bitCount(bit) != 1) return false;
        DiplomacyState state = DiplomacyState.get(level.getServer());
        Pact p = state.pact(a.id, b.id);
        if (p == null || p.level() < ACQUAINTED) return false;
        state.replacePact(p.withFlags(a.id, p.flagsOf(a.id) ^ bit));
        return true;
    }

    public static boolean cycleDiscount(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b) {
        if (!validDifferentTowns(player, a, b, false)) return false;
        DiplomacyState state = DiplomacyState.get(level.getServer());
        Pact p = state.pact(a.id, b.id);
        if (p == null || p.level() < FRIENDS) return false;
        int cur = p.discountOf(a.id);
        int next = DISCOUNTS[0];
        for (int i = 0; i < DISCOUNTS.length; i++) {
            if (DISCOUNTS[i] == cur) {
                next = DISCOUNTS[(i + 1) % DISCOUNTS.length];
                break;
            }
        }
        state.replacePact(p.withDiscount(a.id, next));
        return true;
    }

    public static boolean toggleGuestRight(@Nullable ServerPlayer player, ServerLevel level, Settlement a, boolean friend, int bit) {
        if (!canManageAtDesk(player, a)) return false;
        GuestRights.Mask updated = a.guestRights.withToggled(friend, bit);
        if (updated.equals(a.guestRights)) return false;
        a.guestRights = updated;
        SettlementManager.get(level.getServer()).setDirty();
        return true;
    }

    public static void onPlayerJoin(ServerPlayer sp) {
        MinecraftServer server = sp.level().getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        int incoming = 0;
        for (Proposal pr : state.proposals) {
            if (pr.to().equals(pr.from())) continue;
            Settlement to = mgr.byId(pr.to());
            Settlement from = mgr.byId(pr.from());
            boolean mineTo = to != null && SettlementService.canManage(sp, to);
            boolean mineFrom = from != null && SettlementService.canManage(sp, from);
            if (KIND_WEDDING.equals(pr.kind())) {
                if ((mineFrom && !pr.fromAccepted()) || (mineTo && !pr.toAccepted())) incoming++;
            } else if (mineTo) {
                incoming++;
            }
        }
        if (incoming > 0) {
            sp.sendSystemMessage(Component.translatable("message.hearthholm.embassy_inbox_waiting", incoming)
                    .withStyle(ChatFormatting.GOLD));
        }
        NeighbourFeasts.syncJoinWaypoint(sp);
    }

    public static void onSettlementRemoved(MinecraftServer server, Settlement removed) {
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);

        state.pacts.removeIf(p -> p.involves(removed.id));
        for (int i = state.proposals.size() - 1; i >= 0; i--) {
            Proposal pr = state.proposals.get(i);
            if (pr.from().equals(removed.id) || pr.to().equals(removed.id)) {
                state.proposals.remove(i);
                if (!pr.from().equals(removed.id)) {
                    refundRoadReserve(server, mgr, pr);
                }
            }
        }
        for (int i = 0; i < state.studies.size(); i++) {
            StudyRecord sr = state.studies.get(i);
            if (sr.homeTown().equals(removed.id)) {
                state.studies.remove(i--);
            } else if (sr.hostTown().equals(removed.id)) {
                state.studies.set(i, sr.asCancelled());
            }
        }
        state.unions.removeIf(u -> u.involves(removed.id));
        state.aids.removeIf(a -> a.fromTown().equals(removed.id));
        TradingPosts.onRemovedTown(server, removed.id);
        state.setDirty();
    }

    /** Once-per-second server tick (outside settlement loaded filter) for off-map returns, shop flushes, feasts & daily upkeep. */
    public static void tickServer(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        long now = overworld.getGameTime();
        long day = SettlementService.day(overworld);

        TradingPosts.tickServer(server);
        Aid.tickServer(server);
        tickStudies(server, now, day);

        SettlementManager mgr = SettlementManager.get(server);
        for (Settlement s : List.copyOf(mgr.all())) {
            ServerLevel sl = server.getLevel(s.dimension);
            if (sl == null || !sl.isLoaded(s.center) || io.github.operagtx.hearthholm.settlement.Dormancy.asleep(s)) continue;
            NeighbourFeasts.tickVisit(sl, s);
            UnionStone.tick(sl, s);
        }

        if (lastServerDay != day) {
            lastServerDay = day;
            tickDaily(server, mgr, day, now);
        }
    }

    public static void tickDaily(MinecraftServer server, SettlementManager mgr, long day, long now) {
        DiplomacyState state = DiplomacyState.get(server);
        for (int i = state.proposals.size() - 1; i >= 0; i--) {
            Proposal pr = state.proposals.get(i);
            if (day - pr.day() >= Balance.V1_PROPOSAL_DAYS) {
                state.proposals.remove(i);
                refundRoadReserve(server, mgr, pr);
                Settlement from = mgr.byId(pr.from());
                Settlement to = mgr.byId(pr.to());
                if (from != null && to != null) {
                    ServerLevel fLvl = server.getLevel(from.dimension);
                    if (fLvl != null) {
                        SettlementService.notify(fLvl, from, Component.translatable("message.hearthholm.embassy_expired",
                                to.displayName()).withStyle(ChatFormatting.YELLOW));
                    }
                }
                state.setDirty();
            }
        }
        Contest.tickDaily(server, day);
        UnionStone.tryDailySupply(server, day, now);
        tickStudies(server, now, day);
    }

    // ---- C2S Request / Action & Snapshot Builder ---------------------------------------------------------

    public static void handleRequest(ServerPlayer player, Payloads.EmbassyRequest p) {
        if (!allowAction(player)) return;
        ServerLevel sl = player.level();
        Settlement a = SettlementService.deskSettlement(sl, p.desk());
        if (a == null || !canManageAtDesk(player, a)) return;
        sendView(player, sl, a);
    }

    public static void handleAction(ServerPlayer player, Payloads.EmbassyAction p) {
        if (!allowAction(player)) return;
        ServerLevel sl = player.level();
        Settlement a = SettlementService.deskSettlement(sl, p.desk());
        if (a == null || !canManageAtDesk(player, a)) return;
        SettlementManager mgr = SettlementManager.get(sl.getServer());
        Settlement target = mgr.byId(p.target());

        switch (p.kind()) {
            case Payloads.EmbassyAction.PROPOSE_RELATION -> { if (target != null) proposeRelation(player, sl, a, target, p.arg()); }
            case Payloads.EmbassyAction.STEP_DOWN -> { if (target != null) stepDown(player, sl, a, target); }
            case Payloads.EmbassyAction.TOGGLE_FLAG -> { if (target != null) toggleFlag(player, sl, a, target, p.arg()); }
            case Payloads.EmbassyAction.CYCLE_DISCOUNT -> { if (target != null) cycleDiscount(player, sl, a, target); }
            case Payloads.EmbassyAction.PROPOSE_ROAD -> { if (target != null) proposeRoad(player, sl, a, target); }
            case Payloads.EmbassyAction.CLOSE_ROAD -> { if (target != null) Roads.closeRoad(player, sl, a, target); }
            case Payloads.EmbassyAction.SEND_PARCEL -> { if (target != null) Treaty.sendParcel(player, sl, a, target, p.arg()); }
            case Payloads.EmbassyAction.BUY_LOT -> { if (target != null) TradingPosts.buyLot(player, sl, a, target, p.arg(), p.arg2()); }
            case Payloads.EmbassyAction.SEND_STUDENT -> {
                Settlement host = findStudentHostBySettlementOrIndex(sl, mgr, a, p.target(), p.arg());
                if (host != null) {
                    List<SettlerEntity> list = eligibleStudents(sl, a, host);
                    if (p.arg2() >= 0 && p.arg2() < list.size()) {
                        proposeStudent(player, sl, a, host, list.get(p.arg2()).getUUID());
                    }
                }
            }
            case Payloads.EmbassyAction.PROPOSE_UNION -> { if (target != null) proposeUnionWork(player, sl, a, target); }
            case Payloads.EmbassyAction.ACCEPT -> acceptProposal(player, sl, a, p.target());
            case Payloads.EmbassyAction.DECLINE -> declineProposal(player, sl, a, p.target());
            case Payloads.EmbassyAction.WITHDRAW -> withdrawProposal(player, sl, a, p.target());
            case Payloads.EmbassyAction.TOGGLE_RIGHT -> toggleGuestRight(player, sl, a, p.arg() == 1, p.arg2());
            default -> {}
        }
        sendView(player, sl, a);
    }

    private static @Nullable Settlement findStudentHostBySettlementOrIndex(ServerLevel sl, SettlementManager mgr, Settlement a, UUID target, int arg) {
        return mgr.byId(target);
    }

    public static void sendView(ServerPlayer player, ServerLevel level, Settlement a) {
        MinecraftServer server = level.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        long day = SettlementService.day(level);
        long now = level.getGameTime();

        List<Payloads.EmbassyData.NeighbourEntry> neighbours = new ArrayList<>();
        for (Settlement b : mgr.all()) {
            if (b == a || a.owner.equals(b.owner) || !a.dimension.equals(b.dimension)) continue;
            Pact p = state.pact(a.id, b.id);
            int rel = p == null ? 0 : p.level();
            int pts = p == null ? 0 : p.points();
            int cd = p == null ? 0 : (int) Math.max(0L, p.cooldownUntil() - day);
            int flags = p == null ? DiplomacyState.DEFAULT_FLAGS : p.flagsOf(a.id);
            int disc = p == null ? 0 : p.discountOf(a.id);
            int dist = Roads.horizontalDistance(a.center, b.center);
            boolean linked = a.roadTo(b.id) != null;
            boolean pendingRel = hasPendingBetween(state, a.id, b.id, KIND_RELATION);
            boolean pendingRoad = hasPendingBetween(state, a.id, b.id, KIND_ROAD);
            boolean pendingStudent = hasPendingBetween(state, a.id, b.id, KIND_STUDENT);
            boolean pendingUnion = hasPendingBetween(state, a.id, b.id, KIND_UNION_WORK);
            UnionRecord u = state.union(a.id, b.id);
            boolean unionAgreed = u != null && u.agreed();
            boolean unionStands = u != null && u.stands() && rel >= UNION;

            List<Payloads.EmbassyData.LotView> lots = new ArrayList<>();
            if (rel >= ACQUAINTED) {
                for (LotEntry le : TradingPosts.visibleLots(server, b.id)) {
                    lots.add(new Payloads.EmbassyData.LotView(le.slot(), le.stack().copy(), le.price()));
                }
            }
            List<Payloads.EmbassyData.StudentCandidate> students = new ArrayList<>();
            if (rel >= FRIENDS && level.isLoaded(a.center)) {
                for (SettlerEntity se : eligibleStudents(level, a, b)) {
                    students.add(new Payloads.EmbassyData.StudentCandidate(se.getUUID(), se.profile().listName(), se.profession().label()));
                }
            }
            int stoneHalf = (Roads.stoneCost(dist) + 1) / 2;
            int marksHalf = (Roads.marksCost(dist) + 1) / 2;
            neighbours.add(new Payloads.EmbassyData.NeighbourEntry(
                    b.id, b.displayName(), b.ownerName, b.tier().key(), dist, rel, pts, cd,
                    flags, disc, linked, stoneHalf, marksHalf,
                    pendingRel, pendingRoad, pendingStudent, pendingUnion, unionAgreed, unionStands,
                    b.tier().index() >= 2 && a.tier().index() >= 2, lots, students));
        }
        neighbours.sort(Comparator.comparingInt((Payloads.EmbassyData.NeighbourEntry n) -> -n.relation())
                .thenComparingInt(Payloads.EmbassyData.NeighbourEntry::distance));

        List<Payloads.EmbassyData.ProposalView> inbox = new ArrayList<>();
        for (Proposal pr : state.proposals) {
            boolean isTo = pr.to().equals(a.id);
            boolean isFrom = pr.from().equals(a.id);
            if (!isTo && !isFrom) continue;
            Settlement fromTown = mgr.byId(pr.from());
            Settlement toTown = mgr.byId(pr.to());
            if (fromTown == null || toTown == null) continue;
            int expires = (int) Math.max(0L, Balance.V1_PROPOSAL_DAYS - (day - pr.day()));

            if (KIND_WEDDING.equals(pr.kind())) {
                boolean iAccepted = isFrom ? pr.fromAccepted() : pr.toAccepted();
                Component line = describeProposal(pr, fromTown, toTown, true);
                inbox.add(new Payloads.EmbassyData.ProposalView(pr.id(), !iAccepted, pr.kind(), line, expires));
            } else {
                boolean incoming = isTo;
                Component line = describeProposal(pr, fromTown, toTown, incoming);
                inbox.add(new Payloads.EmbassyData.ProposalView(pr.id(), incoming, pr.kind(), line, expires));
            }
        }

        Contest.LiveBoard board = Contest.boardFor(server, a, day);
        List<Payloads.EmbassyData.ContestRow> cRows = board.rows().stream()
                .map(r -> new Payloads.EmbassyData.ContestRow(r.place(), r.townName(), r.score())).toList();
        List<Payloads.EmbassyData.PastContest> cPast = board.history().stream()
                .map(h -> new Payloads.EmbassyData.PastContest(Contest.categoryLabel(h.category()), String.join(", ", h.winners())))
                .toList();

        int parcelItems = Treaty.countParcelItems(level, a);
        int warehouseMarks = Storage.count(Storage.resolve(level, a.storagePositions()), st -> st.is(ModItems.HEARTH_MARK));

        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.EmbassyData(
                a.center, a.displayName(), a.tier().index(), parcelItems, warehouseMarks,
                a.roads.size() >= Balance.ROAD_MAX_PER_TOWN, Roads.isRelocating(a, now),
                neighbours, inbox, board.active(), Contest.categoryLabel(board.category()), board.daysLeft(), cRows, cPast,
                a.guestRights.friends(), a.guestRights.others()));
    }

    private static Component describeProposal(Proposal pr, Settlement fromTown, Settlement toTown, boolean incoming) {
        Settlement peer = incoming ? fromTown : toTown;
        String peerOwner = peer.ownerName == null || peer.ownerName.isBlank() ? "?" : peer.ownerName;
        return switch (pr.kind()) {
            case KIND_RELATION -> Component.translatable("gui.hearthholm.proposal_relation",
                    peer.displayName(), peerOwner, relationLabel(pr.arg()));
            case KIND_ROAD -> Component.translatable("gui.hearthholm.proposal_road",
                    peer.displayName(), peerOwner, pr.reservedStone(), pr.reservedMarks());
            case KIND_WEDDING -> {
                String[] parts = pr.text().split("\\|", 2);
                String n1 = parts.length > 0 ? parts[0] : "?";
                String n2 = parts.length > 1 ? parts[1] : "?";
                yield Component.translatable("gui.hearthholm.proposal_wedding",
                        fromTown.displayName(), peerOwner, n1, n2);
            }
            case KIND_STUDENT -> {
                String[] parts = pr.text().split("\\|", 2);
                String stName = parts.length > 0 ? parts[0] : "?";
                Identifier profId = parts.length > 1 ? Identifier.tryParse(parts[1]) : null;
                Profession prof = profId != null ? Professions.get(profId) : Professions.UNEMPLOYED;
                yield Component.translatable("gui.hearthholm.proposal_student",
                        peer.displayName(), peerOwner, stName, prof.label());
            }
            case KIND_UNION_WORK -> Component.translatable("gui.hearthholm.proposal_union_work",
                    peer.displayName(), peerOwner);
            case KIND_AID -> Component.translatable("gui.hearthholm.proposal_aid", fromTown.displayName());
            default -> Component.literal(pr.kind());
        };
    }

    // ---- Helpers -----------------------------------------------------------------------------------------

    private static boolean validDifferentTowns(@Nullable ServerPlayer player, Settlement a, Settlement b, boolean requireNotRelocating) {
        if (a.id.equals(b.id) || a.owner.equals(b.owner) || !a.dimension.equals(b.dimension)) return false;
        return canManageAtDesk(player, a);
    }

    private static boolean canManageAtDesk(@Nullable ServerPlayer player, Settlement a) {
        if (player == null) return true;
        if (!SettlementService.canManage(player, a)) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.embassy_not_yours").withStyle(ChatFormatting.RED));
            return false;
        }
        if (player.blockPosition().distSqr(a.center) > (double) Balance.V1_REACH * Balance.V1_REACH) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.embassy_too_far").withStyle(ChatFormatting.RED));
            return false;
        }
        return true;
    }

    private static void notifyErr(@Nullable ServerPlayer player, Component msg) {
        if (player != null) player.sendSystemMessage(msg.copy().withStyle(ChatFormatting.RED));
    }

    private static void announceNewProposal(MinecraftServer server, Settlement from, Settlement to, @Nullable ServerPlayer actor) {
        if (actor != null) {
            actor.sendSystemMessage(Component.translatable("message.hearthholm.embassy_proposal_sent", to.displayName())
                    .withStyle(ChatFormatting.GREEN));
        }
        ServerLevel toLvl = server.getLevel(to.dimension);
        if (toLvl != null) {
            SettlementService.notify(toLvl, to, Component.translatable("message.hearthholm.embassy_new_proposal",
                    from.displayName()).withStyle(ChatFormatting.GOLD));
        }
    }

    private static boolean between(Proposal pr, UUID a, UUID b) {
        return (pr.from().equals(a) && pr.to().equals(b)) || (pr.from().equals(b) && pr.to().equals(a));
    }

    private static boolean hasPendingBetween(DiplomacyState state, UUID a, UUID b, String kind) {
        for (Proposal pr : state.proposals) {
            if (kind.equals(pr.kind()) && between(pr, a, b)) return true;
        }
        return false;
    }

    private static int indexOfProposal(DiplomacyState state, UUID id) {
        for (int i = 0; i < state.proposals.size(); i++) {
            if (state.proposals.get(i).id().equals(id)) return i;
        }
        return -1;
    }

    private static void takeExactCount(List<Container> storage, java.util.function.Predicate<ItemStack> pred, int need) {
        int left = need;
        while (left > 0) {
            ItemStack part = Storage.take(storage, pred, left);
            if (part.isEmpty()) break;
            left -= part.getCount();
        }
    }

    private static boolean allowAction(ServerPlayer player) {
        long now = player.level().getGameTime();
        Long last = LAST_ACTION_TICK.get(player.getUUID());
        if (last != null && now - last < THROTTLE_TICKS) return false;
        LAST_ACTION_TICK.put(player.getUUID(), now);
        return true;
    }
}
