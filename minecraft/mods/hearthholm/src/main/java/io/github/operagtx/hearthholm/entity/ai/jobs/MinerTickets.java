package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Wave N3: a miner on shift keeps his own small chunk ticket (like an ender pearl in flight), so he keeps digging at diamond depth when the player is
 * far away: outside the player's simulation distance his chunk would freeze. The ticket sits on his current chunk and follows him (also on his way to
 * the warehouse and back); the radius makes his chunk and the ring around it simulate, so paths stay inside loaded chunks. Two kinds of "anchor" chunks
 * are only kept loaded (not simulated) beside it: the one of his mine marker (claim, chest, progress) and the ones of the warehouse chests (trips).
 *
 * <p>It exists only while: he is alive and a miner of a settlement, on shift (after the shift only while he is still walking home, at most
 * {@link Balance#MINER_TICKET_GRACE_TICKS}), not asleep, within {@link Balance#MINER_TICKET_RANGE} of his mine marker, an owner or co-owner of the
 * settlement is online in that dimension (the world never stays awake for nobody), and fewer than {@link Balance#MINER_TICKETS_MAX} other miners of the
 * settlement hold one. The ticket types are not persistent and time out after 5 seconds, so a missed release can never keep a chunk loaded.
 */
public final class MinerTickets {
    /** Loads and simulates, no persistence, no dimension keep-alive; re-added every second, gone 5 seconds after the last refresh. */
    private static final TicketType WORK = new TicketType(100L, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION);
    /** Only keeps the chunks loaded (marker, warehouse). */
    private static final TicketType ANCHOR = new TicketType(100L, TicketType.FLAG_LOADING);

    private static final class Held {
        final ResourceKey<Level> dim;
        final UUID settlement;
        ChunkPos chunk;
        BlockPos marker;
        List<ChunkPos> anchors = List.of();
        long refreshed, lastSeen, anchorsAt = -1000, offShiftSince = -1;

        Held(ResourceKey<Level> dim, UUID settlement, ChunkPos chunk, BlockPos marker, long now) {
            this.dim = dim;
            this.settlement = settlement;
            this.chunk = chunk;
            this.marker = marker;
            this.refreshed = now;
            this.lastSeen = now;
        }
    }

    private static final Map<UUID, Held> HELD = new HashMap<>();

    private MinerTickets() {}

    /** Called every server tick by a miner's own AI step (cheap: a chunk comparison most of the time). */
    public static void tick(SettlerEntity s, ServerLevel level) {
        UUID id = s.getUUID();
        Held h = HELD.get(id);
        ChunkPos cp = s.chunkPosition();
        long now = level.getGameTime();
        if (h != null) {
            h.lastSeen = now;
            if (h.chunk.equals(cp) && now - h.refreshed < 20) return;
        } else if (s.tickCount % 10 != 0) {
            return;
        }
        BlockPos marker = markerOf(s, h);
        if (marker == null || !wanted(s, level, h, marker, now)) {
            if (h != null) release(level.getServer(), id);
            return;
        }
        Settlement st = s.settlement();
        if (h == null) {
            h = new Held(level.dimension(), st.id, cp, marker, now);
            HELD.put(id, h);
        } else {
            h.marker = marker;
        }
        ChunkPos old = h.chunk;
        h.chunk = cp;
        level.getChunkSource().addTicketWithRadius(WORK, cp, Balance.MINER_TICKET_RADIUS);   // the new ticket first, then the old one goes: no flicker of the chunk under him
        if (!old.equals(cp) && !sharedBy(id, h.dim, old)) level.getChunkSource().removeTicketWithRadius(WORK, old, Balance.MINER_TICKET_RADIUS);
        if (now - h.anchorsAt > 100) {
            h.anchorsAt = now;
            h.anchors = anchorChunks(st, h.marker, level);
        }
        for (ChunkPos a : h.anchors) level.getChunkSource().addTicketWithRadius(ANCHOR, a, a.equals(ChunkPos.containing(h.marker)) ? 1 : 0);
        h.refreshed = now;
    }

    private static @Nullable BlockPos markerOf(SettlerEntity s, @Nullable Held h) {
        if (s.isMiner() && s.brain().job() instanceof MinerJob job) {
            WorkSiteBlockEntity w = job.currentSite();
            if (w != null) return w.getBlockPos();
        }
        return h == null ? null : h.marker;   // the marker chunk may be unloaded for a moment: the last known place stays good
    }

    /** The marker's chunk and the chunks of the warehouse chests inside the miner's range. */
    private static List<ChunkPos> anchorChunks(Settlement st, BlockPos marker, ServerLevel level) {
        Set<ChunkPos> out = new LinkedHashSet<>();
        out.add(ChunkPos.containing(marker));
        long r2 = (long) Balance.MINER_TICKET_RANGE * Balance.MINER_TICKET_RANGE;
        for (BlockPos p : st.storagePositions()) {
            long dx = p.getX() - marker.getX(), dz = p.getZ() - marker.getZ();
            if (dx * dx + dz * dz <= r2 && out.size() < 9) out.add(ChunkPos.containing(p));
        }
        return new ArrayList<>(out);
    }

    private static boolean wanted(SettlerEntity s, ServerLevel level, @Nullable Held h, BlockPos marker, long now) {
        if (!s.isAlive() || s.isRemoved() || !s.hasArrived() || s.isLeaving() || s.inParty() || s.isSleeping() || !s.isMiner()) return false;
        Settlement st = s.settlement();
        if (st == null || !level.dimension().equals(st.dimension)) return false;
        long dx = s.getBlockX() - marker.getX(), dz = s.getBlockZ() - marker.getZ();
        if (dx * dx + dz * dz > (long) Balance.MINER_TICKET_RANGE * Balance.MINER_TICKET_RANGE) return false;
        if (s.isWorkTime()) {
            if (h != null) h.offShiftSince = -1;
        } else {
            if (h == null) return false;   // a miner who never worked this shift gets nothing for going home
            if (h.offShiftSince < 0) h.offShiftSince = now;
            if (now - h.offShiftSince > Balance.MINER_TICKET_GRACE_TICKS) return false;
        }
        boolean ownerHere = false;
        for (ServerPlayer p : level.players()) {
            if (SettlementService.isOwnerOrCoOwner(st, p.getUUID())) { ownerHere = true; break; }
        }
        if (!ownerHere) return false;
        if (h == null) {
            int n = 0;
            for (Held o : HELD.values()) if (o.settlement.equals(st.id)) n++;
            if (n >= Balance.MINER_TICKETS_MAX) return false;
        }
        return true;
    }

    private static boolean sharedBy(UUID except, ResourceKey<Level> dim, ChunkPos chunk) {
        for (Map.Entry<UUID, Held> e : HELD.entrySet()) {
            if (!e.getKey().equals(except) && e.getValue().dim.equals(dim) && e.getValue().chunk.equals(chunk)) return true;
        }
        return false;
    }

    /** Drops the ticket of this miner (death, profession change, unloaded); the anchors simply run out. */
    public static void release(SettlerEntity s) {
        if (HELD.isEmpty() || !(s.level() instanceof ServerLevel sl)) return;
        release(sl.getServer(), s.getUUID());
    }

    private static void release(MinecraftServer server, UUID id) {
        Held h = HELD.remove(id);
        if (h == null) return;
        ServerLevel l = server.getLevel(h.dim);
        if (l != null && !sharedBy(id, h.dim, h.chunk)) l.getChunkSource().removeTicketWithRadius(WORK, h.chunk, Balance.MINER_TICKET_RADIUS);
    }

    /** Server tick housekeeping: a miner that stopped ticking (his chunk went away) loses his entry after 10 seconds, so the cap never leaks. */
    public static void sweep(MinecraftServer server) {
        if (HELD.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Held>> it = HELD.entrySet().iterator(); it.hasNext(); ) {
            Held h = it.next().getValue();
            ServerLevel l = server.getLevel(h.dim);
            if (l == null) { it.remove(); continue; }
            if (l.getGameTime() - h.lastSeen > 200) it.remove();   // the 5 second timeout of the tickets does the rest
        }
    }

    public static void clear() {
        HELD.clear();
    }

    // ---- test hooks ----------------------------------------------------------------------------

    /** Number of miners holding a ticket now (all settlements). */
    public static int heldCount() { return HELD.size(); }

    public static boolean holds(UUID miner) { return HELD.containsKey(miner); }

    public static @Nullable ChunkPos chunkOf(UUID miner) {
        Held h = HELD.get(miner);
        return h == null ? null : h.chunk;
    }
}
