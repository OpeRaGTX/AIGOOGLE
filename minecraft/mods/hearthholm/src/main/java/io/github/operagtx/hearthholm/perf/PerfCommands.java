package io.github.operagtx.hearthholm.perf;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.operagtx.hearthholm.settlement.Dormancy;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * PERF1, operator commands (level 2):
 * <ul>
 *   <li>{@code /hearthholm perf} - the busiest towns: settler ms per tick, residents, awake or asleep, path searches per
 *       second, failed and cached searches, waits for the path budget;</li>
 *   <li>{@code /hearthholm perf <town>} - the same per profession;</li>
 *   <li>{@code /hearthholm limits [key value]} - shows or changes {@link ServerConfig} live (written to the config).</li>
 * </ul>
 */
public final class PerfCommands {
    private PerfCommands() {}

    public static void init() {
        io.github.operagtx.hearthholm.platform.HhEvents.COMMANDS.register((d, ctx, env) -> register(d));
        io.github.operagtx.hearthholm.platform.HhEvents.SERVER_TICK_END.register(server -> {
            PathStats.serverTick(server.getTickCount());
            if (server.getTickCount() % 1200 == 0 && server.overworld() != null) Reservations.sweep(server.overworld().getGameTime());   // PERF2
        });
        io.github.operagtx.hearthholm.platform.HhEvents.SERVER_STOPPED.register(server -> {
            PathStats.reset();
            Reservations.reset();
        });
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("hearthholm")
                .then(Commands.literal("perf").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> perf(c.getSource()))
                        .then(Commands.argument("town", StringArgumentType.greedyString())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        SettlementManager.get(c.getSource().getServer()).all().stream().map(s -> s.displayName().getString()), b))
                                .executes(c -> perfTown(c.getSource(), StringArgumentType.getString(c, "town")))))
                .then(Commands.literal("limits").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> limits(c.getSource()))
                        .then(Commands.argument("key", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(ServerConfig.KEYS, b))
                                .then(Commands.argument("value", IntegerArgumentType.integer(0))
                                        .executes(c -> setLimit(c.getSource(), StringArgumentType.getString(c, "key"),
                                                IntegerArgumentType.getInteger(c, "value")))))));
    }

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void line(CommandSourceStack src, String key, ChatFormatting style, Object... args) {
        src.sendSuccess(() -> Component.translatable("command.hearthholm.perf." + key, args).withStyle(style), false);
    }

    private static int perf(CommandSourceStack src) {
        var server = src.getServer();
        PathStats.Counter g = PathStats.global();
        line(src, "head", ChatFormatting.GOLD, f(server.getAverageTickTimeNanos() / 1e6), f(g.msPerTick()), f(g.settlers()),
                f(g.searchesPerSec()), ServerConfig.pathSearchesPerTick, f(g.meanWait()));
        List<Map.Entry<UUID, PathStats.Town>> rows = new ArrayList<>(PathStats.lastWindow().entrySet());
        rows.sort(Comparator.comparingLong((Map.Entry<UUID, PathStats.Town> e) -> e.getValue().total.tickNanos).reversed());
        SettlementManager m = SettlementManager.get(server);
        int shown = 0;
        for (var e : rows) {
            if (shown++ >= 10) break;
            Settlement s = m.byId(e.getKey());
            PathStats.Counter c = e.getValue().total;
            String name = s == null ? "-" : s.displayName().getString();
            int people = s == null ? (int) Math.round(c.settlers()) : s.residents.size();
            Component state = Component.translatable(s != null && Dormancy.asleep(s) ? "command.hearthholm.perf.asleep" : "command.hearthholm.perf.awake");
            line(src, "town", ChatFormatting.WHITE, name, f(c.msPerTick()), people, state, f(c.searchesPerSec()),
                    c.failed, c.cached, c.waits, f(c.meanWait()));
        }
        for (Settlement s : m.all()) {
            if (Dormancy.asleep(s) && !PathStats.lastWindow().containsKey(s.id)) {
                line(src, "town_asleep", ChatFormatting.GRAY, s.displayName().getString(), s.residents.size());
            }
        }
        if (rows.isEmpty()) line(src, "empty", ChatFormatting.GRAY);
        return rows.size();
    }

    private static int perfTown(CommandSourceStack src, String name) {
        SettlementManager m = SettlementManager.get(src.getServer());
        Settlement s = null;
        for (Settlement t : m.all()) {
            String n = t.displayName().getString();
            if (n.equalsIgnoreCase(name)) { s = t; break; }
            if (s == null && n.toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) s = t;
        }
        if (s == null) {
            line(src, "no_town", ChatFormatting.RED, name);
            return 0;
        }
        PathStats.Town t = PathStats.lastWindow().get(s.id);
        if (t == null) {
            line(src, "town_asleep", ChatFormatting.GRAY, s.displayName().getString(), s.residents.size());
            return 0;
        }
        line(src, "town", ChatFormatting.GOLD, s.displayName().getString(), f(t.total.msPerTick()), s.residents.size(),
                Component.translatable("command.hearthholm.perf.awake"), f(t.total.searchesPerSec()), t.total.failed, t.total.cached,
                t.total.waits, f(t.total.meanWait()));
        List<Map.Entry<String, PathStats.Counter>> rows = new ArrayList<>(t.byProfession.entrySet());
        rows.sort(Comparator.comparingLong((Map.Entry<String, PathStats.Counter> e) -> e.getValue().tickNanos).reversed());
        for (var e : rows) {
            PathStats.Counter c = e.getValue();
            line(src, "prof", ChatFormatting.WHITE, Component.translatable("profession.hearthholm." + e.getKey()), f(c.settlers()),
                    f(c.msPerTick()), f(c.pathNanos / 1e6 / PathStats.WINDOW), f(c.searchesPerSec()), c.failed, c.waits);
        }
        return rows.size();
    }

    private static int limits(CommandSourceStack src) {
        line(src, "limits", ChatFormatting.GOLD);
        for (String k : ServerConfig.KEYS) line(src, "limit", ChatFormatting.WHITE, k, ServerConfig.get(k));
        return ServerConfig.KEYS.length;
    }

    private static int setLimit(CommandSourceStack src, String key, int value) {
        if (!List.of(ServerConfig.KEYS).contains(key)) {
            line(src, "bad_key", ChatFormatting.RED, key);
            return 0;
        }
        int v = ServerConfig.set(key, value);
        ServerConfig.save();
        src.sendSuccess(() -> Component.translatable("command.hearthholm.perf.limit_set", key, v).withStyle(ChatFormatting.GREEN), true);
        return v;
    }
}
