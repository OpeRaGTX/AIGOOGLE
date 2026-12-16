package io.github.operagtx.hearthholm.world.capital;

import io.github.operagtx.hearthholm.platform.HhEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import org.jetbrains.annotations.Nullable;

/** Keep vanilla's random spawn search from putting newcomers on the market roofs. Never change world
 * gamerules, existing players' saved locations, beds, other mods' respawn transitions or a custom spawn. */
final class CapitalArrival {
    private CapitalArrival() {}

    static void init() {
        HhEvents.PLAYER_JOIN.register(p -> {
            if (p.getRespawnConfig() != null || p.isSpectator() || p.getStats().getValue(Stats.CUSTOM, Stats.PLAY_TIME) != 0) return;
            ServerLevel level = p.level();
            CapitalMap map = platform(level, p.blockPosition());
            // Test for an actual saved position too, in case someone has reset this player's stats.
            if (map == null || level.getServer().getPlayerList().loadPlayerData(p.nameAndId()).isPresent()) return;
            BlockPos at = map.spawn;
            p.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, java.util.Set.of(), map.yaw, 0f, false);
        });
        NeoForge.EVENT_BUS.addListener((PlayerRespawnPositionEvent e) -> {
            var target = e.getTeleportTransition();
            if (e.isFromEndFight() || target != e.getOriginalTeleportTransition()
                    || !(e.getEntity() instanceof ServerPlayer p) || p.getRespawnConfig() != null) return;
            CapitalMap map = platform(target.newLevel(), BlockPos.containing(target.position()));
            if (map != null) e.setTeleportTransition(target.withPosition(Vec3.atBottomCenterOf(map.spawn)).withRotation(map.yaw, 0f));
        });
    }

    private static @Nullable CapitalMap platform(ServerLevel level, BlockPos candidate) {
        if (level.dimension() != Level.OVERWORLD) return null;
        CapitalState state = CapitalState.get(level.getServer());
        if (state.building || state.generation == 0) return null;
        CapitalMap map = state.map();
        if (map == null) return null;
        BlockPos pos = map.spawn;
        var spawn = level.getRespawnData();
        if (spawn.dimension() != Level.OVERWORLD || !pos.equals(spawn.pos()) || spawn.yaw() != map.yaw || spawn.pitch() != 0f) return null;
        int radius = Math.min(10, level.getGameRules().get(GameRules.RESPAWN_RADIUS));
        if (Math.abs(candidate.getX() - pos.getX()) > radius || Math.abs(candidate.getZ() - pos.getZ()) > radius) return null;
        if (!level.isLoaded(pos) || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())
                || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return null;
        return map;
    }
}
