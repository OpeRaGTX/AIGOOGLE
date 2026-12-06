package io.github.operagtx.hearthholm.entity.golem;

import net.minecraft.ChatFormatting;

/** Q1: a golem's character - picks its speech lines and quotes ({@code bubble.hearthholm.golem.<id>.<situation>.<n>}). */
public enum GolemCharacter {
    GRUMPY("grumpy", ChatFormatting.GRAY),
    CHEERFUL("cheerful", ChatFormatting.YELLOW),
    WISE("wise", ChatFormatting.AQUA),
    BRAVE("brave", ChatFormatting.RED),
    SLEEPY("sleepy", ChatFormatting.BLUE),
    POET("poet", ChatFormatting.LIGHT_PURPLE);

    public final String id;
    public final ChatFormatting color;

    GolemCharacter(String id, ChatFormatting color) {
        this.id = id;
        this.color = color;
    }

    public String translationKey() { return "golem.hearthholm.character." + id; }
}
