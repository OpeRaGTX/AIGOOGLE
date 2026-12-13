package io.github.operagtx.hearthholm.world;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.Heating;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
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
        SeasonHooks.resetServer();
        WinterWeather.reset();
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
        int pct = seasonalGrowthPercent(level, pos);
        int ash = io.github.operagtx.hearthholm.town.kingdom.GreatRift.ashPercent(level);   // EVT2: ash after a failed Great Rift
        return ash == 100 ? pct : pct * ash / 100;
    }

    private static int seasonalGrowthPercent(ServerLevel level, BlockPos pos) {
        if (io.github.operagtx.hearthholm.settlement.Dormancy.asleepAt(level, pos)) return 0;   // a sleeping town's fields wait for their owner
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)) return 100;
        Season s = season(level);
        int pct;
        if (s == Season.WINTER && isSheltered(level, pos)) {
            pct = Balance.SEASON_GREENHOUSE_WINTER_PERCENT;
        } else {
            int[] table = Balance.SEASON_GROWTH_PERCENT;
            pct = table[Math.min(s.ordinal(), table.length - 1)];
        }
        // wave S1: the seasonal speed (winter stop, spring boost, autumn slowdown) applies only inside a settlement's claim, unless SEASONS_WORLDWIDE_CROPS = 1
        if (pct != 100 && Balance.SEASONS_WORLDWIDE_CROPS == 0 && !inTerritory(level, pos)) return 100;
        return pct;
    }

    private static long territoryStamp;
    private static boolean territoryDirty = true;
    private static int[] territory = new int[0];   // x, z, radius of every Overworld settlement

    /** Wave S1: whether {@code pos} lies within the claim of any settlement (circle of its radius). Reads a snapshot refreshed every 100 ticks, so it is cheap enough for random ticks. */
    public static boolean inTerritory(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime();
        if (territoryDirty || now - territoryStamp >= 100 || now < territoryStamp) {
            territoryDirty = false;
            territoryStamp = now;
            java.util.List<Integer> out = new java.util.ArrayList<>();
            for (var st : SettlementService.manager(level).all()) {
                if (!st.dimension.equals(Level.OVERWORLD)) continue;
                out.add(st.center.getX());
                out.add(st.center.getZ());
                out.add(st.radius());
            }
            territory = out.stream().mapToInt(Integer::intValue).toArray();
        }
        int[] t = territory;
        for (int i = 0; i + 2 < t.length; i += 3) {
            long dx = pos.getX() - t[i], dz = pos.getZ() - t[i + 1];
            if (dx * dx + dz * dz <= (long) t[i + 2] * t[i + 2]) return true;
        }
        return false;
    }

    /** Wave S1: forget the settlement snapshot (a settlement was founded or tests rebuilt the world). */
    public static void invalidateTerritory() { territoryDirty = true; }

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
        io.github.operagtx.hearthholm.network.Net.send(sp, packet(ow));
    }

    public static void syncAll(MinecraftServer server) {
        Payloads.SeasonSync pkt = packet(server.overworld());
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            io.github.operagtx.hearthholm.network.Net.send(sp, pkt);
        }
    }

    /** Called once per second from {@code SettlementEvents.tick}: broadcasts day sync and season transitions, drives the winter weather. */
    public static void tickServer(MinecraftServer server) {
        ServerLevel ow = server.overworld();
        long day = SettlementService.day(ow);
        Season nowSeason = seasonForDay(day);
        boolean winter = Balance.SEASONS_ENABLED != 0 && nowSeason == Season.WINTER;
        SeasonHooks.setServerSeason(winter);                                 // wave N7.5: vanilla biomes see winter from now on
        WinterWeather.tickWeather(ow, winter);
        if (Balance.SEASONS_ENABLED != 0 && !winter) WinterWeather.meltPlayers(server, nowSeason);
        if (lastDay == day && lastSeason == nowSeason) return;

        boolean seasonChanged = lastSeason != null && lastSeason != nowSeason;
        boolean newDay = lastDay != Long.MIN_VALUE && lastDay != day;
        lastDay = day;
        lastSeason = nowSeason;
        syncAll(server);
        if (winter && newDay) WinterWeather.rollDay(ow);

        if (Balance.SEASONS_ENABLED == 0) return;
        if (seasonChanged) {
            int yr = yearForDay(day);
            int d = dayOfSeasonForDay(day);
            int len = lengthDays();
            Component title = Component.translatable("message.hearthholm.season_title",
                    nowSeason.label(), yr).withStyle(nowSeason.chatColor(), ChatFormatting.BOLD);
            Component sub = Component.translatable("message.hearthholm.season_subtitle", d, len)
                    .withStyle(ChatFormatting.GRAY);
            Component tip = Component.translatable("message.hearthholm.season_tip." + nowSeason.key())
                    .withStyle(nowSeason.chatColor());
            for (ServerPlayer sp : ow.players()) {
                sp.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
                sp.connection.send(new ClientboundSetTitleTextPacket(title));
                sp.connection.send(new ClientboundSetSubtitleTextPacket(sub));
                if (Balance.SEASON_ANNOUNCE_ENABLED != 0) {
                    sp.sendSystemMessage(tip);
                    sp.sendSystemMessage(Component.translatable("message.hearthholm.season_festival_hint",   // wave F1: the coming festival
                            io.github.operagtx.hearthholm.town.Festivals.Type.of(nowSeason).label(), io.github.operagtx.hearthholm.town.Festivals.festivalDayOfSeason(),
                            Balance.FESTIVAL_MIN_RESIDENTS).withStyle(ChatFormatting.GRAY));
                }
                playTo(sp, ModSounds.BELL, 0.7f, nowSeason == Season.WINTER ? 0.8f : 1.15f);   // only this player hears it
            }
        } else if (newDay && Balance.SEASON_ANNOUNCE_ENABLED != 0 && daysUntil(day, Season.WINTER) == 1) {
            for (ServerPlayer sp : ow.players()) winterEve(sp);
        }
    }

    /** Plays {@code sound} to one player only (a world sound at the player's position would be heard by everybody nearby). */
    public static void playTo(ServerPlayer sp, SoundEvent sound, float volume, float pitch) {
        Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);
        sp.connection.send(new ClientboundSoundPacket(holder, SoundSource.AMBIENT,
                sp.getX(), sp.getY(), sp.getZ(), volume, pitch, sp.level().getRandom().nextLong()));
    }

    /** The warning one day before winter: remaining time, and the fuel of the player's own settlement if there is one. */
    public static void winterEve(ServerPlayer sp) {
        ServerLevel ow = sp.level().getServer().overworld();
        Settlement own = null;
        for (Settlement s : SettlementService.manager(ow).all()) {
            if (s.dimension.equals(Level.OVERWORLD) && SettlementService.isOwnerOrCoOwner(s, sp.getUUID())) { own = s; break; }
        }
        Component msg;
        if (own != null) {
            var wr = Heating.readiness(ow, own);
            msg = Component.translatable("message.hearthholm.winter_eve", wr.fuelHave() / 300, (wr.fuelNeed() + 299) / 300);
        } else {
            msg = Component.translatable("message.hearthholm.winter_eve_nosettlement");
        }
        sp.sendSystemMessage(msg.copy().withStyle(ChatFormatting.AQUA));
        playTo(sp, ModSounds.BELL, 0.4f, 0.7f);
    }

    /** On join: one action-bar line with the current season, day and the length of the season. */
    public static void announceJoin(ServerPlayer sp) {
        if (Balance.SEASONS_ENABLED == 0 || Balance.SEASON_ANNOUNCE_ENABLED == 0) return;
        ServerLevel ow = sp.level().getServer().overworld();
        long day = overworldDay(ow);
        Season s = seasonForDay(day);
        sp.sendOverlayMessage(Component.translatable("message.hearthholm.season_join",
                s.label(), dayOfSeasonForDay(day), lengthDays()).withStyle(s.chatColor()));
        if (s == Season.AUTUMN && daysUntil(day, Season.WINTER) == 1) winterEve(sp);
    }

    /** Once per second per Overworld settlement: runs winter heating and updates seasonal thoughts. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        Heating.tickSettlement(level, s);
        io.github.operagtx.hearthholm.settlement.Clothing.tickSettlement(level, s);
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD)) return;

        Season season = season(level);
        if (season == Season.WINTER) WinterWeather.boostSettlement(level, s);   // wave N7.5: extra snow layers while it snows
        else WinterWeather.meltSettlement(level, s, season);                    // wave N7.5: spring melt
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
