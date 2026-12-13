package io.github.operagtx.hearthholm.town.gazette;

import io.github.operagtx.hearthholm.block.NoticeBoardBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.PersonalRequest;
import io.github.operagtx.hearthholm.social.PersonalRequestCatalog;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.Festivals;
import io.github.operagtx.hearthholm.town.bard.Ballad;
import io.github.operagtx.hearthholm.town.bard.Songbook;
import io.github.operagtx.hearthholm.town.gazette.GazetteIssue.*;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave B1: compiles and stores up to {@link #MAX_ISSUES} weekly issues of "The Herald" gazette
 * every {@link #PERIOD_DAYS} days when at least one {@link NoticeBoardBlock} stands in the settlement.
 */
public final class GazetteService {
    public static final int MAX_ISSUES = 8;
    public static final int PERIOD_DAYS = 7;

    private static final Map<String, Integer> HEADLINE_PRIORITY = Map.ofEntries(
            Map.entry(ChronicleEntry.KIND_GREAT_WORK, 14),
            Map.entry(ChronicleEntry.KIND_FORT, 13),
            Map.entry(ChronicleEntry.KIND_RAID_WON, 12),
            Map.entry(ChronicleEntry.KIND_RAID_LOST, 12),
            Map.entry(ChronicleEntry.KIND_FALLEN_HERO, 11),
            Map.entry(ChronicleEntry.KIND_FALLEN, 10),
            Map.entry(ChronicleEntry.KIND_VILLAGE, 9),
            Map.entry(ChronicleEntry.KIND_UNION, 9),
            Map.entry(ChronicleEntry.KIND_DISTRICT, 9),
            Map.entry(ChronicleEntry.KIND_THEATRE, 6),
            Map.entry(ChronicleEntry.KIND_TIER, 8),
            Map.entry(ChronicleEntry.KIND_WEDDING, 7),
            Map.entry(ChronicleEntry.KIND_AID, 6),
            Map.entry(ChronicleEntry.KIND_FESTIVAL, 6),
            Map.entry(ChronicleEntry.KIND_FAIR, 6),
            Map.entry(ChronicleEntry.KIND_EXPEDITION, 5),
            Map.entry(ChronicleEntry.KIND_MASTER, 4),
            Map.entry(ChronicleEntry.KIND_MASTERPIECE, 4),
            Map.entry(ChronicleEntry.KIND_MASTERPIECE_GIFT, 4),
            Map.entry(ChronicleEntry.KIND_MASTERPIECE_SOLD, 4),
            Map.entry(ChronicleEntry.KIND_ROAD, 4),
            Map.entry(ChronicleEntry.KIND_HARBOR, 4),
            Map.entry(ChronicleEntry.KIND_CONTEST, 4),
            Map.entry(ChronicleEntry.KIND_TRADE, 3),
            Map.entry(ChronicleEntry.KIND_RELATION, 3),
            Map.entry(ChronicleEntry.KIND_CONVOY, 3),
            Map.entry(ChronicleEntry.KIND_MIGRANT, 3),
            Map.entry(ChronicleEntry.KIND_BIRTH, 3),
            Map.entry(ChronicleEntry.KIND_GROWN, 2),
            Map.entry(ChronicleEntry.KIND_HOUSEWARMING, 2),   // wave U1
            Map.entry(ChronicleEntry.KIND_REPAIR, 1),
            Map.entry(ChronicleEntry.KIND_FOUNDED, 0)
    );

    private GazetteService() {}

    public static void registerBoard(ServerLevel level, BlockPos pos) {
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) return;
        BlockPos im = pos.immutable();
        if (!s.noticeBoards.contains(im)) {
            s.noticeBoards.add(im);
            SettlementService.manager(level).setDirty();
        }
    }

    public static long currentDisplayDay(ServerLevel level) {
        return SettlementService.day(level.getServer().overworld()) + 1L;
    }

    public static void tick(ServerLevel level, Settlement s) {
        s.noticeBoards.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof NoticeBoardBlock));
        if (s.noticeBoards.isEmpty()) return;

        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (tod < 800L || tod > 2500L) return;

        long displayDay = currentDisplayDay(level);
        // The first issue comes out the morning after a board stands (no week-long wait), then every PERIOD_DAYS.
        if (s.lastGazetteDay >= 0 && displayDay - s.lastGazetteDay < PERIOD_DAYS) return;

        publishNow(level, s);
    }

    public static @Nullable GazetteIssue publishNow(ServerLevel level, Settlement s) {
        s.noticeBoards.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof NoticeBoardBlock));
        if (s.noticeBoards.isEmpty()) return null;

        long displayDay = currentDisplayDay(level);
        long minDay = Math.max(1L, displayDay - PERIOD_DAYS + 1L);
        int number = s.gazetteIssues.isEmpty() ? 1 : s.gazetteIssues.getFirst().number() + 1;

        // 1. Front page headline + news rows
        ChronicleEntry bestEntry = null;
        int bestPriority = -1;
        List<NewsRow> news = new ArrayList<>(6);
        for (ChronicleEntry e : s.chronicle) {
            if (e.day() < minDay) continue;
            if (news.size() < 6) {
                news.add(new NewsRow(e.day(), e.text()));
            }
            Integer prio = HEADLINE_PRIORITY.get(e.kind());
            if (prio != null && prio > bestPriority) {
                bestPriority = prio;
                bestEntry = e;
            }
        }

        String headlineKind;
        Component headlineTown = s.displayName();
        Component headlinePerson;
        Component headlineThing;
        if (bestEntry != null) {
            headlineKind = bestEntry.kind();
            Ballad resolved = Songbook.fromChronicle(s, bestEntry, displayDay);
            headlinePerson = resolved.person();
            headlineThing = resolved.thing();
            if (ChronicleEntry.KIND_CONTEST.equals(headlineKind) && !bestEntry.subject().isBlank()) {
                headlineTown = headlinePerson;
            }
        } else {
            headlineKind = "quiet";
            headlinePerson = headlineTown;
            headlineThing = headlineTown;
        }

        Component balladTitle = Component.empty();
        for (Ballad b : s.ballads) {
            if (b.day() >= minDay) {
                balladTitle = b.title();
                break;
            }
        }

        // 2. Gossip at the well (2-3 rows, distinct resident pairs, social-system priority)
        List<GossipRow> gossip = buildGossip(level, s, number);

        // 3. Notices (up to 4)
        List<AdRow> ads = buildAds(level, s);

        // 4. Almanac
        Almanac almanac = buildAlmanac(level);

        var server = level.getServer();
        var ranking = io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.get(server).table(server,5);
        var kingdom = io.github.operagtx.hearthholm.town.kingdom.KingdomNews.get(server).recent();
        GazetteIssue issue = new GazetteIssue(
                number, displayDay, headlineKind, headlineTown, headlinePerson, headlineThing,
                balladTitle, List.copyOf(news), List.copyOf(gossip), List.copyOf(ads), almanac, kingdom, ranking);

        s.gazetteIssues.add(0, issue);
        while (s.gazetteIssues.size() > MAX_ISSUES) {
            s.gazetteIssues.removeLast();
        }
        s.lastGazetteDay = displayDay;
        SettlementService.manager(level).setDirty();
        server.getPlayerList().broadcastSystemMessage(io.github.operagtx.hearthholm.town.kingdom.KingdomNews.text(
                "issue", s.displayName(), number), false);
        return issue;
    }

    private static List<GossipRow> buildGossip(ServerLevel level, Settlement s, int issueNumber) {
        List<ResidentRecord> adults = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (!r.family.isChild()) adults.add(r);
        }
        if (adults.size() < 2) return List.of();

        List<GossipRow> rows = new ArrayList<>(3);
        Set<Integer> usedVariants = new HashSet<>();

        // Priority 1: actual quarrel
        for (ResidentRecord r : adults) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity se) || !se.isAlive()) continue;
            if (!se.hasThought("quarrel")) continue;
            ResidentRecord other = findLoadedCounterpart(level, adults, r, a -> se.affinity(a.uuid) < 0);
            if (other == null) other = findDistinct(adults, r, issueNumber);
            if (other != null) {
                rows.add(new GossipRow(1, r.profile.listName(), other.profile.listName()));
                usedVariants.add(1);
                break;
            }
        }

        // Priority 2: active mentorship (notice b1_texts gossip.6: "%2$s teaches %1$s" -> first=pupil, second=mentor)
        for (ResidentRecord r : adults) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity se) || !se.isAlive()) continue;
            if (se.mentorState() == 1 && !se.mentorPartnerName().getString().isBlank()) {
                rows.add(new GossipRow(6, r.profile.listName(), se.mentorPartnerName()));
                usedVariants.add(6);
                break;
            }
        }

        // Priority 3: married couples / close tavern friends
        for (ResidentRecord r : adults) {
            if (r.family.partner() != null) {
                ResidentRecord partner = s.resident(r.family.partner());
                if (partner != null && !partner.uuid.equals(r.uuid)) {
                    rows.add(new GossipRow(0, r.profile.listName(), partner.profile.listName()));
                    usedVariants.add(0);
                    break;
                }
            } else if (level.getEntity(r.uuid) instanceof SettlerEntity se && se.isAlive()) {
                ResidentRecord friend = findLoadedCounterpart(level, adults, r, a -> se.affinity(a.uuid) > Social.FRIEND_AFFINITY);
                if (friend != null) {
                    rows.add(new GossipRow(0, r.profile.listName(), friend.profile.listName()));
                    usedVariants.add(0);
                    break;
                }
            }
        }

        int[] filler = {2, 3, 4, 5, 7, 0, 1, 6};
        int cursor = Math.abs(issueNumber * 3);
        for (int v : filler) {
            if (rows.size() >= 3) break;
            if (!usedVariants.add(v)) continue;
            ResidentRecord a = adults.get(Math.floorMod(cursor++, adults.size()));
            ResidentRecord b = findDistinct(adults, a, cursor++);
            if (b != null) {
                rows.add(new GossipRow(v, a.profile.listName(), b.profile.listName()));
            }
        }
        return rows;
    }

    private static @Nullable ResidentRecord findLoadedCounterpart(ServerLevel level, List<ResidentRecord> adults,
                                                                  ResidentRecord self, java.util.function.Predicate<ResidentRecord> pred) {
        for (ResidentRecord cand : adults) {
            if (!cand.uuid.equals(self.uuid) && pred.test(cand)) return cand;
        }
        return null;
    }

    private static @Nullable ResidentRecord findDistinct(List<ResidentRecord> adults, ResidentRecord avoid, int seed) {
        for (int i = 0; i < adults.size(); i++) {
            ResidentRecord cand = adults.get(Math.floorMod(seed + i, adults.size()));
            if (!cand.uuid.equals(avoid.uuid)) return cand;
        }
        return null;
    }

    private static List<AdRow> buildAds(ServerLevel level, Settlement s) {
        List<AdRow> ads = new ArrayList<>(4);

        // 1. Lacks material status on any craftsman
        for (ResidentRecord r : s.residents) {
            Component st = r.status;
            if (level.getEntity(r.uuid) instanceof SettlerEntity se && se.isAlive()) {
                st = se.status();
            }
            if (st.getContents() instanceof TranslatableContents tc && "status.hearthholm.lacks".equals(tc.getKey())) {
                Object[] args = tc.getArgs();
                Component what = args.length > 0 && args[0] instanceof Component c
                        ? c : Component.literal(args.length > 0 ? String.valueOf(args[0]) : "?");
                ads.add(new AdRow("lacks", r.profile.listName(), what));
                break;
            }
        }

        // 2. Free beds
        if (ads.size() < 4 && s.freeBeds() > 0) {
            ads.add(new AdRow("beds", Component.literal(String.valueOf(s.freeBeds())), Component.empty()));
        }

        // 3. Days until next caravan
        if (ads.size() < 4) {
            long days = s.civic.lastCaravan < 0 ? 0L : Math.max(0L, s.civic.lastCaravan + Caravan.PERIOD - SettlementService.day(level));
            ads.add(new AdRow("caravan", Component.literal(String.valueOf(days)), Component.empty()));
        }

        // 4. Trade goods available in warehouse
        if (ads.size() < 4) {
            List<Container> storage = Storage.resolve(level, s.storagePositions());
            List<Component> stockParts = new ArrayList<>();
            for (Item good : new Item[]{ModItems.CARPENTRY_GOODS, ModItems.MASONRY_GOODS, ModItems.SMITHY_GOODS,
                    ModItems.WEAVING_GOODS, ModItems.TAILORING_GOODS}) {
                if (good == null) continue;
                int count = Storage.count(storage, st -> st.is(good));
                if (count > 0) {
                    stockParts.add(Component.literal(count + "× ").append(new ItemStack(good).getHoverName()));
                }
            }
            if (!stockParts.isEmpty()) {
                MutableComponent combined = stockParts.getFirst().copy();
                for (int i = 1; i < stockParts.size() && i < 3; i++) {
                    combined.append(", ").append(stockParts.get(i));
                }
                ads.add(new AdRow("goods", combined, Component.empty()));
            }
        }

        // 5. Personal request from a resident
        if (ads.size() < 4) {
            for (ResidentRecord r : s.residents) {
                if (level.getEntity(r.uuid) instanceof SettlerEntity se && se.isAlive()) {
                    PersonalRequest req = se.personalRequest();
                    if (req != null) {
                        PersonalRequestCatalog.Spec spec = PersonalRequestCatalog.byId(req.id());
                        if (spec != null) {
                            ads.add(new AdRow("request", r.profile.listName(), spec.title()));
                            break;
                        }
                    }
                }
            }
        }

        return ads;
    }

    private static Almanac buildAlmanac(ServerLevel level) {
        Seasons.Season season = Seasons.season(level);
        int sDay = Seasons.dayOfSeason(level);
        int sLen = Seasons.lengthDays();
        int festDay = Festivals.festivalDayOfSeason();
        String festKey;
        int festDays;
        if (sDay <= festDay) {
            festKey = "festival.hearthholm." + Festivals.Type.of(season).key;
            festDays = festDay - sDay;
        } else {
            Seasons.Season next = Seasons.Season.byOrdinal(season.ordinal() + 1);
            festKey = "festival.hearthholm." + Festivals.Type.of(next).key;
            festDays = (sLen - sDay) + festDay;
        }
        String weather;
        if (season == Seasons.Season.WINTER && (level.isRaining() || level.isThundering())) {
            weather = "snow";
        } else if (level.isRaining() || level.isThundering()) {
            weather = "rain";
        } else {
            weather = "clear";
        }
        return new Almanac(season.ordinal(), sDay, sLen, festKey, festDays, weather);
    }

    public static void open(ServerPlayer player, BlockPos pos) {
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 64.0) return;
        if (!(player.level() instanceof ServerLevel sl)) return;
        Settlement s = SettlementService.manager(sl).at(sl.dimension(), pos);
        if (s == null) return;
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenGazette(pos.immutable(), s.displayName(), List.copyOf(s.gazetteIssues)));
    }
}
