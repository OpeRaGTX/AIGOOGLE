package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.client.ClientNet;
import io.github.operagtx.hearthholm.menu.AuctionMenu;
import io.github.operagtx.hearthholm.network.Payloads.*;
import io.github.operagtx.hearthholm.town.auction.AuctionKey;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;

import java.util.*;
import java.util.function.Consumer;

import static io.github.operagtx.hearthholm.network.Payloads.AuctionAction.*;
import static io.github.operagtx.hearthholm.client.screen.HhTheme.*;

public final class AuctionScreen extends AbstractContainerScreen<AuctionMenu> {
    private static final String[] TABS = {"market", "order", "mine", "account"};
    private final Map<Item, String> groups = new LinkedHashMap<>();
    private final List<String> categories = new ArrayList<>();
    private List<AuctionRow> grid = List.of();
    private AuctionView view;
    private int tab, category, groupPage, localPage;
    private String query = "", amount = "1", price = "1";
    private ItemStack choice = ItemStack.EMPTY;
    private boolean requested;

    public AuctionScreen(AuctionMenu menu, Inventory inv, Component title) {
        super(menu, inv, title, 414, 224);
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("gui.hearthholm.auction." + key, args);
    }

    private void catalog() {
        categories.add(tr("all").getString());
        CreativeModeTabs.tryRebuildTabContents(minecraft.level.enabledFeatures(), false, minecraft.level.registryAccess());
        for (var group : CreativeModeTabs.allTabs()) {
            if (group.getType() != CreativeModeTab.Type.CATEGORY
                    || BuiltInRegistries.CREATIVE_MODE_TAB.getKey(group).getPath().equals("op_blocks")) continue;
            for (var stack : group.getDisplayItems()) {
                Item item = stack.getItem();
                if (groups.containsKey(item) || !AuctionKey.allowed(item.getDefaultInstance())) continue;
                String namespace = BuiltInRegistries.ITEM.getKey(item).getNamespace();
                String name = namespace.equals("minecraft") ? group.getDisplayName().getString()
                        : namespace.equals("hearthholm") ? "Hearthholm" : namespace;
                groups.put(item, name);
                if (!categories.contains(name)) categories.add(name);
            }
        }
    }

    public void update(AuctionView v) {
        if (v.menu() != menu.containerId) return;
        view = v;
        rebuildWidgets();
    }

    private static int number(String text) {
        try { return Integer.parseInt(text); } catch (NumberFormatException e) { return 0; }
    }

    private void send(int action, long id, int count) {
        ClientNet.send(new AuctionAction(menu.containerId, action, id, count, number(price)));
    }

    public void selectTab(int next) {
        tab = next;
        category = groupPage = localPage = 0;
        query = "";
        choice = ItemStack.EMPTY;
        send(next == 2 ? MINE : MARKET, 0, 0);
        rebuildWidgets();
    }

    private Button button(Component label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label, b -> action.run())
                .bounds(leftPos + x, topPos + y, w, 17).build());
    }

    private void field(String key, int x, int y, int w, String value, Consumer<String> change) {
        EditBox box = new EditBox(font, leftPos+x, topPos+y, w, 16, tr(key));
        box.setMaxLength(48);
        box.setHint(tr(key));
        box.setValue(value);
        box.setResponder(change);
        addRenderableWidget(box);
    }

    private boolean detail() { return tab == 0 && view != null && view.mode() == DETAIL; }
    private boolean browse() { return tab == 1 || tab == 0 && !detail(); }

    private void filter() {
        var source = tab == 1 ? groups.keySet().stream().map(i -> new AuctionRow(
                BuiltInRegistries.ITEM.getId(i), i.getDefaultInstance(), 1, 0, "")) : view.rows().stream();
        String term = query.strip().toLowerCase(Locale.ROOT);
        grid = source.filter(r -> category == 0 || categories.get(category).equals(groups.get(r.stack().getItem())))
                .filter(r -> term.isEmpty() || r.stack().getHoverName().getString().toLowerCase(Locale.ROOT).contains(term))
                .toList();
        localPage = Math.min(localPage, Math.max(0, (grid.size()-1)/32));
    }

    private void page(int delta) {
        if (tab == 1) {
            localPage = Math.clamp(localPage + delta, 0, Math.max(0, (grid.size()-1)/32));
        } else send(view.mode(), 0, view.page()+delta);
    }

    @Override protected void init() {
        super.init();
        if (categories.isEmpty()) catalog();
        if (!requested) { requested = true; send(MARKET, 0, 0); }
        for (int i = 0; i < TABS.length; i++) {
            int t = i;
            button(tr(TABS[i]), 8 + 100*i, 7, 98, () -> selectTab(t)).active = t != tab || detail();
        }
        if (view == null) return;
        field("count", 320, 85, 82, amount, s -> amount = s);
        if (tab == 3) {
            button(tr("deposit"), 247, 108, 76, () -> send(DEPOSIT, 0, number(amount)));
            button(tr("withdraw"), 326, 108, 76, () -> send(WITHDRAW, 0, number(amount)));
            button(tr("claim"), 247, 130, 155, () -> send(CLAIM, 0, 0));
            return;
        }
        field("price", 320, 106, 82, price, s -> price = s);
        button(tr("list"), 275, 55, 127, () -> send(LIST, 0, 0));
        button(Component.literal("<"), 246, 32, 22, () -> page(-1));
        button(Component.literal(">"), 380, 32, 22, () -> page(1));
        if (tab == 1) {
            button(tr("bid"), 246, 148, 156, () -> {
                if (!choice.isEmpty()) send(ORDER, BuiltInRegistries.ITEM.getId(choice.getItem()), number(amount));
            });
        }
        if (browse()) {
            field("search", 9, 30, 226, query, s -> { query = s; localPage = 0; filter(); });
            for (int j = 0; j < 4 && groupPage*4+j < categories.size(); j++) {
                int idx = groupPage*4+j;
                String name = categories.get(idx);
                String shortName = font.width(name) <= 65 ? name : font.plainSubstrByWidth(name, 57).stripTrailing() + "…";
                Button group = button(Component.literal(shortName), 8, 49+j*17, 72,
                        () -> { category = idx; localPage = 0; rebuildWidgets(); });
                group.active = idx != category;
                group.setTooltip(Tooltip.create(Component.literal(name)));
            }
            button(Component.literal("<"), 8, 117, 35, () -> { groupPage--; rebuildWidgets(); }).active = groupPage > 0;
            button(Component.literal(">"), 45, 117, 35, () -> { groupPage++; rebuildWidgets(); }).active = (groupPage+1)*4 < categories.size();
            filter();
        } else {
            int row = 0;
            for (var r : view.rows()) {
                if (r.id() == 0) continue;
                boolean lot = r.id() > 0;
                int action = tab == 2 ? (lot ? CANCEL_LOT : CANCEL_ORDER) : (lot ? BUY : SELL);
                button(tr(tab == 2 ? "cancel" : lot ? "buy" : "sell"), 173, 31+row++*21, 64,
                        () -> send(action, Math.abs(r.id()), number(amount)));
            }
        }
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (getFocused() instanceof EditBox box && box.isFocused() && event.key() != 256) {
            box.keyPressed(event);
            return true;
        }
        return super.keyPressed(event);
    }

    private int index(int x, int y) {
        return x >= 84 && x < 236 && y >= 51 && y < 127 ? localPage*32 + (y-51)/19*8 + (x-84)/19 : -1;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        int i = index((int) event.x()-leftPos, (int) event.y()-topPos);
        if (browse() && i >= 0 && i < grid.size()) {
            if (tab == 1) choice = grid.get(i).stack();
            else send(DETAIL, grid.get(i).id(), 0);
            return true;
        }
        return super.mouseClicked(event, twice);
    }

    @Override protected void extractLabels(GuiGraphicsExtractor g, int x, int y) {}

    private void label(GuiGraphicsExtractor g, String text, int x, int y, int width, int color) {
        g.text(font, font.plainSubstrByWidth(text, width), leftPos+x, topPos+y, color, false);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractBackground(g, mx, my, pt);
        HhTheme.panel(g, leftPos, topPos, imageWidth, imageHeight);
        for (var slot : menu.slots) HhTheme.inset(g, leftPos+slot.x-1, topPos+slot.y-1, 18, 18);
        if (view == null) return;
        label(g, tr("count").getString(), 246, 89, 73, DIM);
        if (tab != 3) {
            label(g, tr("balance", view.balance()).getString(), 184, 175, 218, ACCENT);
            label(g, tr("frozen", view.frozen()).getString(), 184, 187, 218, TEXT);
            label(g, tr("mail", view.mail()).getString(), 184, 199, 218, DIM);
        }
        if (!view.accepted()) label(g, tr("denied").getString(), 184, 211, 225, BAD);
        if (tab == 3) {
            HhTheme.inset(g, leftPos+8, topPos+29, 227, 100);
            label(g, tr("slot").getString(), 276, 60, 124, DIM);
            label(g, title.getString(), 18, 39, 208, ACCENT);
            label(g, tr("balance", view.balance()).getString(), 18, 61, 208, TITLE);
            label(g, tr("frozen", view.frozen()).getString(), 18, 78, 208, TEXT);
            label(g, tr("mail", view.mail()).getString(), 18, 95, 208, CYAN);
            return;
        }
        label(g, tr("price").getString(), 246, 110, 73, DIM);
        int pages = tab == 1 ? Math.max(1,(grid.size()+31)/32) : view.pages();
        label(g, (1 + (tab == 1 ? localPage : view.page())) + " / " + pages, 299, 36, 78, TEXT);
        if (browse()) {
            for (int j = 0; j < 32; j++) {
                int x = leftPos+85+j%8*19, y = topPos+52+j/8*19;
                HhTheme.inset(g,x-1,y-1,18,18);
                int i = j+localPage*32;
                if (i >= grid.size()) continue;
                var stack = grid.get(i).stack();
                g.item(stack,x,y);
                if (i == index(mx-leftPos,my-topPos)) g.setTooltipForNextFrame(font, stack, mx, my);
            }
            if (tab == 0 && grid.isEmpty()) label(g, tr("empty").getString(), 89, 82, 143, DIM);
            if (tab == 1) label(g, choice.isEmpty() ? tr("pick").getString() : choice.getHoverName().getString(), 184, 134, 218, ACCENT);
        } else {
            int row = 0, past = 0;
            if (detail()) {
                label(g, tr("avg", String.format(Locale.ROOT,"%.2f",view.average())).getString(), 184, 139, 222, ACCENT);
                label(g, tr("history").getString(), 184, 151, 220, DIM);
            }
            StringJoiner prices = new StringJoiner(" · ");
            for (var r : view.rows()) {
                if (r.id() == 0) { prices.add(r.count()+"×"+r.price()); past++; continue; }
                int y = 31+row++*21;
                g.item(r.stack(),leftPos+10,topPos+y);
                if (my >= topPos+y && my < topPos+y+18 && mx >= leftPos+8 && mx < leftPos+172)
                    g.setTooltipForNextFrame(font,r.stack(),mx,my);
                label(g, (tab == 2 ? r.stack().getHoverName().getString() : r.owner()), 30,y,140,TEXT);
                label(g, tr(r.id()>0 ? "ask" : "want").getString()+" · "+tr("unit",r.count(),r.price()).getString(),
                        30,y+9,140,r.id()>0 ? GOOD : CYAN);
            }
            if (past > 0) label(g,prices.toString(),184,162,221,TEXT);
            if (row == 0) label(g,tr("empty").getString(),12,55,165,DIM);
        }
    }
}
