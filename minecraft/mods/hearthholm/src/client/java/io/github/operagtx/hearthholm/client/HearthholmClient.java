package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.render.SettlerRenderer;
import io.github.operagtx.hearthholm.client.screen.OrdersScreen;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.client.screen.WorkSiteScreen;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public final class HearthholmClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModEntities.SETTLER, SettlerRenderer::new);
        EntityRendererRegistry.register(ModEntities.ASH_RAIDER, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        EntityRendererRegistry.register(ModEntities.ASH_ARSONIST, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        EntityRendererRegistry.register(ModEntities.ASH_ARCHER, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        EntityRendererRegistry.register(ModEntities.ASH_BRUTE, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        EntityRendererRegistry.register(ModEntities.ASH_CHIEFTAIN, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        EntityRendererRegistry.register(ModEntities.SAMURAI, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);   // W8
        EntityRendererRegistry.register(ModEntities.NINJA, io.github.operagtx.hearthholm.client.render.AshbornRenderer::new);
        EntityRendererRegistry.register(ModEntities.SHADOW_CLONE, io.github.operagtx.hearthholm.client.render.ShadowCloneRenderer::new);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(
                io.github.operagtx.hearthholm.client.render.RiftWispModel.LAYER, io.github.operagtx.hearthholm.client.render.RiftWispModel::createLayer);
        EntityRendererRegistry.register(ModEntities.RIFT_WISP, io.github.operagtx.hearthholm.client.render.RiftWispRenderer::new);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(   // R6
                io.github.operagtx.hearthholm.client.render.StoneGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.StoneGolemModel::createLayer);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.ShepherdDogModel.LAYER, io.github.operagtx.hearthholm.client.render.ShepherdDogModel::createLayer);
        EntityRendererRegistry.register(ModEntities.SHEPHERD_DOG, io.github.operagtx.hearthholm.client.render.ShepherdDogRenderer::new);
        EntityRendererRegistry.register(ModEntities.STONE_GOLEM, io.github.operagtx.hearthholm.client.render.StoneGolemRenderer::new);
        // W1: the engineer's machines
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.CropDusterModel.LAYER, io.github.operagtx.hearthholm.client.render.CropDusterModel::createLayer);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.BallistaModel.LAYER, io.github.operagtx.hearthholm.client.render.BallistaModel::createLayer);
        EntityRendererRegistry.register(ModEntities.CROP_DUSTER, io.github.operagtx.hearthholm.client.render.CropDusterRenderer::new);
        EntityRendererRegistry.register(ModEntities.BALLISTA, io.github.operagtx.hearthholm.client.render.BallistaRenderer::new);
        PlaneHud.register();
        ClientDualWield.register();   // W2
        // Q1: the pet golem and the town golems
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel::createLayer);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel::createLayer);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel::createLayer);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel::createLayer);
        net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(io.github.operagtx.hearthholm.client.render.golem.ShardSpiritModel.LAYER, io.github.operagtx.hearthholm.client.render.golem.ShardSpiritModel::createLayer);
        EntityRendererRegistry.register(ModEntities.PET_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.PetGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.StoneGolemModel.LAYER)), 0.6f,
                io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/pet_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/stone_golem_eyes.png"), 1f));
        EntityRendererRegistry.register(ModEntities.FLOWER_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.FlowerGolemModel.LAYER)), 0.45f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/flower_golem.png"), null, 1f));
        EntityRendererRegistry.register(ModEntities.GIANT_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.GiantGolemModel.LAYER)), 1.3f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/giant_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/giant_golem_eyes.png"), 1.4f));
        EntityRendererRegistry.register(ModEntities.RIFT_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.RiftGolemModel.LAYER)), 0.6f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/rift_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/rift_golem_eyes.png"), 1f));
        EntityRendererRegistry.register(ModEntities.WOOD_GOLEM, ctx -> new io.github.operagtx.hearthholm.client.render.golem.TownGolemRenderer<>(ctx,
                new io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel(ctx.bakeLayer(io.github.operagtx.hearthholm.client.render.golem.WoodGolemModel.LAYER)), 0.8f, io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/wood_golem.png"), io.github.operagtx.hearthholm.Hearthholm.id("textures/entity/wood_golem_eyes.png"), 1f));
        EntityRendererRegistry.register(ModEntities.SHARD_SPIRIT, io.github.operagtx.hearthholm.client.render.golem.ShardSpiritRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenGolem.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.GolemScreen.show(p.entityId())));
        net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack, ctx, flag, lines) -> {   // R6 hints
            int mark = stack.getOrDefault(io.github.operagtx.hearthholm.registry.ModComponents.COOK_MARK, 0);
            if (mark != 0) lines.add(net.minecraft.network.chat.Component.translatable((mark & 2) != 0 ? "item.hearthholm.tip.festive" : "item.hearthholm.tip.hearty"));
            if (stack.getItem() instanceof io.github.operagtx.hearthholm.item.GolemHeartItem || stack.is(io.github.operagtx.hearthholm.registry.ModBlocks.IRON_TRAP.asItem())) {
                lines.add(net.minecraft.network.chat.Component.translatable(stack.getItem().getDescriptionId() + ".tip").withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        });
        EntityRendererRegistry.register(ModEntities.SEAT, io.github.operagtx.hearthholm.client.render.SeatRenderer::new);
        EntityRendererRegistry.register(ModEntities.TRADER, io.github.operagtx.hearthholm.client.render.TraderRenderer::new);
        EntityRendererRegistry.register(ModEntities.TAVERN_MASTER, io.github.operagtx.hearthholm.client.render.TavernMasterRenderer::new);
        net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry.register(
                io.github.operagtx.hearthholm.registry.ModBlockEntities.MEMORIAL_STONE,
                io.github.operagtx.hearthholm.client.render.MemorialStoneBlockEntityRenderer::new);
        net.minecraft.client.gui.screens.MenuScreens.register(io.github.operagtx.hearthholm.registry.ModMenus.SETTLER,
                io.github.operagtx.hearthholm.client.screen.SettlerInventoryScreen::new);
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenTrade.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TradeScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenMasterDialog.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.MasterDialogScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenPersonalRequest.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.PersonalRequestScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenMemorial.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.MemorialScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.MemorialsSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.render.MemorialRenderer.update(p.markers())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenBoard.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.BoardScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenTownHall.TYPE,
                (p, ctx) -> ctx.client().execute(() -> TownHallScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OwnersView.TYPE,
                (p, ctx) -> ctx.client().execute(() -> TownHallScreen.showOwners(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenSettler.TYPE,
                (p, ctx) -> ctx.client().execute(() -> SettlerScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenWorkSite.TYPE,
                (p, ctx) -> ctx.client().execute(() -> WorkSiteScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.ZoneMapData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ZoneMapScreen.show(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenOrders.TYPE,
                (p, ctx) -> ctx.client().execute(() -> OrdersScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenTavern.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TavernScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenConstructionMenu.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ConstructionScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.BuildQueueSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> HammerPlacement.updateQueuedGhosts(p.ghosts())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenQuestDialog.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.QuestDialogScreen.show(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.QuestWaypointSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer.update(p.questId(), p.pos(), p.label())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.ForemanSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> ForemanPreview.update(p.mode(), p.firstCorner(), p.tasks())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenChestRole.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ChestRoleScreen.show(p.pos(), p.role())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.ChestRolesSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.render.ChestBadgeRenderer.update(p.roles())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.SeasonSync.TYPE,
                (p, ctx) -> ctx.client().execute(() -> ClientSeason.update(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenLab.TYPE,   // W1
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.LabScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenExpedition.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.ExpeditionScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenVillageElder.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.VillageElderScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenVillageMessenger.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.VillageMessengerScreen.show(p.view())));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.OpenGazette.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.GazetteScreen.show(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.TerritoryMapData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TerritoryMapScreen.show(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.MasterpiecesData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.MasterpiecesScreen.show(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.RoadsData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.RoadsScreen.show(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.EmbassyData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.EmbassyScreen.show(p)));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.TradingPostData.TYPE,
                (p, ctx) -> ctx.client().execute(() -> io.github.operagtx.hearthholm.client.screen.TradingPostScreen.show(p)));
        io.github.operagtx.hearthholm.item.ChronicleItem.OPENER = io.github.operagtx.hearthholm.client.screen.ChronicleScreen::open;
        io.github.operagtx.hearthholm.item.ConstructionHammerItem.CLIENT_RIGHT_CLICK = HammerPlacement::onRightClick;
        io.github.operagtx.hearthholm.client.particle.HearthParticles.register();   // wave L3
        ClientTickEvents.END_CLIENT_TICK.register(ZonePreview::tick);
        ClientTickEvents.END_CLIENT_TICK.register(HammerPlacement::tick);
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer.update(null, null, net.minecraft.network.chat.Component.empty());
            io.github.operagtx.hearthholm.client.render.MemorialRenderer.clear();
            HammerPlacement.reset();
            ClientSeason.reset();
        });
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_GIZMOS.register(ForemanPreview::render);
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_GIZMOS.register(HammerPlacement::render);
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_GIZMOS.register(io.github.operagtx.hearthholm.client.render.ChestBadgeRenderer::render);
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_GIZMOS.register(io.github.operagtx.hearthholm.client.render.QuestWaypointRenderer::render);
    }
}
