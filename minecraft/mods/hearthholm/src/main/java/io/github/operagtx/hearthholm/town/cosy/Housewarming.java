package io.github.operagtx.hearthholm.town.cosy;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Wave U1: housewarming. When a house gets its first residents, the neighbours come by on the next evening with a small
 * gift each (made from thin air: the warehouse loses nothing). Once per house, ever; houses of old saves are marked silently.
 */
public final class Housewarming {
    public static final String KIND = "housewarming";
    static final Item[] GIFTS = {Items.BREAD, Items.POPPY, Items.CANDLE, Items.PUMPKIN_PIE, Items.HONEY_BOTTLE, Items.APPLE, Items.DANDELION};

    /** A running party (runtime only: a restart just retries it next evening). */
    static final class Party {
        final BlockPos anchor, gather;
        final List<UUID> hosts, guests;
        final long start;
        final Set<UUID> arrived = new HashSet<>();

        Party(BlockPos anchor, BlockPos gather, List<UUID> hosts, List<UUID> guests, long start) {
            this.anchor = anchor; this.gather = gather; this.hosts = hosts; this.guests = guests; this.start = start;
        }
    }

    private static final Map<UUID, Party> ACTIVE = new HashMap<>();
    /** House anchor -> game time it was first seen lived in (so a house settled during the evening waits a day). */
    private static final Map<BlockPos, Long> FIRST_SEEN = new HashMap<>();

    private Housewarming() {}

    public static void reset() { ACTIVE.clear(); FIRST_SEEN.clear(); }

    public static boolean active(Settlement s) { return ACTIVE.containsKey(s.id); }

    /** Every second from {@link Cosy#tick}. */
    public static void tick(ServerLevel level, Settlement s) {
        if (!s.housewarmInit) {   // an old save (or a brand-new town): today's lived-in houses had their day already
            for (BuildingRecord b : s.buildings) if (isHouse(b) && !hosts(s, b).isEmpty()) s.housewarmed.add(b.anchor());
            s.housewarmInit = true;
            SettlementService.manager(level).setDirty();
            return;
        }
        long now = level.getGameTime();
        Party p = ACTIVE.get(s.id);
        if (p != null) {
            if (danger(level, s)) { cancel(s); return; }
            if (now - p.start >= Balance.HOUSEWARMING_TICKS) finish(level, s, p);
            return;
        }
        long t = Math.floorMod(level.getOverworldClockTime(), 24000L);
        BuildingRecord house = pending(s, now, t);
        if (house == null || t < Balance.HOUSEWARMING_TIME || t > Balance.HOUSEWARMING_TIME + Balance.HOUSEWARMING_WINDOW || danger(level, s)) return;
        int day = (int) SettlementService.day(level);
        if (s.stats.getOrDefault("housewarming_day", -1) == day) return;   // one housewarming per town per evening
        start(level, s, house, now, day);
    }

    /** Test/direct helper: starts the housewarming of {@code house} now, whatever the hour. */
    public static boolean startNow(ServerLevel level, Settlement s, BuildingRecord house) {
        if (ACTIVE.containsKey(s.id) || s.housewarmed.contains(house.anchor()) || hosts(s, house).isEmpty()) return false;
        start(level, s, house, level.getGameTime(), (int) SettlementService.day(level));
        return ACTIVE.containsKey(s.id);
    }

    static boolean isHouse(BuildingRecord b) {
        return b.is(BuildingRecord.HOUSING) && !b.is(BuildingRecord.HALL) && b.valid();
    }

    static List<ResidentRecord> hosts(Settlement s, BuildingRecord b) {
        List<ResidentRecord> out = new ArrayList<>();
        for (ResidentRecord r : s.residents)
            if (r.bed != null && !r.isAway() && (b.beds().contains(r.bed) || b.cradles().contains(r.bed))) out.add(r);
        return out;
    }

    private static @Nullable BuildingRecord pending(Settlement s, long now, long dayTime) {
        for (BuildingRecord b : s.buildings) {
            if (!isHouse(b) || s.housewarmed.contains(b.anchor()) || hosts(s, b).isEmpty()) continue;
            long seen = FIRST_SEEN.computeIfAbsent(b.anchor(), k -> now);
            // settled this very evening: the neighbours come tomorrow
            boolean settledTonight = now - seen < 24000 && dayTime >= Balance.HOUSEWARMING_TIME && now - seen <= dayTime - Balance.HOUSEWARMING_TIME;
            if (!settledTonight) return b;
        }
        return null;
    }

    private static boolean danger(ServerLevel level, Settlement s) {
        return s.alarm || s.raid.phase != RaidState.NONE || s.festivalActive(level.getGameTime());
    }

    private static void start(ServerLevel level, Settlement s, BuildingRecord house, long now, int day) {
        List<ResidentRecord> hostRecs = hosts(s, house);
        List<UUID> hosts = new ArrayList<>();
        for (ResidentRecord r : hostRecs) hosts.add(r.uuid);
        List<SettlerEntity> candidates = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (hosts.contains(r.uuid) || r.isAway()) continue;
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive() || e.isChild()) continue;
            if (e.isWorkTime() || e.isSleeping() || e.inParty() || e.isLeaving() || Errands.busy(e.getUUID())) continue;
            candidates.add(e);
        }
        if (candidates.isEmpty()) {
            boolean anyoneElse = s.residents.size() > hostRecs.size();
            if (anyoneElse) return;   // the neighbours are still busy (work, a late shift): try again in a second, the evening is not spent
            s.housewarmed.add(house.anchor());   // the founders' own first house: nobody to invite, nothing to wait for
            s.stats.put("housewarming_day", day);
            SettlementService.manager(level).setDirty();
            return;
        }
        BlockPos anchor = doorstep(level, house.anchor());   // the neighbours gather at the door
        candidates.sort(Comparator.comparingInt((SettlerEntity e) -> -closeness(s, e, hostRecs))
                .thenComparingDouble(e -> e.blockPosition().distSqr(anchor)));
        List<UUID> guests = new ArrayList<>();
        for (SettlerEntity e : candidates) {
            if (guests.size() >= Math.max(1, Balance.HOUSEWARMING_GUESTS)) break;
            guests.add(e.getUUID());
        }
        Party p = new Party(house.anchor(), anchor, hosts, guests, now);
        ACTIVE.put(s.id, p);
        s.stats.put("housewarming_day", day);
        long deadline = now + Balance.HOUSEWARMING_TICKS + 200;
        for (UUID h : hosts)
            Errands.assign(h, new Errands.Errand(KIND, List.of(anchor), "housewarming_host", "housewarming_host",
                    Math.max(200, Balance.HOUSEWARMING_TICKS - 200), null, deadline, false));
        for (UUID g : guests)
            Errands.assign(g, new Errands.Errand(KIND, List.of(anchor), "housewarming_guest", "housewarming_guest",
                    300, (e, stop) -> arrive(level, s, e), deadline, false));
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.housewarming_soon", names(s, hosts)).withStyle(ChatFormatting.YELLOW));
    }

    /** The spot just outside the house's door nearest to its anchor (the anchor itself when no door is found). */
    static BlockPos doorstep(ServerLevel level, BlockPos anchor) {
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-7, -2, -7), anchor.offset(7, 2, 7))) {
            var st = level.getBlockState(p);
            if (!(st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)
                    || st.getValue(net.minecraft.world.level.block.DoorBlock.HALF) != net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER) continue;
            double d = p.distSqr(anchor);
            if (d < bd) { bd = d; best = p.immutable(); }
        }
        if (best == null) return anchor;
        BlockPos out = best;
        double far = -1;
        for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos q = best.relative(dir, 2);
            double d = q.distSqr(anchor);
            if (d > far && level.getBlockState(q).isAir()) { far = d; out = q; }
        }
        return out;
    }

    /** Kin of the hosts first, then their friends. */
    private static int closeness(Settlement s, SettlerEntity e, List<ResidentRecord> hosts) {
        int best = 0;
        for (ResidentRecord h : hosts) {
            boolean kin = h.uuid.equals(e.family().partner()) || h.family.parents().contains(e.getUUID())
                    || h.family.children().contains(e.getUUID()) || e.family().parents().stream().anyMatch(h.family.parents()::contains);
            if (kin) best = Math.max(best, 2);
            else if (e.affinity(h.uuid) > Social.FRIEND_AFFINITY) best = Math.max(best, 1);
        }
        return best;
    }

    /** A guest reaches the door: a gift, hearts and a little chime. */
    private static boolean arrive(ServerLevel level, Settlement s, SettlerEntity guest) {
        Party p = ACTIVE.get(s.id);
        if (p == null || !p.arrived.add(guest.getUUID())) return false;
        ItemStack gift = new ItemStack(GIFTS[level.getRandom().nextInt(GIFTS.length)]);
        BuildingRecord house = null;
        for (BuildingRecord b : s.buildings) if (b.anchor().equals(p.anchor)) house = b;
        if (house == null || !intoContainer(level, house, gift)) {
            SettlerEntity host = null;
            for (UUID h : p.hosts) if (level.getEntity(h) instanceof SettlerEntity e && e.isAlive()) { host = e; break; }
            if (host != null) host.store(gift);
            else net.minecraft.world.level.block.Block.popResource(level, p.gather, gift);
        }
        level.sendParticles(ParticleTypes.HEART, guest.getX(), guest.getY() + 1.8, guest.getZ(), 4, 0.4, 0.3, 0.4, 0.02);
        level.playSound(null, guest.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.NEUTRAL, 0.5f, 1.2f + level.getRandom().nextFloat() * 0.4f);
        guest.addThought("housewarming_guest", Balance.HOUSEWARMING_GUEST_MOOD, 24000L);
        return true;
    }

    private static boolean intoContainer(ServerLevel level, BuildingRecord house, ItemStack gift) {
        for (BlockPos pos : house.containers()) {
            if (!(level.getBlockEntity(pos) instanceof Container c)) continue;
            for (int i = 0; i < c.getContainerSize() && !gift.isEmpty(); i++) {
                ItemStack in = c.getItem(i);
                if (in.isEmpty()) { c.setItem(i, gift.copy()); gift.setCount(0); }
                else if (ItemStack.isSameItemSameComponents(in, gift) && in.getCount() < in.getMaxStackSize()) {
                    int move = Math.min(gift.getCount(), in.getMaxStackSize() - in.getCount());
                    in.grow(move);
                    gift.shrink(move);
                }
            }
            c.setChanged();
            if (gift.isEmpty()) return true;
        }
        return false;
    }

    private static void finish(ServerLevel level, Settlement s, Party p) {
        ACTIVE.remove(s.id);
        for (UUID u : p.hosts) {
            Errands.cancel(u);
            if (level.getEntity(u) instanceof SettlerEntity e && e.isAlive())
                e.addThought("housewarming_host", Balance.HOUSEWARMING_HOST_MOOD, 48000L);
        }
        for (UUID u : p.guests) if (Errands.busyWith(u, KIND)) Errands.cancel(u);
        s.housewarmed.add(p.anchor);
        int n = s.stats.getOrDefault("housewarmings", 0) + 1;
        s.stats.put("housewarmings", n);
        Component hostNames = names(s, p.hosts);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.housewarming_done", hostNames, p.arrived.size()).withStyle(ChatFormatting.GREEN));
        if (n <= Balance.HOUSEWARMING_CHRONICLE || n % 10 == 0)
            Memorials.recordEvent(level, s, ChronicleEntry.KIND_HOUSEWARMING,
                    Component.translatable("chronicle.hearthholm.housewarming", hostNames), null, hostNames.getString(), "");
        if (s.tier().index() <= 1) s.addRenown(Balance.HOUSEWARMING_EARLY_RENOWN);
        level.sendParticles(ParticleTypes.HEART, p.gather.getX() + 0.5, p.gather.getY() + 1.5, p.gather.getZ() + 0.5, 8, 1.2, 0.5, 1.2, 0.02);
        SettlementService.manager(level).setDirty();
    }

    private static void cancel(Settlement s) {
        Party p = ACTIVE.remove(s.id);
        if (p == null) return;
        for (UUID u : p.hosts) if (Errands.busyWith(u, KIND)) Errands.cancel(u);
        for (UUID u : p.guests) if (Errands.busyWith(u, KIND)) Errands.cancel(u);
    }

    static Component names(Settlement s, List<UUID> ids) {
        MutableComponent out = Component.empty();
        int n = 0;
        for (UUID u : ids) {
            ResidentRecord r = s.resident(u);
            if (r == null) continue;
            if (n++ > 0) out.append(", ");
            out.append(r.profile.name());
        }
        return out;
    }
}
