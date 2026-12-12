package io.github.operagtx.hearthholm.client.render;

import net.minecraft.client.model.HumanoidModel;
import io.github.operagtx.hearthholm.entity.Gestures;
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
        // VIS5: body language with a speech bubble (standing only, never over a work pose)
        else if (state.gesture != Gestures.NONE && state.walkAnimationSpeed < 0.1f && !state.inCockpit && !state.isPassenger) gesture(state);
        if (!state.carry.isEmpty() && !state.inCockpit && !state.isPassenger) {   // VIS7: both forearms under the load, no arm swing
            float sway = state.walkAnimationSpeed > 0.05f ? (float) Math.sin(state.walkAnimationPos * 0.6662f) * 0.05f : 0f;
            rightArm.xRot = -0.95f + sway;
            leftArm.xRot = -0.95f - sway;
            rightArm.yRot = -0.32f;
            leftArm.yRot = 0.32f;
            rightArm.zRot = leftArm.zRot = 0f;
            body.xRot = 0.04f;   // leaning back a touch under the weight
        }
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

    /** Arms and head for a {@link Gestures} gesture; smooth loops on ageInTicks so every settler moves a little differently. */
    private void gesture(SettlerRenderState state) {
        float t = state.ageInTicks;
        switch (state.gesture) {
            case WAVE -> {
                rightArm.xRot = -0.25f;
                rightArm.yRot = 0f;
                rightArm.zRot = 2.55f + Mth.sin(t * 0.7f) * 0.38f;   // raised out to the side, hand swinging
                head.zRot = Mth.sin(t * 0.35f) * 0.06f;
            }
            case TALK -> {
                float a = Mth.sin(t * 0.32f), b = Mth.sin(t * 0.32f + 1.9f);
                rightArm.xRot = -0.55f + a * 0.28f;
                rightArm.yRot = -0.15f + b * 0.12f;
                rightArm.zRot = 0.05f;
                leftArm.xRot = -0.35f + b * 0.22f;
                leftArm.yRot = 0.15f;
                leftArm.zRot = -0.05f;
                head.yRot += Mth.sin(t * 0.13f) * 0.12f;
            }
            case CHEER -> {
                float bounce = Math.abs(Mth.sin(t * 0.45f));
                rightArm.xRot = leftArm.xRot = -0.15f;
                rightArm.yRot = leftArm.yRot = 0f;
                rightArm.zRot = 2.75f - bounce * 0.25f;
                leftArm.zRot = -2.75f + bounce * 0.25f;
                head.xRot = -0.25f;
            }
            case ANGRY -> {
                rightArm.xRot = leftArm.xRot = 0.45f;   // pulled back
                rightArm.yRot = 0.9f;
                leftArm.yRot = -0.9f;
                rightArm.zRot = 1.05f;   // elbows out wide, fists on the hips
                leftArm.zRot = -1.05f;
                body.xRot = -0.08f;      // chest out
                head.yRot += Mth.sin(t * 0.9f) * 0.22f;   // shaking the head
                head.xRot = 0.1f;
            }
            case SAD -> {
                head.xRot = 0.6f;
                rightArm.xRot = leftArm.xRot = 0.05f;
                rightArm.yRot = leftArm.yRot = 0f;
                rightArm.zRot = -0.12f;   // hands drawn together in front
                leftArm.zRot = 0.12f;
            }
            default -> { }
        }
    }
}
