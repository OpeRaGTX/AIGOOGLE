package io.github.operagtx.hearthholm.quest;

import io.github.operagtx.hearthholm.core.Balance;
import net.minecraft.network.chat.Component;

/**
 * Wave N6: the four chapters of the main story and the finished state. {@link #number()} is what {@link StoryState#chapter} stores.
 * All texts are language keys {@code story.hearthholm.<key>.*} (EN + RU in {@code tools/gen_lang.py}).
 */
public enum StoryChapter {
    NONE(0, "none", 0),
    CH1(1, "ch1", 1),
    CH2(2, "ch2", 2),
    CH3(3, "ch3", 2),
    CH4(4, "ch4", 3),
    FINALE_DONE(5, "done", 3);

    private final int number;
    private final String key;
    private final int minTier;

    StoryChapter(int number, String key, int minTier) {
        this.number = number;
        this.key = key;
        this.minTier = minTier;
    }

    public int number() { return number; }

    /** Settlement tier index (camp 0, hamlet 1, village 2, town 3) the chapter needs before it starts. */
    public int minTier() { return minTier; }

    public String key() { return key; }

    public static StoryChapter of(int n) {
        for (StoryChapter c : values()) if (c.number == n) return c;
        return NONE;
    }

    public Component title() { return Component.translatable("story.hearthholm." + key + ".title"); }

    public Component desc() { return Component.translatable("story.hearthholm." + key + ".desc"); }

    /** The words of the title/subtitle when the chapter begins. */
    public Component subtitle() { return Component.translatable("story.hearthholm." + key + ".subtitle"); }

    /** Short reward line (renown figure comes from {@link Balance}). */
    public Component reward() {
        return switch (this) {
            case CH1 -> Component.translatable("story.hearthholm.ch1.reward", Balance.STORY_RENOWN_CH1, Balance.STORY_MARKS_CH1);
            case CH2 -> Component.translatable("story.hearthholm.ch2.reward", Balance.STORY_RENOWN_CH2, Balance.STORY_MARKS_CH2);
            case CH3 -> Component.translatable("story.hearthholm.ch3.reward", Balance.STORY_RENOWN_CH3);
            case CH4 -> Component.translatable("story.hearthholm.ch4.reward", Balance.STORY_RENOWN_FINALE, Balance.STORY_RAID_PAUSE_DAYS);
            default -> Component.empty();
        };
    }
}
