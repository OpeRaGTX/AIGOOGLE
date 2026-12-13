package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.core.Trait;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.TierGoals;
import io.github.operagtx.hearthholm.town.MerchantArchetype;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** The town hall: overview with next steps, tier goals, residents, hiring, buildings, defense, owners, quests and chronicle. */
public final class TownHallScreen extends HhScreen {
    private static final int OVERVIEW = 0, PEOPLE = 1, HIRE = 2, BUILDINGS = 3, DEFENSE = 4, OWNERS = 5, QUESTS = 6, CHRONICLE = 7, GOALS = 8, COUNCIL = 9;
    /** Tab ids in display order (the numbers stay as they are: tests set {@code lastTab} by number); the label key is {@code gui.hearthholm.tab.<name>}. */
    private static final int[] ORDER = {OVERVIEW, GOALS, COUNCIL, PEOPLE, HIRE, BUILDINGS, DEFENSE, OWNERS, QUESTS, CHRONICLE};
    private static final String[] NAMES = {"overview", "goals", "council", "people", "hire", "buildings", "defense", "owners", "quests", "chronicle"};
    private static int lastTab = OVERVIEW;
    private Views.Settlement view;
    private int tab = lastTab;
    private int scroll;
    private int chronicleSub;
    /** Wave W5: the People tab shows the residents (0) or the double shifts per profession (1). */
    private static int peopleSub;
    /** Wave W6: the feast kind picked on the Overview (index of {@code Feasts.Kind}). */
    private static int feastKind;
    /** Wave N6: the quests tab shows the main story (0) or the side quests (1); -1 = pick by whether the story has begun. */
    private static int questSub = -1;
    private EditBox nameBox;
    private Payloads.OwnersView owners;   // wave K1: last "Owners" answer of the server

    public TownHallScreen(Views.Settlement view) {
        super(Component.translatable("gui.hearthholm.town_hall"), 420, 232);
        this.view = view;
    }

    public static void show(Views.Settlement view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof TownHallScreen s && s.view.desk().equals(view.desk())) {
            s.view = view;
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new TownHallScreen(view));
        }
    }

    /** Wave K1: the server answered the Owners tab (or a change of it). */
    public static void showOwners(Payloads.OwnersView v) {
        if (Minecraft.getInstance().gui.screen() instanceof TownHallScreen s && s.view.desk().equals(v.desk())) {
            s.owners = v;
            s.rebuildWidgets();
        }
    }

    private void send(int action, int arg, String text) {
        io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.TownHallAction(view.desk(), action, arg, text));
    }

    @Override
    protected void init() {
        super.init();
        String[] tabs = NAMES;
        int n = tabs.length;
        int gap = 1;
        // wave S1: the nine tabs always fit the panel: each gets its text plus a padding (6 px, down to 2 px when the labels are long), the spare room is shared out
        int avail = panelW - 12 - gap * (n - 1);
        int[] text = new int[n];
        int sum = 0;
        for (int i = 0; i < n; i++) {
            text[i] = font.width(Component.translatable("gui.hearthholm.tab." + tabs[i]));
            sum += text[i];
        }
        int pad = Math.max(2, Math.min(6, (avail - sum) / n));
        int extra = Math.max(0, avail - sum - pad * n);
        int tx = left + 6;
        for (int i = 0; i < n; i++) {
            int t = ORDER[i];
            int share = extra / (n - i);
            extra -= share;
            int w = text[i] + pad + share;
            Button b = button(fitLabel(Component.translatable("gui.hearthholm.tab." + tabs[i]), w - 2), tx, top + 30, w, 16, x -> {
                tab = t;
                lastTab = t;
                scroll = 0;
                if (t == OWNERS) send(Payloads.TownHallAction.OWNERS, 0, "");
                rebuildWidgets();
            });
            b.active = tab != t;
            tx += w + gap;
        }
        button(Component.literal("✎"), left + panelW - 26, top + 6, 18, 14, b -> {
            if (nameBox == null) {
                nameBox = new EditBox(font, left + 8, top + 6, 180, 14, Component.empty());
                nameBox.setMaxLength(32);
                nameBox.setValue(view.name().getString());
                addRenderableWidget(nameBox);
                setFocused(nameBox);
            } else {
                send(Payloads.TownHallAction.RENAME, 0, nameBox.getValue());
                nameBox = null;
            }
        });
        int bottom = top + panelH - 24;
        switch (tab) {
            case OVERVIEW -> {
                boolean contest = view.stats().getOrDefault("fest.contest", 0) == 1;   // wave F1: the Harvest fair contest shares the bottom row with the mint button
                int rescanW = contest ? 120 : 140;
                int mapW = contest ? 104 : 130;
                int mintW = contest ? 92 : 126;
                int bx = left + 8;
                int btnGap = contest ? 3 : 4;
                button(fitLabel(Component.translatable("gui.hearthholm.rescan"), rescanW - 4), bx, bottom, rescanW, 18,
                        b -> send(Payloads.TownHallAction.RESCAN, 0, ""));
                bx += rescanW + btnGap;
                Button mapBtn = button(fitLabel(Component.translatable("gui.hearthholm.territory_map"), mapW - 4), bx, bottom, mapW, 18,
                        b -> io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.TerritoryMapRequest(view.desk())));
                mapBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.territory_map.tip")));
                bx += mapW + btnGap;
                Button mint = button(fitLabel(Component.translatable("gui.hearthholm.mint"), mintW - 4), bx, bottom, mintW, 18,
                        b -> send(Payloads.TownHallAction.MINT, 0, ""));
                mint.setTooltip(net.minecraft.client.gui.components.Tooltip.create(view.mintInfo()));
                mint.active = view.warehouse();
                Button roadsBtn = button(fitLabel(Component.translatable("gui.hearthholm.roads_open"), 130),
                        left + 176, top + 105, 134, 12,
                        b -> io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.RoadsRequest(view.desk())));
                roadsBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatable("gui.hearthholm.roads_open.tip")));
                Button embassyBtn = button(fitLabel(Component.translatable("gui.hearthholm.embassy_open"), 94),
                        left + 312, top + 105, 98, 12,
                        b -> io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.EmbassyRequest(view.desk())));
                embassyBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatable("gui.hearthholm.embassy_open.tip")));
                // wave W6: the feast kind (cycled) and the start button with its cost
                String kindKey = io.github.operagtx.hearthholm.town.Feasts.Kind.of(feastKind).key();
                Button kindBtn = button(fitLabel(Component.translatable("gui.hearthholm.feast_kind." + kindKey), 96),
                        left + 178, top + 181, 100, 14, b -> {
                            feastKind = (feastKind + 1) % io.github.operagtx.hearthholm.town.Feasts.Kind.values().length;
                            rebuildWidgets();
                        });
                kindBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(
                        "gui.hearthholm.feast_kind." + kindKey + ".tip", io.github.operagtx.hearthholm.core.Balance.FEAST_DAYS)));
                int feastCost = view.festivalCost() * io.github.operagtx.hearthholm.town.Feasts.Kind.of(feastKind).costMult();
                Button fest = button(fitLabel(Component.translatable("gui.hearthholm.feast_start", feastCost), panelW - 296),
                        left + 282, top + 181, panelW - 292, 14, b -> send(Payloads.TownHallAction.FESTIVAL, feastKind, ""));
                fest.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.festival_tip")));
                fest.active = view.festivalDays() >= 0 && view.food() >= feastCost && view.residents() > 0;
                if (contest) {   // the Harvest fair contest is open: hand the crops in
                    bx += mintW + btnGap;
                    int handW = Math.max(60, left + panelW - 8 - bx);
                    Button hand = button(fitLabel(Component.translatable("gui.hearthholm.fest_handin"), handW - 4), bx, bottom, handW, 18,
                            b -> send(Payloads.TownHallAction.FEST_HANDIN, 0, ""));
                    hand.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.fest_handin_tip")));
                }
            }
            case GOALS -> {   // wave B2: found the next district once its rows are all done
                TierGoals.Goals gl = view.goals();
                if (gl.district() > 0) {
                    Button found = button(fitLabel(Component.translatable("gui.hearthholm.found_district"), 112), left + panelW - 128, top + 48, 118, 16,
                            b -> send(Payloads.TownHallAction.FOUND_DISTRICT, 0, ""));
                    found.active = gl.allDone();
                    found.setTooltip(net.minecraft.client.gui.components.Tooltip.create(gl.unlocks().isEmpty() ? Component.empty() : gl.unlocks().getFirst()));
                }
            }
            case COUNCIL -> {   // wave S1/S2/S3/S4: 3x3 grid of area toggles + caravan budget + waiting proposal controls
                int off = view.stats().getOrDefault("council.off", 0);
                var areas = io.github.operagtx.hearthholm.town.council.Council.Area.values();
                for (int i = 0; i < areas.length; i++) {
                    var a = areas[i];
                    boolean on = (off & a.bit) == 0;
                    int col = i % 3;
                    int row = i / 3;
                    int bx = left + 10 + col * 135;
                    int by = top + 57 + row * 16;
                    Component label = Component.translatable(on ? "council.hearthholm.grid_on" : "council.hearthholm.grid_off",
                            a.label()).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY);
                    Button t = button(fitLabel(label, 124), bx, by, 130, 14,
                            b -> send(Payloads.TownHallAction.COUNCIL_TOGGLE, a.bit, ""));
                    Component tip = a.label().copy().append(" — ")
                            .append(Component.translatable("council.hearthholm.area." + a.key + ".short"))
                            .append("\n")
                            .append(Component.translatable("council.hearthholm.area." + a.key + ".tip"));
                    t.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tip));
                }
                int[] budgets = io.github.operagtx.hearthholm.core.Balance.COUNCIL_TRADE_BUDGETS;
                int curIdx = 0;
                for (int i = 0; i < budgets.length; i++) {
                    if (budgets[i] == view.councilBudget()) {
                        curIdx = i;
                        break;
                    }
                }
                int nextIdx = budgets.length == 0 ? 0 : (curIdx + 1) % budgets.length;
                Component budgetLabel = view.councilBudget() <= 0
                        ? Component.translatable("council.hearthholm.trade_budget_off")
                        : Component.translatable("council.hearthholm.trade_budget", view.councilBudget());
                Button budgetBtn = button(fitLabel(budgetLabel, panelW - 26), left + 10, top + 106, panelW - 20, 14,
                        b -> send(Payloads.TownHallAction.COUNCIL_BUDGET, nextIdx, ""));
                budgetBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatable("council.hearthholm.trade_budget.tip")));
                if (!view.councilProposal().getString().isEmpty()) {
                    int py = top + 123;
                    button(fitLabel(Component.translatable("council.hearthholm.build_now"), 76),
                            left + panelW - 154, py + 4, 80, 14,
                            b -> send(Payloads.TownHallAction.COUNCIL_BUILD, 0, ""));
                    button(fitLabel(Component.translatable("council.hearthholm.build_cancel"), 54),
                            left + panelW - 72, py + 4, 62, 14,
                            b -> send(Payloads.TownHallAction.COUNCIL_BUILD, 1, ""));
                }
            }
            case DEFENSE -> {
                boolean on = view.stats().getOrDefault("d.alarm", 0) == 1;
                Button alarm = button(Component.translatable(on ? "gui.hearthholm.alarm_off" : "gui.hearthholm.alarm_on"), left + 8, bottom, 160, 18,
                        b -> send(Payloads.TownHallAction.ALARM, 0, ""));
                alarm.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.alarm_tip")));
            }
            case PEOPLE -> {   // wave W5: residents <-> double shifts
                button(fitLabel(Component.translatable(peopleSub == 0 ? "gui.hearthholm.shift_tab" : "gui.hearthholm.shift_back"), 136),
                        left + 8, top + panelH - 24, 140, 16, b -> {
                            peopleSub = 1 - peopleSub;
                            scroll = 0;
                            rebuildWidgets();
                        }).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.shift_tip")));
                if (peopleSub == 1) {
                    List<String> profs = shiftProfessions();
                    int y = top + 76;
                    for (int i = scroll; i < profs.size() && i < scroll + shiftRows(); i++, y += 18) {
                        String p = profs.get(i);
                        boolean on = view.stats().getOrDefault("shift." + p, 0) == 1;
                        button(fitLabel(Component.translatable(on ? "gui.hearthholm.shift_on" : "gui.hearthholm.shift_off"), 112),
                                left + panelW - 128, y, 120, 16, b -> send(Payloads.TownHallAction.DOUBLE_SHIFT, 0, p));
                    }
                }
            }
            case BUILDINGS -> {
                button(Component.translatable("gui.hearthholm.rescan"), left + 8, bottom, 160, 18,
                        b -> send(Payloads.TownHallAction.RESCAN, 0, ""));
                boolean trailsOn = view.stats().getOrDefault("p1.trails", 1) == 1;
                Button trailsBtn = button(fitLabel(Component.translatable(trailsOn
                                ? "gui.hearthholm.pave_trails_on" : "gui.hearthholm.pave_trails_off"), panelW - 186),
                        left + 174, bottom, panelW - 182, 18,
                        b -> send(Payloads.TownHallAction.TOGGLE_TRAILS, 0, ""));
                trailsBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatable("gui.hearthholm.pave_trails_tip")));
            }
            case HIRE -> {
                for (int i = 0; i < view.candidates().size(); i++) {
                    int idx = i;
                    Button hire = button(fitLabel(Component.translatable("gui.hearthholm.hire"), 102),
                            left + 18 + i * 128, top + 50 + 124, 106, 16,
                            b -> send(Payloads.TownHallAction.HIRE, idx, ""));
                    hire.active = view.freeBeds() > 0 && view.residents() < view.cap();
                }
                button(fitLabel(Component.translatable("gui.hearthholm.reroll"), 104), left + panelW - 118, top + panelH - 25, 110, 16,
                        b -> send(Payloads.TownHallAction.REROLL, 0, ""));
            }
            case OWNERS -> {
                if (owners == null) {
                    send(Payloads.TownHallAction.OWNERS, 0, "");
                    break;
                }
                int y = top + 76;
                for (int i = 0; i < owners.coOwners().size() && i < 3; i++, y += 16) {
                    Payloads.OwnerEntry e = owners.coOwners().get(i);
                    Button rm = button(Component.translatable("gui.hearthholm.owners.remove"), left + panelW - 78, y - 2, 68, 14,
                            b -> send(Payloads.TownHallAction.REMOVE_OWNER, 0, e.id().toString()));
                    rm.active = owners.founder();
                }
                y = top + 142;
                for (int i = 0; i < owners.online().size() && i < 3; i++, y += 16) {
                    Payloads.OwnerEntry e = owners.online().get(i);
                    button(Component.translatable("gui.hearthholm.owners.add"), left + panelW - 78, y - 2, 68, 14,
                            b -> send(Payloads.TownHallAction.ADD_OWNER, 0, e.id().toString()));
                    boolean guest = owners.guests().stream().anyMatch(g -> g.id().equals(e.id()));   // PROT1: may build here
                    button(Component.translatable(guest ? "gui.hearthholm.owners.unguest" : "gui.hearthholm.owners.guest"), left + panelW - 150, y - 2, 68, 14,
                            b -> send(guest ? Payloads.TownHallAction.REMOVE_GUEST : Payloads.TownHallAction.ADD_GUEST, 0, e.id().toString()))
                            .setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.owners.guest_tip")));
                }
            }
            case QUESTS -> {
                int sub = questSub();
                int half = (panelW - 20) / 2;
                Button storyBtn = button(fitLabel(Component.translatable("gui.hearthholm.story.tab_story"), half - 4), left + 8, top + 49, half, 14, b -> { questSub = 0; rebuildWidgets(); });
                Button sideBtn = button(fitLabel(Component.translatable("gui.hearthholm.story.tab_side"), half - 4), left + 12 + half, top + 49, half, 14, b -> { questSub = 1; rebuildWidgets(); });
                storyBtn.active = sub != 0;
                sideBtn.active = sub != 1;
                if (sub == 0) {
                    var st = view.story();
                    if (st.action() != 0) {
                        Button act = button(fitLabel(st.actionLabel(), 100), left + panelW - 8 - 6 - 104, top + panelH - 8 - 4 - 18, 104, 18, b -> send(Payloads.TownHallAction.STORY, st.action(), ""));
                        act.active = st.actionEnabled();
                    }
                } else {
                    int y = top + 66;
                    for (io.github.operagtx.hearthholm.quest.Quest q : io.github.operagtx.hearthholm.quest.StoryQuests.all()) {
                        String state = view.quests().getOrDefault(q.id(), "");
                        boolean eligible = q.isClientEligible(view.people());
                        if (state.isEmpty() || state.equals("available")) {
                            Button take = button(Component.translatable("gui.hearthholm.quest.start"), left + panelW - 100, y + 48, 88, 18, b -> {
                                send(Payloads.TownHallAction.START_QUEST, 0, q.id());
                                onClose();
                            });
                            take.active = eligible;
                        }
                        y += SIDE_CARD + 4;
                    }
                }
            }
            case CHRONICLE -> {
                Button allBtn = button(fitLabel(Component.translatable("gui.hearthholm.chronicle.filter_all"), 84),
                        left + 8, top + 74, 88, 15, b -> {
                            chronicleSub = 0;
                            scroll = 0;
                            rebuildWidgets();
                        });
                allBtn.active = chronicleSub != 0;
                Button heroesBtn = button(fitLabel(Component.translatable("gui.hearthholm.chronicle.filter_heroes"), 108),
                        left + 100, top + 74, 112, 15, b -> {
                            chronicleSub = 1;
                            scroll = 0;
                            rebuildWidgets();
                        });
                heroesBtn.active = chronicleSub != 1;
                Button songBtn = button(fitLabel(Component.translatable("gui.hearthholm.chronicle.filter_songbook"), 92),
                        left + 216, top + 74, 96, 15, b -> {
                            chronicleSub = 2;
                            scroll = 0;
                            rebuildWidgets();
                        });
                songBtn.active = chronicleSub != 2;
                Button masterBtn = button(fitLabel(Component.translatable("gui.hearthholm.masterpieces"), 92),
                        left + 316, top + 74, 96, 15, b ->
                                io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.MasterpiecesRequest(view.desk())));
                masterBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatable("gui.hearthholm.masterpieces.tip")));
                if (chronicleSub == 2) {
                    var ballads = view.ballads();
                    for (int i = scroll, row = 0; i < ballads.size() && row < 4; i++, row++) {
                        int idx = i;
                        int rowY = top + 93 + row * 27;
                        button(fitLabel(Component.translatable("gui.hearthholm.songbook.take"), 86),
                                left + panelW - 102, rowY + 4, 90, 17,
                                b -> send(Payloads.TownHallAction.TAKE_BALLAD, idx, ""));
                    }
                }
            }
            default -> {}
        }
    }

    private void owners(GuiGraphicsExtractor g, int mx, int my) {
        if (owners == null) return;
        int x = left + 10;
        text(g, Component.translatable("gui.hearthholm.owners.founder", owners.founderName()), x, top + 50, GOOD);
        text(g, Component.translatable("gui.hearthholm.owners.co"), x, top + 62, TITLE);
        int y = top + 76;
        if (owners.coOwners().isEmpty()) text(g, Component.translatable("gui.hearthholm.owners.none"), x, y + 2, DIM);
        for (int i = 0; i < owners.coOwners().size() && i < 3; i++, y += 16) text(g, owners.coOwners().get(i).name(), x + 4, y + 2, TEXT);
        text(g, Component.translatable("gui.hearthholm.owners.online"), x, top + 128, TITLE);
        y = top + 142;
        if (owners.online().isEmpty()) text(g, Component.translatable("gui.hearthholm.owners.no_online"), x, y + 2, DIM);
        for (int i = 0; i < owners.online().size() && i < 3; i++, y += 16) text(g, owners.online().get(i).name(), x + 4, y + 2, TEXT);
        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.owners.tip"), x, top + panelH - 40, panelW - 20, DIM);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        if (nameBox == null) text(g, view.name(), left + 8, top + 9, TITLE);
        Component tier = Component.translatable("tier.hearthholm." + view.tier());
        g.text(font, tier, left + panelW - 32 - font.width(tier), top + 9, WARN, false);
        if (view.story().chapter() >= io.github.operagtx.hearthholm.quest.StoryChapter.FINALE_DONE.number() && nameBox == null) {   // wave N6: the title earned in the finale
            Component defender = Component.literal("✠ ").append(Component.translatable("story.hearthholm.title.defender"));
            int tx = left + 8 + font.width(view.name()) + 12, avail = left + panelW - 32 - font.width(tier) - 10 - tx;
            if (avail >= 40) g.text(font, fit(defender, avail), tx, top + 9, 0xFFFFD35A, false);
        }
        float frac = view.nextRenown() > 0 ? view.renown() / (float) view.nextRenown() : 1f;
        bar(g, left + 8, top + 20, panelW - 16, 6, frac, 0xFFC9A04A);
        Component renown = view.nextRenown() > 0
                ? Component.translatable("gui.hearthholm.renown_next", view.renown(), view.nextRenown(), Component.translatable("tier.hearthholm." + view.nextTier()))
                : Component.translatable("gui.hearthholm.renown", view.renown());
        if (inside(mx, my, left + 8, top + 18, panelW - 16, 9)) g.setTooltipForNextFrame(font, renown, mx, my);
        switch (tab) {
            case OVERVIEW -> overview(g, mx, my);
            case GOALS -> goals(g, mx, my);
            case COUNCIL -> council(g, mx, my);
            case PEOPLE -> people(g, mx, my);
            case HIRE -> hire(g, mx, my);
            case BUILDINGS -> buildings(g);
            case DEFENSE -> defense(g);
            case OWNERS -> owners(g, mx, my);
            case QUESTS -> quests(g, mx, my);
            case CHRONICLE -> chronicle(g, mx, my);
            default -> {}
        }
    }

    private static final int SIDE_CARD = 78;

    private int questSub() {
        return questSub >= 0 ? questSub : view.story().chapter() > 0 ? 0 : 1;
    }

    /** Wave N6: the card of the main story: chapter, text, objectives with progress, what blocks it, the reward. */
    private void story(GuiGraphicsExtractor g, int mx, int my) {
        var st = view.story();
        int x = left + 8, y = top + 66, w = panelW - 16, h = panelH - 8 - 66;
        inset(g, x, y, w, h);
        int tx = x + 7, tw = w - 14;
        if (st.chapter() == 0) {
            text(g, Component.translatable("story.hearthholm.name"), tx, y + 6, 0xFFFFD35A);
            wrapped(g, Component.translatable("gui.hearthholm.story.locked"), tx, y + 20, tw, DIM, 4, y + h);
            return;
        }
        var ch = io.github.operagtx.hearthholm.quest.StoryChapter.of(st.chapter());
        if (ch == io.github.operagtx.hearthholm.quest.StoryChapter.FINALE_DONE) {
            text(g, Component.translatable("story.hearthholm.title.defender"), tx, y + 6, 0xFFFFD35A);
            text(g, Component.translatable("story.hearthholm.done.status"), tx, y + 20, GOOD);
            int cy = y + 40;
            for (var c : new io.github.operagtx.hearthholm.quest.StoryChapter[]{io.github.operagtx.hearthholm.quest.StoryChapter.CH1, io.github.operagtx.hearthholm.quest.StoryChapter.CH2,
                    io.github.operagtx.hearthholm.quest.StoryChapter.CH3, io.github.operagtx.hearthholm.quest.StoryChapter.CH4}) {
                text(g, "✔", tx, cy, GOOD);
                fitText(g, Component.translatable("story.hearthholm.chapter_n", c.number()).append(": ").append(c.title()), tx + 12, cy, tw - 12, TEXT, mx, my);
                cy += 12;
            }
            return;
        }
        Component head = Component.translatable("gui.hearthholm.story.of", ch.number()).append(": ").append(ch.title());
        boolean waiting = st.stage() == 0;
        Component badge = Component.translatable(waiting ? "gui.hearthholm.quest.available" : "gui.hearthholm.quest.active");
        int badgeW = font.width(badge);
        fitText(g, head, tx, y + 5, tw - badgeW - 8, 0xFFFFD35A, mx, my);
        g.text(font, badge, x + w - 7 - badgeW, y + 5, waiting ? DIM : WARN, false);
        int oy = wrapped(g, ch.desc(), tx, y + 18, tw, TEXT, 3, y + h) + 3;
        for (var o : st.objectives()) {
            String prog = o.required() > 0 ? o.current() + "/" + o.required() : "";
            int pw = font.width(prog);
            int color = o.done() ? GOOD : TEXT;
            text(g, o.done() ? "✔" : "✖", tx, oy, o.done() ? GOOD : BAD);
            fitText(g, o.label(), tx + 12, oy, tw - 12 - pw - 6, color, mx, my);
            if (o.required() > 0) text(g, prog, x + w - 7 - pw, oy, o.done() ? GOOD : WARN);
            oy += 11;
        }
        if (!st.status().getString().isEmpty()) wrapped(g, st.status(), tx, oy + 3, tw, WARN, 2, y + h - 22);
        int rewardW = st.action() != 0 ? tw - 112 : tw;
        fitText(g, Component.translatable("gui.hearthholm.story.reward", ch.reward()), tx, y + h - 14, rewardW, 0xFFC9A04A, mx, my);
    }

    private void quests(GuiGraphicsExtractor g, int mx, int my) {
        if (questSub() == 0) {
            story(g, mx, my);
            return;
        }
        int y = top + 66;
        for (io.github.operagtx.hearthholm.quest.Quest q : io.github.operagtx.hearthholm.quest.StoryQuests.all()) {
            int cardH = SIDE_CARD;
            inset(g, left + 8, y, panelW - 16, cardH);

            // Title
            g.text(font, q.title(), left + 14, y + 5, 0xFFFFD35A, false);

            // Status badge on right
            String state = view.quests().getOrDefault(q.id(), "");
            Component status;
            int statusColor;
            if ("completed".equals(state)) {
                status = Component.translatable("gui.hearthholm.quest.completed");
                statusColor = GOOD;
            } else if ("active".equals(state) || "dialog_pending".equals(state)) {
                status = Component.translatable("gui.hearthholm.quest.active");
                statusColor = WARN;
            } else {
                status = Component.translatable("gui.hearthholm.quest.available");
                statusColor = DIM;
            }
            g.text(font, status, left + panelW - 14 - font.width(status), y + 5, statusColor, false);

            // Description
            int descEnd = g.textWithWordWrap(font, q.description(), left + 14, y + 16, panelW - 28, TEXT);

            // Requirements
            int ry = Math.max(y + 36, descEnd + 2);
            text(g, Component.translatable("gui.hearthholm.quest.requirements").append(":"), left + 14, ry, DIM);
            ry += 9;
            for (var req : q.checkClient(view.people())) {
                int c = req.met() ? GOOD : BAD;
                String mark = req.met() ? "✔ " : "✖ ";
                g.text(font, Component.literal(mark).append(req.label()), left + 20, ry, c, false);
                ry += 9;
            }

            // Reward
            text(g, Component.translatable("gui.hearthholm.quest.reward", q.reward()), left + 14, y + cardH - 11, 0xFFC9A04A);

            y += cardH + 4;
        }
    }

    /** Wave S1/S2/S3/S4: the town council — 3x3 area grid, caravan budget, waiting build plan and recent decrees. */
    private void council(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 10, w = panelW - 20, maxY = top + panelH - 7;
        wrapped(g, Component.translatable("council.hearthholm.intro"), x, top + 47, w, DIM, 1, top + 56);
        boolean hasProposal = !view.councilProposal().getString().isEmpty();
        int py = top + 123;
        int propH = hasProposal ? 22 : 14;
        inset(g, x, py, w, propH);
        if (!hasProposal) {
            fitText(g, Component.translatable("council.hearthholm.proposal_none"), x + 4, py + 3, w - 8, DIM, mx, my);
        } else {
            int propW = w - 150;
            var propLines = font.split(view.councilProposal(), propW);
            int pn = Math.min(2, propLines.size());
            int pty = pn == 1 ? py + 7 : py + 2;
            for (int li = 0; li < pn; li++) {
                if (li == 1 && propLines.size() > 2) {
                    StringBuilder sb = new StringBuilder();
                    propLines.get(1).accept((idx2, st2, cp) -> { sb.appendCodePoint(cp); return true; });
                    g.text(font, fit(sb + "…", propW), x + 4, pty + 9, WARN, false);
                    if (inside(mx, my, x + 4, py + 2, propW, 18)) g.setTooltipForNextFrame(font, view.councilProposal(), mx, my);
                } else {
                    g.text(font, propLines.get(li), x + 4, pty + li * 9, WARN, false);
                }
            }
        }
        int y = py + propH + 3;
        text(g, Component.translatable("council.hearthholm.decrees"), x, y, TITLE);
        y += 10;
        if (view.decrees().isEmpty()) {
            wrapped(g, Component.translatable("council.hearthholm.no_decrees"), x, y, w, DIM, 2, maxY);
            return;
        }
        List<net.minecraft.util.FormattedCharSequence> lines = new java.util.ArrayList<>();
        for (Component dec : view.decrees()) {
            lines.addAll(font.split(dec, w));
        }
        int visible = Math.max(1, (maxY - y) / 9);
        int from = Math.max(0, Math.min(scroll, Math.max(0, lines.size() - visible)));
        for (int i = from; i < lines.size() && y + 8 <= maxY; i++) {
            g.text(font, lines.get(i), x, y, TEXT, false);
            y += 9;
        }
    }

    /** Wave N1: what the settlement still needs for its next tier, plus Wave N7 Winter Readiness block. */
    private void goals(GuiGraphicsExtractor g, int mx, int my) {
        TierGoals.Goals gl = view.goals();
        Views.WinterReadiness wr = view.winter();
        int x = left + 10, w = panelW - 20, y = top + 52, maxY = top + panelH - 8;
        int goalsMaxY = wr.visible() ? maxY - 54 : maxY;
        if (gl.maxTier()) {
            text(g, Component.translatable("gui.hearthholm.goals.max", Component.translatable("tier.hearthholm." + view.tier())), x, y, GOOD);
            y += 14;
            wrapped(g, Component.translatable("gui.hearthholm.goals.max_tip"), x, y, w, DIM, 3, goalsMaxY);
            if (wr.visible()) drawWinterReadiness(g, wr, x, maxY - 52, w, mx, my);
            return;
        }
        if (gl.rows().isEmpty()) {
            text(g, Component.translatable("gui.hearthholm.goals.none"), x, y, DIM);
            if (wr.visible()) drawWinterReadiness(g, wr, x, maxY - 52, w, mx, my);
            return;
        }
        Component goalTitle = gl.district() > 0   // wave B2: past the top tier the rows are those of the next district
                ? Component.translatable("gui.hearthholm.goals.district_title", gl.district(), io.github.operagtx.hearthholm.town.Districts.name(gl.district()))
                : Component.translatable("gui.hearthholm.goals.title", Component.translatable("tier.hearthholm." + view.nextTier()));
        fitText(g, goalTitle, x, y, gl.district() > 0 ? w - 124 : w, TITLE, mx, my);
        y += 14;
        for (TierGoals.Row r : gl.rows()) {
            int color = r.info() ? DIM : r.done() ? GOOD : BAD;
            String mark = r.info() ? "•" : r.done() ? "✔" : "✖";
            String prog = r.bar() ? r.current() + "/" + r.required() : "";
            int progW = font.width(prog);
            int rowTop = y;
            text(g, mark, x, y, color);
            fitText(g, r.label(), x + 12, y, w - 12 - progW - 6, r.info() ? DIM : TEXT, mx, my);
            if (r.bar()) text(g, prog, x + w - progW, y, color);
            y += 11;
            if (r.bar()) {
                bar(g, x + 12, y, w - 12, 5, r.fraction(), r.info() ? 0xFF5A6575 : r.done() ? GOOD : 0xFFC9A04A);
                y += 8;
            }
            if (!r.done() && !r.info() && !r.tip().getString().isEmpty())
                y = wrapped(g, r.tip(), x + 12, y, w - 12, DIM, 2, goalsMaxY);
            if (r.info() && inside(mx, my, x, rowTop, w, y - rowTop))
                g.setTooltipForNextFrame(font, font.split(r.tip(), 220), mx, my);
            y += 3;
        }
        if (!gl.unlocks().isEmpty() && y + 12 < goalsMaxY) {
            y += 1;
            text(g, Component.translatable("gui.hearthholm.goals.unlocks"), x, y, TITLE);
            y += 11;
            for (Component u : gl.unlocks()) {
                if (y + 9 > goalsMaxY) break;
                text(g, "•", x, y, WARN);
                y = wrapped(g, u, x + 12, y, w - 12, TEXT, 2, goalsMaxY) + 1;
            }
        }
        if (wr.visible()) drawWinterReadiness(g, wr, x, maxY - 52, w, mx, my);
    }

    private void drawWinterReadiness(GuiGraphicsExtractor g, Views.WinterReadiness wr, int x, int y, int w, int mx, int my) {
        inset(g, x, y, w, 50);
        text(g, Component.translatable("gui.hearthholm.winter_readiness"), x + 6, y + 4, TITLE);
        boolean foodOk = wr.foodHave() >= wr.foodNeed();
        boolean fuelOk = wr.fuelHave() >= wr.fuelNeed();
        boolean clothOk = wr.clothingHave() >= wr.clothingNeed();
        text(g, foodOk ? "✔" : "✖", x + 6, y + 15, foodOk ? GOOD : BAD);
        fitText(g, Component.translatable("gui.hearthholm.winter_food", wr.foodHave(), wr.foodNeed()),
                x + 18, y + 15, w - 24, foodOk ? TEXT : BAD, mx, my);
        text(g, fuelOk ? "✔" : "✖", x + 6, y + 26, fuelOk ? GOOD : BAD);
        fitText(g, Component.translatable("gui.hearthholm.winter_fuel", wr.fuelHave(), wr.fuelNeed()),
                x + 18, y + 26, w - 24, fuelOk ? TEXT : BAD, mx, my);
        text(g, clothOk ? "✔" : "✖", x + 6, y + 37, clothOk ? GOOD : BAD);
        fitText(g, Component.translatable("gui.hearthholm.winter_clothing", wr.clothingHave(), wr.clothingNeed()),
                x + 18, y + 37, w - 24, clothOk ? TEXT : BAD, mx, my);
    }

    /** Word-wrapped text of at most {@code maxLines} lines (the last one gets an ellipsis when cut); returns the y below it. */
    private int wrapped(GuiGraphicsExtractor g, Component c, int x, int y, int w, int color, int maxLines, int maxY) {
        var lines = font.split(c, w);
        int n = Math.min(lines.size(), maxLines);
        for (int i = 0; i < n && y + 9 <= maxY; i++) {
            if (i == n - 1 && lines.size() > n) {
                // cut last line with an ellipsis: re-fit the plain text of the remaining words
                StringBuilder sb = new StringBuilder();
                lines.get(i).accept((idx, st, cp) -> { sb.appendCodePoint(cp); return true; });
                g.text(font, fit(sb + "…", w), x, y, color, false);
            } else {
                g.text(font, lines.get(i), x, y, color, false);
            }
            y += 10;
        }
        return y;
    }

    private void line(GuiGraphicsExtractor g, String key, Object value, int x, int y, int color) {
        text(g, Component.translatable("gui.hearthholm." + key).append(": "), x, y, DIM);
        g.text(font, Component.literal(String.valueOf(value)), x + 112, y, color, false);
    }

    private void overview(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 10, y = top + 51;
        line(g, "residents", view.residents() + " / " + view.cap(), x, y, TEXT);
        int closedBeds = view.stats().getOrDefault("t1.closed_beds", 0);
        String bedsText = closedBeds > 0
                ? view.freeBeds() + "/" + view.beds() + " (-" + closedBeds + ")"
                : view.freeBeds() + " / " + view.beds();
        line(g, "beds", bedsText, x, y += 9, view.freeBeds() > 0 ? GOOD : WARN);
        if (closedBeds > 0 && inside(mx, my, x, y - 1, 160, 10)) {
            g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.territory_beds_tip", view.beds(), closedBeds), mx, my);
        }
        line(g, "food", view.food(), x, y += 9, view.food() >= view.hireCost() ? GOOD : WARN);
        line(g, "marks", view.marks(), x, y += 9, WARN);
        line(g, "hall", view.hall() ? "✔" : "✖", x, y += 9, view.hall() ? GOOD : BAD);
        line(g, "warehouse", view.warehouse() ? "✔" : "✖", x, y += 9, view.warehouse() ? GOOD : BAD);
        line(g, "radius", view.radius(), x, y += 9, TEXT);
        if (view.stats().getOrDefault("s.on", 0) == 1) {
            y += 9;
            Seasons.Season sea = Seasons.Season.byOrdinal(view.stats().getOrDefault("s.season", 0));
            Component seaLbl = Component.translatable("gui.hearthholm.season").append(": ");
            text(g, seaLbl, x, y, DIM);
            int vx = x + Math.min(112, font.width(seaLbl) + 4);
            Component seaVal = Component.translatable("gui.hearthholm.season_short", sea.label(),
                    view.stats().getOrDefault("s.day", 1), view.stats().getOrDefault("s.len", 7),
                    view.stats().getOrDefault("s.year", 1));
            fitText(g, seaVal, vx, y, (left + 170) - vx, sea.color(), mx, my);
        }
        int festDays = view.stats().getOrDefault("fest.days", -1);
        if (view.stats().getOrDefault("s.on", 0) == 1 && festDays >= 0) {   // wave F1: the seasonal festival of the calendar
            y += 9;
            Component ftype = io.github.operagtx.hearthholm.town.Festivals.Type.values()[Math.floorMod(view.stats().getOrDefault("fest.type", 0), 4)].label();
            boolean ok = view.stats().getOrDefault("fest.ok", 0) == 1;
            Component fline = festDays == 0 ? Component.translatable("gui.hearthholm.fest_today", ftype)
                    : Component.translatable("gui.hearthholm.fest_in", ftype, festDays);
            if (!ok) fline = fline.copy().append(Component.translatable("gui.hearthholm.fest_need", io.github.operagtx.hearthholm.core.Balance.FESTIVAL_MIN_RESIDENTS));
            fitText(g, fline, x, y, 160, !ok ? DIM : festDays == 0 ? GOOD : WARN, mx, my);
        }
        y += 9;
        Component famSummary = Component.translatable("gui.hearthholm.families_summary",
                view.stats().getOrDefault("f.families", 0), view.stats().getOrDefault("f.children", 0));
        fitText(g, famSummary, x, y, 160, TITLE, mx, my);
        int outposts = view.stats().getOrDefault("d.outposts", 0);
        if (outposts > 0) {
            line(g, "outposts", outposts, x, y += 9, GOOD);
        }
        int greatWorks = view.stats().getOrDefault("d.great_works", 0);   // wave G4
        if (greatWorks > 0) {
            line(g, "great_works", greatWorks + " / 4", x, y += 9, 0xFFFFD35A);
        }
        y += 11;
        text(g, Component.translatable("gui.hearthholm.chronicle"), x, y, TITLE);
        int extraLines = (outposts > 0 ? 1 : 0) + (greatWorks > 0 ? 1 : 0);
        int statStep = extraLines == 0 ? 9 : extraLines == 1 ? 8 : 7;
        for (String k : new String[]{"mined", "logs", "crops", "fish", "placed", "crafted"}) {
            line(g, "stat." + k, view.stats().getOrDefault(k, 0), x, y += statStep, TEXT);
        }
        int hx = left + 178, hy = top + 52, hw = panelW - 188;
        inset(g, hx - 4, top + 50, hw + 8, 52);
        text(g, Component.translatable("gui.hearthholm.next_steps"), hx, hy, TITLE);
        hy += 11;
        if (view.hints().isEmpty()) text(g, Component.translatable("gui.hearthholm.all_good"), hx, hy, GOOD);
        for (Component hint : view.hints()) {
            if (hy > top + 88) break;
            g.text(font, "•", hx, hy, WARN, false);
            hy += g.textWithWordWrap(font, hint, hx + 8, hy, hw - 8, TEXT) + 2;
        }

        inset(g, hx - 4, top + 104, hw + 8, 26);
        Component nb = view.neighboursSummary().getString().isEmpty()
                ? Component.translatable("gui.hearthholm.neighbours_none")
                : view.neighboursSummary();
        fitText(g, nb, hx, top + 119, hw, view.neighboursSummary().getString().isEmpty() ? DIM : TEXT, mx, my);

        inset(g, hx - 4, top + 132, hw + 8, 21);
        text(g, Component.translatable("gui.hearthholm.caravan_box"), hx, top + 134, TITLE);
        int cState = view.stats().getOrDefault("c.state", 0);
        int cArchOrd = view.stats().getOrDefault("c.arch", 0);
        MerchantArchetype[] archs = MerchantArchetype.values();
        Component archLbl = archs[Math.floorMod(cArchOrd, archs.length)].label();
        Component caravanLine;
        int cColor;
        if (cState == 3) {
            caravanLine = Component.translatable("gui.hearthholm.fair_active_mins", view.stats().getOrDefault("c.mins", 1), archLbl);
            cColor = 0xFFFFD35A;
        } else if (cState == 2) {
            caravanLine = Component.translatable("gui.hearthholm.caravan_here_mins", view.stats().getOrDefault("c.mins", 1), archLbl);
            cColor = GOOD;
        } else if (cState == 1) {
            caravanLine = Component.translatable("gui.hearthholm.caravan_waiting", view.stats().getOrDefault("c.days", 0), archLbl);
            cColor = TEXT;
        } else {
            caravanLine = Component.translatable("gui.hearthholm.caravan_locked");
            cColor = DIM;
        }
        fitText(g, caravanLine, hx, top + 143, hw, cColor, mx, my);

        inset(g, hx - 4, top + 155, hw + 8, 44);
        text(g, Component.translatable("gui.hearthholm.festival"), hx, top + 157, TITLE);
        Component fs = view.festivalDays() < 0 ? Component.translatable("gui.hearthholm.festival_active")
                : view.festivalDays() == 0 ? Component.translatable("gui.hearthholm.festival_due", view.festivalCost())
                : view.festivalDays() == 1 ? Component.translatable("gui.hearthholm.festival_day1")
                : Component.translatable("gui.hearthholm.festival_days", view.festivalDays());
        int feast = view.stats().getOrDefault("feast.kind", 0), feastLeft = view.stats().getOrDefault("feast.left", 0);
        if (feast > 0 && view.festivalDays() >= 0) {   // wave W6: a big feast still works
            fs = Component.translatable("gui.hearthholm.feast_active." + io.github.operagtx.hearthholm.town.Feasts.Kind.of(feast).key(), feastLeft);
        }
        g.text(font, fit(fs, hw), hx, top + 168, view.festivalDays() < 0 || feast > 0 ? GOOD : TEXT, false);
    }

    private int stat(String k) {
        return view.stats().getOrDefault("d." + k, 0);
    }

    /** Wave C: raid log, rift status and the alarm. */
    private void defense(GuiGraphicsExtractor g) {
        int x = left + 10, y = top + 52;
        text(g, Component.translatable("gui.hearthholm.raids"), x, y, TITLE);
        int eta = stat("raid_eta");
        Component next = Component.translatable("gui.hearthholm.raid_eta." + eta);
        line(g, "raid_next", next.getString(), x, y += 12, eta == 3 ? BAD : eta == 1 ? WARN : eta == 2 ? GOOD : DIM);
        line(g, "raid_strength", stat("raid_strength"), x, y += 11, TEXT);
        if (eta == 3) line(g, "raid_alive", stat("raid_alive"), x, y += 11, BAD);
        int last = stat("raid_last");
        line(g, "raid_last", Component.translatable("gui.hearthholm.raid_result." + last).getString(), x, y += 11,
                last == 1 ? GOOD : last == 2 ? BAD : DIM);
        line(g, "raid_record", stat("raid_won") + " / " + stat("raid_lost"), x, y += 11, TEXT);
        line(g, "defenders", stat("defenders"), x, y += 11, stat("defenders") > 0 ? GOOD : WARN);
        if (stat("outposts") > 0) line(g, "outposts", stat("outposts"), x, y += 11, GOOD);
        y += 15;
        text(g, Component.translatable("gui.hearthholm.rift"), x, y, TITLE);
        Component rift = stat("rift_open") == 1 ? Component.translatable("gui.hearthholm.rift_open", stat("rift_hp"))
                : stat("rift_days") < 0 ? Component.translatable("gui.hearthholm.rift_none")
                : Component.translatable("gui.hearthholm.rift_days", stat("rift_days"));
        g.text(font, rift, x, y += 12, stat("rift_open") == 1 ? 0xFFC77DFF : TEXT, false);
        line(g, "rift_closed", stat("rift_closed"), x, y += 11, TEXT);

        int hx = left + 178, hy = top + 54, hw = panelW - 188;
        inset(g, hx - 4, hy - 4, hw + 8, 138);
        text(g, Component.translatable("gui.hearthholm.defense"), hx, hy, TITLE);
        boolean on = stat("alarm") == 1;
        g.text(font, Component.translatable(on ? "gui.hearthholm.alarm_state_on" : "gui.hearthholm.alarm_state_off"), hx, hy += 13, on ? BAD : GOOD, false);
        line2(g, "bells", stat("bells"), hx, hy += 12);
        line2(g, "gates", stat("gates"), hx, hy += 11);
        g.text(font, Component.translatable(stat("trophy") == 1 ? "gui.hearthholm.trophy_yes" : "gui.hearthholm.trophy_no"), hx, hy += 12,
                stat("trophy") == 1 ? 0xFFFFD35A : DIM, false);
        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.defense_tip"), hx, hy + 14, hw, DIM);
    }

    private void line2(GuiGraphicsExtractor g, String key, Object value, int x, int y) {
        text(g, Component.translatable("gui.hearthholm." + key).append(": "), x, y, DIM);
        g.text(font, Component.literal(String.valueOf(value)), x + 100, y, TEXT, false);
    }

    private int rows() {
        return (panelH - 80) / 22;
    }

    /** Wave W5: professions of the grown-up residents, the most numerous first. */
    private List<String> shiftProfessions() {
        java.util.Map<String, Integer> count = new java.util.LinkedHashMap<>();
        for (Views.Resident r : view.people()) {
            if ((r.familyFlags() & 3) == 0) continue;   // children
            String p = r.profession().getPath();
            if (!io.github.operagtx.hearthholm.town.Provisions.shiftable(p)) continue;
            count.merge(p, 1, Integer::sum);
        }
        for (String k : view.stats().keySet())   // a shift stays listed even when its last worker is away
            if (k.startsWith("shift.") && !k.equals("shift.min")) count.putIfAbsent(k.substring(6), 0);
        List<String> out = new java.util.ArrayList<>(count.keySet());
        out.sort((a, b) -> count.get(b) != count.get(a).intValue() ? count.get(b) - count.get(a) : a.compareTo(b));
        return out;
    }

    private int shiftRows() {
        return (panelH - 76 - 30) / 18;
    }

    private int shiftCount(String path) {
        int n = 0;
        for (Views.Resident r : view.people()) if ((r.familyFlags() & 3) != 0 && r.profession().getPath().equals(path)) n++;
        return n;
    }

    private void shifts(GuiGraphicsExtractor g, int mx, int my) {
        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.shift_help"), left + 10, top + 52, panelW - 20, DIM);
        List<String> profs = shiftProfessions();
        int y = top + 76;
        for (int i = scroll; i < profs.size() && i < scroll + shiftRows(); i++, y += 18) {
            String p = profs.get(i);
            boolean on = view.stats().getOrDefault("shift." + p, 0) == 1;
            g.fill(left + 8, y, left + panelW - 132, y + 16, on ? 0xFF4A3A1C : BG2);
            Profession prof = Professions.get(io.github.operagtx.hearthholm.Hearthholm.id(p));
            g.text(font, fit(prof.label(), 120), left + 12, y + 4, 0xFF000000 | prof.color(), false);
            text(g, "×" + shiftCount(p), left + 136, y + 4, TEXT);
            int pct = io.github.operagtx.hearthholm.town.Provisions.workHungerPercent(p);
            if (on) pct = pct * io.github.operagtx.hearthholm.core.Balance.DOUBLE_SHIFT_HUNGER_PERCENT / 100;
            Component food = Component.translatable("gui.hearthholm.shift_food", pct);
            g.text(font, fit(food, panelW - 132 - 168), left + 164, y + 4, pct > 150 ? 0xFFE0A050 : DIM, false);
            if (inside(mx, my, left + 8, y, panelW - 140, 16)) {
                g.setTooltipForNextFrame(font, Component.translatable(on ? "gui.hearthholm.shift_row_on" : "gui.hearthholm.shift_row_off",
                        io.github.operagtx.hearthholm.core.Balance.DOUBLE_SHIFT_SPEED_PERCENT), mx, my);
            }
        }
        if (profs.isEmpty()) text(g, Component.translatable("gui.hearthholm.no_people"), left + 10, top + 80, DIM);
        text(g, Component.translatable("gui.hearthholm.shift_stock", view.food(), view.stats().getOrDefault("shift.min", 0)),
                left + 156, top + panelH - 20, view.food() >= view.stats().getOrDefault("shift.min", 0) ? DIM : BAD);
    }

    private void people(GuiGraphicsExtractor g, int mx, int my) {
        if (peopleSub == 1) {
            shifts(g, mx, my);
            return;
        }
        List<Views.Resident> list = view.people();
        if (list.isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.no_people"), left + 10, top + 56, panelW - 20, DIM);
            return;
        }
        int y = top + 52;
        for (int i = scroll; i < list.size() && i < scroll + rows(); i++, y += 22) {
            Views.Resident r = list.get(i);
            boolean hover = inside(mx, my, left + 8, y, panelW - 16, 20);
            g.fill(left + 8, y, left + panelW - 8, y + 20, hover ? 0xFF26303D : BG2);
            face(g, r.profile().appearance(), r.profession(), left + 11, y + 2, 16);
            boolean devoted = r.profile().hasTrait(io.github.operagtx.hearthholm.core.Traits.DEVOTED_ID);
            if (r.hasRequest()) {
                g.outline(left + 10, y + 1, 18, 18, 0xFFFFD35A);
            }
            int nameX = left + 32;
            int nameW = 92;
            int fStage = r.familyFlags() & 3;
            boolean fMarried = (r.familyFlags() & 4) != 0;
            if (r.hasRequest()) {
                g.text(font, "!", nameX, y + 2, 0xFFFFD35A, false);
                nameX += 7;
                nameW -= 7;
            } else if (fStage == 0) {
                g.text(font, "✿", nameX, y + 2, 0xFF5CE1E6, false);
                nameX += 8;
                nameW -= 8;
            } else if (fMarried) {
                g.text(font, "♥", nameX, y + 2, 0xFFFF9AB8, false);
                nameX += 8;
                nameW -= 8;
            } else if (fStage == 2) {
                g.text(font, "★", nameX, y + 2, 0xFFD0D8E8, false);
                nameX += 8;
                nameW -= 8;
            } else if (devoted) {
                g.text(font, "♥", nameX, y + 2, 0xFFFF8A7A, false);
                nameX += 8;
                nameW -= 8;
            }
            text(g, fit(r.profile().listName(), nameW), nameX, y + 2, r.hasRequest() ? 0xFFFFE596 : TEXT);
            Profession p = Professions.get(r.profession());
            Component roleLine = fStage == 0
                    ? Component.translatable("gui.hearthholm.stage.child")
                    : p.label().copy().append(" " + "I".repeat(Math.max(1, r.level())));
            g.text(font, fit(roleLine, 92), left + 32, y + 11, fStage == 0 ? 0xFF5CE1E6 : (0xFF000000 | p.color()), false);
            g.text(font, moodFace(r.mood()) + " " + r.mood(), left + 128, y + 6, moodColor(r.mood()), false);
            bar(g, left + 160, y + 8, 28, 5, r.food() / 20f, 0xFFD08A3A);
            bar(g, left + 192, y + 8, 28, 5, r.maxHp() <= 0 ? 0 : r.hp() / (float) r.maxHp(), 0xFFD4504A);
            if (inside(mx, my, left + 192, y + 6, 28, 9)) g.setTooltipForNextFrame(font, Component.literal("HP " + r.hp() + "/" + r.maxHp()), mx, my);
            if (!r.bed()) g.text(font, "⚑", left + 224, y + 6, BAD, false);
            String status = font.plainSubstrByWidth(r.status().getString(), panelW - 242);
            text(g, status, left + 234, y + 6, DIM);
            if (hover) {
                Component tip = r.hasRequest()
                        ? Component.translatable("gui.hearthholm.request.townhall_tip").append(" · ").append(r.status())
                        : (devoted ? Component.translatable("gui.hearthholm.devoted_tip").append(" · ").append(r.status()) : r.status());
                g.setTooltipForNextFrame(font, tip, mx, my);
            }
        }
        if (list.size() > rows()) {
            text(g, (scroll + 1) + "-" + Math.min(list.size(), scroll + rows()) + " / " + list.size(), left + panelW - 60, top + panelH - 18, DIM);
        }
    }

    private void hire(GuiGraphicsExtractor g, int mx, int my) {
        List<SettlerProfile> cands = view.candidates();
        for (int i = 0; i < cands.size(); i++) {
            SettlerProfile p = cands.get(i);
            int x = left + 10 + i * 128, y = top + 50;
            int cardW = 122;
            inset(g, x, y, cardW, 144);
            if (p.legendary()) g.outline(x + 1, y + 1, cardW - 2, 142, 0xFFE8B84A);
            face(g, p.appearance(), Professions.UNEMPLOYED_ID, x + (cardW - 24) / 2, y + 4, 24);
            Component name = p.legendary() ? p.listName() : p.name();
            g.text(font, name, x + cardW / 2 - font.width(name) / 2, y + 30, p.legendary() ? 0xFFFFD35A : TITLE, false);
            if (p.legendary()) {
                Component title = p.titleText().copy().withStyle(net.minecraft.ChatFormatting.GOLD);
                g.text(font, title, x + cardW / 2 - font.width(title) / 2, y + 39, 0xFFFFD35A, false);
                g.text(font, "★", x + cardW - 13, y + 4, 0xFFFFD35A, false);
                if (inside(mx, my, x + 2, y + 2, cardW - 4, 12) || inside(mx, my, x + 2, y + 28, cardW - 4, 20))
                    g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.legendary.tip"), mx, my);
            }
            g.text(font, p.female() ? "♀" : "♂", x + 4, y + 4, p.female() ? 0xFFE58FB4 : 0xFF7FA8E0, false);
            int sy = y + (p.legendary() ? 50 : 41);
            int step = p.legendary() ? 9 : 10;
            for (Stat st : Stat.values()) {
                Component lbl = Component.translatable("stat.hearthholm." + st.name().toLowerCase() + ".short");
                text(g, lbl, x + 6, sy, DIM);
                bar(g, x + 36, sy + 1, 60, 6, p.stat(st) / 10f, 0xFF8BB0D8);
                text(g, String.valueOf(p.stat(st)), x + 102, sy, TEXT);
                if (inside(mx, my, x + 2, sy - 1, cardW - 4, 10)) g.setTooltipForNextFrame(font, st.label(), mx, my);
                sy += step;
            }
            int tx = x + 6;
            for (Trait t : p.traitList()) {
                Component lbl = t.label();
                text(g, lbl, tx, sy + 1, WARN);
                if (inside(mx, my, tx, sy, font.width(lbl), 10)) g.setTooltipForNextFrame(font, t.description(), mx, my);
                tx += font.width(lbl) + 6;
            }
            sy += 13;
            for (Profession pr : bestFor(p, 2)) {
                text(g, fit(pr.label(), 70), x + 6, sy, 0xFF000000 | pr.color());
                text(g, stars(pr.aptitude(p)), x + cardW - 38, sy, WARN);
                sy += 10;
            }
        }
        int y = top + panelH - 30;
        text(g, Component.translatable("gui.hearthholm.hire_cost", view.hireCost(), view.food()), left + 8, y, view.food() >= view.hireCost() ? TEXT : WARN);
        Component req = view.residents() >= view.cap()
                ? Component.translatable("gui.hearthholm.cap_reached", view.cap()).withStyle(ChatFormatting.RED)
                : view.freeBeds() <= 0 ? Component.translatable("gui.hearthholm.need_bed").withStyle(ChatFormatting.RED)
                : Component.translatable("gui.hearthholm.hire_ready", view.freeBeds());
        g.text(font, req, left + 8, y + 12, TEXT, false);
    }

    private void chronicle(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8;
        int w = panelW - 16;
        inset(g, x, top + 49, w, 21);
        Component summary = Component.translatable("gui.hearthholm.chronicle.summary", view.fallen().size(), view.memorialCount());
        text(g, summary, x + 6, top + 55, TITLE);

        Component morale = view.heroMoraleActive()
                ? Component.translatable("gui.hearthholm.chronicle.morale_on",
                        io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_DMG_PERCENT,
                        io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_ARMOR)
                : Component.translatable("gui.hearthholm.chronicle.morale_off");
        int mw = font.width(morale);
        int mxPos = x + w - 6 - mw;
        g.text(font, morale, mxPos, top + 55, view.heroMoraleActive() ? 0xFFFFD35A : DIM, false);
        if (view.heroMoraleActive() && inside(mx, my, mxPos, top + 53, mw, 12)) {
            g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.chronicle.morale_tip",
                    io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_DMG_PERCENT,
                    io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_ARMOR,
                    io.github.operagtx.hearthholm.core.Balance.MOOD_FOR_THE_FALLEN), mx, my);
        }

        int listY = top + 93;
        int maxRows = 4;
        int rowStep = 27;

        if (chronicleSub == 2) {
            var list = view.ballads();
            if (list.isEmpty()) {
                inset(g, x, listY, w, 54);
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.songbook.empty"), x + 10, listY + 18, w - 20, DIM);
                return;
            }
            for (int i = scroll; i < list.size() && i < scroll + maxRows; i++, listY += rowStep) {
                var b = list.get(i);
                inset(g, x, listY, w, 25);
                String note = b.sung() ? "♪" : "✦";
                text(g, note, x + 6, listY + 8, b.sung() ? GOOD : WARN);
                int maxW = w - 122;
                fitText(g, b.title(), x + 18, listY + 3, maxW, TITLE, mx, my);
                Component sub = Component.translatable("gui.hearthholm.chronicle.day", b.day()).append(" · ").append(b.person());
                fitText(g, sub, x + 18, listY + 14, maxW, TEXT, mx, my);
            }
            if (list.size() > maxRows) {
                text(g, (scroll + 1) + "-" + Math.min(list.size(), scroll + maxRows) + " / " + list.size(),
                        left + panelW - 58, top + panelH - 13, DIM);
            }
            return;
        }

        if (chronicleSub == 1) {
            var list = view.fallen();
            if (list.isEmpty()) {
                inset(g, x, listY, w, 54);
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.chronicle.no_heroes"), x + 10, listY + 18, w - 20, DIM);
                return;
            }
            for (int i = scroll; i < list.size() && i < scroll + maxRows; i++, listY += rowStep) {
                var h = list.get(i);
                inset(g, x, listY, w, 25);
                if (h.memorialPos() != null && h.defender()) g.outline(x, listY, w, 25, 0xFFE8B84A);
                face(g, h.profile().appearance(), h.profession(), x + 4, listY + 2, 20);
                Profession prof = Professions.get(h.profession());

                Component status = h.memorialPos() != null
                        ? Component.translatable("gui.hearthholm.chronicle.memorial_yes")
                        : Component.translatable("gui.hearthholm.chronicle.memorial_no");
                int sw = font.width(status);
                int statusColor = h.memorialPos() != null ? 0xFFFFD35A : DIM;
                g.text(font, status, x + w - 6 - sw, listY + 4, statusColor, false);
                if (h.memorialPos() != null && inside(mx, my, x + w - 8 - sw, listY + 2, sw + 4, 12)) {
                    var p = h.memorialPos();
                    g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.chronicle.memorial_pos_tip", p.getX(), p.getY(), p.getZ()), mx, my);
                }

                int textMaxW = w - 42 - sw - 8;
                Component line1 = h.profile().listName().copy()
                        .append(" · ").append(prof.label().copy().withColor(prof.color()))
                        .append(" (" + Component.translatable("gui.hearthholm.level", h.level()).getString() + ")");
                fitText(g, line1, x + 28, listY + 3, textMaxW, TITLE, mx, my);
                Component line2 = Component.translatable("gui.hearthholm.chronicle.day", h.day()).append(" · ").append(h.cause());
                fitText(g, line2, x + 28, listY + 14, textMaxW, TEXT, mx, my);
            }
            if (list.size() > maxRows) {
                text(g, (scroll + 1) + "-" + Math.min(list.size(), scroll + maxRows) + " / " + list.size(),
                        left + panelW - 58, top + panelH - 13, DIM);
            }
            return;
        }

        var entries = view.chronicle();
        if (entries.isEmpty()) {
            inset(g, x, listY, w, 54);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.chronicle.empty"), x + 10, listY + 18, w - 20, DIM);
            return;
        }
        for (int i = scroll; i < entries.size() && i < scroll + maxRows; i++, listY += rowStep) {
            var e = entries.get(i);
            inset(g, x, listY, w, 25);
            int accent = chronicleAccent(e.kind());
            Component dayLbl = Component.translatable("gui.hearthholm.chronicle.day", e.day());
            fitText(g, dayLbl, x + 5, listY + 8, 42, accent, mx, my);

            io.github.operagtx.hearthholm.settlement.FallenHero matched = null;
            if (e.heroId() != null) {
                for (var fh : view.fallen()) if (fh.id().equals(e.heroId())) { matched = fh; break; }
            }
            if (matched != null) {
                face(g, matched.profile().appearance(), matched.profession(), x + 50, listY + 4, 16);
            } else {
                g.text(font, chronicleIcon(e.kind()), x + 54, listY + 8, accent, false);
            }

            int msgX = x + 71;
            int msgW = w - 77;
            var wrapped = font.split(e.text(), msgW);
            if (wrapped.size() <= 1) {
                g.text(font, e.text(), msgX, listY + 8, TEXT, false);
            } else {
                g.text(font, wrapped.get(0), msgX, listY + 3, TEXT, false);
                g.text(font, wrapped.get(1), msgX, listY + 13, TEXT, false);
                if (wrapped.size() > 2 && inside(mx, my, msgX, listY, msgW, 25)) {
                    g.setTooltipForNextFrame(font, e.text(), mx, my);
                }
            }
        }
        if (entries.size() > maxRows) {
            text(g, (scroll + 1) + "-" + Math.min(entries.size(), scroll + maxRows) + " / " + entries.size(),
                    left + panelW - 58, top + panelH - 13, DIM);
        }
    }

    private static int chronicleAccent(String kind) {
        return switch (kind) {
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_FALLEN_HERO -> 0xFFFF8A7A;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MEMORIAL -> 0xFFFFD35A;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MENTORSHIP -> 0xFF5CE1E6;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_RAID_WON -> GOOD;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_RAID_LOST -> BAD;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_DEVOTED -> 0xFFFF9A76;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_FAIR, io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_FESTIVAL -> 0xFFFFD35A;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_WEDDING -> 0xFFFF9AB8;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_BIRTH -> 0xFF5CE1E6;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_GROWN -> GOOD;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_EXPEDITION -> 0xFF6CD6FF;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_STORY -> 0xFFFFB347;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MASTERPIECE,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MASTERPIECE_GIFT,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MASTERPIECE_SOLD -> 0xFFFFD35A;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_ROAD,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_CONVOY -> 0xFF6CD6FF;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_HARBOR -> 0xFF5CB8E6;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_TRADE,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_CONTEST,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_UNION -> 0xFFFFD35A;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_AID -> GOOD;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_RELATION -> 0xFFCE93D8;
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MIGRANT -> GOOD;
            default -> TITLE;
        };
    }

    private static String chronicleIcon(String kind) {
        return switch (kind) {
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_FALLEN_HERO,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_RAID_WON,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_RAID_LOST -> "⚔";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MEMORIAL,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MASTERPIECE_GIFT -> "✦";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MENTORSHIP,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MASTERPIECE -> "★";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MASTERPIECE_SOLD -> "◆";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_DEVOTED,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_WEDDING -> "♥";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_BIRTH -> "✿";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_GROWN,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_MIGRANT -> "✦";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_FAIR,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_FESTIVAL,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_EXPEDITION -> "⚑";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_ROAD,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_CONVOY -> "➜";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_HARBOR -> "⚓";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_TRADE -> "⚖";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_CONTEST,
                    io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_UNION -> "★";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_AID -> "⚔";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_RELATION -> "✦";
            case io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_STORY -> "✠";
            default -> "•";
        };
    }

    private void buildings(GuiGraphicsExtractor g) {
        int y = top + 52;
        if (view.buildings().isEmpty()) text(g, Component.translatable("gui.hearthholm.no_buildings"), left + 10, y + 4, DIM);
        for (int i = scroll; i < view.buildings().size() && i < scroll + rows() - 1; i++, y += 22) {
            Views.Building b = view.buildings().get(i);
            g.fill(left + 8, y, left + panelW - 8, y + 20, BG2);
            Component title = BuildingRecord.title(b.roles());
            text(g, font.plainSubstrByWidth(title.getString(), 124), left + 12, y + 2, TITLE);
            text(g, b.anchor().getX() + ", " + b.anchor().getY() + ", " + b.anchor().getZ(), left + 12, y + 11, DIM);
            Component info = Component.translatable("gui.hearthholm.building_info", b.beds(), b.containers(), b.comfort());
            text(g, font.plainSubstrByWidth(info.getString(), panelW - 152), left + 140, y + 2, TEXT);
            if (b.problem().isEmpty()) {
                Component ok = Component.translatable("gui.hearthholm.valid");
                if ((b.roles() & (io.github.operagtx.hearthholm.crafting.Workshop.MASONRY.role() | io.github.operagtx.hearthholm.crafting.Workshop.SMITHY.role())) != 0)
                    ok = ok.copy().append(" · ").append(Component.translatable(
                            (b.features() & BuildingRecord.FURNACE) != 0 ? "gui.hearthholm.furnace_yes" : "gui.hearthholm.furnace_no"));
                text(g, ok, left + 140, y + 11, GOOD);
            }
            else text(g, Component.translatable("problem.hearthholm." + b.problem()), left + 140, y + 11, BAD);
        }
        g.textWithWordWrap(font, Component.translatable("gui.hearthholm.room_rules"), left + 176, top + panelH - 30, panelW - 186, DIM);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (tab == PEOPLE && peopleSub == 0) {
            int y = top + 52;
            for (int i = scroll; i < view.people().size() && i < scroll + rows(); i++, y += 22) {
                if (inside(e.x(), e.y(), left + 8, y, panelW - 16, 20)) {
                    send(Payloads.TownHallAction.OPEN_RESIDENT, i, "");
                    return true;
                }
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (tab == CHRONICLE) {
            int size = chronicleSub == 2 ? view.ballads().size()
                    : chronicleSub == 1 ? view.fallen().size() : view.chronicle().size();
            scroll = Math.max(0, Math.min(Math.max(0, size - 4), scroll - (int) Math.signum(sy)));
            if (chronicleSub == 2) rebuildWidgets();
            return true;
        }
        if (tab == COUNCIL) {
            int propH = view.councilProposal().getString().isEmpty() ? 14 : 22;
            int listY = top + 123 + propH + 13;
            int total = 0;
            for (Component dec : view.decrees()) total += font.split(dec, panelW - 20).size();
            int visible = Math.max(1, (top + panelH - 7 - listY) / 9);
            int maxScroll = Math.max(0, total - visible);
            scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.signum(sy)));
            return true;
        }
        if (tab == PEOPLE && peopleSub == 1) {   // wave W5: shift rows are buttons, rebuild them
            int max = Math.max(0, shiftProfessions().size() - shiftRows());
            int next = Math.max(0, Math.min(max, scroll - (int) Math.signum(sy)));
            if (next != scroll) {
                scroll = next;
                rebuildWidgets();
            }
            return true;
        }
        int size = tab == PEOPLE ? view.people().size() : tab == BUILDINGS ? view.buildings().size() : 0;
        scroll = Math.max(0, Math.min(Math.max(0, size - rows() + 1), scroll - (int) Math.signum(sy)));
        return true;
    }
}
