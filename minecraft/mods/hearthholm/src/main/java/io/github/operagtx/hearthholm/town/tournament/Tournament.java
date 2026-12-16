package io.github.operagtx.hearthholm.town.tournament;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.infirmary.Infirmary;
import io.github.operagtx.hearthholm.town.kingdom.GreatRift;
import io.github.operagtx.hearthholm.town.kingdom.KingdomNews;
import io.github.operagtx.hearthholm.town.kingdom.KingdomSeason;
import io.github.operagtx.hearthholm.town.war.War;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * TRN1/TRN2: tournaments without losses. One arena per server (two corners set by an operator, a "tournament table" to
 * sign up at). A player announces a 1x1 / 2x2 / 3x3 match with a stake (marks frozen on the auction account and/or the
 * stack in hand) and picks fighters - military residents and healers of their town. A player of another town joins with
 * exactly the same stake; the fight starts after a countdown (fighters are moved to the arena 10 s before). A "deadly" hit
 * knocks a fighter out with 1 HP; nobody else can hurt them, durability is restored after the fight. The winner takes
 * both stakes; spectators bet marks before the start (a fee goes to the state treasury, the rest is shared by the winning
 * bets). After the fight everybody goes home.
 */
public final class Tournament extends SavedData {
    public static final int IDLE = 0, OPEN = 1, COUNTDOWN = 2, FIGHT = 3;
    public static final int A = 0, B = 1, DRAW = -1;
    /** Persistent-data keys on a fighter: the side (0/1, +1 so 0 means "no") and the knock-out mark. */
    public static final String SIDE = "hh_tourney", OUT = "hh_tourney_out";
    static final int TELEPORT_EARLY = 10 * 20;

    public static final Codec<Tournament> CODEC = RecordCodecBuilder.create(i -> i.group(
            CompoundTag.CODEC.fieldOf("data").forGetter(t -> t.save()),
            ItemStack.OPTIONAL_CODEC.listOf().fieldOf("stakes").forGetter(t -> List.of(t.sides[A].items, t.sides[B].items))
    ).apply(i, Tournament::new));
    private static final SavedDataType<Tournament> TYPE = new SavedDataType<>(Hearthholm.id("tournament"),
            () -> new Tournament(new CompoundTag(), List.of()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    /** One side of the current match. */
    public static final class Side {
        public UUID player, town;
        public String name = "", townName = "";
        public long marks;
        public ItemStack items = ItemStack.EMPTY;
        public final List<UUID> fighters = new ArrayList<>();
        public final Set<UUID> out = new HashSet<>();
        public boolean present() { return player != null; }
    }

    public record Bet(UUID player, String name, int side, long marks) {}

    public ResourceKey<Level> arenaDim;
    public BlockPos c1, c2;
    public GlobalPos table;
    public int phase = IDLE, format = 1;
    public long deadline;
    public boolean placed;
    public final Side[] sides = {new Side(), new Side()};
    public final List<Bet> bets = new ArrayList<>();
    /** Fighters' homes and equipment damage, kept until they are back (also across restarts). */
    private final CompoundTag homes;
    /** Settler UUIDs to send home when they load (they were unloaded when the fight ended). */
    private final CompoundTag strays;
    /** "townA|townB" -> day the pair last earned season points (one match a day counts). */
    private final CompoundTag pairs;
    public String last = "";

    private Tournament(CompoundTag d, List<ItemStack> stakes) {
        if (d.contains("dim")) arenaDim = ResourceKey.create(Registries.DIMENSION, Identifier.parse(d.getStringOr("dim", "minecraft:overworld")));
        if (d.contains("c1")) c1 = BlockPos.of(d.getLongOr("c1", 0));
        if (d.contains("c2")) c2 = BlockPos.of(d.getLongOr("c2", 0));
        if (d.contains("table")) table = GlobalPos.of(ResourceKey.create(Registries.DIMENSION,
                Identifier.parse(d.getStringOr("tableDim", "minecraft:overworld"))), BlockPos.of(d.getLongOr("table", 0)));
        phase = d.getIntOr("phase", IDLE);
        format = d.getIntOr("format", 1);
        deadline = d.getLongOr("deadline", 0);
        placed = d.getBooleanOr("placed", false);
        last = d.getStringOr("last", "");
        for (int s = 0; s < 2; s++) {
            CompoundTag t = d.getCompoundOrEmpty(s == A ? "a" : "b");
            Side side = sides[s];
            if (t.contains("player")) {
                side.player = UUID.fromString(t.getStringOr("player", ""));
                side.town = UUID.fromString(t.getStringOr("town", side.player.toString()));
                side.name = t.getStringOr("name", "?");
                side.townName = t.getStringOr("townName", "?");
                side.marks = t.getLongOr("marks", 0);
                for (var e : t.getListOrEmpty("fighters")) e.asString().ifPresent(u -> side.fighters.add(UUID.fromString(u)));
                for (var e : t.getListOrEmpty("out")) e.asString().ifPresent(u -> side.out.add(UUID.fromString(u)));
            }
            if (s < stakes.size()) side.items = stakes.get(s).copy();
        }
        for (var e : d.getListOrEmpty("bets")) e.asCompound().ifPresent(b -> bets.add(new Bet(UUID.fromString(b.getStringOr("p", "")),
                b.getStringOr("n", "?"), b.getIntOr("s", 0), b.getLongOr("m", 0))));
        homes = d.getCompoundOrEmpty("homes").copy();
        strays = d.getCompoundOrEmpty("strays").copy();
        pairs = d.getCompoundOrEmpty("pairs").copy();
    }

    private CompoundTag save() {
        CompoundTag d = new CompoundTag();
        if (arenaDim != null) d.putString("dim", arenaDim.identifier().toString());
        if (c1 != null) d.putLong("c1", c1.asLong());
        if (c2 != null) d.putLong("c2", c2.asLong());
        if (table != null) { d.putLong("table", table.pos().asLong()); d.putString("tableDim", table.dimension().identifier().toString()); }
        d.putInt("phase", phase);
        d.putInt("format", format);
        d.putLong("deadline", deadline);
        d.putBoolean("placed", placed);
        d.putString("last", last);
        for (int s = 0; s < 2; s++) {
            Side side = sides[s];
            CompoundTag t = new CompoundTag();
            if (side.present()) {
                t.putString("player", side.player.toString());
                t.putString("town", side.town.toString());
                t.putString("name", side.name);
                t.putString("townName", side.townName);
                t.putLong("marks", side.marks);
                ListTag f = new ListTag(), o = new ListTag();
                for (UUID u : side.fighters) f.add(net.minecraft.nbt.StringTag.valueOf(u.toString()));
                for (UUID u : side.out) o.add(net.minecraft.nbt.StringTag.valueOf(u.toString()));
                t.put("fighters", f);
                t.put("out", o);
            }
            d.put(s == A ? "a" : "b", t);
        }
        ListTag b = new ListTag();
        for (Bet bet : bets) {
            CompoundTag x = new CompoundTag();
            x.putString("p", bet.player.toString());
            x.putString("n", bet.name);
            x.putInt("s", bet.side);
            x.putLong("m", bet.marks);
            b.add(x);
        }
        d.put("bets", b);
        d.put("homes", homes.copy());
        d.put("strays", strays.copy());
        d.put("pairs", pairs.copy());
        return d;
    }

    public static Tournament get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static long now(MinecraftServer server) { return server.overworld().getGameTime(); }

    static Component text(String key, Object... args) {
        return Component.translatable("gui.hearthholm.tournament." + key, args);
    }

    // ---- arena ------------------------------------------------------------------------------------------------------

    public boolean arenaSet() { return arenaDim != null && c1 != null && c2 != null; }

    public @Nullable AABB box() {
        if (!arenaSet()) return null;
        return new AABB(Vec3.atLowerCornerOf(BlockPos.min(c1, c2)), Vec3.atLowerCornerOf(BlockPos.max(c1, c2)).add(1, 4, 1));
    }

    public boolean inArena(Level level, BlockPos pos) {
        AABB box = box();
        return box != null && level.dimension().equals(arenaDim) && box.inflate(0, 2, 0).contains(Vec3.atCenterOf(pos));
    }

    /** SPN2: the royal capital sets its arena directly; false while a tournament runs. */
    public boolean setArena(ResourceKey<Level> dim, BlockPos a, BlockPos b, @Nullable GlobalPos tablePos) {
        if (phase != IDLE) return false;
        arenaDim = dim;
        c1 = a.immutable();
        c2 = b.immutable();
        if (tablePos != null) table = tablePos;
        setDirty();
        return true;
    }

    public void corner(ServerPlayer p, int which) {
        if (phase != IDLE) { p.sendSystemMessage(text("err_busy").copy().withStyle(ChatFormatting.RED)); return; }
        if (arenaDim != null && !arenaDim.equals(p.level().dimension())) { c1 = null; c2 = null; }
        arenaDim = p.level().dimension();
        if (which == 1) c1 = p.blockPosition(); else c2 = p.blockPosition();
        setDirty();
        p.sendSystemMessage(text("corner", which, p.blockPosition().toShortString()).copy().withStyle(ChatFormatting.GOLD));
        if (arenaSet()) {
            int dx = Math.abs(c1.getX() - c2.getX()) + 1, dz = Math.abs(c1.getZ() - c2.getZ()) + 1;
            p.sendSystemMessage(text(dx >= 8 && dz >= 5 || dz >= 8 && dx >= 5 ? "arena_ok" : "arena_small", dx, dz)
                    .copy().withStyle(dx >= 8 && dz >= 5 || dz >= 8 && dx >= 5 ? ChatFormatting.GOLD : ChatFormatting.RED));
        }
    }

    /** Start spots of a side: across the short axis, two blocks in from its end of the long axis. */
    List<Vec3> spots(ServerLevel level, int side, int n) {
        BlockPos lo = BlockPos.min(c1, c2), hi = BlockPos.max(c1, c2);
        boolean alongX = hi.getX() - lo.getX() >= hi.getZ() - lo.getZ();
        List<Vec3> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int off = i * 2 - (n - 1);
            int x, z;
            if (alongX) { x = side == A ? lo.getX() + 2 : hi.getX() - 2; z = (lo.getZ() + hi.getZ()) / 2 + off; }
            else { z = side == A ? lo.getZ() + 2 : hi.getZ() - 2; x = (lo.getX() + hi.getX()) / 2 + off; }
            out.add(Vec3.atBottomCenterOf(floor(level, x, z, lo.getY(), hi.getY())));
        }
        return out;
    }

    private static BlockPos floor(ServerLevel level, int x, int z, int lo, int hi) {
        for (int y = lo - 1; y <= hi + 3; y++) {
            BlockPos p = new BlockPos(x, y, z);
            if (level.getBlockState(p.below()).isSolid() && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) return p;
        }
        return new BlockPos(x, lo, z);
    }

    float yaw(int side) {
        BlockPos lo = BlockPos.min(c1, c2), hi = BlockPos.max(c1, c2);
        boolean alongX = hi.getX() - lo.getX() >= hi.getZ() - lo.getZ();
        if (alongX) return side == A ? -90f : 90f;
        return side == A ? 0f : 180f;
    }

    private void force(MinecraftServer server, boolean on) {
        if (!arenaSet()) return;
        ServerLevel level = server.getLevel(arenaDim);
        if (level == null) return;
        BlockPos lo = BlockPos.min(c1, c2), hi = BlockPos.max(c1, c2);
        for (int cx = lo.getX() >> 4; cx <= hi.getX() >> 4; cx++)
            for (int cz = lo.getZ() >> 4; cz <= hi.getZ() >> 4; cz++) level.setChunkForced(cx, cz, on);
    }

    // ---- fighters ---------------------------------------------------------------------------------------------------

    public static boolean fighter(LivingEntity e) { return e.getPersistentData().getIntOr(SIDE, 0) > 0; }
    public static int side(LivingEntity e) { return e.getPersistentData().getIntOr(SIDE, 0) - 1; }
    public static boolean out(LivingEntity e) { return e.getPersistentData().getBooleanOr(OUT, false); }
    /** In the fight and still standing. */
    public static boolean active(LivingEntity e) { return fighter(e) && !out(e); }
    /** Two standing fighters of opposite teams in a running fight. */
    public static boolean opponents(LivingEntity a, LivingEntity b) {
        return active(a) && active(b) && side(a) != side(b) && a.level() instanceof ServerLevel sl && get(sl.getServer()).phase == FIGHT;
    }

    public static boolean eligible(SettlerEntity e) {
        return e.isAlive() && !e.isChild() && !e.inParty() && !e.isLeaving() && e.hasArrived() && !Infirmary.wounded(e) && !fighter(e)
                && (e.isCombatant() || e.professionId().equals(Professions.HEALER.id()));
    }

    /** Loaded, eligible residents of the town, best level first. */
    public static List<SettlerEntity> candidates(MinecraftServer server, Settlement town) {
        List<SettlerEntity> out = new ArrayList<>();
        ServerLevel level = server.getLevel(town.dimension);
        if (level == null) return out;
        for (ResidentRecord r : town.residents) {
            if (r.isAway() || War.inCampaign(server, r.uuid)) continue;
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && eligible(e)) out.add(e);
        }
        out.sort(Comparator.comparingInt((SettlerEntity e) -> -e.level(e.professionId())).thenComparing(e -> e.getUUID()));
        return out;
    }

    /** The picked fighters first (if eligible), then the best others, {@code n} in all - or null if the town has too few. */
    static @Nullable List<UUID> pick(MinecraftServer server, Settlement town, int n, List<UUID> picks) {
        List<SettlerEntity> all = candidates(server, town);
        List<UUID> out = new ArrayList<>();
        for (UUID u : picks) if (out.size() < n && all.stream().anyMatch(e -> e.getUUID().equals(u)) && !out.contains(u)) out.add(u);
        for (SettlerEntity e : all) if (out.size() < n && !out.contains(e.getUUID())) out.add(e.getUUID());
        return out.size() == n ? out : null;
    }

    static @Nullable SettlerEntity find(MinecraftServer server, UUID id) {
        for (ServerLevel l : server.getAllLevels()) if (l.getEntity(id) instanceof SettlerEntity e) return e;
        return null;
    }

    // ---- sign up ----------------------------------------------------------------------------------------------------

    private boolean nearTable(ServerPlayer p) {
        return table != null && table.dimension().equals(p.level().dimension())
                && p.distanceToSqr(Vec3.atCenterOf(table.pos())) <= 64 && p.level().getBlockState(table.pos()).is(ModBlocks.TOURNAMENT_TABLE);
    }

    /** Announces a match; null = done, otherwise the reason (a lang key suffix). The stake items are the stack in the main hand. */
    public static @Nullable String announce(ServerPlayer p, int n, long marks, boolean withItems, List<UUID> picks) {
        var server = p.level().getServer();
        var t = get(server);
        if (!t.arenaSet()) return "err_arena";
        if (t.phase != IDLE || io.github.operagtx.hearthholm.world.capital.Capital.building()) return "err_busy";
        if (GreatRift.active(server)) return "err_rift";
        if (n < 1 || n > 3) return "err_format";
        if (marks < 0 || marks > 1_000_000) return "err_marks";
        Settlement town = KingdomSeason.home(server, p.getUUID());
        if (town == null) return "err_town";
        ItemStack hand = p.getMainHandItem();
        if (withItems && hand.isEmpty()) return "err_items";
        if (marks == 0 && !withItems) return "err_stake";
        List<UUID> team = pick(server, town, n, picks);
        if (team == null) return "err_fighters";
        if (marks > 0 && !AuctionState.get(server).hold(p.getUUID(), marks)) return "err_money";
        Side a = t.sides[A];
        a.player = p.getUUID(); a.name = p.getGameProfile().name(); a.town = town.id; a.townName = town.displayName().getString();
        a.marks = marks;
        a.items = withItems ? hand.split(hand.getCount()) : ItemStack.EMPTY;
        a.fighters.clear(); a.fighters.addAll(team); a.out.clear();
        t.format = n;
        t.phase = OPEN;
        t.deadline = now(server) + ServerConfig.tournamentWait * 20L;
        t.setDirty();
        KingdomNews.announce(server, "tournament_open", a.townName, n, n, stake(a));
        return null;
    }

    static Component stake(Side s) {
        if (s.items.isEmpty()) return text("stake_marks", s.marks);
        if (s.marks == 0) return text("stake_items", s.items.getCount(), s.items.getHoverName());
        return text("stake_both", s.marks, s.items.getCount(), s.items.getHoverName());
    }

    /** The challenger puts up exactly the same stake (marks and the same stack in hand). */
    public static @Nullable String join(ServerPlayer p, List<UUID> picks) {
        var server = p.level().getServer();
        var t = get(server);
        if (t.phase != OPEN) return "err_no_match";
        Settlement town = KingdomSeason.home(server, p.getUUID());
        if (town == null) return "err_town";
        Side a = t.sides[A];
        if (town.id.equals(a.town) || p.getUUID().equals(a.player)) return "err_own";
        ItemStack hand = p.getMainHandItem();
        if (!a.items.isEmpty() && (!ItemStack.isSameItemSameComponents(hand, a.items) || hand.getCount() < a.items.getCount())) return "err_same";
        List<UUID> team = pick(server, town, t.format, picks);
        if (team == null) return "err_fighters";
        if (a.marks > 0 && !AuctionState.get(server).hold(p.getUUID(), a.marks)) return "err_money";
        Side b = t.sides[B];
        b.player = p.getUUID(); b.name = p.getGameProfile().name(); b.town = town.id; b.townName = town.displayName().getString();
        b.marks = a.marks;
        b.items = a.items.isEmpty() ? ItemStack.EMPTY : hand.split(a.items.getCount());
        b.fighters.clear(); b.fighters.addAll(team); b.out.clear();
        t.phase = COUNTDOWN;
        t.placed = false;
        t.deadline = now(server) + ServerConfig.tournamentCountdown * 20L;
        t.setDirty();
        KingdomNews.announce(server, "tournament_set", a.townName, b.townName, t.format, t.format, ServerConfig.tournamentCountdown / 60,
                ServerConfig.tournamentCountdown % 60);
        return null;
    }

    /** The announcer (or an operator) takes back an open match nobody joined. */
    public static @Nullable String withdraw(ServerPlayer p) {
        var server = p.level().getServer();
        var t = get(server);
        if (t.phase != OPEN) return "err_no_match";
        if (!p.getUUID().equals(t.sides[A].player) && !Commands.LEVEL_GAMEMASTERS.check(p.permissions())) return "err_not_yours";
        t.refund(server);
        t.reset("");
        return null;
    }

    /** TRN2: a spectator's bet in marks (frozen on the auction account) on a side, before the fight starts. */
    public static @Nullable String bet(ServerPlayer p, int side, long marks) {
        var server = p.level().getServer();
        var t = get(server);
        if (t.phase != COUNTDOWN || t.placed && now(server) >= t.deadline) return "err_bets_closed";
        if (side != A && side != B) return "err_side";
        if (marks < 1 || marks > 1_000_000) return "err_marks";
        if (!AuctionState.get(server).hold(p.getUUID(), marks)) return "err_money";
        t.bets.add(new Bet(p.getUUID(), p.getGameProfile().name(), side, marks));
        t.setDirty();
        return null;
    }

    public long pool(int side) { return bets.stream().filter(b -> b.side == side).mapToLong(Bet::marks).sum(); }
    public long betOf(UUID player, int side) {
        return bets.stream().filter(b -> b.side == side && b.player.equals(player)).mapToLong(Bet::marks).sum();
    }

    // ---- the match --------------------------------------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        var t = get(server);
        long now = now(server);
        switch (t.phase) {
            case OPEN -> {
                if (now >= t.deadline) {
                    String town = t.sides[A].townName;
                    t.refund(server);
                    t.reset("");
                    KingdomNews.add(server, "tournament_expired", town);
                }
            }
            case COUNTDOWN -> {
                if (!t.placed && now >= t.deadline - TELEPORT_EARLY) t.place(server);
                if (now >= t.deadline) t.begin(server);
                else if (t.placed) t.hold(server);
            }
            case FIGHT -> t.fight(server, now);
            default -> {}
        }
    }

    /** Moves both teams to their ends of the arena; remembers homes and equipment wear. */
    private void place(MinecraftServer server) {
        ServerLevel arena = server.getLevel(arenaDim);
        if (arena == null || !arenaSet()) { refund(server); reset(""); return; }
        force(server, true);
        for (int s = 0; s < 2; s++) {
            List<Vec3> spots = spots(arena, s, sides[s].fighters.size());
            for (int i = 0; i < sides[s].fighters.size(); i++) {
                UUID id = sides[s].fighters.get(i);
                SettlerEntity e = find(server, id);
                if (e == null || !e.isAlive()) { sides[s].out.add(id); continue; }
                CompoundTag h = new CompoundTag();
                h.putString("dim", e.level().dimension().identifier().toString());
                h.putLong("pos", e.blockPosition().asLong());
                CompoundTag wear = new CompoundTag();
                for (EquipmentSlot slot : EquipmentSlot.values()) {
                    ItemStack st = e.getItemBySlot(slot);
                    if (st.isDamageableItem()) wear.putInt(slot.getName(), st.getDamageValue());
                }
                h.put("wear", wear);
                homes.put(id.toString(), h);
                e.stopRiding();
                if (e.isSleeping()) e.stopSleeping();
                e.getPersistentData().putInt(SIDE, s + 1);
                e.getPersistentData().remove(OUT);
                e.setTarget(null);
                e.getNavigation().stop();
                Vec3 v = spots.get(i);
                e.teleportTo(arena, v.x, v.y, v.z, Set.of(), yaw(s), 0f, false);
            }
        }
        placed = true;
        setDirty();
    }

    /** Before the start the teams stand still at their spots. */
    private void hold(MinecraftServer server) {
        for (Side s : sides) for (UUID id : s.fighters) {
            SettlerEntity e = find(server, id);
            if (e != null) { e.getNavigation().stop(); e.setTarget(null); }
        }
    }

    private void begin(MinecraftServer server) {
        if (!placed) place(server);
        if (phase != COUNTDOWN) return;
        phase = FIGHT;
        deadline = now(server) + ServerConfig.tournamentFight * 20L;
        setDirty();
        server.getPlayerList().broadcastSystemMessage(text("begin", sides[A].townName, sides[B].townName).copy().withStyle(ChatFormatting.GOLD), false);
    }

    int standing(MinecraftServer server, int s) {
        int n = 0;
        for (UUID id : sides[s].fighters) {
            if (sides[s].out.contains(id)) continue;
            SettlerEntity e = find(server, id);
            if (e != null && e.isAlive() && active(e)) n++; else sides[s].out.add(id);
        }
        return n;
    }

    float health(MinecraftServer server, int s) {
        float sum = 0;
        for (UUID id : sides[s].fighters) {
            if (sides[s].out.contains(id)) continue;
            SettlerEntity e = find(server, id);
            if (e != null) sum += e.getHealth() / e.getMaxHealth();
        }
        return sum;
    }

    private void fight(MinecraftServer server, long now) {
        int a = standing(server, A), b = standing(server, B);
        if (a == 0 || b == 0) { finish(server, a == 0 && b == 0 ? DRAW : a == 0 ? B : A, false); return; }
        if (now < deadline) { keepInside(server); return; }
        if (a != b) { finish(server, a > b ? A : B, true); return; }
        float ha = health(server, A), hb = health(server, B);
        finish(server, Math.abs(ha - hb) < 1e-3f ? DRAW : ha > hb ? A : B, true);
    }

    /** A fighter who wandered out of the arena (knock-back, chasing) is put back at its side's spot. */
    private void keepInside(MinecraftServer server) {
        ServerLevel arena = server.getLevel(arenaDim);
        AABB box = box();
        if (arena == null || box == null) return;
        for (int s = 0; s < 2; s++) for (UUID id : sides[s].fighters) {
            SettlerEntity e = find(server, id);
            if (e == null || e.level() != arena || box.inflate(1, 3, 1).contains(e.position())) continue;
            Vec3 v = spots(arena, s, 1).getFirst();
            e.teleportTo(arena, v.x, v.y, v.z, Set.of(), yaw(s), 0f, false);
        }
    }

    /** A "deadly" blow in the fight: the fighter is out with 1 HP and steps back to its side. */
    static void knockOut(SettlerEntity e) {
        var server = e.level().getServer();
        var t = get(server);
        e.setHealth(1f);
        e.getPersistentData().putBoolean(OUT, true);
        e.setTarget(null);
        e.getNavigation().stop();
        int s = side(e);
        if (s >= 0) t.sides[s].out.add(e.getUUID());
        t.setDirty();
        if (e.level() instanceof ServerLevel arena && t.arenaSet()) {
            Vec3 v = t.spots(arena, s, 1).getFirst();
            e.teleportTo(arena, v.x, v.y, v.z, Set.of(), t.yaw(s), 0f, false);
            arena.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, e.getX(), e.getY() + 1, e.getZ(), 8, .3, .5, .3, .01);
        }
        server.getPlayerList().broadcastSystemMessage(text("knocked", e.getName(), s == A ? t.sides[A].townName : t.sides[B].townName), false);
    }

    /** Ends the match: everybody home and healed, wear undone, stakes and bets paid, rewards and news. */
    void finish(MinecraftServer server, int winner, boolean byTime) {
        List<UUID> all = new ArrayList<>();
        for (Side s : sides) all.addAll(s.fighters);
        for (UUID id : all) sendHome(server, id, find(server, id));
        force(server, false);
        Side a = sides[A], b = sides[B];
        var auction = AuctionState.get(server);
        if (winner == DRAW) {
            for (Side s : sides) { if (s.marks > 0) auction.unhold(s.player, s.marks); if (!s.items.isEmpty()) auction.deliver(s.player, s.items); }
            KingdomNews.announce(server, "tournament_draw", a.townName, b.townName);
        } else {
            Side w = sides[winner], l = sides[1 - winner];
            if (w.marks > 0) auction.unhold(w.player, w.marks);
            if (l.marks > 0) auction.payHeld(l.player, w.player, l.marks);
            if (!w.items.isEmpty()) auction.deliver(w.player, w.items);
            if (!l.items.isEmpty()) auction.deliver(w.player, l.items);
            reward(server, w, l);
            KingdomNews.announce(server, byTime ? "tournament_win_time" : "tournament_win", w.townName, l.townName, format, format);
        }
        settleBets(server, winner);
        reset(winner == DRAW ? text("last_draw", a.townName, b.townName).getString()
                : text("last_win", sides[winner].townName, sides[1 - winner].townName).getString());
    }

    private void reward(MinecraftServer server, Side w, Side l) {
        Settlement town = SettlementManager.get(server).byId(w.town);
        if (town != null) town.addRenown(ServerConfig.tournamentRenown);
        for (UUID id : w.fighters) {
            SettlerEntity e = find(server, id);
            if (e != null) e.grantExpeditionXp(ServerConfig.tournamentXp);   // full XP, not the action share
        }
        String key = w.town.compareTo(l.town) < 0 ? w.town + "|" + l.town : l.town + "|" + w.town;
        long day = KingdomNews.day(server);
        if (town != null && pairs.getLongOr(key, -1) != day) {
            pairs.putLong(key, day);
            KingdomSeason.get(server).add(server, town, "events", ServerConfig.tournamentPoints);
        }
    }

    /** TRN2: the fee of the losing bets goes to the state treasury, the rest is shared by the winning bets in proportion. */
    void settleBets(MinecraftServer server, int winner) {
        var auction = AuctionState.get(server);
        long win = winner == DRAW ? 0 : pool(winner);
        if (winner == DRAW || win == 0) {
            for (Bet b : bets) auction.unhold(b.player, b.marks);
            if (!bets.isEmpty()) server.getPlayerList().broadcastSystemMessage(text("bets_refund"), false);
            bets.clear();
            return;
        }
        long lose = pool(1 - winner);
        long pot = lose - lose * ServerConfig.tournamentFee / 100;
        List<Bet> winners = bets.stream().filter(b -> b.side == winner).toList();
        List<long[]> losers = new ArrayList<>();   // index into bets, remaining
        List<Bet> loserBets = bets.stream().filter(b -> b.side != winner).toList();
        for (int i = 0; i < loserBets.size(); i++) losers.add(new long[]{i, loserBets.get(i).marks});
        int li = 0;
        for (Bet w : winners) {
            auction.unhold(w.player, w.marks);
            long share = pot * w.marks / win;
            long paid = 0;
            while (share > 0 && li < losers.size()) {
                long[] cur = losers.get(li);
                long x = Math.min(share, cur[1]);
                if (x > 0) auction.payHeld(loserBets.get((int) cur[0]).player, w.player, x);
                cur[1] -= x; share -= x; paid += x;
                if (cur[1] == 0) li++;
            }
            ServerPlayer online = server.getPlayerList().getPlayer(w.player);
            if (online != null) online.sendSystemMessage(text("bet_won", w.marks + paid).copy().withStyle(ChatFormatting.GOLD));
        }
        for (int i = 0; i < losers.size(); i++) {   // the fee and the rounding remainder go to the treasury
            long rest = losers.get(i)[1];
            if (rest <= 0) continue;
            UUID who = loserBets.get(i).player;
            auction.unhold(who, rest);
            StateTreasury.collect(server, who, rest, "tournament_fee");
        }
        bets.clear();
    }

    private void sendHome(MinecraftServer server, UUID id, @Nullable SettlerEntity e) {
        CompoundTag h = homes.getCompoundOrEmpty(id.toString());
        if (e == null) {   // not loaded: send home as soon as it loads
            if (!h.isEmpty()) strays.put(id.toString(), h.copy());
            homes.remove(id.toString());
            return;
        }
        CompoundTag wear = h.getCompoundOrEmpty("wear");
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack st = e.getItemBySlot(slot);
            if (st.isDamageableItem() && wear.contains(slot.getName())) st.set(DataComponents.DAMAGE, wear.getIntOr(slot.getName(), 0));
        }
        e.getPersistentData().remove(SIDE);
        e.getPersistentData().remove(OUT);
        e.setTarget(null);
        e.setHealth(e.getMaxHealth());
        if (!h.isEmpty()) {
            ServerLevel home = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(h.getStringOr("dim", "minecraft:overworld"))));
            BlockPos pos = BlockPos.of(h.getLongOr("pos", 0));
            if (home != null) e.teleportTo(home, pos.getX() + .5, pos.getY(), pos.getZ() + .5, Set.of(), e.getYRot(), 0f, false);
        }
        homes.remove(id.toString());
        setDirty();
    }

    /** Where a placed fighter goes back after the match (null when not on the arena). */
    public @Nullable BlockPos homeOf(UUID id) {
        CompoundTag h = homes.getCompoundOrEmpty(id.toString());
        return h.isEmpty() ? null : BlockPos.of(h.getLongOr("pos", 0));
    }

    /** Gives back both stakes and all bets (cancelled or unanswered match). */
    void refund(MinecraftServer server) {
        var auction = AuctionState.get(server);
        for (Side s : sides) if (s.present()) {
            if (s.marks > 0) auction.unhold(s.player, s.marks);
            if (!s.items.isEmpty()) auction.deliver(s.player, s.items);
        }
        for (Bet b : bets) auction.unhold(b.player, b.marks);
        bets.clear();
    }

    private void reset(String result) {
        for (int s = 0; s < 2; s++) sides[s] = new Side();
        phase = IDLE;
        placed = false;
        deadline = 0;
        last = result;
        setDirty();
    }

    /** Operator: stop whatever is going on, everybody home, everything refunded. */
    public static void cancel(MinecraftServer server) {
        var t = get(server);
        for (Side s : t.sides) for (UUID id : s.fighters) t.sendHome(server, id, find(server, id));
        t.force(server, false);
        t.refund(server);
        t.reset("");
    }

    // ---- events -----------------------------------------------------------------------------------------------------

    /** Damage: before the fight and to a knocked-out fighter nothing; in the fight only from the other team. */
    static boolean allowDamage(LivingEntity victim, DamageSource src, float amount) {
        if (!(victim instanceof SettlerEntity e) || !fighter(e)) {
            // fighters hit nobody but the other team
            return !(src.getEntity() instanceof SettlerEntity a && fighter(a) && victim instanceof Player);
        }
        var t = get(e.level().getServer());
        if (t.phase != FIGHT || out(e)) return false;
        return src.getEntity() instanceof SettlerEntity a && opponents(a, e);
    }

    static boolean allowDeath(LivingEntity victim, DamageSource src, float amount) {
        if (!(victim instanceof SettlerEntity e) || !fighter(e)) return true;
        knockOut(e);
        return false;
    }

    public static void init() {
        HhEvents.ALLOW_DAMAGE.register(Tournament::allowDamage);
        HhEvents.ALLOW_DEATH.register(Tournament::allowDeath);
        HhEvents.SERVER_TICK_END.register(s -> { if (s.getTickCount() % 10 == 0) tick(s); });
        HhEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!(entity instanceof SettlerEntity e) || !(level instanceof ServerLevel sl)) return;
            var t = get(sl.getServer());
            String k = e.getUUID().toString();
            if (t.strays.contains(k)) {
                t.homes.put(k, t.strays.getCompoundOrEmpty(k).copy());
                t.strays.remove(k);
                sl.getServer().execute(() -> t.sendHome(sl.getServer(), e.getUUID(), e));
            } else if (fighter(e) && t.phase == IDLE) {
                e.getPersistentData().remove(SIDE);
                e.getPersistentData().remove(OUT);
            }
        });
        HhEvents.BREAK_BEFORE.register((level, player, pos, state, be) -> mayBuild(level, player, pos));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent ev) -> {
            if (ev.getEntity() instanceof Player p && ev.getLevel() instanceof Level l && !mayBuild(l, p, ev.getPos())) ev.setCanceled(true);
        });
        TournamentCommands.register();
    }

    /** Nobody but operators (and creative players) builds or breaks inside the arena. */
    static boolean mayBuild(Level level, Player p, BlockPos pos) {
        if (!(level instanceof ServerLevel sl) || p.isCreative() || p instanceof net.neoforged.neoforge.common.util.FakePlayer) return true;
        if (p instanceof ServerPlayer sp && Commands.LEVEL_GAMEMASTERS.check(sp.permissions())) return true;
        if (!get(sl.getServer()).inArena(level, pos)) return true;
        if (p instanceof ServerPlayer sp) sp.sendSystemMessage(text("no_build").copy().withStyle(ChatFormatting.RED), true);
        return false;
    }

    public boolean placeTable(GlobalPos pos) {
        if (table != null && !table.equals(pos)) return false;
        table = pos;
        setDirty();
        return true;
    }

    public void removeTable(GlobalPos pos) { if (pos.equals(table)) { table = null; setDirty(); } }

    public boolean nearTablePublic(ServerPlayer p) { return nearTable(p); }
}
