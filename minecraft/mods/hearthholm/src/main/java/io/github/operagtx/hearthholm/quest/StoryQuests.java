package io.github.operagtx.hearthholm.quest;

import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Map;

public final class StoryQuests {
    public static final String MASTERS_PICKAXE_ID = "masters_pickaxe";
    public static final String WOLF_MADNESS_ID = "wolf_madness";

    public static final Quest MASTERS_PICKAXE = new Quest(
            MASTERS_PICKAXE_ID,
            Component.translatable("quest.hearthholm.masters_pickaxe.title"),
            Component.translatable("quest.hearthholm.masters_pickaxe.desc"),
            Component.translatable("quest.hearthholm.masters_pickaxe.reward"),
            3,
            true,
            0
    );

    public static final Quest WOLF_MADNESS = new Quest(
            WOLF_MADNESS_ID,
            Component.translatable("quest.hearthholm.wolf_madness.title"),
            Component.translatable("quest.hearthholm.wolf_madness.desc"),
            Component.translatable("quest.hearthholm.wolf_madness.reward"),
            0,
            false,
            2
    );

    private static final List<Quest> ALL = List.of(MASTERS_PICKAXE, WOLF_MADNESS);
    private static final Map<String, Quest> BY_ID = Map.of(
            MASTERS_PICKAXE_ID, MASTERS_PICKAXE,
            WOLF_MADNESS_ID, WOLF_MADNESS
    );

    private StoryQuests() {}

    public static List<Quest> all() {
        return ALL;
    }

    public static Quest get(String id) {
        return BY_ID.get(id);
    }
}
