package io.github.operagtx.hearthholm.menu;

import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModMenus;
import io.github.operagtx.hearthholm.town.auction.AuctionKey;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class AuctionMenu extends AbstractContainerMenu {
    private final SimpleContainer offer = new SimpleContainer(1);
    private final BlockPos table;
    private final Level level;
    public AuctionKey selected;
    public int mode, page;

    public AuctionMenu(int id, Inventory inv, BlockPos table) {
        super(ModMenus.AUCTION, id);
        this.table = table.immutable();
        this.level = inv.player.level();
        addSlot(new Slot(offer, 0, 251, 56));
        addStandardInventorySlots(inv, 10, 141);
    }

    @Override public boolean stillValid(Player p) {
        return p.level() == level && p.distanceToSqr(Vec3.atCenterOf(table)) <= 64
                && level.getBlockState(table).is(ModBlocks.AUCTION_TABLE);
    }

    @Override public void removed(Player p) {
        super.removed(p);
        if (!level.isClientSide()) clearContainer(p, offer);
    }

    @Override public ItemStack quickMoveStack(Player p, int index) {
        if (!stillValid(p) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        ItemStack source = slot.getItem();
        if (source.isEmpty()) return ItemStack.EMPTY;
        ItemStack before = source.copy();
        if (!(index == 0 ? moveItemStackTo(source, 1, slots.size(), true) : moveItemStackTo(source, 0, 1, false)))
            return ItemStack.EMPTY;
        if (source.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }
}
