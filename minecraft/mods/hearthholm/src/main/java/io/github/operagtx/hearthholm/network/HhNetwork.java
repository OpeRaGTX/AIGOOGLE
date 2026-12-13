package io.github.operagtx.hearthholm.network;

import io.github.operagtx.hearthholm.settlement.SettlementService;

public final class HhNetwork {
    /** Mod-bus listener: hands every payload type to NeoForge. */
    public static void onRegisterPayloads(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        Net.onRegisterPayloads(event);
    }

    private HhNetwork() {}

    public static void init() {
        Net.clientbound(Payloads.TreasuryView.TYPE, Payloads.TreasuryView.CODEC);
        Net.clientbound(Payloads.ContractView.TYPE, Payloads.ContractView.CODEC);   // ORD1
        Net.clientbound(Payloads.TourneyView.TYPE, Payloads.TourneyView.CODEC);   // TRN1
        Net.clientbound(Payloads.PathView.TYPE, Payloads.PathView.CODEC);   // NEW1
        Net.serverbound(Payloads.TourneyAction.TYPE, Payloads.TourneyAction.CODEC);
        Net.receive(Payloads.TourneyAction.TYPE, (p, ctx) -> ctx.server().execute(() ->
                io.github.operagtx.hearthholm.town.tournament.TournamentNet.handle(ctx.player(), p)));
        Net.serverbound(Payloads.ContractAction.TYPE, Payloads.ContractAction.CODEC);
        Net.receive(Payloads.ContractAction.TYPE, (p, ctx) -> ctx.server().execute(() ->
                io.github.operagtx.hearthholm.town.orders.KingdomOrders.handle(ctx.player(), p)));
        Net.serverbound(Payloads.TreasuryAction.TYPE, Payloads.TreasuryAction.CODEC);
        Net.receive(Payloads.TreasuryAction.TYPE, (p, ctx) -> ctx.server().execute(() ->
                io.github.operagtx.hearthholm.town.auction.StateTreasury.handle(ctx.player(), p)));
        Net.clientbound(Payloads.AuctionView.TYPE, Payloads.AuctionView.CODEC);
        Net.serverbound(Payloads.AuctionAction.TYPE, Payloads.AuctionAction.CODEC);
        Net.receive(Payloads.AuctionAction.TYPE, (p, ctx) -> ctx.server().execute(() ->
                io.github.operagtx.hearthholm.town.auction.AuctionActions.handle(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenTownHall.TYPE, Payloads.OpenTownHall.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OwnersView.TYPE, Payloads.OwnersView.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenSettler.TYPE, Payloads.OpenSettler.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenWorkSite.TYPE, Payloads.OpenWorkSite.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenOrders.TYPE, Payloads.OpenOrders.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenTrade.TYPE, Payloads.OpenTrade.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenBoard.TYPE, Payloads.OpenBoard.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenGazette.TYPE, Payloads.OpenGazette.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.TerritoryMapData.TYPE, Payloads.TerritoryMapData.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.MasterpiecesData.TYPE, Payloads.MasterpiecesData.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.RoadsData.TYPE, Payloads.RoadsData.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.EmbassyData.TYPE, Payloads.EmbassyData.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.TradingPostData.TYPE, Payloads.TradingPostData.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.TradeAction.TYPE, Payloads.TradeAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.BoardAction.TYPE, Payloads.BoardAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.OrderAction.TYPE, Payloads.OrderAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.TownHallAction.TYPE, Payloads.TownHallAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.SettlerAction.TYPE, Payloads.SettlerAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.WorkSiteAction.TYPE, Payloads.WorkSiteAction.CODEC);

        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.ZoneMapData.TYPE, Payloads.ZoneMapData.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.ForemanSync.TYPE, Payloads.ForemanSync.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenQuestDialog.TYPE, Payloads.OpenQuestDialog.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.QuestWaypointSync.TYPE, Payloads.QuestWaypointSync.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenChestRole.TYPE, Payloads.OpenChestRole.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.ChestRolesSync.TYPE, Payloads.ChestRolesSync.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenTavern.TYPE, Payloads.OpenTavern.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenConstructionMenu.TYPE, Payloads.OpenConstructionMenu.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.BuildQueueSync.TYPE, Payloads.BuildQueueSync.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenMasterDialog.TYPE, Payloads.OpenMasterDialog.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenPersonalRequest.TYPE, Payloads.OpenPersonalRequest.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenMemorial.TYPE, Payloads.OpenMemorial.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenGolem.TYPE, Payloads.OpenGolem.CODEC);   // Q1
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.GolemAction.TYPE, Payloads.GolemAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenLab.TYPE, Payloads.OpenLab.CODEC);   // W1
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.LabAction.TYPE, Payloads.LabAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.OffhandAttack.TYPE, Payloads.OffhandAttack.CODEC);   // W2
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.DualWieldSync.TYPE, Payloads.DualWieldSync.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.BladeArt.TYPE, Payloads.BladeArt.CODEC);   // W3
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.MemorialsSync.TYPE, Payloads.MemorialsSync.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.SeasonSync.TYPE, Payloads.SeasonSync.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.MusicMood.TYPE, Payloads.MusicMood.CODEC);   // VIS5
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenExpedition.TYPE, Payloads.OpenExpedition.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.WarView.TYPE, Payloads.WarView.CODEC);   // WAR1
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.WarAction.TYPE, Payloads.WarAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenVillageElder.TYPE, Payloads.OpenVillageElder.CODEC);
        io.github.operagtx.hearthholm.network.Net.clientbound(Payloads.OpenVillageMessenger.TYPE, Payloads.OpenVillageMessenger.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.ZoneMapRequest.TYPE, Payloads.ZoneMapRequest.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.ZoneEdit.TYPE, Payloads.ZoneEdit.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.QuestAction.TYPE, Payloads.QuestAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.SetChestRole.TYPE, Payloads.SetChestRole.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.TavernOrderAction.TYPE, Payloads.TavernOrderAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.EnqueueBuild.TYPE, Payloads.EnqueueBuild.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.BuildQueueAction.TYPE, Payloads.BuildQueueAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.OpenConstructionRequest.TYPE, Payloads.OpenConstructionRequest.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.MasterAction.TYPE, Payloads.MasterAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.PersonalRequestAction.TYPE, Payloads.PersonalRequestAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.DedicateMemorial.TYPE, Payloads.DedicateMemorial.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.DispatchExpedition.TYPE, Payloads.DispatchExpedition.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.VillageElderAction.TYPE, Payloads.VillageElderAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.VillageMessengerAction.TYPE, Payloads.VillageMessengerAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.TerritoryMapRequest.TYPE, Payloads.TerritoryMapRequest.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.TerritoryEdit.TYPE, Payloads.TerritoryEdit.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.MasterpiecesRequest.TYPE, Payloads.MasterpiecesRequest.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.MasterpiecesAction.TYPE, Payloads.MasterpiecesAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.RoadsRequest.TYPE, Payloads.RoadsRequest.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.RoadsAction.TYPE, Payloads.RoadsAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.EmbassyRequest.TYPE, Payloads.EmbassyRequest.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.EmbassyAction.TYPE, Payloads.EmbassyAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.serverbound(Payloads.TradingPostAction.TYPE, Payloads.TradingPostAction.CODEC);
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.EmbassyRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.handleRequest(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.EmbassyAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.handleAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.TradingPostAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.diplomacy.TradingPosts.handleAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.RoadsRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.road.Roads.handleRequest(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.RoadsAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.road.Roads.handleAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.MasterpiecesRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Treasury.handleRequest(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.MasterpiecesAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Treasury.handleAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.TerritoryMapRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.settlement.TerritoryMask.handleRequest(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.TerritoryEdit.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.settlement.TerritoryMask.handleEdit(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.VillageElderAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.world.village.VillageManager.handleElderAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.VillageMessengerAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.world.village.VillageAid.handleMessengerAction(ctx.player(), p.entityId(), p.action())));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.DispatchExpedition.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.expedition.Expeditions.handleDispatch(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.DedicateMemorial.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Memorials.dedicate(ctx.player(), p.pos(), p.heroId())));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.PersonalRequestAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.social.PersonalRequests.handleAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.OffhandAttack.TYPE,   // W2
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.combat.DualWield.handleOffhandAttack(ctx.player(), p.entityId())));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.BladeArt.TYPE,   // W3
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.combat.BladeArts.handle(ctx.player(), p.kind())));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.LabAction.TYPE,   // W1
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.lab.Lab.handle(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.GolemAction.TYPE,   // Q1
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.entity.golem.Golems.handleAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.MasterAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.TavernMasters.handleAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.TavernOrderAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleTavernOrder(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.EnqueueBuild.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleEnqueueBuild(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.BuildQueueAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleBuildQueueAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.OpenConstructionRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.openConstructionMenu(ctx.player(), p.queueTab(), p.stakePos())));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.SetChestRole.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleSetChestRole(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.ZoneMapRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.zone.ZoneMapService.handleRequest(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.ZoneEdit.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.zone.ZoneMapService.handleEdit(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.QuestAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleQuestAction(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.TownHallAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleTownHall(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.SettlerAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleSettler(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.OrderAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleOrders(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.WorkSiteAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleWorkSite(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.TradeAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Caravan.handle(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.BoardAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Quests.handle(ctx.player(), p)));
        io.github.operagtx.hearthholm.network.Net.receive(Payloads.WarAction.TYPE,   // WAR1
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.war.WarTable.handle(ctx.player(), p.tag())));
    }
}
