package io.github.operagtx.stagecraft;

import com.mojang.serialization.Codec;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.*;

/** An author-defined stage may be global or scoped to the answering player's UUID. */
final class StoryState extends SavedData {
    private static final SavedDataType<StoryState> TYPE = new SavedDataType<>(Stagecraft.id("story"),
        () -> new StoryState(Map.of()), Codec.unboundedMap(Codec.STRING,Codec.STRING)
            .xmap(StoryState::new, state -> Map.copyOf(state.values)));
    private final Map<String,String> values;
    private StoryState(Map<String,String> saved) { values = new HashMap<>(saved); }

    static boolean apply(ServerPlayer p, Script.Rule rule) {
        if (!rule.item.isBlank() && !p.getInventory().contains(stack -> stack.is(Stagecraft.prop(rule.item).getItem())))
            return false;
        if (rule.key.isBlank()) return true;
        var story = p.level().getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
        var key = (rule.shared ? "world" : p.getStringUUID()) + "/" + rule.key;
        if (!rule.expect.isBlank() && !story.values.getOrDefault(key,"0").equals(rule.expect)) return false;
        if (!rule.write.isBlank()) {
            story.values.put(key,rule.write);
            story.setDirty();
        }
        return true;
    }
}
