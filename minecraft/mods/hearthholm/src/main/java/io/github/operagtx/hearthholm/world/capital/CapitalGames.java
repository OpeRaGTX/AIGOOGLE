package io.github.operagtx.hearthholm.world.capital;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.town.kingdom.KingdomSeason;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * SPN4: what there is to do in the royal capital besides trading and talking.
 * <ul>
 *   <li>Hall of fame: armour stands with the heads of the founders whose towns lead this season and of past podiums.</li>
 *   <li>Archery: the lectern on the range starts 40 seconds of shooting at the targets; far targets score more.</li>
 *   <li>Horse race: ride through the start gate, the three race gates and back; the stable has saddled horses.</li>
 *   <li>Signposts (here and in any town): the roads to every player town with distance and direction.</li>
 * </ul>
 * Records live in {@link CapitalState#games}.
 */
public final class CapitalGames {
    private static final String FAME = "hh_capital_fame", HORSE = "hh_capital_horse";
    private static final int ARCHERY_TICKS = 40 * 20, RACE_LIMIT = 4 * 60 * 20;
    private static @Nullable JsonObject marks;
    private static final Map<UUID, Archery> ARCHERS = new HashMap<>();
    private static final Map<UUID, Race> RACERS = new HashMap<>();
    private static final Map<UUID, Long> RACE_COOLDOWN = new HashMap<>();
    private static String hallShown = "";

    private record Archery(long end, int[] score) {}
    private record Race(long start, int[] next) {}

    private CapitalGames() {}

    public static void init() {
        HhEvents.USE_BLOCK.register(CapitalGames::onUse);
        HhEvents.SERVER_TICK_END.register(CapitalGames::tick);
        NeoForge.EVENT_BUS.addListener(CapitalGames::onImpact);
    }

    static Component text(String key, Object... args) { return Capital.text(key, args); }

    private static @Nullable JsonObject marks() {
        if (marks == null) {
            try {
                marks = CapitalData.loadMarks();
            } catch (IOException e) {
                marks = new JsonObject();
            }
        }
        return marks;
    }

    private static @Nullable BlockPos mark(MinecraftServer s, JsonElement e) {
        CapitalState st = CapitalState.get(s);
        if (st.origin == null || !st.built || e == null) return null;
        JsonArray a = e.getAsJsonArray();
        return st.origin.offset(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    private static String time(long ticks) {
        long ms = ticks * 50;
        return String.format("%d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10);
    }

    // ------------------------------------------------------------------ right clicks
    private static InteractionResult onUse(Player player, Level level, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (!(player instanceof ServerPlayer p) || !(level instanceof ServerLevel sl) || hand != net.minecraft.world.InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        BlockPos pos = hit.getBlockPos();
        var state = level.getBlockState(pos);
        if (state.is(ModBlocks.SIGNPOST)) {
            signpost(p, pos);
            return InteractionResult.SUCCESS;
        }
        JsonObject m = marks();
        if (m == null || !m.has("archery")) return InteractionResult.PASS;
        BlockPos lectern = mark(sl.getServer(), m.getAsJsonObject("archery").get("lectern"));
        if (lectern != null && pos.equals(lectern) && state.is(Blocks.LECTERN)) {
            startArchery(p);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    // ------------------------------------------------------------------ signposts
    private static final String[] DIRS = {"s", "sw", "w", "nw", "n", "ne", "e", "se"};

    public static void signpost(ServerPlayer p, BlockPos at) {
        List<Settlement> towns = new ArrayList<>();
        for (Settlement t : SettlementManager.get(p.level().getServer()).all())
            if (t.dimension.equals(p.level().dimension()) && t.center != null) towns.add(t);
        if (towns.isEmpty()) {
            p.sendSystemMessage(text("sign_none").copy().withStyle(ChatFormatting.GRAY));
            return;
        }
        towns.sort(java.util.Comparator.comparingDouble(t -> t.center.distSqr(at)));
        p.sendSystemMessage(text("sign_title").copy().withStyle(ChatFormatting.GOLD));
        for (int i = 0; i < Math.min(8, towns.size()); i++) {
            Settlement t = towns.get(i);
            int dx = t.center.getX() - at.getX(), dz = t.center.getZ() - at.getZ();
            int dist = (int) Math.round(Math.sqrt((double) dx * dx + (double) dz * dz));
            double yaw = Math.toDegrees(Math.atan2(-dx, dz));   // 0 = south, 90 = west
            int seg = Math.floorMod((int) Math.round(yaw / 45.0), 8);
            p.sendSystemMessage(Component.literal("  ").append(text("sign_row", t.displayName(), dist, text("dir." + DIRS[seg])))
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    // ------------------------------------------------------------------ archery
    public static void startArchery(ServerPlayer p) {
        long now = p.level().getGameTime();
        if (ARCHERS.containsKey(p.getUUID())) return;
        boolean bow = false;
        for (ItemStack it : p.getInventory()) if (it.getItem() instanceof BowItem || it.getItem() instanceof CrossbowItem) { bow = true; break; }
        CompoundTag g = CapitalState.get(p.level().getServer()).games;
        if (g.contains("archery_name"))
            p.sendSystemMessage(text("archery_best", g.getStringOr("archery_name", "?"), g.getIntOr("archery", 0)).copy().withStyle(ChatFormatting.GRAY));
        if (!bow && !p.isCreative()) {
            p.sendSystemMessage(text("archery_need_bow").copy().withStyle(ChatFormatting.RED));
            return;
        }
        ARCHERS.put(p.getUUID(), new Archery(now + ARCHERY_TICKS, new int[1]));
        p.sendSystemMessage(text("archery_start", ARCHERY_TICKS / 20).copy().withStyle(ChatFormatting.GOLD));
    }

    private static void onImpact(ProjectileImpactEvent e) {
        if (!(e.getProjectile() instanceof AbstractArrow arrow) || !(arrow.level() instanceof ServerLevel sl)) return;
        if (!(arrow.getOwner() instanceof ServerPlayer p) || !(e.getRayTraceResult() instanceof BlockHitResult hit)) return;
        Archery a = ARCHERS.get(p.getUUID());
        if (a == null || !sl.getBlockState(hit.getBlockPos()).is(Blocks.TARGET)) return;
        JsonObject m = marks();
        BlockPos line = m == null ? null : mark(sl.getServer(), m.getAsJsonObject("archery").get("line"));
        if (line == null) return;
        // the distance from the face centre decides the ring; far targets count double or triple
        Vec3 c = Vec3.atCenterOf(hit.getBlockPos());
        Vec3 d = hit.getLocation().subtract(c);
        double off = switch (hit.getDirection().getAxis()) {
            case X -> Math.max(Math.abs(d.y), Math.abs(d.z));
            case Y -> Math.max(Math.abs(d.x), Math.abs(d.z));
            case Z -> Math.max(Math.abs(d.x), Math.abs(d.y));
        };
        int ring = off < 0.1 ? 10 : off < 0.2 ? 8 : off < 0.3 ? 6 : off < 0.4 ? 4 : 2;
        int far = Math.abs(hit.getBlockPos().getX() - line.getX()) + Math.abs(hit.getBlockPos().getZ() - line.getZ());
        int pts = ring * (1 + (far >= 14 ? 1 : 0) + (far >= 18 ? 1 : 0));
        a.score[0] += pts;
        long left = Math.max(0, (a.end - sl.getGameTime()) / 20);
        p.sendOverlayMessage(text("archery_hit", pts, a.score[0], left).copy().withStyle(ChatFormatting.GOLD));
        sl.getServer().execute(arrow::discard);
    }

    // ------------------------------------------------------------------ races
    private static void tickRaces(MinecraftServer s, List<BlockPos> gates) {
        ServerLevel l = s.overworld();
        long now = l.getGameTime();
        for (ServerPlayer p : l.players()) {
            Race r = RACERS.get(p.getUUID());
            boolean mounted = p.getVehicle() instanceof AbstractHorse;
            if (r == null) {
                if (!mounted || p.blockPosition().distSqr(gates.get(0)) > 25) continue;
                Long cd = RACE_COOLDOWN.get(p.getUUID());
                if (cd != null && now < cd) continue;
                RACERS.put(p.getUUID(), new Race(now, new int[]{1}));
                p.sendSystemMessage(text("race_start").copy().withStyle(ChatFormatting.GOLD));
                CompoundTag g = CapitalState.get(s).games;
                if (g.contains("race_name"))
                    p.sendSystemMessage(text("race_best", g.getStringOr("race_name", "?"), time(g.getIntOr("race", 0))).copy().withStyle(ChatFormatting.GRAY));
                continue;
            }
            long t = now - r.start;
            if (!mounted) { end(p, "race_lost"); continue; }
            if (t > RACE_LIMIT) { end(p, "race_timeout"); continue; }
            int next = r.next[0];
            BlockPos goal = gates.get(next % gates.size());
            if (p.blockPosition().distSqr(goal) <= 49) {
                if (next >= gates.size()) {
                    RACERS.remove(p.getUUID());
                    RACE_COOLDOWN.put(p.getUUID(), now + 200);
                    p.sendSystemMessage(text("race_end", time(t)).copy().withStyle(ChatFormatting.GOLD));
                    CompoundTag g = CapitalState.get(s).games;
                    if (!g.contains("race") || t < g.getIntOr("race", Integer.MAX_VALUE)) {
                        g.putInt("race", (int) t);
                        g.putString("race_name", p.getGameProfile().name());
                        CapitalState.get(s).changed();
                        s.getPlayerList().broadcastSystemMessage(text("race_record", p.getDisplayName(), time(t)).copy().withStyle(ChatFormatting.GOLD), false);
                    }
                    continue;
                }
                r.next[0] = next + 1;
            }
            if (s.getTickCount() % 10 == 0)
                p.sendOverlayMessage(text("race_gate", Math.min(r.next[0] - 1, gates.size() - 1), time(t)).copy().withStyle(ChatFormatting.GOLD));
        }
    }

    private static void end(ServerPlayer p, String key) {
        RACERS.remove(p.getUUID());
        RACE_COOLDOWN.put(p.getUUID(), p.level().getGameTime() + 100);
        p.sendSystemMessage(text(key).copy().withStyle(ChatFormatting.GRAY));
    }

    // ------------------------------------------------------------------ the tick
    private static void tick(MinecraftServer s) {
        CapitalState st = CapitalState.get(s);
        if (st.origin == null || !st.built) return;
        JsonObject m = marks();
        if (m == null || !m.has("race_gates")) return;
        if (s.getTickCount() % 5 == 0) {
            List<BlockPos> gates = new ArrayList<>();
            for (JsonElement e : m.getAsJsonArray("race_gates")) gates.add(mark(s, e.getAsJsonObject().get("pos")));
            if (!gates.isEmpty() && (!RACERS.isEmpty() || s.getTickCount() % 20 == 0)) tickRaces(s, gates);
        }
        long now = s.overworld().getGameTime();
        ARCHERS.entrySet().removeIf(en -> {
            if (now < en.getValue().end()) return false;
            ServerPlayer p = s.getPlayerList().getPlayer(en.getKey());
            int score = en.getValue().score()[0];
            if (p != null) {
                p.sendSystemMessage(text("archery_end", score).copy().withStyle(ChatFormatting.GOLD));
                CompoundTag g = st.games;
                if (score > g.getIntOr("archery", 0)) {
                    g.putInt("archery", score);
                    g.putString("archery_name", p.getGameProfile().name());
                    st.changed();
                    s.getPlayerList().broadcastSystemMessage(text("archery_record", p.getDisplayName(), score).copy().withStyle(ChatFormatting.GOLD), false);
                }
            }
            return true;
        });
        if (s.getTickCount() % 600 == 0) refreshHall(s, false);
    }

    // ------------------------------------------------------------------ hall of fame
    /** A season ended: its podium joins the hall (newest first, the hall keeps 21 entries). */
    public static void onPodium(MinecraftServer s, int season, List<KingdomSeason.Score> ranking) {
        CapitalState st = CapitalState.get(s);
        ListTag fame = st.games.getListOrEmpty("fame");
        ListTag next = new ListTag();
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            Settlement t = ranking.get(i).town();
            CompoundTag e = new CompoundTag();
            e.putInt("season", season);
            e.putInt("place", i + 1);
            e.putString("owner", t.owner.toString());
            e.putString("name", t.ownerName);
            e.putString("town", t.displayName().getString());
            next.add(e);
        }
        for (int i = 0; i < fame.size() && next.size() < 21; i++) next.add(fame.get(i));
        st.games.put("fame", next);
        st.changed();
        refreshHall(s, true);
    }

    /** Stands on the plinths: this season's three leaders, then past podiums. Only rebuilt when something changed. */
    public static void refreshHall(MinecraftServer s, boolean force) {
        CapitalState st = CapitalState.get(s);
        JsonObject m = marks();
        if (st.origin == null || !st.built || m == null || !m.has("plinths")) return;
        ServerLevel l = s.overworld();
        BlockPos hall = mark(s, m.get("hall"));
        if (hall == null || !l.isLoaded(hall) || l.getNearestPlayer(hall.getX(), hall.getY(), hall.getZ(), 96, false) == null && !force) return;
        List<CompoundTag> rows = new ArrayList<>();
        KingdomSeason season = KingdomSeason.get(s);
        List<KingdomSeason.Score> now = season.ranking(s);
        for (int i = 0; i < Math.min(3, now.size()); i++) {
            Settlement t = now.get(i).town();
            CompoundTag e = new CompoundTag();
            e.putInt("season", season.number());
            e.putInt("place", i + 1);
            e.putBoolean("now", true);
            e.putString("owner", t.owner.toString());
            e.putString("name", t.ownerName);
            e.putString("town", t.displayName().getString());
            rows.add(e);
        }
        for (var e : st.games.getListOrEmpty("fame")) if (e instanceof CompoundTag c) rows.add(c);
        JsonArray plinths = m.getAsJsonArray("plinths");
        String sig = rows.subList(0, Math.min(rows.size(), plinths.size())).toString();
        AABB box = new AABB(hall).inflate(40, 16, 40);
        List<ArmorStand> old = l.getEntities(EntityTypes.ARMOR_STAND, box, a -> a.entityTags().contains(FAME));
        if (!force && sig.equals(hallShown) && old.size() == Math.min(rows.size(), plinths.size())) return;
        hallShown = sig;
        old.forEach(ArmorStand::discard);
        for (int i = 0; i < Math.min(rows.size(), plinths.size()); i++) {
            CompoundTag r = rows.get(i);
            JsonObject pl = plinths.get(i).getAsJsonObject();
            BlockPos p = mark(s, pl.get("pos"));
            ArmorStand a = EntityTypes.ARMOR_STAND.create(l, EntitySpawnReason.EVENT);
            if (a == null || p == null) continue;
            float yaw = switch (pl.get("facing").getAsString()) {
                case "north" -> 180f;
                case "east" -> -90f;
                case "west" -> 90f;
                default -> 0f;
            };
            a.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, yaw, 0f);
            a.setYHeadRot(yaw);
            a.setYBodyRot(yaw);
            a.setShowArms(true);
            a.setNoBasePlate(true);
            a.setPermanentlyInvulnerable(true);
            a.addTag(FAME);
            int place = r.getIntOr("place", 3);
            ItemStack head = new ItemStack(Items.PLAYER_HEAD);
            try {
                head.set(DataComponents.PROFILE, ResolvableProfile.createUnresolved(UUID.fromString(r.getStringOr("owner", ""))));
            } catch (IllegalArgumentException ignored) {
            }
            a.setItemSlot(EquipmentSlot.HEAD, head);
            a.setItemSlot(EquipmentSlot.CHEST, new ItemStack(place == 1 ? Items.GOLDEN_CHESTPLATE : place == 2 ? Items.IRON_CHESTPLATE : Items.CHAINMAIL_CHESTPLATE));
            a.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(place == 1 ? Items.GOLDEN_SWORD : Items.IRON_SWORD));
            Component label = text(r.getBooleanOr("now", false) ? "fame_now" : "fame_past", r.getIntOr("season", 1), place,
                    r.getStringOr("town", "?"), r.getStringOr("name", "?"));
            a.setCustomName(label.copy().withStyle(place == 1 ? ChatFormatting.GOLD : place == 2 ? ChatFormatting.WHITE : ChatFormatting.RED));
            a.setCustomNameVisible(true);
            l.addFreshEntity(a);
        }
    }

    /** Saddled horses wait in the stable for anyone who wants to race. */
    static void stableHorses(ServerLevel l, BlockPos stable) {
        AABB box = new AABB(stable).inflate(24, 8, 24);
        for (AbstractHorse h : l.getEntities(EntityTypes.HORSE, box, h -> h.entityTags().contains(HORSE))) h.discard();
        for (int i = 0; i < 4; i++) {
            AbstractHorse h = EntityTypes.HORSE.create(l, EntitySpawnReason.STRUCTURE);
            if (h == null) continue;
            h.snapTo(stable.getX() + 0.5 + (i % 2) * 3, stable.getY(), stable.getZ() + 0.5 + (i / 2) * 3 - 2, l.getRandom().nextFloat() * 360f, 0f);
            h.setTamed(true);
            h.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            h.setPersistenceRequired();
            h.setPermanentlyInvulnerable(true);
            h.addTag(HORSE);
            l.addFreshEntity(h);
        }
    }
}
