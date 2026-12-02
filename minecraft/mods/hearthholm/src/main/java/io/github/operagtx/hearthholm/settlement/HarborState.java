package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Wave T4: a settlement's harbour - the mooring post (the heart of the pier), whether the pier stands, the trading
 * ship's visit and which fishers already sailed today. Boats at sea are runtime-only ({@link #atSea}): after a restart
 * every boat is home.
 */
public final class HarborState {
    public static final Codec<HarborState> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.optionalFieldOf("post").forGetter(h -> Optional.ofNullable(h.post)),
            Codec.BOOL.optionalFieldOf("stands", false).forGetter(h -> h.stands),
            Codec.LONG.optionalFieldOf("built_day", -1L).forGetter(h -> h.builtDay),
            UUIDUtil.CODEC.optionalFieldOf("ship_trader").forGetter(h -> Optional.ofNullable(h.shipTrader)),
            Codec.LONG.optionalFieldOf("ship_end", -1L).forGetter(h -> h.shipEnd),
            Codec.LONG.optionalFieldOf("last_ship_day", -1L).forGetter(h -> h.lastShipDay),
            Codec.INT.optionalFieldOf("ship_seed", 0).forGetter(h -> h.shipSeed),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.LONG).optionalFieldOf("last_trip", Map.of()).forGetter(h -> h.lastTrip),
            Codec.BOOL.optionalFieldOf("water_warned", false).forGetter(h -> h.waterWarned)
    ).apply(i, (post, stands, builtDay, trader, shipEnd, lastShipDay, seed, lastTrip, warned) -> {
        HarborState h = new HarborState();
        h.post = post.orElse(null);
        h.stands = stands;
        h.builtDay = builtDay;
        h.shipTrader = trader.orElse(null);
        h.shipEnd = shipEnd;
        h.lastShipDay = lastShipDay;
        h.shipSeed = seed;
        h.lastTrip.putAll(lastTrip);
        h.waterWarned = warned;
        return h;
    }));

    public @Nullable BlockPos post;
    public boolean stands;
    /** The day the pier first stood (the first ship comes {@code HARBOR_SHIP_FIRST} days later). */
    public long builtDay = -1;
    public @Nullable UUID shipTrader;
    public long shipEnd = -1, lastShipDay = -1;
    public int shipSeed;
    /** Fisher -> the day of his last sea trip (one a day). */
    public final Map<UUID, Long> lastTrip = new HashMap<>();
    /** The "not enough water" message was sent (cleared when the pier stands). */
    public boolean waterWarned;
    /** Runtime only: fishers out at sea right now (each holds one boat). */
    public final transient Set<UUID> atSea = new HashSet<>();

    public boolean shipHere(long gameTime) {
        return shipEnd > gameTime;
    }
}
