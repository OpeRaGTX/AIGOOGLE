package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Fx;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.item.ItemStack;
import java.util.function.Predicate;

public final class PerkShop {
    private PerkShop() {}
    private static final Predicate<ItemStack> MARK = st -> st.is(ModItems.HEARTH_MARK);

    public static boolean buy(ServerPlayer player, SettlerEntity e, String id) {
        Settlement town = e.settlement();
        if (town == null || !SettlementService.canManage(player, town) || !e.isAdult() || e.isRetired()) return false;
        var row = Perks.forProfession(e.professionId());
        if (!row.contains(id) || Perks.owned(e, id)) return false;
        if (e.level(e.professionId()) < Perks.tierOf(id)) {
            SettlementService.say(player, "perk_need_level", e.getName(), Perks.tierOf(id));
            return false;
        }
        if (!id.equals(row.getFirst()) && !Perks.owned(e, row.getFirst())) {
            player.sendSystemMessage(Component.translatable("gui.hearthholm.perk_needs_prev"));
            return false;
        }
        var level = player.level();
        var stock = Storage.resolve(level, town.storagePositions()).stream().distinct().toList();
        int price = Perks.cost(id), found = Storage.count(stock, MARK);
        if (found < price) {
            SettlementService.say(player, "perk_need_marks", price, found);
            return false;
        }
        // take combines only identical components; named marks can occupy separate stacks.
        for (int unpaid = price; unpaid > 0;) unpaid -= Storage.take(stock, MARK, unpaid).getCount();
        e.perks.add(id);
        if (id.equals("herder_hunter")) Hunting.adopt(e,level);
        e.syncRecord();
        e.refreshCombatStats();
        e.addThought("proud", Balance.MOOD_PROUD, 24000);
        town.stats.merge("perks_bought", 1, Integer::sum);
        SettlementService.manager(level).setDirty();
        Fx.levelUp(level, e.blockPosition(), false);
        level.playSound(null, e.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.8f, 1f);
        SettlementService.say(player, "perk_bought", e.getName(), Perks.label(id));
        return true;
    }

    public static void ready(SettlerEntity e, int before, int after) {
        for (String id : Perks.forProfession(e.professionId())) {
            int tier = Perks.tierOf(id);
            if (before < tier && tier <= after && !Perks.owned(e, id))
                SettlementService.notifyOwner(e, Component.translatable("message.hearthholm.perk_ready",
                        e.getName(), Perks.label(id), Perks.cost(id)));
        }
    }
}
