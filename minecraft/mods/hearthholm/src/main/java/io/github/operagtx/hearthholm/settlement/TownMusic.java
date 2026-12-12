package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.network.Net;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.threat.RaidState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave VIS5: once a second tells each player which music fits where they stand: a settlement's own tunes,
 * its festival jig, or war drums while a raid is on it, and which settlement it is (for the entry banner).
 * Sent only when it changes; the client picks the track and shows the banner.
 */
public final class TownMusic {
    public static final int NONE = 0, TOWN = 1, FESTIVAL = 2, BATTLE = 3;
    private static final int RAID_REACH = 48;
    private static final Map<UUID, String> SENT = new HashMap<>();

    private TownMusic() {}

    public static void tick(MinecraftServer server) {
        SettlementManager mgr = SettlementManager.get(server);
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            Settlement at = mgr.at(sp.level().dimension(), sp.blockPosition());
            int mood = moodFor(mgr, sp);
            String key = mood + "|" + (at == null ? "" : at.id.toString());
            String old = SENT.put(sp.getUUID(), key);
            if (key.equals(old)) continue;
            Net.send(sp, at == null
                    ? new Payloads.MusicMood(mood, "", net.minecraft.network.chat.Component.empty(), 0, "")
                    : new Payloads.MusicMood(mood, at.id.toString(), at.displayName(), at.residents.size(), at.ownerName == null ? "" : at.ownerName));
        }
        if (SENT.size() > server.getPlayerList().getPlayerCount() * 2 + 8) {
            SENT.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        }
    }

    public static int moodFor(SettlementManager mgr, ServerPlayer sp) {
        ServerLevel level = (ServerLevel) sp.level();
        Settlement near = mgr.near(level.dimension(), sp.blockPosition(), RAID_REACH);
        if (near != null && near.raid.phase == RaidState.ACTIVE) return BATTLE;
        Settlement at = mgr.at(level.dimension(), sp.blockPosition());
        if (at == null) return NONE;
        return Festival.active(level, at) ? FESTIVAL : TOWN;
    }

    /** Forget what was sent (the player rejoined): the next tick sends the mood again. */
    public static void forget(UUID player) { SENT.remove(player); }
}
