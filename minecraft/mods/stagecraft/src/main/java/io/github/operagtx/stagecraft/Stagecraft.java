package io.github.operagtx.stagecraft;

import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@Mod("stagecraft")
public final class Stagecraft {
    public static EntityType<Actor> ACTOR;
    public static Item WAND, BRUSH;

    static Identifier id(String path) { return Identifier.fromNamespaceAndPath("stagecraft", path); }
    static boolean author(ServerPlayer p) {
        return Commands.LEVEL_GAMEMASTERS.check(p.permissions());
    }
    static boolean validItem(String key) {
        Identifier id = Identifier.tryParse(key);
        return id != null && BuiltInRegistries.ITEM.containsKey(id);
    }
    static ItemStack prop(String key) {
        if (key.isBlank() || !validItem(key)) return ItemStack.EMPTY;
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(key)));
    }

    public Stagecraft(IEventBus bus) {
        bus.addListener((RegisterEvent e) -> {
            if (e.getRegistryKey().equals(Registries.ENTITY_TYPE)) {
                var key = ResourceKey.create(Registries.ENTITY_TYPE, id("actor"));
                ACTOR = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                    EntityType.Builder.<Actor>of(Actor::new, MobCategory.MISC).sized(.6f, 1.8f)
                        .eyeHeight(1.62f).clientTrackingRange(10).updateInterval(1).build(key));
            }
            if (e.getRegistryKey().equals(Registries.ITEM)) {
                var key = ResourceKey.create(Registries.ITEM, id("wand"));
                WAND = Registry.register(BuiltInRegistries.ITEM, key,
                    new Wand(new Item.Properties().setId(key).stacksTo(1)));
                var brushKey=ResourceKey.create(Registries.ITEM,id("brush"));
                BRUSH=Registry.register(BuiltInRegistries.ITEM,brushKey,new Brush(new Item.Properties().setId(brushKey).stacksTo(1)));
            }
        });
        bus.addListener((EntityAttributeCreationEvent e) -> e.put(ACTOR, Mob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 20).add(Attributes.MOVEMENT_SPEED, .27)
            .add(Attributes.ATTACK_DAMAGE, 3).add(Attributes.STEP_HEIGHT, 1)
            .add(Attributes.FOLLOW_RANGE, 64).build()));
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey().identifier().getPath().equals("tools_and_utilities")) { e.accept(WAND); e.accept(BRUSH); }
        });
        bus.addListener(Protocol::register);
        var game = NeoForge.EVENT_BUS;
        game.addListener((net.neoforged.neoforge.event.tick.PlayerTickEvent.Post e) -> {
            if (e.getEntity() instanceof ServerPlayer p) Brush.tick(p);
        });
        game.addListener((PlayerInteractEvent.RightClickBlock e) -> {
            if (e.getEntity() instanceof ServerPlayer p) Wand.interact(p, e.getPos());
        });
        game.addListener((BreakBlockEvent e) -> {
            if (e.getPlayer() instanceof ServerPlayer p) Wand.broken(p, e.getPos());
        });
        game.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) { Wand.cancel(p, "игрок вышел"); Brush.release(p); }
        });
        game.addListener((net.neoforged.neoforge.event.server.ServerStoppingEvent e) -> Wand.clear());
    }
}
