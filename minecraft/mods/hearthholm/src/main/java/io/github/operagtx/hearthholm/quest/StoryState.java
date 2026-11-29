package io.github.operagtx.hearthholm.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Wave N6: the main story ("Пепел над Хартхольмом") of one settlement. Saved in {@code Settlement.Extra3} under the optional field
 * {@code story}; every field has a default, so old saves load as "not started". {@code chapter}: 0 = not started, 1..4 = chapter I..IV
 * (the chapter is unlocked; {@link #stage} 0 = waiting for its requirements), 5 = finished ({@link StoryChapter#FINALE_DONE}).
 */
public final class StoryState {
    /** Chapter 4 stages (chapter 1..3 use their own, see {@link StoryChain}). */
    public static final int ST_WAIT = 0, ST_ACTIVE = 1;
    public static final int COUNTERS = 8;

    public static final Codec<StoryState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("chapter", 0).forGetter(s -> s.chapter),
            Codec.INT.optionalFieldOf("stage", 0).forGetter(s -> s.stage),
            Codec.INT.listOf().optionalFieldOf("counters", List.of()).forGetter(s -> toList(s.counters)),
            BlockPos.CODEC.optionalFieldOf("lair").forGetter(s -> Optional.ofNullable(s.lairPos)),
            Codec.LONG.optionalFieldOf("retry_after", 0L).forGetter(s -> s.retryAfter),
            Codec.BOOL.optionalFieldOf("chieftain_alive", false).forGetter(s -> s.chieftainAlive),
            UUIDUtil.CODEC.listOf().optionalFieldOf("spawned", List.of()).forGetter(s -> List.copyOf(s.spawned)),
            Codec.LONG.optionalFieldOf("timer", 0L).forGetter(s -> s.timer),
            Codec.BOOL.optionalFieldOf("lair_built", false).forGetter(s -> s.lairBuilt),
            BlockPos.CODEC.optionalFieldOf("table").forGetter(s -> Optional.ofNullable(s.tablePos)),
            UUIDUtil.CODEC.optionalFieldOf("leader").forGetter(s -> Optional.ofNullable(s.leader)),
            Codec.LONG.optionalFieldOf("pause_until_day", -1L).forGetter(s -> s.pauseUntilDay)
    ).apply(i, (chapter, stage, counters, lair, retry, alive, spawned, timer, built, table, leader, pause) -> {
        StoryState s = new StoryState();
        s.chapter = Math.max(0, Math.min(StoryChapter.FINALE_DONE.number(), chapter));
        s.stage = Math.max(0, stage);
        for (int k = 0; k < Math.min(COUNTERS, counters.size()); k++) s.counters[k] = counters.get(k);
        s.lairPos = lair.orElse(null);
        s.retryAfter = retry;
        s.chieftainAlive = alive;
        s.spawned.addAll(spawned);
        s.timer = timer;
        s.lairBuilt = built;
        s.tablePos = table.orElse(null);
        s.leader = leader.orElse(null);
        s.pauseUntilDay = pause;
        return s;
    }));

    public int chapter;
    public int stage;
    /** Per-chapter progress numbers (indices named in {@link StoryChain}). */
    public final int[] counters = new int[COUNTERS];
    public @Nullable BlockPos lairPos;
    /** Game time before which the lair encounter cannot start again after a lost fight. */
    public long retryAfter;
    public boolean chieftainAlive;
    /** UUIDs of everything the encounter spawned (the chieftain first): saved so a restart can clean up. */
    public final List<UUID> spawned = new ArrayList<>();
    /** Chapter timer (fallback raid / fallback rift / herbalist study / despawn after a lost fight), game time; 0 = none. */
    public long timer;
    public boolean lairBuilt;
    /** The settlement's expedition table (registered when it is placed or first used). */
    public @Nullable BlockPos tablePos;
    /** The player who led the party into the lair (the encounter is lost when he dies or leaves). */
    public @Nullable UUID leader;
    /** Raids do not start before this overworld day (-1 = no pause); set by the finale. */
    public long pauseUntilDay = -1;

    private static List<Integer> toList(int[] a) {
        List<Integer> l = new ArrayList<>(a.length);
        for (int v : a) l.add(v);
        return l;
    }

    public StoryChapter chapterEnum() {
        return StoryChapter.of(chapter);
    }

    public boolean started() {
        return chapter > 0;
    }

    public boolean finished() {
        return chapter >= StoryChapter.FINALE_DONE.number();
    }

    /** Chapter changes: counters, timer and stage start fresh (the lair, table, pause and title persist). */
    public void enter(int newChapter) {
        chapter = newChapter;
        stage = ST_WAIT;
        java.util.Arrays.fill(counters, 0);
        timer = 0;
    }
}
