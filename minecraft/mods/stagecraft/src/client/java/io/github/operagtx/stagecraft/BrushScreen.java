package io.github.operagtx.stagecraft;

import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

final class BrushScreen extends Screen {
    private final Brush.Menu menu;
    private final List<Block> blocks=BuiltInRegistries.BLOCK.stream()
        .filter(b -> b.asItem()!=Items.AIR && !b.defaultBlockState().hasBlockEntity()).toList();
    private int x,y,page;
    private Brush.Shape shape;
    private String material,filter;
    private boolean filtering, catalog, figures, confirm;
    private int slot;
    BrushScreen(Brush.Menu menu) {
        super(Component.literal("Stagecraft • Кисть"));
        this.menu=menu;
        var o=menu.options();
        shape=o.shape(); material=o.block(); filter=o.filter();
    }
    private void btn(int l,int t,int w,String name,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(name,w-5)),b -> action.run())
            .bounds(x+l,y+t,w,19).build());
    }
    private Brush.Options options() { return new Brush.Options(shape,material,filter); }
    private void send(int action) {
        ClientPacketDistributor.sendToServer(new Protocol.Request(0,Protocol.Op.BRUSH,action,Script.JSON.toJson(options())));
        onClose();
    }
    private void catalog(boolean replace) {
        filtering=replace; catalog=true; page=0;
        rebuildWidgets();
    }
    @Override protected void init() {
        x=width/2-152; y=height/2-110;
        if (figures) {
            btn(8,50,287,"Фигура "+(slot+1)+" / 4",() -> { slot=(slot+1)%4;confirm=false;rebuildWidgets(); });
            btn(8,79,287,"Загрузить от первого угла",() -> send(10+slot));
            if (menu.ready()) btn(8,107,287,confirm?"Подтвердить замену":"Сохранить просмотренную форму",() -> {
                if (confirm) send(14+slot); else {confirm=true;rebuildWidgets();}
            });
            btn(8,177,287,"Назад",() -> {figures=false;confirm=false;rebuildWidgets();});
            return;
        }
        if (catalog) {
            for (int i=0;i<36 && page*36+i<blocks.size();i++) {
                Block block=blocks.get(page*36+i);
                int l=9+i%9*32, t=47+i/9*30;
                var b=Button.builder(Component.empty(),w -> {
                    String key=BuiltInRegistries.BLOCK.getKey(block).toString();
                    if (filtering) filter=key; else material=key;
                    catalog=false;
                    rebuildWidgets();
                }).bounds(x+l,y+t,29,26).tooltip(Tooltip.create(block.getName())).build();
                addRenderableWidget(b);
            }
            btn(9,179,85,"‹",() -> {page=Math.max(0,page-1);rebuildWidgets();});
            btn(108,179,87,"Назад",() -> {catalog=false;rebuildWidgets();});
            btn(209,179,85,"›",() -> {page=Math.min((blocks.size()-1)/36,page+1);rebuildWidgets();});
            return;
        }
        btn(222,3,73,"Фигуры",() -> { figures=true;rebuildWidgets(); });
        for (int i=0;i<6;i++) {
            var sh=Brush.Shape.values()[i];
            btn(8+i%3*97,44+i/3*22,94,(sh==shape?"• ":"")+sh.label,() -> {shape=sh;rebuildWidgets();});
        }
        btn(8,92,287,"Материал • "+material,() -> catalog(false));
        btn(8,115,214,filter.isBlank()?"Заменять всё":"Только "+filter,() -> catalog(true));
        btn(225,115,70,"Сброс",() -> {filter=""; rebuildWidgets();});
        btn(8,160,140,"Показать форму",() -> send(0));
        if (menu.ready() && options().equals(menu.options())) btn(155,160,140,"Применить",() -> send(1));
        btn(8,187,140,"Отменить правку",() -> send(2));
        btn(155,187,140,"Повторить",() -> send(3));
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        g.fill(x,y,x+304,y+220,0xFC14232D);
        g.text(font,title,x+9,y+9,0xFFFFCC77);
        g.text(font,catalog?"Блоки • "+(page+1)+" / "+((blocks.size()+35)/36):menu.bounds(),x+9,y+26,0xFFE6F1F8);
        if (!catalog && !figures) g.text(font,menu.summary(),x+9,y+142,0xFF8FE5C8);
        super.extractRenderState(g,mx,my,dt);
        if (catalog) for (int i=0;i<36 && page*36+i<blocks.size();i++)
            g.item(new ItemStack(blocks.get(page*36+i)),x+15+i%9*32,y+52+i/9*30);
    }
    @Override public boolean isPauseScreen() { return false; }
}
