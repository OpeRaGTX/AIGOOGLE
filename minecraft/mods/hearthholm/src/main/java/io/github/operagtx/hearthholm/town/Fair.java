package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.block.MarketStallBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.trader.TraderEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wave N4: Market Fair lifecycle.
 * When a caravan arrives at a Village+ settlement (tier &ge; 2) that has at least one {@link MarketStallBlock},
 * the visit extends into a Fair with up to {@link Balance#FAIR_MAX_VENDORS} extra street vendors,
 * +{@link Balance#FAIR_SELL_BONUS_PERCENT}% sell payouts, leisurely villager strolling, renown, and a chronicle entry.
 */
public final class Fair {
    private Fair() {}

    /** True when the settlement qualifies to turn a caravan visit into a Market Fair. */
    public static boolean eligible(Settlement s) {
        return s.tier().index() >= 2 && !s.civic.markets.isEmpty();
    }

    /** Starts a fair for the active caravan arrival, spawning up to {@link Balance#FAIR_MAX_VENDORS} street vendors. */
    public static void start(ServerLevel level, Settlement s, MerchantArchetype mainArchetype) {
        discardVendors(level, s);
        long now = level.getGameTime();
        long stay = Math.max(Caravan.STAY, (long) Caravan.STAY * Balance.FAIR_STAY_PERCENT / 100L);
        s.civic.caravanEnd = now + stay;

        s.fair.active = true;
        s.fair.startTick = now;
        s.fair.endTick = now + stay;
        s.fair.seed = level.getRandom().nextLong();
        s.fair.vendors.clear();
        s.fair.stalls.clear();

        List<BlockPos> stalls = new ArrayList<>();
        for (BlockPos p : s.civic.markets) {
            if (stalls.size() >= Balance.FAIR_MAX_VENDORS) break;
            if (!level.isLoaded(p) || level.getBlockState(p).getBlock() instanceof MarketStallBlock) {
                stalls.add(p.immutable());
            }
        }
        if (stalls.isEmpty()) {
            s.fair.active = false;
            s.fair.endTick = -1L;
            return;
        }

        for (int i = 0; i < stalls.size(); i++) {
            BlockPos stall = stalls.get(i);
            MerchantArchetype vArch = MerchantArchetype.forFairVendor(mainArchetype, i, s.fair.seed);
            TraderEntity vendor = ModEntities.TRADER.create(level, EntitySpawnReason.EVENT);
            if (vendor == null) {
                s.fair.vendors.add(Util.NIL_UUID);
                s.fair.stalls.add(stall);
                continue;
            }
            BlockPos stand = vendorStandSpot(level, stall);
            vendor.setPos(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
            vendor.setFairVendor(s.id, stall, i, vArch.key());
            level.addFreshEntity(vendor);
            s.fair.vendors.add(vendor.getUUID());
            s.fair.stalls.add(stall);
            Fx.fairFlags(level, stall);
        }

        s.count("fairs", 1);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.fair_started",
                mainArchetype.label(), s.fair.stalls.size()).withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
    }

    /** Once-a-second fair maintenance: day-before announcement, broken-stall vendor cleanup, flags & end check. */
    public static void tick(ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        long day = SettlementService.day(level);
        if (!s.fair.active) {
            if (!s.civic.caravanHere(now) && s.civic.lastCaravan != -1 && eligible(s)
                    && day == s.civic.lastCaravan + Caravan.PERIOD - 1
                    && s.stats.getOrDefault("fair_announce_day", -1) != (int) day) {
                s.stats.put("fair_announce_day", (int) day);
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.fair_tomorrow").withStyle(ChatFormatting.YELLOW));
                SettlementService.manager(level).setDirty();
            }
            return;
        }

        if (now >= s.fair.endTick || !s.civic.caravanHere(now)) {
            end(level, s);
            return;
        }

        boolean changed = false;
        for (int i = 0; i < s.fair.stalls.size() && i < s.fair.vendors.size(); i++) {
            BlockPos stall = s.fair.stalls.get(i);
            UUID vid = s.fair.vendors.get(i);
            if (!Util.NIL_UUID.equals(vid) && level.isLoaded(stall)
                    && !(level.getBlockState(stall).getBlock() instanceof MarketStallBlock)) {
                Entity e = level.getEntity(vid);
                if (e != null) {
                    level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 1, e.getZ(), 8, 0.3, 0.5, 0.3, 0.02);
                    e.discard();
                }
                s.fair.vendors.set(i, Util.NIL_UUID);
                changed = true;
            }
        }
        if (changed) SettlementService.manager(level).setDirty();

        if ((now / 20) % 3 == 0) {
            for (int i = 0; i < s.fair.stalls.size() && i < s.fair.vendors.size(); i++) {
                if (Util.NIL_UUID.equals(s.fair.vendors.get(i))) continue;
                BlockPos stall = s.fair.stalls.get(i);
                if (level.isLoaded(stall)) Fx.fairFlags(level, stall);
            }
            if ((now / 20) % 9 == 0 && !s.fair.stalls.isEmpty()) {
                BlockPos first = s.fair.stalls.getFirst();
                if (level.isLoaded(first)) {
                    level.playSound(null, first, SoundEvents.VILLAGER_AMBIENT, SoundSource.NEUTRAL, 0.45f, 1.05f);
                }
            }
        }
    }

    /** Ends the active fair cleanly, removing street vendors, granting renown, and recording a chronicle entry. */
    public static void end(ServerLevel level, Settlement s) {
        if (!s.fair.active) return;
        discardVendors(level, s);
        s.fair.active = false;
        s.fair.endTick = -1L;
        s.fair.vendors.clear();
        s.fair.stalls.clear();

        int renown = Math.max(0, Balance.FAIR_RENOWN);
        if (renown > 0) s.addRenown(renown);
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_FAIR,
                Component.translatable("chronicle.hearthholm.fair_ended", renown), null);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.fair_ended", renown).withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
    }

    private static void discardVendors(ServerLevel level, Settlement s) {
        for (UUID vid : s.fair.vendors) {
            if (vid == null || Util.NIL_UUID.equals(vid)) continue;
            Entity e = level.getEntity(vid);
            if (e != null) {
                level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 1, e.getZ(), 8, 0.3, 0.5, 0.3, 0.02);
                e.discard();
            }
        }
    }

    public static boolean isVendorValid(ServerLevel level, Settlement s, int vendorIndex) {
        if (!s.fairActive(level.getGameTime())) return false;
        if (vendorIndex < 0 || vendorIndex >= s.fair.vendors.size() || vendorIndex >= s.fair.stalls.size()) return false;
        UUID vid = s.fair.vendors.get(vendorIndex);
        if (vid == null || Util.NIL_UUID.equals(vid)) return false;
        BlockPos stall = s.fair.stalls.get(vendorIndex);
        return !level.isLoaded(stall) || level.getBlockState(stall).getBlock() instanceof MarketStallBlock;
    }

    public static MerchantArchetype vendorArchetype(Settlement s, int vendorIndex) {
        return MerchantArchetype.forFairVendor(MerchantArchetype.current(s), vendorIndex, s.fair.seed);
    }

    private static BlockPos vendorStandSpot(ServerLevel level, BlockPos stall) {
        int[][] offsets = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int[] o : offsets) {
            BlockPos p = stall.offset(o[0], 0, o[1]);
            if (level.isLoaded(p)
                    && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                    && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) {
                return p;
            }
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, stall.getX() + 1, stall.getZ());
        return new BlockPos(stall.getX() + 1, Math.max(stall.getY(), y), stall.getZ());
    }
}
