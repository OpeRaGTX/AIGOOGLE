package io.github.operagtx.hearthholm.world.fort;

import com.mojang.brigadier.CommandDispatcher;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.item.FortMapItem;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.Threats;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** Wave G2: coordinator wiring chunk hooks, map trails, caravan rumours, raid integration, and `/hearthholm forts`. */
public final class FortManager {
    private static final Set<Long> PENDING_QUEUE = new LinkedHashSet<>();
    private static final Map<UUID, Trail> MAP_TRAILS = new HashMap<>();
    /** Long.MIN_VALUE = nothing built yet this session (never subtract it: now - MIN_VALUE overflows and blocked every build). */
    private static long lastBuildTick = Long.MIN_VALUE;

    private record Trail(BlockPos target, long endTick) {}

    private FortManager() {}

    public static void init() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> FortPlacer.onChunkLoad(level, chunk, PENDING_QUEUE));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (hand != InteractionHand.MAIN_HAND || level.isClientSide()
                    || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            if (sl.getBlockState(hit.getBlockPos()).is(ModBlocks.ASH_WAR_BANNER)) {
                return FortOutpost.onBannerUse(sp, sl, hit.getBlockPos());
            }
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (hand != InteractionHand.MAIN_HAND || level.isClientSide()
                    || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            ItemStack stack = player.getItemInHand(hand);
            if (stack.isEmpty() || stack.getItem() instanceof FortMapItem) return InteractionResult.PASS;
            return FortLoot.tryUseScroll(sp, sl, stack);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) -> registerCommands(dispatcher));
    }

    public static void reset() {
        PENDING_QUEUE.clear();
        MAP_TRAILS.clear();
        lastBuildTick = Long.MIN_VALUE;
        FortPlacer.reset();
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("hearthholm")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("forts").executes(ctx -> listForts(ctx.getSource()))));
    }

    private static int listForts(CommandSourceStack src) {
        FortStorage storage = FortStorage.get(src.getServer());
        Collection<FortData> all = storage.all();
        src.sendSuccess(() -> Component.literal("Forts in Overworld: " + all.size()), false);
        int shown = 0;
        for (FortData f : all) {
            if (f.isDropped() || shown >= 20) continue;
            shown++;
            String status = f.isCaptured() ? "OUTPOST" : f.isCleared() ? "CLEARED" : f.isBuilt() ? "ACTIVE" : "PENDING";
            src.sendSuccess(() -> Component.literal("- " + f.kind.id() + " [" + status + "] at "
                    + f.center.getX() + ", " + f.center.getY() + ", " + f.center.getZ()), false);
        }
        return shown;
    }

    /** Called once per second from {@code SettlementEvents}. */
    public static void tick(MinecraftServer server) {
        tickTrails(server);
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        FortStorage storage = FortStorage.get(server);

        long now = overworld.getGameTime();
        if (!PENDING_QUEUE.isEmpty() && (lastBuildTick == Long.MIN_VALUE || now < lastBuildTick || now - lastBuildTick >= Balance.FORT_BUILD_INTERVAL_TICKS)) {
            Iterator<Long> it = PENDING_QUEUE.iterator();
            while (it.hasNext()) {
                long key = it.next();
                FortData fort = storage.byRegion(key);
                if (fort == null || fort.isBuilt() || fort.isDropped()) {
                    it.remove();
                    continue;
                }
                if (FortPlacer.tryBuildPending(overworld, fort, storage)) {
                    it.remove();
                    lastBuildTick = now;
                    break;
                }
                if (fort.isDropped()) {
                    it.remove();
                }
            }
        }

        for (FortData f : List.copyOf(storage.all())) {
            if (!f.isBuilt() || f.isDropped()) continue;
            if (f.isCaptured()) FortOutpost.tickOutpost(overworld, f, storage);
            else if (!f.isCleared()) FortGarrison.tickFort(overworld, f, storage);
        }
    }

    // ---- Raid & Overview links --------------------------------------------------------------------

    public static int outpostCount(ServerLevel level, UUID settlementId) {
        if (!level.dimension().equals(Level.OVERWORLD)) return 0;
        return FortStorage.get(level.getServer()).outpostsOf(settlementId).size();
    }

    public static int adjustRaidStrength(ServerLevel level, Settlement s, int base) {
        if (!level.dimension().equals(Level.OVERWORLD)) return base;
        FortStorage storage = FortStorage.get(level.getServer());
        int v = base;
        if (storage.nearestThreatFort(s.center, Balance.FORT_RAID_LINK_RADIUS) != null) {
            v += Balance.FORT_RAID_BONUS_RAIDER;
        }
        if (storage.hasOutpostWithin(s.id, s.center, Balance.FORT_OUTPOST_EFFECT_RADIUS)) {
            v = Math.max(1, (v * (100 - Balance.FORT_OUTPOST_RAID_REDUCE_PERCENT) + 50) / 100);
        }
        return v;
    }

    public static OptionalInt raidDirectionOverride(ServerLevel level, Settlement s) {
        if (!level.dimension().equals(Level.OVERWORLD)) return OptionalInt.empty();
        FortData fort = FortStorage.get(level.getServer()).nearestThreatFort(s.center, Balance.FORT_RAID_LINK_RADIUS);
        if (fort == null) return OptionalInt.empty();
        return OptionalInt.of(Threats.dirOf(s.center, fort.center));
    }

    // ---- Caravan rumours & Fort Map --------------------------------------------------------------

    /** 50% chance on caravan arrival to hint direction & distance to the nearest uncleared fort. */
    public static void maybeCaravanRumour(ServerLevel level, Settlement s) {
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        if (level.getRandom().nextInt(100) >= Balance.FORT_CARAVAN_RUMOUR_CHANCE_PERCENT) return;
        FortStorage storage = FortStorage.get(level.getServer());
        FortData nearest = storage.nearestUncleared(s.center, 0);
        BlockPos target = nearest != null ? nearest.center : findNearestRegionCandidate(level, s.center).pos();
        Component name = nearest != null ? nearest.kind.label() : Component.translatable("fort.hearthholm.ash_fort");
        int dist = horizDist(s.center, target);
        Component dir = directionTo(s.center, target);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.caravan_rumour", name, dist, dir)
                .withStyle(ChatFormatting.YELLOW));
    }

    private record TargetCandidate(FortKind kind, BlockPos pos, @Nullable FortData built) {}

    private static TargetCandidate findNearestRegionCandidate(ServerLevel level, BlockPos from) {
        int rx0 = FortPlacer.regionCoord(from.getX() >> 4);
        int rz0 = FortPlacer.regionCoord(from.getZ() >> 4);
        FortStorage storage = FortStorage.get(level.getServer());
        TargetCandidate best = null;
        double bestSq = Double.MAX_VALUE;
        for (int drx = -2; drx <= 2; drx++) {
            for (int drz = -2; drz <= 2; drz++) {
                long key = FortData.packRegion(rx0 + drx, rz0 + drz);
                FortData existing = storage.byRegion(key);
                if (existing != null) {
                    if (existing.isDropped() || existing.isCleared() || existing.isCaptured()) continue;
                    BlockPos pos = existing.isBuilt() ? existing.center : existing.stake;
                    double d = horizDistSq(from, pos);
                    if (d < bestSq) {
                        bestSq = d;
                        best = new TargetCandidate(existing.kind, pos, existing);
                    }
                } else {
                    FortData plan = FortPlacer.planForRegion(level, rx0 + drx, rz0 + drz, 0);
                    double d = horizDistSq(from, plan.stake);
                    if (d < bestSq) {
                        bestSq = d;
                        best = new TargetCandidate(plan.kind, plan.stake, null);
                    }
                }
            }
        }
        if (best == null) {
            FortData plan = FortPlacer.planForRegion(level, rx0, rz0, 0);
            return new TargetCandidate(plan.kind, plan.stake, null);
        }
        return best;
    }

    public static void useFortMap(ServerPlayer player, ServerLevel level) {
        if (!level.dimension().equals(Level.OVERWORLD)) {
            player.sendOverlayMessage(Component.translatable("message.hearthholm.fort_map_none").withStyle(ChatFormatting.GRAY));
            return;
        }
        FortStorage storage = FortStorage.get(level.getServer());
        FortData nearestBuilt = storage.nearestUncleared(player.blockPosition(), 0);
        TargetCandidate target = nearestBuilt != null
                ? new TargetCandidate(nearestBuilt.kind, nearestBuilt.center, nearestBuilt)
                : findNearestRegionCandidate(level, player.blockPosition());

        int dist = horizDist(player.blockPosition(), target.pos());
        Component dir = directionTo(player.blockPosition(), target.pos());
        if (dist <= 40 && target.built() != null) {
            if (!target.built().isFound()) {
                target.built().setFound(true);
                storage.setDirty();
            }
            player.sendOverlayMessage(Component.translatable("message.hearthholm.fort_map_found",
                    target.kind().label(), dist, dir).withStyle(ChatFormatting.GREEN));
        } else {
            player.sendOverlayMessage(Component.translatable("message.hearthholm.fort_map_point",
                    target.kind().label(), dist, dir).withStyle(ChatFormatting.GOLD));
        }
        MAP_TRAILS.put(player.getUUID(), new Trail(target.pos(), level.getGameTime() + Balance.FORT_MAP_TRAIL_TICKS));
    }

    public static int trailCount() {
        return MAP_TRAILS.size();
    }

    private static void tickTrails(MinecraftServer server) {
        if (MAP_TRAILS.isEmpty()) return;
        Iterator<Map.Entry<UUID, Trail>> it = MAP_TRAILS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Trail> e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Trail t = e.getValue();
            if (p == null || !p.isAlive() || p.level().getGameTime() >= t.endTick()) {
                it.remove();
                continue;
            }
            double dx = t.target().getX() + 0.5 - p.getX();
            double dz = t.target().getZ() + 0.5 - p.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 3) continue;
            ServerLevel level = p.level();
            for (int k = 3; k <= 24; k += 3) {
                double f = Math.min(k, len) / len;
                level.sendParticles(p, ParticleTypes.END_ROD, true, true,
                        p.getX() + dx * f, p.getY() + 0.6, p.getZ() + dz * f, 1, 0.05, 0.05, 0.05, 0.0);
            }
        }
    }

    private static Component directionTo(BlockPos from, BlockPos to) {
        double a = Math.atan2(to.getX() - from.getX(), -(to.getZ() - from.getZ()));
        return Component.translatable("direction.hearthholm.to." + Math.floorMod((int) Math.round(a / (Math.PI / 4)), 8));
    }

    private static int horizDist(BlockPos a, BlockPos b) {
        return (int) Math.round(Math.sqrt(horizDistSq(a, b)));
    }

    private static double horizDistSq(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }
}
