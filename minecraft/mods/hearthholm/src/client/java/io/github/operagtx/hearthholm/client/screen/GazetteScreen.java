package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.town.gazette.GazetteIssue;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave B1: Client screen for "The Herald" town gazette rendered on {@code textures/gui/gazette.png} (240x200).
 * Draws masthead between side flame ornaments (x 32..208, y 10..29) and two independently scissored columns.
 */
public final class GazetteScreen extends HhScreen {
    private static final Identifier TEX = Hearthholm.id("textures/gui/gazette.png");
    private static final int INK = 0xFF463826;
    private static final int HEADER = 0xFF7A2E1C;
    private static final int MUTED = 0xFF6B5941;
    private static final float COL_SCALE = 0.75f;
    private static final int COL_WRAP_W = 136;

    private final Payloads.OpenGazette data;
    private int issueIndex;
    private boolean kingdom;
    private int leftScroll, rightScroll;

    private record Line(FormattedCharSequence text, int color) {}

    public GazetteScreen(Payloads.OpenGazette data) {
        super(Component.translatable("gazette.hearthholm.masthead", data.townName()), 240, 200);
        this.data = data;
    }

    public static void show(Payloads.OpenGazette payload) {
        Minecraft.getInstance().setScreenAndShow(new GazetteScreen(payload));
    }

    @Override
    protected void init() {
        left = (width - panelW) / 2;
        top = Math.max(4, (height - panelH - 18) / 2);
        if (!data.issues().isEmpty()) button(Component.translatable(kingdom ? "kingdom.hearthholm.local" : "kingdom.hearthholm.tab"),
                left+82, top+panelH+2, 76,15, b -> toggleKingdom());
        if (data.issues().size() > 1) {
            Button prev = button(Component.literal("◀ ").append(Component.translatable("gui.hearthholm.gazette.prev")),
                    left + 12, top + panelH + 2, 68, 15, b -> {
                        if (issueIndex + 1 < data.issues().size()) {
                            issueIndex++;
                            leftScroll = 0;
                            rightScroll = 0;
                            rebuildWidgets();
                        }
                    });
            prev.active = issueIndex + 1 < data.issues().size();

            Button next = button(Component.translatable("gui.hearthholm.gazette.next").append(" ▶"),
                    left + panelW - 80, top + panelH + 2, 68, 15, b -> {
                        if (issueIndex > 0) {
                            issueIndex--;
                            leftScroll = 0;
                            rightScroll = 0;
                            rebuildWidgets();
                        }
                    });
            next.active = issueIndex > 0;
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x90000000);
        g.blit(RenderPipelines.GUI_TEXTURED, TEX, left, top, 0f, 0f, 240, 200, 256, 256);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        drawMasthead(g);

        List<GazetteIssue> issues = data.issues();
        if (issues.isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gazette.hearthholm.no_issue"), left + 16, top + 58, panelW - 32, INK, false);
            drawFooter(g);
            return;
        }

        GazetteIssue issue = issues.get(Math.min(issueIndex, issues.size() - 1));
        Component sub = Component.translatable("gazette.hearthholm.issue", issue.number(), issue.day());
        drawCenteredScaled(g, sub, left + 120, top + 21, 172, 0.75f, MUTED);

        List<Line> leftLines = buildLeftColumn(issue);
        List<Line> rightLines = buildRightColumn(issue);
        if (kingdom) {
            leftLines = new ArrayList<>();
            rightLines = new ArrayList<>();
            addHeader(leftLines, "kingdom.hearthholm.head");
            for (var r : issue.kingdom()) addWrapped(leftLines,r.text(),INK);
            addHeader(rightLines, "kingdom.hearthholm.top");
            addWrapped(rightLines, Component.translatable("kingdom.hearthholm.columns"), MUTED);
            for (var r : issue.ranking()) addWrapped(rightLines,r.text(),INK);
        }

        renderColumn(g, left + 8, top + 39, 106, 146, leftLines, leftScroll);
        renderColumn(g, left + 125, top + 39, 107, 146, rightLines, rightScroll);
        drawFooter(g);
    }

    public void toggleKingdom() {
        kingdom = !kingdom;
        leftScroll = rightScroll = 0;
        rebuildWidgets();
    }

    private void drawMasthead(GuiGraphicsExtractor g) {
        Component mast = Component.translatable("gazette.hearthholm.masthead", data.townName());
        drawCenteredScaled(g, mast, left + 120, top + 10, 172, 1.0f, HEADER);
    }

    private void drawFooter(GuiGraphicsExtractor g) {
        Component footer = Component.translatable("gazette.hearthholm.footer");
        drawCenteredScaled(g, footer, left + 120, top + 190, 224, 0.65f, MUTED);
    }

    private void drawCenteredScaled(GuiGraphicsExtractor g, Component c, int centerX, int y, int maxW, float baseScale, int color) {
        int rawW = Math.max(1, font.width(c));
        float scale = Math.min(baseScale, maxW / (float) rawW);
        int drawX = Math.round(centerX - rawW * scale / 2f);
        g.pose().pushMatrix();
        g.pose().translate(drawX, y);
        g.pose().scale(scale, scale);
        g.text(font, c, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private List<Line> buildLeftColumn(GazetteIssue issue) {
        List<Line> lines = new ArrayList<>();
        addHeader(lines, "gazette.hearthholm.section.headline");
        Component hl = Component.translatable("gazette.hearthholm.headline." + issue.headlineKind(),
                issue.headlineTown(), issue.headlinePerson(), issue.headlineThing());
        addWrapped(lines, hl, INK);
        if (!issue.balladTitle().getString().isBlank()) {
            addWrapped(lines, Component.translatable("gazette.hearthholm.headline.ballad",
                    issue.headlineTown(), issue.headlinePerson(), issue.balladTitle()), HEADER);
        }
        lines.add(new Line(FormattedCharSequence.EMPTY, INK));

        addHeader(lines, "gazette.hearthholm.section.news");
        if (issue.news().isEmpty()) {
            addWrapped(lines, Component.translatable("gazette.hearthholm.no_news"), MUTED);
        } else {
            for (var n : issue.news()) {
                addWrapped(lines, Component.translatable("gazette.hearthholm.news_line", n.day(), n.text()), INK);
            }
        }
        return lines;
    }

    private List<Line> buildRightColumn(GazetteIssue issue) {
        List<Line> lines = new ArrayList<>();
        addHeader(lines, "gazette.hearthholm.section.gossip");
        for (var gs : issue.gossip()) {
            addWrapped(lines, Component.translatable("gazette.hearthholm.gossip." + gs.variant(), gs.first(), gs.second()), INK);
        }
        lines.add(new Line(FormattedCharSequence.EMPTY, INK));

        if (!issue.ads().isEmpty()) {
            addHeader(lines, "gazette.hearthholm.section.ads");
            for (var ad : issue.ads()) {
                addWrapped(lines, Component.translatable("gazette.hearthholm.ad." + ad.key(), ad.arg1(), ad.arg2()), INK);
            }
            lines.add(new Line(FormattedCharSequence.EMPTY, INK));
        }

        addHeader(lines, "gazette.hearthholm.section.almanac");
        var alm = issue.almanac();
        Seasons.Season season = Seasons.Season.byOrdinal(alm.seasonOrdinal());
        addWrapped(lines, Component.translatable("gazette.hearthholm.almanac.season",
                season.label(), alm.seasonDay(), alm.seasonLen()), INK);
        if (!alm.nextFestivalKey().isBlank()) {
            addWrapped(lines, Component.translatable("gazette.hearthholm.almanac.festival",
                    Component.translatable(alm.nextFestivalKey()), alm.nextFestivalDays()), INK);
        }
        addWrapped(lines, Component.translatable("gazette.hearthholm.almanac.weather." + alm.weatherKey()), MUTED);
        return lines;
    }

    private void addHeader(List<Line> out, String key) {
        addWrapped(out, Component.translatable(key), HEADER);
    }

    private void addWrapped(List<Line> out, Component text, int color) {
        for (FormattedCharSequence seq : font.split(text, COL_WRAP_W)) {
            out.add(new Line(seq, color));
        }
    }

    private void renderColumn(GuiGraphicsExtractor g, int x, int y, int w, int h, List<Line> lines, int scrollLines) {
        int maxLines = Math.max(1, (int) Math.floor((h - 9f * COL_SCALE) / (10f * COL_SCALE)) + 1);
        g.enableScissor(x, y, x + w, y + h);
        int start = Math.max(0, Math.min(Math.max(0, lines.size() - maxLines), scrollLines));
        int drawY = 0;
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(COL_SCALE, COL_SCALE);
        for (int i = start; i < lines.size(); i++) {
            if ((drawY + 9f) * COL_SCALE > h) break;
            Line line = lines.get(i);
            if (line.text != FormattedCharSequence.EMPTY) {
                g.text(font, line.text, 0, drawY, line.color, false);
            }
            drawY += 10;
        }
        g.pose().popMatrix();
        g.disableScissor();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int delta = -(int) Math.signum(sy);
        if (mx < left + 120) {
            leftScroll = Math.max(0, leftScroll + delta);
        } else {
            rightScroll = Math.max(0, rightScroll + delta);
        }
        return true;
    }
}
