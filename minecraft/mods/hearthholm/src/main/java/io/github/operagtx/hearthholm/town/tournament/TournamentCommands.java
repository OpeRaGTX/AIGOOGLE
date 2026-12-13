package io.github.operagtx.hearthholm.town.tournament;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.world.village.VillageTrade;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** TRN1: /hearthholm arena corner 1|2, give, cancel, info (operators) and /hearthholm arena bet a|b <marks> (everyone). */
final class TournamentCommands {
    private TournamentCommands() {}

    static void register() {
        HhEvents.COMMANDS.register((dispatcher, ctx, env) -> dispatcher.register(Commands.literal("hearthholm")
                .then(Commands.literal("arena")
                        .then(Commands.literal("corner").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .then(Commands.argument("n", IntegerArgumentType.integer(1, 2)).executes(c -> {
                                    var p = c.getSource().getPlayerOrException();
                                    Tournament.get(c.getSource().getServer()).corner(p, IntegerArgumentType.getInteger(c, "n"));
                                    return 1;
                                })))
                        .then(Commands.literal("give").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
                            var p = c.getSource().getPlayerOrException();
                            VillageTrade.giveStack(p, p.level(), new ItemStack(ModBlocks.TOURNAMENT_TABLE));
                            return 1;
                        }))
                        .then(Commands.literal("cancel").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
                            Tournament.cancel(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> Tournament.text("cancelled"), true);
                            return 1;
                        }))
                        .then(Commands.literal("info").executes(c -> {
                            var t = Tournament.get(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> TournamentNet.status(c.getSource().getServer(), t), false);
                            return 1;
                        }))
                        .then(Commands.literal("bet").then(Commands.argument("side", StringArgumentType.word())
                                .then(Commands.argument("marks", IntegerArgumentType.integer(1)).executes(c -> {
                                    var p = c.getSource().getPlayerOrException();
                                    String side = StringArgumentType.getString(c, "side").toLowerCase(java.util.Locale.ROOT);
                                    int s = side.equals("a") || side.equals("1") ? Tournament.A : side.equals("b") || side.equals("2") ? Tournament.B : -9;
                                    String err = Tournament.bet(p, s, IntegerArgumentType.getInteger(c, "marks"));
                                    if (err == null) { io.github.operagtx.hearthholm.town.path.FounderPath.did(p, io.github.operagtx.hearthholm.town.path.FounderPath.TOURNEY); c.getSource().sendSuccess(() -> Tournament.text("bet_ok").copy().withStyle(ChatFormatting.GOLD), false); return 1; }
                                    c.getSource().sendFailure(Tournament.text(err));
                                    return 0;
                                })))))));
    }
}
