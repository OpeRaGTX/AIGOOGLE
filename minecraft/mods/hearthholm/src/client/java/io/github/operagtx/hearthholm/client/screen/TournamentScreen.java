package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.client.ClientNet;
import io.github.operagtx.hearthholm.network.Payloads.TourneyAction;
import io.github.operagtx.hearthholm.network.Payloads.TourneyFighter;
import io.github.operagtx.hearthholm.network.Payloads.TourneySide;
import io.github.operagtx.hearthholm.network.Payloads.TourneyView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** TRN1/TRN2: the tournament table - both sides with their fighters, sign up (format, stake, fighters) and spectators' bets. */
public final class TournamentScreen extends HhScreen {
    private TourneyView view;
    private int format = 1;
    private boolean items;
    private final Set<UUID> picks = new LinkedHashSet<>();
    private EditBox marks;
    private String marksText = "50";

    private TournamentScreen(TourneyView view) {
        super(Component.translatable("block.hearthholm.tournament_table"), 420, 232);
        this.view = view;
    }

    public static void show(TourneyView view) {
        var mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof TournamentScreen screen) {
            screen.view = view;
            screen.rebuildWidgets();
        } else mc.setScreenAndShow(new TournamentScreen(view));
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("gui.hearthholm.tournament." + key, args);
    }

    private long marks() {
        try { return Long.parseLong(marks.getValue().trim()); } catch (NumberFormatException e) { return 0; }
    }

    private void send(int mode, int side) {
        ClientNet.send(new TourneyAction(mode, format, marks(), items, side, new ArrayList<>(picks)));
    }

    private int size() { return (view.flags() & 2) != 0 ? Math.max(1, view.format()) : format; }

    @Override protected void init() {
        super.init();
        picks.removeIf(u -> view.mine().stream().noneMatch(f -> f.id().equals(u)));
        int f = view.flags();
        int y = top + 128;
        if ((f & 1) != 0) {   // announce
            for (int i = 1; i <= 3; i++) {
                int n = i;
                button(Component.literal((n == format ? "> " : "") + n + "×" + n), left+12+46*(i-1), y, 42, 18, b -> {
                    format = n;
                    while (picks.size() > n) picks.remove(picks.iterator().next());
                    rebuildWidgets();
                });
            }
            marks = field(left+152, y);
            button(tr(items ? "items_yes" : "items_no"), left+216, y, 192, 18, b -> { items = !items; rebuildWidgets(); });
        } else if ((f & 8) != 0) {   // bets
            marks = field(left+12, y);
            button(tr("bet_a"), left+76, y, 164, 18, b -> send(TourneyAction.BET, 0));
            button(tr("bet_b"), left+244, y, 164, 18, b -> send(TourneyAction.BET, 1));
        } else marks = field(-1000, y);
        if ((f & 3) != 0) {   // fighters to pick
            int n = size();
            for (int i = 0; i < Math.min(6, view.mine().size()); i++) {
                TourneyFighter m = view.mine().get(i);
                boolean on = picks.contains(m.id());
                Component label = Component.literal((on ? "✔ " : "") + m.name() + " · ").append(profession(m.profession()))
                        .append(" " + m.level());
                button(label, left+12+133*(i%3), top+150+20*(i/3), 129, 18, b -> {
                    if (!picks.remove(m.id())) { if (picks.size() >= n) picks.remove(picks.iterator().next()); picks.add(m.id()); }
                    rebuildWidgets();
                });
            }
            if ((f & 1) != 0) button(tr("announce"), left+12, top+192, 196, 20, b -> send(TourneyAction.ANNOUNCE, 0));
            if ((f & 2) != 0) button(tr("join"), left+12, top+192, 196, 20, b -> send(TourneyAction.JOIN, 0));
        }
        if ((f & 4) != 0) button(tr("withdraw"), left+212, top+192, 196, 20, b -> send(TourneyAction.WITHDRAW, 0));
    }

    private EditBox field(int x, int y) {
        EditBox box = addRenderableWidget(new EditBox(font, x, y, 60, 18, tr("marks")));
        box.setValue(marksText);
        box.setHint(tr("marks"));
        box.setResponder(v -> marksText = v);
        return box;
    }

    private static Component profession(String id) {
        Identifier rl = Identifier.tryParse(id);
        return rl == null ? Component.literal(id) : Component.translatable("profession." + rl.getNamespace() + "." + rl.getPath());
    }

    private void side(GuiGraphicsExtractor g, TourneySide s, int x, int label, int mx, int my) {
        inset(g, x, top+32, 196, 90);
        text(g, tr(label == 0 ? "side_a" : "side_b"), x+6, top+36, label == 0 ? HhTheme.CYAN : BAD);
        if (s.player().isEmpty()) { text(g, tr("side_empty"), x+6, top+48, DIM); return; }
        text(g, fitLabel(tr("side_head", s.town(), s.player()), 166), x+6, top+47, TITLE);
        int sx = x+6;
        if (!s.items().isEmpty()) {
            g.item(s.items(), x+176, top+36);
            if (mx >= x+176 && mx < x+192 && my >= top+36 && my < top+52) g.setTooltipForNextFrame(font, s.items(), mx, my);
        }
        text(g, fitLabel(s.items().isEmpty() ? tr("stake_marks_short", s.marks())
                : tr("stake_both_short", s.marks(), s.items().getCount()), 184), sx, top+58, WARN);
        text(g, tr("pool", s.pool()), sx, top+69, DIM);
        for (int i = 0; i < s.fighters().size() && i < 3; i++) {
            TourneyFighter f = s.fighters().get(i);
            int y = top+81+i*12;
            text(g, fitLabel(Component.literal(f.name() + " · ").append(profession(f.profession())), 110), sx, y, f.out() ? DIM : TEXT);
            if (f.out()) text(g, tr("ko"), x+120, y, BAD);
            else bar(g, x+120, y+2, 68, 5, f.max() <= 0 ? 0 : f.hp() / f.max(), f.hp() / Math.max(1, f.max()) > .5f ? GOOD : WARN);
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        panel(g, left, top, panelW, panelH);
        text(g, title, left+12, top+10, TITLE);
        int s = view.seconds();
        Component status = !view.arena() ? tr("phase_no_arena") : switch (view.phase()) {
            case 1 -> tr("phase_open", view.format(), view.format(), s / 60, String.format("%02d", s % 60));
            case 2 -> tr("phase_countdown", view.format(), view.format(), s / 60, String.format("%02d", s % 60));
            case 3 -> tr("phase_fight", s / 60, String.format("%02d", s % 60));
            default -> view.last().isEmpty() ? tr("phase_idle") : tr("phase_last", view.last());
        };
        text(g, fitLabel(status, 396), left+12, top+20, view.phase() == 3 ? BAD : WARN);
        side(g, view.a(), left+10, 0, mx, my);
        side(g, view.b(), left+214, 1, mx, my);
        int f = view.flags();
        if ((f & 8) != 0) text(g, tr("my_bets", view.myBetA(), view.myBetB(), view.balance()), left+12, top+154, TEXT);
        if ((f & 3) != 0) {
            if (view.mine().isEmpty()) text(g, tr("no_fighters"), left+12, top+156, BAD);
            if ((f & 4) == 0) text(g, fitLabel(tr("pick_hint", size(), picks.size()), 196), left+214, top+198, DIM);
        }
        if ((f & 2) != 0) text(g, fitLabel(tr("join_hint"), 396), left+12, top+134, DIM);
        Component msg = view.msg().isEmpty() ? tr("hint") : tr(view.msg());
        text(g, fitLabel(msg, 396), left+12, top+218, view.msg().isEmpty() ? DIM : view.msg().equals("ok") ? GOOD : BAD);
        super.extractRenderState(g, mx, my, pt);
    }
}
