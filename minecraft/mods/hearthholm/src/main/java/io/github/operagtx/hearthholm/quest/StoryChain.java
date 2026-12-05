package io.github.operagtx.hearthholm.quest;

import io.github.operagtx.hearthholm.block.ExpeditionTableBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.ashborn.AshChieftainEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.expedition.Expedition;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.ThreatConfig;
import io.github.operagtx.hearthholm.threat.Threats;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave N6: the main story "Пепел над Хартхольмом" - four chapters that follow the settlement tiers and end with a war-horn party
 * assault on the Ash Chieftain's lair. This class is the only entry point: existing code calls the one-line {@code on*} hooks
 * (kills, raids, rifts, expeditions, tier, table) and {@link #tick} once per second; nothing here scans the world.
 * The state lives in {@link Settlement#story} ({@link StoryState}); presentation, rewards and the Town Hall data are in {@link StoryUi},
 * the lair building and the final fight in {@link AshLair}.
 */
public final class StoryChain {
    /** {@link StoryState#counters} indices: chapter I. */
    public static final int C_RAID = 0, C_KILLS = 1, C_SIGILS = 2, C_FALLBACK = 3, C_PITY = 4;
    /** Chapter II (rifts closed, compass delivered) and chapter III (map brought home). */
    public static final int C_RIFTS = 0, C_COMPASS = 2, C_MAP = 1;
    /** Stages: 1 = the chapter runs; chapter II: 2 = waiting for a herbalist, 3 = studying the shard; chapter IV: 2 = fight, 3 = lost (leftovers vanish soon). */
    public static final int S_ACTIVE = 1, S_NEED_HERBALIST = 2, S_STUDYING = 3, S_ENCOUNTER = 2, S_LOSING = 3;
    /** The expedition destination that is on the board only while chapter III runs. */
    public static final String ASH_SCAR = "ash_scar";
    private static final long DAY = 24000L;

    private StoryChain() {}

    // ---- hooks (one line each at the call site) ---------------------------------------------------------

    /** An Ashborn died ({@code AshbornEntity#die}): chapter I counts kills near the settlement, chapter IV watches for the chieftain. */
    public static void onAshbornKilled(ServerLevel level, AshbornEntity e, @Nullable Entity killer) {
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            StoryState st = s.story;
            if (!s.dimension.equals(level.dimension())) continue;
            if (st.chapter == 1 && st.stage == S_ACTIVE && st.counters[C_KILLS] < Balance.STORY_KILLS && near(s, e.blockPosition(), s.radius() + 32)) {
                st.counters[C_KILLS]++;
                StoryUi.progress(level, s, "ch1.obj1", Math.min(st.counters[C_KILLS], Balance.STORY_KILLS), Balance.STORY_KILLS);
                dirty(level);
                checkChapter1(level, s);
            } else if (st.chapter == 4 && st.chieftainAlive && e instanceof AshChieftainEntity && st.spawned.contains(e.getUUID())) {
                AshLair.onChieftainDied(level, s, killer);
            }
        }
    }

    /** A raid ended in victory ({@code Threats.endRaid}). */
    public static void onRaidRepelled(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        if (st.chapter != 1 || st.stage != S_ACTIVE || st.counters[C_RAID] == 1) return;
        st.counters[C_RAID] = 1;
        StoryUi.progress(level, s, "ch1.obj1", Balance.STORY_KILLS, Balance.STORY_KILLS);
        dirty(level);
        checkChapter1(level, s);
    }

    /** A rift was closed with a reward ({@code Threats.closeRift}); chapter II counts them. */
    public static void onRiftDestroyed(ServerLevel level, Settlement s, BlockPos core, @Nullable Entity by) {
        StoryState st = s.story;
        if (st.chapter != 2 || st.stage != S_ACTIVE) return;
        st.counters[C_RIFTS]++;
        st.timer = level.getGameTime() + Balance.STORY_RIFT_FALLBACK_DAYS * DAY;
        StoryUi.progress(level, s, "ch2.obj1", Math.min(st.counters[C_RIFTS], Balance.STORY_RIFTS), Balance.STORY_RIFTS);
        if (st.counters[C_RIFTS] >= Balance.STORY_RIFTS) {
            st.stage = S_NEED_HERBALIST;
            st.timer = 0;
        }
        dirty(level);
    }

    /** An expedition came home ({@code Expeditions.finishExpedition}): the ash scar party brings the lair map. */
    public static void onExpeditionReturned(ServerLevel level, Settlement s, Expedition exp, int survivors) {
        StoryState st = s.story;
        if (st.chapter != 3 || st.stage != S_ACTIVE || !ASH_SCAR.equals(exp.destination()) || survivors < 1) return;
        BlockPos lair = st.lairPos != null ? st.lairPos : AshLair.choose(level, s);
        st.lairPos = lair;
        st.lairBuilt = false;
        st.counters[C_MAP] = 1;
        StoryUi.give(level, s, new ItemStack(ModItems.LAIR_MAP));
        StoryUi.msg(level, s, "story.hearthholm.msg.map");
        complete(level, s);
    }

    /** The settlement changed its tier ({@code SettlementEvents}); the per-second tick would notice too, this just reacts at once. */
    public static void onTierChanged(ServerLevel level, Settlement s, int tierIndex) {
        tickSettlement(level, s, true);
    }

    /** An expedition table was placed or used: chapter III needs one in the settlement. */
    public static void onTableSeen(ServerLevel level, Settlement s, BlockPos pos) {
        if (pos.equals(s.story.tablePos)) return;
        s.story.tablePos = pos.immutable();
        dirty(level);
    }

    /** Entity load: leftovers of a finished or lost lair fight vanish (they carry {@link AshLair#TAG}). */
    public static void onEntityLoad(Entity e) {
        if (e.entityTags().isEmpty() || !e.entityTags().contains(AshLair.TAG) || !(e.level() instanceof ServerLevel level)) return;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (s.story.stage == S_ENCOUNTER && s.story.chapter == 4 && s.story.spawned.contains(e.getUUID())) return;
        }
        level.getServer().execute(e::discard);
    }

    /** The finale pauses raids for a few days ({@code Threats.tick}). */
    public static boolean raidsPaused(Settlement s, long day) {
        return day < s.story.pauseUntilDay;
    }

    /** Whether the expedition board offers the special chapter III destination right now. */
    public static boolean offersDestination(Settlement s, String id) {
        return ASH_SCAR.equals(id) && s.story.chapter == 3 && s.story.stage == S_ACTIVE;
    }

    /** The board of the settlement as shown to the player: the stored three, with the last slot swapped for the ash scar while chapter III runs. */
    public static List<String> boardDestinations(Settlement s) {
        List<String> out = new ArrayList<>(s.expeditionDestinations);
        io.github.operagtx.hearthholm.town.port.Harbor.decorateBoard(s, out);   // wave T4: a sea destination while the harbour stands
        if (offersDestination(s, ASH_SCAR) && !out.contains(ASH_SCAR)) {
            if (out.size() >= 3) out.set(out.size() - 1, ASH_SCAR);
            else out.add(ASH_SCAR);
        }
        return out;
    }

    /** Server stop / test hook: in-memory story caches (trails, hints) are forgotten. */
    public static void reset() {
        StoryUi.reset();
        AshLair.reset();
    }

    // ---- the per-second tick ---------------------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        StoryUi.tickTrails(server);
        for (Settlement s : SettlementManager.get(server).all()) {
            ServerLevel level = server.getLevel(s.dimension);
            if (level != null && !io.github.operagtx.hearthholm.settlement.Dormancy.asleep(s)) tickSettlement(level, s, level.isLoaded(s.center));
        }
    }

    /** {@code home}: the town hall's chunk is loaded. The lair is 300+ blocks from it, so the chapter IV fight is ticked even when the hall is far away. */
    static void tickSettlement(ServerLevel level, Settlement s, boolean home) {
        StoryState st = s.story;
        if (home) StoryUi.flushDue(level, s);
        if (st.finished()) {
            AshLair.tickCleanup(level, s);
            return;
        }
        if (!home) {
            if (st.chapter == 4 && st.stage >= S_ACTIVE) AshLair.tick(level, s);
            return;
        }
        int tier = s.tier().index();
        if (st.chapter == 0) {
            if (tier < StoryChapter.CH1.minTier()) return;
            st.enter(1);
            dirty(level);
        }
        StoryChapter ch = st.chapterEnum();
        if (st.stage == StoryState.ST_WAIT) {
            if (tier < ch.minTier() || level.getGameTime() < st.timer || (ch == StoryChapter.CH3 && !tableValid(level, s))) return;
            activate(level, s, ch);
        }
        switch (ch) {
            case CH1 -> tickChapter1(level, s);
            case CH2 -> tickChapter2(level, s);
            case CH3 -> tableValid(level, s);
            case CH4 -> AshLair.tick(level, s);
            default -> {}
        }
    }

    private static void activate(ServerLevel level, Settlement s, StoryChapter ch) {
        StoryState st = s.story;
        st.stage = S_ACTIVE;
        long now = level.getGameTime();
        if (ch == StoryChapter.CH1) st.timer = now + Balance.STORY_RAID_FALLBACK_DAYS * DAY;
        if (ch == StoryChapter.CH2) st.timer = now + Balance.STORY_RIFT_FALLBACK_DAYS * DAY;
        StoryUi.chapterStarted(level, s, ch);
        dirty(level);
    }

    /** Moves on after the current chapter's objectives are done: rewards, announcement, next chapter (waits for its own requirements). */
    static void complete(ServerLevel level, Settlement s) {
        complete(level, s, null);
    }

    /** {@code actor}: the player who finished it (gets the personal reward of the finale), may be null. */
    static void complete(ServerLevel level, Settlement s, @Nullable ServerPlayer actor) {
        StoryState st = s.story;
        StoryChapter ch = st.chapterEnum();
        StoryUi.chapterFinished(level, s, ch, actor);
        st.enter(ch.number() + 1);
        st.timer = level.getGameTime() + (ch == StoryChapter.CH4 ? Balance.STORY_DESPAWN_TICKS : 200);   // finale guards linger 60s; next chapter title waits 10s
        dirty(level);
    }

    // ---- chapter I: Дым на горизонте -------------------------------------------------------------------------

    private static boolean chapter1Fight(StoryState st) {
        return st.counters[C_RAID] == 1 || st.counters[C_KILLS] >= Balance.STORY_KILLS || !ThreatConfig.raids;
    }

    /** The sigils objective; with raids switched off in the config no Ashborn ever appears to drop one, so the objective is waived (otherwise the story would be stuck forever). */
    public static boolean sigilsDone(StoryState st) {
        return st.counters[C_SIGILS] >= Balance.STORY_SIGILS || !ThreatConfig.raids;
    }

    static void checkChapter1(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        if (st.chapter == 1 && st.stage == S_ACTIVE && chapter1Fight(st) && sigilsDone(st)) complete(level, s);
    }

    /**
     * Does the Ashborn that just died at {@code at} drop an ash sigil? {@code roll} = 0..99 against {@link Balance#STORY_SIGIL_DROP_PERCENT}; while chapter I runs
     * near a settlement, every {@link Balance#STORY_SIGIL_PITY}-th miss in a row turns into a drop, so a hamlet never waits for many raids because of bad luck.
     */
    public static boolean rollSigil(ServerLevel level, BlockPos at, int roll) {
        boolean drop = roll < Balance.STORY_SIGIL_DROP_PERCENT;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            StoryState st = s.story;
            if (st.chapter != 1 || st.stage != S_ACTIVE || !s.dimension.equals(level.dimension()) || !near(s, at, s.radius() + 32)) continue;
            if (drop) st.counters[C_PITY] = 0;
            else if (++st.counters[C_PITY] >= Balance.STORY_SIGIL_PITY) {
                drop = true;
                st.counters[C_PITY] = 0;
            }
            dirty(level);
        }
        return drop;
    }

    private static void tickChapter1(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        long now = level.getGameTime();
        if (!chapter1Fight(st) && st.counters[C_FALLBACK] == 0 && st.timer > 0 && now >= st.timer && s.raid.phase == RaidState.NONE) {
            st.counters[C_FALLBACK] = 1;
            Threats.forceRaid(level, s, Balance.STORY_KILLS / 2, Threats.WARNING_TICKS);   // a small raid: the scout was right
            StoryUi.msg(level, s, "story.hearthholm.msg.fallback_raid");
            dirty(level);
        }
        checkChapter1(level, s);
    }

    // ---- chapter II: Корни разлома -----------------------------------------------------------------------------

    static boolean hasHerbalist(Settlement s) {
        for (ResidentRecord r : s.residents) if (!r.isAway() && r.profession.equals(Professions.HEALER.id())) return true;
        return false;
    }

    private static void tickChapter2(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        long now = level.getGameTime();
        switch (st.stage) {
            case S_ACTIVE -> {
                if (st.counters[C_RIFTS] >= Balance.STORY_RIFTS) {
                    st.stage = S_NEED_HERBALIST;
                    dirty(level);
                } else if (s.rift.open()) {
                    if (st.timer - now < Balance.STORY_RIFT_FALLBACK_DAYS * DAY - 1200) { st.timer = now + Balance.STORY_RIFT_FALLBACK_DAYS * DAY; dirty(level); }
                } else if (st.timer > 0 && now >= st.timer && Threats.openStoryRift(level, s)) {
                    st.timer = now + Balance.STORY_RIFT_FALLBACK_DAYS * DAY;
                    StoryUi.msg(level, s, "story.hearthholm.msg.fallback_rift");
                    dirty(level);
                }
            }
            case S_NEED_HERBALIST -> {
                if (hasHerbalist(s)) {
                    st.stage = S_STUDYING;
                    st.timer = now + Balance.STORY_STUDY_TICKS;
                    StoryUi.msg(level, s, "story.hearthholm.msg.study");
                    dirty(level);
                }
            }
            case S_STUDYING -> {
                if (!hasHerbalist(s)) {
                    st.stage = S_NEED_HERBALIST;
                    dirty(level);
                } else if (now >= st.timer) {
                    st.counters[C_COMPASS] = 1;
                    StoryUi.give(level, s, new ItemStack(ModItems.ASH_SHARD_COMPASS));
                    StoryUi.msg(level, s, "story.hearthholm.msg.compass");
                    complete(level, s);
                }
            }
            default -> {}
        }
    }

    // ---- chapter III: Карта логова -----------------------------------------------------------------------------

    /** True while an expedition table is known to stand; forgets a table that is gone (an unloaded one is assumed to be there). */
    public static boolean tableValid(ServerLevel level, Settlement s) {
        BlockPos p = s.story.tablePos;
        if (p == null) return false;
        if (level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof ExpeditionTableBlock)) {
            s.story.tablePos = null;
            dirty(level);
            return false;
        }
        return true;
    }

    /** Is a ash scar expedition on its way (chapter III objective 1)? */
    static boolean scarUnderway(Settlement s) {
        for (Expedition e : s.expeditions) if (ASH_SCAR.equals(e.destination()) && e.state() != Expedition.STATE_DONE) return true;
        return false;
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private static boolean near(Settlement s, BlockPos p, int r) {
        long dx = p.getX() - s.center.getX(), dz = p.getZ() - s.center.getZ();
        return dx * dx + dz * dz <= (long) r * r;
    }

    static void dirty(ServerLevel level) {
        SettlementService.manager(level).setDirty();
    }

    /** The owner (or the first manager) who is online, for items and personal messages. */
    static @Nullable ServerPlayer firstManager(ServerLevel level, Settlement s) {
        List<ServerPlayer> all = SettlementService.onlineManagers(level, s);
        for (ServerPlayer p : all) if (p.getUUID().equals(s.owner)) return p;
        return all.isEmpty() ? null : all.getFirst();
    }
}
