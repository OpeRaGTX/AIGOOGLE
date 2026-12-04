package io.github.operagtx.hearthholm.town.diplomacy;

import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.combat.NamedMobs;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.party.PartyRoster;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.council.CouncilDefense;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState.*;
import io.github.operagtx.hearthholm.world.village.ForeignVillageActivity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave V1: allied player-to-player raid aid. Sends real guards/knights off-map (N7.5 {@code awayUntil})
 * while spawning named temporary copies at the attacked town. Nobody dies permanently and trophies/XP
 * survive unload, reload, full storage, and broken unions.
 */
public final class Aid {
    public static final String TAG_AID_PREFIX = "hh_v1_aid:";
    private static final double GATE_POST_SQ = 20.25; // 4.5 blocks of a palisade gate = stationed at gate

    private Aid() {}

    public static boolean isHelper(SettlerEntity e) {
        return tagValue(e) != null;
    }

    public static @Nullable UUID fromTownOf(SettlerEntity e) {
        return parsePart(tagValue(e), 0);
    }

    public static @Nullable UUID toTownOf(SettlerEntity e) {
        return parsePart(tagValue(e), 1);
    }

    public static @Nullable UUID residentIdOf(SettlerEntity e) {
        return parsePart(tagValue(e), 2);
    }

    public static @Nullable Component customDisplayName(SettlerEntity e) {
        String raw = tagValue(e);
        if (raw == null || !(e.level() instanceof ServerLevel sl)) return null;
        UUID from = parsePart(raw, 0);
        Settlement ally = from == null ? null : SettlementManager.get(sl.getServer()).byId(from);
        if (ally == null) return null;
        return Component.translatable("entity.hearthholm.aid_helper_name", e.profile().listName(), ally.displayName());
    }

    /** Called by {@code Threats.startWarning} (and {@code startRaid} when warning skipped). */
    public static void onRaidWarning(ServerLevel bLevel, Settlement b) {
        MinecraftServer server = bLevel.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        long day = SettlementService.day(bLevel);
        long raidStamp = b.raid.phaseEnd > 0 ? b.raid.phaseEnd : bLevel.getGameTime();
        String raidKey = b.id + ":" + raidStamp;
        if (!state.aidWarned.add(raidKey)) return;
        state.setDirty();

        for (Pact p : List.copyOf(state.pacts)) {
            if (p.level() < Diplomacy.UNION || !p.involves(b.id)) continue;
            Settlement a = mgr.byId(p.other(b.id));
            if (a == null || a.owner.equals(b.owner) || !a.dimension.equals(b.dimension)) continue;

            boolean autoAid = (p.flagsOf(a.id) & Diplomacy.AUTO_AID) != 0;
            ServerLevel aLevel = server.getLevel(a.dimension);
            if (autoAid && aLevel != null && aLevel.isLoaded(a.center) && a.raid.phase == RaidState.NONE) {
                if (sendAid(null, aLevel, a, b)) continue;
            }

            SettlementService.notify(aLevel != null ? aLevel : bLevel, a,
                    Component.translatable("message.hearthholm.aid_alert", b.displayName()).withStyle(ChatFormatting.GOLD));
            boolean exists = state.proposals.stream().anyMatch(pr ->
                    Diplomacy.KIND_AID.equals(pr.kind()) && pr.from().equals(b.id) && pr.to().equals(a.id));
            if (!exists) {
                state.proposals.add(new Proposal(UUID.randomUUID(), b.id, a.id, Diplomacy.KIND_AID, 0,
                        String.valueOf(raidStamp), day, 0, 0, false, false, null, null));
                state.setDirty();
            }
        }
    }

    /** Sends up to {@link Balance#V1_AID_FIGHTERS} available guards/knights from town {@code a} to defend town {@code b}. */
    public static boolean sendAid(@Nullable ServerPlayer player, ServerLevel aLevel, Settlement a, Settlement b) {
        MinecraftServer server = aLevel.getServer();
        if (a.id.equals(b.id) || a.owner.equals(b.owner) || !a.dimension.equals(b.dimension)) return false;
        if (Diplomacy.level(server, a.id, b.id) < Diplomacy.UNION) return false;
        if (b.raid.phase != RaidState.WARNING && b.raid.phase != RaidState.ACTIVE) return false;
        if (a.raid.phase != RaidState.NONE) {
            if (player != null) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.aid_busy").withStyle(ChatFormatting.RED));
            }
            return false;
        }
        if (!aLevel.isLoaded(a.center)) return false;

        ServerLevel bLevel = server.getLevel(b.dimension);
        if (bLevel == null || !bLevel.isLoaded(b.center)) return false;

        DiplomacyState state = DiplomacyState.get(server);
        for (AidRecord rec : state.aids) {
            if (!rec.raidEnded() && rec.fromTown().equals(a.id) && rec.toTown().equals(b.id)) {
                return false;   // one aid contingent per ally per raid
            }
        }

        List<SettlerEntity> candidates = new ArrayList<>();
        for (ResidentRecord rr : a.residents) {
            if (rr.isAway() || CouncilDefense.isMilitia(a, rr.uuid)) continue;
            if (!(aLevel.getEntity(rr.uuid) instanceof SettlerEntity se) || !se.isAlive()) continue;
            if (se.isChild() || se.isRetired() || se.isLeaving() || !se.hasArrived()) continue;
            String profPath = se.professionId().getPath();
            if (!"guard".equals(profPath) && !"knight".equals(profPath)) continue;
            if (se.getHealth() < se.getMaxHealth() * 0.8f) continue;
            if (atGatePost(a, se)) continue;
            candidates.add(se);
        }
        if (candidates.isEmpty()) {
            if (player != null) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.aid_none").withStyle(ChatFormatting.YELLOW));
            }
            return false;
        }

        candidates.sort(Comparator.comparingInt((SettlerEntity se) -> se.isKnight() ? 0 : 1)
                .thenComparingInt(se -> -se.effectiveLevel(se.professionId())));
        int take = Math.min(Balance.V1_AID_FIGHTERS, candidates.size());
        long now = aLevel.getGameTime();
        long placeholderUntil = now + (Balance.V1_AID_RETURN_DAYS + 2) * 24000L;

        List<AidFighter> packed = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            SettlerEntity real = candidates.get(i);
            CompoundTag nbt = packGuardOffMap(aLevel, a, real, b, placeholderUntil);
            SettlerEntity helper = spawnHelperInB(bLevel, a, b, real, nbt);
            if (helper != null) {
                packed.add(new AidFighter(real.getUUID(), helper.getUUID(), nbt, false));
            }
        }
        if (packed.isEmpty()) return false;

        long stamp = b.raid.phaseEnd;
        state.aids.add(new AidRecord(UUID.randomUUID(), a.id, b.id, stamp, packed, false, false, List.of(), placeholderUntil));
        state.proposals.removeIf(pr -> Diplomacy.KIND_AID.equals(pr.kind()) && pr.from().equals(b.id) && pr.to().equals(a.id));
        state.setDirty();
        SettlementManager.get(server).setDirty();

        SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.aid_sent",
                packed.size(), b.displayName()).withStyle(ChatFormatting.AQUA));
        SettlementService.notify(bLevel, b, Component.translatable("message.hearthholm.aid_arrived",
                packed.size(), a.displayName()).withStyle(ChatFormatting.GOLD));
        return true;
    }

    private static boolean atGatePost(Settlement a, SettlerEntity se) {
        for (BlockPos gate : a.gates) {
            if (se.blockPosition().distSqr(gate) <= GATE_POST_SQ) return true;
        }
        return false;
    }

    private static CompoundTag packGuardOffMap(ServerLevel aLevel, Settlement a, SettlerEntity e,
                                               Settlement b, long awayUntil) {
        if (e.isSleeping()) e.stopSleeping();
        if (e.isPassenger()) e.stopRiding();
        Cavalry.releaseTetheredHorse(aLevel, e, false);
        e.endMemorialVisit();
        if (e.inParty()) {
            e.leaveParty();
            PartyRoster.get(aLevel.getServer()).remove(e.getUUID());
        }
        e.setTarget(null);
        e.setLastHurtByMob(null);
        e.getNavigation().stop();
        e.brain().onProfessionChanged();

        ResidentRecord rr = a.resident(e.getUUID());
        if (rr != null) {
            rr.awayUntil = awayUntil;
        }
        e.setStatus(Component.translatable("message.hearthholm.aid_sent", 1, b.displayName()));
        e.syncRecord();

        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, aLevel.registryAccess());
        e.saveWithoutId(out);
        CompoundTag tag = out.buildResult();

        aLevel.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 0.6, e.getZ(), 6, 0.2, 0.3, 0.2, 0.02);
        e.discard();
        return tag;
    }

    private static @Nullable SettlerEntity spawnHelperInB(ServerLevel bLevel, Settlement a, Settlement b,
                                                          SettlerEntity real, CompoundTag nbt) {
        SettlerEntity h = ModEntities.SETTLER.create(bLevel, EntitySpawnReason.EVENT);
        if (h == null) return null;
        try {
            h.load(TagValueInput.create(ProblemReporter.DISCARDING, bLevel.registryAccess(), nbt));
        } catch (RuntimeException ignored) {
            h.setup(real.profile(), null);
        }
        UUID newId = UUID.randomUUID();
        h.setUUID(newId);
        h.addTag(TAG_AID_PREFIX + a.id + ":" + b.id + ":" + real.getUUID());
        h.transferSettlement(null);
        h.setPersistenceRequired();
        h.markArrived();
        h.setCosmeticProfession(real.professionId());
        h.setHealth(h.getMaxHealth());

        BlockPos spot = SettlementService.arrivalSpot(bLevel, b);
        RandomSource rnd = bLevel.getRandom();
        BlockPos offset = spot.offset(rnd.nextInt(5) - 2, 0, rnd.nextInt(5) - 2);
        h.snapTo(offset.getX() + 0.5, offset.getY(), offset.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack eq = real.getItemBySlot(slot);
            if (!eq.isEmpty()) h.setItemSlot(slot, eq.copy());
        }
        Component helperName = Component.translatable("entity.hearthholm.aid_helper_name", real.profile().listName(), a.displayName());
        h.setCustomName(helperName);
        h.setCustomNameVisible(true);
        bLevel.addFreshEntity(h);
        return h;
    }

    public static void onHelperDied(ServerLevel level, SettlerEntity helper) {
        for (EquipmentSlot slot : EquipmentSlot.values()) helper.setItemSlot(slot, ItemStack.EMPTY);
        helper.inventory().clearContent();
        UUID aidResId = residentIdOf(helper);
        UUID fromTown = fromTownOf(helper);
        UUID toTown = toTownOf(helper);
        if (aidResId == null || fromTown == null || toTown == null) return;

        DiplomacyState state = DiplomacyState.get(level.getServer());
        for (AidRecord rec : state.aids) {
            if (!rec.fromTown().equals(fromTown) || !rec.toTown().equals(toTown)) continue;
            for (int i = 0; i < rec.fighters().size(); i++) {
                AidFighter f = rec.fighters().get(i);
                if (f.helperId().equals(helper.getUUID()) || f.residentId().equals(aidResId)) {
                    rec.fighters().set(i, f.asWounded());
                    state.setDirty();
                    return;
                }
            }
        }
    }

    public static void onRaidEnd(ServerLevel bLevel, Settlement b, boolean won, int rewardMarks) {
        MinecraftServer server = bLevel.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        long now = bLevel.getGameTime();
        long day = SettlementService.day(bLevel);

        state.proposals.removeIf(pr -> Diplomacy.KIND_AID.equals(pr.kind()) && pr.from().equals(b.id));
        long retTick = now + Math.max(1, Balance.V1_AID_RETURN_DAYS) * 24000L;

        for (int i = 0; i < state.aids.size(); i++) {
            AidRecord rec = state.aids.get(i);
            if (rec.raidEnded() || !rec.toTown().equals(b.id)) continue;

            List<ItemStack> trophies = new ArrayList<>();
            if (won) {
                int shareMarks = Math.max(1, rewardMarks * Balance.V1_AID_TROPHY_PCT / 100);
                while (shareMarks > 0) {
                    int batch = Math.min(64, shareMarks);
                    trophies.add(new ItemStack(ModItems.HEARTH_MARK, batch));
                    shareMarks -= batch;
                }
            }
            AidRecord finished = rec.withRaidEnded(won, trophies, retTick);
            state.aids.set(i, finished);

            Settlement a = mgr.byId(rec.fromTown());
            if (a != null) {
                for (AidFighter f : finished.fighters()) {
                    ResidentRecord rr = a.resident(f.residentId());
                    if (rr != null && rr.expeditionId == null) {
                        rr.awayUntil = retTick;
                    }
                }
                if (won) {
                    Diplomacy.addPoints(server, a.id, b.id, Balance.V1_POINTS_AID, null, day);
                    ServerLevel aLevel = server.getLevel(a.dimension);
                    if (aLevel != null) {
                        Memorials.recordEvent(aLevel, a, ChronicleEntry.KIND_AID,
                                Component.translatable("chronicle.hearthholm.aid_given", b.displayName()), null);
                    }
                    Memorials.recordEvent(bLevel, b, ChronicleEntry.KIND_AID,
                            Component.translatable("chronicle.hearthholm.aid", a.displayName(), finished.fighters().size()), null);
                }
            }
            state.setDirty();
            mgr.setDirty();
        }
    }

    /** Once-per-second tick returning aid guards to their home town when {@code returnTick} is due. */
    public static void tickServer(MinecraftServer server) {
        DiplomacyState state = DiplomacyState.get(server);
        if (state.aids.isEmpty()) return;

        SettlementManager mgr = SettlementManager.get(server);
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        long now = overworld.getGameTime();

        for (int i = state.aids.size() - 1; i >= 0; i--) {
            AidRecord rec = state.aids.get(i);
            Settlement a = mgr.byId(rec.fromTown());
            Settlement b = mgr.byId(rec.toTown());

            if (!rec.raidEnded() && (b == null || b.raid.phase == RaidState.NONE)) {
                rec = rec.withRaidEnded(false, List.of(), now);
                state.aids.set(i, rec);
                state.setDirty();
            }
            if (!rec.raidEnded() || now < rec.returnTick()) continue;

            if (a == null) {
                state.aids.remove(i);
                state.setDirty();
                continue;
            }
            ServerLevel aLevel = server.getLevel(a.dimension);
            if (aLevel == null || !aLevel.isLoaded(a.center)) continue;

            restoreFightersAndTrophies(server, aLevel, a, b, rec);
            state.aids.remove(i);
            state.setDirty();
            mgr.setDirty();
        }
    }

    private static void restoreFightersAndTrophies(MinecraftServer server, ServerLevel aLevel,
                                                  Settlement a, @Nullable Settlement b, AidRecord rec) {
        BlockPos spot = SettlementService.arrivalSpot(aLevel, a);
        int returned = 0;

        for (AidFighter f : rec.fighters()) {
            ResidentRecord rr = a.resident(f.residentId());
            if (rr != null && rr.expeditionId == null) {
                rr.awayUntil = 0L;
            }
            if (aLevel.getEntity(f.residentId()) instanceof SettlerEntity already) {
                applyReturnState(already, rec.won(), f.wounded());
                returned++;
                continue;
            }
            SettlerEntity restored = ModEntities.SETTLER.create(aLevel, EntitySpawnReason.LOAD);
            if (restored == null) continue;
            if (!f.entityData().isEmpty()) {
                try {
                    restored.load(TagValueInput.create(ProblemReporter.DISCARDING, aLevel.registryAccess(), f.entityData()));
                } catch (RuntimeException ex) {
                    if (rr != null) restored.setup(rr.profile, a.id);
                }
            } else if (rr != null) {
                restored.setup(rr.profile, a.id);
            }
            restored.setUUID(f.residentId());
            restored.transferSettlement(a.id);
            restored.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, aLevel.getRandom().nextFloat() * 360f, 0f);
            restored.setDeltaMovement(Vec3.ZERO);
            restored.setTarget(null);
            restored.setLastHurtByMob(null);
            restored.stopSleeping();
            restored.markArrived();
            aLevel.addFreshEntity(restored);
            if (rr == null) {
                a.residents.add(new ResidentRecord(f.residentId(), restored.profile()));
            }
            applyReturnState(restored, rec.won(), f.wounded());
            returned++;
        }

        if (rec.won() && !rec.trophies().isEmpty()) {
            Treaty.deliverOrQueue(server, a, b, rec.trophies(), 0, "refund");
        }

        Component bName = b != null ? b.displayName() : Component.literal("?");
        SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.aid_back",
                returned, bName).withStyle(ChatFormatting.GOLD));
    }

    private static void applyReturnState(SettlerEntity se, boolean won, boolean wounded) {
        if (wounded) {
            se.setHealth(Math.max(2f, se.getMaxHealth() * 0.5f));
            se.addThought("aid_wounded", -3, 24000L);
        } else if (won) {
            se.grantExpeditionXp(Balance.V1_AID_XP);
        }
        se.setStatus("idle");
        se.syncRecord();
    }

    public static boolean isHelperDefending(SettlerEntity ally, LivingEntity target) {
        if (NamedMobs.isPeaceful(target) || !isHelper(ally) || !(target instanceof Enemy)) return false;
        UUID toId = toTownOf(ally);
        if (toId == null || !(ally.level() instanceof ServerLevel sl)) return false;
        Settlement b = SettlementManager.get(sl.getServer()).byId(toId);
        if (b == null || !b.dimension.equals(sl.dimension())) return false;
        double max = b.radius() + 36.0;
        return target.blockPosition().distSqr(b.center) <= max * max;
    }

    /** AI tick inside {@link ForeignVillageActivity}: guards defend during raid, then depart and discard cleanly. */
    public static boolean tickHelper(ServerLevel level, SettlerEntity s, ForeignVillageActivity act) {
        UUID toId = toTownOf(s);
        Settlement b = toId == null ? null : SettlementManager.get(level.getServer()).byId(toId);
        boolean activeRaid = b != null && b.dimension.equals(level.dimension())
                && (b.raid.phase == RaidState.WARNING || b.raid.phase == RaidState.ACTIVE);
        s.setStatus("village_ally");

        if (activeRaid && !act.isDeparted()) {
            if (s.getTarget() != null && s.getTarget().isAlive()) return true;
            if (act.currentWalk() != null) {
                if (act.currentWalk().tick(s) != Task.Status.RUNNING) act.setWalk(null);
                return true;
            }
            if (act.waitTicks() > 0) {
                act.setWaitTicks(act.waitTicks() - 1);
                return true;
            }
            act.setWaitTicks(45);
            BlockPos guardSpot = b.gates.isEmpty() ? b.center : b.gates.get(Math.abs(s.getId()) % b.gates.size());
            Vec3 t = Vec3.atBottomCenterOf(guardSpot).add(s.getRandom().nextInt(9) - 4, 0, s.getRandom().nextInt(9) - 4);
            act.setWalk(new MoveTo(t, 2.5, 0.55));
            return true;
        }

        if (!act.isDeparted()) {
            act.setDeparted(true);
            int idx = BubbleLines.pickIndex("village_ally_farewell", s.getRandom(), -1);
            if (idx >= 0) {
                Component line = BubbleLines.line("village_ally_farewell", idx, b != null ? b.displayName().getString() : "", "");
                if (line != null) s.showBubble(line, 100);
            }
            BlockPos exit = b != null ? SettlementService.arrivalSpot(level, b) : s.blockPosition().offset(20, 0, 20);
            act.setWalk(new MoveTo(Vec3.atBottomCenterOf(exit), 2.5, 0.55).noHop());
            act.setWaitTicks(160);
            return true;
        }

        if (act.currentWalk() != null && act.currentWalk().tick(s) == Task.Status.RUNNING && act.waitTicks() > 0) {
            act.setWaitTicks(act.waitTicks() - 1);
            return true;
        }
        s.discard();
        return false;
    }

    /** Discards leftover temporary aid helpers when chunks load after a raid has already ended. */
    public static void onEntityLoad(Entity entity, ServerLevel level) {
        if (!(entity instanceof SettlerEntity se) || !isHelper(se)) return;
        UUID toId = toTownOf(se);
        Settlement b = toId == null ? null : SettlementManager.get(level.getServer()).byId(toId);
        if (b == null || !b.dimension.equals(level.dimension())
                || (b.raid.phase != RaidState.WARNING && b.raid.phase != RaidState.ACTIVE)) {
            se.discard();
        }
    }

    private static @Nullable String tagValue(SettlerEntity e) {
        for (String t : e.entityTags()) {
            if (t.startsWith(TAG_AID_PREFIX)) return t.substring(TAG_AID_PREFIX.length());
        }
        return null;
    }

    private static @Nullable UUID parsePart(@Nullable String raw, int index) {
        if (raw == null) return null;
        String[] parts = raw.split(":");
        if (index >= parts.length) return null;
        try {
            return UUID.fromString(parts[index]);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
