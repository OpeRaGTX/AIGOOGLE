package io.github.operagtx.stagecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@Mod(value = "stagecraft", dist = Dist.CLIENT)
public final class StagecraftClient {
    public StagecraftClient(IEventBus bus) {
        bus.addListener((EntityRenderersEvent.RegisterRenderers e) ->
            e.registerEntityRenderer(Stagecraft.ACTOR, Renderer::new));
        bus.addListener((RegisterClientPayloadHandlersEvent e) -> e.register(Protocol.View.TYPE,
            (v, ctx) -> {
                var gui = Minecraft.getInstance().gui;
                if (v.token()==0) gui.setScreen(new BrushScreen(Script.JSON.fromJson(v.data(), Brush.Menu.class)));
                else if (v.editor()) gui.setScreen(new Studio(v.token(), Script.JSON.fromJson(v.data(), Protocol.Editor.class)));
                else {
                    var talk = Script.JSON.fromJson(v.data(), Protocol.Talk.class);
                    // If the player opened a different screen the server keeps the bookmark for next click.
                    if (!talk.automatic() || gui.screen()==null) gui.setScreen(new Conversation(v.token(),talk));
                }
            }));
    }
    static final class State extends HumanoidRenderState { Identifier skin; }

    static final class Renderer extends HumanoidMobRenderer<Actor, State, HumanoidModel<State>> {
        private static final String[] SKINS = {"player/wide/steve", "player/wide/alex", "player/wide/noor",
            "zombie/zombie", "zombie/husk", "zombie/drowned"};
        Renderer(EntityRendererProvider.Context ctx) {
            super(ctx, new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER)), .5f);
            addLayer(new HumanoidArmorLayer<>(this,
                ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, ctx.getModelSet(), HumanoidModel::new),
                ctx.getEquipmentRenderer()));
        }
        @Override public State createRenderState() { return new State(); }
        @Override public void extractRenderState(Actor a, State state, float pt) {
            super.extractRenderState(a, state, pt);
            state.skin = Identifier.withDefaultNamespace("textures/entity/" + SKINS[a.look()] + ".png");
        }
        @Override public Identifier getTextureLocation(State state) { return state.skin; }
    }
}
