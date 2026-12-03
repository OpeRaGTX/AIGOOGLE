package io.github.operagtx.hearthholm.town.cosy;

import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.server.level.ServerLevel;

/** Wave U1 «Cosy»: one entry point from the settlement tick (every second) for housewarming, evening lights and pets. */
public final class Cosy {
    private Cosy() {}

    public static void tick(ServerLevel level, Settlement s) {
        Housewarming.tick(level, s);
        EveningLights.tick(level, s);
        Pets.tick(level, s);
    }

    /** Runtime caches (server stop / tests). */
    public static void reset() {
        Errands.reset();
        Housewarming.reset();
        EveningLights.reset();
        Pets.reset();
    }
}
