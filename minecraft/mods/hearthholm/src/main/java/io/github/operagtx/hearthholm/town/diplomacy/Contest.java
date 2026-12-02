package io.github.operagtx.hearthholm.town.diplomacy;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;

import java.util.*;

/**
 * Wave V1: weekly town contest across connected components of towns that are at least acquainted.
 */
public final class Contest {
    public static final String[] CATEGORIES = {"fish", "harvest", "built", "renown"};
    public static final int DAYS_PER_WEEK = 7;
    public static final int MAX_HISTORY = 4;

    public record Row(int place, UUID townId, Component townName, int score) {}

    public record LiveBoard(boolean active, int category, int daysLeft, List<Row> rows, List<ContestResult> history) {}

    private Contest() {}

    public static int categoryForWeek(long week) {
        return Math.floorMod((int) week, CATEGORIES.length);
    }

    public static String categoryKey(int cat) {
        return CATEGORIES[Math.floorMod(cat, CATEGORIES.length)];
    }

    public static Component categoryLabel(int cat) {
        return Component.translatable("gui.hearthholm.contest." + categoryKey(cat));
    }

    public static int currentMetric(Settlement s, int category) {
        return switch (Math.floorMod(category, CATEGORIES.length)) {
            case 0 -> s.stats.getOrDefault("fish", 0);
            case 1 -> s.stats.getOrDefault("crops", 0);
            case 2 -> s.builtStructures.size();
            case 3 -> s.renown;
            default -> 0;
        };
    }

    /** Called daily from {@link Diplomacy#tickDaily}; initializes baselines and resolves finished weeks. */
    public static void tickDaily(MinecraftServer server, long day) {
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        ContestState cs = state.contest;
        long week = Math.floorDiv(Math.max(0L, day), DAYS_PER_WEEK);

        if (cs.weekNumber < 0L) {
            cs.weekNumber = week;
            cs.category = categoryForWeek(week);
            refreshBaselines(mgr, cs);
            state.setDirty();
            return;
        }

        if (week > cs.weekNumber) {
            resolveFinishedWeek(server, state, mgr, cs, day);
            cs.weekNumber = week;
            cs.category = categoryForWeek(week);
            cs.baselines.clear();
            refreshBaselines(mgr, cs);
            state.setDirty();
            return;
        }

        boolean added = false;
        for (Settlement s : mgr.all()) {
            if (!cs.baselines.containsKey(s.id)) {
                cs.baselines.put(s.id, currentMetric(s, cs.category));
                added = true;
            }
        }
        if (added) state.setDirty();
    }

    /** Test & internal helper: captures current metrics as start-of-week baselines for the given day's week. */
    public static void ensureWeekInitialized(MinecraftServer server, long day) {
        DiplomacyState state = DiplomacyState.get(server);
        ContestState cs = state.contest;
        long week = Math.floorDiv(Math.max(0L, day), DAYS_PER_WEEK);
        cs.weekNumber = week;
        cs.category = categoryForWeek(week);
        refreshBaselines(SettlementManager.get(server), cs);
        state.setDirty();
    }

    private static void refreshBaselines(SettlementManager mgr, ContestState cs) {
        for (Settlement s : mgr.all()) {
            cs.baselines.put(s.id, currentMetric(s, cs.category));
        }
    }

    private static void resolveFinishedWeek(MinecraftServer server, DiplomacyState state, SettlementManager mgr,
                                            ContestState cs, long day) {
        List<List<Settlement>> components = connectedComponents(server, mgr, state);
        if (components.isEmpty()) return;

        int cat = cs.category;
        long finishedWeekDisplay = cs.weekNumber + 1L;
        Component catLabel = categoryLabel(cat);

        for (List<Settlement> comp : components) {
            if (comp.size() < 2) continue;
            List<Settlement> sorted = new ArrayList<>(comp);
            Map<UUID, Integer> gains = new HashMap<>();
            int maxGain = 0;
            for (Settlement s : sorted) {
                int base = cs.baselines.getOrDefault(s.id, 0);
                int gain = Math.max(0, currentMetric(s, cat) - base);
                gains.put(s.id, gain);
                if (gain > maxGain) maxGain = gain;
            }
            if (maxGain <= 0) continue;   // spec §6.2: zero gain everywhere -> no results

            sorted.sort(Comparator.comparingInt((Settlement s) -> -gains.getOrDefault(s.id, 0))
                    .thenComparing(s -> s.displayName().getString()));

            List<String> winnerNames = new ArrayList<>();
            for (Settlement s : sorted) {
                if (gains.getOrDefault(s.id, 0) == maxGain) {
                    winnerNames.add(s.displayName().getString());
                }
            }
            String primaryWinner = winnerNames.isEmpty() ? "" : String.join(", ", winnerNames);

            int place = 0;
            int prevScore = Integer.MIN_VALUE;
            int idx = 0;
            for (Settlement s : sorted) {
                idx++;
                int score = gains.getOrDefault(s.id, 0);
                if (score != prevScore) {
                    place = idx;
                    prevScore = score;
                }
                ServerLevel sl = server.getLevel(s.dimension);
                boolean winner = score == maxGain;
                if (winner) {
                    s.addRenown(Balance.V1_CONTEST_RENOWN);
                    ItemStack banner = makeTrophyBanner(server, catLabel, finishedWeekDisplay);
                    if (sl != null && sl.isLoaded(s.center)) {
                        List<Container> storage = Storage.resolve(sl, s.storagePositions());
                        ItemStack rem = storage.isEmpty() ? banner : Storage.insert(storage, banner);
                        if (!rem.isEmpty()) {
                            sl.addFreshEntity(new ItemEntity(sl, s.center.getX() + 0.5, s.center.getY() + 1.0, s.center.getZ() + 0.5, rem));
                        }
                        Fx.levelUp(sl, s.center, false);
                        sl.playSound(null, s.center, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.NEUTRAL, 0.9f, 1.1f);
                        SettlementService.notify(sl, s, Component.translatable("message.hearthholm.contest_won",
                                catLabel, score).withStyle(ChatFormatting.GOLD));
                    }
                } else if (sl != null && sl.isLoaded(s.center)) {
                    SettlementService.notify(sl, s, Component.translatable("message.hearthholm.contest_result",
                            place, catLabel, primaryWinner).withStyle(ChatFormatting.AQUA));
                }

                Component chText = Component.translatable("chronicle.hearthholm.contest", place, catLabel);
                ServerLevel recLevel = sl != null ? sl : server.overworld();
                if (recLevel != null) {
                    Memorials.recordEvent(recLevel, s, ChronicleEntry.KIND_CONTEST, chText, null,
                            primaryWinner, "gui.hearthholm.contest." + categoryKey(cat));
                }
            }

            cs.history.add(0, new ContestResult(finishedWeekDisplay, cat, List.copyOf(winnerNames), maxGain));
            while (cs.history.size() > MAX_HISTORY) {
                cs.history.removeLast();
            }
        }
        mgr.setDirty();
    }

    public static ItemStack makeTrophyBanner(MinecraftServer server, Component categoryLabel, long weekDisplay) {
        ItemStack banner = new ItemStack(Items.BANNER.yellow(), 1);
        banner.set(DataComponents.ITEM_NAME,
                Component.translatable("item.hearthholm.contest_banner_name", categoryLabel, weekDisplay)
                        .withStyle(ChatFormatting.GOLD));
        var reg = server.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        List<BannerPatternLayers.Layer> layers = new ArrayList<>();
        reg.get(BannerPatterns.BORDER).ifPresent(p -> layers.add(new BannerPatternLayers.Layer(p, DyeColor.BLUE)));
        reg.get(BannerPatterns.GLOBE).ifPresent(p -> layers.add(new BannerPatternLayers.Layer(p, DyeColor.ORANGE)));
        if (!layers.isEmpty()) {
            banner.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(List.copyOf(layers)));
        }
        return banner;
    }

    public static List<List<Settlement>> connectedComponents(MinecraftServer server, SettlementManager mgr, DiplomacyState state) {
        Map<UUID, Set<UUID>> adj = new HashMap<>();
        for (Pact p : state.pacts) {
            if (p.level() < Diplomacy.ACQUAINTED) continue;
            Settlement a = mgr.byId(p.a());
            Settlement b = mgr.byId(p.b());
            if (a == null || b == null || a.owner.equals(b.owner)) continue;
            adj.computeIfAbsent(a.id, k -> new HashSet<>()).add(b.id);
            adj.computeIfAbsent(b.id, k -> new HashSet<>()).add(a.id);
        }
        List<List<Settlement>> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (UUID start : adj.keySet()) {
            if (!seen.add(start)) continue;
            List<Settlement> comp = new ArrayList<>();
            Deque<UUID> queue = new ArrayDeque<>();
            queue.add(start);
            while (!queue.isEmpty()) {
                UUID id = queue.poll();
                Settlement st = mgr.byId(id);
                if (st != null) comp.add(st);
                for (UUID nb : adj.getOrDefault(id, Set.of())) {
                    if (seen.add(nb)) queue.add(nb);
                }
            }
            if (comp.size() >= 2) out.add(comp);
        }
        return out;
    }

    public static LiveBoard boardFor(MinecraftServer server, Settlement viewer, long day) {
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        ContestState cs = state.contest;
        long curWeek = cs.weekNumber >= 0L ? cs.weekNumber : Math.floorDiv(Math.max(0L, day), DAYS_PER_WEEK);
        int cat = cs.weekNumber >= 0L ? cs.category : categoryForWeek(curWeek);
        long dayInWeek = Math.floorMod(Math.max(0L, day), DAYS_PER_WEEK);
        int daysLeft = (int) Math.max(1L, DAYS_PER_WEEK - dayInWeek);

        List<Settlement> comp = List.of();
        for (List<Settlement> c : connectedComponents(server, mgr, state)) {
            for (Settlement s : c) {
                if (s.id.equals(viewer.id)) {
                    comp = c;
                    break;
                }
            }
            if (!comp.isEmpty()) break;
        }
        if (comp.isEmpty()) {
            return new LiveBoard(false, cat, daysLeft, List.of(), List.copyOf(cs.history));
        }

        List<Settlement> sorted = new ArrayList<>(comp);
        Map<UUID, Integer> scores = new HashMap<>();
        for (Settlement s : sorted) {
            int base = cs.baselines.getOrDefault(s.id, 0);
            scores.put(s.id, Math.max(0, currentMetric(s, cat) - base));
        }
        sorted.sort(Comparator.comparingInt((Settlement s) -> -scores.getOrDefault(s.id, 0))
                .thenComparing(s -> s.displayName().getString()));

        List<Row> rows = new ArrayList<>(sorted.size());
        int place = 0;
        int prev = Integer.MIN_VALUE;
        int idx = 0;
        for (Settlement s : sorted) {
            idx++;
            int sc = scores.getOrDefault(s.id, 0);
            if (sc != prev) {
                place = idx;
                prev = sc;
            }
            rows.add(new Row(place, s.id, s.displayName(), sc));
        }
        return new LiveBoard(true, cat, daysLeft, List.copyOf(rows), List.copyOf(cs.history));
    }
}
