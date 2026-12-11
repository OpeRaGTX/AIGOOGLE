package io.github.operagtx.hearthholm.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Thin layer over NeoForge networking. Payload types are declared early ({@link HhNetwork#init()}),
 * handed to NeoForge in {@link RegisterPayloadHandlersEvent}; server handlers are looked up when a payload arrives,
 * so they may be added at any time. Handlers run on the server thread.
 */
public final class Net {
    public static final String VERSION = "1";

    public record Context(ServerPlayer player, MinecraftServer server) {}

    @FunctionalInterface
    public interface Handler<T> { void receive(T payload, Context ctx); }

    private record Decl<T extends CustomPacketPayload>(CustomPacketPayload.Type<T> type,
                                                       StreamCodec<? super RegistryFriendlyByteBuf, T> codec, boolean toClient) {}

    private static final List<Decl<?>> DECLS = new ArrayList<>();
    private static final Map<CustomPacketPayload.Type<?>, Handler<?>> HANDLERS = new HashMap<>();

    private Net() {}

    public static <T extends CustomPacketPayload> void clientbound(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        DECLS.add(new Decl<>(type, codec, true));
    }

    public static <T extends CustomPacketPayload> void serverbound(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        DECLS.add(new Decl<>(type, codec, false));
    }

    public static <T extends CustomPacketPayload> void receive(CustomPacketPayload.Type<T> type, Handler<T> handler) {
        HANDLERS.put(type, handler);
    }

    public static void send(ServerPlayer player, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> void dispatch(T payload, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        Handler<T> h = (Handler<T>) HANDLERS.get(payload.type());
        if (h != null && ctx.player() instanceof ServerPlayer sp) h.receive(payload, new Context(sp, sp.level().getServer()));
    }

    /** Mod-bus listener. */
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar reg = event.registrar(VERSION);
        for (Decl<?> d : DECLS) declare(reg, d);
    }

    private static <T extends CustomPacketPayload> void declare(PayloadRegistrar reg, Decl<T> d) {
        if (d.toClient()) reg.playToClient(d.type(), d.codec());
        else reg.playToServer(d.type(), d.codec(), Net::dispatch);
    }
}
