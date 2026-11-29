package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.block.SeatBlock;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** The tavern: a valid room with a keg. In the evening off-duty settlers gather there; the innkeeper serves food from storage. */
public final class Tavern {
    public static final int SERVE_RADIUS = 8, MEAL_POINTS = 4;

    private Tavern() {}

    /** The keg of the first valid tavern, or null. */
    public static @Nullable BlockPos keg(@Nullable Settlement st) {
        if (st == null) return null;
        for (BuildingRecord b : st.buildings) {
            if (b.valid() && b.is(Workshop.TAVERN.role()) && !b.stations().isEmpty()) return b.stations().getFirst();
        }
        return null;
    }

    /** Off duty and awake: evening for day workers (night shifts never are). */
    public static boolean offDuty(SettlerEntity s) {
        return !s.isSleepTime() && !s.isWorkTime();
    }

    public static boolean isPatron(SettlerEntity s) {
        return s.hasThought("tavern_evening");
    }

    /** A patron arrived: the gathering mood bonus, winter gloom relief, and a line. */
    public static void arrive(SettlerEntity s) {
        s.removeThought("winter_gloom");
        if (!s.hasThought("tavern_evening")) {
            s.addThought("tavern_evening", io.github.operagtx.hearthholm.core.Balance.MOOD_TAVERN_EVENING, 24000);
            Social.say(s, "tavern", 4);
            if (s.settlement() != null) s.settlement().count("tavern_visits", 1);
        }
    }

    /** The innkeeper pours for one hungry patron near the keg. Returns true when somebody was served. */
    public static boolean serve(ServerLevel level, Settlement st, SettlerEntity keeper, BlockPos keg) {
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        SettlerEntity guest = null;
        for (SettlerEntity e : level.getEntitiesOfClass(SettlerEntity.class, new net.minecraft.world.phys.AABB(keg).inflate(SERVE_RADIUS, 3, SERVE_RADIUS),
                x -> x != keeper && x.isAlive() && isPatron(x) && !x.hasThought("tavern_meal"))) {
            if (guest == null || e.food() < guest.food()) guest = e;
        }
        if (guest == null) return false;
        if (Storage.totalNutrition(storage) < MEAL_POINTS) {
            keeper.setStatus("tavern_empty");
            return false;
        }
        Storage.consumeNutrition(storage, MEAL_POINTS);
        guest.setFood(guest.food() + MEAL_POINTS);
        guest.addThought("tavern_meal", io.github.operagtx.hearthholm.core.Balance.MOOD_TAVERN_MEAL, 24000);
        keeper.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
        level.playSound(null, keg, SoundEvents.GENERIC_DRINK.value(), SoundSource.NEUTRAL, 0.7f, 1f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, guest.getX(), guest.getY() + 2, guest.getZ(), 4, 0.3, 0.2, 0.3, 0.0);
        st.count("tavern_served", 1);
        keeper.gainXp(2);
        return true;
    }

    private static final Map<BlockPos, Long> RESERVED_SEATS = new HashMap<>();

    public static boolean isSeat(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockPos above = pos.above();
        if (!level.getBlockState(above).getCollisionShape(level, above).isEmpty()) return false;
        if (state.getBlock() instanceof SeatBlock) return true;
        if (state.getBlock() instanceof StairBlock) {
            // Only upright indoor stairs count as benches — never roof stairs or outdoor porch steps!
            return state.getValue(StairBlock.HALF) == Half.BOTTOM && !level.canSeeSky(above);
        }
        return false;
    }

    public static double seatSurface(BlockState state) {
        if (state.getBlock() instanceof SeatBlock sb) return sb.surface();
        return 0.5;
    }

    public static @Nullable BlockPos findAvailableSeat(ServerLevel level, BlockPos keg, SettlerEntity s) {
        return findAvailableSeat(level, keg, s.blockPosition(), Set.of());
    }

    public static @Nullable BlockPos findAvailableSeat(ServerLevel level, BlockPos keg, SettlerEntity s, Collection<BlockPos> excluded) {
        return findAvailableSeat(level, keg, s.blockPosition(), excluded);
    }

    public static @Nullable BlockPos findAvailableSeat(ServerLevel level, BlockPos keg, BlockPos fromPos, Collection<BlockPos> excluded) {
        long now = level.getGameTime();
        RESERVED_SEATS.entrySet().removeIf(e -> e.getValue() < now);

        BlockPos best = null;
        boolean bestIsProperSeat = false;
        double bestScore = Double.MAX_VALUE;
        int r = 8;
        // Restrict vertical search to the tavern floor ([-1, +1] around the keg) so roof/attic stairs are never picked
        for (BlockPos p : BlockPos.betweenClosed(keg.offset(-r, -1, -r), keg.offset(r, 1, r))) {
            if (!isSeat(level, p)) continue;
            if (excluded.contains(p)) continue;
            if (SeatEntity.isOccupied(level, p)) continue;
            Long until = RESERVED_SEATS.get(p);
            if (until != null && until >= now) continue;

            boolean properSeat = level.getBlockState(p).getBlock() instanceof SeatBlock;
            // Prioritize proper chairs/stools/benches inside the tavern over fallback stair benches
            double score = p.distSqr(keg) + p.distSqr(fromPos) * 0.25;
            if (best == null
                    || (properSeat && !bestIsProperSeat)
                    || (properSeat == bestIsProperSeat && score < bestScore)) {
                bestIsProperSeat = properSeat;
                bestScore = score;
                best = p.immutable();
            }
        }
        if (best != null) {
            RESERVED_SEATS.put(best, now + 160);
        }
        return best;
    }

    public static void releaseReservation(BlockPos pos) {
        RESERVED_SEATS.remove(pos);
    }
}
