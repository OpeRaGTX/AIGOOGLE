package io.github.operagtx.hearthholm.quest;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave N6: what the Town Hall quest area shows of the main story (sent as the last field of {@code Views.Settlement}).
 * {@code chapter}: 0 = not started, 1..4, 5 = finished; the chapter's title and text come from {@link StoryChapter}.
 *
 * @param status        one line under the objectives (what blocks the chapter / what is going on), may be empty
 * @param action        0 = no button, {@link StoryUi#A_DELIVER}, {@link StoryUi#A_MAP}
 * @param actionEnabled the button can be pressed now
 */
public record StoryView(int chapter, int stage, List<Obj> objectives, Component status, int action, Component actionLabel, boolean actionEnabled) {
    /** One objective line: {@code required} 0 = no counter. */
    public record Obj(Component label, int current, int required, boolean done) {}

    public static final StoryView NONE = new StoryView(0, 0, List.of(), Component.empty(), 0, Component.empty(), false);
    private static final StreamCodec<RegistryFriendlyByteBuf, Component> COMP = ComponentSerialization.TRUSTED_STREAM_CODEC;
    public static final StreamCodec<RegistryFriendlyByteBuf, StoryView> CODEC = StreamCodec.of(StoryView::write, StoryView::read);

    private static void write(RegistryFriendlyByteBuf b, StoryView v) {
        b.writeVarInt(v.chapter);
        b.writeVarInt(v.stage);
        b.writeVarInt(v.objectives.size());
        for (Obj o : v.objectives) {
            COMP.encode(b, o.label);
            b.writeVarInt(o.current);
            b.writeVarInt(o.required);
            b.writeBoolean(o.done);
        }
        COMP.encode(b, v.status);
        b.writeVarInt(v.action);
        COMP.encode(b, v.actionLabel);
        b.writeBoolean(v.actionEnabled);
    }

    private static StoryView read(RegistryFriendlyByteBuf b) {
        int chapter = b.readVarInt(), stage = b.readVarInt();
        List<Obj> objs = new ArrayList<>();
        for (int i = b.readVarInt(); i > 0; i--) objs.add(new Obj(COMP.decode(b), b.readVarInt(), b.readVarInt(), b.readBoolean()));
        Component status = COMP.decode(b);
        int action = b.readVarInt();
        Component label = COMP.decode(b);
        return new StoryView(chapter, stage, List.copyOf(objs), status, action, label, b.readBoolean());
    }
}
