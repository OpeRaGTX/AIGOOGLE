package io.github.operagtx.hearthholm.core;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.api.KeyedRegistry;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.ai.jobs.*;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class Professions {
    public static final KeyedRegistry<Profession> REGISTRY = new KeyedRegistry<>("profession");

    public static final Identifier UNEMPLOYED_ID = Hearthholm.id("unemployed");
    public static Profession UNEMPLOYED;
    public static Profession BUILDER;
    public static Profession MINER;
    public static Profession LUMBERJACK;
    public static Profession FARMER;
    public static Profession FISHER;
    public static Profession HERDER;
    public static Profession BEEKEEPER;
    public static Profession GUARD;
    public static Profession WARRIOR;
    public static Profession CARPENTER;
    public static Profession MASON;
    public static Profession SMITH;
    public static Profession COOK;
    public static Profession HAULER;
    public static Profession ARCHER;
    public static Profession HEALER;
    public static Profession KNIGHT;
    public static Profession INNKEEPER;
    /** Wave C1: wool -> cloth (weaver) -> warm clothing (tailor). */
    public static Profession WEAVER, TAILOR;
    /** Wave L1: the archer's and the warrior's promotions (see {@code combat/Promotions}). */
    public static Profession CROSSBOWMAN, CAVALRYMAN;
    /** Wave B1: the tavern bard who turns Chronicle events into evening ballads. */
    public static Profession BARD;
    /** Wave W1: the scientist-engineer at the research table (research tree, ballistas, searchlights, the crop duster). */
    public static Profession ENGINEER;
    public static final Identifier KNIGHT_ID = Hearthholm.id("knight"), CROSSBOWMAN_ID = Hearthholm.id("crossbowman"), CAVALRYMAN_ID = Hearthholm.id("cavalryman");

    /** Wave L1: archers and crossbowmen shoot (they need arrows, strafe and keep their distance). */
    public static boolean isShooter(Identifier id) { return id.equals(ARCHER.id()) || id.equals(CROSSBOWMAN_ID); }

    private Professions() {}

    public static Profession get(Identifier id) {
        return REGISTRY.getOr(id, UNEMPLOYED);
    }

    private static Profession reg(Profession p) {
        return REGISTRY.register(p.id(), p);
    }

    public static void bootstrap() {
        UNEMPLOYED = reg(Profession.builder(UNEMPLOYED_ID)
                .color(0xB0A890).icon(() -> new ItemStack(Items.BREAD))
                .job(UnemployedJob::new).build());
        BUILDER = reg(Profession.builder(Hearthholm.id("builder"))
                .weight(Stat.WITS, 3).weight(Stat.DEXTERITY, 2).weight(Stat.ENDURANCE, 1)
                .tool(s -> s.is(ItemTags.SHOVELS)).site(WorkSiteTypes.CONSTRUCTION_ID)
                .color(0xF2B33D).icon(() -> new ItemStack(Items.BRICKS))
                .job(BuilderJob::new).build());
        MINER = reg(Profession.builder(Hearthholm.id("miner"))
                .weight(Stat.STRENGTH, 3).weight(Stat.ENDURANCE, 2).weight(Stat.PERCEPTION, 1)
                .tool(s -> s.is(ItemTags.PICKAXES) || s.is(ItemTags.SHOVELS)).site(WorkSiteTypes.MINE_ID)
                .color(0x9AA3AD).icon(() -> new ItemStack(Items.IRON_PICKAXE))
                .job(MinerJob::new).build());
        LUMBERJACK = reg(Profession.builder(Hearthholm.id("lumberjack"))
                .weight(Stat.STRENGTH, 3).weight(Stat.DEXTERITY, 1).weight(Stat.ENDURANCE, 2)
                .tool(s -> s.is(ItemTags.AXES)).site(WorkSiteTypes.FOREST_ID)
                .color(0xB5653A).icon(() -> new ItemStack(Items.IRON_AXE))
                .job(LumberjackJob::new).build());
        FARMER = reg(Profession.builder(Hearthholm.id("farmer"))
                .weight(Stat.ENDURANCE, 2).weight(Stat.WITS, 2).weight(Stat.DEXTERITY, 1)
                .tool(s -> s.is(ItemTags.HOES)).site(WorkSiteTypes.FARM_ID)
                .color(0x8DBF4A).icon(() -> new ItemStack(Items.WHEAT))
                .job(FarmerJob::new).build());
        FISHER = reg(Profession.builder(Hearthholm.id("fisher"))
                .weight(Stat.PERCEPTION, 3).weight(Stat.WITS, 1).weight(Stat.DEXTERITY, 1)
                .tool(s -> s.is(Items.FISHING_ROD)).site(WorkSiteTypes.FISHING_ID)
                .color(0x4FA3C7).icon(() -> new ItemStack(Items.FISHING_ROD))
                .job(FisherJob::new).build());
        HERDER = reg(Profession.builder(Hearthholm.id("herder"))
                .weight(Stat.ENDURANCE, 2).weight(Stat.WITS, 2).weight(Stat.PERCEPTION, 1)
                .tool(s -> s.is(Items.SHEARS) || s.is(ItemTags.SWORDS)).site(WorkSiteTypes.HERD_ID)
                .color(0xB89A43).icon(() -> new ItemStack(Items.HAY_BLOCK))
                .job(HerderJob::new).build());
        BEEKEEPER = reg(Profession.builder(Hearthholm.id("beekeeper"))
                .weight(Stat.PERCEPTION, 3).weight(Stat.WITS, 2).weight(Stat.DEXTERITY, 1)
                .tool(s -> s.is(Items.SHEARS)).site(WorkSiteTypes.APIARY_ID)
                .color(0xE8B931).icon(() -> new ItemStack(Items.HONEYCOMB))
                .job(BeekeeperJob::new).build());
        GUARD = reg(Profession.builder(Hearthholm.id("guard"))
                .weight(Stat.PERCEPTION, 3).weight(Stat.DEXTERITY, 2).weight(Stat.ENDURANCE, 1)
                .tool(s -> s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES)).site(WorkSiteTypes.PATROL_ID)
                .combat().nightShift().color(0x6C7FD8).icon(() -> new ItemStack(Items.IRON_SWORD))
                .job(GuardJob::new).build());
        WARRIOR = reg(Profession.builder(Hearthholm.id("warrior"))
                .weight(Stat.STRENGTH, 3).weight(Stat.ENDURANCE, 2).weight(Stat.DEXTERITY, 1)
                .tool(s -> s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES)).site(WorkSiteTypes.TERRITORY_ID)
                .combat().color(0xC9483C).icon(() -> new ItemStack(Items.SHIELD))
                .job(WarriorJob::new).build());
        CARPENTER = reg(Profession.builder(Workshop.CARPENTRY.profession())
                .weight(Stat.DEXTERITY, 3).weight(Stat.WITS, 2).weight(Stat.STRENGTH, 1)
                .color(0xC98B4E).icon(() -> new ItemStack(Items.CRAFTING_TABLE))
                .job(s -> new CrafterJob(s, Workshop.CARPENTRY)).build());
        MASON = reg(Profession.builder(Workshop.MASONRY.profession())
                .weight(Stat.STRENGTH, 3).weight(Stat.ENDURANCE, 2).weight(Stat.DEXTERITY, 1)
                .color(0xA9A08F).icon(() -> new ItemStack(Items.STONE_BRICKS))
                .job(s -> new CrafterJob(s, Workshop.MASONRY)).build());
        SMITH = reg(Profession.builder(Workshop.SMITHY.profession())
                .weight(Stat.STRENGTH, 3).weight(Stat.WITS, 2).weight(Stat.ENDURANCE, 1)
                .color(0xD9663A).icon(() -> new ItemStack(Items.ANVIL))
                .job(SmithJob::new).build());
        COOK = reg(Profession.builder(Workshop.KITCHEN.profession())
                .weight(Stat.WITS, 3).weight(Stat.PERCEPTION, 2).weight(Stat.DEXTERITY, 1)
                .color(0xF0D9A8).icon(() -> new ItemStack(Items.BREAD))
                .job(s -> new CrafterJob(s, Workshop.KITCHEN)).build());
        HAULER = reg(Profession.builder(Hearthholm.id("hauler"))
                .weight(Stat.ENDURANCE, 3).weight(Stat.STRENGTH, 2).weight(Stat.DEXTERITY, 1)
                .color(0x8FA35A).icon(() -> new ItemStack(Items.CHEST))
                .job(HaulerJob::new).build());
        ARCHER = reg(Profession.builder(Hearthholm.id("archer"))
                .weight(Stat.PERCEPTION, 3).weight(Stat.DEXTERITY, 3).weight(Stat.ENDURANCE, 1)
                .tool(s -> s.is(Items.BOW)).site(WorkSiteTypes.PATROL_ID)
                .combat().nightShift().color(0x5FA05A).icon(() -> new ItemStack(Items.BOW))
                .job(ArcherJob::new).build());
        HEALER = reg(Profession.builder(Workshop.HERBALISM.profession())
                .weight(Stat.WITS, 3).weight(Stat.PERCEPTION, 2).weight(Stat.ENDURANCE, 1)
                .color(0x7FD4A0).icon(() -> new ItemStack(Items.GLISTERING_MELON_SLICE))
                .job(HealerJob::new).build());
        INNKEEPER = reg(Profession.builder(Workshop.TAVERN.profession())
                .weight(Stat.WITS, 2).weight(Stat.PERCEPTION, 2).weight(Stat.ENDURANCE, 1)
                .color(0xC8873A).icon(() -> new ItemStack(Items.BARREL))
                .job(InnkeeperJob::new).build());
        WEAVER = reg(Profession.builder(Workshop.WEAVING.profession())
                .weight(Stat.DEXTERITY, 3).weight(Stat.WITS, 2).weight(Stat.PERCEPTION, 1)
                .color(0xC89FD4).icon(() -> new ItemStack(io.github.operagtx.hearthholm.registry.ModItems.CLOTH))
                .job(WeaverJob::new).build());
        TAILOR = reg(Profession.builder(Workshop.TAILORING.profession())
                .weight(Stat.DEXTERITY, 3).weight(Stat.WITS, 2).weight(Stat.ENDURANCE, 1)
                .color(0xB56A48).icon(() -> new ItemStack(io.github.operagtx.hearthholm.registry.ModItems.WARM_COAT))
                .job(TailorJob::new).build());
        BARD = reg(Profession.builder(Hearthholm.id("bard"))
                .weight(Stat.WITS, 3).weight(Stat.PERCEPTION, 2).weight(Stat.DEXTERITY, 1)
                .color(0xD4A84E).icon(() -> new ItemStack(io.github.operagtx.hearthholm.registry.ModItems.LUTE))
                .job(BardJob::new).build());
        ENGINEER = reg(Profession.builder(Workshop.LABORATORY.profession())
                .weight(Stat.WITS, 3).weight(Stat.PERCEPTION, 2).weight(Stat.DEXTERITY, 1)
                .color(0x6FB7D9).icon(() -> new ItemStack(Items.SPYGLASS))
                .job(io.github.operagtx.hearthholm.entity.ai.jobs.EngineerJob::new).build());
        KNIGHT = reg(Profession.builder(KNIGHT_ID)
                .weight(Stat.STRENGTH, 3).weight(Stat.ENDURANCE, 3).weight(Stat.PERCEPTION, 1)
                .tool(s -> s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES)).site(WorkSiteTypes.TERRITORY_ID)
                .combat().promotionOnly().color(0xD8B04A).icon(() -> new ItemStack(Items.IRON_CHESTPLATE))
                .job(KnightJob::new).build());
        CROSSBOWMAN = reg(Profession.builder(CROSSBOWMAN_ID)
                .weight(Stat.PERCEPTION, 3).weight(Stat.DEXTERITY, 3).weight(Stat.ENDURANCE, 1)
                .tool(s -> s.is(Items.CROSSBOW)).site(WorkSiteTypes.PATROL_ID)
                .combat().nightShift().promotionOnly().color(0x3F8F7A).icon(() -> new ItemStack(Items.CROSSBOW))
                .job(CrossbowmanJob::new).build());
        CAVALRYMAN = reg(Profession.builder(CAVALRYMAN_ID)
                .weight(Stat.STRENGTH, 3).weight(Stat.ENDURANCE, 2).weight(Stat.DEXTERITY, 1)
                .tool(s -> s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES) || s.is(ItemTags.SPEARS)).site(WorkSiteTypes.TERRITORY_ID)
                .combat().promotionOnly().color(0xB8742A).icon(() -> new ItemStack(Items.SADDLE))
                .job(CavalrymanJob::new).build());
    }
}
