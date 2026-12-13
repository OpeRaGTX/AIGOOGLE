package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.List;

/** Keeps the cup's engraving (the item's lore: season, place, town) when it is placed and broken again. */
public class SeasonCupBlockEntity extends BlockEntity {
    private ItemLore lore = ItemLore.EMPTY;

    public SeasonCupBlockEntity(BlockPos pos, BlockState state) { super(ModBlockEntities.SEASON_CUP, pos, state); }

    public List<Component> lines() { return lore.lines(); }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (!lore.lines().isEmpty()) output.store("lore", ItemLore.CODEC, lore);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        lore = input.read("lore", ItemLore.CODEC).orElse(ItemLore.EMPTY);
    }

    @Override
    protected void applyImplicitComponents(DataComponentGetter components) {
        super.applyImplicitComponents(components);
        lore = components.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (!lore.lines().isEmpty()) components.set(DataComponents.LORE, lore);
    }

    @Override
    public void removeComponentsFromTag(ValueOutput output) { output.discard("lore"); }
}
