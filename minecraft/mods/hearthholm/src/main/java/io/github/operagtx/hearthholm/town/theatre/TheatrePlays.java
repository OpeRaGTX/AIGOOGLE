package io.github.operagtx.hearthholm.town.theatre;

import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Wave B2: the theatre's repertoire. Texts live in tools/b2_texts.py ({@code play.hearthholm.<id>.title} and lines
 * {@code .0}..{@code .9}); each line belongs to a role: 0 = the narrator (the bard), 1 = actor A, 2 = actor B. Costume ids match
 * {@code SettlerTextures.COSTUMES} (1-based).
 */
public final class TheatrePlays {
    public static final int KING = 1, KNIGHT = 2, JESTER = 3, ASH_LORD = 4;
    public static final int LINES = 10;

    public record Play(String id, int costumeA, int costumeB, int[] roles) {
        public Component title() {
            return Component.translatable(titleKey());
        }

        public String titleKey() {
            return "play.hearthholm." + id + ".title";
        }

        public Component line(int i) {
            return Component.translatable("play.hearthholm." + id + "." + i);
        }

        public int costume(int role) {
            return role == 1 ? costumeA : role == 2 ? costumeB : 0;
        }
    }

    public static final List<Play> ALL = List.of(
            new Play("knight_ash", KNIGHT, ASH_LORD, new int[]{0, 1, 2, 0, 1, 2, 0, 1, 2, 0}),
            new Play("king_jester", KING, JESTER, new int[]{0, 1, 2, 1, 2, 0, 1, 2, 1, 0}),
            new Play("jester_knight", JESTER, KNIGHT, new int[]{0, 1, 2, 1, 2, 1, 0, 2, 1, 0}),
            new Play("ash_crown", KING, ASH_LORD, new int[]{0, 2, 1, 0, 1, 2, 1, 2, 1, 0}));

    private TheatrePlays() {}

    public static Play get(int index) {
        return ALL.get(Math.floorMod(index, ALL.size()));
    }
}
