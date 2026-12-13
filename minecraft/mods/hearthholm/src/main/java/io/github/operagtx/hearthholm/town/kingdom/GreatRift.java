package io.github.operagtx.hearthholm.town.kingdom;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.ashborn.AshChieftainEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.war.Armies;
import io.github.operagtx.hearthholm.town.war.WarState;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

import static io.github.operagtx.hearthholm.town.kingdom.KingdomNews.text;

/**
 * EVT2: the Great Rift - once per ranking season (announced a real day ahead, or on an operator's command) a rift
 * opens on neutral land with an Ash Chieftain (health × players online, at most ×8) and its guards; every
 * {@link ServerConfig#riftWaveMinutes} minutes the three nearest towns get an Ashborn raid. While it is open players
 * cannot hurt each other, no war campaign can be dispatched and the running ones turn home without penalty.
 * The boss slain: the prize pool of the state treasury is shared by contribution (damage to Ashborn, kills), towns get
 * season "events" points. Not slain within {@link ServerConfig#riftMinutes}: ash lowers crop growth server-wide for
 * {@link ServerConfig#riftAshDays} days.
 */
public final class GreatRift extends SavedData {
    public static final Codec<GreatRift> CODEC = CompoundTag.CODEC.xmap(GreatRift::new, r -> r.data.copy());
    private static final SavedDataType<GreatRift> TYPE = new SavedDataType<>(Hearthholm.id("great_rift"),
            () -> new GreatRift(new CompoundTag()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    public static final int IDLE = 0, ANNOUNCED = 1, ACTIVE = 2;
    private static final long ANNOUNCE_MS = 24L * 3600 * 1000, BAR_MS = 10L * 60 * 1000;
    private static final int KILL_POINTS = 20, BOSS_POINTS = 200, WAVE_POINTS = 30, GUARDS = 4, MAX_GUARDS = 16;
    private static final int BASE_BOSS_HP = 75;

    /** Crop growth factor in percent, refreshed every second (read from random ticks). */
    private static volatile int ash = 100;
    private static volatile boolean open;
    private static ServerBossEvent bar;

    private final CompoundTag data;

    private GreatRift(CompoundTag data) { this.data = data; }

    public static GreatRift get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public int state() { return data.getIntOr("state", IDLE); }
    public @Nullable BlockPos pos() { return data.contains("pos") ? BlockPos.of(data.getLongOr("pos", 0)) : null; }
    public long contribution(UUID player) { return data.getCompoundOrEmpty("contrib").getLongOr(player.toString(), 0); }

    /** True while the Great Rift is open (no PvP, no campaigns). */
    public static boolean active(@Nullable MinecraftServer server) {
        return server != null ? get(server).state() == ACTIVE : open;
    }

    /** Server-wide crop growth factor in percent (100 = none; lower for the ash after a failed defence). */
    public static int ashPercent(Level level) {
        return level.dimension() == Level.OVERWORLD ? ash : 100;
    }

    // ---------------------------------------------------------------------------------------------------------------

    public static void init() {
        HhEvents.SERVER_TICK_END.register(s -> { if (s.getTickCount() % 20 == 0) get(s).tick(s); });
        HhEvents.SERVER_STOPPED.register(s -> { open = false; ash = 100; if (bar != null) bar.removeAllPlayers(); bar = null; });
        HhEvents.ALLOW_DAMAGE.register((victim, src, amount) -> !(open && victim instanceof Player && src.getEntity() instanceof Player));
        HhEvents.AFTER_DAMAGE.register((victim, src, base, taken, blocked) -> {
            if (!open || !(victim instanceof AshbornEntity) || !(src.getEntity() instanceof ServerPlayer p)) return;
            get(p.level().getServer()).credit(p.getUUID(), Math.max(1, Math.round(taken)));
        });
        HhEvents.AFTER_DEATH.register((victim, src) -> {
            if (!open || !(victim instanceof AshbornEntity) || !(victim.level() instanceof ServerLevel sl)) return;
            GreatRift r = get(sl.getServer());
            boolean boss = victim.getUUID().toString().equals(r.data.getStringOr("boss", ""));
            if (src.getEntity() instanceof ServerPlayer p) r.credit(p.getUUID(), boss ? BOSS_POINTS : KILL_POINTS);
            if (boss) r.finish(sl.getServer(), true);
        });
        HhEvents.COMMANDS.register((d, ctx, env) -> d.register(Commands.literal("hearthholm").then(Commands.literal("rift")
                .executes(c -> {
                    GreatRift r = get(c.getSource().getServer());
                    BlockPos p = r.pos();
                    c.getSource().sendSystemMessage(switch (r.state()) {
                        case ACTIVE -> text("rift_info_active", p == null ? 0 : p.getX(), p == null ? 0 : p.getZ(),
                                Math.max(0, (r.data.getLongOr("end", 0) - System.currentTimeMillis()) / 60000));
                        case ANNOUNCED -> text("rift_info_announced", Math.max(0, (r.data.getLongOr("start", 0) - System.currentTimeMillis()) / 60000));
                        default -> text("rift_info_idle");
                    });
                    if (c.getSource().getEntity() instanceof ServerPlayer sp)
                        c.getSource().sendSystemMessage(text("rift_info_mine", r.contribution(sp.getUUID())));
                    return 1;
                })
                .then(Commands.literal("start").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> get(c.getSource().getServer()).open(c.getSource().getServer()) ? 1 : 0))
                .then(Commands.literal("stop").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> { get(c.getSource().getServer()).finish(c.getSource().getServer(), false); return 1; })))));
    }

    void credit(UUID player, long points) {
        CompoundTag c = data.getCompoundOrEmpty("contrib");
        c.putLong(player.toString(), c.getLongOr(player.toString(), 0) + points);
        data.put("contrib", c);
        setDirty();
    }

    private void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        long day = KingdomNews.day(server);
        ash = day < data.getLongOr("ashUntil", 0) ? ServerConfig.riftAshPercent : 100;
        open = state() == ACTIVE;
        long now = System.currentTimeMillis();
        switch (state()) {
            case IDLE -> {
                KingdomSeason season = KingdomSeason.get(server);
                if (data.getIntOr("season", 0) == season.number()) return;
                if (now - season.start() < season.length() * 3 / 4 || !RoyalFair.inWindow()) return;
                data.putInt("season", season.number());
                data.putInt("state", ANNOUNCED);
                data.putLong("start", now + ANNOUNCE_MS);
                setDirty();
                KingdomNews.announce(server, "rift_announce");
            }
            case ANNOUNCED -> {
                long left = data.getLongOr("start", 0) - now;
                if (left <= 0) { if (!open(server)) { data.putInt("state", IDLE); setDirty(); } return; }
                if (left <= BAR_MS) {
                    ServerBossEvent b = bar();
                    b.setName(text("rift_bar_soon", left / 60000 + 1));
                    b.setColor(BossEvent.BossBarColor.PURPLE);
                    b.setProgress(Math.max(0f, Math.min(1f, left / (float) BAR_MS)));
                    for (ServerPlayer p : server.getPlayerList().getPlayers()) b.addPlayer(p);
                }
            }
            case ACTIVE -> {
                if (now >= data.getLongOr("end", 0)) { finish(server, false); return; }
                Entity boss = bossEntity(level);
                ServerBossEvent b = bar();
                b.setColor(BossEvent.BossBarColor.RED);
                if (boss instanceof LivingEntity le) {
                    b.setName(text("rift_bar_boss", (data.getLongOr("end", 0) - now) / 60000 + 1));
                    b.setProgress(Math.max(0f, Math.min(1f, le.getHealth() / le.getMaxHealth())));
                } else if (!data.contains("boss")) {
                    spawnBoss(level);
                }
                for (ServerPlayer p : server.getPlayerList().getPlayers()) b.addPlayer(p);
                BlockPos core = pos();
                if (core != null && level.isLoaded(core) && server.getTickCount() % 60 == 0) {
                    level.sendParticles(ParticleTypes.REVERSE_PORTAL, core.getX() + 0.5, core.getY() + 1.5, core.getZ() + 0.5, 40, 1.2, 1.5, 1.2, 0.1);
                    level.sendParticles(ParticleTypes.ASH, core.getX() + 0.5, core.getY() + 3, core.getZ() + 0.5, 60, 6, 3, 6, 0.01);
                }
                if (level.getGameTime() >= data.getLongOr("nextWave", 0)) wave(level);
            }
            default -> {}
        }
    }

    private static ServerBossEvent bar() {
        if (bar == null) bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);
        return bar;
    }

    private @Nullable Entity bossEntity(ServerLevel level) {
        String id = data.getStringOr("boss", "");
        return id.isEmpty() ? null : level.getEntity(UUID.fromString(id));
    }

    /** Picks neutral land: at least riftMinDistance from every town and NPC village, at most riftMaxDistance from the towns' centre. */
    @Nullable BlockPos chooseSpot(ServerLevel level) {
        List<Settlement> towns = SettlementManager.get(level.getServer()).all().stream().filter(t -> t.dimension.equals(Level.OVERWORLD)).toList();
        if (towns.isEmpty()) return null;
        double cx = towns.stream().mapToInt(t -> t.center.getX()).average().orElse(0);
        double cz = towns.stream().mapToInt(t -> t.center.getZ()).average().orElse(0);
        List<BlockPos> avoid = new ArrayList<>();
        for (Settlement t : towns) avoid.add(t.center);
        for (VillageData v : NeighbourState.get(level.getServer()).all()) if (v.center != null) avoid.add(v.center);
        int min = ServerConfig.riftMinDistance, max = Math.max(min + 16, ServerConfig.riftMaxDistance);
        Random r = new Random(level.getGameTime() ^ 0x5249465447524541L);
        for (int k = 0; k < 64; k++) {
            double a = r.nextDouble() * Math.PI * 2, dist = min + r.nextDouble() * Math.min(max - min, 400 + k * 20);
            int x = (int) Math.round(cx + Math.cos(a) * dist), z = (int) Math.round(cz + Math.sin(a) * dist);
            boolean ok = true;
            for (BlockPos p : avoid) {
                double dx = p.getX() - x, dz = p.getZ() - z;
                if (dx * dx + dz * dz < (double) min * min) { ok = false; break; }
            }
            if (!ok) continue;
            level.getChunk(x >> 4, z >> 4);   // generate/load the spot once
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos ground = new BlockPos(x, y, z);
            if (!level.getFluidState(ground.below()).isEmpty() || y <= level.getMinY() + 1) continue;
            return ground;
        }
        return null;
    }

    /** Opens the rift now. */
    public boolean open(MinecraftServer server) {
        if (state() == ACTIVE) return false;
        ServerLevel level = server.overworld();
        BlockPos core = chooseSpot(level);
        if (core == null) return false;
        data.putLong("pos", core.asLong());
        forceChunks(level, core, true);
        level.setBlock(core, ModBlocks.RIFT_CORE.defaultBlockState(), 3);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) + Math.abs(dz) < 3 || Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos p = core.offset(dx, dy, dz);
                if (level.getBlockState(p).canBeReplaced()) level.setBlock(p, Blocks.CRYING_OBSIDIAN.defaultBlockState(), 3);
            }
        }
        long now = System.currentTimeMillis();
        data.putInt("state", ACTIVE);
        data.putInt("season", KingdomSeason.get(server).number());
        data.putLong("end", now + ServerConfig.riftMinutes * 60000L);
        data.putLong("nextWave", level.getGameTime() + 200);
        data.remove("boss");
        data.remove("contrib");
        data.remove("waves");
        setDirty();
        open = true;
        spawnBoss(level);
        // no war while the kingdom fights the Ashborn: running campaigns turn home without penalty
        for (WarState.Campaign c : WarState.get(server).campaigns)
            if (c.state != WarState.Campaign.DONE && c.state != WarState.Campaign.RETURNING) Armies.recall(server, c);
        level.playSound(null, core, ModSounds.RIFT_HUM, SoundSource.HOSTILE, 12f, 0.5f);
        KingdomNews.announce(server, "rift_open", core.getX(), core.getZ(), ServerConfig.riftMinutes);
        return true;
    }

    private void spawnBoss(ServerLevel level) {
        BlockPos core = pos();
        if (core == null) return;
        AshChieftainEntity boss = ModEntities.ASH_CHIEFTAIN.spawn(level, core.offset(3, 1, 0), EntitySpawnReason.EVENT);
        if (boss == null) return;
        int players = Math.max(1, Math.min(8, level.getServer().getPlayerCount()));
        var hp = boss.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(BASE_BOSS_HP * players);
        boss.setHealth(boss.getMaxHealth());
        boss.setPersistenceRequired();
        boss.setCustomName(text("rift_boss"));
        data.putString("boss", boss.getUUID().toString());
        setDirty();
    }

    /** A wave: guards around the rift, and an Ashborn raid on each of the three nearest towns that has none running. */
    private void wave(ServerLevel level) {
        data.putLong("nextWave", level.getGameTime() + ServerConfig.riftWaveMinutes * 1200L);
        setDirty();
        BlockPos core = pos();
        if (core == null) return;
        int alive = level.getEntitiesOfClass(AshbornEntity.class, new net.minecraft.world.phys.AABB(core).inflate(32)).size();
        for (int i = 0; i < GUARDS && alive + i < MAX_GUARDS; i++) {
            EntityType<? extends AshbornEntity> type = i % 3 == 2 ? ModEntities.ASH_BRUTE : ModEntities.ASH_RAIDER;
            double a = level.getRandom().nextDouble() * Math.PI * 2;
            int x = core.getX() + (int) Math.round(Math.cos(a) * 6), z = core.getZ() + (int) Math.round(Math.sin(a) * 6);
            AshbornEntity e = type.spawn(level, new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z), EntitySpawnReason.EVENT);
            if (e != null) e.setPersistenceRequired();
        }
        for (Settlement s : nearestTowns(level, core, 3)) {
            if (s.raid.phase != RaidState.NONE) continue;
            Threats.forceRaid(level, s, Threats.strength(level, s), 600);
            CompoundTag waves = data.getCompoundOrEmpty("waves");
            waves.putInt(s.id.toString(), waves.getIntOr(s.id.toString(), 0) + 1);
            data.put("waves", waves);
        }
    }

    static List<Settlement> nearestTowns(ServerLevel level, BlockPos at, int n) {
        return SettlementManager.get(level.getServer()).all().stream()
                .filter(t -> t.dimension.equals(level.dimension()) && !t.residents.isEmpty())
                .sorted(Comparator.comparingDouble(t -> t.center.distSqr(at))).limit(n).toList();
    }

    /** From {@code Threats.endRaid}: a town that beats back a rift wave earns season points. */
    public static void onRaidEnd(ServerLevel level, Settlement s, boolean won) {
        if (!open || !won) return;
        GreatRift r = get(level.getServer());
        if (!r.data.getCompoundOrEmpty("waves").contains(s.id.toString())) return;
        KingdomSeason.get(level.getServer()).add(level.getServer(), s, "events", WAVE_POINTS);
        r.credit(s.owner, WAVE_POINTS * 3L);
    }

    /** Victory (the boss is slain) or failure (time is up / operator stop): rewards or ash, then the rift closes. */
    public void finish(MinecraftServer server, boolean won) {
        if (state() != ACTIVE) {
            data.putInt("state", IDLE);
            setDirty();
            return;
        }
        ServerLevel level = server.overworld();
        CompoundTag contrib = data.getCompoundOrEmpty("contrib");
        if (won) {
            long total = 0;
            for (String k : contrib.keySet()) total += contrib.getLongOr(k, 0);
            long pool = Math.min(ServerConfig.riftPrizePool, StateTreasury.get(server).balance());
            KingdomSeason season = KingdomSeason.get(server);
            for (String k : contrib.keySet()) {
                long c = contrib.getLongOr(k, 0);
                UUID id = UUID.fromString(k);
                season.add(server, KingdomSeason.home(server, id), "events", c / 10);
                long share = total <= 0 ? 0 : pool * c / total;
                if (share > 0) StateTreasury.pay(server, id, share, "rift_prize");
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) p.sendSystemMessage(text("rift_reward", c, share).copy().withStyle(ChatFormatting.GOLD));
            }
            KingdomNews.announce(server, "rift_won", contrib.size(), pool);
        } else {
            data.putLong("ashUntil", KingdomNews.day(server) + ServerConfig.riftAshDays);
            Entity boss = bossEntity(level);
            if (boss != null) boss.discard();
            KingdomNews.announce(server, "rift_lost", ServerConfig.riftAshDays, 100 - ServerConfig.riftAshPercent);
        }
        BlockPos core = pos();
        if (core != null) {
            for (AshbornEntity e : level.getEntitiesOfClass(AshbornEntity.class, new net.minecraft.world.phys.AABB(core).inflate(40)))
                if (e.raidSettlement() == null) e.discard();
            if (level.getBlockState(core).is(ModBlocks.RIFT_CORE)) level.setBlock(core, Blocks.AIR.defaultBlockState(), 3);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy <= 2; dy++) {
                BlockPos p = core.offset(dx, dy, dz);
                if (level.getBlockState(p).is(Blocks.CRYING_OBSIDIAN)) level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }
            forceChunks(level, core, false);
        }
        data.putInt("state", IDLE);
        data.remove("boss");
        data.remove("waves");
        setDirty();
        open = false;
        ash = KingdomNews.day(server) < data.getLongOr("ashUntil", 0) ? ServerConfig.riftAshPercent : 100;
        if (bar != null) bar.removeAllPlayers();
    }

    private static void forceChunks(ServerLevel level, BlockPos core, boolean on) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.setChunkForced((core.getX() >> 4) + dx, (core.getZ() >> 4) + dz, on);
    }
}
