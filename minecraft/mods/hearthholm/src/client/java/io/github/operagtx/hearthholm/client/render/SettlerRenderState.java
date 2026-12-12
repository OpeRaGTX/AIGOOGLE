package io.github.operagtx.hearthholm.client.render;

import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;

/** Own state type: extending AvatarRenderState would route rendering to the vanilla player renderer. */
public class SettlerRenderState extends HumanoidRenderState {
    public Identifier texture;
    public boolean slim;
    /** Wave H3: skirt width factor of the trouser layer (1 = plain trousers) and hat-layer (hair) growth factor. */
    public float skirtFlare = 1f, hairVolume = 1f;
    /** Wave W1: sitting in a crop duster cockpit - both hands forward on the stick, inside the hull. */
    public boolean inCockpit;
    /** Wave VIS1: arm animation while crafting at a workshop station. */
    public io.github.operagtx.hearthholm.entity.WorkPoses workPose = io.github.operagtx.hearthholm.entity.WorkPoses.NONE;
    public io.github.operagtx.hearthholm.entity.Gestures gesture = io.github.operagtx.hearthholm.entity.Gestures.NONE;   // VIS5
    /** Wave VIS7: the carried load (empty: none) and whether it is a block (drawn a little smaller). */
    public final net.minecraft.client.renderer.item.ItemStackRenderState carry = new net.minecraft.client.renderer.item.ItemStackRenderState();
    public boolean carryBlock;
    /** Speech bubble text (null when silent) and whether it is a legendary settler (gold text). */
    public net.minecraft.network.chat.Component bubble;
    /** Personal request overhead marker: 0 = none, 1 = golden "!", 2 = green "✔!". */
    public int requestBadge;
    /** Mentorship overhead marker: 0 = none, 1 = apprentice ("★×2"), 2 = Lv5+ master ("★"). */
    public int mentorState;
    /** Wave 8: Lv3+ archer/crossbowman stealth (50% translucent visual for players, ignored by hostile mobs). */
    public boolean stealthed;
}
