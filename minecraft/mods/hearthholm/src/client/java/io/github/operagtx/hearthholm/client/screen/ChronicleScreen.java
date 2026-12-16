package io.github.operagtx.hearthholm.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.path.FounderPathClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CHR: the Founder's Chronicle - an open book. The first spread is the founder's path and the contents; then every
 * chapter opens with a title page and its article list, and each article gets a page of its own: icon, title, a few
 * lines of text and the recipe of the chosen item. An article with a picture always starts a spread, and its picture
 * fills the facing page (click to enlarge). Chapters and articles live in {@code assets/hearthholm/chronicle.json}
 * (written by {@code tools/chr_book.py}), texts under {@code chr.hearthholm.*}.
 */
public final class ChronicleScreen extends HhScreen {
    public static final int BOOK_W = 384, BOOK_H = 240;
    private static final Identifier TEX = Hearthholm.id("textures/gui/chronicle.png");
    private static final int INK = 0xFF463826, HEAD = 0xFF7A2E1C, MUTED = 0xFF6B5941, GREEN = 0xFF4F7A2E,
            BLUE = 0xFF2E5E7A, HOVER = 0x1E463826, SLOT = 0xFFE6D3A8, SLOT_EDGE = 0xFFA88E64;
    /** Text boxes of the two pages, relative to the book. */
    private static final int LX = 22, RX = 205, PW = 158, PY = 16, PB = 208;
    private static final int SHOT_W = 480, SHOT_H = 270;

    /** One recipe picture: grid of ingredient ids ("ns:item" or "#ns:tag", null = empty). */
    public record Entry(String id, int count, String kind, int w, int h, List<String> grid) {}
    public record Art(String id, List<String> items, String shot, boolean titled, int chapter) {}
    public record Chap(String id, String icon, List<Art> arts) {}
    public enum Kind { PATH, CONTENTS, TITLE, INDEX, ARTICLE, SHOT, BLANK }
    public record Page(Kind kind, int chapter, Art art) {}
    private record Hit(int x, int y, int w, int h, Runnable run) {}

    private static List<Entry> recipes;
    private static List<Chap> chapters;
    private static List<Page> pages;
    private static final Map<String, Integer> selected = new HashMap<>();
    private static final Map<Identifier, Boolean> exists = new HashMap<>();
    private static int lastSpread;

    private int spread;
    private Art zoom;
    private final List<Hit> hits = new ArrayList<>();

    public ChronicleScreen(int spread) {
        super(Component.translatable("gui.hearthholm.guide"), BOOK_W, BOOK_H);
        this.spread = Math.max(0, Math.min(spreads() - 1, spread));
    }

    // ---------------------------------------------------------------- data

    /** Recipes of the mod, read from {@code assets/hearthholm/recipe_book.json} (generated next to the data recipes). */
    public static List<Entry> recipes() {
        if (recipes != null) return recipes;
        List<Entry> out = new ArrayList<>();
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(Hearthholm.id("recipe_book.json"));
            if (res.isPresent()) try (Reader r = res.get().openAsReader()) {
                for (JsonElement el : JsonParser.parseReader(r).getAsJsonArray()) {
                    JsonObject o = el.getAsJsonObject();
                    List<String> grid = new ArrayList<>();
                    for (JsonElement g : o.getAsJsonArray("grid")) {
                        if (g.isJsonNull()) grid.add(null);
                        else if (g.isJsonArray()) grid.add(g.getAsJsonArray().isEmpty() ? null : g.getAsJsonArray().get(0).getAsString());
                        else grid.add(g.getAsString());
                    }
                    out.add(new Entry(o.get("id").getAsString(), o.get("count").getAsInt(), o.get("kind").getAsString(),
                            o.get("w").getAsInt(), o.get("h").getAsInt(), grid));
                }
            }
        } catch (Exception e) {
            Hearthholm.LOG.warn("Hearthholm: recipe book list unreadable", e);
        }
        if (!out.isEmpty()) recipes = out;
        return out;
    }

    public static List<Chap> chapters() {
        if (chapters != null) return chapters;
        List<Chap> out = new ArrayList<>();
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(Hearthholm.id("chronicle.json"));
            if (res.isPresent()) try (Reader r = res.get().openAsReader()) {
                JsonArray arr = JsonParser.parseReader(r).getAsJsonObject().getAsJsonArray("chapters");
                for (JsonElement el : arr) {
                    JsonObject c = el.getAsJsonObject();
                    List<Art> arts = new ArrayList<>();
                    for (JsonElement ae : c.getAsJsonArray("articles")) {
                        JsonObject a = ae.getAsJsonObject();
                        List<String> items = new ArrayList<>();
                        for (JsonElement i : a.getAsJsonArray("items")) items.add(i.getAsString());
                        arts.add(new Art(a.get("id").getAsString(), items, a.has("shot") ? a.get("shot").getAsString() : null,
                                a.has("title"), out.size()));
                    }
                    out.add(new Chap(c.get("id").getAsString(), c.get("icon").getAsString(), arts));
                }
            }
        } catch (Exception e) {
            Hearthholm.LOG.warn("Hearthholm: chronicle unreadable", e);
        }
        if (!out.isEmpty()) chapters = out;
        return out;
    }

    /** Lays the book out: path + contents, then per chapter a title/index spread and the articles (pictures face them). */
    public static List<Page> pages() {
        if (pages != null && chapters != null) return pages;
        List<Page> out = new ArrayList<>();
        out.add(new Page(Kind.PATH, -1, null));
        out.add(new Page(Kind.CONTENTS, -1, null));
        List<Chap> cs = chapters();
        for (int ci = 0; ci < cs.size(); ci++) {
            out.add(new Page(Kind.TITLE, ci, null));
            out.add(new Page(Kind.INDEX, ci, null));
            List<Art> queue = new ArrayList<>(cs.get(ci).arts());
            while (!queue.isEmpty()) {
                Art a = queue.remove(0);
                if (a.shot() != null && out.size() % 2 == 1) {
                    int j = -1;
                    for (int k = 0; k < queue.size() && j < 0; k++) if (queue.get(k).shot() == null) j = k;
                    out.add(j >= 0 ? new Page(Kind.ARTICLE, ci, queue.remove(j)) : new Page(Kind.BLANK, ci, null));
                }
                out.add(new Page(Kind.ARTICLE, ci, a));
                if (a.shot() != null) out.add(new Page(Kind.SHOT, ci, a));
            }
            if (out.size() % 2 == 1) out.add(new Page(Kind.BLANK, ci, null));
        }
        pages = out;
        return out;
    }

    public static int spreads() { return Math.max(1, pages().size() / 2); }

    public static int chapterSpread(int ci) {
        List<Page> ps = pages();
        for (int i = 0; i < ps.size(); i++) if (ps.get(i).kind() == Kind.TITLE && ps.get(i).chapter() == ci) return i / 2;
        return 0;
    }

    public static int articleSpread(String id) {
        List<Page> ps = pages();
        for (int i = 0; i < ps.size(); i++) if (ps.get(i).kind() == Kind.ARTICLE && ps.get(i).art().id().equals(id)) return i / 2;
        return -1;
    }

    /** Articles of a chapter in the order of the pages. */
    private static List<Art> articlesInOrder(int ci) {
        List<Art> out = new ArrayList<>();
        for (Page p : pages()) if (p.kind() == Kind.ARTICLE && p.chapter() == ci) out.add(p.art());
        return out;
    }

    // ---------------------------------------------------------------- opening

    public static void open() {
        Minecraft.getInstance().setScreenAndShow(new ChronicleScreen(lastSpread));
    }

    public static void openSpread(int s) {
        lastSpread = s;
        open();
    }

    public static void openChapter(int ci) { openSpread(chapterSpread(ci)); }

    public static void openArticle(String id) { openSpread(Math.max(0, articleSpread(id))); }

    public int spread() { return spread; }

    public Page leftPage() { return pages().get(spread * 2); }

    public Page rightPage() { return pages().get(Math.min(pages().size() - 1, spread * 2 + 1)); }

    public boolean pathShown() { return spread == 0; }

    /** NEW1: shows the founder's path page. */
    public void showPath() { go(0); }

    public void go(int s) {
        s = Math.max(0, Math.min(spreads() - 1, s));
        if (s != spread) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F));
        spread = lastSpread = s;
        zoom = null;
    }

    public void zoom(String articleId) {
        for (Chap c : chapters()) for (Art a : c.arts()) if (a.id().equals(articleId)) zoom = a;
    }

    public boolean zoomed() { return zoom != null; }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            if (zoom != null) {
                zoom = null;
                return true;
            }
            for (Hit h : List.copyOf(hits)) if (inside(e.x(), e.y(), h.x(), h.y(), h.w(), h.h())) {
                h.run().run();
                return true;
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (zoom == null && sy != 0) go(spread + (sy > 0 ? -1 : 1));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (zoom != null && event.isEscape()) {
            zoom = null;
            return true;
        }
        if (event.isLeft()) {
            go(spread - 1);
            return true;
        }
        if (event.isRight()) {
            go(spread + 1);
            return true;
        }
        return super.keyPressed(event);
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x90000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        hits.clear();
        int bx = left + 8, by = top;
        ribbons(g, bx, by, mx, my);
        g.blit(RenderPipelines.GUI_TEXTURED, TEX, bx, by, 0f, 0f, BOOK_W, BOOK_H, 512, 256);
        page(g, leftPage(), bx + LX, by, spread * 2, mx, my);
        page(g, rightPage(), bx + RX, by, spread * 2 + 1, mx, my);
        arrows(g, bx, by, mx, my);
        if (zoom != null) zoomed(g);
    }

    /** Bookmarks on the left edge: the path, then one per chapter; the open one sticks out further. */
    private void ribbons(GuiGraphicsExtractor g, int bx, int by, int mx, int my) {
        int open = leftPage().chapter();
        List<Chap> cs = chapters();
        for (int i = 0; i <= cs.size() && i < 12; i++) {
            int ci = i - 1, y = by + 10 + i * 18;
            boolean active = ci == open, hover = inside(mx, my, bx - 24, y, 24, 16);
            int x = bx - (active || hover ? 24 : 20);
            g.blit(RenderPipelines.GUI_TEXTURED, TEX, x, y, 384f, i * 16f, 26, 16, 512, 256);
            g.item(ci < 0 ? new ItemStack(net.minecraft.world.item.Items.COMPASS) : stackOf(cs.get(ci).icon()), x + 5, y);
            Component name = ci < 0 ? Component.translatable("path.hearthholm.title") : chapterTitle(ci);
            if (hover) g.setTooltipForNextFrame(font, name, mx, my);
            int target = ci < 0 ? 0 : chapterSpread(ci);
            hits.add(new Hit(bx - 24, y, 24, 16, () -> go(target)));
        }
    }

    private void arrows(GuiGraphicsExtractor g, int bx, int by, int mx, int my) {
        int ay = by + BOOK_H - 24;
        if (spread > 0) {
            int ax = bx + 14;
            boolean h = inside(mx, my, ax - 2, ay - 2, 22, 16);
            g.blit(RenderPipelines.GUI_TEXTURED, TEX, ax, ay, h ? 420f : 384f, 192f, 18, 12, 512, 256);
            hits.add(new Hit(ax - 2, ay - 2, 22, 16, () -> go(spread - 1)));
        }
        if (spread < spreads() - 1) {
            int ax = bx + BOOK_W - 32;
            boolean h = inside(mx, my, ax - 2, ay - 2, 22, 16);
            g.blit(RenderPipelines.GUI_TEXTURED, TEX, ax, ay, h ? 438f : 402f, 192f, 18, 12, 512, 256);
            hits.add(new Hit(ax - 2, ay - 2, 22, 16, () -> go(spread + 1)));
        }
    }

    private void page(GuiGraphicsExtractor g, Page p, int x, int by, int number, int mx, int my) {
        int y = by + PY;
        switch (p.kind()) {
            case PATH -> pathPage(g, x, y, mx, my);
            case CONTENTS -> contents(g, x, y, mx, my);
            case TITLE -> titlePage(g, p.chapter(), x, y);
            case INDEX -> index(g, p.chapter(), x, y, mx, my);
            case ARTICLE -> article(g, p.art(), x, y, by, mx, my);
            case SHOT -> shotPage(g, p.art(), x, y, mx, my);
            case BLANK -> g.blit(RenderPipelines.GUI_TEXTURED, TEX, x + PW / 2 - 4, by + BOOK_H / 2 - 8, 448f, 216f, 9, 9, 512, 256);
        }
        String no = String.valueOf(number + 1);
        small(g, no, x + PW / 2 - Math.round(font.width(no) * 0.75f / 2), by + BOOK_H - 21, MUTED);
    }

    private void pathPage(GuiGraphicsExtractor g, int x, int y, int mx, int my) {
        int n = FounderPathClient.count(), steps = FounderPathClient.STEPS;
        g.text(font, Component.translatable("path.hearthholm.title"), x, y, HEAD, false);
        Component prog = Component.translatable("path.hearthholm.progress", n, steps);
        g.text(font, prog, x + PW - font.width(prog), y, MUTED, false);
        g.fill(x, y + 11, x + PW, y + 13, 0x33463826);
        g.fill(x, y + 11, x + Math.round(PW * n / (float) steps), y + 13, HEAD);
        int rows = y + 18;
        for (int i = 0; i < steps; i++) {
            boolean done = FounderPathClient.isDone(i);
            int ry = rows + i * 19;
            if (!done && inside(mx, my, x - 2, ry - 1, PW + 4, 19)) g.fill(x - 2, ry - 1, x + PW + 2, ry + 18, HOVER);
            g.item(FounderPathClient.icon(i), x, ry);
            g.text(font, fit(Component.translatable("path.hearthholm.step" + i).getString(), PW - 40), x + 20, ry, done ? MUTED : INK, false);
            small(g, fit(Component.translatable(done ? "path.hearthholm.step_done" : "path.hearthholm.hint" + i).getString(), (PW - 40) * 4 / 3),
                    x + 20, ry + 10, done ? GREEN : MUTED);
            int rx = x + PW - 16;
            if (done) g.text(font, "✔", rx + 4, ry + 4, GREEN, false);
            else {
                ItemStack r = FounderPathClient.reward(i);
                g.item(r, rx, ry);
                g.itemDecorations(font, r, rx, ry);
                if (inside(mx, my, rx, ry, 16, 16)) g.setTooltipForNextFrame(font,
                        Component.translatable("path.hearthholm.reward_tip", r.getCount(), r.getHoverName()), mx, my);
            }
        }
        int dy = rows + steps * 19 + 2;
        int daily = FounderPathClient.daily();
        if (daily >= 0) {   // QST1: the task of the day
            boolean ok = FounderPathClient.dailyDone();
            g.fill(x - 2, dy - 1, x + PW + 2, dy + 18, 0x223C7890);
            g.fill(x - 2, dy - 1, x - 1, dy + 18, BLUE);
            g.item(FounderPathClient.dailyIcon(daily), x + 1, dy);
            g.text(font, fit(Component.translatable("daily.hearthholm.title").getString(), PW - 40), x + 21, dy, BLUE, false);
            small(g, fit(Component.translatable("daily.hearthholm.kind" + daily).getString(), (PW - 40) * 4 / 3), x + 21, dy + 10, ok ? MUTED : INK);
            if (ok) g.text(font, "✔", x + PW - 12, dy + 4, GREEN, false);
        }
        Component bonus = Component.translatable(FounderPathClient.complete() ? "path.hearthholm.complete" : "path.hearthholm.bonus");
        small(g, fit(bonus.getString(), PW * 4 / 3), x, dy + 22, HEAD);
    }

    private void contents(GuiGraphicsExtractor g, int x, int y, int mx, int my) {
        g.text(font, Component.translatable("chr.hearthholm.contents"), x, y, HEAD, false);
        ornament(g, x, y + 11);
        List<Chap> cs = chapters();
        for (int ci = 0; ci < cs.size(); ci++) {
            int ry = y + 20 + ci * 16;
            boolean hover = inside(mx, my, x - 2, ry - 1, PW + 4, 16);
            if (hover) g.fill(x - 2, ry - 1, x + PW + 2, ry + 15, HOVER);
            String num = roman(ci + 1);
            small(g, num, x, ry + 5, MUTED);
            g.item(stackOf(cs.get(ci).icon()), x + 16, ry - 1);
            g.text(font, fit(chapterTitle(ci).getString(), PW - 40), x + 36, ry + 3, hover ? HEAD : INK, false);
            int target = chapterSpread(ci);
            hits.add(new Hit(x - 2, ry - 1, PW + 4, 16, () -> go(target)));
        }
    }

    private void titlePage(GuiGraphicsExtractor g, int ci, int x, int y) {
        int cx = x + PW / 2;
        scaledCentered(g, Component.literal(roman(ci + 1)), cx, y + 8, 2f, MUTED);
        scaledCentered(g, chapterTitle(ci), cx, y + 34, 1.5f, HEAD);
        ornament(g, cx - 32, y + 50);
        g.textWithWordWrap(font, Component.translatable("chr.hearthholm.ch." + chapters().get(ci).id() + ".intro"), x, y + 64, PW, INK, false);
        int iy = y + 168;
        g.pose().pushMatrix();
        g.pose().translate(cx - 12, iy);
        g.pose().scale(1.5f, 1.5f);
        g.item(stackOf(chapters().get(ci).icon()), 0, 0);
        g.pose().popMatrix();
    }

    private void index(GuiGraphicsExtractor g, int ci, int x, int y, int mx, int my) {
        g.text(font, chapterTitle(ci), x, y, HEAD, false);
        ornament(g, x, y + 11);
        List<Art> arts = articlesInOrder(ci);
        int rowH = arts.size() > 11 ? 14 : 16;
        for (int i = 0; i < arts.size(); i++) {
            Art a = arts.get(i);
            int ry = y + 20 + i * rowH;
            boolean hover = inside(mx, my, x - 2, ry - 1, PW + 4, rowH);
            if (hover) g.fill(x - 2, ry - 1, x + PW + 2, ry + rowH - 1, HOVER);
            g.item(stackOf(a.items().get(0)), x, ry - 1);
            g.text(font, fit(articleTitle(a).getString(), PW - 22), x + 20, ry + 3, hover ? HEAD : INK, false);
            int target = articleSpread(a.id());
            hits.add(new Hit(x - 2, ry - 1, PW + 4, rowH, () -> go(target)));
        }
    }

    /** Header (chapter tag, icon and title), the item icons of a group, the text and the recipe of the chosen item. */
    private void article(GuiGraphicsExtractor g, Art a, int x, int y, int by, int mx, int my) {
        small(g, roman(a.chapter() + 1) + " · " + chapterTitle(a.chapter()).getString(), x, y, MUTED);
        int sel = Math.min(selected.getOrDefault(a.id(), 0), a.items().size() - 1);
        int ty = y + 10;
        if (a.items().size() == 1) {
            ItemStack st = stackOf(a.items().get(0));
            g.item(st, x, ty);
            if (inside(mx, my, x, ty, 16, 16)) g.setTooltipForNextFrame(font, st.getHoverName(), mx, my);
            g.text(font, fit(articleTitle(a).getString(), PW - 20), x + 20, ty + 4, HEAD, false);
            ty += 20;
        } else {
            g.text(font, fit(articleTitle(a).getString(), PW), x, ty + 2, HEAD, false);
            ty += 13;
            for (int i = 0; i < a.items().size(); i++) {
                int ix = x + (i % 9) * 17, iy = ty + (i / 9) * 17;
                ItemStack st = stackOf(a.items().get(i));
                boolean hover = inside(mx, my, ix, iy, 16, 16);
                if (i == sel) {
                    g.fill(ix - 1, iy - 1, ix + 17, iy + 17, SLOT_EDGE);
                    g.fill(ix, iy, ix + 16, iy + 16, SLOT);
                } else if (hover) g.fill(ix - 1, iy - 1, ix + 17, iy + 17, HOVER);
                g.item(st, ix, iy);
                if (hover) g.setTooltipForNextFrame(font, st.getHoverName(), mx, my);
                int idx = i;
                hits.add(new Hit(ix, iy, 16, 16, () -> selected.put(a.id(), idx)));
            }
            ty += ((a.items().size() + 8) / 9) * 17 + 2;
        }
        g.fill(x, ty, x + PW, ty + 1, 0x40463826);
        g.textWithWordWrap(font, Component.translatable("chr.hearthholm.a." + a.id() + ".text"), x, ty + 5, PW, INK, false);
        String item = a.items().get(sel);
        // a topic page ("Hiring", "Mood") uses a vanilla item only as its emblem: no "craft as usual" note under it
        if (!a.titled() || item.startsWith("hearthholm:")) recipe(g, item, x, by + PB - 52, mx, my);
    }

    /** Bottom block of an article page: "Crafting" and the grid, or a note when the item is not crafted. */
    private void recipe(GuiGraphicsExtractor g, String item, int x, int y, int mx, int my) {
        Entry e = null;
        if (item.startsWith("hearthholm:")) {
            String id = item.substring(11);
            for (Entry r : recipes()) if (r.id().equals(id)) { e = r; break; }
        }
        if (e == null) {
            Component note = Component.translatable(item.startsWith("hearthholm:") ? "chr.hearthholm.no_recipe" : "chr.hearthholm.vanilla");
            List<FormattedCharSequence> lines = font.split(note, PW * 4 / 3);
            int ly = y + 52 - lines.size() * 7;
            for (FormattedCharSequence l : lines) {
                g.pose().pushMatrix();
                g.pose().translate(x, ly);
                g.pose().scale(0.75f, 0.75f);
                g.text(font, l, 0, 0, MUTED, false);
                g.pose().popMatrix();
                ly += 7;
            }
            return;
        }
        small(g, Component.translatable("chr.hearthholm.craft").getString(), x, y - 8, MUTED);
        int gy = y + (3 - e.h()) * 17 / 2;
        for (int r = 0; r < e.h(); r++)
            for (int c = 0; c < e.w(); c++) {
                int sx = x + c * 17, sy = gy + r * 17;
                g.fill(sx, sy, sx + 17, sy + 17, SLOT_EDGE);
                g.fill(sx + 1, sy + 1, sx + 16, sy + 16, SLOT);
                int idx = r * e.w() + c;
                String ing = idx < e.grid().size() ? e.grid().get(idx) : null;
                if (ing == null) continue;
                ItemStack st = ingredient(ing);
                if (st.isEmpty()) continue;
                g.item(st, sx + 1, sy + 1);
                if (inside(mx, my, sx, sy, 17, 17)) g.setTooltipForNextFrame(font, st.getHoverName(), mx, my);
            }
        int ax = x + 3 * 17 + 6, ay = y + 17 + 4;
        g.text(font, "→", ax, ay, INK, false);
        Item result = BuiltInRegistries.ITEM.getValue(Hearthholm.id(e.id()));
        ItemStack out = new ItemStack(result, e.count());
        int rx = ax + 14, ry = y + 17;
        g.fill(rx - 2, ry - 2, rx + 18, ry + 18, SLOT_EDGE);
        g.fill(rx - 1, ry - 1, rx + 17, ry + 17, SLOT);
        g.item(out, rx, ry);
        g.itemDecorations(font, out, rx, ry);
        if (inside(mx, my, rx, ry, 16, 16)) g.setTooltipForNextFrame(font, out.getHoverName(), mx, my);
    }

    private void shotPage(GuiGraphicsExtractor g, Art a, int x, int y, int mx, int my) {
        g.text(font, fit(articleTitle(a).getString(), PW), x, y + 10, HEAD, false);
        int w = PW, h = Math.round(PW * SHOT_H / (float) SHOT_W), iy = y + 26;
        g.fill(x - 3, iy - 3, x + w + 3, iy + h + 3, 0xFF5A4630);
        g.fill(x - 2, iy - 2, x + w + 2, iy + h + 2, 0xFFC9AE7C);
        g.blit(RenderPipelines.GUI_TEXTURED, shot(a.shot()), x, iy, 0f, 0f, w, h, SHOT_W, SHOT_H, SHOT_W, SHOT_H);
        if (inside(mx, my, x, iy, w, h)) g.fill(x, iy, x + w, iy + h, 0x18FFFFFF);
        hits.add(new Hit(x, iy, w, h, () -> zoom = a));
        Component hint = Component.translatable("chr.hearthholm.zoom");
        small(g, hint.getString(), x + PW / 2 - Math.round(font.width(hint) * 0.75f / 2), iy + h + 7, MUTED);
        ornament(g, x + PW / 2 - 32, iy + h + 22);
    }

    private void zoomed(GuiGraphicsExtractor g) {
        g.fill(0, 0, width, height, 0xE0000000);
        int w = Math.min(width - 40, (height - 50) * SHOT_W / SHOT_H), h = w * SHOT_H / SHOT_W;
        int x = (width - w) / 2, y = (height - h) / 2 - 6;
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFFC9AE7C);
        g.blit(RenderPipelines.GUI_TEXTURED, shot(zoom.shot()), x, y, 0f, 0f, w, h, SHOT_W, SHOT_H, SHOT_W, SHOT_H);
        Component cap = articleTitle(zoom);
        g.text(font, cap, (width - font.width(cap)) / 2, y + h + 6, 0xFFF0E0C0, false);
    }

    // ---------------------------------------------------------------- helpers

    /** Picture of an article: {@code textures/gui/chronicle/<shot>_<lang>.png} when the UI is on it, else {@code <shot>.png}. */
    private static Identifier shot(String name) {
        String lang = Minecraft.getInstance().getLanguageManager().getSelected();
        Identifier local = Hearthholm.id("textures/gui/chronicle/" + name + "_" + lang + ".png");
        boolean has = exists.computeIfAbsent(local, id -> Minecraft.getInstance().getResourceManager().getResource(id).isPresent());
        if (has) return local;
        Identifier en = Hearthholm.id("textures/gui/chronicle/" + name + "_en_us.png");
        if (exists.computeIfAbsent(en, id -> Minecraft.getInstance().getResourceManager().getResource(id).isPresent())) return en;
        return Hearthholm.id("textures/gui/chronicle/" + name + ".png");
    }

    private Component chapterTitle(int ci) {
        return Component.translatable("chr.hearthholm.ch." + chapters().get(ci).id());
    }

    private static Component articleTitle(Art a) {
        return a.titled() ? Component.translatable("chr.hearthholm.a." + a.id()) : stackOf(a.items().get(0)).getHoverName();
    }

    private void ornament(GuiGraphicsExtractor g, int x, int y) {
        g.blit(RenderPipelines.GUI_TEXTURED, TEX, x, y, 384f, 216f, 64, 7, 512, 256);
    }

    private void small(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(0.75f, 0.75f);
        g.text(font, s, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private void scaledCentered(GuiGraphicsExtractor g, Component c, int cx, int y, float scale, int color) {
        float s = Math.min(scale, PW / (float) Math.max(1, font.width(c)));
        g.pose().pushMatrix();
        g.pose().translate(cx - font.width(c) * s / 2f, y);
        g.pose().scale(s, s);
        g.text(font, c, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private static String roman(int n) {
        String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII", "XIII", "XIV"};
        return n < r.length ? r[n] : String.valueOf(n);
    }

    public static ItemStack stackOf(String id) {
        Identifier rl = Identifier.tryParse(id);
        return rl == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getValue(rl));
    }

    private static ItemStack ingredient(String ing) {
        if (ing.startsWith("#")) {
            Identifier id = Identifier.tryParse(ing.substring(1));
            if (id == null) return ItemStack.EMPTY;
            List<Item> items = new ArrayList<>();
            for (var h : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, id))) items.add(h.value());
            if (items.isEmpty()) return ItemStack.EMPTY;
            return new ItemStack(items.get((int) ((System.currentTimeMillis() / 1000) % items.size())));
        }
        return stackOf(ing);
    }

    /** Test hook: articles (and chapter intros) whose text runs into the block below it, for one language's texts. */
    public static List<String> overflowing(net.minecraft.client.gui.Font font, java.util.function.Function<String, String> text) {
        List<String> out = new ArrayList<>();
        for (Chap c : chapters())
            for (Art a : c.arts()) {
                int head = a.items().size() == 1 ? 30 : 10 + 13 + ((a.items().size() + 8) / 9) * 17 + 2;
                int lines = font.split(Component.literal(text.apply("chr.hearthholm.a." + a.id() + ".text")), PW).size();
                if (head + 5 + lines * 9 > PB - PY - 52 - 10) out.add(a.id() + "(" + lines + ")");
            }
        for (Chap c : chapters()) {
            int lines = font.split(Component.literal(text.apply("chr.hearthholm.ch." + c.id() + ".intro")), PW).size();
            if (64 + lines * 9 > 166) out.add("intro:" + c.id() + "(" + lines + ")");
        }
        return out;
    }
}
