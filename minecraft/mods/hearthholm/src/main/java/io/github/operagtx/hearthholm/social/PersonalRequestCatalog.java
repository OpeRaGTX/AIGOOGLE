package io.github.operagtx.hearthholm.social;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Structured, extensible catalog of personal settler requests ("!" above a resident).
 * Adding a new personal request takes one entry in {@link #ALL} plus matching RU/EN lang keys.
 */
public final class PersonalRequestCatalog {
    public static final int KIND_BRING_ITEM = 0;
    public static final int KIND_PLACE_BLOCK = 1;

    public enum BlockRule {
        NONE,
        /** Any vanilla banner (standing or wall), Settlement Banner, or Chieftain Banner. */
        BANNER,
        /** Hearthholm Flower Box or any potted flower block. */
        FLOWER_DECOR,
        /** Vanilla Lantern, Soul Lantern, Hanging Lantern, or Hearthholm Lamp Post. */
        LANTERN
    }

    public enum AnchorKind {
        SELF,
        WORK_SITE,
        HOME_BED
    }

    public record Spec(
            String id,
            Set<String> professions,
            int kind,
            Supplier<Item> iconItem,
            int count,
            BlockRule blockRule,
            AnchorKind anchorKind,
            @Nullable Identifier preferredSite,
            Stat rewardStat,
            Supplier<Item> giftItem,
            int giftCount,
            int bonusXp,
            int bonusRenown
    ) {
        public boolean matchesProfession(Identifier profId) {
            return professions.isEmpty() || professions.contains(profId.getPath());
        }

        public boolean isUniversal() {
            return professions.isEmpty();
        }

        public ItemStack iconStack() {
            Item it = iconItem.get();
            return it == null ? new ItemStack(Items.PAPER) : new ItemStack(it, Math.max(1, count));
        }

        public ItemStack giftStack() {
            Item it = giftItem.get();
            if (it == null) it = ModItems.HEARTH_MARK;
            return new ItemStack(it, Math.max(1, giftCount));
        }

        public Component title() {
            return Component.translatable("request.hearthholm." + id + ".title");
        }

        public Component speech() {
            return Component.translatable("request.hearthholm." + id + ".speech");
        }

        public Component taskDesc() {
            if (kind == KIND_BRING_ITEM) {
                return Component.translatable("request.hearthholm." + id + ".task", count, iconStack().getHoverName());
            }
            return Component.translatable("request.hearthholm." + id + ".task", Balance.PERSONAL_REQUEST_BLOCK_RADIUS);
        }

        public Component bubbleHint() {
            return Component.translatable("request.hearthholm." + id + ".hint");
        }

        public Component thanksSpeech() {
            return Component.translatable("request.hearthholm." + id + ".thanks");
        }

        public boolean matchesBlock(BlockState state) {
            Block b = state.getBlock();
            return switch (blockRule) {
                case NONE -> false;
                case BANNER -> state.is(BlockTags.BANNERS)
                        || b == ModBlocks.SETTLEMENT_BANNER
                        || b == ModBlocks.CHIEFTAIN_BANNER;
                case FLOWER_DECOR -> b == ModBlocks.FLOWER_BOX
                        || (b instanceof FlowerPotBlock pot && pot != Blocks.FLOWER_POT);
                case LANTERN -> b == Blocks.LANTERN
                        || b == Blocks.SOUL_LANTERN
                        || b == ModBlocks.HANGING_LANTERN
                        || b == ModBlocks.LAMP_POST;
            };
        }
    }

    private static Spec bring(String id, Set<String> profs, Supplier<Item> item, int count,
                              Stat stat, Supplier<Item> gift, int giftCount) {
        return new Spec(id, profs, KIND_BRING_ITEM, item, count, BlockRule.NONE, AnchorKind.SELF, null,
                stat, gift, giftCount, Balance.PERSONAL_REQUEST_XP, Balance.PERSONAL_REQUEST_RENOWN);
    }

    private static Spec bringSpecial(String id, Set<String> profs, Supplier<Item> item, int count,
                                     Stat stat, Supplier<Item> gift, int giftCount, int xp, int renown) {
        return new Spec(id, profs, KIND_BRING_ITEM, item, count, BlockRule.NONE, AnchorKind.SELF, null,
                stat, gift, giftCount, xp, renown);
    }

    private static Spec place(String id, Set<String> profs, Supplier<Item> icon, BlockRule rule,
                              AnchorKind anchor, @Nullable Identifier site, Stat stat,
                              Supplier<Item> gift, int giftCount) {
        return new Spec(id, profs, KIND_PLACE_BLOCK, icon, 1, rule, anchor, site,
                stat, gift, giftCount, Balance.PERSONAL_REQUEST_XP, Balance.PERSONAL_REQUEST_RENOWN);
    }

    private static Supplier<Item> foodOr(String key, Item fallback) {
        return () -> {
            Item f = ModItems.food(key);
            return f != null ? f : fallback;
        };
    }

    /** Full catalog of personal requests across every profession plus cozy universal fallbacks. */
    public static final List<Spec> ALL = List.of(
            // Cook: cocoa beans or pumpkin for a signature pie
            bring("cook_cocoa", Set.of("cook"), () -> Items.COCOA_BEANS, 2,
                    Stat.WITS, foodOr("honey_pie", Items.PUMPKIN_PIE), 2),
            bring("cook_pumpkin", Set.of("cook"), () -> Items.PUMPKIN, 1,
                    Stat.WITS, () -> Items.PUMPKIN_PIE, 2),

            // Smith: 1 diamond for an ambitious tempering experiment, or a block of coal
            bringSpecial("smith_diamond", Set.of("smith"), () -> Items.DIAMOND, 1,
                    Stat.STRENGTH, () -> ModItems.HEARTH_MARK, 5, 60, 15),
            bring("smith_coal", Set.of("smith"), () -> Items.COAL_BLOCK, 1,
                    Stat.STRENGTH, () -> Items.IRON_INGOT, 3),

            // Guard & military: hang a banner near their post!
            place("guard_banner", Set.of("guard", "knight", "warrior", "cavalryman", "archer", "crossbowman"),
                    () -> ModBlocks.SETTLEMENT_BANNER.asItem(), BlockRule.BANNER,
                    AnchorKind.WORK_SITE, WorkSiteTypes.PATROL_ID,
                    Stat.PERCEPTION, () -> ModItems.HEARTH_MARK, 3),
            bring("warrior_leather", Set.of("warrior", "cavalryman", "knight", "guard"),
                    () -> Items.LEATHER, 2, Stat.STRENGTH, () -> ModItems.HEARTH_MARK, 2),
            bring("archer_feathers", Set.of("archer", "crossbowman"),
                    () -> Items.FEATHER, 6, Stat.PERCEPTION, () -> Items.ARROW, 16),

            // Gatherers & husbandry
            bring("miner_lantern", Set.of("miner"), () -> Items.LANTERN, 2,
                    Stat.ENDURANCE, () -> Items.IRON_INGOT, 4),
            bring("lumberjack_honey", Set.of("lumberjack"), () -> Items.HONEY_BOTTLE, 1,
                    Stat.STRENGTH, () -> ModItems.HEARTH_MARK, 3),
            place("farmer_flower", Set.of("farmer"),
                    () -> ModBlocks.FLOWER_BOX.asItem(), BlockRule.FLOWER_DECOR,
                    AnchorKind.WORK_SITE, WorkSiteTypes.FARM_ID,
                    Stat.ENDURANCE, foodOr("honey_bun", Items.BREAD), 2),
            bring("herder_apples", Set.of("herder"), () -> Items.APPLE, 4,
                    Stat.ENDURANCE, foodOr("cheese_wedge", Items.COOKED_BEEF), 2),
            bring("beekeeper_campfire", Set.of("beekeeper"), () -> Items.CAMPFIRE, 1,
                    Stat.PERCEPTION, foodOr("mead", Items.HONEY_BOTTLE), 2),
            place("fisher_lantern", Set.of("fisher"),
                    () -> Items.LANTERN, BlockRule.LANTERN,
                    AnchorKind.WORK_SITE, WorkSiteTypes.FISHING_ID,
                    Stat.PERCEPTION, foodOr("smoked_fish", Items.COOKED_COD), 2),

            // Crafters & support
            bring("builder_paper", Set.of("builder"), () -> Items.PAPER, 4,
                    Stat.DEXTERITY, () -> ModItems.HEARTH_MARK, 3),
            bring("carpenter_honeycomb", Set.of("carpenter"), () -> Items.HONEYCOMB, 2,
                    Stat.DEXTERITY, () -> ModItems.HEARTH_MARK, 3),
            bring("mason_bricks", Set.of("mason"), () -> Items.BRICK, 4,
                    Stat.STRENGTH, () -> ModItems.HEARTH_MARK, 3),
            bring("healer_berries", Set.of("healer"), () -> Items.SWEET_BERRIES, 4,
                    Stat.WITS, () -> ModItems.HEALING_SALVE, 2),
            bring("innkeeper_apples", Set.of("innkeeper"), () -> Items.APPLE, 4,
                    Stat.WITS, foodOr("cider", Items.APPLE), 2),
            bring("hauler_leather", Set.of("hauler"), () -> Items.LEATHER, 2,
                    Stat.ENDURANCE, () -> ModItems.HEARTH_MARK, 2),

            // Cozy universal personal requests (available to any settler, including unemployed)
            bring("any_book", Set.of(), () -> Items.BOOK, 1,
                    Stat.WITS, () -> ModItems.HEARTH_MARK, 2),
            bring("any_cookie", Set.of(), () -> Items.COOKIE, 4,
                    Stat.PERCEPTION, () -> ModItems.HEARTH_MARK, 2),
            place("any_home_lantern", Set.of(),
                    () -> Items.LANTERN, BlockRule.LANTERN,
                    AnchorKind.HOME_BED, null,
                    Stat.ENDURANCE, () -> ModItems.HEARTH_MARK, 2)
    );

    private PersonalRequestCatalog() {}

    public static @Nullable Spec byId(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Spec s : ALL) if (s.id().equals(id)) return s;
        return null;
    }

    /** Returns profession-specific requests first; if none match (or caller wants fallbacks), includes universal ones. */
    public static List<Spec> candidatesFor(Identifier professionId) {
        List<Spec> specific = new ArrayList<>();
        List<Spec> universal = new ArrayList<>();
        for (Spec s : ALL) {
            if (s.isUniversal()) universal.add(s);
            else if (s.matchesProfession(professionId)) specific.add(s);
        }
        // Prefer profession-tailored stories, keep universal requests as backup variety
        List<Spec> out = new ArrayList<>(specific.size() + universal.size());
        out.addAll(specific);
        out.addAll(universal);
        return out;
    }

    /** Helper for tests & profession lookups: preferred site type for a military or civilian role. */
    public static @Nullable Identifier resolveSiteType(Spec spec, Identifier professionId) {
        if (spec.preferredSite() == null) return null;
        if (spec.id().equals("guard_banner")
                && (professionId.equals(Professions.WARRIOR.id())
                || professionId.equals(Professions.KNIGHT_ID)
                || professionId.equals(Professions.CAVALRYMAN_ID))) {
            return WorkSiteTypes.TERRITORY_ID;
        }
        return spec.preferredSite();
    }
}
