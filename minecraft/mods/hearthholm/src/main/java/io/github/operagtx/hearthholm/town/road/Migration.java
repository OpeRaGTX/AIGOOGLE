package io.github.operagtx.hearthholm.town.road;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.council.CouncilDefense;
import io.github.operagtx.hearthholm.world.village.VillageData;
import io.github.operagtx.hearthholm.world.village.VillageExchange;
import io.github.operagtx.hearthholm.world.village.VillageKind;
import io.github.operagtx.hearthholm.world.village.VillageResidents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave T3: handles inter-town migration, inter-town weddings, and arrivals of village wedding newcomers.
 */
public final class Migration {
    /** Test-only hook: forces inter-town road wedding roll to succeed on the scheduled day. */
    public static boolean forceWeddingChance = false;

    private Migration() {}

    public static void reset() {
        forceWeddingChance = false;
    }

    public static void tryDaily(ServerLevel aLevel, Settlement a, Settlement b,
                                RoadLink link, long day, long now) {
        if (!link.hasFlag(RoadLink.MIGRATION) || a.raid.phase != RaidState.NONE) return;
        ServerLevel bLevel = aLevel.getServer().getLevel(b.dimension);

        // 1. Inter-town migration (when A has no free beds, B has free beds and open jobs; ally requires ACCEPT_MIGRANTS)
        boolean canMigrate = a.owner.equals(b.owner)
                || (io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.level(aLevel.getServer(), a.id, b.id)
                    >= io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.UNION
                    && io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.hasFlag(aLevel.getServer(), b.id, a.id,
                        io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.ACCEPT_MIGRANTS));
        if (canMigrate && day - link.lastMigrateDay() >= Balance.ROAD_MIGRATE_GAP_DAYS) {
            if (tryMigrateOne(aLevel, bLevel, a, b, link, day, now)) {
                return;
            }
        }

        // 2. Inter-town wedding (requires both sides loaded so live adults can be paired)
        if (day - link.lastWeddingDay() >= Balance.ROAD_WEDDING_GAP_DAYS && bLevel != null && bLevel.isLoaded(b.center)) {
            if (a.owner.equals(b.owner)
                    || io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.level(aLevel.getServer(), a.id, b.id)
                    >= io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.FRIENDS) {
                tryInterTownWedding(aLevel, bLevel, a, b, link, day, now);
            }
        }
    }

    private static boolean tryMigrateOne(ServerLevel aLevel, @Nullable ServerLevel bLevel,
                                         Settlement a, Settlement b, RoadLink link, long day, long now) {
        if (a.freeBeds() > 0 || b.freeBeds() <= 0 || b.residents.size() >= b.popCap()) return false;
        Map<Identifier, Integer> bOpen = bLevel != null && bLevel.isLoaded(b.center)
                ? Council.openings(bLevel, b)
                : Map.of();
        int bOpenCount = 0;
        for (int v : bOpen.values()) bOpenCount += v;
        if (bOpenCount <= 0) {
            Convoys.TownSnapshot snapB = Convoys.snapshot(aLevel, b);
            if (snapB.openJobs() <= 0) return false;
        }

        List<SettlerEntity> candidates = eligibleMigrants(aLevel, a);
        if (candidates.isEmpty()) return false;

        Map<Identifier, Integer> aOpen = Council.openings(aLevel, a);
        SettlerEntity chosen = null;
        SettlerEntity chosenSpouse = null;
        int bestScore = Integer.MIN_VALUE;

        for (SettlerEntity e : candidates) {
            FamilyData fam = e.family();
            if (!fam.children().isEmpty()) continue;   // never split families with children
            SettlerEntity spouse = null;
            if (fam.partner() != null) {
                if (b.freeBeds() < 2 || b.residents.size() + 2 > b.popCap()) continue;
                spouse = findEligibleEntity(aLevel, a, fam.partner());
                if (spouse == null || !spouse.family().children().isEmpty()) continue;
            }
            int score = scoreCandidate(e, a, aOpen, bOpen);
            if (score > bestScore) {
                bestScore = score;
                chosen = e;
                chosenSpouse = spouse;
            }
        }
        if (chosen == null) return false;

        dispatchMover(aLevel, a, b, chosen, chosenSpouse, null, day, now, false);
        RoadLink updatedA = a.roadTo(b.id);
        if (updatedA != null) a.replaceRoad(updatedA.withLastMigrateDay(day));
        SettlementManager.get(aLevel.getServer()).setDirty();
        return true;
    }

    private static int scoreCandidate(SettlerEntity e, Settlement a,
                                      Map<Identifier, Integer> aOpen, Map<Identifier, Integer> bOpen) {
        Profession p = e.profession();
        if (p == io.github.operagtx.hearthholm.core.Professions.UNEMPLOYED) return 100;
        boolean neededInB = bOpen.getOrDefault(p.id(), 0) > 0;
        // Prefer leaving A when A lacks a matching workplace or B specifically needs that trade
        boolean hasSlotInA = false;
        if (p.siteType() != null) {
            hasSlotInA = !a.sitesOf(p.siteType()).isEmpty();
        } else {
            hasSlotInA = aOpen.containsKey(p.id());
        }
        int score = 0;
        if (neededInB) score += 40;
        if (!hasSlotInA) score += 20;
        return score;
    }

    private static void tryInterTownWedding(ServerLevel aLevel, ServerLevel bLevel,
                                            Settlement a, Settlement b, RoadLink link, long day, long now) {
        if (!forceWeddingChance && aLevel.getRandom().nextInt(100) >= Balance.ROAD_WEDDING_CHANCE_PCT) return;

        List<SettlerEntity> singlesA = eligibleSingles(aLevel, a);
        List<SettlerEntity> singlesB = eligibleSingles(bLevel, b);
        if (singlesA.isEmpty() || singlesB.isEmpty()) return;

        SettlerEntity pickA = null, pickB = null;
        for (SettlerEntity ea : singlesA) {
            for (SettlerEntity eb : singlesB) {
                if (Families.isCloseRelative(ea.family(), eb.getUUID(), eb.family(), ea.getUUID())) continue;
                pickA = ea;
                pickB = eb;
                break;
            }
            if (pickA != null) break;
        }
        if (pickA == null || pickB == null) return;

        if (!a.owner.equals(b.owner)) {
            io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.proposeWedding(aLevel, a, b, pickA, pickB, day);
            RoadLink la = a.roadTo(b.id);
            RoadLink lb = b.roadTo(a.id);
            if (la != null) a.replaceRoad(la.withLastWeddingDay(day));
            if (lb != null) b.replaceRoad(lb.withLastWeddingDay(day));
            SettlementManager.get(aLevel.getServer()).setDirty();
            return;
        }

        executeInterTownWedding(aLevel, bLevel, a, b, pickA, pickB, day, now);
    }

    public static @Nullable SettlerEntity findSingleIfLoaded(ServerLevel level, Settlement s, @Nullable UUID id) {
        return id == null ? null : findSingleAdult(level, s, id);
    }

    public static boolean executeInterTownWedding(ServerLevel aLevel, ServerLevel bLevel, Settlement a, Settlement b,
                                                  SettlerEntity pickA, SettlerEntity pickB, long day, long now) {
        // Mover is from the town with fewer free beds (tie -> from A)
        boolean moveA = a.freeBeds() <= b.freeBeds();
        Settlement src = moveA ? a : b;
        Settlement dest = moveA ? b : a;
        ServerLevel srcLevel = moveA ? aLevel : bLevel;
        SettlerEntity mover = moveA ? pickA : pickB;
        SettlerEntity partner = moveA ? pickB : pickA;

        if (dest.residents.size() >= dest.popCap()) return false;

        dispatchMover(srcLevel, src, dest, mover, null, partner.getUUID(), day, now, true);
        RoadLink la = a.roadTo(b.id);
        RoadLink lb = b.roadTo(a.id);
        if (la != null) a.replaceRoad(la.withLastWeddingDay(day));
        if (lb != null) b.replaceRoad(lb.withLastWeddingDay(day));
        SettlementManager.get(srcLevel.getServer()).setDirty();
        return true;
    }

    public static void dispatchMover(ServerLevel srcLevel, Settlement src, Settlement dest,
                                     SettlerEntity mover, @Nullable SettlerEntity spouse,
                                     @Nullable UUID brideId, long day, long now, boolean wedding) {
        Component moverName = mover.profile().listName();
        CompoundTag moverTag = packAndRemove(srcLevel, src, mover, spouse != null ? spouse.getUUID() : null);
        UUID spouseId = spouse != null ? spouse.getUUID() : null;
        CompoundTag spouseTag = spouse != null ? packAndRemove(srcLevel, src, spouse, mover.getUUID()) : new CompoundTag();

        int dist = Roads.horizontalDistance(src.center, dest.center);
        int days = io.github.operagtx.hearthholm.town.diplomacy.UnionStone.transitDays(srcLevel.getServer(), src, dest, dist, true);
        long arriveTick = now + days * 24000L;
        UUID convoyId = UUID.randomUUID();
        String srcName = src.displayName().getString();
        String destName = dest.displayName().getString();

        dest.convoys.add(new ConvoyRecord(convoyId, src.id, srcName, now, arriveTick, List.of(),
                mover.getUUID(), moverTag, spouseId, spouseTag, brideId, false, "", false));

        Component summary = Component.translatable("gui.hearthholm.cargo_resident");
        long dispDay = day + 1L;
        src.recordConvoyLog(new ConvoyRecord.ConvoyLog(convoyId, dest.id, destName, true, dispDay, arriveTick, summary, false));
        dest.recordConvoyLog(new ConvoyRecord.ConvoyLog(convoyId, src.id, srcName, false, dispDay, arriveTick, summary, false));

        if (!wedding) {
            SettlementService.notify(srcLevel, src, Component.translatable("message.hearthholm.migrant_left",
                    moverName, dest.displayName()).withStyle(ChatFormatting.YELLOW));
        }
    }

    private static CompoundTag packAndRemove(ServerLevel level, Settlement s, SettlerEntity e, @Nullable UUID movingPartnerId) {
        depositPocketsToWarehouse(level, s, e);
        ResidentRecord rr = s.resident(e.getUUID());
        if (rr != null) rr.bed = null;
        e.brain().onProfessionChanged();

        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        e.saveWithoutId(out);
        CompoundTag tag = out.buildResult();

        UUID id = e.getUUID();
        s.removeResident(id);
        if (movingPartnerId == null) {
            Families.onResidentGone(level, s, id);
        }
        e.discard();
        return tag;
    }

    private static void depositPocketsToWarehouse(ServerLevel level, Settlement s, SettlerEntity e) {
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        List<ItemStack> leftover = new ArrayList<>();
        for (int i = 0; i < e.inventory().getContainerSize(); i++) {
            ItemStack st = e.inventory().getItem(i);
            if (st.isEmpty()) continue;
            e.inventory().setItem(i, ItemStack.EMPTY);
            ItemStack rest = storage.isEmpty() ? st : Storage.insert(storage, st);
            if (!rest.isEmpty()) leftover.add(rest);
        }
        e.inventory().setChanged();
        for (ItemStack rem : leftover) {
            e.spawnAtLocation(level, rem);
        }
    }

    public static void deliverOnArrival(ServerLevel level, Settlement b, ConvoyRecord c) {
        if (c.fromVillage()) {
            deliverVillageBride(level, b, c);
            return;
        }
        if (c.mover() == null) return;

        SettlerEntity main = restoreEntity(level, b, c.mover(), c.moverData());
        if (main == null) return;
        main.addThought("moved_town", Balance.ROAD_MOVE_MOOD, Balance.ROAD_MOVE_DAYS * 24000L);
        main.syncRecord();

        if (c.partnerMover() != null && !c.partnerMoverData().isEmpty()) {
            SettlerEntity sp = restoreEntity(level, b, c.partnerMover(), c.partnerMoverData());
            if (sp != null) {
                sp.addThought("moved_town", Balance.ROAD_MOVE_MOOD, Balance.ROAD_MOVE_DAYS * 24000L);
                sp.syncRecord();
            }
        }
        b.assignBeds();
        main.syncRecord();

        SettlementManager mgr = SettlementManager.get(level.getServer());
        Settlement src = mgr.byId(c.from());
        long day = SettlementService.day(level);

        if (c.bride() != null && !c.returning()) {
            SettlerEntity partner = findSingleAdult(level, b, c.bride());
            if (partner != null && partner != main) {
                Families.marry(level, b, main, partner, day);
                String wedKey = (src != null && !src.owner.equals(b.owner))
                        ? "chronicle.hearthholm.wedding_neighbour" : "chronicle.hearthholm.road_wedding";
                Component wedMsg = Component.translatable("message.hearthholm.road_wedding",
                        main.profile().listName(), partner.profile().listName(), b.displayName())
                        .withStyle(ChatFormatting.LIGHT_PURPLE);
                Component chMsg = Component.translatable(wedKey,
                        main.profile().listName(), partner.profile().listName(), b.displayName());
                SettlementService.notify(level, b, wedMsg);
                Memorials.recordEvent(level, b, ChronicleEntry.KIND_WEDDING, chMsg, null,
                        main.profile().listName().getString(), partner.profile().listName().getString());
                if (src != null) {
                    Memorials.recordEvent(level, src, ChronicleEntry.KIND_WEDDING, chMsg, null,
                            main.profile().listName().getString(), partner.profile().listName().getString());
                }
                return;
            }
        }

        if (!c.returning()) {
            SettlementService.notify(level, b, Component.translatable("message.hearthholm.migrant_arrived",
                    main.profile().listName(), Component.literal(c.fromName())).withStyle(ChatFormatting.GREEN));
            Memorials.recordEvent(level, b, ChronicleEntry.KIND_MIGRANT,
                    Component.translatable("chronicle.hearthholm.migrant", main.profile().listName(), Component.literal(c.fromName())),
                    null, main.profile().listName().getString(), c.fromName());
        }
    }

    private static @Nullable SettlerEntity restoreEntity(ServerLevel level, Settlement b, UUID id, CompoundTag data) {
        BlockPos spot = SettlementService.arrivalSpot(level, b);
        SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.LOAD);
        if (e == null) return null;
        if (!data.isEmpty()) {
            try {
                e.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
            } catch (RuntimeException ex) {
                Hearthholm.LOG.warn("Road mover {} load failed ({}), recreating profile fallback", id, ex.toString());
            }
        }
        e.setUUID(id);
        e.transferSettlement(b.id);
        e.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, level.getRandom().nextFloat() * 360f, 0f);
        e.setDeltaMovement(Vec3.ZERO);
        e.setTarget(null);
        e.setLastHurtByMob(null);
        e.stopSleeping();
        e.markArrived();
        level.addFreshEntity(e);

        ResidentRecord rr = b.resident(id);
        if (rr == null) {
            rr = new ResidentRecord(id, e.profile());
            b.residents.add(rr);
        }
        e.syncRecord();
        return e;
    }

    private static void deliverVillageBride(ServerLevel level, Settlement b, ConvoyRecord c) {
        SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (e == null) return;
        VillageKind kind = VillageKind.byId(c.villageKind());
        Profession prof = VillageExchange.specialistProfessionFor(kind);
        RandomSource rnd = level.getRandom();
        SettlerProfile base = SettlerProfile.random(rnd, false);
        List<Integer> stats = new ArrayList<>();
        for (Stat st : Stat.values()) {
            int val = base.stat(st);
            if (prof.weight(st) >= 2) val = Math.max(val, 6 + rnd.nextInt(3));
            else if (prof.weight(st) >= 1) val = Math.max(val, 5 + rnd.nextInt(2));
            stats.add(Math.min(10, val));
        }
        SettlerProfile trained = base.withStats(stats);
        BlockPos spot = SettlementService.arrivalSpot(level, b);

        e.setup(trained, b.id);
        e.markArrived();
        e.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
        e.setProfession(prof);
        e.grantExpeditionXp(SettlerEntity.LEVEL_XP[1]);   // level 2 specialist per T3 spec
        e.addThought("moved_town", Balance.ROAD_MOVE_MOOD, Balance.ROAD_MOVE_DAYS * 24000L);
        level.addFreshEntity(e);

        b.residents.add(new ResidentRecord(e.getUUID(), e.profile()));
        b.assignBeds();
        e.syncRecord();

        if (c.bride() != null) {
            SettlerEntity partner = findSingleAdult(level, b, c.bride());
            if (partner != null) {
                Families.marry(level, b, e, partner, SettlementService.day(level));
                Component vName = Component.literal(c.fromName());
                SettlementService.notify(level, b, Component.translatable("message.hearthholm.village_wedding",
                        e.profile().listName(), partner.profile().listName(), vName).withStyle(ChatFormatting.LIGHT_PURPLE));
                Memorials.recordEvent(level, b, ChronicleEntry.KIND_WEDDING,
                        Component.translatable("chronicle.hearthholm.village_wedding",
                                e.profile().listName(), partner.profile().listName(), vName),
                        null, e.profile().listName().getString(), partner.profile().listName().getString());
            }
        }
    }

    public static List<SettlerEntity> eligibleSingles(ServerLevel level, Settlement s) {
        List<SettlerEntity> out = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            SettlerEntity e = findSingleAdult(level, s, r.uuid);
            if (e != null) out.add(e);
        }
        return out;
    }

    private static @Nullable SettlerEntity findSingleAdult(ServerLevel level, Settlement s, UUID id) {
        SettlerEntity e = findEligibleEntity(level, s, id);
        if (e == null) return null;
        FamilyData f = e.family();
        if (f.partner() != null || f.courting() != null) return null;
        if (e.hasThought("bereaved") || e.hasThought("widowed")) return null;
        return e;
    }

    private static List<SettlerEntity> eligibleMigrants(ServerLevel level, Settlement s) {
        List<SettlerEntity> out = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (s.apprentices.containsKey(r.uuid) || CouncilDefense.isMilitia(s, r.uuid)) continue;
            SettlerEntity e = findEligibleEntity(level, s, r.uuid);
            if (e == null) continue;
            if (e.isCombatant() || e.isBeingMentored()) continue;
            out.add(e);
        }
        return out;
    }

    private static @Nullable SettlerEntity findEligibleEntity(ServerLevel level, Settlement s, UUID id) {
        ResidentRecord r = s.resident(id);
        if (r == null || r.isAway()) return null;
        if (s.apprentices.containsKey(id) || CouncilDefense.isMilitia(s, id)) return null;
        if (!(level.getEntity(id) instanceof SettlerEntity e) || !e.isAlive()) return null;
        if (e.isChild() || e.isRetired() || e.isLeaving() || !e.hasArrived() || e.inParty()) return null;
        if (VillageResidents.isForeign(e)) return null;
        if (e.getHealth() < e.getMaxHealth() * 0.8f || e.getTarget() != null || e.isCombatant()) return null;
        return e;
    }
}
