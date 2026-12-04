package io.github.operagtx.hearthholm.client.render;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/** R6: what the stone golem model needs: crumbled or not, how full the back basket is, the arm swing. */
public class StoneGolemRenderState extends LivingEntityRenderState {
    public boolean dormant;
    public int load;
    public float attackTicksRemaining;
}
