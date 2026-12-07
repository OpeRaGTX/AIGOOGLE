package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

/**
 * W1 (art by Claude): the ballista - a cross-footed post with an iron turntable, a long stock with two bow arms and a
 * winch, the drawn string and a loaded bolt, and a stool for the shooter behind it. The stock tilts with the aim; the
 * string snaps forward on a shot and is wound back while reloading. Texture 128x64 from {@code tools/gen_w1_tex.py}.
 */
public class BallistaModel extends EntityModel<BallistaRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("ballista"), "main");
    private final ModelPart head, string, bolt;

    public BallistaModel(ModelPart root) {
        super(root);
        head = root.getChild("head");
        string = head.getChild("string");
        bolt = head.getChild("bolt");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        root.addOrReplaceChild("base", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-2, 14, -2, 4, 10, 4)             // post
                        .texOffs(0, 14).addBox(-8, 22, -1.5f, 16, 2, 3)         // cross feet
                        .texOffs(0, 19).addBox(-1.5f, 22, -8, 3, 2, 16)
                        .texOffs(72, 8).addBox(-4, 12, -4, 8, 2, 8)             // turntable
                        .texOffs(72, 0).addBox(-2.5f, 17, 13, 5, 2, 5)          // shooter's stool
                        .texOffs(92, 0).addBox(-1, 19, 14.5f, 2, 5, 2),
                PartPose.ZERO);
        PartDefinition head = root.addOrReplaceChild("head", CubeListBuilder.create()
                        .texOffs(0, 37).addBox(-1.5f, -1.5f, -14, 3, 3, 22)     // stock
                        .texOffs(40, 0).addBox(-13, -1, -13, 12, 2, 2)          // bow arms
                        .texOffs(40, 0).mirror().addBox(1, -1, -13, 12, 2, 2).mirror(false)
                        .texOffs(100, 0).addBox(-2.5f, -1, 4, 5, 2, 2),         // winch
                PartPose.offset(0, 11, 0));
        head.addOrReplaceChild("string", CubeListBuilder.create().texOffs(0, 62).addBox(-12, -0.5f, -0.5f, 24, 1, 1),
                PartPose.offset(0, 0, -4));
        head.addOrReplaceChild("bolt", CubeListBuilder.create().texOffs(40, 6).addBox(-0.5f, -2.5f, -16, 1, 1, 14),
                PartPose.ZERO);
        return LayerDefinition.create(mesh, 128, 64);
    }

    @Override
    public void setupAnim(BallistaRenderState s) {
        super.setupAnim(s);
        head.xRot = s.xRot * Mth.DEG_TO_RAD;
        string.z = Mth.lerp(s.drawn, -12.5f, -4f);
        bolt.visible = s.drawn >= 0.98f;
    }
}
