package io.github.operagtx.hearthholm.town.path;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.network.Net;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.UUID;

/**
 * NEW1: the founder's path - seven first steps a newcomer takes on the server, in any order. Each step pays marks from the
 * state treasury (when it can) and always an item; the whole path pays a bonus. The chronicle is handed out on the first
 * login, once per player.
 */
public final class FounderPath extends SavedData {
    public static final int FOUND = 0, HIRE = 1, STAKE = 2, AUCTION = 3, CONTRACT = 4, TOURNEY = 5, GOAL = 6, STEPS = 7;
    public static final int ALL = (1 << STEPS) - 1;
    /** QST1: deeds that are no path step but can be the task of the day. */
    public static final int BUY = 10;
    /** Kinds of the task of the day (deed ids); GOAL only while a kingdom task runs. */
    static final int[] DAILY = {HIRE, AUCTION, CONTRACT, BUY, GOAL};
    /** Tests move the calendar with this. */
    public static long dayOffset;
    public static final Codec<FounderPath> CODEC = CompoundTag.CODEC.xmap(FounderPath::new, p -> p.data.copy());
    private static final SavedDataType<FounderPath> TYPE = new SavedDataType<>(Hearthholm.id("founder_path"),
            () -> new FounderPath(new CompoundTag()), CODEC, DataFixTypes.LEVEL);
    private final CompoundTag data;

    private FounderPath(CompoundTag data) { this.data = data; }

    public static FounderPath get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    private CompoundTag row(UUID id) {
        String key = id.toString();
        if (!data.contains(key)) data.put(key, new CompoundTag());
        return data.getCompoundOrEmpty(key);
    }

    public int done(UUID id) { return data.getCompoundOrEmpty(id.toString()).getIntOr("done", 0); }

    /** The item every step gives (marks come on top, from the treasury). */
    public static ItemStack reward(int step) {
        return switch (step) {
            case FOUND -> new ItemStack(Items.BREAD, 16);
            case HIRE -> new ItemStack(Items.BED.white());
            case STAKE -> new ItemStack(Items.OAK_LOG, 16);
            case AUCTION -> new ItemStack(Items.IRON_INGOT, 4);
            case CONTRACT -> new ItemStack(Items.GOLD_INGOT, 3);
            case TOURNEY -> new ItemStack(Items.SHIELD);
            case GOAL -> new ItemStack(Items.DIAMOND);
            default -> new ItemStack(Items.DIAMOND, 2);
        };
    }

    public static long today() { return java.time.LocalDate.now().toEpochDay() + dayOffset; }

    /** The player's task of the day (a deed id), rolled once per real day. */
    public int daily(MinecraftServer server, UUID id) {
        var row = row(id);
        long today = today();
        if (row.getLongOr("dday", -1) != today) {
            boolean goal = io.github.operagtx.hearthholm.town.orders.KingdomGoal.get(server).active();
            var rnd = new java.util.Random(id.getMostSignificantBits() ^ id.getLeastSignificantBits() ^ today * 31);
            int kind = DAILY[rnd.nextInt(goal ? DAILY.length : DAILY.length - 1)];
            row.putLong("dday", today);
            row.putInt("dkind", kind);
            row.putBoolean("ddone", false);
            setDirty();
        }
        return row.getIntOr("dkind", HIRE);
    }

    public boolean dailyDone(UUID id) { return data.getCompoundOrEmpty(id.toString()).getBooleanOr("ddone", false); }

    /** The task of the day's item when the treasury cannot pay. */
    public static ItemStack dailyItem() { return new ItemStack(Items.IRON_INGOT, 3); }

    /** A deed: ticks the path step (if it is one) and the task of the day (if it is today's). */
    public static void did(ServerPlayer p, int deed) {
        var server = p.level().getServer();
        var path = get(server);
        if (path.daily(server, p.getUUID()) == deed && !path.dailyDone(p.getUUID())) {
            path.row(p.getUUID()).putBoolean("ddone", true);
            path.setDirty();
            long marks = ServerConfig.dailyMarks > 0 && StateTreasury.pay(server, p.getUUID(), ServerConfig.dailyMarks, "daily_task")
                    ? ServerConfig.dailyMarks : 0;
            if (marks == 0) {
                ItemStack item = dailyItem();
                if (!p.getInventory().add(item)) p.spawnAtLocation((ServerLevel) p.level(), item);
            }
            var home = io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.home(server, p.getUUID());
            if (home != null && ServerConfig.dailyPoints > 0)
                io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.get(server).add(server, home, "events", ServerConfig.dailyPoints);
            p.sendSystemMessage(Component.translatable("daily.hearthholm.done", Component.translatable("daily.hearthholm.kind" + deed))
                    .withStyle(ChatFormatting.GOLD));
            Net.send(p, new Payloads.PathView(path.done(p.getUUID()), DAILY_TOAST, marks, deed, true));
        }
        if (deed < STEPS) done(p, deed);
    }

    /** PathView.fresh of the task-of-the-day toast. */
    public static final int DAILY_TOAST = 100;

    /** Marks a step done for the player and pays its reward; a step done before is ignored. */
    public static void done(ServerPlayer p, int step) {
        if (step < 0 || step >= STEPS) return;
        var server = p.level().getServer();
        var path = get(server);
        var row = path.row(p.getUUID());
        int mask = row.getIntOr("done", 0);
        if ((mask & 1 << step) != 0) return;
        mask |= 1 << step;
        row.putInt("done", mask);
        path.setDirty();
        long marks = pay(p, step, ServerConfig.pathStepMarks);
        Net.send(p, view(p, step, marks));
        p.sendSystemMessage(Component.translatable("path.hearthholm.done", Component.translatable("path.hearthholm.step" + step))
                .withStyle(ChatFormatting.GOLD));
        if (mask == ALL) {
            long bonus = pay(p, STEPS, ServerConfig.pathBonusMarks);
            Net.send(p, view(p, STEPS, bonus));
            p.sendSystemMessage(Component.translatable("path.hearthholm.complete").withStyle(ChatFormatting.GOLD));
        }
    }

    private static long pay(ServerPlayer p, int step, long marks) {
        ItemStack item = reward(step);
        if (!p.getInventory().add(item)) p.spawnAtLocation((ServerLevel) p.level(), item);
        return marks > 0 && StateTreasury.pay(p.level().getServer(), p.getUUID(), marks, "founder_path") ? marks : 0;
    }

    public static Payloads.PathView view(ServerPlayer p, int fresh, long marks) {
        var server = p.level().getServer();
        var path = get(server);
        int daily = path.daily(server, p.getUUID());
        return new Payloads.PathView(path.done(p.getUUID()), fresh, marks, daily, path.dailyDone(p.getUUID()));
    }

    /** Hands the chronicle out once per player; true when it was given now. */
    public static boolean giveBook(ServerPlayer p) {
        var path = get(p.level().getServer());
        var row = path.row(p.getUUID());
        if (row.getBooleanOr("book", false)) return false;
        row.putBoolean("book", true);
        path.setDirty();
        ItemStack book = new ItemStack(ModItems.FOUNDERS_CHRONICLE);
        if (!p.getInventory().add(book)) p.spawnAtLocation((ServerLevel) p.level(), book);
        p.sendSystemMessage(Component.translatable("message.hearthholm.guide_given").withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** Operator reset, for tests and for a player who wants to walk the path again (book included). */
    public void reset(UUID id) {
        data.remove(id.toString());
        setDirty();
    }

    public static void init() {
        HhEvents.PLAYER_JOIN.register(p -> {
            giveBook(p);
            Net.send(p, view(p, -1, 0));
            var path = get(p.level().getServer());
            int daily = path.daily(p.level().getServer(), p.getUUID());
            if (!path.dailyDone(p.getUUID())) p.sendSystemMessage(Component.translatable("daily.hearthholm.today",
                    Component.translatable("daily.hearthholm.kind" + daily)).withStyle(ChatFormatting.YELLOW));
        });
        HhEvents.COMMANDS.register((d, ctx, env) -> d.register(Commands.literal("hearthholm")
                .then(Commands.literal("path").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("reset").then(Commands.argument("player", EntityArgument.player()).executes(c -> {
                            var p = EntityArgument.getPlayer(c, "player");
                            get(c.getSource().getServer()).reset(p.getUUID());
                            Net.send(p, view(p, -1, 0));
                            c.getSource().sendSuccess(() -> Component.translatable("path.hearthholm.reset", p.getDisplayName()), true);
                            return 1;
                        }))))));
    }
}
