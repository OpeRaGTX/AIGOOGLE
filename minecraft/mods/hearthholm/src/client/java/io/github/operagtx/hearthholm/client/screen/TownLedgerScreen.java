package io.github.operagtx.hearthholm.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * Wave WAR1: the "Chronicle of Towns". Every town of the server (highest honor first) with its owner, town hall
 * coordinates, residents, tier, honor and marks, then the NPC villages. The reader's own town is gold.
 */
public final class TownLedgerScreen extends HhScreen {
    private static final int ROWS = 13, ROW_H = 14;
    private static final int RED = 0xFFE0473C;
    private static final String[] TIERS = {"camp", "hamlet", "village", "town", "city"};
    private CompoundTag view;
    private int scroll;

    private TownLedgerScreen(CompoundTag view) {
        super(Component.translatable("gui.hearthholm.ledger_title"), 420, 238);
        this.view = view;
    }

    public static void show(CompoundTag view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof TownLedgerScreen s) s.view = view;
        else mc.setScreenAndShow(new TownLedgerScreen(view));
    }

    public int rowCount() { return WarTableScreen.list(view, "rows").size(); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        int x = left + 10, y = top + 8;
        g.item(new ItemStack(Items.WRITABLE_BOOK), x, y - 3);
        HhTheme.header(g, font, Component.translatable("gui.hearthholm.ledger_title"), x + 20, y, panelW - 40);
        List<CompoundTag> rows = WarTableScreen.list(view, "rows");
        text(g, Component.translatable("gui.hearthholm.ledger_count", rows.size()), left + panelW - 90, y, DIM);
        int[] col = {x, x + 16, x + 110, x + 176, x + 238, x + 262, x + 306, x + 359};
        int hy = top + 26;
        String[] heads = {"#", "ledger_col_town", "ledger_col_owner", "ledger_col_hall", "ledger_col_res", "ledger_col_tier", "ledger_col_honor", "ledger_col_season"};
        for (int i = 0; i < heads.length; i++) text(g, i == 0 ? Component.literal("#") : Component.translatable("gui.hearthholm." + heads[i]), col[i], hy, DIM);
        g.fill(x, hy + 10, left + panelW - 10, hy + 11, HhTheme.BORDER);
        int ry0 = hy + 14;
        for (int i = 0; i < ROWS && scroll + i < rows.size(); i++) {
            CompoundTag r = rows.get(scroll + i);
            int ry = ry0 + i * ROW_H;
            boolean vil = r.getBooleanOr("vil", false), mine = r.getBooleanOr("mine", false);
            if ((scroll + i) % 2 == 0) g.fill(x - 2, ry - 2, left + panelW - 8, ry + ROW_H - 3, 0x14FFFFFF);
            if (mine) g.outline(x - 2, ry - 2, panelW - 16, ROW_H - 1, HhTheme.ACCENT);
            int c = mine ? HhTheme.ACCENT : vil ? 0xFF9AD27A : TEXT;
            text(g, String.valueOf(scroll + i + 1), col[0], ry, DIM);
            var townName = WarTableScreen.comp(r, "name");
            int titles = r.getIntOr("titles",0);
            if (titles != 0) townName = Component.literal("★ ").append(townName).append(" · ")
                    .append(io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.title(titles));
            if (!vil) text(g, String.valueOf(r.getLongOr("season",0)), col[7],ry,WARN);
            fitText(g, townName, col[1], ry, 90, c, mx, my);
            text(g, fit(vil ? Component.translatable("gui.hearthholm.ledger_npc") : Component.literal(r.getStringOr("owner", "?")), 62), col[2], ry, vil ? DIM : TEXT);
            text(g, r.getIntOr("x", 0) + ", " + r.getIntOr("z", 0), col[3], ry, TEXT);
            text(g, String.valueOf(r.getIntOr("res", 0)), col[4], ry, TEXT);
            int tier = r.getIntOr("tier", -1);
            if (tier >= 0) text(g, fit(Component.translatable("tier.hearthholm." + TIERS[Math.min(4, tier)]), 44), col[5], ry, TEXT);
            int honor = r.getIntOr("honor", -1);
            if (honor >= 0) {
                text(g, String.valueOf(honor), col[6], ry, WarTableScreen.honorColor(honor));
                bar(g, col[6] + 16, ry + 2, 18, 4, honor / 100f, WarTableScreen.honorColor(honor));
                Component mark = marks(r);
                if (mark != null) fitText(g, mark, col[6] + 38, ry, col[7] - col[6] - 39, markColor(r), mx, my);
            }
        }
        if (rows.isEmpty()) text(g, Component.translatable("gui.hearthholm.ledger_empty"), x, ry0, DIM);
        text(g, Component.translatable("gui.hearthholm.ledger_hint"), x, top + panelH - 14, DIM);
        super.extractRenderState(g, mx, my, pt);
    }

    private static Component marks(CompoundTag r) {
        if (r.getBooleanOr("traitor", false)) return Component.translatable("gui.hearthholm.war_tag_traitor");
        if (r.getIntOr("shield", 0) > 0) return Component.translatable("gui.hearthholm.war_tag_shield", r.getIntOr("shield", 0));
        if (r.getIntOr("newbie", 0) > 0) return Component.translatable("gui.hearthholm.war_tag_newbie", r.getIntOr("newbie", 0));
        if (r.getIntOr("rw", 0) + r.getIntOr("dw", 0) > 0)
            return Component.translatable("gui.hearthholm.ledger_record", r.getIntOr("rw", 0), r.getIntOr("dw", 0));
        return null;
    }

    private static int markColor(CompoundTag r) {
        if (r.getBooleanOr("traitor", false)) return RED;
        if (r.getIntOr("shield", 0) > 0) return HhTheme.CYAN;
        if (r.getIntOr("newbie", 0) > 0) return GOOD;
        return DIM;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scroll = Math.max(0, Math.min(Math.max(0, rowCount() - ROWS), scroll - (int) Math.signum(sy)));
        return true;
    }
}
