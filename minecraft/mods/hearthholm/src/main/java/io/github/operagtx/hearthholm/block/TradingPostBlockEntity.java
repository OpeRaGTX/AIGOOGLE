package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModBlockEntities;
import io.github.operagtx.hearthholm.town.diplomacy.TradingPosts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Wave V1: 9-slot priced lot inventory of a {@link TradingPostBlock}. */
public class TradingPostBlockEntity extends BlockEntity implements Container {
    public static final int SIZE = 9;

    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
    private final int[] prices = new int[SIZE];
    private @Nullable UUID settlementId;

    public TradingPostBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.TRADING_POST, pos, state);
    }

    public @Nullable UUID settlementId() {
        return settlementId;
    }

    public void setSettlementId(@Nullable UUID settlementId) {
        this.settlementId = settlementId;
        setChanged();
    }

    public int price(int slot) {
        return slot >= 0 && slot < SIZE ? prices[slot] : 0;
    }

    public void setPrice(int slot, int price) {
        if (slot < 0 || slot >= SIZE) return;
        prices[slot] = Math.max(0, Math.min(Balance.V1_LOT_MAX_PRICE, price));
        setChanged();
    }

    public int[] pricesCopy() {
        return prices.clone();
    }

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack st : items) if (!st.isEmpty()) return false;
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < SIZE ? items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int count) {
        ItemStack out = ContainerHelper.removeItem(items, slot, count);
        if (!out.isEmpty()) setChanged();
        return out;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SIZE) return;
        items.set(slot, stack);
        if (!stack.isEmpty() && stack.getCount() > getMaxStackSize(stack)) {
            stack.setCount(getMaxStackSize(stack));
        }
        setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    public void clearContent() {
        items.clear();
        for (int i = 0; i < SIZE; i++) prices[i] = 0;
        setChanged();
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        ContainerHelper.saveAllItems(out, items);
        out.putIntArray("Prices", prices);
        out.storeNullable("Settlement", UUIDUtil.CODEC, settlementId);
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        items.clear();
        ContainerHelper.loadAllItems(in, items);
        int[] loaded = in.getIntArray("Prices").orElse(new int[0]);
        for (int i = 0; i < SIZE; i++) {
            prices[i] = i < loaded.length ? Math.max(0, Math.min(Balance.V1_LOT_MAX_PRICE, loaded[i])) : 0;
        }
        settlementId = in.read("Settlement", UUIDUtil.CODEC).orElse(null);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel sl) {
            Containers.dropContents(sl, pos, this);
            TradingPosts.onBroken(sl, pos, settlementId);
        }
        super.preRemoveSideEffects(pos, state);
    }
}
