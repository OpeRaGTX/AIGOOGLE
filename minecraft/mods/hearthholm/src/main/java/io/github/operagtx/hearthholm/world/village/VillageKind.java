package io.github.operagtx.hearthholm.world.village;

import io.github.operagtx.hearthholm.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Random;

/** Wave G3: the three neighbour village archetypes and biome-aware selection. */
public enum VillageKind {
    FOREST("village_forest"),
    FISHING("village_fishing"),
    MINING("village_mining");

    private final String id;

    VillageKind(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public Component label() {
        return Component.translatable("village.hearthholm.kind." + id);
    }

    public Block bannerBlock() {
        return switch (this) {
            case FOREST -> ModBlocks.VILLAGE_BANNER_FOREST;
            case FISHING -> ModBlocks.VILLAGE_BANNER_FISHING;
            case MINING -> ModBlocks.VILLAGE_BANNER_MINING;
        };
    }

    public static VillageKind byId(String id) {
        for (VillageKind k : values()) {
            if (k.id.equals(id)) return k;
        }
        return FOREST;
    }

    /** Picks a fitting village archetype from the surrounding biome/shoreline; falls back deterministically. */
    public static VillageKind pickForBiome(ServerLevel level, BlockPos pos, Random rnd) {
        var biome = level.getBiome(pos);
        if (biome.is(BiomeTags.IS_BEACH) || biome.is(BiomeTags.IS_RIVER)) return FISHING;
        if (biome.is(BiomeTags.IS_MOUNTAIN) || biome.is(BiomeTags.IS_HILL) || biome.is(BiomeTags.IS_BADLANDS)) return MINING;
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_JUNGLE)) return FOREST;
        // Near shoreline check: lakes/oceans within 32 blocks make a fishing village natural
        int[][] dirs = {{28, 0}, {-28, 0}, {0, 28}, {0, -28}};
        for (int[] d : dirs) {
            int wx = pos.getX() + d[0], wz = pos.getZ() + d[1];
            BlockPos probe = new BlockPos(wx, level.getMinY() + 1, wz);
            if (!level.isLoaded(probe)) continue;
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
            if (!level.getFluidState(new BlockPos(wx, Math.max(level.getMinY(), y - 1), wz)).isEmpty()) {
                return FISHING;
            }
        }
        return values()[rnd.nextInt(values().length)];
    }
}
