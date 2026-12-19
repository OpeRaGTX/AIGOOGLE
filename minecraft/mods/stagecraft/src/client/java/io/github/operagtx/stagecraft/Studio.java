package io.github.operagtx.stagecraft;

import java.util.*;
import java.util.function.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import static io.github.operagtx.stagecraft.Protocol.Op;

final class Studio extends Screen {
    private record Caption(int x,int y,String text) {}
    private static final String[] TABS = {"Актёр", "Режим", "Путь", "Диалог", "Сцены"};
    private final List<Caption> captions = new ArrayList<>();
    private final long token;
    private final Protocol.Editor view;
    private final Script s;
    private Actor preview;
    private Actor[] gallery;
    private boolean catalog;
    private int x,y,tab,node,scene,point;
    private boolean negative, confirm, rules, cue, templates;
    private Op pending;
    private String hint = "";

    Studio(long token, Protocol.Editor view) {
        super(Component.literal("Stagecraft NPC"));
        this.token = token;
        this.view = view;
        this.s = view.script();
    }
    private void label(int l,int t,String value) { captions.add(new Caption(l,t,value)); }
    private void button(int l,int t,int w,String text,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text,w-6)), b -> action.run())
            .bounds(x+l,y+t,w,18).build());
    }
    private void change(int l,int t,int w,String text,Runnable action) {
        button(l,t,w,text,() -> { action.run(); rebuildWidgets(); });
    }
    private void field(int l,int t,int w,String name,String value,int limit,Consumer<String> write) {
        label(l,t,name);
        EditBox box = addRenderableWidget(new EditBox(font,x+l,y+t+11,w,16,Component.literal(name)));
        box.setMaxLength(limit);
        box.setValue(value);
        box.setResponder(v -> { hint = ""; write.accept(v); });
    }
    private void send(Op op) {
        if (op != Op.STOP && op != Op.DELETE && op != Op.IMPORT) {
            String error = s.validate(view.lengths(),Stagecraft::validItem);
            if (error != null) { hint = error; return; }
            if (op == Op.PREVIEW && (error = s.checkScene(scene,view.lengths())) != null) { hint = error; return; }
            if (op == Op.RECORD && s.scenes[scene].title.isBlank()) { hint = "Сначала назовите сцену"; return; }
        }
        ClientPacketDistributor.sendToServer(new Protocol.Request(token,op,scene,s.encode()));
        onClose();
    }
    @Override protected void init() {
        x = width/2-154;
        y = height/2-114;
        captions.clear();
        hint = "";
        for (int i=0;i<TABS.length;i++) {
            int k=i;
            change(6+i*60,19,57,TABS[i],() -> { tab=k; confirm=false; catalog=false; rules=false; cue=false; templates=false; pending=null; });
        }
        switch (tab) {
            case 0 -> actor();
            case 1 -> behavior();
            case 2 -> route();
            case 3 -> dialogue();
            case 4 -> scenes();
        }
        if (view.busy()) button(7,204,188,"Прервать дубль",() -> send(Op.STOP));
        else {
            button(7,204,92,"Сохранить",() -> send(Op.SAVE));
            button(103,204,95,"Тест режима",() -> send(Op.TEST));
        }
        button(203,204,96,"Отмена",this::onClose);
    }
    private void actor() {
        change(211,1,88,templates?"К актёру":"Шаблоны",() -> { templates=!templates; pending=null; });
        if (templates) {
            label(8,49,"Актёр, путь, диалог и записи");
            change(8,66,291,"Ячейка "+(scene+1)+" / 4",() -> {scene=(scene+1)%4;pending=null;});
            button(8,92,291,pending==Op.EXPORT?"Подтвердить замену шаблона":"Сохранить в ячейку",() -> template(Op.EXPORT));
            button(8,117,291,pending==Op.IMPORT?"Подтвердить замену NPC":"Загрузить из ячейки",() -> template(Op.IMPORT));
            label(8,147,"Начало маршрута сместится к новому посту");
            label(8,162,"Файлы сервера • stagecraft/templates");
            return;
        }
        if (catalog) {
            gallery = new Actor[Script.LOOKS.length];
            for (int i=0;i<gallery.length;i++) {
                var actor = new Actor(Stagecraft.ACTOR,minecraft.level);
                actor.setId(-i-2);
                var look = new Script();
                look.look = i;
                actor.dress(look);
                gallery[i]=actor;
                int chosen=i;
                change(9+98*(i%3),94+73*(i/3),94,Script.LOOKS[i],() -> { s.look=chosen; catalog=false; });
            }
            return;
        }
        preview = new Actor(Stagecraft.ACTOR,minecraft.level);
        preview.setId(-1); // Inventory renderer needs an ID even for an unspawned preview.
        field(8,44,170,"Имя",s.name,40,v -> s.name=v);
        change(8,76,170,"Облик  ›  " + Script.LOOKS[s.look],() -> catalog=true);
        field(8,100,82,"Правая рука",s.hand,64,v -> s.hand=v);
        field(96,100,82,"Левая рука",s.offhand,64,v -> s.offhand=v);
        field(8,132,170,"Шлем • ID предмета",s.helmet,64,v -> s.helmet=v);
        change(8,167,84,"Страж ворот",() -> {
            s.name="Страж ворот"; s.look=2; s.hand="iron_sword"; s.helmet="iron_helmet"; s.mode=Script.Mode.GUARD;
            s.nodes[0].text="Назови пароль."; s.nodes[0].answers="маяк, свет";
            s.nodes[0].yes.reply="Проходи."; s.nodes[0].no.reply="Доступ закрыт.";
            s.scenes[0].title="К сундуку";
        });
        change(96,167,82,"Разбойник",() -> {
            s.name="Разбойник"; s.look=4; s.mode=Script.Mode.HOSTILE; s.hand="stone_sword";
        });
        button(191,167,108,confirm ? "Точно удалить?" : "Удалить NPC",() -> {
            if (confirm) send(Op.DELETE); else { confirm=true; rebuildWidgets(); }
        });
    }
    private void template(Op op) {
        if (pending==op) send(op);
        else {pending=op;rebuildWidgets();}
    }
    private void behavior() {
        for (int i=0;i<6;i++) {
            var mode=Script.Mode.values()[i];
            change(8+i%3*98,45+i/3*21,95,(s.mode==mode ? "• " : "")+mode.label,() -> s.mode=mode);
        }
        change(8,91,142,"Скорость " + s.speed + "%",() -> s.speed=s.speed%200+10);
        change(156,91,143,"Радиус " + s.range,() -> s.range=s.range%48+4);
        change(8,113,142,"Здоровье " + s.hp,() -> s.hp=s.hp%100+5);
        change(156,113,143,"Урон " + s.damage,() -> s.damage=s.damage%20+1);
        change(8,135,142,s.nearest?"Ближайшая цель":"Удерживать цель",() -> s.nearest=!s.nearest);
        change(156,135,143,s.returnHome?"Возврат на пост":"Без возврата",() -> s.returnHome=!s.returnHome);
        if (s.mode==Script.Mode.FOLLOW)
            field(8,158,291,"Имя игрока • пусто = любой",s.follow,16,v -> s.follow=v);
        if (s.mode==Script.Mode.HOSTILE) label(8,166,"В креативе и наблюдении атаки нет");
        if (s.mode==Script.Mode.GUARD) label(8,166,"Защищает пост от враждебных мобов");
    }
    private void route() {
        button(8,45,142,"Отметить точки",() -> send(Op.MARK));
        change(156,45,143,s.loop?"По кругу":"Стоп в конце",() -> s.loop=!s.loop);
        label(8,71,"ПКМ по блоку — точка, в воздух — конец");
        if (s.route.isEmpty()) return;
        point = Math.min(point,s.route.size()-1);
        var p = s.route.get(point);
        change(8,88,291,"Точка "+(point+1)+"/"+s.route.size()+"     "+p.x()+"  "+p.y()+"  "+p.z()+"   ›",
            () -> point=(point+1)%s.route.size());
        change(8,111,142,"Пауза " + p.pause()+" т.",() -> s.route.set(point,new Script.Point(p.x(),p.y(),p.z(),(p.pause()+10)%110,p.yaw())));
        change(156,111,143,"Взгляд "+p.yaw()+"°",() -> s.route.set(point,new Script.Point(p.x(),p.y(),p.z(),p.pause(),p.yaw()>=135?-180:p.yaw()+45)));
        change(8,134,142,"На шаг раньше",() -> { if (point>0) Collections.swap(s.route,point,point--); });
        change(156,134,143,"Убрать точку",() -> s.route.remove(point));
    }
    private String sceneName(int i) { return i<0 ? "нет" : (i+1)+" "+s.scenes[i].title; }
    private void dialogue() {
        var n=s.nodes[node];
        var edge=negative?n.no:n.yes;
        change(8,43,110,"Реплика "+(node+1)+" / "+Script.NODES,() -> node=(node+1)%Script.NODES);
        change(123,43,176,negative?"Ветка 2 • неверно":"Ветка 1 • верно",() -> negative=!negative);
        if (rules) {
            var r=edge.rule;
            field(8,65,140,"Требуется предмет",r.item,64,v -> r.item=v);
            field(155,65,144,"Имя флага / квеста",r.key,32,v -> r.key=v);
            field(8,97,140,"Нужно • изначально 0",r.expect,32,v -> r.expect=v);
            field(155,97,144,"Присвоить значение",r.write,32,v -> r.write=v);
            field(8,129,291,"Реплика при отказе",r.denial,120,v -> r.denial=v);
            change(8,162,142,r.shared?"Для всего мира":"Для игрока",() -> r.shared=!r.shared);
            change(156,162,143,"К реплике",() -> rules=false);
            return;
        }
        field(8,65,291,"Текст реплики",n.text,160,v -> n.text=v);
        field(8,96,291,"Пароли через запятую • пусто = кнопки",n.answers,120,v -> n.answers=v);
        field(8,127,103,"Кнопка",edge.button,40,v -> edge.button=v);
        change(211,1,88,"Условия",() -> rules=true);
        field(117,127,182,"Реакция",edge.reply,120,v -> edge.reply=v);
        change(8,155,145,edge.next<0?"Переход • конец":"→ "+(edge.next+1)+" "+s.nodes[edge.next].text,
            () -> edge.next=(edge.next+2)%(Script.NODES+1)-1);
        change(157,155,142,"Сцена • "+sceneName(edge.scene),() -> edge.scene=(edge.scene+2)%(Script.SLOTS+1)-1);
        if (edge.scene >= 0 && edge.next >= 0)
            change(8,174,291,"Продолжить • "+edge.timing.label,() -> edge.timing=edge.timing.cycle());
    }
    private void scenes() {
        var sc=s.scenes[scene];
        change(8,52,94,"Сцена "+(scene+1)+" / 4",() -> scene=(scene+1)%Script.SLOTS);
        field(108,43,191,"Название",sc.title,32,v -> sc.title=v);
        label(8,77,"Длина "+view.lengths()[scene]/20.0+" с  •  старт "+view.starts()[scene]);
        button(8,92,142,"Начать запись",() -> send(Op.RECORD));
        button(156,92,143,"Предпросмотр",() -> send(Op.PREVIEW));
        change(8,115,142,"Задержка "+sc.delay+" т.",() -> sc.delay=(sc.delay+10)%210);
        change(156,115,143,"Затем • "+sceneName(sc.then),() -> sc.then=(sc.then+2)%(Script.SLOTS+1)-1);
        change(8,139,130,sc.breakBlocks?"Ломать блоки":"Без разрушений",() -> sc.breakBlocks=!sc.breakBlocks);
        change(142,139,157,"Рычаг • "+sc.lever.label,() -> sc.lever=sc.lever.cycle());
        change(98,1,110,sc.skipButtons?"Кнопки • пропуск":"Кнопки • нажать",() -> sc.skipButtons=!sc.skipButtons);
        change(211,1,88,cue?"Готово":"Сигнал",() -> cue=!cue);
        if (cue) field(8,159,291,"Запустить у других NPC сцену с именем",sc.signal,32,v -> sc.signal=v);
        else label(8,166,"Завершить запись — ПКМ жезлом в воздух");
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        g.fill(x,y,x+308,y+228,0xFC121E28);
        g.fill(x,y,x+308,y+2,0xFFFFCA76);
        g.text(font,tab==4?"STAGECRAFT":"STAGECRAFT   /   "+s.mode.label,x+8,y+7,0xFFFFCA76);
        g.fill(x+7+tab*60,y+37,x+62+tab*60,y+39,0xFFFFCA76);
        if (tab==0 && catalog && !templates) {
            for (int i=0;i<gallery.length;i++) {
                int l=x+9+98*(i%3), top=y+42+73*(i/3);
                g.fill(l,top,l+94,top+51,i==s.look?0xFF3E6265:0xFF223645);
                InventoryScreen.renderEntityInInventoryFollowsAngle(g,l,top,l+94,top+51,23,.06f,.3f,0,gallery[i]);
            }
        } else if (tab==0 && !templates) {
            preview.dress(s);
            g.fill(x+191,y+45,x+299,y+160,0xFF223645);
            InventoryScreen.extractEntityInInventoryFollowsMouse(g,x+191,y+45,x+299,y+160,46,.06f,Math.clamp(mx,x+220,x+270),Math.clamp(my,y+93,y+112),preview);
        }
        for (var c:captions) g.text(font,font.plainSubstrByWidth(c.text,292),x+c.x,y+c.y,0xFFCEE5EB);
        String warning = hint.isEmpty()?s.validate(view.lengths(),Stagecraft::validItem):hint;
        if (view.busy()) warning = "NPC занят • можно прервать дубль";
        if (warning!=null) g.text(font,font.plainSubstrByWidth(warning,290),x+8,y+193,0xFFFF987A);
        else g.text(font,"Тест и запись сохраняют настройки",x+8,y+193,0xFF96CABC);
        super.extractRenderState(g,mx,my,dt);
    }
    @Override public boolean isPauseScreen() { return false; }
}
