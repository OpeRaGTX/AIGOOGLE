package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.crafting.MasterpieceData;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Custom item {@link DataComponentType} registrations for Hearthholm.
 * Registered before {@link ModBlocks} and {@link ModItems}.
 */
public final class ModComponents {
    public static DataComponentType<MasterpieceData> MASTERPIECE;

    public static DataComponentType<Integer> COOK_MARK;

    private ModComponents() {}

    public static void init() {
        COOK_MARK = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Hearthholm.id("cook_mark"), DataComponentType.<Integer>builder()
                .persistent(com.mojang.serialization.Codec.INT).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
        MASTERPIECE = Registry.register(
                BuiltInRegistries.DATA_COMPONENT_TYPE,
                Hearthholm.id("masterpiece"),
                DataComponentType.<MasterpieceData>builder()
                        .persistent(MasterpieceData.CODEC)
                        .networkSynchronized(MasterpieceData.STREAM_CODEC)
                        .build()
        );
    }
}
