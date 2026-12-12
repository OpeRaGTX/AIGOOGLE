package io.github.operagtx.hearthholm.town.war;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave WAR1: everything the player raids remember - honor and marks of every town, the relation of every pair of
 * towns (or a town and an NPC village), truces after a paid tribute, the campaigns on the way, the villages' grudges.
 * Stored as one compound tag (the shape grows with WAR2/WAR3 without codec churn).
 */
public final class WarState extends SavedData {
    public static final Codec<WarState> CODEC = CompoundTag.CODEC.xmap(WarState::load, WarState::save);
    private static final SavedDataType<WarState> TYPE = new SavedDataType<>(
            Hearthholm.id("war"), WarState::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    /** Honor, marks and the raid record of one town. */
    public static final class Town {
        public int honor = War.HONOR_START;
        public long traitorUntil = -1, shieldUntil = -1;
        public int raidsWon, raidsLost, defencesWon, defencesLost;
    }

    public record Truce(UUID attacker, UUID defender, long untilDay) {}

    public final Map<UUID, Town> towns = new HashMap<>();
    /** Pair key {@link #pairKey} -> relation -100..100. */
    public final Map<String, Integer> relations = new HashMap<>();
    public final List<Truce> truces = new ArrayList<>();
    public final List<Campaign> campaigns = new ArrayList<>();
    /** Village id + "|" + town id -> the last day the village refuses to trade with that town. */
    public final Map<String, Long> grudges = new HashMap<>();
    /** Village id -> the day its stores were looted (they refill over a week). */
    public final Map<UUID, Long> villageLooted = new HashMap<>();
    /** WAR3: blocks broken in an assault, per town id: a list of {pos, state} the builders put back. */
    public CompoundTag repairs = new CompoundTag();

    /** The last day the daily upkeep ran. */
    public long lastDay = -1;

    public WarState() {}

    public static WarState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public Town town(UUID id) {
        return towns.computeIfAbsent(id, k -> { setDirty(); return new Town(); });
    }

    public static String pairKey(UUID x, UUID y) {
        return x.compareTo(y) <= 0 ? x + "|" + y : y + "|" + x;
    }

    public @Nullable Campaign campaign(UUID id) {
        for (Campaign c : campaigns) if (c.id.equals(id)) return c;
        return null;
    }

    // ---- storage ---------------------------------------------------------------------------------------------

    private static WarState load(CompoundTag t) {
        WarState s = new WarState();
        s.lastDay = t.getLongOr("last_day", -1);
        for (Tag e : t.getListOrEmpty("towns")) {
            if (!(e instanceof CompoundTag c)) continue;
            UUID id = uuid(c.getStringOr("id", ""));
            if (id == null) continue;
            Town w = new Town();
            w.honor = c.getIntOr("honor", War.HONOR_START);
            w.traitorUntil = c.getLongOr("traitor", -1);
            w.shieldUntil = c.getLongOr("shield", -1);
            w.raidsWon = c.getIntOr("rw", 0);
            w.raidsLost = c.getIntOr("rl", 0);
            w.defencesWon = c.getIntOr("dw", 0);
            w.defencesLost = c.getIntOr("dl", 0);
            s.towns.put(id, w);
        }
        CompoundTag rel = t.getCompoundOrEmpty("relations");
        for (String k : rel.keySet()) s.relations.put(k, rel.getIntOr(k, 0));
        for (Tag e : t.getListOrEmpty("truces")) {
            if (!(e instanceof CompoundTag c)) continue;
            UUID a = uuid(c.getStringOr("a", "")), d = uuid(c.getStringOr("d", ""));
            if (a != null && d != null) s.truces.add(new Truce(a, d, c.getLongOr("until", 0)));
        }
        for (Tag e : t.getListOrEmpty("campaigns")) {
            if (e instanceof CompoundTag c) {
                Campaign cp = Campaign.load(c);
                if (cp != null) s.campaigns.add(cp);
            }
        }
        s.repairs = t.getCompoundOrEmpty("repairs").copy();
        CompoundTag gr = t.getCompoundOrEmpty("grudges");
        for (String k : gr.keySet()) s.grudges.put(k, gr.getLongOr(k, 0));
        CompoundTag vl = t.getCompoundOrEmpty("looted");
        for (String k : vl.keySet()) { UUID id = uuid(k); if (id != null) s.villageLooted.put(id, vl.getLongOr(k, 0)); }
        return s;
    }

    private CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putLong("last_day", lastDay);
        ListTag tl = new ListTag();
        towns.forEach((id, w) -> {
            CompoundTag c = new CompoundTag();
            c.putString("id", id.toString());
            c.putInt("honor", w.honor);
            c.putLong("traitor", w.traitorUntil);
            c.putLong("shield", w.shieldUntil);
            c.putInt("rw", w.raidsWon);
            c.putInt("rl", w.raidsLost);
            c.putInt("dw", w.defencesWon);
            c.putInt("dl", w.defencesLost);
            tl.add(c);
        });
        t.put("towns", tl);
        CompoundTag rel = new CompoundTag();
        relations.forEach(rel::putInt);
        t.put("relations", rel);
        ListTag tr = new ListTag();
        for (Truce x : truces) {
            CompoundTag c = new CompoundTag();
            c.putString("a", x.attacker().toString());
            c.putString("d", x.defender().toString());
            c.putLong("until", x.untilDay());
            tr.add(c);
        }
        t.put("truces", tr);
        ListTag cl = new ListTag();
        for (Campaign c : campaigns) cl.add(c.save());
        t.put("campaigns", cl);
        CompoundTag gr = new CompoundTag();
        grudges.forEach(gr::putLong);
        t.put("grudges", gr);
        t.put("repairs", repairs.copy());
        CompoundTag vl = new CompoundTag();
        villageLooted.forEach((k, v) -> vl.putLong(k.toString(), v));
        t.put("looted", vl);
        return t;
    }

    public static @Nullable UUID uuid(String s) {
        try { return s.isEmpty() ? null : UUID.fromString(s); } catch (IllegalArgumentException e) { return null; }
    }

    /** One raid from dispatch to its end. {@code extra} holds the march/assault state of WAR2/WAR3. */
    public static final class Campaign {
        public static final int MARCHING = 0, ASSAULT = 1, RETURNING = 2, DONE = 3;
        /** How a campaign ended (DONE): success, beaten, tribute paid, recalled. */
        public static final int OUT_NONE = 0, OUT_WON = 1, OUT_LOST = 2, OUT_PAID = 3, OUT_RECALLED = 4;

        public final UUID id;
        public final UUID attacker, owner, target;
        public final boolean village;
        public final List<UUID> soldiers = new ArrayList<>();
        public final boolean cart;
        public final int tribute, truceDays;
        public int state = MARCHING, outcome = OUT_NONE;
        public final long dispatchTick;
        public long etaTick;
        public final BlockPos origin, targetPos;
        public final String attackerName, targetName;
        public CompoundTag extra = new CompoundTag();

        public Campaign(UUID id, UUID attacker, UUID owner, UUID target, boolean village, List<UUID> soldiers, boolean cart,
                        int tribute, int truceDays, long dispatchTick, long etaTick, BlockPos origin, BlockPos targetPos,
                        String attackerName, String targetName) {
            this.id = id;
            this.attacker = attacker;
            this.owner = owner;
            this.target = target;
            this.village = village;
            this.soldiers.addAll(soldiers);
            this.cart = cart;
            this.tribute = tribute;
            this.truceDays = truceDays;
            this.dispatchTick = dispatchTick;
            this.etaTick = etaTick;
            this.origin = origin.immutable();
            this.targetPos = targetPos.immutable();
            this.attackerName = attackerName;
            this.targetName = targetName;
        }

        public boolean active() { return state != DONE; }

        CompoundTag save() {
            CompoundTag c = new CompoundTag();
            c.putString("id", id.toString());
            c.putString("att", attacker.toString());
            c.putString("own", owner.toString());
            c.putString("tgt", target.toString());
            c.putBoolean("vil", village);
            ListTag sl = new ListTag();
            for (UUID u : soldiers) { CompoundTag x = new CompoundTag(); x.putString("u", u.toString()); sl.add(x); }
            c.put("sol", sl);
            c.putBoolean("cart", cart);
            c.putInt("trib", tribute);
            c.putInt("truce", truceDays);
            c.putInt("state", state);
            c.putInt("out", outcome);
            c.putLong("t0", dispatchTick);
            c.putLong("eta", etaTick);
            c.putLong("o", origin.asLong());
            c.putLong("tp", targetPos.asLong());
            c.putString("an", attackerName);
            c.putString("tn", targetName);
            c.put("extra", extra);
            return c;
        }

        static @Nullable Campaign load(CompoundTag c) {
            UUID id = uuid(c.getStringOr("id", "")), att = uuid(c.getStringOr("att", "")),
                    own = uuid(c.getStringOr("own", "")), tgt = uuid(c.getStringOr("tgt", ""));
            if (id == null || att == null || own == null || tgt == null) return null;
            List<UUID> sol = new ArrayList<>();
            for (Tag e : c.getListOrEmpty("sol")) if (e instanceof CompoundTag x) { UUID u = uuid(x.getStringOr("u", "")); if (u != null) sol.add(u); }
            Campaign cp = new Campaign(id, att, own, tgt, c.getBooleanOr("vil", false), sol, c.getBooleanOr("cart", false),
                    c.getIntOr("trib", 0), c.getIntOr("truce", 15), c.getLongOr("t0", 0), c.getLongOr("eta", 0),
                    BlockPos.of(c.getLongOr("o", 0)), BlockPos.of(c.getLongOr("tp", 0)), c.getStringOr("an", ""), c.getStringOr("tn", ""));
            cp.state = c.getIntOr("state", MARCHING);
            cp.outcome = c.getIntOr("out", OUT_NONE);
            cp.extra = c.getCompoundOrEmpty("extra").copy();
            return cp;
        }
    }
}
