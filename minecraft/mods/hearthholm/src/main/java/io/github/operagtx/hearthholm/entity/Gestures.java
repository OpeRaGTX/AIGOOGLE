package io.github.operagtx.hearthholm.entity;

/**
 * Wave VIS5: body language that goes with a speech bubble (animated by the client model while the settler stands).
 * Chosen from the bubble's situation by {@link #forSituation}; synced, never saved.
 */
public enum Gestures {
    NONE,
    /** Right hand raised high, waving: greetings. */
    WAVE,
    /** Both forearms moving in turn: chat, work talk, most lines. */
    TALK,
    /** Both arms up with a little bounce: festival, level up, a tasty meal. */
    CHEER,
    /** Fists on the hips, head shaking: a quarrel. */
    ANGRY,
    /** Head down, arms hanging inward: hunger, no bed, rain. */
    SAD;

    public static Gestures byId(int id) {
        Gestures[] all = values();
        return id <= 0 || id >= all.length ? NONE : all[id];
    }

    public static Gestures forSituation(String situation) {
        if (situation.startsWith("greet")) return WAVE;
        if (situation.equals("quarrel")) return ANGRY;
        if (situation.equals("festival") || situation.equals("levelup") || situation.equals("tasty")) return CHEER;
        if (situation.equals("hungry") || situation.equals("no_bed") || situation.equals("rain") || situation.equals("cold")) return SAD;
        return TALK;
    }

    /** How long the gesture lasts in ticks (a wave is short, the rest follow most of the bubble). */
    public int ticks(int bubbleTicks) {
        return switch (this) {
            case WAVE -> 50;
            case CHEER -> 60;
            default -> Math.min(bubbleTicks, 90);
        };
    }
}
