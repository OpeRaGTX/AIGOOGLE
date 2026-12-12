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
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;

/**
 * WAR3 (art by Claude): the war cart - a plank bed with side boards under a canvas cover, two iron-rimmed wheels on
 * an axle, and a mule in a red collar between the shafts. The wheels turn and the mule's legs swing as it walks.
 * Texture 128x128 from {@code tools/gen_war_tex.py}.
 */
public class WarCartModel extends EntityModel<LivingEntityRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("war_cart"), "main");
    private final ModelPart wheelL, wheelR, legFL, legFR, legBL, legBR, head, tail;

    public WarCartModel(ModelPart root) {
        super(root);
        wheelL = root.getChild("wheel_l");
        wheelR = root.getChild("wheel_r");
        ModelPart mule = root.getChild("mule");
        legFL = mule.getChild("leg_fl");
        legFR = mule.getChild("leg_fr");
        legBL = mule.getChild("leg_bl");
        legBR = mule.getChild("leg_br");
        head = mule.getChild("neck");
        tail = mule.getChild("tail");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        // the cart: its centre over the entity's feet, bed 10 px above the ground
        root.addOrReplaceChild("cart", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-10, 12, -6, 20, 2, 26)            // bed
                        .texOffs(0, 28).addBox(-10, 7, -6, 1, 5, 26)             // side boards
                        .texOffs(0, 28).mirror().addBox(9, 7, -6, 1, 5, 26).mirror(false)
                        .texOffs(54, 28).addBox(-9, 7, -6, 18, 5, 1)             // front and back boards
                        .texOffs(54, 28).addBox(-9, 7, 19, 18, 5, 1)
                        .texOffs(0, 64).addBox(-10, -1, -4, 20, 8, 22)           // canvas cover
                        .texOffs(0, 94).addBox(-8, -3, -4, 16, 2, 22)            // its rounded top
                        .texOffs(54, 34).addBox(-13, 17, 5, 26, 2, 2)            // axle
                        .texOffs(86, 42).addBox(-6, 12, -26, 1, 1, 20)           // shafts
                        .texOffs(86, 42).mirror().addBox(5, 12, -26, 1, 1, 20).mirror(false),
                PartPose.ZERO);
        root.addOrReplaceChild("wheel_l", CubeListBuilder.create().texOffs(92, 0).addBox(-1, -5, -5, 2, 10, 10),
                PartPose.offset(-12, 18, 6));
        root.addOrReplaceChild("wheel_r", CubeListBuilder.create().texOffs(92, 0).mirror().addBox(-1, -5, -5, 2, 10, 10),
                PartPose.offset(12, 18, 6));
        // the mule between the shafts, facing -z
        PartDefinition mule = root.addOrReplaceChild("mule", CubeListBuilder.create()
                        .texOffs(78, 94).addBox(-4, -8, -8, 8, 8, 16)           // body
                        .texOffs(0, 120).addBox(-4.5f, -9, -9, 9, 3, 2),        // red collar
                PartPose.offset(0, 13, -22));
        mule.addOrReplaceChild("leg_fl", CubeListBuilder.create().texOffs(86, 64).addBox(-1.5f, 0, -1.5f, 3, 11, 3), PartPose.offset(-2.5f, 0, -6));
        mule.addOrReplaceChild("leg_fr", CubeListBuilder.create().texOffs(86, 64).mirror().addBox(-1.5f, 0, -1.5f, 3, 11, 3), PartPose.offset(2.5f, 0, -6));
        mule.addOrReplaceChild("leg_bl", CubeListBuilder.create().texOffs(86, 64).addBox(-1.5f, 0, -1.5f, 3, 11, 3), PartPose.offset(-2.5f, 0, 6));
        mule.addOrReplaceChild("leg_br", CubeListBuilder.create().texOffs(86, 64).mirror().addBox(-1.5f, 0, -1.5f, 3, 11, 3), PartPose.offset(2.5f, 0, 6));
        PartDefinition neck = mule.addOrReplaceChild("neck", CubeListBuilder.create().texOffs(100, 64).addBox(-2, -8, -3, 4, 8, 5),
                PartPose.offsetAndRotation(0, -6, -7, 0.5f, 0, 0));
        neck.addOrReplaceChild("head", CubeListBuilder.create()
                        .texOffs(86, 78).addBox(-2.5f, -2.5f, -9, 5, 5, 9)
                        .texOffs(116, 64).addBox(-2.5f, -6.5f, -1, 2, 4, 1)      // long ears
                        .texOffs(116, 64).mirror().addBox(0.5f, -6.5f, -1, 2, 4, 1),
                PartPose.offsetAndRotation(0, -7, -1, -0.35f, 0, 0));
        mule.addOrReplaceChild("tail", CubeListBuilder.create().texOffs(116, 72).addBox(-1, 0, -1, 2, 7, 2),
                PartPose.offsetAndRotation(0, -7, 8, 0.4f, 0, 0));
        return LayerDefinition.create(mesh, 128, 128);
    }

    @Override
    public void setupAnim(LivingEntityRenderState s) {
        super.setupAnim(s);
        float pos = s.walkAnimationPos, speed = Math.min(1f, s.walkAnimationSpeed);
        float swing = Mth.cos(pos * 0.6662f) * 1.2f * speed;
        legFL.xRot = swing;
        legBR.xRot = swing;
        legFR.xRot = -swing;
        legBL.xRot = -swing;
        wheelL.xRot = wheelR.xRot = pos * 0.55f;
        head.xRot = 0.5f + Mth.sin(pos * 0.6662f) * 0.08f * speed;
        tail.zRot = Mth.sin(s.ageInTicks * 0.12f) * 0.15f;
    }
}
