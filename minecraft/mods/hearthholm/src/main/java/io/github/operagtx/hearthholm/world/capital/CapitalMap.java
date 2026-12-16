package io.github.operagtx.hearthholm.world.capital;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Validated world-space landmarks for one particular capital, not the global tournament's mutable corners.
 * Built once per saved city: no JSON scans or coordinate allocations in the race/guard tick loops. */
final class CapitalMap {
    final BlockPos origin, spawn, arenaLo, arenaHi, table, line, lectern, stable, hall, tavern;
    final @Nullable BlockPos castle, plaza, stage, exchange;
    final float yaw;
    final List<BlockPos> gates, targets, wall, plinths;
    final JsonObject marks;

    CapitalMap(BlockPos origin, JsonObject marks) {
        this.origin = origin.immutable();
        this.marks = marks;
        var entrance = marks.getAsJsonObject("spawn");
        spawn = world(entrance.get("pos"));
        yaw = entrance.get("yaw").getAsFloat();
        var arena = marks.getAsJsonObject("arena");
        arenaLo = world(arena.get("lo"));
        arenaHi = world(arena.get("hi"));
        table = world(arena.get("table"));
        var range = marks.getAsJsonObject("archery");
        line = world(range.get("line"));
        lectern = world(range.get("lectern"));
        targets = points(range, "targets", false);
        gates = points(marks, "race_gates", true);
        wall = points(marks, "guard_path", false);
        plinths = points(marks, "plinths", true);
        stable = world(marks.get("stable"));
        hall = world(marks.get("hall"));
        tavern = world(marks.get("tavern"));
        plaza = marks.has("plaza") ? world(marks.get("plaza")) : null;
        castle = marks.has("castle") ? world(marks.get("castle")) : null;
        stage = marks.has("stage") ? world(marks.get("stage")) : null;
        exchange = marks.has("exchange") ? world(marks.get("exchange")) : null;
        if (gates.size() != 4 || targets.isEmpty() || wall.size() < 4 || plinths.isEmpty()
                || !inArena(arenaLo) || !inArena(arenaHi) || inArena(spawn) || inArena(table))
            throw new IllegalArgumentException("invalid capital landmarks");
    }

    private List<BlockPos> points(JsonObject object, String name, boolean nested) {
        List<BlockPos> points = new ArrayList<>();
        for (JsonElement e : object.getAsJsonArray(name))
            points.add(world(nested ? e.getAsJsonObject().get("pos") : e));
        return List.copyOf(points);
    }

    BlockPos world(JsonElement e) {
        var a = e.getAsJsonArray();
        int x = a.get(0).getAsInt(), y = a.get(1).getAsInt(), z = a.get(2).getAsInt();
        int half = CapitalData.WIDTH / 2;
        if (x < -half || x >= half || z < -half || z >= half || y < 0 || y > 59)
            throw new IllegalArgumentException("landmark outside capital: " + e);
        return origin.offset(x, y, z);
    }

    boolean inArena(BlockPos p) {
        return p.getX() >= arenaLo.getX() && p.getX() <= arenaHi.getX()
                && p.getZ() >= arenaLo.getZ() && p.getZ() <= arenaHi.getZ()
                && p.getY() >= arenaLo.getY() && p.getY() <= arenaHi.getY();
    }
}
