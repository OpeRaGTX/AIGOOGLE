package io.github.operagtx.hearthholm.client.render.golem;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Q1: what the golem models need - crumbled, hurt-retreat, swings, the archer's draw, the summon, the throw, the load. */
public class TownGolemRenderState extends LivingEntityRenderState {
    public boolean dormant, retreating, holding, ridden;
    public int level = 1, load;
    public float attack, draw, cast, toss;
    public @Nullable Component bubble;
}
