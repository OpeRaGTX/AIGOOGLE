package io.github.operagtx.hearthholm.town.protect;

import com.mojang.brigadier.CommandDispatcher;
import io.github.operagtx.hearthholm.settlement.Civic;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * PROT1: {@code /hearthholm guest add|remove <player>} and {@code /hearthholm guest list} - for the founder and the
 * co-owners of the town they stand in (or of their only town). No operator rights needed.
 */
public final class GuestCommands {
    private GuestCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("hearthholm").then(Commands.literal("guest")
                .then(Commands.literal("add").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> add(c.getSource(), EntityArgument.getPlayer(c, "player")))))
                .then(Commands.literal("remove").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> remove(c.getSource(), EntityArgument.getPlayer(c, "player")))))
                .then(Commands.literal("list").executes(c -> list(c.getSource())))));
    }

    /** The town the command's player manages: the one they stand in, else their only one. */
    static @Nullable Settlement townOf(ServerPlayer p) {
        SettlementManager m = SettlementManager.get(p.level().getServer());
        Settlement here = m.at(p.level().dimension(), p.blockPosition());
        if (here != null && manages(here, p)) return here;
        Settlement only = null;
        for (Settlement s : m.all()) {
            if (!manages(s, p)) continue;
            if (only != null) return null;
            only = s;
        }
        return only;
    }

    private static boolean manages(Settlement s, ServerPlayer p) {
        if (p.getUUID().equals(s.owner)) return true;
        for (Civic.CoOwner c : s.civic.coOwners) if (c.id().equals(p.getUUID())) return true;
        return false;
    }

    private static void say(CommandSourceStack src, String key, ChatFormatting style, Object... args) {
        src.sendSuccess(() -> Component.translatable("command.hearthholm.guest." + key, args).withStyle(style), false);
    }

    private static @Nullable Settlement town(CommandSourceStack src) {
        if (!(src.getEntity() instanceof ServerPlayer p)) { say(src, "no_town", ChatFormatting.RED); return null; }
        Settlement s = townOf(p);
        if (s == null) say(src, "no_town", ChatFormatting.RED);
        return s;
    }

    static int add(CommandSourceStack src, ServerPlayer target) {
        Settlement s = town(src);
        if (s == null) return 0;
        boolean ok = Guests.get(src.getServer()).add(s.id, target.getUUID(), target.getGameProfile().name());
        say(src, ok ? "added" : "already", ok ? ChatFormatting.GREEN : ChatFormatting.GRAY, target.getGameProfile().name(), s.displayName());
        if (ok) target.sendSystemMessage(Component.translatable("command.hearthholm.guest.you_added", s.displayName()).withStyle(ChatFormatting.GREEN));
        return ok ? 1 : 0;
    }

    static int remove(CommandSourceStack src, ServerPlayer target) {
        Settlement s = town(src);
        if (s == null) return 0;
        boolean ok = Guests.get(src.getServer()).remove(s.id, target.getUUID());
        say(src, ok ? "removed" : "not_guest", ok ? ChatFormatting.GREEN : ChatFormatting.GRAY, target.getGameProfile().name(), s.displayName());
        return ok ? 1 : 0;
    }

    static int list(CommandSourceStack src) {
        Settlement s = town(src);
        if (s == null) return 0;
        var g = Guests.get(src.getServer()).of(s.id);
        say(src, "list", ChatFormatting.GOLD, s.displayName(), g.isEmpty() ? "-" : String.join(", ", g.values()));
        return g.size();
    }
}
