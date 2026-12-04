package io.github.operagtx.hearthholm.crafting;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModComponents;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.MasterpieceRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.consume_effects.ConsumeEffect;
import net.minecraft.world.item.equipment.Equippable;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Wave T2: Level-5 master craftsmen occasionally produce a unique named masterpiece bonus item
 * stored directly into the settlement's Town Hall treasury.
 */
public final class Masterpieces {
    /** Test-only flag: forces the random roll to 100% while still checking level, mood, raid, cooldowns and capacity. */
    public static boolean forceChance = false;

    private static final Identifier MOD_DAMAGE = Hearthholm.id("masterpiece_damage");
    private static final Identifier MOD_ARMOR = Hearthholm.id("masterpiece_armor");
    private static final Identifier MOD_TOUGHNESS = Hearthholm.id("masterpiece_toughness");
    private static final Identifier MOD_SPEED = Hearthholm.id("masterpiece_speed");

    private static final Set<Workshop> CRAFTING_WORKSHOPS = Set.of(
            Workshop.CARPENTRY, Workshop.MASONRY, Workshop.SMITHY,
            Workshop.KITCHEN, Workshop.TAVERN, Workshop.WEAVING, Workshop.TAILORING
    );

    public enum Category {
        WEAPON("weapon", 0),
        ARMOR("armor", 1),
        TOOL("tool", 2),
        FOOD("food", 3),
        DECOR("decor", 4);

        private final String key;
        private final int priceIdx;

        Category(String key, int priceIdx) {
            this.key = key;
            this.priceIdx = priceIdx;
        }

        public String key() { return key; }

        public int basePrice() {
            int[] prices = Balance.MASTERPIECE_PRICE;
            return priceIdx < prices.length ? prices[priceIdx] : 30;
        }

        public static Category byKey(@Nullable String key) {
            if (key != null) {
                for (Category c : values()) if (c.key.equals(key)) return c;
            }
            return DECOR;
        }
    }

    private Masterpieces() {}

    public static boolean is(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.has(ModComponents.MASTERPIECE);
    }

    public static @Nullable MasterpieceData data(@Nullable ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : stack.get(ModComponents.MASTERPIECE);
    }

    public static Category categorize(ItemStack stack) {
        Item item = stack.getItem();
        if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.SPEARS)
                || item instanceof BowItem || item instanceof CrossbowItem
                || item instanceof TridentItem || item instanceof MaceItem) {
            return Category.WEAPON;
        }
        Equippable eq = stack.get(DataComponents.EQUIPPABLE);
        if ((eq != null && eq.slot().isArmor())
                || stack.is(ModItems.WARM_COAT) || stack.is(ModItems.WOOL_HAT)
                || item instanceof ShieldItem || stack.is(Items.SHIELD)) {
            return Category.ARMOR;
        }
        if (stack.is(ItemTags.PICKAXES) || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES)
                || stack.is(Items.SHEARS) || item instanceof ShearsItem || item instanceof FishingRodItem) {
            return Category.TOOL;
        }
        if (stack.has(DataComponents.FOOD)) {
            return Category.FOOD;
        }
        return Category.DECOR;
    }

    public static @Nullable Category categoryOf(@Nullable ItemStack stack) {
        MasterpieceData d = data(stack);
        if (d != null) return Category.byKey(d.category());
        return stack == null || stack.isEmpty() ? null : categorize(stack);
    }

    /** Called when a workshop batch completes; creates an extra named masterpiece when all T2 conditions hold. */
    public static boolean onCrafted(SettlerEntity master, ItemStack out) {
        if (out.isEmpty() || !(master.level() instanceof ServerLevel level)) return false;
        Settlement s = master.settlement();
        if (s == null) return false;
        Workshop ws = Workshop.forProfession(master.professionId());
        if (ws == null || !CRAFTING_WORKSHOPS.contains(ws)) return false;
        if (master.effectiveLevel(master.professionId()) < 5) return false;
        if (master.isChild() || master.isRetired()) return false;
        if (master.mood() < Balance.MASTERPIECE_MIN_MOOD) return false;
        if (s.raid.phase == RaidState.ACTIVE) return false;

        long day = SettlementService.day(level);
        if (day - s.lastMasterpieceDay < Balance.MASTERPIECE_TOWN_GAP_DAYS) return false;
        long lastByMaster = s.masterLastDay.getOrDefault(master.getUUID(), -1000L);
        if (day - lastByMaster < Balance.MASTERPIECE_MASTER_GAP_DAYS) return false;

        if (s.masterpieces.size() >= Balance.MASTERPIECE_TREASURY_MAX) {
            int today = (int) day;
            if (s.stats.getOrDefault("t2_full_day", Integer.MIN_VALUE) != today) {
                s.stats.put("t2_full_day", today);
                SettlementService.notify(level, s,
                        Component.translatable("message.hearthholm.masterpiece_treasury_full").withStyle(ChatFormatting.YELLOW));
                SettlementService.manager(level).setDirty();
            }
            return false;
        }

        if (!forceChance && level.getRandom().nextInt(1000) >= Balance.MASTERPIECE_CHANCE_PERMILLE) {
            return false;
        }

        ItemStack masterpiece = create(level, s, master, out);
        s.masterpieces.add(new MasterpieceRecord(masterpiece, false));
        s.lastMasterpieceDay = day;
        s.masterLastDay.put(master.getUUID(), day);
        s.addRenown(Balance.MASTERPIECE_RENOWN);

        master.addThought("masterpiece_made", Balance.MASTERPIECE_MADE_MOOD, Balance.MASTERPIECE_MADE_DAYS * 24000L);
        Component itemName = masterpiece.getHoverName();
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_MASTERPIECE,
                Component.translatable("chronicle.hearthholm.masterpiece",
                        master.getName(), master.profession().label(), itemName),
                master.getUUID(), master.getName().getString(), itemName.getString());
        SettlementService.notify(level, s,
                Component.translatable("message.hearthholm.masterpiece_made", master.getName(), itemName)
                        .withStyle(ChatFormatting.GOLD));
        Fx.levelUp(level, master.blockPosition(), true);
        Social.say(master, "levelup", 4);
        SettlementService.manager(level).setDirty();
        return true;
    }

    /** Builds a standalone count=1 masterpiece ItemStack with name, rarity, glint, lore, component and category bonus. */
    public static ItemStack create(ServerLevel level, Settlement s, SettlerEntity master, ItemStack baseOut) {
        ItemStack stack = baseOut.copyWithCount(1);
        Category cat = categorize(stack);
        Seasons.Season season = Seasons.season(level);
        int year = Seasons.year(level);
        long day = SettlementService.day(level);
        int epIdx = level.getRandom().nextInt(6);
        Component baseName = baseOut.getItem().getName(baseOut);
        Component epithet = Component.translatable("masterpiece.hearthholm.epithet." + season.key() + "." + epIdx);

        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        stack.set(DataComponents.ITEM_NAME, Component.translatable("masterpiece.hearthholm.name", baseName, epithet));
        stack.set(DataComponents.RARITY, Rarity.EPIC);
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, Boolean.TRUE);
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("masterpiece.hearthholm.lore_maker", master.getName(), master.profession().label())
                        .withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)),
                Component.translatable("masterpiece.hearthholm.lore_made", season.label(), year, s.displayName())
                        .withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)),
                Component.translatable("masterpiece.hearthholm.lore_" + cat.key())
                        .withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GOLD))
        )));
        stack.set(ModComponents.MASTERPIECE, new MasterpieceData(
                master.getUUID(),
                master.getName().getString(),
                master.professionId().toString(),
                cat.key(),
                day,
                s.id.toString()
        ));

        applyBonus(stack, cat);
        return stack;
    }

    private static void applyBonus(ItemStack stack, Category cat) {
        switch (cat) {
            case WEAPON -> {
                if (stack.isDamageableItem()) {
                    stack.set(DataComponents.MAX_DAMAGE, stack.getMaxDamage() * Math.max(1, Balance.MASTERPIECE_DURABILITY_MULT));
                }
                ItemAttributeModifiers mods = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
                mods = mods.withModifierAdded(Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(MOD_DAMAGE, Balance.MASTERPIECE_WEAPON_DAMAGE, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND);
                stack.set(DataComponents.ATTRIBUTE_MODIFIERS, mods);
            }
            case ARMOR -> {
                if (stack.isDamageableItem()) {
                    stack.set(DataComponents.MAX_DAMAGE, stack.getMaxDamage() * Math.max(1, Balance.MASTERPIECE_DURABILITY_MULT));
                }
                Equippable eq = stack.get(DataComponents.EQUIPPABLE);
                EquipmentSlotGroup slot = eq != null ? EquipmentSlotGroup.bySlot(eq.slot())
                        : (stack.is(Items.SHIELD) || stack.getItem() instanceof ShieldItem) ? EquipmentSlotGroup.OFFHAND
                        : stack.is(ModItems.WOOL_HAT) ? EquipmentSlotGroup.HEAD
                        : EquipmentSlotGroup.CHEST;
                ItemAttributeModifiers mods = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
                mods = mods.withModifierAdded(Attributes.ARMOR,
                        new AttributeModifier(MOD_ARMOR, Balance.MASTERPIECE_ARMOR, AttributeModifier.Operation.ADD_VALUE),
                        slot);
                mods = mods.withModifierAdded(Attributes.ARMOR_TOUGHNESS,
                        new AttributeModifier(MOD_TOUGHNESS, Balance.MASTERPIECE_TOUGHNESS, AttributeModifier.Operation.ADD_VALUE),
                        slot);
                stack.set(DataComponents.ATTRIBUTE_MODIFIERS, mods);
            }
            case TOOL -> {
                if (stack.isDamageableItem()) {
                    stack.set(DataComponents.MAX_DAMAGE, stack.getMaxDamage() * Math.max(1, Balance.MASTERPIECE_TOOL_DURABILITY_MULT));
                }
                ItemAttributeModifiers mods = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
                // MC 26.3: Attributes.MINING_EFFICIENCY defaults to 0.0 (ADD_MULTIPLIED_BASE = 0);
                // Attributes.BLOCK_BREAK_SPEED defaults to 1.0 and multiplies final break speed directly.
                mods = mods.withModifierAdded(Attributes.BLOCK_BREAK_SPEED,
                        new AttributeModifier(MOD_SPEED, Balance.MASTERPIECE_TOOL_SPEED_PCT / 100.0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                        EquipmentSlotGroup.MAINHAND);
                stack.set(DataComponents.ATTRIBUTE_MODIFIERS, mods);
            }
            case FOOD -> {
                ApplyStatusEffectsConsumeEffect fx = new ApplyStatusEffectsConsumeEffect(List.of(
                        new MobEffectInstance(MobEffects.REGENERATION, Balance.MASTERPIECE_FOOD_REGEN_SECONDS * 20, 0),
                        new MobEffectInstance(MobEffects.ABSORPTION, Balance.MASTERPIECE_FOOD_ABSORB_SECONDS * 20, 0)
                ));
                Consumable old = stack.get(DataComponents.CONSUMABLE);
                if (old != null) {
                    List<ConsumeEffect> effects = new ArrayList<>(old.onConsumeEffects());
                    effects.add(fx);
                    stack.set(DataComponents.CONSUMABLE, new Consumable(
                            old.consumeSeconds(), old.animation(), old.sound(), old.hasConsumeParticles(), effects));
                } else {
                    stack.set(DataComponents.CONSUMABLE, Consumable.builder().onConsume(fx).build());
                }
            }
            case DECOR -> {}
        }
    }
}
