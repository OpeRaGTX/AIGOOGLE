package io.github.operagtx.hearthholm.client.render;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/** W1: how far the ballista's string is drawn (0 = just fired, 1 = loaded). The aim pitch comes in {@code xRot}. */
public class BallistaRenderState extends LivingEntityRenderState {
    public float drawn = 1f;
}
