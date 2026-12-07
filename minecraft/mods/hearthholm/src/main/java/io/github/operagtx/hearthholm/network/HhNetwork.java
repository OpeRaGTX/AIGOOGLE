package io.github.operagtx.hearthholm.network;

import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public final class HhNetwork {
    private HhNetwork() {}

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenTownHall.TYPE, Payloads.OpenTownHall.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OwnersView.TYPE, Payloads.OwnersView.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenSettler.TYPE, Payloads.OpenSettler.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenWorkSite.TYPE, Payloads.OpenWorkSite.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenOrders.TYPE, Payloads.OpenOrders.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenTrade.TYPE, Payloads.OpenTrade.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenBoard.TYPE, Payloads.OpenBoard.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenGazette.TYPE, Payloads.OpenGazette.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.TerritoryMapData.TYPE, Payloads.TerritoryMapData.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.MasterpiecesData.TYPE, Payloads.MasterpiecesData.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.RoadsData.TYPE, Payloads.RoadsData.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.EmbassyData.TYPE, Payloads.EmbassyData.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.TradingPostData.TYPE, Payloads.TradingPostData.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.TradeAction.TYPE, Payloads.TradeAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.BoardAction.TYPE, Payloads.BoardAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.OrderAction.TYPE, Payloads.OrderAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.TownHallAction.TYPE, Payloads.TownHallAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.SettlerAction.TYPE, Payloads.SettlerAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.WorkSiteAction.TYPE, Payloads.WorkSiteAction.CODEC);

        PayloadTypeRegistry.clientboundPlay().register(Payloads.ZoneMapData.TYPE, Payloads.ZoneMapData.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.ForemanSync.TYPE, Payloads.ForemanSync.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenQuestDialog.TYPE, Payloads.OpenQuestDialog.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.QuestWaypointSync.TYPE, Payloads.QuestWaypointSync.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenChestRole.TYPE, Payloads.OpenChestRole.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.ChestRolesSync.TYPE, Payloads.ChestRolesSync.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenTavern.TYPE, Payloads.OpenTavern.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenConstructionMenu.TYPE, Payloads.OpenConstructionMenu.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.BuildQueueSync.TYPE, Payloads.BuildQueueSync.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenMasterDialog.TYPE, Payloads.OpenMasterDialog.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenPersonalRequest.TYPE, Payloads.OpenPersonalRequest.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenMemorial.TYPE, Payloads.OpenMemorial.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenGolem.TYPE, Payloads.OpenGolem.CODEC);   // Q1
        PayloadTypeRegistry.serverboundPlay().register(Payloads.GolemAction.TYPE, Payloads.GolemAction.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenLab.TYPE, Payloads.OpenLab.CODEC);   // W1
        PayloadTypeRegistry.serverboundPlay().register(Payloads.LabAction.TYPE, Payloads.LabAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.OffhandAttack.TYPE, Payloads.OffhandAttack.CODEC);   // W2
        PayloadTypeRegistry.clientboundPlay().register(Payloads.DualWieldSync.TYPE, Payloads.DualWieldSync.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.BladeArt.TYPE, Payloads.BladeArt.CODEC);   // W3
        PayloadTypeRegistry.clientboundPlay().register(Payloads.MemorialsSync.TYPE, Payloads.MemorialsSync.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.SeasonSync.TYPE, Payloads.SeasonSync.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenExpedition.TYPE, Payloads.OpenExpedition.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenVillageElder.TYPE, Payloads.OpenVillageElder.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenVillageMessenger.TYPE, Payloads.OpenVillageMessenger.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.ZoneMapRequest.TYPE, Payloads.ZoneMapRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.ZoneEdit.TYPE, Payloads.ZoneEdit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.QuestAction.TYPE, Payloads.QuestAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.SetChestRole.TYPE, Payloads.SetChestRole.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.TavernOrderAction.TYPE, Payloads.TavernOrderAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.EnqueueBuild.TYPE, Payloads.EnqueueBuild.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.BuildQueueAction.TYPE, Payloads.BuildQueueAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.OpenConstructionRequest.TYPE, Payloads.OpenConstructionRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.MasterAction.TYPE, Payloads.MasterAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.PersonalRequestAction.TYPE, Payloads.PersonalRequestAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.DedicateMemorial.TYPE, Payloads.DedicateMemorial.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.DispatchExpedition.TYPE, Payloads.DispatchExpedition.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.VillageElderAction.TYPE, Payloads.VillageElderAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.VillageMessengerAction.TYPE, Payloads.VillageMessengerAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.TerritoryMapRequest.TYPE, Payloads.TerritoryMapRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.TerritoryEdit.TYPE, Payloads.TerritoryEdit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.MasterpiecesRequest.TYPE, Payloads.MasterpiecesRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.MasterpiecesAction.TYPE, Payloads.MasterpiecesAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.RoadsRequest.TYPE, Payloads.RoadsRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.RoadsAction.TYPE, Payloads.RoadsAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.EmbassyRequest.TYPE, Payloads.EmbassyRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.EmbassyAction.TYPE, Payloads.EmbassyAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.TradingPostAction.TYPE, Payloads.TradingPostAction.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Payloads.EmbassyRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.handleRequest(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.EmbassyAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.handleAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.TradingPostAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.diplomacy.TradingPosts.handleAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.RoadsRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.road.Roads.handleRequest(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.RoadsAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.road.Roads.handleAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.MasterpiecesRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Treasury.handleRequest(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.MasterpiecesAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Treasury.handleAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.TerritoryMapRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.settlement.TerritoryMask.handleRequest(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.TerritoryEdit.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.settlement.TerritoryMask.handleEdit(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.VillageElderAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.world.village.VillageManager.handleElderAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.VillageMessengerAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.world.village.VillageAid.handleMessengerAction(ctx.player(), p.entityId(), p.action())));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.DispatchExpedition.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.expedition.Expeditions.handleDispatch(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.DedicateMemorial.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Memorials.dedicate(ctx.player(), p.pos(), p.heroId())));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.PersonalRequestAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.social.PersonalRequests.handleAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.OffhandAttack.TYPE,   // W2
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.combat.DualWield.handleOffhandAttack(ctx.player(), p.entityId())));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.BladeArt.TYPE,   // W3
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.combat.BladeArts.handle(ctx.player(), p.kind())));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.LabAction.TYPE,   // W1
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.lab.Lab.handle(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.GolemAction.TYPE,   // Q1
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.entity.golem.Golems.handleAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.MasterAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.TavernMasters.handleAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.TavernOrderAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleTavernOrder(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.EnqueueBuild.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleEnqueueBuild(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.BuildQueueAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleBuildQueueAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.OpenConstructionRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.openConstructionMenu(ctx.player(), p.queueTab(), p.stakePos())));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.SetChestRole.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleSetChestRole(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.ZoneMapRequest.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.zone.ZoneMapService.handleRequest(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.ZoneEdit.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.zone.ZoneMapService.handleEdit(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.QuestAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleQuestAction(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.TownHallAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleTownHall(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.SettlerAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleSettler(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.OrderAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleOrders(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.WorkSiteAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> SettlementService.handleWorkSite(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.TradeAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Caravan.handle(ctx.player(), p)));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.BoardAction.TYPE,
                (p, ctx) -> ctx.server().execute(() -> io.github.operagtx.hearthholm.town.Quests.handle(ctx.player(), p)));
    }
}
