package io.github.operagtx.stagecraft;

import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class Protocol {
    enum Op { SAVE, TEST, MARK, RECORD, PREVIEW, STOP, ANSWER, BRUSH, EXPORT, IMPORT, DELETE }
    record Editor(Script script, int[] lengths, String[] starts, boolean busy) {}
    record Talk(String name, String text, boolean input, String first, String second, boolean automatic) {}
    record View(long token, boolean editor, String data) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(Stagecraft.id("view"));
        public Type<View> type() { return TYPE; }
    }
    record Request(long token, Op op, int selection, String data) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(Stagecraft.id("action"));
        public Type<Request> type() { return TYPE; }
    }
    private record Session(int id, UUID uuid, int revision, int node, long token) {}
    private static final Map<ServerPlayer, Session> sessions = new WeakHashMap<>();

    static void register(RegisterPayloadHandlersEvent event) {
        var reg = event.registrar("1");
        reg.playToClient(View.TYPE, StreamCodec.<RegistryFriendlyByteBuf,View>of(
            (b,v) -> { b.writeLong(v.token); b.writeBoolean(v.editor); b.writeUtf(v.data, 30000); },
            b -> new View(b.readLong(), b.readBoolean(), b.readUtf(30000))));
        reg.playToServer(Request.TYPE, StreamCodec.<RegistryFriendlyByteBuf,Request>of(
            (b,v) -> { b.writeLong(v.token); b.writeEnum(v.op); b.writeInt(v.selection); b.writeUtf(v.data, 20000); },
            b -> new Request(b.readLong(), b.readEnum(Op.class), b.readInt(), b.readUtf(20000))),
            (r,c) -> { if (c.player() instanceof ServerPlayer p) receive(p,r); });
    }
    private static void show(ServerPlayer p, Actor a, int node, Object data) {
        long token = UUID.randomUUID().getLeastSignificantBits();
        sessions.put(p, new Session(a.getId(), a.getUUID(), a.revision, node, token));
        PacketDistributor.sendToPlayer(p, new View(token, node < 0, Script.JSON.toJson(data)));
    }
    static void editor(ServerPlayer p, Actor a) {
        show(p, a, -1, new Editor(a.script, a.director.lengths(), a.director.starts(), a.director.busy()));
    }
    static void interact(ServerPlayer p, Actor a) {
        if (a.director.awaiting(p.getUUID())) {
            p.sendSystemMessage(Component.literal(a.script.name + " сейчас занят"));
            return;
        }
        Integer saved = a.bookmarks.remove(p.getUUID());
        talk(p,a,saved == null ? 0 : saved,false);
    }
    private static void talk(ServerPlayer p, Actor a, int index, boolean automatic) {
        var n = a.script.nodes[index];
        show(p, a, index, new Talk(a.script.name, n.text, n.free(), n.yes.button, n.no.button, automatic));
    }
    // The marker is never sent. A newer conversation or editor replaces it.
    record Continuation(UUID player, int next, Session marker) {
        void finish(Actor a, boolean completed) {
            var p = ((net.minecraft.server.level.ServerLevel)a.level()).getServer().getPlayerList().getPlayer(player);
            boolean current = p != null && marker != null && sessions.get(p) == marker;
            if (current) sessions.remove(p);
            if (!completed) return;
            a.bookmarks.put(player,next);
            if (current && p.level() == a.level() && p.isAlive() && !p.isSpectator()
                    && p.containerMenu == p.inventoryMenu && p.distanceToSqr(a) <= 64*64)
                talk(p,a,next,true);
        }
    }
    private static Continuation continuation(ServerPlayer p, Actor a, Script.Edge edge) {
        Session marker = null;
        if (edge.timing == Script.Timing.AFTER) {
            marker = new Session(a.getId(),a.getUUID(),a.revision,-2,0);
            sessions.put(p,marker);
        }
        return new Continuation(p.getUUID(),edge.next,marker);
    }
    private static void answer(ServerPlayer p, Actor a, int index, Request r) {
        var n = a.script.nodes[index];
        if (r.data.length() > 120 || (r.selection != 0 && r.selection != 1)) return;
        boolean first = n.free() ? n.accepts(r.data) : r.selection == 0;
        var edge = first ? n.yes : n.no;
        if (!n.free() && edge.button.isBlank()) return;
        if (edge.scene >= 0 && a.director.busy()) {
            p.sendSystemMessage(Component.literal(a.script.name + " сейчас занят"));
            return;
        }
        if (!StoryState.apply(p, edge.rule)) {
            if (!edge.rule.denial.isBlank()) p.sendSystemMessage(Component.literal(a.script.name + " › " + edge.rule.denial));
            return;
        }
        if (!edge.reply.isBlank()) p.sendSystemMessage(Component.literal(a.script.name + " › " + edge.reply));
        if (edge.scene >= 0) {
            if (edge.next >= 0 && edge.timing != Script.Timing.NOW) {
                var next = continuation(p,a,edge);
                if (!a.director.play(edge.scene,false,next)) next.finish(a,false);
                return;
            }
            if (!a.director.play(edge.scene,false,null)) return;
        }
        if (edge.next >= 0) talk(p,a,edge.next,false);
    }
    private static void receive(ServerPlayer p, Request r) {
        if (r.op == Op.BRUSH) { Brush.handle(p,r.selection,r.data); return; }
        Session s = sessions.get(p);
        if (s == null || s.node == -2 || s.token != r.token) return;
        sessions.remove(p);
        if (!p.isAlive() || p.isSpectator()
            || !(p.level().getEntity(s.id) instanceof Actor a) || !a.isAlive() || !s.uuid.equals(a.getUUID())) return;
        if (a.revision != s.revision || p.distanceToSqr(a) > 64*64) {
            Wand.tell(p, "Персонаж изменился или слишком далеко. Откройте окно снова"); return;
        }
        if (s.node >= 0) {
            if (r.op == Op.ANSWER) {
                a.bookmarks.remove(p.getUUID(),s.node);
                answer(p,a,s.node,r);
            }
            return;
        }
        if (!Stagecraft.author(p) || !(p.getMainHandItem().is(Stagecraft.WAND) || p.getOffhandItem().is(Stagecraft.WAND))
            || r.op == Op.ANSWER || r.selection < 0 || r.selection >= Script.SLOTS) return;
        if (r.op == Op.STOP) { a.director.interrupt("остановлено автором"); return; }
        if (a.director.busy()) { Wand.tell(p, "NPC занят. Сначала остановите дубль"); return; }
        if (r.op == Op.DELETE) { a.discard(); return; }
        if (r.op == Op.IMPORT) { Templates.use(p,a,r.selection,false); return; }
        Script next;
        try {
            next = Script.decode(r.data);
            String error = next.validate(a.director.lengths(), Stagecraft::validItem);
            if (error != null) { Wand.tell(p,error); return; }
            for (var point : next.route)
                if (Vec3.atBottomCenterOf(a.home).distanceToSqr(new Vec3(point.x()+.5,point.y(),point.z()+.5)) > 96*96) {
                    Wand.tell(p, "Точка вне зоны поста"); return;
                }
        } catch (RuntimeException ex) { Wand.tell(p, "Повреждены настройки"); return; }
        a.configure(next);
        switch (r.op) {
            case EXPORT -> Templates.use(p,a,r.selection,true);
            case MARK -> a.director.begin(p,-1);
            case RECORD -> a.director.begin(p,r.selection);
            case PREVIEW -> a.director.play(r.selection,true,null);
            case TEST -> Wand.tell(p, "Тест • " + next.mode.label +
                (next.mode == Script.Mode.HOSTILE && p.isCreative() ? " • В креативе атаки нет" : ""));
            default -> Wand.tell(p, "Сохранено • " + next.name);
        }
    }
}
