package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wave F1: persistent state of the seasonal festival of the current day, stored in {@code Extra3} under {@code "festival"}.
 * Every field is optional, so saves from before F1 load with an idle state. The temporary decorations are listed here
 * so that they are removed even after a reload (nothing is ever left behind in the world).
 */
public final class FestivalState {
    public static final int NONE = 0, PREP = 1, ACTIVE = 2, FEAST = 3, DONE = 4, CANCELLED = 5;

    /** One temporary block: where it stands and which block it is (only a block that is still the same one gets removed). */
    public record Deco(BlockPos pos, String block) {
        public static final Codec<Deco> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(Deco::pos),
                Codec.STRING.fieldOf("block").forGetter(Deco::block)
        ).apply(i, Deco::new));
    }

    /** "sowing", "games", "harvest", "hearth" or "" while nothing is going on. */
    public String type = "";
    /** Game day of the festival (-1 = none). */
    public long day = -1L;
    public int phase = NONE;
    /** The festival day that was already announced one day ahead. */
    public long announced = -1L;
    public int attended;
    public long raceStart = -1L, raceEnd = -1L;
    public UUID raceWinner;
    public int contestPoints;
    public final List<String> contestKinds = new ArrayList<>();
    /** Harvest counter ({@code stats.crops}) at the start of the season and the day it was taken (the farmers' output counts for the contest). */
    public int cropsSnap;
    public long cropsSnapDay = -1L;
    public final List<Deco> decor = new ArrayList<>();
    public BlockPos bellPos;

    public FestivalState() {}

    public boolean running() {
        return phase >= PREP && phase <= FEAST;
    }

    /** Residents gather and the contests run. */
    public boolean gathering() {
        return phase == ACTIVE || phase == FEAST;
    }

    public boolean raceRunning() {
        return raceStart >= 0 && raceEnd < 0;
    }

    /** Forgets everything about the festival of the previous day (decorations must already be gone). */
    public void reset() {
        type = "";
        day = -1L;
        phase = NONE;
        attended = 0;
        raceStart = -1L;
        raceEnd = -1L;
        raceWinner = null;
        contestPoints = 0;
        contestKinds.clear();
        bellPos = null;
    }

    public static final Codec<FestivalState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.optionalFieldOf("type", "").forGetter(f -> f.type),
            Codec.LONG.optionalFieldOf("day", -1L).forGetter(f -> f.day),
            Codec.INT.optionalFieldOf("phase", NONE).forGetter(f -> f.phase),
            Codec.LONG.optionalFieldOf("announced", -1L).forGetter(f -> f.announced),
            Codec.INT.optionalFieldOf("attended", 0).forGetter(f -> f.attended),
            Codec.LONG.optionalFieldOf("race_start", -1L).forGetter(f -> f.raceStart),
            Codec.LONG.optionalFieldOf("race_end", -1L).forGetter(f -> f.raceEnd),
            UUIDUtil.CODEC.listOf().optionalFieldOf("race_winner", List.of()).forGetter(f -> f.raceWinner == null ? List.of() : List.of(f.raceWinner)),
            Codec.INT.optionalFieldOf("contest_points", 0).forGetter(f -> f.contestPoints),
            Codec.STRING.listOf().optionalFieldOf("contest_kinds", List.of()).forGetter(f -> List.copyOf(f.contestKinds)),
            Codec.INT.optionalFieldOf("crops_snap", 0).forGetter(f -> f.cropsSnap),
            Codec.LONG.optionalFieldOf("crops_snap_day", -1L).forGetter(f -> f.cropsSnapDay),
            Deco.CODEC.listOf().optionalFieldOf("decor", List.of()).forGetter(f -> List.copyOf(f.decor)),
            BlockPos.CODEC.listOf().optionalFieldOf("bell", List.of()).forGetter(f -> f.bellPos == null ? List.of() : List.of(f.bellPos))
    ).apply(i, (type, day, phase, announced, attended, rs, re, winner, pts, kinds, snap, snapDay, decor, bell) -> {
        FestivalState f = new FestivalState();
        f.type = type;
        f.day = day;
        f.phase = phase;
        f.announced = announced;
        f.attended = attended;
        f.raceStart = rs;
        f.raceEnd = re;
        f.raceWinner = winner.isEmpty() ? null : winner.getFirst();
        f.contestPoints = pts;
        f.contestKinds.addAll(kinds);
        f.cropsSnap = snap;
        f.cropsSnapDay = snapDay;
        f.decor.addAll(decor);
        f.bellPos = bell.isEmpty() ? null : bell.getFirst();
        return f;
    }));
}
