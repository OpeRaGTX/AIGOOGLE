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
 * W1 (art by Claude): the crop duster - a stubby biplane with a round engine cowling and a two-blade propeller, an open
 * cockpit behind a small windscreen, two pairs of wings on struts, a tail with fin and stabiliser, two spoked wheels and a
 * tail skid. Texture 128x128 painted by {@code tools/gen_w1_tex.py} (keep the UV boxes in sync with it). Nose = -Z.
 */
public class CropDusterModel extends EntityModel<CropDusterRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("crop_duster"), "main");
    /** Render scale of the model (see CropDusterEntity seats: hull 0.28-1.22, upper wing from 1.88 up). */
    public static final float SCALE = 1.5f;
    private final ModelPart body, propeller;

    public CropDusterModel(ModelPart root) {
        super(root);
        body = root.getChild("body");
        propeller = body.getChild("propeller");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-5, -5, -18, 10, 10, 30)          // fuselage
                        .texOffs(0, 40).addBox(-3, -4, 12, 6, 7, 14)            // tail boom
                        .texOffs(80, 0).addBox(-6, -6, -22, 12, 12, 4)          // engine cowling
                        .texOffs(0, 64).addBox(-28, -12, -16, 28, 2, 12)        // upper wing, left
                        .texOffs(0, 64).mirror().addBox(0, -12, -16, 28, 2, 12).mirror(false)
                        .texOffs(0, 78).addBox(-24, 4, -14, 24, 2, 10)          // lower wing, left
                        .texOffs(0, 78).mirror().addBox(0, 4, -14, 24, 2, 10).mirror(false)
                        .texOffs(112, 0).addBox(-20.5f, -10, -13, 1, 14, 1)     // wing struts
                        .texOffs(112, 0).addBox(19.5f, -10, -13, 1, 14, 1)
                        .texOffs(112, 0).addBox(-20.5f, -10, -6, 1, 14, 1)
                        .texOffs(112, 0).addBox(19.5f, -10, -6, 1, 14, 1)
                        .texOffs(112, 0).addBox(-4.5f, -10, -12, 1, 5, 1)       // cabane struts over the fuselage
                        .texOffs(112, 0).addBox(3.5f, -10, -12, 1, 5, 1)
                        .texOffs(40, 40).addBox(-10, -2, 20, 20, 1, 6)          // horizontal stabiliser
                        .texOffs(92, 40).addBox(-0.5f, -12, 19, 1, 9, 7)        // fin
                        .texOffs(108, 40).addBox(-8.5f, 3, -13, 2, 5, 5)        // wheels
                        .texOffs(108, 40).mirror().addBox(6.5f, 3, -13, 2, 5, 5).mirror(false)
                        .texOffs(116, 0).addBox(-6.5f, 3, -11, 1, 3, 1)         // gear legs
                        .texOffs(116, 0).addBox(5.5f, 3, -11, 1, 3, 1)
                        .texOffs(116, 0).addBox(-0.5f, 3, 23, 1, 5, 1)          // tail skid
                        .texOffs(80, 16).addBox(-4, -8, -11, 8, 3, 1)           // front windscreen
                        .texOffs(80, 16).addBox(-4, -8, 0, 8, 3, 1),            // rear windscreen
                PartPose.offset(0, 16, 0));
        body.addOrReplaceChild("propeller", CubeListBuilder.create()
                        .texOffs(100, 16).addBox(-1, -10, -0.5f, 2, 20, 1)
                        .texOffs(108, 16).addBox(-1.5f, -1.5f, -1.5f, 3, 3, 2),
                PartPose.offset(0, 0, -22.5f));
        return LayerDefinition.create(mesh, 128, 128);
    }

    @Override
    public void setupAnim(CropDusterRenderState s) {
        super.setupAnim(s);
        body.xRot = s.pitch * Mth.DEG_TO_RAD;
        body.zRot = s.roll * Mth.DEG_TO_RAD;
        propeller.zRot = s.propeller;
    }
}
