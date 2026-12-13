package io.github.operagtx.hearthholm.social;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.Tavern;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Blocks;

import java.util.*;

/**
 * Wave N8: Family lifecycle — courtship, marriage, births, childhood growth, elderhood & evening stories,
 * plus bereavement thoughts when a spouse or parent dies.
 */
public final class Families {
    private static final String STAT_FAMILY_DAY = "family_day";
    private static final Map<UUID, Long> LAST_STORY = new HashMap<>();

    private Families() {}

    public static void reset() {
        LAST_STORY.clear();
    }

    /** Called once per second per settlement from {@link SettlementEvents#tick}. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        boolean newDay = s.stats.getOrDefault(STAT_FAMILY_DAY, -1) != (int) day;
        if ((level.getGameTime() / 20) % 10 == 0 || newDay) {
            tickRomanceAndWeddings(level, s);
            tickElderStories(level, s);
        }
        if (newDay) {
            s.stats.put(STAT_FAMILY_DAY, (int) day);
            runDaily(level, s, day);
            SettlementService.manager(level).setDirty();
        }
    }

    /** Executes the once-per-day family pass (births, growing up, natural elderhood). */
    public static void runDaily(ServerLevel level, Settlement s, long day) {
        sweepDangling(level, s);
        tickDailyGrowth(level, s, day);
        tickDailyBirths(level, s, day);
        tickDailyElders(level, s, day);
    }

    // ---- courtship, marriage & breakup -----------------------------------------------------------

    public static boolean isCloseRelative(FamilyData a, UUID bId, FamilyData b, UUID aId) {
        if (a.parents().contains(bId) || b.parents().contains(aId)) return true;
        if (a.children().contains(bId) || b.children().contains(aId)) return true;
        for (UUID p : a.parents()) {
            if (b.parents().contains(p)) return true;
        }
        return false;
    }

    public static void tickRomanceAndWeddings(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        boolean festival = Festival.active(level, s);
        boolean sowing = io.github.operagtx.hearthholm.town.Festivals.sowingBoost(level, s)   // wave F1: on Sowing day couples come together sooner
                || io.github.operagtx.hearthholm.town.Feasts.weddingBoost(level, s);   // wave W6: and during a wedding feast
        int romanceAffinity = Balance.FAMILY_ROMANCE_AFFINITY - (sowing ? Balance.FESTIVAL_ROMANCE_DISCOUNT : 0);
        long engageDays = sowing ? Math.max(1, Balance.FAMILY_ENGAGE_DAYS / Math.max(1, Balance.FESTIVAL_WEDDING_CHANCE_MULT)) : Balance.FAMILY_ENGAGE_DAYS;
        List<SettlerEntity> adults = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()
                    && e.hasArrived() && !e.isLeaving() && !e.isChild()) {
                adults.add(e);
            }
        }

        for (int i = 0; i < adults.size(); i++) {
            SettlerEntity a = adults.get(i);
            FamilyData fa = a.family();
            if (fa.partner() != null) continue;
            for (int j = i + 1; j < adults.size(); j++) {
                SettlerEntity b = adults.get(j);
                FamilyData fb = b.family();
                if (fb.partner() != null) continue;

                boolean mutuallyCourting = b.getUUID().equals(fa.courting()) && a.getUUID().equals(fb.courting());
                int affAB = a.affinity(b.getUUID());
                int affBA = b.affinity(a.getUUID());

                if (mutuallyCourting) {
                    if (affAB < 20 && affBA < 20) {
                        breakCourtship(level, s, a, b);
                        continue;
                    }
                    if (a.distanceToSqr(b) <= 36.0) {
                        level.sendParticles(ParticleTypes.HEART, (a.getX() + b.getX()) * 0.5,
                                Math.max(a.getY(), b.getY()) + 2.0, (a.getZ() + b.getZ()) * 0.5,
                                2, 0.25, 0.15, 0.25, 0.02);
                        if (level.getRandom().nextInt(3) == 0) Social.say(a, "romance", 4);
                    }
                    long since = Math.max(fa.courtingSinceDay(), fb.courtingSinceDay());
                    if ((since >= 0 && day - since >= engageDays) || festival) {
                        marry(level, s, a, b, day);
                        break;
                    }
                    continue;
                }

                if (fa.courting() != null || fb.courting() != null) continue;
                if (isCloseRelative(fa, b.getUUID(), fb, a.getUUID())) continue;
                if (affAB >= romanceAffinity && affBA >= romanceAffinity) {
                    a.setFamily(fa.withCourting(b.getUUID(), day));
                    b.setFamily(fb.withCourting(a.getUUID(), day));
                    a.addThought("courting", Balance.MOOD_COURTING, 48000);
                    b.addThought("courting", Balance.MOOD_COURTING, 48000);
                    level.sendParticles(ParticleTypes.HEART, a.getX(), a.getY() + 2.0, a.getZ(), 4, 0.3, 0.2, 0.3, 0.02);
                    level.sendParticles(ParticleTypes.HEART, b.getX(), b.getY() + 2.0, b.getZ(), 4, 0.3, 0.2, 0.3, 0.02);
                    Social.say(a, "romance", 4);
                    SettlementService.manager(level).setDirty();
                }
            }
        }
    }

    public static void marry(ServerLevel level, Settlement s, SettlerEntity a, SettlerEntity b, long day) {
        a.setFamily(a.family().withPartner(b.getUUID()));
        b.setFamily(b.family().withPartner(a.getUUID()));
        a.removeThought("courting");
        b.removeThought("courting");
        a.removeThought("heartbroken");
        b.removeThought("heartbroken");
        a.addThought("married", Balance.MOOD_MARRIED, 72000);
        b.addThought("married", Balance.MOOD_MARRIED, 72000);

        s.assignBeds();
        a.syncRecord();
        b.syncRecord();
        SettlementService.manager(level).setDirty();

        level.sendParticles(ParticleTypes.HEART, a.getX(), a.getY() + 2.1, a.getZ(), 10, 0.4, 0.3, 0.4, 0.03);
        level.sendParticles(ParticleTypes.HEART, b.getX(), b.getY() + 2.1, b.getZ(), 10, 0.4, 0.3, 0.4, 0.03);
        BlockPos sq = s.square != null ? s.square : s.center;
        Fx.festival(level, sq, 10);
        level.playSound(null, sq, ModSounds.BELL, SoundSource.AMBIENT, 1.0f, 1.25f);
        Social.say(a, "romance", 99);

        io.github.operagtx.hearthholm.town.kingdom.KingdomNews.add(level.getServer(), "wedding",
                s.displayName(), a.profile().listName(), b.profile().listName());
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_WEDDING,
                Component.translatable("chronicle.hearthholm.wedding", a.profile().listName(), b.profile().listName()),
                null, a.profile().listName().getString(), b.profile().listName().getString());
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.wedding",
                a.profile().listName(), b.profile().listName()).withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static void breakCourtship(ServerLevel level, Settlement s, SettlerEntity a, SettlerEntity b) {
        a.setFamily(a.family().withCourting(null, -1L));
        b.setFamily(b.family().withCourting(null, -1L));
        a.removeThought("courting");
        b.removeThought("courting");
        SettlementService.manager(level).setDirty();
    }

    /** Called by {@link Social#quarrel} when a quarrel drops mutual affinity below 20. */
    public static void onQuarrel(SettlerEntity a, SettlerEntity b) {
        if (!(a.level() instanceof ServerLevel level)) return;
        Settlement s = a.settlement();
        if (s == null) return;
        int affAB = a.affinity(b.getUUID());
        int affBA = b.affinity(a.getUUID());
        if (affAB >= 20 || affBA >= 20) return;

        boolean married = b.getUUID().equals(a.family().partner()) && a.getUUID().equals(b.family().partner());
        boolean courting = b.getUUID().equals(a.family().courting()) && a.getUUID().equals(b.family().courting());
        if (!married && !courting) return;

        a.setFamily(a.family().withPartner(null));
        b.setFamily(b.family().withPartner(null));
        a.removeThought("married");
        b.removeThought("married");
        a.removeThought("courting");
        b.removeThought("courting");
        a.addThought("heartbroken", Balance.MOOD_HEARTBROKEN, 48000);
        b.addThought("heartbroken", Balance.MOOD_HEARTBROKEN, 48000);
        if (married) {
            s.assignBeds();
            a.syncRecord();
            b.syncRecord();
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.breakup",
                    a.profile().listName(), b.profile().listName()).withStyle(ChatFormatting.RED));
        }
        SettlementService.manager(level).setDirty();
    }

    // ---- births & child growth -------------------------------------------------------------------

    /** Returns empty string if this couple can have a child today, else a blocking reason key. */
    public static String canHaveChild(ServerLevel level, Settlement s, SettlerEntity a, SettlerEntity b) {
        if (a.isChild() || b.isChild()) return "not_married";
        if (!b.getUUID().equals(a.family().partner()) || !a.getUUID().equals(b.family().partner())) return "not_married";
        if (s.residents.size() >= s.popCap()) return "pop_cap";
        if (a.family().children().size() >= Balance.FAMILY_MAX_CHILDREN
                || b.family().children().size() >= Balance.FAMILY_MAX_CHILDREN) {
            return "max_children";
        }
        if (findChildSleepSpot(s, a, b) == null) return "no_bed";
        List<Container> wh = Storage.resolve(level, s.storagePositions());
        int foodNeed = s.residents.size() * 2 * Balance.FAMILY_BIRTH_FOOD_PER_RESIDENT_DAY;
        if (Storage.totalNutrition(wh) < foodNeed) return "low_food";
        if ((a.mood() + b.mood()) * 0.5f < 60f) return "low_mood";
        if (Balance.SEASONS_ENABLED != 0 && Seasons.season(level) == Seasons.Season.WINTER
                && (a.hasThought("cold") || b.hasThought("cold"))) {
            return "cold_winter";
        }
        return "";
    }

    public static @org.jetbrains.annotations.Nullable BlockPos findChildSleepSpot(Settlement s, SettlerEntity a, SettlerEntity b) {
        Set<BlockPos> used = new HashSet<>();
        for (ResidentRecord r : s.residents) {
            if (r.bed != null) used.add(r.bed);
        }
        List<BuildingRecord> homes = new ArrayList<>();
        for (SettlerEntity p : new SettlerEntity[]{a, b}) {
            BlockPos pBed = p.bed();
            if (pBed != null) {
                BuildingRecord br = s.buildingWithBed(pBed);
                if (br != null && br.valid() && br.is(BuildingRecord.HOUSING) && !homes.contains(br)) {
                    homes.add(br);
                }
            }
        }
        for (BuildingRecord h : homes) {
            for (BlockPos c : h.cradles()) if (!used.contains(c)) return c;
        }
        for (BuildingRecord h : homes) {
            for (BlockPos bed : h.beds()) if (!used.contains(bed)) return bed;
        }
        return null;
    }

    public static void tickDailyBirths(ServerLevel level, Settlement s, long day) {
        if (Balance.FAMILY_BIRTH_CHANCE_PERCENT <= 0) return;
        List<SettlerEntity[]> couples = new ArrayList<>();
        for (ResidentRecord ra : List.copyOf(s.residents)) {
            UUID pb = ra.family.partner();
            if (pb == null || ra.uuid.compareTo(pb) >= 0) continue;
            if (level.getEntity(ra.uuid) instanceof SettlerEntity a && a.isAlive() && !a.isLeaving()
                    && level.getEntity(pb) instanceof SettlerEntity b && b.isAlive() && !b.isLeaving()) {
                couples.add(new SettlerEntity[]{a, b});
            }
        }
        for (SettlerEntity[] pair : couples) {
            if (!canHaveChild(level, s, pair[0], pair[1]).isEmpty()) continue;
            int chance = Balance.FAMILY_BIRTH_CHANCE_PERCENT * (io.github.operagtx.hearthholm.town.Festivals.sowingBoost(level, s) ? Math.max(1, Balance.FESTIVAL_WEDDING_CHANCE_MULT) : 1)   // wave F1
                    * (io.github.operagtx.hearthholm.town.Feasts.weddingBoost(level, s) ? Math.max(1, Balance.FEAST_WEDDING_MULT) : 1);   // wave W6
            if (level.getRandom().nextInt(100) < chance) {
                BlockPos spot = findChildSleepSpot(s, pair[0], pair[1]);
                if (spot != null) spawnChild(level, s, pair[0], pair[1], spot, day);
            }
        }
    }

    public static SettlerEntity spawnChild(ServerLevel level, Settlement s, SettlerEntity a, SettlerEntity b,
                                           BlockPos spot, long day) {
        RandomSource r = level.getRandom();
        boolean female = r.nextBoolean();
        int hairColor = r.nextBoolean() ? a.profile().look().hairColor() : b.profile().look().hairColor();

        List<Appearance> candidates = new ArrayList<>();
        for (Appearance ap : Appearance.PRESETS) {
            if (ap.female() == female && !ap.elder()) candidates.add(ap);
        }
        Appearance base = candidates.get(r.nextInt(candidates.size()));
        Appearance childLook = new Appearance(base.skin(), base.hairStyle(), hairColor, r.nextInt(Appearance.EYE_COLORS),
                0, base.shirt(), base.pants(), female, base.outfit(), 0, false);

        List<Integer> stats = new ArrayList<>();
        for (Stat st : Stat.values()) {
            double mean = (a.profile().stat(st) + b.profile().stat(st)) * 0.5;
            int minS = Math.max(1, (int) Math.ceil(mean - 2.0));
            int maxS = Math.min(10, (int) Math.floor(mean + 2.0));
            stats.add(minS + r.nextInt(Math.max(1, maxS - minS + 1)));
        }

        List<Identifier> parentTraits = new ArrayList<>();
        for (Identifier tid : a.profile().traits()) {
            if (!tid.getPath().equals("devoted")) parentTraits.add(tid);
        }
        for (Identifier tid : b.profile().traits()) {
            if (!tid.getPath().equals("devoted") && !parentTraits.contains(tid)) parentTraits.add(tid);
        }
        List<Identifier> childTraits = (!parentTraits.isEmpty() && r.nextFloat() < 0.5f)
                ? List.of(parentTraits.get(r.nextInt(parentTraits.size())))
                : List.of();

        int nameIdx = r.nextInt(SettlerProfile.NAMES_PER_GENDER);
        SettlerProfile childProfile = new SettlerProfile(nameIdx, female, childLook.pack(), stats, childTraits, false, -1);

        SettlerEntity child = Objects.requireNonNull(ModEntities.SETTLER.create(level, EntitySpawnReason.BREEDING));
        child.snapTo(spot.getX() + 0.5, spot.getY() + 0.1, spot.getZ() + 0.5, r.nextFloat() * 360f, 0f);
        child.setup(childProfile, s.id);
        child.markArrived();
        child.setFood(SettlerEntity.MAX_FOOD);
        FamilyData childFam = new FamilyData(null, List.of(a.getUUID(), b.getUUID()), List.of(), day,
                FamilyData.STAGE_CHILD, day, null, -1L, false);
        child.setFamily(childFam);
        level.addFreshEntity(child);

        ResidentRecord rec = new ResidentRecord(child.getUUID(), childProfile);
        rec.bed = spot.immutable();
        rec.family = childFam;
        s.residents.add(rec);
        child.syncRecord();

        a.setFamily(a.family().withChild(child.getUUID()));
        b.setFamily(b.family().withChild(child.getUUID()));
        level.sendParticles(ParticleTypes.HEART, spot.getX() + 0.5, spot.getY() + 1.0, spot.getZ() + 0.5, 8, 0.3, 0.3, 0.3, 0.02);

        Memorials.recordEvent(level, s, ChronicleEntry.KIND_BIRTH,
                Component.translatable("chronicle.hearthholm.birth",
                        a.profile().listName(), b.profile().listName(), childProfile.listName()),
                null, childProfile.listName().getString(), "");
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.birth",
                a.profile().listName(), b.profile().listName(), childProfile.listName()).withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
        return child;
    }

    public static void tickDailyGrowth(ServerLevel level, Settlement s, long day) {
        for (ResidentRecord r : List.copyOf(s.residents)) {
            if (r.family.stage() != FamilyData.STAGE_CHILD) continue;
            io.github.operagtx.hearthholm.town.BuildingBonuses.closeSchoolDay(s, r.uuid);   // wave N5: a day at the school counts as extra growth
            long since = r.family.stageSinceDay() >= 0 ? r.family.stageSinceDay() : r.family.bornDay();
            if (since >= 0 && day - since + io.github.operagtx.hearthholm.town.BuildingBonuses.schoolBonusDays(s, r.uuid) >= Balance.FAMILY_CHILD_DAYS
                    && level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()) {
                growUp(level, s, e, day);
            }
        }
    }

    public static void growUp(ServerLevel level, Settlement s, SettlerEntity child, long day) {
        io.github.operagtx.hearthholm.town.BuildingBonuses.forgetChild(s, child.getUUID());   // wave N5
        child.setFamily(child.family().withStage(FamilyData.STAGE_ADULT, day));
        child.setProfession(Professions.UNEMPLOYED);
        child.addThought("grown_up", Balance.MOOD_GROWN_UP, 48000);
        s.assignBeds();
        child.syncRecord();
        SettlementService.manager(level).setDirty();

        Fx.levelUp(level, child.blockPosition(), false);
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_GROWN,
                Component.translatable("chronicle.hearthholm.grown_up", child.profile().listName()), null,
                child.profile().listName().getString(), "");
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.grown_up",
                child.profile().listName()).withStyle(ChatFormatting.GREEN));
        io.github.operagtx.hearthholm.town.council.People.onGrownUp(level, s, child);
    }

    // ---- elders & evening stories ----------------------------------------------------------------

    public static void tickDailyElders(ServerLevel level, Settlement s, long day) {
        for (ResidentRecord r : List.copyOf(s.residents)) {
            if (r.family.stage() != FamilyData.STAGE_ADULT) continue;
            long born = r.family.bornDay();
            if (born < 0 || day - born < Balance.FAMILY_ELDER_DAYS) continue;
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive() && !e.isLeaving()
                    && e.effectiveLevel(e.professionId()) >= 4
                    && level.getRandom().nextInt(100) < Balance.FAMILY_ELDER_CHANCE_PERCENT) {
                becomeElder(level, s, e, day, false);
            }
        }
    }

    public static void becomeElder(ServerLevel level, Settlement s, SettlerEntity e, long day, boolean retired) {
        FamilyData updated = e.family().withStage(FamilyData.STAGE_ELDER, day);
        if (retired) updated = updated.withRetired(true);
        e.setFamily(updated);
        e.applyElderAppearance();
        if (retired) {
            if (e.inParty()) e.leaveParty();
            e.setProfession(Professions.UNEMPLOYED);
            e.setStatus("retired");
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.elder_retired",
                    e.profile().listName()).withStyle(ChatFormatting.GOLD));
        } else {
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.elder_became",
                    e.profile().listName()).withStyle(ChatFormatting.GOLD));
        }
        e.syncRecord();
        SettlementService.manager(level).setDirty();
    }

    public static void retireElder(ServerLevel level, SettlerEntity e) {
        Settlement s = e.settlement();
        if (s == null || e.isChild() || e.isRetired()) return;
        becomeElder(level, s, e, SettlementService.day(level), true);
    }

    public static void tickElderStories(ServerLevel level, Settlement s) {
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (tod < 11000 || tod >= 13500 || Festival.active(level, s)) return;
        long now = level.getGameTime();
        BlockPos keg = Tavern.keg(s);

        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive() || !e.isElder()
                    || e.isSleeping() || e.isLeaving()) continue;
            long last = LAST_STORY.getOrDefault(e.getUUID(), -10000L);
            if (now - last < 400) continue;
            boolean nearGathering = (keg != null && e.blockPosition().distSqr(keg) <= 100)
                    || e.blockPosition().distSqr(s.center) <= 196
                    || hasCampfireNear(level, e.blockPosition());
            if (!nearGathering) continue;
            tellStory(level, s, e);
            LAST_STORY.put(e.getUUID(), now);
        }
    }

    private static boolean hasCampfireNear(ServerLevel level, BlockPos center) {
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-6, -2, -6), center.offset(6, 2, 6))) {
            var st = level.getBlockState(p);
            if (st.is(Blocks.CAMPFIRE) || st.is(Blocks.SOUL_CAMPFIRE)) return true;
        }
        return false;
    }

    /** Elder shares a story with all listeners within 6 blocks (+3 stories mood). */
    public static int tellStory(ServerLevel level, Settlement s, SettlerEntity elder) {
        Social.say(elder, "elder_story", 4);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, elder.getX(), elder.getY() + 1.9, elder.getZ(),
                4, 0.3, 0.25, 0.3, 0.02);
        int heard = 0;
        for (SettlerEntity other : level.getEntitiesOfClass(SettlerEntity.class, elder.getBoundingBox().inflate(6.0),
                x -> x != elder && x.isAlive() && s.id.equals(x.settlementId()))) {
            other.addThought("stories", Balance.MOOD_STORIES, 24000);
            heard++;
        }
        return heard;
    }

    // ---- bereavement -----------------------------------------------------------------------------

    public static void onSettlerDied(ServerLevel level, Settlement s, SettlerEntity dead) {
        onResidentDied(level, s, dead.getUUID(), dead.family());
    }

    /** Wave N9 helper: applies bereavement effects even when an away resident dies off-map without an entity. */
    public static void onResidentDied(ServerLevel level, Settlement s, UUID deadId, FamilyData fd) {

        if (fd.partner() != null) {
            UUID pid = fd.partner();
            if (level.getEntity(pid) instanceof SettlerEntity partner && partner.isAlive()) {
                partner.setFamily(partner.family().withPartner(null));
                partner.removeThought("married");
                partner.addThought("widowed", Balance.MOOD_WIDOWED, 120000);
                partner.syncRecord();
            } else {
                // unloaded or away on an expedition: the record is not enough (the entity NBT would overwrite it), so remember the fix-up
                ResidentRecord pr = s.resident(pid);
                if (pr != null) {
                    pr.family = pr.family.withPartner(null);
                    if (!s.pendingWidowed.contains(pid)) s.pendingWidowed.add(pid);
                }
            }
        }
        for (UUID cid : fd.children()) {
            if (level.getEntity(cid) instanceof SettlerEntity child && child.isAlive()) {
                child.addThought("lost_parent", Balance.MOOD_LOST_PARENT, 72000);
            }
        }
        // Clear dangling courting link if any resident was courting the deceased
        for (ResidentRecord r : s.residents) {
            if (deadId.equals(r.family.courting())) {
                editFamily(level, s, r, f -> deadId.equals(f.courting()) ? f.withCourting(null, -1L) : f);
            }
        }
    }

    // ---- wave N7.5: departures, dangling links and fix-ups for unloaded residents --------------------

    /**
     * A resident leaves for good (unhappy, dismissed): clears partner/courting on the other side and takes the id out of
     * the parents' children lists. Parent ids stay in the children's lineage (siblings must stay close relatives).
     */
    public static void onResidentGone(ServerLevel level, Settlement s, UUID goneId) {
        for (ResidentRecord r : List.copyOf(s.residents)) {
            if (r.uuid.equals(goneId)) continue;
            boolean wasPartner = goneId.equals(r.family.partner()), wasCourted = goneId.equals(r.family.courting());
            editFamily(level, s, r, f -> {
                FamilyData n = f;
                if (goneId.equals(n.partner())) n = n.withPartner(null);
                if (goneId.equals(n.courting())) n = n.withCourting(null, -1L);
                return n.withoutChild(goneId);
            });
            if ((wasPartner || wasCourted) && level.getEntity(r.uuid) instanceof SettlerEntity other && other.isAlive()) {
                if (wasPartner) other.removeThought("married");
                if (wasCourted) other.removeThought("courting");
            }
        }
        s.pendingWidowed.remove(goneId);
        s.pendingFamily.remove(goneId);
    }

    /** Daily: drops partner / courting / children ids that no longer belong to a resident (parents are kept as lineage). */
    public static void sweepDangling(ServerLevel level, Settlement s) {
        Set<UUID> ids = new HashSet<>();
        for (ResidentRecord r : s.residents) ids.add(r.uuid);
        for (ResidentRecord r : List.copyOf(s.residents)) {
            editFamily(level, s, r, f -> {
                FamilyData n = f;
                if (n.partner() != null && !ids.contains(n.partner())) n = n.withPartner(null);
                if (n.courting() != null && !ids.contains(n.courting())) n = n.withCourting(null, -1L);
                for (UUID c : f.children()) if (!ids.contains(c)) n = n.withoutChild(c);
                return n;
            });
        }
    }

    /** Edits a resident's family: on the entity when it is loaded, else on the record plus a pending fix-up for its next load. */
    private static void editFamily(ServerLevel level, Settlement s, ResidentRecord r, java.util.function.UnaryOperator<FamilyData> fn) {
        if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive()) {
            FamilyData nf = fn.apply(e.family());
            if (!nf.equals(e.family())) e.setFamily(nf);
        } else {
            FamilyData nf = fn.apply(r.family);
            if (!nf.equals(r.family)) {
                r.family = nf;
                if (!s.pendingFamily.contains(r.uuid)) s.pendingFamily.add(r.uuid);
            }
        }
    }

    /**
     * First server tick of a settler after load (or right after an expedition restore): the record was corrected while its
     * entity was unloaded/away, so the stale entity NBT must not win. Widowed residents also get the "widowed" thought now.
     */
    public static void applyPending(ServerLevel level, SettlerEntity e) {
        Settlement s = e.settlement();
        if (s == null || (s.pendingWidowed.isEmpty() && s.pendingFamily.isEmpty())) return;
        UUID id = e.getUUID();
        boolean widowed = s.pendingWidowed.remove(id);
        boolean fix = s.pendingFamily.remove(id);
        if (!widowed && !fix) return;
        ResidentRecord r = s.resident(id);
        FamilyData base = r != null ? r.family : e.family();
        if (widowed) base = base.withPartner(null);
        e.setFamily(base);
        if (widowed) {
            e.removeThought("married");
            e.addThought("widowed", Balance.MOOD_WIDOWED, 120000);
        }
        SettlementService.manager(level).setDirty();
    }
}
