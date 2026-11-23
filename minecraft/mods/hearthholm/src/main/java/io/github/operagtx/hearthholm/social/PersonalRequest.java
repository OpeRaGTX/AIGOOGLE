package io.github.operagtx.hearthholm.social;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;

/**
 * Persistent state of one active personal request on a settler ("!" above head).
 * Stored as an optional field on {@link io.github.operagtx.hearthholm.entity.SettlerEntity}
 * so old saves without this field load seamlessly.
 */
public record PersonalRequest(String id, int state, BlockPos anchorPos, long createdTick, long expiresTick) {
    /** Resident is thinking about asking and shows golden "!". Unaccepted offers eventually expire. */
    public static final int STATE_OFFERED = 0;
    /** Player promised to help; the request stays pinned until fulfilled or declined. */
    public static final int STATE_ACCEPTED = 1;
    /** Block-placement goal is already satisfied; resident shows green "✔" waiting to thank the player. */
    public static final int STATE_READY = 2;

    public static final Codec<PersonalRequest> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("id").forGetter(PersonalRequest::id),
            Codec.INT.optionalFieldOf("state", STATE_OFFERED).forGetter(PersonalRequest::state),
            BlockPos.CODEC.optionalFieldOf("anchor", BlockPos.ZERO).forGetter(PersonalRequest::anchorPos),
            Codec.LONG.optionalFieldOf("created", 0L).forGetter(PersonalRequest::createdTick),
            Codec.LONG.optionalFieldOf("expires", 0L).forGetter(PersonalRequest::expiresTick)
    ).apply(i, PersonalRequest::new));

    public PersonalRequest withState(int nextState) {
        return new PersonalRequest(id, nextState, anchorPos, createdTick, expiresTick);
    }

    public PersonalRequest withAnchor(BlockPos nextAnchor) {
        return new PersonalRequest(id, state, nextAnchor.immutable(), createdTick, expiresTick);
    }

    public boolean isReady() {
        return state == STATE_READY;
    }

    public boolean isAcceptedOrReady() {
        return state == STATE_ACCEPTED || state == STATE_READY;
    }
}
