package io.github.operagtx.hearthholm.town.lab;

import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Wave W1: the engineer's research tree and the things the engineer can assemble once a research is done.
 * <p>
 * Branches only order the nodes inside them (a node needs its {@link Tech#requires}); picking one branch never closes
 * another, and every node can eventually be researched. One research (or one assembly) at a time, each costs warehouse
 * resources up front and about one work day at the research table.
 */
public final class LabTech {
    private LabTech() {}

    /** One line of a price: a matcher (item or tag), the icon shown in the screen and the amount. */
    public record Cost(String key, Supplier<Item> icon, int count, Predicate<ItemStack> match) {
        public ItemStack iconStack() { return new ItemStack(icon.get()); }
        public Component label() {
            return key.startsWith("tag:") ? Component.translatable("lab.hearthholm.cost." + key.substring(4)) : new ItemStack(icon.get()).getHoverName();
        }
    }

    static Cost item(Item item, int n) {
        return new Cost(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString(), () -> item, n, st -> st.is(item));
    }

    static Cost tag(String key, TagKey<Item> tag, Item icon, int n) {
        return new Cost("tag:" + key, () -> icon, n, st -> st.is(tag));
    }

    /** Wool or the weaver's cloth: the plane's wings are fabric. */
    static Cost fabric(int n) {
        return new Cost("tag:fabric", () -> ModItems.CLOTH, n, st -> st.is(ItemTags.WOOL) || st.is(ModItems.CLOTH));
    }

    public enum Branch {
        MECHANICS, OPTICS, AVIATION, MARTIAL,
        /** Wave W9: hidden until the first samurai raid is beaten back (lab marker {@code samurai_trophy}). */
        SHADOW;
        public Component label() { return Component.translatable("lab.hearthholm.branch." + name().toLowerCase(java.util.Locale.ROOT)); }
    }

    /** Research nodes. {@code col}/{@code row} place the node in the tree screen. */
    public enum Tech {
        DRAFTING("drafting", Branch.MECHANICS, 0, 1, List.of(), () -> List.of(
                item(Items.PAPER, 32), item(Items.BOOK, 4), item(Items.IRON_INGOT, 16), item(Items.REDSTONE, 8))),
        BALLISTA("ballista", Branch.MECHANICS, 1, 4, List.of("drafting"), () -> List.of(
                item(Items.IRON_INGOT, 32), tag("planks", ItemTags.PLANKS, Items.OAK_PLANKS, 32), item(Items.STRING, 16),
                item(Items.GOLD_INGOT, 4), item(Items.PAPER, 16))),
        LENSES("lenses", Branch.OPTICS, 1, 1, List.of("drafting"), () -> List.of(
                item(Items.GLASS, 32), item(Items.AMETHYST_SHARD, 8), item(Items.GOLD_INGOT, 8), item(Items.PAPER, 16))),
        SEARCHLIGHT("searchlight", Branch.OPTICS, 2, 1, List.of("lenses"), () -> List.of(
                item(Items.GOLD_INGOT, 16), item(Items.GLOWSTONE_DUST, 24), item(Items.IRON_INGOT, 24), item(Items.REDSTONE, 16),
                item(Items.PAPER, 16))),
        ENGINE("engine", Branch.AVIATION, 1, 2, List.of("drafting"), () -> List.of(
                item(Items.IRON_INGOT, 48), item(Items.COPPER_INGOT, 32), tag("coals", ItemTags.COALS, Items.COAL, 32),
                item(Items.REDSTONE, 16), item(Items.DIAMOND, 2))),
        PLANE("plane", Branch.AVIATION, 2, 2, List.of("engine"), () -> List.of(
                item(Items.IRON_INGOT, 64), item(Items.DIAMOND, 8), item(Items.COPPER_INGOT, 16), item(Items.REDSTONE, 16),
                item(Items.PAPER, 32))),
        /** W2: combat settlers strike 10% more often. */
        FENCING("fencing", Branch.MARTIAL, 1, 0, List.of("drafting"), () -> List.of(
                item(Items.IRON_INGOT, 32), item(Items.LEATHER, 16), item(Items.BOOK, 4), item(Items.PAPER, 24))),
        /** W2: a sword or an axe in each hand, each hand with its own swing cooldown (player and settlers). */
        DUAL_WIELD("dual_wield", Branch.MARTIAL, 2, 0, List.of("fencing"), () -> List.of(
                item(Items.IRON_INGOT, 48), item(Items.DIAMOND, 6), item(Items.GOLD_INGOT, 12), item(Items.BOOK, 8),
                item(Items.PAPER, 32))),
        /** W3: incendiary, explosive and piercing bolts for the ballista (crafted at a workbench, fletched by archers). */
        SPECIAL_BOLTS("special_bolts", Branch.MECHANICS, 2, 4, List.of("ballista"), () -> List.of(
                item(Items.GUNPOWDER, 24), tag("coals", ItemTags.COALS, Items.COAL, 24), item(Items.IRON_INGOT, 24),
                item(Items.FLINT, 16), item(Items.PAPER, 24))),
        /** W3: the ballista tower blueprint (a low stone tower with a ballista mount on top). */
        BALLISTA_TOWER("ballista_tower", Branch.MECHANICS, 3, 4, List.of("special_bolts"), () -> List.of(
                item(Items.STONE_BRICKS, 48), tag("logs", ItemTags.LOGS, Items.OAK_LOG, 16), item(Items.IRON_INGOT, 16),
                item(Items.PAPER, 24), item(Items.BOOK, 2))),
        /** W3: a well-timed use-click with two blades parries a melee blow; the next strike is a critical one. */
        PARRY("parry", Branch.MARTIAL, 3, 0, List.of("dual_wield"), () -> List.of(
                item(Items.IRON_INGOT, 40), item(Items.GOLD_INGOT, 16), item(Items.LEATHER, 24), item(Items.BOOK, 8),
                item(Items.PAPER, 32))),
        /** W3: Shift + attack with both blades charged cuts every foe around. */
        WHIRLWIND("whirlwind", Branch.MARTIAL, 4, 0, List.of("parry"), () -> List.of(
                item(Items.DIAMOND, 8), item(Items.IRON_INGOT, 48), item(Items.GOLD_INGOT, 16), item(Items.BOOK, 10),
                item(Items.PAPER, 40))),
        /** W7: the smith learns to forge the samurai blade (smithy only, never a crafting table). */
        SAMURAI_BLADE("samurai_blade", Branch.MARTIAL, 3, 1, List.of("parry"), () -> List.of(
                item(Items.IRON_INGOT, 64), item(Items.DIAMOND, 10), item(Items.GOLD_INGOT, 16), item(Items.OBSIDIAN, 8),
                item(Items.BOOK, 10), item(Items.PAPER, 40))),
        // wave W9: the shadow arts, learnt from the samurai trophy
        NINJA_MASK("ninja_mask", Branch.SHADOW, 3, 2, List.of("samurai_blade", "samurai_trophy"), () -> List.of(
                item(ModItems.SHADOW_SILK, 2), item(ModItems.TAMAHAGANE, 1), item(Items.ENDER_PEARL, 4), item(Items.BOOK, 8),
                item(Items.PAPER, 32))),
        NINJA_SUIT("ninja_suit", Branch.SHADOW, 3, 3, List.of("ninja_mask"), () -> List.of(
                item(ModItems.SHADOW_SILK, 3), item(ModItems.TAMAHAGANE, 2), item(Items.ENDER_PEARL, 6), item(Items.BOOK, 10),
                item(Items.PAPER, 40)));

        public final String id;
        public final Branch branch;
        public final int col, row;
        public final List<String> requires;
        private final Supplier<List<Cost>> costs;
        private List<Cost> resolved;

        Tech(String id, Branch branch, int col, int row, List<String> requires, Supplier<List<Cost>> costs) {
            this.id = id;
            this.branch = branch;
            this.col = col;
            this.row = row;
            this.requires = requires;
            this.costs = costs;
        }

        public synchronized List<Cost> costs() {
            if (resolved == null) resolved = List.copyOf(costs.get());
            return resolved;
        }

        public Component label() { return Component.translatable("lab.hearthholm.tech." + id); }
        public Component desc() { return Component.translatable("lab.hearthholm.tech." + id + ".desc"); }

        public static @Nullable Tech byId(String id) {
            for (Tech t : values()) if (t.id.equals(id)) return t;
            return null;
        }
    }

    /** Things the engineer assembles after the matching research; the finished item goes to the warehouse. */
    public enum Craft {
        BALLISTA("ballista", Tech.BALLISTA, () -> ModItems.BALLISTA, () -> List.of(
                item(Items.IRON_INGOT, 12), tag("planks", ItemTags.PLANKS, Items.OAK_PLANKS, 24), item(Items.STRING, 8),
                item(Items.CROSSBOW, 1))),
        SEARCHLIGHT("searchlight", Tech.SEARCHLIGHT, () -> ModItems.SEARCHLIGHT, () -> List.of(
                item(Items.IRON_INGOT, 12), item(Items.GOLD_INGOT, 4), item(Items.GLOWSTONE, 2), item(Items.GLASS, 6),
                item(Items.COPPER_INGOT, 8))),
        PLANE("plane", Tech.PLANE, () -> ModItems.CROP_DUSTER, () -> List.of(
                item(Items.IRON_BLOCK, 4), item(Items.DIAMOND, 6), item(Items.COPPER_INGOT, 24), item(Items.REDSTONE_BLOCK, 2),
                fabric(16), tag("planks", ItemTags.PLANKS, Items.OAK_PLANKS, 32), item(Items.BLAST_FURNACE, 1), item(Items.GLASS_PANE, 4))),
        // wave W9: the ninja gear, hard to make
        NINJA_MASK("ninja_mask", Tech.NINJA_MASK, () -> ModItems.NINJA_MASK, () -> List.of(
                item(ModItems.SHADOW_SILK, 3), item(ModItems.TAMAHAGANE, 1), item(Items.WOOL.black(), 4), item(Items.LEATHER, 4),
                item(Items.ENDER_PEARL, 2))),
        NINJA_SUIT("ninja_suit", Tech.NINJA_SUIT, () -> ModItems.NINJA_SUIT, () -> List.of(
                item(ModItems.SHADOW_SILK, 6), item(ModItems.TAMAHAGANE, 3), item(Items.WOOL.black(), 8), item(Items.LEATHER, 8),
                item(Items.ENDER_PEARL, 4), item(Items.IRON_INGOT, 8)));

        public final String id;
        public final Tech needs;
        private final Supplier<Item> result;
        private final Supplier<List<Cost>> costs;
        private List<Cost> resolved;

        Craft(String id, Tech needs, Supplier<Item> result, Supplier<List<Cost>> costs) {
            this.id = id;
            this.needs = needs;
            this.result = result;
            this.costs = costs;
        }

        public Item result() { return result.get(); }

        public synchronized List<Cost> costs() {
            if (resolved == null) resolved = List.copyOf(costs.get());
            return resolved;
        }

        public Component label() { return new ItemStack(result()).getHoverName(); }

        public static @Nullable Craft byId(String id) {
            for (Craft c : values()) if (c.id.equals(id)) return c;
            return null;
        }
    }

    /** A queue entry: {@code t:<tech>} or {@code c:<craft>}. */
    public static @Nullable List<Cost> costsOf(String entry) {
        if (entry.startsWith("t:")) { Tech t = Tech.byId(entry.substring(2)); return t == null ? null : t.costs(); }
        if (entry.startsWith("c:")) { Craft c = Craft.byId(entry.substring(2)); return c == null ? null : c.costs(); }
        return null;
    }

    public static Component labelOf(String entry) {
        if (entry.startsWith("t:")) { Tech t = Tech.byId(entry.substring(2)); if (t != null) return t.label(); }
        if (entry.startsWith("c:")) { Craft c = Craft.byId(entry.substring(2)); if (c != null) return Component.translatable("lab.hearthholm.assemble", c.label()); }
        return Component.literal(entry);
    }
}
