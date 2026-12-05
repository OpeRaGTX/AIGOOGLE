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
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;

/** G1: a shard spirit - a spinning crystal with three splinters circling it. */
public class ShardSpiritModel extends EntityModel<LivingEntityRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("shard_spirit"), "main");
    private final ModelPart core, orbit;

    public ShardSpiritModel(ModelPart root) {
        super(root);
        core = root.getChild("core");
        orbit = root.getChild("orbit");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        root.addOrReplaceChild("core", CubeListBuilder.create().texOffs(0, 0).addBox(-1.5f, -4, -1.5f, 3, 8, 3), PartPose.offset(0, 18, 0));
        PartDefinition orbit = root.addOrReplaceChild("orbit", CubeListBuilder.create(), PartPose.offset(0, 18, 0));
        orbit.addOrReplaceChild("s0", CubeListBuilder.create().texOffs(12, 0).addBox(-0.5f, -1.5f, -0.5f, 1, 3, 1), PartPose.offset(4, 0, 0));
        orbit.addOrReplaceChild("s1", CubeListBuilder.create().texOffs(12, 0).addBox(-0.5f, -1.5f, -0.5f, 1, 3, 1), PartPose.offset(-2, 1, 3.5f));
        orbit.addOrReplaceChild("s2", CubeListBuilder.create().texOffs(12, 0).addBox(-0.5f, -1.5f, -0.5f, 1, 3, 1), PartPose.offset(-2, -1, -3.5f));
        return LayerDefinition.create(mesh, 32, 32);
    }

    @Override
    public void setupAnim(LivingEntityRenderState s) {
        super.setupAnim(s);
        core.yRot = s.ageInTicks * 0.2f;
        core.zRot = 0.3f;
        core.y = 18 + Mth.sin(s.ageInTicks * 0.3f) * 0.7f;
        orbit.yRot = -s.ageInTicks * 0.35f;
    }
}
