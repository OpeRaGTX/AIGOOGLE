package io.github.operagtx.hearthholm.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

import java.util.LinkedHashMap;
import java.util.Map;

/** Client half of {@link io.github.operagtx.hearthholm.network.Net}: handlers run on the render thread. */
public final class ClientNet {
    public record Context(Minecraft client) {}

    @FunctionalInterface
    public interface Handler<T> { void receive(T payload, Context ctx); }

    private static final Map<CustomPacketPayload.Type<?>, Handler<?>> HANDLERS = new LinkedHashMap<>();

    private ClientNet() {}

    public static <T extends CustomPacketPayload> void receive(CustomPacketPayload.Type<T> type, Handler<T> handler) {
        HANDLERS.put(type, handler);
    }

    public static void send(CustomPacketPayload payload) {
        ClientPacketDistributor.sendToServer(payload);
    }

    /** Mod-bus listener (client only). */
    public static void onRegisterHandlers(RegisterClientPayloadHandlersEvent event) {
        HANDLERS.forEach((type, h) -> register(event, type, h));
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> void register(RegisterClientPayloadHandlersEvent event, CustomPacketPayload.Type<T> type, Handler<?> h) {
        Handler<T> handler = (Handler<T>) h;
        event.register(type, (payload, ctx) -> handler.receive(payload, new Context(Minecraft.getInstance())));
    }
}
