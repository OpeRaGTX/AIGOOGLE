package io.github.operagtx.hearthholm.perf;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * PERF2: each town's board of targets in use, so two settlers never walk to the same tree, crop, dark spot, animal, hive,
 * fishing spot, chest or construction supply. {@link #reserve} holds one target of a {@link Kind} (taking a new one frees
 * the old); {@link #add} holds several (a guard's torch spots of one round). A hold ends when its time runs out, when the holder is gone (dead, unloaded, left the town) or when the
 * job releases it. Settlers without a town never block anyone.
 * <p>The board lives in memory only: after a restart every target is simply free again.
 */
public final class Reservations {
    public enum Kind { TREE, CROP, TORCH, ANIMAL, HIVE, FISH, LOAD, SUPPLY }

    private record Key(Kind kind, long target) {}

    private record Hold(UUID who, long until) {}

    private static final class Board {
        final Map<Key, Hold> holds = new HashMap<>();
        final Map<UUID, Map<Kind, java.util.Set<Key>>> mine = new HashMap<>();
    }

    private static final Map<UUID, Board> BOARDS = new HashMap<>();

    private Reservations() {}

    public static long key(BlockPos p) { return p.asLong(); }

    public static long key(Entity e) { return e.getId(); }

    private static Board board(SettlerEntity s) {
        UUID town = s.settlementId();
        return town == null ? null : BOARDS.computeIfAbsent(town, k -> new Board());
    }

    /** True when nobody else in this settler's town holds {@code target} right now. */
    public static boolean free(SettlerEntity s, Kind kind, long target) {
        Board b = board(s);
        if (b == null) return true;
        Hold h = b.holds.get(new Key(kind, target));
        return h == null || h.who.equals(s.getUUID()) || !alive(s, b, new Key(kind, target), h);
    }

    /**
     * Takes {@code target} for {@code ttl} ticks (renews an own hold); frees this settler's previous target of the same kind.
     * Returns false, changing nothing, when another settler holds it.
     */
    public static boolean reserve(SettlerEntity s, Kind kind, long target, int ttl) {
        return take(s, kind, target, ttl, true);
    }

    /** Like {@link #reserve}, but keeps this settler's other targets of the same kind. */
    public static boolean add(SettlerEntity s, Kind kind, long target, int ttl) {
        return take(s, kind, target, ttl, false);
    }

    private static boolean take(SettlerEntity s, Kind kind, long target, int ttl, boolean single) {
        Board b = board(s);
        if (b == null) return true;
        Key k = new Key(kind, target);
        Hold h = b.holds.get(k);
        if (h != null && !h.who.equals(s.getUUID()) && alive(s, b, k, h)) return false;
        java.util.Set<Key> own = b.mine.computeIfAbsent(s.getUUID(), u -> new HashMap<>()).computeIfAbsent(kind, x -> new java.util.HashSet<>());
        if (single) {
            for (Key old : own) if (!old.equals(k)) dropOwn(b, s.getUUID(), old);
            own.clear();
        }
        own.add(k);
        b.holds.put(k, new Hold(s.getUUID(), s.level().getGameTime() + ttl));
        return true;
    }

    private static void dropOwn(Board b, UUID who, Key k) {
        Hold h = b.holds.get(k);
        if (h != null && h.who.equals(who)) b.holds.remove(k);
    }

    /** Frees one target this settler holds (the work there is done). */
    public static void release(SettlerEntity s, Kind kind, long target) {
        Board b = board(s);
        if (b == null) return;
        Key k = new Key(kind, target);
        var own = b.mine.get(s.getUUID());
        if (own != null && own.containsKey(kind)) own.get(kind).remove(k);
        dropOwn(b, s.getUUID(), k);
    }

    /** Frees every target of one kind this settler holds. */
    public static void release(SettlerEntity s, Kind kind) {
        Board b = board(s);
        if (b == null) return;
        var own = b.mine.get(s.getUUID());
        java.util.Set<Key> keys = own == null ? null : own.remove(kind);
        if (keys != null) for (Key k : keys) dropOwn(b, s.getUUID(), k);
    }

    /** Frees everything this settler holds (job change, death, leaving). */
    public static void releaseAll(SettlerEntity s) {
        Board b = board(s);
        if (b == null) return;
        var own = b.mine.remove(s.getUUID());
        if (own != null) for (var keys : own.values()) for (Key k : keys) dropOwn(b, s.getUUID(), k);
    }

    /** True when another settler of the town holds a target of this kind within {@code r} blocks of {@code p} (block targets only). */
    public static boolean heldNear(SettlerEntity s, Kind kind, BlockPos p, int r) {
        Board b = board(s);
        if (b == null || b.holds.isEmpty()) return false;
        long r2 = (long) r * r;
        for (var e : new java.util.ArrayList<>(b.holds.entrySet())) {
            Key k = e.getKey();
            if (k.kind != kind || e.getValue().who.equals(s.getUUID())) continue;
            if (BlockPos.of(k.target).distSqr(p) <= r2 && alive(s, b, k, e.getValue())) return true;
        }
        return false;
    }

    /** Who holds {@code target} (tests, debug), or null. */
    public static UUID holder(SettlerEntity s, Kind kind, long target) {
        Board b = board(s);
        Hold h = b == null ? null : b.holds.get(new Key(kind, target));
        return h == null || !alive(s, b, new Key(kind, target), h) ? null : h.who;
    }

    /** Holds currently on a town's board (tests, debug, /hearthholm perf). */
    public static int size(UUID town) {
        Board b = BOARDS.get(town);
        return b == null ? 0 : b.holds.size();
    }

    /** Drops holds whose time ran out (once a minute), so a dead settler's holds do not pile up. */
    public static void sweep(long now) {
        for (var it = BOARDS.values().iterator(); it.hasNext(); ) {
            Board b = it.next();
            b.holds.values().removeIf(h -> now >= h.until);
            b.mine.values().forEach(own -> {
                own.values().forEach(keys -> keys.removeIf(k -> !b.holds.containsKey(k)));
                own.values().removeIf(java.util.Set::isEmpty);
            });
            b.mine.values().removeIf(Map::isEmpty);
            if (b.holds.isEmpty()) it.remove();
        }
    }

    public static void reset() {
        BOARDS.clear();
    }

    /** A hold counts while its time lasts and its holder is a living settler of the same town; a stale one is dropped. */
    private static boolean alive(SettlerEntity asker, Board b, Key k, Hold h) {
        boolean ok = asker.level().getGameTime() < h.until && asker.level() instanceof ServerLevel sl
                && sl.getEntity(h.who) instanceof SettlerEntity holder && holder.isAlive()
                && java.util.Objects.equals(holder.settlementId(), asker.settlementId());
        if (!ok) {
            b.holds.remove(k);
            var own = b.mine.get(h.who);
            if (own != null && own.containsKey(k.kind)) own.get(k.kind).remove(k);
        }
        return ok;
    }
}
