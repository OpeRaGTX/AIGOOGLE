package io.github.operagtx.hearthholm.world;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.Heating;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Wave N7: Four-season calendar derived purely from overworld day count (no saved state required).
 * Handles seasonal growth multipliers, winter shelter checks, client synchronization, season-change banners,
 * and seasonal resident mood thoughts.
 */
public final class Seasons {
    public enum Season {
        SPRING("spring", 0xFF7AD96B, ChatFormatting.GREEN),
        SUMMER("summer", 0xFFF2D04E, ChatFormatting.YELLOW),
        AUTUMN("autumn", 0xFFE38B3B, ChatFormatting.GOLD),
        WINTER("winter", 0xFF8BD3FF, ChatFormatting.AQUA);

        private final String key;
        private final int color;
        private final ChatFormatting chatColor;

        Season(String key, int color, ChatFormatting chatColor) {
            this.key = key;
            this.color = color;
            this.chatColor = chatColor;
        }

        public String key() { return key; }
        public int color() { return color; }
        public ChatFormatting chatColor() { return chatColor; }
        public Component label() { return Component.translatable("season.hearthholm." + key); }

        public static Season byOrdinal(int ord) {
            Season[] all = values();
            return all[Math.floorMod(ord, all.length)];
        }
    }

    /** Prevents recursive re-entry when Spring growth fires an extra randomTick. */
    public static final ThreadLocal<Boolean> IN_EXTRA_TICK = ThreadLocal.withInitial(() -> false);

    private static long lastDay = Long.MIN_VALUE;
    private static Season lastSeason;

    private Seasons() {}

    public static void reset() {
        lastDay = Long.MIN_VALUE;
        lastSeason = null;
    }

    public static int lengthDays() {
        return Math.max(1, Balance.SEASON_LENGTH_DAYS);
    }

    public static Season seasonForDay(long day) {
        if (Balance.SEASONS_ENABLED == 0) return Season.SUMMER;
        int len = lengthDays();
        long d = Math.floorMod(day + Balance.SEASON_START_OFFSET_DAYS, 4L * len);
        return Season.values()[(int) (d / len)];
    }

    public static int dayOfSeasonForDay(long day) {
        if (Balance.SEASONS_ENABLED == 0) return 1;
        int len = lengthDays();
        return (int) (Math.floorMod(day + Balance.SEASON_START_OFFSET_DAYS, len) + 1);
    }

    public static int yearForDay(long day) {
        if (Balance.SEASONS_ENABLED == 0) return 1;
        long yearLen = 4L * lengthDays();
        return (int) (Math.floorDiv(day + Balance.SEASON_START_OFFSET_DAYS, yearLen) + 1);
    }

    public static int daysUntil(long day, Season target) {
        if (Balance.SEASONS_ENABLED == 0) return 0;
        Season cur = seasonForDay(day);
        if (cur == target) return 0;
        int len = lengthDays();
        long posInYear = Math.floorMod(day + Balance.SEASON_START_OFFSET_DAYS, 4L * len);
        long targetStart = (long) target.ordinal() * len;
        long diff = targetStart - posInYear;
        if (diff <= 0) diff += 4L * len;
        return (int) diff;
    }

    private static long overworldDay(ServerLevel level) {
        MinecraftServer srv = level.getServer();
        ServerLevel ow = srv != null ? srv.overworld() : level;
        return SettlementService.day(ow);
    }

    public static Season season(ServerLevel level) {
        return seasonForDay(overworldDay(level));
    }

    public static int dayOfSeason(ServerLevel level) {
        return dayOfSeasonForDay(overworldDay(level));
    }

    public static int year(ServerLevel level) {
        return yearForDay(overworldDay(level));
    }

    /** True when the block at {@code pos} is under a solid OR glass greenhouse roof (not open sky). */
    public static boolean isSheltered(ServerLevel level, BlockPos pos) {
        if (!level.canSeeSky(pos.above())) return true;
        int motionY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
        return motionY > pos.getY() + 1;
    }

    /** Growth speed percentage (e.g. 125 Spring, 100 Summer, 70 Autumn, 0 Winter outdoor, 50 Winter greenhouse). */
    public static int cropGrowthPercent(ServerLevel level, BlockPos pos) {
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)) return 100;
        Season s = season(level);
        if (s == Season.WINTER && isSheltered(level, pos)) {
            return Balance.SEASON_GREENHOUSE_WINTER_PERCENT;
        }
        int[] table = Balance.SEASON_GROWTH_PERCENT;
        return table[Math.min(s.ordinal(), table.length - 1)];
    }

    public static Payloads.SeasonSync packet(ServerLevel level) {
        long day = overworldDay(level);
        return new Payloads.SeasonSync(
                seasonForDay(day).ordinal(),
                dayOfSeasonForDay(day),
                yearForDay(day),
                lengthDays(),
                Balance.SEASONS_ENABLED != 0);
    }

    public static void syncPlayer(ServerPlayer sp) {
        ServerLevel ow = sp.level().getServer().overworld();
        ServerPlayNetworking.send(sp, packet(ow));
    }

    public static void syncAll(MinecraftServer server) {
        Payloads.SeasonSync pkt = packet(server.overworld());
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(sp, pkt);
        }
    }

    /** Called once per second from {@code SettlementEvents.tick}: broadcasts day sync and season transitions. */
    public static void tickServer(MinecraftServer server) {
        ServerLevel ow = server.overworld();
        long day = SettlementService.day(ow);
        Season nowSeason = seasonForDay(day);
        if (lastDay == day && lastSeason == nowSeason) return;

        boolean seasonChanged = lastSeason != null && lastSeason != nowSeason;
        lastDay = day;
        lastSeason = nowSeason;
        syncAll(server);

        if (seasonChanged && Balance.SEASONS_ENABLED != 0) {
            int yr = yearForDay(day);
            int d = dayOfSeasonForDay(day);
            int len = lengthDays();
            Component title = Component.translatable("message.hearthholm.season_title",
                    nowSeason.label(), yr).withStyle(nowSeason.chatColor(), ChatFormatting.BOLD);
            Component sub = Component.translatable("message.hearthholm.season_subtitle", d, len)
                    .withStyle(ChatFormatting.GRAY);
            for (ServerPlayer sp : ow.players()) {
                sp.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
                sp.connection.send(new ClientboundSetTitleTextPacket(title));
                sp.connection.send(new ClientboundSetSubtitleTextPacket(sub));
                ow.playSound(null, sp.blockPosition(), ModSounds.BELL, SoundSource.AMBIENT,
                        0.7f, nowSeason == Season.WINTER ? 0.8f : 1.15f);
            }
        }
    }

    /** Once per second per Overworld settlement: runs winter heating and updates seasonal thoughts. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        Heating.tickSettlement(level, s);
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)) return;

        Season season = season(level);
        if ((level.getGameTime() / 20) % 10 != 0) return;
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive()) continue;
            if (season == Season.SPRING) {
                e.addThought("spring_mood", Balance.MOOD_SPRING, 24000);
                e.removeThought("winter_gloom");
            } else if (season == Season.WINTER) {
                e.removeThought("spring_mood");
                if (!e.hasThought("tavern_evening")) {
                    e.addThought("winter_gloom", Balance.MOOD_WINTER_GLOOM, 24000);
                }
            } else {
                e.removeThought("spring_mood");
                e.removeThought("winter_gloom");
            }
        }
    }
}
