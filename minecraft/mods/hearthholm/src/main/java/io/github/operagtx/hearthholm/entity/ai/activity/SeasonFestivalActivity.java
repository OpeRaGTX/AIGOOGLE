package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Festival;
import io.github.operagtx.hearthholm.settlement.FestivalState;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.Festivals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Wave F1: a seasonal festival day. From noon the residents gather on the square, stroll, chat and cheer; on Midsummer
 * day they take part in the race to the festival bell and back. Pattern of {@code FairActivity}; it only runs while
 * {@link Festivals#attending} is true (no alarm, between noon and the end of the feast), so the guards, the sleep and the
 * alarm activities above it in the brain keep their priority.
 */
public final class SeasonFestivalActivity implements Activity {
    private final SettlerEntity s;
    private @Nullable MoveTo walk;
    private int linger;
    private int sayIn;
    /** Race bookkeeping: the {@code raceStart} this resident already ran, and the leg (0 none, 1 to the bell, 2 back). */
    private long raceSeen = -1L;
    private int leg;

    public SeasonFestivalActivity(SettlerEntity s) {
        this.s = s;
    }

    private @Nullable Settlement active() {
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel sl) || !Festivals.attending(sl, st, s)) return null;
        return st;
    }

    @Override
    public boolean wants() {
        return !s.isLeaving() && s.hasArrived() && !s.isSleeping() && !s.inParty() && s.getTarget() == null && active() != null;
    }

    @Override
    public void start() {
        walk = null;
        linger = 0;
        sayIn = 40 + s.getRandom().nextInt(80);
        leg = 0;
    }

    @Override
    public boolean tick() {
        Settlement st = active();
        if (st == null || s.isSleeping() || !(s.level() instanceof ServerLevel sl)) return false;
        FestivalState f = st.festival;
        Festivals.Type type = Festivals.Type.byKey(f.type);
        if (type == null) return false;
        s.setStatus("festival_day");
        BlockPos sq = Festival.square(sl, st);

        if (runRace(sl, st, f, sq)) return true;

        if (walk != null) {
            Task.Status status = walk.tick(s);
            if (status == Task.Status.RUNNING) return true;
            walk = null;
            linger = 60 + s.getRandom().nextInt(100);
            return true;
        }
        if (s.blockPosition().distSqr(sq) > 49) {   // far from the square: walk there first
            walk = new MoveTo(spot(sq, type), 1.5, 0.65);
            return true;
        }
        Festivals.noteArrival(s, st);
        if (--sayIn <= 0) {
            sayIn = 160 + s.getRandom().nextInt(240);
            Social.say(s, "festival_" + type.key, 4);
            if (type == Festivals.Type.SPRING || type == Festivals.Type.AUTUMN) {
                sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, s.getX(), s.getY() + 1.9, s.getZ(), 4, 0.3, 0.2, 0.3, 0.05);
            } else {
                sl.sendParticles(ParticleTypes.NOTE, s.getX(), s.getY() + 2.2, s.getZ(), 1, 0.3, 0.1, 0.3, 1.0);
            }
        }
        if (--linger <= 0) {
            walk = new MoveTo(spot(sq, type), 1.0, 0.45).noHop();
            return true;
        }
        s.getLookControl().setLookAt(Vec3.atCenterOf(sq));
        return true;
    }

    /** A random spot on the square; around the bonfire (2-4 blocks away) on the Hearth night. */
    private Vec3 spot(BlockPos sq, Festivals.Type type) {
        double ang = s.getRandom().nextDouble() * Math.PI * 2;
        double r = type == Festivals.Type.WINTER ? 2.5 + s.getRandom().nextDouble() * 1.8 : 1.0 + s.getRandom().nextDouble() * 3.5;
        return Vec3.atBottomCenterOf(sq).add(Math.cos(ang) * r, 0, Math.sin(ang) * r);
    }

    /** Midsummer: everybody races to the bell, the first one there wins, then all walk back. Returns true while this resident is busy with it. */
    private boolean runRace(ServerLevel sl, Settlement st, FestivalState f, BlockPos sq) {
        if (!Festivals.Type.SUMMER.key.equals(f.type) || f.bellPos == null || f.raceStart < 0) return false;
        if (f.raceStart != raceSeen) {
            if (f.raceEnd >= 0 && leg == 0) {   // came late, the race is over already
                raceSeen = f.raceStart;
                return false;
            }
            if (leg == 0) {
                if (walk != null) walk.stop(s);
                leg = 1;
                walk = new MoveTo(Vec3.atBottomCenterOf(f.bellPos), 1.6, 1.25);
            }
            if (leg == 1) {
                if (f.raceEnd >= 0 && f.raceWinner != null && !f.raceWinner.equals(s.getUUID()) && walk != null) {
                    // somebody else won: the others stop running and walk back
                    walk.stop(s);
                    walk = null;
                    leg = 0;
                    raceSeen = f.raceStart;
                    return false;
                }
                boolean there = s.distanceToSqr(Vec3.atBottomCenterOf(f.bellPos)) <= 3.0 * 3.0;
                Task.Status status = Task.Status.RUNNING;
                if (!there && walk != null) status = walk.tick(s);
                if (there || status == Task.Status.DONE) {
                    Festivals.raceReached(sl, st, s);
                    leg = 2;
                    walk = new MoveTo(Vec3.atBottomCenterOf(sq), 2.0, 1.0);
                    return true;
                }
                if (status == Task.Status.RUNNING && walk != null) return true;
                walk = null;   // the path failed: give up this race
                leg = 0;
                raceSeen = f.raceStart;
                return false;
            }
        }
        if (leg == 2) {
            if (walk == null || walk.tick(s) != Task.Status.RUNNING) {
                walk = null;
                leg = 0;
                raceSeen = f.raceStart;
                linger = 40;
                return false;
            }
            return true;
        }
        return false;
    }

    @Override
    public void stop() {
        if (walk != null) walk.stop(s);
        walk = null;
        leg = 0;
    }
}
