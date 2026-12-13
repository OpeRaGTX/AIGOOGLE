package io.github.operagtx.hearthholm.town.auction;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.world.village.VillageTrade;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

public final class TreasuryCommands {
    private TreasuryCommands() {}

    public static void init() {
        HhEvents.COMMANDS.register((dispatcher, ctx, env) -> {
            var treasurer = Commands.literal("treasurer");
            for (boolean add : new boolean[]{true, false}) {
                treasurer.then(Commands.literal(add ? "add" : "remove")
                        .then(Commands.argument("player", EntityArgument.player()).executes(c -> {
                            var target = EntityArgument.getPlayer(c, "player");
                            StateTreasury.get(c.getSource().getServer()).appoint(target.getUUID(), add);
                            c.getSource().sendSuccess(() -> Component.translatable(add
                                    ? "command.hearthholm.treasury.add" : "command.hearthholm.treasury.remove", target.getName()), true);
                            return 1;
                        })));
            }
            dispatcher.register(Commands.literal("hearthholm").then(Commands.literal("treasury")
                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .then(treasurer)
                    .then(Commands.literal("give").executes(c -> {
                        var p = c.getSource().getPlayerOrException();
                        VillageTrade.giveStack(p, p.level(), new ItemStack(ModBlocks.STATE_TREASURY));
                        return 1;
                    }))
                    .then(Commands.literal("withdraw").then(Commands.argument("n", IntegerArgumentType.integer(1)).executes(c -> {
                        var p = c.getSource().getPlayerOrException();
                        if (StateTreasury.transfer(p, false, IntegerArgumentType.getInteger(c, "n"))) return 1;
                        c.getSource().sendFailure(Component.translatable("gui.hearthholm.treasury.denied"));
                        return 0;
                    })))
                    .then(Commands.literal("take").then(Commands.argument("n", IntegerArgumentType.integer(1, StateTreasury.MAX_TAKE)).executes(c -> {
                        var p = c.getSource().getPlayerOrException();   // TRS2: marks straight into the inventory
                        int n = IntegerArgumentType.getInteger(c, "n");
                        if (StateTreasury.take(p, n)) {
                            c.getSource().sendSuccess(() -> Component.translatable("gui.hearthholm.treasury.taken", n), false);
                            return 1;
                        }
                        c.getSource().sendFailure(Component.translatable("gui.hearthholm.treasury.denied"));
                        return 0;
                    })))
                    .then(Commands.literal("info").executes(c -> {
                        var t = StateTreasury.get(c.getSource().getServer());
                        c.getSource().sendSuccess(() -> Component.translatable("gui.hearthholm.treasury.info",
                                t.balance(), t.incomeToday(), t.incomeSeason()), false);
                        return 1;
                    }))));
        });
    }
}
