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
 * R7 (art by Claude): the herder's shepherd dog - a big fluffy livestock guardian. Long body with a thick white ruff on
 * the chest, a black saddle, a broad head with hanging ears and tan cheeks, and a plume tail curled up over the back.
 * It trots, wags, sits, and shows the catch it carries in its mouth.
 */
public class ShepherdDogModel extends EntityModel<ShepherdDogRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("shepherd_dog"), "main");
    private final ModelPart body, head, tail, prey, rightFront, leftFront, rightHind, leftHind;

    public ShepherdDogModel(ModelPart root) {
        super(root);
        body = root.getChild("body");
        head = root.getChild("head");
        prey = head.getChild("prey");
        tail = root.getChild("tail");
        rightFront = root.getChild("right_front_leg");
        leftFront = root.getChild("left_front_leg");
        rightHind = root.getChild("right_hind_leg");
        leftHind = root.getChild("left_hind_leg");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-3.5f, -3.5f, -6, 7, 7, 12), PartPose.offset(0, 13.5f, 0));
        body.addOrReplaceChild("ruff", CubeListBuilder.create()
                .texOffs(0, 19).addBox(-4.5f, -4, -6.5f, 9, 8, 5), PartPose.ZERO);
        PartDefinition head = root.addOrReplaceChild("head", CubeListBuilder.create()
                .texOffs(38, 0).addBox(-3, -3.5f, -4, 6, 6, 5)
                .texOffs(38, 11).addBox(-1.5f, -0.5f, -7, 3, 3, 3)
                .texOffs(50, 11).addBox(-4, -3.5f, -2.5f, 1, 4, 2)
                .texOffs(50, 11).mirror().addBox(3, -3.5f, -2.5f, 1, 4, 2).mirror(false),
                PartPose.offset(0, 10.5f, -7));
        head.addOrReplaceChild("prey", CubeListBuilder.create().texOffs(48, 19).addBox(-1.5f, 2.2f, -6.5f, 3, 2, 3), PartPose.ZERO);
        root.addOrReplaceChild("tail", CubeListBuilder.create().texOffs(28, 19).addBox(-1.5f, -1.5f, 0, 3, 3, 7),
                PartPose.offsetAndRotation(0, 11, 5.5f, 1.7f, 0, 0));
        CubeListBuilder leg = CubeListBuilder.create().texOffs(0, 32).addBox(-1.5f, 0, -1.5f, 3, 7, 3);
        CubeListBuilder legM = CubeListBuilder.create().texOffs(0, 32).mirror().addBox(-1.5f, 0, -1.5f, 3, 7, 3);
        root.addOrReplaceChild("right_front_leg", leg, PartPose.offset(-2, 17, -4));
        root.addOrReplaceChild("left_front_leg", legM, PartPose.offset(2, 17, -4));
        root.addOrReplaceChild("right_hind_leg", leg, PartPose.offset(-2, 17, 4.5f));
        root.addOrReplaceChild("left_hind_leg", legM, PartPose.offset(2, 17, 4.5f));
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void setupAnim(ShepherdDogRenderState s) {
        super.setupAnim(s);
        prey.visible = s.carrying;
        head.yRot = s.yRot * Mth.DEG_TO_RAD;
        head.xRot = s.xRot * Mth.DEG_TO_RAD;
        float wag = Mth.sin(s.ageInTicks * (s.carrying ? 0.9f : 0.45f)) * 0.35f;
        tail.zRot = wag;
        if (s.sitting) {   // haunches down, chest up, front legs straight, tail on the ground behind
            body.y = 15.5f;
            body.xRot = -0.45f;
            head.y = 9.5f;
            tail.y = 19.5f;
            tail.z = 6.5f;
            tail.xRot = 0.35f;
            rightHind.y = leftHind.y = 21;
            rightHind.z = leftHind.z = 3;
            rightHind.xRot = leftHind.xRot = -1.45f;
            rightFront.xRot = leftFront.xRot = -0.2f;
            rightFront.z = leftFront.z = -3.5f;
            return;
        }
        float swing = s.walkAnimationPos, amount = Math.min(1f, s.walkAnimationSpeed);
        float a = Mth.cos(swing * 0.6662f) * 1.3f * amount;
        rightFront.xRot = a;
        leftHind.xRot = a;
        leftFront.xRot = -a;
        rightHind.xRot = -a;
        body.zRot = Mth.cos(swing * 0.6662f) * 0.04f * amount;
        tail.xRot = 1.7f - amount * 0.5f;   // the plume flattens a little at a run
    }
}
