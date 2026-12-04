package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.world.item.Item;
public final class CitySkills {
    private CitySkills() {}
    public static boolean payBlock(SettlerEntity e,Item cost) {
        if (Perks.active(e,"builder_thrift") && e.getRandom().nextInt(100) < Balance.BUILDER_THRIFT_PERCENT) return e.hasItem(cost);
        return e.takeItem(cost,1);
    }
    public static int delay(SettlerEntity e,int ticks) {
        return Perks.active(e,"builder_fast") ? Math.max(1,ticks*100/(100+Balance.BUILDER_FAST_PERCENT)) : ticks;
    }
}
