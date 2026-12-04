package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.menu.SettlerMenu;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.player.Inventory;

/** Wave J1: menu types. The opening data is the entity id of the settler. */
public final class ModMenus {
    public record Opening(int entityId, int pockets) {
        static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Opening> CODEC =
                net.minecraft.network.codec.StreamCodec.composite(ByteBufCodecs.VAR_INT, Opening::entityId,
                        ByteBufCodecs.VAR_INT, Opening::pockets, Opening::new);
    }
    public static ExtendedMenuType<SettlerMenu, Opening> SETTLER;

    private ModMenus() {}

    public static void init() {
        SETTLER = Registry.register(BuiltInRegistries.MENU, Hearthholm.id("settler_inventory"),
                new ExtendedMenuType<SettlerMenu, Opening>((id, inv, entityId) -> create(id, inv, entityId), Opening.CODEC));
    }

    /** The factory runs on the client only (the server builds the menu in the provider with the real entity). */
    private static SettlerMenu create(int id, Inventory inv, Opening data) {
        return new SettlerMenu(id, inv, data.entityId(), null, data.pockets());
    }
}
