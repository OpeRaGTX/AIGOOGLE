package io.github.operagtx.hearthholm.client.render;

import net.minecraft.client.model.HumanoidModel;
import io.github.operagtx.hearthholm.entity.WorkPoses;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/**
 * The vanilla player mesh driven as a humanoid, with two wave H3 touches for women: the trouser overlay layers are widened into a skirt
 * that flares (and swings with the legs), and the hat layer grows a little so long hair has volume.
 */
public class SettlerModel extends HumanoidModel<SettlerRenderState> {
    private final ModelPart hat, leftPants, rightPants, jacket;

    public SettlerModel(ModelPart root) {
        super(root);
        this.hat = head.getChild("hat");
        this.leftPants = leftLeg.getChild("left_pants");
        this.rightPants = rightLeg.getChild("right_pants");
        this.jacket = body.getChild("jacket");
    }

    @Override
    public void setupAnim(SettlerRenderState state) {
        super.setupAnim(state);
        float f = state.skirtFlare;
        leftPants.xScale = rightPants.xScale = f;
        leftPants.zScale = rightPants.zScale = f;
        float h = state.hairVolume;
        hat.xScale = hat.zScale = h;
        hat.yScale = 1f + (h - 1f) * 0.6f;
        // VIS1: work poses at a station (never while walking: a stale pose must not freeze the arms)
        if (state.workPose != WorkPoses.NONE && state.walkAnimationSpeed < 0.1f && !state.inCockpit) work(state);
        if (state.inCockpit) {   // W1: hands together on the stick, inside the narrow cockpit
            rightArm.xRot = leftArm.xRot = -1.05f;
            rightArm.yRot = -0.42f;
            leftArm.yRot = 0.42f;
            rightArm.zRot = leftArm.zRot = 0f;
        }
    }

    /** Arms (and head) of a settler crafting at a station; cycles are timed to the station sounds (every 12 ticks). */
    private void work(SettlerRenderState state) {
        float t = state.ageInTicks;
        head.xRot = Math.max(head.xRot, 0.45f);   // eyes on the work
        switch (state.workPose) {
            case HAMMER -> {
                // 12-tick blow: slow lift (8 ticks), quick strike (4 ticks)
                float c = (t % 12f) / 12f;
                float lift = c < 0.66f ? c / 0.66f : 1f - (c - 0.66f) / 0.34f;
                lift = lift * lift * (3f - 2f * lift);
                rightArm.xRot = Mth.lerp(lift, -0.55f, -2.5f);
                rightArm.yRot = -0.15f;
                rightArm.zRot = 0.05f;
                leftArm.xRot = -0.75f;
                leftArm.yRot = 0.35f;
                leftArm.zRot = 0f;
            }
            case STIR -> {
                float a = t * (Mth.TWO_PI / 24f);
                rightArm.xRot = -0.95f + Mth.sin(a) * 0.12f;
                rightArm.yRot = -0.25f + Mth.cos(a) * 0.22f;
                rightArm.zRot = 0f;
                leftArm.xRot = -0.7f;
                leftArm.yRot = 0.3f;
                leftArm.zRot = 0f;
            }
            case SHUTTLE -> {
                float a = Mth.sin(t * (Mth.TWO_PI / 12f));
                rightArm.xRot = -1.0f + a * 0.08f;
                leftArm.xRot = -1.0f - a * 0.08f;
                rightArm.yRot = -0.2f + a * 0.3f;
                leftArm.yRot = 0.2f + a * 0.3f;
                rightArm.zRot = leftArm.zRot = 0f;
            }
            default -> { }
        }
    }
}
