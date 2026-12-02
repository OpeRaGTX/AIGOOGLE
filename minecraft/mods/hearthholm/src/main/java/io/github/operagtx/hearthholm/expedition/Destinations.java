package io.github.operagtx.hearthholm.expedition;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Registry of off-world expedition destinations and deterministic 3-slot board rotation.
 */
public final class Destinations {
    private Destinations() {}

    public record Destination(
            String id,
            int danger,
            int durationDays,
            int recommendedPower,
            int minTier,
            Identifier lootTable,
            List<Identifier> favoredProfessions,
            List<String> eventTemplates,
            int color
    ) {
        public Component title() {
            return Component.translatable("expedition.hearthholm.dest." + id);
        }

        public Component summary() {
            return Component.translatable("expedition.hearthholm.dest." + id + ".desc");
        }

        public Component lootHint() {
            return Component.translatable("expedition.hearthholm.dest." + id + ".loot");
        }

        public long durationTicks() {
            return durationDays * 24000L;
        }

        public boolean favors(Identifier prof) {
            return favoredProfessions.contains(prof);
        }
    }

    public static final Destination ABANDONED_MINE = new Destination(
            "abandoned_mine", 1, 1, 30, 0,
            Hearthholm.id("expedition/abandoned_mine"),
            List.of(Professions.MINER.id()),
            List.of("cache", "collapse", "rest", "ambush", "trader"),
            0xFFA6B4C2);

    public static final Destination FOREST_SHRINE = new Destination(
            "forest_shrine", 2, 1, 42, 0,
            Hearthholm.id("expedition/forest_shrine"),
            List.of(Professions.LUMBERJACK.id(), Professions.HEALER.id(), Professions.FARMER.id()),
            List.of("ritual", "cache", "rest", "trader", "ambush"),
            0xFF7FD488);

    public static final Destination ASH_CAMP = new Destination(
            "ash_camp", 3, 2, 62, 0,
            Hearthholm.id("expedition/ash_camp"),
            List.of(Professions.WARRIOR.id(), Professions.ARCHER.id(), Professions.CROSSBOWMAN_ID),
            List.of("ambush", "guardian", "cache", "trap", "rest"),
            0xFFE88652);

    public static final Destination RUINED_FORT = new Destination(
            "ruined_fort", 4, 2, 82, 1,
            Hearthholm.id("expedition/ruined_fort"),
            List.of(Professions.GUARD.id(), Professions.KNIGHT_ID, Professions.CAVALRYMAN_ID, Professions.MASON.id()),
            List.of("guardian", "ambush", "trap", "cache", "trader"),
            0xFFC8A658);

    public static final Destination SUNKEN_CATACOMBS = new Destination(
            "sunken_catacombs", 5, 3, 105, 2,
            Hearthholm.id("expedition/sunken_catacombs"),
            List.of(Professions.KNIGHT_ID, Professions.CAVALRYMAN_ID, Professions.HEALER.id(), Professions.MINER.id()),
            List.of("guardian", "trap", "collapse", "ritual", "cache"),
            0xFF5CE1E6);

    /** Wave N6: the story destination of chapter III - on the board only while that chapter runs ({@code StoryChain.boardDestinations}), never in the random rotation. */
    public static final Destination ASH_SCAR = new Destination(
            "ash_scar", 4, 2, 70, 1,
            Hearthholm.id("expedition/ash_scar"),
            List.of(Professions.WARRIOR.id(), Professions.ARCHER.id(), Professions.GUARD.id(), Professions.KNIGHT_ID),
            List.of("ambush", "guardian", "trap", "cache", "rest"),
            0xFFC24A32);

    /** Wave T4: the sea destinations - one is on the board while the harbour stands ({@code Harbor.decorateBoard}), never in the random rotation. */
    public static final Destination PEARL_SHOALS = new Destination(
            "pearl_shoals", 2, 1, 40, 1,
            Hearthholm.id("expedition/pearl_shoals"),
            List.of(Professions.FISHER.id(), Professions.HEALER.id(), Professions.FARMER.id()),
            List.of("cache", "rest", "trader", "trap", "ambush"),
            0xFF7FE0E6);

    public static final Destination SHIPWRECK = new Destination(
            "shipwreck", 3, 2, 65, 1,
            Hearthholm.id("expedition/shipwreck"),
            List.of(Professions.FISHER.id(), Professions.CARPENTER.id(), Professions.MINER.id()),
            List.of("cache", "collapse", "trap", "guardian", "rest"),
            0xFF5C9EE6);

    public static final Destination SMUGGLERS_ISLE = new Destination(
            "smugglers_isle", 4, 2, 88, 2,
            Hearthholm.id("expedition/smugglers_isle"),
            List.of(Professions.FISHER.id(), Professions.WARRIOR.id(), Professions.ARCHER.id(), Professions.CROSSBOWMAN_ID),
            List.of("ambush", "guardian", "cache", "trader", "trap"),
            0xFFB07CE6);

    private static final List<Destination> ALL = List.of(
            ABANDONED_MINE, FOREST_SHRINE, ASH_CAMP, RUINED_FORT, SUNKEN_CATACOMBS);

    private static final Map<String, Destination> BY_ID = new LinkedHashMap<>();

    static {
        for (Destination d : ALL) BY_ID.put(d.id(), d);
        BY_ID.put(ASH_SCAR.id(), ASH_SCAR);
        for (Destination d : List.of(PEARL_SHOALS, SHIPWRECK, SMUGGLERS_ISLE)) BY_ID.put(d.id(), d);
    }

    public static List<Destination> all() {
        return ALL;
    }

    public static @Nullable Destination byId(String id) {
        return BY_ID.get(id);
    }

    /**
     * Picks 3 distinct destinations deterministically for {@code seed}. Whenever {@code previous}
     * is provided, ensures the rotated set differs from the previous 3-destination board so
     * refreshes every {@code EXPEDITION_REFRESH_DAYS} visibly offer new choices.
     */
    public static List<String> pickBoard(long seed, int settlementTier, List<String> previous) {
        Set<String> prevSet = new HashSet<>(previous);
        for (int attempt = 0; attempt < 16; attempt++) {
            RandomSource rng = RandomSource.create(seed + attempt * 7919L);
            List<Destination> pool = new ArrayList<>(ALL);
            for (int i = pool.size() - 1; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                Destination tmp = pool.get(i);
                pool.set(i, pool.get(j));
                pool.set(j, tmp);
            }
            List<String> chosen = new ArrayList<>(3);
            boolean hasRunnable = false;
            for (Destination d : pool) {
                if (chosen.size() >= 3) break;
                chosen.add(d.id());
                if (d.minTier() <= settlementTier) hasRunnable = true;
            }
            if (!hasRunnable) {
                for (Destination d : ALL) {
                    if (d.minTier() <= settlementTier && !chosen.contains(d.id())) {
                        chosen.set(2, d.id());
                        break;
                    }
                }
            }
            if (prevSet.isEmpty() || !new HashSet<>(chosen).equals(prevSet)) {
                return List.copyOf(chosen);
            }
        }
        List<String> fallback = new ArrayList<>(3);
        for (Destination d : ALL) {
            if (fallback.size() < 3 && !prevSet.contains(d.id())) fallback.add(d.id());
        }
        for (Destination d : ALL) {
            if (fallback.size() < 3 && !fallback.contains(d.id())) fallback.add(d.id());
        }
        return List.copyOf(fallback);
    }
}
