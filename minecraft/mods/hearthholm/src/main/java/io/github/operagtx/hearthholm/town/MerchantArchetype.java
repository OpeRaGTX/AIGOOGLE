package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Specialization of a visiting caravan trader or fair street vendor.
 * Determines 60% of the caravan's rotating offers (70% for fair street vendors) and never repeats twice in a row.
 */
public enum MerchantArchetype {
    FARMER("farmer"),
    BUILDER("builder"),
    ARMORER("armorer"),
    CURIOSITY("curiosity"),
    GROCER("grocer");

    private final String key;

    MerchantArchetype(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public Component label() {
        return Component.translatable("merchant.hearthholm." + key);
    }

    public static @Nullable MerchantArchetype byKey(@Nullable String key) {
        if (key == null || key.isEmpty()) return null;
        for (MerchantArchetype a : values()) {
            if (a.key.equals(key)) return a;
        }
        return null;
    }

    /** Deterministically picks an archetype from {@code seed}, strictly excluding {@code previous} when non-null. */
    public static MerchantArchetype pick(int seed, @Nullable MerchantArchetype previous) {
        MerchantArchetype[] all = values();
        List<MerchantArchetype> pool = new ArrayList<>(all.length);
        for (MerchantArchetype a : all) {
            if (a != previous) pool.add(a);
        }
        Random r = new Random(seed * 6364136223846793005L + 1442695040888963407L);
        return pool.get(r.nextInt(pool.size()));
    }

    public static @Nullable MerchantArchetype lastRecorded(Settlement s) {
        int idx = s.stats.getOrDefault("last_archetype", -1);
        MerchantArchetype[] all = values();
        return idx >= 0 && idx < all.length ? all[idx] : null;
    }

    /** Chooses the archetype for a caravan visit with {@code seed}, avoiding back-to-back repeats, and persists it in {@code s.stats}. */
    public static MerchantArchetype chooseAndRecord(Settlement s, int seed) {
        MerchantArchetype prev = lastRecorded(s);
        MerchantArchetype chosen = pick(seed, prev);
        s.stats.put("last_archetype", chosen.ordinal());
        s.stats.put("caravan_arch_seed", seed);
        return chosen;
    }

    /** Returns the active visit's archetype (using recorded choice if the seed matches, else deterministic from {@code caravanSeed}). */
    public static MerchantArchetype current(Settlement s) {
        if (s.stats.getOrDefault("caravan_arch_seed", Integer.MIN_VALUE) == s.civic.caravanSeed) {
            MerchantArchetype rec = lastRecorded(s);
            if (rec != null) return rec;
        }
        return pick(s.civic.caravanSeed, null);
    }

    /** Deterministic preview of the next caravan visit's archetype (guaranteed distinct from {@link #lastRecorded(Settlement)}). */
    public static MerchantArchetype previewNext(Settlement s) {
        int nextSeed = s.stats.getOrDefault("caravan_next_seed", 0);
        if (nextSeed == 0) {
            nextSeed = deriveNextSeed(s);
            s.stats.put("caravan_next_seed", nextSeed);
        }
        return pick(nextSeed, lastRecorded(s));
    }

    public static int consumeNextSeed(Settlement s, int fallbackSeed) {
        int nextSeed = s.stats.getOrDefault("caravan_next_seed", 0);
        if (nextSeed == 0) nextSeed = fallbackSeed;
        int following = nextSeed * 1664525 + 1013904223;
        if (following == 0) following = 1;
        s.stats.put("caravan_next_seed", following);
        return nextSeed;
    }

    private static int deriveNextSeed(Settlement s) {
        long h = s.id.getLeastSignificantBits() ^ s.id.getMostSignificantBits() ^ (s.civic.lastCaravan * 31L);
        int seed = (int) (h ^ (h >>> 32));
        return seed == 0 ? 13579 : seed;
    }

    /** Picks a distinct archetype for fair street vendor {@code vendorIndex} that differs from {@code main}. */
    public static MerchantArchetype forFairVendor(MerchantArchetype main, int vendorIndex, long fairSeed) {
        List<MerchantArchetype> others = new ArrayList<>(values().length - 1);
        for (MerchantArchetype a : values()) {
            if (a != main) others.add(a);
        }
        Collections.shuffle(others, new Random(fairSeed * 31L + 7919L));
        return others.get(Math.floorMod(vendorIndex, others.size()));
    }
}
