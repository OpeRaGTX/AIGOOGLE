package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.*;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.Map;

public final class Hunting {
    private Hunting() {}
    public static ShepherdDogEntity dog(SettlerEntity e) {
        return e.skillState.dog != null && e.level() instanceof ServerLevel l && l.getEntity(e.skillState.dog) instanceof ShepherdDogEntity d
                && d.isAlive() && d.belongsTo(e) ? d : null;
    }
    public static void adopt(SettlerEntity e, ServerLevel level) {
        var town = e.settlement();
        if (e.skillState.dog != null && level.getEntity(e.skillState.dog) instanceof ShepherdDogEntity old && !old.belongsTo(e)) e.skillState.dog = null;
        if (town == null || e.skillState.dog != null || !Perks.active(e,"herder_hunter")) return;
        var dogs = level.getEntitiesOfClass(ShepherdDogEntity.class,new net.minecraft.world.phys.AABB(town.center).inflate(town.radius()+24),
                d -> town.id.equals(d.town) && d.available(level));
        var dog = dogs.isEmpty() ? ModEntities.SHEPHERD_DOG.create(level,EntitySpawnReason.TRIGGERED) : dogs.getFirst();
        if (dog == null) return;
        if (dogs.isEmpty()) {
            dog.snapTo(e.getX(),e.getY(),e.getZ(),e.getYRot(),0);
            dog.setCustomName(Component.translatable("dogname.hearthholm."+e.getRandom().nextInt(12)));
            if (!level.addFreshEntity(dog)) return;
        }
        dog.bind(e);
        SettlementService.notifyOwner(e,Component.translatable("message.hearthholm.dog_arrives",e.getName(),dog.getName()));
    }
    public static void track(SettlerEntity e,Animal prey) {
        var dog = dog(e);
        if (dog != null && Perks.active(e,"herder_hunter")) dog.track(prey);
    }
    private static final Map<String,Item> MEAT = Map.of("cow",Items.BEEF,"pig",Items.PORKCHOP,"sheep",Items.MUTTON,"rabbit",Items.RABBIT,"chicken",Items.CHICKEN);
    public static boolean finish(SettlerEntity e, Animal prey, boolean hunt) {
        String species = BuiltInRegistries.ENTITY_TYPE.getKey(prey.getType()).getPath();
        if (hunt && Perks.active(e,"herder_hunter") && MEAT.containsKey(species))
            e.store(new ItemStack(MEAT.get(species),Balance.HUNT_EXTRA_MEAT));
        if (Perks.active(e,"herder_butcher")) {
            Item byproduct = switch (species) {
                case "cow","horse","llama" -> Items.LEATHER;
                case "rabbit" -> Items.RABBIT_HIDE;
                case "chicken" -> Items.FEATHER;
                default -> null;
            };
            if (byproduct != null) e.store(new ItemStack(byproduct,Balance.BUTCHER_EXTRA));
        }
        var dog = dog(e);
        if (!hunt || dog == null || dog.distanceToSqr(prey)>24*24) return false;
        return dog.collect(prey);
    }
}
