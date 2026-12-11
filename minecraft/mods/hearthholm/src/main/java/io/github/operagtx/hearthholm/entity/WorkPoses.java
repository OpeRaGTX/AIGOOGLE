package io.github.operagtx.hearthholm.entity;

import io.github.operagtx.hearthholm.crafting.Workshop;

/**
 * Wave VIS1: how a settler's arms move while crafting at a workshop station (animated by the client model).
 * Trades without a pose keep the plain arm swing.
 */
public enum WorkPoses {
    /** Right arm strikes from overhead, left hand steadies the piece: smithy, masonry, carpentry. */
    HAMMER,
    /** Both hands low over the pot, the right one circling: kitchen, herbalism, laboratory. */
    STIR,
    /** Both hands forward, passing a shuttle left and right: weaving, tailoring. */
    SHUTTLE,
    NONE;

    public static WorkPoses of(Workshop kind) {
        return switch (kind) {
            case SMITHY, MASONRY, CARPENTRY -> HAMMER;
            case KITCHEN, HERBALISM, LABORATORY -> STIR;
            case WEAVING, TAILORING -> SHUTTLE;
            case BARRACKS, TAVERN, THEATRE -> NONE;
        };
    }

    public static boolean none(Workshop kind) {
        return of(kind) == NONE;
    }
}
