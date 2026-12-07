package io.github.operagtx.hearthholm.town.lab;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wave W1: a settlement's laboratory - finished research, the work queue ({@code t:<tech>} research, {@code c:<craft>}
 * assembly), the progress of the head entry in work ticks and whether its resources were already taken from the warehouse.
 */
public final class LabState {
    public static final int MAX_QUEUE = 6;

    public static final Codec<LabState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.listOf().optionalFieldOf("done", List.of()).forGetter(l -> List.copyOf(l.done)),
            Codec.STRING.listOf().optionalFieldOf("queue", List.of()).forGetter(l -> List.copyOf(l.queue)),
            Codec.INT.optionalFieldOf("progress", 0).forGetter(l -> l.progress),
            Codec.BOOL.optionalFieldOf("paid", false).forGetter(l -> l.paid),
            Codec.INT.optionalFieldOf("built", 0).forGetter(l -> l.built)
    ).apply(i, (done, queue, progress, paid, built) -> {
        LabState l = new LabState();
        l.done.addAll(done);
        l.queue.addAll(queue);
        l.progress = progress;
        l.paid = paid;
        l.built = built;
        return l;
    }));

    public final Set<String> done = new LinkedHashSet<>();
    public final List<String> queue = new ArrayList<>();
    /** Work ticks spent on the head of the queue. */
    public int progress;
    /** The head's resources are already taken from the warehouse. */
    public boolean paid;
    /** Things assembled so far (statistics). */
    public int built;

    public boolean has(LabTech.Tech t) { return done.contains(t.id); }

    public @Nullable String head() { return queue.isEmpty() ? null : queue.getFirst(); }

    public boolean queued(LabTech.Tech t) { return queue.contains("t:" + t.id); }

    /** All prerequisites researched. */
    public boolean open(LabTech.Tech t) {
        for (String r : t.requires) if (!done.contains(r)) return false;
        return true;
    }

    /** Prerequisites researched or waiting earlier in the queue: the node may be queued now. */
    public boolean queueable(LabTech.Tech t) {
        if (has(t) || queued(t)) return false;
        for (String r : t.requires) if (!done.contains(r) && !queue.contains("t:" + r)) return false;
        return true;
    }

    /** Removes the head and resets the progress. */
    public void popHead() {
        if (!queue.isEmpty()) queue.removeFirst();
        progress = 0;
        paid = false;
    }
}
