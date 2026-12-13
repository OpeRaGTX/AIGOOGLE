package io.github.operagtx.hearthholm.town.tournament;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Net;
import io.github.operagtx.hearthholm.network.Payloads.TourneyAction;
import io.github.operagtx.hearthholm.network.Payloads.TourneyFighter;
import io.github.operagtx.hearthholm.network.Payloads.TourneySide;
import io.github.operagtx.hearthholm.network.Payloads.TourneyView;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.kingdom.KingdomSeason;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** TRN1: the tournament table screen - the state of the match, the player's fighters, sign up, bets. */
public final class TournamentNet {
    private TournamentNet() {}

    static TourneyFighter fighter(SettlerEntity e, boolean out) {
        return new TourneyFighter(e.getUUID(), e.getName().getString(), e.professionId().toString(), e.level(e.professionId()),
                e.getHealth(), e.getMaxHealth(), out);
    }

    static TourneySide side(MinecraftServer server, Tournament t, int s) {
        var side = t.sides[s];
        if (!side.present()) return new TourneySide("", "", 0, ItemStack.EMPTY, t.pool(s), List.of());
        List<TourneyFighter> fs = new ArrayList<>();
        for (UUID id : side.fighters) {
            SettlerEntity e = Tournament.find(server, id);
            if (e != null) fs.add(fighter(e, side.out.contains(id) || Tournament.out(e)));
            else fs.add(new TourneyFighter(id, "?", "", 1, 0, 1, true));
        }
        return new TourneySide(side.name, side.townName, side.marks, side.items, t.pool(s), fs);
    }

    public static void send(ServerPlayer p, String msg) {
        var server = p.level().getServer();
        var t = Tournament.get(server);
        Settlement home = KingdomSeason.home(server, p.getUUID());
        List<TourneyFighter> mine = new ArrayList<>();
        if (home != null) for (SettlerEntity e : Tournament.candidates(server, home)) mine.add(fighter(e, false));
        boolean ownA = home != null && home.id.equals(t.sides[Tournament.A].town);
        int flags = (t.phase == Tournament.IDLE && t.arenaSet() && home != null ? 1 : 0)
                | (t.phase == Tournament.OPEN && home != null && !ownA ? 2 : 0)
                | (t.phase == Tournament.OPEN && (p.getUUID().equals(t.sides[Tournament.A].player)
                    || net.minecraft.commands.Commands.LEVEL_GAMEMASTERS.check(p.permissions())) ? 4 : 0)
                | (t.phase == Tournament.COUNTDOWN ? 8 : 0);
        long left = t.phase == Tournament.IDLE ? 0 : Math.max(0, t.deadline - Tournament.now(server)) / 20;
        Net.send(p, new TourneyView(t.phase, t.format, (int) left, t.arenaSet(), flags,
                t.betOf(p.getUUID(), Tournament.A), t.betOf(p.getUUID(), Tournament.B), AuctionState.get(server).balance(p.getUUID()),
                msg, t.last, side(server, t, Tournament.A), side(server, t, Tournament.B), mine));
    }

    public static void handle(ServerPlayer p, TourneyAction a) {
        var t = Tournament.get(p.level().getServer());
        if (!t.nearTablePublic(p)) return;
        String err = switch (a.mode()) {
            case TourneyAction.ANNOUNCE -> Tournament.announce(p, a.format(), a.marks(), a.items(), a.picks());
            case TourneyAction.JOIN -> Tournament.join(p, a.picks());
            case TourneyAction.WITHDRAW -> Tournament.withdraw(p);
            case TourneyAction.BET -> Tournament.bet(p, a.side(), a.marks());
            default -> null;
        };
        if (err == null && a.mode() != TourneyAction.VIEW && a.mode() != TourneyAction.WITHDRAW)
            io.github.operagtx.hearthholm.town.path.FounderPath.did(p, io.github.operagtx.hearthholm.town.path.FounderPath.TOURNEY);
        send(p, a.mode() == TourneyAction.VIEW ? "" : err == null ? "ok" : err);
    }

    public static Component status(MinecraftServer server, Tournament t) {
        if (!t.arenaSet()) return Tournament.text("info_no_arena");
        long left = Math.max(0, t.deadline - Tournament.now(server)) / 20;
        return switch (t.phase) {
            case Tournament.OPEN -> Tournament.text("info_open", t.sides[0].townName, t.format, t.format, Tournament.stake(t.sides[0]), left / 60, left % 60);
            case Tournament.COUNTDOWN -> Tournament.text("info_countdown", t.sides[0].townName, t.sides[1].townName, left / 60, left % 60);
            case Tournament.FIGHT -> Tournament.text("info_fight", t.sides[0].townName, t.standing(server, 0), t.sides[1].townName, t.standing(server, 1), left / 60, left % 60);
            default -> Tournament.text("info_idle", t.last);
        };
    }
}
