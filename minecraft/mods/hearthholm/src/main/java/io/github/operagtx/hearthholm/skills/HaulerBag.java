package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.attributes.*;

public final class HaulerBag {
    private HaulerBag() {}
    public static SimpleContainer resize(SettlerEntity e, SimpleContainer old) {
        var attr = e.getAttribute(Attributes.MOVEMENT_SPEED);
        var id = Hearthholm.id("hauler_legs");
        if (attr != null) {
            if (Perks.active(e, "hauler_legs")) attr.addOrReplacePermanentModifier(new AttributeModifier(id,
                    Balance.HAULER_SPEED_PERCENT / 100d, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            else attr.removeModifier(id);
        }
        int size = 18 + (Perks.active(e,"hauler_bag") ? Math.clamp(Balance.HAULER_BAG_SLOTS, 0, 36) : 0);
        if (old.getContainerSize() == size) return old;
        var next = new SimpleContainer(size);
        for (var stack : old.removeAllItems()) {
            var rest = next.addItem(stack);
            if (!rest.isEmpty() && e.level() instanceof ServerLevel level) {
                var town = e.settlement();
                if (town != null) rest = Storage.insert(Storage.resolve(level,town.storagePositions()),rest);
                if (!rest.isEmpty()) e.spawnAtLocation(level, rest);
            }
        }
        return next;
    }
}
