package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.menu.SettlerMenu;
import io.github.operagtx.hearthholm.registry.ModComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.*;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.enchantment.*;
import java.util.*;

public final class ArtisanSkills {
    private ArtisanSkills() {}
    private static final Map<Item,Item> STONE = Map.of(Items.STONE,Items.COBBLESTONE, Items.SMOOTH_STONE,Items.STONE,
            Items.DEEPSLATE,Items.COBBLED_DEEPSLATE,Items.SMOOTH_SANDSTONE,Items.SANDSTONE,Items.SMOOTH_RED_SANDSTONE,Items.RED_SANDSTONE);
    public static void stone(List<Recipes.Option> options, Item result) {
        Item input = STONE.get(result);
        if (input != null) options.addFirst(new Recipes.Option(result, new ItemStack(result), List.of(Ingredient.of(input)), RecipeType.STONECUTTING));
    }
    public static void batch(SettlerEntity e, Map<Item,Integer> used, ItemStack out) {
        if ((Perks.active(e,"carpenter_thrift") || Perks.active(e,"mason_thrift")) && e.getRandom().nextInt(100) < Balance.THRIFT_PERCENT) {
            var choices = used.keySet().stream().filter(i -> !i.getDefaultInstance().isDamageableItem() && i.getCraftingRemainder() == null).toList();
            if (!choices.isEmpty()) e.store(new ItemStack(choices.get(e.getRandom().nextInt(choices.size()))));
        }
        if (Perks.active(e,"carpenter_double") && e.getRandom().nextInt(100) < Balance.DOUBLE_PERCENT) e.store(out.copy());
        if (out.isDamageableItem() && Perks.active(e,"smith_temper")) enchant(e,out,Enchantments.UNBREAKING);
        if (Perks.active(e,"smith_armorer")) {
            if (out.is(ItemTags.SWORDS) || out.is(ItemTags.AXES)) enchant(e,out,Enchantments.SHARPNESS);
            if (SettlerMenu.armorSlot(out) != null) enchant(e,out,Enchantments.PROTECTION);
        }
        var food = out.get(DataComponents.FOOD);
        if (food == null || !Perks.active(e,"cook_hearty")) return;
        out.set(DataComponents.FOOD,new FoodProperties((int)Math.ceil(food.nutrition()*1.25),food.saturation()*1.25f,food.canAlwaysEat()));
        int flags = 1;
        var meal = out.get(DataComponents.CONSUMABLE);
        if (meal != null && Perks.active(e,"cook_feast")) {
            var effects = new ArrayList<>(meal.onConsumeEffects());
            effects.add(new ApplyStatusEffectsConsumeEffect(new MobEffectInstance(MobEffects.REGENERATION,Balance.FEAST_REGEN_TICKS)));
            out.set(DataComponents.CONSUMABLE,new Consumable(meal.consumeSeconds(),meal.animation(),meal.sound(),meal.hasConsumeParticles(),effects));
            flags |= 2;
        }
        out.set(ModComponents.COOK_MARK, flags);
    }

    private static void enchant(SettlerEntity e, ItemStack out, ResourceKey<Enchantment> key) {
        var enchantment = e.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
        if (out.getEnchantments().getLevel(enchantment) == 0) out.enchant(enchantment,1);
    }
    public static void eat(SettlerEntity e, ItemStack meal) {
        if ((meal.getOrDefault(ModComponents.COOK_MARK,0) & 2) != 0) {
            e.addEffect(new MobEffectInstance(MobEffects.REGENERATION,Balance.FEAST_REGEN_TICKS));
            e.addThought("festive_meal", Balance.MOOD_PROUD, 24000);
        }
    }
}
