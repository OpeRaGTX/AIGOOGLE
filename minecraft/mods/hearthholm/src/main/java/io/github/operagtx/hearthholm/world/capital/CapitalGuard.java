package io.github.operagtx.hearthholm.world.capital;

import io.github.operagtx.hearthholm.platform.HhEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * SPN3: the royal capital is everyone's and nobody's. While protected, players there are treated as allies of the land
 * ({@code Protection}): they walk, trade, sit, read boards and use crafting tables and anvils, but do not build, break or
 * open chests; operators in creative still can. Hostile mobs do not spawn, explosions break nothing, and players hurt
 * each other only on the tournament arena, where a fall costs nothing: the loser is healed and sent to the spawn.
 */
public final class CapitalGuard {
    private CapitalGuard() {}

    public static void init() {
        HhEvents.ALLOW_DAMAGE.register((victim, src, amount) -> {
            if (!(victim instanceof Player v) || !(src.getEntity() instanceof Player a) || a == v) return true;
            if (!(v.level() instanceof ServerLevel sl)) return true;
            if (a.level() != sl) return !protects(sl, v.blockPosition()) && !protects(a.level(), a.blockPosition());
            return allowsPvp(sl, a.blockPosition(), v.blockPosition());
        });
        HhEvents.ALLOW_DEATH.register((victim, src, amount) -> {
            if (!(victim instanceof ServerPlayer p) || !(p.level() instanceof ServerLevel sl)) return true;
            if (!protects(sl, p.blockPosition())) return true;
            CapitalMap map = CapitalState.get(sl.getServer()).map();
            if (map == null || !map.inArena(p.blockPosition())) return true;
            p.setHealth(p.getMaxHealth());
            p.clearFire();
            p.removeAllEffects();
            p.getFoodData().setFoodLevel(Math.max(p.getFoodData().getFoodLevel(), 14));
            BlockPos s = map.spawn;
            p.resetFallDistance();
            p.teleportTo(sl, s.getX() + 0.5, s.getY(), s.getZ() + 0.5, java.util.Set.of(), map.yaw, 0f, false);
            Component who = p.getDisplayName();
            Component by = src.getEntity() instanceof Player k ? k.getDisplayName() : null;
            Component msg = (by != null ? Capital.text("arena_out_by", who, by) : Capital.text("arena_out", who)).copy().withStyle(ChatFormatting.GOLD);
            for (ServerPlayer o : sl.players())
                if (o == p || map.inArena(o.blockPosition())) o.sendSystemMessage(msg);
            return false;
        });
        NeoForge.EVENT_BUS.addListener((ExplosionEvent.Detonate e) -> {
            if (!(e.getLevel() instanceof ServerLevel sl) || sl.dimension() != Level.OVERWORLD) return;
            CapitalState st = CapitalState.get(sl.getServer());
            // An explosion just outside the wall must not leave a crater on the protected side.
            if (st.protect && (st.built || st.building)) e.getAffectedBlocks().removeIf(pos -> st.contains(pos, 0));
        });
    }

    /** A shot crossing the boundary in either direction is not an arena duel. The signed bounds
     * exclude spectators, the gallery, and the space above/below the arena. */
    public static boolean allowsPvp(ServerLevel level, BlockPos attacker, BlockPos target) {
        if (level.dimension() != Level.OVERWORLD) return true;
        CapitalState st = CapitalState.get(level.getServer());
        if (!st.protect || !st.contains(attacker, 0) && !st.contains(target, 0)) return true;
        CapitalMap map = st.map();
        return !st.building && map != null && map.inArena(attacker) && map.inArena(target);
    }

    /** True where the protected capital stands (overworld only). */
    public static boolean protects(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel sl) || sl.dimension() != Level.OVERWORLD) return false;
        CapitalState st = CapitalState.get(sl.getServer());
        return st.protect && st.contains(pos, 0);
    }

    public static Component name() {
        return Capital.text("name");
    }
}
