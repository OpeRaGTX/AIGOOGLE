package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.skills.ShepherdDogEntity;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.*;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
    public static EntityType<SettlerEntity> SETTLER;
    public static EntityType<AshRaiderEntity> ASH_RAIDER;
    public static EntityType<AshArsonistEntity> ASH_ARSONIST;
    public static EntityType<AshArcherEntity> ASH_ARCHER;
    public static EntityType<AshBruteEntity> ASH_BRUTE;
    public static EntityType<AshChieftainEntity> ASH_CHIEFTAIN;
    public static EntityType<RiftWispEntity> RIFT_WISP;
    /** Wave W8: the Samurai nation and the ninja suit's shadow clone. */
    public static EntityType<io.github.operagtx.hearthholm.entity.samurai.SamuraiEntity> SAMURAI;
    public static EntityType<io.github.operagtx.hearthholm.entity.samurai.NinjaEntity> NINJA;
    public static EntityType<io.github.operagtx.hearthholm.entity.samurai.ShadowCloneEntity> SHADOW_CLONE;
    /** R6: the miner's stone golem. */
    public static EntityType<ShepherdDogEntity> SHEPHERD_DOG;
    public static EntityType<io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity> STONE_GOLEM;
    /** Q1: the player's pet golem, the four town golems and the rift golem's shard spirits. */
    public static EntityType<io.github.operagtx.hearthholm.entity.golem.PetGolemEntity> PET_GOLEM;
    public static EntityType<io.github.operagtx.hearthholm.entity.golem.FlowerGolemEntity> FLOWER_GOLEM;
    public static EntityType<io.github.operagtx.hearthholm.entity.golem.GiantGolemEntity> GIANT_GOLEM;
    public static EntityType<io.github.operagtx.hearthholm.entity.golem.RiftGolemEntity> RIFT_GOLEM;
    public static EntityType<io.github.operagtx.hearthholm.entity.golem.WoodGolemEntity> WOOD_GOLEM;
    public static EntityType<io.github.operagtx.hearthholm.entity.golem.ShardSpiritEntity> SHARD_SPIRIT;
    public static EntityType<io.github.operagtx.hearthholm.entity.trader.TraderEntity> TRADER;
    /** Rare Traveling Master guest visiting the settlement tavern. */
    public static EntityType<io.github.operagtx.hearthholm.entity.master.TavernMasterEntity> TAVERN_MASTER;
    /** Wave H1: invisible seat for chairs and stools. */
    public static EntityType<io.github.operagtx.hearthholm.entity.SeatEntity> SEAT;
    /** Wave W1: the engineer's machines. */
    public static EntityType<io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity> CROP_DUSTER;
    public static EntityType<io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity> BALLISTA;
    public static EntityType<io.github.operagtx.hearthholm.entity.vehicle.WarCartEntity> WAR_CART;   // WAR3

    private ModEntities() {}

    /** Default attributes, handed to NeoForge in {@code EntityAttributeCreationEvent} (filled by {@link #init()}). */
    public static final java.util.Map<EntityType<? extends net.minecraft.world.entity.LivingEntity>, net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder> ATTRIBUTES = new java.util.LinkedHashMap<>();

    private static void attr(EntityType<? extends net.minecraft.world.entity.LivingEntity> type, net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder builder) {
        ATTRIBUTES.put(type, builder);
    }

    private static <T extends Entity> EntityType<T> reg(String name, EntityType.Builder<T> builder) {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, Hearthholm.id(name));
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, builder.build(key));
    }

    public static void init() {
        SETTLER = reg("settler", EntityType.Builder.<SettlerEntity>of(SettlerEntity::new, MobCategory.MISC)
                .sized(0.6f, 1.8f).eyeHeight(1.62f).clientTrackingRange(10)
                .ridingOffset(-0.7f));   // wave L1 fix: a rider sits ON the saddle (vanilla zombies and villagers use the same -0.7); without it the cavalryman floated above the horse
        attr(SETTLER, SettlerEntity.createAttributes());
        // wave C: the Ashborn and the rift wisp
        ASH_RAIDER = reg("ash_raider", EntityType.Builder.<AshRaiderEntity>of(AshRaiderEntity::new, MobCategory.MONSTER)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10));
        ASH_ARSONIST = reg("ash_arsonist", EntityType.Builder.<AshArsonistEntity>of(AshArsonistEntity::new, MobCategory.MONSTER)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10));
        ASH_ARCHER = reg("ash_archer", EntityType.Builder.<AshArcherEntity>of(AshArcherEntity::new, MobCategory.MONSTER)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10));
        ASH_BRUTE = reg("ash_brute", EntityType.Builder.<AshBruteEntity>of(AshBruteEntity::new, MobCategory.MONSTER)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10));
        ASH_CHIEFTAIN = reg("ash_chieftain", EntityType.Builder.<AshChieftainEntity>of(AshChieftainEntity::new, MobCategory.MONSTER)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).fireImmune().clientTrackingRange(12));
        RIFT_WISP = reg("rift_wisp", EntityType.Builder.<RiftWispEntity>of(RiftWispEntity::new, MobCategory.MONSTER)
                .sized(0.5f, 0.5f).eyeHeight(0.25f).clientTrackingRange(8));
        TRADER = reg("trader", EntityType.Builder.<io.github.operagtx.hearthholm.entity.trader.TraderEntity>of(io.github.operagtx.hearthholm.entity.trader.TraderEntity::new, MobCategory.MISC)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10));
        attr(TRADER, io.github.operagtx.hearthholm.entity.trader.TraderEntity.createAttributes());
        TAVERN_MASTER = reg("tavern_master", EntityType.Builder.<io.github.operagtx.hearthholm.entity.master.TavernMasterEntity>of(io.github.operagtx.hearthholm.entity.master.TavernMasterEntity::new, MobCategory.MISC)
                .sized(0.6f, 1.8f).eyeHeight(1.62f).clientTrackingRange(10).ridingOffset(-0.7f));
        attr(TAVERN_MASTER, io.github.operagtx.hearthholm.entity.master.TavernMasterEntity.createAttributes());
        SEAT = reg("seat", EntityType.Builder.<io.github.operagtx.hearthholm.entity.SeatEntity>of(io.github.operagtx.hearthholm.entity.SeatEntity::new, MobCategory.MISC)
                .sized(0.1f, 0.1f).noSummon().clientTrackingRange(6));
        attr(ASH_RAIDER, AshbornEntity.createAttributes());
        attr(ASH_ARSONIST, AshArsonistEntity.createAttributes());
        attr(ASH_ARCHER, AshArcherEntity.createAttributes());
        attr(ASH_BRUTE, AshBruteEntity.createAttributes());
        attr(ASH_CHIEFTAIN, AshChieftainEntity.createAttributes());
        attr(RIFT_WISP, RiftWispEntity.createAttributes());
        SAMURAI = reg("samurai", EntityType.Builder.<io.github.operagtx.hearthholm.entity.samurai.SamuraiEntity>of(io.github.operagtx.hearthholm.entity.samurai.SamuraiEntity::new, MobCategory.MONSTER)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10));
        NINJA = reg("ninja", EntityType.Builder.<io.github.operagtx.hearthholm.entity.samurai.NinjaEntity>of(io.github.operagtx.hearthholm.entity.samurai.NinjaEntity::new, MobCategory.MONSTER)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10));
        SHADOW_CLONE = reg("shadow_clone", EntityType.Builder.<io.github.operagtx.hearthholm.entity.samurai.ShadowCloneEntity>of(io.github.operagtx.hearthholm.entity.samurai.ShadowCloneEntity::new, MobCategory.MISC)
                .sized(0.6f, 1.95f).eyeHeight(1.62f).noSummon().clientTrackingRange(10));
        attr(SAMURAI, io.github.operagtx.hearthholm.entity.samurai.SamuraiEntity.createAttributes());
        attr(NINJA, io.github.operagtx.hearthholm.entity.samurai.NinjaEntity.createAttributes());
        attr(SHADOW_CLONE, io.github.operagtx.hearthholm.entity.samurai.ShadowCloneEntity.createAttributes());
        SHEPHERD_DOG = reg("shepherd_dog", EntityType.Builder.<ShepherdDogEntity>of(ShepherdDogEntity::new, MobCategory.CREATURE).sized(.8f,1.05f).clientTrackingRange(10));
        attr(SHEPHERD_DOG, ShepherdDogEntity.attributes());
        STONE_GOLEM = reg("stone_golem", EntityType.Builder.<io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity>of(io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity::new, MobCategory.MISC)
                .sized(0.9f, 1.3f).eyeHeight(1.05f).fireImmune().clientTrackingRange(10));
        attr(STONE_GOLEM, io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity.createAttributes());
        PET_GOLEM = reg("pet_golem", EntityType.Builder.<io.github.operagtx.hearthholm.entity.golem.PetGolemEntity>of(io.github.operagtx.hearthholm.entity.golem.PetGolemEntity::new, MobCategory.MISC)
                .sized(0.9f, 1.3f).eyeHeight(1.05f).fireImmune().clientTrackingRange(10));
        attr(PET_GOLEM, io.github.operagtx.hearthholm.entity.golem.TownGolemEntity.attributes(io.github.operagtx.hearthholm.entity.golem.GolemKind.PET));
        FLOWER_GOLEM = reg("flower_golem", EntityType.Builder.<io.github.operagtx.hearthholm.entity.golem.FlowerGolemEntity>of(io.github.operagtx.hearthholm.entity.golem.FlowerGolemEntity::new, MobCategory.MISC)
                .sized(0.7f, 1.1f).eyeHeight(0.85f).clientTrackingRange(10));
        attr(FLOWER_GOLEM, io.github.operagtx.hearthholm.entity.golem.TownGolemEntity.attributes(io.github.operagtx.hearthholm.entity.golem.GolemKind.FLOWER));
        GIANT_GOLEM = reg("giant_golem", EntityType.Builder.<io.github.operagtx.hearthholm.entity.golem.GiantGolemEntity>of(io.github.operagtx.hearthholm.entity.golem.GiantGolemEntity::new, MobCategory.MISC)
                .sized(1.9f, 3.6f).eyeHeight(3.1f).fireImmune().clientTrackingRange(12));
        attr(GIANT_GOLEM, io.github.operagtx.hearthholm.entity.golem.TownGolemEntity.attributes(io.github.operagtx.hearthholm.entity.golem.GolemKind.GIANT));
        RIFT_GOLEM = reg("rift_golem", EntityType.Builder.<io.github.operagtx.hearthholm.entity.golem.RiftGolemEntity>of(io.github.operagtx.hearthholm.entity.golem.RiftGolemEntity::new, MobCategory.MISC)
                .sized(0.9f, 2.2f).eyeHeight(1.9f).fireImmune().clientTrackingRange(10));
        attr(RIFT_GOLEM, io.github.operagtx.hearthholm.entity.golem.TownGolemEntity.attributes(io.github.operagtx.hearthholm.entity.golem.GolemKind.RIFT));
        WOOD_GOLEM = reg("wood_golem", EntityType.Builder.<io.github.operagtx.hearthholm.entity.golem.WoodGolemEntity>of(io.github.operagtx.hearthholm.entity.golem.WoodGolemEntity::new, MobCategory.MISC)
                .sized(1.2f, 2.4f).eyeHeight(2.1f).clientTrackingRange(10));
        attr(WOOD_GOLEM, io.github.operagtx.hearthholm.entity.golem.TownGolemEntity.attributes(io.github.operagtx.hearthholm.entity.golem.GolemKind.WOOD));
        SHARD_SPIRIT = reg("shard_spirit", EntityType.Builder.<io.github.operagtx.hearthholm.entity.golem.ShardSpiritEntity>of(io.github.operagtx.hearthholm.entity.golem.ShardSpiritEntity::new, MobCategory.MISC)
                .sized(0.5f, 0.6f).fireImmune().clientTrackingRange(8));
        attr(SHARD_SPIRIT, io.github.operagtx.hearthholm.entity.golem.ShardSpiritEntity.createAttributes());
        CROP_DUSTER = reg("crop_duster", EntityType.Builder.<io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity>of(io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity::new, MobCategory.MISC)
                .sized(3.4f, 2.1f).eyeHeight(1.7f).fireImmune().clientTrackingRange(16).updateInterval(1));
        attr(CROP_DUSTER, io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity.createAttributes());
        BALLISTA = reg("ballista", EntityType.Builder.<io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity>of(io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity::new, MobCategory.MISC)
                .sized(1.3f, 1.3f).eyeHeight(1.0f).clientTrackingRange(10));
        attr(BALLISTA, io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity.createAttributes());
        WAR_CART = reg("war_cart", EntityType.Builder.<io.github.operagtx.hearthholm.entity.vehicle.WarCartEntity>of(io.github.operagtx.hearthholm.entity.vehicle.WarCartEntity::new, MobCategory.MISC)
                .sized(1.5f, 1.6f).eyeHeight(1.2f).clientTrackingRange(10));   // WAR3
        attr(WAR_CART, io.github.operagtx.hearthholm.entity.vehicle.WarCartEntity.createAttributes());
    }
}
