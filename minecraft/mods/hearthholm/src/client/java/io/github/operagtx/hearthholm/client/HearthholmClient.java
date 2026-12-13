package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.render.SettlerRenderer;
import io.github.operagtx.hearthholm.client.screen.OrdersScreen;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.client.screen.WorkSiteScreen;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModEntities;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Client entry point: renderers, model layers, screens and particles go through mod-bus events (registries are filled by then). */
@Mod(value = Hearthholm.MOD_ID, dist = Dist.CLIENT)
public final class HearthholmClient {
    public HearthholmClient(IEventBus modBus, ModContainer container) {
        IEventBus game = NeoForge.EVENT_BUS;
        ClientPerf.load();   // PERF4: settler detail distances, light mode
        modBus.addListener(ClientNet::onRegisterHandlers);
        modBus.addListener(HearthholmClient::onRenderers);
        modBus.addListener(HearthholmClient::onLayers);
        modBus.addListener(HearthholmClient::onScreens);
        modBus.addListener((RegisterParticleProvidersEvent e) -> io.github.operagtx.hearthholm.client.particle.HearthParticles.register(e));
        modBus.addListener(HudLayers::onRegisterLayers);
        // W1: the engineer's machines
        PlaneHud.register();
        TownBanner.register();   // VIS5
        ClientWar.register();   // WAR2
        ClientDualWield.register();   // W2
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenGolem.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.GolemScreen.show(p.entityId())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenTrade.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TradeScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenMasterDialog.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.MasterDialogScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenPersonalRequest.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.PersonalRequestScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenMemorial.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.MemorialScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.MemorialsSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.render.MemorialRenderer.update(p.markers())));
        ClientNet.receive(Payloads.TreasuryView.TYPE, (p, ctx) -> ctx.client().execute(() ->
                io.github.operagtx.hearthholm.client.screen.StateTreasuryScreen.show(p)));
        ClientNet.receive(Payloads.ContractView.TYPE, (p, ctx) -> ctx.client().execute(() ->   // ORD1
                io.github.operagtx.hearthholm.client.screen.ContractBoardScreen.show(p)));
        ClientNet.receive(Payloads.PathView.TYPE, (p, ctx) -> ctx.client().execute(() ->   // NEW1
                io.github.operagtx.hearthholm.client.path.FounderPathClient.receive(p)));
        ClientNet.receive(Payloads.TourneyView.TYPE, (p, ctx) -> ctx.client().execute(() ->   // TRN1
                io.github.operagtx.hearthholm.client.screen.TournamentScreen.show(p)));
        ClientNet.receive(Payloads.AuctionView.TYPE, (p, ctx) -> ctx.client().execute(() -> {
            if (ctx.client().gui.screen() instanceof io.github.operagtx.hearthholm.client.screen.AuctionScreen screen)
                screen.update(p);
        }));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenBoard.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.BoardScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenTownHall.TYPE,
                (p, ctx) -> ctx.client().execute(() -> TownHallScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OwnersView.TYPE,
                (p, ctx) -> ctx.client().execute(() -> TownHallScreen.showOwners(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenSettler.TYPE,
                (p, ctx) -> ctx.client().execute(() -> SettlerScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenWorkSite.TYPE,
                (p, ctx) -> ctx.client().execute(() -> WorkSiteScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.ZoneMapData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ZoneMapScreen.show(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenOrders.TYPE,
                (p, ctx) -> ctx.client().execute(() -> OrdersScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenTavern.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TavernScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenConstructionMenu.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ConstructionScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.BuildQueueSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> HammerPlacement.updateQueuedGhosts(p.ghosts())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenQuestDialog.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.QuestDialogScreen.show(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.QuestWaypointSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer.update(p.questId(), p.pos(), p.label())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.ForemanSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> ForemanPreview.update(p.mode(), p.firstCorner(), p.tasks())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenChestRole.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ChestRoleScreen.show(p.pos(), p.role())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.ChestRolesSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.render.ChestBadgeRenderer.update(p.roles())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.SeasonSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> ClientSeason.update(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.MusicMood.TYPE,   // VIS5
                (p, ctx) -> ctx.client().execute(() -> {
                    ClientMusic.setMood(p.mood());
                    TownBanner.onTown(p.townId(), p.town(), p.residents(), p.founder());
                }));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenLab.TYPE,   // W1
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.LabScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.WarView.TYPE,   // WAR1
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.WarTableScreen.show(p.tag())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenExpedition.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ExpeditionScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenVillageElder.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.VillageElderScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenVillageMessenger.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.VillageMessengerScreen.show(p.view())));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.OpenGazette.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.GazetteScreen.show(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.TerritoryMapData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TerritoryMapScreen.show(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.MasterpiecesData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.MasterpiecesScreen.show(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.RoadsData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.RoadsScreen.show(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.EmbassyData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.EmbassyScreen.show(p)));
        io.github.operagtx.hearthholm.client.ClientNet.receive(Payloads.TradingPostData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TradingPostScreen.show(p)));
        io.github.operagtx.hearthholm.item.ChronicleItem.OPENER = io.github.operagtx.hearthholm.client.screen.ChronicleScreen::open;
        io.github.operagtx.hearthholm.item.ConstructionHammerItem.CLIENT_RIGHT_CLICK = HammerPlacement::onRightClick;
        game.addListener((net.neoforged.neoforge.event.entity.player.ItemTooltipEvent ev) -> {
            var stack = ev.getItemStack();
            var lines = ev.getToolTip();   // R6 hints
            int mark = stack.getOrDefault(io.github.operagtx.hearthholm.registry.ModComponents.COOK_MARK, 0);
            if (mark != 0) lines.add(net.minecraft.network.chat.Component.translatable((mark & 2) != 0 ? "item.hearthholm.tip.festive" : "item.hearthholm.tip.hearty"));
            if (stack.getItem() instanceof io.github.operagtx.hearthholm.item.GolemHeartItem || stack.is(io.github.operagtx.hearthholm.registry.ModBlocks.IRON_TRAP.asItem())) {
                lines.add(net.minecraft.network.chat.Component.translatable(stack.getItem().getDescriptionId() + ".tip").withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        });
        game.addListener((ClientTickEvent.Post ev) -> ZonePreview.tick(Minecraft.getInstance()));
        game.addListener((ClientTickEvent.Post ev) -> HammerPlacement.tick(Minecraft.getInstance()));
        game.addListener((ClientTickEvent.Post ev) -> ClientMusic.tickAmbience(Minecraft.getInstance()));   // VIS5 fireflies
        game.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut ev) -> {
            io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer.update(null, null, net.minecraft.network.chat.Component.empty());
            io.github.operagtx.hearthholm.client.render.MemorialRenderer.clear();
            HammerPlacement.reset();
            ClientSeason.reset();
            ClientMusic.reset();
            TownBanner.reset();
            ClientWar.reset();
        });
        game.addListener(ForemanPreview::render);
        game.addListener(HammerPlacement::render);
        game.addListener(io.github.operagtx.hearthholm.client.render.GhostRenderer::render);   // VIS2
        game.addListener(ClientMusic::onSelect);   // VIS5
        game.addListener(io.github.operagtx.hearthholm.client.render.ChestBadgeRenderer::render);
        game.addListener(io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer::render);
    }

    private static void onRenderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(ModEntities.SETTLER, SettlerRenderer::new);
        e.registerEntityRenderer(ModEntities.ASH_RAIDER, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        e.registerEntityRenderer(ModEntities.ASH_ARSONIST, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        e.registerEntityRenderer(ModEntities.ASH_ARCHER, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        e.registerEntityRenderer(ModEntities.ASH_BRUTE, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        e.registerEntityRenderer(ModEntities.ASH_CHIEFTAIN, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        e.registerEntityRenderer(ModEntities.SAMURAI, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);   // W8
        e.registerEntityRenderer(ModEntities.NINJA, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        e.registerEntityRenderer(ModEntities.SHADOW_CLONE, io.github.operagtx.hearthholm.client.render.ShadowCloneRenderer::new);
        e.registerEntityRenderer(ModEntities.RIFT_WISP, io.github.operagtx.hearthholm.client.render.RiftWispRenderer::new);
        e.registerEntityRenderer(ModEntities.SHEPHERD_DOG, io.github.operagtx.hearthholm.client.render.ShepherdDogRenderer::new);
        e.registerEntityRenderer(ModEntities.STONE_GOLEM, io.github.operagtx.hearthholm.client.render.StoneGolemRenderer::new);
        e.registerEntityRenderer(ModEntities.CROP_DUSTER, io.github.operagtx.hearthholm.client.render.CropDusterRenderer::new);
        e.registerEntityRenderer(ModEntities.BALLISTA, io.github.operagtx.hearthholm.client.render.BallistaRenderer::new);
        e.registerEntityRenderer(ModEntities.WAR_CART, io.github.operagtx.hearthholm.client.render.WarCartRenderer::new);   // WAR3
        e.registerEntityRenderer(ModEntities.PET_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.PetGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.StoneGolemModel.LAYER)), 0.6f,
                io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/pet_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/stone_golem_eyes.png"), 1f));
        e.registerEntityRenderer(ModEntities.FLOWER_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel.LAYER)), 0.45f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/flower_golem.png"), null, 1f));
        e.registerEntityRenderer(ModEntities.GIANT_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel.LAYER)), 1.3f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/giant_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/giant_golem_eyes.png"), 1.4f));
        e.registerEntityRenderer(ModEntities.RIFT_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel.LAYER)), 0.6f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/rift_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/rift_golem_eyes.png"), 1f));
        e.registerEntityRenderer(ModEntities.WOOD_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel.LAYER)), 0.8f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/wood_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/wood_golem_eyes.png"), 1f));
        e.registerEntityRenderer(ModEntities.SHARD_SPIRIT, io.github.operagtx.hearthholm.client.render.golem.ShardSpiritRenderer::new);
        e.registerEntityRenderer(ModEntities.SEAT, io.github.operagtx.hearthholm.client.render.SeatRenderer::new);
        e.registerEntityRenderer(ModEntities.TRADER, io.github.operagtx.hearthholm.client.render.TraderRenderer::new);
        e.registerEntityRenderer(ModEntities.TAVERN_MASTER, io.github.operagtx.hearthholm.client.render.TavernMasterRenderer::new);
        e.registerBlockEntityRenderer(
                io.github.operagtx.hearthholm.registry.ModBlockEntities.MEMORIAL_STONE,
                io.github.operagtx.hearthholm.client.render.MemorialStoneBlockEntityRenderer::new);
    }

    private static void onLayers(EntityRenderersEvent.RegisterLayerDefinitions e) {
        e.registerLayerDefinition(
                io.github.operagtx.hearthholm.client.render.RiftWispModel.LAYER, io.github.operagtx.hearthholm.client.render.RiftWispModel::createLayer);
        e.registerLayerDefinition(   // R6
                io.github.operagtx.hearthholm.client.render.StoneGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.StoneGolemModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.ShepherdDogModel.LAYER, io.github.operagtx.hearthholm.client.render.ShepherdDogModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.CropDusterModel.LAYER, io.github.operagtx.hearthholm.client.render.CropDusterModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.BallistaModel.LAYER, io.github.operagtx.hearthholm.client.render.BallistaModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.WarCartModel.LAYER, io.github.operagtx.hearthholm.client.render.WarCartModel::createLayer);   // WAR3
        // Q1: the pet golem and the town golems
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel::createLayer);
        e.registerLayerDefinition(io.github.operagtx.hearthholm.client.render.golem.ShardSpiritModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.ShardSpiritModel::createLayer);
    }

    private static void onScreens(RegisterMenuScreensEvent e) {
        e.register(io.github.operagtx.hearthholm.registry.ModMenus.AUCTION,
                io.github.operagtx.hearthholm.client.screen.AuctionScreen::new);
        e.register(io.github.operagtx.hearthholm.registry.ModMenus.SETTLER,
                io.github.operagtx.hearthholm.client.screen.SettlerInventoryScreen::new);
    }
}
