package io.github.operagtx.hearthholm.expedition;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.ExpeditionTableBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.party.PartyRoster;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Server-side expedition manager: maintains the 3-slot board rotation, validates C2S dispatches,
 * packs departing settlers via 26.3 Entity NBT serialization ({@link TagValueOutput}), simulates completion
 * on return ticks, restores survivors, handles overflow storage, chronicles, and bereavement.
 */
public final class Expeditions {
    /** 20 s: members walk to the table; whoever is still farther than ~5.5 blocks after this is packed anyway. */
    private static final int GATHER_TIMEOUT_TICKS = 400;

    private Expeditions() {}

    /** Refreshes the 3 board destinations every {@code Balance.EXPEDITION_REFRESH_DAYS} days. */
    public static void ensureBoard(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        boolean expired = s.expeditionDestDay < 0
                || day - s.expeditionDestDay >= Math.max(1, Balance.EXPEDITION_REFRESH_DAYS)
                || day < s.expeditionDestDay
                || s.expeditionDestinations.size() < 3;
        if (!expired) return;

        long baseSeed = level.getServer().overworld().getSeed()
                ^ s.id.getMostSignificantBits()
                ^ ((day / Math.max(1, Balance.EXPEDITION_REFRESH_DAYS) + 1L) * 0x9E3779B97F4A7C15L)
                ^ (s.expeditionDestSeed * 6364136223846793005L + 1442695040888963407L);
        List<String> picked = Destinations.pickBoard(baseSeed, s.tier().index(), s.expeditionDestinations);
        s.expeditionDestinations.clear();
        s.expeditionDestinations.addAll(picked);
        s.expeditionDestSeed = baseSeed;
        s.expeditionDestDay = day;
        SettlementService.manager(level).setDirty();
    }

    public static void openTable(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        if (!(level.getBlockState(pos).getBlock() instanceof ExpeditionTableBlock)) return;
        if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 12 * 12) return;
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) {
            SettlementService.say(player, "expedition_outside");
            return;
        }
        if (!SettlementService.canManage(player, s)) {
            SettlementService.say(player, "not_owner", s.ownerName);
            return;
        }
        ensureBoard(level, s);
        io.github.operagtx.hearthholm.quest.StoryChain.onTableSeen(level, s, pos);   // wave N6
        ServerPlayNetworking.send(player, new Payloads.OpenExpedition(buildBoardView(level, s, pos.immutable())));
    }

    public static Views.ExpeditionBoard buildBoardView(ServerLevel level, Settlement s, BlockPos tablePos) {
        ensureBoard(level, s);
        long now = level.getGameTime();
        long day = SettlementService.day(level);
        int tierIdx = s.tier().index();
        int refreshDaysLeft = Math.max(0, (int) (Balance.EXPEDITION_REFRESH_DAYS - Math.max(0L, day - s.expeditionDestDay)));

        List<Views.ExpeditionDest> dests = new ArrayList<>();
        for (String id : io.github.operagtx.hearthholm.quest.StoryChain.boardDestinations(s)) {   // wave N6: the ash scar joins the board during chapter III
            Destinations.Destination d = Destinations.byId(id);
            if (d == null) continue;
            dests.add(new Views.ExpeditionDest(d.id(), d.danger(), d.durationDays(),
                    d.recommendedPower(), d.minTier(), d.color(), tierIdx >= d.minTier()));
        }

        List<Views.ExpeditionCandidate> candidates = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (r.isAway()) continue;
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !isEligibleForExpedition(e)) continue;
            candidates.add(new Views.ExpeditionCandidate(
                    e.getUUID(), e.profile(), e.professionId(), e.effectiveLevel(e.professionId()),
                    ExpeditionResolver.equipAndStatBonus(e),
                    Math.round(e.getHealth()), Math.round(e.getMaxHealth())));
        }

        List<Views.ActiveExpedition> active = new ArrayList<>();
        for (Expedition exp : s.expeditions) {
            if (exp.state() == Expedition.STATE_DONE) continue;
            List<String> names = new ArrayList<>(exp.members().size());
            for (Expedition.StoredMember m : exp.members()) names.add(m.name());
            long rem = Math.max(0L, exp.returnTick() - now);
            long tot = Math.max(1L, exp.returnTick() - exp.departTick());
            active.add(new Views.ActiveExpedition(exp.id(), exp.destination(), exp.state(), rem, tot, names));
        }

        return new Views.ExpeditionBoard(tablePos, s.displayName(), tierIdx, Balance.EXPEDITION_MAX_ACTIVE,
                refreshDaysLeft, dests, candidates, active, List.copyOf(s.expeditionHistory));
    }

    public static boolean isEligibleForExpedition(SettlerEntity e) {
        if (!e.isAlive() || e.isRemoved() || e.isLeaving() || !e.hasArrived()) return false;
        if (e.isChild() || e.isRetired() || e.inParty() || e.isSleeping()) return false;
        ResidentRecord r = e.record();
        return r != null && !r.isAway();
    }

    public static void handleDispatch(ServerPlayer player, Payloads.DispatchExpedition p) {
        ServerLevel level = player.level();
        BlockPos tablePos = p.tablePos();
        if (!(level.getBlockState(tablePos).getBlock() instanceof ExpeditionTableBlock)) return;
        if (player.distanceToSqr(Vec3.atCenterOf(tablePos)) > 12 * 12) return;

        Settlement s = SettlementService.manager(level).at(level.dimension(), tablePos);
        if (s == null || !SettlementService.canManage(player, s)) {
            if (s != null) SettlementService.say(player, "not_owner", s.ownerName);
            return;
        }
        ensureBoard(level, s);

        Destinations.Destination dest = Destinations.byId(p.destination());
        if (dest == null || !(s.expeditionDestinations.contains(dest.id()) || io.github.operagtx.hearthholm.quest.StoryChain.offersDestination(s, dest.id())
                || io.github.operagtx.hearthholm.town.port.Harbor.offersDestination(s, dest.id()))) {   // wave T4: the sea destination while the harbour stands
            SettlementService.say(player, "expedition_invalid");
            return;
        }
        if (s.tier().index() < dest.minTier()) {
            SettlementService.say(player, "expedition_tier_low", dest.minTier() + 1);
            return;
        }

        if (s.alarm || s.raid.phase != io.github.operagtx.hearthholm.threat.RaidState.NONE) {
            SettlementService.say(player, "expedition_raid");
            return;
        }

        int activeCount = 0;
        for (Expedition e : s.expeditions) if (e.state() != Expedition.STATE_DONE) activeCount++;
        if (activeCount >= Balance.EXPEDITION_MAX_ACTIVE) {
            SettlementService.say(player, "expedition_max_active", Balance.EXPEDITION_MAX_ACTIVE);
            return;
        }

        List<UUID> uniqueIds = new ArrayList<>();
        for (UUID id : p.memberIds()) {
            if (id != null && !uniqueIds.contains(id)) uniqueIds.add(id);
        }
        if (uniqueIds.isEmpty() || uniqueIds.size() > Balance.EXPEDITION_MAX_PARTY) {
            SettlementService.say(player, "expedition_bad_party");
            return;
        }

        List<SettlerEntity> party = new ArrayList<>(uniqueIds.size());
        for (UUID id : uniqueIds) {
            if (!(level.getEntity(id) instanceof SettlerEntity e)
                    || !s.id.equals(e.settlementId())
                    || !isEligibleForExpedition(e)) {
                SettlementService.say(player, "expedition_member_busy");
                return;
            }
            party.add(e);
        }

        dispatch(level, s, dest, party, tablePos);
        ServerPlayNetworking.send(player, new Payloads.OpenExpedition(buildBoardView(level, s, tablePos.immutable())));
    }

    /** Wave S4: dispatches a pre-validated expedition party (shared between player UI and town council). */
    public static Expedition dispatch(ServerLevel level, Settlement s, Destinations.Destination dest,
                                      List<SettlerEntity> party, BlockPos tablePos) {
        long now = level.getGameTime();
        long returnTick = now + dest.durationTicks();
        UUID expId = UUID.randomUUID();
        long seed = level.getServer().overworld().getSeed()
                ^ s.id.getMostSignificantBits()
                ^ (long) dest.id().hashCode() * 31L
                ^ now
                ^ expId.getMostSignificantBits();

        List<Expedition.StoredMember> members = new ArrayList<>(party.size());
        int rationPct = io.github.operagtx.hearthholm.town.Provisions.expeditionRation(level, s, party.size(), dest.durationTicks());   // wave W5
        for (SettlerEntity e : party) {
            ResidentRecord rec = s.resident(e.getUUID());
            if (rec == null) continue;
            rec.expeditionId = expId;
            rec.awayUntil = returnTick;
            e.setStatus("expedition_gathering");
            e.syncRecord();
            int power = ExpeditionResolver.memberPower(e, dest) * rationPct / 100;
            members.add(new Expedition.StoredMember(
                    e.getUUID(), new CompoundTag(), e.profile().name().getString(),
                    e.professionId(), e.effectiveLevel(e.professionId()), power, false));
            e.getNavigation().moveTo(tablePos.getX() + 0.5, tablePos.getY(), tablePos.getZ() + 0.5, 1.0);
        }

        Expedition exp = new Expedition(expId, dest.id(), now, returnTick, seed, members,
                Expedition.STATE_GATHERING, tablePos.immutable());
        s.expeditions.add(exp);
        int idx = s.expeditions.size() - 1;
        packReadyMembers(level, s, idx, false);
        SettlementService.manager(level).setDirty();
        return exp;
    }

    public static void tickSettlement(ServerLevel level, Settlement s) {
        ensureBoard(level, s);
        if (s.expeditions.isEmpty()) return;

        long now = level.getGameTime();
        boolean dirty = false;
        for (int i = s.expeditions.size() - 1; i >= 0; i--) {
            Expedition exp = s.expeditions.get(i);
            if (exp.state() == Expedition.STATE_GATHERING) {
                boolean force = now - exp.departTick() >= GATHER_TIMEOUT_TICKS;
                if (packReadyMembers(level, s, i, force)) dirty = true;
            }
        }
        for (Expedition exp : List.copyOf(s.expeditions)) {
            if (exp.state() == Expedition.STATE_AWAY && now >= exp.returnTick()) {
                // the party comes home only to a loaded table: otherwise keep the expedition and retry next second
                if (!level.isLoaded(validTableOrCenter(level, s, exp.tablePos()))) continue;
                completeExpedition(level, s, exp);
                dirty = true;
            }
        }
        if (dirty) SettlementService.manager(level).setDirty();
    }

    private static boolean packReadyMembers(ServerLevel level, Settlement s, int expIndex, boolean forceTimeout) {
        Expedition exp = s.expeditions.get(expIndex);
        BlockPos anchor = validTableOrCenter(level, s, exp.tablePos());
        boolean changed = false;
        List<Expedition.StoredMember> updated = new ArrayList<>(exp.members().size());
        boolean allPacked = true;

        for (Expedition.StoredMember m : exp.members()) {
            if (m.packed()) {
                updated.add(m);
                continue;
            }
            if (!(level.getEntity(m.uuid()) instanceof SettlerEntity e) || !e.isAlive() || e.isRemoved()) {
                ResidentRecord rr = s.resident(m.uuid());
                if (rr != null && exp.id().equals(rr.expeditionId)) {
                    rr.expeditionId = null;
                    rr.awayUntil = 0L;
                }
                changed = true;
                continue;
            }
            double distSqr = e.blockPosition().distSqr(anchor);
            if (forceTimeout || distSqr <= 30.25) {
                CompoundTag tag = snapshotAndDiscard(level, s, e, exp);
                updated.add(m.withEntityData(tag));
                changed = true;
            } else {
                if (e.getNavigation().isDone()) {
                    e.getNavigation().moveTo(anchor.getX() + 0.5, anchor.getY(), anchor.getZ() + 0.5, 1.0);
                }
                updated.add(m);
                allPacked = false;
            }
        }

        if (updated.isEmpty()) {
            s.expeditions.remove(expIndex);
            return true;
        }
        if (allPacked) {
            s.expeditions.set(expIndex, exp.withState(Expedition.STATE_AWAY, List.copyOf(updated)));
            Destinations.Destination dest = Destinations.byId(exp.destination());
            Component title = dest != null ? dest.title() : Component.literal(exp.destination());
            level.playSound(null, anchor, ModSounds.WAR_HORN, SoundSource.NEUTRAL, 1.0f, 1.15f);
            SettlementService.notify(level, s, Component.translatable(
                    "message.hearthholm.expedition_departed", title, updated.size()).withStyle(ChatFormatting.AQUA));
            return true;
        }
        if (changed) {
            s.expeditions.set(expIndex, exp.withState(Expedition.STATE_GATHERING, List.copyOf(updated)));
        }
        return changed;
    }

    private static CompoundTag snapshotAndDiscard(ServerLevel level, Settlement s, SettlerEntity e, Expedition exp) {
        if (e.isSleeping()) e.stopSleeping();
        if (e.isPassenger()) e.stopRiding();
        io.github.operagtx.hearthholm.combat.Cavalry.releaseTetheredHorse(level, e, false);
        e.endMemorialVisit();
        if (e.inParty()) {
            e.leaveParty();
            PartyRoster.get(level.getServer()).remove(e.getUUID());
        }
        e.setTarget(null);
        e.setLastHurtByMob(null);
        e.getNavigation().stop();
        e.brain().onProfessionChanged();

        ResidentRecord rr = s.resident(e.getUUID());
        if (rr != null) {
            rr.expeditionId = exp.id();
            rr.awayUntil = exp.returnTick();
        }
        e.setStatus("expedition_away_short");
        e.syncRecord();

        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        e.saveWithoutId(out);
        CompoundTag tag = out.buildResult();

        level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 0.6, e.getZ(), 8, 0.25, 0.35, 0.25, 0.02);
        e.discard();
        return tag;
    }

    public static void completeExpedition(ServerLevel level, Settlement s, Expedition exp) {
        Destinations.Destination dest = Destinations.byId(exp.destination());
        if (dest == null) dest = Destinations.ABANDONED_MINE;
        try {
            finishExpedition(level, s, exp, dest);
        } finally {
            // removed only AFTER the members were processed: an exception must not lose the party, and must not repeat every second
            s.expeditions.removeIf(e -> e.id().equals(exp.id()));
            SettlementService.manager(level).setDirty();
        }
    }

    private static void finishExpedition(ServerLevel level, Settlement s, Expedition exp, Destinations.Destination dest) {
        ExpeditionResolver.Resolution res = ExpeditionResolver.resolve(level, s, exp, dest);
        BlockPos anchor = validTableOrCenter(level, s, exp.tablePos());

        if (res.unlockedBlueprintId() != null) {
            s.civic.unlocked.add(res.unlockedBlueprintId());
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.expedition_blueprint",
                    Component.translatable("blueprint.hearthholm." + res.unlockedBlueprintId())).withStyle(ChatFormatting.GOLD));
        }

        List<SettlerEntity> survivors = new ArrayList<>();
        List<String> memberNames = new ArrayList<>(exp.members().size());
        UUID fallenId = res.fallenId();
        String fallenName = res.fallenName() != null ? res.fallenName() : "";

        for (Expedition.StoredMember m : exp.members()) {
            memberNames.add(m.name());
            if (fallenId != null && fallenId.equals(m.uuid())) {
                try {
                    handleExpeditionDeath(level, s, m, dest);
                } catch (RuntimeException ex) {
                    Hearthholm.LOG.warn("Expedition {}: bereavement of {} failed: {}", exp.id(), m.uuid(), ex.toString());
                }
                continue;
            }
            SettlerEntity e = null;
            try {
                e = restoreMember(level, s, m, anchor);
            } catch (RuntimeException ex) {
                Hearthholm.LOG.warn("Expedition {}: restoring {} failed: {}", exp.id(), m.uuid(), ex.toString());
                ResidentRecord rr = s.resident(m.uuid());
                if (rr != null) {
                    rr.expeditionId = null;
                    rr.awayUntil = 0L;
                }
            }
            if (e != null) {
                int hpPct = res.finalHpPercent().getOrDefault(m.uuid(), 75);
                float targetHp = Math.max(1f, e.getMaxHealth() * (hpPct / 100f));
                e.setHealth(Math.min(e.getMaxHealth(), targetHp));
                e.grantExpeditionXp(res.xpEach());
                e.addThought(res.success() ? "expedition_victory" : "expedition_fail",
                        res.success() ? Balance.MOOD_EXPEDITION_VICTORY : Balance.MOOD_EXPEDITION_FAIL,
                        48000L);
                e.setStatus("idle");
                e.syncRecord();
                survivors.add(e);
            }
        }

        // Put expedition loot into returning survivors' pockets first; overflow goes to nearby chest / warehouse.
        List<ItemStack> overflow = new ArrayList<>();
        if (!survivors.isEmpty()) {
            int robin = 0;
            for (ItemStack st : res.loot()) {
                ItemStack rem = st.copy();
                for (int attempt = 0; attempt < survivors.size() && !rem.isEmpty(); attempt++) {
                    SettlerEntity holder = survivors.get((robin + attempt) % survivors.size());
                    rem = holder.inventory().addItem(rem);
                }
                robin = (robin + 1) % survivors.size();
                if (!rem.isEmpty()) overflow.add(rem);
            }
        } else {
            for (ItemStack st : res.loot()) overflow.add(st.copy());
        }
        depositOverflow(level, s, anchor, overflow);

        List<ItemStack> lootSummary = compactSummary(res.loot());
        Expedition.HistoryEntry hist = new Expedition.HistoryEntry(
                exp.id(), dest.id(), exp.departTick(), Math.max(exp.returnTick(), level.getGameTime()),
                res.success(), List.copyOf(memberNames), res.events(), lootSummary, res.xpEach(), fallenName);
        s.expeditionHistory.add(0, hist);
        while (s.expeditionHistory.size() > Balance.EXPEDITION_HISTORY_LIMIT) {
            s.expeditionHistory.removeLast();
        }
        io.github.operagtx.hearthholm.quest.StoryChain.onExpeditionReturned(level, s, exp, survivors.size());   // wave N6

        Component chronText = Component.translatable(
                res.success() ? "chronicle.hearthholm.expedition_won" : "chronicle.hearthholm.expedition_lost",
                dest.title(), survivors.size(), lootItemCount(res.loot()));
        String leaderName = memberNames.isEmpty() ? s.ownerName : memberNames.getFirst();
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_EXPEDITION, chronText, fallenId,
                leaderName, dest.title().getString());

        if (res.success()) {
            s.addRenown(6 + dest.danger() * 3);
            Fx.sparks(level, anchor.getX() + 0.5, anchor.getY() + 1.1, anchor.getZ() + 0.5, 14, 0.35);
        }
        level.playSound(null, anchor, ModSounds.WAR_HORN, SoundSource.NEUTRAL, 1.1f, res.success() ? 1.0f : 0.78f);
        SettlementService.notify(level, s, Component.translatable(
                res.success() ? "message.hearthholm.expedition_returned_ok" : "message.hearthholm.expedition_returned_fail",
                dest.title(), survivors.size()).withStyle(res.success() ? ChatFormatting.GREEN : ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
    }

    private static void handleExpeditionDeath(ServerLevel level, Settlement s, Expedition.StoredMember m,
                                              Destinations.Destination dest) {
        ResidentRecord deadRec = s.resident(m.uuid());
        SettlerProfile profile = deadRec != null ? deadRec.profile : SettlerProfile.DEFAULT;
        Identifier prof = deadRec != null ? deadRec.profession : m.profession();
        int lvl = deadRec != null ? deadRec.level : m.level();
        var fam = deadRec != null ? deadRec.family : io.github.operagtx.hearthholm.social.FamilyData.EMPTY;

        s.removeResident(m.uuid());
        Memorials.recordExpeditionDeath(level, s, m.uuid(), profile, prof, lvl, dest.title());
        Families.onResidentDied(level, s, m.uuid(), fam);
        SettlementService.notify(level, s, Component.translatable(
                "message.hearthholm.expedition_fallen", profile.listName(), dest.title()).withStyle(ChatFormatting.RED));
    }

    private static @Nullable SettlerEntity restoreMember(ServerLevel level, Settlement s,
                                                         Expedition.StoredMember m, BlockPos anchor) {
        ResidentRecord rr = s.resident(m.uuid());
        if (rr != null) {
            rr.expeditionId = null;
            rr.awayUntil = 0L;
        }
        BlockPos spot = safeSpawnSpot(level, anchor);
        SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.LOAD);
        if (e == null) return null;

        boolean restored = false;
        if (!m.entityData().isEmpty()) {
            try {
                ValueInput in = TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), m.entityData());
                e.load(in);
                restored = true;
            } catch (RuntimeException ex) {
                // stale / incompatible NBT: forget the half-loaded entity and fall back to a fresh settler of the same profile
                Hearthholm.LOG.warn("Expedition member {}: stored NBT could not be loaded ({}), creating a fresh settler", m.uuid(), ex.toString());
            }
        }
        if (!restored) {
            if (rr == null) return null;
            e = ModEntities.SETTLER.create(level, EntitySpawnReason.LOAD);
            if (e == null) return null;
            e.setup(rr.profile, s.id);
            e.setFamily(rr.family);   // a fresh body, but the same family ties as the record
        }
        e.setUUID(m.uuid());
        Families.applyPending(level, e);   // partner died while this member was away: the stale NBT must not bring the dead spouse back
        e.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, level.getRandom().nextFloat() * 360f, 0f);
        e.setDeltaMovement(Vec3.ZERO);
        e.setTarget(null);
        e.setLastHurtByMob(null);
        e.markArrived();
        e.stopSleeping();
        level.addFreshEntity(e);
        level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 0.6, e.getZ(), 6, 0.2, 0.3, 0.2, 0.02);
        return e;
    }

    /** Restores any packed expedition members if the settlement itself is deleted before their return. */
    public static void cancelAllForSettlement(MinecraftServer server, Settlement s) {
        if (s.expeditions.isEmpty()) return;
        ServerLevel level = server.getLevel(s.dimension);
        if (level == null) return;
        for (Expedition exp : List.copyOf(s.expeditions)) {
            BlockPos anchor = validTableOrCenter(level, s, exp.tablePos());
            for (Expedition.StoredMember m : exp.members()) {
                ResidentRecord rr = s.resident(m.uuid());
                if (rr != null) {
                    rr.expeditionId = null;
                    rr.awayUntil = 0L;
                }
                if (level.getEntity(m.uuid()) == null && m.packed()) {
                    level.getChunkAt(anchor);   // settlement removal: load the table chunk instead of spawning into the void
                    try {
                        restoreMember(level, s, m, anchor);
                    } catch (RuntimeException ex) {
                        Hearthholm.LOG.warn("Expedition member {}: cancel restore failed: {}", m.uuid(), ex.toString());
                    }
                }
            }
        }
        s.expeditions.clear();
    }

    private static void depositOverflow(ServerLevel level, Settlement s, BlockPos anchor, List<ItemStack> overflow) {
        if (overflow.isEmpty()) return;
        List<Container> nearby = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-4, -1, -4), anchor.offset(4, 2, 4))) {
            if (!level.isLoaded(p) || io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(s, p)) continue;
            BlockEntity be = level.getBlockEntity(p);
            if (be instanceof Container c) nearby.add(c);
        }
        List<Container> warehouse = Storage.resolve(level, s.storagePositions());
        for (ItemStack st : overflow) {
            ItemStack rem = Storage.insert(nearby, st);
            if (!rem.isEmpty()) rem = Storage.insert(warehouse, rem);
            if (!rem.isEmpty()) {
                BlockPos dropPos = safeSpawnSpot(level, anchor);
                net.minecraft.world.entity.item.ItemEntity it = new net.minecraft.world.entity.item.ItemEntity(
                        level, dropPos.getX() + 0.5, dropPos.getY() + 0.3, dropPos.getZ() + 0.5, rem);
                level.addFreshEntity(it);
            }
        }
    }

    private static BlockPos validTableOrCenter(ServerLevel level, Settlement s, @Nullable BlockPos tablePos) {
        if (tablePos != null && !tablePos.equals(BlockPos.ZERO) && level.isLoaded(tablePos)
                && level.getBlockState(tablePos).getBlock() instanceof ExpeditionTableBlock) {
            return tablePos;
        }
        return s.center;
    }

    private static BlockPos safeSpawnSpot(ServerLevel level, BlockPos anchor) {
        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int dy = -1; dy <= 2; dy++) {
                        BlockPos p = anchor.offset(dx, dy, dz);
                        if (!level.isLoaded(p)) continue;
                        if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) continue;
                        if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
                        BlockPos below = p.below();
                        if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return p.immutable();
                    }
                }
            }
        }
        return anchor.above();
    }

    private static List<ItemStack> compactSummary(List<ItemStack> loot) {
        int lim = Math.min(8, loot.size());
        return List.copyOf(loot.subList(0, lim));
    }

    private static int lootItemCount(List<ItemStack> loot) {
        int n = 0;
        for (ItemStack st : loot) n += st.getCount();
        return n;
    }

    /** Formats remaining expedition time ("1d 6h" / "6h") for Town Hall & Expedition UI. */
    public static Component formatEta(long ticksLeft) {
        long clamped = Math.max(0L, ticksLeft);
        long totalHours = Math.max(1L, (clamped + 999L) / 1000L);
        long days = totalHours / 24L;
        long hours = totalHours % 24L;
        if (days > 0) return Component.translatable("gui.hearthholm.expedition.eta_dh", days, hours);
        return Component.translatable("gui.hearthholm.expedition.eta_h", Math.max(1L, hours));
    }

    public static Component awayStatus(ServerLevel level, Settlement s, ResidentRecord r) {
        String destId = null;
        for (Expedition e : s.expeditions) {
            if (e.id().equals(r.expeditionId)) {
                destId = e.destination();
                break;
            }
        }
        Destinations.Destination d = destId == null ? null : Destinations.byId(destId);
        Component destTitle = d != null ? d.title() : Component.translatable("gui.hearthholm.expedition.title");
        return Component.translatable("status.hearthholm.expedition_away", destTitle,
                formatEta(r.awayUntil - level.getGameTime()));
    }
}
