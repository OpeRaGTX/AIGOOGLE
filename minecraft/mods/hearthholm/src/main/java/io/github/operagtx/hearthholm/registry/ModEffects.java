package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.combat.EnsnaredEffect;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;

/** R6: the mod's mob effects. */
public final class ModEffects {
    /** Held by an iron trap: cannot move, jump or strike. */
    public static Holder<MobEffect> ENSNARED, RALLIED;

    private ModEffects() {}

    public static void init() {
        RALLIED = Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT, Hearthholm.id("rallied"), new io.github.operagtx.hearthholm.skills.RalliedEffect());
        ENSNARED = Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT, Hearthholm.id("ensnared"), new EnsnaredEffect());
    }
}
