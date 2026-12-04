package io.github.operagtx.hearthholm.social;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

/**
 * Mentorship system ("Наставничество"):
 * A level-5+ veteran working within {@link Balance#MENTOR_RADIUS} blocks of a level-1 novice of the same
 * profession/branch passes on experience, doubling the apprentice's XP gain and building friendship.
 */
public final class Mentorship {
    private Mentorship() {}

    /** True when mentor and apprentice belong to the same profession discipline (including promoted military branches). */
    public static boolean sameDiscipline(Identifier mentorProf, Identifier apprenticeProf) {
        if (mentorProf.equals(Professions.UNEMPLOYED_ID) || apprenticeProf.equals(Professions.UNEMPLOYED_ID)) {
            return false;
        }
        if (mentorProf.equals(apprenticeProf)) return true;
        if (mentorProf.equals(Professions.KNIGHT_ID) && apprenticeProf.equals(Professions.GUARD.id())) return true;
        if (mentorProf.equals(Professions.CROSSBOWMAN_ID) && apprenticeProf.equals(Professions.ARCHER.id())) return true;
        return mentorProf.equals(Professions.CAVALRYMAN_ID) && apprenticeProf.equals(Professions.WARRIOR.id());
    }

    public static boolean isWorkingState(SettlerEntity e) {
        return e.isAlive()
                && e.hasArrived()
                && !e.isLeaving()
                && !e.isSleeping()
                && !e.isRetreating()
                && e.isOnDuty()
                && !e.professionId().equals(Professions.UNEMPLOYED_ID);
    }

    /** Once-per-second tick called from {@link SettlerEntity}. */
    public static void tick(ServerLevel level, SettlerEntity settler) {
        long now = level.getGameTime();
        if (settler.mentorState() > 0 && now > settler.mentorStateUntil()) {
            settler.clearMentorship();
        }
        if (!isWorkingState(settler) || settler.settlementId() == null) return;

        Identifier myProf = settler.professionId();
        int myLevel = settler.effectiveLevel(myProf);
        if (myLevel > Balance.MENTOR_APPRENTICE_MAX_LEVEL) return;

        SettlerEntity bestMentor = null;
        double maxRadius = Balance.MENTOR_RADIUS * 1.5;
        double bestDistSq = maxRadius * maxRadius;
        for (SettlerEntity cand : level.getEntitiesOfClass(SettlerEntity.class,
                settler.getBoundingBox().inflate(Math.ceil(maxRadius), 5, Math.ceil(maxRadius)),
                x -> x != settler && settler.settlementId().equals(x.settlementId()) && isWorkingState(x))) {
            int reqLevel = cand.isElder() ? Math.min(4, Balance.MENTOR_MIN_LEVEL) : Balance.MENTOR_MIN_LEVEL;
            double candRange = cand.isElder() ? Balance.MENTOR_RADIUS * 1.5 : Balance.MENTOR_RADIUS;
            if (cand.effectiveLevel(cand.professionId()) < reqLevel) continue;
            if (!sameDiscipline(cand.professionId(), myProf)) continue;
            double dSq = settler.distanceToSqr(cand);
            if (dSq <= candRange * candRange && dSq <= bestDistSq) {
                bestDistSq = dSq;
                bestMentor = cand;
            }
        }
        if (bestMentor == null) return;

        long until = now + 60;
        settler.setMentorship(1, bestMentor.getUUID(), bestMentor.profile().listName(), until);
        bestMentor.setMentorship(2, settler.getUUID(), settler.profile().listName(), until);
        settler.addThought("mentored", Balance.MOOD_MENTORED, 1200);
        bestMentor.addThought("mentoring", Balance.MOOD_MENTORING, 1200);

        if ((settler.tickCount / 20) % 4 == 0) {
            level.sendParticles(ParticleTypes.ENCHANT, settler.getX(), settler.getY() + 1.55, settler.getZ(), 4, 0.25, 0.35, 0.25, 0.08);
            double midX = (settler.getX() + bestMentor.getX()) * 0.5;
            double midY = Math.max(settler.getY(), bestMentor.getY()) + 1.4;
            double midZ = (settler.getZ() + bestMentor.getZ()) * 0.5;
            Fx.sparks(level, midX, midY, midZ, 2, 0.35);
        }
        if (settler.getRandom().nextInt(30) == 0) {
            Social.bond(bestMentor, settler, 1);
        }
        if (settler.getRandom().nextInt(45) == 0) {
            if (settler.getRandom().nextBoolean()) {
                Social.say(bestMentor, "mentor_teach", 4);
            } else {
                Social.say(settler, "mentor_learn", 4);
            }
        }
    }

    /** XP multiplier applied while a novice works under a Lv5+ master's supervision. */
    public static int xpFactor(SettlerEntity e) {
        return e.isBeingMentored() ? Math.max(1, Balance.MENTOR_XP_PERCENT / 100) : 1;
    }

    /** Logs graduation to level 2+ in the Chronicle when a mentored novice levels up. */
    public static void onApprenticeGraduated(ServerLevel level, SettlerEntity apprentice) {
        Settlement s = apprentice.settlement();
        Profession prof = apprentice.profession();
        Component mentorName = apprentice.mentorPartnerName();
        if (mentorName.getString().isEmpty()) {
            mentorName = Component.translatable("gui.hearthholm.mentorship.unknown_master");
        }
        if (s != null) {
            Memorials.recordEvent(level, s, ChronicleEntry.KIND_MENTORSHIP,
                    Component.translatable("chronicle.hearthholm.mentorship_grad",
                            apprentice.profile().listName(), prof.label(), mentorName),
                    apprentice.getUUID());
            SettlementService.notify(level, s,
                    Component.translatable("message.hearthholm.mentorship_grad",
                            apprentice.getName(), prof.label(), mentorName).withStyle(ChatFormatting.AQUA));
        }
        Fx.sparks(level, apprentice.getX(), apprentice.getY() + 1.5, apprentice.getZ(), 10, 0.45);
        apprentice.clearMentorship();
    }
}
