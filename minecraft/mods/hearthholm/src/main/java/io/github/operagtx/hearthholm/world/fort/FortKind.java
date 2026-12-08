package io.github.operagtx.hearthholm.world.fort;

import net.minecraft.network.chat.Component;

/** Wave G2: the three tiers of Ashborn fortifications generated in the world. */
public enum FortKind {
    CAMP("ash_camp"),
    FORT("ash_fort"),
    WARCAMP("ash_warcamp"),
    /** Wave W9: the samurai camp, raised when the samurai declare war; never a world fort, no captain or prisoners. */
    SAMURAI_DOJO("samurai_dojo");

    private final String id;

    FortKind(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public Component label() {
        return Component.translatable("fort.hearthholm." + id);
    }

    public boolean hasCaptain() {
        return this == FORT || this == WARCAMP;
    }

    public boolean hasPrisoners() {
        return this == FORT || this == WARCAMP;
    }

    public boolean hasRift() {
        return this == WARCAMP;
    }

    /** Uncleared forts and warcamps strengthen and aim raids on nearby settlements. */
    public boolean affectsRaids() {
        return this == FORT || this == WARCAMP;
    }

    public boolean samurai() {
        return this == SAMURAI_DOJO;
    }

    public static FortKind byId(String id) {
        for (FortKind k : values()) {
            if (k.id.equals(id)) return k;
        }
        return CAMP;
    }
}
