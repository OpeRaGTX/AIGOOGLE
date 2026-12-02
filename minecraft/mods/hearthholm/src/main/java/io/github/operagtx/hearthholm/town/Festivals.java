package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Festival;
import io.github.operagtx.hearthholm.settlement.FestivalState;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wave F1: seasonal festivals. One festival day per season (day {@link Balance#FESTIVAL_DAY} of the season): Sowing day,
 * Midsummer games, Harvest fair, Hearth night. This class holds the rules (calendar, phases, decorations, contests,
 * rewards); the state lives in {@link FestivalState}; the residents attend through {@code SeasonFestivalActivity}.
 * <p>
 * Day plan (ticks of the day): 0 morning prep (decorations go up, the festival is announced) - {@link Balance#FESTIVAL_ACTIVE_TOD}
 * the residents gather on the square - {@link Balance#FESTIVAL_FEAST_TOD} evening feast - {@link Balance#FESTIVAL_END_TOD} the end:
 * rewards, decorations removed. An alarm, a raid or an open rift cancels the festival for that day.
 * Everything runs once per second per settlement; no scan over the world, only a handful of fixed block positions.
 */
public final class Festivals {
    private Festivals() {}

    public enum Type {
        SPRING("sowing", Seasons.Season.SPRING), SUMMER("games", Seasons.Season.SUMMER),
        AUTUMN("harvest", Seasons.Season.AUTUMN), WINTER("hearth", Seasons.Season.WINTER);

        public final String key;
        public final Seasons.Season season;

        Type(String key, Seasons.Season season) {
            this.key = key;
            this.season = season;
        }

        public Component label() { return Component.translatable("festival.hearthholm." + key); }

        public static Type of(Seasons.Season s) { return values()[s.ordinal()]; }

        public static @Nullable Type byKey(String key) {
            for (Type t : values()) if (t.key.equals(key)) return t;
            return null;
        }
    }

    /** Result codes of {@link #handIn}. */
    public static final int HI_OK = 0, HI_CLOSED = 1, HI_TOO_FAR = 2, HI_NOTHING = 3, HI_NO_SETTLEMENT = 4;

    // ---- calendar (stateless) -----------------------------------------------------------------------

    public static int festivalDayOfSeason() {
        return Math.max(1, Math.min(Balance.FESTIVAL_DAY, Seasons.lengthDays()));
    }

    /** Tier and population requirement; below it there is no festival and nothing else changes. */
    public static boolean eligible(Settlement s) {
        return s.tier().index() >= Balance.FESTIVAL_MIN_TIER && s.residents.size() >= Balance.FESTIVAL_MIN_RESIDENTS;
    }

    public static boolean festivalOn(ServerLevel level, Settlement s, long day) {
        if (Balance.SEASONS_ENABLED == 0 || !level.dimension().equals(Level.OVERWORLD) || !s.dimension.equals(Level.OVERWORLD)) return false;
        return Seasons.dayOfSeasonForDay(day) == festivalDayOfSeason() && eligible(s);
    }

    /** True on the festival day of the season (also before it starts and after it was cancelled): raids stay away, the Hearth night heats for free. */
    public static boolean isFestivalDay(ServerLevel level, Settlement s) {
        return festivalOn(level, s, SettlementService.day(level));
    }

    /** Days until the next festival day: 0 = today, -1 = seasons are off. Pure calendar, ignores {@link #eligible}. */
    public static int daysUntil(ServerLevel level, long day) {
        if (Balance.SEASONS_ENABLED == 0) return -1;
        int fd = festivalDayOfSeason();
        for (int d = 0; d <= 4 * Seasons.lengthDays(); d++) {
            if (Seasons.dayOfSeasonForDay(day + d) == fd) return d;
        }
        return -1;
    }

    public static Type typeOn(long day) {
        return Type.of(Seasons.seasonForDay(day));
    }

    /** Sowing day: courtship starts at a lower affinity, engagements are shorter, births are more likely (stateless, also at the day roll). */
    public static boolean sowingBoost(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        if (!festivalOn(level, s, day) || typeOn(day) != Type.SPRING) return false;
        return !(s.festival.day == day && s.festival.phase == FestivalState.CANCELLED);
    }

    /** The Hearth night waives the winter heating of its day (see {@code Heating.runDailyHeating}). */
    public static boolean heatingWaived(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        return festivalOn(level, s, day) && typeOn(day) == Type.WINTER;
    }

    // ---- per-second tick ----------------------------------------------------------------------------

    /** Once a second per settlement (from {@code SettlementEvents.tick}). */
    public static void tick(ServerLevel level, Settlement s) {
        if (!s.dimension.equals(Level.OVERWORLD)) return;
        FestivalState f = s.festival;
        long day = SettlementService.day(level);
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);

        if (f.phase != FestivalState.NONE && f.day != day) closeStale(level, s, f);
        if (!f.decor.isEmpty() && !f.running()) removeDecor(level, s, f);   // never leave anything behind (also after a reload)

        if (Balance.SEASONS_ENABLED != 0 && Seasons.dayOfSeasonForDay(day) == 1 && f.cropsSnapDay != day) {
            f.cropsSnapDay = day;
            f.cropsSnap = s.stats.getOrDefault("crops", 0);
            SettlementService.manager(level).setDirty();
        }
        announce(level, s, f, day);

        if (!festivalOn(level, s, day)) {
            if (f.running()) cancel(level, s, f, false);   // the village shrank below the minimum on the festival day
            return;
        }
        if (f.phase == FestivalState.DONE || f.phase == FestivalState.CANCELLED) return;
        boolean danger = s.alarm || s.raid.phase != RaidState.NONE || s.rift.open();
        long now = level.getGameTime();
        switch (f.phase) {
            case FestivalState.NONE -> {
                if (tod < Balance.FESTIVAL_END_TOD - 1500 && !danger) begin(level, s, f, day);
            }
            case FestivalState.PREP -> {
                if (danger) cancel(level, s, f, true);
                else if (tod >= Balance.FESTIVAL_ACTIVE_TOD) activate(level, s, f);
            }
            case FestivalState.ACTIVE -> {
                if (danger) cancel(level, s, f, true);
                else if (tod >= Balance.FESTIVAL_FEAST_TOD) feast(level, s, f);
                else activeTick(level, s, f, now, tod);
            }
            case FestivalState.FEAST -> {
                if (danger) cancel(level, s, f, true);
                else if (tod >= Balance.FESTIVAL_END_TOD) finish(level, s, f);
                else if ((now / 20) % 6 == 0) plazaFx(level, s, f);
            }
            default -> {}
        }
    }

    /** The day before: one chat line to the managers (the title and the sound come on the day itself). */
    private static void announce(ServerLevel level, Settlement s, FestivalState f, long day) {
        if (f.announced == day + 1 || !festivalOn(level, s, day + 1)) return;
        f.announced = day + 1;
        Type t = typeOn(day + 1);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_tomorrow", t.label())
                .withStyle(t.season.chatColor()));
        SettlementService.manager(level).setDirty();
    }

    // ---- phases -------------------------------------------------------------------------------------

    private static void begin(ServerLevel level, Settlement s, FestivalState f, long day) {
        Type t = typeOn(day);
        f.reset();
        f.type = t.key;
        f.day = day;
        f.phase = FestivalState.PREP;
        placeDecor(level, s, f, t);
        s.count("festivals_season", 1);
        showTitle(level, s, t);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_day." + t.key).withStyle(t.season.chatColor()));
        long now = level.getGameTime();
        if (t == Type.AUTUMN && !s.fairActive(now)) forceFair(level, s, now);
        if (t == Type.SPRING) {
            for (SettlerEntity e : residents(level, s)) {
                if (e.profession() == io.github.operagtx.hearthholm.core.Professions.FARMER) {
                    e.addThought("first_furrow", Balance.MOOD_FESTIVAL_DAY, 24000);
                    Social.say(e, "festival_sowing", 99);
                }
            }
        }
        io.github.operagtx.hearthholm.world.village.VillageFeasts.onTownFestivalStart(level, s);
        io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.onTownFestivalStart(level, s);
        SettlementService.manager(level).setDirty();
    }

    private static void forceFair(ServerLevel level, Settlement s, long now) {
        if (!Fair.eligible(s) || s.fair.active) return;
        if (!s.civic.caravanHere(now)) Caravan.arrive(level, s);
        else Fair.start(level, s, MerchantArchetype.current(s));
    }

    private static void activate(ServerLevel level, Settlement s, FestivalState f) {
        f.phase = FestivalState.ACTIVE;
        BlockPos sq = Festival.square(level, s);
        level.playSound(null, sq, ModSounds.BELL, SoundSource.RECORDS, 3f, 1.1f);
        Fx.festival(level, sq, 12);
        Type t = Type.byKey(f.type);
        if (t != null) SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_begins", t.label()).withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
    }

    private static void activeTick(ServerLevel level, Settlement s, FestivalState f, long now, long tod) {
        if ((now / 20) % 6 == 0) plazaFx(level, s, f);
        if (!Type.SUMMER.key.equals(f.type) || f.bellPos == null) return;
        if (f.raceStart < 0) {
            if (tod >= Balance.FESTIVAL_RACE_START_TOD || gatheredPercent(level, s) >= 50) startRace(level, s, f, now);
        } else if (f.raceRunning() && now - f.raceStart > Balance.FESTIVAL_RACE_TICKS) {
            f.raceEnd = now;   // nobody reached the bell in time
            SettlementService.manager(level).setDirty();
        }
    }

    private static void plazaFx(ServerLevel level, Settlement s, FestivalState f) {
        BlockPos sq = Festival.square(level, s);
        if ("hearth".equals(f.type)) level.sendParticles(ParticleTypes.FLAME, sq.getX() + 0.5, sq.getY() + 1.0, sq.getZ() + 0.5, 3, 0.2, 0.2, 0.2, 0.01);
        else Fx.festival(level, sq, 3);
    }

    /** Evening feast: gifts on the Hearth night, the feast thought for everyone who came, the extra child thought. */
    private static void feast(ServerLevel level, Settlement s, FestivalState f) {
        f.phase = FestivalState.FEAST;
        Type t = Type.byKey(f.type);
        boolean tavern = Tavern.keg(s) != null;
        List<SettlerEntity> guests = new ArrayList<>();
        for (SettlerEntity e : residents(level, s)) if (e.hasThought("festival_" + f.type)) guests.add(e);
        for (SettlerEntity e : guests) e.addThought("festival_feast", Balance.MOOD_FESTIVAL_FEAST, 24000);
        if (t != null) {
            SettlementService.notify(level, s, Component.translatable(tavern ? "message.hearthholm.festival_feast_tavern" : "message.hearthholm.festival_feast",
                    t.label()).withStyle(ChatFormatting.GOLD));
        }
        if (t == Type.WINTER) {
            int gifts = giftExchange(level, s, guests);
            for (SettlerEntity e : residents(level, s)) {
                if (e.isChild()) e.addThought("hearth_child", Balance.MOOD_HEARTH_CHILD, 48000);
            }
            s.count("hearth_gifts", gifts);
        }
        SettlementService.manager(level).setDirty();
    }

    /** Every guest gives the next one a small gift from the warehouse; when there is nothing left (or no room) the thought alone is the gift. Returns the number of real items. */
    static int giftExchange(ServerLevel level, Settlement s, List<SettlerEntity> guests) {
        if (guests.size() < 2) return 0;
        List<SettlerEntity> order = new ArrayList<>(guests);
        java.util.Collections.shuffle(order, new java.util.Random(level.getRandom().nextLong()));
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        int real = 0;
        for (int i = 0; i < order.size(); i++) {
            SettlerEntity giver = order.get(i), taker = order.get((i + 1) % order.size());
            ItemStack gift = Storage.take(storage, st -> GIFTS.contains(st.getItem()), 1);
            if (!gift.isEmpty()) {
                ItemStack rest = taker.inventory().addItem(gift);
                if (rest.isEmpty()) real++;
                else Storage.insert(storage, rest);   // no room in the pockets: back to the shelf, the thought still counts
            }
            giver.addThought("gift_given", Balance.MOOD_FESTIVAL_GIFT / 2, 48000);
            taker.addThought("gift_received", Balance.MOOD_FESTIVAL_GIFT, 48000);
            Social.say(taker, "festival_hearth", 99);
        }
        return real;
    }

    private static final java.util.Set<Item> GIFTS = java.util.Set.of(Items.COOKIE, Items.SWEET_BERRIES, Items.APPLE, Items.PUMPKIN_PIE,
            Items.BREAD, Items.BAKED_POTATO, Items.MELON_SLICE, Items.CARROT);

    private static void finish(ServerLevel level, Settlement s, FestivalState f) {
        Type t = Type.byKey(f.type);
        f.phase = FestivalState.DONE;
        removeDecor(level, s, f);
        int renown = Math.max(0, Balance.FESTIVAL_RENOWN);
        Component extra = Component.empty();
        if (t == Type.AUTUMN) {
            int out = harvestOutput(level, s, f);
            int bonus = Math.min(Balance.FESTIVAL_FARM_RENOWN_CAP, out / Math.max(1, Balance.FESTIVAL_FARM_POINTS_PER_RENOWN));
            renown += bonus;
            extra = Component.translatable("message.hearthholm.festival_end_harvest", out, f.contestPoints);
        } else if (t == Type.SUMMER) {
            extra = raceSummary(level, s, f);
        }
        s.addRenown(renown);
        if (t != null) {
            Memorials.recordEvent(level, s, ChronicleEntry.KIND_FESTIVAL,
                    Component.translatable("chronicle.hearthholm.festival." + t.key, renown), null,
                    "", "festival.hearthholm." + t.key);
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_end", t.label(), renown, f.attended)
                    .withStyle(ChatFormatting.GOLD).append(extra.getString().isEmpty() ? Component.empty() : Component.literal(" ").append(extra)));
        }
        level.playSound(null, Festival.square(level, s), ModSounds.BELL, SoundSource.RECORDS, 2f, 0.8f);
        SettlementService.manager(level).setDirty();
    }

    /** Alarm / raid / rift (or a village that shrank): the festival ends for the day, decorations come down at once, no reward. */
    private static void cancel(ServerLevel level, Settlement s, FestivalState f, boolean announce) {
        f.phase = FestivalState.CANCELLED;
        removeDecor(level, s, f);
        s.count("festivals_cancelled", 1);
        if (announce) {
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_cancelled").withStyle(ChatFormatting.RED));
        }
        SettlementService.manager(level).setDirty();
    }

    /** A festival of an earlier day is still on the books (the night was slept through, the world was off): close it. */
    private static void closeStale(ServerLevel level, Settlement s, FestivalState f) {
        if (f.phase == FestivalState.ACTIVE || f.phase == FestivalState.FEAST) {
            finish(level, s, f);
        } else {
            removeDecor(level, s, f);
        }
        removeDecor(level, s, f);
        if (f.decor.isEmpty()) f.reset();
        else f.phase = FestivalState.CANCELLED;   // some chunk is not loaded yet: keep the list, try again next second
        SettlementService.manager(level).setDirty();
    }

    // ---- who attends --------------------------------------------------------------------------------

    /** Residents (loaded, alive, arrived) of {@code s}. */
    static List<SettlerEntity> residents(ServerLevel level, Settlement s) {
        List<SettlerEntity> out = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive() && e.hasArrived() && !e.isLeaving()) out.add(e);
        }
        return out;
    }

    /** True while {@code e} should be at the festival: the activity of the festival day is on (noon until the feast is over). */
    public static boolean attending(ServerLevel level, Settlement s, SettlerEntity e) {
        FestivalState f = s.festival;
        if (!f.gathering() || s.alarm || f.day != SettlementService.day(level)) return false;
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (f.phase == FestivalState.FEAST && Tavern.keg(s) != null && !e.isChild()) return false;   // the feast is held in the tavern (TavernActivity)
        if (e.profession().isCombat() && f.phase == FestivalState.ACTIVE) return false;             // the guards keep their shift
        if (Type.SPRING.key.equals(f.type) && f.phase == FestivalState.ACTIVE && e.profession() == io.github.operagtx.hearthholm.core.Professions.FARMER
                && tod < Balance.FESTIVAL_ACTIVE_TOD + 2000) return false;                           // the farmers sow first
        return true;
    }

    /** Share (0-100) of the civilians within 9 blocks of the square. */
    public static int gatheredPercent(ServerLevel level, Settlement s) {
        BlockPos sq = Festival.square(level, s);
        int total = 0, near = 0;
        for (SettlerEntity e : residents(level, s)) {
            if (e.profession().isCombat()) continue;
            total++;
            if (e.blockPosition().distSqr(sq) <= 81) near++;
        }
        return total == 0 ? 0 : near * 100 / total;
    }

    /** Called by the activity when a resident reaches the square: the festival thought and the count. */
    public static void noteArrival(SettlerEntity e, Settlement s) {
        FestivalState f = s.festival;
        Type t = Type.byKey(f.type);
        if (t == null) return;
        String id = "festival_" + t.key;
        if (e.hasThought(id)) return;
        e.addThought(id, t == Type.WINTER ? Balance.MOOD_HEARTH_NIGHT : Balance.MOOD_FESTIVAL_DAY, 48000);
        f.attended++;
    }

    // ---- Midsummer games ----------------------------------------------------------------------------

    private static void startRace(ServerLevel level, Settlement s, FestivalState f, long now) {
        f.raceStart = now;
        f.raceEnd = -1L;
        f.raceWinner = null;
        BlockPos sq = Festival.square(level, s);
        level.playSound(null, sq, ModSounds.BELL, SoundSource.RECORDS, 3f, 1.5f);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_race_start").withStyle(ChatFormatting.YELLOW));
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(Vec3.atCenterOf(sq)) <= 64 * 64) {
                sp.sendSystemMessage(Component.translatable("message.hearthholm.festival_race_start_player").withStyle(ChatFormatting.YELLOW));
            }
        }
        SettlementService.manager(level).setDirty();
    }

    /** A resident reached the bell: the first one wins. */
    public static void raceReached(ServerLevel level, Settlement s, SettlerEntity e) {
        FestivalState f = s.festival;
        if (!f.raceRunning() || f.raceWinner != null) return;
        f.raceWinner = e.getUUID();
        f.raceEnd = level.getGameTime();
        e.addThought("festival_champion", Balance.MOOD_FESTIVAL_CHAMPION, 72000);
        Social.say(e, "festival_champion", 99);
        level.sendParticles(ParticleTypes.NOTE, e.getX(), e.getY() + 2.2, e.getZ(), 6, 0.4, 0.3, 0.4, 1.0);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_race_won_by", e.getName()).withStyle(ChatFormatting.YELLOW));
        SettlementService.manager(level).setDirty();
    }

    /** A player touched (right-clicked) the festival bell. Returns true when it was the festival bell. */
    public static boolean onBellTouched(ServerLevel level, ServerPlayer player, BlockPos pos) {
        for (Settlement s : SettlementService.manager(level).all()) {
            FestivalState f = s.festival;
            if (f.bellPos == null || !f.bellPos.equals(pos) || !f.gathering() || !s.dimension.equals(level.dimension())) continue;
            if (f.raceRunning() && f.raceWinner == null) {
                f.raceWinner = player.getUUID();
                f.raceEnd = level.getGameTime();
                int marks = Math.max(0, Balance.FESTIVAL_RACE_MARKS);
                giveMarks(player, marks);
                s.addRenown(Balance.FESTIVAL_RACE_RENOWN);
                player.sendSystemMessage(Component.translatable("message.hearthholm.festival_race_player_won", marks).withStyle(ChatFormatting.GOLD));
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.festival_race_won_by", player.getName()).withStyle(ChatFormatting.YELLOW));
                level.sendParticles(ParticleTypes.NOTE, player.getX(), player.getY() + 2.2, player.getZ(), 6, 0.4, 0.3, 0.4, 1.0);
                SettlementService.manager(level).setDirty();
            } else if (f.raceStart >= 0 && f.raceEnd >= 0) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.festival_race_over").withStyle(ChatFormatting.GRAY));
            } else if (f.raceStart < 0) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.festival_race_wait").withStyle(ChatFormatting.GRAY));
            }
            return true;
        }
        return false;
    }

    private static Component raceSummary(ServerLevel level, Settlement s, FestivalState f) {
        if (f.raceWinner == null) return Component.translatable("message.hearthholm.festival_race_nobody");
        Component name = null;
        if (level.getEntity(f.raceWinner) instanceof SettlerEntity e) name = e.getName();
        else if (level.getServer().getPlayerList().getPlayer(f.raceWinner) != null) name = level.getServer().getPlayerList().getPlayer(f.raceWinner).getName();
        return name == null ? Component.empty() : Component.translatable("message.hearthholm.festival_race_summary", name);
    }

    // ---- Harvest fair: best harvest contest ---------------------------------------------------------

    private static final Map<Item, Integer> CROPS = new LinkedHashMap<>();
    static {
        for (Item i : new Item[]{Items.WHEAT, Items.CARROT, Items.POTATO, Items.BEETROOT, Items.PUMPKIN, Items.MELON_SLICE, Items.MELON, Items.SWEET_BERRIES, Items.BAKED_POTATO}) {
            CROPS.put(i, 1);
        }
    }

    public static boolean isCrop(ItemStack st) {
        return !st.isEmpty() && CROPS.containsKey(st.getItem());
    }

    public static boolean contestOpen(ServerLevel level, Settlement s) {
        FestivalState f = s.festival;
        return Type.AUTUMN.key.equals(f.type) && f.running() && f.day == SettlementService.day(level);
    }

    /**
     * C2S hand-in of crops at the town hall desk, validated here: a harvest contest must be running, the desk must belong to
     * the settlement and the player must be within {@link Balance#FESTIVAL_HANDIN_RANGE} blocks of it. Management rights are NOT required.
     * The crops go to the warehouse; the player gets marks, the village renown.
     */
    public static int handIn(ServerPlayer player, ServerLevel level, @Nullable Settlement s, BlockPos desk) {
        if (s == null || !level.isLoaded(desk)) return HI_NO_SETTLEMENT;
        if (!contestOpen(level, s)) {
            SettlementService.say(player, "festival_contest_closed");
            return HI_CLOSED;
        }
        double range = Math.max(1, Balance.FESTIVAL_HANDIN_RANGE);
        if (player.level() != level || player.distanceToSqr(Vec3.atCenterOf(desk)) > range * range) {
            SettlementService.say(player, "festival_contest_far", (int) range);
            return HI_TOO_FAR;
        }
        Map<Item, Integer> taken = new LinkedHashMap<>();
        Container inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!isCrop(st)) continue;
            taken.merge(st.getItem(), st.getCount(), Integer::sum);
            inv.setItem(i, ItemStack.EMPTY);
        }
        int count = 0;
        for (int n : taken.values()) count += n;
        if (count <= 0) {
            SettlementService.say(player, "festival_contest_nothing");
            return HI_NOTHING;
        }
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        int accepted = 0;
        int acceptedKinds = 0;
        int newKinds = 0;
        for (Map.Entry<Item, Integer> e : taken.entrySet()) {
            int left = e.getValue();
            int itemAccepted = 0;
            while (left > 0) {
                int part = Math.min(left, e.getKey().getDefaultMaxStackSize());
                ItemStack rest = Storage.insert(storage, new ItemStack(e.getKey(), part));
                itemAccepted += part - rest.getCount();
                if (!rest.isEmpty()) giveBack(player, rest);
                left -= part;
            }
            if (itemAccepted > 0) {
                accepted += itemAccepted;
                acceptedKinds++;
                String id = BuiltInRegistries.ITEM.getKey(e.getKey()).toString();
                if (!s.festival.contestKinds.contains(id)) {
                    s.festival.contestKinds.add(id);
                    newKinds++;
                }
            }
        }
        if (accepted <= 0) {
            SettlementService.say(player, "festival_contest_full");
            return HI_NOTHING;
        }
        int points = accepted + newKinds * Math.max(0, Balance.FESTIVAL_CONTEST_VARIETY_POINTS);
        int marks = points / Math.max(1, Balance.FESTIVAL_CONTEST_POINTS_PER_MARK);
        int renown = Math.min(Balance.FESTIVAL_CONTEST_RENOWN_CAP, points / Math.max(1, Balance.FESTIVAL_CONTEST_POINTS_PER_RENOWN));
        s.festival.contestPoints += points;
        giveMarks(player, marks);
        s.addRenown(renown);
        player.sendSystemMessage(Component.translatable("message.hearthholm.festival_contest_done", accepted, acceptedKinds, marks, renown).withStyle(ChatFormatting.GOLD));
        level.playSound(null, desk, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.9f, 1.0f);
        SettlementService.manager(level).setDirty();
        return HI_OK;
    }

    /** Crops harvested by the residents since the season began. */
    static int harvestOutput(ServerLevel level, Settlement s, FestivalState f) {
        long day = SettlementService.day(level);
        if (f.cropsSnapDay < 0 || day - f.cropsSnapDay > Seasons.lengthDays()) return 0;
        return Math.max(0, s.stats.getOrDefault("crops", 0) - f.cropsSnap);
    }

    private static void giveMarks(ServerPlayer player, int marks) {
        int left = marks;
        while (left > 0) {
            int part = Math.min(left, 64);
            giveBack(player, new ItemStack(ModItems.HEARTH_MARK, part));
            left -= part;
        }
    }

    private static void giveBack(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (!player.getInventory().add(stack) && !stack.isEmpty()) {
            player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), stack));
        }
    }

    // ---- titles and sounds --------------------------------------------------------------------------

    private static void showTitle(ServerLevel level, Settlement s, Type t) {
        Component title = t.label().copy().withStyle(t.season.chatColor(), ChatFormatting.BOLD);
        Component sub = Component.translatable("message.hearthholm.festival_subtitle", s.displayName());
        for (ServerPlayer sp : level.players()) {
            double dx = sp.getX() - s.center.getX(), dz = sp.getZ() - s.center.getZ();
            int reach = s.radius() + 64;
            if (!SettlementService.isOwnerOrCoOwner(s, sp.getUUID()) && dx * dx + dz * dz > (double) reach * reach) continue;
            sp.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
            sp.connection.send(new ClientboundSetTitleTextPacket(title));
            sp.connection.send(new ClientboundSetSubtitleTextPacket(sub));
            Seasons.playTo(sp, ModSounds.BELL, 0.8f, 1.2f);   // only this player hears it
        }
    }

    // ---- temporary decorations ----------------------------------------------------------------------

    /**
     * Puts up to {@link Balance#FESTIVAL_DECOR_CAP} temporary blocks around the square: a ring of fence posts with a coloured head
     * and a few seasonal extras. Only into AIR above a solid, dry ground; nothing is ever replaced. Every block is listed in
     * {@link FestivalState#decor}; {@link #removeDecor} takes them down again (tops first, only blocks that are still the same).
     */
    static void placeDecor(ServerLevel level, Settlement s, FestivalState f, Type t) {
        BlockPos sq = Festival.square(level, s);
        int cap = Math.max(0, Balance.FESTIVAL_DECOR_CAP);
        int radius = Math.max(3, Balance.FESTIVAL_DECOR_RADIUS);
        BlockState head = switch (t) {
            case SPRING -> Blocks.WOOL.pink().defaultBlockState();
            case SUMMER -> Blocks.WOOL.yellow().defaultBlockState();
            case AUTUMN -> Blocks.JACK_O_LANTERN.defaultBlockState();   // a lit pumpkin on a post (no full block on the grass: grass under it would die)
            case WINTER -> Blocks.LANTERN.defaultBlockState();
        };
        BlockState post = Blocks.OAK_FENCE.defaultBlockState();
        // the centre piece first (it matters most): campfire on the Hearth night
        if (t == Type.WINTER) {
            BlockPos fire = freeAt(level, sq.getX(), sq.getZ(), sq.getY());
            if (fire != null) put(level, f, cap, fire, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
        }
        // the race bell stands 9-13 blocks from the square, inside the village
        if (t == Type.SUMMER) {
            for (int k = 0; k < 16 && f.bellPos == null; k++) {
                double ang = (k * 2.399963) + (f.day % 7);
                int r = 9 + (k % 5);
                BlockPos bell = freeAt(level, sq.getX() + (int) Math.round(Math.cos(ang) * r), sq.getZ() + (int) Math.round(Math.sin(ang) * r), sq.getY());
                if (bell == null || bell.distSqr(s.center) > (double) s.radius() * s.radius()) continue;
                if (put(level, f, cap, bell, Blocks.BELL.defaultBlockState().setValue(BellBlock.FACING, Direction.NORTH))) f.bellPos = bell.immutable();
            }
        }
        // ring of posts: fence + head, 2 blocks each; at most 8 posts
        int posts = 0;
        for (int k = 0; k < 8 && posts < 8; k++) {
            if (cap - f.decor.size() < 2 + extras(t)) break;
            double ang = k * Math.PI / 4 + Math.PI / 8;
            BlockPos g = freeAt(level, sq.getX() + (int) Math.round(Math.cos(ang) * radius), sq.getZ() + (int) Math.round(Math.sin(ang) * radius), sq.getY());
            if (g == null || !level.getBlockState(g.above()).isAir()) continue;
            put(level, f, cap, g, post);
            put(level, f, cap, g.above(), head);
            posts++;
        }
        // seasonal extras on the inner ring
        int placed = 0, want = extras(t);
        for (int k = 0; k < 24 && placed < want; k++) {
            double ang = k * 2.399963;
            int r = 2 + (k % 3);
            BlockPos g = freeAt(level, sq.getX() + (int) Math.round(Math.cos(ang) * r), sq.getZ() + (int) Math.round(Math.sin(ang) * r), sq.getY());
            if (g == null) continue;
            BlockState st = extra(t, placed);
            if (st == null || !st.canSurvive(level, g)) continue;
            if (put(level, f, cap, g, st)) placed++;
        }
    }

    private static int extras(Type t) {
        return switch (t) {
            case SPRING -> 6;
            case SUMMER -> 5;
            case AUTUMN -> 6;
            case WINTER -> 5;
        };
    }

    private static @Nullable BlockState extra(Type t, int i) {
        return switch (t) {
            case SPRING -> new Block[]{Blocks.POPPY, Blocks.CORNFLOWER, Blocks.PINK_TULIP, Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.DANDELION}[i % 6].defaultBlockState();
            case SUMMER -> new Block[]{Blocks.DANDELION, Blocks.OXEYE_DAISY, Blocks.CORNFLOWER, Blocks.ORANGE_TULIP, Blocks.POPPY}[i % 5].defaultBlockState();
            case AUTUMN -> i % 3 == 2 ? Blocks.DYED_CANDLE.orange().defaultBlockState().setValue(CandleBlock.LIT, true)
                    : (i % 3 == 0 ? Blocks.ORANGE_TULIP : Blocks.RED_TULIP).defaultBlockState();
            case WINTER -> Blocks.CANDLE.defaultBlockState().setValue(CandleBlock.LIT, true);
        };
    }

    /** The air block on top of the ground at (x, z) when it is a free, dry, sturdy spot close to the square's height; else null. */
    private static @Nullable BlockPos freeAt(ServerLevel level, int x, int z, int refY) {
        if (!level.isLoaded(new BlockPos(x, refY, z))) return null;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (Math.abs(y - refY) > 1) return null;
        BlockPos p = new BlockPos(x, y, z);
        return isFree(level, p) ? p : null;
    }

    private static boolean isFree(ServerLevel level, BlockPos p) {
        BlockState here = level.getBlockState(p);
        BlockPos below = p.below();
        return here.isAir() && level.getFluidState(p).isEmpty() && level.getFluidState(below).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    private static boolean put(ServerLevel level, FestivalState f, int cap, BlockPos pos, BlockState state) {
        if (f.decor.size() >= cap || !level.getBlockState(pos).isAir()) return false;
        level.setBlock(pos, state, 3);
        f.decor.add(new FestivalState.Deco(pos.immutable(), blockKey(state.getBlock())));
        return true;
    }

    private static String blockKey(Block b) {
        return BuiltInRegistries.BLOCK.getKey(b).toString();
    }

    /** Takes every listed block down (last placed first, so heads go before their posts). A block that is no longer the one we placed is left alone; a chunk that is not loaded keeps its entries. */
    public static int removeDecor(ServerLevel level, Settlement s, FestivalState f) {
        int removed = 0;
        boolean changed = false;
        for (int i = f.decor.size() - 1; i >= 0; i--) {
            FestivalState.Deco d = f.decor.get(i);
            if (!level.isLoaded(d.pos())) continue;
            if (blockKey(level.getBlockState(d.pos()).getBlock()).equals(d.block())) {
                level.setBlock(d.pos(), Blocks.AIR.defaultBlockState(), 3);
                removed++;
            }
            f.decor.remove(i);
            changed = true;
        }
        if (f.decor.isEmpty()) f.bellPos = null;
        if (removed > 0 || changed) SettlementService.manager(level).setDirty();
        return removed;
    }

    /** Test hook: the first listed block positions (for assertions). */
    public static List<BlockPos> decorPositions(Settlement s) {
        List<BlockPos> out = new ArrayList<>();
        for (FestivalState.Deco d : s.festival.decor) out.add(d.pos());
        return out;
    }

    /** A resident of this settlement, by id (used by the race winner announcement in tests). */
    public static @Nullable SettlerEntity resident(ServerLevel level, UUID id) {
        return level.getEntity(id) instanceof SettlerEntity e ? e : null;
    }
}
