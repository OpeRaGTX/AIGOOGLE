package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.town.BuildingBonuses;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.council.PlotFinder;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave W4: quarters bought with boundary stakes. The first stake marks a corner, the second the opposite corner; the price in
 * hearth marks (warehouse first, then pockets) is shown, and a right click on either stake buys the quarter. A quarter may lie
 * anywhere within {@link Balance#QUARTER_MAX_DISTANCE} of the hall, need not touch the town, and never overlaps a neighbour.
 * Shift + right click twice on a stake inside a quarter gives the quarter up (no refund). While a stake is in hand the borders
 * of the own quarters and the pending rectangle glow.
 */
public final class Quarters {
    private Quarters() {}

    private record Pending(ResourceKey<Level> dim, BlockPos a, @Nullable BlockPos b, UUID town, long until) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, Long> RELEASE_AT = new HashMap<>();
    private static final DustParticleOptions BORDER = new DustParticleOptions(0x3C78D8, 1.2f);
    private static final DustParticleOptions OFFER = new DustParticleOptions(0xF0C040, 1.4f);

    /** Test diagnostics. */
    public static int bought, released, offers;

    public static void reset() {
        PENDING.clear();
        RELEASE_AT.clear();
        bought = released = offers = 0;
    }

    /** The player's own town nearest to {@code pos} (owner or co-owner; creative players may use any). */
    public static @Nullable Settlement townOf(SettlementManager m, ServerPlayer p, ResourceKey<Level> dim, BlockPos pos) {
        Settlement best = null;
        double bestD = Double.MAX_VALUE;
        for (int pass = 0; pass < 2 && best == null; pass++) {
            for (Settlement s : m.all()) {
                if (!s.dimension.equals(dim)) continue;
                boolean mine = p.getUUID().equals(s.owner) || SettlementService.isCoOwner(s, p.getUUID());
                if (pass == 0 ? !mine : !p.isCreative()) continue;
                double d = s.center.distSqr(pos);
                if (d < bestD) { bestD = d; best = s; }
            }
        }
        return best;
    }

    public static void onPlaced(ServerPlayer p, ServerLevel level, BlockPos pos) {
        SettlementManager m = SettlementService.manager(level);
        long now = level.getGameTime();
        Pending pd = PENDING.get(p.getUUID());
        if (pd != null && (now > pd.until() || !pd.dim().equals(level.dimension()) || pd.b() != null)) pd = null;
        Settlement here = m.at(level.dimension(), pos);
        if (pd == null) {
            Settlement s = townOf(m, p, level.dimension(), pos);
            if (s == null) { SettlementService.say(p, "quarter_no_town"); return; }
            if (here != null && here != s) { SettlementService.say(p, "quarter_foreign", here.displayName()); return; }
            if (!near(s, pos.getX(), pos.getZ(), pos.getX(), pos.getZ())) { SettlementService.say(p, "quarter_far", Balance.QUARTER_MAX_DISTANCE); return; }
            PENDING.put(p.getUUID(), new Pending(level.dimension(), pos.immutable(), null, s.id, now + Balance.QUARTER_PENDING_TICKS));
            p.sendSystemMessage(Component.translatable("message.hearthholm.quarter_first", s.displayName()).withStyle(ChatFormatting.GOLD));
            return;
        }
        Settlement s = m.byId(pd.town());
        if (s == null) { PENDING.remove(p.getUUID()); return; }
        Land.Quarter q = Land.Quarter.of(pd.a().getX(), pd.a().getZ(), pos.getX(), pos.getZ());
        if (!valid(p, m, s, q)) return;   // the first corner stays: place the second stake again
        int area = Land.newArea(s, q), price = Land.price(area);
        PENDING.put(p.getUUID(), new Pending(pd.dim(), pd.a(), pos.immutable(), s.id, now + Balance.QUARTER_PENDING_TICKS));
        offers++;
        p.sendSystemMessage(Component.translatable("message.hearthholm.quarter_offer", q.width(), q.depth(), area, price,
                Caravan.marks(level, s, p)).withStyle(ChatFormatting.YELLOW));
    }

    /** Right click on a stake: buy the offered quarter, or (sneaking) give up the quarter it stands in. */
    public static void onUsed(ServerPlayer p, ServerLevel level, BlockPos pos) {
        SettlementManager m = SettlementService.manager(level);
        Pending pd = PENDING.get(p.getUUID());
        if (pd != null && pd.b() != null && (pos.equals(pd.a()) || pos.equals(pd.b())) && level.getGameTime() <= pd.until()) {
            buy(p, level, m, pd);
            return;
        }
        Settlement s = townOf(m, p, level.dimension(), pos);
        Land.Quarter q = null;
        if (s != null) for (Land.Quarter x : s.land.quarters) if (x.contains(pos.getX(), pos.getZ())) { q = x; break; }
        if (q == null) {
            SettlementService.say(p, pd != null && pd.b() == null ? "quarter_wait_second" : "quarter_none_here");
            return;
        }
        if (!p.isShiftKeyDown()) {
            p.sendSystemMessage(Component.translatable("message.hearthholm.quarter_info", q.width(), q.depth(), s.displayName()).withStyle(ChatFormatting.AQUA));
            return;
        }
        long now = level.getGameTime();
        Long at = RELEASE_AT.get(p.getUUID());
        if (at == null || now - at > 100) {
            RELEASE_AT.put(p.getUUID(), now);
            p.sendSystemMessage(Component.translatable("message.hearthholm.quarter_release_confirm").withStyle(ChatFormatting.RED));
            return;
        }
        RELEASE_AT.remove(p.getUUID());
        s.land.quarters.remove(q);
        changed(level, s);
        released++;
        p.sendSystemMessage(Component.translatable("message.hearthholm.quarter_released", q.width(), q.depth()).withStyle(ChatFormatting.GOLD));
    }

    /** A stake broke: a pending corner on it is forgotten. */
    public static void onRemoved(BlockPos pos) {
        PENDING.values().removeIf(pd -> pos.equals(pd.a()) || pos.equals(pd.b()));
    }

    private static boolean near(Settlement s, int x0, int z0, int x1, int z1) {
        long cx = Math.max(x0, Math.min(x1, s.center.getX())), cz = Math.max(z0, Math.min(z1, s.center.getZ()));
        long dx = cx - s.center.getX(), dz = cz - s.center.getZ();
        long r = Balance.QUARTER_MAX_DISTANCE;
        return dx * dx + dz * dz <= r * r;
    }

    private static boolean valid(ServerPlayer p, SettlementManager m, Settlement s, Land.Quarter q) {
        if (q.width() > Balance.QUARTER_MAX_SIDE || q.depth() > Balance.QUARTER_MAX_SIDE) {
            SettlementService.say(p, "quarter_too_big", q.width(), q.depth(), Balance.QUARTER_MAX_SIDE);
            return false;
        }
        if (q.width() < 2 || q.depth() < 2) {
            SettlementService.say(p, "quarter_too_small");
            return false;
        }
        if (!near(s, q.x0(), q.z0(), q.x1(), q.z1())) {
            SettlementService.say(p, "quarter_far", Balance.QUARTER_MAX_DISTANCE);
            return false;
        }
        Settlement other = Land.claimedByOther(m, s, q.x0(), q.z0(), q.x1(), q.z1());
        if (other != null) {
            SettlementService.say(p, "quarter_overlaps", other.displayName());
            return false;
        }
        if (Land.newArea(s, q) == 0) {
            SettlementService.say(p, "quarter_already_owned");
            return false;
        }
        return true;
    }

    private static void buy(ServerPlayer p, ServerLevel level, SettlementManager m, Pending pd) {
        Settlement s = m.byId(pd.town());
        if (s == null || pd.b() == null) { PENDING.remove(p.getUUID()); return; }
        Land.Quarter q = Land.Quarter.of(pd.a().getX(), pd.a().getZ(), pd.b().getX(), pd.b().getZ());
        if (!valid(p, m, s, q)) { PENDING.remove(p.getUUID()); return; }
        int price = Land.price(Land.newArea(s, q));
        if (!Caravan.payMarks(level, s, p, price)) {
            SettlementService.say(p, "quarter_need_marks", price, Caravan.marks(level, s, p));
            return;
        }
        PENDING.remove(p.getUUID());
        s.land.quarters.add(q);
        changed(level, s);
        bought++;
        // the two other corners get a stake too, so the quarter reads on the ground
        stake(level, new BlockPos(pd.a().getX(), pd.b().getY(), pd.b().getZ()));
        stake(level, new BlockPos(pd.b().getX(), pd.a().getY(), pd.a().getZ()));
        level.playSound(null, pd.b(), SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 0.8f, 1.1f);
        level.playSound(null, pd.b(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 0.9f);
        p.sendSystemMessage(Component.translatable("message.hearthholm.quarter_bought", q.width(), q.depth(), price, s.displayName())
                .withStyle(ChatFormatting.GREEN));
    }

    /** Test hook: buys a quarter for {@code s} without stakes or marks. */
    public static void grant(ServerLevel level, Settlement s, Land.Quarter q) {
        s.land.quarters.add(q);
        changed(level, s);
    }

    private static void changed(ServerLevel level, Settlement s) {
        s.land.changed();
        SettlementService.manager(level).setDirty();
        BuildingBonuses.invalidate(s.id);
        PlotFinder.clear(s.id);
        io.github.operagtx.hearthholm.world.Seasons.invalidateTerritory();
    }

    private static void stake(ServerLevel level, BlockPos near) {
        if (!level.isLoaded(near)) return;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, near.getX(), near.getZ());
        BlockPos at = new BlockPos(near.getX(), y, near.getZ());
        if (Math.abs(y - near.getY()) > 6 || !level.getBlockState(at).canBeReplaced() || !level.getFluidState(at).isEmpty()) return;
        if (!level.getBlockState(at.below()).isFaceSturdy(level, at.below(), net.minecraft.core.Direction.UP)) return;
        level.setBlockAndUpdate(at, ModBlocks.BOUNDARY_STAKE.defaultBlockState());
    }

    // ---- glowing borders -----------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean holding = p.getMainHandItem().is(ModBlocks.BOUNDARY_STAKE.asItem()) || p.getOffhandItem().is(ModBlocks.BOUNDARY_STAKE.asItem());
            Pending pd = PENDING.get(p.getUUID());
            if (pd != null && p.level().getGameTime() > pd.until()) { PENDING.remove(p.getUUID()); pd = null; }
            if (!holding && pd == null) continue;
            ServerLevel level = p.level();
            if (pd != null && pd.dim().equals(level.dimension())) {
                BlockPos b = pd.b() != null ? pd.b() : p.blockPosition();
                outline(level, p, Land.Quarter.of(pd.a().getX(), pd.a().getZ(), b.getX(), b.getZ()), OFFER);
            }
            if (!holding) continue;
            Settlement s = townOf(SettlementService.manager(level), p, level.dimension(), p.blockPosition());
            if (s == null) continue;
            for (Land.Quarter q : s.land.quarters) outline(level, p, q, BORDER);
        }
    }

    /** Dust along the rectangle's edges within 32 blocks of the player, every second block, on the ground. */
    private static void outline(ServerLevel level, ServerPlayer p, Land.Quarter q, DustParticleOptions dust) {
        int px = p.getBlockX(), pz = p.getBlockZ(), reach = 32;
        if (q.x1() < px - reach || q.x0() > px + reach || q.z1() < pz - reach || q.z0() > pz + reach) return;
        for (int x = Math.max(q.x0(), px - reach); x <= Math.min(q.x1(), px + reach); x += 2) {
            dot(level, p, x, q.z0(), dust);
            dot(level, p, x, q.z1(), dust);
        }
        for (int z = Math.max(q.z0(), pz - reach); z <= Math.min(q.z1(), pz + reach); z += 2) {
            dot(level, p, q.x0(), z, dust);
            dot(level, p, q.x1(), z, dust);
        }
    }

    private static void dot(ServerLevel level, ServerPlayer p, int x, int z, DustParticleOptions dust) {
        if (!level.hasChunkAt(new BlockPos(x, p.getBlockY(), z))) return;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        level.sendParticles(p, dust, true, false, x + 0.5, y + 0.3, z + 0.5, 1, 0.05, 0.1, 0.05, 0);
    }
}
