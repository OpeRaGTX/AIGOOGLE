package io.github.operagtx.hearthholm.town.theatre;

import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.block.WorkshopBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.Tavern;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave B2: the evening play at the theatre (a valid room with a costume trunk). Every {@link Balance#THEATRE_PERIOD_DAYS} days, when
 * the town has a bard and at least {@link Balance#THEATRE_SEATS_MIN} seats near the stage:
 * <ol>
 *     <li>{@link #ANNOUNCE} (end of the workday): two off-duty adults are cast, the town is told the title;</li>
 *     <li>{@link #GATHER}..{@link #CURTAIN}: the actors put on costumes at the trunk and take their marks, the bard the narrator's mark,
 *     the audience sits down ({@code TheatreActivity});</li>
 *     <li>from {@link #CURTAIN}: ten lines, one every {@link Balance#THEATRE_LINE_TICKS} ticks, as bubbles over the speakers;</li>
 *     <li>applause, then mood for every spectator, a bigger one for the cast, renown, a chronicle entry; costumes off.</li>
 * </ol>
 * Server-side controller, ticked once a second per settlement. A raid or the alarm calls the show off. State is transient (a show
 * lost to a restart just does not happen); the last show day and the next play are saved in the settlement.
 */
public final class TheatreShow {
    public static final long ANNOUNCE = 9000L, GATHER = 11000L, CURTAIN = 12000L, END = 14500L;
    private static final int APPLAUSE_TICKS = 400, WATCH_RADIUS = 14;

    /** One evening's show. */
    public static final class Show {
        public final int play;
        public final long day;
        public final UUID bard, actorA, actorB;
        boolean curtainUp, finished;
        @Nullable BlockPos trunk;
        int lastLine = -1;

        Show(int play, long day, UUID bard, UUID actorA, UUID actorB) {
            this.play = play;
            this.day = day;
            this.bard = bard;
            this.actorA = actorA;
            this.actorB = actorB;
        }

        public TheatrePlays.Play playDef() {
            return TheatrePlays.get(play);
        }

        public boolean finished() {
            return finished;
        }

        /** 0 = the bard (narrator), 1 / 2 = actors, -1 = audience. */
        public int roleOf(UUID id) {
            return id.equals(bard) ? 0 : id.equals(actorA) ? 1 : id.equals(actorB) ? 2 : -1;
        }
    }

    private static final Map<UUID, Show> SHOWS = new HashMap<>();
    private static final Map<UUID, Long> LAST_CAST = new HashMap<>();

    private TheatreShow() {}

    public static void reset() {
        SHOWS.clear();
        LAST_CAST.clear();
    }

    public static long tod(Level level) {
        return Math.floorMod(level.getOverworldClockTime(), 24000L);
    }

    /** The costume trunk of the first valid theatre, or null. */
    public static @Nullable BlockPos trunk(@Nullable Settlement st) {
        if (st == null) return null;
        for (BuildingRecord b : st.buildings) {
            if (b.valid() && b.is(Workshop.THEATRE.role()) && !b.stations().isEmpty()) return b.stations().getFirst();
        }
        return null;
    }

    /** The direction the trunk's front (and so the stage) faces: towards the audience. */
    public static Direction front(Level level, BlockPos trunk) {
        BlockState s = level.getBlockState(trunk);
        return s.getBlock() instanceof WorkshopBlock && s.hasProperty(HorizontalBlock.FACING) ? s.getValue(HorizontalBlock.FACING) : Direction.NORTH;
    }

    /** Stage marks: 1 / 2 = the actors downstage, left and right of the middle; 0 = the narrator upstage at the side. */
    public static BlockPos mark(Level level, BlockPos trunk, int role) {
        Direction f = front(level, trunk);
        BlockPos want = switch (role) {
            case 1 -> trunk.relative(f, 2).relative(f.getCounterClockWise(), 2);
            case 2 -> trunk.relative(f, 2).relative(f.getClockWise(), 2);
            default -> trunk.relative(f).relative(f.getClockWise(), 3);   // the narrator at the side, out of the actors' way
        };
        return standable(level, want);
    }

    /** Where the audience looks: a few blocks out from the trunk, in front of the stage. */
    public static BlockPos stageCentre(Level level, BlockPos trunk) {
        return trunk.relative(front(level, trunk), 1).above();
    }

    private static BlockPos standable(Level level, BlockPos want) {
        for (int r = 0; r <= 1; r++)
            for (BlockPos p : BlockPos.betweenClosed(want.offset(-r, -1, -r), want.offset(r, 1, r))) {
                if (level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                        && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                        && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) return p.immutable();
            }
        return want;
    }

    /** The middle of the auditorium at seat level (the stage is one block up): where seats are looked for. */
    public static BlockPos hallCentre(Level level, BlockPos trunk) {
        return trunk.relative(front(level, trunk), 6).below();
    }

    public static int seats(Level level, BlockPos trunk) {
        BlockPos c = hallCentre(level, trunk);
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-8, -1, -8), c.offset(8, 1, 8))) if (Tavern.isSeat(level, p)) n++;
        return n;
    }

    private static @Nullable UUID bardOf(Settlement st) {
        for (ResidentRecord r : st.residents) if (Professions.BARD.id().equals(r.profession)) return r.uuid;
        return null;
    }

    /** Why there can be no show (a message key), or null when the theatre is ready. */
    public static @Nullable Component problem(Level level, Settlement st) {
        BlockPos trunk = trunk(st);
        if (trunk == null) return Component.translatable("message.hearthholm.theatre_none");
        if (bardOf(st) == null) return Component.translatable("message.hearthholm.theatre_need_bard");
        if (seats(level, trunk) < Balance.THEATRE_SEATS_MIN)
            return Component.translatable("message.hearthholm.theatre_need_seats", Balance.THEATRE_SEATS_MIN);
        return null;
    }

    public static long daysUntilNext(Settlement st, long day) {
        if (st.theatreLastDay < 0) return 0;
        return Math.max(0, st.theatreLastDay + Balance.THEATRE_PERIOD_DAYS - day);
    }

    public static @Nullable Show active(@Nullable Settlement st) {
        return st == null ? null : SHOWS.get(st.id);
    }

    /** The show this settler takes part in right now (as cast or audience), or null. */
    public static @Nullable Show showFor(SettlerEntity s) {
        Settlement st = s.settlement();
        Show sh = active(st);
        if (sh == null || sh.finished) return null;
        long t = tod(s.level());
        return t >= GATHER && t < END ? sh : null;
    }

    // ------------------------------------------------------------------------------------------------- controller

    public static void tick(ServerLevel level, Settlement st) {
        long t = tod(level);
        long day = SettlementService.day(level);
        Show sh = SHOWS.get(st.id);
        if (sh != null && (sh.day != day || t >= END || t < ANNOUNCE)) {   // the evening is over (or the night was slept through)
            if (sh.curtainUp && !sh.finished) finish(level, st, sh);
            undress(level, sh);
            SHOWS.remove(st.id);
            sh = null;
        }
        if (st.alarm || st.raid.phase != RaidState.NONE) {
            if (sh != null) {
                undress(level, sh);
                SHOWS.remove(st.id);
            }
            return;
        }
        if (sh == null) {
            if (t >= ANNOUNCE && t < CURTAIN && daysUntilNext(st, day) == 0 && problem(level, st) == null) start(level, st, day);
            return;
        }
        if (sh.finished) return;
        BlockPos trunk = trunk(st);
        SettlerEntity bard = entity(level, sh.bard);
        if (trunk == null || bard == null) {
            undress(level, sh);
            SHOWS.remove(st.id);
            return;
        }
        sh.trunk = trunk;
        if (t < CURTAIN) return;
        TheatrePlays.Play play = sh.playDef();
        if (!sh.curtainUp) {
            sh.curtainUp = true;
            SettlementService.notify(level, st, Component.translatable("message.hearthholm.theatre_curtain_up", play.title(),
                    nameOf(level, sh.actorA), nameOf(level, sh.actorB)).withStyle(ChatFormatting.GOLD));
            level.playSound(null, trunk, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.NEUTRAL, 1f, 1f);
        }
        int line = (int) ((t - CURTAIN) / Math.max(20, Balance.THEATRE_LINE_TICKS));
        if (line < TheatrePlays.LINES) {
            if (line != sh.lastLine) {
                sh.lastLine = line;
                speak(level, st, sh, play, line, trunk);
            }
            return;
        }
        long applauseEnd = CURTAIN + (long) TheatrePlays.LINES * Math.max(20, Balance.THEATRE_LINE_TICKS) + APPLAUSE_TICKS;
        applause(level, st, sh, trunk, t >= applauseEnd);
    }

    private static void start(ServerLevel level, Settlement st, long day) {
        UUID bard = bardOf(st);
        if (bard == null || entity(level, bard) == null) return;
        List<SettlerEntity> pool = new ArrayList<>();
        for (ResidentRecord r : st.residents) {
            SettlerEntity e = entity(level, r.uuid);
            if (e == null || r.uuid.equals(bard) || e.isChild() || e.isLeaving() || !e.hasArrived() || e.inParty()
                    || e.profession() == Professions.INNKEEPER || !Tavern.offDuty(e)) continue;
            pool.add(e);
        }
        if (pool.size() < 2) return;
        Random rnd = new Random(st.id.getLeastSignificantBits() ^ day * 31L);
        Collections.shuffle(pool, rnd);
        pool.sort(Comparator.comparingLong(e -> LAST_CAST.getOrDefault(e.getUUID(), -1L)));   // who has not acted for longest goes first
        Show sh = new Show(Math.floorMod(st.theatrePlay, TheatrePlays.ALL.size()), day, bard, pool.get(0).getUUID(), pool.get(1).getUUID());
        LAST_CAST.put(sh.actorA, day);
        LAST_CAST.put(sh.actorB, day);
        SHOWS.put(st.id, sh);
        SettlementService.notify(level, st, Component.translatable("message.hearthholm.theatre_tonight", st.displayName(), sh.playDef().title())
                .withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static void speak(ServerLevel level, Settlement st, Show sh, TheatrePlays.Play play, int line, BlockPos trunk) {
        int role = play.roles()[line];
        UUID who = role == 0 ? sh.bard : role == 1 ? sh.actorA : sh.actorB;
        SettlerEntity sp = entity(level, who);
        for (UUID other : new UUID[]{sh.bard, sh.actorA, sh.actorB}) {   // a new line ends the previous speaker's
            SettlerEntity o = other.equals(who) ? null : entity(level, other);
            if (o != null && o.hasBubble()) o.showBubble(Component.empty(), 1);
        }
        if (sp != null) {
            sp.showBubble(play.line(line).copy().withStyle(role == 0 ? ChatFormatting.GOLD : ChatFormatting.WHITE),
                    Math.max(20, Balance.THEATRE_LINE_TICKS) + 10);
            sp.swingArm(InteractionHand.MAIN_HAND);
            if (role == 0) level.playSound(null, sp.blockPosition(), SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.NEUTRAL, 0.6f,
                    0.8f + line * 0.04f);
        }
        if (line % 3 == 2) {   // the audience reacts now and then
            for (SettlerEntity w : watchers(level, st, sh, trunk)) {
                if (level.getRandom().nextInt(4) == 0 && Social.say(w, "theatre_watch", 3)) break;
            }
        }
    }

    private static void applause(ServerLevel level, Settlement st, Show sh, BlockPos trunk, boolean done) {
        List<SettlerEntity> watchers = watchers(level, st, sh, trunk);
        if (!done) {
            for (SettlerEntity w : watchers) {
                if (level.getRandom().nextInt(3) == 0) Social.say(w, "theatre_applause", 99);
                if (level.getRandom().nextInt(2) == 0) w.swingArm(InteractionHand.MAIN_HAND);
            }
            for (UUID a : new UUID[]{sh.actorA, sh.actorB}) {
                SettlerEntity e = entity(level, a);
                if (e != null && level.getRandom().nextInt(3) == 0) Social.say(e, "theatre_bow", 99);
            }
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, trunk.getX() + 0.5, trunk.getY() + 2.0, trunk.getZ() + 0.5, 6, 2.5, 0.6, 1.2, 0.0);
            level.playSound(null, trunk, SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 0.6f, 1.1f + level.getRandom().nextFloat() * 0.3f);
            return;
        }
        finish(level, st, sh);
    }

    private static void finish(ServerLevel level, Settlement st, Show sh) {
        if (sh.finished) return;
        sh.finished = true;
        BlockPos trunk = trunk(st) != null ? trunk(st) : sh.trunk;
        List<SettlerEntity> watchers = trunk == null ? List.of() : watchers(level, st, sh, trunk);
        for (SettlerEntity w : watchers) w.addThought("theatre", Balance.THEATRE_MOOD, 24000);
        for (UUID a : new UUID[]{sh.actorA, sh.actorB}) {
            SettlerEntity e = entity(level, a);
            if (e != null) {
                e.addThought("theatre_star", Balance.THEATRE_STAR_MOOD, 24000);
                e.gainXp(3);
            }
        }
        SettlerEntity bard = entity(level, sh.bard);
        if (bard != null) bard.gainXp(5);
        int renown = Balance.THEATRE_RENOWN + Math.min(10, watchers.size());
        st.addRenown(renown);
        st.count("theatre_shows", 1);
        TheatrePlays.Play play = sh.playDef();
        Memorials.recordEvent(level, st, ChronicleEntry.KIND_THEATRE,
                Component.translatable("chronicle.hearthholm.theatre", play.title(), nameOf(level, sh.actorA), nameOf(level, sh.actorB), watchers.size()),
                null, bard != null ? bard.getName().getString() : "", play.titleKey());
        SettlementService.notify(level, st, Component.translatable("message.hearthholm.theatre_done", play.title(), watchers.size(), renown)
                .withStyle(ChatFormatting.GOLD));
        st.theatreLastDay = sh.day;
        st.theatrePlay = Math.floorMod(sh.play + 1, TheatrePlays.ALL.size());
        undress(level, sh);
        SettlementService.manager(level).setDirty();
    }

    /** Residents of the town at the show: near the stage, not on it. */
    public static List<SettlerEntity> watchers(ServerLevel level, Settlement st, Show sh, BlockPos trunk) {
        List<SettlerEntity> out = new ArrayList<>();
        for (SettlerEntity e : level.getEntitiesOfClass(SettlerEntity.class, new AABB(trunk).inflate(WATCH_RADIUS, 4, WATCH_RADIUS),
                x -> x.isAlive() && st.id.equals(x.settlementId()))) {
            if (sh.roleOf(e.getUUID()) < 0) out.add(e);
        }
        return out;
    }

    private static void undress(ServerLevel level, Show sh) {
        for (UUID a : new UUID[]{sh.actorA, sh.actorB}) {
            SettlerEntity e = entity(level, a);
            if (e != null && e.costume() != 0) e.setCostume(0);
        }
    }

    private static @Nullable SettlerEntity entity(ServerLevel level, UUID id) {
        return level.getEntity(id) instanceof SettlerEntity e && e.isAlive() ? e : null;
    }

    private static Component nameOf(ServerLevel level, UUID id) {
        SettlerEntity e = entity(level, id);
        return e != null ? e.getName() : Component.literal("?");
    }

    // ----------------------------------------------------------------------------------------- player info (trunk)

    /** Right-click on the costume trunk: seats, the next play and when, or what is missing. */
    public static void describe(ServerPlayer player, Settlement st) {
        ServerLevel level = player.level();
        BlockPos trunk = trunk(st);
        int seats = trunk == null ? 0 : seats(level, trunk);
        long day = SettlementService.day(level);
        Component p = problem(level, st);
        Component state = p != null ? p.copy().withStyle(ChatFormatting.RED) : Component.translatable("message.hearthholm.theatre_ready");
        Show sh = active(st);
        TheatrePlays.Play next = sh != null && !sh.finished ? sh.playDef() : TheatrePlays.get(st.theatrePlay);
        long days = daysUntilNext(st, day);
        boolean tonight = sh != null && !sh.finished || days == 0 && tod(level) < CURTAIN;
        player.sendSystemMessage(Component.translatable(tonight ? "message.hearthholm.theatre_info_tonight" : "message.hearthholm.theatre_info",
                seats, Balance.THEATRE_SEATS_MIN, next.title(), Math.max(1, days), state).withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    /** Settlers sitting in the theatre leave their seat when the activity ends (shared helper for the activity). */
    public static void standUp(SettlerEntity s) {
        if (s.getVehicle() instanceof SeatEntity) s.stopRiding();
    }
}
