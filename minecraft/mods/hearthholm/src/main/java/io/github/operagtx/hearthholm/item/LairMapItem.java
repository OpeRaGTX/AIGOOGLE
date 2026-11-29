package io.github.operagtx.hearthholm.item;

import io.github.operagtx.hearthholm.quest.StoryUi;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Wave N6: the lair map brought by the ash scar expedition; use it to see the direction and distance of the Ash Chieftain's lair. */
public class LairMapItem extends StoryItem {
    public LairMapItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        if (player.getCooldowns().isOnCooldown(player.getItemInHand(hand))) return InteractionResult.FAIL;
        player.getCooldowns().addCooldown(player.getItemInHand(hand), 40);
        StoryUi.useMap(sp, sl);
        return InteractionResult.SUCCESS;
    }
}
