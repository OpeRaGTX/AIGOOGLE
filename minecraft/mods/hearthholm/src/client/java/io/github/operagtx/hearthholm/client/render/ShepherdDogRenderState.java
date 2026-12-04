package io.github.operagtx.hearthholm.client.render;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/** R7 (art by Claude): what the herder's shepherd dog model needs - sitting or not, a catch in its mouth or not. */
public class ShepherdDogRenderState extends LivingEntityRenderState {
    public boolean sitting;
    public boolean carrying;
}
