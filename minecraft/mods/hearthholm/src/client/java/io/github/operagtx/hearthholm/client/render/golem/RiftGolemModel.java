package io.github.operagtx.hearthholm.client.render.golem;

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

/** G1: the rift golem - tall and thin, dark rift-stone with shard crystals on the shoulders and a shard floating over its head. */
public class RiftGolemModel extends EntityModel<TownGolemRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("rift_golem"), "main");
    private final ModelPart body, head, halo, rightArm, leftArm, rightLeg, leftLeg;

    public RiftGolemModel(ModelPart root) {
        super(root);
        body = root.getChild("body");
        head = body.getChild("head");
        halo = head.getChild("halo");
        rightArm = root.getChild("right_arm");
        leftArm = root.getChild("left_arm");
        rightLeg = root.getChild("right_leg");
        leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 0).addBox(-4.5f, -12, -3, 9, 12, 6), PartPose.offset(0, 14, 0));
        PartDefinition head = body.addOrReplaceChild("head", CubeListBuilder.create().texOffs(30, 0).addBox(-3.5f, -7, -3, 7, 7, 6), PartPose.offset(0, -12, 0));
        head.addOrReplaceChild("halo", CubeListBuilder.create().texOffs(56, 7).addBox(-1, -2.5f, -1, 2, 5, 2), PartPose.offset(0, -10, 0));
        body.addOrReplaceChild("crystal_r", CubeListBuilder.create().texOffs(56, 0).addBox(-1, -5, -1, 2, 5, 2), PartPose.offsetAndRotation(-4.5f, -12, 0, 0, 0, -0.4f));
        body.addOrReplaceChild("crystal_l", CubeListBuilder.create().texOffs(56, 0).mirror().addBox(-1, -5, -1, 2, 5, 2), PartPose.offsetAndRotation(4.5f, -12, 0, 0, 0, 0.4f));
        root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(0, 18).addBox(-1.5f, -1, -1.5f, 3, 13, 3), PartPose.offset(-6, 3, 0));
        root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(0, 18).mirror().addBox(-1.5f, -1, -1.5f, 3, 13, 3), PartPose.offset(6, 3, 0));
        root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(12, 18).addBox(-2, 0, -2, 4, 10, 4), PartPose.offset(-2.2f, 14, 0));
        root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(12, 18).mirror().addBox(-2, 0, -2, 4, 10, 4), PartPose.offset(2.2f, 14, 0));
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void setupAnim(TownGolemRenderState s) {
        super.setupAnim(s);
        halo.yRot = s.ageInTicks * 0.08f;
        halo.y = -10 + Mth.sin(s.ageInTicks * 0.1f) * 0.8f;
        if (s.dormant) {
            body.y = 22;
            body.xRot = 0.7f;
            head.xRot = 0.6f;
            halo.y = -4;
            rightLeg.y = leftLeg.y = 21;
            rightLeg.xRot = leftLeg.xRot = -1.5f;
            rightArm.y = leftArm.y = 12;
            rightArm.xRot = leftArm.xRot = -0.8f;
            return;
        }
        float swing = s.walkAnimationPos, amount = Math.min(1f, s.walkAnimationSpeed);
        head.yRot = s.yRot * Mth.DEG_TO_RAD;
        head.xRot = s.xRot * Mth.DEG_TO_RAD;
        rightLeg.xRot = Mth.cos(swing * 0.6662f) * 1.1f * amount;
        leftLeg.xRot = -rightLeg.xRot;
        if (s.cast > 0) {   // both arms raised to the sky while summoning
            float up = Mth.sin(s.cast / 20f * Mth.PI);
            rightArm.xRot = leftArm.xRot = -2.8f * up;
            rightArm.zRot = 0.5f * up;
            leftArm.zRot = -0.5f * up;
        } else {
            rightArm.xRot = -Mth.cos(swing * 0.6662f) * 0.7f * amount;
            leftArm.xRot = -rightArm.xRot;
            rightArm.zRot = 0.1f + Mth.sin(s.ageInTicks * 0.07f) * 0.06f;
            leftArm.zRot = -rightArm.zRot;
        }
    }
}
