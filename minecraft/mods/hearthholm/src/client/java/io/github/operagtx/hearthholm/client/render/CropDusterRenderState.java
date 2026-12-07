package io.github.operagtx.hearthholm.client.render;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/** W1: pitch and roll of the crop duster (degrees) and the propeller angle (radians). */
public class CropDusterRenderState extends LivingEntityRenderState {
    public float pitch, roll, propeller;
}
